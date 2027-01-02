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
import { HistorySelectionService } from "./history-selection.service";
import { HttpClient, HttpHeaders, HttpParams } from "@angular/common/http";
import {
   AfterViewChecked,
   ChangeDetectionStrategy,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   HostListener,
   inject,
   Injector,
   Input,
   NgZone,
   OnDestroy,
   OnInit,
   Optional,
   Output,
   Renderer2,
   ViewChild
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, of, Subscription } from "rxjs";
import { catchError, map } from "rxjs/operators";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { Tool } from "../../../../../../shared/util/tool";
import { SourceInfoType } from "../../../binding/data/source-info-type";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { FormatInfoModel } from "../../../common/data/format-info-model";
import { HyperlinkModel } from "../../../common/data/hyperlink-model";
import { Point } from "../../../common/data/point";
import { Rectangle, Rectangular } from "../../../common/data/rectangle";
import { DndService } from "../../../common/dnd/dnd.service";
import { ChartConstants } from "../../../common/util/chart-constants";
import { ComponentTool } from "../../../common/util/component-tool";
import { DataPathConstants } from "../../../common/util/data-path-constants";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { Axis } from "../../../graph/model/axis";
import { getAxisDrillFields } from "../../../graph/model/axis-drill";
import { ChartAreaName } from "../../../graph/model/chart-area-name";
import { ChartDrillInfo } from "../../../graph/model/chart-drill-info";
import { ChartModel } from "../../../graph/model/chart-model";
import { ChartRegion } from "../../../graph/model/chart-region";
import { ChartSelection } from "../../../graph/model/chart-selection";
import { ChartTool } from "../../../graph/model/chart-tool";
import { FlyoverData } from "../../../graph/model/flyover-data";
import { LegendContainer } from "../../../graph/model/legend-container";
import { PlotScaleInfo } from "../../../graph/model/plot-scale-info";
import { ChartArea } from "../../../graph/objects/chart-area.component";
import { VsWizardEditModes } from "../../../vs-wizard/model/vs-wizard-edit-modes";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ModelService } from "../../../widget/services/model.service";
import { ScaleService } from "../../../widget/services/scale/scale-service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { ChartActions } from "../../action/chart-actions";
import { ChartReloadingCommand } from "../../command/chart-reloading-command";
import { ClearChartLoadingCommand } from "../../command/clear-chart-loading-command";
import { ClearMapPanCommand } from "../../command/clear-map-pan-command";
import { SetChartAreasCommand } from "../../command/set-chart-areas-command";
import { ContextProvider } from "../../context-provider.service";
import { ImageFormatSelectComponent } from "../../dialog/image-format-select.component";
import { RichTextService } from "../../dialog/rich-text-dialog/rich-text.service";
import { AddAnnotationEvent } from "../../event/annotation/add-annotation-event";
import { ChangeVSObjectTextEvent } from "../../event/change-vs-object-text-event";
import { FilterChartEvent } from "../../event/filter-chart-event";
import { FocusObjectEventModel } from "../../model/focus-object-event-model";
import { AssemblyActionEvent } from "../../../common/action/assembly-action-event";
import {
   CancelEvent,
   VSChartEvent,
   VSChartPlotResizeEvent,
   VSChartRefreshEvent
} from "../../event/vs-chart-event";
import {
   openChartFooterDialog,
   openRichTitleDialog,
   sendChartFooter,
   sendRichTitle
} from "../../dialog/rich-title/rich-title-launcher";
import { VSChartModel } from "../../model/vs-chart-model";
import { ShowHyperlinkService } from "../../show-hyperlink.service";
import { ViewerResizeService } from "../../util/viewer-resize.service";
import { VSUtil } from "../../util/vs-util";
import { AbstractVSObject } from "../abstract-vsobject.component";
import { AdhocFilterService } from "../data-tip/adhoc-filter.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { SelectableObject } from "../selectable-object";
import { DetailDndInfo } from "../table/detail-dnd-info";
import { SortInfo } from "../table/sort-info";
import { focusInfoButton } from "../title/rich-title-info";
import {
   horizontalPlotResizerFits,
   horizontalPlotResizerShown,
   plotResizerLength,
   verticalPlotResizerFits,
   verticalPlotResizerShown
} from "./plot-resizer-length";
import { plotResizerValueText } from "./plot-resizer-percent";
import { VSChartActionHandler } from "./services/vs-chart-action-handler";
import { VSChartService } from "./services/vs-chart.service";
import { GraphTypes } from "../../../common/graph-types";
import { FullScreenService } from "../../../common/services/full-screen.service";
import { Dimension } from "../../../common/data/dimension";
import { VSTabService } from "../../util/vs-tab.service";
import { VSLoadingDisplay } from "../vs-loading-display/vs-loading-display.component";
import { VSAnnotation } from "../annotation/vs-annotation.component";
import { VSPreviewTable } from "../table/vs-preview-table.component";
import { VSHiddenAnnotation } from "../annotation/vs-hidden-annotation.component";
import { OutOfZoneDirective } from "../../../widget/directive/out-of-zone.directive";
import { VSRichTitle } from "../title/vs-rich-title.component";
import { VSTitle } from "../title/vs-title.component";
import { TooltipDirective } from "../../../widget/tooltip/tooltip.directive";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";


const CHART_AREAS_URI: string = "/events/vschart/areas";
const CHART_PLOT_RESIZE_URL: string = "/events/vschart/resize-plot";

/**
 * The width in px of a css border such as "1px solid #000", 0 for none or unparsable.
 */
function cssBorderWidth(border: string): number {
   const match = /^\s*(\d+(?:\.\d+)?)px/.exec(border || "");
   return match ? parseFloat(match[1]) : 0;
}
const CHART_CANCEL_QUERY_URL: string = "/events/vschart/cancel-query";
const CHART_REFRESH_URL: string = "/events/vschart/refresh-chart";
const CHART_MAX_MODE_URL: string = "/events/vschart/toggle-max-mode";
const CHART_ADD_DATA_ANNOTATION_URL: string = "/events/annotation/add-data-annotation";
const CHART_ADD_ASSEMBLY_ANNOTATION_URL: string = "/events/annotation/add-assembly-annotation";
const CHART_ADD_FILTER_URL: string = "/events/composer/viewsheet/chart/addFilter";
const CHART_CHANGE_TITLE_URL: string = "/events/composer/viewsheet/objects/changeTitle";
const CHART_DATA_FORMAT_URI: string = "../vschart/showdata/format-model";
const CHART_DETAIL_FORMAT_URI: string = "../vschart/showdetails/format-model";
const CHART_TOOLTIP_URI: string = "../vschart/tooltip";

// the reply of CHART_TOOLTIP_URI
interface ChartTooltipReply {
   tip?: string;
   stale?: boolean;
}
const CHART_WIZARD_CHANGE_TITLE_URL = "/events/vswizard/preview/changeDescription";

