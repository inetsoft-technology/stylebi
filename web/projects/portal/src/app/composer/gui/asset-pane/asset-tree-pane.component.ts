/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import { isLibrarySection, libraryLocation } from "../datasources-manager/library-strategy";
import { HttpClient } from "@angular/common/http";
import {
   ChangeDetectorRef,
   Component,
   DestroyRef,
   ElementRef,
   EventEmitter,
   HostBinding,
   HostListener,
   inject,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   OnInit,
   Output,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { AssetEntry, createAssetEntry } from "../../../../../../shared/data/asset-entry";
import { dashboardInfoKey } from "../../data/datasource-editor-request";
import { dashboardLocation } from "../datasources-manager/dashboard-strategy";
import { locationOf } from "../datasources-manager/worksheet-strategy";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { DatasourceModelsService, ModelKind } from "../../services/datasource-models.service";
import { decorateDataModels, isClientModel, isClientNode } from "./data-model-group";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { Tool } from "../../../../../../shared/util/tool";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { AssetConstants } from "../../../common/data/asset-constants";
import { AssetEntryHelper } from "../../../common/data/asset-entry-helper";
import { DragEvent } from "../../../common/data/drag-event";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { MessageCommand } from "../../../common/viewsheet-client/message-command";
import {
   ComposerContextProviderFactory,
   ContextProvider
} from "../../../vsobjects/context-provider.service";
import { AssetTreeComponent } from "../../../widget/asset-tree/asset-tree.component";
import { InputNameDialog } from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import { DomService } from "../../../widget/dom-service/dom.service";
import { ActionsContextmenuComponent } from "../../../widget/fixed-dropdown/actions-contextmenu.component";
import { DropdownOptions } from "../../../widget/fixed-dropdown/dropdown-options";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DragService } from "../../../widget/services/drag.service";
import { ModelService } from "../../../widget/services/model.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { OpenSheetEvent } from "../../data/open-sheet-event";
import { Sheet } from "../../data/sheet";
import { AssetOperationsContext, AssetOperationsService } from "./asset-operations.service";
import { RemoveAssetEvent } from "./remove-asset-event";
import { TabularDataSourceTypeModel } from "../../../../../../shared/util/model/tabular-data-source-type-model";
import { CurrentUser } from "../../../portal/current-user";
import { ComposerRecentService } from "../composer-recent.service";
import { TreeView } from "../../../widget/tree/tree.component";
import { Observable, of } from "rxjs";
import { catchError, map, shareReplay, switchMap } from "rxjs/operators";
import { OpenLibraryAssetEvent } from "../../data/open-libraryAsset-event";
import { ComposerTabModel } from "../composer-tab-model";
import { WizService } from "../wiz/services/wiz.service";
import { ROOT_PAGE_ID_PREFIX, RootPageKind, rootPageId } from "../../data/root-page-asset";

const REMOVE_ASSET_URI = "../api/composer/asset-tree/remove-asset";
const REMOVE_ASSET_CHECK_OPEN_SHEETS_URI = "../api/composer/asset-tree/remove-asset/check-open-sheets";
const REMOVE_DASHBOARD_ASSET_URI_AGILE = "../api/dashboard/recyclebin/remove-asset";
const REMOVE_DATASET_ASSET_URI_AGILE = "../api/dataset/recyclebin/remove-asset";
const RENAME_ASSET_CHECK_OPEN_SHEETS_URI = "../api/composer/asset-tree/rename-asset/check-open-sheets";
const CURRENT_USER_URI: string = "../api/portal/get-current-user";

const ASSET_ENTRY_BANNED_CHARS_MESSAGE = "_#(js:composer.sheet.checkSpeChar)";
const START_WITH_CHART_DIGIT_MESSAGE = "_#(js:asset.tree.checkStart)";

@Component({
    selector: "asset-tree-pane",
    templateUrl: "asset-tree-pane.component.html",
    styleUrls: ["asset-tree-pane.component.scss"],
    providers: [{
            provide: ContextProvider,
            useFactory: ComposerContextProviderFactory
        }],
    imports: [AssetTreeComponent]
})
export class AssetTreePane implements OnChanges, OnInit, OnDestroy {
   @HostBinding("hidden")
   @Input() inactive: boolean;
   @Input() deployed: boolean;
   @Input() focusedSheet: Sheet;
   @Input() openedSheets: Sheet[];
   @Input() opendTabs: ComposerTabModel[];
   @Input() viewsheetPermission = true;
   /**
    * The id of the focused page tab ("datasources", "root-page:worksheet" or
    * "root-page:dashboard"), or null: the root of that page shows its open state.
    */
   @Input() focusedPage: string = null;
   @Output() onOpenRootPage = new EventEmitter<RootPageKind>();
   /**
    * A root's page was opened from the keyboard (Enter or Space): the id of the page whose title
    * takes the keyboard focus ("datasources", "root-page:worksheet" or "root-page:dashboard").
    */
   @Output() onFocusPageHeading = new EventEmitter<string>();
   @Output() onOpenLibraryAsset = new EventEmitter<OpenLibraryAssetEvent>();
   @Output() onOpenSheet = new EventEmitter<OpenSheetEvent>();
   @Output() onNewViewsheet: EventEmitter<AssetEntry> = new EventEmitter<AssetEntry>();
   @Output() onNewQuery: EventEmitter<AssetEntry> = new EventEmitter<AssetEntry>();
   @Output() onSheetClose: EventEmitter<Sheet> = new EventEmitter<Sheet>();
   @Output() onTabClose: EventEmitter<ComposerTabModel> = new EventEmitter<ComposerTabModel>();
   @Output() onNewScript: EventEmitter<void> = new EventEmitter<void>();
   @Output() onNewTableStyle: EventEmitter<void> = new EventEmitter<void>();
   @ViewChild(AssetTreeComponent) assetTree: AssetTreeComponent;
   @ViewChild(AssetTreeComponent, { read: ChangeDetectorRef }) assetTreeRef: ChangeDetectorRef;
   private readonly datasourcesManager = inject(DatasourcesManagerService);
   private readonly hostElement = inject(ElementRef);
   private enterPending = false;
   private enterHandled = false;
   /** Enter on a root row opened its page by key: the click the tree makes of it adds nothing. */
   private rootKeyHandled = false;
   private syncingSelection = false;
   private wasWorksheet = false;
   private readonly datasourceEditorService = inject(DatasourceEditorService);
   private readonly datasourceModels = inject(DatasourceModelsService);
   private readonly destroyRef = inject(DestroyRef);
   private readonly assetOperations = inject(AssetOperationsService);
   selectedNodes: TreeNodeModel[] = [];
   tabularDataSourceTypes: TabularDataSourceTypeModel[];

