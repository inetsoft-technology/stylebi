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
import {
   Component,
   ElementRef,
   EventEmitter,
   HostListener,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   OnInit,
   Output,
   SimpleChanges,
   ViewChild
} from "@angular/core";
import { Observable, Subscription } from "rxjs";
import { debounceTime, distinctUntilChanged, map } from "rxjs/operators";
import { NgbDatepicker, NgbDateStruct, NgbModal, NgbTypeahead } from "@ng-bootstrap/ng-bootstrap";
import { DateTypeFormatter } from "../../../../../../shared/util/date-type-formatter";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { XSchema } from "../../../common/data/xschema";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { GetVSObjectModelEvent } from "../../../vsview/event/get-vs-object-model-event";
import { FixedDropdownDirective } from "../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ContextProvider } from "../../context-provider.service";
import { VSInputSelectionEvent } from "../../event/vs-input-selection-event";
import { VSComboBoxModel } from "../../model/vs-combo-box-model";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { NavigationComponent } from "../abstract-nav-component";
import { NavigationKeys } from "../navigation-keys";
import { Tool } from "../../../../../../shared/util/tool";
import { FormInputService } from "../../util/form-input.service";
import { FirstDayOfWeekService } from "../../../common/services/first-day-of-week.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { TimeInstant } from "../../../common/data/time-instant";
import dayjs from "dayjs";
import timezone from "dayjs/plugin/timezone";
import toObject from "dayjs/plugin/toObject";
import customParseFormat from "dayjs/plugin/customParseFormat";
import { BlockMouseDirective } from "../../../widget/mouse-event/block-mouse.directive";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { CdkVirtualScrollViewport, CdkFixedSizeVirtualScroll, CdkVirtualForOf } from "@angular/cdk/scrolling";
import { EnterClickDirective } from "../../../widget/directive/enter-click.directive";
import { FormsModule } from "@angular/forms";
import { SafeFontDirective } from "../../directives/safe-font.directive";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";
import { VSInputLabelWrapper } from "../input-label-wrapper/vs-input-label-wrapper.component";


enum FocusRegions {
   NONE,
   SELECTION,
   INPUT,
   CALENDAR,
   HOUR,
   MINUTE,
   SECOND,
   MERIDIAN
}

dayjs.extend(timezone);
dayjs.extend(toObject);
dayjs.extend(customParseFormat);

@Component({
    selector: "vs-combo-box",
    templateUrl: "vs-combo-box.component.html",
    styleUrls: ["vs-combo-box.component.scss"],
    imports: [VSInputLabelWrapper, VSDataTipDirective, VSPopComponentDirective, SafeFontDirective, FormsModule, FixedDropdownDirective, NgbTypeahead, EnterClickDirective, CdkVirtualScrollViewport, CdkFixedSizeVirtualScroll, CdkVirtualForOf, NgbDatepicker, DefaultFocusDirective, BlockMouseDirective]
})
export class VSComboBox extends NavigationComponent<VSComboBoxModel> implements OnChanges, OnDestroy, OnInit {
   @Input() set model(value: VSComboBoxModel) {
      const valueChanged = !this._model ||
         !Tool.isEquals(this._model.selectedObject, value.selectedObject) ||
         this._model.serverTZ != value.serverTZ;
      this._model = value;

      if(value.calendar) {
         if(value.minDate != null && value.minDate != "") {
            this.minDate = this.getDate(value.minDate);
         }
         else {
            this.minDate = this.defaultMinDate;
         }

         if(value.maxDate != null && value.maxDate != "") {
            this.maxDate = this.getDate(value.maxDate);
         }
         else {
            this.maxDate = this.defaultMaxDate;
         }
      }

      // don't lose user change if the value has not changed
      if(value.calendar && (valueChanged || !value.editable)) {
         if(value.selectedObject) {
            const dayjsVal = this.parseSelectedObject(value);

            if(dayjsVal.isValid()) {
               const timeInstant = dayjsVal.toObject() as TimeInstant;

               this.selectedDate = {
                  year: timeInstant.years,
                  month: timeInstant.months + 1,
                  day: timeInstant.date
               };

               if(value.dataType == XSchema.DATE) {
                  // a date has no time component
                  this.hours = this.minutes = this.seconds = 0;
                  this.meridian = "AM";
               }
               else {
                  this.hours = timeInstant.hours;

                  if(this.hours > 12) {
                     this.hours -= 12;
                  }
                  else if(this.hours < 1) {
                     this.hours = 12;
                  }

                  this.minutes = timeInstant.minutes;
                  this.seconds = timeInstant.seconds;
                  this.meridian = timeInstant.hours >= 12 ? "PM" : "AM";
               }
            }

         }
         else {
            this.selectedDate = null;
            this.hours = this.minutes = this.seconds = 0;
            this.meridian = "AM";
         }
      }

      if(value.editable && !value.selectedLabel && !!value.selectedObject) {
         const index = this.getValueIndex(value.selectedObject);

         this._model.selectedLabel =
            index != -1 ? this._model.labels[index] : this._model.selectedObject;
      }

      this.updateSelectedIndex();
   }

