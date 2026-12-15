"""A throwaway server for layout checks, screenshots and tests: a pretend engine, three made-up apps behind real MCP
endpoints, and a few finished chats. Nothing here touches a real model or a real app.

Sign in with demo@example.com / demo-password-1. DESKGEIST_DEMO_SPEED sets the seconds per word (default 0.02).
"""

from __future__ import annotations

import asyncio
import json
import os
import re
import secrets
import tempfile
import time
from contextlib import AsyncExitStack, suppress
from pathlib import Path
from typing import Any, AsyncIterator

from fastapi import FastAPI
from mcp.server.fastmcp import FastMCP
from mcp.server.transport_security import TransportSecuritySettings
from mcp.types import ToolAnnotations
from starlette.routing import Route

from .config import Settings
from .db import NotFound, jdump
from .engine import Ollama

EMAIL, PASSWORD = "demo@example.com", "demo-password-1"
GB = 10**9
LIBRARY: dict[str, dict[str, Any]] = {
    "qwen3.5:9b": {"size": 6_550_825_373, "family": "qwen35", "params": "9.0B", "quant": "Q4_K_M", "ctx": 262144, "caps": ["completion", "vision", "tools", "thinking"]},
    "llama3.2:3b": {"size": 2_019_392_628, "family": "llama", "params": "3.2B", "quant": "Q4_K_M", "ctx": 131072, "caps": ["completion", "tools"]},
    "gemma4:e4b": {"size": 6_583_656_264, "family": "gemma4", "params": "E4B", "quant": "Q4_K_M", "ctx": 131072, "caps": ["completion", "vision", "tools", "thinking"]},
    "gpt-oss:20b": {"size": 13_793_441_427, "family": "gptoss", "params": "20.9B", "quant": "MXFP4", "ctx": 131072, "caps": ["completion", "tools", "thinking"]},
    "nomic-embed-text:latest": {"size": 274_302_030, "family": "nomic-bert", "params": "137M", "quant": "F16", "ctx": 2048, "caps": ["embedding"]},
}

SITES = """| App | State | Uptime (7 days) |
|---|---|---|
| Photo library | live | 100% |
| Notes | live | 99.9% |
| Film shelf | **down** since 14:02 | 97.1% |
| Recipe box | live | 100% |"""
ANSWERS = {
    "sites": f"One of your four apps is down.\n\n{SITES}\n\nFilm shelf stopped answering at 14:02 with a connection error, so its container has probably "
             "exited. Everything else is fine.",
    "note": "Done. The packing list is a new page in Paperloft under **Trips**, with 9 items grouped into clothes, camera and papers.",
    "shop": "The cheapest 1 TB drive on your *Home server* board is the **Northwind N2 at ₹5,290** from Pixel Depot. The same drive is ₹5,640 at Circuit House.",
    "code": "Read the file once and keep a running count:\n\n```python\nfrom collections import Counter\nfrom pathlib import Path\n\n\ndef top_words(path: str, n: int = 10) "
            "-> list[tuple[str, int]]:\n    words = Path(path).read_text().lower().split()\n    return Counter(words).most_common(n)\n```\n\n"
            "`Counter.most_common` sorts for you. For files bigger than memory, loop over the lines and call `update` on the counter instead.",
    "default": "A context window is how much text a model can see at once: your instructions, the tools it may use, the chat so far and the answer it is writing.\n\n"
               "- **Small window:** fast, light on memory, forgets early messages sooner.\n- **Big window:** remembers more, needs more memory, reads slower.\n\n"
               "On an 8 GB card, 16k tokens is a good middle: about 40 pages, with the whole model still on the GPU.",
}


