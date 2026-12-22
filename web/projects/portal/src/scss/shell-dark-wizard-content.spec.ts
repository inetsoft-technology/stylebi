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
 * Guards the wizard grid's objects in the dark shell (Feature #80673, shell dark phase 2, PR19a, D9).
 * An object on the wizard grid is dashboard content: it follows its own mark, never the shell. The
 * dark shell restores the light tokens inside each unmarked or light-marked object (the entry
 * $wizard-content-light in the content restore, the legacy viz-state rule and the :where() list) and
 * lays the light page under it (the paper), so the object renders as in a light shell. A dark-marked
 * object (.viz-dark on .wizard-object-container) keeps the dark tokens and the dark grid. The grid,
 * the frame (.object-border), the handles and the mini-toolbar stay shell chrome.
 *
 * The fixture is the real wizard templates (vs-wizard-pane, vs-wizard-object) parsed into a document,
 * so the structure the selectors walk is the one Angular renders.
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
const wizardGui = join(src, "app", "vs-wizard", "gui");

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
   decls: [string, string][];
}

// every rule outside @media and other conditional at-rules, selector whitespace collapsed
const rulesOf = (css: string): Rule[] => {
   const out: Rule[] = [];

   postcss.parse(css).walkRules(rule => {
      for(let p = rule.parent; p && p.type !== "root"; p = p.parent) {
         if(p.type === "atrule" && (p as postcss.AtRule).name !== "supports") {
            return;
         }
      }

      const decls: [string, string][] = [];
      rule.each(node => {
         if(node.type === "decl") {
            decls.push([node.prop, node.value.replace(/\s+/g, " ").trim()]);
         }
      });

      out.push({ selector: rule.selector.replace(/\s+/g, " ").trim(), decls });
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

// a selector with every :where() group removed
const withoutWhere = (selector: string): string => {
   let out = selector;
   let at: number;

   while((at = out.indexOf(":where(")) >= 0) {
      out = out.slice(0, at) + out.slice(at + ":where(".length + parenAt(out, at + 6).length + 1);
   }

   return out;
};

// whether an element matches a rule's selector or originates its pseudo-element (::after, ::-moz-*)
const matchesOrigin = (el: Element, selector: string): boolean => splitTop(selector, c => c === ",")
   .map(s => s.trim().replace(/::[\w-]+$/, ""))
   .some(s => el.matches(s));

// ---------------------------------------------------------------------------------------------------
// the planned selectors

const ENTRY = ".vs-wizard-pane :where(.wizard-object-container:not(.viz-dark)) > .object-border > *";
const PAPER = ":root.shell-dark .vs-wizard-pane .wizard-object-container:not(.viz-dark) > .object-border";
const PAPER_CLASSIC =
   ":root.shell-dark body.viz-classic .vs-wizard-pane .wizard-object-container:not(.viz-dark) > .object-border";

// the paper colours, the light shell's page behind each object, measured live (PR19a Task 2): the
// modern page is the shell canvas, the classic page main's white
const MODERN_PAPER = "#F8F7F4";
const CLASSIC_PAPER = "#FFFFFF";

const hex6 = (value: string): string => {
   const v = value.trim().toLowerCase();
   const named: Record<string, string> = { white: "#ffffff" };
   const h = named[v] ?? v;
   return (/^#[0-9a-f]{3}$/.test(h) ? "#" + [...h.slice(1)].map(c => c + c).join("") : h).toUpperCase();
};

// ---------------------------------------------------------------------------------------------------
// the fixture: the wizard pane and object templates, as Angular renders their structure

const paneTemplate = (): string => read(join(wizardGui, "wizard-pane", "vs-wizard-pane.component.html"),
   "vs-wizard-pane.component.html");
const objectTemplate = (): string => read(join(wizardGui, "objects", "vs-wizard-object.component.html"),
   "vs-wizard-object.component.html");

// a page with two wizard objects on the grid: one unmarked (or light-marked), one dark-marked
const wizardPage = (bodyClass: string, light: string): Document => {
   const doc = new JSDOM("<!doctype html><html><head></head><body></body></html>").window.document;
   doc.documentElement.className = "shell-dark";
   doc.body.className = bodyClass;
   doc.body.innerHTML = paneTemplate();

   const topPane = doc.querySelector(".vs-wizard-pane .top-pane");
   expect(topPane, "the grid's object layer").not.toBeNull();
   topPane.innerHTML = "";

   for(const [id, mark] of [["light", light], ["dark", "viz-dark"]]) {
      const host = doc.createElement("vs-wizard-object");
      host.id = id;
      host.innerHTML = objectTemplate();
      const container = host.querySelector(".wizard-object-container");
      expect(container, "the object container").not.toBeNull();
      mark.split(" ").filter(c => c).forEach(c => container.classList.add(c));
      // the object's own content, below the type component (a chart title, a select)
      host.querySelector(".object-border > vs-chart").innerHTML =
         "<div class=\"title-text\">Title</div><select class=\"form-select\"></select>";
      topPane.appendChild(host);
   }

   return doc;
};

describe("wizard-grid objects render as content in the dark shell (PR19a, D9)", () => {
   let rules: Rule[];
   let restore: Rule;
   let vizState: Rule;
   let whereList: Rule[];
   // K and K-viz (PR19a Task 4): classic content's palette in the dark shell
   let classic: Rule[];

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

      whereList = rules.filter(r => r.selector.startsWith(":where(.shell-dark) :where(.vs-pane"));
      expect(whereList.length, "the :where() list's rules").toBeGreaterThan(0);

      classic = rules.filter(r => r.selector.startsWith(":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(.vs-pane"));
      expect(classic.length, "K and K-viz").toBe(2);
   }, 120000);

   it("adds the wizard entry to the content restore at (0,4,0)", () => {
      expect(specificity(ENTRY)).toEqual([0, 2, 0]);
      expect(argsOf(restore.selector, "is")).toContain(ENTRY);
      expect(specificity(restore.selector)).toEqual([0, 4, 0]);
   });

   it("adds the wizard entry to the legacy viz-state rule at (0,6,0), with the mixin and nothing else", () => {
      expect(argsOf(vizState.selector, "is")).toContain(ENTRY);
      expect(specificity(vizState.selector)).toEqual([0, 6, 0]);
      // the viz scopes still keep modern orgs (.viz-shell on body) and marked objects out
      expect(vizState.selector.endsWith(":not(.viz-modern, .viz-dark, .viz-shell, .viz-shell-dark, " +
         "[data-viz-theme=v2]):not(:is(.viz-modern, .viz-dark, .viz-shell, .viz-shell-dark, [data-viz-theme=v2]) *)"),
         vizState.selector).toBe(true);

      const mixin = read(join(__dirname, "_viz-tokens.scss"), "_viz-tokens.scss")
         .match(/@mixin inet-viz-legacy-state-tokens \{([^}]*)\}/);
      expect(mixin, "the legacy-state mixin").not.toBeNull();
      const expected = [...mixin[1].replace(/\/\/[^\n]*/g, "").matchAll(/(--inet-viz-[\w-]+):\s*([^;]+);/g)]
         .map(m => [m[1], m[2].trim()]);
      expect(expected.length).toBe(15);
      expect(vizState.decls).toEqual(expected);
   });

   it("adds the wizard entry to the :where() list", () => {
      for(const rule of whereList) {
         expect(argsOf(rule.selector, "where")[0], rule.selector).toBe(".shell-dark");
         const list = splitTop(rule.selector, c => c === " ");
         expect(list[0]).toBe(":where(.shell-dark)");
         const at = rule.selector.indexOf(":where(", 1);
         const args = splitTop(parenAt(rule.selector, at + 6), c => c === ",").map(a => a.trim());
         expect(args, rule.selector).toContain(ENTRY);
         // the prefix adds nothing: each rule keeps its own selector's weight
         const own = rule.selector.slice(at + ":where(".length + parenAt(rule.selector, at + 6).length + 1).trim();
         expect(specificity(rule.selector), rule.selector).toEqual(specificity(own));
      }
   });

   it("excludes dark-marked objects only inside a :where()", () => {
      const lists: [string, string[]][] = [
         ["restore", argsOf(restore.selector, "is")],
         ["viz-state", argsOf(vizState.selector, "is")],
         ...classic.map(r => [r.selector, argsOf(r.selector, "is")] as [string, string[]]),
         ...whereList.map(r => [r.selector, argsOf(r.selector.slice(r.selector.indexOf(":where(", 1)), "where")] as
            [string, string[]]),
      ];

      for(const [what, args] of lists) {
         const wizard = args.filter(a => a.includes("wizard-object-container"));
         expect(wizard, what).toEqual([ENTRY]);

         for(const a of wizard) {
            expect(withoutWhere(a), `${what}: a bare :not(.viz-dark)`).not.toContain(":not(.viz-dark)");
         }
      }

      // a bare :not() would lift the entry to (0,4,0) and the restore above (0,4,0)
      const bare = ".vs-wizard-pane .wizard-object-container:not(.viz-dark) > .object-border > *";
      expect(specificity(bare)).toEqual([0, 4, 0]);
   });

   it("reaches unmarked objects and leaves dark-marked ones alone", () => {
      const where = whereList.find(r => r.selector.endsWith(" .form-select"));
      expect(where, "the :where() list's .form-select rule").toBeDefined();

      for(const [bodyClass, org] of [["viz-classic", "classic"], ["viz-shell", "modern"]]) {
         for(const light of ["", "viz-modern"]) {
            const doc = wizardPage(bodyClass, light);
            const what = `${org}, ${light || "unmarked"}`;
            const content = doc.querySelector("#light .object-border > vs-chart");
            const dark = doc.querySelector("#dark .object-border > vs-chart");
            expect(content, what).not.toBeNull();
            expect(dark, what).not.toBeNull();

            // the fixture the plan names: .vs-wizard-pane > .wizard-object-container.viz-dark > .object-border > div
            const plain = doc.createElement("div");
            plain.className = "vs-wizard-pane";
            plain.innerHTML = "<div class=\"wizard-object-container viz-dark\"><div class=\"object-border\"><div></div></div></div>" +
               `<div class="wizard-object-container ${light}"><div class="object-border"><div></div></div></div>`;
            doc.body.appendChild(plain);
            const [plainDark, plainLight] = [...plain.querySelectorAll(".object-border > div")];

            for(const el of [dark, plainDark]) {
               expect(el.matches(restore.selector), `${what}: dark-marked, restore`).toBe(false);
               expect(el.matches(vizState.selector), `${what}: dark-marked, viz-state`).toBe(false);
               expect(classic.some(r => el.matches(r.selector)), `${what}: dark-marked, K`).toBe(false);
               expect(el.querySelector(".form-select")?.matches(where.selector) ?? false,
                  `${what}: dark-marked, :where() list`).toBe(false);
            }

            for(const el of [content, plainLight]) {
               expect(el.matches(restore.selector), `${what}: restore`).toBe(true);
               // the legacy viz-state rule: an unmarked object in a classic org only (a light mark and a
               // modern org's body scope declare their own)
               expect(el.matches(vizState.selector), `${what}: viz-state`).toBe(org === "classic" && !light);
               // K in a classic org; K-viz where the viz-state rule is
               expect(el.matches(classic[0].selector), `${what}: K`).toBe(org === "classic");
               expect(el.matches(classic[1].selector), `${what}: K-viz`).toBe(org === "classic" && !light);
            }

            expect(content.querySelector(".form-select").matches(where.selector), `${what}: :where() list`).toBe(true);
         }
      }
   });

   it("keeps the grid, the frame, the handles and the mini-toolbar shell chrome", () => {
      // the grid is the element vs-wizard-grid-pane (the pane template), not a class
      expect(paneTemplate()).toContain("<vs-wizard-grid-pane class=\"bottom-pane\"");
      const wizardRules = rules.filter(r => r.selector.includes(".object-border >"));
      // the restore, the viz-state rule, K, K-viz, the content input-edge rule, the :where() list
      // and the cool-gate literal content pin (#84908)
      expect(wizardRules.length, "rules naming .object-border >").toBe(6 + whereList.length);

      for(const bodyClass of ["viz-classic", "viz-shell"]) {
         const doc = wizardPage(bodyClass, "");
         const chrome = [
            ...doc.querySelectorAll("vs-wizard-grid-pane, vs-wizard-grid-pane *"),
            ...doc.querySelectorAll(".wizard-object-container, .object-border, .handle, .handle *, .outer-area"),
            ...doc.querySelectorAll("mini-toolbar, mini-toolbar *"),
            ...doc.querySelectorAll(".vs-wizard-pane, .composer-header, .composer-header *, .top-pane, .wizard-pane-content"),
         ];
         expect(doc.querySelectorAll("vs-wizard-grid-pane").length, "the grid element").toBe(1);
         expect(doc.querySelectorAll("mini-toolbar").length, "the mini-toolbars").toBe(2);
         expect(doc.querySelectorAll(".handle").length, "the handles").toBe(18);

         // the mini-toolbar is the object's sibling, never inside its frame
         for(const toolbar of doc.querySelectorAll("mini-toolbar")) {
            expect(toolbar.closest(".object-border"), "a mini-toolbar inside the frame").toBeNull();
         }

         for(const el of chrome) {
            for(const rule of wizardRules) {
               expect(matchesOrigin(el, rule.selector), `${bodyClass}: <${el.tagName.toLowerCase()} class="${el.className}"> ` +
                  `matches ${rule.selector.slice(0, 120)}`).toBe(false);
            }
         }
      }
   });

   it("lays the light page under unmarked and light-marked objects only (the paper)", () => {
      const papers = rules.filter(r => r.selector === PAPER);
      expect(papers.length, "the paper rule").toBe(1);
      expect(papers[0].decls.map(([p]) => p)).toEqual(["background-color", "background-clip"]);
      expect(hex6(papers[0].decls[0][1])).toBe(MODERN_PAPER);
      expect(papers[0].decls[1][1]).toBe("padding-box");
      expect(specificity(PAPER)).toEqual([0, 6, 0]);

      // a classic org's page is main's white
      const classic = rules.filter(r => r.selector === PAPER_CLASSIC);
      expect(classic.length, "the classic paper rule").toBe(1);
      expect(classic[0].decls.map(([p]) => p)).toEqual(["background-color"]);
      expect(hex6(classic[0].decls[0][1])).toBe(CLASSIC_PAPER);
      expect(cmp(specificity(PAPER_CLASSIC), specificity(PAPER))).toBeGreaterThan(0);
      expect(rules.indexOf(classic[0])).toBeGreaterThan(rules.indexOf(papers[0]));

      // the light shell's page colours, as the tokens hold them
      const vars = read(join(__dirname, "_variables.scss"), "_variables.scss");
      expect(vars).toContain(`$shell-surface-canvas: ${MODERN_PAPER};`);
      expect(vars).toContain("--inet-main-panel-bg-color: var(--inet-shell-surface-canvas);");
      expect(vars).toMatch(/:where\(:root:not\(\.custom-theme\):not\(\.shell-dark\)\) body\.viz-classic \{[^}]*--inet-main-panel-bg-color: white;/);

      // only the paper rules paint the frame's own box
      expect(rules.filter(r => r.selector.includes("> .object-border") && !r.selector.includes("> .object-border >"))
         .map(r => r.selector)).toEqual([PAPER, PAPER_CLASSIC]);

      for(const [bodyClass, paper] of [["viz-classic", PAPER_CLASSIC], ["viz-shell", PAPER]]) {
         for(const light of ["", "viz-modern"]) {
            const doc = wizardPage(bodyClass, light);
            const frame = doc.querySelector("#light .object-border");
            const darkFrame = doc.querySelector("#dark .object-border");
            expect(frame.matches(PAPER), `${bodyClass} ${light}: paper`).toBe(true);
            expect(frame.matches(PAPER_CLASSIC), `${bodyClass} ${light}: classic paper`).toBe(paper === PAPER_CLASSIC);
            expect(darkFrame.matches(PAPER), `${bodyClass}: a dark-marked object has no paper`).toBe(false);
            expect(darkFrame.matches(PAPER_CLASSIC), `${bodyClass}: a dark-marked object has no paper`).toBe(false);
         }
      }

      // the light shell gets no paper
      const doc = wizardPage("viz-classic", "");
      doc.documentElement.className = "";
      const frame = doc.querySelector("#light .object-border");
      expect(frame.matches(PAPER) || frame.matches(PAPER_CLASSIC), "a light shell paper").toBe(false);
   });

   it("counts specificity as the spec needs it", () => {
      expect(specificity(":root.shell-dark :is(.a, .b .c)")).toEqual([0, 4, 0]);
      expect(specificity(":where(.a .b) .c")).toEqual([0, 1, 0]);
      expect(specificity(".a:not(.b, [x=\"y\"]) > *")).toEqual([0, 2, 0]);
      expect(specificity("body.a vs-x")).toEqual([0, 1, 2]);
      expect(withoutWhere(".a :where(.b:not(.c)) > .d")).toBe(".a  > .d");
   });
});