   get model(): VSComboBoxModel {
      return this._model;
   }

   private _selected: boolean = false;
   @Input() set selected(selected: boolean) {
      this._selected = selected;

      if(!selected && this.model) {
         this.model.labelSelected = false;
      }
   }

   get selected(): boolean {
      return this._selected;
   }

   // format wins, class is the default: keep the trigger's viz-token background inert unless
   // the author left the format background unset. Under legacy (!vizModern) this replicates
   // each call site's own pre-existing fallback expression so gate-off stays pixel-identical:
   // the <select> only ever treated an explicit empty string as transparent, leaving
   // null/undefined un-inlined (`background == '' ? 'transparent' : background`), while the
   // virtual-scroll trigger div already collapsed any falsy value, null/undefined included
   // (`background || 'transparent'`) — the two were never the same expression before this
   // method existed, so a single shared fallback can't replace both without picking one.
   getTriggerBackground(collapseFalsy: boolean = true): string {
      const background = this._model.objectFormat.background;

      if(background) {
         return background;
      }

      if(this._model.vizModern) {
         return null;
      }

      return collapseFalsy ? "transparent" : (background === "" ? "transparent" : background);
   }

   // The value list (over 500 labels) is a popup over other assemblies, so it is always opaque.
   // A format background that does not cover it (unset, or alpha below 100%) gives way to the
   // panel's own surface: light, or dark when the assembly is marked dark (Bug #82946).
   get listSeeThrough(): boolean {
      const format = this._model.objectFormat;
      const background = format.background;

      return !background || background === "transparent" || format.alpha < 1;
   }

   // only an opaque format background is written inline; otherwise the surface applies
   get listBackground(): string {
      return this.listSeeThrough ? null : this._model.objectFormat.background;
   }

   // The list takes the palette of the surface it is drawn on. A see-through background gives way
   // to the panel's own surface, dark only for a dark mark (Bug #82946). An opaque fill is the
   // surface, so its own lightness decides, whatever the mark: a dark fill gets the dark palette
   // and a light one the light palette (Bug #83233). The opaque rule applies to modern
   // visualization only, so the legacy list is unchanged.
   get listDark(): boolean {
      if(this.listSeeThrough) {
         return !!this._model.vizDark;
      }

      return !!this._model.vizModern &&
         GuiTool.getContrastColor(this._model.objectFormat.background, null) === "#ffffff";
   }

