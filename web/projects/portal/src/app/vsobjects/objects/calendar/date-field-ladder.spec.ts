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

import { accessibleName, chooseSummary, cutWithEllipsis, ELLIPSIS, LadderInput, pillBlock, pillWidth,
         TextMeasure } from "./date-field-ladder";
import { compactRange, EN_DASH, longRange, MIDDLE_DOT } from "./date-field-format";

// The injected measure of the test (D9): 6px per character at 11px/400, 7px per character at
// 11px/600 and at 11px/700 (the title).
const measure: TextMeasure = (text, size, weight) => text.length * (weight >= 600 ? 7 : 6);

const START = "2026-08-18";
const END = "2026-09-14";
const LONG = "Aug 18, 2026 " + EN_DASH + " Sep 14, 2026";              // 27 characters = 162px
const COMPACT = "Aug 18" + EN_DASH + "Sep 14, 2026";                    // 19 characters = 114px
const NAMED = "Last 28 days " + MIDDLE_DOT + " " + LONG;                // 42 characters = 252px

function input(over: Partial<LadderInput> = {}): LadderInput {
   return {
      boxWidth: 480, title: "Order date", quickName: "Last 28 days", live: true,
      longText: longRange(START, END), compactText: compactRange(START, END),
      placeholder: "Select dates", measure, ...over
   };
}

