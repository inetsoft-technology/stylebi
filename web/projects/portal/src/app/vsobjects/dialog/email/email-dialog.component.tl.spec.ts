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
 * EmailDialog — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — ok(): email validation → sendFunction dispatch chain
 *   Group 2 [Risk 2] — ok() guard: empty bookmark selection blocks HTTP call
 *   Group 3 [Risk 1] — cancel(), ngOnInit, emailExportTypes
 *
 * Confirmed bugs (it.fails): none
 *
 * Suspected bugs (header only):
 *   Suspicion A — ok(): no takeUntilDestroyed on the HTTP subscription; if the
 *     dialog is destroyed while the request is in flight the callback will still
 *     fire and attempt to call showLoading/onCommit on a destroyed component.
 *     Practical impact is low (dialogs are short-lived), so not failing here.
 *
 * Out of scope:
 *   validate()       — always returns false; no logic to contract-test
 *   initForm()       — called by ngOnInit; covered transitively
 *   addToHistory()   — called inside ok() success callback; covered transitively
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ReactiveFormsModule, UntypedFormControl } from "@angular/forms";
import { provideHttpClient } from "@angular/common/http";
import { fireEvent, render, waitFor } from "@testing-library/angular";
import { http, HttpResponse as MswHttpResponse } from "msw";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EMPTY, Subject } from "rxjs";

import { server } from "@test-mocks/server";
import { EmailDialog } from "./email-dialog.component";
import { ModelService } from "../../../widget/services/model.service";
import { EmailDialogModel } from "../../model/email-dialog-model";
import { FileFormatPaneModel } from "../../model/file-format-pane-model";

// Allows partial overrides of nested model objects (deep merge handled by makeModel)
type ModelOverrides = Omit<Partial<EmailDialogModel>, "fileFormatPaneModel"> & {
   fileFormatPaneModel?: Partial<FileFormatPaneModel>;
};

// ---------------------------------------------------------------------------
// Shared fixtures
// ---------------------------------------------------------------------------

// ComponentTool.showMessageDialog calls modal.componentInstance["onCommit"].subscribe()
// and modal.result — use mockImplementation so each open() gets a fresh Subject
const MODAL_MOCK = {
   open: vi.fn().mockImplementation(() => ({
      result: EMPTY,
      componentInstance: { onCommit: new Subject<string>() },
      close: vi.fn(),
      dismiss: vi.fn(),
   })),
};

function makeModel(overrides: ModelOverrides = {}): EmailDialogModel {
   const base: EmailDialogModel = {
      id: "",
      emailPaneModel: {
         toAddress: "test@example.com",
         ccAddress: "",
         fromAddress: "",
         fromAddressEnabled: false,
         subject: "",
         message: "",
         userDialogEnabled: false,
         emailAddrDialogModel: { rootTree: {} },
      },
      fileFormatPaneModel: {
         formatType: 0,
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
      historyEnabled: false,
   };
   return {
      ...base,
      ...overrides,
      fileFormatPaneModel: overrides.fileFormatPaneModel
         ? { ...base.fileFormatPaneModel, ...overrides.fileFormatPaneModel }
         : base.fileFormatPaneModel,
   };
}

async function renderComponent(opts: {
   modelOverrides?: ModelOverrides;
   sendFn?: (model: EmailDialogModel, commit: () => void, stop: () => void) => void;
   exportTypes?: { label: string; value: string }[];
} = {}) {
   const sendFunction = opts.sendFn ?? vi.fn((m: EmailDialogModel, commit: () => void) => commit());
   const { fixture } = await render(EmailDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      imports: [ReactiveFormsModule],
      providers: [
         provideHttpClient(),
         ModelService,
         { provide: NgbModal, useValue: MODAL_MOCK },
      ],
      componentInputs: {
         model: makeModel(opts.modelOverrides),
         exportTypes: opts.exportTypes ?? [
            { label: "Excel", value: "Excel" },
            { label: "PDF", value: "PDF" },
            { label: "Snapshot", value: "Snapshot" },
         ],
         sendFunction,
      },
   });
   return { comp: fixture.componentInstance, sendFunction, fixture };
}

