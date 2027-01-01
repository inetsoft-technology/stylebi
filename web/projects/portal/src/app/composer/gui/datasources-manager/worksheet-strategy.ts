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
import { inject, Injectable, OnDestroy } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable, of, Subject, Subscription } from "rxjs";
import { map } from "rxjs/operators";
import { AssetEntry, createAssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { Tool } from "../../../../../../shared/util/tool";
import { convertToKey } from "../../../../../../em/src/app/settings/security/users/identity-id";
import { AssetConstants } from "../../../common/data/asset-constants";
import { ComponentTool } from "../../../common/util/component-tool";
import { AssetClientService } from "../../../common/asset-client/asset-client.service";
import { CurrentUser } from "../../../portal/current-user";
import { SearchCommand } from "../../../portal/data/commands/search-command";
import { PortalDataBrowserModel } from "../../../portal/data/data-folder-browser/portal-data-browser-model";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { SearchResultsModel } from "../../../portal/data/model/search-results-model";
import { WorksheetBrowserInfo } from "../../../portal/data/model/worksheet-browser-info";
import {
   FAKE_ROOT_PATH, MoveAssetDialogComponent
} from "../../../portal/data/move-asset-dialog/move-asset-dialog.component";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { AssetOperationsContext, AssetOperationsService } from "../asset-pane/asset-operations.service";
import { formatRawTime, parentPath, WORKSHEET_COLUMNS } from "./datasources-manager.logic";
import {
   RootPageHost, RootPageListing, RootPageProfile, RootPageStrategy, RootPageSummary
} from "./root-page-strategy";

const BROWSER_URI = "../api/portal/data/browser";
const SEARCH_URI = "../api/data/search/datasets";
const CURRENT_USER_URI = "../api/portal/get-current-user";
const SUMMARY_URI = "../api/portal/data/worksheet/root-table-assemblies";

/** The number of users and of fields that the panel lists by name. */
const SUMMARY_USERS = 3;
const SUMMARY_FIELDS = 5;

const FIELD_TYPES: { [type: string]: string } = {
   string: "_#(js:Text)", char: "_#(js:Text)", character: "_#(js:Text)",
   byte: "_#(js:Number)", short: "_#(js:Number)", integer: "_#(js:Number)",
   long: "_#(js:Number)", float: "_#(js:Number)", double: "_#(js:Number)",
   decimal: "_#(js:Number)", boolean: "_#(js:Boolean)", date: "_#(js:Date)",
   time: "_#(js:Time)", timeInstant: "_#(js:Date Time)"
};

/** The part of the worksheet's table summary that the panel shows. */
interface WorksheetSummaryModel {
   primaryTableAssembly?: { fields?: { name: string, type: string }[] };
   usedBy?: { name: string, path: string, type: string }[];
}

/** The location path of the Private folder: the controller maps it to the user scope's root. */
export const PRIVATE_LOCATION = "User Worksheet";

/** A row of the worksheet page: the listing's item in the page's own terms. */
export interface WorksheetRowInfo extends DataSourceInfo {
   /** The listing id, from which the composer asset entry is built. */
   assetId: string;
   /** The path inside the scope (the key is the location path, which adds the Private prefix). */
   assetPath: string;
   scope: number;
   description?: string;
   modifiedDate: number;
   modifiedDateLabel: string;
   /** The worksheet kind (variable, condition, grouping, date range); see AssetConstants. */
   kind: number;
   materialized: boolean;
   privateFolder: boolean;
   /** The panel's summary, set on the first selection; null after a failed request. */
   summary?: RootPageSummary | null;
   /** The listing's own item: the Move dialog and its duplicate check take it as the Portal does. */
   raw?: WorksheetBrowserInfo;
}

export const WORKSHEET_PROFILE: RootPageProfile = {
   kind: "worksheet",
   columns: WORKSHEET_COLUMNS,
   dateHeader: "_#(js:Modified)",
   texts: {
      title: "_#(js:Data Worksheets)",
      subtitle: "_#(js:Browse, open and organize the data worksheets your dashboards use.)",
      newLabel: "_#(js:New data worksheet)",
      createReason: "_#(js:You don't have permission to create data worksheets here)",
      searchLabel: "_#(js:Search data worksheets)",
      rootLabel: "_#(js:Data Worksheets)",
      viewOnlyNote: null,
      noneTitle: "_#(js:Select a data worksheet)",
      noneLine: "_#(js:See its details here.)",
      loadError: "_#(js:Could not load data worksheets)",
      folderEmptyLine: null,
      noItemsTitle: "_#(js:No data worksheets yet)",
      noItemsLine: "_#(js:Create a data worksheet to prepare data for your dashboards.)",
      noAccessTitle: "_#(js:No data worksheets you can access)",
      noAccessLine: "_#(js:Ask an administrator for access.)"
   }
};

export function isPrivateLocation(path: string): boolean {
   return path === PRIVATE_LOCATION || (path ?? "").startsWith(PRIVATE_LOCATION + "/");
}

/** The location path (the page's folder path) of an item of a scope. */
export function locationOf(scope: number, path: string): string {
   if(scope !== AssetConstants.USER_SCOPE) {
      return path === "/" ? "" : path;
   }

   return !path || path === "/" ? PRIVATE_LOCATION : PRIVATE_LOCATION + "/" + path;
}

/**
 * The icon class of a row, in the tree's order (gui-tool): the kind icon first, the
 * materialized icon only for a plain worksheet.
 */
export function worksheetIcon(info: WorksheetRowInfo): string {
   if(info.type?.name === "FOLDER") {
      // the tree draws the Private root with its own icon
      return info.privateFolder ? "private-worksheet-icon" : "folder-icon";
   }

   switch(info.kind) {
   case AssetConstants.NAMED_GROUP_ASSET: return "grouping-icon";
   case AssetConstants.VARIABLE_ASSET: return "variable-icon";
   case AssetConstants.CONDITION_ASSET: return "condition-icon";
   case AssetConstants.DATE_RANGE_ASSET: return "date-range-icon";
   default: return info.materialized ? "materialized-worksheet-icon" : "worksheet-icon";
   }
}

/** The Modified text of a row; the Private folder and a missing time are blank. */
export function worksheetDateText(info: WorksheetRowInfo): string {
   return info.privateFolder ? "" : formatRawTime(info.modifiedDate);
}

/** The Created text of a row; the Private folder and a missing time are blank. */
export function worksheetCreatedText(info: WorksheetRowInfo): string {
   return info.privateFolder ? "" : formatRawTime(info.createdDate);
}

/** Map the listing's item of the worksheet browser to the row the page shows. */
export function toWorksheetRow(item: WorksheetBrowserInfo): WorksheetRowInfo {
   const folder = item.type === AssetType.FOLDER;
   const privateFolder = folder && item.scope === AssetConstants.USER_SCOPE && item.path === "/";
   const created = item.createdDate;
   const modified = item.modifiedDate;

   return {
      name: item.name,
      // the key of the row: the location path (the Private folder's path is its location)
      path: locationOf(item.scope, item.path),
      type: { name: folder ? "FOLDER" : "WORKSHEET", label: folder ? "_#(js:Folder)" : "" },
      createdBy: item.createdBy,
      createdDate: created,
      createdDateLabel: formatRawTime(created),
      dateFormat: "",
      editable: !!item.editable,
      deletable: !!item.deletable,
      assetId: item.id,
      assetPath: item.path,
      scope: item.scope,
      description: item.description,
      modifiedDate: modified,
      modifiedDateLabel: formatRawTime(modified),
      kind: item.workSheetType,
      materialized: !!item.materialized,
      privateFolder,
      raw: item
   };
}

/**
 * The worksheet strategy of the root page: the worksheet browser and search of the portal data
 * browser, the composer asset events (through the shared service) for rename, delete, move and
 * New Folder, and the Info tab and sheet editors of Composer. Provided by its page.
 */
@Injectable()
export class WorksheetStrategy implements RootPageStrategy<DataSourceInfo>, OnDestroy {
   private readonly http = inject(HttpClient);
   private readonly modal = inject(NgbModal);
   private readonly operations = inject(AssetOperationsService);
   private readonly editors = inject(DatasourceEditorService);
   private readonly service = inject(DatasourcesManagerService);
   private readonly assetClient = inject(AssetClientService, { optional: true });
   private host: RootPageHost = null;
   private readonly changes = new Subject<void>();
   private changeSubscription: Subscription;

   readonly profile = WORKSHEET_PROFILE;
   /** The page reloads when assets change anywhere (tree, other tabs, other users). */
   readonly editorSaved: Observable<any> = this.changes.asObservable();

   constructor() {
      if(this.assetClient) {
         // one connection for the life of the page (the strategy is provided by the page)
         this.changeSubscription = this.assetClient.assetChanged.subscribe({
            next: () => this.changes.next(),
            // a failed connect is logged by the client; the page just stops following changes
            error: () => {}
         });
         this.assetClient.connect();
      }
   }

   ngOnDestroy(): void {
      this.changeSubscription?.unsubscribe();
      this.assetClient?.disconnect();
      this.changes.complete();
   }

   attach(host: RootPageHost): void {
      this.host = host;
   }

   private get context(): AssetOperationsContext {
      return {
         openTabs: () => this.host?.openTabs() ?? [],
         closeTab: tab => this.host?.closeTab(tab),
         message: text => this.host?.message(text)
      };
   }

   // ---- listing and search -------------------------------------------------------------

   private scopeOf(location: string): number {
      return isPrivateLocation(location) ? AssetConstants.USER_SCOPE : AssetConstants.GLOBAL_SCOPE;
   }

   /** The path the browser request carries; the controller maps the Private prefix itself. */
   private requestPath(location: string): string {
      return location;
   }

   browse(location: string): Observable<RootPageListing<DataSourceInfo>> {
      const scope = this.scopeOf(location);
      let uri = BROWSER_URI;

      if(location) {
         uri += "/" + Tool.encodeURIComponentExceptSlash(this.requestPath(location));
      }

      const params = new HttpParams().set("scope", "" + scope);

      return this.http.get<PortalDataBrowserModel>(uri, { params }).pipe(map(model => {
         const priv = scope === AssetConstants.USER_SCOPE;
         const folders = (model.folders || []).map(toWorksheetRow);
         const files = (model.files || []).map(toWorksheetRow);
         const server = (model.currentFolder || []).slice(1).map(toWorksheetRow);
         const chain: DataSourceInfo[] = [this.rootEntry()];

         if(priv) {
            chain.push(<WorksheetRowInfo> { ...this.rootEntry(), name: "_#(js:User Worksheet)",
               path: PRIVATE_LOCATION, privateFolder: true, editable: false, deletable: false });
            // the server's chain of the user scope starts at "/" and has no entry for the root
            server.forEach(info => chain.push(info));
         }
         else {
            server.forEach(info => chain.push(info));
         }

         const current = chain[chain.length - 1];
         const editable = (<WorksheetRowInfo> current).privateFolder ? true :
            (model.currentFolder?.length ? model.currentFolder[model.currentFolder.length - 1].editable !== false
               : true);

         // a deleted or renamed folder is answered with 200 and the chain of its nearest parent
         let resolved: string = undefined;

         if(model.currentFolder?.length) {
            const last = server.length ? server[server.length - 1] : null;
            resolved = last ? last.path : (priv ? PRIVATE_LOCATION : "");
         }

         return {
            resolved,
            list: folders.concat(files),
            chain,
            root: !!model.root && !priv,
            canCreate: !!model.worksheetAccess && editable
         };
      }));
   }

   private rootEntry(): WorksheetRowInfo {
      return {
         name: "", path: "", type: { name: "FOLDER", label: "" }, createdBy: "", createdDate: 0,
         createdDateLabel: "", dateFormat: "", editable: true, deletable: false, assetId: "",
         assetPath: "/", scope: AssetConstants.GLOBAL_SCOPE, modifiedDate: 0,
         modifiedDateLabel: "", kind: -1, materialized: false, privateFolder: false
      };
   }

   search(query: string, location: string): Observable<DataSourceInfo[]> {
      const scope = this.scopeOf(location);
      const path = scope === AssetConstants.USER_SCOPE ?
         location.substring(PRIVATE_LOCATION.length + 1) || "/" : location || "/";

      return this.http.post<SearchResultsModel>(SEARCH_URI, new SearchCommand(query, path, scope))
         .pipe(map(result => (result?.assets || []).map(toWorksheetRow)));
   }

   // ---- row facts ----------------------------------------------------------------------

   isPrivate(info: DataSourceInfo): boolean {
      return !!(<WorksheetRowInfo> info).privateFolder;
   }

   rowIcon(info: DataSourceInfo): string {
      return worksheetIcon(<WorksheetRowInfo> info);
   }

   dateText(info: DataSourceInfo): string {
      return worksheetDateText(<WorksheetRowInfo> info);
   }

   dateOf(info: DataSourceInfo): number {
      return (<WorksheetRowInfo> info).modifiedDate;
   }

   createdText(info: DataSourceInfo): string {
      return worksheetCreatedText(<WorksheetRowInfo> info);
   }

   summaryOf(info: DataSourceInfo): RootPageSummary | null {
      return (<WorksheetRowInfo> info).summary ?? null;
   }

   /** Once per row: a reload of the page makes new rows, which load again. */
   loadSummary(info: DataSourceInfo, changed: () => void): void {
      const row = <WorksheetRowInfo> info;

      if(row.summary !== undefined) {
         return;
      }

      row.summary = { loading: true, usedBy: [], fields: [], fieldCount: 0 };
      const params = new HttpParams().set("path", row.assetPath).set("scope", "" + row.scope);
      this.http.get<WorksheetSummaryModel>(SUMMARY_URI, { params }).subscribe({
         next: model => {
            const fields = model?.primaryTableAssembly?.fields ?? [];
            row.summary = {
               loading: false,
               usedBy: (model?.usedBy ?? []).map(user => ({
                  name: user.name, path: user.path, icon: "viewsheet-icon"
               })),
               fields: fields.slice(0, SUMMARY_FIELDS)
                  .map(f => ({ name: f.name, type: FIELD_TYPES[f.type] ?? f.type })),
               fieldCount: fields.length
            };
            changed();
         },
         error: () => {
            row.summary = null;
            changed();
         }
      });
   }

   locationOf(info: DataSourceInfo): string {
      return parentPath(info.path);
   }

   locationLabel(path: string): string {
      return isPrivateLocation(path) ?
         ("_#(js:User Worksheet)" + path.substring(PRIVATE_LOCATION.length)) : path;
   }

   // ---- entries ------------------------------------------------------------------------

   /** The composer asset entry of a row, built from the listing id. */
   entryOf(info: DataSourceInfo): AssetEntry {
      const row = <WorksheetRowInfo> info;
      const folder = row.type?.name === "FOLDER";
      const entry = createAssetEntry(row.assetId) ?? {
         scope: row.scope, type: folder ? AssetType.FOLDER : AssetType.WORKSHEET, user: null,
         path: row.assetPath, alias: null, identifier: row.assetId, properties: {},
         organization: null
      };
      entry.folder = folder;
      return entry;
   }

   /** The folder entry of a location; the user scope needs the user of its entries. */
   private folderEntry(location: string): Observable<AssetEntry> {
      const scope = this.scopeOf(location);
      const path = scope === AssetConstants.USER_SCOPE ?
         location.substring(PRIVATE_LOCATION.length + 1) || "/" : location || "/";
      const build = (user: string): AssetEntry => ({
         scope, type: AssetType.FOLDER, user, path, alias: null, properties: {}, organization: null,
         identifier: scope + "^1^" + (user ?? "__NULL__") + "^" + path, folder: true
      });

      if(scope !== AssetConstants.USER_SCOPE) {
         return of(build(null));
      }

      return this.http.get<CurrentUser>(CURRENT_USER_URI)
         .pipe(map(user => build(convertToKey(user.name))));
   }

   // ---- actions ------------------------------------------------------------------------

   /** New data worksheet: the shown folder is the one the first Save As proposes. */
   newItem(parent: string): void {
      this.folderEntry(parent).subscribe({
         next: folder => this.service.requestNewWorksheet(folder),
         // the folder cannot be built (the user lookup failed): open with today's default
         error: () => this.service.requestNewWorksheet(null)
      });
   }

   openEditor(info: DataSourceInfo, _parent: string): void {
      const row = <WorksheetRowInfo> info;
      this.editors.closeInfoFor(row.assetPath);
      this.service.requestOpenSheet({ type: "worksheet", assetId: row.assetId });
   }

   showInfo(info: DataSourceInfo): void {
      const row = <WorksheetRowInfo> info;
      this.editors.open({ kind: "assetInfo", assetType: "worksheet", path: row.assetPath,
         scope: row.scope, name: row.name });
   }

   newFolder(parentLocation: string, notify: (message: string) => void, done: () => void): void {
      const dialog = ComponentTool.showDialog(this.modal, InputNameDialog, (name: string) => {
         this.folderEntry(parentLocation).subscribe(parent => {
            this.operations.sendAddFolderEvent(parent, name, { ...this.context, message: notify },
               done);
         });
      }, { backdrop: "static" });

      dialog.title = "_#(js:Create New Folder)";
      dialog.label = "_#(js:Folder Name)";
      dialog.helpLinkKey = "CreateNewAssetFolder";
      dialog.validators = [
         FormValidators.required,
         FormValidators.assetEntryBannedCharacters,
         FormValidators.assetNameStartWithCharDigit
      ];
      dialog.validatorMessages = [
         { validatorName: "required", message: "_#(js:folder.required)" },
         { validatorName: "assetEntryBannedCharacters", message: "_#(js:composer.sheet.checkSpeChar)" },
         { validatorName: "assetNameStartWithCharDigit", message: "_#(js:asset.tree.checkStart)" }
      ];
   }

   rename(info: DataSourceInfo, done: (select?: string) => void): void {
      const entry = this.entryOf(info);

      this.operations.showRenameAssetDialog(info.name, name => {
         this.operations.renameAsset(entry, name, this.context, {
            done: () => done(parentPath(info.path) ? parentPath(info.path) + "/" + name : name)
         });
      });
   }

   renameFolder(info: DataSourceInfo, done: () => void): void {
      this.rename(info, () => done());
   }

   /** The Portal's Move dialog picks the target folder, then the shared service moves. */
   move(infos: DataSourceInfo[], currentLocation: string, done: () => void,
        fail: (error: any) => void): void
   {
      const rows = <WorksheetRowInfo[]> infos;
      const priv = isPrivateLocation(currentLocation);
      const dialog = ComponentTool.showDialog(this.modal, MoveAssetDialogComponent,
         (result: [string, number]) => {
            const targetScope = result[1];
            const target = result[0] === FAKE_ROOT_PATH ? "/" : result[0];
            const location = locationOf(targetScope, target);

            this.folderEntry(location).subscribe({
               next: parent => this.operations.dispatchChangeAssetEvent(parent,
                  rows.map(r => this.entryOf(r)), this.context, { answered: () => done() }),
               error: fail
            });
         }, { size: "lg", backdrop: "static" });

      dialog.multi = rows.length > 1;
      // the listing's items as they came, like the Portal data browser: the duplicate check
      // reads id, canMaterialize, hasSubFolder and workSheetType from them
      dialog.items = rows.map(r => r.raw);
      dialog.originalPaths = dialog.items.map(i => i.path);
      dialog.parentPath = priv ? (currentLocation.substring(PRIVATE_LOCATION.length + 1) || "/")
         : (currentLocation || "/");
      dialog.parentScope = priv ? AssetConstants.USER_SCOPE : AssetConstants.GLOBAL_SCOPE;
      dialog.grandparentFolder = parentPath(dialog.parentPath) || "/";
   }

   moveInto(_infos: DataSourceInfo[], _target: string, _done: () => void): void {
      // rows of this page are not dragged
   }

   delete(infos: DataSourceInfo[], after: (success: boolean, message: string) => void): void {
      this.operations.deleteAssets(infos.map(info => this.entryOf(info)), this.context,
         deleted => {
            if(deleted) {
               after(true, null);
            }
         });
   }

   notifyChanged(): void {
      // the tree follows the composer asset events itself
   }
}
