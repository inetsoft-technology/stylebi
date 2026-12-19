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
import { NgTemplateOutlet } from "@angular/common";
import { HttpClient, HttpParams } from "@angular/common/http";
import {
   ChangeDetectorRef, Component, DestroyRef, ElementRef, HostListener, inject, Input, NgZone,
   OnDestroy, OnInit, ViewChild
} from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of, Subscription } from "rxjs";
import { catchError, map, timeout } from "rxjs/operators";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { AddFolderRequest } from "../../../portal/data/commands/add-folder-request";
import { CheckDuplicateRequest } from "../../../portal/data/commands/check-duplicate-request";
import { CheckDuplicateResponse } from "../../../portal/data/commands/check-duplicate-response";
import { CheckMoveDuplicateRequest } from "../../../portal/data/commands/check-move-duplicate-request";
import { SearchCommand } from "../../../portal/data/commands/search-command";
import { SelectedDataSourcesRequest } from "../../../portal/data/commands/selected-datasources-request";
import {
   DataSourceBrowserModel
} from "../../../portal/data/data-datasource-browser/data-source-browser-model";
import {
   DatasourceBrowserService
} from "../../../portal/data/data-datasource-browser/datasource-browser.service";
import { DataSourceConnectionStatusRequest } from "../../../portal/data/model/data-source-connection-status-request";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { DataSourceStatus } from "../../../portal/data/model/data-source-status";
import {
   SearchDataSourceResultsModel
} from "../../../portal/data/model/search-data-source-results-model";
import { DragService } from "../../../widget/services/drag.service";
import { DomService } from "../../../widget/dom-service/dom.service";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { ExpandStringDirective } from "../../../widget/expand-string/expand-string.directive";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourcesManagerService, DatasourcesTarget } from "../../services/datasources-manager.service";
import {
   chipText, ColumnId, ColumnLayout, computeColumns, editorKindOf, isFolderInfo, isInlinePanel,
   parentPath, sortRows, SortDirection, SortKey, statusFromServer, statusIcon, StatusState,
   StatusView, tableWidth, TEST_TIMEOUT_MS, typeSplit
} from "./datasources-manager.logic";

const BROWSER_URI = "../api/data/datasources/browser";
const SEARCH_URI = "../api/data/search/dataSources";
const STATUSES_URI = "../api/data/datasources/statuses";
const REFRESH_URI = "../api/data/datasources/refresh/";
const FOLDER_ADD_URI = "../api/data/datasources/browser/folder/add";
const FOLDER_DUPLICATE_URI = "../api/data/datasources/browser/folder/checkDuplicate";
const FOLDER_URI = "../api/data/datasources/browser/folder";
const MOVE_URI = "../api/data/datasources/move";
const CHECK_DEPENDENCIES_URI = "../api/data/datasources/checkOuterDependencies";
const DELETE_URI = "../api/data/datasources/deleteDataSources";

/** One row of the treegrid. Child rows (models, VPMs) hang below a top-level row. */
export interface ManagerRow {
   key: string;
   info: DataSourceInfo;
   folder: boolean;
   level: number;
   status: StatusView;
   expandable: boolean;
   expanded: boolean;
   children: ManagerRow[];
   /** A failed load of the children: the row takes focus but not selection. */
   loadFailed?: boolean;
   /** A load in progress: the row is skipped by the arrows. */
   loading?: boolean;
}

interface MenuItem {
   id: string;
   label: string;
   disabled: boolean;
   run: () => void;
}

/**
 * The Data Sources manager of Composer (modern look): the page of the Data Sources workspace
 * tab. It lists the folders and data sources of a folder with their connection status, runs
 * connection tests, and opens the editors as workspace tabs.
 */
@Component({
   selector: "data-sources-manager",
   templateUrl: "datasources-manager.component.html",
   styleUrls: ["datasources-manager.component.scss"],
   providers: [DatasourceBrowserService],
   imports: [NgTemplateOutlet]
})
export class DatasourcesManagerComponent implements OnInit, OnDestroy {
   @Input() set paneWidth(value: number) {
      if(value > 0) {
         this.width = value;
         this.cdr.markForCheck();
      }
   }

   @ViewChild("page", { static: true }) page: ElementRef<HTMLElement>;
   @ViewChild("body") body: ElementRef<HTMLElement>;
   @ViewChild("panelHeading") panelHeading: ElementRef<HTMLElement>;
   @ViewChild("detailsButton") detailsButton: ElementRef<HTMLElement>;

   private readonly http = inject(HttpClient);
   private readonly cdr = inject(ChangeDetectorRef);
   private readonly zone = inject(NgZone);
   private readonly modal = inject(NgbModal);
   private readonly destroyRef = inject(DestroyRef);
   private readonly service = inject(DatasourcesManagerService);
   private readonly editors = inject(DatasourceEditorService);
   private readonly browserService = inject(DatasourceBrowserService);
   private readonly dragService = inject(DragService);
   private readonly domService = inject(DomService);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

   /** E: the clientWidth of the editor pane. */
   width = 1189;
   path = "";
   chain: DataSourceInfo[] = [];
   isRoot = true;
   canCreate = false;
   loading = true;
   loadError = false;
   rows: ManagerRow[] = [];
   selected = new Set<string>();
   focusKey: string = null;
   anchorKey: string = null;
   sortKey: SortKey = "name";
   sortDirection: SortDirection = "asc";
   searchText = "";
   searching = false;
   searchApplied = "";
   searchFolder = "";
   testRunning = false;
   refreshing = false;
   overlayOpen = false;
   overlayOpener: "row" | "button" = "row";
   menu: { key: string, x: number, y: number, items: MenuItem[] } = null;
   message: string = null;
   dropTarget: string = null;
   dragKeys: string[] = [];
   noPermissionToTest = false;

