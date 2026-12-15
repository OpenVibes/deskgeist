"""Talking to the things that run models: the local Ollama, and OpenAI-compatible APIs with the owner's key.

Both take the same neutral messages and yield the same small events, so the chat loop never cares which one
it is using:

    message  {"role": "system|user|assistant|tool", "content": str, "images": [base64], "thinking": str,
              "calls": [{"id", "name", "args"}], "call_id": str, "name": str}
    event    {"thinking": str} | {"text": str} | {"call": {"id", "name", "args"}}
             | {"done": {"prompt_tokens", "tokens", "tps", "load_ms", "reason"}}
"""

from __future__ import annotations

import json
import secrets
import time
from typing import Any, AsyncIterator

import httpx

from .db import Invalid, NotFound, Upstream, jdump

TIMEOUT = httpx.Timeout(None, connect=6)
OPTION_KEYS = {"ctx": "num_ctx", "gpu_layers": "num_gpu", "batch": "num_batch", "threads": "num_thread",
               "temperature": "temperature", "top_p": "top_p", "top_k": "top_k", "min_p": "min_p",
               "repeat_penalty": "repeat_penalty", "presence_penalty": "presence_penalty",
               "frequency_penalty": "frequency_penalty", "seed": "seed", "max_tokens": "num_predict", "stop": "stop"}
LOAD_KEYS = ("ctx", "gpu_layers", "batch", "threads")


def options(s: dict[str, Any], only: tuple[str, ...] | None = None) -> dict[str, Any]:
    return {o: s[k] for k, o in OPTION_KEYS.items() if s.get(k) not in (None, "", []) and (only is None or k in only)}


def keep_alive(s: dict[str, Any]) -> Any:
    m = s.get("keep_alive")
    return "10m" if m is None else -1 if m < 0 else 0 if m == 0 else f"{int(m)}m"


def args_of(raw: Any) -> dict[str, Any]:
    if isinstance(raw, dict):
        return raw
    try:
        v = json.loads(raw or "{}")
        return v if isinstance(v, dict) else {"value": v}
    except ValueError:
        return {"_raw": str(raw)}


