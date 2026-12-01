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
import { AfterViewChecked, Component, ElementRef, EventEmitter, Input, OnChanges, OnDestroy,
         OnInit, Output, Renderer2, ChangeDetectorRef, SimpleChanges,
         ViewChild } from "@angular/core";
import { SliderOptions } from "./slider-options";
import { GuiTool } from "../../common/util/gui-tool";


interface SliderTick {
   left: string;
   label: string;
   x: number;
}

// a tick closer than this to a visible pill's centre is hidden
const TICK_HANDLE_CLEARANCE = 9;
// the track's end caps extend this far past the line (--slider-track-overhang)
const TRACK_OVERHANG = 12;

@Component({
    selector: "slider",
    templateUrl: "slider.component.html",
    styleUrls: ["slider.component.scss"],
    imports: []
})
export class Slider implements OnChanges, OnInit, OnDestroy, AfterViewChecked {
   // org-level modern switch: with it off the slider keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: SliderOptions;
   @Input() enabled: boolean = true;
   // text shown in place of the value (e.g. "Auto"); hides the pill and the fill while set
   @Input() labelOverride: string = null;
   @Output() sliderChanged = new EventEmitter();
   @Output() changeCompleted = new EventEmitter();
   @ViewChild("valueEl") valueEl: ElementRef<HTMLElement>;
   ticks: SliderTick[] = [];
   private mouseDownX: number = NaN;
   private mouseDelta: number = 0;
   private keyChanged: boolean = false;
   private valueLeft: number = NaN;
   // the modern track is 264px, so its end caps fit the 288px pop-up row; main's is 270px
   public sliderWidth: number = GuiTool.isVizShell() ? 264 : 270;
   private cancelMouseMove: Function | null = null;
   private cancelMouseUp: Function | null = null;

   // Cached computed values — updated at every mutation site for mouseDownX/mouseDelta/model.value
   sliderLabel: string = "";
   labelLeft: string = "0px";
   trackWidth: string = "0px";
   handleX: number = 0;

   constructor(private renderer: Renderer2,
               private changeRef: ChangeDetectorRef) {
   }

   public ngOnChanges(changes: SimpleChanges): void {
      if(changes["model"]) {
         this.ticks = this.getTicks();
         this.updateCache();
      }
   }

   public ngOnInit(): void {
      this.ticks = this.getTicks();
      this.updateCache();
   }

   // Place the value text after render, from its rendered width, so that it stays inside the
   // track and its end caps. Written with the renderer, not bound, to avoid changing a binding
   // after the view was checked.
   public ngAfterViewChecked(): void {
      const elem = this.valueEl?.nativeElement;

      if(!elem) {
         return;
      }

      const lineWidth = this.getLineWidth();
      const centre = this.labelOverride != null ? lineWidth / 2 : this.handleX;
      const width = elem.offsetWidth || 0;
      const left = Math.max(-TRACK_OVERHANG,
         Math.min(centre - width / 2, lineWidth + TRACK_OVERHANG - width));

      if(left !== this.valueLeft) {
         this.valueLeft = left;
         this.renderer.setStyle(elem, "left", left + "px");
      }
   }

   private updateCache(): void {
      this.sliderLabel = this.getLabel();
      this.labelLeft = this.getLabelLeft();
      this.trackWidth = this.getValueLeft();
      this.handleX = this.getValueX();
   }

   // the text shown under the track, also the handle's aria-valuetext
   get valueText(): string {
      return this.labelOverride != null ? this.labelOverride : this.sliderLabel;
   }

   get valueNow(): number {
      const value = parseFloat(this.sliderLabel);
      return isNaN(value) ? null : value;
   }

   isTickNearHandle(tick: SliderTick): boolean {
      return this.labelOverride == null &&
         Math.abs(tick.x - this.handleX) < TICK_HANDLE_CLEARANCE;
   }

