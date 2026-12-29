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
import { AssetEntry } from "../../../../../shared/data/asset-entry";
import { HttpClient, HttpParams } from "@angular/common/http";
import {
   createEnvironmentInjector, EnvironmentInjector, inject, Injectable, Injector
} from "@angular/core";
import { ValidatorFn, Validators } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { convertToParamMap, NavigationExtras, ParamMap } from "@angular/router";
import { Observable, of, Subject } from "rxjs";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { ComponentTool } from "../../common/util/component-tool";
import { ExpandStringDirective } from "../../widget/expand-string/expand-string.directive";
import {
   InputNameDescDialog, NameDescResult
} from "../../portal/data/input-name-desc-dialog/input-name-desc-dialog.component";
import { RenameModelEvent } from "../../portal/data/model/datasources/database/events/rename-model-event";
import { DataModelEntry, modelEditorOptions } from "./datasource-models.service";
import { checkDatasourceEditorAccess } from "./datasource-editor-access";
import { DatasourceEditorHost } from "../../portal/data/data-datasource-browser/datasource-editor-host";
import {
   DataModelBrowserService
} from "../../portal/data/data-datasource-browser/datasources-database/database-data-model-browser/data-model-browser.service";
import { DatasourceEditorAsset } from "../data/datasource-editor-asset";
import {
   buildDatasourceEditorRequest, DatasourceEditorOptions, DatasourceEditorRequest,
   DatasourceModelChange, parseDatasourceEditorNavigation
} from "../data/datasource-editor-request";

/** A data source or model change made in a hosted editor. */
export interface DatasourceEditorSaved {
   kind: string;
   key: string | null;
   database?: string;
}

/** The host for the dialogs of a create flow that has no editor tab yet. */
class LauncherHost extends DatasourceEditorHost {
   constructor(private service: DatasourceEditorService) {
      super();
   }

   get paramMap(): Observable<ParamMap> {
      return of(convertToParamMap({}));
   }

   get queryParamMap(): Observable<ParamMap> {
      return of(convertToParamMap({}));
   }

   get inTab(): boolean {
      return true;
   }

   async navigate(commands: any[], extras?: NavigationExtras): Promise<boolean> {
      const target = parseDatasourceEditorNavigation(commands, extras?.queryParams);

      if(target?.type === "open") {
         this.service.openRequest(target.request);
         return true;
      }

      return false;
   }
}

/**
 * The hosting API for data source editors in Composer. The Data Sources manager calls
 * {@link open} from New data source and Edit; Composer shows the editor as a workspace tab.
 * Nothing here changes the browser address.
 */
@Injectable({
   providedIn: "root"
})
export class DatasourceEditorService {
   private readonly environment = inject(EnvironmentInjector);
   private readonly injector = inject(Injector);
   private readonly openSubject = new Subject<DatasourceEditorRequest>();
   private readonly closeSubject = new Subject<DatasourceEditorAsset>();
   private readonly infoCloseSubject = new Subject<string>();
   private readonly focusSubject = new Subject<DatasourceEditorRequest>();
   private readonly savedSubject = new Subject<DatasourceEditorSaved>();
   private readonly modelChangeSubject = new Subject<DatasourceModelChange>();
   private readonly tableWorksheetSubject = new Subject<AssetEntry>();
   private operations: DataModelBrowserService = null;
   /** The user may create worksheets; Composer sets it from the principal. */
   worksheetAllowed = false;

   /** The Info tab of a database table asks for a new worksheet with that table. */
   newWorksheetFromTable(table: AssetEntry): void {
      this.tableWorksheetSubject.next(table);
   }

   get tableWorksheetRequests(): Observable<AssetEntry> {
      return this.tableWorksheetSubject.asObservable();
   }

   /** Open an editor, or focus the tab that already holds it. */
   open(options: DatasourceEditorOptions): void {
      this.openRequest(buildDatasourceEditorRequest(options));
   }

   /**
    * "New data model...": the chooser (physical view, logical model, VPM) and then the name
    * dialog, and then the editor tab of the new model.
    */
   newDataModel(database: string, folder?: string): void {
      const injector = createEnvironmentInjector(
         [DataModelBrowserService, { provide: DatasourceEditorHost, useValue: new LauncherHost(this) }],
         this.environment);
      injector.get(DataModelBrowserService).addPhysicalView(database, folder);
   }

   private modelOperations(): DataModelBrowserService {
      if(!this.operations) {
         const injector = createEnvironmentInjector(
            [DataModelBrowserService,
             { provide: DatasourceEditorHost, useValue: new LauncherHost(this) }],
            this.environment);
         this.operations = injector.get(DataModelBrowserService);
      }

      return this.operations;
   }

   /** Open the editor tab of a model (the tab is focused when it is already open). */
   openModel(entry: DataModelEntry): void {
      this.open(modelEditorOptions(entry));
   }

   /** "New Logical Model" of a physical view. */
   newLogicalModel(entry: DataModelEntry): void {
      this.modelOperations().addLogicalModel(entry.database, entry.name, entry.folder);
   }

   /** "Create Extended View" / "Create Extended Model" (enterprise). */
   createExtended(entry: DataModelEntry): void {
      const view = entry.kind === "physicalView";
      this.modelOperations().addExtendModel(entry.database, entry.name,
         view ? null : entry.physicalView, view, entry.folder ?? null);
   }

