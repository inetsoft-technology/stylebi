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

import { encapsulateStyle, parseTemplate } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { mkdtempSync, readdirSync, readFileSync, rmSync, statSync } from "fs";
import { tmpdir } from "os";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// On a dark dashboard the composer pane carries one signal, the class composer-surface--dark, bound from the
// dashboard's guide-line colour on #vsPane. The partial _composer-follow-dashboard.scss reads it, and every
// rule there is gated and scoped to the authoring roots. This spec guards the signal, the grid tokens and the
// host structure the line's badge rules rely on.

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

function scssFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? scssFiles(p) : p.endsWith(".scss") ? [p] : [];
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

// component stylesheets compiled by the sass command line in a node child process (as
// shell-palette.spec.ts does: sass's JS API refuses to compile under jsdom), CSS comments stripped. One sass
// process compiles every file the specs read (sass's many-to-many form, input:output), in beforeAll: a child
// process per file inside one test can exceed vitest's default 5 s timeout on a loaded machine.
const compiled = new Map<string, string>();
const compileAll = (files: string[]): void => {
   const pending = [...new Set(files)].filter(f => !compiled.has(f));

   if(pending.length === 0) {
      return;
   }

   const web = join(src, "..", "..", "..");
   const out = mkdtempSync(join(tmpdir(), "composer-follow-"));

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

// the declarations every rule naming exactly `selector` applies to it, in source order
const declarationsOf = (css: string, selector: string): string =>
   rules(css).filter(r => r.selectors.includes(selector)).map(r => r.body).join(";");

// the stylesheet text without its block and line comments
const stripComments = (text: string): string => text.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/mg, "");

const OVERLAY = join(__dirname, "_composer-overlay.scss");
const GLOBAL = join(src, "global.scss");
const EDITOR = join(app, "composer/gui/vs/editor");
const PANE_HTML = join(EDITOR, "viewsheet-pane.component.html");
const PANE_TS = join(EDITOR, "viewsheet-pane.component.ts");
const BINDING = `[class.composer-surface--dark]="isDarkSurface"`;
const SNAP_GRID_STYLE = join(app, "composer/gui/vs/snap-grid-style.ts");
// GuiTool.getContrastColor's light return; only snap-grid-style.ts compares against it
const LIGHT_GUIDE_LITERALS = [`'#ffffff'`, `"#ffffff"`];

const PARTIAL = join(__dirname, "_composer-follow-dashboard.scss");
const EDITABLE = join(EDITOR, "editable-object-container.component.scss");
const CHART = join(app, "graph/objects/chart-area.component.scss");
const PAGE_BREAK = join(app, "vsobjects/objects/page-break/vs-page-break.component.scss");
const PANE_SCSS = join(EDITOR, "viewsheet-pane.component.scss");
// the composer's in-place text editor: auto-complete-text, inside vs-text
const AUTO_TEXT = join(app, "widget/auto-complete");
const AUTO_TEXT_HTML = join(AUTO_TEXT, "auto-complete-text.component.html");
const AUTO_TEXT_SCSS = join(AUTO_TEXT, "auto-complete-text.component.scss");
const VS_TEXT = join(app, "vsobjects/objects/output/text");
const VS_TEXT_SCSS = join(VS_TEXT, "vs-text.component.scss");

// the partial's prefixes: the canvas (the pane class), the binding editor (its own mark), and the fragment
// that leaves an object inside a classic or light embedded-object container as it is today
const CANVAS = ":root:where(:not(.custom-theme)) .vs-pane.composer-surface--dark";
const BINDING_EDITOR = ":root:where(:not(.custom-theme)) .binding-editor .object-view .viz-dark";
const SKIP_INNER = ":not(.vs-object-parent-container:not(.viz-modern.viz-dark) *)";
const canvasObject = (x: string) => `${CANVAS} .viz-modern ${x}${SKIP_INNER}`;
// the editable-object-container template, parsed once per test: its nodes and the helpers that read them
const parseEditorTemplate = () => {
   const { nodes, errors } = parseTemplate(read(join(EDITOR, "editable-object-container.component.html")),
                                           "editable-object-container.component.html");
   expect(errors, "template parses").toBeNull();
   const name = (n: any): string => n.name ?? n.tagName ?? "";
   // an element, seen through its structural directive (*ngIf wraps it in a Template node)
   const unwrap = (n: any): any => n.constructor.name === "Template" && name(n) !== "ng-template" ? n.children[0] : n;
   const elements = (list: any[]): any[] => list.map(unwrap).filter(n => n.constructor.name === "Element");
   const classOf = (n: any): string => n.attributes.find((a: any) => a.name === "class")?.value ?? "";
   const has = (n: any, cls: string): boolean => classOf(n).split(/\s+/).includes(cls);
   return { nodes, name, elements, has };
};

// the canvas's object lock: a shape (rectangle, oval) keeps today's lock, as its own fill is white by default.
// The source writes the attribute values quoted; the compiled selector drops the quotes.
const LOCK_HOST = ".viz-modern:not([data-type=VSRectangle]):not([data-type=VSOval]) > .lock-icon";
const CANVAS_LOCK = `${CANVAS} ${LOCK_HOST}${SKIP_INNER}`;
// the same for the script, condition and setting badges, which sit on the object's own fill too
const BADGE_HOST = ".viz-modern:not([data-type=VSRectangle]):not([data-type=VSOval]) > :is(.script-icon-position, .condition-icon-position)";
const CANVAS_BADGES = `${CANVAS} ${BADGE_HOST}${SKIP_INNER}`;
const editorObject = (x: string) => `${BINDING_EDITOR} ${x}`;
const lineRule = (fragment: string) => `${CANVAS} ${fragment}`;
// the editor with no fill of its own and light text takes the dark surface; the template marks both cases
const TEXT_EDITOR = `${CANVAS} auto-complete-text .component-input.component-input--no-fill.component-input--light-text`;
const NO_FILL = `[class.component-input--no-fill]="!model.background"`;
const LIGHT_TEXT = `[class.component-input--light-text]="lightText"`;
const isCanvasObject = (s: string) => s.startsWith(`${CANVAS} .viz-modern`) && /^[ :]/.test(s.slice(`${CANVAS} .viz-modern`.length));
const isEditor = (s: string) => s.startsWith(`${BINDING_EDITOR} `);
const isLine = (s: string) => s.startsWith(`${CANVAS} `) && !isCanvasObject(s);
const isLineFragment = (s: string) => s.includes(".line-icons-position") || s.includes("editable-object-container >");

