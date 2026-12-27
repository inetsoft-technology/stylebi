/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

const __dirname = dirname(fileURLToPath(import.meta.url));

// Source-text checks for the table / crosstab sort button and drill chip pill look. They do not
// render anything (jsdom has no :has() or color-mix()); the look itself is checked in a browser.
describe("table and crosstab sort button / drill chip pill look", () => {
   const themeable = readFileSync(join(__dirname, "_themeable.scss"), "utf-8");
   const start = themeable.indexOf(".viz-modern td.table-cell i.sort-button.vs-header-cell-button-sort {");
   const block = themeable.slice(start, themeable.indexOf(".cancelled-sheet-overlay {"));

   it("comes after the existing sort-button rules", () => {
      const existing = themeable.indexOf(".viz-modern .vs-header-cell-button-sort.sort-ascending-icon");
      expect(existing).toBeGreaterThan(-1);
      expect(start).toBeGreaterThan(existing);
   });

   it("has no bare dark-scope sort-button rule (header-sort-mask.spec.ts forbids it)", () => {
      expect(block).not.toMatch(/\.viz-dark \.vs-header-cell-button-sort\s*\{/);
   });

   it("scopes every selector to the modern content mark", () => {
      // strip comments and at-rule wrappers, then check each selector list
      const css = block.replace(/\/\*[\s\S]*?\*\//g, "").replace(/\/\/.*$/gm, "");
      const selectors = css.match(/[^{}]+(?=\{)/g)!
         .map(s => s.trim())
         .filter(s => s && !s.startsWith("@"));
      expect(selectors.length).toBeGreaterThan(10);

      for(const list of selectors) {
         for(const sel of list.split(",").map(s => s.trim()).filter(s => !!s)) {
            expect(sel).toMatch(/^\.viz-modern/);
         }
      }
   });

   it("keeps the drawn +/- under the hover fill of the drill chip", () => {
      const hovers = [...block.matchAll(/([^{}]*\.table-cell__drill-icon:hover[^{}]*)\{([^}]*)\}/g)];
      expect(hovers.length).toBeGreaterThan(1);

      for(const [, , body] of hovers) {
         // the shorthand resets background-image, which is what draws the glyph
         expect(body).not.toMatch(/(^|;)\s*background\s*:/);
      }
   });

   it("fills a dark button on hover only where a pointer can hover, as a tap leaves it on", () => {
      const css = block.replace(/\/\*[\s\S]*?\*\//g, "");
      const ungated = css.replace(/@media \(hover: hover\) \{(?:[^{}]*\{[^{}]*\})*[^{}]*\}/g, "");

      expect(css).toMatch(/\.viz-dark[^{},]*drill-icon:hover/);
      expect(ungated).not.toMatch(/\.viz-dark[^{},]*(drill-icon|sort-button)[^{},]*:hover\s*[,{]/);
   });

   it("guards the multi-sort capsule with @supports :has()", () => {
      expect(block).toContain("@supports selector(:has(*))");
      expect(block).toContain("@media (forced-colors: active)");
   });

   it("styles the crosstab icon capsule only for the crosstab, hidden when the cell has no icon", () => {
      const capsule = block.split(/\r?\n/).filter(l => l.includes(".table-cell__icons"));
      expect(capsule.length).toBeGreaterThan(5);

      for(const line of capsule) {
         expect(line).toMatch(/\.viz-modern(\.viz-dark)? vs-crosstab td\.table-cell/);
      }

      expect(block).toContain(".table-cell__icons { display: none; }");
      expect(block).toMatch(/\.table-cell__icons:has\(> \*\)\s*\{[^}]*top: 50%;[^}]*translateY\(-50%\)/);
   });

   it("draws the narrow-column multi-sort badge as the same capsule, only narrower", () => {
      // no radial-gradient circle special case is left for .sort-narrow (the old 20px circle)
      expect(block).not.toMatch(/\.sort-narrow\s*\{[^}]*radial-gradient/);
      expect(block).toMatch(/\.sort-narrow\s*\{\s*width: 30px;/);
   });
});
