/*!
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
import { SelectionContainerClipSpec, selectionContainerClipPath } from "./selection-container-clip";

describe("selectionContainerClipPath", () => {
   const base: SelectionContainerClipSpec = {
      bodyWidth: 200, bodyHeight: 100, radius: 10,
      borderTop: 0, borderRight: 0, borderBottom: 0, borderLeft: 0,
      roundTop: false, scrollbarWidth: 12
   };

   it("should return null for a square container", () => {
      expect(selectionContainerClipPath({ ...base, radius: 0 })).toBeNull();
      expect(selectionContainerClipPath(null)).toBeNull();
   });

   it("should round only the bottom corners without borders and add the scrollbar strip", () => {
      expect(selectionContainerClipPath(base)).toBe("path('M 0 0 H 200 A 0 0 0 0 1 200 0 " +
         "V 90 A 10 10 0 0 1 190 100 H 10 A 10 10 0 0 1 0 90 V 0 A 0 0 0 0 1 0 0 Z " +
         "M 200 0 H 212 V 100 H 200 Z')");
   });

   it("should round the top corners too when roundTop is set", () => {
      expect(selectionContainerClipPath({ ...base, roundTop: true })).toContain(
         "M 10 0 H 190 A 10 10 0 0 1 200 10 V 90");
   });

   it("should use elliptical inner radii for differing borders", () => {
      const clip = selectionContainerClipPath({
         ...base, roundTop: true, borderTop: 1, borderRight: 3, borderBottom: 4, borderLeft: 2
      });
      // padding box 195 x 95; inner radii are the radius minus each adjacent border
      expect(clip).toContain("M 8 0 H 188 A 7 9 0 0 1 195 9 V 89 A 7 6 0 0 1 188 95 H 8 A 8 6 0 0 1 0 89");
   });

   it("should add no scrollbar width when it is 0", () => {
      expect(selectionContainerClipPath({ ...base, scrollbarWidth: 0 })).toContain("M 200 0 H 200 V 100 H 200 Z");
   });

   it("should scale an oversized radius down so the arcs do not overlap", () => {
      // 40px radius on a 30px high body with the top rounded: scale = 30 / 80
      const clip = selectionContainerClipPath({ ...base, bodyHeight: 30, radius: 40, roundTop: true });
      expect(clip).toContain("M 15 0 H 185 A 15 15 0 0 1 200 15 V 15 A 15 15 0 0 1 185 30");
      // bottom only: scale = 30 / 40
      const bottom = selectionContainerClipPath({ ...base, bodyHeight: 30, radius: 40 });
      expect(bottom).toContain("V 0 A 30 30 0 0 1 170 30");
   });
});
