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
import { Component, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { CalendarAdvancedPaneModel } from "../../data/vs/calendar-advanced-pane-model";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { UntypedFormControl, UntypedFormGroup, ValidationErrors, Validators, FormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { DynamicValueModel, ValueTypes } from "../../../vsobjects/model/dynamic-value-model";

import { DynamicValueEditorComponent } from "../../../widget/date-type-editor/dynamic-value-editor.component";
import { QUICK_RANGE_IDS, quickRangeLabel } from "../../../vsobjects/objects/calendar/date-field-format";

@Component({
    selector: "calendar-advanced-pane",
    templateUrl: "calendar-advanced-pane.component.html",
    imports: [
    FormsModule,
    DynamicValueEditorComponent
]
})
export class CalendarAdvancedPane implements OnInit {
   @Input() model: CalendarAdvancedPaneModel;
   @Input() form: UntypedFormGroup;
   @Input() variableValues: string[];
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;
   @Input() runtimeId: string;
   @Input() assemblyName: string = null;
   @Output() viewMode = new EventEmitter<number>();
   @Output() showType = new EventEmitter<number>();
   @Output() control = new EventEmitter<string>();
   readonly quickRangeIds: string[] = QUICK_RANGE_IDS;
   // the list that was on before Quick ranges was switched off, so switching it on restores it
   private lastBuiltIns: string[] = null;

   ngOnInit() {
      this.initForm();
   }

   /** the Control is the Date field (a model of an older server has no control and is Classic) */
   get dateField(): boolean {
      return this.model?.dateControl === "field";
   }

   get dateRange(): boolean {
      return this.model.viewMode === 2;
   }

   get quickRangesOn(): boolean {
      return !!this.model.quickRangeBuiltIns && this.model.quickRangeBuiltIns.length > 0;
   }

   /** the master switch and the Quick ranges controls show only for a Date range */
   get quickRangeSwitchVisible(): boolean {
      return this.dateField && this.dateRange && !!this.model.quickRangeBuiltIns;
   }

   get quickRangeControlsVisible(): boolean {
      return this.quickRangeSwitchVisible && this.quickRangesOn;
   }

   quickRangeName(id: string): string {
      return quickRangeLabel(id);
   }

   isBuiltInOn(id: string): boolean {
      return !!this.model.quickRangeBuiltIns && this.model.quickRangeBuiltIns.includes(id);
   }

   changeControl(kind: string) {
      // switching Control keeps the size and the stored Show as value: nothing else changes here
      this.model.dateControl = kind;
      this.control.emit(kind);
   }

   setQuickRangesOn(on: boolean) {
      if(on) {
         this.model.quickRangeBuiltIns = this.lastBuiltIns && this.lastBuiltIns.length > 0 ?
            [...this.lastBuiltIns] : [...QUICK_RANGE_IDS];
      }
      else {
         this.lastBuiltIns = [...(this.model.quickRangeBuiltIns || [])];
         this.model.quickRangeBuiltIns = [];
         this.model.defaultQuickRange = null;
      }
   }

   setBuiltIn(id: string, on: boolean) {
      const current = this.model.quickRangeBuiltIns || [];
      // the stored order is the display order
      this.model.quickRangeBuiltIns = QUICK_RANGE_IDS.filter(
         i => i === id ? on : current.includes(i));

      if(!on && this.model.defaultQuickRange === id) {
         this.model.defaultQuickRange = null;
      }
   }

   changeDefaultQuickRange(id: string) {
      this.model.defaultQuickRange = id || null;
   }

   changeShowType(type: number) {
      this.model.showType = type;
      this.showType.emit(type);
   }

   changeViewMode(value: number) {
      this.model.viewMode = value;

      // a Date field never forces Submit on Change off
      if(value == 2 && !this.dateField) {
         this.model.submitOnChange = false;
      }

      this.viewMode.emit(value);
   }

   updateForm(): void {
      if(!this.form) {
         return;
      }

      this.form.get("min").setValue(this.model.min.value);
      this.form.get("max").setValue(this.model.max.value);
      this.form.get("minGreaterThankMax").setValue([this.model.min.value, this.model.max.value]);
   }

   private initForm(): void {
      if(!this.form) {
         return;
      }

      this.form.addControl("min", new UntypedFormControl(this.model.min.value, [
         this.minAndMaxValidator(this.model.min)
      ]));

      this.form.addControl("max", new UntypedFormControl(this.model.max.value, [
         this.minAndMaxValidator(this.model.max)
      ]));

      this.form.addControl("minGreaterThankMax", new UntypedFormControl(this.model.max.value, [
         this.minGreaterThanMaxValidator()
      ]));
   }

   private minAndMaxValidator(dateModel: DynamicValueModel): (FormControl) => ValidationErrors | null {
      return (control) => {
         if(dateModel.type === ValueTypes.EXPRESSION || dateModel.type === ValueTypes.VARIABLE) {
            return null;
         }

         if(!control.value) {
            return null;
         }

         return FormValidators.isDate()(control);
      };
   }

   private minGreaterThanMaxValidator(): (FormControl) => ValidationErrors | null {
      return (control) => {
         if(this.model.max.type === ValueTypes.EXPRESSION || this.model.max.type === ValueTypes.VARIABLE ||
            this.model.min.type === ValueTypes.EXPRESSION || this.model.min.type === ValueTypes.VARIABLE)
         {
            return null;
         }

         let minValue = this.form.get("min")?.value;
         let maxValue = this.form.get("max")?.value;

         if(!maxValue || !minValue) {
            return null;
         }

         if(new Date(minValue).getTime() < new Date(maxValue).getTime()) {
            return null;
         }

         return { minGreaterThankMax: true };
      };
   }
}
