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

import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { mkdtempSync, readdirSync, readFileSync, rmSync, statSync } from "fs";
import { tmpdir } from "os";
import { dirname, join, relative } from "path";
import { fileURLToPath } from "url";

// The composer's snap guides (the lines drawn while an object is dragged in the dashboard and layout panes)
// take one palette colour, readable on light and dark dashboards. The colour is a single token,
// --inet-composer-snap-guide, declared once behind the theme gate in _composer-overlay.scss, so it can be
// changed in one place; a swap changes the token and GUIDE below, nothing else. Themed pages keep today's
// guide, the light rule in _themeable.scss, as the gate leaves the rule pair out.

// the guide colour (the owner's pick, G3)
const GUIDE = "#3E7FC4";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

function scssFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? scssFiles(p) : p.endsWith(".scss") ? [p] : [];
   });
}

// every .html file under dir
function htmlFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? htmlFiles(p) : p.endsWith(".html") ? [p] : [];
   });
}

// the block that starts at the first match of `start` and ends at its matching brace
function block(text: string, start: RegExp): string {
   const i = text.search(start);

   // a missing anchor must fail the test, not hand an empty block to a not.toContain
   if(i < 0) {
      throw new Error(`anchor not found: ${start}`);
   }

   let depth = 0;

   for(let j = text.indexOf("{", i); j < text.length; j++) {
      if(text[j] === "{") {
         depth++;
      }
      else if(text[j] === "}" && --depth === 0) {
         return text.slice(i, j + 1);
      }
   }

   return text.slice(i);
}

const app = join(src, "app");
const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

