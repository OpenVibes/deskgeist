// The first screen: create the one account, or sign in.
import { get, post } from "../api.js";
import { ghost, setGhost } from "../ghost.js";
import { btn, field, fill, h, input } from "../ui.js";

export async function authPage(root, done) {
  let fresh = false;
  try { fresh = !(await get("/auth/state")).has_owner; } catch (e) { fill(root, h("div.auth", h("p.err", e.message), btn("Try again", () => authPage(root, done)))); return; }
  const g = ghost({ state: "asleep", size: 92 });
  const name = input({ autocomplete: "name" }), email = input({ type: "email", autocomplete: "username", inputMode: "email" }), pass = input({ type: "password", autocomplete: fresh ? "new-password" : "current-password", ...(fresh ? { minLength: 10 } : {}) });
  const go = h("button.btn.pri", fresh ? "Create account" : "Sign in"), err = h("p.bad", { role: "alert" });
  for (const i of [name, email]) i.addEventListener("focus", () => setGhost(g, "reading"));
  pass.addEventListener("focus", () => setGhost(g, "asleep"));                 // it looks away
  const form = h("form.form", { onsubmit: async (e) => {
    e.preventDefault(); go.disabled = true; err.textContent = "";
    try { await post(fresh ? "/auth/register" : "/auth/login", { email: email.value.trim(), password: pass.value, ...(fresh ? { name: name.value.trim() } : {}), device: "Web" }); setGhost(g, "awake"); await done(); }
    catch (x) { err.textContent = x.message; go.disabled = false; setGhost(g, "error"); }
  } }, fresh ? field("Your name", name) : null, field("Email", email), field("Password", pass, fresh ? "At least 10 characters. There is one account, yours; nobody can sign up after you." : null), err, go);
  root.className = "page";
  fill(root, h("div.auth", h("div.desk", h("div.top"), h("div.under", h("i.leg"), h("div.den", g), h("i.leg"))), h("h1", "Deskgeist"), h("p.lead", "The mind under your desk."), form));
  (fresh ? name : email).focus();
}
