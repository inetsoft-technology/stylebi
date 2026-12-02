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
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// Resize feedback on the composer canvas takes a two-tone pair (the PR8 stroke and halo) through the scoped
// tokens --inet-composer-resize-stroke and --inet-composer-resize-halo, declared in _composer-overlay.scss on
// the authoring roots only. The composer draws one overlay language, and the pair keeps resize feedback
// independent of the content under it. The viewer shares the components and keeps today's colours.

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
   const out = mkdtempSync(join(tmpdir(), "composer-resize-"));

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

// the value labels: the file, the compiled selector, the background property it uses, and today's colour
const LABELS: [file: string, selector: string, property: "background" | "background-color", today: "gray"][] = [
   [join(app, "graph/objects/chart-area.component.scss"), ".resize-label", "background", "gray"],
   [join(app, "vsobjects/objects/table/base-table.scss"), ".resize-label", "background", "gray"],
   [join(app, "vsobjects/objects/selection/vs-selection.component.scss"), ".resize-label", "background", "gray"],
   [join(app, "vsobjects/objects/selection/selection-list-cell.component.scss"), ".resize-label", "background", "gray"],
   [join(app, "vsobjects/objects/check-box/vs-compound.scss"), ".resize-label", "background", "gray"],
   [join(app, "vsobjects/objects/title/vs-title.component.scss"), ".row-resize-label", "background-color", "gray"],
   [join(app, "vsobjects/objects/title-cell/title-cell.component.scss"), ".row-resize-label", "background-color", "gray"],
   [join(app, "vsobjects/objects/calendar/vs-calendar.component.scss"), ".row-resize-label", "background-color", "gray"],
];

// the number of var(--inet-composer-resize-halo uses the stylesheets must have: eight labels, six lines
// and four preview frames
const MIN_HALO_USES = 18;

const BASE_TABLE = join(app, "vsobjects/objects/table/base-table.scss");
const CALC_LAYOUT = join(app, "vsview/view/vs-calc-table-layout.component.scss");
const CELL = join(app, "vsobjects/objects/table/vs-table-cell.component.scss");

// the six resize lines: the file, the compiled selector, and the colour each had before PR10
const LINES: [file: string, selector: string, today: string][] = [
   [join(app, "graph/objects/chart-area.component.scss"), ".chart__area-resizer", "rgba(125, 125, 125, 0.8)"],
   [BASE_TABLE, ".row-resize-handle", "gray"],
   [BASE_TABLE, ".col-resize-line", "gray"],
   [BASE_TABLE, ".col-resize-handle", "gray"],
   [CALC_LAYOUT, ".row-resize-handle", "gray"],
   [CALC_LAYOUT, ".col-resize-handle", "gray"],
];

// the width and height of each line at the epic's 56ee484da8, before PR10: PR10 changes the colour and adds a
// ring, nothing that sizes the line
const SIZES: [file: string, selector: string, width: string, height: string][] = [
   [LINES[0][0], ".chart__area-resizer", "100%", "2px"],
   [LINES[0][0], ".chart__area-resizer.resizer-vertical", "2px", "100%"],
   [BASE_TABLE, ".row-resize-handle", "100%", "1px"],
   [BASE_TABLE, ".col-resize-line", "2px", "100%"],
   [BASE_TABLE, ".col-resize-handle", "1px", "100%"],
   [CALC_LAYOUT, ".row-resize-handle", "100%", "1px"],
   [CALC_LAYOUT, ".col-resize-handle", "1px", "100%"],
];

const SELECTION = join(app, "vsobjects/objects/selection/vs-selection.component.scss");