const BUTTON = ":is(.editor-overlay, .empty-chart__action) button.form-control";
const BUTTON_BORDER = `${BUTTON}:not(:focus)`;
const ZONE = ".chart-area__axis-surface:not(.chart-area__axis-surface--static):not(.bd-selected)";
const BADGES = ":is(.script-icon-position, .condition-icon-position)";
const GLYPHS = ":is(.lock-icon, .script-icon-position, .condition-icon-position)";
const LINE_GLYPH = ".line-icons-position i";
const LINE_LOCK = ".line-icons-position .lock-icon";
const LINE_SETTING = "editable-object-container > .script-icon-position";

// each declaration: the object's bare X, or the line rule's fragment, the property and its value on a dark
// dashboard
const CANVAS_ONLY_RULES: [selector: string, property: string, value: string][] = [
   [CANVAS_LOCK, "background", "var(--inet-viz-surface-dark)"],
   [CANVAS_LOCK, "opacity", "0.8"],
   [CANVAS_LOCK, "--inet-icon-color", "var(--inet-viz-text-dark)"],
   [CANVAS_BADGES, "background", "var(--inet-viz-surface-dark)"],
   [CANVAS_BADGES, "--inet-icon-color", "var(--inet-viz-text-dark)"],
];

// the binding editor's lock, badge and glyph rules (the editor shows no shapes)
const EDITOR_ONLY_RULES: [selector: string, property: string, value: string][] = [
   [editorObject(".lock-icon"), "background", "var(--inet-viz-surface-dark)"],
   [editorObject(".lock-icon"), "opacity", "0.8"],
   [editorObject(BADGES), "background", "var(--inet-viz-surface-dark)"],
   [editorObject(GLYPHS), "--inet-icon-color", "var(--inet-viz-text-dark)"],
];

const OBJECT_RULES: [selectorFragment: string, property: string, value: string][] = [
   [".editor-overlay", "background", "transparent"],
   [BUTTON, "background-color", "var(--inet-viz-surface-dark)"],
   [BUTTON, "color", "var(--inet-viz-text-dark)"],
   [BUTTON_BORDER, "border-color", "var(--inet-viz-text-subtle-dark)"],
   [".chart-area__empty-surface", "background", "var(--inet-viz-surface-dark)"],
   [".chart-area__empty-surface", "border-color", "var(--inet-viz-hairline-dark)"],
   [ZONE, "background", "transparent"],
   [LINE_GLYPH, "--inet-icon-color", "var(--inet-viz-text-dark)"],
   [LINE_LOCK, "background", "var(--inet-viz-surface-dark)"],
   [LINE_LOCK, "opacity", "0.8"],
   [LINE_SETTING, "background", "var(--inet-viz-surface-dark)"],
   [LINE_SETTING, "--inet-icon-color", "var(--inet-viz-text-dark)"],
];

// the page break and the intro card sit on the pane itself, so their rules need the pane class alone
const INTRO = ".intro";
const PAGE_TEXT = "vs-page-break .text";
const INTRO_CARD = `${INTRO} .intro-content`;
const INTRO_TEXT = `${INTRO} .intro-content--muted`;
const INTRO_ICONS = `${INTRO} .intro-content i`;
// the properties that compete with a partial property on the same element: shorthands and longhands together, and
// the icon colour with the colour it draws in
const FAMILIES: Record<string, string[]> = {
   "background": ["background", "background-color"],
   "background-color": ["background", "background-color"],
   "border-color": ["border", "border-color"],
   "color": ["color"],
   "--inet-icon-color": ["--inet-icon-color", "color"],
};

const SURFACE_RULES: [selectorFragment: string, property: string, value: string][] = [
   [PAGE_TEXT, "color", "var(--inet-viz-text-dark)"],
   [INTRO_CARD, "background", "var(--inet-viz-surface-dark)"],
   [INTRO_CARD, "border-color", "var(--inet-viz-hairline-dark)"],
   [INTRO_TEXT, "color", "var(--inet-viz-text-dark)"],
   [INTRO_ICONS, "--inet-icon-color", "var(--inet-viz-text-dark)"],
];

const OBJECT_CLASSES = /\.(editor-overlay|empty-chart__action|chart-area__empty-surface|chart-area__axis-surface)(?![\w-])/;
const BADGE_CLASSES = /\.(lock-icon|script-icon-position|condition-icon-position)(?![\w-])/;
const isObjectSelector = (s: string) => OBJECT_CLASSES.test(s) || BADGE_CLASSES.test(s) && !isLineFragment(s);

// whether a declaration block sets `property` to `value`, whitespace ignored
const declares = (body: string, property: string, value: string): boolean => body.split(";").some(d => {
   const colon = d.indexOf(":");
   return colon > 0 && d.slice(0, colon).trim() === property
      && d.slice(colon + 1).replace(/\s+/g, "") === value.replace(/\s+/g, "");
});

// the properties a declaration block sets
const propertiesOf = (body: string): string[] => [...body.matchAll(/(?:^|;)\s*(-*[a-zA-Z][\w-]*)\s*:/g)].map(m => m[1]);

// the last value a declaration block gives `property`, or ABSENT; the property must start a declaration,
// so `background` does not read `background-color`
const ABSENT = "absent";
const valueOf = (declarations: string, property: string): string => {
   const found = [...declarations.matchAll(new RegExp(String.raw`(?:^|[;\s])${escape(property)}\s*:\s*([^;]+)`, "g"))];
   return found.length === 0 ? ABSENT : found[found.length - 1][1].trim();
};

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

