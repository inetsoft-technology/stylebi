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
import { Location } from "@angular/common";
import {
   AfterViewInit, ChangeDetectorRef, Component, ElementRef, NgZone, OnDestroy, OnInit, ViewChild
} from "@angular/core";
import { Title } from "@angular/platform-browser";
import { ActivatedRoute, Router } from "@angular/router";
import { NgbModal, NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { forkJoin, Observable, of, Subscription } from "rxjs";
import { catchError } from "rxjs/operators";
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { DateTypeFormatter } from "../../../../../../shared/util/date-type-formatter";
import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { RepositoryClientService } from "../../../common/repository-client/repository-client.service";
import { GuiTool } from "../../../common/util/gui-tool";
import { VSUtil } from "../../../vsobjects/util/vs-util";
import { ActionsContextmenuComponent } from "../../../widget/fixed-dropdown/actions-contextmenu.component";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { RepositoryBaseComponent } from "../../../widget/repository-tree/repository-base-component";
import {
   RepositoryEntryAction, RepositoryTreeService
} from "../../../widget/repository-tree/repository-tree.service";
import { ModelService } from "../../../widget/services/model.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { HideNavService } from "../../services/hide-nav.service";
import { FolderRow, SortKey, sortRows } from "./folder-rows";
import {
   FolderRef, GLOBAL_REPOSITORY_PATH, isRootFolder, isSameFolder, RepositoryFolderService,
   rootFolderOf
} from "./repository-folder.service";

const SPINNER_DELAY = 300;
const RELOAD_DELAY = 200;
const NEW_FOLDER_ACTION = "repository-tree new-folder";
const GONE_MESSAGE = "_#(js:The folder is no longer available)";

interface Crumb {
   label: string;
   folder: FolderRef;
   href: string;
}

/** Where keyboard focus was in the list before the rows were replaced. */
interface ListFocus {
   key?: string;
   part: string;
   order?: string[];
}

/**
 * The contents of one repository folder, shown in the Repository workspace under a breadcrumb.
 * The row menu is the repository tree's menu.
 */
@Component({
   selector: "p-folder-contents",
   templateUrl: "folder-contents.component.html",
   styleUrls: ["folder-contents.component.scss"],
   providers: [RepositoryClientService],
   imports: [NgbTooltip]
})
export class FolderContentsComponent extends RepositoryBaseComponent
   implements OnInit, AfterViewInit, OnDestroy
{
   @ViewChild("heading") heading: ElementRef<HTMLElement>;
   @ViewChild("header") header: ElementRef<HTMLElement>;

   folder: FolderRef;
   crumbs: Crumb[] = [];
   hiddenLevels = 0;
   crumbMenuOpen = false;
   state: "loading" | "ready" | "error" = "loading";
   spinner = false;
   announcement = "";
   rows: FolderRow[] = [];
   viewRows: FolderRow[] = [];
   sortKey: SortKey = null;
   descending = false;
   canNewFolder = false;
   openMenuKey: string = null;

   readonly moreOptions = "_#(js:More Options)";
   readonly columns: {key: SortKey, label: string, css: string}[] = [
      {key: "name", label: "_#(js:Name)", css: "col-name"},
      {key: "modified", label: "_#(js:Modified)", css: "col-modified"},
      {key: "modifiedBy", label: "_#(js:Modified By)", css: "col-modified-by"},
      {key: "created", label: "_#(js:Created)", css: "col-created"}
   ];

   private dateFormat: string;
   private folderNode: TreeNodeModel;
   private sequence = 0;
   private spinnerTimer: any;
   private reloadTimer: any;
   private retrying = false;
   private focusWasInPane = false;
   private renaming: {key: string, newName: string, newPath: string, folder: boolean};
   private resizeObserver: ResizeObserver;
   private subscriptions = new Subscription();

   constructor(repositoryTreeService: RepositoryTreeService, modalService: NgbModal,
               modelService: ModelService, router: Router,
               private route: ActivatedRoute,
               private folderService: RepositoryFolderService,
               private repositoryClient: RepositoryClientService,
               private dropdownService: FixedDropdownService,
               private hideNavService: HideNavService,
               private location: Location,
               private titleService: Title,
               private changeRef: ChangeDetectorRef,
               private zone: NgZone,
               private element: ElementRef<HTMLElement>)
   {
      super(repositoryTreeService, modalService, modelService, router);
   }

   ngOnInit(): void {
      let model: any = null;
      this.subscriptions.add(this.route.parent.data.subscribe(
         (data) => model = data.reportTabModel));
      this.dateFormat = model?.dateFormat;

      // a folder address outside the modern desktop tree view goes to the Repository root
      if(!GuiTool.isVizShell() || GuiTool.isMobileDevice() || model?.showRepositoryAsList) {
         this.goToRoot();
         return;
      }

      this.subscriptions.add(this.editViewsheet.subscribe(
         (entry: RepositoryEntry) => this.folderService.editEntry.next(entry)));
      this.subscriptions.add(this.route.queryParamMap.subscribe((params) => {
         const path = params.get("path");
         const global = params.get("global") === "true";
         const favorites = params.get("favorites") === "true";
         const folder = isRootFolder({path, global}) ? rootFolderOf(global, favorites) :
            {path, global, ...(favorites ? {favorites} : {})};

         if(!isSameFolder(this.folder, folder)) {
            this.showFolder(folder);
         }
      }));
      this.subscriptions.add(this.folderService.reload.subscribe(() => this.load(true)));
      this.subscriptions.add(this.repositoryTreeService.entryAction?.subscribe(
         () => this.scheduleReload()));
      this.repositoryClient.connect();
      this.subscriptions.add(this.repositoryClient.repositoryChanged.subscribe(
         () => this.scheduleReload()));
   }

   ngAfterViewInit(): void {
      if(typeof ResizeObserver !== "undefined" && this.header) {
         let width = -1;
         this.resizeObserver = new ResizeObserver((entries) => {
            const next = entries[0].contentRect.width;

            if(next !== width) {
               width = next;
               this.zone.run(() => this.layoutCrumbs());
            }
         });
         this.resizeObserver.observe(this.header.nativeElement);
      }
   }

   ngOnDestroy(): void {
      this.sequence++;
      clearTimeout(this.spinnerTimer);
      clearTimeout(this.reloadTimer);
      this.resizeObserver?.disconnect();
      this.subscriptions.unsubscribe();
      this.repositoryClient.disconnect();
   }

   get title(): string {
      return this.crumbs.length ? this.crumbs[this.crumbs.length - 1].label : "";
   }

   /** The crumbs shown after the first one and the "..." crumb, without the current folder. */
   get shownAncestors(): Crumb[] {
      return this.crumbs.slice(1 + this.hiddenLevels, -1);
   }

   get hiddenAncestors(): Crumb[] {
      return this.crumbs.slice(1, 1 + this.hiddenLevels);
   }

   // ---- navigation ----

   openRow(row: FolderRow): void {
      if(row.folder) {
         this.openFolder(this.childFolder(row.entry));
      }
      else {
         this.folderService.openEntry.next(row.entry);
      }
   }

   rowClick(row: FolderRow, event: MouseEvent): void {
      if(!event.ctrlKey && !event.metaKey && !event.shiftKey) {
         this.openRow(row);
      }
   }

   /** A link's modified click is left to the browser, which opens a new tab or window. */
   linkClick(event: MouseEvent, open: () => void): void {
      event.stopPropagation();

      if(!event.ctrlKey && !event.metaKey && !event.shiftKey) {
         event.preventDefault();
         open();
      }
   }

   /** A folder below this one, listed the same way. */
   private childFolder(entry: RepositoryEntry): FolderRef {
      return {
         path: entry.path,
         global: !!entry.defaultOrgAsset,
         ...(this.folder.favorites ? {favorites: true} : {})
      };
   }

   openFolder(folder: FolderRef): void {
      this.folderService.openFolder.next({folder, focusHeading: true});
   }

   openCrumbMenu(event: MouseEvent): void {
      const button = event.currentTarget as HTMLElement;
      const actions = this.hiddenAncestors.map((crumb, i) => ({
         id: () => "folder-crumb-" + i,
         // the menu draws the label as HTML, a folder name is text
         label: () => FolderContentsComponent.escapeHtml(crumb.label),
         icon: () => "",
         enabled: () => true,
         visible: () => true,
         action: () => this.openFolder(crumb.folder)
      } as AssemblyAction));
      this.crumbMenuOpen = true;
      this.openDropdown(button, event, [new AssemblyActionGroup(actions)],
         () => this.crumbMenuOpen = false);
   }

   // ---- row menu and New Folder ----

   openMenu(row: FolderRow, event: MouseEvent): void {
      event.stopPropagation();
      const button = event.currentTarget as HTMLElement;
      // focus goes to the button before an item runs, so a dialog gives it back there
      const groups = this.menuActions(row.node).map(actions => new AssemblyActionGroup(
         actions.map(action => ({
            ...action,
            action: (e: any) => {
               button.focus();
               action.action(e);
            }
         }))));
      this.openMenuKey = row.key;
      this.openDropdown(button, event, groups, () => this.openMenuKey = null);
   }

   newFolder(event: MouseEvent): void {
      (event.currentTarget as HTMLElement).focus();
      this.newFolderAction(this.folderNode)?.action(event);
   }

   private openDropdown(button: HTMLElement, event: MouseEvent, groups: AssemblyActionGroup[],
                        closed: () => void): void
   {
      const rect = button.getBoundingClientRect();
      const dropdownRef = this.dropdownService.open(ActionsContextmenuComponent, {
         position: {x: rect.left, y: rect.bottom + 2},
         contextmenu: true
      });
      const contextmenu: ActionsContextmenuComponent = dropdownRef.componentInstance;
      contextmenu.sourceEvent = event;
      VSUtil.operateMenuFromKeyboard(dropdownRef, contextmenu, button, event.detail === 0);
      contextmenu.actions = groups;
      dropdownRef.afterClosed?.subscribe(() => {
         closed();
         this.changeRef.detectChanges();
      });
   }

   private menuActions(node: TreeNodeModel): AssemblyAction[][] {
      const groups = node ? this.createActions0(node, [node]) : null;
      return (groups || [])
         .map(group => group.actions.filter(action => action.visible()))
         .filter(actions => actions.length > 0);
   }

   private newFolderAction(node: TreeNodeModel): AssemblyAction {
      return this.menuActions(node)
         .reduce((all, actions) => all.concat(actions), [])
         .find(action => action.id() === NEW_FOLDER_ACTION);
   }

   public refreshTree(): void {
      this.scheduleReload();
      this.folderService.refreshTree.next();
   }

   protected entryActionCompleted(action: RepositoryEntryAction): void {
      super.entryActionCompleted(action);

      // the favorites actions call refreshTree() themselves
      if(action.type !== "favorites") {
         this.refreshTree();
      }
   }

   protected entryRenaming(entry: RepositoryEntry, newName: string): void {
      const row = this.rows.find(r => r.entry.path === entry.path);

      if(row) {
         const slash = entry.path.lastIndexOf("/");
         this.renaming = {
            key: row.key,
            newName,
            newPath: entry.path.substring(0, slash + 1) + newName,
            folder: row.folder
         };
      }
   }

   // ---- sorting ----

   sort(key: SortKey, label: string): void {
      this.descending = this.sortKey === key ? !this.descending : false;
      this.sortKey = key;
      this.viewRows = sortRows(this.rows, this.sortKey, this.descending);
      this.announcement = label + ", " +
         (this.descending ? "_#(js:Descending)" : "_#(js:Ascending)");
   }

   ariaSort(key: SortKey): string {
      return this.sortKey !== key ? null : this.descending ? "descending" : "ascending";
   }

   /** Opens the tooltip of an element whose text is cut off. */
   showTip(tooltip: NgbTooltip, element: HTMLElement): void {
      if(element.scrollWidth > element.clientWidth) {
         tooltip.open();
      }
   }

   // ---- loading ----

   retry(): void {
      this.retrying = true;
      this.heading?.nativeElement.focus();
      this.load(false);
   }

   private showFolder(folder: FolderRef): void {
      this.folder = folder;
      // the menus offer what they offer in the Favorites tree; set before the rows are built
      this.isFavoritesTree = !!folder.favorites;
      this.sortKey = null;
      this.descending = false;
      this.renaming = null;
      this.retrying = false;
      this.announcement = "";
      this.showCrumbs(this.provisionalLabels());
      const focusHeading = this.folderService.focusHeading;
      this.folderService.focusHeading = false;
      this.load(false);

      if(focusHeading) {
         this.focusWasInPane = true;
         setTimeout(() => this.heading?.nativeElement.focus());
      }
   }

   private scheduleReload(): void {
      clearTimeout(this.reloadTimer);
      this.reloadTimer = setTimeout(() => this.load(true), RELOAD_DELAY);
   }

   /** The paths from the root to the folder. */
   private paths(): string[] {
      if(isRootFolder(this.folder)) {
         return [this.folder.path];
      }

      const segments = this.folder.path.split("/");
      return [this.folder.global ? GLOBAL_REPOSITORY_PATH : "/",
              ...segments.map((s, i) => segments.slice(0, i + 1).join("/"))];
   }

   private listing(path: string): Observable<TreeNodeModel> {
      return this.repositoryTreeService.getFolder(path, undefined, undefined, undefined,
         !!this.folder.favorites,
         false, false, true, false, false, false, true, false, this.folder.global);
   }

   /**
    * Lists every level of the path, so that a folder its parent no longer lists is told from an
    * empty one, and so that each level has the name the tree shows.
    */
   private load(background: boolean): void {
      if(!this.folder) {
         return;
      }

      const sequence = ++this.sequence;

      // not while a load is running: the rows that held focus are already gone then
      if(!background || this.state === "ready") {
         this.focusWasInPane = this.hasFocus();
      }

      if(!background) {
         this.state = "loading";
         this.rows = this.viewRows = [];
         this.folderNode = null;
         this.canNewFolder = false;
         this.spinner = false;
         clearTimeout(this.spinnerTimer);
         this.spinnerTimer = setTimeout(() => {
            this.spinner = true;
            this.announcement = "_#(js:Loading)";
         }, SPINNER_DELAY);
      }

      const paths = this.paths();
      forkJoin(paths.map(path => this.listing(path).pipe(catchError(() => of(null)))))
         .subscribe((levels: TreeNodeModel[]) => {
            if(sequence === this.sequence) {
               this.showListings(paths, levels);
            }
         });
   }

   private showListings(paths: string[], levels: TreeNodeModel[]): void {
      const nodes: TreeNodeModel[] = [];

      for(let i = 1; i < paths.length; i++) {
         if(!levels[i - 1]) {
            this.loadFailed();
            return;
         }

         const node = levels[i - 1].children?.find(child => child.data?.path === paths[i] &&
            child.data.type === RepositoryEntryType.FOLDER);

         if(!node) {
            this.folderGone(i - 1 === 0 ? "/" : paths[i - 1]);
            return;
         }

         nodes.push(node);
      }

      const listing = levels[levels.length - 1];

      if(!listing) {
         this.loadFailed();
         return;
      }

      const focus = this.captureFocus();
      const wasLoading = this.state !== "ready";
      clearTimeout(this.spinnerTimer);
      this.spinner = false;
      this.retrying = false;
      this.state = "ready";
      // the root has no parent that lists it, its own listing is its node
      this.folderNode = nodes[nodes.length - 1] || listing;
      this.showCrumbs([levels[0].label, ...nodes.map(node => node.label)]);
      this.rows = (listing.children || []).map(node => this.createRow(node));
      this.viewRows = sortRows(this.rows, this.sortKey, this.descending);
      this.canNewFolder = !!this.newFolderAction(this.folderNode);

      if(this.rows.length === 0) {
         this.announcement = "_#(js:This folder is empty)";
      }
      else if(wasLoading) {
         this.announcement = "";
      }

      this.folderService.listed.next({folder: this.folder, children: listing.children || []});
      this.changeRef.detectChanges();
      this.layoutCrumbs();
      this.restoreFocus(focus);
   }

   private loadFailed(): void {
      // a background refresh that fails keeps what is on screen
      if(this.state === "ready") {
         return;
      }

      clearTimeout(this.spinnerTimer);
      this.spinner = false;
      this.announcement = "";
      this.state = "error";
      this.changeRef.detectChanges();

      if(this.retrying) {
         this.retrying = false;
         this.query("[data-part='retry']")?.focus();
      }
   }

   private folderGone(parentPath: string): void {
      clearTimeout(this.spinnerTimer);
      // focus that has since gone elsewhere (the tree, its search box) stays there
      const active = document.activeElement;
      const focusHeading = this.hasFocus() ||
         this.focusWasInPane && (!active || active === document.body);
      this.sequence++;
      // in Favorites a folder also leaves the list when its last favorite is removed
      if(!this.folder.favorites) {
         this.repositoryTreeService.notify({type: "warning", content: GONE_MESSAGE});
      }

      // replaced, so that Back does not return to the dead address and be sent on again
      this.folderService.openFolder.next(
         {
            folder: {
               path: parentPath,
               global: this.folder.global,
               ...(this.folder.favorites ? {favorites: true} : {})
            },
            focusHeading,
            replaceUrl: true
         });
   }

   private goToRoot(): void {
      this.router.navigate(["/portal/tab/report"], {replaceUrl: true});
   }

   // ---- rows and crumbs ----

   private createRow(node: TreeNodeModel): FolderRow {
      const entry: RepositoryEntry = node.data;
      const folder = entry.type === RepositoryEntryType.FOLDER;
      const asset = folder ? null : entry.entry;
      const modified = asset?.modifiedDate || 0;
      const created = asset?.createdDate || 0;

      return {
         key: `${entry.type}:${!!entry.defaultOrgAsset}:${entry.path}`,
         node,
         entry,
         folder,
         name: node.label,
         icon: this.repositoryTreeService.getCSSIcon(entry, false),
         modified,
         created,
         modifiedBy: asset?.modifiedUsername || "",
         modifiedLabel: DateTypeFormatter.getLocalTime(modified, this.dateFormat),
         createdLabel: DateTypeFormatter.getLocalTime(created, this.dateFormat),
         hasMenu: this.menuActions(node).length > 0,
         href: folder ?
            this.folderHref(this.childFolder(entry)) :
            this.repositoryTreeService.getContentSource(entry)
      };
   }

   private folderHref(folder: FolderRef): string {
      const queryParams = this.hideNavService.appendParameter({
         ...(isRootFolder(folder) ? {} : {path: folder.path}),
         ...(folder.global ? {global: "true"} : {}),
         ...(folder.favorites ? {favorites: "true"} : {})
      });
      return this.location.prepareExternalUrl(this.router.serializeUrl(
         this.router.createUrlTree(["/portal/tab/report/folder"], {queryParams})));
   }

   private provisionalLabels(): string[] {
      const rootPath = rootFolderOf(this.folder.global).path;
      const rootNode = GuiTool.findNode(this.folderService.treeRoot, n => n.data?.path === rootPath &&
         !!n.data.defaultOrgAsset === this.folder.global);
      const root = this.folder.favorites && !this.folder.global ? "_#(js:Favorites)" :
         rootNode?.label ||
         (this.folder.global ? GLOBAL_REPOSITORY_PATH : "_#(js:Repository)");
      return [root, ...this.paths().slice(1).map(path => {
         const node = GuiTool.findNode(this.folderService.treeRoot, n => n.data?.path === path &&
            !!n.data.defaultOrgAsset === this.folder.global);
         return node?.label || path.substring(path.lastIndexOf("/") + 1);
      })];
   }

   private showCrumbs(labels: string[]): void {
      const paths = this.paths();
      this.crumbs = labels.map((label, i) => {
         const folder = {
            path: paths[i],
            global: this.folder.global,
            ...(this.folder.favorites ? {favorites: true} : {})
         };
         return {label, folder, href: this.folderHref(folder)};
      });
      this.hiddenLevels = Math.min(this.hiddenLevels, Math.max(0, this.crumbs.length - 2));
      this.titleService.setTitle(this.title);
   }

   /**
    * Collapses middle levels into "...", starting next to the first crumb, until the current
    * folder's name is whole. When all are hidden the name is left to its ellipsis.
    */
   layoutCrumbs(): void {
      const levels = Math.max(0, this.crumbs.length - 2);

      for(let hidden = 0; hidden <= levels; hidden++) {
         this.hiddenLevels = hidden;
         this.changeRef.detectChanges();
         const title = this.heading?.nativeElement;

         if(!title || title.scrollWidth <= title.clientWidth) {
            break;
         }
      }
   }

   // ---- focus ----

   private hasFocus(): boolean {
      return this.element.nativeElement.contains(document.activeElement);
   }

   private query(selector: string): HTMLElement {
      return this.element.nativeElement.querySelector(selector);
   }

   private captureFocus(): ListFocus {
      const active = document.activeElement as HTMLElement;

      if(!active || !this.element.nativeElement.contains(active)) {
         return null;
      }

      const part = active.getAttribute("data-part");
      const key = active.closest("tr[data-key]")?.getAttribute("data-key");

      if(key) {
         return {key, part, order: this.viewRows.map(row => row.key)};
      }

      return part === "empty-new" ? {part} : null;
   }

   private restoreFocus(focus: ListFocus): void {
      const renaming = this.renaming;
      let renamed: FolderRow = null;

      if(renaming) {
         renamed = this.rows.find(row => row.folder === renaming.folder &&
            row.key !== renaming.key &&
            (row.entry.path === renaming.newPath || row.name === renaming.newName)) ||
            this.rows.find(row => row.key === renaming.key);

         if(renamed && (renamed.key !== renaming.key || renamed.name === renaming.newName)) {
            this.renaming = null;
         }
      }

      if(!focus) {
         return;
      }

      if(focus.part === "empty-new") {
         if(this.rows.length > 0) {
            this.query("[data-part='new-folder']")?.focus();
         }

         return;
      }

      if(renamed && focus.key === renaming.key) {
         this.focusRow(renamed.key, "menu");
      }
      else if(this.rows.some(row => row.key === focus.key)) {
         this.focusRow(focus.key, focus.part);
      }
      else {
         const index = focus.order.indexOf(focus.key);
         const exists = (key: string) => this.rows.some(row => row.key === key);
         const next = focus.order.slice(index + 1).find(exists) ||
            focus.order.slice(0, index).reverse().find(exists);

         if(next) {
            this.focusRow(next, "name");
         }
         else {
            (this.query("[data-part='empty-new']") || this.heading?.nativeElement)?.focus();
         }
      }
   }

   private focusRow(key: string, part: string): void {
      const row = Array.from<HTMLElement>(
         this.element.nativeElement.querySelectorAll("tr[data-key]"))
         .find(element => element.getAttribute("data-key") === key);
      const target = row?.querySelector<HTMLElement>(`[data-part='${part}']`) ||
         row?.querySelector<HTMLElement>("[data-part='name']");

      if(target && document.activeElement !== target) {
         target.focus();
      }
   }

   private static escapeHtml(text: string): string {
      return String(text ?? "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
         .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
   }
}
