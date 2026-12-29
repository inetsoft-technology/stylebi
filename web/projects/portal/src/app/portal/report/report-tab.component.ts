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
import { ChangeDetectorRef, Component, NgZone, OnDestroy, OnInit, ViewChild } from "@angular/core";
import { DomSanitizer } from "@angular/platform-browser";
import {
   ActivatedRoute, NavigationEnd, NavigationExtras, NavigationStart, Router, RouterOutlet
} from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subscription } from "rxjs";
import { withLatestFrom } from "rxjs/operators";
import { convertToKey } from "../../../../../em/src/app/settings/security/users/identity-id";
import {
   AiAssistantService,
   ContextType
} from "../../../../../shared/ai-assistant/ai-assistant.service";
import { RepositoryEntry } from "../../../../../shared/data/repository-entry";
import { RepositoryEntryType } from "../../../../../shared/data/repository-entry-type.enum";
import { AssetLoadingService } from "../../common/services/asset-loading.service";
import { OpenComposerService } from "../../common/services/open-composer.service";
import { ComponentTool } from "../../common/util/component-tool";
import { GuiTool } from "../../common/util/gui-tool";
import { LocalStorage } from "../../common/util/local-storage.util";
import { AssemblyAction } from "../../common/action/assembly-action";
import { CommandProcessor, ViewsheetClientService } from "../../common/viewsheet-client";
import { MessageCommand } from "../../common/viewsheet-client/message-command";
import { EditViewsheetEvent } from "../../composer/gui/vs/event/edit-viewsheet-event";
import { NotificationsComponent } from "../../widget/notifications/notifications.component";
import { RepositoryTreeService } from "../../widget/repository-tree/repository-tree.service";
import { TreeNodeModel } from "../../widget/tree/tree-node-model";
import { CurrentUser } from "../current-user";
import { CurrentRouteService } from "../services/current-route.service";
import { HideNavService } from "../services/hide-nav.service";
import { HistoryBarService } from "../services/history-bar.service";
import { PageTabService } from "../../viewer/services/page-tab.service";
import { DashboardTabStateService } from "../../common/viewsheet-client/dashboard-tab-state.service";
import { CollapseRepositoryTreeService } from "./desktop/collapse-repository-tree.service.component";
import { ReportTabModel } from "./report-tab-model";
import { RepositoryMobileViewComponent } from "./mobile/repository-mobile-view.component";
import { RepositoryDesktopViewComponent } from "./desktop/repository-desktop-view.component";
import { RepositoryListViewComponent } from "./list/repository-list-view.component";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { ActionsContextmenuComponent } from "../../widget/fixed-dropdown/actions-contextmenu.component";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { VSUtil } from "../../vsobjects/util/vs-util";
import {
   FolderRef, isRootFolder, RepositoryFolderService, rootFolderOf
} from "./folder/repository-folder.service";


const CURRENT_USER_URI: string = "../api/portal/get-current-user";
// the stored list, and the "Recent" list drawn from it
const MAX_RECENTLY_VIEWED: number = 10;
// the first entries of the same list, shown as tabs in the strip
const STRIP_RECENTLY_VIEWED: number = 5;
// the gap between the History button and its list
const HISTORY_LIST_GAP: number = 4;

@Component({
    templateUrl: "report-tab.component.html",
    styleUrls: ["../portal-tab.component.scss", "report-tab.component.scss"],
    providers: [ViewsheetClientService, RepositoryFolderService],
    imports: [EnterClickDirective, RepositoryListViewComponent, RouterOutlet, RepositoryDesktopViewComponent, RepositoryMobileViewComponent, NotificationsComponent]
})
export class ReportTabComponent extends CommandProcessor implements OnInit, OnDestroy {
   rootNode: TreeNodeModel;
   model: ReportTabModel;
   mobile: boolean;
   recentlyViewed: RepositoryEntry[];
   readonly STRIP_RECENTLY_VIEWED = STRIP_RECENTLY_VIEWED;
   currentUser: CurrentUser;
   selectedEntry: RepositoryEntry;
   wizardShown = false;
   currentRouteService: CurrentRouteService;
   treePaneCollapsed: boolean = false;
   openedEntrys: RepositoryEntry[] = [];
   @ViewChild("mobileView") mobileView: any;
   @ViewChild("notifications") notifications: NotificationsComponent;

