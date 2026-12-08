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
import { Component, EventEmitter, inject, Input, OnInit, Output } from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import { StaticTextureModel } from "../../../../common/data/visual-frame-model";
import * as Visual from "../../../../common/data/visual-frame-model";
import { FormsModule } from "@angular/forms";
import { TexturePatternContext } from "./texture-pattern-context";
import {
   LinearTextureRow, STRIP_BAND, STRIP_RADIUS, STRIP_SWATCH_SIZE, STRIP_WIDTH, StripSwatch,
   stripSwatches
} from "./linear-texture-strip";
@Component({
    selector: "linear-texture-pane",
    templateUrl: "linear-texture-pane.component.html",
    styleUrls: ["shape-pane.scss", "linear-shape-pane.component.scss", "linear-texture-pane.component.scss"],
    imports: [FormsModule, NgTemplateOutlet]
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
   // the chart look, from the aesthetic pane; a place with none (the visual dropdown wrapper)
   // shows the classic strips
   private readonly context = inject(TexturePatternContext, { optional: true });
   // the clip ids of the strips are unique per pane instance (two panes can be in one document)
   private static nextId = 0;
   private readonly uid = ++LinearTexturePane.nextId;
   readonly size = STRIP_SWATCH_SIZE;
   readonly width = STRIP_WIDTH;
   readonly radius = STRIP_RADIUS;
   readonly band = STRIP_BAND;
   readonly bandSize = STRIP_SWATCH_SIZE - 2 * STRIP_BAND;
   readonly bandRadius = Math.max(0, STRIP_RADIUS - STRIP_BAND);
   // the swatches of each row, fixed by the rule (they do not depend on the chart)
   readonly strips: { [row in LinearTextureRow]: StripSwatch[] } = {
      leftTilt: stripSwatches("leftTilt"),
      rightTilt: stripSwatches("rightTilt"),
      grid: stripSwatches("grid"),
      orientation: stripSwatches("orientation")
   };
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

   /**
    * What the strip area shows: the new swatches for a modern chart, a neutral placeholder while
    * the chart look is pending (never the old stripes), the old pictures for a classic chart, a
    * failed lookup or no signal at all (Bug #83518).
    */
   get stripMode(): "modern" | "pending" | "classic" {
      if(!this.context) {
         return "classic";
      }

      if(this.context.pending()) {
         return "pending";
      }

      return this.context.modern() ? "modern" : "classic";
   }

   clipId(row: string): string {
      return "ltp-clip-" + this.uid + "-" + row;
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
