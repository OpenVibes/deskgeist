"""REST under /api/v1. See CONTRACT.md."""

from __future__ import annotations

import asyncio
import contextlib
import json
import re
from datetime import datetime
from typing import Any, AsyncIterator
from urllib.parse import quote

from fastapi import APIRouter, Depends, File, Request, Response, UploadFile
from fastapi.responses import FileResponse, PlainTextResponse, StreamingResponse
from pydantic import BaseModel, Field

from .auth import Auth
from .chats import Chats
from .connectors import Connectors
from .db import Invalid, NotFound, jdump, jload
from .deps import COOKIE, Ctx, bearer, current
from .files import MAX, Files
from .models import TEMPLATES, Models
from .options import SPEC, clean
from .runs import Runs

open_router = APIRouter(prefix="/api/v1")
router = APIRouter(prefix="/api/v1", dependencies=[Depends(current)])
SSE = {"Cache-Control": "no-store", "X-Accel-Buffering": "no"}


def S(r: Request) -> Any:
    return r.app.state


def sse(e: dict[str, Any] | str | None) -> str:
    return ": still here\n\n" if e is None else f"data: {e if isinstance(e, str) else json.dumps(e, ensure_ascii=False)}\n\n"


# -------------------------------------------------------------------- accounts


class LoginIn(BaseModel):
    email: str = Field(max_length=320)
    password: str = Field(max_length=256)
    name: str = Field("", max_length=80)
    device: str = Field("", max_length=80)


def _enter(request: Request, response: Response, user: dict[str, Any], device: str) -> dict[str, Any]:
    raw, _ = S(request).auth.issue(user["id"], "session", device or "Browser")
    response.set_cookie(COOKIE, raw, max_age=S(request).settings.session_days * 86400, httponly=True, samesite="lax",
                        secure=request.url.scheme == "https", path="/")
    return {"token": raw, "user": Auth.user_out(user)}


@open_router.get("/auth/state")
def auth_state(request: Request) -> dict[str, Any]:
    return {"has_owner": S(request).auth.has_users()}


@open_router.post("/auth/register")
def register(body: LoginIn, request: Request, response: Response) -> dict[str, Any]:
    return _enter(request, response, S(request).auth.register(body.email, body.password, body.name), body.device)


@open_router.post("/auth/login")
def login(body: LoginIn, request: Request, response: Response) -> dict[str, Any]:
    return _enter(request, response, S(request).auth.login(body.email, body.password), body.device)


@router.post("/auth/logout")
def logout(request: Request, response: Response, c: Ctx = Depends(current)) -> dict[str, Any]:
    if c.token["kind"] == "session":
        S(request).auth.revoke(c.uid, c.token["id"], "session")
    response.delete_cookie(COOKIE, path="/")
    return {"ok": True}


@router.post("/auth/signout-all")
def signout_all(request: Request, response: Response, c: Ctx = Depends(current)) -> dict[str, Any]:
    S(request).db.x("DELETE FROM tokens WHERE user_id=? AND kind='session'", (c.uid,))
    response.delete_cookie(COOKIE, path="/")
    return {"ok": True}


@router.get("/auth/me")
def me(c: Ctx = Depends(current)) -> dict[str, Any]:
    return {"user": Auth.user_out(c.user)}


class NameIn(BaseModel):
    name: str = Field(max_length=80)


@router.patch("/auth/me")
def patch_me(body: NameIn, request: Request, c: Ctx = Depends(current)) -> dict[str, Any]:
    return {"user": Auth.user_out(S(request).auth.rename(c.uid, body.name))}


class PasswordIn(BaseModel):
    current: str = Field(max_length=256)
    new: str = Field(max_length=256)


@router.post("/auth/password")
def password(body: PasswordIn, request: Request, c: Ctx = Depends(current)) -> dict[str, Any]:
    S(request).auth.change_password(c.uid, body.current, body.new, c.token["id"] if c.token["kind"] == "session" else None)
    return {"ok": True}


class KeyIn(BaseModel):
    name: str = Field("", max_length=80)
    scope: str = "full"


