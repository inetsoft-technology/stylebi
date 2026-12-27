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
 * The contrast values of the Date field (Bug #85437, C5, C6, C10, C12, B7): the ratios are
 * computed from the token values read from the stylesheets and compared with the issue's figures.
 * The component stylesheets must use the tokens (with the issue's fallbacks) and never an opacity.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const src = join(__dirname, "..");
const read = (relPath: string): string => readFileSync(join(src, relPath), "utf-8");

function luminance(hex: string): number {
   const c = [1, 3, 5].map(i => parseInt(hex.substring(i, i + 2), 16) / 255)
      .map(v => v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
   return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
}

function ratio(a: string, b: string): number {
   const la = luminance(a);
   const lb = luminance(b);
   return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

// a custom property declared in a stylesheet: --name: #HEX
function token(file: string, name: string): string {
   const m = new RegExp("--" + name + ":\\s*(#[0-9A-Fa-f]{6})").exec(read(file));

   if(!m) {
      throw new Error("token --" + name + " not found in " + file);
   }

   return m[1].toUpperCase();
}

// a Sass variable: $name: #HEX
function variable(file: string, name: string): string {
   const m = new RegExp("\\$" + name + ":\\s*(#[0-9A-Fa-f]{6})").exec(read(file));

   if(!m) {
      throw new Error("variable $" + name + " not found in " + file);
   }

   return m[1].toUpperCase();
}

const VIZ = "scss/_viz-tokens.scss";
const VARS = "scss/_variables.scss";
const DARK = "scss/_shell-dark.scss";

const light = {
   surface: variable(VARS, "shell-surface-default"),
   text: variable(VARS, "shell-text-default"),
   muted: variable(VARS, "shell-text-muted"),
   hover: token(VIZ, "inet-viz-hover-bg-modern"),
   tint: token(VIZ, "inet-viz-selected-bg-modern"),
   cap: token(VIZ, "inet-viz-selected-text-modern"),
   line: token(VIZ, "inet-viz-selected-border-modern"),
   primary: variable(VARS, "shell-primary"),
   danger: variable(VARS, "shell-danger")
};

const dark = {
   surface: token(VIZ, "inet-viz-surface-dark"),
   text: token(VIZ, "inet-viz-text-emphasis-dark"),
   body: token(VIZ, "inet-viz-text-dark"),
   muted: variable(DARK, "dark-text-muted"),
   subtle: token(VIZ, "inet-viz-text-subtle-dark"),
   hover: token(VIZ, "inet-viz-hover-bg-dark"),
   tint: token(VIZ, "inet-viz-selected-bg-dark"),
   cap: token(VIZ, "inet-viz-selected-text-dark"),
   line: token(VIZ, "inet-viz-selected-border-dark"),
   hairline: token(VIZ, "inet-viz-hairline-dark")
};

const near = (actual: number, expected: number) => expect(actual).toBeCloseTo(expected, 1);

describe("Date field contrast, light mark (C5, B2, B7, C12)", () => {
   it("C5 day number on the surface 12.47, on the hover tint 11.23, on the range tint 10.68", () => {
      near(ratio(light.text, light.surface), 12.47);
      near(ratio(light.text, light.hover), 11.23);
      near(ratio(light.text, light.tint), 10.68);
   });

   it("C5 neighbouring-month number, weekday and nav icon 5.59 (4.78 on the tint)", () => {
      near(ratio(light.muted, light.surface), 5.59);
      near(ratio(light.muted, light.tint), 4.78);
      expect(ratio(light.muted, light.tint)).toBeGreaterThanOrEqual(4.5);
   });

   it("C5 cap number on the cap fill and the cap fill against the surface 11.96", () => {
      near(ratio(light.surface, light.cap), 11.96);
      near(ratio(light.cap, light.surface), 11.96);
   });

   it("B7 the pill text on its fill 10.68; the focus ring on the surface is above 3", () => {
      near(ratio(light.text, light.tint), 10.68);
      expect(ratio(light.primary, light.surface)).toBeGreaterThanOrEqual(3);
   });

   it("D1 the ring is drawn against the surface through a 2px surface gap: above 3 where the tint is below", () => {
      // the ring on the range tint alone is below 3:1 (the criteria check, B-1)
      expect(ratio(light.primary, light.tint)).toBeLessThan(3);
      expect(ratio(light.primary, light.surface)).toBeGreaterThanOrEqual(3);
   });

   it("C12 error text 4.57 and the clamp and limits text 5.59 on the surface", () => {
      near(ratio(light.danger, light.surface), 4.57);
      near(ratio(light.muted, light.surface), 5.59);
   });

   it("C9 the accepted low values are the issue's: range tint 1.17, line 1.43", () => {
      near(ratio(light.tint, light.surface), 1.17);
      near(ratio(light.line, light.surface), 1.43);
   });
});

describe("Date field contrast, dark mark (C6, B3, B7, C12)", () => {
   it("C6 day number on the surface 11.90, on the hover tint 10.24, on the range tint 9.38", () => {
      near(ratio(dark.text, dark.surface), 11.90);
      near(ratio(dark.text, dark.hover), 10.24);
      near(ratio(dark.text, dark.tint), 9.38);
   });

   it("C6 neighbouring-month number, weekday and the muted text 6.64 (5.23 on the tint)", () => {
      near(ratio(dark.muted, dark.surface), 6.64);
      near(ratio(dark.muted, dark.tint), 5.23);
   });

   it("C6 cap number on the cap fill and the cap fill against the surface 11.91", () => {
      near(ratio(dark.surface, dark.cap), 11.91);
   });

   it("C6 the nav icon 4.87 on the dark surface (non-text 3:1), drawn in --inet-viz-text-subtle-dark", () => {
      expect(read("app/vsobjects/objects/calendar/date-field-panel.component.scss"))
         .toContain("--dfp-nav-icon: var(--inet-viz-text-subtle-dark, #938F99)");
      expect(dark.subtle).toBe("#938F99");
      near(ratio(dark.subtle, dark.surface), 4.87);
      expect(ratio(dark.subtle, dark.surface)).toBeGreaterThanOrEqual(3);
   });

   it("B3 placeholder and title 9.05 on the dark surface", () => {
      near(ratio(dark.body, dark.surface), 9.05);
   });

   it("C12 the dark error text 7.74", () => {
      expect(read(DARK)).toContain("--inet-dark-danger-text-color");
      near(ratio("#F2A3A3", dark.surface), 7.74);
   });

   it("C9 the dark band line 8.28 on the surface", () => {
      near(ratio(dark.line, dark.surface), 8.28);
   });
});

describe("Date field stylesheets (C10, N-17)", () => {
   const field = read("app/vsobjects/objects/calendar/date-field.component.scss");
   const panel = read("app/vsobjects/objects/calendar/date-field-panel.component.scss").replace(/\r\n/g, "\n");
   const code = (css: string) => css.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");

   it("C10 Apply and Cancel are the shared primary and secondary buttons, the disabled state is a grey fill, never an opacity", () => {
      const html = read("app/vsobjects/objects/calendar/date-field-panel.component.html");
      expect(html).toContain('class="btn btn-primary dfp-apply"');
      expect(html).toContain('class="btn btn-secondary dfp-cancel"');
      expect(panel).not.toContain("--inet-button-primary-bg-color");
      expect(code(field)).not.toMatch(/opacity\s*:/);
      expect(code(panel)).not.toMatch(/opacity\s*:/);
      near(ratio("#202020", light.primary), 5.24);
   });

   it("C10 the disabled Apply is the issue's grey: light rgb(241,239,234), dark rgb(58,56,61)", () => {
      expect(panel).toContain("var(--inet-input-disabled-bg-color, #F1EFEA)");
      expect(panel).toContain("var(--inet-viz-hairline-dark, #3A383D)");
      expect(dark.hairline).toBe("#3A383D");
   });

   it("B2 and B3 the box takes its states from the tokens of section 9", () => {
      for(const name of ["--inet-input-border-color", "--inet-shell-border-control",
                         "--inet-viz-hover-bg", "--inet-danger-color", "--inet-input-disabled-bg-color",
                         "--inet-viz-surface-dark", "--inet-viz-hairline-dark",
                         "--inet-viz-text-subtle-dark", "--inet-viz-hover-bg-dark",
                         "--inet-radius-xl", "--inet-radius-pill", "--inet-primary-color"]) {
         expect(field).toContain(name);
      }
   });

   it("D1 every panel focus ring is the primary ring with a 2px surface gap, and forced colours get CanvasText", () => {
      expect(panel).toMatch(/@mixin dfp-ring \{[^}]*outline: 2px solid var\(--inet-primary-color[^}]*outline-offset: 2px[^}]*box-shadow: 0 0 0 2px var\(--dfp-surface\), 0 0 0 4px var\(--inet-primary-color/);
      expect(panel).toContain("outline: 2px solid CanvasText !important");
      expect(panel).toContain("background-color: Highlight");
      expect(panel).toContain("color: HighlightText");
   });

   it("F1 Clear, Today, Cancel, Apply and the inputs take the ring on :focus-visible and it survives the global outline reset", () => {
      const ring = /&:focus-visible \{\s*@include dfp-ring;/;

      for(const sel of [".dfp-clear,\n.dfp-today", ".dfp-footer .btn.dfp-cancel,\n.dfp-footer .btn.dfp-apply", ".dfp-input"]) {
         const start = panel.indexOf("\n" + sel + " {");
         expect(start).toBeGreaterThan(-1);
         const end = panel.indexOf("\n}\n", start);
         expect(panel.substring(start, end)).toMatch(ring);
      }

      // the bundle's `button:focus-visible { outline: none !important }` is beaten by !important
      expect(panel).toMatch(/@mixin dfp-ring \{[^}]*outline: 2px solid var\(--inet-primary-color[^;]*!important;/);
      for(const sel of [".dfp-clear:focus-visible", ".dfp-today:focus-visible", ".dfp-cancel:focus-visible",
                        ".dfp-apply:focus-visible"]) {
         expect(panel).toContain(sel);
      }
   });

   it("B4 the box ring is 2px with a 1px offset and CanvasText in forced colours", () => {
      expect(field).toMatch(/\.df-box:focus-visible \{\s*outline: 2px solid var\(--inet-primary-color[^;]*;\s*outline-offset: 1px;/);
      expect(field).toContain("outline: 2px solid CanvasText");
   });

   it("H6 the panel surface is opaque: the surface token, never a transparent colour", () => {
      expect(panel).toMatch(/background-color: var\(--dfp-surface\);/);
      expect(code(panel)).not.toContain("transparent;\n  box-shadow");
   });
});

describe("Date field panel on a classic-mark dashboard (A4)", () => {
   const viz = read(VIZ);

   it("a panel with neither viz-modern nor viz-dark declares the legacy state tokens itself", () => {
      // the panel hangs under body.viz-shell, whose modern tokens would be inherited otherwise
      const m = /\.dropdown-datepicker\.date-field-panel:not\(\.viz-modern\):not\(\.viz-dark\)\s*\{([^}]*)\}/
         .exec(viz);
      expect(m).not.toBeNull();
      expect(m[1]).toContain("@include inet-viz-legacy-state-tokens;");
   });

   it("the legacy mixin resolves the classic selected and hover tokens, not the modern ones", () => {
      const mixin = /@mixin inet-viz-legacy-state-tokens \{([^}]*)\}/.exec(viz)[1];
      expect(mixin).toContain("--inet-viz-selected-bg: var(--inet-shell-selected-bg-color);");
      expect(mixin).toContain("--inet-viz-hover-bg: var(--inet-ws-row-hover-bg);");
      expect(mixin).not.toContain("--inet-viz-selected-bg-modern");
   });

   it("the rule does not match a modern or dark-marked panel", () => {
      expect(viz).not.toMatch(/\.dropdown-datepicker\.date-field-panel\s*\{/);
      expect(viz).not.toMatch(/\.date-field-panel\.viz-modern[^{]*\{[^}]*inet-viz-legacy-state-tokens/);
   });
});
