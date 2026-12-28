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

describe("BaseTable last column in an enlarged table", () => {
   const widths = (designWidth: number, shownWidth: number) => {
      const table: any = {
         model: {maxMode: true, colWidths: [100, 200], maxModeOriginalWidth: designWidth,
                 objectFormat: {width: shownWidth, border: {left: ""}}},
         getPadding: () => ({top: 0, left: 0, bottom: 0, right: 0}),
         sumColWidths: () => {},
         updateLastDisplayColumnWidth: (BaseTable.prototype as any).updateLastDisplayColumnWidth
      };

      (BaseTable.prototype as any).updateDisplayColumnWidth.call(table);

      return table.displayColWidths;
   };

   it("is not stretched past a view narrower than the design", () => {
      expect(widths(615, 300)).toEqual([100, 200]);
   });

   it("still fills the design width in a wider view", () => {
      expect(widths(615, 1200)).toEqual([100, 515]);
   });
});

describe("BaseTable cell selection around the enlarged view", () => {
   const run = (method: string, mobileDevice: boolean, maxMode: boolean = false) => {
      const table: any = {
         mobileDevice,
         model: {maxMode},
         clearSelection: vi.fn(),
         clearSelectionOnPhone: (BaseTable.prototype as any).clearSelectionOnPhone,
         // stop at the next step; only what comes before it is under test
         resetScroll: () => { throw new Error("stop"); }
      };

      expect(() => (BaseTable.prototype as any)[method].call(table)).toThrow("stop");

      return table.clearSelection;
   };

   it("is dropped on a phone, entering and leaving", () => {
      expect(run("openMaxMode", true)).toHaveBeenCalled();
      expect(run("closeMaxMode", true)).toHaveBeenCalled();
   });

   it("is kept when an enlarged table is measured again", () => {
      expect(run("openMaxMode", true, true)).not.toHaveBeenCalled();
   });

   it("is kept elsewhere", () => {
      expect(run("openMaxMode", false)).not.toHaveBeenCalled();
      expect(run("closeMaxMode", false)).not.toHaveBeenCalled();
   });
});
