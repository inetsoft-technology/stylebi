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
import {
   ChangeDetectionStrategy,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   Input,
   Output,
   Renderer2,
   ViewChild,
   HostListener, OnChanges, SimpleChanges
} from "@angular/core";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { DebounceService } from "../../widget/services/debounce.service";
import { AreaResizeInfo } from "../model/area-resize-info";
import { Axis } from "../model/axis";
import { ChartAreaName } from "../model/chart-area-name";
import { ChartDrillInfo } from "../model/chart-drill-info";
import { ChartModel } from "../model/chart-model";
import { ChartRegion } from "../model/chart-region";
import { ChartSelection } from "../model/chart-selection";
import { ChartTool } from "../model/chart-tool";
import { ChartService } from "../services/chart.service";
import { ChartObjectAreaBase } from "./chart-object-area-base";
import { GuiTool } from "../../common/util/gui-tool";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { TooltipInfo } from "../model/tooltip-info";
import { VSChartModel } from "../../vsobjects/model/vs-chart-model";
import { FlyoverInfo } from "../model/flyover-info";
import { ChartTile } from "../model/chart-tile";
import { ChartImageDirective } from "./chart-image.directive";
import { OutOfZoneDirective } from "../../widget/directive/out-of-zone.directive";
import { Tool } from "../../../../../shared/util/tool";
import { ChartFocusRing } from "../model/chart-focus-ring";
import { CanvasOverlay, CanvasOverlays } from "../model/chart-canvas-overlay";
import { KeyboardMenu } from "../../widget/services/hyperlink.service";

/** What the screen reader gets for a label the keyboard reaches (a hidden proxy element). */
export interface AxisLabelProxy {
   id: string;
   key: string;
   name: string;
   role: "button" | "link";
   hasMenu: boolean;
   description: string;
   position: number;
   size: number;
}


// numbers the axis areas of the page, for the ids of their label proxies
let nextAxisId = 0;

@Component({
    selector: "chart-axis-area",
    templateUrl: "chart-axis-area.component.html",
    styleUrls: ["chart-axis-area.component.scss"],
    providers: [{
            provide: ChartObjectAreaBase,
            useExisting: ChartAxisArea
        }],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [OutOfZoneDirective, ChartImageDirective]
})
export class ChartAxisArea extends ChartObjectAreaBase<Axis> implements OnChanges {
   /** The length of a drill pill along its axis, in px; matches .axis-drill-pill in the stylesheet. */
   static readonly DRILL_PILL_LENGTH = 40;

   /**
    * The axis this component varies on: a modern chart (the viewsheet's own resolved vizModern,
    * the same flag chart-object-area-base reads) gets the pill sort icon and drill buttons; a
    * classic chart keeps the markup and geometry of main.
    */
   get vizModern(): boolean {
      return !!(<any> this.model)?.vizModern;
   }

   @Input() scrollbarWidth: number;
   @Input() hideSortIcon: boolean = false;
   @Input() supportHyperlink: boolean;
   /**
    * The Composer preview. supportHyperlink is true there as well as in the viewer, so the link
    * cue needs this to tell the two apart.
    */
   @Input() previewMode: boolean = false;
   @Input() resizeEnable: boolean;
   @Input() container: Element;
   @Input() onTitle: boolean = false;
   @Input() dateComparisonDefined: boolean = false;
   @Input() flyover: boolean;
   @Input() flyOnClick: boolean;
   @Input() dataTip: string;
   @Input() dataTipOnClick: boolean;
   @Output() showTooltip = new EventEmitter<TooltipInfo>();
   @Output() selectRegion = new EventEmitter();
   @Output() startAxisResize = new EventEmitter<ChartSelection>();
   @Output() changeCursor = new EventEmitter<string>();
   @Output() showHyperlink = new EventEmitter<MouseEvent>();
   @Output() sortAxis = new EventEmitter<void>();
   @Output() drill = new EventEmitter<ChartDrillInfo>();
   @Output() brushChart = new EventEmitter();
   @Output() scrollAxis: EventEmitter<any> = new EventEmitter<any>();
   @Output() sendFlyover = new EventEmitter<FlyoverInfo>();
   @Output() showDataTip = new EventEmitter<ChartSelection>();
   @Output() onLoading = new EventEmitter<void>();
   @Output() onLoad = new EventEmitter<boolean>();
   @ViewChild("axisArea") axisArea: ElementRef;
   private mouseUpResizeListener: () => void;

   isMouseDown: boolean = false;
   eventXdown: number;
   eventYdown: number;
   drillVisible: boolean = false;
   drillHover: boolean = false;
   // the pointer cursor is shown over a link
   isShowPointer: boolean;
   // the pointer is over a link, whether or not the cursor shows it: a click opens the link
   private linkHit = false;
   // the linked label under the pointer, which has the hover underline
   private hoverRegion: ChartRegion = null;
   // how many touch dots the last redraw drew and left out, for reporting
   dotStats: ChartTool.LinkDotStats = null;
   private touchOnly: boolean = null;
   resizeCursor: string = null;
   resizeIdx: number = 0;
   altDown = false;
   private readonly debounceKey: string = "chart_dataTipEvent";
   // keyboard access to the linked labels (Bug #83491)
   // the label that has keyboard focus, or had it last: metaIdx + rowIdx + valIdx
   private focusKey: string = null;
   // where along the axis the focused label is, to find its neighbour when it is gone
   private focusPos = 0;
   // the host has DOM focus
   private hostFocused = false;
   // the ring shows: set by a keyboard action, cleared by a mouse press and when focus leaves
   private ringOn = false;
   // the pointer went down on the area and the focus it gives is not the keyboard's
   private pointerFocus = false;
   // the browser took the focus away because the chart was hidden while it reloaded (a refresh):
   // the focus goes back to the host when it shows again
   private restoreTimer: any = null;
   // the proxy ids are unique across the charts of a page (aria-activedescendant looks them up in
   // the whole document) and stay the same for the life of the area
   private readonly idPrefix = "axis-" + (nextAxisId++);
   // the link menu opened from a label is open
   private menuOpen = false;
   private grid: ChartFocusRing.Grid = null;
   private gridRegions: ChartRegion[] = null;
   private gridModel: ChartModel = null;
   private obstacles = new Map<ChartRegion, number[][][]>();
   // the labels in view, for the screen reader
   proxies: AxisLabelProxy[] = [];
   private readonly overlay: CanvasOverlay = {
      paint: () => this.drawRing(),
      suppresses: (region) => this.ringKey() != null &&
         ChartFocusRing.labelKey(region) === this.ringKey()
   };

