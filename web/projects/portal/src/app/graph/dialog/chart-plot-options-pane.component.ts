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
import { ChartPlotOptionsPaneModel } from "../model/dialog/chart-plot-options-pane-model";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { AlphaDropdown } from "../../widget/format/alpha-dropdown.component";
import { ColorDropdown } from "../../widget/color-picker/color-dropdown.component";
import { CustomSelectOption, CustomSelectComponent } from "../../widget/custom-select/custom-select.component";

import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { GuiTool } from "../../common/util/gui-tool";
@Component({
    selector: "chart-plot-options-pane",
    templateUrl: "chart-plot-options-pane.component.html",
    styleUrls: ["chart-plot-options-pane.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, ColorDropdown, AlphaDropdown, CustomSelectComponent, NumberStepperComponent]
})

export class ChartPlotOptionsPaneComponent implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: ChartPlotOptionsPaneModel;
   @Input() form: UntypedFormGroup;
   alphaInvalid: boolean = false;
   contourEdgeAlphaInvalid: boolean = false;
   readonly treeLayoutOptions: CustomSelectOption<string>[] = [
      { value: "AUTO", label: "_#(Auto)" },
      { value: "TOP_BOTTOM", label: "_#(Top to Bottom)" },
      { value: "BOTTOM_TOP", label: "_#(Bottom to Top)" },
      { value: "LEFT_RIGHT", label: "_#(Left to Right)" },
      { value: "RIGHT_LEFT", label: "_#(Right to Left)" }
   ];

   ngOnInit() {
      this.initForm();
   }

   get webMapStyleOptions(): CustomSelectOption<string>[] {
      return (this.model?.mapboxStyles ?? []).map((style) => ({
         value: style.id,
         label: style.name
      }));
   }

   initForm() {
      const rules: any = {};

      if(this.model.bandingXVisible) {
         this.form.addControl("bandingXSize", new UntypedFormControl(
            {value: this.model.bandingXSize, disabled: !this.model.hasXDimension},
            [FormValidators.positiveNonZeroIntegerInRange, FormValidators.isInteger()]
         ));
      }

      if(this.model.bandingYVisible) {
         this.form.addControl("bandingYSize", new UntypedFormControl(
            {value: this.model.bandingYSize, disabled: !this.model.hasYDimension},
            [FormValidators.positiveNonZeroIntegerInRange, FormValidators.isInteger()]
         ));
      }

      if(this.model.contourEnabled) {
         this.form.addControl("contourLevels" , new UntypedFormControl(
            this.model.contourLevels,
            [FormValidators.positiveNonZeroIntegerInRange, FormValidators.isInteger()]
         ));

         this.form.addControl("contourBandwidth" , new UntypedFormControl(
            this.model.contourBandwidth,
            [FormValidators.positiveNonZeroIntegerInRange, FormValidators.isInteger()]
         ));

         this.form.addControl("contourCellSize" , new UntypedFormControl(
            this.model.contourCellSize,
            [FormValidators.positiveNonZeroIntegerInRange, FormValidators.isInteger()]
         ));
      }

      if(this.model.bandingYVisible) {
         this.form.get("bandingYSize").valueChanges.subscribe((v) => {
            this.model.bandingYSize = v;
         });
      }

      if(this.model.bandingXVisible) {
         this.form.get("bandingXSize").valueChanges.subscribe((v) => {
            this.model.bandingXSize = v;
         });
      }

      if(this.model.wordCloud) {
         this.form.addControl("fontScale" , new UntypedFormControl(
            this.model.wordCloudFontScale,
            [control => !(control.value >= 1 && control.value <= 5)
             ? { multiplierRange: true} : null,
             FormValidators.isFloat()]
         ));
      }

      if(this.model.explodedPieVisible) {
         this.form.addControl("pieRatio" , new UntypedFormControl(
            this.model.pieRatio,
            [control => control.value != null && !(control.value >= 0.1 && control.value <= 1)
             ? { pieRatioRange: true} : null,
             FormValidators.isFloat()]
         ));
      }

      if(this.model.barCornerRadiusVisible) {
         this.form.addControl("barCornerRadius", new UntypedFormControl(
            this.model.barCornerRadius,
            [control => control.value != null && !(control.value >= 0 && control.value <= 0.5)
             ? { barCornerRadiusRange: true } : null,
             FormValidators.isFloat()]
         ));
      }

      if(this.model.nodeCornerRadiusVisible) {
         this.form.addControl("nodeCornerRadius", new UntypedFormControl(
            this.model.nodeCornerRadius,
            [control => control.value != null && !(control.value >= 0 && control.value <= 0.5)
             ? { nodeCornerRadiusRange: true } : null,
             FormValidators.isFloat()]
         ));
      }
   }
}
