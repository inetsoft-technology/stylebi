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
import { NgClass } from "@angular/common";
import {
   AfterViewChecked,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   Input,
   OnChanges,
   OnDestroy,
   Output,
   SimpleChanges
} from "@angular/core";
import { firstValueFrom, Subscription } from "rxjs";
import { convertToKey } from "../../../../../../em/src/app/settings/security/users/identity-id";
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { CurrentUserService } from "../../../../../../shared/util/current-user.service";
import { Tool } from "../../../../../../shared/util/tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { LocalStorage } from "../../../common/util/local-storage.util";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { RepositoryFolderState } from "./repository-folder-state";

/** The key of the last folder; the user is appended (Bug #85410). */
export const FOLDER_STORAGE_KEY = "repository-mobile-folder";
const SEPARATOR = " > ";

/** Where a folder is: its repository path, and whether it is in the host global repository. */
export interface FolderRef {
   path: string;
   host: boolean;
}

export interface FolderRow {
   node: TreeNodeModel;
   label: string;
   folder: boolean;
   subtitle: string;
   selected: boolean;
   favorite: boolean;
   iconClass: string;
}

/**
 * The phone Repository list (Bug #85410): one folder at a time instead of an indented tree, a title
 * bar with a back arrow, the path of the folder under the title, and flat lists for search results
 * and Favorites. Shown by the repository tree view on the phone layout in the modern look only.
 */
@Component({
    selector: "p-repository-folder-list",
    templateUrl: "./repository-folder-list.component.html",
    styleUrls: ["./repository-folder-list.component.scss"],
    imports: [NgClass]
})
export class RepositoryFolderListComponent implements OnChanges, OnDestroy, AfterViewChecked {
   /** The repository root; its children are the top level. */
   @Input() set rootNode(node: TreeNodeModel) {
      if(node === this._root) {
         return;
      }

      this._root = node;
      this.state = node ? new RepositoryFolderState(node) : null;
      this.resolved = false;
      this.apply();
   }

   get rootNode(): TreeNodeModel {
      return this._root;
   }

   /** The search result or Favorites tree, to be shown as a flat list, when one is on. */
   @Input() flatRoot: TreeNodeModel;
   @Input() flatKind: "search" | "favorites" | null = null;

   /** The route's open dashboard; it is remembered after it closes (the row stays highlighted). */
   @Input() set selectedEntry(entry: RepositoryEntry) {
      if(entry && entry.type === RepositoryEntryType.VIEWSHEET) {
         this.lastOpened = entry;
         this.pendingReveal = true;
         this.apply();
      }
   }

   @Output() entryOpened = new EventEmitter<RepositoryEntry>();
   /** A favorite folder was tapped: the parent leaves Favorites mode. */
   @Output() flatExited = new EventEmitter<void>();

   state: RepositoryFolderState = null;
   pathExpanded = false;
   flatRows: FolderRow[] = [];
   flatLoading = false;
   lastOpened: RepositoryEntry = null;
   readonly rootLabel = "_#(js:Repository)";

   private _root: TreeNodeModel = null;
   private pendingReveal = false;
   private resolved = false;
   private folderRef: FolderRef | null | undefined = undefined;
   private userReady = false;
   private userKey = "";
   private currOrgID: string = null;
   private navToken = 0;
   private flatToken = 0;
   private pending = 0;
   private rowsKey: any[] = null;
   private rowsFlat = false;
   private rowsCache: FolderRow[] = [];
   // where focus goes after the next view update: set by a tap or key inside the list only
   private pendingFocus: {row: TreeNodeModel} | "title" | null = null;
   private subscription = new Subscription();