   constructor(private changeDetector: ChangeDetectorRef,
               private zone: NgZone,
               private dropdownService: FixedDropdownService,
               private modalService: NgbModal,
               private modelService: ModelService,
               private dragService: DragService,
               private domService: DomService,
               private http: HttpClient,
               private contextProvider: ContextProvider,
               private composerRecentService: ComposerRecentService,
               private wizService: WizService)
   {
   }

   /** What the shared rename/delete/move service asks of the tree: its own open-asset test. */
   private get operationsContext(): AssetOperationsContext {
      return {
         openTabs: () => this.opendTabs,
         closeTab: tab => this.onTabClose.emit(tab),
         message: text => this.showMessage(text),
         isOpened: entry => this.isAssetOpened(entry),
         openedTabs: entry => this.containsOpenedLibraryAssets(entry)
      };
   }

   /**
    * The modern look always lists the data sources, so the Data Sources manager can be reached
    * from a dashboard; the classic look lists them only while a worksheet is focused.
    */
   get showDataSources(): boolean {
      return this.focusedSheet?.type === "worksheet" || (GuiTool.isVizShell() && !this.deployed);
   }

   get wizComposer(): boolean {
      return this.wizService.wizComposer;
   }

   ngOnChanges(changes: SimpleChanges) {
      const worksheet = this.focusedSheet?.type === "worksheet";

      if(changes.focusedSheet && worksheet !== this.wasWorksheet) {
         this.wasWorksheet = worksheet;

         // the data sources are leaves without a worksheet and expandable with one; reload
         // after the tree has received its new flags
         if(GuiTool.isVizShell() && !changes.focusedSheet.firstChange) {
            setTimeout(() => this.assetTree?.addDeleteDataSources(true));
         }
      }

      if(this.inactive) {
         this.changeDetector.detach();
      }
      else {
         this.changeDetector.reattach();
      }
   }

   ngOnDestroy(): void {
      this.hostElement.nativeElement.removeEventListener("keydown", this.onTreeKeydown, true);
      this.hostElement.nativeElement.removeEventListener("keyup", this.onTreeKeyup, true);
      this.hostElement.nativeElement.removeEventListener("dragstart", this.onTreeDragStart, true);
   }

   ngOnInit(): void {
      this.hostElement.nativeElement.addEventListener("keydown", this.onTreeKeydown, true);
      this.hostElement.nativeElement.addEventListener("keyup", this.onTreeKeyup, true);
      this.hostElement.nativeElement.addEventListener("dragstart", this.onTreeDragStart, true);

      // the Data Sources manager created, renamed, moved or deleted something
      this.datasourcesManager.changes.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(() => this.assetTree?.addDeleteDataSources(true));

      // the manager navigated: the matching folder is highlighted in the tree
      this.datasourcesManager.currentFolder.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(path => this.highlightFolder(path));

      // a data source editor tab saved something: reload the data sources without a manual refresh
      this.datasourceEditorService.editorSaved.pipe(takeUntilDestroyed(this.destroyRef))
         .subscribe(() => this.assetTree?.addDeleteDataSources(true));

      this.modelService.getModel("../api/composer/tabularDataSourceTypes")
         .subscribe((data: TabularDataSourceTypeModel[]) => {
            this.tabularDataSourceTypes = data;
         });
   }

   private isDataSourceEntry(entry: AssetEntry): boolean {
      return !!entry && entry.scope === AssetConstants.QUERY_SCOPE &&
         (entry.type === AssetType.DATA_SOURCE || entry.type === AssetType.DATA_SOURCE_FOLDER);
   }

   private isDataSourceRoot(entry: AssetEntry): boolean {
      return this.isDataSourceEntry(entry) && entry.type === AssetType.DATA_SOURCE_FOLDER &&
         entry.path === "/";
   }

   /** Modern Composer: the models of a database sit in its "Data Model" group. */
   get modelGroups(): boolean {
      return !this.wizComposer && !this.deployed && GuiTool.isVizShell();
   }

   private readonly dataModelGroups = new Map<string, TreeNodeModel>();
   private vpmAvailable: Observable<boolean>;

   readonly decorateDataModelNodes = (node: TreeNodeModel, children: TreeNodeModel[],
                             loadAll: boolean) =>
      this.modelGroups ?
         decorateDataModels(node, children, db => this.listModels(db), this.dataModelGroups,
                            loadAll) :
         of(children);

   /** The models of a database; VPMs only where the Data Sources manager offers them. */
   private listModels(database: string) {
      this.vpmAvailable ??= this.http.get<any>("../api/data/datasources/browser").pipe(
         map(model => !!model?.newVpmEnabled), catchError(() => of(false)), shareReplay(1));

      return this.vpmAvailable.pipe(
         switchMap(vpm => this.datasourceModels.list(database, vpm).pipe(
            catchError(() => this.datasourceModels.list(database, false)))));
   }

   /** A logical model listed under a database; its prefix is the database, its source the name. */
   private isModelEntry(entry: AssetEntry): boolean {
      return !!entry && entry.scope === AssetConstants.QUERY_SCOPE &&
         entry.type === AssetType.LOGIC_MODEL &&
         !!entry.properties?.["prefix"] && !!entry.properties?.["source"];
   }

   /** The "Data Worksheet" root: the global folder "/" (the Private root is the user scope). */
   isWorksheetRoot(entry: AssetEntry): boolean {
      return !!entry && entry.scope === AssetConstants.GLOBAL_SCOPE &&
         entry.type === AssetType.FOLDER && entry.path === "/";
   }

   /** The "Dashboard" root: the global repository folder "/" (the Private root is the user scope). */
   isDashboardRoot(entry: AssetEntry): boolean {
      return !!entry && entry.scope === AssetConstants.GLOBAL_SCOPE &&
         entry.type === AssetType.REPOSITORY_FOLDER && entry.path === "/";
   }

   /**
    * The "Library" root: the component scope's library folder "/". Its children (Table Styles,
    * Scripts, style folders, styles, scripts) are not roots.
    */
   isLibraryRoot(entry: AssetEntry): boolean {
      return !!entry && entry.scope === AssetConstants.COMPONENT_SCOPE &&
         entry.type === AssetType.LIBRARY_FOLDER && entry.path === "/";
   }

   /** The tab of the Library page a "Table Styles" or "Scripts" row stands for; null: neither. */
   private librarySectionOf(entry: AssetEntry): string {
      if(!entry || entry.scope !== AssetConstants.COMPONENT_SCOPE ||
         entry.type !== AssetType.TABLE_STYLE_FOLDER && entry.type !== AssetType.SCRIPT_FOLDER)
      {
         return null;
      }

      const path = libraryLocation(entry.path);
      return isLibrarySection(path) ? path : null;
   }

