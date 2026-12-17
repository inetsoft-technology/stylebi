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
 * Guards the wizard's "Click to Add" tile in the dark shell (Feature #80673, shell dark phase 2,
 * PR15, ruled K2). Light draws the tile as a 50% ghost of the primary orange; over the dark grid that
 * composites to brown (text 2.34:1). In the dark shell the tile is opaque: at rest its text and frame
 * are neutral (the orange plus is the accent), and hover turns them primary. Light keeps the ghost.
 * The tile's ::before layer (z -1 inside the tile's own stacking context) painted over its 1px frame at
 * 50%; in the dark shell it fills the padding box instead, so it tints the grid inside and leaves the frame.
 */
import { encapsulateStyle } from "@angular/compiler";
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { existsSync, readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const web = join(src, "..", "..", "..");
const scssPath = join(src, "app", "vs-wizard", "gui", "objects", "wizard-new-object.component.scss");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8");
};

// the component scss compiled, without comments. Compiled by the sass command line in a node child
// process (sass's JS API refuses to compile in jsdom), once, from the describe's beforeAll.
const compileScss = (): string => execFileSync(execPath, [
   join(web, "node_modules", "sass", "sass.js"),
   `--load-path=${web}`,
   `--load-path=${join(web, "node_modules")}`,
   "--no-source-map",
   "--quiet",
   scssPath,
], { encoding: "utf-8", maxBuffer: 16 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");

interface Rule {
   selector: string;
   body: string;
}

// the innermost rules of flat CSS, as (selector, declarations) in source order, whitespace collapsed
const rulesOf = (css: string): Rule[] => [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
   selector: m[1].replace(/\s+/g, " ").trim(),
   body: m[2].replace(/\s+/g, " ").trim(),
}));

const DARK = ":host-context(.shell-dark)";

// the dark rules K2 plans plus R1's ::before inset, in source order
const DARK_RULES: Rule[] = [
   { selector: `${DARK} .wizard-add`, body: "opacity: 1;" },
   {
      selector: `${DARK} .wizard-add::before`,
      body: "top: 0; right: 0; bottom: 0; left: 0; width: auto; height: auto;",
   },
   {
      selector: `${DARK} .wizard-add--accent`,
      body: "color: var(--inet-text-muted-color); border-color: var(--inet-shell-border-strong);",
   },
   {
      selector: `${DARK} .wizard-add--accent:hover`,
      body: "color: var(--inet-primary-color); border-color: currentColor;",
   },
];

// the same rules as Angular scopes them: :host-context() yields the host-is-the-ancestor form and the
// descendant form, each (0,4,0) against light's (0,2,0); hover (0,5,0)
const ENCAPSULATED: [string[], string][] = [
   [[".shell-dark[_nghost-c1] .wizard-add[_ngcontent-c1]",
     ".shell-dark [_nghost-c1] .wizard-add[_ngcontent-c1]"], DARK_RULES[0].body],
   [[".shell-dark[_nghost-c1] .wizard-add[_ngcontent-c1]::before",
     ".shell-dark [_nghost-c1] .wizard-add[_ngcontent-c1]::before"], DARK_RULES[1].body],
   [[".shell-dark[_nghost-c1] .wizard-add--accent[_ngcontent-c1]",
     ".shell-dark [_nghost-c1] .wizard-add--accent[_ngcontent-c1]"], DARK_RULES[2].body],
   [[".shell-dark[_nghost-c1] .wizard-add--accent[_ngcontent-c1]:hover",
     ".shell-dark [_nghost-c1] .wizard-add--accent[_ngcontent-c1]:hover"], DARK_RULES[3].body],
];

// the dark ::before rule's six declarations, the inset that keeps the layer off the 1px frame
const INSET = "top: 0; right: 0; bottom: 0; left: 0; width: auto; height: auto;";


// classes, attributes and pseudo-classes: the middle number of a selector's specificity (no ids here;
// pseudo-elements are not counted)
const specificity = (selector: string): number =>
   (selector.replace(/::[\w-]+/g, "").match(/\.[\w-]+|\[[^\]]+\]|:[\w-]+/g) || []).length;

