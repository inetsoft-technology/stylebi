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
import { SizePositionPaneModel } from "../model/size-position-pane-model";
import { AbstractControl, UntypedFormControl, UntypedFormGroup, ValidationErrors, ValidatorFn, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";


import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
@Component({
    selector: "size-position-pane",
    templateUrl: "size-position-pane.component.html",
    styleUrls: ["size-position-pane.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, NumberStepperComponent]
})
export class SizePositionPane implements OnInit {
   @Input() model: SizePositionPaneModel;
   @Input() form: UntypedFormGroup = new UntypedFormGroup({});
   @Input() isGroup: boolean = false;
   @Input() isViewsheet: boolean = false;
   @Input() layoutObject: boolean = false;
   @Input() showScaleVertical: boolean = false;
   // a minimum width and height (a Date field, Bug #85437); a stored value that is smaller is
   // not refused until the author edits it
   @Input() set minWidth(value: number) {
      this._minWidth = value;
      this.refreshMinimum("width", value);
   }

   @Input() set minHeight(value: number) {
      this._minHeight = value;
      this.refreshMinimum("height", value);
   }

   private _minWidth: number = null;
   private _minHeight: number = null;
   showCellHeight: boolean;
   showTitleHeight: boolean;
   showTitleHeightFollow: boolean;
   showCellHeightFollow: boolean;
   showSizeFollow: boolean;
   _titleHeightEnable: boolean = true;

   @Input() set titleHeightEnable(enable: boolean) {
      this._titleHeightEnable = enable;

      if(!this.form || !this.form.controls["titleHeight"]) {
         return;
      }

      // a control following the density default stays disabled whatever this input says
      this.setEnabled("titleHeight", enable && this.model.titleHeightFollowsDensity !== true);
   }

   get titleHeightEnable() {
      return this._titleHeightEnable;
   }

   initForm(): void {
      this.form.addControl("top", new UntypedFormControl({value: this.model.top,
         disabled: (!this.layoutEnabled || this.model.locked)},
         [Validators.required,
         FormValidators.isInteger(),
         FormValidators.positiveIntegerInRange
      ]));
      this.form.addControl("left", new UntypedFormControl({value: this.model.left,
         disabled: (!this.layoutEnabled || this.model.locked)},
         [Validators.required,
         FormValidators.isInteger(),
         FormValidators.positiveIntegerInRange
      ]));
      this.form.addControl("width", new UntypedFormControl({value: this.model.width,
         disabled: (!this.layoutEnabled || this.model.locked ||
                    this.model.sizeFollowsDensity === true && !this.followsHeightOnly)},
         [Validators.required,
         FormValidators.isInteger(),
         FormValidators.positiveNonZeroIntegerInRange
      ]));
      this.form.addControl("height", new UntypedFormControl({value: this.model.height,
         disabled: (!this.layoutEnabled || this.model.locked ||
                    this.model.sizeFollowsDensity === true)},
         [Validators.required,
         FormValidators.isInteger(),
         FormValidators.positiveNonZeroIntegerInRange
      ]));

      if(this.showTitleHeight) {
         this.form.addControl("titleHeight", new UntypedFormControl(
            {value: this.model.titleHeight,
             disabled: !this.titleHeightEnable || this.model.titleHeightFollowsDensity === true}, [
            Validators.required,
            FormValidators.isInteger(),
            FormValidators.positiveNonZeroIntegerInRange
         ]));
      }

      if(this.showCellHeight) {
         this.form.addControl("cellHeight", new UntypedFormControl(
            {value: this.model.cellHeight,
             disabled: this.model.cellHeightFollowsDensity === true}, [
            Validators.required,
            FormValidators.isInteger(),
            FormValidators.positiveNonZeroIntegerInRange
         ]));
      }

      if(this.showScaleVertical) {
         this.form.addControl("scaleVertical", new UntypedFormControl(
            {value: this.model.scaleVertical, disabled: (!this.layoutEnabled || this.model.locked)}, []));
      }
   }

   private refreshMinimum(name: string, min: number): void {
      const control = this.form?.controls[name];

      if(!control) {
         return;
      }

      if(this.minimumValidators[name]) {
         control.removeValidators(this.minimumValidators[name]);
      }

      this.minimumValidators[name] = SizePositionPane.minimumValidator(min, this.stored[name]);
      control.addValidators(this.minimumValidators[name]);
      control.updateValueAndValidity();
   }

   private minimumValidators: {[name: string]: ValidatorFn} = {};
   // the size the dialog was opened with
   private stored: {[name: string]: number} = {};

   /** Refuse a value below the minimum, except the stored value itself, which is left alone. */
   static minimumValidator(min: number, stored: number): ValidatorFn {
      return (control: AbstractControl): ValidationErrors | null => {
         const value = control.value;

         if(min == null || value === null || value === undefined || value === "" ||
            isNaN(+value) || +value >= min || +value === stored)
         {
            return null;
         }

         return {min: {min: min, actual: +value}};
      };
   }

   titleHeightFollowChanged(follows: boolean): void {
      this.model.titleHeightFollowsDensity = follows;
      this.setEnabled("titleHeight", !follows && this.titleHeightEnable);
   }

   cellHeightFollowChanged(follows: boolean): void {
      this.model.cellHeightFollowsDensity = follows;
      this.setEnabled("cellHeight", !follows);
   }

   sizeFollowChanged(follows: boolean): void {
      this.model.sizeFollowsDensity = follows;
      const enabled = this.layoutEnabled && !this.model.locked;
      this.setEnabled("width", enabled && (!follows || this.followsHeightOnly));
      this.setEnabled("height", enabled && !follows);
   }

   get followsHeightOnly(): boolean {
      return !!this.model.densityHeightOnly || !!this.model.card;
   }

   private setEnabled(name: string, enabled: boolean): void {
      const control = this.form.controls[name];

      if(!control) {
         return;
      }

      if(enabled) {
         control.enable();
      }
      else {
         control.disable();
      }
   }

   ngOnInit(): void {
      this.showCellHeight = !!this.model.cellHeight;
      this.showTitleHeight = !!this.model.titleHeight;
      this.showTitleHeightFollow = this.model.titleHeightFollowsDensity != null;
      this.showCellHeightFollow = this.model.cellHeightFollowsDensity != null;
      this.showSizeFollow = this.model.sizeFollowsDensity != null;
      this.stored = {width: this.model.width, height: this.model.height};
      this.initForm();
      this.refreshMinimum("width", this._minWidth);
      this.refreshMinimum("height", this._minHeight);
   }

   get layoutEnabled(): boolean {
      return !this.model.container && !this.layoutObject;
   }
}