   /**
    * The page a root row opens: "datasources", "root-page:worksheet", "root-page:dashboard" or
    * "root-page:library"; null for every other entry.
    */
   private rootPageIdOf(entry: AssetEntry): string {
      if(this.isDataSourceRoot(entry)) {
         return "datasources";
      }

      if(this.isWorksheetRoot(entry)) {
         return rootPageId("worksheet");
      }

      if(this.isDashboardRoot(entry)) {
         return rootPageId("dashboard");
      }

      return this.isLibraryRoot(entry) ? rootPageId("library") : null;
   }

   /** A dashboard leaf. */
   private isDashboardEntry(entry: AssetEntry): boolean {
      return !!entry && entry.type === AssetType.VIEWSHEET && !!entry.path;
   }

   /** The root page and folder that a worksheet or dashboard folder row stands for. */
   private folderPageOf(entry: AssetEntry): { kind: "worksheet" | "dashboard", path: string } {
      if(!entry || this.wizComposer || entry.scope !== AssetConstants.USER_SCOPE &&
         (entry.scope !== AssetConstants.GLOBAL_SCOPE || entry.path === "/"))
      {
         return null;
      }

      if(entry.type === AssetType.FOLDER) {
         return { kind: "worksheet", path: locationOf(entry.scope, entry.path) };
      }

      return entry.type === AssetType.REPOSITORY_FOLDER ?
         { kind: "dashboard", path: dashboardLocation(entry.scope, entry.path) } : null;
   }

   /** The Data Sources tab that the first click of a double-click has just opened. */
   private peek: { id: string, time: number } = null;

   private notePeek(entry: AssetEntry): void {
      const open = this.opendTabs?.some(tab => tab.type === "datasources");
      const same = this.peek?.id === entry.identifier && Date.now() - this.peek.time < 1000;

      if(!open) {
         this.peek = { id: entry.identifier, time: Date.now() };
      }
      else if(!same) {
         this.peek = null;
      }
   }

   /** An editor opens by double-click: the tab its first click opened is not kept. */
   private closePeek(entry: AssetEntry): void {
      if(this.peek?.id === entry.identifier && Date.now() - this.peek.time < 1000) {
         const tab = this.opendTabs?.find(t => t.type === "datasources");

         if(tab) {
            this.onTabClose.emit(tab);
         }
      }

      this.peek = null;
   }

   /** A table or view of a database. */
   private isDatabaseTable(entry: AssetEntry): boolean {
      return !!entry && entry.type === AssetType.PHYSICAL_TABLE &&
         !!entry.properties?.["prefix"];
   }

   /** A data worksheet leaf. */
   private isWorksheetEntry(entry: AssetEntry): boolean {
      return !!entry && entry.type === AssetType.WORKSHEET && !!entry.path;
   }

   private parentFolder(path: string): string {
      const index = path.lastIndexOf("/");
      return index < 0 ? "" : path.substring(0, index);
   }

   /**
    * Modern look: a click on the root, or on a folder or data source while no worksheet is
    * focused, shows it in the Data Sources manager; Enter on a data source opens its editor.
    */
   onNodesSelected(nodes: TreeNodeModel[]): void {
      this.selectedNodes = nodes;

      if(!GuiTool.isVizShell() || this.deployed || this.syncingSelection || nodes?.length !== 1) {
         return;
      }

      const entry: AssetEntry = nodes[0].data;

      if(!this.isDataSourceEntry(entry) && !this.isModelEntry(entry) && !isClientModel(entry) &&
         !this.isWorksheetEntry(entry) && !this.isDashboardEntry(entry) &&
         !this.isWorksheetRoot(entry) &&
         !this.isDashboardRoot(entry) && !this.isLibraryRoot(entry) &&
         !this.librarySectionOf(entry))
      {
         return;
      }

      // Enter on a root row opened its page by key; the click the tree makes of it adds nothing
      if(this.rootKeyHandled && this.rootPageIdOf(entry)) {
         return;
      }

      const enter = this.enterPending;
      this.enterHandled = this.enterHandled || enter;
      this.showDataSource(entry, enter);
   }

   private showDataSource(entry: AssetEntry, enter: boolean): void {
      const worksheet = this.focusedSheet?.type === "worksheet";

      // a plain selection (the tree selects on mouse down) shows nothing: the Info tab opens on
      // the click, which does not happen when the mouse goes on to drag the item
      if(this.isModelEntry(entry) || isClientModel(entry)) {
         if(enter) {
            this.openModelEditor(entry);
         }
      }
      else if(this.isWorksheetEntry(entry)) {
         if(enter) {
            this.openWorksheet(entry);
         }
      }
      else if(this.isDashboardEntry(entry)) {
         if(enter) {
            this.openSheetFromAsset([entry]);
         }
      }
      else if(this.isWorksheetRoot(entry)) {
         // a click opens (or focuses) the page and does not expand; the chevron never selects
         this.openRootPageAtTop("worksheet");
      }
      else if(this.isDashboardRoot(entry)) {
         this.openRootPageAtTop("dashboard");
      }
      else if(this.isLibraryRoot(entry)) {
         this.openRootPageAtTop("library");
      }
      else if(this.librarySectionOf(entry)) {
         this.datasourcesManager.showLibrarySection(this.librarySectionOf(entry));
         this.onOpenRootPage.emit("library");
      }
      else if(this.isDataSourceRoot(entry)) {
         this.datasourcesManager.show({ path: "" });
      }
      else if(entry.type === AssetType.DATA_SOURCE_FOLDER) {
         if(enter || !worksheet) {
            this.datasourcesManager.show({ path: entry.path });
         }
      }
      else if(enter) {
         this.openDataSourceEditor(entry);
      }
      else if(!worksheet) {
         this.notePeek(entry);
         this.datasourcesManager.show({ path: this.parentFolder(entry.path), select: entry.path });
      }
   }

   /**
    * A plain click on a worksheet or data model, with no worksheet focused. It is not a drag
    * (a drag has no click), so the viewsheet that the item may be dragged onto stays in front.
    */
   onNodeClicked(node: TreeNodeModel): void {
      const entry: AssetEntry = node?.data;

      if(!GuiTool.isVizShell() || this.deployed || this.enterPending ||
         this.focusedSheet?.type === "worksheet")
      {
         return;
      }

      const folder = this.folderPageOf(entry);

      if(this.isModelEntry(entry) || this.isWorksheetEntry(entry) ||
         this.isDashboardEntry(entry) || this.isDatabaseTable(entry))
      {
         this.showInfo(entry);
      }
      else if(folder) {
         // on the click, not the selection: a drag selects too and must open nothing
         this.datasourcesManager.showRootFolder(folder.kind, folder.path);
         this.onOpenRootPage.emit(folder.kind);
      }
      else if(isClientModel(entry)) {
         // a view or VPM has no Info tab: show its database, as a click on the database does
         const database = entry.properties["prefix"];
         this.notePeek(entry);
         this.datasourcesManager.show({ path: this.parentFolder(database), select: database });
      }
   }

