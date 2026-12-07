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
import { Component, Input, OnChanges, Output, EventEmitter, SimpleChanges, ViewChild } from "@angular/core";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { StaticShapePane } from "./static-shape-pane.component";
import { ShapeItem } from "./shape-item.component";

@Component({
    selector: "shape-combo-box",
    templateUrl: "shape-combo-box.component.html",
    styleUrls: ["visual-combo-box-trigger.scss", "shape-combo-box.component.scss"],

    imports: [ShapeItem, FixedDropdownDirective, StaticShapePane]
})
export class ShapeComboBox implements OnChanges {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() shapeStr: string;
   @Input() index: number;
   /** The aggregate name of a Combined row; names the slot when there is no number. */
   @Input() aggrName: string;
   @Output() shapeChanged: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   open: boolean = false;
   titleLabel: string = "";

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["index"]) {
         this.titleLabel = this.getTitle();
      }
   }

   changeShape(nshape: string) {
      this.shapeChanged.emit(nshape);

      if(this.dropdown) {
         this.dropdown.close();
      }
   }

   /** "Shape 2" in a Categorical pop-up, "Shape Sum(Revenue)" in a Combined one. */
   get ariaLabel(): string {
      if(this.aggrName) {
         return "_#(Shape) " + this.aggrName;
      }

      return this.index != null ? "_#(Shape) " + (this.index + 1) : "_#(Shape)";
   }

   getTitle() {
      if(this.index != null) {
         return this.index + 1 + "";
      }

      return "";
   }
}