   @Input() submitted: Observable<boolean>;
   @Output() comboBoxChanged = new EventEmitter();
   @ViewChild(FixedDropdownDirective) dropdown: FixedDropdownDirective;
   @ViewChild("selection") selection: ElementRef;
   @ViewChild("comboBoxInput") input: ElementRef;
   @ViewChild("calendarButton") calendarButton: ElementRef;
   @ViewChild("hour") hourRef: ElementRef;
   @ViewChild("minute") minuteRef: ElementRef;
   @ViewChild("second") secondRef: ElementRef;
   @ViewChild("meridianRef") meridianRef: ElementRef;
   @ViewChild(NgbDatepicker) dp: NgbDatepicker;
   private static readonly SERVER_DATE_TIME_FORMAT: string = "YYYY-MM-DD HH:mm:ss";
   readonly defaultMinDate: NgbDateStruct = {year: 1900, month: 1, day: 1};
   readonly defaultMaxDate: NgbDateStruct = {year: 2050, month: 12, day: 31};
   minDate: NgbDateStruct = this.defaultMinDate;
   maxDate: NgbDateStruct = this.defaultMaxDate;
   firstDayOfWeek: number = 1;
   isDropdownOpen = false;

   selectedDate: {
      year: number,
      month: number,
      day: number
   };

   hours: number;
   minutes: number;
   seconds: number;
   meridian: string = "AM";
   submittedForm: Subscription;
   private unappliedSelection = false;
   FocusRegions = FocusRegions;
   focused: FocusRegions = FocusRegions.NONE;
   // firefox consumes mousedown on <select>, causing the move handling to think mouse
   // is still pressed when mouse is moved afterwards, which moves combobox with mouse
   // even afater mouse is released. check if this is necessary after interactjs has
   // be upgraded (12.3)
   firefox: boolean = GuiTool.isFF();
   // the options are identified by index, not by label, since labels may repeat
   // (e.g. two rows with the same label and different values)
   selectedIndex: number = -1;
   constructor(private socket: ViewsheetClientService,
               private formDataService: CheckFormDataService,
               private formInputService: FormInputService,
               private debounceService: DebounceService,
               protected context: ContextProvider,
               protected dataTipService: DataTipService,
               zone: NgZone,
               private ngbModal: NgbModal,
               private firstDayOfWeekService: FirstDayOfWeekService)
   {
      super(socket, zone, context, dataTipService);
   }

   ngOnInit(): void {
      this.firstDayOfWeekService.getFirstDay().subscribe((model) => {
         this.firstDayOfWeek = model.isoFirstDay;
      });
   }

   ngOnChanges(changes: SimpleChanges) {
      if(this.viewer && changes.submitted && this.submitted) {
         if(this.submittedForm) {
            this.submittedForm.unsubscribe();
            this.submittedForm = null;
         }

         this.submittedForm = this.submitted.subscribe((isSubmitted) => {
            if(isSubmitted && this.unappliedSelection) {
               this.applySelection();
            }
         });
      }
   }

   ngOnDestroy() {
      super.ngOnDestroy();

      if(this.submittedForm) {
         this.submittedForm.unsubscribe();
      }
   }

   toggleDropdown() {
      this.isDropdownOpen = !this.isDropdownOpen;
   }

   selectItem(index: number) {
      this.isDropdownOpen = false;
      this.onSelectIndex(index);
   }

   getLabelIndex(label: string): number {
      return this._model.labels.indexOf(label);
   }

   getValueIndex(value: string): number {
      return this._model.values.indexOf(value);
   }

   get inputPlaceholder(): string {
      switch(this._model.dataType) {
         case XSchema.DATE:
         case XSchema.TIME_INSTANT:
            return this._model.dateFormat || "yyyy-MM-dd";
         case XSchema.TIME:
            return "HH:mm:ss AM[PM]";
         default:
            return "";
      }
   }

   /**
    * Called with a typed label (editable input). A typed label can't tell duplicate labels
    * apart, so the first matching label is used.
    */
   onChange(option: string): void {
      let index = this.getLabelIndex(option);

      if(this.model.editable || index != -1) {
         this.setSelection(option, index != -1 ? this._model.values[index] : option);
      }
   }

   /**
    * Called when an option is picked from the list. The option is identified by its index so
    * that the value of the picked row is used even when another row has the same label.
    */
   onSelectIndex(index: number): void {
      if(index == null || index < 0 || index >= this._model.labels.length) {
         return;
      }

      this.setSelection(this._model.labels[index], this._model.values[index], index);
   }