   /**
    * A single click on a worksheet, data model or database table: the one shared Info tab shows
    * it. A worksheet or data model is opened for editing by a double click or Enter.
    */
   private showInfo(entry: AssetEntry): void {
      if(this.isDashboardEntry(entry)) {
         this.datasourceEditorService.open({ kind: "assetInfo", assetType: "dashboard",
            path: entry.path, scope: entry.scope,
            name: entry.alias || entry.path.substring(entry.path.lastIndexOf("/") + 1) });
      }
      else if(this.isDatabaseTable(entry)) {
         this.datasourceEditorService.open({ kind: "assetInfo", assetType: "physicalTable",
            path: entry.path, database: entry.properties["prefix"],
            name: entry.path.substring(entry.path.lastIndexOf("/") + 1), entry });
      }
      else if(this.isModelEntry(entry)) {
         const database = entry.properties["prefix"];
         const name = entry.properties["source"];
         this.datasourceEditorService.open({ kind: "assetInfo", assetType: "logicalModel",
            path: database + "/" + name, database, name });
      }
      else {
         this.datasourceEditorService.open({ kind: "assetInfo", assetType: "worksheet",
            path: entry.path, scope: entry.scope,
            name: entry.path.substring(entry.path.lastIndexOf("/") + 1) });
      }
   }

   /** Open the worksheet for editing; it replaces the Info tab when that shows the worksheet. */
   private openWorksheet(entry: AssetEntry): void {
      this.datasourceEditorService.closeInfoFor(entry.path);
      this.openSheetFromAsset([entry]);
   }

   /** Open the model, view or VPM in an editor tab; a logical model needs its physical view. */
   private openModelEditor(entry: AssetEntry): void {
      const database = entry.properties["prefix"];
      const name = entry.properties["source"];

      const kind: ModelKind = entry.type === AssetType.PARTITION ? "physicalView" :
         entry.type === AssetType.VPM ? "vpm" : "logicalModel";

      this.datasourceModels.list(database, kind === "vpm").subscribe(models => {
         const model = models.find(m => m.kind === kind && m.name === name);

         if(model?.editable) {
            this.closePeek(entry);
            // the editor replaces the Info tab of the same model; a model that cannot be opened
            // leaves the Info tab alone
            this.datasourceEditorService.closeInfoFor(database + "/" + name);
            this.datasourceEditorService.openModel(model);
         }
      });
   }

   private openDataSourceEditor(entry: AssetEntry): void {
      this.closePeek(entry);
      const type = entry.properties?.["datasource.type"];
      const kind = type === "jdbc" ? "database" : type === "xmla" ? "xmla" : "datasource";
      this.datasourceEditorService.open({ kind, path: entry.path,
         parentPath: this.parentFolder(entry.path) });
   }

   /**
    * The tree row that is the target of a key event, when it is a root row that opens a page.
    * The pane reads the node of the row, not its CSS.
    */
   private rootRowOf(event: KeyboardEvent): { row: HTMLElement, page: string } {
      const row = event.target as HTMLElement;
      const label = row?.classList?.contains("tree-node") ?
         row.getAttribute("data-tree-node-data") : null;
      const page = label ? this.rootPageIdOf(createAssetEntry(label)) : null;
      return page ? { row, page } : null;
   }

   /** A root row shows the top of its page, also when the page was left in one of its folders. */
   private openRootPageAtTop(kind: RootPageKind): void {
      if(kind === "library") {
         // the Library page has tabs and no root view: "" is its first tab
         this.datasourcesManager.showLibrarySection("");
      }
      else {
         this.datasourcesManager.showRootFolder(kind, "");
      }

      this.onOpenRootPage.emit(kind);
   }

   /** Open the page of a root row by key, or focus its tab; its title takes the focus. */
   private openRootPageByKey(page: string): void {
      if(page === "datasources") {
         this.datasourcesManager.show({ path: "" });
      }
      else {
         this.openRootPageAtTop(<RootPageKind> page.substring(ROOT_PAGE_ID_PREFIX.length));
      }

      this.onFocusPageHeading.emit(page);
   }

   private readonly onTreeKeydown = (event: KeyboardEvent): void => {
      // Enter and Space on a root row that has the keyboard focus open its page (or focus its tab)
      // and move the focus to the page title; Space is not a selection and does not scroll
      if((event.key === "Enter" || event.key === " ") && GuiTool.isVizShell() &&
         !this.deployed && !Tool.isEventTargetTextEditor(event))
      {
         const root = this.rootRowOf(event);

         if(root) {
            this.openRootPageByKey(root.page);

            if(event.key === " ") {
               event.preventDefault();
               event.stopPropagation();
               return;
            }

            this.rootKeyHandled = true;
         }
      }

      if(event.key !== "Enter" || !GuiTool.isVizShell() || Tool.isEventTargetTextEditor(event)) {
         return;
      }

      this.enterPending = true;
      this.enterHandled = false;

      // the tree turns Enter into a click on the node; when the node was already selected the
      // selection event may not come, so act on the selection
      setTimeout(() => {
         const nodes = this.selectedNodes;

         if(this.enterPending && !this.enterHandled && !this.rootKeyHandled && nodes?.length === 1 &&
            (this.isDataSourceEntry(nodes[0].data) || this.isModelEntry(nodes[0].data) ||
             this.isWorksheetEntry(nodes[0].data) || isClientModel(nodes[0].data) ||
             this.isDashboardEntry(nodes[0].data)) &&
            !this.deployed)
         {
            this.showDataSource(nodes[0].data, true);
         }

         this.enterPending = false;
         this.rootKeyHandled = false;
      });
   };

