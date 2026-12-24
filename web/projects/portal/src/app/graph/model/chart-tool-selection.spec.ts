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
import { ChartAreaName } from "./chart-area-name";
import { ChartTool } from "./chart-tool";

describe("ChartTool.isChromeArea", () => {
   const CHROME: ChartAreaName[] = [
      "bottom_x_axis", "top_x_axis", "left_y_axis", "right_y_axis",
      "legend_content", "legend_title", "x_title", "x2_title", "y_title", "y2_title"
   ];

   it("classifies all ten chrome areas as chrome", () => {
      for(const area of CHROME) {
         expect(ChartTool.isChromeArea(area)).toBe(true);
      }
   });

   it("classifies the plot area as data, not chrome", () => {
      expect(ChartTool.isChromeArea("plot_area")).toBe(false);
   });

   it("treats an unknown or absent area as data, so an un-migrated caller keeps its fill", () => {
      expect(ChartTool.isChromeArea(null)).toBe(false);
      expect(ChartTool.isChromeArea(undefined)).toBe(false);
   });
});

// records draw calls rather than pixels, which is what the assertions are about. the canvas
// itself is a real element because drawRegions reads its computed style.
function fakeContext(canvas: HTMLCanvasElement = document.createElement("canvas")): any {
   const calls: string[] = [];
   // the stroke style and dash in force at each stroke() call
   const strokes: {style: string, dash: number[]}[] = [];
   // the [x, y, w, h] of each rect() call
   const rects: number[][] = [];
   let strokeStyle = "";
   let dash: number[] = [];
   canvas.getBoundingClientRect = () => ({width: 100, height: 100} as DOMRect);

   return {
      calls,
      strokes,
      rects,
      canvas,
      beginPath: () => calls.push("beginPath"),
      moveTo: () => {}, lineTo: () => {}, closePath: () => {},
      setTransform: () => {}, transform: () => {}, save: () => {}, restore: () => {},
      scale: () => {}, translate: () => {}, clearRect: () => {}, clip: () => {},
      quadraticCurveTo: () => {}, bezierCurveTo: () => {}, arc: () => {}, arcTo: () => {},
      ellipse: () => {}, rect: (x: number, y: number, w: number, h: number) => rects.push([x, y, w, h]),
      setLineDash: (segments: number[]) => dash = [...segments],
      fill: () => calls.push("fill"),
      stroke: () => {
         calls.push("stroke");
         strokes.push({style: strokeStyle, dash});
      },
      set fillStyle(v: string) {},
      set strokeStyle(v: string) { strokeStyle = v; },
      get strokeStyle(): string { return strokeStyle; },
      set lineWidth(v: number) {}
   };
}

const region: any = {
   index: 0, valIdx: 0, segTypes: [[1, 2]], pts: [[[[0, 0], [10, 0], [10, 10], [0, 10]]]]
};

describe("drawRegions chrome/data fill split", () => {
   it("strokes without filling for a chrome area", () => {
      const ctx = fakeContext();
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "left_y_axis", true);
      expect(ctx.calls).toContain("stroke");
      expect(ctx.calls).not.toContain("fill");
   });

   it("strokes without filling for the plot area in a modern assembly", () => {
      const ctx = fakeContext();
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "plot_area", true);
      expect(ctx.calls).not.toContain("fill");
      expect(ctx.calls).toContain("stroke");
   });

   it("fills and strokes for the plot area when the gate is off", () => {
      const ctx = fakeContext();
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "plot_area", false);
      expect(ctx.calls).toContain("fill");
      expect(ctx.calls).toContain("stroke");
   });

   it("outlines a curved (pie) region without filling it in a modern assembly", () => {
      const ctx = fakeContext();
      const pie: any = {
         index: 0, valIdx: 0, centroid: {x: 5, y: 5}, segTypes: [[0, 3, 4]],
         pts: [[[[0, 0], [5, 0, 10, 5, 10, 10], []]]]
      };
      ChartTool.drawRegions(ctx, [pie], 0, 0, 1, undefined, undefined, false, "plot_area", true);
      expect(ctx.calls).not.toContain("fill");
      // the halo and the outline
      expect(ctx.calls.filter(c => c == "stroke").length).toBe(2);
   });

   it("keeps the fill for a chrome area when the gate is off", () => {
      const ctx = fakeContext();
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "left_y_axis", false);
      expect(ctx.calls).toContain("fill");
   });
});