@router.get("/keys")
def keys(request: Request, c: Ctx = Depends(current)) -> dict[str, Any]:
    return {"keys": [Auth.key_out(t) for t in S(request).auth.keys(c.uid)]}


@router.post("/keys")
def make_key(body: KeyIn, request: Request, c: Ctx = Depends(current)) -> dict[str, Any]:
    raw, row = S(request).auth.issue(c.uid, "key", body.name, body.scope)
    return {"key": Auth.key_out(row), "token": raw}


@router.delete("/keys/{key_id}")
def delete_key(key_id: int, request: Request, c: Ctx = Depends(current)) -> dict[str, Any]:
    if not S(request).auth.revoke(c.uid, key_id, "key"):
        raise NotFound("No such key.")
    return {"ok": True}


# -------------------------------------------------------------------- models


class ModelIn(BaseModel):
    id: str = Field(max_length=300)


class ModelSettingsIn(ModelIn):
    settings: dict[str, Any]


@router.get("/models")
async def models(request: Request) -> dict[str, Any]:
    return await S(request).models.list()


@router.get("/models/detail")
async def model_detail(id: str, request: Request) -> dict[str, Any]:
    m: Models = S(request).models
    model = await m.get(id)
    info = await m.info(model["id"]) if model["provider"] == "local" else {}
    return {"model": model, "defaults": info.get("defaults") or {}, "license": info.get("license") or "", "about": ""}


@router.post("/models/load")
async def model_load(body: ModelIn, request: Request) -> dict[str, Any]:
    await S(request).models.load(body.id)
    return {"model": await S(request).models.get(body.id)}


@router.post("/models/unload")
async def model_unload(body: ModelIn, request: Request) -> dict[str, Any]:
    await S(request).models.unload(body.id)
    return {"model": await S(request).models.get(body.id)}


@router.put("/models/settings")
async def model_settings(body: ModelSettingsIn, request: Request) -> dict[str, Any]:
    model = await S(request).models.get(body.id)
    S(request).models.save_settings(model["id"], body.settings)
    return {"model": await S(request).models.get(model["id"])}


@router.post("/models/default")
async def model_default(body: ModelIn, request: Request) -> dict[str, Any]:
    model = await S(request).models.get(body.id)
    S(request).db.set_meta("default_model", model["id"])
    S(request).bus.publish({"type": "models"})
    return {"default_model": model["id"]}


@router.delete("/models")
async def model_delete(id: str, request: Request) -> dict[str, Any]:
    await S(request).models.delete(id)
    return {"ok": True}


@router.get("/models/catalog")
async def catalog(request: Request) -> dict[str, Any]:
    return {"items": await S(request).models.catalog()}


@router.get("/models/search")
async def search(request: Request, q: str = "") -> dict[str, Any]:
    return {"items": await S(request).models.search(q) if q.strip() else []}


@router.get("/models/search/files")
async def search_files(repo: str, request: Request) -> dict[str, Any]:
    return {"items": await S(request).models.repo_files(repo)}


class PullIn(BaseModel):
    name: str = Field(max_length=300)


@router.post("/models/pull")
async def pull(body: PullIn, request: Request) -> dict[str, Any]:
    return {"pull": Models.pull_out(S(request).models.start_pull(body.name))}


@router.get("/pulls")
async def pulls(request: Request) -> dict[str, Any]:
    return {"pulls": [Models.pull_out(p) for p in S(request).models.pulls.values()]}


@router.post("/pulls/{pid}/cancel")
async def pull_cancel(pid: str, request: Request) -> dict[str, Any]:
    p = S(request).models.cancel_pull(pid)
    await asyncio.sleep(0.05)
    return {"pull": Models.pull_out(p)}


@router.delete("/pulls/{pid}")
async def pull_forget(pid: str, request: Request) -> dict[str, Any]:
    S(request).models.forget_pull(pid)
    return {"ok": True}


# -------------------------------------------------------------------- settings and presets


def _presets(request: Request) -> list[dict[str, Any]]:
    return [{"id": p["id"], "name": p["name"], "settings": jload(p["settings"], {}), "builtin": bool(p["builtin"])}
            for p in S(request).db.q("SELECT * FROM presets ORDER BY builtin DESC, name COLLATE NOCASE")]