   get childRouteShown(): boolean {
      return !!this.selectedEntry;
   }

   get viewType(): "list" | "desktop" | "mobile" {
      if(this.mobile && !this.model.showRepositoryAsList) {
         return "mobile";
      }
      else if(this.model.showRepositoryAsList) {
         return "list";
      }
      else {
         return "desktop";
      }
   }

   private subscriptions = new Subscription();
   // the subscriptions of init(), replaced on each navigation
   private initSubscriptions: Subscription;
   // how the current navigation was started, see init()
   private keepTree = false;
   private lastRepositoryUrl: string = null;
   // dashboards opened in this tab, by identifier, to mark one open again after Back
   private openedByIdentifier = new Map<string, RepositoryEntry>();

   constructor(private repositoryTreeService: RepositoryTreeService,
               private sanitationService: DomSanitizer,
               private route: ActivatedRoute,
               private router: Router,
               private http: HttpClient,
               private modal: NgbModal,
               private hideNavService: HideNavService,
               private changeRef: ChangeDetectorRef,
               private historyBarService: HistoryBarService,
               currentRouteService: CurrentRouteService,
               private viewsheetClient: ViewsheetClientService,
               zone: NgZone, private composerService: OpenComposerService,
               private collapseTreeService: CollapseRepositoryTreeService,
               private assetLoadingService: AssetLoadingService,
               private aiAssistantService: AiAssistantService,
               private pageTabService: PageTabService,
               private dashboardTabState?: DashboardTabStateService,
               private dropdownService?: FixedDropdownService,
               private folderService?: RepositoryFolderService)
   {
      super(viewsheetClient, zone, true);
      this.subscriptions.add(currentRouteService.repositoryUrl.pipe(
         withLatestFrom(currentRouteService.repositoryEntry)
      ).subscribe(
         ([url, entry]) => {
            this.wizardShown = !!url && url.startsWith("/wizard");
            this.selectedEntry = entry;

            if(this.mobileView) {
               this.mobileView.activePane = entry ? "Viewer" : "Repository";
            }

            // clicking on 'Repository' tab generates a null url. at this point the report/vs
            // is no longer displayed and should be closed
            if(url == null || url == "/close") {
               this.openedEntrys = [];
            }

            this.updateShownFolder(url, entry);
         }
      ));

      if(folderService) {
         this.subscriptions.add(folderService.openFolder.subscribe(
            (request) =>
               this.openFolder(request.folder, request.focusHeading, request.replaceUrl)));
         this.subscriptions.add(folderService.openWelcome.subscribe(
            () => this.openWelcomePage()));
         this.subscriptions.add(folderService.openEntry.subscribe(
            (entry) => this.showEntry(entry)));
         this.subscriptions.add(folderService.editEntry.subscribe(
            (entry) => this.editViewsheet(entry)));
      }

      // on mobile only the viewer pane shows; once its dashboard is closed, return to the
      // repository tree instead of leaving an empty workspace
      this.subscriptions.add(this.pageTabService.onViewerClosed.subscribe(() => {
         if(this.mobileView) {
            this.mobileView.activePane = "Repository";
         }
      }));

      // ngOnInit may not be called if component is reused
      this.subscriptions.add(router.events.subscribe(event => {
         if(event instanceof NavigationStart) {
            const state = this.router.getCurrentNavigation?.()?.extras?.state;
            this.keepTree = event.navigationTrigger === "popstate" || !!state?.keepRepositoryTree;
         }
         else if(event instanceof NavigationEnd) {
            this.init();
         }
      }));

      this.subscriptions.add(this.repositoryTreeService.onNotification.subscribe(data => {
         const type = data.type;
         const content = data.content;

         switch(type) {
            case "success":
               this.notifications.success(content);
               break;
            case "info":
               this.notifications.info(content);
               break;
            case "warning":
               this.notifications.warning(content);
               break;
            case "danger":
               this.notifications.danger(content);
               break;
            default:
               this.notifications.warning(content);
         }
      }));

      this.currentRouteService = currentRouteService;
      this.viewsheetClient.connect();
      this.aiAssistantService.setContextTypeFieldValue(ContextType.VIEWSHEET);
   }

   ngOnInit() {
      this.init();
   }

