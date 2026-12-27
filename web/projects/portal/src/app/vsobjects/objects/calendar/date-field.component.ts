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
   ChangeDetectorRef, Component, DoCheck, ElementRef, EventEmitter, HostBinding, Input, NgZone,
   OnDestroy, Optional, Output, TemplateRef, ViewChild
} from "@angular/core";
import { GuiTool } from "../../../common/util/gui-tool";
import { FirstDayOfWeekService } from "../../../common/services/first-day-of-week.service";
import { DropdownRef } from "../../../widget/fixed-dropdown/fixed-dropdown-ref";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { VSCalendarModel } from "../../model/calendar/vs-calendar-model";
import { DateFieldCommit, DateFieldPanelComponent } from "./date-field-panel.component";
import { limitsFromRange } from "./date-field-days";
import { compactRange, formatDay, longRange, quickRangeLabel } from "./date-field-format";
import { accessibleName, chooseSummary, LadderResult, TextMeasure } from "./date-field-ladder";
import { layoutByRoom, LayoutResult, normalizeDensity, densityMetrics } from "./date-field-layout";
import { DateValue, EMPTY_VALUE, sameValue } from "./date-field-state";

let nextBoxId = 0;

/**
 * The closed Date field (Bug #85437): one read-only summary control that opens the panel. The box
 * always shows the committed value; the panel owns the pending edit.
 */
@Component({
   selector: "date-field",
   templateUrl: "date-field.component.html",
   styleUrls: ["date-field.component.scss"],
   imports: [DateFieldPanelComponent],
   standalone: true
})
export class DateFieldComponent implements DoCheck, OnDestroy {
   @Input() model: VSCalendarModel;
   /** false while the Composer designs the object: the box is drawn, the panel does not open */
   @Input() interactive: boolean = true;
   /** the server's clamp or swap message for the panel's message line */
   @Input() serverMessage: string = null;
   @Output() commit = new EventEmitter<DateFieldCommit>();
   @Output() clear = new EventEmitter<void>();
   /** the panel that showed the server message has closed */
   @Output() messageSeen = new EventEmitter<void>();
   @ViewChild("box", {static: true}) boxRef: ElementRef<HTMLElement>;
   @ViewChild("panelTemplate", {static: true}) panelTemplate: TemplateRef<any>;
   readonly panelId = "date-field-panel-" + (++nextBoxId);
   committed: DateValue = EMPTY_VALUE;
   ladder: LadderResult = null;
   layout: LayoutResult = null;
   open = false;
   invalidOpen = false;
   coarse = false;
   locale = "en-US";
   firstDayOfWeek = 0;
   private ref: DropdownRef = null;
   private openOnMousedown = false;
   private ladderKey: string = null;
   private widthCache = new Map<string, number>();
   private canvas: CanvasRenderingContext2D = null;
   private fontFamily: string = null;
   measure: TextMeasure = (text, size, weight) => this.measureText(text, size, weight);

   constructor(private dropdownService: FixedDropdownService, private zone: NgZone,
               private cdr: ChangeDetectorRef,
               @Optional() firstDay: FirstDayOfWeekService)
   {
      this.locale = (typeof document !== "undefined" && document.documentElement.lang) ||
         (typeof navigator !== "undefined" && navigator.language) || "en-US";

      if(firstDay) {
         firstDay.getFirstDay().subscribe(m => {
            this.firstDayOfWeek = ((m.javaFirstDay || 1) - 1) % 7;
         });
      }
   }

   // author-set formats (Bug #85437): the box takes the object's own text colour and background
   // and the title's colour; a value the author did not set stays with the mark's tokens
   @HostBinding("style.--df-text") get authorText(): string {
      return this.model?.objectFormat?.foreground || null;
   }

   @HostBinding("style.--df-surface") get authorSurface(): string {
      const background = this.model?.objectFormat?.background || null;

      // the modern default tier's translucent card tint (VSObjectChromeDefaults.CARD_TINT_*) is
      // not an author colour: the box keeps its opaque surface token, white or dark
      return background && /^rgba\(\s*170\s*,\s*170\s*,\s*170\s*,\s*0?\.150*\s*\)$/i.test(background) ?
         null : background;
   }

