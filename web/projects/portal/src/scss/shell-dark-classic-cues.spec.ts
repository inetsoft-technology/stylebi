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
 * Guards the cues a classic organization gets from main's palette against being lost in the dark shell
 * (Feature #80673, shell dark phase 2, PR19a). The light-classic block in _variables.scss
 * (:where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic) is gated off the dark shell, so
 * a token it declares whose :root fallback is transparent or initial draws nothing in dark classic
 * unless a dark rule declares it again. The classic home tile (--inet-navbar-home-bg-color, the
 * composer, wizard and binding-editor breadcrumb) was one: #ED711C in light classic, transparent in
 * dark classic. Every such token must resolve to a fill in dark classic chrome, or be listed in
 * ALLOWED_LOSSES with the reason it is dropped.
 *
 * The resolver computes a custom property the way a browser does (cascade by specificity and order,
 * inheritance, var() substituted where the property is declared) over the compiled global.scss.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { JSDOM } from "jsdom";
import { dirname, join } from "path";
import postcss from "postcss";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");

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

interface Winner {
   value: string;
   spec: Spec;
   order: number;
   important: boolean;
}

// a custom property's computed value on an element, "" for the guaranteed-invalid value
class Resolver {
   private cascades = new Map<Element, Map<string, Winner>>();
   private memo = new Map<Element, Map<string, string>>();

   constructor(private rules: Rule[]) {
   }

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

   value(el: Element, name: string, seen: Set<string> = new Set()): string {
      const memo = this.memo.get(el) ?? new Map<string, string>();
      this.memo.set(el, memo);

      if(memo.has(name)) {
         return memo.get(name);
      }

      const parent = el.parentElement;
      const winner = this.cascade(el).get(name);
      let out: string;

      if(!winner || winner.value === "inherit" || winner.value === "unset") {
         out = parent ? this.value(parent, name) : "";
      }
      else if(winner.value === "initial") {
         out = "";
      }
      else {
         if(seen.has(name)) {
            return "";
         }

         out = this.substitute(el, winner.value, new Set([...seen, name]));
      }

      memo.set(name, out);
      return out;
   }

   // var() substituted on the element; "" when a reference is invalid with no fallback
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

const norm = (v: string): string => v.replace(/\s+/g, "").toLowerCase();

// nothing painted: transparent, or the guaranteed-invalid value (a background-color falls back to its
// initial value, transparent)
const lost = (v: string): boolean => norm(v) === "" || norm(v) === "transparent" || norm(v) === "initial";

// ---------------------------------------------------------------------------------------------------
// the fixture: the chrome that reads the light-classic tokens (the portal navbar's home item, the
// composer's breadcrumb tile, which the wizard and the binding editor share) and a classic button

const page = (htmlClass: string, bodyClass: string): Document => {
   const doc = new JSDOM("<!doctype html><html><head></head><body></body></html>").window.document;
   doc.documentElement.className = htmlClass;
   doc.body.className = bodyClass;
   doc.body.innerHTML = `
      <nav class="navbar portal-navbar" id="portalNavbar"><a class="nav-item home-nav-item" id="homeItem"></a></nav>
      <div class="navbar composer-btn-toolbar" id="composerToolbar">
         <span class="composer-breadcrumb-1" id="composerTile"></span>
         <span class="editor-breadcrumb-1" id="editorTile"></span>
      </div>
      <div class="composer-side-panel" id="sidePanel"><button class="btn btn-default" id="button"></button></div>`;
   return doc;
};

const byId = (doc: Document, id: string): Element => {
   const el = doc.getElementById(id);
   expect(el, `#${id}`).not.toBeNull();
   return el;
};

// the chrome elements every token is resolved on (a token is lost if it is lost on any of them)
const CHROME = ["portalNavbar", "homeItem", "composerToolbar", "composerTile", "editorTile", "sidePanel",
   "button"];
const TILES = ["homeItem", "composerTile", "editorTile"];

const CLASSIC_LIGHT = ":where(:root:not(.custom-theme):not(.shell-dark)) body.viz-classic";
const CLASSIC_DARK = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic";

// The tokens the light-classic block declares, with a transparent or initial :root fallback, that dark
// classic deliberately leaves at that fallback. The four buttons are main's teal secondary and outlined
// default buttons, which Bug #82528 keeps out of the dark shell: their light fills would be low
// contrast on dark surfaces (the comment that opens the light-classic block's button tokens,
// _variables.scss:1105-1109).
const BUG_82528 = "Bug #82528: main's secondary and default buttons are light-only, their fills would be " +
   "low contrast on dark surfaces (_variables.scss:1105-1109)";
const ALLOWED_LOSSES: { token: string, reason: string, route?: string }[] = [
   { token: "--inet-button-secondary-bg-color", reason: BUG_82528 },
   { token: "--inet-button-default-bg-color", reason: BUG_82528 },
   {
      token: "--inet-button-default-border-color", reason: BUG_82528,
      // a control border: cue-parity's control-border flags belong to PR19b's record
      route: "PR19b (control border)",
   },
   { token: "--inet-button-default-hover-border-color", reason: BUG_82528 },
];

describe("classic cues survive the dark shell (PR19a, the classic home tile)", () => {
   let rules: Rule[];
   let lightClassic: Rule;
   let family: string[];

   beforeAll(() => {
      rules = rulesOf(compileGlobal());

      const blocks = rules.filter(r => r.selector === CLASSIC_LIGHT && r.supports == null);
      expect(blocks.length, "the light-classic block").toBe(1);
      lightClassic = blocks[0];

      // the :root fallback: the last :root declaration outside @supports
      const root = rules.filter(r => r.selector === ":root" && r.supports == null);
      expect(root.length, "the :root rules").toBeGreaterThan(0);
      const rootValue = (prop: string): string =>
         root.flatMap(r => r.decls).filter(([p]) => p === prop).pop()?.[1];

      family = lightClassic.decls.map(([p]) => p)
         .filter(p => ["transparent", "initial"].includes(norm(rootValue(p) ?? "")));
   }, 120000);

   it("finds the family: the light-classic tokens whose :root fallback draws nothing", () => {
      expect(family).toContain("--inet-navbar-home-bg-color");

      // every allowed loss is in the family, once, with a reason that cites Bug #82528
      for(const loss of ALLOWED_LOSSES) {
         expect(family, loss.token).toContain(loss.token);
         expect(loss.reason).toContain("Bug #82528");
      }

      expect(new Set(ALLOWED_LOSSES.map(l => l.token)).size).toBe(ALLOWED_LOSSES.length);
      expect(ALLOWED_LOSSES.find(l => l.token === "--inet-button-default-border-color").route).toContain("PR19b");
   });

   it("resolves every family token to a fill in dark classic chrome, unless it is an allowed loss", () => {
      const resolver = new Resolver(rules);
      const dark = page("shell-dark", "viz-shell viz-classic");
      const allowed = new Set(ALLOWED_LOSSES.map(l => l.token));
      const unexplained: string[] = [];
      const stale: string[] = [];

      for(const token of family) {
         const values = CHROME.map(id => resolver.value(byId(dark, id), token));
         const isLost = values.some(lost);

         if(isLost && !allowed.has(token)) {
            unexplained.push(`${token}: ${CHROME.map((id, i) => `${id}=${values[i] || "(invalid)"}`).join(" ")}`);
         }

         // an allowed loss that dark classic draws after all is stale: drop it from the list
         if(!isLost && allowed.has(token)) {
            stale.push(`${token}: ${values[0]}`);
         }
      }

      expect(unexplained, "light-classic cues lost in dark classic").toEqual([]);
      expect(stale, "allowed losses dark classic draws").toEqual([]);
   });

   it("declares the home tile on PR19's dark-classic body rule", () => {
      const bodies = rules.filter(r => r.selector === CLASSIC_DARK && r.supports == null);
      expect(bodies.length, "the dark-classic body rule").toBe(1);
      expect(specificity(bodies[0].selector)).toEqual([0, 2, 1]);
      expect(bodies[0].decls).toContainEqual(["--inet-navbar-home-bg-color", "var(--inet-primary-color)", false]);
   });

   it("sizes a classic dialog title alike in both shells, and leaves modern and themed pages (Bug #85048)", () => {
      const resolver = new Resolver(rules);
      // dialogs sit outside the dashboard content roots, so they read the token as the chrome does
      const size = (htmlClass: string, bodyClass: string) => {
         const doc = page(htmlClass, bodyClass);
         return norm(resolver.value(byId(doc, CHROME[0]), "--inet-dialog-title-font-size"));
      };

      expect(size("", "viz-shell viz-classic")).toBe("1.3125rem");
      expect(size("shell-dark", "viz-shell viz-classic")).toBe("1.3125rem");
      expect(size("", "viz-shell")).toBe("14px");
      expect(size("shell-dark", "viz-shell")).toBe("14px");
      expect(size("custom-theme", "viz-shell viz-classic")).toBe("14px");
      expect(size("shell-dark custom-theme", "viz-shell viz-classic")).toBe("14px");
   }, 30000);

   it("draws the tile in classic's orange in dark classic, as light classic does, and leaves modern and themed pages transparent", () => {
      const resolver = new Resolver(rules);
      const tile = (htmlClass: string, bodyClass: string) => {
         const doc = page(htmlClass, bodyClass);
         return TILES.map(id => norm(resolver.value(byId(doc, id), "--inet-navbar-home-bg-color")));
      };

      expect(tile("", "viz-shell viz-classic")).toEqual(TILES.map(() => "#ed711c"));
      expect(tile("shell-dark", "viz-shell viz-classic")).toEqual(TILES.map(() => "#ed711c"));
      expect(tile("shell-dark", "viz-shell")).toEqual(TILES.map(() => "transparent"));
      expect(tile("", "viz-shell")).toEqual(TILES.map(() => "transparent"));
      expect(tile("shell-dark custom-theme", "viz-shell viz-classic")).toEqual(TILES.map(() => "transparent"));
   });
});