   private statuses = new Map<string, StatusView>();
   private testSubs = new Map<string, Subscription>();
   private resizeObserver: ResizeObserver;
   private searchTimer: any;
   private messageTimer: any;
   private loadSeq = 0;
   private rowInfos = new Map<string, DataSourceInfo>();

   readonly folderLabel = "_#(js:Folder)";
   readonly notTestedLabel = "_#(js:Not tested)";

   ngOnInit(): void {
      this.editors.editorSaved.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(() => this.reload());
      this.service.navigation.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(target => this.go(target));

      const pending = this.service.takePending();
      this.go(pending ?? { path: "" });

      if(typeof ResizeObserver !== "undefined") {
         this.resizeObserver = new ResizeObserver(entries => {
            const w = Math.round(entries[0].contentRect.width);

            // a hidden tab measures zero; keep the last width
            if(w > 0 && w !== this.width) {
               this.zone.run(() => {
                  this.width = w;
                  this.cdr.markForCheck();
               });
            }
         });
         this.resizeObserver.observe(this.host.nativeElement);
      }
   }

   ngOnDestroy(): void {
      this.resizeObserver?.disconnect();
      this.testSubs.forEach(sub => sub.unsubscribe());
      clearTimeout(this.searchTimer);
      clearTimeout(this.messageTimer);
      this.service.reportFolder(null);
   }

   // ---- layout -------------------------------------------------------------------------

   get inline(): boolean {
      return isInlinePanel(this.width);
   }

   get narrow(): boolean {
      return this.width < 900;
   }

   get tableWidth(): number {
      return tableWidth(this.width);
   }

   get checkboxShown(): boolean {
      return this.selected.size >= 2 || this.headerCheckboxUsed;
   }

   headerCheckboxUsed = false;

   get layout(): ColumnLayout {
      return computeColumns(this.tableWidth, this.searching, this.checkboxShown);
   }

   hasColumn(id: ColumnId): boolean {
      return this.layout.columns.includes(id);
   }

   get panelVisible(): boolean {
      return this.inline || this.overlayOpen;
   }

   // ---- data ---------------------------------------------------------------------------

   /** Show a folder, and optionally select one of its rows. */
   go(target: DatasourcesTarget): void {
      const path = target.path === "/" ? "" : (target.path ?? "");

      if(path !== this.path || this.searching) {
         this.sortKey = "name";
         this.sortDirection = "asc";
         this.selected.clear();
         this.headerCheckboxUsed = false;
         this.focusKey = null;
      }

      this.path = path;
      this.clearSearchState();
      this.load(target.select ?? null);
   }

   private clearSearchState(): void {
      this.searchText = "";
      this.searching = false;
      this.searchApplied = "";
   }

   reload(selectAfter: string = null): void {
      if(this.searching) {
         this.runSearch(true);
      }
      else {
         this.load(selectAfter);
      }
   }

   private load(select: string = null): void {
      const seq = ++this.loadSeq;
      this.loading = this.rows.length === 0;
      this.loadError = false;
      this.cdr.markForCheck();
      const params = this.path ? new HttpParams().set("path", this.path) : undefined;

      this.http.get<DataSourceBrowserModel>(BROWSER_URI, { params }).subscribe({
         next: model => {
            if(seq !== this.loadSeq) {
               return;
            }

            this.canCreate = !!model.newDatasourceEnabled;
            this.chain = model.currentFolder || [];
            this.isRoot = !!model.root;
            this.setRows(model.dataSourceList || []);
            this.loading = false;
            this.refreshing = false;
            this.service.reportFolder(this.path);
            this.fetchSavedStatuses(this.rows.filter(r => !r.folder).map(r => r.key));

            if(select) {
               this.selectOnly(select);
               this.focusKey = select;
               this.scrollToFocus();
            }

            this.cdr.markForCheck();
         },
         error: () => {
            if(seq === this.loadSeq) {
               this.loading = false;
               this.refreshing = false;
               this.loadError = true;
               this.cdr.markForCheck();
            }
         }
      });
   }

   private setRows(infos: DataSourceInfo[]): void {
      this.rowInfos.clear();
      const rows = infos.map(info => {
         this.rowInfos.set(info.path, info);
         return this.createRow(info);
      });

      this.rows = this.sorted(rows);

      // keep only the selection that still exists
      for(const key of Array.from(this.selected)) {
         if(!this.rows.some(r => r.key === key)) {
            this.selected.delete(key);
         }
      }

      if(this.focusKey && !this.rows.some(r => r.key === this.focusKey)) {
         this.focusKey = null;
      }
   }

   private createRow(info: DataSourceInfo): ManagerRow {
      const folder = isFolderInfo(info);
      const known = this.statuses.get(info.path);

      return {
         key: info.path, info, folder, level: 1, expandable: false, expanded: false, children: [],
         status: folder ? null : (known ?? statusFromServer(null))
      };
   }

   private sorted(rows: ManagerRow[]): ManagerRow[] {
      return sortRows(rows, this.sortKey, this.sortDirection);
   }

