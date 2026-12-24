/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
   HostListener,
   Injector,
   Input,
   OnDestroy,
   OnInit,
   ViewChild,
   ViewContainerRef
} from "@angular/core";

import { Router } from "@angular/router";
import { NgbModal, NgbModalConfig } from "@ng-bootstrap/ng-bootstrap";
import { BehaviorSubject, Subscription } from "rxjs";
import { DownloadService } from "../../../../../shared/download/download.service";
import { DownloadTargetComponent } from "../../../../../shared/download/download-target.component";
import { FullScreenService } from "../../common/services/full-screen.service";
import { ComponentTool } from "../../common/util/component-tool";
import { GuiTool } from "../../common/util/gui-tool";
import { ViewsheetClientService } from "../../common/viewsheet-client";
import { ShowHyperlinkService } from "../../vsobjects/show-hyperlink.service";
import { VSLoadingDisplay } from "../../vsobjects/objects/vs-loading-display/vs-loading-display.component";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { InteractService } from "../../widget/interact/interact.service";
import { DebounceService } from "../../widget/services/debounce.service";
import { DialogService } from "../../widget/slide-out/dialog-service.service";
import { TooltipService } from "../../widget/tooltip/tooltip.service";
import { ShadowDomService } from "../shadow-dom.service";
import { EMBED_VIEWER_URL_MATCHER } from "./embed-viewer-url-matcher";
import { EmbedShellState, ViewerAppComponent } from "../../vsobjects/viewer-app.component";
import { EmbedTheme, markEmbedThemeIgnored } from "../embed-theme";

declare const window: any;

@Component({
    selector: "embed-viewer",
    templateUrl: "./embed-viewer.component.html",
    styleUrls: ["./embed-viewer.component.scss"],
    imports: [ViewerAppComponent, VSLoadingDisplay, DownloadTargetComponent],
    providers: [
        DownloadService,
        TooltipService,
        NgbModal,
        DialogService,
        FixedDropdownService,
        InteractService,
        DebounceService
    ]
})
export class EmbedViewerComponent implements OnInit, OnDestroy, AfterViewInit {
   @Input() url: string;

   @Input()
   set globalLoadingIndicator(value: boolean | string) {
      this._globalLoadingIndicator = this.isTrue(value);
   }

   get globalLoadingIndicator(): boolean {
      return this._globalLoadingIndicator;
   }

   @Input()
   set hideLoadingIndicator(value: boolean | string) {
      this._hideLoadingIndicator = this.isTrue(value);
   }

   get hideLoadingIndicator(): boolean {
      return this._hideLoadingIndicator;
   }

   @Input()
   set hideMiniToolbar(value: boolean | string) {
      this._hideMiniToolbar = this.isTrue(value);
   }

   get hideMiniToolbar(): boolean {
      return this._hideMiniToolbar;
   }

   @Input()
   set hideToolbar(value: boolean | string) {
      this._hideToolbar = this.isTrue(value);
   }

   get hideToolbar(): boolean {
      return this._hideToolbar;
   }

   @Input()
   set hideEditActions(value: boolean | string) {
      this._hideEditActions = this.isTrue(value);
   }

   get hideEditActions(): boolean {
      return this._hideEditActions;
   }

   @Input()
   set scale(value: boolean | string) {
      this._scale = this.isTrue(value);
   }

   get scale(): boolean {
      return this._scale;
   }

   /**
    * Feature #85352: the host page's theme, "light" or "dark" (any case). Wins over the
    * dashboard's own look for this viewer; any other value is ignored. A change re-opens the
    * dashboard.
    */
   @Input()
   set theme(value: string) {
      if(this.embedTheme.set(value)) {
         this.themeIgnored = false;
         this.applyShellClasses();
         this.reloadViewer();
      }
   }

   get theme(): string {
      return this.embedTheme.value;
   }

   readonly embedTheme = new EmbedTheme();
   private shellState: EmbedShellState = null;
   /** The open reply said the theme is ignored (classic dashboard): behave as without it. */
   private themeIgnored = false;
   reloading = false;

