/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import { revealScrollTop } from "./reveal-scroll";

describe("revealScrollTop", () => {
   it("should not scroll when the object is fully visible", () => {
      expect(revealScrollTop(100, 400, 0, 600)).toBeNull();
   });

   it("should scroll down just enough to show an object below the view", () => {
      // view shows 0..600, object ends at 2000
      expect(revealScrollTop(1700, 2000, 0, 600)).toBe(1410);
   });

   it("should scroll up to an object above the view", () => {
      expect(revealScrollTop(100, 300, 500, 600)).toBe(90);
   });

   it("should never return a negative scroll position", () => {
      expect(revealScrollTop(0, 5000, 300, 600)).toBe(0);
   });

   it("should align an object taller than the view by its top", () => {
      expect(revealScrollTop(1000, 2000, 0, 600)).toBe(990);
   });
});
