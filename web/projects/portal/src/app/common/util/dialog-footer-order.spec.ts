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

// Footers swept for the modern button order (Redmine #84568). In the modern look (vizShell) the order is
// Apply, Cancel, primary, or Cancel, primary when the dialog has no Apply; the primary is always
// rightmost. A footer either has no fork (the main look already has that order, so both looks share
// it) or forks with the modern order in the first branch and the main look kept verbatim in the
// @else. The order is markup order, not CSS, so the keyboard Tab order follows the screen.
const FOOTERS: string[] = [
   "binding/editor/chart/color-mapping-dialog.component.html",
   "binding/editor/chart/field/calculate-pane-dialog.component.html",
   "binding/editor/chart/field/geo-mapping-dialog.component.html",
   "binding/editor/chart/palette-dialog.component.html",
   "binding/editor/manual-ordering-dialog.component.html",
   "binding/editor/name-input-dialog.component.html",
   "binding/editor/named-group-view-dialog.component.html",
   "binding/editor/table/expert-named-group-dialog.component.html",
   "binding/editor/table/field-option-dialog.component.html",
   "binding/editor/table/insert-row-col-dialog.component.html",
   "binding/widget/binding-tree/edit-geographic-dialog.component.html",
   "binding/widget/calculate-dialog/create-calc-dialog.component.html",
   "binding/widget/calculate-dialog/create-measure-dialog.component.html",
   "composer/dialog/script/save-script-dialog.component.html",
   "composer/dialog/script/script-property-dialog.component.html",
   "composer/dialog/vs/calendar-property-dialog.component.html",
   "composer/dialog/vs/checkbox-property-dialog.component.html",
   "composer/dialog/vs/combobox-property-dialog.component.html",
   "composer/dialog/vs/delete-cell-dialog.component.html",
   "composer/dialog/vs/gauge-property-dialog.component.html",
   "composer/dialog/vs/group-container-property-dialog.component.html",
   "composer/dialog/vs/image-property-dialog.component.html",
   "composer/dialog/vs/insert-cell-dialog.component.html",
   "composer/dialog/vs/layout-option-dialog.component.html",
   "composer/dialog/vs/line-property-dialog.component.html",
   "composer/dialog/vs/modernize-dialog.component.html",
   "composer/dialog/vs/oval-property-dialog.component.html",
   "composer/dialog/vs/radiobutton-property-dialog.component.html",
   "composer/dialog/vs/rectangle-property-dialog.component.html",
   "composer/dialog/vs/save-viewsheet-dialog.component.html",
   "composer/dialog/vs/screen-size-dialog.component.html",
   "composer/dialog/vs/selection-container-property-dialog.component.html",
   "composer/dialog/vs/selection-list-property-dialog.component.html",
   "composer/dialog/vs/selection-tree-property-dialog.component.html",
   "composer/dialog/vs/slider-property-dialog.component.html",
   "composer/dialog/vs/spinner-property-dialog.component.html",
   "composer/dialog/vs/submit-property-dialog.component.html",
   "composer/dialog/vs/tab-property-dialog.component.html",
   "composer/dialog/vs/table-layout-property-dialog.component.html",
   "composer/dialog/vs/text-property-dialog.component.html",
   "composer/dialog/vs/textinput-property-dialog.component.html",
   "composer/dialog/vs/viewsheet-device-layout-dialog.component.html",
   "composer/dialog/vs/viewsheet-object-property-dialog.component.html",
   "composer/dialog/vs/viewsheet-parameters-dialog.component.html",
   "composer/dialog/vs/vs-sorting-dialog.component.html",
   "composer/dialog/ws/aggregate-dialog.component.html",
   "composer/dialog/ws/assembly-condition-dialog.component.html",
   "composer/dialog/ws/column-description-dialog.component.html",
   "composer/dialog/ws/column-type-dialog.component.html",
   "composer/dialog/ws/concatenate-tables-dialog.component.html",
   "composer/dialog/ws/concatenation-type-dialog.component.html",
   "composer/dialog/ws/date-range-option-dialog.component.html",
   "composer/dialog/ws/embedded-table-dialog.component.html",
   "composer/dialog/ws/grouping-condition-dialog.component.html",
   "composer/dialog/ws/grouping-dialog.component.html",
   "composer/dialog/ws/import-csv-dialog.component.html",
   "composer/dialog/ws/new-worksheet-dialog.component.html",
   "composer/dialog/ws/numeric-range-option-dialog.component.html",
   "composer/dialog/ws/reorder-columns-dialog.component.html",
   "composer/dialog/ws/reorder-subtables-dialog.component.html",
   "composer/dialog/ws/save-worksheet-dialog.component.html",
   "composer/dialog/ws/show-hide-columns-dialog.component.html",
   "composer/dialog/ws/sort-column-dialog.component.html",
   "composer/dialog/ws/table-property-dialog.component.html",
   "composer/dialog/ws/table-unpivot-dialog.component.html",
   "composer/dialog/ws/tabular-query-dialog.component.html",
   "composer/dialog/ws/variable-assembly-dialog.component.html",
   "composer/dialog/ws/variable-table-list-dialog.component.html",
   "composer/dialog/ws/vpm-principal-dialog.component.html",
   "composer/dialog/ws/worksheet-property-dialog.component.html",
   "composer/gui/tablestyle/editor/edit-custom-patterns-dialog.component.html",
   "composer/gui/tablestyle/editor/save-table-style-dialog.component.html",
   "graph/dialog/axis-property-dialog.component.html",
   "graph/dialog/legend-format-dialog.component.html",
   "graph/dialog/title-format-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/additional-datasource-dialog.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/chose-additional-connection-dialog/chose-additional-connection-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/chose-physical-view-dialog/chose-physical-view-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/attribute-dialog/logical-model-attribute-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/attribute-editor/auto-drill-dialog/data-auto-drill-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/attribute-editor/auto-drill-dialog/parameter-dialog/parameter-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/attribute-editor/auto-drill-dialog/select-worksheet-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/logical-model/expression-dialog/logical-model-expression-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/physical-model-edit-table/physical-table-joins/add-join-dialog/add-join-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-physical-model/physical-model-edit-table/physical-table-joins/edit-join-dialog/edit-join-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-query/query-main/query-field-pane/edit-data-type-dialog/edit-data-type-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-query/query-main/query-field-pane/edit-field-dialog/edit-field-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/database-query/query-main/query-link-pane/query-table-properties-dialog/query-table-properties-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-database/driver-wizard/driver-wizard.component.html",
   "portal/data/data-datasource-browser/datasources-database/edit-property-dialog.component.html",
   "portal/data/data-datasource-browser/datasources-datasource/datasources-datasource-dialog/datasources-datasource-dialog.component.html",
   "portal/data/input-name-desc-dialog/input-name-desc-dialog.component.html",
   "portal/data/move-asset-dialog/move-asset-dialog.component.html",
   "portal/data/move-data-model-dialog/move-data-model-dialog.component.html",
   "portal/data/move-datasource-dialog/move-datasource-dialog.component.html",
   "portal/dialog/auto-join-tables-dialog/auto-join-tables-dialog.component.html",
   "portal/dialog/choose-table-dialog/choose-table-dialog.component.html",
   "portal/dialog/inline-view-dialog/inline-view-dialog.component.html",
   "portal/dialog/physical-table-aliases-dialog/physical-table-aliases-dialog.component.html",
   "portal/dialog/vpm-condition-dialog/vpm-condition-dialog.component.html",
   "portal/schedule/schedule-task-editor/add-parameter-dialog/add-parameter-dialog.component.html",
   "portal/schedule/schedule-task-editor/execute-as-dialog/execute-as-dialog.component.html",
   "portal/schedule/schedule-task-editor/select-dashboard-dialog/select-dashboard-dialog.component.html",
   "portal/schedule/schedule-task-list/create-task-folder-dialog.component.html",
   "portal/schedule/schedule-task-list/edit-task-folder-dialog/edit-task-folder-dialog.component.html",
   "portal/schedule/schedule-task-list/move-task-dialog/move-task-dialog.component.html",
   "vsobjects/dialog/add-filter-dialog.component.html",
   "vsobjects/dialog/annotation/annotation-format-dialog.component.html",
   "vsobjects/dialog/calc-table-property-dialog.component.html",
   "vsobjects/dialog/column-option-dialog.component.html",
   "vsobjects/dialog/crosstab-property-dialog.component.html",
   "vsobjects/dialog/date-comparison-dialog/date-comparison-dialog.component.html",
   "vsobjects/dialog/graph/chart-property-dialog.component.html",
   "vsobjects/dialog/graph/hyperlink-dialog.component.html",
   "vsobjects/dialog/hide-columns-dialog.component.html",
   "vsobjects/dialog/highlight-dialog.component.html",
   "vsobjects/dialog/input-parameter-dialog.component.html",
   "vsobjects/dialog/range-slider-edit-dialog.component.html",
   "vsobjects/dialog/range-slider-property-dialog.component.html",
   "vsobjects/dialog/rich-text-dialog/rich-text-dialog.component.html",
   "vsobjects/dialog/rich-title/rich-title-dialog.component.html",
   "vsobjects/dialog/selection-list-dialog.component.html",
   "vsobjects/dialog/table-style-dialog.component.html",
   "vsobjects/dialog/table-view-property-dialog.component.html",
   "vsobjects/dialog/vs-condition-dialog.component.html",
   "vsobjects/objects/table/table-cell-resize-dialog/table-cell-resize-dialog.component.html",
   "widget/color-picker/color-editor-dialog.component.html",
   "widget/condition/condition-dialog.component.html",
   "widget/condition/subquery-dialog.component.html",
   "widget/dialog/auto-drill-dialog/auto-drill-dialog.component.html",
   "widget/dialog/computation-combo-box/computation-dialog.component.html",
   "widget/dialog/input-name-dialog/input-name-dialog.component.html",
   "widget/dialog/new-aggr-dialog/new-aggr-dialog.component.html",
   "widget/dialog/sql-query-dialog/sql-query-dialog.component.html",
   "widget/dialog/sql-query-dialog/sql-query-join-dialog.component.html",
   "widget/dialog/tip-customize-dialog/tip-customize-dialog.component.html",
   "widget/dialog/variable-input-dialog/variable-input-dialog.component.html",
   "widget/dialog/variable-list-dialog/variable-list-dialog.component.html",
   "widget/formula-editor/formula-editor-dialog.component.html",
   "widget/highlight/add-highlight-dialog.component.html",
   "widget/parameter/date-time-value-dialog.component.html",
   "widget/presenter/edit-image-dialog.component.html",
   "widget/presenter/presenter-property-dialog.component.html",
   "widget/schedule/simple-schedule-dialog.component.html",
   "widget/share/share-email-dialog.component.html",
   "widget/share/share-google-chat-dialog.component.html",
   "widget/share/share-slack-dialog.component.html",
   "widget/tabular/tabular-file-browser.component.html",
   "widget/target/chart-target-dialog.component.html",
   "widget/target/graph-palette-dialog.component.html",
];