   private _hideToolbar: boolean = true;
   private _hideMiniToolbar: boolean = true;
   private _hideEditActions: boolean = false;
   private _globalLoadingIndicator: boolean = true;
   private _hideLoadingIndicator: boolean = false;
   private _scale: boolean = false;
   assetId: string;
   queryParams: Map<string, string[]>;
   mobileDevice: boolean = GuiTool.isMobileDevice();
   connected: boolean = false;
   errorTimeout: any;
   showError: boolean;
   loading: boolean;
   dataTipPopComponentVisible: boolean;
   width: number;
   height: number;
   private loadingSet: Set<string> = new Set<string>();
   @ViewChild("embedViewer") embedViewer: ElementRef;
   @ViewChild("viewerApp") viewerApp: ViewerAppComponent;
   overlayContainer: HTMLElement;
   overlayWrapper: HTMLElement;

   private subscriptions: Subscription = new Subscription();

   constructor(public viewsheetClient: ViewsheetClientService,
               private dialogService: DialogService,
               private router: Router,
               private modalService: NgbModal,
               private dropdownService: FixedDropdownService,
               private tooltipService: TooltipService,
               private modalConfig: NgbModalConfig,
               private viewContainerRef: ViewContainerRef,
               private injector: Injector,
               private shadowDomService: ShadowDomService,
               private showHyperlinkService: ShowHyperlinkService,
               private cdRef: ChangeDetectorRef,
               private debounceService: DebounceService,
               private fullScreenService: FullScreenService)
   {
      shadowDomService.addShadowRootHost(injector, viewContainerRef.element?.nativeElement);
      showHyperlinkService.inEmbed = true;
   }

   ngOnInit(): void {
      // custom element url
      if(this.url) {
         const tree = this.router.parseUrl(this.url);
         const segments = tree.root?.children?.primary?.segments ?? tree.root?.segments;
         const result = EMBED_VIEWER_URL_MATCHER(segments);

         if(!result) {
            this.showError = true;
            console.error("Invalid embed URL: " + this.url);
            return;
         }

         this.assetId = result.posParams?.assetId?.path;
         this.queryParams = new Map();
         this.queryParams.set("disableParameterSheet", ["true"]);

         if(this.scale) {
            this.queryParams.set("__scaleToScreen__", ["true"]);
         }

         const paramMap = tree.queryParamMap;

         paramMap.keys.forEach(key => {
            const value = paramMap.getAll(key);

            if(value) {
               this.queryParams.set(key, value);
            }
         });

         this.subscriptions.add(
            (window.inetsoftConnected as BehaviorSubject<boolean>).subscribe((connected) => {
               if(!this.connected && connected) {
                  this.connected = true;

                  if(!!this.errorTimeout) {
                     clearTimeout(this.errorTimeout);
                  }

                  this.showError = false;
                  this.cdRef.detectChanges();
               }

               if(!this.connected && !connected) {
                  this.errorTimeout = setTimeout(() => {
                     this.showError = true;
                     console.error("InetSoft client not connected. Please make sure to login first.");
                     this.cdRef.detectChanges();
                  }, 2000);
               }
            })
         );
      }

      this.createOverlayContainer();
   }

   ngAfterViewInit(): void {
      this.tooltipService.container = this.overlayWrapper;
      this.modalConfig.container = this.overlayWrapper;
      this.dropdownService.container = this.overlayWrapper;
      // handle dropdown in a dialog outside the bounds of the element
      this.dropdownService.allowPositionOutsideContainer = true;
      this.dialogService.container = this.overlayWrapper;
   }

   ngOnDestroy() {
      clearTimeout(this.errorTimeout);
      this.dialogService.ngOnDestroy();

      if(!!this.subscriptions) {
         this.subscriptions.unsubscribe();
         this.subscriptions = null;
      }
   }

