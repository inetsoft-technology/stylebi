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
import {AfterViewInit, Component, NgZone, OnDestroy, OnInit, ViewChild} from "@angular/core";
import { ActivatedRoute, ParamMap, ResolveStart, Router, RouterLink } from "@angular/router";
import { NgbModal, NgbPopover, NgbTypeahead, NgbDropdown, NgbDropdownToggle, NgbDropdownMenu } from "@ng-bootstrap/ng-bootstrap";
import {Observable, Subscription} from "rxjs";
import {finalize, map, shareReplay} from "rxjs/operators";
import {AssetType} from "../../../../../../shared/data/asset-type";
import { DateTypeFormatter } from "../../../../../../shared/util/date-type-formatter";
import {FormValidators} from "../../../../../../shared/util/form-validators";
import {SortOptions} from "../../../../../../shared/util/sort/sort-options";
import {SortTypes} from "../../../../../../shared/util/sort/sort-types";
import {Tool} from "../../../../../../shared/util/tool";
import {AssetConstants} from "../../../common/data/asset-constants";
import {RepositoryClientService} from "../../../common/repository-client/repository-client.service";
import {OpenComposerService} from "../../../common/services/open-composer.service";
import {ComponentTool} from "../../../common/util/component-tool";
import {GuiTool} from "../../../common/util/gui-tool";
import {CommandProcessor, ViewsheetClientService} from "../../../common/viewsheet-client";
import {MessageCommand} from "../../../common/viewsheet-client/message-command";
import {WSObjectType} from "../../../composer/dialog/ws/new-worksheet-dialog.component";
import {CreateQueryEventCommand} from "../../../composer/gui/vs/event/create-query-event-command";
import {SetComposedDashboardCommand} from "../../../vsobjects/command/set-composed-dashboard-command";
import {InputNameDialog} from "../../../widget/dialog/input-name-dialog/input-name-dialog.component";
import {ExpandStringDirective} from "../../../widget/expand-string/expand-string.directive";
import {AddFolderRequest} from "../commands/add-folder-request";
import {CheckDuplicateRequest} from "../commands/check-duplicate-request";
import {CheckDuplicateResponse} from "../commands/check-duplicate-response";
import {CheckMoveDuplicateRequest} from "../commands/check-move-duplicate-request";
import {SearchCommand} from "../commands/search-command";
import {AddFolderConfig} from "../data-folder-browser/data-folder-browser.component";
import {PortalDataType} from "../data-navigation-tree/portal-data-type";
import {DataNotificationsComponent} from "../data-notifications.component";
import {DataSourceConnectionStatusRequest} from "../model/data-source-connection-status-request";
import {DataSourceInfo} from "../model/data-source-info";
import {DataSourceStatus} from "../model/data-source-status";
import {SearchDataSourceResultsModel} from "../model/search-data-source-results-model";
import {DataSourceBrowserModel} from "./data-source-browser-model";
import {DatasourceBrowserService} from "./datasource-browser.service";
import {DragService} from "../../../widget/services/drag.service";
import {DomService} from "../../../widget/dom-service/dom.service";
import {AssetEntry} from "../../../../../../shared/data/asset-entry";
import {SelectedDataSourcesRequest} from "../commands/selected-datasources-request";
import {AssetUtil} from "../../../binding/util/asset-util";
import {MultiObjectSelectList} from "../../../common/util/multi-object-select-list";
import { FormsModule } from "@angular/forms";
import { NgClass } from "@angular/common";

const CREATE_QUERY_URI = "/events/composer/ws/query/create";
const DATASOURCES_URI: string = "../api/data/datasources";
const DATASOURCE_CHECK_DEPENDENCIES: string = "../api/data/datasources/checkOuterDependencies";
const DATASOURCE_BROWSER_URI: string = "../api/data/datasources/browser";
const DATASOURCE_FOLDER_ADD = "../api/data/datasources/browser/folder/add";
const DATASOURCE_FOLDER_CHECKDUPLICATE = "../api/data/datasources/browser/folder/checkDuplicate";
const DATASOURCE_FOLDER_CHECK_DEPENDENCIES = "../api/data/datasources/browser/folder/checkOuterDependencies";
const DATASOURCE_FOLDER_URI = "../api/data/datasources/browser/folder";
const DATASOURCE_MOVE_URI = "../api/data/datasources/move";
const DATASOURCE_SEARCH_URI: string = "../api/data/search/dataSources";
const DATASOURCES_LIST_URI: string = "../api/data/dataSources/list";
const DATASOURCE_STATUSES_URI  = DATASOURCES_URI + "/statuses";

