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
import { Component, Input, OnInit, OnDestroy, ViewChild, TemplateRef } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { Subscription } from "rxjs";
import { ValueMode } from "../../widget/dynamic-combo-box/dynamic-combo-box-model";
import { LegendFormatGeneralPaneModel } from "../model/dialog/legend-format-general-pane-model";
import { StyleConstants } from "../../common/util/style-constants";
import { LineStyle } from "../../common/data/line-style";
import { UIContextService } from "../../common/services/ui-context.service";
import { ColorEditor } from "../../widget/color-picker/color-editor.component";
import { StyleDropdown } from "../../widget/format/style-dropdown.component";
import { NgClass } from "@angular/common";
import { DynamicComboBox } from "../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { CustomSelectOption, CustomSelectComponent } from "../../widget/custom-select/custom-select.component";
import {
   getLegendSymbolShape,
   LegendSymbolShape,
   legendSymbolShapeOptions,
   setLegendSymbolShape
} from "./legend-symbol-shape";
import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
import { GuiTool } from "../../common/util/gui-tool";
@Component({
    selector: "legend-format-general-pane",
    templateUrl: "legend-format-general-pane.component.html",
    imports: [
    FormsModule,
    ReactiveFormsModule,
    DynamicComboBox,
    StyleDropdown,
    ColorEditor,
    NgClass, CustomSelectComponent, NumberStepperComponent]
})
export class LegendFormatGeneralPane implements OnInit, OnDestroy {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   public mode: ValueMode = ValueMode.TEXT;
   @Input() variableValues: string[] = [];
   @Input() model: LegendFormatGeneralPaneModel;
   @Input() form: UntypedFormGroup;
   @Input() vsId: string = null;
   showGapFollowDefault: boolean;
   showPaddingFollowDefault: boolean;
   @Input() assemblyName: string = null;
   /** The legend this pane edits, by the index the event and the region tools address. */
   @Input() legendIndex: number = -1;
   private symbolSizeSubscription: Subscription;

   constructor(private modalService: NgbModal,
               private uiContextService: UIContextService)
   {
   }

   /** No assembly means no pairing, so a missing legend never produces a name the server refuses. */
   get pairingAssembly(): string {
      return Number.isInteger(this.legendIndex) && this.legendIndex >= 0 ? this.assemblyName : null;
   }

   get borderStyle(): string {
      let borderStyle: number = this.model.style;
      let styleStr: string = LineStyle.NONE;

      if(borderStyle == StyleConstants.THIN_THIN_LINE) {
         styleStr = LineStyle.THIN_THIN_LINE;
      }
      else if(borderStyle == StyleConstants.ULTRA_THIN_LINE) {
         styleStr = LineStyle.ULTRA_THIN_LINE;
      }
      else if(borderStyle == StyleConstants.THIN_LINE) {
         styleStr = LineStyle.THIN_LINE;
      }
      else if(borderStyle == StyleConstants.MEDIUM_LINE) {
         styleStr = LineStyle.MEDIUM_LINE;
      }
      else if(borderStyle == StyleConstants.THICK_LINE) {
         styleStr = LineStyle.THICK_LINE;
      }
      else if(borderStyle == StyleConstants.DOUBLE_LINE) {
         styleStr = LineStyle.DOUBLE_LINE;
      }
      else if(borderStyle == StyleConstants.DOT_LINE) {
         styleStr = LineStyle.DOT_LINE;
      }
      else if(borderStyle == StyleConstants.DASH_LINE) {
         styleStr = LineStyle.DASH_LINE;
      }
      else if(borderStyle == StyleConstants.MEDIUM_DASH) {
         styleStr = LineStyle.MEDIUM_DASH;
      }
      else if(borderStyle == StyleConstants.LARGE_DASH) {
         styleStr = LineStyle.LARGE_DASH;
      }

      return styleStr;
   }

