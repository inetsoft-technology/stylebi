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

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { waitForAsync, ComponentFixture, TestBed } from "@angular/core/testing";
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule, Validators } from "@angular/forms";
import { NgbModal, NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { UIContextService } from "../../common/services/ui-context.service";
import { DropDownTestModule } from "../../common/test/test-module";
import { RecentColorService } from "../../widget/color-picker/recent-color.service";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";
import { AxisLabelPaneModel } from "../model/dialog/axis-label-panel-model";
import { AxisLinePaneModel } from "../model/dialog/axis-line-pane-model";
import { AxisPropertyDialogModel } from "../model/dialog/axis-property-dialog-model";
import { AliasPane } from "./alias-pane.component";
import { AxisLabelPane } from "./axis-label-pane.component";
import { AxisLinePane } from "./axis-line-pane.component";
import { AxisPropertyDialog } from "./axis-property-dialog.component";
import { HttpClientTestingModule } from "@angular/common/http/testing";
import { FixedDropdownDirective } from "../../widget/fixed-dropdown/fixed-dropdown.directive";

let createLabelModel: () => AxisLabelPaneModel = () => {
   return {
      rotationRadioGroupModel: {rotation: "auto"},
      showAxisLabel: true,
      labelOnSecondaryAxis: false,
      labelGap: 0
   };
};

let createLineModel: () => AxisLinePaneModel = () => {
   return {
      ignoreNull: true,
      truncate: true,
      logarithmicScale: true,
      showAxisLine: true,
      showAxisLineEnabled: true,
      showTicks: true,
      lineColorEnabled: true,
      reverse: true,
      shared: true,
      lineColor: "#ffffff",
      minimum: null,
      maximum: null,
      minorIncrement: null,
      increment: null,
      axisType: ""
   };
};

let createModel: () => AxisPropertyDialogModel = () => {
   return {
      axisLinePaneModel: createLineModel(),
      axisLabelPaneModel: createLabelModel(),
      aliasPaneModel: {aliasList: []},
      timeSeries: false,
      linear: true,
      outer: false,
      aliasSupported: false
   };
};

describe("Axis Property Dialog Unit Tests", () => {
   let fixture: ComponentFixture<AxisPropertyDialog>;
   let axisPropertyDialog: AxisPropertyDialog;
   let uiContextService: any;

   beforeEach(waitForAsync(() => {
      uiContextService = {
         isVS: vi.fn(),
         isAdhoc: vi.fn(),
         getDefaultTab: vi.fn(),
         setDefaultTab: vi.fn()
      };

      TestBed.configureTestingModule({
         imports: [
            
            HttpClientTestingModule,NgbModule,
            FormsModule,
            ReactiveFormsModule,
            DropDownTestModule,
            AxisPropertyDialog,
            AxisLinePane,
            FixedDropdownDirective,
            AliasPane,
            AxisLabelPane,
            EnterSubmitDirective,
         ],
         
         providers: [
            NgbModal, RecentColorService,
            { provide: UIContextService, useValue: uiContextService }
         ],
         schemas: [ NO_ERRORS_SCHEMA ]
      });
      TestBed.compileComponents();

      fixture = TestBed.createComponent(AxisPropertyDialog);
      axisPropertyDialog = fixture.componentInstance;
      axisPropertyDialog.model = createModel();
      axisPropertyDialog.form = new FormGroup({lineForm: new FormGroup({})});
   }));

   // Bug #21124 should not pop up warning for correct value
   it("should not pop up warning for correct value", () => {
      axisPropertyDialog.model.axisLinePaneModel.increment = 0.5;
      axisPropertyDialog.model.axisLinePaneModel.minimum = 50;
      axisPropertyDialog.model.axisLinePaneModel.maximum = 150;
      fixture.detectChanges();

      expect(axisPropertyDialog.incrementValid).toBe(true);
      expect(axisPropertyDialog.minmaxValid).toBe(true);
   });
});

// #84567: the footer reason line. Expected texts are the issue's text table; the line is shown
// exactly when OK and Apply are disabled, and Enter follows the same check.
describe("Axis Property Dialog footer reason (#84567)", () => {
   const MAX = 2147483647;
   // the test build keeps the _#(js:...) markup, as the other footer-reason specs expect
   const js = (t: string) => t === "" ? "" : "_#(js:" + t + ")";
   let fixture: ComponentFixture<AxisPropertyDialog>;
   let dialog: AxisPropertyDialog;
   let uiContextService: any;

   const reasonEl = (): HTMLElement => fixture.nativeElement.querySelector(".dialog-footer-reason");
   const buttons = () => {
      const footer: HTMLElement = fixture.nativeElement.querySelector(".modal-footer");
      return {
         apply: footer.querySelector("apply-button button") as HTMLButtonElement,
         ok: footer.querySelector("button.btn-primary") as HTMLButtonElement
      };
   };

   // sets the four numbers on the model and on the form controls, as the steppers do
   function setLine(min: any, max: any, major: any, minor: any): void {
      const line = dialog.model.axisLinePaneModel;
      line.minimum = min;
      line.maximum = max;
      line.increment = major;
      line.minorIncrement = minor;
      const form = dialog.lineForm;
      form.get("minimum").setValue(min);
      form.get("maximum").setValue(max);
      form.get("majorIncrement").setValue(major);
      form.get("minorIncrement").setValue(minor);
      fixture.detectChanges();
   }

   function pressEnter(): void {
      const event = new KeyboardEvent("keydown", {bubbles: true, cancelable: true});
      Object.defineProperty(event, "keyCode", {value: 13});
      Object.defineProperty(event, "which", {value: 13});
      fixture.nativeElement.querySelector(".modal-body").dispatchEvent(event);
   }

   beforeEach(async () => {
      document.body.classList.add("viz-shell");
      uiContextService = {
         isVS: vi.fn(),
         isAdhoc: vi.fn(),
         getDefaultTab: vi.fn().mockReturnValue("lineTab"),
         setDefaultTab: vi.fn()
      };

      await TestBed.configureTestingModule({
         imports: [HttpClientTestingModule, NgbModule, FormsModule, ReactiveFormsModule,
            DropDownTestModule, AxisPropertyDialog, AxisLinePane, FixedDropdownDirective,
            AliasPane, AxisLabelPane, EnterSubmitDirective],
         providers: [NgbModal, RecentColorService,
            {provide: UIContextService, useValue: uiContextService}],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();

      fixture = TestBed.createComponent(AxisPropertyDialog);
      dialog = fixture.componentInstance;
      dialog.model = createModel();
      dialog.model.axisLinePaneModel.logarithmicScale = false;
      dialog.model.axisLinePaneModel.minimum = 1;
      dialog.model.axisLinePaneModel.maximum = 100;
      dialog.model.axisLinePaneModel.increment = 10;
      dialog.model.axisLinePaneModel.minorIncrement = 5;
      fixture.detectChanges();
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
   });

   const states: [string, [any, any, any, any], string][] = [
      ["minimum above the integer range (D1, T13)", [MAX + 1, null, null, null],
         "Line tab: minimum is out of range."],
      ["maximum below the integer range (T14)", [null, -2147483649, null, null],
         "Line tab: maximum is out of range."],
      ["maximum above the integer range (T14)", [1, MAX + 1, null, null],
         "Line tab: maximum is out of range."],
      ["maximum below minimum (T15)", [100, 50, null, null],
         "Line tab: maximum must be greater than minimum."],
      ["maximum equal to minimum (T15)", [100, 100, null, null],
         "Line tab: maximum must be greater than minimum."],
      ["major increment 0 (T16)", [1, 100, 0, null],
         "Line tab: major increment must be greater than 0 and at most 2147483647."],
      ["major increment -1 (T16)", [1, 100, -1, null],
         "Line tab: major increment must be greater than 0 and at most 2147483647."],
      ["major increment 2147483648 (T16)", [1, 100, MAX + 1, null],
         "Line tab: major increment must be greater than 0 and at most 2147483647."],
      ["minor increment 0 (T17)", [1, 100, null, 0],
         "Line tab: minor increment must be greater than 0 and at most 2147483647."],
      ["minor increment -1 (T17)", [1, 100, null, -1],
         "Line tab: minor increment must be greater than 0 and at most 2147483647."],
      ["minor increment 2147483648 (T17)", [1, 100, null, MAX + 1],
         "Line tab: minor increment must be greater than 0 and at most 2147483647."],
      ["minor equal to major (T18)", [1, 100, 10, 10],
         "Line tab: major increment must be larger than the minor increment."],
      ["minor above major (T18)", [1, 100, 10, 20],
         "Line tab: major increment must be larger than the minor increment."],
      ["2147483647 is valid for the increments and the maximum (A1)", [1, MAX, MAX, 5], ""],
      ["valid values", [1, 100, 10, 5], ""],
      // A5: only the first failing value in the stated order is named
      ["minimum out of range before maximum below minimum (A5)", [MAX + 1, 5, 0, 0],
         "Line tab: minimum is out of range."],
      ["maximum relation before the major increment (A5)", [100, 50, 0, 0],
         "Line tab: maximum must be greater than minimum."],
      ["major increment before the minor increment (A5)", [1, 100, 0, 0],
         "Line tab: major increment must be greater than 0 and at most 2147483647."]
   ];

   states.forEach(([name, [min, max, major, minor], text]) => {
      it("A1: the line shows exactly when OK and Apply are disabled, " + name, () => {
         setLine(min, max, major, minor);
         const {apply, ok} = buttons();
         expect(reasonEl().textContent).toBe(js(text));
         expect(ok.disabled).toBe(text !== "");
         expect(apply.disabled).toBe(text !== "");
         expect(dialog.isValid()).toBe(text === "");
      });
   });

   it("A5: correcting the first failing value shows the next, then OK is enabled", () => {
      setLine(100, 50, 0, 0);
      expect(reasonEl().textContent).toBe(js("Line tab: maximum must be greater than minimum."));
      setLine(1, 100, 0, 0);
      expect(reasonEl().textContent)
         .toBe(js("Line tab: major increment must be greater than 0 and at most 2147483647."));
      setLine(1, 100, 10, 0);
      expect(reasonEl().textContent)
         .toBe(js("Line tab: minor increment must be greater than 0 and at most 2147483647."));
      setLine(1, 100, 10, 20);
      expect(reasonEl().textContent)
         .toBe(js("Line tab: major increment must be larger than the minor increment."));
      setLine(1, 100, 10, 5);
      expect(reasonEl().textContent).toBe("");
      expect(buttons().ok.disabled).toBe(false);
   });

   it("A4: the prefix is the same whichever tab is open", () => {
      setLine(100, 50, null, null);
      uiContextService.getDefaultTab.mockReturnValue("labelTab");
      dialog.defaultTab = "labelTab";
      fixture.detectChanges();
      expect(reasonEl().textContent).toBe(js("Line tab: maximum must be greater than minimum."));
   });

   it("A10: Enter does not commit while the maximum is not above the minimum", () => {
      const commit = vi.spyOn(dialog.onCommit, "emit");
      setLine(100, 50, null, null);
      pressEnter();
      expect(commit).not.toHaveBeenCalled();
   });

   it("A10: Enter does not commit while an increment is invalid", () => {
      const commit = vi.spyOn(dialog.onCommit, "emit");
      setLine(1, 100, 10, 10);
      pressEnter();
      expect(commit).not.toHaveBeenCalled();
      setLine(1, 100, 0, null);
      pressEnter();
      expect(commit).not.toHaveBeenCalled();
   });

   it("A10: Enter commits in a valid state", () => {
      const commit = vi.spyOn(dialog.onCommit, "emit");
      setLine(1, 100, 10, 5);
      pressEnter();
      expect(commit).toHaveBeenCalledTimes(1);
   });

   it("T19: the fallback line names an invalid control that has no text of its own", () => {
      dialog.form.addControl("other", new FormControl("", Validators.required));
      fixture.detectChanges();
      expect(reasonEl().textContent).toBe(js("Line tab: a value is not valid."));
      expect(buttons().ok.disabled).toBe(true);
      expect(buttons().apply.disabled).toBe(true);
   });

   it("A6: the span is persistent, live, and OK points at it only while it has text", () => {
      const span = reasonEl();
      expect(span.getAttribute("aria-live")).toBe("polite");
      expect(span.textContent).toBe("");
      expect(buttons().ok.hasAttribute("aria-describedby")).toBe(false);
      setLine(100, 50, null, null);
      expect(reasonEl()).toBe(span);
      expect(span.textContent).not.toBe("");
      expect(buttons().ok.getAttribute("aria-describedby")).toBe(span.id);
      setLine(1, 100, 10, 5);
      expect(reasonEl()).toBe(span);
      expect(span.textContent).toBe("");
      expect(buttons().ok.hasAttribute("aria-describedby")).toBe(false);
   });

   it("A11: Classic has no span and no aria-describedby, and the buttons still follow the check", () => {
      document.body.classList.remove("viz-shell");
      setLine(100, 50, null, null);
      expect(reasonEl()).toBeNull();
      expect(buttons().ok.hasAttribute("aria-describedby")).toBe(false);
      expect(buttons().ok.disabled).toBe(true);
   });
});