describe("wizard Click to Add tile in the dark shell (PR15)", () => {
   let css: string;
   let compiled: Rule[];

   beforeAll(() => {
      css = compileScss();
      compiled = rulesOf(css);
   });

   it("drops the ghost opacity and uses neutral rest, orange hover, in the dark shell", () => {
      expect(compiled.filter(r => r.selector.includes("shell-dark")), "the rules naming shell-dark")
         .toEqual(DARK_RULES);
      // three K2 rules plus exactly one for R1
      expect(compiled.filter(r => r.selector.includes("shell-dark")).length, "rules naming shell-dark").toBe(4);
      expect(compiled.find(r => r.selector === `${DARK} .wizard-add::before`)?.body,
         "the dark ::before rule").toBe(INSET);

      // they come after the light rules they override
      const lastLight = Math.max(...compiled.map((r, i) => r.selector.includes("shell-dark") ? -1 : i));
      const firstDark = compiled.findIndex(r => r.selector.includes("shell-dark"));
      expect(firstDark, "the dark rules follow the light ones").toBeGreaterThan(lastLight);

      const scoped = rulesOf(encapsulateStyle(css, "c1")).filter(r => r.selector.includes("shell-dark"));
      expect(scoped.map(r => ({ selectors: r.selector.split(",").map(s => s.trim()), body: r.body })),
         "the dark rules as Angular scopes them")
         .toEqual(ENCAPSULATED.map(([selectors, body]) => ({ selectors, body })));

      const light = specificity(".wizard-add[_ngcontent-c1]");
      expect(light).toBe(2);
      // the light ::before rule scopes to the same (0,2,0) plus the pseudo-element
      expect(specificity(".wizard-add[_ngcontent-c1]::before")).toBe(light);

      for(const [selectors] of ENCAPSULATED) {
         for(const s of selectors) {
            expect(specificity(s), s).toBe(s.endsWith(":hover") ? 5 : 4);
            expect(specificity(s), `${s} beats the light rule`).toBeGreaterThan(light);
         }
      }
   });

   it("keeps the light rules", () => {
      const only = (selector: string): string => {
         const found = compiled.filter(r => r.selector === selector);
         expect(found.length, `rules for ${selector}`).toBe(1);
         return found[0].body;
      };

      expect(only(".wizard-add")).toBe(
         "display: flex; position: absolute; visibility: visible; vertical-align: middle; " +
         "align-items: center; justify-content: center; border: 1px solid; opacity: 0.5; " +
         "transition: opacity 0.25s ease-in-out; -moz-transition: opacity 0.25s ease-in-out; " +
         "-webkit-transition: opacity 0.25s ease-in-out; cursor: pointer;");
      expect(only(".wizard-add::before")).toBe(
         "content: \"\"; position: absolute; background-color: var(--inet-composer-main-panel-bg-color); " +
         "opacity: 0.5; width: inherit; height: inherit; z-index: -1;");
      expect(only(".wizard-add:hover")).toBe("opacity: 1;");
      expect(only(".wizard-add--accent")).toBe("color: var(--inet-primary-color); border-color: currentColor;");

      // the source keeps light's transition lines as written (:27-29)
      const scss = read(scssPath, "wizard-new-object.component.scss");
      for(const prefix of ["", "-moz-", "-webkit-"]) {
         const line = new RegExp(`^  ${prefix}transition: opacity \\.25s ease-in-out;\\r?$`, "gm");
         expect(scss.match(line), `${prefix}transition in the source`).toHaveLength(1);
      }
   });

   it("uses existing dark roles at the planned ratios", () => {
      const darkScss = read(join(__dirname, "_shell-dark.scss"), "_shell-dark.scss");
      const vars = read(join(__dirname, "_variables.scss"), "_variables.scss");

      expect(darkScss.includes("--inet-text-muted-color: #{$dark-text-muted};"),
         "--inet-text-muted-color is $dark-text-muted").toBe(true);
      expect(darkScss.includes("--inet-shell-border-strong: #{$dark-border-strong};"),
         "--inet-shell-border-strong is $dark-border-strong").toBe(true);
      // only classic content re-declares it (PR19a, K), to main's classic orange, never the shell's
      const kHead = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(#{$dashboard-content}, #{$annotation-tooltip}";
      const kAt = darkScss.indexOf(kHead);
      expect(kAt, "K in _shell-dark.scss").toBeGreaterThanOrEqual(0);
      const kEnd = darkScss.slice(kAt).search(/\r?\n\}\r?\n/);
      expect(kEnd, "the end of K").toBeGreaterThan(0);
      const kBlock = darkScss.slice(kAt, kAt + kEnd);
      expect([...kBlock.matchAll(/--inet-primary-color\s*:[^;]*;/g)].map(m => m[0])).toEqual(["--inet-primary-color: #ed711c;"]);
      expect(/--inet-primary-color\s*:/.test(darkScss.replace(kBlock, "")), "the dark shell keeps the primary").toBe(false);
      expect(vars.includes("--inet-primary-color: #{$inet-orange};"), "the primary is $inet-orange").toBe(true);
      expect(vars.includes("$inet-orange: $shell-primary;"), "$inet-orange is $shell-primary").toBe(true);

      const literal = (text: string, name: string): string => {
         const m = text.match(new RegExp(`^\\$${name}:\\s*(#[0-9A-Fa-f]{6});`, "m"));
         expect(m, `$${name}`).not.toBeNull();
         return m[1].toUpperCase();
      };

      const canvas = literal(darkScss, "dark-surface-canvas");
      const muted = literal(darkScss, "dark-text-muted");
      const border = literal(darkScss, "dark-border-strong");
      const primary = literal(vars, "shell-primary");
      expect([canvas, muted, border, primary]).toEqual(["#1C1B1F", "#ADA8B4", "#5E5A66", "#D97A1A"]);

      // V8 rest text, V9 hover text and frame, V10 rest frame, on the grid. With the ::before layer kept
      // off the frame (R1), the frames render as computed: hover #D97A1A 5.51:1 meets WCAG 1.4.11.
      const planned: [string, string, number][] = [
         ["rest text", muted, 7.37],
         ["hover", primary, 5.51],
         // V10 rest frame #5E5A66 renders as computed, 2.55:1 against the grid #1C1B1F (WCAG 1.4.11 3:1).
         // accepted: a hint; the plus disc is the cue (Q4)
         ["rest frame", border, 2.55],
      ];

      for(const [what, colour, expected] of planned) {
         const r = ratio(colour, canvas);
         expect(Math.abs(r - expected) <= 0.01, `${what}: ${colour} on ${canvas} = ${r.toFixed(4)}, planned ${expected}`)
            .toBe(true);
      }
   });
});

// WCAG 2.x contrast ratio
function luminance(hex: string): number {
   const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255)
      .map(c => c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function ratio(a: string, b: string): number {
   const [l1, l2] = [luminance(a), luminance(b)].sort((x, y) => y - x);
   return (l1 + 0.05) / (l2 + 0.05);
}
