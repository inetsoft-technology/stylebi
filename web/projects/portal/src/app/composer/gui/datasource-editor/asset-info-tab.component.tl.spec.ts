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
 * The shared Info tab (#84708) reads the metadata of the clicked worksheet from the Portal's
 * folder browser endpoint, a data model from the model list, and follows the tab's parameters.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { convertToParamMap } from "@angular/router";
import { render, screen } from "@testing-library/angular";
import { BehaviorSubject, of } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { DatasourceEditorHost } from "../../../portal/data/data-datasource-browser/datasource-editor-host";
import { DatasourceModelsService } from "../../services/datasource-models.service";
import { AssetInfoTabComponent } from "./asset-info-tab.component";

describe("AssetInfoTabComponent", () => {
   const params = new BehaviorSubject(convertToParamMap({}));
   const worksheet = (path: string) => convertToParamMap({
      assetType: "worksheet", path: Tool.byteEncode(path), scope: "1", name: Tool.byteEncode(path.substring(path.lastIndexOf("/") + 1))
   });

   async function setup(models: any[] = []) {
      params.next(worksheet("Examples/Sales"));
      const result = await render(AssetInfoTabComponent, {
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: DatasourceEditorHost, useValue: { paramMap: params.asObservable() } },
            { provide: DatasourceModelsService, useValue: { list: vi.fn(() => of(models)) } }
         ]
      });
      return { ...result, http: TestBed.inject(HttpTestingController) };
   }

   it("should show the worksheet found in its folder's browser listing", async () => {
      const { http, fixture } = await setup();
      const req = http.expectOne(r => r.url === "../api/portal/data/browser/Examples");
      expect(req.request.params.get("scope")).toBe("1");
      req.flush({ files: [{ path: "Examples/Other", name: "Other" },
         { path: "Examples/Sales", name: "Sales", createdBy: "admin", createdDateLabel: "2026-12-16" }] });
      http.match(() => true).forEach(r => r.flush({}));
      fixture.detectChanges();

      expect(await screen.findByText("Sales")).toBeTruthy();
      expect(await screen.findByText("admin")).toBeTruthy();
   });

   it("should still show the name when the metadata cannot be read", async () => {
      const { http, fixture } = await setup();
      http.expectOne(r => r.url.startsWith("../api/portal/data/browser"))
         .flush("", { status: 500, statusText: "error" });
      http.match(() => true).forEach(r => r.flush({}));
      fixture.detectChanges();

      expect(await screen.findByText("Sales")).toBeTruthy();
   });

   it("should show another item when the tab's parameters change", async () => {
      const { http, fixture } = await setup();
      http.expectOne(r => r.url === "../api/portal/data/browser/Examples").flush({ files: [] });
      http.match(() => true).forEach(r => r.flush({}));

      params.next(worksheet("Reports/Forecast"));
      http.expectOne(r => r.url === "../api/portal/data/browser/Reports").flush({ files: [] });
      http.match(() => true).forEach(r => r.flush({}));
      fixture.detectChanges();

      expect(await screen.findByText("Forecast")).toBeTruthy();
   });

   it("should show a data model from the model list", async () => {
      const { fixture } = await setup([{ kind: "logicalModel", name: "Order Model",
         createdBy: "admin", createdDateLabel: "2026-12-01", description: "", editable: true,
         physicalView: "Order View", database: "DB" }]);
      params.next(convertToParamMap({ assetType: "logicalModel", path: Tool.byteEncode("DB/Order Model"),
         database: Tool.byteEncode("DB"), name: Tool.byteEncode("Order Model"), scope: "" }));
      fixture.detectChanges();

      expect(await screen.findByText("Order Model")).toBeTruthy();
      expect(await screen.findByText("Order View")).toBeTruthy();
   });
});
