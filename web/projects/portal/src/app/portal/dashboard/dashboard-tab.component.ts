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
import { Component, inject, OnDestroy, OnInit } from "@angular/core";
import { ActivatedRoute, NavigationExtras, Router, RouterOutlet } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, Subscription } from "rxjs";
import { tap } from "rxjs/operators";
import {
   AiAssistantService,
   ContextType
} from "../../../../../shared/ai-assistant/ai-assistant.service";
import { DashboardModel } from "../../common/data/dashboard-model";
import { AssetLoadingService } from "../../common/services/asset-loading.service";
import { DashboardTabStateService } from "../../common/viewsheet-client/dashboard-tab-state.service";
import { GuiTool } from "../../common/util/gui-tool";
import { Tool } from "../../../../../shared/util/tool";
import { ModelService } from "../../widget/services/model.service";
import { ArrangeDashboardDialog } from "../dialog/arrange-dashboard-dialog.component";
import { EditDashboardDialog } from "../dialog/edit-dashboard-dialog.component";
import { CurrentRouteService } from "../services/current-route.service";
import { DashboardTabModel } from "./dashboard-tab-model";
import { DashboardService } from "./dashboard.service";
import { HideNavService } from "../services/hide-nav.service";
import { ComponentTool } from "../../common/util/component-tool";
import { DefaultFocusDirective } from "../../widget/directive/default-focus.directive";
import { FixedDropdownDirective } from "../../widget/fixed-dropdown/fixed-dropdown.directive";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { MenuKeyboardDirective } from "../../widget/directive/menu-keyboard.directive";
import { ResponsiveTabsComponent } from "../../widget/responsive-tabs/responsive-tabs.component";


const DASHBOARD_TAB_MODEL_URI: string = "../api/portal/dashboard-tab-model";
const DELETE_DASHBOARD_URI: string = "../api/portal/dashboard/deleteDashboard/";

@Component({
    templateUrl: "dashboard-tab.component.html",
    styleUrls: ["../portal-tab.component.scss", "dashboard-tab.component.scss"],
    providers: [DashboardService],
    imports: [ResponsiveTabsComponent, EnterClickDirective, FixedDropdownDirective, DefaultFocusDirective,
              RouterOutlet, MenuKeyboardDirective]
})
export class DashboardTabComponent implements OnInit, OnDestroy {
   model: DashboardTabModel;
   selectedDashboard: DashboardModel;
   selectedDashboardIndex: number = -1;
   selectedDashboardName: string;
   mobile: boolean;

   // Bug #84830: modern look keyboard reach (the gear is a Tab stop); Classic keeps tabindex -1
   get modern(): boolean {
      return GuiTool.isVizShell();
   }
   private subscriptions = new Subscription();
   private readonly dashboardTabState = inject(DashboardTabStateService);

   constructor(private modalService: NgbModal,
               private modelService: ModelService,
               private router: Router,
               route: ActivatedRoute,
               private http: HttpClient,
               private hideNavService: HideNavService,
               private dashboardService: DashboardService,
               currentRouteService: CurrentRouteService,
               private assetLoadingService: AssetLoadingService,
               private aiAssistantService: AiAssistantService)
   {
      this.aiAssistantService.setContextTypeFieldValue(ContextType.DASHBOARD_PORTAL);

      this.subscriptions.add(dashboardService.newDashboard.subscribe(
         () => this.newDashboard()
      ));

      this.subscriptions.add(currentRouteService.dashboard.subscribe(
         (dashboardName) => {
            this.selectedDashboardName = dashboardName;

            if(!!dashboardName && dashboardName.indexOf(";hasBaseEntry=") != -1) {
               this.selectedDashboardName =
                  dashboardName.substring(0, dashboardName.indexOf(";hasBaseEntry="));
            }

            this.updateSelectedDashboard();
         }
      ));

      this.subscriptions.add(route.data.subscribe(
         (data) => {
            this.model = data.dashboardTabModel;
            this.dashboardService.dashboardTabModelChanged.emit(this.model);
            this.updateSelectedDashboard();
         }
      ));
   }

