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
import { selectionOutlineEdges } from "./vs-table-cell.component";

describe("selectionOutlineEdges", () => {
   const range = new Map<number, number[]>();

   for(let r = 1; r <= 3; r++) {
      range.set(r, [1, 2, 3]);
   }

   it("draws only the outer sides of a range", () => {
      expect(selectionOutlineEdges(range, 1, 1)).toEqual(
         {top: true, right: false, bottom: false, left: true});
      expect(selectionOutlineEdges(range, 2, 2)).toEqual(
         {top: false, right: false, bottom: false, left: false});
      expect(selectionOutlineEdges(range, 3, 3)).toEqual(
         {top: false, right: true, bottom: true, left: false});
   });

   it("outlines a single cell on every side", () => {
      const one = new Map<number, number[]>([[4, [2]]]);
      expect(selectionOutlineEdges(one, 4, 2)).toEqual(
         {top: true, right: true, bottom: true, left: true});
   });

   it("keeps both sides of two separate cells", () => {
      const two = new Map<number, number[]>([[1, [1, 3]]]);
      expect(selectionOutlineEdges(two, 1, 1).right).toBe(true);
      expect(selectionOutlineEdges(two, 1, 3).left).toBe(true);
   });

   it("treats a span cell as one block", () => {
      const m = new Map<number, number[]>([[1, [1]], [2, [1]], [3, [1]]]);
      expect(selectionOutlineEdges(m, 1, 1, 2, 1)).toEqual(
         {top: true, right: true, bottom: false, left: true});
   });

   it("handles a missing map", () => {
      expect(selectionOutlineEdges(null, 1, 1).top).toBe(true);
   });
});
