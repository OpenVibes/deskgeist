import io
import json

import httpx
import pytest
from PIL import Image

from deskgeist_server.connectors import short, slim_schema
from deskgeist_server.options import clean, merge
from deskgeist_server.runs import Run, Runs, unroll
from deskgeist_server.toolbox import ToolBox


def events(api, run_id, on=None):
    out = []
    with api.stream("GET", f"/api/v1/runs/{run_id}/stream") as r:
        for line in r.iter_lines():
            if line.startswith("data: "):
                e = json.loads(line[6:])
                out.append(e)
                if on:
                    on(e)
    return out


def send(api, text, on=None, **more):
    r = api.post("/api/v1/chats/send", json={"text": text, **more})
    assert r.status_code == 200, r.text
    j = r.json()
    return j, events(api, j["run_id"], on)


def words(message):
    return "".join(p["text"] for p in message["parts"] if p["type"] == "text")


# ---- accounts

def test_first_visitor_owns_the_server_then_signup_closes(empty):
    c = empty.client()
    assert c.get("/api/v1/auth/state").json() == {"has_owner": False}
    assert c.get("/api/v1/chats").status_code == 401
    r = c.post("/api/v1/auth/register", json={"email": "me@example.com", "password": "short"})
    assert r.status_code == 400
    r = c.post("/api/v1/auth/register", json={"email": "me@example.com", "password": "long enough 1", "name": "Me"})
    assert r.json()["token"].startswith("dgs_")
    assert empty.client().post("/api/v1/auth/register", json={"email": "b@example.com", "password": "long enough 2"}).status_code == 403
    # the cookie alone may read, but a write needs the header a cross-site form can't send
    assert c.get("/api/v1/auth/me").json()["user"]["email"] == "me@example.com"
    assert c.post("/api/v1/auth/logout").status_code == 403
    assert c.post("/api/v1/auth/logout", headers={"X-Deskgeist": "1"}).status_code == 200


def test_model_keys_reach_only_the_openai_api(server, api):
    k = api.post("/api/v1/keys", json={"name": "editor", "scope": "models"}).json()
    c = server.client(k["token"])
    assert c.get("/v1/models").status_code == 200
    assert c.get("/api/v1/chats").status_code == 403
    assert c.post("/api/v1/chats/send", json={"text": "hi"}).status_code == 403
    assert c.post("/mcp", json={}).status_code == 401
    assert api.delete(f"/api/v1/keys/{k['key']['id']}").status_code == 200
    assert c.get("/v1/models").status_code == 401


# ---- chatting

def test_a_chat_streams_is_saved_and_gets_a_title(api):
    j, ev = send(api, "What is a context window?")
    assert ev[0]["type"] == "snapshot" and ev[-1]["type"] == "done"
    m = ev[-1]["message"]
    assert m["status"] == "done" and "context window" in words(m)
    assert m["stats"]["steps"] == 1 and ev[-1]["context"]["limit"] == 16384
    # snapshot plus deltas rebuild exactly the final text
    parts = [dict(p) for p in ev[0]["message"]["parts"]]
    for e in ev[1:]:
        if e["type"] == "part":
            parts[e["index"]:e["index"] + 1] = [dict(e["part"])]
        elif e["type"] == "delta":
            parts[e["index"]]["text"] += e["text"]
    assert [p.get("text") for p in parts] == [p.get("text") for p in m["parts"]]
    cid = j["chat"]["id"]
    for _ in range(50):
        c = api.get(f"/api/v1/chats/{cid}").json()["chat"]
        if c["title"] == "What a context window is":
            break
        __import__("time").sleep(0.05)
    assert c["title"] == "What a context window is" and c["state"] is None
    assert [x["role"] for x in c["messages"]] == ["user", "assistant"]


