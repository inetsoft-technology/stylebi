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
import { HttpParams } from "@angular/common/http";
import {
   AfterViewChecked,
   ChangeDetectorRef,
   Component,
   ElementRef,
   OnDestroy,
   OnInit,
   Optional,
   QueryList,
   ViewChild,
   ViewChildren
} from "@angular/core";
import { ActivatedRoute, NavigationExtras, Params, Router } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { from, Observable, of, Subscription } from "rxjs";
import { CanComponentDeactivate } from "../../../../../shared/util/guard/can-component-deactivate";
import { ViewConstants } from "../view-constants";
import { ComponentTool } from "../../common/util/component-tool";
import { GuiTool } from "../../common/util/gui-tool";
import { HideNavService } from "../../portal/services/hide-nav.service";
import { SetPrincipalCommand } from "../../vsobjects/command/set-principal-command";
import {
   ComposerToken,
   ContextProvider,
   EmbedToken,
   ViewerContextProviderFactory
} from "../../vsobjects/context-provider.service";
import { BaseTableModel } from "../../vsobjects/model/base-table-model";
import { VSChartModel } from "../../vsobjects/model/vs-chart-model";
import { VSUtil } from "../../vsobjects/util/vs-util";
import { ViewerAppComponent } from "../../vsobjects/viewer-app.component";
import { PageTabService, TabInfoModel } from "../services/page-tab.service";
import { ViewDataService } from "../services/view-data.service";
import { ViewData } from "../view-data";
import { Tool } from "../../../../../shared/util/tool";
import { map, mergeMap } from "rxjs/operators";
import { ModelService } from "../../widget/services/model.service";
import { ShowHyperlinkService } from "../../vsobjects/show-hyperlink.service";
import { PageTabComponent } from "./page-tab.component";


@Component({
    selector: "v-viewer-view",
    templateUrl: "viewer-view.component.html",
    styleUrls: ["viewer-view.component.scss"],
    providers: [
        ShowHyperlinkService,
        {
            provide: ContextProvider,
            useFactory: ViewerContextProviderFactory,
            deps: [[new Optional(), ComposerToken], [new Optional(), EmbedToken]]
        }
    ],
    imports: [ViewerAppComponent, PageTabComponent]
})
export class ViewerViewComponent implements OnInit, OnDestroy, CanComponentDeactivate, AfterViewChecked {
   @ViewChildren("viewerApp") viewerApps: QueryList<ViewerAppComponent>;
   @ViewChild("pageTabBar") pageTabBar: ElementRef;
   runtimeId: string;
   principal: string;
   securityEnabled: boolean;
   toolbarPermissions: string[];
   aiAssistantPermission: boolean = false;
   visible = true;
   fullScreen = false;
   dashboardName: string = null;
   inPortal = false;
   inDashboard = false;
   fullScreenId: string;
   tabBarHeight: number = 0;
   hasBaseEntry: boolean = false;
   drillTabsTop: boolean = false;
   drillTabsTopPx: string | null = null;
   toolbarVisible: boolean = true;
   public modified: boolean = false;
   private subscriptions: Subscription = new Subscription();
   private readonly isMobile: boolean = GuiTool.isMobileDevice();

   constructor(private route: ActivatedRoute,
               private router: Router,
               private viewDataService: ViewDataService,
               private modelService: ModelService,
               private modalService: NgbModal,
               private hideNavService: HideNavService,
               private pageTabService: PageTabService,
               private changeRef: ChangeDetectorRef)
   {
   }

