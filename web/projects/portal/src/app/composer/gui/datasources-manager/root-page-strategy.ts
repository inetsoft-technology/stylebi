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
import { InjectionToken } from "@angular/core";
import { Observable } from "rxjs";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DataSourceStatus } from "../../../portal/data/model/data-source-status";
import { DataModelEntry } from "../../services/datasource-models.service";
import { ComposerTabModel } from "../composer-tab-model";
import { ColumnSet, DATA_SOURCE_COLUMNS } from "./datasources-manager.logic";

/** The texts of a page; each strategy brings its own (the template only shows them). */
export interface RootPageTexts {
   title: string;
   subtitle: string;
   /** The primary button. */
   newLabel: string;
   /** The tip of New and New Folder when the folder cannot be written to. */
   createReason: string;
   searchLabel: string;
   /** The folder the search banner names when the search runs at the root. */
   rootLabel: string;
   /** Shown under the toolbar when the user can look but not create; null: no line. */
   viewOnlyNote: string | null;
   noneTitle: string;
   noneLine: string;
   loadError: string;
   folderEmptyLine: string | null;
   noItemsTitle: string;
   noItemsLine: string;
   noAccessTitle: string;
   noAccessLine: string;
   /** A line under the search box inside a folder (a name filter of the shown folder); null: none. */
   searchNote?: string | null;
}

/** What differs between the pages in what they show; the strategies carry one each. */
export interface RootPageProfile {
   kind: "dataSource" | "worksheet" | "dashboard" | "library";
   texts: RootPageTexts;
   columns: ColumnSet;
   /** The header of the column with the id "created". */
   dateHeader: string;
   /** The page offers Move (bulk bar, folder actions, drag); absent: yes. */
   canMove?: boolean;
   /** The empty state of the root has the New button; absent: yes. */
   emptyButton?: boolean;
   /** A search shows the "Search results" banner; absent: yes (false: a name filter only). */
   searchBanner?: boolean;
   /** The rows are selected one at a time, with no checkbox column and no bulk bar; absent: yes. */
   selection?: boolean;
}

/** The buttons of the toolbar of a page that builds its own (the Library): after Refresh. */
export interface RootPageToolbar {
   /** New Folder is offered in the shown folder. */
   newFolder: boolean;
   /** The label of the creating button of the shown folder; null: none. */
   newLabel: string | null;
}

export const DATA_SOURCE_PROFILE: RootPageProfile = {
   kind: "dataSource",
   columns: DATA_SOURCE_COLUMNS,
   dateHeader: "_#(js:Created)",
   selection: false,
   texts: {
      title: "_#(js:Data Sources)",
      subtitle: "_#(js:Connect, test and organize the data sources your worksheets and dashboards use.)",
      newLabel: "_#(js:New data source)",
      createReason: "_#(js:You don't have permission to create data sources here)",
      searchLabel: "_#(js:Search data sources)",
      rootLabel: "_#(js:Data Sources)",
      viewOnlyNote: "_#(js:You can view data sources here but not create them. Ask an administrator for access.)",
      noneTitle: "_#(js:Select a data source)",
      noneLine: "_#(js:See its connection status and details here.)",
      loadError: "_#(js:Could not load data sources)",
      folderEmptyLine: "_#(js:Create a data source or move one here.)",
      noItemsTitle: "_#(js:No data sources yet)",
      noItemsLine: "_#(js:Connect a database or file to start building worksheets.)",
      noAccessTitle: "_#(js:No data sources you can access)",
      noAccessLine: "_#(js:Ask an administrator for access.)"
   }
};

/** A top-level part of a page that shows one at a time, as a tab (the Library). */
export interface RootPageSection {
   /** The folder path of the section. */
   path: string;
   label: string;
   searchLabel: string;
}

/** What a page gives the strategy of the world around it: the open tabs and where to report. */
export interface RootPageHost {
   openTabs(): ComposerTabModel[];
   closeTab(tab: ComposerTabModel): void;
   /** The message line of the page. */
   message(text: string): void;
}

/** What the panel shows of an asset's content, loaded when the asset is selected. */
export interface RootPageSummary {
   loading: boolean;
   usedBy: { name: string, path: string, icon: string }[];
   /** The first fields; `fieldCount` is the number of all of them. */
   fields: { name: string, type: string }[];
   fieldCount: number;
}

/** A folder listing in the page's own terms: the strategy maps its server model to this. */
export interface RootPageListing<I> {
   /**
    * The folder the rows belong to, when the server answered for another folder than the
    * requested one (the shown folder was deleted or renamed: the chain is shortened).
    */
   resolved?: string;
   /** The rows of the folder, folders included. */
   list: I[];
   /** The breadcrumb chain of the folder; it may start with an unnamed root. */
   chain: I[];
   root: boolean;
   /** New folder / new asset is permitted here. */
   canCreate: boolean;
   /** VPMs are offered; only a strategy with models sets it. */
   vpmAvailable?: boolean;
}

