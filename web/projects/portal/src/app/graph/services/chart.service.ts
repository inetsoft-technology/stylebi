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
import { Injectable } from "@angular/core";
import { Rectangle } from "../../common/data/rectangle";
import { CanvasOverlays } from "../model/chart-canvas-overlay";

@Injectable()
export class ChartService {
   clearCanvas(context: CanvasRenderingContext2D): void {
      // Reset transform — drawRegions leaves a scale+translate on the context,
      // otherwise clearRect would miss a strip along the right/bottom edges.
      context.save();
      context.setTransform(1, 0, 0, 1, 0, 0);
      context.clearRect(0, 0, context.canvas.width, context.canvas.height);
      context.restore();
      // whatever an area keeps on top of the canvas goes back after the clear
      CanvasOverlays.drawn(context.canvas);
   }

   /**
    * Draw a rectangle.
    *
    * @param context the 2d canvas rendering context on which to draw the shape.
    * @param box the rectangle.
    * @param colors the two-tone pair (authoring surfaces); without it the single green stroke.
    */
   drawRectangle(context: CanvasRenderingContext2D, box: Rectangle,
                 colors?: { stroke: string; halo: string }): void {
      this.clearCanvas(context);

      if(colors) {
         context.lineWidth = 4;
         context.beginPath();
         context.strokeStyle = colors.halo;
         context.strokeRect(box.x + 1, box.y + 1, box.width, box.height);
         context.closePath();
         context.stroke();
         context.lineWidth = 2;
         context.beginPath();
         context.strokeStyle = colors.stroke;
         context.strokeRect(box.x + 1, box.y + 1, box.width, box.height);
         context.closePath();
         context.stroke();
         return;
      }

      context.lineWidth = 2;
      context.beginPath();
      context.strokeStyle = "#66DD66";
      context.strokeRect(box.x + 1, box.y + 1, box.width, box.height);
      context.closePath();
      context.stroke();
   }
}
