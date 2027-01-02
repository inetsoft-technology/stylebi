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
   AfterViewInit,
   Component,
   ElementRef,
   EventEmitter,
   Input,
   OnDestroy,
   OnInit,
   Output,
   ViewChild
} from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Subject, Subscription, timer } from "rxjs";
import {
   debounceTime,
   filter,
   switchMap,
   take,
   takeUntil,
   timeout
} from "rxjs/operators";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { MVManagementModel } from "../../../../../../em/src/app/settings/content/materialized-views/mv-management-view/mv-management-model";
import { SecurityEnabledEvent } from "../../../../../../em/src/app/settings/security/security-settings-page/security-enabled-event";
import { DateTypeFormatter } from "../../../../../../shared/util/date-type-formatter";
import { AnalyzeMVResponse } from "../../../../../../shared/util/model/mv/analyze-mv-response";
import { CreateMvResponse } from "../../../../../../shared/util/model/mv/create-mv-response";
import { CreateUpdateMvRequest } from "../../../../../../shared/util/model/mv/create-update-mv-request";
import { MaterializedModel } from "../../../../../../shared/util/model/mv/materialized-model";
import { MVExceptionResponse } from "../../../../../../shared/util/model/mv/mv-exception-response";
import { NameLabelTuple } from "../../../../../../shared/util/name-label-tuple";
import { Tool } from "../../../../../../shared/util/tool";
import { RepositoryClientService } from "../../../common/repository-client/repository-client.service";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { AnalyzeMVPortalRequest } from "../../../vsobjects/model/analyze-mv-portal-request";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { AnalyzeMVModel } from "../../data/model/analyze-mv-model";
import { MVTreeModel } from "../../data/model/mv-tree-model";
import { AnalyzeMVPane } from "./analyze-mv-view/analyze-mv-pane.component";
import { CreateMVPane } from "./create-mv-view/create-mv-pane.component";
import { MVExceptionsPortalDialogComponent } from "./mv-exception-portal-dialog/mv-exceptions-portal-dialog.component";
import { DialogButtonsDirective } from "../../../widget/standard-dialog/dialog-buttons.directive";

import { DialogContentDirective } from "../../../widget/standard-dialog/dialog-content.directive";
import { StandardDialogComponent } from "../../../widget/standard-dialog/standard-dialog.component";

@Component({
    selector: "analyze-mv-dialog",
    templateUrl: "./analyze-mv-dialog.component.html",
    styleUrls: ["./analyze-mv-dialog.component.scss"],
    imports: [StandardDialogComponent, DialogContentDirective, AnalyzeMVPane, CreateMVPane, DialogButtonsDirective]
})
export class AnalyzeMVDialog implements OnInit, AfterViewInit, OnDestroy {
   @Input() selectedNodes: MVTreeModel[] = [];
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild(CreateMVPane) createMVPane: CreateMVPane;
   @ViewChild(AnalyzeMVPane) analyzeMVPane: AnalyzeMVPane;
   @ViewChild(StandardDialogComponent, {read: ElementRef}) dialogElement: ElementRef<HTMLElement>;
   analyzed = false;
   loading = false;
   // what the dialog is busy with while loading is true (modern look: chip text, footer reason,
   // Delete description and the Escape rule)
   loadingKind: "analyze" | "create" | "delete" | null = null;
   canCreateOrUpdate: boolean = true;
   models: MaterializedModel[] = null;
   existingModels: MaterializedModel[] = null;
   analyzeMVModel: AnalyzeMVModel = null;
   hideData = false;
   hideExist = false;
   cycles: NameLabelTuple[] = [];
   mvCycle = "";
   securityEnabled = false;
   runInBackground: boolean = false;
   analysisId: string;
   private subscription = new Subscription();
   private destroy$ = new Subject<void>();
   private destroyed = false;
   private escapeListener = (event: KeyboardEvent) => this.onEscapeCapture(event);

   constructor(private repositoryTreeService: RepositoryTreeService,
               private http: HttpClient, private repositoryClient: RepositoryClientService,
               private modalService: NgbModal)
   {
      this.subscription.add(this.http.get("../api/em/security/get-enable-security")
         .subscribe((event: SecurityEnabledEvent) => this.securityEnabled = event.enable));

      this.repositoryClient.connect();
      this.repositoryClient.repositoryChanged
         .pipe(debounceTime(200), takeUntil(this.destroy$))
         .subscribe(() => {
            this.onRepositoryChanged()
         });

      this.analyzeMVModel = <AnalyzeMVModel> {
         fullData: true,
         bypass: false,
         groupExpanded: false,
         applyParentVsParameters: false
      };
   }

