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
 * Guards the wizard grid's object frames in the dark shell (Feature #80673, shell dark phase 2, PR15,
 * ruled Q5 (b)). Light draws the hover/selected frame #e5e5e5 and the permanent frame #f5f5f5, which
 * glare on the dark grid. The dark shell swaps them by value to the existing dark-only border roles
 * (hover #5E5A66, permanent #49454F). The selected frame is drawn by the ring (::after) alone, in the
 * primary orange; the frame's own border is transparent. Light keeps its literals: the roles are
 * undeclared there, so the fallbacks apply.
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
const scssPath = join(src, "app", "vs-wizard", "gui", "objects", "vs-wizard-object.component.scss");

const read = (path: string, what: string): string => {
   expect(existsSync(path), `${what} not found at ${path}`).toBe(true);
   return readFileSync(path, "utf-8").replace(/\r\n/g, "\n");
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

const DARK_RULE: Rule = {
   selector: ":host-context(.shell-dark) .wizard-object-container .object-border.selected-bd",
   body: "border-color: transparent !important;",
};

// The selected frame's ring, dark only: it IS the selected frame. The object is W x H at the frame's
// content origin (1,1), so it covers the frame's right and bottom border; the ring is drawn outside
// the object instead, and the border itself is transparent so only the ring draws the selected state.
const RING_RULE: Rule = {
   selector: ":host-context(.shell-dark) .wizard-object-container .object-border.selected-bd::after",
   body: "content: \"\"; position: absolute; top: 0; left: 0; right: -2px; bottom: -2px; " +
      "border: 1px solid var(--inet-primary-color); pointer-events: none; z-index: 199;",
};

// the dark rule as Angular scopes it: :host-context() yields the host-is-the-ancestor form and the
// descendant form
const ENCAPSULATED = [
   ".shell-dark[_nghost-c1] .wizard-object-container[_ngcontent-c1] .object-border.selected-bd[_ngcontent-c1]",
   ".shell-dark [_nghost-c1] .wizard-object-container[_ngcontent-c1] .object-border.selected-bd[_ngcontent-c1]",
];

const ENCAPSULATED_RING = ENCAPSULATED.map(s => `${s}::after`);

// a rule body as a property -> value map
const declarations = (body: string): Map<string, string> => new Map(body.split(";")
   .map(d => d.trim()).filter(d => d.length > 0)
   .map(d => [d.slice(0, d.indexOf(":")).trim(), d.slice(d.indexOf(":") + 1).trim()] as [string, string]));

// The middle number of a compound selector list's specificity: classes, attributes and pseudo-classes.
// Scoped to the selectors this spec measures: ids and functional pseudo-classes (:not(), :is(), ...)
// are refused rather than miscounted, and pseudo-elements (::before, or legacy :before/:after) are
// dropped, since they count in the third number, not this one.
const specificity = (selector: string): number => {
   expect(/#|\(/.test(selector), `${selector}: ids and functional pseudo-classes are out of scope`).toBe(false);
   const attributes = (selector.match(/\[[^\]]*\]/g) || []).length;
   const rest = selector.replace(/\[[^\]]*\]/g, "")
      .replace(/::[\w-]+/g, "")
      .replace(/:(before|after|first-line|first-letter)(?![\w-])/g, "");
   return attributes + (rest.match(/\.[\w-]+|:[\w-]+/g) || []).length;
};

// BASE's (4592afcc70) PR8 handle block, from its comment to the end of the file
const PR8_BLOCK =
   "// The grid's resize and move handles take the composer's two-tone overlay pair\n" +
   "// (_composer-overlay.scss), as the dashboard editor's do: a light halo fill and a dark stroke ring,\n" +
   "// so they read on any object. !important beats .bg-primary's. A themed page leaves the pair\n" +
   "// undeclared and keeps today's solid primary handle: the primary fill and no border (the stroke has\n" +
   "// no fallback, so an undeclared token makes the border compute to none).\n" +
   ".wizard-object-container .handle.bg-primary {\n" +
   "  background-color: var(--inet-composer-overlay-halo, var(--inet-primary-color)) !important;\n" +
   "  border: 1px solid var(--inet-composer-overlay-stroke);\n" +
   "}\n" +
   "\n" +
   "// The move handle: halo fill and stroke ring; its glyph takes the stroke in _composer-overlay.scss\n" +
   "// (the wizard pane is outside the dark shell's content restore, so the icon would otherwise draw in\n" +
   "// the shell's light icon colour on the white fill).\n" +
   ".vs-wizard-object__move-handle {\n" +
   "  border: 1px solid var(--inet-composer-overlay-stroke, var(--inet-default-border-color));\n" +
   "  background: var(--inet-composer-overlay-halo, var(--inet-shell-surface-default));\n" +
   "}\n";

describe("wizard object frames in the dark shell (PR15)", () => {
   let css: string;
   let compiled: Rule[];

   beforeAll(() => {
      css = compileScss();
      compiled = rulesOf(css);
   });

   it("gives the object frame dark border roles", () => {
      const scss = read(scssPath, "vs-wizard-object.component.scss");
      expect(scss).toContain(
         "    &:hover, &.selected-bd {\n" +
         "      border: 1px solid var(--inet-dark-border-strong-color, #e5e5e5) !important;\n    }");
      expect(scss).toContain(
         "    &.def-bd {\n      border: 1px solid var(--inet-dark-border-color, #f5f5f5);\n    }");

      // both roles exist, are declared from the shell borders and are dark-only (undeclared in light,
      // so light keeps the fallbacks)
      const darkScss = read(join(__dirname, "_shell-dark.scss"), "_shell-dark.scss");
      expect(darkScss).toContain("--inet-dark-border-strong-color: var(--inet-shell-border-strong);");
      expect(darkScss).toContain("--inet-dark-border-color: var(--inet-shell-border-default);");
      const list = darkScss.match(/^\$dark-only-tokens:([^;]*);/m);
      expect(list, "$dark-only-tokens").not.toBeNull();
      const names = list[1].split(",").map(s => s.trim());
      expect(names).toContain("border-color");
      expect(names).toContain("border-strong-color");

      // compiled: the shared hover/selected rule and the permanent frame carry the roles
      const only = (selector: string): string => {
         const found = compiled.filter(r => r.selector === selector);
         expect(found.length, `rules for ${selector}`).toBe(1);
         return found[0].body;
      };
      expect(only(".wizard-object-container .object-border:hover, .wizard-object-container .object-border.selected-bd"))
         .toBe("border: 1px solid var(--inet-dark-border-strong-color, #e5e5e5) !important;");
      expect(only(".wizard-object-container .object-border.def-bd"))
         .toBe("border: 1px solid var(--inet-dark-border-color, #f5f5f5);");
   });

   it("leaves the selected frame to the ring in the dark shell only", () => {
      expect(compiled.filter(r => r.selector.includes("shell-dark")), "the rules naming shell-dark")
         .toEqual([DARK_RULE, RING_RULE]);

      const scoped = rulesOf(encapsulateStyle(css, "c1"));
      const dark = scoped.filter(r => r.selector.includes("shell-dark"));
      expect(dark.map(r => ({ selectors: r.selector.split(",").map(s => s.trim()), body: r.body })),
         "the dark rules as Angular scopes them")
         .toEqual([
            { selectors: ENCAPSULATED, body: DARK_RULE.body },
            { selectors: ENCAPSULATED_RING, body: RING_RULE.body },
         ]);

      // the shared hover/selected rule, scoped; both it and the dark rule are !important, so
      // specificity decides: a selected object that is also hovered keeps the transparent border (the
      // ring stays its only frame)
      const shared = scoped.filter(r => r.selector.includes(".object-border") && r.selector.includes(":hover"));
      expect(shared.length, "the shared hover/selected rule").toBe(1);
      const sharedSelectors = shared[0].selector.split(",").map(s => s.trim());
      expect(sharedSelectors).toEqual([
         ".wizard-object-container[_ngcontent-c1] .object-border[_ngcontent-c1]:hover",
         ".wizard-object-container[_ngcontent-c1] .object-border.selected-bd[_ngcontent-c1]",
      ]);

      for(const s of sharedSelectors) {
         expect(specificity(s), s).toBe(5);
      }

      for(const s of ENCAPSULATED) {
         expect(specificity(s), s).toBe(7);
      }
   });

   it("rings the selected frame outside the object in the dark shell only", () => {
      const ring = compiled.filter(r => r.selector === RING_RULE.selector);
      expect(ring.length, "the ring rule").toBe(1);
      const d = declarations(ring[0].body);

      // an overlay: it never takes the pointer, so drag, resize, double-click and hover reach the object
      expect(d.get("pointer-events")).toBe("none");
      expect(d.get("content")).toBe("\"\"");
      // containing block: .wizard-object-container (absolute, W x H); .object-border stays unpositioned
      expect(d.get("position")).toBe("absolute");
      expect([d.get("top"), d.get("left"), d.get("right"), d.get("bottom")]).toEqual(["0", "0", "-2px", "-2px"]);
      expect(d.get("border")).toBe("1px solid var(--inet-primary-color)");
      // above the object, below PR8's handles (z-index 200 in the same stacking context)
      const z = Number(d.get("z-index"));
      expect(Number.isInteger(z), `z-index ${d.get("z-index")}`).toBe(true);
      expect(z).toBeLessThan(200);
      expect(z).toBeGreaterThan(0);
      expect(compiled.find(r => r.selector === ".wizard-object-container .handle")?.body).toBe("z-index: 200;");

      // light draws no ring, and nothing positions the frame
      expect(compiled.filter(r => !r.selector.includes("shell-dark") && r.selector.includes("::after")),
         "a non-shell-dark ::after").toEqual([]);
      expect(compiled.filter(r => r.selector.includes("object-border") && !r.selector.includes("::") && /position\s*:/.test(r.body)),
         "a positioned frame").toEqual([]);
   });

   it("counts specificity as the spec needs it", () => {
      expect(specificity(".a[_ngcontent-c1]:hover")).toBe(3);
      expect(specificity(".a[_ngcontent-c1]::before")).toBe(2);
      expect(specificity(".a:before")).toBe(1);
      expect(specificity(".a[data-x=\"b.c:d\"]")).toBe(2);
   });

   it("keeps PR8's handle rules", () => {
      const scss = read(scssPath, "vs-wizard-object.component.scss");
      const start = scss.indexOf("// The grid's resize and move handles");
      expect(start, "the PR8 block").toBeGreaterThanOrEqual(0);
      expect(scss.slice(start)).toBe(PR8_BLOCK);
   });

   it("uses existing dark roles at the planned ratios", () => {
      const darkScss = read(join(__dirname, "_shell-dark.scss"), "_shell-dark.scss");
      const vars = read(join(__dirname, "_variables.scss"), "_variables.scss");

      expect(darkScss).toContain("--inet-shell-border-strong: #{$dark-border-strong};");
      expect(darkScss).toContain("--inet-shell-border-default: #{$dark-border-default};");
      // only classic content re-declares it (PR19a, K), to main's classic orange, never the shell's
      const kHead = ":where(:root:not(.custom-theme)).shell-dark body.viz-classic :is(#{$dashboard-content}, #{$annotation-tooltip}";
      const kAt = darkScss.indexOf(kHead);
      expect(kAt, "K in _shell-dark.scss").toBeGreaterThanOrEqual(0);
      const kEnd = darkScss.slice(kAt).search(/\r?\n\}\r?\n/);
      expect(kEnd, "the end of K").toBeGreaterThan(0);
      const kBlock = darkScss.slice(kAt, kAt + kEnd);
      expect([...kBlock.matchAll(/--inet-primary-color\s*:[^;]*;/g)].map(m => m[0])).toEqual(["--inet-primary-color: #ed711c;"]);
      expect(/--inet-primary-color\s*:/.test(darkScss.replace(kBlock, "")), "the dark shell keeps the primary").toBe(false);
      expect(vars).toContain("--inet-primary-color: #{$inet-orange};");
      expect(vars).toContain("$inet-orange: $shell-primary;");

      const literal = (text: string, name: string): string => {
         const m = text.match(new RegExp(`^\\$${name}:\\s*(#[0-9A-Fa-f]{6});`, "m"));
         expect(m, `$${name}`).not.toBeNull();
         return m[1].toUpperCase();
      };

      // the classic organisation's primary (body.viz-classic)
      const classicBlock = vars.match(/body\.viz-classic \{([^}]*)\}/);
      expect(classicBlock, "the classic block").not.toBeNull();
      const classic = classicBlock[1].match(/--inet-primary-color:\s*(#[0-9A-Fa-f]{6});/);
      expect(classic, "the classic primary").not.toBeNull();

      const canvas = literal(darkScss, "dark-surface-canvas");
      const strong = literal(darkScss, "dark-border-strong");
      const border = literal(darkScss, "dark-border-default");
      const primary = literal(vars, "shell-primary");
      const classicPrimary = classic[1].toUpperCase();
      expect([canvas, strong, border, primary, classicPrimary])
         .toEqual(["#1C1B1F", "#5E5A66", "#49454F", "#D97A1A", "#ED711C"]);

      // a light object's own fill next to the frame, sampled on the desk (not a token)
      const card = "#ECEBE9";

      const planned: [string, string, string, number][] = [
         // V11, hover. accepted: a supplemental hover treatment (WCAG 1.4.11 Understanding); the selected ring is orange
         ["hover on the grid", strong, canvas, 2.55],
         ["hover against a light card", strong, card, 5.63],
         // V11b, selected: the ring
         ["selected on the grid", primary, canvas, 5.51],
         ["classic + dark selected on the grid", classicPrimary, canvas, 5.69],
         // accepted: the ring meets 3:1 against the grid around it (5.51); the card is the object's own fill
         ["selected against a light card", primary, card, 2.61],
         // accepted: the ring meets 3:1 against the grid around it (5.51); the card is the object's own fill
         ["classic + dark selected against a light card", classicPrimary, card, 2.53],
         // V12, permanent. accepted: decorative extent line that mirrors light's 1.02; against a light card it is 7.84
         ["permanent on the grid", border, canvas, 1.83],
         ["permanent against a light card", border, card, 7.84],
      ];

      for(const [what, a, b, expected] of planned) {
         const r = ratio(a, b);
         expect(Math.abs(r - expected) <= 0.01, `${what}: ${a} on ${b} = ${r.toFixed(4)}, planned ${expected}`)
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
