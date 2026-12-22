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
import { LibraryAsset } from "./library-asset";

/** The root pages: one workspace tab per top-level root of the Assets tree. */
export type RootPageKind = "worksheet" | "dashboard" | "library";

export interface RootPageInfo {
   /** The tab and page title. */
   label: string;
   /** The CSS class of the root row in the tree; the tab icon comes from it, not from a label. */
   iconClass: string;
}

export const ROOT_PAGES: { [kind: string]: RootPageInfo } = {
   worksheet: { label: "_#(js:Data Worksheets)", iconClass: "worksheet-icon" },
   dashboard: { label: "_#(js:Dashboards)", iconClass: "viewsheet-icon" },
   // the Library root row has the plain folder class, so its tab shows the folder icon
   library: { label: "_#(js:Library)", iconClass: "folder-icon" }
};

export const ROOT_PAGE_ID_PREFIX = "root-page:";

export function rootPageId(kind: RootPageKind): string {
   return ROOT_PAGE_ID_PREFIX + kind;
}

/** The kind of a root page tab id, or null. */
export function rootPageKindOf(id: string): RootPageKind {
   return id?.startsWith(ROOT_PAGE_ID_PREFIX) ?
      <RootPageKind> id.substring(ROOT_PAGE_ID_PREFIX.length) : null;
}

/**
 * The asset of a root page workspace tab. There is at most one per root. It is never modified
 * (no star), never asks before closing and is not kept across a reload.
 */
export class RootPageAsset implements LibraryAsset {
   readonly type = "rootPage";
   readonly id: string;
   readonly label: string;
   readonly newAsset = false;
   readonly isModified = false;
   isFocused = false;

   constructor(public readonly kind: RootPageKind) {
      this.id = rootPageId(kind);
      this.label = ROOT_PAGES[kind].label;
   }
}
