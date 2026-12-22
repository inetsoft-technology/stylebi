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
import { AfterViewInit, Directive, ElementRef, HostBinding, inject, Input, NgZone, OnDestroy, ViewChild } from "@angular/core";
import { SafeStyle } from "@angular/platform-browser";
import { fromEvent, Subscription } from "rxjs";
import { Dimension } from "../../common/data/dimension";
import { GuiTool } from "../../common/util/gui-tool";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { ChartAreaName } from "../model/chart-area-name";
import { ChartObject } from "../model/chart-object";
import { ChartTile } from "../model/chart-tile";
import { ChartRegion } from "../model/chart-region";
import { ChartSelection } from "../model/chart-selection";
import { ChartTool } from "../model/chart-tool";
import { ChartService } from "../services/chart.service";
import { NetTool } from "../../common/util/net-tool";
import { GraphTypes } from "../../common/graph-types";
import { ChartModel } from "../model/chart-model";

/**
 * Defines fields and certain reusuable methods among different types of
 * chart object areas.
 */
@Directive()
export abstract class ChartObjectAreaBase<T extends ChartObject>
   implements AfterViewInit, OnDestroy
{
   @HostBinding("class.chart-object-area") readonly isChartObjectArea = true;
   @Input() chartSelection: ChartSelection;
   @Input() maxMode: boolean;
   @Input() genTime: number;
   @Input() urlPrefix: string;
   @Input() suppressAnimation: boolean = false;
   @Input() objectIndex = 0;
   @Input() links: string[];
   @Input() isDataTip: boolean = false;
   @ViewChild("objectCanvas") _objectCanvas: ElementRef;
   public viewsheetScale = 1;
   private subscriptions = new Subscription();
   public mobile = GuiTool.isMobileDevice();
   protected _model: ChartModel;
   private _scrollTop = 0;
   private _scrollLeft = 0;
   // max-mode size cached per generation. measuring the DOM inside getSrc() (which the
   // template calls for every tile on every change detection pass) is both a forced layout
   // read and a source of spurious url changes: a scrollbar appearing/disappearing changes
   // the url by a few pixels and makes every tile reload, even though the server ignores
   // these values when the assembly has a max size. (see AssemblyImageService)
   private maxModeSize: Dimension = null;
   private maxModeSizeGenTime: number = null;
   private maxModeSizeContainer: any = null;

   @Input() public set scrollLeft(scroll: number) {
      this._scrollLeft = scroll;
   }

   public get scrollLeft(): number {
      return this._scrollLeft;
   }

   @Input() public set scrollTop(scroll: number) {
      this._scrollTop = scroll;
   }

   public get scrollTop(): number {
      return this._scrollTop;
   }

   @Input() public set model(model: ChartModel) {
      this._model = model;
      this.updateRegionTree();
   }

   public get model(): ChartModel {
      return this._model;
   }

   public get regionTree(): any {
      return this._regionTree;
   }

   public get objectCanvas(): ElementRef {
      return this._objectCanvas;
   }

   protected get canvasX(): number {
      return 0;
   }

   protected get canvasY(): number {
      return 0;
   }

   @Input()
   public set chartObject(value: T) {
      let oldObj = this._chartObject;
      this._chartObject = value;

      this.updateRegionTree();
      this.updateChartObject(oldObj);
      this.drawSelectedRegions();
   }

   public get chartObject(): T {
      return this._chartObject;
   }

   protected updateRegionTree() {
      if(this.model && this._chartObject && this._chartObject.regions &&
         this._chartObject.regions.length > 0)
      {
         this._regionTree = ChartTool.createRegionTree(this.model, this._chartObject.regions);
      }
   }

   constructor(protected chartService: ChartService,
               scaleService: ScaleService)
   {
      this.addSubscription(
         scaleService.getScale().subscribe((scale) => {
            const changed = scale !== this.viewsheetScale;
            this.viewsheetScale = scale;

            if(changed) {
               this.scaleChanged();
            }
         })
      );

      inject(NgZone).runOutsideAngular(() => {
         this.addSubscription(fromEvent(window, "resize")
            .subscribe(() => {
               // the cached max-mode size is measured from the DOM, so re-measure on resize.
               this.maxModeSize = null;
               this.drawSelectedRegions();
            })
         );
      });
   }

   ngAfterViewInit() {
      this.drawSelectedRegions();
   }

   protected drawSelectedRegions() {
      if(this.objectCanvas) {
         const regions = this.getSelectedRegionsToDraw();

         // draw the region after convas is updated in case size changed.
         ChartObjectAreaBase.schedulePaint(this, regions);
      }
   }

   // Areas waiting for their selection paint. Every area of every chart on the page asks for one
   // when its chart object changes, and painting measures the canvas. Measuring right after
   // another chart changed the DOM forces a layout, so painting each area in its own timer cost a
   // layout per area (18 s of 27 s when brushing a 28-chart dashboard). They are painted together
   // instead: all canvases are measured first, which takes one layout, then drawn.
   private static pendingPaints = new Map<ChartObjectAreaBase<any>, ChartRegion[]>();

   /**
    * Forget every paint that is waiting. A page never needs this, an area is dropped when it is
    * destroyed; tests that drop timers (clearAllTimers) or never destroy an area use it so a
    * request left in the queue is not painted by a later test's flush.
    */
   public static discardPendingPaints(): void {
      ChartObjectAreaBase.pendingPaints.clear();
   }

   private static schedulePaint(area: ChartObjectAreaBase<any>, regions: ChartRegion[]): void {
      // the latest request of an area replaces its earlier one, the result would be the same
      ChartObjectAreaBase.pendingPaints.delete(area);
      ChartObjectAreaBase.pendingPaints.set(area, regions);
      // every request gets its own timer, the first to fire paints the whole batch and the
      // others find it empty. A shared "timer pending" flag would stay set if a timer is dropped.
      setTimeout(() => ChartObjectAreaBase.flushPaints(), 0);
   }

   private static flushPaints(): void {
      if(ChartObjectAreaBase.pendingPaints.size == 0) {
         return;
      }

      // an area whose canvas is gone (destroyed, or its view torn down) has nothing to paint
      const batch = Array.from(ChartObjectAreaBase.pendingPaints)
         .filter(([area]) => !!area.objectCanvas);
      ChartObjectAreaBase.pendingPaints = new Map();
      const rects = batch.map(([area]) => area.measureCanvas());

      batch.forEach(([area, regions], i) => {
         try {
            area.paintCanvas(regions, rects[i]);
         }
         catch(e) {
            // one area failing must not stop the others, as when each had its own timer
            setTimeout(() => { throw e; }, 0);
         }
      });
   }

   private measureCanvas(): DOMRect {
      return this.objectCanvas?.nativeElement?.getBoundingClientRect?.() || null;
   }

   // the selected regions of this area, as they are in the current chart object
   private getSelectedRegionsToDraw(): ChartRegion[] {
      let regions: ChartRegion[] = ChartTool.getSelectedRegions(
         this.chartSelection, this._chartObject.areaName);
      let chartObject: ChartObject = this._chartObject;

      return regions.reduce(function(final, region) {
         let index: number = region.index;
         let updatedRegion: ChartRegion = chartObject.regions[index];

         if(updatedRegion && updatedRegion.valIdx === region.valIdx) {
            final.push(updatedRegion);
         }

         return final;
      }, []);
   }

   /**
    * Clear the object canvas and draw on it again, at once: the selection outline, then whatever
    * the area adds on top (drawOverlay). Drawing the selection resets the canvas, so anything an
    * area draws on the canvas has to be drawn from here, after it.
    */
   protected redrawCanvas(): void {
      if(this.objectCanvas && this._chartObject) {
         this.paintCanvas(this.getSelectedRegionsToDraw());
      }
   }

   private paintCanvas(regions: ChartRegion[], canvasRect: DOMRect = null): void {
      // this.model is typed ChartModel, but VSChartModel extends VSObjectModel, ChartModel, so
      // on the viewsheet path it always carries vizModern too; the cast mirrors the established
      // idiom this file already uses for the same situation (sheetMaxMode below).
      ChartTool.drawRegions(this.getContext(), regions, this.canvasX, this.canvasY,
                            this.viewsheetScale, undefined, undefined, false,
                            this._chartObject.areaName, (<any> this.model)?.vizModern, canvasRect);
      this.drawOverlay();
   }

   /**
    * Draw on the object canvas after the selection outline. Called from the same callback that
    * draws the selection, so nothing wipes it. Nothing in the base.
    */
   protected drawOverlay(): void {
   }

   /**
    * Called when the viewsheet scale changed, after viewsheetScale is set.
    */
   protected scaleChanged(): void {
   }

   ngOnDestroy(): void {
      // do not keep a destroyed area alive in the queue, or paint it
      ChartObjectAreaBase.pendingPaints.delete(this);
      this.subscriptions.unsubscribe();
      this.subscriptions = null;
      this.cleanup();
   }

   // which-polygon data structure
   private _regionTree: any = null;
   private _chartObject: T;

   public getContext(): CanvasRenderingContext2D {
      if(this.objectCanvas) {
         return this.objectCanvas.nativeElement.getContext("2d");
      }

      return null;
   }

   public getAreaName(): ChartAreaName {
      return this.chartObject.areaName;
   }

   public clearCanvas(): void {
      if(!!this.getContext()) {
         this.chartService.clearCanvas(this.getContext());
      }
   }

   public getSrc(tile: ChartTile, container: any = null): SafeStyle {
      // optimization, don't load chart if not necessary
      if(!this.urlPrefix || (<any> this.model).sheetMaxMode && !this.model.maxMode &&
         !this.isDataTip)
      {
         return "";
      }

      const vis = this.isTileVisible(tile);

      // for plot area outside of the visible area, don't show for better performance.
      if(!vis) {
         return "";
      }

      const width: number = tile.bounds.width;
      const height: number = tile.bounds.height;
      const row: number = tile.row;
      const col: number = tile.col;
      let maxWidth = 0;
      let maxHeight = 0;

      if(this.maxMode) {
         const box = this._model?.maxBox;

         // the box held for an enlarged chart in the Portal viewer: no tile until the chart
         // areas laid out for it arrive, then the size they were laid out for
         if(box && !box.tileSize) {
            return "";
         }

         const viewSize = box?.tileSize || this.getMaxModeSize(container);
         maxWidth = viewSize.width;
         maxHeight = viewSize.height;
      }

      return this.urlPrefix +
         "/" + width +
         "/" + height +
         "/" + Math.ceil(maxWidth) +
         "/" + Math.ceil(maxHeight) +
         "/" + this.getAreaName() +
         "/" + this.objectIndex +
         "/" + row +
         "/" + col +
         "/" + this.genTime +
         "/" + true +
         "?" + NetTool.xsrfToken() +
         (this.suppressAnimation ? "&noanim=true" : "");
   }

   // measure the max-mode size once per graph generation instead of on every call. genTime
   // changes whenever the server regenerates the chart areas, which is exactly when the
   // measurement may have changed.
   private getMaxModeSize(container: any): Dimension {
      if(this.maxModeSize == null || this.maxModeSizeGenTime !== this.genTime ||
         this.maxModeSizeContainer !== container)
      {
         const model: any = this._model;
         const aspect = model?.originalWidth > 0 && model?.originalHeight > 0 ?
            model.originalWidth / model.originalHeight : 0;
         this.maxModeSize = GuiTool.getChartMaxModeSize(container, false, aspect);
         this.maxModeSizeGenTime = this.genTime;
         this.maxModeSizeContainer = container;
      }

      return this.maxModeSize;
   }

   isTileVisible(tile: ChartTile): boolean {
      let scrollLeft = this.scrollLeft;
      let scrollTop = this.scrollTop;

      if(isNaN(scrollLeft)) {
         scrollLeft = 0;
      }

      if(isNaN(scrollTop)) {
         scrollTop = 0;
      }

      const margin = 50;
      const left1 = scrollLeft - margin;
      const top1 = scrollTop - margin;
      const right1 = scrollLeft + this.chartObject.layoutBounds.width + margin;
      const bottom1 = scrollTop + this.chartObject.layoutBounds.height + margin;
      const left2 = tile.bounds.x;
      const top2 = tile.bounds.y;
      const right2 = tile.bounds.x + tile.bounds.width;
      const bottom2 = tile.bounds.y + tile.bounds.height;

      if(right1 < left2 || left1 > right2) {
         return false;
      }

      if(bottom1 < top2 || top1 > bottom2) {
         return false;
      }

      return true;
   }

   protected getTreeRegions(x1: number, y1: number,
                            x2: number = x1, y2: number = y1): ChartRegion[]
   {
      let regions: ChartRegion[] = ChartTool.getTreeRegions(this.regionTree, x1, y1, x2, y2)
         .map((regionIndex) => this.chartObject.regions[regionIndex]);

      if(this.model && regions.length > 1) {
         const xdiff = Math.abs(x1 - x2);
         const ydiff = Math.abs(y1 - y2);

         if(xdiff < 3 && ydiff < 3) {
            // for donut chart, the center label should have priority over the slices on
            // the outside when clicking on middle.
            if(GraphTypes.isPie(this.model.chartType)) {
               // priority: center label (rectangle type 8) > center circle (move-to, curve)
               // > slice (move-to, curve, move-to)
               // the number of segment happens to capture the priority perfectly
               regions = regions.sort((a, b) => a.segTypes[0].length - b.segTypes[0].length);
            }
            else if(this.model.chartType == GraphTypes.CHART_CIRCLE_PACKING) {
               // select the inner-most circle of nested circles.
               regions = regions.sort((a, b) => a.index - b.index);
               regions = [ regions[0] ];
            }
         }
      }

      return regions;
   }

   /**
    * Update chart object property. Implemented by sub class.
    */
   public abstract updateChartObject(oldObjectModel?: T): void;

   /**
    * Cleanup method called from ngOnDestroy
    */
   protected abstract cleanup(): void;

   /**
    * Add a subscription teardown logic to be called when the chart area is destroye
    */
   protected addSubscription(...subscriptions: Subscription[]): void {
      subscriptions.forEach((sub) => this.subscriptions.add(sub));
   }

   /**
    * Handle click-to-show data tip logic. If the click target has no hyperlinks
    * (or Ctrl/Meta is held), emit the data tip for the clicked region;
    * otherwise emit an empty region list to hide any existing data tip.
    */
   protected emitClickDataTip(
      hasHyperlinks: boolean, event: MouseEvent | TouchEvent,
      x: number, y: number,
      emitFn: (selection: ChartSelection) => void
   ): void {
      if(!hasHyperlinks || event.ctrlKey || event.metaKey) {
         emitFn({
            chartObject: this.chartObject,
            regions: this.getTreeRegions(x, y)
         });
      }
      else {
         emitFn({
            chartObject: this.chartObject,
            regions: []
         });
      }
   }

   trackByFn(index, item) {
      return index;
   }
}