// the last compound of a selector: the element the rule sets
function subject(selector: string): string {
   let depth = 0;
   let start = 0;

   for(let i = 0; i < selector.length; i++) {
      const c = selector[i];

      if(c === "(" || c === "[") {
         depth++;
      }
      else if(c === ")" || c === "]") {
         depth--;
      }
      else if(depth === 0 && " >+~".includes(c)) {
         start = i + 1;
      }
   }

   return selector.slice(start);
}

// a class name, or "<i>" for the element type i
const hasClass = (selector: string, cls: string) => cls === "<i>"
   ? /^i(?![\w-])/.test(selector)
   : new RegExp(String.raw`\.${escape(cls)}(?![\w-])`).test(selector);

// every element the partial sets, with the selectors that reach it and the component classes whose rules set
// the same element today (the button's competitors are the global .form-control rules)
const ELEMENTS: [element: string, selectors: string[], file: string, classes: string[]][] = [
   ["the scrim", [canvasObject(".editor-overlay"), editorObject(".editor-overlay")], EDITABLE, ["editor-overlay"]],
   ["the button", [BUTTON, BUTTON_BORDER].flatMap(x => [canvasObject(x), editorObject(x)]), GLOBAL, []],
   ["the card", [canvasObject(".chart-area__empty-surface"), editorObject(".chart-area__empty-surface")], CHART,
    ["chart-area__empty-surface"]],
   ["the zones", [canvasObject(ZONE), editorObject(ZONE)], CHART, ["chart-area__axis-surface"]],
   ["the badges", [CANVAS_BADGES, editorObject(BADGES), editorObject(GLYPHS)], EDITABLE,
    ["script-icon-position", "condition-icon-position"]],
   ["the lock", [CANVAS_LOCK, editorObject(".lock-icon"), editorObject(GLYPHS)], EDITABLE, ["lock-icon"]],
   ["the line's badges", [LINE_GLYPH, LINE_LOCK, LINE_SETTING].map(lineRule), EDITABLE,
    ["lock-icon", "script-icon-position"]],
];

// the page break and the intro card: the component rules that set the same element today
const SURFACE_ELEMENTS: [element: string, selectors: string[], file: string, classes: string[]][] = [
   ["the page break's text", [lineRule(PAGE_TEXT)], PAGE_BREAK, ["text"]],
   // the card and the muted text sit on one element, so a rule for either class competes with both
   ["the intro card", [lineRule(INTRO_CARD)], PANE_SCSS, ["intro-content", "intro-content--muted"]],
   ["the intro text", [lineRule(INTRO_TEXT)], PANE_SCSS, ["intro-content", "intro-content--muted"]],
   ["the intro icons", [lineRule(INTRO_ICONS)], PANE_SCSS, ["<i>"]],
];

// a member that sets the form control itself: it ends in .form-control, plus any pseudo-classes or attributes
const FORM_CONTROL = /\.form-control(?:\[[^\]]*\]|:[\w-]+(?:\((?:[^()]|\([^()]*\))*\))?)*$/;
const BUTTON_PROPERTIES = ["background-color", "background", "color", "border-color", "border"];

// the declarations of `properties` in a rule body that carry !important
const importantIn = (body: string, properties: string[]): string[] => body.split(";")
   .filter(d => d.includes(":") && properties.includes(d.slice(0, d.indexOf(":")).trim()) && /!\s*important/.test(d))
   .map(d => d.trim());

// A direct `color` on an element whose glyph takes --inet-icon-color beats the inherited custom property
// whatever the partial's specificity. Returns the component rules and the global rules (other than the ineticons
// base rule: the .ineticons list with color: var(--inet-icon-color)) whose subject carries one of the classes and sets color.
// each badge is one <i> that also carries a glyph class; the colour guard covers these classes too. The
// template test below keeps the list in step with editable-object-container.component.html.
const GLYPH_CLASSES = ["javascript-icon", "setting-icon", "condition-icon", "locked-icon"];
const BADGE_CLASS_NAMES = ["lock-icon", "script-icon-position", "condition-icon-position"];

const colorCompetitors = (componentCss: string, globalCss: string, classes: string[], own: (r: Rule) => boolean): string[] => {
   const carries = (r: Rule) => r.selectors.filter(s => classes.some(c => hasClass(subject(s), c)));
   const sets = (r: Rule) => propertiesOf(r.body).includes("color");
   const fromComponent = rules(componentCss).filter(sets).flatMap(r => carries(r).map(s => `component ${s}`));
   const fromGlobal = rules(globalCss).filter(r => !own(r) && sets(r) && !(r.selectors.includes(".ineticons") && declares(r.body, "color", "var(--inet-icon-color)")))
      .flatMap(r => carries(r).map(s => `global ${s}`));
   return [...fromComponent, ...fromGlobal];
};

// every .html file under dir
function htmlFiles(dir: string): string[] {
   return readdirSync(dir).flatMap(name => {
      const p = join(dir, name);
      return statSync(p).isDirectory() ? htmlFiles(p) : p.endsWith(".html") ? [p] : [];
   });
}

