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
import { VSChartService } from "./vs-chart.service";

describe("VSChartService refresh request", () => {
   let service: VSChartService;

   beforeEach(() => {
      service = new VSChartService({} as any, {} as any);
   });

   it("should start at generation 0", () => {
      expect(service.refreshGeneration).toBe(0);
   });

   it("should count each request", () => {
      service.requestRefresh();
      service.requestRefresh();

      expect(service.refreshGeneration).toBe(2);
   });

   it("should tell every subscriber in the same call, after the generation changed", () => {
      const seen: number[] = [];
      service.refreshRequested.subscribe(() => seen.push(service.refreshGeneration));
      service.refreshRequested.subscribe(() => seen.push(service.refreshGeneration));

      service.requestRefresh();

      expect(seen).toEqual([1, 1]);
   });
});