/**
 * What the shared root page (the table, the selection, the menus, the panel, the keyboard and the
 * message line) asks of the kind of asset it lists, `I` being the info of one row. Everything
 * that talks to the server about the listed assets sits behind this interface; the page keeps
 * all state and every decision about how it looks. This part is what every strategy implements
 * (data sources now; worksheets, dashboards and the library in the following steps).
 *
 * The callbacks are the page's reactions: `done` reloads the page and tells the sidebar, `fail`
 * and `notify` show the message line.
 */
export interface RootPageStrategy<I = DataSourceInfo> {
   /** What the page shows; the Data Sources profile when absent. */
   readonly profile?: RootPageProfile;
   /** The page connects the strategy to its open tabs and message line. */
   attach?(host: RootPageHost): void;
   /** The primary button; a strategy without data source capabilities must have it. */
   newItem?(parentPath: string): void;
   /** Rename of a row of any kind; absent: renameFolder. `done` gets the key to select. */
   rename?(info: I, done: (select?: string) => void): void;
   /** Open a row's detail view ("Show Info" of a worksheet). */
   showInfo?(info: I): void;
   /** The second way to open a row ("Open in Metadata mode" of a dashboard). */
   openAlternate?(info: I): void;
   /** The icon class of a row. */
   rowIcon?(info: I): string;
   /** The row is the Private folder: it is first, inert and has the note. */
   isPrivate?(info: I): boolean;
   /** The text of the date column of a row; the date that column sorts by. */
   dateText?(info: I): string;
   dateOf?(info: I): number;
   /** The text of the panel "Created" line. */
   createdText?(info: I): string;
   /** The toolbar of the shown folder (a page whose buttons depend on the folder). */
   toolbar?(path: string): RootPageToolbar;
   /** The tabs of the page; absent: none, the page opens at the root. */
   sections?(): Observable<RootPageSection[]>;
   /** The search box is offered in the shown folder; absent: always. */
   searchAt?(path: string): boolean;
   /** The kind word and the number of items of a row, for the panel; null: not known. */
   kindOf?(info: I): string;
   itemsOf?(info: I): number | null;
   /** The panel shows a folder: the strategy loads what the row does not carry; `changed` redraws. */
   loadDetails?(info: I, changed: () => void): void;
   /**
    * The panel shows an asset: a strategy with these two loads its summary; `changed` redraws.
    * A null summary (not loaded, or the request failed) shows nothing.
    */
   loadSummary?(info: I, changed: () => void): void;
   summaryOf?(info: I): RootPageSummary | null;
   /** The folder path shown in the panel and the Location column of a row. */
   locationOf?(info: I): string;
   /** The display of a location path (the Private folder's path is not its name). */
   locationLabel?(path: string): string;

   /** The listing of a folder; an empty path is the root. */
   browse(path: string): Observable<RootPageListing<I>>;
   /** The search below a folder; an empty path is the root. */
   search(query: string, path: string): Observable<I[]>;

   /** New Folder: the name dialog, then the add request. */
   newFolder(parentPath: string, notify: (message: string) => void, done: () => void): void;
   renameFolder(info: I, done: () => void): void;
   /** The move dialogs of a selection to a folder chosen in them. */
   move(infos: I[], currentPath: string, done: () => void, fail: (error: any) => void): void;
   /** Drag and drop onto a folder: the duplicate check, the confirmation, the move. */
   moveInto(infos: I[], target: string, done: () => void): void;
   /** The confirmations and the delete; `after` gets the outcome message. */
   delete(infos: I[], after: (success: boolean, message: string) => void): void;

   /** The sidebar tree reloads. */
   notifyChanged(): void;
   /** The editor of a row opens. */
   openEditor(info: I, parentPath: string): void;
   /** An editor saved: the page reloads silently. Optional, a strategy without editors omits it. */
   readonly editorSaved?: Observable<any>;
}

/**
 * What only the data source strategy offers: connection status and test, the model and VPM
 * children of a database, the data source builders and New Query. The page narrows to it with
 * {@link hasDataSourceCapabilities}; other strategies do not implement it.
 */
export interface DataSourceCapabilities {
   /** The status of each path in order; `live` runs a connection test, otherwise the saved one. */
   statuses(paths: string[], live: boolean): Observable<DataSourceStatus[]>;
   /** The children of a database row. */
   listChildren(key: string, vpmAvailable: boolean): Observable<DataModelEntry[]>;
   refreshMetadata(path: string): Observable<any>;
   openListing(parentPath: string): void;
   openModel(entry: DataModelEntry): void;
   newDataModel(database: string): void;
   openModelBrowser(database: string): void;
   openVpmBrowser(database: string): void;
   newLogicalModel(entry: DataModelEntry): void;
   createExtended(entry: DataModelEntry): void;
   renameModel(entry: DataModelEntry, done: (newName?: string) => void): void;
   deleteModel(entry: DataModelEntry, done: () => void): void;
   newQuery(info: DataSourceInfo): void;
}

export function hasDataSourceCapabilities(strategy: any): strategy is DataSourceCapabilities {
   return !!strategy && typeof strategy.statuses === "function"
      && typeof strategy.listChildren === "function";
}

export const ROOT_PAGE_STRATEGY = new InjectionToken<RootPageStrategy<any>>("ROOT_PAGE_STRATEGY");