   @Input() set model(model: ChartModel) {
      this._model = model;
      this.grid = null;
      this.updateCanvas();
      this.updateRegionTree();
   }

   get model(): ChartModel {
      return this._model;
   }

   isActionVisibleInViewer(actionName: string): boolean {
      let model: VSChartModel = <VSChartModel> this._model;
      return !(model?.actionNames && model.actionNames?.indexOf(actionName) >= 0);
   }

   @Input()
   set scrollTop(value: number) {
      if(this.chartObject && this.chartObject.axisType == "y" && this.scrollTop != value) {
         super.scrollTop = value;
         this.updateCanvas();
      }
   }

   get scrollTop(): number {
      return super.scrollTop;
   }

   @Input()
   set scrollLeft(value: number) {
      if(this.chartObject && this.chartObject.axisType == "x" && this.scrollLeft != value) {
         super.scrollLeft = value;
         this.updateCanvas();
      }
   }

   get scrollLeft(): number {
      return super.scrollLeft;
   }

   private updateCanvas(): void {
      const context = this.getContext();

      if(context) {
         // a scroll or a new model moves the labels from under the pointer
         this.hoverRegion = null;
         this.chartService.clearCanvas(context);

         // the cue marks belong to the canvas, so they are back at once rather than after the
         // debounce below
         if(this.linkCueEnabled || this.ringKey() != null) {
            this.redrawCanvas();
         }

         this.debounceService.debounce("axis.scrolled", () => this.ngAfterViewInit(), 500, []);
      }
   }

   /**
    * Whether the labels of a linked axis show a link cue, a hover underline or a touch dot: the
    * modern look in the viewer (not the Composer, not its preview), with the hyperlink indicator
    * on. The classic look keeps the underline in the tile instead.
    */
   private get linkCueEnabled(): boolean {
      return this.vizModern && !!this.supportHyperlink && !this.previewMode &&
         this.hyperlinkIndicator;
   }

   /**
    * The server's hyperlink.indicator. A model without it (an older one) has it on.
    */
   private get hyperlinkIndicator(): boolean {
      return this.model?.hyperlinkIndicator !== false;
   }

   /**
    * Whether the device has no hover: the cue is then a dot after the label, not an underline.
    * A browser without matchMedia is taken to have hover.
    */
   private isTouchOnly(): boolean {
      // evaluated once per redraw (drawOverlay); the mouse moves between redraws reuse it
      if(this.touchOnly == null) {
         this.touchOnly = this.queryTouchOnly();
      }

      return this.touchOnly;
   }

   private queryTouchOnly(): boolean {
      try {
         return typeof window.matchMedia === "function" &&
            !!window.matchMedia("(hover: none)")?.matches;
      }
      catch(e) {
         return false;
      }
   }

   protected drawOverlay(): void {
      this.dotStats = null;
      this.touchOnly = null;
      const context = this.getContext();
      const color = this.chartObject?.labelColor;

      // without the colour the server rendered the labels in (an old model) there is no cue
      if(context && color && this.linkCueEnabled) {
         if(this.isTouchOnly()) {
            this.hoverRegion = null;
            this.dotStats = ChartTool.drawLinkDots(context, this.chartObject.regions, color,
                                                   this.canvasX, this.canvasY, this.viewsheetScale,
                                                   (region) => !this.isAxisLine(region));
         }
         else if(this.hoverRegion) {
            ChartTool.drawLinkUnderline(context, this.hoverRegion, color, this.canvasX,
                                        this.canvasY, this.viewsheetScale);
         }
      }

      // the ring is last: on top of the selection outline and the hover underline
      this.drawRing();
   }

   /**
    * Whether the region is the axis line or its resize edge, not a label. The server gives both an
    * axis field; a label has none.
    */
   private isAxisLine(region: ChartRegion): boolean {
      const meta = this.model?.regionMetaDictionary?.[region.metaIdx || 0];
      return typeof meta?.axisFldIdx === "number" && meta.axisFldIdx >= 0;
   }

   protected scaleChanged(): void {
      if(this.linkCueEnabled || this.ringKey() != null) {
         this.drawSelectedRegions();
      }
   }

   /**
    * Set the label that has the hover underline: the linked label under the pointer that the tile
    * draws. Redraws only when it changes.
    */
   private updateHover(regions: ChartRegion[]): void {
      let next: ChartRegion = null;

      if(this.linkCueEnabled && !this.isTouchOnly()) {
         const region = regions.find(r => !!r && !!r.hyperlinks && r.hyperlinks.length > 0);

         if(ChartTool.hasLinkTextBox(region)) {
            next = region;
         }
      }

      if(next !== this.hoverRegion) {
         this.hoverRegion = next;
         this.redrawCanvas();
      }
   }

   constructor(protected chartService: ChartService,
               private renderer: Renderer2,
               private debounceService: DebounceService,
               private changeRef: ChangeDetectorRef,
               private contextProvider: ContextProvider,
               scaleService: ScaleService)
   {
      super(chartService, scaleService);
   }

   ngOnChanges(changes: SimpleChanges): void {
      let updateCanvas = false;

      if(changes.hasOwnProperty("scrollTop")) {
         if(this.chartObject && this.chartObject.axisType == "y") {
            updateCanvas = true;
         }
      }

      if(changes.hasOwnProperty("scrollLeft")) {
         if(this.chartObject && this.chartObject.axisType == "x") {
            updateCanvas = true;
         }
      }

      if(updateCanvas) {
         this.updateCanvas();
      }
   }

   get vsWizard(): boolean {
      return this.contextProvider.vsWizard;
   }

   get vsWizardPreview(): boolean {
      return this.contextProvider.vsWizardPreview;
   }

   protected cleanup(): void {
      this.cancelRestore();
      this.clearDocMouseListener();
   }

   get cursor(): string {
      if(this.chartObject.axisFields && this.chartObject.axisFields.length == 0) {
         return null;
      }

      let cursor: string;

      switch(this.getAreaName()) {
         case "bottom_x_axis":
         case "top_x_axis":
            cursor = "row-resize";
            break;
         case "right_y_axis":
         case "left_y_axis":
            cursor = "col-resize";
            break;
         default:
            cursor = null;
            break;
      }

      return cursor;
   }

