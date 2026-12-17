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
 * Guards a classic organization's dashboard content in the dark shell (Feature #80673, shell dark
 * phase 2, PR19a, K). Content never moves between shells: in a light shell a classic org's content
 * inherits main's palette from body.viz-classic, but the dark shell's content restore re-declares the
 * modern light runtime tokens on every content root, so classic content drew the modern palette
 * (primary #D97A1A instead of #ED711C, text #35342F instead of #212529). K re-declares the classic base
 * tokens on content under .shell-dark body.viz-classic, outside themes, and K-viz pins the legacy viz
 * state tokens whose light-classic value is not what the dark legacy viz-state rule derives from them.
 *
 * The resolver below computes each custom property the way a browser does (cascade by specificity and
 * order, inheritance, var() substituted where the property is declared) over the compiled global.scss,
 * so a light-classic page and a dark-classic page can be compared token by token.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readFileSync } from "fs";
import { JSDOM } from "jsdom";
import { dirname, join } from "path";
import postcss from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8").replace(/\r\n/g, "\n");
};

// global.scss compiled by the sass command line in a node child process (sass's JS API refuses to
// compile in jsdom), comments dropped
const compileGlobal = (): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   join(src, "global.scss"),
], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

interface Rule {
   selector: string;
   decls: [string, string, boolean][];
   // inside @supports (the resolver takes every @supports as true, as the browsers that matter do)
   supports: string | null;
   order: number;
}