def test_editing_and_asking_again_make_branches(api):
    j, _ = send(api, "What is a context window?")
    cid, first = j["chat"]["id"], j["user"]["id"]
    j2, _ = send(api, "Write Python code", chat_id=cid, edit_of=first)
    c = api.get(f"/api/v1/chats/{cid}").json()["chat"]
    assert len(c["messages"]) == 2 and words(c["messages"][0]) == "Write Python code"
    assert c["messages"][0]["siblings"] == [first, j2["user"]["id"]]
    back = api.post(f"/api/v1/chats/{cid}/branch", json={"message_id": first}).json()["chat"]
    assert words(back["messages"][0]) == "What is a context window?" and len(back["messages"]) == 2
    r = api.post(f"/api/v1/chats/{cid}/regenerate", json={"message_id": back["messages"][1]["id"], "model": "llama3.2:3b"}).json()
    events(api, r["run_id"])
    c = api.get(f"/api/v1/chats/{cid}").json()["chat"]
    assert c["messages"][1]["model"] == "llama3.2:3b" and len(c["messages"][1]["siblings"]) == 2


def test_reading_tools_run_and_changing_tools_wait_for_a_yes(api):
    _, ev = send(api, "Is any site down?")
    tool = next(p for p in ev[-1]["message"]["parts"] if p["type"] == "tool")
    assert tool["status"] == "done" and tool["connector"]["name"] == "WebYard" and "Film shelf" in tool["result"]

    def answer(decision):
        def on(e):
            for p in e["message"]["parts"] if e["type"] == "snapshot" else [e.get("part") or {}]:   # it may have asked already
                if p.get("status") == "approval":
                    api.post(f"/api/v1/runs/{box['id']}/tool", json={"call_id": p["id"], "decision": decision})
        return on

    for decision, status in (("deny", "denied"), ("once", "done")):
        box = {}
        r = api.post("/api/v1/chats/send", json={"text": "Make a note with a packing list"}).json()
        box["id"] = r["run_id"]
        ev = events(api, r["run_id"], answer(decision))
        tool = next(p for p in ev[-1]["message"]["parts"] if p["type"] == "tool")
        assert tool["status"] == status, tool
        assert ("left your notes" in words(ev[-1]["message"])) == (decision == "deny")
        assert tool["result"].startswith("NOT DONE") == (decision == "deny")      # a soft "no" gets reported as done
        assert {"type": "state", "state": "approval"} in ev or ev[0]["state"] == "approval"


def test_small_contexts_open_apps_on_demand(server, api):
    j, ev = send(api, "Is any site down?", settings={"tool_mode": "ondemand"})
    names = [p["name"] for p in ev[-1]["message"]["parts"] if p["type"] == "tool"]
    assert names == ["open_app", "list_sites"], names
    first = next(s for s in server.engine.seen if s["s"].get("tool_mode") == "ondemand")
    assert [t["name"] for t in first["tools"]] == ["open_app"]
    # the app is opened up front when the user names it, or used it a moment ago
    _, ev = send(api, "Ask webyard whether a site is down", settings={"tool_mode": "ondemand"})
    assert [p["name"] for p in ev[-1]["message"]["parts"] if p["type"] == "tool"] == ["list_sites"]
    _, ev = send(api, "And is any site down now?", chat_id=j["chat"]["id"])
    assert [p["name"] for p in ev[-1]["message"]["parts"] if p["type"] == "tool"] == ["list_sites"]


def test_calling_an_app_as_if_it_were_a_tool_opens_it(server, api):
    real = server.engine.chat

    async def chat(model, messages, tools, s, caps, fmt=None):
        if tools and messages[-1]["role"] == "user":
            yield {"call": {"id": "c_1", "name": "WebYard", "args": {"tools": '["list_sites"]'}}}
            yield {"done": {"prompt_tokens": 10, "tokens": 5}}
            return
        async for e in real(model, messages, tools, s, caps, fmt):
            yield e
    server.engine.chat = chat
    try:
        _, ev = send(api, "Is any site down?", settings={"tool_mode": "ondemand"})
    finally:
        server.engine.chat = real
    assert [p["name"] for p in ev[-1]["message"]["parts"] if p["type"] == "tool"] == ["open_app", "list_sites"]


