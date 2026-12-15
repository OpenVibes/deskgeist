"""Connectors: the MCP servers a chat can use (your own apps, or any other streamable HTTP MCP server).

Small local models drown in tool lists: ten apps with twenty tools each would fill a 16k context before the
first question. So schemas are slimmed (one-sentence descriptions, no titles or null unions), and when the
tools of a chat's connectors still take more than a third of the context, the model only sees the list of apps
and one `open_app` tool; see `ToolBox` in toolbox.py.
"""

from __future__ import annotations

import asyncio
import base64
import contextlib
import json
import re
import time
from datetime import timedelta
from typing import Any
from urllib.parse import urlsplit

import httpx
from mcp import ClientSession, types
from mcp.client.streamable_http import streamablehttp_client

from .bus import Bus
from .catalog import APPS
from .config import Settings
from .db import DB, GeistError, Invalid, NotFound, Upstream, iso, jdump, jload
from .secret import Vault

READS = re.compile(r"^(list|get|search|read|find|show|recent|discover|check|lookup|query|compare|count|describe|fetch|view|"
                   r"browse|who|whoami|what|status|stats|overview|health|ask_notes|storage)(_|$)|_(overview|status|usage|stats|info|list)$")
SEP = "__"


def slugify(name: str) -> str:
    return re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")[:20] or "app"


def short(text: str, limit: int) -> str:
    """The first sentences of a description that fit in `limit` characters."""
    text = re.sub(r"\s+", " ", (text or "").split("\n\n")[0].split("Args:")[0]).strip()
    if len(text) <= limit:
        return text
    cut = text[:limit]
    end = max(cut.rfind(". "), cut.rfind("; "))
    return cut[:end + 1] if end > limit * 0.4 else cut.rsplit(" ", 1)[0] + "…"


def slim_schema(s: Any, defs: dict[str, Any] | None = None, depth: int = 0, desc: int = 90) -> dict[str, Any]:
    """A JSON schema with only what a model needs to fill it in."""
    if not isinstance(s, dict) or depth > 5:
        return {}
    defs = defs or s.get("$defs") or s.get("definitions") or {}
    if "$ref" in s:
        return slim_schema(defs.get(s["$ref"].rsplit("/", 1)[-1], {}), defs, depth + 1, desc)
    for k in ("anyOf", "oneOf"):
        if k in s:
            real = [x for x in s[k] if x.get("type") != "null"]
            if len(real) == 1:
                return slim_schema({**real[0], **{a: s[a] for a in ("description",) if a in s}}, defs, depth, desc)
            return {"anyOf": [slim_schema(x, defs, depth + 1, desc) for x in real[:4]]}
    out: dict[str, Any] = {k: s[k] for k in ("type", "enum", "const") if k in s}
    if s.get("description") and depth:
        out["description"] = short(s["description"], desc)
    if s.get("properties"):
        out["properties"] = {k: slim_schema(v, defs, depth + 1, desc) for k, v in s["properties"].items()}
        if s.get("required"):
            out["required"] = s["required"]
    if isinstance(s.get("items"), dict):
        out["items"] = slim_schema(s["items"], defs, depth + 1, desc)
    return out


def failure(e: BaseException) -> str:
    """The useful part of whatever the MCP client raised (often an exception group)."""
    todo, seen = [e], []
    while todo:
        x = todo.pop()
        if isinstance(x, BaseExceptionGroup):
            todo.extend(x.exceptions)
        else:
            seen.append(x)
    for x in seen:
        if isinstance(x, GeistError):
            return x.detail
        if isinstance(x, httpx.HTTPStatusError):
            c = x.response.status_code
            return {401: "It refused the key.", 403: "The key isn't allowed to do that.", 404: "There's no MCP server at that address."
                    }.get(c, f"It answered {c}.")
        if isinstance(x, httpx.ConnectError):
            return "Nothing answers at that address."
        if isinstance(x, (httpx.TimeoutException, TimeoutError, asyncio.TimeoutError)):
            return "It took too long to answer."
    x = seen[0] if seen else e
    return str(x)[:300] or type(x).__name__