   constructor(private repositoryTreeService: RepositoryTreeService,
               currentUserService: CurrentUserService,
               private changeRef: ChangeDetectorRef,
               private hostRef: ElementRef<HTMLElement>)
   {
      this.subscription.add(currentUserService.getPortalCurrentUser().subscribe(user => {
         this.currOrgID = user?.name?.orgID ?? null;
         this.userKey = user?.name ? convertToKey(user.name) : "";
         this.userReady = true;
         this.apply();
      }));
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes.flatRoot || changes.flatKind) {
         this.rebuildFlat();
      }
   }

   // The focused button is destroyed when the list changes: focus the title after going into a folder,
   // the row just left after going back (the title when that row is not there).
   ngAfterViewChecked(): void {
      const target = this.pendingFocus;

      if(!target) {
         return;
      }

      this.pendingFocus = null;
      const host = this.hostRef.nativeElement;
      let element: HTMLElement = null;

      if(target !== "title") {
         const index = this.rows.findIndex(r => r.node === target.row);
         element = index < 0 ? null : host.querySelectorAll<HTMLElement>(".folder-row")[index];
      }

      (element ?? host.querySelector<HTMLElement>(".folder-title"))?.focus();
   }

   ngOnDestroy(): void {
      this.subscription.unsubscribe();
      this.navToken++;
      this.flatToken++;
   }

   get flat(): boolean {
      return !!this.flatKind;
   }

   get loading(): boolean {
      return this.pending > 0 || this.flatLoading;
   }

   get canGoBack(): boolean {
      return !!this.state && this.state.canGoBack;
   }

   get title(): string {
      return !this.state || this.state.atTop ? this.rootLabel : this.labelOf(this.state.current);
   }

   /** The ancestors of the current folder, from the repository root. */
   get pathText(): string {
      if(!this.state) {
         return "";
      }

      return this.state.ancestors
         .map((node, i) => i === 0 ? this.rootLabel : this.labelOf(node))
         .join(SEPARATOR);
   }

   /**
    * The rows to show. Built again only when the folder, its children, the flat results or the
    * highlighted entry change, not on every change-detection pass (Bug #85410 review 2).
    */
   get rows(): FolderRow[] {
      const current = this.state?.current;
      const key = this.flat ? [this.flatRows, this.lastOpened] :
         [current, current?.children, current?.children?.length, this.lastOpened];

      if(!this.rowsKey || this.rowsFlat !== this.flat || key.some((k, i) => k !== this.rowsKey[i])) {
         this.rowsKey = key;
         this.rowsFlat = this.flat;
         this.rowsCache = this.flat ?
            this.flatRows.map(row => ({...row, selected: !row.folder && this.isOpened(row.node.data)})) :
            (current?.children ?? []).map(node => this.createRow(node, ""));
      }

      return this.rowsCache;
   }

   togglePath(): void {
      this.pathExpanded = !this.pathExpanded;
   }

   back(): void {
      const left = this.state?.current;

      if(this.state && this.state.back()) {
         this.pendingFocus = left ? {row: left} : "title";
         this.pathExpanded = false;
         this.navToken++;
         this.remember();
      }
   }

   tapRow(row: FolderRow): void {
      if(!row.folder) {
         this.lastOpened = row.node.data;
         this.entryOpened.emit(row.node.data);
         return;
      }

      if(this.flat) {
         // a favorite folder: leave Favorites and browse it
         this.flatExited.emit();
         this.goTo({path: row.node.data.path, host: !!row.node.data.defaultOrgAsset});
         return;
      }

      this.state.open(row.node);
      this.pendingFocus = "title";
      this.pathExpanded = false;
      this.navToken++;
      this.remember();
      this.load(row.node, false);
   }

   isFolder(node: TreeNodeModel): boolean {
      const type = node?.data?.type;
      return typeof type === "number" && (type & RepositoryEntryType.FOLDER) !== 0;
   }

   labelOf(node: TreeNodeModel): string {
      return node.alias || node.baseLabel || node.data?.properties?.localStr || node.label || "";
   }

   private createRow(node: TreeNodeModel, subtitle: string): FolderRow {
      const folder = this.isFolder(node);

      return {
         node, folder, subtitle,
         label: this.labelOf(node),
         selected: !folder && this.isOpened(node.data),
         favorite: !!node.data?.favoritesUser,
         iconClass: this.repositoryTreeService.getCSSIcon(node.data, false) || ""
      };
   }

   private isOpened(entry: RepositoryEntry): boolean {
      const open = this.lastOpened;

      if(!open || !entry || open.type !== entry.type) {
         return false;
      }

      if(open.entry?.identifier && entry.entry?.identifier) {
         return open.entry.identifier === entry.entry.identifier;
      }

      return open.path === entry.path;
   }

   // Goes to the dashboard's folder when one was opened, otherwise to the last folder.
   private apply(): void {
      if(!this.state || !this.userReady) {
         return;
      }

      let ref: FolderRef | null;

      if(this.pendingReveal && this.lastOpened) {
         ref = this.refOfEntry(this.lastOpened);
      }
      else if(this.folderRef !== undefined) {
         ref = this.folderRef;
      }
      else {
         ref = this.readStored();
      }

      this.pendingReveal = false;

      if(this.resolved && this.sameRef(ref, this.refOfState())) {
         this.folderRef = ref;
         return;
      }

      this.goTo(ref);
   }

   private refOfEntry(entry: RepositoryEntry): FolderRef | null {
      let path = entry.path || "";

      if(!!entry.owner && !path.startsWith(Tool.MY_REPORTS)) {
         path = Tool.MY_REPORTS + "/" + path;
      }

      const index = path.lastIndexOf("/");
      return {
         path: index < 0 ? "" : path.substring(0, index),
         host: !!entry.entry && this.currOrgID != entry.entry.organization
      };
   }

   /** Where the state stands now; null at the top level. */
   private refOfState(): FolderRef | null {
      const state = this.state;

      if(!state || state.atTop) {
         return null;
      }

      const none = state.root.type === "None";
      const path = none && state.stack.length === 1 ? "" : state.current.data?.path ?? "";
      return {path, host: none && GuiTool.isHostGlobalNode(state.stack[0].data)};
   }

   private sameRef(a: FolderRef | null, b: FolderRef | null): boolean {
      if(!a || !b) {
         return !a && !b;
      }

      return a.path === b.path && a.host === b.host;
   }

   private get storageKey(): string {
      return FOLDER_STORAGE_KEY + "-" + this.userKey;
   }

   private readStored(): FolderRef | null {
      try {
         const stored = JSON.parse(LocalStorage.getItem(this.storageKey));
         return stored && typeof stored.path === "string" ?
            {path: stored.path, host: !!stored.host} : null;
      }
      catch(e) {
         return null;
      }
   }

   private remember(): void {
      this.folderRef = this.refOfState();
      LocalStorage.setItem(this.storageKey, JSON.stringify(this.folderRef));
   }

   private async goTo(ref: FolderRef | null): Promise<void> {
      const state = this.state;
      const token = ++this.navToken;
      this.folderRef = ref;
      this.pending++;

      try {
         const stack = await this.resolve(state.root, ref);

         if(token === this.navToken && state === this.state) {
            state.setStack(stack);
            this.pathExpanded = false;
            this.resolved = true;
            this.remember();
         }
      }
      finally {
         this.pending--;
         this.changeRef.markForCheck();
      }
   }

   // The folders from the root down to the one at the path; stops at the first one not found.
   private async resolve(root: TreeNodeModel, ref: FolderRef | null): Promise<TreeNodeModel[]> {
      const stack: TreeNodeModel[] = [];

      if(!ref) {
         return stack;
      }

      let node = root;

      if(root.type === "None") {
         const top = root.children?.find(child => ref.host ? GuiTool.isHostGlobalNode(child.data) :
            child.data?.path === "/");

         if(!top) {
            return stack;
         }

         stack.push(top);
         node = top;
      }

      const path = ref.path === "/" ? "" : ref.path;
      const segments = path ? path.split("/") : [];

      for(let i = 0; i < segments.length; i++) {
         const prefix = segments.slice(0, i + 1).join("/");
         await this.loadChildren(node, false);
         const child = node.children?.find(c => c.data?.path === prefix && this.isFolder(c));

         if(!child) {
            break;
         }

         stack.push(child);
         node = child;
      }

      await this.loadChildren(node, false);
      return stack;
   }

   private async load(node: TreeNodeModel, favorites: boolean): Promise<void> {
      this.pending++;

      try {
         await this.loadChildren(node, favorites);
      }
      finally {
         this.pending--;
         this.changeRef.markForCheck();
      }
   }

   private async loadChildren(node: TreeNodeModel, favorites: boolean): Promise<void> {
      if(!node || node.leaf || (node.children && node.children.length > 0) || !node.data) {
         return;
      }

      try {
         const data = await firstValueFrom(this.repositoryTreeService.getFolder(
            node.data.path, undefined, undefined, undefined, favorites,
            node.data.classType == "CompositeArchiveEntry", false, true, false, false, false,
            true, undefined, node.data.defaultOrgAsset));
         node.children = data?.children ?? [];
      }
      catch(e) {
         // the folder stays empty; the tree behaves the same way
      }
   }

   private rebuildFlat(): void {
      const token = ++this.flatToken;
      this.flatRows = [];

      if(!this.flatKind) {
         this.flatLoading = false;
         return;
      }

      if(!this.flatRoot) {
         // Favorites is still loading
         this.flatLoading = this.flatKind === "favorites";
         return;
      }

      this.flatLoading = true;

      this.collect(this.flatRoot, [], this.flatKind === "favorites", token).then(rows => {
         if(token === this.flatToken) {
            this.flatRows = rows;
            this.flatLoading = false;
            this.changeRef.markForCheck();
         }
      });
   }

   // Flattens a search or Favorites tree: the entries with the labels of the folders above them.
   // Search lists the dashboards; Favorites lists every favorite entry, folders too.
   private async collect(node: TreeNodeModel, labels: string[], favorites: boolean,
                         token: number): Promise<FolderRow[]>
   {
      const rows: FolderRow[] = [];

      for(const child of node.children ?? []) {
         if(token !== this.flatToken) {
            return rows;
         }

         const subtitle = labels.length ? labels.join(SEPARATOR) : this.rootLabel;

         if(!this.isFolder(child)) {
            rows.push(this.createRow(child, subtitle));
            continue;
         }

         if(favorites) {
            if(child.data?.favoritesUser) {
               rows.push(this.createRow(child, subtitle));
            }

            await this.loadChildren(child, true);
         }

         rows.push(...await this.collect(child, [...labels, this.labelOf(child)], favorites, token));
      }

      return rows;
   }
}
