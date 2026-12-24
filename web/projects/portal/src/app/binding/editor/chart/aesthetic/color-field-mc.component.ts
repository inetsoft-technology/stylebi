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
import { Component } from "@angular/core";
import { ColorFrameModel, StaticColorModel, VisualFrameModel } from "../../../../common/data/visual-frame-model";
import { DndService } from "../../../../common/dnd/dnd.service";
import { Tool } from "../../../../../../../shared/util/tool";
import { AestheticInfo } from "../../../data/chart/aesthetic-info";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { GraphUtil } from "../../../util/graph-util";
import { GraphTypes } from "../../../../common/graph-types";
import { AestheticFieldMc } from "./aesthetic-field-mc";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { LinearColorPane } from "./linear-color-pane.component";
import { CategoricalColorPane } from "./categorical-color-pane.component";
import { CombinedColorPane } from "./combined-color-pane.component";
import { StaticColorPane } from "./static-color-pane.component";
import { ChartAestheticMc } from "./chart-aesthetic-mc.component";
import { ColorCell } from "./color-cell.component";

import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { TooltipDirective } from "../../../../widget/tooltip/tooltip.directive";
import { OutOfZoneDirective } from "../../../../widget/directive/out-of-zone.directive";
import { DropHighlightDirective } from "../../../widget/drophighlight.directive";

@Component({
    selector: "color-field-mc",
    templateUrl: "color-field-mc.component.html",
    styleUrls: ["aesthetic-field-mc.scss"],
    imports: [
    DropHighlightDirective,
    OutOfZoneDirective,
    FixedDropdownDirective,
    TooltipDirective,
    ColorCell,
    ChartAestheticMc,
    StaticColorPane,
    CombinedColorPane,
    CategoricalColorPane,
    LinearColorPane
]
})
export class ColorFieldMc extends AestheticFieldMc {
   constructor(editorService: ChartEditorService, dservice: DndService,
               protected uiContextService: UIContextService)
   {
      super(editorService, dservice, uiContextService);
   }

   protected getField(): AestheticInfo {
      if(this.aggr) {
         return this.aggr.colorField;
      }

      return this.bindingModel ? this.bindingModel[this.targetField || "colorField"] : null;
   }

   protected getFrames(): VisualFrameModel[] {
      let _frames: ColorFrameModel[] = [];

      if(!this.bindingModel) {
         return _frames;
      }

      let colorField: AestheticInfo = this.field;

      if(colorField) {
         _frames.push(colorField.frame);
         return _frames;
      }

      if(this.bindingModel.upColorFrame && this.bindingModel.downColorFrame) {
         return GraphUtil.getVisualFrames("colorFrame", this.bindingModel, this.aggr)
            .map(item => <ColorFrameModel> item.frame);
      }

      if(this.aggr) {
         if(!this.isMixedField()) {
            if(!this.aggr.colorFrame) {
               this.aggr.colorFrame = new StaticColorModel();
               (<StaticColorModel> this.aggr.colorFrame).color = "";
            }

            _frames.push(this.aggr.colorFrame);
         }

         if(GraphUtil.isWaterfall(this.bindingModel)) {
            _frames.push(this.aggr.summaryColorFrame);
         }

         return _frames;
      }

      if(GraphTypes.isRadar(this.bindingModel.chartType) ||
         GraphTypes.isContour(this.getChartType()))
      {
         _frames.push(this.bindingModel.colorFrame);
         return _frames;
      }

      let arr: any[] = GraphUtil.getVisualFrames("colorFrame", this.bindingModel);

      for(let item of arr) {
         _frames.push(<ColorFrameModel> item.frame);
      }

      if(!GraphUtil.isWaterfall(this.bindingModel) || _frames.length == 0) {
         if(_frames.length == 0 && this.getBindingRefs().length > 0) {
            _frames.push(this.bindingModel[this.targetFrame || "colorFrame"]);
         }
      }

      return _frames;
   }

   changeColorFrame(frame: any) {
      if(this.field) {
         this.field.frame = frame;
      }
      else {
         this.bindingModel[this.targetFrame || "colorFrame"] = frame;
      }

      this.frames = this.getFrames();
      this.submitIfChanged();
   }

