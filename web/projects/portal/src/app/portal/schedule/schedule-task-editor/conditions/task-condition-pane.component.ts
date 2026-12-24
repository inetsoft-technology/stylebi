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
import { Subscription } from "rxjs";
import { HttpClient, HttpParams } from "@angular/common/http";
import {
   AfterViewInit,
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
   ViewChild
} from "@angular/core";
import { UntypedFormArray, UntypedFormControl, UntypedFormGroup, ValidationErrors, ValidatorFn, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbDateStruct, NgbModal, NgbTimeStruct, NgbTimepicker, NgbInputDatepicker, NgbDatepicker, NgbDatepickerMonth } from "@ng-bootstrap/ng-bootstrap";

import dayjs from "dayjs";
import utc from "dayjs/plugin/utc";
import { CompletionConditionModel } from "../../../../../../../shared/schedule/model/completion-condition-model";
import { ScheduleConditionModel } from "../../../../../../../shared/schedule/model/schedule-condition-model";
import { ScheduleTaskDialogModel } from "../../../../../../../shared/schedule/model/schedule-task-dialog-model";
import { TaskConditionPaneModel } from "../../../../../../../shared/schedule/model/task-condition-pane-model";
import {
   TimeConditionModel,
   TimeConditionType,
   TimeRange
} from "../../../../../../../shared/schedule/model/time-condition-model";
import { TimeZoneModel } from "../../../../../../../shared/schedule/model/time-zone-model";
import { ScheduleTaskNamesService } from "../../../../../../../shared/schedule/schedule-task-names.service";
import { TimeZoneService } from "../../../../../../../shared/schedule/time-zone.service";
import { FormValidators } from "../../../../../../../shared/util/form-validators";
import { NameLabelTuple } from "../../../../../../../shared/util/name-label-tuple";
import { Tool } from "../../../../../../../shared/util/tool";
import { ComponentTool } from "../../../../common/util/component-tool";
import { LocalStorage } from "../../../../common/util/local-storage.util";
import {
   getStoredCondition,
   storeCondition
} from "../../../../common/util/schedule-condition.util";
import { StartTimeData } from "../../../../widget/schedule/start-time-data";
import { GuiTool } from "../../../../common/util/gui-tool";
import {
   paneFooterReason,
   RowsProblem,
   rowsProblemReason,
   taskNameReason
} from "../schedule-footer-reason";
import { ScheduleRowItem, ScheduleRowList, stableRows } from "../schedule-row-list/schedule-row-list.component";
import {
   conditionSummary,
   ConditionSummaryContext,
   defaultSummaryLabels,
   fillTemplate
} from "../schedule-row-summary";
import { conditionProblem, ConditionValidityContext } from "../schedule-row-validity";
import { EditableTableComponent } from "../editable-table/editable-table.component";
import { StartTimeEditor } from "../../../../widget/schedule/start-time-editor.component";
import { NgIf, NgFor, NgSwitch, NgSwitchCase, NgTemplateOutlet } from "@angular/common";
import { CustomSelectOption, CustomSelectComponent } from "../../../../widget/custom-select/custom-select.component";

import { NumberStepperComponent } from "../../../../widget/number-stepper/number-stepper.component";
const TASK_URI = "../api/portal/schedule/task/condition";
const TZ_STORAGE_KEY: string = "inetsoft_conditionServerTimeZone";

dayjs.extend(utc);

@Component({
    selector: "task-condition-pane",
    templateUrl: "./task-condition-pane.component.html",
    styleUrls: ["./task-condition-pane.component.scss"],
    imports: [NgIf, NgFor, NgSwitch, NgSwitchCase, NgTemplateOutlet, ScheduleRowList, FormsModule, ReactiveFormsModule, StartTimeEditor, NgbTimepicker, NgbInputDatepicker, NgbDatepickerMonth, EditableTableComponent, CustomSelectComponent, NumberStepperComponent]
})
export class TaskConditionPane implements OnInit, OnChanges, AfterViewInit, OnDestroy {
   private formStatusSub: Subscription;
   private redrawQueued = false;
   private destroyed = false;

   ngOnDestroy(): void {
      this.destroyed = true;
      this.formStatusSub?.unsubscribe();
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /** The modern look's footer line of the edit view: why Save is disabled, or null while it is enabled. */
   get footerReason(): string | null {
      if(!this.form || !this.parentForm) {
         return null;
      }

      if(this.form.valid && this.parentForm.valid) {
         // the first incomplete row of the task (null in the Classic look)
         return rowsProblemReason(this.rowsProblem, "condition");
      }

      return paneFooterReason(this.parentForm, this.form, {
         startTime: "_#(js:Start Time)",
         endTime: "_#(js:End Time)",
         interval: "_#(js:Interval)",
         weekdays: "_#(js:Weekdays)",
         months: "_#(js:Months)",
         dayOfMonth: "_#(js:Day)",
         weekOfMonth: "_#(js:Week)",
         dayOfWeek: "_#(js:Day)",
         date: "_#(js:Date)",
         task: "_#(js:Run after)"
      });
   }

   /**
    * Whether a control's error is shown. The modern look waits until the field has been touched
    * or edited when it is required but empty, so a pane never opens in an error state (Bug
    * #85256); a bad value shows at once, and Classic shows every error at once, as
    * before. kinds limits it to the named validator errors.
    */
   showFieldError(name: string, kinds?: string[]): boolean {
      const control = this.form?.controls?.[name];

      if(!control || !control.errors || (kinds && !kinds.some(k => !!control.errors[k]))) {
         return false;
      }

      if(!this.vizShell || control.touched || control.dirty) {
         return true;
      }

      // a bad value is flagged at once; only a required-but-empty field waits for interaction
      return Object.keys(control.errors).some(k => !TaskConditionPane.EMPTY_ERRORS.includes(k));
   }

   /** Validator errors that mean "nothing entered yet" and wait for the field to be touched. */
   private static readonly EMPTY_ERRORS =
      ["required", "noCheckboxSelected", "timeIsNull", "validStartTimeData"];

   /** The start-after-end error of the hourly form: a bad value, so shown at once. */
   showTimeOrderError(): boolean {
      return !!this.form && !!this.form.getError("timeNotChronological");
   }

   /** The id of the one-line error under a field. */
   errorId(name: string): string {
      return "task-condition-error-" + (name === "weekOfMonth" ? "dayOfWeek" : name);
   }

   /** aria-invalid of a field in the modern look while its error shows. */
   invalidAttr(name: string): string | null {
      return this.vizShell && this.showFieldError(name) ? "true" : null;
   }

   /** aria-describedby of a field in the modern look while its error shows. */
   describedBy(name: string): string | null {
      return this.vizShell && this.showFieldError(name) ? this.errorId(name) : null;
   }

   /** The modern look's one-line reason why the Time Zone control is disabled, or null. */
   get timeZoneReason(): string | null {
      if(!this.vizShell || !this.form?.get("timeZone")?.disabled) {
         return null;
      }

      return this.serverTimeZone ? "_#(js:schedule.condition.timeZone.server)"
         : "_#(js:schedule.condition.timeZone.timeRange)";
   }

   /** Whether Save is disabled: the form, the Name, or any row of the task is incomplete. */
   get saveDisabled(): boolean {
      return !this.form.valid || !this.parentForm.valid || !!this.rowsProblem;
   }

   /** The modern look's footer line of the Multiple Schedules view. */
   get listFooterReason(): string | null {
      return this.parentForm?.invalid
         ? (taskNameReason(this.parentForm) || "_#(js:schedule.page.fixFields)") : null;
   }

   private readonly defaultYearWindow: number = 10;
   @Input() oldTaskName: string;
   @Input() taskName: string;
   @Input() timeZone: string;
   @Input() isSaving: boolean = false;
   @Input() timeZoneOptions: TimeZoneModel[];
   @Input() taskDefaultTimeProperty: boolean; // Indicates the value of the sree property
   @Input() parentForm: UntypedFormGroup;
   @Input() listView: boolean = false;
   @Input() timeRanges: TimeRange[] = [];
   @Input() startTimeEnabled = true;
   @Input() timeRangeEnabled = true;
   @Input() newTask: boolean;
   @Input() saveTask: () => Promise<any>;
   /** The first incomplete row of the task, or null; set by the editor in the modern look. */
   @Input() rowsProblem: RowsProblem | null = null;
   /** Schedules whose start time the user cleared; owned by the editor so it survives tab switches. */
   @Input() clearedStartTimes: WeakSet<ScheduleConditionModel> = new WeakSet<ScheduleConditionModel>();
   /** The selected row, kept by the editor across tab switches and saves (modern look). */
   @Input() set selectedIndex(value: number) {
      const before = this.conditionIndex;

      if(value != null && value >= 0) {
         this.conditionIndex = value;
      }

      this.clampIndex();

      // a change from outside after the form exists loads that row; the pane's own selection comes
      // back here unchanged and does nothing
      if(this.vizShell && this.form && this.conditionIndex !== before &&
         this._model?.conditions?.length > this.conditionIndex)
      {
         this.loadRow(this.conditionIndex);
      }
   }
   @Output() selectedIndexChange = new EventEmitter<number>();
   @ViewChild(ScheduleRowList) rowList: ScheduleRowList;
   @Output() loaded = new EventEmitter<ScheduleTaskDialogModel>();
   @Output() updateTaskName = new EventEmitter<string>();
   @Output() listViewChanged = new EventEmitter<boolean>();
   @Output() closeEditor = new EventEmitter<TaskConditionPaneModel>();
   @Output() cancelTask = new EventEmitter();
   @Output() showMessage: EventEmitter<string> = new EventEmitter<string>();

   @Input()
   get model(): TaskConditionPaneModel {
      return this._model;
   }

   set model(value: TaskConditionPaneModel) {
      this._model = value;

      if(!!value) {
         this.serverTimeZoneOffset = value.timeZoneOffset;
         this.serverTimeZoneId = value.serverTimeZoneId;
      }

      if(!value || !value.conditions || value.conditions.length == 0) {
         this.conditionIndex = -1;
      }
      else if(this.vizShell && this.conditionIndex > value.conditions.length - 1) {
         // a save may return fewer rows: keep the selection on a row that exists
         this.conditionIndex = value.conditions.length - 1;

         if(this.form) {
            this.loadRow(this.conditionIndex);
         }
      }
   }

   private clampIndex(): void {
      const conditions = this._model?.conditions;

      if(this.vizShell && conditions && conditions.length > 0 &&
         this.conditionIndex > conditions.length - 1)
      {
         this.conditionIndex = conditions.length - 1;
      }
   }

   allOptions = [
      { label: "_#(js:Daily)", value: TimeConditionType.EVERY_DAY },
      { label: "_#(js:Weekly)", value: TimeConditionType.EVERY_WEEK },
      { label: "_#(js:Monthly)", value: TimeConditionType.EVERY_MONTH },
      { label: "_#(js:Hourly)", value: TimeConditionType.EVERY_HOUR },
      { label: "_#(js:Custom)", value: "UserCondition" },
      { label: "_#(js:Run Once)", value: TimeConditionType.AT },
      { label: "_#(js:Chained)",  value: "CompletionCondition" }

   ];
   enabledOptions = [];

   weekdays: string[] = [
      "_#(js:Sunday)",
      "_#(js:Monday)",
      "_#(js:Tuesday)",
      "_#(js:Wednesday)",
      "_#(js:Thursday)",
      "_#(js:Friday)",
      "_#(js:Saturday)"
   ];
   monthDays: string[] = [
      "_#(js:1st)",
      "_#(js:2nd)",
      "_#(js:3rd)",
      "_#(js:4th)",
      "_#(js:5th)",
      "_#(js:6th)",
      "_#(js:7th)",
      "_#(js:8th)",
      "_#(js:9th)",
      "_#(js:10th)",
      "_#(js:11th)",
      "_#(js:12th)",
      "_#(js:13th)",
      "_#(js:14th)",
      "_#(js:15th)",
      "_#(js:16th)",
      "_#(js:17th)",
      "_#(js:18th)",
      "_#(js:19th)",
      "_#(js:20th)",
      "_#(js:21st)",
      "_#(js:22nd)",
      "_#(js:23rd)",
      "_#(js:24th)",
      "_#(js:25th)",
      "_#(js:26th)",
      "_#(js:27th)",
      "_#(js:28th)",
      "_#(js:29th)",
      "_#(js:Day before last day)",
      "_#(js:Last day of month)"
   ];
   daysOfMonthNum: number[] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17,
      18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29,
      TimeConditionType.LAST_DAY_OF_MONTH - 1, TimeConditionType.LAST_DAY_OF_MONTH];
   monthWeeks: string[] = [
      "_#(js:1st)",
      "_#(js:2nd)",
      "_#(js:3rd)",
      "_#(js:4th)",
      "_#(js:5th)"
   ];
   months: string[] = [
      "_#(js:January)",
      "_#(js:February)",
      "_#(js:March)",
      "_#(js:April)",
      "_#(js:May)",
      "_#(js:June)",
      "_#(js:July)",
      "_#(js:August)",
      "_#(js:September)",
      "_#(js:October)",
      "_#(js:November)",
      "_#(js:December)"
   ];
   defaultDayOfMonth: number = this.daysOfMonthNum[0];
   defaultWeekOfMonth: number = 1;
   defaultDayOfWeek: number = 1;

