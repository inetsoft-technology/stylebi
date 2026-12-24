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
 * Summaries of the schedule and action rows (Redmine #85302, criteria C13, S-*, AS-*). Every expected
 * text is the one of the issue's Design table, not read from the builder.
 */
import { describe, expect, it } from "vitest";
import {
   actionSummary,
   conditionSummary,
   ConditionSummaryContext,
   describeDays,
   defaultSummaryLabels,
   describeMonths,
   fillTemplate,
   formatClock,
   SummaryLabels,
   zoneText
} from "./schedule-row-summary";
import {
   TimeConditionModel,
   TimeConditionType
} from "../../../../../../shared/schedule/model/time-condition-model";
import { GeneralActionModel } from "../../../../../../shared/schedule/model/general-action-model";

const EN: SummaryLabels = {
   daily: "Daily", weekly: "Weekly", monthly: "Monthly", hourly: "Hourly", runOnce: "Run Once",
   chained: "Chained", custom: "Custom", backup: "Backup", batch: "Batch",
   everyDays: "every {0} days", everyWeeks: "every {0} weeks", everyHours: "every {0} hours",
   everyHour: "every hour", everyMonth: "every month", weekdaysOnly: "weekdays only",
   lastDay: "last day", afterTask: "after \u201c{0}\u201d", noDays: "no days chosen",
   noDay: "no day chosen", noMonths: "no months chosen", noTask: "no task chosen",
   noStartTime: "no start time", noDelivery: "no delivery", noDashboard: "No dashboard chosen",
   notify: "Notify {0}", emailTo: "Email to {0}", saveToDisk: "Save to disk", nFiles: "{0} files",
   am: "AM", pm: "PM",
   weekdayNames: ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"],
   monthNames: ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"],
   monthDays: ["1st", "2nd", "3rd", "4th", "5th", "6th", "7th", "8th", "9th", "10th", "11th",
               "12th", "13th", "14th", "15th", "16th", "17th", "18th", "19th", "20th", "21st",
               "22nd", "23rd", "24th", "25th", "26th", "27th", "28th", "29th",
               "Day before last day", "last day"],
   monthWeeks: ["1st", "2nd", "3rd", "4th", "5th"]
};

const ZONE = "Eastern Standard Time";

function ctx(overrides: Partial<ConditionSummaryContext> = {}): ConditionSummaryContext {
   return {
      labels: EN,
      twelveHour: false,
      startTimeEnabled: true,
      timeRanges: [],
      startTimeCleared: () => false,
      offsetOf: () => -5 * 3600000,
      taskLabel: (name) => name,
      ...overrides
   };
}

function time(overrides: Partial<TimeConditionModel>): TimeConditionModel {
   return {
      conditionType: "TimeCondition", label: "x", type: TimeConditionType.EVERY_DAY,
      hour: 1, minute: 30, second: 0, hourEnd: 18, minuteEnd: 0, secondEnd: 0,
      interval: 1, hourlyInterval: 1, weekdayOnly: false,
      daysOfWeek: [1, 2, 3, 4, 5, 6, 7], monthsOfYear: [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11],
      monthlyDaySelected: true, dayOfMonth: 15, weekOfMonth: 2, dayOfWeek: 3,
      timeZone: "America/New_York", timeZoneLabel: ZONE + " (local time zone)",
      ...overrides
   };
}

const text = (c: any, context = ctx()) => conditionSummary(c, context).text;

describe("schedule row summary (S-*)", () => {
   describe("shape (S-sep)", () => {
      it("joins the parts with a middle dot and the first token is the lead", () => {
         const s = conditionSummary(time({}), ctx());
         expect(s.lead).toBe("Daily");
         expect(s.text).toBe("Daily \u00b7 01:30 \u00b7 " + ZONE);
         expect(s.rest).toBe("01:30 \u00b7 " + ZONE);
      });
   });

   describe("Daily (S-D1..D3)", () => {
      it("omits an interval of 1: every 1 day is never shown", () => {
         expect(text(time({interval: 1}))).toBe("Daily \u00b7 01:30 \u00b7 " + ZONE);
         expect(text(time({interval: 1}))).not.toContain("every 1");
      });

      it("shows every 2 days", () => {
         expect(text(time({interval: 2}))).toBe("Daily \u00b7 every 2 days \u00b7 01:30 \u00b7 " + ZONE);
      });

      it("shows weekdays only", () => {
         expect(text(time({weekdayOnly: true, interval: 3})))
            .toBe("Daily \u00b7 weekdays only \u00b7 01:30 \u00b7 " + ZONE);
      });

      it("drops only the interval part when the stepper value cannot be parsed (C4)", () => {
         expect(text(time({interval: NaN}))).toBe("Daily \u00b7 01:30 \u00b7 " + ZONE);
         expect(text(time({interval: null}))).toBe("Daily \u00b7 01:30 \u00b7 " + ZONE);
      });
   });

   describe("Weekly (S-W1..W3)", () => {
      it("all seven days read Sun\u2013Sat", () => {
         expect(text(time({type: TimeConditionType.EVERY_WEEK, hour: 1, minute: 5})))
            .toBe("Weekly \u00b7 Sun\u2013Sat \u00b7 01:05 \u00b7 " + ZONE);
      });

      it("Monday to Friday every 2 weeks", () => {
         expect(text(time({type: TimeConditionType.EVERY_WEEK, interval: 2, hour: 8, minute: 0,
                           daysOfWeek: [2, 3, 4, 5, 6]})))
            .toBe("Weekly \u00b7 every 2 weeks \u00b7 Mon\u2013Fri \u00b7 08:00 \u00b7 " + ZONE);
      });

      it("two days are listed, separate days are listed, three in a row shorten", () => {
         expect(describeDays([2, 3], EN.weekdayNames, EN.noDays)).toBe("Mon, Tue");
         expect(describeDays([2, 4, 6], EN.weekdayNames, EN.noDays)).toBe("Mon, Wed, Fri");
         expect(describeDays([2, 3, 4], EN.weekdayNames, EN.noDays)).toBe("Mon\u2013Wed");
         expect(describeDays([1, 2, 3, 4, 5, 6, 7], EN.weekdayNames, EN.noDays)).toBe("Sun\u2013Sat");
      });

      it("a run does not wrap from Saturday to Sunday", () => {
         expect(describeDays([7, 1], EN.weekdayNames, EN.noDays)).toBe("Sun, Sat");
         expect(describeDays([6, 7, 1], EN.weekdayNames, EN.noDays)).toBe("Sun, Fri, Sat");
      });

      it("no weekday ticked reads no days chosen in its normal position", () => {
         expect(text(time({type: TimeConditionType.EVERY_WEEK, hour: 1, minute: 5, daysOfWeek: []})))
            .toBe("Weekly \u00b7 no days chosen \u00b7 01:05 \u00b7 " + ZONE);
      });

      it("interval 1 is omitted", () => {
         expect(text(time({type: TimeConditionType.EVERY_WEEK, interval: 1})))
            .not.toContain("every");
      });
   });

   describe("Monthly (S-M1..M3)", () => {
      const monthly = (o: Partial<TimeConditionModel>) =>
         time({type: TimeConditionType.EVERY_MONTH, hour: 6, minute: 0, ...o});

      it("day mode with all twelve months", () => {
         expect(text(monthly({}))).toBe("Monthly \u00b7 15th \u00b7 every month \u00b7 06:00 \u00b7 " + ZONE);
      });

      it("Jan\u2013Jun for a run of six months, a list for separate months", () => {
         expect(describeMonths([0, 1, 2, 3, 4, 5], EN.monthNames, EN.noMonths, EN.everyMonth))
            .toBe("Jan\u2013Jun");
         expect(describeMonths([0, 3, 6, 9], EN.monthNames, EN.noMonths, EN.everyMonth))
            .toBe("Jan, Apr, Jul, Oct");
         expect(describeMonths([0, 1], EN.monthNames, EN.noMonths, EN.everyMonth)).toBe("Jan, Feb");
      });

      it("the list sorts and does not repeat a month", () => {
         expect(describeMonths([9, 0, 0, 3, 6], EN.monthNames, EN.noMonths, EN.everyMonth))
            .toBe("Jan, Apr, Jul, Oct");
      });

      it("week mode reads 2nd Tue", () => {
         expect(text(monthly({monthlyDaySelected: false, weekOfMonth: 2, dayOfWeek: 3})))
            .toBe("Monthly \u00b7 2nd Tue \u00b7 every month \u00b7 06:00 \u00b7 " + ZONE);
      });

      it("the last day reads last day", () => {
         expect(text(monthly({dayOfMonth: TimeConditionType.LAST_DAY_OF_MONTH, monthsOfYear: [0, 3, 6, 9]})))
            .toBe("Monthly \u00b7 last day \u00b7 Jan, Apr, Jul, Oct \u00b7 06:00 \u00b7 " + ZONE);
      });

      it("no day (day mode) reads no day chosen", () => {
         expect(text(monthly({dayOfMonth: null}))).toContain("Monthly \u00b7 no day chosen \u00b7");
      });

      it("week mode with no week or no weekday reads no day chosen", () => {
         expect(text(monthly({monthlyDaySelected: false, weekOfMonth: null, dayOfWeek: 3})))
            .toContain("Monthly \u00b7 no day chosen \u00b7");
         expect(text(monthly({monthlyDaySelected: false, weekOfMonth: 2, dayOfWeek: null})))
            .toContain("Monthly \u00b7 no day chosen \u00b7");
      });

      it("no month reads no months chosen in its normal position", () => {
         expect(text(monthly({monthsOfYear: []})))
            .toBe("Monthly \u00b7 15th \u00b7 no months chosen \u00b7 06:00 \u00b7 " + ZONE);
      });
   });

   describe("Hourly (S-H1)", () => {
      const hourly = (o: Partial<TimeConditionModel>) => time({
         type: TimeConditionType.EVERY_HOUR, hour: 8, minute: 0, hourEnd: 18, minuteEnd: 0,
         hourlyInterval: 2, daysOfWeek: [2, 3, 4, 5, 6], ...o
      });

      it("Monday to Friday, a time range and every 2 hours", () => {
         expect(text(hourly({})))
            .toBe("Hourly \u00b7 Mon\u2013Fri \u00b7 08:00\u201318:00 \u00b7 every 2 hours \u00b7 " + ZONE);
      });

      it("an interval of 1 reads every hour", () => {
         expect(text(hourly({hourlyInterval: 1}))).toContain("\u00b7 every hour \u00b7");
      });

      it("no weekday reads no days chosen", () => {
         expect(text(hourly({daysOfWeek: []})))
            .toBe("Hourly \u00b7 no days chosen \u00b7 08:00\u201318:00 \u00b7 every 2 hours \u00b7 " + ZONE);
      });
   });

   describe("Run Once (S-R1)", () => {
      // 2026-12-31 23:30 in a zone five hours behind UTC
      const date = Date.UTC(2026, 11, 31, 23, 30) + 5 * 3600000;
      const once = (o: Partial<TimeConditionModel> = {}) =>
         time({type: TimeConditionType.AT, date, hour: -1, minute: -1, ...o});

      it("reads the date in the locale short format and the time from the stored date in its zone", () => {
         const short = new Date(2026, 11, 31).toLocaleDateString();
         expect(text(once())).toBe("Run Once \u00b7 " + short + " \u00b7 23:30 \u00b7 " + ZONE);
      });

      it("reads the time in the row's own zone, not the viewer's", () => {
         const short = new Date(2027, 0, 1).toLocaleDateString();
         expect(text(once(), ctx({offsetOf: () => 0})))
            .toBe("Run Once \u00b7 " + short + " \u00b7 04:30 \u00b7 " + ZONE);
      });

      it("a cleared time reads no start time", () => {
         expect(text(once(), ctx({startTimeCleared: () => true}))).toContain("\u00b7 no start time \u00b7");
      });
   });

   describe("Chained (S-C1)", () => {
      it("names the task with its readable label", () => {
         expect(text({conditionType: "CompletionCondition", label: "x", taskName: "nightly"},
                     ctx({taskLabel: () => "Nightly load"})))
            .toBe("Chained \u00b7 after \u201cNightly load\u201d");
      });

      it("no task reads no task chosen, and has no zone", () => {
         expect(text({conditionType: "CompletionCondition", label: "x", taskName: null}))
            .toBe("Chained \u00b7 no task chosen");
      });
   });

   describe("Custom (S-U1)", () => {
      it("keeps the label from the server unchanged", () => {
         expect(text({conditionType: "UserCondition", label: "Run when file arrives"}))
            .toBe("Custom \u00b7 Run when file arrives");
      });
   });

   describe("time of day (S-T1, S-T2, DR13)", () => {
      it("a time range replaces the clock time with its label", () => {
         expect(text(time({timeRange: {name: "morning", label: "Morning shift", startTime: "06:00",
                                       endTime: "09:00", defaultRange: false}})))
            .toBe("Daily \u00b7 Morning shift \u00b7 " + ZONE);
      });

      it("a time range without a label uses its name", () => {
         expect(text(time({timeRange: {name: "morning", startTime: "06:00", endTime: "09:00",
                                       defaultRange: false}})))
            .toContain("\u00b7 morning \u00b7");
      });

      it("a start time the user cleared reads no start time, never the old clock time", () => {
         const out = text(time({hour: 1, minute: 30}), ctx({startTimeCleared: () => true}));
         expect(out).toBe("Daily \u00b7 no start time \u00b7 " + ZONE);
         expect(out).not.toContain("01:30");
      });

      it("with the start-time field off and no range available it reads no start time", () => {
         expect(text(time({}), ctx({startTimeEnabled: false})))
            .toBe("Daily \u00b7 no start time \u00b7 " + ZONE);
      });

      it("with the start-time field off the form shows the default range, so does the row", () => {
         const range = {name: "r", label: "Night", startTime: "22:00", endTime: "23:00", defaultRange: true};
         expect(text(time({}), ctx({startTimeEnabled: false, timeRanges: [range]})))
            .toBe("Daily \u00b7 Night \u00b7 " + ZONE);
      });

      it("follows the pane's 12-hour format", () => {
         expect(text(time({hour: 1, minute: 5}), ctx({twelveHour: true})))
            .toBe("Daily \u00b7 1:05 AM \u00b7 " + ZONE);
         expect(formatClock(13, 30, true, EN)).toBe("1:30 PM");
         expect(formatClock(0, 0, true, EN)).toBe("12:00 AM");
         expect(formatClock(12, 0, true, EN)).toBe("12:00 PM");
         expect(formatClock(13, 30, false, EN)).toBe("13:30");
      });
   });

   describe("zone (DR14)", () => {
      it("removes a trailing (local time zone) from the stored label", () => {
         expect(zoneText(time({timeZoneLabel: "Eastern Standard Time (local time zone)"})))
            .toBe("Eastern Standard Time");
      });

      it("DR14: a null label is resolved from the zone id through the zone options", () => {
         const labels = {"America/New_York": "Eastern Standard Time (local time zone)"};
         const zoneLabel = (id: string) => labels[id];

         expect(zoneText(time({timeZoneLabel: null}), ctx({zoneLabel}))).toBe("Eastern Standard Time");
         expect(text(time({timeZoneLabel: null}), ctx({zoneLabel})))
            .toBe("Daily \u00b7 01:30 \u00b7 Eastern Standard Time");
         // an id the options do not know still shows the id
         expect(zoneText(time({timeZoneLabel: null, timeZone: "Europe/Paris"}), ctx({zoneLabel})))
            .toBe("Europe/Paris");
         // a stored label wins over the options
         expect(zoneText(time({timeZoneLabel: "Mine"}), ctx({zoneLabel}))).toBe("Mine");
      });

      it("DR14: the localized local-time-zone suffix is stripped, and the English one too", () => {
         const fr = ctx({labels: {...EN, localTimeZone: "zone horaire locale"}});

         expect(zoneText(time({timeZoneLabel: "Heure de l'Est (zone horaire locale)"}), fr))
            .toBe("Heure de l'Est");
         expect(zoneText(time({timeZoneLabel: "Eastern Standard Time (local time zone)"}), fr))
            .toBe("Eastern Standard Time");
         // regex characters in the translation are literal
         const odd = ctx({labels: {...EN, localTimeZone: "loc.(x)+"}});
         expect(zoneText(time({timeZoneLabel: "UTC (loc.(x)+)"}), odd)).toBe("UTC");
         expect(zoneText(time({timeZoneLabel: "UTC (locAAx)+)"}), odd)).toBe("UTC (locAAx)+)");
      });

      it("falls back to the zone id and leaves the part out when there is none", () => {
         expect(zoneText(time({timeZoneLabel: undefined}))).toBe("America/New_York");
         expect(text(time({timeZoneLabel: undefined, timeZone: undefined}))).toBe("Daily \u00b7 01:30");
      });
   });

   it("C13 / S-M1: the day-of-month ordinals of the builder are 1st, 2nd, 3rd, 11th to 13th, 21st to 23rd", () => {
      const days = defaultSummaryLabels().monthDays;
      const ordinal = (n: number) => {
         const t = n % 100;
         const suffix = t >= 11 && t <= 13 ? "th" : ["th", "st", "nd", "rd"][n % 10 > 3 ? 0 : n % 10];

         return n + suffix;
      };

      for(let day = 1; day <= 29; day++) {
         expect(days[day - 1].replace(/^_#\(js:|\)$/g, "")).toBe(ordinal(day));
      }

      expect(days[20]).toContain("21st");
      expect(days[22]).toContain("23rd");
   });

   it("fills {0} and the catalog's %s$0 forms", () => {
      expect(fillTemplate("every {0} days", 2)).toBe("every 2 days");
      expect(fillTemplate("every %s$0 days", 2)).toBe("every 2 days");
   });
});

describe("schedule row summary: actions (AS-*)", () => {
   const actionCtx = {
      labels: EN,
      dashboardMap: {"d1": "Examples/Inventory", "d2": "Examples/Sales Overview"},
      formats: [{type: "PDF", label: "PDF"}, {type: "Excel", label: "Excel"}]
   };

   function dash(o: Partial<GeneralActionModel>): GeneralActionModel {
      return {
         actionType: "ViewsheetAction", actionClass: "GeneralActionModel", label: "DashboardAction: x",
         sheet: "d1", notificationEnabled: false, deliverEmailsEnabled: false,
         printOnServerEnabled: false, saveToServerEnabled: false, ccAddress: "", bccAddress: "", ...o
      } as GeneralActionModel;
   }

   it("the dashboard path is the bold lead and the word Dashboard is not repeated (AS-1, DR17)", () => {
      const s = actionSummary(dash({}), actionCtx);
      expect(s.lead).toBe("Examples/Inventory");
      expect(s.text).not.toContain("DashboardAction");
      expect(s.text).not.toMatch(/^Dashboard/);
   });

   it("no delivery when none is on", () => {
      expect(actionSummary(dash({}), actionCtx).text).toBe("Examples/Inventory \u00b7 no delivery");
   });

   it("notification on reads Notify <address>", () => {
      expect(actionSummary(dash({notificationEnabled: true, notifications: "ops@acme.com"}),
                           actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Notify ops@acme.com");
   });

   it("email reads Email to <first>, + the others, then the format label", () => {
      expect(actionSummary(dash({deliverEmailsEnabled: true, to: "ops@acme.com", format: "PDF"}),
                           actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Email to ops@acme.com \u00b7 PDF");
      expect(actionSummary(dash({deliverEmailsEnabled: true, format: "PDF",
                                 to: "ops@acme.com, a@acme.com; b@acme.com"}), actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Email to ops@acme.com +2 \u00b7 PDF");
   });

   it("save to disk, with several files the count", () => {
      expect(actionSummary(dash({saveToServerEnabled: true, filePaths: ["a"]}), actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Save to disk");
      expect(actionSummary(dash({saveToServerEnabled: true, filePaths: ["a", "b"]}), actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Save to disk (2 files)");
   });

   it("a long action row reads like the issue's example", () => {
      expect(actionSummary(dash({deliverEmailsEnabled: true, format: "PDF",
                                 to: "ops@acme.com,a@acme.com,b@acme.com"}), actionCtx).text)
         .toBe("Examples/Inventory \u00b7 Email to ops@acme.com +2 \u00b7 PDF");
   });

   it("no dashboard chosen is the bold lead alone (AS-4)", () => {
      const s = actionSummary(dash({sheet: undefined}), actionCtx);
      expect(s.lead).toBe("No dashboard chosen");
      expect(s.text).toBe("No dashboard chosen");
   });

   it("Backup and Batch rows (AS-5)", () => {
      expect(actionSummary({actionType: "BackupAction", actionClass: "BackupActionModel",
                            backupPath: "/backups/a"} as any, actionCtx).text)
         .toBe("Backup \u00b7 /backups/a");
      expect(actionSummary({actionType: "BatchAction", actionClass: "BatchActionModel",
                            taskName: "Nightly"} as any, actionCtx).text)
         .toBe("Batch \u00b7 Nightly");
   });

   it("any other action shows its type word and the server label", () => {
      expect(actionSummary({actionType: "Custom", label: "My action"} as any, actionCtx).text)
         .toBe("Custom \u00b7 My action");
   });
});
