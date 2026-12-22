/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

/**
 * Guards the control-border token (Feature #80673, shell dark phase 2, PR19b). Control edges (inputs,
 * selects, field-group buttons, switch tracks, the shelf swatch ring, the month/year select) take
 * #888379 in the light shell and #7E7984 in the dark shell, 3:1 or better on the shell's surfaces.
 * Dashboard content, themed pages, the light classic look, the embed builds and the layout pane
 * resolve exactly as before.
 *
 * The mechanism: the shell state rule sets --inet-input-border-color from the new palette token and
 * three private tokens: --inet-control-edge-color (the control edge), --inet-control-edge-inner (the
 * divider, for the swatch inside a colour trigger, which keeps today's value) and
 * --inet-control-edge-on-fill (the muted text colour, for a control on a tinted fill where the edge
 * fails). Every scope that keeps today's value resets the three to `initial`, and every moved reader
 * keeps its selector and reads var(--private-token, <its old value>), so where the token is off it
 * falls back to exactly what it drew before.
 *
 * The cases below run a small cascade resolver over the compiled CSS (global.scss, a fake theme, and
 * each changed component through Angular's encapsulation), for a DOM path. It orders declarations by
 * importance, specificity and order, resolves var() where the custom property is declared, takes
 * `inherit`, and treats `initial` on a custom property as the guaranteed-invalid value.
 * Rules inside @supports apply (the resolver stands for a current browser). Rules inside @media are
 * skipped: none of the global, component or CKEditor rules that set a property these cases read sits in
 * an @media block (the token rules, the moved readers and their state rules are all top level), so a
 * fixed viewport would add nothing; the embed and Chromium sweeps of the review agree on every cell.
 * A selector jsdom can't parse fails the case that reads it, so no cell passes by a silent no-match.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "fs";
import { JSDOM } from "jsdom";
import { tmpdir } from "os";
import { dirname, join } from "path";
import postcss from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const app = join(src, "app");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// a stylesheet compiled, without comments. Compiled by the sass command line in a node child process
// (sass's JS API refuses to compile in jsdom).
const compileScss = (scssPath: string, loadPaths: string[] = [web, join(web, "node_modules")]): string =>
   execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      ...loadPaths.map(p => `--load-path=${p}`),
      "--no-source-map",
      "--quiet",
      scssPath,
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

// a stylesheet through cssnano, as gulp's postcss step runs it. Also in a node child process: cssnano looks
// for its config from process.cwd(), which the unit-test runner's browser-like environment doesn't have.
const NANO = `
   const css = require("node:fs").readFileSync(0, "utf-8");
   require("postcss")([require("cssnano")()]).process(css, { from: undefined })
      .then(r => process.stdout.write(r.css))
      .catch(e => { console.error(e); process.exitCode = 1; });`;
const minify = (css: string): string =>
   execFileSync(execPath, ["-e", NANO], { cwd: web, input: css, encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 });

// ---------------------------------------------------------------------------------------------------
// selectors

// the parts of a selector at paren depth 0, split where `test` says
const splitTop = (s: string, test: (c: string) => boolean): string[] => {
   const out: string[] = [];
   let depth = 0;
   let cur = "";

   for(let i = 0; i < s.length; i++) {
      const c = s[i];

      if(c === "\\") {
         cur += c + (s[i + 1] ?? "");
         i++;
         continue;
      }

      if(c === "(" || c === "[") {
         depth++;
      }
      else if(c === ")" || c === "]") {
         depth--;
      }

      if(depth === 0 && test(c)) {
         out.push(cur);
         cur = "";
      }
      else {
         cur += c;
      }
   }

   out.push(cur);
   return out;
};

// the content of the parenthesis that opens at s[open]
const parenAt = (s: string, open: number): string => {
   let depth = 0;

   for(let i = open; i < s.length; i++) {
      if(s[i] === "(") {
         depth++;
      }
      else if(s[i] === ")" && --depth === 0) {
         return s.slice(open + 1, i);
      }
   }

   return s.slice(open + 1);
};

type Spec = [number, number, number];
const add = (a: Spec, b: Spec): Spec => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
const cmp = (a: Spec, b: Spec): number => a[0] - b[0] || a[1] - b[1] || a[2] - b[2];
const maxOf = (list: Spec[]): Spec => list.reduce((m, s) => cmp(s, m) > 0 ? s : m, [0, 0, 0] as Spec);
const LEGACY_PSEUDO_ELEMENTS = ["before", "after", "first-line", "first-letter"];

// Selectors Level 4 specificity: :where() adds nothing; :is(), :not() and :has() add their most
// specific argument; pseudo-elements and types count in the last place
const specificity = (selector: string): Spec => {
   let total: Spec = [0, 0, 0];
   let i = 0;
   const s = selector.trim();
   const ident = (from: number): number => {
      let j = from;

      while(j < s.length && /[\w-]|\\/.test(s[j])) {
         j += s[j] === "\\" ? 2 : 1;
      }

      return j;
   };

   while(i < s.length) {
      const c = s[i];

      if(c === "#") {
         total = add(total, [1, 0, 0]);
         i = ident(i + 1);
      }
      else if(c === ".") {
         total = add(total, [0, 1, 0]);
         i = ident(i + 1);
      }
      else if(c === "[") {
         total = add(total, [0, 1, 0]);
         i = s.indexOf("]", i) + 1;
      }
      else if(c === ":" && s[i + 1] === ":") {
         total = add(total, [0, 0, 1]);
         i = ident(i + 2);

         if(s[i] === "(") {
            i += parenAt(s, i).length + 2;
         }
      }
      else if(c === ":") {
         const end = ident(i + 1);
         const name = s.slice(i + 1, end).toLowerCase();
         i = end;

         if(s[i] === "(") {
            const args = parenAt(s, i);
            i += args.length + 2;

            if(name === "where") {
               continue;
            }

            if(["is", "not", "has", "matches", "-webkit-any", "-moz-any"].includes(name)) {
               total = add(total, maxOf(splitTop(args, ch => ch === ",")
                  .map(a => specificity(a.replace(/^\s*[>+~]/, "")))));
               continue;
            }

            total = add(total, [0, 1, 0]);
         }
         else {
            total = add(total, LEGACY_PSEUDO_ELEMENTS.includes(name) ? [0, 0, 1] : [0, 1, 0]);
         }
      }
      else if(/[a-zA-Z_-]/.test(c)) {
         total = add(total, [0, 0, 1]);
         i = ident(i);
      }
      else {
         i++;
      }
   }

   return total;
};

// a selector split into the element part and its pseudo-element (::after, or legacy :after)
const splitPseudo = (selector: string): [string, string] => {
   let depth = 0;

   for(let i = 0; i < selector.length; i++) {
      if(selector[i] === "(") {
         depth++;
      }
      else if(selector[i] === ")") {
         depth--;
      }
      else if(depth === 0 && selector[i] === ":" && selector[i + 1] === ":") {
         return [selector.slice(0, i), selector.slice(i).replace(/^::/, "::")];
      }
   }

   const legacy = selector.match(/(?<!:):(before|after)$/);
   return legacy ? [selector.slice(0, legacy.index), "::" + legacy[1]] : [selector, ""];
};

// user-action states are fixture attributes, so a fixture element can be hovered or focused
const STATES: [RegExp, string][] = [
   [/:hover(?![\w-])/g, "[data-s-hover]"],
   [/:focus-visible(?![\w-])/g, "[data-s-focus-visible]"],
   [/:focus-within(?![\w-])/g, "[data-s-focus-within]"],
   [/:focus(?![\w-])/g, "[data-s-focus]"],
   [/:active(?![\w-])/g, "[data-s-active]"],
];
const forMatching = (selector: string): string => STATES.reduce((s, [re, to]) => s.replace(re, to), selector);

// the class or the type that the selector's subject must have, to skip most selectors cheaply
const subjectKey = (selector: string): { cls?: string, tag?: string } => {
   const compounds = splitTop(selector.trim(), c => c === " " || c === ">" || c === "+" || c === "~")
      .filter(p => p.trim());
   const last = (compounds[compounds.length - 1] || "").trim();
   const top = splitTop(last, c => c === ":").shift() || "";
   const cls = top.match(/\.((?:[\w-]|\\.)+)/);

   if(cls && !cls[1].includes("\\")) {
      return { cls: cls[1] };
   }

   const tag = top.match(/^([a-zA-Z][\w-]*)/);
   return tag ? { tag: tag[1].toLowerCase() } : {};
};

// ---------------------------------------------------------------------------------------------------
// the cascade

interface Decl {
   prop: string;
   value: string;
   important: boolean;
   selector: string;
   match: string;
   pseudo: string;
   spec: Spec;
   order: number;
   key: { cls?: string, tag?: string };
}

interface Rule {
   selector: string;
   body: string;
}

// @supports blocks apply (the resolver stands for a current browser); @media and other at-rules don't
const isLive = (node: postcss.Node): boolean => {
   for(let p = node.parent; p && p.type !== "root"; p = p.parent) {
      if(p.type === "atrule" && (p as postcss.AtRule).name !== "supports") {
         return false;
      }
   }

   return true;
};

const declsOf = (css: string, base: number): Decl[] => {
   const out: Decl[] = [];
   let order = base;

   postcss.parse(css).walkRules(rule => {
      if(!isLive(rule)) {
         return;
      }

      const selectors = rule.selectors.map(s => s.replace(/\s+/g, " ").trim());

      rule.each(node => {
         if(node.type !== "decl") {
            return;
         }

         order++;

         for(const selector of selectors) {
            const [element, pseudo] = splitPseudo(selector);
            out.push({
               prop: node.prop.startsWith("--") ? node.prop : node.prop.toLowerCase(),
               value: node.value,
               important: node.important,
               selector,
               match: forMatching(element) || "*",
               pseudo,
               spec: specificity(selector),
               order,
               key: subjectKey(element),
            });
         }
      });
   });

   return out;
};

// the innermost rules of flat CSS, as (selector, declarations) in source order, whitespace collapsed
const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selector: m[1].replace(/\s+/g, " ").trim(),
   body: m[2].replace(/\s+/g, " ").trim(),
}));

class Cascade {
   readonly byProp = new Map<string, Decl[]>();

   constructor(sheets: string[]) {
      sheets.forEach((css, i) => {
         for(const d of declsOf(css, i * 10_000_000)) {
            const list = this.byProp.get(d.prop) || [];
            list.push(d);
            this.byProp.set(d.prop, list);
         }
      });
   }
}

const INVALID = undefined;
type Value = string | undefined;
const BORDER_TOP = ["border", "border-top", "border-color", "border-top-color"];
const LINE_STYLES = ["none", "hidden", "dotted", "dashed", "solid", "double", "groove", "ridge", "inset", "outset"];

const hexUpper = (v: string): string => v.replace(/\s+/g, " ").trim()
   .replace(/#[0-9a-fA-F]{3,8}\b/g, m => m.toUpperCase());

class Page {
   readonly doc: Document;
   private readonly memo = new Map<Element, Map<string, Value>>();
   private readonly matched = new Map<Decl, Map<Element, boolean>>();

   constructor(private readonly cascade: Cascade, html: string) {
      this.doc = new JSDOM(html).window.document;
   }

   el(id: string): Element {
      const found = this.doc.getElementById(id);
      expect(found, `fixture #${id}`).not.toBeNull();
      return found;
   }

   private matches(el: Element, d: Decl): boolean {
      if(d.key.cls && !el.classList.contains(d.key.cls) || d.key.tag && el.localName !== d.key.tag) {
         return false;
      }

      let cache = this.matched.get(d);

      if(!cache) {
         cache = new Map();
         this.matched.set(d, cache);
      }

      if(!cache.has(el)) {
         let ok: boolean;

         try {
            ok = el.matches(d.match);
         }
         catch(e) {
            // a selector that sets a property a case reads must be matched, never skipped
            throw new Error(`jsdom can't match ${d.selector} (sets ${d.prop}): ${e}`, { cause: e });
         }

         cache.set(el, ok);
      }

      return cache.get(el);
   }

   // the declaration that wins for any of `props` on the element (or its pseudo-element)
   winner(el: Element, props: string[], pseudo = ""): Decl | undefined {
      let best: Decl;

      for(const prop of props) {
         for(const d of this.cascade.byProp.get(prop) || []) {
            if(d.pseudo !== pseudo || !this.matches(el, d)) {
               continue;
            }

            if(!best || (d.important ? 1 : 0) - (best.important ? 1 : 0) > 0 ||
               d.important === best.important && (cmp(d.spec, best.spec) > 0 ||
               cmp(d.spec, best.spec) === 0 && d.order > best.order))
            {
               best = d;
            }
         }
      }

      return best;
   }

   // a custom property's computed value; undefined is the guaranteed-invalid value
   custom(el: Element, name: string): Value {
      let memo = this.memo.get(el);

      if(!memo) {
         memo = new Map();
         this.memo.set(el, memo);
      }

      if(memo.has(name)) {
         return memo.get(name);
      }

      memo.set(name, INVALID); // a cycle resolves to the guaranteed-invalid value
      const parent = el.parentElement;
      const w = this.winner(el, [name]);
      let v: Value;

      if(!w) {
         v = parent ? this.custom(parent, name) : INVALID;
      }
      else {
         const raw = w.value.trim();

         if(raw === "initial") {
            v = INVALID;
         }
         else if(raw === "inherit" || raw === "unset") {
            v = parent ? this.custom(parent, name) : INVALID;
         }
         else {
            v = this.subst(raw, el);
         }
      }

      memo.set(name, v);
      return v;
   }

   // var() substituted with the element's custom properties; undefined when invalid at computed time
   subst(value: string, el: Element): Value {
      let out = "";
      let i = 0;

      for(;;) {
         const j = value.indexOf("var(", i);

         if(j < 0) {
            return hexUpper(out + value.slice(i));
         }

         if(j > 0 && /[\w-]/.test(value[j - 1])) {
            out += value.slice(i, j + 4);
            i = j + 4;
            continue;
         }

         const inner = parenAt(value, j + 3);
         const comma = splitTop(inner, c => c === ",");
         const name = comma[0].trim();
         let r = this.custom(el, name);

         if(r === INVALID) {
            if(comma.length < 2) {
               return INVALID;
            }

            r = this.subst(inner.slice(comma[0].length + 1).trim(), el);

            if(r === INVALID) {
               return INVALID;
            }
         }

         out += value.slice(i, j) + r;
         i = j + 4 + inner.length + 1;
      }
   }

   // a property's value after var() substitution (no inheritance: the properties read here don't)
   value(el: Element, prop: string, pseudo = ""): Value {
      const w = this.winner(el, [prop], pseudo);
      return w ? this.subst(w.value, el) : INVALID;
   }

   // the computed top border colour
   border(el: Element, pseudo = ""): string {
      const w = this.winner(el, BORDER_TOP, pseudo);

      if(!w) {
         return "currentcolor";
      }

      const v = this.subst(w.value, el);

      if(v === INVALID || v === "initial" || v === "unset") {
         return "currentcolor";
      }

      const tokens = splitTop(v, c => c === " ").filter(Boolean);

      if(w.prop === "border-color" || w.prop === "border-top-color") {
         return tokens[0];
      }

      const color = tokens.filter(t => !LINE_STYLES.includes(t) && !/^-?[\d.]+(px|em|rem|%)?$/.test(t) &&
         !["thin", "medium", "thick"].includes(t));
      return color.length ? color.join(" ") : "currentcolor";
   }

   shadow(el: Element, pseudo = ""): Value {
      return this.value(el, "box-shadow", pseudo);
   }
}

// ---------------------------------------------------------------------------------------------------
// fixtures

interface Scope {
   html: string;
   body: string;
   theme?: string;
}

const THEME_OWN = ":root { --inet-input-border-color: red; }";
const THEME_DIVIDER = ":root { --inet-default-border-color: blue; }";
const THEME_NEITHER = ":root { --inet-primary-color: rgb(1, 2, 3); }";

const SCOPES = {
   L: { html: "", body: "viz-shell" },
   D: { html: "shell-dark", body: "viz-shell" },
   LC: { html: "", body: "viz-classic" },
   DC: { html: "shell-dark", body: "viz-classic" },
   T1L: { html: "custom-theme", body: "viz-shell", theme: THEME_OWN },
   T2L: { html: "custom-theme", body: "viz-shell", theme: THEME_DIVIDER },
   T3L: { html: "custom-theme", body: "viz-shell", theme: THEME_NEITHER },
   T1D: { html: "shell-dark custom-theme", body: "viz-shell", theme: THEME_OWN },
   T2D: { html: "shell-dark custom-theme", body: "viz-shell", theme: THEME_DIVIDER },
   T3D: { html: "shell-dark custom-theme", body: "viz-shell", theme: THEME_NEITHER },
} satisfies Record<string, Scope>;
type ScopeKey = keyof typeof SCOPES;
const THEMED: ScopeKey[] = ["T1L", "T2L", "T3L", "T1D", "T2D", "T3D"];

// the changed components, each with the id its encapsulated rules carry
const COMPONENTS = {
   c1: join(app, "binding", "editor", "chart", "aesthetic", "color-cell.component.scss"),
   c2: join(app, "composer", "gui", "ws", "editor", "ws-details-table-data.component.scss"),
   c3: join(app, "portal", "data", "data-datasource-browser", "datasources-database", "database-physical-model",
      "logical-model", "attribute-editor", "auto-drill-dialog", "select-worksheet-dialog.component.scss"),
   c4: join(app, "binding", "editor", "chart", "aesthetic", "text-layout-designer.component.scss"),
   c5: join(app, "binding", "editor", "chart", "field", "calculate-pane.component.scss"),
   c6: join(app, "widget", "color-picker", "color-picker.component.scss"),
   c7: join(app, "widget", "color-picker", "gradient-color-picker.component.scss"),
   c8: join(app, "widget", "color-picker", "cp-color-pane.component.scss"),
};

const host = (tag: string, c: string, inner: string): string =>
   `<${tag} _nghost-${c}>${inner.replace(/<(\w[\w-]*)(?=[\s>])/g, `<$1 _ngcontent-${c}`)}</${tag}>`;

const states = (p: string, id: string, html: (id: string, attrs: string) => string): string =>
   html(`${p}${id}`, "") +
   html(`${p}${id}-hover`, "data-s-hover") +
   html(`${p}${id}-active`, "data-s-active") +
   html(`${p}${id}-focus`, "data-s-focus data-s-focus-visible");

// every control the cases read, with ids prefixed by `p` so the kit can be placed in several scopes
const kit = (p: string): string => `
   <input class="form-control" id="${p}input">
   <input class="form-control is-invalid" id="${p}input-invalid">
   <select class="form-select" id="${p}select"></select>
   <select class="form-select" id="${p}select-focus" data-s-focus></select>
   <select class="form-select is-invalid" id="${p}select-invalid"></select>
   <div class="form-switch"><input type="checkbox" class="form-check-input" id="${p}switch"></div>
   <div class="form-switch"><input type="checkbox" class="form-check-input" id="${p}switch-focus" data-s-focus></div>
   <div class="form-switch"><input type="checkbox" class="form-check-input" id="${p}switch-on" checked></div>
   <ngb-datepicker-navigation-select class="ngb-dp-navigation-select">
      <select class="form-select" id="${p}my"></select><select class="form-select" id="${p}my-focus" data-s-focus></select>
   </ngb-datepicker-navigation-select>
   ${states(p, "lone-default", (id, a) => `<button class="btn btn-default" id="${id}" ${a}></button>`)}
   ${states(p, "btnfc", (id, a) => `<button class="btn form-control" id="${id}" ${a}></button>`)}
   <button class="btn form-control selected" id="${p}btnfc-selected"></button>

   <!-- field groups: share-link-dialog:27-30 (A), data-auto-drill-dialog:162-168 (B) -->
   <div class="input-group">
      <input type="text" class="form-control" readonly>
      ${states(p, "A-sec", (id, a) => `<button class="btn btn-secondary" id="${id}" ${a}></button>`)}
      ${states(p, "A-def", (id, a) => `<button class="btn btn-default" id="${id}" ${a}></button>`)}
      <button class="btn btn-secondary" id="${p}A-sec-disabled" disabled></button>
      <button class="btn btn-default" id="${p}A-def-disabled" disabled></button>
      ${states(p, "A-plain", (id, a) => `<button class="btn" id="${id}" ${a}></button>`)}
      ${states(p, "A-outline", (id, a) => `<button class="btn btn-outline-secondary" id="${id}" ${a}></button>`)}
      ${states(p, "A-light", (id, a) => `<button class="btn btn-light" id="${id}" ${a}></button>`)}
      <button class="input-group-btn-addon btn icon-hover-bg" id="${p}A-addon"></button>
   </div>
   <div class="input-group">
      <div class="form-floating"><input type="text" class="form-control" disabled><label>W</label></div>
      ${states(p, "B-sec", (id, a) => `<button class="btn btn-secondary" id="${id}" ${a}></button>`)}
   </div>
   <!-- calculate-pane:20-28 (C) -->
   <div class="form-floating"><div class="input-group">
      <custom-select class="calc-combo"><div class="form-control custom-select-trigger"></div></custom-select>
      ${states(p, "C-def", (id, a) => `<button class="btn btn-default calc-toggle" id="${id}" ${a}></button>`)}
   </div></div>
   <!-- presenter-property-dialog:99-103 (D) -->
   <div class="input-group">
      <input type="text" class="form-control" disabled>
      <span class="input-group-btn">${states(p, "D-def", (id, a) => `<button class="btn btn-default" id="${id}" ${a}></button>`)}</span>
   </div>
   <!-- tabular-tags-editor:24-43 (E), a custom-select from the template outlet, then searching -->
   <div class="input-group">
      <custom-select><div class="form-control custom-select-trigger"></div></custom-select>
      <span class="input-group-btn"><button class="btn btn-default" id="${p}E1-def"></button></span>
   </div>
   <div class="input-group">
      <div class="dropdown tags-search-dropdown"><input type="text" class="form-control tags-search-input"></div>
      <span class="input-group-btn"><button class="btn btn-default active" id="${p}E2-def"></button></span>
   </div>
   <!-- format-presenter-pane:31-35 (F), classic only -->
   <div class="input-group w-100">
      <tree-dropdown><div class="form-control"></div></tree-dropdown>
      <button class="btn btn-default format-control" id="${p}F-def"></button>
   </div>
   <div class="input-group">
      <select class="form-select"></select>
      <button class="btn btn-secondary" id="${p}G-sec"></button>
   </div>
   <!-- no field, a field deeper than the covered paths, and apply-button's two buttons -->
   <div class="input-group">
      ${states(p, "N-sec", (id, a) => `<button class="btn btn-secondary" id="${id}" ${a}></button>`)}
      ${states(p, "N-def", (id, a) => `<button class="btn btn-default" id="${id}" ${a}></button>`)}
   </div>
   <div class="input-group">
      <div><div><input class="form-control"></div></div><button class="btn btn-secondary" id="${p}Deep-sec"></button>
   </div>
   <!-- apply-button:18-28 in a slide-out, a split button with no field, enabled and disabled; and
        tabular-file-editor:18-21, the same add-on classes beside a field -->
   ${["", "-disabled"].map(s => `
   <div class="input-group">
      <button type="button" class="btn btn-default input-group-btn" id="${p}apply${s}" ${s.slice(1)}></button>
      <button type="button" class="btn btn-default input-group-btn-addon" id="${p}collapse${s}" ${s.slice(1)}></button>
   </div>
   <div class="input-group">
      <input type="text" class="form-control folder-input">
      <button type="button" class="btn btn-default input-group-btn-addon" id="${p}browse${s}" ${s.slice(1)}></button>
   </div>`).join("")}

   <!-- the components -->
   ${host("color-cell", "c1", `<div><div class="visual-cell color-cell__surface color-cell__ring" id="${p}ring"></div></div>`)}
   ${host("color-cell", "c1", `<div><div class="color-cell__mixed" id="${p}mixed"></div></div>`)}
   <div class="field-icon" data-s-hover>
      ${host("color-cell", "c1", `<div><div class="visual-cell color-cell__ring" id="${p}ring-tile-hover"></div></div>`)}
      ${host("color-cell", "c1", `<div><div class="color-cell__mixed" id="${p}mixed-tile-hover"></div></div>`)}
   </div>
   ${host("ws-details-table-data", "c2", `<div class="edit-header-input-container"><input class="edit-header-input ws-details-table-data__header-input" id="${p}wsh"></div>`)}
   ${host("select-worksheet-dialog", "c3", `<div class="field-combo">` +
      `<div class="field-combo-toggle custom-select-trigger form-floating form-control no-caret" id="${p}sw"></div>` +
      `<div class="field-combo-toggle custom-select-trigger form-floating form-control no-caret" id="${p}sw-focus" data-s-focus data-s-focus-within></div>` +
      `<div class="field-combo-toggle custom-select-trigger form-floating form-control no-caret field-combo-toggle--open" id="${p}sw-open"></div>` +
      `</div>`)}
   ${host("text-layout-designer", "c4", `<div class="spacing-item"><input class="spacing-amount-input" id="${p}sp">` +
      `<input class="spacing-amount-input" id="${p}sp-focus" data-s-focus></div>`)}
   ${host("calculate-pane", "c5", `<div class="calc-section" id="${p}calc"><input class="form-control" id="${p}calc-input">` +
      `<input class="form-control" id="${p}calc-input-focus" data-s-focus></div>`)}
   ${host("color-picker", "c6", `<div class="color-picker input-group"><span class="input-group-btn">` +
      `<button class="btn form-control dropdown-toggle input-group-addon-action no-caret color-picker__trigger" id="${p}cp-trigger">` +
      `<span class="color-picker-swatch color-picker__swatch" id="${p}cp-swatch"></span></button></span></div>`)}
   ${host("gradient-color-picker", "c7", `<div class="color-picker input-group"><span class="input-group-btn">` +
      `<button class="btn form-control dropdown-toggle input-group-addon-action no-caret color-picker__trigger" id="${p}gcp-trigger">` +
      `<span class="color-picker-swatch color-picker__swatch" id="${p}gcp-swatch"></span></button></span></div>`)}
   ${host("cp-color-pane", "c8", `<div class="color-picker-palette color-picker-palette--framed">` +
      `<div class="color-picker-swatch color-picker-palette__swatch" id="${p}hair"></div>` +
      `<div class="color-picker-swatch color-picker-palette__swatch color-picker-selected bd-selected" id="${p}hair-current"></div>` +
      `<div class="color-picker-swatch color-picker-palette__swatch" id="${p}hair-focus" data-s-focus-visible></div>` +
      `</div>`)}

   <!-- CKEditor 5 in ckeditor-wrapper -->
   <ckeditor-wrapper><div class="ck ck-reset ck-editor ck-rounded-corners">
      <div class="ck ck-editor__top ck-reset_all"><div class="ck ck-sticky-panel"><div class="ck-sticky-panel__content" id="${p}ck-frame">
         <div class="ck ck-toolbar ck-toolbar_grouping"></div></div></div></div>
      <div class="ck ck-editor__main">
         <div class="ck-blurred ck ck-content ck-editor__editable ck-rounded-corners ck-editor__editable_inline" id="${p}ck-area"></div>
         <div class="ck-focused ck ck-content ck-editor__editable ck-rounded-corners ck-editor__editable_inline" id="${p}ck-area-focus"></div>
      </div>
   </div></ckeditor-wrapper>

   <!-- rows (R1: F4, F4b) -->
   <alias-pane><table class="table table-layout-fixed table-bordered table-sm"><tbody>
      <tr class="selected"><td><input class="form-control alias-pane-input" readonly id="${p}alias-label"></td>
         <td><input class="form-control alias-pane-input" id="${p}alias-value"></td>
         <td><input class="form-control alias-pane-input" id="${p}alias-focus" data-s-focus></td>
         <td><input class="form-control alias-pane-input is-invalid" id="${p}alias-invalid"></td>
         <td><input class="form-control alias-pane-input" readonly id="${p}alias-ro-focus" data-s-focus></td></tr>
      <tr><td><input class="form-control alias-pane-input" id="${p}alias-rest"></td></tr>
      <tr data-s-hover><td><input class="form-control alias-pane-input" id="${p}alias-hover"></td></tr>
   </tbody></table></alias-pane>
   <variable-list-editor><table class="table table-sm table-hover"><tbody>
      <tr class="selected"><td><input type="text" class="form-control" id="${p}var-selected"></td></tr>
      <tr data-s-hover><td><input type="text" class="form-control" id="${p}var-hover"></td>
         <td><input type="text" class="form-control" readonly id="${p}var-hover-ro"></td></tr>
      <tr><td><input type="text" class="form-control" id="${p}var-rest"></td></tr>
   </tbody></table></variable-list-editor>
   <embedded-email-pane><table class="table table-hover table-sm table-bordered user-email-table"><tbody>
      <tr class="selected"><td><input class="form-control form-control-sm" id="${p}mail-selected"></td></tr>
      <tr data-s-hover><td><input class="form-control form-control-sm" id="${p}mail-hover"></td></tr>
   </tbody></table></embedded-email-pane>
   <!-- a bordered input in a selected row elsewhere keeps the input token -->
   <table class="table"><tbody><tr class="selected"><td><input class="form-control" id="${p}other-row"></td></tr></tbody></table>
`;

const datepicker = (id: string, cls: string): string =>
   `<div class="dropdown-datepicker ${cls}" id="${id}"><ngb-datepicker><ngb-datepicker-navigation>` +
   `<ngb-datepicker-navigation-select class="ngb-dp-navigation-select"><select class="form-select" id="${id}-my"></select>` +
   `</ngb-datepicker-navigation-select></ngb-datepicker-navigation></ngb-datepicker></div>`;

const MARKUP = `
   <div id="chrome">${kit("")}</div>
   <div class="viewer-root" id="content">${kit("c-")}
      <div class="viz-modern viz-dark" id="content-marked">${kit("cm-")}</div>
      ${datepicker("dp-in-content", "viz-modern")}
   </div>
   <div class="vs-annotation__tooltip" id="tooltip"></div>
   <div class="vs-combo-box__list viz-modern" id="combo"></div>
   <div class="vs-combo-box__list viz-modern viz-dark" id="combo-dark"></div>
   ${datepicker("dp", "viz-modern")}
   ${datepicker("dp-dark", "viz-modern viz-dark")}
   <table-style-preview-pane><div class="table-container" id="preview"><input class="form-control" id="preview-input"></div></table-style-preview-pane>
   <div class="fixed-dropdown"><div class="dropdown-pane" id="popup"><input class="form-control" id="popup-input"></div></div>
   <div class="layout-pane"><div class="object-container viz-modern" id="layout">
      <input class="form-control" id="layout-input"><div class="vs-combo-box-trigger" id="layout-combo"></div></div></div>
`;

// a standards-mode page around fixed fixture markup
const pageHtml = (body: string): string => `<!doctype html><html><head></head><body>${body}</body></html>`;

// the scope's classes are set through the DOM, not written into the markup
const documentFor = (scope: Scope): string => {
   const dom = new JSDOM(pageHtml(MARKUP));
   const doc = dom.window.document;
   doc.documentElement.className = scope.html;
   doc.body.className = scope.body;
   return dom.serialize();
};

// the custom elements of the elements bundle: elements.scss's host rule, gulp/elements.js's ELEMENT_TAGS
const ELEMENT_TAGS = [
   "inetsoft-chart", "inetsoft-crosstab", "inetsoft-table",
   "inetsoft-gauge", "inetsoft-text", "inetsoft-image"
];

// expected values per scope; a missing key is not checked
type Cells = Partial<Record<ScopeKey, string | null>>;
const NONE = null; // the guaranteed-invalid value: unset or initial

// the light and dark control edges and fallbacks
const EDGE_L = "#808489";   // gated light shell (#84908); Classic/content keep EDGE_L_WARM
const EDGE_D = "#7E7984";
const ON_FILL_L = "#5A5E63";
const ON_FILL_D = "#ADA8B4";
const DIV_L = "#D9D5CC";   // Classic and content hairline
const DIV_CL = "#E2E5EA";  // gated light-shell hairline (#84908)
const DIV_D = "#49454F";
const DIV_C = "#E0E0E0";
const STRONG_L = "#C8C2B7";
const STRONG_D = "#5E5A66";
const MY = "#C8C2B7";
const CK = "#CCCED1";
const PRIMARY = "#D97A1A";
// the dark shell's 1px focus ring (_shell-dark.scss)
const HAIR_FOCUS_D = "0 0 0 1px #F0A75A";

// a border-colour expectation row for every themed scope
const themedAs = (light: [string, string, string], dark: [string, string, string]): Cells =>
   ({ T1L: light[0], T2L: light[1], T3L: light[2], T1D: dark[0], T2D: dark[1], T3D: dark[2] });
const DIVIDER_THEMED = themedAs([DIV_L, "blue", DIV_L], [DIV_D, "blue", DIV_D]);
const CLEAR_THEMED = themedAs(["transparent", "transparent", "transparent"], ["transparent", "transparent", "transparent"]);
const INPUT_THEMED = themedAs(["red", "blue", DIV_L], ["red", "blue", DIV_D]);
const NONE_THEMED: Cells = { T1L: NONE, T2L: NONE, T3L: NONE, T1D: NONE, T2D: NONE, T3D: NONE };

const ratio = (a: string, b: string): number => {
   const lum = (hex: string): number => {
      const [r, g, bl] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
         .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
      return 0.2126 * r + 0.7152 * g + 0.0722 * bl;
   };
   const [hi, lo] = [lum(a), lum(b)].sort((x, y) => y - x);
   return (hi + 0.05) / (lo + 0.05);
};

// ---------------------------------------------------------------------------------------------------

describe("the control-border token in both shells (PR19b)", () => {
   let globalCss: string;
   let ckeditorCss: string;
   const componentCss: Record<string, string> = {};
   const pages = new Map<string, Page>();
   let viewerCss: string;
   let elementsCss: string;
   let viewerNano: string;
   let elementsNano: string;

   // index.html's order: global.css, the theme, then Angular's styles bundle (CKEditor's sheet,
   // styles.scss) and the component styles
   const sheetsFor = (scope: Scope): string[] =>
      [globalCss, scope.theme || "", ckeditorCss, ...Object.values(componentCss)];

   const cascades = new Map<string, Cascade>();
   const page = (key: ScopeKey): Page => {
      if(!pages.has(key)) {
         const scope: Scope = SCOPES[key];
         const theme = scope.theme || "";

         if(!cascades.has(theme)) {
            cascades.set(theme, new Cascade(sheetsFor(scope)));
         }

         pages.set(key, new Page(cascades.get(theme), documentFor(scope)));
      }

      return pages.get(key);
   };

   // checks every listed scope, collecting all mismatches so one run shows them together
   const check = (what: string, read: (p: Page) => string | undefined, cells: Cells): string[] =>
      (Object.keys(cells) as ScopeKey[]).flatMap(key => {
         const want = cells[key];
         const got = read(page(key));
         const norm = (v: string | null | undefined) => v == null ? "(invalid)" : hexUpper(v);
         return norm(got) === norm(want) ? [] : [`${what} [${key}]: got ${norm(got)}, want ${norm(want)}`];
      });

   const token = (id: string, name: string) => (p: Page) => p.custom(p.el(id), name);
   const border = (id: string, pseudo = "") => (p: Page) => p.border(p.el(id), pseudo);
   const shadow = (id: string, pseudo = "") => (p: Page) => p.shadow(p.el(id), pseudo);
   const expectNone = (fails: string[]) => expect(fails, fails.join("\n")).toEqual([]);

   beforeAll(() => {
      globalCss = compileScss(join(src, "global.scss"));
      ckeditorCss = read(join(web, "node_modules", "ckeditor5", "dist", "ckeditor5.css"), "ckeditor5.css");

      for(const [c, path] of Object.entries(COMPONENTS)) {
         componentCss[c] = encapsulateStyle(compileScss(path), c);
      }

      // the embed builds as gulp makes them (gulp/viewer-element.js, gulp/elements.js): global.css
      // concatenated with @font-face moved to @at-root, imported inside the host rule by
      // viewer-element.scss / elements.scss, compiled, then the host-level string replaces. The
      // concatenation also takes the project's styles bundle, of which CKEditor's sheet is the part
      // read here. Gulp's cssnano step is left out: it only minifies.
      const tmp = mkdtempSync(join(tmpdir(), "pr19b-embed-"));

      try {
         const concat = (globalCss + "\n" + ckeditorCss).replace(/(@font-face[^}]*})/g, "@at-root{$1}");
         const build = (name: string, entry: string): string => {
            const dir = join(tmp, "target", "generated-resources", "gulp", "inetsoft", "web", "resources", name);
            mkdirSync(dir, { recursive: true });
            writeFileSync(join(dir, `_concat-${name}.scss`), concat);
            return compileScss(join(src, entry), [tmp]);
         };

         viewerCss = build("viewer-element", "viewer-element.scss")
            .replaceAll("inetsoft-viewer :root", "inetsoft-viewer")
            .replaceAll("inetsoft-viewer body", "inetsoft-viewer")
            .replaceAll("#inetsoft-viewer-overlay :root", "#inetsoft-viewer-overlay")
            .replaceAll("#inetsoft-viewer-overlay body", "#inetsoft-viewer-overlay");
         elementsCss = ELEMENT_TAGS.reduce(
            (css, tag) => css.replaceAll(`${tag} :root`, tag).replaceAll(`${tag} body`, tag),
            build("elements", "elements.scss"));
      }
      finally {
         rmSync(tmp, { recursive: true, force: true });
      }

      // and the artefact gulp ships: the same CSS through cssnano (its postcss step)
      viewerNano = minify(viewerCss);
      elementsNano = minify(elementsCss);
      expect(viewerNano.length, "the minified viewer sheet").toBeGreaterThan(0);
      expect(elementsNano.length, "the minified elements sheet").toBeGreaterThan(0);
   }, 300000);

   it("control border token: one palette token per shell, read by the shell state rule only", () => {
      const vars = read(join(__dirname, "_variables.scss"), "_variables.scss");
      const dark = read(join(__dirname, "_shell-dark.scss"), "_shell-dark.scss");

      expect(vars).toMatch(/^\$shell-border-control: #888379;\r?$/m);
      expect(dark).toMatch(/^\$dark-border-control: #7E7984;\r?$/m);
      expect(vars).toContain("--inet-shell-border-control: #{$shell-border-control};");
      expect(dark).toContain("--inet-shell-border-control: #{$dark-border-control};");

      // the runtime alias is unchanged: content and the dark restore re-include it
      const runtime = vars.slice(vars.indexOf("@mixin inet-runtime-tokens"), vars.indexOf("@mixin inet-shell-state-tokens"));
      expect(runtime.match(/--inet-input-border-color: [^;]*;/g)).toEqual(["--inet-input-border-color: var(--inet-default-border-color);"]);
      expect(runtime).not.toContain("--inet-control-edge");

      // the state mixin sets the input token and the three private tokens, and nothing else does
      const state = vars.slice(vars.indexOf("@mixin inet-shell-state-tokens"), vars.indexOf("\n:root {"));
      expect(state).toContain("--inet-input-border-color: var(--inet-shell-border-control);");
      expect(state).toContain("--inet-control-edge-color: var(--inet-input-border-color);");
      expect(state).toContain("--inet-control-edge-inner: var(--inet-default-border-color);");
      expect(state).toContain("--inet-control-edge-on-fill: var(--inet-text-muted-color);");

      const css = rulesOf(globalCss);
      const setters = css.filter(r => /--inet-control-edge-(color|inner|on-fill): (?!initial)/.test(r.body));
      expect(setters.map(r => r.selector), "rules that set a private token to a value").toEqual([":root:where(:not(.custom-theme))", expect.stringMatching(/^:where\(:root:where\(:has\(> body\.viz-shell\)\)/)]);

      // 3:1 on the shell surfaces (survey section 11); the light hover is a near-line pass (I6)
      const passes: [string, string, number][] = [
         [EDGE_L, "#FFFFFF", 3.76], [EDGE_L, "#F3F5F8", 3.45], [EDGE_L, "#EDEFF3", 3.27], [EDGE_L, "#E3E6EB", 3.01],
         [EDGE_D, "#252428", 3.64], [EDGE_D, "#2D2B30", 3.30], [EDGE_D, "#1C1B1F", 4.04], [EDGE_D, "#141316", 4.37],
         [ON_FILL_L, "#D6DAE0", 4.65], [ON_FILL_L, "#E3E6EB", 5.22], [ON_FILL_L, "#E2E3E5", 5.08],
         [ON_FILL_D, "#4A4750", 3.91], [ON_FILL_D, "#3E3B42", 4.73], [ON_FILL_D, "#49454F", 4.02],
         [ON_FILL_D, "#0E3B44", 5.23], [ON_FILL_D, "#36343A", 5.29],
      ];

      for(const [edge, fill, want] of passes) {
         const r = ratio(edge, fill);
         expect(Math.abs(r - want) < 0.01 && r >= 3, `${edge} on ${fill} = ${r.toFixed(4)}`).toBe(true);
      }
   });

   it("resolution table: content, themed and classic cells keep today's value, chrome takes the edge", () => {
      const input = "--inet-input-border-color";
      const edge = "--inet-control-edge-color";
      const keptL = { L: DIV_L, D: DIV_L, LC: DIV_C, DC: DIV_L };
      // classic content keeps the classic palette in the dark shell (PR19a, K): dark classic is light classic's
      const keptC = { ...keptL, DC: DIV_C };
      const fails = [
         // resolution.md 1, --inet-input-border-color
         ...check("chrome input token", token("chrome", input),
            { L: EDGE_L, D: EDGE_D, LC: DIV_C, DC: EDGE_D, ...INPUT_THEMED }),
         ...check("light/dark content", token("content", input),
            { ...keptC, ...themedAs(["red", "blue", DIV_L], [DIV_L, DIV_L, DIV_L]) }),
         ...check("dark-marked content", token("content-marked", input), keptC),
         ...check("annotation tooltip", token("tooltip", input), keptC),
         ...check("combo list, unmarked", token("combo", input), keptC),
         ...check("combo list, dark-marked", token("combo-dark", input), { L: DIV_L, D: DIV_D, LC: DIV_C, DC: DIV_D }),
         ...check("datepicker, dark-marked", token("dp-dark", input), { L: DIV_L, D: DIV_D, LC: DIV_C, DC: DIV_D }),
         ...check("datepicker, unmarked", token("dp", input), keptC),
         ...check("in-content datepicker", token("dp-in-content", input), keptC),
         ...check("$content-preview-light", token("preview", input), keptL),
         ...check("body popup from content", token("popup", input), { L: EDGE_L, D: EDGE_D, LC: DIV_C, DC: EDGE_D }),
         // resolution.md 2, --inet-control-edge-color
         ...check("chrome edge token", token("chrome", edge), { L: EDGE_L, D: EDGE_D, LC: NONE, DC: EDGE_D, ...NONE_THEMED }),
         ...check("body popup edge token", token("popup", edge), { L: EDGE_L, D: EDGE_D, LC: NONE, DC: EDGE_D }),
         ...["content", "content-marked", "tooltip", "combo", "combo-dark", "dp", "dp-in-content", "dp-dark", "preview", "layout"]
            .flatMap(id => check(`${id} edge token`, token(id, edge), { L: NONE, D: NONE, LC: NONE, DC: NONE, ...NONE_THEMED })),
         // resolution.md 3, the month/year select (B:530), keyed by the mark
         ...check("month/year, chrome", border("my"),
            { L: EDGE_L, D: EDGE_D, LC: MY, DC: EDGE_D, ...themedAs([MY, MY, MY], [DIV_D, "blue", DIV_D]) }),
         ...check("month/year, unmarked calendar", border("dp-my"), { L: MY, D: MY, LC: MY, DC: MY, ...themedAs([MY, MY, MY], [MY, MY, MY]) }),
         ...check("month/year, in-content calendar", border("dp-in-content-my"), { L: MY, D: MY, LC: MY, DC: MY }),
         ...check("month/year, dark-marked calendar", border("dp-dark-my"),
            { L: DIV_D, D: DIV_D, LC: DIV_D, DC: DIV_D, ...themedAs([DIV_D, DIV_D, DIV_D], [DIV_D, DIV_D, DIV_D]) }),
         // resolution.md 3b, moved global readers
         ...check(".form-select", border("select"),
            { L: EDGE_L, D: EDGE_D, LC: DIV_L, DC: EDGE_D, ...themedAs([DIV_L, DIV_L, DIV_L], ["red", "blue", DIV_D]) }),
         // dark content takes the light literal back (PR19a fix round 1), so dark classic is light classic's
         ...check(".form-select in content", border("c-select"), { L: DIV_L, D: DIV_L, LC: DIV_L, DC: DIV_L }),
         ...check("switch track", border("switch"), { L: EDGE_L, D: EDGE_D, LC: DIV_C, DC: EDGE_D, ...DIVIDER_THEMED }),
         ...check("switch track in content", border("c-switch"), keptC),
      ];
      expectNone(fails);
   }, 60000);

   it("the combo list keeps the content rule", () => {
      const CONTENT_RULE = ":where(:root:not(.custom-theme)) :where(.vs-pane, .viewer-root, .wizard-preview-container " +
         ".assembly-container, .object-view .vs-object-container, .vs-combo-box__list, .dropdown-datepicker, " +
         ".hidden__annotation-tooltip, .vs-annotation__tooltip):where(:not(.dropdown-datepicker.viz-dark))";
      const rules = rulesOf(globalCss).filter(r => r.selector === CONTENT_RULE);
      expect(rules.length, "the light content rule, selector as at BASE").toBe(1);

      // the light focus ring, selected and hover tokens, the bridge and the scroll bar still come from it,
      // plus today's input token and the three private tokens reset
      for(const decl of ["--inet-focus-ring-color: rgba(217, 122, 26, 0.28);", "--inet-list-selected-bg-color:",
         "--inet-list-hover-bg-color:", "--bs-list-group-active-bg:", "scrollbar-color:",
         "--inet-input-border-color: var(--inet-default-border-color);", "--inet-control-edge-color: initial;",
         "--inet-control-edge-inner: initial;", "--inet-control-edge-on-fill: initial;"])
      {
         expect(rules[0].body, decl).toContain(decl);
      }

      // and the dark-marked list still matches it in both shells
      for(const key of ["L", "D"] as ScopeKey[]) {
         const p = page(key);
         expect(p.custom(p.el("combo-dark"), "--inet-focus-ring-color"), key).toBe("rgba(217, 122, 26, 0.28)");
      }
   });

   it("moved readers keep their BASE value off the chrome", () => {
      // light-shell and dark-shell content, in modern and classic
      const content = (id: string, what: string, read: (id: string) => (p: Page) => Value, want: Cells) =>
         check(`${what} in content`, read(`c-${id}`), want);
      const ring = (v: Cells): Cells => Object.fromEntries(Object.entries(v).map(([k, c]) => [k, c == null ? c : `inset 0 0 0 1px ${c}`]));
      // dark classic content keeps light classic's (PR19a, K)
      const DIVIDER_CONTENT: Cells = { L: DIV_L, D: DIV_L, LC: DIV_C, DC: DIV_C };
      const fails = [
         ...check("ring", shadow("ring"), {
            L: `inset 0 0 0 1px ${EDGE_L}`, D: `inset 0 0 0 1px ${EDGE_D}`, DC: `inset 0 0 0 1px ${EDGE_D}`,
            LC: `inset 0 0 0 1px ${DIV_C}`,
            ...Object.fromEntries(Object.entries(DIVIDER_THEMED).map(([k, v]) => [k, `inset 0 0 0 1px ${v}`])),
         }),
         ...content("ring", "ring", shadow, ring(DIVIDER_CONTENT)),
         ...check("mixed ring", shadow("mixed", "::after"),
            ring({ L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: DIV_C, ...DIVIDER_THEMED })),
         ...check("mixed ring in content", p => p.shadow(p.el("c-mixed"), "::after"), ring(DIVIDER_CONTENT)),
         ...check("field-group secondary", border("A-sec"),
            { L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: "#105E5A", ...DIVIDER_THEMED }),
         ...check("field-group default", border("A-def"),
            { L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: "#105E5A", ...DIVIDER_THEMED }),
         ...content("A-sec", "field-group secondary", border, { ...DIVIDER_CONTENT, LC: "#105E5A", DC: "#105E5A" }),
         ...content("A-def", "field-group default", border, { ...DIVIDER_CONTENT, LC: "#105E5A" }),
         ...check("ws header input", border("wsh"),
            { L: EDGE_L, D: ON_FILL_D, DC: ON_FILL_D, LC: DIV_C, ...DIVIDER_THEMED }),
         ...content("wsh", "ws header input", border, DIVIDER_CONTENT),
         ...check("select worksheet trigger", border("sw"),
            { L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: DIV_C, ...DIVIDER_THEMED }),
         ...content("sw", "select worksheet trigger", border, DIVIDER_CONTENT),
         ...check("spacing input", border("sp"), {
            L: ON_FILL_L, D: ON_FILL_D, DC: ON_FILL_D, LC: "rgba(0, 0, 0, 0.25)",
            ...themedAs(["rgba(0, 0, 0, 0.25)", "rgba(0, 0, 0, 0.25)", "rgba(0, 0, 0, 0.25)"], ["red", "blue", DIV_D]),
         }),
         ...content("sp", "spacing input", border,
            { L: "rgba(0, 0, 0, 0.25)", D: "rgba(0, 0, 0, 0.25)", LC: "rgba(0, 0, 0, 0.25)", DC: "rgba(0, 0, 0, 0.25)" }),
         ...check("calc section token", token("calc", "--inet-input-border-color"), {
            L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: STRONG_L,
            ...themedAs([STRONG_L, STRONG_L, STRONG_L], [STRONG_D, STRONG_D, STRONG_D]),
         }),
         ...check("calc input", border("calc-input"), {
            L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: STRONG_L,
            ...themedAs([STRONG_L, STRONG_L, STRONG_L], [STRONG_D, STRONG_D, STRONG_D]),
         }),
         ...content("calc", "calc section token", (id: string) => token(id, "--inet-input-border-color"),
            { L: STRONG_L, D: STRONG_L, LC: STRONG_L, DC: STRONG_L }),
         ...content("calc-input", "calc input", border, { L: STRONG_L, D: STRONG_L, LC: STRONG_L, DC: STRONG_L }),
         ...check("framed hairline", shadow("hair"), {
            L: `inset 0 0 0 1px ${EDGE_L}`, D: `inset 0 0 0 1px ${EDGE_D}`, DC: NONE, LC: NONE,
            ...Object.fromEntries(THEMED.map(k => [k, `inset 0 0 0 1px ${k.endsWith("L") ? STRONG_L : STRONG_D}`])),
         }),
         // (the framed palette is modern only, so classic draws no hairline)
         ...content("hair", "framed hairline", shadow, { ...ring({ L: STRONG_L, D: STRONG_L }), LC: NONE, DC: NONE }),
         ...check("CKEditor area", border("ck-area"), { L: EDGE_L, D: DIV_D, DC: DIV_D, LC: CK, ...themedAs([CK, CK, CK], [DIV_D, "blue", DIV_D]) }),
         ...content("ck-area", "CKEditor area", border, { L: CK, D: DIV_D, LC: CK, DC: DIV_D }),
         // M-A's inner swatch and F1's hovered tile, in content
         ...content("cp-swatch", "inner swatch", border, DIVIDER_CONTENT),
         ...content("gcp-swatch", "gradient inner swatch", border, DIVIDER_CONTENT),
         ...content("ring-tile-hover", "F1 ring", shadow, ring(DIVIDER_CONTENT)),
         ...check("F1 mixed ring in content", p => p.shadow(p.el("c-mixed-tile-hover"), "::after"), ring(DIVIDER_CONTENT)),
      ];
      expectNone(fails);
   });

   it("moved readers keep their selectors", () => {
      const css = rulesOf(globalCss);
      const one = (selector: string, decl: string): void => {
         const found = css.filter(r => r.selector === selector && r.body.includes(decl));
         expect(found.length, `${selector} { ${decl} }`).toBe(1);
      };

      // global movers: the BASE selector, only the value changed
      one(".form-switch .form-check-input", "border-color: var(--inet-control-edge-color, var(--inet-default-border-color));");
      one("ngb-datepicker-navigation-select.ngb-dp-navigation-select .form-select, ngb-datepicker-navigation-select " +
         ".form-select, ngb-datepicker-navigation-select.d-block .form-select",
         "border: 1px solid var(--inet-control-edge-color, var(--inet-border-color, var(--inet-shell-border-strong)));");
      one(".btn.btn-secondary", "border: 1px solid var(--inet-field-button-edge, var(--inet-button-secondary-border-color));");
      one(".btn.btn-default", "border: 1px solid var(--inet-field-button-edge, var(--inet-default-border-color));");
      expect(css.filter(r => r.body.includes("--inet-default-border-color)") && r.selector === ".form-switch .form-check-input"
         && r.body.includes("border-color: var(--inet-default-border-color);")), "the old switch value").toEqual([]);

      // component movers, as Angular scopes them, at BASE specificity
      const shimmed = (c: string, selector: string, decl: string, spec: Spec): void => {
         const found = rulesOf(componentCss[c]).filter(r => r.selector === selector && r.body.includes(decl));
         expect(found.length, `${c}: ${selector} { ${decl} }`).toBe(1);
         expect(specificity(selector), selector).toEqual(spec);
      };
      shimmed("c1", ".color-cell__ring[_ngcontent-c1]",
         "box-shadow: inset 0 0 0 1px var(--inet-control-edge-color, var(--inet-default-border-color));", [0, 2, 0]);
      shimmed("c1", ".color-cell__mixed[_ngcontent-c1]::after",
         "box-shadow: inset 0 0 0 1px var(--inet-control-edge-color, var(--inet-default-border-color));", [0, 2, 1]);
      shimmed("c2", ".ws-details-table-data__header-input[_ngcontent-c2]",
         "border: 1px solid var(--inet-control-edge-color, var(--inet-default-border-color));", [0, 2, 0]);
      shimmed("c3", ".field-combo[_ngcontent-c3] .field-combo-toggle[_ngcontent-c3]",
         "border-color: var(--inet-control-edge-color, var(--inet-default-border-color));", [0, 4, 0]);
      shimmed("c4", ".spacing-amount-input[_ngcontent-c4]",
         "border: 1px solid var(--inet-control-edge-on-fill, var(--inet-dark-input-border-color, rgba(0, 0, 0, 0.25)));", [0, 2, 0]);
      shimmed("c5", ".calc-section[_ngcontent-c5]",
         "--inet-input-border-color: var(--inet-control-edge-color, var(--inet-shell-border-strong));", [0, 2, 0]);
      shimmed("c6", ".color-picker__swatch[_ngcontent-c6]",
         "border: 1px solid var(--inet-control-edge-inner, var(--inet-input-border-color));", [0, 2, 0]);
      shimmed("c7", ".color-picker__swatch[_ngcontent-c7]",
         "border: 1px solid var(--inet-control-edge-inner, var(--inet-input-border-color));", [0, 2, 0]);
      const framed = rulesOf(componentCss.c8).filter(r =>
         r.body === "border: 0; box-shadow: inset 0 0 0 1px var(--inet-control-edge-color, var(--inet-shell-border-strong));");
      expect(framed.map(r => r.selector.split(",").map(s => s.trim())), "the framed hairline").toEqual([[
         ".viz-shell[_nghost-c8] .color-picker-palette--framed[_ngcontent-c8] .color-picker-palette__swatch[_ngcontent-c8]:not(.color-picker-selected)",
         ".viz-shell [_nghost-c8] .color-picker-palette--framed[_ngcontent-c8] .color-picker-palette__swatch[_ngcontent-c8]:not(.color-picker-selected)",
      ]]);
      // the trigger itself keeps reading the input token (it already moves with it)
      for(const c of ["c6", "c7"]) {
         expect(rulesOf(componentCss[c]).filter(r => r.selector === `.color-picker__trigger[_ngcontent-${c}]`).map(r => r.body))
            .toEqual(["border-color: var(--inet-input-border-color); background-color: var(--inet-input-bg-color);"]);
      }
   });

   it("component states still outrank the rest rule", () => {
      const fails = [
         // select-worksheet-dialog :87-91 over :80, by one pseudo-class
         ...check("select worksheet focus", border("sw-focus"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C", T1L: PRIMARY }),
         ...check("select worksheet open", border("sw-open"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C" }),
         // the spacing input's focus (:285)
         ...check("spacing focus", border("sp-focus"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C" }),
         // the calc inputs' own focus
         ...check("calc input focus", border("calc-input-focus"), { L: PRIMARY, D: PRIMARY }),
         // the framed palette's current colour keeps its ring and the focus keeps the ring
         ...check("framed current colour", shadow("hair-current"),
            { L: "inset 0 0 0 2px #5A5E63", D: "inset 0 0 0 2px #ADA8B4" }),
         // a focused cell draws the focus ring, not the hairline
         ...check("framed cell focus", shadow("hair-focus"), { L: "0 0 0 1px #B4610F", D: HAIR_FOCUS_D }),
         // CKEditor's focus edge still wins over the moved rest edge
         ...check("CKEditor focused", border("ck-area-focus"), { L: "hsl(218, 81.8%, 56.9%)", D: PRIMARY, LC: "hsl(218, 81.8%, 56.9%)" }),
      ];

      // after encapsulation the state rules outrank the rest rules
      const spec = (c: string, selector: string) => {
         const found = rulesOf(componentCss[c]).flatMap(r => r.selector.split(",").map(s => s.trim()))
            .filter(s => s === selector);
         expect(found.length, `${c}: ${selector}`).toBeGreaterThan(0);
         return specificity(selector);
      };
      const rest = spec("c3", ".field-combo[_ngcontent-c3] .field-combo-toggle[_ngcontent-c3]");
      for(const state of [":focus", ":focus-visible", ":focus-within"]) {
         expect(cmp(spec("c3", `.field-combo[_ngcontent-c3] .field-combo-toggle[_ngcontent-c3]${state}`), rest), state)
            .toBeGreaterThan(0);
      }
      expect(cmp(spec("c3", ".field-combo[_ngcontent-c3] .field-combo-toggle.field-combo-toggle--open[_ngcontent-c3]"), rest),
         "open").toBeGreaterThan(0);
      expect(cmp(spec("c4", ".spacing-amount-input[_ngcontent-c4]:focus"),
         spec("c4", ".spacing-amount-input[_ngcontent-c4]"))).toBeGreaterThan(0);

      // the CKEditor focus rule wins in the page; the resolver returns CKEditor's own focus value
      expectNone(fails);
   });

   it("field-group button: secondary and default keep the control edge at rest and in every state", () => {
      const rest = ["A-sec", "A-def", "B-sec", "C-def", "D-def", "E1-def", "E2-def", "G-sec"];
      const fails = [
         ...rest.flatMap(id => check(`${id} at rest`, border(id), { L: EDGE_L, D: EDGE_D, DC: EDGE_D })),
         // format-presenter-pane's tree-dropdown group: classic only; dark classic moves, light classic keeps BASE
         ...check("F-def (tree-dropdown)", border("F-def"), { DC: EDGE_D, LC: "#105E5A", L: EDGE_L }),
         // hover (R2, owner memo r2): the states' own border is the fill (default) or the weaker divider
         // (secondary), so at hover the edge vanished into the fill; the state rule reads the same hook. It is
         // one rule for hover, active and focus, so active and focus keep the edge too; the focus ring is its
         // own box-shadow. Light classic, content and themes have no control edge: their state borders stay.
         ...["hover", "active", "focus"].flatMap(s => [
            ...["A-sec", "B-sec", "A-def", "C-def", "D-def"].flatMap(id =>
               check(`${id} ${s}`, border(`${id}-${s}`), { L: EDGE_L, D: EDGE_D, DC: EDGE_D })),
            ...check(`A-sec ${s}`, border(`A-sec-${s}`), { LC: "#0A3D3B" }),
            ...check(`A-def ${s}`, border(`A-def-${s}`), { LC: "#105E5A" }),
            ...check(`content A-sec ${s}`, border(`c-A-sec-${s}`), { L: DIV_L, D: DIV_L, LC: "#0A3D3B", DC: "#0A3D3B" }),
            ...check(`content A-def ${s}`, border(`c-A-def-${s}`), { L: "transparent", D: "transparent", LC: "#105E5A", DC: "#105E5A" }),
            // themed pages have no control edge either: the states' own tokens, in every theme
            ...["A-sec", "B-sec", "N-sec"].flatMap(id => check(`${id} ${s}`, border(`${id}-${s}`), DIVIDER_THEMED)),
            ...["A-def", "C-def", "D-def", "N-def", "lone-default"].flatMap(id =>
               check(`${id} ${s}`, border(`${id}-${s}`), CLEAR_THEMED)),
            // R3: a detached button (no field in its group, or on its own) keeps the button's own states
            ...check(`N-sec ${s}`, border(`N-sec-${s}`), { L: DIV_CL, D: DIV_D, LC: "#0A3D3B", DC: DIV_D }),
            ...["N-def", "lone-default"].flatMap(id =>
               check(`${id} ${s}`, border(`${id}-${s}`), { L: "transparent", D: "transparent", LC: "#105E5A", DC: "transparent" })),
         ]),
         // a disabled attached button keeps the control edge (accepted, owner memo r2 R4): the disabled fill
         // and text carry the state
         ...["A-sec", "A-def"].flatMap(id =>
            check(`${id} disabled`, border(`${id}-disabled`), { L: EDGE_L, D: EDGE_D, DC: EDGE_D })),
         // plain .btn, .btn-outline-secondary and .btn-light in the same group don't move
         ...check("A-plain", border("A-plain"), { L: "transparent", D: "transparent" }),
         ...check("A-plain hover", border("A-plain-hover"), { L: DIV_CL, D: DIV_D }),
         ...check("A-outline", border("A-outline"), { L: "#7455A8", D: "#7455A8" }),
         ...check("A-outline hover", border("A-outline-hover"), { L: DIV_CL, D: DIV_D }),
         ...check("A-light", border("A-light"), { L: DIV_CL, D: DIV_D, LC: "#FFF" }),
         ...check("A-light hover", border("A-light-hover"), { L: DIV_CL, D: DIV_D }),
         // the icon add-on draws from the input token itself (B:696), so it follows the input
         ...check("A-addon", border("A-addon"), { L: EDGE_L, D: EDGE_D, LC: DIV_C }),
         // no field, a deeper field, and dashboard content: unchanged
         ...check("N-sec", border("N-sec"), { L: DIV_CL, D: DIV_D, LC: "#105E5A" }),
         ...check("N-def", border("N-def"), { L: DIV_CL, D: DIV_D, LC: "#105E5A" }),
         ...check("Deep-sec", border("Deep-sec"), { L: DIV_CL, D: DIV_D }),
         ...check("lone default", border("lone-default"), { L: DIV_CL, D: DIV_D, LC: "#105E5A" }),
         // dark classic content: light classic's (PR19a, K), except the default button at rest, which a dark
         // rule draws with the input token (as before K, when it drew the modern divider)
         ...check("content A-sec", border("c-A-sec"), { L: DIV_L, D: DIV_L, LC: "#105E5A", DC: "#105E5A" }),
         ...check("content A-def", border("c-A-def"), { L: DIV_L, D: DIV_L, LC: "#105E5A", DC: DIV_C }),
         // light classic: the secondary token and the classic default rule (B:1034)
         ...check("classic B-sec", border("B-sec"), { LC: "#105E5A" }),
         ...check("classic D-def", border("D-def"), { LC: "#105E5A" }),
      ];
      expectNone(fails);

      // the buttons' hover, active and focus rule, one selector list, as Sass compiles it
      const stateRule = (btn: string): string => `${btn}:hover:not(:disabled), ${btn}:active:not(:disabled), ${btn}` +
         ":not(:disabled):not(.disabled):not(.condition-field-combo-toggle.disabled)" +
         `:not(.condition-field-combo-toggle.disabled):active, ${btn}.focus, ${btn}:focus`;

      // the hook only sets the private hook token; its selector as Sass compiles it, against Bootstrap 5.3.8
      const field = ":is(.form-control, .condition-field-combo-toggle.disabled, .form-select, custom-select, tree-dropdown)";
      const wrapped = ":is(.form-floating, .dropdown) > :is(.form-control, .condition-field-combo-toggle.disabled, .form-select)";
      const group = `.input-group:has(> ${field}, > ${wrapped})`;
      const hook = rulesOf(globalCss).filter(r => r.body === "--inet-field-button-edge: var(--inet-control-edge-color);");
      expect(hook.map(r => r.selector), "the hook").toEqual([
         `${group} > :is(.btn-secondary, .btn-default), ${group} > .input-group-btn > :is(.btn-secondary, .btn-default)`,
      ]);
      expect(rulesOf(globalCss).filter(r => r.body.includes("--inet-field-button-edge") && !r.body.startsWith("--inet-field-button-edge:"))
         .map(r => r.selector), "readers of the hook: each button's rest rule and its state rule").toEqual([
         ".btn.btn-secondary", stateRule(".btn.btn-secondary"), ".btn.btn-default", stateRule(".btn.btn-default"),
      ]);
      // each state rule draws the hook, then the button's own state border
      for(const kind of ["secondary", "default"]) {
         const state = rulesOf(globalCss).filter(r => r.selector === stateRule(`.btn.btn-${kind}`));
         expect(state.length, `.btn.btn-${kind}: one state rule`).toBe(1);
         expect(state[0].body, `.btn.btn-${kind} states`).toContain(
            `border: 1px solid var(--inet-field-button-edge, var(--inet-button-${kind}-hover-border-color));`);
      }
      expect(globalCss).not.toMatch(/--bs-btn-border-color: var\(--inet-field-button-edge/);
   });

   it("the Apply split button keeps the divider on both halves; an add-on beside a field takes the edge", () => {
      // dark themed pages: the add-on rule reads the theme's own input token, as before
      const addonThemed = themedAs([DIV_L, "blue", DIV_L], ["red", "blue", DIV_D]);
      const divider = { L: DIV_CL, D: DIV_D, DC: DIV_D, LC: "#105E5A" };
      // dark classic content: the Apply half reads the input token and the collapse half the default border
      // token, both light classic content's value (PR19a, K); light classic draws the classic button's own
      // border, from a rule gated off the dark shell
      const content = { L: DIV_L, D: DIV_L, DC: DIV_C, LC: "#105E5A" };
      expectNone(["", "-disabled"].flatMap(s => [
         ...check(`apply${s}`, border(`apply${s}`), { ...divider, ...DIVIDER_THEMED }),
         ...check(`collapse${s}`, border(`collapse${s}`), { ...divider, ...addonThemed }),
         ...check(`content apply${s}`, border(`c-apply${s}`), content),
         ...check(`content collapse${s}`, border(`c-collapse${s}`), content),
         // the two halves of one split button always match, in every page (PR19a fix round 2)
         ...(Object.keys(SCOPES) as ScopeKey[]).flatMap(key => {
            const [apply, collapse] = [border(`c-apply${s}`)(page(key)), border(`c-collapse${s}`)(page(key))];
            return apply === collapse ? [] : [`content split button${s} [${key}]: apply ${apply}, collapse ${collapse}`];
         }),
         ...check(`browse${s}`, border(`browse${s}`), { L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: "#105E5A", ...addonThemed }),
      ]));
   });

   it("Calculation keep: the section's token falls back to the strong border, never a literal", () => {
      const calc = rulesOf(componentCss.c5).filter(r => r.selector === ".calc-section[_ngcontent-c5]");
      expect(calc.length).toBe(1);
      expect(calc[0].body.match(/--inet-input-border-color: [^;]*;/g))
         .toEqual(["--inet-input-border-color: var(--inet-control-edge-color, var(--inet-shell-border-strong));"]);
      expect(componentCss.c5).not.toContain(":host-context");
      expectNone([
         ...check("calc section, off the chrome", token("calc", "--inet-input-border-color"), {
            LC: STRONG_L, ...themedAs([STRONG_L, STRONG_L, STRONG_L], [STRONG_D, STRONG_D, STRONG_D]),
         }),
      ]);
   });

   it("states: focus, invalid, open and checked still win over the moved rest edge", () => {
      expectNone([
         // Bootstrap's focus rule (0,2,0), its compile-time literal
         ...check("select focus", border("select-focus"),
            { L: "rgb(236, 188.5, 140.5)", LC: "rgb(236, 188.5, 140.5)", T1L: "rgb(236, 188.5, 140.5)" }),
         ...check("select invalid", border("select-invalid"), { L: "#C84C4C", LC: "#C84C4C" }),
         // the track's own rule (B:345, (0,2,0), later) outranks .form-check-input:focus (B:325, (0,2,0)) at
         // BASE, so a focused track draws its rest edge (its focus is the ring): it follows the rest edge
         ...check("switch focus", border("switch-focus"), { L: EDGE_L, D: EDGE_D, LC: DIV_C, T1L: DIV_L }),
         ...check("switch checked", border("switch-on"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C" }),
         ...check("month/year focus", border("my-focus"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C" }),
         ...check("input invalid", border("input-invalid"), { L: "#C84C4C", D: "#C84C4C" }),
      ]);
   });

   it("R3: a .btn.form-control trigger keeps the control edge on hover; off the chrome its hover is BASE", () => {
      expectNone([
         ...check(".btn.form-control rest", border("btnfc"), { L: EDGE_L, D: EDGE_D, LC: DIV_C, DC: EDGE_D, T1L: "red" }),
         ...check(".btn.form-control hover", border("btnfc-hover"),
            { L: EDGE_L, D: EDGE_D, DC: EDGE_D, LC: DIV_C, ...DIVIDER_THEMED }),
         ...check(".btn.form-control hover in content", border("c-btnfc-hover"), { L: DIV_L, D: DIV_L, LC: DIV_C, DC: DIV_C }),
         ...check(".btn.form-control focus", border("btnfc-focus"), { L: PRIMARY, D: PRIMARY, LC: "#ED711C" }),
         ...check(".btn.form-control active", border("btnfc-active"), { L: PRIMARY, D: PRIMARY }),
         ...check(".btn.form-control selected", border("btnfc-selected"), { L: EDGE_L, D: EDGE_D }),
      ]);
   });

   it("R1: the fallback cases read the on-fill token, only on a tinted fill that fails", () => {
      expectNone([
         // F1: the swatch ring while its shelf tile is hovered
         ...check("F1 ring, hovered tile", shadow("ring-tile-hover"), Object.fromEntries(Object.entries(
            { L: ON_FILL_L, D: ON_FILL_D, DC: ON_FILL_D, LC: DIV_C, ...DIVIDER_THEMED }).map(([k, v]) => [k, `inset 0 0 0 1px ${v}`]))),
         ...check("F1 mixed ring, hovered tile", shadow("mixed-tile-hover", "::after"), Object.fromEntries(Object.entries(
            { L: ON_FILL_L, D: ON_FILL_D, DC: ON_FILL_D, LC: DIV_C, ...DIVIDER_THEMED }).map(([k, v]) => [k, `inset 0 0 0 1px ${v}`]))),
         // F3 (M-B): the plain edge in light, the muted fallback in dark only
         ...check("F3 ws header", border("wsh"), { L: EDGE_L, D: ON_FILL_D, DC: ON_FILL_D }),
         // F4: bordered inputs in selected rows, both shells
         ...["alias-label", "alias-value", "var-selected", "mail-selected"].flatMap(id =>
            check(`F4 ${id}`, border(id), {
               L: ON_FILL_L, D: ON_FILL_D, DC: ON_FILL_D, LC: DIV_C, ...INPUT_THEMED,
            })),
         // F4b: hovered rows, dark only (light's hover passes with the plain edge, 3.0015; ruling on M-B)
         ...["var-hover", "mail-hover", "var-hover-ro"].flatMap(id =>
            check(`F4b ${id}`, border(id), {
               L: EDGE_L, D: ON_FILL_D, DC: ON_FILL_D, LC: DIV_C, ...INPUT_THEMED,
            })),
         // alias-pane has no row hover; rows at rest and other tables keep the input token
         ...["alias-hover", "alias-rest", "var-rest", "other-row"].flatMap(id =>
            check(`F4 ${id}`, border(id), { L: EDGE_L, D: EDGE_D, LC: DIV_C })),
         // the row rule stays under :focus and .is-invalid
         ...check("F4 focus", border("alias-focus"), { L: PRIMARY, D: PRIMARY }),
         // the read-only companion (0,2,1) stays under .form-control[readonly]:focus (0,3,0)
         ...check("F4 read-only focus", border("alias-ro-focus"), { L: PRIMARY, D: PRIMARY, DC: "#ED711C", LC: "#ED711C" }),
         ...check("F4 invalid", border("alias-invalid"), { L: "#C84C4C", D: "#C84C4C" }),
         // content: unchanged
         ...check("F4 in content", border("c-var-selected"), { L: DIV_L, D: DIV_L, LC: DIV_C }),
      ]);
   });

   it("M-A: the swatch inside a colour trigger keeps BASE, the trigger takes the edge", () => {
      expectNone([
         ...check("colour trigger", border("cp-trigger"), { L: EDGE_L, D: EDGE_D, LC: DIV_C, ...INPUT_THEMED }),
         ...check("colour trigger inner swatch", border("cp-swatch"), { L: DIV_CL, D: DIV_D, DC: DIV_D, LC: DIV_C, ...INPUT_THEMED }),
         ...check("gradient trigger", border("gcp-trigger"), { L: EDGE_L, D: EDGE_D }),
         ...check("gradient trigger inner swatch", border("gcp-swatch"), { L: DIV_CL, D: DIV_D, DC: DIV_D, LC: DIV_C, ...INPUT_THEMED }),
         ...check("inner swatch in content", border("c-cp-swatch"), { L: DIV_L, D: DIV_L }),
      ]);
   });

   it("R2 and M-C: light CKEditor's editing edge takes the control edge, its toolbar the divider; dark unchanged", () => {
      expectNone([
         ...check("CKEditor area", border("ck-area"), { L: EDGE_L, D: DIV_D, DC: DIV_D, LC: CK, T1L: CK, T2L: CK }),
         // the classic editor's toolbar frame is its sticky panel's border (ckeditor5.css:1604-1606)
         ...check("CKEditor toolbar frame", border("ck-frame"),
            { L: DIV_CL, D: DIV_D, DC: DIV_D, LC: CK, ...themedAs([CK, CK, CK], [DIV_D, "blue", DIV_D]) }),
         ...check("CKEditor toolbar frame in content", border("c-ck-frame"), { L: CK, D: DIV_D, LC: CK }),
      ]);
   });

   it("the layout pane takes the hairline of the gated light shell and keeps Classic's value (A3, #84908)", () => {
      expectNone([
         ...check("layout input token", token("layout", "--inet-input-border-color"),
            { L: DIV_CL, D: DIV_D, LC: DIV_C, DC: DIV_D, ...INPUT_THEMED }),
         ...["--inet-control-edge-color", "--inet-control-edge-inner", "--inet-control-edge-on-fill"].flatMap(t =>
            check(`layout ${t}`, token("layout", t), { L: NONE, D: NONE, LC: NONE, DC: NONE })),
         ...check("layout text input", border("layout-input"), { L: DIV_CL, D: DIV_D, LC: DIV_C, DC: DIV_D, ...INPUT_THEMED }),
         ...check("layout combo trigger", border("layout-combo"), { L: DIV_CL, D: DIV_D, LC: DIV_C, DC: DIV_D }),
      ]);
   });

   it.each([["as gulp transforms it", false], ["after gulp's cssnano step", true]])("the embed builds keep today's value, %s (A2)", (_, minified) => {
      const viewerCss_ = minified ? viewerNano : viewerCss;
      const elementsCss_ = minified ? elementsNano : elementsCss;
      const embedPage = (css: string, markup: string) =>
         new Page(new Cascade([css, "", "", ...Object.values(componentCss)]), pageHtml(markup));
      const viewer = embedPage(viewerCss_, `<inetsoft-viewer>${MARKUP}</inetsoft-viewer>` +
         `<div id="inetsoft-viewer-overlay">${MARKUP.replace(/id="/g, 'id="o-')}</div>`);
      const elementsCascade = new Cascade([elementsCss_, "", "", ...Object.values(componentCss)]);
      const elements = ELEMENT_TAGS.map((tag): [Page, string, string] =>
         [new Page(elementsCascade, pageHtml(`<${tag}><div class="viewer-root">${kit("")}</div></${tag}>`)), tag, ""]);
      const fails: string[] = [];
      const want = (p: Page, where: string, id: string, read: (p: Page, el: Element) => Value, value: string | null) => {
         const got = read(p, p.el(id));
         const norm = (v: string | null | undefined) => v == null ? "(invalid)" : hexUpper(v);

         if(norm(got) !== norm(value)) {
            fails.push(`${where} #${id}: got ${norm(got)}, want ${norm(value)}`);
         }
      };
      const tok = (name: string) => (p: Page, el: Element) => p.custom(el, name);
      const bord = (p: Page, el: Element) => p.border(el);

      for(const [p, where, prefix] of [[viewer, "viewer", ""], [viewer, "overlay", "o-"], ...elements] as [Page, string, string][]) {
         const isElement = ELEMENT_TAGS.includes(where);
         const ids = isElement ? [""] : ["chrome", "content", "content-marked", "tooltip", "combo", "combo-dark", "dp",
            "dp-dark", "dp-in-content", "preview", "popup", "layout"];

         for(const id of ids.filter(Boolean)) {
            want(p, where, prefix + id, tok("--inet-input-border-color"), DIV_L);

            for(const t of ["--inet-control-edge-color", "--inet-control-edge-inner", "--inet-control-edge-on-fill"]) {
               want(p, where, prefix + id, tok(t), NONE);
            }
         }

         want(p, where, prefix + "input", bord, DIV_L);
         want(p, where, prefix + "select", bord, DIV_L);
         want(p, where, prefix + "switch", bord, DIV_L);
         want(p, where, prefix + "A-sec", bord, DIV_L);
         want(p, where, prefix + "A-def", bord, DIV_L);
         want(p, where, prefix + "collapse", bord, DIV_L);
         want(p, where, prefix + "collapse-disabled", bord, DIV_L);

         // the states too: attached and detached buttons draw their own state tokens
         for(const s of ["hover", "active", "focus"]) {
            for(const id of ["A-sec", "B-sec", "N-sec"]) {
               want(p, where, `${prefix}${id}-${s}`, bord, DIV_L);
            }

            for(const id of ["A-def", "C-def", "D-def", "N-def", "lone-default"]) {
               want(p, where, `${prefix}${id}-${s}`, bord, "transparent");
            }
         }

         want(p, where, prefix + "my", bord, MY);
         want(p, where, prefix + "btnfc-hover", bord, DIV_L);
         want(p, where, prefix + "sw", bord, DIV_L);
         want(p, where, prefix + "calc", tok("--inet-input-border-color"), STRONG_L);
         want(p, where, prefix + "ring", (pg, el) => pg.shadow(el), `inset 0 0 0 1px ${DIV_L}`);
         want(p, where, prefix + "var-selected", bord, DIV_L);
         want(p, where, prefix + "ck-area", bord, CK);
         want(p, where, prefix + "ck-frame", bord, CK);

         if(!isElement) {
            want(p, where, prefix + "dp-my", bord, MY);
            want(p, where, prefix + "dp-dark-my", bord, DIV_D);
            want(p, where, prefix + "layout-input", bord, DIV_L);
            want(p, where, prefix + "c-input", bord, DIV_L);
         }
      }

      expectNone(fails);

      if(minified) {
         return;
      }

      // the reset is a rule of its own on the host, after the imported global.css
      for(const [css, hostSel] of [[viewerCss, "inetsoft-viewer, #inetsoft-viewer-overlay"], [elementsCss, ELEMENT_TAGS.join(", ")]]) {
         const rules = rulesOf(css);
         const reset = rules.map((r, i) => ({ ...r, i })).filter(r => r.selector === hostSel &&
            r.body.includes("--inet-control-edge-color: initial;"));
         expect(reset.map(r => r.body), hostSel).toEqual(["--inet-input-border-color: var(--inet-default-border-color); " +
            "--inet-control-edge-color: initial; --inet-control-edge-inner: initial; --inet-control-edge-on-fill: initial;"]);
         const state = rules.findIndex(r => r.body.includes("--inet-control-edge-color: var(--inet-input-border-color);"));
         expect(state, `${hostSel}: the state rule`).toBeGreaterThanOrEqual(0);
         expect(reset[0].i, `${hostSel}: the reset comes after the state rule`).toBeGreaterThan(state);
      }
   }, 60000);
});