def test_a_garbled_tool_call_is_taken_back_and_tried_again(server, api):
    from deskgeist_server.db import Upstream
    real, tries = server.engine.chat, []

    async def chat(model, messages, tools, s, caps, fmt=None):
        if tools and len(tries) < 2:
            tries.append(s["temperature"])
            yield {"text": "Let me look."}
            raise Upstream("XML syntax error on line 24: element <function> closed by </parameter>")
        async for e in real(model, messages, tools, s, caps, fmt):
            yield e
    server.engine.chat = chat
    try:
        _, ev = send(api, "Is any site down?")
    finally:
        del server.engine.chat
    m = ev[-1]["message"]
    assert m["status"] == "done" and tries == [0.7, 0.3] and "Let me look" not in words(m)
    sys = server.engine.seen[-1]["messages"]
    assert "couldn't be read" not in sys[0]["content"]


def test_stop_keeps_what_was_written(server, api):
    server.engine.speed = 0.01
    try:
        r = api.post("/api/v1/chats/send", json={"text": "Explain a context window slowly"}).json()
        assert api.post("/api/v1/chats/send", json={"text": "more", "chat_id": r["chat"]["id"]}).status_code == 409

        seen = []

        def on(e):
            if e["type"] == "delta" and not seen:
                seen.append(1)
                api.post(f"/api/v1/runs/{r['run_id']}/stop")
        ev = events(api, r["run_id"], on)
    finally:
        server.engine.speed = 0
    m = ev[-1]["message"]
    assert m["status"] == "stopped" and words(m)
    assert api.get(f"/api/v1/chats/{r['chat']['id']}").json()["chat"]["messages"][1]["status"] == "stopped"


def test_files_reach_the_model(server, api):
    b = io.BytesIO()
    Image.new("RGB", (2000, 900), "#88aacc").save(b, "PNG")
    pic = api.post("/api/v1/files", files={"file": ("sea.png", b.getvalue())}).json()["file"]
    doc = api.post("/api/v1/files", files={"file": ("plan.md", b"# Plan\nBuy milk")}).json()["file"]
    assert pic["kind"] == "image" and doc["kind"] == "text"
    assert api.post("/api/v1/files", files={"file": ("x.zip", b"PK\x03\x04\0\0\0")}).status_code == 400
    send(api, "What is in these?", files=[pic["id"], doc["id"]])
    msg = next(s for s in reversed(server.engine.seen) if "Buy milk" in str(s["messages"]))["messages"][-1]
    assert len(msg["images"]) == 1 and "Buy milk" in msg["content"]
    # a model without eyes is told so instead of failing
    send(api, "What is in this picture?", files=[pic["id"]], model="llama3.2:3b")
    msg = next(s for s in reversed(server.engine.seen) if "can't see pictures" in str(s["messages"]))["messages"][-1]
    assert not msg["images"]
    assert api.get(pic["url"]).headers["content-type"] == "image/png"
    assert "attachment" in api.get(doc["url"]).headers["content-disposition"]
    assert httpx.get(str(api.base_url) + pic["url"]).status_code == 401


def test_chat_list_search_trash_and_export(api):
    j, _ = send(api, "Write a Python function that counts words")
    cid = j["chat"]["id"]
    hit = api.get("/api/v1/chats", params={"q": "most_common"}).json()["chats"]
    assert any(c["id"] == cid and "most_common" in c["snippet"] for c in hit)
    assert not api.get("/api/v1/chats", params={"q": "100%_nothing"}).json()["chats"]
    assert "```python" in api.get(f"/api/v1/chats/{cid}/export").text
    assert api.patch(f"/api/v1/chats/{cid}", json={"title": "Words", "pinned": True}).json()["chat"]["title"] == "Words"
    api.delete(f"/api/v1/chats/{cid}")
    assert cid not in [c["id"] for c in api.get("/api/v1/chats").json()["chats"]]
    assert cid in [c["id"] for c in api.get("/api/v1/chats?trash=true").json()["chats"]]
    assert api.post(f"/api/v1/chats/{cid}/restore").json()["chat"]["id"] == cid


# ---- models and settings

