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
import { Component, OnDestroy, OnInit } from "@angular/core";
import { Title } from "@angular/platform-browser";
import { ActivatedRoute, Router } from "@angular/router";
import { NgbDatepickerConfig, NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { PortalModel } from "../portal/portal-model";
import { AiAssistantPanelComponent } from "../../../../shared/ai-assistant/ai-assistant-panel.component";
import { DownloadTargetComponent } from "../../../../shared/download/download-target.component";
import { FirstDayOfWeekService } from "../common/services/first-day-of-week.service";
import { ComponentTool } from "../common/util/component-tool";
import { GuiTool } from "../common/util/gui-tool";
import { SetPrincipalCommand } from "../vsobjects/command/set-principal-command";
import { DragService } from "../widget/services/drag.service";
import { ComposerMainComponent } from "./gui/composer-main.component";
import { ResizeHandlerService } from "./gui/resize-handler.service";
import { ComposerRecentService } from "./gui/composer-recent.service";
import { ChartPaletteService } from "../widget/color-picker/chart-palette.service";
import { WizService } from "./gui/wiz/services/wiz.service";
import { WizAvailabilityService } from "./gui/wiz/services/wiz-availability.service";

const PORTAL_MODEL_URI: string = "../api/portal/get-portal-model";

@Component({
    imports: [AiAssistantPanelComponent, ComposerMainComponent, DownloadTargetComponent],
    selector: "composer-app",
    templateUrl: "app.component.html"
})
export class ComposerAppComponent implements OnInit, OnDestroy {
   // Org-level shell state only. Assembly chrome keys off "viz-modern" on the
   // assembly's own wrapper, not on this body class.
   private readonly VIZ_SHELL_CLASS: string = "viz-shell";
   private readonly VIZ_DENSITY_CLASSES: string[] =
      ["viz-density-comfortable", "viz-density-compact", "viz-density-dense"];
   private readonly VIZ_SHELL_DARK_CLASS: string = "viz-shell-dark";
   initialSheet: string;
   baseWS: string;
   runtimeId: string;
   deployed: boolean = false;
   wsWizard: boolean;
   vsWizard: boolean;
   styleWizard: boolean;
   scriptWizard: boolean;
   baseDataSource: string; // ws wizard base datasource
   baseDataSourceType: number; // ws wizard base datasource type
   closeOnComplete: boolean;
   // Bug #84912: the Portal home target, shown as the Home button of the compact band
   homeLink: string = "..";
   homeVisible: boolean = false;
   customLogo: boolean = false;
   account: PortalModel;
   saveToFolderId: string;
   principal: SetPrincipalCommand;

   constructor(private dragService: DragService,
               route: ActivatedRoute,
               private router: Router,
               private resizeHandlerService: ResizeHandlerService,
               private ngbDatepickerConfig: NgbDatepickerConfig,
               private titleService: Title,
               private modalService: NgbModal,
               private firstDayOfWeekService: FirstDayOfWeekService,
               private composerRecentService: ComposerRecentService,
               private http: HttpClient,
               private wizService: WizService,
               private wizAvailability: WizAvailabilityService,
               chartPaletteService: ChartPaletteService)
   {
      chartPaletteService.ensureLoaded(); // warm the chart-series palette before any picker opens
      titleService.setTitle("_#(js:Visual Composer)");
      // Need to set a default min and max date otherwise the range is only 20 years.
      ngbDatepickerConfig.minDate = {year: 1900, month: 1, day: 1};
      ngbDatepickerConfig.maxDate = {year: 2099, month: 12, day: 31};

      route.data.subscribe(
         (data) => {
            this.principal = data.setPrincipalCommand;
            this.composerRecentService.currentUser = this.principal?.principal;
         }
      );
   }

   ngOnInit() {
      if(document.body.className.indexOf("app-loaded") == -1) {
         document.body.className += " app-loaded";
         const splash = document.querySelector<HTMLElement>(".loading-splash");
         splash?.addEventListener("transitionend", () => splash.style.display = "none", { once: true });
      }

      this.dragService.initListeners(document);
      this.resizeHandlerService.initListeners();
      const searchParams = GuiTool.getQueryParameters();
      const vsId = searchParams.has("vsId") ? searchParams.get("vsId")[0] : null;
      const wsId = searchParams.has("wsId") ? searchParams.get("wsId")[0] : null;
      this.initialSheet = vsId || wsId;
      this.baseWS = searchParams.has("baseWS") ? searchParams.get("baseWS")[0] : null;
      this.wsWizard =
         searchParams.has("wsWizard") && searchParams.get("wsWizard")[0] === "true";
      this.baseDataSource =
         searchParams.has("baseDataSource") ? searchParams.get("baseDataSource")[0] : null;
      this.baseDataSourceType =
         searchParams.has("baseDataSourceType") ? +searchParams.get("baseDataSourceType")[0] : -1;
      this.vsWizard =
         searchParams.has("vsWizard") && searchParams.get("vsWizard")[0] === "true";
      this.styleWizard =
         searchParams.has("styleWizard") && searchParams.get("styleWizard")[0] === "true";
      this.scriptWizard =
         searchParams.has("scriptWizard") && searchParams.get("scriptWizard")[0] === "true";
      this.closeOnComplete =
         searchParams.has("closeOnComplete") &&
         searchParams.get("closeOnComplete")[0] === "true";
      this.saveToFolderId =
         searchParams.has("folder") ? searchParams.get("folder")[0] : null;
      this.runtimeId =
         searchParams.has("runtimeId") ? searchParams.get("runtimeId")[0] : null;
      this.deployed =
         searchParams.has("deployed") && searchParams.get("deployed")[0] === "true";
      const wizComposer =
         searchParams.has("wizComposer") && searchParams.get("wizComposer")[0] === "true";

      // only a server with the wiz service serves the wiz Composer (wiz migration D34); the
      // principal resolved before this component said whether it has one
      if(wizComposer && this.wizAvailability.available) {
         this.wizService.wizComposer = wizComposer;
         const wizVizIdsKey = searchParams.has("wizVizIdsKey") ? searchParams.get("wizVizIdsKey")[0] : null;

         if(wizVizIdsKey) {
            const raw = localStorage.getItem(wizVizIdsKey);
            localStorage.removeItem(wizVizIdsKey);

            if(raw) {
               try {
                  this.wizService.wizVizIds = JSON.parse(raw);
               }
               catch(e) {
                  this.wizService.wizVizIds = [];
               }
            }
            else {
               this.wizService.wizVizIds = [];
            }
         }
      }

      this.firstDayOfWeekService.getFirstDay().subscribe((model) => {
         this.ngbDatepickerConfig.firstDayOfWeek = model.isoFirstDay;
      });

      this.http.get<PortalModel>(PORTAL_MODEL_URI)
         .subscribe((model) => this.updateVisualizationMode(model));
   }

   ngOnDestroy() {
      this.dragService.removeListeners(document);
      this.resizeHandlerService.removeListeners();
   }

   private updateVisualizationMode(model: PortalModel): void {
      this.homeLink = model.homeLink || "..";
      // a window opened to finish one task (closeOnComplete) has no landing page to go back to
      this.homeVisible = !!model.homeVisible && !this.closeOnComplete;
      this.customLogo = !!model.customLogo;
      this.account = model;
      const body: HTMLElement = document.body;
      const modern: boolean = !!model.modernVisualization;
      body.classList.toggle(this.VIZ_SHELL_CLASS, modern);
      // the organization's modern switch is off: restores the main branch primary colour and focus ring
      body.classList.toggle("viz-classic", !modern);
      body.classList.remove(...this.VIZ_DENSITY_CLASSES);
      const densityClass = `viz-density-${model.vizDensity}`;

      // unconditional: see the portal shell's comment
      if(this.VIZ_DENSITY_CLASSES.includes(densityClass)) {
         body.classList.add(densityClass);
      }

      body.classList.toggle(this.VIZ_SHELL_DARK_CLASS, modern && !!model.darkMode);
   }

   downloadStarted(url: string): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Info)", "_#(js:common.downloadStart)");
   }

   /**
    * Notify outside listeners that composer was closed.
    */
   close(identifier: string): void {
      if(identifier == null) {
         window.close();
      }
      else {
         // embed host origin can't be known; only the close event and new asset id are sent.
         // nosemgrep: javascript.browser.security.wildcard-postmessage-configuration.wildcard-postmessage-configuration
         window.parent.window.postMessage({"composerClose": true, "created": identifier}, "*");
      }
   }
}
