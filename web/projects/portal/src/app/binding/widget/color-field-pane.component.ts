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
import {
   Component,
   EventEmitter,
   Input,
   Output,
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";

import { ColorPane } from "../../widget/color-picker/cp-color-pane.component";
import { ColorPalette } from "../../widget/color-picker/color-classes";
import { ChartPaletteService } from "../../widget/color-picker/chart-palette.service";

@Component({
    selector: "color-field-pane",
    templateUrl: "color-field-pane.component.html",
    styleUrls: ["./color-field-pane.component.scss"],
    imports: [ColorPane]
})
export class ColorFieldPane {
   @Input() selectedColor: string = "#518db9";
   @Input() clearEnabled: boolean = false;
   @Input() palette: ColorPalette;
   /** The wide chart-shelf picker (316 px, 32 x 24 cells), modern look only (Bug #83387). */
   @Input() shelf: boolean = false;
   @Output() colorChanged: EventEmitter<string> = new EventEmitter<string>();
   @Output() colorCleared: EventEmitter<string> = new EventEmitter<string>();
   @Output() dialogOpened: EventEmitter<boolean> = new EventEmitter<boolean>();

   constructor(chartPaletteService: ChartPaletteService) {
      this.palette = chartPaletteService.chartPalette;
   }

   selectColor(c: string) {
      this.selectedColor = c;
      this.colorChanged.emit(c);
   }

   clearColor(c: string) {
      this.selectedColor = c;
      this.colorCleared.emit(c);
   }
}
