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
import dayjs from "dayjs";
import utc from "dayjs/plugin/utc";
import { BackupActionModel } from "../../../../../../shared/schedule/model/backup-action-model";
import { BatchActionModel } from "../../../../../../shared/schedule/model/batch-action-model";
import { CompletionConditionModel } from "../../../../../../shared/schedule/model/completion-condition-model";
import { GeneralActionModel } from "../../../../../../shared/schedule/model/general-action-model";
import { ScheduleActionModel } from "../../../../../../shared/schedule/model/schedule-action-model";
import { ScheduleConditionModel } from "../../../../../../shared/schedule/model/schedule-condition-model";
import {
   TimeConditionModel,
   TimeConditionType,
   TimeRange
} from "../../../../../../shared/schedule/model/time-condition-model";

dayjs.extend(utc);

/** The separator between the parts of a summary. */
export const SUMMARY_SEPARATOR = " \u00b7 ";
const DASH = "\u2013";

/**
 * A row's summary: the bold lead (its first token) and the rest, already joined with the separator.
 * text is what the row's title attribute and accessible name repeat.
 */
export interface RowSummary {
   lead: string;
   rest: string;
   text: string;
}

/** The words of the summaries. The defaults are the catalog entries; the specs pass their own. */
export interface SummaryLabels {
   daily: string;
   weekly: string;
   monthly: string;
   hourly: string;
   runOnce: string;
   chained: string;
   custom: string;
   backup: string;
   batch: string;
   /** every {0} days / weeks / hours */
   everyDays: string;
   everyWeeks: string;
   everyHours: string;
   everyHour: string;
   everyMonth: string;
   weekdaysOnly: string;
   lastDay: string;
   /** after "{0}" */
   afterTask: string;
   noDays: string;
   noDay: string;
   /** The suffix of the local time zone's label, as the time zone list appends it. */
   localTimeZone?: string;
   noMonths: string;
   noTask: string;
   noStartTime: string;
   noDelivery: string;
   noDashboard: string;
   notify: string;
   emailTo: string;
   saveToDisk: string;
   nFiles: string;
   am: string;
   pm: string;
   /** Sunday first */
   weekdayNames: string[];
   /** January first */
   monthNames: string[];
   /** 1st ... 29th, in day order, then the day before last (index 29) and last (index 30) */
   monthDays: string[];
   /** 1st ... 5th */
   monthWeeks: string[];
}

export function defaultSummaryLabels(): SummaryLabels {
   return {
      daily: "_#(js:Daily)",
      weekly: "_#(js:Weekly)",
      monthly: "_#(js:Monthly)",
      hourly: "_#(js:Hourly)",
      runOnce: "_#(js:Run Once)",
      chained: "_#(js:Chained)",
      custom: "_#(js:Custom)",
      backup: "_#(js:Backup)",
      batch: "_#(js:Batch)",
      everyDays: "_#(js:schedule.row.every.days)",
      everyWeeks: "_#(js:schedule.row.every.weeks)",
      everyHours: "_#(js:schedule.row.every.hours)",
      everyHour: "_#(js:schedule.row.every.hour)",
      everyMonth: "_#(js:schedule.row.every.month)",
      weekdaysOnly: "_#(js:schedule.row.weekdaysOnly)",
      lastDay: "_#(js:schedule.row.lastDay)",
      afterTask: "_#(js:schedule.row.after)",
      noDays: "_#(js:no days chosen)",
      noDay: "_#(js:no day chosen)",
      localTimeZone: "_#(js:em.scheduler.localtimezone)",
      noMonths: "_#(js:no months chosen)",
      noTask: "_#(js:no task chosen)",
      noStartTime: "_#(js:no start time)",
      noDelivery: "_#(js:no delivery)",
      noDashboard: "_#(js:No dashboard chosen)",
      notify: "_#(js:Notify {0})",
      emailTo: "_#(js:Email to {0})",
      saveToDisk: "_#(js:Save to disk)",
      nFiles: "_#(js:{0} files)",
      am: "_#(js:AM)",
      pm: "_#(js:PM)",
      weekdayNames: ["_#(js:Sun)", "_#(js:Mon)", "_#(js:Tue)", "_#(js:Wed)", "_#(js:Thu)",
                     "_#(js:Fri)", "_#(js:Sat)"],
      monthNames: ["_#(js:Jan)", "_#(js:Feb)", "_#(js:Mar)", "_#(js:Apr)", "_#(js:May)",
                   "_#(js:Jun)", "_#(js:Jul)", "_#(js:Aug)", "_#(js:Sep)", "_#(js:Oct)",
                   "_#(js:Nov)", "_#(js:Dec)"],
      monthDays: ["_#(js:1st)", "_#(js:2nd)", "_#(js:3rd)", "_#(js:4th)", "_#(js:5th)",
                  "_#(js:6th)", "_#(js:7th)", "_#(js:8th)", "_#(js:9th)", "_#(js:10th)",
                  "_#(js:11th)", "_#(js:12th)", "_#(js:13th)", "_#(js:14th)", "_#(js:15th)",
                  "_#(js:16th)", "_#(js:17th)", "_#(js:18th)", "_#(js:19th)", "_#(js:20th)",
                  "_#(js:21st)", "_#(js:22nd)", "_#(js:23rd)", "_#(js:24th)", "_#(js:25th)",
                  "_#(js:26th)", "_#(js:27th)", "_#(js:28th)", "_#(js:29th)",
                  "_#(js:Day before last day)", "_#(js:schedule.row.lastDay)"],
      monthWeeks: ["_#(js:1st)", "_#(js:2nd)", "_#(js:3rd)", "_#(js:4th)", "_#(js:5th)"]
   };
}

