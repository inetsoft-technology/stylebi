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
import { tableTitleLift, titleLaneLift } from "./table-content-rect";

describe("titleLaneLift", () => {
   const padding = { top: 12, left: 12, bottom: 12, right: 12 };

   it("lifts the title lane by half the card's top inset", () => {
      expect(titleLaneLift(padding, true)).toBe(6);
      expect(titleLaneLift({ ...padding, top: 9 }, true)).toBe(4);
   });

   it("does nothing without a card inset or without a shown title", () => {
      expect(titleLaneLift(null, true)).toBe(0);
      expect(titleLaneLift({ ...padding, top: 0 }, true)).toBe(0);
      expect(titleLaneLift(padding, false)).toBe(0);
   });
});

describe("tableTitleLift", () => {
   const padding = { top: 12, left: 12, bottom: 12, right: 12 };
   const lift = (offsetY: number) => tableTitleLift(padding, true, <any> { offsetY });

   it("lifts a plain title as titleLaneLift does", () => {
      expect(tableTitleLift(padding, true, null)).toBe(6);
      expect(tableTitleLift(padding, true, undefined)).toBe(6);
      expect(tableTitleLift(padding, false, null)).toBe(0);
   });

   it("lifts a rich title by no more than its room above", () => {
      expect(lift(10)).toBe(6);
      expect(lift(6)).toBe(6);
      expect(lift(2.5)).toBe(2.5);
      expect(lift(0)).toBe(0);
      expect(lift(-3)).toBe(0);
      expect(lift(undefined)).toBe(0);
   });

   it("does nothing for a rich title without a card inset", () => {
      expect(tableTitleLift(null, true, <any> { offsetY: 10 })).toBe(0);
   });
});
