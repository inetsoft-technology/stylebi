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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { LibraryAsset } from "../../data/library-asset";
import { TableStyleModel } from "../../data/tablestyle/table-style-model";
import { SCRIPT_LOCATION, TABLE_STYLE_LOCATION } from "../datasources-manager/library-strategy";

/** One step of the path; `location` is the Library folder it opens ("" the page), absent: none. */
export interface LibraryCrumb {
   label: string;
   location?: string;
}

/** The path and the close button above a script or a table style editor. */
@Component({
   selector: "library-editor-header",
   template: `
      <nav class="lib-head-crumbs" aria-label="_#(Location)">
         @for(crumb of crumbs; track $index) {
            @if($last) {
               <span class="lib-head-current" aria-current="page">{{crumb.label}}</span>
            }
            @else {
               <a class="lib-head-link" href="javascript:void(0)"
                  (click)="navigate.emit(crumb.location)">{{crumb.label}}</a>
               <span class="lib-head-sep" aria-hidden="true">/</span>
            }
         }
      </nav>
      <button type="button" class="lib-head-close" aria-label="_#(Close)" title="_#(Close)"
              (click)="close.emit()">
         <i class="close-icon" aria-hidden="true"></i>
      </button>
   `,
   styleUrls: ["library-editor-header.component.scss"]
})
export class LibraryEditorHeaderComponent {
   @Input() asset: LibraryAsset;
   @Output() navigate = new EventEmitter<string>();
   @Output() close = new EventEmitter<void>();

   get crumbs(): LibraryCrumb[] {
      const style = this.asset.type === "tableStyle";
      const section = style ? TABLE_STYLE_LOCATION : SCRIPT_LOCATION;
      const crumbs: LibraryCrumb[] = [
         { label: "_#(js:Library)", location: "" },
         { label: style ? "_#(js:Table Styles)" : "_#(js:Scripts)", location: section }
      ];
      // a saved style's name carries its folders: "Blue~Clean"
      const name = style && !this.asset.newAsset ? (<TableStyleModel> this.asset).styleName : null;
      const folders = name ? name.split("~") : [];
      folders.pop();
      folders.forEach((folder, i) => crumbs.push(
         { label: folder, location: [section, ...folders.slice(0, i + 1)].join("/") }));
      crumbs.push({ label: this.asset.label });
      return crumbs;
   }
}
