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
 * PresenterPropertyDialog — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — isColorEnable(): ".BulletGraphPresenter" → always true; no descriptors
 *     at all → true (no hasImagePropertyEditor); ImagePropertyEditor with selectedImage==null
 *     → true; ImagePropertyEditor with selectedImage set → false; no ImagePropertyEditor
 *     descriptor → true
 *   Group 2 [Risk 2] — isImageOptionDisable(): presenter not ImagePresenter → false for any
 *     attr; ImagePresenter + "autoSize" + descriptors[1].value==true → true; ImagePresenter +
 *     "autoSize" + descriptors[1].value==false → false; ImagePresenter + "maintainAspectRatio" +
 *     descriptors[0].value==true → true; unknown attr → false
 *   Group 3 [Risk 2] — ok(): emits onCommit(model)
 *   Group 4 [Risk 1] — cancel(): emits onCancel("cancel")
 *
 * Confirmed bugs (it.fails):
 *   None.
 *
 * Out of scope:
 *   openEditImageDialog — requires @ViewChild TemplateRef and NgbModal.open() interaction;
 *     integration-level (modal lifecycle).
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { PresenterPropertyDialog } from "./presenter-property-dialog.component";
import { PresenterPropertyDialogModel } from "./data/presenter-property-dialog-model";

// ---------------------------------------------------------------------------
// Shared mocks
// ---------------------------------------------------------------------------

const MODAL_SERVICE_MOCK = { open: vi.fn() };

// ---------------------------------------------------------------------------
// Shared fixture helpers
// ---------------------------------------------------------------------------

function makeModel(overrides: Partial<PresenterPropertyDialogModel> = {}): PresenterPropertyDialogModel {
   return {
      presenter: "com.example.DefaultPresenter",
      descriptors: [],
      ...overrides,
   };
}

function makeImageDescriptor(selectedImage: string | null) {
   return {
      name: "image",
      displayName: "Image",
      editor: "ImagePropertyEditor",
      value: { selectedImage },
   } as any;
}

function makeBooleanDescriptor(value: boolean) {
   return {
      name: "flag",
      displayName: "Flag",
      editor: "BooleanPropertyEditor",
      value,
   } as any;
}

async function renderComponent(modelOverrides: Partial<PresenterPropertyDialogModel> = {}) {
   const model = makeModel(modelOverrides);
   const { fixture } = await render(PresenterPropertyDialog, {
      schemas: [NO_ERRORS_SCHEMA],
      componentImports: [],
      providers: [
         { provide: NgbModal, useValue: MODAL_SERVICE_MOCK },
      ],
      componentInputs: {
         model,
         runtimeId: "vs-test-1",
         animateGif: true,
      },
   });
   const comp = fixture.componentInstance as PresenterPropertyDialog;
   return { comp, fixture, model };
}

beforeEach(() => {
   MODAL_SERVICE_MOCK.open.mockReset();
});

afterEach(() => vi.restoreAllMocks());

