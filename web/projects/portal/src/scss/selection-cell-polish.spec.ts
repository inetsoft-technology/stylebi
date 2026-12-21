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
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

// Selection list cell polish (#84650 excluded rows, #84651 Others... row, #84652 dark hover). The cell
// rules themselves are in selection-cell-states.spec.ts; this file pins the Others... row rules, the
// template contract that keeps Classic unchanged, and the token values with their contrast.

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (path: string) => readFileSync(join(__dirname, "..", path), "utf-8").replace(/\r\n/g, "\n");
const tokens = read("scss/_viz-tokens.scss");
const scss = read("app/vsobjects/objects/selection/vs-selection.component.scss");
const html = read("app/vsobjects/objects/selection/vs-selection.component.html");

const token = (name: string): string => {
   const m = tokens.match(new RegExp(`${name}:\\s*([^;]+);`));
   expect(m, `token not declared: ${name}`).not.toBeNull();
   return m[1].trim();
};

const rgb = (hex: string): number[] => [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16));
const lin = (v: number) => { v /= 255; return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
const lum = (c: number[]) => 0.2126 * lin(c[0]) + 0.7152 * lin(c[1]) + 0.0722 * lin(c[2]);
const contrast = (a: number[], b: number[]) => {
   const x = lum(a), y = lum(b);

   return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
};
// the foreground drawn at `alpha` over `bg`
const over = (fg: number[], bg: number[], alpha: number) => fg.map((v, i) => Math.round(v * alpha + bg[i] * (1 - alpha)));

describe("selection list Others... row (#84651)", () => {
   const modern = scss.slice(scss.indexOf("// Modern look (#84651)"), scss.indexOf(".selection-list-header {"));

   it("keeps the Classic rules for the row untouched", () => {
      expect(scss).toMatch(/\n\.show-others \{\s*padding-left: 2px;\s*display: flex;\s*align-items: center;\s*\}/);
      expect(scss).toMatch(/\n\.show-others-icon \{\s*padding-right: 2px;\s*\}/);
   });

   it("gates every new rule on .viz-modern or .viz-dark", () => {
      const selectors = [...modern.matchAll(/^(:host-context\([^{]+)\{/gm)].map(m => m[1].trim());

      expect(selectors).toEqual([":host-context(.viz-modern) .show-others", ":host-context(.viz-dark) .show-others.show-others-live:hover::before"]);
   });

   it("puts the label on the value rows' text start: 2px row inset, 1px icon gap, 2px label padding", () => {
      expect(modern).toMatch(/\.show-others-icon \{\s*padding-right: 1px;/);
      expect(modern).toMatch(/\.show-others-label \{\s*padding-left: 2px;/);
   });

   it("draws the cell hover on a viewer row from the cell tokens, over the row's own background", () => {
      expect(modern).toMatch(/isolation: isolate/);
      expect(modern).toMatch(/inset: 0;\s*z-index: -1;\s*pointer-events: none;/);
      expect(modern).toMatch(/&\.show-others-live:hover::before \{\s*background-color: var\(--inet-viz-hover-bg-modern\);/);
      expect(modern).toMatch(/\.show-others\.show-others-live:hover::before \{\s*background-color: var\(--inet-viz-cell-hover-bg-dark\);/);
   });

   it("still reads as an action: the plus box stays and the icon takes the pointer", () => {
      expect(modern).toMatch(/\.show-others-icon \{[^}]*cursor: pointer/);
      expect(html).toContain("plus-box-outline-icon");
   });

   it("keeps the click handlers and does not change the row height outside the modern look", () => {
      expect(html).toContain('(click)="expandList($event)"');
      expect(html).toContain('(click)="showAllValues($event)"');
      expect(html.match(/\[style\.min-height\.px\]="model\.vizModern \? cellHeight : null"/g)).toHaveLength(2);
      expect(html.match(/\[style\.padding-left\.px\]="model\.vizModern \? othersFormat\?\.padding\?\.left : null"/g))
         .toHaveLength(2);
      expect(html.match(/\[class\.show-others-live\]="viewer"/g)).toHaveLength(2);
      expect(modern).not.toMatch(/(^|[^-])height:/);
   });

   it("labels both the More (n) and the Others... text with the same label class", () => {
      expect(html).toMatch(/class="show-others-label"[^>]*>_#\(More\)/);
      expect(html).toMatch(/class="show-others-label"[^>]*>_#\(Others\)\.\.\.<\/span>/);
   });
});

describe("selection cell dark hover and excluded label tokens (#84650, #84652)", () => {
   const card = rgb(token("--inet-viz-surface-dark"));
   const hover = rgb(token("--inet-viz-cell-hover-bg-dark"));
   const selected = rgb(token("--inet-viz-cell-selected-bg-dark"));
   const textTiers = [token("--inet-viz-text-emphasis-dark"), token("--inet-viz-text-dark")].map(rgb);

   it("keeps the shared dark hover token as it was; only the cell has its own step", () => {
      expect(token("--inet-viz-hover-bg-dark")).toBe("#26313A");
   });

   it("makes the dark hover at least 1.3:1 against the card, up from 1.16:1", () => {
      expect(contrast(rgb("#26313A"), card)).toBeLessThan(1.2);
      expect(contrast(hover, card)).toBeGreaterThanOrEqual(1.3);
   });

   it("keeps the selected row the stronger cue: the dark selected border token (no longer drawn as a cell bar, #84696) contrasts 3:1 or more with the card", () => {
      expect(contrast(rgb(token("--inet-viz-selected-border-dark")), card)).toBeGreaterThanOrEqual(3);
      expect(contrast(selected, card)).toBeGreaterThan(1.2);
   });

   // #84680. Measured (WCAG 2.x relative luminance), dark card #252428:
   //   rest 1.00, hover #2E3A43 1.32, old selected #0E3B44 1.27 (darker than hover), new selected #135A66 1.97.
   //   selected+hover is the selected fill (hover is not drawn on a selected cell). New selected vs hover 1.49.
   //   labels on new selected: #E6E0E9 6.04, #CAC4D0 4.59; teal #A8EEF5 6.05; 2px bar #2DD4BF 4.21 (8.28 on card).
   // Light, white card: rest 1.00, hover #EEF4F6 1.11, selected #DDF1F5 1.17 (stronger than hover, 1.05 apart; unchanged).
   describe("selected row strength (#84680)", () => {
      it("declares the cell's own dark selected token and leaves the shared one as it was", () => {
         expect(token("--inet-viz-cell-selected-bg-dark")).toBe("#135A66");
         expect(token("--inet-viz-selected-bg-dark")).toBe("#0E3B44");
      });

      it("makes the dark selected fill clearly stronger than hover and the card by luminance", () => {
         expect(lum(selected)).toBeGreaterThan(lum(hover));
         expect(contrast(selected, card)).toBeGreaterThanOrEqual(1.9);
         expect(contrast(selected, card)).toBeGreaterThanOrEqual(contrast(hover, card) + 0.5);
         expect(contrast(selected, hover)).toBeGreaterThanOrEqual(1.4);
      });

      it("keeps label text 4.5:1 or more and the border token 3:1 or more on the dark selected fill", () => {
         textTiers.forEach(t => expect(contrast(t, selected)).toBeGreaterThanOrEqual(4.5));
         expect(contrast(rgb(token("--inet-viz-selected-text-dark")), selected)).toBeGreaterThanOrEqual(4.5);
         expect(contrast(rgb(token("--inet-viz-selected-border-dark")), selected)).toBeGreaterThanOrEqual(3);
         expect(contrast(rgb(token("--inet-viz-assembly-outline-dark")), selected)).toBeGreaterThanOrEqual(3);
      });

      it("keeps light selected stronger than light hover and the card, as it was", () => {
         const white = rgb("#FFFFFF");
         const lh = rgb(token("--inet-viz-hover-bg-modern"));
         const ls = rgb(token("--inet-viz-selected-bg-modern"));

         expect(contrast(ls, white)).toBeGreaterThan(contrast(lh, white));
         expect(contrast(rgb(token("--inet-viz-selected-text-modern")), ls)).toBeGreaterThanOrEqual(4.5);
      });
   });

   it("keeps text at least 4.5:1 on the hover and selected fills in dark", () => {
      textTiers.forEach(t => expect(contrast(t, hover)).toBeGreaterThanOrEqual(4.5));
      expect(contrast(rgb(token("--inet-viz-selected-text-dark")), selected)).toBeGreaterThanOrEqual(4.5);
      textTiers.forEach(t => expect(contrast(t, selected)).toBeGreaterThanOrEqual(4.5));
   });

   it("keeps a dimmed excluded label at least 4.5:1 on the card and the hover fill, in dark", () => {
      const a = parseFloat(token("--inet-viz-excluded-label-opacity-dark"));

      textTiers.forEach(t => {
         expect(contrast(over(t, card, a), card)).toBeGreaterThanOrEqual(4.5);
         expect(contrast(over(t, hover, a), hover)).toBeGreaterThanOrEqual(4.5);
      });
   });

   it("keeps a dimmed excluded label at least 4.5:1 on white and the hover fill, in the light modern look", () => {
      const a = parseFloat(token("--inet-viz-excluded-label-opacity-modern"));
      const white = rgb("#FFFFFF");
      const lightHover = rgb(token("--inet-viz-hover-bg-modern"));
      const lightSelected = rgb(token("--inet-viz-selected-bg-modern"));

      // black and the common dark grey a format can give the default label
      [rgb("#000000"), rgb("#2B2B2B")].forEach(t => {
         expect(contrast(over(t, white, a), white)).toBeGreaterThanOrEqual(4.5);
         expect(contrast(over(t, lightHover, a), lightHover)).toBeGreaterThanOrEqual(4.5);
         expect(contrast(over(t, lightSelected, a), lightSelected)).toBeGreaterThanOrEqual(4.5);
      });
   });

   it("dims, not hides: both opacities stay between 0.6 and 0.8", () => {
      ["--inet-viz-excluded-label-opacity-modern", "--inet-viz-excluded-label-opacity-dark"].forEach(n => {
         const v = parseFloat(token(n));

         expect(v).toBeGreaterThanOrEqual(0.6);
         expect(v).toBeLessThanOrEqual(0.8);
      });
   });

   it("declares the tokens on :root so a customer theme can override them", () => {
      const root = tokens.slice(tokens.indexOf(":root {"));

      ["--inet-viz-cell-hover-bg-dark", "--inet-viz-excluded-label-opacity-modern",
         "--inet-viz-excluded-label-opacity-dark"].forEach(n => expect(root).toContain(`${n}:`));
   });
});

// #84696: the enlarged list's Back to dashboard pill takes the enlarged chart's chip in dark.
describe("enlarged selection Back to dashboard pill in dark (#84696, #84716)", () => {
   const pill = read("app/vsobjects/objects/mini-toolbar/mini-toolbar.component.scss");
   const card = rgb(token("--inet-viz-surface-dark"));

   it("styles the pill from the dark viz tokens, transparent over the card", () => {
      const m = pill.match(/:host-context\(\.viz-dark\) \.mini-toolbar-chip\.mini-toolbar-exit \{([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}/);

      expect(m).not.toBeNull();
      expect(m[1]).toContain("background: transparent");
      expect(m[1]).toContain("color: var(--inet-viz-text-dark)");
      expect(m[1]).toContain("border-color: var(--inet-viz-text-subtle-dark)");
   });

   it("reads at 4.5:1 or more for the text and 3:1 or more for the outline on the dark card", () => {
      expect(contrast(rgb(token("--inet-viz-text-dark")), card)).toBeGreaterThanOrEqual(4.5);
      expect(contrast(rgb(token("--inet-viz-text-subtle-dark")), card)).toBeGreaterThanOrEqual(3);
   });
});
