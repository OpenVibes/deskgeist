// Connectors: your own apps (and any MCP server) the model may act in, and what each tool is allowed to do.
import { del, patch, post } from "../api.js";
import { S, connector, load, on } from "../state.js";
import { ago, ask, btn, dialog, fail, field, fill, h, ibtn, icon, input, segmented, toast, toggle } from "../ui.js";

const POLICY = [{ value: "allow", label: "Allow", cls: "p-allow" }, { value: "ask", label: "Ask", cls: "p-ask" }, { value: "off", label: "Off", cls: "p-off" }];

export function connectDialog(app) {
  const name = input({ value: app?.name || "" }), url = input({ value: app?.url || "", placeholder: "http://…/mcp", inputMode: "url" });
  const key = input({ type: "password", autocomplete: "off", placeholder: app?.key_prefix ? app.key_prefix + "…" : "" });
  const head = input({ value: "Authorization" }), auth = h("select.in", [["bearer", "Key (Authorization: Bearer)"], ["header", "Key in another header"], ["none", "No key"]].map(([v, l]) => h("option", { value: v }, l)));
  const headF = field("Header", head), keyF = field("Key", key, app?.key_where ? `Make one in ${app.name}: ${app.key_where}. It is stored encrypted on your server and never shown again.` : "Stored encrypted on your server and never shown again.");
  const sync = () => { headF.hidden = auth.value !== "header"; keyF.hidden = auth.value === "none"; };
  auth.addEventListener("change", sync); sync();
  dialog({ title: app ? `Connect ${app.name}` : "Connect another app", body: [h("p.mut", app ? app.about : "Any app with an MCP address works: on this machine, on your network, or on the web."),
    app ? null : field("Name", name), field("Address", url), app ? null : field("Sign in with", auth), headF, keyF],
    actions: [{ label: "Cancel" }, { label: "Connect", cls: "pri", main: true, fn: async () => {
      const r = await post("/connectors", { name: name.value.trim() || app?.name, url: url.value.trim(), key: key.value.trim() || null, auth: auth.value, header_name: auth.value === "header" ? head.value.trim() : null, color: app?.color });
      key.value = ""; await load.connectors(); toast(`${r.connector.name} is connected with ${r.connector.tools.length} tools`); location.hash = `#/connectors/${r.connector.id}`; } }] });
}

