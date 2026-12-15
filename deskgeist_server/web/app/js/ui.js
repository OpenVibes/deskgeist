// Small DOM kit: h() builder, icons, toasts, dialogs, menus, formatting.

export function h(tag, attrs, ...kids) {
  const [head, ...cls] = tag.split(".");
  const [name, id] = head.split("#");
  const el = document.createElement(name || "div");
  if (id) el.id = id;
  if (cls.length) el.className = cls.join(" ");
  if (attrs && (typeof attrs !== "object" || attrs instanceof Node || Array.isArray(attrs))) { kids.unshift(attrs); attrs = null; }
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k.startsWith("on")) el.addEventListener(k.slice(2).toLowerCase(), v);
    else if (k === "class") el.className += (el.className ? " " : "") + v;
    else if (k === "style" && typeof v === "object") for (const [p, x] of Object.entries(v)) p.startsWith("--") ? el.style.setProperty(p, x) : (el.style[p] = x);
    else if (k === "html") el.innerHTML = v;
    else if (k in el && typeof v !== "string") el[k] = v;
    else el.setAttribute(k, v === true ? "" : v);
  }
  add(el, kids);
  return el;
}
export function add(el, ...kids) {
  for (const k of kids.flat(3)) if (k !== null && k !== undefined && k !== false) el.append(k instanceof Node ? k : document.createTextNode(String(k)));
  return el;
}
export const fill = (el, ...kids) => { el.textContent = ""; return add(el, ...kids); };
export const $ = (s, root = document) => root.querySelector(s);
export const $$ = (s, root = document) => [...root.querySelectorAll(s)];

// ---- icons (stroke, 24 grid)
const P = {
  plus: '<path d="M12 5v14M5 12h14"/>',
  x: '<path d="M6 6l12 12M18 6L6 18"/>',
  send: '<path d="M12 19V6M6 11.5L12 5.5l6 6"/>',
  stop: '<rect x="7" y="7" width="10" height="10" rx="1.5" fill="currentColor" stroke="none"/>',
  clip: '<path d="M20 11.5l-8.2 8.1a5 5 0 0 1-7.1-7.1l8.6-8.5a3.4 3.4 0 0 1 4.8 4.8L9.6 17.2a1.7 1.7 0 0 1-2.4-2.4l7.6-7.5"/>',
  plug: '<path d="M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4"/>',
  bulb: '<path d="M9 18h6M10 21h4M8.5 14.5a6 6 0 1 1 7 0c-.6.5-.9 1.1-.9 1.8V18H9.4v-1.7c0-.7-.3-1.3-.9-1.8z"/>',
  sliders: '<path d="M4 7h9M17 7h3M4 17h3M11 17h9"/><circle cx="15" cy="7" r="2"/><circle cx="9" cy="17" r="2"/>',
  search: '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4-4"/>',
  copy: '<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  redo: '<path d="M20 12a8 8 0 1 1-2.3-5.7M20 4v4h-4"/>',
  edit: '<path d="M4 20h4L19 9l-4-4L4 16zM14 6l4 4"/>',
  left: '<path d="M14.5 6l-6 6 6 6"/>',
  right: '<path d="M9.5 6l6 6-6 6"/>',
  down: '<path d="M6 9.5l6 6 6-6"/>',
  bottom: '<path d="M12 5v14M6 13l6 6 6-6"/>',
  more: '<circle cx="5" cy="12" r="1.4" fill="currentColor"/><circle cx="12" cy="12" r="1.4" fill="currentColor"/><circle cx="19" cy="12" r="1.4" fill="currentColor"/>',
  pin: '<path d="M9 4h6l-1 6 3.5 3.5h-11L10 10zM12 13.5V20"/>',
  trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/>',
  download: '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
  cloud: '<path d="M7 18a5 5 0 1 1 1-9.9A6 6 0 0 1 19.5 10 4 4 0 0 1 18 18z"/>',
  chip: '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
  eye: '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="2.8"/>',
  tool: '<path d="M14.7 6.3a4 4 0 0 0-5.4 5L3.9 16.7a2.4 2.4 0 0 0 3.4 3.4l5.4-5.4a4 4 0 0 0 5-5.4l-2.6 2.6-2.6-.7-.7-2.6z" transform="translate(1.5 -1)"/>',
  key: '<circle cx="8" cy="15" r="4"/><path d="M11 12l9-9M17 6l3 3"/>',
  user: '<circle cx="12" cy="8" r="4"/><path d="M4.5 20a7.5 7.5 0 0 1 15 0"/>',
  out: '<path d="M14 4h5v16h-5M4 12h11M11 8l4 4-4 4"/>',
  list: '<path d="M4 6h16M4 12h16M4 18h10"/>',
  file: '<path d="M6 3h8l4 4v14H6zM14 3v4h4"/>',
  undo: '<path d="M9 14L4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3"/>',
  star: '<path d="M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8L3.5 9.7l5.9-.9z"/>',
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  ext: '<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>',
  power: '<path d="M12 3v8M7 6.5a7.5 7.5 0 1 0 10 0"/>',
  warn: '<path d="M12 4l9 16H3zM12 10v4M12 17h.01"/>',
  brain: '<path d="M8.5 18h7M12 3a7 7 0 0 0-4 12.7V18M12 3a7 7 0 0 1 4 12.7V18M10 21h4"/>',
};
export function icon(name, size = 16) {
  const s = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  for (const [k, v] of Object.entries({ viewBox: "0 0 24 24", width: size, height: size, fill: "none", stroke: "currentColor", "stroke-width": 1.8,
    "stroke-linecap": "round", "stroke-linejoin": "round", "aria-hidden": "true", class: "ic" })) s.setAttribute(k, v);
  s.innerHTML = P[name] || "";
  return s;
}
export const btn = (label, onclick, cls = "", ic) => h("button.btn", { class: cls, onclick, type: "button" }, ic ? icon(ic) : null, label);
export const ibtn = (ic, title, onclick, cls = "") => h("button.ibtn", { class: cls, title, "aria-label": title, onclick, type: "button" }, icon(ic));
export const input = (attrs = {}) => h("input.in", { type: "text", autocomplete: "off", spellcheck: "false", ...attrs });
export const field = (label, control, help) => h("label.field", h("span.lbl", label), control, help ? h("span.help", help) : null);
export function toggle(on, onchange, label = "") {
  const b = h("button.switch", { type: "button", role: "switch", "aria-checked": String(!!on), "aria-label": label, onclick: async () => {
    const next = b.getAttribute("aria-checked") !== "true";
    b.setAttribute("aria-checked", String(next));
    try { await onchange(next); } catch (e) { b.setAttribute("aria-checked", String(!next)); fail(e); }
  } }, h("i"));
  return b;
}
export function segmented(options, value, onchange, label = "") {
  const el = h("div.seg", { role: "radiogroup", "aria-label": label });
  const draw = (v) => fill(el, options.map((o) => h("button", { type: "button", role: "radio", "aria-checked": String(o.value === v),
    class: o.cls || "", onclick: async () => { if (o.value === v) return; const was = v; v = o.value; draw(v); try { await onchange(v); } catch (e) { v = was; draw(v); fail(e); } } }, o.label)));
  draw(value);
  return el;
}