   /** Reload the saved statuses; never runs a live test. */
   private fetchSavedStatuses(paths: string[]): void {
      if(paths.length === 0) {
         return;
      }

      const request: DataSourceConnectionStatusRequest = {
         paths, updateStatus: false, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
      };

      this.http.post<DataSourceStatus[]>(STATUSES_URI, request).subscribe({
         next: statuses => {
            paths.forEach((path, i) => {
               if(!this.testSubs.has(path)) {
                  this.applyStatus(path, statusFromServer(statuses?.[i]));
               }
            });
            this.cdr.markForCheck();
         },
         error: () => {
            paths.forEach(path => {
               if(!this.testSubs.has(path)) {
                  this.applyStatus(path, this.failedStatus());
               }
            });
            this.cdr.markForCheck();
         }
      });
   }

   private failedStatus(): StatusView {
      return { state: "failed", message: "_#(js:data.datasources.problemRetrievingDataSourceStatus)" };
   }

   private applyStatus(path: string, status: StatusView): void {
      this.statuses.set(path, status);
      const row = this.findRow(path);

      if(row) {
         row.status = status;
      }
   }

   refresh(): void {
      if(this.refreshing) {
         return;
      }

      this.refreshing = true;
      this.cdr.markForCheck();
      this.reload();
   }

   // ---- tests --------------------------------------------------------------------------

   get selectedRows(): ManagerRow[] {
      return this.flatRows().filter(r => this.selected.has(r.key));
   }

   get selectedSources(): ManagerRow[] {
      return this.selectedRows.filter(r => !r.folder && r.level === 1);
   }

   get canTest(): boolean {
      return this.selectedSources.length > 0 && !this.testRunning && !this.noPermissionToTest;
   }

   get testReason(): string {
      if(this.noPermissionToTest) {
         return "_#(js:You don't have permission to test this data source)";
      }

      return this.selectedSources.length === 0 ? "_#(js:Select a data source to test)" : null;
   }

   testSelected(): void {
      if(!this.canTest) {
         return;
      }

      this.testRows(this.selectedSources);
   }

   testRows(rows: ManagerRow[]): void {
      const targets = rows.filter(r => !r.folder && !this.testSubs.has(r.key));

      if(targets.length === 0) {
         return;
      }

      this.testRunning = true;

      for(const row of targets) {
         this.applyStatus(row.key, { state: "testing",
            message: "_#(js:data.datasources.attemptingToConnectToDataSource)" });
         const request: DataSourceConnectionStatusRequest = {
            paths: [row.key], updateStatus: true,
            timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
         };
         const sub = this.http.post<DataSourceStatus[]>(STATUSES_URI, request)
            .pipe(timeout(TEST_TIMEOUT_MS), map(res => statusFromServer(res?.[0])),
                  catchError(() => of(this.failedStatus())))
            .subscribe(status => {
               this.testSubs.delete(row.key);
               this.applyStatus(row.key, status);
               this.testRunning = this.testSubs.size > 0;
               this.cdr.markForCheck();
            });
         this.testSubs.set(row.key, sub);
      }

      this.cdr.markForCheck();
   }

   // ---- rows ---------------------------------------------------------------------------

   flatRows(): ManagerRow[] {
      const out: ManagerRow[] = [];
      const add = (row: ManagerRow) => {
         out.push(row);

         if(row.expandable && row.expanded) {
            row.children.forEach(add);
         }
      };
      this.rows.forEach(add);
      return out;
   }

   private findRow(key: string): ManagerRow {
      return this.flatRows().find(r => r.key === key) ?? this.rows.find(r => r.key === key);
   }

   private topRows(): ManagerRow[] {
      return this.rows;
   }

   get allSelectedState(): "none" | "some" | "all" {
      const top = this.topRows();
      const count = top.filter(r => this.selected.has(r.key)).length;
      return count === 0 ? "none" : count === top.length ? "all" : "some";
   }

   selectAllChecked(): string {
      const state = this.allSelectedState;
      return state === "all" ? "true" : state === "some" ? "mixed" : "false";
   }

   toggleSelectAll(): void {
      this.headerCheckboxUsed = true;

      if(this.allSelectedState === "all") {
         this.selected.clear();
      }
      else {
         this.topRows().forEach(r => this.selected.add(r.key));
      }
   }

   rowSelectedKeysTopLevel(): string[] {
      return this.topRows().filter(r => this.selected.has(r.key)).map(r => r.key);
   }

   private selectOnly(key: string): void {
      this.selected.clear();
      this.selected.add(key);
      this.anchorKey = key;
   }

   onRowClick(row: ManagerRow, event: MouseEvent): void {
      this.closeMenu();
      this.focusKey = row.key;

      if(event.shiftKey && this.anchorKey) {
         this.extendTo(row.key);
      }
      else if(event.ctrlKey || event.metaKey) {
         this.toggle(row.key);
         this.anchorKey = row.key;
      }
      else {
         this.selectOnly(row.key);

         if(!this.inline) {
            this.openOverlay("row");
            this.scrollRowAwayFromPanel(row);
         }
      }

      if(row.status && row.level > 1) {
         this.cdr.markForCheck();
      }
   }

   private scrollRowAwayFromPanel(row: ManagerRow): void {
      const el = this.rowElement(row.key);
      const body = this.body?.nativeElement;

      if(!el || !body) {
         return;
      }

      const limit = body.getBoundingClientRect().left + body.clientWidth * 0.8;

      if(el.getBoundingClientRect().right > limit) {
         el.scrollIntoView?.({ block: "nearest", inline: "start" });
      }
   }

