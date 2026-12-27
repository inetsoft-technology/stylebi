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
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   Input,
   NgZone,
   OnChanges,
   OnDestroy, OnInit,
   Output,
   QueryList, Renderer2,
   SimpleChanges,
   ViewChild,
   ViewChildren
} from "@angular/core";
import { Observable, Subject, Subscription } from "rxjs";
import { AssetEntry } from "../../../../../shared/data/asset-entry";
import { Tool } from "../../../../../shared/util/tool";
import { ChartBindingModel } from "../../binding/data/chart/chart-binding-model";
import { AssetUtil } from "../../binding/util/asset-util";
import { BaseFormatModel } from "../../common/data/base-format-model";
import { ChartViewDropTarget } from "../../common/data/dnd-transfer";
import { DragEvent } from "../../common/data/drag-event";
import { Point } from "../../common/data/point";
import { Rectangle, Rectangular } from "../../common/data/rectangle";
import { DndService } from "../../common/dnd/dnd.service";
import { GraphTypes } from "../../common/graph-types";
import { ChartConstants } from "../../common/util/chart-constants";
import { GuiTool } from "../../common/util/gui-tool";
import { ChartActions } from "../../vsobjects/action/chart-actions";
import { VSChartModel } from "../../vsobjects/model/vs-chart-model";
import { VSFormatModel } from "../../vsobjects/model/vs-format-model";
import { InteractInfo } from "../../widget/resize/element-interact.directive";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { AreaResizeInfo } from "../model/area-resize-info";
import { Axis } from "../model/axis";
import { ChartAreaName } from "../model/chart-area-name";
import { ChartDrillInfo } from "../model/chart-drill-info";
import { ChartModel } from "../model/chart-model";
import { ChartObject } from "../model/chart-object";
import { ChartRegion } from "../model/chart-region";
import { ChartSelection } from "../model/chart-selection";
import { ChartTool } from "../model/chart-tool";
import { FlyoverData } from "../model/flyover-data";
import { FlyoverInfo } from "../model/flyover-info";
import { Legend } from "../model/legend";
import { LegendContainer } from "../model/legend-container";
import { LegendResizeInfo } from "../model/legend-resize-info";
import { PlotScaleInfo } from "../model/plot-scale-info";
import { TooltipInfo } from "../model/tooltip-info";
import { ChartService } from "../services/chart.service";
import { ChartObjectAreaBase } from "./chart-object-area-base";
import { ChartPlotArea } from "./chart-plot-area.component";
import { Plot } from "../model/plot";
import { PagingControlModel } from "../../vsobjects/model/paging-control-model";
import { PagingControlService } from "../../common/services/paging-control.service";
import { ChartNavBar } from "./chart-nav-bar.component";
import { ChartLegendArea } from "./chart-legend-area.component";
import { ChartLegendContainer } from "./chart-legend-container.component";
import { ChartTitleArea } from "./chart-title-area.component";
import { TooltipDirective } from "../../widget/tooltip/tooltip.directive";
import { ChartAxisArea } from "./chart-axis-area.component";
import { ChartFacetArea } from "./chart-facet.component";
import { MouseEventDirective } from "../../widget/mouse-event/mouse-event.directive";
import { OutOfZoneDirective } from "../../widget/directive/out-of-zone.directive";
import { NgStyle } from "@angular/common";
import { tailAxisForChartType } from "./chart-tail-config";
import { TailAxis } from "../../widget/tooltip/tooltip-tail-placement";

@Component({
    selector: "chart-area",
    templateUrl: "chart-area.component.html",
    styleUrls: ["chart-area.component.scss"],
    imports: [
    NgStyle,
    OutOfZoneDirective,
    MouseEventDirective,
    ChartFacetArea,
    ChartAxisArea,
    TooltipDirective,
    ChartPlotArea,
    ChartTitleArea,
    ChartLegendContainer,
    ChartLegendArea,
    ChartNavBar
]
})
export class ChartArea implements OnInit, OnChanges, OnDestroy {
   @Input() zIndex: number;
   @Input() supportHyperlink = true;
   @Input() emptyChart = false;
   @Input() backgroundColor: string;
   @Input() urlPrefix: string;
   @Input() suppressAnimation: boolean = false;
   @Input() format: BaseFormatModel;
   @Input() titleFormat: BaseFormatModel;
   @Input() hideSortIcon: boolean;
   @Input() showEmptyArea: boolean = false;
   @Input() noChartData: boolean = false;
   @Input() plotScaleInfo: PlotScaleInfo;
   @Input() titleVisible: boolean;
   @Input() viewerMode = false;
   @Input() previewMode = false;
   @Input() isBinding = false;
   @Input() container: Element;
   @Input() modelTS: number = 0; // used to force change detection
   @Input() isResizeVisible: (name: string) => boolean;
   @Input() links: string[]; //link locations
   @Input() bindingModel: ChartBindingModel;
   @Input() isVSChart: boolean = false;
   @Input() isDataTip: boolean = false;
   @Input() pan: boolean = false;
   @Input() dateComparisonDefined: boolean = false;
   @Input() emptyPlotLinkTooltip: string = null;
   // the label of a button shown in the plot area of an empty chart, e.g. to open its binding; no
   // button when null
   @Input() emptyActionLabel: string = null;
   // whether fields can be dropped onto the X and Y areas of an empty chart; false where they are
   // chosen some other way, as in the wizard
   @Input() dropEnabled: boolean = true;

   // org-level modern switch: with it off the empty chart keeps the plain X and Y areas
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // the dashed drop zones with their "Drop X field" and "Drop Y field" labels: the modern look of
   // an empty chart that can take a drop
   get modernZones(): boolean {
      return this.dropEnabled && this.vizShell;
   }
   @Output() onEmptyAction = new EventEmitter<void>();

   /**
    * Loads the tooltip of a region that has a tipKey instead of a tooltip in the string
    * dictionary (a chart with too many points). Emits the tooltip text, or null if there is
    * none. Without it, such a region has no tooltip.
    */
   @Input() tooltipLoader: (region: ChartRegion) => Observable<string> = null;
   @ViewChild("axisResize") axisResize_: ElementRef;
   onTitle: boolean = false;

   panMode: boolean = false;
   private pinchStart = 0;
   private pinchMove = 0;
   _model: ChartModel;
   mobileDevice: boolean = GuiTool.isMobileDevice();
   imageError: boolean = false;
   private axisImageError: boolean = false;
   private plotImageError: boolean = false;
   _selected: boolean;
   axisResizeLabel: string;
   private clearCanvasSubscription: Subscription;
   private scrollTopSubscription: Subscription;
   private scrollLeftSubscription: Subscription;
   private pagingControlTimeout: number = null;
   private flyoverApplied = false;

   @Input() set model(model: ChartModel) {
      this._model = model;
      this.imageError = false;
      this.axisImageError = false;
      this.plotImageError = false;

      if(this.clearCanvasSubscription) {
         this.clearCanvasSubscription.unsubscribe();
         this.clearCanvasSubscription = null;
      }

      if(this.scrollTopSubscription) {
         this.scrollTopSubscription.unsubscribe();
         this.scrollTopSubscription = null;
      }

      if(this.scrollLeftSubscription) {
         this.scrollLeftSubscription.unsubscribe();
         this.scrollLeftSubscription = null;
      }

      if(model) {
         if(model.clearCanvasSubject == null) {
            model.clearCanvasSubject = new Subject<any>();
            this.clearCanvasSubscription = model.clearCanvasSubject.subscribe((clearSelectionFlag) => {
               if(this.chartObjectRef) {
                  this.chartObjectRef.forEach((chartObject) => {
                     chartObject.clearCanvas();

                     if(!!clearSelectionFlag && (chartObject instanceof ChartPlotArea)) {
                        const plotArea = chartObject as ChartPlotArea;

                        // don't clear flyover if flyover is not applied. otherwise if chart1 and
                        // chart2 are each other's flyover target, selecting on one chart will
                        // cause the other to send a clear flyover event, causing multiple
                        // flyover events on a single selection. (60159)
                        if(plotArea.flyover && plotArea.flyOnClick && this.flyoverApplied) {
                           plotArea.clearSelection();
                           this.flyoverApplied = false;
                        }
                     }
                  });
               }
            });
         }

         if(model.chartSelection == null) {
            model.chartSelection = {
               chartObject: null,
               regions: null
            };
         }

         if(model.chartSelection.chartObject == null && model.chartSelection.regions == null) {
            model.clearCanvasSubject.next(null);
         }

         // When vs chart model change, need to re-init drop regions.
         this.initDropRegions();

         this.scrollTopSubscription = this.pagingControlService.scrollTop().subscribe(changed => {
            if(this.pagingControlService.getCurrentAssembly() === this.getAssemblyName()) {
               this.scrollTop = changed;
               this.showPagingControl();
            }
         });

         this.scrollLeftSubscription = this.pagingControlService.scrollLeft().subscribe(changed => {
            if(this.pagingControlService.getCurrentAssembly() === this.getAssemblyName()) {
               this.scrollLeft = changed;
               this.showPagingControl();
            }
         });
      }
   }