// ---------------------------------------------------------------------------
// Group 1 — ok(): email validation → sendFunction dispatch chain [Risk 3]
// ---------------------------------------------------------------------------

describe("EmailDialog — ok(): email validation + send chain", () => {

   beforeEach(() => {
      MODAL_MOCK.open.mockClear();
   });

   // 🔁 Regression-sensitive: showLoading must be reset to false after commit callback fires
   it("should call sendFunction and emit onCommit when server returns type=OK", async () => {
      const { comp, sendFunction } = await renderComponent();
      const commitSpy = vi.fn();
      comp.onCommit.subscribe(commitSpy);

      comp.ok();

      await waitFor(() => expect(sendFunction).toHaveBeenCalled());
      // commit callback fires synchronously inside sendFn — showLoading reset to false
      expect(comp.showLoading).toBe(false);
      expect(commitSpy).toHaveBeenCalledWith(comp.model);
   });

   // 🔁 Regression-sensitive: sendFunction must NOT be invoked when type != "OK"
   it("should show error dialog and NOT call sendFunction when server returns error type", async () => {
      server.use(
         http.get("*/api/vs/check-email-valid", () =>
            MswHttpResponse.json({
               messageCommand: { type: "ERROR", message: "Invalid address" },
               addressHistory: [],
            })
         )
      );

      const { comp, sendFunction } = await renderComponent();

      comp.ok();

      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(sendFunction).not.toHaveBeenCalled();
   });

   it("should set showLoading=true before invoking sendFunction", async () => {
      let loadingWhenSendCalled = false;
      const { comp } = await renderComponent({
         sendFn: (m, commit) => {
            loadingWhenSendCalled = comp.showLoading;
            // do not call commit — leaves loading true
         },
      });

      comp.ok();

      await waitFor(() => expect(loadingWhenSendCalled).toBe(true));
   });

   it("should reset showLoading=false when stop callback is invoked", async () => {
      let loadingWhenStopCalled = false;
      const { comp } = await renderComponent({
         sendFn: (m, _commit, stop) => {
            loadingWhenStopCalled = comp.showLoading; // must be true at this point
            stop();
         },
      });

      comp.ok();

      // Blocks until HTTP fires and sendFn runs — proves the HTTP path was taken
      await waitFor(() => expect(loadingWhenStopCalled).toBe(true));
      // After stop() was called, showLoading must be false
      expect(comp.showLoading).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 2 — ok() guard: empty selection blocks HTTP call [Risk 2]
// ---------------------------------------------------------------------------

describe("EmailDialog — ok() guard: no bookmark selection", () => {

   beforeEach(() => {
      MODAL_MOCK.open.mockClear();
   });

   // 🔁 Regression-sensitive: both conditions (includeCurrent=false AND selectedBookmarks=[])
   //    must be true to trigger the guard; one false is not enough
   it("should show error dialog and skip HTTP when includeCurrent=false and no bookmarks", async () => {
      let httpCalled = false;
      server.use(
         http.get("*/api/vs/check-email-valid", () => {
            httpCalled = true;
            return MswHttpResponse.json({
               messageCommand: { type: "OK", message: "" },
               addressHistory: [],
            });
         })
      );

      const { comp, sendFunction } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: { includeCurrent: false, selectedBookmarks: [] },
         },
      });

      comp.ok();

      await waitFor(() => expect(MODAL_MOCK.open).toHaveBeenCalled());
      expect(httpCalled).toBe(false);
      expect(sendFunction).not.toHaveBeenCalled();
   });

   it("should proceed with HTTP when includeCurrent=false but bookmarks are selected", async () => {
      const { comp, sendFunction } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: { includeCurrent: false, selectedBookmarks: ["bookmark1"] },
         },
      });

      comp.ok();

      await waitFor(() => expect(sendFunction).toHaveBeenCalled());
   });

   it("should proceed with HTTP when includeCurrent=true regardless of selectedBookmarks", async () => {
      const { comp, sendFunction } = await renderComponent({
         modelOverrides: {
            fileFormatPaneModel: { includeCurrent: true, selectedBookmarks: [] },
         },
      });

      comp.ok();

      await waitFor(() => expect(sendFunction).toHaveBeenCalled());
   });
});

