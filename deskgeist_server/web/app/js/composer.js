// The box you write in: text, files, apps, thinking, model, send or stop.
import { upload } from "./api.js";
import { ghost } from "./ghost.js";
import { chatModels, model, nameOf, on, tint, usable } from "./state.js";
import { btn, bytes, closePopover, fail, fill, h, ibtn, icon, input, popover, toast, toggle, toggled } from "./ui.js";

/** Pick a model. Cloud models say that they leave the machine. */
export function pickModel(anchor, currentId, onpick, { up = false } = {}) {
  if (toggled(anchor)) return;
  const list = h("div.models"), q = input({ placeholder: "Find a model", "aria-label": "Find a model" });
  const draw = () => {
    const s = q.value.trim().toLowerCase(), all = chatModels().filter((m) => !s || (m.name + m.provider_name).toLowerCase().includes(s));
    const row = (m) => h("button.mrow", { type: "button", "aria-current": m.id === currentId ? "true" : null, onclick: () => { p.close(); onpick(m.id); } },
      ghost({ state: m.loaded ? "awake" : m.cloud ? "awake" : "asleep", tint: m.tint, size: 24 }),
      h("span.grow", h("b", m.name), h("small", m.cloud ? `${m.provider_name} · leaves your machine` : [m.loaded ? "in memory" : "", m.params, m.size ? bytes(m.size) : "", m.fit === "split" ? "partly on the CPU" : ""].filter(Boolean).join(" · "))),
      h("span.caps", m.caps.includes("tools") ? icon("tool", 13) : null, m.caps.includes("vision") ? icon("eye", 13) : null, m.caps.includes("thinking") ? icon("brain", 13) : null),
      m.id === currentId ? icon("check", 15) : null);
    const local = all.filter((m) => !m.cloud), cloud = all.filter((m) => m.cloud);
    fill(list, local.map(row), cloud.length ? h("div.sep", icon("cloud", 13), "Cloud models") : null, cloud.map(row), all.length ? null : h("p.mut.pad", "No model matches."));
  };
  q.addEventListener("input", draw);
  q.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); list.querySelector("button")?.click(); } });
  draw();
  const p = popover(anchor, [chatModels().length > 7 ? q : null, list, h("div.popfoot", h("a", { href: "#/models", onclick: () => p.close() }, "Get more models"))], { cls: "wide", up });
  q.isConnected && q.focus();
}