describe("date field text ladder (B5, H1, H2)", () => {
   it("builds the H1 example texts with the real characters (D12)", () => {
      expect(longRange(START, END)).toBe(LONG);
      expect(compactRange(START, END)).toBe(COMPACT);
      expect(chooseSummary(input()).text).toBe(NAMED);
   });

   // title "Order date" = 70px (7px x 10), 38% of the box is wider; title block 10 + 70 + 8 = 88;
   // pill = 16 + 4 x 7 = 44, pill block 6 + 44 = 50; tail 30; borders 2
   it("pill and title numbers follow the issue formulas", () => {
      expect(pillWidth(measure)).toBe(44);
      expect(pillBlock(measure)).toBe(50);
      const r = chooseSummary(input());
      expect(r.titleBlock).toBe(88);
      expect(r.region).toBe(480 - 2 - 88 - 50 - 30);
   });

   it("B5 step 1 at the width where name and dates just fit, step 2 one pixel below", () => {
      // region = width - 170, the text is 252px
      expect(chooseSummary(input({boxWidth: 422})).step).toBe(1);
      expect(chooseSummary(input({boxWidth: 421})).step).toBe(2);
      expect(chooseSummary(input({boxWidth: 421})).text).toBe(LONG);
   });

   it("B5 step 2 down to its width, then the compact form (step 3)", () => {
      expect(chooseSummary(input({boxWidth: 332})).step).toBe(2);   // region 162 = text 162
      const r = chooseSummary(input({boxWidth: 331}));
      expect(r.step).toBe(3);
      expect(r.text).toBe(COMPACT);
   });

   it("B5 compact form down to its width, then characters with an ellipsis (step 4)", () => {
      expect(chooseSummary(input({boxWidth: 284})).step).toBe(3);   // region 114 = text 114
      const r = chooseSummary(input({boxWidth: 283}));              // region 113
      expect(r.step).toBe(4);
      expect(r.text.endsWith(ELLIPSIS)).toBe(true);
      expect(measure(r.text, 11, 400)).toBeLessThanOrEqual(113);
      // the longest prefix that fits: one more character would not
      const prefix = r.text.substring(0, r.text.length - 1);
      expect(measure(COMPACT.substring(0, prefix.length + 1) + ELLIPSIS, 11, 400)).toBeGreaterThan(113);
      expect(COMPACT.startsWith(prefix)).toBe(true);
      expect(r.fullText).toBe(NAMED);
   });

   it("H2 the dates are never cut to keep the name", () => {
      for(let w = 140; w < 500; w++) {
         const r = chooseSummary(input({boxWidth: w}));

         if(r.step === 1) {
            expect(r.text).toBe(NAMED);
         }
         else if(r.step === 2) {
            expect(r.text).toBe(LONG);
         }
      }
   });

   it("B5 the order of loss is name, long form, characters, at every width", () => {
      let last = 1;

      for(let w = 480; w >= 140; w--) {
         const step = chooseSummary(input({boxWidth: w})).step;
         expect(step).toBeGreaterThanOrEqual(last);
         last = step;
      }

      expect(last).toBe(4);
   });

   it("B5 without a title the title block is 0 and the ladder moves 88px", () => {
      const r = chooseSummary(input({title: null, boxWidth: 334}));
      expect(r.titleBlock).toBe(0);
      expect(r.step).toBe(1);                                       // region 334 - 82 = 252
      expect(chooseSummary(input({title: null, boxWidth: 333})).step).toBe(2);
   });

   it("B5 the title is held to 38% of the box width", () => {
      const r = chooseSummary(input({title: "A very long title that is cut", boxWidth: 200}));
      expect(r.titleTextWidth).toBeCloseTo(76);
      expect(r.titleBlock).toBeCloseTo(10 + 76 + 8);
   });

   it("B5 with a custom date format step 3 is skipped", () => {
      const long = "09/14/2026" + " " + EN_DASH + " 09/18/2026";    // 23 characters = 138px
      const r = chooseSummary(input({quickName: null, live: false, longText: long, compactText: null,
                                     boxWidth: 130, title: null}));
      expect(r.step).toBe(4);
      expect(r.region).toBe(130 - 2 - 30);
      expect(r.text.endsWith(ELLIPSIS)).toBe(true);
      const wide = chooseSummary(input({quickName: null, live: false, longText: long,
                                        compactText: null, boxWidth: 170, title: null}));
      expect(wide.step).toBe(2);                                    // region 138 = text 138
      expect(chooseSummary(input({quickName: null, live: false, longText: long, compactText: null,
                                  boxWidth: 169, title: null})).step).toBe(4);
   });

   it("B5 a begin-only value shows the begin date alone at every step", () => {
      const r = chooseSummary(input({quickName: null, live: false, longText: "Aug 18, 2026",
                                     compactText: null, boxWidth: 200, title: null}));
      expect(r.step).toBe(2);
      expect(r.text).toBe("Aug 18, 2026");
      expect(longRange(START, null)).toBe("Aug 18, 2026");
   });

   it("B5 nothing selected shows the placeholder", () => {
      const r = chooseSummary(input({longText: "", quickName: null, live: false}));
      expect(r.step).toBe(0);
      expect(r.text).toBe("Select dates");
   });

   it("B8 the pill stays at 140px and wider while the region keeps 24px, then is dropped", () => {
      // no title: region with the pill = width - 2 - 50 - 30 = width - 82
      expect(chooseSummary(input({title: null, boxWidth: 140})).pillShown).toBe(true);
      expect(chooseSummary(input({title: null, boxWidth: 139})).pillShown).toBe(false);
      // with the 88px title block the region stays below 24px until the box is 194px wide
      expect(chooseSummary(input({boxWidth: 194})).pillShown).toBe(true);
      expect(chooseSummary(input({boxWidth: 193})).pillShown).toBe(false);
      expect(chooseSummary(input({boxWidth: 193})).pillBlock).toBe(0);
   });

   it("B8 the summary region is never negative and a box too narrow for a character shows an ellipsis", () => {
      const r = chooseSummary(input({boxWidth: 120}));
      expect(r.region).toBeGreaterThanOrEqual(0);
      const tiny = chooseSummary(input({boxWidth: 60, title: null}));
      expect(tiny.region).toBe(28);
      const none = chooseSummary(input({boxWidth: 40, title: null}));
      expect(none.region).toBe(8);
      expect(none.text).toBe(ELLIPSIS);
      expect(chooseSummary(input({boxWidth: 10})).region).toBe(0);
      expect(chooseSummary(input({boxWidth: 10})).text).toBe(ELLIPSIS);
   });

   it("G9 the pill is wanted only while a live quick range is in effect", () => {
      expect(chooseSummary(input({live: false, quickName: null})).pillShown).toBe(false);
      expect(chooseSummary(input()).pillShown).toBe(true);
      // Single date never shows a name, a pill or a compact form
      const single = chooseSummary(input({quickName: null, live: false, compactText: null,
                                          longText: "Aug 18, 2026", boxWidth: 200}));
      expect(single.pillShown).toBe(false);
      expect(single.text).toBe("Aug 18, 2026");
   });

   it("single date is cut with an ellipsis at the last step (step 4)", () => {
      const r = chooseSummary(input({quickName: null, live: false, compactText: null,
                                     longText: "September 18, 2026", boxWidth: 100, title: null}));
      expect(r.step).toBe(4);
      expect(r.text.endsWith(ELLIPSIS)).toBe(true);
   });

   it("cutWithEllipsis keeps the longest prefix", () => {
      expect(cutWithEllipsis("abcdefghij", 60, 11, 400, measure)).toBe("abcdefghij");
      expect(cutWithEllipsis("abcdefghij", 36, 11, 400, measure)).toBe("abcde" + ELLIPSIS);
      expect(cutWithEllipsis("abcdefghij", 5, 11, 400, measure)).toBe(ELLIPSIS);
   });

   it("B6 the accessible name is the title and the full summary, or No dates selected", () => {
      expect(accessibleName("Order date", NAMED, "No dates selected"))
         .toBe("Order date, " + NAMED);
      expect(accessibleName("Order date", "", "No dates selected"))
         .toBe("Order date, No dates selected");
      expect(accessibleName(null, "", "No dates selected")).toBe("No dates selected");
   });
});
