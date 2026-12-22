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
import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable, of } from "rxjs";
import { catchError, map } from "rxjs/operators";
import { AssetEntry } from "../../../../../shared/data/asset-entry";
import { AssetType, getTypeId } from "../../../../../shared/data/asset-type";
import { convertToKey } from "../../../../../em/src/app/settings/security/users/identity-id";
import { CurrentUser } from "../../portal/current-user";
import { AssetTreeService } from "../../widget/asset-tree/asset-tree.service";
import { LoadAssetTreeNodesEvent } from "../../widget/asset-tree/load-asset-tree-nodes-event";
import { TreeNodeModel } from "../../widget/tree/tree-node-model";

const CURRENT_USER_URI = "../api/portal/get-current-user";

/** The path of the parent folder inside its scope; "/" for a top-level entry. */
function parentOf(path: string): string {
   const index = (path ?? "").lastIndexOf("/");
   return index <= 0 ? "/" : path.substring(0, index);
}

/**
 * The folders of the asset tree as a page needs them (a dashboard list, the first Save As of a
 * sheet that was opened from a folder): the listing of a folder, whether a folder still exists
 * and a folder entry the server accepts. It makes the tree's own call, `POST asset_tree`, with
 * the entry of the folder as the target.
 */
@Injectable({ providedIn: "root" })
export class AssetFolderService {
   private userKey: string = null;

   constructor(private http: HttpClient, private assetTree: AssetTreeService) {
   }

   /** The login key of the current user, which the entries of the user scope carry. */
   currentUserKey(): Observable<string> {
      if(this.userKey) {
         return of(this.userKey);
      }

      return this.http.get<CurrentUser>(CURRENT_USER_URI).pipe(map(user => {
         this.userKey = convertToKey(user.name);
         return this.userKey;
      }));
   }

   /** A folder entry in the form the server rebuilds from its `identifier`. */
   entryOf(scope: number, type: AssetType, path: string, user: string = null): AssetEntry {
      const folderPath = path || "/";
      return {
         scope, type, user, path: folderPath, alias: null, properties: {}, organization: null,
         folder: true,
         identifier: scope + "^" + getTypeId(type) + "^" + (user ?? "__NULL__") + "^" + folderPath
      };
   }

   /** The children (folders, worksheets, dashboards) of a folder entry. */
   children(folder: AssetEntry): Observable<TreeNodeModel[]> {
      const event = new LoadAssetTreeNodesEvent();
      event.setTargetEntry(folder);
      // the tree's own defaults for a folder of the Composer tree
      event.setPublish(true);
      event.setShared(false);
      return this.assetTree.getAssetTreeNode(event, false, false, true, true, false, false, false)
         .pipe(map(result => result?.treeNodeModel?.children ?? []));
   }

   /**
    * The folder exists: the root always does; any other folder is looked for in the listing of its
    * parent. A failed request is "does not exist".
    */
   exists(folder: AssetEntry): Observable<boolean> {
      if(!folder) {
         return of(false);
      }

      const path = folder.path;

      if(!path || path === "/") {
         return of(true);
      }

      const parent = this.entryOf(folder.scope, folder.type, parentOf(path), folder.user ?? null);
      return this.children(parent).pipe(
         map(nodes => nodes.some(node => node.data?.path === path)),
         catchError(() => of(false)));
   }
}
