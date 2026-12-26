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
   addDays, DayLimits, daysInMonth, isOutside, isValidParts, IsoDay, parseIso, toIso
} from "./date-field-days";

/** U+00B7 between the quick range name and the dates, U+2013 between the two ends. */
export const MIDDLE_DOT = "\u00B7";
export const EN_DASH = "\u2013";

const DEFAULT_LOCALE = "en-US";

function utcDate(iso: IsoDay): Date {
   const p = parseIso(iso);
   return new Date(Date.UTC(p.year, p.month - 1, p.day));
}

function intl(locale: string, options: Intl.DateTimeFormatOptions): Intl.DateTimeFormat {
   return new Intl.DateTimeFormat(locale || DEFAULT_LOCALE, {...options, timeZone: "UTC"});
}

/** True when the control's format is the default (absent, or the stored default MEDIUM style). */
export function isDefaultFormat(format: string | null | undefined): boolean {
   return format == null || format.trim() === "" || format.trim().toUpperCase() === "MEDIUM";
}

const STYLE_NAMES: {[name: string]: "full" | "long" | "medium" | "short"} = {
   FULL: "full", LONG: "long", MEDIUM: "medium", SHORT: "short"
};

/**
 * Formats a day with the control's own date format: a Java pattern (the letters y, M, d and E
 * with quoted literals), one of the style names FULL, LONG, MEDIUM, SHORT, or the default
 * (MEDIUM, "Sep 3, 2024" in en-US). A pattern with other letters (time fields) falls back to the
 * default.
 */
export function formatDay(iso: IsoDay, format?: string | null, locale?: string): string {
   const p = parseIso(iso);

   if(!p) {
      return "";
   }

   const lc = locale || DEFAULT_LOCALE;
   const fmt = format == null ? "" : format.trim();

   if(isDefaultFormat(fmt)) {
      return intl(lc, {dateStyle: "medium"}).format(utcDate(iso));
   }

   const style = STYLE_NAMES[fmt.toUpperCase()];

   if(style) {
      return intl(lc, {dateStyle: style}).format(utcDate(iso));
   }

   if(/[^yMdEG'\s\W\d_]/.test(fmt.replace(/'[^']*'/g, ""))) {
      return intl(lc, {dateStyle: "medium"}).format(utcDate(iso));
   }

   const date = utcDate(iso);
   let out = "";

   for(let i = 0; i < fmt.length;) {
      const c = fmt[i];

      if(c === "'") {
         const end = fmt.indexOf("'", i + 1);

         if(fmt[i + 1] === "'") {
            out += "'";
            i += 2;
         }
         else if(end < 0) {
            out += fmt.substring(i + 1);
            break;
         }
         else {
            out += fmt.substring(i + 1, end);
            i = end + 1;
         }

         continue;
      }

      if(/[yMdE]/.test(c)) {
         let n = 1;

         while(fmt[i + n] === c) {
            n++;
         }

         out += formatField(c, n, p, date, lc);
         i += n;
         continue;
      }

      out += c;
      i++;
   }

   return out;
}

function formatField(letter: string, count: number, p: {year: number, month: number, day: number},
                     date: Date, locale: string): string
{
   switch(letter) {
   case "y":
      return count === 2 ? String(p.year % 100).padStart(2, "0") : String(p.year).padStart(count, "0");
   case "d":
      return String(p.day).padStart(count, "0");
   case "M":
      if(count >= 4) {
         return intl(locale, {month: "long"}).format(date);
      }
      else if(count === 3) {
         return intl(locale, {month: "short"}).format(date);
      }

      return String(p.month).padStart(count, "0");
   default:
      return intl(locale, {weekday: count >= 4 ? "long" : "short"}).format(date);
   }
}

/** "Tuesday, September 3, 2024", the accessible name of a day cell. */
export function formatFullDate(iso: IsoDay, locale?: string): string {
   return intl(locale, {dateStyle: "full"}).format(utcDate(iso));
}

/** "September 2024", the month heading. */
export function formatMonthHeading(iso: IsoDay, locale?: string): string {
   return intl(locale, {month: "long", year: "numeric"}).format(utcDate(iso));
}

