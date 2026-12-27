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
   AfterViewInit,
   ChangeDetectorRef,
   Component, ElementRef,
   EventEmitter,
   HostListener,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   Output,
   SimpleChanges, ViewChild
} from "@angular/core";
import { Observable, Subscription } from "rxjs";
import { Tool } from "../../../../../../shared/util/tool";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { GetVSObjectModelEvent } from "../../../vsview/event/get-vs-object-model-event";
import { ContextProvider } from "../../context-provider.service";
import { ChangeVSObjectValueEvent } from "../../event/change-vs-object-value-event";
import { VSSliderModel } from "../../model/vs-slider-model";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { FormInputService } from "../../util/form-input.service";
import { NavigationComponent } from "../abstract-nav-component";
import { NavigationKeys } from "../navigation-keys";
import { DebounceService } from "../../../widget/services/debounce.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { SafeFontDirective } from "../../directives/safe-font.directive";
import { OutOfZoneDirective } from "../../../widget/directive/out-of-zone.directive";
import { VSPopComponentDirective } from "../data-tip/vs-pop-component.directive";
import { VSDataTipDirective } from "../data-tip/vs-data-tip.directive";
import { VSInputLabelWrapper } from "../input-label-wrapper/vs-input-label-wrapper.component";


interface SliderTick {
   left: number;
   label: String;
   labelLeft: number;
}

const VALUE_GAP = 5;
const MAX_MIN_LABELS = 2;
const CHANGE_VALUE_URL: string = "/events/composer/viewsheet/vsSlider/changeValue";
const GET_OBJECT_MODEL_URL: string = "/events/vsview/object/model";

@Component({
    selector: "vs-slider",
    templateUrl: "vs-slider.component.html",
    styleUrls: ["vs-slider.component.scss"],
    imports: [VSInputLabelWrapper, VSDataTipDirective, VSPopComponentDirective, OutOfZoneDirective, SafeFontDirective]
})
export class VSSlider extends NavigationComponent<VSSliderModel> implements OnChanges, OnDestroy, AfterViewInit {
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
   @Input() submitted: Observable<boolean>;
   @Input() viewsheetScale: number = 1;
   @Output() sliderChanged = new EventEmitter();
   @ViewChild("sliderHandle") sliderHandle: ElementRef;
   @ViewChild("sliderContainer") sliderContainer: ElementRef;
   @ViewChild("trackLine") trackLine: ElementRef;
   ticks: SliderTick[] = [];
   private mouseDownX: number = NaN;
   isMouseDown: boolean = false;
   private previousLabel: string = "";
   handlePosition: number;
   sliderLabel: string = "";
   submittedForm: Subscription;
   private unappliedSelection = false;
   private tickSize: number;
   verticalCenter: number;
   effectiveGap: number = 7;
   labelBeside = false;
   _model: VSSliderModel;
   handleSelected: boolean = false;
   private resizeObserver: ResizeObserver;

   constructor(protected viewsheetClient: ViewsheetClientService,
               private formDataService: CheckFormDataService,
               private formInputService: FormInputService,
               private changeRef: ChangeDetectorRef,
               private zone: NgZone,
               protected context: ContextProvider,
               protected dataTipService: DataTipService,
               private debounceService: DebounceService)
   {
      super(viewsheetClient, zone, context, dataTipService);
   }

