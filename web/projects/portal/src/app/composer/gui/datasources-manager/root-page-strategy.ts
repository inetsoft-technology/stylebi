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

/** A folder listing in the page's own terms: the strategy maps its server model to this. */
export interface RootPageListing<I> {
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
