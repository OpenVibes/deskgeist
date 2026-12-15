"""Turns bad write requests away before their bodies are read: sign-in, the CSRF header for cookie writes
(`X-Deskgeist: 1`), keys that may only use models, and body size caps."""

from __future__ import annotations

from starlette.requests import Request
from starlette.responses import JSONResponse
from starlette.types import ASGIApp, Receive, Scope, Send

from .deps import COOKIE, CSRF_HEADER

MB = 1 << 20
OPEN = ("/api/v1/auth/login", "/api/v1/auth/register")
WRITES = ("POST", "PUT", "PATCH", "DELETE")


class Guard:
    def __init__(self, app: ASGIApp, fastapi_app) -> None:  # type: ignore[no-untyped-def]
        self.app, self.fastapi_app = app, fastapi_app

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] == "http" and scope["method"] in WRITES and scope["path"].startswith(("/api/v1/", "/v1/")):
            no = self.refuse(Request(scope))
            if no:
                await no(scope, receive, send)
                return
        await self.app(scope, receive, send)

    def refuse(self, r: Request) -> JSONResponse | None:
        def say(status: int, detail: str) -> JSONResponse:
            return JSONResponse({"detail": detail}, status_code=status, headers={"Connection": "close"})

        path = r.url.path
        h = r.headers.get("authorization", "")
        token = h[7:].strip() if h.lower().startswith("bearer ") else None
        if path not in OPEN:
            got = self.fastapi_app.state.auth.check(token or r.cookies.get(COOKIE))
            if not got:
                return say(401, "Sign in first.")
            if token is None and r.headers.get(CSRF_HEADER) != "1":
                return say(403, "Missing the X-Deskgeist: 1 header.")
            if got[1]["scope"] != "full" and path.startswith("/api/"):
                return say(403, "This key can only use models (the /v1 API).")
        cap = (21 if path == "/api/v1/files" else 48 if path.startswith("/v1/") else 2) * MB
        length = r.headers.get("content-length")
        if length is None and r.headers.get("transfer-encoding"):
            return say(411, "Send a Content-Length.")
        if length is not None and (not length.isdigit() or int(length) > cap):
            return say(413, f"That's larger than {cap // MB} MB.")
        return None