@Component({
    selector: "p-datasource-browser",
    templateUrl: "data-datasource-browser.component.html",
    styleUrls: ["data-datasource-browser.component.scss"],
    providers: [ViewsheetClientService],
    imports: [FormsModule, NgbTypeahead, NgClass, NgbDropdown, NgbDropdownToggle, NgbDropdownMenu, RouterLink, DataNotificationsComponent]
})
export class DataDatasourceBrowserComponent extends CommandProcessor implements AfterViewInit, OnInit, OnDestroy {
   @ViewChild("dataNotifications") dataNotifications: DataNotificationsComponent;
   @ViewChild("newQueryPopover", {read: NgbPopover}) newQueryPopover: NgbPopover;
   datasources: DataSourceInfo[] = [];
   sortOptions: SortOptions = new SortOptions(["name"], SortTypes.ASCENDING);
   SortTypes = SortTypes;
   newDatasourceEnabled = false;
   newVpmEnabled = false;
   currentFolderPathString: string = "";
   currentFolderScope: string = "";
   currentFolderChain: DataSourceInfo[] = [];
   currentFolderDetails: DataSourceInfo | null = null;
   private currentFolderDetails$: Observable<DataSourceInfo> | null = null;
   currentFolderIsRoot: boolean = true;
   currentSearchQuery: string = "";
   folders: DataSourceInfo[] = [];
   physicalTablePermission: boolean;
   searchView: boolean = false;
   selectedItems: DataSourceInfo[] = [];
   selectedFile: DataSourceInfo = null;
   selectionOn: boolean = false;
   isdisableAction: boolean = true;
   updatingStatus = false;
   private composedDashboard = false;
   private requests = new Subscription();
   // identifies the latest list request, responses to earlier ones are ignored
   private listRequestId = 0;
   // the folder of the latest list request, currentFolderPathString follows when it is answered
   private requestedPath: string = "";
   private attemptingConnectionStatus: string = "_#(js:data.datasources.attemptingToConnectToDataSource)";
   private failedConnectionStatus: string = "_#(js:data.datasources.problemRetrievingDataSourceStatus)";
   private subscriptions: Subscription = new Subscription();
   private multiObjectSelectList: MultiObjectSelectList<DataSourceInfo>;

   constructor(private httpClient: HttpClient,
               private modalService: NgbModal,
               public viewsheetClient: ViewsheetClientService,
               private datasourceService: DatasourceBrowserService,
               private route: ActivatedRoute,
               private router: Router,
               private zone: NgZone,
               private openComposerService: OpenComposerService,
               private repositoryClient: RepositoryClientService,
               private dragService: DragService,
               private domService: DomService)
   {
      super(viewsheetClient, zone, true);
      this.multiObjectSelectList = new MultiObjectSelectList<DataSourceInfo>();
   }
   get addFolderConfig(): AddFolderConfig {
      return {
         addFolderSuccess: "_#(js:data.datasets.addFolderSuccess)",
         addFolderError: "_#(js:data.datasets.addFolderError)",
         newfolder: "_#(js:New Folder)",
         folderName: "_#(js:Folder Name)",
         folderNameRequired: "_#(js:data.datasets.folderNameRequired)",
         folderNameInvalid: "_#(js:data.datasets.folderNameInvalid)",
         duplicateFolderName: "_#(js:data.datasets.duplicateFolderName)",
         isDefaultCubesName: ExpandStringDirective.expandString(
            "_#(js:common.cube.defaulecubesname)", ["Cubes"]),
      };
   }
   /**
    * Get tooltip string for the toggle selection button.
    * @returns {string} the tooltip string
    */
   get toggleSelectTooltip(): string {

      if(this.selectionOn) {
         return "_#(js:data.datasets.selectOff)";
      }
      else {
         return "_#(js:data.datasets.selectOn)";
      }
   }

   /**
    * Get the assets to display in the folder browser view.
    * @returns {WorksheetBrowserInfo[]}  the assets to display
    */
   get viewAssets(): DataSourceInfo[] {

      return this.folders.concat(this.datasources);
   }

   get moveDisable(): boolean {
      return !this.selectedItems || this.selectedItems.length === 0 || this.isdisableAction
         || !this.isSelectionDeletable() || !this.isSelectionEditable();
   }

   get currentFolderInfo(): DataSourceInfo | null {
      return this.currentFolderDetails || (this.currentFolderChain?.length ?
         this.currentFolderChain[this.currentFolderChain.length - 1] : null);
   }

   get currentFolderActionsVisible(): boolean {
      return !this.currentFolderIsRoot && (!!this.currentFolderPathString || !!this.currentFolderChain?.length);
   }

   get currentFolderRenameDisabled(): boolean {
      return !this.currentFolderInfo || !(this.currentFolderInfo.editable && this.currentFolderInfo.deletable);
   }

   get currentFolderMoveDisabled(): boolean {
      return this.currentFolderRenameDisabled;
   }

   get currentFolderDeleteDisabled(): boolean {
      return !this.currentFolderInfo?.deletable;
   }

