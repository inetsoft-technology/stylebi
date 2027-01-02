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
   AfterViewInit,
   ChangeDetectorRef,
   Component,
   ElementRef,
   inject,
   Injector,
   Input,
   NgZone,
   OnDestroy,
   OnInit,
   ViewChild,
   ViewContainerRef
} from "@angular/core";
import { ActivatedRoute, Params, Router } from "@angular/router";
import { BehaviorSubject, forkJoin, Subscription } from "rxjs";
import { Tool } from "../../../../../shared/util/tool";
import { Dimension } from "../../common/data/dimension";
import { GuiTool } from "../../common/util/gui-tool";
import {
   CommandProcessor,
   ViewsheetClientService,
   ViewsheetCommandMessage
} from "../../common/viewsheet-client";
import { TouchAssetEvent } from "../../composer/gui/ws/socket/touch-asset-event";
import { AbstractVSActions } from "../../vsobjects/action/abstract-vs-actions";
import { AddVSObjectCommand } from "../../vsobjects/command/add-vs-object-command";
import { RefreshVSObjectCommand } from "../../vsobjects/command/refresh-vs-object-command";
import { SetRuntimeIdCommand } from "../../vsobjects/command/set-runtime-id-command";
import { SetViewsheetInfoCommand } from "../../vsobjects/command/set-viewsheet-info-command";
import { WizAvailabilityService } from "../../composer/gui/wiz/services/wiz-availability.service";
import { ViewsheetInfo } from "../../vsobjects/data/viewsheet-info";
import { OpenViewsheetEvent } from "../../vsobjects/event/open-viewsheet-event";
import { VSObjectModel } from "../../vsobjects/model/vs-object-model";
import { VSUtil } from "../../vsobjects/util/vs-util";
import { DialogService } from "../../widget/slide-out/dialog-service.service";
import { ComponentTool } from "../../common/util/component-tool";
import { NgbModal, NgbModalConfig } from "@ng-bootstrap/ng-bootstrap";
import { MiniToolbarService } from "../../vsobjects/objects/mini-toolbar/mini-toolbar.service";
import { ScaleService } from "../../widget/services/scale/scale-service";
import { VSChartModel } from "../../vsobjects/model/vs-chart-model";
import { horizontalPlotResizerShown } from "../../vsobjects/objects/chart/plot-resizer-length";
import { EmbedChartActions } from "./embed-chart-actions";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { EmbedContextMenu } from "../embed-context-menu";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { EMBED_CHART_URL_MATCHER } from "./embed-chart-url-matcher";
import { VSChartService } from "../../vsobjects/objects/chart/services/vs-chart.service";
import { ChartService } from "../../graph/services/chart.service";
import { DndService } from "../../common/dnd/dnd.service";
import { VSDndService } from "../../common/dnd/vs-dnd.service";
import { ModelService } from "../../widget/services/model.service";
import { DownloadService } from "../../../../../shared/download/download.service";
import { TooltipService } from "../../widget/tooltip/tooltip.service";
import { ShadowDomService } from "../shadow-dom.service";
import { ShowHyperlinkService } from "../../vsobjects/show-hyperlink.service";
import { CollectParametersCommand } from "../../vsobjects/command/collect-parameters-command";
import { CollectParametersOverEvent } from "../../common/event/collect-parameters-over-event";
import { first } from "rxjs/operators";
import { VSRefreshEvent } from "../../vsobjects/event/vs-refresh-event";
import { RefreshVsAssemblyEvent } from "../../vsobjects/event/refresh-vs-assembly-event";
import { DebounceService } from "../../widget/services/debounce.service";
import { InteractService } from "../../widget/interact/interact.service";
import { EmbedErrorCommand } from "../embed-error-command";
import { AdhocFilterService } from "../../vsobjects/objects/data-tip/adhoc-filter.service";
import { DownloadTargetComponent } from "../../../../../shared/download/download-target.component";
import { ResizedDirective } from "../../../../../shared/resize-event/resized.directive";
import { VSChart } from "../../vsobjects/objects/chart/vs-chart.component";
import { MiniToolbar } from "../../vsobjects/objects/mini-toolbar/mini-toolbar.component";
import { InteractContainerDirective } from "../../widget/interact/interact-container.directive";