class Ollama:
    def __init__(self, url: str) -> None:
        self.url = url
        self.http = httpx.AsyncClient(base_url=url, timeout=TIMEOUT)

    async def aclose(self) -> None:
        await self.http.aclose()

    # ---------------------------------------------------------------- plain calls

    async def _json(self, method: str, path: str, body: dict[str, Any] | None = None, timeout: float = 30) -> dict[str, Any]:
        try:
            r = await self.http.request(method, path, json=body, timeout=timeout)
        except httpx.TimeoutException:
            raise Upstream("Ollama took too long to answer.") from None
        except httpx.HTTPError:
            raise Upstream(f"Can't reach Ollama at {self.url}. Is it running?") from None
        if r.status_code == 404:
            raise NotFound(self._why(r.content) or "Ollama doesn't have that model.")
        if r.status_code >= 400:
            raise Upstream(self._why(r.content) or f"Ollama answered {r.status_code}.")
        return r.json() if r.content else {}

    @staticmethod
    def _why(content: bytes) -> str:
        try:
            e = json.loads(content).get("error")
            return (e.get("message") if isinstance(e, dict) else e) or ""
        except (ValueError, AttributeError):
            return ""

    async def version(self) -> str:
        return (await self._json("GET", "/api/version", timeout=4)).get("version", "")

    async def tags(self) -> list[dict[str, Any]]:
        return (await self._json("GET", "/api/tags")).get("models") or []

    async def ps(self) -> list[dict[str, Any]]:
        return (await self._json("GET", "/api/ps")).get("models") or []

    async def show(self, name: str) -> dict[str, Any]:
        return await self._json("POST", "/api/show", {"model": name})

    async def load(self, name: str, s: dict[str, Any]) -> None:
        await self._json("POST", "/api/generate", {"model": name, "options": options(s, LOAD_KEYS),
                                                   "keep_alive": keep_alive(s)}, timeout=600)

    async def unload(self, name: str) -> None:
        await self._json("POST", "/api/generate", {"model": name, "keep_alive": 0}, timeout=60)

    async def delete(self, name: str) -> None:
        await self._json("DELETE", "/api/delete", {"model": name})

    async def embed(self, name: str, inputs: list[str]) -> dict[str, Any]:
        return await self._json("POST", "/api/embed", {"model": name, "input": inputs}, timeout=300)

    async def _lines(self, path: str, body: dict[str, Any]) -> AsyncIterator[dict[str, Any]]:
        try:
            async with self.http.stream("POST", path, json=body) as r:
                if r.status_code >= 400:
                    why = self._why(await r.aread())
                    raise (NotFound if r.status_code == 404 else Upstream)(why or f"Ollama answered {r.status_code}.")
                async for line in r.aiter_lines():
                    if line.strip():
                        d = json.loads(line)
                        if d.get("error"):
                            raise Upstream(str(d["error"]))
                        yield d
        except httpx.ConnectError:
            raise Upstream(f"Can't reach Ollama at {self.url}. Is it running?") from None
        except httpx.HTTPError as e:
            raise Upstream(f"The connection to Ollama broke ({type(e).__name__}).") from None

    def pull(self, name: str) -> AsyncIterator[dict[str, Any]]:
        return self._lines("/api/pull", {"model": name, "stream": True})

    # ---------------------------------------------------------------- chat

    @staticmethod
    def wire(messages: list[dict[str, Any]]) -> list[dict[str, Any]]:
        out = []
        for m in messages:
            w: dict[str, Any] = {"role": m["role"], "content": m.get("content") or ""}
            if m.get("images"):
                w["images"] = m["images"]
            if m.get("thinking"):
                w["thinking"] = m["thinking"]
            if m.get("calls"):
                w["tool_calls"] = [{"function": {"name": c["name"], "arguments": c["args"]}} for c in m["calls"]]
            if m["role"] == "tool":
                w["tool_name"] = m.get("name", "")
            out.append(w)
        return out

    async def chat(self, model: str, messages: list[dict[str, Any]], tools: list[dict[str, Any]], s: dict[str, Any],
                   caps: list[str], fmt: Any = None) -> AsyncIterator[dict[str, Any]]:
        body: dict[str, Any] = {"model": model, "messages": self.wire(messages), "stream": True,
                                "options": options(s), "keep_alive": keep_alive(s)}
        if "thinking" in caps:
            body["think"] = bool(s.get("think"))
        if tools:
            body["tools"] = [{"type": "function", "function": t} for t in tools]
        if fmt is not None:
            body["format"] = fmt
        async for d in self._lines("/api/chat", body):
            m = d.get("message") or {}
            if m.get("thinking"):
                yield {"thinking": m["thinking"]}
            if m.get("content"):
                yield {"text": m["content"]}
            for c in m.get("tool_calls") or []:
                f = c.get("function") or {}
                yield {"call": {"id": c.get("id") or "c_" + secrets.token_hex(5), "name": f.get("name", ""),
                                "args": args_of(f.get("arguments"))}}
            if d.get("done"):
                n, ns = d.get("eval_count") or 0, d.get("eval_duration") or 0
                yield {"done": {"prompt_tokens": d.get("prompt_eval_count") or 0, "tokens": n,
                                "tps": round(n / (ns / 1e9), 1) if n and ns else None,
                                "load_ms": round((d.get("load_duration") or 0) / 1e6), "reason": d.get("done_reason") or "stop"}}


