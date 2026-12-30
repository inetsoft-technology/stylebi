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
import { HttpClient, HttpParams } from "@angular/common/http";
import {
   AfterViewInit, ChangeDetectorRef,
   Component,
   EventEmitter,
   Input,
   OnDestroy,
   OnInit,
   Optional,
   Output,
   ViewChild
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subscription } from "rxjs";
import { createAssetEntry } from "../../../../../../shared/data/asset-entry";
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { LocalStorage } from "../../../common/util/local-storage.util";
import { PageTabService, TabInfoModel } from "../../../viewer/services/page-tab.service";
import { RepositoryTreeComponent } from "../../../widget/repository-tree/repository-tree.component";
import {
   RepositoryEntryAction, RepositoryTreeService
} from "../../../widget/repository-tree/repository-tree.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { ReportTabModel } from "../report-tab-model";
import {
   FolderRef, GLOBAL_REPOSITORY_PATH, isRootFolder, RepositoryFolderService
} from "../folder/repository-folder.service";
import { Tool } from "../../../../../../shared/util/tool";
import { CurrentUserService } from "../../../../../../shared/util/current-user.service";
import { EnterClickDirective } from "../../../widget/directive/enter-click.directive";
import { RepositoryFolderListComponent } from "../mobile/repository-folder-list.component";

import { FormsModule } from "@angular/forms";

const SEARCH_URI = "../api/portal/tree/search";
const GET_PORTAL_TREE_FOLDER = "../api/portal/tree";

@Component({
    selector: "p-repository-tree-view",
    templateUrl: "./repository-tree-view.component.html",
    styleUrls: ["./repository-tree-view.component.scss"],
    imports: [FormsModule, EnterClickDirective, RepositoryTreeComponent, RepositoryFolderListComponent]
})
export class RepositoryTreeViewComponent implements OnInit, AfterViewInit, OnDestroy {
   @Input() model: ReportTabModel;
   @Input() openedEntrys: RepositoryEntry[] = [];
   @Output() entryOpened = new EventEmitter<RepositoryEntry>();
   @Output() entryDeleted = new EventEmitter<RepositoryEntry>();
   @Output() editViewsheet = new EventEmitter<RepositoryEntry>();
   @Input() isMobile: boolean = false;

   @Input()
   set rootNode(node: TreeNodeModel) {
      const doSelectEntry = !this.rootNode && !!node && !!this._selectedEntry;
      this._rootNode = node;
      this.loading = node == null;

      if(doSelectEntry) {
         this.selectEntry(this._selectedEntry, true);
      }

      this.scheduleHighlight();
   }

   get rootNode(): TreeNodeModel {
      return this._rootNode;
   }

   @Input()
   set selectedEntry(entry: RepositoryEntry) {
      this._selectedEntry = entry;
      this._inputEntry = entry;
      this.selectEntry(entry);
   }

   get selectedEntry(): RepositoryEntry {
      return this._selectedEntry;
   }

   @ViewChild(RepositoryTreeComponent) repositoryTree: RepositoryTreeComponent;

   selectedNode: TreeNodeModel;
   searchString: string;
   searchMode = false;
   searchRootNode: TreeNodeModel;
   favoritesMode = false;
   favoritesRootNode: TreeNodeModel;
   loading = true;

   private _selectedEntry: RepositoryEntry;
   // the parent's selection, _selectedEntry also holds what was clicked in the tree
   private _inputEntry: RepositoryEntry;
   private highlighted: FolderRef;
   private highlightTimer: any;
   private scrollPending = false;
   private _rootNode: TreeNodeModel;
   private subscriptions = new Subscription();

   private currOrgID: string = null;