export interface ConditionSummaryContext {
   labels: SummaryLabels;
   /** 12-hour format ("1:05 AM") instead of 24-hour ("01:05"). */
   twelveHour: boolean;
   /** The start-time field is offered (the editor's startTimeEnabled). */
   startTimeEnabled: boolean;
   timeRanges: TimeRange[];
   /** Whether the user cleared this row's start time (a client-only mark). */
   startTimeCleared: (condition: ScheduleConditionModel) => boolean;
   /** The offset, in ms, of the row's own time zone. */
   offsetOf: (condition: TimeConditionModel) => number;
   /** The readable label of a task, or the name itself when it is not known. */
   taskLabel: (taskName: string) => string;
   /** The label of a time zone id, from the same options the time zone list shows. */
   zoneLabel?: (timeZoneId: string) => string;
}

export interface ActionSummaryContext {
   labels: SummaryLabels;
   dashboardMap: { [id: string]: string };
   /** The export formats: type -> label. */
   formats: { type: string; label: string }[];
}

/** Replaces {0}, {1}... and the catalog's %s$0 forms. */
export function fillTemplate(template: string, ...args: any[]): string {
   let result = template ?? "";

   args.forEach((arg, i) => {
      result = result.split("{" + i + "}").join(String(arg));
      result = result.split("%s$" + i).join(String(arg));
   });

   return result;
}

function pad(n: number): string {
   return (n == null ? 0 : n).toString().padStart(2, "0");
}

/** The clock time of a row, in the pane's format. */
export function formatClock(hour: number, minute: number, twelveHour: boolean,
                            labels: SummaryLabels): string
{
   if(!twelveHour) {
      return `${pad(hour)}:${pad(minute)}`;
   }

   const suffix = hour >= 12 ? labels.pm : labels.am;
   const h = hour % 12 === 0 ? 12 : hour % 12;

   return `${h}:${pad(minute)} ${suffix}`;
}

function isValidNumber(value: any): boolean {
   return value != null && value !== "" && !isNaN(Number(value)) && Number(value) > 0 &&
      Number(value) <= 2147483647;
}

/** The weekdays of a list (1 = Sunday ... 7 = Saturday) as Sun-Sat, Mon-Fri, Mon, Tue, Mon, Wed. */
export function describeDays(days: number[], names: string[], noneText: string): string {
   return describeRuns((days || []).map(d => d - 1), names, noneText, 7);
}

/** The months of a list (0 = January ... 11 = December). */
export function describeMonths(months: number[], names: string[], noneText: string,
                               allText: string): string
{
   const unique = Array.from(new Set((months || []).filter(m => m >= 0 && m < 12)));

   if(unique.length === 12) {
      return allText;
   }

   return describeRuns(unique, names, noneText, 12);
}

/**
 * Runs of three or more consecutive items shorten to first-last (no wrap); everything else is listed.
 */
