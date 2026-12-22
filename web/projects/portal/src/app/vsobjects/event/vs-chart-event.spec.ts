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

import { describe, expect, it, vi } from "vitest";
import { Dimension } from "../../common/data/dimension";
import { GuiTool } from "../../common/util/gui-tool";
import { TestUtils } from "../../common/test/test-utils";
import { VSChartModel } from "../model/vs-chart-model";
import {
   CancelEvent, VSChartAxesVisibilityEvent, VSChartAxisResizeEvent, VSChartBrushEvent,
   VSChartDrillActionEvent, VSChartDrillEvent, VSChartEvent, VSChartFlyoverEvent,
   VSChartLegendRelocateEvent, VSChartLegendResizeEvent, VSChartLegendsVisibilityEvent,
   VSChartPlotResizeEvent, VSChartRefreshEvent, VSChartShowDataEvent, VSChartShowDetailsEvent,
   VSChartSortAxisEvent, VSChartTitlesVisibilityEvent, VSChartZoomEvent, VSMapPanEvent,
   VSMapZoomEvent
} from "./vs-chart-event";

// Bug #83687, criterion 9: while a chart is enlarged in the Portal viewer, every chart event
// carries the held box as its maxSize.
describe("VSChartEvent max size", () => {
   const BOX = {width: 1018, height: 764, left: 25, top: 9};

   const model = (maxMode: boolean, held: boolean): VSChartModel => {
      const m = TestUtils.createMockVSChartModel("Chart1");
      m.maxMode = maxMode;
      m.maxBox = held ? {...BOX} : undefined;
      m.objectFormat = <any> {width: 640, height: 480};
      return m;
   };

   const events: [string, (m: VSChartModel) => VSChartEvent][] = [
      ["VSChartEvent", m => new VSChartEvent(m)],
      ["VSChartEvent (enlarge, explicit)", m => new VSChartEvent(m, true, document.body)],
      ["VSChartAxisResizeEvent", m => new VSChartAxisResizeEvent(m, "x", "f", 10)],
      ["VSChartPlotResizeEvent", m => new VSChartPlotResizeEvent(m, false, 1, true)],
      ["VSChartLegendRelocateEvent",
       m => new VSChartLegendRelocateEvent(m, 1, 2, 3, "color", "f", [], false)],
      ["VSChartLegendResizeEvent",
       m => new VSChartLegendResizeEvent(m, 10, 20, "color", "f", [], false)],
      ["VSChartSortAxisEvent", m => new VSChartSortAxisEvent(m, "asc", "f")],
      ["VSChartBrushEvent", m => new VSChartBrushEvent(m, "s", false)],
      ["VSChartZoomEvent", m => new VSChartZoomEvent(m, "s", false, false)],
      ["VSMapZoomEvent", m => new VSMapZoomEvent(m, 1)],
      ["VSMapPanEvent", m => new VSMapPanEvent(m, 1, 2)],
      ["VSChartShowDataEvent",
       m => new VSChartShowDataEvent(m, null, null, [], "ws", "style", null, "col")],
      ["VSChartShowDetailsEvent",
       m => new VSChartShowDetailsEvent(m, "s", false, null, null, [], "ws", "style", null, "col",
                                        false)],
      ["VSChartDrillEvent", m => new VSChartDrillEvent(m, "x", "f", true, 800, 600)],
      ["VSChartDrillActionEvent", m => new VSChartDrillActionEvent(m, "s", false, true, 800, 600)],
      ["VSChartFlyoverEvent", m => new VSChartFlyoverEvent(m, "c")],
      ["VSChartTitlesVisibilityEvent", m => new VSChartTitlesVisibilityEvent(m, true, "x")],
      ["VSChartAxesVisibilityEvent", m => new VSChartAxesVisibilityEvent(m, true, "c", false)],
      ["VSChartLegendsVisibilityEvent",
       m => new VSChartLegendsVisibilityEvent(m, true, "f", [], "color")],
      ["CancelEvent", m => new CancelEvent(m)],
      ["VSChartRefreshEvent", m => new VSChartRefreshEvent(m)]
   ];

   // criterion 9b: all 19 subclasses (and the base) construct with the box present
   it.each(events)("%s carries the held box as maxSize", (name, create) => {
      const spy = vi.spyOn(GuiTool, "getChartMaxModeSize");

      try {
         const event: any = create(model(true, true));
         expect(event.maxSize).toEqual(new Dimension(BOX.width, BOX.height));
         // nothing measures the page again
         expect(spy).not.toHaveBeenCalled();
      }
      finally {
         spy.mockRestore();
      }
   });

   // criterion 9c: with no held box, today's behavior
   describe("without a held box", () => {
      it.each(events.filter(e => e[0] !== "VSChartEvent (enlarge, explicit)" &&
                                 e[0] !== "VSChartLegendResizeEvent"))(
         "%s takes the window-based size when enlarged", (name, create) =>
      {
         const spy = vi.spyOn(GuiTool, "getChartMaxModeSize")
            .mockReturnValue(new Dimension(700, 500));

         try {
            const event: any = create(model(true, false));
            expect(event.maxSize).toEqual(new Dimension(700, 500));
            expect(spy).toHaveBeenCalledWith(null, false, 0);
         }
         finally {
            spy.mockRestore();
         }
      });

      it("takes the size of the container when one is given", () => {
         const spy = vi.spyOn(GuiTool, "getChartMaxModeSize")
            .mockReturnValue(new Dimension(700, 500));

         try {
            const container = document.createElement("div");
            const event: any = new VSChartEvent(model(true, false), true, container);
            expect(event.maxSize).toEqual(new Dimension(700, 500));
            expect(spy).toHaveBeenCalledWith(container, false, 0);
         }
         finally {
            spy.mockRestore();
         }
      });

      it("the legend resize keeps the size of the object format", () => {
         const event: any = new VSChartLegendResizeEvent(model(true, false), 1, 2, "color", "f",
                                                         [], false);
         expect(event.maxSize).toEqual(new Dimension(640, 480));
      });

      it.each(events)("%s has no max size when the chart is not enlarged", (name, create) => {
         const event: any = create(model(false, false));

         if(name !== "VSChartEvent (enlarge, explicit)") {
            expect(event.maxSize).toBeUndefined();
         }
      });
   });

   it("has no max size when the chart is not enlarged, whatever box is held", () => {
      const event: any = new VSChartEvent(model(false, true), false);
      expect(event.maxSize).toBeUndefined();
   });

   it("the held box wins over an explicit size", () => {
      const event: any = new VSChartEvent(model(true, true), true, null, new Dimension(5, 5));
      expect(event.maxSize).toEqual(new Dimension(BOX.width, BOX.height));
   });
});
