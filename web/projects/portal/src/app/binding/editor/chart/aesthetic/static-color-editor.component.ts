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
import { GuiTool } from "../../../../common/util/gui-tool";
import { Component, Input, Output, EventEmitter, ViewChild } from "@angular/core";
import { ColorFieldPane } from "../../../widget/color-field-pane.component";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { NgStyle } from "@angular/common";

@Component({
    selector: "static-color-editor",
    templateUrl: "static-color-editor.component.html",
    styleUrls: ["static-color-editor.component.scss", "combined-visual-pane.scss"],
    imports: [
    FixedDropdownDirective,
    NgStyle,
    ColorFieldPane
]
})
export class StaticColorEditor {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() aggrName: string;
   @Input() color: string;
   @Input() index: number;
   @Input() isDisabled: boolean = false;
   @Input() leftGroupButton: boolean = false;
   @Input() rightGroupButton: boolean = false;
   /** The swatch is the fill alone, with no dropdown arrow (modern Colour Combined pop-up, Bug #83387). */
   @Input() noArrow: boolean = false;
   /** The nested picker is the wide chart-shelf picker (316 px, 32 x 24 cells); modern look only. */
   @Input() shelfPicker: boolean = false;
   open: boolean = false;
   @Output() colorChanged: EventEmitter<string> = new EventEmitter<string>();
   @Output() dialogOpened: EventEmitter<boolean> = new EventEmitter<boolean>();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;

   /**
    * The swatch fill and tint: the colour, or when disabled the dark shell's disabled fill (V10).
    * In light the token is undefined, so the fallback keeps the #c0c0c0 used before.
    */
   get swatchColor(): string {
      return this.isDisabled ? "var(--inet-dark-disabled-primary-bg, #c0c0c0)" : this.color;
   }

   changeColor(ncolor: string) {
      this.colorChanged.emit(ncolor);

      if(this.dropdown) {
         this.dropdown.close();
      }
   }

   // The nested dropdown can close while a dialog opened from it is open (window resize), which
   // loses the later dialogOpened(false); clear the state forwarded on every open and close.
   nestedOpenChange() {
      this.dialogOpened.emit(false);
   }

   getTooltip(index: number): string {
      return isNaN(index) ? "" : (index + 1) + "";
   }
}
