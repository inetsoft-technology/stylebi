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
import { inject, Injectable, OnDestroy } from "@angular/core";
import { Observable, of, Subject, Subscription, throwError } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetClientService } from "../../../common/asset-client/asset-client.service";
import { AssetConstants } from "../../../common/data/asset-constants";
import { GuiTool } from "../../../common/util/gui-tool";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { AssetFolderService } from "../../services/asset-folder.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { AssetOperationsContext, AssetOperationsService } from "../asset-pane/asset-operations.service";
import { DASHBOARD_COLUMNS, formatRawTime, parentPath } from "./datasources-manager.logic";
import {
   RootPageHost, RootPageListing, RootPageProfile, RootPageStrategy
} from "./root-page-strategy";

/** The location path of the Private Dashboard folder (the user scope's root of the dashboards). */
export const PRIVATE_DASHBOARD_LOCATION = "User Viewsheet";

/** A row of the dashboard page: the tree's entry of the listing in the page's own terms. */
export interface DashboardRowInfo extends DataSourceInfo {
   /** The entry as the server listed it; the shared service renames and deletes with it. */
   entry: AssetEntry;
   scope: number;
   /** The path inside the scope (the key is the location path, which adds the Private prefix). */
   assetPath: string;
   modifiedDate: number;
   materialized: boolean;
   privateFolder: boolean;
   /** The icon class of the tree for the same node. */
   iconClass: string;
}

export const DASHBOARD_PROFILE: RootPageProfile = {
   kind: "dashboard",
   columns: DASHBOARD_COLUMNS,
   dateHeader: "_#(js:Modified)",
   // no Move for dashboards, no New button in the empty state, a search is a name filter
   canMove: false,
   emptyButton: false,
   searchBanner: false,
   texts: {
      title: "_#(js:Dashboards)",
      subtitle: "_#(js:Browse, open and organize your dashboards.)",
      newLabel: "_#(js:New dashboard)",
      createReason: "_#(js:You don't have permission to create dashboards)",
      searchLabel: "_#(js:Search in this folder)",
      searchNote: "_#(js:Searching this folder only)",
      rootLabel: "_#(js:Dashboards)",
      viewOnlyNote: null,
      noneTitle: "_#(js:Select a dashboard)",
      noneLine: "_#(js:See its details here.)",
      loadError: "_#(js:Could not load dashboards)",
      folderEmptyLine: null,
      noItemsTitle: "_#(js:No dashboards yet)",
      noItemsLine: "_#(js:Create a dashboard to visualize your data.)",
      noAccessTitle: "_#(js:No dashboards yet)",
      noAccessLine: "_#(js:Create a dashboard to visualize your data.)"
   }
};

export function isPrivateDashboardLocation(path: string): boolean {
   return path === PRIVATE_DASHBOARD_LOCATION ||
      (path ?? "").startsWith(PRIVATE_DASHBOARD_LOCATION + "/");
}

/** The location path (the page's folder path) of an entry of a scope. */
export function dashboardLocation(scope: number, path: string): string {
   if(scope !== AssetConstants.USER_SCOPE) {
      return path === "/" ? "" : path;
   }

   return !path || path === "/" ? PRIVATE_DASHBOARD_LOCATION : PRIVATE_DASHBOARD_LOCATION + "/" + path;
}

/** The path inside the scope of a location path. */
function scopePath(location: string): string {
   if(isPrivateDashboardLocation(location)) {
      return location.substring(PRIVATE_DASHBOARD_LOCATION.length + 1) || "/";
   }

   return location || "/";
}

/** The entry is a folder of the dashboards. */
function isFolderEntry(entry: AssetEntry): boolean {
   return !!entry && (entry.type === AssetType.REPOSITORY_FOLDER || !!entry.folder);
}

/** Map a child of the tree listing to the row the page shows. */
export function toDashboardRow(node: TreeNodeModel): DashboardRowInfo {
   const entry: AssetEntry = node.data;
   const folder = isFolderEntry(entry);
   const privateFolder = folder && entry.scope === AssetConstants.USER_SCOPE && entry.path === "/";
   const segment = (entry.path ?? "").substring((entry.path ?? "").lastIndexOf("/") + 1);
   const created = entry.createdDate;
   const modified = entry.modifiedDate;

   return {
      name: node.alias || node.label || segment,
      // the key of the row: the location path (the Private folder's path is its location)
      path: dashboardLocation(entry.scope, entry.path),
      type: { name: folder ? "FOLDER" : "VIEWSHEET", label: folder ? "_#(js:Folder)" : "" },
      createdBy: entry.createdUsername ?? "",
      createdDate: created,
      createdDateLabel: formatRawTime(created),
      dateFormat: "",
      // the server sends no per-row flags: Rename and Delete are always offered
      editable: true,
      deletable: true,
      entry,
      scope: entry.scope,
      assetPath: entry.path,
      modifiedDate: modified,
      materialized: !!node.materialized,
      privateFolder,
      iconClass: GuiTool.getTreeNodeIconClass(node, "").trim()
   };
}