   toggleRow(row: ManagerRow): void {
      this.toggle(row.key);
      this.anchorKey = row.key;
   }

   private toggle(key: string): void {
      if(this.selected.has(key)) {
         this.selected.delete(key);
      }
      else {
         this.selected.add(key);
      }
   }

   private extendTo(key: string): void {
      const rows = this.topRows();
      const a = rows.findIndex(r => r.key === this.anchorKey);
      const b = rows.findIndex(r => r.key === key);

      if(a < 0 || b < 0) {
         this.selectOnly(key);
         return;
      }

      this.selected.clear();

      for(let i = Math.min(a, b); i <= Math.max(a, b); i++) {
         this.selected.add(rows[i].key);
      }
   }

   onRowDblClick(row: ManagerRow): void {
      this.activate(row);
   }

   /** Enter and double-click: a folder opens, a source opens its editor tab. */
   activate(row: ManagerRow): void {
      if(row.folder) {
         this.go({ path: row.info.path });
      }
      else {
         this.edit(row);
      }
   }

   isTabStop(row: ManagerRow): boolean {
      const flat = this.flatRows();
      const key = this.focusKey && flat.some(r => r.key === this.focusKey) ? this.focusKey :
         flat[0]?.key;
      return row.key === key;
   }

   rowIndexInfo(row: ManagerRow): { pos: number, size: number } {
      const siblings = row.level === 1 ? this.rows : [];
      return { pos: siblings.indexOf(row) + 1, size: siblings.length };
   }

   private rowElement(key: string): HTMLElement {
      const rows = this.host.nativeElement.querySelectorAll("[data-row-key]");

      for(let i = 0; i < rows.length; i++) {
         if(rows[i].getAttribute("data-row-key") === key) {
            return rows[i] as HTMLElement;
         }
      }

      return null;
   }

   private scrollToFocus(): void {
      setTimeout(() => this.rowElement(this.focusKey)?.scrollIntoView?.({ block: "nearest" }));
   }

   focusRow(key: string): void {
      this.focusKey = key;
      this.cdr.detectChanges();
      this.rowElement(key)?.focus();
      this.rowElement(key)?.scrollIntoView?.({ block: "nearest" });
   }

   onBodyKeydown(event: KeyboardEvent): void {
      const target = event.target as HTMLElement;

      if(target.closest("button, a, input")) {
         return;
      }

      const flat = this.flatRows();
      const index = flat.findIndex(r => r.key === this.focusKey);
      const current = index >= 0 ? flat[index] : null;
      const key = event.key;

      if(key === "ArrowDown" || key === "ArrowUp") {
         event.preventDefault();
         const step = key === "ArrowDown" ? 1 : -1;
         let next = index < 0 ? 0 : index + step;

         while(flat[next]?.loading) {
            next += step;
         }

         if(next < 0 || next >= flat.length) {
            return;
         }

         const row = flat[next];

         if(event.shiftKey && row.level === 1) {
            this.anchorKey = this.anchorKey ?? current?.key ?? row.key;
            this.extendTo(row.key);
         }
         else if(!row.loadFailed) {
            this.selectOnly(row.key);
         }

         this.focusRow(row.key);
      }
      else if(key === "ArrowRight" && current) {
         event.preventDefault();

         if(current.expandable && !current.expanded) {
            current.expanded = true;
         }
         else if(current.expandable && current.expanded && current.children.length > 0) {
            this.focusRow(current.children[0].key);
            this.selectOnly(current.children[0].key);
         }
      }
      else if(key === "ArrowLeft" && current) {
         event.preventDefault();

         if(current.expandable && current.expanded) {
            current.expanded = false;
         }
         else if(current.level > 1) {
            const parent = this.rows.find(r => r.children.includes(current));

            if(parent) {
               this.selectOnly(parent.key);
               this.focusRow(parent.key);
            }
         }
      }
      else if(key === " " && event.ctrlKey && current) {
         event.preventDefault();
         this.toggle(current.key);
         this.anchorKey = current.key;
      }
      else if((key === "a" || key === "A") && (event.ctrlKey || event.metaKey)) {
         event.preventDefault();
         this.headerCheckboxUsed = true;
         this.topRows().forEach(r => this.selected.add(r.key));
      }
      else if(key === "Enter" && current) {
         event.preventDefault();

         if(event.altKey) {
            this.openOverlay("row", true);
         }
         else {
            this.activate(current);
         }
      }
      else if(key === "Backspace") {
         event.preventDefault();

         if(!this.searching && !this.isRoot) {
            this.go({ path: parentPath(this.path), select: this.path });
         }
      }
      else if(key === "F2" && current?.folder) {
         event.preventDefault();
         this.renameFolder(current);
      }
      else if(key === "Delete" && current) {
         event.preventDefault();
         this.deleteRows(this.selected.has(current.key) ? this.selectedRows : [current]);
      }
      else if((key === "F10" && event.shiftKey) || key === "ContextMenu") {
         event.preventDefault();

         if(current) {
            const el = this.rowElement(current.key);
            const rect = el?.getBoundingClientRect();
            this.openRowMenu(current, rect ? rect.left + 40 : 0, rect ? rect.bottom : 0);
         }
      }
   }

   // ---- sort ---------------------------------------------------------------------------

