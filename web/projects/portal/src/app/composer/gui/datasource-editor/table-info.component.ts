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
import {
   Component, EventEmitter, inject, Input, OnChanges, OnDestroy, Output
} from "@angular/core";
import { Subscription } from "rxjs";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { DatasourceEditorService } from "../../services/datasource-editor.service";

const PREVIEW_URI = "../api/composer/table-preview";

/** The database table the Info tab was asked to show. */
export interface TableInfo {
   name: string;
   dataSource: string;
   entry: AssetEntry;
}

export interface TablePreview {
   catalog: string;
   schema: string;
   tableType: string;
   columns: { name: string, type: string }[];
   rowsStatus: "OK" | "NOT_PERMITTED" | "UNAVAILABLE";
   headers: string[];
   rows: string[][];
}

/** The columns and sample rows of one database table. */
@Component({
   selector: "table-info",
   templateUrl: "./table-info.component.html",
   styleUrls: [
      "../../../portal/data/data-datasource-browser/asset-description/asset-description.component.scss",
      "./table-info.component.scss"
   ],
   standalone: true
})
export class TableInfoComponent implements OnChanges, OnDestroy {
   @Input() table: TableInfo;
   @Output() onClose = new EventEmitter<void>();
   private readonly http = inject(HttpClient);
   private readonly editors = inject(DatasourceEditorService);
   private subscription: Subscription;
   preview: TablePreview = null;
   failed = false;

   get worksheetAllowed(): boolean {
      return this.editors.worksheetAllowed;
   }

   ngOnChanges(): void {
      this.subscription?.unsubscribe();
      this.preview = null;
      this.failed = false;
      const params = new HttpParams()
         .set("dataSource", this.table.dataSource)
         .set("path", this.table.entry.path);
      this.subscription = this.http.get<TablePreview>(PREVIEW_URI, { params }).subscribe({
         next: preview => this.preview = preview,
         error: () => this.failed = true
      });
   }

   ngOnDestroy(): void {
      this.subscription?.unsubscribe();
   }

   newWorksheet(): void {
      this.editors.newWorksheetFromTable(this.table.entry);
   }
}