   private setSelection(label: string, value: any, index?: number): void {
      this.unappliedSelection = true;
      this._model.selectedLabel = label;
      this._model.selectedObject = value;

      if(index != null) {
         this.selectedIndex = index;
      }
      else {
         this.updateSelectedIndex();
      }

      if(this._model.refresh || this.model.writeBackDirectly) {
         this.applySelection();
      }
      else {
         this.formInputService.addPendingValue(this._model.absoluteName,
                                               this._model.selectedObject);
      }
   }

   private updateSelectedIndex(): void {
      this.selectedIndex = this.findSelectedIndex();
   }

   /**
    * Find the option to show as selected. The selected value identifies the row, since labels
    * may repeat. Values are compared as strings (as VSCompound.getIndex does) because the
    * value may come back as a number or a string. Falls back to the first matching label when
    * the value is not in the list (e.g. free text in an editable combo box).
    */
   private findSelectedIndex(): number {
      const model = this._model;

      if(!model || !model.labels) {
         return -1;
      }

      const selected = model.selectedObject;

      // no selection must not match a row with a null or empty value
      if(selected != null && selected !== "" && !!model.values) {
         const key = selected + "";
         const index = model.values.findIndex(v => v != null && v + "" == key);

         if(index >= 0 && index < model.labels.length) {
            return index;
         }
      }

      return model.selectedLabel == null ? -1 : model.labels.indexOf(model.selectedLabel);
   }

   onBlur(option: string): void {
      if(this._model.selectedLabel != option) {
         this.onChange(option);
      }
   }

   onInputDate(text: string): void {
      if(/^\d{4}\-(0?[1-9]|1[012])\-(0?[1-9]|[12][0-9]|3[01])$/.test(text)) {
         let temp = text.split("-");

         const date = {
            year: Number(temp[0]),
            month: Number(temp[1]),
            day: Number(temp[2])
         };

         this.updateDate(date);
      }
      else {
         this.onChange(text);
      }
   }

   onEnter(text: string): void {
      if(!!this.input) {
         this.input.nativeElement.blur();
      }

      this.onInputDate(text);
   }

   labelSearch = (text: Observable<string>) => {
      const model: VSComboBoxModel = this._model;

      return text.pipe(
         debounceTime(200),
         distinctUntilChanged(),
         map((term: string) => {
            if(!!term && !!model) {
               return term.length < 2 ? [] : model.labels.filter(
                  (value: string) => new RegExp(term, "gi").test(value)
               ).splice(0, model.rowCount);
            }

            return [];
         })
      );
   };

   updateDate(date: any): void {
      if(!this.isValidDate(date)) {
         ComponentTool.showMessageDialog(this.ngbModal, "_#(js:Error)",
            "_#(js:viewer.viewsheet.calendar.invalidDateRange)").then(() => {});

         return;
      }

      if(JSON.stringify(date) != JSON.stringify(this.selectedDate)) {
         this.selectedDate = date;
         this.applyDateSelection();
         this.dropdown.close();
      }
   }

   clearCalendar() {
      this.model.selectedLabel = null;
      this.model.selectedObject = null;
      this.model.values = [null];
      this.hours = 0;
      this.minutes = 0;
      this.seconds = 0;
      this.meridian = "AM";
      this.selectedDate = null;

      if(this._model.refresh) {
         const event = new VSInputSelectionEvent(this._model.absoluteName, null);
         this.debounceService.debounce(
            `InputSelectionEvent.${this.model.absoluteName}`,
            (evt, socket) => socket.sendEvent("/events/comboBox/applySelection", evt),
            500, [event, this.socket]);
      }
      else {
         this.formInputService.addPendingValue(this._model.absoluteName, null);
      }
   }