@router.get("/settings")
def get_settings(request: Request) -> dict[str, Any]:
    m: Models = S(request).models
    return {"settings": m.defaults(), "spec": SPEC, "presets": _presets(request), "default_model": m.default_model}


class SettingsIn(BaseModel):
    settings: dict[str, Any]


@router.put("/settings")
def put_settings(body: SettingsIn, request: Request) -> dict[str, Any]:
    S(request).db.set_meta("settings", clean(body.settings))
    S(request).bus.publish({"type": "settings"})
    return {"settings": S(request).models.defaults()}


class PresetIn(BaseModel):
    name: str | None = Field(None, max_length=60)
    settings: dict[str, Any] | None = None


@router.post("/presets")
def preset_add(body: PresetIn, request: Request) -> dict[str, Any]:
    if not (body.name or "").strip():
        raise Invalid("Give the preset a name.")
    S(request).db.x("INSERT INTO presets(name, settings) VALUES(?,?)", (body.name.strip(), jdump(clean(body.settings))))  # type: ignore[union-attr]
    S(request).bus.publish({"type": "settings"})
    return {"presets": _presets(request)}


@router.patch("/presets/{pid}")
def preset_edit(pid: int, body: PresetIn, request: Request) -> dict[str, Any]:
    new: dict[str, Any] = {}
    if (body.name or "").strip():
        new["name"] = body.name.strip()  # type: ignore[union-attr]
    if body.settings is not None:
        new["settings"] = jdump(clean(body.settings))
    S(request).db.update("presets", pid, new)
    S(request).bus.publish({"type": "settings"})
    return {"presets": _presets(request)}


@router.delete("/presets/{pid}")
def preset_delete(pid: int, request: Request) -> dict[str, Any]:
    S(request).db.x("DELETE FROM presets WHERE id=?", (pid,))
    S(request).bus.publish({"type": "settings"})
    return {"presets": _presets(request)}


# -------------------------------------------------------------------- chats


class SendIn(BaseModel):
    text: str = ""
    files: list[str] | None = None
    chat_id: int | None = None
    model: str | None = Field(None, max_length=300)
    settings: dict[str, Any] | None = None
    connectors: list[int] | None = None
    edit_of: int | None = None


class ChatPatch(BaseModel):
    title: str | None = None
    pinned: bool | None = None
    model: str | None = Field(None, max_length=300)
    settings: dict[str, Any] | None = None
    connectors: list[int] | None = None


class MessageRef(BaseModel):
    message_id: int
    model: str | None = Field(None, max_length=300)


@router.get("/chats")
def chat_list(request: Request, q: str = "", trash: bool = False, limit: int = 60, before: str = "") -> dict[str, Any]:
    ts = None
    if before:
        try:
            ts = datetime.fromisoformat(before.replace("Z", "+00:00")).timestamp()
        except ValueError:
            raise Invalid("before must be a time.") from None
    return S(request).chats.list(q, trash, max(1, min(limit, 200)), ts)


def _started(request: Request, run: Any, user: dict[str, Any] | None) -> dict[str, Any]:
    ch: Chats = S(request).chats
    return {"chat": ch.row(ch.raw(run.chat_id)), "run_id": run.id, "user": ch.message_out(user) if user else None, "message": run.message}


@router.post("/chats/send")
async def chat_send(body: SendIn, request: Request) -> dict[str, Any]:
    run, user = S(request).runs.send(body.model_dump())
    return _started(request, run, user)


@router.post("/chats/{cid}/regenerate")
async def chat_again(cid: int, body: MessageRef, request: Request) -> dict[str, Any]:
    return _started(request, S(request).runs.regenerate(cid, body.message_id, body.model), None)


@router.post("/chats/{cid}/branch")
async def chat_branch(cid: int, body: MessageRef, request: Request) -> dict[str, Any]:
    S(request).runs._free(cid)
    S(request).chats.show(cid, body.message_id)
    return {"chat": S(request).chats.full(cid)}


