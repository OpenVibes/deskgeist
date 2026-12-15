<p align="center">
  <img src="brand/icon.svg" width="96" height="96" alt="Deskgeist icon: a small ghost under a green desk">
</p>

<h1 align="center">Deskgeist</h1>

<p align="center">
  <b>The mind under your desk.</b><br>
  A self-hosted chat for the AI models on your own computer. It loads and unloads them, lets them use your apps through MCP, and asks you before anything is changed.<br>
  Runs in one Docker container next to Ollama. No cloud needed, no telemetry.
</p>

<p align="center">
  <a href="https://openvibes.github.io/deskgeist/"><b>Website</b></a> ·
  <a href="https://github.com/OpenVibes/deskgeist/releases/latest">Download</a> ·
  <a href="https://github.com/OpenVibes/deskgeist/releases/latest/download/Deskgeist_demo.mp4">Watch the film</a> ·
  <a href="#run-it">Run it</a> ·
  <a href="#connect-your-apps">Connectors</a> ·
  <a href="#use-it-from-other-programs">API and MCP</a> ·
  <a href="#security">Security</a>
</p>

<p align="center">
  <img src="docs/shots/approval.png" alt="A chat in Deskgeist: the model wants to create a packing list page in a notes app, the card shows the title, parent and text, with the buttons Allow, Allow in this chat, Always allow and Don't">
</p>

You have a computer with a decent graphics card, a few models in Ollama and some apps you host yourself. Deskgeist puts a chat in front of them that you can open from any of your devices. The model can look things up in your notes, your server dashboard or your shopping lists, and when it wants to change something you see exactly what, and say yes or no.

## Features

**Models**
- **Everything in one list.** Every model Ollama has, with its size, what it can do (see pictures, use tools, think) and whether it fits your graphics card. Wake one, put it to sleep, see what it takes in GPU memory.
- **Download more.** Pick from a short list, search Hugging Face for GGUF files, or type a name like `qwen3.5:4b`. Downloads show speed and time left.
- **Every knob.** Context window (16k to start with), GPU layers, batch size, threads, how long it stays loaded, temperature, Top P, Top K, Min P, penalties, seed, stop words and more. Set them for every chat, for one model or for one chat; the form shows which level a value comes from.
- **Presets.** Save a set of settings under a name and use it in any chat.
- **Cloud models, if you want them.** Add a key for OpenAI, Anthropic, Gemini, OpenRouter, Groq or any OpenAI-compatible address. They are marked "leaves your machine".

**Chatting**
- **Answers survive you leaving.** They are written on the server. Close the tab or lock the phone, and the answer is there when you come back.
- **Edit, retry, compare.** Change an earlier message or ask for the answer again, also from another model. Every version is kept and you can step between them.
- **Pictures and files.** Attach images for models that can see, and PDFs or text files for all of them, up to 20 MB each.
- **Thinking on demand.** One switch, with the reasoning folded away.
- **An honest meter.** It shows how full the context window is, and says when older messages no longer fit.

**Connectors**
- **Your apps as tools.** Connect any MCP server over HTTP. Deskgeist reads its tools and gives them to the model.
- **Allow, Ask or Off, per tool.** Tools that only read start on Allow. Tools that change something start on Ask: you see every argument and choose once, in this chat, always, or no.
- **Made for small context windows.** If the tools would crowd the window, the model gets a list of your apps and opens the one it needs.

<table>
  <tr>
    <td><img src="docs/shots/home.png" alt="The new chat screen: a green desk that is the message box, a ghost under it, and suggested questions"></td>
    <td><img src="docs/shots/models.png" alt="The models page: GPU memory in use, five installed models with Wake and Put to sleep buttons, and a box to download more"></td>
  </tr>
  <tr>
    <td align="center"><sub>A new chat: the message box is the desk</sub></td>
    <td align="center"><sub>Models: what is installed, awake, and fits</sub></td>
  </tr>
  <tr>
    <td><img src="docs/shots/settings.png" alt="The settings panel for one chat, with presets and context window sizes from 4k to 128k"></td>
    <td><img src="docs/shots/connector.png" alt="A connected notes app: reading tools on Allow, changing tools on Ask"></td>
  </tr>
  <tr>
    <td align="center"><sub>Settings for one chat</sub></td>
    <td align="center"><sub>A connector: Allow, Ask or Off for each tool</sub></td>
  </tr>
