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
 * The Needs-attention checks of the schedule and action rows (Redmine #85302, criteria C11, NA-*). Each
 * expectation is a rule of the issue's "Needs attention" paragraph, per type.
 */
import { describe, expect, it } from "vitest";
import {
   actionProblem,
   conditionProblem,
   ConditionValidityContext,
   isPositiveInteger,
   isPositiveNumber
} from "./schedule-row-validity";
import {
   TimeConditionModel,
   TimeConditionType
} from "../../../../../../shared/schedule/model/time-condition-model";
import { GeneralActionModel } from "../../../../../../shared/schedule/model/general-action-model";

function ctx(o: Partial<ConditionValidityContext> = {}): ConditionValidityContext {
   return {startTimeEnabled: true, timeRangeEnabled: true, timeRanges: [],
           startTimeCleared: () => false, ...o};
}

function time(o: Partial<TimeConditionModel>): TimeConditionModel {
   return {
      conditionType: "TimeCondition", label: "x", type: TimeConditionType.EVERY_DAY,
      hour: 1, minute: 30, second: 0, hourEnd: 18, minuteEnd: 0, secondEnd: 0,
      interval: 1, hourlyInterval: 1, weekdayOnly: false, daysOfWeek: [1, 2], monthsOfYear: [0],
      monthlyDaySelected: true, dayOfMonth: 15, weekOfMonth: 1, dayOfWeek: 1, date: 1_700_000_000_000,
      ...o
   };
}

const problem = (c: any, context = ctx()) => conditionProblem(c, context);
const range = {name: "r", label: "R", startTime: "01:00", endTime: "02:00", defaultRange: true};

describe("schedule row validity (C11, NA-*)", () => {
   describe("the interval rule", () => {
      it("accepts whole numbers from 1 to 2147483647 only", () => {
         expect(isPositiveInteger(1)).toBe(true);
         expect(isPositiveInteger(2147483647)).toBe(true);
         expect(isPositiveInteger(2147483648)).toBe(false);
         expect(isPositiveInteger(0)).toBe(false);
         expect(isPositiveInteger(-3)).toBe(false);
         expect(isPositiveInteger(1.5)).toBe(false);
         expect(isPositiveInteger("")).toBe(false);
         expect(isPositiveInteger(null)).toBe(false);
         expect(isPositiveInteger(NaN)).toBe(false);
         expect(isPositiveNumber(1.5)).toBe(true);
         expect(isPositiveNumber(0)).toBe(false);
      });
   });

   describe("Daily (NA-D)", () => {
      it("a complete row has no problem", () => {
         expect(problem(time({}))).toBeNull();
      });

      it.each([[null], [""], [NaN], [0], [-1], [1.5], [2147483648]])(
         "interval %s is a problem", (interval: any) => {
            expect(problem(time({interval}))).toBe("interval");
         });

      it("weekdays only needs no interval", () => {
         expect(problem(time({weekdayOnly: true, interval: null}))).toBeNull();
      });
   });

   describe("Weekly (NA-W)", () => {
      const weekly = (o: Partial<TimeConditionModel>) => time({type: TimeConditionType.EVERY_WEEK, ...o});

      it("a bad interval or no weekday", () => {
         expect(problem(weekly({interval: 0}))).toBe("interval");
         expect(problem(weekly({daysOfWeek: []}))).toBe("days");
         expect(problem(weekly({daysOfWeek: undefined}))).toBe("days");
         expect(problem(weekly({}))).toBeNull();
      });
   });

   describe("Monthly (NA-M)", () => {
      const monthly = (o: Partial<TimeConditionModel>) => time({type: TimeConditionType.EVERY_MONTH, ...o});

      it("day mode needs a day", () => {
         expect(problem(monthly({dayOfMonth: null}))).toBe("monthDay");
         expect(problem(monthly({dayOfMonth: TimeConditionType.LAST_DAY_OF_MONTH}))).toBeNull();
      });

      it("week mode needs a week and a weekday", () => {
         expect(problem(monthly({monthlyDaySelected: false, weekOfMonth: null}))).toBe("monthDay");
         expect(problem(monthly({monthlyDaySelected: false, dayOfWeek: null}))).toBe("monthDay");
         expect(problem(monthly({monthlyDaySelected: false}))).toBeNull();
      });

      it("needs a month", () => {
         expect(problem(monthly({monthsOfYear: []}))).toBe("months");
      });
   });

   describe("Hourly (NA-H)", () => {
      const hourly = (o: Partial<TimeConditionModel>) => time({type: TimeConditionType.EVERY_HOUR, ...o});

      it("a bad interval, no weekday, no start time", () => {
         expect(problem(hourly({hourlyInterval: 0}))).toBe("interval");
         expect(problem(hourly({hourlyInterval: null}))).toBe("interval");
         expect(problem(hourly({daysOfWeek: []}))).toBe("days");
         expect(problem(hourly({}), ctx({startTimeCleared: () => true}))).toBe("time");
         expect(problem(hourly({hour: -1}))).toBe("time");
         expect(problem(hourly({}))).toBeNull();
      });

      it("an end that is not after the start", () => {
         expect(problem(hourly({hour: 8, minute: 0, hourEnd: 8, minuteEnd: 0}))).toBe("endTime");
         expect(problem(hourly({hour: 9, minute: 0, hourEnd: 8, minuteEnd: 0}))).toBe("endTime");
         expect(problem(hourly({hour: 8, minute: 0, hourEnd: 8, minuteEnd: 1}))).toBeNull();
      });

      it("ignores time ranges", () => {
         expect(problem(hourly({}), ctx({startTimeCleared: () => true, timeRanges: [range]}))).toBe("time");
      });
   });

   describe("Run Once (NA-R)", () => {
      const once = (o: Partial<TimeConditionModel>) => time({type: TimeConditionType.AT, ...o});

      it("needs a date and a time", () => {
         expect(problem(once({date: null}))).toBe("date");
         expect(problem(once({}))).toBeNull();
         expect(problem(once({}), ctx({startTimeCleared: () => true}))).toBe("time");
      });

      it("ignores time ranges", () => {
         expect(problem(once({}), ctx({startTimeCleared: () => true, timeRanges: [range]}))).toBe("time");
      });
   });

   describe("Chained (NA-C)", () => {
      it("needs a task", () => {
         expect(problem({conditionType: "CompletionCondition", label: "x", taskName: null})).toBe("task");
         expect(problem({conditionType: "CompletionCondition", label: "x", taskName: "t"})).toBeNull();
      });
   });

   describe("start time the form would not accept (NA-S)", () => {
      it("field on: cleared with no time range available is a problem", () => {
         expect(problem(time({}), ctx({startTimeCleared: () => true}))).toBe("time");
      });

      it("field on: cleared but a time range is available is accepted", () => {
         expect(problem(time({}), ctx({startTimeCleared: () => true, timeRanges: [range]}))).toBeNull();
      });

      it("field on: cleared but the row has its own time range is accepted", () => {
         expect(problem(time({timeRange: range}), ctx({startTimeCleared: () => true}))).toBeNull();
      });

      it("field off: no range chosen and none available is a problem", () => {
         expect(problem(time({}), ctx({startTimeEnabled: false}))).toBe("time");
      });

      it("field off: a range available is accepted", () => {
         expect(problem(time({}), ctx({startTimeEnabled: false, timeRanges: [range]}))).toBeNull();
      });

      it("field off: a range chosen is accepted", () => {
         expect(problem(time({timeRange: range}), ctx({startTimeEnabled: false}))).toBeNull();
      });

      it("field off and range off: the form takes no validator, so no problem", () => {
         expect(problem(time({}), ctx({startTimeEnabled: false, timeRangeEnabled: false}))).toBeNull();
      });

      it("applies to Weekly and Monthly like Daily", () => {
         const context = ctx({startTimeCleared: () => true});
         expect(problem(time({type: TimeConditionType.EVERY_WEEK}), context)).toBe("time");
         expect(problem(time({type: TimeConditionType.EVERY_MONTH}), context)).toBe("time");
      });
   });

   describe("Custom (NA-X)", () => {
      it("is never flagged", () => {
         expect(problem({conditionType: "UserCondition", label: ""})).toBeNull();
      });
   });

   describe("actions (NA-A, NA-X)", () => {
      const dash = (o: Partial<GeneralActionModel>): GeneralActionModel => ({
         actionType: "ViewsheetAction", sheet: "d1", notificationEnabled: false,
         deliverEmailsEnabled: false, saveToServerEnabled: false, printOnServerEnabled: false,
         ccAddress: "", bccAddress: "", ...o
      } as GeneralActionModel);

      it("a complete Dashboard action has no problem", () => {
         expect(actionProblem(dash({}))).toBeNull();
      });

      it("no dashboard", () => {
         expect(actionProblem(dash({sheet: undefined}))).toBe("dashboard");
         expect(actionProblem(dash({sheet: ""}))).toBe("dashboard");
      });

      it("notification on with no recipient", () => {
         expect(actionProblem(dash({notificationEnabled: true, notifications: ""}))).toBe("recipient");
         expect(actionProblem(dash({notificationEnabled: true, notifications: " ; "}))).toBe("recipient");
         expect(actionProblem(dash({notificationEnabled: true, notifications: "a@b.c"}))).toBeNull();
      });

      it("email delivery on with no To", () => {
         expect(actionProblem(dash({deliverEmailsEnabled: true, to: ""}))).toBe("recipient");
         expect(actionProblem(dash({deliverEmailsEnabled: true, to: "a@b.c"}))).toBeNull();
      });

      it("save to disk on with no file path", () => {
         expect(actionProblem(dash({saveToServerEnabled: true, filePaths: []}))).toBe("path");
         expect(actionProblem(dash({saveToServerEnabled: true, filePaths: undefined}))).toBe("path");
         expect(actionProblem(dash({saveToServerEnabled: true, filePaths: ["/x"]}))).toBeNull();
      });

      it("Backup, Batch and other actions are never flagged", () => {
         expect(actionProblem({actionType: "BackupAction"} as any)).toBeNull();
         expect(actionProblem({actionType: "BatchAction"} as any)).toBeNull();
         expect(actionProblem({actionType: "Other"} as any)).toBeNull();
      });
   });
});
