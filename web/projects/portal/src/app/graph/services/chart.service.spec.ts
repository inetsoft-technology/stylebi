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
import { waitForAsync } from "@angular/core/testing";
import { ChartAggregateRef } from "../../binding/data/chart/chart-aggregate-ref";
import { Axis } from "../model/axis";
import { ChartModel } from "../model/chart-model";
import { ChartTool } from "../model/chart-tool";
import { LegendOption } from "../model/legend-option";
import { Rectangle } from "../../common/data/rectangle";
import { ChartService } from "./chart.service";

export class TestChartService extends ChartService {
   TestChartService() {
   }

   refreshTextFormatPane(model: ChartModel, aggr: ChartAggregateRef, client: any) {
   }
}

describe("Chart service test", () => {
   let createMockChartModel: () => ChartModel = () => {
      return {
         chartType: 0,
         multiStyles: false,
         maxMode: false,
         showValues: false,
         brushed: false,
         zoomed: false,
         hasFlyovers: false,
         flyOnClick: false,
         dataTipOnClick: false,
         axes: [],
         facets: [],
         legends: [],
         plot: null,
         titles: [],
         stringDictionary: [],
         regionMetaDictionary: [{colIdx: 0}],
         genTime: null,
         axisHidden: false,
         titleHidden: false,
         legendHidden: false,
         legendOption: LegendOption.RIGHT,
         chartSelection: {
            chartObject: <Axis> {
               areaName: null,
               bounds: null,
               layoutBounds: null,
               tiles: null,
               regions: null,
               secondary: true
            },
            regions: [{
               segTypes: null,
               pts: null,
               centroid: null,
               index: -1,
               tipIdx: -1,
               metaIdx: -1,
               rowIdx: -1,
               valIdx: -1,
               hyperlinks: null,
               noselect: false,
               grouped: false,
               boundaryIdx: -1,
               vertical: false,
            }]
         },
         legendsBounds: null,
         contentBounds: null,
         titleLane: false,
         titleLaneHeight: 0,
         enableAdhoc: false,
         clearCanvasSubject: null,
         wordCloud: false
      };
   };

   let chartService: TestChartService;

   beforeEach(waitForAsync(() => {
      chartService = new TestChartService();
   }));

   // Bug #10792, #9838 find axis column name by the select measure label
   // or dimension label.
   it("should find the axis column name by index of the selected region", waitForAsync(() => {
      let chartModel = createMockChartModel();
      chartModel.stringDictionary = ["AxisColumnName"];
      chartModel.regionMetaDictionary = [{meaIdx: 0}];
      chartModel.chartSelection.regions[0].metaIdx = 0;
      expect(ChartTool.getSelectedAxisColumnName(chartModel)).toBe("AxisColumnName");

      chartModel.regionMetaDictionary = [{dimIdx: 0}];
      expect(ChartTool.getSelectedAxisColumnName(chartModel)).toBe("AxisColumnName");

      chartModel.regionMetaDictionary = [{dimIdx: -1, axisFldIdx: 0}];
      expect(ChartTool.getSelectedAxisColumnName(chartModel)).toBe("AxisColumnName");
   }));

   // drawRegions leaves a scale+translate on the context; clearCanvas must reset
   // it before clearRect, otherwise a strip along the right/bottom edges is missed.
   it("resets the transform before clearing the canvas", () => {
      const calls: string[] = [];
      const setTransformArgs: number[][] = [];
      const context: any = {
         canvas: { width: 200, height: 100 },
         save: () => calls.push("save"),
         setTransform: (...args: number[]) => {
            calls.push("setTransform");
            setTransformArgs.push(args);
         },
         clearRect: () => calls.push("clearRect"),
         restore: () => calls.push("restore"),
      };

      chartService.clearCanvas(context);

      expect(calls).toEqual(["save", "setTransform", "clearRect", "restore"]);
      expect(setTransformArgs[0]).toEqual([1, 0, 0, 1, 0, 0]);
   });
});

describe("Chart service drop region", () => {
   const box = new Rectangle(10, 20, 100, 50);

   function recorder(): { context: CanvasRenderingContext2D, calls: any[] } {
      const calls: any[] = [];
      const state: any = { lineWidth: 0, strokeStyle: "" };
      const context: any = {
         canvas: { width: 300, height: 200 },
         save: () => calls.push(["save"]),
         restore: () => calls.push(["restore"]),
         setTransform: () => calls.push(["setTransform"]),
         clearRect: () => calls.push(["clearRect"]),
         beginPath: () => calls.push(["beginPath"]),
         closePath: () => calls.push(["closePath"]),
         strokeRect: (...a: number[]) =>
            calls.push(["strokeRect", state.lineWidth, state.strokeStyle, ...a]),
         stroke: () => calls.push(["stroke", state.lineWidth, state.strokeStyle]),
      };
      Object.defineProperty(context, "lineWidth", { get: () => state.lineWidth, set: (v) => state.lineWidth = v });
      Object.defineProperty(context, "strokeStyle", { get: () => state.strokeStyle, set: (v) => state.strokeStyle = v });
      return { context, calls };
   }

   it("colorsDrawHaloThenStroke", () => {
      const { context, calls } = recorder();
      new ChartService().drawRectangle(context, box, { stroke: "#123C44", halo: "#FFFFFF" });
      expect(calls.filter(c => c[0] === "strokeRect"), "halo then stroke on the same rectangle").toEqual([
         ["strokeRect", 4, "#FFFFFF", 11, 21, 100, 50],
         ["strokeRect", 2, "#123C44", 11, 21, 100, 50],
      ]);

      const plain = recorder();
      new ChartService().drawRectangle(plain.context, box);
      expect(plain.calls.filter(c => c[0] === "strokeRect"), "no colours: today's single 2px #66DD66 stroke")
         .toEqual([["strokeRect", 2, "#66DD66", 11, 21, 100, 50]]);
      expect(plain.calls.map(c => c[0]).slice(-3)).toEqual(["strokeRect", "closePath", "stroke"]);
   });
});
