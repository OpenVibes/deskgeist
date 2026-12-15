"""Settings from environment variables. Generic defaults; personal values live only in the server's .env."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path


def _list(v: str) -> tuple[str, ...]:
    return tuple(x.strip() for x in v.split(",") if x.strip())


@dataclass
class Settings:
    data: Path = Path("/data")
    bind: str = "0.0.0.0"
    port: int = 8920
    ollama: str = "http://127.0.0.1:11434"
    default_model: str = "qwen3.5:9b"
    vram_mb: int = 0                       # only needed when nvidia-smi isn't available
    app_host: str = "127.0.0.1"            # where the connector catalogue looks for sibling apps
    app_urls: dict[str, str] = field(default_factory=dict)  # slug=url overrides for apps that live elsewhere
    allowed_hosts: tuple[str, ...] = ()
    session_days: int = 30
    approval_minutes: int = 30
    trash_days: int = 30
    tz: str = ""
    demo: bool = False

    @classmethod
    def from_env(cls) -> "Settings":
        e = os.environ.get
        urls = dict(x.split("=", 1) for x in _list(e("DESKGEIST_APP_URLS", "")) if "=" in x)
        return cls(
            data=Path(e("DESKGEIST_DATA", "/data")),
            bind=e("DESKGEIST_BIND", "0.0.0.0"),
            port=int(e("DESKGEIST_PORT", "8920")),
            ollama=e("DESKGEIST_OLLAMA", "http://127.0.0.1:11434").rstrip("/"),
            default_model=e("DESKGEIST_MODEL", "qwen3.5:9b"),
            vram_mb=int(e("DESKGEIST_VRAM_MB", "0") or 0),
            app_host=e("DESKGEIST_APP_HOST", "127.0.0.1"),
            app_urls=urls,
            session_days=int(e("DESKGEIST_SESSION_DAYS", "30")),
            approval_minutes=int(e("DESKGEIST_APPROVAL_MINUTES", "30")),
            trash_days=int(e("DESKGEIST_TRASH_DAYS", "30")),
            tz=e("DESKGEIST_TZ", ""),
        )
