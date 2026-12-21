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
import { DatasourceEditorKind, DatasourceEditorRequest } from "./datasource-editor-request";
import { LibraryAsset } from "./library-asset";

/** The live host of a tab, to ask whether the editor may be left. */
export interface DatasourceEditorTabHost {
   canLeave(): Promise<boolean>;
   /** Tell the editor that its model, or the physical view it is built on, was renamed. */
   nameChanged?(oldName: string, newName: string, kind?: string): void;
   /** Show another item in the shared Info tab. */
   update?(request: DatasourceEditorRequest): void;
}

/**
 * The asset of a data source editor workspace tab. It reuses the library asset contract so the
 * tab takes part in focus, close and the modified marker like a script or table style tab.
 */
export class DatasourceEditorAsset implements LibraryAsset {
   readonly type = "datasourceEditor";
   isFocused = false;
   isModified = false;
   /** A new asset has no stored identity yet; a new data source is true until it is saved. */
   newAsset: boolean;
   /** Set by the tab component while the editor is shown. */
   host: DatasourceEditorTabHost = null;

   constructor(public id: string, public label: string, public key: string | null,
               public request: DatasourceEditorRequest, public database?: string)
   {
      this.newAsset = key == null;
   }

   get kind(): DatasourceEditorKind {
      return this.request.kind;
   }
}
