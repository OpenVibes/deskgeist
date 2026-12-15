// The conversation: messages, their parts (text, thinking, tool calls, approvals) and the live stream of a run.
import { post } from "./api.js";
import { FACE, ghost, setGhost } from "./ghost.js";
import { paint } from "./md.js";
import { chatModels, nameOf, tint } from "./state.js";
import { MOD, add, btn, calm, copy, fail, fill, h, ibtn, icon, menu, secs, tokens } from "./ui.js";

const said = (m) => m.parts.filter((p) => p.type === "text").map((p) => p.text).join("\n\n").trim();
const words = (s) => s.replace(/[_-]+/g, " ").replace(/^./, (c) => c.toUpperCase());
const val = (v) => v === null || v === undefined ? "—" : typeof v === "string" ? v : typeof v === "object" ? JSON.stringify(v, null, 1).replace(/\n\s*/g, " ") : String(v);

/** Arguments in plain sight: what you are asked to allow. */
function argRows(args) {
  const list = Object.entries(args || {});
  if (!list.length) return null;
  return h("dl.args", list.map(([k, v]) => Array.isArray(v) && v.length && typeof v[0] === "object"
    ? [h("dt", words(k)), h("dd", v.map((x) => h("div.sub", Object.entries(x).map(([a, b]) => h("span", h("em", words(a)), " ", val(b))))))]
    : [h("dt", words(k)), h("dd", val(v))]));
}
function pretty(s) { try { return JSON.stringify(JSON.parse(s), null, 2); } catch { return s; } }

function peek(args) {                                              // one line that says what the call was about
  const v = Object.values(args || {}).find((x) => typeof x === "string" && x.length > 1);
  return v ? (v.length > 60 ? v.slice(0, 58) + "…" : v) : "";
}

function toolPart(p, run) {
  const who = p.connector;
  const root = h("div.tool", { "data-status": p.status, style: { "--c": who?.color || "#9AA39C" } });
  if (p.status === "approval") {
    const decide = (d) => async (e) => {
      root.querySelectorAll("button").forEach((b) => (b.disabled = true));
      e?.currentTarget?.classList.add("busy");
      try { await post(`/runs/${run()}/tool`, { call_id: p.id, decision: d }); }
      catch (err) { fail(err); root.querySelectorAll("button").forEach((b) => { b.disabled = false; b.classList.remove("busy"); }); }
    };
    root.classList.add("ask");
    add(root, h("div.q", h("span.chipc"), h("b", who?.name || "A tool"), " wants to run ", h("b", p.title)), argRows(p.args),
      h("div.row", btn("Allow", decide("once"), "pri allow"), btn("Allow in this chat", decide("chat")), btn("Always allow", decide("always")),
        h("span.grow"), btn("Don't", decide("deny"), "ghosty")));
    return root;
  }
  const state = { running: "", done: p.ms ? secs(p.ms) : "", error: "didn't work", denied: "not allowed" }[p.status];
  const body = h("div.more", { hidden: true });
  const head = h("button.head", { type: "button", "aria-expanded": "false", onclick: () => {
    const open = body.hidden;
    body.hidden = !open;
    head.setAttribute("aria-expanded", String(open));
    if (open && !body.firstChild) add(body, argRows(p.args), p.result ? h("pre", pretty(p.result)) : p.status === "running" ? h("p.mut", "Waiting for the answer…") : null);
  } }, h("span.chipc"), h("span.t", who && p.name !== "open_app" ? h("b", who.name) : null, " ", p.title), h("span.peek", peek(p.args)), h("span.st", p.status === "running" ? h("span.spin") : state), icon("right", 14));
  add(root, head, body);
  if (p.images?.length) add(root, h("div.pics", p.images.map((u) => h("a", { href: u, target: "_blank" }, h("img", { src: u, alt: "Picture from " + (who?.name || "the tool"), loading: "lazy" })))));
  return root;
}

function thinkPart(p) {
  const tail = h("span.tail"), title = h("span"), text = h("div.thought", { hidden: true });
  const head = h("button.head", { type: "button", "aria-expanded": "false", onclick: () => { text.hidden = !text.hidden; head.setAttribute("aria-expanded", String(!text.hidden)); } }, icon("brain", 14), title, tail, icon("right", 14));
  const root = h("div.think", head, text);
  root.update = (q) => {
    title.textContent = q.ms ? `Thought for ${secs(q.ms)}` : "Thinking";
    tail.textContent = q.ms ? "" : q.text.trim().split(/\n+/).pop().slice(-110);
    text.textContent = q.text.trim();
    root.dataset.live = q.ms ? "" : "1";
  };
  root.update(p);
  return root;
}

