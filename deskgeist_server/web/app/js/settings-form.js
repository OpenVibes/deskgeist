// Builds settings fields from the server's list, so a new setting on the server appears here by itself.
import { S } from "./state.js";
import { debounce, fail, fill, h, icon, segmented, toggle, tokens } from "./ui.js";

export const GROUPS = { load: "Loading the model", sampling: "How it picks words", behaviour: "How it behaves" };
const WINDOWS = [4096, 8192, 16384, 32768, 65536, 131072];
const show = (s, v) => v === null || v === undefined || v === "" ? "automatic" : s.type === "bool" ? (v ? "on" : "off") : s.key === "ctx" ? tokens(v)
  : s.type === "enum" ? s.options.find((o) => o.value === v)?.label || v : Array.isArray(v) ? v.join(", ") : String(v);

/** values: what is set at this level. below(key) → {value, from}: what applies when it isn't. save(values) stores the whole level. */
export function settingsForm({ values, below, save, only, maxCtx, cloud = false, reveal }) {
  const now = { ...values }, root = h("div.sform");
  const push = debounce(async () => { try { await save({ ...now }); } catch (e) { fail(e); } }, 450);
  const set = (k, v) => { if (v === null || v === undefined || v === "" || (Array.isArray(v) && !v.length)) delete now[k]; else now[k] = v; push(); };

  function control(s, redraw) {
    const mine = now[s.key], base = below(s.key), eff = mine ?? base.value;
    if (s.type === "bool") return toggle(!!eff, (v) => { set(s.key, v); redraw(); }, s.label);
    if (s.type === "enum") return h("select.in", { "aria-label": s.label, onchange: (e) => { set(s.key, e.target.value); redraw(); } }, s.options.map((o) => h("option", { value: o.value, selected: o.value === eff }, o.label)));
    if (s.type === "text") return grow(h("textarea.in", { rows: 3, "aria-label": s.label, placeholder: base.value ? `Also sent, ${base.from}: ${base.value}` : "For example: I'm a developer in India. Keep answers short.", oninput: (e) => set(s.key, e.target.value) }, mine || ""));
    if (s.type === "list") return h("textarea.in", { rows: 2, "aria-label": s.label, placeholder: "One per line", oninput: (e) => set(s.key, e.target.value.split("\n").filter(Boolean)) }, (mine || []).join("\n"));
    const max = s.key === "ctx" && maxCtx ? Math.min(s.max, maxCtx) : s.max;
    const n = h("input.in.num", { type: "number", inputMode: s.type === "int" ? "numeric" : "decimal", min: s.min, max, step: s.type === "float" ? "any" : 1, "aria-label": s.label, placeholder: show(s, base.value), value: mine ?? "" });
    n.value = mine ?? "";
    n.addEventListener("change", () => {
      if (n.value === "") { set(s.key, null); return redraw(); }
      const v = Math.min(max, Math.max(s.min, Number(n.value)));
      if (Number.isFinite(v)) { set(s.key, s.type === "int" ? Math.round(v) : v); redraw(); }
    });
    if (s.key === "ctx") return h("div.ctx", segmented(WINDOWS.filter((w) => w <= max).map((w) => ({ value: w, label: tokens(w) })), eff, (v) => { set("ctx", v); redraw(); }, s.label), n);
    if (s.max - s.min > 5000) return n;
    const mid = typeof eff === "number" ? eff : s.min;
    const r = h("input.range", { type: "range", min: s.min, max, step: s.step || 1, tabindex: -1, "aria-hidden": "true", class: typeof eff === "number" ? "" : "unset" });
    r.value = mid;
    const paintR = () => r.style.setProperty("--at", (r.value - s.min) / (max - s.min) * 100 + "%");
    paintR();
    r.addEventListener("input", () => { r.classList.remove("unset"); n.value = Number(r.value); paintR(); });
    r.addEventListener("change", () => { set(s.key, Number(r.value)); redraw(); });
    return h("div.slide", r, n);
  }
  function row(s) {
    const el = h("div.srow", { "data-type": s.type, "data-key": s.key });
    const redraw = () => {
      const mine = now[s.key] !== undefined, base = below(s.key);
      fill(el, h("div.top", h("span.lbl", s.label, s.unit && s.key !== "ctx" ? h("small", s.unit) : null),
        mine ? h("button.reset", { type: "button", title: `Go back to ${show(s, base.value)}`, onclick: () => { set(s.key, null); redraw(); } }, icon("undo", 13), "reset")
          : s.type === "text" || s.type === "list" ? null : h("span.from", base.from),
        s.type === "bool" ? control(s, redraw) : null), s.type === "bool" ? null : control(s, redraw), h("p.help", s.help));
    };
    redraw();
    return el;
  }
  const draw = () => {
    fill(root, Object.entries(GROUPS).map(([g, title]) => {
      const list = S.spec.filter((s) => s.group === g && !(cloud && s.local_only) && (!only || only.includes(s.key)));
      return list.length ? h("details.sgroup", { open: !reveal || reveal.includes(g) }, h("summary", title, icon("right", 14)), list.map(row)) : null;
    }));
  };
  draw();
  root.apply = (v) => { Object.assign(now, v); for (const k of Object.keys(now)) if (now[k] === null) delete now[k]; draw(); return save({ ...now }); };
  root.reset = () => { for (const k of Object.keys(now)) delete now[k]; draw(); return save({}); };
  root.values = () => ({ ...now });
  return root;
}
function grow(ta) {
  const f = () => { ta.style.height = "auto"; ta.style.height = Math.min(ta.scrollHeight + 2, 320) + "px"; };
  ta.addEventListener("input", f);
  requestAnimationFrame(f);
  return ta;
}
