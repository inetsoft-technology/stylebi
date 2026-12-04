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
 * Bug #82566: the tooltip of a point of a chart with too many points is requested from the
 * server when the pointer rests on the point (ChartArea.tooltipLoader).
 */

import { Observable, of, Subject, throwError } from "rxjs";
import { Tool } from "../../../../../shared/util/tool";
import { ChartRegion } from "../model/chart-region";
import { ChartArea } from "./chart-area.component";
import { createComponent, makeRegion } from "./chart-area.component.test-helpers";

beforeEach(() => vi.useFakeTimers());
afterEach(() => {
   vi.clearAllTimers();
   vi.useRealTimers();
});

function lazyRegion(key: number, overrides: Partial<ChartRegion> = {}): ChartRegion {
   return makeRegion({ tipIdx: -1, tipKey: key, ...overrides });
}

function tip(region: ChartRegion) {
   return { tipIndex: -1, region };
}

function wait(): void {
   vi.advanceTimersByTime(ChartArea.LAZY_TIP_DELAY);
}

describe("ChartArea — tooltip requested on demand", () => {
   it("should request the tooltip after the delay and show it as the dictionary tooltip is shown", () => {
      const { comp, changeDetectorRef } = createComponent();
      const text = "amount:&nbsp;1\r\nprice:&nbsp;2";
      const loader = vi.fn(() => of(text));
      comp.tooltipLoader = loader;
      const region = lazyRegion(7);

      comp.showTooltip(tip(region));
      expect(loader).not.toHaveBeenCalled();
      expect(comp.tooltipString).toBeNull();

      wait();

      expect(loader).toHaveBeenCalledTimes(1);
      expect(loader).toHaveBeenCalledWith(region);
      expect(comp.tooltipString).toBe(Tool.unescapeHTML(text));
      expect(changeDetectorRef.detectChanges).toHaveBeenCalled();
   });

   it("should append the ctrl-select hint when a single hyperlink is present (desktop only)", () => {
      const { comp } = createComponent();
      (comp as any).mobileDevice = false;
      comp.tooltipLoader = () => of("Tooltip A");

      comp.showTooltip(tip(lazyRegion(1, { hyperlinks: [{ name: "link1" } as any] })));
      wait();

      expect(comp.tooltipString).toContain("Tooltip A");
      expect(comp.tooltipString).not.toBe("Tooltip A");
   });

   it("should not request again while the pointer stays on the same point", () => {
      const { comp } = createComponent();
      const loader = vi.fn(() => of("Tooltip A"));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(5)));
      comp.showTooltip(tip(lazyRegion(5)));
      wait();
      comp.showTooltip(tip(lazyRegion(5)));
      wait();

      expect(loader).toHaveBeenCalledTimes(1);
      expect(comp.tooltipString).toBe("Tooltip A");
   });

   it("should treat a value label of the same point as another point", () => {
      const { comp } = createComponent();
      const loader = vi.fn((region: ChartRegion) => of("tip " + region.tipSub));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(5)));
      wait();
      comp.showTooltip(tip(lazyRegion(5, { tipSub: 0 })));
      wait();

      expect(loader).toHaveBeenCalledTimes(2);
      expect(comp.tooltipString).toBe("tip 0");
   });

   it("should request only for the point the pointer rests on when it moves over several", () => {
      const { comp } = createComponent();
      const loader = vi.fn(() => of("Tooltip"));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(1)));
      vi.advanceTimersByTime(ChartArea.LAZY_TIP_DELAY / 2);
      comp.showTooltip(tip(lazyRegion(2)));
      vi.advanceTimersByTime(ChartArea.LAZY_TIP_DELAY / 2);
      comp.showTooltip(tip(lazyRegion(3)));
      wait();

      expect(loader).toHaveBeenCalledTimes(1);
      expect(loader).toHaveBeenCalledWith(expect.objectContaining({ tipKey: 3 }));
   });

   it("should remove the tooltip of the previous point at once and ignore its late reply", () => {
      const { comp } = createComponent();
      const replies: { [key: number]: Subject<string> } = {};
      comp.tooltipLoader = (region: ChartRegion): Observable<string> =>
         replies[region.tipKey] = new Subject<string>();

      comp.showTooltip(tip(lazyRegion(1)));
      wait();
      replies[1].next("tip 1");
      expect(comp.tooltipString).toBe("tip 1");

      comp.showTooltip(tip(lazyRegion(2)));
      expect(comp.tooltipString).toBeNull();
      wait();

      // a reply of the first point arrives after the second was requested
      replies[1].next("late tip 1");
      expect(comp.tooltipString).toBeNull();
      replies[2].next("tip 2");
      expect(comp.tooltipString).toBe("tip 2");
   });

   it("should cancel the request in flight when the pointer moves to another point", () => {
      const { comp } = createComponent();
      const first = new Subject<string>();
      comp.tooltipLoader = (region: ChartRegion) => region.tipKey == 1 ? first : of("tip 2");

      comp.showTooltip(tip(lazyRegion(1)));
      wait();
      expect(first.observed).toBe(true);

      comp.showTooltip(tip(lazyRegion(2)));

      expect(first.observed).toBe(false);
   });

   it("should cancel the request and clear the tooltip when the pointer leaves the point", () => {
      const { comp } = createComponent();
      const reply = new Subject<string>();
      const loader = vi.fn(() => reply);
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(1)));
      comp.showTooltip(undefined);
      wait();
      // the delay had not passed
      expect(loader).not.toHaveBeenCalled();

      comp.showTooltip(tip(lazyRegion(1)));
      wait();
      reply.next("tip 1");
      expect(comp.tooltipString).toBe("tip 1");

      comp.showTooltip(undefined);
      expect(comp.tooltipString).toBeFalsy();
      expect(reply.observed).toBe(false);
   });

   it("should request again for the same point after the pointer was away", () => {
      const { comp } = createComponent();
      const loader = vi.fn(() => of("Tooltip A"));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(1)));
      wait();
      comp.showTooltip(undefined);
      comp.showTooltip(tip(lazyRegion(1)));
      wait();

      expect(loader).toHaveBeenCalledTimes(2);
   });

   it("should show the dictionary tooltip for a region that has one while no request is pending", () => {
      const { comp } = createComponent();
      comp.tooltipLoader = () => of("lazy");

      comp.showTooltip(tip(lazyRegion(1)));
      comp.showTooltip({ tipIndex: 0, region: makeRegion() });
      wait();

      expect(comp.tooltipString).toBe("Tooltip A");
   });

   it("should show nothing when there is no loader", () => {
      const { comp } = createComponent();
      comp.tooltipLoader = null;

      comp.showTooltip(tip(lazyRegion(1)));
      wait();

      expect(comp.tooltipString).toBeNull();
      expect(vi.getTimerCount()).toBe(0);
   });

   it("should show nothing when the server has no tooltip", () => {
      const { comp } = createComponent();
      comp.tooltipLoader = () => of(null);

      comp.showTooltip(tip(lazyRegion(1)));
      wait();

      expect(comp.tooltipString).toBeNull();
   });

   it("should show nothing and not fail when the request fails", () => {
      const { comp } = createComponent();
      comp.tooltipLoader = () => throwError(() => new Error("down"));

      comp.showTooltip(tip(lazyRegion(1)));
      expect(() => wait()).not.toThrow();

      expect(comp.tooltipString).toBeNull();
   });

   it("should not request the tooltip of a point after the area scrolled", () => {
      const { comp } = createComponent();
      const loader = vi.fn(() => of("Tooltip A"));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(1)));
      comp.onScrollArea({ target: { scrollLeft: 5, scrollTop: 6 } });
      wait();

      expect(loader).not.toHaveBeenCalled();
      expect(comp.tooltipString).toBeNull();
   });

   it("should drop the pending request when the area is destroyed", () => {
      const { comp } = createComponent();
      const loader = vi.fn(() => of("Tooltip A"));
      comp.tooltipLoader = loader;

      comp.showTooltip(tip(lazyRegion(1)));
      comp.ngOnDestroy();

      expect(vi.getTimerCount()).toBe(0);
      wait();
      expect(loader).not.toHaveBeenCalled();
   });
});
