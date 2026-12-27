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
import { BaseTable } from "./base-table";

describe("BaseTable Set Cell Size in an enlarged table on a phone", () => {
   const proto = BaseTable.prototype as any;
   const cell = {row: 2, col: 1, colSpan: 1, rowSpan: 1, rowPadding: 16};
   const table = (mobileDevice: boolean, maxMode: boolean) => ({
      mobileDevice,
      model: {maxMode, headerRowCount: 1, absoluteName: "Table1"},
      viewsheetClient: {sendEvent: vi.fn()},
      resetScroll: vi.fn()
   });

   it("gives the touch height, less the padding, only there", () => {
      const min = (t: any, c: any) => proto.getEnlargedMinHeight.call(t, c);

      expect(min(table(true, true), cell)).toBe(24);
      expect(min(table(true, true), {...cell, row: 0})).toBe(28);
      expect(min(table(true, false), cell)).toBeNull();
      expect(min(table(false, true), cell)).toBeNull();
   });

   it("sends only the width when the height was left alone", () => {
      const t = table(true, true);

      proto.updateCellSize.call(t, {width: 120, height: 24}, cell, true);

      expect(t.viewsheetClient.sendEvent).toHaveBeenCalledTimes(1);
      expect(t.viewsheetClient.sendEvent.mock.calls[0][0])
         .toBe("/events/composer/viewsheet/table/changeColumnWidth");
   });
});