   private _model: TaskConditionPaneModel;
   private conditionIndex: number = 0;
   public TimeConditionType = TimeConditionType;

   selectedOption: any = this.allOptions[0].value;
   selectedConditions: number[] = [];

   date: NgbDateStruct;
   private _startTime: NgbTimeStruct;
   private startTimeData: StartTimeData;
   endTime: NgbTimeStruct;

   timeZoneName: string;
   serverTimeZone: boolean = false;
   private serverTimeZoneOffset = 0;
   private serverTimeZoneId: string;
   localTimeZoneOffset = 0;
   localTimeZoneId: string;
   localTimeZoneLabel: string;

   private readonly COPY_OF_PREFIX = "_#(js:Copy of) ";
   private readonly summaryLabels = defaultSummaryLabels();
   private _rowItems: ScheduleRowItem[] = [];
   private readonly changeDetector = inject(ChangeDetectorRef);
   private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

   get startTime(): NgbTimeStruct {
      return this._startTime;
   }

   set startTime(startTime: NgbTimeStruct) {
      this._startTime = this.model.taskDefaultTime !== false ? startTime : null;
   }

   form: UntypedFormGroup = null;

   // keep track of the values for each condition type
   chainedCondition: CompletionConditionModel;
   dailyCondition: TimeConditionModel;
   weeklyCondition: TimeConditionModel;
   monthlyCondition: TimeConditionModel;
   hourlyCondition: TimeConditionModel;
   runOnceCondition: TimeConditionModel;

   allTasks: NameLabelTuple[] = [];

   get showMeridian(): boolean {
      return this.model && this.model.twelveHourSystem;
   }

   get timeZoneSelectOptions(): CustomSelectOption<string>[] {
      return (this.timeZoneOptions || []).map((tz) => ({
         value: tz.timeZoneId,
         label: `${tz.hourOffset} ${tz.label}`,
         title: tz.timeZoneId
      }));
   }

   get monthDaySelectOptions(): CustomSelectOption<number>[] {
      return this.monthDays.map((day, index) => ({
         value: this.daysOfMonthNum[index],
         label: day
      }));
   }

   get monthWeekSelectOptions(): CustomSelectOption<number>[] {
      return this.monthWeeks.map((week, index) => ({
         value: index + 1,
         label: week
      }));
   }

   getMonthSelectOptions(datepicker: NgbDatepicker): CustomSelectOption<number>[] {
      const displayed = this.getDisplayedMonth(datepicker);

      return this.getAvailableMonths(datepicker, displayed.year).map((month) => ({
         value: month,
         label: datepicker.i18n.getMonthShortName(month, displayed.year)
      }));
   }

   getYearSelectOptions(datepicker: NgbDatepicker): CustomSelectOption<number>[] {
      const displayed = this.getDisplayedMonth(datepicker);
      const minYear = datepicker.state.minDate?.year ?? displayed.year - this.defaultYearWindow;
      const maxYear = datepicker.state.maxDate?.year ?? displayed.year + this.defaultYearWindow;
      const options: CustomSelectOption<number>[] = [];

      for(let year = minYear; year <= maxYear; year++) {
         options.push({
            value: year,
            label: datepicker.i18n.getYearNumerals(year)
         });
      }

      return options;
   }

   selectMonth(datepicker: NgbDatepicker, month: number): void {
      const displayed = this.getDisplayedMonth(datepicker);
      datepicker.navigateTo({ year: displayed.year, month, day: 1 });
   }

   selectYear(datepicker: NgbDatepicker, year: number): void {
      const displayed = this.getDisplayedMonth(datepicker);
      const availableMonths = this.getAvailableMonths(datepicker, year);
      const month = availableMonths.includes(displayed.month) ? displayed.month : availableMonths[0];

      datepicker.navigateTo({ year, month, day: 1 });
   }

   navigateMonth(datepicker: NgbDatepicker, offset: number): void {
      const displayed = this.getDisplayedMonth(datepicker);
      let year = displayed.year;
      let month = displayed.month + offset;

      while(month < 1) {
         month += 12;
         year--;
      }

      while(month > 12) {
         month -= 12;
         year++;
      }

      const minDate = datepicker.state.minDate;
      const maxDate = datepicker.state.maxDate;

      if(minDate && (year < minDate.year || year === minDate.year && month < minDate.month)) {
         year = minDate.year;
         month = minDate.month;
      }

      if(maxDate && (year > maxDate.year || year === maxDate.year && month > maxDate.month)) {
         year = maxDate.year;
         month = maxDate.month;
      }

      datepicker.navigateTo({ year, month, day: 1 });
   }

