/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import { HttpClient, HttpParams } from "@angular/common/http";
import { Component, inject, OnDestroy, OnInit } from "@angular/core";
import { ParamMap } from "@angular/router";
import { catchError, map, Observable, of, Subscription, switchMap } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { AssetDescriptionComponent } from "../../../portal/data/data-datasource-browser/asset-description/asset-description.component";
import { DatasourceEditorHost } from "../../../portal/data/data-datasource-browser/datasource-editor-host";
import { PortalDataBrowserModel } from "../../../portal/data/data-folder-browser/portal-data-browser-model";
import { AssetItem } from "../../../portal/data/model/datasources/database/asset-item";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourceModelsService } from "../../services/datasource-models.service";
import { ComposerDatasourceEditorHost } from "./composer-datasource-editor-host";
import { DashboardInfo, DashboardInfoComponent } from "./dashboard-info.component";
import { TableInfo, TableInfoComponent } from "./table-info.component";

const BROWSER_URI = "../api/portal/data/browser";
const DASHBOARD_URI = "../api/portal/data/dashboard/description";

/**
 * The one shared Info tab of the Composer workspace: the Portal's asset description page of the
 * worksheet, data model or dashboard, or the preview of the database table, that was last clicked in the
 * asset tree. Read only; clicking another
 * item changes what it shows, it never opens a second tab.
 */
@Component({
   selector: "asset-info-tab",
   template: `
      @if(table) {
         <table-info [table]="table" (onClose)="close()"></table-info>
      }
      @else if(dashboard) {
         <dashboard-info [dashboard]="dashboard" (onClose)="close()"></dashboard-info>
      }
      @else if(item) {
         <asset-description [selectedFile]="item" [isWorksheet]="worksheet"
                            (onClose)="close()"></asset-description>
      }`,
   styles: [":host { display: block; height: 100%; overflow: auto; }"],
   imports: [AssetDescriptionComponent, DashboardInfoComponent, TableInfoComponent],
   standalone: true
})
export class AssetInfoTabComponent implements OnInit, OnDestroy {
   private readonly host = inject(DatasourceEditorHost);
   private readonly http = inject(HttpClient);
   private readonly models = inject(DatasourceModelsService);
   private readonly editors = inject(DatasourceEditorService);
   private subscription: Subscription;
   item: AssetItem = null;
   worksheet = true;
   table: TableInfo = null;
   dashboard: DashboardInfo = null;

   ngOnInit(): void {
      this.subscription = this.host.paramMap.pipe(
         switchMap(params => {
            if(params.get("assetType") === "physicalTable") {
               const table: TableInfo = {
                  name: Tool.byteDecode(params.get("name") ?? ""),
                  dataSource: Tool.byteDecode(params.get("database") ?? ""),
                  entry: JSON.parse(Tool.byteDecode(params.get("entry")))
               };

               return of({ item: null, worksheet: false, table, dashboard: <DashboardInfo> null });
            }

            if(params.get("assetType") === "dashboard") {
               return this.loadDashboard(params).pipe(map(dashboard =>
                  ({ item: null, worksheet: false, table: <TableInfo> null, dashboard })));
            }

            const worksheet = params.get("assetType") !== "logicalModel";
            return this.load(params).pipe(map(item =>
               ({ item, worksheet, table: <TableInfo> null, dashboard: <DashboardInfo> null })));
         })
      ).subscribe(shown => {
         // the kind flag changes together with the item it describes
         this.worksheet = shown.worksheet;
         this.item = shown.item;
         this.table = shown.table;
         this.dashboard = shown.dashboard;
      });
   }

   ngOnDestroy(): void {
      this.subscription?.unsubscribe();
   }

   close(): void {
      if(this.host instanceof ComposerDatasourceEditorHost) {
         this.editors.closeTab(this.host.asset);
      }
   }

   private loadDashboard(params: ParamMap): Observable<DashboardInfo> {
      const path = Tool.byteDecode(params.get("path") ?? "");
      const name = Tool.byteDecode(params.get("name") ?? "");
      const query = new HttpParams().set("path", path).set("scope", params.get("scope"));

      return this.http.get<DashboardInfo>(DASHBOARD_URI, { params: query }).pipe(
         map(data => ({ ...data, name, path })),
         catchError(() => of(<DashboardInfo> { name, path })));
   }

   private load(params: ParamMap): Observable<AssetItem> {
      const path = Tool.byteDecode(params.get("path") ?? "");
      const name = Tool.byteDecode(params.get("name") ?? "");

      if(params.get("assetType") === "logicalModel") {
         const database = Tool.byteDecode(params.get("database") ?? "");
         return this.models.list(database, false).pipe(
            map(entries => {
               const entry = entries.find(e => e.kind === "logicalModel" && e.name === name);
               return <any> {
                  type: "logical_model", id: path, path, name, urlPath: path,
                  description: entry?.description ?? "", createdBy: entry?.createdBy ?? "",
                  createdDate: entry?.createdDate, createdDateLabel: entry?.createdDateLabel ?? "",
                  editable: !!entry?.editable, deletable: false,
                  physicalModel: entry?.physicalView ?? Tool.byteDecode(params.get("physicalView") ?? "")
               };
            }),
            catchError(() => of(this.minimal(path, name, null))));
      }

      const scope = params.get("scope") === "" ? null : Number(params.get("scope"));
      const index = path.lastIndexOf("/");
      const folder = index < 0 ? "" : path.substring(0, index);
      const uri = BROWSER_URI + (folder ? "/" + Tool.encodeURIComponentExceptSlash(folder) : "");
      const query = scope == null ? new HttpParams() : new HttpParams().set("scope", "" + scope);

      return this.http.get<PortalDataBrowserModel>(uri, { params: query }).pipe(
         map(data => <AssetItem> <any> (data?.files || []).find(f => f.path === path) ??
            this.minimal(path, name, scope)),
         catchError(() => of(this.minimal(path, name, scope))));
   }

   /** What can be shown when the metadata could not be read. */
   private minimal(path: string, name: string, scope: number): AssetItem {
      return {
         type: "worksheet", id: path, path, scope, urlPath: path,
         name: name || path.substring(path.lastIndexOf("/") + 1), createdBy: "", description: "",
         createdDate: null, editable: false, deletable: false, createdDateLabel: ""
      };
   }
}