   ngOnInit(): void {
      this.subscriptions = this.route.queryParamMap
          .subscribe((params: ParamMap) => {
             this.searchView = params.has("query");

             if(this.searchView) {
                this.currentSearchQuery = params.get("query");
             }

             let path: string = params.get("path");
             path = !path || path === "/" ? "" : path;
             this.currentFolderScope = params.get("scope");
             this.refreshAllData(path);

             if(this.currentFolderPathString != path) {
                this.selectedItems = [];
             }
          });

      this.repositoryClient.connect();
      this.viewsheetClient.connect();
      this.subscriptions.add(this.repositoryClient.dataChanged
         .subscribe(() => this.refreshAllData(this.requestedPath)));
      this.subscriptions.add(this.datasourceService.getPhysicalTablePermission()
         .subscribe(hasPermison => this.physicalTablePermission = hasPermison));

      this.subscriptions.add(this.router.events.subscribe(e => {
         if(e instanceof ResolveStart) {
            this.requests.unsubscribe();
            this.requests = new Subscription();
         }
      }));
   }

   ngAfterViewInit(): void {
      if(this.newQueryPopover) {
        this.newQueryPopover.open();
      }
   }

   ngOnDestroy(): void {
      this.subscriptions.unsubscribe();
      this.requests.unsubscribe();
   }

   clickItem(datasource: DataSourceInfo): void {
      if(this.isDataSourceFolder(datasource)) {

         if(datasource.type.name === AssetType.DATA_SOURCE_FOLDER) {
            this.selectedItems = [];
         }

         this.datasourceService.changeFolder(datasource.path);
         this.refreshAllData(datasource.path);
      }
   }

   processSetComposedDashboardCommand(command: SetComposedDashboardCommand): void {
      this.composedDashboard = true;
   }

   private disableAction(): void {
      this.httpClient.get<DataSourceInfo[]>(DATASOURCES_LIST_URI).subscribe(model => {
         for (let i = 0; i < model.length; i++) {
            if(this.isDataSourceFolder(model[i])) {
               this.isdisableAction = false;
            }
         }
      });

      this.isdisableAction = true;
   }

   /**
    * Refresh datasource types and datasources.
    * Send request to refresh list of data sources and the data source types available.
    */
   private refreshAllData(path: string): void {
      const requestId = ++this.listRequestId;
      this.requestedPath = path;
      this.updateDataSources(path, requestId);

      if(this.searchView) {
         this.refreshSearchBrowser(path, this.currentSearchQuery, requestId);
      }
   }

   private updateDataSources(path: string, requestId: number) {
      this.httpClient.get<DataSourceBrowserModel>(DATASOURCE_BROWSER_URI, {
         params: !!path ? new HttpParams().set("path", path) : null
      })
         .subscribe(model => {
            if(requestId !== this.listRequestId) {
               return;
            }

            const normalizedPath = this.normalizeFolderPath(path);
            this.newDatasourceEnabled = model.newDatasourceEnabled;
            this.newVpmEnabled = model.newVpmEnabled;
            this.currentFolderChain = model.currentFolder || [];
            this.currentFolderIsRoot = !!model.root;
            this.currentFolderPathString = normalizedPath;
            this.loadCurrentFolderDetails();

            // in the search view the list is filled by the search response
            if(this.searchView) {
               return;
            }

            this.datasources = this.sortDataSources(model.dataSourceList, this.sortOptions);
            this.multiObjectSelectList.setObjectsKeepSelection(this.datasources);
            this.updateSelectedItems(this.datasources);
            this.fetchDataSourceStatuses(this.datasources, false);
         });
   }

   public loadDataSourceStatus() {
      // in selection mode, load only the selected data sources
      this.fetchDataSourceStatuses(
         this.selectionOn ? this.selectedItems : this.datasources, true);
   }

   private fetchDataSourceStatuses(datasources: DataSourceInfo[], updateStatus: boolean): void {
      const dsCopy = datasources.filter(ds => !this.isDataSourceFolder(ds));

      if(dsCopy.length == 0) {
         return;
      }

      if(updateStatus) {
         // don't allow multiple requests to update the status at the same time
         if(this.updatingStatus) {
            return;
         }

         dsCopy.forEach(ds => ds.statusMessage = this.attemptingConnectionStatus);
         this.updatingStatus = true;
      }

      const names = dsCopy.map(ds => ds.path);
      const request = <DataSourceConnectionStatusRequest>{
         paths: names,
         updateStatus: updateStatus,
         timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone
      };

      const sub = this.httpClient.post<DataSourceStatus[]>(DATASOURCE_STATUSES_URI, request)
         .pipe(finalize(() => {
            if(updateStatus) {
               this.updatingStatus = false;
            }

            this.requests.remove(sub);
         }))
         .subscribe(statuses => {
            for(let i = 0; i < dsCopy.length; i++) {
               if(!!statuses[i]) {
                  dsCopy[i].statusMessage = statuses[i].message;
                  dsCopy[i].connected = statuses[i].connected;
               }
            }
         }, () => {
            dsCopy.forEach(ds => {
               ds.statusMessage = this.failedConnectionStatus;
               ds.connected = false;
            });
         });

      this.requests.add(sub);
   }