   ngOnInit() {
      this.refreshModels();
   }

   ngAfterViewInit() {
      // Capture phase on the document, for the life of the dialog: the modal would dismiss on any Escape
      // (the body's enter-submit directive lets it bubble), even while Delete or Create runs or a list is
      // open, and a disabled Analyze button leaves the focus on the page body, so the dialog decides
      // itself (modern look). Classic leaves Escape to the modal, which closes the dialog.
      document.addEventListener("keydown", this.escapeListener, true);

      if(this.vizShell) {
         setTimeout(() => this.focusInitial());
      }
   }

   ngOnDestroy() {
      this.destroyed = true;
      document.removeEventListener("keydown", this.escapeListener, true);
      this.subscription.unsubscribe();
      this.destroy$.next();
      this.destroy$.unsubscribe();
   }

   // Modern look (Modern visualization on).
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   // Modern look: the text of the progress chip.
   get busyText(): string {
      switch(this.loadingKind) {
      case "create":
         return "_#(js:Creating...)";
      case "delete":
         return "_#(js:Deleting...)";
      default:
         return "_#(js:Analyzing...)";
      }
   }

   // Modern look: why a footer button is unavailable, or what the dialog is doing.
   get footerReason(): string {
      if(this.loading) {
         return this.loadingKind === "create" ?
            "_#(js:Creating materialized views. This can take several minutes. Closing this window does not stop it.)" :
            this.busyText;
      }

      if(this.analyzed) {
         if(!this.models || this.models.length === 0) {
            return "_#(js:No assets to create or update.)";
         }

         if(!this.canCreateOrUpdate) {
            return "_#(js:Select at least one asset to create.)";
         }
      }

      return "";
   }

   get createDisabled(): boolean {
      return this.loading || !this.models || this.models.length === 0 || !this.canCreateOrUpdate;
   }

   private startLoading(kind: "analyze" | "create" | "delete") {
      this.loading = true;
      this.loadingKind = kind;
   }

   private stopLoading() {
      this.loading = false;
      this.loadingKind = null;
   }

   // Modern look: Escape. One Escape closes one thing: an open Full Data or Set Cycle list first,
   // otherwise the dialog, except while Delete or Create runs (swallowed). The X button always works.
   private onEscapeCapture(event: KeyboardEvent): void {
      if(!this.vizShell || event.key !== "Escape" || event.isComposing) {
         return;
      }

      // one Escape closes only the topmost window: a confirm or the exceptions dialog on top wins
      const own = this.dialogElement?.nativeElement.closest("ngb-modal-window");
      const windows = document.querySelectorAll("ngb-modal-window");

      if(own && windows[windows.length - 1] !== own) {
         return;
      }

      if(this.dialogElement?.nativeElement.querySelector("custom-select.is-open")) {
         return;
      }

      event.preventDefault();
      event.stopPropagation();

      if(this.loadingKind !== "delete" && this.loadingKind !== "create") {
         this.closeDialog();
      }
   }

   // Modern look: initial focus. Step 1 starts on Analyze (a read-only action), step 2 on the
   // select-all box, or on Back when the list is empty. Create/Update is never the first focus.
   private focusInitial(): void {
      if(!this.analyzed) {
         this.focusControl(".mv-analyze-btn");
      }
      else {
         this.focusControl(this.models && this.models.length > 0 ?
            ".mv-select-all" : ".mv-back-btn");
      }
   }

   private focusControl(selector: string): boolean {
      const element = !this.destroyed ?
         this.dialogElement?.nativeElement.querySelector<HTMLElement>(selector) : null;

      if(!element) {
         return false;
      }

      element.focus({ focusVisible: false } as FocusOptions);
      return true;
   }

   // Focus goes back to Delete, or to Analyze when Delete is gone (no MVs left).
   private focusDeleteOrAnalyze(): void {
      setTimeout(() => {
         if(!this.focusControl(".mv-delete-btn")) {
            this.focusControl(".mv-analyze-btn");
         }
      });
   }

   back(): void {
      this.analyzed = false;
      setTimeout(() => this.focusInitial());
   }

   refreshModels(done?: () => void) {
      const request = <AnalyzeMVPortalRequest>{
         expanded: this.analyzeMVModel.groupExpanded,
         full: this.analyzeMVModel.fullData,
         bypass: this.analyzeMVModel.bypass,
         applyParentVsParameters: this.analyzeMVModel.applyParentVsParameters,
         nodes: this.selectedNodes
      };

      this.http.post("../api/portal/content/materialized-view/info", request)
         .pipe(takeUntil(this.destroy$))
         .subscribe((mvManagementModel: MVManagementModel) => {
            mvManagementModel.mvs.map(mv => {
               mv.dataString = mv.hasData ? "_#(js:Yes)" : "_#(js:No)";
               mv.existString = mv.exists ? "_#(js:True)" : "_#(js:False)";

               if(mv.lastModifiedTimestamp != 0) {
                  mv.lastModifiedTime = DateTypeFormatter.getLocalTime(mv.lastModifiedTimestamp,
                     mvManagementModel.dateFormat);
               }
            });

            this.existingModels = mvManagementModel.mvs;
            done?.();
         });
   }

