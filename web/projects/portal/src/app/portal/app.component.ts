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

import { HttpClient } from "@angular/common/http";
import { AsyncPipe } from "@angular/common";
import { Component, Inject, inject, OnDestroy, OnInit, DOCUMENT } from "@angular/core";
import { Title } from "@angular/platform-browser";
import { ActivatedRoute, Router, RouterLink, RouterLinkActive, RouterOutlet } from "@angular/router";
import { NgbDatepickerConfig, NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subject, Subscription } from "rxjs";
import { takeUntil } from "rxjs/operators";
import { AiAssistantPanelComponent } from "../../../../shared/ai-assistant/ai-assistant-panel.component";
import { AiAssistantService } from "../../../../shared/ai-assistant/ai-assistant.service";
import { AiAssistantDialogService } from "../common/services/ai-assistant-dialog.service";
import { LogoutService } from "../../../../shared/util/logout.service";
import { AssetEntry, createAssetEntry } from "../../../../shared/data/asset-entry";
import { LicenseInfo } from "../common/data/license-info";
import { FirstDayOfWeekService } from "../common/services/first-day-of-week.service";
import { DashboardTabStateService } from "../common/viewsheet-client/dashboard-tab-state.service";
import { LicenseInfoService } from "../common/services/license-info.service";
import { OpenComposerService } from "../common/services/open-composer.service";
import { ComponentTool } from "../common/util/component-tool";
import { GuiTool } from "../common/util/gui-tool";
import { DefaultFocusDirective } from "../widget/directive/default-focus.directive";
import { EnterClickDirective } from "../widget/directive/enter-click.directive";
import { MenuKeyboardDirective } from "../widget/directive/menu-keyboard.directive";
import { FixedDropdownDirective } from "../widget/fixed-dropdown/fixed-dropdown.directive";
import { SecurityEnabledEvent } from "../../../../em/src/app/settings/security/security-settings-page/security-enabled-event";
import { PortalCreationPermissions } from "./custom/portal-creation-permissions";
import { PreferencesDialog } from "./dialog/preferences-dialog.component";
import { PortalModel } from "./portal-model";
import { WizDraggableButtonDirective } from "./wiz-draggable-button.directive";
import { PortalTab, PortalTabs } from "./portal-tab";
import { CurrentRouteService } from "./services/current-route.service";
import { HideNavService } from "./services/hide-nav.service";
import { HistoryBarService } from "./services/history-bar.service";
import { PortalModelService } from "./services/portal-model.service";
import { PortalTabsService } from "./services/portal-tabs.service";
import { GettingStartedService } from "../widget/dialog/getting-started-dialog/service/getting-started.service";
import { ChartPaletteService } from "../widget/color-picker/chart-palette.service";

const PORTAL_MODEL_URI: string = "../api/portal/get-portal-model";
const REFRESH_CREATION_PERMISSION_URI = "../api/portal/refresh-creation-permissions";
const COMPOSER_WIZARD_STATUS_URI: string = "../api/composer/wizard/status";
const PORTAL_PROFILING_URI: string = "../api/portal/set-profiling/";
const PORTAL_CHECK_SHOW_GETTING_STARTED_URI: string = "../api/portal/getting-started";
const SECURITY_ENABLED_URI = "../api/em/security/get-enable-security";
declare const window: any;

@Component({
    imports: [
    AsyncPipe,
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    AiAssistantPanelComponent,
    FixedDropdownDirective,
    EnterClickDirective,
    MenuKeyboardDirective,
    DefaultFocusDirective,
    WizDraggableButtonDirective
],
    selector: "portal-app",
    templateUrl: "app.component.html",
    styleUrls: ["app.component.scss"]
})
export class PortalAppComponent implements OnInit, OnDestroy {
   PortalTabs = PortalTabs;
   model: PortalModel;
   portalTabs: PortalTab[];
   customPortalTabs: PortalTab[];
   hideNav: boolean;
   logoSrc: string = "../portal/logo";
   mobile: boolean;
   currentUrl: string;
   tabBodyHeight: number;
   securityEnabled = false;
   private routeSubscription: Subscription;
   private readonly dashboardTabState = inject(DashboardTabStateService);
   private licenseInfo: LicenseInfo;
   private readonly ACCESSIBILITY_CLASS: string = "accessible";
   // Org-level shell state only. Assembly chrome keys off "viz-modern" on the
   // assembly's own wrapper, not on this body class.
   private readonly VIZ_SHELL_CLASS: string = "viz-shell";
   private readonly VIZ_DENSITY_CLASSES: string[] =
      ["viz-density-comfortable", "viz-density-compact", "viz-density-dense"];
   private readonly VIZ_SHELL_DARK_CLASS: string = "viz-shell-dark";
   private destroy$ = new Subject<void>();
   private isGettingStartedShown: boolean = false;
   private readonly _onMessage = (evt: MessageEvent) => this.handleMessageEvent(evt);