   protected isMixed(): boolean {
      return GraphUtil.isAllChartAggregate(this.aggr) &&
         (super.isMixedValue("colorField") || super.isMixedValue("colorFrame"));
   }

   protected getEditPaneId(): string {
      if(!this.isEditEnabled() || !this.isEnabled() || !this.bindingModel) {
         return "";
      }

      if(GraphTypes.isContour(this.getChartType())) {
         return "LinearColor";
      }

      if(this.field) {
         if(!this.field.dataInfo.measure ||
            this.field.dataInfo.classType == "aggregate" &&
            (<ChartAggregateRef> this.field.dataInfo).discrete)
         {
            return "CategoricalColor";
         }
         else {
            return "LinearColor";
         }
      }

      return this.frames.length > 1 ? "CombinedColor" : "StaticColor";
   }

   setAestheticRef(ref: AestheticInfo) {
      if(this.aggr) {
         this.aggr.colorField = ref;
      }
      else {
         this.bindingModel[this.targetField || "colorField"] = ref;
      }
   }

   syncAllChartAggregateInfo(): void {
      if(!this.isEditEnabled) {
         return;
      }

      let aggrs: ChartAggregateRef[] = GraphUtil.getAestheticAggregateRefs(this.bindingModel);

      for(let aggr0 of aggrs) {
         aggr0.colorField = Tool.clone(this.aggr.colorField);
         aggr0.colorFrame = Tool.clone(this.aggr.colorFrame);
         aggr0.summaryColorFrame = Tool.clone(this.aggr.summaryColorFrame);
      }
   }

   getFieldType(): string {
      return "color";
   }

   isPrimaryField(): boolean {
      return GraphTypes.isPie(this.getChartType());
   }

   protected isDropPaneAccept(): boolean {
      if(GraphTypes.isContour(this.getChartType())) {
         return false;
      }

      return super.isDropPaneAccept();
   }

   getHint(): String {
      return this.isContour() ? "Edit Color" : null;
   }

   reset(): void {
      // force submit. (57425)
      this.oframes = "";
   }

   isContour(): boolean {
      return GraphTypes.isContour(this.getChartType());
   }

   /** A contour on the chart's own modern mark. */
   get contourModern(): boolean {
      return !!this.bindingModel?.vizModern && this.isContour();
   }

   /** A contour on a dark mark with no light surface of its own. */
   get darkContour(): boolean {
      return !!this.bindingModel?.darkContour;
   }

   /** The chart draws Teal and Amber with their dark stops. */
   get darkRamp(): boolean {
      return !!this.bindingModel?.darkRamp;
   }

   /** A Teal the dark contour draws in reverse, shown mirrored. */
   isReversedTeal(frame: VisualFrameModel): boolean {
      return this.darkContour && !!frame?.clazz?.endsWith(".TealColorModel") &&
         !!(<ColorFrameModel> frame).darkDirection;
   }

   get paneLabel(): string {
      return "_#(js:Edit Color)";
   }

   /** The color of a static frame: color, else cssColor, else defaultColor; null if none is set. */
   swatchOf(frame: VisualFrameModel): string {
      if(!frame || !frame.clazz || frame.clazz.indexOf("StaticColorModel") < 0) {
         return null;
      }

      const model = <StaticColorModel> frame;

      return model.color || model.cssColor || model.defaultColor || null;
   }

   /** No color is applied yet: the tile keeps the grey palette. Null-safe for a missing frame. */
   isEmptyColor(): boolean {
      return !this.swatchOf(this.frames && this.frames.length ? this.frames[0] : null);
   }

   protected stateTitle(): string {
      const edit = this.paneLabel;

      if(this.isContour()) {
         return edit;
      }

      let second: string = null;

      if(this.field) {
         const info = this.field.dataInfo;
         const name = info ? (<any> info).view || (<any> info).fullName : null;
         second = Tool.formatCatalogString("_#(js:shelf.tile.colorFromField)", [name]);
      }
      else if(this.frames && this.frames.length == 1) {
         if(this._isMixed) {
            second = "_#(js:shelf.tile.mixedColors)";
         }
         else if(!this.isEmptyColor()) {
            second = "_#(js:shelf.tile.staticColor)";
         }
      }

      return second ? edit + "\n" + second : edit;
   }
}
