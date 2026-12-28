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

import { addDays, addMonths, DayLimits, IsoDay, isOutside, monthDiff, startOfMonth } from "./date-field-days";
import { QuickRangeDef } from "./date-field-format";

/** What the panel shows or commits: the dates and the live quick range token (null = fixed dates). */
export interface DateValue {
   start: IsoDay | null;
   end: IsoDay | null;
   token: string | null;
}

export const EMPTY_VALUE: DateValue = {start: null, end: null, token: null};

export interface PickResult {
   value: DateValue;
   /** a Single date pick, or the second pick of a range */
   complete: boolean;
}

/** The input of a Date range the user is editing. */
export type RangeEnd = "start" | "end";

/**
 * The picking rules. Single date: the pick is the value. Date range: the first click is the
 * begin, the second the end (a second click on an earlier day makes it the begin and the old
 * begin the end); a click after a complete range starts a new range (begin = that day, end
 * cleared). Every hand pick drops the token.
 *
 * With an `end` (the user is in that input) the pick replaces only that end. A pick on the far
 * side of the other end clears the other end instead of swapping the two.
 */
export function pickDay(value: DateValue, day: IsoDay, singleDate: boolean,
                        end: RangeEnd = null): PickResult
{
   if(singleDate) {
      return {value: {start: day, end: null, token: null}, complete: true};
   }

   if(end === "start") {
      const kept = value.end && day <= value.end ? value.end : null;
      return {value: {start: day, end: kept, token: null}, complete: !!kept};
   }

   if(end === "end") {
      const kept = value.start && day >= value.start ? value.start : null;
      return {value: {start: kept, end: day, token: null}, complete: !!kept};
   }

   if(value.start && !value.end) {
      const earlier = day < value.start;
      return {
         value: {start: earlier ? day : value.start, end: earlier ? value.start : day, token: null},
         complete: true
      };
   }

   return {value: {start: day, end: null, token: null}, complete: false};
}

export function sameValue(a: DateValue, b: DateValue): boolean {
   return (a.start || null) === (b.start || null) && (a.end || null) === (b.end || null) &&
      (a.token || null) === (b.token || null);
}

/** The value the Single date mode holds: one day, no end. */
export function isComplete(value: DateValue, singleDate: boolean): boolean {
   return !!value.start && (singleDate || !!value.end);
}

/**
 * Apply is enabled when the range is complete, valid and different from the committed value.
 * "Different" compares the dates and the token together.
 */
export function canApply(pending: DateValue, committed: DateValue, singleDate: boolean,
                         invalid: boolean): boolean
{
   return !invalid && isComplete(pending, singleDate) && !sameValue(pending, committed);
}

/** The quick-range row selected: the token, "custom" for hand dates, null for nothing. */
export function selectedRow(value: DateValue): string | null {
   if(value.token) {
      return value.token;
   }

   return value.start || value.end ? "custom" : null;
}

/** The quick range matching a value of dates only (for a restored selection), else null. */
export function matchQuickRange(value: DateValue, ranges: QuickRangeDef[]): string | null {
   const hit = ranges.find(r => r.from === value.start && r.to === value.end);
   return hit ? hit.id : null;
}

/** Keys that move the grid focus: returns the new focus day or null for a key that does not move. */
export function moveFocus(day: IsoDay, key: string, shift: boolean, firstDayOfWeek: number,
                          weekday: (d: IsoDay) => number): IsoDay | null
{
   switch(key) {
   case "ArrowLeft": return addDays(day, -1);
   case "ArrowRight": return addDays(day, 1);
   case "ArrowUp": return addDays(day, -7);
   case "ArrowDown": return addDays(day, 7);
   case "Home": return addDays(day, -((weekday(day) - firstDayOfWeek + 7) % 7));
   case "End": return addDays(day, 6 - ((weekday(day) - firstDayOfWeek + 7) % 7));
   case "PageUp": return addMonths(day, shift ? -12 : -1);
   case "PageDown": return addMonths(day, shift ? 12 : 1);
   default: return null;
   }
}

/**
 * The first visible month so that {@code day} is visible: unchanged when it is already shown,
 * else the month of the day (at the left of the view; at the right with two months going forward).
 */
export function viewFor(day: IsoDay, firstShown: IsoDay, months: number): IsoDay {
   const diff = monthDiff(firstShown, day);

   if(diff < 0) {
      return startOfMonth(day);
   }

   if(diff >= months) {
      return startOfMonth(addMonths(day, -(months - 1)));
   }

   return startOfMonth(firstShown);
}

/** The month arrows: previous is disabled only when no month exists before Min, next after Max. */
export function arrowState(firstShown: IsoDay, months: number, limits: DayLimits):
   {prevDisabled: boolean, nextDisabled: boolean}
{
   const first = startOfMonth(firstShown);
   const last = startOfMonth(addMonths(first, months - 1));

   return {
      prevDisabled: !!limits.min && monthDiff(limits.min, first) <= 0,
      nextDisabled: !!limits.max && monthDiff(last, limits.max) <= 0
   };
}

/** A day that cannot be picked (outside Min/Max). */
export function isLimited(day: IsoDay, limits: DayLimits): boolean {
   return isOutside(day, limits);
}

/**
 * The day that takes focus when the panel opens: the selected day, else today pulled into
 * Min/Max (old data opens on its last day, not on months where every day is disabled), else the
 * first day of the month.
 */
export function initialFocusDay(value: DateValue, today: IsoDay | null,
                                limits: DayLimits): IsoDay
{
   if(value.start) {
      return value.start;
   }

   if(!today) {
      return startOfMonth("2000-01-01");
   }

   if(limits.max && today > limits.max) {
      return limits.max;
   }

   return limits.min && today < limits.min ? limits.min : today;
}

/**
 * The first visible month when the panel opens. It is the month of the focus day, except that
 * with today after Max the last month goes at the right of the view, so that the earlier months
 * shown with it have days to pick (never a month before Min).
 */
export function initialViewMonth(value: DateValue, today: IsoDay | null, limits: DayLimits,
                                 months: number): IsoDay
{
   const focus = initialFocusDay(value, today, limits);

   if(value.start || !today || !limits.max || today <= limits.max) {
      return startOfMonth(focus);
   }

   const first = startOfMonth(addMonths(focus, -(months - 1)));
   return limits.min && monthDiff(limits.min, first) < 0 ? startOfMonth(limits.min) : first;
}