import { EmbedTheme } from "../embed-theme";

const OPEN_VS_URI: string = "/events/open";
const CLOSE_VIEWSHEET_SOCKET_URI: string = "/events/composer/viewsheet/close";
const TOUCH_ASSET_URI: string = "/events/composer/touch-asset";
const COLLECT_PARAMS_URI: string = "/events/vs/collectParameters";
declare const window: any;
// The model types <vs-chart> can draw. It throws while rendering any other.
const DRAWABLE_MODEL_TYPES: ReadonlySet<string> = new Set(["VSChart"]);

@Component({
    imports: [DownloadTargetComponent, ResizedDirective, VSChart, MiniToolbar, InteractContainerDirective],
    selector: "embed-chart",
    templateUrl: "./embed-chart.component.html",
    styleUrls: ["./embed-chart.component.scss"],
    providers: [
        ViewsheetClientService,
        DownloadService,
        TooltipService,
        NgbModal,
        DialogService,
        FixedDropdownService,
        InteractService,
        DebounceService,
        AdhocFilterService,
        VSChartService,
        { provide: ChartService, useExisting: VSChartService },
        { provide: DndService, useClass: VSDndService, deps: [ModelService, NgbModal, ViewsheetClientService] }
    ]
})
export class EmbedChartComponent extends CommandProcessor implements OnInit, OnDestroy, AfterViewInit {
   @Input() url: string;

   /**
    * Feature #85352: the host page's theme, "light" or "dark" (any case). Stamped on this
    * element's runtime copy only; any other value is ignored and the dashboard is followed. Not
    * used for an element attached to an open runtime. A change re-opens the element's runtime.
    */
   @Input()
   set theme(value: string) {
      const changed = this.embedTheme.set(value, this.elementRef?.nativeElement);

      if(this.inputRuntimeId) {
         this.embedTheme.warnRuntimeId(this.elementRef?.nativeElement);
      }
      else if(changed) {
         this.reopenForTheme();
      }
   }

   get theme(): string {
      return this.embedTheme.value;
   }

   private readonly embedTheme = new EmbedTheme();
   private themeOpenSent = false;
   private themeReopenPending = false;

   /**
    * Opens the chart without its title bar (the host page already shows a title of its own).
    * Applied to this element's runtime copy only; the saved viewsheet keeps its title. A custom
    * element sets it from the "hide-chart-title" attribute, which arrives as the string "true".
    * Deliberately not a url query parameter: any open parameter turns the open into a viewer-mode
    * open.
    */
   @Input()
   set hideChartTitle(value: boolean | string) {
      this._hideChartTitle = value === true || value === "true";
   }

   get hideChartTitle(): boolean {
      return this._hideChartTitle;
   }

   private _hideChartTitle = false;

   // Settable by the embedding page (e.g. wiz sets el.wizMaximized = false when the user closes
   // its own fullscreen overlay by some means other than this component's own toolbar icon, such
   // as clicking a backdrop) so the "wiz-fullscreen" toolbar action's icon/label stay correct.
   // Not model state: model gets replaced wholesale on every server refresh (see
   // processAddVSObjectCommand/processRefreshVSObjectCommand), which would otherwise reset this.
   private _wizMaximized = false;

   // Whether the embedding page set wizMaximized at all. See isWizFullscreenAvailable.
   private wizFullscreenManaged = false;
   private readonly wizAvailability = inject(WizAvailabilityService);

   @Input()
   set wizMaximized(value: boolean) {
      this._wizMaximized = !!value;
      this.wizFullscreenManaged = true;
      this.cdRef.detectChanges();
   }

   get wizMaximized(): boolean {
      return this._wizMaximized;
   }