// ---------------------------------------------------------------------------
// Group 3 — cancel(), ngOnInit, emailExportTypes [Risk 1]
// ---------------------------------------------------------------------------

describe("EmailDialog — cancel, ngOnInit, emailExportTypes", () => {

   beforeEach(() => {
      MODAL_MOCK.open.mockClear();
   });

   it("should emit 'cancel' when cancel() is called", async () => {
      const { comp } = await renderComponent();
      const spy = vi.fn();
      comp.onCancel.subscribe(spy);

      comp.cancel();

      expect(spy).toHaveBeenCalledWith("cancel");
   });

   it("should initialise form group on ngOnInit", async () => {
      const { comp } = await renderComponent();

      expect(comp.form).toBeDefined();
      expect(comp.form.get("emailForm")).toBeDefined();
   });

   // 🔁 Regression-sensitive: filter must match exact string "Snapshot" (case-sensitive)
   it("should exclude Snapshot from emailExportTypes while keeping others", async () => {
      const { comp } = await renderComponent({
         exportTypes: [
            { label: "Excel", value: "Excel" },
            { label: "Snapshot", value: "Snapshot" },
            { label: "PDF", value: "PDF" },
         ],
      });

      const values = comp.emailExportTypes.map(t => t.value);
      expect(values).not.toContain("Snapshot");
      expect(values).toContain("Excel");
      expect(values).toContain("PDF");
   });

   it("should return all types unchanged when no Snapshot entry is present", async () => {
      const { comp } = await renderComponent({
         exportTypes: [{ label: "Excel", value: "Excel" }],
      });

      expect(comp.emailExportTypes).toHaveLength(1);
      expect(comp.emailExportTypes[0].value).toBe("Excel");
   });
});

// ---------------------------------------------------------------------------
// #84150: Modern visualization on (body.viz-shell) and the classic criterion C8
// ---------------------------------------------------------------------------