   public ngOnInit(): void {
      // Capture whether we're returning from the binding editor before the async subscribe,
      // while getCurrentNavigation() is still valid (component activates during navigation).
      const returnFromEditor = !!this.router.getCurrentNavigation()?.extras.state?.["returnFromEditor"];

      this.subscriptions.add(this.route.data.subscribe((data: {
         viewData: ViewData
         principalCommand: SetPrincipalCommand
      }) => {
         const existingTab = this.pageTabService.tabs.find(tab => tab.id === data.viewData.assetId);

         if(!existingTab || !returnFromEditor) {
            this.pageTabService.clearTabs();
            const tab: TabInfoModel = {
               id: data.viewData.assetId,
               label: this.pageTabService.getVSTabLabel(data.viewData.assetId),
               tooltip: this.pageTabService.getVSTabLabel(data.viewData.assetId),
               isFocused: true,
               runtimeId: data.viewData.runtimeId
            };
            this.pageTabService.addTab(tab);
         }
         else {
            // Returning from binding editor — existingTab may be the root or a linked/drilled VS
            // tab. Either way, preserve sibling tabs and just update this tab's runtimeId.
            existingTab.runtimeId = data.viewData.runtimeId;
         }

         this.queryParameters = this.updateQueryParams(data.viewData.queryParameters);
         // getQueryParameters in resolver gets the previous url information
         // call it here to get the current page parameters
         this.runtimeId = data.viewData.runtimeId;
         this.principal = data.principalCommand.principal;
         this.securityEnabled = data.principalCommand.securityEnabled;
         this.toolbarPermissions = data.viewData.toolbarPermissions;
         this.aiAssistantPermission = data.principalCommand.aiAssistantPermission;
         this.viewDataService.data.aiAssistantPermission = this.aiAssistantPermission;
         this.inPortal = data.viewData.portal;
         this.inDashboard = data.viewData.dashboard;
         this.fullScreen = data.viewData.fullScreen;
         this.dashboardName = data.viewData.dashboardName;
         this.fullScreenId = data.viewData.fullScreenId;
         this.hasBaseEntry = data.viewData.hasBaseEntry;
         this.modified = false;
      }));

      this.subscriptions.add(this.pageTabService.onRefreshPage.subscribe((tab: TabInfoModel) => {
         this.runtimeId = tab.runtimeId;
      }));

      this.subscriptions.add(this.pageTabService.getDrillTabsTop()
         .subscribe({
            next: data => { this.drillTabsTop = data; this.updateDrillTabsTopPx(); },
            error: err => console.error("Failed to load drill tabs top setting", err)
         }));
   }

   /**
    * Maintain the previous parameters and overwrite with new instead of clearing
    * so when we follow a hyperlink and go back we keep our variable values
    */
   private updateQueryParams(data: Map<string, string[]>) {
      const queryParams = new Map<string, string[]>();

      if(data != null) {
         // hyperlink parameter
         if(data.has("previousURL")) {
            data.delete("runtimeId");
            this.queryParameters != null &&
               this.queryParameters.forEach((v, k) => queryParams.set(k, v));
         }

         data.forEach((v, k) => queryParams.set(k, v));
      }

      GuiTool.getQueryParameters().forEach((v, k) => queryParams.set(k, v));
      return queryParams;
   }

   public ngOnDestroy(): void {
      if(this.subscriptions) {
         this.subscriptions.unsubscribe();
      }
   }

   ngAfterViewChecked() {
      // get subpixel height to avoid a 1px gap between the tab bar and the view
      const h = this.tabs.length && this.pageTabBar
         ? this.pageTabBar.nativeElement.getBoundingClientRect().height : 0;

      if(h != this.tabBarHeight) {
         this.tabBarHeight = h;
         this.changeRef.detectChanges();
      }
   }

   get tabs(): TabInfoModel[] {
      return this.pageTabService.tabs;
   }

   public get currentTab(): TabInfoModel {
      return this.pageTabService.currentTab;
   }

   private get assetId(): string {
      return this.currentTab != null ? this.currentTab.id : null;
   }

   public closeCurrentTab(): void {
      this.pageTabService.closeTab(this.currentTab);
   }

   get queryParameters(): Map<string, string[]> {
      return this.currentTab.queryParameters;
   }

   set queryParameters(queryParameters: Map<string, string[]>) {
      this.currentTab.queryParameters = queryParameters;
   }

   public onEditTable(evt: any): void {
      if(!evt) {
         return;
      }

      let model: BaseTableModel = evt.model;
      const viewerApp = this.getActiveViewerApp();
      this.viewDataService.data.assetId = this.assetId;
      this.viewDataService.data.tableModel = model;
      this.viewDataService.data.chartModel = null;
      this.viewDataService.data.variableValues =
         VSUtil.getVariableList(viewerApp.vsObjects, model.absoluteName);
      this.viewDataService.data.linkUri = viewerApp.vsInfo.linkUri;
      this.viewDataService.data.runtimeId = viewerApp.runtimeId;
      this.viewDataService.data.toolbarPermissions = viewerApp.toolbarPermissions;
      this.viewDataService.data.aiAssistantPermission = this.aiAssistantPermission;

      // Prevent all viewer-apps from closing their server-side sessions on destroy,
      // not just the active one — otherwise sibling tabs' sessions get explicitly
      // closed and are expired when returning from the binding editor.
      this.viewerApps.forEach(app => app.gotoBindingPane = true);
      this.openEditor("Failed to navigate to table editor: ", evt.isMetadata);
   }