   sortBy(key: SortKey): void {
      if(this.sortKey === key) {
         this.sortDirection = this.sortDirection === "asc" ? "desc" : "asc";
      }
      else {
         this.sortKey = key;
         this.sortDirection = "asc";
      }

      this.rows = this.sorted(this.rows);
   }

   ariaSort(key: SortKey): string {
      return this.sortKey === key ? (this.sortDirection === "asc" ? "ascending" : "descending") : "none";
   }

   // ---- path bar and search ------------------------------------------------------------

   get crumbs(): { label: string, path: string }[] {
      const crumbs = [{ label: "_#(js:Data Sources)", path: "" }];
      this.chain.forEach(info => crumbs.push({ label: info.name, path: info.path }));
      return crumbs;
   }

   get fullPathLabel(): string {
      return this.crumbs.map(c => c.label).join(" / ");
   }

   onSearchInput(text: string): void {
      this.searchText = text;
      clearTimeout(this.searchTimer);

      if(!text.trim()) {
         this.leaveSearch();
         return;
      }

      this.searchTimer = setTimeout(() => this.runSearch(), 300);
   }

   onSearchKey(event: KeyboardEvent): void {
      if(event.key === "Enter") {
         clearTimeout(this.searchTimer);

         if(this.searchText.trim()) {
            this.runSearch();
         }
      }
      else if(event.key === "Escape") {
         this.escape(event);
      }
   }

   private runSearch(keepSelection: boolean = false): void {
      const query = keepSelection ? this.searchApplied : this.searchText.trim();
      this.searching = true;
      this.searchApplied = query;
      this.searchFolder = this.chain.length > 0 ? this.chain[this.chain.length - 1].name :
         "_#(js:Data Sources)";
      const seq = ++this.loadSeq;
      this.http.post<SearchDataSourceResultsModel>(SEARCH_URI,
         new SearchCommand(query, this.path || "/", 0)).subscribe({
         next: result => {
            if(seq !== this.loadSeq) {
               return;
            }

            this.loading = false;
            this.refreshing = false;
            this.setRows(result.dataSourceInfos || []);
            this.fetchSavedStatuses(this.rows.filter(r => !r.folder).map(r => r.key));
            this.cdr.markForCheck();
         },
         error: () => {
            this.refreshing = false;
            this.setRows([]);
            this.cdr.markForCheck();
         }
      });
   }

   leaveSearch(): void {
      clearTimeout(this.searchTimer);
      this.clearSearchState();
      this.load();
   }

   locationOf(row: ManagerRow): string {
      return parentPath(row.info.path);
   }

   locationLabel(row: ManagerRow): string {
      const loc = this.locationOf(row);
      return loc || "_#(js:Data Sources)";
   }

   openLocation(row: ManagerRow, event: Event): void {
      event.stopPropagation();
      this.go({ path: this.locationOf(row), select: row.key });
   }

   // ---- escape / overlay ---------------------------------------------------------------

   /** Esc: an open menu, then an open overlay panel, then the search. */
   escape(event?: Event): void {
      if(this.menu) {
         this.closeMenu();
      }
      else if(this.overlayOpen) {
         this.closeOverlay();
      }
      else if(this.searching || this.searchText) {
         this.leaveSearch();
      }
      else {
         return;
      }

      event?.stopPropagation();
   }

   @HostListener("keydown.escape", ["$event"])
   onEscape(event: KeyboardEvent): void {
      this.escape(event);
   }

   openOverlay(opener: "row" | "button", focusHeading: boolean = opener === "button"): void {
      if(this.inline) {
         if(focusHeading) {
            this.cdr.detectChanges();
            this.panelHeading?.nativeElement.focus();
         }

         return;
      }

      this.closeMenu();
      this.overlayOpen = true;
      this.overlayOpener = opener;
      this.cdr.detectChanges();

      if(focusHeading) {
         this.panelHeading?.nativeElement.focus();
      }
   }

   closeOverlay(): void {
      const opener = this.overlayOpener;
      this.overlayOpen = false;
      this.cdr.detectChanges();

      if(opener === "button" && this.detailsButton) {
         this.detailsButton.nativeElement.focus();
      }
      else if(this.focusKey) {
         this.rowElement(this.focusKey)?.focus();
      }
   }

   // ---- menus --------------------------------------------------------------------------

   closeMenu(): void {
      this.menu = null;
   }

   openRowMenu(row: ManagerRow, x: number, y: number): void {
      this.focusKey = row.key;

      if(!this.selected.has(row.key)) {
         this.selectOnly(row.key);
      }

      this.menu = { key: row.key, x, y, items: this.rowMenuItems(row) };
      this.cdr.detectChanges();
      this.host.nativeElement.querySelector<HTMLElement>(".dsm-menu [role=menuitem]")?.focus();
   }

   onMenuButton(row: ManagerRow, event: MouseEvent): void {
      event.stopPropagation();
      const rect = (event.currentTarget as HTMLElement).getBoundingClientRect();
      this.openRowMenu(row, rect.right, rect.bottom);
   }

   openFolderActions(event: MouseEvent): void {
      event.stopPropagation();
      const rect = (event.currentTarget as HTMLElement).getBoundingClientRect();
      const folder = this.currentFolderInfo;
      this.menu = {
         key: "folder", x: rect.right, y: rect.bottom,
         items: [
            this.item("rename", "_#(js:Rename)", !this.folderEditable(folder),
               () => this.renameFolderInfo(folder)),
            this.item("move", "_#(js:Move)", !this.folderEditable(folder),
               () => this.moveInfos([folder])),
            this.item("delete", "_#(js:Delete)", !folder?.deletable,
               () => this.deleteInfos([folder]))
         ]
      };
      this.cdr.detectChanges();
      this.host.nativeElement.querySelector<HTMLElement>(".dsm-menu [role=menuitem]")?.focus();
   }

