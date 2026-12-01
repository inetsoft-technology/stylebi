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
 * ChartAxisArea — where the tiles of an axis land.
 *
 * On a modern chart (model.vizModern) the server paints the first row of bottom x axis tiles one
 * row taller at the top, so the axis line on the plot's last row stays in the axis tile while every
 * tile maps a graph point to the same page y. The area therefore shows one row above its layout
 * bounds for that axis, and places the first tile row there. Its canvas, later tile rows and sort
 * icon keep their page positions, and other axes are unchanged. A classic chart's plot tile paints
 * that line, so its bottom axis tiles keep the layout bounds.
 *
 * These tests render the real template and read the inline positions the bindings write.
 */

import { render } from "@testing-library/angular";
import { Subject } from "rxjs";
import { ChartAxisArea } from "./chart-axis-area.component";
import { ChartService } from "../services/chart.service";
import { DebounceService } from "../../widget/services/debounce.service";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { Axis } from "../model/axis";
import { Rectangle } from "../../common/data/rectangle";
import { makeAxis, makeModel } from "./chart-axis-area.component.test-helpers";

const BOTTOM = new Rectangle(40, 120, 400, 30);
const LEFT = new Rectangle(0, 10, 40, 110);

async function renderAxis(axis: Axis, vizModern: boolean = true) {
   const result = await render(ChartAxisArea, {
      providers: [
         { provide: ChartService, useValue: { clearCanvas: vi.fn(), drawRectangle: vi.fn() } },
         { provide: DebounceService, useValue: { debounce: vi.fn() } },
         { provide: ContextProvider, useValue: { vsWizard: false, vsWizardPreview: false } },
         {
            provide: ScaleService,
            useValue: { getScale: () => new Subject<number>(), getCurrentScale: () => 1 }
         },
      ],
      componentInputs: {
         model: makeModel(vizModern ? { vizModern: true } as any : {}),
         chartObject: axis,
         onTitle: true,
      },
   });

   const container = result.container as HTMLElement;
   const area = container.querySelector(".chart-axis-area") as HTMLElement;
   const scroll = container.querySelector(".chart-axis-area-scroll-container") as HTMLElement;
   const tiles = Array.from(container.querySelectorAll<HTMLElement>(".chart-axis-area__tile"));
   const canvas = container.querySelector("canvas") as HTMLElement;
   const icon = container.querySelector(".axis__sort-icon") as HTMLElement;

   return { comp: result.fixture.componentInstance, area, scroll, tiles, canvas, icon };
}

function px(el: HTMLElement, prop: "top" | "height"): number {
   return parseFloat(el.style[prop]);
}

// page y of an element inside the scroll container, relative to the chart container
function pageTop(area: HTMLElement, scroll: HTMLElement, el: HTMLElement): number {
   return px(area, "top") + px(scroll, "top") + px(el, "top");
}

function tile(row: number, y: number, height: number) {
   return { row, col: 0, bounds: new Rectangle(0, y, 400, height) };
}

describe("ChartAxisArea — tile frame", () => {
   it("a bottom x axis area shows the row above its bounds, and its first tile starts there", async () => {
      const { area, scroll, tiles } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 30)],
      }));

      expect(px(area, "top")).toBe(BOTTOM.y - 1);
      expect(px(area, "height")).toBe(BOTTOM.height + 2);
      expect(pageTop(area, scroll, tiles[0])).toBe(BOTTOM.y - 1);
   });

   it("the bottom axis canvas keeps its page position", async () => {
      const { area, scroll, canvas } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 30)],
      }));

      expect(pageTop(area, scroll, canvas)).toBe(BOTTOM.y);
      expect(px(canvas, "height")).toBe(BOTTOM.height);
   });

   it("later bottom tile rows keep their page position", async () => {
      const { area, scroll, tiles } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 1024), tile(1, 1024, 30)],
      }));

      expect(pageTop(area, scroll, tiles[0])).toBe(BOTTOM.y - 1);
      expect(pageTop(area, scroll, tiles[1])).toBe(BOTTOM.y + 1024);
   });

   it("the bottom axis sort icon keeps its page position", async () => {
      const { comp, area, icon } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 30)],
      }));

      expect(icon).not.toBeNull();
      expect(px(area, "top") + px(icon, "top")).toBe(BOTTOM.y + comp.getSortIconTop());
   });

   it("a y axis area keeps its bounds and tiles", async () => {
      const { area, scroll, tiles, canvas } = await renderAxis(makeAxis({
         areaName: "left_y_axis", axisType: "y", layoutBounds: LEFT, bounds: LEFT,
         tiles: [{ row: 0, col: 0, bounds: new Rectangle(0, 0, 40, 110) }],
      }));

      expect(px(area, "top")).toBe(LEFT.y);
      expect(px(area, "height")).toBe(LEFT.height + 1);
      expect(pageTop(area, scroll, tiles[0])).toBe(LEFT.y);
      expect(pageTop(area, scroll, canvas)).toBe(LEFT.y);
   });

   it("a top x axis area keeps its bounds and tiles", async () => {
      const top = new Rectangle(40, 0, 400, 20);
      const { area, scroll, tiles } = await renderAxis(makeAxis({
         areaName: "top_x_axis", axisType: "x", layoutBounds: top, bounds: top,
         tiles: [tile(0, 0, 20)],
      }));

      expect(px(area, "top")).toBe(top.y);
      expect(px(area, "height")).toBe(top.height + 1);
      expect(pageTop(area, scroll, tiles[0])).toBe(top.y);
   });

   it("a classic bottom x axis area keeps its bounds and tiles", async () => {
      const { comp, area, scroll, tiles, canvas } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 1024), tile(1, 1024, 30)],
      }), false);

      expect(comp.topBleed).toBe(0);
      expect(px(area, "top")).toBe(BOTTOM.y);
      expect(px(area, "height")).toBe(BOTTOM.height + 1);
      expect(pageTop(area, scroll, tiles[0])).toBe(BOTTOM.y);
      expect(pageTop(area, scroll, tiles[1])).toBe(BOTTOM.y + 1024);
      expect(pageTop(area, scroll, canvas)).toBe(BOTTOM.y);
   });

   it("the classic bottom axis sort icon keeps its page position", async () => {
      const { comp, area, icon } = await renderAxis(makeAxis({
         areaName: "bottom_x_axis", axisType: "x", layoutBounds: BOTTOM, bounds: BOTTOM,
         tiles: [tile(0, 0, 30)],
      }), false);

      expect(icon).not.toBeNull();
      expect(px(area, "top") + px(icon, "top")).toBe(BOTTOM.y + comp.getSortIconTop());
   });
});
