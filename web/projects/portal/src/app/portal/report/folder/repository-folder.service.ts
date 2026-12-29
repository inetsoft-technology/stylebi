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
import { Injectable } from "@angular/core";
import { BehaviorSubject, Subject } from "rxjs";
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";

export const GLOBAL_REPOSITORY_PATH = "Host Organization Global Repository";

/** A folder of the repository: its path, and whether it is in the global repository. */
export interface FolderRef {
   path: string;
   global: boolean;
   /** Listed with the favorites only, as the Favorites tree shows it. */
   favorites?: boolean;
}

export function isRootFolder(folder: FolderRef): boolean {
   return !folder.path || folder.path === "/" ||
      folder.global && folder.path === GLOBAL_REPOSITORY_PATH;
}

/** The root folder of the repository, or of the global repository. */
export function rootFolderOf(global: boolean, favorites?: boolean): FolderRef {
   return {path: global ? GLOBAL_REPOSITORY_PATH : "/", global, ...(favorites ? {favorites} : {})};
}

export function isSameFolder(a: FolderRef, b: FolderRef): boolean {
   return a?.path === b?.path && a?.global === b?.global && !!a?.favorites === !!b?.favorites;
}

/**
 * What the folder contents view, the Report tab and the repository tree tell each other. The
 * view is a routed child, so it cannot emit to the Report tab. Provided by the Report tab.
 */
@Injectable()
export class RepositoryFolderService {
   /** The folder the workspace shows, null for the welcome page or a dashboard. */
   readonly shown = new BehaviorSubject<FolderRef>(null);
   /** replaceUrl: the folder takes the history entry of an address that has no folder. */
   readonly openFolder =
      new Subject<{folder: FolderRef, focusHeading: boolean, replaceUrl?: boolean}>();
   readonly openEntry = new Subject<RepositoryEntry>();
   readonly editEntry = new Subject<RepositoryEntry>();
   readonly refreshTree = new Subject<void>();
   readonly listed = new Subject<{folder: FolderRef, children: TreeNodeModel[]}>();
   readonly restoreHighlight = new Subject<RepositoryEntry>();
   readonly reload = new Subject<void>();
   /** The next folder to load takes keyboard focus on its heading. */
   focusHeading = false;
   /** A folder was last clicked in the Favorites tree. */
   favoritesTree = false;
   /** The tree's root, for folder names before the listings arrive. */
   treeRoot: TreeNodeModel;
}
