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
import { Tool } from "../../../../../shared/util/tool";

import { AssetEntry } from "../../../../../shared/data/asset-entry";

/**
 * The data source editor pages that Composer can host as a workspace tab. Each kind is the
 * editor that the Portal data tab shows on the route of the same name.
 */
export type DatasourceEditorKind = "datasource" | "database" | "xmla" | "listing" | "physicalView" |
   "logicalModel" | "vpm" | "modelBrowser" | "vpmBrowser" | "assetInfo";

/** The route-style input of an editor: the parameters its Portal route would carry. */
export interface DatasourceEditorRequest {
   kind: DatasourceEditorKind;
   /** Path and matrix parameters, named and encoded as on the Portal routes. */
   params: { [name: string]: string };
   queryParams?: { [name: string]: string };
}

/**
 * What a caller (the Data Sources manager) gives to open an editor. All values are plain, not
 * encoded.
 */
export interface DatasourceEditorOptions {
   kind: DatasourceEditorKind;
   /** The path of the data source or database to edit. */
   path?: string;
   /** The folder of a new data source or database, or of the listing chooser. */
   parentPath?: string;
   /** A new data source created from a type (datasource only). */
   datasourceType?: string;
   /** A new data source created from a listing. */
   listingName?: string;
   /** The database path (models, model browser, VPM browser). */
   database?: string;
   /** The physical view of a logical model. */
   physicalView?: string;
   /** The name of the physical view, logical model or VPM. */
   name?: string;
   /** The model being extended, when the model is an additional-connection one. */
   parent?: string;
   /** True to create the model (the name comes from the creation dialog). */
   create?: boolean;
   description?: string;
   folder?: string;
   connection?: string;
   /** The info tab: the scope of a worksheet, and whether it describes a worksheet or a logical model. */
   scope?: number;
   assetType?: "worksheet" | "logicalModel" | "physicalTable" | "dashboard";
   /** The info tab of a database table: its tree entry. */
   entry?: AssetEntry;
}

/** What leaving an editor page means to the host. */
export type DatasourceEditorNavigation =
   { type: "exit" } | { type: "open", request: DatasourceEditorRequest };

/** The key of the one shared Info tab. */
export const INFO_TAB_KEY = "info";

/** What an info request describes: the path that closing or opening that item matches. */
export function infoTargetPath(request: DatasourceEditorRequest): string | null {
   if(request?.kind !== "assetInfo") {
      return null;
   }

   const path = dec(request.params.path);
   return request.params.assetType === "dashboard" ?
      dashboardInfoKey(Number(request.params.scope), path) : path;
}

/** A dashboard may have the path of a worksheet, so its Info tab is matched by this key. */
export function dashboardInfoKey(scope: number, path: string): string {
   return "dashboard:" + scope + ":" + path;
}

export const DATA_ROUTE_PREFIX = ["portal", "tab", "data", "datasources"];

const enc = (value: string): string => Tool.byteEncode(value ?? "");
const dec = (value: string): string => Tool.byteDecode(value ?? "");

/** Turn caller options into the route-style request the editors read. */
export function buildDatasourceEditorRequest(options: DatasourceEditorOptions): DatasourceEditorRequest {
   const params: { [name: string]: string } = {};
   const queryParams: { [name: string]: string } = {};

   const model = () => {
      if(options.create) {
         params.create = "true";
         params.desc = options.description ?? "";
      }

      if(options.folder != null) {
         params.folder = options.folder;
      }

      if(options.parent) {
         params.parent = enc(options.parent);
      }

      if(options.connection) {
         params.connection = options.connection;
      }
   };

   switch(options.kind) {
   case "datasource":
   case "database":
   case "xmla":
      if(options.path != null) {
         params.datasourcePath = enc(options.path);
         params.databasePath = params.datasourcePath;
      }
      else {
         params.parentPath = options.parentPath ?? "";
      }

      if(options.datasourceType) {
         params.datasourceType = options.datasourceType;
      }

      if(options.listingName) {
         params.listingName = options.listingName;
      }

      break;
   case "listing":
      params.parentPath = options.parentPath ?? "";
      break;
   case "physicalView":
      params.databasePath = enc(options.database);
      params.physicalName = enc(options.name);
      model();
      break;
   case "logicalModel":
      params.databasePath = enc(options.database);
      params.physicalModelName = enc(options.physicalView);
      params.logicalModelName = enc(options.name);
      model();
      break;
   case "vpm":
      params.vpmPath = enc(options.database) + "/" + enc(options.name);
      model();
      break;
   case "modelBrowser":
      queryParams.databaseName = options.database;

      if(options.folder) {
         queryParams.folderName = options.folder;
      }

      break;
   case "vpmBrowser":
      params.databaseName = enc(options.database);
      break;
   case "assetInfo":
      params.assetType = options.assetType ?? "worksheet";
      params.path = enc(options.path ?? "");
      params.scope = options.scope == null ? "" : String(options.scope);
      params.name = enc(options.name ?? "");
      params.database = enc(options.database ?? "");
      params.physicalView = enc(options.physicalView ?? "");

      if(options.entry) {
         params.entry = enc(JSON.stringify(options.entry));
      }

      break;
   }

   return { kind: options.kind, params, queryParams };
}