// ---- toasts
export function toast(msg, { bad = false, action, ms = 4500 } = {}) {
  const t = h("div.toast", { class: bad ? "bad" : "" }, h("span", msg), action ? h("button.btn.sm", { onclick: () => { action.fn(); t.remove(); } }, action.label) : null);
  document.getElementById("toasts").append(t);
  setTimeout(() => { t.classList.add("bye"); setTimeout(() => t.remove(), 200); }, ms);
}
export const fail = (e) => { if (e?.status !== 401) toast(e?.message || String(e), { bad: true, ms: 7000 }); };

// ---- dialogs
export function dialog({ title, body, actions = [], cls = "", onclose }) {
  const before = document.activeElement;
  const close = () => { scrim.remove(); document.removeEventListener("keydown", key, true); onclose?.(); before?.focus?.({ preventScroll: true }); };
  const key = (e) => {
    if (e.key === "Escape") { e.stopPropagation(); close(); }
    if (e.key === "Tab") {                                     // keep the focus inside
      const f = $$("button,input,textarea,select,a[href]", box).filter((x) => !x.disabled && x.offsetParent);
      const i = f.indexOf(document.activeElement);
      if (f.length && (e.shiftKey ? i <= 0 : i === f.length - 1)) { e.preventDefault(); f[e.shiftKey ? f.length - 1 : 0].focus(); }
    }
  };
  const run = async (a, b) => {
    if (!a.fn) return close();
    b.disabled = true; b.classList.add("busy");
    try { if ((await a.fn(close)) !== false) close(); } catch (e) { fail(e); } finally { b.disabled = false; b.classList.remove("busy"); }
  };
  const buttons = actions.map((a) => { const b = btn(a.label, () => run(a, b), a.cls || ""); return b; });
  const box = h("form.dialog", { class: cls, role: "dialog", "aria-modal": "true", "aria-label": title,
    onsubmit: (e) => { e.preventDefault(); const i = actions.findIndex((a) => a.main); if (i >= 0 && !buttons[i].disabled) run(actions[i], buttons[i]); } },
    h("header", h("h2", title), ibtn("x", "Close", close)), h("div.content", body), actions.length ? h("footer", buttons) : null,
    h("input", { type: "submit", hidden: true }));
  const scrim = h("div.scrim", { onmousedown: (e) => { if (e.target === scrim) close(); } }, box);
  document.body.append(scrim);
  document.addEventListener("keydown", key, true);
  setTimeout(() => ($("[autofocus]", box) || $("input.in,textarea,select", box) || buttons.at(-1))?.focus(), 20);
  return { close, box };
}
export const ask = (title, text, ok = "Delete", cls = "danger") => new Promise((res) => {
  let yes = false;
  dialog({ title, body: h("p.mut", text), onclose: () => res(yes), actions: [{ label: "Cancel" }, { label: ok, cls, main: true, fn: () => { yes = true; } }] });
});

