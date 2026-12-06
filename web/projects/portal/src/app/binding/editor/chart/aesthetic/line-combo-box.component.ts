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
import { Component, Input, Output, EventEmitter } from "@angular/core";
import { StaticLinePane } from "./static-line-pane.component";
import { LineItem } from "./line-item.component";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";

@Component({
    selector: "line-combo-box",
    templateUrl: "line-combo-box.component.html",
    styleUrls: ["visual-combo-box-trigger.scss", "shape-pane.scss"],

    imports: [FixedDropdownDirective, LineItem, StaticLinePane]
})
export class LineComboBox {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() index: number;
   /** The aggregate name of a Combined row; names the slot when there is no number. */
   @Input() aggrName: string;
   @Input() line: number;
   @Output() lineChanged: EventEmitter<number> = new EventEmitter<number>();
   open: boolean = false;

   changeLine(nline: number) {
      this.lineChanged.emit(nline);
   }

   /** "Line 2" in a Categorical pop-up, "Line Sum(Revenue)" in a Combined one. */
   get ariaLabel(): string {
      if(this.aggrName) {
         return "_#(Line) " + this.aggrName;
      }

      return isNaN(Number(this.index)) || this.index == null ? "_#(Line)" :
         "_#(Line) " + (this.index + 1);
   }

   getTooltip(): string {
      return isNaN(Number(this.index)) ? "" : (this.index + 1) + "";
   }
}
