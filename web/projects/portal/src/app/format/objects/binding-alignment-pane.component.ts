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
import { AlignmentInfo } from "../../common/data/format-info-model";
import { GuiTool } from "../../common/util/gui-tool";


@Component({
    selector: "binding-alignment-pane",
    styleUrls: ["binding-alignment-pane.component.scss", "../../widget/format/format-popup-panel.scss"],
    templateUrl: "binding-alignment-pane.component.html",
    imports: []
})
export class BindingAlignmentPane {
   // the Format panel's popup (Bug #84086): with footer on and Modern visualization on, the pane
   // renders the panel variant (card rhythm, a footer with a text Apply button in place of the
   // corner icon); every other host renders the main markup unchanged
   @Input() footer: boolean = false;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   get panel(): boolean {
      return this.footer && this.vizShell;
   }

   @Input() enableHAlign: boolean;
   @Input() enableVAlign: boolean;
   @Input() alignmentInfo: AlignmentInfo;
   @Output() onAlignmentChange: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() onApply: EventEmitter<boolean> = new EventEmitter<boolean>();

   constructor() {
   }

   changeHalign(align: string) {
      this.alignmentInfo.halign = align;
      this.onAlignmentChange.emit(true);
   }

   changeValign(align: string) {
      this.alignmentInfo.valign = align;
      this.onAlignmentChange.emit(true);
   }

   setAuto() {
      if(this.enableHAlign) {
         this.alignmentInfo.halign = null;
      }

      if(this.enableVAlign) {
         this.alignmentInfo.valign = null;
      }

      this.onAlignmentChange.emit(true);
   }
}
