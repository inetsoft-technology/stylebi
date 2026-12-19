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

// Selection list dropdown mode (#84633): the modern dropdown is a field plus a panel. Every rule
// hangs on a class the template sets only for the modern dropdown, so the classic one is untouched.
describe("selection list modern dropdown", () => {
   const scss = read("selection/vs-selection.component.scss");
   const html = read("selection/vs-selection.component.html");
   const modern = scss.slice(scss.indexOf("// Modern dropdown (#84633)"));

   it("sets the dropdown classes only from the modern gate", () => {
      expect(html).toContain('[class.dd-modern]="ddModern"');
      expect(html).toContain('[class.dd-field]="ddModern"');
      expect(html).toMatch(/@if \(ddModern\) \{\s*<div class="dd-trailing"/);
   });

   it("keeps the classic header buttons in the else branch", () => {
      expect(html).toMatch(/@else if \(model\.dropdown \|\| model\.containerType == 'VSSelectionContainer'\) \{\s*<div\s*\n\s*\[class\.force-toolbar\]/);
      expect(html).toContain("<mini-menu #menu");
   });

   it("draws the field with a 6px radius, a border and an always visible chevron", () => {
      expect(modern).toMatch(/\.selection-list-header\.dd-field\s*\{[^}]*border-radius:\s*var\(--inet-radius-xl\) !important/);
      expect(modern).toMatch(/border:\s*1px solid var\(--inet-input-border-color\) !important/);
      expect(modern).toMatch(/\.dd-chevron\s*\{[^}]*font-size:\s*16px/);
      expect(modern).toMatch(/&:hover \{\s*background-color:\s*var\(--inet-viz-hover-bg\)/);
   });

   it("draws the panel with a hairline, 6px radius and the overlay shadow", () => {
      expect(modern).toMatch(/\.dd-panel-surface\s*\{[^}]*border-radius:\s*var\(--inet-radius-xl\)/);
      expect(modern).toMatch(/box-shadow:\s*var\(--inet-shadow-overlay\)/);
      expect(modern).toMatch(/\.dd-panel-head\s*\{[^}]*margin-top:\s*4px/);
   });

   it("has dark values for the field, the panel and the actions", () => {
      const dark = modern.slice(modern.indexOf(":host-context(.viz-dark)"));
      expect(dark).toMatch(/--inet-viz-surface-dark/);
      expect(dark).toMatch(/--inet-viz-hairline-dark/);
      expect(dark).toMatch(/--inet-viz-hover-bg-dark/);
      expect(dark).toMatch(/--inet-viz-text-emphasis-dark/);
   });

   it("exposes the combobox and listbox roles", () => {
      expect(html).toContain("[attr.role]=\"ddModern ? 'combobox' : null\"");
      expect(html).toContain("[attr.aria-haspopup]=\"ddModern ? 'listbox' : null\"");
      expect(html).toContain("[attr.aria-expanded]=\"ddModern ? ddOpen : null\"");
      expect(html).toContain("[attr.role]=\"ddModern ? 'listbox' : kbBodyRole\"");
      expect(html).toContain("[attr.role]=\"ddModern ? 'option' : null\"");
   });

   it("moves search, All, Clear, sort and Apply into the panel", () => {
      const panel = html.slice(html.indexOf('<div class="dd-panel-head"'), html.indexOf("@if (!isHidden)"));
      expect(panel).toContain("_#(Search)");
      expect(panel).toContain("onSelectAll()");
      expect(panel).toContain("onUnselect()");
      expect(panel).toContain("onSort()");
      expect(panel).toContain("ddApply()");
      expect(panel).toContain("_#(All)");
      expect(panel).toContain("_#(Clear)");
   });
});
