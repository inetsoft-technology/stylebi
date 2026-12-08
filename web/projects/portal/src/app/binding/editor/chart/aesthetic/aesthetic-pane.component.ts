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
import { Component, DoCheck, EventEmitter, Input, Output, OnChanges, SimpleChanges,
         ViewChild } from "@angular/core";
import { HttpClient, HttpParams } from "@angular/common/http";
import { catchError } from "rxjs/operators";
import { of } from "rxjs";
import { TexturePatternContext } from "./texture-pattern-context";
import { AestheticInfo } from "../../../data/chart/aesthetic-info";
import { AllChartAggregateRef } from "../../../data/chart/all-chart-aggregate-ref";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { ChartBindingModel } from "../../../data/chart/chart-binding-model";
import { ChartModel } from "../../../../graph/model/chart-model";
import { ChartSelection } from "../../../../graph/model/chart-selection";
import { ChartRegion } from "../../../../graph/model/chart-region";
import { GraphUtil } from "../../../util/graph-util";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { ChartTool } from "../../../../graph/model/chart-tool";
import { GraphTypes } from "../../../../common/graph-types";
import { TextFieldMc } from "./text-field-mc.component";
import { SizeFieldMc } from "./size-field-mc.component";
import { ShapeFieldMc } from "./shape-field-mc.component";
import { ColorFieldMc } from "./color-field-mc.component";
import { NgbDropdown, NgbDropdownToggle, NgbDropdownMenu } from "@ng-bootstrap/ng-bootstrap";
import { NgTemplateOutlet } from "@angular/common";
import { GuiTool } from "../../../../common/util/gui-tool";


const TEXTURE_MODE_URI: string = "../api/composer/chart/texturemode";

@Component({
    selector: "aesthetic-pane",
    templateUrl: "aesthetic-pane.component.html",
    styleUrls: ["aesthetic-pane.scss"],
    providers: [TexturePatternContext],
    imports: [NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, ColorFieldMc, ShapeFieldMc, SizeFieldMc, TextFieldMc, NgTemplateOutlet]
})
export class AestheticPane implements OnChanges, DoCheck {
   @Input() vsId: string;
   @Input() assetId: string;
   @Input() assemblyName: string;
   @Input() objectType: string;
   @Input() bindingModel: ChartBindingModel;
   @Input() chartModel: ChartModel;
   @Input() grayedOutValues: string[] = [];
   @Output() onSizeChange = new EventEmitter<any>();
   @Output() onUpdateData: EventEmitter<string> = new EventEmitter<string>();
   _aggrIndex: number = 0;
   // the generation of the chart the texture mode was last read for; a new one means the chart
   // was drawn again, for example after Modernize or Revert (Bug #83518)
   private textureGenTime: number = null;
   // the request in flight, so a stale answer is dropped
   private textureRequest: number = 0;
   // a read is in flight; a redraw meanwhile only marks the answer stale (one trailing read), so a
   // burst of redraws costs at most two requests
   private textureInFlight: boolean = false;
   private textureStale: boolean = false;

   constructor(private chartService: ChartEditorService,
               private http: HttpClient,
               private texturePatterns: TexturePatternContext)
   {
   }

   ngOnChanges(changes: SimpleChanges) {
      if(changes.hasOwnProperty("vsId") || changes.hasOwnProperty("assemblyName")) {
         this.textureGenTime = this.chartModel?.genTime ?? null;
         this.updateTexturePatterns();
      }

      if(changes.hasOwnProperty("bindingModel")) {
         if(!!this.bindingModel && this.bindingModel.multiStyles
            && this._aggrIndex > this.aggregates.length - 1)
         {
            this.setCurrentAggrIndex(this.aggregates.length - 1);
         }
      }
   }

   /**
    * The chart's mark changes while the editor is open (Modernize or Revert) and the chart is
    * drawn again with a new generation: read the mark again. The chart look is pending while
    * it is read.
    */
   ngDoCheck(): void {
      const genTime = this.chartModel?.genTime ?? null;

      if(genTime !== this.textureGenTime) {
         this.textureGenTime = genTime;

         if(this.vsId && this.assemblyName) {
            if(this.textureInFlight) {
               this.textureStale = true;
            }
            else {
               this.updateTexturePatterns();
            }
         }
      }
   }

   /**
    * The texture pickers show the patterns the chart will draw: the upright ones for a chart
    * marked modern, the classic ones for any other. A chart whose mark cannot be resolved is
    * classic. Until the answer arrives the chart look is pending (Bug #83518).
    */
   private updateTexturePatterns(): void {
      const request = ++this.textureRequest;
      this.textureStale = false;

      if(!this.vsId || !this.assemblyName) {
         this.textureInFlight = false;
         this.texturePatterns.set(false);
         return;
      }

      this.textureInFlight = true;

      this.texturePatterns.set(null);

      const params = new HttpParams().set("vsId", this.vsId)
         .set("assemblyName", this.assemblyName);
      const vsId = this.vsId;
      const assemblyName = this.assemblyName;

      this.http.get<boolean>(TEXTURE_MODE_URI, { params })
         .pipe(catchError(() => of(false)))
         .subscribe(modern => {
            // ignore the answer for a chart the pane has moved off, or an older request
            if(request === this.textureRequest && vsId === this.vsId &&
               assemblyName === this.assemblyName)
            {
               this.textureInFlight = false;

               if(this.textureStale) {
                  // the chart was drawn again while this was in flight: read the mark again
                  this.updateTexturePatterns();
               }
               else {
                  this.texturePatterns.set(modern === true);
               }
            }
         });
   }