   showDrill(): void {
      if(!this.drillVisible) {
         this.drillVisible = true;
         this.changeRef.detectChanges();
      }
   }

   hideDrill(leaveDrillArea: boolean): void {
      if(leaveDrillArea) {
         this.drillHover = false;
      }

      if(this.drillVisible && !this.drillHover) {
         this.drillVisible = false;
         this.changeRef.detectChanges();
      }
   }

   hoverOverDrill(): void {
      if(!this.drillHover) {
         this.drillHover = true;
         this.changeRef.detectChanges();
      }
   }

   private emitTooltip(regions: ChartRegion[]): void {
      const tipInfo = regions
         .filter(r => r != null)
         .map(region => ({ tipIndex: region.tipIdx, region: region }))
         .find(ti => ti.tipIndex >= 0);
      this.showTooltip.emit(tipInfo);
   }

   private emitCursor(eventX: number, eventY: number): void {
      let cursor = null;
      const margin = 5;
      this.resizeIdx = 0;

      switch(this.getAreaName()) {
      case "bottom_x_axis":
         if(eventY < margin) {
            cursor = this.cursor;
         }
         break;
      case "top_x_axis":
         for(let i = this.chartObject.axisSizes.length - 1; i >= 0; i--) {
            if(Math.abs(eventY - this.chartObject.axisSizes[i]) < margin) {
               cursor = this.cursor;
               this.resizeIdx = i;
               break;
            }

            eventY -= this.chartObject.axisSizes[i];
         }
         break;
      case "right_y_axis":
         if(eventX < margin) {
            cursor = this.cursor;
         }
         break;
      case "left_y_axis":
         for(let i = 0; i < this.chartObject.axisSizes.length; i++) {
            if(Math.abs(eventX - this.chartObject.axisSizes[i]) < margin) {
               let period = false;

               if(i == 0) {
                  period = this.chartObject.regions.some(r => r.period);
               }

               // resizing of period axis is not supported
               if(!period) {
                  cursor = this.cursor;
                  this.resizeIdx = i;
               }

               break;
            }

            eventX -= this.chartObject.axisSizes[i];
         }
         break;
      }

      if(this.resizeCursor != cursor) {
         this.resizeCursor = this.resizeEnable ? cursor : null;
         this.changeCursor.emit(this.resizeCursor);
      }
   }

   private emitDrill(index: number, drillOp: string): void {
      if(this.chartObject.axisType == "x") {
         index = this.chartObject.axisOps.length - index - 1;
      }

      let axisType = this.chartObject.axisType;
      let field = this.chartObject.axisFields[index];
      this.drill.emit({
         axisType: axisType,
         field: field,
         drillOp: drillOp
      });
   }

   private emitFlyover(chartSelection: ChartSelection): void {
      let regions = chartSelection.regions;
      let containsDim = this.selectionContaisDim(chartSelection);

      if(!containsDim && regions && regions?.length != 0) {
         return;
      }

      const flyoverPayload = Object.assign(chartSelection, {
         context: this.getContext(),
         canvasX: this.canvasX,
         canvasY: this.canvasY
      });

      this.sendFlyover.emit(flyoverPayload);
   }

   private emitDataTip(chartSelection: ChartSelection): void {
      let regions = chartSelection.regions;
      let containsDim = this.selectionContaisDim(chartSelection);

      if(!containsDim && regions && regions?.length != 0) {
         return;
      }

      this.showDataTip.emit(chartSelection);
   }

   private selectionContaisDim(chartSelection: ChartSelection): boolean {
      let regions = chartSelection.regions;

      for(let region of regions) {
         let dimensionName = ChartTool.getDim(this.model, region);

         if(!!dimensionName) {
            return true;
         }
      }

      return false;
   }

   drillDown(index: number): void {
      this.emitDrill(index, "+");
   }

   drillUp(index: number): void {
      this.emitDrill(index, "-");
   }

   clickSort(event: MouseEvent): void {
      event.stopPropagation();
      this.sortAxis.emit();
   }

   /**
    * Mousemove emit tooltip and cusor style
    */
   onMove(event: MouseEvent): void {
      let target: any = event.target;

      if(!!target && target.className == "sort-ascending-icon") {
         event.stopPropagation();
         return;
      }

      if(this.resizeHandling()) {
         return;
      }

      const eventX = event.offsetX + this.scrollLeft;
      const eventY = event.offsetY + this.scrollTop;
      const regions = this.getTreeRegions(eventX, eventY);

      this.isLinkPointer(regions);
      this.updateHover(regions);
      let chartSelection = {
         chartObject: this.chartObject,
         regions: regions
      };

      if(this.dataTip && !this.dataTipOnClick) {
         this.debounceService.debounce(this.debounceKey, () => {
            this.emitDataTip(chartSelection);
         }, 100, []);
      }
      else {
         this.emitTooltip(regions);
      }

      this.emitCursor(eventX, eventY);

      if(this.flyover && !this.flyOnClick) {
         this.emitFlyover(chartSelection);
      }
   }

   @HostListener("document:keydown.alt", ["$event"])
   onAltDown(event) {
      this.altDown = true;
   }

   @HostListener("document:keyup.alt", ["$event"])
   onAltUp(event: KeyboardEvent) {
      this.altDown = false;
      event.preventDefault();
   }

   private resizeHandling(): boolean {
      return this.isMouseDown && !!this.resizeCursor;
   }

   private isLinkPointer(regions: ChartRegion[]): void {
      let findlink = null;

      if(!!this.links) {
         this.links.forEach((link) => {
         let linkPoint: string[] = link.split("/");
            findlink = linkPoint && linkPoint.length == 3 && regions.some(region => {
               let row = Number(linkPoint[2]);
               let col = Number(linkPoint[1]);
               let currCol = ChartTool.colIdx(this.model, region);

               return col == -1 && region.rowIdx == row || row == -1 && currCol == col ||
                   col == currCol &&  region.rowIdx == row;
            });
         });
      }

      let hyperlinkRegion: ChartRegion =
         regions.find(r => !!r && !!r.hyperlinks && r.hyperlinks.length > 0);
      this.linkHit = !!findlink || (!!hyperlinkRegion && !!this.supportHyperlink);
      // the modern look with the hyperlink indicator off shows no pointer over a link; a click on
      // it still opens it (linkHit)
      this.isShowPointer = this.linkHit && !(this.vizModern && !this.hyperlinkIndicator);
   }

