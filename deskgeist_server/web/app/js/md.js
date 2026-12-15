// Markdown → safe HTML, plus a tiny highlighter and a block cache so a growing answer only redraws its last block.
import { marked } from "../vendor/marked.js";
import DOMPurify from "../vendor/purify.js";
import { copy, h, icon } from "./ui.js";

marked.setOptions({ gfm: true, breaks: true });

// ---- maths written as LaTeX becomes MathML. The library is only fetched when a formula turns up.
const attr = (s) => s.replace(/[&"<>]/g, (c) => ({ "&": "&amp;", '"': "&quot;", "<": "&lt;", ">": "&gt;" }[c]));
const tex = (t) => `<span data-tex="${attr(t.text)}"${t.big ? ' data-big="1"' : ""}></span>`;
marked.use({ extensions: [
  { name: "texblock", level: "block", start: (s) => s.match(/\$\$|\\\[/)?.index, renderer: tex,
    tokenizer(s) { const m = /^(?:\$\$([\s\S]+?)\$\$|\\\[([\s\S]+?)\\\])[ \t]*(?:\n|$)/.exec(s); if (m) return { type: "texblock", raw: m[0], text: (m[1] || m[2]).trim(), big: true }; } },
  { name: "tex", level: "inline", start: (s) => s.match(/\$|\\[([]/)?.index, renderer: tex,
    tokenizer(s) {
      const m = /^\$\$([^$]+?)\$\$|^\\\[([\s\S]+?)\\\]/.exec(s) || /^\\\(([\s\S]+?)\\\)/.exec(s) || /^\$(?![\s\d,.]*\s)([^$\n]*[^$\s\\])\$(?![\d\w])/.exec(s);
      if (m) return { type: "tex", raw: m[0], text: (m[1] || m[2]).trim(), big: m[0].startsWith("$$") || m[0].startsWith("\\[") };
    } },
] });
let temml = null, asked = null;
function maths(root) {
  const todo = root.querySelectorAll("span[data-tex]");
  if (!todo.length) return;
  const draw = () => todo.forEach((el) => { try { temml.render(el.dataset.tex, el, { displayMode: !!el.dataset.big, throwOnError: true }); } catch { el.replaceWith(Object.assign(document.createElement("code"), { textContent: el.dataset.tex })); } });
  if (temml) return draw();
  todo.forEach((el) => { el.textContent = el.dataset.tex; });
  (asked ||= import("../vendor/temml.js")).then((m) => { temml = m.default; draw(); }).catch(() => {});
}

DOMPurify.addHook("afterSanitizeAttributes", (n) => {
  if (n.tagName === "A") { n.setAttribute("target", "_blank"); n.setAttribute("rel", "noopener noreferrer"); }
  if (n.tagName === "IMG" && !/^(data:|\/)/.test(n.getAttribute("src") || "")) {      // a picture from the web would tell its host you read it
    const a = document.createElement("a");
    a.href = n.getAttribute("src") || "#"; a.target = "_blank"; a.rel = "noopener noreferrer"; a.textContent = n.getAttribute("alt") || "picture";
    n.replaceWith(a);
  }
});
const clean = (html) => DOMPurify.sanitize(html, { USE_PROFILES: { html: true }, FORBID_TAGS: ["style", "form", "input", "button", "textarea", "select"], FORBID_ATTR: ["style", "class", "id"], ADD_ATTR: ["data-tex", "data-big"] });

const WORDS = "abstract and as assert async await begin break case catch class const continue debugger def default defer del delete do done echo elif else end enum esac except export extends false fi final finally fn for foreach from fun func function global go if impl implements import in include instanceof interface is lambda let local loop match mod module mut namespace new nil none nonlocal not null or package pass private protected pub public raise readonly ref return self select static struct super switch then this throw trait true try type typeof undefined union unless unsafe until use using val var virtual void volatile when where while with yield SELECT FROM WHERE INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE JOIN LEFT RIGHT INNER ON GROUP BY ORDER LIMIT AND OR NOT NULL AS None True False".split(" ");
const KW = new Set(WORDS);
const esc = (s) => s.replace(/[&<>]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" }[c]));
export function highlight(code, lang = "") {
  const hash = /^(py|python|sh|bash|zsh|shell|ya?ml|toml|rb|ruby|r|dockerfile|makefile|conf|ini|perl)$/i.test(lang), sql = /sql|lua|haskell|hs/i.test(lang);
  const com = hash ? "#[^\\n]*" : sql ? "--[^\\n]*" : "\\/\\/[^\\n]*|\\/\\*[\\s\\S]*?(?:\\*\\/|$)|<!--[\\s\\S]*?(?:-->|$)";
  if (/^(text|txt|plain|md|markdown|)$/i.test(lang)) return esc(code);
  const re = new RegExp(`(${com})|("""[\\s\\S]*?(?:"""|$)|'''[\\s\\S]*?(?:'''|$)|"(?:\\\\.|[^"\\\\\\n])*"?|'(?:\\\\.|[^'\\\\\\n])*'?|\`(?:\\\\.|[^\`\\\\])*\`?)|\\b(0x[\\da-f]+|\\d[\\d_]*(?:\\.\\d+)?(?:e[+-]?\\d+)?)\\b|([A-Za-z_$][\\w$]*)(?=(\\s*\\()?)`, "gi");
  let out = "", at = 0;
  for (const m of code.matchAll(re)) {
    out += esc(code.slice(at, m.index));
    const c = m[1] ? "c" : m[2] ? "s" : m[3] ? "n" : KW.has(m[4]) ? "k" : m[5] ? "f" : "";
    out += c ? `<i class="${c}">${esc(m[0])}</i>` : esc(m[0]);
    at = m.index + m[0].length;
  }
  return out + esc(code.slice(at));
}

function codeBlock(tok) {
  const lang = (tok.lang || "").split(/\s/)[0];
  const code = h("code", { html: highlight(tok.text, lang) });
  const b = h("button", { type: "button", title: "Copy the code", onclick: async () => {
    if (await copy(tok.text, null)) { b.replaceChildren(icon("check", 14), "Copied"); setTimeout(() => b.replaceChildren(icon("copy", 14), "Copy"), 1500); }
  } }, icon("copy", 14), "Copy");
  return h("div.code", h("div.bar", h("span", lang || "text"), b), h("pre", { tabindex: "0" }, code));
}
function block(tok, links) {
  if (tok.type === "code") return codeBlock(tok);
  const list = [tok]; list.links = links;
  const el = h("div.blk", { html: clean(marked.parser(list)) });
  for (const t of el.querySelectorAll("table")) { const w = h("div.scroll"); t.replaceWith(w); w.append(t); }
  maths(el);
  for (const p of el.querySelectorAll("pre > code")) p.closest("pre").classList.add("plain");
  return el;
}

/** Draw Markdown into `root`, reusing the blocks that haven't changed since last time. */
export function paint(root, text) {
  const toks = marked.lexer(text || "").filter((t) => t.type !== "space" && t.type !== "def");
  const old = root._blocks || [], now = [];
  const links = toks.links || {};
  toks.forEach((t, i) => {
    const key = t.type + "\0" + t.raw;
    if (old[i]?.key === key) { now.push(old[i]); return; }
    const el = block(t, links);
    if (old[i]) old[i].el.replaceWith(el); else root.append(el);
    now.push({ key, el });
  });
  for (const o of old.slice(now.length)) o.el.remove();
  root._blocks = now;
}
