"""The FastAPI app: REST under /api/v1, the OpenAI format under /v1, the web app at /app/, a landing page at /, MCP at /mcp."""

from __future__ import annotations

import asyncio
import time
from contextlib import asynccontextmanager, suppress
from pathlib import Path
from typing import AsyncIterator

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import HTMLResponse, JSONResponse, RedirectResponse
from fastapi.staticfiles import StaticFiles
from starlette.exceptions import HTTPException as StarletteHTTPException
from starlette.routing import Mount, Route

from . import __version__
from .auth import Auth
from .bus import Bus
from .chats import Chats
from .config import Settings
from .connectors import Connectors
from .db import DB, GeistError, jdump
from .engine import Ollama
from .files import Files
from .guard import Guard
from .mcp_tools import create_mcp
from .models import Models
from .openai_api import router as openai_router
from .options import PRESETS
from .routes import open_router, router
from .runs import Runs
from .secret import Vault

WEB = Path(__file__).parent / "web"
HTML_CSP = ("default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; font-src 'self'; "
            "script-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")


class Site(StaticFiles):
    def __init__(self, directory: Path, spa: bool = False) -> None:
        super().__init__(directory=directory, html=True, check_dir=False)
        self.root, self.spa = Path(directory), spa

    async def get_response(self, path: str, scope):  # type: ignore[no-untyped-def]
        if not (self.root / "index.html").is_file():
            return HTMLResponse("<!doctype html><title>Deskgeist</title><p>The web app isn't in this build. See /api/docs.")
        try:
            return await super().get_response(path, scope)
        except StarletteHTTPException as e:
            if e.status_code == 404 and self.spa and "." not in path.rsplit("/", 1)[-1]:
                return await super().get_response("index.html", scope)
            raise


def create_app(settings: Settings | None = None, engine: Ollama | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    settings.data.mkdir(parents=True, exist_ok=True)
    db, bus, vault = DB(settings.data / "deskgeist.sqlite"), Bus(), Vault(settings.data)
    files = Files(db, settings.data)
    models = Models(db, bus, engine or Ollama(settings.ollama), vault, settings.default_model, settings.vram_mb)
    connectors = Connectors(db, bus, vault, settings)
    chats = Chats(db, bus, files)
    runs = Runs(chats, models, connectors, files, settings.approval_minutes, settings.tz)
    chats.recover()
    if db.meta("seeded") is None:
        for name, s in PRESETS:
            db.x("INSERT INTO presets(name, settings, builtin) VALUES(?,?,1)", (name, jdump(s)))
        db.set_meta("seeded", 1)

    async def meter() -> None:
        """GPU readings for whoever is watching, and nobody else."""
        last = None
        while True:
            await asyncio.sleep(4)
            if bus.subs:
                with suppress(Exception):
                    g = await models.gpu()
                    if g != last:
                        last = g
                        bus.publish({"type": "gpu", "gpu": g})

    async def housekeeping() -> None:
        while True:
            with suppress(Exception):
                await asyncio.to_thread(chats.sweep, settings.trash_days)
            await asyncio.sleep(6 * 3600)

    @asynccontextmanager
    async def lifespan(a: FastAPI) -> AsyncIterator[None]:
        bus.bind(asyncio.get_running_loop())
        tasks = [asyncio.create_task(meter()), asyncio.create_task(housekeeping())]
        if settings.demo:
            from .demo import seed  # noqa: PLC0415
            tasks.append(asyncio.create_task(seed(a)))
        async with a.state.mcp.session_manager.run():
            yield
        for t in tasks:
            t.cancel()
        for r in list(runs.runs.values()):
            if r.task and not r.task.done():
                r.task.cancel()
                with suppress(Exception, asyncio.CancelledError):
                    await asyncio.wait_for(r.task, 5)
        await models.aclose()

    app = FastAPI(title="Deskgeist", version=__version__, docs_url="/api/docs", redoc_url=None,
                  openapi_url="/api/openapi.json", lifespan=lifespan)
    st = app.state
    st.settings, st.db, st.bus, st.files, st.models, st.connectors, st.chats, st.runs = (
        settings, db, bus, files, models, connectors, chats, runs)
    st.auth = Auth(db, settings.session_days)
    st.started = time.time()

    app.include_router(open_router)
    app.include_router(router)
    app.include_router(openai_router)

    st.mcp, mcp_asgi = create_mcp(app)
    for path in ("/mcp", "/mcp/"):
        app.router.routes.append(Route(path, endpoint=mcp_asgi, methods=["GET", "POST", "DELETE"], include_in_schema=False))

    def say(request: Request, status: int, detail: str, headers: dict[str, str] | None = None) -> JSONResponse:
        body = {"error": {"message": detail, "type": "invalid_request_error"}} if request.url.path.startswith("/v1/") else {"detail": detail}
        return JSONResponse(body, status_code=status, headers=headers)

    @app.exception_handler(GeistError)
    async def _err(r: Request, e: GeistError) -> JSONResponse:
        return say(r, e.status, e.detail)

    @app.exception_handler(RequestValidationError)
    async def _invalid(r: Request, e: RequestValidationError) -> JSONResponse:
        first = e.errors()[0] if e.errors() else {}
        where = ".".join(str(x) for x in first.get("loc", ())[1:])
        return say(r, 422, f"{where + ': ' if where else ''}{first.get('msg', 'Invalid request.')}")

    @app.exception_handler(StarletteHTTPException)
    async def _http(r: Request, e: StarletteHTTPException) -> JSONResponse:
        return say(r, e.status_code, e.detail if isinstance(e.detail, str) else "Error.", getattr(e, "headers", None))

    app.add_middleware(Guard, fastapi_app=app)

    @app.middleware("http")
    async def _headers(request: Request, call_next):  # type: ignore[no-untyped-def]
        r = await call_next(request)
        r.headers.setdefault("X-Content-Type-Options", "nosniff")
        r.headers.setdefault("Referrer-Policy", "no-referrer")
        if not request.url.path.startswith(("/api/", "/v1/")):
            r.headers.setdefault("Cache-Control", "no-cache")
        if (r.headers.get("content-type") or "").lower().startswith("text/html") and not request.url.path.startswith("/api/docs"):
            r.headers.setdefault("Content-Security-Policy", HTML_CSP)
        return r

    @app.get("/api/v1/health")
    def health() -> dict[str, object]:
        return {"app": "deskgeist", "version": __version__, "ok": True}

    @app.get("/app", include_in_schema=False)
    def app_redirect() -> RedirectResponse:
        return RedirectResponse("/app/")

    if settings.demo:
        from .demo import mount_apps  # noqa: PLC0415
        mount_apps(app)
    app.router.routes.append(Mount("/app", app=Site(WEB / "app", spa=True), name="web"))
    app.router.routes.append(Mount("/", app=Site(WEB / "landing"), name="landing"))
    return app
