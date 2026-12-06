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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { LineComboBox } from "./line-combo-box.component";


@Component({
    selector: "static-line-editor",
    templateUrl: "static-line-editor.component.html",
    styleUrls: ["combined-visual-pane.scss", "shape-pane.scss"],
    imports: [LineComboBox]
})
export class StaticLineEditor {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() aggrName: string;
   @Input() line: number;
   @Output() lineChanged = new EventEmitter<number>();

   changeLine(nline: number): void {
      this.lineChanged.emit(nline);
   }
}