   constructor(private http: HttpClient, private modal: NgbModal,
               private pageTabService: PageTabService,
               private changeDetectorRef: ChangeDetectorRef,
               private currentUserService: CurrentUserService,
               @Optional() private folderService?: RepositoryFolderService,
               @Optional() private repositoryTreeService?: RepositoryTreeService)
   {
      this.subscriptions.add(this.currentUserService.getPortalCurrentUser().subscribe(user => this.currOrgID = user?.name?.orgID ?? null));

      this.subscriptions.add(this.pageTabService.onRefreshPage.subscribe((tab: TabInfoModel) => {
         let entry = createAssetEntry(tab.id);

         if(!!entry.user && !entry.path.startsWith(Tool.MY_REPORTS)) {
            entry.path = Tool.MY_REPORTS + "/" + entry.path;
         }

         // the phone folder list has no tree to expand (it follows the open entry by itself)
         if(entry && this.rootNode && this.repositoryTree) {
            this.repositoryTree.selectAndExpandToPath(entry.path, this.rootNode,
               entry.organization != this.currOrgID);
         }
      }));
   }

   ngOnInit(): void {
      if(LocalStorage.getItem("favorites-tree-mode") == "true") {
         this.favoritesMode = true;
         this.refreshTree();
      }

      if(this.folderService) {
         this.subscriptions.add(this.folderService.shown.subscribe(
            (folder) => this.shownFolderChanged(folder)));
         this.subscriptions.add(this.folderService.restoreHighlight.subscribe(
            (entry) => this.restoreHighlight(entry)));
         this.subscriptions.add(this.folderService.refreshTree.subscribe(
            () => this.refreshTree()));
         this.subscriptions.add(this.folderService.listed.subscribe(
            (listing) => this.syncFolder(listing.folder, listing.children)));
         this.subscriptions.add(this.repositoryTreeService?.entryAction?.subscribe(
            (action) => this.syncFavorite(action)));
      }
   }

   ngAfterViewInit(): void {
      if(this._selectedEntry) {
         this.selectEntry(this._selectedEntry);
      }
   }

   ngOnDestroy(): void {
      clearTimeout(this.highlightTimer);
      this.subscriptions.unsubscribe();
   }

   /**
    * The phone layout in the modern look shows the Repository one folder at a time instead of as an
    * indented tree (Bug #85410). Classic, a custom theme, the desktop and the dialogs keep the tree.
    */
   get folderMode(): boolean {
      return this.isMobile && GuiTool.isVizShell() &&
         !document.documentElement.classList.contains("custom-theme");
   }

   get flatKind(): "search" | "favorites" | null {
      return this.searchMode ? "search" : this.favoritesMode ? "favorites" : null;
   }

   get currentRootNode(): TreeNodeModel {
      return this.searchMode ? this.searchRootNode :
         this.favoritesMode ? this.favoritesRootNode : this.rootNode;
   }

   nodeSelected(node: TreeNodeModel) {
      this._selectedEntry = node.data;

      if(this.folderService) {
         this.folderService.favoritesTree = this.favoritesMode;
      }

      this.entryOpened.emit(this._selectedEntry);
   }

   folderEntryOpened(entry: RepositoryEntry): void {
      this._selectedEntry = entry;
      this.entryOpened.emit(entry);
   }

   // a favorite folder was tapped in the phone list: back to browsing
   leaveFlatMode(): void {
      this.searchString = null;
      this.searchMode = false;
      this.favoritesMode = false;
      LocalStorage.setItem("favorites-tree-mode", "false");
   }

   refreshTree(): void {
      if(this.favoritesMode) {
         this.showFavoritesTree();
      }
      else if(this.searchMode) {
         this.search();
      }
      else if(this.repositoryTree) {
         this.repositoryTree.refreshTree();
      }
   }

   public updateRootNode(node: TreeNodeModel) {
      if(this.favoritesMode) {
         this.favoritesRootNode = node;
      }
      else {
         this._rootNode = node;
      }

      this.scheduleHighlight();
   }

   clickFavoritesBtn(): void {
      this.searchMode = false;
      this.favoritesMode = !this.favoritesMode;
      this.reopenShownFolder();
      setTimeout(() => {
         this.refreshTree();
         this.scheduleHighlight(true);
      });
      LocalStorage.setItem("favorites-tree-mode", String(this.favoritesMode));
   }

   /** A folder in the workspace lists what the tree now lists. */
   private reopenShownFolder(): void {
      if(!this.folderService) {
         return;
      }

      this.folderService.favoritesTree = this.favoritesMode;
      const shown = this.folderService.shown.value;

      if(shown) {
         const folder = {path: shown.path, global: shown.global, favorites: this.favoritesMode};
         // replaced, so that Back does not return to a list the tree no longer matches
         this.folderService.openFolder.next({folder, focusHeading: false, replaceUrl: true});
      }
   }