/** The weekday header names starting at {@code firstDayOfWeek} (0 = Sunday). */
export function weekdayNames(firstDayOfWeek: number, locale?: string): string[] {
   // 2024-09-01 was a Sunday
   const names: string[] = [];
   const lc = locale || DEFAULT_LOCALE;

   for(let i = 0; i < 7; i++) {
      const day = addDays("2024-09-01", (firstDayOfWeek + i) % 7);
      const text = intl(lc, {weekday: "short"}).format(utcDate(day));
      names.push(/^en/i.test(lc) ? text.substring(0, 2) : text);
   }

   return names;
}

export function isEnUs(locale?: string): boolean {
   return /^en(-US)?$/i.test(locale || DEFAULT_LOCALE);
}

/**
 * The compact range form (step 3 of the closed-field ladder): a hand-written rule for the
 * default format in en-US only; null otherwise. Same month and year "Sep 3\u20139, 2024";
 * different months of one year "Aug 18\u2013Sep 14, 2024"; different years
 * "Dec 28, 2024\u2013Jan 3, 2025". Never padded with spaces around the dash.
 */
export function compactRange(start: IsoDay, end: IsoDay, format?: string | null,
                             locale?: string): string | null
{
   const a = parseIso(start);
   const b = parseIso(end);

   if(!a || !b || !isDefaultFormat(format) || !isEnUs(locale)) {
      return null;
   }

   const mon = (p: {month: number}) => intl("en-US", {month: "short"}).format(
      new Date(Date.UTC(2024, p.month - 1, 1)));

   if(a.year !== b.year) {
      return mon(a) + " " + a.day + ", " + a.year + EN_DASH + mon(b) + " " + b.day + ", " + b.year;
   }

   if(a.month !== b.month) {
      return mon(a) + " " + a.day + EN_DASH + mon(b) + " " + b.day + ", " + b.year;
   }

   return mon(a) + " " + a.day + EN_DASH + b.day + ", " + b.year;
}

/** The long form of the summary: "start \u2013 end", the start alone when there is no end. */
export function longRange(start: IsoDay | null, end: IsoDay | null, format?: string | null,
                          locale?: string): string
{
   if(!start) {
      return "";
   }

   const s = formatDay(start, format, locale);
   return end ? s + " " + EN_DASH + " " + formatDay(end, format, locale) : s;
}

/**
 * Locale numeric order of day, month and year, read from the platform ("m/d/y" for en-US).
 */
export function numericOrder(locale?: string): ("d" | "m" | "y")[] {
   const parts = intl(locale, {year: "numeric", month: "numeric", day: "numeric"})
      .formatToParts(new Date(Date.UTC(2001, 10, 22)));
   const order: ("d" | "m" | "y")[] = [];

   for(const part of parts) {
      if(part.type === "day") {
         order.push("d");
      }
      else if(part.type === "month") {
         order.push("m");
      }
      else if(part.type === "year") {
         order.push("y");
      }
   }

   return order.length === 3 ? order : ["m", "d", "y"];
}

/**
 * The entry hint of a date input, "MM/DD/YYYY" or "DD.MM.YYYY": the author's pattern when it is a
 * day, month and year in numbers, else the locale's numeric order.
 */
export function datePlaceholder(format?: string | null, locale?: string): string {
   const fmt = (format || "").trim();

   // a month or weekday name (MMM, ddd) is not a number, and a hint such as DD-MMM-YYYY would
   // read as day first where the typed numbers are not
   if(/^(?:d{1,2}(?!d)|M{1,2}(?!M)|yy|yyyy|[\/.\- ])+$/.test(fmt) &&
      ["d", "M", "y"].every(letter => fmt.includes(letter)))
   {
      return fmt.toUpperCase();
   }

   const lc = locale || DEFAULT_LOCALE;
   const literal = intl(lc, {year: "numeric", month: "numeric", day: "numeric"})
      .formatToParts(new Date(Date.UTC(2001, 10, 22)))
      .find(p => p.type === "literal")?.value.trim();
   const separator = literal === "." || literal === "-" ? literal : "/";

   return numericOrder(lc).map(k => k === "y" ? "YYYY" : k === "m" ? "MM" : "DD")
      .join(separator);
}