// every rule outside @media and the other conditional at-rules, selector whitespace collapsed
const rulesOf = (css: string): Rule[] => {
   const out: Rule[] = [];

   postcss.parse(css).walkRules(rule => {
      let supports: string = null;

      for(let p = rule.parent; p && p.type !== "root"; p = p.parent) {
         if(p.type !== "atrule" || (p as postcss.AtRule).name !== "supports") {
            return;
         }

         supports = (p as postcss.AtRule).params.replace(/\s+/g, " ").trim();
      }

      const decls: [string, string, boolean][] = [];
      rule.each(node => {
         if(node.type === "decl") {
            decls.push([node.prop, node.value.replace(/\s+/g, " ").trim(), !!node.important]);
         }
      });

      out.push({ selector: rule.selector.replace(/\s+/g, " ").trim(), decls, supports, order: out.length });
   });

   return out;
};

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

            if(["is", "not", "has", "matches"].includes(name)) {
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

// the top-level arguments of the first `:<name>(` in a selector
const argsOf = (selector: string, name: string): string[] => {
   const at = selector.indexOf(`:${name}(`);
   expect(at, `:${name}( in ${selector}`).toBeGreaterThanOrEqual(0);
   return splitTop(parenAt(selector, at + name.length + 1), c => c === ",").map(a => a.trim());
};

// the specificity an element matches a selector list with, or null; a selector jsdom cannot parse (a
// pseudo-element, a vendor pseudo-class) matches nothing, which is what a resting element gets
const matchSpecificity = (el: Element, selector: string): Spec | null => {
   let best: Spec = null;

   for(const alt of splitTop(selector, c => c === ",").map(s => s.trim())) {
      let hit = false;

      try {
         hit = el.matches(alt);
      }
      catch(e) {
         hit = false;
      }

      if(hit) {
         const s = specificity(alt);
         best = !best || cmp(s, best) > 0 ? s : best;
      }
   }

   return best;
};

// ---------------------------------------------------------------------------------------------------
// the resolver: a custom property's computed value on an element

interface Winner {
   value: string;
   spec: Spec;
   order: number;
   important: boolean;
}

class Resolver {
   private cascades = new Map<Element, Map<string, Winner>>();
   private memo = new Map<Element, Map<string, string>>();

   constructor(private rules: Rule[]) {
   }

   // the declared custom properties that win on the element
   cascade(el: Element): Map<string, Winner> {
      let out = this.cascades.get(el);

      if(!out) {
         out = new Map();

         for(const rule of this.rules) {
            const spec = matchSpecificity(el, rule.selector);

            if(!spec) {
               continue;
            }

            for(const [prop, value, important] of rule.decls) {
               if(!prop.startsWith("--")) {
                  continue;
               }

               const old = out.get(prop);
               const wins = !old || (important !== old.important ? important :
                  cmp(spec, old.spec) > 0 || cmp(spec, old.spec) === 0 && rule.order > old.order);

               if(wins) {
                  out.set(prop, { value, spec, order: rule.order, important });
               }
            }
         }

         this.cascades.set(el, out);
      }

      return out;
   }

   // A border colour as the cascade gives it on the element (a resting element: no state pseudo-class
   // matches), from border-color or the colour in a border shorthand, var() substituted on the element.
   // Returns the winning rule too.
   borderColor(el: Element): { value: string, rule: Rule } {
      let best: { spec: Spec, order: number, important: boolean, value: string, rule: Rule } = null;

      for(const rule of this.rules) {
         const decls = rule.decls.filter(([p]) => p === "border-color" || p === "border");

         if(!decls.length) {
            continue;
         }

         const spec = matchSpecificity(el, rule.selector);

         if(!spec) {
            continue;
         }

         for(const [prop, value, important] of decls) {
            const color = prop === "border" ? splitTop(value, c => c === " ").pop() : value;
            const wins = !best || (important !== best.important ? important :
               cmp(spec, best.spec) > 0 || cmp(spec, best.spec) === 0 && rule.order >= best.order);

            if(wins) {
               best = { spec, order: rule.order, important, value: color, rule };
            }
         }
      }

      return best ? { value: this.substitute(el, best.value, new Set()), rule: best.rule } : null;
   }

   // the computed value, "" for the guaranteed-invalid value
   value(el: Element, name: string, seen: Set<string> = new Set()): string {
      const memo = this.memo.get(el) ?? new Map<string, string>();
      this.memo.set(el, memo);

      if(memo.has(name)) {
         return memo.get(name);
      }

      const parent = el.parentElement;
      const inherited = (): string => parent ? this.value(parent, name) : "";
      const winner = this.cascade(el).get(name);
      let out: string;

      if(!winner || winner.value === "inherit" || winner.value === "unset") {
         out = inherited();
      }
      else if(winner.value === "initial") {
         out = "";
      }
      else {
         const key = name;

         if(seen.has(key)) {
            return "";
         }

         out = this.substitute(el, winner.value, new Set([...seen, key]));
      }

      memo.set(name, out);
      return out;
   }

   // var() substituted on the element; null when a reference is invalid with no fallback
   substitute(el: Element, value: string, seen: Set<string>): string {
      let out = "";
      let i = 0;

      while(i < value.length) {
         const at = value.indexOf("var(", i);

         if(at < 0) {
            out += value.slice(i);
            break;
         }

         out += value.slice(i, at);
         const inner = parenAt(value, at + 3);
         const [ref, ...rest] = splitTop(inner, c => c === ",");
         const fallback = rest.length ? rest.join(",").trim() : null;
         let got = this.value(el, ref.trim(), seen);

         if(got === "") {
            if(fallback == null) {
               return "";
            }

            got = this.substitute(el, fallback, seen);

            if(got === "" && fallback !== "") {
               return "";
            }
         }

         out += got;
         i = at + 4 + inner.length + 1;
      }

      return out.trim();
   }
}

// the comparable form of a value: whitespace dropped, lower case
const norm = (v: string): string => v.replace(/\s+/g, "").toLowerCase();

// a plain colour as a browser serializes it in hex (the live measurement's form), else the value
const asHex = (v: string): string => {
   const s = norm(v);
   const named: Record<string, string> = { white: "#ffffff", black: "#000000" };

   if(named[s]) {
      return named[s];
   }

   if(/^#[0-9a-f]{3}$/.test(s)) {
      return "#" + [...s.slice(1)].map(c => c + c).join("");
   }

   const rgb = s.match(/^rgb\(([\d.]+),([\d.]+),([\d.]+)\)$/);

   if(rgb) {
      return "#" + rgb.slice(1).map(n => Math.round(Number(n)).toString(16).padStart(2, "0")).join("");
   }

   return s;
};

// ---------------------------------------------------------------------------------------------------
// the measured facts

// Task 2's token diff (P19a-Classic, a classic org, live at BASE a2ff8a9ef0): the 88 tokens whose
// computed value on dashboard content differed between the light and the dark shell, all base tokens,
// the same set on the viewer and the canvas roots and on each of their 5 sampled elements, with the
// light-classic value the browser computed (null where it is a color-mix() or relative colour, which
// the resolver checks against the light-classic page instead)
const K_TOKENS: [string, string | null][] = [
   ["--inet-button-default-border-color", "#105e5a"],
   ["--inet-button-default-hover-border-color", "#105e5a"],
   ["--inet-button-default-hover-text-color", "#cdf7f6"],
   ["--inet-button-light-border-color", "#fff"],
   ["--inet-button-light-hover-border-color", "#dcdcdc"],
   ["--inet-button-primary-bg-color", "#ed711c"],
   ["--inet-button-primary-border-color", "#ed711c"],
   ["--inet-button-primary-hover-bg-color", null],
   ["--inet-button-primary-hover-border-color", null],
   ["--inet-button-primary-hover-text-color", null],
   ["--inet-button-primary-text-color", null],
   ["--inet-button-secondary-bg-color", "#105e5a"],
   ["--inet-button-secondary-border-color", "#105e5a"],
   ["--inet-button-secondary-hover-border-color", "#0a3d3b"],
   ["--inet-button-secondary-hover-text-color", "#fff"],
   ["--inet-button-secondary-text-color", "#fff"],
   ["--inet-check-mark-color", null],
   ["--inet-composer-navbar-hover-bg-color", "#105e5a"],
   ["--inet-composer-primary-accent", "#ed711c"],
   ["--inet-composer-primary-hover", "#d25f11"],
   ["--inet-composer-side-panel-bg-color", "#fff"],
   ["--inet-danger-color", "#fe688b"],
   ["--inet-danger-color-dark", "#85646c"],
   ["--inet-danger-color-light", "#fff3f5"],
   ["--inet-dark-color", "#202020"],
   ["--inet-dark-color-dark", "#070707"],
   ["--inet-dark-color-light", "#3a3a3a"],
   ["--inet-default-border-color", "#e0e0e0"],
   ["--inet-dialog-title-font-size", "1.3125rem"],
   ["--inet-drag-drop-highlight-color", "#6d6"],
   ["--inet-dropdown-toggle-color", "#000"],
   ["--inet-fourth-color", "#dbf4ad"],
   ["--inet-fourth-color-dark", "#c7ee80"],
   ["--inet-fourth-color-light", "#effada"],
   ["--inet-graph-assembly-bg-color", "#fcfcfc"],
   ["--inet-graph-assembly-error-text-color", "red"],
   ["--inet-graph-assembly-header-selected-bg-color", "#cdf7f6"],
   ["--inet-graph-assembly-header-selected-text-color", "#202020"],
   ["--inet-graph-connection-color", "#424242"],
   ["--inet-graph-connection-warning-color", "#ffb17c"],
   ["--inet-hover-text-color", "#424242"],
   ["--inet-icon-color", "#6d6d6d"],
   ["--inet-info-color", "#17a2b8"],
   ["--inet-info-color-dark", "#0c5460"],
   ["--inet-info-color-light", "#d1ecf1"],
   ["--inet-input-bg-color", "transparent"],
   ["--inet-input-border-color", "#e0e0e0"],
   ["--inet-input-disabled-bg-color", "#e0e0e0"],
   ["--inet-input-text-color", "#495057"],
   ["--inet-link-color", "#656616"],
   ["--inet-link-hover-color", "#272708"],
   ["--inet-main-panel-bg-color", "#fff"],
   ["--inet-nav-tabs-bg-color", "#f0f0f0"],
   ["--inet-nav-tabs-selected-border-color", "#ed711c"],
   ["--inet-navbar-bg-color", "#424242"],
   ["--inet-navbar-home-bg-color", "#ed711c"],
   ["--inet-navbar-logo-color", "#ed711c"],
   ["--inet-navbar-selected-border-color", "#ed711c"],
   ["--inet-portal-side-panel-bg-color", "#f9f9f9"],
   ["--inet-primary-color", "#ed711c"],
   ["--inet-primary-color-dark", "#d25f11"],
   ["--inet-primary-color-hover", null],
   ["--inet-primary-color-light", "#ffb17c"],
   ["--inet-repository-tree-toolbar-bg-color", "#fcfcfc"],
   ["--inet-ruler-bg-color", "#fcfcfc"],
   ["--inet-ruler-border-color", "#757575"],
   ["--inet-ruler-text-color", "#424242"],
   ["--inet-schema-column-compatible-bg-color", "#cdf7f6"],
   ["--inet-schema-column-connected-bg-color", "#dbf4ad"],
   ["--inet-schema-column-incompatible-bg-color", "#ffb17c"],
   ["--inet-schema-connection-color", "#bdbdbd"],
   ["--inet-secondary-color", "#105e5a"],
   ["--inet-secondary-color-dark", "#0a3d3b"],
   ["--inet-secondary-color-light", "#cdf7f6"],
   ["--inet-selected-item-text-color", "#202020"],
   ["--inet-success-color", "#dbf4ad"],
   ["--inet-success-color-dark", "#727f5a"],
   ["--inet-success-color-light", "#f8fdef"],
   ["--inet-text-color", "#212529"],
   ["--inet-third-color", "#f2f3ae"],
   ["--inet-third-color-dark", "#ebec82"],
   ["--inet-third-color-light", "#feffd2"],
   ["--inet-toolbar-bg-color", "#fcfcfc"],
   ["--inet-vs-toolbar-bg-color", "#fcfcfc"],
   ["--inet-warning-color", "#f2f3ae"],
   ["--inet-warning-color-dark", "#7e7e5a"],
   ["--inet-warning-color-light", "#fcfdef"],
   ["--inet-ws-table-even-row-bg-color", "#f2f2f2"],
];

// The tokens the restore derives on content from those base tokens. Light classic resolves them on :root,
// from the shell's own bases, and content inherits them; they did not differ before K (the restore derived
// them from its own modern bases), so K keeps them at that value. The values are :root's in the light shell.
const K_DERIVED: [string, string][] = [
   ["--inet-button-light-hover-text-color", "#35342f"],
   ["--inet-button-light-text-color", "#35342f"],
   ["--inet-composer-main-panel-bg-color", "#f8f7f4"],
   ["--inet-composer-navbar-bg-color", "#4a4845"],
   ["--inet-float-label-bg-color", "#f8f7f4"],
   ["--inet-fourth-soft-color", "#d5edec"],
   ["--inet-graph-assembly-header-text-color", "#35342f"],
   ["--inet-graph-assembly-text-color", "#35342f"],
   ["--inet-input-focus-bg-color", "#ffffff"],
   ["--inet-input-focus-text-color", "#35342f"],
   ["--inet-list-border-color", "#d9d5cc"],
   ["--inet-nav-tabs-text-color", "#35342f"],
   ["--inet-panel-border-default", "1px solid #d9d5cc"],
   ["--inet-portal-main-panel-bg-color", "#f8f7f4"],
   ["--inet-portal-navbar-bg-color", "#4a4845"],
   ["--inet-secondary-active-color", "#4e3378"],
   ["--inet-secondary-soft-color", "#ede8f5"],
   ["--inet-shell-text-default", "#35342f"],
   ["--inet-table-border-color", "#d9d5cc"],
   ["--inet-table-text-color", "#35342f"],
   ["--inet-third-soft-color", "#f5dcea"],
   ["--inet-ui-neutral-border-color", "#d9d5cc"],
   ["--inet-ui-neutral-hover-color", "#35342f"],
   ["--inet-ws-header-primary-bg-color", "#b54b6e"],
   ["--inet-ws-header-secondary-bg-color", "#f5dcea"],
   ["--inet-ws-schema-compatible-bg", "#e2f3e8"],
   ["--inet-ws-schema-incompatible-bg", "#f7dede"],
   // the Bootstrap bridge, which the restore includes and :root declares
   ["--bs-body-color", "#35342f"],
   ["--bs-list-group-color", "#35342f"],
   ["--bs-list-group-active-color", "#35342f"],
   ["--bs-body-bg", "#f8f7f4"],
   ["--bs-border-color", "#d9d5cc"],
   ["--bs-dropdown-border-color", "#d9d5cc"],
   ["--bs-card-border-color", "#d9d5cc"],
   ["--bs-modal-border-color", "#d9d5cc"],
   ["--bs-list-group-border-color", "#d9d5cc"],
   ["--bs-list-group-active-border-color", "#d9d5cc"],
];

// the legacy viz state tokens whose light-classic value is not what the dark legacy viz-state rule
// derives from the classic bases on the content root: light classic inherits them from :root, where
// they derive from the shell's own bases (measured live, PR19a Task 2)
const K_VIZ: [string, string][] = [
   ["--inet-viz-selected-text", "#1f1f1b"],
   ["--inet-viz-selected-border", "#d97a1a"],
   ["--inet-viz-active-border", "#d97a1a"],
   ["--inet-viz-warning-bg", "#f8e8cc"],
   ["--inet-viz-anomaly-bg", "#f7dede"],
];

// ---------------------------------------------------------------------------------------------------
// the fixture: one page with each kind of content root, a content element and some chrome

const page = (htmlClass: string, bodyClass: string): Document => {
   const doc = new JSDOM("<!doctype html><html><head></head><body></body></html>").window.document;
   doc.documentElement.className = htmlClass;
   doc.body.className = bodyClass;
   doc.body.innerHTML = `
      <div class="navbar" id="navbar"><div class="navbar-brand" id="brand"></div></div>
      <div class="composer-side-panel" id="sidePanel"></div>
      <div class="viewer-container" id="viewerContainer">
         <div class="btn-toolbar viewer-toolbar bb-gray" id="viewerToolbar"></div>
         <div class="viewer-root" id="viewer"></div>
      </div>
      <div class="vs-pane" id="canvas">
         <div class="vs-object-container"><div class="vs-text" id="text"></div></div>
         <div class="mini-toolbar" id="miniToolbar"></div>
      </div>
      <div class="vs-combo-box__list" id="combo"></div>
      <div class="dropdown-datepicker" id="calendar"></div>
      <div class="vs-annotation__tooltip" id="tooltip"></div>
      <div class="vs-wizard-pane" id="wizardPane">
         <div class="wizard-object-container" id="wizardContainer">
            <div class="object-border" id="wizardFrame"><div id="wizard"></div></div>
         </div>
      </div>`;
   return doc;
};

// the content elements the resolver compares, and the chrome K must never reach
const CONTENT_ROOTS = ["viewer", "canvas", "combo", "calendar", "wizard", "tooltip"];
const CHROME = ["navbar", "brand", "sidePanel", "viewerContainer", "viewerToolbar", "wizardPane",
   "wizardContainer", "wizardFrame"];

const byId = (doc: Document, id: string): Element => {
   const el = doc.getElementById(id);
   expect(el, `#${id}`).not.toBeNull();
   return el;
};

const K_PREFIX = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(";
const VIZ_SCOPES_TAIL = ":not(.viz-modern, .viz-dark, .viz-shell, .viz-shell-dark, [data-viz-theme=v2])" +
   ":not(:is(.viz-modern, .viz-dark, .viz-shell, .viz-shell-dark, [data-viz-theme=v2]) *)";
const SUPPORTS_RELATIVE = "(color: color(from red srgb-linear r g b))";
const CLASSIC = ":where(:root:not(.custom-theme)) body.viz-classic";
const CLASSIC_LIGHT = ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic";

describe("classic content keeps the classic palette in the dark shell (PR19a, K)", () => {
   let rules: Rule[];
   let restore: Rule;
   let vizState: Rule;
   let k: Rule[];
   let kViz: Rule[];
   let resolverNames: string[];

   beforeAll(() => {
      rules = rulesOf(compileGlobal());

      const restores = rules.filter(r => r.selector.startsWith(":root.shell-dark :is(.vs-pane") &&
         r.decls.some(([p, v]) => p === "color-scheme" && v === "light"));
      expect(restores.length, "the content restore").toBe(1);
      restore = restores[0];

      const states = rules.filter(r => r.selector.startsWith(":root.shell-dark :is(.vs-pane") &&
         r.selector.includes(":not(.viz-modern"));
      expect(states.length, "the legacy viz-state rule").toBe(1);
      vizState = states[0];

      k = rules.filter(r => r.selector.startsWith(K_PREFIX) && !r.selector.includes(":not(.viz-modern"));
      kViz = rules.filter(r => r.selector.startsWith(K_PREFIX) && r.selector.includes(":not(.viz-modern"));

      resolverNames = [...new Set(rules.flatMap(r => r.decls.map(([p]) => p))
         .filter(p => p.startsWith("--")))].sort();
   }, 120000);

   it("places K at (0,4,1) after the restore, and K-viz at (0,6,1) after the legacy viz-state rule", () => {
      expect(specificity(restore.selector)).toEqual([0, 4, 0]);
      expect(specificity(vizState.selector)).toEqual([0, 6, 0]);

      // one rule each, outside any @supports (lid.js classifies top-level blocks only)
      expect(k.map(r => r.supports)).toEqual([null]);
      expect(kViz.length, "K-viz").toBe(1);
      expect(kViz[0].supports).toBeNull();

      // K's lists: the restore's, less the table style preview (the classic table-style preview stays
      // modern-light in dark, recorded in the PR19a report); K-viz's: the legacy viz-state rule's
      const restoreArgs = argsOf(restore.selector, "is");
      const preview = "table-style-preview-pane .table-container";
      expect(restoreArgs).toContain(preview);
      expect(argsOf(k[0].selector, "is")).toEqual(restoreArgs.filter(a => a !== preview));
      expect(argsOf(kViz[0].selector, "is")).toEqual(argsOf(vizState.selector, "is"));
      expect(kViz[0].selector.endsWith(VIZ_SCOPES_TAIL), kViz[0].selector).toBe(true);
      expect(vizState.selector.endsWith(VIZ_SCOPES_TAIL), vizState.selector).toBe(true);

      for(const rule of k) {
         expect(specificity(rule.selector)).toEqual([0, 4, 1]);
         expect(rule.order).toBeGreaterThan(restore.order);
      }

      expect(specificity(kViz[0].selector)).toEqual([0, 6, 1]);
      expect(kViz[0].order).toBeGreaterThan(vizState.order);
   });

   it("declares the 88 base tokens and the 37 derived ones, tied to light classic's own declarations, and no viz-state token", () => {
      const props = (rule: Rule) => rule.decls.map(([p]) => p);
      expect([...props(k[0])].sort()).toEqual([...K_TOKENS.map(([t]) => t), ...K_DERIVED.map(([t]) => t)].sort());

      for(const rule of k) {
         expect(rule.decls.filter(([p]) => p.startsWith("--inet-viz-")), "a viz-state token in K").toEqual([]);
         expect(rule.decls.filter(([, , important]) => important), "!important in K").toEqual([]);
      }

      // the value each token takes on a light-classic body: the last of the classic rules that declares
      // it (the ungated classic rule, then the light-only one, then the relative-colour twin)
      const classic = (selector: string, supports: string) => rules
         .filter(r => r.selector === selector && r.supports === supports);
      const [plain, light, twin] = [classic(CLASSIC, null), classic(CLASSIC_LIGHT, null),
         classic(CLASSIC, SUPPORTS_RELATIVE)];
      expect(plain.length, "the classic body rules").toBeGreaterThan(0);
      expect(light.length, "the light-only classic body rule").toBe(1);
      expect(twin.length, "the classic relative-colour twin").toBe(1);
      const source = new Map<string, string>();
      [...plain, ...light].sort((a, b) => a.order - b.order)
         .forEach(r => r.decls.forEach(([p, v]) => source.set(p, v)));

      // the light content rule re-declares the input edge on content: its value is light content's own
      const lightContent = rules.filter(r => r.selector.startsWith(":where(:root:not(.custom-theme)) :where(.vs-pane") &&
         r.decls.some(([p]) => p === "--inet-input-border-color"));
      expect(lightContent.length, "the light content rule").toBe(1);
      const contentOwn = new Map(lightContent[0].decls.map(([p, v]) => [p, v]));

      // a classic declaration var(--x) of a token light content re-declares computes on body, from body's
      // --x, and content inherits that value: K takes body's --x (the header-selected fill)
      const onBody = (prop: string): string => {
         const value = source.get(prop);
         const ref = value?.match(/^var\((--[\w-]+)\)$/);
         return ref && contentOwn.has(ref[1]) ? source.get(ref[1]) : value;
      };

      // a derived token: :root's own declaration, each var() of a K base inlined from :root, until none is
      // left (light classic computes it on :root and content inherits it)
      const root = rules.filter(r => r.selector === ":root" && r.supports == null);
      const rootDecl = (prop: string): string => root.flatMap(r => r.decls).filter(([p]) => p === prop).pop()?.[1];
      const bases = new Set(K_TOKENS.map(([t]) => t));
      const onRoot = (prop: string): string => {
         let value = rootDecl(prop);

         for(let guard = 0; value && guard < 10; guard++) {
            const next = value.replace(/var\((--[\w-]+)\)/g, (all, ref) => bases.has(ref) ? rootDecl(ref) ?? all : all);

            if(next === value) {
               break;
            }

            value = next;
         }

         return value;
      };

      // The adaptive labels: the ungated classic body rule and its relative-colour twin reach body in both
      // shells (they are not gated off the dark shell), so body computes them as light classic does, and K
      // lets content inherit them, as light content does. The twin is the last word on each in light classic.
      const adaptive = twin[0].decls.map(([p]) => p);
      expect(adaptive).toEqual(["--inet-button-primary-text-color", "--inet-check-mark-color",
         "--inet-button-primary-hover-text-color"]);
      expect(plain.some(r => r.selector.includes("shell-dark")) || twin[0].selector.includes("shell-dark")).toBe(false);

      for(const [prop, value] of k[0].decls) {
         if(adaptive.includes(prop)) {
            expect(value, prop).toBe("inherit");
            continue;
         }

         const derived = K_DERIVED.some(([t]) => t === prop);
         const expected = derived ? onRoot(prop) : contentOwn.has(prop) ? contentOwn.get(prop) : onBody(prop);
         expect(expected, `${prop}: no light-classic declaration`).toBeDefined();
         expect(value, prop).toBe(expected);

         if(derived) {
            expect(value, `${prop}: a K base left in`).not.toMatch(/var\(--inet-(text|default-border|main-panel-bg|navbar-bg)-color\)/);
         }
      }

      // the tokens K pins the light content rule's value for: the input edge only (the control-edge
      // tokens the rule turns off are off in the restore too)
      expect(k[0].decls.filter(([p]) => contentOwn.has(p)).map(([p]) => p)).toEqual(["--inet-input-border-color"]);
   });

   it("pins in K-viz only the five viz-state tokens, to the light shell's :root values", () => {
      expect(kViz[0].decls.map(([p, v]) => [p, asHex(v)])).toEqual(K_VIZ);

      // each one is the light shell's own value on :root, where light classic inherits it from
      const root = rules.filter(r => r.selector === ":root" && r.supports == null);
      const rootValue = (prop: string): string => {
         const decl = root.flatMap(r => r.decls).filter(([p]) => p === prop).pop();
         expect(decl, `:root ${prop}`).toBeDefined();
         return asHex(decl[1]);
      };
      expect(rootValue("--inet-selected-item-text-color")).toBe(K_VIZ[0][1]);
      expect(rootValue("--inet-primary-color")).toBe(K_VIZ[1][1]);
      expect(rootValue("--inet-primary-color")).toBe(K_VIZ[2][1]);
      expect(rootValue("--inet-warning-color-light")).toBe(K_VIZ[3][1]);
      expect(rootValue("--inet-danger-color-light")).toBe(K_VIZ[4][1]);
   });

   it("resolves every token on dark-classic content to its light-classic value", () => {
      const vizStateNames = vizState.decls.map(([p]) => p);
      expect(vizStateNames.length).toBe(15);
      expect(resolverNames.length, "the custom property names").toBeGreaterThan(300);

      // the tokens whose value differs on an element between a light and a dark page of one org
      const shellDiff = (bodyClass: string, id: string): string[] => {
         const light = byId(page("", bodyClass), id);
         const dark = byId(page("shell-dark", bodyClass), id);
         const [lightResolver, darkResolver] = [new Resolver(rules), new Resolver(rules)];
         return resolverNames.filter(name => asHex(lightResolver.value(light, name)) !==
            asHex(darkResolver.value(dark, name)));
      };

      // Dashboard content and its popups: every --inet-* token. The other custom properties too, except
      // those the restore already gives every org's dark content its own value for (the CKEditor tokens and
      // the bridge's corner radius): K takes none of them, and each equals a modern org's dark content.
      const darkModern = page("shell-dark", "viz-shell");
      const darkClassic = page("shell-dark", "viz-classic");
      const [modernResolver, classicResolver] = [new Resolver(rules), new Resolver(rules)];
      const kProps = new Set(k[0].decls.map(([p]) => p));
      const residue = new Set<string>();

      for(const id of ["viewer", "canvas", "text", "miniToolbar", "combo", "calendar"]) {
         const diff = shellDiff("viz-classic", id);
         expect(diff.filter(name => name.startsWith("--inet-")), `#${id}`).toEqual([]);

         for(const name of diff) {
            residue.add(name);
            expect(kProps.has(name), `${name}: K declares it`).toBe(false);
            expect(asHex(classicResolver.value(byId(darkClassic, id), name)), `#${id} ${name}: classic and modern dark`)
               .toBe(asHex(modernResolver.value(byId(darkModern, id), name)));
         }
      }

      expect([...residue].filter(name => !name.startsWith("--ck-")), "the residue").toEqual(["--bs-border-radius"]);

      // the annotation tooltip is not in the legacy viz-state rule (it reads no viz-state token): it
      // keeps the viz-state values it inherits, as before K; every other token is light classic's
      expect(shellDiff("viz-classic", "tooltip").filter(name => !vizStateNames.includes(name) && !residue.has(name)))
         .toEqual([]);

      // A wizard object is content only in the dark shell (Task 3): in a light shell it inherits the
      // shell's tokens, and the dark restore gives it light content's. K takes the classic palette;
      // what is left is where light content has its own value (the light content rule, which K never
      // overrides) and what a modern org's wizard object already differs in.
      const lightContent = rules.filter(r => r.selector.startsWith(":where(:root:not(.custom-theme)) :where(.vs-pane") &&
         r.decls.some(([p]) => p === "--inet-input-border-color"));
      expect(lightContent.length, "the light content rule").toBe(1);
      const contentOwn = lightContent[0].decls.map(([p]) => p);
      const modern = shellDiff("viz-shell", "wizard");
      const wizard = shellDiff("viz-classic", "wizard");
      // the legacy viz-state tokens Task 3 derives on the object from light content's own tokens (its hover
      // and selected on the paper): a modern org's body scope declares its own, so they show up in classic only
      const fromContent = vizState.decls.filter(([, v]) => [...v.matchAll(/var\((--[\w-]+)\)/g)]
         .some(m => contentOwn.includes(m[1]))).map(([p]) => p);
      expect(fromContent).toEqual(["--inet-viz-selected-bg", "--inet-viz-sorted-color"]);
      expect(wizard.filter(name => !contentOwn.includes(name) && !modern.includes(name) &&
         !fromContent.includes(name) && !residue.has(name)), "#wizard").toEqual([]);
      expect(wizard.filter(name => K_TOKENS.some(([t]) => t === name) || K_VIZ.some(([t]) => t === name)))
         .toEqual([]);
   }, 60000);

   it("ties the resolved values to the measured light-classic literals", () => {
      const dark = page("shell-dark", "viz-classic");
      const resolver = new Resolver(rules);

      for(const id of ["viewer", "canvas", "text", "combo", "wizard"]) {
         const el = byId(dark, id);

         for(const [token, measured] of K_TOKENS) {
            if(measured != null) {
               expect(asHex(resolver.value(el, token)), `${id} ${token}`).toBe(asHex(measured));
            }
         }

         for(const [token, measured] of [...K_VIZ, ...K_DERIVED]) {
            expect(asHex(resolver.value(el, token)), `${id} ${token}`).toBe(asHex(measured));
         }

         // the build prompt's named values, and two tokens the restore derives from K's bases
         expect(asHex(resolver.value(el, "--inet-text-color"))).toBe("#212529");
         expect(asHex(resolver.value(el, "--inet-icon-color"))).toBe("#6d6d6d");
         expect(asHex(resolver.value(el, "--inet-primary-color"))).toBe("#ed711c");
         // a derived token: light classic's is :root's, the shell text
         expect(asHex(resolver.value(el, "--inet-table-text-color"))).toBe("#35342f");
         expect(asHex(resolver.value(el, "--inet-viz-assembly-outline"))).toBe("#d97a1a");
      }
   }, 60000);

   it("adds no declaration for modern dark, themed or light classic pages", () => {
      for(const [htmlClass, bodyClass] of [
         ["shell-dark", "viz-shell"],
         ["shell-dark", "viz-shell-dark"],
         ["shell-dark custom-theme", "viz-classic"],
         ["", "viz-classic"],
         ["", "viz-shell"],
      ]) {
         const doc = page(htmlClass, bodyClass);

         for(const el of doc.querySelectorAll("*")) {
            for(const rule of [...k, ...kViz]) {
               expect(matchSpecificity(el, rule.selector), `${htmlClass} / ${bodyClass}: ` +
                  `<${el.tagName.toLowerCase()} id="${el.id}"> matches K`).toBeNull();
            }
         }
      }
   }, 60000);

   it("reaches dark-classic content and never its chrome", () => {
      const doc = page("shell-dark", "viz-classic");

      // the content roots (their descendants inherit)
      for(const id of CONTENT_ROOTS) {
         expect(matchSpecificity(byId(doc, id), k[0].selector), `K on #${id}`).not.toBeNull();
         // K-viz takes the legacy viz-state rule's elements: not the tooltip
         expect(matchSpecificity(byId(doc, id), kViz[0].selector) != null, `K-viz on #${id}`)
            .toBe(matchSpecificity(byId(doc, id), vizState.selector) != null);
      }

      expect(matchSpecificity(byId(doc, "tooltip"), kViz[0].selector)).toBeNull();

      for(const el of [doc.documentElement, doc.body, ...CHROME.map(id => byId(doc, id))]) {
         for(const rule of [...k, ...kViz]) {
            expect(matchSpecificity(el, rule.selector), `<${el.tagName.toLowerCase()} id="${el.id}"> matches K`)
               .toBeNull();
         }
      }

      // a dark-marked wizard object follows its mark
      byId(doc, "wizardContainer").classList.add("viz-dark");

      for(const rule of [...k, ...kViz]) {
         expect(matchSpecificity(byId(doc, "wizard"), rule.selector), "a dark-marked wizard object").toBeNull();
      }
   });

   it("keeps the light-classic edge on content selects and add-ons, outside themes (fix round 1)", () => {
      // the content rule that restores the light literal, after the dark shell's baked-value rule
      const baked = rules.filter(r => r.selector.startsWith(":where(.shell-dark) .form-control") &&
         r.decls.some(([p, v]) => p === "border-color" && v === "var(--inet-input-border-color)"));
      expect(baked.length, "the dark shell's baked input rule").toBe(1);
      const edge = rules.filter(r => r.selector.startsWith(":where(:root:not(.custom-theme).shell-dark) :where(.vs-pane"));
      expect(edge.length, "the content edge rule").toBe(1);
      expect(edge[0].order).toBeGreaterThan(baked[0].order);
      expect(edge[0].decls).toEqual([["border-color", "var(--inet-control-edge-color, #D9D5CC)", false]]);

      const fixture = (htmlClass: string, bodyClass: string): Document => {
         const doc = page(htmlClass, bodyClass);
         byId(doc, "text").innerHTML = "<select class=\"form-select\" id=\"select\"></select>" +
            "<div class=\"input-group\"><div><button class=\"input-group-btn-addon\" id=\"addon\"></button>" +
            "<button class=\"input-group-btn-addon-no-padding\" id=\"addonNp\"></button></div></div>" +
            // a direct child: light reads the input token there, so the edge rule must not reach it (fix round 2)
            "<div class=\"input-group\"><button class=\"input-group-btn-addon\" id=\"addonDirect\"></button>" +
            "<button class=\"btn btn-default input-group-btn\" id=\"apply\"></button>" +
            "<button class=\"btn btn-default input-group-btn-addon\" id=\"collapse\"></button></div>";
         return doc;
      };
      const color = (htmlClass: string, bodyClass: string, id: string) =>
         new Resolver(rules).borderColor(byId(fixture(htmlClass, bodyClass), id));

      for(const id of ["select", "addon", "addonNp"]) {
         // light classic and light modern draw the literal divider; both dark orgs keep it (modern as at BASE)
         for(const [htmlClass, bodyClass] of [["", "viz-classic"], ["", "viz-shell"], ["shell-dark", "viz-classic"],
            ["shell-dark", "viz-shell"]])
         {
            expect(asHex(color(htmlClass, bodyClass, id).value), `${htmlClass || "light"} ${bodyClass} #${id}`)
               .toBe("#d9d5cc");
         }

         // dark classic: the content edge rule wins; a themed page keeps the dark shell's token rule
         expect(color("shell-dark", "viz-classic", id).rule).toBe(edge[0]);
         expect(color("shell-dark custom-theme", "viz-classic", id).rule).toBe(baked[0]);
         expect(color("shell-dark custom-theme", "viz-shell", id).rule).toBe(baked[0]);
      }

      // a direct-child add-on keeps light classic's input token, and a split button's halves match
      for(const [htmlClass, bodyClass] of [["", "viz-classic"], ["shell-dark", "viz-classic"], ["shell-dark", "viz-shell"]]) {
         const what = `${htmlClass || "light"} ${bodyClass}`;
         expect(color(htmlClass, bodyClass, "addonDirect").rule, `${what} #addonDirect`).not.toBe(edge[0]);
         expect(color(htmlClass, bodyClass, "collapse").rule, `${what} #collapse`).not.toBe(edge[0]);
         expect(asHex(color(htmlClass, bodyClass, "collapse").value), `${what}: split button halves`)
            .toBe(asHex(color(htmlClass, bodyClass, "apply").value));
      }

      expect(asHex(color("", "viz-classic", "addonDirect").value)).toBe("#e0e0e0");
      expect(asHex(color("shell-dark", "viz-classic", "addonDirect").value)).toBe("#e0e0e0");

      // outside content the dark select keeps the shell's token rule
      const chrome = fixture("shell-dark", "viz-classic");
      byId(chrome, "navbar").innerHTML = "<select class=\"form-select\" id=\"chromeSelect\"></select>";
      expect(new Resolver(rules).borderColor(byId(chrome, "chromeSelect")).rule).not.toBe(edge[0]);
   }, 60000);

   it("resolves custom properties as a browser does", () => {
      const doc = new JSDOM("<!doctype html><html><body><div class=\"a\"><div class=\"b\"></div></div></body></html>")
         .window.document;
      const resolver = new Resolver(rulesOf(`
         :root { --x: 1; --y: var(--x); --z: var(--nope, 2); --w: var(--nope); }
         .a { --x: 3; --v: inherit; }
         .b { --x: 4; --u: initial; }
         :root .a { --x: 5; }
      `));
      const b = doc.querySelector(".b");
      expect(resolver.value(doc.querySelector(".a"), "--x")).toBe("5");
      expect(resolver.value(b, "--x")).toBe("4");
      // --y is computed on :root and inherited as a value
      expect(resolver.value(b, "--y")).toBe("1");
      expect(resolver.value(b, "--z")).toBe("2");
      expect(resolver.value(b, "--w")).toBe("");
      expect(resolver.value(b, "--u")).toBe("");
      expect(asHex("rgb(57.5, 57.5, 57.5)")).toBe("#3a3a3a");
      expect(asHex("white")).toBe("#ffffff");
   });
});