def test_models_settings_layer_up(server, api):
    got = api.get("/api/v1/models").json()
    by = {m["id"]: m for m in got["models"]}
    assert got["default_model"] == "qwen3.5:9b" and got["gpu"]["total"] == 8188 << 20
    assert by["qwen3.5:9b"]["fit"] == "gpu" and by["gpt-oss:20b"]["fit"] == "split"
    assert by["nomic-embed-text:latest"]["caps"] == ["embedding"]
    api.put("/api/v1/settings", json={"settings": {"temperature": 0.5, "system": "Call me Sam."}})
    api.put("/api/v1/models/settings", json={"id": "llama3.2:3b", "settings": {"ctx": 8192, "temperature": 0.7}})
    send(api, "hello there", model="llama3.2:3b", settings={"temperature": 0.9, "system": "Use metric units."})
    s = [x for x in server.engine.seen if x["messages"][0]["role"] == "system"][-1]
    assert (s["s"]["ctx"], s["s"]["temperature"]) == (8192, 0.9)
    assert "Call me Sam." in s["messages"][0]["content"] and "Use metric units." in s["messages"][0]["content"]
    api.put("/api/v1/settings", json={"settings": {}})
    assert api.put("/api/v1/settings", json={"settings": {"temperature": 9}}).status_code == 400
    assert api.post("/api/v1/models/load", json={"id": "nope"}).status_code == 404
    d = api.get("/api/v1/models/detail", params={"id": "qwen3.5:9b"}).json()
    assert d["defaults"] == {"temperature": 1.0, "top_k": 20, "top_p": 0.95}


def test_downloads(api):
    assert api.post("/api/v1/models/pull", json={"name": "rm -rf /"}).status_code == 400
    p = api.post("/api/v1/models/pull", json={"name": "ollama run qwen3.5:4b"}).json()["pull"]
    bad = api.post("/api/v1/models/pull", json={"name": "missing:1b"}).json()["pull"]
    for _ in range(100):
        rows = {x["id"]: x for x in api.get("/api/v1/pulls").json()["pulls"]}
        if rows[p["id"]]["status"] == "done" and rows[bad["id"]]["status"] == "error":
            break
        __import__("time").sleep(0.05)
    assert rows[p["id"]]["done"] == rows[p["id"]]["total"] > 0
    assert "does not exist" in rows[bad["id"]]["error"]
    assert "qwen3.5:4b" in [m["id"] for m in api.get("/api/v1/models").json()["models"]]
    assert api.delete("/api/v1/models", params={"id": "qwen3.5:4b"}).status_code == 200


# ---- connectors

def test_connectors_keep_keys_secret_and_explain_failures(server, api):
    got = api.get("/api/v1/connectors").json()
    assert {c["name"] for c in got["connectors"]} == {"Paperloft", "WebYard", "SmartShop"}
    notes = next(c for c in got["connectors"] if c["name"] == "Paperloft")
    assert {t["name"]: t["policy"] for t in notes["tools"]} == {"search_notes": "allow", "read_page": "allow", "create_page": "ask", "delete_page": "ask"}
    assert [a["slug"] for a in got["catalog"] if a["found"]][:1] and next(a for a in got["catalog"] if a["slug"] == "paperloft")["connected"]
    r = api.post("/api/v1/connectors", json={"name": "Broken", "url": f"{server.url}/mcp", "key": "wrong"})
    assert r.status_code == 502 and "refused the key" in r.json()["detail"]
    r = api.post("/api/v1/connectors", json={"name": "Nowhere", "url": "http://127.0.0.1:9/mcp"})
    assert r.status_code == 502 and "Nothing answers" in r.json()["detail"]
    key = api.post("/api/v1/keys", json={"name": "self"}).json()["token"]
    mine = api.post("/api/v1/connectors", json={"name": "Deskgeist", "url": f"{server.url}/mcp", "key": key}).json()["connector"]
    assert mine["has_key"] and key not in json.dumps(api.get("/api/v1/connectors").json())
    assert key.encode() not in (server.app.state.settings.data / "deskgeist.sqlite").read_bytes()
    off = api.patch(f"/api/v1/connectors/{mine['id']}/tools", json={"policies": {"ask": "off"}}).json()["connector"]
    assert off["tokens"] < mine["tokens"]
    assert api.delete(f"/api/v1/connectors/{mine['id']}").status_code == 200