</table>

On the phone, the same chats, with the question in a notification when you're elsewhere:

<table>
  <tr>
    <td><img src="docs/shots/phone-home.png" alt="The Android app's new chat screen: the message box as a green desk with the ghost under it"></td>
    <td><img src="docs/shots/phone-approval.png" alt="The Android app asking before a notes app creates a page, with Allow, Allow in this chat, Always allow and Don't"></td>
    <td><img src="docs/shots/phone-answer.png" alt="An answer in the Android app with a table of four apps, one of them down"></td>
  </tr>
</table>

<sub>Screenshots show the built-in demo: made-up chats, apps and a pretend model.</sub>

## Run it

You need Docker with Compose v2 on Linux, and [Ollama](https://ollama.com) on the same machine.

1. Get a model. This one is 6.6 GB and fits an 8 GB card with a 16k window:

   ```sh
   ollama pull qwen3.5:9b
   ```

2. Get the code:

   ```sh
   git clone https://github.com/OpenVibes/deskgeist.git
   ```

3. Build and start it:

   ```sh
   cd deskgeist/server && docker compose up -d --build
   ```

4. Open `http://<server>:8920/app/` and create your account. It is the only one; nobody else can register after that.

Your chats, attachments and keys live in the Docker volume `deskgeist_data`. `docker compose down -v` deletes it.

To look around first, without Ollama: `pip install -e .`, then `deskgeist demo`, and open `http://127.0.0.1:8921/app/` (`demo@example.com` / `demo-password-1`). The demo lives in a temporary folder and is gone when you stop it.

Measured on a laptop RTX 4060 (8 GB) with `qwen3.5:9b` in Q4_K_M and a 16k window: 6.0 GB of GPU memory, about 42 tokens a second, 6 seconds to wake up.

## Connect your apps

Open **Connectors**, choose **Connect by address**, and give the app's MCP address and key. Apps from the same family (Paperloft, Tasteful, WebYard, SmartShop, Smart Mail, Smart Lab, Printify, Reelwell, AppYard, Icon Gallery, Pingset) are found on their own ports and only need a key.

From a script on the server, with the key on standard input:

```sh
docker exec -i deskgeist-api-1 deskgeist add-connector --name "My notes" --url http://127.0.0.1:8800/mcp < key.txt
```

## Use it from other programs

Make a key under **Settings → API keys**. Keys start with `dgk_`: *models* keys can only talk to models, *full* keys can also use your chats and the MCP server.

Anything that speaks the OpenAI format works with the base address `http://<server>:8920/v1`:

```sh
curl http://<server>:8920/v1/chat/completions -H "Authorization: Bearer dgk_…" -H "Content-Type: application/json" -d '{"model": "qwen3.5:9b", "messages": [{"role": "user", "content": "Hello"}]}'
```

Claude Code and other agents can hand small jobs to your local model through MCP:

```sh
claude mcp add --transport http deskgeist http://<server>:8920/mcp --header "Authorization: Bearer dgk_…"
```

Its tools are `ask`, `list_models`, `list_chats`, `read_chat` and `search_chats`.

## Apps

| | |
|---|---|
| **Web** | `http://<server>:8920/app/`, also on a phone. ⌘K or Ctrl K jumps anywhere. |
| **Mac** | [Download `Deskgeist-mac.dmg`](https://github.com/OpenVibes/deskgeist/releases/latest/download/Deskgeist-mac.dmg) for macOS 14 and later (or build with `macos/build.sh`). Adds a quick question window on ⌥ Space, a menu bar item and notifications. |
| **Android** | [Download `Deskgeist-android.apk`](https://github.com/OpenVibes/deskgeist/releases/latest/download/Deskgeist-android.apk) for Android 10 and later (or build with `android/build.sh release`). A native app; notifications can allow or refuse a tool. |

Both ask for your server's address the first time. The Mac app isn't notarised, so open it the first time with right-click → Open.

## Settings

Copy `server/.env.example` to `server/.env`. Every line is optional.

| Variable | Default | What it does |
|---|---|---|
| `DESKGEIST_PORT` | `8920` | Port |
| `DESKGEIST_BIND` | `0.0.0.0` | Address to listen on |
| `DESKGEIST_OLLAMA` | `http://127.0.0.1:11434` | Where Ollama is |
| `DESKGEIST_MODEL` | `qwen3.5:9b` | The first default model; change it later in the app |
| `DESKGEIST_TZ` | server's | Your time zone, so the model knows what day it is |
| `DESKGEIST_APP_HOST` | `127.0.0.1` | Where to look for apps of the same family |
| `DESKGEIST_APP_URLS` | | Apps that live somewhere else: `name=url,name=url` |
| `DESKGEIST_APPROVAL_MINUTES` | `30` | How long a question waits for your OK |
| `DESKGEIST_TRASH_DAYS` | `30` | How long deleted chats are kept |
| `DESKGEIST_VRAM_MB` | | GPU memory, when `nvidia-smi` can't be used |

For live GPU numbers with the NVIDIA container toolkit, add `COMPOSE_FILE=docker-compose.yml:docker-compose.gpu.yml`.

## How it works

```
 browser ─┐                        ┌─ Ollama (127.0.0.1:11434) ── your GPU
 Mac app ─┼── Deskgeist :8920 ─────┼─ your apps (MCP, with their keys)
 phone   ─┘   FastAPI + SQLite     └─ cloud models, only if you add a key
 scripts ───  /v1 and /mcp
```

1. You send a message. The server picks the settings (chat, then model, then your defaults), makes room in the context window and streams the answer from Ollama.
2. If the model calls a tool, the server checks its policy, asks you if needed, calls the app and gives the result back to the model.
3. Your devices only watch. Each one can join or leave at any moment and gets the whole answer.

## Security

- Deskgeist speaks plain HTTP. Keep it on Tailscale, WireGuard or another private network, and firewall port 8920 from the internet.
- One account. Passwords are hashed with scrypt; sessions and API keys are stored as SHA-256 hashes.
- The keys of your connectors and cloud providers are encrypted in the database. The key for that is in the same volume, so protect your backups.
- With local models, your chats stay on your server. What leaves it: searches on Hugging Face, model downloads, messages to cloud models you added, and whatever the apps you connect do themselves.
- Models can be fooled by text they read. Leave tools that send, delete or publish on Ask.

## Limits

- Small local models make mistakes, also with tools. Read the approval card before you allow something.
- Connectors must speak MCP over HTTP. Programs that only speak MCP over standard input need a bridge.
- Ollama is the only local engine. Other servers such as LM Studio, llama.cpp or vLLM can be added as an OpenAI-compatible address, without loading and unloading.

## Roadmap

- Hand a task over to Claude Code, Codex or Gemini running in a terminal on your machine.

## Development

```sh
python3 -m venv .venv && .venv/bin/pip install -e ".[test]" && .venv/bin/python -m pytest -q
```

The web app is plain ES modules with no build step. The API is written down in [CONTRACT.md](CONTRACT.md).

```
deskgeist_server/   the server; web/ holds the web app and the landing page
server/             Dockerfile, Compose files, deploy script
macos/  android/    the apps
brand/              the icon and the script that draws every size of it
site/               the landing site
tests/              server tests
```

## License

[MIT](LICENSE). Uses [marked](https://github.com/markedjs/marked), [DOMPurify](https://github.com/cure53/DOMPurify), [Temml](https://temml.org), and the fonts Bricolage Grotesque, Geist and Geist Mono (OFL). Not affiliated with Ollama or any of the companies named here.