describe("composer follows the dashboard", () => {
   // one sass process for every file the spec compiles; global.scss is the slowest, as the button's
   // competitors need _variables
   beforeAll(() => {
      const started = Date.now();
      compileAll([PARTIAL, GLOBAL, EDITABLE, CHART, PAGE_BREAK, PANE_SCSS, AUTO_TEXT_SCSS, VS_TEXT_SCSS]);
      console.log(`composer-follow-dashboard beforeAll: compiled in ${Date.now() - started} ms`);
   });

   it("paneClassFromGuideLineColor", () => {
      const html = read(PANE_HTML);
      const tag = html.match(/<[a-z-]+\s[^>]*#vsPane[^>]*>/)?.[0];
      expect(tag, "the opening tag of #vsPane").toBeDefined();
      expect(tag, "the pane class is bound on #vsPane").toContain(BINDING);
      expect(html.split(BINDING), "bound once in the file").toHaveLength(2);
      expect(read(PANE_TS), "the pane's getter goes through the one predicate")
         .toMatch(/get isDarkSurface\(\): boolean \{\s*return isDarkGuideLine\(this\.guideLineColor\);\s*\}/);
      expect(read(join(app, "composer/gui/vs/layouts/layout-pane.component.html")), "the layout pane is inside .vs-pane")
         .not.toContain("composer-surface--dark");
   });

   it("onlyOneBinding", () => {
      const texts = htmlFiles(app).map((f): [string, string] => [f, read(f)]);
      const uses = texts.filter(([, text]) => text.includes("composer-surface--dark")).map(([f]) => f);
      expect(uses, "composer-surface--dark appears in one template").toEqual([PANE_HTML]);
      expect(read(PANE_HTML).split("composer-surface--dark"), "once").toHaveLength(2);

      for(const f of [PANE_HTML, PANE_TS]) {
         for(const literal of LIGHT_GUIDE_LITERALS) {
            expect(read(f), `${f}: no ${literal} comparison`).not.toContain(literal);
         }
      }

      const snapGridStyle = read(SNAP_GRID_STYLE);
      expect(LIGHT_GUIDE_LITERALS.map(l => snapGridStyle.split(l).length - 1).reduce((a, n) => a + n, 0),
         "the literal occurs once, in the predicate").toBe(1);
      expect(snapGridStyle, "the predicate compares it")
         .toMatch(/export function isDarkGuideLine\(guideLineColor: string\): boolean \{\s*return guideLineColor === "#ffffff";\s*\}/);

      for(const [f, text] of texts) {
         expect(text, `${f}: no line class`).not.toContain("line-icons-position--viz-dark");
         expect(text, `${f}: no line class`).not.toContain("line-setting-icon--viz-dark");
      }
   });

   it("gridTokensInTheGatedBlock", () => {
      const text = stripComments(read(OVERLAY));
      const selector = ":root:where(:not(.custom-theme)) :is(.vs-pane, .binding-editor .object-view)";
      const region = block(text, new RegExp(String.raw`^${escape(selector)}\s*\{`, "m"));
      const all = scssFiles(src).map(f => stripComments(read(f))).join("\n");

      for(const [token, value] of [["light", "#999"], ["dark", "#FFFFFF4D"]]) {
         const name = `--inet-composer-snap-grid-${token}`;
         const declaration = new RegExp(String.raw`${escape(name)}\s*:`, "g");
         expect(all.match(declaration) ?? [], `${name}: declared once in all stylesheets`).toHaveLength(1);
         expect(region.match(new RegExp(String.raw`${escape(name)}\s*:\s*${escape(value)}\s*;`, "g")) ?? [],
            `${name}: ${value}, once in the authoring-roots block`).toHaveLength(1);
      }
   });

   it("followPartialIsImported", () => {
      const lines = read(GLOBAL).split(/\r?\n/);
      const overlay = lines.indexOf("@import './scss/composer-overlay';");
      expect(overlay, "the overlay import").toBeGreaterThan(-1);
      expect(lines[overlay + 1]).toBe("@import './scss/composer-follow-dashboard';");
   });

   // the child selectors for the line's badges need the badges to be the host's direct children
   it("lineItemsAreHostChildren", () => {
      const { nodes, name, elements, has } = parseEditorTemplate();

      const lineHost = nodes.find((n: any) => n.constructor.name === "Template" && name(n) === "ng-template"
         && n.inputs.some((i: any) => i.name === "ngIf" && String(i.value.source).includes("== 'VSLine'")));
      expect(lineHost, "the VSLine ng-template is a root node").toBeDefined();
      const kids = elements((lineHost as any).children);
      expect(kids.some(k => name(k) === "i" && has(k, "setting-icon") && has(k, "script-icon-position")),
         "the setting badge is a direct child").toBe(true);
      expect(kids.some(k => name(k) === "div" && has(k, "line-icons-position")),
         "div.line-icons-position is a direct child").toBe(true);

      const root = elements(nodes).find(n => name(n) === "div" && has(n, "object-editor") && has(n, "outline-highlight"));
      expect(root, "div.object-editor.outline-highlight is a root node").toBeDefined();
   });

   it("objectRulesMirrorTheLightCase", () => {
      const all = rules(compile(PARTIAL));
      const count = (selector: string, property: string, value: string): number =>
         all.filter(r => r.selectors.includes(selector) && declares(r.body, property, value)).length;

      for(const [fragment, property, value] of OBJECT_RULES) {
         if(isLineFragment(fragment)) {
            expect(count(lineRule(fragment), property, value), `line rule ${fragment}: ${property}: ${value}`).toBe(1);
         }
         else {
            expect(count(canvasObject(fragment), property, value), `canvas rule ${fragment}: ${property}: ${value}`)
               .toBe(1);
            expect(count(editorObject(fragment), property, value), `editor rule ${fragment}: ${property}: ${value}`)
               .toBe(1);
         }
      }

      for(const [selector, property, value] of [...CANVAS_ONLY_RULES, ...EDITOR_ONLY_RULES]) {
         expect(count(selector, property, value), `${selector}: ${property}: ${value}`).toBe(1);
      }
   });

   // a shape's lock and badges sit on the shape's own fill, which the signal can't see; the canvas rules exclude the
   // shapes with chained :not() and reach the badges as direct children (a descendant form would let an outer
   // modern container, an embedded viewsheet, re-admit a shape inside it)
   it("shapesKeepTheirBadges", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors);
      const source = stripComments(read(PARTIAL));
      const objectLocks = selectors.filter(s => isCanvasObject(s) && s.includes("lock-icon"));
      expect(objectLocks, "one canvas object lock selector").toEqual([CANVAS_LOCK]);
      expect(source, "the lock's chained :not() and child combinator").toContain(
         '.viz-modern:not([data-type="VSRectangle"]):not([data-type="VSOval"]) > .lock-icon#{$skip-inner} {');

      const objectBadges = selectors.filter(s => isCanvasObject(s) && /script-icon-position|condition-icon-position/.test(s));
      expect(objectBadges, "one canvas object badge selector, for the fill rule and the glyph rule")
         .toEqual([CANVAS_BADGES, CANVAS_BADGES]);
      const sourceBadges = '.viz-modern:not([data-type="VSRectangle"]):not([data-type="VSOval"]) > '
         + ":is(.script-icon-position, .condition-icon-position)#{$skip-inner} {";
      expect(source.split(sourceBadges).length - 1, "the badges' chained :not() and child combinator, in both rules")
         .toBe(2);

      // no other canvas rule reaches a lock: the glyph rule no longer lists it, and the line's lock is its own rule
      for(const s of selectors.filter(x => x.startsWith(CANVAS) && x !== CANVAS_LOCK && x.includes("lock-icon"))) {
         expect(s, "the line's lock only").toBe(lineRule(LINE_LOCK));
      }

      // the template: the lock and the badges are direct children of the modern object-editor, which carries the type
      const { nodes, name, elements, has } = parseEditorTemplate();
      const root = elements(nodes).find(n => name(n) === "div" && has(n, "object-editor") && has(n, "outline-highlight"));
      expect(root, "div.object-editor.outline-highlight is a root node").toBeDefined();
      // the binding kinds: 1 is [attr.x], 2 is [class.x]
      const bound = (type: number, n: string, source?: string) => (root as any).inputs.some((i: any) =>
         i.type === type && i.name === n && (source === undefined || String(i.value.source).trim() === source));
      expect(bound(2, "viz-modern"), "the object-editor carries class.viz-modern").toBe(true);
      // the shape exclusions match this value
      expect(bound(1, "data-type", "vsObject.objectType"), "[attr.data-type] is bound to vsObject.objectType")
         .toBe(true);
      const kids = elements((root as any).children);
      expect(kids.some(k => name(k) === "i" && has(k, "lock-icon")), "the lock is a direct child").toBe(true);
      expect(kids.some(k => name(k) === "i" && has(k, "javascript-icon") && has(k, "script-icon-position")),
         "the script badge is a direct child").toBe(true);
      expect(kids.some(k => name(k) === "i" && has(k, "setting-icon") && has(k, "script-icon-position")),
         "the setting badge is a direct child").toBe(true);
      expect(kids.some(k => name(k) === "i" && has(k, "condition-icon-position")),
         "the condition badge is a direct child").toBe(true);
   });

   it("pageBreakLineKeepsTodaysColour", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors);
      expect(selectors.filter(s => /vs-page-break/.test(s)), "only the label rule").toEqual([lineRule(PAGE_TEXT)]);
   });

   it("objectRulesNeedVizModern", () => {
      const all = rules(compile(PARTIAL));
      const objects = all.filter(r => r.selectors.some(isObjectSelector));
      expect(objects.length, "the partial has object rules").toBeGreaterThan(0);

      for(const rule of objects) {
         expect(rule.selectors, `${rule.selectors.join(", ")}: one selector per rule`).toHaveLength(1);
         expect(isCanvasObject(rule.selectors[0]) || isEditor(rule.selectors[0]),
            `${rule.selectors[0]}: a canvas object rule or an editor rule`).toBe(true);
      }

      for(const rule of all) {
         const canvas = rule.selectors.some(s => s.startsWith(CANVAS));
         const editor = rule.selectors.some(s => s.startsWith(BINDING_EDITOR));
         expect(canvas && editor, `${rule.selectors.join(", ")}: the canvas and the editor are separate rules`)
            .toBe(false);
      }

      for(const selector of all.flatMap(r => r.selectors).filter(s => s.startsWith(CANVAS) && isObjectSelector(s))) {
         expect(isCanvasObject(selector), `${selector}: needs the .viz-modern prefix`).toBe(true);
      }
   });

   it("objectRulesSkipClassicInnerObjects", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors);
      const canvas = selectors.filter(isCanvasObject);
      const editor = selectors.filter(isEditor);
      const line = selectors.filter(isLine);
      expect(canvas.length, "canvas object selectors").toBeGreaterThan(0);
      expect(editor.length, "editor selectors").toBeGreaterThan(0);
      expect(line.length, "line selectors").toBeGreaterThan(0);

      for(const selector of canvas) {
         expect(selector.endsWith(SKIP_INNER), `${selector}: skips an object inside a classic or light container`)
            .toBe(true);
      }

      for(const selector of [...editor, ...line]) {
         expect(selector, `${selector}: no fragment`).not.toContain("vs-object-parent-container");
      }
   });

   it("lineRulesNeedNoMark", () => {
      const lines = rules(compile(PARTIAL)).flatMap(r => r.selectors).filter(isLineFragment);
      expect(lines.length, "the partial has line rules").toBeGreaterThan(0);

      for(const selector of lines) {
         expect(selector.startsWith(`${CANVAS} `), `${selector}: on the pane class`).toBe(true);
         expect(selector, `${selector}: no object mark`).not.toContain(".viz-modern");
         expect(selector, `${selector}: no object mark`).not.toContain(".viz-dark");
      }
   });

   it("zonesKeepTheirHoverAndStaticLooks", () => {
      const zones = rules(compile(PARTIAL)).flatMap(r => r.selectors).filter(s => s.includes(".chart-area__axis-surface"));
      expect(zones.length, "the partial has zone selectors").toBeGreaterThan(0);

      for(const selector of zones) {
         expect(selector, `${selector}: the static zones keep their look`)
            .toContain(":not(.chart-area__axis-surface--static)");
         expect(selector, `${selector}: the drag-over state keeps its look`).toContain(":not(.bd-selected)");
      }
   });

   it("noTintOnDark", () => {
      const css = compile(PARTIAL);
      const zones = rules(css).filter(r => r.selectors.some(s => s.includes(".chart-area__axis-surface")));
      expect(zones.length, "a rule names the zones").toBeGreaterThan(0);

      for(const rule of zones) {
         expect(valueOf(rule.body, "background"), `${rule.selectors.join(", ")}: no tint`).toBe("transparent");
      }

      expect(css, "no tint anywhere in the partial").not.toContain("color-mix");
   });

   it("scrimIsTransparent", () => {
      const all = rules(compile(PARTIAL));

      for(const selector of [canvasObject(".editor-overlay"), editorObject(".editor-overlay")]) {
         const rule = all.filter(r => r.selectors.includes(selector));
         expect(rule, selector).toHaveLength(1);
         expect(valueOf(rule[0].body, "background"), selector).toBe("transparent");
      }
   });

   it("surfaceRulesMirrorTheLightCase", () => {
      const all = rules(compile(PARTIAL));
      const count = (selector: string, property: string, value: string): number =>
         all.filter(r => r.selectors.includes(selector) && declares(r.body, property, value)).length;

      for(const [fragment, property, value] of SURFACE_RULES) {
         expect(count(lineRule(fragment), property, value), `surface rule ${fragment}: ${property}: ${value}`).toBe(1);
      }
   });

   // owner r5 Q18: the page break and the intro card are not inside an embedded-object container
   it("backgroundRulesCarryNoFragment", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors)
         .filter(s => /(?:^|[\s>])vs-page-break(?![\w-])/.test(s) || hasClass(s, "intro"));
      expect(selectors.length, "the partial has page break and intro selectors").toBeGreaterThan(0);

      for(const selector of selectors) {
         expect(selector, `${selector}: no fragment`).not.toContain("vs-object-parent-container");
      }
   });

   it("rulesOnlyOnGatedAuthoringRoots", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors);
      expect(selectors.length, "the partial has rules").toBeGreaterThan(0);

      for(const selector of selectors) {
         expect(selector.startsWith(":root:where(:not(.custom-theme))"), `${selector}: gated`).toBe(true);
         expect(selector.includes(".vs-pane.composer-surface--dark") || selector.includes(".binding-editor .object-view .viz-dark"),
            `${selector}: on an authoring root`).toBe(true);
         expect(selector, `${selector}: not under the dark shell`).not.toContain(".shell-dark");
      }
   });

   // the guard for the glyph colour bites: a direct color on the badges, the lock or the line's badges is found,
   // in the component stylesheet and in global.css, and the ineticons base rule is the only one let through
   it("directColorGuardBites", () => {
      const none = () => false;
      const base = ".ineticons, .lock-icon { color: var(--inet-icon-color); }";
      const classes = ["lock-icon", "script-icon-position"];

      expect(colorCompetitors(".other { top: 0; }", base, classes, none), "today's shape passes").toEqual([]);
      expect(colorCompetitors("[_ngcontent-c1] .lock-icon { color: red; }", base, classes, none))
         .toEqual(["component [_ngcontent-c1] .lock-icon"]);
      expect(colorCompetitors(".other { top: 0; }", `${base} .script-icon-position { color: red; }`, classes, none))
         .toEqual(["global .script-icon-position"]);
      expect(colorCompetitors(".other { top: 0; }", ".lock-icon { color: var(--inet-icon-color); }", classes, none),
         "only the ineticons base rule is let through").toEqual(["global .lock-icon"]);
      expect(colorCompetitors(".other { top: 0; }", ".lock-icon { color: red; }", classes, () => true),
         "the partial's own rules are skipped").toEqual([]);
   });

   it("glyphClassesAreGuardedToo", () => {
      const base = ".ineticons, .lock-icon, .setting-icon { color: var(--inet-icon-color); }";
      const all = ["lock-icon", ...GLYPH_CLASSES];

      expect(colorCompetitors(".other { top: 0; }", base, all, () => false), "today's shape passes").toEqual([]);
      expect(colorCompetitors(".setting-icon[_ngcontent-c1] { color: red; }", base, all, () => false))
         .toEqual(["component .setting-icon[_ngcontent-c1]"]);
      expect(colorCompetitors(".other { top: 0; }", `${base} .condition-icon { color: red; }`, all, () => false))
         .toEqual(["global .condition-icon"]);
   });

   // the glyph classes the guard adds are exactly those the template puts on the badges' <i>
   it("glyphClassesMatchTheTemplate", () => {
      const html = read(join(EDITOR, "editable-object-container.component.html"));
      const found = new Set<string>();

      for(const m of html.matchAll(/<i\s+class="([^"]*)"/g)) {
         const names = m[1].split(/\s+/).filter(n => n.length > 0);

         if(names.some(n => BADGE_CLASS_NAMES.includes(n))) {
            names.filter(n => !BADGE_CLASS_NAMES.includes(n) && n !== "disable-actions").forEach(n => found.add(n));
         }
      }

      expect([...found].sort(), "the glyph classes on the badges' <i>").toEqual([...GLYPH_CLASSES].sort());
   });

   it("importantGuardBites", () => {
      expect(importantIn("background: red !important; color: blue", ["background"])).toEqual(["background: red !important"]);
      expect(importantIn("background: red; color: blue ! important", ["background"])).toEqual([]);
      expect(importantIn("background: red; color: blue ! important", ["color"])).toEqual(["color: blue ! important"]);
   });

   it("specificityHelperCounts", () => {
      expect(specificity(".a[_ngcontent-c1]")).toEqual([0, 2, 0]);
      expect(specificity(":root:where(:not(.x)) :is(.a, .b .c)")).toEqual([0, 3, 0]);
      expect(specificity("button.form-control:focus")).toEqual([0, 2, 1]);
      expect(specificity(":root .a.b x-y > .c")).toEqual([0, 4, 1]);
      expect(specificity(".a:not(.b:not(.c) *)")).toEqual([0, 3, 0]);
      expect(specificity(".a:not(.b:not(.c.d) *)")).toEqual([0, 4, 0]);
   });

   // every partial selector the elements list beats the component rules it competes with; returns the selectors proved
   // perProperty: a component rule competes only if it sets a property in the same family as the partial's property
   // (the surface elements); a selector no component rule sets any such property for is listed in `unopposed`
   const prove = (elements: typeof ELEMENTS, perProperty = false, unopposed: string[] = []): Set<string> => {
      const partial = rules(compile(PARTIAL));
      const ownRule = (r: Rule) => r.selectors.some(s => s.startsWith(CANVAS) || s.startsWith(BINDING_EDITOR));
      const covered = new Set<string>();

      for(const [element, expected, file, classes] of elements) {
         const found = partial.filter(r => r.selectors.some(s => expected.includes(s)));
         expect(found.length, `${element}: the partial has a selector for it`).toBeGreaterThan(0);

         for(const rule of found) {
            for(const selector of rule.selectors.filter(s => expected.includes(s))) {
               covered.add(selector);
               let competitors: string[];
               // the competing rules, to check that none of the declarations counted is !important
               let counted: Rule[];
               let countedProperties: string[];

               if(perProperty) {
                  const component = rules(encapsulated(file));

                  for(const property of propertiesOf(rule.body)) {
                     const family = FAMILIES[property];
                     expect(family, `${selector}: ${property} has a competing family`).toBeDefined();
                     const sameRules = component.filter(r => propertiesOf(r.body).some(p => family.includes(p))
                        && r.selectors.some(s => classes.some(c => hasClass(subject(s), c))));
                     const same = sameRules.flatMap(r => r.selectors).filter(s => classes.some(c => hasClass(subject(s), c)));

                     for(const r of sameRules) {
                        expect(importantIn(r.body, family), `${selector} ${property}: no !important competitor`).toEqual([]);
                     }

                     if(same.length === 0) {
                        unopposed.push(`${selector} ${property}`);
                        continue;
                     }

                     const top = highest(same.map(specificity));
                     const own = specificity(selector);
                     expect(greater(own, top),
                        `${selector} ${property} (${own.join(",")}) beats ${same.find(s => specificity(s).join() === top.join())} (${top.join(",")})`)
                        .toBe(true);
                  }

                  continue;
               }

               if(file === GLOBAL) {
                  // the button: every global rule that sets the same property on a .form-control, the partial's
                  // own rules excluded; the focus border is exempt from the border rule
                  const properties = propertiesOf(rule.body).filter(p => BUTTON_PROPERTIES.includes(p));
                  const families = properties.flatMap(p => p === "background-color" || p === "background"
                     ? ["background-color", "background"]
                     : p === "border-color" || p === "border" ? ["border-color", "border"] : [p]);
                  const member = (s: string) => FORM_CONTROL.test(s)
                     && !(selector.includes(":not(:focus)") && s.includes(":focus"));
                  counted = rules(compile(GLOBAL))
                     .filter(r => !ownRule(r) && propertiesOf(r.body).some(p => families.includes(p))
                        && r.selectors.some(member));
                  competitors = counted.flatMap(r => r.selectors.filter(member));
                  countedProperties = families;
               }
               else {
                  // every rule for the element's class in the component stylesheet, as Angular scopes it
                  const component = rules(encapsulated(file));
                  const carries = (s: string) => classes.some(c => hasClass(subject(s), c));
                  competitors = component.flatMap(r => r.selectors).filter(carries);
                  counted = component.filter(r => r.selectors.some(carries));
                  countedProperties = propertiesOf(rule.body).flatMap(p => FAMILIES[p] ?? [p]);

                  // a partial rule that sets the glyph colour through --inet-icon-color: no direct colour on the
                  // element beats it
                  if(propertiesOf(rule.body).includes("--inet-icon-color")) {
                     expect(colorCompetitors(encapsulated(file), compile(GLOBAL), [...classes, ...GLYPH_CLASSES], ownRule),
                        `${selector}: no direct color competes with --inet-icon-color`).toEqual([]);
                  }
               }

               if(counted) {
                  for(const r of counted) {
                     expect(importantIn(r.body, countedProperties),
                        `${selector}: no !important competitor in ${r.selectors.join(", ")}`).toEqual([]);
                  }
               }

               expect(competitors.length, `${element}: today's rules are found`).toBeGreaterThan(0);
               const top = highest(competitors.map(specificity));
               const own = specificity(selector);
               expect(greater(own, top),
                  `${selector} (${own.join(",")}) beats ${competitors.find(s => specificity(s).join() === top.join())} (${top.join(",")})`)
                  .toBe(true);
            }
         }
      }

      return covered;
   };

   // the surface proof runs once, for both tests
   let surfaceProof: { proved: Set<string>; unopposed: string[] } | undefined;
   const proveSurface = () => {
      if(!surfaceProof) {
         const unopposed: string[] = [];
         surfaceProof = { proved: prove(SURFACE_ELEMENTS, true, unopposed), unopposed };
      }

      return surfaceProof;
   };

   // the text editor's fill is an inline style, which only !important beats; no stylesheet rule for the editor
   // sets a background with !important of its own. Returns the selector proved.
   const proveTextEditor = (): string => {
      const found = rules(compile(PARTIAL)).filter(r => r.selectors.includes(TEXT_EDITOR));
      expect(found, "one rule for the text editor").toHaveLength(1);
      expect(importantIn(found[0].body, ["background-color"]), "!important beats the inline background-color")
         .toHaveLength(1);

      for(const file of [AUTO_TEXT_SCSS, VS_TEXT_SCSS]) {
         for(const r of rules(encapsulated(file)).filter(x => x.selectors.some(s => hasClass(subject(s), "component-input")))) {
            expect(importantIn(r.body, ["background", "background-color"]), `${file}: no !important competitor`)
               .toEqual([]);
         }
      }

      return TEXT_EDITOR;
   };

   it("objectRulesOutrankTheComponents", () => {
      const partial = rules(compile(PARTIAL));
      const covered = new Set([...prove(ELEMENTS), ...proveSurface().proved, proveTextEditor()]);

      // no partial selector escapes the proof
      for(const selector of partial.flatMap(r => r.selectors)) {
         expect(covered.has(selector), `${selector}: proved against today's rules`).toBe(true);
      }
   });

   it("surfaceRulesOutrankTheComponents", () => {
      const { proved, unopposed } = proveSurface();

      for(const [fragment] of SURFACE_RULES) {
         expect(proved.has(lineRule(fragment)), `${fragment}: proved against today's rules`).toBe(true);
      }

      // no component rule sets these properties today: nothing to outrank, listed so a new competitor shows up here
      expect(unopposed.map(s => s.replace(`${CANVAS} `, "")).sort(), "properties no component rule sets").toEqual([
         "vs-page-break .text color",
         `${INTRO_ICONS} --inet-icon-color`,
      ].sort());
   });

   // a guard: the component rules keep today's values; passes before and after
   it("lightRulesUntouched", () => {
      const editable = compile(EDITABLE);
      const chart = compile(CHART);
      const same = (actual: string, expected: string) => expect(actual.replace(/\s+/g, "")).toBe(expected.replace(/\s+/g, ""));

      same(valueOf(declarationsOf(editable, ".editor-overlay"), "background"), "rgba(255,255,255,0.6)");
      same(valueOf(declarationsOf(chart, ".chart-area__empty-surface"), "background"), "var(--inet-shell-surface-default)");
      same(valueOf(declarationsOf(chart, ".chart-area__axis-surface"), "background"),
           "color-mix(in srgb, var(--inet-primary-soft-color) 40%, transparent)");

      for(const badge of [".script-icon-position", ".condition-icon-position"]) {
         same(valueOf(declarationsOf(editable, badge), "background"), "var(--inet-toolbar-bg-color)");
         same(valueOf(declarationsOf(editable, badge), "opacity"), "0.8");
      }

      const lock = declarationsOf(editable, ".lock-icon");
      expect(lock, "the lock rule exists").not.toBe("");
      expect(valueOf(lock, "background"), "the lock has no fill").toBe(ABSENT);
      expect(valueOf(lock, "background-color"), "the lock has no fill").toBe(ABSENT);
      expect(valueOf(lock, "opacity"), "the lock has no opacity").toBe(ABSENT);
   });

   // a guard: the page break and the intro card keep today's light values
   it("pageBreakAndIntroLightRulesUntouched", () => {
      const pageBreak = compile(PAGE_BREAK);
      const pane = compile(PANE_SCSS);
      const same = (actual: string, expected: string) => expect(actual.replace(/\s+/g, "")).toBe(expected.replace(/\s+/g, ""));

      same(valueOf(declarationsOf(pageBreak, ".line"), "background-color"), "#b3b3b3");
      same(valueOf(declarationsOf(pane, ".intro .intro-content"), "background"), "#f8fdef");
      same(valueOf(declarationsOf(pane, ".intro .intro-content"), "opacity"), "0.8");
   });

   // the in-place text editor is used in one template, the text object's; a guard, passes before and after
   it("editorOnlyInVsText", () => {
      const uses = htmlFiles(app).filter(f => read(f).includes("<auto-complete-text"));
      expect(uses, "<auto-complete-text appears in one template").toEqual([join(VS_TEXT, "vs-text.component.html")]);
      expect(read(uses[0]).split("<auto-complete-text"), "once").toHaveLength(2);
   });

   it("editorFollowsTheDarkPane", () => {
      const all = rules(compile(PARTIAL));
      const editorRules = all.filter(r => r.selectors.some(s => s.includes("auto-complete-text")));
      expect(editorRules.map(r => r.selectors), "one gated rule for the editor").toEqual([[TEXT_EDITOR]]);
      expect(propertiesOf(editorRules[0].body), "it sets the fill only").toEqual(["background-color"]);
      expect(declares(editorRules[0].body, "background-color", "var(--inet-viz-surface-dark) !important"),
         "background-color: var(--inet-viz-surface-dark) !important").toBe(true);
      expect(proveTextEditor()).toBe(TEXT_EDITOR);
   });

   // an author's fill wins: the rule reaches only an editor the template marks as having no fill of its own
   it("authorBackgroundWins", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors).filter(s => s.includes("auto-complete-text"));
      expect(selectors.length, "the partial has an editor rule").toBeGreaterThan(0);

      for(const selector of selectors) {
         expect(hasClass(subject(selector), "component-input--no-fill"), `${selector}: needs the no-fill mark`)
            .toBe(true);
      }

      const html = read(AUTO_TEXT_HTML);
      const tag = html.match(/<div class="component-input"[^>]*>/)?.[0];
      expect(tag, "the editor's opening tag").toBeDefined();
      expect(tag, "the editor carries the mark").toContain(NO_FILL);
      expect(html.split(NO_FILL), "bound once in the file").toHaveLength(2);
      expect(tag, "the inline fill binding is unchanged")
         .toContain(`[style.background-color]="model.background == '' ? 'white' :  model.background"`);
   });

   // dark text keeps the white box: the rule reaches only an editor the template also marks as having light text
   // (#000000 on #252428 would be about 1.36:1, under 1.4.3 text 4.5:1, where on white it is 21:1)
   it("darkTextKeepsTheWhiteBox", () => {
      const selectors = rules(compile(PARTIAL)).flatMap(r => r.selectors).filter(s => s.includes("auto-complete-text"));
      expect(selectors.length, "the partial has an editor rule").toBeGreaterThan(0);

      // an editor with no fill but dark text carries only these classes; every class the rule's subject needs must
      // be among them for the rule to reach it
      const darkTextEditor = ["component-input", "component-input--no-fill"];

      for(const selector of selectors) {
         const needed = subject(selector).match(/\.[\w-]+/g)?.map(c => c.slice(1)) ?? [];
         expect(needed, `${selector}: needs the light-text mark`).toContain("component-input--light-text");
         expect(needed.every(c => darkTextEditor.includes(c)), `${selector}: does not reach a dark-text editor`)
            .toBe(false);
      }

      const html = read(AUTO_TEXT_HTML);
      const tag = html.match(/<div class="component-input"[^>]*>/)?.[0];
      expect(tag, "the editor carries the light-text mark").toContain(LIGHT_TEXT);
      expect(html.split(LIGHT_TEXT), "bound once in the file").toHaveLength(2);
   });
});