def test_cloud_provider_through_our_own_api(server, api):
    key = api.post("/api/v1/keys", json={"name": "loop", "scope": "models"}).json()["token"]
    bad = api.post("/api/v1/providers", json={"name": "Loop", "base_url": f"{server.url}/v1", "key": "dgk_no"})
    assert bad.status_code == 502 and "refused the API key" in bad.json()["detail"]
    p = api.post("/api/v1/providers", json={"name": "Loop", "base_url": f"{server.url}/v1/", "key": key}).json()["provider"]
    mid = f"@{p['id']}/qwen3.5:9b"
    assert mid in [m["id"] for m in api.get("/api/v1/models").json()["models"]]
    _, ev = send(api, "Is any site down?", model=mid)                   # tool calls survive both translations
    m = ev[-1]["message"]
    assert [x["type"] for x in m["parts"]] == ["tool", "text"] and "Film shelf" in words(m)
    api.delete(f"/api/v1/providers/{p['id']}")


# ---- for other programs

def test_openai_api(server, api):
    k = api.post("/api/v1/keys", json={"name": "oa", "scope": "models"}).json()["token"]
    c = server.client(k)
    r = c.post("/v1/chat/completions", json={"model": "default", "messages": [{"role": "user", "content": "What is a context window?"}]}).json()
    assert "16k" in r["choices"][0]["message"]["content"] and r["usage"]["total_tokens"] > 0
    tools = [{"type": "function", "function": {"name": "webyard__list_sites", "description": "x", "parameters": {"type": "object", "properties": {}}}}]
    with c.stream("POST", "/v1/chat/completions", json={"model": "qwen3.5:9b", "stream": True, "tools": tools,
                                                       "messages": [{"role": "user", "content": "any site down?"}]}) as s:
        chunks = [json.loads(x[6:]) for x in s.iter_lines() if x.startswith("data: {")]
    assert chunks[-1]["choices"][0]["finish_reason"] == "tool_calls"
    assert any(ch["choices"][0]["delta"].get("tool_calls") for ch in chunks)
    e = c.post("/v1/chat/completions", json={"model": "nope:1b", "messages": [{"role": "user", "content": "x"}]})
    assert e.status_code == 404 and "error" in e.json()
    assert len(c.post("/v1/embeddings", json={"model": "nomic-embed-text", "input": ["a", "b"]}).json()["data"]) == 2


def test_mcp_server(server, api):
    import asyncio

    from mcp import ClientSession
    from mcp.client.streamable_http import streamablehttp_client
    key = api.post("/api/v1/keys", json={"name": "agent"}).json()["token"]

    async def go():
        async with streamablehttp_client(f"{server.url}/mcp", headers={"Authorization": f"Bearer {key}"}) as (r, w, _):
            async with ClientSession(r, w) as s:
                await s.initialize()
                names = {t.name for t in (await s.list_tools()).tools}
                a = json.loads((await s.call_tool("ask", {"prompt": "What is a context window?"})).content[0].text)
                chat = (await s.call_tool("read_chat", {"chat_id": a["chat_id"]})).content[0].text
                return names, a, chat
    names, a, chat = asyncio.run(go())
    assert names == {"list_models", "ask", "list_chats", "search_chats", "read_chat"}
    assert "context window" in a["answer"] and "## You" in chat


# ---- the pieces

def test_slimming():
    s = slim_schema({"type": "object", "title": "T", "properties": {
        "a": {"anyOf": [{"type": "string"}, {"type": "null"}], "default": None, "title": "A"}, "b": {"$ref": "#/$defs/B"}},
        "required": ["b"], "$defs": {"B": {"type": "object", "properties": {"c": {"type": "array", "items": {"type": "integer"}}}}}})
    assert s == {"type": "object", "required": ["b"], "properties": {
        "a": {"type": "string"}, "b": {"type": "object", "properties": {"c": {"type": "array", "items": {"type": "integer"}}}}}}
    assert short("First one. Second one that is long.", 20) == "First one."
    assert short("Do it.\n\nArgs:\n x: y", 100) == "Do it."


