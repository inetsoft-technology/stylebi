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
import { NgTemplateOutlet } from "@angular/common";
import { CalendarAdvancedPaneModel } from "../../data/vs/calendar-advanced-pane-model";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { UntypedFormControl, UntypedFormGroup, ValidationErrors, Validators, FormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { DynamicValueModel, ValueTypes } from "../../../vsobjects/model/dynamic-value-model";

import { DynamicValueEditorComponent } from "../../../widget/date-type-editor/dynamic-value-editor.component";
import { QUICK_RANGE_IDS, quickRangeLabel } from "../../../vsobjects/objects/calendar/date-field-format";
import {
   ANCHORS, anchorLabel, labelProblem, MAX_LABEL_LENGTH, QuickRangeBoundModel,
   QuickRangeEntryModel, rangeProblem, unitLabel, unitsFor
} from "./quick-range-entry";

// the entries each dialog model was loaded with: the pane is created again on every visit of
// the tab, so they cannot be kept on the component
const loadedEntries = new WeakMap<CalendarAdvancedPaneModel, Set<string>>();

@Component({
    selector: "calendar-advanced-pane",
    templateUrl: "calendar-advanced-pane.component.html",
    imports: [
    NgTemplateOutlet,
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
   readonly anchors: string[] = ANCHORS;
   readonly maxLabelLength = MAX_LABEL_LENGTH;
   readonly anchorName = anchorLabel;
   readonly fromName = "_#(js:From)";
   readonly toName = "_#(js:To)";
   readonly unitName = unitLabel;
   readonly unitsFor = unitsFor;
   readonly monthNames: string[] = ["_#(js:January)", "_#(js:February)", "_#(js:March)",
      "_#(js:April)", "_#(js:May)", "_#(js:June)", "_#(js:July)", "_#(js:August)",
      "_#(js:September)", "_#(js:October)", "_#(js:November)", "_#(js:December)"];
   /** the Default quick range was cleared by a rename or a removal: say so */
   defaultCleared = false;
   // the list that was on before Quick ranges was switched off, so switching it on restores it
   private lastBuiltIns: string[] = null;

   ngOnInit() {
      if(this.model && !loadedEntries.has(this.model)) {
         loadedEntries.set(this.model, new Set(this.entries.map(e => JSON.stringify(e))));
      }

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
      this.validateEntries();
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

      this.validateEntries();
   }

   setBuiltIn(id: string, on: boolean) {
      const current = this.model.quickRangeBuiltIns || [];
      // the stored order is the display order
      this.model.quickRangeBuiltIns = QUICK_RANGE_IDS.filter(
         i => i === id ? on : current.includes(i));

      if(!on && this.model.defaultQuickRange === id) {
         this.model.defaultQuickRange = null;
      }

      this.validateEntries();
   }

   changeDefaultQuickRange(id: string) {
      this.model.defaultQuickRange = id || null;
      this.defaultCleared = false;
   }

   get fiscalMonth(): number {
      return this.model.fiscalYearStartMonth || 1;
   }

   get fiscalDay(): number {
      return this.model.fiscalYearStartDay || 1;
   }

   /** February ends at 28, so that the start exists every year */
   get fiscalDays(): number[] {
      return Array.from({length: this.lastFiscalDay(this.fiscalMonth)}, (_, i) => i + 1);
   }

   changeFiscalMonth(month: number) {
      this.model.fiscalYearStartMonth = month;
      this.model.fiscalYearStartDay = Math.min(this.fiscalDay, this.lastFiscalDay(month));
      this.validateEntries();
   }

   changeFiscalDay(day: number) {
      this.model.fiscalYearStartDay = day;
      this.validateEntries();
   }

   private lastFiscalDay(month: number): number {
      return month === 2 ? 28 : [4, 6, 9, 11].includes(month) ? 30 : 31;
   }

   get entries(): QuickRangeEntryModel[] {
      return this.model.quickRangeEntries || [];
   }

   /** the labels that can be picked as the Default quick range */
   get entryLabels(): string[] {
      return this.entries.filter((e, i) => !this.labelError(i)).map(e => e.label.trim());
   }

   labelError(index: number): string | null {
      return labelProblem(this.entries[index].label,
                          this.entries.slice(0, index).map(e => e.label));
   }

   rangeError(index: number): string | null {
      return rangeProblem(this.entries[index], {
         today: this.model.today,
         firstDayOfWeek: this.model.firstDayOfWeek || 0,
         fiscalMonth: this.fiscalMonth,
         fiscalDay: this.fiscalDay
      });
   }

   /**
    * Why the entries keep OK and Apply disabled, naming the first failing one, or null. A
    * stored entry that was not edited may be reversed today: it is ignored for that day only.
    */
   private entriesProblem(): string | null {
      for(let i = 0; i < this.entries.length; i++) {
         const entry = this.entries[i];
         const unchanged = !!loadedEntries.get(this.model)?.has(JSON.stringify(entry));
         const problem = this.labelError(i) || (unchanged ? null : this.rangeError(i));

         if(problem) {
            return `${entry.label.trim() || "_#(js:Label)"}: ${problem}`;
         }
      }

      return null;
   }

   addEntry() {
      this.model.quickRangeEntries = [...this.entries, {
         label: "",
         from: {anchor: "today", offset: 0, unit: "day"},
         to: {anchor: "today", offset: 0, unit: "day"}
      }];
      this.validateEntries();
   }

   removeEntry(index: number) {
      this.dropDefault(this.entries[index]);
      this.model.quickRangeEntries = this.entries.filter((e, i) => i !== index);
      this.validateEntries();
   }

   moveEntry(index: number, delta: number) {
      const list = [...this.entries];
      list.splice(index + delta, 0, ...list.splice(index, 1));
      this.model.quickRangeEntries = list;
      this.validateEntries();
   }

   changeLabel(entry: QuickRangeEntryModel, label: string) {
      this.dropDefault(entry);
      entry.label = label;
      this.validateEntries();
   }

   // a renamed or removed entry is no longer the Default quick range
   private dropDefault(entry: QuickRangeEntryModel) {
      // the default is the first entry with its label, another one may be typing through it
      const owner = this.entries.find(
         e => (e.label || "").trim() === this.model.defaultQuickRange);

      if(this.model.defaultQuickRange && owner === entry) {
         this.model.defaultQuickRange = null;
         this.defaultCleared = true;
      }
   }

   isFixed(bound: QuickRangeBoundModel): boolean {
      return !bound.anchor;
   }

   changeBoundType(entry: QuickRangeEntryModel, end: "from" | "to", fixed: boolean) {
      entry[end] = fixed ? {date: this.model.today} : {anchor: "today", offset: 0, unit: "day"};
      this.validateEntries();
   }

   changeAnchor(bound: QuickRangeBoundModel, anchor: string) {
      bound.anchor = anchor;

      if(!unitsFor(anchor).includes(bound.unit)) {
         bound.unit = "day";
      }

      this.validateEntries();
   }

   changeOffset(bound: QuickRangeBoundModel, offset: number) {
      // a number input reports nothing while "-" is being typed: writing 0 here would replace
      // what is typed and lose the sign
      if(offset == null || isNaN(offset)) {
         return;
      }

      bound.offset = Math.trunc(offset);
      this.validateEntries();
   }

   /** an offset left empty shows the value it still has */
   restoreOffset(input: HTMLInputElement, bound: QuickRangeBoundModel) {
      if(input.value === "") {
         input.value = String(bound.offset ?? 0);
      }
   }

   changeBound(bound: QuickRangeBoundModel, key: "unit" | "date", value: string) {
      bound[key] = value;
      this.validateEntries();
   }

   /** a bad entry disables OK and Apply while the entry editor is shown */
   validateEntries() {
      this.form?.get("quickRangeEntries")?.updateValueAndValidity();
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
      this.validateEntries();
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

      this.form.addControl("quickRangeEntries", new UntypedFormControl(null, [
         () => {
            const problem = this.quickRangeControlsVisible ? this.entriesProblem() : null;
            return problem ? {quickRangeEntries: problem} : null;
         }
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