class OpenAI:
    """Any API that speaks the OpenAI chat format: OpenAI, Anthropic, Gemini, OpenRouter, Groq, LM Studio…"""

    def __init__(self, base_url: str, key: str = "", name: str = "The API") -> None:
        self.base, self.key, self.name = base_url.rstrip("/"), key, name

    def headers(self) -> dict[str, str]:
        h = {"Authorization": f"Bearer {self.key}"} if self.key else {}
        if "api.anthropic.com" in self.base and self.key:
            h.update({"x-api-key": self.key, "anthropic-version": "2023-06-01"})   # its model list wants these
        return h

    def _raise(self, status: int, content: bytes) -> None:
        why = Ollama._why(content)
        if not why:
            try:
                j = json.loads(content)
                why = (j[0] if isinstance(j, list) and j else j).get("error", {}).get("message", "")
            except (ValueError, AttributeError, IndexError):
                why = ""
        if status in (401, 403):
            raise Upstream(f"{self.name} refused the API key{': ' + why if why else '.'}")
        raise Upstream(f"{self.name} answered {status}{': ' + why if why else '.'}")

    async def models(self) -> list[str]:
        try:
            async with httpx.AsyncClient(timeout=20) as c:
                r = await c.get(self.base + "/models", headers=self.headers(), params={"limit": 1000}
                                if "anthropic" in self.base else None)
        except httpx.HTTPError as e:
            raise Upstream(f"Can't reach {self.base} ({type(e).__name__}).") from None
        if r.status_code >= 400:
            self._raise(r.status_code, r.content)
        try:
            data = r.json()
            rows = data.get("data") or data.get("models") or []
            ids = [str(x.get("id") or x.get("name")) for x in rows if isinstance(x, dict)]
        except (ValueError, AttributeError):
            raise Upstream(f"{self.name} didn't return a model list. Check the address ends in /v1.") from None
        return sorted({i.removeprefix("models/") for i in ids if i and i != "None"})

    @staticmethod
    def wire(messages: list[dict[str, Any]]) -> list[dict[str, Any]]:
        out = []
        for m in messages:
            w: dict[str, Any] = {"role": m["role"], "content": m.get("content") or ""}
            if m.get("images"):
                w["content"] = [{"type": "text", "text": m.get("content") or ""}] + [
                    {"type": "image_url", "image_url": {"url": f"data:image/jpeg;base64,{b}"}} for b in m["images"]]
            if m.get("calls"):
                w["tool_calls"] = [{"id": c["id"], "type": "function",
                                    "function": {"name": c["name"], "arguments": jdump(c["args"])}} for c in m["calls"]]
                w["content"] = w["content"] or None
            if m["role"] == "tool":
                w["tool_call_id"] = m.get("call_id", "")
            out.append(w)
        return out

    async def chat(self, model: str, messages: list[dict[str, Any]], tools: list[dict[str, Any]], s: dict[str, Any],
                   caps: list[str], fmt: Any = None) -> AsyncIterator[dict[str, Any]]:
        body: dict[str, Any] = {"model": model, "messages": self.wire(messages), "stream": True,
                                "stream_options": {"include_usage": True}}
        for k in ("temperature", "top_p", "max_tokens", "stop", "seed", "presence_penalty", "frequency_penalty"):
            if s.get("_set", {}).get(k) not in (None, "", []):       # only what the owner set, never our defaults
                body[k] = s[k]
        if tools:
            body["tools"] = [{"type": "function", "function": t} for t in tools]
        calls: dict[int, dict[str, Any]] = {}
        usage: dict[str, Any] = {}
        reason, t0, pieces = "stop", 0.0, 0
        try:
            async with httpx.AsyncClient(timeout=httpx.Timeout(300, connect=10)) as c, \
                    c.stream("POST", self.base + "/chat/completions", json=body, headers=self.headers()) as r:
                if r.status_code >= 400:
                    self._raise(r.status_code, await r.aread())
                async for line in r.aiter_lines():
                    if not line.startswith("data:"):
                        continue
                    data = line[5:].strip()
                    if data == "[DONE]":
                        break
                    d = json.loads(data)
                    if d.get("error"):
                        raise Upstream(f"{self.name}: {(d['error'] or {}).get('message', 'error')}")
                    usage = d.get("usage") or usage
                    for ch in d.get("choices") or []:
                        delta = ch.get("delta") or {}
                        t0 = t0 or time.monotonic()
                        think = delta.get("reasoning_content") or delta.get("reasoning")
                        if isinstance(think, str) and think:
                            yield {"thinking": think}
                        if delta.get("content"):
                            pieces += 1
                            yield {"text": delta["content"]}
                        for tc in delta.get("tool_calls") or []:
                            cur = calls.setdefault(tc.get("index", len(calls)), {"id": "", "name": "", "args": ""})
                            f = tc.get("function") or {}
                            cur["id"] = tc.get("id") or cur["id"]
                            cur["name"] += f.get("name") or ""
                            cur["args"] += f.get("arguments") or ""
                        reason = ch.get("finish_reason") or reason
        except httpx.HTTPError as e:
            raise Upstream(f"The connection to {self.name} broke ({type(e).__name__}).") from None
        for c_ in calls.values():
            yield {"call": {"id": c_["id"] or "c_" + secrets.token_hex(5), "name": c_["name"], "args": args_of(c_["args"])}}
        n = usage.get("completion_tokens") or pieces
        dt = time.monotonic() - t0 if t0 else 0
        yield {"done": {"prompt_tokens": usage.get("prompt_tokens") or 0, "tokens": n,
                        "tps": round(n / dt, 1) if n and dt > 0.05 else None, "load_ms": 0, "reason": reason}}


def clean_base(url: str) -> str:
    url = (url or "").strip().rstrip("/")
    if not url.startswith(("http://", "https://")):
        raise Invalid("The address must start with http:// or https://.")
    for tail in ("/chat/completions", "/models"):
        url = url.removesuffix(tail)
    return url
