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
 * ExportDialog — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — ok(): HTTP validation → onCommit dispatch chain
 *   Group 2 [Risk 2] — ok() guard: three-condition check (includeCurrent/bookmarks/formatType)
 *   Group 3 [Risk 1] — close(), ngOnInit, isEmptyTable()
 *
 * Confirmed bugs (it.fails): none
 *
 * Suspected bugs (header only):
 *   Suspicion A — ok(): no takeUntilDestroyed on the HTTP subscription; if the dialog is
 *     destroyed while the request is in flight, ok2() will still fire on a dead component.
 *     Practical impact is low (short-lived dialog).
 *
 * Out of scope:
 *   getExportTypes()  — trivially returns this.exportTypes; no logic to contract-test
 *   initForm()        — called by ngOnInit; covered transitively
 *   ok2()             — called by ok() on success; covered transitively
 *   saveToStorage()   — called by ok2(); covered transitively via onCommit assertion
 *   getStorageModel() — called by ngOnInit; LocalStorage is empty in test env so branch skipped
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ReactiveFormsModule } from "@angular/forms";
import { provideHttpClient } from "@angular/common/http";
import { render, waitFor } from "@testing-library/angular";
import { http, HttpResponse as MswHttpResponse } from "msw";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY, Subject } from "rxjs";

import { server } from "@test-mocks/server";
import { ComponentTool } from "../../common/util/component-tool";
import { ExportDialog } from "./export-dialog.component";
import { ExportDialogModel } from "../model/export-dialog-model";
import { FileFormatPaneModel } from "../model/file-format-pane-model";
import { FileFormatType } from "../model/file-format-type";
import { LocalStorage } from "../../common/util/local-storage.util";
import { UntypedFormControl } from "@angular/forms";

// Allows partial overrides of the nested fileFormatPaneModel (deep merge in makeModel)
interface ModelOverrides {
   fileFormatPaneModel?: Partial<FileFormatPaneModel>;
}

// ---------------------------------------------------------------------------
// Shared fixtures
// ---------------------------------------------------------------------------

// saveToStorage() writes to localStorage on every ok() success; clear between tests
// so getStorageModel() in ngOnInit does not overwrite the test's model settings.
// MODAL_MOCK.open is cleared here (not per-describe) so future describe groups don't
// need to remember to add their own mockClear().
beforeEach(() => {
   localStorage.clear();
   MODAL_MOCK.open.mockClear();
});

// ComponentTool.showMessageDialog calls modal.componentInstance["onCommit"].subscribe()
const MODAL_MOCK = {
   open: vi.fn().mockImplementation(() => ({
      result: EMPTY,
      componentInstance: { onCommit: new Subject<string>() },
      close: vi.fn(),
      dismiss: vi.fn(),
   })),
};

function makeModel(overrides: ModelOverrides = {}): ExportDialogModel {
   const base: ExportDialogModel = {
      fileFormatPaneModel: {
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
      },
   };
   return {
      ...base,
      fileFormatPaneModel: overrides.fileFormatPaneModel
         ? { ...base.fileFormatPaneModel, ...overrides.fileFormatPaneModel }
         : base.fileFormatPaneModel,
   };
}

async function renderComponent(opts: {
   modelOverrides?: ModelOverrides;
   runtimeId?: string;
   exportTypes?: { label: string; value: string }[];
} = {}) {
   const { fixture } = await render(ExportDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      imports: [ReactiveFormsModule],
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: MODAL_MOCK },
      ],
      componentInputs: {
         model: makeModel(opts.modelOverrides),
         runtimeId: opts.runtimeId ?? "test-runtime-id",
         exportTypes: opts.exportTypes ?? [
            { label: "Excel", value: "Excel" },
            { label: "PDF", value: "PDF" },
         ],
      },
   });
   return { comp: fixture.componentInstance, fixture };
}

// ---------------------------------------------------------------------------
// Group 1 — ok(): HTTP validation → onCommit chain [Risk 3]
// ---------------------------------------------------------------------------