@router.get("/chats/{cid}")
async def chat_get(cid: int, request: Request) -> dict[str, Any]:
    return {"chat": S(request).chats.full(cid)}


@router.patch("/chats/{cid}")
async def chat_patch(cid: int, body: ChatPatch, request: Request) -> dict[str, Any]:
    return {"chat": S(request).chats.patch(cid, body.model_dump(exclude_unset=True))}


@router.delete("/chats/{cid}")
async def chat_delete(cid: int, request: Request, forever: bool = False) -> dict[str, Any]:
    run = S(request).chats.live.get(cid)
    if run:
        S(request).runs.stop(run.id)
        with contextlib.suppress(asyncio.TimeoutError):
            await asyncio.wait_for(run.done.wait(), 5)
    S(request).chats.trash(cid, forever)
    return {"ok": True}


@router.post("/chats/{cid}/restore")
async def chat_restore(cid: int, request: Request) -> dict[str, Any]:
    return {"chat": S(request).chats.restore(cid)}


@router.get("/chats/{cid}/export")
async def chat_export(cid: int, request: Request) -> PlainTextResponse:
    ch: Chats = S(request).chats
    name = re.sub(r"[^\w -]+", "", ch.raw(cid)["title"]).strip()[:60] or "chat"
    return PlainTextResponse(ch.markdown(cid), media_type="text/markdown; charset=utf-8",
                             headers={"Content-Disposition": f"attachment; filename*=UTF-8''{quote(name)}.md"})


@router.post("/files")
async def upload(request: Request, file: UploadFile = File(...)) -> dict[str, Any]:
    data = await file.read(MAX + 1)
    f = await asyncio.to_thread(S(request).files.add, file.filename or "file", data, file.content_type or "")
    return {"file": Files.out(f)}


@router.get("/files/{fid}")
async def download(fid: str, request: Request) -> FileResponse:
    f, p = S(request).files.get(fid)
    # only pictures and PDFs open in the browser; text is never served as anything a browser would run
    how = "inline" if f["kind"] in ("image", "pdf") else "attachment"
    return FileResponse(p, media_type=f["mime"], headers={"Content-Disposition": f"{how}; filename*=UTF-8''{quote(f['name'])}",
                                                         "Cache-Control": "private, max-age=86400, immutable",
                                                         "Content-Security-Policy": "default-src 'none'; sandbox"})


# -------------------------------------------------------------------- runs


class DecisionIn(BaseModel):
    call_id: str
    decision: str


@router.get("/runs/{rid}/stream")
async def run_stream(rid: str, request: Request) -> StreamingResponse:
    runs: Runs = S(request).runs
    runs.get(rid)

    async def gen() -> AsyncIterator[str]:
        async for e in runs.watch(rid):
            yield sse(e)

    return StreamingResponse(gen(), media_type="text/event-stream", headers=SSE)


@router.post("/runs/{rid}/stop")
async def run_stop(rid: str, request: Request) -> dict[str, Any]:
    S(request).runs.stop(rid)
    return {"ok": True}


@router.post("/runs/{rid}/tool")
async def run_tool(rid: str, body: DecisionIn, request: Request) -> dict[str, Any]:
    S(request).runs.decide(rid, body.call_id, body.decision)
    return {"ok": True}


# -------------------------------------------------------------------- connectors


class ConnectorIn(BaseModel):
    name: str | None = Field(None, max_length=60)
    url: str | None = Field(None, max_length=500)
    key: str | None = Field(None, max_length=4000)
    auth: str | None = None
    header_name: str | None = Field(None, max_length=60)
    color: str | None = Field(None, pattern=r"^#[0-9A-Fa-f]{6}$")
    enabled: bool | None = None
    default_on: bool | None = None


class PoliciesIn(BaseModel):
    policies: dict[str, str]


def _con(request: Request) -> Connectors:
    return S(request).connectors


@router.get("/connectors")
async def connectors(request: Request) -> dict[str, Any]:
    c = _con(request)
    return {"connectors": [c.out(r) for r in S(request).db.q("SELECT * FROM connectors ORDER BY name COLLATE NOCASE")],
            "catalog": await c.catalog()}