   // Bug #84830: the modern look's keyboard markup (Tab stops, roles, menu keys); Classic keeps its markup
   get modern(): boolean {
      return GuiTool.isVizShell();
   }

   get openComposerEnabled(): boolean {
      return this.model.composerEnabled;
   }

   constructor(public aiAssistantService: AiAssistantService,
               public aiAssistantDialogService: AiAssistantDialogService,
               private modalService: NgbModal,
               private http: HttpClient,
               private portalTabsService: PortalTabsService,
               private ngbDatepickerConfig: NgbDatepickerConfig,
               private route: ActivatedRoute,
               private router: Router,
               private hideNavService: HideNavService,
               private portalModelService: PortalModelService,
               private historyBarService: HistoryBarService,
               private licenseInfoService: LicenseInfoService,
               private openComposerService: OpenComposerService,
               currentRouteService: CurrentRouteService,
               @Inject(DOCUMENT) private document: Document,
               private firstDayOfWeekService: FirstDayOfWeekService,
               private bodyTitle: Title,
               private logoutService: LogoutService,
               private gettingStartedService: GettingStartedService,
               chartPaletteService: ChartPaletteService)
   {
      chartPaletteService.ensureLoaded(); // warm the chart-series palette before any picker opens
      this.aiAssistantService.loadCurrentUser();
      ngbDatepickerConfig.minDate = { year: 1900, month: 1, day: 1 };
      ngbDatepickerConfig.maxDate = { year: 2099, month: 12, day: 31 };

      this.routeSubscription = currentRouteService.currentUrl.subscribe(
         (url) => {
            this.currentUrl = url;
            this.showGettingStarted();
         }
      );
   }

   ngOnInit(): void {
      this.mobile = GuiTool.isMobileDevice();

      if(document.body.className.indexOf("app-loaded") == -1) {
         document.body.className += " app-loaded";
         const splash = document.querySelector<HTMLElement>(".loading-splash");
         splash?.addEventListener("transitionend", () => splash.style.display = "none", { once: true });
      }

      this.route
         .queryParams
         .subscribe(params => {
            let hideNav = params["hideNav"] === "true";

            if(!this.hideNavService.hideNav) {
               this.hideNavService.hideNav = hideNav;
               this.hideNav = hideNav;
            }
            else {
               this.hideNav = this.hideNavService.hideNav;
            }

            if(params["openDialog"] && params["openDialog"] === "preferences") {
               this.showPreferences();
            }
         });


      this.http.get<PortalModel>(PORTAL_MODEL_URI)
         .subscribe((model) => {
            this.model = model;
            this.portalModelService.model = model;
            this.aiAssistantService.aiAssistantVisible = model.aiAssistantVisible;
            this.updateAccessibility();
            this.updateVisualizationMode();
            this.checkDefaultTab();

            let title = model.title;
            let idx;

            if((idx = this.currentUrl.indexOf("vs/view/")) > 0) {
               title = decodeURIComponent(this.currentUrl.substring(idx + 8));
            }

            const entry: AssetEntry = createAssetEntry(title);
            this.bodyTitle.setTitle(entry ? entry.path : title);
            this.logoutService.setLogoutUrl(model.logoutUrl);
         });

      this.http.get<SecurityEnabledEvent>(SECURITY_ENABLED_URI)
         .subscribe((event) => {
            this.securityEnabled = !!event?.enable;
            this.checkDefaultTab();
         });

      this.portalTabsService.getPortalTabs().subscribe((portalTabs) => {
         this.portalTabs = portalTabs;
         this.checkDefaultTab();
      });

      this.portalTabsService.getCustomTabs().subscribe((tabs) => {
         this.customPortalTabs = tabs.filter(tab => tab.visible);
      });

      this.licenseInfoService.getLicenseInfo().subscribe(info => this.licenseInfo = info);
      window.addEventListener("message", this._onMessage, false);

      this.firstDayOfWeekService.getFirstDay().subscribe((model) => {
         this.ngbDatepickerConfig.firstDayOfWeek = model.isoFirstDay;
      });

      this.logoutService.inGracePeriod
         .pipe(takeUntil(this.destroy$))
         .subscribe(gracePeriod => {
            if(!!this.model) {
               this.model.elasticLicenseExhausted = gracePeriod;
            }
         });
   }

