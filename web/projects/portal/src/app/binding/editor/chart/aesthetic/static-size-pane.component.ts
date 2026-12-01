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
import { Component, Input, Output, OnChanges, OnInit, EventEmitter } from "@angular/core";
import { StaticSizeModel } from "../../../../common/data/visual-frame-model";
import { ChartAggregateRef } from "../../../data/chart/chart-aggregate-ref";
import { GraphUtil } from "../../../util/graph-util";
import { SliderOptions } from "../../../widget/slider-options";
import { GraphTypes } from "../../../../common/graph-types";
import { Slider } from "../../../widget/slider.component";
import { FormsModule } from "@angular/forms";

@Component({
    selector: "static-size-pane",
    templateUrl: "static-size-pane.component.html",
    styleUrls: ["size-pane.scss", "static-size-pane.component.scss"],
    imports: [FormsModule, Slider]
})
export class StaticSizePane implements OnChanges, OnInit {
   // org-level modern switch: with it off the pane keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() aggr: ChartAggregateRef;
   @Input() frameModel: StaticSizeModel;
   @Input() autoOnly: boolean = false;
   @Output() sizeChanged: EventEmitter<any> = new EventEmitter<any>();
   @Output() apply: EventEmitter<any> = new EventEmitter<any>();
   sliderOptions: SliderOptions = new SliderOptions();
   // shown in place of the value while Auto is ticked
   readonly autoLabel: string = "_#(js:Auto)";

   ngOnChanges(changes: any) {
      this.sliderOptions = Object.assign(new SliderOptions(), this.sliderOptions, { value: this.getFrameSize() });
   }

   ngOnInit() {
      this.sliderOptions.value = this.getFrameSize();
      this.sliderOptions.min = 1;
   }

   setFrameSize(val: number) {
      let frame = this.getFrame();

      // for multistyle allchartaggregate.
      if(this.aggr && !frame && GraphUtil.isAllChartAggregate(this.aggr)) {
         let sizeFrame = new StaticSizeModel();
         sizeFrame.size = val;
         sizeFrame.changed = true;
         this.aggr.sizeFrame = sizeFrame;
      }
      else if(frame) {
         frame.size = val;
      }
   }

   getFrameSize(): number {
      let frame = this.getFrame();

      if(frame && frame.clazz.indexOf("StaticSizeModel") != -1) {
         return frame.size;
      }
      else {
         return 1;
      }
   }

   set autoChanged(val: boolean) {
      this.setFrameChanged(!val);
   }

   get autoChanged(): boolean {
      let frame = this.getFrame();
      let changed = frame ? frame.changed : false;

      return !changed || this.autoOnly;
   }

   setFrameChanged(val: boolean) {
      let frame = this.getFrame();

      // for multistyle allchartaggregate.
      if(this.aggr && !frame && GraphUtil.isAllChartAggregate(this.aggr))
      {
         let sizeFrame = new StaticSizeModel();
         sizeFrame.size = 1;
         sizeFrame.changed = val;
         this.aggr.sizeFrame = sizeFrame;
      }
      else if(frame) {
         frame.changed = val;
      }
   }

   getFrame(): StaticSizeModel {
      let frame: StaticSizeModel = null;

      if(this.frameModel) {
         frame = this.frameModel;
      }
      else if(this.aggr) {
         frame = <StaticSizeModel> this.aggr.sizeFrame;
      }

      return frame;
   }

   sliderChanged(val: any) {
      this.setFrameSize(val);
      this.setFrameChanged(true);
   }
}
