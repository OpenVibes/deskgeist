"""Connector and provider keys are encrypted at rest with a key file in the data volume. They can be replaced or
removed through the API, never read back."""

from __future__ import annotations

import os
from pathlib import Path

from cryptography.fernet import Fernet, InvalidToken


class Vault:
    def __init__(self, data: Path) -> None:
        p = data / "secret.key"
        if not p.exists():
            fd = os.open(p, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(Fernet.generate_key())
        self.f = Fernet(p.read_bytes().strip())

    def lock(self, value: str) -> str | None:
        return self.f.encrypt(value.encode()).decode() if value else None

    def open(self, value: str | None) -> str:
        if not value:
            return ""
        try:
            return self.f.decrypt(value.encode()).decode()
        except InvalidToken:
            return ""
