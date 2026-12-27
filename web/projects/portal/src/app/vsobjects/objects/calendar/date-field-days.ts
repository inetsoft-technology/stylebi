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

/**
 * Pure day helpers of the Date field (Bug #85437). A day is an ISO string "yyyy-MM-dd" and is
 * zone-less: nothing here reads the browser's clock or zone, so the server's today (sent in the
 * model) is the only "today".
 */
export type IsoDay = string;

export interface DayParts {
   year: number;
   month: number; // 1-12
   day: number;   // 1-31
}

export function isLeapYear(year: number): boolean {
   return year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
}

export function daysInMonth(year: number, month: number): number {
   return [31, isLeapYear(year) ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][month - 1];
}

export function isValidParts(year: number, month: number, day: number): boolean {
   return Number.isInteger(year) && Number.isInteger(month) && Number.isInteger(day) &&
      year >= 1 && year <= 9999 && month >= 1 && month <= 12 && day >= 1 &&
      day <= daysInMonth(year, month);
}

function pad(n: number, size: number): string {
   return String(n).padStart(size, "0");
}

export function toIso(year: number, month: number, day: number): IsoDay {
   return pad(year, 4) + "-" + pad(month, 2) + "-" + pad(day, 2);
}

export function parseIso(iso: IsoDay | null | undefined): DayParts | null {
   const m = typeof iso === "string" ? /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso) : null;

   if(!m) {
      return null;
   }

   const parts = {year: +m[1], month: +m[2], day: +m[3]};
   return isValidParts(parts.year, parts.month, parts.day) ? parts : null;
}

/** The server's stored token for a day: "d<year>-<month0>-<day>" (zero-based month). */
export function toToken(iso: IsoDay): string {
   const p = parseIso(iso);
   return "d" + p.year + "-" + (p.month - 1) + "-" + p.day;
}

export function fromToken(token: string): IsoDay | null {
   const m = /^d(\d{1,4})-(\d{1,2})-(\d{1,2})$/.exec(token || "");

   if(!m || !isValidParts(+m[1], +m[2] + 1, +m[3])) {
      return null;
   }

   return toIso(+m[1], +m[2] + 1, +m[3]);
}

export function compareDays(a: IsoDay, b: IsoDay): number {
   return a < b ? -1 : a > b ? 1 : 0;
}

/** Days since 1970-01-01 (proleptic Gregorian), exact integer arithmetic. */
function toEpochDay(p: DayParts): number {
   return Math.round(Date.UTC(p.year, p.month - 1, p.day) / 86400000);
}

export function fromEpochDay(n: number): IsoDay {
   const d = new Date(n * 86400000);
   return toIso(d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate());
}

export function addDays(iso: IsoDay, n: number): IsoDay {
   return fromEpochDay(toEpochDay(parseIso(iso)) + n);
}

/** Moves by whole months and keeps the day when the target month has it, else its last day. */
export function addMonths(iso: IsoDay, n: number): IsoDay {
   const p = parseIso(iso);
   const index = p.year * 12 + (p.month - 1) + n;
   const year = Math.floor(index / 12);
   const month = index - year * 12 + 1;
   return toIso(year, month, Math.min(p.day, daysInMonth(year, month)));
}

export function startOfMonth(iso: IsoDay): IsoDay {
   const p = parseIso(iso);
   return toIso(p.year, p.month, 1);
}

export function endOfMonth(iso: IsoDay): IsoDay {
   const p = parseIso(iso);
   return toIso(p.year, p.month, daysInMonth(p.year, p.month));
}

/** 0 = Sunday ... 6 = Saturday */
export function weekdayOf(iso: IsoDay): number {
   return ((toEpochDay(parseIso(iso)) % 7) + 11) % 7; // 1970-01-01 was a Thursday (4)
}

export function sameMonth(a: IsoDay, b: IsoDay): boolean {
   return a.substring(0, 7) === b.substring(0, 7);
}

/** Months between the first days of two days (b - a). */
export function monthDiff(a: IsoDay, b: IsoDay): number {
   const pa = parseIso(a);
   const pb = parseIso(b);
   return (pb.year - pa.year) * 12 + (pb.month - pa.month);
}

/**
 * The 42 days (six week rows) of the month grid of the month holding {@code anyDay}; the days
 * before and after the month are the neighbouring months' days. {@code firstDayOfWeek} is 0 for
 * Sunday ... 6 for Saturday.
 */
export function monthGrid(anyDay: IsoDay, firstDayOfWeek: number): IsoDay[] {
   const first = startOfMonth(anyDay);
   const lead = (weekdayOf(first) - firstDayOfWeek + 7) % 7;
   const start = addDays(first, -lead);
   const days: IsoDay[] = [];

   for(let i = 0; i < 42; i++) {
      days.push(addDays(start, i));
   }

   return days;
}

/** Limits of the selectable days, each side optional. */
export interface DayLimits {
   min: IsoDay | null;
   max: IsoDay | null;
}

export interface RangeModelLike {
   minYear: number;
   minMonth: number;
   minDay?: number;
   maxYear: number;
   maxMonth: number;
   maxDay?: number;
}

/**
 * The first and last allowed day from the model's range (zero-based months; -1 means no limit; a
 * missing day means the first or last day of that month).
 */
export function limitsFromRange(range: RangeModelLike | null | undefined): DayLimits {
   const limits: DayLimits = {min: null, max: null};

   if(!range) {
      return limits;
   }

   if(range.minYear != null && range.minYear > 0 && range.minMonth != null && range.minMonth >= 0) {
      const y = range.minYear;
      const m = range.minMonth + 1;
      const d = range.minDay != null && range.minDay > 0 ? range.minDay : 1;
      limits.min = isValidParts(y, m, d) ? toIso(y, m, d) : null;
   }

   if(range.maxYear != null && range.maxYear > 0 && range.maxMonth != null && range.maxMonth >= 0) {
      const y = range.maxYear;
      const m = range.maxMonth + 1;
      const d = range.maxDay != null && range.maxDay > 0 ? range.maxDay : daysInMonth(y, m);
      limits.max = isValidParts(y, m, d) ? toIso(y, m, d) : null;
   }

   return limits;
}

export function isOutside(day: IsoDay, limits: DayLimits): boolean {
   return !!limits && (!!limits.min && day < limits.min || !!limits.max && day > limits.max);
}
