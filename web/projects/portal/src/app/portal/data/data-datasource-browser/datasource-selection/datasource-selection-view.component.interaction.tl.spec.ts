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
 * DatasourceSelectionViewComponent — Pass 1 (Interaction / sync logic / navigation)
 *
 * Risk-first coverage:
 *   Group 1 [Risk 1]  — getListings: model null → []; no filter → all; search by name;
 *                        search by keyword; category filter; search + category combined
 *   Group 2 [Risk 1]  — isCreateDisabled: null selected → true; valid name in list → false;
 *                        selected listing filtered out → true
 *   Group 3 [Risk 2]  — cancel (normal path): navigate to /portal/tab/data/datasources with
 *                        scope; parentPath empty → path="/"; parentPath set → path=parentPath
 *
 * Out of scope this pass:
 *   ngOnInit (route subscriptions), ngOnDestroy, create() (HTTP+navigation) → Pass 2.
 */

import { AssetConstants } from "../../../../common/data/asset-constants";
import {
   MOCK_LISTING_MYSQL,
   MOCK_LISTING_SALESFORCE,
   renderComp,
} from "./datasource-selection-view.component.test-helpers";

// ── Global lifecycle ─────────────────────────────────────────────────────────

afterEach(() => {
   vi.restoreAllMocks();
});

// ── Group 1 — getListings [Risk 1] ───────────────────────────────────────────

describe("DatasourceSelectionViewComponent — getListings", () => {
   it("should return empty array when model is null", async () => {
      const { comp } = await renderComp();
      comp.model = null;

      expect(comp.getListings()).toEqual([]);
   });

   it("should return all listings when no search or category filter is set", async () => {
      const { comp } = await renderComp();

      const result = comp.getListings();

      expect(result).toHaveLength(2);
      expect(result.map(l => l.name)).toContain("MySQL");
      expect(result.map(l => l.name)).toContain("Salesforce");
   });

   it("should filter listings by search string matching the name", async () => {
      const { comp } = await renderComp();
      comp.searchString = "mysql";

      const result = comp.getListings();

      expect(result).toHaveLength(1);
      expect(result[0].name).toBe("MySQL");
   });

   it("should filter listings by search string matching a keyword", async () => {
      const { comp } = await renderComp();
      comp.searchString = "crm";

      const result = comp.getListings();

      expect(result).toHaveLength(1);
      expect(result[0].name).toBe("Salesforce");
   });

   it("should filter listings by selected category", async () => {
      const { comp } = await renderComp();
      comp.selectedCategory = "Cloud";

      const result = comp.getListings();

      expect(result).toHaveLength(1);
      expect(result[0].name).toBe("Salesforce");
   });

   it("should apply both search and category filters together", async () => {
      const { comp } = await renderComp();
      comp.searchString = "mysql";
      comp.selectedCategory = "Cloud"; // MySQL is in Database, not Cloud

      const result = comp.getListings();

      expect(result).toHaveLength(0);
   });
});

// ── Group 2 — isCreateDisabled [Risk 1] ──────────────────────────────────────

describe("DatasourceSelectionViewComponent — isCreateDisabled", () => {
   // 🔁 Regression-sensitive: a selected listing that no longer matches the current search
   // filter must still disable the Create button — otherwise the button sends a stale name.

   it("should return true when selectedListingName is null", async () => {
      const { comp } = await renderComp();
      comp.selectedListingName = null;

      expect(comp.isCreateDisabled()).toBe(true);
   });

   it("should return false when selectedListingName exists in the filtered list", async () => {
      const { comp } = await renderComp();
      comp.selectedListingName = "MySQL";

      expect(comp.isCreateDisabled()).toBe(false);
   });

   it("should return true when the selected listing is filtered out by category", async () => {
      const { comp } = await renderComp();
      comp.selectedListingName = "MySQL"; // MySQL is in Database
      comp.selectedCategory = "Cloud";    // filter leaves only Salesforce

      expect(comp.isCreateDisabled()).toBe(true);
   });
});

// ── Group 3 — cancel (normal path) [Risk 2] ──────────────────────────────────

describe("DatasourceSelectionViewComponent — cancel (normal navigate)", () => {
   // 🔁 Regression-sensitive: parentPath="" must resolve to path="/" in query params;
   // a missing "/" causes the server to reject the navigation as invalid.

   it("should navigate to /portal/tab/data/datasources with path='/' when parentPath is empty", async () => {
      const { comp, routerMock } = await renderComp({ parentPath: "" });

      comp.cancel();

      expect(routerMock.navigate).toHaveBeenCalledWith(
         ["/portal/tab/data/datasources"],
         { queryParams: { path: "/", scope: AssetConstants.QUERY_SCOPE } },
      );
   });

   it("should navigate with the parentPath when it is set", async () => {
      const { comp, routerMock } = await renderComp({ parentPath: "SomeFolder/Sub" });

      comp.cancel();

      expect(routerMock.navigate).toHaveBeenCalledWith(
         ["/portal/tab/data/datasources"],
         { queryParams: { path: "SomeFolder/Sub", scope: AssetConstants.QUERY_SCOPE } },
      );
   });

});
