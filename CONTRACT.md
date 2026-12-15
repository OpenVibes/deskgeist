# Deskgeist contract, v1 (frozen: only add optional fields)

One owner, one machine. REST under `/api/v1`, OpenAI-compatible API under `/v1`, MCP at `/mcp`, web app at `/app/`.

- **Auth:** `Authorization: Bearer dgs_…` (session, 30 days, sliding) or `dgk_…` (API key). Browsers use the cookie
  `dgs`; cookie writes must send `X-Deskgeist: 1`. Key scopes: `full` (everything) or `models` (only `/v1/*`).
- **Errors:** `{"detail": "A sentence for the user."}` with a 4xx/5xx status.
- **Times:** ISO 8601 UTC. **Sizes:** bytes. Unknown values are `null`.

## Accounts

| | |
|---|---|
| `GET /health` | `{app:"deskgeist", version, ok}` (open) |
| `GET /auth/state` | `{has_owner}` (open). No owner yet → show "create your account" |
| `POST /auth/register` | `{email, password, name?, device?}` → `{token, user}`; only while there is no owner |
| `POST /auth/login` | `{email, password, device?}` → `{token, user}` |
| `POST /auth/logout`, `POST /auth/signout-all` | `{ok}` |
| `GET /auth/me`, `PATCH /auth/me {name}` | `{user:{id,email,name,created_at}}` |
| `POST /auth/password` | `{current, new}` |
| `GET /keys`, `POST /keys {name, scope}`, `DELETE /keys/{id}` | list `{keys:[{id,name,scope,prefix,created_at,last_used_at}]}`; create → `{key, token}` (token shown once) |

## Models

**Model** `{id, provider, provider_name, name, family, params, quant, size, max_ctx, caps[], loaded, fit, cloud, settings{}, hidden, tint}`
- `id`: an engine name (`qwen3.5:9b`) or `@<provider id>/<model>` for a cloud model. `provider`: `"local"` or the provider id.
- `caps`: any of `tools`, `vision`, `thinking`, `embedding`. Embedding-only models are not for chatting.
- `loaded`: `null` or `{ctx, size, vram, expires_at}`. `fit`: `gpu` | `split` | `cpu` | `null`.
- `cloud: true` means the conversation leaves the machine. `tint`: `#RRGGBB`, the colour of this model's ghost.
- `settings`: this model's own overrides (see Settings).

| | |
|---|---|
| `GET /models` | `{models[], default_model, engine:{ok, version, error}, gpu}` |
| `GET /models/detail?id=` | `{model, defaults{}, license, about}`: `defaults` are the model's built-in values |
| `POST /models/load {id}`, `POST /models/unload {id}` | `{model}` (load answers when it is in memory) |
| `PUT /models/settings {id, settings}` | `{model}`; replaces the overrides |
| `POST /models/default {id}` | `{default_model}` |
| `DELETE /models?id=` | `{ok}`; local only |
| `GET /models/catalog` | `{items:[{name, title, blurb, family, params, size, caps[], installed, fit, tint}]}` |
| `GET /models/search?q=` | Hugging Face GGUF repos `{items:[{repo, downloads, likes, updated_at}]}` |
| `GET /models/search/files?repo=` | `{items:[{quant, size, fit, pull}]}`; give `pull` to the next call |
| `POST /models/pull {name}` | `{pull}` |
| `GET /pulls`, `POST /pulls/{id}/cancel`, `DELETE /pulls/{id}` | **Pull** `{id, name, status, done, total, speed, error, started_at}`, status `queued|pulling|done|error|cancelled` |

**GPU** `{name, total, used, util, temp}` or `null`.

## Settings

`GET /settings` → `{settings{}, spec[], presets[], default_model}`; `PUT /settings {settings}` sets the defaults for every chat.
- **Spec item** `{key, label, group, type, min?, max?, step?, options?, unit?, default, help, local_only?}`; `type` is
  `int|float|bool|enum|text|list`; `group` is `load|sampling|behaviour`. Build the settings screens from it.
- A missing or `null` value means "use the level below". Order: chat → model → your defaults → model's own → spec default.
- **Preset** `{id, name, settings{}, builtin}`: `POST /presets {name, settings}`, `PATCH /presets/{id}`, `DELETE /presets/{id}`. Applying one copies its settings into the chat.

## Chats

**ChatRow** `{id, title, model, pinned, created_at, updated_at, snippet, state}`; `state`: `null`, `running` or `approval` (needs the user).

**Chat** = ChatRow + `{settings{}, connectors, messages[], run, context}`
- `connectors`: list of connector ids this chat may use, or `null` for "the ones that are on by default".
- `messages`: the visible branch, oldest first. `run`: `null` or `{id, message_id, state}`.
- `context`: `{used, limit, dropped}` tokens after the last answer; `dropped` = messages that no longer fit.

