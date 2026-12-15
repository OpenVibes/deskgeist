"""Which models there are, what each can do, whether it fits the GPU, and downloading new ones."""

from __future__ import annotations

import asyncio
import contextlib
import re
import secrets
import shutil
import time
from typing import Any

import httpx

from .bus import Bus
from .catalog import CATALOG
from .db import DB, Conflict, GeistError, Invalid, NotFound, Upstream, iso, jdump, jload
from .engine import Ollama, OpenAI, clean_base
from .options import SPEC, clean, merge
from .secret import Vault

# each family's ghost has its own colour
TINTS = {"qwen": "#F1E9D6", "llama": "#FFC9A3", "gemma": "#9ADCF0", "mistral": "#FFB38A", "ministral": "#FFB38A",
         "phi": "#A9E5C8", "deepseek": "#93B4FF", "gpt": "#D6D2C4", "hermes": "#E8C07A", "granite": "#A5B8C9",
         "claude": "#E5A285", "gemini": "#A7C0FF", "glm": "#C3E59A", "kimi": "#D9B8F0", "nemotron": "#B6DC7C",
         "smollm": "#F5D77E", "olmo": "#F3A6B8", "bge": "#8E968F", "nomic": "#8E968F"}
BONE = "#F1E9D6"
EMBED = ("bert", "nomic-bert", "bge")
TEMPLATES = [
    {"slug": "openai", "name": "OpenAI", "base_url": "https://api.openai.com/v1", "key_where": "platform.openai.com → API keys"},
    {"slug": "anthropic", "name": "Anthropic", "base_url": "https://api.anthropic.com/v1", "key_where": "console.anthropic.com → API keys"},
    {"slug": "gemini", "name": "Google Gemini", "base_url": "https://generativelanguage.googleapis.com/v1beta/openai",
     "key_where": "aistudio.google.com → Get API key"},
    {"slug": "openrouter", "name": "OpenRouter", "base_url": "https://openrouter.ai/api/v1", "key_where": "openrouter.ai → Keys"},
    {"slug": "groq", "name": "Groq", "base_url": "https://api.groq.com/openai/v1", "key_where": "console.groq.com → API Keys"},
    {"slug": "custom", "name": "Another server", "base_url": "http://", "key_where": "Any OpenAI-compatible address: LM Studio, llama.cpp, vLLM…"},
]


def tint_for(name: str, family: str = "") -> str:
    low = name.lower()
    for k, v in TINTS.items():
        if k in low:
            return v
    return next((v for k, v in TINTS.items() if family.lower().startswith(k)), BONE)


def nice(model: str) -> str:
    """qwen3.5:9b → Qwen3.5 9B; hf.co/user/Some-Model-GGUF:Q4_K_M → Some-Model Q4_K_M"""
    name, _, tag = model.partition(":")
    if "/" in name:
        base = re.sub(r"[-_]?gguf$", "", name.rsplit("/", 1)[-1], flags=re.I)
        return f"{base} {tag}".strip() if tag not in ("", "latest") else base
    name = name[:1].upper() + name[1:]
    if tag in ("", "latest"):
        return name
    return name + " " + re.sub(r"^([\d.]+)([bmk])\b", lambda m: m[1] + m[2].upper(), tag)