   get currentFolderInfo(): DataSourceInfo {
      return this.chain.length > 0 ? this.chain[this.chain.length - 1] : null;
   }

   private folderEditable(info: DataSourceInfo): boolean {
      return !!info && info.editable && info.deletable;
   }

   onMenuKey(event: KeyboardEvent): void {
      const items = Array.from(
         this.host.nativeElement.querySelectorAll<HTMLElement>(".dsm-menu [role=menuitem]"));
      const index = items.indexOf(document.activeElement as HTMLElement);

      if(event.key === "ArrowDown") {
         event.preventDefault();
         items[(index + 1) % items.length]?.focus();
      }
      else if(event.key === "ArrowUp") {
         event.preventDefault();
         items[(index - 1 + items.length) % items.length]?.focus();
      }
      else if(event.key === "Tab") {
         this.closeMenu();
      }
   }

   runMenuItem(item: MenuItem): void {
      if(item.disabled) {
         return;
      }

      const key = this.menu?.key;
      this.closeMenu();
      item.run();

      if(key && key !== "folder") {
         this.rowElement(key)?.focus();
      }
   }

   private item(id: string, label: string, disabled: boolean, run: () => void): MenuItem {
      return { id, label, disabled, run };
   }

   private rowMenuItems(row: ManagerRow): MenuItem[] {
      const info = row.info;
      const items: MenuItem[] = [
         this.item("details", "_#(js:Details)", false, () => this.openOverlay("row", true))
      ];

      if(row.folder) {
         items.push(this.item("rename", "_#(js:Rename)", !this.folderEditable(info),
            () => this.renameFolder(row)));
      }
      else {
         items.push(this.item("edit", "_#(js:Edit)", !info.editable, () => this.edit(row)));
      }

      items.push(this.item("move", "_#(js:Move)", !(info.editable && info.deletable),
         () => this.moveInfos([info])));

      if(!row.folder) {
         items.push(this.item("refreshMetadata", "_#(js:Refresh Metadata)", false,
            () => this.refreshMetadata(row)));
      }

      items.push(this.item("delete", "_#(js:Delete)", !info.deletable,
         () => this.deleteRows(this.selected.has(row.key) ? this.selectedRows : [row])));

      const type = info.type?.name;

      if(!row.folder && (type === "DATABASE" || type === "DATA_SOURCE")) {
         items.push(this.item("newQuery", "_#(js:New Query)", !info.queryCreatable, () =>
            this.service.requestNewQuery(
               { path: info.path, database: type === "DATABASE", typeLabel: info.type.label })));
      }

      return items;
   }

   // ---- actions ------------------------------------------------------------------------

   get createReason(): string {
      return this.canCreate ? null : "_#(js:You don't have permission to create data sources here)";
   }

   newDataSource(): void {
      if(!this.canCreate) {
         return;
      }

      this.editors.open({ kind: "listing", parentPath: this.path });
   }

   edit(row: ManagerRow): void {
      if(!row || row.folder || !row.info.editable) {
         return;
      }

      this.editors.open({ kind: editorKindOf(row.info), path: row.info.path, parentPath: this.path });
   }

   refreshMetadata(row: ManagerRow): void {
      this.http.get(REFRESH_URI + Tool.encodeURIComponentExceptSlash(row.info.path)).subscribe({
         next: () => this.notify("_#(js:data.datasources.refreshSuccess)"),
         error: () => this.notify("_#(js:data.datasources.refreshError)")
      });
   }

   newFolder(): void {
      if(!this.canCreate) {
         return;
      }

      const dialog = ComponentTool.showDialog(this.modal, InputNameDialog, (result: string) => {
         this.http.post(FOLDER_ADD_URI, new AddFolderRequest(result.trim(), this.path, null))
            .subscribe({
               next: () => {
                  this.notify("_#(js:data.datasets.addFolderSuccess)");
                  this.changed();
               },
               error: () => this.notify("_#(js:data.datasets.addFolderError)")
            });
      });

      dialog.title = "_#(js:New Folder)";
      dialog.label = "_#(js:Folder Name)";
      dialog.helpLinkKey = "DataSourceNewFolder";
      dialog.validators = [FormValidators.required, FormValidators.isValidDataSourceFolderName];
      dialog.validatorMessages = [
         { validatorName: "required", message: "_#(js:data.datasets.folderNameRequired)" },
         { validatorName: "containsSpecialCharsForName",
           message: "_#(js:data.datasets.folderNameInvalid)" },
         { validatorName: "isDefaultCubesName",
           message: ExpandStringDirective.expandString("_#(js:common.cube.defaulecubesname)", ["Cubes"]) }
      ];
      dialog.hasDuplicateCheck = (value: string) => this.http
         .post<CheckDuplicateResponse>(FOLDER_DUPLICATE_URI, <CheckDuplicateRequest> {
            path: this.path, newName: value, type: AssetType.DATA_SOURCE_FOLDER, scope: null
         })
         .pipe(map(response => response.duplicate));
   }

   renameFolder(row: ManagerRow): void {
      this.renameFolderInfo(row.info);
   }

