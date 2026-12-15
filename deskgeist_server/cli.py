"""`deskgeist` CLI: serve, demo, create-key, reset-password, add-connector."""

from __future__ import annotations

import argparse
import asyncio
import secrets
import sys


def main(argv: list[str] | None = None) -> int:
    p = argparse.ArgumentParser(prog="deskgeist", description="Deskgeist: the mind under your desk.")
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("serve", help="run the server")
    s.add_argument("--host")
    s.add_argument("--port", type=int)
    d = sub.add_parser("demo", help="a throwaway server with made-up chats and a pretend model")
    d.add_argument("--host", default="127.0.0.1")
    d.add_argument("--port", type=int, default=8921)
    d.add_argument("--empty", action="store_true", help="no account and no chats, as on the first day")
    k = sub.add_parser("create-key", help="make an API key and print it")
    k.add_argument("--name", required=True)
    k.add_argument("--scope", default="full", choices=["full", "models"])
    sub.add_parser("reset-password", help="set a new random password for the owner and print it")
    c = sub.add_parser("add-connector", help="connect an MCP server; the key is read from standard input")
    c.add_argument("--name", required=True)
    c.add_argument("--url", required=True)
    a = p.parse_args(argv)

    import logging

    for noisy in ("httpx", "mcp"):
        logging.getLogger(noisy).setLevel(logging.WARNING)
    from .config import Settings

    if a.cmd == "serve":
        import uvicorn

        from .app import create_app

        st = Settings.from_env()
        uvicorn.run(create_app(st), host=a.host or st.bind, port=a.port or st.port, proxy_headers=False, timeout_keep_alive=60)
        return 0
    if a.cmd == "demo":
        from .demo import run_demo

        return run_demo(a.host, a.port, a.empty)

    from .auth import Auth
    from .db import DB, GeistError

    st = Settings.from_env()
    st.data.mkdir(parents=True, exist_ok=True)
    db = DB(st.data / "deskgeist.sqlite")
    auth = Auth(db)
    owner = db.one("SELECT * FROM users ORDER BY id LIMIT 1")
    if not owner:
        print("No owner account yet. Open the web app and create it first.", file=sys.stderr)
        return 2
    if a.cmd == "create-key":
        print(auth.issue(owner["id"], "key", a.name, a.scope)[0])
    elif a.cmd == "reset-password":
        new = secrets.token_urlsafe(14)
        auth.set_password(owner["id"], new)
        print(f"New password for {owner['email']}: {new}\nOther sessions were signed out. Change it after signing in.")
    elif a.cmd == "add-connector":
        from .bus import Bus
        from .connectors import Connectors, slugify
        from .secret import Vault

        con = Connectors(db, Bus(), Vault(st.data), st)
        key = "" if sys.stdin.isatty() else sys.stdin.read().strip()

        async def go() -> dict:
            old = db.one("SELECT * FROM connectors WHERE slug=?", (slugify(a.name),))
            if old:
                return await con.change(old["id"], {"url": a.url, "key": key or None})
            return await con.add(a.name, a.url, key, "bearer" if key else "none")

        try:
            row = con.out(asyncio.run(go()))
        except GeistError as e:
            print(f"{a.name}: {e.detail}", file=sys.stderr)
            return 1
        print(f"{a.name}: {row['error'] or str(len(row['tools'])) + ' tools'}")
        return 1 if row["error"] else 0
    return 0


if __name__ == "__main__":
    sys.exit(main())
