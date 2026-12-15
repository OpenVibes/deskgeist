// Models: what is on this machine, what is in memory, what could be downloaded, and cloud models with your own keys.
import { del, get, patch, post, put } from "../api.js";
import { ghost } from "../ghost.js";
import { settingsForm } from "../settings-form.js";
import { S, load, on } from "../state.js";
import { ask, btn, bytes, debounce, dialog, fail, field, fill, h, ibtn, icon, input, menu, secs, toast, toggle, tokens } from "../ui.js";

const CAP = { tools: ["tool", "Uses tools"], vision: ["eye", "Sees pictures"], thinking: ["brain", "Can think first"], embedding: ["link", "For search, not for chatting"] };
const FIT = { gpu: "fits your GPU", split: "partly on the CPU, slower", cpu: "too big for the GPU, slow" };
const caps = (list) => h("span.caps", list.filter((c) => CAP[c]).map((c) => h("span", { title: CAP[c][1] }, icon(CAP[c][0], 14))));
const q = encodeURIComponent;

export function modelsPage(root) {
  let gone = false, providers = { providers: [], templates: [] }, catalog = [];
  const busy = new Set(), offs = [];
  const gpu = h("div.gpu"), pulls = h("div.pulls"), mine = h("div.rows"), more = h("div.cards"), hf = h("div.rows"), cloud = h("div.rows");

  const drawGpu = () => {
    const g = S.gpu, inMem = S.models.filter((m) => m.loaded);
    const models = inMem.reduce((a, m) => a + (m.loaded.vram || 0), 0);
    fill(gpu, !S.engine.ok ? h("p.err", icon("warn", 15), h("span", S.engine.error || "The engine isn't running.")) : null,
      g ? [h("div.line", h("b", g.name.replace(/^NVIDIA /, "")), h("span.mono", `${bytes(g.used)} of ${bytes(g.total)} used`, g.temp ? ` · ${g.temp} °C` : "", g.util !== null && g.util !== undefined ? ` · ${g.util}% busy` : "")),
        h("div.bar", { role: "img", "aria-label": `${bytes(g.used)} of ${bytes(g.total)} used` }, inMem.map((m) => h("i", { style: { width: (m.loaded.vram || 0) / g.total * 100 + "%", background: m.tint }, title: `${m.name}: ${bytes(m.loaded.vram)}` })),
          h("i.other", { style: { width: Math.max(0, (g.used - models)) / g.total * 100 + "%" }, title: "Other programs" }))] : null);
  };
  const drawPulls = () => fill(pulls, S.pulls.filter((p) => p.status !== "done" && p.status !== "cancelled").map((p) => h("div.pull", { "data-status": p.status },
    h("div.line", h("b", p.name), h("span.mono", p.status === "error" ? "" : p.status === "queued" ? "waiting" : p.total ? `${bytes(p.done)} of ${bytes(p.total)}${p.speed ? ` · ${bytes(p.speed)}/s · ${secs((p.total - p.done) / p.speed * 1000)} left` : ""}` : "starting"),
      p.status === "error" ? btn("Try again", async () => { await del(`/pulls/${p.id}`).catch(() => {}); get_(p.name); }, "sm") : null,
      ibtn("x", p.status === "error" ? "Dismiss" : "Cancel", () => (p.status === "error" ? del(`/pulls/${p.id}`) : post(`/pulls/${p.id}/cancel`)).then(() => load.pulls()).catch(fail))),
    p.status === "error" ? h("p.bad", p.error) : h("div.bar", h("i", { style: { width: (p.total ? p.done / p.total * 100 : 0) + "%" } })))));

  const act = async (m, path, said) => {
    busy.add(m.id); drawMine();
    try { await post(path, { id: m.id }); await load.models(); if (said) toast(said); } catch (e) { fail(e); } finally { busy.delete(m.id); if (!gone) drawMine(); }
  };
  const drawMine = () => {
    const local = S.models.filter((m) => !m.cloud);
    fill(mine, local.map((m) => {
      const embed = m.caps.includes("embedding"), wait = busy.has(m.id);
      const dots = ibtn("more", `${m.name}: more`, () => menu(dots, [
        !embed && m.id !== S.defaultModel ? { label: "Use for new chats", icon: "star", fn: () => post("/models/default", { id: m.id }).then(load.models).catch(fail) } : null,
        { label: "About this model", icon: "file", fn: () => about(m) }, "-",
        { label: "Delete from disk", icon: "trash", cls: "danger", fn: async () => { if (await ask(`Delete ${m.name}?`, `This frees ${bytes(m.size)}. You can download it again later.`)) del(`/models?id=${q(m.id)}`).then(load.models).catch(fail); } }]));
      return h("div.mitem.modelrow", { "data-on": m.loaded ? "1" : null }, ghost({ state: wait ? "waking" : m.loaded ? "awake" : "asleep", tint: m.tint, size: 40 }),
        h("div.grow", h("div.name", h("b", m.name), m.id === S.defaultModel ? h("span.tagl", "new chats") : null, caps(m.caps)),
          h("div.meta", m.loaded ? h("span.live", `in memory, ${tokens(m.loaded.ctx)} window, ${bytes(m.loaded.vram || m.loaded.size)}`) : null, [m.params, m.quant, bytes(m.size), !m.loaded ? FIT[m.fit] : "", m.max_ctx ? `up to ${tokens(m.max_ctx)} window` : ""].filter(Boolean).join(" · "))),
        embed ? null : m.loaded ? btn(wait ? "Freeing…" : "Put to sleep", () => act(m, "/models/unload"), "sm") : btn(wait ? "Waking…" : "Wake", () => act(m, "/models/load"), "sm"),
        embed ? null : ibtn("sliders", `${m.name}: settings`, () => modelSettings(m), Object.keys(m.settings).length ? "on" : ""), dots);
    }), local.length ? null : h("p.empty", S.engine.ok ? "No model on this machine yet. Pick one below; the first is a good start." : "Start the engine to see your models."));
  };
  async function about(m) {
    const d = await get(`/models/detail?id=${q(m.id)}`).catch(fail);
    if (!d) return;
    const rows = Object.entries(d.defaults || {});
    dialog({ title: m.name, body: [h("dl.args", [["Family", m.family], ["Size", `${m.params || "?"} parameters, ${m.quant || "?"}, ${bytes(m.size)}`], ["Biggest window", m.max_ctx ? `${m.max_ctx.toLocaleString()} tokens` : "unknown"],
      ...rows.map(([k, v]) => [(S.spec.find((s) => s.key === k)?.label || k) + " (its own)", Array.isArray(v) ? v.join(", ") : String(v)])].map(([a, b]) => [h("dt", a), h("dd", b)])), d.license ? h("details.lic", h("summary", "Licence"), h("pre", d.license)) : null], cls: "wide" });
  }
  async function modelSettings(m) {
    const d = await get(`/models/detail?id=${q(m.id)}`).catch(fail);
    if (!d) return;
    const spec = Object.fromEntries(S.spec.map((s) => [s.key, s]));
    const form = settingsForm({ values: m.settings, maxCtx: m.max_ctx, cloud: m.cloud, reveal: ["load", "sampling"],
      below: (k) => k in S.settings ? { value: S.settings[k], from: "your default" } : d.defaults?.[k] !== undefined && d.defaults[k] !== null ? { value: d.defaults[k], from: "the model's own" } : { value: spec[k]?.default, from: spec[k]?.default === null ? "" : "standard" },
      save: async (v) => { await put("/models/settings", { id: m.id, settings: v }); await load.models(); } });
    dialog({ title: `${m.name}: settings`, cls: "wide", body: [h("p.mut", "For every chat with this model. A loaded model takes a new window or GPU setting the next time it answers."), form],
      actions: [{ label: "Reset all", fn: () => form.reset().then(() => false) }, { label: "Done", cls: "pri", main: true }] });
  }

  // ---- download
  const get_ = async (name) => { try { await post("/models/pull", { name }); await load.pulls(); toast(`Downloading ${name}`); scrollTo?.({ top: 0 }); } catch (e) { fail(e); } };
  const drawMore = () => fill(more, catalog.filter((c) => !c.installed).map((c) => h("div.mcard", h("div.line", ghost({ state: "asleep", tint: c.tint, size: 32 }), h("b.grow", c.title), caps(c.caps)), h("p", c.blurb),
    h("div.line", h("span.mono.grow", `${bytes(c.size)} · ${FIT[c.fit] || c.params}`), S.pulls.some((p) => p.name === c.name && ["queued", "pulling"].includes(p.status)) ? h("span.mut", "on its way") : btn("Download", () => get_(c.name), "sm", "download")))));
  const find = input({ placeholder: "Search Hugging Face, or type a name like qwen3.5:4b", "aria-label": "Find a model to download", type: "search" });
  let turn = 0;
  const search = debounce(async () => {
    const s = find.value.trim(), t = ++turn;
    if (s.length < 2) return fill(hf);
    const direct = /^[\w.-]+(\/[\w.-]+)*:[\w.-]+$/.test(s) ? h("div.mitem", h("div.grow", h("b", s), h("div.meta", "From the Ollama library")), btn("Download", () => get_(s), "sm", "download")) : null;
    fill(hf, direct, h("p.mut", "Looking…"));
    try {
      const r = await get(`/models/search?q=${q(s)}`);
      if (t !== turn) return;
      fill(hf, direct, r.items.map((x) => h("div.mitem", h("div.grow", h("b", x.repo), h("div.meta", `${x.downloads.toLocaleString()} downloads · ${x.likes.toLocaleString()} likes`)), btn("Choose a size", () => sizes(x.repo), "sm"))), !r.items.length && !direct ? h("p.mut", "Nothing found on Hugging Face.") : null);
    } catch (e) { if (t === turn) fill(hf, direct, h("p.bad", e.message)); }
  }, 350);
  find.addEventListener("input", search);
  async function sizes(repo) {
    const box = h("div.rows", h("p.mut", "Reading the files…"));
    const d = dialog({ title: repo, body: [h("p.mut", "Same model, different sizes. Q4_K_M is the usual balance; bigger is a little better and slower."), box], cls: "wide" });
    try {
      const r = await get(`/models/search/files?repo=${q(repo)}`);
      fill(box, r.items.map((f) => h("div.mitem", h("div.grow", h("b", f.quant), h("div.meta", [bytes(f.size), FIT[f.fit]].filter(Boolean).join(" · "))), btn("Download", () => { d.close(); get_(f.pull); }, f.quant === "Q4_K_M" ? "pri sm" : "sm"))), r.items.length ? null : h("p.mut", "This repository has no files the engine can run."));
    } catch (e) { fill(box, h("p.bad", e.message)); }
  }

  // ---- cloud
  const loadCloud = () => get("/providers").then((r) => { providers = r; if (!gone) drawCloud(); }).catch(() => {});
  const drawCloud = () => fill(cloud, providers.providers.map((p) => h("div.mitem", icon("cloud", 22), h("div.grow", h("b", p.name), h("div.meta", p.error ? h("span.bad", p.error) : `${p.models.filter((m) => m.on).length} of ${p.models.length} models switched on`)),
    btn("Models", () => pickCloud(p), "sm"), toggle(p.enabled, (v) => patch(`/providers/${p.id}`, { enabled: v }).then(loadCloud), p.name),
    ibtn("trash", `Remove ${p.name}`, async () => { if (await ask(`Remove ${p.name}?`, "Its key is deleted from this server. Your chats stay.", "Remove")) del(`/providers/${p.id}`).then(loadCloud).catch(fail); }))),
    h("div.line", btn("Add a cloud provider", addCloud, "sm", "plus")));
  function pickCloud(p) {
    const on_ = new Set(p.models.filter((m) => m.on).map((m) => m.id)), f = input({ placeholder: "Filter" }), box = h("div.rows.tall");
    const draw = () => fill(box, p.models.filter((m) => m.id.toLowerCase().includes(f.value.toLowerCase())).slice(0, 200).map((m) => h("label.check", h("input", { type: "checkbox", checked: on_.has(m.id), onchange: (e) => (e.target.checked ? on_.add(m.id) : on_.delete(m.id)) }), m.id)));
    f.addEventListener("input", draw); draw();
    dialog({ title: `${p.name}: models`, body: [h("p.mut", "Switched-on models appear in the model picker."), f, box], cls: "wide", actions: [{ label: "Refresh the list", fn: async () => { await post(`/providers/${p.id}/refresh`); loadCloud(); } }, { label: "Save", cls: "pri", main: true, fn: async () => { await patch(`/providers/${p.id}`, { models: [...on_] }); loadCloud(); } }] });
  }
  function addCloud() {
    const name = input(), url = input({ placeholder: "https://…/v1", inputMode: "url" }), key = input({ type: "password", autocomplete: "off" }), where = h("span.help");
    const sel = h("select.in", { onchange: () => { const t = providers.templates[sel.value]; name.value = t?.name || ""; url.value = t?.base_url || ""; where.textContent = t?.key_where ? `You get the key at ${t.key_where}.` : ""; } }, providers.templates.map((t, i) => h("option", { value: i }, t.name)), h("option", { value: -1 }, "Another one"));
    const d = dialog({ title: "Add a cloud provider", body: [h("p.mut", "Chats with these models are sent to the provider and billed to your key. The key stays encrypted on your server."), field("Provider", sel), field("Name", name), field("Address", url, "Any service that speaks the OpenAI format works."), h("label.field", h("span.lbl", "API key"), key, where)],
      actions: [{ label: "Cancel" }, { label: "Connect", cls: "pri", main: true, fn: async () => { const r = await post("/providers", { name: name.value.trim(), base_url: url.value.trim(), key: key.value.trim() }); key.value = ""; await loadCloud(); const p = providers.providers.find((x) => x.id === r.provider?.id); d.close(); if (p) pickCloud(p); return false; } }] });
    sel.onchange?.(); sel.dispatchEvent(new Event("change"));
  }

  fill(root, h("div.doc", h("h1", "Models"), h("p.lead", "Everything here runs on your own machine, unless it says otherwise."), gpu, pulls, h("h2", "On this machine"), mine, h("h2", "Download more"), h("div.find", icon("search"), find), hf, more, h("h2", "Cloud models"), h("p.mut", "Optional, with your own API key. These leave your machine."), cloud));
  root.className = "page";
  const cat = () => get("/models/catalog").then((r) => { catalog = r.items; if (!gone) drawMore(); }).catch(() => {});
  offs.push(on("models", () => { drawMine(); drawGpu(); cat(); }), on("gpu", drawGpu), on("pulls", () => { drawPulls(); drawMore(); }), on("providers", loadCloud));
  drawGpu(); drawPulls(); drawMine(); cat(); loadCloud();
  load.models().catch(fail);
  return () => { gone = true; offs.forEach((f) => f()); };
}
