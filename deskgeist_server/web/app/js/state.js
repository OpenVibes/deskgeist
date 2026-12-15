// What the whole app shares: who is signed in, models, connectors, settings, chats, the GPU.
import { get, live } from "./api.js";

export const S = {
  me: null, online: true,
  models: [], defaultModel: null, engine: { ok: true }, gpu: null,
  connectors: [], catalog: [],
  settings: {}, spec: [], presets: [],
  chats: [], more: false,
  pulls: [],
};
const subs = new Map();
export function on(what, fn) {
  for (const w of what.split(" ")) { if (!subs.has(w)) subs.set(w, new Set()); subs.get(w).add(fn); }
  return () => { for (const w of what.split(" ")) subs.get(w).delete(fn); };
}
export function tell(what) { for (const fn of [...subs.get(what) || []]) { try { fn(); } catch (e) { console.error(e); } } }

export const load = {
  async models() { const r = await get("/models"); Object.assign(S, { models: r.models, defaultModel: r.default_model, engine: r.engine, gpu: r.gpu }); tell("models"); tell("gpu"); },
  async connectors() { const r = await get("/connectors"); S.connectors = r.connectors; S.catalog = r.catalog; tell("connectors"); },
  async settings() { const r = await get("/settings"); Object.assign(S, { settings: r.settings, spec: r.spec, presets: r.presets }); tell("settings"); },
  async chats() { const r = await get("/chats"); S.chats = r.chats; S.more = r.more; tell("chats"); },
  async pulls() { S.pulls = (await get("/pulls")).pulls; tell("pulls"); },
  all() { return Promise.all([load.models(), load.connectors(), load.settings(), load.chats(), load.pulls()]); },
};
export const model = (id) => S.models.find((m) => m.id === id);
export const chatModels = () => S.models.filter((m) => !m.hidden && !(m.caps.includes("embedding") && !m.caps.includes("tools") && m.caps.length === 1));
export const tint = (id) => model(id)?.tint || "#F1E9D6";
export const nameOf = (id) => model(id)?.name || (id || "").replace(/^@[^/]+\//, "");
export const connector = (id) => S.connectors.find((c) => c.id === id);
export const usable = () => S.connectors.filter((c) => c.enabled);

const order = () => S.chats.sort((a, b) => (b.pinned - a.pinned) || (b.updated_at > a.updated_at ? 1 : b.updated_at < a.updated_at ? -1 : 0));
export function putChat(c) {
  const i = S.chats.findIndex((x) => x.id === c.id);
  if (c.trashed_at) { if (i >= 0) S.chats.splice(i, 1); }
  else if (i >= 0) S.chats[i] = { ...S.chats[i], ...c };
  else S.chats.push(c);
  order();
  tell("chats");
}
export function dropChat(id) { S.chats = S.chats.filter((c) => c.id !== id); tell("chats"); }

live.on("chat", (e) => putChat(e.chat));
live.on("chat.deleted", (e) => dropChat(e.id));
live.on("gpu", (e) => { S.gpu = e.gpu; tell("gpu"); });
live.on("pull", (e) => {
  const i = S.pulls.findIndex((p) => p.id === e.pull.id);
  if (i >= 0) S.pulls[i] = e.pull; else S.pulls.unshift(e.pull);
  tell("pulls");
});
for (const k of ["models", "connectors", "settings"]) live.on(k, () => load[k]().catch(() => {}));
live.on("providers", () => { load.models().catch(() => {}); tell("providers"); });
live.on("online", (e) => { S.online = true; tell("online"); if (e.again) load.all().then(() => tell("back")).catch(() => {}); });
live.on("offline", () => { S.online = false; tell("online"); });