   ngOnDestroy(): void {
      window.removeEventListener("message", this._onMessage, false);

      if(this.routeSubscription) {
         this.routeSubscription.unsubscribe();
         this.routeSubscription = null;
      }

      this.destroy$.next();
      this.destroy$.unsubscribe();
   }

   showGettingStarted(): void {
      if(!this.currentUrl || !this.currentUrl.startsWith("/portal/tab/report") ||
         this.isGettingStartedShown)
      {
         return;
      }

      this.http.get(PORTAL_CHECK_SHOW_GETTING_STARTED_URI).subscribe((result) => {
         if("false" != result) {
            this.isGettingStartedShown = true;
            this.gettingStartedService.start(result == "force");
         }
      });
   }

   refreshCreationPermissions() {
      this.http.get<PortalCreationPermissions>(REFRESH_CREATION_PERMISSION_URI)
         .subscribe((creationPermissions) => {
            if(!!creationPermissions) {
               this.model.composerEnabled = creationPermissions.composerEnabled;
               this.model.dashboardEnabled = creationPermissions.dashboardEnabled;
               this.model.newDatasourceEnabled = creationPermissions.newDatasourceEnabled;
               this.model.newWorksheetEnabled = creationPermissions.newWorksheetEnabled;
               this.model.newViewsheetEnabled = creationPermissions.newViewsheetEnabled;
            }
         });
   }

   updateAccessibility(): void {
      const accessible: boolean = this.model.accessible;

      if(accessible) {
         const body: HTMLElement = this.document.body;
         body.classList.add(this.ACCESSIBILITY_CLASS);
      }
   }

   updateVisualizationMode(): void {
      const body: HTMLElement = this.document.body;
      const modern: boolean = !!this.model.modernVisualization;
      body.classList.toggle(this.VIZ_SHELL_CLASS, modern);
      // the organization's modern switch is off: restores the main branch primary colour and focus ring
      body.classList.toggle("viz-classic", !modern);
      body.classList.remove(...this.VIZ_DENSITY_CLASSES);
      const densityClass = `viz-density-${this.model.vizDensity}`;

      // unconditional, and it no longer reaches any assembly wrapper: assemblies carry their own
      // density per sheet, and this class only feeds the .viz-density-*.viz-shell org chrome rules
      if(this.VIZ_DENSITY_CLASSES.includes(densityClass)) {
         body.classList.add(densityClass);
      }

      body.classList.toggle(this.VIZ_SHELL_DARK_CLASS, modern && !!this.model.darkMode);
   }

   get leftNavTabs(): PortalTab[] {
      return (this.portalTabs || []).filter(t => t.name !== PortalTabs.DATA && !t.custom);
   }

   checkDefaultTab(): void {
      if(this.currentUrl == "/portal" && this.model && !this.model.homeVisible && this.portalTabs) {
         const dashboard = this.portalTabs.find(t => t.name == PortalTabs.DASHBOARD);
         const report = this.portalTabs.find(t => t.name == PortalTabs.REPORT);

         if(report) {
            this.router.navigate(["/portal/" + report.uri]);
         }
         else if(this.model.hasDashboards && dashboard && this.canAccessDashboardTab()) {
            this.router.navigate(["/portal/" + dashboard.uri]);
         }
      }
   }

   logOut(): void {
      this.dashboardTabState.releaseAll();
      this.logoutService.logout();
   }

   profiling(): void {
      this.http.get<void>(PORTAL_PROFILING_URI + !this.model.profiling)
         .subscribe(() => {
            this.model.profiling = !this.model.profiling;
         });
   }

   showPreferences(): void {
      ComponentTool.showDialog(this.modalService, PreferencesDialog,
         () => {
            this.historyBarService.refreshStatus();
         },
         {
            size: "lg",
            backdrop: "static"
         }
      );
   }

   showDocument(): void {
      if(this.model.helpURL) {
         window.open(this.model.helpURL + "#cshid=PortalFunctions");
      }
   }

   getTab(name: string): PortalTab {
      if(this.portalTabs) {
         for(let tab of this.portalTabs) {
            if(tab.name === name) {
               return tab;
            }
         }
      }

      return null;
   }

   getDashboardTabTooltip(): string {
      if(this.getTab(PortalTabs.DASHBOARD) && !this.securityEnabled) {
         return "_#(js:Pinboard requires security to be enabled.)";
      }
      else if(this.getTab(PortalTabs.DASHBOARD)) {
         return "_#(js:Pinboard)";
      }
      else {
         return "";
      }
   }

   canAccessDashboardTab(): boolean {
      return !!this.getTab(PortalTabs.DASHBOARD) && this.securityEnabled;
   }

