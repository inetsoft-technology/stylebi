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
 * VSCrosstab column width invariant: every sub-table derives its widths from the same
 * displayColWidths, so a width change must not leave cached widths in any sub-table (Bug #84226).
 */

import { createCrosstabComponent, makeLoadTableDataCommand } from "./vs-crosstab.component.test-helpers";

describe("VSCrosstab column widths", () => {
   it("should recompute the row header body cell widths when the column widths change", () => {
      const { comp } = createCrosstabComponent();
      const wrapper = () => ({
         nativeElement: { scrollTop: 0, scrollLeft: 0, style: {}, firstElementChild: { style: {} } }
      });
      (comp as any).verticalScrollWrapper = wrapper();
      (comp as any).horizontalScrollWrapper = wrapper();
      (comp as any).cells = { changes: { subscribe: vi.fn() } };

      (comp as any).processLoadTableDataCommand0(
         makeLoadTableDataCommand({ colWidths: [191, 200, 373] }));
      (comp as any).processLoadTableDataCommand0(
         makeLoadTableDataCommand({ colWidths: [147, 150, 290] }));
      // the left-bottom cell width is cached by the template once rendered
      const lbCell = comp.lbTable[0][0];
      expect(comp.getCellWidth(lbCell, 0)).toBe(147);

      // the widths are replaced (e.g. by a model restored from an earlier load)
      comp.model.colWidths = [191, 200, 373];
      comp.updateDisplayColumnWidth();

      expect(comp.getCellWidth(comp.lbTable[0][0], 0)).toBe(191);
      expect(comp.getCellWidth(comp.ltTable[0][0], 0)).toBe(191);
   });
});

describe("VSCrosstab column widths after the model's cells are replaced", () => {
   it("should reset the cached widths of the body table even when model.cells is another array", () => {
      const { comp } = createCrosstabComponent();
      const wrapper = () => ({
         nativeElement: { scrollTop: 0, scrollLeft: 0, style: {}, firstElementChild: { style: {} } }
      });
      (comp as any).verticalScrollWrapper = wrapper();
      (comp as any).horizontalScrollWrapper = wrapper();
      (comp as any).cells = { changes: { subscribe: vi.fn() } };

      (comp as any).processLoadTableDataCommand0(
         makeLoadTableDataCommand({ colWidths: [147, 150, 290] }));
      expect(comp.getCellWidth(comp.table[0][1], 1)).toBe(150);

      // a refreshed model carries a copy of the cells, not the rendered table
      comp.model.cells = [];
      comp.model.colWidths = [281, 282, 290];
      comp.updateDisplayColumnWidth();

      expect(comp.getCellWidth(comp.table[0][1], 1)).toBe(282);
   });
});