class Models:
    def __init__(self, db: DB, bus: Bus, engine: Ollama, vault: Vault, default_model: str, vram_mb: int = 0) -> None:
        self.db, self.bus, self.engine, self.vault = db, bus, engine, vault
        self.fallback, self.vram_mb = default_model, vram_mb
        self._show: dict[str, dict[str, Any]] = {}
        self._gpu: dict[str, Any] | None = None
        self._gpu_at = 0.0
        self.pulls: dict[str, dict[str, Any]] = {}
        self._tasks: dict[str, asyncio.Task[None]] = {}

    # ---------------------------------------------------------------- GPU

    async def gpu(self, fresh: float = 3.0) -> dict[str, Any] | None:
        if time.monotonic() - self._gpu_at < fresh:
            return self._gpu
        self._gpu_at = time.monotonic()
        got = None
        if shutil.which("nvidia-smi"):
            with contextlib.suppress(Exception):
                p = await asyncio.create_subprocess_exec(
                    "nvidia-smi", "--query-gpu=name,memory.total,memory.used,utilization.gpu,temperature.gpu",
                    "--format=csv,noheader,nounits", stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
                out, _ = await asyncio.wait_for(p.communicate(), 5)
                name, total, used, util, temp = [x.strip() for x in out.decode().splitlines()[0].split(",")]
                num = lambda v: int(float(v)) if v.replace(".", "").isdigit() else None  # noqa: E731
                got = {"name": name.replace("NVIDIA ", "").replace(" GPU", ""), "total": int(total) << 20,
                       "used": int(used) << 20, "util": num(util), "temp": num(temp)}
        if got is None and self.vram_mb:
            with contextlib.suppress(GeistError):
                used_b = sum(m.get("size_vram") or 0 for m in await self.engine.ps())
                got = {"name": "GPU", "total": self.vram_mb << 20, "used": used_b, "util": None, "temp": None}
        self._gpu = got
        return got

    def fit(self, size: int | None) -> str | None:
        total = (self._gpu or {}).get("total")
        if not total or not size:
            return None
        if size * 1.04 + 0.9e9 <= total:          # weights plus room for a 16k context and the compute buffers
            return "gpu"
        return "split" if size <= total * 2 else "cpu"

    # ---------------------------------------------------------------- listing

    def settings_of(self, model: str) -> dict[str, Any]:
        return jload(self.db.val("SELECT settings FROM models WHERE id=?", (model,)), {}) or {}

    def defaults(self) -> dict[str, Any]:
        return self.db.meta("settings", {}) or {}

    def resolve(self, model: str, chat: dict[str, Any] | None = None) -> dict[str, Any]:
        return merge(self.defaults(), self.settings_of(model), chat)

    def ratio(self, model: str) -> float:
        return float(self.db.val("SELECT ratio FROM models WHERE id=?", (model,)) or 3.6)

    def learn_ratio(self, model: str, chars: int, tokens: int) -> None:
        if tokens > 300 and 1.5 < chars / tokens < 8:
            r = round(self.ratio(model) * 0.6 + chars / tokens * 0.4, 3)
            self.db.x("INSERT INTO models(id, ratio) VALUES(?,?) ON CONFLICT(id) DO UPDATE SET ratio=excluded.ratio", (model, r))

    @property
    def default_model(self) -> str:
        return self.db.meta("default_model") or self.fallback

    async def info(self, name: str, digest: str = "") -> dict[str, Any]:
        """What /api/show says, boiled down and cached until the model changes."""
        hit = self._show.get(name)
        if hit and (not digest or hit["digest"] == digest):
            return hit
        d = await self.engine.show(name)
        mi = d.get("model_info") or {}
        ctx = next((v for k, v in mi.items() if k.endswith(".context_length")), None)
        defaults: dict[str, Any] = {}
        for line in (d.get("parameters") or "").splitlines():
            k, _, v = line.strip().partition(" ")
            spec = next((s for s in SPEC if s["key"] == k), None)
            if spec and spec["type"] in ("int", "float"):
                with contextlib.suppress(ValueError):
                    defaults[k] = (int if spec["type"] == "int" else float)(float(v.strip()))
        caps = [c for c in d.get("capabilities") or [] if c in ("tools", "vision", "thinking", "embedding")]
        out = {"digest": digest, "caps": caps, "max_ctx": ctx, "defaults": defaults,
               "license": (d.get("license") or "").strip().splitlines()[0][:120] if d.get("license") else "",
               "details": d.get("details") or {}}
        self._show[name] = out
        return out

    async def list(self) -> dict[str, Any]:
        out: list[dict[str, Any]] = []
        engine: dict[str, Any] = {"ok": True, "version": "", "error": None}
        gpu = await self.gpu()
        try:
            engine["version"], tags, ps = await asyncio.gather(self.engine.version(), self.engine.tags(), self.engine.ps())
            loaded = {p["name"]: p for p in ps}
            infos = await asyncio.gather(*(self.info(t["name"], t.get("digest", "")) for t in tags), return_exceptions=True)
            for t, i in zip(tags, infos):
                out.append(self._local(t, i if isinstance(i, dict) else {}, loaded.get(t["name"])))
        except GeistError as e:
            engine.update(ok=False, error=e.detail)
        for p in self.db.q("SELECT * FROM providers WHERE enabled=1 ORDER BY id"):
            shown = jload(p["shown"])
            for m in jload(p["models"], []):
                if shown is None or m in shown:
                    out.append(self._cloud(p, m))
        return {"models": out, "default_model": self.default_model, "engine": engine, "gpu": gpu}

    def _local(self, t: dict[str, Any], i: dict[str, Any], p: dict[str, Any] | None) -> dict[str, Any]:
        d = {**(i.get("details") or {}), **{k: v for k, v in (t.get("details") or {}).items() if v}}
        caps = i.get("caps") or []
        if d.get("family") in EMBED and "embedding" not in caps:
            caps = [*caps, "embedding"]
        return {"id": t["name"], "provider": "local", "provider_name": "This machine", "name": nice(t["name"]),
                "family": d.get("family") or "", "params": d.get("parameter_size") or "", "quant": d.get("quantization_level") or "",
                "size": t.get("size"), "max_ctx": i.get("max_ctx"), "caps": caps,
                "loaded": {"ctx": p.get("context_length"), "size": p.get("size"), "vram": p.get("size_vram"),
                           "expires_at": p.get("expires_at")} if p else None,
                "fit": self.fit(t.get("size")), "cloud": False, "settings": self.settings_of(t["name"]), "hidden": False,
                "tint": tint_for(t["name"], d.get("family") or "")}

    def _cloud(self, p: dict[str, Any], m: str) -> dict[str, Any]:
        mid = f"@{p['id']}/{m}"
        home = bool(re.match(r"https?://(localhost|127\.|10\.|192\.168\.|100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.|172\.(1[6-9]|2\d|3[01])\.)",
                             p["base_url"]))
        return {"id": mid, "provider": str(p["id"]), "provider_name": p["name"], "name": m.rsplit("/", 1)[-1], "family": "",
                "params": "", "quant": "", "size": None, "max_ctx": None, "caps": ["tools", "vision"], "loaded": None, "fit": None,
                "cloud": not home, "settings": self.settings_of(mid), "hidden": False, "tint": tint_for(m)}

    async def get(self, model: str) -> dict[str, Any]:
        """One model by id, without listing everything (cheap enough for every message)."""
        if model.startswith("@"):
            p, m = self.provider_of(model)
            return self._cloud(p, m)
        tags = await self.engine.tags()
        t = next((t for t in tags if t["name"] == model), None) or next((t for t in tags if t["name"] == model + ":latest"), None)
        if not t:
            raise NotFound(f"{nice(model)} isn't downloaded on this machine.")
        ps = {p["name"]: p for p in await self.engine.ps()}
        return self._local(t, await self.info(t["name"], t.get("digest", "")), ps.get(t["name"]))

    def provider_of(self, model: str) -> tuple[dict[str, Any], str]:
        pid, _, m = model[1:].partition("/")
        p = self.db.one("SELECT * FROM providers WHERE id=?", (pid if pid.isdigit() else -1,))
        if not p or not m:
            raise NotFound("That model's provider was removed.")
        return p, m

    def adapter(self, model: str) -> tuple[Ollama | OpenAI, str]:
        if model.startswith("@"):
            p, m = self.provider_of(model)
            return OpenAI(p["base_url"], self.vault.open(p["secret"]), p["name"]), m
        return self.engine, model

    def save_settings(self, model: str, values: dict[str, Any]) -> None:
        self.db.x("INSERT INTO models(id, settings) VALUES(?,?) ON CONFLICT(id) DO UPDATE SET settings=excluded.settings",
                  (model, jdump(clean(values))))
        self.bus.publish({"type": "models"})

    async def load(self, model: str) -> None:
        if model.startswith("@"):
            raise Invalid("Cloud models don't need loading.")
        await self.engine.load(model, self.resolve(model))
        self.bus.publish({"type": "models"})

    async def unload(self, model: str) -> None:
        if not model.startswith("@"):
            await self.engine.unload(model)
            self.bus.publish({"type": "models"})

    async def delete(self, model: str) -> None:
        if model.startswith("@"):
            raise Invalid("Turn a cloud model off in Settings → Cloud models.")
        await self.engine.delete(model)
        self._show.pop(model, None)
        self.bus.publish({"type": "models"})

    # ---------------------------------------------------------------- getting new ones

    async def catalog(self) -> list[dict[str, Any]]:
        await self.gpu()
        have: set[str] = set()
        with contextlib.suppress(GeistError):
            have = {t["name"] for t in await self.engine.tags()}
        return [{**c, "installed": c["name"] in have, "fit": self.fit(c["size"]), "tint": tint_for(c["name"])} for c in CATALOG]

    @staticmethod
    async def _hub(path: str, params: dict[str, Any] | None = None) -> Any:
        try:
            async with httpx.AsyncClient(timeout=20, follow_redirects=True) as c:
                r = await c.get("https://huggingface.co/api" + path, params=params)
        except httpx.HTTPError:
            raise Upstream("Can't reach Hugging Face right now.") from None
        if r.status_code in (401, 404):
            raise NotFound("That repository doesn't exist or is private.")
        if r.status_code >= 400:
            raise Upstream(f"Hugging Face answered {r.status_code}.")
        return r.json()

    async def search(self, q: str) -> list[dict[str, Any]]:
        rows = await self._hub("/models", {"search": q.strip()[:80], "filter": "gguf", "sort": "downloads",
                                           "direction": -1, "limit": 24, "full": "true"})
        return [{"repo": r["id"], "downloads": r.get("downloads") or 0, "likes": r.get("likes") or 0,
                 "updated_at": r.get("lastModified")} for r in rows if not r.get("gated")]

    async def repo_files(self, repo: str) -> list[dict[str, Any]]:
        if not re.fullmatch(r"[\w.-]+/[\w.-]+", repo):
            raise Invalid("That doesn't look like a Hugging Face repository (owner/name).")
        await self.gpu()
        rows = await self._hub(f"/models/{repo}/tree/main", {"recursive": "true"})
        sizes: dict[str, int] = {}
        for f in rows:
            p = f.get("path", "")
            m = re.search(r"(?:^|[-_./])((?:UD-)?(?:IQ\d\w*|Q\d\w*|BF16|F16|F32))(?=[-.]|$)", p, re.I)
            if p.lower().endswith(".gguf") and "mmproj" not in p.lower() and m:
                sizes[m[1].upper()] = sizes.get(m[1].upper(), 0) + (f.get("size") or 0)
        return [{"quant": q, "size": s, "fit": self.fit(s), "pull": f"hf.co/{repo}:{q}"}
                for q, s in sorted(sizes.items(), key=lambda x: x[1])]

    @staticmethod
    def pull_out(p: dict[str, Any]) -> dict[str, Any]:
        return {**{k: p[k] for k in ("id", "name", "status", "done", "total", "speed", "error")}, "started_at": iso(p["started"])}

    def start_pull(self, name: str) -> dict[str, Any]:
        name = re.sub(r"^(https?://)?(www\.)?(huggingface\.co|hf\.co)/", "hf.co/", (name or "").strip())
        name = re.sub(r"^ollama (run|pull) ", "", name)
        if not re.fullmatch(r"[\w.\-/]+(:[\w.\-]+)?", name):
            raise Invalid("Type a model name such as qwen3.5:9b or hf.co/owner/repo:Q4_K_M.")
        if ":" not in name and not name.startswith("hf.co/"):
            name += ":latest"
        if any(p["name"] == name and p["status"] in ("queued", "pulling") for p in self.pulls.values()):
            raise Conflict("That model is already downloading.")
        p = {"id": secrets.token_hex(4), "name": name, "status": "queued", "done": 0, "total": 0, "speed": None,
             "error": None, "started": time.time()}
        self.pulls[p["id"]] = p
        self._tasks[p["id"]] = asyncio.create_task(self._pull(p))
        return p

    async def _pull(self, p: dict[str, Any]) -> None:
        say = lambda: self.bus.publish({"type": "pull", "pull": self.pull_out(p)})  # noqa: E731
        layers: dict[str, tuple[int, int]] = {}
        last_t, last_done, last_said = time.monotonic(), 0, 0.0
        try:
            p["status"] = "pulling"
            say()
            async for d in self.engine.pull(p["name"]):
                if d.get("digest") and d.get("total"):
                    layers[d["digest"]] = (d.get("completed") or 0, d["total"])
                p["done"], p["total"] = sum(a for a, _ in layers.values()), sum(b for _, b in layers.values())
                now = time.monotonic()
                if now - last_t >= 1:
                    v = max(0, (p["done"] - last_done) / (now - last_t))
                    p["speed"] = round(v if p["speed"] is None else p["speed"] * 0.7 + v * 0.3)
                    last_t, last_done = now, p["done"]
                if now - last_said > 0.5:
                    last_said = now
                    say()
            p.update(status="done", speed=None)
            self._show.pop(p["name"], None)
            self.bus.publish({"type": "models"})
        except asyncio.CancelledError:
            p.update(status="cancelled", speed=None)
        except GeistError as e:
            p.update(status="error", error=e.detail, speed=None)
        except Exception as e:  # noqa: BLE001
            p.update(status="error", error=f"Something went wrong ({type(e).__name__}).", speed=None)
        say()

    def cancel_pull(self, pid: str) -> dict[str, Any]:
        p = self.pulls.get(pid)
        if not p:
            raise NotFound("No such download.")
        t = self._tasks.get(pid)
        if t and not t.done():
            t.cancel()
        return p

    def forget_pull(self, pid: str) -> None:
        self.cancel_pull(pid)
        self.pulls.pop(pid, None)

    # ---------------------------------------------------------------- cloud providers

    def provider_out(self, p: dict[str, Any]) -> dict[str, Any]:
        shown = jload(p["shown"])
        return {"id": str(p["id"]), "name": p["name"], "base_url": p["base_url"], "has_key": bool(p["secret"]),
                "enabled": bool(p["enabled"]), "error": p["error"],
                "models": [{"id": m, "on": shown is None or m in shown} for m in jload(p["models"], [])]}

    def provider(self, pid: int) -> dict[str, Any]:
        p = self.db.one("SELECT * FROM providers WHERE id=?", (pid,))
        if not p:
            raise NotFound("No such provider.")
        return p

    async def add_provider(self, name: str, base_url: str, key: str) -> dict[str, Any]:
        base, name = clean_base(base_url), (name or "").strip()[:60] or "Cloud"
        ids = await OpenAI(base, key.strip(), name).models()
        chat = [i for i in ids if not re.search(r"embed|whisper|tts|dall-e|moderation|image|audio|realtime|transcribe|sora", i)]
        # a long list (OpenRouter has hundreds) starts switched off, so the picker stays usable
        pid = self.db.x("INSERT INTO providers(name, base_url, secret, models, shown, created_at) VALUES(?,?,?,?,?,?)",
                        (name, base, self.vault.lock(key.strip()), jdump(chat), jdump([]) if len(chat) > 12 else None,
                         time.time())).lastrowid
        self.bus.publish({"type": "providers"})
        self.bus.publish({"type": "models"})
        return self.provider(pid)

    async def refresh_provider(self, pid: int) -> dict[str, Any]:
        p = self.provider(pid)
        try:
            ids = await OpenAI(p["base_url"], self.vault.open(p["secret"]), p["name"]).models()
            self.db.update("providers", pid, {"models": jdump(ids), "error": None})
        except GeistError as e:
            self.db.update("providers", pid, {"error": e.detail})
        self.bus.publish({"type": "providers"})
        self.bus.publish({"type": "models"})
        return self.provider(pid)

    async def aclose(self) -> None:
        for t in self._tasks.values():
            t.cancel()
        await self.engine.aclose()