   /**
    * Send request to refresh a data source and its status.
    * @param datasource the data source to refresh
    */
   refreshDataSource(datasource: DataSourceInfo): void {
      this.httpClient.get(DATASOURCES_URI + "/refresh/"
            + Tool.encodeURIComponentExceptSlash(datasource.path))
         .subscribe(
            () => this.dataNotifications.notifications.success(
               "_#(js:data.datasources.refreshSuccess)"),
            () => this.dataNotifications.notifications.danger(
               "_#(js:data.datasources.refreshError)")
         );

      if(!this.isDataSourceFolder(datasource)) {
         this.fetchDataSourceStatuses([datasource], true);
      }
   }

   /**
    * Refresh contents of folder search browser with the given path.
    * @param path    the folder path to get browser content from
    * @param query   the query to search for
    * @param requestId  the id of the list request
    */
   private refreshSearchBrowser(path: string, query: string, requestId: number) {
      this.httpClient.post(DATASOURCE_SEARCH_URI,
         new SearchCommand(query, path || "/", +this.currentFolderScope))
         .subscribe((data: SearchDataSourceResultsModel) => {
               if(requestId !== this.listRequestId) {
                  return;
               }

               this.datasources = data.dataSourceInfos;
               this.multiObjectSelectList.setObjectsKeepSelection(this.datasources);
               this.updateSelectedItems(this.datasources);
               this.sortOptions = new SortOptions([], SortTypes.ASCENDING);
               this.fetchDataSourceStatuses(this.datasources, false);
            },
            () => {
               if(requestId !== this.listRequestId) {
                  return;
               }

               this.datasources = [];
               this.selectedItems = [];
               this.multiObjectSelectList.setObjectsKeepSelection(this.datasources);
               this.dataNotifications.notifications.danger("_#(js:data.datasets.searchError)");
            });
   }

   getParentPath(path: string): any {
      let arr: string[] = path.split("/");
      return arr.length == 1 ? "/" : arr[arr.length - 2];
   }

   getParentRouterLinkParams(path: string): any {
      const idx = path.lastIndexOf("/");
      const parentPath = idx < 0 ? "/" : path.substring(0, idx);
      return {path: parentPath, scope: 0};
   }

   private normalizeFolderPath(path: string): string {
      return !path || path === "/" ? "" : path;
   }

   private loadCurrentFolderDetails(): void {
      if(this.currentFolderIsRoot || !this.currentFolderPathString) {
         this.currentFolderDetails = null;
         this.currentFolderDetails$ = null;
         return;
      }

      const request$ = this.httpClient.get<DataSourceInfo>(
         DATASOURCE_FOLDER_URI + "/" + Tool.encodeURIComponentExceptSlash(this.currentFolderPathString)
      ).pipe(shareReplay(1));

      this.currentFolderDetails$ = request$;

      request$.subscribe({
         next: (folder) => {
            this.currentFolderDetails = folder;
            this.currentFolderDetails$ = null;
         },
         error: () => {
            this.currentFolderDetails = null;
            this.currentFolderDetails$ = null;
         }
      });
   }

   private withCurrentFolderDetails(action: (folder: DataSourceInfo) => void): void {
      if(this.currentFolderDetails) {
         action(this.currentFolderDetails);
         return;
      }

      // Join an in-flight load rather than issuing a duplicate GET.
      const inflight$ = this.currentFolderDetails$;

      if(inflight$) {
         const fallbackFolder = this.currentFolderInfo;
         inflight$.subscribe({
            next: (folder) => action(folder),
            error: () => {
               if(fallbackFolder) {
                  action(fallbackFolder);
               }
            }
         });
         return;
      }

      const fallbackFolder = this.currentFolderInfo;

      if(this.currentFolderPathString) {
         this.httpClient.get<DataSourceInfo>(
            DATASOURCE_FOLDER_URI + "/" + Tool.encodeURIComponentExceptSlash(this.currentFolderPathString)
         ).subscribe({
            next: (folder) => {
               this.currentFolderDetails = folder;
               action(folder);
            },
            error: () => {
               if(fallbackFolder) {
                  action(fallbackFolder);
               }
            }
         });
      }
      else if(fallbackFolder) {
         action(fallbackFolder);
      }
      // else: no path and no fallback — silent no-op. Callers are gated by
      // currentFolder*Disabled getters, so this branch is unreachable in normal use.
   }