**Message** `{id, chat_id, parent_id, role, model, parts[], files[], status, error, stats, created_at, siblings[]}`
- `role`: `user|assistant`. `status`: `done|running|stopped|error`. `siblings`: ids of all versions of this message, itself included, in order.
- `stats`: `{prompt_tokens, tokens, tps, first_ms, total_ms, steps, ctx}`.

**Part**, in order:
- `{type:"text", text}` Markdown · `{type:"thinking", text, ms}` · `{type:"notice", text}` small grey line
- `{type:"tool", id, connector:{id,name,color}|null, name, title, args{}, status, result, ms, images[]}`; `status`:
  `approval|running|done|error|denied`. `images` are file urls.

| | |
|---|---|
| `GET /chats?q=&trash=&limit=&before=` | `{chats:[ChatRow], more}`; pinned first, then newest. `q` searches titles and messages |
| `POST /chats/send` | `{text, files?[ids], chat_id?, model?, settings?, connectors?, edit_of?}` → `{chat:ChatRow, run_id, user:Message, message:Message}`. No `chat_id` starts a chat. `edit_of`: id of a user message to send again with new text (a new branch) |
| `POST /chats/{id}/regenerate {message_id, model?}` | same answer, `user` is null |
| `POST /chats/{id}/branch {message_id}` | shows another sibling → `{chat:Chat}` |
| `GET /chats/{id}` | `{chat:Chat}` |
| `PATCH /chats/{id}` | `{title?, pinned?, model?, settings?, connectors?}` → `{chat:ChatRow}` |
| `DELETE /chats/{id}` (`?forever=1`), `POST /chats/{id}/restore` | trash, kept 30 days |
| `GET /chats/{id}/export` | Markdown text |
| `POST /files` (multipart `file`) | `{file:{id, name, mime, size, kind, url}}`, kind `image|text|pdf`; 20 MB |
| `GET /files/{id}` | the bytes (needs auth like everything else) |

### Runs

A run keeps going when the client leaves. `GET /runs/{id}/stream` (SSE, `data:` JSON lines):
1. `{type:"snapshot", message, state}`: everything so far, including any question waiting for the user. Draw it, then apply the
   events below. A snapshot can come again later (a failed step was taken back): redraw.
2. `{type:"state", state}`: `queued|loading|reading|thinking|writing|tool|approval`
3. `{type:"part", index, part}`: part `index` is new or replaced
4. `{type:"delta", index, text}`: append to that part's `text`
5. `{type:"done", message, context}`: final message (also after stop or error); the stream ends. The chat's title arrives a
   moment later as a `chat` event on the live stream.

`POST /runs/{id}/stop` · `POST /runs/{id}/tool {call_id, decision}` with decision `once`, `chat` (this tool for the rest of the chat), `always`, `deny`.

## Connectors (MCP servers)

**Connector** `{id, name, url, color, enabled, default_on, auth, header_name, has_key, status, error, about, tools[], tokens, checked_at}`
- `auth`: `bearer|header|none`; keys are write-only. `status`: `ok|error|new`. `tokens`: what its tool list costs in context.
- **Tool** `{name, title, description, writes, policy}`; policy `allow|ask|off`. Reading tools start as `allow`, changing ones as `ask`.

| | |
|---|---|
| `GET /connectors` | `{connectors[], catalog:[{slug, name, about, color, url, found, connected, key_prefix, key_where}]}` |
| `POST /connectors {name, url, key?, auth?, header_name?, color?}` | `{connector}`; connects and reads the tools first |
| `PATCH /connectors/{id}` | `{name?, url?, key?, auth?, header_name?, color?, enabled?, default_on?}` |
| `PATCH /connectors/{id}/tools {policies:{tool: policy}}` · `POST /connectors/{id}/refresh` · `DELETE /connectors/{id}` | `{connector}` |

## Cloud providers (OpenAI-compatible APIs, your own keys)

**Provider** `{id, name, base_url, has_key, enabled, models:[{id, on}], error}`. `GET /providers` → `{providers[], templates:[{slug,name,base_url,key_where}]}`;
`POST /providers {name, base_url, key}`, `PATCH /providers/{id} {name?, base_url?, key?, enabled?, models?:[ids that are on]}`, `POST /providers/{id}/refresh`, `DELETE /providers/{id}`.

## Live stream

`GET /stream` (SSE): `{type:"chat", chat:ChatRow}`, `{type:"chat.deleted", id}`, `{type:"pull", pull}`, `{type:"models"}`, `{type:"gpu", gpu}`,
`{type:"connectors"}`, `{type:"providers"}`, `{type:"settings"}`. The last four mean "fetch again".

## For other programs

- `/v1/models`, `/v1/chat/completions` (streaming, tools, images), `/v1/embeddings`: the OpenAI wire format, any `dgk_` key. Model settings apply, so every program shares one loaded model.
- `/mcp`: `list_models`, `ask`, `list_chats`, `read_chat`, `search_chats` (needs a `full` key).
