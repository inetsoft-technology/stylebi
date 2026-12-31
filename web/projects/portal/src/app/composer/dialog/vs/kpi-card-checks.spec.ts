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
import { KpiCardModel } from "../../data/vs/kpi-card-model";
import {
   cardErrors, hasOwnRules, hasOwnText, isDynamicText, missingAt, parseNumber, periodBlock, readTarget,
   showNumber, trendUnitOf
} from "./kpi-card-checks";
import { BOUND, newCard, newData, newPane } from "./kpi-card-test-model";

describe("what keeps a card from being saved", () => {
   const errorsOf = (extra: Partial<KpiCardModel>) => Object.keys(cardErrors(newCard(extra)));

   it("should accept whole numbers within their range only", () => {
      for(const count of [1, 999]) {
         expect(errorsOf({ comparison: "LAST_N", count })).toEqual([]);
      }

      for(const count of [0, -1, 1000, 1.5, null, NaN]) {
         expect(errorsOf({ comparison: "LAST_N", count }), String(count)).toEqual(["count"]);
      }

      for(const trendPoints of [2, 366]) {
         expect(errorsOf({ trend: "LINE", trendPoints })).toEqual([]);
      }

      for(const trendPoints of [0, 1, 367, -5, 2.5, null]) {
         expect(errorsOf({ trend: "LINE", trendPoints }), String(trendPoints)).toEqual(["trendPoints"]);
      }

      for(const stripeWidth of [1, 12]) {
         expect(errorsOf({ stripes: ["TOP"], stripeWidth })).toEqual([]);
      }

      for(const stripeWidth of [0, 13, 4.5, null]) {
         expect(errorsOf({ stripes: ["TOP"], stripeWidth }), String(stripeWidth)).toEqual(["stripeWidth"]);
      }
   });

   it("should not look at a field that isn't shown", () => {
      expect(errorsOf({ count: 0, trendPoints: 0, stripeWidth: 0 })).toEqual([]);
      expect(errorsOf({ mode: "ROW", comparison: "LAST_N", count: 0, thisPeriod: "DATE" })).toEqual([]);
      expect(errorsOf({ mode: "ROW", targetColumn: "MRR Goal", target: "abc" })).toEqual([]);
      expect(errorsOf({ mode: "ROW", target: "abc" })).toEqual(["target"]);
   });

   it("should accept a number, a parameter, an expression or nothing as the target", () => {
      for(const target of [null, "", " ", "50000", "0", "-5", "0.82", "1e6", "$(goal)", "=Slider1.value"]) {
         expect(errorsOf({ target }), String(target)).toEqual([]);
      }

      for(const target of ["abc", "50k", "$50,000", "82%", "50,000", "=", "$("]) {
         expect(errorsOf({ target }), target).toEqual(["target"]);
      }
   });

   it("should ask for a real date, a parameter or an expression where a date is set", () => {
      const set = { comparison: "LAST_YEAR", thisPeriod: "DATE" } as const;

      for(const date of ["2026-06-15", "$(asOf)", "=new Date()"]) {
         expect(errorsOf({ ...set, date }), date).toEqual([]);
      }

      for(const date of [null, "", "abc", "2026-02-30", "2026-6-1"]) {
         expect(errorsOf({ ...set, date }), String(date)).toEqual(["date"]);
      }

      expect(errorsOf({ comparison: "LAST_YEAR", date: null })).toEqual([]);
      expect(errorsOf({ thisPeriod: "DATE", date: null })).toEqual([]);
   });
});

