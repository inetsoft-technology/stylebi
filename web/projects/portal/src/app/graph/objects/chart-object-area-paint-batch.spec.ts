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
import { TestBed } from "@angular/core/testing";
import { BehaviorSubject } from "rxjs";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { ChartService } from "../services/chart.service";
import { ChartLegendArea } from "./chart-legend-area.component";

// the selection paint of every chart area on a page is batched: canvases are measured first, then
// drawn, so one layout serves them all
describe("ChartObjectAreaBase paint batching", () => {
   const log: string[] = [];

   function makeArea(name: string, rect: any = {}): ChartLegendArea {
      const area = TestBed.runInInjectionContext(() => new ChartLegendArea(
         new ChartService(),
         <ScaleService> <unknown> { getScale: () => new BehaviorSubject(1) }));
      (<any> area)._objectCanvas = {
         nativeElement: {
            getBoundingClientRect: () => { log.push("measure " + name); return rect; }
         }
      };
      (<any> area).getSelectedRegionsToDraw = () => [];
      (<any> area).paintCanvas = (regions: any, r: any) => log.push("paint " + name);
      return area;
   }

   beforeEach(() => {
      log.length = 0;
      vi.useFakeTimers();
   });

   afterEach(() => {
      vi.runOnlyPendingTimers();
      vi.useRealTimers();
   });

   it("measures every canvas before painting any", () => {
      const a = makeArea("a");
      const b = makeArea("b");
      (<any> a).drawSelectedRegions();
      (<any> b).drawSelectedRegions();
      vi.runAllTimers();
      expect(log).toEqual(["measure a", "measure b", "paint a", "paint b"]);
   });

   it("paints an area once for repeated requests", () => {
      const a = makeArea("a");
      (<any> a).drawSelectedRegions();
      (<any> a).drawSelectedRegions();
      vi.runAllTimers();
      expect(log.filter(l => l == "paint a").length).toBe(1);
   });

   it("keeps painting the others when one area fails", () => {
      const a = makeArea("a");
      const b = makeArea("b");
      (<any> a).paintCanvas = () => { throw new Error("boom"); };
      (<any> a).drawSelectedRegions();
      (<any> b).drawSelectedRegions();
      expect(() => vi.runAllTimers()).toThrow("boom");
      expect(log).toContain("paint b");
   });

   it("does not paint an area destroyed while waiting", () => {
      const a = makeArea("a");
      (<any> a).drawSelectedRegions();
      a.ngOnDestroy();
      vi.runAllTimers();
      expect(log).toEqual([]);
   });

   it("skips an area whose canvas is gone", () => {
      const a = makeArea("a");
      (<any> a).drawSelectedRegions();
      (<any> a)._objectCanvas = null;
      vi.runAllTimers();
      expect(log).toEqual([]);
   });
});