function monthNameTable(locale: string): {name: string, month: number}[] {
   const list: {name: string, month: number}[] = [];

   for(let m = 1; m <= 12; m++) {
      const date = new Date(Date.UTC(2024, m - 1, 1));

      for(const style of ["long", "short"] as const) {
         const name = intl(locale, {month: style}).format(date).toLowerCase().replace(/\.$/, "");
         list.push({name, month: m});

         if(style === "short" && name.length > 3) {
            list.push({name: name.substring(0, 3), month: m});
         }
      }
   }

   // the longest names first, so "sept" is not read as "sep"
   return list.sort((x, y) => y.name.length - x.name.length);
}

function monthFromName(word: string, locale: string): number {
   const w = word.toLowerCase().replace(/\.$/, "");
   const hit = monthNameTable(locale).find(e => e.name === w);
   return hit ? hit.month : 0;
}

/**
 * Parses a typed date. Accepted: the displayed format, ISO (2024-09-09), the locale's numeric
 * order (9/9/2024 in en-US) with "/", "-" or "." separators, and month names ("Sep 9, 2024",
 * "September 9 2024", "9 Sep 2024"). Strict: a month or day that does not exist is invalid
 * ("31/13/2024"), and so is a two-digit year. Returns null for anything else.
 */
export function parseTypedDate(text: string, format?: string | null, locale?: string): IsoDay | null {
   const raw = (text || "").trim();

   if(!raw) {
      return null;
   }

   const lc = locale || DEFAULT_LOCALE;

   // what the control itself displays is read first, so a custom day-first format wins over the
   // locale's numeric order
   const shown = matchesDisplayed(raw, format, lc);

   if(shown) {
      return shown;
   }

   let m = /^(\d{4})-(\d{1,2})-(\d{1,2})$/.exec(raw);

   if(m) {
      return build(+m[1], +m[2], +m[3]);
   }

   m = /^(\d{1,2})[\/.\-](\d{1,2})[\/.\-](\d{4})$/.exec(raw);

   if(m) {
      const order = numericOrder(lc).filter(k => k !== "y");
      const nums = [+m[1], +m[2]];
      const v = {d: 0, m: 0};
      order.forEach((k, i) => v[k as "d" | "m"] = nums[i]);
      return build(+m[3], v.m, v.d);
   }

   m = /^(\d{4})[\/.](\d{1,2})[\/.](\d{1,2})$/.exec(raw);

   if(m) {
      return build(+m[1], +m[2], +m[3]);
   }

   // "Sep 9, 2024", "September 9 2024"
   m = /^(\p{L}+)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\s*,?\s*(\d{4})$/u.exec(raw);

   if(m) {
      const month = monthFromName(m[1], lc);
      return month ? build(+m[3], month, +m[2]) : null;
   }

   // "9 Sep 2024", "9 September, 2024"
   m = /^(\d{1,2})(?:st|nd|rd|th)?\s+(\p{L}+)\.?\s*,?\s*(\d{4})$/u.exec(raw);

   if(m) {
      const month = monthFromName(m[2], lc);
      return month ? build(+m[3], month, +m[1]) : null;
   }

   return null;
}

function build(year: number, month: number, day: number): IsoDay | null {
   return isValidParts(year, month, day) ? toIso(year, month, day) : null;
}

