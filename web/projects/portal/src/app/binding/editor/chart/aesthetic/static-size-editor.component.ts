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
import { SizeFrameModel, StaticSizeModel } from "../../../../common/data/visual-frame-model";
import { SizeCell } from "./size-cell.component";
import { StaticSizePane } from "./static-size-pane.component";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";

@Component({
    selector: "static-size-editor",
    templateUrl: "static-size-editor.component.html",
    styleUrls: ["size-pane.scss"],
    imports: [SizeCell, FixedDropdownDirective, StaticSizePane]
})
export class StaticSizeEditor {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() aggrName: string;
   @Input() sframe: SizeFrameModel;
   @Output() sizeChanged: EventEmitter<any> = new EventEmitter<any>();
   open: boolean = false;

   // a static frame shows its size (or "Auto"); a null or other frame shows the linear icon
   get isStatic(): boolean {
      return !!this.sframe && !!this.sframe.clazz &&
         this.sframe.clazz.indexOf("StaticSizeModel") != -1;
   }

   get sizeLabel(): string {
      const frame = <StaticSizeModel> this.sframe;
      return frame.changed ? frame.size + "" : "_#(js:Auto)";
   }

   get ariaLabel(): string {
      return this.isStatic ? "_#(js:Size): " + this.sizeLabel : "_#(js:Size)";
   }
}