   /**
    * Update current sort options and sort view.
    * @param key  the key to sort on
    */
   updateSortOptions(key: string): void {
      if(this.sortOptions.keys.includes(key)) {
         if(this.sortOptions.type === SortTypes.ASCENDING) {
            this.sortOptions.type = SortTypes.DESCENDING;
         }
         else {
            this.sortOptions.type = SortTypes.ASCENDING;
         }
      }
      else {
         this.sortOptions.keys = [key];
         this.sortOptions.type = SortTypes.ASCENDING;
      }

      this.datasources = this.sortDataSources(this.datasources, this.sortOptions);
      this.multiObjectSelectList.setObjectsKeepSelection(this.datasources);
   }

   private sortDataSources(datasources: DataSourceInfo[],
                           sortOptions: SortOptions): DataSourceInfo[]
   {
      const folders = Tool.sortObjects(
         datasources.filter(d => d.type.name == "DATA_SOURCE_FOLDER"), sortOptions);
      const datasets = Tool.sortObjects(
         datasources.filter(d => d.type.name != "DATA_SOURCE_FOLDER"), sortOptions);
      return folders.concat(datasets);
   }

   // end user-managed drivers is dangerous, disabling for now until we figure
   // out a safe way to do this
   // /**
   //  * Navigate to the manage drivers page.
   //  */
   // manageDrivers(): void {
   //    this.router.navigate(["/portal/tab/data/drivers"]);
   // }

   showListings(): void {
      let queryParams = {
         path: this.currentFolderPathString,
         scope: this.currentFolderScope,
      };

      this.router.navigate(["listing", this.currentFolderPathString],
          {relativeTo: this.route, queryParams: queryParams});
   }

   /**
    * Get the icon to show for the data source status.
    * @param datasource the data source to get the icon for
    * @returns {string} string containing css class for icon
    */
   getDatasourceStatusIcon(datasource: DataSourceInfo): string {
      if(datasource.statusMessage === this.attemptingConnectionStatus) {
         return "help-question-mark-icon text-warning";
      }
      else if(this.isDataSourceFolder(datasource) || !datasource.statusMessage) {
         return "";
      }
      else if(!datasource.connected) {
         return "alert-circle-icon text-danger";
      }
      else {
         return "submit-icon text-success";
      }
   }

   isDataSourceFolder(datasource: DataSourceInfo): boolean {
      return !!datasource && !!datasource.type
         && datasource.type.name === PortalDataType.DATA_SOURCE_FOLDER;
   }

   isDataSource(datasource: DataSourceInfo): boolean {
      return !!datasource && !!datasource.type
         && (datasource.type.name === PortalDataType.DATABASE ||
            datasource.type.name === PortalDataType.DATA_SOURCE ||
            datasource.type.name === PortalDataType.XMLA_SOURCE);
   }

   /**
    * Clear current search.
    */
   clearSearch(): void {
      const extras = {
         queryParams: !this.currentFolderPathString ? { scope: this.currentFolderScope } :
            { path: this.currentFolderPathString, scope: this.currentFolderScope },
         relativeTo: this.route.parent
      };
      this.router.navigate(["datasources"], extras);
   }

   /**
    * add folder
    */
   addFolder(): void {
      if(!this.newDatasourceEnabled) {
         return;
      }

      const config = this.addFolderConfig;

      const dialog = ComponentTool.showDialog(this.modalService, InputNameDialog,
         (result: string) => {
            const request = new AddFolderRequest(result.trim(), this.currentFolderPathString, null);
            this.httpClient.post(DATASOURCE_FOLDER_ADD, request)
               .subscribe(
                  () => {
                     this.dataNotifications.notifications.success(config.addFolderSuccess);
                     this.refreshAllData(this.requestedPath);
                     this.datasourceService.refreshTree();
                  },
                  () => this.dataNotifications.notifications.danger(config.addFolderError));
         });

      dialog.title = config.newfolder;
      dialog.label = config.folderName;
      dialog.helpLinkKey = "DataSourceNewFolder";
      dialog.validators = [
         FormValidators.required,
         FormValidators.isValidDataSourceFolderName
      ];
      dialog.validatorMessages = [
         {validatorName: "required", message: config.folderNameRequired},
         {validatorName: "containsSpecialCharsForName", message: config.folderNameInvalid},
         {validatorName: "isDefaultCubesName", message: config.isDefaultCubesName}
      ];
      dialog.hasDuplicateCheck = (value: string) =>
         this.httpClient
            .post<CheckDuplicateResponse>(DATASOURCE_FOLDER_CHECKDUPLICATE,
               <CheckDuplicateRequest> {
                  path: this.currentFolderPathString,
                  newName: value,
                  type: AssetType.DATA_SOURCE_FOLDER,
                  scope: null})
            .pipe(map(response => response.duplicate));
   }

   /**
    * rename folder
    * @param datasource folder.
    */
   renameFolder(datasource: DataSourceInfo): void {
      this.datasourceService.renameDataSourceFolder(datasource, this.currentFolderPathString,
         () => {
            this.refreshAllData(this.requestedPath);
            this.datasourceService.refreshTree();
         });
   }