type Kind = "ok" | "cancel" | "apply";

// the text from `from` through the brace that closes the first "{" after it
function braceBlock(text: string, from: number): string {
   let depth = 0;

   for(const m of text.substring(from).matchAll(/[{}]/g)) {
      depth += m[0] === "{" ? 1 : -1;

      if(depth === 0) {
         return text.substring(from, from + m.index + 1);
      }
   }

   return text.substring(from);
}

// The text of the footer div, and of its modern branch when it forks on vizShell. A vizShell block
// with no Apply, Cancel or primary in either branch only forks something else in the footer, so the
// whole footer is checked then.
function footerParts(html: string): { whole: string, modern: string | null, usesVizShell: boolean } {
   const footer = html.indexOf("modal-footer");
   expect(footer).toBeGreaterThan(-1);
   let depth = 1;
   let end = html.length;

   for(const m of html.substring(html.indexOf(">", footer) + 1).matchAll(/<(\/?)div\b/g)) {
      depth += m[1] ? -1 : 1;

      if(depth === 0) {
         end = html.indexOf(">", footer) + 1 + m.index;
         break;
      }
   }

   const whole = html.substring(footer, end);
   const start = whole.indexOf("@if (vizShell) {");

   if(start < 0) {
      return { whole, modern: null, usesVizShell: false };
   }

   const modern = braceBlock(whole, start);
   const after = start + modern.length;
   const main_ = /^\s*@else\b/.test(whole.substring(after)) ? braceBlock(whole, after) : "";
   const forksButtons = order(modern + main_).length > 0;
   return { whole, modern: forksButtons ? modern : null, usesVizShell: true };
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
   add(/_#\(((js:)?(OK|Finish|Save)|composer\.vs\.modernize\.action)\)/g, "ok");
   return found.sort((a, b) => a.at - b.at).map(f => f.kind);
}

describe("dialog footer button order", () => {
   FOOTERS.forEach(file => {
      describe(file, () => {
         const html = readFileSync(join(appRoot, file), "utf-8");
         const { whole, modern, usesVizShell } = footerParts(html);
         const branch = modern ?? whole;
         const hasApply = order(branch).includes("apply");

         it("modern look: Apply, Cancel, then the primary rightmost", () => {
            expect(order(branch)).toEqual(hasApply ? ["apply", "cancel", "ok"] : ["cancel", "ok"]);
         });

         it("a forked footer keeps the main look branch in the @else", () => {
            if(modern != null) {
               const main_ = order(whole.substring(whole.indexOf("} @else {")));
               expect([...main_].sort()).toEqual([...order(modern)].sort());
            }
         });

         it("a footer that uses vizShell has it on the component", () => {
            if(usesVizShell) {
               const ts = readFileSync(join(appRoot, file.replace(/\.html$/, ".ts")), "utf-8");
               expect(ts).toContain("get vizShell()");
            }
         });
      });
   });
});