   /**
    * Whether the "Show Enlarged / Actual Size" toolbar toggle is shown. It asks the embedding page
    * to change its own fullscreen state, so it is shown on a server with the wiz service (the
    * viewsheet info says so) or to a page that set wizMaximized. Not only the latter: wiz sets
    * wizMaximized only when its maximized state changes, and it replaces the element when the
    * chart or the runtime changes, so a new element would not get it. A community server never
    * says so, so there any other embed looks as it did without the toggle (wiz migration E84).
    */
   private isWizFullscreenAvailable(): boolean {
      return this.wizFullscreenManaged || this.wizAvailability.available;
   }

   appSize: Dimension;
   assemblySize: Dimension;
   vsInfo: ViewsheetInfo;
   vsObject: VSChartModel;
   vsObjectActions: AbstractVSActions<any>;
   assetId: string;
   assemblyName: string;
   queryParams: Params = {};
   private inputRuntimeId: string;
   mobileDevice: boolean = GuiTool.isMobileDevice();
   connected: boolean;
   errorTimeout: any;
   showError: boolean;
   /** The named assembly is of a kind this element cannot draw. */
   wrongAssemblyType: boolean;
   timeoutError: boolean;
   @ViewChild("viewerRoot") viewerRoot: ElementRef;

   // Commands whose process*Command handler mutates a field this component's template reads
   // directly: runtimeId ([attr.runtime-id], the <vs-chart> @if), vsInfo ([vsInfo]),
   // vsObject/vsObjectActions ([model]/[actions], the <vs-chart> @if), showError (the error
   // panel @if). Every other command this component receives either has no process*Command
   // handler at all (falls through CommandProcessor's dispatch as a no-op) or only has side
   // effects the template never reads -- so only these five need a forced check.
   private static readonly CD_TICK_COMMAND_TYPES = new Set<string>([
      "SetRuntimeIdCommand", "SetViewsheetInfoCommand", "AddVSObjectCommand",
      "RefreshVSObjectCommand", "EmbedErrorCommand"
   ]);

   private subscriptions: Subscription = new Subscription();
   private _runtimeId: string;
   private serverUpdateIntervalId: any;
   private openTimer: ReturnType<typeof setTimeout> | null = null;
   private updateEnabled: boolean;
   private touchInterval: number;
   variableValuesFunction: (objName: string) => string[] =
      (objName: string) => this.getVariableValues(objName);

   constructor(public viewsheetClient: ViewsheetClientService,
               private dialogService: DialogService,
               private zone: NgZone,
               private route: ActivatedRoute,
               private router: Router,
               private modalService: NgbModal,
               private miniToolbarService: MiniToolbarService,
               private scaleService: ScaleService,
               private contextProvider: ContextProvider,
               private dropdownService: FixedDropdownService,
               private tooltipService: TooltipService,
               private modalConfig: NgbModalConfig,
               private viewContainerRef: ViewContainerRef,
               private injector: Injector,
               private shadowDomService: ShadowDomService,
               private showHyperlinkService: ShowHyperlinkService,
               private debounceService: DebounceService,
               private elementRef: ElementRef,
               private cdRef: ChangeDetectorRef)
   {
      super(viewsheetClient, zone, true);
      shadowDomService.addShadowRootHost(injector, viewContainerRef.element?.nativeElement);
      showHyperlinkService.inEmbed = true;

      // When bootstrapped as a <inetsoft-chart> custom element (@angular/elements), this
      // component's view is attached directly to the page-wide ApplicationRef. The element app
      // is bootstrapped with createApplication() and is therefore zoneless (NgZone is a no-op),
      // so a field changed from a STOMP/RxJS callback schedules no refresh on its own; a tick
      // caused by another <inetsoft-chart> on the same page only refreshes that element's view
      // (bug #76903) -- the command handlers below correctly update this component's fields,
      // but the view is never re-checked. Force a check after the specific commands whose
      // handler mutates a template-bound field (see CD_TICK_COMMAND_TYPES above) instead of
      // relying on an implicit app-wide tick.
      this.subscriptions.add(this.viewsheetClient.commands.subscribe(
         (message: ViewsheetCommandMessage) => {
            if(EmbedChartComponent.CD_TICK_COMMAND_TYPES.has(message.type)) {
               this.cdRef.detectChanges();
            }
         }));
   }