   renameCurrentFolder(): void {
      if(this.currentFolderRenameDisabled) {
         return;
      }

      this.withCurrentFolderDetails((folder) => this.renameFolder(folder));
   }

   moveDataSource(datasource: DataSourceInfo): void {
      if(!(datasource.editable && datasource.deletable)) {
         return;
      }

      this.datasourceService.moveDataSource(datasource, this.currentFolderPathString,
         () => {
            this.refreshAllData(this.requestedPath);
            this.datasourceService.refreshTree();
         },
         (error) => {
            this.dataNotifications.notifications.danger(error.error.message);
         });
   }

   moveCurrentFolder(): void {
      if(this.currentFolderMoveDisabled) {
         return;
      }

      this.withCurrentFolderDetails((folder) => this.moveDataSource(folder));
   }

   moveSelected(): void {
      for(let i = 0; i < this.selectedItems.length; i++) {
         let ds = this.selectedItems[i];

         if(!(ds.editable && ds.deletable)) {
            return;
         }
      }

      this.datasourceService.moveSelected(this.selectedItems, this.currentFolderPathString, () => {
            this.refreshAllData(this.requestedPath);
            this.datasourceService.refreshTree();
            this.selectedItems = [];
         },
         (error) => {
            this.dataNotifications.notifications.danger(error.error.message);
         });
   }

   /**
    * Get the icon to show for the data source.
    * @param datasource the data source to get the icon for
    * @returns {string} string containing css class for icon
    */
   getDatasourceIcon(datasource: DataSourceInfo): string {
      if(datasource.type.name === "DATABASE") {
         return "database-icon";
      }
      else if(datasource.type.name === "Text and Excel Files") {
         return "TXT-icon";
      }
      else if(datasource.type.name === PortalDataType.XMLA_SOURCE) {
         return "cube-icon";
      }
      else if(this.isDataSourceFolder(datasource)) {
         return "folder-icon";
      }
      else {
         return "tabular-data-icon";
      }
   }

   /**
    * Navigate to the edit data source page for the selected data source.
    * @param datasource the data source to edit
    */
   editDataSource(datasource: DataSourceInfo): void {
      if(!datasource || !datasource.editable) {
         return;
      }

      const queryParams: any = {
         path: this.currentFolderPathString,
         scope: AssetConstants.QUERY_SCOPE
      };

      if(datasource.type.name === PortalDataType.DATABASE) {
         this.router.navigate(["database", Tool.byteEncode(datasource.path)],
            { relativeTo: this.route, queryParams: queryParams });
      }
      else {
         if(datasource.type.name == PortalDataType.XMLA_SOURCE) {
            this.router.navigate(["datasource/xmla/edit", Tool.byteEncode(datasource.path)],
               { relativeTo: this.route, queryParams });
         }
         else {
            this.router.navigate(["datasource", Tool.byteEncode(datasource.path)],
               { relativeTo: this.route, queryParams });
         }
      }
   }

   /**
    * delete a datasource or folder
    * @param datasource datasource or folder
    * @param index
    */
   deleteItem(datasource: DataSourceInfo, index: number): void {
      if(!datasource.deletable) {
         return;
      }

      if(this.isDataSourceFolder(datasource)) {
         this.datasourceService.deleteDataSourceFolder(datasource,
            (type: string, message: string) => this.handleResponse(type, message));
      }
      else {
         this.datasourceService.deleteDataSourceByInfo(datasource,
             (type: string, message: string) => this.handleResponseDatasource(type, message, index));
      }
   }

   deleteCurrentFolder(): void {
      if(this.currentFolderDeleteDisabled) {
         return;
      }

      this.withCurrentFolderDetails((folder) =>
         this.datasourceService.deleteDataSourceFolder(folder,
            (type: string, message: string) => this.handleResponse(type, message)));
   }

   handleResponse(type: string, message: string): void {
      if(type == "success") {
         // refresh current folder data
         this.refreshAllData(this.requestedPath);
         this.datasourceService.refreshTree();
         this.dataNotifications.notifications.success(message);
      }
      else if(type == "danger") {
         this.dataNotifications.notifications.danger(message);
      }
   }

   handleResponseDatasource(type: string, message: string, index: number): void{
      if(type == "success") {
         // refresh current folder data
         this.datasources.splice(index, 1);
         this.datasourceService.refreshTree();
         this.dataNotifications.notifications.success(message);
      }
      else if(type == "danger") {
         this.dataNotifications.notifications.danger(message);
      }
   }

   /**
    * Create Query.
    */
   createQuery(datasource: DataSourceInfo): void {
      if(!datasource.queryCreatable) {
         return;
      }

      const baseDataSource: string = datasource.path;
      const baseDataSourceType: number = this.getDataSourceObjectType(datasource);

      if(this.composedDashboard) {
         this.openComposer(baseDataSource, baseDataSourceType, true);
      }
      else {
         this.openComposerService.composerOpen.subscribe(open => {
            if(open) {
               let event = new CreateQueryEventCommand(baseDataSource, baseDataSourceType);
               this.viewsheetClient.sendEvent(CREATE_QUERY_URI, event);
            }
            else {
               this.openComposer(baseDataSource, baseDataSourceType);
            }
         });
      }
   }