   private isValidDate(date: any): boolean {
      if(this.isDateOnly()) {
         const minDay: NgbDateStruct = Tool.isEmpty(this.model.minDate)
            ? this.defaultMinDate : this.getDate(this.model.minDate);
         const maxDay: NgbDateStruct = Tool.isEmpty(this.model.maxDate)
            ? this.defaultMaxDate : this.getDate(this.model.maxDate);

         // a date has no time component, so only the day may take part in the comparison.
         // otherwise a left over time (e.g. from a previously selected value) pushes the
         // last allowed day past the max, which is the midnight of that same day.
         return this.toDayNumber(date) >= this.toDayNumber(minDay) &&
            this.toDayNumber(date) <= this.toDayNumber(maxDay);
      }

      let min: Date = Tool.isEmpty(this.model.minDate)
         ? new Date(this.defaultMinDate.year, this.defaultMinDate.month - 1, this.defaultMinDate.day)
         : this.getTimeInstant(this.model.minDate);
      let max: Date = Tool.isEmpty(this.model.maxDate)
         ? new Date(this.defaultMaxDate.year, this.defaultMaxDate.month - 1, this.defaultMaxDate.day)
         : this.getTimeInstant(this.model.maxDate);

      return this.getDateTime(date).getTime() >= min.getTime()
         && this.getDateTime(date).getTime() <= max.getTime();
   }

   updateHours(hours: number): void {
      this.hours = hours;
      this.applyDateSelection();
   }

   updateMinutes(minutes: number): void {
      this.minutes = minutes;
      this.applyDateSelection();
   }

   updateSeconds(seconds: number): void {
      this.seconds = seconds;
      this.applyDateSelection();
   }

   updateMeridian(meridian: string): void {
      this.meridian = meridian;
      this.applyDateSelection();
   }

   // called when date/time changed
   private applyDateSelection() {
      if(this.ctrlDown) {
         this.pendingChange = true;
         return;
      }

      const today = new Date();
      const selectedDate = this.selectedDate ? this.selectedDate :
         { year: today.getFullYear(), month: today.getMonth() + 1, day: today.getDate()};

      if(!this.isValidDate(selectedDate)) {
         ComponentTool.showMessageDialog(this.ngbModal, "_#(js:Error)",
            "_#(js:viewer.viewsheet.calendar.invalidDateRange)").then(() => {});

         return;
      }

      // a date is sent as a wall clock date string so that it is parsed in the server
      // timezone instead of being interpreted as an instant
      const value = this.isDateOnly()
         ? dayjs(this.getDateTime(selectedDate)).format(DateTypeFormatter.ISO_8601_DATE_FORMAT)
         : this.getDateTime(selectedDate).getTime();

      if(this._model.refresh) {
         const event = new VSInputSelectionEvent(this._model.absoluteName, value);
         this.debounceService.debounce(
            `InputSelectionEvent.${this.model.absoluteName}`,
            (evt, socket) => socket.sendEvent("/events/comboBox/applySelection", evt),
            500, [event, this.socket]);
      }
      else {
         this.formInputService.addPendingValue(this._model.absoluteName, value);
      }
   }

   private getDateTime(selectedDate: any): Date {
      // a date has no time component, so keep it as a plain local date. moving the instant
      // into the server timezone can push it to the previous day, since the browser and
      // java.util.Date disagree on historical offsets that are not a whole number of minutes
      // (e.g. Asia/Shanghai was +08:05:43 before 1901).
      if(this.isDateOnly()) {
         return new Date(selectedDate.year, selectedDate.month - 1, selectedDate.day, 0, 0, 0, 0);
      }

      let hours: number = this.hours;

      if (this.meridian == "AM" && this.hours == 12) {
         hours = 0;
      } else if (this.meridian == "PM" && this.hours < 12) {
         hours += 12;
      }

      let newDate: Date = new Date(selectedDate.year, selectedDate.month - 1,
         selectedDate.day, hours, this.minutes, this.seconds, 0);

      if (this.model.serverTZ) {
         // first format to a string and then parse date in the server timezone
         newDate = dayjs.tz(
            DateTypeFormatter.format(newDate, DateTypeFormatter.ISO_8601_TIME_INSTANT_FORMAT),
            DateTypeFormatter.ISO_8601_TIME_INSTANT_FORMAT, this.model.serverTZID).toDate();
      }

      return newDate;
   }

   showCalendar(): boolean {
      return this._model.calendar && (this._model.dataType == XSchema.DATE
            || this._model.dataType == XSchema.TIME_INSTANT);
   }