   /**
    * Right and Left on a root row expand and collapse it: the tree acts on its own "focused" node,
    * which is not the row the keyboard is on right after a click. Neither key opens or focuses a
    * tab; the tree's own handling of the two keys on that row is stopped. Up and Down, other rows
    * and other trees are not touched.
    */
   private readonly onTreeKeyup = (event: KeyboardEvent): void => {
      // Alt+arrows are the browser's history, Ctrl, Meta and Shift arrows belong to the platform
      if((event.key !== "ArrowRight" && event.key !== "ArrowLeft") || event.altKey ||
         event.ctrlKey || event.metaKey || event.shiftKey || !GuiTool.isVizShell() ||
         this.deployed || Tool.isEventTargetTextEditor(event))
      {
         return;
      }

      const root = this.rootRowOf(event);

      if(!root) {
         return;
      }

      event.stopPropagation();
      const expanded = root.row.getAttribute("aria-expanded") === "true";

      // the row's own chevron toggles it, as a click on it does
      if(event.key === "ArrowRight" ? !expanded : expanded) {
         root.row.querySelector<HTMLElement>(".tree-node-toggle")?.click();
      }
   };

   /** With no worksheet focused a data source is not draggable. */
   private readonly onTreeDragStart = (event: Event): void => {
      if(!GuiTool.isVizShell() || this.focusedSheet?.type === "worksheet") {
         return;
      }

      if(this.selectedNodes?.some(node => this.isModelEntry(node.data) ||
         this.isDataSourceEntry(node.data) && !this.isDataSourceRoot(node.data)))
      {
         event.preventDefault();
         event.stopPropagation();
      }
   };

   /** Highlight the folder the manager shows, without moving the keyboard focus. */
   private highlightFolder(path: string | null): void {
      const tree = this.assetTree;

      if(path == null || !tree?.dataSourcesTree) {
         return;
      }

      const find = (node: TreeNodeModel): TreeNodeModel => {
         const entry: AssetEntry = node.data;

         if(entry && entry.type === AssetType.DATA_SOURCE_FOLDER &&
            (entry.path === (path || "/")))
         {
            return node;
         }

         for(const child of node.children || []) {
            const found = find(child);

            if(found) {
               return found;
            }
         }

         return null;
      };

      const node = find(tree.dataSourcesTree);

      if(node) {
         this.syncingSelection = true;
         tree.selectedNodes = [node];
         this.selectedNodes = [node];
         this.assetTreeRef?.markForCheck();
         this.syncingSelection = false;
      }
   }

   @HostListener("keyup.delete", ["$event"])
   deleteEntries(event?: KeyboardEvent) {
      // Ignore Delete typed in a text field inside the pane (e.g. the tree search box).
      if(event && Tool.isEventTargetTextEditor(event)) {
         return;
      }

      if(!this.inactive) {
         if(this.selectedNodes.length > 0) {
            const entries: AssetEntry[] = this.selectedNodes.map((treeNode) => treeNode.data);

            for(let i = entries.length - 1; i >= 0; i--) {
               if(entries[i].scope === AssetConstants.QUERY_SCOPE) {
                  entries.splice(i, 1);
               }
            }

            if(entries.length === 0) {
               return;
            }

            this.deleteAssets(entries);
         }
      }
   }

   // Open a worksheet or viewsheet in the composer from tree node.
   openNodeSheet(node: TreeNodeModel): void {
      if(GuiTool.isVizShell() && !this.deployed && node?.data?.type === AssetType.DATA_SOURCE &&
         this.isDataSourceEntry(node.data))
      {
         this.openDataSourceEditor(node.data);
         return;
      }

      if(isClientNode(node?.data) && !isClientModel(node.data)) {
         return;
      }

      if(GuiTool.isVizShell() && !this.deployed &&
         (this.isModelEntry(node?.data) || isClientModel(node?.data)))
      {
         this.openModelEditor(node.data);
         return;
      }

      if(!this.deployed) {
         if(GuiTool.isVizShell() && this.isWorksheetEntry(node?.data)) {
            this.datasourceEditorService.closeInfoFor(node.data.path);
         }

         this.openSheetFromAsset([node.data]);
      }
   }

   // Open the entries in the composer if they are sheets
   openSheetFromAsset(entries: AssetEntry[], meta: boolean = false) {
      entries.forEach(entry => {
         if(entry.type === AssetType.WORKSHEET) {
            this.addRecentlyViewed(entry);
            this.onOpenSheet.emit({
               type: "worksheet",
               assetId: entry.identifier,
            });
         }
         else if(entry.type === AssetType.VIEWSHEET) {
            this.datasourceEditorService.closeInfoFor(dashboardInfoKey(entry.scope, entry.path));
            this.addRecentlyViewed(entry);
            this.onOpenSheet.emit({type: "viewsheet", assetId: entry.identifier, meta: meta});
         }
         else if(entry.type === AssetType.SCRIPT) {
            this.addRecentlyViewed(entry);
            this.onOpenLibraryAsset.emit({type: "script", assetId: entry.identifier});
         }
         else if(entry.type === AssetType.TABLE_STYLE) {
            this.addRecentlyViewed(entry);
            this.onOpenLibraryAsset.emit({type: "tableStyle", assetId: entry.identifier, styleId: entry.properties["styleID"]});
         }
      });

      this.assetTree.selectNodes([]);
   }

   addRecentlyViewed(entry: AssetEntry): void {
      this.composerRecentService.addRecentlyViewed(entry);
   }

   getRecentRootFun(): () => Observable<TreeNodeModel[]> {
      return () => {
         this.composerRecentService.removeNonExistItems();
         return this.composerRecentService.recentlyViewedChange().pipe(map((data: AssetEntry[]) => {
            let recents: TreeNodeModel[] = [];

            if(data) {
               data.forEach(entry => {
                  recents.push({
                     label: entry.alias ? entry.alias : this.getEntryName(entry),
                     data: entry,
                     dragName: entry.type.toString().toLowerCase(),
                     leaf: true,
                     treeView: TreeView.RECENT_VIEW
                  });
               });
            }

            return recents;
         }));
      };
   }

   private getEntryName(entry: AssetEntry): string {
      if(!entry || !entry.path) {
         return "";
      }

      let path = entry.path;
      let paths = path.split("/");

      return paths.length > 0 ? paths[paths.length - 1] : "";
   }

   hasMenuFunction(): any {
      return (node) => this.hasMenu(node);
   }

   hasMenu(node: TreeNodeModel): boolean {
      const actions = this.createActions([null, node, [node]]);
      return actions.some(group => group.visible);
   }

   openAssetTreeContextmenu(event: [MouseEvent, TreeNodeModel, TreeNodeModel[]]) {
      let options: DropdownOptions = {
         position: {x: event[0].clientX, y: event[0].clientY},
         contextmenu: true,
      };

      let contextmenu: ActionsContextmenuComponent =
         this.dropdownService.open(ActionsContextmenuComponent, options).componentInstance;
      contextmenu.sourceEvent = event[0];
      contextmenu.actions = this.createActions(event);
   }