   showFavoritesTree(): void {
      let params = new HttpParams()
         .set("path", "/")
         .set("checkDetailType", "false")
         .set("isReport", "true")
         .set("isFavoritesTree", "true");

      this.http.get<TreeNodeModel>(GET_PORTAL_TREE_FOLDER, { params }).subscribe(
         (favoritesNode) => {
            this.favoritesRootNode = favoritesNode;
            this.favoritesRootNode.expanded = true;
            this.scheduleHighlight(true);
         },
         (error) => ComponentTool.showHttpError("Failed to show Favorites", error, this.modal)
      );
   }

   resetSearchMode(): void {
      this.searchString = null;
      this.searchMode = false;
      //wait a tick so that the viewchild updates and the correct tree is refreshed
      setTimeout(() => {
         this.refreshTree();
         this.scheduleHighlight(true);
      });
   }

   search(): void {
      if(!!this.searchString && this.searchString.trim()) {
         let _params = new HttpParams().set("searchString", this.searchString)
                                       .set("favoritesMode", this.favoritesMode + "");

         this.http.get<TreeNodeModel>(SEARCH_URI, { params: _params }).subscribe(
            (node) => {
               this.searchRootNode = node;
               this.searchMode = true;
               this.changeDetectorRef.detectChanges();
               this.scheduleHighlight(true);
            },
            (error) => ComponentTool.showHttpError("Failed to search assets", error, this.modal)
         );
      }
   }

   searchStringChanged() {
      if(!this.searchString) {
         this.resetSearchMode();
      }
   }

   // ---- the folder shown in the workspace ----

   private shownFolderChanged(folder: FolderRef): void {
      if(folder) {
         this.scheduleHighlight(true);
      }
      else if(this.highlighted) {
         this.highlighted = null;

         if(!this._inputEntry) {
            this.highlight(null);
         }
      }
   }

   private restoreHighlight(entry: RepositoryEntry): void {
      if(this.folderService.shown.value) {
         this.scheduleHighlight(true);
      }
      else if(entry) {
         this.selectEntry(entry);

         if(this.selectedNode) {
            this.highlight(this.selectedNode);
         }
      }
      else {
         this.highlight(null);
      }
   }

   private scheduleHighlight(scroll: boolean = false): void {
      if(!this.folderService?.shown.value) {
         return;
      }

      this.scrollPending = this.scrollPending || scroll;
      clearTimeout(this.highlightTimer);
      // the tree takes the root on the next change detection
      this.highlightTimer = setTimeout(() => this.applyHighlight());
   }

   private applyHighlight(): void {
      const folder = this.folderService.shown.value;
      const root = this.currentRootNode;

      if(!folder || !root || !this.repositoryTree?.tree) {
         return;
      }

      this.highlighted = folder;
      const atRoot = isRootFolder(folder);
      const node = GuiTool.findNode(root, (n) => !!n.data &&
         !!n.data.defaultOrgAsset === folder.global &&
         (atRoot ? n.data.path === (folder.global ? GLOBAL_REPOSITORY_PATH : "/") :
            n.data.type === RepositoryEntryType.FOLDER && n.data.path === folder.path));

      if(node) {
         this.highlight(node);
      }
      else {
         this.highlight(null);

         // search results and favorites are only what they are, nothing is loaded into them
         if(!this.flatKind && !atRoot) {
            this.loadToFolder(folder);
         }
      }
   }

