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

/**
 * ChartPlotArea - pointer over links with hyperlink.indicator off in the modern look
 * (Bug #83490, criteria 8e/8f/11).
 *
 * With the indicator off none of the three pointer sources (a script link in `links`, a region
 * hyperlink, the link of an empty plot) sets the cursor, but a click on the link still opens it:
 * the click no longer reads the cursor only. The classic look and a model without the flag keep
 * the pointer.
 */

import { ChartTool } from "../model/chart-tool";
import { createComponent, makeModel } from "./chart-plot-area.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

function moveEvent(): any {
   return { button: 0, offsetX: 0, offsetY: 0 };
}

function boxEvent(): any {
   return { box: { x: 0, y: 0, width: 0, height: 0 }, ctrlKey: false, metaKey: false };
}

type Source = "hyperlink" | "links" | "emptyPlot";

/** A plot area with the pointer over the given link source. */
function overLink(source: Source, modelOver: any) {
   const s = createComponent({ model: makeModel(modelOver) });
   const comp: any = s.comp;
   comp.viewerMode = true;

   if(source === "hyperlink") {
      comp.chartObject.regions = [{ hyperlinks: [{ name: "l1" }], rowIdx: 1 }];
      vi.spyOn(ChartTool, "getTreeRegions").mockReturnValue([0]);
   }
   else if(source === "links") {
      comp.chartObject.regions = [{ hyperlinks: null, rowIdx: 5 }];
      vi.spyOn(ChartTool, "getTreeRegions").mockReturnValue([0]);
      vi.spyOn(ChartTool, "colIdx").mockReturnValue(3);
      comp.links = ["a/-1/-1"];
   }
   else {
      vi.spyOn(ChartTool, "getTreeRegions").mockReturnValue([]);
      comp.hasEmptyPlotLinkModel = true;
   }

   return comp;
}

const SOURCES: Source[] = ["links", "hyperlink", "emptyPlot"];

describe("ChartPlotArea - link pointer with the hyperlink indicator", () => {
   for(const source of SOURCES) {
      it(`[8e] shows no pointer over a ${source} link in the modern look with the indicator off`, () => {
         const comp = overLink(source, { vizModern: true, hyperlinkIndicator: false });

         comp.onMove(moveEvent());

         expect(comp.hostCursor).toBe("inherit");
      });

      it(`[8f] a click on a ${source} link in the modern look with the indicator off still opens it`, () => {
         const comp = overLink(source, { vizModern: true, hyperlinkIndicator: false });
         const emitted: any[] = [];
         comp.showHyperlink.subscribe((v: any) => emitted.push(v));

         comp.onMove(moveEvent());
         comp.onSelectionBox(boxEvent());

         expect(emitted).toHaveLength(1);
      });

      it(`[11] keeps the pointer over a ${source} link with the indicator on`, () => {
         const comp = overLink(source, { vizModern: true, hyperlinkIndicator: true });
         comp.onMove(moveEvent());
         expect(comp.hostCursor).toBe("pointer");
      });

      it(`[11, D3] keeps the pointer over a ${source} link when the model has no hyperlinkIndicator`, () => {
         const comp = overLink(source, { vizModern: true });
         comp.onMove(moveEvent());
         expect(comp.hostCursor).toBe("pointer");
      });

      it(`[11] keeps the pointer over a ${source} link in the classic look even with the indicator off`, () => {
         const comp = overLink(source, { vizModern: false, hyperlinkIndicator: false });
         comp.onMove(moveEvent());
         expect(comp.hostCursor).toBe("pointer");
      });
   }

   it("[8f] a click is not a link click once the pointer has moved off the link", () => {
      const comp = overLink("links", { vizModern: true, hyperlinkIndicator: false });
      const emitted: any[] = [];
      comp.showHyperlink.subscribe((v: any) => emitted.push(v));
      comp.onMove(moveEvent());

      comp.links = [];
      comp.onMove(moveEvent());
      comp.onSelectionBox(boxEvent());

      expect(emitted).toHaveLength(0);
   });

   it("[8f] Alt still keeps a link click from opening with the cursor off", () => {
      const comp = overLink("links", { vizModern: true, hyperlinkIndicator: false });
      const emitted: any[] = [];
      comp.showHyperlink.subscribe((v: any) => emitted.push(v));
      comp.onMove(moveEvent());
      comp.altDown = true;

      comp.onSelectionBox(boxEvent());

      expect(emitted).toHaveLength(0);
   });
});