function partEl(p, run) {
  if (p.type === "tool") return toolPart(p, run);
  if (p.type === "thinking") return thinkPart(p);
  if (p.type === "notice") return h("p.notice", p.text);
  const el = h("div.md");
  el.update = (q) => paint(el, q.text);
  el.update(p);
  return el;
}

const filesEl = (files) => files?.length ? h("div.files", files.map((f) => f.kind === "image"
  ? h("a.pic", { href: f.url, target: "_blank" }, h("img", { src: f.url, alt: f.name, loading: "lazy" }))
  : h("a.doc", { href: f.url, target: "_blank" }, icon("file", 15), f.name))) : null;

export class Thread {
  /** hooks: {branch(id), regenerate(id, model?), edit(message, text), done(event), state(state)} */
  constructor(root, scroller, hooks) {
    Object.assign(this, { root, scroller, hooks, run: null, es: null, els: new Map() });
    this.stuck = true;
    this.jump = h("button.jump", { type: "button", hidden: true, title: "Go to the latest", "aria-label": "Go to the latest", onclick: () => this.bottom(true) }, icon("bottom"));
    scroller.parentElement.append(this.jump);
    this.onscroll = () => { this.stuck = scroller.scrollHeight - scroller.scrollTop - scroller.clientHeight < 60; this.jump.hidden = this.stuck; };
    scroller.addEventListener("scroll", this.onscroll, { passive: true });
    this.ro = new ResizeObserver(() => { if (this.stuck) this.bottom(); else this.onscroll(); });
    this.ro.observe(root);
  }
  bottom(smooth) { this.stuck = true; this.jump.hidden = true; this.scroller.scrollTo({ top: this.scroller.scrollHeight, behavior: smooth && !calm() ? "smooth" : "instant" }); }
  destroy() { this.leave(); this.ro.disconnect(); this.scroller.removeEventListener("scroll", this.onscroll); this.jump.remove(); }
  leave() { this.es?.close(); this.es = null; this.run = null; cancelAnimationFrame(this.raf); }

  show(messages) { this.leave(); this.els.clear(); fill(this.root, messages.map((m) => this.message(m))); this.bottom(); }
  append(m) { this.root.append(this.message(m)); this.bottom(); }
  cutFrom(id) { let el = this.els.get(id)?.el; while (el) { const n = el.nextElementSibling; el.remove(); el = n; } }

