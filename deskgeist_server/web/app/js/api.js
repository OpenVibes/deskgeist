// REST client and the live event stream. The browser signs in with the dgs cookie, so writes carry X-Deskgeist: 1.

export class ApiError extends Error {
  constructor(status, detail) { super(detail); this.status = status; }
}
let onSignedOut = () => {};
export const whenSignedOut = (fn) => { onSignedOut = fn; };

export async function api(path, { method = "GET", body, form, raw = false, signal } = {}) {
  const headers = { "X-Deskgeist": "1" };
  let payload = form;
  if (!form && body !== undefined) { headers["Content-Type"] = "application/json"; payload = JSON.stringify(body); }
  let r;
  try { r = await fetch("/api/v1" + path, { method, headers, body: payload, credentials: "same-origin", signal }); }
  catch (e) { if (e.name === "AbortError") throw e; throw new ApiError(0, "Can't reach Deskgeist. Is your server on and connected?"); }
  if (!r.ok) {
    let detail = `Something went wrong (${r.status}).`;
    try { const j = await r.json(); detail = typeof j.detail === "string" ? j.detail : j.detail?.[0]?.msg || detail; } catch { /* not JSON */ }
    if (r.status === 401 && !path.startsWith("/auth/")) onSignedOut();
    throw new ApiError(r.status, detail);
  }
  if (raw) return r;
  return (r.headers.get("content-type") || "").includes("json") ? r.json() : r.text();
}
export const get = (p, o) => api(p, o);
export const post = (p, body = {}) => api(p, { method: "POST", body });
export const put = (p, body) => api(p, { method: "PUT", body });
export const patch = (p, body) => api(p, { method: "PATCH", body });
export const del = (p) => api(p, { method: "DELETE" });
export function upload(file) { const f = new FormData(); f.append("file", file, file.name || "picture.png"); return api("/files", { method: "POST", form: f }); }

// ---- live events: one EventSource for the whole app, handlers by type
const handlers = new Map();
let es = null, up = false, ever = false;
export const live = {
  on(type, fn) {
    if (!handlers.has(type)) handlers.set(type, new Set());
    handlers.get(type).add(fn);
    return () => handlers.get(type).delete(fn);
  },
  start() {
    if (es) return;
    es = new EventSource("/api/v1/stream");
    es.onopen = () => { up = true; fire({ type: "online", again: ever }); ever = true; };
    es.onerror = () => { if (up) { up = false; fire({ type: "offline" }); } if (es?.readyState === 2) { es = null; setTimeout(() => live.start(), 4000); } };
    es.onmessage = (m) => fire(JSON.parse(m.data));
  },
  stop() { es?.close(); es = null; up = false; ever = false; },
};
export function fire(e) { for (const fn of [...handlers.get(e.type) || []]) { try { fn(e); } catch (err) { console.error(err); } } }
