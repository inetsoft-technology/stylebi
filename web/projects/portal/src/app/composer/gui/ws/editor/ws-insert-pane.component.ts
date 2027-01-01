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
import {
   AfterViewChecked,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   inject,
   Input,
   OnChanges,
   OnDestroy,
   OnInit,
   Output,
   SimpleChanges,
   TemplateRef,
   ViewChild
} from "@angular/core";
import { NgbModal, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { Observable, of, Subscription } from "rxjs";
import { map, switchMap } from "rxjs/operators";
import { AssetEntry } from "../../../../../../../shared/data/asset-entry";
import { AssetType } from "../../../../../../../shared/data/asset-type";
import { Tool } from "../../../../../../../shared/util/tool";
import { CollectParametersOverEvent } from "../../../../common/event/collect-parameters-over-event";
import { AssetTreeService } from "../../../../widget/asset-tree/asset-tree.service";
import { LoadAssetTreeNodesEvent } from "../../../../widget/asset-tree/load-asset-tree-nodes-event";
import { LoadAssetTreeNodesValidator } from "../../../../widget/asset-tree/load-asset-tree-nodes-validator";
import { VariableInputDialogModel } from "../../../../widget/dialog/variable-input-dialog/variable-input-dialog-model";
import { VariableInputDialog } from "../../../../widget/dialog/variable-input-dialog/variable-input-dialog.component";
import { DragService } from "../../../../widget/services/drag.service";
import { Worksheet } from "../../../data/ws/worksheet";
import { WSInsertLevel } from "../../../data/ws/ws-insert-level";
import { ComposerToolbarComponent } from "../../toolbar/composer-toolbar.component";
import {
   isDatabase,
   toInsertHits,
   toInsertItems,
   WSInsertItem,
   WSInsertSearchHit
} from "./ws-insert-list";
import { WSInsertLocation } from "./ws-insert-location.directive";

const SEARCH_URL = "../api/composer/ws/insert/search";
/** The pause after typing before the levels below are searched. */
const SEARCH_DELAY = 300;
/** The most hits below the open level. */
const MAX_HITS = 100;
/** The most source names a note names. */
const MAX_NAMES = 3;

/** The answer of the search endpoint. */
interface SearchResult {
   hits: WSInsertSearchHit[];
   more: boolean;
   tablesMissing: boolean;
   signIn: string[];
   notConnected: string[];
   timedOut: boolean;
}

/**
 * Bug #86265: the Insert tab of a worksheet (modern look). It lists what the toolbar's Add menu
 * lists and opens the same dialogs: the toolbar owns the dialog templates, the data source lists
 * and the rules, so this pane only calls into it.
 *
 * Bug #86266: below the create rows, the existing data a worksheet accepts, one level at a time.
 * The levels come from the asset tree's endpoint (so its permissions apply), and an item is
 * dragged or added exactly as from the tree.
 *
 * Bug #86431: the search covers the open level and everything below it. The open level filters at
 * once; the deeper hits, and the notes on what was not searched, come from the search endpoint.
 */
@Component({
   selector: "ws-insert-pane",
   templateUrl: "ws-insert-pane.component.html",
   styleUrls: ["ws-insert-pane.component.scss"],
   imports: [NgbTooltip, VariableInputDialog, WSInsertLocation]
})
export class WSInsertPane implements OnInit, OnChanges, AfterViewChecked, OnDestroy {
   @Input() toolbar: ComposerToolbarComponent;
   @Input() worksheet: Worksheet;
   /** Items to put into the worksheet without a drag. */
   @Output() addAssets = new EventEmitter<AssetEntry[]>();
   @ViewChild("variableInputDialog") variableInputDialog: TemplateRef<any>;
   @ViewChild("announcer", {static: true}) announcer: ElementRef<HTMLElement>;

   /** The levels stepped into, empty at the top. */
   path: WSInsertLevel[] = [];
   items: WSInsertItem[] = [];
   search = "";
   loading = false;
   failed = false;
   dialogData: VariableInputDialogModel;

   /** The search below the open level: none there, waiting for the answer, answered or failed. */
   deep: "none" | "pending" | "done" | "failed" = "none";
   /** The database-table step. */
   tables: "idle" | "searching" | "done" = "idle";
   retrying = false;
   hits: WSInsertItem[] = [];
   signIn: string[] = [];
   notConnected: string[] = [];
   timedOut = false;
   private tablesMissing = false;
   private more = false;
   // of the database-table step
   private addedCount = 0;
   private tableMore = false;

   private readonly assetTreeService = inject(AssetTreeService);
   private readonly dragService = inject(DragService);
   private readonly modalService = inject(NgbModal);
   private readonly changeDetector = inject(ChangeDetectorRef);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
   private readonly http = inject(HttpClient);
   private subscription = new Subscription();
   private searchSubscription = new Subscription();
   private searchTimer: ReturnType<typeof setTimeout>;
   private announced: string[] = [];
   // counts the loads, so a late dialog answer of a level left meanwhile is ignored
   private loadId = 0;
   private sheetId: number;
   private started = false;
   // set while the pane moves the focus after a pointer action, which must not open a tooltip
   private quietFocus = false;

   // the pane is created each time the tab is shown, so a data source added meanwhile appears
   ngOnInit(): void {
      this.toolbar.loadDataSources();
      this.started = true;
      this.restore();
   }

   ngOnChanges(changes: SimpleChanges): void {
      // every edit replaces the worksheet object, only another worksheet changes the level
      if(this.started && changes["worksheet"]) {
         if(this.worksheet?.localId !== this.sheetId) {
            this.restore();
         }
         else if(this.worksheet) {
            this.worksheet.insertPath = this.path;
         }
      }
   }

   // one region announces: the messages that appear together are one run of sentences
   ngAfterViewChecked(): void {
      const messages = this.messages;
      const added = messages.filter(message => !this.announced.includes(message));
      this.announced = messages;

      if(added.length) {
         this.announcer.nativeElement.textContent = added
            .map((message, i) => i < added.length - 1 && !/[.!?…”"]$/.test(message) ?
               message + "." : message)
            .join(" ");
      }
      else if(!messages.length) {
         this.announcer.nativeElement.textContent = "";
      }
   }

   ngOnDestroy(): void {
      this.loadId++;
      this.subscription.unsubscribe();
      this.cancelSearch();
   }

   get disabled(): boolean {
      return this.toolbar.worksheetOperationsDisabled;
   }

   get level(): WSInsertLevel {
      return this.path[this.path.length - 1];
   }

   get searchLabel(): string {
      return this.level ?
         Tool.formatCatalogString("_#(js:composer.ws.insert.searchIn)", [this.level.label]) :
         "_#(js:Search)";
   }

   get trimmed(): string {
      return this.search.trim();
   }

   get visibleItems(): WSInsertItem[] {
      return this.items.filter(item => this.matches(item.label));
   }

   /** The result rows: the open level's matches, then the deeper hits. */
   get rows(): WSInsertItem[] {
      return [...this.visibleItems, ...this.hits];
   }

   /** "Searching inside folders..."; a retried search shows it on its button instead. */
   get searchingBelow(): boolean {
      return this.deep === "pending" && !this.retrying;
   }

   get noMatchText(): string {
      if(!this.trimmed || this.loading || this.failed ||
         this.deep === "pending" || this.deep === "failed" ||
         this.rows.length || this.tabularTypes.length)
      {
         return null;
      }

      const searched = !this.signIn.length && !this.notConnected.length && !this.timedOut &&
         !(this.tablesMissing && this.tables !== "done");

      if(!searched) {
         return "_#(js:composer.ws.insert.noMatchSearched)";
      }

      return this.level ?
         this.format("_#(js:composer.ws.insert.noMatchForIn)", this.trimmed, this.level.label) :
         this.format("_#(js:composer.ws.insert.noMatchFor)", this.trimmed);
   }

   get signInNote(): string {
      return this.signIn.length ?
         this.format("_#(js:composer.ws.insert.signInNeeded)", this.names(this.signIn)) : null;
   }

   get connectNote(): string {
      return this.notConnected.length ?
         this.format("_#(js:composer.ws.insert.noConnection)", this.names(this.notConnected)) :
         null;
   }

   get capNote(): string {
      if(this.tables === "done" && this.tableMore) {
         return "_#(js:composer.ws.insert.capped)";
      }

      if(this.deep !== "done") {
         return null;
      }

      // at 100 the database-table step is not offered, so the note says tables are left out
      if(this.tablesMissing && this.tables === "idle" && this.hits.length >= MAX_HITS) {
         return "_#(js:composer.ws.insert.cappedTables)";
      }

      return this.more ? "_#(js:composer.ws.insert.capped)" : null;
   }

   get tablesOffered(): boolean {
      return this.deep === "done" && this.tables === "idle" && this.tablesMissing &&
         this.hits.length < MAX_HITS;
   }

   /** What the database-table step says when it added nothing; it claims no more than it did. */
   get noTablesText(): string {
      if(this.tables !== "done" || this.addedCount || this.notConnected.length || this.timedOut) {
         return null;
      }

      if(this.signIn.length) {
         return "_#(js:composer.ws.insert.noTablesSearched)";
      }

      return this.level ?
         this.format("_#(js:composer.ws.insert.noTablesIn)", this.level.label) :
         "_#(js:composer.ws.insert.noTables)";
   }

   get hasNotes(): boolean {
      return this.deep === "failed" || this.retrying || !!this.signInNote || !!this.connectNote ||
         this.timedOut || !!this.capNote || this.tablesOffered || this.tables === "searching" ||
         !!this.noTablesText;
   }

   /** What the status region says now, in the order shown. */
   private get messages(): string[] {
      if(this.loading) {
         return ["_#(js:Loading)..."];
      }

      if(this.failed) {
         return ["_#(js:composer.ws.insert.failed)"];
      }

      if(!this.trimmed) {
         return this.items.length || this.tabularTypes.length ?
            [] : ["_#(js:composer.ws.insert.empty)"];
      }

      if(this.searchingBelow || this.retrying) {
         return ["_#(js:composer.ws.insert.searchingFolders)"];
      }

      if(this.deep === "pending") {
         return [];
      }

      // the hits of the database-table step are counted apart
      const count = this.rows.length - this.addedCount + this.tabularTypes.length;

      return [
         count === 1 ? "_#(js:composer.ws.insert.oneMatch)" :
            count > 1 ? this.format("_#(js:composer.ws.insert.matches)", count) : null,
         this.noMatchText,
         this.deep === "failed" ? "_#(js:composer.ws.insert.searchFailed)" : null,
         this.signInNote,
         this.connectNote,
         this.timedOut ? "_#(js:composer.ws.insert.timedOut)" : null,
         this.capNote,
         this.tablesOffered ? "_#(js:composer.ws.insert.tablesNotIncluded)" : null,
         this.tables === "searching" ? "_#(js:composer.ws.insert.searchingTables)" : null,
         this.addedCount === 1 ? "_#(js:composer.ws.insert.oneMoreMatch)" :
            this.addedCount > 1 ?
               this.format("_#(js:composer.ws.insert.moreMatches)", this.addedCount) : null,
         this.noTablesText
      ].filter(message => !!message);
   }

   /** The description of a hit: its kind and the full path, shortened on screen or not. */
   description(item: WSInsertItem): string {
      return this.format("_#(js:composer.ws.insert.hitDescription)",
                         item.kind, item.location.join(", "));
   }

   fullPath(item: WSInsertItem): string {
      return item.location.join(" › ");
   }

   /** The tabular query rows, shown under the top level only. */
   get tabularTypes(): any[] {
      return this.level ? [] : (this.toolbar.tabularDataSourceTypes || []).filter(type =>
         type.exists && this.matches(this.toolbar.getTabularLabel(type) + " _#(js:Query)"));
   }

   /** The data source of the Add menu's query entry for a database source, if it has one. */
   queryDataSource(entry: AssetEntry): string {
      return isDatabase(entry) ?
         this.toolbar.databaseDataSources?.find(source => source.name === entry.path)?.name :
         undefined;
   }

   query(dataSource: string): void {
      this.toolbar.newDatabaseQuery(dataSource, false);
   }

   onSearch(value: string): void {
      this.search = value;
      this.startSearch();
   }

   // Escape on a field with text only clears it; on an empty one it does what it did
   escape(event: Event): void {
      if(this.search) {
         event.preventDefault();
         event.stopPropagation();
         this.clearSearch();
      }
   }

   clearSearch(): void {
      this.onSearch("");
      this.focus(".ws-insert-search input", false);
   }

   searchAll(event: MouseEvent): void {
      const pointer = event.detail > 0;
      this.path = [];

      if(this.worksheet) {
         this.worksheet.insertPath = this.path;
      }

      this.load();
      this.focus(".ws-insert-search input", pointer);
   }

   retrySearch(): void {
      if(!this.retrying) {
         this.retrying = true;
         this.deep = "pending";
         this.send(false);
      }
   }

   searchTables(event: MouseEvent): void {
      if(this.tables === "idle") {
         this.tables = "searching";
         this.send(true, event.detail > 0);
      }
   }

   // a keyboard or assistive technology click has no pointer (detail 0)
   open(event: MouseEvent, item: WSInsertItem): void {
      const pointer = event.detail > 0;
      this.show(
         [...this.path, ...(item.ancestors || []), {entry: item.node.data, label: item.label}]);
      this.focus(".ws-insert-back", pointer);
   }

   back(event: MouseEvent): void {
      const pointer = event.detail > 0;
      const left = this.level.entry.identifier;
      this.show(this.path.slice(0, -1), left, pointer);
      this.focus(this.level ? ".ws-insert-back" : ".ws-insert-search input", pointer);
   }

   retry(event: MouseEvent): void {
      const pointer = event.detail > 0;
      this.load();
      this.focus(this.level ? ".ws-insert-back" : ".ws-insert-search input", pointer);
   }

   /** Add with the keyboard or assistive technology, which click without a pointer. */
   add(event: Event, item: WSInsertItem): void {
      event.preventDefault();

      if(!this.disabled && !(event as KeyboardEvent).repeat) {
         this.addAssets.emit([item.node.data]);
      }
   }

   click(event: MouseEvent, item: WSInsertItem): void {
      if(event.detail === 0) {
         this.add(event, item);
      }
   }

   /** The drag data of the same item in the asset tree. */
   dragStart(event: DragEvent, item: WSInsertItem): void {
      const dragName = item.node.dragName;
      const entries = [item.node.data];
      this.dragService.reset();
      Tool.setTransferData(event.dataTransfer, {dragName: [dragName], [dragName]: entries});
      this.dragService.put(dragName, JSON.stringify(entries));
   }

   focusName(tooltip: NgbTooltip, name: HTMLElement): void {
      if(!this.quietFocus) {
         this.showName(tooltip, name);
      }
   }

   /** Show the full name of a row whose name is cut. */
   showName(tooltip: NgbTooltip, name: HTMLElement): void {
      if(name.scrollWidth > name.clientWidth) {
         tooltip.open();
      }
   }

   focusHit(tooltip: NgbTooltip, item: WSInsertItem, name: HTMLElement, row: HTMLElement): void {
      if(!this.quietFocus) {
         this.showHit(tooltip, item, name, row);
      }
   }

   /** Show the name and location of a row of which either is shortened. */
   showHit(tooltip: NgbTooltip, item: WSInsertItem, name: HTMLElement, row: HTMLElement): void {
      const place = row.querySelector<HTMLElement>(".ws-insert-location");

      // a hit's tooltip shows its location too
      if(!item.location) {
         this.showName(tooltip, name);
      }
      else if(name.scrollWidth > name.clientWidth || place.scrollWidth > place.clientWidth ||
         place.textContent !== this.fullPath(item))
      {
         tooltip.open({item});
      }
   }

   private matches(label: string): boolean {
      return !this.trimmed ||
         label.toLocaleLowerCase().includes(this.trimmed.toLocaleLowerCase());
   }

   private format(text: string, ...values: any[]): string {
      return Tool.formatCatalogString(text, values);
   }

   private names(names: string[]): string {
      const named = names.slice(0, MAX_NAMES).join(", ");
      return names.length > MAX_NAMES ?
         named + " " + this.format("_#(js:and {0} more)", names.length - MAX_NAMES) : named;
   }

   // a level with nothing below it starts no deeper search
   private get hasBelow(): boolean {
      switch(this.level?.entry.type) {
      case AssetType.LOGIC_MODEL:
         return false;
      // a Tables, Views or Synonyms folder, or a schema folder: only schema folders go deeper
      case AssetType.PHYSICAL_FOLDER:
         return this.items.some(item => item.node.data.type === AssetType.PHYSICAL_FOLDER);
      default:
         return true;
      }
   }

   private cancelSearch(): void {
      clearTimeout(this.searchTimer);
      this.searchSubscription.unsubscribe();
   }

   /** Drop the deeper hits and notes, and search again once typing pauses. */
   private startSearch(): void {
      this.cancelSearch();
      this.deep = "none";
      this.tables = "idle";
      this.retrying = false;
      this.hits = [];
      this.signIn = [];
      this.notConnected = [];
      this.timedOut = this.tablesMissing = this.more = this.tableMore = false;
      this.addedCount = 0;

      if(this.trimmed && !this.loading && !this.failed && this.hasBelow) {
         this.deep = "pending";
         this.searchTimer = setTimeout(() => this.send(false), SEARCH_DELAY);
      }
   }

   private send(tables: boolean, pointer?: boolean): void {
      const parent = this.path[this.path.length - 2];
      this.searchSubscription = this.http.post<SearchResult>(SEARCH_URL, {
         entry: this.level?.entry || null,
         parent: parent?.entry || null,
         query: this.trimmed,
         worksheetId: this.worksheet?.id || null,
         tables,
         shown: tables ? this.hits.map(hit => hit.key) : []
      }).subscribe({
         next: result => tables ? this.showTables(result, pointer) : this.showHits(result),
         error: () => this.searchFailed(tables)
      });
   }

   private showHits(result: SearchResult): void {
      const retried = this.retrying && this.focused(".ws-insert-search-retry");
      this.retrying = false;
      this.deep = "done";
      this.hits = toInsertHits(result.hits, this.worksheet?.id);
      this.more = result.more;
      this.tablesMissing = result.tablesMissing;
      this.signIn = result.signIn;
      this.changeDetector.detectChanges();

      if(retried) {
         // the first row the retry added; the open level's matches were already shown
         this.moveFocus(this.rowElement(this.hits[0]) ||
                        this.find(".ws-insert-search input"), false);
      }
   }

   private showTables(result: SearchResult, pointer: boolean): void {
      // focus moves only if it is still on the button
      const onButton = this.focused(".ws-insert-search-tables");
      const added = toInsertHits(result.hits, this.worksheet?.id);
      this.tables = "done";
      this.addedCount = added.length;
      this.tableMore = result.more;
      // rows already shown do not move
      this.hits = [...this.hits, ...added];
      this.signIn = Array.from(new Set([...this.signIn, ...result.signIn]));
      this.notConnected = result.notConnected;
      this.timedOut = result.timedOut;
      this.changeDetector.detectChanges();

      if(onButton) {
         this.moveFocus(added.length ? this.rowElement(added[0]) : this.find(
            ".ws-insert-note--connect, .ws-insert-note--time, .ws-insert-note--no-tables"),
            pointer);
      }
   }

   private searchFailed(tables: boolean): void {
      if(tables) {
         this.tables = "idle";
      }
      else {
         const retried = this.retrying;
         this.retrying = false;
         this.deep = "failed";
         this.changeDetector.detectChanges();

         if(retried && this.focused("body")) {
            this.moveFocus(this.find(".ws-insert-search-retry"), false);
         }
      }

      this.changeDetector.markForCheck();
   }

   private find(selector: string): HTMLElement {
      return this.host.nativeElement.querySelector<HTMLElement>(selector);
   }

   private focused(selector: string): boolean {
      return !!document.activeElement?.matches(selector);
   }

   private rowElement(item: WSInsertItem): HTMLElement {
      return item && Array.from(
         this.host.nativeElement.querySelectorAll<HTMLElement>("[data-key]"))
         .find(element => element.getAttribute("data-key") === item.key);
   }

   private restore(): void {
      this.sheetId = this.worksheet?.localId;
      this.show(this.worksheet?.insertPath || []);
   }

   private show(path: WSInsertLevel[], focusEntry?: string, pointer?: boolean): void {
      this.path = path;

      if(this.worksheet) {
         this.worksheet.insertPath = path;
      }

      this.search = "";
      this.load(focusEntry, pointer);
   }

   private load(focusEntry?: string, pointer?: boolean): void {
      const loadId = ++this.loadId;
      const level = this.level;
      this.subscription.unsubscribe();
      this.items = [];
      this.loading = true;
      this.failed = false;
      this.startSearch();

      this.subscription = (level ? this.requestLevel() : this.requestTop()).subscribe({
         next: result => {
            if(result.parameters?.length) {
               this.askParameters(result, loadId, focusEntry, pointer);
               return;
            }

            this.loading = false;
            this.items = toInsertItems(
               result.treeNodeModel.children, level, this.worksheet?.id);
            // a search typed while the level loaded applies now
            this.startSearch();
            this.changeDetector.detectChanges();
            this.focusRow(focusEntry, pointer);
         },
         error: () => this.fail()
      });
   }

   private fail(): void {
      this.loading = false;
      this.failed = true;
      this.changeDetector.markForCheck();
   }

   private request(entry?: AssetEntry): Observable<LoadAssetTreeNodesValidator> {
      const event = new LoadAssetTreeNodesEvent();
      event.setTargetEntry(entry);
      event.setPublish(true);
      // the flags of a worksheet's asset tree
      return this.assetTreeService.getAssetTreeNode(
         event, true, true, true, false, false, false, false, false, false, true, true);
   }

   /** The data sources and, if the user may use them, the worksheets. */
   private requestTop(): Observable<LoadAssetTreeNodesValidator> {
      return this.request().pipe(switchMap(roots => {
         const children = roots.treeNodeModel.children;
         const dataSources = children.find(n => n.data.type === AssetType.DATA_SOURCE_FOLDER);
         const worksheets = children.find(n => n.data.type === AssetType.FOLDER);
         const sources: Observable<LoadAssetTreeNodesValidator> = dataSources ?
            this.request(dataSources.data) :
            of({treeNodeModel: {children: []}, parameters: null});

         return sources.pipe(map(result => !worksheets || result.parameters?.length ? result : {
            parameters: null,
            treeNodeModel: {
               children: [...result.treeNodeModel.children, {
                  ...worksheets,
                  label: "_#(js:composer.ws.insert.worksheets)",
                  alias: null
               }]
            }
         }));
      }));
   }

   private requestLevel(): Observable<LoadAssetTreeNodesValidator> {
      const level = this.level;
      const parent = this.path[this.path.length - 2];

      // a data model folder only comes with its models inside its data source's answer
      if(level.entry.type === AssetType.DATA_MODEL_FOLDER && parent) {
         return this.request(parent.entry).pipe(map(result => result.parameters?.length ? result : {
            parameters: null,
            treeNodeModel: result.treeNodeModel.children
               .find(n => n.data.identifier === level.entry.identifier) || {children: []}
         }));
      }

      return this.request(level.entry);
   }

   /** A data source that needs a login or variables: the asset tree's dialog, then load again. */
   private askParameters(result: LoadAssetTreeNodesValidator, loadId: number,
                         focusEntry: string, pointer: boolean): void
   {
      this.dialogData = {varInfos: result.parameters};
      this.modalService.open(this.variableInputDialog, {backdrop: "static"}).result.then(
         (model: VariableInputDialogModel) => {
            if(loadId === this.loadId) {
               this.subscription = this.assetTreeService
                  .setConnectionVariables(new CollectParametersOverEvent(model.varInfos))
                  .subscribe({
                     error: () => this.fail(),
                     complete: () => this.load(focusEntry, pointer)
                  });
            }
         },
         () => {
            if(loadId === this.loadId) {
               this.fail();
            }
         });
   }

   // keep the focus inside the list when the level changes
   private focus(selector: string, pointer: boolean): void {
      this.changeDetector.detectChanges();
      this.moveFocus(this.host.nativeElement.querySelector<HTMLElement>(selector), pointer);
   }

   private moveFocus(element: HTMLElement, pointer: boolean): void {
      this.quietFocus = pointer;
      element?.focus();
      this.quietFocus = false;
   }

   // back on a level, return the focus to the row that was stepped into
   private focusRow(entry: string, pointer: boolean): void {
      const active = document.activeElement;

      // a search already typed keeps the focus in its box
      if(entry && !this.search && active?.matches(".ws-insert-back, .ws-insert-search input") &&
         this.host.nativeElement.contains(active))
      {
         const row = Array.from(
            this.host.nativeElement.querySelectorAll<HTMLElement>("[data-entry]"))
            .find(element => element.getAttribute("data-entry") === entry);
         this.moveFocus(row, pointer);
      }
   }
}