   private init() {
      this.mobile = GuiTool.isMobileDevice();
      this.initSubscriptions?.unsubscribe();
      this.initSubscriptions = new Subscription();
      this.subscriptions.add(this.initSubscriptions);

      this.initSubscriptions.add(this.currentRouteService.repositoryUrl.pipe(
         withLatestFrom(this.currentRouteService.repositoryEntry),
         withLatestFrom(this.currentRouteService.currentUrl)
      ).subscribe(
         ([[url, entry], currentUrl]) => {
            //if no entry is being opening, refresh the tree
            // in the folder view, going back to the root must leave the tree as it is; a click
            // on the Repository tab still reloads it
            if(!url && !entry && (!currentUrl || currentUrl.indexOf("hideWelcomePage=true") < 0) &&
               !(this.folderViewEnabled && this.keepTree && this.rootNode))
            {
               this.loadRootNode();
            }

            if(currentUrl && currentUrl.indexOf("collapseTree=true") >= 0) {
               this.treePaneCollapsed = true;
            }
         }
      ));

      this.initSubscriptions.add(this.route.data.subscribe(
         (data) => {
            this.model = data.reportTabModel;
            this.changeRef.detectChanges();

            // on a page load the folder's address arrives before the model that tells whether
            // there is a folder view, so it is read again
            if(!this.folderService?.shown.value && this.lastRepositoryUrl?.startsWith("/folder")) {
               this.updateShownFolder(this.lastRepositoryUrl, this.selectedEntry);
            }

            if(this.model.collapseTree) {
               this.treePaneCollapsed = true;
            }

            if(!this.rootNode) {
               this.loadRootNode();
            }
         }
      ));

      this.initSubscriptions.add(this.http.get<CurrentUser>(CURRENT_USER_URI).subscribe(
         (currentUser) => {
            this.currentUser = currentUser;
            this.recentlyViewed =
               JSON.parse(LocalStorage.getItem("portal_recently_viewed_" +
                  convertToKey(this.currentUser.name))) || [];
         }, (error) => {
            ComponentTool.showMessageDialog(this.modal, "_#(js:Error)",
                                   "_#(js:Connection failed)");
         }));
   }

   private loadRootNode(): void {
      this.repositoryTreeService.getRootFolder(undefined, undefined,
         undefined, undefined, undefined,undefined,
         undefined, undefined, true).subscribe(
         (rootNode) => {
            this.rootNode = rootNode;

            if(this.rootNode.type !== "None") {
               this.rootNode.expanded = true;
            }
            else {
               const rootNode = this.rootNode.children.find(node => node.data.path === "/");
               rootNode.expanded = true;
            }

            if(this.folderService) {
               this.folderService.treeRoot = this.rootNode;
            }
         });
   }

   /** The folder contents view is for the desktop tree view in the modern look. */
   private get folderViewEnabled(): boolean {
      return !!this.folderService && !!this.model && !this.model.showRepositoryAsList &&
         GuiTool.isVizShell() && !GuiTool.isMobileDevice();
   }

   /** Tells the tree which folder the workspace shows, and keeps the open dashboard in step. */
   private updateShownFolder(url: string, entry: RepositoryEntry): void {
      if(!this.folderService) {
         return;
      }

      this.lastRepositoryUrl = url;
      let folder: FolderRef = null;

      if(this.folderViewEnabled && url?.startsWith("/folder")) {
         const params = this.router.parseUrl("/portal/tab/report" + url).queryParams;
         const global = params["global"] === "true";
         folder = params["path"] ? {path: params["path"], global} : rootFolderOf(global);
         // no dashboard counts as open while a folder is shown
         this.openedEntrys = [];
      }
      else if(this.folderViewEnabled && entry?.type === RepositoryEntryType.VIEWSHEET &&
         this.openedEntrys.length === 0)
      {
         this.openedEntrys = [this.openedByIdentifier.get(entry.entry?.identifier) || entry];
      }

      // the same folder again (a change of another parameter) is not a new one
      const shown = this.folderService.shown.value;

      if(folder?.path !== shown?.path || folder?.global !== shown?.global) {
         this.folderService.shown.next(folder);
      }
   }

   private openWelcomePage(): void {
      if(!this.folderViewEnabled) {
         return;
      }

      this.router.navigate(["/portal/tab/report"], {
         queryParams: this.hideNavService.appendParameter({}),
         state: {keepRepositoryTree: true}
      }).then((navigated) => {
         if(navigated === false) {
            // the leave guard refused, the tree goes back to the open dashboard
            this.folderService.restoreHighlight.next(this.selectedEntry);
         }
      });
   }