function describeRuns(indexes: number[], names: string[], noneText: string, size: number): string {
   const sorted = Array.from(new Set(indexes.filter(i => i >= 0 && i < size)))
      .sort((a, b) => a - b);

   if(sorted.length === 0) {
      return noneText;
   }

   const parts: string[] = [];
   let i = 0;

   while(i < sorted.length) {
      let j = i;

      while(j + 1 < sorted.length && sorted[j + 1] === sorted[j] + 1) {
         j++;
      }

      if(j - i + 1 >= 3) {
         parts.push(names[sorted[i]] + DASH + names[sorted[j]]);
      }
      else {
         for(let k = i; k <= j; k++) {
            parts.push(names[sorted[k]]);
         }
      }

      i = j + 1;
   }

   return parts.join(", ");
}

function join(lead: string, parts: string[]): RowSummary {
   const rest = parts.filter(p => !!p).join(SUMMARY_SEPARATOR);

   return {lead, rest, text: rest ? lead + SUMMARY_SEPARATOR + rest : lead};
}

const escapeRegExp = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/**
 * The zone of a row: its own stored label without the trailing " (local time zone)" the time zone list
 * appends. The suffix is the localized one (em.scheduler.localtimezone, as time-zone.service.ts adds it);
 * the English one is stripped too.
 */
export function zoneText(c: TimeConditionModel, ctx?: ConditionSummaryContext): string {
   const zone = (c.timeZoneLabel || (c.timeZone && ctx?.zoneLabel?.(c.timeZone)) || c.timeZone || "")
      .trim();
   const suffixes = [ctx?.labels?.localTimeZone ?? "_#(js:em.scheduler.localtimezone)",
                     "local time zone"].filter(x => !!x).map(escapeRegExp);

   return zone.replace(new RegExp("\\s*\\((?:" + suffixes.join("|") + ")\\)\\s*$", "i"), "").trim();
}

/** The start time of a Daily, Weekly or Monthly row: the range's label, the clock, or no start time. */
function timePart(c: TimeConditionModel, ctx: ConditionSummaryContext): string {
   const label = (range: TimeRange) => range.label || range.name;
   const defaultRange = ctx.timeRanges && ctx.timeRanges.length ? ctx.timeRanges[0] : null;

   if(c.timeRange) {
      return label(c.timeRange);
   }

   if(ctx.startTimeEnabled && !ctx.startTimeCleared(c) && c.hour != null && c.hour >= 0) {
      return formatClock(c.hour, c.minute, ctx.twelveHour, ctx.labels);
   }

   // the form shows the default range when the field is off or cleared and one is available
   return defaultRange ? label(defaultRange) : ctx.labels.noStartTime;
}

/** The date and time of a Run Once row, read from its stored date in the row's own zone. */
function runOncePart(c: TimeConditionModel, ctx: ConditionSummaryContext): string[] {
   const parts: string[] = [];
   const clear = ctx.startTimeCleared(c);

   if(c.date == null || isNaN(Number(c.date))) {
      parts.push("");
   }
   else {
      const when = dayjs(c.date).utcOffset((ctx.offsetOf(c) || 0) / 60000);
      parts.push(new Date(when.year(), when.month(), when.date()).toLocaleDateString());
      parts.push(clear ? ctx.labels.noStartTime :
         formatClock(when.hour(), when.minute(), ctx.twelveHour, ctx.labels));
   }

   return parts;
}

