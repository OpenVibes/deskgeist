// Settings: defaults for every chat, presets, API keys for other programs, and the account.
import { del, get, patch, post, put } from "../api.js";
import { settingsForm } from "../settings-form.js";
import { S, load, on } from "../state.js";
import { ago, ask, btn, copy, dialog, fail, field, fill, h, ibtn, icon, input, toast } from "../ui.js";

const TABS = [["chats", "Every chat"], ["keys", "API keys"], ["account", "Account"]];

export function settingsPage(root, { tab = "chats" }) {
  let gone = false;
  const offs = [], body = h("div");
  root.className = "page";
  fill(root, h("div.doc", h("h1", "Settings"), h("nav.tabs", TABS.map(([k, l]) => h("a", { href: `#/settings/${k}`, "aria-current": k === tab ? "page" : null }, l))), body));

  if (tab === "chats") {
    const spec = Object.fromEntries(S.spec.map((s) => [s.key, s]));
    const presets = h("div.rows");
    const draw = () => fill(presets, S.presets.map((p) => h("div.mitem", h("div.grow", h("b", p.name), h("div.meta", Object.entries(p.settings).map(([k, v]) => `${spec[k]?.label || k}: ${typeof v === "string" ? "“" + v.slice(0, 40) + (v.length > 40 ? "…" : "") + "”" : v === true ? "on" : v === false ? "off" : v}`).join(" · "))),
      ibtn("trash", `Delete ${p.name}`, async () => { if (await ask(`Delete the preset ${p.name}?`, "Chats that used it keep their settings.")) del(`/presets/${p.id}`).then(load.settings).catch(fail); }))), S.presets.length ? null : h("p.mut", "No presets. Save one from a chat's settings."));
    fill(body, h("p.lead", "What every chat starts from. A model or a single chat can have its own."),
      settingsForm({ values: S.settings, below: (k) => ({ value: spec[k]?.default, from: spec[k]?.default === null ? "the model decides" : "standard" }), save: async (v) => { S.settings = (await put("/settings", { settings: v })).settings; } }), h("h2", "Presets"), presets);
    draw();
    offs.push(on("settings", draw));
  }

  if (tab === "keys") {
    const rows = h("div.rows"), base = location.origin;
    const draw = async () => {
      const { keys } = await get("/keys");
      if (gone) return;
      fill(rows, keys.map((k) => h("div.mitem", icon("key", 18), h("div.grow", h("b", k.name), h("div.meta", `${k.prefix}… · ${k.scope === "full" ? "everything" : "models only"} · ${k.last_used_at ? "used " + ago(k.last_used_at) : "never used"}`)),
        ibtn("trash", `Delete ${k.name}`, async () => { if (await ask(`Delete the key ${k.name}?`, "Programs that use it stop working at once.")) del(`/keys/${k.id}`).then(draw).catch(fail); }))), keys.length ? null : h("p.mut", "No keys yet."));
    };
    const snippet = (title, help, text) => h("div.snip", h("div.line", h("b.grow", title), btn("Copy", () => copy(text), "sm", "copy")), h("p.mut", help), h("pre", text));
    const create = () => {
      const name = input({ placeholder: "For example: VS Code", autofocus: true }), scope = h("select.in", h("option", { value: "models" }, "Models only: the OpenAI-style API"), h("option", { value: "full" }, "Everything: chats, connectors and MCP too"));
      dialog({ title: "New API key", body: [field("Name", name), field("It can use", scope)], actions: [{ label: "Cancel" }, { label: "Create", cls: "pri", main: true, fn: async (close) => {
        const r = await post("/keys", { name: name.value.trim(), scope: scope.value }); close(); draw().catch(fail);
        dialog({ title: "Copy your key now", body: [h("p.mut", "It is shown only this once."), h("pre.secret", r.token)], actions: [{ label: "Copy", cls: "pri", main: true, fn: async () => { await copy(r.token); return false; } }, { label: "Done" }] }); return false; } }] });
    };
    fill(body, h("p.lead", "Let editors, scripts and other agents use the models on this machine."), rows, h("div.line", btn("New key", create, "pri", "plus")), h("h2", "How to use one"),
      snippet("Any OpenAI-style program", "Set this as the base URL and the key as the API key. Every program shares the model that is already loaded.", `${base}/v1`),
      snippet("From a terminal", "The model name is optional; without it you get the one for new chats.", `curl ${base}/v1/chat/completions \\\n  -H "Authorization: Bearer $DESKGEIST_KEY" -H "Content-Type: application/json" \\\n  -d '{"model": "${S.defaultModel || "qwen3.5:9b"}", "messages": [{"role": "user", "content": "Hello"}]}'`),
      snippet("From another agent, over MCP", "Needs a key with access to everything. The agent can ask your models and read your chats.", `claude mcp add --transport http deskgeist ${base}/mcp --header "Authorization: Bearer $DESKGEIST_KEY"`));
    draw().catch(fail);
  }

  if (tab === "account") {
    const name = input({ value: S.me.name || "" }), old = input({ type: "password", autocomplete: "current-password" }), next = input({ type: "password", autocomplete: "new-password", minLength: 10 });
    fill(body, h("form.form", { onsubmit: async (e) => { e.preventDefault(); try { S.me = (await patch("/auth/me", { name: name.value.trim() })).user; toast("Saved"); } catch (x) { fail(x); } } }, field("Your name", name, S.me.email), h("div", h("button.btn", "Save"))),
      h("h2", "Password"), h("form.form", { onsubmit: async (e) => { e.preventDefault(); try { await post("/auth/password", { current: old.value, new: next.value }); old.value = next.value = ""; toast("Password changed. Other devices are signed out."); } catch (x) { fail(x); } } }, field("Current password", old), field("New password", next, "At least 10 characters."), h("div", h("button.btn", "Change password"))),
      h("h2", "Signed in"), h("div.line", btn("Sign out", () => signOut("/auth/logout"), "", "out"), btn("Sign out everywhere", async () => { if (await ask("Sign out everywhere?", "Every browser and app has to sign in again. API keys keep working.", "Sign out")) signOut("/auth/signout-all"); })));
  }
  return () => { gone = true; offs.forEach((f) => f()); };
}
export async function signOut(path = "/auth/logout") { try { await post(path); } catch (e) { return fail(e); } location.hash = "#/"; location.reload(); }