   get runtimeId(): string {
      return this._runtimeId;
   }

   set runtimeId(value: string) {
      this._runtimeId = value;
   }

   getAssemblyName(): string {
      return null;
   }

   ngOnInit(): void {
      // custom element url
      if(this.url) {
         const tree = this.router.parseUrl(this.url);
         const segments = tree.root?.children?.primary?.segments ?? tree.root?.segments;
         const result = EMBED_CHART_URL_MATCHER(segments);

         if(!result) {
            this.showError = true;
            console.error("Invalid embed URL: " + this.url);
            return;
         }

         this.assetId = result.posParams?.assetId?.path;
         this.assemblyName = result.posParams?.assemblyName?.path;
         this.inputRuntimeId = result.posParams?.runtimeId?.path;
         this.queryParams = tree.queryParams;
         this.subscriptions.add(
            (window.inetsoftConnected as BehaviorSubject<boolean>).subscribe((connected) => {
               if(!this.connected && connected) {
                  this.connected = true;

                  if(!!this.errorTimeout) {
                     clearTimeout(this.errorTimeout);
                  }

                  this.showError = false;
                  this.openViewsheet();
                  this.cdRef.detectChanges();
               }

               if(!this.connected && !connected) {
                  this.errorTimeout = setTimeout(() => {
                     this.showError = true;
                     console.error("InetSoft client not connected. Please make sure to login first.");
                     this.cdRef.detectChanges();
                  }, 1000);
               }
            })
         );
      }
      else {
         if(document.body.className.indexOf("app-loaded") == -1) {
            document.body.className += " app-loaded";
            const splash = document.querySelector<HTMLElement>(".loading-splash");
            splash?.addEventListener("transitionend", () => splash.style.display = "none", { once: true });
         }

         this.subscriptions.add(
            forkJoin([this.route.queryParams, this.route.params].map(obs => obs.pipe(first())))
               .subscribe(([queryParams, params]) => {
                  this.queryParams = queryParams;
                  this.assetId = params.assetId;
                  this.assemblyName = params.assemblyName;
                  this.inputRuntimeId = params.runtimeId;
                  this.openViewsheet();
               }));
      }

      // Subscribe to heartbeat and touch asset to prevent expiration
      this.subscriptions.add(this.viewsheetClient.onHeartbeat.subscribe(() => {
         let event = new TouchAssetEvent();
         event.setDesign(false);
         event.setChanged(false);
         event.setUpdate(false);
         this.viewsheetClient.sendEvent(TOUCH_ASSET_URI, event);
      }));
   }

   ngAfterViewInit(): void {
      this.tooltipService.container = this.viewerRoot.nativeElement;
      this.modalConfig.container = this.viewerRoot.nativeElement;
      this.dropdownService.container = this.viewerRoot.nativeElement;
      // handle dropdown in a dialog outside the bounds of the chart element
      this.dropdownService.allowPositionOutsideContainer = true;
      this.dialogService.container = this.viewerRoot.nativeElement;
   }

   /**
    * Flips wizMaximized and dispatches a plain DOM CustomEvent (with the new value) on this
    * component's own host element, when the "wiz-fullscreen" toolbar action (see
    * EmbedChartActions) is clicked - so a consumer embedding <inetsoft-chart> as a plain custom
    * element (no Angular APIs available) can toggle showing it bigger. Deliberately does not
    * touch model.maxMode/openMaxMode()/closeMaxMode() - see the comment on the "chart
    * wiz-fullscreen" action for why that mechanism doesn't fit the embed context.
    */
   toggleWizFullscreen(): void {
      this._wizMaximized = !this._wizMaximized;
      this.elementRef.nativeElement.dispatchEvent(
         new CustomEvent("wizfullscreen", { bubbles: true, composed: true, detail: { maximized: this._wizMaximized } })
      );
   }