   @HostBinding("style.--df-muted") get authorTitle(): string {
      return this.model?.titleFormat?.foreground || null;
   }

   @HostBinding("class.viz-modern") get vizModern() { return !!this.model?.vizModern; }
   @HostBinding("class.viz-dark") get vizDark() { return !!this.model?.vizDark; }
   @HostBinding("class.viz-density-dense") get dense() { return this.density === "dense"; }
   @HostBinding("class.viz-density-comfortable") get comfortable() {
      return this.density === "comfortable";
   }
   @HostBinding("class.viz-density-compact") get compact() { return this.density === "compact"; }

   get density(): string {
      return normalizeDensity(this.model?.vizDensity);
   }

   get enabled(): boolean {
      return this.model.enabled !== false;
   }

   get singleDate(): boolean {
      return !this.model.dateRange;
   }

   get boxHeight(): number {
      return this.model.dateFieldHeight || densityMetrics(this.density).boxHeight;
   }

   get boxWidth(): number {
      return this.model.objectFormat?.width || 0;
   }

   get title(): string {
      return this.model.titleVisible && this.model.title ? this.model.title : null;
   }

   get placeholder(): string {
      return this.singleDate ? "_#(Select date)" : "_#(Select dates)";
   }

   get quickName(): string {
      const token = this.committed.token;
      return token && !this.singleDate ? quickRangeLabel(token) : null;
   }

   get name(): string {
      return accessibleName(this.title, this.ladder?.fullText === this.placeholder ? "" :
                            this.ladder?.fullText, "_#(No dates selected)");
   }

   /** All time and a fixed-day designer entry do not move with today: no pill, no description */
   private get isLive(): boolean {
      const token = this.committed.token;
      const range = (this.model.quickRanges || []).find(r => r.id === token);
      return (range ? range.live : this.model.quickRangeLive) !== false;
   }

   get description(): string {
      return this.ladder?.pillShown || this.ladderWantsPill() ? "_#(Live: moves with today)" : null;
   }

   /** the full text when the summary is shorter than it, and the pill when it was dropped */
   get tooltip(): string {
      if(!this.ladder || this.ladder.step === 0) {
         return null;
      }

      const live = this.ladderWantsPill() && !this.ladder.pillShown ?
         " (_#(Live: moves with today))" : "";
      return this.ladder.step > 1 || live ? this.ladder.fullText + live : null;
   }

   private ladderWantsPill(): boolean {
      return !!this.quickName && !!this.committed.start && this.isLive;
   }

   ngDoCheck(): void {
      if(!this.model) {
         return;
      }

      const next: DateValue = {
         start: this.model.selectedStart || null,
         end: this.singleDate ? null : this.model.selectedEnd || null,
         token: !this.singleDate ? this.model.quickRangeToken || null : null
      };

      if(!sameValue(next, this.committed)) {
         this.committed = next;
      }

      this.coarse = typeof window !== "undefined" && !!window.matchMedia &&
         window.matchMedia("(pointer: coarse)").matches;
      const key = [this.boxWidth, this.title, next.start, next.end, next.token,
                   this.model.selectedDateFormat, this.locale, this.model.dateRange,
                   this.model.today, this.isLive].join("|");

      if(key !== this.ladderKey) {
         this.ladderKey = key;
         this.updateLadder();
      }
   }

   ngOnDestroy(): void {
      if(this.ref) {
         const ref = this.ref;
         this.ref = null;
         ref.close();
      }
   }

   private updateLadder(): void {
      const fmt = this.model.selectedDateFormat;
      const start = this.committed.start;
      const end = this.singleDate ? null : this.committed.end;
      this.ladder = chooseSummary({
         boxWidth: this.boxWidth,
         title: this.title,
         quickName: this.quickName,
         longText: start ? longRange(start, end, fmt, this.locale) : "",
         compactText: start && end ? compactRange(start, end, fmt, this.locale) : null,
         live: !this.singleDate && !!this.committed.token && this.isLive,
         placeholder: this.placeholder,
         measure: this.measure
      });
   }

