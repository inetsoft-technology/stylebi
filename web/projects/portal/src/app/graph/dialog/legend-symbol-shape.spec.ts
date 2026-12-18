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
import {
   getLegendSymbolShape,
   LegendSymbolShapeModel,
   legendSymbolShapeOptions,
   setLegendSymbolShape
} from "./legend-symbol-shape";

const shapeModel = (round: boolean, dot: boolean, dotVisible: boolean): LegendSymbolShapeModel =>
   ({ symbolRoundCorners: round, symbolDot: dot, symbolDotVisible: dotVisible });

describe("legend symbol shape", () => {
   it("reads Square when neither flag is set", () => {
      expect(getLegendSymbolShape(shapeModel(false, false, true))).toBe("Square");
   });

   it("reads Rounded from the round-corner flag", () => {
      expect(getLegendSymbolShape(shapeModel(true, false, true))).toBe("Rounded");
   });

   it("reads Dot when the dot is offered and set, even with round corners", () => {
      expect(getLegendSymbolShape(shapeModel(false, true, true))).toBe("Dot");
      expect(getLegendSymbolShape(shapeModel(true, true, true))).toBe("Dot");
   });

   it("ignores a dot the legend does not offer", () => {
      expect(getLegendSymbolShape(shapeModel(true, true, false))).toBe("Rounded");
      expect(getLegendSymbolShape(shapeModel(false, true, false))).toBe("Square");
   });

   it("writes Square as both flags off", () => {
      const model = shapeModel(true, true, true);
      setLegendSymbolShape(model, "Square");
      expect(model.symbolRoundCorners).toBe(false);
      expect(model.symbolDot).toBe(false);
   });

   it("leaves the dot false when Square is set on a legend that hides the dot", () => {
      const model = shapeModel(true, true, false);
      setLegendSymbolShape(model, "Square");
      expect(model.symbolRoundCorners).toBe(false);
      expect(model.symbolDot).toBe(false);
   });

   it("writes Rounded as round on and dot off", () => {
      const model = shapeModel(false, true, true);
      setLegendSymbolShape(model, "Rounded");
      expect(model.symbolRoundCorners).toBe(true);
      expect(model.symbolDot).toBe(false);
   });

   it("writes Dot as dot on and keeps the round-corner flag", () => {
      const model = shapeModel(true, false, true);
      setLegendSymbolShape(model, "Dot");
      expect(model.symbolDot).toBe(true);
      expect(model.symbolRoundCorners).toBe(true);

      const plain = shapeModel(false, false, true);
      setLegendSymbolShape(plain, "Dot");
      expect(plain.symbolDot).toBe(true);
      expect(plain.symbolRoundCorners).toBe(false);
   });

   it("offers Square, Rounded and Dot with the dot, two without", () => {
      expect(legendSymbolShapeOptions(true).map(o => o.value))
         .toEqual(["Square", "Rounded", "Dot"]);
      expect(legendSymbolShapeOptions(true).map(o => o.label))
         .toEqual(["_#(js:Square)", "_#(js:Rounded)", "_#(js:Dot)"]);
      expect(legendSymbolShapeOptions(false).map(o => o.value)).toEqual(["Square", "Rounded"]);
   });
});