   @Input()
   set model(model: VSSliderModel) {
      this._model = model;

      if(!this.model.vizModern) {
         // Legacy geometry, the pre-modern (main) layout including the Bug #84524 beside label: the modern tightening
         // below (smaller clearances, computed label gap, border-aware height) is gate-scoped.
         // Known limitation: for height < HANDLE_CLEARANCE + LABEL_BOTTOM_OFFSET (53px),
         // tick labels overflow below the component boundary in viewer mode (overflow: visible).
         const LEGACY_LABEL_BOTTOM_OFFSET = 36; // note. coupled to legacy CSS tokens (--slider-gap 16px)
         const LEGACY_HANDLE_CLEARANCE = 17;    // note. coupled to legacy --slider-handle-height (33px)
         this.verticalCenter = Math.max(LEGACY_HANDLE_CLEARANCE, Math.min(
            Math.ceil(this.model.objectFormat.height / 2),
            this.model.objectFormat.height - LEGACY_LABEL_BOTTOM_OFFSET
         ));
         this.effectiveGap = 16; // legacy --slider-gap

         // Put the value label beside the handle only when it cannot fit above it without
         // overlap: handle half height (16.5) + the part of a 1em line box holding glyphs,
         // less a half pixel that glyph rounding leaves blank. (Bug #84524)
         const fontSize = /(\d+(?:\.\d+)?)px/.exec(this.model.objectFormat.font || "");
         this.labelBeside = this.verticalCenter < 16 + 0.72 * (fontSize ? Number(fontSize[1]) : 11);
         this.tickSize = GuiTool.measureText("|", this.getFont());
         return;
      }

      // Center the track vertically, but shift it upward on short components so tick labels fit within the component height.
      // Known limitation: for height < HANDLE_CLEARANCE + LABEL_BOTTOM_OFFSET (36px),
      // tick labels overflow below the component boundary in viewer mode (overflow: visible).
      // When the current-value bubble is shown, VALUE_LABEL_CLEARANCE is used instead of
      // HANDLE_CLEARANCE, which raises that overflow threshold to 60px — chosen deliberately:
      // an illegible bubble-over-handle overlap is worse than tick labels drawing past the
      // component's bottom edge, and the latter is already tolerated via overflow: visible.

      // distance from track center to bottom of tick label text; leaves a real margin
      // before the component's bottom edge so labels don't sit flush against an enabled border.
      const LABEL_BOTTOM_OFFSET = 27; // note. coupled to CSS tokens (track-height/2 + --slider-gap + label height)
      // minimum px above center needed for the handle alone.
      const HANDLE_CLEARANCE = 9;     // note. coupled to --slider-handle-height
      // minimum px above center needed when the current-value bubble is shown above the handle.
      // note. matches the CSS ideal bubble offset (--slider-handle-height / 2 + 24px) so the
      // bubble never gets pinned by its own anti-clip clamp close enough to overlap the handle.
      const VALUE_LABEL_CLEARANCE = 33;
      const minClearance = this.model.currentVisible ? VALUE_LABEL_CLEARANCE : HANDLE_CLEARANCE;
      // the host is box-sizing: border-box with an author-configurable border, so the .slider
      // div's actual content height is objectFormat.height minus the border, not the full
      // objectFormat.height — an enabled top/bottom border otherwise eats into the margin this
      // clamp is trying to preserve, and tick labels overflow past the border early.
      const contentHeight = this.model.objectFormat.height
         - Tool.getMarginSize(this.model.objectFormat.border.top)
         - Tool.getMarginSize(this.model.objectFormat.border.bottom);
      this.verticalCenter = Math.max(minClearance, Math.min(
         Math.ceil(contentHeight / 2),
         contentHeight - LABEL_BOTTOM_OFFSET
      ));

      // The value bubble's top margin (border to bubble) and the tick labels' bottom margin
      // (labels to border) are visually two sides of the same gap and should match — but they
      // aren't computed the same way. Top margin is a direct, fixed offset from the border
      // (see .slider-value in vs-slider.component.scss); bottom margin is whatever's left over
      // below the track after minClearance is applied above it. Those only coincide by accident:
      // once minClearance stops being the binding constraint (comfortably tall components, where
      // the ceil(contentHeight / 2) branch above wins instead of the floor), the leftover below
      // the track has no relationship to a fixed top offset at all, and the two visibly diverge.
      //
      // So instead of a fixed top offset, split whatever vertical slack remains below the track
      // (after its own mandatory content: TRACK_HALF down to the track edge, then LABEL_HEIGHT for
      // the tick label text) evenly between the two margins, and use that shared value for both.
      // At the component's default ~70px height this comes out within a pixel of the original
      // hand-tuned DEFAULT_GAP (7px); it grows for taller components (more slack to split) and
      // shrinks under a thick border or short height (less slack), never above MAX_GAP so tick
      // labels don't drift far from the track on unusually tall sliders.
      //
      // MIN_GAP is not just "labels never touch the track": the handle pill is taller than the
      // track (HANDLE_CLEARANCE > TRACK_HALF, it overhangs the track by HANDLE_CLEARANCE -
      // TRACK_HALF on each side) and, when dragged over a tick, sits directly above that tick's
      // label. If the gap were any smaller than that overhang, the handle's own bottom edge would
      // reach into the label's row and visually clip/touch it whenever they line up horizontally.
      const TRACK_HALF = 6;    // note. --slider-track-height / 2
      const LABEL_HEIGHT = 14; // note. approx tick label text height
      const MIN_GAP = HANDLE_CLEARANCE - TRACK_HALF; // clears the handle's overhang past the track
      const MAX_GAP = 16;
      const slackBelowTrack = contentHeight - this.verticalCenter - TRACK_HALF - LABEL_HEIGHT;
      this.effectiveGap = Math.max(MIN_GAP, Math.min(MAX_GAP, slackBelowTrack / 2));

      // The invariant that keeps LABEL_BOTTOM_OFFSET's nominal 7px --slider-gap assumption safe:
      // whenever the contentHeight - LABEL_BOTTOM_OFFSET branch above is what binds verticalCenter
      // (i.e. verticalCenter == contentHeight - LABEL_BOTTOM_OFFSET), the contentHeight terms
      // cancel out of slackBelowTrack, leaving a constant 27 - TRACK_HALF - LABEL_HEIGHT = 7px of
      // slack regardless of the component's actual height - so effectiveGap is always exactly 3.5
      // in that case, comfortably under the 7px LABEL_BOTTOM_OFFSET was derived from. The clamp is
      // conservative; if either constant changes, re-verify this still holds rather than assuming it.

      // The modern geometry above already reserves room over the handle for the value label
      // (VALUE_LABEL_CLEARANCE), so the label never moves beside the handle (Bug #84524 is a
      // legacy-geometry fix, applied in the gate-off branch above).
      this.labelBeside = false;

      // calculate the tick size
      this.tickSize = GuiTool.measureText("|", this.getFont());
   }

