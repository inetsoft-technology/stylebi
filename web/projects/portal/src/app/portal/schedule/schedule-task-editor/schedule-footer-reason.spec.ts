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
/**
 * The footer reason frames of the incomplete rows (Redmine #85302, criteria C12b): the same tab says
 * "Schedule 2: ...", another tab says where it is. The expected texts are the issue's.
 */
import { describe, expect, it } from "vitest";
import { ReasonTexts, RowsProblem, rowsProblemReason } from "./schedule-footer-reason";

const EN: ReasonTexts = {
   here: "{0}: {1}",
   onTab: "{0} on the {1} tab: {2}",
   scheduleName: "Schedule {0}",
   actionName: "Action {0}",
   conditionTab: "Condition",
   actionTab: "Action",
   bodies: {
      days: "choose at least one weekday.",
      months: "choose at least one month.",
      interval: "enter a number of 1 or more for Every.",
      time: "set a start time or a time range.",
      endTime: "the end time must be after the start time.",
      date: "choose a date.",
      task: "choose the task to run after.",
      monthDay: "choose a day of the month.",
      dashboard: "select a dashboard.",
      recipient: "enter at least one recipient.",
      path: "enter where to save the file."
   }
};

const schedule: RowsProblem = {kind: "condition", index: 1, problem: "days"};
const action: RowsProblem = {kind: "action", index: 0, problem: "dashboard"};

describe("rowsProblemReason (C12b)", () => {
   it("is null when no row is incomplete", () => {
      expect(rowsProblemReason(null, "condition", EN)).toBeNull();
   });

   it("names the schedule on the same tab", () => {
      expect(rowsProblemReason(schedule, "condition", EN))
         .toBe("Schedule 2: choose at least one weekday.");
   });

   it("names the tab when the schedule is on another one", () => {
      expect(rowsProblemReason(schedule, "action", EN))
         .toBe("Schedule 2 on the Condition tab: choose at least one weekday.");
      expect(rowsProblemReason(schedule, "options", EN))
         .toBe("Schedule 2 on the Condition tab: choose at least one weekday.");
   });

   it("names the action on the same tab and on another one", () => {
      expect(rowsProblemReason(action, "action", EN)).toBe("Action 1: select a dashboard.");
      expect(rowsProblemReason(action, "condition", EN))
         .toBe("Action 1 on the Action tab: select a dashboard.");
      expect(rowsProblemReason(action, "options", EN))
         .toBe("Action 1 on the Action tab: select a dashboard.");
   });

   it("has a body for every kind of problem", () => {
      const kinds = Object.keys(EN.bodies) as (keyof ReasonTexts["bodies"])[];

      for(const problem of kinds) {
         const reason = rowsProblemReason({kind: "condition", index: 0, problem}, "condition", EN);
         expect(reason).toBe("Schedule 1: " + EN.bodies[problem]);
      }
   });

   it("the default texts are the catalog entries of the issue's keys", () => {
      const reason = rowsProblemReason(schedule, "action");
      expect(reason).toContain("row.reason.onTab");
      expect(rowsProblemReason(schedule, "condition")).toContain("row.reason.here");
   });
});
