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

import { limitsFromRange, parseIso, toToken, fromToken, weekdayOf, addDays, addMonths, monthGrid }
   from "./date-field-days";
import {
   compactRange, datePlaceholder, EN_DASH, formatDay, formatFullDate, formatMessage, invalidDateMessage,
   isDefaultFormat, limitsNote, normalizeSelection, parseTypedDate, quickRangeLabel
} from "./date-field-format";

// the keys are the English texts; the build replaces _#(js:...) with the translation, a spec sees it raw
const plain = (s: string) => s.replace(/_#\(js:/g, "").replace(/\)$/, "");

describe("date field days and formats", () => {
   it("tokens use a zero-based month: d2024-8-1 is 1 Sep 2024 (G12)", () => {
      expect(toToken("2024-09-01")).toBe("d2024-8-1");
      expect(fromToken("d2024-8-14")).toBe("2024-09-14");
      expect(fromToken("w2024-8-1")).toBeNull();
   });

   it("weekday, week grid and month steps", () => {
      expect(weekdayOf("2024-09-03")).toBe(2);                    // Tuesday
      expect(weekdayOf("1970-01-01")).toBe(4);
      expect(addDays("2024-12-31", 1)).toBe("2025-01-01");
      expect(addMonths("2024-01-31", 1)).toBe("2024-02-29");
      const grid = monthGrid("2024-09-15", 0);
      expect(grid.length).toBe(42);
      expect(grid[0]).toBe("2024-09-01");                         // Sunday first, 1 Sep is a Sunday
      expect(monthGrid("2024-09-15", 1)[0]).toBe("2024-08-26");   // Monday first
   });

   it("H1 compact form of the three pairs with the default format", () => {
      expect(compactRange("2024-09-03", "2024-09-09")).toBe("Sep 3" + EN_DASH + "9, 2024");
      expect(compactRange("2024-08-18", "2024-09-14")).toBe("Aug 18" + EN_DASH + "Sep 14, 2024");
      expect(compactRange("2024-12-28", "2025-01-03"))
         .toBe("Dec 28, 2024" + EN_DASH + "Jan 3, 2025");
   });

   it("H1 the compact form needs the default format and the en-US order", () => {
      expect(compactRange("2024-09-03", "2024-09-09", "MMM d, yyyy")).toBeNull();
      expect(compactRange("2024-09-03", "2024-09-09", "MEDIUM")).not.toBeNull();
      expect(compactRange("2024-09-03", "2024-09-09", null, "de-DE")).toBeNull();
      expect(isDefaultFormat(null)).toBe(true);
      expect(isDefaultFormat("yyyy-MM-dd")).toBe(false);
   });

   it("formats a day with the control's own date format", () => {
      expect(formatDay("2024-09-03")).toBe("Sep 3, 2024");
      expect(formatDay("2024-09-03", "MMM d, yyyy")).toBe("Sep 3, 2024");
      expect(formatDay("2024-09-03", "yyyy-MM-dd")).toBe("2024-09-03");
      expect(formatDay("2024-09-03", "dd/MM/yy")).toBe("03/09/24");
      expect(formatDay("2024-09-03", "EEEE, MMMM d, yyyy")).toBe("Tuesday, September 3, 2024");
      expect(formatDay("2024-09-03", "LONG")).toBe("September 3, 2024");
      expect(formatFullDate("2024-09-03")).toBe("Tuesday, September 3, 2024");
   });

   it("C13 parses the displayed format, ISO, numeric order and month names", () => {
      expect(parseTypedDate("Sep 9, 2024")).toBe("2024-09-09");
      expect(parseTypedDate("September 9 2024")).toBe("2024-09-09");
      expect(parseTypedDate("9 Sep 2024")).toBe("2024-09-09");
      expect(parseTypedDate("2024-09-09")).toBe("2024-09-09");
      expect(parseTypedDate("9/9/2024")).toBe("2024-09-09");
      expect(parseTypedDate("9/14/2024")).toBe("2024-09-14");     // en-US order: month first
      expect(parseTypedDate("14/9/2024", null, "en-GB")).toBe("2024-09-14");
      expect(parseTypedDate("09.09.2024", null, "de-DE")).toBe("2024-09-09");
      expect(parseTypedDate("09-09-24", "dd-MM-yy")).toBe("2024-09-09");
   });

   it("C13 a bad value is invalid: 31/13/2024, a day that does not exist, text", () => {
      expect(parseTypedDate("31/13/2024")).toBeNull();
      expect(parseTypedDate("2/30/2024")).toBeNull();
      expect(parseTypedDate("Foo 9, 2024")).toBeNull();
      expect(parseTypedDate("")).toBeNull();
      expect(parseTypedDate("9/9/24")).toBeNull();
   });

   it("C13 the exact messages of section 10", () => {
      expect(plain(invalidDateMessage("end", "Sep 9, 2024")))
         .toBe("Not a valid end date. Type it like Sep 9, 2024, or pick a day.");
      expect(plain(invalidDateMessage("start", "Sep 9, 2024")))
         .toBe("Not a valid start date. Type it like Sep 9, 2024, or pick a day.");
      expect(plain(invalidDateMessage("single", "Sep 9, 2024")))
         .toBe("Not a valid date. Type it like Sep 9, 2024, or pick a day.");
      expect(formatMessage("{0} and {1}", "a")).toBe("a and {1}");
   });

   it("C15/F4a the catalog form %s$0 is filled like {0}, and no message keeps a placeholder", () => {
      // the catalog hands every "{0}" of a _#(js:...) text to the client as "%s$0"
      expect(formatMessage("Quick ranges after %s$0 are outside the allowed dates.", "Aug 31, 2024"))
         .toBe("Quick ranges after Aug 31, 2024 are outside the allowed dates.");
      expect(formatMessage("%s$0, outside the allowed dates", "Tuesday, September 3, 2024"))
         .toBe("Tuesday, September 3, 2024, outside the allowed dates");
      expect(formatMessage("%s$0 and %s$1 and {0}", "a", "b")).toBe("a and b and a");
      expect(formatMessage("%s$1", "a")).toBe("%s$1");

      const ranges = [{id: "last7days", from: "2024-09-10", to: "2024-09-16"}];
      const limits = {min: "2024-09-12", max: "2024-09-15"};
      const messages = [
         invalidDateMessage("start", "Sep 9, 2024"), invalidDateMessage("end", "Sep 9, 2024"),
         invalidDateMessage("single", "Sep 9, 2024"),
         limitsNote(ranges, {min: null, max: "2024-08-31"}),
         limitsNote(ranges, {min: "2024-09-12", max: null}),
         normalizeSelection({start: "2024-09-10", end: "2024-09-20"}, limits, false).message,
         normalizeSelection({start: "2024-09-01", end: "2024-09-14"}, limits, false).message,
      ];

      for(const m of messages) {
         expect(m).toBeTruthy();
         expect(m).not.toMatch(/\{\d+\}|%s\$\d+/);
      }
   });

   it("D1 quick range labels are the English catalog keys", () => {
      expect(["today", "yesterday", "last7days", "last28days", "last30days", "thisMonth",
              "lastMonth", "thisYear"].map(id => plain(quickRangeLabel(id)))).toEqual(
         ["Today", "Yesterday", "Last 7 days", "Last 28 days", "Last 30 days", "This month",
          "Last month", "This year"]);
   });
});

describe("date field reads back what it shows", () => {
   const locales = ["en-US", "en-GB", "de-DE", "fr-FR", "es-ES", "pt-BR", "ru-RU", "zh-CN",
      "ja-JP", "ko-KR", "th-TH", "ar-EG"];
   const formats = [null, "FULL", "LONG", "MEDIUM", "SHORT"];
   const days = ["2024-01-03", "2024-05-31", "2024-09-03", "2024-12-28"];

   for(const locale of locales) {
      it("in " + locale, () => {
         for(const format of formats) {
            for(const day of days) {
               const shown = formatDay(day, format, locale);
               expect(parseTypedDate(shown, format, locale), format + " " + shown).toBe(day);
            }
         }
      });
   }

   it("never as another day in a calendar that is not Gregorian", () => {
      const shown = formatDay("1969-01-03", null, "fa-IR");
      expect(parseTypedDate(shown, null, "fa-IR")).toBeNull();
   });

   it("in a custom pattern with localized month names", () => {
      const shown = formatDay("2024-09-03", "yyyy MMM d", "zh-CN");
      expect(parseTypedDate(shown, "yyyy MMM d", "zh-CN")).toBe("2024-09-03");
   });
});

describe("date field entry hint", () => {
   it("shows the locale's order, or the author's numeric pattern", () => {
      expect(datePlaceholder(null, "en-US")).toBe("MM/DD/YYYY");
      expect(datePlaceholder(null, "en-GB")).toBe("DD/MM/YYYY");
      expect(datePlaceholder("MEDIUM", "de-DE")).toBe("DD.MM.YYYY");
      expect(datePlaceholder(null, "zh-CN")).toBe("YYYY/MM/DD");
      expect(datePlaceholder("dd-MM-yy", "en-US")).toBe("DD-MM-YY");
      expect(datePlaceholder("MMM d, yyyy", "en-US")).toBe("MM/DD/YYYY");
      // a month name, or a part missing: the locale's order
      for(const format of ["dd-MMM-yyyy", "d MMMM yyyy", "ddd-MM-yyyy", "MM/yyyy"]) {
         expect(datePlaceholder(format, "en-US"), format).toBe("MM/DD/YYYY");
      }
   });

   it("can be typed as it reads", () => {
      const formats = [null, "SHORT", "LONG", "dd-MM-yy", "yyyy/M/d", "MMM d, yyyy",
         "dd-MMM-yyyy", "MM/yyyy"];

      for(const locale of ["en-US", "en-GB", "de-DE", "fr-FR", "zh-CN", "ko-KR", "ar-EG", "fa-IR"]) {
         for(const format of formats) {
            const typed = datePlaceholder(format, locale).replace("YYYY", "2024")
               .replace("YY", "24").replace(/MM|M/, "04").replace(/DD|D/, "03");
            expect(parseTypedDate(typed, format, locale), locale + " " + typed)
               .toBe("2024-04-03");
         }
      }
   });
});

describe("date field clamp, swap and limits (C13, C14, C15)", () => {
   const limits = {min: "2024-01-01", max: "2024-12-31"};

   it("C13 an end before the begin swaps the two and says so", () => {
      const r = normalizeSelection({start: "2024-09-09", end: "2024-09-03"}, {min: null, max: null}, false);
      expect(r.start).toBe("2024-09-03");
      expect(r.end).toBe("2024-09-09");
      expect(r.swapped).toBe(true);
      expect(plain(r.message)).toBe("The end was before the start, so the dates were swapped.");
   });

   it("C14 a range partly past Max is clamped and the clamp message names the last allowed date", () => {
      const r = normalizeSelection({start: "2024-12-20", end: "2025-02-01"}, limits, false);
      expect(r.end).toBe("2024-12-31");
      expect(r.endLimitedTo).toBe("2024-12-31");
      expect(plain(r.message)).toBe("End date limited to Dec 31, 2024, the last allowed date.");
   });

   it("C14 a begin before Min is clamped with the start variant", () => {
      const r = normalizeSelection({start: "2023-11-01", end: "2024-02-01"}, limits, false);
      expect(r.start).toBe("2024-01-01");
      expect(plain(r.message)).toBe("Start date limited to Jan 1, 2024, the first allowed date.");
   });

   it("C14 inside the limits nothing changes and there is no message", () => {
      const r = normalizeSelection({start: "2024-03-01", end: "2024-03-09"}, limits, false);
      expect(r.message).toBeNull();
      expect(r.swapped).toBe(false);
   });

   it("single date ignores an end and is clamped", () => {
      const r = normalizeSelection({start: "2025-03-01", end: "2025-03-09"}, limits, true);
      expect(r.start).toBe("2024-12-31");
      expect(r.end).toBeNull();
   });

   it("C15 the limits note names Max when a quick range lies past it", () => {
      const ranges = [{id: "today", from: "2024-09-17", to: "2024-09-17"},
                      {id: "last7days", from: "2024-09-10", to: "2024-09-16"}];
      expect(plain(limitsNote(ranges, {min: null, max: "2024-08-31"})))
         .toBe("Quick ranges after Aug 31, 2024 are outside the allowed dates.");
      expect(plain(limitsNote(ranges, {min: "2024-09-12", max: null})))
         .toBe("Quick ranges before Sep 12, 2024 are outside the allowed dates.");
      expect(limitsNote(ranges, {min: null, max: null})).toBeNull();
      expect(limitsNote(ranges, {min: null, max: "2025-01-01"})).toBeNull();
   });

   it("limits come from the model range: zero-based month, -1 means none", () => {
      expect(limitsFromRange({minYear: 2024, minMonth: 0, minDay: 5, maxYear: 2024, maxMonth: 11,
                              maxDay: 20})).toEqual({min: "2024-01-05", max: "2024-12-20"});
      expect(limitsFromRange({minYear: -1, minMonth: -1, maxYear: 2024, maxMonth: 1}))
         .toEqual({min: null, max: "2024-02-29"});
      expect(parseIso("2024-02-30")).toBeNull();
   });
});
