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
import { Component, EventEmitter, inject, Input, OnDestroy, OnInit, Output } from "@angular/core";
import { Subscription } from "rxjs";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { ComposerCustomMessageModel } from "../../data/composer-custom-message-model";
import { OpenLibraryAssetEvent } from "../../data/open-libraryAsset-event";
import { OpenSheetEvent } from "../../data/open-sheet-event";
import { ComposerRecentService } from "../composer-recent.service";

const BROWSER_URI = "../api/data/datasources/browser";
const MAX_ROWS = 5;
const USER_SCOPE = 4;

interface RecentType {
   icon: string;
   label: string;
}

/** The asset types the page can open. Other recent entries are not listed. */
const RECENT_TYPES: { [type: string]: RecentType } = {
   [AssetType.VIEWSHEET]: { icon: "viewsheet-icon", label: "_#(js:Dashboard)" },
   [AssetType.WORKSHEET]: { icon: "worksheet-icon", label: "_#(js:Data Worksheet)" },
   [AssetType.SCRIPT]: { icon: "javascript-icon", label: "_#(js:Script)" },
   [AssetType.TABLE_STYLE]: { icon: "style-icon", label: "_#(js:Table Style)" }
};

export interface RecentRow extends RecentType {
   entry: AssetEntry;
   name: string;
   folder: string;
}

/**
 * Bug #85698: the modern look of the empty Composer: cards that create a dashboard, worksheet or
 * data source, and the recently viewed assets. Drag and drop stays on the parent.
 */
@Component({
   selector: "composer-start-page",
   templateUrl: "composer-start-page.component.html",
   styleUrls: ["composer-start-page.component.scss"]
})
export class ComposerStartPage implements OnInit, OnDestroy {
   @Input() customMessageModel: ComposerCustomMessageModel;
   @Input() viewsheetPermission: boolean;
   @Input() worksheetPermission: boolean;
   /** False where Composer has no data source editor (deployed mode). */
   @Input() dataSourcesEnabled = false;
   /** False in deployed mode, where the tree does not open assets either. */
   @Input() recentEnabled = true;
   @Output() onNewViewsheet = new EventEmitter<void>();
   @Output() onNewWorksheet = new EventEmitter<void>();
   @Output() onOpenSheet = new EventEmitter<OpenSheetEvent>();
   @Output() onOpenLibraryAsset = new EventEmitter<OpenLibraryAssetEvent>();

   dataSourcePermission = false;
   recent: RecentRow[] = [];

   private readonly http = inject(HttpClient);
   private readonly recentService = inject(ComposerRecentService);
   private readonly datasourceEditorService = inject(DatasourceEditorService);
   private readonly subscriptions = new Subscription();
   private checked = false;

   get showCards(): boolean {
      return !!this.viewsheetPermission || !!this.worksheetPermission || this.showDataSource;
   }

   get showDataSource(): boolean {
      return this.dataSourcesEnabled && this.dataSourcePermission;
   }

   get dashboardDescription(): string {
      return this.custom(this.customMessageModel?.viewsheetCreateMessage,
                         this.customMessageModel?.viewsheetEditMessage) ||
         "_#(js:Lay out charts, tables and filters on one page.)";
   }

   get worksheetDescription(): string {
      return this.custom(this.customMessageModel?.worksheetCreateMessage,
                         this.customMessageModel?.worksheetEditMessage) ||
         "_#(js:Join, filter and reshape data before you chart it.)";
   }

   ngOnInit(): void {
      this.subscriptions.add(this.recentService.recentlyViewedChange().subscribe(entries => {
         this.recent = this.toRows(entries);

         // drop assets that were deleted or renamed, as the tree's Recent view does
         if(!this.checked && entries?.length > 0) {
            this.checked = true;
            this.recentService.removeNonExistItems();
         }
      }));

      if(this.dataSourcesEnabled) {
         this.subscriptions.add(this.http.get<{ newDatasourceEnabled: boolean }>(BROWSER_URI)
            .subscribe({
               next: model => this.dataSourcePermission = !!model?.newDatasourceEnabled,
               // no access to data sources at all: no card
               error: () => this.dataSourcePermission = false
            }));
      }
   }

   ngOnDestroy(): void {
      this.subscriptions.unsubscribe();
   }

   newDataSource(): void {
      this.datasourceEditorService.open({ kind: "listing", parentPath: "" });
   }

   open(row: RecentRow): void {
      const entry = row.entry;

      if(entry.type === AssetType.VIEWSHEET) {
         this.onOpenSheet.emit({ type: "viewsheet", assetId: entry.identifier });
      }
      else if(entry.type === AssetType.WORKSHEET) {
         this.onOpenSheet.emit({ type: "worksheet", assetId: entry.identifier });
      }
      else if(entry.type === AssetType.SCRIPT) {
         this.onOpenLibraryAsset.emit({ type: "script", assetId: entry.identifier });
      }
      else {
         this.onOpenLibraryAsset.emit({ type: "tableStyle", assetId: entry.identifier,
                                        styleId: entry.properties?.["styleID"] });
      }

      this.recentService.addRecentlyViewed(entry);
   }

   private custom(...messages: string[]): string {
      return messages.filter(message => !!message?.trim()).join(" ");
   }

   private toRows(entries: AssetEntry[]): RecentRow[] {
      return (entries || [])
         // a table style recorded without its id cannot be opened
         .filter(entry => !!entry?.path && !!RECENT_TYPES[entry.type] &&
            (entry.type !== AssetType.TABLE_STYLE || !!entry.properties?.["styleID"]))
         .slice(0, MAX_ROWS)
         .map(entry => {
            const parts = entry.path.split("/");
            const name = parts.pop();

            if(entry.scope === USER_SCOPE) {
               parts.unshift(entry.type === AssetType.WORKSHEET ?
                  "_#(js:User Worksheet)" : "_#(js:My Dashboards)");
            }

            return { ...RECENT_TYPES[entry.type], entry, name: entry.alias || name,
                     folder: parts.join("/") || "/" };
         });
   }
}