describe("ExportDialog — ok(): HTTP validation + commit chain", () => {

   // 🔁 Regression-sensitive: onCommit must only fire after a successful HTTP check
   it("should emit onCommit when server returns type=OK", async () => {
      const { comp } = await renderComponent();
      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);

      comp.ok();

      await waitFor(() => expect(commitSpy).toHaveBeenCalledWith(comp.model));
   });

   // 🔁 Regression-sensitive: non-OK response must show dialog and block onCommit
   it("should show error dialog and NOT emit onCommit when server returns non-OK type", async () => {
      server.use(
         http.get("*/export/check/*", () =>
            MswHttpResponse.json({ type: "ERROR", message: "Export not allowed" })
         )
      );

      const { comp } = await renderComponent();
      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);

      comp.ok();

      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(commitSpy).not.toHaveBeenCalled();
   });
});

// ---------------------------------------------------------------------------
// Group 2 — ok() guard: three-condition check [Risk 2]
// ---------------------------------------------------------------------------

describe("ExportDialog — ok() guard", () => {

   // 🔁 Regression-sensitive: guard fires only when ALL THREE conditions are met
   //    (!includeCurrent AND no bookmarks AND formatType != SNAPSHOT)
   //    Bug #17235: verify exact i18n keys for title and message
   it("should show error dialog and skip HTTP when includeCurrent=false, no bookmarks, non-snapshot", async () => {
      let httpCalled = false;
      server.use(
         http.get("*/export/check/*", () => {
            httpCalled = true;
            return MswHttpResponse.json({ type: "OK", message: "" });
         })
      );
      const showMessageSpy = vi.spyOn(ComponentTool, "showMessageDialog");

      try {
         const { comp } = await renderComponent({
            modelOverrides: {
               fileFormatPaneModel: {
                  includeCurrent: false,
                  selectedBookmarks: [],
                  formatType: FileFormatType.EXPORT_TYPE_EXCEL,
               },
            },
         });

         comp.ok();

         await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
         expect(httpCalled).toBe(false);
         expect(showMessageSpy.mock.calls[0][1]).toEqual("_#(js:Error)");
         expect(showMessageSpy.mock.calls[0][2]).toEqual("_#(js:common.fileformatPane.notvoid)");
      } finally {
         showMessageSpy.mockRestore();
      }
   });

   // 🔁 Regression-sensitive: SNAPSHOT format bypasses the guard — the third condition
   //    (formatType != SNAPSHOT) is false, so the guard never fires even with no bookmarks.
   //    FileFormatPane (child) mutates formatType in ngOnInit when the value isn't in its
   //    types list; restore the intended value after render before calling ok().
   it("should NOT trigger guard and proceed to HTTP when formatType is SNAPSHOT", async () => {
      const { comp } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: { includeCurrent: false, selectedBookmarks: [] },
         },
      });
      // Restore after FileFormatPane.ngOnInit() mutation
      comp.model.fileFormatPaneModel.formatType = FileFormatType.EXPORT_TYPE_SNAPSHOT;

      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);

      comp.ok();

      await waitFor(() => expect(commitSpy).toHaveBeenCalled());
      expect(MODAL_MOCK.open).not.toHaveBeenCalled();
   });

   it("should NOT trigger guard when bookmarks are selected", async () => {
      const { comp } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: {
               includeCurrent: false,
               selectedBookmarks: ["bookmark1"],
               formatType: FileFormatType.EXPORT_TYPE_EXCEL,
            },
         },
      });
      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);

      comp.ok();

      await waitFor(() => expect(commitSpy).toHaveBeenCalled());
   });
});

// ---------------------------------------------------------------------------
// Group 3 — close(), ngOnInit, isEmptyTable() [Risk 1]
// ---------------------------------------------------------------------------

