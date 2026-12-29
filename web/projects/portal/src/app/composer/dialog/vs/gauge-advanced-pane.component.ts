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
import { Component, Input, OnChanges, SimpleChanges } from "@angular/core";
import { DefaultPalette } from "../../../widget/color-picker/default-palette";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { FontPane } from "../../../widget/font-pane/font-pane.component";
import { DropdownView } from "../../../widget/dropdown-view/dropdown-view.component";
import { FontInfo } from "../../../common/data/format-info-model";
import { ValueMode } from "../../../widget/dynamic-combo-box/dynamic-combo-box-model";
import { GaugeAdvancedPaneModel } from "../../data/vs/gauge-advanced-pane-model";
import { FormsModule } from "@angular/forms";
import { RangePane } from "./range-pane.component";

@Component({
    selector: "gauge-advanced-pane",
    templateUrl: "gauge-advanced-pane.component.html",
    imports: [RangePane, FormsModule, ColorEditor, DropdownView, FontPane]
})
export class GaugeAdvancedPane implements OnChanges {
   @Input() model: GaugeAdvancedPaneModel;
   @Input() variableValues: string[];
   @Input() vsId: string = null;
   @Input() assemblyName: string = null;
   @Input() targetSupported: boolean;
   @Input() gradientSupported: boolean;
   @Input() numRangesToDisplay: number;
   /** True for the modern faces, which have an end marker. */
   @Input() markerSupported: boolean = false;
   /** True for the modern faces that draw a range indicator separate from the value. */
   @Input() rangeBandSupported: boolean = false;
   /** True for the modern faces, whose target line colour can be set. */
   @Input() targetColorSupported: boolean = false;
   /** True for the modern faces, which have a caption. */
   @Input() captionSupported: boolean = false;
   readonly mode = ValueMode.NUMBER;
   palette = DefaultPalette.bgWithTransparent;
   /** The caption font as the shared font picker edits it. */
   captionFont: FontInfo = new FontInfo();

   ngOnChanges(changes: SimpleChanges): void {
      if(changes.model && this.model) {
         this.captionFont = {
            fontFamily: this.model.captionFontFamily || "Default",
            fontSize: (this.model.captionFontSize || 11) + "",
            fontWeight: this.model.captionBold ? "bold" : "normal",
            fontStyle: this.model.captionItalic ? "italic" : "normal",
            fontUnderline: "normal",
            fontStrikethrough: "normal"
         };
      }
   }

   /** The picker changed the font: copy it back to the dialog model. */
   captionFontChanged(): void {
      const size = Math.round(+this.captionFont.fontSize);
      this.model.captionFontFamily = this.captionFont.fontFamily || "Default";
      // an untouched size stays "face default" (0): the picker shows 11 only as a placeholder
      this.model.captionFontSize = size > 0 && !(this.model.captionFontSize === 0 && size === 11) ?
         size : 0;
      this.model.captionBold = this.captionFont.fontWeight === "bold";
      this.model.captionItalic = this.captionFont.fontStyle === "italic";
   }

   get captionFontLabel(): string {
      const font = this.captionFont;
      let label = (font.fontFamily || "Default") + "-" + font.fontSize;

      if(font.fontWeight === "bold") {
         label += "-bold";
      }

      if(font.fontStyle === "italic") {
         label += "-italic";
      }

      return label;
   }
}