   get model(): ChartModel {
      return this._model;
   }

   @Input() set selected(selected: boolean) {
      this._selected = selected;

      if(selected) {
         // this setter runs while the parent view is being checked, and showPagingControl()
         // writes the model that viewer-app reads for its paging-control bindings. Writing it
         // synchronously changes an already-checked parent expression (NG0100), so publish it
         // after the current change detection pass instead. (Bug #76036)
         clearTimeout(this.pagingControlTimeout);
         this.pagingControlTimeout = window.setTimeout(() => {
            this.pagingControlTimeout = null;

            if(this._selected) {
               this.showPagingControl();
            }
         });
      }
   }

   get selected(): boolean {
      return this._selected;
   }

   get vsChartModel(): VSChartModel {
      return this._model as VSChartModel;
   }

   get axisResize(): ElementRef {
      return this.axisResize_;
   }

   paintNoDataChart(): boolean {
      if(this.isBinding) {
         return false;
      }

      if(this.previewMode || this.viewerMode) {
         return this.noChartData;
      }

      return false;
   }

   @Output() onSelectRegion = new EventEmitter<ChartSelection>();
   @Output() onDrill = new EventEmitter<ChartDrillInfo>();
   @Output() onSendFlyover = new EventEmitter<FlyoverData>();
   @Output() onShowDataTip = new EventEmitter<any>();
   @Output() onEndAxisResize = new EventEmitter<any>();
   @Output() onEndLegendResize = new EventEmitter<any>();
   @Output() onEndLegendMove = new EventEmitter<any>();
   @Output() onSortAxis = new EventEmitter<Axis>();
   @Output() onBrushChart = new EventEmitter<any>();
   @Output() onShowHyperlink = new EventEmitter<MouseEvent>();
   @Output() onScroll = new EventEmitter<Point>();
   @Output() onError = new EventEmitter<any>();
   @Output() onLoad = new EventEmitter<any>();
   /** Fired each time a plot tile's picture arrived, before the axes are necessarily loaded. */
   @Output() onPlotArrived = new EventEmitter<void>();
   @Output() onLoading = new EventEmitter<any>();
   @Output() onZoomIn = new EventEmitter<number>();
   @Output() onZoomOut = new EventEmitter<number>();
   @Output() onClearPanZoom = new EventEmitter<any>();
   @Output() onPanMap = new EventEmitter<Point>();
   @ViewChildren(ChartObjectAreaBase) chartObjectRef: QueryList<ChartObjectAreaBase<any>>;
   @ViewChild("dropRegionCanvas") dropRegionCanvas: ElementRef;
   @ViewChild("chartContainer") _chartContainer: ElementRef;
   @ViewChild("chartPlotArea") chartPlotArea: ChartPlotArea;

   private _clientRect: ClientRect;
   // x top area(contain x top axis and title)
   private xTopRegion: Rectangle;
   // x bottom area(contain x bottom axis)
   private xBottomRegion: Rectangle;
   // y left area(contain y left axis and title)
   private yLeftRegion: Rectangle;
   // y right area(contain y right axis and title)
   private yRightRegion: Rectangle;
   // the y and y2 title rectangles of a title row above the plot (empty otherwise); in that
   // case the y regions above are the axis columns only
   private yLeftTitleRegion: Rectangle = new Rectangle(0, 0, 0, 0);
   private yRightTitleRegion: Rectangle = new Rectangle(0, 0, 0, 0);
   // plot area (used to position scrollbar)
   plotRegion: Rectangle = new Rectangle(0, 0, 0, 0);
   // drop type
   private dropType: number = -1;
   private _plotLoaded = true;
   private _axisLoaded = true;
   private _loadingAxesSet = new Set<string>();
   private devicePixelRatioMedia: MediaQueryList;

   // Mouse position
   eventXdown: number;
   eventYdown: number;

   // Tooltip Handling
   // key of the point whose tooltip is requested or shown, see showLazyTooltip
   private lazyTipKey: string = null;
   private lazyTipTimer: any = null;
   private lazyTipSubscription: Subscription = null;
   // wait before requesting the tooltip, so moving the pointer over many points does not
   // request one for each
   static readonly LAZY_TIP_DELAY = 120;
   tooltipString: string = null;
   tooltipCSS: string = "widget__default-tooltip";
   tooltipTop: number = 0;
   tooltipLeft: number = 0;
   tooltipTail: boolean = false;
   tooltipTailAxis: TailAxis = "vertical";
   // this chart's own look, so its tooltip ignores the org shell class
   tooltipModern: boolean | null = null;
   /** Bound to the tooltip directive; called outside Angular on every hover. */
   tailAnchorFn = () => this.chartPlotArea?.tailAnchor ?? null;

   // Area resizer
   areaResizeInfo: AreaResizeInfo = null;
   resizeVertical: boolean;
   resizeLineTop: number;
   resizeLineLeft: number;

   // Mouse cursor changing
   currentCursor: string;

   // Browser independent scrollbar size, scrollbar no displayed on mobile
   scrollbarWidth: number = this.mobileDevice ? 0 : GuiTool.measureScrollbars();
   scrollLeft: number = 0;
   scrollTop: number = 0;
   // root position to re-apply once the content is sized; the first bind can be clamped
   private pendingScrollLeft: number = null;
   private pendingScrollTop: number = null;

   // Empty chart drag over highlight indicators
   xAxisHover: number = 0;
   yAxisHover: number = 0;

   mouseoverLegendRegion: ChartAreaName = "legend_content";

   get vsFormatModel(): VSFormatModel {
      return this.format as VSFormatModel;
   }

   // The currently selected regions and the chart object in which they are contained
   private get chartSelection(): ChartSelection {
      return this.model ? this.model.chartSelection : null;
   }

   constructor(private chartService: ChartService,
               private dndService: DndService,
               private scaleService: ScaleService,
               private changeDetectorRef: ChangeDetectorRef,
               private pagingControlService: PagingControlService,
               protected renderer: Renderer2,
               private ngZone: NgZone)
   {
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["modelTS"]) {
         this.initDropRegions();

         // binding scrollLeft is ignored if the container is not yet scrollable.
         // we increment a tiny amount after the proper sizes have been applied, and force
         // the scroll to be assigned again.
         setTimeout(() => {
            const pending = this.pendingScrollLeft != null || this.pendingScrollTop != null;

            if(this.pendingScrollLeft != null) {
               this.scrollLeft = this.pendingScrollLeft + 0.00000001;
               this.pendingScrollLeft = null;
            }
            else if(this.scrollLeft != 0) {
               this.scrollLeft += 0.00000001;
            }

            if(this.pendingScrollTop != null) {
               this.scrollTop = this.pendingScrollTop + 0.00000001;
               this.pendingScrollTop = null;
            }
            else if(this.scrollTop != 0) {
               this.scrollTop += 0.00000001;
            }

            // bind the root now, before a clamped scroll event can replace it
            if(pending) {
               this.changeDetectorRef.detectChanges();
            }
         });
      }