   private updateSelectedDashboard() {
      if(this.model && !!this.selectedDashboardName) {
         this.selectedDashboardIndex = this.model.dashboards.findIndex(
            (db) => db.name === this.selectedDashboardName);

         if(this.selectedDashboardIndex < 0) {
            this.selectedDashboardIndex = this.model.dashboards.findIndex(
               (db) => db.identifier === this.selectedDashboardName);
            this.selectedDashboardName = this.selectedDashboardIndex < 0 ?
               null : this.model.dashboards[this.selectedDashboardIndex].name;
         }

         this.selectedDashboard = this.selectedDashboardIndex < 0 ?
            null : this.model.dashboards[this.selectedDashboardIndex];
      }
   }

   ngOnInit() {
      this.mobile = GuiTool.isMobileDevice();

      if(this.model && this.model.dashboards.length > 0) {
         const selectionIndex =
            this.model.dashboards.findIndex((db) => db.name === this.selectedDashboardName);

         if(selectionIndex >= 0) {
            this.selectedDashboardIndex = selectionIndex;
            this.selectedDashboard = Tool.clone(this.model.dashboards[selectionIndex]);
         }
      }
      else {
         this.router.navigate(["/portal/tab/dashboard"]);
      }
   }

   ngOnDestroy(): void {
      this.subscriptions.unsubscribe();
   }

   selectTab(index: number): void {
      const reload = this.selectedDashboard != null &&
         this.selectedDashboard.name == this.model.dashboards[index].name;
      const confirm = reload && this.assetLoadingService.isLoading(this.selectedDashboard.name);
      this.selectDashboard(this.model.dashboards[index], reload, confirm);
   }

   selectDashboard(dashboard: DashboardModel, reloading: boolean = false, confirm: boolean = false) {
      this.selectedDashboard = Tool.clone(dashboard);
      this.openDashboard(dashboard, reloading, confirm);
   }

