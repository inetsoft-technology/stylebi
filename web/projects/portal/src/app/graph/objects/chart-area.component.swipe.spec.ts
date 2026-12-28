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
import { Rectangle } from "../../common/data/rectangle";
import { createComponent, makeModel, makePlot } from "./chart-area.component.test-helpers";

describe("ChartArea one finger swipe on a phone", () => {
   const setup = (selected: boolean) => {
      const plot = makePlot({bounds: new Rectangle(0, 0, 500, 100)} as any);
      const {comp} = createComponent({model: makeModel({plot})});
      comp.mobileDevice = true;
      comp.plotRegion = new Rectangle(0, 0, 200, 100);
      (comp as any)._selected = selected;

      return comp;
   };

   const touch = (x: number, y: number) =>
      ({touches: [{pageX: x, pageY: y}], preventDefault: vi.fn(), stopPropagation: vi.fn()}) as any;

   const swipe = (comp: any, dx: number, dy: number) => {
      comp.touchStart(touch(300, 300));
      const move = touch(300 + dx, 300 + dy);
      comp.touchMove(move);

      return move;
   };

   it("scrolls a selected chart that has more to show, within its ends", () => {
      const comp = setup(true);

      expect(swipe(comp, -120, 0).preventDefault).toHaveBeenCalled();
      expect(comp.scrollLeft).toBe(120);
      swipe(comp, -900, 0);
      expect(comp.scrollLeft).toBe(300);
   });

   it("shows the position along the direction that scrolls, on a phone only", () => {
      const comp = setup(true);
      comp.scrollLeft = 150;

      expect(comp.swipePosition.x).toEqual({start: 30, size: 40});
      expect(comp.swipePosition.y).toBeNull();

      comp.mobileDevice = false;
      expect(comp.swipePosition.x).toBeNull();
   });

   it("leaves a legend and a selection box drag alone", () => {
      const comp = setup(true);
      // the classes the template gives a legend, and the empty layer behind the legends
      const host = document.createElement("div");
      host.innerHTML = '<div class="chart-legends-container"></div>' +
         '<div class="chart-legend-container"><span></span></div>';
      const onLegend = touch(300, 300);
      onLegend.target = host.querySelector("span");
      comp.touchStart(onLegend);
      comp.touchMove(touch(180, 300));
      expect(comp.scrollLeft).toBe(0);

      comp.chartPlotArea = {selectionBoxWithTouch: true} as any;
      expect(swipe(comp, -120, 0).preventDefault).not.toHaveBeenCalled();
   });

   it("leaves the page to scroll where the chart has nothing to show, or is not selected", () => {
      const comp = setup(true);

      expect(swipe(comp, 0, -120).preventDefault).not.toHaveBeenCalled();
      expect(swipe(setup(false), -120, 0).preventDefault).not.toHaveBeenCalled();
   });
});