/** A name filter of the shown folder: a case-insensitive part of the name. */
export function filterByName<T extends { name: string }>(rows: T[], query: string): T[] {
   const needle = (query ?? "").trim().toLowerCase();
   return needle ? rows.filter(row => row.name.toLowerCase().includes(needle)) : rows;
}

/**
 * The dashboard strategy of the root page: the listing of the tree's own call (`POST asset_tree`),
 * the composer asset events (through the shared service) for rename, delete and New Folder, and
 * the viewsheet tabs of Composer for Open. Provided by its page.
 */
@Injectable()
export class DashboardStrategy implements RootPageStrategy<DataSourceInfo>, OnDestroy {
   private readonly operations = inject(AssetOperationsService);
   private readonly folders = inject(AssetFolderService);
   private readonly service = inject(DatasourcesManagerService);
   private readonly assetClient = inject(AssetClientService, { optional: true });
   private host: RootPageHost = null;
   private readonly changes = new Subject<void>();
   private changeSubscription: Subscription;
   /** The entries of the folders listed so far, by location (their identifiers carry the org). */
   private readonly known = new Map<string, AssetEntry>();

   readonly profile = DASHBOARD_PROFILE;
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

   /** The entry of a folder of the page: as listed, or built from the location. */
   private folderEntry(location: string): Observable<AssetEntry> {
      const known = this.known.get(location);

      if(known) {
         return of(known);
      }

      const priv = isPrivateDashboardLocation(location);
      const build = (user: string) => this.folders.entryOf(
         priv ? AssetConstants.USER_SCOPE : AssetConstants.GLOBAL_SCOPE, AssetType.REPOSITORY_FOLDER,
         scopePath(location), user);
      return priv ? this.folders.currentUserKey().pipe(map(user => build(user))) : of(build(null));
   }

   /** The listing of a folder: its children as rows. */
   private list(location: string): Observable<DashboardRowInfo[]> {
      return this.folderEntry(location).pipe(
         switchMap(entry => this.folders.children(entry)),
         map(nodes => {
            const rows = nodes.filter(node => !!node.data).map(toDashboardRow);
            rows.filter(row => row.type.name === "FOLDER")
               .forEach(row => this.known.set(row.path, row.entry));
            return rows;
         }));
   }

   /** The breadcrumb chain: the unnamed root, the Private root when inside it, one entry per level. */
   private chainOf(location: string): DataSourceInfo[] {
      const priv = isPrivateDashboardLocation(location);
      const level = (name: string, path: string, privateFolder: boolean): DashboardRowInfo => ({
         name, path, type: { name: "FOLDER", label: "" }, createdBy: "", createdDate: 0,
         createdDateLabel: "", dateFormat: "", editable: !privateFolder, deletable: !privateFolder,
         entry: this.known.get(path), scope: priv ? AssetConstants.USER_SCOPE :
            AssetConstants.GLOBAL_SCOPE, assetPath: scopePath(path), modifiedDate: 0,
         materialized: false, privateFolder, iconClass: "folder-icon"
      });
      const chain: DataSourceInfo[] = [level("", "", false)];
      let path = "";

      if(priv) {
         path = PRIVATE_DASHBOARD_LOCATION;
         chain.push(level("_#(js:User Viewsheet)", path, true));
      }

      const rest = priv ? location.substring(PRIVATE_DASHBOARD_LOCATION.length + 1) : location;

      for(const segment of rest ? rest.split("/") : []) {
         path = path ? path + "/" + segment : segment;
         chain.push(level(segment, path, false));
      }

      return chain;
   }

   /**
    * The nearest folder of the location's ancestors that exists; the page shows it when the shown
    * folder is gone (deleted or renamed elsewhere).
    */
   private nearestExisting(location: string): Observable<string> {
      // the two roots always exist
      if(!location || location === PRIVATE_DASHBOARD_LOCATION) {
         return of(location);
      }

      const up = parentPath(location);

      if(!up || up === PRIVATE_DASHBOARD_LOCATION) {
         return of(up);
      }

      return this.folderEntry(up).pipe(
         switchMap(entry => this.folders.exists(entry)),
         switchMap(exists => exists ? of(up) : this.nearestExisting(up)));
   }