   /** Measures with a canvas at the box's own font family; 6px per character without a canvas. */
   private measureText(text: string, size: number, weight: number): number {
      const key = weight + "/" + size + "/" + text;
      let width = this.widthCache.get(key);

      if(width != null) {
         return width;
      }

      if(!this.canvas && typeof document !== "undefined") {
         try {
            this.canvas = document.createElement("canvas").getContext("2d");
         }
         catch(e) {
            this.canvas = null;
         }
      }

      if(!this.fontFamily && this.boxRef?.nativeElement && typeof getComputedStyle === "function") {
         this.fontFamily = getComputedStyle(this.boxRef.nativeElement).fontFamily || "sans-serif";
      }

      if(this.canvas && typeof this.canvas.measureText === "function") {
         this.canvas.font = weight + " " + size + "px " + (this.fontFamily || "sans-serif");
         width = this.canvas.measureText(text).width;
      }

      if(!width) {
         width = text.length * (weight >= 600 ? 7 : 6);
      }

      this.widthCache.set(key, width);
      return width;
   }

   // ---------------------------------------------------------------- events

   onMousedown(): void {
      this.openOnMousedown = this.open;
   }

   onClick(): void {
      if(!this.canOpen()) {
         return;
      }

      // the outside mousedown already closed the panel: the click must not reopen it
      if(this.openOnMousedown) {
         this.openOnMousedown = false;
         return;
      }

      this.openPanel();
   }

   onKeydown(event: KeyboardEvent): void {
      if(!this.canOpen()) {
         return;
      }

      if(event.key === "Enter" || event.key === " " || event.key === "Spacebar" ||
         event.key === "ArrowDown")
      {
         event.preventDefault();
         this.openPanel();
      }
   }

   private canOpen(): boolean {
      return this.enabled && this.interactive;
   }

   openPanel(): void {
      if(this.ref && !this.ref.closed) {
         return;
      }

      const box = this.boxRef.nativeElement.getBoundingClientRect();
      const viewport = GuiTool.getViewportSize()[0] > 0 ? GuiTool.getViewportSize()[0] :
         window.innerWidth;
      this.layout = layoutByRoom({
         viewportWidth: viewport,
         density: this.density,
         coarse: this.coarse,
         range: !!this.model.dateRange,
         column: !!this.model.quickRangesOn && (this.model.quickRangeBuiltIns || []).length > 0 &&
            (this.model.quickRanges || []).length > 0
      });
      const width = this.layout.width;
      // two months: right edge on the box's right edge, else left edge on the box's left edge;
      // then as far as needed to stay in the viewport
      let x = this.layout.months === 2 ? box.right - width : box.left;
      x = Math.max(8, Math.min(x, viewport - 8 - width));
      this.ref = this.dropdownService.open(this.panelTemplate, {
         position: {x, y: box.bottom + 4},
         autoClose: false,
         closeOnOutsideClick: true,
         closeOnWindowResize: true,
         fitViewport: true,
         flip: true,
         flipAnchorTop: box.top,
         flipGap: 4,
         anchor: this.boxRef.nativeElement
      });
      // the panel handles Escape itself (the input's text first, then the panel)
      this.ref.dropdownInstance.closeOnEsc = false;
      this.open = true;
      const ref = this.ref;
      ref.afterClosed.subscribe(() => {
         if(this.ref === ref) {
            this.ref = null;
         }

         this.open = false;
         this.invalidOpen = false;

         if(this.serverMessage) {
            this.messageSeen.emit();
         }

         this.cdr.markForCheck();

         // focus returns to the box, unless the user clicked another control that took it
         const active = document.activeElement;

         if(!active || active === document.body || active === this.boxRef?.nativeElement) {
            this.boxRef?.nativeElement?.focus({preventScroll: true});
         }
      });
      this.zone.run(() => {
         this.cdr.detectChanges();
         ref.viewRef?.detectChanges();
      });
   }

   closePanel(): void {
      if(this.ref) {
         const ref = this.ref;
         ref.close();
      }
   }

   onCommit(commit: DateFieldCommit): void {
      this.commit.emit(commit);
   }

   onClear(): void {
      this.clear.emit();
   }

   onInvalid(invalid: boolean): void {
      this.invalidOpen = invalid;
   }

   formatted(iso: string): string {
      return formatDay(iso, this.model.selectedDateFormat, this.locale);
   }

   get limitsKnown(): boolean {
      const l = limitsFromRange(this.model.range);
      return !!l.min || !!l.max;
   }
}
