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
import {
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
import { isDatabase, toInsertItems, WSInsertItem } from "./ws-insert-list";

/**
 * Bug #86265: the Insert tab of a worksheet (modern look). It lists what the toolbar's Add menu
 * lists and opens the same dialogs: the toolbar owns the dialog templates, the data source lists
 * and the rules, so this pane only calls into it.
 *
 * Bug #86266: below the create rows, the existing data a worksheet accepts, one level at a time.
 * The levels come from the asset tree's endpoint (so its permissions apply), and an item is
 * dragged or added exactly as from the tree.
 */
@Component({
   selector: "ws-insert-pane",
   templateUrl: "ws-insert-pane.component.html",
   styleUrls: ["ws-insert-pane.component.scss"],
   imports: [NgbTooltip, VariableInputDialog]
})
export class WSInsertPane implements OnInit, OnChanges, OnDestroy {
   @Input() toolbar: ComposerToolbarComponent;
   @Input() worksheet: Worksheet;
   /** Items to put into the worksheet without a drag. */
   @Output() addAssets = new EventEmitter<AssetEntry[]>();
   @ViewChild("variableInputDialog") variableInputDialog: TemplateRef<any>;

   /** The levels stepped into, empty at the top. */
   path: WSInsertLevel[] = [];
   items: WSInsertItem[] = [];
   search = "";
   loading = false;
   failed = false;
   dialogData: VariableInputDialogModel;

   private readonly assetTreeService = inject(AssetTreeService);
   private readonly dragService = inject(DragService);
   private readonly modalService = inject(NgbModal);
   private readonly changeDetector = inject(ChangeDetectorRef);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
   private subscription = new Subscription();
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

   ngOnDestroy(): void {
      this.loadId++;
      this.subscription.unsubscribe();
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

   get visibleItems(): WSInsertItem[] {
      return this.items.filter(item => this.matches(item.label));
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
   }

   // a keyboard or assistive technology click has no pointer (detail 0)
   open(event: MouseEvent, item: WSInsertItem): void {
      const pointer = event.detail > 0;
      this.show([...this.path, {entry: item.node.data, label: item.label}]);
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

   private matches(label: string): boolean {
      return !this.search || label.toLocaleLowerCase().includes(this.search.toLocaleLowerCase());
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

      this.subscription = (level ? this.requestLevel() : this.requestTop()).subscribe({
         next: result => {
            if(result.parameters?.length) {
               this.askParameters(result, loadId, focusEntry, pointer);
               return;
            }

            this.loading = false;
            this.items = toInsertItems(
               result.treeNodeModel.children, level, this.worksheet?.id);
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