   onDown(event: MouseEvent): void {
      // a press on the area gives it focus, but not the keyboard's: no ring
      if(event.type === "pointerdown" || event.type === "mousedown") {
         this.pointerFocus = true;

         if(this.ringOn) {
            this.ringOn = false;
            this.refreshRing();
         }
      }

      // A press on the sort icon is not an axis gesture: disarm so the matching pointerup
      // doesn't select the label under the icon or start a resize.
      if(this.isSortIconEvent(event)) {
         this.isMouseDown = false;
         return;
      }

      if(event.type === "pointerdown" ||
         event.type === "mousedown" && !GuiTool.supportPointEvent())
      {
         this.isMouseDown = true;
         this.eventYdown = event.clientY;
         this.eventXdown = event.clientX;

         if(this.resizeHandling()) {
            const regions = this.getTreeRegions(this.eventXdown, this.eventYdown);
            this.startAxisResize.emit(this.createAxisResizeInfo(regions));

            if(!this.mouseUpResizeListener) {
               this.mouseUpResizeListener = this.renderer.listen(
                  "document", "mouseup", (evt: MouseEvent) => {
                     this.clearResizeStatus();
                  });
            }
         }
      }
   }

   onUp(event: MouseEvent): void {
      this.pointerFocus = false;

      if(this.isMouseDown && event.clientX == this.eventXdown && event.clientY == this.eventYdown &&
         !this.isSortIconEvent(event) &&
         (event.type === "pointerup" || event.type === "contextmenu"
         || event.type === "mouseup" && !GuiTool.supportPointEvent()))
      {
         let clientRect = this.objectCanvas.nativeElement.getBoundingClientRect();
         let objLeft = clientRect.left;
         let objTop = clientRect.top;
         let x1 = (event.clientX - objLeft) / this.viewsheetScale + this.canvasX;
         let y1 = (event.clientY - objTop) / this.viewsheetScale + this.canvasY;

         const regions = this.getTreeRegions(x1, y1, x1, y1)
            .filter((region) => !!region && !region.noselect);

         // Don't do anything when right clicking on a selected region.
         if(event.which != 3 ||
            !ChartTool.isRegionSelected(this.chartSelection, this.chartObject.areaName,
                                        regions[0]))
         {
            // Select Region
            this.selectRegion.emit({
               chartObject: this.chartObject,
               context: this.getContext(),
               canvasX: this.canvasX,
               canvasY: this.canvasY,
               regions: regions,
               isCtrl: event.ctrlKey || event.metaKey,
               isShift: event.shiftKey
            });

            if(this.flyover) {
               const flyoverPayload = {
                  chartObject: this.chartObject,
                  areaName: this.getAreaName(),
                  regions,
                  context: this.getContext(),
                  canvasX: this.canvasX,
                  canvasY: this.canvasY
               };

               this.sendFlyover.emit(flyoverPayload);
            }

            if(this.dataTipOnClick && this.dataTip) {
               const hasHyperlinks = regions.some(r => r && r.hyperlinks != null);
               this.emitClickDataTip(hasHyperlinks, event, x1, y1,
                  s => this.emitDataTip(s));
            }
         }
      }

      this.clearResizeStatus();
   }

   onClick(event: MouseEvent): void {
      const eventX = event.offsetX + this.scrollLeft;
      const eventY = event.offsetY + this.scrollTop;
      const regions = this.getTreeRegions(eventX, eventY);
      // Show hyperlinks
      let hyperlinkRegion: ChartRegion;

      // Only allow a hyperlink to show if we don't click + drag
      hyperlinkRegion = regions.find((region) => region && region.hyperlinks != null);

      if(this.isShowPointer || this.linkHit || hyperlinkRegion) {
         this.showHyperlink.emit(event);
      }
   }

   private clearResizeStatus(): void {
      this.changeCursor.emit(this.resizeCursor = null);
      this.isMouseDown = false;
      this.clearDocMouseListener();
   }

   private clearDocMouseListener(): void {
      if(!!this.mouseUpResizeListener) {
         this.mouseUpResizeListener();
         this.mouseUpResizeListener = null;
      }
   }

   onDblClick(event: MouseEvent): void {
      if(this.isSortIconEvent(event)) {
         return;
      }

      this.brushChart.emit();
   }

   /**
    * Check if the event was raised on the sort icon, which sits inside the axis area and
    * would otherwise also be handled as a click on the axis label under it.
    */
   private isSortIconEvent(event: Event): boolean {
      return !!(event?.target as Element)?.closest?.(".axis__sort-icon");
   }

   /**
    * When the mouse leaves a chart object reset the tooltip and cursor
    */
   onLeave(event: MouseEvent): void {
      // the hover underline goes first: the early returns below leave the label
      if(this.hoverRegion) {
         this.hoverRegion = null;
         this.redrawCanvas();
      }

      if(!this.resizeHandling()) {
         this.changeCursor.emit(this.resizeCursor = null);
      }

      if(this.drillVisible) {
         // don't hide icon when moving mouse onto the icons
         if((<any> event.relatedTarget)?.classList?.contains("floating-icon")) {
            return;
         }

         // nor when moving onto the enlarged click area (or outset) of a drill pill
         if((<Element> event.relatedTarget)?.closest?.(".axis-drill-pill")) {
            return;
         }

         if(this.dataTip && !this.dataTipOnClick) {
            const cls = "current-datatip-" + this.dataTip.replace(/ /g, "_");
            const tipElement: HTMLElement = document.getElementsByClassName(cls)[0] as HTMLElement;

            if(!tipElement || !GuiTool.isMouseIn(tipElement, event) &&
               !GuiTool.parentContainsClass((event as any).toElement, cls))
            {
               let selection = {
                  chartObject: this.chartObject,
                  regions: []
               };

               this.debounceService.debounce(this.debounceKey, () => {
                  this.emitDataTip(selection);
               }, 100, []);
            }
         }

         // title may be on top of the axis. (55606)
         if(GuiTool.isMouseIn(this.axisArea.nativeElement, event, -1)) {
            return;
         }

         this.hideDrill(false);
         this.showTooltip.emit(null);
         this.changeRef.detectChanges();
      }

      if(this.flyover && !this.flyOnClick) {
         this.emitFlyover({
            chartObject: this.chartObject,
            regions: []
         });
      }
   }

