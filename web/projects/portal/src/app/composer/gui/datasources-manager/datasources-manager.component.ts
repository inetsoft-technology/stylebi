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
import {
   ChangeDetectorRef, Component, DestroyRef, DoCheck, ElementRef, EventEmitter, HostListener, inject,
   Input, NgZone, OnDestroy, OnInit, Output, ViewChild
} from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { of, Subscription } from "rxjs";
import { catchError, map, timeout } from "rxjs/operators";
import { AppInfoService } from "../../../../../../shared/util/app-info.service";
import { GuiTool } from "../../../common/util/gui-tool";
import {
   DatasourceBrowserService
} from "../../../portal/data/data-datasource-browser/datasource-browser.service";
import { DataSourceInfo } from "../../../portal/data/model/data-source-info";
import { ExpandStringDirective } from "../../../widget/expand-string/expand-string.directive";
import { DragService } from "../../../widget/services/drag.service";
import { DomService } from "../../../widget/dom-service/dom.service";
import { DataModelEntry, ModelKind } from "../../services/datasource-models.service";
import { ComposerTabModel } from "../composer-tab-model";
import { DatasourcesManagerService, DatasourcesTarget } from "../../services/datasources-manager.service";
import { DataSourceStrategy } from "./data-source-strategy";
import { RootPageSection } from "./root-page-strategy";
import {
   chipText, ColumnId, ColumnLayout, computeColumns, CountForms, isFolderInfo,
   isInlinePanel, modelCountText, ModelCountsView, parentPath, sortRows, SortDirection, SortKey,
   statusFromServer, statusIcon, StatusState, StatusView, tableWidth, TEST_TIMEOUT_MS,
   totalModelCount, typeSplit
} from "./datasources-manager.logic";
import {
   DATA_SOURCE_PROFILE, DataSourceCapabilities, hasDataSourceCapabilities, ROOT_PAGE_STRATEGY,
   RootPageProfile, RootPageStrategy, RootPageSummary, RootPageToolbar
} from "./root-page-strategy";

const SILENT_RELOAD_DELAY = 500;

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
   /** A child row of a database: a model, or the loading / failed line of its load. */
   model?: DataModelEntry;
   placeholder?: "loading" | "failed";
   parentKey?: string;
   /** The Private folder: first in every sort, no checkbox, only Open. */
   pinned?: boolean;
}

/** The children of a database row: what the models request returned so far. */
interface ChildState {
   state: "loading" | "loaded" | "failed";
   entries: DataModelEntry[];
}

const KIND_LABELS: { [kind: string]: string } = {
   physicalView: "_#(js:Physical View)",
   logicalModel: "_#(js:Logical Model)",
   vpm: "_#(js:VPM)"
};

const CHILD_KEY_SEPARATOR = "::model::";

interface MenuItem {
   id: string;
   label: string;
   disabled: boolean;
   run: () => void;
   /** The reason of a disabled item, shown as its tooltip. */
   reason?: string;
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
   providers: [DatasourceBrowserService, DataSourceStrategy,
               { provide: ROOT_PAGE_STRATEGY, useExisting: DataSourceStrategy }],
   imports: [NgTemplateOutlet]
})
export class DatasourcesManagerComponent implements OnInit, OnDestroy, DoCheck {
   /** The tabs that are open in Composer: a rename of an open asset is refused. */
   @Input() openTabs: ComposerTabModel[] = [];
   /** A tab of an asset that is deleted closes. */
   @Output() tabClose = new EventEmitter<ComposerTabModel>();
   /** The user may create here (the dashboard page: the Composer's dashboard permission). */
   @Input() createAllowed = true;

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

   private readonly cdr = inject(ChangeDetectorRef);
   private readonly zone = inject(NgZone);
   private readonly destroyRef = inject(DestroyRef);
   private readonly service = inject(DatasourcesManagerService);
   private readonly strategy: RootPageStrategy<DataSourceInfo> = inject(ROOT_PAGE_STRATEGY);
   /** The data source part of the strategy; null for a strategy without status and models. */
   private readonly ds: DataSourceCapabilities =
      hasDataSourceCapabilities(this.strategy) ? this.strategy : null;
   private readonly dragService = inject(DragService);
   private readonly domService = inject(DomService);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
   private readonly appInfo = inject(AppInfoService, { optional: true });

   /** E: the clientWidth of the editor pane. */
   width = 1189;
   path = "";
   chain: DataSourceInfo[] = [];
   isRoot = true;
   /** The listing's answer; the creating right of the page (`createAllowed`) is read live. */
   private listCanCreate = false;

   get canCreate(): boolean {
      return this.listCanCreate && this.createAllowed;
   }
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

   /** Enterprise build: extended views and models are offered in the child menus. */
   enterprise = false;
   /** VPMs are offered (enterprise, not a self organization). */
   vpmAvailable = false;

   /** The databases that are expanded; kept for the life of the tab. */
   private expandedDbs = new Set<string>();
   private childStates = new Map<string, ChildState>();
   private childSeq = new Map<string, number>();
   private silentTimer: any;
   private statuses = new Map<string, StatusView>();
   private testSubs = new Map<string, Subscription>();
   private resizeObserver: ResizeObserver;
   private searchTimer: any;
   private messageTimer: any;
   private loadSeq = 0;
   private rowInfos = new Map<string, DataSourceInfo>();

   /** What this page shows: the Data Sources profile unless the strategy brings its own. */
   get profile(): RootPageProfile {
      return this.strategy.profile ?? DATA_SOURCE_PROFILE;
   }

   get texts() {
      return this.profile.texts;
   }

   /**
    * A root page that is not the Data Sources page (worksheets, dashboards): no status, no
    * models, no connection test, and its own texts, rows and menus.
    */
   get rootPage(): boolean {
      return this.profile.kind !== "dataSource";
   }

   /** The page offers Move (bulk bar, folder actions, drag); dashboards do not. */
   get canMove(): boolean {
      return this.profile.canMove !== false;
   }

   /** The Library page: its own toolbar, no selection controls, a name-only table. */
   get library(): boolean {
      return this.profile.kind === "library";
   }

   /** More than one row can be selected, with checkboxes and a bulk bar. */
   get selectable(): boolean {
      return this.profile.selection !== false;
   }

   /** The toolbar of the shown folder (a page that has its own). */
   get toolbar(): RootPageToolbar {
      return this.strategy.toolbar?.(this.path) ?? null;
   }