function escapeRegExp(text: string): string {
   return text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

/** The alternation that matches one of the names, the longest first, with an optional dot. */
function namePattern(names: string[]): string {
   const unique = Array.from(new Set(names.map(n => n.replace(/\.$/, ""))));
   unique.sort((a, b) => b.length - a.length);
   return "(" + unique.map(escapeRegExp).join("|") + ")\\.?";
}

/** The digits of a locale ("0" to "9" unless it writes others). */
function toAsciiDigits(text: string, locale: string): string {
   const format = new Intl.NumberFormat(locale, {useGrouping: false});

   for(let i = 0; i < 10; i++) {
      const digit = format.format(i);

      if(digit !== String(i)) {
         text = text.split(digit).join(String(i));
      }
   }

   return text;
}

/**
 * Parses a value shown with a locale style (FULL, LONG, MEDIUM, SHORT or the default), using the
 * same parts the display is made of, so every locale reads back what it shows.
 */
function matchesStyle(raw: string, style: "full" | "long" | "medium" | "short",
                      locale: string): IsoDay | null
{
   const formatter = intl(locale, {dateStyle: style});

   // only calendars with the Gregorian months and days can be read back; another one (the
   // Persian calendar) would give a different day without an error
   if(!["gregory", "iso8601", "buddhist"].includes(formatter.resolvedOptions().calendar)) {
      return null;
   }

   const partsOf = (month: number, day: number) =>
      formatter.formatToParts(new Date(Date.UTC(2024, month, day)));
   const months: string[] = [];
   const weekdays: string[] = [];

   for(let m = 0; m < 12; m++) {
      months.push(partsOf(m, 22).find(p => p.type === "month").value);
   }

   for(let d = 1; d <= 7; d++) {
      weekdays.push(partsOf(0, d).find(p => p.type === "weekday")?.value);
   }

   const numericMonth = /^\d+$/.test(toAsciiDigits(months[0], locale));
   const fields: string[] = [];
   let source = "";
   // calendars such as the Buddhist one number the years differently
   const yearOffset = +toAsciiDigits(intl(locale, {year: "numeric"})
      .formatToParts(new Date(Date.UTC(2024, 5, 15))).find(p => p.type === "year").value,
      locale) - 2024 || 0;

   for(const part of partsOf(10, 22)) {
      if(part.type === "year") {
         fields.push("y");
         source += toAsciiDigits(part.value, locale).length === 2 ?
            "(\\d{2}|\\d{4})" : "(\\d{4})";
      }
      else if(part.type === "month") {
         fields.push("M");
         source += numericMonth ? "(\\d{1,2})" : namePattern(months);
      }
      else if(part.type === "day") {
         fields.push("d");
         source += "(\\d{1,2})";
      }
      else if(part.type === "weekday") {
         fields.push("E");
         source += namePattern(weekdays);
      }
      else {
         source += part.value.split(/\s+/).map(escapeRegExp).join("\\s*");
      }
   }

   const m = new RegExp("^" + source + "$", "iu").exec(toAsciiDigits(raw, locale));

   if(!m) {
      return null;
   }

   let year = 0;
   let month = 0;
   let day = 0;

   fields.forEach((field, i) => {
      const value = m[i + 1];

      if(field === "y") {
         if(value.length === 2) {
            // the year of 1970-2069 with these last two digits, in the locale's numbering
            const base = 1970 + yearOffset;
            year = base + ((+value - base) % 100 + 100) % 100 - yearOffset;
         }
         else {
            // a typed Gregorian year is kept as it is
            const local = Math.abs(+value - 2024 - yearOffset) < Math.abs(+value - 2024);
            year = local ? +value - yearOffset : +value;
         }
      }
      else if(field === "d") {
         day = +value;
      }
      else if(field === "M") {
         month = numericMonth ? +value : months.findIndex(
            n => n.replace(/\.$/, "").toLowerCase() === value.toLowerCase()) + 1;
      }
   });

   return build(year, month, day);
}

/**
 * Parses a typed value against the control's own Java pattern (y, M, d, E and quoted literals), so
 * a custom format such as "dd-MM-yy" accepts what it displays.
 */
function matchesDisplayed(raw: string, format: string | null | undefined, locale: string): IsoDay | null {
   const style = isDefaultFormat(format) ? "medium" : STYLE_NAMES[format.trim().toUpperCase()];

   if(style) {
      return matchesStyle(raw, style, locale);
   }

   const fmt = format.trim();
   const fields: string[] = [];
   let source = "";

   for(let i = 0; i < fmt.length;) {
      const c = fmt[i];

      if(c === "'") {
         const end = fmt.indexOf("'", i + 1);
         const lit = end < 0 ? fmt.substring(i + 1) : fmt.substring(i + 1, end);
         source += lit.replace(/[.*+?^\${}()|[\]\\]/g, "\\$&");
         i = end < 0 ? fmt.length : end + 1;
         continue;
      }

      if(/[yMdE]/.test(c)) {
         let n = 1;

         while(fmt[i + n] === c) {
            n++;
         }

         fields.push(c + n);

         if(c === "y") {
            source += n === 2 ? "(\\d{2})" : "(\\d{4})";
         }
         else if(c === "d" || c === "M" && n <= 2) {
            source += "(\\d{1,2})";
         }
         else {
            // the names the pattern displays, which may hold digits ("9\u6708"), then any word
            const names: string[] = [];

            for(let k = 1; k <= 12; k++) {
               const date = new Date(Date.UTC(2024, c === "M" ? k - 1 : 0, c === "M" ? 1 : k));
               names.push(formatField(c, n, {year: 2024, month: k, day: 1}, date, locale));
            }

            source += "(" + names.map(x => escapeRegExp(x.replace(/\.$/, "")))
               .sort((x, y) => y.length - x.length).join("|") + "|\\p{L}+)\\.?";
         }

         i += n;
         continue;
      }

      source += c.replace(/[.*+?^\${}()|[\]\\]/g, "\\$&").replace(/\s+/, "\\s+");
      i++;
   }

   const m = new RegExp("^" + source + "$", "u").exec(raw);

   if(!m) {
      return null;
   }

   let year = 0;
   let month = 0;
   let day = 0;

   fields.forEach((f, i) => {
      const value = m[i + 1];

      if(f[0] === "y") {
         year = f === "y2" ? (+value < 70 ? 2000 + +value : 1900 + +value) : +value;
      }
      else if(f[0] === "d") {
         day = +value;
      }
      else if(f[0] === "M") {
         month = +f.substring(1) <= 2 ? +value : monthFromName(value, locale);
      }
   });

   return build(year, month, day);
}

/** The built-in quick range ids in display order. */
export const QUICK_RANGE_IDS = ["today", "yesterday", "last7days", "last28days", "last30days",
   "thisMonth", "lastMonth", "thisQuarter", "lastQuarter", "thisFiscalQuarter",
   "lastFiscalQuarter", "thisYear", "thisFiscalYear", "lastFiscalYear", "allTime"];

/**
 * The translated label of a built-in quick range; each key appears literally for the catalog.
 * A designer entry's token is its own label.
 */
export function quickRangeLabel(id: string): string {
   switch(id) {
   case "today": return "_#(js:Today)";
   case "yesterday": return "_#(js:Yesterday)";
   case "last7days": return "_#(js:Last 7 days)";
   case "last28days": return "_#(js:Last 28 days)";
   case "last30days": return "_#(js:Last 30 days)";
   case "thisMonth": return "_#(js:This month)";
   case "lastMonth": return "_#(js:Last month)";
   case "thisQuarter": return "_#(js:This quarter)";
   case "lastQuarter": return "_#(js:Last quarter)";
   case "thisFiscalQuarter": return "_#(js:This fiscal quarter)";
   case "lastFiscalQuarter": return "_#(js:Last fiscal quarter)";
   case "thisYear": return "_#(js:This year)";
   case "thisFiscalYear": return "_#(js:This fiscal year)";
   case "lastFiscalYear": return "_#(js:Last fiscal year)";
   case "allTime": return "_#(js:All time)";
   default: return id;
   }
}

/**
 * Fill the numbered placeholders of a message. The catalog hands a "{0}" placeholder to the
 * client as "%s$0" (as it does for every "_#(js:...)" text), so both forms are filled.
 */
export function formatMessage(template: string, ...args: string[]): string {
   return template.replace(/\{(\d+)\}|%s\$(\d+)/g,
      (all, i, j) => args[+(i ?? j)] != null ? args[+(i ?? j)] : all);
}

export type DateRole = "start" | "end" | "single";

/** "Not a valid end date. Type it like Sep 9, 2024, or pick a day." and its variants. */
export function invalidDateMessage(role: DateRole, example: string): string {
   const template = role === "start" ? "_#(js:Not a valid start date. Type it like {0}, or pick a day.)"
      : role === "end" ? "_#(js:Not a valid end date. Type it like {0}, or pick a day.)"
      : "_#(js:Not a valid date. Type it like {0}, or pick a day.)";
   return formatMessage(template, example);
}

export interface Selection {
   start: IsoDay | null;
   end: IsoDay | null;
}

export interface NormalizedSelection extends Selection {
   swapped: boolean;
   /** the day the begin was moved to (first allowed day), null when not moved */
   beginLimitedTo: IsoDay | null;
   /** the day the end was moved to (last allowed day), null when not moved */
   endLimitedTo: IsoDay | null;
   message: string | null;
}

/**
 * The same rules the server applies to a pick: the end before the begin swaps the two, then each
 * end is clamped to the Min/Max. The message follows the server's choice: end limited, else begin
 * limited, else swapped. A begin-only value is only clamped. For Single date the end is ignored.
 */
export function normalizeSelection(sel: Selection, limits: DayLimits, singleDate: boolean,
                                   format?: string | null, locale?: string): NormalizedSelection
{
   let start = sel.start;
   let end = singleDate ? null : sel.end;
   let swapped = false;
   let beginLimitedTo: IsoDay | null = null;
   let endLimitedTo: IsoDay | null = null;

   if(start && end && end < start) {
      [start, end] = [end, start];
      swapped = true;
   }

   const clamp = (day: IsoDay | null): IsoDay | null => {
      if(!day) {
         return day;
      }

      if(limits.min && day < limits.min) {
         return limits.min;
      }

      return limits.max && day > limits.max ? limits.max : day;
   };

   const newStart = clamp(start);
   const newEnd = clamp(end);

   if(newStart !== start) {
      beginLimitedTo = newStart;
   }

   if(newEnd !== end) {
      endLimitedTo = newEnd;
   }

   let message: string | null = null;

   if(endLimitedTo && endLimitedTo === limits.max) {
      message = formatMessage("_#(js:End date limited to {0}, the last allowed date.)",
                              formatDay(endLimitedTo, format, locale));
   }
   else if(beginLimitedTo && beginLimitedTo === limits.min) {
      message = formatMessage("_#(js:Start date limited to {0}, the first allowed date.)",
                              formatDay(beginLimitedTo, format, locale));
   }
   else if(swapped) {
      message = "_#(js:The end was before the start, so the dates were swapped.)";
   }

   return {start: newStart, end: newEnd, swapped, beginLimitedTo, endLimitedTo, message};
}

export interface QuickRangeDef {
   id: string;
   label?: string;
   from: IsoDay;
   to: IsoDay;
   /** false for All time and a fixed-day designer entry */
   live?: boolean;
}

/** A quick range is outside the allowed dates when any of its days is (wholly or partly). */
export function isQuickRangeOutside(range: QuickRangeDef, limits: DayLimits): boolean {
   return isOutside(range.from, limits) || isOutside(range.to, limits);
}

/**
 * The limits note: "Quick ranges after Aug 31, 2024 are outside the allowed dates." when a
 * built-in lies past Max, the "before" variant for Min; null when every enabled range is inside.
 * Max has priority when both apply.
 */
export function limitsNote(ranges: QuickRangeDef[], limits: DayLimits, format?: string | null,
                           locale?: string): string | null
{
   if(limits.max && ranges.some(r => r.to > limits.max)) {
      return formatMessage("_#(js:Quick ranges after {0} are outside the allowed dates.)",
                           formatDay(limits.max, format, locale));
   }

   if(limits.min && ranges.some(r => r.from < limits.min)) {
      return formatMessage("_#(js:Quick ranges before {0} are outside the allowed dates.)",
                           formatDay(limits.min, format, locale));
   }

   return null;
}