@Component({
    selector: "vs-chart",
    templateUrl: "vs-chart.component.html",
    styleUrls: ["vs-chart.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [VSDataTipDirective, VSPopComponentDirective, TooltipDirective, VSTitle, ChartArea, OutOfZoneDirective, VSRichTitle, VSHiddenAnnotation, VSPreviewTable, VSAnnotation, VSLoadingDisplay]
})
export class VSChart extends AbstractVSObject<VSChartModel>
   implements OnInit, OnDestroy, AfterViewChecked, SelectableObject
{
   // True when the anchored mini-toolbar draws the drill filter and Date Comparison tips itself
   // (see VSObjectContainer.stripCarriesTips), so the bare icons are not drawn here as well.
   @Input() tipsInStrip: boolean = false;
   @Input() container: Element;
   @Input() goToWizardVisible: boolean = false;
   @Input() variableValues: (objName: string) => string[];
   @Input() set keyNavigation(obs: Observable<FocusObjectEventModel>) {
      this.keyNavigationSubscription?.unsubscribe();
      this.keyNavigationSubscription = obs?.subscribe((data) => this.focusInfoButton(data));
   }
   @Output() onTitleResizeMove: EventEmitter<number> = new EventEmitter<number>();
   @Output() onTitleResizeEnd: EventEmitter<any> = new EventEmitter<any>();
   @Input() appSize: Dimension = new Dimension(0, 0);
   @Input()
   public set selected(selected: boolean) {
      this._selected = selected;

      // if deselected clear selected annotations
      if(!selected) {
         this.model.selectedAnnotations = [];
         this.model.showPlotResizers = false;
         this.model.multiSelect = false;
      }
   }

   public get selected(): boolean {
      return this._selected;
   }

   @Input() viewsheetLoading: boolean = false;
   @Output() public onOpenEditPane = new EventEmitter<any>();
   // a button in the plot area of an empty chart, when a label is given
   @Input() emptyActionLabel: string = null;
   @Output() public onEmptyAction = new EventEmitter<void>();
   @Output() public maxModeChange = new EventEmitter<{assembly: string, maxMode: boolean}>();
   @Output() public onOpenFormatPane = new EventEmitter<VSChartModel>();
   @Output() public onLoadFormatModel = new EventEmitter<VSChartModel>();
   // Fires whenever clearChartLoading() actually transitions loading -> not-loading, i.e. the
   // chart's tiles (or its no-data/retry-exhausted/timeout fallback path) have settled. This is
   // the same signal chartLoading/chartLoadingIcon already drive for this component's own
   // template; it exists as an @Output so a consumer embedding this component (e.g.
   // EmbedChartComponent, wrapped as a plain custom element with no Angular APIs available) can
   // learn when the chart has actually finished rendering instead of guessing.
   @Output() public onChartLoaded = new EventEmitter<void>();
   @ViewChild("chartContainer") chartContainer: ElementRef;
   @ViewChild("chartArea") chartArea: ChartArea;
   public scrollTop = 0;
   public scrollLeft = 0;
   public plotScaleInfo: PlotScaleInfo;
   private _selected: boolean;
   private _actions: ChartActions;
   private actionSubscription: Subscription;
   private clickAction: AssemblyAction;
   private scale: number;
   private tabSubscription: Subscription;
   private keyNavigationSubscription: Subscription;
   previewTableType: "Data" | "Details";
   chartLoading: boolean = false;
   chartLoadingIcon: boolean = false;
   showEmptyArea: boolean = false;
   noChartData: boolean = false;
   isBinding: boolean = false;
   modelTS: number = 0;
   showHints: boolean = false;
   private resizeSubscription: Subscription;
   private lastClick: {clientX: number, clientY: number} = null;
   // for the tooltip of a point of a large chart (see loadTooltip). optional, as it is not
   // available in every test setup.
   private readonly tooltipHttp: HttpClient = inject(HttpClient, { optional: true });
   private readonly historySelection: HistorySelectionService =
      inject(HistorySelectionService, { optional: true });
   // true after the chart areas have been requested because a tooltip request found the
   // graph replaced, until the new chart areas arrive
   private tipRefreshPending: boolean = false;
   // number of such requests since the last tooltip reply for the current graph
   private tipRefreshCount: number = 0;
   private chartAreasRetryTimer: any = null;
   private chartAreasRetryCount: number = 0;
   private readonly MAX_CHART_AREAS_RETRIES = 5;
   private subscriptions = Subscription.EMPTY;
   private isIFrame: boolean = GuiTool.isIFrame();
   // Stashed by processSetChartAreasCommand so that the model setter can apply fresh
   // chart areas immediately when Angular's CD re-binds the model, instead of issuing
   // a redundant CHART_AREAS_URI round-trip that would briefly show stale axis positions.
   // Cleared by a setTimeout(0) after the microtask (Angular CD) runs. (Bug #74260)
   private freshChartAreas: SetChartAreasCommand = null;
   private areasRequestPending = false;
   private maxModeOpenPending = false;
   // Fallback timeout handle: clears loading state if chart-area's onLoad never fires
   // (e.g. during rapid max-mode transitions). (Bug #74278)
   private chartLoadingTimeout: ReturnType<typeof setTimeout> | null = null;
   private showHintsTimer: ReturnType<typeof setTimeout> | null = null;
   // DOM clone of chart-area shown while tiles reload, so the old chart stays visible. (Bug #74260)
   private chartSnapshot: HTMLElement | null = null;
   // Last VSChartService.refreshGeneration this chart has seen. A user Refresh requeries the
   // data, so the chart that results from it starts over (blank, then new) instead of keeping
   // the old picture on screen, which would hide that the data is new.
   private refreshGenerationSeen: number;
   // True from the model of a user Refresh until that chart is fully loaded: no snapshot is taken.
   // The server sends a chart in steps (model, then chart areas), and loading can end and start
   // again between them, so it is only cleared once the chart areas of the Refresh were applied
   // and loading has ended after that.
   private discardSnapshot: boolean = false;
   // the server said a new model is coming for this chart only (e.g. a brush), as opposed to a
   // user Refresh that restarts every chart; the next model is then handled like a Refresh's
   private reloadRequested: boolean = false;
   private reloadTimer: ReturnType<typeof setTimeout> = null;
   private static readonly RELOAD_WAIT_MS = 60000;
   private refreshAreasApplied: boolean = false;
   // the plot of a Refresh arrived while the chart was visible, so its entrance animation was seen
   private plotSeenOnArrival: boolean = false;
   // gives up holding a Refresh's reveal for the chart areas, see chartAreaLoaded()
   private refreshHoldTimer: ReturnType<typeof setTimeout> = null;
   private static readonly REFRESH_HOLD_MS = 8000;
   // True while the model of a maximize/restore loads: the old chart, stretched to the new size,
   // stays on screen instead of a blank box with a spinner. The spinner only appears if the
   // tiles are slow (MAX_SWITCH_SPINNER_MS).
   maxModeSwitching: boolean = false;
   private maxSwitchScale: {x: number, y: number} = null;
   private maxSwitchTimer: ReturnType<typeof setTimeout> = null;
   // the user just asked this chart to maximize or restore. The server then tells the chart it is
   // reloading, as it does for a Refresh; that would empty the tiles and drop the old picture.
   private maxToggleRequested: boolean = false;
   // the chart shows its new picture of a maximize or restore without the entrance animation; it
   // stays on until the animations of the new picture are over, since lifting it earlier would
   // resume them
   suppressEntrance: boolean = false;
   private suppressEntranceTimer: ReturnType<typeof setTimeout> = null;
   private static readonly SUPPRESS_ENTRANCE_MS = 3000;
   private static readonly SUPPRESS_ENTRANCE_MAX_MS = 20000;
   private maxToggleTimer: ReturnType<typeof setTimeout> = null;
   private static readonly MAX_TOGGLE_WAIT_MS = 5000;
   private static readonly MAX_SWITCH_SPINNER_MS = 600;
   // live value of each plot-resize slider while it is dragged; cleared when the model changes
   private sliderTickRatio: { horizontal?: number, vertical?: number } = {};

   /**
    * True if the two models have the same properties, with the same values (by reference), such
    * as a model and its shallow copy.
    */
   private static sameModel(m1: VSChartModel, m2: VSChartModel): boolean {
      const keys1 = Object.keys(m1);

      if(keys1.length !== Object.keys(m2).length) {
         return false;
      }

      for(const key of keys1) {
         if((<any> m1)[key] !== (<any> m2)[key]) {
            return false;
         }
      }

      return true;
   }

   @Input()
   set model(m: VSChartModel) {
      // A copy of the model that has not changed (the z-index update of the viewsheet replaces
      // the objects with copies) has nothing new: don't ask the server for the chart areas again.
      // The comparison is shallow: it assumes that an object that is changed in place is
      // delivered as a different object (the z-index update changes the copy's format object only,
      // which the chart doesn't draw). A pending refresh or reload still goes through.
      if(m != null && this._model != null && m !== this._model &&
         this.chartService.refreshGeneration === this.refreshGenerationSeen &&
         !this.reloadRequested && VSChart.sameModel(this._model, m))
      {
         this._model = m;
         return;
      }

      this.holdMaxBox(m);
      this.beginMaxModeSwitch(this._model, m);
      this._model = m;
      // a new model carries the committed sizes, so the live slider values are stale
      this.sliderTickRatio = {};

      if(this.chartService.refreshGeneration !== this.refreshGenerationSeen ||
         this.reloadRequested)
      {
         this.refreshGenerationSeen = this.chartService.refreshGeneration;
         this.reloadRequested = false;
         clearTimeout(this.reloadTimer);
         this.reloadTimer = null;
         this.discardSnapshot = true;
         this.startRefreshHold();
      }

      // The server never sends this transient scroll state, so a freshly-received model
      // always starts with it undefined. Restore it from this component's own scroll
      // tracking (unaffected by the model swap) so the annotation overlay doesn't
      // misposition/hide data annotations after a refresh while the chart is scrolled.
      this._model.annotationScrollLeft = this.scrollLeft;
      this._model.annotationScrollTop = this.scrollTop;

      if(this.vsWizardPreview) {
         this.detectChanges();
      }

      this.areasRequestPending = false;

      if(!m.sheetMaxMode || m.maxMode || this.isDataTip()) {
         // the max mode size comes from the container, which measures as empty while
         // its pane is hidden, so wait until it is shown (Bug #85522)
         if(m.maxMode && this.isContainerHidden()) {
            this.areasRequestPending = true;
         }
         else {
            this.requestChartAreas();
         }
      }
   }

   get model(): VSChartModel {
      return this._model;
   }

   ngAfterViewChecked(): void {
      if(this.maxModeOpenPending && !this.isContainerHidden()) {
         this.maxModeOpenPending = false;

         if(this.model.maxMode) {
            this.openMaxMode();
         }
      }

      if(this.areasRequestPending && !this.isContainerHidden()) {
         this.areasRequestPending = false;
         this.requestChartAreas();
      }
   }

   private isContainerHidden(): boolean {
      const element = this.container as HTMLElement;
      return !!element && element.isConnected && element.getClientRects().length == 0;
   }

   private requestChartAreas(): void {
      const event = new VSChartEvent(this._model, this._model.maxMode, this.container);

      // If a SetChartAreasCommand already arrived in this same event-loop tick
      // (i.e. from the server's proactive refresh paired with RefreshVSObjectCommand),
      // apply it directly to avoid a redundant CHART_AREAS_URI round-trip that would
      // briefly re-show stale axis positions on Pareto charts. (Bug #74260)
      if(this.freshChartAreas?.completed) {
         this.clearTipVersion(this._model);
         this.clearFooter(this._model);
         Object.assign(this._model, this.freshChartAreas);
         this.applyMaxBoxTileSize(this._model);
         this.freshChartAreas = null;
         this.refreshAreasApplied = this.discardSnapshot;
         // Keep chart hidden until tiles finish loading (onLoad fires). (Bug #74260)
         this.chartLoading = true;
         this.chartLoadingIcon = true;
         return;
      }

      this.showChartLoading(true);
      this.sendChartAreasEvent(event);
   }

   private sendChartAreasEvent(event: VSChartEvent): void {
      // lets the server load this chart together with others
      event.parallelLoad = this.model.parallelLoad;
      this.viewsheetClient.sendEvent(CHART_AREAS_URI, event);
   }

   private openWizardEnabled(): boolean {
      return this.goToWizardVisible &&
         (this.model.editedByWizard || this.model.sourceType == SourceInfoType.NONE);
   }

   @Input()
   get actions(): ChartActions {
      return this._actions;
   }

   set actions(value: ChartActions) {
      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      const propertiesHandler =
         new VSChartActionHandler(this.modelService, this.viewsheetClient,
                                  this.modalService, this.injector, this.viewer,
                                  this.dataTipService, this.contextProvider);
      this._actions = value;

      if(value) {
         this.actionSubscription = value.onAssemblyActionEvent.subscribe((event) => {
            // the axis drill actions: one id for each slot of a drillable field
            const axisDrill = /^chart axis-drill-(up|down):(\d+)$/.exec(event.id);

            if(axisDrill) {
               this.drillAxisField(axisDrill[1] === "up" ? "-" : "+", +axisDrill[2]);
               return;
            }

            switch(event.id) {
            case "chart edit":
               if(this.isIFrame) {
                  this.fullScreenService.enterFullScreen();
               }

               if(this.openWizardEnabled()) {
                  this.openWizardPane(VsWizardEditModes.VIEWSHEET_PANE);
               }
               else {
                  this.onOpenEditPane.emit(this.model);
               }
               break;
            case "chart drill-up":
               this.drillAction(ChartConstants.DRILL_UP_OP);
               break;
            case "chart drill-down":
               this.drillAction(ChartConstants.DRILL_DOWN_OP);
               break;
            case "chart brush":
               this.brushChart();
               break;
            case "chart clear-brush":
               this.clearBrush();
               break;
            case "chart zoom":
               this.zoomChart();
               break;
            case "chart clear-zoom":
               this.clearZoom();
               break;
            case "chart exclude-data":
               this.zoomChart(true);
               break;
            case "chart reset-size":
               this.viewsheetClient.sendEvent(
                  CHART_PLOT_RESIZE_URL, new VSChartPlotResizeEvent(this.model, true, 0, false));
               break;
            case "chart resize-plot":
               if(horizontalPlotResizerFits(this.model) || verticalPlotResizerFits(this.model)) {
                  this.model.showPlotResizers = true;
                  // The menu that sends this is outside the chart, and the chart is OnPush: with
                  // the pointer still over the menu nothing inside the chart marks it dirty, so
                  // the sliders would not be drawn until the pointer entered the chart.
                  this.detectChanges();
               }
               break;
            case "chart show-data":
               this.showData();
               break;
            case "chart show-details":
               this.showDetails();
               break;
            case "chart open-max-mode":
               this.openMaxMode();
               break;
            case "chart close-max-mode":
               this.closeMaxMode();
               break;
            case "chart show-titles":
               this.showAllTitles();
               break;
            case "chart show-axes":
               this.showAllAxes();
               break;
            case "chart show-legends":
               this.showAllLegends();
               break;
            case "chart hide-title":
               this.hideTitle();
               break;
            case "chart show-title":
               this.showTitle();
               break;
            case "chart hide-axis":
               this.hideAxis();
               break;
            case "chart hide-legend":
               this.hideLegend();
               break;
            case "chart annotate":
               this.showAnnotationDialog(event.event);
               break;
            case "chart show-hyperlink":
               this.hyperlinkService.showHyperlinks(
                  event.event, this.getHyperlinks(),
                  this.dropdownService,
                  this.viewsheetClient.runtimeId,
                  this.vsInfo ? this.vsInfo.linkUri : null,
                  this.isForceTab());
               break;
            case "chart show-titleHyperlink":
               this.hyperlinkService.showHyperlinks(
                  event.event, [this.model.titleLinkModel],
                  this.dropdownService,
                  this.viewsheetClient.runtimeId,
                  this.vsInfo ? this.vsInfo.linkUri : null,
                  this.isForceTab());
               break;
            case "chart show-emptyPlotHyperlink":
               this.hyperlinkService.showHyperlinks(
                  event.event, [this.model.emptyPlotLinkModel],
                  this.dropdownService,
                  this.viewsheetClient.runtimeId,
                  this.vsInfo ? this.vsInfo.linkUri : null,
                  this.isForceTab());
               break;
            case "chart auto-refresh":
            case "chart manual-refresh":
               this.changeAutoRefresh();
               break;
            case "chart refresh":
               this.refresh();
               break;
            case "chart save-image-as":
               this.saveImageAs();
               break;
            case "chart filter":
               this.addFilter(event.event);
               break;
            case "chart show-format-pane":
               this.onOpenFormatPane.emit(this.model);
               break;
            case "chart multi-select":
               this.model.multiSelect = !this.model.multiSelect;
               break;
            case "menu actions":
               VSUtil.showDropdownMenus(event.event, this.getMenuActions(),
                  this.dropdownService, [], false, this.model.vizModern);
               break;
            case "more actions":
               VSUtil.showDropdownMenus(event.event, this.getMoreActions(),
                  this.dropdownService, [], this.model.vizModern, this.model.vizModern);
               break;
            default:
               propertiesHandler.handleEvent(event, this.variableValues(this.getAssemblyName()), (<any> this.vsInfo).id);
            }
         });
         this.clickAction = value.clickAction;
      }
   }

   isResizeVisible = (name: string) => {
      return this.isActionVisible(name);
   };

   // The currently selected regions and the chart object in which they are contained
   private get chartSelection(): ChartSelection {
      return this.model ? this.model.chartSelection : null;
   }

   constructor(protected viewsheetClient: ViewsheetClientService,
               private chartService: VSChartService,
               private dndService: DndService,
               protected dataTipService: DataTipService,
               private changeDetectorRef: ChangeDetectorRef,
               private modalService: DialogService,
               private ngbModalService: NgbModal,
               private ngbModal: NgbModal,
               private dropdownService: FixedDropdownService,
               private modelService: ModelService,
               private downloadService: DownloadService,
               public contextProvider: ContextProvider,
               private scaleService: ScaleService,
               private injector: Injector,
               protected hyperlinkService: ShowHyperlinkService,
               private renderer: Renderer2,
               private debounceService: DebounceService,
               @Optional() private viewerResizeService: ViewerResizeService,
               private tabService: VSTabService,
               protected zone: NgZone,
               private richTextService: RichTextService,
               private fullScreenService: FullScreenService,
               private adhocFilterService: AdhocFilterService)
   {
      super(viewsheetClient, zone, contextProvider, dataTipService);
      this.refreshGenerationSeen = this.chartService.refreshGeneration;
      this.resetShowEmptyAreaStatus();
      this.isBinding = contextProvider.binding;
      this.subscriptions = new Subscription();
      this.subscriptions.add(this.scaleService.getScale().subscribe((scale) => this.scale = scale));
      // Undo and Redo return the view to the state before the gesture, selection outline included
      if(this.historySelection) {
         this.subscriptions.add(this.historySelection.historyStep.subscribe(() => {
            if(this.model?.vizModern) {
               this.clearSelection();
            }
         }));
      }
      // a Refresh requeries the data, so the old tiles are emptied together with those of the
      // other charts before the new ones arrive
      this.subscriptions.add(this.chartService.refreshRequested
         .subscribe(() => {
            this.plotSeenOnArrival = false;
            this.chartArea?.clearTiles();
         }));
   }

   private startRefreshHold(): void {
      clearTimeout(this.refreshHoldTimer);
      this.refreshHoldTimer = setTimeout(() => {
         this.refreshHoldTimer = null;

         if(this.chartLoading) {
            this.clearChartLoading();
         }

         // The chart areas never arrived, so clearChartLoading() did not end the refresh. Leaving
         // discardSnapshot set would skip every later snapshot (max mode, resize) until the next
         // refresh completes.
         this.discardSnapshot = false;
         this.refreshAreasApplied = false;
      }, VSChart.REFRESH_HOLD_MS);
   }

   /**
    * The tiles of the chart area model are loaded. After a user Refresh the first tiles come from
    * the previous layout while the server is still working out the new chart areas, which for a
    * slow chart arrive seconds later and rebuild the chart. Revealing it then would show it twice,
    * each time with its entrance animation, so the reveal waits for the chart areas, or for
    * REFRESH_HOLD_MS if they never come.
    */
   chartAreaLoaded(): void {
      if(this.discardSnapshot && !this.refreshAreasApplied && this.refreshHoldTimer != null) {
         return;
      }

      this.clearChartLoading();
   }

   plotArrived(): void {
      if(!this.chartLoadingIcon) {
         this.plotSeenOnArrival = true;
      }
   }

   private resetShowEmptyAreaStatus(): void {
      this.showEmptyArea = this.contextProvider.binding || this.contextProvider.composer;
   }

   changeAutoRefresh(): void {
      this.model.notAuto = !this.model.notAuto;

      if(!this.model.notAuto) {
         //refresh chart
         this.refreshChart();
      }
      else {
         //cancelEvent
         let chartEvent = new CancelEvent(this.model);
         this.viewsheetClient.sendEvent(CHART_CANCEL_QUERY_URL, chartEvent);
      }

      this.detectChanges();
   }

   refresh(): void {
      this.refreshChart();
   }

   refreshChart(): void {
      // show chart loading with icon
      this.showChartLoading(true);
      let chartEvent = new VSChartRefreshEvent(this.model);
      this.viewsheetClient.sendEvent(CHART_REFRESH_URL, chartEvent);
   }

   brushChart(): void {
      const selectedString: string = this.getSelectedString();

      if(selectedString && (!this.popupShowing || this.mobileDevice)) {
         if(this.model.enabled) {
            // fade and disable actions immediately while chart is loading
            this.showChartLoading(false);
         }

         const rangeSelection = this.model.chartSelection.rangeSelection;
         this.chartService.brushChart(this.model, selectedString, rangeSelection,
                                      this.viewsheetClient);
      }
   }

   brushChartArea(): void {
      if(this.vsWizard) {
         return;
      }

      if(!this.isActionVisibleInViewer("Brush")) {
         return;
      }

      if(ChartTool.isBrushable(this.model)) {
         this.brushChart();
      }
   }

   clearBrush(): void {
      this.chartService.clearBrush(this.model, this.viewsheetClient);
   }

   /**
    * Zoom regions or exclude regions from the chart
    *
    * @param exclude true to exclude, false to zoom
    */
   zoomChart(exclude: boolean = false): void {
      const selectedString: string = this.getSelectedString();

      if(selectedString) {
         this.dataTipService.hideDataTip();
         const rangeSelection = this.model.chartSelection.rangeSelection;
         this.chartService.zoomChart(this.model, selectedString, rangeSelection, exclude,
                                     this.viewsheetClient);
      }
   }

   clearZoom(): void {
      this.chartService.clearZoom(this.model, this.viewsheetClient);
      this.dataTipService.hideDataTip();
   }

   showData(sortInfo: SortInfo = null, format: FormatInfoModel = null,
            column: number[] = [], worksheetId: string = null, detailStyle: string = null,
            dndInfo: DetailDndInfo = null, newColName: string = null,
            toggleHide: boolean = false): void
   {
      if(sortInfo != null) {
         this.model.summarySortCol = sortInfo.col;
         this.model.summarySortVal = sortInfo.sortValue;
      }
      else if(this.model.summarySortVal != null && this.model.summarySortCol != null &&
         this.model.summarySortCol > -1)
      {
         sortInfo = {col: this.model.summarySortCol, sortValue: this.model.summarySortVal};
      }

      if(this.isDataTip()) {
         this.dataTipService.freeze();
      }

      this.previewTableType = "Data";
      this.chartService.showData(this.model, this.viewsheetClient, sortInfo, format,
                                 column, worksheetId, detailStyle, dndInfo, newColName, toggleHide);
   }

   showDetails(sortInfo: SortInfo = null, format: FormatInfoModel = null,
               column: number[] = [], worksheetId: string = null, detailStyle: string = null,
               dndInfo: DetailDndInfo = null, newColName: string = null,
               toggleHide: boolean = false): void
   {
      this.previewTableType = "Details";
      const selectedString = this.getSelectedString();
      const rangeSelection = this.model.chartSelection.rangeSelection;

      if(this.isDataTip()) {
         this.dataTipService.freeze();
      }

      this.chartService.showDetails(this.model, selectedString, rangeSelection,
                                    this.viewsheetClient, sortInfo, format, column,
                                    worksheetId, detailStyle, dndInfo, newColName, toggleHide);
   }

   /**
    * For show detail/show data dialog. Get the format model.
    * @returns {(wsId: string, column: number) => Observable<any>}
    */
   get formatFunction(): (wsId: string, column: number) => Observable<any> {
      const dataType: boolean = this.previewTableType === "Data";

      if(dataType) {
         return (wsId: string, column: number): Observable<any> => {
            const params = new HttpParams()
               .set("vsId", Tool.byteEncode(this.viewsheetClient.runtimeId))
               .set("wsId", Tool.byteEncode(wsId))
               .set("assemblyName", this.getAssemblyName())
               .set("columnIndex", column + "");

            return this.modelService.getModel(CHART_DATA_FORMAT_URI, params);
         };
      }
      else {
         return (wsId: string, column: number): Observable<any> => {
            const selectedString: string = this.getSelectedString();
            const rangeSelection = this.model.chartSelection.rangeSelection;

            const params = new HttpParams()
               .set("vsId", Tool.byteEncode(this.viewsheetClient.runtimeId))
               .set("wsId", Tool.byteEncode(wsId))
               .set("assemblyName", this.getAssemblyName())
               .set("columnIndex", column + "")
               .set("selected", selectedString)
               .set("rangeSelection", rangeSelection + "");

            return this.modelService.getModel(CHART_DETAIL_FORMAT_URI, params);
         };
      }
   }

   /**
    * Whether an enlarged chart keeps its authored shape: the Portal viewer only. The composer,
    * the preview, the binding pane, the wizard preview and the embedded chart fill the pane.
    */
   private isMaxBoxContext(): boolean {
      const context = this.contextProvider;
      return !!this.container && context.viewer && !context.preview && !context.composer &&
         !context.binding && !context.vsWizard && !context.vsWizardPreview && !context.embed &&
         !context.embedAssembly;
   }

   /**
    * What the chart takes from its box for the border (width), and for the border and the title
    * (height), the same way the server computes the content area (VSUtil.getContentSize).
    */
   private getMaxBoxReserve(): {width: number, height: number} {
      const border = this.model.objectFormat?.border;
      const width = (cssBorderWidth(border?.left) + cssBorderWidth(border?.right));
      let height = cssBorderWidth(border?.top) + cssBorderWidth(border?.bottom);

      if(this.model.titleVisible) {
         height += this.model.titleFormat?.height || 0;
      }

      return {width, height};
   }

   /**
    * Measures the viewer pane once and holds the box of the enlarged chart on the model. Every
    * reader (events, tile urls, position) takes this box and nothing measures again.
    */
   private measureMaxBox(): void {
      if(!this.isMaxBoxContext()) {
         return;
      }

      const box = GuiTool.getChartMaxBox(
         GuiTool.getMaxModeSize(this.container), this.model.originalWidth,
         this.model.originalHeight, this.getMaxBoxReserve(), this.mobileDevice);
      // the offset of the box on screen is kept until a model of the new size arrives
      box.applied = this.model.maxBox?.applied;
      box.tileSize = this.model.maxBox?.tileSize;
      this.model.maxBox = box;
   }

   /**
    * Carries the held box over to a model that arrives from the server (the server never sends
    * it) and writes the offset of the box to the model's position when the model has the size
    * of the box. A model of another size (the server re-applies the stored size during a browser
    * resize refresh) keeps the offset last shown, and the old size does not get the new offset.
    */
   private holdMaxBox(m: VSChartModel): void {
      const old = this._model;

      if(!m.maxMode || !this.isMaxBoxContext()) {
         return;
      }

      if(!m.maxBox && old?.maxBox && old !== m) {
         m.maxBox = old.maxBox;
      }

      const box = m.maxBox;
      const format = m.objectFormat;

      if(!box || !format) {
         return;
      }

      const applied = box.applied;

      if(format.width === box.width && format.height === box.height) {
         format.left = box.left;
         format.top = box.top;
         box.applied = {width: box.width, height: box.height, left: box.left, top: box.top};

         // the model of the new size is here: the tiles of the previous layout (the old max
         // size) are not asked again with its new genTime, the areas laid out for the box are
         // awaited (applyMaxBoxTileSize)
         if(box.tileSize && (box.tileSize.width !== box.width ||
                             box.tileSize.height !== box.height))
         {
            box.tileSize = undefined;
         }
      }
      else if(applied) {
         // not the size of the box: the model the server re-applies during a browser resize
         // refresh, the held offset stays and the new offset is only for the new size
         format.left = applied.left;
         format.top = applied.top;
      }
   }

   /**
    * The chart areas of the held box arrived: the tile urls take its size from now on.
    */
   private applyMaxBoxTileSize(m: VSChartModel): void {
      if(m.maxMode && m.maxBox) {
         m.maxBox.tileSize = {width: m.maxBox.width, height: m.maxBox.height};
      }
   }

   /**
    * A maximize or restore brings a model of another size, and tiles for that size have to be
    * generated. Keep the old picture on screen, stretched to the new size, rather than a blank
    * box with a spinner, which makes the switch look slower than it is.
    */
   private beginMaxModeSwitch(old: VSChartModel, m: VSChartModel): void {
      const oldFormat = old?.objectFormat;
      const newFormat = m?.objectFormat;

      if(!old || !m || old === m || !!old.maxMode === !!m.maxMode) {
         return;
      }

      this.maxModeSwitching = true;
      clearTimeout(this.maxSwitchTimer);
      this.maxSwitchTimer = setTimeout(() => {
         this.maxSwitchTimer = null;

         if(this.maxModeSwitching) {
            this.maxModeSwitching = false;
            this.detectChanges();
         }
      }, VSChart.MAX_SWITCH_SPINNER_MS);

      this.maxSwitchScale = oldFormat?.width > 0 && oldFormat?.height > 0 &&
         newFormat?.width > 0 && newFormat?.height > 0 ?
         {x: newFormat.width / oldFormat.width, y: newFormat.height / oldFormat.height} : null;
   }

   private markMaxToggleRequested(): void {
      this.maxToggleRequested = true;
      this.holdEntranceSuppressed(VSChart.SUPPRESS_ENTRANCE_MAX_MS);
      clearTimeout(this.maxToggleTimer);
      this.maxToggleTimer = setTimeout(() => {
         this.maxToggleTimer = null;
         this.maxToggleRequested = false;
      }, VSChart.MAX_TOGGLE_WAIT_MS);
   }

   private holdEntranceSuppressed(ms: number): void {
      this.suppressEntrance = true;
      clearTimeout(this.suppressEntranceTimer);
      this.suppressEntranceTimer = setTimeout(() => {
         this.suppressEntranceTimer = null;
         this.suppressEntrance = false;
         this.detectChanges();
      }, ms);
   }

   /**
    * A tap selects a data point easily and unnoticed on a phone, and a selection changes the
    * toolbar, so it is not carried into or out of the enlarged view.
    */
   private clearSelectionOnPhone(): void {
      if(this.mobileDevice) {
         this.clearSelection();
      }
   }

   openMaxMode(): void {
      // also run to re-measure an enlarged chart after a resize, which keeps the selection
      if(!this.model.maxMode) {
         this.clearSelectionOnPhone();
      }

      this.markMaxToggleRequested();
      // make sure dom is fully initialized so the max-size is correct.
      setTimeout(() => {
         this.measureMaxBox();
         let chartEvent = new VSChartEvent(this.model, true, this.container);
         this.viewsheetClient.sendEvent(CHART_MAX_MODE_URL, chartEvent);
         this.maxModeChange.emit({assembly: this.model.absoluteName, maxMode: true});

         if(this.model.notAuto) {
            this.refreshChart();
         }
      }, 100);

      this.dataTipService.hideDataTip();
      this.adhocFilterService.hideAdhocFilter();
      this.model.selectedAnnotations = [];
   }

   closeMaxMode(): void {
      this.clearSelectionOnPhone();
      this.markMaxToggleRequested();
      let chartEvent = new VSChartEvent(this.model, false, this.container);
      this.viewsheetClient.sendEvent(CHART_MAX_MODE_URL, chartEvent);
      this.maxModeChange.emit({assembly: this.model.absoluteName, maxMode: false});
      this.dataTipService.hideDataTip();
      this.adhocFilterService.hideAdhocFilter();
      this.onScroll(new Point(0, 0));
   }

   showAllTitles(): void {
      this.chartService.showAllTitles(this.model, this.viewsheetClient);
   }

   showAllAxes(): void {
      this.chartService.showAllAxes(this.model, this.viewsheetClient);
   }

   showAllLegends(): void {
      this.chartService.showAllLegends(this.model, this.viewsheetClient);
   }

   hideTitle(): void {
      let titleType: string = this.model.titleSelected ? "chart-title" : this.model.chartSelection.chartObject.areaName;
      this.chartService.hideTitle(this.model, this.viewsheetClient, titleType);
      this.clearSelection();
   }

   showTitle(): void {
      this.chartService.showTitle(this.model, this.viewsheetClient);
      this.clearSelection();
   }

   hideAxis(): void {
      let colName: string = ChartTool.getSelectedAxisColumnName(this.model);
      let secondary: boolean = (<Axis> this.model.chartSelection.chartObject).secondary;
      this.chartService.hideAxis(this.model, this.viewsheetClient, colName, secondary);
      this.model.chartSelection.chartObject = null;
      this.model.chartSelection.regions = null;
   }

   hideLegend(): void {
      let legendContainer: LegendContainer =
         ChartTool.getCurrentLegendContainer(this.model.chartSelection, this.model.legends);
      let field: string = legendContainer.field;
      let targetFields: string[] = legendContainer.targetFields;
      let aestheticType: string = legendContainer.aestheticType;
      this.chartService.hideLegend(this.model, this.viewsheetClient, field,
                                   targetFields, aestheticType, false, legendContainer.nodeAesthetic);

      if((<any> this.model.chartSelection.chartObject).aestheticType ==
         legendContainer.aestheticType)
      {
         this.model.selectedRegions = [];
         this.onLoadFormatModel.emit(this.model);
      }

      this.model.chartSelection.chartObject = null;
      this.model.chartSelection.regions = null;
   }

   showAnnotationDialog(event: MouseEvent): void {
      this.richTextService.showAnnotationDialog((content) => {
         this.addAnnotation(content, event);
      }).subscribe(dialog => {

         if(ChartTool.isPlotPointSelected(this.model)) {
            // a copy, the selection must keep its order
            const region = this.getSelectedRegions("plot_area")
               .slice()
               .reverse()
               .find((r) => !!r && (r.tipIdx >= 0 || r.tipKey != null));

            if(region && region.tipIdx >= 0) {
               const tip = this.model.stringDictionary[region.tipIdx];

               if(tip != null) {
                  dialog.initialContent = this.getAnnotationMarkup(tip);
               }
            }
            else if(region) {
               // the tooltip of a large chart is not in the string dictionary
               this.loadTooltip(region).subscribe((tip) => {
                  if(tip != null) {
                     dialog.initialContent = this.getAnnotationMarkup(tip);
                  }
               });
            }
         }
      });
   }

   private clearTipVersion(model: VSChartModel): void {
      model.tipVersion = undefined;
      model.lazyTips = undefined;
   }

   // every chart areas command brings the footer the chart has by then, or none
   private clearFooter(model: VSChartModel): void {
      delete model.footer;
      delete model.footerSpoken;
      delete model.footerBand;
   }

   /**
    * Load the tooltip of a region of a chart that has too many points to have the tooltips in
    * the chart areas. Emits null if there is no tooltip. If the graph the chart areas were
    * created from has been replaced on the server, the chart areas are requested again (a
    * limited number of times), which gives the regions new keys.
    */
   loadTooltip = (region: ChartRegion): Observable<string> => {
      const version = this.model?.tipVersion;

      if(!this.tooltipHttp || region?.tipKey == null || version == null) {
         return of(null);
      }

      const params = new HttpParams()
         .set("vsId", Tool.byteEncode(this.viewsheetClient.runtimeId))
         .set("chartName", this.getAssemblyName())
         .set("version", version + "")
         .set("tipKey", region.tipKey + "")
         .set("tipSub", (region.tipSub ?? -1) + "");
      const headers = new HttpHeaders({
         "X-Requested-With": "XMLHttpRequest",
         "Cache-Control": "no-cache",
         "Pragma": "no-cache"
      });

      // a failure must not show an error dialog on every mouse move
      return this.tooltipHttp.get<ChartTooltipReply>(CHART_TOOLTIP_URI, { params, headers }).pipe(
         map((reply) => {
            if(reply?.stale) {
               this.refreshChartAreasForTooltip(version);
               return null;
            }

            this.tipRefreshCount = 0;
            return reply?.tip ?? null;
         }),
         catchError(() => of(null)));
   };

   private refreshChartAreasForTooltip(version: number): void {
      // the reply is for a graph that the chart areas have replaced already, or the chart
      // areas are on their way
      if(version != this.model?.tipVersion || this.tipRefreshPending || this.chartLoading ||
         this.tipRefreshCount >= this.MAX_CHART_AREAS_RETRIES)
      {
         return;
      }

      this.tipRefreshPending = true;
      this.tipRefreshCount++;
      const event = new VSChartEvent(this.model, this.model.maxMode, this.container);
      this.sendChartAreasEvent(event);
   }

   addAnnotation(content: string, event: MouseEvent): void {
      const selectedRegion = this.getSelectedRegions("plot_area")
         .reverse()
         .find((region) => region != null);
      const chartContainerBounds = this.chartContainer.nativeElement.getBoundingClientRect();
      let x = (event.clientX - chartContainerBounds.left) / this.scale + this.scrollLeft;
      let y = (event.clientY - chartContainerBounds.top) / this.scale + this.scrollTop;

      // triggered from mini menu
      if(event.button == 0) {
         x = this.model.objectFormat.width / 2;
         y = this.model.objectFormat.height / 2;
      }
      const chartEvent = new AddAnnotationEvent(content, x, y, this.getAssemblyName());

      if(ChartTool.isPlotPointSelected(this.model) && selectedRegion &&
         ChartTool.getMea(this.model, selectedRegion) != null)
      {
         chartEvent.setRow(selectedRegion.rowIdx);
         chartEvent.setCol(ChartTool.colIdx(this.model, selectedRegion));
         chartEvent.setMeasureName(ChartTool.getMea(this.model, selectedRegion));
         this.viewsheetClient.sendEvent(CHART_ADD_DATA_ANNOTATION_URL, chartEvent);
      }
      else {
         this.viewsheetClient.sendEvent(CHART_ADD_ASSEMBLY_ANNOTATION_URL, chartEvent);
      }
   }

   drill(payload: ChartDrillInfo): void {
      this.chartService.drill(this.model, payload, this.viewsheetClient, this.appSize);
   }

   /**
    * Drill the axis field in a slot of the axis drill actions, as its axis button does.
    */
   drillAxisField(drillOp: string, slot: number): void {
      const field = getAxisDrillFields(this.model.axes)[slot];

      if(field && field.op.includes(drillOp)) {
         this.drill({ axisType: field.axisType, field: field.field, drillOp: drillOp });
      }
   }

   drillAction(drillOp: string) {
      const selectedString: string = this.getSelectedString(this.chartSelection, false);

      if(!!selectedString) {
         if(this.model.enabled) {
            // fade and disable actions immediately while chart is loading
            this.showChartLoading(false);
         }

         const rangeSelection = this.model.chartSelection.rangeSelection;
         this.chartService.drillChart(this.model, selectedString, rangeSelection, drillOp,
                                      this.viewsheetClient, this.appSize);
      }
   }

   /**
    * Given a selection send a flyover event. If there are already currently selected
    * regions on the plot then those should superceded the hover selection so use those
    * instead. Debounces every 100ms.
    */
   sendFlyover(flyData: FlyoverData): void {
      // no need to do flyover in max mode as others are not visible.
      if(this.model.maxMode) {
         return;
      }

      if(flyData.noCurrentSelection && flyData.payload.context) {
         this.chartService.clearCanvas(flyData.payload.context);
         ChartTool.drawRegions(flyData.payload.context, flyData.payload.regions,
                               flyData.payload.canvasX, flyData.payload.canvasY, this.scale,
                               undefined, undefined, undefined, undefined, this.model.vizModern);
      }

      // sending flyover can cause graph to be cancelled. avoid unnecessary event (48645).
      if(this.model.lastFlyover != null && this.model.lastFlyover == flyData.plotCondition) {
         return;
      }

      // prevent infinite recursion when clear other selections
      if(!this.model.sendingFlyover) {
         this.model.sendingFlyover = true;
         this.model.lastFlyover = flyData.plotCondition;
         // if flyover is defined, having multiple selected chart/table is confusing. (51095)
         this.clearOtherSelections();
         this.chartService.sendFlyover(this.model, flyData.plotCondition, this.viewsheetClient);
         this.model.sendingFlyover = false;
      }
   }

   /**
    * Show a datatip at the current mouse position.
    */
   showDataTip(tipData: any): void {
      if(this.viewer && this.dataTipService.dataTipName != this.getAssemblyName() &&
         !this.model.changedByScript)
      {
         if(this.isDataTip() && this.mobileDevice) {
            return;
         }

         let plotCondition = this.getSelectedString(tipData.payload);
         let tip = plotCondition ? this.model.dataTip : null;

         if(this.model.dataTipOnClick) {
            this.dataTipService.unfreeze();

            this.chartService.showDataTip(this.dataTipService, tipData.tooltipLeft,
                                          tipData.tooltipTop, this.getAssemblyName(),
                                          tip, plotCondition, this.model.dataTipAlpha);

            if(tip != null) {
               // Defer freeze so the click event (which fires after mouseup/pointerup)
               // finishes bubbling before we freeze. The outside click listener in
               // vs-data-tip.directive only dismisses when isFrozen() is true, so
               // deferring prevents the same click that triggered the data tip from
               // immediately dismissing it.
               setTimeout(() => this.dataTipService.freeze(), 0);
            }
         }
         else {
            if(tip != null && this.dataTipService.isFrozen()) {
               this.dataTipService.unfreeze();
            }

            this.chartService.showDataTip(this.dataTipService, tipData.tooltipLeft,
                                          tipData.tooltipTop, this.getAssemblyName(),
                                          tip, plotCondition, this.model.dataTipAlpha);
         }
      }
   }

   /**
    * Calculate the difference in the new position of the mouse and the old position
    * of the axis to figure out the new size of the resized axis. Then send the position
    * to the server
    */
   endAxisResize(resizeData: any): void {
      this.chartService.endAxisResize(
         resizeData.axisResizeInfo, this.model.stringDictionary,
         resizeData.eventXdown, resizeData.eventYdown,
         resizeData.clientX, resizeData.clientY,
         this.model, this.viewsheetClient);
   }

   /**
    * End the resize and call chart service resize
    */
   endLegendResize(resizeData: any): void {
      this.chartService.resizeLegend(
         resizeData.legendResizeInfo, this.model,
         resizeData.eventXdown, resizeData.eventYdown,
         resizeData.clientX, resizeData.clientY,
         resizeData.aestheticType, resizeData.field,
         resizeData.targetFields, resizeData.nodeAesthetic, this.viewsheetClient);
   }

   endLegendMove(resizeData: any): void {
      this.chartService.moveLegendByInfo(this.model, resizeData.interactInfo,
                                         resizeData.aestheticType, resizeData.field,
                                         resizeData.targetFields, resizeData.nodeAesthetic,
                                         this.viewsheetClient);
   }

   sortAxis(axis: Axis): void {
      this.chartService.sortAxis(this.model, axis, this.viewsheetClient);
   }

   onScroll(point: Point) {
      this.scrollLeft = point.x;
      this.scrollTop = point.y;
      this.model.annotationScrollLeft = point.x;
      this.model.annotationScrollTop = point.y;
   }

   mouseLeave(event: MouseEvent) {
      if(this.model.dataTip && !this.model.dataTipOnClick &&
         this.dataTipService.isDataTipVisible(this.model.dataTip) &&
         !this.dataTipService.isFrozen())
      {
         this.debounceService.debounce(DataTipService.DEBOUNCE_KEY, () => {
            const tipElement: HTMLElement = document.getElementsByClassName(
               "current-datatip-" + this.model.dataTip.replace(/ /g, "_"))[0] as HTMLElement;

            if(!tipElement || !GuiTool.isMouseIn(tipElement, event)) {
               this.zone.run(() => this.dataTipService.hideDataTip(true));
            }
         }, 300, []);
      }
   }

   /**
    * Return this chart's selected regions
    * @param areaName if passed, only return the specified area's selected regions
    * @returns {ChartRegion[]} A list of the selected ChartRegions
    */
   public getSelectedRegions(areaName: ChartAreaName = null): ChartRegion[] {
      return ChartTool.getSelectedRegions(this.model.chartSelection, areaName);
   }

   private getSelectedString(chartSelection: ChartSelection = this.chartSelection,
                             includeParent: boolean = true): string
   {
      return ChartTool.getSelectedString(this.model, chartSelection, includeParent);
   }

   clickHyperlink(event: MouseEvent) {
      if(this.clickAction && event.button === 0) {
         if(this.getSelectedRegions().length === 0 && this.model.emptyPlotLinkModel != null) {
            this.clickEmptyPlotHyperlink();
         }
         else {
            this.clickAction.action(event);
         }

         event.stopPropagation();
      }
   }

   /**
    * hide resizers and clear selected annotations when selecting part of the chart
    */
   selectRegion(selection: ChartSelection): void {
      if(!this.isDataTip() && !this.model.dataTipOnClick) {
         if(selection && selection.regions.length) {
            this.dataTipService.freeze();
         }
         else {
            this.dataTipService.unfreeze();
         }
      }

      this.model.showPlotResizers = false;
      this.model.selectedAnnotations = [];
      this.model.titleSelected = false;
      this.model.selectedRegions = [];
   }

   selectTitle(event: MouseEvent): void {
      if(this.context.preview) {
         if(this.model.titleLinkModel != null && event.button == 0) {
            this.clickTitleHyperlink();
         }

         return;
      }

      this.clearSelection();
      this.model.selectedRegions = [DataPathConstants.TITLE];
      this.model.titleSelected = true;

      if(event.button == 0) {
         this.clickTitleHyperlink();
      }
   }

   // a press on the footer is on the chart, not on a part of it
   pressFooter(): void {
      if(!this.viewer || this.context.binding) {
         this.clearSelection();
      }
   }

   private clickSpecialHyperlink(linkModel: HyperlinkModel): void {
      const cloned = Tool.clone(linkModel);

      if(this.viewer && cloned != null &&
            (!this.mobileDevice || this.hyperlinkService.singleClick)) {
         this.hyperlinkService.clickLink(cloned, this.viewsheetClient.runtimeId,
                     this.vsInfo ? this.vsInfo.linkUri : null);
      }
   }

   clickTitleHyperlink(): void {
      this.clickSpecialHyperlink(this.model.titleLinkModel);
   }

   clickEmptyPlotHyperlink(): void {
      this.clickSpecialHyperlink(this.model.emptyPlotLinkModel);
   }

   protected getHyperlinks(): HyperlinkModel[] {
      const hyperlinkRegion = this.getSelectedRegions();
      return hyperlinkRegion.length > 0 && hyperlinkRegion[0].hyperlinks ? hyperlinkRegion[0].hyperlinks : [];
   }

   ngOnInit(): void {
      // this may be set in binding pane to start in max mode
      if(this.model.maxMode && !this.context.embed) {
         // the max size can't be measured in a hidden pane (Bug #85522)
         if(this.isContainerHidden()) {
            this.maxModeOpenPending = true;
         }
         else {
            this.openMaxMode();
         }
      }

      if(this.viewerResizeService) {
         this.resizeSubscription = this.viewerResizeService.resized.subscribe(() => {
            const key = `${this.model.absoluteName}_resizeListener`;

            this.debounceService.debounce(key, () => {
               if(this.model.maxMode) {
                  this.openMaxMode();
               }
            }, 200, []);
         });
      }

      this.tabSubscription = this.tabService.tabDeselected.subscribe(name => {
         if(name == this.model.absoluteName || name == this.model.container) {
            this.clearSelection();
         }
      });
   }

   ngOnDestroy(): void {
      super.ngOnDestroy();
      clearTimeout(this.maxSwitchTimer);
      this.maxSwitchTimer = null;
      clearTimeout(this.maxToggleTimer);
      this.maxToggleTimer = null;
      clearTimeout(this.suppressEntranceTimer);
      this.suppressEntranceTimer = null;

      if(this.chartAreasRetryTimer) {
         clearTimeout(this.chartAreasRetryTimer);
         this.chartAreasRetryTimer = null;
      }

      if(this.showHintsTimer) {
         clearTimeout(this.showHintsTimer);
         this.showHintsTimer = null;
      }

      clearTimeout(this.refreshHoldTimer);
      this.refreshHoldTimer = null;
      clearTimeout(this.reloadTimer);
      this.reloadTimer = null;
      this.subscriptions.unsubscribe();

      if(this.actionSubscription) {
         this.actionSubscription.unsubscribe();
         this.actionSubscription = null;
      }

      if(this.resizeSubscription) {
         this.resizeSubscription.unsubscribe();
         this.resizeSubscription = null;
      }

      if(this.tabSubscription) {
         this.tabSubscription.unsubscribe();
         this.tabSubscription = null;
      }

      this.keyNavigationSubscription?.unsubscribe();
      this.keyNavigationSubscription = null;
   }

   private focusInfoButton(data: FocusObjectEventModel): void {
      if(this.model) {
         focusInfoButton(this.chartContainer?.nativeElement, this.model.absoluteName, data);
      }
   }

   clearSelection(): void {
      this.model.selectedRegions = [];
      this.model.titleSelected = null;

      if(!!this.chartArea) {
         this.chartArea.clearSelection();
      }
   }

   get runtimeId(): string {
      return this.viewsheetClient.runtimeId;
   }

   getActions(): AssemblyActionGroup[] {
      return this._actions ? this._actions.showingActions : [];
   }

   getMenuActions(): AssemblyActionGroup[] {
      let groups =  this._actions ? this._actions.menuActions : [];
      return groups;
   }

   getMoreActions(): AssemblyActionGroup[] {
      let groups =  this._actions ? this._actions.getMoreActions() : [];
      return groups;
   }

   getImageUrlPrefix(): string {
      return this.vsInfo && this.vsInfo.linkUri ?
         this.vsInfo.linkUri + "getAssemblyImage" +
         "/" + Tool.byteEncode(this.runtimeId) +
         "/" + Tool.byteEncode(this.getAssemblyName()) : null;
   }

   // Entrance animation should only play in runtime-facing surfaces. Suppress it in the
   // composer editing canvas, the chart binding editor, and the wizard (editing and its
   // preview) — but not the composer Preview, which is a runtime simulation (preview, not
   // composer). See getSrc() in chart-object-area-base.
   get suppressChartAnimation(): boolean {
      return this.contextProvider.composer || this.contextProvider.binding;
   }

   saveImageAs(): void {
      let dialog: ImageFormatSelectComponent = ComponentTool.showDialog(this.ngbModalService, ImageFormatSelectComponent, (isSvg: boolean) => {
            if(this.vsInfo && this.vsInfo.linkUri) {
               const url = this.vsInfo.linkUri + "downloadAssemblyImage" +
               "/" + Tool.byteEncode(this.runtimeId) +
               "/" + Tool.byteEncode(this.getAssemblyName()) +
               "/" + this.model.objectFormat.width +
               "/" + this.model.objectFormat.height +
               "/" + isSvg;
            this.downloadService.download(url);
         }
      },
      {backdrop: "static"}, () => {
      });
   }

   private addFilter(event: MouseEvent): void {
      let colName: string;
      let dimension: boolean = false;

      if(this.model.chartSelection && this.model.chartSelection.regions &&
         this.model.chartSelection.regions.length > 0)
      {
         let index: number = -1;

         if(ChartTool.dimIdx(this.model, this.model.chartSelection.regions[0]) >= 0) {
            index = ChartTool.dimIdx(this.model, this.model.chartSelection.regions[0]);
            dimension = true;
         }
         else {
            index = ChartTool.meaIdx(this.model, this.model.chartSelection.regions[0]);
         }

         colName = this.model.stringDictionary[index];
      }

      const componentRect: ClientRect =
         this.chartContainer.nativeElement.getBoundingClientRect();
      const mouseLoc: {clientX: number, clientY: number} = this.mobileDevice && this.lastClick
         ? this.lastClick : event;
      const top: number = Math.max(mouseLoc.clientY - componentRect.top, 1);
      const left: number = Math.max(mouseLoc.clientX - componentRect.left, 1);
      const vsEvent = new FilterChartEvent(this.model.absoluteName, colName, top, left, dimension);
      vsEvent.legend = ChartTool.isLegendSelected(this.model);
      this.viewsheetClient.sendEvent(CHART_ADD_FILTER_URL, vsEvent);
   }

   @HostListener("click", ["$event"])
   getFormats(event: MouseEvent): void {
      this.onLoadFormatModel.emit(this.model);
   }

   showChartLoading(iconVisible: boolean = false): void {
      this.chartLoadingIcon = iconVisible;

      if(!this.chartLoading) {
         // Capture snapshot of current chart BEFORE detectChanges applies visibility:hidden,
         // so the old chart stays visible to the user while new tiles load. (Bug #74260)
         this.captureChartSnapshot();
         this.chartLoading = true;
         this.loadingStateChanged(this.chartLoading);
         this.detectChanges();
      }
   }

   clearChartLoading(): void {
      if(this.chartAreasRetryTimer) {
         clearTimeout(this.chartAreasRetryTimer);
         this.chartAreasRetryTimer = null;
      }

      this.chartAreasRetryCount = 0;
      // the Refresh that made the chart start over is over once its chart areas were applied
      const refreshed = this.refreshAreasApplied;
      const wasHidden = this.chartLoadingIcon && !this.plotSeenOnArrival;

      if(refreshed) {
         this.discardSnapshot = false;
         this.refreshAreasApplied = false;
         this.plotSeenOnArrival = false;
         clearTimeout(this.refreshHoldTimer);
         this.refreshHoldTimer = null;
      }

      if(this.chartLoadingTimeout) {
         clearTimeout(this.chartLoadingTimeout);
         this.chartLoadingTimeout = null;
      }

      clearTimeout(this.maxSwitchTimer);
      this.maxSwitchTimer = null;
      this.maxModeSwitching = false;
      this.maxSwitchScale = null;

      if(this.chartLoading) {
         this.noChartData = this.emptyChart || this.model.noData;
         this.chartLoading = false;
         this.chartLoadingIcon = false;
         this.loadingStateChanged(this.chartLoading);
         this.clearChartSnapshot();
         this.detectChanges();

         // The new picture was injected while the chart was hidden behind its loading icon, so its
         // entrance animations ran unseen. Play them again now that it is shown. A chart that
         // loaded fast was never hidden and has already been seen animating.
         if(this.suppressEntrance) {
            // the picture of a maximize or restore is shown without its animation; lift the
            // suppression once any animation left in it has ended
            this.holdEntranceSuppressed(VSChart.SUPPRESS_ENTRANCE_MS);
         }
         else if(refreshed && wasHidden) {
            this.chartArea?.restartAnimations();
         }
         this.onChartLoaded.emit();
      }
   }

   private captureChartSnapshot(): void {
      if(this.discardSnapshot) {
         return;
      }

      const container: HTMLElement = this.chartContainer?.nativeElement;
      if(!container) return;

      const chartAreaEl: HTMLElement = container.querySelector("chart-area");
      if(!chartAreaEl) return;

      this.clearChartSnapshot();

      // cloneNode() copies structure/attributes but not live scroll state, so the plot's
      // scroll container would render at scrollLeft/Top 0 in the clone even when the real
      // chart is scrolled -- making the whole plot appear to jump to the unscrolled
      // position while this snapshot is shown, then jump back once it's cleared. Copy its
      // live scroll position onto its clone below. (Bug #76703)
      //
      // The axis area's own scroll container (.chart-axis-area-scroll-container) doesn't
      // need this: it's positioned via [style.left.px]/[style.top.px] bindings (already
      // preserved by cloneNode) rather than native scroll, and is styled overflow:visible
      // so a scrollLeft/Top assignment on it is a no-op anyway. The proxy scrollbar
      // wrappers (.horizontal-scroll-wrapper/.vertical-scroll-wrapper) only become
      // visible/scrollable on :hover, which the clone (pointer-events:none) can never
      // match, so they stay hidden regardless.
      const scrollSelector = ".chart-plot-area-scroll-container";
      const originalScrollEls = chartAreaEl.querySelectorAll(scrollSelector);

      const clone = chartAreaEl.cloneNode(true) as HTMLElement;
      const containerRect = container.getBoundingClientRect();
      clone.style.position = "absolute";
      // Position the clone at (0, 0) within the vs-chart container rather than at
      // chart-area's flow position. chart-area is position:static, so its absolutely
      // positioned children (e.g. .chart-container) are placed relative to the outer
      // vs-chart container. After cloneNode, setting position:absolute on the clone
      // makes it a containing block, so those children would be offset relative to
      // the clone — causing a double-offset equal to titleFormat.height when a title
      // is visible. Starting the clone at origin preserves the children's positions.
      clone.style.top = "0";
      clone.style.left = "0";
      clone.style.width = containerRect.width + "px";
      clone.style.height = containerRect.height + "px";
      clone.style.pointerEvents = "none";
      // Sit above the border-div, which has z-index = model.objectFormat.zIndex in viewer mode.
      clone.style.zIndex = String((this.model?.objectFormat?.zIndex ?? 0) + 1);
      clone.style.visibility = "visible";

      if(this.maxModeSwitching && this.maxSwitchScale) {
         // the container takes the new size once the new model is rendered; stretch the old
         // picture to it
         clone.style.transformOrigin = "0 0";
         clone.style.transform = `scale(${this.maxSwitchScale.x}, ${this.maxSwitchScale.y})`;
      }

      // Canvases are blank after cloneNode; remove them (they're only selection overlays)
      Array.from(clone.querySelectorAll("canvas")).forEach((c: Element) => c.remove());

      // Inline SVG tiles carry their own <style> (hover dimming, transitions, keyframes, all
      // with document-wide selectors). The snapshot is a static picture, so it needs none of
      // that, and the original chart's stylesheet already styles the clone's matching classes.
      // Cloning them adds one stylesheet per chart to the document, and every stylesheet added
      // or removed makes the browser re-match styles across the whole (now doubled) page; with
      // a few dozen charts a dashboard Refresh spent over a minute in style recalculation.
      Array.from(clone.querySelectorAll("style")).forEach((s: Element) => s.remove());

      // Tile <img> elements use blob: object URLs owned by ChartImageDirective, which
      // revokes them when a tile reloads or the directive is destroyed (Bug #75515). The
      // cloned images are not managed by the directive, so once the underlying blob is
      // revoked they fail to (re)load with net::ERR_FAILED, leaving the snapshot blank.
      // Repoint each loaded tile's clone at a self-contained data URL captured from the
      // already-decoded original, so the snapshot no longer depends on the blob URLs
      // surviving. The element stays an <img> so existing tag/class CSS selectors (e.g.
      // ".chart-plot-area__tile img { position: absolute }") still apply. (Bug #75714)
      const originalImages = chartAreaEl.querySelectorAll("img");
      const cloneImages = clone.querySelectorAll("img");

      for(let i = 0; i < cloneImages.length; i++) {
         const cloneImg = cloneImages[i] as HTMLImageElement;
         const originalImg = originalImages[i] as HTMLImageElement;

         // drawImage requires a fully decoded source image; blob tiles are same-origin so
         // the canvas is never tainted. Anything not yet loaded would be broken anyway.
         if(originalImg && originalImg.complete && originalImg.naturalWidth > 0) {
            try {
               const canvas = document.createElement("canvas");
               canvas.width = originalImg.naturalWidth;
               canvas.height = originalImg.naturalHeight;
               canvas.getContext("2d").drawImage(originalImg, 0, 0);
               cloneImg.src = canvas.toDataURL();
            }
            catch(e) {
               cloneImg.remove();
            }
         }
         else {
            cloneImg.remove();
         }
      }

      container.appendChild(clone);

      const cloneScrollEls = clone.querySelectorAll(scrollSelector);

      for(let i = 0; i < originalScrollEls.length; i++) {
         const cloneScrollEl = cloneScrollEls[i] as HTMLElement;
         // Force a synchronous layout pass so the clone's scrollWidth/clientWidth are
         // known; otherwise the assignments below get silently clamped to 0 (the same
         // issue documented in ChartArea.ngOnChanges for the live chart's own scrollbars).
         void cloneScrollEl.offsetWidth;
         cloneScrollEl.scrollLeft = (originalScrollEls[i] as HTMLElement).scrollLeft;
         cloneScrollEl.scrollTop = (originalScrollEls[i] as HTMLElement).scrollTop;
      }

      this.chartSnapshot = clone;
   }

   private clearChartSnapshot(): void {
      if(this.chartSnapshot) {
         this.chartSnapshot.remove();
         this.chartSnapshot = null;
      }
   }

   processClearChartLoadingCommand(command: ClearChartLoadingCommand): void {
      this.clearChartLoading();
   }

   /**
    * A new model is on its way for this chart. Drop the old tiles now, as a Refresh does for
    * every chart, so the page does not hold the old and the new pictures of all the charts that
    * are being reloaded at once, which makes every layout the browser does very expensive.
    */
   // A command run in the zone is followed by a change detection of the whole page, which takes
   // about half a second on a dashboard with 28 charts, and the server sends one reloading command
   // per chart. They were handled one after the other, so the last chart was emptied seconds after
   // the first. Emptying the tiles changes the DOM directly and needs no change detection.
   protected isInZone(messageType: string): boolean {
      return messageType != "ChartReloadingCommand";
   }

   processChartReloadingCommand(command: ChartReloadingCommand): void {
      if(this.maxToggleRequested) {
         // keep the old picture, see maxToggleRequested
         return;
      }

      this.reloadRequested = true;
      this.plotSeenOnArrival = false;
      this.chartArea?.clearTiles();

      // if the model never comes (the request failed), do not let a much later, unrelated model be
      // treated as the reload's
      clearTimeout(this.reloadTimer);
      this.reloadTimer = setTimeout(() => {
         this.reloadTimer = null;
         this.reloadRequested = false;
      }, VSChart.RELOAD_WAIT_MS);
   }

   processClearMapPanCommand(command: ClearMapPanCommand): void {
      this.chartArea.clearPan();
   }

   processSetChartAreasCommand(command: SetChartAreasCommand): void {
      // Stash so the model setter (triggered by Angular CD re-binding @Input model)
      // can apply these areas immediately without a CHART_AREAS_URI round-trip. (Bug #74260)
      this.freshChartAreas = command;
      setTimeout(() => this.freshChartAreas = null, 0);

      let oldModel = Tool.clone(this.model);

      if(this.chartArea != null && (!this.dataTipService.isDataTip(this.model.absoluteName) ||
         this.dataTipService.isDataTip(this.model.absoluteName) &&
         this.dataTipService.dataTipName == this.model.absoluteName))
      {
         this.chartArea.resetScrollPosition(oldModel == null ? null : oldModel.plot, command.plot);
      }

      // the command has the lazy tooltip fields only when the regions need them
      this.clearTipVersion(this.model);
      this.clearFooter(this.model);
      this.tipRefreshPending = false;
      Object.assign(this.model, command);
      this.applyMaxBoxTileSize(this.model);
      ChartTool.fillIndex(this.model);

      if(this.chartSelection && this.chartSelection.chartObject && this.chartSelection.regions) {
         const oldRegions = oldModel.chartSelection?.regions;
         const hadSelection = oldRegions && oldRegions.length > 0;
         // make sure the same values (e.g. axis labels) are selected
         this.model.chartSelection = ChartTool.updateChartSelection(this.model, oldModel);
         const newRegions = this.model.chartSelection?.regions;
         const hasSelection = newRegions && newRegions.length > 0;

         // if existing selection is cleared because the previous data is no longer on the chart,
         // cleart the flyover conditions so we don't have flyover applied with a condition
         // that doesn't have a corresponding selection on the view. (60175)
         if(hadSelection && !hasSelection) {
            this.chartService.clearFlyover(this.model, this.viewsheetClient);
         }

         this.model.clearCanvasSubject.next(null);
      }

      // Check if chart has no axes
      if(command.axes.every(axis => axis.tiles.length == 0)) {
         this.chartArea.axisLoaded(true, "");
      }

      this.checkNoData();
      this.resetShowEmptyAreaStatus();

      // Hide chart BEFORE detectChanges so the axis-position update applied above via
      // Object.assign is never rendered while tile images are still reloading. (Bug #74260)
      // The 3-second fallback timeout prevents loading from getting stuck when onLoad
      // doesn't fire reliably (e.g. rapid max-mode transitions). (Bug #74278)
      if(command.completed) {
         this.refreshAreasApplied = this.discardSnapshot;

         // Only capture a DOM snapshot when entering a fresh loading cycle. If loading was
         // already started by showChartLoading() (i.e. RefreshVSObjectCommand arrived first
         // and the model setter called showChartLoading()), a snapshot of the old chart was
         // already taken before detectChanges() ran. Re-snapshotting here would clone the
         // DOM *after* detectChanges() already applied the new axis positions, baking the
         // misalignment into the snapshot. (Bug #74260)
         if(!this.chartLoading) {
            this.captureChartSnapshot();
         }

         this.chartLoading = true;
         this.chartLoadingIcon = true;

         if(this.chartLoadingTimeout) {
            clearTimeout(this.chartLoadingTimeout);
         }

         this.chartLoadingTimeout = setTimeout(() => {
            this.chartLoadingTimeout = null;
            this.clearChartLoading();
         }, 3000);
      }

      this.modelTS = (new Date()).getTime();
      this.detectChanges();

      if(!command.completed && this.chartLoading) {
         // Server graph computation was not yet complete (e.g. cancelled by concurrent VS
         // operations during rapid enlarge → actual size transition). Schedule a retry so
         // the loading state is not permanently stuck if no further model update arrives.
         if(this.chartAreasRetryCount >= this.MAX_CHART_AREAS_RETRIES) {
            this.clearChartLoading();
         }
         else {
            this.chartAreasRetryCount++;

            if(this.chartAreasRetryTimer) {
               clearTimeout(this.chartAreasRetryTimer);
            }

            this.chartAreasRetryTimer = setTimeout(() => {
               this.chartAreasRetryTimer = null;

               if(this.chartLoading) {
                  const event = new VSChartEvent(this.model, this.model.maxMode, this.container);
                  this.sendChartAreasEvent(event);
               }
            }, 1000);
         }
      }

      if(this.mobileDevice) {
         if(this.showHintsTimer) {
            clearTimeout(this.showHintsTimer);
         }

         this.showHints = true;
         this.detectChanges();
         this.showHintsTimer = setTimeout(() => {
            this.showHintsTimer = null;
            this.showHints = false;
            this.detectChanges();
         }, 1000);
      }
   }

   checkNoData() {
      // for vs, if model is invalid, it will show loading and not clear loading.
      if(this.chartLoading && (this.model?.invalid || this.model.noData)) {
         this.clearChartLoading();
         return;
      }

      if(this.isBinding) {
         this.noChartData = false;
         return;
      }

      if(!this.chartLoading) {
         // 1. when chart is loading, waiting for loading is finish and then to check no data or not
         // 2. for chart is not plot and no data is all true, show no data available.
         //    if only no data, but have some plot. we should not show no data label
         //    if only no plot but have some data on some places, should not show no data label.
         // 3. if brush, no data will also be false, for it should show gray chart if no data.
         this.noChartData = this.emptyChart || this.model.noData;
      }
      else if(!this.model.noData) {
         this.noChartData = false;
      }
   }

   /**
    * Check whether the chart has any data (composer).
    */
   get emptyChart(): boolean {
      if(!this.showEmptyArea || this.model.invalid) {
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
    * When using the zoom slider, display the chart regions as they would appear if
    * applied with the selected zoom level
    */
   sizeSliderTick(sizeRatio: number, vertical: boolean) {
      // kept for aria-valuetext: the model ratio changes only after the debounced server reply
      this.sliderTickRatio[vertical ? "vertical" : "horizontal"] = Number(sizeRatio);

      if(this.model.showResizePreview) {
         const currentScale = vertical ? this.model.heightRatio : this.model.widthRatio;
         const scale = sizeRatio / currentScale;
         // epsilon should be less than the tick size of the input
         const epsilon = 0.001;
         let clear = false;

         if(Math.abs(scale - 1) < epsilon) {
            clear = true;
         }

         this.plotScaleInfo = {
            scale,
            vertical,
            clear
         };
      }
   }

   changeSizeRatio(sizeRatio: number, vertical: boolean): void {
      const chartEvent = new VSChartPlotResizeEvent(this.model, false, sizeRatio, vertical);
      const key = this.getAssemblyName() + (vertical ? "vertical-resize-slider" : "horizontal-resize-slider");
      this.debounceService.debounce(key, () => {
         this.viewsheetClient.sendEvent(CHART_PLOT_RESIZE_URL, chartEvent);
      }, 400, []);
   }

   public changeTitle(title: string): void {
      let event: ChangeVSObjectTextEvent = new ChangeVSObjectTextEvent(
         this.model.absoluteName, title);
      const url = this.contextProvider.vsWizardPreview
         ? CHART_WIZARD_CHANGE_TITLE_URL
         : CHART_CHANGE_TITLE_URL;

      this.model.title = title;
      this.viewsheetClient.sendEvent(url, event);
   }

   openRichTitle(): void {
      if(!this.model.vizModern) {
         return;
      }

      const name = this.getAssemblyName();
      openRichTitleDialog(
         { modelService: this.modelService, dialogService: this.modalService },
         { runtimeId: this.viewsheetClient.runtimeId, objectId: name,
           variableValues: this.variableValues ? this.variableValues(name) : [] },
         result => sendRichTitle(this.viewsheetClient, name, result));
   }

   openFooter(): void {
      if(!this.model.vizModern || this.viewer && !this.context.binding || this.vsWizard ||
         this.vsWizardPreview)
      {
         return;
      }

      const name = this.getAssemblyName();
      openChartFooterDialog(
         { modelService: this.modelService, dialogService: this.modalService },
         { runtimeId: this.viewsheetClient.runtimeId, objectId: name,
           variableValues: this.variableValues ? this.variableValues(name) : [] },
         result => sendChartFooter(this.viewsheetClient, name, result));
   }

   titleResizeMove(event: any): void {
      this.onTitleResizeMove.emit(event.rect.height);
   }

   titleResizeEnd(): void {
      this.onTitleResizeEnd.emit();
   }

   isDataTip(): boolean {
      return this.viewer && this.dataTipService && this.model &&
         (this.dataTipService.isDataTip(this.model.absoluteName) ||
          this.model.container && this.dataTipService.isDataTip(this.model.container));
   }

   isForceTab(): boolean {
      return this.contextProvider.composer || this.contextProvider.preview;
   }

   /**
    * Clears state that needs to be cleared when the chart is recreated.
    */
   private clearChartState(): void {
      this.model.chartSelection = null;
      this.dataTipService.hideDataTip();
   }

   // AnnotationVSUtil.resetAnnotationPosition set the relative position of annotation to
   // bounds including legends, but contentBounds doesn't include lgends. Merge the content
   // and legends bounds here to match.
   get annotationContainerBounds(): Rectangle {
      const contentBounds: Rectangular = this.model.plot.layoutBounds;
      let titleHeight = 0;

      if(this.model.titleVisible) {
         titleHeight = this.model.titleFormat.height;
      }

      const chartContainerBounds = this.chartContainerBounds;

      return new Rectangle(chartContainerBounds.x + contentBounds.x + (this.model.padding?.left || 0),
         chartContainerBounds.y + contentBounds.y + (this.model.padding?.top || 0) + titleHeight,
         contentBounds.width, contentBounds.height);
   }

   get chartContainerBounds(): Rectangle {
      return new Rectangle(this.model.objectFormat.left, this.model.objectFormat.top,
         this.model.objectFormat.width, this.model.objectFormat.height);
   }

   get footerLeft(): number {
      return (this.model.padding?.left || 0) + cssBorderWidth(this.model.objectFormat.border?.left);
   }

   get footerBottom(): number {
      return (this.model.padding?.bottom || 0) +
         cssBorderWidth(this.model.objectFormat.border?.bottom);
   }

   get horizontalResizerShown(): boolean {
      return horizontalPlotResizerShown(this.model);
   }

   get verticalResizerShown(): boolean {
      return verticalPlotResizerShown(this.model);
   }

   get horizontalResizerLength(): number | null {
      return plotResizerLength(this.model.plot?.layoutBounds?.width);
   }

   get verticalResizerLength(): number | null {
      return plotResizerLength(this.model.plot?.layoutBounds?.height);
   }

   /** aria-valuetext of the horizontal slider: percent of the original plot width. */
   get horizontalResizerValueText(): string | null {
      return plotResizerValueText(this.sliderTickRatio.horizontal ?? this.model.widthRatio,
                                  this.model.initialWidthRatio);
   }

   /** aria-valuetext of the vertical slider: percent of the original plot height. */
   get verticalResizerValueText(): string | null {
      return plotResizerValueText(this.sliderTickRatio.vertical ?? this.model.heightRatio,
                                  this.model.initialHeightRatio);
   }

   get showDCIcon(): boolean {
      return !this.dataTipService.isDataTipVisible(this.getAssemblyName()) &&
         !this.mobileDevice && !this.contextProvider.vsWizardPreview && !!this.model.dateComparisonDescription;
   }

   click(event: MouseEvent) {
      this.lastClick = {clientX: event.clientX, clientY: event.clientY};
   }

   protected detectChanges(): void {
      this.changeDetectorRef.detectChanges();
   }

   zoomInMap(steps: number) {
      this.chartService.zoomMap(this.model, this.viewsheetClient, steps);
   }

   zoomOutMap(steps: number) {
      this.chartService.zoomMap(this.model, this.viewsheetClient, -steps);
   }

   zoomByWheel(event: WheelEvent) {
      if(!GraphTypes.isGeo(this.model?.chartType)) {
         return;
      }

      event.preventDefault(); // don't scroll pane
      // up (zoom-in) is negative
      const steps = -event.deltaY / 100;
      this.chartService.zoomMap(this.model, this.viewsheetClient, steps);
   }

   clearPanZoomMap() {
      this.chartService.clearPanZoomMap(this.model, this.viewsheetClient);
   }

   panMap(pan: Point) {
      this.chartService.panMap(this.model, this.viewsheetClient, pan.x, pan.y);
   }

   get dateComparisonTipStyle(): string {
      return "right: " + (this.model.drillTip ? 20 : 3) + "px";
   }

   isTipOverlapToolbar(): boolean {
      if(this.contextProvider.vsWizardPreview) {
         return true;
      }

      return !this.embeddedVS && !this.contextProvider.binding && this.model.objectFormat.top <= 20 ||
         this.embeddedVS && this.embeddedVSBounds.y <= 20;
   }

   showDateComparisonDialog() {
      this.actions.onAssemblyActionEvent.emit(
         new AssemblyActionEvent("chart date-comparison", this.model, null));
   }

   protected isPopupOrDataTipSource(): boolean {
      return this.dataTipService.isDataTipSource(this.model.absoluteName);
   }
}
