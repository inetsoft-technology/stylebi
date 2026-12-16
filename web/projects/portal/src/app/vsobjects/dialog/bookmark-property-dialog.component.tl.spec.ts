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
 * BookmarkPropertyDialog — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — ngOnInit(): sharedOption derivation from model.type + shareToAllDisabled
 *   Group 2 [Risk 2] — saveChanges(): name must be trimmed before onCommit fires
 *   Group 3 [Risk 1] — cancelChanges, selectType, isGlobalScope, formValid
 *
 * Confirmed bugs: none
 *
 * Out of scope:
 *   initForm() — called transitively by ngOnInit; form control tested via formValid getter
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ReactiveFormsModule } from "@angular/forms";
import { render } from "@testing-library/angular";

import { BookmarkPropertyDialog } from "./bookmark-property-dialog.component";
import { VSBookmarkInfoModel, VSBookmarkType } from "../model/vs-bookmark-info-model";

function makeModel(overrides: Partial<VSBookmarkInfoModel> = {}): VSBookmarkInfoModel {
   return {
      name: "My Bookmark",
      type: VSBookmarkType.PRIVATE,
      owner: { name: "alice", orgID: "org1" },
      defaultBookmark: false,
      ...overrides,
   };
}

async function renderComp(opts: {
   model?: VSBookmarkInfoModel;
   shareToAllDisabled?: boolean;
   assetId?: string;
} = {}): Promise<BookmarkPropertyDialog> {
   const { fixture } = await render(BookmarkPropertyDialog, {
      imports: [ReactiveFormsModule],
      schemas: [NO_ERRORS_SCHEMA],
      componentInputs: {
         model: opts.model ?? makeModel(),
         runtimeId: "vs1",
         assetId: opts.assetId ?? "2^user^alice",
         shareToAllDisabled: opts.shareToAllDisabled ?? false,
      },
   });
   return fixture.componentInstance;
}

// ---------------------------------------------------------------------------
// Group 1: ngOnInit() — sharedOption derivation
// ---------------------------------------------------------------------------

describe("BookmarkPropertyDialog — ngOnInit sharedOption", () => {

   // 🔁 Regression-sensitive: sharedOption controls which share-type radio is pre-selected;
   // wrong initial value silently persists into the saved model.type.
   it("should default sharedOption to ALLSHARE when type is PRIVATE and shareToAllDisabled is false", async () => {
      const comp = await renderComp({ model: makeModel({ type: VSBookmarkType.PRIVATE }), shareToAllDisabled: false });
      expect(comp.sharedOption).toBe(VSBookmarkType.ALLSHARE);
   });

   it("should set sharedOption to GROUPSHARE when model.type is GROUPSHARE", async () => {
      const comp = await renderComp({ model: makeModel({ type: VSBookmarkType.GROUPSHARE }) });
      expect(comp.sharedOption).toBe(VSBookmarkType.GROUPSHARE);
   });

   it("should set sharedOption to GROUPSHARE when shareToAllDisabled is true regardless of type", async () => {
      const comp = await renderComp({ model: makeModel({ type: VSBookmarkType.ALLSHARE }), shareToAllDisabled: true });
      expect(comp.sharedOption).toBe(VSBookmarkType.GROUPSHARE);
   });

   it("should initialize the form name control with the model name", async () => {
      const comp = await renderComp({ model: makeModel({ name: "Q3 Report" }) });
      expect(comp.form.get("name")?.value).toBe("Q3 Report");
   });
});

// ---------------------------------------------------------------------------
// Group 2: saveChanges() — name trim contract
// ---------------------------------------------------------------------------

describe("BookmarkPropertyDialog — saveChanges", () => {

   // 🔁 Regression-sensitive: untrimmed bookmark names create entries with leading/trailing
   // spaces that cannot be found by server-side exact-name lookup.
   // Note: saveChanges() reads model.name directly (not the form control). In production,
   // InputTrimDirective keeps them in sync; here NO_ERRORS_SCHEMA stubs the directive, so
   // model.name is set via componentInputs — which is what this test exercises by design.
   it("should trim model.name before emitting onCommit", async () => {
      const comp = await renderComp({ model: makeModel({ name: "  My Report  " }) });
      const spy = vi.fn();
      comp.onCommit.subscribe(spy);
      comp.saveChanges();
      expect(spy).toHaveBeenCalledTimes(1);
      expect(spy.mock.calls[0][0].name).toBe("My Report");
   });
});

// ---------------------------------------------------------------------------
// Group 3: cancelChanges, selectType, isGlobalScope, formValid
// ---------------------------------------------------------------------------