   showTime(): boolean {
      return this._model.calendar && (this._model.dataType == XSchema.TIME_INSTANT
            || this._model.dataType == XSchema.TIME);
   }

   getDateString(): string {
      let dateString = "";

      if(!!this.selectedDate) {
         dateString = this.selectedDate.year + "-" + this.selectedDate.month +
            "-" + this.selectedDate.day;

         if(!!this._model.dateFormat) {
            let instant: TimeInstant = DateTypeFormatter.toTimeInstant(dateString,
               "YYYY-MM-DD");
            dateString = DateTypeFormatter.formatInstant(instant, this._model.dateFormat);
         }
      }

      return dateString;
   }

   getDate(str: string): NgbDateStruct {
      // min/max are already formatted in the server timezone, so for a date they are read as
      // a wall clock date. converting them again would move the bound by a day when the
      // browser and the server are in different timezones.
      if(this.isDateOnly()) {
         let val = dayjs(str, VSComboBox.SERVER_DATE_TIME_FORMAT, true);

         if(!val.isValid()) {
            val = dayjs(str, DateTypeFormatter.ISO_8601_DATE_FORMAT, true);
         }

         if(val.isValid()) {
            const instant = val.toObject() as TimeInstant;
            return {year: instant.years, month: instant.months + 1, day: instant.date};
         }
      }

      let date: Date = this.getTimeInstant(str);
      return {year: date.getFullYear(), month: date.getMonth() + 1, day: date.getDate()};
   }

   private isDateOnly(): boolean {
      return !!this._model && this._model.dataType == XSchema.DATE;
   }

   private toDayNumber(date: NgbDateStruct): number {
      return date.year * 10000 + date.month * 100 + date.day;
   }

   /**
    * Parse the value sent by the server. A date is sent as a wall clock date string and must
    * not be converted through a timezone. Other date types are sent as epoch millis.
    */
   private parseSelectedObject(value: VSComboBoxModel): dayjs.Dayjs {
      if(value.dataType == XSchema.DATE) {
         const dateVal = dayjs(value.selectedObject + "",
                               DateTypeFormatter.ISO_8601_DATE_FORMAT, true);

         if(dateVal.isValid()) {
            return dateVal;
         }
      }

      return value.serverTZ ? dayjs.tz(value.selectedObject, value.serverTZID)
         : dayjs(value.selectedObject);
   }

   getTimeInstant(str: string) {
      let fmt: string = "YYYY-MM-DD HH:mm:ss";

      if (this.model.serverTZ) {
         // first format to a string and then parse date in the server timezone
         return dayjs.tz(
            str,
            fmt, this.model.serverTZID).toDate();
      }

      let instant: TimeInstant = DateTypeFormatter.toTimeInstant(str, fmt);
      return DateTypeFormatter.timeInstantToDate(instant);
   }

   private applySelection(): void {
      this.unappliedSelection = false;
      this.comboBoxChanged.emit(this._model.absoluteName);

      this.formDataService.checkFormData(
         this.socket.runtimeId, this.model.absoluteName, null,
         () => {
            let event =
               new VSInputSelectionEvent(this._model.absoluteName, this._model.selectedObject);
            this.socket.sendEvent("/events/comboBox/applySelection", event);
         },
         () => {
            let event: GetVSObjectModelEvent =
               new GetVSObjectModelEvent(this.model.absoluteName);
            this.socket.sendEvent("/events/vsview/object/model", event);
         }
      );
   }

