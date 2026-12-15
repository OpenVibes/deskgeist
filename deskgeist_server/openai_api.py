"""The OpenAI wire format at /v1, so editors, scripts and other apps can use the local models with a Deskgeist key.

Requests go through the same per-model settings as the app. That matters: an engine reloads a model when its
context size changes, so two programs with different ideas would keep throwing it out of memory.
"""

from __future__ import annotations

import json
import re
import secrets
import time
from typing import Any, AsyncIterator

from fastapi import APIRouter, Depends, Request
from fastapi.responses import JSONResponse, StreamingResponse

from .db import GeistError, Invalid, jdump
from .deps import any_key
from .engine import args_of
from .models import Models
from .options import clean

router = APIRouter(prefix="/v1", dependencies=[Depends(any_key)], tags=["openai"])


def _neutral(messages: list[dict[str, Any]]) -> list[dict[str, Any]]:
    out, names = [], {}
    for m in messages:
        if not isinstance(m, dict) or m.get("role") not in ("system", "developer", "user", "assistant", "tool"):
            raise Invalid("Each message needs a role: system, user, assistant or tool.")
        content, images = m.get("content") or "", []
        if isinstance(content, list):
            texts = []
            for p in content:
                if p.get("type") == "text":
                    texts.append(p.get("text") or "")
                elif p.get("type") == "image_url":
                    url = (p.get("image_url") or {}).get("url", "")
                    got = re.match(r"data:image/[\w.+-]+;base64,(.+)", url, re.S)
                    if not got:
                        raise Invalid("Send pictures as data: URLs; Deskgeist doesn't fetch links.")
                    images.append(got[1])
            content = "\n".join(texts)
        n: dict[str, Any] = {"role": "system" if m["role"] == "developer" else m["role"], "content": content, "images": images}
        if m.get("tool_calls"):
            n["calls"] = [{"id": c.get("id", ""), "name": c["function"]["name"], "args": args_of(c["function"].get("arguments"))}
                          for c in m["tool_calls"]]
            names.update({c["id"]: c["name"] for c in n["calls"]})
        if m["role"] == "tool":
            n.update(call_id=m.get("tool_call_id", ""), name=names.get(m.get("tool_call_id", ""), m.get("name") or ""))
        out.append(n)
    return out


@router.get("/models")
async def models(request: Request) -> dict[str, Any]:
    got = await request.app.state.models.list()
    return {"object": "list", "data": [{"id": m["id"], "object": "model", "created": 0, "owned_by": m["provider_name"]} for m in got["models"]]}


@router.post("/chat/completions", response_model=None)
async def completions(request: Request) -> Any:
    try:
        b = await request.json()
    except ValueError:
        raise Invalid("The body must be JSON.") from None
    m: Models = request.app.state.models
    model = b.get("model") or ""
    info = await m.get(m.default_model if model in ("", "default") else model)
    mid = info["id"]
    over = {k: b.get(k) for k in ("temperature", "top_p", "seed", "presence_penalty", "frequency_penalty", "stop")}
    over["max_tokens"] = b.get("max_completion_tokens") or b.get("max_tokens")
    if b.get("reasoning_effort"):
        over["think"] = b["reasoning_effort"] not in ("none", "minimal")
    s = m.resolve(mid, clean(over))
    if info["max_ctx"]:
        s["ctx"] = min(s["ctx"], info["max_ctx"])
    tools = [{k: t["function"].get(k) for k in ("name", "description", "parameters") if t["function"].get(k) is not None}
             for t in b.get("tools") or [] if t.get("type") == "function"] if b.get("tool_choice") != "none" else []
    rf = b.get("response_format") or {}
    fmt = (rf.get("json_schema") or {}).get("schema") if rf.get("type") == "json_schema" else "json" if rf.get("type") == "json_object" else None
    adapter, wire = m.adapter(mid)
    events = adapter.chat(wire, _neutral(b.get("messages") or []), tools, s, info["caps"], fmt)
    rid, created = "chatcmpl-" + secrets.token_hex(12), int(time.time())
    base = {"id": rid, "created": created, "model": mid}

    def usage(d: dict[str, Any]) -> dict[str, int]:
        p, c = d.get("prompt_tokens") or 0, d.get("tokens") or 0
        return {"prompt_tokens": p, "completion_tokens": c, "total_tokens": p + c}

    if not b.get("stream"):
        text, think, calls, end = "", "", [], {}
        async for e in events:
            text += e.get("text", "")
            think += e.get("thinking", "")
            if "call" in e:
                calls.append(e["call"])
            end = e.get("done", end)
        msg: dict[str, Any] = {"role": "assistant", "content": text or None if calls else text}
        if think:
            msg["reasoning_content"] = think
        if calls:
            msg["tool_calls"] = [{"id": c["id"], "type": "function", "function": {"name": c["name"], "arguments": jdump(c["args"])}} for c in calls]
        return JSONResponse({**base, "object": "chat.completion", "usage": usage(end), "choices": [
            {"index": 0, "message": msg, "finish_reason": "tool_calls" if calls else end.get("reason", "stop")}]})

    async def gen() -> AsyncIterator[str]:
        def chunk(delta: dict[str, Any], finish: str | None = None, **more: Any) -> str:
            return "data: " + json.dumps({**base, "object": "chat.completion.chunk",
                                          "choices": [{"index": 0, "delta": delta, "finish_reason": finish}], **more}, ensure_ascii=False) + "\n\n"

        n, end = 0, {}
        try:
            yield chunk({"role": "assistant", "content": ""})
            async for e in events:
                if "text" in e:
                    yield chunk({"content": e["text"]})
                elif "thinking" in e:
                    yield chunk({"reasoning_content": e["thinking"]})
                elif "call" in e:
                    c = e["call"]
                    yield chunk({"tool_calls": [{"index": n, "id": c["id"], "type": "function",
                                                 "function": {"name": c["name"], "arguments": jdump(c["args"])}}]})
                    n += 1
                else:
                    end = e["done"]
            yield chunk({}, "tool_calls" if n else end.get("reason", "stop"), usage=usage(end))
        except GeistError as e:
            yield "data: " + json.dumps({"error": {"message": e.detail, "type": "server_error"}}) + "\n\n"
        yield "data: [DONE]\n\n"

    return StreamingResponse(gen(), media_type="text/event-stream", headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"})


@router.post("/embeddings")
async def embeddings(request: Request) -> Any:
    b = await request.json()
    inputs = b.get("input")
    inputs = [inputs] if isinstance(inputs, str) else list(inputs or [])
    m: Models = request.app.state.models
    info = await m.get(b.get("model") or "")
    if info["provider"] != "local":
        raise Invalid("Embeddings come from local models only.")
    d = await m.engine.embed(info["id"], [str(x) for x in inputs])
    n = d.get("prompt_eval_count") or 0
    return {"object": "list", "model": info["id"], "usage": {"prompt_tokens": n, "total_tokens": n},
            "data": [{"object": "embedding", "index": i, "embedding": v} for i, v in enumerate(d.get("embeddings") or [])]}