   private renameFolderInfo(info: DataSourceInfo): void {
      if(!info) {
         return;
      }

      this.browserService.renameDataSourceFolder(info, parentPath(info.path), () => {
         this.changed();
      });
   }

   moveInfos(infos: DataSourceInfo[]): void {
      const movable = infos.filter(i => !!i);

      if(movable.length === 0 || movable.some(i => !(i.editable && i.deletable))) {
         return;
      }

      const done = () => {
         this.selected.clear();
         this.changed();
      };
      const fail = (error: any) => this.notify(error?.error?.message);

      if(movable.length === 1) {
         this.browserService.moveDataSource(movable[0], this.path, done, fail);
      }
      else {
         this.browserService.moveSelected(movable, this.path, done, fail);
      }
   }

   deleteRows(rows: ManagerRow[]): void {
      this.deleteInfos(rows.map(r => r.info));
   }

   deleteInfos(infos: DataSourceInfo[]): void {
      const items = infos.filter(i => !!i);

      if(items.length === 0 || items.some(i => !i.deletable)) {
         return;
      }

      const afterDelete = (type: string, message: string) => {
         if(type === "success") {
            this.selected.clear();
            this.changed();
         }

         this.notify(message);
      };

      if(items.length === 1) {
         if(isFolderInfo(items[0])) {
            this.browserService.deleteDataSourceFolder(items[0], afterDelete);
         }
         else {
            this.browserService.deleteDataSourceByInfo(items[0], afterDelete);
         }

         return;
      }

      const request = items.reduce<SelectedDataSourcesRequest>((acc, info) => {
         const item = { name: info.name, path: info.path };

         if(isFolderInfo(info)) {
            acc.folders.push(item);
         }
         else {
            acc.dataSources.push(item);
         }

         return acc;
      }, { dataSources: [], folders: [] });

      const doDelete = () => this.http.post(DELETE_URI, request).subscribe({
         next: () => {
            this.selected.clear();
            this.changed();
         },
         error: () => this.notify("_#(js:data.datasources.deleteDataSourceError)")
      });

      this.http.post(CHECK_DEPENDENCIES_URI + "/selected", request).subscribe((result: any) => {
         if(result) {
            ComponentTool.showConfirmDialog(this.modal, "_#(js:Confirm)",
               "_#(js:data.datasets.deleteItemsDependencyError)\n" + result.body,
               { yes: "_#(js:Yes)", no: "_#(js:No)" })
               .then(btn => btn === "yes" && doDelete());
         }
         else {
            ComponentTool.showConfirmDialog(this.modal, "_#(js:Delete)",
               "_#(js:data.datasets.confirmDeleteItems)")
               .then(btn => btn === "ok" && doDelete());
         }
      });
   }

   /** Something changed on the server: reload and let the sidebar tree follow. */
   private changed(): void {
      this.reload();
      this.service.notifyChanged();
   }

   private notify(message: string): void {
      if(!message) {
         return;
      }

      this.message = message;
      clearTimeout(this.messageTimer);
      this.messageTimer = setTimeout(() => {
         this.message = null;
         this.cdr.markForCheck();
      }, 6000);
      this.cdr.markForCheck();
   }

   // ---- bulk bar -----------------------------------------------------------------------

   get bulkMoveReason(): string {
      const rows = this.selectedRows;
      return rows.every(r => r.info.editable && r.info.deletable) ? null :
         "_#(js:You don't have permission to move all the selected items)";
   }

   get bulkDeleteReason(): string {
      const rows = this.selectedRows;
      return rows.every(r => r.info.deletable) ? null :
         "_#(js:You don't have permission to delete all the selected items)";
   }

   clearSelection(): void {
      this.selected.clear();
      this.headerCheckboxUsed = false;
   }

   // ---- panel --------------------------------------------------------------------------

   get panelRows(): ManagerRow[] {
      return this.selectedRows;
   }

   get panelMode(): "none" | "source" | "folder" | "multi" {
      const rows = this.panelRows;

      if(rows.length === 0) {
         return "none";
      }

      if(rows.length > 1) {
         return "multi";
      }

      return rows[0].folder ? "folder" : "source";
   }

   get panelRow(): ManagerRow {
      return this.panelRows[0];
   }

   get selectedCountLabel(): string {
      const n = this.panelRows.length;
      return n === 1 ? "_#(js:1 item selected)" :
         ExpandStringDirective.expandString("_#(js:{0} items selected)", [String(n)]);
   }

   get splitLabel(): string {
      const rows = this.panelRows;
      return typeSplit(rows.filter(r => !r.folder).length, rows.filter(r => r.folder).length, {
         source: "_#(js:{0} source)", sources: "_#(js:{0} sources)",
         folder: "_#(js:{0} folder)", folders: "_#(js:{0} folders)"
      });
   }

   get selectedCountText(): string {
      return ExpandStringDirective.expandString("_#(js:{0} selected)", [String(this.selected.size)]);
   }

   get searchBanner(): string {
      return ExpandStringDirective.expandString("_#(js:Search results: {0} in {1})",
         [this.searchApplied, this.searchFolder]);
   }

   // ---- chip ---------------------------------------------------------------------------

   chipClass(state: StatusState): string {
      return "dsm-chip dsm-chip--" + state;
   }

   chipIcon(state: StatusState): string {
      return statusIcon(state);
   }

   chipLabel(status: StatusView): string {
      return chipText(status?.message);
   }

