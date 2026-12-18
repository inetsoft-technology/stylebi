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
 * #84551 (Stage 1): keyboard and screen-reader access to the sort capsule, the drill chip and a
 * hyperlinked cell of a table, crosstab and freehand table. Modern look only: the templates bind
 * every role, tabindex and name behind the owning table's vizModern flag, and the styles are
 * scoped to .viz-modern, so Classic, Modern visualization off and unmarked dashboards keep today's
 * markup and look.
 */
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { Tool } from "../../../../../../shared/util/tool";
import { XConstants } from "../../../common/util/xconstants";
import { BaseTable } from "./base-table";
import { VSCrosstab } from "./vs-crosstab.component";
import { VSTable } from "./vs-table.component";

const __dirname = dirname(fileURLToPath(import.meta.url));
const read = (rel: string): string =>
   readFileSync(join(__dirname, rel), "utf-8").replace(/\r\n/g, "\n");

// the server resolves _#(js:...) tokens and turns {0} into %s$0; the test does both by hand
beforeEach(() => {
   vi.spyOn(Tool, "formatCatalogString").mockImplementation(
      (format: string, args: any[]) => format.replace(/^_#\(js:(.*)\)$/, "$1")
         .replace(/\{(\d)\}/g, (_m, i) => String(args[Number(i)])));
});

afterEach(() => vi.restoreAllMocks());

const call = (fn: Function, self: any, ...args: any[]) => fn.apply(self, args);

describe("sort capsule access (#84551)", () => {
   const table = (extra: any = {}) => ({
      a11yControls: true, vsWizard: false, isHeaderSortEnabled: () => true,
      model: { headersSortType: [XConstants.SORT_NONE, XConstants.SORT_ASC, XConstants.SORT_DESC] },
      headerAriaSort: VSTable.prototype.headerAriaSort, ...extra
   });

   it("exposes aria-sort ascending, descending or none on a sortable table header", () => {
      const t = table();
      expect(call(VSTable.prototype.headerAriaSort, t, { col: 0 })).toBe("none");
      expect(call(VSTable.prototype.headerAriaSort, t, { col: 1 })).toBe("ascending");
      expect(call(VSTable.prototype.headerAriaSort, t, { col: 2 })).toBe("descending");
   });

   it("exposes no aria-sort outside the modern look", () => {
      const classic = table({ a11yControls: false });
      expect(call(VSTable.prototype.headerAriaSort, classic, { col: 1 })).toBeNull();
   });

   it("exposes the position of a column in a multi-column sort", () => {
      const t = { a11yControls: true, displaySortNumber: () => 2, sortPositionNum: () => 3 };
      expect(call(VSTable.prototype.sortOrderDescription, t, { col: 1 }))
         .toBe("Sort order 2 of 3");
      expect(call(VSTable.prototype.sortOrderDescription,
                  { ...t, displaySortNumber: () => 0 }, { col: 1 })).toBeNull();
      expect(call(VSTable.prototype.sortOrderDescription,
                  { ...t, a11yControls: false }, { col: 1 })).toBeNull();
   });

   const crosstab = (extra: any = {}) => ({
      a11yControls: true,
      headerAriaSort: VSCrosstab.prototype.headerAriaSort,
      model: {
         headerRowCount: 1, headerColCount: 1,
         sortTypeMap: { a: XConstants.SORT_ASC, b: XConstants.SORT_VALUE_DESC, c: XConstants.SORT_NONE }
      }, ...extra
   });

   it("exposes a crosstab header's sort, a value sort included", () => {
      const t = crosstab();
      expect(call(VSCrosstab.prototype.headerAriaSort, t, { field: "a" }, true)).toBe("ascending");
      expect(call(VSCrosstab.prototype.headerAriaSort, t, { field: "b" }, true)).toBe("descending");
      expect(call(VSCrosstab.prototype.headerAriaSort, t, { field: "c" }, true)).toBe("none");
      expect(call(VSCrosstab.prototype.headerAriaSort, t, { field: "a" }, false)).toBeNull();
   });

   it("calls a crosstab header left of the data a row header, the others column headers", () => {
      const t = crosstab();
      expect(call(VSCrosstab.prototype.sortHeaderRole, t, { field: "a", row: 2, col: 0 }, true))
         .toBe("rowheader");
      expect(call(VSCrosstab.prototype.sortHeaderRole, t, { field: "a", row: 0, col: 2 }, true))
         .toBe("columnheader");
   });

   it("names the capsule Sort by <column> only in the modern look", () => {
      const label = BaseTable.prototype.sortButtonLabel;
      const t = (modern: boolean) => ({
         a11yControls: modern, headerCellText: BaseTable.prototype.headerCellText
      });
      expect(call(label, t(true), { cellLabel: "Region" })).toBe("Sort by Region");
      expect(call(label, t(false), { cellLabel: "Region" })).toBeNull();
   });

   it("activates on Enter and Space (with Shift or Ctrl for a multi-sort) and ignores other keys", () => {
      const handle = BaseTable.prototype.handleControlKey;
      const ev = (key: string, extra: any = {}) =>
         ({ key, altKey: false, preventDefault: vi.fn(), stopPropagation: vi.fn(), ...extra });

      for(const e of [ev("Enter"), ev(" "), ev("Enter", { shiftKey: true }),
                      ev("Enter", { ctrlKey: true })])
      {
         const run = vi.fn();
         call(handle, { a11yControls: true }, e, run);
         expect(run).toHaveBeenCalledTimes(1);
         expect(e.preventDefault).toHaveBeenCalled();
      }

      const other = vi.fn();
      call(handle, { a11yControls: true }, ev("Tab"), other);
      call(handle, { a11yControls: true }, ev("Enter", { altKey: true }), other);
      call(handle, { a11yControls: false }, ev("Enter"), other);
      expect(other).not.toHaveBeenCalled();
   });
});

describe("keyboard access markup and styles (#84551)", () => {
   const table = read("vs-table.component.html");
   const crosstab = read("vs-crosstab.component.html");
   const cell = read("vs-table-cell.component.html");
   const themeable = read("../../../../scss/_themeable.scss");

   it("keeps the capsule hidden from assistive technology outside the modern look", () => {
      for(const html of [table, crosstab]) {
         expect(html).toContain("[attr.aria-hidden]=\"a11yControls ? null : 'true'\"");
         expect(html).toContain("[attr.role]=\"a11yControls ? 'button' : null\"");
         expect(html).toContain("[attr.tabindex]=\"a11yControls ? -1 : null\"");
         expect(html).toContain("[attr.data-roving]=\"a11yControls ? 'sort' : null\"");
         expect(html).not.toContain("aria-hidden=\"true\"");
      }

      expect(crosstab.match(/\[attr\.aria-label\]="sortButtonLabel\(_cell\)"/g)).toHaveLength(4);
      expect(crosstab.match(/\(keydown\)="handleControlKey/g)).toHaveLength(4);
   });

   it("binds the drill chip and the link only behind the modern flag", () => {
      expect(cell).toContain("[attr.role]=\"a11yControls ? 'button' : null\"");
      expect(cell).toContain("[attr.aria-label]=\"drillLabel\"");
      expect(cell).toContain("[attr.role]=\"linkFocusable ? 'link' : null\"");
      expect(cell).toContain("[attr.tabindex]=\"linkFocusable ? -1 : null\"");
      expect(cell).toContain("[attr.data-roving]=\"linkFocusable ? 'link' : null\"");
      expect(cell).toContain("[attr.data-roving]=\"a11yControls ? 'drill' : null\"");
   });

   it("shows the capsule on keyboard focus of its cell, not only on hover", () => {
      expect(themeable).toContain(
         ".viz-modern vs-crosstab td.table-cell:focus-within .table-cell__icons:has(> *) { opacity: 1; pointer-events: auto; }");
      expect(themeable).toContain(
         ".viz-modern td.table-cell:focus-within i.sort-button.vs-header-cell-button-sort:not(.col-sorted)");
      // a visibility:hidden control cannot take focus
      expect(themeable).not.toMatch(
         /vs-crosstab td\.table-cell \.table-cell__icons:has\(> \*\) \{ visibility: hidden/);
   });

   it("draws a focus ring that beats the outline reset, with a forced-colors fallback, modern only", () => {
      const start = themeable.indexOf("KEYBOARD AND SCREEN-READER ACCESS (#84551)");
      expect(start).toBeGreaterThan(0);
      const block = themeable.substring(start, themeable.indexOf("Highlight", start) + 40);
      expect(block).toContain("outline: 2px solid var(--inet-text-color) !important");
      expect(block).toContain("outline-color: var(--inet-viz-text-emphasis-dark) !important");
      expect(block).toContain("@media (forced-colors: active)");
      expect(block).toContain("Highlight");

      for(const selector of block.split("\n").filter(l => /^\s*\.viz|^\s*\.\w/.test(l))) {
         expect(selector.trim().startsWith(".viz-modern")).toBe(true);
      }
   });

   it("keeps touch screens from hiding the freehand chip at rest", () => {
      const rule = themeable.indexOf(".table-cell__drill-icon[role=\"button\"] { display: block; }");
      const media = themeable.indexOf("@media (hover: hover) {", rule);
      expect(rule).toBeGreaterThan(0);
      expect(themeable.substring(media, media + 200)).toContain("{ opacity: 0; pointer-events: none; }");
   });
});

describe("cell roles of a plain table (#84551)", () => {
   const role = (modern: boolean, row: number, col: number) =>
      call(VSTable.prototype.cellRole, { a11yControls: modern,
           model: { headerRowCount: 1, headerColCount: 1 } }, { row, col });

   it("calls header rows column headers, header columns row headers, the rest cells", () => {
      expect(role(true, 0, 0)).toBe("columnheader");
      expect(role(true, 0, 3)).toBe("columnheader");
      expect(role(true, 4, 0)).toBe("rowheader");
      expect(role(true, 4, 3)).toBe("cell");
      expect(role(false, 0, 0)).toBeNull();
   });
});