      if(changes["model"] || changes["modelTS"]) {
         this.tooltipCSS = this.model && this.model.tooltipStyle === "CARD"
            ? "widget__card-tooltip" : "widget__default-tooltip";
         // Tail needs a mark rect, only available from inline-svg tiles.
         this.tooltipTail = !!this.model && this.model.tooltipStyle === "CARD" &&
            !!this.model.inlineSvg;
         this.tooltipTailAxis = tailAxisForChartType(this.model?.chartType);
         this.tooltipModern = this.vsChartModel?.vizModern ?? null;
      }
   }

   ngOnInit() {
      this.ngZone.runOutsideAngular(() => {
         window.addEventListener("resize", this.onResize);

         this.devicePixelRatioMedia = window.matchMedia(`(resolution: ${window.devicePixelRatio}dppx)`);
         this.devicePixelRatioMedia.addEventListener("change", this.onDevicePixelRatioChange);
      });
   }

   private onResize = (): void => {
      GuiTool.resetScrollbarWidth();
      this.scrollbarWidth = this.mobileDevice ? 0 : GuiTool.measureScrollbars();
      this.changeDetectorRef.detectChanges();
   };

   private onDevicePixelRatioChange = (): void => {
      GuiTool.resetScrollbarWidth();
      this.scrollbarWidth = this.mobileDevice ? 0 : GuiTool.measureScrollbars();
      this.changeDetectorRef.detectChanges();
   };

   ngOnDestroy(): void {
      this.pendingScrollLeft = null;
      this.pendingScrollTop = null;
      window.removeEventListener("resize", this.onResize);
      this.devicePixelRatioMedia?.removeEventListener("change", this.onDevicePixelRatioChange);

      if(this.clearCanvasSubscription) {
         this.clearCanvasSubscription.unsubscribe();
         this.clearCanvasSubscription = null;
      }

      if(this.scrollTopSubscription) {
         this.scrollTopSubscription.unsubscribe();
      }

      if(this.scrollLeftSubscription) {
         this.scrollLeftSubscription.unsubscribe();
      }

      if(this.pagingControlTimeout != null) {
         clearTimeout(this.pagingControlTimeout);
         this.pagingControlTimeout = null;
      }

      this.cancelLazyTooltip();
   }

   public resetScrollPosition(oplot: Plot, nplot: Plot) {
      if(oplot == null || nplot == null) {
         this.scrollLeft = ChartArea.anchoredScroll(
            nplot?.scrollAnchorX, nplot?.layoutBounds?.width, nplot?.bounds?.width);
         this.scrollTop = ChartArea.anchoredScroll(
            nplot?.scrollAnchorY, nplot?.layoutBounds?.height, nplot?.bounds?.height);
         this.pendingScrollLeft = ChartArea.pendingScroll(nplot?.scrollAnchorX, this.scrollLeft);
         this.pendingScrollTop = ChartArea.pendingScroll(nplot?.scrollAnchorY, this.scrollTop);

         if(nplot != null && (this.scrollLeft != 0 || this.scrollTop != 0)) {
            this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
         }

         return;
      }

      let oldBounds: Rectangular = oplot.bounds;
      let newBounds: Rectangular = nplot.bounds;
      let oldLayoutBounds: Rectangular = oplot.layoutBounds;
      let newLayoutBounds: Rectangular = nplot.layoutBounds;

      if(oldBounds == null || newBounds == null || oldBounds.width != newBounds.width
         || oldLayoutBounds == null || newLayoutBounds == null || oldLayoutBounds.width != newLayoutBounds.width)
      {
         this.scrollLeft = ChartArea.anchoredScroll(
            nplot.scrollAnchorX, newLayoutBounds?.width, newBounds?.width);
         this.pendingScrollLeft = ChartArea.pendingScroll(nplot.scrollAnchorX, this.scrollLeft);
         this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
      }

      if(oldBounds == null || newBounds == null || oldBounds.height != newBounds.height
         || oldLayoutBounds == null || newLayoutBounds == null || oldLayoutBounds.height != newLayoutBounds.height)
      {
         this.scrollTop = ChartArea.anchoredScroll(
            nplot.scrollAnchorY, newLayoutBounds?.height, newBounds?.height);
         this.pendingScrollTop = ChartArea.pendingScroll(nplot.scrollAnchorY, this.scrollTop);
         this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
      }
   }

   // only a positive root position can be clamped by the unsized content
   private static pendingScroll(anchor: number, scroll: number): number {
      return anchor != null && scroll > 0 ? scroll : null;
   }

   // scroll offset that centres the anchor in the view, clamped to the content
   private static anchoredScroll(anchor: number, view: number, content: number): number {
      if(anchor == null || view == null || content == null) {
         return 0;
      }

      return Math.min(Math.max(anchor - view / 2, 0), Math.max(0, content - view));
   }

   private getSelectedString(chartSelection: ChartSelection = this.chartSelection): string {
      return ChartTool.getSelectedString(this.model, chartSelection);
   }

   /**
    * Get client position of this chart area.
    */
   get clientRect(): ClientRect {
      return this._clientRect || !this._chartContainer ?
         this._clientRect : this._chartContainer.nativeElement.getBoundingClientRect();
   }

   /**
    * Store the position clicked on the chart for hyperlinks and axis resizers
    */
   onDown(event: MouseEvent): void {
      this.eventXdown = event.clientX;
      this.eventYdown = event.clientY;

      // startResize methods are called before onDown() so event x/y is not available in
      // time to initialize resizeLine's in those methods
      if(this.areaResizeInfo) {
         this.initResizeLine();
         event.stopPropagation();
      }
   }

   onMove(event: MouseEvent): void {
      this.tooltipLeft = event.clientX;
      this.tooltipTop = event.clientY;
   }

   /**
    * Emit when clicking on the empty space in the legend area
    *
    * @param {MouseEvent} event
    */
   selectLegendBackground(event: MouseEvent): void {
      if(event.target === event.currentTarget) {
         this.clearSelection();
      }
   }

   // clear selection when right-clicking on chart background (not on a sub-component)
   clearSelectionOnBackground(event: MouseEvent): void {
      if(!(event.target as HTMLElement).closest(".chart-object-area")) {
         this.clearSelection();
      }
   }

   drill(payload: ChartDrillInfo): void {
      this.onDrill.emit(payload);
   }

   /**
    * Emitted from the chart objects. Clear all canvases then draw the emitted regions
    *
    * @param {Object}                     payload information about the selected region
    * @param {ChartObject}                payload.chartObject
    * @param {CanvasRenderingContext2D}   payload.context
    * @param {Array<ChartRegion>}         payload.regions
    * @param {boolean}                    payload.isCtrl
    */
   selectRegion(payload: any): void {
      let lastSelectedPlot = ChartTool.isPlotAreaSelected(this.model);

      if(((<any>this.model).multiSelect || payload.isCtrl) &&
         (Tool.isEquals(this.model.chartSelection.chartObject, payload.chartObject)))
      {
         this.model.chartSelection.regions =
            this.model.chartSelection.regions.concat(payload.regions);
      }
      else if(payload.isShift &&
              (Tool.isEquals(this.model.chartSelection.chartObject, payload.chartObject)))
      {
         const objRegions = this.model.chartSelection.chartObject.regions;
         const from = objRegions.indexOf(this.model.chartSelection.regions[0]);
         const to = objRegions.indexOf(payload.regions[0]);

         // a range needs both ends resolved, otherwise regions[-1] (undefined) would be
         // added to the selection (83160). If no anchor can be resolved, select the
         // clicked region as a plain click does. If the click hit no selectable region,
         // keep the current selection.
         if(from >= 0 && to >= 0) {
            this.model.chartSelection.regions = objRegions.slice(
               Math.min(from, to), Math.max(from, to) + 1);
         }
         else if(payload.regions.length > 0) {
            this.model.chartSelection.regions = payload.regions;
         }
      }
      else {
         this.model.chartSelection.regions = payload.regions;
      }

      // select all radar points to highlight the line (46142).
      if(GraphTypes.isRadar(this.model.chartType)) {
         const selectedLines = this.model.chartSelection.regions
            .filter(r => r.metaIdx == null)
            .map(r => r.rowIdx);
         this.model.plot.regions
            .filter(r => selectedLines.includes(r.rowIdx) && r.metaIdx == null &&
                    !this.model.chartSelection.regions.includes(r))
            .forEach(r => this.model.chartSelection.regions.push(r));
      }

      this.model.chartSelection.chartObject = payload.chartObject;
      this.model.chartSelection.rangeSelection = !!payload.rangeSelection;
      this.onSelectRegion.emit(this.model.chartSelection);
      this.chartObjectRef.forEach((chartObject) => chartObject.clearCanvas());
      let regions = this.model.chartSelection.regions;

      if(payload.chartObject.layoutBounds) {
         // this loop makes sure the selected region is drawn within the layout bounds.
         // for legend, the legend-content-bounds is the bounds without the border and padding
         // space, while legend item selection bounds may extends into padding. this
         // results in the selection bounds being clipped. to avoid this workaround, we
         // need to restructure legend-content-area include padding and shift the legend
         // items accordingly. that change is tricky so we will just workaround it here.
         regions = regions.map(region => {
            region = Tool.clone(region);

            if(ChartTool.areaType(this.model, region) == "legend") {
               for(let n = 0; n < region.pts.length; n++) {
                  for(let k = 0; k < region.pts[n].length; k++) {
                     if(region.segTypes[n].length == 1 && region.segTypes[n][0] == ChartTool.RECT) {
                        const y = region.pts[n][k][0][1];
                        if(y < payload.chartObject.layoutBounds.y) {
                           // height
                           region.pts[k][k][1][1] -= payload.chartObject.layoutBounds.y - y;
                           region.pts[n][k][0][1] = payload.chartObject.layoutBounds.y;
                        }
                     }
                  }
               }
            }

            return region;
         });
      }

      if(GraphTypes.isMap(this.vsChartModel.chartType) &&
         !ChartActions.isActionVisible(this.vsChartModel.actionNames,"MapSelectionEnabled")) {
         return;
      }

      ChartTool.drawRegions(payload.context, regions, payload.canvasX, payload.canvasY,
         this.scaleService.getCurrentScale(), undefined, undefined, false,
         payload.chartObject?.areaName, this.vsChartModel.vizModern);
      let nowSelectedPlot = ChartTool.isPlotAreaSelected(this.model);

      if(!nowSelectedPlot && !!this.chartPlotArea && this.model.hasFlyovers) {
         this.chartPlotArea.clearSelection();
      }
   }

   /**
    * Empties the plot's tiles ahead of their replacement, see ChartPlotArea.clearTiles().
    */
   clearTiles(): void {
      this.chartPlotArea?.clearTiles();
   }

   /** Plays the entrance animations of the plot again, see ChartInlineSvgDirective. */
   restartAnimations(): void {
      this.chartPlotArea?.restartAnimations();
   }

   /**
    * Clear the chart canvases and current selection
    */
   clearSelection(): void {
      this.model.chartSelection.regions = [];
      this.model.chartSelection.chartObject = null;

      if(this.chartObjectRef) {
         this.chartObjectRef.forEach((chartObject) => chartObject.clearCanvas());
      }

      this.onSelectRegion.emit();

      if(this.chartPlotArea != null) {
         this.chartPlotArea.clearSelection();
      }
   }

   clearPan() {
      if(this.chartPlotArea) {
         this.chartPlotArea.clearPan();
      }
   }

   /**
    * Given a selection send a flyover event. If there are already currently selected
    * regions on the plot then those should supersede the hover selection so use those
    * instead. Debounces every 100ms.
    */
   sendFlyover(payload: FlyoverInfo): void {
      const regions = ChartTool.getSelectedAxisRegions(this.model);
      let noAxisDimSelection = regions == null || regions.length == 0 ||
         regions.some(r => ChartTool.getDim(this.model, r) == null);
      let noPlotSelection = this.getSelectedRegions("plot_area").length === 0;
      let noCurrentSelection = noAxisDimSelection && noPlotSelection;
      const chartSelection = noCurrentSelection ? payload : undefined;
      const plotCondition = this.getSelectedString(chartSelection);
      this.flyoverApplied = true;

      this.onSendFlyover.emit({
         noCurrentSelection: noCurrentSelection,
         plotCondition: plotCondition,
         payload: payload
      });
   }

   /**
    * Show a datatip at the current mouse position.
    */
   showDataTip(payload: ChartSelection): void {
      this.onShowDataTip.emit({
         payload: payload,
         tooltipLeft: this.tooltipLeft,
         tooltipTop: this.tooltipTop,
      });
   }

   showTooltip(tipInfo: TooltipInfo, fromPlot: boolean = false): void {
      if(tipInfo?.region?.tipKey != null) {
         this.showLazyTooltip(tipInfo);
         return;
      }

      this.cancelLazyTooltip();
      const tipIndex = tipInfo ? tipInfo.tipIndex : -1;
      let tooltipString = Tool.unescapeHTML(this.model.stringDictionary[tipIndex]);

      if(!this.mobileDevice && tooltipString && tipInfo?.region?.hyperlinks &&
         tipInfo.region.hyperlinks.length == 1) {
         tooltipString += "_#(js:composer.graph.ctrlSelect)";
      }

      if(!this.mobileDevice && this.emptyPlotLinkTooltip && !tipInfo
         && fromPlot && (this.viewerMode || this.previewMode)) {
         tooltipString += this.emptyPlotLinkTooltip;
      }

      if(tooltipString != this.tooltipString) {
         this.tooltipString = tooltipString;
         this.detectChanges();
      }
   }

   /**
    * Show the tooltip of a point that is not in the string dictionary: it is requested from the
    * server after the pointer rests on the point for a moment. The tooltip of the point the
    * pointer was on before is removed at once, and the reply for it is ignored.
    */
   private showLazyTooltip(tipInfo: TooltipInfo): void {
      const region = tipInfo.region;
      const key = region.tipKey + "_" + (region.tipSub ?? -1) + "_" + this.model.tipVersion;

      // still the same point
      if(key == this.lazyTipKey) {
         return;
      }

      this.cancelLazyTooltip();
      this.lazyTipKey = key;

      if(this.tooltipString != null) {
         this.tooltipString = null;
         this.detectChanges();
      }

      if(!this.tooltipLoader) {
         return;
      }

      this.lazyTipTimer = setTimeout(() => {
         this.lazyTipTimer = null;

         this.lazyTipSubscription = this.tooltipLoader(region).subscribe(
            (tip) => {
               // the pointer is on another point now
               if(this.lazyTipKey != key || !tip) {
                  return;
               }

               let tooltipString = Tool.unescapeHTML(tip);

               if(!this.mobileDevice && tooltipString && region.hyperlinks &&
                  region.hyperlinks.length == 1)
               {
                  tooltipString += "_#(js:composer.graph.ctrlSelect)";
               }

               if(tooltipString != this.tooltipString) {
                  this.tooltipString = tooltipString;
                  this.detectChanges();
               }
            },
            () => this.lazyTipSubscription = null,
            () => this.lazyTipSubscription = null);
      }, ChartArea.LAZY_TIP_DELAY);
   }

   private cancelLazyTooltip(): void {
      this.lazyTipKey = null;

      if(this.lazyTipTimer != null) {
         clearTimeout(this.lazyTipTimer);
         this.lazyTipTimer = null;
      }

      if(this.lazyTipSubscription) {
         this.lazyTipSubscription.unsubscribe();
         this.lazyTipSubscription = null;
      }
   }

   /**
    * When mousedown on a resizeable part of an axis save the axis that is being resized
    * and the starting mouse position to calculate the difference later
    */
   startAxisResize(payload: ChartSelection): void {
      this.areaResizeInfo = <AreaResizeInfo> payload;
      this.resizeVertical = (<Axis> payload.chartObject).axisType == "y";
      this.detectChanges();
   }

   /**
    * When mousedown on a resizeable part of a legend area, save the area that is being resized
    * and the starting mouse position to calculate the difference later
    */
   startLegendResize(payload: AreaResizeInfo): void {
      this.areaResizeInfo = payload;
      this.resizeVertical = payload.vertical;
      this.detectChanges();
   }

   /**
    * Calculate the difference in the new position of the mouse and the old position
    * of the axis to figure out the new size of the resized axis. Then send the position
    * to the server
    */
   endAxisResize(event: MouseEvent): void {
      // get x0,x1 and y0,y1 relative to chart so we can compare to max and min positions
      // that relative to chart
      this.onEndAxisResize.emit({
         axisResizeInfo: this.areaResizeInfo,
         eventXdown: this.eventXdown - this.clientRect.left,
         eventYdown: this.eventYdown - this.clientRect.top,
         clientX: event.clientX - this.clientRect.left,
         clientY: event.clientY - this.clientRect.top
      });

      this.clearAxisResizeTip();
      this.areaResizeInfo = null;
      this.detectChanges();
   }

   clearAxisResizeTip() {
      this.renderer.setStyle(this.axisResize.nativeElement, "left", "unset");
      this.renderer.setStyle(this.axisResize.nativeElement, "right", "0");
      this.renderer.setStyle(this.axisResize.nativeElement, "top", "unset");
      this.renderer.setStyle(this.axisResize.nativeElement, "bottom", "0");
      this.renderer.setStyle(this.axisResize.nativeElement, "visibility", "hidden");
   }


   /**
    * Emit the resized legend boundary with its start and end position so the legend resize
    * event can be created.
    */
   endLegendResize(event: MouseEvent, legend: LegendContainer): void {
      this.onEndLegendResize.emit({
         legendResizeInfo: this.areaResizeInfo,
         eventXdown: this.eventXdown - this.clientRect.left,
         eventYdown: this.eventYdown - this.clientRect.top,
         clientX: event.clientX - this.clientRect.left,
         clientY: event.clientY - this.clientRect.top,
         aestheticType: legend.aestheticType,
         field: legend.field,
         targetFields: legend.targetFields,
         nodeAesthetic: legend.nodeAesthetic
      });

      this.areaResizeInfo = null;
      this.clearAxisResizeTip();
      this.detectChanges();
   }

   initResizeLine(): void {
      if(this.resizeVertical) {
         this.resizeLineLeft = this.eventXdown - this.clientRect.left;
      }
      else {
         this.resizeLineTop = this.eventYdown - this.clientRect.top;
      }
   }

   // call correct method to handle ending of area resizing
   endAreaResize(event: MouseEvent): void {
      if(this.areaResizeInfo.type == "axis") {
         this.endAxisResize(event);
      }
      else if(this.areaResizeInfo.type == "legend") {
         this.endLegendResize(event, (<LegendResizeInfo> this.areaResizeInfo).legend);
      }
   }

   /**
    * Update position of resize indication line.
    * @param event   the mouse move event
    */
   onResizeMove(event: MouseEvent): void {
      event.stopPropagation();
      let mouseX: number = event.clientX;
      let mouseY: number = event.clientY;
      let resizeTop = event.clientY;
      let resizeLeft = event.clientX;
      const label = this.axisResize.nativeElement.querySelector(".resize-label");

      this.renderer.setStyle(label, "top", "unset");
      this.renderer.setStyle(label, "left", "unset");

      if(this.resizeLineTop != 0 || this.resizeLineLeft != 0) {
         this.renderer.setStyle(this.axisResize.nativeElement, "left", resizeLeft + "px");
         this.renderer.setStyle(this.axisResize.nativeElement, "top", resizeTop + "px");
         this.renderer.setStyle(this.axisResize.nativeElement, "visibility", "visible");
      }

      if(this.resizeVertical) {
         // For axis area/legend just check max and min position which are relative to entire chart
         mouseX = mouseX - this.clientRect.left;
         mouseX = mouseX > this.areaResizeInfo.maxPosition ?
            this.areaResizeInfo.maxPosition : mouseX;
         mouseX = mouseX < this.areaResizeInfo.minPosition ?
            this.areaResizeInfo.minPosition : mouseX;
         this.resizeLineLeft = mouseX;

         if(this.resizeLineLeft != 0) {
            this.axisResizeLabel = Math.floor(this.resizeLineLeft) + "";
            this.renderer.setStyle(label, "left", mouseX + "px");
         }
      }
      else {
         mouseY = mouseY - this.clientRect.top;
         mouseY = mouseY > this.areaResizeInfo.maxPosition ?
            this.areaResizeInfo.maxPosition : mouseY;
         mouseY = mouseY < this.areaResizeInfo.minPosition ?
            this.areaResizeInfo.minPosition : mouseY;
         this.resizeLineTop = mouseY;

         if(this.resizeLineTop != 0) {
            this.axisResizeLabel = Math.floor(this.resizeLineTop) + "";
            this.renderer.setStyle(label, "top", mouseY + "px");
         }
      }

      label.innerHTML = this.axisResizeLabel;

      this.detectChanges();
   }

   endLegendMove(interactInfo: InteractInfo, legend: LegendContainer): void {
      this.onEndLegendMove.emit({
         interactInfo: interactInfo,
         aestheticType: legend.aestheticType,
         field: legend.field,
         targetFields: legend.targetFields,
         nodeAesthetic: legend.nodeAesthetic
      });
   }

   changeCursor(cursor: string): void {
      if(this.currentCursor !== cursor) {
         this.currentCursor = cursor;
         // Change cursor event comes from outside the zone
         this.detectChanges();
      }
   }

   /**
    * Get the selected chart region's hyperlinks and bubble it up to vs-chart
    */
   showHyperlink(event: MouseEvent): void {
      if(this.mobileDevice) {
         try {
            const selRegion = ChartTool.getSelectedRegions(this.model.chartSelection)[0];

            if(selRegion.hyperlinks && selRegion.hyperlinks.length > 0) {
               // on mobile, don't show tooltip and hyperlink at same time on click
               // or they will cover each other
               this.tooltipString = null;
            }
         }
         catch(e) {
         }
      }

      this.onShowHyperlink.emit(event);
   }

   sortAxis(axis: Axis): void {
      this.onSortAxis.emit(axis);
   }

   /**
    * Capture the scroll amount to dispatch to axis/plot for synchronized scrolling
    *
    * @param event {UIEvent} the event that contains the scroll amount
    */
   onWrapperScroll(event: any, horizontal: boolean): void {
      event.preventDefault();

      if(horizontal) {
         this.scrollLeft = event.target.scrollLeft;
      }
      else {
         this.scrollTop = event.target.scrollTop;
      }
      this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
   }

   /**
    * Apply scroll to all areas when one area is scrolled to keep them all synchronized.
    *
    * @param event   the scroll event on the child area
    */
   onScrollArea(event: any): void {
      this.scrollLeft = event.target.scrollLeft;
      this.scrollTop = event.target.scrollTop;
      this.cancelLazyTooltip();
      this.tooltipString = null;
      this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
   }

   /**
    * Apply scroll to all areas when one axis is scrolled to keep them all synchronized.
    *
    * @param event   the scroll event on the child axis
    */
   onScrollAxis(event: any, axis: Axis): void {
      // only update relevant scroll side
      if(axis.axisType == "x") {
         this.scrollLeft = event.target.scrollLeft;
      }
      else {
         this.scrollTop = event.target.scrollTop;
      }
      this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
   }

   /**
    * Return this chart's selected regions
    * @param areaName if passed, only return the specified area's selected regions
    * @returns {ChartRegion[]} A list of the selected ChartRegions
    */
   public getSelectedRegions(areaName: ChartAreaName = null): ChartRegion[] {
      return ChartTool.getSelectedRegions(this.model.chartSelection, areaName);
   }

   /**
    * The two-tone drop region pair, declared only on authoring surfaces (the composer canvas and the
    * binding editor); null when either is undeclared, so the viewer and themed pages keep the single
    * green stroke.
    */
   getDropRegionColors(): { stroke: string; halo: string } | null {
      const style = getComputedStyle(this.dropRegionCanvas.nativeElement);
      const stroke = style.getPropertyValue("--inet-composer-drop-region-stroke").trim();
      const halo = style.getPropertyValue("--inet-composer-drop-region-halo").trim();
      return stroke && halo ? { stroke, halo } : null;
   }

   private getDropRegionContext(): CanvasRenderingContext2D {
      return this.dropRegionCanvas.nativeElement.getContext("2d");
   }

   /**
    * Init drop regions.
    * @return true if internal value changed and requires a change detection
    */
   private initDropRegions(): void {
      let xTitle: ChartObject = ChartTool.getXTitle(this.model);
      let x2Title: ChartObject = ChartTool.getX2Title(this.model);
      let yTitle: ChartObject = ChartTool.getYTitle(this.model);
      let y2Title: ChartObject = ChartTool.getY2Title(this.model);
      let xBottomAxis: ChartObject = ChartTool.getXBottomAxis(this.model);
      let xTopAxis: ChartObject = ChartTool.getXTopAxis(this.model);
      let yLeftAxis: ChartObject = ChartTool.getYLeftAxis(this.model);
      let yRightAxis: ChartObject = ChartTool.getYRightAxis(this.model);

      this.xTopRegion = x2Title ? new Rectangle(
         x2Title.bounds.x,
         x2Title.bounds.y,
         xTopAxis.bounds.width,
         xTopAxis.bounds.height + x2Title.bounds.height) : new Rectangle(0, 0, 0, 0);

      this.xBottomRegion = xTitle ? new Rectangle(
         xBottomAxis.layoutBounds.x,
         xBottomAxis.layoutBounds.y,
         xBottomAxis.layoutBounds.width,
         xBottomAxis.layoutBounds.height + xTitle.bounds.height) : new Rectangle(0, 0, 0, 0);

      this.yLeftTitleRegion = new Rectangle(0, 0, 0, 0);
      this.yRightTitleRegion = new Rectangle(0, 0, 0, 0);

      if(this.model.titleLane) {
         // the title is a row above the plot, not a strip left of the axis: the axis column
         // and the title rectangle are separate regions (their union would cover the top of
         // the plot)
         this.yLeftRegion = yTitle && yLeftAxis ? new Rectangle(
            yLeftAxis.layoutBounds.x,
            yLeftAxis.layoutBounds.y,
            yLeftAxis.layoutBounds.width,
            yLeftAxis.layoutBounds.height) : new Rectangle(0, 0, 0, 0);
         this.yLeftTitleRegion = yTitle ? new Rectangle(
            yTitle.bounds.x, yTitle.bounds.y, yTitle.bounds.width, yTitle.bounds.height)
            : new Rectangle(0, 0, 0, 0);
         this.yRightRegion = y2Title && yRightAxis ? new Rectangle(
            yRightAxis.layoutBounds.x,
            yRightAxis.layoutBounds.y,
            yRightAxis.layoutBounds.width,
            yRightAxis.layoutBounds.height) : new Rectangle(0, 0, 0, 0);
         this.yRightTitleRegion = y2Title ? new Rectangle(
            y2Title.bounds.x, y2Title.bounds.y, y2Title.bounds.width, y2Title.bounds.height)
            : new Rectangle(0, 0, 0, 0);
      }
      else {
         this.yLeftRegion = yTitle ? new Rectangle(
            yTitle.bounds.x,
            yTitle.bounds.y,
            yTitle.bounds.width + yLeftAxis.layoutBounds.width,
            yTitle.bounds.height) : new Rectangle(0, 0, 0, 0);

         this.yRightRegion = y2Title ? new Rectangle(
            yRightAxis.layoutBounds.x,
            yRightAxis.layoutBounds.y,
            yRightAxis.layoutBounds.width + y2Title.bounds.width,
            yRightAxis.layoutBounds.height) : new Rectangle(0, 0, 0, 0);
      }

      this.plotRegion = this.model.plot ? new Rectangle(
         this.model.plot.layoutBounds.x,
         this.model.plot.layoutBounds.y,
         this.model.plot.layoutBounds.width,
         this.model.plot.layoutBounds.height) : new Rectangle(0, 0, 0, 0);
   }

   /**
    * Check whether the chart has any data (viewer/preview).
    */
   get noData(): boolean {
      if(this.showEmptyArea || this.model.invalid) {
         return false;
      }

      // Non-Cartesian charts (treemap/sunburst/circle-packing/icicle, polar (pie/radar),
      // relation, geo) never populate axes by design, so an empty axes array does not mean
      // the chart has no data — defer to the server's own noData flag for those instead.
      if(!GraphTypes.isRect(this.model.chartType)) {
         return !!this.model.noData;
      }

      return !this.model.axes || this.model.axes.length == 0;
   }

   /**
    * Used to highlight drop areas of empty chart.
    */
   public onAxisEnter(xAxis: boolean): void {
      xAxis ? this.xAxisHover++ : this.yAxisHover++;
   }

   /**
    * Used to highlight drop areas of empty chart.
    */
   public onAxisLeave(xAxis: boolean): void {
      xAxis ? this.xAxisHover-- : this.yAxisHover--;
   }

   /**
    * Drop data onto empty chart.
    */
   public onAxisDrop(event: DragEvent, xAxis: boolean): void {
      this.xAxisHover = 0;
      this.yAxisHover = 0;
      this.dropType = xAxis ? ChartConstants.DROP_REGION_X : ChartConstants.DROP_REGION_Y;
      this.onDrop(event);
   }

   getAllAxisNames(): string[] {
      let allAxis: string[] = [];
      let i: number = 0;

      for(let axis of this.model.axes) {
         for(let field of axis.axisFields) {
            allAxis[i++] = field;
         }
      }

      return allAxis;
   }

   /**
    * Drag dimension col to charView's axis area when X/Y pane has same col
    * Shouldn't draw border.
    */
   isDrawAxisBorder(): boolean {
      const dragCols = this.dndService.getTransfer().column;
      const axesNames = this.getAllAxisNames();

      if(dragCols && axesNames) {
         for(let col of dragCols) {
            let paths = col.path.split("/");
            let colParentLabel = paths[paths.length - 2];
            let colLabel = paths[paths.length - 1];

            for(let axesName of axesNames) {
               if("_#(js:Dimensions)" == colParentLabel && axesName == colLabel) {
                  return false;
               }
            }
         }
      }

      return true;
   }

   /**
    * Drag over to draw drop border.
    */
   public dragOver(event: DragEvent): void {
      if(!this.emptyChart) {
         const canvas: HTMLCanvasElement = this.dropRegionCanvas.nativeElement;
         const containerBounds = (<Element> event.currentTarget).getBoundingClientRect();
         let eventX = event.clientX - containerBounds.left;
         let eventY = event.clientY - containerBounds.top;
         canvas.width = containerBounds.width;
         canvas.height = containerBounds.height;

         this.drawDropRegion(eventX, eventY);
         event.preventDefault();
      }
   }

   public dragLeave(event: DragEvent): void {
      if(!this.emptyChart) {
         this.dropType = -1;
         this.chartService.clearCanvas(this.getDropRegionContext());
      }
   }

   public onDrop(event: DragEvent): void {
      event.preventDefault();

      if(this.dropType == -1 || !this.isDropAcceptable(event)) {
         if(!this.emptyChart) {
            this.chartService.clearCanvas(this.getDropRegionContext());
         }

         return;
      }

      let entriesValue: string = null;

      if(!!event.dataTransfer.getData("text")) {
         const data: any = JSON.parse(event.dataTransfer.getData("text"));
         entriesValue = data.column;
      }

      // Only support drag from tree.
      if(entriesValue == null || entriesValue == "") {
         if(!this.emptyChart) {
            this.chartService.clearCanvas(this.getDropRegionContext());
         }

         return;
      }

      const elem: string = this.getAssemblyName();
      let dtarget: ChartViewDropTarget = new ChartViewDropTarget(this.dropType + "", elem);
      this.dndService.processOnDrop(event, dtarget);

      if(!this.emptyChart) {
         this.chartService.clearCanvas(this.getDropRegionContext());
      }
   }

   private getAssemblyName(): string {
      return this.model.hasOwnProperty("absoluteName") ?
         this.model["absoluteName"] : this.model["objectName"];
   }

   private isDropAcceptable(event: DragEvent): boolean {
      if(this.model.multiStyles || !event.dataTransfer.getData("text")) {
         return true;
      }

      const data: any = JSON.parse(event.dataTransfer.getData("text"));
      let entriesValue: any[] = data.column;

      if(!entriesValue || entriesValue.length == 0) {
         return false;
      }

      let entry: any = entriesValue[0];
      let cubeType: string = entry.properties["cube.column.type"];
      let ctype: number = cubeType ? parseInt(cubeType, 10) : 0;
      let isBindMeasure: boolean = false;
      const isDim: boolean = !AssetUtil.isMeasure(entry);

      if(cubeType) {
         isBindMeasure = (ctype & 1) == 1;
      }
      else if(entry.path && this.bindingModel) {
         const name = entry.path.substring(entry.path.lastIndexOf("/") + 1);
         const allfields = this.bindingModel.xfields.concat(this.bindingModel.yfields);

         if(this.bindingModel.colorField != null) {
            allfields.push(this.bindingModel.colorField.dataInfo);
         }

         if(this.bindingModel.shapeField != null) {
            allfields.push(this.bindingModel.shapeField.dataInfo);
         }

         if(this.bindingModel.sizeField != null) {
            allfields.push(this.bindingModel.sizeField.dataInfo);
         }

         if(this.bindingModel.textField != null) {
            allfields.push(this.bindingModel.textField.dataInfo);
         }

         allfields.push(this.bindingModel.openField);
         allfields.push(this.bindingModel.closeField);
         allfields.push(this.bindingModel.lowField);
         allfields.push(this.bindingModel.highField);

         isBindMeasure = allfields
            .filter(a => a && a.measure)
            .some(a => a.name == name);
      }

      if(this.dropType == ChartConstants.DROP_REGION_Y2 && !this.isY2Supported()) {
         return false;
      }

      if(this.dropType == ChartConstants.DROP_REGION_X ||
         this.dropType == ChartConstants.DROP_REGION_X2)
      {
         return this.isXAcceptable(isBindMeasure, isDim);
      }
      else if(this.dropType == ChartConstants.DROP_REGION_Y ||
         this.dropType == ChartConstants.DROP_REGION_Y2)
      {
         return this.isYAcceptable(isBindMeasure, isDim);
      }
      else if(this.dropType == ChartConstants.DROP_REGION_GEO) {
         return this.isGeoAcceptable(entry);
      }

      return true;
   }

   private isXAcceptable(isBindMeasure: boolean, isDim): boolean {
      return !isBindMeasure || GraphTypes.supportsInvertedChart(this.model.chartType);
   }

   private isYAcceptable(isBindMeasure: boolean, isDim: boolean = false): boolean {
      return !isBindMeasure || !GraphTypes.isCandle(this.model.chartType)
         && !GraphTypes.isStock(this.model.chartType)
         && !GraphTypes.isTreemap(this.model.chartType);
   }

   private isGeoAcceptable(entry: AssetEntry): boolean {
      if(entry && entry.properties) {
         return entry.properties["mappingStatus"] !== undefined;
      }

      return false;
   }

   /**
    * Draw drop border by canvas and ensure drop type.
    */
   private drawDropRegion(eventX: number, eventY: number): void {
      let minAxis: number = 4;
      let edge: number = 15;
      let box: Rectangle = null;

      if(this.xTopRegion.contains(eventX, eventY) && this.isDrawAxisBorder()) {
         this.dropType = ChartConstants.DROP_REGION_X2;

         if(this.xTopRegion.height > minAxis) {
            box = this.xTopRegion;
         }
         else {
            box = new Rectangle(this.plotRegion.x, 0, this.plotRegion.width, edge);
         }
      }
      else if(this.xBottomRegion.contains(eventX, eventY) && this.isDrawAxisBorder()) {
         this.dropType = ChartConstants.DROP_REGION_X;

         if(this.xBottomRegion.height > minAxis) {
            box = new Rectangle(this.xBottomRegion.x,
                                this.xBottomRegion.y,
                                this.xBottomRegion.width,
                                this.xBottomRegion.height - 2);
         }
         else {
            box = new Rectangle(this.plotRegion.x,
                                this.plotRegion.y + this.plotRegion.height - edge,
                                this.plotRegion.width, edge);
         }
      }
      else if((this.yLeftRegion.contains(eventX, eventY) ||
               this.yLeftTitleRegion.contains(eventX, eventY)) && this.isDrawAxisBorder())
      {
         this.dropType = ChartConstants.DROP_REGION_Y;

         if(this.yLeftTitleRegion.contains(eventX, eventY)) {
            box = this.yLeftTitleRegion;
         }
         else if(this.yLeftRegion.width > minAxis) {
            box = this.yLeftRegion;
         }
         else {
            box = new Rectangle(this.plotRegion.x, this.plotRegion.y,
               edge, this.plotRegion.height);
         }
      }
      else if((this.yRightRegion.contains(eventX, eventY) ||
               this.yRightTitleRegion.contains(eventX, eventY)) && this.isDrawAxisBorder())
      {
         this.dropType = ChartConstants.DROP_REGION_Y2;

         if(!this.isY2Supported()) {
            box = null;
         }
         else if(this.yRightTitleRegion.contains(eventX, eventY)) {
            box = this.yRightTitleRegion;
         }
         else if(this.yRightRegion.width > minAxis) {
            box = this.yRightRegion;
         }
         else {
            box = new Rectangle(this.plotRegion.x + this.plotRegion.width - edge,
               this.plotRegion.y, edge, this.plotRegion.height);
         }
      }
      else if(this.plotRegion.contains(eventX, eventY)) {
         this.dropType = ChartConstants.DROP_REGION_PLOT;

         box = new Rectangle(this.plotRegion.x, this.plotRegion.y,
                             this.plotRegion.width, this.plotRegion.height);

         let inLegend: boolean = false;

         for(let i = 0; this.model.legends && i < this.model.legends.length; i++) {
            let legend: LegendContainer = this.model.legends[i];
            let box2: Rectangle = new Rectangle(legend.bounds.x, legend.bounds.y,
               legend.bounds.width, legend.bounds.height);

            if(box2.contains(eventX, eventY)) {
               inLegend = true;
               box = box2;
               this.dropType = ChartTool.getAestheticType(legend);

               break;
            }
         }

         if(inLegend) {
            // keep legend
         }

         let xBottomAxis: ChartObject = ChartTool.getXBottomAxis(this.model);
         let xTopAxis: ChartObject = ChartTool.getXTopAxis(this.model);
         let yLeftAxis: ChartObject = ChartTool.getYLeftAxis(this.model);
         let yRightAxis: ChartObject = ChartTool.getYRightAxis(this.model);

         // y axis
         if(eventX < edge && this.yLeftRegion.width <= minAxis && yLeftAxis
            && this.isDrawAxisBorder()) {
            this.dropType = ChartConstants.DROP_REGION_Y;
            box.width = edge;
         }
         // y2 axis
         else if((eventX > this.plotRegion.x + this.plotRegion.width - edge &&
                 this.yRightRegion.width <= minAxis && yRightAxis)
                 && this.isY2Supported())
         {
            this.dropType = ChartConstants.DROP_REGION_Y2;
            box.x = box.x + box.width - edge;
            box.width = edge;
         }
         // x2 axis
         else if(eventY < edge && this.xTopRegion.height <= minAxis && xTopAxis) {
            this.dropType = ChartConstants.DROP_REGION_X2;
            box.y = 0;
            box.height = edge;
         }
         // x axis
         else if(eventY > this.plotRegion.y + this.plotRegion.height - edge &&
                 this.xBottomRegion.height <= minAxis && xBottomAxis
                 && this.isDrawAxisBorder())
         {
            this.dropType = ChartConstants.DROP_REGION_X;
            box.y = box.y + box.height - edge;
            box.height = edge;
         }

         box.width -= 2; // allow space for border
         box.height -= 2;
      }

      if(this.model.legends) {
         for(let i = 0; i < this.model.legends.length; i++) {
            let legend: LegendContainer = this.model.legends[i];
            let box2: Rectangle = new Rectangle(legend.bounds.x, legend.bounds.y,
                                                legend.bounds.width, legend.bounds.height);

            if(box2.contains(eventX, eventY)) {
               box = new Rectangle(box2.x + 1, box2.y + 1, box2.width - 2, box2.height - 2);
               this.dropType = ChartTool.getAestheticType(legend);
               break;
            }
         }
      }
      // clear not supported drop area
//      else if(dragArea == yrightAxis.getDataArea() && !this.isY2Supported() ||
//              dragArea is AxisArea && polar)
//      {
//         box = null;
//         dragArea = null;
//      }
//      else {
//         if(dragArea is AxisArea) {
//            box = (dragArea as AxisArea).getRegion() == null ?
//               (dragArea as AxisArea).getLayoutBounds() :
//               (dragArea as AxisArea).getRegion().getBounds();
//         }
//         else {
//            box = (dragArea as AbstractArea).getRegion() == null ? null :
//               (dragArea as AbstractArea).getRegion().getBounds();
//         }
//      }

      if(box == null) {
         return;
      }

      if(box.width < edge - 2 || box.height < edge - 2) {
         box = new Rectangle(box.x, box.y, Math.max(box.width, edge - 2),
                             Math.max(box.height, edge - 2));
      }

      this.chartService.drawRectangle(this.getDropRegionContext(), box, this.getDropRegionColors());
   }

   /**
    * Check if dnd on Y2 is allowed.
    */
   isY2Supported(): boolean {
      return !GraphTypes.is3DBar(this.model.chartType) &&
             !GraphTypes.isPolar(this.model.chartType) &&
             !GraphTypes.isWaterfall(this.model.chartType) &&
             !GraphTypes.isPareto(this.model.chartType) &&
             !GraphTypes.isStock(this.model.chartType) &&
             !GraphTypes.isMap(this.model.chartType) &&
             !GraphTypes.isCandle(this.model.chartType) &&
             !GraphTypes.isTreemap(this.model.chartType) &&
             !GraphTypes.isMekko(this.model.chartType) &&
             !GraphTypes.isBoxplot(this.model.chartType) &&
             !GraphTypes.isTree(this.model.chartType) &&
             !GraphTypes.isNetwork(this.model.chartType) &&
             !GraphTypes.isCircularNetwork(this.model.chartType) &&
             !GraphTypes.isGantt(this.model.chartType) &&
             !GraphTypes.isFunnel(this.model.chartType);
   }

   detectChanges(): void {
      this.changeDetectorRef.detectChanges();
   }

   get chartContainerWidth(): number {
      let paddingLeft: number = 0;
      let paddingRight: number = 0;

      if(this.isVSChart) {
         const chart = <VSChartModel> this.model;
         paddingLeft = (chart.padding?.left || 0) +
            this.getBorderWidth(chart.objectFormat.border.left);
         paddingRight = (chart.padding?.right || 0) +
            this.getBorderWidth(chart.objectFormat.border.right);
      }

      return this.format.width - paddingLeft - paddingRight;
   }

   get chartContainerHeight(): number {
      let paddingTop: number = 0;
      let paddingBottom: number = 0;

      if(this.isVSChart) {
         const chart = <VSChartModel> this.model;
         paddingTop = (chart.padding?.top || 0) +
            this.getBorderWidth(chart.objectFormat.border.top);
         paddingBottom = (chart.padding?.bottom || 0) + (chart.footerBand || 0) +
            this.getBorderWidth(chart.objectFormat.border.bottom);
      }

      return (this.titleVisible
         ? this.format.height - this.titleFormat.height
         : this.format.height) - paddingTop - paddingBottom;
   }

   get chartContainerTop(): number {
      let paddingTop: number;

      if(this.isVSChart) {
         const chartModel = <VSChartModel> this.model;
         // chart border is subtracted from chart size in VSUtil.getContentSize,
         // so it should be accounted here too
         paddingTop = (chartModel.padding?.top || 0) +
            this.getBorderWidth(chartModel.objectFormat.border.top);
      }
      else {
         paddingTop = this.getBorderWidth(this.format.border.top);
      }

      return (this.titleVisible ? this.titleFormat.height : 0) + paddingTop;
   }

   get chartContainerLeft(): number {
      let paddingLeft: number;

      if(this.isVSChart) {
         const chartModel = <VSChartModel> this.model;
         paddingLeft = (chartModel.padding?.left || 0) +
            this.getBorderWidth(chartModel.objectFormat.border.left);
      }
      else {
         paddingLeft = this.getBorderWidth(this.format.border.left);
      }

      return paddingLeft;
   }

   protected getBorderWidth(border: string): number {
      if(!border) {
         return 0;
      }

      const px = border.indexOf("px");
      const num = parseInt(border.substring(0, px), 10);
      return num > 0 ? num : 0;
   }

   getLegendContentHeight(legend: LegendContainer, legendObject: Legend): number {
// this is really the maximum height for legend. don't subtract border. (61451)
      return legend.bounds.height - legendObject.layoutBounds.y;
   }

   onMouseoverLegendRegion(legendRegion: ChartAreaName): void {
      this.mouseoverLegendRegion = legendRegion;
   }

   axisLoading(areaName: string): void {
      if(this._axisLoaded) {
         // Starting a new load cycle — stale entries from the previous cycle (e.g. from an
         // axis that was removed by Angular's *ngFor diffing without firing axisLoaded) are
         // no longer valid. Clear them so the new cycle has a clean baseline. (Bug #74260)
         this._loadingAxesSet.clear();
         this.axisImageError = false;
         this.imageError = this.axisImageError || this.plotImageError;
      }

      this._loadingAxesSet.add(areaName);
      this._axisLoaded = false;
      this.fireLoading();
   }

   public axisLoaded(success: boolean, areaName: string) {
      // OR the failure into axisImageError instead of overwriting it — a later successful
      // axis tile must not silently erase an earlier failed one within the same cycle. (Bug #75575)
      this.axisImageError = this.axisImageError || !success;
      this.imageError = this.axisImageError || this.plotImageError;

      if(areaName === "") {
         // Sentinel call from vs-chart when there are no axis tiles to load. Forcibly
         // reset the set so stale entries from a previous cycle don't block fireLoaded.
         this._loadingAxesSet.clear();
         this._axisLoaded = true;
      }
      else {
         this._loadingAxesSet.delete(areaName);

         if(this._loadingAxesSet.size === 0) {
            this._axisLoaded = true;
         }
      }

      this.fireLoaded();
   }

   plotLoading(): void {
      this.plotImageError = false;
      this.imageError = this.axisImageError || this.plotImageError;
      this._plotLoaded = false;
      this.fireLoading();
   }

   plotLoaded(success: boolean): void {
      // OR the failure into plotImageError instead of overwriting it — a later successful
      // plot load must not silently erase an earlier axis (or plot) failure. (Bug #75575)
      this.plotImageError = this.plotImageError || !success;
      this.imageError = this.axisImageError || this.plotImageError;
      this._plotLoaded = true;
      this.onPlotArrived.emit();
      this.fireLoaded();
   }

   private fireLoading(): void {
      if(!(this._axisLoaded || this._plotLoaded)) {
         this.onLoading.emit(true);
      }
   }

   private fireLoaded(): void {
      if(this.imageError) {
         this.onError.emit(true);
      }
      else if(this._axisLoaded && this._plotLoaded) {
         this.onLoad.emit(true);
      }
   }

   trackByFn(index: number, item: any): number {
      return index;
   }

   get chartContainerVisible(): boolean {
      return !!this.model && (this.noData || this.model.invalid || this.emptyChart ||
         this.paintNoDataChart() || this.vsChartModel.empty) || !(this.model && this.model.invalid) && this.imageError;
   }

   get downScrollEnabled(): boolean {
      return this.scrollTop + this.plotRegion.height < this.model.plot.bounds.height;
   }

   get upScrollEnabled(): boolean {
      return this.scrollTop > 0;
   }

   get rightScrollEnabled(): boolean {
      return this.scrollLeft + this.plotRegion.width < this.model.plot.bounds.width;
   }

   get leftScrollEnabled(): boolean {
      return this.scrollLeft > 0;
   }

   pageDown() {
      this.scrollTop = Math.min(this.scrollTop + this.plotRegion.height - 5,
                                this.model.plot.bounds.height - this.plotRegion.height);
   }

   pageRight() {
      this.scrollLeft = Math.min(this.scrollLeft + this.plotRegion.width - 5,
                                this.model.plot.bounds.width - this.plotRegion.width);
   }

   pageUp() {
      this.scrollTop = Math.max(this.scrollTop - this.plotRegion.height + 5, 0);
   }

   pageLeft() {
      this.scrollLeft = Math.max(this.scrollLeft - this.plotRegion.width + 5, 0);
   }

   isNavMap(): boolean {
      return GraphTypes.isGeo(this.model.chartType) && this.model.navEnabled &&
         (!this.model.facets || this.model.facets.length == 0);
   }

   /** Where a one finger swipe was last seen, while it may still scroll the chart. */
   private swipe: {x: number, y: number, axis: "x" | "y"} = null;

   /** How far the plot can scroll; the chart is only swiped while it has more to show. */
   private get maxScroll(): Point {
      return !this.model?.plot ? new Point(0, 0) :
         new Point(Math.max(0, this.model.plot.bounds.width - this.plotRegion.width),
                   Math.max(0, this.model.plot.bounds.height - this.plotRegion.height));
   }

   /**
    * Where a phone's view is in the plot, in percent of each direction it can be swiped, or null
    * where all of it shows. Drawn as a thin line in place of the scrollbars, which lie over the data.
    */
   get swipePosition(): {x: {start: number, size: number}, y: {start: number, size: number}} {
      if(!this.mobileDevice) {
         return {x: null, y: null};
      }

      const max = this.maxScroll;
      const along = (scrolled: number, most: number, shown: number) => most <= 0 ? null :
         {start: scrolled / (most + shown) * 100, size: shown / (most + shown) * 100};

      return {
         x: along(this.scrollLeft, max.x, this.plotRegion.width),
         y: along(this.scrollTop, max.y, this.plotRegion.height)
      };
   }

   /**
    * On a phone a selected or enlarged chart scrolls under one finger, as a table does. A map in
    * pan mode is dragged by the plot itself.
    */
   private startSwipe(event: TouchEvent): void {
      this.swipe = null;
      // a legend scrolls itself, and while the plot's touch selection box is on (multi-select, or
      // just after a tap) the drag draws that box
      const onLegend = !!(<Element> event.target)?.closest?.(".chart-legends-container");
      const selecting = !!this.chartPlotArea?.selectionBoxWithTouch ||
         !!this.vsChartModel?.multiSelect;

      if(this.mobileDevice && event.touches.length == 1 && !this.panMode && !onLegend &&
         !selecting &&
         (this.selected || !!(<any> this.model)?.maxMode || !!this.vsChartModel?.maxMode))
      {
         this.swipe = {x: event.touches[0].pageX, y: event.touches[0].pageY, axis: null};
      }
   }

   private swipeScroll(event: TouchEvent): void {
      if(!this.swipe || event.touches.length != 1) {
         return;
      }

      const scale = this.scaleService.getCurrentScale() || 1;
      const dx = (event.touches[0].pageX - this.swipe.x) / scale;
      const dy = (event.touches[0].pageY - this.swipe.y) / scale;

      if(!dx && !dy) {
         return;
      }

      const max = this.maxScroll;

      // decided by the first movement: with nothing to show that way, the page scrolls instead
      if(!this.swipe.axis) {
         this.swipe.axis = Math.abs(dx) > Math.abs(dy) ? "x" : "y";

         if(!(this.swipe.axis == "x" ? max.x : max.y)) {
            this.swipe = null;
            return;
         }
      }

      this.swipe.x = event.touches[0].pageX;
      this.swipe.y = event.touches[0].pageY;
      event.preventDefault();
      event.stopPropagation();
      this.scrollLeft = Math.min(max.x, Math.max(0, this.scrollLeft - dx));
      this.scrollTop = Math.min(max.y, Math.max(0, this.scrollTop - dy));
      this.cancelLazyTooltip();
      this.tooltipString = null;
      this.onScroll.emit(new Point(this.scrollLeft, this.scrollTop));
      this.changeDetectorRef.detectChanges();
   }

   // pinch zoom
   touchStart(event: TouchEvent) {
      this.startSwipe(event);

      if(event.touches.length == 2) {
         event.stopImmediatePropagation();
         event.preventDefault();
         this.pinchStart = Math.hypot(event.touches[0].pageX - event.touches[1].pageX,
                                      event.touches[0].pageY - event.touches[1].pageY);
      }
   }

   touchMove(event: TouchEvent) {
      this.swipeScroll(event);

      if(event.touches.length == 2) {
         this.pinchMove = Math.hypot(event.touches[0].pageX - event.touches[1].pageX,
                                      event.touches[0].pageY - event.touches[1].pageY);
      }
   }

   touchEnd(event: TouchEvent) {
      if(this.pinchStart && this.pinchMove) {
         if(this.pinchMove > this.pinchStart) {
            this.onZoomIn.emit(Math.ceil((this.pinchMove - this.pinchStart) / 10));
         }
         else {
            this.onZoomOut.emit(Math.ceil((this.pinchStart - this.pinchMove) / 10));
         }
      }

      this.pinchStart = this.pinchMove = 0;
      this.swipe = null;
   }

   showPagingControl(): void {
      if(this.mobileDevice) {
         const pagingControlModel: PagingControlModel = {
            assemblyName: this.getAssemblyName(),
            viewportWidth: this.plotRegion.width,
            viewportHeight: this.plotRegion.height,
            contentWidth: this.model.plot.bounds.width,
            contentHeight: this.model.plot.bounds.height,
            scrollTop: this.scrollTop,
            scrollLeft: this.scrollLeft,
            enabled: true
         };
         this.pagingControlService.setPagingControlModel(pagingControlModel);
      }
   }

   getPlotErrorStyle() {
      if(!this.model.errorFormat) {
         return null;
      }

      return {
         "color": this.model.errorFormat.color,
         "background-color": this.model.errorFormat.backgroundColor,
         "align-items": GuiTool.getFlexVAlign(this.model.errorFormat?.align?.valign),
         "justify-content": GuiTool.getFlexHAlign(this.model.errorFormat?.align?.halign),
         "font-family": this.model.errorFormat?.font?.fontFamily,
         "font-style": this.model.errorFormat?.font?.fontStyle,
         "font-size": this.model.errorFormat?.font?.fontSize + "px",
         "font-weight": this.model.errorFormat?.font?.fontWeight
      };
   }
}
