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
import { Injectable } from "@angular/core";
import { forkJoin, Observable, of } from "rxjs";
import { map } from "rxjs/operators";
import { Tool } from "../../../../../shared/util/tool";
import { AssetListBrowseModel } from "../../portal/data/model/datasources/database/asset-list-browse-model";
import { DatabaseAsset } from "../../portal/data/model/datasources/database/database-asset";
import {
   DatabaseDataModelBrowserModel
} from "../../portal/data/model/datasources/database/database-data-model-browser-model";
import { DatasourceEditorOptions } from "../data/datasource-editor-request";

const BROWSE_URI = "../api/data/database/dataModel/browse";
const VPM_BROWSE_URI = "../api/data/vpm/browse/";

/** The kinds of data model a database row can show below it. */
export type ModelKind = "physicalView" | "logicalModel" | "vpm";

/** The display order of the kinds below a database. */
export const MODEL_KIND_ORDER: ModelKind[] = ["physicalView", "logicalModel", "vpm"];

/** One physical view, logical model or VPM of a database. */
export interface DataModelEntry {
   kind: ModelKind;
   name: string;
   database: string;
   /** The physical view a logical model is built on. */
   physicalView?: string;
   /** The data model folder, when the model is in one. */
   folder?: string;
   description?: string;
   createdBy?: string;
   createdDate?: number;
   createdDateLabel?: string;
   editable: boolean;
   deletable: boolean;
   asset: DatabaseAsset;
}

/** The three counts of a database row. A null count is unknown. */
export interface ModelCounts {
   views: number | null;
   models: number | null;
   vpms: number | null;
}

/** Turn a server item of the flat browse list or of the VPM list into an entry, or null. */
export function toModelEntry(item: any, database: string): DataModelEntry | null {
   let kind: ModelKind;

   switch(item?.type) {
   case "physical_model":
      kind = "physicalView";
      break;
   case "logical_model":
      kind = "logicalModel";
      break;
   case "vpm":
      kind = "vpm";
      break;
   default:
      // data model folders are not rows
      return null;
   }

   // extended views and models are reached from their base only
   if(item.parentView || item.parentModel) {
      return null;
   }

   return {
      kind, name: item.name, database: item.databaseName || database,
      physicalView: kind === "logicalModel" ? item.physicalModel : undefined,
      folder: item.folderName || undefined, description: item.description,
      createdBy: item.createdBy, createdDate: item.createdDate,
      createdDateLabel: item.createdDateLabel,
      editable: !!item.editable, deletable: !!item.deletable, asset: item
   };
}

/** Physical views, then logical models, then VPMs, each by name ascending. */
export function sortModelEntries(entries: DataModelEntry[]): DataModelEntry[] {
   return entries.slice().sort((a, b) => {
      const kind = MODEL_KIND_ORDER.indexOf(a.kind) - MODEL_KIND_ORDER.indexOf(b.kind);

      if(kind !== 0) {
         return kind;
      }

      return a.name.toLowerCase().localeCompare(b.name.toLowerCase()) ||
         (a.name < b.name ? -1 : a.name > b.name ? 1 : 0);
   });
}

/** The options that open the editor tab of a model. */
export function modelEditorOptions(entry: DataModelEntry): DatasourceEditorOptions {
   switch(entry.kind) {
   case "physicalView":
      return { kind: "physicalView", database: entry.database, name: entry.name,
               folder: entry.folder ?? "" };
   case "logicalModel":
      return { kind: "logicalModel", database: entry.database, physicalView: entry.physicalView,
               name: entry.name, folder: entry.folder ?? "" };
   default:
      return { kind: "vpm", database: entry.database, name: entry.name };
   }
}

/** The data models of a database, from the endpoints the Portal model browsers use. */
@Injectable({
   providedIn: "root"
})
export class DatasourceModelsService {
   constructor(private http: HttpClient) {
   }

   /**
    * All the models of a database, flat (no folders). VPMs are read only when they are offered
    * to the user (enterprise, not a self organization).
    */
   list(database: string, vpmAvailable: boolean): Observable<DataModelEntry[]> {
      const params = new HttpParams().set("database", database).set("flat", "true");
      const models = this.http.get<DatabaseDataModelBrowserModel>(BROWSE_URI, { params })
         .pipe(map(model => (model?.listModel?.items || [])
            .map(item => toModelEntry(item, database)).filter(e => !!e)));
      const vpms: Observable<DataModelEntry[]> = vpmAvailable ?
         this.http.get<AssetListBrowseModel>(
            VPM_BROWSE_URI + Tool.encodeURIComponentExceptSlash(database))
            .pipe(map(model => (model?.items || [])
               .map(item => toModelEntry(item, database)).filter(e => !!e))) :
         of([]);

      return forkJoin([models, vpms]).pipe(
         map(([views, others]) => sortModelEntries(views.concat(others))));
   }
}