   get aggregates(): ChartAggregateRef[] {
      if(!this.bindingModel) {
         return [];
      }

      let aggrs: ChartAggregateRef[] = [];

      if(GraphUtil.isMultiAesthetic(this.bindingModel)) {
         let xyaggrs: ChartAggregateRef[] =
            GraphUtil.getAestheticAggregateRefs(this.bindingModel, false);

         for(let i = 0; i < xyaggrs.length; i++) {
            if(!xyaggrs[i].discrete) {
               aggrs = aggrs.concat(xyaggrs[i]);
            }
         }
      }
      else {
         aggrs = <ChartAggregateRef[]> GraphUtil.getModelRefs(this.bindingModel);
      }

      return aggrs;
   }

   get multiStyles(): boolean {
      return this.bindingModel && GraphUtil.isMultiAesthetic(this.bindingModel);
   }

   get currAggregate(): ChartAggregateRef {
      if(!this.multiStyles) {
         return null;
      }

      if(this.aggregates.length > 0 && this._aggrIndex < this.aggregates.length) {
         return this.aggregates[this._aggrIndex];
      }

      return null;
   }

   showNext(): void {
      let aggrs = this.aggregates;

      if(aggrs.length > 1) {
         this.setCurrentAggrIndex(
            this._aggrIndex < aggrs.length - 1 ? this._aggrIndex + 1 : 0);
      }
   }

   showPrevious(): void {
      let aggrs = this.aggregates;

      if(aggrs.length > 1) {
         this.setCurrentAggrIndex(
            this._aggrIndex > 0 ? this._aggrIndex - 1 : aggrs.length - 1);
      }
   }

   selectCurrentAggregate(newCurrent: ChartAggregateRef): void {
      if(!newCurrent) {
         this.setCurrentAggrIndex(0);
      }

      let aggrs = this.aggregates;

      for(let idx in aggrs) {
         if(aggrs[idx].fullName == newCurrent.fullName) {
            this.setCurrentAggrIndex(parseInt(idx, 10));
            break;
         }
      }
   }

   updateData(event: string) {
      if(event == "showTextFormat") {
         this.fixMeasureName(true);
      }

      this.onUpdateData.emit(event);
   }

   private setCurrentAggrIndex(idx: number): void {
      this._aggrIndex = idx;
      this.loadTextFormat();
   }

   private loadTextFormat(): void {
      let hideFormatPane: boolean = false;
      let textField: AestheticInfo = this.currAggregate ? this.currAggregate.textField :
         this.bindingModel ? this.bindingModel.textField : null;

      // check if the ChartBindable has the text field
      if(!textField) {
         hideFormatPane = !this.chartModel.showValues;
      }
      // check if the all aggregate text can be editable.
      else if(GraphUtil.isAllChartAggregate(this.currAggregate)) {
         hideFormatPane = !(<AllChartAggregateRef> this.currAggregate)
            .visualPaneStatus.textFieldEditable;
      }

      this.fixMeasureName(!hideFormatPane);
      this.onUpdateData.emit(hideFormatPane ? "hideFormatPane" : "getTextFormat");
   }

   /**
    * Fix the measure name in chart editor service, make the name as current aggregate
    * name if text format can be edit, null if not.
    */
   private fixMeasureName(editable: boolean): void {
      if(this.chartModel.clearCanvasSubject) {
         this.chartModel.clearCanvasSubject.next(null);
      }

      if(this.currAggregate && editable) {
         this.chartService.measureName = this.currAggregate.fullName;
      }
   }

   isShapeSupported(): boolean {
      const chartType = this.currAggregate ? this.currAggregate.chartType
         : this.chartModel?.chartType;
      return !GraphTypes.isContour(chartType);
   }

   isRelationChart(): boolean {
      return GraphTypes.isRelation(this.chartModel?.chartType);
   }

   // The layout designer is a modern-shell feature: a classic organization (the Modern
   // Visualization switch off) keeps the main branch's Text row without its button.
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   openLayoutDesigner(): void {
      const suffix = (this.multiStyles && this.currAggregate)
         ? `:${this.currAggregate.fullName}` : "";
      this.onUpdateData.emit(`openLayoutDesigner${suffix}`);
   }

   get isLayoutDesignerActive(): boolean {
      const hasFields = (m: any) => Array.isArray(m?.textFields) && m.textFields.length > 0;

      if(this.multiStyles && this.currAggregate) {
         return !!this.currAggregate.textLayout && hasFields(this.currAggregate);
      }

      return !!this.bindingModel?.textLayout && hasFields(this.bindingModel);
   }
}
