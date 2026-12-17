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

const __dirname = dirname(fileURLToPath(import.meta.url));
const appRoot = join(__dirname, "..", "..");

// Footers whose button order differs between the main look and the modern look. In the modern look
// (vizShell) the order is primary, Cancel, Apply; the main look keeps its markup order. The order
// is markup order, not CSS, so the keyboard Tab order follows the screen.
const FOOTERS: string[] = [
   "binding/editor/table/insert-row-col-dialog.component.html",
   "composer/dialog/vs/calendar-property-dialog.component.html",
   "composer/dialog/vs/checkbox-property-dialog.component.html",
   "composer/dialog/vs/combobox-property-dialog.component.html",
   "composer/dialog/vs/gauge-property-dialog.component.html",
   "composer/dialog/vs/group-container-property-dialog.component.html",
   "composer/dialog/vs/image-property-dialog.component.html",
   "composer/dialog/vs/line-property-dialog.component.html",
   "composer/dialog/vs/oval-property-dialog.component.html",
   "composer/dialog/vs/radiobutton-property-dialog.component.html",
   "composer/dialog/vs/rectangle-property-dialog.component.html",
   "composer/dialog/vs/selection-container-property-dialog.component.html",
   "composer/dialog/vs/selection-list-property-dialog.component.html",
   "composer/dialog/vs/selection-tree-property-dialog.component.html",
   "composer/dialog/vs/slider-property-dialog.component.html",
   "composer/dialog/vs/spinner-property-dialog.component.html",
   "composer/dialog/vs/submit-property-dialog.component.html",
   "composer/dialog/vs/tab-property-dialog.component.html",
   "composer/dialog/vs/text-property-dialog.component.html",
   "composer/dialog/vs/textinput-property-dialog.component.html",
   "composer/dialog/vs/viewsheet-object-property-dialog.component.html",
   "composer/dialog/ws/tabular-query-dialog.component.html",
   "graph/dialog/axis-property-dialog.component.html",
   "graph/dialog/legend-format-dialog.component.html",
   "graph/dialog/title-format-dialog.component.html",
   "vsobjects/dialog/add-filter-dialog.component.html",
   "vsobjects/dialog/calc-table-property-dialog.component.html",
   "vsobjects/dialog/column-option-dialog.component.html",
   "vsobjects/dialog/crosstab-property-dialog.component.html",
   "vsobjects/dialog/date-comparison-dialog/date-comparison-dialog.component.html",
   "vsobjects/dialog/graph/chart-property-dialog.component.html",
   "vsobjects/dialog/graph/hyperlink-dialog.component.html",
   "vsobjects/dialog/hide-columns-dialog.component.html",
   "vsobjects/dialog/highlight-dialog.component.html",
   "vsobjects/dialog/range-slider-property-dialog.component.html",
   "vsobjects/dialog/rich-title/rich-title-dialog.component.html",
   "vsobjects/dialog/table-view-property-dialog.component.html",
   "vsobjects/dialog/vs-condition-dialog.component.html",
   "widget/dialog/sql-query-dialog/sql-query-dialog.component.html",
];

type Kind = "ok" | "cancel" | "apply";

// the footer's `@if (vizShell) { A } @else { B }` fork, as the text of both branches
function fork(html: string): { modern: string, main: string } {
   const footer = html.indexOf("modal-footer");
   const start = html.indexOf("@if (vizShell) {", footer);
   const els = html.indexOf("} @else {", start);
   let depth = 0;
   let end = -1;

   for(let i = els + "} @else ".length; i < html.length; i++) {
      if(html[i] === "{") {
         depth++;
      }
      else if(html[i] === "}" && --depth === 0) {
         end = i;
         break;
      }
   }

   expect(footer).toBeGreaterThan(-1);
   expect(start).toBeGreaterThan(footer);
   return { modern: html.substring(start, els), main: html.substring(els, end) };
}

function order(branch: string): Kind[] {
   const found: { at: number, kind: Kind }[] = [];
   const add = (re: RegExp, kind: Kind) => {
      for(const m of branch.matchAll(re)) {
         found.push({ at: m.index, kind });
      }
   };

   add(/<apply-button\b/g, "apply");
   add(/_#\((js:)?Cancel\)/g, "cancel");
   add(/_#\((js:)?OK\)/g, "ok");
   return found.sort((a, b) => a.at - b.at).map(f => f.kind);
}

describe("dialog footer button order", () => {
   FOOTERS.forEach(file => {
      describe(file, () => {
         const html = readFileSync(join(appRoot, file), "utf-8");
         const { modern, main } = fork(html);
         const hasApply = order(main).includes("apply");

         it("modern look: primary, then Cancel, then Apply", () => {
            expect(order(modern)).toEqual(hasApply ? ["ok", "cancel", "apply"] : ["ok", "cancel"]);
         });

         it("main look keeps the markup order, which puts Cancel or Apply before the primary", () => {
            const main_ = order(main);
            expect(main_.indexOf("ok")).toBeGreaterThan(0);
            expect([...main_].sort()).toEqual([...order(modern)].sort());
         });

         it("the component provides vizShell for the fork", () => {
            const ts = readFileSync(join(appRoot, file.replace(/\.html$/, ".ts")), "utf-8");
            expect(ts).toContain("get vizShell()");
         });
      });
   });
});
