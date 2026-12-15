"""Attachments: pictures (shrunk before a model sees them), text files and PDFs (their text is extracted once)."""

from __future__ import annotations

import base64
import io
import mimetypes
import re
import secrets
import time
from pathlib import Path
from typing import Any

from PIL import Image, ImageOps

from .db import DB, Invalid, NotFound

MAX = 20 << 20
TEXT_EXT = set("txt md markdown csv tsv json jsonl yaml yml toml ini cfg conf log xml html css js mjs ts tsx jsx py rb go rs java kt kts "
               "swift c h cc cpp hpp cs php sh bash zsh fish ps1 sql r lua pl tex bib srt vtt env gradle properties dockerfile makefile "
               "ipynb diff patch svg".split())
Image.MAX_IMAGE_PIXELS = 80_000_000


class Files:
    def __init__(self, db: DB, data: Path) -> None:
        self.db, self.dir = db, data / "files"
        self.dir.mkdir(parents=True, exist_ok=True)

    @staticmethod
    def out(f: dict[str, Any]) -> dict[str, Any]:
        return {"id": f["id"], "name": f["name"], "mime": f["mime"], "size": f["size"], "kind": f["kind"],
                "url": f"/api/v1/files/{f['id']}"}

    def many(self, ids: list[str]) -> list[dict[str, Any]]:
        if not ids:
            return []
        rows = {r["id"]: r for r in self.db.q(f"SELECT * FROM files WHERE id IN ({','.join('?' * len(ids))})", ids)}
        return [rows[i] for i in ids if i in rows]

    def get(self, fid: str) -> tuple[dict[str, Any], Path]:
        f = self.db.one("SELECT * FROM files WHERE id=?", (fid,))
        p = self.dir / fid
        if not f or not re.fullmatch(r"[a-f0-9]{24}", fid) or not p.is_file():
            raise NotFound("That file is gone.")
        return f, p

    def add(self, name: str, data: bytes, mime: str = "") -> dict[str, Any]:
        name = re.sub(r"[\x00-\x1f/\\]", "_", (name or "file").strip())[-160:] or "file"
        if not data:
            raise Invalid("That file is empty.")
        if len(data) > MAX:
            raise Invalid("Files can be up to 20 MB.")
        ext = name.rsplit(".", 1)[-1].lower() if "." in name else name.lower()
        text = None
        try:
            with Image.open(io.BytesIO(data)) as im:
                im.verify()
                if im.format not in ("PNG", "JPEG", "WEBP", "GIF", "BMP", "MPO"):
                    raise ValueError
                mime, kind = Image.MIME.get(im.format or "", "image/png"), "image"
        except Exception:  # noqa: BLE001
            if data[:5] == b"%PDF-":
                kind, mime, text = "pdf", "application/pdf", self._pdf(data)
            elif ext in TEXT_EXT or (mime or "").startswith("text/") or self._texty(data):
                kind, mime, text = "text", "text/plain", data.decode("utf-8", "replace")
            else:
                raise Invalid("Deskgeist can read pictures, PDFs and text files.") from None
        fid = secrets.token_hex(12)
        (self.dir / fid).write_bytes(data)
        self.db.x("INSERT INTO files(id,name,mime,kind,size,text,created_at) VALUES(?,?,?,?,?,?,?)",
                  (fid, name, mime or mimetypes.guess_type(name)[0] or "application/octet-stream", kind, len(data), text, time.time()))
        return self.db.one("SELECT * FROM files WHERE id=?", (fid,)) or {}

    @staticmethod
    def _texty(data: bytes) -> bool:
        head = data[:4096]
        if b"\0" in head:
            return False
        try:
            head.decode("utf-8")
            return True
        except UnicodeDecodeError as e:
            return e.start > len(head) - 4

    @staticmethod
    def _pdf(data: bytes) -> str:
        from pypdf import PdfReader  # noqa: PLC0415
        try:
            pages = PdfReader(io.BytesIO(data)).pages
            text = "\n\n".join((p.extract_text() or "").strip() for p in pages[:200]).strip()
        except Exception:  # noqa: BLE001
            raise Invalid("That PDF couldn't be read. It may be locked or damaged.") from None
        return text or "(This PDF has no text in it; it may be a scan.)"

    def image_b64(self, f: dict[str, Any], side: int = 1280) -> str:
        """The picture as a JPEG no larger than a model needs."""
        with Image.open(self.dir / f["id"]) as im:
            im = ImageOps.exif_transpose(im)
            if im.mode in ("RGBA", "LA", "P"):
                im = im.convert("RGBA")
                flat = Image.new("RGB", im.size, "white")
                flat.paste(im, mask=im.split()[-1])
                im = flat
            im = im.convert("RGB")
            im.thumbnail((side, side))
            b = io.BytesIO()
            im.save(b, "JPEG", quality=88)
        return base64.b64encode(b.getvalue()).decode()

    def sweep(self) -> int:
        """Delete files no message points at any more (uploads that were never sent, chats deleted for good)."""
        n = 0
        for f in self.db.q("SELECT id FROM files WHERE created_at<? AND NOT EXISTS(SELECT 1 FROM messages m "
                           "WHERE m.files LIKE '%'||files.id||'%' OR m.parts LIKE '%'||files.id||'%')", (time.time() - 86400,)):
            (self.dir / f["id"]).unlink(missing_ok=True)
            self.db.x("DELETE FROM files WHERE id=?", (f["id"],))
            n += 1
        return n


