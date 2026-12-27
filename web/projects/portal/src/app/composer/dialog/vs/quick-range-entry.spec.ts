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
import { labelProblem, rangeProblem, resolveBound, ResolveContext, unitsFor }
   from "./quick-range-entry";

// Bug #85489: the dialog's copy of the resolution rules, with the values of the issue
describe("designer quick range rules (K2, K3, K4)", () => {
   const ctx = (today = "2024-09-17", fiscalMonth = 1, fiscalDay = 1): ResolveContext =>
      ({today, firstDayOfWeek: 0, fiscalMonth, fiscalDay});
   const rel = (anchor: string, offset = 0, unit = "day") => ({anchor, offset, unit});

   it("K2a the examples of the resolution rule", () => {
      expect(resolveBound(rel("startOfMonth", -1, "month"), ctx())).toBe("2024-08-01");
      expect(resolveBound(rel("endOfQuarter"), ctx())).toBe("2024-09-30");
      expect(resolveBound(rel("endOfMonth", -3, "month"), ctx())).toBe("2024-06-30");
      expect(resolveBound(rel("startOfWeek"), ctx())).toBe("2024-09-15");
      expect(resolveBound(rel("startOfWeek", 1, "week"), ctx())).toBe("2024-09-22");
      expect(resolveBound(rel("endOfMonth", -1, "month"), ctx())).toBe("2024-08-31");
      expect(resolveBound(rel("today", -1, "month"), ctx("2024-10-31"))).toBe("2024-09-30");
      expect(resolveBound(rel("today", 1, "year"), ctx("2024-02-29"))).toBe("2025-02-28");
   });

   it("K2b the fiscal anchors with an April 1 fiscal start", () => {
      const april = ctx("2024-09-17", 4, 1);
      expect(resolveBound(rel("startOfFiscalYear"), april)).toBe("2024-04-01");
      expect(resolveBound(rel("endOfFiscalYear"), april)).toBe("2025-03-31");
      expect(resolveBound(rel("startOfFiscalYear", -1, "year"), april)).toBe("2023-04-01");
      expect(resolveBound(rel("startOfFiscalQuarter", -1, "quarter"), april)).toBe("2024-04-01");
      expect(resolveBound(rel("startOfFiscalQuarter"), april)).toBe("2024-07-01");
      expect(resolveBound(rel("endOfFiscalQuarter"), april)).toBe("2024-09-30");
      expect(resolveBound(rel("startOfFiscalQuarter", 1, "quarter"), april)).toBe("2024-10-01");
   });

   it("K2d a week anchor takes day and week offsets only", () => {
      expect(unitsFor("startOfWeek")).toEqual(["day", "week"]);
      expect(unitsFor("endOfWeek")).toEqual(["day", "week"]);
      expect(unitsFor("today")).toContain("month");
   });

   it("K3a From after To is refused, an incomplete bound is refused", () => {
      const bad = {label: "x", from: rel("today"), to: rel("today", -1)};
      expect(rangeProblem(bad, ctx())).toBe("_#(js:From must not be after To.)");
      expect(rangeProblem({label: "x", from: {date: ""}, to: rel("today")}, ctx()))
         .toBe("_#(js:Enter a valid date.)");
      expect(rangeProblem({label: "x", from: rel("today"), to: rel("today")}, ctx())).toBeNull();
   });

   it("K4a empty, duplicate and built-in labels are refused, trimmed and without case", () => {
      expect(labelProblem("  ", [])).toBe("_#(js:Enter a label.)");
      expect(labelProblem(" fy23 ", ["FY23"]))
         .toBe("_#(js:A quick range with this label already exists.)");
      expect(labelProblem("All Time", []))
         .toBe("_#(js:The label cannot be the name of a built-in quick range.)");
      expect(labelProblem("last7days", []))
         .toBe("_#(js:The label cannot be the name of a built-in quick range.)");
      expect(labelProblem("Last 90 days", ["FY23"])).toBeNull();
   });
});