   private createActions(event: [MouseEvent, TreeNodeModel, TreeNodeModel[]]): AssemblyActionGroup[] {
      let group = new AssemblyActionGroup([]);
      let groups = [group];
      let node = event[1];
      let entry: AssetEntry = node.data;
      let selectedNodes = event[2];
      let entries: AssetEntry[] = selectedNodes.map((treeNode) => treeNode.data);

      // the group, view and VPM rows are not server assets: no menu
      if(entry == null || AssetEntryHelper.isQuery(entry) || entries.some(e => isClientNode(e)) ||
         (entry.scope === AssetConstants.REPORT_SCOPE && AssetEntryHelper.isRoot(entry)))
      {
         return groups;
      }

      if(AssetEntryHelper.isScript(entry)) {
         group.actions.push(this.createOpenScriptAction(entries));

         if(node.treeView != TreeView.RECENT_VIEW) {
            group.actions.push(this.createRenameScriptAction(node));
         }

         group.actions.push(this.createDeleteScriptAction(entries, node.treeView));
      }
      else if(AssetEntryHelper.isTableStyle(entry)) {
         group.actions.push(this.createOpenTableStyleAction(entries));

         if(node.treeView != TreeView.RECENT_VIEW) {
            group.actions.push(this.createRenameTableStyleAction(node));
         }

         group.actions.push(this.createDeleteTableStyleAction(entries, node.treeView));
      }
      else if(AssetEntryHelper.isRoot(entry) && entry.scope !== AssetConstants.QUERY_SCOPE &&
         !AssetEntryHelper.isScriptFolder(entry) && !AssetEntryHelper.isLibraryFolder(entry))
      {
         group.actions.push(this.createNewFolderAction(entry));
      }
      else if(AssetEntryHelper.isViewsheet(entry) || AssetEntryHelper.isVSSnapshot(entry)) {
         group.actions.push(this.createOpenViewsheetAction(entries));

         if(node.treeView != TreeView.RECENT_VIEW) {
            group.actions.push(this.createRenameViewsheetAction(node));
         }

         group.actions.push(this.createDeleteViewsheetAction(entries, node.treeView));
         group.actions.push(this.createOpenMetaViewsheetAction(entries));
      }
      else if(AssetEntryHelper.isDataSource(entry)) {
         const dstype: string = entry.properties["datasource.type"];
         const allowCreateAction = this.tabularDataSourceTypes.findIndex(type =>
            Tool.equalsIgnoreCase(type.name, dstype)) >= 0;

         if((dstype == "jdbc" || allowCreateAction) && entry.properties["sqlEnabled"] == "true") {
            group.actions.push(this.createNewQueryAction(entry));
         }
      }
      else if(AssetEntryHelper.isEditable(entry)) {
         if(AssetEntryHelper.isWorksheet(entry)) {
            group.actions.push(this.createOpenWorksheetAction(entries));

            if(node.treeView != TreeView.RECENT_VIEW) {
               group.actions.push(this.createRenameWorksheetAction(node));
            }

            group.actions.push(this.createDeleteWorksheetAction(entries, node.treeView));

            if(entry.scope !== AssetConstants.REPORT_SCOPE) {
               group.actions.push(this.createNewViewsheetAction(entry));
            }
         }
         else if(entry.type === AssetType.REPORT_WORKSHEET_FOLDER) {
            group.actions.push(this.createNewFolderAction(entry));
         }
         else if(entry.type === AssetType.TABLE_STYLE_FOLDER) {
            group.actions.push(this.createNewFolderAction(entry));

            if(entry.properties["folder"]) {
               group.actions.push(this.createRenameFolderAction(node));
               group.actions.push(this.createDeleteFolderAction(entries));
            }
            else {
               group.actions.push(this.createNewTableStyleAction(entry));
            }
         }
         else if(entry.type === AssetType.SCRIPT_FOLDER) {
            group.actions.push(this.createNewScriptAction(entry));
         }
         else if(AssetEntryHelper.isFolder(entry)) {
            group.actions.push(this.createNewFolderAction(entry));
            group.actions.push(this.createRenameFolderAction(node));
            group.actions.push(this.createDeleteFolderAction(entries));
         }
      }

      return groups;
   }

   private createNewFolderAction(parent: AssetEntry): AssemblyAction {
      return {
         id: () => "asset-tree new-folder",
         label: () => "_#(js:New Folder)",
         icon: () => "folder-icon",
         enabled: () => !this.containsAuditNodes([parent]),
         visible: () => true,
         action: () => this.createNewFolder(parent)
      };
   }

   private createNewQueryAction(entry: AssetEntry): AssemblyAction {
      return {
         id: () => "asset-tree new-query",
         label: () => "_#(js:New Query)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.onNewQuery.emit(entry)
      };
   }

