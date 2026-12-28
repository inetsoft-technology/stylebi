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

import { clearState, clearStates, dashboardStates, distinctStates } from "./interaction-states";

describe("interaction states (#83893)", () => {
   const drill = { kind: "drill", text: "Year = 2023", scope: "dashboard" };
   const brush = { kind: "brush", text: "Category = Tech", scope: "dashboard", source: "Chart1" };
   const zoom = { kind: "zoom", text: "Year = 2023", scope: "chart", source: "Chart2" };
   const exclude = { kind: "exclude", text: "Year = 2022", scope: "chart", source: "Chart2" };
   const objects: any[] = [
      { absoluteName: "Chart1", activeStates: [drill, brush] },
      { absoluteName: "Chart2", activeStates: [drill, brush, zoom, exclude] },
      { absoluteName: "Table1", activeStates: [drill, brush] },
      { absoluteName: "Text1" }
   ];

   it("counts a state shared by several components once, zoom and exclude as one", () => {
      const kinds = distinctStates(objects).map(s => s.kind);
      expect(kinds).toEqual(["drill", "brush", "zoom"]);
   });

   it("sends one event per cleared state, zoom and exclude together", () => {
      const client: any = { sendEvent: vi.fn() };
      clearStates(client, objects, distinctStates(objects));
      const uris = client.sendEvent.mock.calls.map((c: any[]) => c[0]);
      expect(uris).toEqual([
         "/events/vs/clear-interactions", "/events/vschart/brush", "/events/vschart/zoom"]);
      expect(client.sendEvent.mock.calls[1][1].chartName).toBe("Chart1");
      expect(client.sendEvent.mock.calls[2][1].chartName).toBe("Chart2");
   });

   it("clears a drill level together with the drill filter, as one state", () => {
      const level = { kind: "level", text: "Quarter(ORDER_DATE)", scope: "dashboard" };
      const withLevel: any[] = [{ absoluteName: "Chart1", activeStates: [drill, level] }];
      expect(distinctStates(withLevel).map(s => s.kind)).toEqual(["drill"]);
   });

   it("lists a level change without a filter and clears it through the drill event", () => {
      const level = { kind: "level", text: "Quarter(ORDER_DATE)", scope: "dashboard" };
      const only: any[] = [{ absoluteName: "Chart1", activeStates: [level] }];
      const states = distinctStates(only);
      expect(states.length).toBe(1);

      const client: any = { sendEvent: vi.fn() };
      clearStates(client, only, states);
      expect(client.sendEvent).toHaveBeenCalledTimes(1);
      expect(client.sendEvent.mock.calls[0]).toEqual(
         ["/events/vs/clear-interactions", { kind: "drill" }]);
   });

   it("leaves a chart's own zoom and exclusion out of the dashboard Clear filters", () => {
      expect(dashboardStates(objects).map(s => s.kind)).toEqual(["drill", "brush"]);
      expect(dashboardStates([{ absoluteName: "Chart2", activeStates: [zoom, exclude] } as any]))
         .toEqual([]);
   });

   it("clears a brush from a chart inside an embedded viewsheet by its name", () => {
      const client: any = { sendEvent: vi.fn() };
      clearState(client, [], { ...brush, source: "Viewsheet1.Chart1" });
      expect(client.sendEvent).toHaveBeenCalledTimes(1);
      expect(client.sendEvent.mock.calls[0][1].chartName).toBe("Viewsheet1.Chart1");
   });

   it("ignores a brush whose source chart is gone", () => {
      const client: any = { sendEvent: vi.fn() };
      clearState(client, [], brush);
      expect(client.sendEvent).not.toHaveBeenCalled();
   });
});
