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
import { TextureComboBox } from "./texture-combo-box.component";


@Component({
    selector: "static-texture-editor",
    templateUrl: "static-texture-editor.component.html",
    styleUrls: ["combined-visual-pane.scss", "shape-pane.scss"],
    imports: [TextureComboBox]
})

export class StaticTextureEditor {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() aggrName: string;
   @Input() texture: number;
   @Output() textureChanged: EventEmitter<number> = new EventEmitter<number>();

   changeTexture(ntexture: number) {
      this.textureChanged.emit(ntexture);
   }
}