describe("numbers as the author writes them", () => {
   it("should read the author's own grouping and store the plain number", () => {
      const cases: [string, string, string][] = [
         ["en_US", "50,000", "50000"], ["en_US", "1,234,567.5", "1234567.5"], ["en_US", "50000", "50000"],
         ["en_US", "0.82", "0.82"], ["en_US", "-5", "-5"], ["en_US", "1e6", "1000000"], ["en_US", " 7 ", "7"],
         ["de_DE", "50.000", "50000"], ["de_DE", "50.000,5", "50000.5"], ["de_DE", "1,5", "1.5"],
         ["de_DE", "0.82", "0.82"], ["fr_FR", "50 000", "50000"], ["fr_FR", "50\u202f000", "50000"],
         ["fr_FR", "50\u00a0000,25", "50000.25"], ["ja_JP", "50,000", "50000"], ["zh_CN", "50,000", "50000"],
         ["de_CH", "50'000", "50000"], ["es_ES", "5.000", "5000"], ["en_IN", "1,00,000", "100000"]
      ];

      for(const [locale, text, number] of cases) {
         expect(parseNumber(text, locale), `${locale} ${text}`).toBe(number);
      }
   });

   it("should refuse what has two readings or none", () => {
      const cases: [string, string][] = [
         ["de_DE", "50,000"], ["fr_FR", "50,000"], ["en_US", "1,5"], ["en_US", "50,00"], ["en_US", "1,2345"],
         ["en_US", "50 000"], ["en_US", "5,0000"], ["en_US", "0,500"], ["de_DE", "1.5.0"], ["en_US", "1,234,56"],
         ["en_US", "abc"], ["en_US", "50k"], ["en_US", "82%"], ["en_US", "--5"], ["en_US", "."], ["en_US", "1."]
      ];

      for(const [locale, text] of cases) {
         expect(parseNumber(text, locale), `${locale} ${text}`).toBeNull();
      }
   });

   it("should refuse a point before three digits where the comma is the decimal mark and the point groups nothing", () => {
      for(const locale of ["fr_FR", "de_AT", "pl_PL", "sv_SE", "cs_CZ"]) {
         for(const text of ["50.000", "-5.125", "1.234"]) {
            expect(parseNumber(text, locale), `${locale} ${text}`).toBeNull();
            // kept as typed, and still an error
            expect(readTarget(text, locale).trim()).toBe(text);
            expect(cardErrors(newCard({ target: readTarget(text, locale) })).target, `${locale} ${text}`).toBeDefined();
         }

         for(const [text, number] of [["50.5", "50.5"], ["0.125", "0.125"], ["1234.567", "1234.567"], ["50.0000", "50"]]) {
            expect(readTarget(text, locale), `${locale} ${text}`).toBe(number);
         }
      }

      expect(parseNumber("50.000", "en_US")).toBe("50");
      expect(parseNumber("50.000", "de_DE")).toBe("50000");
   });

   it("should show a stored number so that it reads back as the same one", () => {
      expect(showNumber("50000", "en_US")).toBe("50,000");
      expect(showNumber("50000", "de_DE")).toBe("50.000");
      expect(showNumber("1234", "es_ES")).toBe("1.234");

      for(const locale of ["en_US", "de_DE", "fr_FR", "ja_JP", "zh_CN", "es_ES", "en_IN", "de_CH", "ar_EG", null, "??"]) {
         for(const stored of ["0", "7", "-1234", "50000", "1234567.5", "1.234", "0.125", "0.82", "12345678901234567"]) {
            expect(parseNumber(showNumber(stored, locale), locale), `${locale} ${stored}`).toBe(stored);
         }
      }
   });

   it("should leave anything that is no number as it is written", () => {
      expect(showNumber("$(goal)", "en_US")).toBe("$(goal)");
      expect(showNumber("abc", "en_US")).toBe("abc");
      expect(showNumber(null, "en_US")).toBeNull();
      expect(readTarget(" $(goal) ", "en_US")).toBe("$(goal)");
      expect(readTarget("50k", "en_US")).toBe("50k");
      expect(readTarget("  ", "en_US")).toBeNull();
      expect(isDynamicText("$50,000")).toBe(false);
   });
});