   chipFullText(status: StatusView): string {
      return (status?.message ?? "").trim();
   }

   typeIcon(row: ManagerRow): string {
      if(row.folder) {
         return "data-source-folder-icon";
      }

      switch(row.info.type?.name) {
      case "DATABASE": return "database-icon";
      case "Text and Excel Files": return "TXT-icon";
      case "XMLA_SOURCE": return "cube-icon";
      default: return "tabular-data-icon";
      }
   }

   nameTooltip(row: ManagerRow): string {
      const parts = [row.info.name];
      const dropped: string[] = [];

      if(!this.hasColumn("type")) {
         dropped.push((row.folder ? this.folderLabel : row.info.type?.label) ?? "");
      }

      if(!this.hasColumn("createdBy") && row.info.createdBy) {
         dropped.push(row.info.createdBy);
      }

      if(!this.hasColumn("created") && row.info.createdDateLabel) {
         dropped.push(row.info.createdDateLabel);
      }

      if(this.searching && !this.hasColumn("location")) {
         dropped.push(this.locationLabel(row));
      }

      return dropped.length > 0 ? parts.concat(dropped.filter(d => !!d)).join(" - ") : row.info.name;
   }

   typeLabel(row: ManagerRow): string {
      return row.folder ? this.folderLabel : (row.info.type?.label ?? "");
   }

   // ---- drag and drop ------------------------------------------------------------------

   onDragStart(row: ManagerRow, event: DragEvent): void {
      if(!this.selected.has(row.key)) {
         this.selectOnly(row.key);
      }

      const rows = this.selectedRows.filter(r => r.level === 1);
      this.dragKeys = rows.map(r => r.key);
      this.dragService.put("dragDataSources", JSON.stringify(rows.map(r => r.info)));
      event.dataTransfer?.setData("text", "datasources");
      const elem = GuiTool.createDragImage(rows.map(r => r.info.name), [], 1, true);
      GuiTool.setDragImage(event, elem, this.zone, this.domService);
   }

   onDragEnd(): void {
      this.dragKeys = [];
      this.dropTarget = null;
   }

   canDropOn(row: ManagerRow): boolean {
      if(!row.folder || this.dragKeys.length === 0) {
         return false;
      }

      return !this.dragKeys.some(key => key === row.key || row.key.startsWith(key + "/") ||
         parentPath(key) === row.key);
   }

   onDragOver(row: ManagerRow, event: DragEvent): void {
      if(this.canDropOn(row)) {
         event.preventDefault();
         this.dropTarget = row.key;
      }
      else {
         if(event.dataTransfer) {
            event.dataTransfer.dropEffect = "none";
         }

         this.dropTarget = null;
      }
   }

   onDrop(row: ManagerRow, event: DragEvent): void {
      event.preventDefault();
      event.stopPropagation();

      if(!this.canDropOn(row)) {
         return;
      }

      const infos = this.dragKeys.map(key => this.rowInfos.get(key)).filter(i => !!i);
      this.dropTarget = null;
      this.moveInto(infos, row.key);
   }

   private moveInto(infos: DataSourceInfo[], target: string): void {
      if(infos.length === 0) {
         return;
      }

      const request: CheckMoveDuplicateRequest = { items: infos };

      if(target && target !== "/") {
         request.path = target;
      }

      const confirmMove = () => ComponentTool.showConfirmDialog(this.modal, "_#(js:Confirm)",
         "_#(js:em.reports.drag.confirm)").then(btn => {
            if(btn === "ok") {
               this.browserService.moveDataSourcesToFolder(infos, target, () => this.changed());
            }
         });

      this.http.post<CheckDuplicateResponse>(MOVE_URI + "/checkDuplicate", request).subscribe({
         next: res => {
            if(res.duplicate) {
               ComponentTool.showMessageDialog(this.modal, "_#(js:Error)", "_#(js:common.duplicateName)");
            }
            else {
               confirmMove();
            }
         },
         error: () => confirmMove()
      });
   }

   @HostListener("document:click")
   onDocumentClick(): void {
      if(this.menu) {
         this.closeMenu();
      }
   }

   // ---- tooltips -----------------------------------------------------------------------

   /** Esc dismisses a tooltip while the pointer or focus stays on its control. */
   dismissTip(event: KeyboardEvent): void {
      if(event.key === "Escape") {
         const wrap = (event.currentTarget as HTMLElement).closest(".dsm-tipwrap");

         if(wrap && wrap.querySelector("[role=tooltip]")) {
            wrap.classList.add("dsm-tip-dismissed");
            event.stopPropagation();
         }
      }
   }

   restoreTip(event: Event): void {
      (event.currentTarget as HTMLElement).classList.remove("dsm-tip-dismissed");
   }

   // ---- empty states -------------------------------------------------------------------

   get emptyKind(): "none" | "folder" | "noSources" | "noAccess" | "search" {
      if(this.loading || this.loadError || this.rows.length > 0) {
         return "none";
      }

      if(this.searching) {
         return "search";
      }

      if(!this.isRoot) {
         return "folder";
      }

      return this.canCreate ? "noSources" : "noAccess";
   }

   get visibleStatusCount(): number {
      return this.rows.length;
   }

   trackRow(_index: number, row: ManagerRow): string {
      return row.key;
   }

   detailsAvailable(): boolean {
      return !this.inline;
   }

   focusPanelHeading(): void {
      this.panelHeading?.nativeElement.focus();
   }
}
