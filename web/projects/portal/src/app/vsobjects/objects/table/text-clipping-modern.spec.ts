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
 * #84545: a text cell of a modern-marked table, crosstab or freehand table (header, row header,
 * data, total) that does not fit on one line ends in an ellipsis. Wrapped, HTML, presenter and
 * hyperlinked cells keep their rendering; the Show Details dialog's header does the same under the
 * modern shell. The classic look gets no new rule.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (path: string): string =>
   readFileSync(join(__dirname, path), "utf-8").replace(/\r\n/g, "\n");

describe("table text clipping (#84545)", () => {
   const themeable = read("../../../../scss/_themeable.scss");

   it("ends a plain modern cell text in an ellipsis", () => {
      const selector = ".viz-modern td.table-cell .table-cell-content > .w-100 > div" +
         ":not(.wrap-text):not(.default-p):not(.html-presenter):not(.linked-cell)";
      const start = themeable.indexOf(selector + " {");
      expect(start).toBeGreaterThanOrEqual(0);
      const rule = themeable.substring(start, themeable.indexOf("}", start));
      expect(rule).toContain("overflow: hidden");
      expect(rule).toContain("text-overflow: ellipsis");
   });

   it("adds no unscoped rule to the cell component, so classic and unmarked tables are unchanged", () => {
      const cell = read("vs-table-cell.component.scss");
      // the only ellipsis rules of the cell are the pre-existing sort-space ones
      expect(cell.match(/text-overflow/g)?.length).toBe(1);
   });

   it("gives the Show Details header an ellipsis and hover room under the modern shell only", () => {
      const scss = read("vs-preview-table.component.scss");
      const shell = scss.substring(scss.indexOf(".viz-shell .preview-table-dialog {"));
      expect(shell).toContain(".vs-preview-table-body .preview-table th > div {\n    overflow: hidden;\n" +
                              "    text-overflow: ellipsis;");
      expect(shell).toContain(".preview-table th:hover > div {\n    padding-right: 50px;");
      expect(scss.substring(0, scss.indexOf(".viz-shell .preview-table-dialog {")))
         .not.toContain("th > div");
   });
});
