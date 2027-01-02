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
import { AssetType } from "../../../../../../../shared/data/asset-type";
import { GuiTool } from "../../../../common/util/gui-tool";
import { TreeNodeModel } from "../../../../widget/tree/tree-node-model";
import { WSInsertLevel } from "../../../data/ws/ws-insert-level";

/**
 * Bug #86266: what the worksheet Insert tab's list shows of an asset tree answer. A row either
 * leads to a further level or is dragged onto the worksheet, which takes worksheets, logical model
 * entities and physical tables and views. Anything else is not listed.
 */
export interface WSInsertItem {
   node: TreeNodeModel;
   label: string;
   icon: string;
   draggable: boolean;
   database: boolean;
   /** Identifier plus data source: a data model folder's identifier names no source. */
   key: string;
   /** Bug #86431: of a search hit, the levels between the open level and the item. */
   ancestors?: WSInsertLevel[];
   /** Of a search hit, the names of those levels. */
   location?: string[];
   /** Of a search hit, the product's name of what it is. */
   kind?: string;
}

/** Bug #86431: a hit of the search endpoint. */
export interface WSInsertSearchHit {
   node: TreeNodeModel;
   ancestors: WSInsertLevel[];
}

const LEVEL_TYPES: string[] = [
   AssetType.DATA_SOURCE_FOLDER, AssetType.DATA_SOURCE, AssetType.LOGIC_MODEL,
   AssetType.DATA_MODEL_FOLDER, AssetType.PHYSICAL_FOLDER, AssetType.FOLDER
];

const DRAG_TYPES: string[] = [AssetType.TABLE, AssetType.PHYSICAL_TABLE, AssetType.WORKSHEET];

export function isDatabase(entry: any): boolean {
   return entry?.type === AssetType.DATA_SOURCE && entry.properties?.["datasource.type"] === "jdbc";
}

/** The rows of the level `parent` (none at the top) for the children the server sent. */
export function toInsertItems(children: TreeNodeModel[], parent: WSInsertLevel,
                              worksheetId: string): WSInsertItem[]
{
   const items = (children || []).filter(node => isListed(node, worksheetId))
      .map(node => toInsertItem(node));

   // inside a database: its data models first, then Tables, Views and Synonyms
   if(parent?.entry.type === AssetType.DATA_SOURCE) {
      const isModel = (item: WSInsertItem) => item.node.data.type === AssetType.LOGIC_MODEL ||
         item.node.data.type === AssetType.DATA_MODEL_FOLDER;
      return [...items.filter(isModel), ...items.filter(item => !isModel(item))];
   }

   return items;
}

/** The rows of the search hits, filtered as a level's rows are. */
export function toInsertHits(hits: WSInsertSearchHit[], worksheetId: string): WSInsertItem[] {
   return (hits || []).filter(hit => isListed(hit.node, worksheetId)).map(hit => ({
      ...toInsertItem(hit.node),
      ancestors: hit.ancestors,
      location: hit.ancestors.map(ancestor => ancestor.label),
      kind: kindName(hit.node.data)
   }));
}

function isListed(node: TreeNodeModel, worksheetId: string): boolean {
   const entry = node.data;

   // a tabular source cannot be dropped and has nothing under it, cubes are not offered
   if(entry?.type === AssetType.DATA_SOURCE && !isDatabase(entry) ||
      entry?.properties?.["entryName"] === "cubeRoot")
   {
      return false;
   }

   // the server refuses a worksheet dropped on itself
   if(entry?.type === AssetType.WORKSHEET && entry.identifier === worksheetId) {
      return false;
   }

   return LEVEL_TYPES.includes(entry?.type) || DRAG_TYPES.includes(entry?.type);
}

function kindName(entry: any): string {
   switch(entry.type) {
   case AssetType.WORKSHEET:
      return "_#(js:composer.ws.insert.kind.worksheet)";
   case AssetType.TABLE:
      return "_#(js:Entity)";
   case AssetType.PHYSICAL_TABLE:
      return entry.properties?.["__table_type__"] === "VIEW" ? "_#(js:View)" : "_#(js:Table)";
   case AssetType.DATA_SOURCE:
      return "_#(js:Data Source)";
   case AssetType.DATA_SOURCE_FOLDER:
      return "_#(js:Data Source Folder)";
   case AssetType.DATA_MODEL_FOLDER:
      return "_#(js:composer.ws.insert.kind.dataModelFolder)";
   case AssetType.LOGIC_MODEL:
      return "_#(js:Logical Model)";
   case AssetType.PHYSICAL_FOLDER:
      return "_#(js:Schema)";
   default:
      return "_#(js:Folder)";
   }
}

function toInsertItem(node: TreeNodeModel): WSInsertItem {
   const type = node.data.type;

   return {
      node,
      label: node.alias || node.label,
      icon: type === AssetType.DATA_MODEL_FOLDER ? "folder-icon"
         : GuiTool.getTreeNodeIconClass(node, "").trim(),
      draggable: DRAG_TYPES.includes(type),
      database: isDatabase(node.data),
      key: node.data.identifier + "\n" + (node.data.properties?.["prefix"] || "")
   };
}