// the four preview frames: the file, the compiled selector, the property that carries the stroke, the
// colour each had before PR10 (the resize cell border took its colour from the global .bd-primary class), and
// where the halo ring sits. The measure-bar frame fills its cell and is clipped on three sides, so its ring
// is drawn inside the border, as PR8's selection box draws its own; the others keep the ring outside.
const FRAMES: [file: string, selector: string, property: string, today: string, ring: "outer" | "inset"][] = [
   [join(app, "graph/objects/chart-legend-container.component.scss"), ".legend-container__outline-rectangle",
    "border", "1px solid gray", "outer"],
   [SELECTION, ".cell-resize-border", "border-color", "var(--inet-primary-color)", "outer"],
   [join(app, "vsobjects/objects/selection/selection-list-cell.component.scss"),
    ".selection-list-bar-outer.resize-border", "border-color", "black", "inset"],
   [SELECTION, ".resize-template", "border", "1px solid #eee", "outer"],
];

const ABSENT = "absent";
const POSITION_PROPERTIES = ["position", "left", "top", "bottom", "min-width", "min-height", "padding",
                             "padding-top", "z-index"] as const;
type Layout = Record<typeof POSITION_PROPERTIES[number], string>;

// the layout of each label rule at the epic's 56ee484da8, before PR10: PR10 changes the colour and adds a
// ring, nothing that places or sizes the box
const POSITIONS: [file: string, selector: string, values: Layout][] = [
   [LABELS[0][0], ".resize-label", { position: "absolute", left: ABSENT, top: ABSENT, bottom: ABSENT,
      "min-width": "40px", "min-height": "20px", padding: ABSENT, "padding-top": ABSENT, "z-index": ABSENT }],
   [LABELS[1][0], ".resize-label", { position: "absolute", left: ABSENT, top: ABSENT, bottom: ABSENT,
      "min-width": "40px", "min-height": "20px", padding: "2px", "padding-top": ABSENT, "z-index": ABSENT }],
   // where the label sits inside the row and column resize handles (base-table.scss)
   [LABELS[1][0], ".row-resize-handle .resize-label", { position: ABSENT, left: "50%", top: "0", bottom: ABSENT,
      "min-width": ABSENT, "min-height": ABSENT, padding: ABSENT, "padding-top": ABSENT, "z-index": ABSENT }],
   [LABELS[1][0], ".col-resize-handle .resize-label", { position: ABSENT, left: "0", top: "50%", bottom: ABSENT,
      "min-width": ABSENT, "min-height": ABSENT, padding: ABSENT, "padding-top": ABSENT, "z-index": ABSENT }],
   [LABELS[2][0], ".resize-label", { position: "absolute", left: ABSENT, top: ABSENT, bottom: ABSENT,
      "min-width": "40px", "min-height": "20px", padding: "2px", "padding-top": ABSENT, "z-index": ABSENT }],
   [LABELS[3][0], ".resize-label", { position: "absolute", left: "50%", top: ABSENT, bottom: "0",
      "min-width": "35px", "min-height": "16px", padding: "2px", "padding-top": ABSENT, "z-index": ABSENT }],
   [LABELS[4][0], ".resize-label", { position: "absolute", left: ABSENT, top: ABSENT, bottom: ABSENT,
      "min-width": "40px", "min-height": "20px", padding: "2px", "padding-top": ABSENT, "z-index": ABSENT }],
   ...[LABELS[5][0], LABELS[6][0], LABELS[7][0]].map((file): [string, string, Layout] => [
      file, ".row-resize-label", { position: "absolute", left: "50%", top: ABSENT, bottom: "0",
         "min-width": "35px", "min-height": "16px", padding: ABSENT, "padding-top": "2px", "z-index": "99" }]),
];

// the last value a declaration block gives `property`, or ABSENT; the property must start a declaration,
// so `padding` does not read `padding-top`
const valueOf = (declarations: string, property: string): string => {
   const found = [...declarations.matchAll(new RegExp(String.raw`(?:^|[;\s])${escape(property)}\s*:\s*([^;]+)`, "g"))];
   return found.length === 0 ? ABSENT : found[found.length - 1][1].trim();
};