// ---------------------------------------------------------------------------
// The note about values the presenter cannot draw
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — description", () => {
   it("should show the description at the top of the dialog", async () => {
      const { fixture } = await renderComponent({
         description: "Draws numbers. Other values show as plain text.",
      });

      const note = fixture.nativeElement.querySelector(".presenter-description");
      expect(note).not.toBeNull();
      expect(note.textContent).toContain("Other values show as plain text.");
   });

   it("should show nothing when the presenter has no description", async () => {
      const { fixture } = await renderComponent({ description: undefined });

      expect(fixture.nativeElement.querySelector(".presenter-description")).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Classic vs modern shell layout (#82944)
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — shell layout", () => {
   const descriptors = [
      { name: "autoSize", displayName: "Auto Size", editor: "AsCheckboxPropertyEditor", value: true },
      { name: "text", displayName: "Text", editor: "AsTextPropertyEditor", value: "x" },
   ] as any[];

   // body classes are shared with the other specs of the worker (isolate: false)
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should render the form-group rows with a col-9 editor in a classic context", async () => {
      document.body.classList.remove("viz-shell");
      const { fixture } = await renderComponent({ descriptors });
      const el: HTMLElement = fixture.nativeElement;

      expect(el.querySelector(".presenter-fields")).toBeNull();
      expect(el.querySelector(".presenter-field")).toBeNull();
      expect(el.querySelectorAll(".form-group.row").length).toBe(2);
      expect(el.querySelectorAll(".form-group.row > .col-9.descriptor-div").length).toBe(2);
   });

   it("should render the label and editor grid in the modern shell", async () => {
      document.body.classList.add("viz-shell");
      const { fixture } = await renderComponent({ descriptors });
      const el: HTMLElement = fixture.nativeElement;

      expect(el.querySelector(".presenter-fields")).not.toBeNull();
      expect(el.querySelectorAll(".presenter-fields > .presenter-field").length).toBe(2);
      expect(el.querySelector(".form-group")).toBeNull();
      expect(el.querySelector(".col-9")).toBeNull();
   });

   for(const shell of [false, true]) {
      it("should keep the editors of every row with viz-shell " + shell, async () => {
         document.body.classList.toggle("viz-shell", shell);
         const { fixture } = await renderComponent({ descriptors });
         const el: HTMLElement = fixture.nativeElement;

         expect(el.querySelector("input[type=checkbox]")).not.toBeNull();
         expect(el.querySelector("input[type=text]")).not.toBeNull();
      });
   }
});

// ---------------------------------------------------------------------------
// Group 1: isColorEnable [Risk 3]
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — isColorEnable", () => {
   // 🔁 Regression-sensitive: BulletGraphPresenter must always enable color regardless of
   //    descriptors, so custom bullet colors can be set.
   it("should return true when presenter ends with '.BulletGraphPresenter'", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.BulletGraphPresenter",
         descriptors: [],
      });
      expect(comp.isColorEnable()).toBe(true);
   });

   it("should return true when there are no ImagePropertyEditor descriptors", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.SomePresenter",
         descriptors: [{ name: "x", displayName: "X", editor: "TextPropertyEditor" }],
      });
      expect(comp.isColorEnable()).toBe(true);
   });

   it("should return true when ImagePropertyEditor descriptor has selectedImage==null", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.SomePresenter",
         descriptors: [makeImageDescriptor(null)],
      });
      expect(comp.isColorEnable()).toBe(true);
   });

   it("should return false when ImagePropertyEditor has a selectedImage", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.SomePresenter",
         descriptors: [makeImageDescriptor("image.png")],
      });
      expect(comp.isColorEnable()).toBe(false);
   });

   it("should return true when descriptors array is empty", async () => {
      const { comp } = await renderComponent({ descriptors: [] });
      expect(comp.isColorEnable()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 2: isImageOptionDisable [Risk 2]
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — isImageOptionDisable", () => {
   it("should return false when presenter is not ImagePresenter", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.SomePresenter",
         descriptors: [makeBooleanDescriptor(true), makeBooleanDescriptor(true)],
      });
      expect(comp.isImageOptionDisable("autoSize")).toBe(false);
      expect(comp.isImageOptionDisable("maintainAspectRatio")).toBe(false);
   });

   it("should return true for 'autoSize' when ImagePresenter and descriptors[1].value==true", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.ImagePresenter",
         descriptors: [makeBooleanDescriptor(false), makeBooleanDescriptor(true)],
      });
      expect(comp.isImageOptionDisable("autoSize")).toBe(true);
   });

   it("should return false for 'autoSize' when descriptors[1].value==false", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.ImagePresenter",
         descriptors: [makeBooleanDescriptor(false), makeBooleanDescriptor(false)],
      });
      expect(comp.isImageOptionDisable("autoSize")).toBe(false);
   });

   it("should return true for 'maintainAspectRatio' when ImagePresenter and descriptors[0].value==true", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.ImagePresenter",
         descriptors: [makeBooleanDescriptor(true), makeBooleanDescriptor(false)],
      });
      expect(comp.isImageOptionDisable("maintainAspectRatio")).toBe(true);
   });

   it("should return false for 'maintainAspectRatio' when descriptors[0].value==false", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.ImagePresenter",
         descriptors: [makeBooleanDescriptor(false), makeBooleanDescriptor(false)],
      });
      expect(comp.isImageOptionDisable("maintainAspectRatio")).toBe(false);
   });

   it("should return false for an unknown attr", async () => {
      const { comp } = await renderComponent({
         presenter: "com.example.ImagePresenter",
         descriptors: [makeBooleanDescriptor(true), makeBooleanDescriptor(true)],
      });
      expect(comp.isImageOptionDisable("unknownAttr")).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 3: ok [Risk 2]
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — ok", () => {
   it("should emit onCommit with the current model", async () => {
      const { comp, model } = await renderComponent();
      const emitSpy = vi.spyOn(comp.onCommit, "emit");
      comp.ok();
      expect(emitSpy).toHaveBeenCalledWith(model);
   });
});