/** The summary of one schedule, built from the row's model. */
export function conditionSummary(condition: ScheduleConditionModel,
                                 ctx: ConditionSummaryContext): RowSummary
{
   const labels = ctx.labels;

   if(!condition) {
      return {lead: "", rest: "", text: ""};
   }

   if(condition.conditionType === "CompletionCondition") {
      const name = (condition as CompletionConditionModel).taskName;

      return join(labels.chained, [name ?
         fillTemplate(labels.afterTask, ctx.taskLabel(name)) : labels.noTask]);
   }

   if(condition.conditionType !== "TimeCondition" ||
      (condition as TimeConditionModel).type == null)
   {
      return join(labels.custom, [condition.label]);
   }

   const c = condition as TimeConditionModel;
   const zone = zoneText(c, ctx);

   switch(c.type) {
   case TimeConditionType.EVERY_DAY: {
      const parts: string[] = [];

      if(c.weekdayOnly) {
         parts.push(labels.weekdaysOnly);
      }
      else if(isValidNumber(c.interval) && Number(c.interval) !== 1) {
         parts.push(fillTemplate(labels.everyDays, c.interval));
      }

      parts.push(timePart(c, ctx), zone);

      return join(labels.daily, parts);
   }
   case TimeConditionType.EVERY_WEEK: {
      const parts: string[] = [];

      if(isValidNumber(c.interval) && Number(c.interval) !== 1) {
         parts.push(fillTemplate(labels.everyWeeks, c.interval));
      }

      parts.push(describeDays(c.daysOfWeek, labels.weekdayNames, labels.noDays),
                 timePart(c, ctx), zone);

      return join(labels.weekly, parts);
   }
   case TimeConditionType.EVERY_MONTH: {
      const parts: string[] = [];

      if(c.monthlyDaySelected === false) {
         const week = labels.monthWeeks[(c.weekOfMonth || 0) - 1];
         const day = labels.weekdayNames[(c.dayOfWeek || 0) - 1];
         parts.push(week && day ? week + " " + day : labels.noDay);
      }
      else if(c.dayOfMonth === TimeConditionType.LAST_DAY_OF_MONTH) {
         parts.push(labels.lastDay);
      }
      else {
         const day = c.dayOfMonth == null ? null :
            c.dayOfMonth === TimeConditionType.LAST_DAY_OF_MONTH - 1 ? labels.monthDays[29] :
            c.dayOfMonth >= 1 && c.dayOfMonth <= 29 ? labels.monthDays[c.dayOfMonth - 1] : null;
         parts.push(day || labels.noDay);
      }

      parts.push(describeMonths(c.monthsOfYear, labels.monthNames, labels.noMonths,
                                labels.everyMonth), timePart(c, ctx), zone);

      return join(labels.monthly, parts);
   }
   case TimeConditionType.EVERY_HOUR: {
      const parts: string[] = [];
      parts.push(describeDays(c.daysOfWeek, labels.weekdayNames, labels.noDays));

      if(ctx.startTimeCleared(c) || c.hour == null || c.hour < 0) {
         parts.push(labels.noStartTime);
      }
      else {
         parts.push(formatClock(c.hour, c.minute, ctx.twelveHour, labels) + DASH +
                    formatClock(c.hourEnd, c.minuteEnd, ctx.twelveHour, labels));
      }

      if(isValidNumber(c.hourlyInterval)) {
         parts.push(Number(c.hourlyInterval) === 1 ? labels.everyHour :
            fillTemplate(labels.everyHours, c.hourlyInterval));
      }

      parts.push(zone);

      return join(labels.hourly, parts);
   }
   case TimeConditionType.AT:
      return join(labels.runOnce, [...runOncePart(c, ctx), zone]);
   default:
      return join(labels.custom, [condition.label]);
   }
}

/** The summary of one action, built on the client from the action (not the server label). */
export function actionSummary(action: ScheduleActionModel,
                              ctx: ActionSummaryContext): RowSummary
{
   const labels = ctx.labels;

   if(!action) {
      return {lead: "", rest: "", text: ""};
   }

   if(action.actionType === "ViewsheetAction") {
      const a = action as GeneralActionModel;

      if(!a.sheet) {
         return {lead: labels.noDashboard, rest: "", text: labels.noDashboard};
      }

      const lead = (ctx.dashboardMap && ctx.dashboardMap[a.sheet]) || a.sheetAlias ||
         a.sheet.split("^").pop();
      const parts: string[] = [];

      if(a.notificationEnabled) {
         parts.push(fillTemplate(labels.notify, (a.notifications || "").trim()).trim());
      }

      if(a.deliverEmailsEnabled) {
         const recipients = (a.to || "").split(/[,;]/).map(s => s.trim()).filter(s => !!s);
         const first = recipients.length ? fillTemplate(labels.emailTo, recipients[0]) :
            fillTemplate(labels.emailTo, "").trim();
         parts.push(recipients.length > 1 ? first + " +" + (recipients.length - 1) : first);
         const format = (ctx.formats || []).find(f => f.type === a.format);

         if(format) {
            parts.push(format.label);
         }
      }

      if(a.saveToServerEnabled) {
         const files = (a.filePaths || []).length;
         parts.push(files > 1 ? labels.saveToDisk + " (" + fillTemplate(labels.nFiles, files) + ")" :
            labels.saveToDisk);
      }

      if(parts.length === 0) {
         parts.push(labels.noDelivery);
      }

      return join(lead, parts);
   }

   const backup = action as BackupActionModel;
   const batch = action as BatchActionModel;

   if(action.actionClass === "BackupActionModel" || backup.backupPath != null) {
      return join(labels.backup, [backup.backupPath]);
   }

   if(action.actionClass === "BatchActionModel" || batch.taskName != null) {
      return join(labels.batch, [batch.taskName]);
   }

   return join(action.actionType || "", [action.label]);
}