   private openFolder(folder: FolderRef, focusHeading: boolean, replaceUrl?: boolean): void {
      // the root's address has no path; the welcome page is at the Repository tab's own address
      const root = isRootFolder(folder);
      const target = root ? rootFolderOf(folder.global) : folder;
      const queryParams = this.hideNavService.appendParameter({
         ...(root ? {} : {path: folder.path}),
         ...(folder.global ? {global: "true"} : {})
      });
      const shown = this.folderService.shown.value;
      this.folderService.focusHeading = focusHeading;

      // the folder already on screen is loaded again
      if(shown?.path === target.path && shown?.global === target.global) {
         this.folderService.focusHeading = false;
         this.folderService.reload.next();
      }

      this.router.navigate(["/portal/tab/report/folder"],
         {queryParams, state: {keepRepositoryTree: true}, ...(replaceUrl ? {replaceUrl} : {})}
      ).then((navigated) => {
         if(navigated === false) {
            // the leave guard refused, the tree goes back to the open dashboard
            this.folderService.focusHeading = false;
            this.folderService.restoreHighlight.next(this.selectedEntry);
         }
      });
   }

   ngOnDestroy(): void {
      this.subscriptions.unsubscribe();
   }

   getAssemblyName(): string {
      return null;
   }

   private processMessageCommand(command: MessageCommand): void {
      if(command.message && command.type == "INFO") {
         this.notifications.info(command.message);
      }
      else {
         this.processMessageCommand0(command, this.modal, this.viewsheetClient);
      }
   }

   // Bug #84830: the strip entries are Tab stops in the modern look
   get modern(): boolean {
      return GuiTool.isVizShell();
   }

   get historyBarEnabled(): boolean {
      return this.historyBarService.isHistoryBarEnabled;
   }

   deletedEntry(entry: RepositoryEntry) {
      if(this.isEntryOpened(entry)) {
         this.router.navigate(["/portal/tab/report"]);
      }
   }

   private isEntryOpened(entry: RepositoryEntry): boolean {
      if(this.openedEntrys.length > 0) {
         for(let oEntry of this.openedEntrys) {
            if(oEntry.path === entry.path) {
               return true;
            }
         }
      }

      return false;
   }

   showEntry(entry: RepositoryEntry) {
      if(!entry) {
         return;
      }

      if(entry.type === RepositoryEntryType.FOLDER) {
         if(this.folderViewEnabled) {
            this.openFolder(
               {path: entry.path, global: !!entry.defaultOrgAsset}, false);
         }
      }
      else {
         this.addRecentlyViewed(entry);
         this.openedEntrys = [entry];

         if(entry.entry?.identifier) {
            this.openedByIdentifier.set(entry.entry.identifier, entry);
         }

         let navigationExtras: NavigationExtras = {};
         let url = "/portal/tab/report/";
         let reloading = false;

         if(entry.type === RepositoryEntryType.VIEWSHEET) {
            url += `vs/view/${entry.entry.identifier}`;
            reloading = !!this.selectedEntry &&
               this.selectedEntry.type === RepositoryEntryType.VIEWSHEET &&
               this.selectedEntry.entry.identifier === entry.entry.identifier;
         }

         navigationExtras.queryParams = this.hideNavService.appendParameter(navigationExtras.queryParams);

         if(reloading) {
            if((entry.type === RepositoryEntryType.VIEWSHEET &&
               this.assetLoadingService.isLoading(entry.entry?.identifier)))
            {
               ComponentTool.showConfirmDialog(this.modal, "_#(js:Confirm)",
                  "_#(js:repository.tree.confirmReloadEntry)")
                  .then((buttonClicked) => {
                     if(buttonClicked === "ok") {
                        this.reloadUrl(url, navigationExtras);
                     }
                  });
            }
            else {
               this.reloadUrl(url, navigationExtras);
            }
         }
         else {
            this.router.navigate([url], navigationExtras);
         }
      }
   }

