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
import { Component, Input, inject } from "@angular/core";
import { ChartBindingModel } from "../../data/chart/chart-binding-model";
import { GraphTypes } from "../../../common/graph-types";
import { GuiTool } from "../../../common/util/gui-tool";
import { DropHighlightDirective } from "../../widget/drophighlight.directive";
import { ColorPicker } from "../../../widget/color-picker/color-picker.component";
import { ChartEditorService } from "../../services/chart/chart-editor.service";
import { FieldPane } from "./field-pane.component";


@Component({
    selector: "chart-high-low-pane",
    templateUrl: "chart-high-low-pane.component.html",
    styleUrls: ["aesthetic/aesthetic-pane.scss"],
    imports: [FieldPane, DropHighlightDirective, ColorPicker]
})
export class ChartHighLowPane {
   @Input() bindingModel: ChartBindingModel;
   @Input() grayedOutValues: string[] = [];
   // the strip color the server draws when no baseline color is set: keep in step with
   // GanttBaselineStrip.DEFAULT_COLOR (core, inetsoft.graph.visual), which a Java test checks
   readonly defaultBaselineColor = "#999999";
   private editorService = inject(ChartEditorService);

   // org-level modern switch: with it off the baseline picker keeps the older mouse-placed card
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   isCandle(): boolean {
      return GraphTypes.isCandle(this.bindingModel.chartType) ||
         GraphTypes.isStock(this.bindingModel.chartType);
   }

   isPath(): boolean {
      return !this.isCandle() && !this.isRelation() && this.bindingModel.supportsPathField;
   }

   isRelation(): boolean {
      return GraphTypes.isRelation(this.bindingModel.chartType);
   }

   isGantt(): boolean {
      return GraphTypes.isGantt(this.bindingModel.chartType);
   }

   // null resets to the default gray
   setBaselineColor(color: string | null): void {
      this.bindingModel.baselineColor = color;
      this.editorService.changeChartAesthetic("baselineColor");
   }

   setBaselineFollowsBar(follows: boolean): void {
      this.bindingModel.baselineFollowsBar = follows;
      this.editorService.changeChartAesthetic("baselineColor");
   }

   // the critical path needs the tasks and their predecessors
   hasTaskLinks(): boolean {
      return !!this.bindingModel.taskIdField && !!this.bindingModel.predecessorField;
   }

   // not a color or shape change, so the server only rebuilds the chart from the model
   setShowCriticalPath(show: boolean): void {
      this.bindingModel.showCriticalPath = show;
      this.editorService.changeChartAesthetic("showCriticalPath");
   }
}
