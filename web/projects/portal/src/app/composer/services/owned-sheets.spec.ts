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
import { readOwnedSheets, saveOwnedSheets } from "./owned-sheets";

describe("owned sheets of a composer tab", () => {
   afterEach(() => window.sessionStorage.clear());

   it("should hand the saved runtime ids to the page that replaces the tab", () => {
      saveOwnedSheets(["rt-1", "rt-2"]);
      expect(readOwnedSheets()).toEqual(["rt-1", "rt-2"]);
   });

   it("should be empty when nothing was saved or the value is not a list of ids", () => {
      expect(readOwnedSheets()).toEqual([]);

      window.sessionStorage.setItem("inetsoft.composer.ownedRuntimeIds", "not json");
      expect(readOwnedSheets()).toEqual([]);

      window.sessionStorage.setItem("inetsoft.composer.ownedRuntimeIds", "[\"a\", 3, null]");
      expect(readOwnedSheets()).toEqual(["a"]);
   });
});
