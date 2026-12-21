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
import { Component, Input, ViewChild, OnInit } from "@angular/core";
import { FillPropPaneModel } from "../../data/vs/fill-prop-pane-model";
import { ComboMode } from "../../../widget/dynamic-combo-box/dynamic-combo-box-model";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { DefaultPalette } from "../../../widget/color-picker/default-palette";
import { VSShape } from "../../../vsobjects/objects/shape/vs-shape";
import { Tool } from "../../../../../../shared/util/tool";
import { NgIf } from "@angular/common";
import { AlphaDropdown } from "../../../widget/format/alpha-dropdown.component";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { FormsModule } from "@angular/forms";
import { GuiTool } from "../../../common/util/gui-tool";

@Component({
    selector: "fill-prop-pane",
    templateUrl: "fill-prop-pane.component.html",
    imports: [
        DynamicComboBox,
        FormsModule,
        ColorEditor,
        AlphaDropdown,
        NgIf,
    ]
})
export class FillPropPane implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: FillPropPaneModel;
   @Input() variables: string[];
   @Input() vsId: string = null;
   @Input() assemblyName: string = null;
   alphaInvalid: boolean = false;
   fillColors = DefaultPalette.bgWithTransparent;
   @ViewChild("colorType") colorType: DynamicComboBox;

   ngOnInit() {
      if(!this.model.gradientColor) {
         this.model.gradientColor = {
            direction: "linear",
            colors: [],
            angle: VSShape.GRADIENTCOLOR_DEFAULT_ANGLE,
            apply: false
         };
      }
   }

   fixColor(type: ComboMode): void {
      if(type == ComboMode.VALUE) {
         this.model.color = "Static";

         if(!this.model.colorValue) {
            this.model.colorValue = "#ffffff";
         }
      }
      else {
         this.model.gradientColor.apply = false;
      }
   }

   colorChange(clr: string): void {
      this.model.color = clr;
   }

   changeAlphaWarning(event){
      this.alphaInvalid = event;
   }

   get gradientEnabled(): boolean {
      return !Tool.isDynamic(this.model.color);
   }
}