describe("composer resize feedback", () => {
   beforeAll(() => compileAll([...LABELS.map(l => l[0]), ...LINES.map(l => l[0]), ...FRAMES.map(f => f[0]), CELL]));

   it("resizePairOnlyOnAuthoringRoots", () => {
      const text = stripComments(read(OVERLAY));
      const selector = ":root:where(:not(.custom-theme)) :is(.vs-pane, .binding-editor .object-view)";
      const region = block(text, new RegExp(String.raw`^${escape(selector)}\s*\{`, "m"));

      for(const [token, value] of [["stroke", "overlay-stroke"], ["halo", "overlay-halo"]]) {
         const name = `--inet-composer-resize-${token}`;
         const declaration = new RegExp(String.raw`${escape(name)}\s*:`, "g");
         const found = scssFiles(src).filter(f => stripComments(read(f)).search(declaration) >= 0);
         expect(found, `${name}: declared only in _composer-overlay.scss`).toEqual([OVERLAY]);
         expect(text.match(declaration), `${name}: declared once`).toHaveLength(1);
         expect(region.match(new RegExp(String.raw`${escape(name)}\s*:\s*var\(--inet-composer-${value}\)\s*;`, "g")),
            `${name}: declared once in the authoring-roots block, as PR8's ${token}`).toHaveLength(1);
      }

      expect(text, "never under .shell-dark or in a mixin")
         .not.toMatch(/(\.shell-dark|@mixin)[^{]*\{[^}]*--inet-composer-resize/);
   });

   it("labelsTakeTheStrokeWithTodaysGrey", () => {
      for(const [file, selector, property, today] of LABELS) {
         const label = declarationsOf(compile(file), selector);
         const name = `${file.slice(app.length + 1)} ${selector}`;
         expect(valueOf(label, property), `${name}: the fill is the stroke, falling back to today's grey`)
            .toBe(`var(--inet-composer-resize-stroke, ${today})`);
         expect(valueOf(label, "box-shadow"), `${name}: a 1px halo ring with no fallback, so a themed page computes none`)
            .toBe("0 0 0 1px var(--inet-composer-resize-halo)");
         expect(valueOf(label, "color"), `${name}: the text stays white`).toBe("white");
      }
   });

   it("haloNeverHasAFallback", () => {
      let uses = 0;

      for(const file of scssFiles(src)) {
         const text = stripComments(read(file));
         const halo = [...text.matchAll(/var\(--inet-composer-resize-halo(.?)/g)];
         uses += halo.length;

         for(const m of halo) {
            expect(m[1], `${file}: the halo has no fallback`).toBe(")");
         }
      }

      expect(uses, "the stylesheets use the halo, so the check above is not vacuous")
         .toBeGreaterThanOrEqual(MIN_HALO_USES);
   });

   it("linesTakeTheStrokeWithTodaysFallback", () => {
      for(const [file, selector, today] of LINES) {
         const line = declarationsOf(compile(file), selector);
         const name = `${file.slice(app.length + 1)} ${selector}`;
         expect(line, `${name}: the rule exists`).not.toBe("");
         expect(valueOf(line, "background-color"), `${name}: the fill is the stroke, falling back to today's colour`)
            .toBe(`var(--inet-composer-resize-stroke, ${today})`);
         expect(valueOf(line, "box-shadow"), `${name}: a 1px halo ring with no fallback, so a themed page computes none`)
            .toBe("0 0 0 1px var(--inet-composer-resize-halo)");
      }
   });

   it("framesTakeTheStrokeWithTodaysFallback", () => {
      for(const [file, selector, property, today, ring] of FRAMES) {
         const frame = declarationsOf(compile(file), selector);
         const name = `${file.slice(app.length + 1)} ${selector}`;
         const stroke = "var(--inet-composer-resize-stroke, ";
         // a shorthand border carries its width and style ahead of the colour
         const expected = property === "border"
            ? `${today.replace(/ [^ ]+$/, "")} ${stroke}${today.split(" ").pop()})`
            : `${stroke}${today})`;
         expect(valueOf(frame, property), `${name}: the stroke, falling back to today's colour`).toBe(expected);
         expect(valueOf(frame, "box-shadow"), `${name}: a 1px ${ring} halo ring with no fallback, so a themed page computes none`)
            .toBe(`${ring === "inset" ? "inset " : ""}0 0 0 1px var(--inet-composer-resize-halo)`);
      }
   });

   // the global .bd-primary class (0,1,0) colours the resize cell border today; the component rule (0,2,0 once
   // scoped) must win so the pair shows on authoring surfaces
   it("cellResizeBorderBeatsBdPrimary", () => {
      const colouring = rules(encapsulated(SELECTION)).filter(r => /(^|[;\s])border-color\s*:/.test(r.body)
         && r.selectors.some(s => s.startsWith(".cell-resize-border")));
      expect(colouring.map(r => r.selectors), "one scoped rule colours the border")
         .toEqual([[".cell-resize-border[_ngcontent-c1]"]]);
      // and the global rule it overrides is a single class, 0,1,0, with no !important
      const bdPrimary = rules(stripComments(read(__dirname, "_themeable.scss")))
         .filter(r => r.selectors.some(s => /\.bd-primary(?![\w-])/.test(s)));
      expect(bdPrimary.map(r => r.selectors), ".bd-primary is one bare class rule").toEqual([[".bd-primary"]]);
      expect(bdPrimary[0].body, ".bd-primary is not !important").not.toContain("!important");
   });

   // a guard: the template's tint is the epic's, only its border takes the pair
   it("resizeTemplateKeepsItsFill", () => {
      expect(valueOf(declarationsOf(compile(SELECTION), ".resize-template"), "background-color"))
         .toBe("rgba(180, 180, 180, 0.1)");
   });

   // the table's cells draw their own 5px transparent hit zones under the same class names; a rule that
   // reached them would paint a bar on every cell edge
   it("baseTableLinesStayOffTheCellHitZones", () => {
      const all = rules(encapsulated(BASE_TABLE));
      const lines = all.filter(r => r.selectors.some(s => /\.(col|row)-resize-handle/.test(s)));
      expect(lines.length, "base-table.scss has resize handle rules").toBeGreaterThan(0);

      for(const rule of lines) {
         for(const selector of rule.selectors.filter(s => /\.(col|row)-resize-handle/.test(s))) {
            for(const compound of selector.split(/\s*[>+~]\s*|\s+/)) {
               expect(compound, `${selector}: every compound is scoped to the component`).toContain("[_ngcontent-c1]");
            }

            expect(selector, `${selector}: no way out of the component`).not.toMatch(/::ng-deep|:host|_nghost/);
         }
      }

      expect(lines.filter(r => r.body.includes("var(--inet-composer-resize-stroke")),
         "a scoped rule carries the stroke").not.toHaveLength(0);
      expect(compile(CELL), "the cell hit zones are untouched").not.toContain("--inet-composer-resize");
   });

   // a guard: passes before and after
   it("lineSizesUnchanged", () => {
      for(const [file, selector, width, height] of SIZES) {
         const line = declarationsOf(compile(file), selector);
         const name = `${file.slice(app.length + 1)} ${selector}`;
         expect(valueOf(line, "width"), `${name}: width`).toBe(width);
         expect(valueOf(line, "height"), `${name}: height`).toBe(height);
      }
   });

   // a guard, not a first-failing test: PR10 changes the colour and adds a ring, so the layout of every label
   // is the epic's. It passes before and after
   it("labelPositionsUnchanged", () => {
      for(const [file, selector, values] of POSITIONS) {
         const declarations = declarationsOf(compile(file), selector);
         expect(declarations, `${file.slice(app.length + 1)} ${selector}: the rule exists`).not.toBe("");

         for(const property of POSITION_PROPERTIES) {
            expect(valueOf(declarations, property), `${file.slice(app.length + 1)} ${selector}: ${property}`)
               .toBe(values[property]);
         }
      }
   });
});