   canNavigateMonth(datepicker: NgbDatepicker, offset: number): boolean {
      const displayed = this.getDisplayedMonth(datepicker);
      const minDate = datepicker.state.minDate;
      const maxDate = datepicker.state.maxDate;
      let year = displayed.year;
      let month = displayed.month + offset;

      while(month < 1) {
         month += 12;
         year--;
      }

      while(month > 12) {
         month -= 12;
         year++;
      }

      if(minDate && (year < minDate.year || year === minDate.year && month < minDate.month)) {
         return false;
      }

      if(maxDate && (year > maxDate.year || year === maxDate.year && month > maxDate.month)) {
         return false;
      }

      return true;
   }

   get weekdaySelectOptions(): CustomSelectOption<number>[] {
      return this.weekdays.map((day, index) => ({
         value: index + 1,
         label: day
      }));
   }

   get completionTaskSelectOptions(): CustomSelectOption<string>[] {
      return (this.allTasks || [])
         .filter((task) => task.name !== this.taskName)
         .map((task) => ({
            value: task.name,
            label: TaskConditionPane.readableTaskLabel(task.label)
         }));
   }

   /**
    * The label of a task in the Chained list (Bug #85261): a system task's internal name
    * "INETSOFT_SYSTEM:__asset file backup__" shows as "asset file backup". The stored value is
    * the task name and is not changed; other labels are returned as they are.
    */
   static readableTaskLabel(label: string): string {
      if(!label || !label.startsWith("INETSOFT_SYSTEM:")) {
         return label;
      }

      const name = label.substring("INETSOFT_SYSTEM:".length);
      const wrapped = /^__(.+)__$/.exec(name);

      return wrapped ? wrapped[1] : name;
   }

   constructor(private http: HttpClient,
               private modalService: NgbModal,
               private timeZoneService: TimeZoneService,
               private scheduleTaskNamesService: ScheduleTaskNamesService)
   {
   }

   get condition(): ScheduleConditionModel {
      let conditionsLength = this.model.conditions.length;
      let defaultEmptyCondition: ScheduleConditionModel = {
         label: null,
         conditionType: "CompletionCondition"
      };

      if(this.conditionIndex == -1 && this.model.conditions && conditionsLength > 0) {
         return this.model.conditions[conditionsLength - 1];
      }

      if(this.model.conditions && conditionsLength > this.conditionIndex &&
         conditionsLength > 0)
      {
         return this.model.conditions[this.conditionIndex];
      }

      // the modern look keeps the index on a row that exists, and never adds a row by reading
      if(this.vizShell && conditionsLength > 0) {
         return this.model.conditions[conditionsLength - 1];
      }

      this.model.conditions.push(defaultEmptyCondition);

      return defaultEmptyCondition;
   }

   set condition(value: ScheduleConditionModel) {
      if(this.model.conditions) {
         this.conditionIndex = Math.max(0, this.conditionIndex);

         for(let i = this.model.conditions.length; i < this.conditionIndex + 1; i++) {
            this.model.conditions.push(null);
         }

         this.model.conditions[this.conditionIndex] = value;
      }
      else {
         this.model.conditions = [];

         for(let i = 0; i < this.conditionIndex - 1; i++) {
            this.model.conditions.push(null);
         }

         this.model.conditions.push(value);
      }
   }

   get timeCondition(): TimeConditionModel {
      return this.condition as TimeConditionModel;
   }

   get completionCondition(): CompletionConditionModel {
      return this.condition as CompletionConditionModel;
   }

   get conditionNames(): string[] {
      return !this.model.conditions ? [] :
         this.model.conditions.map(a => this.describeCondition(a));
   }

   /**
    * A readable sentence for a time condition of the Multiple Schedules list, built from the
    * edited model so that it is right before the first save, and shows the time, the time zone
    * and every selected day (Bug #85250). Other conditions keep their label.
    */
   describeCondition(condition: ScheduleConditionModel): string {
      if(!condition || !this.isTimeCondition(condition) ||
         (condition as TimeConditionModel).type == null)
      {
         return condition?.label;
      }

      const c = condition as TimeConditionModel;
      const type = c.type;
      const pad = (n: number) => (n == null ? 0 : n).toString().padStart(2, "0");
      const time = (h: number, m: number) => `${pad(h)}:${pad(m)}`;
      const names = (list: number[], base: number, all: string[]) =>
         (list || []).slice().sort((a, b) => a - b)
            .map(i => all[i - base]).filter(n => !!n).join(", ");
      const parts: string[] = [];
      const option = this.allOptions.find(o => o.value === type);
      parts.push(option ? option.label : c.label);

      if(type === TimeConditionType.AT) {
         parts.push(c.date ? new Date(c.date).toLocaleDateString() : "");
      }

      parts.push(type === TimeConditionType.EVERY_HOUR ?
         `${time(c.hour, c.minute)} - ${time(c.hourEnd, c.minuteEnd)}` : time(c.hour, c.minute));
      const zone = c.timeZoneLabel || c.timeZone;

      if(zone) {
         parts[parts.length - 1] += ` (${zone})`;
      }

      if(type === TimeConditionType.EVERY_DAY) {
         if(c.weekdayOnly) {
            parts.push("_#(js:em.scheduler.timeCondition.weekday)");
         }
         else if(c.interval > 0) {
            parts.push(Tool.formatCatalogString(
               "_#(js:em.scheduler.timeCondition.daysInterval)", [c.interval]));
         }
      }
      else if(type === TimeConditionType.EVERY_WEEK || type === TimeConditionType.EVERY_HOUR) {
         parts.push(names(c.daysOfWeek, 1, this.weekdays));
         const n = type === TimeConditionType.EVERY_WEEK ? c.interval : c.hourlyInterval;

         if(n > 0) {
            parts.push(Tool.formatCatalogString(type === TimeConditionType.EVERY_WEEK ?
               "_#(js:em.scheduler.timeCondition.weeksInterval)" :
               "_#(js:em.scheduler.timeCondition.hourlyInterval)", [n]));
         }
      }
      else if(type === TimeConditionType.EVERY_MONTH) {
         if(c.monthlyDaySelected) {
            const i = this.daysOfMonthNum.indexOf(c.dayOfMonth);
            parts.push(i >= 0 ? this.monthDays[i] : "");
         }
         else {
            parts.push(`${this.monthWeeks[(c.weekOfMonth || 1) - 1] || ""} ` +
               `${this.weekdays[(c.dayOfWeek || 1) - 1] || ""}`);
         }

         parts.push(names(c.monthsOfYear, 0, this.months));
      }

      return parts.filter(p => !!p && !!p.trim()).join(", ");
   }

   get formStartTimeData(): StartTimeData {
      return this.startTimeData;
   }

   set formStartTimeData(value: StartTimeData) {
      this.onStartTimeDataChanged(value);
   }

   get formStartTime(): NgbTimeStruct {
      return this.startTime;
   }

   set formStartTime(value: NgbTimeStruct) {
      this.userSetStartTime(value);
   }

   get formEndTime(): NgbTimeStruct {
      return this.endTime;
   }

   set formEndTime(value: NgbTimeStruct) {
      this.setEndTime(value);
      this.updateEndTime();
   }

   get formDate(): NgbDateStruct {
      return this.date;
   }

   set formDate(value: NgbDateStruct) {
      this.dateChange(value);
   }

   ngOnInit(): void {
      this.scheduleTaskNamesService.getAllTasks().subscribe((allTasks) => {
         if(!!allTasks) {
            this.allTasks = allTasks.filter((val) => val.name != this.oldTaskName);

            if(this.selectedOption == "CompletionCondition") {
               let taskName = (<CompletionConditionModel>this.condition).taskName;

               if(!taskName || !this.allTasks.find(task => task.name == taskName))
               {
                  (<CompletionConditionModel>this.condition).taskName =
                     this.allTasks.length > 0 ? this.allTasks[0].name : null;
               }
            }
         }
      });

      if(!this.date) {
         const date = new Date();
         this.date = <NgbDateStruct> {
            day: date.getUTCDate(),
            month: date.getUTCMonth() + 1,
            year: date.getUTCFullYear()
         };
      }

      if(!this.model.taskDefaultTime) {
         this.setStartTime(null);
         this.markStartTime(false);
      }

      if(this.model.userDefinedClasses.length == 0) {
         this.allOptions.splice(4, 1);
      }

      this.initConditions();
      this.initTimeZone();
      this.updateValues();

      this.enabledOptions = this.allOptions.filter((option) =>
         this.startTimeEnabled || option.value !== TimeConditionType.AT &&
         option.value !== TimeConditionType.EVERY_HOUR);
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(!!changes.listView && !changes.listView.currentValue && !changes.listView.firstChange) {
         this.addCondition();
      }
   }

   ngAfterViewInit(): void {
      // back on the tab: the selected row is in view (nearest)
      this.rowList?.scrollSelectedIntoView();
   }

   private getDisplayedMonth(datepicker: NgbDatepicker): NgbDateStruct {
      const displayedMonth: any = datepicker.state.months?.[0];
      return displayedMonth?.firstDate ?? displayedMonth ?? datepicker.state.firstDate ?? this.date;
   }