   showDisabledDashboardTab(): boolean {
      return !!this.getTab(PortalTabs.DASHBOARD) && !this.securityEnabled;
   }

   openDashboardTab(event: MouseEvent): void {
      if(this.canAccessDashboardTab()) {
         return;
      }

      event.preventDefault();
      event.stopPropagation();
   }

   getDataTabTooltip(): string {
      if(this.getTab(PortalTabs.DATA)) {
         return "_#(js:Data)";
      }
      else {
         return "";
      }
   }

   getScheduleTabTooltip(): string {
      if(this.getTab(PortalTabs.SCHEDULE)) {
         return "_#(js:Schedule)";
      }
      else {
         return "";
      }
   }

   isTabSelected(name: string): boolean {
      if(!this.portalTabs || !this.currentUrl) {
         return false;
      }

      if(name === PortalTabs.CUSTOM) {
         return this.currentUrl.indexOf(PortalTabs.CUSTOM) >= 0;
      }
      else {
         for(let tab of this.portalTabs) {
            if(tab.name === name && this.currentUrl.indexOf(tab.uri) >= 0) {
               return true;
            }
         }
      }

      return false;
   }

   shouldShowCreateButton(): boolean {
      return !!this.model && (this.model.reportEnabled || this.hasEnabledCreateAction());
   }

   hasEnabledCreateAction(): boolean {
      return this.canCreateDataSource() || this.canCreateWorksheet() ||
         this.canCreateViewsheet() || this.canLaunchComposer();
   }

   canCreateDataSource(): boolean {
      return !!this.model?.newDatasourceEnabled;
   }

   canCreateWorksheet(): boolean {
      return this.openComposerEnabled && !!this.model?.newWorksheetEnabled;
   }

   canCreateViewsheet(): boolean {
      return this.openComposerEnabled && !!this.model?.dashboardEnabled &&
         !!this.model?.newViewsheetEnabled;
   }

   canLaunchComposer(): boolean {
      return this.openComposerEnabled;
   }

   openComposer(vs: boolean): void {
      if(vs && !this.canCreateViewsheet() || !vs && !this.canCreateWorksheet()) {
         return;
      }

      this.openComposerService.composerOpen.subscribe(open => {
         if(!open) {
            this.http.get<WizardDialogStatusModel>(COMPOSER_WIZARD_STATUS_URI)
               .subscribe((model: WizardDialogStatusModel) => {
                  if(vs) {
                     let vsWizard: boolean = model.viewsheetWizardStatus == null ?
                        true : model.viewsheetWizardStatus == "show";
                     window.open("composer?vsWizard=" + vsWizard, "_blank");
                  }
                  else {
                     let wsWizard: boolean = model.worksheetWizardStatus == null ?
                        true : model.worksheetWizardStatus == "show";
                     window.open("composer?wsWizard=" + wsWizard, "_blank");
                  }
               });
         }
         else {
            // try to open wizard in composer
            const bc = new BroadcastChannel("composer");
            if(vs) {
               bc.postMessage("vsWizard");
            }
            else {
               bc.postMessage("wsWizard");
            }

            ComponentTool.showMessageDialog(this.modalService, "_#(js:Confirm)",
               "_#(js:composer.tabAlreadyOpened)");
         }
      });
   }

   launchComposer(): void {
      if(!this.canLaunchComposer()) {
         return;
      }

      this.openComposerService.composerOpen.subscribe(open => {
         if(!open) {
            window.open("composer", "_blank");
         }
         else {
            // opt-in: a second composer window, e.g. to build a sheet from an old one
            ComponentTool.showMessageDialog(
               this.modalService, "_#(js:Confirm)", "_#(js:composer.tabAlreadyOpenedNew)",
               {"newWindow": "_#(js:Open New Window)", "ok": "_#(js:OK)"})
               .then((choice: string) => {
                  if(choice === "newWindow") {
                     window.open("composer", "_blank");
                  }
               })
               .catch(() => { });
         }
      });
   }

   showListings(): void {
      if(!this.canCreateDataSource()) {
         return;
      }

      let queryParams = {
         path: "/",
         scope: "0"
      };

      let listingPath = "";

      this.router.navigate(["portal/tab/data/datasources/listing", listingPath],
         { queryParams: queryParams });
   }

   handleMessageEvent(event: any): void {
      if(!event.data) {
         return;
      }

      if(event.data.event === "openDialog") {
         if(event.data.dialogName === "preferences") {
            this.showPreferences();
         }
      }
   }
}

export class WizardDialogStatusModel {
   constructor(public viewsheetWizardStatus: string,
      public worksheetWizardStatus: string) {
   }
}
