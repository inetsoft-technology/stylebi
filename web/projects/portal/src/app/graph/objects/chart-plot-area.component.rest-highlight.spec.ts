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
import { ChartTool } from "../model/chart-tool";
import { createComponent } from "./chart-plot-area.component.test-helpers";

describe("ChartPlotArea highlight with nothing hovered", () => {
   const rest = (mobile: boolean, selectedHere: boolean) => {
      vi.spyOn(ChartTool, "colIdx").mockReturnValue(1);
      const comp: any = createComponent().comp;
      const chartObject = {areaName: "plot_area"};
      comp.mobile = mobile;
      comp._chartObject = chartObject;
      Object.defineProperty(comp, "chartObject", {get: () => chartObject, configurable: true});
      Object.defineProperty(comp, "chartSelection", {
         get: () => ({chartObject: selectedHere ? chartObject : {}, regions: [{rowIdx: 2}]}),
         configurable: true
      });
      const tile = {highlightElements: vi.fn(), highlightElement: vi.fn()};
      comp.inlineSvgTiles = [tile];

      comp.restHighlight();

      return tile.highlightElements.mock.calls[0]?.[0] ?? tile.highlightElement.mock.calls[0];
   };

   it("keeps a phone's selected marks highlighted", () => {
      expect(rest(true, true)).toEqual([{row: 2, col: 1}]);
   });

   it("clears it on a desktop, and where the selection is not on this plot", () => {
      expect(rest(false, true)).toEqual([null, null]);
      expect(rest(true, false)).toEqual([null, null]);
   });
});
