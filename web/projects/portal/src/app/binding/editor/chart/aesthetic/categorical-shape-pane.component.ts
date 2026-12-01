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
import { Component, Input, ViewChild, Output, EventEmitter } from "@angular/core";
import { ChartBindingModel } from "../../../data/chart/chart-binding-model";
import { CategoricalFramePane } from "./categorical-frame-pane";
import { CategoricalLineModel, CategoricalShapeModel, CategoricalTextureModel, ShapeFrameModel,
         VisualFrameModel } from "../../../../common/data/visual-frame-model";
import { GraphUtil } from "../../../util/graph-util";
import { Tool } from "../../../../../../../shared/util/tool";
import { ChartConfig } from "../../../../common/util/chart-config";
import { TextureComboBox } from "./texture-combo-box.component";
import { LineComboBox } from "./line-combo-box.component";
import { ShapeComboBox } from "./shape-combo-box.component";


@Component({
    selector: "categorical-shape-pane",
    templateUrl: "categorical-shape-pane.component.html",
    styleUrls: ["categorical-pane.scss", "shape-pane.scss"],
    imports: [ShapeComboBox, LineComboBox, TextureComboBox]
})
export class CategoricalShapePane extends CategoricalFramePane {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() frameModel: ShapeFrameModel;
   @Input() bindingModel: ChartBindingModel;
   @Output() apply: EventEmitter<any> = new EventEmitter<any>();

   get shapeModel(): CategoricalShapeModel {
      return this.frameModel as CategoricalShapeModel;
   }

   get lineModel(): CategoricalLineModel {
      return this.frameModel as CategoricalLineModel;
   }

   get textureModel(): CategoricalTextureModel {
      return this.frameModel as CategoricalTextureModel;
   }

   reset() {
      if(this.type == GraphUtil.CHART_SHAPE) {
         let styles = this.bindingModel?.vizModern ? ChartConfig.MODERN_SHAPE_STYLES :
            ChartConfig.SHAPE_STYLES;
         (<CategoricalShapeModel> this.frameModel).shapes = styles.concat(ChartConfig.IMAGE_SHAPES);
      }
      else if(this.type == GraphUtil.CHART_LINE) {
         (<CategoricalLineModel> this.frameModel).lines =
            ChartConfig.M_LINE_STYLES.concat(ChartConfig.M_LINE_STYLES);
      }
      else if(this.type == GraphUtil.CHART_TEXTURE) {
         (<CategoricalTextureModel> this.frameModel).textures =
            ChartConfig.TEXTURE_STYLES.slice(1);
      }
   }

   getNumItems(): number {
      if(!this.frameModel) {
         return 0;
      }

      if(this.type == GraphUtil.CHART_SHAPE) {
         let shapes: string[] = (<CategoricalShapeModel> this.frameModel).shapes;
         return shapes ? shapes.length : 0;
      }
      else if(this.type == GraphUtil.CHART_LINE) {
         let lines = (<CategoricalLineModel> this.frameModel).lines;
         return lines ? lines.length : 0;
      }
      else if(this.type == GraphUtil.CHART_TEXTURE) {
         let textures = (<CategoricalTextureModel> this.frameModel).textures;
         return textures ? textures.length : 0;
      }

      return 0;
   }

   get type(): string {
      if(!this.frameModel) {
         return "";
      }

      if(this.frameModel.clazz.indexOf("CategoricalShapeModel") != -1) {
         return GraphUtil.CHART_SHAPE;
      }
      else if(this.frameModel.clazz.indexOf("CategoricalLineModel") != -1) {
         return GraphUtil.CHART_LINE;
      }
      else if(this.frameModel.clazz.indexOf("CategoricalTextureModel") != -1) {
         return GraphUtil.CHART_TEXTURE;
      }

      return "";
   }

   changeShape(nvalue: any, idx: number) {
      if(!this.frameModel) {
         return;
      }

      if(this.type == GraphUtil.CHART_SHAPE) {
         (<CategoricalShapeModel> this.frameModel).shapes[idx] = nvalue;
      }
      else if(this.type == GraphUtil.CHART_LINE) {
         (<CategoricalLineModel> this.frameModel).lines[idx] = nvalue;
      }
      else if(this.type == GraphUtil.CHART_TEXTURE) {
         (<CategoricalTextureModel> this.frameModel).textures[idx] = nvalue;
      }
   }

   getFrame(): VisualFrameModel {
      return this.frameModel;
   }

   applyClick() {
      this.apply.emit(false);
   }
}