describe("ExportDialog — close, ngOnInit, isEmptyTable", () => {

   it("should emit 'cancel' when close() is called", async () => {
      const { comp } = await renderComponent();
      const spy = vi.fn();
      comp.onCancel.subscribe(spy);

      comp.close();

      expect(spy).toHaveBeenCalledWith("cancel");
   });

   it("should initialize form group on ngOnInit", async () => {
      const { comp } = await renderComponent();

      expect(comp.form).toBeDefined();
      expect(comp.form.get("exportForm")).toBeDefined();
   });

   // 🔁 Regression-sensitive: CSV + empty tableDataAssemblies = empty export guard.
   //    FileFormatPane (child) mutates formatType in ngOnInit; restore after render.
   it("should return true from isEmptyTable when formatType is CSV and tableDataAssemblies is empty", async () => {
      const { comp } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: { tableDataAssemblies: [] },
         },
      });
      // Restore after FileFormatPane.ngOnInit() mutation
      comp.model.fileFormatPaneModel.formatType = FileFormatType.EXPORT_TYPE_CSV;

      expect(comp.isEmptyTable()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// #84150: Modern visualization on (body.viz-shell) and the classic criteria C7, C8
// ---------------------------------------------------------------------------

describe("ExportDialog - #84150 modern OK reasons", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   const okButton = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;
   const reasonOf = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector(".modal-footer .dialog-footer-reason") as HTMLElement;

   it("DR30: vizShell follows the body class", async () => {
      const { comp } = await renderComponent();
      expect(comp.vizShell).toBe(true);
      document.body.classList.remove("viz-shell");
      expect(comp.vizShell).toBe(false);
   });

   it("A10: Current View off and nothing ticked disables OK with the reason, left of OK", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false } },
      });
      fixture.detectChanges();

      expect(okButton(fixture).disabled).toBe(true);
      expect(reasonOf(fixture).textContent.trim())
         .toBe("_#(js:Select Current View or at least one bookmark.)");
      expect(reasonOf(fixture).compareDocumentPosition(okButton(fixture)) &
         Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(okButton(fixture).getAttribute("aria-describedby")).toBe(reasonOf(fixture).id);
      expect(comp.okReason).toBe("_#(js:Select Current View or at least one bookmark.)");
   });

   it("A10: shown immediately when Export restores Current View off from local storage", async () => {
      LocalStorage.setItem("filePaneModel", JSON.stringify(
         { ...makeModel().fileFormatPaneModel, includeCurrent: false, selectedBookmarks: ["x"] }));
      const { fixture } = await renderComponent();
      fixture.detectChanges();

      expect(okButton(fixture).disabled).toBe(true);
      expect(reasonOf(fixture).textContent.trim())
         .toBe("_#(js:Select Current View or at least one bookmark.)");
   });

   it("A10: ticking a bookmark or Current View clears the reason and enables OK", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false, allBookmarks: ["b1"],
            allBookmarkLabels: ["b1"] } },
      });
      comp.model.fileFormatPaneModel.selectedBookmarks = ["b1"];
      fixture.detectChanges();

      expect(okButton(fixture).disabled).toBe(false);
      expect(reasonOf(fixture)).toBeNull();
   });

   it.each([
      ["Snapshot", FileFormatType.EXPORT_TYPE_SNAPSHOT],
      ["HTML", FileFormatType.EXPORT_TYPE_HTML],
   ])("A10: the nothing-selected cause is never shown in %s", async (_name, type) => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false, formatType: type } },
      });
      comp.model.fileFormatPaneModel.formatType = type;
      fixture.detectChanges();

      expect(comp.nothingToExport()).toBe(false);
      expect(comp.okReason).toBeNull();
      expect(reasonOf(fixture)).toBeNull();
      expect(okButton(fixture).disabled).toBe(false);
   });

   it("A10: reason order is CSV-no-tables, then invalid CSV options, then nothing selected", async () => {
      const { comp } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false, tableDataAssemblies: [] } },
      });
      const m = comp.model.fileFormatPaneModel;
      m.formatType = FileFormatType.EXPORT_TYPE_CSV;
      comp.form.addControl("csvConfig", new UntypedFormControl("x", () => ({ bad: true })));

      expect(comp.okReason).toBe("_#(js:This dashboard has no tables to export as CSV.)");

      m.tableDataAssemblies = ["T"];
      expect(comp.okReason).toBe("_#(js:Fix the highlighted CSV options.)");

      comp.form.removeControl("csvConfig");
      expect(comp.okReason).toBe("_#(js:Select Current View or at least one bookmark.)");

      m.includeCurrent = true;
      expect(comp.okReason).toBeNull();
   });

   it("DR29: expandEnabled false shows Match Layout selected even when a stored model says false", async () => {
      LocalStorage.setItem("filePaneModel", JSON.stringify(
         { ...makeModel().fileFormatPaneModel, matchLayout: false }));
      const { comp } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { expandEnabled: false } },
      });

      expect(comp.model.fileFormatPaneModel.matchLayout).toBe(true);
   });
});