   private reloadUrl(url: string, navigationExtras: NavigationExtras) {
      // the entry being reloaded is the one currently shown
      const identifier = this.selectedEntry?.entry?.identifier;

      const tempExtras: NavigationExtras = {
         queryParams: {
            hideWelcomePage: "true"
         },
         skipLocationChange: true
      };
      this.router.navigate(["/portal/tab/report"], tempExtras)
         .then((navigated) => {
            // only navigate if passed guard
            if(navigated) {
               // an explicit reload of the open entry must not bring back its kept runtime
               if(identifier) {
                  this.dashboardTabState?.release(identifier);
               }
               this.router.navigate([url], navigationExtras);
            }
         });
   }

   /**
    * True for the history band item that is the open dashboard or report.
    */
   isOpenEntry(entry: RepositoryEntry): boolean {
      const open = this.selectedEntry;

      if(!open || !entry) {
         return false;
      }

      if(open.type === RepositoryEntryType.VIEWSHEET &&
         entry.type === RepositoryEntryType.VIEWSHEET)
      {
         return !!open.entry && open.entry.identifier === entry.entry?.identifier;
      }

      return open.type === entry.type && open.path === entry.path;
   }

   addRecentlyViewed(entry: RepositoryEntry): void {
      for(let i = 0; i < this.recentlyViewed.length; i++) {
         if(entry.path === this.recentlyViewed[i].path) {
            this.recentlyViewed.splice(i, 1);
            break;
         }
      }

      this.recentlyViewed.unshift(entry);

      if(this.recentlyViewed.length > MAX_RECENTLY_VIEWED) {
         this.recentlyViewed.splice(MAX_RECENTLY_VIEWED,
            this.recentlyViewed.length - MAX_RECENTLY_VIEWED);
      }

      LocalStorage.setItem("portal_recently_viewed_" + convertToKey(this.currentUser.name),
         JSON.stringify(this.recentlyViewed));
   }

   /**
    * Opens the "Recent" list under the History button: up to 10 dashboards, newest first. Opened by
    * a key press or an assistive technology (a click with no pointer, detail 0) the list is a menu
    * the keyboard can operate; opened with the mouse it is a plain menu, as other viewer menus are.
    */
   openHistory(event: MouseEvent): void {
      const target = <Element> (event.currentTarget || event.target);
      const button = target instanceof HTMLElement ? target.closest("button") : null;

      if(!button || !this.recentlyViewed || this.recentlyViewed.length === 0) {
         return;
      }

      const group = new AssemblyActionGroup(this.recentlyViewed.map(
         (entry, i) => this.createHistoryAction(entry, i)));
      group.heading = "_#(js:Recent)";

      const rect = button.getBoundingClientRect();
      const dropdownRef = this.dropdownService.open(ActionsContextmenuComponent, {
         position: {x: rect.left, y: rect.bottom + HISTORY_LIST_GAP},
         contextmenu: true
      });
      const contextmenu: ActionsContextmenuComponent = dropdownRef.componentInstance;
      contextmenu.sourceEvent = event;
      VSUtil.operateMenuFromKeyboard(dropdownRef, contextmenu, button, event.detail === 0);
      contextmenu.actions = [group];
   }

   private createHistoryAction(entry: RepositoryEntry, index: number): AssemblyAction {
      return {
         id: () => "recent-" + index,
         // the menu draws the label as HTML (sanitized, not escaped): a name is text
         label: () => ReportTabComponent.escapeHtml(entry.alias || entry.label),
         icon: () => "",
         visible: () => true,
         enabled: () => true,
         classes: () => "history-menu__item" + (this.isOpenEntry(entry) ? " is-current" : ""),
         ariaCurrent: () => this.isOpenEntry(entry) ? "page" : "",
         itemTitle: () => entry.path,
         action: () => this.showEntry(entry)
      };
   }

   private static escapeHtml(text: string): string {
      return String(text ?? "").replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
         .replace(/"/g, "&quot;").replace(/'/g, "&#39;");
   }

   editViewsheet(entry: RepositoryEntry): void {
      this.composerService.composerOpen.subscribe(open => {
         if(open) {
            let event = new EditViewsheetEvent(entry.entry.identifier);
            this.viewsheetClient.sendEvent("/events/composer/editViewsheet", event);
         }
         else {
            const params = new HttpParams().set("vsId", entry.entry.identifier);
            GuiTool.openBrowserTab("composer", params);
         }
      });
   }

   collapseTree(collapsed: boolean) {
      this.treePaneCollapsed = collapsed;
      this.collapseTreeService.collapseTree(this.treePaneCollapsed);
   }
}
