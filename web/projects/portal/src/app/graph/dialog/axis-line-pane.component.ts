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
import { Component, Input, OnInit } from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { Tool } from "../../../../../shared/util/tool";
import { AxisLinePaneModel } from "../model/dialog/axis-line-pane-model";
import { ColorEditor } from "../../widget/color-picker/color-editor.component";
import { NgClass } from "@angular/common";

import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { GuiTool } from "../../common/util/gui-tool";
@Component({
    selector: "axis-line-pane",
    templateUrl: "axis-line-pane.component.html",
    styleUrls: ["axis-line-pane.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, ColorEditor, NgClass, NumberStepperComponent]
})
export class AxisLinePane implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   private static readonly DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
   @Input() linear: boolean;
   @Input() outer: boolean;
   @Input() timeSeries: boolean;
   // the time axis of a Gantt: date bounds (yyyy-MM-dd strings in the model) and an increment
   @Input() ganttTime: boolean;
   @Input() model: AxisLinePaneModel;
   @Input() form: UntypedFormGroup;
   @Input() incrementValid: boolean;
   @Input() minmaxValid: boolean;

   ngOnInit(): void {
      this.initForm();
      if(this.model.fakeScale) {
         this.form.controls["minimum"].disable();
         this.form.controls["maximum"].disable();
         this.form.controls["majorIncrement"].disable();
         this.form.controls["minorIncrement"].disable();
      }
   }

   initForm(): void {
      if(!this.linear) {
         if(this.timeSeries && !this.outer || this.ganttTime) {
            this.form.addControl("majorIncrement", new UntypedFormControl(this.model.increment, [
               FormValidators.positiveNonZeroOrNull
            ]));
         }

         return;
      }

      this.form.addControl("minimum", new UntypedFormControl(this.model.minimum, [
         FormValidators.integerInRange(),
      ]));
      this.form.addControl("maximum", new UntypedFormControl(this.model.maximum, [
         FormValidators.integerInRange(),
      ]));
      this.form.addControl("majorIncrement", new UntypedFormControl({
         value: this.model.increment,
         disabled: this.model.logarithmicScale
      }, [ FormValidators.positiveNonZeroOrNull ]));
      this.form.addControl("minorIncrement", new UntypedFormControl(this.model.minorIncrement, [
         FormValidators.positiveNonZeroOrNull ]));
   }

   get minimumDate(): string {
      return AxisLinePane.toDateInput(this.model.minimum);
   }

   set minimumDate(value: string) {
      this.model.minimum = AxisLinePane.fromDateInput(value);
   }

   get maximumDate(): string {
      return AxisLinePane.toDateInput(this.model.maximum);
   }

   set maximumDate(value: string) {
      this.model.maximum = AxisLinePane.fromDateInput(value);
   }

   /**
    * The yyyy-MM-dd value of a date input for a Gantt bound, "" when unset. The server sends
    * the bound as a calendar date in its own time zone, so the string is shown as is, with no
    * Date round trip in the browser.
    */
   static toDateInput(value: any): string {
      return AxisLinePane.DATE_PATTERN.test(String(value == null ? "" : value)) ?
         String(value) : "";
   }

   /**
    * The yyyy-MM-dd bound of a date input, null when cleared. No time zone is involved; the
    * server converts the date to epoch milliseconds in its own zone.
    */
   static fromDateInput(value: string): any {
      return AxisLinePane.DATE_PATTERN.test(value || "") ? value : null;
   }

   logarithmicScaleChanged(): void {
      if(this.linear) {
         Tool.setFormControlDisabled(this.form.get("majorIncrement"), this.model.logarithmicScale);
      }
   }
}
