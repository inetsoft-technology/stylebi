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

describe("VSChartService hide legend", () => {
   function legend(aestheticType: string, field: string, ...targetFields: string[]): any {
      return { aestheticType, field, targetFields };
   }

   // hides one of the legends and returns what the event says of the merged colors
   function colorMerged(multiStyles: boolean, legends: any[], index: number): boolean {
      const service = new VSChartService({} as any, {} as any);
      const client = { sendEvent: vi.fn() };
      const hidden = legends[index];

      service.hideLegend({ absoluteName: "Chart1", multiStyles, legends } as any, client as any,
                         hidden.field, hidden.targetFields, hidden.aestheticType);

      expect(client.sendEvent).toHaveBeenCalledTimes(1);
      const [url, event] = client.sendEvent.mock.calls[0];
      expect(url).toBe("/events/vschart/legends-visibility");
      expect(event.targetFields).toEqual(hidden.targetFields);
      return event.colorMerged;
   }

   it.each([
      ["another measure's color", [legend("Color", "Tier", "B"), legend("Line", "Region", "A")]],
      ["the measures' colors", [legend("Color", null, "B"), legend("Line", "Region", "A")]],
      ["a line both measures use",
         [legend("Color", "Tier", "B"), legend("Line", "Region", "A", "B")]],
      ["a texture", [legend("Color", "Tier", "B"), legend("Texture", "Region", "A")]],
   ])("should hide the colors merged into a measure's legend beside %s", (_name, legends) => {
      expect(colorMerged(true, legends, 1)).toBe(true);
   });

   it("should keep a measure's own color legend when its line legend is hidden", () => {
      const legends = [legend("Color", "Region", "A"), legend("Line", "Tier", "A")];

      expect(colorMerged(true, legends, 1)).toBe(false);
      expect(colorMerged(false, legends, 1)).toBe(false);
   });

   it("should keep the color legend of a single-style chart", () => {
      const legends = [legend("Color", "Region", "A"), legend("Shape", "Tier", "B")];

      expect(colorMerged(false, legends, 1)).toBe(false);
   });

   it("should hide the merged colors when no color legend is drawn", () => {
      expect(colorMerged(false, [legend("Line", "Region", "A")], 0)).toBe(true);
      expect(colorMerged(true, [legend("Line", "Region", "A")], 0)).toBe(true);
   });

   it("should count the color legends when a color legend is hidden", () => {
      const legends = [legend("Color", "Region", "A"), legend("Color", "Tier", "B")];

      expect(colorMerged(true, legends.slice(0, 1), 0)).toBe(true);
      expect(colorMerged(true, legends, 0)).toBe(false);
   });

   it("should accept the wizard's hide without a legend", () => {
      const service = new VSChartService({} as any, {} as any);
      const client = { sendEvent: vi.fn() };

      service.hideLegend({ absoluteName: "Chart1", multiStyles: true,
                           legends: [legend("Color", "Tier", "B")] } as any,
                         client as any, null, null, null, true);

      expect(client.sendEvent).toHaveBeenCalledTimes(1);
   });
});