  message(m) {
    const el = h("article.msg", { class: m.role, "data-id": m.id });
    const v = { el, m, parts: [] };
    this.els.set(m.id, v);
    if (m.role === "user") this.user(v); else this.assistant(v);
    return el;
  }
  versions(m) {
    if ((m.siblings?.length || 0) < 2) return null;
    const i = m.siblings.indexOf(m.id), go = (d) => () => this.hooks.branch(m.siblings[i + d]);
    const a = ibtn("left", "Earlier version", go(-1)), b = ibtn("right", "Later version", go(1));
    a.disabled = i === 0; b.disabled = i === m.siblings.length - 1;
    return h("span.vers", a, `${i + 1} / ${m.siblings.length}`, b);
  }
  user(v) {
    const { m, el } = v, text = said(m);
    fill(el, filesEl(m.files), text ? h("div.bubble", text) : null,
      h("div.acts", this.versions(m), ibtn("copy", "Copy", () => copy(text)), ibtn("edit", "Edit and send again", () => this.editUser(v))));
  }
  editUser(v) {
    if (this.run) return fail(new Error("Wait for the answer, or stop it first."));
    const ta = h("textarea", { rows: 1 });
    ta.value = said(v.m);
    const send = () => { const t = ta.value.trim(); if (t) this.hooks.edit(v.m, t); };
    const grow = () => { ta.style.height = "auto"; ta.style.height = Math.min(ta.scrollHeight, innerHeight * .5) + "px"; };
    ta.addEventListener("input", grow);
    ta.addEventListener("keydown", (e) => { if (e.key === "Escape") { e.stopPropagation(); this.user(v); } if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); send(); } });
    fill(v.el, filesEl(v.m.files), h("div.edit", ta, h("div.row", h("span.help", "Your earlier version is kept."), h("span.grow"), btn("Cancel", () => this.user(v), "sm"), btn("Send", send, "pri sm"))));
    this.stuck = false;
    grow(); ta.focus({ preventScroll: true }); v.el.scrollIntoView({ block: "nearest" }); ta.setSelectionRange(ta.value.length, ta.value.length);
  }
  assistant(v) {
    const { m, el } = v;
    v.parts = []; v.body = h("div.body"); v.foot = h("div.foot");
    v.face = ghost({ state: m.status === "error" ? "error" : m.status === "running" ? "reading" : "awake", tint: tint(m.model), size: 26 });
    fill(el, h("div.who", v.face), h("div.col", v.body, v.foot));
    m.parts.forEach((p, i) => this.part(v, i, p));
    this.footer(v);
  }
  part(v, i, p) {
    v.m.parts[i] = p;
    const old = v.parts[i], el = partEl(p, () => this.run);
    if (old && el.update && old.update && old.dataset.kind === p.type) { old.update(p); return; }
    el.dataset.kind = p.type;
    if (p.type === "tool" && old && !old.querySelector(".more")?.hidden && old.dataset.status === "running") requestAnimationFrame(() => el.querySelector(".head")?.click());
    if (old) old.replaceWith(el); else v.body.append(el);
    v.parts[i] = el;
  }
  footer(v, state) {
    const { m } = v;
    if (m.status === "running") {
      const label = { queued: "Waiting for its turn", loading: `Waking ${nameOf(m.model)}`, reading: "Reading", thinking: "Thinking", writing: "", tool: "", approval: "Waiting for your OK" }[state] ?? "Reading";
      const busy = label && !(state === "thinking" && m.parts.some((p) => p.type === "thinking"));
      fill(v.foot, busy ? h("span.now", { "data-state": state || "reading" }, label) : null);
      return;
    }
    const s = m.stats || {};
    const stat = [s.tps ? `${s.tps.toFixed(s.tps < 10 ? 1 : 0)} tok/s` : "", s.tokens ? `${s.tokens.toLocaleString()} tokens` : "", s.total_ms ? secs(s.total_ms) : "", m.model ? nameOf(m.model) : ""].filter(Boolean);
    const again = ibtn("redo", "Answer again", () => menu(again, [{ label: "Answer again", icon: "redo", fn: () => this.hooks.regenerate(m.id) }, "-",
      ...chatModels().filter((x) => x.id !== m.model).slice(0, 12).map((x) => ({ label: "With " + x.name, sub: x.cloud ? `${x.provider_name}, leaves your machine` : null, fn: () => this.hooks.regenerate(m.id, x.id) }))]));
    fill(v.foot, m.status === "error" ? h("p.err", icon("warn", 15), h("span", m.error || "Something went wrong."), btn("Try again", () => this.hooks.regenerate(m.id), "sm")) : null,
      m.status === "stopped" ? h("p.notice", "You stopped this answer.") : null,
      h("div.acts", this.versions(m), said(m) ? ibtn("copy", "Copy", () => copy(said(m))) : null, again, h("span.stats", { title: s.prompt_tokens ? `${s.prompt_tokens.toLocaleString()} tokens read · first word after ${secs(s.first_ms || 0)} · window ${tokens(s.ctx)}` : "" }, stat.join(" · "))));
  }

  // ---------------------------------------------------------------- a run
  follow(run, id) {
    this.leave();
    this.run = run;
    const v = () => this.els.get(id);
    const es = (this.es = new EventSource(`/api/v1/runs/${run}/stream`));
    const dirty = new Set();
    const paintDirty = () => { this.raf = 0; const x = v(); if (x) for (const i of dirty) x.parts[i]?.update?.(x.m.parts[i]); dirty.clear(); };
    const face = (s) => { const x = v(); if (!x) return; setGhost(x.face, FACE[s] || "awake"); this.footer(x, s); this.hooks.state(s); };
    es.onmessage = (ev) => {
      if (this.es !== es) return;
      const e = JSON.parse(ev.data), x = v();
      if (!x) return;
      if (e.type === "snapshot") {
        e.message.siblings ||= x.m.siblings;
        x.el.replaceWith(this.message(e.message));
        face(e.state);
      } else if (e.type === "state") face(e.state);
      else if (e.type === "part") this.part(x, e.index, e.part);
      else if (e.type === "delta") {
        const p = x.m.parts[e.index];
        if (!p) return;
        p.text += e.text;
        dirty.add(e.index);
        this.raf ||= requestAnimationFrame(paintDirty);
      } else if (e.type === "done") {
        paintDirty();
        this.leave();
        x.m = { ...e.message, siblings: e.message.siblings || x.m.siblings };
        x.m.parts.forEach((p, i) => { if (x.parts[i]?.update) x.parts[i].update(p); else this.part(x, i, p); });
        setGhost(x.face, x.m.status === "error" ? "error" : "awake");
        this.footer(x);
        this.hooks.done(e);
      }
    };
    es.onerror = () => { if (this.es === es && es.readyState === 2) { this.es = null; setTimeout(() => { if (this.run === run) this.follow(run, id); }, 2000); } };
  }
}

document.addEventListener("keydown", (e) => {                         // ⌘↵ answers the open question with "Allow"
  if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) { const b = document.querySelector(".tool.ask .allow:not(:disabled)"); if (b) { e.preventDefault(); b.click(); } }
});
export const ALLOW_HINT = MOD + "↵";
