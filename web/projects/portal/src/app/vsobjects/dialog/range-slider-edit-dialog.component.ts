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
import { Component, EventEmitter, Input, OnDestroy, Output } from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, Validators, AbstractControl, ValidationErrors, ValidatorFn, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { Subject } from "rxjs";
import { takeUntil } from "rxjs/operators";

import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";

import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { DateValueEditorComponent } from "../../widget/date-type-editor/date-value-editor.component";
import { TimeInstantValueEditorComponent } from "../../widget/date-type-editor/time-instant-value-editor.component";
import { GuiTool } from "../../common/util/gui-tool";

/**
 * Time increment used when the bound column holds a time of day only (XSchema.TIME), as
 * opposed to "t" which is used for a full timestamp (date + time).
 */
export const TIME_OF_DAY_INCREMENT = "time";

/**
 * Base date used to anchor a time of day so that it can be represented as a Date and
 * compared against the other time of day values.
 */
export const TIME_BASE_DATE = "1970-01-01";

@Component({
    selector: "range-slider-edit-dialog",
    templateUrl: "range-slider-edit-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    FormsModule,
    ReactiveFormsModule, NumberStepperComponent, DateValueEditorComponent, TimeInstantValueEditorComponent]
})
export class RangeSliderEditDialog implements OnDestroy {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() currentMin: number | Date;
   @Input() currentMax: number | Date;
   @Input() rangeMin: number | Date;
   @Input() rangeMax: number | Date;

   @Output() onCommit: EventEmitter<{min: number | Date, max: number | Date}> =
      new EventEmitter<{min: number | Date, max: number | Date}>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();

   rangeForm: UntypedFormGroup = new UntypedFormGroup({});
   isDateType: boolean;
   timeIncrement: string;
   // matches the no-seconds string formatDate() produces for the time-increment case
   readonly TIME_INSTANT_FORMAT: string = "YYYY-MM-DDTHH:mm";
   private destroy$ = new Subject<void>();

   ngOnDestroy() {
      this.destroy$.next();
      this.destroy$.complete();
   }

   initForm(): void {
      this.rangeForm = new UntypedFormGroup({}, [this.minMaxNotEqual(), this.minBeforeMax()]);
      if(typeof this.rangeMin == "number" && typeof this.rangeMax == "number"){
         this.isDateType = false;
         this.rangeForm.addControl("min", new UntypedFormControl(this.currentMin, [
            Validators.required,
            Validators.min(this.rangeMin),
            Validators.max(this.rangeMax)
         ]));
         this.rangeForm.addControl("max", new UntypedFormControl(this.currentMax, [
            Validators.required,
            Validators.min(this.rangeMin),
            Validators.max(this.rangeMax)
         ]));
      }
      else if (this.rangeMin instanceof Date && this.rangeMax instanceof Date){
         this.isDateType = true;
         this.rangeForm.addControl("min", new UntypedFormControl(this.formatDate(this.currentMin), [
            Validators.required,
            this.dateRangeValidatorMin(this.rangeMin),
            this.dateRangeValidatorMax(this.rangeMax)
         ]));
         this.rangeForm.addControl("max", new UntypedFormControl(this.formatDate(this.currentMax), [
            Validators.required,
            this.dateRangeValidatorMin(this.rangeMin),
            this.dateRangeValidatorMax(this.rangeMax)
         ]));
         this.rangeForm.get("min")?.valueChanges.pipe(takeUntil(this.destroy$)).subscribe(value => {
            if(value) {
               this.currentMin = this.toDate(value);
            }
         });
         this.rangeForm.get("max")?.valueChanges.pipe(takeUntil(this.destroy$)).subscribe(value => {
            if(value) {
               this.currentMax = this.toDate(value);
            }
         });
      }
   }

   formatDate(date: number | Date): string {
      const d = new Date(date);
      const hours = d.getHours().toString().padStart(2, "0");
      const minutes = d.getMinutes().toString().padStart(2, "0");

      // time of day only, the value of an <input type="time"> is HH:mm
      if (this.timeIncrement === TIME_OF_DAY_INCREMENT) {
         return `${hours}:${minutes}`;
      }

      const year = d.getFullYear();
      const month = ("0" + (d.getMonth() + 1)).slice(-2);
      const day = ("0" + d.getDate()).slice(-2);

      if (this.timeIncrement != "t") {
         return `${year}-${month}-${day}`;
      } else {
         return `${year}-${month}-${day}T${hours}:${minutes}`;
      }
   }

   /**
    * Parses an input value back into a Date according to the current time increment.
    */
   private toDate(value: string): Date {
      if (this.timeIncrement === TIME_OF_DAY_INCREMENT) {
         return new Date(`${TIME_BASE_DATE}T${value}`);
      }

      return this.timeIncrement !== "t" ? new Date(value + "T00:00") : new Date(value);
   }

   dateRangeValidatorMin(min: Date): ValidatorFn {
      const minTime = min.getTime();

      return (control: AbstractControl): ValidationErrors | null => {
         const value = control.value;

         if (!value) {
            return null;
         }

         const valueTime = this.toDate(value).getTime();

         if (valueTime < minTime){
            return {
               dateMinError: {
                  requiredMin: min,
                  actual: valueTime
               }
            };
         }

         return null;
      };
   }

   dateRangeValidatorMax(max: Date): ValidatorFn {
      const maxTime = max.getTime();

      return (control: AbstractControl): ValidationErrors | null => {
         const value = control.value;

         if (!value) {
            return null;
         }

         const valueTime = this.toDate(value).getTime();

         if (valueTime > maxTime) {
            return {
               dateMaxError: {
                  requiredMax: max,
                  actual: valueTime
               }
            };
         }

         return null;
      };
   }

   private minBeforeMax(): ValidatorFn {
      return (group: AbstractControl): ValidationErrors | null => {
         const min = group.get("min")?.value;
         const max = group.get("max")?.value;

         if(min == null || max == null) {
            return null;
         }

         const minGreaterThanMax = this.isDateType ? min > max : +min > +max;
         return minGreaterThanMax ? { minAfterMax: true } : null;
      };
   }

   private minMaxNotEqual(): ValidatorFn {
      return (group: AbstractControl): ValidationErrors | null => {
         const min = group.get("min")?.value;
         const max = group.get("max")?.value;

         if (min == null || max == null) {
            return null;
         }

         // For numbers, compare numerically; for date strings, compare directly
         if (this.isDateType ? min === max : +min === +max) {
            return { minMaxEqual: true };
         }

         return null;
      };
   }

   close(): void {
      this.onCancel.emit("cancel");
   }

   ok(): void {
      if(this.isDateType) {
         this.onCommit.emit({min: this.currentMin, max: this.currentMax});
      } else {
         this.onCommit.emit({
            min: +(this.rangeForm.get("min")?.value || 0),
            max: +(this.rangeForm.get("max")?.value || 0)
         });
      }
   }
}