   get labelOnLeft(): boolean {
      return this.handlePosition > this.getLineWidth() / 2;
   }

   get model(): VSSliderModel {
      return this._model;
   }

   ngOnChanges(changes: SimpleChanges) {
      this.handlePosition = this.getValueX();
      this.sliderLabel = this.getLabel();
      this.ticks = this.getTicks();

      if(this.viewer && changes.submitted && this.submitted) {
         if(this.submittedForm) {
            this.submittedForm.unsubscribe();
            this.submittedForm = null;
         }

         this.submittedForm = this.submitted.subscribe((isSubmitted) => {
            if(isSubmitted && this.unappliedSelection) {
               this.applySelection(true);
            }
         });
      }
   }

   ngAfterViewInit() {
      // Recalculate handle position now that the DOM is rendered and the actual
      // container width is known (may differ from model width when a label is present).
      const initialPos = this.getValueX();

      const initialTicks = this.getTicks();

      if(initialPos !== this.handlePosition || initialTicks.length !== this.ticks.length) {
         this.handlePosition = initialPos;
         this.sliderLabel = this.getLabel();
         this.ticks = initialTicks;
         this.changeRef.detectChanges();
      }

      if(this.trackLine?.nativeElement) {
         let rafPending = false;
         this.resizeObserver = new ResizeObserver(() => {
            if(rafPending) {
               return;
            }

            rafPending = true;
            requestAnimationFrame(() => {
               rafPending = false;
               this.zone.run(() => {
                  this.handlePosition = this.getValueX();
                  this.sliderLabel = this.getLabel();
                  this.ticks = this.getTicks();
                  this.changeRef.detectChanges();
               });
            });
         });
         this.resizeObserver.observe(this.trackLine.nativeElement);
      }
   }

