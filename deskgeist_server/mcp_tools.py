"""MCP server at /mcp (streamable HTTP, Bearer dgk_ API key with full scope, mcp<2).

Other agents use it to hand small jobs to the local model, which costs nothing per request, and to look things up
in the owner's chats.
"""

from __future__ import annotations

import asyncio
import json
from typing import Any

from fastapi import FastAPI
from mcp.server.fastmcp import FastMCP
from mcp.server.fastmcp.exceptions import ToolError
from mcp.server.transport_security import TransportSecuritySettings
from mcp.types import ToolAnnotations
from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Receive, Scope, Send

from .chats import text_of
from .db import GeistError

INSTRUCTIONS = """Deskgeist runs language models on the user's own machine and keeps their chats with them.
- `ask` hands a prompt to a local model and returns its answer. It is free and private, and good for summaries,
  drafts, rewriting, classifying and questions about the user's own apps: with use_apps=true the model can use the
  apps the user connected (changes still wait for the user's OK in Deskgeist). It shows up as a chat the user can read.
- `search_chats` and `read_chat` look through earlier conversations."""


class McpAuth:
    def __init__(self, fastapi_app: FastAPI, target: ASGIApp) -> None:
        self.fastapi_app, self.target = fastapi_app, target

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        headers = {k.decode("latin1").lower(): v.decode("latin1") for k, v in scope.get("headers", [])}
        h = headers.get("authorization", "")
        got = self.fastapi_app.state.auth.check(h[7:].strip()) if h.lower().startswith("bearer ") else None
        if not got or got[1]["scope"] != "full":
            await JSONResponse({"detail": "Send a full dgk_ API key as a bearer token."}, status_code=401)(scope, receive, send)
            return
        await self.target(dict(scope, path="/", raw_path=b"/", root_path=""), receive, send)


def create_mcp(app: FastAPI) -> tuple[FastMCP, ASGIApp]:
    mcp = FastMCP(name="Deskgeist", instructions=INSTRUCTIONS, stateless_http=True, streamable_http_path="/",
                  transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False))
    st = app.state
    look = ToolAnnotations(readOnlyHint=True)

    def text(v: Any) -> str:
        return json.dumps(v, ensure_ascii=False, default=str)

    @mcp.tool(annotations=look, description="Models the user can run: id, size, abilities, whether it is in GPU memory now, and the default.")
    async def list_models() -> str:
        got = await st.models.list()
        return text({"default": got["default_model"], "models": [
            {"id": m["id"], "size_gb": round(m["size"] / 1e9, 1) if m["size"] else None, "can": m["caps"], "loaded": bool(m["loaded"]),
             "cloud": m["cloud"]} for m in got["models"]]})

    @mcp.tool(description="Ask a local model and wait for the answer. chat_id continues an earlier chat. use_apps lets it use the user's "
                          "connected apps. think=true is slower and better at hard questions. Returns the answer and its chat_id.")
    async def ask(prompt: str, model: str = "", instructions: str = "", chat_id: int | None = None, use_apps: bool = False,
                  think: bool = False, timeout_seconds: int = 300) -> str:
        body: dict[str, Any] = {"text": prompt, "model": model or None, "chat_id": chat_id}
        if chat_id is None:
            body["settings"] = {"think": think, "system": instructions}
            if not use_apps:
                body["connectors"] = []
        try:
            run, _ = st.runs.send(body)
        except GeistError as e:
            raise ToolError(e.detail) from e
        try:
            await asyncio.wait_for(run.done.wait(), max(5, min(timeout_seconds, 1800)))
        except asyncio.TimeoutError:
            wait = "It is waiting for the user to allow a change in Deskgeist." if run.state == "approval" else "It is still writing."
            return text({"chat_id": run.chat_id, "status": run.state, "note": wait + " Read it later with read_chat."})
        m = run.message
        if m["status"] == "error":
            raise ToolError(m["error"] or "The model failed.")
        return text({"chat_id": run.chat_id, "model": m["model"], "answer": text_of(m["parts"]), "status": m["status"]})

    @mcp.tool(annotations=look, description="The user's recent chats, newest first.")
    async def list_chats(limit: int = 20) -> str:
        return text([{k: c[k] for k in ("id", "title", "model", "updated_at", "snippet")} for c in st.chats.list(limit=max(1, min(limit, 100)))["chats"]])

    @mcp.tool(annotations=look, description="Find chats whose title or messages contain these words.")
    async def search_chats(query: str, limit: int = 20) -> str:
        return text([{k: c[k] for k in ("id", "title", "updated_at", "snippet")} for c in st.chats.list(query, limit=max(1, min(limit, 100)))["chats"]])

    @mcp.tool(annotations=look, description="Read one chat as Markdown.")
    async def read_chat(chat_id: int) -> str:
        try:
            return st.chats.markdown(chat_id)
        except GeistError as e:
            raise ToolError(e.detail) from e

    return mcp, McpAuth(app, mcp.streamable_http_app())


