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
import { UntypedFormGroup, FormsModule } from "@angular/forms";
import { ColorMap } from "../../../common/data/color-map";
import { CategoricalColorModel } from "../../../common/data/visual-frame-model";
import { AestheticInfo } from "../../data/chart/aesthetic-info";
import { ColorMappingDialogModel } from "../../data/chart/color-mapping-dialog-model";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../../common/util/component-tool";
import { ValueLabelModel } from "../../data/value-label-model";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { ChartPaletteService } from "../../../widget/color-picker/chart-palette.service";
import { ColorPalette } from "../../../widget/color-picker/color-classes";
import { NgStyle } from "@angular/common";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { BlockMouseDirective } from "../../../widget/mouse-event/block-mouse.directive";
import { CustomSelectOption, CustomSelectComponent } from "../../../widget/custom-select/custom-select.component";
import { GuiTool } from "../../../common/util/gui-tool";

@Component({
    selector: "color-mapping-dialog",
    templateUrl: "color-mapping-dialog.component.html",
    styleUrls: ["color-mapping-dialog.component.scss"],
    imports: [BlockMouseDirective, ModalHeaderComponent, FormsModule, NgStyle, ColorEditor, CustomSelectComponent]
})
export class ColorMappingDialog implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: ColorMappingDialogModel;
   @Input() field: AestheticInfo;
   controller: string = "../api/composer/vs/color-mapping-dialog-model";
   form: UntypedFormGroup;
   @Output() onCommit: EventEmitter<ColorMap[]> = new EventEmitter<ColorMap[]>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   dimensionData: ValueLabelModel[] = [];
   _truncatedDimensionData: ValueLabelModel[];
   private _currentColorMaps: ColorMap[] = [];
   palette: ColorPalette;

   constructor(private modalService: NgbModal, chartPaletteService: ChartPaletteService) {
      this.palette = chartPaletteService.chartPalette;
   }

   get truncatedDimensionData(): ValueLabelModel[] {
      if(!this.dimensionData) {
         return [];
      }

      if(!!this._truncatedDimensionData) {
         return this._truncatedDimensionData;
      }

      this._truncatedDimensionData =
         this.dimensionData.length > 5000 ? this.dimensionData.slice(0, 5000) : this.dimensionData;
      return this._truncatedDimensionData;
   }

   get currentColorMaps(): ColorMap[] {
     return this._currentColorMaps;
   }

   set currentColorMaps(colorMaps: ColorMap[]) {
     this._currentColorMaps = colorMaps;
   }

   get dimensionSelectOptions(): CustomSelectOption<any>[] {
      return (this.truncatedDimensionData || []).map((data) => ({
         value: data.value,
         label: data.label
      }));
   }

   ngOnInit(): void {
      const sourceMaps = (this.model.useGlobal ? this.model.globalModel : this.model).colorMaps;
      this._currentColorMaps = sourceMaps.map(m => ({ ...m }));

      this.updateDimensionLabels();

      if(!!this.model.browseDataErrorMsg) {
         ComponentTool.showMessageDialog(this.modalService, "Info", this.model.browseDataErrorMsg,
            {"ok": "_#(js:OK)"}, {backdrop: false })
          .then(() => {}, () => {});
      }

      if(this._currentColorMaps.length == 0) {
         this.addRow();
      }
   }

   close(): void {
      // Cancel and the header X must not emit onCommit: ComponentTool.showDialog treats any
      // onCommit as OK and drops the following onCancel. The dialog edits copies, so there is
      // nothing to restore (Bug #78706).
      this.onCancel.emit("cancel");
   }

   ok() {
      let npalette: CategoricalColorModel = new CategoricalColorModel();
      npalette.dateFormat = this.field.dataInfo["dateLevel"];
      let maps: ColorMap[] = new Array<ColorMap>();
      let optionIndexMap = {};

      this.currentColorMaps.forEach((map0: ColorMap) => {
         if(!!map0.color) {
            const clonedMap = { ...map0 };

            if(optionIndexMap[clonedMap.option] >= 0) {
               maps[optionIndexMap[clonedMap.option]] = clonedMap;
            }
            else {
               maps.push(clonedMap);
               optionIndexMap[clonedMap.option] = maps.length - 1;
            }
         }
      });
      npalette.colorMaps = maps;
      const target = this.model.useGlobal ? this.model.globalModel : this.model;
      target.colorMaps = maps;
      this.onCommit.emit(maps);
   }

   addRow(): void {
      let option =  this.model.dimensionData && this.model.dimensionData.length > 0 ?
         this.model.dimensionData[0].value : null;
      let colormap: ColorMap = {option: option, color: null};
      this.currentColorMaps.push(colormap);
   }

   deleteRow(index: number): void {
      this.currentColorMaps.splice(index, 1);
   }

   reset(): void {
      this.currentColorMaps = [];
      this.addRow();
   }

   toggleGlobal(): void {
      this.model.useGlobal = !this.model.useGlobal;
      // this.currentColorMaps = this.currentColorMaps;
      this.updateDimensionLabels();
   }

   onManualInputToggle(colorMap: ColorMap, checked: boolean): void {
      if(checked && !colorMap.manualInput) {
         const found = this.dimensionData.find(d => d.value === colorMap.option);

         if(found && found.label !== found.value) {
            colorMap.option = found.label;
         }
      }
      else if(!checked && colorMap.manualInput) {
         // reverse-map the label back to its raw value; only expected to match when the
         // option was set programmatically by the toggle-on branch above
         const found = this.dimensionData.find(d => d.label === colorMap.option);

         if(found) {
            colorMap.option = found.value;
         }
      }

      colorMap.manualInput = checked;
   }

   isValid(): boolean {
      return this.model.colorMaps.some(f => !f.option);
   }

   /**
    * Show labels for dimension values that may not exist in the data set anymore but have already
    * had a color assigned.
    */
   private updateDimensionLabels() {
      let dateLevel = this.field.dataInfo["dateLevel"];

      // if it's a date range then check against the label in case it's from an older version
      // where Sun would be set as option instead of 1
      if(dateLevel != 0) {
         this.currentColorMaps = this.currentColorMaps.map((map) => {
            if(map.manualInput) {
               return map;
            }

            let found = this.model.dimensionData.find((valLabel) => valLabel.label == map.option);

            if(found) {
               map.option = found.value;
            }

            return map;
         });
      }

      // use text input to enter value if value list is not available
      if(this.model.dimensionData.length > 0) {
         const manualOptions: ValueLabelModel[] = [];

         this.currentColorMaps.forEach(map => {
            const exists = this.model.dimensionData.find(
               valLabel => valLabel.value === map.option
            );

            if (exists) {
               map.manualInput = false;
            } else {
               map.manualInput = true;
               manualOptions.push({
                  value: map.option,
                  label: map.option
               });
            }
         });

         this.dimensionData = [
            ...this.model.dimensionData,
            ...manualOptions
         ];
      }
      else {
         this.dimensionData = [];
      }
   }
}
