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

import {
   AfterViewChecked, AfterViewInit, ChangeDetectorRef, Component, ElementRef, EventEmitter,
   HostBinding, Input, OnChanges, OnDestroy, OnInit, Output, SimpleChanges
} from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import {
   addMonths, DayLimits, IsoDay, limitsFromRange, monthGrid, parseIso, startOfMonth, weekdayOf
} from "./date-field-days";
import {
   datePlaceholder, formatDay, formatFullDate, formatMessage, formatMonthHeading, invalidDateMessage,
   isQuickRangeOutside, limitsNote, normalizeSelection, parseTypedDate, QUICK_RANGE_IDS,
   quickRangeLabel, QuickRangeDef, weekdayNames
} from "./date-field-format";
import {
   footerHeight, LayoutResult, normalizeDensity
} from "./date-field-layout";
import {
   arrowState, canApply, DateValue, EMPTY_VALUE, initialFocusDay, initialViewMonth, isComplete,
   isLimited,
   moveFocus, pickDay, RangeEnd, sameValue, selectedRow,
   viewFor
} from "./date-field-state";
import { VSCalendarModel } from "../../model/calendar/vs-calendar-model";

export interface DateFieldCommit {
   value: DateValue;
   /** the built-in id when the commit is a quick range (the server resolves it on its own today) */
   quickRange: string | null;
}

export interface DayCell {
   iso: IsoDay;
   n: number;
   label: string;
   outsideMonth: boolean;
   today: boolean;
   selected: boolean;
   cap: boolean;
   band: boolean;
   bandStart: boolean;
   bandEnd: boolean;
   preview: boolean;
   previewEnd: boolean;
   limited: boolean;
   focus: boolean;
}

export interface MonthView {
   heading: string;
   weeks: DayCell[][];
}

export interface QuickRangeItem {
   /** unique in the list, and safe in a selector: a label of a designer entry is free text */
   key: string;
   /** the token: a built-in id or a designer entry's label */
   id: string;
   custom: boolean;
   title: string | null;
   label: string;
   disabled: boolean;
   selected: boolean;
   focus: boolean;
}

let nextId = 0;

const CUSTOM_KEY = "custom";
/** how close to a clipped edge a row may be before it is scrolled: the height of the fade */
const FADE = 16;

/**
 * The panel of the Date field (Bug #85437): quick ranges, one or two months, the footer with the
 * date inputs, the reserved message line. It owns the pending (uncommitted) edit and never
 * changes the closed box: the box shows the committed value only.
 */
