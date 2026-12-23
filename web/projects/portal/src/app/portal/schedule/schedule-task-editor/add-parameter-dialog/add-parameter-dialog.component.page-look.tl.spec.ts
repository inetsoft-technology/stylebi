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

import { Component, Directive, EventEmitter, Input, Output } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render } from "@testing-library/angular";
import { fireEvent } from "@testing-library/angular";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

import { AddParameterDialogModel } from "../../../../../../../shared/schedule/model/add-parameter-dialog-model";
import { ComponentTool } from "../../../../common/util/component-tool";
import { XSchema } from "../../../../common/data/xschema";
import { ValueTypes } from "../../../../vsobjects/model/dynamic-value-model";
import { DynamicValueEditorComponent } from "../../../../widget/date-type-editor/dynamic-value-editor.component";
import { DateValueEditorComponent } from "../../../../widget/date-type-editor/date-value-editor.component";
import { TimeInstantValueEditorComponent } from "../../../../widget/date-type-editor/time-instant-value-editor.component";
import { TimeValueEditorComponent } from "../../../../widget/date-type-editor/time-value-editor.component";
import { EnterSubmitDirective } from "../../../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../../../widget/modal-header/modal-header.component";
import { AddParameterDialog } from "./add-parameter-dialog.component";

@Component({
   selector: "modal-header",
   standalone: true,
   template: "<div class=\"modal-header-stub\" [attr.title]=\"title\"></div>",
})
class ModalHeaderStub {
   @Input() title = "";
   @Input() cshid = "";
   @Output() onCancel = new EventEmitter<void>();
}

@Directive({ selector: "[enterSubmit]", standalone: true })
class EnterSubmitDirectiveStub {
   @Input() enterSubmit: (() => boolean) | boolean;
   @Output() onEnter = new EventEmitter<void>();
}

@Component({ selector: "dynamic-value-editor", standalone: true, template: "" })
class DynamicValueEditorStub {
   @Input() type: string;
   @Input() valueModel: unknown;
   @Input() columnTreeRoot: unknown;
   @Input() supportVariable: boolean;
   @Input() expressionSubmitCallback: unknown;
   @Input() task: boolean;
   @Output() onValueModelChange = new EventEmitter<void>();
}

@Component({ selector: "date-value-editor", standalone: true, template: "" })
class DateValueEditorStub {
   @Input() ngModel: unknown;
}

@Component({ selector: "time-value-editor", standalone: true, template: "" })
class TimeValueEditorStub {
   @Input() model: unknown;
   @Output() timeChange = new EventEmitter<unknown>();
}

@Component({ selector: "time-instant-value-editor", standalone: true, template: "" })
class TimeInstantValueEditorStub {
   @Input() ngModel: unknown;
   @Output() timeChange = new EventEmitter<unknown>();
}

interface RenderOptions {
   index?: number;
   parameters?: AddParameterDialogModel[];
   parameterNames?: string[];
   supportDynamic?: boolean;
}

const MODAL_MOCK = { open: vi.fn() };

function makeParameter(
   overrides: Partial<AddParameterDialogModel> = {},
): AddParameterDialogModel {
   return {
      name: "a",
      type: XSchema.STRING,
      value: {
         value: "a",
         type: ValueTypes.VALUE,
         dataType: XSchema.STRING,
      },
      array: false,
      ...overrides,
   };
}

async function renderComponent(options: RenderOptions = {}) {
   const result = await render(AddParameterDialog, {
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: MODAL_MOCK },
      ],
      importOverrides: [
         { replace: ModalHeaderComponent, with: ModalHeaderStub },
         { replace: EnterSubmitDirective, with: EnterSubmitDirectiveStub },
         { replace: DynamicValueEditorComponent, with: DynamicValueEditorStub },
         { replace: DateValueEditorComponent, with: DateValueEditorStub },
         { replace: TimeValueEditorComponent, with: TimeValueEditorStub },
         { replace: TimeInstantValueEditorComponent, with: TimeInstantValueEditorStub },
      ],
      componentInputs: {
         index: options.index ?? -1,
         parameters: options.parameters,
         parameterNames: options.parameterNames ?? [],
         supportDynamic: options.supportDynamic ?? false,
      },
   });

   return {
      fixture: result.fixture,
      comp: result.fixture.componentInstance,
      nativeElement: result.fixture.nativeElement as HTMLElement,
   };
}