   /**
    * Dispatches a plain DOM CustomEvent on this component's own host element once the wrapped
    * <vs-chart> reports it has actually finished rendering (see VSChart.onChartLoaded) - so a
    * consumer embedding <inetsoft-chart> as a plain custom element (no Angular APIs available)
    * can learn when the chart is done instead of guessing from unrelated DOM signals or a fixed
    * timeout. See toggleWizFullscreen() above for the same host-dispatch pattern.
    */
   dispatchLoaded(): void {
      this.elementRef.nativeElement.dispatchEvent(new CustomEvent("loaded", { bubbles: true, composed: true }));
   }

   ngOnDestroy() {
      clearTimeout(this.errorTimeout);
      this.cancelPendingOpen();
      this.dialogService.ngOnDestroy();
      this.clearServerUpdateInterval();

      if(!!this.subscriptions) {
         this.subscriptions.unsubscribe();
         this.subscriptions = null;
      }
   }

   // noinspection JSUnusedGlobalSymbols
   /**
    * Sets the runtime identifier of the viewsheet instance.
    *
    * @param command the command object containing the identifier.
    */
   processSetRuntimeIdCommand(command: SetRuntimeIdCommand): void {
      this.viewsheetClient.runtimeId = command.runtimeId;
      this.runtimeId = command.runtimeId;

      if(command.themeIgnoredClassic) {
         this.embedTheme.warnClassic(this.elementRef?.nativeElement);
      }

      if(this.themeReopenPending) {
         // the theme changed while the open was in flight: replace that runtime
         this.reopenForTheme();
         return;
      }

      // A newly opened embedded assembly may need an explicit refresh to apply the
      // requested assembly size after the runtime is established.
      if(this.assemblyName && !this.inputRuntimeId) {
         // The fresh-open path only needs the targeted refresh; a full onResize() here
         // would be redundant because it would see the same current dimensions.
         this.refreshEmbedAssembly();
         return;
      }

      // call onResize in case the element was resized while the server was processing
      // open viewsheet event
      this.onResize();
   }

   // noinspection JSUnusedGlobalSymbols
   /**
    * Set info for the viewsheet
    *
    * @param {SetViewsheetInfoCommand} command
    */
   processSetViewsheetInfoCommand(command: SetViewsheetInfoCommand): void {
      // a server with the wiz service says so in the viewsheet info (wiz migration D34)
      this.wizAvailability.applyServerProperties(command);

      if(!this.vsInfo || this.vsInfo.linkUri != command.linkUri) {
         this.updateVSInfo(command.linkUri);
      }

      // reset server update interval if any values are changed
      if(this.updateEnabled != command.info["updateEnabled"] ||
         this.touchInterval != command.info["touchInterval"])
      {
         this.updateEnabled = command.info["updateEnabled"];
         this.touchInterval = command.info["touchInterval"];
         this.setServerUpdateInterval();
      }
   }

   processAddVSObjectCommand(command: AddVSObjectCommand): void {
      if(this.assemblyName != command.name) {
         return;
      }

      if(this.rejectModel(command.model)) {
         return;
      }

      if(this.vsObject) {
         this.vsObject = <VSChartModel>VSUtil.replaceObject(Tool.clone(this.vsObject), command.model);
      }
      else {
         this.vsObject = <VSChartModel>command.model;
      }

      this.vsObject.active = true;
      this.updateVSInfo();

      this.vsObjectActions = new EmbedChartActions(this.vsObject, null,
         this.contextProvider, false, null, null, this.miniToolbarService,
         () => this.wizMaximized, () => this.toggleWizFullscreen(),
         () => this.isWizFullscreenAvailable());

      // As an Angular Elements custom element, this component's view is not refreshed by the
      // zone tick that wraps websocket command processing. Without an explicit detectChanges,
      // the template @if (vsObject && runtimeId) is never re-evaluated on a fresh open, so
      // <vs-chart> is never created and its model setter never requests the chart areas
      // (/events/vschart/areas) — leaving the plot null and the chart blank until some DOM
      // event (e.g. a window resize) happens to trigger change detection. Force CD here so the
      // chart mounts and renders on open.
      this.cdRef.detectChanges();
   }

