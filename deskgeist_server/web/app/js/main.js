// Start, top bar, routes, the ⌘K palette.
import { get, live, whenSignedOut } from "./api.js";
import { ghost, setGhost } from "./ghost.js";
import { authPage } from "./pages/auth.js";
import { chatPage } from "./pages/chat.js";
import { connectorsPage } from "./pages/connectors.js";
import { modelsPage } from "./pages/models.js";
import { settingsPage, signOut } from "./pages/settings.js";
import { S, load, on, tint } from "./state.js";
import { $, MOD, bytes, closePopover, debounce, fill, h, icon, menu, native } from "./ui.js";

const app = $("#app");
let leave = null, page = null, bar = null;

const NAV = [["#/", "Chats", /^#\/(c\/.*)?$/], ["#/models", "Models", /^#\/models/], ["#/connectors", "Connectors", /^#\/connectors/]];
function topbar() {
  const nav = h("nav.sections", { "aria-label": "Sections" }, NAV.map(([href, label]) => h("a", { href }, label)));
  const mem = h("a.mem", { href: "#/models" }), off = h("span.offline", { hidden: true }, "Reconnecting…");
  const me = h("button.avatar", { type: "button", title: "Account", "aria-label": "Account", onclick: () => menu(me, [{ label: "Settings", icon: "sliders", fn: () => (location.hash = "#/settings") }, { label: "API keys", icon: "key", fn: () => (location.hash = "#/settings/keys") },
    { label: "Account", icon: "user", sub: S.me.email, fn: () => (location.hash = "#/settings/account") }, "-", { label: "Sign out", icon: "out", fn: () => signOut() }]) }, (S.me.name || S.me.email).slice(0, 1).toUpperCase());
  const el = h("header.top", h("a.brand", { href: "#/", "aria-label": "Deskgeist" }, h("img", { src: "icon.svg", alt: "", width: 26, height: 26 }), h("span", "Deskgeist")), nav, h("span.grow"), off, mem,
    h("button.jumpto", { type: "button", title: "Jump to anything", onclick: palette }, icon("search", 15), h("kbd", MOD + "K")), me);
  const g = ghost({ state: "asleep", size: 22 });
  const draw = () => {
    const m = S.models.find((x) => x.loaded && !x.caps.includes("embedding"));
    setGhost(g, !S.engine.ok ? "error" : m ? "awake" : "asleep", m ? m.tint : tint(S.defaultModel));
    fill(mem, g, h("span.mname", !S.engine.ok ? "Engine is off" : m ? m.name : "asleep"), S.gpu ? h("span.vram", { title: `GPU memory: ${bytes(S.gpu.used)} of ${bytes(S.gpu.total)}` }, h("i", { style: { width: S.gpu.used / S.gpu.total * 100 + "%" } })) : null);
    native({ type: "model", name: m?.name || null, engine: S.engine.ok });
  };
  on("models gpu", draw); draw();
  on("online", () => { off.hidden = S.online; });
  el.mark = () => [...nav.children].forEach((a, i) => NAV[i][2].test(location.hash || "#/") ? a.setAttribute("aria-current", "page") : a.removeAttribute("aria-current"));
  return el;
}

function route() {
  closePopover();
  const [, name = "", id, sub] = (location.hash || "#/").split("/");
  if (name === "c" && page?.dataset.chat === id) return;
  leave?.(); leave = null;
  page = h("main.page");
  const quick = name === "quick";
  document.body.classList.toggle("is-quick", quick);
  fill(app, quick ? null : bar, page);
  bar.mark();
  document.body.classList.remove("drawer");
  leave = name === "models" ? modelsPage(page) : name === "connectors" ? connectorsPage(page, { id }) : name === "settings" ? settingsPage(page, { tab: id || "chats", sub })
    : quick ? chatPage(page, { id, quick: true }) : chatPage(page, { id: name === "c" ? id : null });
  title();
}

const title = () => {
  const n = S.chats.filter((c) => c.state === "approval").length;
  document.title = (n ? `(${n}) ` : "") + "Deskgeist";
  native({ type: "waiting", count: n });
};
// tell the Mac app when an answer is ready or a question waits while you're elsewhere
const states = new Map();
on("chats", () => {
  for (const c of S.chats) {
    const was = states.get(c.id);
    if (was !== undefined && was !== c.state && (document.hidden || !document.hasFocus() || !location.hash.endsWith("/" + c.id))) {
      if (c.state === "approval") native({ type: "notify", kind: "ask", title: c.title, body: "Needs your OK to go on", hash: `#/c/${c.id}` });
      else if (!c.state && was) native({ type: "notify", kind: "done", title: c.title, body: c.snippet || "The answer is ready", hash: `#/c/${c.id}` });
    }
    states.set(c.id, c.state);
  }
  title();
});

// ---------------------------------------------------------------- ⌘K
function palette() {
  if ($(".palette")) return;
  const q = h("input", { type: "text", placeholder: "Find a chat, or jump somewhere", "aria-label": "Find", autocomplete: "off", spellcheck: "false" }), list = h("div.hits", { role: "listbox" });
  let items = [], at = 0, found = [];
  const close = () => { box.remove(); document.removeEventListener("keydown", key, true); };
  const go = (hash) => () => { close(); if (location.hash === hash || (hash === "#/" && !location.hash)) route(); else location.hash = hash; };
  const fixed = [["New chat", "plus", "#/"], ["Models", "chip", "#/models"], ["Connectors", "plug", "#/connectors"], ["Settings for every chat", "sliders", "#/settings"], ["API keys", "key", "#/settings/keys"], ["Account", "user", "#/settings/account"]];
  const draw = () => {
    const s = q.value.trim().toLowerCase();
    const chats = s ? found : S.chats.slice(0, 6);
    items = [...fixed.filter(([l]) => !s || l.toLowerCase().includes(s)).map(([l, i, g]) => ({ l, i, fn: go(g) })), ...S.connectors.filter((c) => s && c.name.toLowerCase().includes(s)).map((c) => ({ l: c.name, i: "plug", fn: go(`#/connectors/${c.id}`) })),
      ...chats.map((c) => ({ l: c.title, sub: c.snippet, i: "list", fn: go(`#/c/${c.id}`) }))];
    if (s && chats.length) items = [...items.filter((x) => x.i !== "list"), ...items.filter((x) => x.i === "list")];
    at = Math.min(at, Math.max(0, items.length - 1));
    fill(list, items.map((x, i) => h("button", { type: "button", role: "option", "aria-selected": String(i === at), onclick: x.fn, onmousemove: () => { if (at !== i) { at = i; mark(); } } }, icon(x.i, 15), h("span.grow", x.l, x.sub ? h("small", x.sub) : null))), items.length ? null : h("p.mut.pad", "Nothing found."));
  };
  const mark = () => [...list.children].forEach((c, i) => { c.setAttribute?.("aria-selected", String(i === at)); if (i === at) c.scrollIntoView?.({ block: "nearest" }); });
  const search = debounce(async () => { const s = q.value.trim(); if (s) { try { found = (await get(`/chats?limit=12&q=${encodeURIComponent(s)}`)).chats; } catch { found = []; } } draw(); }, 120);
  q.addEventListener("input", () => { at = 0; draw(); search(); });
  const key = (e) => {
    if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); close(); }
    else if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); at = (at + (e.key === "ArrowDown" ? 1 : -1) + items.length) % Math.max(1, items.length); mark(); }
    else if (e.key === "Enter") { e.preventDefault(); items[at]?.fn(); }
  };
  const box = h("div.scrim.palette", { onmousedown: (e) => { if (e.target === box) close(); } }, h("div.dialog", { role: "dialog", "aria-label": "Jump to" }, h("div.pq", icon("search"), q), list));
  document.body.append(box);
  document.addEventListener("keydown", key, true);
  draw(); q.focus();
}
document.addEventListener("keydown", (e) => {
  if (!S.me || !(e.metaKey || e.ctrlKey) || e.altKey) return;
  if (e.key === "k") { e.preventDefault(); palette(); }
  if (e.key === "j" || (e.shiftKey && e.key.toLowerCase() === "o")) { e.preventDefault(); if (/^#?\/?$/.test(location.hash)) page.onNewChat?.(); else location.hash = "#/"; }
});
document.addEventListener("click", (e) => { if (document.body.classList.contains("drawer") && (e.target.closest(".crow,.new") || !e.target.closest(".side,.burger"))) document.body.classList.remove("drawer"); });

// ---------------------------------------------------------------- inside the Mac app: the top bar moves the window, Esc puts the quick panel away
if (document.documentElement.classList.contains("in-mac-app")) {
  const onBar = (e) => e.button === 0 && e.target.closest(".top, .quick .chead") && !e.target.closest("a, button, input");
  document.addEventListener("mousedown", (e) => { if (onBar(e) && e.detail === 1) native({ type: "drag" }); });
  document.addEventListener("dblclick", (e) => { if (onBar(e)) native({ type: "zoom" }); });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !e.defaultPrevented && document.body.classList.contains("is-quick") && !$(".pop, .scrim")) native({ type: "close" }); });
}

// ---------------------------------------------------------------- start
async function start() {
  try { S.me = (await get("/auth/me")).user; }
  catch (e) {
    if (e.status === 401) return signIn();
    fill(app, h("div.auth", ghost({ state: "error", size: 80 }), h("p", e.message), h("button.btn", { onclick: start }, "Try again")));
    return;
  }
  await load.all();
  for (const c of S.chats) states.set(c.id, c.state);
  bar = topbar();
  live.start();
  addEventListener("hashchange", route);
  route();
  native({ type: "ready" });
}
function signIn() {
  live.stop(); S.me = null; leave?.(); leave = null;
  removeEventListener("hashchange", route);
  const p = h("main.page");
  fill(app, p);
  authPage(p, start);
}
whenSignedOut(() => { if (S.me) signIn(); });
window.deskgeist = { go: (hash) => { if (location.hash === hash) route(); else location.hash = hash; }, palette };
start();