class FakeOllama(Ollama):
    """Answers by keyword, at a believable speed."""

    def __init__(self, speed: float) -> None:
        super().__init__("http://127.0.0.1:9")
        self.speed, self.have = speed, dict(LIBRARY)
        self.loaded: dict[str, int] = {}
        self.seen: list[dict[str, Any]] = []

    async def version(self) -> str:
        return "0.40.11"

    async def tags(self) -> list[dict[str, Any]]:
        return [{"name": n, "digest": n, "size": m["size"], "details": {"family": m["family"], "parameter_size": m["params"],
                 "quantization_level": m["quant"]}} for n, m in self.have.items()]

    async def ps(self) -> list[dict[str, Any]]:
        return [{"name": n, "size": int(self.have[n]["size"] * 0.92), "size_vram": int(min(self.have[n]["size"] * 0.92, 7.2 * GB)),
                 "context_length": c, "expires_at": None} for n, c in self.loaded.items() if n in self.have]

    async def show(self, name: str) -> dict[str, Any]:
        m = self.have.get(name)
        if not m:
            raise NotFound(f"model '{name}' not found")
        return {"model_info": {f"{m['family']}.context_length": m["ctx"]}, "capabilities": m["caps"], "details": {"family": m["family"]},
                "parameters": "temperature 1\ntop_k 20\ntop_p 0.95", "license": "Apache License 2.0"}

    async def load(self, name: str, s: dict[str, Any]) -> None:
        await self.show(name)
        await asyncio.sleep(self.speed * 60)
        self.loaded = {name: s["ctx"]}

    async def unload(self, name: str) -> None:
        self.loaded.pop(name, None)

    async def delete(self, name: str) -> None:
        self.have.pop(name, None)

    async def embed(self, name: str, inputs: list[str]) -> dict[str, Any]:
        return {"embeddings": [[0.1, 0.2, 0.3] for _ in inputs], "prompt_eval_count": len(inputs)}

    async def pull(self, name: str) -> AsyncIterator[dict[str, Any]]:  # type: ignore[override]
        if "missing" in name:
            raise NotFound("pull model manifest: file does not exist")
        total = 3_324_173_757
        for i in range(41):
            yield {"status": "pulling", "digest": "sha256:x", "total": total, "completed": total * i // 40}
            await asyncio.sleep(self.speed * 12)
        self.have[name] = {"size": total, "family": "qwen35", "params": "4B", "quant": "Q4_K_M", "ctx": 262144, "caps": ["completion", "tools", "vision"]}
        yield {"status": "success"}

    async def chat(self, model, messages, tools, s, caps, fmt=None):  # type: ignore[no-untyped-def, override]
        self.seen.append({"messages": messages, "tools": tools, "s": s})
        if model not in self.loaded:
            await self.load(model, s)
        t0, n = time.monotonic(), 0
        prompt = sum(len(m.get("content") or "") for m in messages) // 4 + sum(len(jdump(t)) for t in tools) // 4
        user = next(m["content"] for m in reversed(messages) if m["role"] == "user")
        low, names = user.lower(), {t["name"] for t in tools}
        after = messages[-1]["role"] == "tool"
        if low.startswith("give this conversation a title"):
            q = low.split("user:")[1]
            yield {"text": "Server check" if "site" in q or "down" in q else "Packing list" if "note" in q else "Cheapest 1 TB drive" if "cheap" in q
                   else "Counting words in Python" if "python" in q else "What a context window is"}
            yield {"done": {"prompt_tokens": 60, "tokens": 5, "tps": 42.0, "load_ms": 0, "reason": "stop"}}
            return
        if s.get("think") and not after:
            for w in re.findall(r"\S+\s*", "The user wants something specific. I should check which app knows this, and then answer with what it says. "):
                yield {"thinking": w}
                await asyncio.sleep(self.speed)
        want = next(((k, t, a) for k, t, a in (("down", "webyard__list_sites", {}), ("site", "webyard__list_sites", {}),
                     ("cheap", "smartshop__list_products", {"collection": "Home server"}),
                     ("note", "paperloft__create_page", {"title": "Packing list", "parent": "Trips", "body": "## Clothes\n- 4 shirts\n- rain jacket\n\n## Camera\n- battery"}))
                     if re.search(rf"\b{k}", low)), None)
        if want and not after or (after and want and messages[-1].get("name") == "open_app"):
            if want[1] in names:
                yield {"call": {"id": "c_" + secrets.token_hex(4), "name": want[1], "args": want[2]}}
            elif "open_app" in names:
                yield {"call": {"id": "c_" + secrets.token_hex(4), "name": "open_app", "args": {"app": want[1].split("__")[0]}}}
            else:
                want = None
        if not want or (after and messages[-1].get("name") != "open_app"):
            kind = {"webyard__list_sites": "sites", "smartshop__list_products": "shop", "paperloft__create_page": "note"}.get(want[1] if want else "",
                    "code" if "python" in low or "code" in low else "default")
            text = ANSWERS[kind]
            if after and "said no" in messages[-1]["content"]:
                text = "Okay, I left your notes as they were. Here is the list so you can copy it: 4 shirts, a rain jacket and a camera battery."
            if "slowly" in low:
                text = (text + " ") * 20
            for w in re.findall(r"\S+\s*|\n+", text):
                n += 1
                yield {"text": w}
                await asyncio.sleep(self.speed)
        dt = max(time.monotonic() - t0, 0.01)
        yield {"done": {"prompt_tokens": prompt, "tokens": int(n * 1.4) + 12, "tps": round(min(n * 1.4 / dt, 42.6), 1), "load_ms": 0, "reason": "stop"}}


# -------------------------------------------------------------------- made-up apps behind real MCP endpoints


def demo_apps() -> dict[str, FastMCP]:
    def make(name: str, about: str) -> FastMCP:
        return FastMCP(name=name, instructions=about, stateless_http=True, streamable_http_path="/",
                       transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False))

    look = ToolAnnotations(readOnlyHint=True)
    notes = make("Paperloft", "Paperloft is the user's notebook: nested Markdown pages with search.")
    pages = {"Trips": "Where to next.", "Recipes": "Dal, dosa, banana bread.", "Home server": "Ports, backups, to do."}

    @notes.tool(annotations=look, description="Find pages by words in their title or text.")
    async def search_notes(query: str) -> str:
        return json.dumps([{"title": t, "text": b} for t, b in pages.items() if query.lower() in (t + b).lower()])

    @notes.tool(annotations=look, description="Read one page in full.")
    async def read_page(title: str) -> str:
        return pages.get(title, "No such page.")

    @notes.tool(description="Create a page. `body` is Markdown; `parent` is the page it goes under.")
    async def create_page(title: str, body: str = "", parent: str | None = None) -> str:
        pages[title] = body
        return json.dumps({"created": title, "under": parent, "words": len(body.split())})

    @notes.tool(description="Delete a page. It stays in the trash for 30 days.")
    async def delete_page(title: str) -> str:
        pages.pop(title, None)
        return "Moved to the trash."

    yard = make("WebYard", "WebYard lists every web app on the server and whether it is up right now.")

    @yard.tool(annotations=look, description="Every app with its state (live, slow, down, paused) and uptime.")
    async def list_sites(state: str | None = None) -> str:
        rows = [("Photo library", "live", 100), ("Notes", "live", 99.9), ("Film shelf", "down", 97.1), ("Recipe box", "live", 100)]
        return json.dumps([{"name": n, "state": s, "uptime_7d": u} for n, s, u in rows if not state or s == state])

    @yard.tool(annotations=look, description="What went up or down lately.")
    async def recent_events() -> str:
        return json.dumps([{"app": "Film shelf", "event": "down", "at": "14:02", "why": "connection refused"}])

    @yard.tool(description="Pause checks for an app.")
    async def pause_site(name: str) -> str:
        return f"Paused {name}."

    shop = make("SmartShop", "SmartShop keeps shopping boards: one card per product with every store's price.")

    @shop.tool(annotations=look, description="Products on a board with their best price.")
    async def list_products(collection: str = "") -> str:
        return json.dumps([{"name": "Northwind N2 1 TB", "best": 5290, "store": "Pixel Depot", "others": {"Circuit House": 5640}},
                           {"name": "Kestrel K1 1 TB", "best": 5990, "store": "Circuit House"}])

    @shop.tool(description="Put a product on a board.")
    async def add_product(name: str, collection: str, price: float | None = None, url: str = "") -> str:
        return f"Added {name} to {collection}."

    return {"paperloft": notes, "webyard": yard, "smartshop": shop}