   ngOnDestroy() {
      super.ngOnDestroy();

      if(this.submittedForm) {
         this.submittedForm.unsubscribe();
      }

      this.resizeObserver?.disconnect();
   }

   // get the width of the slider line, used to calculate the various positions.
   // Prefers the rendered track element; falls back to the container then model width.
   getLineWidth(): number {
      return this.trackLine?.nativeElement?.clientWidth
         || this.sliderContainer?.nativeElement?.clientWidth
         || this.model.objectFormat.width;
   }

   // get the current (handle) position
   getValueX(): number {
      let curr = (this.model.value - this.model.min) /
         (this.model.max - this.model.min) * this.getLineWidth();

      return Math.max(0, Math.min(curr, this.getLineWidth()));
   }

   // get the current value label
   getLabel(): string {
      if(this.model.currentLabel != this.previousLabel) {
         return this.model.currentLabel;
      }
      else {
         return this.toLabel(this.model.min + (this.handlePosition / this.getLineWidth()) *
            (this.model.max - this.model.min));
      }
   }

   // css left for value label — CSS uses transform: translateX(-50%) to center on this position
   getLabelLeft(): number {
      return this.handlePosition;
   }

   getTicks(): SliderTick[] {
      let startX: number = 0;
      let labelX: number;
      const values: Array<string> = this.getValueLabels();
      const numLong: number = this.model.max - this.model.min;
      const incCount: number = Math.ceil(numLong / this.model.increment);
      const incWidth = (this.model.increment / numLong) * this.getLineWidth();
      const jump = this.getJump(values);
      const tickjump = (incCount / jump < 4) ? Math.floor(jump / 2) : jump;
      const ticks: SliderTick[] = [];

      for(let i = 0; i < incCount + 1; i++, startX += incWidth) {
         startX = Math.min(startX, this.getLineWidth() - this.tickSize);

         if((this.model.labelVisible || this.model.minVisible) && i === 0 ||
            (this.model.labelVisible || this.model.maxVisible) && i === incCount ||
            tickjump === 0 || tickjump !== 0 && i % tickjump === 0 && i !== incCount && i != 0)
         {
            //Do not display last tick if it overlaps with the maximum value
            const paintCount = incCount % jump == 0 ?
               Math.floor(incCount / jump) - 1 : Math.floor(incCount / jump);

            if(i != 0 && i != incCount && paintCount == i / jump) {
               const finalPos = this.getLineWidth() + VALUE_GAP - this.tickSize;

               if(startX + this.getDefaultLabelWidth(values[i]) > finalPos) {
                  continue;
               }
            }

            labelX = startX - (GuiTool.measureText(values[i], this.getFont()) * 0.5);

            ticks.push({label: values[i], left: startX, labelLeft: labelX});
         }
      }

      return ticks;
   }