describe("another period", () => {
   it("should need a table that is no cube, a date field and an aggregate, in this order", () => {
      const data = newData(BOUND);
      const card = newCard({ dateField: "Signup Date" });

      expect(periodBlock(card, data, false, false)).toBeNull();
      expect(periodBlock(card, data, true, false)).toBe("cube");
      expect(periodBlock(newCard(), data, false, false)).toBe("dateField");
      expect(periodBlock(card, newData(), false, false)).toBe("dateField");
      expect(periodBlock(card, { ...data, aggregate: "none" }, false, false)).toBe("aggregate");
      expect(periodBlock(card, { ...data, aggregate: null }, false, false)).toBe("aggregate");
      expect(periodBlock(card, { ...data, aggregate: "$(agg)" }, false, false)).toBeNull();
      expect(periodBlock(card, { ...data, aggregate: "none" }, false, true)).toBeNull();
   });

   it("should give the trend the comparison's unit until it has one of its own", () => {
      expect(trendUnitOf(newCard({ comparisonUnit: "WEEK" }))).toBe("WEEK");
      expect(trendUnitOf(newCard({ comparisonUnit: "WEEK", trendUnit: "QUARTER" }))).toBe("QUARTER");
   });
});

describe("what Advanced did to the pieces", () => {
   const full: Partial<KpiCardModel> = {
      label: "New MRR", unit: "h", icon: "coin", trend: "AREA", comparison: "PREVIOUS_PERIOD",
      changeDisplay: "BOTH", target: "50000"
   };
   const all = ["label", "icon", "value", "unit", "direction", "change", "percent", "compareLabel", "trend",
      "target", "targetLabel"];

   it("should name each deleted piece at its own field, as long as the settings ask for it", () => {
      const pane = newPane(full, { missing: all });

      expect(missingAt(pane, "label")).toEqual(["label"]);
      expect(missingAt(pane, "unit")).toEqual(["unit"]);
      expect(missingAt(pane, "value")).toEqual(["value"]);
      expect(missingAt(pane, "icon")).toEqual(["icon"]);
      expect(missingAt(pane, "trend")).toEqual(["trend"]);
      expect(missingAt(pane, "change")).toEqual(["direction", "change", "percent", "compareLabel"]);
      expect(missingAt(pane, "targetDisplay")).toEqual(["target", "targetLabel"]);

      const bare = newPane({ label: null }, { missing: all });

      for(const field of ["label", "unit", "icon", "trend", "change", "targetDisplay"] as const) {
         expect(missingAt(bare, field), field).toEqual([]);
      }

      expect(missingAt(bare, "value")).toEqual(["value"]);
   });

   it("should mark the field that would replace a text of Advanced, until it has done so", () => {
      const fields = [["label", "label", "x"], ["unit", "unit", "x"], ["change", "changeDisplay", "PERCENT"],
         ["compareLabel", "compareLabel", "x"], ["targetDisplay", "targetDisplay", "DIFFERENCE"]] as const;
      const pieces = { label: "label", unit: "unit", change: "change", compareLabel: "compareLabel",
         targetDisplay: "targetLabel" };

      for(const [field, key, value] of fields) {
         const pane = newPane(full, { ownText: [pieces[field]] });
         expect(fields.filter(([name]) => hasOwnText(pane, name)).map(([name]) => name)).toEqual([field]);
         (pane.card as any)[key] = value;
         expect(hasOwnText(pane, field), field).toBe(false);
      }

      expect(hasOwnText(newPane(full, { ownText: ["value", "percent"] }), "change")).toBe(false);
   });

   it("should keep the mark of rules of its own, which the form never replaces", () => {
      const pane = newPane(full, { ownRules: ["change"] });

      expect(hasOwnRules(pane, "polarity")).toBe(true);
      expect(hasOwnRules(pane, "targetPolarity")).toBe(false);
      pane.card.polarity = "HIGHER_WORSE";
      expect(hasOwnRules(pane, "polarity")).toBe(true);
      expect(hasOwnRules(newPane(full, { ownRules: ["target"] }), "targetPolarity")).toBe(true);
   });

   it("should show none of it for a deleted piece or under another layout", () => {
      expect(hasOwnText(newPane(full, { ownText: ["label"], missing: ["label"] }), "label")).toBe(false);

      const pane = newPane(full, { ownText: ["label"], ownRules: ["change"], missing: ["trend"] });
      pane.card.layout = "CENTRED";
      expect(hasOwnText(pane, "label")).toBe(false);
      expect(hasOwnRules(pane, "polarity")).toBe(false);
      expect(missingAt(pane, "trend")).toEqual([]);
   });
});
