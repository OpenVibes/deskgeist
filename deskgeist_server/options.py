"""Every knob a chat has, in one list. Clients build their settings screens from it, so a new knob added here
shows up in the web app, the Mac app and the Android app without a release."""

from __future__ import annotations

from typing import Any

from .db import Invalid

SPEC: list[dict[str, Any]] = [
    # -- loading the model (changing one reloads it)
    {"key": "ctx", "label": "Context window", "group": "load", "type": "int", "min": 2048, "max": 262144, "step": 1024,
     "unit": "tokens", "default": 16384, "local_only": True,
     "help": "How much the model can see at once: instructions, tools, the chat and its answer. Bigger uses more GPU memory."},
    {"key": "gpu_layers", "label": "Layers on the GPU", "group": "load", "type": "int", "min": 0, "max": 200, "step": 1,
     "default": None, "local_only": True,
     "help": "Empty lets the engine fit as many as it can. 0 runs on the CPU only."},
    {"key": "batch", "label": "Prompt batch size", "group": "load", "type": "int", "min": 32, "max": 4096, "step": 32,
     "default": None, "local_only": True, "help": "Bigger reads long prompts faster and uses a little more GPU memory."},
    {"key": "threads", "label": "CPU threads", "group": "load", "type": "int", "min": 1, "max": 128, "step": 1,
     "default": None, "local_only": True, "help": "Only matters when part of the model runs on the CPU."},
    {"key": "keep_alive", "label": "Keep in memory", "group": "load", "type": "int", "min": -1, "max": 1440, "step": 1,
     "unit": "minutes", "default": 10, "local_only": True,
     "help": "How long the model stays loaded after an answer. -1 keeps it until you unload it, 0 frees the GPU at once."},
    # -- sampling
    {"key": "temperature", "label": "Temperature", "group": "sampling", "type": "float", "min": 0, "max": 2, "step": 0.05,
     "default": None, "help": "Low is focused and repeatable, high is more varied."},
    {"key": "top_p", "label": "Top P", "group": "sampling", "type": "float", "min": 0, "max": 1, "step": 0.01,
     "default": None, "help": "Choose only from the most likely words that add up to this share."},
    {"key": "top_k", "label": "Top K", "group": "sampling", "type": "int", "min": 0, "max": 200, "step": 1,
     "default": None, "local_only": True, "help": "Choose only from this many of the most likely words. 0 turns it off."},
    {"key": "min_p", "label": "Min P", "group": "sampling", "type": "float", "min": 0, "max": 1, "step": 0.01,
     "default": None, "local_only": True, "help": "Skip words much less likely than the best one."},
    {"key": "repeat_penalty", "label": "Repeat penalty", "group": "sampling", "type": "float", "min": 0.5, "max": 2,
     "step": 0.01, "default": None, "local_only": True, "help": "Above 1 discourages repeating the same words."},
    {"key": "presence_penalty", "label": "Presence penalty", "group": "sampling", "type": "float", "min": -2, "max": 2,
     "step": 0.1, "default": None, "help": "Above 0 nudges the model towards new topics. Left empty, it is off while connectors are in use: it garbles tool calls."},
    {"key": "frequency_penalty", "label": "Frequency penalty", "group": "sampling", "type": "float", "min": -2, "max": 2,
     "step": 0.1, "default": None, "help": "Above 0 discourages words that already appeared often."},
    {"key": "max_tokens", "label": "Longest answer", "group": "sampling", "type": "int", "min": 16, "max": 65536, "step": 16,
     "unit": "tokens", "default": None, "help": "Stop an answer at this length. Empty means no limit but the context window."},
    {"key": "seed", "label": "Seed", "group": "sampling", "type": "int", "min": 0, "max": 2147483647, "step": 1,
     "default": None, "help": "The same seed and prompt give the same answer. Empty picks a new one each time."},
    {"key": "stop", "label": "Stop at", "group": "sampling", "type": "list", "default": None,
     "help": "End the answer when one of these texts appears. One per line."},
    # -- behaviour
    {"key": "system", "label": "Instructions", "group": "behaviour", "type": "text", "default": "",
     "help": "What the model should know about you and how it should answer. Sent with every message."},
    {"key": "think", "label": "Think before answering", "group": "behaviour", "type": "bool", "default": False,
     "help": "Slower and better at hard questions. Only for models that can."},
    {"key": "overflow", "label": "When the chat gets too long", "group": "behaviour", "type": "enum", "default": "rolling",
     "options": [{"value": "rolling", "label": "Drop the oldest messages"},
                 {"value": "middle", "label": "Keep the first, drop the middle"},
                 {"value": "stop", "label": "Stop and tell me"}],
     "help": "Nothing is deleted from the chat; the model just stops seeing it."},
    {"key": "tool_mode", "label": "Connector tools", "group": "behaviour", "type": "enum", "default": "auto",
     "options": [{"value": "auto", "label": "Automatic"}, {"value": "all", "label": "Always show every tool"},
                 {"value": "ondemand", "label": "Open each app when needed"}],
     "help": "Tool lists take up context. Automatic shows them all when they fit in a third of it, and otherwise lets the "
             "model open one app at a time."},
    {"key": "max_steps", "label": "Most tool rounds per answer", "group": "behaviour", "type": "int", "min": 1, "max": 50,
     "step": 1, "default": 12, "help": "The model has to answer with what it has after this many."},
    {"key": "tool_output", "label": "Longest tool result", "group": "behaviour", "type": "int", "min": 500, "max": 100000,
     "step": 500, "unit": "characters", "default": 8000, "help": "Longer results are cut before the model reads them."},
]
BY_KEY = {s["key"]: s for s in SPEC}