@router.post("/connectors")
async def connector_add(b: ConnectorIn, request: Request) -> dict[str, Any]:
    c = _con(request)
    return {"connector": c.out(await c.add(b.name or "", b.url or "", b.key or "", b.auth or "bearer", b.header_name or "", b.color or ""))}


@router.patch("/connectors/{cid}")
async def connector_edit(cid: int, b: ConnectorIn, request: Request) -> dict[str, Any]:
    return {"connector": _con(request).out(await _con(request).change(cid, b.model_dump(exclude_unset=True)))}


@router.patch("/connectors/{cid}/tools")
async def connector_tools(cid: int, b: PoliciesIn, request: Request) -> dict[str, Any]:
    return {"connector": _con(request).out(_con(request).set_policies(cid, b.policies))}


@router.post("/connectors/{cid}/refresh")
async def connector_refresh(cid: int, request: Request) -> dict[str, Any]:
    return {"connector": _con(request).out(await _con(request).refresh(cid))}


@router.delete("/connectors/{cid}")
async def connector_remove(cid: int, request: Request) -> dict[str, Any]:
    _con(request).remove(cid)
    return {"ok": True}


# -------------------------------------------------------------------- cloud providers


class ProviderIn(BaseModel):
    name: str | None = Field(None, max_length=60)
    base_url: str | None = Field(None, max_length=500)
    key: str | None = Field(None, max_length=4000)
    enabled: bool | None = None
    models: list[str] | None = None


@router.get("/providers")
async def providers(request: Request) -> dict[str, Any]:
    m: Models = S(request).models
    return {"providers": [m.provider_out(p) for p in S(request).db.q("SELECT * FROM providers ORDER BY id")], "templates": TEMPLATES}


@router.post("/providers")
async def provider_add(b: ProviderIn, request: Request) -> dict[str, Any]:
    m: Models = S(request).models
    return {"provider": m.provider_out(await m.add_provider(b.name or "", b.base_url or "", b.key or ""))}


@router.patch("/providers/{pid}")
async def provider_edit(pid: int, b: ProviderIn, request: Request) -> dict[str, Any]:
    from .engine import clean_base  # noqa: PLC0415
    m: Models = S(request).models
    m.provider(pid)
    new: dict[str, Any] = {}
    if b.name:
        new["name"] = b.name.strip()
    if b.base_url:
        new["base_url"] = clean_base(b.base_url)
    if b.key is not None:
        new["secret"] = m.vault.lock(b.key.strip())
    if b.enabled is not None:
        new["enabled"] = int(b.enabled)
    if b.models is not None:
        new["shown"] = jdump(b.models)
    S(request).db.update("providers", pid, new)
    if "base_url" in new or "secret" in new:
        return {"provider": m.provider_out(await m.refresh_provider(pid))}
    S(request).bus.publish({"type": "models"})
    return {"provider": m.provider_out(m.provider(pid))}


@router.post("/providers/{pid}/refresh")
async def provider_refresh(pid: int, request: Request) -> dict[str, Any]:
    m: Models = S(request).models
    return {"provider": m.provider_out(await m.refresh_provider(pid))}


@router.delete("/providers/{pid}")
async def provider_delete(pid: int, request: Request) -> dict[str, Any]:
    S(request).models.provider(pid)
    S(request).db.x("DELETE FROM providers WHERE id=?", (pid,))
    S(request).bus.publish({"type": "models"})
    return {"ok": True}


# -------------------------------------------------------------------- live stream


@router.get("/stream")
async def stream(request: Request) -> StreamingResponse:
    bus, auth, token = S(request).bus, S(request).auth, bearer(request)

    async def gen() -> AsyncIterator[str]:
        q = bus.subscribe()
        try:
            yield sse({"type": "hello"})
            while True:
                try:
                    yield sse(await asyncio.wait_for(q.get(), 20))
                except asyncio.TimeoutError:
                    if not auth.check(token):            # signed out elsewhere: stop talking
                        return
                    yield sse(None)
        finally:
            bus.unsubscribe(q)

    return StreamingResponse(gen(), media_type="text/event-stream", headers=SSE)