   private getAvailableMonths(datepicker: NgbDatepicker, year: number): number[] {
      const minDate = datepicker.state.minDate;
      const maxDate = datepicker.state.maxDate;
      const startMonth = minDate && minDate.year === year ? minDate.month : 1;
      const endMonth = maxDate && maxDate.year === year ? maxDate.month : 12;
      const months: number[] = [];

      for(let month = startMonth; month <= endMonth; month++) {
         months.push(month);
      }

      return months;
   }

   private updateStartTime(): void {
      if((<TimeConditionModel>this.condition).type != TimeConditionType.AT) {
         this.startTime = this.toDisplayTime({
            hour: (<TimeConditionModel> this.condition).hour,
            minute: (<TimeConditionModel> this.condition).minute,
            second: (<TimeConditionModel> this.condition).second
         });
      }
      else {
         const time: number = (<TimeConditionModel> this.condition).date;
         const date = dayjs(time).utcOffset((this.currentTimeZoneOffset || 0) / 60000);

         this.startTime = {
            hour: date.hour(),
            minute: date.minute(),
            second: date.second()
         };
      }
   }

   private updateStartTimeData(): void {
      const range = ((<TimeConditionModel> this.condition).timeRange);
      const selected = !range && this.startTimeEnabled;
      const defaultTimeRange = this.timeRanges.length ? this.timeRanges[0] : null;
      this.startTimeData = {
         startTime: this.startTime,
         timeRange: range || defaultTimeRange,
         startTimeSelected: selected,
         valid: selected && !!this.startTime || !!(range || defaultTimeRange)
      };

      if(this.selectedOption !== TimeConditionType.AT && this.selectedOption !== TimeConditionType.EVERY_HOUR) {
         this.form?.controls["startTime"]?.setValue(this.formStartTimeData);
      }
   }

   private userSetStartTime(time: NgbTimeStruct): void {
      this.setStartTime(time);
      this.model.taskDefaultTime = !!time;
      this.markStartTime(!!time);
      this.form?.controls["startTime"]?.setValue(time,
         {emitEvent: false, emitModelToViewChange: false});
   }

   private onStartTimeDataChanged(data: StartTimeData): void {
      if(data) {
         if(data.startTimeSelected) {
            this.setStartTime(data.startTime);
            (<TimeConditionModel> this.condition).timeRange = null;

            if(!this.serverTimeZone) {
               this.form.get("timeZone").enable();
            }
         }
         else {
            this.setStartTime(data.startTime);
            (<TimeConditionModel> this.condition).timeRange = data.timeRange;
            this.form.get("timeZone").disable();
         }
      }
      else {
         this.setStartTime(null);
         (<TimeConditionModel> this.condition).timeRange = null;
      }

      if(!Tool.isEquals(this.startTimeData, data)) {
         this.startTimeData = data;
         this.model.taskDefaultTime = !!data && data.valid;
      }

      // an hourly condition has its own start and end times; the start-time control is not shown for
      // it, so its blank value is not a cleared start time
      const hourly = (<TimeConditionModel> this.condition)?.type === TimeConditionType.EVERY_HOUR;
      this.markStartTime(hourly || !!data && (!data.startTimeSelected || !!data.startTime));
   }

   /**
    * Records whether the current row's start time is blank on the form. The model keeps the old hour
    * and minute when a start time is cleared, so the mark is the only record; the row's summary and
    * status read it, so they never show a time the form shows blank.
    */
   private markStartTime(hasTime: boolean): void {
      const condition = this.condition;

      if(!this.isTimeCondition(condition)) {
         return;
      }

      if(hasTime) {
         this.clearedStartTimes.delete(condition as TimeConditionModel);
      }
      else {
         this.clearedStartTimes.add(condition as TimeConditionModel);
      }
   }

   /**
    * The start-time flag of the row about to be shown (modern look): a row the user cleared shows no
    * time; a row with a real time shows it even when the site property is off; a new row follows
    * the property.
    */
   private applyStartFlag(fresh: boolean): void {
      const condition = this.condition;

      if(!this.isTimeCondition(condition)) {
         return;
      }

      const c = condition as TimeConditionModel;
      let flag: boolean;

      if(fresh) {
         flag = this.taskDefaultTimeProperty !== false;
      }
      else if(this.clearedStartTimes.has(c)) {
         flag = false;
      }
      else {
         flag = !!c.timeRange || c.type === TimeConditionType.AT || c.hour != null && c.hour >= 0;
      }

      this.model.taskDefaultTime = flag;
      this.markStartTime(flag);
   }

   private setStartTime(time: NgbTimeStruct): void {
      if(time && (<TimeConditionModel> this.condition).type != TimeConditionType.AT) {
         const storedTime = this.toStoredTime(time);
         (<TimeConditionModel> this.condition).hour = storedTime.hour;
         (<TimeConditionModel> this.condition).minute = storedTime.minute;
         (<TimeConditionModel> this.condition).second = storedTime.second;
      }
      else if((<TimeConditionModel> this.condition).type == TimeConditionType.AT) {
         const dateTime: number = (<TimeConditionModel>this.condition).date;
         const date = dayjs(dateTime).utcOffset((this.currentTimeZoneOffset || 0) / 60000);
         this.dateChange({
            year: date.year(),
            month: date.month() + 1,
            day: date.date()
         }, time);
      }

      this.startTime = time;
   }

   private updateDate(): void {
      const time: number = (<TimeConditionModel>this.condition).date;

      if(time) {
         const date = dayjs(time).utcOffset((this.currentTimeZoneOffset || 0) / 60000);
         this.date = {
            year: date.year(),
            month: date.month() + 1,
            day: date.date()
         };
      }
      else {
         this.date = null;
      }
   }

   private dateChange(date: NgbDateStruct, time?: NgbTimeStruct): void {
      // Ngb month from the date picker starts with 1 whereas dayjs month starts with 0
      // Change it to 0-based month since it will be used in dayjs
      let month = date.month - 1;
      let cond: TimeConditionModel = <TimeConditionModel> this.condition;

      if((<TimeConditionModel> this.condition).type != TimeConditionType.AT) {
         const compiled = dayjs().utcOffset((this.currentTimeZoneOffset || 0) / 60000)
            .year(date.year)
            .month(month)
            .date(date.day)
            .hour(cond.hour)
            .minute(cond.minute)
            .second(cond.second)
            .millisecond(0);
         cond.date = compiled.valueOf();
      }
      else {
         if(time) {
            const compiled = dayjs()
               .utcOffset((this.currentTimeZoneOffset || 0) / 60000)
               .year(date.year)
               .month(month)
               .date(date.day)
               .hour(time.hour)
               .minute(time.minute)
               .second(0)
               .millisecond(0);
            cond.date = compiled.valueOf();
         }
         else if(cond.hour != undefined && !Number.isNaN(cond.hour) && cond.hour != -1 &&
            cond.minute != undefined && !Number.isNaN(cond.minute) && cond.minute != -1 &&
            cond.second != undefined && !Number.isNaN(cond.second) && cond.second != -1)
         {
            const compiled = dayjs()
               .utcOffset((this.currentTimeZoneOffset || 0) / 60000)
               .year(date.year)
               .month(month)
               .date(date.day)
               .hour(cond.hour)
               .minute(cond.minute)
               .second(cond.second)
               .millisecond(0);
            cond.date = compiled.valueOf();
         }
         else {
            const compiled = dayjs(cond.date)
               .utcOffset((this.currentTimeZoneOffset || 0) / 60000)
               .year(date.year)
               .month(month)
               .date(date.day)
               .millisecond(0);
            cond.date = compiled.valueOf();
         }
      }
      cond.hour = -1;
      cond.minute = -1;
      cond.second = -1;
   }

   private updateEndTime(): void {
      this.endTime = this.toDisplayTime({
         hour: (<TimeConditionModel> this.condition).hourEnd,
         minute: (<TimeConditionModel> this.condition).minuteEnd,
         second: (<TimeConditionModel> this.condition).secondEnd
      } as NgbTimeStruct);
   }

   private setEndTime(time: NgbTimeStruct): void {
      if(time) {
         const storedTime = this.toStoredTime(time);
         (<TimeConditionModel> this.condition).hourEnd = storedTime.hour;
         (<TimeConditionModel> this.condition).minuteEnd = storedTime.minute;
         (<TimeConditionModel> this.condition).secondEnd = storedTime.second;
      }
   }

   private setSelectedOption(): void {
      let optionType;

      if(!!(<TimeConditionModel> this.condition).type ||
         (<TimeConditionModel> this.condition).type == 0)
      {
         optionType = (<TimeConditionModel> this.condition).type;
      }
      else {
         optionType = this.condition.conditionType;
      }

      this.selectedOption = optionType;
      this.initForm();
   }

