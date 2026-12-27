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
import {
   addDays, addMonths, daysInMonth, IsoDay, parseIso, startOfMonth, toIso, weekdayOf
} from "../../../vsobjects/objects/calendar/date-field-days";
import { QUICK_RANGE_IDS, quickRangeLabel } from "../../../vsobjects/objects/calendar/date-field-format";

/**
 * The designer quick ranges of the Date field (Bug #85489). The server checks and resolves them
 * with the same rules (CalendarQuickRangeEntry); the dialog applies them to refuse a bad entry
 * before it is saved.
 */
export interface QuickRangeBoundModel {
   /** a fixed day "yyyy-MM-dd"; absent for a relative bound */
   date?: string;
   anchor?: string;
   offset?: number;
   unit?: string;
}

export interface QuickRangeEntryModel {
   label: string;
   from: QuickRangeBoundModel;
   to: QuickRangeBoundModel;
}

export const ANCHORS = ["today", "startOfWeek", "endOfWeek", "startOfMonth", "endOfMonth",
   "startOfQuarter", "endOfQuarter", "startOfYear", "endOfYear", "startOfFiscalQuarter",
   "endOfFiscalQuarter", "startOfFiscalYear", "endOfFiscalYear"];

export const UNITS = ["day", "week", "month", "quarter", "year"];

export const MAX_LABEL_LENGTH = 40;

/** The largest offset either way; the server drops an entry with a larger one. */
export const MAX_OFFSET = 100000;

/** Each key appears literally for the catalog. */
export function anchorLabel(anchor: string): string {
   switch(anchor) {
   case "today": return "_#(js:Today)";
   case "startOfWeek": return "_#(js:Start of week)";
   case "endOfWeek": return "_#(js:End of week)";
   case "startOfMonth": return "_#(js:Start of month)";
   case "endOfMonth": return "_#(js:End of month)";
   case "startOfQuarter": return "_#(js:Start of quarter)";
   case "endOfQuarter": return "_#(js:End of quarter)";
   case "startOfYear": return "_#(js:Start of year)";
   case "endOfYear": return "_#(js:End of year)";
   case "startOfFiscalQuarter": return "_#(js:Start of fiscal quarter)";
   case "endOfFiscalQuarter": return "_#(js:End of fiscal quarter)";
   case "startOfFiscalYear": return "_#(js:Start of fiscal year)";
   case "endOfFiscalYear": return "_#(js:End of fiscal year)";
   default: return anchor;
   }
}

export function unitLabel(unit: string): string {
   switch(unit) {
   case "day": return "_#(js:Day)";
   case "week": return "_#(js:Week)";
   case "month": return "_#(js:Month)";
   case "quarter": return "_#(js:Quarter)";
   case "year": return "_#(js:Year)";
   default: return unit;
   }
}

/** A week anchor takes day and week offsets only. */
export function unitsFor(anchor: string): string[] {
   return anchor && anchor.endsWith("Week") ? ["day", "week"] : UNITS;
}

const ENGLISH = ["Today", "Yesterday", "Last 7 days", "Last 28 days", "Last 30 days",
   "This month", "Last month", "This quarter", "Last quarter", "This fiscal quarter",
   "Last fiscal quarter", "This year", "This fiscal year", "Last fiscal year", "All time"];

/** Why a label cannot be used, or null. Compared trimmed and without case. */
export function labelProblem(label: string, others: string[]): string | null {
   const value = (label || "").trim().toLowerCase();

   if(!value) {
      return "_#(js:Enter a label.)";
   }

   const names = [...QUICK_RANGE_IDS, ...ENGLISH, ...QUICK_RANGE_IDS.map(id => quickRangeLabel(id))];

   if(names.some(n => n.toLowerCase() === value)) {
      return "_#(js:The label cannot be the name of a built-in quick range.)";
   }

   return others.some(o => (o || "").trim().toLowerCase() === value) ?
      "_#(js:A quick range with this label already exists.)" : null;
}

export interface ResolveContext {
   /** the server's today */
   today: IsoDay;
   /** 0 (Sunday) to 6 */
   firstDayOfWeek: number;
   fiscalMonth: number;
   fiscalDay: number;
}

// the fiscal year start in a year: a day past the month's end is the month's last day
function fiscalDate(year: number, month: number, day: number): IsoDay {
   return toIso(year, month, Math.min(day, daysInMonth(year, month)));
}

function fiscalYearStart(ctx: ResolveContext): IsoDay {
   const year = parseIso(ctx.today).year;
   const start = fiscalDate(year, ctx.fiscalMonth, ctx.fiscalDay);
   return start > ctx.today ? fiscalDate(year - 1, ctx.fiscalMonth, ctx.fiscalDay) : start;
}

function shift(day: IsoDay, offset: number, unit: string): IsoDay {
   switch(unit) {
   case "week": return addDays(day, 7 * offset);
   case "month": return addMonths(day, offset);
   case "quarter": return addMonths(day, 3 * offset);
   case "year": return addMonths(day, 12 * offset);
   default: return addDays(day, offset);
   }
}

/** The day a bound names on the server's today, null when the bound is not complete. */
export function resolveBound(bound: QuickRangeBoundModel, ctx: ResolveContext): IsoDay | null {
   if(!bound) {
      return null;
   }

   if(!bound.anchor) {
      return parseIso(bound.date) ? bound.date : null;
   }

   const anchor = bound.anchor;
   const offset = bound.offset || 0;
   const unit = bound.unit || "day";

   if(anchor === "today") {
      return shift(ctx.today, offset, unit);
   }

   if(anchor.endsWith("Week")) {
      const start = addDays(ctx.today, -((weekdayOf(ctx.today) - ctx.firstDayOfWeek + 7) % 7));
      return shift(anchor === "startOfWeek" ? start : addDays(start, 6), offset, unit);
   }

   const months = unit === "month" ? offset : unit === "quarter" ? 3 * offset :
      unit === "year" ? 12 * offset : 0;
   const period = anchor.substring(anchor.indexOf("Of") + 2);
   const today = parseIso(ctx.today);
   let base: IsoDay;
   let first = 0;
   let length = 12;

   if(period === "Month") {
      base = startOfMonth(ctx.today);
      length = 1;
   }
   else if(period === "Quarter") {
      base = toIso(today.year, Math.floor((today.month - 1) / 3) * 3 + 1, 1);
      length = 3;
   }
   else if(period === "Year") {
      base = toIso(today.year, 1, 1);
   }
   else {
      base = fiscalYearStart(ctx);

      if(period === "FiscalQuarter") {
         first = 9;

         while(first > 0 && addMonths(base, first) > ctx.today) {
            first -= 3;
         }

         length = 3;
      }
   }

   const day = anchor.startsWith("start") ? addMonths(base, first + months) :
      addDays(addMonths(base, first + months + length), -1);
   return months === 0 ? shift(day, offset, unit) : day;
}

/** Why an entry cannot be saved, apart from its label: an incomplete bound or a reversed one. */
export function rangeProblem(entry: QuickRangeEntryModel, ctx: ResolveContext): string | null {
   if([entry.from, entry.to].some(b => !!b?.anchor && Math.abs(b.offset || 0) > MAX_OFFSET)) {
      return "_#(js:The offset must be between -100000 and 100000.)";
   }

   const from = resolveBound(entry.from, ctx);
   const to = resolveBound(entry.to, ctx);

   if(!from || !to) {
      return "_#(js:Enter a valid date.)";
   }

   return from > to ? "_#(js:From must not be after To.)" : null;
}