PRESETS = [
    ("Precise", {"temperature": 0.2, "top_p": 0.9, "presence_penalty": 0}),
    ("Creative", {"temperature": 1.2, "top_p": 0.98, "min_p": 0.02}),
    ("Deep thinker", {"think": True, "temperature": 0.6, "presence_penalty": 0}),
    ("Short answers", {"max_tokens": 400, "system": "Answer in at most three sentences unless I ask for more."}),
]


def clean(values: dict[str, Any] | None) -> dict[str, Any]:
    """Keep known keys with sane values; null or empty means "not set here" and is dropped."""
    out: dict[str, Any] = {}
    for k, v in (values or {}).items():
        s = BY_KEY.get(k)
        if s is None or v is None or (v == "" and k != "system"):
            continue
        t = s["type"]
        try:
            if t in ("int", "float"):
                if isinstance(v, bool):
                    raise ValueError
                v = int(float(v)) if t == "int" else float(v)
                if not s["min"] <= v <= s["max"]:
                    raise Invalid(f"{s['label']} must be between {s['min']:g} and {s['max']:g}.")
            elif t == "bool":
                if not isinstance(v, bool):
                    raise ValueError
            elif t == "enum":
                if v not in [o["value"] for o in s["options"]]:
                    raise ValueError
            elif t == "list":
                v = [str(x)[:100] for x in ([v] if isinstance(v, str) else list(v)) if str(x)][:8]
                if not v:
                    continue
            else:
                v = str(v)[:20000]
                if not v.strip():
                    continue
        except (TypeError, ValueError):
            raise Invalid(f"That isn't a value {s['label']} can take.") from None
        out[k] = v
    return out


def merge(*layers: dict[str, Any] | None) -> dict[str, Any]:
    """Spec defaults under the given layers (weakest first). `_set` holds what someone chose, without our defaults."""
    chosen: dict[str, Any] = {}
    texts: list[str] = []
    for layer in layers:
        chosen.update({k: v for k, v in (layer or {}).items() if v is not None})
        text = ((layer or {}).get("system") or "").strip()
        if text and text not in texts:
            texts.append(text)
    if texts:                                    # instructions add up instead of replacing each other
        chosen["system"] = "\n\n".join(texts)
    out = {s["key"]: s["default"] for s in SPEC}
    out.update(chosen)
    out["_set"] = chosen
    return out