   get searchShown(): boolean {
      return this.strategy.searchAt ? this.strategy.searchAt(this.path) : true;
   }

   /** The kind word of a row in the Library panel. */
   kindLabelOf(row: ManagerRow): string {
      return this.strategy.kindOf?.(row.info) ?? "";
   }

   /** The page's assets have a summary: the panel shows it and drops what the list repeats. */
   get hasSummary(): boolean {
      return !!this.strategy.summaryOf;
   }

   get panelSummary(): RootPageSummary | null {
      return this.strategy.summaryOf?.(this.panelRow.info) ?? null;
   }

   moreFieldsLabel(summary: RootPageSummary): string {
      return ExpandStringDirective.expandString("_#(js:{0} more)",
         [String(summary.fieldCount - summary.fields.length)]);
   }

   /** The number of items of a Library folder in the panel; blank while unknown. */
   itemsLabelOf(row: ManagerRow): string {
      const n = this.strategy.itemsOf?.(row.info);
      return n == null ? "" : String(n);
   }

   /** The page has the data source part: status, test, models and the data source builders. */
   get hasSources(): boolean {
      return !!this.ds;
   }

   get pageIcon(): string {
      switch(this.profile.kind) {
      case "worksheet": return "worksheet-icon";
      case "dashboard": return "viewsheet-icon";
      case "library": return "folder-icon";
      default: return "database-icon";
      }
   }

   readonly folderLabel = "_#(js:Folder)";
   readonly notTestedLabel = "_#(js:Not tested)";