// stylesheets compiled by the sass command line in a node child process (sass's JS API refuses to compile
// under jsdom), CSS comments stripped. One sass process compiles every file the spec reads, in beforeAll.
const compiled = new Map<string, string>();
const compileAll = (files: string[]): void => {
   const pending = [...new Set(files)].filter(f => !compiled.has(f));

   if(pending.length === 0) {
      return;
   }

   const web = join(src, "..", "..", "..");
   const out = mkdtempSync(join(tmpdir(), "composer-snap-guide-"));

   try {
      execFileSync(execPath, [
         join(web, "node_modules", "sass", "sass.js"),
         `--load-path=${web}`,
         `--load-path=${join(web, "node_modules")}`,
         "--no-source-map",
         "--quiet",
         ...pending.map((f, i) => `${f}:${join(out, `${i}.css`)}`),
      ], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 });
      pending.forEach((f, i) =>
         compiled.set(f, readFileSync(join(out, `${i}.css`), "utf-8").replace(/\/\*[\s\S]*?\*\//g, "")));
   }
   finally {
      rmSync(out, { recursive: true, force: true });
   }
};
const compile = (file: string): string => {
   compileAll([file]);
   return compiled.get(file);
};

// the stylesheet as Angular scopes it for the component (emulated encapsulation)
const encapsulated = (file: string): string => encapsulateStyle(compile(file), "c1");

// split a selector list at its top-level commas (:is() and :has() hold commas of their own)
function selectorList(text: string): string[] {
   const out: string[] = [];
   let depth = 0;
   let start = 0;

   for(let i = 0; i < text.length; i++) {
      if(text[i] === "(") {
         depth++;
      }
      else if(text[i] === ")") {
         depth--;
      }
      else if(text[i] === "," && depth === 0) {
         out.push(text.slice(start, i));
         start = i + 1;
      }
   }

   out.push(text.slice(start));
   return out.map(s => s.replace(/\s+/g, " ").trim()).filter(s => s.length > 0);
}

interface Rule {
   selectors: string[];
   body: string;
   index: number;
}

// the innermost rules of flat CSS, in source order
function rules(css: string): Rule[] {
   return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .map(m => ({ selectors: selectorList(m[1]), body: m[2], index: m.index }));
}

// the stylesheet text without its block and line comments
const stripComments = (text: string): string => text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/mg, "");

// whether a declaration block sets `property` to `value`, whitespace ignored
const declares = (body: string, property: string, value: string): boolean => body.split(";").some(d => {
   const colon = d.indexOf(":");
   return colon > 0 && d.slice(0, colon).trim() === property
      && d.slice(colon + 1).replace(/\s+/g, "") === value.replace(/\s+/g, "");
});

// the properties a declaration block sets
const propertiesOf = (body: string): string[] => [...body.matchAll(/(?:^|;)\s*(-*[a-zA-Z][\w-]*)\s*:/g)].map(m => m[1]);

type Specificity = [number, number, number];
const greater = (x: Specificity, y: Specificity): boolean =>
   x[0] !== y[0] ? x[0] > y[0] : x[1] !== y[1] ? x[1] > y[1] : x[2] > y[2];
const highest = (list: Specificity[]): Specificity =>
   list.reduce((m, s) => greater(s, m) ? s : m, [0, 0, 0] as Specificity);

// ids; classes, attributes and pseudo-classes; types. :is(), :not() and :has() count as their most specific
// argument, :where() as zero
function specificity(selector: string): Specificity {
   const result: Specificity = [0, 0, 0];
   let i = 0;
   const name = (): string => {
      const re = /[\w-]*/y;
      re.lastIndex = i;
      const found = re.exec(selector)[0];
      i += found.length;
      return found;
   };

   while(i < selector.length) {
      const c = selector[i];

      if(c === "#") {
         i++;
         name();
         result[0]++;
      }
      else if(c === ".") {
         i++;
         name();
         result[1]++;
      }
      else if(c === "[") {
         i = selector.indexOf("]", i) + 1;
         result[1]++;
      }
      else if(c === ":") {
         i++;

         // a pseudo-element
         if(selector[i] === ":") {
            i++;
            name();
            result[2]++;
            continue;
         }

         const pseudo = name();

         if(selector[i] === "(") {
            const start = i + 1;
            let depth = 0;

            for(; i < selector.length; i++) {
               if(selector[i] === "(") {
                  depth++;
               }
               else if(selector[i] === ")" && --depth === 0) {
                  break;
               }
            }

            const args = selector.slice(start, i);
            i++;

            if(["is", "not", "has"].includes(pseudo)) {
               const inner = highest(selectorList(args).map(specificity));
               inner.forEach((n, k) => result[k] += n);
            }
            else if(pseudo !== "where") {
               result[1]++;
            }
         }
         else if(["before", "after", "first-line", "first-letter"].includes(pseudo)) {
            result[2]++;
         }
         else {
            result[1]++;
         }
      }
      else if(/[a-zA-Z_]/.test(c)) {
         name();
         result[2]++;
      }
      else {
         // whitespace, a combinator or *
         i++;
      }
   }

   return result;
}

const OVERLAY = join(__dirname, "_composer-overlay.scss");
const THEMEABLE = join(__dirname, "_themeable.scss");
const GLOBAL = join(src, "global.scss");
const PANE_SCSS = join(app, "composer/gui/vs/editor/viewsheet-pane.component.scss");
const LAYOUT_SCSS = join(app, "composer/gui/vs/layouts/layout-pane.component.scss");

const GATE = ":root:where(:not(.custom-theme))";
const GATED_TOP = `${GATE} div.vs-pane .bt-selected`;
const GATED_LEFT = `${GATE} div.vs-pane .bl-selected`;
const TOKEN_VALUE = "var(--inet-composer-snap-guide, var(--inet-selected-item-bg-color))";

// the four guide classes; a rule reaches a guide when its selector carries one of them
const GUIDE_CLASSES = ["bt-selected", "bl-selected", "bb-selected", "br-selected"];
const carries = (selector: string, classes: string[]) =>
   classes.some(c => new RegExp(String.raw`\.${escape(c)}(?![\w-])`).test(selector));
// the classes each component stylesheet draws a guide with (the layout pane's guides carry their own class too)
const PANE_GUIDES = ["bt-selected", "bl-selected"];
const LAYOUT_GUIDES = ["layout-pane__horizontal-snap-guide", "layout-pane__vertical-snap-guide", ...PANE_GUIDES];
const BORDER_OR_RING = (p: string) => p === "box-shadow" || p === "border" || /^border-(top|right|bottom|left)(-color)?$/.test(p)
   || p === "border-color";

// _themeable.scss's .b?-selected rules as found at 7efd80118f (git show 7efd80118f:web/projects/portal/src/scss/_themeable.scss)
const THEMEABLE_RULES: [anchor: RegExp, text: string][] = [
   [/^\.bt-selected \{/m, ".bt-selected {\n  border-top: 2px solid var(--inet-selected-item-bg-color);\n}"],
   [/^\.bb-selected \{/m, ".bb-selected {\n  border-bottom: 2px solid var(--inet-selected-item-bg-color);\n}"],
   [/^\.br-selected \{/m, ".br-selected {\n  border-right: 2px solid var(--inet-selected-item-bg-color);\n}"],
   [/^\.bl-selected \{/m, ".bl-selected {\n  border-left: 2px solid var(--inet-selected-item-bg-color);\n}"],
   [/^\.bd-selected \{/m, ".bd-selected {\n  border: 2px solid var(--inet-selected-item-bg-color);\n}"],
];

// the guides' box in the two component stylesheets as found at 7efd80118f: [file, rule anchor, height/width declarations]
const GUIDE_BOXES: [file: string, anchor: RegExp, box: string[]][] = [
   [PANE_SCSS, /^div\.vs-pane \.bt-selected \{/m, ["height: 1px"]],
   [PANE_SCSS, /^div\.vs-pane \.bl-selected \{/m, ["width: 1px"]],
   [LAYOUT_SCSS, /^\.layout-pane__vertical-snap-guide \{/m, ["width: 1px", "height: 100%"]],
   [LAYOUT_SCSS, /^\.layout-pane__horizontal-snap-guide \{/m, ["height: 1px", "width: 100%"]],
];

const lf = (text: string) => text.replace(/\r\n/g, "\n");
const gatedGuideRules = (css: string): Rule[] => rules(css).filter(r => r.selectors.some(s => carries(s, GUIDE_CLASSES))
   && r.selectors.some(s => s.startsWith(GATE)));

describe("composer snap guides", () => {
   beforeAll(() => {
      const started = Date.now();
      compileAll([GLOBAL, PANE_SCSS, LAYOUT_SCSS]);
      console.log(`composer-snap-guide beforeAll: compiled in ${Date.now() - started} ms`);
   });

   it("onlyTheSnapGuidesUseTheClasses", () => {
      const counts: Record<string, number> = {};

      for(const file of htmlFiles(app)) {
         const n = (read(file).match(/(?<![\w-])b[tlbr]-selected(?![\w-])/g) || []).length;

         if(n > 0) {
            counts[relative(app, file).split("\\").join("/")] = n;
         }
      }

      expect(counts).toEqual({
         "composer/gui/vs/editor/viewsheet-pane.component.html": 2,
         "composer/gui/vs/layouts/layout-pane.component.html": 2,
      });
   });

   it("guideTokenInTheGatedBlock", () => {
      const declaration = new RegExp(String.raw`--inet-composer-snap-guide\s*:\s*${escape(GUIDE)}\s*;`, "gi");
      const anyDeclaration = /--inet-composer-snap-guide\s*:/g;
      const all = scssFiles(src).map(f => stripComments(read(f))).join("\n");
      expect(all.match(anyDeclaration) || [], "the token is set in one place").toHaveLength(1);
      expect(all.match(declaration) || [], "the token is the guide colour").toHaveLength(1);

      const gated = block(stripComments(read(OVERLAY)), /:root:where\(:not\(\.custom-theme\)\) \{/);
      expect(gated.match(declaration) || [], "declared in the gated block").toHaveLength(1);
   });

   it("snapGuideRulesAreGated", () => {
      const css = compile(GLOBAL);

      for(const [cls, side] of [["bt-selected", "top"], ["bl-selected", "left"]]) {
         const colouring = rules(css).filter(r => r.selectors.some(s => carries(s, [cls]))
            && propertiesOf(r.body).includes(`border-${side}-color`));
         expect(colouring.length, `a rule colours .${cls}`).toBeGreaterThan(0);

         for(const r of colouring) {
            for(const s of r.selectors) {
               expect(s.startsWith(GATE), `${s} is gated`).toBe(true);
               expect(s, `${s} is scoped to the pane`).toContain(".vs-pane");
            }
         }
      }
   });

   it("rulesReadOnlyTheToken", () => {
      const css = compile(GLOBAL);

      for(const [selector, property] of [[GATED_TOP, "border-top-color"], [GATED_LEFT, "border-left-color"]]) {
         const found = rules(css).filter(r => r.selectors.includes(selector));
         expect(found, `one rule for ${selector}`).toHaveLength(1);
         expect(declares(found[0].body, property, TOKEN_VALUE), `${property} reads the token`).toBe(true);
         expect(found[0].body, "no hex in the rule").not.toMatch(/#[0-9a-f]{3,8}\b/i);
      }
   });

   it("snapGuideHasNoRing", () => {
      for(const r of gatedGuideRules(compile(GLOBAL))) {
         const properties = propertiesOf(r.body);
         expect(properties, `${r.selectors.join(", ")} draws no ring`).not.toContain("box-shadow");
         expect(properties.filter(p => /^border(-(top|left|bottom|right))?(-width)?$/.test(p)),
                `${r.selectors.join(", ")} leaves the width alone`).toEqual([]);
      }

      const themeable = lf(read(THEMEABLE));
      expect(block(themeable, /^\.bt-selected \{/m)).toContain("border-top: 2px solid");
      expect(block(themeable, /^\.bl-selected \{/m)).toContain("border-left: 2px solid");
   });

   it("snapGuideOutRanksTheColourRule", () => {
      const css = compile(GLOBAL);
      const setsBorder = (r: Rule) => propertiesOf(r.body).some(BORDER_OR_RING);

      for(const selector of [GATED_TOP, GATED_LEFT]) {
         expect(rules(css).filter(r => r.selectors.includes(selector) && setsBorder(r)), `${selector} colours the guide`)
            .toHaveLength(1);
      }

      // the global rules that set a border on the guides: the light rule and the gated pair
      const ungated = rules(css).filter(r => setsBorder(r)).flatMap(r => r.selectors)
         .filter(s => carries(s, PANE_GUIDES) && !s.startsWith(GATE));
      expect(ungated.sort(), "the light rules are the only other ones").toEqual([".bl-selected", ".bt-selected"]);

      const top = specificity(GATED_TOP);
      const left = specificity(GATED_LEFT);
      expect(top).toEqual([0, 3, 1]);
      expect(left).toEqual([0, 3, 1]);

      for(const s of ungated) {
         expect(specificity(s)).toEqual([0, 1, 0]);
         expect(greater(top, specificity(s)) && greater(left, specificity(s)), `out-ranks ${s}`).toBe(true);
      }

      // the component rules (emulated, the master pane's is 0,4,1) must not set a border or a ring
      for(const [file, classes] of [[PANE_SCSS, PANE_GUIDES], [LAYOUT_SCSS, LAYOUT_GUIDES]] as [string, string[]][]) {
         const own = rules(encapsulated(file)).filter(r => r.selectors.some(s => carries(s, classes)));
         expect(own.length, `${file} has its guide rules`).toBeGreaterThan(0);

         for(const r of own) {
            expect(propertiesOf(r.body).filter(BORDER_OR_RING), `${r.selectors.join(", ")} sets no border or ring`)
               .toEqual([]);
         }
      }

      const master = rules(encapsulated(PANE_SCSS)).flatMap(r => r.selectors).filter(s => carries(s, ["bt-selected"]));
      expect(master.map(specificity)).toEqual([[0, 4, 1]]);
   });

   it("guidesKeepTheirBox", () => {
      for(const [file, anchor, box] of GUIDE_BOXES) {
         const rule = block(lf(stripComments(read(file))), anchor);
         const found = rule.split(/[;{}]/).map(d => d.trim()).filter(d => /^(height|width)\s*:/.test(d));
         expect(found, `${anchor}`).toEqual(box);
      }
   });

   it("lightRuleUnchanged", () => {
      const themeable = lf(read(THEMEABLE));

      for(const [anchor, text] of THEMEABLE_RULES) {
         expect(block(themeable, anchor)).toBe(text);
         expect(themeable.split(text), `${anchor} once`).toHaveLength(2);
      }
   });
});
