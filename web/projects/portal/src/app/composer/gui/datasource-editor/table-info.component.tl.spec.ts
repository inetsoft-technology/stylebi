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
 * The database table view of the Info tab (#85719): columns, sample rows, why there are none,
 * and the New Data Worksheet button.
 */
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { fireEvent, render, screen } from "@testing-library/angular";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { TableInfoComponent, TablePreview } from "./table-info.component";

describe("TableInfoComponent", () => {
   const entry: any = { path: "Orders/TABLE/SA/CONTACTS" };
   const preview = (changes: Partial<TablePreview> = {}): TablePreview => ({
      catalog: null, schema: "SA", tableType: "TABLE",
      columns: [{ name: "FIRST_NAME", type: "string" }],
      rowsStatus: "OK", headers: ["FIRST_NAME"], rows: [["Ana"]], ...changes
   });

   async function setup(worksheetAllowed = true) {
      const editors = { worksheetAllowed, newWorksheetFromTable: vi.fn() };
      const result = await render(TableInfoComponent, {
         componentInputs: { table: { name: "CONTACTS", dataSource: "Orders", entry } },
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: DatasourceEditorService, useValue: editors }
         ]
      });
      const request = TestBed.inject(HttpTestingController)
         .expectOne(r => r.url === "../api/composer/table-preview");

      return {
         ...result, editors, request,
         answer: (body: TablePreview) => {
            request.flush(body);
            result.fixture.detectChanges();
         }
      };
   }

   it("should ask for the table by data source and path", async () => {
      const { request } = await setup();

      expect(request.request.params.get("dataSource")).toBe("Orders");
      expect(request.request.params.get("path")).toBe(entry.path);
   });

   it("should show the columns and sample rows, and start a worksheet from the table", async () => {
      const { answer, editors } = await setup();
      answer(preview());

      expect(screen.getByRole("columnheader", { name: "FIRST_NAME" })).toBeTruthy();
      expect(screen.getByRole("cell", { name: "Ana" })).toBeTruthy();
      fireEvent.click(screen.getByRole("button", { name: /New Data Worksheet/ }));
      expect(editors.newWorksheetFromTable).toHaveBeenCalledWith(entry);
   });

   it("should offer no worksheet and show no rows without permission", async () => {
      const { answer } = await setup(false);
      answer(preview({ rowsStatus: "NOT_PERMITTED", headers: [], rows: [] }));

      expect(screen.queryByRole("button", { name: /New Data Worksheet/ })).toBeNull();
      expect(screen.queryByRole("table")).toBeNull();
      expect(screen.getByText(/composer.tablePreview.notPermitted/)).toBeTruthy();
   });

   it("should say that the table could not be read", async () => {
      const { request, fixture } = await setup();
      request.flush("", { status: 404, statusText: "Not Found" });
      fixture.detectChanges();

      expect(screen.getByRole("alert").textContent).toContain("composer.tablePreview.failed");
      expect(screen.queryByRole("button", { name: /New Data Worksheet/ })).toBeNull();
   });
});
