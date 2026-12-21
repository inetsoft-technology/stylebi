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

import { Component, Input, ViewChild } from "@angular/core";
import { ComboMode } from "../dynamic-combo-box/dynamic-combo-box-model";
import { DateInputField } from "./date-input-field.component";
import { MeasureInfo, TargetInfo } from "./target-info";
import { GraphTypes } from "../../common/graph-types";
import { Tool } from "../../../../../shared/util/tool";
import { DefaultPalette } from "../color-picker/default-palette";
import { AlphaDropdown } from "../format/alpha-dropdown.component";
import { ColorEditor } from "../color-picker/color-editor.component";
import { GridLineDropdown } from "../format/grid-line-dropdown.component";
import { TargetLabelPane } from "./target-label-pane.component";
import { LabelInputField } from "./label-input-field.component";
import { ValueInputField } from "./value-input-field.component";
import { FormsModule } from "@angular/forms";
import { NgClass } from "@angular/common";
import { CustomSelectOption, CustomSelectComponent } from "../custom-select/custom-select.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "line-panel",
    templateUrl: "line-panel.component.html",
    imports: [
    FormsModule,
    NgClass,
    ValueInputField,
    DateInputField,
    LabelInputField,
    TargetLabelPane,
    GridLineDropdown,
    ColorEditor,
    AlphaDropdown, CustomSelectComponent]
})
export class LinePanel {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: TargetInfo;
   @Input() availableFields: MeasureInfo[];
   @Input() variables: string[] = [];
   @Input() hideDcombox: boolean;
   @Input() vsId: string = null;
   @Input() assemblyName: string = null;
   @Input() chartType: number;
   valueType: ComboMode = ComboMode.VALUE;
   alphaInvalid: boolean = false;
   // modern look: the Value error waits until the field has been touched
   valueTouched: boolean = false;
   enableFormulaLabelLinePanel: boolean = false;
   @ViewChild("dateField") dateField: DateInputField;
   fillPalette = DefaultPalette.bgWithTransparent;

   get fieldOptions(): CustomSelectOption<MeasureInfo>[] {
      return (this.availableFields || [])
         .filter((field) => !!field && !field.groupOthers)
         .map((field) => ({
            label: field.label,
            value: field
         }));
   }

   onMeasureChange(field: MeasureInfo): void {
      this.model.measure = field;
   }

   isChartScopeEnabled() {
      return !!this.model.value && isNaN(parseFloat(this.model.value)) &&
         !(Tool.isExpr(this.model.value) || Tool.isVar(this.model.value));
   }

   // the dates of a Gantt's time axis only take a fixed date or the current date, no statistics
   isGantt(): boolean {
      return this.chartType == GraphTypes.CHART_GANTT;
   }

   isFormulaSupported(): boolean {
      return this.model.measure && !!this.model.measure.label && !this.isGantt();
   }

   isDateField(): boolean {
      return this.model.measure && this.model.measure.dateField;
   }

   isTimeField(): boolean {
      return this.model.measure && this.model.measure.timeField;
   }

   get valueError(): boolean {
      return this.valueTouched && !this.model.value;
   }

   onValueChange(nvalue: any) {
      this.model.value = nvalue;
      this.valueTouched = true;
   }

   onLabelChange(label: any) {
      this.model.label = label;
   }

   changeAlphaWarning(event) {
      this.alphaInvalid = event;
   }

   enableFromFormulaLabel(enable: boolean) {
      this.enableFormulaLabelLinePanel = enable;
   }

   isValid(): boolean {
      return !this.alphaInvalid && (this.dateField == null || this.dateField.valid);
   }

   get alphaEnabled(): boolean {
      return this.model.supportFill || this.chartType == GraphTypes.CHART_3D_BAR || this.chartType == GraphTypes.CHART_3D_BAR_STACK;
   }
}
