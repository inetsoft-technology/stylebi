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
import { Component, Output, EventEmitter } from "@angular/core";
import { AbstractCombinedPane } from "./abstract-combined-pane";
import { StaticColorEditor } from "./static-color-editor.component";


@Component({
    selector: "combined-color-pane",
    templateUrl: "combined-color-pane.component.html",
    styleUrls: ["combined-visual-pane.scss", "combined-color-pane.component.scss"],
    imports: [StaticColorEditor]
})
export class CombinedColorPane extends AbstractCombinedPane {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Output() colorChanged: EventEmitter<string> = new EventEmitter<string>();
   @Output() openDialog: EventEmitter<boolean> = new EventEmitter<boolean>();

   changeColor(ncolor: string, idx: number) {
      if(this.frameInfos) {
         this.frameInfos[idx].frame.color = ncolor;
         this.colorChanged.emit(ncolor);
      }
   }

   reset() {
      for(const info of this.frameInfos) {
         info.frame.changed = false;
         info.frame.color = info.frame.cssColor || info.frame.defaultColor;
      }
   }
}
