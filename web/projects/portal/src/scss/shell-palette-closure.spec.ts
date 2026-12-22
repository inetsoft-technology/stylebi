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
 * Bug #84908: the cool neutrals are switched on by one gated block that declares only the base tokens.
 * Every derived token follows by var() resolution, and the content pin must re-declare exactly that
 * set so dashboards keep today's values. A new derived token that is not in the pin fails here.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const web = join(__dirname, "..", "..", "..", "..");
const read = (name: string): string => readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");

let compiled: string;
const compiledGlobal = (): string => {
   if(compiled == null) {
      compiled = execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"), `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`, "--no-source-map", "--quiet",
         join(__dirname, "..", "global.scss"),
      ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
   }

   return compiled;
};

// the body of the first rule with exactly this selector
const ruleBody = (css: string, selector: string): string => {
   const at = css.indexOf(selector + " {");
   expect(at, `rule ${selector}`).toBeGreaterThanOrEqual(0);
   return css.slice(css.indexOf("{", at) + 1, css.indexOf("}", at));
};
const declsOf = (body: string): Map<string, string> => new Map(
   [...body.matchAll(/(--[\w-]+)\s*:\s*([^;]+?)\s*(?:;|$)/gm)].map(m => [m[1], m[2].replace(/\s+/g, " ")]));

const GATE = ":root:where(:has(> body.viz-shell):not(.custom-theme):not(.shell-dark))";

// the values of the issue's token table (criterion: token values)
const ISSUE: Record<string, string> = {
   "--inet-shell-surface-canvas": "#F3F5F8",
   "--inet-shell-surface-subtle": "#EDEFF3",
   "--inet-shell-surface-hover": "#E3E6EB",
   "--inet-shell-border-default": "#E2E5EA",
   "--inet-shell-border-strong": "#D2D6DB",
   "--inet-shell-border-control": "#808489",
   "--inet-text-strong-color": "#1D1F23",
   "--inet-text-color": "#313439",
   "--inet-text-muted-color": "#5A5E63",
   "--inet-text-subtle-color": "#92969C",
   "--inet-shell-selected-bg-color": "#D6DAE0",
   "--inet-icon-color": "#65686E",
   "--inet-ruler-border-color": "#65686E",
   "--inet-ruler-text-color": "var(--inet-text-strong-color)",
   "--inet-selected-item-text-color": "var(--inet-text-strong-color)",
   "--inet-dropdown-toggle-color": "var(--inet-text-strong-color)",
   "--inet-dark-color": "var(--inet-text-strong-color)",
   "--inet-ws-table-even-row-bg-color": "#F4F6F9",
   "--inet-ws-schema-highlight-bg": "#F1F3F7",
   "--inet-ws-row-hover-bg": "#F1F3F7",
};
const BASES = [
   "--inet-shell-surface-canvas", "--inet-shell-surface-subtle", "--inet-shell-surface-hover",
   "--inet-shell-border-default", "--inet-shell-border-strong", "--inet-shell-border-control",
   "--inet-text-color", "--inet-text-strong-color", "--inet-text-muted-color", "--inet-text-subtle-color",
   "--inet-shell-selected-bg-color"];
const ALIASED = Object.keys(ISSUE).filter(k => !BASES.includes(k));
const VIZ_ALIASES = ["--inet-viz-context-bg", "--inet-viz-pinned-divider"];

// every :root declaration of the sheet, under any :root gate (:root, :root:where(...), :root.shell-dark ...),
// but not a descendant rule such as ":root :is(.vs-pane)", and not the dark shell (the gate never matches it)
const lightRoot = (css: string): Map<string, string> => {
   const all = new Map<string, string>();
   const stripParens = (sel: string): string => sel.replace(/\((?:[^()]|\([^()]*\))*\)/g, "()");
   for(const m of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
      const selectors = m[1].split(";").pop().split(",").map(x => x.trim());   // after an @charset or a declaration
      if(selectors.some(sel => sel.startsWith(":root") && !/\s/.test(stripParens(sel)) && !sel.includes(".shell-dark"))) {
         for(const [k, v] of declsOf(m[2])) {
            all.set(k, [...(all.get(k) ?? []), v]);   // every declaration counts, not only the last
         }
      }
   }
   return all;
};

