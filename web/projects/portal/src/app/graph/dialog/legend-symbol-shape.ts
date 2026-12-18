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
import { CustomSelectOption } from "../../widget/custom-select/custom-select.component";

export type LegendSymbolShape = "Square" | "Rounded" | "Dot";

export interface LegendSymbolShapeModel {
   symbolRoundCorners: boolean;
   symbolDot: boolean;
   symbolDotVisible: boolean;
}

export function getLegendSymbolShape(model: LegendSymbolShapeModel): LegendSymbolShape {
   if(model.symbolDotVisible && model.symbolDot) {
      return "Dot";
   }

   return model.symbolRoundCorners ? "Rounded" : "Square";
}

export function setLegendSymbolShape(model: LegendSymbolShapeModel,
                                     shape: LegendSymbolShape): void
{
   if(shape === "Dot") {
      model.symbolDot = true;
      return;
   }

   model.symbolDot = false;
   model.symbolRoundCorners = shape === "Rounded";
}

export function legendSymbolShapeOptions(dotVisible: boolean):
   CustomSelectOption<LegendSymbolShape>[]
{
   const options: CustomSelectOption<LegendSymbolShape>[] = [
      { label: "_#(js:Square)", value: "Square" },
      { label: "_#(js:Rounded)", value: "Rounded" }
   ];

   if(dotVisible) {
      options.push({ label: "_#(js:Dot)", value: "Dot" });
   }

   return options;
}
