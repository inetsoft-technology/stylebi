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

import { weekdayOf } from "./date-field-days";
import {
   arrowState, canApply, DateValue, EMPTY_VALUE, initialFocusDay, initialViewMonth, moveFocus, pickDay, sameValue,
   selectedRow, viewFor
} from "./date-field-state";

const none: DateValue = EMPTY_VALUE;

describe("date field picking and Apply rules (G8, C11, H3, F2)", () => {
   it("G8 two plain clicks: day 3 then day 9 is the range 3 to 9", () => {
      const a = pickDay(none, "2024-09-03", false);
      expect(a.complete).toBe(false);
      expect(a.value).toEqual({start: "2024-09-03", end: null, token: null});
      const b = pickDay(a.value, "2024-09-09", false);
      expect(b.complete).toBe(true);
      expect(b.value).toEqual({start: "2024-09-03", end: "2024-09-09", token: null});
   });

   it("G8 a third click starts a new range without Clear and without Shift", () => {
      const done = {start: "2024-09-03", end: "2024-09-09", token: null};
      const c = pickDay(done, "2024-09-12", false);
      expect(c.value).toEqual({start: "2024-09-12", end: null, token: null});
      expect(c.complete).toBe(false);
   });

   it("G8 a second click on an earlier day makes it the begin and the old begin the end", () => {
      const r = pickDay({start: "2024-09-09", end: null, token: null}, "2024-09-03", false);
      expect(r.value).toEqual({start: "2024-09-03", end: "2024-09-09", token: null});
   });

   it("an active Start or End replaces that end and keeps the other", () => {
      const done = {start: "2024-09-03", end: "2024-09-09", token: "last7days"};
      expect(pickDay(done, "2024-09-05", false, "start")).toEqual(
         {value: {start: "2024-09-05", end: "2024-09-09", token: null}, complete: true});
      expect(pickDay(done, "2024-09-12", false, "end")).toEqual(
         {value: {start: "2024-09-03", end: "2024-09-12", token: null}, complete: true});
   });

   it("a pick past the other end clears it instead of swapping", () => {
      const done = {start: "2024-09-03", end: "2024-09-09", token: null};
      expect(pickDay(done, "2024-09-12", false, "start")).toEqual(
         {value: {start: "2024-09-12", end: null, token: null}, complete: false});
      expect(pickDay(done, "2024-09-01", false, "end")).toEqual(
         {value: {start: null, end: "2024-09-01", token: null}, complete: false});
   });

   it("G9 a hand pick drops the quick range token", () => {
      const live = {start: "2024-09-10", end: "2024-09-16", token: "last7days"};
      expect(pickDay(live, "2024-09-12", false).value.token).toBeNull();
   });

   it("C17 a Single date pick is the value and completes at once", () => {
      const r = pickDay(none, "2024-09-03", true);
      expect(r.complete).toBe(true);
      expect(r.value).toEqual({start: "2024-09-03", end: null, token: null});
   });

   it("C10 Apply is disabled until the range is complete, valid and different", () => {
      const committed = {start: "2024-09-03", end: "2024-09-09", token: null};
      expect(canApply(none, none, false, false)).toBe(false);
      expect(canApply({start: "2024-09-03", end: null, token: null}, none, false, false)).toBe(false);
      expect(canApply(committed, none, false, false)).toBe(true);
      expect(canApply(committed, none, false, true)).toBe(false);          // invalid
      expect(canApply(committed, committed, false, false)).toBe(false);    // not different
   });

   it("C10 'different' compares the dates and the token together", () => {
      const hand = {start: "2024-09-10", end: "2024-09-16", token: null};
      const quick = {start: "2024-09-10", end: "2024-09-16", token: "last7days"};
      expect(canApply(quick, hand, false, false)).toBe(true);    // quick range equal to hand dates
      expect(canApply(hand, quick, false, false)).toBe(true);    // hand range equal to a live one
      expect(canApply(quick, quick, false, false)).toBe(false);
      expect(sameValue(hand, {...hand})).toBe(true);
   });

   it("C3 the selected row: the token, Custom range for hand dates, none for nothing", () => {
      expect(selectedRow({start: "a", end: "b", token: "last7days"})).toBe("last7days");
      expect(selectedRow({start: "2024-09-03", end: "2024-09-09", token: null})).toBe("custom");
      expect(selectedRow(none)).toBeNull();
   });

   it("F2 the grid keys: arrows, Home and End, Page Up and Down, Shift moves a year", () => {
      const day = "2024-09-04";                                          // Wednesday
      const mv = (k: string, shift = false) => moveFocus(day, k, shift, 0, weekdayOf);
      expect(mv("ArrowLeft")).toBe("2024-09-03");
      expect(mv("ArrowRight")).toBe("2024-09-05");
      expect(mv("ArrowUp")).toBe("2024-08-28");
      expect(mv("ArrowDown")).toBe("2024-09-11");
      expect(mv("Home")).toBe("2024-09-01");                              // Sunday
      expect(mv("End")).toBe("2024-09-07");                               // Saturday
      expect(moveFocus(day, "Home", false, 1, weekdayOf)).toBe("2024-09-02");   // Monday first
      expect(mv("PageUp")).toBe("2024-08-04");
      expect(mv("PageDown")).toBe("2024-10-04");
      expect(mv("PageUp", true)).toBe("2023-09-04");
      expect(mv("PageDown", true)).toBe("2025-09-04");
      expect(mv("a")).toBeNull();
   });

   it("F2 moving past the visible months pages the view", () => {
      expect(viewFor("2024-09-20", "2024-09-01", 2)).toBe("2024-09-01");
      expect(viewFor("2024-10-20", "2024-09-01", 2)).toBe("2024-09-01");
      expect(viewFor("2024-11-02", "2024-09-01", 2)).toBe("2024-10-01");
      expect(viewFor("2024-08-02", "2024-09-01", 2)).toBe("2024-08-01");
   });

   it("F2 opening focuses the selected day, else today", () => {
      const open = {min: null, max: null};
      expect(initialFocusDay({start: "2024-09-03", end: null, token: null}, "2024-09-17", open))
         .toBe("2024-09-03");
      expect(initialFocusDay(none, "2024-09-17", open)).toBe("2024-09-17");
   });

   it("F2 opening with today outside Min/Max lands on the nearest end of the data", () => {
      const old = {min: "2020-01-15", max: "2022-12-20"};
      expect(initialFocusDay(none, "2026-12-25", old)).toBe("2022-12-20");
      expect(initialViewMonth(none, "2026-12-25", old, 2)).toBe("2022-11-01");
      expect(initialViewMonth(none, "2026-12-25", old, 1)).toBe("2022-12-01");

      // one month of data: never a month before Min
      const short = {min: "2022-12-01", max: "2022-12-20"};
      expect(initialViewMonth(none, "2026-12-25", short, 2)).toBe("2022-12-01");

      const future = {min: "2030-03-05", max: "2031-01-01"};
      expect(initialFocusDay(none, "2026-12-25", future)).toBe("2030-03-05");
      expect(initialViewMonth(none, "2026-12-25", future, 2)).toBe("2030-03-01");

      // today inside the data, and a picked date, open as before
      const around = {min: "2020-01-01", max: "2026-12-31"};
      expect(initialViewMonth(none, "2026-12-25", around, 2)).toBe("2026-12-01");
      const picked = {start: "2021-03-05", end: "2021-03-20", token: null};
      expect(initialViewMonth(picked, "2026-12-25", old, 2)).toBe("2021-03-01");
   });

   it("H3 the arrows are disabled only when no month exists before Min or after Max", () => {
      const limits = {min: "2024-03-10", max: "2024-11-05"};
      expect(arrowState("2024-09-01", 2, limits)).toEqual({prevDisabled: false, nextDisabled: false});
      expect(arrowState("2024-03-01", 2, limits).prevDisabled).toBe(true);
      expect(arrowState("2024-04-01", 2, limits).prevDisabled).toBe(false);
      expect(arrowState("2024-10-01", 2, limits).nextDisabled).toBe(true);
      expect(arrowState("2024-09-01", 2, limits).nextDisabled).toBe(false);
      expect(arrowState("2024-11-01", 1, limits).nextDisabled).toBe(true);
      expect(arrowState("2024-09-01", 2, {min: null, max: null}))
         .toEqual({prevDisabled: false, nextDisabled: false});
   });
});