   /**
    * The server sends the named assembly's own model whatever this element is. One that cannot
    * be drawn is not kept, so no mini toolbar is offered and the wizMaximized setter does not
    * throw into the embedding page, and the error display is shown instead.
    */
   private rejectModel(model: VSObjectModel): boolean {
      this.wrongAssemblyType = !DRAWABLE_MODEL_TYPES.has(model.objectType);

      if(this.wrongAssemblyType) {
         this.vsObject = null;
         this.vsObjectActions = null;
         console.error(`Cannot show a ${model.objectType} assembly in a chart element: ${this.assemblyName}`);
         this.cdRef.detectChanges();
      }

      return this.wrongAssemblyType;
   }

   // noinspection JSUnusedGlobalSymbols
   processRefreshVSObjectCommand(command: RefreshVSObjectCommand): void {
      if(this.assemblyName != command.info.absoluteName) {
         return;
      }

      if(this.rejectModel(command.info)) {
         return;
      }

      if(!this.vsObject) {
         this.vsObject = <VSChartModel> command.info;
      }
      else {
         this.vsObject = <VSChartModel>VSUtil.replaceObject(Tool.clone(this.vsObject), command.info);
      }

      this.vsObject.active = true;
      this.vsObjectActions = new EmbedChartActions(this.vsObject, null,
         this.contextProvider, false, null, null, this.miniToolbarService,
         () => this.wizMaximized, () => this.toggleWizFullscreen(),
         () => this.isWizFullscreenAvailable());

      // See processAddVSObjectCommand: force change detection so the embed view updates outside
      // of a DOM event (custom-element views are not covered by the command-processing zone tick).
      this.cdRef.detectChanges();
   }

   // noinspection JSUnusedGlobalSymbols
   /**
    * Receive parameter prompts.
    * @param {CollectParametersCommand} command
    */
   processCollectParametersCommand(command: CollectParametersCommand): void {
      // query params are sent in the open sheet event, send empty list here
      let event: CollectParametersOverEvent = new CollectParametersOverEvent([], true, command.isOpenSheet);
      this.viewsheetClient.sendEvent(COLLECT_PARAMS_URI, event);
   }

   // noinspection JSUnusedGlobalSymbols
   processEmbedErrorCommand(command: EmbedErrorCommand): void {
      this.showError = true;
      console.error(command.message);
   }

