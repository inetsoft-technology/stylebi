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
 * #85226: footer button order of the Email, Export and Bookmark Properties dialogs.
 * Modern look (body.viz-shell): Cancel, OK (primary last). Classic: OK, Cancel as before.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ReactiveFormsModule } from "@angular/forms";
import { provideHttpClient } from "@angular/common/http";
import { render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";

import { EmailDialog } from "./email/email-dialog.component";
import { ExportDialog } from "./export-dialog.component";
import { BookmarkPropertyDialog } from "./bookmark-property-dialog.component";
import { EmailDialogModel } from "../model/email-dialog-model";
import { ExportDialogModel } from "../model/export-dialog-model";
import { FileFormatPaneModel } from "../model/file-format-pane-model";
import { FileFormatType } from "../model/file-format-type";
import { VSBookmarkType } from "../model/vs-bookmark-info-model";
import { ModelService } from "../../widget/services/model.service";

const fileFormat: FileFormatPaneModel = {
   formatType: FileFormatType.EXPORT_TYPE_EXCEL,
   matchLayout: false,
   expandSelections: false,
   includeCurrent: true,
   linkVisible: false,
   sendLink: false,
   selectedBookmarks: [],
   allBookmarks: [],
   allBookmarkLabels: [],
   expandEnabled: false,
   onlyDataComponents: false,
};
const exportTypes = [{ label: "Excel", value: "Excel" }, { label: "PDF", value: "PDF" }];
const common = {
   schemas: [NO_ERRORS_SCHEMA],
   imports: [ReactiveFormsModule],
   providers: [provideHttpClient(), ModelService, { provide: NgbModal, useValue: { open: vi.fn() } }],
};

async function renderEmail() {
   const model: EmailDialogModel = {
      id: "",
      emailPaneModel: {
         toAddress: "test@example.com", ccAddress: "", fromAddress: "", fromAddressEnabled: false,
         subject: "", message: "", userDialogEnabled: false, emailAddrDialogModel: { rootTree: {} },
      } as any,
      fileFormatPaneModel: fileFormat,
      historyEnabled: false,
   };
   return render(EmailDialog, {
      ...common,
      componentInputs: { model, exportTypes, sendFunction: vi.fn() },
   });
}

async function renderExport() {
   const model: ExportDialogModel = { fileFormatPaneModel: fileFormat };
   return render(ExportDialog, {
      ...common,
      componentInputs: { model, runtimeId: "rt", exportTypes },
   });
}

async function renderBookmark() {
   return render(BookmarkPropertyDialog, {
      ...common,
      componentInputs: {
         model: { name: "Mine", type: VSBookmarkType.PRIVATE, owner: { name: "a", orgID: "o" },
                  defaultBookmark: false },
         runtimeId: "vs1", assetId: "2^user^alice", shareToAllDisabled: false,
      },
   });
}

const cases: [string, () => Promise<{ fixture: { nativeElement: HTMLElement; componentInstance: any } }>,
              string][] = [
   ["Email", renderEmail, "cancel"],
   ["Export", renderExport, "close"],
   ["Bookmark Properties", renderBookmark, "cancelChanges"],
];

describe("Footer button order (#85226)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   const footerButtons = (root: HTMLElement) =>
      Array.from(root.querySelectorAll<HTMLButtonElement>(".modal-footer button"));
   const label = (b: HTMLElement) => b.textContent.replace(/\s+/g, " ").trim();

   for(const [name, open, cancelFn] of cases) {
      it(`${name}: modern look draws Cancel before the primary OK`, async () => {
         document.body.classList.add("viz-shell");
         const { fixture } = await open();
         const buttons = footerButtons(fixture.nativeElement);

         expect(buttons.map(label)).toEqual(["_#(Cancel)", "_#(OK)"]);
         expect(buttons[1].classList).toContain("btn-primary");
         expect(buttons[0].classList).toContain("btn-default");
      });

      it(`${name}: modern Cancel still calls ${cancelFn}()`, async () => {
         document.body.classList.add("viz-shell");
         const { fixture } = await open();
         const spy = vi.spyOn(fixture.componentInstance, cancelFn).mockImplementation(() => {});

         footerButtons(fixture.nativeElement)[0].click();

         expect(spy).toHaveBeenCalledTimes(1);
      });

      it(`${name}: Classic keeps OK before Cancel`, async () => {
         const { fixture } = await open();
         const buttons = footerButtons(fixture.nativeElement);

         expect(buttons.map(label)).toEqual(["_#(OK)", "_#(Cancel)"]);
         expect(buttons[0].classList).toContain("btn-primary");
      });
   }
});