   public onEditChart(evt: any): void {
      if(!evt) {
         return;
      }

      let model: VSChartModel = evt.model;

      const viewerApp = this.getActiveViewerApp();
      this.viewDataService.data.assetId = this.assetId;
      this.viewDataService.data.chartModel = model;
      this.viewDataService.data.tableModel = null;
      this.viewDataService.data.variableValues =
         VSUtil.getVariableList(viewerApp.vsObjects, model.absoluteName, true);
      this.viewDataService.data.linkUri = viewerApp.vsInfo.linkUri;
      this.viewDataService.data.runtimeId = viewerApp.runtimeId;
      this.viewDataService.data.toolbarPermissions = viewerApp.toolbarPermissions;
      this.viewDataService.data.aiAssistantPermission = this.aiAssistantPermission;

      // Prevent all viewer-apps from closing their server-side sessions on destroy,
      // not just the active one — otherwise sibling tabs' sessions get explicitly
      // closed and are expired when returning from the binding editor.
      this.viewerApps.forEach(app => app.gotoBindingPane = true);
      this.openEditor("Failed to navigate to chart editor: ", evt.isMetadata);
   }

   public onViewsheetClosed(): void {
      if(this.inPortal) {
         this.tabs.splice(0, this.tabs.length);
         this.pageTabService.onViewerClosed.next();
      }
   }

   public canDeactivate(): Observable<boolean> | Promise<boolean> | boolean {
      const viewerApp = this.getActiveViewerApp();

      if(!!!viewerApp) {
         return true;
      }

      const params = new HttpParams().set("runtimeId", Tool.byteEncode(viewerApp.runtimeId));

      return this.modelService.getModel("../api/vs/checkFormTables", params)
         .pipe(
            mergeMap((showConfirm) => {
               if(showConfirm) {
                  const msg: string = "_#(js:common.warnUnsavedChanges)";
                  return from(
                     ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", msg)
                  ).pipe(map((result) => result === "ok"));
               }
               else if(this.modified) {
                  return from(ComponentTool.showAnnotationChangedDialog(this.modalService));
               }
               else {
                  return of(true);
               }
            })
         );
   }

   private openEditor(errorMsg: string, isMetadata: boolean): void {
      let queryParams: Params = {
         fullScreen: this.fullScreen
      };
      queryParams = this.hideNavService.appendParameter(queryParams);

      const navigationExtras: NavigationExtras = {
         queryParams: queryParams,
         skipLocationChange: true
      };

      const params = this.dashboardName ?
         {assetId: this.assetId, dashboardName: this.dashboardName, hasBaseEntry: this.hasBaseEntry} :
         {assetId: this.assetId, isMetadata: isMetadata, hasBaseEntry: this.hasBaseEntry};

      this.router.navigate(["/viewer/edit", params], navigationExtras)
         .catch((error: any) => {
            console.error(errorMsg, error);
         });
   }

   openViewsheet(runtimeId: string): void {
      const hideNavParam: Params = this.hideNavService.appendParameter({});
      const target: string = this.inPortal ? "/portal/tab/report/vs" : "/viewer";
      this.router.navigate([target + "/view/" + runtimeId], hideNavParam);
   }

   isActiveTab(tab: TabInfoModel): boolean {
      return this.visible && tab != null && tab == this.currentTab;
   }

   private getActiveViewerApp(): ViewerAppComponent | undefined {
      return this.viewerApps.find(app => app.active);
   }

   isIframe(): boolean {
      return GuiTool.isIFrame();
   }

   onToolbarVisibleChange(value: boolean) {
      this.toolbarVisible = value;
      this.updateDrillTabsTopPx();
   }

   private updateDrillTabsTopPx(): void {
      if(this.drillTabsTop) {
         if(this.toolbarVisible) {
            // a Portal viewer in the modern look declares --inet-viewer-toolbar-height (40px);
            // elsewhere it is undefined and the fallback is today's 33
            // the phone band is 52px in the modern look (--inet-viewer-toolbar-height-mobile), 66 otherwise
            this.drillTabsTopPx = this.isMobile
               ? "var(--inet-viewer-toolbar-height-mobile, " + ViewConstants.TOOLBAR_HEIGHT_MOBILE_PX + "px)"
               : "var(--inet-viewer-toolbar-height, " + ViewConstants.TOOLBAR_HEIGHT_PX + "px)";
         } else {
            this.drillTabsTopPx = "0px";
         }
      } else {
         this.drillTabsTopPx = null;
      }
   }
}
