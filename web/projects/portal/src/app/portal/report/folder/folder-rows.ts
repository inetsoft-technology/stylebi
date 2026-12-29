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
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";

export type SortKey = "name" | "modified" | "modifiedBy" | "created";

export interface FolderRow {
   key: string;
   node: TreeNodeModel;
   entry: RepositoryEntry;
   folder: boolean;
   name: string;
   icon: string;
   /** epoch ms; 0 when there is none */
   modified: number;
   created: number;
   modifiedBy: string;
   modifiedLabel: string;
   createdLabel: string;
   hasMenu: boolean;
   href: string;
}

// ignores case, the browser's locale rules, not natural-number order
const collator = new Intl.Collator(undefined, {sensitivity: "accent"});

function compareValue(a: FolderRow, b: FolderRow, key: SortKey): number {
   if(key === "name" || key === "modifiedBy") {
      return collator.compare(a[key], b[key]);
   }

   return a[key] - b[key];
}

/**
 * The rows in the order of a clicked header: folders first, empty values last, rows with equal
 * or empty values by name ascending, all in both directions. With no key, the server's order.
 */
export function sortRows(rows: FolderRow[], key: SortKey, descending: boolean): FolderRow[] {
   if(!key) {
      return rows;
   }

   return rows.slice().sort((a, b) => {
      if(a.folder !== b.folder) {
         return a.folder ? -1 : 1;
      }

      const emptyA = !a[key];
      const emptyB = !b[key];

      if(emptyA !== emptyB) {
         return emptyA ? 1 : -1;
      }

      const result = emptyA ? 0 : compareValue(a, b, key);

      if(result === 0) {
         return collator.compare(a.name, b.name);
      }

      return descending ? -result : result;
   });
}