// ---- popover and menu, anchored to an element
export function popover(anchor, content, { cls = "", up = false, onclose } = {}) {
  closePopover();
  const m = h("div.pop", { class: cls }, content);
  document.body.append(m);
  const place = () => {
    const r = anchor.getBoundingClientRect(), w = m.offsetWidth, t = m.offsetHeight;
    const above = up ? r.top - t - 6 > 8 : r.bottom + t + 10 > innerHeight && r.top - t - 6 > 8;
    m.style.left = Math.max(8, Math.min(r.left, innerWidth - w - 8)) + "px";
    m.style.top = Math.max(8, above ? r.top - t - 6 : Math.min(r.bottom + 6, innerHeight - t - 8)) + "px";
  };
  place();
  const close = () => { if (!m.isConnected) return; m.remove(); document.removeEventListener("pointerdown", off, true); document.removeEventListener("keydown", key, true);
    anchor.removeAttribute("aria-expanded"); current = null; onclose?.(); };
  const off = (e) => { if (!m.contains(e.target) && !anchor.contains(e.target)) close(); };
  const key = (e) => {
    if (e.key === "Escape") { e.stopPropagation(); close(); anchor.focus(); }
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      const f = $$("button:not(:disabled)", m); if (!f.length) return;
      e.preventDefault(); f[(f.indexOf(document.activeElement) + (e.key === "ArrowDown" ? 1 : -1) + f.length) % f.length].focus();
    }
  };
  anchor.setAttribute("aria-expanded", "true");
  document.addEventListener("pointerdown", off, true);
  document.addEventListener("keydown", key, true);
  return (current = { el: m, close, place, anchor });
}
let current = null;
export function closePopover() { current?.close(); }
export function toggled(anchor) { if (current?.anchor === anchor) { current.close(); return true; } return false; }
export function menu(anchor, items, opts) {
  if (toggled(anchor)) return null;
  const p = popover(anchor, h("div.menu", { role: "menu" }, items.filter(Boolean).map((it) => it === "-" ? h("hr") :
    h("button", { role: "menuitem", class: it.cls || "", disabled: it.disabled, onclick: () => { p.close(); it.fn(); } }, it.icon ? icon(it.icon) : null,
      h("span.grow", it.label, it.sub ? h("small", it.sub) : null), it.hint ? h("kbd", it.hint) : null))), opts);
  return p;
}

// ---- formatting
export function ago(iso) {
  if (!iso) return "never";
  const s = (Date.now() - Date.parse(iso)) / 1000;
  if (s < 45) return "just now";
  if (s < 3600) return Math.round(s / 60) + " min ago";
  if (s < 86400) return Math.round(s / 3600) + " h ago";
  if (s < 86400 * 7) return Math.round(s / 86400) + " d ago";
  return new Date(iso).toLocaleDateString(undefined, { day: "numeric", month: "short" });
}
export const secs = (ms) => ms < 950 ? Math.max(1, Math.round(ms / 100)) / 10 + " s" : ms < 60000 ? (ms / 1000).toFixed(ms < 9950 ? 1 : 0).replace(".0", "") + " s"
  : Math.floor(ms / 60000) + " min " + Math.round(ms % 60000 / 1000) + " s";
export function bytes(n) {
  if (n === null || n === undefined) return "";
  const u = ["B", "KB", "MB", "GB", "TB"];
  let i = 0;
  while (n >= 1000 && i < 4) { n /= 1000; i++; }
  return (i > 1 ? n.toFixed(n < 10 ? 1 : 0) : Math.round(n)) + " " + u[i];
}
export const tokens = (n) => n === null || n === undefined ? "" : n >= 1024 * 1000 ? (n / 1048576).toFixed(n % 1048576 ? 1 : 0) + "M" : n >= 1024 ? (n % 1024 ? (n / 1024).toFixed(1).replace(".0", "") : n / 1024) + "k" : String(n);
export const plural = (n, one, many = one + "s") => `${n.toLocaleString()} ${n === 1 ? one : many}`;
export const debounce = (fn, ms) => { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };

/** navigator.clipboard only exists on https and localhost; a server on your own network is plain http. */
export async function copy(text, said = "Copied") {
  try {
    if (navigator.clipboard && isSecureContext) await navigator.clipboard.writeText(text);
    else {
      const t = h("textarea", { style: { position: "fixed", opacity: "0" } });
      t.value = text;
      ($(".scrim") || document.body).append(t);
      t.select();
      const ok = document.execCommand("copy");
      t.remove();
      if (!ok) throw new Error();
    }
    if (said) toast(said, { ms: 1600 });
    return true;
  } catch { toast("Couldn't copy", { bad: true }); return false; }
}
export const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
export const MAC = /Mac|iPhone|iPad/.test(navigator.platform || navigator.userAgent);
export const MOD = MAC ? "⌘" : "Ctrl ";
/** The Mac app listens here; in a browser this does nothing. */
export const native = (m) => window.webkit?.messageHandlers?.deskgeist?.postMessage(m);