describe("drawRegions chrome selection outline", () => {
   // a token value no default resolves to, so only a read of the token can produce it
   const TOKEN = "#123456";
   let host: HTMLElement;

   // a canvas inside an assembly wrapper that defines the selection-border token
   function tokenCanvas(): HTMLCanvasElement {
      host = document.createElement("div");
      host.style.setProperty("--inet-viz-assembly-outline", TOKEN);
      const canvas = document.createElement("canvas");
      host.appendChild(canvas);
      document.body.appendChild(host);
      return canvas;
   }

   afterEach(() => host?.remove());

   it("draws a chrome area solid in the selection-border token, with no halo", () => {
      const ctx = fakeContext(tokenCanvas());
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "legend_content", true);
      expect(ctx.strokes).toEqual([{style: TOKEN, dash: []}]);
   });

   it("draws a data selection as a halo under an outline in the selection-border token", () => {
      const ctx = fakeContext(tokenCanvas());
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "plot_area", true);
      expect(ctx.strokes.length).toBe(2);
      expect(ctx.strokes.map(st => st.dash)).toEqual([[], []]);
      // the halo goes first and is not the outline colour; the outline is on top
      expect(ctx.strokes[0].style).not.toBe(TOKEN);
      expect(ctx.strokes[1].style).toBe(TOKEN);
   });

   it("takes the halo colour from the halo token, and falls back to white without it", () => {
      const withToken = fakeContext(tokenCanvas());
      withToken.canvas.parentElement.style.setProperty("--inet-viz-selection-halo", "#252428");
      ChartTool.drawRegions(withToken, [region], 0, 0, 1, undefined, undefined, false, "plot_area", true);
      expect(withToken.strokes[0].style).toBe("#252428");

      const without = fakeContext(tokenCanvas());
      ChartTool.drawRegions(without, [region], 0, 0, 1, undefined, undefined, false, "plot_area", true);
      expect(without.strokes[0].style).toBe("#ffffff");
   });

   it("keeps the legacy data selection, one stroke, off the token when the gate is off", () => {
      const ctx = fakeContext(tokenCanvas());
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "plot_area", false);
      expect(ctx.strokes.length).toBe(1);
      expect(ctx.strokes[0].style).not.toBe(TOKEN);
   });

   it("keeps a chrome area solid when the gate is off", () => {
      const ctx = fakeContext(tokenCanvas());
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "legend_content", false);
      expect(ctx.strokes.length).toBe(1);
      expect(ctx.strokes[0].dash).toEqual([]);
      expect(ctx.strokes[0].style).not.toBe(TOKEN);
   });

   it("keeps the canvas stroke colour when no selection-border token resolves", () => {
      const ctx = fakeContext();
      ChartTool.drawRegions(ctx, [region], 0, 0, 1, undefined, undefined, false, "legend_content", true);
      // no stylesheet is loaded, so the canvas rule's colour is drawRegions' own default
      expect(ctx.strokes).toEqual([{style: "#dc581e", dash: []}]);
   });
});

