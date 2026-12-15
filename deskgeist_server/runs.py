"""Answering: build what the model sees, stream what it says, run the tools it asks for, repeat.

A run belongs to the server, not to the client that started it. Closing the app doesn't stop it; any number of
clients can watch it, and each gets a snapshot first.
"""

from __future__ import annotations

import asyncio
import contextlib
import re
import secrets
import time
from datetime import datetime
from typing import Any, AsyncIterator
from zoneinfo import ZoneInfo

from .chats import Chats, one_line, text_of
from .connectors import Connectors
from .db import Conflict, GeistError, Invalid, NotFound, Upstream, jdump, jload
from .files import Files
from .models import Models
from .options import clean
from .toolbox import OPEN, ToolBox

BASE = ("You are Deskgeist, the assistant that lives on the user's own machine. You run on {model}. Answer plainly and to the "
        "point, in the language the user writes in. Use Markdown where it helps: short lists, tables, fenced code blocks. "
        "If you don't know something, say so. Today is {today}. Give times in the user's time zone; convert the ones tools return.")
CLOCK = re.compile(r"\b(now|today|tonight|tomorrow|yesterday|hours?|minutes?|days?|weeks?|remind|since|ago|later|soon|time|when|until|"
                   r"schedule|deadline|morning|evening|\d{1,2}(:\d\d)? ?(am|pm))\b", re.I)
IMAGE_TOKENS = 1300
CLOUD_CTX = 128_000
# small models read a soft "the user said no" and still report success, so this is blunt (toolbox.py explains it to them)
NOT_DONE = "NOT DONE: {}, so nothing was changed. Tell the user it was not done. Don't try it again."
OLD_RESULT = 700                      # characters of a tool result kept from earlier answers