   getDrillIconPosition(index: number): any {
      return this.chartObject.axisSizes.slice(0, index).reduce((a, b) => a + b +
                                                               (Math.abs(18 % Math.min(b , 18))), 0);
   }

   /**
    * The drill pill of a field sits at the trailing end of its row on an x axis, and at the top of
    * its column on a y axis. The sort icon takes the other end, so the two never share a corner.
    */
   getDrillIconLeft(i: number): number {
      if(this.chartObject.axisType == "y") {
         return this.getDrillIconPosition(i);
      }
      else if(this.chartObject.axisType == "x") {
         return this.vizModern ?
            Math.max(0, this.chartObject.layoutBounds.width - ChartAxisArea.DRILL_PILL_LENGTH) :
            -Math.min(this.chartObject.layoutBounds.x, 18);
      }

      return null;
   }

   /**
    * The top of the pill: the top of a y axis, and on an x axis the vertical centre of the labels of
    * the field's row (see {@link #getLabelCenter}); the stylesheet centres the pill on it.
    */
   getDrillIconTop(i: number): number {
      if(!this.vizModern) {
         return this.chartObject.axisType == "y" ?
            this.chartObject.layoutBounds.height - 22 : this.getDrillIconPosition(i);
      }

      if(this.chartObject.axisType == "y") {
         return 0;
      }

      const rowSize = this.chartObject.axisSizes?.[i] ?? this.chartObject.layoutBounds.height;
      return this.getDrillIconPosition(i) + this.getLabelCenter(rowSize);
   }

   /**
    * Where the label text of an x axis row is centred, from the top of the row. On a bottom axis the
    * labels sit in the lower part of the row, below the tick: ink rows 13 to 21 of a 24px row. On a
    * top axis the ticks face down, toward the plot, so the labels sit in the upper part instead.
    */
   private getLabelCenter(rowSize: number): number {
      return rowSize * (this.getAreaName() == "top_x_axis" ? 0.3 : 0.7);
   }

   public updateChartObject(): void {
      // the labels under the pointer belong to the old chart object
      this.hoverRegion = null;
      this.grid = null;
      this.syncFocus();

      if(this.chartObject.axisType == "x") {
         this.chartObject.axisOps = this.chartObject.axisOps.reverse();
      }
   }

   /**
    * Emit the scroll amount to chart area for synchronized scrolling
    *
    * @param event {UIEvent} the event that contains the scroll amount
    */
   onScroll(event: any): void {
      event.preventDefault();

      if((this.chartObject.axisType == "x" && this.scrollLeft != event.target.scrollLeft) ||
         (this.chartObject.axisType == "y" && this.scrollTop != event.target.scrollTop))
      {
         this.scrollAxis.emit(event);
      }
   }

   /**
    * Gather needed information for resizing a chart axis.
    * Logic taken from ResizeGrid.as createAxisRegions()
    *
    * @param regions the selected axis regions
    * @returns the AreaResizeInfo object
    */
   private createAxisResizeInfo(regions: ChartRegion[]): AreaResizeInfo {
      // minimum end position of cursor, equal start of axis
      let min: number;
      // max end position of cursor, equal to edge of chart content area
      let max: number;
      let areaName: ChartAreaName = this.getAreaName();
      let axisBounds = this.chartObject.layoutBounds;
      let vertical = false;

      // a row of y titles takes the top of the content bounds (y is down), so the bottom axis
      // can only be dragged up to the row's lower edge; the top axis limit is the content bottom
      const laneNet = this.model.titleLaneHeight || 0;

      if(areaName == "bottom_x_axis") {
         min = this.model.contentBounds.y + 1 + laneNet;
         max = axisBounds.y + axisBounds.height + 2;
      }
      else if(areaName == "top_x_axis") {
         min = axisBounds.y - 2;
         max = this.model.contentBounds.y + this.model.contentBounds.height - 1;
      }
      else if(areaName == "left_y_axis") {
         min = axisBounds.x - 2;
         max = this.model.contentBounds.x + this.model.contentBounds.width - 1;
         vertical = true;
      }
      else if(areaName == "right_y_axis") {
         min = this.model.contentBounds.x + 1;
         max = axisBounds.x + axisBounds.width + 2;
         vertical = true;
      }

      return {
         chartObject: this.chartObject,
         fields: this.chartObject.axisFields,
         resizeIdx: this.resizeIdx,
         regions: regions,
         minPosition: min,
         maxPosition: max,
         vertical: vertical,
         type: "axis"
      };
   }

   protected get canvasX(): number {
      return this.scrollLeft ? this.scrollLeft : 0;
   }

   protected get canvasY(): number {
      return this.scrollTop ? this.scrollTop : 0;
   }

   /**
    * The rows the area shows above its layout bounds. On a modern chart the first row of bottom
    * x axis tiles also holds the row above the axis, where the axis line can lie, so the area
    * grows up by that row while its canvas and contents stay in place. A classic chart's plot
    * paints that line, so its tiles start at the axis bounds.
    */
   get topBleed(): number {
      return this.vizModern && this.chartObject?.areaName === "bottom_x_axis" ? 1 : 0;
   }

   getTileTop(tile: ChartTile): number {
      return tile.row === 0 ? tile.bounds.y - this.topBleed : tile.bounds.y;
   }

   get showSortIcon(): boolean {
      // "none" means the axis cannot be sorted (a time axis, say), so there is nothing to show
      return !this.hideSortIcon && (this.drillVisible || this.onTitle) &&
         (!!this.chartObject ?
            !this.chartObject.sortFieldIsCalc &&
            (!this.vizModern || this.chartObject.sortOp !== "none") : true);
   }

   get minWidth(): number {
      if(this.showSortIcon) {
         // a modern chart's sort pill and drill hit areas are 24 wide; classic keeps 20
         return Math.max(this.chartObject.layoutBounds.width, this.vizModern ? 24 : 20);
      }

      return this.chartObject.layoutBounds.width;
   }

   loading(tile: ChartTile): void {
      tile.loaded = false;
      this.fireOnLoading();
   }

