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
import {
   DataModelEntry, DatasourceModelsService, modelEditorOptions, sortModelEntries, toModelEntry
} from "./datasource-models.service";

const item = (type: string, name: string, extra: any = {}) => ({
   type, name, databaseName: "Orders", editable: true, deletable: true, ...extra
});

describe("toModelEntry", () => {
   it("should map physical views, logical models and VPMs", () => {
      expect(toModelEntry(item("physical_model", "V"), "Orders").kind).toBe("physicalView");
      const lm = toModelEntry(item("logical_model", "M", { physicalModel: "V", folderName: "F" }), "Orders");
      expect(lm.kind).toBe("logicalModel");
      expect(lm.physicalView).toBe("V");
      expect(lm.folder).toBe("F");
      expect(toModelEntry(item("vpm", "P"), "Orders").kind).toBe("vpm");
   });

   it("should skip folders and extended views and models", () => {
      expect(toModelEntry(item("folder", "F"), "Orders")).toBeNull();
      expect(toModelEntry(item("physical_model", "E", { parentView: "V" }), "Orders")).toBeNull();
      expect(toModelEntry(item("logical_model", "E", { parentModel: "M" }), "Orders")).toBeNull();
   });
});

describe("sortModelEntries", () => {
   it("should order views, then models, then VPMs, each by name ascending, ignoring case", () => {
      const entries = ["vpm:b", "logicalModel:Zed", "physicalView:b", "logicalModel:alpha", "physicalView:A",
         "vpm:A"].map(s => <DataModelEntry> <any> { kind: s.split(":")[0], name: s.split(":")[1] });

      expect(sortModelEntries(entries).map(e => e.kind + ":" + e.name)).toEqual([
         "physicalView:A", "physicalView:b", "logicalModel:alpha", "logicalModel:Zed", "vpm:A", "vpm:b"]);
   });
});

describe("modelEditorOptions", () => {
   it("should open each kind with its own editor and keep its folder", () => {
      const base = { name: "N", database: "Orders", editable: true, deletable: true, asset: <any> {} };

      expect(modelEditorOptions({ ...base, kind: "physicalView", folder: "F" }))
         .toEqual({ kind: "physicalView", database: "Orders", name: "N", folder: "F" });
      expect(modelEditorOptions({ ...base, kind: "logicalModel", physicalView: "V" }))
         .toEqual({ kind: "logicalModel", database: "Orders", physicalView: "V", name: "N", folder: "" });
      expect(modelEditorOptions({ ...base, kind: "vpm" }))
         .toEqual({ kind: "vpm", database: "Orders", name: "N" });
   });
});

describe("DatasourceModelsService", () => {
   let http: HttpTestingController;
   let service: DatasourceModelsService;

   beforeEach(() => {
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      http = TestBed.inject(HttpTestingController);
      service = TestBed.inject(DatasourceModelsService);
   });

   it("should ask for the flat list and the VPMs and return them sorted", () => {
      let result: DataModelEntry[];
      service.list("Sales/Orders", true).subscribe(r => result = r);

      const browse = http.expectOne(r => r.url.endsWith("api/data/database/dataModel/browse"));
      expect(browse.request.params.get("flat")).toBe("true");
      expect(browse.request.params.get("database")).toBe("Sales/Orders");
      browse.flush({ listModel: { items: [item("logical_model", "M"), item("folder", "F"),
         item("physical_model", "V")] } });
      http.expectOne(r => r.url.includes("api/data/vpm/browse/Sales/Orders"))
         .flush({ items: [item("vpm", "P")] });

      expect(result.map(e => e.name)).toEqual(["V", "M", "P"]);
   });

   it("should not ask for VPMs when they are not offered, and accept a VPM list without items", () => {
      let result: DataModelEntry[];
      service.list("Orders", false).subscribe(r => result = r);
      http.expectOne(r => r.url.endsWith("dataModel/browse")).flush({ listModel: { items: null } });
      http.expectNone(r => r.url.includes("api/data/vpm/browse/"));
      expect(result).toEqual([]);

      service.list("Orders", true).subscribe(r => result = r);
      http.expectOne(r => r.url.endsWith("dataModel/browse")).flush({ listModel: { items: [] } });
      http.expectOne(r => r.url.includes("api/data/vpm/browse/")).flush({ items: null });
      expect(result).toEqual([]);
   });
});