   downloadStarted(url: string): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Info)", "_#(js:common.downloadStart)");
   }

   isMiniToolbarVisible(): boolean {
      if(!this.vsObject) {
         return false;
      }

      // the horizontal slider takes the toolbar's row, so test that it is drawn rather than
      // showPlotResizers, which can be set on a plot too small to carry one
      if(this.vsObject.objectType == "VSChart" && horizontalPlotResizerShown(this.vsObject)) {
         return false;
      }

      return true;
   }

   public getToolbarTop(object: VSObjectModel): number {
      return object.objectFormat.top;
   }

   public getToolbarLeft(object: VSObjectModel): number {
      let left: number;

      // 1. the left property of max mode has setting to 0 in server
      // 2. some max mode assembly has not start from 0. e.g. selection list.
      left = object.objectFormat.left;
      const containerBounds = this.viewerRoot.nativeElement.getBoundingClientRect();

      return this.miniToolbarService.getToolbarLeft(left, containerBounds,
         this.scaleService.getCurrentScale(), 0, false,
         this.vsObjectActions.toolbarActions, null);
   }

   public getToolbarWidth(object: VSObjectModel): number {
      const containerBounds = this.viewerRoot.nativeElement.getBoundingClientRect();
      return this.miniToolbarService.getToolbarWidth(object, containerBounds,
         this.scaleService.getCurrentScale(), 0, false, null);
   }

   onMouseEnter(event: any): void {
      this.miniToolbarService.handleMouseEnter(this.vsObject?.absoluteName, event);
   }

   showMiniToolbar(): boolean {
      return !this.miniToolbarService?.isMiniToolbarHidden(this.vsObject?.absoluteName);
   }

   private openViewsheet(): void {
      if(this.inputRuntimeId) {
         this.embedTheme.warnRuntimeId(this.elementRef?.nativeElement);
         this.viewsheetClient.runtimeId = this.inputRuntimeId;
         this.runtimeId = this.inputRuntimeId;
         this.subscriptions.add(this.viewsheetClient.whenConnected()
            .subscribe(() => setTimeout(() => this.refreshEmbedAssembly(), 0)));
         this.subscriptions.add(this.viewsheetClient.connectionError().subscribe((error) => {
            this.timeoutError = !!error;
         }));
         this.viewsheetClient.connect(!!this.url);
         // Do not close the viewsheet on destroy: it was created externally by the
         // API caller and may be reused after this component is gone.
      }
      else if(this.assetId) {
         this.subscriptions.add(this.viewsheetClient.whenConnected()
            .subscribe(() => {
               this.openTimer = setTimeout(() => {
                  this.openTimer = null;
                  this.openViewsheet0();
               }, 0);
            }));
         this.subscriptions.add(this.viewsheetClient.connectionError().subscribe((error) => {
            this.timeoutError = !!error;
            // Not a command, so not covered by the CD_TICK_COMMAND_TYPES check above (bug
            // #77291). markForCheck() rather than detectChanges(): this can emit synchronously
            // from connect() below while ngOnInit is still running.
            this.cdRef.markForCheck();
         }));
         this.viewsheetClient.connect(!!this.url);
         this.viewsheetClient.beforeDestroy = () => this.beforeDestroy();
      }
      else {
         this.showError = true;
         this.timeoutError = false;
         console.error("The runtime or asset identifier must be provided");
      }
   }

   private refreshEmbedAssembly(): void {
      this.setAppSize();

      if(this.assemblySize == null || this.assemblySize.width == 0 || this.assemblySize.height == 0) {
         return;
      }

      // queryParams are intentionally not forwarded: the caller-owned viewsheet was
      // already opened with its parameters applied; re-sending them on refresh would
      // override any runtime state the caller has set since opening.
      const refreshEvent: RefreshVsAssemblyEvent = {
         vsRuntimeId: this.runtimeId,
         assemblyName: this.assemblyName,
         embed: true,
         assemblySize: this.assemblySize
      };
      this.viewsheetClient.sendEvent("/events/vs/refresh/assembly", refreshEvent);
   }

   /**
    * Feature #85352: a changed theme attribute opens a new runtime through the normal open
    * path and releases the old one. Before the open is sent nothing is needed, the open reads
    * the value; while it is in flight the replacement waits for the runtime id.
    */
   private reopenForTheme(): void {
      if(!this.themeOpenSent || this.inputRuntimeId || !this.assetId) {
         return;
      }

      if(!this.runtimeId) {
         this.themeReopenPending = true;
         return;
      }

      this.themeReopenPending = false;
      this.closeViewsheetOnServer();
      this.viewsheetClient.runtimeId = null;
      this.runtimeId = null;
      this.vsObject = null;
      this.openViewsheet0();
   }

   /**
    * Requests that the server open the viewsheet.
    */
   private openViewsheet0(): void {
      this.setAppSize();
      let event: OpenViewsheetEvent = new OpenViewsheetEvent(
         this.assetId, this.appSize.width, this.appSize.height, this.mobileDevice,
         window.navigator.userAgent);
      event.embed = true;
      event.embedAssemblyName = this.assemblyName;
      event.embedAssemblySize = this.assemblySize;
      event.embedTheme = this.embedTheme.value;
      this.themeOpenSent = true;
      event.embedHideChartTitle = this._hideChartTitle;
      event.disableParameterSheet = true;

      for(let param in this.queryParams) {
         if(this.queryParams.hasOwnProperty(param)) {
            event.parameters[param] = [this.queryParams[param]];
         }
      }

      this.viewsheetClient.sendOpenEvent(OPEN_VS_URI, event);
   }

   /**
    * Bug #77292: an open scheduled but not sent yet must never be sent once the element is
    * removed, it would open a viewsheet that nothing closes.
    */
   private cancelPendingOpen(): void {
      if(this.openTimer != null) {
         clearTimeout(this.openTimer);
         this.openTimer = null;
      }
   }

   private beforeDestroy(): void {
      this.cancelPendingOpen();
      this.closeViewsheetOnServer();
   }

   /**
    * Close the viewsheet on the server side. If the element is removed while the open is in
    * flight, the close is deferred until the runtime id arrives (bug #77292).
    */
   private closeViewsheetOnServer(): void {
      this.viewsheetClient.closeWhenRuntimeIdKnown(CLOSE_VIEWSHEET_SOCKET_URI);
   }

   private updateVSInfo(linkUri: string = null) {
      const vsObjects = this.vsObject != null ? [this.vsObject] : [];

      if(!this.vsInfo) {
         this.vsInfo = new ViewsheetInfo(vsObjects, linkUri, false,
            this.runtimeId);
      }

      if(linkUri) {
         this.vsInfo.linkUri = linkUri;
      }

      if(this.runtimeId) {
         this.vsInfo.runtimeId = this.runtimeId;
      }

      this.vsInfo.vsObjects = vsObjects;
   }

   setAppSize(): void {
      this.appSize = new Dimension(this.viewerRoot.nativeElement.offsetWidth,
         this.viewerRoot.nativeElement.offsetHeight);

      const sbSize = GuiTool.measureScrollbars();
      this.assemblySize = new Dimension(Math.max(0, this.appSize.width - sbSize),
         Math.max(0, this.appSize.height - sbSize));
   }

   onOpenContextMenu(event: MouseEvent) {
      EmbedContextMenu.open(this.vsObjectActions, event, this.dropdownService,
         this.miniToolbarService, this.vsObject?.absoluteName);
   }

   /**
    * Update data from server at the specified interval if update is enabled.
    */
   setServerUpdateInterval(): void {
      this.clearServerUpdateInterval();

      if(this.updateEnabled) {
         // clear old server update interval
         let interval: number = this.touchInterval ? this.touchInterval * 1000 : 60000;
         this.serverUpdateIntervalId = setInterval(() => {
            let event = new TouchAssetEvent();
            event.setDesign(false);
            event.setChanged(false);
            event.setUpdate(true);
            event.setWidth(this.viewerRoot.nativeElement.offsetWidth);
            event.setHeight(this.viewerRoot.nativeElement.offsetHeight);
            this.viewsheetClient.sendEvent(TOUCH_ASSET_URI, event);
         }, interval);
      }
   }

   clearServerUpdateInterval(): void {
      if(this.serverUpdateIntervalId != null && !isNaN(this.serverUpdateIntervalId)) {
         clearInterval(this.serverUpdateIntervalId);
      }
   }

   public getVariableValues(name: string): string[] {
      return VSUtil.getVariableList(this.vsInfo.vsObjects, name);
   }

   onResize() {
      // if runtime id not set yet then ignore the resize events
      if(this.runtimeId == null || this.appSize == null) {
         return;
      }

      const oldAppSize = new Dimension(this.appSize.width, this.appSize.height);
      this.setAppSize();

      // no change or set to 0 then ignore
      if(this.appSize.width == 0 || this.appSize.height == 0 ||
         (oldAppSize.width == this.appSize.width && oldAppSize.height == this.appSize.height))
      {
         return;
      }

      this.debounceService.debounce("embed-chart-vs-resize" + this.runtimeId, () => {
         if(this.inputRuntimeId) {
            const refreshEvent: RefreshVsAssemblyEvent = {
               vsRuntimeId: this.runtimeId,
               assemblyName: this.assemblyName,
               // Intentionally omit embed=true here: resize should update an existing
               // embedded assembly session, not create embed metadata on the server.
               assemblySize: this.assemblySize
            };
            this.viewsheetClient.sendEvent("/events/vs/refresh/assembly", refreshEvent);
         }
         else {
            const refreshEvent = new VSRefreshEvent();
            refreshEvent.setWidth(this.appSize.width);
            refreshEvent.setHeight(this.appSize.height);
            refreshEvent.setEmbedAssemblySize(this.assemblySize);
            this.viewsheetClient.sendEvent("/events/vs/refresh", refreshEvent);
         }
      }, 100, []);
   }
}

