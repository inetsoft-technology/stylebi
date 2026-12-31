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
import { Component, Input, Output, EventEmitter } from "@angular/core";
import { ColorMode } from "./color-mode.enum";
import { ColorPalette } from "./color-classes";
import { DefaultPalette } from "./default-palette";
import { GradientColor } from "../../common/data/base-format-model";
import { GradientColorPicker } from "./gradient-color-picker.component";
import { ColorPicker } from "./color-picker.component";
import { FormsModule } from "@angular/forms";

import { BlockMouseDirective } from "../mouse-event/block-mouse.directive";

@Component({
    selector: "color-editor",
    templateUrl: "color-editor.component.html",
    styleUrls: ["color-editor.component.scss"],
    imports: [BlockMouseDirective, FormsModule, ColorPicker, GradientColorPicker]
})
export class ColorEditor {
   ColorMode = ColorMode;
   @Input() color: string = undefined;
   @Input() enabled: boolean = true;
   @Input() gradientModel: GradientColor;
   @Input() gradient: boolean = false;
   @Input() mode: ColorMode = ColorMode.BUTTON;
   @Input() palette: ColorPalette = DefaultPalette.picker;
   @Input() label: string = null;
   @Input() isTableStyle: boolean = false;
   // opt-in, forwarded to the color picker (see ColorDropdown)
   @Input() popupAnchor: Element = null;
   @Input() framed: boolean = false;
   // opt-in: the popup takes the focus as it opens
   @Input() focusOnOpen: boolean = false;
   @Output() colorChange: EventEmitter<string> = new EventEmitter<string>();
   private firstChange: boolean = true;

   changeColor(color: string): void {
      this.color = color;
      this.colorChange.emit(color);
   }

   changeGradientColor(value: GradientColor) {
      this.gradientModel.direction = value.direction;
      this.gradientModel.colors =  value.colors;
   }
}