function setLook(modern: boolean): void {
   document.body.classList.toggle("viz-shell", modern);
   document.body.classList.toggle("viz-classic", !modern);
}

afterEach(() => {
   document.body.classList.remove("viz-shell", "viz-classic");
   vi.restoreAllMocks();
});

const dir = dirname(fileURLToPath(import.meta.url));
const dialogScss = readFileSync(
   join(dir, "../../../../../scss/internal/_dialog.scss"), "utf-8").replace(/\r\n/g, "\n");
const tableTs = readFileSync(
   join(dir, "../parameter-table/parameter-table.component.ts"), "utf-8");

/**
 * AddParameterDialog - modern look (#85257): one inline error, shown after touch; no shell-alert; the
 * footer reason does not repeat an error that shows inline.
 */
describe("AddParameterDialog - modern look (#85257)", () => {
   const reason = (root: HTMLElement) => root.querySelector(".dialog-footer-reason")?.textContent.trim();

   it("criterion 1: on open no inline error is shown; the footer carries the single reason", async () => {
      setLook(true);
      const {nativeElement: root} = await renderComponent({index: -1, parameters: []});

      expect(root.querySelector(".invalid-feedback")).toBeNull();
      expect(root.querySelector(".is-invalid")).toBeNull();
      expect(root.querySelector(".shell-alert")).toBeNull();
      expect(reason(root)).toBe("_#(js:parameter.name.emptyValid)");
   });

   it("criterion 2: after touching Name, exactly one name message shows, with aria wiring", async () => {
      setLook(true);
      const {fixture, nativeElement: root} = await renderComponent({index: -1, parameters: []});
      const input = root.querySelector<HTMLInputElement>("input[formcontrolname=name]");

      fireEvent.blur(input);
      fixture.detectChanges();
      const messages = Array.from(root.querySelectorAll(".invalid-feedback"))
         .filter((e) => e.textContent.includes("parameter.name"));

      expect(messages.length).toBe(1);
      expect(input.getAttribute("aria-invalid")).toBe("true");
      expect(input.getAttribute("aria-describedby")).toBe(messages[0].id);
      // the footer does not repeat the name message (it moves on to the next open reason, if any)
      expect(reason(root) ?? "").not.toContain("parameter.name");
   });

   it("criterion 3: the value error is one inline line once touched; no .shell-alert", async () => {
      setLook(true);
      const {comp, fixture, nativeElement: root} = await renderComponent({index: -1, parameters: [], supportDynamic: true});
      comp.form.controls["name"].setValue("ok");
      comp.form.controls["value"].markAsTouched();
      fixture.detectChanges();

      expect(root.querySelector(".shell-alert")).toBeNull();
      expect(root.querySelector("#add-parameter-value-error").textContent.trim())
         .toBe("_#(js:parameter.value.emptyValid)");
      expect(root.querySelectorAll(".invalid-feedback").length).toBe(1);
      expect(reason(root) ?? "").toBe("");
   });

   it("a plain value field has no inline line, so the footer keeps the value reason after touch", async () => {
      setLook(true);
      const {comp, fixture, nativeElement: root} = await renderComponent({index: -1, parameters: []});
      comp.form.controls["name"].setValue("ok");
      comp.form.controls["value"].markAsTouched();
      fixture.detectChanges();

      expect(root.querySelector(".invalid-feedback")).toBeNull();
      expect(reason(root)).toBe("_#(js:parameter.value.emptyValid)");
   });

   it("Classic: unchanged, the name error shows at once and the value error is a shell-alert", async () => {
      setLook(false);
      const {comp, fixture, nativeElement: root} = await renderComponent({index: -1, parameters: [], supportDynamic: true});

      expect(root.querySelector(".is-invalid")).not.toBeNull();
      expect(root.querySelector(".dialog-footer-reason")).toBeNull();
      comp.form.controls["name"].setValue("ok");
      fixture.detectChanges();
      expect(root.querySelector(".shell-alert")).not.toBeNull();
   });

   it("criterion 4: the footer rule is local to the Add Parameter dialog and the shared rule is untouched", () => {
      const rule = dialogScss.slice(dialogScss.indexOf(".viz-shell .parameter-table-dialog .modal-footer {"));

      expect(rule).toMatch(/> \.dialog-footer-reason \{\s*flex: 0 0 100%;\s*order: -1;/);
      // size sm is kept: the dialog stays 300px and the reason takes its own line
      expect(tableTs).toContain('size: "sm"');
   });
});
