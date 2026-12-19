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
 * DatasourceSelectionViewComponent run by a DatasourceEditorHost: the input comes from the host,
 * leaving goes through the host, and no ActivatedRoute or Router is provided.
 */
import "@angular/compiler";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { convertToParamMap, NavigationExtras, ParamMap } from "@angular/router";
import { render } from "@testing-library/angular";
import { Observable, of } from "rxjs";
import { vi } from "vitest";
import { GettingStartedService } from "../../../../widget/dialog/getting-started-dialog/service/getting-started.service";
import { DatasourceType } from "../datasource-type";
import { DatasourceEditorHost } from "../datasource-editor-host";
import { MOCK_MODEL } from "./datasource-selection-view.component.test-helpers";
import { DatasourceSelectionViewComponent } from "./datasource-selection-view.component";
import { DatasourceSelectionService } from "./datasource-selection.service";

class FakeHost extends DatasourceEditorHost {
   readonly navigate = vi.fn((_commands: any[], _extras?: NavigationExtras) => Promise.resolve(true));

   get paramMap(): Observable<ParamMap> {
      return of(convertToParamMap({ parentPath: "Sales" }));
   }

   get queryParamMap(): Observable<ParamMap> {
      return of(convertToParamMap({}));
   }
}

async function renderHosted(type: DatasourceType = DatasourceType.JDBC) {
   const host = new FakeHost();
   const { fixture } = await render(DatasourceSelectionViewComponent, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         { provide: DatasourceEditorHost, useValue: host },
         { provide: GettingStartedService,
           useValue: { isConnectTo: vi.fn().mockReturnValue(false), continue: vi.fn() } }
      ],
      componentProviders: [{
         provide: DatasourceSelectionService,
         useValue: {
            getDatasourceSelectionViewModel: vi.fn().mockReturnValue(of(MOCK_MODEL)),
            getDataSourceType: vi.fn().mockReturnValue(of(type))
         }
      }]
   });

   return { comp: fixture.componentInstance as DatasourceSelectionViewComponent, host };
}

describe("DatasourceSelectionViewComponent with a host", () => {
   it("should take the parent folder from the host and open the editor through it", async () => {
      const { comp, host } = await renderHosted();

      comp.create("MySQL");

      expect(host.navigate).toHaveBeenCalledTimes(1);
      expect(host.navigate.mock.calls[0][0])
         .toEqual(["datasources/database/listing", "MySQL", "Sales"]);
   });

   it("should leave to the data source listing through the host on Cancel", async () => {
      const { comp, host } = await renderHosted();

      comp.cancel();

      expect(host.navigate).toHaveBeenCalledWith(["/portal/tab/data/datasources"],
         { queryParams: { path: "Sales", scope: expect.anything() } });
   });
});
