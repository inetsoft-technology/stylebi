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
import { inject, Injectable } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable } from "rxjs";
import { map } from "rxjs/operators";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { AddFolderRequest } from "../../../portal/data/commands/add-folder-request";
import { CheckDuplicateRequest } from "../../../portal/data/commands/check-duplicate-request";
import { CheckDuplicateResponse } from "../../../portal/data/commands/check-duplicate-response";
import { CheckMoveDuplicateRequest } from "../../../portal/data/commands/check-move-duplicate-request";
import { SearchCommand } from "../../../portal/data/commands/search-command";
import { SelectedDataSourcesRequest } from "../../../portal/data/commands/selected-datasources-request";
import {
   DataSourceBrowserModel
} from "../../../portal/data/data-datasource-browser/data-source-browser-model";
import {
   DatasourceBrowserService
} from "../../../portal/data/data-datasource-browser/datasource-browser.service";
import { DataSourceConnectionStatusRequest } from "../../../portal/data/model/data-source-connection-status-request";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DataSourceStatus } from "../../../portal/data/model/data-source-status";
import {
   SearchDataSourceResultsModel
} from "../../../portal/data/model/search-data-source-results-model";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { ExpandStringDirective } from "../../../widget/expand-string/expand-string.directive";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DataModelEntry, DatasourceModelsService } from "../../services/datasource-models.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { editorKindOf, isFolderInfo, parentPath } from "./datasources-manager.logic";
import { DataSourceCapabilities, RootPageListing, RootPageStrategy } from "./root-page-strategy";

const BROWSER_URI = "../api/data/datasources/browser";
const SEARCH_URI = "../api/data/search/dataSources";
const STATUSES_URI = "../api/data/datasources/statuses";
const REFRESH_URI = "../api/data/datasources/refresh/";
const FOLDER_ADD_URI = "../api/data/datasources/browser/folder/add";
const FOLDER_DUPLICATE_URI = "../api/data/datasources/browser/folder/checkDuplicate";
const MOVE_URI = "../api/data/datasources/move";
const CHECK_DEPENDENCIES_URI = "../api/data/datasources/checkOuterDependencies";
const DELETE_URI = "../api/data/datasources/deleteDataSources";

/**
 * The data source strategy of the root page: the model and browser calls, the data source
 * editors, new folder, rename, move and delete of data sources and folders, and the change
 * notice to the sidebar tree. Provided by the page, so it shares the page's
 * DatasourceBrowserService.
 */
@Injectable()
export class DataSourceStrategy implements RootPageStrategy<DataSourceInfo>, DataSourceCapabilities {
   private readonly http = inject(HttpClient);
   private readonly modal = inject(NgbModal);
   private readonly service = inject(DatasourcesManagerService);
   private readonly editors = inject(DatasourceEditorService);
   private readonly browserService = inject(DatasourceBrowserService);
   private readonly modelsService = inject(DatasourceModelsService);

   readonly editorSaved = this.editors.editorSaved;

   browse(path: string): Observable<RootPageListing<DataSourceInfo>> {
      let params = new HttpParams().set("modelCounts", "true");

      if(path) {
         params = params.set("path", path);
      }

      return this.http.get<DataSourceBrowserModel>(BROWSER_URI, { params }).pipe(map(model => ({
         list: model.dataSourceList || [],
         chain: model.currentFolder || [],
         root: !!model.root,
         canCreate: !!model.newDatasourceEnabled,
         vpmAvailable: !!model.newVpmEnabled
      })));
   }

   search(query: string, path: string): Observable<DataSourceInfo[]> {
      return this.http.post<SearchDataSourceResultsModel>(SEARCH_URI,
         new SearchCommand(query, path || "/", 0),
         { params: new HttpParams().set("modelCounts", "true") })
         .pipe(map(result => result.dataSourceInfos || []));
   }

   statuses(paths: string[], live: boolean): Observable<DataSourceStatus[]> {
      const request: DataSourceConnectionStatusRequest = {
         paths, updateStatus: live, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
      };
      return this.http.post<DataSourceStatus[]>(STATUSES_URI, request);
   }

   listChildren(key: string, vpmAvailable: boolean): Observable<DataModelEntry[]> {
      return this.modelsService.list(key, vpmAvailable);
   }

   refreshMetadata(path: string): Observable<any> {
      return this.http.get(REFRESH_URI + Tool.encodeURIComponentExceptSlash(path));
   }