describe("EmailDialog - #84150 modern OK reasons", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   const okButton = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;
   const reasonOf = (fixture: { nativeElement: HTMLElement }) =>
      fixture.nativeElement.querySelector(".modal-footer .dialog-footer-reason") as HTMLElement;
   const noContent: ModelOverrides = { fileFormatPaneModel: { includeCurrent: false } };

   it("DR30: vizShell follows the body class", async () => {
      const { comp } = await renderComponent();
      expect(comp.vizShell).toBe(true);
      document.body.classList.remove("viz-shell");
      expect(comp.vizShell).toBe(false);
   });

   it("A10/A14: a missing To address disables OK with the To reason, in the one form", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { emailPaneModel: { ...makeModel().emailPaneModel, toAddress: "" } },
      });
      fixture.detectChanges();

      expect(okButton(fixture).disabled).toBe(true);
      expect(reasonOf(fixture).textContent.trim())
         .toBe("_#(js:Enter a valid To address.)");
      expect(comp.okReason).toBe("_#(js:Enter a valid To address.)");

      // The Content section is on the same page, no tab to switch to
      expect(fixture.nativeElement.querySelector("file-format-pane")).not.toBeNull();
   });

   it.each([["a missing", ""], ["an invalid", "not-an-address"]])(
      "#85225: modern shows %s To address once, in the footer, not inline as well",
      async (_label, toAddress) => {
         const { comp, fixture } = await renderComponent({
            modelOverrides: { emailPaneModel: { ...makeModel().emailPaneModel, toAddress } },
         });
         comp.form.get("emailForm.toAddress").markAsTouched();
         fixture.detectChanges();

         expect(okButton(fixture).disabled).toBe(true);
         expect(reasonOf(fixture).textContent.trim()).toBe("_#(js:Enter a valid To address.)");
         expect(fixture.nativeElement.querySelectorAll("email-pane .invalid-feedback").length)
            .toBe(0);
      });

   it("#85225: Classic keeps the inline To message", async () => {
      document.body.classList.remove("viz-shell");
      const { comp, fixture } = await renderComponent({
         modelOverrides: { emailPaneModel: { ...makeModel().emailPaneModel,
            toAddress: "not-an-address" } },
      });
      comp.form.get("emailForm.toAddress").markAsTouched();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelectorAll("email-pane .invalid-feedback").length)
         .toBeGreaterThan(0);
   });

   it("#84067: one scrolling form, no tabs, Content section below the email fields", async () => {
      const { fixture } = await renderComponent();
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      expect(el.querySelectorAll("a[ngbNavLink]").length).toBe(0);
      const heading = el.querySelector("#email-dialog-content-title") as HTMLElement;
      expect(heading.textContent.trim()).toBe("_#(Content)");
      expect(el.querySelector("section[aria-labelledby=email-dialog-content-title] file-format-pane"))
         .not.toBeNull();
      const pane = el.querySelector("email-pane") as HTMLElement;
      expect(pane.compareDocumentPosition(heading) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
   });

   it("A10: Current View off and nothing ticked disables OK with the nothing-selected reason", async () => {
      const { fixture } = await renderComponent({ modelOverrides: noContent });
      fixture.detectChanges();

      expect(okButton(fixture).disabled).toBe(true);
      expect(reasonOf(fixture).textContent.trim())
         .toBe("_#(js:Select Current View or at least one bookmark.)");
      expect(okButton(fixture).getAttribute("aria-describedby")).toBe(reasonOf(fixture).id);
   });

   it("A10: only the first matching cause shows: To, then CSV options, then nothing selected", async () => {
      const { comp } = await renderComponent({
         modelOverrides: { ...noContent,
            emailPaneModel: { ...makeModel().emailPaneModel, toAddress: "" } },
      });
      comp.form.addControl("csvConfig", new UntypedFormControl("x", () => ({ bad: true })));
      expect(comp.okReason).toBe("_#(js:Enter a valid To address.)");

      comp.form.get("emailForm.toAddress").setValue("a@b.com");
      expect(comp.okReason).toBe("_#(js:Fix the highlighted CSV options.)");

      comp.form.removeControl("csvConfig");
      expect(comp.okReason).toBe("_#(js:Select Current View or at least one bookmark.)");

      comp.model.fileFormatPaneModel.includeCurrent = true;
      expect(comp.okReason).toBeNull();
   });

   it("A10: the nothing-selected cause is not shown for HTML", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false } },
      });
      comp.model.fileFormatPaneModel.formatType = 5; // FileFormatType.EXPORT_TYPE_HTML
      fixture.detectChanges();

      expect(comp.okReason).toBeNull();
      expect(okButton(fixture).disabled).toBe(false);
   });

   it("A7/A14: Enter on a bookmark row toggles it and does not send the email", async () => {
      const { fixture, sendFunction } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { allBookmarks: ["b1", "b2"],
            allBookmarkLabels: ["b1", "b2"] } },
      });
      fixture.detectChanges();
      const row = fixture.nativeElement.querySelectorAll("[role=option]")[1] as HTMLElement;
      row.focus();

      const notCancelled = fireEvent.keyDown(row, { key: "Enter", keyCode: 13 });

      expect(notCancelled).toBe(false);
      expect(row.getAttribute("aria-selected")).toBe("true");
      expect(sendFunction).not.toHaveBeenCalled();
      expect(fixture.nativeElement.querySelector("file-format-pane")).not.toBeNull();
   });
});

describe("EmailDialog - #84150 classic (Modern off)", () => {
   it("C8: OK is disabled only by !formValid(); no footer reason", async () => {
      const { comp, fixture } = await renderComponent({
         modelOverrides: { fileFormatPaneModel: { includeCurrent: false } },
      });
      fixture.detectChanges();
      const ok = fixture.nativeElement.querySelector(".modal-footer .btn-primary") as HTMLButtonElement;

      expect(comp.vizShell).toBe(false);
      expect(ok.disabled).toBe(false);
      expect(fixture.nativeElement.querySelector(".dialog-footer-reason")).toBeNull();
      expect(ok.hasAttribute("aria-describedby")).toBe(false);
   });
});
