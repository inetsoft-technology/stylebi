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
 * Guards the binding and format colours of the dark shell (Feature #80673, shell dark phase 2). Every
 * change is keyed on .shell-dark or on a dark-only token, so the light shell compiles identically. The
 * global rules live in one top-level `.shell-dark { … }` block of _shell-dark.scss; component rules
 * read dark-only tokens with today's light value as the fallback.
 */
import { execFileSync } from "node:child_process";
import { execPath } from "node:process";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const app = join(src, "app");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");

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

// global.scss compiled, without comments. Compiled by the sass command line in a node child process:
// the project's test environment is jsdom, where sass's JS API refuses to compile, and the global
// process there has no execPath, so node:process supplies it. Called once, from the file's beforeAll.
const compiledGlobal = (): string => {
   const web = join(src, "..", "..", "..");
   return execFileSync(execPath, [
      join(web, "node_modules", "sass", "sass.js"),
      `--load-path=${web}`,
      `--load-path=${join(web, "node_modules")}`,
      "--no-source-map",
      "--quiet",
      join(src, "global.scss"),
   ], { encoding: "utf-8", maxBuffer: 64 * 1024 * 1024 }).replace(/\/\*[\s\S]*?\*\//g, "");
};

// split a selector list at its top-level commas (:is(), :not() and :where() hold commas of their own)
function top(text: string): string[] {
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
   declarations: string[];
}

// the innermost rules of flat CSS, in source order. A statement before a rule (@charset, @import) is
// dropped from its selector text.
function rules(css: string): Rule[] {
   return [...css.matchAll(/([^{}]+)\{([^{}]*)\}/g)].map(m => ({
      selectors: top(m[1].replace(/^[\s\S]*;/, "")),
      declarations: m[2].split(";").map(d => d.replace(/\s+/g, " ").trim()).filter(d => d.length > 0),
   }));
}

// sRGB channels of #rrggbb or rgb(r, g, b) (channels may be fractional: composites stay unrounded)
function channels(color: string): number[] {
   const hex = color.trim().match(/^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i);

   if(hex) {
      return hex.slice(1).map(h => parseInt(h, 16));
   }

   const rgb = color.trim().match(/^rgb\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*\)$/i);

   if(rgb) {
      return rgb.slice(1).map(Number);
   }

   throw new Error(`unparsed colour: ${color}`);
}

// fg at `alpha` composited over an opaque bg, per channel and unrounded
const over = (fg: string, alpha: number, bg: string): string => {
   const f = channels(fg);
   const b = channels(bg);
   return `rgb(${f.map((c, i) => c * alpha + b[i] * (1 - alpha)).join(", ")})`;
};

// WCAG 2.x relative luminance
const luminance = (color: string): number => {
   const [r, g, b] = channels(color).map(c => {
      const s = c / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
   });

   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};

// WCAG 2.x contrast ratio
const contrast = (fg: string, bg: string): number => {
   const [hi, lo] = [luminance(fg), luminance(bg)].sort((a, b) => b - a);
   return (hi + 0.05) / (lo + 0.05);
};

// the classes PR13's global rules name; each such rule must be dark-scoped
const PR13_CLASSES = ["field-mc-hint", "show-drag-field", "text-chip", "static-item", "linear-texture-pane",
                      "emptyimage", "style-toggle"];

// names `name` as a whole word: a class, an element, or part of an attribute value (emptyimage.gif)
const names = (selector: string, name: string): boolean =>
   new RegExp(`(?<![\\w-])${name}(?![\\w-])`).test(selector);

const SHELL_DARK = /\.shell-dark(?![\w-])/;
const BINDING_EDITOR = join(app, "binding", "editor", "binding-editor.component.scss");
const TEXT_LAYOUT_DESIGNER = join(app, "binding", "editor", "chart", "aesthetic",
                                  "text-layout-designer.component.scss");

let globalRules: Rule[];

beforeAll(() => {
   globalRules = rules(compiledGlobal());
});

describe("shell dark binding colours: hint text (V1)", () => {
   it("hintTextUsesTheMutedRoleAtFullOpacity", () => {
      const hint = globalRules.filter(r => r.selectors.includes(".shell-dark .field-mc-hint:not(.txt-primary)"));
      expect(hint, "one dark hint rule, skipping the orange primary hint").toHaveLength(1);
      expect(hint[0].declarations.map(d => d.toLowerCase()), "full opacity, the muted role")
         .toEqual(["opacity: 1", "color: #ada8b4"]);

      // WCAG 1.4.3 (text 4.5:1) on the shelf surface and on the subtle left container
      expect(contrast("#ADA8B4", "#252428")).toBeGreaterThanOrEqual(4.5);
      expect(contrast("#ADA8B4", "#2D2B30")).toBeGreaterThanOrEqual(4.5);
   });

   it("everyPr13GlobalRuleIsDarkScoped", () => {
      const pr13 = globalRules.filter(r => r.selectors.some(s => PR13_CLASSES.some(c => names(s, c))));

      for(const r of pr13) {
         for(const s of r.selectors) {
            expect(s, "dark-scoped").toMatch(SHELL_DARK);
            expect(s.startsWith(":where(.shell-dark) .shell-dark"), `${s} never matches`).toBe(false);
         }
      }
   });
});

describe("shell dark binding colours: date-comparison tip and align toggle (V3, V4)", () => {
   it("dcTipUsesTheStrokeRole", () => {
      expect(block(read(BINDING_EDITOR), /^\.dc-applied-indicator\s*\{/m), "the strong text role, darkgray in light")
         .toMatch(/color:\s*var\(--inet-dark-stroke-color,\s*darkgray\);/);
      expect(read(src, "scss", "_shell-dark.scss"), "the shared drag-indicator token stays muted")
         .toContain("--inet-dark-drag-indicator-text-color: var(--inet-text-muted-color)");

      // WCAG 1.4.3 (text 4.5:1): the strong text on the indicator's scrim over a white chart, the worst case
      expect(contrast("#E6E0E9", over("#1C1B1F", .7, "#FFFFFF"))).toBeGreaterThanOrEqual(4.5);
   });

   it("activeAlignToggleGlyphUsesOnPrimaryText", () => {
      // the glyph is an ineticon, which colours itself with var(--inet-icon-color) (assets/ineticons), so a
      // color on the button never reaches it: the dark rule sets the icon token on the button, inherited
      // by the <i>, as the dialog close button's hover does (_bootstrap-override.scss)
      const dark = globalRules.filter(r => r.selectors.some(s => names(s, "style-toggle")));
      expect(dark, "one global rule names the toggle").toHaveLength(1);
      expect(dark[0].selectors).toEqual([".shell-dark text-layout-designer .style-toggle.active"]);
      expect(dark[0].declarations, "the icon token only, the on-primary text role")
         .toEqual(["--inet-icon-color: var(--inet-dark-on-primary-text-color)"]);

      // the component's light rule is back to its base text (pinned literal)
      const toggle = block(read(TEXT_LAYOUT_DESIGNER), /^\.style-toggle\s*\{/m);
      expect(toggle, "the base active rule").toContain(
         "&.active { background: var(--inet-primary-color, #0d6efd); color: #fff; }");
      expect(toggle, "no dark-only token in the component's toggle").not.toContain("--inet-dark-");
   });

   it("alignToggleGlyphIsAnIneticonWithNoColourOfItsOwn", () => {
      // the V4 rule works only because each toggle's glyph is an ineticon <i> that colours itself with the
      // inherited icon token: a glyph swapped for an SVG, or given a colour binding, would keep #ADA8B4
      const html = read(app, "binding", "editor", "chart", "aesthetic", "text-layout-designer.component.html")
         .replace(/\r\n/g, "\n");
      const buttons = [...html.matchAll(/<button\b[^>]*\bstyle-toggle\b[^>]*>([\s\S]*?)<\/button>/g)];
      expect(buttons, "three style toggles").toHaveLength(3);
      expect(buttons.map(b => b[1].trim())).toEqual(["left", "center", "right"].map(side =>
         `<i class="align-${side}-icon icon-size-small" aria-hidden="true"></i>`));

      for(const [button] of buttons) {
         expect(button, "no inline style or style binding on the toggle").not.toMatch(/\[style[.\]]|\[ngStyle\]|\sstyle=/);
      }

      // the ineticon base rule reads the token (assets/ineticons/style.scss), and the align icons extend it
      expect(read(src, "assets", "ineticons", "style.scss").replace(/\r\n/g, "\n"))
         .toContain("  text-rendering: auto;\n  color: var(--inet-icon-color);\n");
      const glyph = globalRules.filter(r => ["left", "center", "right"].every(side =>
         r.selectors.includes(`.align-${side}-icon`)) && r.declarations.includes("color: var(--inet-icon-color)"));
      expect(glyph, "the align icons take the ineticon base rule's colour").toHaveLength(1);
   });
});

describe("shell dark binding colours: drag ghost (V2)", () => {
   it("dragGhostIsANearOpaqueRaisedFill", () => {
      // one rule for every ghost, label-sized or object-sized: no size-dependent branch
      const ghost = globalRules.filter(r => r.selectors.some(s => names(s, "show-drag-field") && SHELL_DARK.test(s)));
      expect(ghost, "one dark drag ghost rule").toHaveLength(1);
      expect(ghost[0].selectors).toEqual([".shell-dark .show-drag-field"]);

      // the raised surface at .85, the strong border role, and the accent text (A2); no box-shadow
      expect(ghost[0].declarations.map(d => d.toLowerCase()), "the raised fill, a 1px strong edge, accent text")
         .toEqual([
            "background: rgba(58, 56, 61, 0.85)",
            "border: 1px solid #5e5a66",
            "color: var(--inet-primary-text-color)",
         ]);

      // WCAG 1.4.3 (text 4.5:1): the accent text on the fill composited over white, the brightest background
      expect(contrast("#F6C590", over("#3A383D", .85, "#FFFFFF"))).toBeGreaterThanOrEqual(4.5);

      // the light ghost is unchanged
      const base = block(read(src, "scss", "internal", "_moving-resize.scss"), /^\.show-drag-field\s*\{/m);
      expect(base).toContain("border: 2px solid var(--inet-drag-ghost-edge, rgba(0,0,0,0.1));");
      expect(base).toContain("background: rgba(200,200,200,0.6);");
   });
});

describe("shell dark binding colours: grip, dividers and classic slider (V5-V8)", () => {
   const AESTHETIC = join(app, "binding", "editor", "chart", "aesthetic");
   const WIDGET = join(app, "binding", "widget");
   const flat = (text: string) => text.replace(/\s+/g, " ");

   it("gripStripesUseBorderStrongAndHoverSurface", () => {
      const grip = flat(block(read(app, "binding", "editor", "fieldmc.component.scss"), /^\.drag-handle\s*\{/m));
      expect(grip, "the strong border and the hover surface, #bbbbbb and #eeeeee in light").toContain(
         "background: repeating-linear-gradient( 45deg, " +
         "var(--inet-dark-border-strong-color, #bbbbbb), " +
         "var(--inet-dark-border-strong-color, #bbbbbb) 1px, " +
         "var(--inet-dark-surface-hover-color, #eeeeee) 1px, " +
         "var(--inet-dark-surface-hover-color, #eeeeee) 2px );");
   });

   it("paneDividersUseTheDarkBorderRole", () => {
      expect(block(read(AESTHETIC, "aesthetic-pane.scss"), /^\.aggregate-selector\s*\{/m),
             "the border role, lightgray in light")
         .toContain("border-bottom: 1px solid var(--inet-dark-border-color, lightgray);");
      expect(block(read(AESTHETIC, "aesthetic-field-mc.scss"), /^\.field-pane:hover \.field-icon\s*\{/m),
             "the border role, lightgray in light")
         .toContain("border: 1px solid var(--inet-dark-border-color, lightgray);");
   });

   for(const file of ["slider.component.scss", "range-slider.component.scss"]) {
      it(`classicSliderValuesFollowDarkRoles (${file})`, () => {
         const text = read(WIDGET, file);
         const classic = block(text, /^@mixin classic-look\s*\{/m);
         const tokens = flat(block(classic, /&\s*\{/));

         expect(tokens).toContain("--slider-active-track-color: var(--inet-dark-icon-color, #9e9e9e);");
         expect(tokens).toContain("--slider-inactive-track-color: var(--inet-dark-border-strong-color, #e0e0e0);");
         expect(tokens).toContain("--slider-handle-color: var(--inet-dark-icon-color, #9e9e9e);");
         expect(tokens).toContain("--slider-handle-shadow: 0 1px 2px var(--inet-dark-shadow-color, " +
                                   "rgba(0, 0, 0, 0.30)), 0 1px 3px 1px rgba(0, 0, 0, 0.15);");
         expect(tokens).toContain(
            "--slider-tick-color: var(--inet-dark-on-primary-text-color, rgba(0, 0, 0, 0.38));");

         // the modern look keeps its shell tokens: the classic mixin is the only place these values change
         const modern = block(text, /^@mixin modern-look\s*\{/m);
         expect(modern).toContain("--slider-active-track-color: var(--inet-primary-color);");
         expect(modern).toContain("--slider-inactive-track-color: var(--inet-shell-border-strong);");
         expect(modern).toContain("--slider-handle-color: var(--inet-text-color);");
         expect(modern).toContain("--slider-handle-shadow: 0 0 0 3px var(--inet-dropdown-bg-color);");
         expect(modern).toContain("--slider-tick-color: var(--inet-text-muted-color);");
         expect(modern, "no dark-only token in the modern look").not.toContain("--inet-dark-");
         expect(text.split("--inet-dark-").length, "every dark-only token sits in the classic look")
            .toBe(classic.split("--inet-dark-").length);

         // WCAG 1.4.11 (non-text 3:1): the handle on the dropdown surface
         expect(contrast("#ADA8B4", "#252428")).toBeGreaterThanOrEqual(3);
      });
   }
});

describe("shell dark binding colours: text chip and placed static item (V9)", () => {
   it("textChipIsOutlinedAmberOnNeutral", () => {
      const declarationsOf = (selector: string) => {
         const found = globalRules.filter(r => r.selectors.includes(selector));
         expect(found, `one rule for ${selector}`).toHaveLength(1);
         return found[0].declarations.map(d => d.toLowerCase());
      };

      // the palette chip keeps its 1px dashed style: only its colours change
      expect(declarationsOf(".shell-dark text-layout-designer .palette-chip.text-chip"),
             "the hover surface, an amber border").toEqual(["background: #36343a", "border-color: #eac27d"]);

      // the placed item takes an inset ring, so its size doesn't change. The row's drag preview is a copy in
      // <body>, outside the designer, so the same rule covers it; scoped to the static item only.
      expect(globalRules.find(r => r.selectors.includes(".shell-dark text-layout-designer .layout-item.static-item"))
                ?.selectors, "the designer's placed item and its drag preview copy")
         .toEqual([".shell-dark text-layout-designer .layout-item.static-item",
                   ".shell-dark .cdk-drag-preview .layout-item.static-item"]);
      expect(declarationsOf(".shell-dark text-layout-designer .layout-item.static-item"),
             "the hover surface, an amber inset ring")
         .toEqual(["background: #36343a", "box-shadow: inset 0 0 0 1px #eac27d"]);

      // the brown came through the token the component reads: in the dark shell it resolves to #3A2E1A. The
      // dark rules replace that fill; they neither read the token nor land on its value
      const root = scopeOf(globalRules.filter(r => r.selectors.length === 1 && r.selectors[0] === ":root"));
      const darkRoot = scopeOf(globalRules.filter(r => r.selectors.length === 1 &&
                                                        r.selectors[0] === ":root.shell-dark"));
      const brown = resolve("var(--inet-dark-warning-soft-color)", [darkRoot, root]).toUpperCase();
      expect(brown, "the warning-soft token the component reads is the brown in dark").toBe("#3A2E1A");

      for(const selector of [".shell-dark text-layout-designer .palette-chip.text-chip",
                             ".shell-dark text-layout-designer .layout-item.static-item"]) {
         const background = valueOf(globalRules.find(r => r.selectors.includes(selector)), "background");
         expect(background, `${selector} does not read the warning-soft token`)
            .not.toContain("--inet-dark-warning-soft-color");
         expect(resolve(background, [darkRoot, root]).toUpperCase(),
                `${selector} renders the hover surface, not the brown`).toBe("#36343A");
      }

      // the component's light fills and the app-wide warning token are untouched
      const component = read(TEXT_LAYOUT_DESIGNER);
      expect(component).toContain("&.text-chip   { background: var(--inet-dark-warning-soft-color, #fff3cd); }");
      expect(component).toContain("&.static-item  { background: var(--inet-dark-warning-soft-color, #fff3cd); }");

      // WCAG 1.4.11 (non-text 3:1): the amber edge on the palette; WCAG 1.4.3 (text 4.5:1): the chip text on its fill
      expect(contrast("#EAC27D", "#2D2B30")).toBeGreaterThanOrEqual(3);
      expect(contrast("#CAC4D0", "#36343A")).toBeGreaterThanOrEqual(4.5);
   });
});

describe("shell dark binding colours: texture strips and empty-image placeholder (V12)", () => {
   it("onlyTheLegacyGreyscaleImagesAreFiltered", () => {
      // one rule inverts the product's own greyscale images; an uploaded image is never matched
      const inverted = globalRules.filter(r => r.declarations.some(d => /^filter:\s*invert\(0\.88\)$/i.test(d)));
      expect(inverted, "one invert rule").toHaveLength(1);
      expect(inverted[0].selectors, "the texture strips and the empty-image placeholder only").toEqual([
         ".shell-dark linear-texture-pane img.ltp-strip",
         ".shell-dark image-scale-pane img[src$=\"assets/emptyimage.gif\"]",
         ".shell-dark image-preview-pane img[src$=\"assets/emptyimage.gif\"]",
      ]);
      expect(inverted[0].declarations).toEqual(["filter: invert(0.88)"]);

      // the two [src$=…] selectors match only while both producers still set this exact path
      const empty = "assets/emptyimage.gif";
      expect(read(app, "composer", "dialog", "vs", "image-scale-pane.component.ts"), "the scale pane's empty image")
         .toContain(`const EMPTY_IMAGE: string = "${empty}";`);
      expect(read(app, "widget", "image-editor", "image-preview-pane.component.ts"), "the preview pane's empty image")
         .toContain(`return "${empty}";`);

      // no other PR13 rule filters anything
      const pr13 = globalRules.filter(r => r.selectors.some(s => PR13_CLASSES.some(c => names(s, c))));
      expect(pr13.filter(r => r !== inverted[0] && r.declarations.some(d => /^filter\s*:/i.test(d))),
             "no other PR13 filter").toEqual([]);

      // the white box becomes #1F1F1F and the #3E3E3E stroke #B1B1B1: invert(a) is c(1-a) + (255-c)a
      const invert = (c: number) => c * (1 - .88) + (255 - c) * .88;
      const grey = (c: number) => `rgb(${c}, ${c}, ${c})`;
      expect(Math.round(invert(255))).toBe(0x1F);
      expect(Math.round(invert(0x3E))).toBe(0xB1);

      // WCAG 1.4.11 (non-text 3:1): the inverted stroke on the inverted box
      expect(contrast(grey(invert(0x3E)), grey(invert(255)))).toBeGreaterThanOrEqual(3);
   });
});

describe("shell dark binding colours: chart editor toolbar selected toggle (V13)", () => {
   const SELECTED = "var(--inet-shell-selected-bg-color)";

   it("chartToolbarSelectedToggleIsNeutralInDark", () => {
      // Dart Sass drops the quotes from identifier attribute values; the SCSS source keeps them
      const selectors = [".shell-dark .chart-toolbar-btn[aria-pressed=true]",
                         ".shell-dark .chart-toolbar-btn[aria-expanded=true]"];
      const toggle = globalRules.filter(r => r.selectors.join(", ") === selectors.join(", "));
      expect(toggle, "one dark rule for a pressed or open toggle").toHaveLength(1);

      // the neutral selected fill only: no color (the icons colour themselves) and no box-shadow (the
      // base rule's orange inset stays)
      expect(toggle[0].declarations, "the neutral selected fill").toEqual([`background-color: ${SELECTED}`]);

      // the base light rules are untouched, the inset included (pinned literals)
      const base = block(read(src, "scss", "_themeable.scss"), /^\.chart-toolbar-btn\s*\{/m);
      expect(base).toContain("background-color: var(--inet-primary-soft-color);");
      expect(base).toContain("box-shadow: inset 0 0 0 1px var(--inet-primary-color);");

      // the shared soft token is not changed: it still serves other dark surfaces
      expect(read(src, "scss", "_shell-dark.scss")).toContain("$dark-primary-soft: #3D2A15;");

      // the dark rule ties the base hover rule (0,3,0) and wins by order: shell-dark is imported last
      const globalScss = read(src, "global.scss");
      const imports = globalScss.indexOf("@import './scss/_imports';");
      const shellDark = globalScss.indexOf("@import './scss/shell-dark';");
      expect(imports, "global.scss imports _imports").toBeGreaterThanOrEqual(0);
      expect(shellDark, "shell-dark is imported after _imports").toBeGreaterThan(imports);

      // WCAG 1.4.11 (non-text 3:1): the icon glyph #ADA8B4 on the selected fill #4A4750
      expect(contrast("#ADA8B4", "#4A4750")).toBeGreaterThanOrEqual(3);

      // the orange inset, pinned as accepted values (owner r3), not >= 3: on its own fill, and against the
      // #5E5A66 group border and dividers
      expect(Math.abs(contrast("#D97A1A", "#4A4750") - 2.92), "inset on the fill, 2.92").toBeLessThanOrEqual(.01);
      expect(Math.abs(contrast("#D97A1A", "#5E5A66") - 2.16), "inset on the divider, 2.16").toBeLessThanOrEqual(.01);
   });

   it("chartToolbarRuleIsDarkScoped", () => {
      const dark = globalRules.filter(r => r.selectors.some(s => names(s, "chart-toolbar-btn")) &&
                                           r.declarations.some(d => d.includes(SELECTED)));
      expect(dark, "one rule paints the toolbar with the selected fill").toHaveLength(1);

      for(const s of dark[0].selectors) {
         expect(s, "dark-scoped").toMatch(SHELL_DARK);
      }
   });
});

// a declaration's value, by property name (case-insensitive)
const valueOf = (rule: Rule, property: string): string => {
   const d = rule.declarations.find(x => x.toLowerCase().startsWith(`${property}:`));

   if(!d) {
      throw new Error(`no ${property} in ${rule.selectors.join(", ")}`);
   }

   return d.slice(property.length + 1).trim();
};

// the custom properties a set of rules declares, later rules winning as the cascade does
type Scope = Map<string, string>;

const scopeOf = (found: Rule[]): Scope => {
   const scope: Scope = new Map();

   for(const r of found) {
      for(const d of r.declarations.filter(x => x.startsWith("--"))) {
         const i = d.indexOf(":");
         scope.set(d.slice(0, i).trim(), d.slice(i + 1).trim());
      }
   }

   return scope;
};

// a var() resolved against scopes ordered from the element outwards. A custom property declared at one
// scope resolves its own references from that scope outwards, as the browser computes it there. Every
// reference must resolve: a dark value that falls back to its light literal fails here.
function resolve(value: string, scopes: Scope[]): string {
   const m = value.trim().match(/^var\((--[\w-]+)(?:,[\s\S]*)?\)$/);

   if(!m) {
      return value.trim();
   }

   const i = scopes.findIndex(s => s.has(m[1]));

   if(i < 0) {
      throw new Error(`unresolved: ${m[1]}`);
   }

   return resolve(scopes[i].get(m[1]), scopes.slice(i));
}

// rgba(r, g, b, a) as an opaque rgb() and its alpha; other colours are opaque
const withAlpha = (color: string): [string, number] => {
   const m = color.trim().match(/^rgba\(\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*,\s*([\d.]+)\s*\)$/i);
   return m ? [`rgb(${m[1]}, ${m[2]}, ${m[3]})`, Number(m[4])] : [color.trim(), 1];
};

// the PR13 component sites: token read back from the component source, with today's light literal as the
// fallback (the dark value is the token's; light computes the literal)
const tokenIn = (text: string, pattern: RegExp, site: string): string => {
   const m = text.match(pattern);
   expect(m, `${site} reads a dark-only token`).not.toBeNull();
   return `var(${m[1]})`;
};

describe("shell dark binding colours: custom theme and dark values (O3, V1-V13)", () => {
   const AESTHETIC = join(app, "binding", "editor", "chart", "aesthetic");

   // the dark-only roles PR13's component substitutions read
   const DARK_ONLY = ["border-color", "border-strong-color", "surface-hover-color", "icon-color", "stroke-color",
                      "on-primary-text-color", "disabled-primary-bg", "shadow-color"].map(r => `--inet-dark-${r}`);

   it("customThemeComputesPreValues", () => {
      // every PR13 global rule names .shell-dark, which a custom-themed page never gets (ShellDarkMode.isDark):
      // the hint, the ghost, the chip, the placed static item, the image invert, the active align toggle's
      // glyph and Task 6b's toolbar fill
      const pr13 = globalRules.filter(r =>
         r.selectors.some(s => PR13_CLASSES.some(c => names(s, c))) ||
         r.selectors.some(s => names(s, "chart-toolbar-btn")) &&
         r.declarations.some(d => d.includes("var(--inet-shell-selected-bg-color)")));
      expect(pr13, "the seven PR13 global rules").toHaveLength(7);

      for(const s of pr13.flatMap(r => r.selectors)) {
         expect(s, "dark-scoped").toMatch(SHELL_DARK);
      }

      // custom-theme and shell-dark share one classappend, so a themed page is never dark; that test stays
      const palette = read(src, "scss", "shell-palette.spec.ts");
      expect(palette.split("custom-theme").length - 1, "custom-theme in shell-palette.spec.ts")
         .toBeGreaterThanOrEqual(1);
      expect(palette).toContain("shares one classappend with shell-dark on ${path}");

      // the component substitutions read dark-only roles, declared only under .shell-dark and never in
      // _variables.scss, so a light or themed page computes each fallback, today's literal
      const variables = read(src, "scss", "_variables.scss");

      for(const token of DARK_ONLY) {
         const declaring = globalRules.filter(r => r.declarations.some(d => d.startsWith(`${token}:`)));
         expect(declaring.length, `${token} is declared`).toBeGreaterThan(0);

         for(const s of declaring.flatMap(r => r.selectors)) {
            expect(s, `${token} is declared only in the dark shell`).toMatch(SHELL_DARK);
         }

         expect(variables, `${token} is not declared in _variables.scss`).not.toMatch(new RegExp(`${token}\\s*:`));
      }

      const sites: [string, RegExp][] = [
         [join(app, "binding", "editor", "fieldmc.component.scss"), /var\((--inet-dark-[\w-]+), #bbbbbb\)/],
         [join(app, "binding", "editor", "fieldmc.component.scss"), /var\((--inet-dark-[\w-]+), #eeeeee\)/],
         [join(AESTHETIC, "aesthetic-pane.scss"), /var\((--inet-dark-[\w-]+), lightgray\)/],
         [join(AESTHETIC, "aesthetic-field-mc.scss"), /var\((--inet-dark-[\w-]+), lightgray\)/],
         [join(AESTHETIC, "size-cell.component.ts"), /"1px solid var\((--inet-dark-[\w-]+), #cccccc\)"/],
         [join(AESTHETIC, "static-color-editor.component.ts"), /"var\((--inet-dark-[\w-]+), #c0c0c0\)"/],
         [join(app, "format", "objects", "binding-border-pane.component.ts"),
          /getPropertyValue\("(--inet-dark-[\w-]+)"\)\.trim\(\) \|\| "black"/],
         [BINDING_EDITOR, /color: var\((--inet-dark-[\w-]+), darkgray\)/],
         [join(app, "binding", "widget", "slider.component.scss"), /var\((--inet-dark-[\w-]+), #9e9e9e\)/],
         [join(app, "binding", "widget", "slider.component.scss"), /var\((--inet-dark-[\w-]+), #e0e0e0\)/],
         [join(app, "binding", "widget", "slider.component.scss"), /var\((--inet-dark-[\w-]+), rgba\(0, 0, 0, 0\.30\)\)/],
         [join(app, "binding", "widget", "slider.component.scss"), /var\((--inet-dark-[\w-]+), rgba\(0, 0, 0, 0\.38\)\)/],
      ];

      for(const [file, pattern] of sites) {
         const token = tokenIn(read(file), pattern, `${file} ${pattern}`);
         expect(DARK_ONLY.map(t => `var(${t})`), `${file} reads a dark-only role`).toContain(token);
      }
   });

   it("darkValuesMatchThePlanTable", () => {
      // the scopes the values resolve in: light :root, the dark shell, and the binding editor's left
      // container (a subtle container with its own hover)
      const ROOT = scopeOf(globalRules.filter(r => r.selectors.length === 1 && r.selectors[0] === ":root"));
      const DARK = scopeOf(globalRules.filter(r => r.selectors.length === 1 && r.selectors[0] === ":root.shell-dark"));
      const LEFT = scopeOf(globalRules.filter(r =>
         r.selectors[0].startsWith(":root.shell-dark .binding-editor .left-container:not(.modal *)") &&
         r.declarations.every(d => d.startsWith("--"))));
      const light = [ROOT];
      const dark = [DARK, ROOT];
      const left = [LEFT, DARK, ROOT];
      const shell = (token: string, scopes = dark) => resolve(`var(${token})`, scopes);

      // the surfaces under each site
      const surface = shell("--inet-shell-surface-default");
      const subtle = shell("--inet-shell-surface-subtle");
      const canvas = shell("--inet-shell-surface-canvas");
      const hover = shell("--inet-shell-surface-hover");
      expect([surface, subtle, canvas, hover].map(c => c.toUpperCase())).toEqual(["#252428", "#2D2B30", "#1C1B1F", "#36343A"]);

      const TEXT = 4.5;   // WCAG 1.4.3
      const NON_TEXT = 3; // WCAG 1.4.11

      // the ratio equals the table's within 0.01 and meets `need`; without a need it is an accepted or
      // exempt value from the non-text rulings, pinned by the tolerance alone
      const pin = (id: string, fg: string, bg: string, table: number, need?: number) => {
         const ratio = contrast(fg, bg);
         expect(Math.abs(ratio - table), `${id}: ${ratio.toFixed(4)} vs the table's ${table}`).toBeLessThanOrEqual(.01);

         if(need !== undefined) {
            expect(ratio, `${id} meets ${need}`).toBeGreaterThanOrEqual(need);
         }
      };

      // the one compiled rule for `selector` that declares `property`
      const global = (selector: string, property?: string): Rule => {
         const found = globalRules.filter(r => r.selectors.includes(selector) &&
            (!property || r.declarations.some(d => d.toLowerCase().startsWith(`${property}:`))));
         expect(found, `one rule for ${selector}`).toHaveLength(1);
         return found[0];
      };

      // V1 field hint: the compiled colour on the shelf and on the left container
      const hint = valueOf(global(".shell-dark .field-mc-hint:not(.txt-primary)"), "color");
      pin("V1 hint on the shelf", hint, surface, 6.64, TEXT);
      pin("V1 hint on the left container", hint, subtle, 6.03, TEXT);

      // V2 drag ghost: the compiled fill composited (unrounded) over white, a light canvas, the canvas and
      // the subtle surface; text A2 (and A, the Task 9 switch); the edge is accepted (not a control)
      const ghost = global(".shell-dark .show-drag-field");
      const [fill, alpha] = withAlpha(valueOf(ghost, "background"));
      const edge = valueOf(ghost, "border").split(/\s+/).pop();
      const a2 = resolve(valueOf(ghost, "color"), dark);
      const a = shell("--inet-text-strong-color");
      const lightCanvas = shell("--inet-shell-surface-canvas", light);
      expect(lightCanvas.toUpperCase()).toBe("#F8F7F4");
      const grounds: [string, number, number][] =
         [["#FFFFFF", 4.61, 5.62], [lightCanvas, 4.70, 5.72], [canvas, 7.84, 9.55], [subtle, 7.56, 9.20]];

      for(const [bg, ratioA2, ratioA] of grounds) {
         pin(`V2 A2 text over ${bg}`, a2, over(fill, alpha, bg), ratioA2, TEXT);
         pin(`V2 A text over ${bg}`, a, over(fill, alpha, bg), ratioA, TEXT);
      }
      pin("V2 A2 text on the 8-bit composite #58565A", a2, "#58565A", 4.60, TEXT);
      pin("V2 edge on the canvas (accepted)", edge, canvas, 2.55);
      pin("V2 edge on the subtle surface (accepted)", edge, subtle, 2.09);

      // V3 date-comparison tip: the component's token on its scrim over white, the canvas and the subtle surface
      const tip = resolve(tokenIn(read(BINDING_EDITOR), /\.dc-applied-indicator\s*\{\s*color: var\((--inet-dark-[\w-]+),/,
                                  "the tip"), dark);
      const [scrim, scrimAlpha] = withAlpha(resolve(tokenIn(read(BINDING_EDITOR),
                                                            /\.drag-indicator\s*\{[^}]*background: var\((--inet-dark-[\w-]+),/,
                                                            "the scrim"), dark));
      pin("V3 tip over white", tip, over(scrim, scrimAlpha, "#FFFFFF"), 4.87, TEXT);
      pin("V3 tip over the canvas", tip, over(scrim, scrimAlpha, canvas), 13.22, TEXT);
      pin("V3 tip over the subtle surface", tip, over(scrim, scrimAlpha, subtle), 12.51, TEXT);

      // V4 active align toggle: the compiled icon token (the glyph) on the component's primary fill
      const toggleGlyph = resolve(valueOf(global(".shell-dark text-layout-designer .style-toggle.active"),
                                          "--inet-icon-color"), dark);
      const toggleFill = read(TEXT_LAYOUT_DESIGNER).match(/&\.active \{ background: var\((--inet-[\w-]+), #0d6efd\);/);
      expect(toggleFill, "the active toggle's fill").not.toBeNull();
      pin("V4 active toggle glyph", toggleGlyph, shell(toggleFill[1]), 5.51, NON_TEXT);

      // V5, V5b grip stripes on a shelf and in the left container (accepted: decorative)
      const grip = read(app, "binding", "editor", "fieldmc.component.scss");
      const stripe = tokenIn(grip, /var\((--inet-dark-[\w-]+), #bbbbbb\)/, "the grip");
      const gap = tokenIn(grip, /var\((--inet-dark-[\w-]+), #eeeeee\)/, "the grip");
      pin("V5 stripe on a shelf", resolve(stripe, dark), surface, 2.30);
      pin("V5 second stripe on a shelf", resolve(gap, dark), surface, 1.26);
      expect(resolve(gap, left).toUpperCase(), "the left container's own hover").toBe("#3E3B42");
      pin("V5b stripe in the left container", resolve(stripe, left), subtle, 2.09);
      pin("V5b second stripe in the left container", resolve(gap, left), subtle, 1.27);

      // V6 aggregate divider and classic tile hover border (accepted: decorative lines)
      const divider = resolve(tokenIn(read(AESTHETIC, "aesthetic-pane.scss"),
                                      /var\((--inet-dark-[\w-]+), lightgray\)/, "the divider"), dark);
      const tileBorder = resolve(tokenIn(read(AESTHETIC, "aesthetic-field-mc.scss"),
                                         /var\((--inet-dark-[\w-]+), lightgray\)/, "the tile border"), dark);
      pin("V6 divider on the left container", divider, subtle, 1.50);
      pin("V6 tile hover border on a shelf", tileBorder, surface, 1.65);

      // V7 classic size swatch frame (accepted: the swatch's content identifies it)
      const frame = resolve(tokenIn(read(AESTHETIC, "size-cell.component.ts"),
                                    /"1px solid var\((--inet-dark-[\w-]+), #cccccc\)"/, "the frame"), dark);
      pin("V7 swatch frame on the left container", frame, subtle, 2.09);

      // V8, V8b classic slider: the handle meets 1.4.11; the inactive track and its ticks are accepted
      const slider = read(app, "binding", "widget", "slider.component.scss");
      const handle = resolve(tokenIn(slider, /--slider-handle-color: var\((--inet-dark-[\w-]+),/, "the handle"), dark);
      const active = resolve(tokenIn(slider, /--slider-active-track-color: var\((--inet-dark-[\w-]+),/, "the track"), dark);
      const inactive = resolve(tokenIn(slider, /--slider-inactive-track-color: var\((--inet-dark-[\w-]+),/, "the track"), dark);
      const tick = resolve(tokenIn(slider, /--slider-tick-color: var\((--inet-dark-[\w-]+),/, "the ticks"), dark);
      pin("V8 handle on the dropdown", handle, surface, 6.64, NON_TEXT);
      pin("V8 inactive track on the dropdown (accepted)", inactive, surface, 2.30);
      pin("V8b tick on the active track", tick, active, 7.37, NON_TEXT);
      pin("V8b tick on the inactive track (accepted)", tick, inactive, 2.55);

      // V9 text chip and placed static item: the compiled amber edge and ring, the chip text unchanged
      const chip = global(".shell-dark text-layout-designer .palette-chip.text-chip");
      const placed = global(".shell-dark text-layout-designer .layout-item.static-item");
      const chipFill = valueOf(chip, "background");
      const chipEdge = valueOf(chip, "border-color");
      const ring = valueOf(placed, "box-shadow").split(/\s+/).pop();
      const chipText = shell("--inet-text-color");
      pin("V9 chip edge on the palette", chipEdge, subtle, 8.34, NON_TEXT);
      pin("V9 chip edge on its fill", chipEdge, chipFill, 7.32, NON_TEXT);
      pin("V9 placed ring on its row", ring, surface, 9.19, NON_TEXT);
      pin("V9 chip text on its fill", chipText, chipFill, 7.21, TEXT);
      pin("V9 chip fill on the palette (accepted: the amber edge identifies it)", chipFill, subtle, 1.14);

      // V10 Custom swatch caps (accepted: mirrors light's dim caps (1.82); the still-vivid ramp beside them
      // identifies the control). The caps are clickable: a click selects the Custom ramp, so they are not a
      // disabled control. The token over the surface, at full opacity. The
      // template's [disabled]="isDisabled" binds FixedDropdownDirective's own @Input() disabled
      // (widget/fixed-dropdown/fixed-dropdown.directive.ts:42), not the button's property, so the button is
      // never :disabled and takes no $btn-disabled-opacity; the directive refuses to open (:163).
      // static-color-editor.component.spec.ts pins that binding: if the button becomes :disabled, recompute.
      const [disabled, disabledAlpha] = withAlpha(resolve(tokenIn(read(AESTHETIC, "static-color-editor.component.ts"),
                                                                  /"var\((--inet-dark-[\w-]+), #c0c0c0\)"/, "the swatch"), dark));
      const swatch = over(disabled, disabledAlpha, surface);
      channels(swatch).forEach((c, i) => expect(Math.abs(c - [60.16, 58.56, 63.16][i]), `V10 channel ${i}`)
         .toBeLessThanOrEqual(1e-9));
      pin("V10 Custom swatch caps (accepted)", swatch, surface, 1.38);

      // V11 border preview fallback stroke: the main look's canvas only (the Format panel's popup in the
      // modern look draws its preview as DOM lines in the text token, Bug #84170), so this site stays
      const stroke = resolve(tokenIn(read(app, "format", "objects", "binding-border-pane.component.ts"),
                                     /getPropertyValue\("(--inet-dark-[\w-]+)"\)/, "the stroke"), dark);
      pin("V11 fallback stroke on the dialog", stroke, surface, 11.90, NON_TEXT);

      // V12 inverted images: invert(a) per channel, unrounded. The image pixels: white box, #3E3E3E stroke,
      // #F5F5F5 placeholder with #7E7D7D text
      const amount = Number(valueOf(global(".shell-dark linear-texture-pane img.ltp-strip"), "filter")
                               .match(/^invert\(([\d.]+)\)$/)[1]);
      const invert = (color: string) => `rgb(${channels(color).map(c => c * (1 - amount) + (255 - c) * amount).join(", ")})`;
      pin("V12 box on the dropdown (accepted: the image's background)", invert("#FFFFFF"), surface, 1.07);
      pin("V12 box on a hovered row (accepted)", invert("#FFFFFF"), hover, 1.35);
      pin("V12 strokes on the box", invert("#3E3E3E"), invert("#FFFFFF"), 7.75, NON_TEXT);
      // an image of text: not below light's 3.76
      pin("V12 placeholder text", invert("#7E7D7D"), invert("#F5F5F5"), 3.89, contrast("#7E7D7D", "#F5F5F5"));

      // V13 chart toolbar selected toggle: the compiled fill; the glyph meets 1.4.11; the orange inset is
      // accepted (owner r3); the pressed + disabled toggle is exempt
      const selected = resolve(valueOf(global(".shell-dark .chart-toolbar-btn[aria-pressed=true]"), "background-color"), dark);
      const glyph = shell("--inet-icon-color");
      const inset = resolve(valueOf(global(".chart-toolbar-btn[aria-pressed=true]", "box-shadow"), "box-shadow").split(/\s+/).pop(), dark);
      const groupBorder = resolve(valueOf(global(".chart-toolbar-btn + .chart-toolbar-btn", "border-left"), "border-left")
                                     .split(/\s+/).pop(), dark);
      const fade = Number(shell("--inet-input-disabled-opacity"));
      pin("V13 glyph on the selected fill", glyph, selected, 3.92, NON_TEXT);
      pin("V13 inset on the selected fill (accepted)", inset, selected, 2.92);
      pin("V13 inset against the group border (accepted)", inset, groupBorder, 2.16);
      pin("V13 fill on the strip", selected, surface, 1.70);
      pin("V13 pressed + disabled fill (exempt)", over(selected, fade, surface), surface, 1.28);
   });
});