   /**
    * Keyboard navigation for this component.
    * @param {NavigationKeys} key
    */
   protected navigate(key: NavigationKeys): void {
      if(this.focused == FocusRegions.NONE) {
         if(this._model.dataType == XSchema.TIME) {
            this.focused = FocusRegions.HOUR;
            this.focusOnRegion();
         }
         else if(this.model.editable && !!this.input) {
            this.focused = FocusRegions.INPUT;
            this.focusOnRegion();
         }
         else if(this.model.calendar) {
            this.focused = FocusRegions.CALENDAR;
         }
         else if(!!this.selection) {
            this.focused = FocusRegions.SELECTION;
            this.focusOnRegion();
         }
      }
      else {
         const calendar: boolean = this.showCalendar();
         const time: boolean = this.showTime();

         if(key == NavigationKeys.RIGHT) {
            if(this.model.editable && !this.model.calendar &&
               this.focused == FocusRegions.INPUT)
            {
               this.focused = FocusRegions.SELECTION;
               this.focusOnRegion();
            }
            else if((calendar || time) && (time ? this.focused <= FocusRegions.MERIDIAN :
                  this.focused < FocusRegions.CALENDAR))
            {
               this.focused++;
               this.focusOnRegion();
            }
         }
         else if(key == NavigationKeys.LEFT) {
            if((this._model.dataType == XSchema.TIME &&
               this.focused >= FocusRegions.HOUR) ||
               (calendar && (this.model.editable ? this.focused >= FocusRegions.CALENDAR :
                  this.focused > FocusRegions.CALENDAR)))
            {
               this.focused--;
               this.focusOnRegion();
            }
            else if(this.model.editable && this.focused == FocusRegions.SELECTION) {
               this.focused = FocusRegions.INPUT;
               this.focusOnRegion();
            }
         }
         else if(key == NavigationKeys.SPACE && this.focused == FocusRegions.CALENDAR &&
            !!this.calendarButton)
         {
            this.calendarButton.nativeElement.click();
         }
      }
   }

   /**
    * Focus on the set region.
    */
   private focusOnRegion(): void {
      switch(this.focused) {
         case FocusRegions.NONE:
            break;
         case FocusRegions.SELECTION:
            if(!!this.selection) {
               this.selection.nativeElement.focus();
            }
            break;
         case FocusRegions.INPUT:
            if(!!this.input) {
               this.input.nativeElement.focus();
            }
            break;
         case FocusRegions.CALENDAR:
            if(!!this.calendarButton) {
               this.calendarButton.nativeElement.focus();
            }
            break;
         case FocusRegions.HOUR:
            if(!!this.hourRef) {
               this.hourRef.nativeElement.focus();
            }
            break;
         case FocusRegions.MINUTE:
            if(!!this.minuteRef) {
               this.minuteRef.nativeElement.focus();
            }
            break;
         case FocusRegions.SECOND:
            if(!!this.secondRef) {
               this.secondRef.nativeElement.focus();
            }
            break;
         case FocusRegions.MERIDIAN:
            if(!!this.meridianRef) {
               this.meridianRef.nativeElement.focus();
            }
            break;
      }
   }

   /**
    * Clear selection made by navigating.
    */
   protected clearNavSelection(): void {
      this.focused = FocusRegions.NONE;

      if(!!this.input) {
         this.input.nativeElement.blur();
      }

      if(!!this.selection) {
         this.selection.nativeElement.blur();
      }
   }

   preventPropagation(event: KeyboardEvent) {
      // Allow spaces
      if(event.keyCode === 32) {
         event.stopPropagation();
      }
   }

   private ctrlDown: boolean = false;
   private pendingChange: boolean = false;

   @HostListener("document: keyup", ["$event"])
   onKeyUp(event: KeyboardEvent) {
      if(event.keyCode == 17) {
         this.ctrlDown = false;

         if(this.pendingChange) {
            this.applyDateSelection();
            this.pendingChange = false;
         }
      }
   }

   @HostListener("document: keydown", ["$event"])
   onKeyDown(event: KeyboardEvent) {
      if(event.keyCode == 17) {
         this.ctrlDown = true;
      }
   }

   isSelected(): boolean {
      const vs: any = this.vsInfo;
      return vs.isAssemblyFocused && vs.isAssemblyFocused(this.model.absoluteName);
   }

   selectLabel(event: MouseEvent): void {
      if(this.context.preview) {
         return;
      }

      this.model.labelSelected = true;
   }

   clearLabelSelection(): void {
      if(this.model) {
         this.model.labelSelected = false;
      }
   }
}