/**
 * Read navigation commands of the Portal router (<code>["/portal/tab/data/datasources/..."]</code>
 * with optional matrix parameters and query parameters) the way the Portal routes would.
 */
export function parseDatasourceEditorNavigation(
   commands: any[], queryParams?: { [name: string]: any }): DatasourceEditorNavigation | null
{
   const segments: string[] = [];
   const matrix: { [name: string]: string } = {};

   commands.forEach((command, index) => {
      if(typeof command === "string") {
         if(index === 0) {
            segments.push(...command.split("/").filter(s => s.length > 0));
         }
         else {
            segments.push(command);
         }
      }
      else if(command != null && typeof command === "object") {
         Object.keys(command).filter(key => command[key] != null)
            .forEach(key => matrix[key] = String(command[key]));
      }
      else if(command != null) {
         segments.push(String(command));
      }
   });

   if(segments[0] === "datasources") {
      // relative to the data tab, as the listing chooser navigates
      segments.unshift(...DATA_ROUTE_PREFIX.slice(0, 3));
   }

   if(DATA_ROUTE_PREFIX.some((name, i) => segments[i] !== name)) {
      return null;
   }

   const rest = segments.slice(DATA_ROUTE_PREFIX.length);
   const query: { [name: string]: string } = {};

   Object.keys(queryParams || {}).forEach(key => {
      if(queryParams[key] != null) {
         query[key] = String(queryParams[key]);
      }
   });

   const open = (kind: DatasourceEditorKind, params: { [name: string]: string }) => ({
      type: "open" as const,
      request: <DatasourceEditorRequest> { kind, params: { ...params, ...matrix }, queryParams: query }
   });

   if(rest.length === 0) {
      return { type: "exit" };
   }

   const [first, second, third, fourth] = rest;

   if(first === "listing" && rest.length <= 2) {
      return open("listing", { parentPath: second ?? "" });
   }

   if(first === "databaseModels") {
      return open("modelBrowser", {});
   }

   if(first === "datasource") {
      if(second === "new" && rest.length === 4) {
         return open("datasource", { datasourceType: third, parentPath: fourth });
      }

      if(second === "listing" && rest.length === 4) {
         return open("datasource", { listingName: third, parentPath: fourth });
      }

      if(second === "xmla" && third === "new") {
         return open("xmla", { parentPath: fourth });
      }

      if(second === "xmla" && third === "edit") {
         return open("xmla", { datasourcePath: fourth });
      }

      return open("datasource", { datasourcePath: second });
   }

   if(first === "database") {
      if(second === "new") {
         return open("database", { parentPath: third });
      }

      if(second === "listing" && rest.length === 4) {
         return open("database", { listingName: third, parentPath: fourth });
      }

      if(second === "vpms") {
         return open("vpmBrowser", { databaseName: third });
      }

      if(second === "vpm") {
         return open("vpm", { vpmPath: third });
      }

      if(third === "physicalModel" && rest.length === 4) {
         return open("physicalView", { databasePath: second, physicalName: fourth });
      }

      if(third === "physicalModel" && rest[4] === "logicalModel") {
         return open("logicalModel", {
            databasePath: second, physicalModelName: fourth, logicalModelName: rest[5]
         });
      }

      if(rest.length === 2) {
         return open("database", { databasePath: second });
      }
   }

   return null;
}

/** Identity and label of an editor tab, from the request that opened it. */
export interface DatasourceEditorDescriptor {
   /** One tab per key. Null for a new data source, which gets a generated key. */
   key: string | null;
   label: string;
   /** The database of a model page, to tell same-named models apart. */
   database?: string;
}

function lastSegment(path: string): string {
   const index = path ? path.lastIndexOf("/") : -1;
   return index < 0 ? path : path.substring(index + 1);
}

