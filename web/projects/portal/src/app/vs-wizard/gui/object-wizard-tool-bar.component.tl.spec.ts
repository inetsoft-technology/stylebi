/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
 * ObjectWizardToolBarComponent — single pass
 *
 * The toolbar is the header of the full editor (EditorTitleBar) with what is the recommender's
 * own: how the full editor is opened from it. Back, Cancel and Done are the header's and are
 * covered with it.
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — openFullEditor(): runtimeId + assemblyName params built correctly;
 *                       onFullEditor emitted after HTTP success
 *   Group 2 [baseline] — the header it fills in: the Recommender title, the trail, the Full Editor
 *                       button, the help topic and the object the AI assistant is asked about; its
 *                       exit buttons are passed on as onClose
 *
 * Confirmed bugs (it.fails): none
 *
 * Suspected bugs (header only):
 *   Memory-leak suspicion — openFullEditor() subscribes to an HTTP observable but stores no
 *   Subscription reference and has no ngOnDestroy. If the component is destroyed before the
 *   response arrives, the subscribe callback will fire on the destroyed instance. Angular's
 *   HttpClient observables complete on response so the risk is low in normal usage, but long
 *   network delays could trigger a post-destroy emit.
 */

// Must be first import: @angular/common/http's PlatformLocation uses ɵɵngDeclareInjectable
// which requires the JIT compiler when running outside the Angular builder pipeline.
import "@angular/compiler";
import { Component, EventEmitter, Input, NO_ERRORS_SCHEMA, Output } from "@angular/core";
import { HttpClient, HttpErrorResponse, HttpParams } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { of, throwError } from "rxjs";

import { ObjectWizardToolBarComponent } from "./object-wizard-tool-bar.component";
import { EditorTitleBar } from "../../binding/editor/editor-title-bar.component";
import { VSObjectModel } from "../../vsobjects/model/vs-object-model";
import { ComponentTool } from "../../common/util/component-tool";

@Component({ selector: "editor-title-bar", template: "", standalone: true })
class EditorTitleBarStub {
   @Input() elementName: any;
   @Input() sourceName: any;
   @Input() sheetName: any;
   @Input() objectType: any;
   @Input() aiObjectName: any;
   @Input() helpLinkName: any;
   @Input() fullEditorVisible: any;
   @Output() onOpenFullEditor = new EventEmitter<void>();
   @Output() onClose = new EventEmitter<boolean>();
}

const HTTP_MOCK = { get: vi.fn() };
const MODAL_MOCK = { open: vi.fn() };

function makeVsObject(objectType: string): VSObjectModel {
   return { absoluteName: "TestObj", objectType } as unknown as VSObjectModel;
}

async function renderComponent(opts: {
   runtimeId?: string;
   vsObject?: VSObjectModel | null;
   isFullEditorVisible?: boolean;
   sourceName?: string;
   sheetName?: string;
} = {}) {
   const result = await render(ObjectWizardToolBarComponent, {
      inputs: {
         runtimeId: opts.runtimeId ?? "rt-test",
         vsObject: opts.vsObject !== undefined ? opts.vsObject : makeVsObject("VSChart"),
         isFullEditorVisible: opts.isFullEditorVisible ?? false,
         sourceName: opts.sourceName ?? null,
         sheetName: opts.sheetName ?? null,
      },
      providers: [
         { provide: HttpClient, useValue: HTTP_MOCK },
         { provide: NgbModal, useValue: MODAL_MOCK },
      ],
      importOverrides: [
         { replace: EditorTitleBar, with: EditorTitleBarStub },
      ],
      schemas: [NO_ERRORS_SCHEMA],
   });
   const header = result.fixture.debugElement.children[0].componentInstance as EditorTitleBarStub;
   return { comp: result.fixture.componentInstance, fixture: result.fixture, header };
}

beforeEach(() => {
   vi.restoreAllMocks();
   HTTP_MOCK.get.mockClear();
   HTTP_MOCK.get.mockReturnValue(of({}));
   MODAL_MOCK.open.mockClear();
});

// ---------------------------------------------------------------------------
// Group 1 — openFullEditor() [Risk 2]
// ---------------------------------------------------------------------------