describe("BookmarkPropertyDialog — cancelChanges / selectType / isGlobalScope / formValid", () => {

   it("cancelChanges: should emit 'cancel' via onCancel", async () => {
      const comp = await renderComp();
      const spy = vi.fn();
      comp.onCancel.subscribe(spy);
      comp.cancelChanges();
      expect(spy).toHaveBeenCalledWith("cancel");
   });

   it("selectType: should update model.type to the selected type", async () => {
      const comp = await renderComp();
      comp.selectType(VSBookmarkType.GROUPSHARE);
      expect(comp.model.type).toBe(VSBookmarkType.GROUPSHARE);
   });

   it("isGlobalScope: should reflect assetId scope across all three cases", async () => {
      const comp = await renderComp({ assetId: "2^user^alice" });
      expect(comp.isGlobalScope()).toBe(false);

      comp.assetId = "1^user^alice";
      expect(comp.isGlobalScope()).toBe(true);

      comp.assetId = "";
      expect(comp.isGlobalScope()).toBe(true);
   });

   it("formValid: should be false when name is empty and true after setting a valid name", async () => {
      const comp = await renderComp({ model: makeModel({ name: "" }) });
      expect(comp.formValid()).toBe(false);

      comp.form.get("name")?.setValue("Dashboard");
      expect(comp.formValid()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 4: modern look (Bug #84351, criteria E3, E4, E5): the reason once in the footer
// ---------------------------------------------------------------------------

describe("BookmarkPropertyDialog — modern look (#84351)", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderModern(name: string, assetId: string = "") {
      const { fixture } = await render(BookmarkPropertyDialog, {
         imports: [ReactiveFormsModule],
         schemas: [NO_ERRORS_SCHEMA],
         componentInputs: {
            model: makeModel({ name }),
            runtimeId: "vs1",
            assetId,
            shareToAllDisabled: false,
         },
      });
      fixture.detectChanges();
      return { fixture, root: fixture.nativeElement as HTMLElement };
   }

   // E3b, E3c: an empty name: the reason once in the footer live region, no banner, OK disabled
   it("E3: an empty name shows the reason once in the footer, with aria-invalid and aria-describedby, and no banner", async () => {
      const { fixture, root } = await renderModern("");
      const reason = root.querySelector(".modal-footer #bookmark-name-reason");
      expect(reason.getAttribute("role")).toBe("status");
      expect(reason.getAttribute("aria-live")).toBe("polite");
      expect(reason.textContent).toBe("_#(js:Enter a bookmark name.)");
      expect(root.querySelectorAll(".shell-alert").length).toBe(0);
      expect(root.textContent.split("_#(js:Enter a bookmark name.)").length - 1).toBe(1);
      const input = root.querySelector("input#name");
      expect(input.getAttribute("aria-invalid")).toBe("true");
      expect(input.getAttribute("aria-describedby")).toBe("bookmark-name-reason");
      expect(root.querySelector<HTMLButtonElement>(".modal-footer .btn-primary").disabled).toBe(true);
      expect(root.querySelector(".bookmark-name-invalid")).not.toBeNull();
      expect(fixture.componentInstance.nameReason).toBe("_#(js:Enter a bookmark name.)");
   });

   // E4: an invalid-character name: the short reason, the region stays the same element
   it("E4: a name with invalid characters shows the short invalid-characters reason in the same region", async () => {
      const { root } = await renderModern("a!b");
      expect(root.querySelector(".modal-footer #bookmark-name-reason").textContent)
         .toBe("_#(js:viewer.viewsheet.bookmark.nameCharacters)");
      expect(root.querySelectorAll(".shell-alert").length).toBe(0);
   });

   it("E3c: a valid name leaves the live region present and empty, without aria-invalid", async () => {
      const { root } = await renderModern("Good name");
      const reason = root.querySelector(".modal-footer #bookmark-name-reason");
      expect(reason).not.toBeNull();
      expect(reason.textContent).toBe("");
      expect(root.querySelector("input#name").hasAttribute("aria-invalid")).toBe(false);
      expect(root.querySelector("input#name").hasAttribute("aria-describedby")).toBe(false);
      expect(root.querySelector<HTMLButtonElement>(".modal-footer .btn-primary").disabled).toBe(false);
   });

   // E5: the Visibility group and its reserved hint
   it("E5: the Visibility group has a caption, the same radios, and a hint present in both states", async () => {
      const { fixture, root } = await renderModern("Good name");
      expect(root.querySelector("fieldset.bookmark-visibility > legend").textContent).toBe("_#(Visibility)");
      expect(root.querySelector("input#private")).not.toBeNull();
      expect(root.querySelector("input#shared")).not.toBeNull();
      expect(root.querySelector("input#readonly")).not.toBeNull();
      expect(root.querySelector("#selection")).not.toBeNull();
      const hint = root.querySelector(".bookmark-vis-hint");
      expect(hint.textContent.trim()).toBe("_#(Choose Shared to pick who can open it.)");
      expect(hint.classList).not.toContain("bookmark-vis-hint--hidden");   // Private is the default
      fixture.componentInstance.selectType(VSBookmarkType.ALLSHARE);
      fixture.detectChanges();
      expect(root.querySelector(".bookmark-vis-hint")).not.toBeNull();
      expect(root.querySelector(".bookmark-vis-hint").classList).toContain("bookmark-vis-hint--hidden");
   });

   it("E5: no Visibility group when sharing is not permitted", async () => {
      const { fixture, root } = await renderModern("Good name");
      fixture.componentInstance.isSharedBookmarkPermitted = false;
      fixture.detectChanges();
      expect(root.querySelector("fieldset.bookmark-visibility")).toBeNull();
   });

   // J: Classic still shows the banner and no footer reason
   it("J: Classic keeps the banner and has no footer reason or Visibility group", async () => {
      document.body.classList.remove("viz-shell");
      const { root } = await renderModern("");
      expect(root.querySelectorAll(".shell-alert").length).toBe(1);
      expect(root.querySelector("#bookmark-name-reason")).toBeNull();
      expect(root.querySelector("fieldset.bookmark-visibility")).toBeNull();
      expect(root.querySelector("input#name").hasAttribute("aria-invalid")).toBe(false);
   });
});
