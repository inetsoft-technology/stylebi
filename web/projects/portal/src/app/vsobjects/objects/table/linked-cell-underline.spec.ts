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
 * #84549: a table, crosstab or freehand table cell with a hyperlink. The classic and unmarked looks
 * keep the permanent underline; a modern-marked assembly shows it on hover and focus only, and only
 * where the pointer can hover (a touch screen keeps the underline at rest).
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (name: string): string =>
   readFileSync(join(__dirname, name), "utf-8").replace(/\r\n/g, "\n");
const scss = read("vs-table-cell.component.scss");
const baseScss = read("base-table.scss");

const block = (css: string, selector: string): string => {
   const start = css.indexOf(selector);
   expect(start, selector).toBeGreaterThanOrEqual(0);
   return css.substring(start, css.indexOf("}", start));
};

describe("linked table cell underline (#84549)", () => {
   it("keeps the permanent underline for classic and unmarked tables", () => {
      expect(block(scss, "\n.linked-cell {")).toContain("text-decoration: underline");
   });

   it("dims the underline to dotted at rest only under the modern mark, only on a hover-capable pointer", () => {
      const media = scss.indexOf("@media (hover: hover) and (pointer: fine) {");
      expect(media).toBeGreaterThan(scss.indexOf("\n.linked-cell {"));
      const rest = block(scss.substring(media), ":host-context(.viz-modern) .linked-cell {");
      expect(rest).toContain("text-decoration: underline dotted");
      expect(rest).toContain("color-mix(in srgb, currentColor 70%, transparent)");
   });

   it("shows the full solid underline on hover and focus, in the text colour", () => {
      const rule = block(scss, ".table-cell-relative-container:hover .linked-cell");
      expect(rule).toContain(".table-cell-relative-container:focus-within .linked-cell");
      expect(rule).toContain("text-decoration: underline;");
      expect(rule).toContain("text-decoration-color: currentColor");
      expect(rule).not.toMatch(/rgba?\(|#[0-9a-f]{3,6}/i);
   });

   it("quiets the cell's own td.hyperlink the same way, shared by table, crosstab and freehand table", () => {
      const media = baseScss.indexOf("@media (hover: hover) and (pointer: fine) {");
      expect(media).toBeGreaterThanOrEqual(0);
      const rest = block(baseScss.substring(media), ":host-context(.viz-modern) .table-cell.hyperlink {");
      expect(rest).toContain("text-decoration: underline dotted");
      const cue = block(baseScss.substring(media), ":host-context(.viz-modern) .table-cell.hyperlink:hover");
      expect(cue).toContain(".table-cell.hyperlink:focus-within");
      expect(cue).toContain("text-decoration: underline;");
      expect(cue).toContain("text-decoration-color: currentColor");

      for(const file of ["vs-table.component.ts", "vs-crosstab.component.ts",
         "vs-calctable.component.ts"])
      {
         expect(read(file), file).toContain("\"base-table.scss\"");
      }
   });
});
