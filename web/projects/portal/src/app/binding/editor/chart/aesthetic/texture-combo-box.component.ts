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
import { Component, Input, OnChanges, Output, EventEmitter, SimpleChanges } from "@angular/core";
import { StaticTexturePane } from "./static-texture-pane.component";
import { TextureItem } from "./texture-item.component";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";

@Component({
    selector: "texture-combo-box",
    templateUrl: "texture-combo-box.component.html",
    styleUrls: ["texture-combo-box.component.scss"],
    imports: [FixedDropdownDirective, TextureItem, StaticTexturePane]
})
export class TextureComboBox implements OnChanges {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() texture: number;
   @Input() index: number;
   /** The aggregate name of a Combined row; names the slot when there is no number. */
   @Input() aggrName: string;
   @Output() textureChanged = new EventEmitter<number>();
   open: boolean = false;
   titleLabel: string = "";

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["index"]) {
         this.titleLabel = this.getTitle();
      }
   }

   changeTexture(ntexture: number): void {
      this.textureChanged.emit(ntexture);
   }

   /** "Texture 2" in a Categorical pop-up, "Texture Sum(Revenue)" in a Combined one. */
   get ariaLabel(): string {
      if(this.aggrName) {
         return "_#(Texture) " + this.aggrName;
      }

      return this.index != null ? "_#(Texture) " + (this.index + 1) : "_#(Texture)";
   }

   getTitle(): string {
      if(this.index != null) {
         return this.index + 1 + "";
      }

      return "";
   }
}
