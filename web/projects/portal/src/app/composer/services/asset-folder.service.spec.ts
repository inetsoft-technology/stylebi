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
 * Bug #84831 step 3: AssetFolderService, the folder listing and the "does the folder still exist"
 * check behind the Dashboards page and the Save As folder of a new sheet.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { AssetType } from "../../../../../shared/data/asset-type";
import { AssetFolderService } from "./asset-folder.service";

const isTreeCall = (r: any) => r.method === "POST" && r.url.endsWith("api/composer/asset_tree");

describe("AssetFolderService", () => {
   let service: AssetFolderService;
   let http: HttpTestingController;

   beforeEach(() => {
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      service = TestBed.inject(AssetFolderService);
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => http.verify());

   it("should build the identifier of a folder entry the server rebuilds, global and private", () => {
      expect(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "Examples").identifier)
         .toBe("1^4097^__NULL__^Examples");
      expect(service.entryOf(1, AssetType.FOLDER, "/").identifier).toBe("1^1^__NULL__^/");
      expect(service.entryOf(4, AssetType.REPOSITORY_FOLDER, "", "anonymous~;~host-org").identifier)
         .toBe("4^4097^anonymous~;~host-org^/");
   });

   it("should list the children of a folder with the tree's call, published and not shared", () => {
      let result: any[];
      service.children(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "Examples"))
         .subscribe(nodes => result = nodes);
      const req = http.expectOne(isTreeCall);
      expect(req.request.params.get("includeViewsheets")).toBe("true");
      expect(req.request.params.get("includeWorksheets")).toBe("true");
      expect(req.request.params.get("includeDatasources")).toBe("false");
      expect(req.request.body.targetEntry.path).toBe("Examples");
      expect(req.request.body.publish).toBe(true);
      expect(req.request.body.shared).toBe(false);
      req.flush({ treeNodeModel: { children: [{ label: "a", data: {} }] } });
      expect(result.length).toBe(1);
   });

   it("should treat an answer without children as an empty list", () => {
      let result: any[];
      service.children(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "x")).subscribe(n => result = n);
      http.expectOne(isTreeCall).flush({});
      expect(result).toEqual([]);
   });

   it("should say the root exists without asking the server", () => {
      let exists: boolean;
      service.exists(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "/")).subscribe(e => exists = e);
      expect(exists).toBe(true);
   });

   it("should look for a folder in the listing of its parent", () => {
      const results: boolean[] = [];
      service.exists(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "A/B")).subscribe(e => results.push(e));
      http.expectOne(r => isTreeCall(r) && r.body.targetEntry.path === "A")
         .flush({ treeNodeModel: { children: [{ label: "B", data: { path: "A/B" } }] } });
      service.exists(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "A/C")).subscribe(e => results.push(e));
      http.expectOne(r => isTreeCall(r) && r.body.targetEntry.path === "A")
         .flush({ treeNodeModel: { children: [{ label: "B", data: { path: "A/B" } }] } });
      expect(results).toEqual([true, false]);
   });

   it("should look in the root for a top-level folder", () => {
      let exists: boolean;
      service.exists(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "Top")).subscribe(e => exists = e);
      http.expectOne(r => isTreeCall(r) && r.body.targetEntry.path === "/")
         .flush({ treeNodeModel: { children: [{ label: "Top", data: { path: "Top" } }] } });
      expect(exists).toBe(true);
   });

   it("should answer false for a failed request and for no folder", () => {
      const results: boolean[] = [];
      service.exists(service.entryOf(1, AssetType.REPOSITORY_FOLDER, "A/B")).subscribe(e => results.push(e));
      http.expectOne(isTreeCall).flush("x", { status: 500, statusText: "Server Error" });
      service.exists(null).subscribe(e => results.push(e));
      expect(results).toEqual([false, false]);
   });

   it("should read the current user once and keep its key", () => {
      const keys: string[] = [];
      service.currentUserKey().subscribe(k => keys.push(k));
      http.expectOne(r => r.url.endsWith("api/portal/get-current-user"))
         .flush({ name: { name: "admin", orgID: "host-org" } });
      service.currentUserKey().subscribe(k => keys.push(k));
      expect(keys.length).toBe(2);
      expect(keys[1]).toBe(keys[0]);
   });
});
