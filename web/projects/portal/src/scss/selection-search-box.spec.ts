/*!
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
const dir = join(__dirname, "..", "app", "vsobjects", "objects", "selection");
const read = (path: string) => readFileSync(join(dir, path), "utf-8").replace(/\r\n/g, "\n");

// Modern selection search box (#84697): the keyboard-cell marker (.bd-selected-cell, a dashed
// 2px outline-coloured border) read as a selection marquee around the field when the search bar
// first opened. Modern now draws a solid accent border there, and the field takes its height
// from the density control token.
describe("selection search box (modern)", () => {
   const scss = read("vs-selection.component.scss");
   const html = read("vs-selection.component.html");
   const themeable = readFileSync(join(__dirname, "_themeable.scss"), "utf-8");
   const modern = scss.slice(scss.indexOf(":host-context(.viz-modern) .selection-list-search-container"),
                             scss.indexOf(":host-context(.viz-dark) .selection-list-search-container"));

   it("is the global keyboard-cell marker that draws the dashed border", () => {
      expect(themeable).toMatch(
         /\.viz-modern \.bd-selected-cell,\s*\n\.viz-dark \.bd-selected-cell\s*\{\s*border-style:\s*dashed !important/);
   });

   it("does not put the dashed marker on the modern search field", () => {
      expect(html).toContain(
         '[class.bd-selected-cell]="!model.vizModern && lastCellSelectedIndex == FocusRegions.SEARCH_BAR"');
   });

   it("keeps the marker for Classic", () => {
      expect(html).not.toMatch(/\[class\.bd-selected-cell\]="false/);
   });

   it("draws keyboard focus as a solid accent border without outline or dashes", () => {
      const focus = modern.match(/&:focus,\s*&:focus-visible\s*\{([^}]*)\}/)[1];
      expect(focus).toMatch(/border-color:\s*var\(--inet-primary-color\)/);
      expect(focus).toMatch(/box-shadow:\s*inset 0 0 0 1px var\(--inet-primary-color\)/);
      expect(focus).toMatch(/outline:\s*none/);
      expect(modern).not.toContain("dashed");
   });

   it("takes the field height from the density control token, capped by the lane", () => {
      expect(modern).toMatch(
         /height:\s*min\(var\(--inet-viz-control-height, 24px\), calc\(100% - 2px\)\)/);
   });

   it("centres the field in the lane and leaves the lane height to titleFormat.height", () => {
      expect(modern).toMatch(/display:\s*flex;\s*\n\s*align-items:\s*center;\s*\n\s*padding:\s*0 8px/);
      expect(html).toMatch(/selection-list-search-container"\s*\n\s*\[style\.height\.px\]="model\.titleFormat\.height"/);
   });

   it("keeps the dark focus border solid too", () => {
      const dark = scss.slice(scss.indexOf(":host-context(.viz-dark) .selection-list-search-container"),
                              scss.indexOf(".selection-list-body"));
      expect(dark).toMatch(/box-shadow:\s*inset 0 0 0 1px var\(--inet-viz-active-border-dark\)/);
      expect(dark).not.toContain("dashed");
   });

   it("leaves the dropdown search field on a solid focus border", () => {
      const dd = scss.slice(scss.indexOf(".dd-search-input {"));
      expect(dd).not.toContain("dashed");
      expect(html).toMatch(/class="dd-search-input"/);
      expect(html.slice(html.indexOf('class="dd-search-input"'), html.indexOf('class="dd-search-input"') + 400))
         .not.toContain("bd-selected-cell");
   });
});