class Connectors:
    def __init__(self, db: DB, bus: Bus, vault: Vault, settings: Settings) -> None:
        self.db, self.bus, self.vault, self.settings = db, bus, vault, settings
        self._found: tuple[float, set[str]] = (0.0, set())

    # ---------------------------------------------------------------- the MCP client

    def _headers(self, c: dict[str, Any]) -> dict[str, str]:
        key = self.vault.open(c.get("secret"))
        if not key or c["auth"] == "none":
            return {}
        return {c["header_name"]: key} if c["auth"] == "header" and c["header_name"] else {"Authorization": f"Bearer {key}"}

    @contextlib.asynccontextmanager
    async def _session(self, c: dict[str, Any], timeout: float = 20):  # type: ignore[no-untyped-def]
        async with streamablehttp_client(c["url"], headers=self._headers(c), timeout=timeout, sse_read_timeout=600) as (r, w, _):
            async with ClientSession(r, w, read_timeout_seconds=timedelta(seconds=timeout),
                                     client_info=types.Implementation(name="Deskgeist", version="1")) as s:
                init = await s.initialize()
                yield s, init

    async def probe(self, c: dict[str, Any]) -> dict[str, Any]:
        """Connect, read the instructions and the tool list."""
        try:
            async with asyncio.timeout(30):
                async with self._session(c) as (s, init):
                    tools, cursor = [], None
                    while True:
                        page = await s.list_tools(cursor)
                        tools += page.tools
                        cursor = page.nextCursor
                        if not cursor or len(tools) > 400:
                            break
                    rows = []
                    for t in tools:
                        hint = t.annotations.readOnlyHint if t.annotations else None
                        rows.append({"name": t.name, "title": (t.title or (t.annotations.title if t.annotations else "") or
                                                               t.name.replace("_", " ").capitalize()),
                                     "description": t.description or "", "schema": t.inputSchema or {"type": "object"},
                                     "writes": not (hint if hint is not None else bool(READS.search(t.name)))})
                    return {"about": (init.instructions or "")[:6000], "tools": rows, "server": init.serverInfo.name}
        except asyncio.CancelledError:
            raise
        except BaseException as e:  # noqa: BLE001
            raise Upstream(failure(e)) from None

    async def call(self, c: dict[str, Any], tool: str, args: dict[str, Any], timeout: float = 180) -> dict[str, Any]:
        """Run one tool → {ok, text, images:[(mime, bytes)]}."""
        try:
            async with self._session(c, timeout) as (s, _):
                r = await s.call_tool(tool, args)
        except asyncio.CancelledError:
            raise
        except BaseException as e:  # noqa: BLE001
            return {"ok": False, "text": failure(e), "images": []}
        texts, images = [], []
        for b in r.content:
            if isinstance(b, types.TextContent):
                texts.append(b.text)
            elif isinstance(b, types.ImageContent):
                with contextlib.suppress(ValueError):
                    images.append((b.mimeType, base64.b64decode(b.data)))
            elif isinstance(b, types.EmbeddedResource) and isinstance(b.resource, types.TextResourceContents):
                texts.append(b.resource.text)
            elif isinstance(b, types.ResourceLink):
                texts.append(f"[{b.name}]({b.uri})")
        text = "\n".join(texts).strip()
        if not text and r.structuredContent:
            text = json.dumps(r.structuredContent, ensure_ascii=False)
        return {"ok": not r.isError, "text": text, "images": images}

    # ---------------------------------------------------------------- rows

    def row(self, cid: int) -> dict[str, Any]:
        c = self.db.one("SELECT * FROM connectors WHERE id=?", (cid,))
        if not c:
            raise NotFound("No such connector.")
        return c

    def rows(self, ids: list[int] | None = None) -> list[dict[str, Any]]:
        """Connectors a chat may use: the given ones, or those on by default. Switched-off ones never count."""
        rows = self.db.q("SELECT * FROM connectors WHERE enabled=1 ORDER BY name COLLATE NOCASE")
        return [c for c in rows if (c["default_on"] if ids is None else c["id"] in ids)]

    @staticmethod
    def policy(c: dict[str, Any], tool: dict[str, Any]) -> str:
        return (jload(c["policies"], {}) or {}).get(tool["name"]) or ("ask" if tool["writes"] else "allow")

    @staticmethod
    def function(c: dict[str, Any], t: dict[str, Any]) -> dict[str, Any]:
        """The tool as the model sees it."""
        params = slim_schema(t["schema"])
        params.setdefault("type", "object")
        params.setdefault("properties", {})
        return {"name": (c["slug"] + SEP + t["name"])[:64], "description": short(t["description"], 240) or t["title"],
                "parameters": params}

    def out(self, c: dict[str, Any]) -> dict[str, Any]:
        tools = jload(c["tools"], [])
        fns = [self.function(c, t) for t in tools if self.policy(c, t) != "off"]
        return {"id": c["id"], "name": c["name"], "url": c["url"], "color": c["color"] or "#8E968F", "enabled": bool(c["enabled"]),
                "default_on": bool(c["default_on"]), "auth": c["auth"], "header_name": c["header_name"], "has_key": bool(c["secret"]),
                "status": c["status"], "error": c["error"], "about": short(c["about"], 400),
                "tools": [{"name": t["name"], "title": t["title"], "description": short(t["description"], 300), "writes": t["writes"],
                           "policy": self.policy(c, t)} for t in tools],
                "tokens": sum(len(jdump(f)) for f in fns) // 4, "checked_at": iso(c["checked_at"])}

    @staticmethod
    def _check(c: dict[str, Any]) -> None:
        u = urlsplit(c["url"])
        if u.scheme not in ("http", "https") or not u.hostname:
            raise Invalid("The address must start with http:// or https://, for example http://127.0.0.1:8800/mcp.")
        if c["auth"] not in ("bearer", "header", "none"):
            raise Invalid("auth must be bearer, header or none.")
        if c["auth"] == "header" and not re.fullmatch(r"[A-Za-z0-9-]{1,60}", c["header_name"] or ""):
            raise Invalid("Give the name of the header that carries the key, for example X-API-Key.")

    async def add(self, name: str, url: str, key: str = "", auth: str = "bearer", header_name: str = "", color: str = "") -> dict[str, Any]:
        name = (name or "").strip()[:60]
        if not name:
            raise Invalid("Give the connector a name.")
        slug = base = slugify(name)
        n = 2
        while self.db.val("SELECT 1 FROM connectors WHERE slug=?", (slug,)):
            slug, n = f"{base}_{n}", n + 1
        known = next((a for a in APPS if a["slug"].replace("-", "_") == base), None)
        c = {"slug": slug, "name": name, "url": (url or "").strip(), "auth": auth or "bearer", "header_name": header_name.strip(),
             "secret": self.vault.lock(key.strip()), "color": color or (str(known["color"]) if known else "")}
        self._check(c)
        got = await self.probe(c)
        now = time.time()
        cid = self.db.x("INSERT INTO connectors(slug,name,url,auth,header_name,secret,color,status,about,tools,checked_at,created_at) "
                        "VALUES(?,?,?,?,?,?,?,'ok',?,?,?,?)", (c["slug"], name, c["url"], c["auth"], c["header_name"], c["secret"],
                                                              c["color"], got["about"], jdump(got["tools"]), now, now)).lastrowid
        self.bus.publish({"type": "connectors"})
        return self.row(cid)

    async def change(self, cid: int, v: dict[str, Any]) -> dict[str, Any]:
        c = self.row(cid)
        new: dict[str, Any] = {k: v[k] for k in ("url", "auth", "header_name", "color") if v.get(k) is not None}
        if v.get("name"):
            new["name"] = v["name"].strip()[:60]
        for k in ("enabled", "default_on"):
            if v.get(k) is not None:
                new[k] = int(bool(v[k]))
        if v.get("key") is not None:
            new["secret"] = self.vault.lock(v["key"].strip())
        self._check({**c, **new})
        self.db.update("connectors", cid, new)
        if {"url", "auth", "header_name", "secret"} & set(new):
            return await self.refresh(cid)
        self.bus.publish({"type": "connectors"})
        return self.row(cid)

    def set_policies(self, cid: int, policies: dict[str, str]) -> dict[str, Any]:
        c = self.row(cid)
        names = {t["name"] for t in jload(c["tools"], [])}
        cur = jload(c["policies"], {}) or {}
        for k, p in policies.items():
            if p not in ("allow", "ask", "off"):
                raise Invalid("A tool can be allow, ask or off.")
            if k in names:
                cur[k] = p
        self.db.update("connectors", cid, {"policies": jdump(cur)})
        self.bus.publish({"type": "connectors"})
        return self.row(cid)

    async def refresh(self, cid: int) -> dict[str, Any]:
        c = self.row(cid)
        try:
            got = await self.probe(c)
            self.db.update("connectors", cid, {"status": "ok", "error": None, "about": got["about"], "tools": jdump(got["tools"]),
                                               "checked_at": time.time()})
        except GeistError as e:
            self.db.update("connectors", cid, {"status": "error", "error": e.detail, "checked_at": time.time()})
        self.bus.publish({"type": "connectors"})
        return self.row(cid)

    def remove(self, cid: int) -> None:
        self.row(cid)
        self.db.x("DELETE FROM connectors WHERE id=?", (cid,))
        self.bus.publish({"type": "connectors"})

    # ---------------------------------------------------------------- the catalogue

    def _url(self, a: dict[str, Any]) -> str:
        return self.settings.app_urls.get(str(a["slug"])) or f"http://{self.settings.app_host}:{a['port']}/mcp"

    async def catalog(self) -> list[dict[str, Any]]:
        async def up(a: dict[str, Any]) -> str | None:
            u = urlsplit(self._url(a))
            with contextlib.suppress(Exception):
                _, w = await asyncio.wait_for(asyncio.open_connection(u.hostname, u.port or (443 if u.scheme == "https" else 80)), 0.8)
                w.close()
                return str(a["slug"])
            return None

        at, found = self._found
        if time.monotonic() - at > 20:
            found = {s for s in await asyncio.gather(*(up(a) for a in APPS)) if s}
            self._found = (time.monotonic(), found)
        have = {c["slug"] for c in self.db.q("SELECT slug FROM connectors")}
        rows = [{**{k: a[k] for k in ("slug", "name", "about", "color", "key_prefix", "key_where")}, "url": self._url(a),
                 "found": a["slug"] in found, "connected": slugify(str(a["name"])) in have} for a in APPS]
        return sorted(rows, key=lambda r: not r["found"])