describe("getSelectedString on the plot area", () => {
   // strings: 0 measure, 1 Site, 2 Site 01, 3 Area, 4 A001
   const model: any = {
      stringDictionary: ["Min(Start)", "Site", "Site 01", "Area", "A001"],
      regionMetaDictionary: [{meaIdx: 0, dimIdx: -1, colIdx: 3, areaType: "vo"}]
   };
   const plot: any = {areaName: "plot_area"};

   function selected(...regions: any[]): string {
      return ChartTool.getSelectedString(model, {chartObject: plot, regions} as any);
   }

   it("selects a Gantt summary bar, which has no row, by its group's dimension values", () => {
      expect(selected({rowIdx: -1, metaIdx: 0, parentVals: [1, 2, 3, 4]}))
         .toBe("Site^VALUE:Site 01^AND^Area^VALUE:A001");
   });

   it("selects any summary bar by its group, whatever its own negative row", () => {
      expect(selected({rowIdx: -3, metaIdx: 0, parentVals: [1, 2, 3, 4]}))
         .toBe("Site^VALUE:Site 01^AND^Area^VALUE:A001");
      expect(selected({rowIdx: -2, metaIdx: 0, parentVals: [1, 2]},
                      {rowIdx: -3, metaIdx: 0, parentVals: [1, 2, 3, 4]}))
         .toBe("Site^VALUE:Site 01``Site^VALUE:Site 01^AND^Area^VALUE:A001");
   });

   it("tells a summary bar's region from a data row's and an axis label's", () => {
      const axisModel: any = {
         stringDictionary: model.stringDictionary,
         regionMetaDictionary: [{meaIdx: -1, dimIdx: 3, colIdx: -1, areaType: "axis"}]
      };

      expect(ChartTool.isGroupValueRegion(model, {rowIdx: -3, metaIdx: 0, parentVals: [1, 2]} as any))
         .toBe(true);
      expect(ChartTool.isGroupValueRegion(model, {rowIdx: 5, metaIdx: 0, parentVals: [1, 2]} as any))
         .toBe(false);
      expect(ChartTool.isGroupValueRegion(model, {rowIdx: -1, metaIdx: 0} as any)).toBe(false);
      expect(ChartTool.isGroupValueRegion(axisModel,
                                          {rowIdx: -1, metaIdx: 0, parentVals: [1, 2]} as any))
         .toBe(false);
   });

   it("selects a bar with a row by its row, as before", () => {
      expect(selected({rowIdx: 5, metaIdx: 0})).toBe("Min(Start)^INDEX:5");
   });

   it("selects nothing for a region with neither a row nor group values, as before", () => {
      expect(selected({rowIdx: -1, metaIdx: 0})).toBe("");
   });

   it("a click on a link region builds no selection string", () => {
      // a Gantt link arrow: its own negative row, never selectable, no group values
      const link = {rowIdx: -1000256, metaIdx: 0, noselect: true};

      expect(selected(link)).toBe("");
      expect(selected(link, {rowIdx: 5, metaIdx: 0})).toBe("Min(Start)^INDEX:5");
      expect(selected({rowIdx: 5, metaIdx: 0, noselect: true})).toBe("");
      expect(selected(link)).not.toContain("INDEX:");
      expect(selected(link)).not.toContain("VALUE:");
   });

   it("tells a link region from a summary bar's, a data row's and an axis label's", () => {
      const axisModel: any = {
         stringDictionary: model.stringDictionary,
         regionMetaDictionary: [{meaIdx: -1, dimIdx: 3, colIdx: -1, areaType: "axis"}]
      };
      const link: any = {rowIdx: -1000256, metaIdx: 0, noselect: true};

      expect(ChartTool.isLinkRegion(model, link)).toBe(true);
      expect(ChartTool.isGroupValueRegion(model, link)).toBe(false);
      // a summary bar, a bar and a plain region are not link regions
      expect(ChartTool.isLinkRegion(model, {rowIdx: -3, metaIdx: 0, parentVals: [1, 2]} as any))
         .toBe(false);
      expect(ChartTool.isLinkRegion(model, {rowIdx: 5, metaIdx: 0} as any)).toBe(false);
      expect(ChartTool.isLinkRegion(model, {rowIdx: -1, metaIdx: 0} as any)).toBe(false);
      expect(ChartTool.isLinkRegion(axisModel, link)).toBe(false);
      expect(ChartTool.isLinkRegion(model, null)).toBe(false);
   });
});