   ngOnInit(): void {
      this.strategy.attach?.({
         openTabs: () => this.openTabs ?? [],
         closeTab: tab => this.tabClose.emit(tab),
         message: text => this.notify(text)
      });
      this.strategy.editorSaved?.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(() => this.scheduleSilentReload());
      this.appInfo?.isEnterprise().pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(enterprise => this.enterprise = !!enterprise);

      if(!this.rootPage) {
         // the navigation and the pending target are the Data Sources page's
         this.service.navigation.pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(target => this.go(target));
      }

      if(this.strategy.sections) {
         this.openSections();
      }
      else {
         const pending = this.rootPage ? null : this.service.takePending();
         let shown = false;

         if(this.rootPage) {
            // a folder asked for before the page existed arrives at once, in place of the root
            this.service.rootFolder?.pipe(takeUntilDestroyed(this.destroyRef))
               .subscribe(request => {
                  if(request && request.kind === this.strategy.profile?.kind) {
                     shown = true;
                     this.go({ path: request.path });
                     this.service.showRootFolder(request.kind, null);
                  }
               });
         }

         if(!shown) {
            this.go(pending ?? { path: "" });
         }
      }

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

   /** The tabs of a page that has them; empty: none, or not listed yet. */
   sections: RootPageSection[] = [];

   /** The shown folder is a tab's own folder. */
   private get atSectionTop(): boolean {
      return this.sections.length > 0 && this.path === this.activeSection;
   }

   /** The tab of the shown folder. */
   get activeSection(): string {
      return this.path.split("/")[0];
   }

   get sectionSearchLabel(): string {
      return this.sections.find(s => s.path === this.activeSection)?.searchLabel ??
         this.texts.searchLabel;
   }

   private sectionsFailed = false;

   /** List the tabs, then follow requests for one of them or for a folder in it. */
   private openSections(): void {
      const follow = () => this.service.librarySection
         .pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(section => {
            // "" is the Library root row: go() shows the first tab for it
            if(section === "" || section && this.sections.some(s => s.path === section.split("/")[0])) {
               this.go({ path: section });
            }

            if(section != null) {
               this.service.showLibrarySection(null);
            }
         });

      this.loading = true;
      this.strategy.sections().pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
         next: sections => {
            this.sections = sections;
            this.go({ path: "" });
            follow();
         },
         // Refresh asks for the tabs again
         error: () => {
            this.sectionsFailed = true;
            this.loading = false;
            this.refreshing = false;
            this.loadError = true;
            this.cdr.markForCheck();
         }
      });
   }

   /** Arrow, Home and End keys move between the tabs and open the one they reach. */
   onTabKey(event: KeyboardEvent, index: number): void {
      const count = this.sections.length;
      const next = event.key === "ArrowRight" ? (index + 1) % count :
         event.key === "ArrowLeft" ? (index + count - 1) % count :
         event.key === "Home" ? 0 : event.key === "End" ? count - 1 : -1;

      if(next < 0) {
         return;
      }

      event.preventDefault();
      const list = (<HTMLElement> event.target).parentElement;
      (<HTMLElement> list.children[next]).focus();
      this.go({ path: this.sections[next].path });
   }

   ngOnDestroy(): void {
      this.resizeObserver?.disconnect();
      this.testSubs.forEach(sub => sub.unsubscribe());
      clearTimeout(this.searchTimer);
      clearTimeout(this.messageTimer);
      clearTimeout(this.silentTimer);

      if(!this.rootPage) {
         this.service.reportFolder(null);
      }
   }

   /** The panel that shows a database loads its models. */
   ngDoCheck(): void {
      if(this.panelVisible && this.panelMode === "source" && this.isDatabase(this.panelRow)) {
         this.ensureModels(this.panelRow);
      }

      if(this.library && this.panelVisible && this.panelRow?.folder) {
         this.strategy.loadDetails?.(this.panelRow.info, () => this.cdr.markForCheck());
      }

      if(this.panelVisible && this.panelMode === "source") {
         this.strategy.loadSummary?.(this.panelRow.info, () => this.cdr.markForCheck());
      }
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
      return this.selectable && (this.topSelectedRows.length >= 2 || this.headerCheckboxUsed);
   }

   /** The selected rows that can be acted on in bulk: model rows never are. */
   get topSelectedRows(): ManagerRow[] {
      return this.rows.filter(r => this.selected.has(r.key) && !r.pinned);
   }

   headerCheckboxUsed = false;

   /** Model row keys by their key before a rename, until the reloaded list shows the new one. */
   private renamedKeys = new Map<string, string>();

   get layout(): ColumnLayout {
      return computeColumns(this.tableWidth, this.searching, this.checkboxShown,
                            this.profile.columns);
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
      // a page with tabs has no root view: the root is its first tab
      const path = (target.path === "/" ? "" : (target.path ?? "")) ||
         (this.sections[0]?.path ?? "");

      if(path !== this.path || this.searching) {
         this.sortKey = "name";
         this.sortDirection = "asc";
         this.selected.clear();
         this.headerCheckboxUsed = false;
         this.focusKey = null;
         this.renamedKeys.clear();
      }

      this.path = path;
      clearTimeout(this.searchTimer);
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

   /** Set by a keyboard navigation so the grid keeps focus when the new folder has loaded. */
   private focusAfterLoad = false;

   private load(select: string = null, pick: boolean = true): void {
      if(this.sectionsFailed) {
         this.sectionsFailed = false;
         this.loadError = false;
         this.openSections();
         return;
      }

      const seq = ++this.loadSeq;
      this.loading = this.rows.length === 0;
      this.loadError = false;
      this.cdr.markForCheck();
      this.strategy.browse(this.path).subscribe({
         next: model => {
            if(seq !== this.loadSeq) {
               return;
            }

            if(this.rootPage && !this.searching && model.resolved != null && model.resolved !== this.path) {
               // the shown folder is gone (deleted or renamed elsewhere): the answer is the chain of
               // the nearest folder that exists, with the rows of the dead one; show that folder
               this.path = model.resolved;
               this.notify("_#(js:The folder is no longer available)");
               this.load(select, pick);
               return;
            }

            this.listCanCreate = model.canCreate;
            this.vpmAvailable = !!model.vpmAvailable;
            this.chain = model.chain;
            this.isRoot = model.root;
            this.setRows(model.list);
            this.loading = false;
            this.refreshing = false;

            if(!this.rootPage) {
               this.service.reportFolder(this.path);
            }

            this.fetchSavedStatuses(this.rows.filter(r => !r.folder).map(r => r.key));
            this.refreshOpenChildren();

            if(this.pendingHeadingFocus) {
               this.pendingHeadingFocus = false;
               setTimeout(() => this.pageHeading()?.focus());
            }

            if(select) {
               if(pick) {
                  this.selectOnly(select);
               }

               this.focusKey = select;
               this.scrollToFocus();
            }

            if(this.focusAfterLoad) {
               this.focusAfterLoad = false;
               const target = select ?? this.flatRows()[0]?.key;

               if(target) {
                  this.focusRow(target);
               }
            }

            this.cdr.markForCheck();
         },
         error: () => {
            if(seq === this.loadSeq && this.rootPage && this.path && !this.searching &&
               !this.atSectionTop)
            {
               // the shown folder was deleted or renamed elsewhere: go up to the nearest folder
               // that exists; the selection stays by row key (rows that remain)
               this.path = parentPath(this.path);
               this.notify("_#(js:The folder is no longer available)");
               this.load(select, pick);
            }
            else if(seq === this.loadSeq) {
               this.focusAfterLoad = false;
               this.loading = false;
               this.refreshing = false;
               this.loadError = true;
               this.cdr.markForCheck();
            }
         }
      });
   }

   /** After a delete that left nothing to focus: the page heading takes it. */
   private pendingHeadingFocus = false;

   private pageHeading(): HTMLElement {
      return this.host.nativeElement.querySelector<HTMLElement>(".dsm-title");
   }

   private setRows(infos: DataSourceInfo[]): void {
      this.rowInfos.clear();
      const rows = infos.map(info => {
         this.rowInfos.set(info.path, info);
         return this.createRow(info);
      });

      this.rows = this.sorted(rows);

      // keep only the selection that still exists
      const flat = this.flatRows();

      for(const key of Array.from(this.selected)) {
         if(!flat.some(r => r.key === key)) {
            this.selected.delete(key);
         }
      }

      if(this.focusKey && !flat.some(r => r.key === this.focusKey)) {
         this.focusKey = null;
      }
   }

   private createRow(info: DataSourceInfo): ManagerRow {
      const folder = isFolderInfo(info);
      const known = this.statuses.get(info.path);
      const row: ManagerRow = {
         key: info.path, info, folder, level: 1, expandable: false, expanded: false, children: [],
         status: folder || !this.ds ? null : (known ?? statusFromServer(null))
      };

      if(this.strategy.isPrivate?.(info)) {
         row.pinned = true;
      }

      this.deriveDatabaseRow(row);
      return row;
   }

   // ---- data models of a database ------------------------------------------------------

   isDatabase(row: ManagerRow): boolean {
      return !!row && row.level === 1 && !row.folder && row.info.type?.name === "DATABASE";
   }

   private childKey(entry: DataModelEntry): string {
      return entry.database + CHILD_KEY_SEPARATOR + entry.kind + CHILD_KEY_SEPARATOR + entry.name;
   }

   kindLabel(kind: ModelKind): string {
      return KIND_LABELS[kind];
   }

   /** The counts of a database row: the loaded list wins over what the list request said. */
   countsOf(row: ManagerRow): ModelCountsView | null {
      if(!this.isDatabase(row)) {
         return null;
      }

      const state = this.childStates.get(row.key);

      if(state?.state === "loaded") {
         const n = (kind: ModelKind) => state.entries.filter(e => e.kind === kind).length;
         return { views: n("physicalView"), models: n("logicalModel"), vpms: n("vpm") };
      }

      const info = row.info;

      if(info.viewCount == null && info.modelCount == null && info.vpmCount == null) {
         return null;
      }

      return { views: info.viewCount ?? null, models: info.modelCount ?? null,
               vpms: info.vpmCount ?? null };
   }

   private readonly shortForms: CountForms = {
      view: "_#(js:{0} view)", views: "_#(js:{0} views)", model: "_#(js:{0} model)",
      models: "_#(js:{0} models)", vpm: "_#(js:{0} VPM)", vpms: "_#(js:{0} VPMs)"
   };

   private readonly longForms: CountForms = {
      view: "_#(js:{0} physical view)", views: "_#(js:{0} physical views)",
      model: "_#(js:{0} logical model)", models: "_#(js:{0} logical models)",
      vpm: "_#(js:{0} VPM)", vpms: "_#(js:{0} VPMs)"
   };

   /** "1 view, 2 models, 1 VPM", or "" when there is nothing to show. */
   countText(row: ManagerRow): string {
      return modelCountText(this.countsOf(row), this.shortForms);
   }

   countLongText(row: ManagerRow): string {
      return modelCountText(this.countsOf(row), this.longForms);
   }

   /** Derive the chevron, the expanded state and the child rows of a database from the state. */
   private deriveDatabaseRow(row: ManagerRow): void {
      if(!this.isDatabase(row)) {
         return;
      }

      const state = this.childStates.get(row.key);
      let expandable: boolean;

      if(state?.state === "loaded") {
         expandable = state.entries.length > 0;
      }
      else if(state) {
         expandable = true;
      }
      else {
         const total = totalModelCount(this.countsOf(row));
         // an unknown count shows the chevron; expanding finds out
         expandable = total == null || total > 0;
      }

      if(!expandable) {
         this.expandedDbs.delete(row.key);
      }

      row.expandable = expandable;
      row.expanded = expandable && this.expandedDbs.has(row.key);
      row.children = this.childRows(row, state);
   }

   private childRows(row: ManagerRow, state: ChildState): ManagerRow[] {
      if(!state) {
         return [];
      }

      if(state.state === "loaded") {
         return state.entries.map(entry => this.modelRow(row, entry));
      }

      const failed = state.state === "failed";
      return [{
         key: row.key + CHILD_KEY_SEPARATOR + state.state, info: this.placeholderInfo(row),
         folder: false, level: 2, status: null, expandable: false, expanded: false, children: [],
         placeholder: failed ? "failed" : "loading", loading: !failed, loadFailed: failed,
         parentKey: row.key
      }];
   }

   private placeholderInfo(row: ManagerRow): DataSourceInfo {
      return <DataSourceInfo> { name: "", path: row.key, type: { name: "", label: "" },
         createdBy: "", createdDate: 0, createdDateLabel: "", dateFormat: "", editable: false,
         deletable: false };
   }

   private modelRow(parent: ManagerRow, entry: DataModelEntry): ManagerRow {
      const info = <DataSourceInfo> {
         name: entry.name, path: this.childKey(entry),
         type: { name: entry.kind, label: this.kindLabel(entry.kind) },
         createdBy: entry.createdBy, createdDate: entry.createdDate,
         createdDateLabel: entry.createdDateLabel, dateFormat: "", editable: entry.editable,
         deletable: entry.deletable
      };

      return {
         key: info.path, info, folder: false, level: 2, status: null, expandable: false,
         expanded: false, children: [], model: entry, parentKey: parent.key
      };
   }

   private topRow(key: string): ManagerRow {
      return this.rows.find(r => r.key === key);
   }

   /** The state of the model request of a database, for the panel. */
   modelsState(row: ManagerRow): "unknown" | "loading" | "loaded" | "failed" | "none" {
      const state = this.childStates.get(row.key);

      if(state) {
         return state.state;
      }

      return totalModelCount(this.countsOf(row)) === 0 ? "none" : "unknown";
   }

   modelEntries(row: ManagerRow): DataModelEntry[] {
      return this.childStates.get(row.key)?.entries ?? [];
   }

   /** Load the models of a database. A silent load keeps what is shown until it returns. */
   loadChildren(key: string, silent: boolean = false): void {
      if(!this.ds) {
         return;
      }

      const row = this.topRow(key);

      if(!row) {
         return;
      }

      const seq = (this.childSeq.get(key) ?? 0) + 1;
      this.childSeq.set(key, seq);
      const previous = this.childStates.get(key);

      if(!silent || !previous) {
         this.childStates.set(key, { state: "loading", entries: [] });
         this.rebuildDatabase(row);
      }

      this.ds.listChildren(key, this.vpmAvailable).subscribe({
         next: entries => {
            if(seq !== this.childSeq.get(key)) {
               return;
            }

            this.childStates.set(key, { state: "loaded", entries });
            this.rebuildDatabase(this.topRow(key));
            this.cdr.markForCheck();
         },
         error: () => {
            if(seq !== this.childSeq.get(key) || (silent && previous?.state === "loaded")) {
               return;
            }

            this.childStates.set(key, { state: "failed", entries: [] });
            this.rebuildDatabase(this.topRow(key));
            this.cdr.markForCheck();
         }
      });
   }

   private rebuildDatabase(row: ManagerRow): void {
      if(!row) {
         return;
      }

      this.deriveDatabaseRow(row);
      this.reconcileSelection(row);
      this.cdr.markForCheck();
   }

   /** A focused or selected model row that is gone falls back to its database row. */
   private reconcileSelection(row: ManagerRow): void {
      const flat = this.flatRows();
      const has = (key: string) => flat.some(r => r.key === key);
      const childOfRow = (key: string) => key?.startsWith(row.key + CHILD_KEY_SEPARATOR);

      // a renamed model keeps the selection and the focus under its new name
      for(const [oldKey, newKey] of Array.from(this.renamedKeys)) {
         if(childOfRow(oldKey) && has(newKey)) {
            this.renamedKeys.delete(oldKey);

            if(this.selected.has(oldKey)) {
               this.selected.delete(oldKey);
               this.selectOnly(newKey);
            }

            if(this.focusKey === oldKey) {
               this.focusKey = newKey;
               setTimeout(() => this.rowElement(newKey)?.focus());
            }
         }
         else if(childOfRow(oldKey) && this.childStates.get(row.key)?.state === "loaded") {
            // the reloaded list does not show the new name: nothing to follow
            this.renamedKeys.delete(oldKey);
         }
      }
      let lost = false;

      for(const key of Array.from(this.selected)) {
         if(childOfRow(key) && !has(key)) {
            this.selected.delete(key);
            lost = true;
         }
      }

      if(lost && this.selected.size === 0 && has(row.key)) {
         this.selectOnly(row.key);
      }

      if(childOfRow(this.focusKey) && !has(this.focusKey)) {
         this.focusKey = row.key;
         this.focusAfterRender(row.key);
      }
   }

   private focusAfterRender(key: string): void {
      if(this.host.nativeElement.contains(document.activeElement) &&
         document.activeElement?.closest("[data-row-key]"))
      {
         setTimeout(() => this.rowElement(key)?.focus());
      }
   }

   /** After a list reload: reload, without a Loading line, the lists that are open. */
   private refreshOpenChildren(): void {
      const keys = new Set<string>([...this.childStates.keys(), ...this.expandedDbs]);

      for(const key of Array.from(keys)) {
         const row = this.topRow(key);
         const state = this.childStates.get(key);

         // a database of another folder keeps what it has; it is reloaded on its return
         if(!row) {
            continue;
         }

         if(this.expandedDbs.has(key) || this.selected.has(key)) {
            if(row.expandable || state) {
               this.loadChildren(key, state?.state === "loaded");
            }
         }
         else if(state && state.state !== "loading") {
            this.childStates.delete(key);
            this.deriveDatabaseRow(row);
         }
      }
   }

   /** A save, create, rename, move or delete: one reload for a burst of changes. */
   scheduleSilentReload(): void {
      clearTimeout(this.silentTimer);
      this.silentTimer = setTimeout(() => this.reload(), SILENT_RELOAD_DELAY);
   }

   toggleExpand(row: ManagerRow): void {
      if(!row?.expandable) {
         return;
      }

      if(row.expanded) {
         this.collapse(row);
      }
      else {
         this.expand(row);
      }
   }

   expand(row: ManagerRow): void {
      if(!row?.expandable || row.expanded) {
         return;
      }

      this.expandedDbs.add(row.key);
      const state = this.childStates.get(row.key);

      if(!state || state.state === "failed") {
         this.loadChildren(row.key);
      }
      else {
         this.deriveDatabaseRow(row);
      }
   }

   collapse(row: ManagerRow): void {
      if(!row?.expanded) {
         return;
      }

      this.expandedDbs.delete(row.key);

      // a selection or focus inside the list goes to the database row
      const hidden = (key: string) => key?.startsWith(row.key + CHILD_KEY_SEPARATOR);

      for(const key of Array.from(this.selected)) {
         if(hidden(key)) {
            this.selected.delete(key);
         }
      }

      if(hidden(this.focusKey)) {
         this.focusKey = row.key;
      }

      this.deriveDatabaseRow(row);
   }

   retryChildren(row: ManagerRow): void {
      const key = row.placeholder ? row.parentKey : row.key;
      this.loadChildren(key);
   }

   /** The panel shows a database: load its models unless the count says there are none. */
   ensureModels(row: ManagerRow): void {
      if(this.isDatabase(row) && !this.childStates.has(row.key) &&
         totalModelCount(this.countsOf(row)) !== 0)
      {
         this.loadChildren(row.key);
      }
   }

   private sorted(rows: ManagerRow[]): ManagerRow[] {
      return sortRows(rows, this.sortKey, this.sortDirection,
                      info => this.strategy.dateOf ? this.strategy.dateOf(info) : info.createdDate);
   }

   /** Reload the saved statuses; never runs a live test. */
   private fetchSavedStatuses(paths: string[]): void {
      if(!this.ds || paths.length === 0) {
         return;
      }

      this.ds.statuses(paths, false).subscribe({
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

   private get selectedModel(): ManagerRow {
      const rows = this.selectedRows;
      return rows.length === 1 && rows[0].model ? rows[0] : null;
   }

   get selectedSources(): ManagerRow[] {
      return this.selectedRows.filter(r => !r.folder && r.level === 1);
   }

   /**
    * Decision (#83800): a live test saves its result as the status of the source, so it needs the
    * same right as editing it. The flag comes from the server's per-row answer (editable) and the
    * server refuses the live test for a caller without WRITE, whatever the client does.
    */
   get noPermissionToTest(): boolean {
      return this.selectedSources.some(r => !r.info?.editable);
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
      if(!this.ds) {
         return;
      }

      const targets = rows.filter(r => !r.folder && !this.testSubs.has(r.key));

      if(targets.length === 0) {
         return;
      }

      this.testRunning = true;

      for(const row of targets) {
         this.applyStatus(row.key, { state: "testing",
            message: "_#(js:data.datasources.attemptingToConnectToDataSource)" });
         const sub = this.ds.statuses([row.key], true)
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
      return this.rows.filter(r => !r.pinned);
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
         this.selectAllTop();
      }
   }

   /** Select the top-level rows only; a selected model row is dropped. */
   private selectAllTop(): void {
      this.selected.clear();
      this.topRows().forEach(r => this.selected.add(r.key));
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

      if(row.placeholder) {
         return;
      }

      if(row.level > 1) {
         // a model row is selected alone; Ctrl and Shift act as a plain click
         this.selectOnly(row.key);

         if(!this.inline) {
            this.openOverlay("row");
            this.scrollRowAwayFromPanel(row);
         }

         return;
      }

      if(event.shiftKey && this.anchorKey && !row.pinned && this.selectable) {
         this.extendTo(row.key);
      }
      else if((event.ctrlKey || event.metaKey) && !row.pinned && this.selectable) {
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
      // a model row is selected alone: drop it before a top-level row joins the selection
      for(const other of Array.from(this.selected)) {
         if(!this.rows.some(r => r.key === other)) {
            this.selected.delete(other);
         }
      }

      if(this.selected.has(key)) {
         this.selected.delete(key);
      }
      else {
         this.selected.add(key);
      }
   }

   private extendTo(key: string): void {
      // the rows that can be selected in bulk; the Private folder is not one of them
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
      if(row.placeholder) {
         if(row.placeholder === "failed") {
            this.retryChildren(row);
         }
      }
      else if(row.model) {
         this.edit(row);
      }
      else if(row.folder) {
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
      const siblings = row.level === 1 ? this.rows :
         (this.topRow(row.parentKey)?.children ?? []);
      return { pos: siblings.indexOf(row) + 1, size: siblings.length };
   }

   /** The accessible name of a row, where its text alone does not carry it. */
   rowLabel(row: ManagerRow): string {
      if(row.placeholder) {
         return row.placeholder === "failed" ? "_#(js:Could not load data models)" :
            "_#(js:Loading...)";
      }

      if(row.model) {
         return row.model.name + ", " + this.kindLabel(row.model.kind) + ", " +
            row.model.database;
      }

      const long = this.countLongText(row);
      return long ? row.info.name + ": " + long : null;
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

         if(event.shiftKey && row.level === 1 && this.selectable) {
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
            this.expand(current);
         }
         else if(current.expandable && current.expanded) {
            const first = current.children.find(c => !c.loading);

            if(first) {
               if(!first.loadFailed) {
                  this.selectOnly(first.key);
               }

               this.focusRow(first.key);
            }
         }
      }
      else if(key === "ArrowLeft" && current) {
         event.preventDefault();

         if(current.expandable && current.expanded) {
            this.collapse(current);
         }
         else if(current.level > 1) {
            const parent = this.topRow(current.parentKey);

            if(parent) {
               this.selectOnly(parent.key);
               this.focusRow(parent.key);
            }
         }
      }
      else if(key === " " && event.ctrlKey && current && this.selectable) {
         event.preventDefault();

         // a model row does not take part in a multiple selection
         if(current.level === 1 && !current.pinned) {
            this.toggle(current.key);
            this.anchorKey = current.key;
         }
      }
      else if(key === " " && !event.ctrlKey && current?.placeholder === "failed") {
         event.preventDefault();
         this.retryChildren(current);
      }
      else if((key === "a" || key === "A") && (event.ctrlKey || event.metaKey) && this.selectable) {
         event.preventDefault();
         this.headerCheckboxUsed = true;
         this.selectAllTop();
      }
      else if(key === "Enter" && current) {
         event.preventDefault();

         if(event.altKey) {
            this.openOverlay("row", true);
         }
         else {
            this.focusAfterLoad = !!current.folder && !current.model;
            this.activate(current);
         }
      }
      else if(key === "Backspace") {
         event.preventDefault();

         // a tab's own folder is the top: there is nothing above it
         if(!this.searching && !this.isRoot && !this.atSectionTop) {
            this.focusAfterLoad = true;
            this.go({ path: parentPath(this.path), select: this.path });
         }
      }
      else if(key === "F2" && this.rootPage && current && !current.placeholder) {
         event.preventDefault();
         this.renameRow(current);
      }
      else if(key === "F2" && current?.folder) {
         event.preventDefault();
         this.renameFolder(current);
      }
      else if(key === "F2" && current?.model) {
         event.preventDefault();
         this.renameModel(current);
      }
      else if(key === "Delete" && current?.model) {
         event.preventDefault();
         this.deleteModel(current);
      }
      else if(key === "Delete" && current && !current.placeholder) {
         event.preventDefault();
         this.deleteRows(this.selected.has(current.key) ? this.topSelectedRows : [current]);
      }
      else if((key === "F10" && event.shiftKey) || key === "ContextMenu") {
         event.preventDefault();

         if(current && !current.placeholder) {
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
      // with tabs, the trail starts at the tab's own folder
      const crumbs = this.sections.length ? [] : [{ label: this.texts.rootLabel, path: "" }];

      // the server's chain starts with the unnamed root folder, which "Data Sources" stands for
      this.chain.filter(info => !!info.name)
         .forEach(info => crumbs.push({ label: info.name, path: info.path }));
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
      // the server chain starts with an unnamed root folder
      const named = this.chain.filter(info => !!info.name);
      this.searchFolder = named.length > 0 ? named[named.length - 1].name :
         this.texts.rootLabel;
      const seq = ++this.loadSeq;
      this.strategy.search(query, this.path).subscribe({
         next: result => {
            if(seq !== this.loadSeq) {
               return;
            }

            this.loading = false;
            this.refreshing = false;
            this.setRows(result);
            this.fetchSavedStatuses(this.rows.filter(r => !r.folder).map(r => r.key));
            this.refreshOpenChildren();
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
      return this.strategy.locationOf ? this.strategy.locationOf(row.info) :
         parentPath(row.info.path);
   }

   locationLabel(row: ManagerRow): string {
      const loc = this.locationOf(row);
      return (loc && this.strategy.locationLabel ? this.strategy.locationLabel(loc) : loc) ||
         this.texts.rootLabel;
   }

   openLocation(row: ManagerRow, event: Event): void {
      event.stopPropagation();
      this.go({ path: this.locationOf(row), select: row.key });
   }

   // ---- escape / overlay ---------------------------------------------------------------

   /** Esc: an open menu, then an open overlay panel, then the search. */
   escape(event?: Event): void {
      if(this.menu) {
         const key = this.menu.key;
         this.closeMenu();

         // the focus was in the menu: it goes back to the row that opened it
         if(key && key !== "folder") {
            this.rowElement(key)?.focus();
         }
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
            ...(this.canMove ? [this.item("move", "_#(js:Move)", !this.folderEditable(folder),
               () => this.moveInfos([folder]))] : []),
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

   private item(id: string, label: string, disabled: boolean, run: () => void,
                reason?: string): MenuItem
   {
      return { id, label, disabled, run, reason };
   }

   private modelMenuItems(row: ManagerRow): MenuItem[] {
      const model = row.model;
      const database = this.topRow(row.parentKey);
      const items: MenuItem[] = [
         this.item("edit", "_#(js:Edit...)", !model.editable, () => this.edit(row)),
         this.item("rename", "_#(js:Rename)", !model.editable, () => this.renameModel(row)),
         this.item("delete", "_#(js:Delete)", !model.deletable, () => this.deleteModel(row))
      ];

      if(model.kind === "physicalView") {
         items.push(this.item("newLogicalModel", "_#(js:New Logical Model)", !model.editable,
            () => this.ds.newLogicalModel(model)));
      }

      if(this.enterprise && model.kind !== "vpm") {
         items.push(this.item("extend",
            model.kind === "physicalView" ? "_#(js:Create Extended View)" :
               "_#(js:Create Extended Model)",
            !(database?.info.editable && model.editable),
            () => this.ds.createExtended(model)));
      }

      items.push(this.item("details", "_#(js:Details)", false, () => this.openOverlay("row", true)));
      return items;
   }

   /** The menu of a worksheet row, a worksheet folder row, or the Private folder. */
   private worksheetMenuItems(row: ManagerRow): MenuItem[] {
      const info = row.info;

      if(row.pinned) {
         return [this.item("open", "_#(js:Open)", false, () => this.activate(row))];
      }

      const changeReason = "_#(js:You don't have permission to change this item)";
      const deleteReason = "_#(js:You don't have permission to delete this item)";
      const items: MenuItem[] = [
         this.item("details", "_#(js:Details)", false, () => this.openOverlay("row", true))
      ];

      if(!row.folder) {
         items.push(this.item("open", "_#(js:Open)", false, () => this.edit(row)));
      }

      items.push(this.item("rename", "_#(js:Rename)", !info.editable, () => this.renameRow(row),
         info.editable ? undefined : changeReason));
      items.push(this.item("move", "_#(js:Move)", !(info.editable && info.deletable),
         () => this.moveInfos([info]),
         info.editable ? (info.deletable ? undefined : deleteReason) : changeReason));
      items.push(this.item("delete", "_#(js:Delete)", !info.deletable,
         () => this.deleteRows(this.selected.has(row.key) ? this.topSelectedRows : [row]),
         info.deletable ? undefined : deleteReason));
      return items;
   }

   /**
    * The menu of a dashboard row, a dashboard folder row, or the Private folder: the server sends
    * no per-row flags, so Rename and Delete are always enabled and a refusal is the server's
    * message. Dashboards have no Details and no Move item.
    */
   private dashboardMenuItems(row: ManagerRow): MenuItem[] {
      if(row.pinned) {
         return [this.item("open", "_#(js:Open)", false, () => this.activate(row))];
      }

      const items: MenuItem[] = [];

      if(!row.folder) {
         items.push(this.item("open", "_#(js:Open)", false, () => this.edit(row)));
         items.push(this.item("openMeta", "_#(js:Open in Metadata mode)", false,
            () => this.openAlternate(row)));
      }

      items.push(this.item("rename", "_#(js:Rename)", false, () => this.renameRow(row)));
      items.push(this.item("delete", "_#(js:Delete)", false,
         () => this.deleteRows(this.selected.has(row.key) ? this.topSelectedRows : [row])));
      return items;
   }

   /**
    * The menu of a Library row: Open, Rename, Delete for a style folder, a style and a script (no
    * disabled states: a server refusal is the message line); the two section rows have Open only.
    */
   private libraryMenuItems(row: ManagerRow): MenuItem[] {
      const items: MenuItem[] = [
         this.item("open", "_#(js:Open)", false, () => this.activate(row))
      ];

      if(row.info.editable) {
         items.push(this.item("rename", "_#(js:Rename)", false, () => this.renameRow(row)));
         items.push(this.item("delete", "_#(js:Delete)", false,
            () => this.deleteRows([row])));
      }

      return items;
   }

   private rowMenuItems(row: ManagerRow): MenuItem[] {
      if(this.rootPage) {
         return this.library ? this.libraryMenuItems(row) :
            this.profile.kind === "dashboard" ? this.dashboardMenuItems(row) :
            this.worksheetMenuItems(row);
      }

      if(row.model) {
         return this.modelMenuItems(row);
      }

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
         () => this.deleteRows(this.selected.has(row.key) ? this.topSelectedRows : [row])));

      const type = info.type?.name;

      if(!row.folder && (type === "DATABASE" || type === "DATA_SOURCE")) {
         items.push(this.item("newQuery", "_#(js:New Query)", !info.queryCreatable, () =>
            this.ds.newQuery(info)));
      }

      if(this.isDatabase(row)) {
         items.push(this.item("newDataModel", "_#(js:New data model...)", !info.editable,
            () => this.newDataModel(row), info.editable ? undefined : this.newModelReason));
         items.push(this.item("modelBrowser", "_#(js:Data model browser...)", false,
            () => this.openModelBrowser(row)));

         if(this.vpmAvailable) {
            items.push(this.item("vpmBrowser", "_#(js:VPM browser...)", false,
               () => this.openVpmBrowser(row)));
         }
      }

      return items;
   }

   // ---- actions ------------------------------------------------------------------------

   get createReason(): string {
      return this.canCreate ? null : this.texts.createReason;
   }

   /** The primary button: New data source, or the strategy's own New. */
   newDataSource(): void {
      if(!this.canCreate) {
         return;
      }

      if(this.strategy.newItem) {
         this.strategy.newItem(this.path);
      }
      else {
         this.ds.openListing(this.path);
      }
   }

   get newModelReason(): string {
      return "_#(js:You don't have permission to create data models here)";
   }

   openModelEntry(entry: DataModelEntry): void {
      if(entry.editable) {
         this.ds.openModel(entry);
      }
   }

   newDataModel(row: ManagerRow): void {
      if(this.isDatabase(row) && row.info.editable) {
         this.ds.newDataModel(row.key);
      }
   }

   openModelBrowser(row: ManagerRow): void {
      if(this.isDatabase(row)) {
         this.ds.openModelBrowser(row.key);
      }
   }

   openVpmBrowser(row: ManagerRow): void {
      if(this.isDatabase(row) && this.vpmAvailable) {
         this.ds.openVpmBrowser(row.key);
      }
   }

   renameModel(row: ManagerRow): void {
      if(row?.model?.editable) {
         this.ds.renameModel(row.model, (newName?: string) => {
            if(newName && newName !== row.model.name) {
               this.renamedKeys.set(row.key, this.childKey({ ...row.model, name: newName }));
            }

            this.modelsChanged();
         });
      }
   }

   deleteModel(row: ManagerRow): void {
      if(row?.model?.deletable) {
         this.ds.deleteModel(row.model, () => this.modelsChanged());
      }
   }

   private modelsChanged(): void {
      this.scheduleSilentReload();
      this.strategy.notifyChanged();
   }

   edit(row: ManagerRow): void {
      if(row?.model) {
         if(row.model.editable) {
            this.ds.openModel(row.model);
         }

         return;
      }

      // a worksheet opens for whoever can read it; a data source needs the edit right
      if(!row || row.folder || (!this.rootPage && !row.info.editable)) {
         return;
      }

      this.strategy.openEditor(row.info, this.path);
   }

   showInfo(row: ManagerRow): void {
      this.strategy.showInfo?.(row.info);
   }

   /** "Open in Metadata mode" of a dashboard. */
   openAlternate(row: ManagerRow): void {
      if(row && !row.folder && !row.placeholder) {
         this.strategy.openAlternate?.(row.info);
      }
   }

   /** Rename of a row; the focus stays on the renamed row. */
   renameRow(row: ManagerRow): void {
      if(!this.strategy.rename || !row || !row.info.editable) {
         return;
      }

      this.strategy.rename(row.info, select => {
         this.selected.clear();
         this.changed(select);
      });
   }

   refreshMetadata(row: ManagerRow): void {
      this.ds.refreshMetadata(row.info.path).subscribe({
         next: () => this.notify("_#(js:data.datasources.refreshSuccess)"),
         error: () => this.notify("_#(js:data.datasources.refreshError)")
      });
   }

   newFolder(): void {
      if(!this.canCreate) {
         return;
      }

      this.strategy.newFolder(this.path, message => this.notify(message), () => this.changed());
   }

   renameFolder(row: ManagerRow): void {
      if(this.rootPage) {
         this.renameRow(row);
         return;
      }

      this.renameFolderInfo(row.info);
   }

   private renameFolderInfo(info: DataSourceInfo): void {
      if(!info) {
         return;
      }

      this.strategy.renameFolder(info, () => this.changed());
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

      this.strategy.move(movable, this.path, done, fail);
   }

   deleteRows(rows: ManagerRow[]): void {
      this.deleteInfos(rows.map(r => r.info));
   }

   deleteInfos(infos: DataSourceInfo[]): void {
      const items = infos.filter(i => !!i);

      if(items.length === 0 || items.some(i => !i.deletable)) {
         return;
      }

      const next = this.rootPage ? this.focusAfterDelete(items) : undefined;

      // runs once the server answered: a refused or cancelled delete keeps selection and focus
      this.strategy.delete(items, (success, message) => {
         if(success) {
            this.selected.clear();

            if(next === null) {
               this.pendingHeadingFocus = true;
            }

            // the next row takes the focus only; it is not selected
            this.changed(next, false);
         }

         this.notify(message);
      });
   }

   /**
    * After a delete the focus goes to the next row, else the previous row, else the page heading
    * (null). Selection and focus are not kept for a deleted row.
    */
   private focusAfterDelete(items: DataSourceInfo[]): string {
      const gone = new Set(items.map(i => i.path));
      const rows = this.rows;
      const index = Math.max(...items.map(i => rows.findIndex(r => r.key === i.path)));
      const after = rows.slice(index + 1).find(r => !gone.has(r.key));
      const before = rows.slice(0, Math.min(...items.map(i => rows.findIndex(r => r.key === i.path))))
         .reverse().find(r => !gone.has(r.key));
      return (after ?? before)?.key ?? null;
   }

   /** Something changed on the server: reload and let the sidebar tree follow. */
   private changed(select: string = null, pick: boolean = true): void {
      if(select && !this.searching) {
         this.focusAfterLoad = true;
         this.load(select, pick);
      }
      else {
         this.reload();
      }

      this.strategy.notifyChanged();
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
      const rows = this.topSelectedRows;
      return rows.every(r => r.info.editable && r.info.deletable) ? null :
         "_#(js:You don't have permission to move all the selected items)";
   }

   get bulkDeleteReason(): string {
      const rows = this.topSelectedRows;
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

   get panelMode(): "none" | "source" | "folder" | "multi" | "model" {
      const rows = this.panelRows;

      if(rows.length === 0) {
         return "none";
      }

      if(rows.length > 1) {
         return "multi";
      }

      if(rows[0].model) {
         return "model";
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
      return ExpandStringDirective.expandString("_#(js:{0} selected)",
         [String(this.topSelectedRows.length)]);
   }

   /** The line under the search box: a search of a dashboard page is a filter of the shown folder. */
   get searchNote(): string {
      return !this.isRoot && !this.loadError ? (this.texts.searchNote ?? null) : null;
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

   /** The text of the date column of a row. */
   dateLabel(row: ManagerRow): string {
      return this.strategy.dateText ? this.strategy.dateText(row.info) : row.info.createdDateLabel;
   }

   /** The Created by cell: blank for a folder of Data Sources; blank for the Private folder. */
   createdByText(row: ManagerRow): string {
      return (this.rootPage ? row.pinned : row.folder) ? "" : row.info.createdBy;
   }

   /** The Created line of the panel. */
   createdLabel(row: ManagerRow): string {
      return this.strategy.createdText ? this.strategy.createdText(row.info) :
         row.info.createdDateLabel;
   }

   /** The folder line of the panel of a worksheet or folder. */
   folderOf(row: ManagerRow): string {
      return this.locationLabel(row);
   }

   typeIcon(row: ManagerRow): string {
      if(this.strategy.rowIcon && !row.model && !row.placeholder) {
         return this.strategy.rowIcon(row.info);
      }

      if(row.model) {
         return row.model.kind === "physicalView" ? "partition-icon" :
            row.model.kind === "logicalModel" ? "logical-model-icon" : "vpm-icon";
      }

      if(row.placeholder) {
         return row.placeholder === "failed" ? "alert-circle-icon" : "loading-icon--spin";
      }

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
      if(row.placeholder) {
         return null;
      }

      if(row.model) {
         return row.model.name + ", " + this.kindLabel(row.model.kind) +
            (row.model.folder ? ", _#(js:folder) " + row.model.folder : "");
      }

      if(this.library) {
         return row.info.name;
      }

      const long = this.countLongText(row);

      if(long) {
         return row.info.name + ": " + long;
      }

      const parts = [row.info.name];
      const dropped: string[] = [];

      if(!this.hasColumn("type")) {
         dropped.push((row.folder ? this.folderLabel : row.info.type?.label) ?? "");
      }

      if(!this.hasColumn("createdBy") && row.info.createdBy) {
         dropped.push(row.info.createdBy);
      }

      if(!this.hasColumn("created") && this.dateLabel(row)) {
         dropped.push(this.dateLabel(row));
      }

      if(this.searching && this.profile.columns.display.includes("location") &&
         !this.hasColumn("location"))
      {
         dropped.push(this.locationLabel(row));
      }

      return dropped.length > 0 ? parts.concat(dropped.filter(d => !!d)).join(" - ") : row.info.name;
   }

   typeLabel(row: ManagerRow): string {
      if(row.model) {
         return this.kindLabel(row.model.kind);
      }

      return row.folder ? this.folderLabel : (row.info.type?.label ?? "");
   }

   // ---- drag and drop ------------------------------------------------------------------

   onDragStart(row: ManagerRow, event: DragEvent): void {
      // model rows are not draggable
      if(row.level > 1) {
         event.preventDefault();
         return;
      }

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

      this.strategy.moveInto(infos, target, () => this.changed());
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
      // a root with only the Private folder keeps its grid (see emptyBelowKind)
      if(this.loading || this.loadError || this.rows.length > 0 ||
         (this.searching && this.rows.length > 0))
      {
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

   /**
    * The root holds only the Private folder: the grid stays (the Private row must stay reachable)
    * and the empty text of the page is shown below it.
    */
   get emptyBelowKind(): "none" | "noSources" | "noAccess" {
      if(!this.rootPage || this.loading || this.loadError || this.searching || this.rows.length === 0 ||
         this.rows.some(r => !r.pinned))
      {
         return "none";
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
