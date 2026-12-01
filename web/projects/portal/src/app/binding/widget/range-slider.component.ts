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
import { AfterViewChecked, Component, EventEmitter, Input, OnChanges, OnDestroy, OnInit, Output,
         Renderer2, SimpleChanges, ViewChild, ElementRef } from "@angular/core";
import { RangeSliderOptions } from "./range-slider-options";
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

enum Handle { Left, Middle, Right, None }

@Component({
    selector: "range-slider",
    templateUrl: "range-slider.component.html",
    styleUrls: ["range-slider.component.scss"],
    imports: []
})
export class RangeSlider implements OnInit, OnChanges, OnDestroy, AfterViewChecked {
   // org-level modern switch: with it off the range slider keeps the main branch look
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: RangeSliderOptions;
   @Output() sliderChanged = new EventEmitter();
   @ViewChild("rangeSlider") sliderDiv: ElementRef;
   @ViewChild("leftHandle") leftHandle: ElementRef;
   @ViewChild("valueEl") valueEl: ElementRef<HTMLElement>;
   handleType = Handle; // for template
   ticks: SliderTick[] = [];
   private mouseDownX: number = NaN; // down position (pageX)
   private mouseOffset: number = 0; // distance to the left handle
   private mouseHandle: Handle = Handle.None;
   private size: number;
   private cancelMouseMove: Function | null = null;
   private cancelMouseUp: Function | null = null;
   private valueLeft: number = NaN;

   // Cached computed values — updated in ngOnChanges and at selectStart/selectEnd mutation sites
   rangeX: number = 0;
   rangeWidth: number = 0;
   currentLabel: string = "";

   get isDraggingLeft(): boolean {
      return this.mouseHandle === Handle.Left || this.mouseHandle === Handle.Middle;
   }

   get isDraggingRight(): boolean {
      return this.mouseHandle === Handle.Right || this.mouseHandle === Handle.Middle;
   }

   get isDraggingMiddle(): boolean {
      return this.mouseHandle === Handle.Middle;
   }

   constructor(private renderer: Renderer2) {
   }

