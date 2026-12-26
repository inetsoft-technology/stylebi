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

import { densityMetrics, layoutByRoom, monthBodyHeight, columnBodyHeight, panelWidth, footerHeight }
   from "./date-field-layout";

describe("date field layout by room (C2, C3, C17, F6)", () => {
   it("C2 panel widths at compact: 356 with one month, 595 with two", () => {
      expect(panelWidth(30, 1, true)).toBe(356);
      expect(panelWidth(30, 2, true)).toBe(595);
   });

   it("C2 comfortable 384 and 651, dense 342 and 567", () => {
      expect(panelWidth(34, 1, true)).toBe(384);
      expect(panelWidth(34, 2, true)).toBe(651);
      expect(panelWidth(28, 1, true)).toBe(342);
      expect(panelWidth(28, 2, true)).toBe(567);
   });

   it("F6 a coarse pointer (cell 40): 426 and 735", () => {
      expect(panelWidth(40, 1, true)).toBe(426);
      expect(panelWidth(40, 2, true)).toBe(735);
   });

   it("D3 with no quick-ranges column: 228 and 467 at compact", () => {
      expect(panelWidth(30, 1, false)).toBe(228);
      expect(panelWidth(30, 2, false)).toBe(467);
   });

   it("C17 a Single date panel is 228 / 256 / 214 wide and 298 at a coarse pointer", () => {
      for(const [density, width] of [["compact", 228], ["comfortable", 256], ["dense", 214]] as const) {
         const l = layoutByRoom({viewportWidth: 1280, density, range: false, column: false});
         expect(l.layout).toBe("one");
         expect(l.width).toBe(width);
      }

      expect(layoutByRoom({viewportWidth: 1280, coarse: true, range: false, column: false}).width)
         .toBe(298);
   });

   it("C2 two months when the two-month width fits the viewport minus 16px", () => {
      expect(layoutByRoom({viewportWidth: 611, range: true, column: true}).layout).toBe("two");
      expect(layoutByRoom({viewportWidth: 610, range: true, column: true}).layout).toBe("one");
      expect(layoutByRoom({viewportWidth: 610, range: true, column: true}).width).toBe(356);
   });

   it("C2 one month when only that fits, narrow chips otherwise", () => {
      expect(layoutByRoom({viewportWidth: 372, range: true, column: true}).layout).toBe("one");
      const narrow = layoutByRoom({viewportWidth: 371, range: true, column: true});
      expect(narrow.layout).toBe("narrow");
      expect(narrow.chips).toBe(true);
      expect(narrow.months).toBe(1);
   });

   it("D3 and C2 the narrow layout is the viewport minus 16px: 344 at 360px", () => {
      expect(layoutByRoom({viewportWidth: 360, range: true, column: true}).width).toBe(344);
      expect(layoutByRoom({viewportWidth: 320, range: true, column: true}).width).toBe(304);
   });

   it("D3 without a column the range panel has no chips", () => {
      const l = layoutByRoom({viewportWidth: 360, range: true, column: false});
      expect(l.layout).toBe("one");
      expect(l.chips).toBe(false);
      expect(l.width).toBe(228);
      expect(layoutByRoom({viewportWidth: 483, range: true, column: false}).layout).toBe("two");
   });

   it("C3 body heights: 56 + 9 rows, one month body 248 / 296 / 224", () => {
      expect(columnBodyHeight(24)).toBe(272);
      expect(columnBodyHeight(30)).toBe(326);
      expect(columnBodyHeight(24)).toBe(272);
      expect(monthBodyHeight(32)).toBe(248);
      expect(monthBodyHeight(40)).toBe(296);
      expect(monthBodyHeight(28)).toBe(224);
   });

   it("C17 and the panel height: footer 63, 97 with wrapped buttons", () => {
      expect(footerHeight(false, false)).toBe(63);
      expect(footerHeight(false, true)).toBe(97);
      // Single date at compact: 2 + 16 + 248 + 63
      expect(2 + 16 + monthBodyHeight(32) + footerHeight(false, false)).toBe(329);
      expect(2 + 16 + monthBodyHeight(40) + footerHeight(false, false)).toBe(377);
      expect(2 + 16 + monthBodyHeight(28) + footerHeight(false, false)).toBe(305);
      // two months with the column, Submit on Change off: 2 + 16 + 272 + 63
      expect(2 + 16 + columnBodyHeight(24) + footerHeight(false, false)).toBe(353);
   });

   it("B1 and F6 the box heights are 26 / 30 / 20 and keep them at a coarse pointer", () => {
      expect(densityMetrics("compact").boxHeight).toBe(26);
      expect(densityMetrics("comfortable").boxHeight).toBe(30);
      expect(densityMetrics("dense").boxHeight).toBe(20);
      expect(densityMetrics("compact", true).boxHeight).toBe(26);
      expect(densityMetrics("compact", true).cellHeight).toBe(40);
      expect(densityMetrics("compact", true).rowHeight).toBe(44);
   });
});