def unroll(parts: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """An earlier answer as messages: text, the calls it made, and shortened results."""
    out: list[dict[str, Any]] = []
    cur: dict[str, Any] | None = None
    results: list[dict[str, Any]] = []
    for p in parts:
        if p["type"] == "text" and p["text"].strip():
            if cur is None or cur["calls"]:
                out += results
                results = []
                cur = {"role": "assistant", "content": "", "calls": []}
                out.append(cur)
            cur["content"] += p["text"]
        elif p["type"] == "tool" and p["name"] != OPEN:
            if cur is None:
                cur = {"role": "assistant", "content": "", "calls": []}
                out.append(cur)
            cur["calls"].append({"id": p["id"], "name": p["fn"], "args": p["args"]})
            r = p.get("result") or ""
            results.append({"role": "tool", "name": p["fn"], "call_id": p["id"],
                            "content": r if len(r) <= OLD_RESULT else r[:OLD_RESULT] + "\n[shortened]"})
    out += results
    if results:                                        # a chat template wants the assistant to have the last word
        out.append({"role": "assistant", "content": "(stopped here)"})
    return out


class Run:
    def __init__(self, chat: dict[str, Any], message: dict[str, Any], question: dict[str, Any]) -> None:
        self.id = secrets.token_hex(8)
        self.chat_id: int = chat["id"]
        self.message = message                         # the assistant message, as clients see it; parts grow in place
        self.question = question
        self.state = "queued"
        self.subs: set[asyncio.Queue[tuple[str, str]]] = set()
        self.waiting: dict[str, asyncio.Future[str]] = {}
        self.task: asyncio.Task[None] | None = None
        self.final: dict[str, Any] | None = None
        self.ended = 0.0
        self.done = asyncio.Event()

    def emit(self, e: dict[str, Any]) -> None:
        # written out right away: parts keep growing, and a queued event must not change after the fact
        line = (e["type"], jdump(e))
        for q in self.subs:
            q.put_nowait(line)

    def snapshot(self) -> dict[str, Any]:
        return {"type": "snapshot", "message": self.message, "state": self.state}

    def part(self, i: int) -> None:
        self.emit({"type": "part", "index": i, "part": self.message["parts"][i]})

    def add(self, part: dict[str, Any]) -> dict[str, Any]:
        self.message["parts"].append(part)
        self.part(len(self.message["parts"]) - 1)
        return part

    def changed(self, part: dict[str, Any]) -> None:
        self.part(next(i for i, p in enumerate(self.message["parts"]) if p is part))


class Runs:
    def __init__(self, chats: Chats, models: Models, connectors: Connectors, files: Files, approval_minutes: int = 30, tz: str = "") -> None:
        self.chats, self.models, self.connectors, self.files = chats, models, connectors, files
        self.db, self.approval_s, self.tz = chats.db, approval_minutes * 60, tz
        self.runs: dict[str, Run] = {}

    # ---------------------------------------------------------------- starting and stopping

    def _free(self, cid: int) -> None:
        if cid in self.chats.live:
            raise Conflict("This chat is still answering. Stop it first, or wait.")

    def _start(self, chat: dict[str, Any], user: dict[str, Any]) -> Run:
        m = self.chats.add(chat["id"], "assistant", user["id"], [], model=chat["model"], status="running")
        run = Run(chat, self.chats.message_out(m), user)
        self.runs[run.id] = run
        self.chats.live[chat["id"]] = run
        run.task = asyncio.create_task(self._guarded(run))
        self.chats.tell(chat["id"])
        for k in [k for k, r in self.runs.items() if r.ended and time.time() - r.ended > 900]:
            del self.runs[k]
        return run

    def send(self, b: dict[str, Any]) -> tuple[Run, dict[str, Any]]:
        text = (b.get("text") or "").strip()
        files = self.files.many([str(x) for x in b.get("files") or []][:10])
        if not text and not files:
            raise Invalid("Write something first.")
        if len(text) > 400_000:
            raise Invalid("That message is too long. Attach it as a file instead.")
        if b.get("chat_id"):
            c = self.chats.raw(int(b["chat_id"]))
            self._free(c["id"])
            new: dict[str, Any] = {"trashed_at": None}
            if b.get("model"):
                new["model"] = b["model"]
            if b.get("settings") is not None:
                new["settings"] = jdump(clean(b["settings"]))
            if b.get("connectors") is not None:
                new["connectors"] = jdump([int(x) for x in b["connectors"]])
            self.db.update("chats", c["id"], new)
            c = self.chats.raw(c["id"])
        else:
            c = self.chats.create(b.get("model") or self.models.default_model, one_line(text or files[0]["name"], 60),
                                  b.get("settings"), b.get("connectors"))
        parent = c["leaf_id"]
        if b.get("edit_of"):
            old = self.chats.raw_message(int(b["edit_of"]), c["id"])
            if old["role"] != "user":
                raise Invalid("Only your own messages can be edited.")
            parent = old["parent_id"]
            if b.get("files") is None:                 # editing the text keeps the attachments
                files = self.files.many(jload(old["files"], []))
        user = self.chats.add(c["id"], "user", parent, [{"type": "text", "text": text}], [f["id"] for f in files])
        return self._start(c, user), user

    def regenerate(self, cid: int, mid: int, model: str | None = None) -> Run:
        c = self.chats.raw(cid)
        self._free(cid)
        m = self.chats.raw_message(mid, cid)
        user = m if m["role"] == "user" else self.chats.raw_message(m["parent_id"], cid)
        if model:
            self.db.update("chats", cid, {"model": model})
            c = self.chats.raw(cid)
        return self._start(c, user)

    def get(self, rid: str) -> Run:
        r = self.runs.get(rid)
        if not r:
            raise NotFound("That answer isn't running any more.")
        return r

    def stop(self, rid: str) -> None:
        r = self.get(rid)
        if r.task and not r.task.done():
            r.task.cancel()

    def decide(self, rid: str, call_id: str, decision: str) -> None:
        if decision not in ("once", "chat", "always", "deny"):
            raise Invalid("decision must be once, chat, always or deny.")
        f = self.get(rid).waiting.get(call_id)
        if not f or f.done():
            raise NotFound("That question was already answered.")
        f.set_result(decision)

    async def watch(self, rid: str) -> AsyncIterator[str | None]:
        """JSON events for one client: a snapshot, then everything that happens until the end. None = still here."""
        r = self.get(rid)
        q: asyncio.Queue[tuple[str, str]] = asyncio.Queue()
        first = jdump(r.snapshot())
        r.subs.add(q)
        try:
            yield first
            if r.final:
                yield jdump(r.final)
                return
            while True:
                try:
                    kind, line = await asyncio.wait_for(q.get(), 15)
                except asyncio.TimeoutError:
                    yield None
                    continue
                yield line
                if kind == "done":
                    return
        finally:
            r.subs.discard(q)

    # ---------------------------------------------------------------- one run

    def _state(self, r: Run, state: str) -> None:
        if r.state != state:
            asked = "approval" in (r.state, state)
            r.state = state
            r.emit({"type": "state", "state": state})
            if asked:
                self.chats.tell(r.chat_id)

    def _save(self, r: Run, **more: Any) -> None:
        self.db.update("messages", r.message["id"], {"parts": jdump(r.message["parts"]), **more})

    async def _guarded(self, r: Run) -> None:
        status, error = "done", None
        title_job = None
        try:
            title_job = await self._answer(r)
        except asyncio.CancelledError:
            status = "stopped"
        except GeistError as e:
            status, error = "error", e.detail
        except Exception as e:  # noqa: BLE001
            import traceback  # noqa: PLC0415
            traceback.print_exc()
            status, error = "error", f"Something went wrong inside Deskgeist ({type(e).__name__})."
        for p in r.message["parts"]:
            if p["type"] == "tool" and p["status"] in ("running", "approval"):
                p.update(status="denied" if p["status"] == "approval" else "error", result="Stopped.")
        r.message.update(status=status, error=error)
        with contextlib.suppress(Exception):
            self._save(r, status=status, error=error, stats=jdump(r.message["stats"]))
            self.db.x("UPDATE chats SET updated_at=? WHERE id=?", (time.time(), r.chat_id))
        self.chats.live.pop(r.chat_id, None)
        r.ended = time.time()
        c = self.db.one("SELECT context FROM chats WHERE id=?", (r.chat_id,))
        r.final = {"type": "done", "message": r.message, "context": jload(c["context"]) if c else None}
        r.emit(r.final)
        r.done.set()
        if c:
            self.chats.tell(r.chat_id)
        self.models.bus.publish({"type": "models"})
        if title_job and status == "done":
            with contextlib.suppress(Exception):
                await title_job

    def _local_time(self, ts: float | None = None) -> datetime:
        try:
            return datetime.fromtimestamp(ts or time.time(), ZoneInfo(self.tz) if self.tz else None).astimezone(ZoneInfo(self.tz) if self.tz else None)
        except Exception:  # noqa: BLE001
            return datetime.fromtimestamp(ts or time.time()).astimezone()

    def _today(self) -> str:
        # the day only: a clock in here would change the start of every prompt and make the engine read it all again
        t = self._local_time()
        off = t.strftime("%z")
        return f"{t:%A}, {t.day} {t:%B %Y} (time zone {self.tz or t.tzname()}, UTC{off[:3]}:{off[3:]})"

    def _user_message(self, m: dict[str, Any], caps: list[str], room: int, apps: bool = False) -> dict[str, Any]:
        text = text_of(jload(m["parts"], []))
        if apps and CLOCK.search(text):                # "remind me in two hours" needs a clock; most messages don't
            text += f"\n\n(It is {self._local_time(m['created_at']):%H:%M on %A} for the user.)"
        images = []
        for f in self.files.many(jload(m["files"], [])):
            if f["kind"] == "image":
                if "vision" in caps:
                    with contextlib.suppress(Exception):
                        images.append(self.files.image_b64(f))
                        continue
                text += f"\n\n[The user attached a picture, {f['name']}, but this model can't see pictures.]"
            else:
                body = f["text"] or ""
                if len(body) > room:
                    body = body[:room] + f"\n[cut: the file is {len(f['text'])} characters long, this is the first part]"
                text += f"\n\nAttached file {f['name']}:\n```\n{body}\n```"
        return {"role": "user", "content": text.strip() or "Look at the attached picture.", "images": images}

    async def _answer(self, r: Run) -> Any:
        t_start = time.monotonic()
        chat = self.chats.raw(r.chat_id)
        info = await self.models.get(chat["model"])
        if info["caps"] == ["embedding"]:
            raise Invalid(f"{info['name']} turns text into vectors; it can't chat. Pick another model.")
        local = info["provider"] == "local"
        model, caps = (info["id"] if local else chat["model"]), info["caps"]
        s = self.models.resolve(model, jload(chat["settings"], {}))
        if local:
            s["ctx"] = min(s["ctx"], info["max_ctx"] or s["ctx"])
        limit = s["ctx"] if local else CLOUD_CTX
        ratio = self.models.ratio(model)
        chars = lambda n: int(n * ratio)  # noqa: E731

        ids = jload(chat["connectors"])
        rows = self.connectors.rows(ids) if "tools" in caps else []
        box = ToolBox(self.connectors, rows, limit, ratio, s["tool_mode"])
        question = self.chats.raw_message(r.question["id"])
        path = []
        cur: dict[str, Any] | None = self.chats.raw_message(question["parent_id"]) if question["parent_id"] else None
        while cur:
            path.append(cur)
            cur = self.chats.raw_message(cur["parent_id"]) if cur["parent_id"] else None
        path.reverse()
        used = [p["fn"].split("__")[0] for m in reversed(path[-6:]) for p in reversed(jload(m["parts"], []))
                if p["type"] == "tool" and p.get("fn") and p["name"] != OPEN]
        ask_text = text_of(jload(question["parts"], []))
        box.warm(ask_text, list(dict.fromkeys(used)))

        system = BASE.format(model=info["name"], today=self._today())
        if s["system"]:
            system += "\n\nThe user's own instructions:\n" + s["system"]
        turns: list[list[dict[str, Any]]] = []
        for m in path:
            if m["role"] == "user":
                turns.append([self._user_message(m, caps, chars(limit // 4), bool(box.apps))])
            elif turns:
                turns[-1] += unroll(jload(m["parts"], []))
        now: list[dict[str, Any]] = [self._user_message(question, caps, chars(limit // 2), bool(box.apps))]
        answer_room = min(s["max_tokens"] or 10**9, max(512, limit // (3 if s["think"] and "thinking" in caps else 5)))
        adapter, wire_name = self.models.adapter(model)
        stats: dict[str, Any] = {"prompt_tokens": 0, "tokens": 0, "tps": None, "first_ms": None, "total_ms": 0, "steps": 0, "ctx": limit}
        r.message["stats"] = stats
        seen: dict[str, int] = {}
        dropped_max, garbled = 0, 0
        calm = dict(s)
        if local and box.apps:
            # a presence penalty punishes the repeated tags a tool call is made of, and heat garbles long arguments
            own = (await self.models.info(model)).get("defaults") or {}
            calm.update({k: v for k, v in (("presence_penalty", 0), ("temperature", min(own.get("temperature", 0.8), 0.7))) if k not in s["_set"]})

        step = -1
        while step < s["max_steps"]:
            step += 1
            last = step == s["max_steps"]
            tools = [] if last else box.functions()
            head = [{"role": "system", "content": system + ("\n\n" + box.prompt() if box.apps else "")
                     + ("\n\nYou have used all your tool calls for this answer. Answer now with what you have." if last and step else "")
                     + ("\n\nYour last tool call couldn't be read. Make it again: every argument in its own tag, closed properly, and "
                        "lists or objects as JSON on one line." if garbled else "")}]
            tool_chars = sum(len(jdump(t)) for t in tools)
            body, dropped = self._fit(head, turns, now, chars(limit - answer_room) - tool_chars, chars(IMAGE_TOKENS), s["overflow"])
            dropped_max = max(dropped_max, dropped)
            size = tool_chars + sum(len(m.get("content") or "") + len(jdump(m["calls"])) if m.get("calls") else
                                    len(m.get("content") or "") for m in body) + chars(IMAGE_TOKENS) * sum(len(m.get("images") or []) for m in body)

            self._state(r, "loading" if local and step == 0 and not (info["loaded"] or {}).get("ctx") == s["ctx"] else "reading")
            calls: list[dict[str, Any]] = []
            part: dict[str, Any] | None = None
            thought_at, saved, end = 0.0, time.monotonic(), {}
            mark = len(r.message["parts"])
            try:
                async for e in adapter.chat(wire_name, body, tools, {**calm, "temperature": 0.3} if garbled else calm, caps):
                    kind = "thinking" if "thinking" in e else "text" if "text" in e else None
                    if kind:
                        if stats["first_ms"] is None:
                            stats["first_ms"] = round((time.monotonic() - t_start) * 1000)
                        piece = e[kind]
                        if part is None or part["type"] != kind:
                            if not piece.strip():
                                continue
                            self._close(r, part, thought_at)
                            piece = piece.lstrip("\n")
                            thought_at = time.monotonic()
                            part = r.add({"type": kind, "text": piece, **({"ms": None} if kind == "thinking" else {})})
                            self._state(r, "thinking" if kind == "thinking" else "writing")
                        else:
                            part["text"] += piece
                            r.emit({"type": "delta", "index": len(r.message["parts"]) - 1, "text": piece})
                        if time.monotonic() - saved > 2:
                            saved = time.monotonic()
                            self._save(r)
                    elif "call" in e:
                        calls.append(e["call"])
                    else:
                        end = e["done"]
            except GeistError as e:
                # small models now and then write a call the engine can't parse: take this step back and try again
                if garbled < 2 and tools and any(w in e.detail.lower() for w in ("parse", "unmarshal", "syntax error", "invalid character", "unexpected end")):
                    garbled += 1
                    step -= 1
                    del r.message["parts"][mark:]
                    r.emit(r.snapshot())
                    continue
                if garbled:
                    raise Upstream("The model tried to use a tool three times, but its request couldn't be read. Try again, or put it more simply.") from None
                raise
            garbled = 0
            self._close(r, part, thought_at)
            text = "".join(p["text"] for p in r.message["parts"][mark:] if p["type"] == "text")
            stats.update(prompt_tokens=end.get("prompt_tokens") or stats["prompt_tokens"], tokens=stats["tokens"] + (end.get("tokens") or 0),
                         tps=end.get("tps") or stats["tps"], steps=step + 1, total_ms=round((time.monotonic() - t_start) * 1000))
            if local:
                info["loaded"] = {"ctx": s["ctx"]}
                self.models.learn_ratio(model, size, end.get("prompt_tokens") or 0)
            self.db.update("chats", r.chat_id, {"context": jdump({"used": (end.get("prompt_tokens") or 0) + (end.get("tokens") or 0),
                                                                  "limit": limit, "dropped": dropped_max})})
            if not calls:
                if end.get("reason") == "length":
                    r.add({"type": "notice", "text": "The answer reached its longest length." if s["max_tokens"] else
                           "The answer filled the context window. Ask to continue, or raise the context window."})
                elif not text.strip() and not any(p["type"] == "text" for p in r.message["parts"]):
                    r.add({"type": "notice", "text": "The model gave an empty answer. Try again, or rephrase."})
                break
            thinking = "".join(p["text"] for p in r.message["parts"][mark:] if p["type"] == "thinking")
            now.append({"role": "assistant", "content": text, "thinking": thinking, "calls": calls})
            for call in calls[:8]:
                result = await self._tool(r, chat, box, call, ask_text, s["tool_output"], seen)
                now.append({"role": "tool", "name": call["name"], "call_id": call["id"], "content": result})
            for call in calls[8:]:
                now.append({"role": "tool", "name": call["name"], "call_id": call["id"], "content": "Too many calls at once. Call this again if you still need it."})
            self._save(r)
        stats["total_ms"] = round((time.monotonic() - t_start) * 1000)
        if dropped_max and not (jload(chat["context"]) or {}).get("dropped"):
            r.add({"type": "notice", "text": f"The chat is longer than the context window, so the model no longer sees {dropped_max} older "
                   f"message{'s' if dropped_max > 1 else ''}."})
        return None if chat["titled"] else self._name_chat(r, adapter, wire_name, s, caps, ask_text)

    @staticmethod
    def _close(r: Run, part: dict[str, Any] | None, since: float) -> None:
        if part and part["type"] == "thinking" and part["ms"] is None:
            part["ms"] = round((time.monotonic() - since) * 1000)
            r.changed(part)

    @staticmethod
    def _fit(head: list[dict[str, Any]], turns: list[list[dict[str, Any]]], now: list[dict[str, Any]], room: int, image: int,
             overflow: str) -> tuple[list[dict[str, Any]], int]:
        """Drop whole earlier turns until everything fits; if this turn alone is too long, shorten its oldest tool results."""
        def size(ms: list[dict[str, Any]]) -> int:
            return sum(len(m.get("content") or "") + len(m.get("thinking") or "") + len(m.get("images") or []) * image
                       + (len(jdump(m["calls"])) if m.get("calls") else 0) + 12 for m in ms)

        keep, dropped = list(turns), 0
        fixed = size(head) + size(now)
        while keep and fixed + sum(size(t) for t in keep) > room:
            if overflow == "stop":
                raise Invalid("This chat fills the context window. Start a new chat, raise the window, or let older messages drop "
                              "(Settings → When the chat gets too long).")
            gone = keep.pop(1 if overflow == "middle" and len(keep) > 1 else 0)
            dropped += len([m for m in gone if m["role"] == "user" or (m["role"] == "assistant" and m.get("content"))])
        if fixed > room:
            now = [dict(m) for m in now]
            for m in now[:-1] if now[-1]["role"] == "tool" else now:
                if m["role"] == "tool" and len(m["content"]) > 400 and size(head) + size(now) > room:
                    m["content"] = m["content"][:300] + "\n[shortened to fit]"
            over = size(head) + size(now) - room
            big = max(now, key=lambda m: len(m.get("content") or ""))
            if over > 0 and len(big["content"]) > 1000:
                big["content"] = big["content"][:max(800, len(big["content"]) - over - 60)] + "\n[cut to fit the context window]"
        return head + [m for t in keep for m in t] + now, dropped

    async def _tool(self, r: Run, chat: dict[str, Any], box: ToolBox, call: dict[str, Any], hint: str, cut: int, seen: dict[str, int]) -> str:
        name, args = call["name"], call["args"]
        x = box.find(name)
        if name != OPEN and not x and box._match(name):       # it called the app itself: open it, with the tools it hinted at
            name, args = OPEN, {"app": box.apps[box._match(name)]["c"]["name"], "tools": box.hinted(box._match(name), jdump(args))}
            call.update(name=name, args=args)       # so the model sees how it should have been called
        if name == OPEN:
            app = str(args.get("app") or args.get("_raw") or "")
            out = box.open(app, hint, [str(x) for x in args.get("tools") or []] if isinstance(args.get("tools"), list) else None)
            slug = box._match(app)
            r.add({"type": "tool", "id": call["id"], "fn": OPEN, "name": OPEN, "connector": self._who(box.apps[slug]["c"]) if slug else None,
                   "title": f"Opened {box.apps[slug]['c']['name']}" if slug else "Looked for an app", "args": args,
                   "status": "done" if slug else "error", "result": out, "ms": 0, "images": []})
            return out
        part = r.add({"type": "tool", "id": call["id"], "fn": x["fn"]["name"] if x else name, "name": x["tool"]["name"] if x else name,
                      "connector": self._who(x["c"]) if x else None, "title": x["tool"]["title"] if x else name, "args": args,
                      "status": "running", "result": None, "ms": None, "images": []})

        def finish(status: str, result: str, ms: int = 0) -> str:
            part.update(status=status, result=result, ms=ms)
            r.changed(part)
            return result

        if not x:
            return finish("error", f"There is no tool called {name}. Use only the tools you were given.")
        if "_raw" in args:
            return finish("error", "The arguments weren't valid JSON. Call it again with a JSON object.")
        key = x["fn"]["name"] + jdump(args)
        seen[key] = seen.get(key, 0) + 1
        if seen[key] > 2:
            return finish("error", "You already made this exact call twice. Use what it returned, or answer the user.")
        allowed = jload(self.db.val("SELECT allowed FROM chats WHERE id=?", (r.chat_id,)), [])
        if x["policy"] == "ask" and x["fn"]["name"] not in allowed:
            part["status"] = "approval"
            r.changed(part)
            self._save(r)
            fut: asyncio.Future[str] = asyncio.get_running_loop().create_future()
            r.waiting[call["id"]] = fut
            self._state(r, "approval")
            try:
                decision = await asyncio.wait_for(fut, self.approval_s)
            except asyncio.TimeoutError:
                return finish("denied", NOT_DONE.format("the user didn't answer in time"))
            finally:
                r.waiting.pop(call["id"], None)
                self._state(r, "tool")
            if decision == "deny":
                return finish("denied", NOT_DONE.format("the user said no to this"))
            if decision == "chat":
                self.db.update("chats", r.chat_id, {"allowed": jdump([*allowed, x["fn"]["name"]])})
            elif decision == "always":
                self.connectors.set_policies(x["c"]["id"], {x["tool"]["name"]: "allow"})
                x["policy"] = "allow"
            part["status"] = "running"
            r.changed(part)
        self._state(r, "tool")
        t0 = time.monotonic()
        got = await self.connectors.call(x["c"], x["tool"]["name"], args)
        text = got["text"] or ("Done." if got["ok"] else "It failed without saying why.")
        if not got["ok"]:
            text = f"FAILED: {text}" + (" Don't say it worked. If it may have gone through, check before trying again." if x["tool"]["writes"] else "")
        if len(text) > cut:
            text = text[:cut] + f"\n[cut: {len(text) - cut} more characters]"
        for mime, data in got["images"][:4]:
            with contextlib.suppress(GeistError):
                f = self.files.add(f"{x['tool']['name']}.png", data, mime)
                part["images"].append(Files.out(f)["url"])
        if part["images"]:
            text += f"\n[{len(part['images'])} picture(s) shown to the user]"
        return finish("done" if got["ok"] else "error", text, round((time.monotonic() - t0) * 1000))

    @staticmethod
    def _who(c: dict[str, Any]) -> dict[str, Any]:
        return {"id": c["id"], "name": c["name"], "color": c["color"] or "#8E968F"}

    async def _name_chat(self, r: Run, adapter: Any, model: str, s: dict[str, Any], caps: list[str], question: str) -> None:
        """A short title from the first exchange, written by the model that is loaded anyway."""
        answer = one_line(text_of(r.message["parts"]), 500)
        if not question:
            return
        quiet = {**s, "think": False, "max_tokens": 30, "temperature": 0.3, "stop": None, "seed": None, "_set": {"max_tokens": 200}}
        ask = [{"role": "user", "content": "Give this conversation a title of 2 to 6 words, in its own language. Reply with the title only: no "
                f"quotes, no full stop.\n\nUser: {question[:800]}\n\nAssistant: {answer}"}]
        out = ""
        async with asyncio.timeout(60):
            async for e in adapter.chat(model, ask, [], quiet, caps):
                out += e.get("text", "")
        title = out.strip().splitlines()[0].strip(" \"'“”*#.").removeprefix("Title:").strip() if out.strip() else ""
        if 2 <= len(title) <= 80 and not self.db.val("SELECT titled FROM chats WHERE id=?", (r.chat_id,)):
            self.db.update("chats", r.chat_id, {"title": title, "titled": 1})
            self.chats.tell(r.chat_id)