   private loadToFolder(folder: FolderRef): void {
      const rootPath = folder.global ? GLOBAL_REPOSITORY_PATH : "/";
      const start = GuiTool.findNode(this.rootNode, (n) => !!n.data &&
         n.data.path === rootPath && !!n.data.defaultOrgAsset === folder.global);
      const segments = folder.path.split("/");
      const paths = segments.map((s, i) => segments.slice(0, i + 1).join("/"));

      const walk = (node: TreeNodeModel, index: number, loaded: boolean) => {
         if(index === paths.length) {
            this.highlight(node);
            return;
         }

         const child = node.children?.find(n => n.data?.path === paths[index] &&
            n.data.type === RepositoryEntryType.FOLDER);

         if(child) {
            walk(child, index + 1, false);
         }
         else if(!loaded && !node.children?.length && this.repositoryTreeService) {
            this.repositoryTreeService.getFolder(node.data.path, undefined, undefined, undefined,
               false, false, false, true, false, false, false, true, false, folder.global)
               .subscribe((data) => {
                  if(this.folderService.shown.value === folder) {
                     node.children = data.children;
                     walk(node, index, true);
                  }
               });
         }
      };

      if(start) {
         walk(start, 0, false);
      }
   }

   private highlight(node: TreeNodeModel): void {
      this.selectedNode = node;
      const tree = this.repositoryTree;

      if(!tree?.tree) {
         return;
      }

      if(!node) {
         tree.deselectAllNodes();
         return;
      }

      // set on the tree too, a click there may have moved the selection away from selectedNode
      tree._selectedNode = node;
      tree.tree.selectAndExpandToNode(node);

      if(this.scrollPending) {
         this.scrollPending = false;
         setTimeout(() => this.repositoryTree?.scrollSelectedIntoView());
      }
   }

   /** Puts what the workspace just listed into the tree's copy of that folder. */
   private syncFolder(folder: FolderRef, children: TreeNodeModel[]): void {
      // a list of the favorites only is not the folder's content
      if(folder.favorites) {
         return;
      }

      const node = GuiTool.findNode(this.rootNode, (n) => !!n.data &&
         n.data.type === RepositoryEntryType.FOLDER && n.data.path === folder.path &&
         !!n.data.defaultOrgAsset === folder.global);

      if(!node || !node.expanded && !node.children?.length) {
         return;
      }

      const old = node.children || [];
      node.children = children.map(child => {
         const previous = old.find(n => n.data?.path === child.data?.path &&
            n.data?.type === child.data?.type);

         return {
            ...child,
            expanded: previous ? previous.expanded : child.expanded,
            children: previous?.children?.length ? previous.children : child.children
         };
      });
      this.scheduleHighlight();
   }

   private syncFavorite(action: RepositoryEntryAction): void {
      if(action.type !== "favorites") {
         return;
      }

      const queue: TreeNodeModel[] = this.rootNode ? [this.rootNode] : [];

      while(queue.length > 0) {
         const node = queue.shift();

         if(node.data && node.data.type === action.entry.type &&
            node.data.path === action.entry.path &&
            !!node.data.defaultOrgAsset === !!action.entry.defaultOrgAsset)
         {
            node.data.favoritesUser = action.favorite;
         }

         queue.push(...(node.children || []));
      }
   }

   private selectEntry(entry: RepositoryEntry, expandToPath: boolean = false): void {
      // while a folder is shown, the folder is what the tree marks
      if(this.folderService?.shown.value && (!entry || entry.type === RepositoryEntryType.FOLDER)) {
         this.scheduleHighlight();
         return;
      }

      // no repositoryTree on the phone folder list, which reveals the entry's folder by itself
      if(this.repositoryTree && this.rootNode) {
         if(entry) {
            this.selectedNode = GuiTool.findNode(this.rootNode, (node) => {
               if(node.data && node.data.type === entry.type) {
                  const nodeEntry = node.data;

                  if(nodeEntry.type === RepositoryEntryType.VIEWSHEET &&
                          nodeEntry.entry && entry.entry)
                  {
                     return nodeEntry.entry.identifier === entry.entry.identifier;
                  }

               }
               return false;
            });

            // selected node wasn't found so check along the path.
            // it may not have been loaded yet.
            if(this.selectedNode == null || expandToPath) {
               let path = entry.path;

               if(!!entry.owner && !entry.path.startsWith(Tool.MY_REPORTS)) {
                  path = Tool.MY_REPORTS + "/" + path;
               }

               let defaultOrgAsset = this.currOrgID != entry.entry.organization;
               this.repositoryTree.selectAndExpandToPath(path, this.rootNode, defaultOrgAsset);
            }
         }
         else {
            this.selectedNode = null;
            this.repositoryTree.deselectAllNodes();
         }
      }
   }
}
