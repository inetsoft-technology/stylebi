/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

/**
 * Bug #82566: a plot region of a chart with too many points has a tipKey instead of a tooltip
 * in the string dictionary. The plot area must still report it as the region to show a
 * tooltip for.
 */

import { ChartTool } from "../model/chart-tool";
import { createComponent } from "./chart-plot-area.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

function moveEvent(): any {
   return { button: 0, offsetX: 0, offsetY: 0 };
}

describe("ChartPlotArea — tooltip of a region without a dictionary tooltip", () => {
   function hover(regions: any[]): any[] {
      const { comp } = createComponent();
      vi.spyOn(ChartTool, "getTreeRegions").mockReturnValue(regions.map((_, i) => i));
      comp.chartObject.regions = regions;
      comp.dataTip = null;
      const emitted: any[] = [];
      comp.showTooltip.subscribe((v: any) => emitted.push(v));

      comp.onMove(moveEvent());
      return emitted;
   }

   it("should emit a region that has a tipKey although its tipIdx is -1", () => {
      const region = { index: 0, tipIdx: -1, tipKey: 17 } as any;

      expect(hover([region])).toEqual([{ tipIndex: -1, region }]);
   });

   it("should emit a region with a tipKey of 0", () => {
      const region = { index: 0, tipIdx: -1, tipKey: 0 } as any;

      expect(hover([region])).toEqual([{ tipIndex: -1, region }]);
   });

   it("should emit a value label region by its tipKey and tipSub", () => {
      const region = { index: 0, tipIdx: -1, tipKey: 4, tipSub: 1 } as any;

      expect(hover([region])).toEqual([{ tipIndex: -1, region }]);
   });

   it("should still emit nothing for a region without a tooltip and without a key", () => {
      const region = { index: 0, tipIdx: -1 } as any;

      expect(hover([region])).toEqual([undefined]);
   });

   it("should pick by region order, as for the dictionary tooltips", () => {
      const first = { index: 0, tipIdx: -1, tipKey: 3 } as any;
      const second = { index: 1, tipIdx: -1, tipKey: 9 } as any;

      expect(hover([second, first])).toEqual([{ tipIndex: -1, region: first }]);
   });

   it("should keep a region with a dictionary tooltip as it was", () => {
      const region = { index: 0, tipIdx: 2 } as any;

      expect(hover([region])).toEqual([{ tipIndex: 2, region }]);
   });
});