   createPhysicalView(datasource: DataSourceInfo): void {
      if(this.isDataSourceFolder(datasource) || !datasource.editable) {
         return;
      }

      this.datasourceService.onCreateEvent.next({
         datasource
      });
   }

   createVPM(datasource: DataSourceInfo): void {
      if(this.isDataSourceFolder(datasource) || !datasource.editable) {
         return;
      }

      this.datasourceService.onCreateEvent.next({
         datasource,
         vpm: true
      });
   }

   private processCreateQueryEventCommand(command: CreateQueryEventCommand): void {
      this.openComposer(command.baseDataSource, command.baseDataSourceType);
   }

   private processMessageCommand(msg: MessageCommand): void {
      this.dataNotifications.notifications.info(msg.message);
   }

   private openComposer(baseDataSource: string, baseDataSourceType: number,
                        deployed: boolean = false): void
   {
      const url = "composer";
      const params = new HttpParams()
         .set("wsWizard", "true")
         .set("baseDataSource", baseDataSource)
         .set("baseDataSourceType", `${baseDataSourceType}`)
         .set("deployed", `${deployed}`);
      GuiTool.openBrowserTab(url, params);
   }

   getDataSourceObjectType(datasource: DataSourceInfo): number {
      switch(datasource.type.name) {
         case PortalDataType.DATA_SOURCE:
            return WSObjectType.TABULAR;
         case PortalDataType.DATABASE:
            return WSObjectType.DATABASE_QUERY;
         default:
            return -1;
      }
   }

   getAssemblyName(): string {
      return null;
   }

   dragAsset(event: DragEvent, asset: DataSourceInfo) {
      let selectedObjects = this.multiObjectSelectList.getSelectedObjects();
      let dragAssets = selectedObjects.includes(asset) ? selectedObjects : [ asset ];
      this.dragService.put("dragDataSources", JSON.stringify(dragAssets));

      const labels = dragAssets.map(info => this.getEntryLabel(info));
      const elem = GuiTool.createDragImage(labels, [], 1, true);
      (<HTMLElement> elem).style.display = "flex";
      (<HTMLElement> elem).style.flexDirection = "column";
      (<HTMLElement> elem).style.lineHeight = "0.5";
      (<HTMLElement> elem).style.alignItems = "left";
      GuiTool.setDragImage(event, elem, this.zone, this.domService);
   }

   private getEntryLabel(info: DataSourceInfo): HTMLElement {
      let textLabel = info.name;
      let entryIconFn = this.getDatasourceIcon.bind(this);

      return GuiTool.createDragLabel(entryIconFn(info), textLabel);
   }

   dropAssets(event: DragEvent, datasource: DataSourceInfo) {
      event.stopPropagation();

      if(datasource && !this.isDataSourceFolder(datasource)) {
         return;
      }

      let dragData = this.dragService.getDragData();

      if(dragData["dragDataSources"]) {
         const targetFolder = datasource?.path ?? this.currentFolderPathString;
         this.moveDataSources0(JSON.parse(dragData["dragDataSources"]), targetFolder);
      }
      else {
         this.dataTreeDragToPane(datasource, dragData);
      }
   }

   dataTreeDragToPane(target: DataSourceInfo, dragData: any) {
      let assets: AssetEntry[] = [];
      let parentPath = target?.path || this.currentFolderPathString;

      for(let key of Object.keys(dragData)) {
         let dragEntries: AssetEntry[] = JSON.parse(dragData[key]);

         if(dragEntries && dragEntries.length > 0) {
            for(let entry of dragEntries) {
               if(Tool.isEquals(parentPath, entry.path)) {
                  continue;
               }

               const entryPath = entry.path.endsWith("/") ? entry.path : entry.path + "/";

               if(parentPath.startsWith(entryPath)) {
                  continue;
               }

               if(entry.type != AssetType.DATA_SOURCE_FOLDER && entry.type != AssetType.DATA_SOURCE)
               {
                  continue;
               }

               assets.push(entry);
            }
         }
      }

      if(assets.length <= 0) {
         return;
      }

      let infos = this.datasourceService.createDataSourceInfos(assets);
      this.moveDataSources0(infos, target?.path || this.currentFolderPathString);
   }

