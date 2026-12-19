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
import { Injector } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { vi } from "vitest";
import { ComponentTool } from "../../common/util/component-tool";
import { buildDatasourceEditorRequest } from "../data/datasource-editor-request";
import { checkDatasourceEditorAccess } from "./datasource-editor-access";

describe("checkDatasourceEditorAccess", () => {
   let http: HttpTestingController;
   let injector: Injector;

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [provideHttpClient(), provideHttpClientTesting(), { provide: NgbModal, useValue: {} }]
      });
      http = TestBed.inject(HttpTestingController);
      injector = TestBed.inject(Injector);
   });

   afterEach(() => vi.restoreAllMocks());

   it("should let an editor without a Portal guard open", () => {
      const result = vi.fn();

      checkDatasourceEditorAccess(
         buildDatasourceEditorRequest({ kind: "datasource", path: "Sales/Orders" }), injector)
         .subscribe(result);

      expect(result).toHaveBeenCalledWith(true);
   });

   it("should refuse a model the user may not edit, as the Portal does", () => {
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
      const result = vi.fn();

      checkDatasourceEditorAccess(
         buildDatasourceEditorRequest({ kind: "physicalView", database: "Sales", name: "V" }), injector)
         .subscribe(result);
      http.expectOne(req => req.url.startsWith("../api/data/model/checkEditable/")).flush(false);

      expect(result).toHaveBeenCalledWith(false);
      expect(dialog).toHaveBeenCalledTimes(1);
   });

   it("should refuse the chooser in a folder the user cannot write to", () => {
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");
      const result = vi.fn();

      checkDatasourceEditorAccess(
         buildDatasourceEditorRequest({ kind: "listing", parentPath: "Sales" }), injector)
         .subscribe(result);
      http.expectOne(req => req.url === "../api/data/datasources/folderPermission")
         .flush({ writable: false });

      expect(result).toHaveBeenCalledWith(false);
      expect(dialog).toHaveBeenCalledTimes(1);
   });

   it("should open a model the user may edit", () => {
      const result = vi.fn();

      checkDatasourceEditorAccess(
         buildDatasourceEditorRequest({ kind: "vpm", database: "Sales", name: "R" }), injector)
         .subscribe(result);
      http.expectOne(req => req.url.startsWith("../api/data/model/checkEditable/")).flush(true);

      expect(result).toHaveBeenCalledWith(true);
   });
});
