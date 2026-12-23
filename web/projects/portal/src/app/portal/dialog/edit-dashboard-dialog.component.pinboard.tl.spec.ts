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
 * EditDashboardDialog - rendered template checks for the Pinboard walk bugs.
 *   - Enter in the Pin Name field must not submit the form natively (page reload).
 *   - Pin Name has a maximum length.
 */

import { provideHttpClient } from "@angular/common/http";
import { Component, NO_ERRORS_SCHEMA } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { of } from "rxjs";

import { RepositoryTreeComponent } from "../../widget/repository-tree/repository-tree.component";
import { RepositoryTreeService } from "../../widget/repository-tree/repository-tree.service";
import { EditDashboardDialog } from "./edit-dashboard-dialog.component";
import { createEditDashboardDialogRootNode } from "./edit-dashboard-dialog.component.test-helpers";

@Component({ selector: "repository-tree", template: "", standalone: true })
class RepositoryTreeStub {}

afterEach(() => {
   vi.restoreAllMocks();
});

async function renderDialog() {
   return render(EditDashboardDialog, {
      providers: [
         provideHttpClient(),
         {
            provide: RepositoryTreeService,
            useValue: { getRootFolder: vi.fn().mockReturnValue(of(createEditDashboardDialogRootNode())) }
         },
         { provide: NgbModal, useValue: { open: vi.fn() } },
      ],
      importOverrides: [{ replace: RepositoryTreeComponent, with: RepositoryTreeStub }],
      schemas: [NO_ERRORS_SCHEMA],
   });
}

describe("EditDashboardDialog - Pinboard walk bugs", () => {
   it("should not let Enter in the Pin Name field submit the form natively", async () => {
      const { container } = await renderDialog();
      const form = container.querySelector("form");
      const submit = new Event("submit", { cancelable: true, bubbles: true });

      form.dispatchEvent(submit);

      expect(submit.defaultPrevented).toBe(true);
   });

   it("should limit the Pin Name length", async () => {
      const { container } = await renderDialog();
      const input = container.querySelector<HTMLInputElement>("input.dashboard_name_id");

      expect(input.maxLength).toBe(100);
   });
});