def mount_apps(app: FastAPI) -> None:
    app.state.demo_apps = apps = demo_apps()
    for slug, srv in apps.items():
        inner = srv.streamable_http_app()

        class Ep:
            def __init__(self, target):  # type: ignore[no-untyped-def]
                self.target = target

            async def __call__(self, scope, receive, send):  # type: ignore[no-untyped-def]
                await self.target(dict(scope, path="/", raw_path=b"/", root_path=""), receive, send)

        app.router.routes.append(Route(f"/demo/{slug}/mcp", endpoint=Ep(inner), methods=["GET", "POST", "DELETE"]))


async def seed(app: FastAPI) -> None:
    """Connect the made-up apps once the server answers, then have the pretend model write a few chats."""
    st = app.state
    async with AsyncExitStack() as stack:
        for srv in st.demo_apps.values():
            await stack.enter_async_context(srv.session_manager.run())
        st.demo_ready = asyncio.Event()
        base = f"http://127.0.0.1:{st.settings.port}/demo"
        if not st.settings.app_urls.get("_empty"):
            for name, color in (("Paperloft", "#FFE14D"), ("WebYard", "#4C8DFF"), ("SmartShop", "#FFB02E")):
                for _ in range(50):
                    with suppress(Exception):
                        await st.connectors.add(name, f"{base}/{name.lower()}/mcp", "", "none", color=color)
                        break
                    await asyncio.sleep(0.1)
            engine, real = st.models.engine, st.models.engine.speed
            engine.speed = 0
            for text in ("What is a context window?", "Write a Python function that finds the most common words in a file",
                         "What is the cheapest 1 TB drive on my home server board?", "Is any of my sites down right now?"):
                run, _ = st.runs.send({"text": text})
                await asyncio.wait_for(run.done.wait(), 20)
                with suppress(Exception):
                    await asyncio.wait_for(run.task, 5)
            now = time.time()
            for i, c in enumerate(st.db.q("SELECT id FROM chats ORDER BY id DESC")):
                st.db.x("UPDATE chats SET updated_at=?, pinned=? WHERE id=?", (now - [240, 5400, 90000, 260000][i % 4], int(i == 2), c["id"]))
            engine.speed = real
        st.demo_ready.set()
        await asyncio.Event().wait()