describe("ExportDialog - #84150 classic (Modern off)", () => {
   const okButton = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;

   it("C7: expandEnabled false keeps a stored matchLayout false (forced only when null)", async () => {
      LocalStorage.setItem("filePaneModel", JSON.stringify(
         { ...makeModel().fileFormatPaneModel, matchLayout: false }));
      const { comp } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { expandEnabled: false } },
      });

      expect(comp.vizShell).toBe(false);
      expect(comp.model.fileFormatPaneModel.matchLayout).toBe(false);
   });

   it("C7: expandEnabled false forces matchLayout true when the stored value is null", async () => {
      LocalStorage.setItem("filePaneModel", JSON.stringify(
         { ...makeModel().fileFormatPaneModel, matchLayout: null }));
      const { comp } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { expandEnabled: false } },
      });

      expect(comp.model.fileFormatPaneModel.matchLayout).toBe(true);
   });

   it("C8: OK is disabled only by form.invalid or an empty CSV; no reason line", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false } },
      });
      fixture.detectChanges();

      // nothing selected does not disable OK in classic (the guard dialog in ok() handles it)
      expect(okButton(fixture).disabled).toBe(false);
      expect(fixture.nativeElement.querySelector(".dialog-footer-reason")).toBeNull();
      expect(okButton(fixture).hasAttribute("aria-describedby")).toBe(false);

      comp.form.addControl("csvConfig", new UntypedFormControl("x", () => ({ bad: true })));
      fixture.detectChanges();
      expect(okButton(fixture).disabled).toBe(true);
      expect(fixture.nativeElement.querySelector(".dialog-footer-reason")).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// #85033: light colors. The stored model is shared by all dashboards.
// ---------------------------------------------------------------------------

describe("ExportDialog - #85033 light colors", () => {
   const box = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector("#lightExport") as HTMLInputElement;
   const store = (overrides: Partial<FileFormatPaneModel>) => LocalStorage.setItem("filePaneModel",
      JSON.stringify({ ...makeModel().fileFormatPaneModel,
         formatType: FileFormatType.EXPORT_TYPE_PDF, ...overrides }));

   it("A15: a stored model of a dark dashboard does not show the option on a light one", async () => {
      store({ darkContent: true, lightExport: true });
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { darkContent: false } },
      });

      expect(comp.model.fileFormatPaneModel.formatType).toBe(FileFormatType.EXPORT_TYPE_PDF);
      expect(comp.model.fileFormatPaneModel.darkContent).toBe(false);
      expect(comp.model.fileFormatPaneModel.lightExport).toBe(false);
      expect(box(fixture)).toBeNull();
   });

   it.each([["a light dashboard", { darkContent: false }], ["before #85033", {}]])(
      "A15: a stored model of %s does not hide the option on a dark one", async (_name, stored) => {
         store(stored);
         const { comp, fixture } = await renderComponent({
            modelOverrides: { fileFormatPaneModel: { darkContent: true } },
         });

         expect(comp.model.fileFormatPaneModel.darkContent).toBe(true);
         expect(box(fixture)).not.toBeNull();
      });

   it("A11: the choice is in the committed model", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: {
            darkContent: true, formatType: FileFormatType.EXPORT_TYPE_PDF } },
      });
      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);
      box(fixture).click();
      comp.ok();

      await waitFor(() => expect(commitSpy).toHaveBeenCalled());
      expect(commitSpy.mock.calls[0][0].fileFormatPaneModel.lightExport).toBe(true);
   });

   it("A11: off again on the next open of the same dashboard after a light export", async () => {
      store({ darkContent: true, lightExport: true });
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { darkContent: true } },
      });
      await fixture.whenStable();

      expect(comp.model.fileFormatPaneModel.lightExport).toBe(false);
      expect(box(fixture).checked).toBe(false);
   });

   it("A11: off on open without a stored model", async () => {
      const { comp } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { darkContent: true, lightExport: true } },
      });
      expect(comp.model.fileFormatPaneModel.lightExport).toBe(false);
   });
});
