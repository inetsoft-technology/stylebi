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
 * Bug #84831 step 1: API coverage of the column set of computeColumns. The Data Sources set must
 * reproduce 848 / 708 / 608; the second set is a test-only set that proves the function is
 * generic (the real worksheet set ships in step 2).
 */
import { ColumnSet, computeColumns, DATA_SOURCE_COLUMNS } from "./datasources-manager.logic";

/** Name, Created by 100, Modified 140 (the id "created"), Location 160 (while searching). */
const TEST_SET: ColumnSet = {
   keep: [
      { id: "createdBy", width: 100 },
      { id: "created", width: 140 },
      { id: "location", width: 160, onlyWhen: "searching" }
   ],
   display: ["createdBy", "created", "location"]
};

describe("computeColumns column sets", () => {
   it("should default to the Data Sources set", () => {
      for(const t of [300, 507, 508, 607, 608, 707, 708, 847, 848, 1007, 1008]) {
         for(const searching of [false, true]) {
            expect(computeColumns(t, searching, true))
               .toEqual(computeColumns(t, searching, true, DATA_SOURCE_COLUMNS));
         }
      }
   });

   it("should reproduce 848, 708 and 608 for the Data Sources set", () => {
      const at = (t: number) => computeColumns(t, false, true, DATA_SOURCE_COLUMNS).columns;
      expect(at(848)).toContain("created");
      expect(at(847)).not.toContain("created");
      expect(at(708)).toContain("createdBy");
      expect(at(707)).not.toContain("createdBy");
      expect(at(608)).toContain("type");
      expect(at(607)).not.toContain("type");
      expect(computeColumns(1008, true, true).columns).toContain("location");
      expect(computeColumns(1007, true, true).columns).not.toContain("location");
   });

   it("should show the columns of a set at Name 200 + kebab 32 + checkbox 28 + the widths kept", () => {
      const at = (t: number, searching = true) => computeColumns(t, searching, true, TEST_SET).columns;
      expect(at(359)).toEqual([]);
      expect(at(360)).toEqual(["createdBy"]);
      expect(at(499)).toEqual(["createdBy"]);
      expect(at(500)).toEqual(["createdBy", "created"]);
      expect(at(659)).toEqual(["createdBy", "created"]);
      expect(at(660)).toEqual(["createdBy", "created", "location"]);
      expect(at(900, false)).toEqual(["createdBy", "created"]);
   });

   it("should drop Location first, then Modified, then Created by, and never shrink Name", () => {
      for(let t = 900; t >= 100; t -= 20) {
         const layout = computeColumns(t, true, true, TEST_SET);
         expect(layout.name).toBeGreaterThanOrEqual(200);

         if(layout.columns.includes("created")) {
            expect(layout.columns).toContain("createdBy");
         }

         if(layout.columns.includes("location")) {
            expect(layout.columns).toContain("created");
         }
      }
   });

   it("should let Name absorb the rest when the set has no shrinking column", () => {
      const layout = computeColumns(700, false, true, TEST_SET);
      expect(layout.name).toBe(700 - 28 - 32 - 100 - 140);
      expect(layout.widths).toEqual({ createdBy: 100, created: 140 });
   });
});
