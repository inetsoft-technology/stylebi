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
import { ChangeChartRefEvent } from "./change-chart-ref-event";

describe("ChangeChartRefEvent", () => {
   it("carries the gantt progress field to the server", () => {
      const progress = <any> { name: "Percent Done" };
      const model = <any> { startField: null, milestoneField: null, progressField: progress };
      const event = new ChangeChartRefEvent("Chart1", null, model, "progress");

      expect(event.model.progressField).toBe(progress);
   });

   it("change-chart-ref-event carries the dependency fields", () => {
      const taskId = <any> { name: "Task" };
      const predecessor = <any> { name: "Depends On" };
      const linkType = <any> { name: "Kind" };
      const lag = <any> { name: "Delay" };
      const model = <any> {
         taskIdField: taskId, predecessorField: predecessor, linkTypeField: linkType,
         lagField: lag
      };
      const event = new ChangeChartRefEvent("Chart1", null, model, "colorField");

      expect(event.model.taskIdField).toBe(taskId);
      expect(event.model.predecessorField).toBe(predecessor);
      expect(event.model.linkTypeField).toBe(linkType);
      expect(event.model.lagField).toBe(lag);
   });

   it("change-chart-ref-event carries the baseline fields", () => {
      const start = <any> { name: "Planned Start" };
      const end = <any> { name: "Planned End" };
      const model = <any> {
         baselineStartField: start, baselineEndField: end, baselineColor: "#336699",
         baselineFollowsBar: true
      };
      const event = new ChangeChartRefEvent("Chart1", null, model, "baselineStart");

      expect(event.model.baselineStartField).toBe(start);
      expect(event.model.baselineEndField).toBe(end);
      expect(event.model.baselineColor).toBe("#336699");
      expect(event.model.baselineFollowsBar).toBe(true);
   });

   it("change-chart-ref-event carries the critical path option", () => {
      const event = new ChangeChartRefEvent(
         "Chart1", null, <any> { showCriticalPath: true }, "showCriticalPath");

      expect(event.model.showCriticalPath).toBe(true);
   });
});