   analyzeMV() {
      const request = <AnalyzeMVPortalRequest>{
         expanded: this.analyzeMVModel.groupExpanded,
         full: this.analyzeMVModel.fullData,
         bypass: this.analyzeMVModel.bypass,
         applyParentVsParameters: this.analyzeMVModel.applyParentVsParameters,
         nodes: this.selectedNodes
      };
      this.startLoading("analyze");

      let onlyViewsheetsAndWorksheets: boolean = request.nodes.reduce((previous: boolean, current: MVTreeModel) => {
         return previous && (current.type == RepositoryEntryType.VIEWSHEET ||
            current.type == RepositoryEntryType.WORKSHEET);
      }, true);

      if(onlyViewsheetsAndWorksheets) {
         this.http.post<AnalyzeMVResponse>("../api/portal/content/repository/mv/analyze", request)
            .pipe(takeUntil(this.destroy$)).subscribe(
            (response) => {
               this.analysisId = response.analysisId;
            },
            (error) => {
               ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                  error.error.message);
               this.stopLoading();
            },
            () => {
               this.checkCompleted();
            });
      }
      else {
         ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
            "_#(js:em.mv.folderFound)");
         this.stopLoading();
      }
   }

   // Modern look: Delete asks first. Only the Delete answer posts the removal.
   requestDelete() {
      const selected = this.analyzeMVPane?.selectedMVs ?? [];

      if(this.loading || selected.length === 0) {
         return;
      }

      const assets = Array.from(new Set(selected.map((sel: any) => sel.sheets)));
      const msg = "_#(js:em.common.items.delete) " + assets.join(", ") + "?";

      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", msg,
         {"delete": "_#(js:Delete)", "cancel": "_#(js:Cancel)"}, undefined, true,
         {destructiveSymbol: "delete", focusSymbol: "cancel"})
         .then((answer) => {
            if(answer === "delete" && !this.destroyed) {
               this.deleteMV(() => this.focusDeleteOrAnalyze());
            }
            else {
               this.focusDeleteOrAnalyze();
            }
         }, () => this.focusDeleteOrAnalyze());
   }

   deleteMV(done?: () => void) {
      let materializedSelection: MaterializedModel[] = this.analyzeMVPane.selectedMVs.map(
         sel => <MaterializedModel> sel);
      let removeModel: MVManagementModel = <MVManagementModel>{
         mvs: materializedSelection
      };
      this.startLoading("delete");
      // a later Create or Analyze owns the busy state: only stop a Delete that is still running
      setTimeout(() => {
         if(this.loadingKind === "delete") {
            this.stopLoading();
         }
      }, 30000);
      this.http.post("../api/em/content/materialized-view/remove", removeModel)
         .pipe(takeUntil(this.destroy$)).subscribe(() => {
         if(this.vizShell && this.analyzeMVPane) {
            // the removed MVs are gone, so no tick is left on a row that no longer exists
            this.analyzeMVPane.selectedMVs = [];
         }

         this.refreshModels(done);
         this.stopLoading();
      });
   }

   checkCompleted(retryDelayMillis: number = 500) {
      // the analyze request completes when the dialog is destroyed: nothing to poll then
      if(this.destroyed) {
         return;
      }

      this.http.get("../api/em/content/materialized-view/check-analysis/" + this.analysisId)
         .pipe(takeUntil(this.destroy$))
         .subscribe((response: AnalyzeMVResponse) => {
            this.processAnalyzeResult(response, retryDelayMillis);
         });
   }

   processAnalyzeResult(response: AnalyzeMVResponse, retryDelayMillis: number) {
      //check status later if not completed.
      if(!response.completed) {
         timer(retryDelayMillis)
            .pipe(takeUntil(this.destroy$))
            .subscribe(() => this.checkCompleted(Math.min(5000, retryDelayMillis * 1.5)));
         return;
      }

      this.stopLoading();

      if(response.exception) {
         this.http.get("../api/em/content/repository/mv/exceptions/" + this.analysisId)
            .pipe(takeUntil(this.destroy$)).subscribe(
            (exceptions: MVExceptionResponse) =>
            {
               //navigate to exception page; the modern look gives the dialog its own width and
               //returns the focus to Analyze when it is cancelled
               let dialog: MVExceptionsPortalDialogComponent = ComponentTool.showDialog(
                  this.modalService, MVExceptionsPortalDialogComponent,
                  () => this.showCreateMVPage(response),
                  this.vizShell ?
                     {backdrop: "static", windowClass: "mv-exceptions-dialog"} : {backdrop: "static"},
                  () => {
                     if(this.vizShell) {
                        this.focusControl(".mv-analyze-btn");
                     }
                  });
               dialog.exceptions = exceptions.exceptions;
         });
      }
      else {
         this.showCreateMVPage(response);
      }
   }

   showCreateMVPage(response: AnalyzeMVResponse) {
      response.status.map(mv => {
         if(mv.lastModifiedTimestamp != 0) {
            mv.lastModifiedTime = DateTypeFormatter.getLocalTime(mv.lastModifiedTimestamp,
               response.dateFormat);
         }
      });

      this.models = response.status;
      this.cycles = response.cycles;
      this.mvCycle = response.onDemand ? response.defaultCycle : "";
      this.runInBackground = response.runInBackground;
      this.analyzed = true;

      if(this.vizShell) {
         setTimeout(() => this.focusInitial());
      }
   }

   refresh(hide: string) {
      switch(hide) {
      case "DATA":
         this.hideExist = this.hideData ? false : this.hideExist;
         break;
      case "EXIST":
         this.hideData = this.hideExist ? false : this.hideData;
         break;
      default:
         break;
      }

      let params = new HttpParams().set("hideData", String(this.hideData))
         .set("hideExist", String(this.hideExist));
      this.http.get("../api/em/content/repository/mv/get-model/" + this.analysisId, {params: params})
         .pipe(takeUntil(this.destroy$))
         .subscribe((response: AnalyzeMVResponse) => {
            this.models = response.status;
         });
      this.refreshModels();
   }

   setCycle(request: CreateUpdateMvRequest) {
      this.http.post("../api/em/content/repository/mv/set-cycle/" + this.analysisId, request)
         .subscribe(() => this.refresh(""));
   }

   create(request: CreateUpdateMvRequest) {
      this.startLoading("create");
      const createId = Tool.generateRandomUUID();
      const options =
         {
            params: new HttpParams()
               .set("createId", createId)
               .set("analysisId", this.analysisId)
         };

      timer(0, 2000)
         .pipe(
            switchMap(() =>
               this.http.post<CreateMvResponse>("../api/em/content/repository/mv/create", request, options)),
            filter(response => response.complete),
            take(1),
            timeout(600000),
            // polling lives as long as the dialog: no message follows a close
            takeUntil(this.destroy$)
         )
         .subscribe(() => {
               this.refresh("ALL");
               const dialog = ComponentTool.showMessageDialog(this.modalService, "_#(js:Info)",
                  "_#(js:em.alert.createMV)");
               dialog.then(() => {
                  this.stopLoading();
                  this.okClicked();
               });
            },
            (error) => {
               this.stopLoading();
               ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                  error?.error?.message || error?.error || error);
            });
   }

   showPlan(request: CreateUpdateMvRequest) {
      this.http.post("../api/em/content/repository/mv/show-plan/" + this.analysisId, request)
         .subscribe((plan: string) => {
            const dialog = ComponentTool.showMessageDialog(this.modalService, "_#(js:Optimize Plan)",
               plan);
         });
   }

   createOrUpdate() {
      if(this.createMVPane) {
         this.createMVPane.createOrUpdate();
      }
   }

   selectedMVsChanged(mvs: string[]) {
      this.canCreateOrUpdate = mvs && mvs.length > 0;
   }

   showPlanClicked() {
      if(this.createMVPane) {
         this.createMVPane.showPlanClicked();
      }
   }

   okClicked(): void {
      this.onCommit.emit("ok");
   }

   closeDialog(): void {
      this.onCancel.emit("cancel");
   }

   private informChangedAndClose() {
      ComponentTool.showMessageDialog(
         this.modalService,
         "_#(js:Repository Changed)",
         "_#(js:em.repository.viewsheet.expiredMVDialog)");
      this.onCancel.emit("cancel");
   }

   private onRepositoryChanged() {
      for(let model of this.selectedNodes) {
         if(model.path) {
            let params = new HttpParams().set("path", model.identifier);

            this.http.get<boolean>("../api/em/content/repository/asset-exists", {params})
               .subscribe((exists) => {
               if(!exists) {
                  this.informChangedAndClose();
                  return;
               }
            });
         }
      }
   }
}
