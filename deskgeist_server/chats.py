"""Chats and their messages. Messages form a tree: editing a question or asking again adds a sibling, and the
chat remembers which branch is showing."""

from __future__ import annotations

import time
from typing import Any

from .bus import Bus
from .db import DB, Invalid, NotFound, iso, jdump, jload
from .files import Files
from .options import clean


def text_of(parts: list[dict[str, Any]]) -> str:
    return "\n\n".join(p["text"] for p in parts if p["type"] == "text" and p["text"].strip())


def one_line(text: str, n: int = 140) -> str:
    t = " ".join(text.replace("#", " ").replace("*", "").replace("`", "").split())
    return t if len(t) <= n else t[:n].rsplit(" ", 1)[0] + "…"


class Chats:
    def __init__(self, db: DB, bus: Bus, files: Files) -> None:
        self.db, self.bus, self.files = db, bus, files
        self.live: dict[int, Any] = {}              # chat id → its running Run (see runs.py)

    # ---------------------------------------------------------------- reading

    def raw(self, cid: int) -> dict[str, Any]:
        c = self.db.one("SELECT * FROM chats WHERE id=?", (cid,))
        if not c:
            raise NotFound("That chat doesn't exist.")
        return c

    def raw_message(self, mid: int, chat_id: int | None = None) -> dict[str, Any]:
        m = self.db.one("SELECT * FROM messages WHERE id=?", (mid,))
        if not m or (chat_id is not None and m["chat_id"] != chat_id):
            raise NotFound("That message doesn't exist.")
        return m

    def row(self, c: dict[str, Any], snippet: str | None = None) -> dict[str, Any]:
        if snippet is None:
            m = self.db.one("SELECT parts FROM messages WHERE id=?", (c["leaf_id"],)) if c["leaf_id"] else None
            snippet = one_line(text_of(jload(m["parts"], []))) if m else ""
        run = self.live.get(c["id"])
        return {"id": c["id"], "title": c["title"] or "New chat", "model": c["model"], "pinned": bool(c["pinned"]),
                "created_at": iso(c["created_at"]), "updated_at": iso(c["updated_at"]), "snippet": snippet,
                "state": None if not run else "approval" if run.state == "approval" else "running",
                "trashed_at": iso(c["trashed_at"])}

    def list(self, q: str = "", trash: bool = False, limit: int = 60, before: float | None = None) -> dict[str, Any]:
        where = "trashed_at IS NOT NULL" if trash else "trashed_at IS NULL"
        args: list[Any] = []
        q = (q or "").strip()
        if q:
            like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where += (" AND (title LIKE ? ESCAPE '\\' OR EXISTS(SELECT 1 FROM messages m WHERE m.chat_id=chats.id "
                      "AND m.parts LIKE ? ESCAPE '\\'))")
            args += [like, like]
        if before:
            where += " AND pinned=0 AND updated_at<?"
            args.append(before)
        rows = self.db.q(f"SELECT * FROM chats WHERE {where} ORDER BY pinned DESC, updated_at DESC LIMIT ?", (*args, limit + 1))
        return {"chats": [self.row(c, self._hit(c["id"], q) if q else None) for c in rows[:limit]], "more": len(rows) > limit}

    def _hit(self, cid: int, q: str) -> str | None:
        """The line around the first match, for search results."""
        for m in self.db.q("SELECT parts FROM messages WHERE chat_id=? ORDER BY id", (cid,)):
            t = text_of(jload(m["parts"], []))
            i = t.lower().find(q.lower())
            if i >= 0:
                return ("…" if i > 40 else "") + one_line(t[max(0, i - 40):i + 160])
        return None

    def path(self, c: dict[str, Any]) -> list[dict[str, Any]]:
        rows = {m["id"]: m for m in self.db.q("SELECT * FROM messages WHERE chat_id=?", (c["id"],))}
        out, cur = [], rows.get(c["leaf_id"])
        while cur:
            out.append(cur)
            cur = rows.get(cur["parent_id"])
        return out[::-1]

    def message_out(self, m: dict[str, Any]) -> dict[str, Any]:
        sib = [r["id"] for r in self.db.q("SELECT id FROM messages WHERE chat_id=? AND role=? AND parent_id IS ? ORDER BY id",
                                         (m["chat_id"], m["role"], m["parent_id"]))]
        return {"id": m["id"], "chat_id": m["chat_id"], "parent_id": m["parent_id"], "role": m["role"], "model": m["model"],
                "parts": jload(m["parts"], []), "files": [Files.out(f) for f in self.files.many(jload(m["files"], []))],
                "status": m["status"], "error": m["error"], "stats": jload(m["stats"]), "created_at": iso(m["created_at"]),
                "siblings": sib}

    def full(self, cid: int) -> dict[str, Any]:
        c = self.raw(cid)
        run = self.live.get(cid)
        msgs = [self.message_out(m) for m in self.path(c)]
        if run:
            for i, m in enumerate(msgs):
                if m["id"] == run.message["id"]:
                    msgs[i] = {**m, "parts": run.message["parts"], "status": "running"}
        return {**self.row(c), "settings": jload(c["settings"], {}), "connectors": jload(c["connectors"]), "messages": msgs,
                "run": {"id": run.id, "message_id": run.message["id"], "state": run.state} if run else None,
                "context": jload(c["context"])}

    def markdown(self, cid: int) -> str:
        c = self.raw(cid)
        out = [f"# {c['title'] or 'Chat'}", ""]
        for m in self.path(c):
            out += ["## " + ("You" if m["role"] == "user" else m["model"] or "Assistant"), ""]
            out += [f"*Attached: {f['name']}*\n" for f in self.files.many(jload(m["files"], []))]
            for p in jload(m["parts"], []):
                if p["type"] == "text" and p["text"].strip():
                    out += [p["text"].strip(), ""]
                elif p["type"] == "tool" and p["name"] != "open_app":
                    app = (p.get("connector") or {}).get("name")
                    out += [f"> Used {app + ': ' if app else ''}{p['title']}" + (" (failed)" if p["status"] == "error" else ""), ""]
        return "\n".join(out).rstrip() + "\n"

    # ---------------------------------------------------------------- writing

    def tell(self, cid: int) -> None:
        c = self.db.one("SELECT * FROM chats WHERE id=?", (cid,))
        if c and not c["trashed_at"]:
            self.bus.publish({"type": "chat", "chat": self.row(c)})

    def create(self, model: str, title: str, settings: dict[str, Any] | None, connectors: list[int] | None) -> dict[str, Any]:
        now = time.time()
        cid = self.db.x("INSERT INTO chats(title, model, settings, connectors, created_at, updated_at) VALUES(?,?,?,?,?,?)",
                        (title, model, jdump(clean(settings)), jdump(connectors) if connectors is not None else None, now, now)).lastrowid
        return self.raw(cid)

    def add(self, cid: int, role: str, parent: int | None, parts: list[dict[str, Any]], files: list[str] | None = None,
            model: str = "", status: str = "done") -> dict[str, Any]:
        mid = self.db.x("INSERT INTO messages(chat_id,parent_id,role,model,parts,files,status,created_at) VALUES(?,?,?,?,?,?,?,?)",
                        (cid, parent, role, model, jdump(parts), jdump(files or []), status, time.time())).lastrowid
        self.db.x("UPDATE chats SET leaf_id=?, updated_at=? WHERE id=?", (mid, time.time(), cid))
        return self.raw_message(mid)

    def patch(self, cid: int, v: dict[str, Any]) -> dict[str, Any]:
        self.raw(cid)
        new: dict[str, Any] = {}
        if v.get("title") is not None:
            title = " ".join(v["title"].split())[:120]
            if not title:
                raise Invalid("Give the chat a name.")
            new.update(title=title, titled=1)
        if v.get("pinned") is not None:
            new["pinned"] = int(bool(v["pinned"]))
        if v.get("model"):
            new["model"] = v["model"]
        if v.get("settings") is not None:
            new["settings"] = jdump(clean(v["settings"]))
        if "connectors" in v:
            new["connectors"] = None if v["connectors"] is None else jdump([int(x) for x in v["connectors"]])
        self.db.update("chats", cid, new)
        self.tell(cid)
        return self.row(self.raw(cid))

    def show(self, cid: int, mid: int) -> None:
        """Make a message's branch the visible one, down to its newest reply."""
        m = self.raw_message(mid, cid)
        while True:
            nxt = self.db.val("SELECT MAX(id) FROM messages WHERE chat_id=? AND parent_id=?", (cid, m["id"]))
            if not nxt:
                break
            m = self.raw_message(nxt)
        self.db.update("chats", cid, {"leaf_id": m["id"]})

    def trash(self, cid: int, forever: bool = False) -> None:
        self.raw(cid)
        if forever:
            self.db.x("DELETE FROM chats WHERE id=?", (cid,))
        else:
            self.db.update("chats", cid, {"trashed_at": time.time()})
        self.bus.publish({"type": "chat.deleted", "id": cid})

    def restore(self, cid: int) -> dict[str, Any]:
        self.raw(cid)
        self.db.update("chats", cid, {"trashed_at": None})
        self.tell(cid)
        return self.row(self.raw(cid))

    def sweep(self, days: int) -> None:
        self.db.x("DELETE FROM chats WHERE trashed_at IS NOT NULL AND trashed_at<?", (time.time() - days * 86400,))
        self.files.sweep()

    def recover(self) -> None:
        """After a restart nothing is running any more."""
        for m in self.db.q("SELECT * FROM messages WHERE status='running'"):
            parts = jload(m["parts"], [])
            for p in parts:
                if p["type"] == "tool" and p["status"] in ("running", "approval"):
                    p.update(status="error", result="Deskgeist restarted before this finished.")
            parts.append({"type": "notice", "text": "Deskgeist restarted while this was being written."})
            self.db.update("messages", m["id"], {"status": "stopped", "parts": jdump(parts)})