const closure = (css: string): string[] => {
   const decl = lightRoot(css);
   const set = new Set<string>([...BASES, ...ALIASED, ...VIZ_ALIASES]);
   for(let grew = true; grew;) {
      grew = false;
      for(const [k, v] of decl) {
         if(!set.has(k) && v.some(x => [...x.matchAll(/var\((--[\w-]+)/g)].some(m => set.has(m[1])))) {
            set.add(k);
            grew = true;
         }
      }
   }
   return [...set].filter(k => !BASES.includes(k) && !ALIASED.includes(k) && !VIZ_ALIASES.includes(k)).sort();
};

describe("the cool light-shell gate (#84908)", () => {
   it("declares exactly the issue's values and no derived token", () => {
      const decls = declsOf(ruleBody(compiledGlobal(), GATE));
      expect([...decls.keys()].sort()).toEqual(Object.keys(ISSUE).sort());

      for(const [token, value] of Object.entries(ISSUE)) {
         expect(decls.get(token)?.replace(/#[0-9a-f]+/i, m => m.toUpperCase()), token).toBe(value);
      }

      const derived = closure(compiledGlobal());
      expect(derived.filter(k => decls.has(k)), "derived tokens declared in the gate").toEqual([]);
   });

   it("the context and pinned-divider tokens flip in the viz file, on html and on body", () => {
      const viz = read("_viz-tokens.scss");
      expect(viz.match(/--inet-viz-context-bg: #\{\$cool-ws-highlight-bg\}/g)).toHaveLength(2);
      expect(viz.match(/--inet-viz-pinned-divider: var\(--inet-shell-border-strong\)/g)).toHaveLength(2);
   });

   // body-level tokens: body.viz-shell derives them from shell tokens, outside the :root closure. The pin must
   // restore each on content or .viewer-root computes different values than before (#84908)
   const BODY_LEVEL = [
      "--inet-portal-navbar-text-color", "--inet-portal-navbar-hover-text-color", "--inet-portal-navbar-hover-bg-color",
      "--inet-composer-navbar-text-color", "--inet-composer-navbar-hover-text-color", "--inet-composer-navbar-hover-bg-color"];

   it("the content pin covers every derived token and nothing else (closure of the 11 bases)", () => {
      const vars = read("_variables.scss");
      const mapText = vars.slice(vars.indexOf("$content-pin-tokens: ("), vars.indexOf("$content-pin-scopes"));
      const pinned = [...mapText.matchAll(/^\s*"(--[\w-]+)":/gm)].map(m => m[1]);
      const derived = closure(compiledGlobal());

      // the pin re-declares the bases, the Sass-aliased ones, the derived closure and the body-level list above
      const expected = [...BASES, ...ALIASED, ...VIZ_ALIASES, ...derived, ...BODY_LEVEL];
      expect(expected.filter(k => !pinned.includes(k)),
         "derived tokens the pin does not restore (add them to $content-pin-tokens)").toEqual([]);
      expect(pinned.filter(k => !expected.includes(k)), "pinned tokens that derive from nothing").toEqual([]);
      expect(derived.length).toBeGreaterThanOrEqual(70);
   });

   it("only :has() browsers get the cool values: the gate rule is a direct child of @supports selector(:has(*))", () => {
      const css = compiledGlobal();
      const at = css.indexOf(GATE + " {");
      expect(at).toBeGreaterThan(0);

      // the headers of the blocks that are open at the rule, outermost first
      const stack: string[] = [];
      let start = 0;
      for(let i = 0; i < at; i++) {
         if(css[i] === "{") {
            stack.push(css.slice(start, i).trim());
            start = i + 1;
         }
         else if(css[i] === "}" || css[i] === ";") {
            if(css[i] === "}") {
               stack.pop();
            }
            start = i + 1;
         }
      }
      expect(stack).toEqual(["@supports selector(:has(*))"]);
   });

   it("no --inet-chrome-* token is declared or read anywhere", () => {
      expect(compiledGlobal()).not.toMatch(/--inet-chrome-/);
   });
});