   private openDashboard(dashboard: DashboardModel, reloading: boolean, confirm: boolean = false) {
      const hideNavExtra: NavigationExtras = {
         queryParams: this.hideNavService.appendParameter({})
      };

      if(reloading) {
         if(confirm) {
            ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)",
               "_#(js:repository.tree.confirmReloadEntry)")
               .then((buttonClicked) => {
                  if(buttonClicked === "ok") {
                     this.reloadDashboard(dashboard, hideNavExtra);
                  }
               });
         }
         else {
            this.reloadDashboard(dashboard, hideNavExtra);
         }
      }
       else {
         this.router.navigate([`/portal/tab/dashboard/vs/dashboard/${dashboard.name}`], hideNavExtra);
       }
   }

   private reloadDashboard(dashboard: DashboardModel, hideNavExtra: NavigationExtras) {
      const tempExtras: NavigationExtras = {
         queryParams: this.hideNavService.appendParameter({notLoadDashboard: "true"})
      };

      this.router.navigate([`/portal/tab/dashboard`], tempExtras).then(
         () => this.router.navigate([`/portal/tab/dashboard/vs/dashboard/${dashboard.name}`], hideNavExtra)
      );
   }

   private updateModel(): Observable<DashboardTabModel> {
      return this.modelService.getModel<DashboardTabModel>(DASHBOARD_TAB_MODEL_URI).pipe(
         tap((model) => {
            this.model = model;
            this.dashboardService.dashboardTabModelChanged.emit(model);
         })
      );
   }

   newDashboard() {
      this.editDashboard(null);
   }

   editDashboard(dashboard: DashboardModel) {
      if(dashboard && this.editDeleteDashboardDisabled()) {
         return;
      }

      const dialog = ComponentTool.showDialog(this.modalService, EditDashboardDialog, (result: DashboardModel) => {
            // the dashboard definition may have changed, a kept runtime would be stale
            this.dashboardTabState.release(result.name);
            this.updateModel().subscribe((model) => {
               if(model.dashboards.length > 0) {
                  // several pins may point to the same dashboard, so the name decides first;
                  // identifier and path are only a fallback
                  let dashboardIndex = model.dashboards.findIndex((db) => db.name === result.name);

                  if(dashboardIndex < 0) {
                     dashboardIndex = model.dashboards.findIndex((db) =>
                        (!!result.identifier && db.identifier === result.identifier) ||
                        (!!result.path && db.path === result.path)
                     );
                  }


                  if(dashboardIndex >= 0) {
                     this.selectedDashboardIndex = dashboardIndex;
                     this.selectDashboard(model.dashboards[dashboardIndex], true);
                  }
                  else {
                     this.selectedDashboardIndex = model.dashboards.length - 1;
                     this.selectDashboard(model.dashboards[this.selectedDashboardIndex], true);
                  }
               }
            });
         }, { size: "lg", backdrop: "static" });
      dialog.dashboard = Tool.clone(dashboard);
      dialog.composerEnabled = this.model.composerEnabled;
   }

   deleteDashboard() {
      if(this.editDeleteDashboardDisabled()) {
         return;
      }

      // name the pin: "this Pin" does not say which one is about to go
      const msg = Tool.formatCatalogString("_#(js:viewer.dashboard.confirmUnpin)",
         [this.selectedDashboard.label || this.selectedDashboard.name]);
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", msg).then(
         (result: string) => {
            if(result === "ok") {
               const deletedName = this.selectedDashboard.name;
               this.http.delete(DELETE_DASHBOARD_URI + deletedName)
                  .subscribe(
                     (success) => {
                        if(success) {
                           this.dashboardTabState.release(deletedName);
                           this.updateModel().subscribe((model) => {
                              if(model.dashboards && model.dashboards.length > 0) {
                                 this.selectedDashboardIndex = 0;
                                 this.selectDashboard(model.dashboards[0]);
                              }
                              else {
                                 this.selectedDashboardIndex = -1;
                                 this.selectedDashboard = null;
                                 this.router.navigate(["/portal/tab/dashboard"]);
                              }
                           });
                        }
                        else {
                           ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                              "_#(js:viewer.dashboardDeleteError)");
                        }
                     },
                     (err) => {
                        ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                           "_#(js:common.noPermission)");
                     }
                  );
            }
         });
   }

   /** Why Edit and Delete are disabled for a global pin; null when no reason has to be given. */
   get readOnlyPinTooltip(): string {
      return this.model?.editable && this.selectedDashboard?.type === "g" ?
         "_#(js:viewer.dashboard.globalReadOnly)" : null;
   }

   editDeleteDashboardDisabled(): boolean {
      return !this.model.editable || !this.selectedDashboard || this.selectedDashboard.type === "g";
   }

   openArrangeDashboardDialog(): void {
      ComponentTool.showDialog(this.modalService, ArrangeDashboardDialog, (result) => {
         this.updateModel().subscribe((model) => {
            if(model.dashboards.length > 0) {
               if(this.selectedDashboard) {
                  this.selectedDashboardIndex = model.dashboards.findIndex(
                     (db) => db.name === this.selectedDashboard.name);

                  if(this.selectedDashboardIndex >= 0) {
                     return;
                  }
               }

               this.selectedDashboardIndex = 0;
               this.selectDashboard(model.dashboards[0]);
            }
            else {
               this.selectedDashboardIndex = -1;
               this.selectedDashboard = null;
               this.router.navigate(["/portal/tab/dashboard"]);
            }
         });
      }, { size: "lg", backdrop: "static" });
   }

   getDashboardLabel(dashboard: DashboardModel): string {
      return dashboard.label;
   }
}