   ngOnInit(): void {
      this.size = this.model.max - this.model.min;
      this.ticks = this.getTicks();
      this.updateRangeCache();
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["model"] && this.model) {
         this.size = this.model.max - this.model.min;
         this.ticks = this.getTicks();
         this.updateRangeCache();
      }
   }

   private updateRangeCache(): void {
      this.rangeX = this.getRangeX();
      this.rangeWidth = this.getRangeWidth();
      this.currentLabel = this.getCurrentLabel();
   }

   // Place the range text after render, from its rendered width, so that it stays inside the
   // track and its end caps. Written with the renderer, not bound, to avoid changing a binding
   // after the view was checked.
   ngAfterViewChecked(): void {
      const elem = this.valueEl?.nativeElement;

      if(!elem || !this.model) {
         return;
      }

      const centre = this.rangeX + this.rangeWidth / 2;
      const width = elem.offsetWidth || 0;
      const left = Math.max(-TRACK_OVERHANG,
         Math.min(centre - width / 2, this.model.width + TRACK_OVERHANG - width));

      if(left !== this.valueLeft) {
         this.valueLeft = left;
         this.renderer.setStyle(elem, "left", left + "px");
      }
   }

   isTickNearHandle(tick: SliderTick): boolean {
      return Math.abs(tick.x - this.rangeX) < TICK_HANDLE_CLEARANCE ||
         Math.abs(tick.x - (this.rangeX + this.rangeWidth)) < TICK_HANDLE_CLEARANCE;
   }

   ngOnDestroy(): void {
      this.cancelMouseMove?.();
      this.cancelMouseUp?.();
   }

   // get the range x (css left) position
   getRangeX(): number {
      return this.model.width * (this.model.selectStart - this.model.min) / this.size;
   }

   // get the range width in pixels
   getRangeWidth(): number {
      return this.model.width * (this.model.selectEnd - this.model.selectStart) / this.size;
   }

   // get the label for the current range
   getCurrentLabel(): string {
      // modern: an en dash ("1\u201315"); classic keeps main's "1..15"
      const separator = GuiTool.isVizShell() ? "\u2013" : "..";
      return this.model.selectStart + separator + this.model.selectEnd;
   }

   // get the tick positions (css left)
   getTicks(): SliderTick[] {
      let ticks: SliderTick[] = [];
      // Derive a step that produces ~5 ticks for any range size.
      const step = Math.max(1, Math.round(this.size / 5));

      for(let i = this.model.min; i <= this.model.max; i += step) {
         let tick: SliderTick = {left: "0px", label: "", x: 0};
         let leftOffset: number = this.model.width * (i - this.model.min) / this.size;
         tick.left = leftOffset + "px";
         tick.x = leftOffset;
         ticks.push(tick);
      }

      return ticks;
   }

   mouseDown(event: MouseEvent, handle: Handle) {
      if(event.button != 0) {
         return;
      }

      this.mouseDownX = event.pageX;
      this.mouseHandle = handle;

      if(handle == Handle.Middle) {
         this.mouseOffset = event.pageX -
            this.leftHandle.nativeElement.getBoundingClientRect().left;
      }

      this.cancelMouseMove = this.renderer.listen(
         "document", "mousemove", (evt: MouseEvent) => {
            this.mouseMove(evt);
         });

      this.cancelMouseUp = this.renderer.listen("document", "mouseup", () => {
         this.mouseHandle = Handle.None;
         this.cancelMouseMove?.();
         this.cancelMouseUp?.();
         this.cancelMouseMove = null;
         this.cancelMouseUp = null;
      });
   }

   private mouseMove(event: MouseEvent) {
      switch(this.mouseHandle) {
      case Handle.Left:
         this.model.selectStart = Math.min(this.model.selectEnd,
                                           Math.max(this.model.min, this.getIndex(event.pageX, true)));
         break;
      case Handle.Right:
         this.model.selectEnd = Math.max(this.model.selectStart,
                                         this.getIndex(event.pageX, false));
         break;
      case Handle.Middle:
         let start = this.getIndex(event.pageX - this.mouseOffset, true);
         const range = this.model.selectEnd - this.model.selectStart;
         start = Math.max(this.model.min, start);
         start = Math.min(start, this.model.max - range);
         const diff = start - this.model.selectStart;
         this.model.selectStart += diff;
         this.model.selectEnd += diff;
         break;
      default:
      }

      this.updateRangeCache();
      this.valueChanged();
   }

   // get the index (in selection list) of the mouse position
   private getIndex(pageX: number, left: boolean): number {
      const offset: number = pageX -
         this.sliderDiv.nativeElement.getBoundingClientRect().left;

      if(left) {
         return this.model.min +
            Math.max(0, Math.round(offset * this.size / this.model.width));
      }
      else {
         return Math.min(this.model.max,
                         this.model.min +
                         Math.max(0, Math.round(offset * this.size / this.model.width)));
      }
   }

   private valueChanged() {
      if(this.mouseHandle != Handle.None) {
         this.sliderChanged.emit([this.model.selectStart, this.model.selectEnd]);
      }
   }

   // Left/Down -1, Right/Up +1, PageDown/PageUp -/+5, Home/End to the end of the handle's
   // range. A handle stops at the other handle. Esc is left to the pop-up.
   onKeyDown(event: KeyboardEvent, handle: Handle): void {
      if(!this.model || (handle != Handle.Left && handle != Handle.Right)) {
         return;
      }

      const left = handle == Handle.Left;
      const current = left ? this.model.selectStart : this.model.selectEnd;
      const low = left ? this.model.min : this.model.selectStart;
      const high = left ? this.model.selectEnd : this.model.max;
      let value: number;

      switch(event.key) {
      case "ArrowLeft":
      case "ArrowDown":
         value = current - 1;
         break;
      case "ArrowRight":
      case "ArrowUp":
         value = current + 1;
         break;
      case "PageDown":
         value = current - 5;
         break;
      case "PageUp":
         value = current + 5;
         break;
      case "Home":
         value = low;
         break;
      case "End":
         value = high;
         break;
      default:
         return;
      }

      event.preventDefault();

      // a mouse drag in progress owns the range
      if(this.mouseHandle != Handle.None) {
         return;
      }

      value = Math.max(low, Math.min(high, value));

      if(value === current) {
         return;
      }

      if(left) {
         this.model.selectStart = value;
      }
      else {
         this.model.selectEnd = value;
      }

      this.updateRangeCache();
      this.sliderChanged.emit([this.model.selectStart, this.model.selectEnd]);
   }
}
