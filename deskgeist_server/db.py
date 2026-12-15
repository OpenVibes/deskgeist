"""SQLite storage: one file in the data volume, WAL mode, a connection per thread. Attachments are files beside it."""

from __future__ import annotations

import json
import sqlite3
import threading
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

SCHEMA_VERSION = 1

SCHEMA = """
CREATE TABLE IF NOT EXISTS schema_version(version INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT);

CREATE TABLE IF NOT EXISTS users(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  email TEXT UNIQUE NOT NULL,
  name TEXT NOT NULL DEFAULT '',
  password TEXT,
  created_at REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS tokens(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  kind TEXT NOT NULL,                             -- session | key
  name TEXT NOT NULL DEFAULT '',
  prefix TEXT NOT NULL,
  hash TEXT UNIQUE NOT NULL,
  scope TEXT NOT NULL DEFAULT 'full',             -- full | models
  created_at REAL NOT NULL, last_used_at REAL, expires_at REAL
);

CREATE TABLE IF NOT EXISTS chats(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  title TEXT NOT NULL DEFAULT '',
  titled INTEGER NOT NULL DEFAULT 0,              -- 1 once named by the model or the user
  model TEXT NOT NULL,
  settings TEXT NOT NULL DEFAULT '{}',
  connectors TEXT,                                -- json list of ids, null = the default ones
  allowed TEXT NOT NULL DEFAULT '[]',             -- tools allowed for the rest of this chat
  leaf_id INTEGER,                                -- the last message of the visible branch
  pinned INTEGER NOT NULL DEFAULT 0,
  context TEXT,
  created_at REAL NOT NULL,
  updated_at REAL NOT NULL,
  trashed_at REAL
);
CREATE INDEX IF NOT EXISTS chats_updated ON chats(updated_at);

CREATE TABLE IF NOT EXISTS messages(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  chat_id INTEGER NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
  parent_id INTEGER,
  role TEXT NOT NULL,                             -- user | assistant
  model TEXT NOT NULL DEFAULT '',
  parts TEXT NOT NULL DEFAULT '[]',
  files TEXT NOT NULL DEFAULT '[]',               -- json list of file ids
  status TEXT NOT NULL DEFAULT 'done',            -- done | running | stopped | error
  error TEXT,
  stats TEXT,
  created_at REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS messages_chat ON messages(chat_id, id);

CREATE TABLE IF NOT EXISTS files(
  id TEXT PRIMARY KEY,                            -- random; the bytes are files/<id>
  name TEXT NOT NULL,
  mime TEXT NOT NULL,
  kind TEXT NOT NULL,                             -- image | text | pdf
  size INTEGER NOT NULL,
  text TEXT,                                      -- extracted text, for text and pdf files
  created_at REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS models(
  id TEXT PRIMARY KEY,                            -- settings and flags we keep per model
  settings TEXT NOT NULL DEFAULT '{}',
  ratio REAL                                      -- characters per token, learned from real runs
);

CREATE TABLE IF NOT EXISTS presets(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  settings TEXT NOT NULL DEFAULT '{}',
  builtin INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS connectors(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  slug TEXT UNIQUE NOT NULL,
  name TEXT NOT NULL,
  url TEXT NOT NULL,
  color TEXT NOT NULL DEFAULT '',
  enabled INTEGER NOT NULL DEFAULT 1,
  default_on INTEGER NOT NULL DEFAULT 1,
  auth TEXT NOT NULL DEFAULT 'bearer',            -- bearer | header | none
  header_name TEXT NOT NULL DEFAULT '',
  secret TEXT,                                    -- encrypted
  status TEXT NOT NULL DEFAULT 'new',
  error TEXT,
  about TEXT NOT NULL DEFAULT '',                 -- the server's own instructions
  tools TEXT NOT NULL DEFAULT '[]',
  policies TEXT NOT NULL DEFAULT '{}',
  checked_at REAL,
  created_at REAL NOT NULL
);

CREATE TABLE IF NOT EXISTS providers(
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  base_url TEXT NOT NULL,
  secret TEXT,
  enabled INTEGER NOT NULL DEFAULT 1,
  models TEXT NOT NULL DEFAULT '[]',              -- every model id the API lists
  shown TEXT,                                     -- the ones that are on; null = all
  error TEXT,
  created_at REAL NOT NULL
);
"""


class GeistError(Exception):
    status = 400

    def __init__(self, detail: str) -> None:
        super().__init__(detail)
        self.detail = detail


class Invalid(GeistError):
    status = 400


class Unauthorized(GeistError):
    status = 401


class Forbidden(GeistError):
    status = 403


class NotFound(GeistError):
    status = 404


class Conflict(GeistError):
    status = 409


class TooMany(GeistError):
    status = 429


class Upstream(GeistError):
    status = 502


def iso(ts: float | None) -> str | None:
    if ts is None:
        return None
    return datetime.fromtimestamp(ts, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


def jload(v: Any, default: Any = None) -> Any:
    if v is None or v == "":
        return default
    try:
        return json.loads(v)
    except (TypeError, ValueError):
        return default


def jdump(v: Any) -> str:
    return json.dumps(v, ensure_ascii=False, separators=(",", ":"))


class DB:
    def __init__(self, path: Path | str):
        self.path = str(path)
        self._local = threading.local()
        c = sqlite3.connect(self.path, timeout=30)
        c.execute("PRAGMA journal_mode=WAL")
        c.executescript(SCHEMA)
        if c.execute("SELECT version FROM schema_version").fetchone() is None:
            c.execute("INSERT INTO schema_version(version) VALUES(?)", (SCHEMA_VERSION,))
        c.commit()
        c.close()

    def conn(self) -> sqlite3.Connection:
        c = getattr(self._local, "c", None)
        if c is None:
            c = sqlite3.connect(self.path, timeout=30, isolation_level=None, check_same_thread=False)
            c.row_factory = sqlite3.Row
            c.execute("PRAGMA foreign_keys=ON")
            c.execute("PRAGMA synchronous=NORMAL")
            c.execute("PRAGMA busy_timeout=30000")
            self._local.c = c
        return c

    def q(self, sql: str, args: tuple | list | dict = ()) -> list[dict[str, Any]]:
        return [dict(r) for r in self.conn().execute(sql, args).fetchall()]

    def one(self, sql: str, args: tuple | list | dict = ()) -> dict[str, Any] | None:
        r = self.conn().execute(sql, args).fetchone()
        return dict(r) if r else None

    def val(self, sql: str, args: tuple | list | dict = (), default: Any = None) -> Any:
        r = self.conn().execute(sql, args).fetchone()
        return r[0] if r and r[0] is not None else default

    def x(self, sql: str, args: tuple | list | dict = ()) -> sqlite3.Cursor:
        return self.conn().execute(sql, args)

    def update(self, table: str, id_: Any, values: dict[str, Any]) -> None:
        if values:
            cols = ", ".join(f"{k}=?" for k in values)
            self.x(f"UPDATE {table} SET {cols} WHERE id=?", (*values.values(), id_))

    @contextmanager
    def tx(self) -> Iterator[sqlite3.Connection]:
        c = self.conn()
        if c.in_transaction:
            yield c
            return
        c.execute("BEGIN IMMEDIATE")
        try:
            yield c
            c.execute("COMMIT")
        except BaseException:
            c.execute("ROLLBACK")
            raise

    def meta(self, key: str, default: Any = None) -> Any:
        return jload(self.val("SELECT value FROM meta WHERE key=?", (key,)), default)

    def set_meta(self, key: str, value: Any) -> None:
        self.x("INSERT INTO meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
               (key, jdump(value)))