// the 2px stroke is centred on the rect's edges, so an edge on the canvas edge loses its outer half
describe("drawRegions chrome selection on the canvas edge", () => {
   function rectRegion(x: number, y: number, w: number, h: number): any {
      return {index: 0, valIdx: 0, segTypes: [[ChartTool.RECT]], pts: [[[[x, y], [w, h]]]]};
   }

   let host: HTMLElement;

   afterEach(() => host?.remove());

   function sizedContext(width: number, height: number): any {
      const ctx = fakeContext();
      ctx.canvas.getBoundingClientRect = () =>
         ({left: 0, top: 0, right: width, bottom: height, width, height} as DOMRect);
      return ctx;
   }

   // drawRegions reads window.devicePixelRatio
   function withDevicePixelRatio(dpr: number, draw: () => void): void {
      const own = Object.getOwnPropertyDescriptor(window, "devicePixelRatio");
      Object.defineProperty(window, "devicePixelRatio", {value: dpr, configurable: true});

      try {
         draw();
      }
      finally {
         if(own) {
            Object.defineProperty(window, "devicePixelRatio", own);
         }
         else {
            delete (window as any).devicePixelRatio;
         }
      }
   }

   // a canvas in a clipping host that shows only its rows from top down, as legend content does
   function hostedContext(width: number, height: number, top: number): any {
      const ctx = sizedContext(width, height);
      host = document.createElement("div");
      host.style.overflow = "hidden";
      host.getBoundingClientRect = () =>
         ({left: 0, top, right: width, bottom: height, width, height: height - top} as DOMRect);
      host.appendChild(ctx.canvas);
      document.body.appendChild(host);
      return ctx;
   }

   it("keeps every edge of a legend title selection whole on its canvas", () => {
      // the title region fills its canvas, whose width is the region's truncated to whole px
      const ctx = sizedContext(406, 18);
      ChartTool.drawRegions(ctx, [rectRegion(0, 0, 406.775, 17)], 0, 0, 1,
         undefined, undefined, false, "legend_title", true);
      expect(ctx.rects).toEqual([[1, 1, 404, 16]]);
   });

   it("measures the canvas edge in region units under a viewsheet scale and offset", () => {
      // at scale 2 a 200x100 css canvas holds 100x50 region units, starting at the offset
      const ctx = sizedContext(200, 100);
      ChartTool.drawRegions(ctx, [rectRegion(2, 2, 100, 30)], 2, 2, 2,
         undefined, undefined, false, "legend_title", true);
      expect(ctx.rects).toEqual([[3, 3, 98, 29]]);
   });

   it("keeps the right edge on the canvas bitmap at a fractional device pixel ratio", () => {
      // 401 css px at 1.25 is 501.25 device px; the bitmap keeps 501, so it ends at 400.8
      const ctx = sizedContext(401, 18);
      withDevicePixelRatio(1.25, () => ChartTool.drawRegions(ctx, [rectRegion(0, 0, 401.8, 17)],
         0, 0, 1, undefined, undefined, false, "legend_title", true));
      const [x, y, w, h] = ctx.rects[0];

      expect(x).toBeCloseTo(1);
      expect(y).toBeCloseTo(1);
      expect(x + w).toBeCloseTo(399.8);
      expect(y + h).toBeCloseTo(16.6);
   });

   it("keeps every edge of a stacked scale's label column whole on its axis canvas", () => {
      // the lower of two scales on a 25x110 left axis, its column on three canvas edges
      const ctx = sizedContext(25, 110);
      ChartTool.drawRegions(ctx, [rectRegion(0, 56, 25, 54)], 0, 0, 1,
         undefined, undefined, false, "left_y_axis", true);
      expect(ctx.rects).toEqual([[1, 56, 23, 53]]);
   });

   it("leaves a chrome selection that already fits inside the canvas where it is", () => {
      const ctx = sizedContext(100, 100);
      ChartTool.drawRegions(ctx, [rectRegion(10, 5, 50, 8)], 0, 0, 1,
         undefined, undefined, false, "legend_content", true);
      expect(ctx.rects).toEqual([[10, 5, 50, 8]]);
   });

   it("keeps the top edge of a legend item whole under its host's clip", () => {
      // the content canvas starts at the legend origin; its host shows it from the content top
      const ctx = hostedContext(331, 39, 21);
      ChartTool.drawRegions(ctx, [rectRegion(2, 21, 80, 14)], 0, 0, 1,
         undefined, undefined, false, "legend_content", true);
      expect(ctx.rects).toEqual([[2, 22, 80, 13]]);
   });

   it("leaves a legend item scrolled under its host's top cut", () => {
      const ctx = hostedContext(331, 39, 21);
      ChartTool.drawRegions(ctx, [rectRegion(2, 15, 80, 14)], 0, 0, 1,
         undefined, undefined, false, "legend_content", true);
      expect(ctx.rects).toEqual([[2, 15, 80, 14]]);
   });

   it("leaves an edge that runs past the canvas cut", () => {
      const ctx = sizedContext(100, 100);
      ChartTool.drawRegions(ctx, [rectRegion(-10, 5, 50, 8)], 0, 0, 1,
         undefined, undefined, false, "legend_content", true);
      expect(ctx.rects).toEqual([[-10, 5, 50, 8]]);
   });

   it("leaves a chrome selection outside the canvas where it is", () => {
      const ctx = sizedContext(100, 100);
      ChartTool.drawRegions(ctx, [rectRegion(150, 10, 20, 5)], 0, 0, 1,
         undefined, undefined, false, "legend_content", true);
      expect(ctx.rects).toEqual([[150, 10, 20, 5]]);
   });

   it("keeps a legacy legend title selection where it was", () => {
      const ctx = sizedContext(406, 18);
      ChartTool.drawRegions(ctx, [rectRegion(0, 0, 406.775, 17)], 0, 0, 1,
         undefined, undefined, false, "legend_title", false);
      expect(ctx.rects).toEqual([[0, 0, 406.775, 17]]);
   });

   it("keeps a data selection on the canvas edge where it is", () => {
      const ctx = sizedContext(100, 100);
      ChartTool.drawRegions(ctx, [rectRegion(0, 0, 100, 100)], 0, 0, 1,
         undefined, undefined, false, "plot_area", true);
      expect(ctx.rects).toEqual([[0, 0, 100, 100]]);
   });
});
