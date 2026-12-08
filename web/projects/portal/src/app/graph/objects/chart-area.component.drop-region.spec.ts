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
import "@angular/compiler";
import { ChartConstants } from "../../common/util/chart-constants";
import { ChartArea } from "./chart-area.component";

// jsdom cannot resolve the cascade, so these feed getDropRegionColors computed values directly; where
// the tokens resolve (authoring roots) and where they stay empty is guarded by the SCSS text test and
// the live computed-style check.
function colorsFor(stroke: string, halo: string) {
   const element = document.createElement("canvas");
   const component: any = Object.create(ChartArea.prototype);
   component.dropRegionCanvas = { nativeElement: element };
   const values: any = {
      "--inet-composer-drop-region-stroke": stroke,
      "--inet-composer-drop-region-halo": halo,
   };
   const spy = vi.spyOn(window, "getComputedStyle").mockReturnValue(
      <any> { getPropertyValue: (name: string) => values[name] });

   try {
      return component.getDropRegionColors();
   }
   finally {
      spy.mockRestore();
   }
}

describe("chart area drop region colours", () => {
   it("emptyTokensGiveNull", () => {
      expect(colorsFor("", "")).toBeNull();
      expect(colorsFor("  ", "  ")).toBeNull();
   });

   it("oneEmptyTokenGivesNull", () => {
      expect(colorsFor("#123C44", "  ")).toBeNull();
      expect(colorsFor("", "#FFFFFF")).toBeNull();
   });

   it("authoringReturnsTrimmedColors", () => {
      expect(colorsFor(" #123C44 ", "  #FFFFFF\n")).toEqual({ stroke: "#123C44", halo: "#FFFFFF" });
   });
});

// Bug #83488, criterion 15: with the y titles as a row above the plot (model.titleLane) the title is
// no longer a strip left of the axis column, so the left region must not be the union of the two.
function areaWith(titleLane: boolean): any {
   const component: any = Object.create(ChartArea.prototype);
   const rect = (x: number, y: number, width: number, height: number) => ({ x, y, width, height });
   // chart-area coordinates, y down: plot 60..300 x 40..160, the axis column left of it
   const lane = titleLane;
   // the model setter wires up scrolling services, only the data matters here
   Object.defineProperty(component, "model", { writable: true, value: {
      titleLane,
      plot: { layoutBounds: rect(60, 40, 240, 120), bounds: rect(60, 40, 240, 120) },
      titles: [{
         areaName: "y_title",
         bounds: lane ? rect(20, 18, 80, 18) : rect(0, 40, 16, 120),
         layoutBounds: lane ? rect(20, 18, 80, 18) : rect(0, 40, 16, 120)
      }],
      axes: [{
         areaName: "left_y_axis",
         axisFields: [],
         bounds: lane ? rect(20, 40, 40, 120) : rect(16, 40, 44, 120),
         layoutBounds: lane ? rect(20, 40, 40, 120) : rect(16, 40, 44, 120)
      }],
      legends: []
   }});
   component.dndService = { getTransfer: () => ({ column: null }) };
   component.chartService = { drawRectangle: vi.fn() };
   component.dropRegionCanvas = { nativeElement: { getContext: () => ({}) } };
   component.isY2Supported = () => true;
   component.getDropRegionColors = () => null;
   component.initDropRegions();
   return component;
}

function dropAt(component: any, x: number, y: number): { type: number, box: any } {
   component.drawDropRegion(x, y);
   const calls = component.chartService.drawRectangle.mock.calls;
   return { type: component.dropType, box: calls.length ? calls[calls.length - 1][1] : null };
}

describe("chart area drop regions with a title row above the plot", () => {
   it("dropping on the title row or on the axis column is a y drop", () => {
      const area = areaWith(true);

      const onTitle = dropAt(area, 50, 25);
      expect(onTitle.type).toBe(ChartConstants.DROP_REGION_Y);
      expect(onTitle.box).toMatchObject({ x: 20, y: 18, width: 80, height: 18 });

      expect(dropAt(area, 30, 100).type).toBe(ChartConstants.DROP_REGION_Y);
   });

   it("the top left of the plot, right of the axis column, stays a plot drop", () => {
      const area = areaWith(true);

      // below the row and right of the axis column: the union of title and axis would cover it
      expect(dropAt(area, 90, 45).type).toBe(ChartConstants.DROP_REGION_PLOT);
      expect(dropAt(area, 200, 100).type).toBe(ChartConstants.DROP_REGION_PLOT);
   });

   it("the old strip model is unchanged", () => {
      const area = areaWith(false);

      expect(dropAt(area, 8, 100).type).toBe(ChartConstants.DROP_REGION_Y);
      expect(dropAt(area, 30, 100).type).toBe(ChartConstants.DROP_REGION_Y);
      expect(dropAt(area, 120, 100).type).toBe(ChartConstants.DROP_REGION_PLOT);
   });
});
