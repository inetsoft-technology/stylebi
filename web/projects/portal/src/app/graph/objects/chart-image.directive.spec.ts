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
import { ElementRef, Renderer2 } from "@angular/core";
import { NEVER } from "rxjs";
import { ChartImageDirective } from "./chart-image.directive";

const url = (width: number, gen: number) =>
   `prefix/${width}/100/0/0/left_y_axis/0/0/0/${gen}/true?_csrf=abc`;

describe("ChartImageDirective request timing", () => {
   let requests: string[];
   let dir: ChartImageDirective;

   beforeEach(() => {
      vi.useFakeTimers();
      requests = [];
      const http = { get: (u: string) => { requests.push(u); return NEVER; } };
      const renderer = { setAttribute: vi.fn(), removeAttribute: vi.fn() };
      dir = new ChartImageDirective(
         new ElementRef(document.createElement("img")), http as any,
         renderer as unknown as Renderer2);
   });

   afterEach(() => {
      dir.ngOnDestroy();
      vi.useRealTimers();
   });

   it("debounces the first address", () => {
      dir.chartImage = url(50, 1);
      expect(requests).toEqual([]);

      vi.advanceTimersByTime(50);
      expect(requests).toEqual([url(50, 1)]);
   });

   it("requests at once when the chart was only regenerated at the same size", () => {
      dir.chartImage = url(50, 1);
      vi.advanceTimersByTime(50);

      dir.chartImage = url(50, 2);
      expect(requests).toEqual([url(50, 1), url(50, 2)]);
   });

   it("still debounces a changed size", () => {
      dir.chartImage = url(50, 1);
      vi.advanceTimersByTime(50);

      dir.chartImage = url(60, 2);
      expect(requests).toEqual([url(50, 1)]);

      vi.advanceTimersByTime(50);
      expect(requests).toEqual([url(50, 1), url(60, 2)]);
   });

   it("keeps debouncing while a burst of changes is pending", () => {
      dir.chartImage = url(50, 1);
      vi.advanceTimersByTime(50);
      dir.chartImage = url(60, 1);
      dir.chartImage = url(60, 2);
      expect(requests).toEqual([url(50, 1)]);

      vi.advanceTimersByTime(50);
      expect(requests).toEqual([url(50, 1), url(60, 2)]);
   });
});
