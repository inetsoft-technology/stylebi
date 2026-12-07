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
import { Component, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { StaticTextureModel } from "../../../../common/data/visual-frame-model";
import * as Visual from "../../../../common/data/visual-frame-model";
import { FormsModule } from "@angular/forms";
@Component({
    selector: "linear-texture-pane",
    templateUrl: "linear-texture-pane.component.html",
    styleUrls: ["shape-pane.scss", "linear-shape-pane.component.scss", "linear-texture-pane.component.scss"],
    imports: [FormsModule]
})

export class LinearTexturePane implements OnInit {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() frameModel: Visual.TextureFrameModel;
   /** Modern look: the footer's Apply; the choice is confirmed and the pop-up may close. */
   @Output() apply: EventEmitter<any> = new EventEmitter<any>();
   // the choice as it was when the pop-up opened, which Reset to Default restores (Bug #83387)
   private initialClazz: string;
   leftTiltModel: Visual.LeftTiltTextureModel;
   rightTiltModel: Visual.RightTiltTextureModel;
   gridModel: Visual.GridTextureModel;
   orientationModel: Visual.OrientationTextureModel;

   constructor() {
      this.initOption();
   }

   ngOnInit(): void {
      this.initialClazz = this.frameModel?.clazz;
   }

   /** The choice differs from the one at open. */
   get changed(): boolean {
      return !!this.frameModel && this.frameModel.clazz != this.initialClazz;
   }

   reset(): void {
      if(this.changed) {
         this.frameModel.clazz = this.initialClazz;
      }
   }

   applyClick(): void {
      this.apply.emit(this.frameModel);
   }

   initOption() {
      this.leftTiltModel =  new Visual.LeftTiltTextureModel();
      this.rightTiltModel =  new Visual.RightTiltTextureModel();
      this.gridModel =  new Visual.GridTextureModel();
      this.orientationModel =  new Visual.OrientationTextureModel();
   }

}