   private createOpenViewsheetAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree open-viewsheet",
         label: () => "_#(js:Open Sheet)",
         icon: () => "",
         enabled: () => !this.deployed,
         visible: () => true,
         action: () => this.openSheetFromAsset(entries)
      };
   }

   private createOpenMetaViewsheetAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree open-meta-viewsheet",
         label: () => "_#(js:Open in Metadata mode)",
         icon: () => "",
         enabled: () => !this.deployed,
         visible: () => true,
         action: () => this.openSheetFromAsset(entries, true)
      };
   }

   private createRenameViewsheetAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree rename-viewsheet",
         label: () => "_#(js:Rename)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.showRenameAssetDialog(node)
      };
   }

   private createDeleteViewsheetAction(entries: AssetEntry[], treeView: number): AssemblyAction {
      return {
         id: () => "asset-tree delete-viewsheet",
         label: () => "_#(js:Remove)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => treeView == TreeView.RECENT_VIEW ? this.deleteRecentAssets(entries) : this.deleteAssets(entries)
      };
   }

   private createOpenWorksheetAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree open-worksheet",
         label: () => "_#(js:Open Sheet)",
         icon: () => "",
         enabled: () => !this.deployed,
         visible: () => true,
         action: () => this.openSheetFromAsset(entries)
      };
   }

   private createRenameWorksheetAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree rename-worksheet",
         label: () => "_#(js:Rename)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.showRenameAssetDialog(node)
      };
   }

   private createDeleteWorksheetAction(entries: AssetEntry[], treeView: number): AssemblyAction {
      return {
         id: () => "asset-tree delete-worksheet",
         label: () => "_#(js:Remove)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => treeView == TreeView.RECENT_VIEW ? this.deleteRecentAssets(entries) : this.deleteAssets(entries)
      };
   }

   private createNewViewsheetAction(entry: AssetEntry): AssemblyAction {
      return {
         id: () => "asset-tree new-viewsheet",
         label: () => "_#(js:New Viewsheet)",
         icon: () => "",
         enabled: () => true,
         visible: () => this.viewsheetPermission,
         action: () => this.onNewViewsheet.emit(entry)
      };
   }

   private createRenameFolderAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree rename-folder",
         label: () => "_#(js:Rename)",
         icon: () => "",
         enabled: () => !Tool.isAuditNode(node),
         visible: () => true,
         action: () => this.showRenameAssetDialog(node)
      };
   }

   private createDeleteFolderAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree remove-folder",
         label: () => "_#(js:Remove)",
         icon: () => "close-icon",
         enabled: () => !this.containsAuditNodes(entries),
         visible: () => true,
         action: () => this.deleteAssets(entries)
      };
   }

   private createNewTableStyleAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree new-table-style",
         label: () => "_#(js:New Table Style)",
         icon: () => "",
         enabled: () => !Tool.isAuditNode(node),
         visible: () => true,
         action: () => this.onNewTableStyle.emit()
      };
   }

   private createNewScriptAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree new-table-style",
         label: () => "_#(js:New Script Function)",
         icon: () => "",
         enabled: () => !Tool.isAuditNode(node),
         visible: () => true,
         action: () => this.onNewScript.emit()
      };
   }

   private containsAuditNodes(entries: AssetEntry[]): boolean {
      return entries.filter(entry => !!entry.path)
         .map(entry => entry.path.split("/")[0])
         .some(path => path == Tool.BUILT_IN_ADMIN_REPORTS);
   }

   private createNewFolder(parent: AssetEntry) {
      const dialog = ComponentTool.showDialog(this.modalService, InputNameDialog,
         (name: string) => {
            this.sendAddFolderEvent(parent, name);
         }, {backdrop: "static"});

      dialog.title = "_#(js:Create New Folder)";
      dialog.label = "_#(js:Folder Name)";
      dialog.helpLinkKey = parent.type == AssetType.TABLE_STYLE_FOLDER ?
         "CreateTableStyleFolder" : "CreateNewAssetFolder";
      dialog.validators = [
         FormValidators.required,
         FormValidators.assetEntryBannedCharacters,
         FormValidators.assetNameStartWithCharDigit
      ];
      dialog.validatorMessages = [
         {validatorName: "required", message: "_#(js:folder.required)"},
         {validatorName: "assetEntryBannedCharacters", message: ASSET_ENTRY_BANNED_CHARS_MESSAGE},
         {validatorName: "assetNameStartWithCharDigit", message: START_WITH_CHART_DIGIT_MESSAGE}
      ];
   }

   private sendAddFolderEvent(parent: AssetEntry, name: string) {
      this.assetOperations.sendAddFolderEvent(parent, name, this.operationsContext);
   }

   private createOpenScriptAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree open-script",
         label: () => "_#(js:Open Script)",
         icon: () => "",
         enabled: () => !this.deployed,
         visible: () => true,
         action: () => this.openLibAssets(entries)
      };
   }

   private createOpenTableStyleAction(entries: AssetEntry[]): AssemblyAction {
      return {
         id: () => "asset-tree open-table-style",
         label: () => "_#(js:Open Table Style)",
         icon: () => "",
         enabled: () => !this.deployed,
         visible: () => true,
         action: () => this.openLibAssets(entries)
      };
   }

   private createRenameScriptAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree rename-script",
         label: () => "_#(js:Rename)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.showRenameAssetDialog(node)
      };
   }

   private createRenameTableStyleAction(node: TreeNodeModel): AssemblyAction {
      return {
         id: () => "asset-tree rename-table-style",
         label: () => "_#(js:Rename)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.showRenameAssetDialog(node)
      };
   }

   private createDeleteScriptAction(entries: AssetEntry[], treeView: number): AssemblyAction {
      return {
         id: () => "asset-tree delete-script",
         label: () => "_#(js:Remove)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => treeView == TreeView.RECENT_VIEW ? this.deleteRecentAssets(entries) : this.deleteAssets(entries)
      };
   }

   private createDeleteTableStyleAction(entries: AssetEntry[], treeView: number): AssemblyAction {
      return {
         id: () => "asset-tree delete-table-style",
         label: () => "_#(js:Remove)",
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => treeView == TreeView.RECENT_VIEW ? this.deleteRecentAssets(entries) : this.deleteAssets(entries)
      };
   }

   private openLibAssets(entries: AssetEntry[]) {
      entries.forEach(entry => {
         if(AssetEntryHelper.isScript(entry) || AssetEntryHelper.isTableStyle(entry)) {
            this.addRecentlyViewed(entry);

            if(AssetEntryHelper.isScript(entry)) {
               this.onOpenLibraryAsset.emit({type: "script", assetId: entry.identifier});
            }
            else {
               this.onOpenLibraryAsset.emit({
                  type: "tableStyle",
                  assetId: entry.identifier,
                  styleId: entry.properties["styleID"]
               });
            }
         }
      });

      this.assetTree.selectNodes([]);
   }

   private dispatchRemoveAssetEvent(entry: AssetEntry, confirmed: boolean = false) {
      this.assetOperations.dispatchRemoveAssetEvent(entry, confirmed, this.operationsContext);
   }

   private moveAssetToRecyclingBin(entry: AssetEntry, confirmed: boolean = false): void {
      const dashboardUri: string = REMOVE_DASHBOARD_ASSET_URI_AGILE;
      const datasetUri: string = REMOVE_DATASET_ASSET_URI_AGILE;
      const event = new RemoveAssetEvent(entry, confirmed);
      let uri = entry.type == AssetType.WORKSHEET || entry.type == AssetType.FOLDER ? datasetUri : dashboardUri;

      this.modelService.sendModel<MessageCommand>(uri, event)
         .subscribe((res) => {
            if(!!res.body) {
               let messageCommand = res.body;

               if(messageCommand.type !== "CONFIRM") {
                  this.showMessage(messageCommand.message);
               }
               else if(!confirmed) {
                  if(!!messageCommand.message) {
                     this.confirm(messageCommand.message, () => {
                        this.moveAssetToRecyclingBin(entry, true);
                     });
                  }
                  else {
                     this.moveAssetToRecyclingBin(entry, true);
                  }
               }
            }
         });
   }

   private deleteRecentAssets(entries: AssetEntry[]) {
      this.composerRecentService.removeRecentlyViewed(entries);
   }

   private deleteAssets(entries: AssetEntry[]) {
      this.assetOperations.deleteAssets(entries, this.operationsContext);
   }

   private showRenameAssetDialog(node: TreeNodeModel) {
      this.assetOperations.showRenameAssetDialog(node.label, (name: string) => {
         this.renameAsset(node.data, name, node);
      }, AssetEntryHelper.isScript(node.data as AssetEntry));
   }

   private renameAsset(entry: AssetEntry, name: string, node: TreeNodeModel) {
      this.assetOperations.rewriteScriptTabIds(this.operationsContext);

      const oldName = node.label;
      this.assetOperations.renameAsset(entry, name, this.operationsContext, {
         start: () => {
            node.label = name;
            node.loading = true;
            this.assetTree.refreshView();
         },
         answered: () => this.assetTree.selectedNodes = [],
         failed: () => {
            node.label = oldName;
            node.loading = false;
            this.assetTree.refreshView();
         }
      });
   }

   private isAssetOpened(entry: AssetEntry): boolean {
      if(this.opendTabs.length > 0) {
         for(let tab of this.opendTabs) {
            let parentNode =
               this.assetTree.findAssetTreeNodeParentFromIdentifier(this.assetTree.root, tab.asset.id);

            if(!parentNode) {
               continue;
            }

            let parentPath: string = parentNode.data.path;

            if(tab.asset.id === entry.identifier || parentPath.indexOf(entry.path) != -1) {
               return true;
            }
         }
      }

      return false;
   }

   private containsOpenedLibraryAssets(entry: AssetEntry): ComposerTabModel[] {
      let tabs: ComposerTabModel[] = [];

      if(this.opendTabs.length > 0) {
         for(let tab of this.opendTabs) {
            let parentNode =
               this.assetTree.findAssetTreeNodeParentFromIdentifier(this.assetTree.root, tab.asset.id);

            if(!parentNode) {
               continue;
            }

            let parentPath: string = parentNode.data.path;

            if(tab.asset.id === entry.identifier || parentPath.indexOf(entry.path) != -1) {
               tabs.push(tab);
            }
         }
      }

      return tabs;
   }


   private dispatchRenameAssetEvent(entry: AssetEntry, name: string, node: TreeNodeModel,
                                    oldName: string, confirmed: boolean = false)
   {
      this.assetOperations.dispatchRenameAssetEvent(entry, name, this.operationsContext, {
         answered: () => this.assetTree.selectedNodes = [],
         failed: () => {
            node.label = oldName;
            node.loading = false;
            this.assetTree.refreshView();
         }
      }, confirmed);
   }

   private dispatchChangeAssetEvent(targetNode: TreeNodeModel, parent: AssetEntry,
                                    entries: AssetEntry[], confirmed: boolean = false)
   {
      const expand = () => {
         if(!targetNode.leaf) {
            targetNode.expanded = true;
            this.assetTree.virtualScrollTree.tree.expandNode(targetNode);
         }
      };

      this.assetOperations.dispatchChangeAssetEvent(parent, entries, this.operationsContext, {
         blocked: () => {
            targetNode.loading = false;
            targetNode.expanded = true;
            this.assetTree.virtualScrollTree.tree.expandNode(targetNode);
         },
         cancelled: () => targetNode.loading = false,
         answered: expand
      }, confirmed);
   }

   showMessage(message: string) {
      this.assetOperations.showMessage(message);
   }

   confirm(message: string, onOk: Function, onCancel: Function = null) {
      this.assetOperations.confirm(message, onOk, onCancel);
   }

   nodeDrag(event: DragEvent): void {
      const textData = event.dataTransfer.getData("text");

      if(textData) {
         const jsonData = JSON.parse(textData);
         const entries = jsonData.worksheet ? jsonData.worksheet
            : jsonData.table ? jsonData.table
            : jsonData.physical_table ? jsonData.physical_table
            : jsonData.column ? jsonData.column
            : jsonData.physical_column ? jsonData.physical_column
            : jsonData.query ? jsonData.query
            : jsonData.viewsheet ? jsonData.viewsheet
            : jsonData.table_style ? jsonData.table_style
            : jsonData.script;

         if(entries) {
            const labels = entries.map((entry) => {
               const i = entry.path.lastIndexOf("/");
               return i < 0 ? entry.path : entry.path.substring(i + 1);
            });

            const elem = GuiTool.createDragImage(labels);
            GuiTool.setDragImage(event, elem, this.zone, this.domService);
         }
      }
   }

   isRejectFunction(): any {
      return (nodes) => this.isRejectNodes(nodes);
   }

   isRejectNodes(nodes: TreeNodeModel[]): boolean {
      let isColumn = false;

      for(let i = 0; i < nodes.length; i++) {
         if(nodes[i].dragName == "column") {
            isColumn = true;
            break;
         }
      }

      return isColumn;
   }

   /**
    * Node drop event handler.
    * @param node the node on which the drop happened
    */
   nodeDrop(event: any): void {
      let node: TreeNodeModel = event.node;
      let entries: AssetEntry[] = [];
      let parent: AssetEntry = <AssetEntry> node.data;

      if(!parent.folder) {
         let parentNode: TreeNodeModel = this.assetTree.getParentNode(node);

         if(parentNode) {
            parent = <AssetEntry> parentNode.data;
         }
      }

      if(parent.type != AssetType.FOLDER &&
         parent.type != AssetType.REPOSITORY_FOLDER &&
         parent.type != AssetType.REPORT_WORKSHEET_FOLDER &&
         parent.type != AssetType.TABLE_STYLE_FOLDER)
      {
         return;
      }

      let dragData = this.dragService.getDragData();

      for(let key of Object.keys(dragData)) {
         let dragEntries: AssetEntry[] = JSON.parse(dragData[key]);

         if(dragEntries && dragEntries.length > 0) {
            for(let entry of dragEntries) {
               if(Tool.isEquals(parent, entry)) {
                  return;
               }

               if(parent.type == AssetType.FOLDER &&
                  entry.type != AssetType.FOLDER &&
                  entry.type != AssetType.WORKSHEET)
               {
                  return;
               }

               if(parent.type == AssetType.REPOSITORY_FOLDER &&
                  entry.type != AssetType.REPOSITORY_FOLDER &&
                  entry.type != AssetType.VIEWSHEET &&
                  entry.type != AssetType.VIEWSHEET_SNAPSHOT ||
                  parent.type == AssetType.TABLE_STYLE_FOLDER &&
                  entry.type != AssetType.TABLE_STYLE_FOLDER &&
                  entry.type != AssetType.TABLE_STYLE
               )
               {
                  return;
               }

               // make sure the drag entries are from this tree
               if(this.assetTree.getNodeByData("data", entry)) {
                  entries.push(entry);
               }
            }
         }
      }

      if(entries.length > 0) {
         this.confirm("_#(js:em.reports.drag.confirm)", () => {
            if(node.children && !node.leaf) {
               node.expanded = true;
            }

            this.dispatchChangeAssetEvent(node, parent, entries);
         });
      }
   }
}