   loaded(status: boolean, tile: ChartTile) {
      if(this.isTileVisible(tile)) {
         tile.loaded = true;
         this.fireOnLoad(status);
      }
   }

   private fireOnLoading(): void {
      for(const tile of this.chartObject.tiles) {
         if(this.isTileVisible(tile) && !(tile as any).loaded) {
            this.onLoading.emit();
            break;
         }
      }
   }

   private fireOnLoad(status: boolean): void {
      let load_done = true;

      for(const tile of this.chartObject.tiles) {
         if(this.isTileVisible(tile) && (tile as any).loaded === false) {
            load_done = false;
         }
      }

      if(load_done) {
         this.onLoad.emit(status);
      }
   }

   /**
    * The sort icon is at the leading end of the axis, in the gap before the first label of an x
    * axis and at the bottom of a y axis, where the drill pills (trailing end, top) are not. On an x
    * axis this is the centre of the labels, and the stylesheet centres the icon on it.
    */
   getSortIconTop(axisOps: string[] = this.chartObject.axisOps): number {
      if(!this.vizModern) {
         const drillIconHeight: number = this.chartObject.axisType == "y" ? 22 : 0;
         const drillIcon = axisOps.findIndex(a => a !== "") != -1;

         if(this.drillVisible && drillIcon) {
            return this.chartObject.layoutBounds.height - drillIconHeight - 20;
         }

         return this.chartObject.layoutBounds.height - drillIconHeight;
      }

      const height = this.chartObject.layoutBounds.height;

      // the icon is 18px and the axis area clips what is outside it, so keep it inside the row
      return this.chartObject.axisType == "y" ?
         Math.max(0, height - ChartAxisArea.DRILL_PILL_LENGTH - 2) :
         Math.min(this.getLabelCenter(height), height - 9);
   }

   // ------------------------------------------------------------------------------------------
   // keyboard access to the linked labels (Bug #83491)

   /**
    * Whether the labels of this axis can be reached from the keyboard: the chart's own modern mark,
    * the viewer (not the Composer, its preview or the wizard), not a data-tip popup, and the label
    * colour the server rendered. The hyperlink indicator does not enter: with it off the stop and
    * the ring stay, only the hover underline and the touch dots go.
    */
   private get keyboardEnabled(): boolean {
      return this.vizModern && !!this.supportHyperlink && !this.previewMode && !this.isDataTip &&
         !this.vsWizard && !this.vsWizardPreview && !!this.chartObject?.labelColor;
   }

   /** The labels the keyboard reaches, arranged; empty when keyboard access is off. */
   private getGrid(): ChartFocusRing.Grid {
      if(!this.keyboardEnabled || !this.chartObject?.regions) {
         return { lines: [], all: [] };
      }

      if(!this.grid || this.gridRegions !== this.chartObject.regions ||
         this.gridModel !== this.model)
      {
         const regions = this.chartObject.regions;
         this.gridRegions = regions;
         this.gridModel = this.model;
         this.grid = ChartFocusRing.arrange(
            regions.filter(r => ChartFocusRing.isReachable(r, (x) => this.isAxisLine(x))),
            this.chartObject.areaName,
            (r) => this.model.regionMetaDictionary ? ChartTool.getDim(this.model, r) : "");
         this.obstacles = new Map<ChartRegion, number[][][]>();
         this.updateProxies();
      }

      return this.grid;
   }

   /** Whether the axis is one Tab stop: it has at least one label the keyboard reaches. */
   get keyboardStop(): boolean {
      return this.getGrid().all.length > 0;
   }

   get keyboardOrientation(): string {
      return this.chartObject?.axisType == "y" ? "vertical" : "horizontal";
   }

   /** The name of the stop: the field of the axis and "links", for example "Category links". */
   get keyboardName(): string {
      const fields = (this.chartObject?.axisFields || []).filter(f => !!f);
      return fields.length ? fields.join(", ") + " _#(js:links)" : "_#(js:links)";
   }

   /** The proxy the screen reader is told has focus. */
   get activeDescendant(): string {
      const label = this.ringLabel();
      return label ? this.proxyId(label.key) : null;
   }

