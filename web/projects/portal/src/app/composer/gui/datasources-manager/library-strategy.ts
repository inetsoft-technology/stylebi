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
import { forkJoin, Observable, of, Subject, Subscription, throwError } from "rxjs";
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
import { filterByName } from "./dashboard-strategy";
import { LIBRARY_COLUMNS, parentPath } from "./datasources-manager.logic";
import {
   RootPageHost, RootPageListing, RootPageProfile, RootPageSection, RootPageStrategy, RootPageToolbar
} from "./root-page-strategy";

/** The path of the Table Styles section and of the Scripts section (the server's own names). */
// The paths the server lists the two Library root rows with ("/Table Styles", "/Scripts"); the
// tree's own nodes use other labels ("Table Style", "Script Function"), the listing does not.
export const TABLE_STYLE_LOCATION = "Table Styles";
export const SCRIPT_LOCATION = "Scripts";

export type LibraryRowKind = "section" | "styleFolder" | "style" | "script";

/** A row of the Library page: the tree's entry of the listing in the page's own terms. */
export interface LibraryRowInfo extends DataSourceInfo {
   /** The entry as the server listed it (with styleID, styleName and folder properties). */
   entry: AssetEntry;
   kind: LibraryRowKind;
   /** The tree's icon class for the same node. */
   iconClass: string;
   /** The number of children of a folder, when known. */
   items: number | null;
   itemsRequested?: boolean;
}

export const LIBRARY_PROFILE: RootPageProfile = {
   kind: "library",
   columns: LIBRARY_COLUMNS,
   dateHeader: "_#(js:Modified)",
   // no Move, no New button in the empty state, a search is a name filter, no selection controls
   canMove: false,
   emptyButton: false,
   searchBanner: false,
   selection: false,
   texts: {
      title: "_#(js:Library)",
      subtitle: "_#(js:Table styles and scripts shared by your dashboards.)",
      newLabel: "",
      createReason: "",
      searchLabel: "_#(js:Search in this folder)",
      rootLabel: "_#(js:Library)",
      viewOnlyNote: null,
      noneTitle: "_#(js:Select an item)",
      noneLine: "_#(js:See its details here.)",
      loadError: "_#(js:Could not load the library)",
      folderEmptyLine: null,
      noItemsTitle: "_#(js:This folder is empty)",
      noItemsLine: "",
      noAccessTitle: "_#(js:This folder is empty)",
      noAccessLine: ""
   }
};

/** The translated name of a section. */
function sectionName(location: string): string {
   return location === TABLE_STYLE_LOCATION ? "_#(js:Table Styles)" : "_#(js:Scripts)";
}

/** The location (the page's folder path) of an entry path: no leading slash. */
export function libraryLocation(path: string): string {
   return (path ?? "").replace(/^\/+/, "");
}

export function isLibrarySection(location: string): boolean {
   return location === TABLE_STYLE_LOCATION || location === SCRIPT_LOCATION;
}

function kindOfEntry(entry: AssetEntry): LibraryRowKind {
   const location = libraryLocation(entry.path);

   if(entry.type === AssetType.SCRIPT) {
      return "script";
   }

   if(entry.type === AssetType.TABLE_STYLE) {
      return "style";
   }

   return isLibrarySection(location) ? "section" : "styleFolder";
}

/** Map a child of the tree listing to the row the page shows. */
export function toLibraryRow(node: TreeNodeModel): LibraryRowInfo {
   const entry: AssetEntry = node.data;
   const kind = kindOfEntry(entry);
   const location = libraryLocation(entry.path);
   const folder = kind === "section" || kind === "styleFolder";
   const segment = location.substring(location.lastIndexOf("/") + 1);
   const name = kind === "section" ? sectionName(location) :
      (node.alias || node.label || segment);
   let iconClass = "folder-icon";

   if(!folder) {
      iconClass = GuiTool.getTreeNodeIconClass(node, "").trim() ||
         (kind === "script" ? "javascript-icon" : "style-icon");
   }

   return {
      name,
      path: location,
      type: kind === "script" ? { name: "SCRIPT", label: "_#(js:Script)" } :
         kind === "style" ? { name: "TABLE_STYLE", label: "_#(js:Table Style)" } :
         { name: "FOLDER", label: "_#(js:Folder)" },
      createdBy: "",
      createdDate: 0,
      createdDateLabel: "",
      dateFormat: "",
      // there are no disabled states: the server answers a refusal. The two section rows are
      // not renamed or deleted (the tree offers neither).
      editable: kind !== "section",
      deletable: kind !== "section",
      entry,
      kind,
      iconClass,
      items: null
   };
}