export class Composer {
  /** hooks: {send({text, files}), stop(), changed({model?, think?, connectors?})}; get(): {model, think, connectors, running} */
  constructor(hooks, get) {
    Object.assign(this, { hooks, get, files: [], busy: 0 });
    this.ta = h("textarea", { rows: 1, placeholder: "Write to the ghost…", "aria-label": "Message", enterkeyhint: "send" });
    this.ta.addEventListener("input", () => { this.grow(); this.buttons(); this.hooks.typing?.(this.ta.value); });
    this.ta.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey && !e.isComposing && !(matchMedia("(pointer: coarse)").matches)) { e.preventDefault(); this.send(); }
      else if (e.key === "Escape" && this.get().running && !document.body.classList.contains("is-quick")) this.hooks.stop();
    });
    this.ta.addEventListener("paste", (e) => { const f = [...e.clipboardData.files]; if (f.length) { e.preventDefault(); this.attach(f); } });
    this.picker = h("input", { type: "file", multiple: true, hidden: true, onchange: () => { this.attach([...this.picker.files]); this.picker.value = ""; } });
    this.chips = h("div.chips");
    this.bar = h("div.cbar");
    this.el = h("div.composer", this.chips, this.ta, this.bar, this.picker);
    this.el.addEventListener("click", (e) => { if (e.target === this.el || e.target === this.bar) this.ta.focus(); });
    for (const ev of ["dragover", "dragleave", "drop"]) this.el.addEventListener(ev, (e) => {
      if (!e.dataTransfer?.types.includes("Files")) return;
      e.preventDefault();
      this.el.classList.toggle("drop", ev === "dragover");
      if (ev === "drop") this.attach([...e.dataTransfer.files]);
    });
    this.off = on("models connectors", () => this.buttons());
    this.buttons();
  }
  destroy() { this.off(); }
  focus() { if (!matchMedia("(pointer: coarse)").matches) this.ta.focus(); }
  grow() { this.ta.style.height = "auto"; this.ta.style.height = Math.min(this.ta.scrollHeight, innerHeight * .4) + "px"; }
  set(text) { this.ta.value = text; this.grow(); this.buttons(); this.ta.focus(); }

  async attach(list) {
    for (const f of list) {
      const it = { name: f.name || "picture", url: f.type.startsWith("image/") ? URL.createObjectURL(f) : null };
      this.files.push(it); this.busy++; this.drawChips();
      try { it.file = (await upload(f)).file; }
      catch (e) { fail(e); this.files = this.files.filter((x) => x !== it); }
      finally { this.busy--; this.drawChips(); }
      if (it.file?.kind === "image" && !model(this.get().model)?.caps.includes("vision")) toast(`${nameOf(this.get().model)} can't see pictures. Pick a model with an eye.`, { bad: true });
    }
  }
  drawChips() {
    fill(this.chips, this.files.map((f) => h("span.chip", { class: f.file ? "" : "up" }, f.url ? h("img", { src: f.url, alt: "" }) : icon("file", 14), h("span", f.name),
      ibtn("x", `Remove ${f.name}`, () => { this.files = this.files.filter((x) => x !== f); this.drawChips(); }))));
    this.buttons();
  }
  async send() {
    const text = this.ta.value.trim(), c = this.get();
    if (c.running || this.busy || (!text && !this.files.length)) return;
    if (!c.model) return toast("Download a model first.", { action: { label: "Models", fn: () => (location.hash = "#/models") } });
    const files = this.files, was = this.ta.value;
    this.ta.value = ""; this.files = []; this.grow(); this.drawChips();
    try { await this.hooks.send({ text, files: files.map((f) => f.file.id) }); }
    catch (e) { fail(e); if (!this.ta.value) { this.ta.value = was; this.files = files; this.grow(); this.drawChips(); } }
  }

  buttons() {
    const c = this.get(), m = model(c.model), apps = usable();
    const active = c.connectors ?? apps.filter((a) => a.default_on).map((a) => a.id);
    const n = apps.filter((a) => active.includes(a.id)).length, tools = !m || m.caps.includes("tools");
    const appsBtn = h("button.cb", { type: "button", class: n && tools ? "on" : "", title: tools ? "Apps it may use" : "This model can't use apps", onclick: () => this.pickApps(appsBtn) }, icon("plug", 15),
      h("span", !apps.length ? "Apps" : !tools ? "No tools" : n === apps.length && n > 1 ? `${n} apps` : n === 1 ? apps.find((a) => active.includes(a.id)).name : n ? `${n} apps` : "No apps"));
    const think = m?.caps.includes("thinking") ? h("button.cb.think", { type: "button", "aria-label": "Think before answering", class: c.think ? "on" : "", "aria-pressed": String(!!c.think), title: "Think before answering: slower, better at hard questions",
      onclick: () => this.hooks.changed({ think: !c.think }) }, icon("brain", 15), h("span", "Think")) : null;
    const mod = h("button.cb.mod", { type: "button", title: "Model", onclick: () => pickModel(mod, c.model, (id) => this.hooks.changed({ model: id }), { up: true }) },
      h("span.dotg", { style: { background: tint(c.model) } }), h("span", m ? m.name : c.model ? nameOf(c.model) : "Pick a model"), m?.cloud ? h("span.leaves", { title: `Sent to ${m.provider_name}` }, icon("cloud", 13)) : null, icon("down", 12));
    const go = c.running ? h("button.go.halt", { type: "button", title: "Stop (Esc)", "aria-label": "Stop", onclick: () => this.hooks.stop() }, icon("stop", 18))
      : h("button.go", { type: "button", title: "Send (↵)", "aria-label": "Send", disabled: this.busy > 0 || (!this.ta.value.trim() && !this.files.length), onclick: () => this.send() }, icon("send", 18));
    fill(this.bar, ibtn("clip", "Add files or pictures", () => this.picker.click()), appsBtn, think, h("span.grow"), mod, go);
  }

  pickApps(anchor) {
    if (toggled(anchor)) return;
    const apps = usable(), box = h("div.apps");
    const ids = () => this.get().connectors ?? apps.filter((a) => a.default_on).map((a) => a.id);
    if (!apps.length) fill(box, h("p.mut.pad", "Connect your own apps and the ghost can act in them: look things up, write notes, send mail."), h("div.pad", btn("Connect an app", () => { closePopover(); location.hash = "#/connectors"; }, "pri sm")));
    else fill(box, apps.map((a) => h("div.arow", h("span.chipc", { style: { "--c": a.color } }), h("span.grow", h("b", a.name), a.status === "error" ? h("small.bad", "not answering") : h("small", `${a.tools.filter((t) => t.policy !== "off").length} tools`)),
      toggle(ids().includes(a.id), async (v) => { await this.hooks.changed({ connectors: v ? [...ids(), a.id] : ids().filter((x) => x !== a.id) }); }, a.name))),
      h("div.popfoot", h("a", { href: "#/connectors", onclick: () => closePopover() }, "Manage connectors")));
    popover(anchor, box, { up: true });
  }
}
