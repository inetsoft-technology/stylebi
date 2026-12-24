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
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   inject,
   Input,
   OnInit,
   Output,
   ViewChild
} from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { createAssetEntry } from "../../../../../../../shared/data/asset-entry";
import { RepositoryEntry } from "../../../../../../../shared/data/repository-entry";
import { GeneralActionModel } from "../../../../../../../shared/schedule/model/general-action-model";
import { ScheduleActionModel } from "../../../../../../../shared/schedule/model/schedule-action-model";
import { TaskActionPaneModel } from "../../../../../../../shared/schedule/model/task-action-pane-model";
import { Tool } from "../../../../../../../shared/util/tool";
import { AssetEntryHelper } from "../../../../common/data/asset-entry-helper";
import { ComponentTool } from "../../../../common/util/component-tool";
import { LocalStorage } from "../../../../common/util/local-storage.util";
import { VSBookmarkInfoModel } from "../../../../vsobjects/model/vs-bookmark-info-model";
import { PortalModelService } from "../../../services/portal-model.service";
import { ScheduleAlertModel } from "../../model/schedule-alert-model";
import { SelectDashboardDialog } from "../select-dashboard-dialog/select-dashboard-dialog.component";
import { ScheduleTaskDialogModel } from "../../../../../../../shared/schedule/model/schedule-task-dialog-model";
import { GuiTool } from "../../../../common/util/gui-tool";
import {
   paneFooterReason,
   RowsProblem,
   rowsProblemReason,
   taskNameReason
} from "../schedule-footer-reason";
import { ScheduleRowItem, ScheduleRowList, stableRows } from "../schedule-row-list/schedule-row-list.component";
import { actionSummary, defaultSummaryLabels, fillTemplate } from "../schedule-row-summary";
import { actionProblem } from "../schedule-row-validity";
import { NotificationsComponent } from "../../../../widget/notifications/notifications.component";
import { EditableTableComponent } from "../editable-table/editable-table.component";
import { ActionAccordion } from "./action-accordian/action-accordion.component";


const ACTION_URI = "../api/portal/schedule/task/action";
const EMAIL_AUTO_COMPLETE_KEY = LocalStorage.MAIL_HISTORY_KEY;