describe("ObjectWizardToolBarComponent — openFullEditor()", () => {
   // 🔁 Regression-sensitive: if runtimeId or assemblyName is missing from the
   // request params, the server opens the wrong binding editor session.
   it("should include runtimeId param in the HTTP request", async () => {
      const { comp } = await renderComponent({ runtimeId: "rt-abc", vsObject: makeVsObject("VSChart") });

      comp.openFullEditor();

      expect(HTTP_MOCK.get).toHaveBeenCalledOnce();
      const params: HttpParams = HTTP_MOCK.get.mock.calls[0][1].params;
      expect(params.get("id")).toBe("rt-abc");
   });

   it("should include assemblyName param when vsObject is set", async () => {
      const vsObject = makeVsObject("VSChart");
      const { comp } = await renderComponent({ runtimeId: "rt-abc", vsObject });

      comp.openFullEditor();

      const params: HttpParams = HTTP_MOCK.get.mock.calls[0][1].params;
      expect(params.get("assemblyName")).toBe("TestObj");
   });

   it("should omit assemblyName param when vsObject is null", async () => {
      const { comp } = await renderComponent({ runtimeId: "rt-xyz", vsObject: null });

      comp.openFullEditor();

      const params: HttpParams = HTTP_MOCK.get.mock.calls[0][1].params;
      expect(params.get("assemblyName")).toBeNull();
   });

   it("should emit onFullEditor with the vsObject after HTTP success", async () => {
      const vsObject = makeVsObject("VSCrosstab");
      const { comp } = await renderComponent({ vsObject });
      const emitted: VSObjectModel[] = [];
      comp.onFullEditor.subscribe((v: VSObjectModel) => emitted.push(v));

      comp.openFullEditor();

      expect(emitted).toHaveLength(1);
      expect(emitted[0]).toBe(vsObject);
   });

   // Bug #76409 - openFullEditor()'s HTTP call had no error callback, so a failed
   // "../api/vswizard/object/toolbar/full-editor" request meant onFullEditor never fired
   // and the click did nothing observable (matching the reported "Full Editor" hang with no
   // error surfaced). This verifies a failure now shows a visible, readable error dialog
   // rather than silently doing nothing. Uses a real HttpErrorResponse (not a plain string)
   // since ComponentTool.showHttpError expects one and unwraps it into a readable message.
   // Note: this does not by itself confirm the specific "persistent loading spinner"
   // mechanism reported (that spinner is driven by a separate STOMP loadingEventCount, which
   // this HTTP call cannot touch).
   it("should show an error dialog and not emit onFullEditor when the HTTP call fails", async () => {
      const vsObject = makeVsObject("VSChart");
      const { comp } = await renderComponent({ vsObject });
      const emitted: VSObjectModel[] = [];
      comp.onFullEditor.subscribe((v: VSObjectModel) => emitted.push(v));
      const showHttpError = vi.spyOn(ComponentTool, "showHttpError").mockImplementation(() => {});
      const httpError = new HttpErrorResponse({ status: 500, error: "Server error" });
      HTTP_MOCK.get.mockReturnValue(throwError(httpError));

      comp.openFullEditor();

      expect(emitted).toHaveLength(0);
      expect(showHttpError).toHaveBeenCalledWith("_#(js:Error)", httpError, MODAL_MOCK);
   });
});

// ---------------------------------------------------------------------------
// Group 2 — the header [baseline]
// ---------------------------------------------------------------------------

describe("ObjectWizardToolBarComponent — the header", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("should title the classic header Visualization Recommender", async () => {
      const { header } = await renderComponent({});

      expect(header.elementName).toBe("_#(js:Visualization Recommender)");
   });

   it("should title the modern header Recommender and give it the trail of the dashboard and source", async () => {
      document.body.classList.add("viz-shell");
      const { header } = await renderComponent({ sheetName: "Presenter Image Demo", sourceName: "VIZ_TEST_DATA" });

      expect(header.elementName).toBe("_#(js:Recommender)");
      expect(header.sheetName).toBe("Presenter Image Demo");
      expect(header.sourceName).toBe("VIZ_TEST_DATA");
   });

   it("should not offer the Full Editor button when the full editor is not visible", async () => {
      const { header } = await renderComponent({ isFullEditorVisible: false });

      expect(header.fullEditorVisible).toBe(false);
   });

   it("should offer the Full Editor button when the full editor is visible", async () => {
      const { header } = await renderComponent({ isFullEditorVisible: true });

      expect(header.fullEditorVisible).toBe(true);
   });

   it("should open the full editor when the header's Full Editor button is clicked", async () => {
      const vsObject = makeVsObject("VSChart");
      const { comp, header } = await renderComponent({ vsObject, isFullEditorVisible: true });
      const emitted: VSObjectModel[] = [];
      comp.onFullEditor.subscribe((v: VSObjectModel) => emitted.push(v));

      header.onOpenFullEditor.emit();

      expect(HTTP_MOCK.get).toHaveBeenCalledOnce();
      expect(emitted).toEqual([vsObject]);
   });

   it("should pass the exit buttons of the header on as onClose", async () => {
      const { comp, header } = await renderComponent();
      const emitted: boolean[] = [];
      comp.onClose.subscribe((v: boolean) => emitted.push(v));

      header.onClose.emit(true);
      header.onClose.emit(false);

      expect(emitted).toEqual([true, false]);
   });

   it("should keep the CreatingaViewsheet help topic", async () => {
      const { comp, header } = await renderComponent({ vsObject: makeVsObject("VSGauge") });

      expect(comp.helpLink).toBe("CreatingaViewsheet");
      expect(header.helpLinkName).toBe("CreatingaViewsheet");
   });

   it("should ask the AI assistant about the object being edited, not the Recommender label", async () => {
      const { header } = await renderComponent({ vsObject: makeVsObject("VSChart") });

      expect(header.objectType).toBe("VSChart");
      expect(header.aiObjectName).toBe("TestObj");
   });

   it("should give the header no object when none is being edited", async () => {
      const { header } = await renderComponent({ vsObject: null });

      expect(header.objectType).toBeFalsy();
      expect(header.aiObjectName).toBeFalsy();
   });
});