   public ngOnDestroy(): void {
      this.cancelMouseMove?.();
      this.cancelMouseUp?.();
   }

   // get the width of the slider line, used to calculate the various positions.
   getLineWidth(): number {
      return this.sliderWidth;
   }

   // get the current (handle) position
   getValueX(): number {
      let curr = (this.model.value - this.model.min) /
         (this.model.max - this.model.min) * this.getLineWidth();

      if(!isNaN(this.mouseDownX)) {
         curr += this.mouseDelta;
      }

      return Math.max(0, Math.min(curr, this.getLineWidth()));
   }

   // get the current value label
   getLabel(): string {
      if(!isNaN(this.mouseDownX)) {
         const x = this.getValueX();
         return this.toLabel(this.model.min + (x / this.getLineWidth()) *
            (this.model.max - this.model.min));
      }

      return this.toLabel(this.model.value);
   }

   get isDragging(): boolean {
      return !isNaN(this.mouseDownX);
   }

   // css left for value thumb
   getValueLeft(): string {
      return this.getValueX() + "px";
   }

   // css left for the handle
   getLabelLeft(): string {
      return this.getValueX() + "px";
   }

   getTicks(): SliderTick[] {
      const lineWidth = this.getLineWidth();
      const numLong: number = this.model.max - this.model.min;
      const incCount: number = Math.ceil(numLong / this.model.increment);
      const incWidth = (this.model.increment / numLong) * lineWidth;
      const jump = this.getJump(this.getValueLabels());
      const tickjump = (incCount / jump < 4) ? Math.floor(jump / 2) : jump;

      // Max tick is only shown when it lands exactly on a tickjump boundary so
      // all gaps are identical. Otherwise it is dropped rather than squished.
      const maxFitsEvenly = tickjump === 0 || incCount % tickjump === 0;
      const ticks: SliderTick[] = [];

      for(let i = 0; i <= incCount; i++) {
         const isFirst = i === 0;
         const isLast = i === incCount;
         const isRegular = !isFirst && !isLast && (tickjump === 0 || i % tickjump === 0);

         if((isFirst && this.model.minVisible) ||
            (isLast && this.model.maxVisible && maxFitsEvenly) ||
            isRegular)
         {
            // Position is derived from the value index so each tick lands on
            // the exact pixel that corresponds to its whole-number value.
            const x = Math.min(i * incWidth, lineWidth);
            const value = this.model.min + i * this.model.increment;
            ticks.push({label: this.toLabel(value), left: x + "px", x});
         }
      }

      return ticks;
   }

   // get the tick labels
   private getValueLabels(): Array<string> {
      const nticks = Math.floor((this.model.max - this.model.min) /
         this.model.increment);
      const values: Array<string> = [];
      const labels = this.model.labels;

      for(let i = 0; i < nticks; i++) {
         values.push((labels && labels[i]) ? labels[i]
            : this.toLabel(this.model.min + i * this.model.increment));
      }

      return values;
   }

   // get the number of tick labels to skip
   private getJump(values: Array<string>): number {
      for(let i = 1; i < values.length; i++) {
         if(!this.isValuesOverlapped(values, i)) {
            return i;
         }
      }

      return values.length;
   }

   // check if the labels will overlap if we skip number (jump - 1) of items in between
   private isValuesOverlapped(values: Array<string>, jump: number) {
      if(jump >= values.length) {
         return true;
      }

      const incWidthDelta = this.getLineWidth() / values.length;
      const VALUE_GAP = 5;

      for(let i = 0; i + jump < values.length; i += jump) {
         const length1 = this.getDefaultLabelWidth(values[i]);
         const length2 = this.getDefaultLabelWidth(values[i + jump]);

         if((length1 + length2) / 2 + VALUE_GAP > incWidthDelta * jump) {
            return true;
         }
      }

      return false;
   }

   // get the width for the label
   private getDefaultLabelWidth(value: string) {
      return GuiTool.measureText(value, "10px arial") + 4;
   }

