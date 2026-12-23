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
 * #85258: Select Dashboard: Enter submits with a selection and does nothing without one.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";
import { of } from "rxjs";

import { SelectDashboardDialog } from "./select-dashboard-dialog.component";
import { RepositoryTreeService } from "../../../../widget/repository-tree/repository-tree.service";
import { ModalHeaderComponent } from "../../../../widget/modal-header/modal-header.component";
import { EnterSubmitDirective } from "../../../../widget/directive/enter-submit.directive";
import { RepositoryEntryType } from "../../../../../../../shared/data/repository-entry-type.enum";

function pressEnter(root: HTMLElement): void {
   const body = root.querySelector(".modal-body");
   const ev = new KeyboardEvent("keydown", { key: "Enter", bubbles: true, cancelable: true });
   Object.defineProperty(ev, "keyCode", { value: 13 });
   body.dispatchEvent(ev);
}

async function open() {
   return render(SelectDashboardDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [ModalHeaderComponent, EnterSubmitDirective],
      providers: [{ provide: RepositoryTreeService, useValue: { getRootFolder: () => of(null) } }],
   });
}

describe("Select Dashboard Enter (#85258)", () => {
   it("Enter with a selected dashboard commits it", async () => {
      const { fixture } = await open();
      const entry: any = { type: RepositoryEntryType.VIEWSHEET, path: "Dash" };
      const commit = vi.fn();
      fixture.componentInstance.onCommit.subscribe(commit);
      fixture.componentInstance.nodeSelected({ data: entry } as any);

      pressEnter(fixture.nativeElement);

      expect(commit).toHaveBeenCalledWith(entry);
   });

   it("Enter with no selection does nothing", async () => {
      const { fixture } = await open();
      const commit = vi.fn();
      const cancel = vi.fn();
      fixture.componentInstance.onCommit.subscribe(commit);
      fixture.componentInstance.onCancel.subscribe(cancel);

      pressEnter(fixture.nativeElement);

      expect(commit).not.toHaveBeenCalled();
      expect(cancel).not.toHaveBeenCalled();
   });
});
