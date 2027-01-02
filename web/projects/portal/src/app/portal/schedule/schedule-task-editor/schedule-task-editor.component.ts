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
import { Component, OnInit, ViewChild } from "@angular/core";
import { UntypedFormBuilder, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { ActivatedRoute, ParamMap, Router } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { switchMap } from "rxjs/operators";
import {
   IdentityId
} from "../../../../../../em/src/app/settings/security/users/identity-id";
import { PortalNewTaskRequest } from "../../../../../../shared/schedule/model/portal-new-task-request";
import { ScheduleConditionModel } from "../../../../../../shared/schedule/model/schedule-condition-model";
import { ScheduleTaskDialogModel } from "../../../../../../shared/schedule/model/schedule-task-dialog-model";
import { ScheduleTaskEditorModel } from "../../../../../../shared/schedule/model/schedule-task-editor-model";
import { ScheduleTaskModel } from "../../../../../../shared/schedule/model/schedule-task-model";
import { TaskActionPaneModel } from "../../../../../../shared/schedule/model/task-action-pane-model";
import { TaskConditionPaneModel } from "../../../../../../shared/schedule/model/task-condition-pane-model";
import { TaskOptionsPaneModel } from "../../../../../../shared/schedule/model/task-options-pane-model";
import {
   TimeConditionModel,
   TimeConditionType
} from "../../../../../../shared/schedule/model/time-condition-model";
import { ScheduleTaskNamesService } from "../../../../../../shared/schedule/schedule-task-names.service";
import { ScheduleUsersService } from "../../../../../../shared/schedule/schedule-users.service";
import { TimeZoneService } from "../../../../../../shared/schedule/time-zone.service";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { getStoredCondition } from "../../../common/util/schedule-condition.util";
import { NotificationsComponent } from "../../../widget/notifications/notifications.component";
import { RowsProblem } from "./schedule-footer-reason";
import { actionProblem, conditionProblem } from "./schedule-row-validity";
import { TaskOptionsPane } from "./options/task-options-pane.component";
import { TaskActionPane } from "./actions/task-action-pane.component";
import { TaskConditionPane } from "./conditions/task-condition-pane.component";


const NEW_TASKS_URI = "../api/portal/schedule/new";
const CREATE_TASKS_URI = "../api/portal/schedule/create";
const EDIT_TASKS_URI = "../api/portal/schedule/edit";
const SAVE_TASKS_URI = "../api/portal/schedule/save";
const SAVE_TASK_MESSAGE = "_#(js:em.schedule.task.saveSuccess)";
const REMOVE_TASKS_URI = "../api/portal/schedule/remove";

@Component({
    selector: "p-schedule-task-editor",
    templateUrl: "./schedule-task-editor.component.html",
    styleUrls: ["./schedule-task-editor.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, TaskConditionPane, TaskActionPane, TaskOptionsPane, NotificationsComponent]
})
export class ScheduleTaskEditorComponent implements OnInit {
   @ViewChild("notifications") notifications: NotificationsComponent;
   originalModel: ScheduleTaskDialogModel;
   model: ScheduleTaskDialogModel;
   form: UntypedFormGroup;
   selectedTab = "condition";
   conditionListView: boolean;
   returnPath = "";
   newTask: boolean;
   // A new task is not stored on the server until its first save (Bug #85245), so there is
   // nothing to remove when the editor, the browser tab or the page is closed before that.
   private savedOnce = false;
   // what the new task was requested with, sent again when it is created
   private newTaskRequest: PortalNewTaskRequest | null = null;
   private pendingCreate: Promise<unknown> | null = null;
   isSaving: boolean = false;
   // The selected schedule and action, kept here because each pane is destroyed when its tab is left
   // (modern look). Reset when another task loads, kept across a save, clamped to the saved rows.
   conditionIndex = 0;
   actionIndex = 0;
   // Schedules whose start time the user cleared. The model keeps the old time, so this is the only
   // record; it is dropped with the objects when a save returns new ones.
   clearedStartTimes = new WeakSet<ScheduleConditionModel>();
   private lastRowsProblem: RowsProblem | null = null;

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /**
    * The first schedule or action that is not complete (modern look), or null. A plain getter over the
    * model, never a form validator, so nothing changes between the passes of one change detection. The
    * same object is returned while the problem is the same.
    */
   get rowsProblem(): RowsProblem | null {
      let found: RowsProblem | null = null;

      if(this.vizShell && this.model) {
         const context = {
            startTimeEnabled: this.model.startTimeEnabled,
            timeRangeEnabled: this.model.timeRangeEnabled,
            timeRanges: this.model.timeRanges,
            startTimeCleared: (c: ScheduleConditionModel) =>
               this.clearedStartTimes.has(c as TimeConditionModel)
         };
         const conditions = this.model.taskConditionPaneModel?.conditions || [];
         const actions = this.model.taskActionPaneModel?.actions || [];

         for(let i = 0; !found && i < conditions.length; i++) {
            const problem = conditionProblem(conditions[i], context);
            found = problem ? {kind: "condition", index: i, problem} : null;
         }

         for(let i = 0; !found && i < actions.length; i++) {
            const problem = actionProblem(actions[i]);
            found = problem ? {kind: "action", index: i, problem} : null;
         }
      }

      const last = this.lastRowsProblem;

      if(found && last && last.kind === found.kind && last.index === found.index &&
         last.problem === found.problem)
      {
         return last;
      }

      this.lastRowsProblem = found;

      return found;
   }

   /**
    * Whether the Name field is red. Classic: whenever it is invalid. Modern look: an empty name waits
    * until the field has been touched or typed in (a new task opens with it empty); a bad value shows
    * at once. The footer line names the reason either way.
    */
   get nameInvalid(): boolean {
      const control = this.form.controls["name"];

      if(control.valid) {
         return false;
      }

      return !this.vizShell || !control.errors?.["required"] || control.dirty || control.touched;
   }

   constructor(private http: HttpClient,
               private router: Router,
               private route: ActivatedRoute,
               private modalService: NgbModal,
               formBuilder: UntypedFormBuilder,
               private usersService: ScheduleUsersService,
               private timeZoneService: TimeZoneService,
               private scheduleTaskNamesService: ScheduleTaskNamesService)
   {
      this.form = formBuilder.group({
         "name": ["", Validators.compose([FormValidators.required, FormValidators.invalidTaskName])]
      });
      this.form.get("name").valueChanges.forEach(
         (name: string) => this.updateTaskName(name, false)
      );
   }

   ngOnInit(): void {
      this.scheduleTaskNamesService.loadScheduleTaskNames();
      this.route.paramMap.pipe(
         switchMap((params: ParamMap) => {
            this.savedOnce = false;
            this.newTaskRequest = null;

            // A new task is not stored, so it is requested again rather than read by its name,
            // also when the page is reloaded.
            if(this.route.snapshot?.queryParamMap?.get("newTask") == "true") {
               this.newTaskRequest = {
                  parentPath: this.route.snapshot.queryParamMap.get("path") || null,
                  conditionModel: getStoredCondition()
               };

               return this.http.post(NEW_TASKS_URI, this.newTaskRequest);
            }

            const options = {
               params: new HttpParams().set("name", params.get("task"))
            };
            return this.http.get(EDIT_TASKS_URI, options);
         })
      ).subscribe(
         (model: ScheduleTaskDialogModel) => {
            this.model = model;
            // a deep link has no query parameters (Bug #77511)
            const queryParams = this.route.snapshot?.queryParamMap;
            this.returnPath = queryParams?.get("path") || null;
            this.newTask = queryParams?.get("newTask") == "true";
            this.resetConditionListView();
            this.form.patchValue({name: model.label});
            this.model.timeZoneOptions = this.timeZoneService.updateTimeZoneOptions(
               this.model.timeZoneOptions, this.model.taskConditionPaneModel.conditions);
            this.originalModel = Tool.clone(model);
            this.conditionIndex = 0;
            this.actionIndex = 0;

            if(this.newTask) {
               this.model.taskConditionPaneModel.taskDefaultTime = this.model.taskDefaultTime;
            }
            else {
               this.model.taskConditionPaneModel.taskDefaultTime = true;
            }
         },
         (error) => {
            if(error.statusText && error.statusText.toLowerCase() == "forbidden" ||
               error.status == 403)
            {
               ComponentTool.showMessageDialog(
                  this.modalService, "_#(js:Error)",
                  "_#(js:schedule.page.error.noSchedulePermission)");
            }
            else {
               ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                  error.error, {"ok": "OK"}, {backdrop: "static" })
                  .then(() => this.onCloseEditor());
            }

            this.onCloseEditor();
         }
      );
   }

   private getRemoveTaskModel(): ScheduleTaskModel {
      const idx = this.model.name.indexOf(":");
      const owner: IdentityId = idx > -1 ?
         {name: this.model.name.substring(0, idx), orgID: null} : {name: "", orgID: ""};
      return <ScheduleTaskModel> {
         name: this.model.name,
         label: this.model.label,
         description: "",
         owner: owner,
         schedule: "",
         editable: true,
         removable: true,
         enabled: true
      };
   }

   selectTab(tab: "condition" | "action" | "options"): void {
      if(tab === "action" && this.model?.internalTask) {
         return;
      }

      this.selectedTab = tab;

      if(tab === "condition") {
         this.resetConditionListView();
      }
   }

   /**
    * Keyboard support for the tab list: ArrowLeft/ArrowRight/Home/End move the focus between the
    * enabled tabs (roving tabindex); Enter and Space activate the focused tab.
    */
   onTabKeydown(event: KeyboardEvent, tab: "condition" | "action" | "options"): void {
      const tabs: ("condition" | "action" | "options")[] =
         this.model?.internalTask ? ["condition", "options"] : ["condition", "action", "options"];
      let index = tabs.indexOf(tab);
      let target = -1;

      switch(event.key) {
      case "ArrowRight":
         target = (index + 1) % tabs.length;
         break;
      case "ArrowLeft":
         target = (index - 1 + tabs.length) % tabs.length;
         break;
      case "Home":
         target = 0;
         break;
      case "End":
         target = tabs.length - 1;
         break;
      case "Enter":
      case " ":
         event.preventDefault();
         this.selectTab(tab);
         return;
      default:
         return;
      }

      event.preventDefault();
      const list = (event.currentTarget as HTMLElement).closest("[role=tablist]");
      const element = list?.querySelector<HTMLElement>(`[data-tab="${tabs[target]}"]`);
      element?.focus();
   }

   resetConditionListView(): void {
      // the modern look shows the schedules in a list under the editor, never as a screen of their own
      this.conditionListView = !this.vizShell && !!this.model &&
         this.model.taskConditionPaneModel.conditions.length > 1;
   }

   updateTaskName(taskName: string, external: boolean = true): void {
      this.model.label = taskName;

      if(external) {
         this.form.patchValue({"name": taskName});
      }
   }

   updateOldTaskName(taskName: string, external: boolean = true): void {
      this.notifications.success(SAVE_TASK_MESSAGE);
      let oldName = this.model.name;

      if(oldName == null || oldName.indexOf(":") == -1) {
         this.model.name = taskName;
      }
      else if(external) {
         this.form.patchValue({"name": taskName});
      }

      // The panes call this after a save, once the baseline was cloned from the response. Keep
      // the baseline's identity in step with what is now shown, so a response whose label or
      // name differs from the posted one is not reported as an unsaved change (Bug #79750).
      if(this.originalModel && this.model) {
         this.originalModel.name = this.model.name;
         this.originalModel.label = this.model.label;
      }
   }

   updateConditionModel(event: TaskConditionPaneModel): void {
      this.originalModel.taskConditionPaneModel = Tool.clone(event);
   }

   updateActionModel(event: TaskActionPaneModel): void {
      this.originalModel.taskActionPaneModel = Tool.clone(event);
   }

   updateOptionsModel(event: TaskOptionsPaneModel): void {
      this.originalModel.taskOptionsPaneModel = Tool.clone(event);
   }

   saveTask = () => {
      // a second Save while the task is being created would be refused as a duplicate name
      if(this.pendingCreate) {
         return this.pendingCreate;
      }

      this.isSaving = true;
      let taskName: string = this.model.label;

      const model: ScheduleTaskEditorModel = {
         taskName: taskName,
         oldTaskName: this.model.name,
         conditions: this.model.taskConditionPaneModel.conditions,
         actions: this.model.taskActionPaneModel.actions,
         options: this.model.taskOptionsPaneModel,
         itemsIdentified: true
      };

      const create = this.newTask && !this.savedOnce;
      const request = create ?
         this.http.post<ScheduleTaskDialogModel>(CREATE_TASKS_URI,
            {...this.newTaskRequest, task: model}) :
         this.http.post<ScheduleTaskDialogModel>(SAVE_TASKS_URI, model);

      const saved = new Promise((resolve) => request
         .toPromise()
         .then((m) => {
            this.model = m;
            // the saved task may have fewer rows: keep the selection on a row that exists
            this.conditionIndex = Math.max(0, Math.min(this.conditionIndex,
               (m.taskConditionPaneModel?.conditions?.length ?? 1) - 1));
            this.actionIndex = Math.max(0, Math.min(this.actionIndex,
               (m.taskActionPaneModel?.actions?.length ?? 1) - 1));
            this.model.timeZoneOptions = this.timeZoneService.updateTimeZoneOptions(
               this.model.timeZoneOptions, this.model.taskConditionPaneModel.conditions);
            this.updateConditionModel(m.taskConditionPaneModel);
            this.updateActionModel(m.taskActionPaneModel);
            this.updateOptionsModel(m.taskOptionsPaneModel);
            this.saveSuccess();

            resolve(m);
      }).catch((error: any) => {
            this.isSaving = false;
            ComponentTool.showConfirmDialog(this.modalService, "_#(js:Error)",
               error.error.message || error.error, {"ok": "OK"});
         })
         .finally(() => {
            this.isSaving = false;
            this.pendingCreate = null;
         }));

      if(create) {
         this.pendingCreate = saved;
      }

      return saved;
   };

   onCloseEditor(): void {
      if(this.returnPath != null && this.returnPath != "/") {
         this.router.navigate(["/portal/tab/schedule/tasks"], {queryParams: { path: this.returnPath}});
      }
      else {
         this.router.navigate(["/portal/tab/schedule/tasks"]);
      }
   }

   saveSuccess() {
      this.savedOnce = true;

      // Bug #85245, the saved task is no longer a new one: a reload, Back or a bookmark of this
      // address must not open another blank task.
      if(this.newTask && this.router && this.route) {
         this.router.navigate([], {
            relativeTo: this.route,
            queryParams: {newTask: null},
            queryParamsHandling: "merge",
            replaceUrl: true
         });
      }

      this.notifications.success(SAVE_TASK_MESSAGE);
      // The baseline must be an independent copy: the panes edit this.model in place, so an
      // alias would make every later edit invisible to scheduleSaveGuard (Bug #79750).
      this.originalModel = Tool.clone(this.model);
   }

   get executeAsGroup(): boolean {
      const taskOption = this.model.taskOptionsPaneModel;
      return !!taskOption.idName && taskOption.idType == 1;
   }

   onCancelTask() {
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)",
         "_#(js:portal.schedule.cancel.confirm)").then(
         (result: string) => {
            if(result === "ok") {
               // nothing is stored before the first save, so there is nothing to remove
               if(this.newTask && !this.savedOnce) {
                  this.originalModel = this.model;
                  this.onCloseEditor();
                  return;
               }

               const taskModel = this.getRemoveTaskModel();
               this.http.post(REMOVE_TASKS_URI, [taskModel]).subscribe(
                  () => {
                     this.originalModel = this.model;
                     this.onCloseEditor();
                  },
                  (error) => {
                     ComponentTool.showHttpError("_#(js:em.schedule.task.removeFailed)",
                        error, this.modalService);
                  });
            }
         });
   }
}