   downloadStarted(url: string): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Info)", "_#(js:common.downloadStart)");
   }

   onEmbedError(message: string): void {
      this.showError = !!message;

      if(this.showError) {
         this.loading = false;
         console.error(message);
      }

      this.cdRef.detectChanges();
   }

   onLoadingStateChanged(event: { name: string, loading: boolean }) {
      if(!event.loading) {
         this.loadingSet.delete(event.name);
      }
      else {
         this.loadingSet.add(event.name);
      }

      // if not loading then immediately set the value, otherwise debounce to get a
      // smoother loading animation and prevent loading icon from stuttering
      if(!this.loading) {
         this.loading = this.loadingSet.size > 0;
      }
      else {
         this.debounceService.debounce("embed-viewer-loading", () => {
            this.loading = this.loadingSet.size > 0;
            this.cdRef.detectChanges();
         }, 500, []);
      }
   }

   private isTrue(value: boolean | string) {
      return value === true || value === "true" || value === "";
   }

   onDataTipPopComponentVisible(visible: boolean) {
      this.dataTipPopComponentVisible = visible;
   }

   getViewerOffsetFunc() {
      if(this.fullScreenService.fullScreenMode) {
         return null;
      }

      return this.viewerOffsetFunc;
   }

   viewerOffsetFunc = () => {
      let embedViewerRect = this.embedViewer.nativeElement.getBoundingClientRect();

      return {
         x: embedViewerRect.left,
         y: embedViewerRect.top,
         width: window.innerWidth - embedViewerRect.left,
         height: window.innerHeight - embedViewerRect.top,
         scrollLeft: 0,
         scrollTop: 0
      };
   };

   @HostListener("mouseleave", ["$event"])
   onMouseLeave(event: MouseEvent): void {
      this.viewerApp?.clearDataTipPopComponents();
   }

   onViewerSizeChanged(size: {width: number, height: number}) {
      this.width = size.width;
      this.height = size.height;
   }

   private createOverlayContainer() {
      this.overlayContainer = document.getElementById("inetsoft-viewer-overlay");

      if(!this.overlayContainer) {
         this.overlayContainer = document.createElement("div");
         this.overlayContainer.id = "inetsoft-viewer-overlay";
         document.body.appendChild(this.overlayContainer);
      }

      // the popups go into a wrapper, so that viz-shell-dark can key on a descendant of the overlay
      this.overlayWrapper = this.overlayContainer
         .querySelector<HTMLElement>(":scope > .inetsoft-viewer-overlay-wrapper");

      if(!this.overlayWrapper) {
         this.overlayWrapper = document.createElement("div");
         this.overlayWrapper.className = "inetsoft-viewer-overlay-wrapper";
         this.overlayContainer.appendChild(this.overlayWrapper);
      }
   }

   /** The viewer's own look, set by the viewer when the dashboard's view info arrives. */
   onEmbedShellState(state: EmbedShellState): void {
      this.shellState = state;
      this.applyShellClasses();
      this.cdRef.detectChanges();
   }

   /** The dashboard is classic: drop what came from the theme alone, mark the host and overlay. */
   onEmbedThemeIgnored(): void {
      this.themeIgnored = true;
      this.applyShellClasses();
      this.cdRef.detectChanges();
   }

   /** The attribute if valid, otherwise the org's dark gate on a modern shell, as before. */
   get shellDark(): boolean {
      const theme = this.themeIgnored ? null : this.embedTheme.value;

      if(theme != null) {
         return theme === "dark" && (this.shellState == null || this.shellState.modern);
      }

      return !!this.shellState && this.shellState.modern && this.shellState.darkGate;
   }

   /**
    * The classes the viewer used to write to the page body, on the host element and the shared
    * overlay instead: viz-shell, viz-classic, viz-density-*, accessible, and shell-dark when the
    * resolved theme is dark. viz-shell-dark keys on descendants only, so it is bound on the first
    * wrapper (embed-viewer.component.html) and on the overlay's wrapper.
    */
   private applyShellClasses(): void {
      const host: HTMLElement = this.viewContainerRef.element?.nativeElement;
      const dark = !this.themeIgnored && this.shellDark && this.embedTheme.value === "dark";

      for(const target of [host, this.overlayContainer]) {
         if(!target) {
            continue;
         }

         // the theme alone is known at first paint; a classic dashboard (no modern shell) ignores it
         target.classList.toggle("shell-dark", dark);
         markEmbedThemeIgnored(target, this.themeIgnored);

         if(this.shellState) {
            target.classList.toggle("viz-shell", this.shellState.modern);
            target.classList.toggle("viz-classic", !this.shellState.modern);
            target.classList.remove(
               "viz-density-comfortable", "viz-density-compact", "viz-density-dense");

            if(this.shellState.density) {
               target.classList.add(`viz-density-${this.shellState.density}`);
            }

            target.classList.toggle("accessible", this.shellState.accessible);
         }
      }

      this.overlayWrapper?.classList.toggle("viz-shell-dark", this.shellDark);
   }

   /** The overlay is shared by every viewer on the page: it follows the one in use. */
   @HostListener("pointerdown")
   @HostListener("focusin")
   onViewerActivated(): void {
      this.applyShellClasses();
   }

   private reloadViewer(): void {
      if(!this.viewerApp) {
         return;
      }

      // a new runtime through the normal open path: the old viewer-app closes its own
      this.reloading = true;
      this.cdRef.detectChanges();
      this.reloading = false;
      this.cdRef.detectChanges();
   }
}