export function connectorsPage(root, { id }) {
  const offs = [];
  root.className = "page";
  const list = () => {
    const free = S.catalog.filter((c) => !c.connected);
    fill(root, h("div.doc", h("h1", "Connectors"), h("p.lead", "Let the ghost act in your apps. Looking things up is allowed from the start; anything that changes something asks you first."),
      S.connectors.length ? [h("h2", "Connected"), h("div.rows", S.connectors.map((c) => h("a.mitem", { href: `#/connectors/${c.id}`, class: c.enabled ? "" : "dim" }, h("span.mono-c", { style: { "--c": c.color } }, c.name.slice(0, 1)),
        h("div.grow", h("b", c.name), h("div.meta", c.status === "error" ? h("span.bad", c.error || "Not answering") : `${c.tools.filter((t) => t.policy !== "off").length} tools, ${c.tools.filter((t) => t.policy === "ask").length} ask first · ${c.tokens.toLocaleString()} tokens of context`)),
        h("span.tagl", { class: !c.enabled ? "" : c.default_on ? "good" : "" }, !c.enabled ? "switched off" : c.default_on ? "in every new chat" : "when you pick it"), icon("right", 16))))] : null,
      free.length ? [free.some((c) => c.found) ? h("h2", "Found on your server") : null, h("div.cards", free.filter((c) => c.found).map(card)), free.some((c) => !c.found) ? h("details.more-apps", h("summary", "Apps that aren't answering right now", icon("right", 14)), h("div.cards", free.filter((c) => !c.found).map(card))) : null] : null,
      h("h2", "Anything else"), h("p.mut", "Every app that speaks MCP, the same way Claude and other agents connect to it."), btn("Connect by address", () => connectDialog(), "", "plug")));
  };
  const card = (c) => h("div.mcard", h("div.line", h("span.mono-c", { style: { "--c": c.color } }, c.name.slice(0, 1)), h("b.grow", c.name)), h("p", c.about), h("div.line", h("span.grow"), btn("Connect", () => connectDialog(c), "sm", "plug")));

  const one = () => {
    const c = connector(Number(id)) || connector(id);
    if (!c) return list();
    const save = (p) => patch(`/connectors/${c.id}`, p).then(load.connectors);
    const set = (names, v) => patch(`/connectors/${c.id}/tools`, { policies: Object.fromEntries(names.map((n) => [n, v])) }).then(load.connectors);
    const group = (title, help, tools) => tools.length ? [h("div.line.gh", h("div.grow", h("h2", title), h("p.mut", help)), h("span.mut", "All:"), segmented(POLICY, new Set(tools.map((t) => t.policy)).size === 1 ? tools[0].policy : null, (v) => set(tools.map((t) => t.name), v), `All: ${title}`)),
      h("div.rows", tools.map((t) => h("div.mitem.toolrow", h("div.grow", h("b", t.title), h("p.meta", { title: t.description }, (t.description || "").split("\n")[0])), segmented(POLICY, t.policy, (v) => set([t.name], v), t.title))))] : null;
    fill(root, h("div.doc", h("a.back", { href: "#/connectors" }, icon("left", 14), "Connectors"),
      h("div.line.title", h("span.mono-c.big", { style: { "--c": c.color } }, c.name.slice(0, 1)), h("div.grow", h("h1", c.name), h("p.meta", c.url)),
        ibtn("redo", "Read its tools again", () => post(`/connectors/${c.id}/refresh`).then(load.connectors).then(() => toast("Up to date")).catch(fail)), ibtn("edit", "Edit", () => edit(c)),
        ibtn("trash", "Disconnect", async () => { if (await ask(`Disconnect ${c.name}?`, "Its key is deleted from this server. Chats keep what they already found.", "Disconnect")) del(`/connectors/${c.id}`).then(load.connectors).then(() => (location.hash = "#/connectors")).catch(fail); })),
      c.status === "error" ? h("p.err", icon("warn", 15), h("span", c.error || "It isn't answering.")) : h("p.mut", c.about.split("\n").slice(0, 2).join(" ").slice(0, 320)),
      h("div.rows", h("div.mitem", h("div.grow", h("b", "Switched on"), h("p.meta", "Off keeps the key and settings, but no chat can use it.")), toggle(c.enabled, (v) => save({ enabled: v }), "Switched on")),
        h("div.mitem", h("div.grow", h("b", "In every new chat"), h("p.meta", `Its tool list takes about ${c.tokens.toLocaleString()} tokens of context.`)), toggle(c.default_on, (v) => save({ default_on: v }), "In every new chat"))),
      group("Look things up", "These only read.", c.tools.filter((t) => !t.writes)), group("Change things", "Ask shows you exactly what it wants to do and waits.", c.tools.filter((t) => t.writes)), h("p.mut", `Last checked ${ago(c.checked_at)}.`)));
  };
  function edit(c) {
    const name = input({ value: c.name }), url = input({ value: c.url }), key = input({ type: "password", autocomplete: "off", placeholder: c.has_key ? "Leave empty to keep the current key" : "" });
    dialog({ title: `Edit ${c.name}`, body: [field("Name", name), field("Address", url), field("New key", key)], actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", main: true, fn: async () => { const p = { name: name.value.trim(), url: url.value.trim() }; if (key.value.trim()) p.key = key.value.trim(); await patch(`/connectors/${c.id}`, p); key.value = ""; await load.connectors(); } }] });
  }
  const draw = () => { const y = root.scrollTop; id ? one() : list(); root.scrollTop = y; };
  offs.push(on("connectors", draw));
  draw();
  load.connectors().catch(fail);
  return () => offs.forEach((f) => f());
}