export function describeDatasourceEditor(request: DatasourceEditorRequest): DatasourceEditorDescriptor {
   const p = request.params;
   const q = request.queryParams || {};

   switch(request.kind) {
   case "datasource":
   case "xmla":
      return p.datasourcePath
         ? { key: "source:" + dec(p.datasourcePath), label: lastSegment(dec(p.datasourcePath)) }
         : { key: null, label: "_#(js:New Data Source)" };
   case "database":
      return p.databasePath
         ? { key: "source:" + dec(p.databasePath), label: lastSegment(dec(p.databasePath)) }
         : { key: null, label: "_#(js:New Database)" };
   case "listing":
      return { key: "listing:" + (p.parentPath || ""), label: "_#(js:New Data Source)" };
   case "physicalView": {
      const database = dec(p.databasePath);
      const name = dec(p.physicalName);
      return { key: "pv:" + database + "|" + name + "|" + dec(p.parent), label: name, database };
   }
   case "logicalModel": {
      const database = dec(p.databasePath);
      const name = dec(p.logicalModelName);
      return {
         key: "lm:" + database + "|" + dec(p.physicalModelName) + "|" + name + "|" + dec(p.parent),
         label: name, database
      };
   }
   case "vpm": {
      const path = dec(p.vpmPath);
      const index = path.lastIndexOf("/");
      const database = index < 0 ? "" : path.substring(0, index);
      const name = index < 0 ? path : path.substring(index + 1);
      return { key: "vpm:" + database + "|" + name, label: name, database };
   }
   case "modelBrowser": {
      const database = dec(q.databaseName);
      return { key: "mb:" + database, label: database + " - _#(js:Data Model)", database };
   }
   case "vpmBrowser": {
      const database = dec(p.databaseName);
      return { key: "vb:" + database, label: database + " - _#(js:VPM)", database };
   }
   case "assetInfo":
      // one shared Info tab; a later click changes what it shows
      return { key: INFO_TAB_KEY, label: "_#(js:Info)" };
   }

   return { key: null, label: "" };
}

/** The kinds of data model that a manager rename or delete changes. */
export type DatasourceModelKind = "physicalView" | "logicalModel" | "vpm";

/** A model of a database that was renamed (newName set) or deleted (newName null). */
export interface DatasourceModelChange {
   kind: DatasourceModelKind;
   database: string;
   name: string;
   newName?: string | null;
}

/**
 * The request of an open model editor after a rename, or null when the rename does not
 * touch it. A renamed physical view also retargets the logical models built on it and its
 * extended views, and a renamed logical model its extended models.
 */
export function retargetDatasourceEditorRequest(
   request: DatasourceEditorRequest, change: DatasourceModelChange): DatasourceEditorRequest | null
{
   const p = request.params;
   const params = { ...p };
   let changed = false;
   const swap = (field: string): void => {
      if(dec(params[field]) === change.name) {
         params[field] = enc(change.newName);
         changed = true;
      }
   };

   if(change.kind === "physicalView" && request.kind === "physicalView" &&
      dec(p.databasePath) === change.database)
   {
      swap("physicalName");
      swap("parent");
   }
   else if(change.kind === "physicalView" && request.kind === "logicalModel" &&
      dec(p.databasePath) === change.database)
   {
      swap("physicalModelName");
   }
   else if(change.kind === "logicalModel" && request.kind === "logicalModel" &&
      dec(p.databasePath) === change.database)
   {
      swap("logicalModelName");
      swap("parent");
   }
   else if(change.kind === "vpm" && request.kind === "vpm" &&
      dec(p.vpmPath) === change.database + "/" + change.name)
   {
      params.vpmPath = enc(change.database) + "/" + enc(change.newName);
      changed = true;
   }

   return changed ? { ...request, params } : null;
}

/**
 * Whether an open model editor shows a model that a delete removed: the model itself or, for a
 * physical view or logical model, an extended view or model of it.
 */
export function isDatasourceEditorDeleted(
   request: DatasourceEditorRequest, change: DatasourceModelChange): boolean
{
   const p = request.params;

   if(change.kind === "physicalView" && request.kind === "physicalView" &&
      dec(p.databasePath) === change.database)
   {
      return dec(p.parent) === change.name || (!p.parent && dec(p.physicalName) === change.name);
   }

   if(change.kind === "logicalModel" && request.kind === "logicalModel" &&
      dec(p.databasePath) === change.database)
   {
      return dec(p.parent) === change.name || (!p.parent && dec(p.logicalModelName) === change.name);
   }

   return change.kind === "vpm" && request.kind === "vpm" &&
      dec(p.vpmPath) === change.database + "/" + change.name;
}