   newFolder(parentFolder: string, notify: (message: string) => void, done: () => void): void {
      const dialog = ComponentTool.showDialog(this.modal, InputNameDialog, (result: string) => {
         this.http.post(FOLDER_ADD_URI, new AddFolderRequest(result.trim(), parentFolder, null))
            .subscribe({
               next: () => {
                  notify("_#(js:data.datasets.addFolderSuccess)");
                  done();
               },
               error: () => notify("_#(js:data.datasets.addFolderError)")
            });
      });

      dialog.title = "_#(js:New Folder)";
      dialog.label = "_#(js:Folder Name)";
      dialog.helpLinkKey = "DataSourceNewFolder";
      dialog.validators = [FormValidators.required, FormValidators.isValidDataSourceFolderName];
      dialog.validatorMessages = [
         { validatorName: "required", message: "_#(js:data.datasets.folderNameRequired)" },
         { validatorName: "containsSpecialCharsForName",
           message: "_#(js:data.datasets.folderNameInvalid)" },
         { validatorName: "isDefaultCubesName",
           message: ExpandStringDirective.expandString("_#(js:common.cube.defaulecubesname)", ["Cubes"]) }
      ];
      dialog.hasDuplicateCheck = (value: string) => this.http
         .post<CheckDuplicateResponse>(FOLDER_DUPLICATE_URI, <CheckDuplicateRequest> {
            path: parentFolder, newName: value, type: AssetType.DATA_SOURCE_FOLDER, scope: null
         })
         .pipe(map(response => response.duplicate));
   }

   renameFolder(info: DataSourceInfo, done: () => void): void {
      this.browserService.renameDataSourceFolder(info, parentPath(info.path), done);
   }

   move(infos: DataSourceInfo[], currentPath: string, done: () => void,
        fail: (error: any) => void): void
   {
      if(infos.length === 1) {
         this.browserService.moveDataSource(infos[0], currentPath, done, fail);
      }
      else {
         this.browserService.moveSelected(infos, currentPath, done, fail);
      }
   }

   moveInto(infos: DataSourceInfo[], target: string, done: () => void): void {
      const request: CheckMoveDuplicateRequest = { items: infos };

      if(target && target !== "/") {
         request.path = target;
      }

      const confirmMove = () => ComponentTool.showConfirmDialog(this.modal, "_#(js:Confirm)",
         "_#(js:em.reports.drag.confirm)").then(btn => {
            if(btn === "ok") {
               this.browserService.moveDataSourcesToFolder(infos, target, done);
            }
         });

      this.http.post<CheckDuplicateResponse>(MOVE_URI + "/checkDuplicate", request).subscribe({
         next: res => {
            if(res.duplicate) {
               ComponentTool.showMessageDialog(this.modal, "_#(js:Error)", "_#(js:common.duplicateName)");
            }
            else {
               confirmMove();
            }
         },
         error: () => confirmMove()
      });
   }

   delete(items: DataSourceInfo[], after: (success: boolean, message: string) => void): void {
      const afterDelete = (type: string, message: string) => after(type === "success", message);

      if(items.length === 1) {
         if(isFolderInfo(items[0])) {
            this.browserService.deleteDataSourceFolder(items[0], afterDelete);
         }
         else {
            this.browserService.deleteDataSourceByInfo(items[0], afterDelete);
         }

         return;
      }

      const request = items.reduce<SelectedDataSourcesRequest>((acc, info) => {
         const item = { name: info.name, path: info.path };

         if(isFolderInfo(info)) {
            acc.folders.push(item);
         }
         else {
            acc.dataSources.push(item);
         }

         return acc;
      }, { dataSources: [], folders: [] });

      const doDelete = () => this.http.post(DELETE_URI, request).subscribe({
         next: () => after(true, null),
         error: () => after(false, "_#(js:data.datasources.deleteDataSourceError)")
      });

      this.http.post(CHECK_DEPENDENCIES_URI + "/selected", request).subscribe((result: any) => {
         if(result) {
            ComponentTool.showConfirmDialog(this.modal, "_#(js:Confirm)",
               "_#(js:data.datasets.deleteItemsDependencyError)\n" + result.body,
               { yes: "_#(js:Yes)", no: "_#(js:No)" })
               .then(btn => btn === "yes" && doDelete());
         }
         else {
            ComponentTool.showConfirmDialog(this.modal, "_#(js:Delete)",
               "_#(js:data.datasets.confirmDeleteItems)")
               .then(btn => btn === "ok" && doDelete());
         }
      });
   }

   notifyChanged(): void {
      this.service.notifyChanged();
   }

   openEditor(info: DataSourceInfo, parent: string): void {
      this.editors.open({ kind: editorKindOf(info), path: info.path, parentPath: parent });
   }

   openListing(parent: string): void {
      this.editors.open({ kind: "listing", parentPath: parent });
   }

   openModel(entry: DataModelEntry): void {
      this.editors.openModel(entry);
   }

   newDataModel(database: string): void {
      this.editors.newDataModel(database);
   }

   openModelBrowser(database: string): void {
      this.editors.open({ kind: "modelBrowser", database });
   }

   openVpmBrowser(database: string): void {
      this.editors.open({ kind: "vpmBrowser", database });
   }

   newLogicalModel(entry: DataModelEntry): void {
      this.editors.newLogicalModel(entry);
   }

   createExtended(entry: DataModelEntry): void {
      this.editors.createExtended(entry);
   }

   renameModel(entry: DataModelEntry, done: (newName?: string) => void): void {
      this.editors.renameModel(entry, done);
   }

   deleteModel(entry: DataModelEntry, done: () => void): void {
      this.editors.deleteModel(entry, done);
   }

   newQuery(info: DataSourceInfo): void {
      const type = info.type?.name;
      this.service.requestNewQuery(
         { path: info.path, database: type === "DATABASE", typeLabel: info.type.label });
   }
}
