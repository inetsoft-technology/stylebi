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
import {
   DataSourceBrowserModel
} from "../../../portal/data/data-datasource-browser/data-source-browser-model";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DataSourceStatus } from "../../../portal/data/model/data-source-status";
import {
   SearchDataSourceResultsModel
} from "../../../portal/data/model/search-data-source-results-model";
import { DataModelEntry } from "../../services/datasource-models.service";

/**
 * What the shared root page (the table, the selection, the menus, the panel, the keyboard and the
 * message line) asks of the kind of asset it lists. The data source strategy is the only
 * implementation of step 1; the worksheet, dashboard and library strategies of the following
 * steps provide the same token. Everything that talks to the server about the listed assets, or
 * opens the editor of one, sits behind this interface; the page keeps all state and every
 * decision about how it looks.
 *
 * The callbacks are the page's reactions: `done` reloads the page and tells the sidebar, `fail`
 * and `notify` show the message line.
 */
export interface RootPageStrategy {
   /** The listing of a folder; an empty path is the root. */
   browse(path: string): Observable<DataSourceBrowserModel>;
   /** The search below a folder; an empty path is the root. */
   search(query: string, path: string): Observable<SearchDataSourceResultsModel>;
   /** The status of each path in order; `live` runs a connection test, otherwise the saved one. */
   statuses(paths: string[], live: boolean): Observable<DataSourceStatus[]>;
   /** The children of a database row. */
   listChildren(key: string, vpmAvailable: boolean): Observable<DataModelEntry[]>;
   refreshMetadata(path: string): Observable<any>;

   /** New Folder: the name dialog, then the add request. */
   newFolder(parentPath: string, notify: (message: string) => void, done: () => void): void;
   renameFolder(info: DataSourceInfo, done: () => void): void;
   /** The move dialogs of a selection to a folder chosen in them. */
   move(infos: DataSourceInfo[], currentPath: string, done: () => void,
        fail: (error: any) => void): void;
   /** Drag and drop onto a folder: the duplicate check, the confirmation, the move. */
   moveInto(infos: DataSourceInfo[], target: string, done: () => void): void;
   /** The confirmations and the delete; `after` gets the outcome message. */
   delete(infos: DataSourceInfo[], after: (success: boolean, message: string) => void): void;

   /** The sidebar tree reloads. */
   notifyChanged(): void;
   /** Editor saved events: the page reloads silently. */
   readonly editorSaved: Observable<any>;
   /** The editors and builders the rows open. */
   openEditor(info: DataSourceInfo, parentPath: string): void;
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

export const ROOT_PAGE_STRATEGY = new InjectionToken<RootPageStrategy>("ROOT_PAGE_STRATEGY");