@Component({
    selector: "task-action-pane",
    templateUrl: "task-action-pane.component.html",
    styleUrls: ["task-action-pane.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, NgTemplateOutlet, ScheduleRowList, ActionAccordion, EditableTableComponent, NotificationsComponent]
})
export class TaskActionPane implements OnInit, AfterViewInit {
   @Input() executeAsGroup: boolean;
   @Input() taskOwner: string;
   @Input() multiCondition: boolean = true;
   @Input() newTask: boolean;
   @Input() saveTask: () => Promise<any>;
   /** The editor is saving: selecting, adding and deleting a row are refused (modern look). */
   @Input() isSaving: boolean = false;
   /** The first incomplete row of the task, or null; set by the editor in the modern look. */
   @Input() rowsProblem: RowsProblem | null = null;
   /** The selected row, kept by the editor across tab switches and saves (modern look). */
   @Input() set selectedIndex(value: number) {
      const before = this.actionIndex;

      if(value != null && value >= 0) {
         this.actionIndex = value;
      }

      this.clampIndex();

      // a change from outside after the form exists loads that row; the pane's own selection comes
      // back here unchanged and does nothing
      if(this.vizShell && this.form && this.actionIndex !== before &&
         this._model?.actions?.length > this.actionIndex)
      {
         this.loadAction(this.actionIndex);
      }
   }
   @Output() selectedIndexChange = new EventEmitter<number>();
   @Output() showMessage: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild(ScheduleRowList) rowList: ScheduleRowList;
   @Output() cancelTask = new EventEmitter();
   @Input() set model(value: TaskActionPaneModel) {
      this._model = value;
      // a save may return fewer rows: keep the selection on a row that exists
      this.clampIndex();
      this.updateValues();
   }

   get model(): TaskActionPaneModel {
      return this._model;
   }

   get action(): ScheduleActionModel {
      let index = this.actionIndex == -1 ? this.model.actions.length - 1 : this.actionIndex;

      return this.model.actions && this.model.actions.length > index ?
         this.model.actions[index] : null;
   }

   set action(value: ScheduleActionModel) {
      let index = this.actionIndex == -1 ? this.model.actions.length - 1 : this.actionIndex;

      if(this.model.actions) {
         for(let i = this.model.actions.length; i <= index; i++) {
            this.model.actions.push(null);
         }

         this.model.actions[index] = value;
      }
      else {
         this.model.actions = [];

         for(let i = 0; i < index - 1; i++) {
            this.model.actions.push(null);
         }

         this.model.actions.push(value);
      }
   }

   private clampIndex(): void {
      const actions = this._model?.actions;

      if(this.vizShell && actions && actions.length > 0 && this.actionIndex > actions.length - 1) {
         this.actionIndex = actions.length - 1;
      }
   }

   get generalActionModel(): GeneralActionModel {
      return this.action as GeneralActionModel;
   }

   get actionNames(): string[] {
      return !this.model.actions ? [] : this.model.actions.map(a => a.label);
   }

   @Input() taskName: string;
   @Input() oldTaskName: string;
   @Input() parentForm: UntypedFormGroup;
   @Output() loaded: EventEmitter<ScheduleTaskDialogModel> = new EventEmitter<ScheduleTaskDialogModel>();
   @Output() updateTaskName: EventEmitter<string> = new EventEmitter<string>();
   @Output() closeEditor = new EventEmitter<TaskActionPaneModel>();
   private _model: TaskActionPaneModel;
   options: string[] = [
      "ViewsheetAction",
   ];
   optionLabels: string[] = [
      "_#(js:Dashboard)",
   ];
   optionDisabledList: boolean[] = [
      false
   ];

   bookmarks: VSBookmarkInfoModel[] = [];
   highlights: ScheduleAlertModel[] = [];
   hasPrintLayout: boolean = false;
   parameters: string[] = [];
   optionalParameters: string[] = [];
   containsSheet: boolean;

   listView: boolean = false;
   selectedActions: number[] = [];
   actionIndex: number = 0;

   form: UntypedFormGroup;
   autoCompleteModel: string[];

   // keep track of values entered for all actions types
   viewsheetAction: GeneralActionModel;
   dirtyFormByTs: boolean = false;
   tableDataAssemblies: string[] = [];

   bookmarkList: string[] = [];
   selectedBookmark: VSBookmarkInfoModel;

   private readonly COPY_OF_PREFIX = "_#(js:Copy of) ";
   private readonly summaryLabels = defaultSummaryLabels();
   private _rowItems: ScheduleRowItem[] = [];
   private readonly changeDetector = inject(ChangeDetectorRef);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /** The modern look's footer line of the edit view: why Save is disabled, or null while it is enabled. */
   get footerReason(): string | null {
      if(!this.form || !this.parentForm) {
         return null;
      }

      if(this.isValid()) {
         // the first incomplete row of the task (null in the Classic look)
         return rowsProblemReason(this.rowsProblem, "action");
      }

      return taskNameReason(this.parentForm)
         || (this.selectSheetError ? "_#(js:Must select a dashboard)" : null)
         || paneFooterReason(this.parentForm, this.form);
   }

   /** Whether Save is disabled: the form, the Name, or any row of the task is incomplete. */
   get saveDisabled(): boolean {
      return !this.isValid() || !!this.rowsProblem;
   }

   /** Modern look: the selected action is one the Portal cannot edit (Backup, Batch, custom). */
   get readOnlyRow(): boolean {
      const action = this.action;
      return !!action && action.actionType !== "ViewsheetAction";
   }

   /** The index of the selected row, never -1. */
   get selectedRow(): number {
      return this.actionIndex == -1 ? (this.model.actions?.length ?? 0) - 1 : this.actionIndex;
   }

   /** The modern look's footer line of the Multiple Actions view. */
   get listFooterReason(): string | null {
      if(!this.parentForm?.invalid) {
         return null;
      }

      return taskNameReason(this.parentForm) || "_#(js:schedule.page.fixFields)";
   }

   get selectSheetError(): boolean {
      return (!!this.form.controls["dashboard"] && !!this.form.controls["dashboard"].errors);
   }

   constructor(private http: HttpClient,
      private modalService: NgbModal,
      private portalModelService: PortalModelService) {
   }

   ngAfterViewInit(): void {
      // back on the tab: the selected row is in view (nearest)
      this.rowList?.scrollSelectedIntoView();
   }

   ngOnInit() {
      this.autoCompleteModel = this.getAutoCompleteLists();
      this.getBookmarks();

      // get the highlights and parameters
      if(this.action.actionType === "ViewsheetAction") {
         this.getHighlights();
         this.getParameters();
         this.getPrintLayout();
         this.getTableDataAssemblies();
      }
      else {
         // Model will not update if no http call is made
         this.http.get("").subscribe().unsubscribe();
      }

      if(this.model.userDefinedClassLabels.length == 0) {
         this.optionLabels.splice(3, 1);
      }
   }

   private setSelectedOption(): void {
      const type = this.action.actionType;
      const index: number = this.options.indexOf(type);

      this.checkSelectedOption(index);
      this.initForm();
   }

   private checkSelectedOption(selectedIndex: number): void {
      this.optionDisabledList = [
         !this.model.viewsheetEnabled,
         false
      ];

      // Check if the currently selected option is allowed
      if(this.optionDisabledList[selectedIndex]) {
         const index = this.optionDisabledList.findIndex((opt) => !opt);
         this.changeActionType(index);
      }
   }

   isTabSelected(index: number): boolean {
      return this.options[index] == this.action.actionType;
   }

   public changeActionType(index: number): void {
      const label: string = this.optionLabels[index];
      const type = this.options[index];
      this.optionalParameters = [];

      if(this.action.actionType != type || this.actionIndex == -1) {
         let isDashboard = true;

         if(type === "ViewsheetAction") {
            this.action = this.viewsheetAction;
         }

         this.action.label = "_#(js:New Action)";
         this.initForm();
         this.getParameters();
      }
   }

   private changeViewsheet(sheet: string): void {
      this.clearHighlightConditions(sheet);
      (<GeneralActionModel>this.action).sheet = sheet;
      this.form?.controls["dashboard"]?.setValue(sheet);
      this.form?.controls["dashboard"]?.markAsDirty();
      this.dirtyFormByTs = true;

      if(!sheet) {
         return;
      }

      this.getBookmarks(sheet);
      this.getPrintLayout(sheet);
      this.getHighlights();
      this.getParameters();
      this.getTableDataAssemblies();
   }

   clearViewsheet(): void {
      this.changeViewsheet(null);
   }

   private getPrintLayout(sheet: string = null) {
      if(!this.action) {
         return;
      }
      else if(!sheet) {
         sheet = (<GeneralActionModel>this.action).sheet;
      }

      if(!!sheet && this.action.actionType === "ViewsheetAction") {
         const params = new HttpParams().set("id", Tool.byteEncode(sheet));
         const target = this.action;
         this.http.get<boolean>(ACTION_URI + "/hasPrintLayout", { params })
            .subscribe((result: boolean) => {
               // a late answer for an action that is no longer selected is dropped
               if(this.action === target) {
                  this.hasPrintLayout = result;
               }
            },
               (error: string) => {
                  // Error
               });
      }
   }

   private clearHighlightConditions(sheet: string): void {
      const action = <GeneralActionModel>this.action;

      if(action.sheet != sheet) {
         action.highlightAssemblies = [];
         action.highlightNames = [];
         action.highlightsSelected = false;
      }
   }

   public getBookmarks(sheet: string = null): void {
      if(!this.action) {
         return;
      }
      else if(!sheet) {
         sheet = (<GeneralActionModel>this.action).sheet;
      }

      if(!!sheet && this.action.actionType === "ViewsheetAction") {
         const params = new HttpParams().set("id", Tool.byteEncode(sheet));
         const target = this.action as GeneralActionModel;
         this.http.get<VSBookmarkInfoModel[]>(ACTION_URI + "/bookmarks", { params })
            .subscribe((bookmarks: VSBookmarkInfoModel[]) => {
               // a late answer for an action that is no longer selected is dropped
               if(this.action !== target) {
                  return;
               }

               this.bookmarks = bookmarks;
               this.selectedBookmark = bookmarks.find(i => i.name === "(Home)");

               if(!!target.bookmarks) {
                  target.bookmarks = target.bookmarks
                     .filter(b => !!bookmarks.find((i) =>
                        i.name === b.name &&
                        i.owner.name === b.owner.name &&
                        i.owner.orgID === b.owner.orgID));
               }

               if(!target.bookmarks ||
                  target.bookmarks.length == 0) {
                  let home = bookmarks.find(i => i.name === "(Home)");
                  target.bookmarks = [];

                  if(!!home) {
                     target.bookmarks.push(home);
                  }
               }

               this.bookmarkList = target.bookmarks.map(b => b.label);
            },
               (error: string) => {
                  // Error
               });
      }
   }

   private getHighlights(): void {
      const sheet: string = (<GeneralActionModel>this.action).sheet;

      if(!sheet) {
         return;
      }

      const params = new HttpParams().set("id", Tool.byteEncode(sheet));
      const uri: string = ACTION_URI + "/viewsheet/highlights";
      const target = this.action;

      this.http.get<ScheduleAlertModel[]>(uri, { params })
         .subscribe((highlights: ScheduleAlertModel[]) => {
            // a late answer for an action that is no longer selected is dropped
            if(this.action === target) {
               this.highlights = highlights;
            }
         },
            (error: string) => {
               // Error
            });
   }

   private getParameters(): void {
      const sheet: string = (<GeneralActionModel>this.action).sheet;
      this.containsSheet = false;

      if(!sheet) {
         return;
      }

      const params = new HttpParams().set("id", Tool.byteEncode(sheet));
      const uri: string = ACTION_URI + "/viewsheet/parameters";
      const target = this.action;

      this.http.get<string[]>(uri, { params })
         .subscribe((parameters: string[] | RepletParameters) => {
            // a late answer for an action that is no longer selected is dropped
            if(this.action === target) {
               this.parameters = parameters as string[];
            }
         },
            (error: string) => {
               // Error
            });
   }

   private getTableDataAssemblies() {
      const sheet: string = (<GeneralActionModel>this.action).sheet;
      this.containsSheet = false;

      if(!sheet || this.action?.actionType !== "ViewsheetAction") {
         return;
      }

      const params = new HttpParams().set("id", Tool.byteEncode(sheet));

      const uri: string = ACTION_URI + "/viewsheet" + "/tableDataAssemblies";
      const target = this.action;

      this.http.get<string[]>(uri, { params })
         .subscribe((tableAssemblies: string[]) => {
            // a late answer for an action that is no longer selected is dropped
            if(this.action === target) {
               this.tableDataAssemblies = tableAssemblies;
            }
         },
            (error: string) => {
               // Error
            });
   }

   public get isGeneralAction(): boolean {
      return this.action.actionType === "ViewsheetAction";
   }

   public addAction(init: boolean = false): void {
      let action = this.getDefaultAction("ViewsheetAction");

      if(!init) {
         this.setDefaultAction();
      }

      if(this.model.actions) {
         this.model.actions.push(action);
      }
      else {
         this.model.actions = [action];
      }

      this.listView = false;
      this.actionIndex = -1;
      this.changeActionType(0);
   }

   /**
    * Modern look: loads the action at index into the editor above. The same requests as editAction,
    * for a row clicked in the list; the form is rebuilt for the new action, and a row the Portal
    * cannot edit gets an empty valid form and no accordion form on the editor.
    */
   private loadAction(index: number): void {
      this.actionIndex = index;
      this.listView = false;
      this.initActions();
      this.bookmarks = [];
      this.highlights = [];
      this.parameters = [];
      this.optionalParameters = [];
      this.hasPrintLayout = false;
      this.tableDataAssemblies = [];
      this.bookmarkList = [];
      this.selectedBookmark = undefined;

      if(this.action.actionType !== "ViewsheetAction") {
         this.parentForm?.removeControl("action");
      }

      this.initForm();

      if(this.action.actionType === "ViewsheetAction") {
         this.getBookmarks();
         this.getHighlights();
         this.getParameters();
         this.getPrintLayout();
         this.getTableDataAssemblies();
      }
   }

   /** Modern look: a row of the list was clicked. */
   public selectAction(index: number): void {
      if(index !== this.selectedRow) {
         this.loadAction(index);
         this.selectedIndexChange.emit(index);
      }

      this.rowList?.announce(fillTemplate("_#(js:action.row.selected)", index + 1));
   }

   /** Modern look: "+ Add action" appends a fresh Dashboard action, selects and loads it. */
   public addActionRow(): void {
      const action = this.getDefaultAction("ViewsheetAction");
      action.label = "_#(js:New Action)";

      if(this.model.actions) {
         this.model.actions.push(action);
      }
      else {
         this.model.actions = [action];
      }

      this.viewsheetAction = <GeneralActionModel> action;
      this.loadAction(this.model.actions.length - 1);
      this.selectedIndexChange.emit(this.actionIndex);
      this.rowList?.announce(fillTemplate("_#(js:action.row.added)", this.model.actions.length));
      this.changeDetector.detectChanges();
      // focus moves to the first control of the action form
      this.host.nativeElement.querySelector<HTMLElement>(
         ".task-action-pane__selector-row button")?.focus();
      this.rowList?.scrollSelectedIntoView();
   }

   /** Modern look: the trash button of a row; the confirmation first, as before. */
   public deleteActionAt(index: number): void {
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)",
                                      "_#(js:action.row.delete.confirm)").then(
         (result: string) => {
            if(result !== "ok") {
               this.refocusDelete(index);
               return;
            }

            const selected = this.selectedRow;
            this._model.actions.splice(index, 1);
            const length = this._model.actions.length;
            const selectedGone = index === selected;
            let next = selected;

            if(selectedGone) {
               // the row now at the same position, else the previous one
               next = Math.min(index, length - 1);
            }
            else if(index < selected) {
               next = selected - 1;
            }

            if(selectedGone) {
               this.loadAction(next);
            }
            else {
               this.actionIndex = next;
            }

            this.selectedIndexChange.emit(next);
            this.rowList?.announce(selectedGone ?
               fillTemplate("_#(js:action.row.deletedSelected)", next + 1) :
               "_#(js:action.row.deleted)");
            this.changeDetector.detectChanges();
            this.rowList?.focusSelect(selectedGone ? next : Math.min(index, length - 1));
            this.rowList?.scrollSelectedIntoView();
         },
         () => this.refocusDelete(index));
   }

   private refocusDelete(index: number): void {
      this.changeDetector.detectChanges();
      this.rowList?.focusDelete(index);
   }

   /** Modern look: a row of the list was refused because the task is being saved. */
   public rowBlocked(): void {
      this.showMessage.emit("_#(js:schedule.row.isSaving)");
   }

   /** The rows of the list: each action's summary and whether it is incomplete. */
   get rowItems(): ScheduleRowItem[] {
      const context = {
         labels: this.summaryLabels,
         dashboardMap: this.model.dashboardMap,
         formats: this.model.vsMailFormats
      };
      // the selected row is judged by its own action form; the task Name (parentForm) is not part of it
      const selected = this.selectedRow;
      const items = (this.model.actions || []).map((a, i) => ({
         summary: actionSummary(a, context),
         attention: a?.actionType === "ViewsheetAction" &&
            (i === selected && !!this.form ? !this.form.valid : !!actionProblem(a))
      }));
      this._rowItems = stableRows(this._rowItems, items);

      return this._rowItems;
   }

   public copyAction(): void {
      if(this.selectedActions.length !== 1) {
         return;
      }

      const sourceIndex = this.selectedActions[0];
      const source = this.model.actions[sourceIndex];

      if(!source) {
         return;
      }

      const copy: ScheduleActionModel = Tool.clone(source);
      let baseLabel = copy.label || "_#(js:New Action)";

      while(baseLabel.startsWith(this.COPY_OF_PREFIX)) {
         baseLabel = baseLabel.slice(this.COPY_OF_PREFIX.length);
      }

      copy.label = this.COPY_OF_PREFIX + baseLabel;
      this.model.actions.push(copy);
      this.actionIndex = this.model.actions.length - 1;
      this.selectedActions = [this.actionIndex];
      this.editAction();
   }

   public deleteAction(): void {
      const message: string = "_#(js:em.scheduler.actions.removeNote)";
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", message).then(
         (result: string) => {
            if(result === "ok") {
               // dedupe so a repeated index can never remove the following row
               const actions: number[] = Array.from(new Set<number>(this.selectedActions));
               // Bug #77973, sort the indexes as numbers, not as strings
               actions.sort((a, b) => a - b);

               for(let i = actions.length - 1; i >= 0; i--) {
                  this._model.actions.splice(actions[i], 1);
               }

               this.selectedActions = [];
               this.actionIndex = this._model.actions.length - 1;
            }
         });
   }

   public editAction(): void {
      if(this.selectedActions.length == 0) {
         return;
      }

      this.actionIndex = this.selectedActions[0];
      this.listView = false;
      this.action = this.model.actions[this.actionIndex];
      this.initActions();
      this.getBookmarks();

      if(this.action.actionType === "ViewsheetAction") {
         this.getHighlights();
         this.getParameters();
         this.getBookmarks();
         this.getPrintLayout();
         this.getTableDataAssemblies();
      }
   }

   public changeView(multi: boolean): void {
      this.listView = multi;
   }

   isValid(): boolean {
      return this.form.valid && this.parentForm.valid;
   }

   public save(ok: boolean): void {
      this.saveTask().then((taskModel: ScheduleTaskDialogModel) => {
         this.form.markAsPristine();
         this.updateEmailAutoComplete();
         this.updateTaskName.emit(this.taskName);
         this.dirtyFormByTs = false;

         if(!this.vizShell && ok &&
            (this.multiCondition || taskModel.taskActionPaneModel.actions.length > 1))
         {
            this.changeView(true);
         }
      }, (error: any) => {
         ComponentTool.showConfirmDialog(this.modalService, "_#(js:Error)", error, { "ok": "OK" });
      });
   }

   showSelectDashboardDialog(): void {
      const dialog = ComponentTool.showDialog(this.modalService, SelectDashboardDialog,
         (entry: RepositoryEntry) => {
            const id = entry.entry.identifier;
            this.changeViewsheet(id);

            if(!this.model.dashboardMap.hasOwnProperty(id)) {
               this.model.dashboardMap[id] = entry.path;
            }
         });

      dialog.title = "_#(js:Dashboard)";
      dialog.legend = "_#(js:Select Viewsheet)";
      dialog.path = this.getSheetPath((<GeneralActionModel>this.action).sheet);
      dialog.showVS = true;
      const identifier: string = (<GeneralActionModel>this.action).sheet;

      if(!!identifier) {
         let actualIdentifier = identifier.substring(0, identifier.lastIndexOf("^"));
         let actualPath = actualIdentifier.substring(actualIdentifier.lastIndexOf("^") + 1);

         if(createAssetEntry(identifier).scope == AssetEntryHelper.USER_SCOPE) {
            actualPath = "My Dashboards/" + actualPath;
         }

         dialog.actualPath = actualPath;
      }
   }

   private updateValues(): void {
      this.initActions();
      this.listView = !this.vizShell && this.model.actions.length > 1;

      if(!this.action) {
         this.addAction(true);
      }

      this.setSelectedOption();
   }

   initForm() {
      this.form = new UntypedFormGroup({
         "dashboard": new UntypedFormControl((<GeneralActionModel>this.action).sheet)
      });

      if(this.action.actionType == "ViewsheetAction") {
         this.form.controls["dashboard"].setValidators(Validators.required);
         this.form.controls["dashboard"].updateValueAndValidity();
      }

      this.dirtyFormByTs = false;
   }

   private updateEmailAutoComplete(): void {
      if(this.action.actionClass === "GeneralActionModel" && this.model.mailHistoryEnabled) {
         const genAction: GeneralActionModel = this.action as GeneralActionModel;
         const attr: string = "viewsheet";

         if(genAction.notificationEnabled) {
            const emails: string[] = this.getEmails(genAction.notifications);
            this.addToAutoCompleteList(attr + "Notify", emails);
         }

         if(genAction.deliverEmailsEnabled) {
            const fromEmails: string[] = this.getEmails(genAction.fromEmail);
            const toEmails: string[] = this.getEmails(genAction.to);
            this.addToAutoCompleteList(attr + "From", fromEmails);
            this.addToAutoCompleteList(attr + "MailTo", toEmails);
         }
      }
   }

   private getEmails(mails: string): string[] {
      if(!mails) {
         return null;
      }

      mails = mails.replace(";", ",");
      mails = mails.replace(" ", ",");
      const addrs: string[] = mails.split(",");

      return addrs;
   }

   private getAutoCompleteLists(): string[] {
      return Tool.getHistoryEmails(this.model.mailHistoryEnabled);
   }

   private addToAutoCompleteList(attr: string, newEmails: string[]): void {
      const emails = this.getAutoCompleteLists() || [];

      if(newEmails && newEmails.length > 0) {
         newEmails.forEach((email) => {
            if(emails.indexOf(email) === -1) {
               emails.push(email);
            }
         });
      }

      LocalStorage.setItem(EMAIL_AUTO_COMPLETE_KEY, JSON.stringify(emails));
   }

   private initActions(): void {
      // clear actions
      this.viewsheetAction = null;

      // set the current action
      this.setCurrentAction();

      // if action is null then initialize it
      this.viewsheetAction = this.viewsheetAction ||
         <GeneralActionModel>this.getDefaultAction("ViewsheetAction");
   }

   private setDefaultAction() {
      this.viewsheetAction = <GeneralActionModel>this.getDefaultAction("ViewsheetAction");
   }

   private setCurrentAction() {
      if(this.action) {
         const type = this.action.actionType;

         if(type === "ViewsheetAction") {
            this.viewsheetAction = <GeneralActionModel>this.action;
         }
      }
   }

   private getDefaultAction(actionType: string): ScheduleActionModel {
      let action: ScheduleActionModel = null;

      if(actionType === "ViewsheetAction") {
         action = <GeneralActionModel>{
            actionType: "ViewsheetAction",
            actionClass: "GeneralActionModel",
            fromEmail: this.model.defaultFromEmail,
            format: this.model.vsMailFormats == null || this.model.vsMailFormats.length == 0 ? null :
               this.model.vsMailFormats[0].type,
            emailMatchLayout: true,
            saveMatchLayout: true
         };
      }

      return action;
   }

   public getSheetPath(sheetId: string): string {
      return this.model.dashboardMap[sheetId];
   }
}

interface RepletParameters {
   requiredParameters: string[];
   optionalParameters: string[];
   containsSheet: boolean;
}
