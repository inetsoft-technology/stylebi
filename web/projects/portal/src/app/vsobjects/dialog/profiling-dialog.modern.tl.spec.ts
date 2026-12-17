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
 * ProfilingDialog, Modern visualization (body.viz-shell) behaviour.
 *   - toolbar: one option row (Group By, Show Value, Show Detail Records, Export button); classic keeps the grid row
 *   - caption: flat .dlg-caption instead of the grey banner
 *   - controls: Export and the header sort icons are real buttons with accessible names
 *   - footer: a single Close button; classic keeps OK
 *   - empty details: "no records" is stated
 *   - keyboard: the first control takes focus on open
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { render, waitFor } from "@testing-library/angular";
import { http, HttpResponse as MswHttpResponse } from "msw";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { server } from "@test-mocks/server";
import { ProfilingDialog } from "./profiling-dialog.component";
import { ModelService } from "../../widget/services/model.service";
import { DownloadService } from "../../../../../shared/download/download.service";
import { BaseTableCellModel } from "../model/base-table-cell-model";

function row(...labels: string[]): BaseTableCellModel[] {
   return labels.map((cellLabel, col) => ({ cellLabel, row: 0, col } as unknown as BaseTableCellModel));
}

async function renderDialog(modern: boolean, tableData: BaseTableCellModel[][], details = false) {
   document.body.classList.remove("viz-shell", "viz-classic");
   document.body.classList.add(modern ? "viz-shell" : "viz-classic");
   server.use(
      http.get("*/api/portal/profile/group-by*", () =>
         MswHttpResponse.json({ fields: [{ label: "Cycle Name", value: "cycle" }] })));
   const result = await render(ProfilingDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         provideHttpClient(),
         ModelService,
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: DownloadService, useValue: { download: vi.fn() } },
      ],
      componentInputs: { objName: "Dash1", isViewsheet: true, tableData },
   });

   if(details) {
      result.fixture.componentInstance._showDetails = true;
      result.fixture.detectChanges();
   }

   return result;
}

describe("ProfilingDialog (modern look)", () => {
   afterEach(() => {
      document.body.classList.remove("viz-shell", "viz-classic");
   });

   it("lays the options out as one toolbar with a labelled Export button in the modern look", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name"), row("UI")]);
      expect(container.querySelector(".profile-toolbar")).not.toBeNull();
      const exportBtn = container.querySelector("button.profile-export") as HTMLButtonElement;
      expect(exportBtn.textContent).toContain("_#(Export)");
      expect(container.querySelector("i.export-icon[role=button]")).toBeNull();
   });

   it("uses a flat caption instead of the grey banner in the modern look", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name"), row("UI")]);
      expect(container.querySelector(".dlg-caption")?.textContent).toContain("_#(Breakdown Chart)");
      expect(container.querySelector(".profile-banner")).toBeNull();
      expect(container.querySelector(".profiling-chart img")?.getAttribute("alt")).toBe("_#(Breakdown Chart)");
   });

   it("has a single Close button in the footer in the modern look", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name"), row("UI")]);
      const buttons = Array.from(container.querySelectorAll(".modal-footer button"));
      expect(buttons.map(b => b.textContent?.trim())).toEqual(["_#(Close)"]);
   });

   it("keeps the classic markup in the classic look", async () => {
      const { container } = await renderDialog(false, [row("Cycle Name"), row("UI")]);
      expect(container.querySelector(".profile-toolbar")).toBeNull();
      expect(container.querySelector(".dlg-caption")).toBeNull();
      expect(container.querySelector(".profile-banner")).not.toBeNull();
      expect(container.querySelector("i.export-icon[role=button]")).not.toBeNull();
      expect(container.querySelector(".profile-modern")).toBeNull();
      expect(container.querySelector(".modal-footer button")?.textContent?.trim()).toBe("_#(OK)");
   });

   it("turns the header sort icons into named buttons in the modern look", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name", "Spend"), row("UI", "1")], true);
      const sortBtns = Array.from(container.querySelectorAll("button.profile-sort-btn"));
      expect(sortBtns.length).toBe(2);
      expect(sortBtns[0].getAttribute("aria-label")).toContain("Cycle Name");
   });

   it("keeps the plain sort icons in the classic look", async () => {
      const { container } = await renderDialog(false, [row("Cycle Name", "Spend"), row("UI", "1")], true);
      expect(container.querySelectorAll("button.profile-sort-btn").length).toBe(0);
      expect(container.querySelectorAll("i.sort-icon").length).toBe(2);
   });

   it("states 'no records' when the details table has only the header row (modern look)", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name")], true);
      expect(container.querySelector(".profile-empty")?.textContent).toContain("_#(no records)");
   });

   it("does not state 'no records' when there are rows", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name"), row("UI")], true);
      expect(container.querySelector(".profile-empty")).toBeNull();
   });

   it("moves focus to the first control on open in the modern look", async () => {
      const { container } = await renderDialog(true, [row("Cycle Name"), row("UI")]);
      await waitFor(() => {
         const first = container.querySelector(".modal-body button, .modal-body input");
         expect(document.activeElement).toBe(first);
      });
   });
});