def test_settings_are_checked_and_instructions_add_up():
    assert clean({"ctx": "8192", "think": True, "nope": 1, "temperature": None, "stop": "END"}) == {"ctx": 8192, "think": True, "stop": ["END"]}
    with pytest.raises(Exception, match="between"):
        clean({"ctx": 10})
    m = merge({"system": "A", "temperature": 1}, {}, {"system": "B"})
    assert m["system"] == "A\n\nB" and m["ctx"] == 16384 and "ctx" not in m["_set"]


def _con(slug, n, size=300):
    tools = [{"name": f"{'list' if i % 2 else 'make'}_{w}", "title": w, "description": f"{w} " * (size // 8), "schema": {"type": "object"}, "writes": i % 2 == 0}
             for i, w in enumerate(["printer", "page", "invoice", "holiday", "garden", "recipe", "film", "song"][:n])]
    return {"id": 1, "slug": slug, "name": slug.title(), "tools": json.dumps(tools), "policies": "{}", "about": "", "color": ""}


def test_toolbox_swaps_apps_and_trims_big_ones():
    rows = [_con("alpha", 4), _con("beta", 4), _con("gamma", 8, 1600)]
    box = ToolBox(None, rows, 2048, 3.6)
    assert not box.direct and [f["name"] for f in box.functions()] == ["open_app"]
    assert box.warm("please ask Beta about the film", []) == ["Beta"]
    assert "is open" in box.open("Alpha")
    out = box.open("gamma", "print the invoice", ["list_song"])
    assert "It also has" in out and "gamma__list_song" in out
    assert box._chars() <= box.budget and box.opened[-1] == "gamma"
    assert "no such app" in box.open("delta")
    assert box.find("list_song")["fn"]["name"] == "gamma__list_song" and box.find("list_page") is None


def test_long_chats_drop_the_oldest_turns_first():
    turn = lambda i: [{"role": "user", "content": f"q{i}" + "x" * 500}, {"role": "assistant", "content": f"a{i}"}]  # noqa: E731
    head, now = [{"role": "system", "content": "s"}], [{"role": "user", "content": "now"}]
    body, dropped = Runs._fit(head, [turn(i) for i in range(6)], now, 1300, 4000, "rolling")
    assert dropped == 8 and body[1]["content"].startswith("q4") and body[-1]["content"] == "now"
    body, _ = Runs._fit(head, [turn(i) for i in range(6)], now, 1300, 4000, "middle")
    assert body[1]["content"].startswith("q0") and body[3]["content"].startswith("q5")
    with pytest.raises(Exception, match="fills the context"):
        Runs._fit(head, [turn(i) for i in range(6)], now, 1300, 4000, "stop")
    long = [{"role": "user", "content": "q"}, {"role": "assistant", "content": "", "calls": [{"id": "1", "name": "t", "args": {}}]},
            {"role": "tool", "content": "r" * 9000}, {"role": "tool", "content": "s" * 600}]
    body, _ = Runs._fit(head, [], long, 2000, 4000, "rolling")
    assert sum(len(m["content"]) for m in body) < 2000 and body[-1]["content"] == "s" * 600


def test_queued_events_dont_change_after_the_fact():
    import asyncio

    async def go():
        r = Run({"id": 1}, {"id": 2, "parts": []}, {})
        q = asyncio.Queue()
        r.subs.add(q)
        part = r.add({"type": "text", "text": "Hel"})
        part["text"] += "lo"
        r.emit({"type": "delta", "index": 0, "text": "lo"})
        return [json.loads(q.get_nowait()[1]) for _ in range(2)]
    first, second = asyncio.run(go())
    assert first["part"]["text"] + second["text"] == "Hello"


def test_unroll_keeps_calls_and_results_paired():
    out = unroll([{"type": "thinking", "text": "hm"}, {"type": "text", "text": "Let me look."},
                  {"type": "tool", "id": "1", "fn": "a__b", "name": "b", "args": {}, "result": "x" * 2000},
                  {"type": "tool", "id": "2", "fn": "open_app", "name": "open_app", "args": {}, "result": "open"},
                  {"type": "text", "text": "Found it."}])
    assert [m["role"] for m in out] == ["assistant", "tool", "assistant"]
    assert out[0]["calls"][0]["name"] == "a__b" and out[1]["content"].endswith("[shortened]")
