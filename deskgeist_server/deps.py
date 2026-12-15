"""Request dependencies: who is calling, and whether their key may do this."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from fastapi import Request

from .db import Forbidden, Unauthorized

COOKIE = "dgs"
CSRF_HEADER = "x-deskgeist"


@dataclass(frozen=True)
class Ctx:
    user: dict[str, Any]
    token: dict[str, Any]

    @property
    def uid(self) -> int:
        return self.user["id"]


def bearer(request: Request) -> str | None:
    h = request.headers.get("authorization") or ""
    if h.lower().startswith("bearer "):
        return h[7:].strip()
    return request.cookies.get(COOKIE)


def current(request: Request) -> Ctx:
    """The owner, through a session or a full key."""
    got = request.app.state.auth.check(bearer(request))
    if not got:
        raise Unauthorized("Sign in first.")
    if got[1]["scope"] != "full":
        raise Forbidden("This key can only use models (the /v1 API).")
    return Ctx(*got)


def any_key(request: Request) -> Ctx:
    """Any valid key or session, for the /v1 API."""
    got = request.app.state.auth.check(bearer(request))
    if not got:
        raise Unauthorized("Send a Deskgeist API key as a Bearer token.")
    return Ctx(*got)
