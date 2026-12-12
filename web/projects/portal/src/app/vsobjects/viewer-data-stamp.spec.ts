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
   buildDataStampText, DATA_STAMP_MIN_TOOLBAR_WIDTH, formatDataStampTime, isDataStampVisible,
   mergeDataFreshness
} from "./viewer-data-stamp";

/**
 * Bug #83868. Expected strings are the ones of the issue text (criteria ids in the names), not
 * read back from the code. Times are built from local-date constructors so the test is
 * independent of the machine's time zone.
 */
describe("viewer data stamp (bug #83868)", () => {
   const today3am = new Date(2026, 11, 11, 3, 0, 0).getTime();
   const now = new Date(2026, 11, 11, 15, 30, 0).getTime();
   const otherDay3am = new Date(2026, 11, 10, 3, 0, 0).getTime();
   const asOf = "Data as of %s$0";

   // criterion 1 / 20
   it("c1: today, en-GB shows the 24h time", () => {
      expect(buildDataStampText(asOf, "MV data", today3am, false, now, "en-GB"))
         .toMatch(/^Data as of \d{2}:\d{2}$/);
      expect(formatDataStampTime(today3am, now, "en-GB")).toBe("03:00");
   });

   // criterion 2 / 20 (\s also matches U+202F)
   it("c2: today, en-US shows the 12h time", () => {
      expect(buildDataStampText(asOf, "MV data", today3am, false, now, "en-US"))
         .toMatch(/^Data as of \d{1,2}:\d{2}\s[AP]M$/);
   });

   // criterion 4
   it("c4: another day adds the short date, no year", () => {
      expect(buildDataStampText(asOf, "MV data", otherDay3am, false, now, "en-GB"))
         .toBe("Data as of 10 Dec, 03:00");
      expect(formatDataStampTime(otherDay3am, now, "en-US")).toMatch(/^Dec 10, 3:00\sAM$/);
   });

   // criterion 5
   it("c5: MV adds a middle dot and the MV text, both today and earlier", () => {
      expect(buildDataStampText(asOf, "MV data", today3am, true, now, "en-GB"))
         .toBe("Data as of 03:00 \u00b7 MV data");
      expect(buildDataStampText(asOf, "MV data", otherDay3am, true, now, "en-GB"))
         .toBe("Data as of 10 Dec, 03:00 \u00b7 MV data");
   });

   // criterion 6: mixed arrives with mvBacked=false, so the plain text
   it("c6: not MV-backed (mixed) has no MV text", () => {
      expect(buildDataStampText(asOf, "MV data", today3am, false, now, "en-GB"))
         .not.toContain("MV data");
   });

   // criterion 11 / D11 / 21
   it("c11: width rule 559 hidden, 560 shown when it fits, hidden when it does not fit", () => {
      expect(DATA_STAMP_MIN_TOOLBAR_WIDTH).toBe(560);
      expect(isDataStampVisible(559, 100, 400)).toBe(false);
      expect(isDataStampVisible(560, 100, 400)).toBe(true);
      expect(isDataStampVisible(560, 100, 100)).toBe(true);
      expect(isDataStampVisible(1280, 100, 99)).toBe(false);
   });

   it("c21: a 60 character translation that does not fit is hidden", () => {
      const long = buildDataStampText("x".repeat(50) + " %s$0", "MV data", today3am, true, now,
                                      "en-GB");
      const width = long.length * 7; // 12px text, about 7px a character
      expect(long.length).toBeGreaterThan(60);
      expect(isDataStampVisible(560, width, 170)).toBe(false);
   });

   // criterion 9 / D8 / 10
   it("c9: the shown value never decreases, may rise, a missing time keeps the value", () => {
      const t = (h: number, m: number) => new Date(2026, 11, 11, h, m).getTime();
      let cur = mergeDataFreshness(null, {oldestFetchTime: t(10, 5), mvBacked: false, mvTime: null});
      expect(cur.oldestFetchTime).toBe(t(10, 5));

      cur = mergeDataFreshness(cur, {oldestFetchTime: t(10, 20), mvBacked: false, mvTime: null});
      expect(cur.oldestFetchTime).toBe(t(10, 20));

      // a table that enters the screen with an older shared result does not lower it
      const kept = mergeDataFreshness(cur, {oldestFetchTime: t(9, 0), mvBacked: true, mvTime: t(9, 0)});
      expect(kept).toBe(cur);
      expect(kept.oldestFetchTime).toBe(t(10, 20));

      // during the first load an older time (a table that arrives later) is taken
      const early = mergeDataFreshness(cur, {oldestFetchTime: t(9, 0), mvBacked: true, mvTime: t(9, 0)}, true);
      expect(early.oldestFetchTime).toBe(t(9, 0));
      expect(early.mvBacked).toBe(true);

      expect(mergeDataFreshness(cur, {oldestFetchTime: null, mvBacked: false, mvTime: null}))
         .toBe(cur);
   });
});
