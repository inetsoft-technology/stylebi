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
import { Component, ElementRef, EventEmitter, Input, Output } from "@angular/core";
import { VSObjectFormatInfoModel } from "../../common/data/vs-object-format-info-model";
import { VSObjectModel } from "../model/vs-object-model";
import { VSFormatsPane } from "../format/vs-formats-pane.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "viewer-format-pane",
    templateUrl: "viewer-format-pane.component.html",
    styleUrls: ["viewer-format-pane.component.scss"],
    imports: [VSFormatsPane]
})
export class ViewerFormatPane {
   @Input() vsId: string;
   @Input() currentFormat: VSObjectFormatInfoModel;
   @Input() focusedAssemblies: VSObjectModel[] = [];
   @Input() variableValues: string[] = [];
   @Output() onFormatPaneClosed = new EventEmitter();
   @Output() onUpdateData = new EventEmitter<string>();

   // the modern shell moves the close button into the panel's own header (vs-formats-pane)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   closeFormatPane() {
      this.onFormatPaneClosed.emit();
   }

   updateFormat(model: any) {
      if(model) {
         this.onUpdateData.emit("updateFormat");
      }
      else {
         this.onUpdateData.emit("reset");
      }
   }
}
