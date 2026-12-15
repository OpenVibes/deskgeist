// The scene under the desk: a question is typed, the ghost looks it up, asks, and answers. Made-up apps, no network.
import { ghost, setGhost } from "/app/js/ghost.js";
import { btn, fill, h, icon } from "/app/js/ui.js";

const typed = document.querySelector(".typed span"), stage = document.getElementById("stage");
const g = ghost({ state: "asleep", size: 118, cls: "big" });
document.querySelector(".seat").append(g);
const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
const wait = (ms) => new Promise((r) => setTimeout(r, ms));
const tool = (app, color, what, time) => h("div.tool", { style: { "--c": color } }, h("div.head", h("span.chipc"), h("span.t", h("b", app), " ", what), h("span.st", time ? time : h("span.spin"))));
const say = (t) => h("div.md", t);

const SCENES = [
  { q: "Is anything on my server down?", steps: [
    ["tool", () => [tool("WebYard", "#4C8DFF", "List sites")], 900],
    ["writing", () => [tool("WebYard", "#4C8DFF", "List sites", "0.1 s"), say("One app is down: Film shelf stopped answering at 14:02. The other three are fine.")], 3200]] },
  { q: "Put a packing list for the weekend in my notes", steps: [
    ["thinking", () => [h("div.think", h("div.head", icon("brain", 14), "Thinking"))], 1100],
    ["approval", () => [h("div.tool.ask", { style: { "--c": "#FFE14D" } }, h("div.q", h("span.chipc"), h("b", "Paperloft"), " wants to run ", h("b", "Create page")), h("dl.args", h("dt", "Title"), h("dd", "Packing list"), h("dt", "Under"), h("dd", "Trips")), h("div.row", btn("Allow", null, "pri sm allow"), btn("Don't", null, "ghosty sm")))], 1900],
    ["writing", () => [tool("Paperloft", "#FFE14D", "Create page", "0.1 s"), say("Done. It's under Trips: nine things, grouped into clothes, camera and papers.")], 3200]] },
  { q: "Cheapest 1 TB drive on my shopping board?", steps: [
    ["tool", () => [tool("SmartShop", "#FFB02E", "List products")], 900],
    ["writing", () => [tool("SmartShop", "#FFB02E", "List products", "0.1 s"), say("The Northwind N2, ₹5,290 at Pixel Depot. The next one is ₹350 more.")], 3200]] },
];
async function play() {
  for (let n = 0; ; n = (n + 1) % SCENES.length) {
    const s = SCENES[n];
    setGhost(g, "asleep"); fill(stage); typed.textContent = "";
    await wait(700);
    setGhost(g, "reading");
    for (const c of s.q) { typed.textContent += c; await wait(26); }
    await wait(350);
    for (const [face, parts, ms] of s.steps) {
      setGhost(g, face); fill(stage, parts());
      await wait(ms);
      const allow = stage.querySelector(".allow");
      if (allow) { allow.classList.add("hit"); await wait(220); }
    }
    while (document.hidden) await wait(500);
  }
}
if (still) { const s = SCENES[0]; typed.textContent = s.q; setGhost(g, "awake"); fill(stage, s.steps.at(-1)[1]()); } else play();
