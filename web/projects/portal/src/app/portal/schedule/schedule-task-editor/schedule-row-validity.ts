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
import { CompletionConditionModel } from "../../../../../../shared/schedule/model/completion-condition-model";
import { GeneralActionModel } from "../../../../../../shared/schedule/model/general-action-model";
import { ScheduleActionModel } from "../../../../../../shared/schedule/model/schedule-action-model";
import { ScheduleConditionModel } from "../../../../../../shared/schedule/model/schedule-condition-model";
import {
   TimeConditionModel,
   TimeConditionType,
   TimeRange
} from "../../../../../../shared/schedule/model/time-condition-model";

/** What is missing in a row, as the key of the reason body (schedule.row.fix.* / action.row.fix.*). */
export type RowProblemKind =
   "days" | "months" | "interval" | "time" | "endTime" | "date" | "task" | "monthDay" |
   "dashboard" | "recipient" | "path";

export interface ConditionValidityContext {
   /** The start-time field is offered (the editor's startTimeEnabled). */
   startTimeEnabled: boolean;
   /** The time-range choice is offered (the editor's timeRangeEnabled). */
   timeRangeEnabled: boolean;
   timeRanges: TimeRange[];
   /** Whether the user cleared this row's start time (a client-only mark). */
   startTimeCleared: (condition: ScheduleConditionModel) => boolean;
}

const MAX_INTERVAL = 2147483647;

/** The rule of FormValidators.positiveNonZeroIntegerInRange, and not empty. */
export function isPositiveInteger(value: any): boolean {
   return value != null && String(value) !== "" && !isNaN(Number(value)) &&
      Number(value) > 0 && Number(value) <= MAX_INTERVAL && !/\./.test(String(value));
}

/** The rule of FormValidators.positiveNonZeroInRange, and not empty. */
export function isPositiveNumber(value: any): boolean {
   return value != null && String(value) !== "" && !isNaN(Number(value)) &&
      Number(value) > 0 && Number(value) <= MAX_INTERVAL;
}

function hasClock(c: TimeConditionModel): boolean {
   return c.hour != null && c.hour >= 0 && c.minute != null && c.minute >= 0;
}

/**
 * The first problem of a schedule row, or null when it is complete. The selected row is also judged
 * by its real form; this is the check for every row, and it agrees with the form for the listed states.
 * Custom rows are never flagged.
 */
export function conditionProblem(condition: ScheduleConditionModel,
                                 ctx: ConditionValidityContext): RowProblemKind | null
{
   if(!condition) {
      return null;
   }

   if(condition.conditionType === "CompletionCondition") {
      return (condition as CompletionConditionModel).taskName ? null : "task";
   }

   if(condition.conditionType !== "TimeCondition") {
      return null;
   }

   const c = condition as TimeConditionModel;
   const cleared = ctx.startTimeCleared(c);

   // Daily, Weekly and Monthly take a start time, or a time range when the field is off or empty
   const startTimeProblem = (): RowProblemKind | null => {
      if(!ctx.startTimeEnabled && !ctx.timeRangeEnabled) {
         return null;
      }

      const defaultRange = ctx.timeRanges && ctx.timeRanges.length > 0;
      const valid = ctx.startTimeEnabled && !cleared && hasClock(c) || !!c.timeRange || defaultRange;

      return valid ? null : "time";
   };

   switch(c.type) {
   case TimeConditionType.EVERY_DAY:
      if(!c.weekdayOnly && !isPositiveInteger(c.interval)) {
         return "interval";
      }

      return startTimeProblem();
   case TimeConditionType.EVERY_WEEK:
      if(!isPositiveInteger(c.interval)) {
         return "interval";
      }

      if(!c.daysOfWeek || c.daysOfWeek.length === 0) {
         return "days";
      }

      return startTimeProblem();
   case TimeConditionType.EVERY_MONTH:
      if(c.monthlyDaySelected === false) {
         if(!c.weekOfMonth || !c.dayOfWeek) {
            return "monthDay";
         }
      }
      else if(!c.dayOfMonth) {
         return "monthDay";
      }

      if(!c.monthsOfYear || c.monthsOfYear.length === 0) {
         return "months";
      }

      return startTimeProblem();
   case TimeConditionType.EVERY_HOUR:
      if(!isPositiveNumber(c.hourlyInterval)) {
         return "interval";
      }

      if(!c.daysOfWeek || c.daysOfWeek.length === 0) {
         return "days";
      }

      // Hourly ignores time ranges: it needs a start time of its own
      if(cleared || !hasClock(c)) {
         return "time";
      }

      if(c.hourEnd != null && c.hourEnd >= 0 && c.minuteEnd != null && c.minuteEnd >= 0 &&
         c.hour * 60 + c.minute >= c.hourEnd * 60 + c.minuteEnd)
      {
         return "endTime";
      }

      return null;
   case TimeConditionType.AT:
      if(c.date == null || isNaN(Number(c.date))) {
         return "date";
      }

      // the time is part of the stored date, unless the user cleared it
      return cleared ? "time" : null;
   default:
      return null;
   }
}

function emailListEmpty(value: string): boolean {
   return !value || value.split(/[,;]/).every(s => s.trim() === "");
}

/**
 * The first problem of an action row, or null when it is complete. Backup, Batch and other rows are
 * never flagged.
 */
export function actionProblem(action: ScheduleActionModel): RowProblemKind | null {
   if(!action || action.actionType !== "ViewsheetAction") {
      return null;
   }

   const a = action as GeneralActionModel;

   if(!a.sheet) {
      return "dashboard";
   }

   if(a.notificationEnabled && emailListEmpty(a.notifications)) {
      return "recipient";
   }

   if(a.deliverEmailsEnabled && emailListEmpty(a.to)) {
      return "recipient";
   }

   if(a.saveToServerEnabled && (!a.filePaths || a.filePaths.length === 0 ||
      a.filePaths.every(p => !p || p.trim() === "")))
   {
      return "path";
   }

   return null;
}