// ---------------------------------------------------------------------------
// Group 4: cancel [Risk 1]
// ---------------------------------------------------------------------------

describe("PresenterPropertyDialog — cancel", () => {
   it("should emit onCancel with 'cancel'", async () => {
      const { comp } = await renderComponent();
      const emitSpy = vi.spyOn(comp.onCancel, "emit");
      comp.cancel();
      expect(emitSpy).toHaveBeenCalledWith("cancel");
   });
});

// ---------------------------------------------------------------------------
// Group 5: default color label on a bar presenter
// ---------------------------------------------------------------------------

function makeColorDescriptor(value: string) {
   return { name: "color", displayName: "Color", editor: "ColorPropertyEditor", value } as any;
}

describe("PresenterPropertyDialog — default color label", () => {
   it.each(["inetsoft.report.painter.BarPresenter", "inetsoft.report.painter.Bar2Presenter"])(
      "labels the empty color box of %s", async (presenter) => {
         const { fixture } = await renderComponent({
            presenter, descriptors: [makeColorDescriptor("")]
         });
         expect(fixture.nativeElement.querySelectorAll(".default-color-hint").length).toBe(1);
      });

   it("does not label a bar that has a color of its own", async () => {
      const { fixture } = await renderComponent({
         presenter: "inetsoft.report.painter.BarPresenter",
         descriptors: [makeColorDescriptor("#ff0000")]
      });
      expect(fixture.nativeElement.querySelectorAll(".default-color-hint").length).toBe(0);
   });

   it("offers a reset on a bar with its own color, and the reset brings the label back", async () => {
      const { fixture, model } = await renderComponent({
         presenter: "inetsoft.report.painter.BarPresenter",
         descriptors: [makeColorDescriptor("#ff0000")]
      });
      const root: HTMLElement = fixture.nativeElement;
      const button = root.querySelector<HTMLButtonElement>(".reset-color-button");
      expect(button).not.toBeNull();

      button.click();
      fixture.detectChanges();

      expect((<any> model.descriptors[0]).value).toBe("");
      expect(root.querySelector(".reset-color-button")).toBeNull();
      expect(root.querySelectorAll(".default-color-hint").length).toBe(1);
   });

   it("offers no reset when the bar has no color", async () => {
      const { fixture } = await renderComponent({
         presenter: "inetsoft.report.painter.Bar2Presenter", descriptors: [makeColorDescriptor("")]
      });
      expect(fixture.nativeElement.querySelector(".reset-color-button")).toBeNull();
   });

   it("offers no reset on another presenter", async () => {
      const { fixture } = await renderComponent({
         presenter: "inetsoft.report.painter.ShadowPresenter",
         descriptors: [makeColorDescriptor("#ff0000")]
      });
      expect(fixture.nativeElement.querySelector(".reset-color-button")).toBeNull();
   });

   it("leaves the other presenters unlabelled until they are audited", async () => {
      const { fixture } = await renderComponent({
         presenter: "inetsoft.report.painter.ShadowPresenter",
         descriptors: [makeColorDescriptor("")]
      });
      expect(fixture.nativeElement.querySelectorAll(".default-color-hint").length).toBe(0);
   });
});