   public changeConditionType(option: any): void {
      if(this.isSaving) {
         this.showMessage.emit("_#(js:portal.schedule.isSaving.warning)");
         return;
      }

      this.saveConditionType(this.selectedOption);
      const optionType = option.value;
      const previous = this.condition;

      if(optionType != this.condition.conditionType &&
         optionType != (<TimeConditionModel> this.condition).type)
      {
         this.selectedOption = optionType;

         if(optionType === "CompletionCondition") {
            this.condition = this.chainedCondition;
         }
         else if(optionType === TimeConditionType.EVERY_DAY) {
            this.condition = this.dailyCondition;
         }
         else if(optionType === TimeConditionType.EVERY_WEEK) {
            this.condition = this.weeklyCondition;
         }
         else if(optionType === TimeConditionType.EVERY_MONTH) {
            this.condition = this.monthlyCondition;
         }
         else if(optionType === TimeConditionType.EVERY_HOUR) {
            this.condition = this.hourlyCondition;
         }
         else if(optionType === TimeConditionType.AT) {
            this.condition = this.runOnceCondition;
         }

         this.condition.label = "_#(js:New Condition)";
         this.keepTimeZoneOnSwitch(previous);
         this.initForm();
         this.updateTimesAndDates();
      }
   }

   /**
    * Modern look: the default model of the new type has no time zone, so the row of the list showed none
    * while the form showed the zone. The new type takes the zone of the one it replaces, else the zone
    * the form shows (#85302).
    */
   private keepTimeZoneOnSwitch(previous: ScheduleConditionModel): void {
      if(!this.vizShell || !this.isTimeCondition(this.condition) || this.timeCondition.timeZone) {
         return;
      }

      const old = this.isTimeCondition(previous) ? <TimeConditionModel> previous : null;

      if(old?.timeZone) {
         this.timeCondition.timeZone = old.timeZone;
         this.timeCondition.timeZoneLabel = old.timeZoneLabel;
      }
      else if(this.localTimeZoneId) {
         this.timeCondition.timeZone = this.localTimeZoneId;
         this.timeCondition.timeZoneLabel = this.localTimeZoneLabel || null;
      }
   }

   public changeView(multi: boolean): void {
      this.listView = multi;
   }

   public save(ok: boolean): void {
      this.saveTask().then(() => {
         storeCondition(this.condition);
         this.updateTimesAndDates();
         this.form.markAsPristine();
         this.updateTaskName.emit(this.taskName);

         if(!this.vizShell && ok && this.model.conditions.length > 1 && !this.listView) {
            this.changeView(true);
         }
      });
   }

   public addCondition(): void {
      const storedCondition = getStoredCondition();
      this.model.conditions.push(storedCondition ? storedCondition : this.condition);
      this.conditionIndex = this.model.conditions.length - 1;
      this.model.taskDefaultTime = this.taskDefaultTimeProperty;
      this.updateValues();
      this.listView = false;
   }

   /**
    * Modern look: loads the row at index into the editor above. The same steps as editCondition, for
    * a row clicked in the list; rows the Portal cannot edit get an empty valid form.
    */
   private loadRow(index: number): void {
      this.conditionIndex = index;
      this.applyStartFlag(false);
      this.localTimeZoneId = null;
      this.initTimeZone(true);
      this.updateValues();
      this.setSelectedOption();
   }

   /** Modern look: a row of the list was clicked. */
   public selectCondition(index: number): void {
      if(index !== this.conditionIndex) {
         this.loadRow(index);
         this.selectedIndexChange.emit(index);
      }

      this.rowList?.announce(fillTemplate("_#(js:schedule.row.selected)", index + 1));
   }

   /**
    * Modern look: "+ Add schedule" appends a fresh default (Weekly, every weekday, the default time),
    * selects and loads it. It takes nothing from a saved schedule and shares no object with a row.
    */
   public addConditionRow(): void {
      // read while the index is still valid: the default takes the offset of the current row
      const fresh = Tool.clone(this.getDefaultTimeConditionModel(TimeConditionType.EVERY_WEEK));
      fresh.label = "_#(js:New Condition)";
      this.model.conditions.push(fresh);
      this.conditionIndex = this.model.conditions.length - 1;
      this.applyStartFlag(true);
      this.localTimeZoneId = null;
      // a new row has no time zone until this runs, so it is filled before the list draws the row
      this.initTimeZone(true);
      this.updateValues();
      this.setSelectedOption();
      this.selectedIndexChange.emit(this.conditionIndex);
      this.rowList?.announce(
         fillTemplate("_#(js:schedule.row.added)", this.model.conditions.length));
      this.changeDetector.detectChanges();
      this.focusEditor();
      this.rowList?.scrollSelectedIntoView();
   }

   /** Focus moves to the editor's first control: the selected type pill. */
   private focusEditor(): void {
      const pill = this.host.nativeElement.querySelector<HTMLElement>(
         ".condition-edit-view__type-link.selected");
      pill?.focus();
   }

