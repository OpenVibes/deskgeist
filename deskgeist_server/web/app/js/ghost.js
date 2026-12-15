// The ghost under the desk. Its face says what the model is doing; its tint says which model it is.
// States: asleep, waking, reading, thinking, writing, tool, approval, awake, error.

const BODY = "M50 12 C32 12 20 25 20 43 L20 79 C20 86 27 88 31 83 C35 78 40 79 43 84 C47 90 54 90 58 84 C61 79.5 65 79 69 82.5 C75 88 86 88 91 79 C92.5 76 89.5 74.5 87 76 C83 78 80 75 80 69 L80 43 C80 25 68 12 50 12 Z";
const NS = "http://www.w3.org/2000/svg";

export function ghost({ state = "awake", tint, size = 28, cls = "" } = {}) {
  const s = document.createElementNS(NS, "svg");
  s.setAttribute("viewBox", "10 4 90 92");
  s.setAttribute("width", size); s.setAttribute("height", size);
  s.setAttribute("class", "ghost " + cls);
  s.setAttribute("aria-hidden", "true");
  s.innerHTML = `<g class="g-all"><path class="g-body" d="${BODY}"/>
    <g class="g-look"><g class="g-open"><ellipse cx="40" cy="43" rx="5.4" ry="7.6"/><ellipse cx="60" cy="43" rx="5.4" ry="7.6"/></g>
    <g class="g-shut"><path d="M34 44q6 5.500 12 0M54 44q6 5.500 12 0"/></g><g class="g-flat"><path d="M35 44h10M55 44h10"/></g></g></g>`.replace(/5\.500/g, "5.5");
  setGhost(s, state, tint);
  return s;
}
export function setGhost(el, state, tint) {
  if (state) el.dataset.state = state;
  if (tint !== undefined) el.style.setProperty("--tint", tint || "#F1E9D6");
  return el;
}
/** A run's state → the face for it. */
export const FACE = { queued: "awake", loading: "waking", reading: "reading", thinking: "thinking", writing: "writing", tool: "tool", approval: "approval", done: "awake", error: "error" };
