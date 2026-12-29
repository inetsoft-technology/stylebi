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
import { FolderRow, sortRows } from "./folder-rows";

const row = (name: string, folder: boolean, modified = 0, modifiedBy = ""): FolderRow =>
   ({name, folder, modified, created: modified, modifiedBy, key: name} as FolderRow);
const names = (rows: FolderRow[]) => rows.map(r => r.name);

describe("sortRows (Bug #85721)", () => {
   const rows = [
      row("sub", true), row("item10", false, 30, "bob"), row("Beta", false, 10, ""),
      row("item9", false, 0, "amy"), row("alpha", false, 10, "Amy"), row("Box", true)
   ];

   it("[7a, 7e] keeps the server's order until a header is clicked", () => {
      expect(sortRows(rows, null, false)).toBe(rows);
   });

   it("[7b, 7d] puts folders first both ways and compares names ignoring case, not naturally", () => {
      expect(names(sortRows(rows, "name", false)))
         .toEqual(["Box", "sub", "alpha", "Beta", "item10", "item9"]);
      expect(names(sortRows(rows, "name", true)))
         .toEqual(["sub", "Box", "item9", "item10", "Beta", "alpha"]);
   });

   it("[7a, 7c] sorts dates with empty last and ties by name ascending both ways", () => {
      expect(names(sortRows(rows, "modified", false)))
         .toEqual(["Box", "sub", "alpha", "Beta", "item10", "item9"]);
      expect(names(sortRows(rows, "modified", true)))
         .toEqual(["Box", "sub", "item10", "alpha", "Beta", "item9"]);
   });

   it("[7c, 7d] sorts Modified By ignoring case with empty last both ways", () => {
      expect(names(sortRows(rows, "modifiedBy", false)))
         .toEqual(["Box", "sub", "alpha", "item9", "item10", "Beta"]);
      expect(names(sortRows(rows, "modifiedBy", true)))
         .toEqual(["Box", "sub", "item10", "alpha", "item9", "Beta"]);
   });
});
