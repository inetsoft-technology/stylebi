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
 * DynamicComboBox.wizScopedColumns (wiz migration D34).
 *
 * The wiz client added `assemblyName` bindings to dynamic value combos that had none, for its
 * pairing. The formula dialog loads its column tree and script definitions for `assemblyName`, so
 * on those combos (`wizScopedColumns`) it does that only for a server with the wiz service, and
 * otherwise sends the requests the combo sent before the binding existed. A combo whose
 * `assemblyName` binding predates the wiz client (the binding editors, the chart's general pane)
 * is not marked and is not affected.
 *
 * HTTP: the dialog's column tree and script definition requests go through the real
 * FormulaEditorService to MSW and are recorded on the wire.
 */
import { provideHttpClient } from "@angular/common/http";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { firstValueFrom } from "rxjs";
import { server } from "@test-mocks/server";
import { ComponentTool } from "../../common/util/component-tool";
import { provideWizAvailable } from "../../composer/gui/wiz/services/wiz-availability.test-helpers";
import { FormulaEditorService } from "../formula-editor/formula-editor.service";
import { DynamicComboBox } from "./dynamic-combo-box.component";

let requests: string[];
const record = ({ request }: { request: Request }) => {
   const url = new URL(request.url);
   requests.push(url.pathname + url.search);
};

async function openDialog(props: Record<string, any>, wizService: boolean): Promise<any> {
   const { fixture } = await render(DynamicComboBox, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: { open: vi.fn() } },
         ...(wizService ? [provideWizAvailable()] : []),
      ],
      componentProperties: { variables: [], values: [], grayedOutValues: [], vsId: "rt-1", ...props },
   });
   const dialog: any = {};
   vi.spyOn(ComponentTool, "showDialog").mockReturnValue(dialog);
   (fixture.componentInstance as DynamicComboBox).showFormulaEditor();
   return dialog;
}

/** What the formula dialog requests for the assembly the combo gave it (populateColumnTree, populateScriptDefinitions). */
async function dialogRequests(dialog: any): Promise<string[]> {
   const service = TestBed.inject(FormulaEditorService);
   await firstValueFrom(service.getColumnTreeNode(dialog.vsId, dialog.assemblyName, true));
   await firstValueFrom(service.getScriptDefinitions(dialog.vsId, dialog.assemblyName, true));
   return requests;
}

beforeEach(() => {
   requests = [];
   server.events.on("request:start", record);
   server.use(
      http.get("*/api/vsscriptable/columnTree", () => HttpResponse.json({ children: [] })),
      http.get("*/api/vsscriptable/scriptDefinition", () => HttpResponse.json({})));
});

afterEach(() => {
   server.events.removeListener("request:start", record);
   vi.restoreAllMocks();
});

describe("DynamicComboBox — wizScopedColumns [D34]", () => {
   const WIZ_SITE = { assemblyName: "Gauge1", wizScopedColumns: true, dynamicProperty: "min" };

   it("loads the dialog's trees without an assembly on a server without the wiz service", async () => {
      const dialog = await openDialog(WIZ_SITE, false);

      expect(dialog.assemblyName).toBeNull();
      expect(await dialogRequests(dialog)).toEqual([
         "/api/vsscriptable/columnTree?vsId=rt-1&isCondition=true",
         "/api/vsscriptable/scriptDefinition?vsId=rt-1&isCondition=true",
      ]);
   });

   it("scopes the dialog's trees to the assembly on a server with the wiz service", async () => {
      const dialog = await openDialog(WIZ_SITE, true);

      expect(dialog.assemblyName).toBe("Gauge1");
      expect(await dialogRequests(dialog)).toEqual([
         "/api/vsscriptable/columnTree?vsId=rt-1&assemblyName=Gauge1&isCondition=true",
         "/api/vsscriptable/scriptDefinition?vsId=rt-1&assemblyName=Gauge1&isCondition=true",
      ]);
   });

   it.each([false, true])("keeps an assemblyName binding the wiz client did not add (wiz service %s)",
      async (wizService) => {
         const dialog = await openDialog({ assemblyName: "Chart1" }, wizService);

         expect(dialog.assemblyName).toBe("Chart1");
      });
});
