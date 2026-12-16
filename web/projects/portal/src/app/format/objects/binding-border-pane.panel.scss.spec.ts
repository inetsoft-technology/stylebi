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
 * The Border popup's styles in the modern look (Bug #84170): the row layout, the caption, the
 * selected and focus cues, the epic tokens only, and the contrast of those tokens. jsdom has no
 * layout, so the declarations are read from the source and the contrast is computed from the shell
 * palette values declared in the stylesheets. Expected values are the issue's criteria 1-5, 16, 17,
 * 22 and 32.
 */

import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const here = dirname(fileURLToPath(import.meta.url));
const scssDir = join(here, "..", "..", "..", "scss");
const read = (...p: string[]) => readFileSync(join(...p), "utf-8");
const component = read(here, "binding-border-pane.component.scss");

// the panel block this change added: everything from its comment to the end of the file
const start = component.indexOf("// Bug #84170");
const panel = component.slice(start);

// the declarations of the first rule whose selector is `selector` inside the panel block
function rule(selector: string): string {
   const i = panel.indexOf(selector + " {");

   if(i < 0) {
      throw new Error(`rule not found: ${selector}`);
   }

   let depth = 0;

   for(let j = panel.indexOf("{", i); j < panel.length; j++) {
      if(panel[j] === "{") {
         depth++;
      }
      else if(panel[j] === "}" && --depth === 0) {
         return panel.slice(panel.indexOf("{", i) + 1, j);
      }
   }

   throw new Error(`unbalanced: ${selector}`);
}

// the declarations of a rule, without nested rules
const own = (text: string): string => text.replace(/[^;{}]*\{[^{}]*(\{[^{}]*\}[^{}]*)*\}/g, "");