/**
 * The Library strategy of the root page: the listing of the tree's own call (`POST asset_tree`)
 * for the Library root, the two sections and the style folders; the composer asset events (through
 * the shared service) for rename, delete and New Folder; Composer's own editors for Open, New Table
 * Style and New Script Function. Entries are the ones the server listed: a style, a style folder
 * and a script need their `styleID`, `styleName` and `folder` properties. Provided by its page.
 */
@Injectable()
export class LibraryStrategy implements RootPageStrategy<DataSourceInfo>, OnDestroy {
   private readonly operations = inject(AssetOperationsService);
   private readonly folders = inject(AssetFolderService);
   private readonly service = inject(DatasourcesManagerService);
   private readonly assetClient = inject(AssetClientService, { optional: true });
   private host: RootPageHost = null;
   private readonly changes = new Subject<void>();
   private changeSubscription: Subscription;
   /** The entries of the folders listed so far, by location. */
   private readonly known = new Map<string, AssetEntry>();

   readonly profile = LIBRARY_PROFILE;
   /** The page reloads when assets change anywhere (tree, editors, other users). */
   readonly editorSaved: Observable<any> = this.changes.asObservable();

   constructor() {
      if(this.assetClient) {
         this.changeSubscription = this.assetClient.assetChanged.subscribe({
            next: () => this.changes.next(),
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

   private rootEntry(): AssetEntry {
      return this.folders.entryOf(AssetConstants.COMPONENT_SCOPE, AssetType.LIBRARY_FOLDER, "/");
   }

   /** The entry of a section, for a page that has not listed the root yet. */
   private sectionEntry(location: string): AssetEntry {
      return this.folders.entryOf(AssetConstants.COMPONENT_SCOPE,
         location === TABLE_STYLE_LOCATION ? AssetType.TABLE_STYLE_FOLDER : AssetType.SCRIPT_FOLDER,
         "/" + location);
   }

   /** The entry of a folder of the page: as listed, or a section's own; null: unknown. */
   private folderEntry(location: string): AssetEntry {
      if(!location) {
         return this.rootEntry();
      }

      return this.known.get(location) ?? (isLibrarySection(location) ?
         this.sectionEntry(location) : null);
   }

   private remember(rows: LibraryRowInfo[]): void {
      rows.filter(row => row.kind === "section" || row.kind === "styleFolder")
         .forEach(row => this.known.set(row.path, row.entry));
   }

   /** The children of a folder as rows. */
   private list(location: string): Observable<LibraryRowInfo[]> {
      const entry = this.folderEntry(location);

      if(!entry) {
         // a folder reached by a link: list its parents to learn its entry
         const parent = parentPath(location);
         return !parent ? of(null) : this.list(parent).pipe(switchMap(
            () => this.known.has(location) ? this.list(location) : of(null)));
      }

      return this.folders.children(entry).pipe(map(nodes => {
         const rows = nodes.filter(node => !!node.data).map(toLibraryRow);
         this.remember(rows);
         return rows;
      }));
   }

   /** The breadcrumb chain: the unnamed root, the section, one entry per style folder. */
   private chainOf(location: string): DataSourceInfo[] {
      const level = (name: string, path: string, editable: boolean): LibraryRowInfo => ({
         name, path, type: { name: "FOLDER", label: "" }, createdBy: "", createdDate: 0,
         createdDateLabel: "", dateFormat: "", editable, deletable: editable,
         entry: this.known.get(path), kind: editable ? "styleFolder" : "section",
         iconClass: "folder-icon", items: null
      });
      const chain: DataSourceInfo[] = [level("", "", false)];
      let path = "";

      for(const segment of location ? location.split("/") : []) {
         path = path ? path + "/" + segment : segment;
         chain.push(level(isLibrarySection(path) ? sectionName(path) : segment,
            path, !isLibrarySection(path)));
      }

      return chain;
   }

   /** The folder is listed under its parent. The sections themselves are always there. */
   private exists(location: string): Observable<boolean> {
      if(!location || isLibrarySection(location)) {
         return of(true);
      }

      const parent = this.folderEntry(parentPath(location));

      if(!parent) {
         return of(false);
      }

      return this.folders.children(parent).pipe(
         map(nodes => nodes.some(node => libraryLocation(node.data?.path) === location)),
         catchError(() => of(false)));
   }

   private nearestExisting(location: string): Observable<string> {
      const up = parentPath(location);

      if(!up || isLibrarySection(up)) {
         return of(up);
      }

      return this.exists(up).pipe(
         switchMap(exists => exists ? of(up) : this.nearestExisting(up)));
   }

   browse(location: string): Observable<RootPageListing<DataSourceInfo>> {
      const done = (resolved: string, list: LibraryRowInfo[]): RootPageListing<DataSourceInfo> => ({
         resolved,
         list,
         chain: this.chainOf(resolved),
         root: !resolved,
         canCreate: true
      });
      const nearest = () => this.nearestExisting(location).pipe(
         switchMap(near => this.browse(near)));

      // the root is only shown to a user who reads neither section
      if(!location) {
         return this.list("").pipe(map(list => done("", list)));
      }

      return this.list(location).pipe(
         switchMap(list => {
            // a folder that is not known (never listed) is gone
            if(list == null) {
               return nearest();
            }

            // an empty answer does not tell a folder without children from a folder that is
            // gone: the parent's listing does
            if(list.length === 0 && !isLibrarySection(location)) {
               return this.exists(location).pipe(
                  switchMap(exists => exists ? of(done(location, list)) : nearest()));
            }

            return of(done(location, list));
         }),
         // a section is always there: its failure is a load error, not a folder that is gone
         catchError(error => isLibrarySection(location) ?
            throwError(() => error) : nearest()));
   }

   /** A name search of the whole section the shown folder is in, subfolders included. */
   search(query: string, location: string): Observable<DataSourceInfo[]> {
      return this.listAll(location.split("/")[0])
         .pipe(map(rows => filterByName(rows, query)));
   }

   /** Every row below a folder; a subfolder that cannot be listed adds nothing. */
   private listAll(location: string): Observable<LibraryRowInfo[]> {
      return this.list(location).pipe(switchMap(rows => {
         const folders = (rows ?? []).filter(row => row.kind === "styleFolder");

         if(folders.length === 0) {
            return of(rows ?? []);
         }

         return forkJoin(folders.map(folder => this.listAll(folder.path).pipe(
            catchError(() => of(<LibraryRowInfo[]> [])))))
            .pipe(map(below => rows.concat(...below)));
      }));
   }

   // ---- row facts ----------------------------------------------------------------------

   toolbar(location: string): RootPageToolbar {
      if(!location) {
         return { newFolder: false, newLabel: null };
      }

      if(location === TABLE_STYLE_LOCATION) {
         return { newFolder: true, newLabel: "_#(js:New Table Style)" };
      }

      if(location === SCRIPT_LOCATION) {
         return { newFolder: false, newLabel: "_#(js:New Script Function)" };
      }

      // inside a style folder: the tree offers New Table Style only on the Table Styles row
      return { newFolder: true, newLabel: null };
   }

   /** The tabs of the page: the sections the user may read, Table Styles first. */
   sections(): Observable<RootPageSection[]> {
      return this.list("").pipe(map(rows => [TABLE_STYLE_LOCATION, SCRIPT_LOCATION]
         .filter(path => rows.some(row => row.path === path))
         .map(path => ({
            path,
            label: sectionName(path),
            searchLabel: path === TABLE_STYLE_LOCATION ?
               "_#(js:Search table styles)" : "_#(js:Search scripts)"
         }))));
   }

   locationLabel(path: string): string {
      const [section, ...folders] = path.split("/");
      return [sectionName(section), ...folders].join(" / ");
   }

   searchAt(location: string): boolean {
      return !!location;
   }

   rowIcon(info: DataSourceInfo): string {
      return (<LibraryRowInfo> info).iconClass;
   }

   kindOf(info: DataSourceInfo): string {
      return info.type?.label;
   }

   itemsOf(info: DataSourceInfo): number | null {
      return (<LibraryRowInfo> info).items;
   }

   loadDetails(info: DataSourceInfo, changed: () => void): void {
      const row = <LibraryRowInfo> info;

      if(row.items != null || row.itemsRequested || !row.entry) {
         return;
      }

      row.itemsRequested = true;
      this.folders.children(row.entry).subscribe({
         next: nodes => {
            row.items = nodes.filter(node => !!node.data).length;
            changed();
         },
         error: () => {}
      });
   }

   // ---- actions ------------------------------------------------------------------------

   /** The entry of a row, as the server listed it. */
   entryOf(info: DataSourceInfo): AssetEntry {
      const row = <LibraryRowInfo> info;
      return row.entry ?? this.known.get(info.path);
   }

   /** New Table Style and New Script Function: Composer opens the editor as the tree does. */
   newItem(location: string): void {
      if(location === TABLE_STYLE_LOCATION) {
         this.service.requestNewTableStyle();
      }
      else if(location === SCRIPT_LOCATION) {
         this.service.requestNewScript();
      }
   }

   openEditor(info: DataSourceInfo, _parent: string): void {
      const row = <LibraryRowInfo> info;

      if(row.kind === "script") {
         this.service.requestOpenLibraryAsset({ type: "script", assetId: row.entry.identifier });
      }
      else if(row.kind === "style") {
         this.service.requestOpenLibraryAsset({
            type: "tableStyle",
            assetId: row.entry.identifier,
            styleId: row.entry.properties?.["styleID"]
         });
      }
   }

   newFolder(location: string, notify: (message: string) => void, done: () => void): void {
      this.operations.showNewFolderDialog(name => {
         const parent = this.folderEntry(location);

         if(parent) {
            this.operations.sendAddFolderEvent(parent, name, { ...this.context, message: notify },
               done);
         }
      }, "CreateTableStyleFolder");
   }

   rename(info: DataSourceInfo, done: (select?: string) => void): void {
      const row = <LibraryRowInfo> info;
      const entry = this.entryOf(info);

      if(!entry || row.kind === "section") {
         return;
      }

      this.operations.showRenameAssetDialog(info.name, name => {
         if(row.kind === "script") {
            // the tabs that Save As opened carry an id without the script folder
            this.operations.rewriteScriptTabIds(this.context);
         }

         this.operations.renameAsset(entry, name, this.context, {
            done: () => done(parentPath(info.path) ? parentPath(info.path) + "/" + name : name)
         });
      }, row.kind === "script");
   }

   renameFolder(info: DataSourceInfo, done: () => void): void {
      this.rename(info, () => done());
   }

   move(_infos: DataSourceInfo[], _currentLocation: string, _done: () => void,
        _fail: (error: any) => void): void
   {
      // library items are not moved from this page
   }

   moveInto(_infos: DataSourceInfo[], _target: string, _done: () => void): void {
      // rows of this page are not dragged
   }

   delete(infos: DataSourceInfo[], after: (success: boolean, message: string) => void): void {
      const entries = infos.map(info => this.entryOf(info)).filter(entry => !!entry);
      this.operations.deleteAssets(entries, this.context, deleted => {
         if(deleted) {
            after(true, null);
         }
      });
   }

   notifyChanged(): void {
      // the tree follows the composer asset events itself
   }
}