   browse(location: string): Observable<RootPageListing<DataSourceInfo>> {
      const done = (resolved: string, list: DashboardRowInfo[]): RootPageListing<DataSourceInfo> => ({
         resolved,
         list,
         chain: this.chainOf(resolved),
         root: !resolved,
         canCreate: true
      });

      return this.list(location).pipe(
         switchMap(list => {
            // an empty answer does not tell a folder without children from a folder that is gone:
            // the parent's listing does
            if(list.length === 0 && !!location && location !== PRIVATE_DASHBOARD_LOCATION) {
               return this.folderEntry(location).pipe(
                  switchMap(entry => this.folders.exists(entry)),
                  switchMap(exists => exists ? of(done(location, list)) :
                     this.nearestExisting(location).pipe(
                        switchMap(near => this.list(near).pipe(map(rows => done(near, rows)))))));
            }

            return of(done(location, list));
         }),
         catchError(error => {
            if(!location || location === PRIVATE_DASHBOARD_LOCATION) {
               return throwError(() => error);
            }

            // the folder cannot be listed: it is gone, show the nearest folder that exists
            return this.nearestExisting(location).pipe(
               switchMap(near => this.list(near).pipe(map(rows => done(near, rows)))));
         }));
   }

   search(query: string, location: string): Observable<DataSourceInfo[]> {
      return this.list(location).pipe(map(rows => filterByName(rows, query)));
   }

   // ---- row facts ----------------------------------------------------------------------

   isPrivate(info: DataSourceInfo): boolean {
      return !!(<DashboardRowInfo> info).privateFolder;
   }

   rowIcon(info: DataSourceInfo): string {
      return (<DashboardRowInfo> info).iconClass;
   }

   dateText(info: DataSourceInfo): string {
      const row = <DashboardRowInfo> info;
      return row.privateFolder ? "" : formatRawTime(row.modifiedDate);
   }

   dateOf(info: DataSourceInfo): number {
      return (<DashboardRowInfo> info).modifiedDate;
   }

   createdText(info: DataSourceInfo): string {
      const row = <DashboardRowInfo> info;
      return row.privateFolder ? "" : formatRawTime(row.createdDate);
   }

   locationOf(info: DataSourceInfo): string {
      return parentPath(info.path);
   }

   locationLabel(path: string): string {
      return isPrivateDashboardLocation(path) ?
         ("_#(js:User Viewsheet)" + path.substring(PRIVATE_DASHBOARD_LOCATION.length)) : path;
   }

   // ---- actions ------------------------------------------------------------------------

   /** The entry of a row, as the server listed it. */
   entryOf(info: DataSourceInfo): AssetEntry {
      const row = <DashboardRowInfo> info;
      const entry = row.entry ?? this.known.get(info.path);
      const folder = row.type?.name === "FOLDER";

      if(entry) {
         return { ...entry, folder };
      }

      return this.folders.entryOf(row.scope, AssetType.REPOSITORY_FOLDER, row.assetPath, null);
   }

   /** New dashboard: the new-dashboard dialog of Composer opens with the shown folder. */
   newItem(parentLocation: string): void {
      this.folderEntry(parentLocation).subscribe({
         next: folder => this.service.requestNewViewsheet(folder),
         // the folder cannot be built (the user lookup failed): open with today's default
         error: () => this.service.requestNewViewsheet(null)
      });
   }

   openEditor(info: DataSourceInfo, _parent: string): void {
      const row = <DashboardRowInfo> info;
      this.service.requestOpenSheet({ type: "viewsheet", assetId: row.entry.identifier });
   }

   openAlternate(info: DataSourceInfo): void {
      const row = <DashboardRowInfo> info;
      this.service.requestOpenSheet({ type: "viewsheet", assetId: row.entry.identifier, meta: true });
   }

   newFolder(parentLocation: string, notify: (message: string) => void, done: () => void): void {
      this.operations.showNewFolderDialog(name => {
         this.folderEntry(parentLocation).subscribe(parent => {
            this.operations.sendAddFolderEvent(parent, name, { ...this.context, message: notify },
               done);
         });
      });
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

   move(_infos: DataSourceInfo[], _currentLocation: string, _done: () => void,
        _fail: (error: any) => void): void
   {
      // dashboards are not moved from this page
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
