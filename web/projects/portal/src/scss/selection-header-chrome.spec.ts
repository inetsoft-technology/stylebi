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
const objects = join(__dirname, "..", "app", "vsobjects", "objects");
const read = (path: string) => readFileSync(join(objects, path), "utf-8").replace(/\r\n/g, "\n");

// Selection list header chrome (#84632): the list-mode kebab and search bar take the modern look
// only under .viz-modern; the classic look keeps its rules.
describe("selection list header chrome", () => {
   const scss = read("selection/vs-selection.component.scss");
   const html = read("selection/vs-selection.component.html");
   const toolbar = read("mini-toolbar/mini-toolbar.component.scss");

   // the part of the stylesheet before the first modern rule is what classic draws
   const classicPart = scss.slice(0, scss.indexOf(":host-context(.viz-modern) .selection-list-search-container"));

   it("keeps the classic search bar rules and hides the magnifier there", () => {
      expect(classicPart).toMatch(/\.selection-list-search-container\s*\{[^}]*rgb\(80, 80, 80\)/);
      expect(classicPart).toMatch(/\.selection-list-search-icon\s*\{\s*display:\s*none;/);
   });

   it("draws the field, magnifier and focus border only under viz-modern", () => {
      const modern = scss.slice(classicPart.length);
      expect(modern).toMatch(/padding:\s*3px 8px/);
      expect(modern).toMatch(/border-radius:\s*var\(--inet-radius-lg\)/);
      expect(modern).toMatch(/&:focus-visible\s*\{[^}]*border-color:\s*var\(--inet-primary-color\)/);
      expect(modern).toMatch(/\.selection-list-search-icon\s*\{\s*display:\s*block/);
   });

   it("shows the clear X only when the field has text", () => {
      expect(scss).toMatch(
         /&:placeholder-shown ~ \.selection-list-search-close\s*\{\s*display:\s*none/);
   });

   it("has a dark rule for the field, placeholder and icons", () => {
      expect(scss).toMatch(/:host-context\(\.viz-dark\) \.selection-list-search-container/);
      expect(scss).toMatch(/--inet-viz-text-subtle-dark/);
   });

   it("keeps the inset inside the titleFormat.height row", () => {
      expect(html).toMatch(/selection-list-search-container"\s*\n\s*\[style\.height\.px\]="model\.titleFormat\.height"/);
      expect(scss).toMatch(/box-sizing:\s*border-box;\s*\n\s*padding:\s*3px 8px/);
   });

   it("renders a magnifier icon element and wires Escape", () => {
      expect(html).toMatch(/<i class="selection-list-search-icon search-icon" aria-hidden="true">/);
      expect(html).toContain('(keydown.escape)="onSearchEscape($event)"');
   });

   it("resizes the resident kebab only under modern, a fine pointer, and not for the corner kebab", () => {
      const block = toolbar.slice(toolbar.indexOf("@media (pointer: fine) {\n  :host-context(.viz-modern) .mini-toolbar--anchored:not(.mini-toolbar--corner)"));
      expect(block).toMatch(/width:\s*22px/);
      expect(block).toMatch(/font-size:\s*15px !important/);
      expect(block).toMatch(/var\(--inet-viz-hover-bg\)/);
      expect(block).toMatch(/:host\(\.viz-dark:not\(\[data-tone\]\)\)/);
   });
});