   set borderStyle(styleStr: string) {
      let borderStyle: number = StyleConstants.NONE;

      if(styleStr == LineStyle.THIN_THIN_LINE) {
         borderStyle = StyleConstants.THIN_THIN_LINE;
      }
      else if(styleStr == LineStyle.ULTRA_THIN_LINE) {
         borderStyle = StyleConstants.ULTRA_THIN_LINE;
      }
      else if(styleStr == LineStyle.THIN_LINE) {
         borderStyle = StyleConstants.THIN_LINE;
      }
      else if(styleStr == LineStyle.MEDIUM_LINE) {
         borderStyle = StyleConstants.MEDIUM_LINE;
      }
      else if(styleStr == LineStyle.THICK_LINE) {
         borderStyle = StyleConstants.THICK_LINE;
      }
      else if(styleStr == LineStyle.DOUBLE_LINE) {
         borderStyle = StyleConstants.DOUBLE_LINE;
      }
      else if(styleStr == LineStyle.DOT_LINE) {
         borderStyle = StyleConstants.DOT_LINE;
      }
      else if(styleStr == LineStyle.DASH_LINE) {
         borderStyle = StyleConstants.DASH_LINE;
      }
      else if(styleStr == LineStyle.MEDIUM_DASH) {
         borderStyle = StyleConstants.MEDIUM_DASH;
      }
      else if(styleStr == LineStyle.LARGE_DASH) {
         borderStyle = StyleConstants.LARGE_DASH;
      }

      this.model.style = borderStyle;
   }

   positionChoices: string[] = ["Top", "Bottom", "Right", "Left", "In Place"];
   positionLabels: string[] = ["_#(js:Top)", "_#(js:Bottom)", "_#(js:Right)",
                               "_#(js:Left)", "_#(js:In Place)"];
   get positionSelectOptions(): CustomSelectOption<string>[] {
      return this.positionChoices.map((position, index) => ({
         label: this.positionLabels[index],
         value: position
      }));
   }

   alignmentChoices: string[] = ["Start", "Center", "End"];
   alignmentLabels: string[] = ["_#(js:Start)", "_#(js:Center)", "_#(js:End)"];
   get alignmentSelectOptions(): CustomSelectOption<string>[] {
      return this.alignmentChoices.map((alignment, index) => ({
         label: this.alignmentLabels[index],
         value: alignment
      }));
   }

   get alignmentVisible(): boolean {
      // a legend on an edge aligns against the plot, left to right for a top or bottom row and
      // top to bottom for a left or right column; an in-place legend has its own position
      return this.model.alignment != null &&
         ["Top", "Bottom", "Left", "Right"].includes(this.model.position);
   }

   get symbolShapeOptions(): CustomSelectOption<LegendSymbolShape>[] {
      return legendSymbolShapeOptions(this.model.symbolDotVisible);
   }

   get symbolShape(): LegendSymbolShape {
      return getLegendSymbolShape(this.model);
   }

   set symbolShape(shape: LegendSymbolShape) {
      setLegendSymbolShape(this.model, shape);
   }

   initForm(): void {
      this.form.addControl("symbolSize", new UntypedFormControl(this.model.symbolSize, [
         Validators.min(6),
         Validators.max(50)
      ]));
      this.symbolSizeSubscription = this.form.controls["symbolSize"].valueChanges
         .subscribe(value => this.model.symbolSize = value);
   }

   ngOnInit(): void {
      this.initForm();
      this.showGapFollowDefault = this.model.gapFollowsDefault != null;
      this.showPaddingFollowDefault = this.model.padding?.followsDefault != null;
   }

   ngOnDestroy(): void {
      if(this.symbolSizeSubscription) {
         this.symbolSizeSubscription.unsubscribe();
      }
   }

   onValueChange(value: string) {
      this.model.title = value;
   }

   gapFollowDefaultChanged(follows: boolean): void {
      this.model.gapFollowsDefault = follows;
   }

   paddingFollowDefaultChanged(follows: boolean): void {
      this.model.padding.followsDefault = follows;
   }
}