   // nice number string
   private toLabel(v: number): string {
      return isNaN(v) ? "" : this.fixNum(v);
   }

   // round number to the number of significant digits
   private fixNum(num: number): string {
      return num.toFixed(this.getFractionDigits());
   }

   // find the number of digits after decimal point
   private getFractionDigits(): number {
      let incstr = this.model.increment + "";
      let incidx = incstr.indexOf(".") < 0 ? 0 :
      incstr.length - incstr.indexOf(".") - 1;

      if(incidx == 1 && incstr.charAt(incstr.indexOf(".") + 1) == "0") {
         return 0;
      }

      return incidx;
   }

   private getIncrementPrecision() {
      let incPrecision = 2;
      const incStr = this.model.increment + "";
      const index = incStr.indexOf(".");

      if(index != -1) {
         incPrecision = Math.max(incStr.substring(index).length, 2);
      }

      return incPrecision;
   }

   moveHandleHere(event: MouseEvent): void {
      if(!this.enabled) {
         return;
      }

      const x = Math.max(0, Math.min(event.offsetX, this.getLineWidth()));
      this.model.value = this.model.min + (x / this.getLineWidth()) * (this.model.max - this.model.min);
      this.updateCache();
      this.sliderChanged.emit(parseFloat(this.toLabel(this.model.value)));
      this.changeCompleted.emit(true);
      this.changeRef.detectChanges();
   }

   mouseDown(event: MouseEvent) {
      if(event.button != 0 || !this.enabled) {
         return;
      }

      this.mouseDelta = 0;
      this.mouseDownX = event.pageX;

      // Register global listeners so dragging outside the component still works.
      // Without this, mousemove stops firing when the cursor exits the container,
      // making it impossible to reach the min and max values.
      this.cancelMouseMove =
         this.renderer.listen("document", "mousemove", (e: MouseEvent) => {
            this.mouseDelta = e.pageX - this.mouseDownX;
            this.updateCache();
            this.sliderChanged.emit(parseFloat(this.sliderLabel));
            this.changeRef.detectChanges();
         });

      this.cancelMouseUp =
         this.renderer.listen("document", "mouseup", () => {
            this.model.value = parseFloat(this.getLabel());
            this.mouseDownX = NaN;
            this.mouseDelta = 0;
            this.updateCache();
            this.cancelMouseMove?.();
            this.cancelMouseUp?.();
            this.cancelMouseMove = null;
            this.cancelMouseUp = null;
            this.changeCompleted.emit(true);
         });
   }

   // Left/Down -1 step, Right/Up +1, PageDown/PageUp -/+5, Home/End min/max. Esc is left to the
   // pop-up. Emits sliderChanged per change; changeCompleted follows on key release.
   onKeyDown(event: KeyboardEvent): void {
      if(!this.enabled || !this.model) {
         return;
      }

      const step = this.model.increment || 1;
      const current = this.model.value;
      let value: number;

      switch(event.key) {
      case "ArrowLeft":
      case "ArrowDown":
         value = current - step;
         break;
      case "ArrowRight":
      case "ArrowUp":
         value = current + step;
         break;
      case "PageDown":
         value = current - 5 * step;
         break;
      case "PageUp":
         value = current + 5 * step;
         break;
      case "Home":
         value = this.model.min;
         break;
      case "End":
         value = this.model.max;
         break;
      default:
         return;
      }

      event.preventDefault();

      // a mouse drag in progress owns the value
      if(this.isDragging) {
         return;
      }

      value = parseFloat(this.toLabel(Math.max(this.model.min, Math.min(this.model.max, value))));

      if(value === current) {
         return;
      }

      this.model.value = value;
      this.keyChanged = true;
      this.updateCache();
      this.sliderChanged.emit(value);
   }

   onKeyUp(): void {
      if(this.keyChanged) {
         this.keyChanged = false;
         this.changeCompleted.emit(true);
      }
   }
}