   private proxyId(key: string): string {
      return this.idPrefix + "-" + (this.chartObject?.areaName || "axis") + "-label-" +
         key.replace(/\//g, "-");
   }

   /** The key of the label the ring is on, or null when no ring shows. */
   private ringKey(): string {
      return this.ringOn && this.focusKey != null && (this.hostFocused || this.menuOpen) &&
         this.keyboardEnabled ? this.focusKey : null;
   }

   private ringLabel(): ChartFocusRing.Label {
      const key = this.ringKey();
      return key == null ? null : this.getGrid().all.find(l => l.key === key) || null;
   }

   /** The text of the label for the screen reader: the tooltip text when there is one. */
   private labelName(region: ChartRegion): string {
      const tip = region.tipIdx >= 0 ? this.model?.stringDictionary?.[region.tipIdx] : null;
      const text = tip ? Tool.unescapeHTML(tip).replace(/<[^>]*>/g, "").trim() : "";
      return text || ChartTool.getVal(this.model, region) || "";
   }

   /** The labels in view get a hidden proxy for aria-activedescendant. */
   private updateProxies(): void {
      const grid = this.grid;

      if(!grid || !this.chartObject?.layoutBounds) {
         this.proxies = [];
         return;
      }

      const horizontal = this.chartObject.axisType != "y";
      const from = horizontal ? this.canvasX : this.canvasY;
      const to = from + (horizontal ? this.chartObject.layoutBounds.width :
                         this.chartObject.layoutBounds.height);

      this.proxies = grid.all
         .filter(l => l.key === this.focusKey || l.pos >= from && l.pos <= to)
         .map(l => {
            const links = l.region.hyperlinks.length;
            return {
               id: this.proxyId(l.key),
               key: l.key,
               name: this.labelName(l.region),
               role: links > 1 ? "button" : "link",
               hasMenu: links > 1,
               description: links > 1 ? Tool.formatCatalogString("_#(js:axis.label.linksMenu)", [links]) : "_#(js:link)",
               position: l.index + 1,
               size: grid.all.length
            } as AxisLabelProxy;
         });
   }

   /** Focus came to the area (Tab, Shift+Tab, a click or a script). */
   onHostFocus(): void {
      this.hostFocused = true;
      const byPointer = this.pointerFocus;
      this.pointerFocus = false;

      if(byPointer) {
         return;
      }

      const grid = this.getGrid();

      // the label last focused if it is still reachable, else the first
      const label = grid.all.find(l => l.key === this.focusKey) || grid.all[0];

      if(label) {
         this.focusLabel(label);
      }
   }

   /** Focus left the area; the ring stays while the link menu it opened is open. */
   onHostBlur(): void {
      this.hostFocused = false;
      // a press that ended elsewhere never reached onUp: it must not make the next Tab entry
      // look like a mouse focus
      this.pointerFocus = false;

      // an area that gets hidden loses its focus: the chart hides itself while it reloads after
      // a refresh or a model update, and nothing but this brings the focus back
      if(this.ringOn && this.isHidden()) {
         this.scheduleRestore(200);
      }

      this.refreshRing();
   }

   private isHidden(): boolean {
      const host: HTMLElement = this.axisArea?.nativeElement;
      return !!host && host.isConnected && getComputedStyle(host).visibility === "hidden";
   }

   private cancelRestore(): void {
      if(this.restoreTimer != null) {
         clearTimeout(this.restoreTimer);
         this.restoreTimer = null;
      }
   }

   /** Wait for the area to show again, then give it the focus, if the user has not moved it. */
   private scheduleRestore(tries: number): void {
      this.cancelRestore();

      this.restoreTimer = setTimeout(() => {
         this.restoreTimer = null;
         const host: HTMLElement = this.axisArea?.nativeElement;
         const active = document.activeElement;

         // the focus moved on, the host is gone or it is no stop any more (the More button took
         // the focus then, see syncFocus)
         if(!host?.isConnected || active && active !== document.body ||
            this.focusKey == null || !this.keyboardStop)
         {
            return;
         }

         if(this.isHidden()) {
            if(tries > 0) {
               this.scheduleRestore(tries - 1);
            }
         }
         else {
            host.focus({ preventScroll: true });
         }
      }, 50);
   }

   private focusLabel(label: ChartFocusRing.Label): void {
      this.focusKey = label.key;
      this.focusPos = label.pos;
      this.ringOn = true;
      this.updateProxies();
      this.ensureVisible(label);
      this.refreshRing();
      this.changeRef.detectChanges();
   }

   /**
    * Put the ring on or take it off: the canvas keeps the ring on top of the selection and
    * redraws now, not after the scroll debounce.
    */
   private refreshRing(): void {
      const canvas = this.getContext()?.canvas;
      CanvasOverlays.set(canvas, this.ringKey() != null ? this.overlay : null);
      this.redrawCanvas();
   }

   /** The keys of the stop. Moves are by visual order; Enter and Space do what a click does. */
   onKeydown(event: KeyboardEvent): void {
      if(!this.keyboardStop || event.altKey || event.ctrlKey || event.metaKey ||
         event.shiftKey)
      {
         return;
      }

      const horizontal = this.chartObject.axisType != "y";
      let move: ChartFocusRing.Move = null;
      let activate = false;

      switch(event.key) {
      case "ArrowRight":
         move = horizontal ? "next" : "across-forward";
         break;
      case "ArrowLeft":
         move = horizontal ? "previous" : "across-back";
         break;
      case "ArrowDown":
         move = horizontal ? "across-forward" : "next";
         break;
      case "ArrowUp":
         move = horizontal ? "across-back" : "previous";
         break;
      case "Home":
         move = "first";
         break;
      case "End":
         move = "last";
         break;
      case "Enter":
      case " ":
      case "Spacebar":
         activate = true;
         break;
      default:
         return;
      }

      event.preventDefault();
      event.stopPropagation();
      const grid = this.getGrid();
      let current = grid.all.find(l => l.key === this.focusKey) || grid.all[0];

      // the first key after a click only shows where the focus is
      if(!this.ringOn) {
         this.focusLabel(current);
         return;
      }

      if(activate) {
         this.activate(current);
         return;
      }

      // Up and Down on an x axis, Left and Right on a y axis, change the row or column; the
      // nearest to the plot is first, so "towards the plot" is towards the start
      const area = this.chartObject.areaName;
      const target = ChartFocusRing.move(grid, current, move,
                                         area === "top_x_axis" || area === "left_y_axis");

      if(target) {
         this.focusLabel(target);
      }
   }

   /**
    * Do what a click does: the label becomes the chart's selected region, then the link action
    * runs (a single link is followed, two or more open the menu at the ring).
    */
   private activate(label: ChartFocusRing.Label): void {
      const context = this.getContext();
      const regions = [label.region];

      this.selectRegion.emit({
         chartObject: this.chartObject,
         context,
         canvasX: this.canvasX,
         canvasY: this.canvasY,
         regions: regions,
         isCtrl: false,
         isShift: false
      });

      if(this.flyover) {
         this.sendFlyover.emit({
            chartObject: this.chartObject,
            areaName: this.getAreaName(),
            regions,
            context,
            canvasX: this.canvasX,
            canvasY: this.canvasY
         } as any);
      }

      this.showHyperlink.emit(this.anchoredEvent(label));
   }

   /**
    * The event the link action gets: a click at the lower left of the ring, 2 px below its
    * lower edge, marked as opened from the keyboard.
    */
   private anchoredEvent(label: ChartFocusRing.Label): MouseEvent {
      const canvas: HTMLCanvasElement = this.objectCanvas?.nativeElement;
      const rect = canvas?.getBoundingClientRect?.();
      const layout = this.ringLayout(label);
      const dpr = window.devicePixelRatio || 1;
      let x = rect?.left || 0;
      let y = rect?.top || 0;

      if(layout && rect) {
         x += Math.min(...layout.corners.map(c => c[0])) / dpr;
         y += Math.max(...layout.corners.map(c => c[1])) / dpr + 2;
      }

      const event = new MouseEvent("click", { clientX: x, clientY: y, button: 0,
                                             cancelable: true });
      const host: HTMLElement = this.axisArea?.nativeElement;
      const keyboard: KeyboardMenu = {
         returnFocus: host,
         closed: () => {
            const wasOpen = this.menuOpen;
            this.menuOpen = false;

            if(wasOpen) {
               this.refreshRing();
            }
         }
      };
      // one link is followed at once: only two or more open a menu
      this.menuOpen = label.region.hyperlinks.length > 1;
      (<any> event).keyboardMenu = keyboard;
      return event;
   }

   /** The ring of a label in device px on this canvas. */
   private ringLayout(label: ChartFocusRing.Label): ChartFocusRing.Layout {
      const context = this.getContext();

      if(!context || !label.region.textBox) {
         return null;
      }

      const dpr = window.devicePixelRatio || 1;
      const scale = this.viewsheetScale || 1;
      const k = dpr * scale;
      const region = ChartFocusRing.textRegion(label.region.textBox);
      const canvas = { x0: this.canvasX, y0: this.canvasY,
                       x1: this.canvasX + context.canvas.width / k,
                       y1: this.canvasY + context.canvas.height / k };
      const frees = ChartFocusRing.freeDistances(region, this.getObstacles(label.region), canvas);

      return ChartFocusRing.layout({
         region, frees, dpr, scale, offsetX: this.canvasX, offsetY: this.canvasY,
         canvasWidth: context.canvas.width, canvasHeight: context.canvas.height,
         labelColor: this.chartObject.labelColor, backgroundColor: this.chartObject.backgroundColor,
         bottomXAxis: this.chartObject.areaName === "bottom_x_axis"
      });
   }

   /** The polygons the ring must keep away from: the other labels and, on a y axis, its line. */
   private getObstacles(own: ChartRegion): number[][][] {
      const result: number[][][] = [];
      const yAxis = this.chartObject.axisType == "y";

      for(const region of this.chartObject.regions) {
         if(!region || region === own || !region.pts) {
            continue;
         }

         if(this.isAxisLine(region) && !yAxis) {
            continue;
         }

         let polys = this.obstacles.get(region);

         if(!polys) {
            if(ChartTool.hasLinkTextBox(region)) {
               const text = ChartFocusRing.textRegion(region.textBox);
               const rad = text.angle * Math.PI / 180;
               const corner = (a: number, c: number) => [
                  text.x + a * Math.cos(rad) - c * Math.sin(rad),
                  text.y + a * Math.sin(rad) + c * Math.cos(rad)];
               polys = [[corner(text.a0, text.c0), corner(text.a1, text.c0),
                         corner(text.a1, text.c1), corner(text.a0, text.c1)]];
            }
            else {
               polys = ChartFocusRing.regionPolygons(region);
            }

            this.obstacles.set(region, polys);
         }

         result.push(...polys);
      }

      return result;
   }

   /** Draw only the ring, on top of whatever is on the canvas. */
   private drawRing(): void {
      const context = this.getContext();
      const label = this.ringLabel();

      if(!context) {
         return;
      }

      CanvasOverlays.painted(context.canvas);

      if(!label) {
         return;
      }

      const layout = this.ringLayout(label);

      if(layout) {
         ChartFocusRing.draw(context, layout);
      }
   }

   /**
    * Scroll the axis by the least amount that shows the whole ring and 8 px beyond it.
    */
   private ensureVisible(label: ChartFocusRing.Label): void {
      if(!this.chartObject?.layoutBounds) {
         return;
      }

      const horizontal = this.chartObject.axisType != "y";
      const scale = this.viewsheetScale || 1;
      const text = ChartFocusRing.textRegion(label.region.textBox);
      const rad = text.angle * Math.PI / 180;
      const xs: number[] = [];
      const ys: number[] = [];

      for(const [a, c] of [[text.a0, text.c0], [text.a1, text.c0], [text.a1, text.c1],
                           [text.a0, text.c1]])
      {
         xs.push(text.x + a * Math.cos(rad) - c * Math.sin(rad));
         ys.push(text.y + a * Math.sin(rad) + c * Math.cos(rad));
      }

      // what the ring reaches past the text: the wanted centre and its half stroke, or the band
      const reach = (ChartFocusRing.BAND_ROOM +
                     ChartFocusRing.SCROLL_MARGIN) / scale;
      const low = Math.min(...(horizontal ? xs : ys)) - reach;
      const high = Math.max(...(horizontal ? xs : ys)) + reach;
      const size = horizontal ? this.chartObject.layoutBounds.width :
         this.chartObject.layoutBounds.height;
      const current = horizontal ? this.canvasX : this.canvasY;
      let target = current;

      if(low < current) {
         target = low;
      }
      else if(high > current + size) {
         target = high - size;
      }

      const max = horizontal ?
         Math.max(0, (this.chartObject.bounds?.width || 0) - size) :
         Math.max(0, (this.chartObject.bounds?.height || 0) - size);
      target = Math.max(0, max > 0 ? Math.min(target, max) : target);

      if(target === current) {
         return;
      }

      this.scrollAxis.emit({ target: { scrollLeft: horizontal ? target : this.scrollLeft,
                                       scrollTop: horizontal ? this.scrollTop : target } });
   }

   /**
    * After a refresh or a new model: keep the ring on the same label (metaIdx + rowIdx +
    * valIdx), else on the nearest label that is left, else give up the stop.
    */
   private syncFocus(): void {
      if(this.focusKey == null) {
         return;
      }

      const grid = this.getGrid();

      if(grid.all.length == 0) {
         const hadFocus = this.hostFocused || this.restoreTimer != null;
         this.cancelRestore();
         this.focusKey = null;
         this.ringOn = false;
         CanvasOverlays.set(this.getContext()?.canvas, null);

         if(hadFocus) {
            this.focusMoreButton();
         }

         return;
      }

      let label = grid.all.find(l => l.key === this.focusKey);

      if(!label) {
         label = grid.all.reduce((best, l) =>
            Math.abs(l.pos - this.focusPos) < Math.abs(best.pos - this.focusPos) ? l : best);
         this.focusKey = label.key;
      }

      this.focusPos = label.pos;
      this.updateProxies();
   }

   /** Focus goes to the "More..." button of the chart, when the area it was in is no stop now. */
   private focusMoreButton(): void {
      let node: HTMLElement = this.axisArea?.nativeElement;

      while(node) {
         // never past this chart: an ancestor with other charts in it has their buttons too
         if(node.querySelectorAll?.("vs-chart").length > 1) {
            return;
         }

         const more = node.querySelector?.(".mini-toolbar-kebab") as HTMLElement;

         if(more) {
            more.focus();
            return;
         }

         node = node.parentElement;
      }
   }
}