   // get the tick labels
   private getValueLabels(): Array<string> {
      const calculatedNTicks = Math.floor((this.model.max - this.model.min) / this.model.increment);
      const nticks = calculatedNTicks == 0
         ? (!this.model.labels ? 0 : this.model.labels.length) : calculatedNTicks + MAX_MIN_LABELS;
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
      for(let i = 1; i < values.length; i ++) {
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

   onClick(event: MouseEvent) {
      this.sliderChanged.emit(this.model.absoluteName);
   }

   mouseDown(event: MouseEvent|TouchEvent) {
      if(!GuiTool.isButton1(event)) {
         return;
      }

      this.isMouseDown = true;
      this.mouseDownX = GuiTool.pageX(event) * (1 / this.viewsheetScale) - this.handlePosition;

      event.stopPropagation();
   }

   mouseMove(event: MouseEvent|TouchEvent) {
      if(this.isMouseDown) {
         event.preventDefault();
         this.moveHandlePosition(GuiTool.pageX(event) * (1 / this.viewsheetScale) - this.mouseDownX);
      }
   }

   private moveHandlePosition(pos: number): void {
      this.previousLabel = this.model.currentLabel;
      this.handlePosition = this.snap(pos);

      if(this.handlePosition < 0) {
         this.handlePosition = 0;
      }
      else if(this.handlePosition > this.getLineWidth()) {
         this.handlePosition = this.getLineWidth();
      }

      this.sliderLabel = this.getLabel();
      this.changeRef.detectChanges();
   }

   @HostListener("document: mouseup", ["$event"])
   @HostListener("document: touchend", ["$event"])
   mouseUp(event: any): void {
      if(this.isMouseDown) {
         this.unappliedSelection = true;
         this.isMouseDown = false;
         this.applySelection();
      }
   }

   moveHandleHere(event: MouseEvent) {
      this.handlePosition = Math.max(0, Math.min(this.snap(event.offsetX), this.getLineWidth()));
      this.model.value = this.getModelValueFromXPosition(this.handlePosition);
      this.previousLabel = this.model.currentLabel;
      this.sliderLabel = this.getLabel();
      this.isMouseDown = true;
      this.mouseUp(event);
   }

   private snap(pos: number): number {
      if(this.model.snap && this.model.increment) {
         const val = this.getModelValueFromXPosition(pos);
         const val2 = Math.round((val - this.model.min) / this.model.increment)
            * this.model.increment + this.model.min;
         return (val2 - this.model.min) * this.getLineWidth() / (this.model.max - this.model.min);
      }

      return pos;
   }

   private getModelValueFromXPosition(xPosition: number) {
      return this.model.min + (xPosition / this.getLineWidth()) *
         (this.model.max - this.model.min);
   }

   private applySelection(force: boolean = false): void {
      this.unappliedSelection = false;
      this.model.value = +this.getLabel();

      let changeValueEvent: ChangeVSObjectValueEvent = new ChangeVSObjectValueEvent(
         this.model.absoluteName, this.model.value);

      this.formDataService.checkFormData(
         this.viewsheetClient.runtimeId, this.model.absoluteName, null,
         () => {
            if(force || this.model.refresh || this.model.writeBackDirectly) {
               this.viewsheetClient.sendEvent(CHANGE_VALUE_URL, changeValueEvent);
            }
            else {
               this.formInputService.addPendingValue(this.model.absoluteName, this.model.value);
            }
         },
         () => {
            let event: GetVSObjectModelEvent =
               new GetVSObjectModelEvent(this.model.absoluteName);
            this.viewsheetClient.sendEvent(GET_OBJECT_MODEL_URL, event);
         }
      );
   }

   private getFont(): string {
      const fontFormat = /\d+px\s\w+/.exec(this.model.objectFormat.font);
      return fontFormat != null ? fontFormat[0] : "10px normal";
   }

   /**
    * Keyboard navigation for this component.
    * @param {NavigationKeys} key
    */
   protected navigate(key: NavigationKeys): void {
      this.handleSelected = true;

      if(key != NavigationKeys.LEFT && key != NavigationKeys.RIGHT) {
         this.sliderContainer.nativeElement.focus();
         return;
      }

      let incr = 5;

      if(this.model.snap && this.model.increment) {
         incr = this.model.increment * this.getLineWidth() / (this.model.max - this.model.min);
      }

      if(key == NavigationKeys.LEFT) {
         incr = -incr;
      }

      this.moveHandlePosition(this.handlePosition + incr);
      this.unappliedSelection = true;

      if(this.model.refresh) {
         const debounceKey: string = `VSSlider.ApplyEvent.${this.model.absoluteName}`;
         const callback: () => void = () => {
            this.applySelection();
            this.sliderHandle.nativeElement.blur();
            this.sliderHandle.nativeElement.focus();
         };
         this.debounceService.debounce(debounceKey, callback, 300, null);
      }
   }

   /**
    * Clear selection made by navigating.
    */
   protected clearNavSelection(): void {
      this.handleSelected = false;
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