describe("Border popup styles, panel scope (A, B, C)", () => {
   it("[all] every new rule sits under the modern panel scope", () => {
      expect(start).toBeGreaterThan(0);
      expect(panel).toContain(":host-context(.viz-shell) .popup-editor__container--panel {");
      // nothing of the new block is outside the scope: one top-level rule only
      expect(panel.match(/^[^\s/}][^\n]*\{$/gm)).toHaveLength(1);
   });

   it("[all] uses the epic tokens only: no colour literal, no new token", () => {
      const code = panel.replace(/\/\/[^\n]*/g, "");

      expect(code).not.toMatch(/#[0-9a-fA-F]{3,8}\b/);
      expect(code).not.toMatch(/\brgba?\(/);
      const tokens = Array.from(code.matchAll(/var\((--[\w-]+)/g)).map(m => m[1]);
      expect(tokens.length).toBeGreaterThan(10);
      expect(tokens.every(t => t.startsWith("--inet-"))).toBe(true);
      expect(code).not.toMatch(/^\s*--[\w-]+\s*:/m);
   });

   it("[2] the box diagram is 30 + 8 + 72 + 8 + 30 = 148 high; the centre column is 112 minimum", () => {
      const sides = own(rule(".border-popup__sides"));

      expect(sides).toContain("display: grid");
      expect(sides).toContain("grid-template-columns: minmax(max-content, 1fr) 112px minmax(max-content, 1fr)");
      expect(sides).toContain(
         "grid-template-rows: var(--inet-control-height-md) 72px var(--inet-control-height-md)");
      expect(sides).toContain("column-gap: var(--inet-space-4)");
      expect(sides).toContain("row-gap: var(--inet-space-4)");
      expect(sides).toContain("justify-items: center");
   });

   it("[2] side buttons are 30 high, at least 56 wide, never wrap; the centre box is 112 x 72", () => {
      const side = rule(".border-popup__side");
      const all = rule('&[data-side="all"]');

      expect(side).toContain("min-width: 56px");
      expect(side).toContain("height: var(--inet-control-height-md)");
      expect(side).toContain("white-space: nowrap");
      expect(side).toContain("border: 1px solid var(--inet-default-border-color)");
      expect(all).toContain("width: 112px");
      expect(all).toContain("height: 72px");
      // Left on the left content edge, Right on the right one, the gaps are what remains
      expect(side).toContain('&[data-side="left"] { grid-column: 1; grid-row: 2; justify-self: start; }');
      expect(side).toContain('&[data-side="right"] { grid-column: 3; grid-row: 2; justify-self: end; }');
   });

   it("[2] the glyph is 14 px and the label never wraps or clips", () => {
      expect(rule(".border-popup__glyph")).toContain("font-size: 14px");
      expect(rule(".border-popup__glyph")).toContain("width: 14px");
      expect(rule(".border-popup__label")).toContain("white-space: nowrap");
      expect(rule(".border-popup__label")).not.toContain("overflow");
   });

   it("[4] the preview lines are 2 px in the text colour, inside the frame", () => {
      const line = rule(".border-popup__line");

      expect(line).toContain("background-color: var(--inet-text-color)");
      expect(line).toContain('&[data-edge="top"] { top: 0; left: 0; right: 0; height: 2px; }');
      expect(line).toContain('&[data-edge="left"] { left: 0; top: 0; bottom: 0; width: 2px; }');
      expect(rule(".border-popup__preview")).toContain("inset: 0");
   });

   it("[5] the caption is one line, 12 px, muted, 16 px high, 8 px below the row", () => {
      const caption = rule(".border-popup__caption");

      expect(caption).toContain("height: 16px");
      expect(caption).toContain("margin-top: var(--inet-space-4)");
      expect(caption).toContain("font-size: 12px");
      expect(caption).toContain("color: var(--inet-text-muted-color)");
      expect(caption).toContain("text-overflow: ellipsis");
      expect(caption).toContain("white-space: nowrap");
   });

   it("[16, 17] the selected cue is the epic fill and a 2 px muted outline, outside on All sides",
      () => {
         const side = rule(".border-popup__side");

         expect(side).toContain('&[aria-checked="true"] {');
         expect(side).toContain("background-color: var(--inet-selected-item-bg-color)");
         expect(side).toContain("box-shadow: inset 0 0 0 2px var(--inet-text-muted-color)");
         expect(side).toContain("box-shadow: 0 0 0 2px var(--inet-text-muted-color)");
         // the label of a selected control stays in the text token, never the muted one
         expect(own(side)).toContain("color: var(--inet-text-color)");
      });

   it("[22] hover is the neutral hover fill, focus-visible the product's solid ring token", () => {
      const side = rule(".border-popup__side");

      expect(side).toContain("background-color: var(--inet-ui-neutral-hover-bg-color)");
      expect(side).toContain("&:focus-visible {");
      expect(side).toContain("box-shadow: var(--inet-focus-ring)");
   });

   it("[13] the disabled Colour is dimmed to 0.5", () => {
      expect(rule(".border-popup__disabled")).toContain("opacity: 0.5");
   });
});

// ---------------------------------------------------------------------------
// [32] contrast: the palette values the tokens resolve to, read from the stylesheets
// ---------------------------------------------------------------------------

const variables = read(scssDir, "_variables.scss");
const shellDark = read(scssDir, "_shell-dark.scss");
const sassVar = (text: string, name: string): string => {
   const m = text.match(new RegExp("^\\$" + name.replace("$", "") + ":\\s*(#[0-9A-Fa-f]{6})", "m"));

   if(!m) {
      throw new Error(`sass variable not found: ${name}`);
   }

   return m[1];
};

const luminance = (hex: string): number => {
   const [r, g, b] = [1, 3, 5].map(i => {
      const s = parseInt(hex.slice(i, i + 2), 16) / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
   });

   return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};

const contrast = (fg: string, bg: string): number => {
   const [hi, lo] = [luminance(fg), luminance(bg)].sort((a, b) => b - a);
   return (hi + 0.05) / (lo + 0.05);
};

// the shell state tokens the popup reads in the light shell: the muted text and the focus ring are
// declared literally in inet-shell-state-tokens
const stateToken = (name: string): string => {
   const m = variables.match(new RegExp(name + ":\\s*(#[0-9A-Fa-f]{6})"));

   if(!m) {
      throw new Error(`state token not found: ${name}`);
   }

   return m[1];
};

const LIGHT = {
   card: sassVar(variables, "shell-surface-default"),
   text: sassVar(variables, "shell-text-default"),
   muted: stateToken("--inet-text-muted-color"),
   selected: sassVar(variables, "shell-selected-bg-strong"),
   hover: sassVar(variables, "shell-hover-default"),
   ring: stateToken("--inet-focus-ring-color"),
   frame: sassVar(variables, "shell-border-default"),
};
const DARK = {
   card: sassVar(shellDark, "dark-surface-default"),
   text: sassVar(shellDark, "dark-text-default"),
   muted: sassVar(shellDark, "dark-text-muted"),
   selected: sassVar(shellDark, "dark-selected-bg"),
   hover: sassVar(shellDark, "dark-surface-hover"),
   ring: sassVar(shellDark, "dark-link"),
   frame: sassVar(shellDark, "dark-border-default"),
};

describe("Border popup contrast, light and dark shell (A, B, C)", () => {
   it("[32] the shell palette is the one the issue computed from", () => {
      expect(LIGHT).toMatchObject({ card: "#FFFFFF", text: "#35342F", muted: "#5F5E56",
                                    selected: "#DFD9CC", hover: "#E9E5DD", ring: "#B4610F" });
      // the dark selected fill (#4A4750 expected) is confirmed on the stylesheet
      expect(DARK).toMatchObject({ card: "#252428", text: "#CAC4D0", muted: "#ADA8B4",
                                   selected: "#4A4750", hover: "#36343A", ring: "#F0A75A" });
   });

   // [pair, colours, light ratio, dark ratio, minimum]; the muted-on-selected pair is not used for a label
   const ROWS: [string, (p: typeof LIGHT) => [string, string], number, number, number][] = [
      ["text on card", p => [p.text, p.card], 12.47, 9.05, 4.5],
      ["muted text and caption on card", p => [p.muted, p.card], 6.52, 6.64, 4.5],
      ["text on hover fill", p => [p.text, p.hover], 9.93, 7.21, 4.5],
      ["text on selected fill", p => [p.text, p.selected], 8.87, 5.34, 4.5],
      ["muted on selected fill", p => [p.muted, p.selected], 4.64, 3.91, 3],
      ["selected outline (muted) on card", p => [p.muted, p.card], 6.52, 6.64, 3],
      ["selected outline on selected fill", p => [p.muted, p.selected], 4.64, 3.91, 3],
      ["focus ring on card", p => [p.ring, p.card], 4.51, 7.62, 3],
      ["focus ring on hover fill", p => [p.ring, p.hover], 3.59, 6.07, 3],
      ["focus ring on selected fill", p => [p.ring, p.selected], 3.21, 4.50, 3],
      ["preview line (text) on card", p => [p.text, p.card], 12.47, 9.05, 3],
      ["preview line on hover fill", p => [p.text, p.hover], 9.93, 7.21, 3],
      ["preview line on selected fill", p => [p.text, p.selected], 8.87, 5.34, 3],
   ];

   it.each(ROWS)("[32] %s", (_pair, pick, light, dark, minimum) => {
      const l = contrast(...pick(LIGHT));
      const d = contrast(...pick(DARK));

      expect(l).toBeCloseTo(light, 1);
      expect(d).toBeCloseTo(dark, 1);

      expect(l).toBeGreaterThanOrEqual(minimum);
      expect(d).toBeGreaterThanOrEqual(minimum);
   });

   it("[32] the frames and the selected fill are below 3:1 on the card by design", () => {
      expect(contrast(LIGHT.frame, LIGHT.card)).toBeCloseTo(1.46, 1);
      expect(contrast(DARK.frame, DARK.card)).toBeCloseTo(1.65, 1);
      expect(contrast(LIGHT.selected, LIGHT.card)).toBeCloseTo(1.41, 1);
      expect(contrast(DARK.selected, DARK.card)).toBeCloseTo(1.70, 1);
   });

   it("[32] the saved default line #DADADA is why the preview never draws the user's colour", () => {
      expect(contrast("#DADADA", LIGHT.card)).toBeCloseTo(1.40, 1);
      expect(contrast("#DADADA", DARK.card)).toBeCloseTo(11.03, 1);
   });
});
