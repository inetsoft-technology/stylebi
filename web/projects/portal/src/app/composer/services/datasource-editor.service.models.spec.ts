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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { vi } from "vitest";
import { ComponentTool } from "../../common/util/component-tool";
import { DatasourceEditorRequest } from "../data/datasource-editor-request";
import { DatasourceEditorService } from "./datasource-editor.service";
import { DataModelEntry } from "./datasource-models.service";

function entry(kind: DataModelEntry["kind"], extra: Partial<DataModelEntry> = {}): DataModelEntry {
   return {
      kind, name: "N", database: "Sales/Orders", editable: true, deletable: true,
      asset: <any> { name: "N" }, ...extra
   };
}

describe("DatasourceEditorService - data models", () => {
   let service: DatasourceEditorService;
   let operations: any;

   beforeEach(() => {
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      service = TestBed.inject(DatasourceEditorService);
      operations = {
         addLogicalModel: vi.fn(), addExtendModel: vi.fn(), renamePhysicalView: vi.fn(),
         renameLogicalModel: vi.fn(), deletePhysicalView: vi.fn(), deleteLogicalModel: vi.fn()
      };
      (<any> service).operations = operations;
   });

   afterEach(() => vi.restoreAllMocks());

   it("should open the editor tab of each kind of model", () => {
      const requests: DatasourceEditorRequest[] = [];
      service.openRequests.subscribe(r => requests.push(r));

      service.openModel(entry("physicalView", { folder: "F" }));
      service.openModel(entry("logicalModel", { physicalView: "V" }));
      service.openModel(entry("vpm"));

      expect(requests.map(r => r.kind)).toEqual(["physicalView", "logicalModel", "vpm"]);
      expect(requests[2].params.vpmPath).toContain("N");
   });

   it("should start a logical model on its physical view and an extended view or model on its base", () => {
      service.newLogicalModel(entry("physicalView", { name: "View", folder: "F" }));
      expect(operations.addLogicalModel).toHaveBeenCalledWith("Sales/Orders", "View", "F");

      service.createExtended(entry("physicalView", { name: "View", folder: "F" }));
      expect(operations.addExtendModel).toHaveBeenCalledWith("Sales/Orders", "View", null, true, "F");

      service.createExtended(entry("logicalModel", { name: "Model", physicalView: "View" }));
      expect(operations.addExtendModel).toHaveBeenCalledWith("Sales/Orders", "Model", "View", false, null);
   });

   it("should rename and delete views and models through the Portal dialogs", () => {
      const done = vi.fn();

      service.renameModel(entry("physicalView", { description: "d", folder: "F" }), done);
      expect(operations.renamePhysicalView)
         .toHaveBeenCalledWith("N", "Sales/Orders", "d", "F", expect.any(Function));
      service.renameModel(entry("logicalModel", { description: "d" }), done);
      expect(operations.renameLogicalModel).toHaveBeenCalled();

      service.deleteModel(entry("physicalView", { folder: "F" }), done);
      expect(operations.deletePhysicalView).toHaveBeenCalledWith("N", "Sales/Orders", null, "F", expect.any(Function));
      service.deleteModel(entry("logicalModel"), done);
      expect(operations.deleteLogicalModel).toHaveBeenCalled();
   });

   it("should announce a rename with the new name and a delete without one, only after the server accepted it", () => {
      const changes: any[] = [];
      service.modelChanges.subscribe(c => changes.push(c));
      operations.renameLogicalModel.mockImplementation(
         (name: string, db: string, desc: string, folder: string, cb: Function) => cb("Renamed"));
      operations.deletePhysicalView.mockImplementation(
         (name: string, db: string, parent: string, folder: string, cb: Function) => cb());
      const done = vi.fn();

      service.renameModel(entry("logicalModel", { name: "Old" }), done);
      service.deleteModel(entry("physicalView", { name: "View" }), done);

      expect(changes).toEqual([
         { kind: "logicalModel", database: "Sales/Orders", name: "Old", newName: "Renamed" },
         { kind: "physicalView", database: "Sales/Orders", name: "View", newName: null }
      ]);
      expect(done).toHaveBeenCalledTimes(2);
      expect(done).toHaveBeenNthCalledWith(1, "Renamed");
   });

   it("should not announce a rename that kept the name, such as a description change", () => {
      const changes: any[] = [];
      service.modelChanges.subscribe(c => changes.push(c));
      operations.renamePhysicalView.mockImplementation(
         (name: string, db: string, desc: string, folder: string, cb: Function) => cb("N"));

      service.renameModel(entry("physicalView"), vi.fn());
      expect(changes).toEqual([]);
   });

   it("should delete a VPM after the confirmation and not without it", async () => {
      const http = TestBed.inject(HttpTestingController);
      const confirm = vi.spyOn(ComponentTool, "showConfirmDialog");
      const done = vi.fn();

      confirm.mockResolvedValueOnce("cancel");
      service.deleteModel(entry("vpm"), done);
      await Promise.resolve();
      http.expectNone(r => r.url.endsWith("api/data/vpm/remove"));

      confirm.mockResolvedValueOnce("ok");
      service.deleteModel(entry("vpm"), done);
      await Promise.resolve();
      await Promise.resolve();
      const request = http.expectOne(r => r.url.endsWith("api/data/vpm/remove"));
      expect(request.request.body.database).toBe("Sales/Orders");
      request.flush({});
      expect(done).toHaveBeenCalledTimes(1);
   });
});

describe("DatasourceEditorService - VPM rename and delete announcements", () => {
   it("should announce a deleted VPM to the open tabs", async () => {
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      const service = TestBed.inject(DatasourceEditorService);
      const http = TestBed.inject(HttpTestingController);
      const changes: any[] = [];
      service.modelChanges.subscribe(c => changes.push(c));
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");

      service.deleteModel(entry("vpm", { name: "Filter" }), vi.fn());
      await Promise.resolve();
      await Promise.resolve();
      http.expectOne(r => r.url.endsWith("api/data/vpm/remove")).flush({});

      expect(changes).toEqual([{ kind: "vpm", database: "Sales/Orders", name: "Filter", newName: null }]);
      vi.restoreAllMocks();
   });
});