   /** The rename dialog of a model; done runs after the server accepted the new name. */
   renameModel(entry: DataModelEntry, done: (newName?: string) => void): void {
      const ops = this.modelOperations();
      const renamed = (newName?: string) => {
         this.modelChanged(entry, newName);
         done(newName);
      };

      switch(entry.kind) {
      case "physicalView":
         ops.renamePhysicalView(entry.name, entry.database, entry.description, entry.folder,
            renamed);
         break;
      case "logicalModel":
         ops.renameLogicalModel(entry.name, entry.database, entry.description, entry.folder,
            renamed);
         break;
      default:
         this.renameVpm(entry, renamed);
      }
   }

   /**
    * A model was renamed (newName) or deleted (no newName) in the manager: the open editor tabs
    * of it follow the new name, or close.
    */
   private modelChanged(entry: DataModelEntry, newName?: string): void {
      if(newName === undefined || newName !== entry.name) {
         this.modelChangeSubject.next({
            kind: entry.kind, database: entry.database, name: entry.name, newName: newName ?? null
         });
      }
   }

   /** The delete confirmation of a model, including the outer-dependency check. */
   deleteModel(entry: DataModelEntry, done: () => void): void {
      const ops = this.modelOperations();
      const deleted = () => {
         this.modelChanged(entry);
         done();
      };

      switch(entry.kind) {
      case "physicalView":
         ops.deletePhysicalView(entry.name, entry.database, null, entry.folder, deleted);
         break;
      case "logicalModel":
         ops.deleteLogicalModel(entry.name, entry.database,
            (<any> entry.asset).extendModels, null, entry.folder, deleted);
         break;
      default:
         this.deleteVpm(entry, deleted);
      }
   }

   private renameVpm(entry: DataModelEntry, done: (newName?: string) => void): void {
      const http = this.injector.get(HttpClient);
      const modal = this.injector.get(NgbModal);
      const validators: ValidatorFn[] = [
         Validators.required, FormValidators.matchReservedModelName,
         FormValidators.invalidDataModelName
      ];
      const duplicate = (value: string): Observable<boolean> => {
         if(value === entry.name) {
            return of(false);
         }

         const params = new HttpParams().set("database", entry.database).set("name", value);
         return http.get<boolean>("../api/data/vpm/checkDuplicate", { params });
      };
      const commit = (result: NameDescResult) => {
         const name = result.name.trim();

         if(name !== entry.name || result.description !== entry.description) {
            http.put("../api/data/vpm/rename", new RenameModelEvent(entry.database, null,
               entry.name, name, result.description)).subscribe(() => done(name));
         }
      };
      const dialog = ComponentTool.showDialog(modal, InputNameDescDialog, commit,
         { backdrop: "static" });
      dialog.value = entry.name;
      dialog.title = "_#(js:data.datasources.renameVPM)";
      dialog.label = "_#(js:data.vpm.modelName)";
      dialog.description = entry.description;
      dialog.validators = validators;
      dialog.validatorMessages = [
         { validatorName: "required", message: "_#(js:data.model.nameRequired)" },
         { validatorName: "invalidDataModelName", message: "_#(js:data.model.nameInvalid)" }
      ];
      dialog.hasDuplicateCheck = duplicate;
      dialog.duplicateMessage = "_#(js:data.vpm.modelNameDuplicate)";
   }

   private deleteVpm(entry: DataModelEntry, done: () => void): void {
      const http = this.injector.get(HttpClient);
      const modal = this.injector.get(NgbModal);
      const msg = ExpandStringDirective.expandString(
         "_#(js:data.vpm.confirmRemoveModel)", [entry.name]);

      ComponentTool.showConfirmDialog(modal, "_#(js:data.vpm.removeModel)", msg).then(button => {
         if(button === "ok") {
            http.post("../api/data/vpm/remove", { database: entry.database, items: [entry.asset] })
               .subscribe(() => done());
         }
      });
   }

   /**
    * Whether the user may open the editor: the Portal route guards of its page, with the same
    * refusal. A tab opens only on true.
    */
   checkAccess(request: DatasourceEditorRequest): Observable<boolean> {
      return checkDatasourceEditorAccess(request, this.injector);
   }

   /** Open an editor from route-style input. */
   openRequest(request: DatasourceEditorRequest): void {
      this.openSubject.next(request);
   }

   /** Focus the tab of an editor if it is open; never opens one. */
   focusIfOpen(request: DatasourceEditorRequest): void {
      this.focusSubject.next(request);
   }

   /** Close a tab, the editor having already been allowed to leave. */
   closeTab(asset: DatasourceEditorAsset): void {
      this.closeSubject.next(asset);
   }

   /** Called by a hosted editor after a save, create, rename, move or delete. */
   notifySaved(asset: DatasourceEditorAsset): void {
      this.savedSubject.next({ kind: asset.kind, key: asset.key, database: asset.database });
   }

   /** Emits when a hosted editor saved, so the tree and the manager can refresh. */
   get editorSaved(): Observable<DatasourceEditorSaved> {
      return this.savedSubject.asObservable();
   }

   /** For the Composer main component. */
   get openRequests(): Observable<DatasourceEditorRequest> {
      return this.openSubject.asObservable();
   }

   get focusRequests(): Observable<DatasourceEditorRequest> {
      return this.focusSubject.asObservable();
   }

   /** Emits when the manager renamed or deleted a model, for the open editor tabs of it. */
   get modelChanges(): Observable<DatasourceModelChange> {
      return this.modelChangeSubject.asObservable();
   }

   get closeRequests(): Observable<DatasourceEditorAsset> {
      return this.closeSubject.asObservable();
   }

   /**
    * The item at the path is being opened for editing: close the shared Info tab if it shows
    * that item, so the editor replaces it instead of opening beside it.
    */
   closeInfoFor(path: string): void {
      this.infoCloseSubject.next(path);
   }

   get infoCloseRequests(): Observable<string> {
      return this.infoCloseSubject.asObservable();
   }
}
