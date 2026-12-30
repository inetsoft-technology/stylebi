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
/**
 * The "Data Model" group of a database in the Composer tree (#85941). The server lists the
 * logical models of a database beside its table folders; the group moves them under one node
 * and adds the physical views and VPMs, which only exist on the client side of the tree.
 */
import { forkJoin, Observable, of } from "rxjs";
import { catchError, map } from "rxjs/operators";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { DataModelEntry } from "../../services/datasource-models.service";

/** The entry property of a node the server does not know: the group, a view and a VPM. */
export const CLIENT_NODE = "clientNode";

export function isClientNode(entry: AssetEntry): boolean {
   return entry?.properties?.[CLIENT_NODE] === "true";
}

/** A physical view or VPM row of the group. */
export function isClientModel(entry: AssetEntry): boolean {
   return isClientNode(entry) &&
      (entry.type === AssetType.PARTITION || entry.type === AssetType.VPM);
}

function isDatabase(node: TreeNodeModel): boolean {
   const entry: AssetEntry = node?.data;
   return !!entry && entry.scope === AssetConstants.QUERY_SCOPE &&
      entry.type === AssetType.DATA_SOURCE && entry.properties?.["datasource.type"] === "jdbc";
}

function clientEntry(type: AssetType, typeCode: number, database: string,
                     name: string): AssetEntry
{
   const path = database + "/" + name;

   return <AssetEntry> <any> {
      scope: AssetConstants.QUERY_SCOPE, type, path,
      identifier: `${AssetConstants.QUERY_SCOPE}^${typeCode}^__NULL__^${path}^dataModel`,
      properties: { [CLIENT_NODE]: "true", prefix: database, source: name },
      folder: type === AssetType.PHYSICAL_FOLDER
   };
}

function viewOrVpmNode(model: DataModelEntry, database: string): TreeNodeModel {
   const view = model.kind === "physicalView";

   // no dragName: neither can be dragged into a worksheet
   return {
      label: model.name, leaf: true, icon: view ? "partition-icon" : "vpm-icon",
      data: clientEntry(view ? AssetType.PARTITION : AssetType.VPM,
                        view ? 4194309 : 16777220, database, model.name)
   };
}

/** A logical model, or a data model folder, which the server nests its models under. */
function isLogicalMember(node: TreeNodeModel): boolean {
   return node.data?.type === AssetType.LOGIC_MODEL ||
      node.data?.type === AssetType.DATA_MODEL_FOLDER;
}

function withModelIcon(node: TreeNodeModel): TreeNodeModel {
   return node.data.type === AssetType.LOGIC_MODEL ?
      { ...node, icon: "logical-model-icon" } :
      { ...node, children: node.children?.map(withModelIcon) };
}

/**
 * The children of a database with its models in one group, first. A database with no model
 * keeps its children. `previous` holds the last group of each database, to keep it open.
 */
export function groupModels(database: string, children: TreeNodeModel[],
                            models: DataModelEntry[],
                            previous: Map<string, TreeNodeModel>): TreeNodeModel[]
{
   const logical = children.filter(isLogicalMember).map(withModelIcon);
   const views = models.filter(m => m.kind === "physicalView")
      .map(m => viewOrVpmNode(m, database));
   const vpms = models.filter(m => m.kind === "vpm").map(m => viewOrVpmNode(m, database));
   const members = [...views, ...logical, ...vpms];

   if(members.length === 0) {
      return children;
   }

   const group: TreeNodeModel = {
      label: "_#(js:Data Model)", leaf: false, icon: "db-model-icon",
      expanded: !!previous.get(database)?.expanded, children: members,
      data: clientEntry(AssetType.PHYSICAL_FOLDER, 0, database, "__dataModel__")
   };
   previous.set(database, group);

   return [group, ...children.filter(c => !isLogicalMember(c))];
}

/**
 * Group the models of every database that came with its children: `node` itself and any
 * descendant of the children the server sent (a reopened or a searched branch).
 *
 * A database with no table or logical model the user can see still has views and VPMs, so an
 * empty child list counts once it was loaded: `node`'s own, an expanded descendant's, and
 * every descendant's when the whole branch was loaded (`loadAll`).
 */
export function decorateDataModels(
   node: TreeNodeModel, children: TreeNodeModel[],
   list: (database: string) => Observable<DataModelEntry[]>,
   previous: Map<string, TreeNodeModel>, loadAll: boolean = false): Observable<TreeNodeModel[]>
{
   const nested = (children || [])
      .filter(c => c.children?.length > 0 || isDatabase(c) && (loadAll || c.expanded))
      .map(child => decorateDataModels(child, child.children || [], list, previous, loadAll)
         .pipe(map(result => {
            child.children = result;
            return result;
         })));
   const own = isDatabase(node) && !!children ?
      list(node.data.path).pipe(catchError(() => of(<DataModelEntry[]> []))) : null;

   if(!own && nested.length === 0) {
      return of(children);
   }

   return forkJoin([own ?? of(null), nested.length ? forkJoin(nested) : of([])]).pipe(
      map(([models]) => models ?
         groupModels(node.data.path, children, models, previous) : children));
}