   /** Modern look: the trash button of a row; the confirmation first, as before. */
   public deleteConditionAt(index: number): void {
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)",
                                      "_#(js:schedule.row.delete.confirm)").then(
         (result: string) => {
            if(result !== "ok") {
               this.refocusDelete(index);
               return;
            }

            const selected = this.conditionIndex;
            this.model.conditions.splice(index, 1);
            const length = this.model.conditions.length;
            const selectedGone = index === selected;
            let next = selected;

            if(selectedGone) {
               // the row now at the same position, else the previous one
               next = Math.min(index, length - 1);
            }
            else if(index < selected) {
               next = selected - 1;
            }

            this.conditionIndex = next;

            if(selectedGone) {
               this.loadRow(next);
            }

            this.selectedIndexChange.emit(next);
            this.rowList?.announce(selectedGone ?
               fillTemplate("_#(js:schedule.row.deletedSelected)", next + 1) :
               "_#(js:schedule.row.deleted)");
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

   /** The rows of the list: each schedule's summary and whether it is incomplete. */
   get rowItems(): ScheduleRowItem[] {
      const summaryContext: ConditionSummaryContext = {
         labels: this.summaryLabels,
         twelveHour: !!this.model.twelveHourSystem,
         startTimeEnabled: this.startTimeEnabled,
         timeRanges: this.timeRanges,
         startTimeCleared: (c) => this.clearedStartTimes.has(c as TimeConditionModel),
         offsetOf: (c) => c.timeZone ?
            this.timeZoneService.calculateTimezoneOffset(c.timeZone) :
            (c.timeZoneOffset ?? this.serverTimeZoneOffset),
         taskLabel: (name) => TaskConditionPane.readableTaskLabel(
            this.allTasks?.find(t => t.name === name)?.label ?? name),
         zoneLabel: (id) => this.timeZoneOptions?.find(o => o.timeZoneId == id)?.label
      };
      const validityContext: ConditionValidityContext = {
         startTimeEnabled: this.startTimeEnabled,
         timeRangeEnabled: this.timeRangeEnabled,
         timeRanges: this.timeRanges,
         startTimeCleared: (c) => this.clearedStartTimes.has(c as TimeConditionModel)
      };
      const selected = this.conditionIndex == -1 ? this.model.conditions.length - 1 :
         this.conditionIndex;
      const items = (this.model.conditions || []).map((c, i) => ({
         summary: conditionSummary(c, summaryContext),
         // the selected row is judged by its real form alone (a stale client-only mark must not flag a
         // valid form, #85302 NA-sel); every other row by the pure check
         attention: c?.conditionType !== "UserCondition" &&
            (i === selected && !!this.form ? !this.form.valid : !!conditionProblem(c, validityContext))
      }));
      this._rowItems = stableRows(this._rowItems, items);

      return this._rowItems;
   }

   /** The index of the selected row, never -1. */
   get selectedRow(): number {
      return this.conditionIndex == -1 ? this.model.conditions.length - 1 : this.conditionIndex;
   }

   public copyCondition(): void {
      if(this.selectedConditions.length !== 1) {
         return;
      }

      const sourceIndex = this.selectedConditions[0];
      const source = this.model.conditions[sourceIndex];

      if(!source) {
         return;
      }

      const copy: ScheduleConditionModel = Tool.clone(source);
      let baseLabel = copy.label || "_#(js:New Condition)";

      while(baseLabel.startsWith(this.COPY_OF_PREFIX)) {
         baseLabel = baseLabel.slice(this.COPY_OF_PREFIX.length);
      }

      copy.label = this.COPY_OF_PREFIX + baseLabel;
      this.model.conditions.push(copy);
      this.conditionIndex = this.model.conditions.length - 1;
      this.selectedConditions = [this.conditionIndex];
      this.editCondition();
   }

   public deleteCondition(): void {
      const message: string = "_#(em.scheduler.conditions.removeNote)";
      ComponentTool.showConfirmDialog(this.modalService, "_#(js:Confirm)", message).then(
         (result: string) => {
            if(result === "ok") {
               // dedupe so a repeated index can never remove the following row
               const conditions: number[] = Array.from(new Set<number>(this.selectedConditions));
               // Bug #77973, sort the indexes as numbers, not as strings
               conditions.sort((a, b) => a - b);
               conditions.reverse();

               for(let index of conditions) {
                  this._model.conditions.splice(index, 1);
               }

               this.selectedConditions = [];
               this.conditionIndex = this._model.conditions.length - 1;
            }
         });
   }

   public editCondition(): void {
      if(this.selectedConditions.length == 0) {
         return;
      }

      this.localTimeZoneId = null;
      this.conditionIndex = this.selectedConditions[0];
      this.condition = this.model.conditions[this.conditionIndex];
      this.initTimeZone(true);
      this.updateValues();
      this.listView = false;
      this.setSelectedOption();
   }

   private updateValues(): void {
      this.updateTimesAndDates();
      this.listView = !this.vizShell && this.model.conditions && this.model.conditions.length > 1;
      this.setSelectedOption();
      this.initConditions();
   }

   private updateTimesAndDates(): void {
      if(this.isTimeCondition(this.condition)) {
         this.updateDate();
         this.updateStartTime();
         this.updateStartTimeData();
         this.updateEndTime();
      }
   }

   public changeMonthRadioOption(value: boolean): void {
      (<TimeConditionModel> this.condition).monthlyDaySelected = value;

      if(value) {
         this.addDayOfMonthControl();
      }
      else {
         this.addWeekOfMonthControl();
      }

      if(value) {
         (<TimeConditionModel> this.condition).weekOfMonth = null;
         (<TimeConditionModel> this.condition).dayOfWeek = null;
         (<TimeConditionModel> this.condition).dayOfMonth = this.defaultDayOfMonth;
         this.form.controls["dayOfMonth"].setValue(this.defaultDayOfMonth, {emitEvent: false});
      }
      else {
         (<TimeConditionModel> this.condition).dayOfMonth = null;
         (<TimeConditionModel> this.condition).weekOfMonth = this.defaultWeekOfMonth;
         (<TimeConditionModel> this.condition).dayOfWeek = this.defaultDayOfWeek;
         this.form.controls["weekOfMonth"].setValue(this.defaultWeekOfMonth, {emitEvent: false});
         this.form.controls["dayOfWeek"].setValue(this.defaultDayOfWeek, {emitEvent: false});
      }
   }

   setLocalTimeZone(newLocalTimeZoneId: any) {
      const oldLocalTimeZoneId = this.localTimeZoneId;

      if(!this.timeZoneOptions) {
         return;
      }

      this.localTimeZoneId = newLocalTimeZoneId;
      const id = this.localTimeZoneId;
      let tz = this.timeZoneOptions.find(option => option.timeZoneId == id);

      if(!tz) {
         tz = this.timeZoneOptions[0];
         this.localTimeZoneId = this.timeZoneOptions[0].timeZoneId;
      }

      if(tz == this.timeZoneOptions[0]) {
         this.localTimeZoneLabel = new Date().toTimeString().match(/\((.+)\)/)?.[1] || null;
      }
      else {
         this.localTimeZoneLabel = tz.label;
      }

      this.updateTimeZone();

      if(!this.serverTimeZone && oldLocalTimeZoneId != null) {
         this.convertToTimeZone(this.timeZoneService.calculateTimezoneOffset(oldLocalTimeZoneId),
            this.localTimeZoneOffset);
      }
   }

   initForm() {
      let startControl: UntypedFormControl;
      let timeZoneControl = new UntypedFormControl(this.localTimeZoneId || "");

      if(this.selectedOption === TimeConditionType.AT ||
         this.selectedOption === TimeConditionType.EVERY_HOUR)
      {
         startControl = new UntypedFormControl(this.formStartTime, this.checkTimeNotNull);
      }
      else {
         startControl = new UntypedFormControl(this.formStartTimeData,
            this.startTimeEnabled || this.timeRangeEnabled ? this.checkStartTimeData : null);
      }

      // Daily Condition
      if(this.selectedOption == TimeConditionType.EVERY_DAY) {
         const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

         this.form = new UntypedFormGroup({
            "startTime": startControl,
            "timeZone": timeZoneControl,
            "interval": new UntypedFormControl({value: "", disabled: timeCondition.weekdayOnly})
         });

         if(!timeCondition.weekdayOnly) {
            this.addIntervalControl();
         }
         else {
            this.removeIntervalControl();
         }
      }
      // Weekly Condition
      else if(this.selectedOption == TimeConditionType.EVERY_WEEK) {
         const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;
         let weekdayControls: UntypedFormControl[] = this.getWeekdayControls();

         this.form = new UntypedFormGroup({
            "startTime": startControl,
            "timeZone": timeZoneControl,
            "interval": new UntypedFormControl(timeCondition.interval, [
               Validators.required,
               FormValidators.positiveNonZeroIntegerInRange,
            ]),
            "weekdays": new UntypedFormArray(
               weekdayControls,
               this.atLeastOneSelected)
         });
      }
      // Monthly Condition
      else if(this.selectedOption == TimeConditionType.EVERY_MONTH) {
         const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;
         let monthControls: UntypedFormControl[] = this.getMonthControls();

         this.form = new UntypedFormGroup({
            "startTime": startControl,
            "timeZone": timeZoneControl,
            "dayOfMonth": new UntypedFormControl({
               value: "",
               disabled: !timeCondition.monthlyDaySelected
            }),
            "weekOfMonth": new UntypedFormControl({
               value: "",
               disabled: timeCondition.monthlyDaySelected
            }),
            "dayOfWeek": new UntypedFormControl({
               value: "",
               disabled: timeCondition.monthlyDaySelected
            }),
            "months": new UntypedFormArray(
               monthControls,
               this.atLeastOneSelected)
         });

         if(timeCondition.monthlyDaySelected) {
            this.addDayOfMonthControl();
            let dayOfMonth = (<TimeConditionModel> this.condition).dayOfMonth;
            (<TimeConditionModel> this.condition).dayOfMonth =
               dayOfMonth ? dayOfMonth : this.defaultDayOfMonth;
            this.form.controls["dayOfMonth"].setValue(
               (<TimeConditionModel> this.condition).dayOfMonth, {emitEvent: false});
         }
         else {
            this.addWeekOfMonthControl();
            let weekOfMonth = (<TimeConditionModel> this.condition).weekOfMonth;
            let dayOfWeek = (<TimeConditionModel> this.condition).dayOfWeek;
            (<TimeConditionModel> this.condition).weekOfMonth =
               weekOfMonth ? weekOfMonth : this.defaultWeekOfMonth;
            (<TimeConditionModel> this.condition).dayOfWeek =
               dayOfWeek ? dayOfWeek : this.defaultDayOfWeek;
            this.form.controls["weekOfMonth"].setValue(
               (<TimeConditionModel> this.condition).weekOfMonth, {emitEvent: false});
            this.form.controls["dayOfWeek"].setValue(
               (<TimeConditionModel> this.condition).dayOfWeek, {emitEvent: false});
         }
      }
      // Hourly Condition
      else if(this.selectedOption == TimeConditionType.EVERY_HOUR) {
         const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;
         let weekdayControls: UntypedFormControl[] = this.getWeekdayControls();

         this.form = new UntypedFormGroup({
            "startTime": startControl,
            "timeZone": timeZoneControl,
            "endTime": new UntypedFormControl(this.formEndTime, this.checkTimeNotNull),
            "interval": new UntypedFormControl(timeCondition.hourlyInterval, [
               Validators.required,
               FormValidators.positiveNonZeroInRange
            ]),
            "weekdays": new UntypedFormArray(
               weekdayControls,
               this.atLeastOneSelected)
         }, this.timeSmallerThan("startTime", "endTime"));
      }
      // Run Once Condition
      else if(this.selectedOption == TimeConditionType.AT) {
         const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

         this.form = new UntypedFormGroup({
            "startTime": startControl,
            "timeZone": timeZoneControl,
            "date": new UntypedFormControl(timeCondition.date, Validators.required),
         });
      }
      // Chained Condition
      else if(this.selectedOption == "CompletionCondition") {
         const completionCondition = this.condition as CompletionConditionModel;
         let taskName = (<CompletionConditionModel> this.condition).taskName;

         if(this.allTasks) {
            if(!taskName || !this.allTasks.find(task =>
               task.name == (<CompletionConditionModel> this.condition).taskName))
            {
               (<CompletionConditionModel> this.condition).taskName =
                  this.allTasks.length > 0 ? this.allTasks[0].name : null;
            }
         }
         else {
            (<CompletionConditionModel> this.condition).taskName = taskName;
         }

         this.form = new UntypedFormGroup({
            "task": new UntypedFormControl(completionCondition.taskName, Validators.required)
         });
      }
      // a row the Portal cannot edit (Custom): an empty valid form, so Save and the footer reason never
      // come from another row's form
      else if(this.vizShell) {
         this.form = new UntypedFormGroup({});
      }

      this.watchFormStatus();
   }

   /**
    * Modern look: the list's "Needs attention" reads the form, which can turn valid after the last
    * change-detection pass (a control settles outside the zone after a pill switch), leaving the row
    * flagged on a valid form until something else redraws. A status change redraws the pane once.
    */
   private watchFormStatus(): void {
      this.formStatusSub?.unsubscribe();
      this.formStatusSub = null;

      if(!this.vizShell || !this.form) {
         return;
      }

      let drawnValid = this.form.valid;
      this.formStatusSub = this.form.statusChanges.subscribe(() => {
         // only a change of validity redraws; a redraw that itself touches the form cannot loop
         if(this.redrawQueued || this.form.valid === drawnValid) {
            return;
         }

         drawnValid = this.form.valid;

         this.redrawQueued = true;
         Promise.resolve().then(() => {
            this.redrawQueued = false;

            if(!this.destroyed) {
               this.changeDetector.detectChanges();
            }
         });
      });
   }

   private addIntervalControl(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      this.form.controls["interval"].setValidators([
         Validators.required,
         FormValidators.positiveNonZeroIntegerInRange,
      ]);
      // Modern look: a row loaded back into the editor keeps its Every value, so the form and the
      // row of the list agree (#85302). A missing or non-positive one still starts at 1.
      const keep = this.vizShell && Number.isInteger(timeCondition.interval) &&
         timeCondition.interval > 0;
      this.form.controls["interval"]
         .reset({value: keep ? timeCondition.interval : 1, disabled: timeCondition.weekdayOnly});
      this.form.controls["interval"].updateValueAndValidity();
   }

   private removeIntervalControl(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      this.form.controls["interval"].setValidators(null);
      this.form.controls["interval"]
         .reset({value: "", disabled: timeCondition.weekdayOnly});
      this.form.controls["interval"].updateValueAndValidity();
   }

   private addDayOfMonthControl(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      // the disabled week and weekday selects show their defaults instead of blank
      this.form.controls["weekOfMonth"].setValidators(null);
      this.form.controls["weekOfMonth"]
         .reset({value: this.defaultWeekOfMonth, disabled: timeCondition.monthlyDaySelected});
      this.form.controls["weekOfMonth"].updateValueAndValidity();

      this.form.controls["dayOfWeek"].setValidators(null);
      this.form.controls["dayOfWeek"]
         .reset({value: this.defaultDayOfWeek, disabled: timeCondition.monthlyDaySelected});
      this.form.controls["dayOfWeek"].updateValueAndValidity();

      this.form.controls["dayOfMonth"].setValidators(Validators.required);
      this.form.controls["dayOfMonth"]
         .reset({value: "", disabled: !timeCondition.monthlyDaySelected});
      this.form.controls["dayOfMonth"].updateValueAndValidity();
   }

   private addWeekOfMonthControl(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      this.form.controls["dayOfMonth"].setValidators(null);
      this.form.controls["dayOfMonth"]
         .reset({value: "", disabled: !timeCondition.monthlyDaySelected});
      this.form.controls["dayOfMonth"].updateValueAndValidity();

      this.form.controls["weekOfMonth"].setValidators(Validators.required);
      this.form.controls["weekOfMonth"]
         .reset({value: "", disabled: timeCondition.monthlyDaySelected});
      this.form.controls["weekOfMonth"].updateValueAndValidity();

      this.form.controls["dayOfWeek"].setValidators(Validators.required);
      this.form.controls["dayOfWeek"]
         .reset({value: "", disabled: timeCondition.monthlyDaySelected});
      this.form.controls["dayOfWeek"].updateValueAndValidity();
   }

   public updateDaysOfWeekStatus(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      const weekdayControl: UntypedFormArray = this.form.controls["weekdays"] as UntypedFormArray;

      for(let i = 0; i < weekdayControl.length; i++) {
         weekdayControl.at(i)
            .reset(this.isPresent(timeCondition.daysOfWeek, i + 1));
      }

      // Select All and Deselect All are a user action, so an error may show
      this.form.controls["weekdays"].markAsTouched();
      this.form.controls["weekdays"].updateValueAndValidity();
   }

   public updateMonthsOfYearStatus(): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      const monthControl: UntypedFormArray = this.form.controls["months"] as UntypedFormArray;

      for(let i = 0; i < monthControl.length; i++) {
         monthControl.at(i)
            .reset(this.isPresent(timeCondition.monthsOfYear, i));
      }

      // Select All and Deselect All are a user action, so an error may show
      this.form.controls["months"].markAsTouched();
      this.form.controls["months"].updateValueAndValidity();
   }

   private getWeekdayControls(): UntypedFormControl[] {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;
      let weekdayControls: UntypedFormControl[] = [];

      for(let i = 0; i < this.weekdays.length; i++) {
         weekdayControls
            .push(new UntypedFormControl(this.isPresent(timeCondition.daysOfWeek, i + 1)));
      }

      return weekdayControls;
   }

   private getMonthControls(): UntypedFormControl[] {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;
      let monthControls: UntypedFormControl[] = [];

      for(let i = 0; i < this.months.length; i++) {
         monthControls
            .push(new UntypedFormControl(this.isPresent(timeCondition.monthsOfYear, i)));
      }

      return monthControls;
   }

   public updateWeekdayOnly(event: boolean): void {
      const timeCondition: TimeConditionModel = this.condition as TimeConditionModel;

      timeCondition.weekdayOnly = event;

      if(timeCondition.weekdayOnly) {
         this.removeIntervalControl();
      }
      else {
         this.addIntervalControl();
      }
   }

   private checkTimeNotNull(control: UntypedFormControl): any {
      const value = control.value;

      if(value == null || value.hour == null || value.minute == null ||
         value.hour === "" || value.minute === "" || value.hour < 0 || value.minute < 0)
      {
         return { timeIsNull: true };
      }

      return null;
   }

   private checkStartTimeData(control: UntypedFormControl): ValidationErrors | null {
      if(control) {
         if(!control.value || !control.value.valid) {
            return { "validStartTimeData": true };
         }
      }

      return null;
   }

   private timeSmallerThan(min: string, max: string): ValidatorFn {
      return (group: UntypedFormGroup): ValidationErrors => {
         let minimum: any = group.controls[min].value;
         let maximum: any = group.controls[max].value;

         if(minimum && maximum) {
            let minDate: Date =
               new Date(2000, 0, 1, minimum.hour, minimum.minute, minimum.second, 0);
            let maxDate: Date =
               new Date(2000, 0, 1, maximum.hour, maximum.minute, maximum.second, 0);

            return minDate >= maxDate ? { timeNotChronological: true } : null;
         }
         else {
            return null;
         }
      };
   }

   private atLeastOneSelected(array: UntypedFormArray): any {
      let valid = false;

      for(let i = 0; i < array.length; i++) {
         if(array.at(i).value) {
            valid = true;
            break;
         }
      }
      return valid ? null : { noCheckboxSelected: true };
   }

   public isPresent(array: number[], item: number): boolean {
      return array && array.indexOf(item) > -1;
   }

   public updateList(array: number[], item: number): void {
      if(!array) {
         return;
      }

      const index: number = array.indexOf(item);

      if(index == -1) {
         array.push(item);
      }
      else {
         array.splice(index, 1);
      }
   }

   public selectAll(array: any[], length: number, startIndex: number = 0) {
      for(let i = 0; i < length; i++) {
         array[i] = i + startIndex;
      }
   }

   private initConditions() {
      // clear the conditions first
      this.chainedCondition = null;
      this.dailyCondition = null;
      this.weeklyCondition = null;
      this.monthlyCondition = null;
      this.hourlyCondition = null;
      this.runOnceCondition = null;

      // set the current condition
      let optionType;

      if(!!(<TimeConditionModel>this.condition).type
         || (<TimeConditionModel>this.condition).type == 0)
      {
         optionType = (<TimeConditionModel>this.condition).type;
      }
      else {
         optionType = this.condition.conditionType;
      }

      this.saveConditionType(optionType);

      this.chainedCondition = this.chainedCondition || <CompletionConditionModel> {
         taskName: null,
         conditionType: "CompletionCondition"
      };

      this.dailyCondition = this.dailyCondition ||
         this.getDefaultTimeConditionModel(TimeConditionType.EVERY_DAY);
      this.weeklyCondition = this.weeklyCondition ||
         this.getDefaultTimeConditionModel(TimeConditionType.EVERY_WEEK);
      this.monthlyCondition = this.monthlyCondition ||
         this.getDefaultTimeConditionModel(TimeConditionType.EVERY_MONTH);
      this.hourlyCondition = this.hourlyCondition ||
         this.getDefaultTimeConditionModel(TimeConditionType.EVERY_HOUR);
      this.runOnceCondition = this.runOnceCondition ||
         this.getDefaultTimeConditionModel(TimeConditionType.AT);
   }

   private getDefaultTimeConditionModel(optionType: any): TimeConditionModel {
      return <TimeConditionModel> {
         hour: 1,
         minute: 30,
         second: 0,
         hourEnd: 2,
         minuteEnd: 30,
         secondEnd: 0,
         interval: optionType == this.TimeConditionType.EVERY_DAY ||
            optionType == this.TimeConditionType.EVERY_WEEK ? 1 : null,
         hourlyInterval: optionType == this.TimeConditionType.EVERY_HOUR ? 1 : null,
         weekdayOnly: false,
         type: optionType,
         conditionType: "TimeCondition",
         // a new weekly, hourly or monthly condition starts valid: every weekday or month
         daysOfWeek: optionType == this.TimeConditionType.EVERY_WEEK ||
            optionType == this.TimeConditionType.EVERY_HOUR ? [1, 2, 3, 4, 5, 6, 7] : [],
         monthsOfYear: optionType == this.TimeConditionType.EVERY_MONTH ?
            [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11] : [],
         monthlyDaySelected: true,
         date: new Date().getTime(),
         timeZoneOffset: (<TimeConditionModel> this.condition).timeZoneOffset || this.serverTimeZoneOffset
      };
   }

   private saveConditionType(optionType: any): void {
      const condition: ScheduleConditionModel = Tool.clone(this.condition);

      if(optionType === "CompletionCondition") {
         this.chainedCondition = <CompletionConditionModel> condition;
      }
      else if(optionType === TimeConditionType.EVERY_DAY) {
         this.dailyCondition = <TimeConditionModel> condition;
      }
      else if(optionType === TimeConditionType.EVERY_WEEK) {
         this.weeklyCondition = <TimeConditionModel> condition;
      }
      else if(optionType === TimeConditionType.EVERY_MONTH) {
         this.monthlyCondition = <TimeConditionModel> condition;
      }
      else if(optionType === TimeConditionType.EVERY_HOUR) {
         this.hourlyCondition = <TimeConditionModel> condition;
      }
      else if(optionType === TimeConditionType.AT) {
         this.runOnceCondition = <TimeConditionModel> condition;
      }
   }

   /**
    * Init which timezone to display from local storage (local or server).
    */
   private initTimeZone(edit?: boolean): void {
      // Opening a condition must not change its time zone, only a user selection does. The
      // stored zone may be missing from the options (TimeZoneModel has a fixed list), and
      // setLocalTimeZone() would then select the first option and write it into the condition,
      // so add it to keep the zone shown and the zone saved the same (Bug #77511). A null zone
      // is still filled below, as for a new condition. The editor already adds the zones of
      // all the conditions when it loads the task, so this only matters when it didn't.
      const storedCondition = this.isTimeCondition(this.condition) ? this.timeCondition : null;
      const storedTimeZone = storedCondition?.timeZone;
      const storedTimeZoneLabel = storedCondition?.timeZoneLabel;

      if(storedTimeZone && this.timeZoneOptions &&
         !this.timeZoneOptions.some(option => option.timeZoneId == storedTimeZone))
      {
         this.timeZoneOptions.push(
            this.timeZoneService.createTimeZoneOption(storedTimeZone, storedTimeZoneLabel));
      }

      this.setLocalTimeZone(this.timeCondition.timeZone);
      this.localTimeZoneOffset = this.timeZoneService.calculateTimezoneOffset(this.localTimeZoneId);
      const serverTZ: string = LocalStorage.getItem(TZ_STORAGE_KEY);
      this.changeServerTimeZone(serverTZ ? serverTZ == "true" : false);

      if(!edit || !this.timeCondition?.timeZone || this.serverTimeZone) {
         this.timeZoneName = this.serverTimeZone ? this.timeZone :
            new Date().toTimeString().match(/\((.+)\)/)?.[1] ?? "";
      }
   }

   get currentTimeZoneOffset(): number {
      return this.serverTimeZone ? this.serverTimeZoneOffset : this.localTimeZoneOffset;
   }

   /**
    * Change show server time setting. This only changes how the times are displayed: the
    * conditions keep their times in their own time zone, so saving a task while the server
    * time zone is shown doesn't move when it runs. Every condition, including the ones not
    * being edited, is displayed in the server time zone when it is edited (Bug #75325).
    */
   changeServerTimeZone(serverTimeZone: boolean): void {
      const changed = this.serverTimeZone != serverTimeZone;
      this.serverTimeZone = serverTimeZone;

      if(changed) {
         this.updateTimeZone();
         LocalStorage.setItem(TZ_STORAGE_KEY, this.serverTimeZone + "");
         this.updateTimesAndDates();
      }
   }

   /**
    * Converts a time of the current condition from its own time zone to the displayed one.
    */
   private toDisplayTime(time: NgbTimeStruct): NgbTimeStruct {
      return this.convertDisplayedTime(time, true);
   }

   /**
    * Converts a time entered in the displayed time zone to the current condition's time zone.
    */
   private toStoredTime(time: NgbTimeStruct): NgbTimeStruct {
      return this.convertDisplayedTime(time, false);
   }

   private convertDisplayedTime(time: NgbTimeStruct, toDisplay: boolean): NgbTimeStruct {
      if(!this.serverTimeZone || !time || time.hour == null || time.minute == null ||
         !this.isTimeCondition(this.condition))
      {
         return time;
      }

      // a condition without a time zone runs in the server time zone
      const conditionTimeZone = this.timeCondition.timeZone;
      const conditionTzOffset = conditionTimeZone ?
         this.timeZoneService.calculateTimezoneOffset(conditionTimeZone) :
         this.serverTimeZoneOffset;

      if(conditionTzOffset == this.serverTimeZoneOffset) {
         return time;
      }

      const value = {...time, second: time.second ?? 0};

      return toDisplay ?
         this.convertTime(value, conditionTzOffset, this.serverTimeZoneOffset) :
         this.convertTime(value, this.serverTimeZoneOffset, conditionTzOffset);
   }

   /**
    * Updates relevant fields after time zone has changed
    */
   updateTimeZone(): void {
      if(this.serverTimeZone ||
         (this.startTimeData != null && !this.startTimeData.startTimeSelected))
      {
         //only update if timezone is not set, otherwise overwrites user selection if type of time condition is changed
         if(this.isTimeCondition(this.condition) && this.timeCondition.timeZone == null) {
            this.timeCondition.timeZone = this.serverTimeZoneId;
         }

         this.form?.get("timeZone")?.disable();
      }
      else {
         // only write a changed zone, so that showing a condition, or the form echoing the
         // selected zone back, doesn't replace its stored label (Bug #77511)
         if(this.isTimeCondition(this.condition) &&
            this.timeCondition.timeZone != this.localTimeZoneId)
         {
            this.timeCondition.timeZone = this.localTimeZoneId;
            this.timeCondition.timeZoneLabel = this.localTimeZoneLabel || null;
         }

         this.form?.get("timeZone")?.enable();
      }

      this.timeZoneName = this.serverTimeZone ? this.timeZone :
         this.localTimeZoneLabel != null ? this.localTimeZoneLabel :
            new Date().toTimeString().match(/\((.+)\)/)?.[1] || null;
      this.localTimeZoneOffset = this.timeZoneService.calculateTimezoneOffset(this.localTimeZoneId);
   }

   /**
    * Converts all the dates and times to the new time zone
    */
   private convertToTimeZone(oldTzOffset: number, newTzOffset: number) {
      // if same offset then no need to convert
      if(oldTzOffset == newTzOffset) {
         return;
      }

      // update all the conditions when the time zone changes
      for(let condition of this.timeConditions) {
         this.convertTimeCondition(condition, oldTzOffset, newTzOffset);
      }

      // propagate the changes from the condition object to the ui
      this.updateTimesAndDates();
   }

   private convertTimeCondition(condition: TimeConditionModel, oldTzOffset: number, newTzOffset: number) {
      // start time
      const startTime = this.convertTime({
         hour: condition.hour, minute: condition.minute,
         second: condition.second
      }, oldTzOffset, newTzOffset);
      condition.hour = startTime.hour;
      condition.minute = startTime.minute;
      condition.second = startTime.second;

      // end time
      const endTime = this.convertTime({
         hour: condition.hourEnd, minute: condition.minuteEnd,
         second: condition.secondEnd
      }, oldTzOffset, newTzOffset);
      condition.hourEnd = endTime.hour;
      condition.minuteEnd = endTime.minute;
      condition.secondEnd = endTime.second;
   }

   get timeConditions(): Set<TimeConditionModel> {
      const set = new Set([this.dailyCondition, this.weeklyCondition,
         this.monthlyCondition, this.hourlyCondition, this.runOnceCondition]);

      if(this.isTimeCondition(this.condition)) {
         set.add(this.condition as TimeConditionModel);
      }

      return set;
   }

   convertTime(value: NgbTimeStruct, oldTzOffset: number, newTzOffset: number): NgbTimeStruct {
      const oldTime = dayjs()
         .utcOffset(oldTzOffset / 60000)
         .hour(value.hour)
         .minute(value.minute)
         .second(value.second)
         .millisecond(0);
      const newTime = dayjs(oldTime.valueOf())
         .utcOffset((newTzOffset || 0) / 60000);
      return {
         hour: newTime.hour(),
         minute: newTime.minute(),
         second: newTime.second()
      } as NgbTimeStruct;
   }

   private isTimeCondition(condition: ScheduleConditionModel): boolean {
      return condition && condition.conditionType == "TimeCondition";
   }

   get loadingTasks(): boolean {
      return this.scheduleTaskNamesService.isLoading;
   }
}
