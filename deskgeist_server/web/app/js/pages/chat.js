// Chats: the list on the left, the conversation, the composer (which is the desk the ghost lives under), and the chat's settings.
import { api, del, get, patch, post } from "../api.js";
import { Composer } from "../composer.js";
import { ghost, setGhost } from "../ghost.js";
import { settingsForm } from "../settings-form.js";
import { S, dropChat, load, model, on, putChat, tint, usable } from "../state.js";
import { Thread } from "../thread.js";
import { ask, btn, debounce, dialog, fail, fill, h, ibtn, icon, input, menu, native, popover, toast, toggled, tokens } from "../ui.js";

const day = (iso) => { const d = new Date(iso), n = new Date(); const a = new Date(n.getFullYear(), n.getMonth(), n.getDate()); return d >= a ? "Today" : d >= a - 864e5 ? "Yesterday" : d >= a - 6 * 864e5 ? "This week" : "Earlier"; };

// ---------------------------------------------------------------- the list
export function chatList(currentId) {
  const list = h("nav.chats", { "aria-label": "Chats" }), q = input({ placeholder: "Search chats", "aria-label": "Search chats", type: "search" });
  let found = null, trash = false;
  const row = (c) => {
    const dots = ibtn("more", "Chat menu", (e) => { e.preventDefault(); e.stopPropagation(); menu(dots, c.trashed_at ? [
      { label: "Put back", icon: "undo", fn: async () => { await post(`/chats/${c.id}/restore`).catch(fail); await load.chats(); search(); } },
      { label: "Delete for good", icon: "trash", cls: "danger", fn: async () => { if (await ask("Delete this chat for good?", `“${c.title}” can't be brought back.`)) { await del(`/chats/${c.id}?forever=1`).catch(fail); search(); } } }]
      : [{ label: c.pinned ? "Unpin" : "Pin", icon: "pin", fn: () => patch(`/chats/${c.id}`, { pinned: !c.pinned }).then((r) => putChat(r.chat)).catch(fail) },
        { label: "Rename", icon: "edit", fn: () => rename(c) },
        { label: "Save as Markdown", icon: "download", fn: () => exportChat(c) }, "-",
        { label: "Delete", icon: "trash", cls: "danger", fn: () => remove(c) }]); });
    return h("a.crow", { href: c.trashed_at ? null : `#/c/${c.id}`, "aria-current": c.id === currentId() ? "page" : null, "data-state": c.state || "" },
      h("span.t", c.title), c.state ? h("span.flag", c.state === "approval" ? "needs you" : "") : null, c.pinned ? icon("pin", 12) : null, dots);
  };
  const draw = () => {
    const rows = found || S.chats, groups = new Map();
    for (const c of rows) { const k = found ? (trash ? "In the trash for 30 days" : "Found") : c.pinned ? "Pinned" : day(c.updated_at); groups.has(k) ? groups.get(k).push(c) : groups.set(k, [c]); }
    fill(list, [...groups].map(([k, v]) => [h("h3", k), v.map(row)]), !rows.length ? h("p.mut.pad", trash ? "The trash is empty." : q.value ? "Nothing found." : "Your chats will be listed here.") : null,
      !found && S.more ? h("button.linkish", { onclick: async () => { const last = S.chats.filter((c) => !c.pinned).at(-1); const r = await get(`/chats?before=${encodeURIComponent(last.updated_at)}`); S.more = r.more; r.chats.forEach(putChat); } }, "Older chats") : null);
  };
  const search = async () => {
    const s = q.value.trim();
    if (!s && !trash) { found = null; return draw(); }
    try { found = (await get(`/chats?q=${encodeURIComponent(s)}${trash ? "&trash=1" : ""}`)).chats; draw(); } catch (e) { fail(e); }
  };
  q.addEventListener("input", debounce(search, 180));
  const bin = h("button.linkish", { type: "button", onclick: () => { trash = !trash; bin.textContent = trash ? "Back to your chats" : "Trash"; search(); } }, "Trash");
  const off = on("chats", () => { if (!found) draw(); });
  draw();
  const el = h("aside.side", h("div.sidetop", h("a.btn.pri.new", { href: "#/" }, icon("plus"), "New chat"), q), list, h("div.sidefoot", bin));
  el.draw = draw; el.destroy = off;
  return el;
}
async function rename(c) {
  const i = input({ value: c.title, autofocus: true });
  dialog({ title: "Rename chat", body: i, actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", main: true, fn: async () => putChat((await patch(`/chats/${c.id}`, { title: i.value.trim() })).chat) }] });
}
async function remove(c) {
  try {
    await del(`/chats/${c.id}`); dropChat(c.id);
    if (location.hash === `#/c/${c.id}`) location.hash = "#/";
    toast("Moved to the trash", { action: { label: "Undo", fn: () => post(`/chats/${c.id}/restore`).then(() => load.chats()).catch(fail) } });
  } catch (e) { fail(e); }
}
async function exportChat(c) {
  try {
    const text = await (await api(`/chats/${c.id}/export`, { raw: true })).text();
    const a = h("a", { href: URL.createObjectURL(new Blob([text], { type: "text/markdown" })), download: (c.title.replace(/[^\p{L}\p{N} ._-]+/gu, "").trim() || "chat") + ".md" });
    a.click();
  } catch (e) { fail(e); }
}

// ---------------------------------------------------------------- suggestions, from the apps that are connected
const IDEAS = [
  [/webyard/i, "Which of my apps are down?"], [/smart ?mail/i, "What needs a reply from me today?"], [/paperloft|notes/i, "What did I write in my notes this week?"],
  [/smartshop|shop/i, "What's the cheapest option on my shopping boards?"], [/smart ?lab/i, "How did my last runs go?"], [/printify/i, "What's waiting at the printer?"],
  [/reelwell/i, "Which films did I add last?"], [/idlebeat/i, "Which coding agents are waiting for me?"], [/tasteful/i, "Sum up my taste in web design."], [/appyard/i, "Which of my apps got a new version lately?"],
];
const PLAIN = ["Explain a context window like I'm ten", "Write a shell script that finds my biggest files", "Help me plan a quiet weekend"];
function ideas() {
  const mine = IDEAS.filter(([re]) => usable().some((c) => re.test(c.name))).map((x) => x[1]);
  return [...mine, ...PLAIN].slice(0, 4);
}

// ---------------------------------------------------------------- the page
export function chatPage(root, { id, quick = false }) {
  let chat = null, thread = null, gone = false, draft = {}, panel = null, state = null;
  const offs = [];
  const main = h("section.main"), head = h("header.chead"), scroller = h("div.scroll-y"), col = h("div.thread"), bottom = h("div.dock");
  const side = quick ? null : chatList(() => chat?.id);
  const cur = () => {
    const set = chat ? chat.settings : draft.settings || {}, m = (chat ? chat.model : draft.model) || S.defaultModel;
    return { model: m, settings: set, connectors: (chat ? chat.connectors : draft.connectors) ?? null, running: !!thread?.run,
      think: set.think ?? model(m)?.settings?.think ?? S.settings.think ?? false };
  };
  const composer = new Composer({
    send: async ({ text, files }) => {
      const row = (cid) => S.chats.find((x) => x.id === cid), before = row(chat?.id);
      const r = await post("/chats/send", chat ? { chat_id: chat.id, text, files } : { text, files, model: draft.model || null, settings: draft.settings || null, connectors: draft.connectors ?? null });
      if (gone) return;
      if (!chat) {
        chat = { ...r.chat, settings: draft.settings || {}, connectors: draft.connectors ?? null, messages: [], context: null };
        history.replaceState(null, "", quick ? `#/quick/${chat.id}` : `#/c/${chat.id}`);
        open();
      }
      if (row(r.chat.id) === before) putChat(r.chat);          // the live stream may already have something newer
      thread.append(r.user); thread.append(r.message);
      start(r);
    },
    stop: () => thread?.run && post(`/runs/${thread.run}/stop`).catch(fail),
    changed: async (c) => {
      const p = {};
      if ("model" in c) p.model = c.model;
      if ("connectors" in c) p.connectors = c.connectors;
      if ("think" in c) p.settings = { ...cur().settings, think: c.think };
      await change(p);
    },
    typing: (t) => desk && setGhost(desk.ghost, t ? "reading" : deskState()),
  }, cur);

  async function change(p) {
    if (chat) { const r = await patch(`/chats/${chat.id}`, p).catch((e) => { fail(e); throw e; }); Object.assign(chat, p); putChat(r.chat); }
    else Object.assign(draft, p);
    composer.buttons(); drawHead(); drawDesk();
    if (panel && "model" in p) settings(true);
  }
  function start(r) { thread.follow(r.run_id, r.message.id); composer.buttons(); thread.bottom(); }

  // ---- the empty state: the composer is a desk, and the ghost is under it
  let desk = null;
  const deskState = () => { const m = model(cur().model); return !m ? "asleep" : m.cloud || m.loaded ? "awake" : "asleep"; };
  function drawDesk() {
    if (!desk) return;
    const id = cur().model, m = model(id), st = deskState();
    setGhost(desk.ghost, st, tint(id));
    fill(desk.say, !S.engine.ok ? [h("b", "The engine isn't running."), " ", S.engine.error || ""] : !m ? [h("b", "No model yet."), " ", h("a", { href: "#/models" }, "Download one"), " to wake the ghost."]
      : m.cloud ? [h("b", m.name), ` runs at ${m.provider_name}. What you write leaves your machine.`]
        : m.loaded ? [h("b", m.name), " is awake, with room for ", tokens(m.loaded.ctx), " tokens."] : [h("b", m.name), " is asleep. Your first message wakes it."]);
    fill(desk.ideas, m ? ideas().map((t) => h("button", { type: "button", onclick: () => composer.set(t) }, t)) : null);
  }
  function empty() {
    if (quick) native({ type: "quick", chat: false });
    desk = { ghost: ghost({ state: "asleep", size: quick ? 64 : 116, cls: "big" }), say: h("p.say"), ideas: h("div.ideas") };
    main.classList.add("empty");
    fill(main, head, h("div.hero", h("h1", quick ? "Ask the ghost" : hello()), h("div.desk", composer.el, h("div.under", h("i.leg"), h("div.den", desk.ghost, h("div.nest", desk.say, desk.ideas)), h("i.leg")))));
    drawDesk(); drawHead(); composer.focus();
  }
  function open() {
    if (quick) native({ type: "quick", chat: true, hash: location.hash });
    desk = null;
    main.classList.remove("empty");
    fill(scroller, col);
    fill(bottom, composer.el);
    fill(main, head, h("div.stage", scroller), bottom);
    thread?.destroy();
    thread = new Thread(col, scroller, {
      branch: async (mid) => { if (thread.run) return fail(new Error("Wait for the answer, or stop it first.")); const r = await post(`/chats/${chat.id}/branch`, { message_id: mid }).catch(fail); if (r) { chat = r.chat; const y = scroller.scrollTop; thread.show(chat.messages); thread.stuck = false; scroller.scrollTop = y; } },
      regenerate: async (mid, m) => {
        if (thread.run) return fail(new Error("Wait for the answer, or stop it first."));
        const r = await post(`/chats/${chat.id}/regenerate`, { message_id: mid, model: m || null }).catch(fail);
        if (r) { thread.cutFrom(mid); thread.append(r.message); start(r); }
      },
      edit: async (msg, text) => {
        const r = await post("/chats/send", { chat_id: chat.id, text, files: msg.files.map((f) => f.id), edit_of: msg.id }).catch(fail);
        if (r) { thread.cutFrom(msg.id); thread.append(r.user); thread.append(r.message); start(r); }
      },
      state: (s) => { state = s; document.body.dataset.run = s; },
      done: (e) => { chat.context = e.context || chat.context; state = null; delete document.body.dataset.run; composer.buttons(); drawHead(); load.models().catch(() => {}); if (!quick) composer.focus(); },
    });
    drawHead();
  }

  function meter() {
    const c = chat?.context;
    if (!c?.limit) return null;
    const p = Math.min(1, c.used / c.limit);
    const b = h("button.meter", { type: "button", class: p > .85 ? "full" : "", title: "How full the context window is", onclick: () => { if (toggled(b)) return;
      popover(b, h("div.pad", h("b", `${c.used.toLocaleString()} of ${c.limit.toLocaleString()} tokens`), h("p.mut", c.dropped ? `The ${c.dropped} oldest messages no longer fit, so the model doesn't see them. They are still here for you.`
        : p > .85 ? "Almost full. Older messages will be left out next." : "The whole chat still fits."), btn("Change the window", () => settings(), "sm"))); } },
      h("i", { style: { width: p * 100 + "%" } }), h("span", `${tokens(c.used)} / ${tokens(c.limit)}`));
    return b;
  }
  function drawHead() {
    const c = chat && (S.chats.find((x) => x.id === chat.id) || chat);
    const dots = chat && !quick ? ibtn("more", "Chat menu", () => menu(dots, [{ label: "Rename", icon: "edit", fn: () => rename(c) }, { label: c.pinned ? "Unpin" : "Pin", icon: "pin", fn: () => patch(`/chats/${c.id}`, { pinned: !c.pinned }).then((r) => putChat(r.chat)).catch(fail) },
      { label: "Save as Markdown", icon: "download", fn: () => exportChat(c) }, "-", { label: "Delete", icon: "trash", cls: "danger", fn: () => remove(c) }])) : null;
    fill(head, quick ? null : ibtn("list", "Chats", () => document.body.classList.toggle("drawer"), "burger"), h("h2", c ? c.title : ""), h("span.grow"), meter(),
      quick ? (chat ? [ibtn("plus", "New chat", () => (location.hash = "#/quick")), ibtn("ext", "Open in the app", () => native({ type: "open", hash: `#/c/${chat.id}` }))] : null) : [ibtn("sliders", "Settings for this chat", () => settings(), panel ? "on" : ""), dots]);
  }

  // ---- settings panel
  async function settings(redraw = false) {
    if (panel && !redraw) { panel.remove(); panel = null; return drawHead(); }
    const m = model(cur().model);
    let own = {};
    if (m && !m.cloud) own = (await get(`/models/detail?id=${encodeURIComponent(m.id)}`).catch(() => ({ defaults: {} }))).defaults || {};
    if (gone) return;
    const spec = Object.fromEntries(S.spec.map((s) => [s.key, s]));
    const form = settingsForm({ values: cur().settings, maxCtx: m?.max_ctx, cloud: !!m?.cloud, reveal: ["load", "behaviour"],
      below: (k) => k in (m?.settings || {}) ? { value: m.settings[k], from: `from ${m.name}` } : k in S.settings ? { value: S.settings[k], from: "your default" } : own[k] !== undefined && own[k] !== null ? { value: own[k], from: "the model's own" } : { value: spec[k]?.default, from: spec[k]?.default === null ? "" : "standard" },
      save: (v) => change({ settings: v }) });
    const presets = h("div.presets", S.presets.map((p) => h("button.chipb", { type: "button", title: p.name, onclick: () => form.apply(p.settings).then(() => toast(`${p.name} is on for this chat`)).catch(() => {}) }, p.name)),
      ibtn("plus", "Save these settings as a preset", () => {
        const v = form.values(), i = input({ placeholder: "Name", autofocus: true });
        if (!Object.keys(v).length) return toast("Change something first, then save it as a preset.");
        dialog({ title: "Save as preset", body: i, actions: [{ label: "Cancel" }, { label: "Save", cls: "pri", main: true, fn: async () => { await post("/presets", { name: i.value.trim(), settings: v }); await load.settings(); settings(true); } }] });
      }));
    const el = h("aside.panel", h("header", h("h2", "This chat"), h("span.grow"), btn("Reset", () => form.reset().catch(() => {}), "sm"), ibtn("x", "Close", () => settings())), h("div.content", h("p.mut", "Only for this chat. Anything you leave alone follows the model and your defaults."), presets, form));
    if (panel) panel.replaceWith(el); else root.append(el);
    panel = el;
    drawHead();
  }

  offs.push(on("models settings", () => { drawDesk(); drawHead(); composer.buttons(); }), on("chats", () => drawHead()), on("connectors", drawDesk), on("back", () => id && show()));
  async function show() {
    try {
      const r = await get(`/chats/${chat?.id || id}`);
      if (gone) return;
      chat = r.chat;
      if (!thread) open();
      thread.show(chat.messages);
      if (chat.run) thread.follow(chat.run.id, chat.run.message_id);
      side?.draw(); composer.buttons(); drawHead(); composer.focus();
    } catch (e) { if (e.status === 404) { toast("That chat is gone."); location.hash = "#/"; } else fail(e); }
  }
  fill(root, side, main);
  root.className = "page chatpage" + (quick ? " quick" : "");
  if (id) { open(); show(); } else empty();
  root.onNewChat = () => composer.focus();
  return () => { gone = true; offs.forEach((f) => f()); thread?.destroy(); composer.destroy(); side?.destroy(); document.body.classList.remove("drawer"); delete document.body.dataset.run; };
}
function hello() { const t = new Date().getHours(); return t < 5 ? "Still up?" : t < 12 ? "Good morning." : t < 18 ? "Good afternoon." : "Good evening."; }