   private moveDataSources0(datasources: DataSourceInfo[], targetFolder: string) {
      datasources = datasources
         .filter(item => (this.isDataSourceFolder(item) || this.isDataSource(item)) &&
            targetFolder != AssetUtil.getParentPath(item.path) &&
            targetFolder !== item.path && !targetFolder.startsWith(item.path + "/"));

      if(datasources.length > 0) {
         const checkMoveDuplicateRequest: CheckMoveDuplicateRequest = {
            items: datasources
         };

         // the root folder is sent as no path
         if(targetFolder && targetFolder !== "/") {
            checkMoveDuplicateRequest.path = targetFolder;
         }

         const confirmMove = () => {
            ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)",
               "_#(js:em.reports.drag.confirm)").then((buttonClicked) =>
            {
               if(buttonClicked === "ok") {
                  this.datasourceService.moveDataSourcesToFolder(datasources, targetFolder,
                     () => this.refreshAllData(this.requestedPath));
               }
            });
         };

         this.httpClient.post<CheckDuplicateResponse>(DATASOURCE_MOVE_URI + "/checkDuplicate",
            checkMoveDuplicateRequest).subscribe({
            next: (res: CheckDuplicateResponse) => {
               if(res.duplicate) {
                  ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                     "_#(js:common.duplicateName)");
               }
               else {
                  confirmMove();
               }
            },
            // the check is only a convenience, the server refuses a move onto a name in use
            error: () => confirmMove()
         });
      }
   }

   isSelectedItem(datasource: DataSourceInfo): boolean {
      return this.multiObjectSelectList.isSelected(datasource);
   }

   updateAssetSelection(datasource: DataSourceInfo, event: MouseEvent) {
      this.multiObjectSelectList.selectWithEvent(datasource, event);
   }

   /**
    * Turn selection state on or off.
    */
   toggleSelectionState(): void {
      this.selectionOn = !this.selectionOn;
      this.selectedItems=[];
   }

   /**
    * Check if the user has permission on all items in the current selection
    * @returns {boolean} true if the deletion toolbar icon should be enabled
    */
   isSelectionDeletable(): boolean {
      return !this.selectedItems.some(item => (!item.deletable));
   }

   /**
    * Check if the user has edit permission on all items in the current selection
    * @returns {boolean} true has edit permission on all items in the current selection
    */
   isSelectionEditable(): boolean {
      return !this.selectedItems.some(item => (!item.editable));
   }

   /**
    * Update the selected state of an asset item.
    * @param item    the asset item being updated
    */
   updateSelection(item: DataSourceInfo): void {
      const index: number = this.selectedItems.indexOf(item);
      this.disableAction();

      if(index !== -1) {
         this.selectedItems.splice(index, 1);
      }
      else {
         this.selectedItems.push(item);
      }
   }

   deleteSelected(): void {
      const request = this.selectedItems.reduce<SelectedDataSourcesRequest>((previous, current) => {
           const item = { name: current.name, path: current.path };

           if(current.type.name === AssetType.DATA_SOURCE_FOLDER) {
              previous.folders.push(item);
           }
           else {
              previous.dataSources.push(item);
           }

           return previous;
        }, { dataSources: [], folders: [] });

      this.httpClient.post(DATASOURCE_CHECK_DEPENDENCIES+"/selected", request).subscribe((result: any) => {
         if(!!result) {
            ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", "_#(js:data.datasets.deleteItemsDependencyError)\n" + result.body,
                {"yes": "_#(js:Yes)", "no": "_#(js:No)"})
                .then((btn) => {
                   if(btn == "yes") {
                      this.deleteSelected0(request);
                   }
                });
         }
         else {
            ComponentTool.showConfirmDialog(this.modalService, "_#(js:Delete)",
                "_#(js:data.datasets.confirmDeleteItems)")
                .then(buttonClicked => {
                   if (buttonClicked === "ok") {
                      this.deleteSelected0(request);
                   }
                });
         }

      });
   }

   deleteSelected0(request: SelectedDataSourcesRequest): void {
      this.httpClient.post(DATASOURCES_URI+"/deleteDataSources", request).subscribe();
      this.selectedItems=[];
   }

   /**
    * Check if select all should be checked.
    * @returns {boolean}   true if there is at least one item and all items are selected.
    */
   get selectAllChecked(): boolean {
      return this.selectedItems.length > 0 &&
         this.viewAssets.every(item => this.selectedItems.indexOf(item) !== -1);
   }

   /**
    * Change state of select all.
    * @param checked the new state of select all
    */
   selectAllChanged(checked: boolean): void {
      this.disableAction();
      this.selectedItems = [];

      if(checked) {
         this.selectedItems.push(...this.viewAssets);
      }
   }

   public getDateLabel(dateNumber: number, dateFormat): string {
      return DateTypeFormatter.getLocalTime(dateNumber,  dateFormat);
   }

   private updateSelectedItems(newDataSources: DataSourceInfo[]) {
      if(!this.selectedItems || this.selectedItems.length == 0) {
         return;
      }

      this.selectedItems = this.selectedItems
         .map(ds => newDataSources.find(newDs => newDs.path === ds.path))
         .filter(ds => !!ds);
   }
}
