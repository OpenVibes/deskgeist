"""Short lists a new server starts with: models worth trying, and sibling apps that speak MCP."""

from __future__ import annotations


def _m(name: str, title: str, blurb: str, params: str, size: int, *caps: str) -> dict[str, object]:
    return {"name": name, "title": title, "blurb": blurb, "family": name.split(":")[0], "params": params, "size": size,
            "caps": list(caps)}


CATALOG = [
    _m("qwen3.5:9b", "Qwen3.5 9B", "The best all-rounder for an 8 GB card: chats, sees pictures, thinks and uses tools well.",
       "9B", 6550825373, "tools", "vision", "thinking"),
    _m("qwen3.5:4b", "Qwen3.5 4B", "The same family at half the size. Quick, and leaves room for other GPU work.",
       "4B", 3324173757, "tools", "vision", "thinking"),
    _m("qwen3.5:2b", "Qwen3.5 2B", "Small and fast, for short questions and older machines.", "2B", 2683396637, "tools", "vision", "thinking"),
    _m("ministral-3:8b", "Ministral 3 8B", "Mistral's edge model. Good at European languages and tools.", "8B", 6022236102, "tools", "vision"),
    _m("gemma4:e4b", "Gemma 4 E4B", "Google's small model, friendly and good with pictures.", "E4B", 6583656264, "tools", "vision", "thinking"),
    _m("qwen2.5-coder:7b", "Qwen2.5 Coder 7B", "Writes and explains code.", "7B", 4683087074, "tools"),
    _m("deepseek-r1:8b", "DeepSeek R1 8B", "Always reasons step by step. Slow, careful answers.", "8B", 5225375560, "thinking"),
    _m("granite4:tiny-h", "Granite 4 Tiny", "IBM's hybrid model: long contexts in little memory, steady with tools.", "7B", 4230994792, "tools"),
    _m("llama3.2:3b", "Llama 3.2 3B", "Meta's small model, quick on almost anything.", "3B", 2019392628, "tools"),
    _m("phi4-mini:3.8b", "Phi-4 Mini", "Microsoft's small model, good at maths and logic for its size.", "3.8B", 2491876363, "tools"),
    _m("gpt-oss:20b", "gpt-oss 20B", "Strong at reasoning and tools. Runs partly on the CPU with an 8 GB card.", "20B", 13793441427, "tools", "thinking"),
    _m("qwen3.6:35b-a3b", "Qwen3.6 35B A3B", "A big mixture-of-experts model that stays usable when it spills into normal memory.",
       "35B", 22621314161, "tools", "vision", "thinking"),
]


def _a(slug: str, name: str, about: str, color: str, port: int, prefix: str) -> dict[str, object]:
    return {"slug": slug, "name": name, "about": about, "color": color, "port": port, "key_prefix": prefix,
            "key_where": "Settings → AI access"}


APPS = [
    _a("paperloft", "Paperloft", "Your notes: search, read, write and reorganise pages.", "#FFE14D", 8800, "nsk_"),
    _a("tasteful", "Tasteful", "Your taste library, so answers and designs come out the way you like them.", "#B79CFF", 8820, "tsk_"),
    _a("smartshop", "SmartShop", "Shopping boards with every store's price on one card.", "#FFB02E", 8910, "shk_"),
    _a("smartmail", "Smart Mail", "The inbox your agents write to: send, ask and read replies.", "#22C7B8", 8770, "smk_"),
    _a("webyard", "WebYard", "Every web app on your server and whether it is up.", "#4C8DFF", 8780, "wyk_"),
    _a("smartlab", "Smart Lab", "Notebooks, runs and trained models.", "#FF6A2B", 8900, "slk_"),
    _a("printify", "Printify", "Merge, edit and print documents.", "#FF7A45", 8810, "pfk_"),
    _a("reelwell", "Reelwell", "Your rendered videos, grouped into projects with versions.", "#22D3A6", 8880, "rwk_"),
    _a("appyard", "AppYard", "Your own app store: versions, uploads and installs.", "#E5398A", 8860, "ayk_"),
    _a("icon-gallery", "Icon Gallery", "Icons, wallpapers, images and frames.", "#F2B632", 8870, "igk_"),
    _a("pingset", "Pingset", "Your chats and calls: read and send messages.", "#14B8A6", 8850, "psk_"),
    _a("daytrail", "Daytrail", "What got made each day, and who or which agent made it.", "#E3C08D", 8940, "dtk_"),
    _a("hookmill", "Hookmill", "Post ideas, drafts and a calendar from the day's work.", "#EDE35B", 8930, "hmk_"),
    _a("texloft", "Texloft", "Your LaTeX documents: search, read, edit and build them.", "#9ADCF0", 8950, "txk_"),
    _a("refgrove", "Refgrove", "Your research papers: search, passages, citations and the map.", "#FF9DB0", 8960, "rgk_"),
    _a("idlebeat", "Idlebeat", "Your coding agents: send them notes and files.", "#C6F36B", 8840, ""),
]