@Component({
   selector: "date-field-panel",
   templateUrl: "date-field-panel.component.html",
   styleUrls: ["date-field-panel.component.scss"],
   standalone: true,
   imports: [NgTemplateOutlet]
})
export class DateFieldPanelComponent
   implements OnInit, AfterViewInit, AfterViewChecked, OnChanges, OnDestroy
{
   @Input() model: VSCalendarModel;
   @Input() layout: LayoutResult;
   @Input() committed: DateValue = EMPTY_VALUE;
   @Input() locale: string = "en-US";
   @Input() firstDayOfWeek: number = 0;
   @Input() coarse: boolean = false;
   /** the message of the server's clamp or swap, shown in the message line as a clamp message */
   @Input() serverMessage: string = null;
   @Input() panelId: string = "date-field-panel-" + (++nextId);
   @Output() commit = new EventEmitter<DateFieldCommit>();
   @Output() clear = new EventEmitter<void>();
   /** the panel asks to be closed; the owner closes it and returns the focus to the box */
   @Output() close = new EventEmitter<void>();
   /** a typed value is invalid: the box shows its red border while the panel is open */
   @Output() invalidChange = new EventEmitter<boolean>();
   readonly id = nextId;
   pending: DateValue = EMPTY_VALUE;
   viewMonth: IsoDay;
   focusDay: IsoDay;
   hoverDay: IsoDay = null;
   months: MonthView[] = [];
   weekdays: string[] = [];
   quickItems: QuickRangeItem[] = [];
   quickFocus: string = null;
   startText = "";
   endText = "";
   /** the input whose date the next day pick replaces; null until the user enters an input */
   activeEnd: RangeEnd = null;
   private lastValid = {start: "", end: ""};
   invalid = {start: false, end: false};
   errorMessage: string = null;
   clampMessage: string = null;
   monthAnnouncement = "";
   limits: DayLimits = {min: null, max: null};
   private timer: any;
   /** A mouse or touch press on a quick range row is under way. */
   rowPressed = false;

   constructor(private host: ElementRef<HTMLElement>, private cdr: ChangeDetectorRef) {
   }

   @HostBinding("class.dropdown-datepicker") readonly datepickerClass = true;
   @HostBinding("class.date-field-panel") readonly panelClass = true;
   @HostBinding("class.viz-modern") get vizModern() { return !!this.model?.vizModern; }
   @HostBinding("class.viz-dark") get vizDark() { return !!this.model?.vizDark; }
   @HostBinding("class.viz-density-dense") get dense() { return this.density === "dense"; }
   @HostBinding("class.viz-density-compact") get compact() { return this.density === "compact"; }
   @HostBinding("class.viz-density-comfortable") get comfortable() {
      return this.density === "comfortable";
   }
   @HostBinding("class.dfp-coarse") get coarseClass() { return this.coarse; }
   @HostBinding("style.width.px") get hostWidth() { return this.layout?.width; }

   get density(): string {
      return normalizeDensity(this.model?.vizDensity);
   }

   get singleDate(): boolean {
      return !this.model.dateRange;
   }

   get label(): string {
      return this.singleDate ? "_#(Choose date)" : "_#(Choose dates)";
   }

   get messageId(): string {
      return this.panelId + "-msg";
   }

   get submitOnChange(): boolean {
      return !!this.model.submitOnChange;
   }

   /** Cancel and Apply exist only for a Date range with Submit on Change off */
   get hasButtons(): boolean {
      return !this.singleDate && !this.submitOnChange;
   }

   get buttonsWrapped(): boolean {
      return this.hasButtons && this.layout?.layout !== "two";
   }

   get quickRanges(): QuickRangeDef[] {
      return (this.model.quickRanges || []) as QuickRangeDef[];
   }

   get showLiveNote(): boolean {
      const range = this.quickRanges.find(r => r.id === this.pending.token);
      return !!this.pending.token && !this.singleDate && range?.live !== false;
   }

   get liveNote(): string {
      const range = this.quickRanges.find(r => r.id === this.pending.token);
      return formatMessage("_#(js:{0} moves with today: it is re-evaluated each time the dashboard opens.)",
                           quickRangeLabel(range ? range.id : this.pending.token));
   }

   get message(): string {
      if(this.errorMessage) {
         return this.errorMessage;
      }

      return this.clampMessage || this.serverMessage ||
         limitsNote(this.enabledRanges(), this.limits, this.model.selectedDateFormat, this.locale);
   }

   get messageKind(): "error" | "clamp" | "note" | "" {
      if(this.errorMessage) {
         return "error";
      }

      if(this.clampMessage || this.serverMessage) {
         return "clamp";
      }

      return this.message ? "note" : "";
   }

   get applyEnabled(): boolean {
      return canApply(this.pending, this.committed, this.singleDate,
                      this.invalid.start || this.invalid.end);
   }

   get todayIso(): IsoDay {
      return this.model.today;
   }

   get footerHeight(): number {
      return footerHeight(this.coarse, this.buttonsWrapped);
   }

   get datePlaceholder(): string {
      return datePlaceholder(this.model.selectedDateFormat, this.locale);
   }

   get exampleText(): string {
      return formatDay(this.model.today, this.model.selectedDateFormat, this.locale);
   }

   ngOnInit(): void {
      this.init();
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["committed"] && !changes["committed"].firstChange &&
         !sameValue(changes["committed"].previousValue || EMPTY_VALUE, this.committed))
      {
         // the server answered a commit: the panel (still open after Clear) shows it
         this.pending = {...this.committed};
         this.syncInputs();
      }

      if(changes["model"] && !changes["model"].firstChange || changes["layout"] ||
         changes["firstDayOfWeek"] || changes["serverMessage"])
      {
         this.limits = limitsFromRange(this.model?.range);
         this.rebuild();
      }
   }

   ngAfterViewInit(): void {
      // focus moves to the selected day, else today pulled into Min/Max
      this.timer = setTimeout(() => this.focusCell(this.focusDay), 0);
   }

   ngAfterViewChecked(): void {
      const selected = this.quickItems.find(i => i.selected)?.key ?? null;

      // a newly selected row is scrolled into view
      if(selected !== this.shownSelection) {
         this.shownSelection = selected;
         this.scrollRowIntoView(selected);
      }

      this.updateScrollCue();
   }

   ngOnDestroy(): void {
      clearTimeout(this.timer);
   }

   private init(): void {
      this.limits = limitsFromRange(this.model.range);
      this.pending = {...this.committed};
      this.focusDay = initialFocusDay(this.pending, this.model.today, this.limits);
      this.viewMonth = initialViewMonth(this.pending, this.model.today, this.limits,
                                        this.layout?.months || 1);
      this.quickFocus = this.quickItemsFocus();
      this.syncInputs();
      this.rebuild();
   }

   private enabledRanges(): QuickRangeDef[] {
      return this.quickRanges;
   }

   private quickItemsFocus(): string {
      const sel = selectedRow(this.pending);
      const items = this.quickRanges;
      const selected = sel && items.findIndex(r => r.id === sel);

      if(sel && !this.pending.token) {
         return CUSTOM_KEY;
      }

      if(selected != null && selected >= 0) {
         return this.keyOf(sel);
      }

      const first = items.find(r => !this.rangeOutside(r));
      return first ? this.keyOf(first.id) : CUSTOM_KEY;
   }

   private keyOf(token: string): string {
      return QUICK_RANGE_IDS.indexOf(token) >= 0 ? token :
         "entry-" + this.quickRanges.filter(r => QUICK_RANGE_IDS.indexOf(r.id) < 0)
            .findIndex(r => r.id === token);
   }

   rangeOutside(range: QuickRangeDef): boolean {
      return isQuickRangeOutside(range, this.limits);
   }

   private syncInputs(): void {
      const fmt = this.model.selectedDateFormat;
      this.startText = this.pending.start ? formatDay(this.pending.start, fmt, this.locale) : "";
      this.endText = this.pending.end ? formatDay(this.pending.end, fmt, this.locale) : "";
      this.lastValid = {start: this.startText, end: this.endText};
   }

   /** Rebuilds what the template draws from the state. */
   rebuild(): void {
      if(!this.model || !this.viewMonth) {
         return;
      }

      const monthCount = this.layout?.months || 1;
      const today = this.model.today;
      const p = this.pending;
      const hover = this.singleDate ? null : this.hoverDay;
      // the hover preview runs from the end already set towards the one the next pick sets
      const forward = !!p.start && !p.end && !!hover && this.activeEnd !== "start" &&
         hover >= p.start;
      const backward = !p.start && !!p.end && !!hover && this.activeEnd === "start" &&
         hover <= p.end;
      const lo = p.start && p.end || forward ? p.start : backward ? hover : null;
      const hi = p.start && p.end || backward ? p.end : forward ? hover : null;
      this.weekdays = weekdayNames(this.firstDayOfWeek, this.locale);
      this.months = [];

      for(let k = 0; k < monthCount; k++) {
         const first = addMonths(this.viewMonth, k);
         const days = monthGrid(first, this.firstDayOfWeek);
         const weeks: DayCell[][] = [];

         days.forEach((iso, i) => {
            const parts = parseIso(iso);
            const limited = isLimited(iso, this.limits);
            const isStart = !!p.start && iso === p.start;
            const isEnd = !!p.end && iso === p.end && !this.singleDate;
            const cap = isStart || isEnd || this.singleDate && !!p.start && iso === p.start;
            const between = !!lo && !!hi && iso > lo && iso < hi;
            const previewing = forward || backward;
            const inPreview = previewing && iso >= lo && iso <= hi;
            const cell: DayCell = {
               iso, n: parts.day,
               label: limited ?
                  formatMessage("_#(js:{0}, outside the allowed dates)", formatFullDate(iso, this.locale)) :
                  formatFullDate(iso, this.locale),
               outsideMonth: iso.substring(0, 7) !== first.substring(0, 7),
               today: iso === today,
               selected: cap || (!!p.start && !!p.end && between),
               cap,
               band: between || (!!lo && !!hi && lo !== hi && (iso === lo || iso === hi)),
               bandStart: !!lo && !!hi && lo !== hi && iso === lo,
               bandEnd: !!lo && !!hi && lo !== hi && iso === hi,
               preview: inPreview,
               previewEnd: previewing && iso === hover && lo !== hi,
               limited,
               focus: iso === this.focusDay
            };

            if(i % 7 === 0) {
               weeks.push([]);
            }

            weeks[weeks.length - 1].push(cell);
         });

         this.months.push({heading: formatMonthHeading(first, this.locale), weeks});
      }

      this.quickItems = this.quickRanges.map(r => {
         const key = this.keyOf(r.id);
         const disabled = this.rangeOutside(r);
         const label = quickRangeLabel(r.id);
         return {
            key, id: r.id, custom: false, label, disabled,
            // a long designer label is cut with an ellipsis: the tooltip has all of it
            title: disabled ? "_#(Outside the allowed dates)" :
               key.startsWith("entry-") ? label : null,
            selected: this.pending.token === r.id,
            focus: this.quickFocus === key
         };
      });
      this.quickItems.push({
         key: CUSTOM_KEY, id: CUSTOM_KEY, custom: true, title: null, label: "_#(Custom range)",
         disabled: false,
         selected: !this.pending.token && !!(this.pending.start || this.pending.end),
         focus: this.quickFocus === CUSTOM_KEY
      });
   }

   /** The rows that scroll: all but the pinned Custom range. */
   get scrollItems(): QuickRangeItem[] {
      return this.quickItems.filter(i => !i.custom);
   }

   get customItems(): QuickRangeItem[] {
      return this.quickItems.filter(i => i.custom);
   }

   private get scroller(): HTMLElement | null {
      return this.layout?.chips ? null :
         this.host.nativeElement.querySelector<HTMLElement>(".dfp-qr-scroll");
   }

   private quickElement(key: string): HTMLElement | null {
      return this.host.nativeElement.querySelector<HTMLElement>("[data-quick=\"" + key + "\"]");
   }

   /**
    * A row focused by the keyboard is scrolled clear. One focused by a mouse or touch press stays
    * put: a list that moves before the release loses the click.
    */
   onRowFocus(key: string): void {
      if(!this.rowPressed) {
         this.scrollRowIntoView(key);
      }

      this.rowPressed = false;
   }

   /**
    * Scrolls the column so that the row is clear of a clipped edge and its fade. The scroll box
    * has 4px of padding around the rows for the focus ring.
    */
   scrollRowIntoView(key: string | null): void {
      const box = this.scroller;
      const row = key && this.quickElement(key);

      if(!box || !row || !box.contains(row)) {
         return;
      }

      const top = row.offsetTop - 4;
      const bottom = top + row.offsetHeight;
      const view = box.clientHeight - 8;

      if(top - FADE < box.scrollTop) {
         box.scrollTop = Math.max(0, top - FADE);
      }
      else if(bottom + FADE > box.scrollTop + view) {
         box.scrollTop = Math.min(box.scrollHeight - box.clientHeight, bottom + FADE - view);
      }

      this.updateScrollCue();
   }

   /** The thumb and the fades of the clipped edges, drawn only when the rows do not fit. */
   updateScrollCue(): void {
      const box = this.scroller;

      if(!box) {
         return;
      }

      const root = this.host.nativeElement;
      const thumb = root.querySelector<HTMLElement>(".dfp-qr-thumb");
      const top = root.querySelector<HTMLElement>(".dfp-qr-fade--top");
      const bottom = root.querySelector<HTMLElement>(".dfp-qr-fade--bottom");

      if(!thumb || !top || !bottom) {
         return;
      }

      const range = box.scrollHeight - box.clientHeight;
      const view = box.clientHeight - 8;
      thumb.hidden = range <= 0;
      top.hidden = range <= 0 || box.scrollTop <= 0;
      bottom.hidden = range <= 0 || box.scrollTop >= range - 0.5;

      if(range > 0) {
         const size = Math.max(16, view * box.clientHeight / box.scrollHeight);
         thumb.style.height = size + "px";
         thumb.style.top = box.scrollTop / range * (view - size) + "px";
      }
   }

   get arrows(): {prevDisabled: boolean, nextDisabled: boolean} {
      return arrowState(this.viewMonth, this.layout?.months || 1, this.limits);
   }

   // ---------------------------------------------------------------- picking

   onDayClick(cell: DayCell): void {
      if(cell.limited) {
         return;
      }

      this.focusDay = cell.iso;
      this.pick(cell.iso);
   }

   private pick(day: IsoDay): void {
      this.clearMessages();
      const result = pickDay(this.pending, day, this.singleDate, this.activeEnd);
      this.pending = result.value;

      this.advanceToMissingEnd();

      this.hoverDay = null;
      this.syncInputs();
      this.rebuild();

      if(this.singleDate) {
         // Single date has no Apply: a pick commits and closes at once
         this.doCommit(null);
      }
      else if(result.complete && this.submitOnChange) {
         this.doCommit(null);
      }
   }

   pickQuickRange(item: QuickRangeItem): void {
      if(item.disabled) {
         return;
      }

      this.clearMessages();
      this.editToken = null;
      this.activeEnd = null;
      this.quickFocus = item.key;

      if(item.custom) {
         // Custom range is the state of a hand-picked range: choosing it only marks it
         this.pending = {...this.pending, token: null};
         this.rebuild();
         return;
      }

      const range = this.quickRanges.find(r => r.id === item.id);
      this.pending = {start: range.from, end: range.to, token: range.id};
      this.viewMonth = startOfMonth(range.from);
      this.focusDay = range.from;
      this.syncInputs();
      this.rebuild();

      if(this.submitOnChange) {
         this.doCommit(range.id);
      }
   }

   onHover(day: IsoDay): void {
      if(this.hoverDay !== day) {
         this.hoverDay = day;
         this.rebuild();
      }
   }

   /** Clear removes the dates and the token and commits at once; the panel stays open. */
   onClear(): void {
      this.clearMessages();
      this.activeEnd = null;
      this.pending = {...EMPTY_VALUE};
      this.syncInputs();
      this.setInvalid(false, false);
      this.rebuild();
      this.clear.emit();
   }

   onToday(): void {
      if(this.model.today) {
         this.pick(this.model.today);
      }
   }

   onCancel(): void {
      this.close.emit();
   }

   onApply(): void {
      if(this.applyEnabled) {
         this.doCommit(this.pending.token);
      }
   }

   private doCommit(quickRange: string | null): void {
      const norm = normalizeSelection(this.pending, this.limits, this.singleDate,
                                      this.model.selectedDateFormat, this.locale);
      const value: DateValue = {start: norm.start, end: norm.end,
                                token: quickRange ? this.pending.token : null};
      this.commit.emit({value, quickRange});
      this.close.emit();
   }

   // ---------------------------------------------------------------- typing

   /** Entering an input of a range makes the day picks edit that end only. */
   onInputFocus(role: RangeEnd): void {
      if(!this.singleDate) {
         this.activeEnd = role;
         this.rebuild();
      }
   }

   onInput(role: "start" | "end", event: Event): void {
      const text = (event.target as HTMLInputElement).value;

      if(role === "end") {
         this.endText = text;
      }
      else {
         this.startText = text;
      }

      // the error clears on the next keystroke in the input; the first edit selects Custom
      // range at once and hides the "moves with today" note
      this.errorMessage = null;
      this.setInvalid(role === "start" ? false : this.invalid.start,
                      role === "end" ? false : this.invalid.end);

      if(this.pending.token) {
         // kept so that abandoning the edit (Escape) restores the quick range and its note
         this.editToken = this.pending.token;
         this.pending = {...this.pending, token: null};
      }
      else if(!this.editToken && this.committed?.token && !this.pending.token &&
              (this.pending.start || null) === (this.committed.start || null) &&
              (this.pending.end || null) === (this.committed.end || null))
      {
         // a new edit session on a live range whose token an earlier session already replaced
         this.editToken = this.committed.token;
      }

      this.clampMessage = null;
      this.rebuild();
   }

   /** Enter or leaving the input parses it; returns true when the value is valid or empty. */
   parseInput(role: "start" | "end"): boolean {
      const text = (role === "end" ? this.endText : this.startText).trim();
      const role2 = this.singleDate ? "single" : role;

      // a blur or Enter on an untouched input must not turn a live quick range into dates
      if(text === this.lastValid[role].trim()) {
         if(this.invalid[role]) {
            this.errorMessage = null;
            this.setInvalid(role === "start" ? false : this.invalid.start,
                            role === "end" ? false : this.invalid.end);
            this.rebuild();
         }

         return true;
      }

      if(!text) {
         if(role === "end" && !this.singleDate) {
            this.pending = {...this.pending, end: null};
            this.lastValid = {...this.lastValid, end: ""};
            this.setInvalid(this.invalid.start, false);
            this.advanceToMissingEnd();
            this.rebuild();
            return true;
         }

         if(role === "start") {
            // an empty begin clears the value
            this.pending = {start: null, end: this.singleDate ? null : this.pending.end, token: null};
            this.lastValid = {...this.lastValid, start: ""};
            this.setInvalid(false, this.invalid.end);
            this.advanceToMissingEnd();
            this.rebuild();
            return true;
         }
      }

      const day = parseTypedDate(text, this.model.selectedDateFormat, this.locale);

      if(!day) {
         this.errorMessage = invalidDateMessage(role2 as any, this.exampleText);
         this.setInvalid(role === "start" || this.invalid.start, role === "end" || this.invalid.end);
         this.rebuild();
         return false;
      }

      this.errorMessage = null;
      this.editToken = null;
      let next: DateValue = {
         start: role === "start" ? day : this.pending.start,
         end: this.singleDate ? null : role === "end" ? day : this.pending.end,
         token: null
      };
      const norm = normalizeSelection(next, this.limits, this.singleDate,
                                      this.model.selectedDateFormat, this.locale);
      this.clampMessage = norm.message;
      next = {start: norm.start, end: norm.end, token: null};
      this.pending = next;
      this.advanceToMissingEnd();
      this.setInvalid(role === "start" ? false : this.invalid.start,
                      role === "end" ? false : this.invalid.end);
      const shown = next.start || next.end;

      if(shown) {
         this.focusDay = next.start || next.end;
         this.viewMonth = viewFor(this.focusDay, this.viewMonth, this.layout?.months || 1);
      }

      this.syncInputs();
      this.rebuild();
      return true;
   }

   onInputEnter(role: "start" | "end", event: Event): void {
      if((<KeyboardEvent> event).isComposing) {
         return;
      }

      event.preventDefault();

      if(!this.parseInput(role)) {
         return;
      }

      if(this.singleDate) {
         if(this.pending.start) {
            this.doCommit(null);
         }
      }
      else if(this.submitOnChange && isComplete(this.pending, false) &&
         !sameValue(this.pending, this.committed))
      {
         this.doCommit(null);
      }
   }

   onInputBlur(role: "start" | "end"): void {
      this.parseInput(role);
   }

   /**
    * After a pick or a typed date left one end of the range empty, in one-end mode, the next day
    * pick fills that end rather than replacing the one just set.
    */
   private advanceToMissingEnd(): void {
      if(this.activeEnd && !isComplete(this.pending, false)) {
         this.activeEnd = this.pending.start ? "end" : "start";
      }
   }

   private setInvalid(start: boolean, end: boolean): void {
      const was = this.invalid.start || this.invalid.end;
      this.invalid = {start, end};

      if(was !== (start || end)) {
         this.invalidChange.emit(start || end);
      }
   }

   private clearMessages(): void {
      this.clampMessage = null;
      this.errorMessage = null;
      this.setInvalid(false, false);
   }

   private shownSelection: string | null = null;

   /** The quick range token a text edit replaced with Custom range, until the edit ends. */
   private editToken: string | null = null;

   /** The text in an input differs from the last valid value (Escape restores it first). */
   private inputDirty(el: HTMLInputElement): "start" | "end" | null {
      const role = el.getAttribute("data-role") as "start" | "end";

      if(!role) {
         return null;
      }

      return el.value !== (role === "end" ? this.lastValid.end : this.lastValid.start) ? role : null;
   }

   // ---------------------------------------------------------------- keyboard

   onRootKeydown(event: KeyboardEvent): void {
      // Escape and Enter belong to the input method while a composition is open
      if(event.isComposing || event.keyCode === 229) {
         return;
      }

      if(event.key === "Escape" || event.key === "Esc") {
         const el = event.target as HTMLInputElement;
         const dirty = el && el.tagName === "INPUT" ? this.inputDirty(el) : null;
         event.stopPropagation();
         event.preventDefault();

         if(dirty) {
            // the topmost layer first: restore the input's text
            if(dirty === "end") {
               this.endText = this.lastValid.end;
            }
            else {
               this.startText = this.lastValid.start;
            }

            this.errorMessage = null;
            this.setInvalid(dirty === "start" ? false : this.invalid.start,
                            dirty === "end" ? false : this.invalid.end);

            // no pending edit left: the quick range selection and its note come back
            const other = this.host.nativeElement.querySelector<HTMLInputElement>("input:not([data-role=\"" + dirty + "\"])");

            if(this.editToken && !this.pending.token && !(other && this.inputDirty(other))) {
               this.pending = {...this.pending, token: this.editToken};
               this.quickFocus = this.keyOf(this.editToken);
            }

            this.editToken = null;
            this.rebuild();
            this.cdr.detectChanges();
         }
         else {
            this.close.emit();
         }

         return;
      }

      if(event.key === "Tab") {
         this.trapTab(event);
      }
   }

   private focusables(): HTMLElement[] {
      const root = this.host.nativeElement;
      return Array.from(root.querySelectorAll<HTMLElement>(
         "button:not([disabled]), input:not([disabled]), [tabindex=\"0\"]"));
   }

   /** Focus stays inside the open panel and wraps. */
   private trapTab(event: KeyboardEvent): void {
      const list = this.focusables();

      if(!list.length) {
         return;
      }

      const first = list[0];
      const last = list[list.length - 1];
      const active = document.activeElement;

      if(event.shiftKey && (active === first || !this.host.nativeElement.contains(active))) {
         event.preventDefault();
         last.focus();
      }
      else if(!event.shiftKey && (active === last || !this.host.nativeElement.contains(active))) {
         event.preventDefault();
         first.focus();
      }
   }

   onGridKeydown(event: KeyboardEvent): void {
      const key = event.key;

      if(key === "Enter" || key === " " || key === "Spacebar") {
         event.preventDefault();

         if(!isLimited(this.focusDay, this.limits)) {
            this.pick(this.focusDay);
            this.focusCell(this.focusDay);
         }

         return;
      }

      const next = moveFocus(this.focusDay, key, event.shiftKey, this.firstDayOfWeek, weekdayOf);

      if(!next) {
         return;
      }

      event.preventDefault();
      this.moveFocusTo(next);
   }

   private moveFocusTo(day: IsoDay): void {
      const lim = this.limits;

      // no month exists before Min or after Max
      if(lim.min && day < startOfMonth(lim.min)) {
         day = startOfMonth(lim.min);
      }
      else if(lim.max && day > lim.max && startOfMonth(day) > startOfMonth(lim.max)) {
         day = lim.max;
      }

      const before = this.viewMonth;
      this.focusDay = day;
      this.viewMonth = viewFor(day, this.viewMonth, this.layout?.months || 1);

      // arrowing with one end of a range set shows the hover preview
      if(!this.singleDate && !this.pending.start !== !this.pending.end) {
         this.hoverDay = day;
      }

      if(before !== this.viewMonth) {
         this.monthAnnouncement = formatMonthHeading(day, this.locale);
      }

      this.rebuild();
      this.cdr.detectChanges();
      this.focusCell(day);
   }

   focusCell(day: IsoDay): void {
      // with two months a day is also drawn greyed beside the next or previous month
      const cell = "[data-day=\"" + day + "\"]";
      const el = this.host.nativeElement.querySelector<HTMLElement>(
         cell + ":not(.dfp-cell--outside)") ||
         this.host.nativeElement.querySelector<HTMLElement>(cell);

      if(el) {
         el.focus({preventScroll: true});
      }
   }

   /** The arrows move a month; the heading is plain text. */
   moveMonth(delta: number): void {
      const state = this.arrows;

      if(delta < 0 && state.prevDisabled || delta > 0 && state.nextDisabled) {
         return;
      }

      this.viewMonth = startOfMonth(addMonths(this.viewMonth, delta));
      this.monthAnnouncement = formatMonthHeading(this.viewMonth, this.locale);
      this.focusDay = addMonths(this.focusDay, delta);
      this.rebuild();
   }

   onQuickKeydown(event: KeyboardEvent): void {
      const horizontal = !!this.layout?.chips;
      const items = this.quickItems.filter(i => !i.disabled);

      if(!items.length) {
         return;
      }

      let index = items.findIndex(i => i.key === this.quickFocus);
      const key = event.key;
      const nextKey = horizontal ? "ArrowRight" : "ArrowDown";
      const prevKey = horizontal ? "ArrowLeft" : "ArrowUp";

      if(key === nextKey) {
         index = Math.min(items.length - 1, index + 1);
      }
      else if(key === prevKey) {
         index = Math.max(0, index - 1);
      }
      else if(horizontal && (key === "ArrowDown" || key === "ArrowUp")) {
         index = this.rowNeighbour(items, index, key === "ArrowDown" ? 1 : -1);
      }
      else if(key === "Home") {
         index = 0;
      }
      else if(key === "End") {
         index = items.length - 1;
      }
      else if(key === "Enter" || key === " " || key === "Spacebar") {
         event.preventDefault();
         const item = items[Math.max(0, index)];

         if(item) {
            this.pickQuickRange(item);
         }

         return;
      }
      else {
         return;
      }

      event.preventDefault();
      this.quickFocus = items[Math.max(0, index)].key;
      this.rebuild();
      this.cdr.detectChanges();
      this.quickElement(this.quickFocus)?.focus({preventScroll: true});
      this.scrollRowIntoView(this.quickFocus);
   }

   /** Up/Down in the chip row: the chip nearest above or below, by position. */
   private rowNeighbour(items: QuickRangeItem[], index: number, dir: number): number {
      const els = items.map(i => this.quickElement(i.key));
      const cur = els[Math.max(0, index)];

      if(!cur) {
         return index;
      }

      const cr = cur.getBoundingClientRect();
      let best = index;
      let bestDist = Infinity;

      els.forEach((el, i) => {
         if(!el) {
            return;
         }

         const r = el.getBoundingClientRect();
         const rowDelta = (r.top - cr.top) * dir;

         if(rowDelta > 2) {
            const dist = rowDelta * 1000 + Math.abs(r.left - cr.left);

            if(dist < bestDist) {
               bestDist = dist;
               best = i;
            }
         }
      });

      return best;
   }

   trackIso(index: number, cell: DayCell): string {
      return cell.iso;
   }
}