def demo_settings(data: Path, port: int, empty: bool = False) -> Settings:
    return Settings(data=data, bind="127.0.0.1", port=port, vram_mb=8188, demo=True,
                    app_urls={"_empty": "1"} if empty else
                    {s: f"http://127.0.0.1:{port}/demo/{s}/mcp" for s in ("paperloft", "webyard", "smartshop")})


def demo_app(data: Path, port: int, empty: bool = False, speed: float = 0.02) -> FastAPI:
    from .app import create_app  # noqa: PLC0415
    app = create_app(demo_settings(data, port, empty), FakeOllama(speed))
    if not empty and not app.state.auth.has_users():
        app.state.auth.register(EMAIL, PASSWORD, "Sam")
    return app


def run_demo(host: str, port: int, empty: bool = False) -> int:
    import uvicorn  # noqa: PLC0415
    with tempfile.TemporaryDirectory(prefix="deskgeist-demo-") as tmp:
        app = demo_app(Path(tmp), port, empty, float(os.environ.get("DESKGEIST_DEMO_SPEED", "0.02")))
        print(f"Deskgeist demo on http://{host}:{port}/app/" + ("" if empty else f"  ({EMAIL} / {PASSWORD})"))
        uvicorn.run(app, host=host, port=port, log_level="warning")
    return 0
