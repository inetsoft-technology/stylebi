/*
 * This file is part of StyleBI.
 * Copyright (C) 2027  InetSoft Technology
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

import { LegendOption } from "../../../../graph/model/legend-option";
import { VSChartService } from "./vs-chart.service";

describe("VSChartService resizeLegend", () => {
   const legend = {
      bounds: { x: 100, y: 80, width: 120, height: 140 },
      minSize: { width: 40, height: 30 }
   };

   function resize(legendOption: LegendOption, vertical: boolean,
                   x0: number, y0: number, x1: number, y1: number): any
   {
      const client = { sendEvent: vi.fn() };
      const model: any = { legendOption, objectFormat: { width: 600, height: 400 } };
      const info: any = { legend, vertical, minPosition: 0, maxPosition: 600 };
      new VSChartService(null, null).resizeLegend(
         info, model, x0, y0, x1, y1, "Color", "Region", [], false, client as any);
      return client.sendEvent.mock.calls[0][1];
   }

   // Bug #85803, a plot legend with a negative size is rendered as an empty box
   it("should not shrink an in-place legend below its min width when dragged past the left edge", () => {
      const event = resize(LegendOption.IN_PLACE, true, 218, 150, 60, 150);

      expect(event.legendWidth).toBe(40);
      expect(event.legendHeight).toBe(140);
   });

   it("should not shrink an in-place legend below its min height when dragged past the top edge", () => {
      const event = resize(LegendOption.IN_PLACE, false, 150, 218, 150, 20);

      expect(event.legendWidth).toBe(120);
      expect(event.legendHeight).toBe(30);
   });

   it("should keep the dragged size of a docked legend", () => {
      const event = resize(LegendOption.LEFT, true, 218, 150, 118, 150);

      expect(event.legendWidth).toBe(20);
      expect(event.legendHeight).toBe(140);
   });
});
