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
   ComponentRef,
   Directive,
   ElementRef,
   Input,
   NgZone,
   OnChanges,
   OnDestroy,
   OnInit,
   Renderer2,
   SimpleChanges,
   TemplateRef
} from "@angular/core";
import { Point } from "../../common/data/point";
import { Rectangle } from "../../common/data/rectangle";
import { TooltipComponent } from "./tooltip.component";
import { TooltipService } from "./tooltip.service";
import { GuiTool } from "../../common/util/gui-tool";
import {
   computeTailPlacement, TailAnchor, TailAxis, TailSide, TOOLTIP_INSET
} from "./tooltip-tail-placement";

@Directive({
    selector: "[wTooltip]",
    exportAs: "wTooltip",
    standalone: true
})
export class TooltipDirective implements OnChanges, OnInit, OnDestroy {
   @Input() wTooltip: string | TemplateRef<any> | Function;
   @Input() tooltipCSS: string | string[] | Set<string> = "widget__default-tooltip";
   @Input() offsetTop = 15;
   @Input() offsetLeft = 15;
   @Input() waitTime = 500;
   @Input() followCursor = false;
   @Input() disableTooltipOnMousedown = true;
   @Input() showTail = false;
   @Input() tailAxis: TailAxis = "vertical";
   /** Supplies the hovered mark's middle and edges; the tail is suppressed when it yields null. */
   @Input() tailAnchor: () => TailAnchor | null = null;
   /**
    * The look of the chart this tooltip describes, passed by a caller that knows the chart's own
    * mark. Null leaves it to the shell. Body-attached, the tooltip cannot read the chart's class.
    */
   @Input() tooltipModern: boolean | null = null;
   /**
    * Opt-in (default off, every other user is unchanged): show the tooltip at once when the host
    * gets keyboard focus (:focus-visible only), left-aligned just under the host, and close it on
    * blur (Bug #83489).
    */
   @Input() tooltipOnFocus = false;
   /**
    * Opt-in (default off): the tooltip can be moved onto, stays open for tooltipCloseGrace ms
    * after the pointer leaves, is placed under the host instead of at the cursor, and is closed
    * by Escape (WCAG 1.4.13 hoverable, persistent, dismissible) (Bug #83489).
    */
   @Input() tooltipHoverable = false;
   @Input() tooltipCloseGrace = 150;
   /**
    * Opt-in (default off): a click on the host toggles the tooltip at once, placed under the host,
    * and a pointerdown outside the host and the tooltip closes it. For touch, which has no hover.
    */
   @Input() tooltipOnClick = false;
   private tooltipRef: ComponentRef<TooltipComponent>;
   private mousePosition: Point;
   private lastAnchorKey: string = null;
   private timeout: any;
   private mousemoveListener: () => void;
   private mouseenterListener: () => void;
   private mouseleaveListener: () => void;
   private mousedownListener: () => void;
   private focusListener: () => void;
   private blurListener: () => void;
   private clickListener: () => void;
   private outsideDown: (e: Event) => void;
   private outsideDoc: Document;
   private openedByClick = false;
   private tooltipEnterListener: () => void;
   private tooltipLeaveListener: () => void;
   private graceTimeout: any;
   private suppressFocusTip = false;
   // set with suppressNextFocusTip(): a pointer parked on the host must not re-arm the show timer
   // when the content comes back, only a fresh pointer move or entry does (Bug #83489 C8g)
   private holdPointerShow = false;
   private suppressTimeout: any;
   private escapeKeydown: (e: KeyboardEvent) => void;
   private escapeDoc: Document;
   private swallowKeyup: (e: KeyboardEvent) => void;
   private swallowDoc: Document;
   private swallowTimeout: any;

   constructor(private hostRef: ElementRef,
               private tooltipService: TooltipService,
               private renderer: Renderer2,
               private zone: NgZone)
   {
   }

   ngOnChanges(changes: SimpleChanges) {
      if(changes.hasOwnProperty("tooltipOnFocus")) {
         this.updateFocusListeners();
      }

      if(changes.hasOwnProperty("tooltipOnClick")) {
         this.updateClickListener();
      }

      if(changes.hasOwnProperty("wTooltip")) {
         if(!this.wTooltip) {
            this.close();
         }
         else if(this.tooltipShowing()) {
            this.lastAnchorKey = null;
            this.tooltipRef.instance.content = this.getTooltipContent();
         }
         else if(this.mousePosition != null && !this.holdPointerShow) {
            this.clearTimeout();
            this.timeout = setTimeout(() => this.showTooltip(), this.waitTime);
         }
      }
   }

   ngOnInit() {
      if(this.disableTooltipOnMousedown) {
         this.mousedownListener = this.renderer.listen(this.hostRef.nativeElement,
            "mousedown", (e) => this.mousedown(e));
      }

      this.zone.runOutsideAngular(() => {
         this.mouseenterListener = this.renderer.listen(
            this.hostRef.nativeElement, "mouseenter", () => {
               this.holdPointerShow = false;
               this.clearGrace();
               this.clearMousemoveListener();
               this.clearMouseleaveListener();
               this.mousemoveListener = this.renderer.listen(
                  this.hostRef.nativeElement, "mousemove", (e) => this.mousemove(e));
               this.mouseleaveListener = this.renderer.listen(
                  this.hostRef.nativeElement, "mouseleave", (e) => this.mouseleave(e));
            });
      });
   }

   ngOnDestroy() {
      this.close();
      this.clearFocusListeners();
      this.clearClickListener();
      this.clearSwallow();
      this.clearSuppress();
      this.clearMousemoveListener();
      this.clearMouseenterListener();
      this.clearMouseleaveListener();
      this.clearMousedownListener();
   }

   mousedown(event: MouseEvent) {
      if(this.isTooltipHandled(event)) {
         return;
      }

      this.setTooltipHandled(event);
      if(this.tooltipOnClick && this.tooltipShowing()) {
         return;
      }

      this.close();
      this.clearMousemoveListener();
   }

   mousemove(event: MouseEvent) {
      if(this.isTooltipHandled(event)) {
         return;
      }

      this.setTooltipHandled(event);
      this.holdPointerShow = false;

      if(!this.wTooltip) {
         this.mousePosition = new Point(event.clientX, event.clientY);
         return;
      }

      if(!this.tooltipShowing()) {
         this.mousePosition = new Point(event.clientX, event.clientY);
         this.clearTimeout();

         if(this.waitTime > 0) {
            this.timeout = setTimeout(() => this.showTooltip(), this.waitTime);
         }
         else {
            this.showTooltip();
         }
      }
      else if(this.followCursor && !this.tooltipHoverable) {
         this.mousePosition = new Point(event.clientX, event.clientY);
         this.positionTooltipWithinViewport();
      }
   }

   mouseleave(event: MouseEvent) {
      if(this.isTooltipHandled(event)) {
         return;
      }

      this.setTooltipHandled(event);

      if(this.tooltipHoverable && this.tooltipShowing()) {
         // the pointer may be on its way to the tooltip: close after a grace period
         this.startGrace();
      }
      else {
         this.close();
      }

      this.mousePosition = null;
      this.clearMouseleaveListener();
   }

   public close() {
      this.lastAnchorKey = null;
      this.clearGrace();
      this.clearTooltipListeners();
      this.clearEscapeListener();
      this.clearOutsideListener();
      this.openedByClick = false;

      if(this.tooltipShowing()) {
         this.tooltipService.removeTooltip(this.tooltipRef);
      }

      this.clearTimeout();
   }

   /** Whether this host's tooltip is on screen now. */
   public isShowing(): boolean {
      return this.tooltipShowing();
   }

   /**
    * The next focus event of the host does not show the tooltip. For a caller that moves focus back
    * to the host by code. Consumed by the first focus event, and it lapses after 300 ms in case the
    * host already had focus.
    */
   public suppressNextFocusTip(): void {
      this.clearSuppress();
      this.suppressFocusTip = true;
      this.holdPointerShow = true;
      this.clearTimeout();
      this.suppressTimeout = setTimeout(() => {
         this.suppressFocusTip = false;
         this.suppressTimeout = null;
      }, 300);
   }

   private focused(): void {
      if(this.suppressFocusTip) {
         this.clearSuppress();
         return;
      }

      if(!this.tooltipOnFocus || !this.wTooltip || this.tooltipShowing()) {
         return;
      }

      const host = this.hostRef.nativeElement as HTMLElement;

      if(!this.isFocusVisible(host)) {
         return;
      }

      this.clearTimeout();
      this.showTooltip(true);
   }

   private blurred(): void {
      this.close();
   }

   private isFocusVisible(host: HTMLElement): boolean {
      try {
         return host.matches(":focus-visible");
      }
      catch(e) {
         // an engine without :focus-visible: a keyboard-style focus is the only one we can assume
         return true;
      }
   }

   private updateFocusListeners(): void {
      this.clearFocusListeners();

      if(this.tooltipOnFocus) {
         const host = this.hostRef.nativeElement;
         this.focusListener = this.renderer.listen(host, "focus", () => this.focused());
         this.blurListener = this.renderer.listen(host, "blur", () => this.blurred());
      }
   }

   private clearFocusListeners(): void {
      if(this.focusListener) {
         this.focusListener();
         this.focusListener = null;
      }

      if(this.blurListener) {
         this.blurListener();
         this.blurListener = null;
      }
   }

   private updateClickListener(): void {
      this.clearClickListener();

      if(this.tooltipOnClick) {
         this.clickListener = this.renderer.listen(this.hostRef.nativeElement, "click",
                                                   () => this.clicked());
      }
   }

   private clearClickListener(): void {
      if(this.clickListener) {
         this.clickListener();
         this.clickListener = null;
      }
   }

   private clicked(): void {
      if(this.tooltipShowing()) {
         // a tooltip opened by hover or focus stays; one opened by a click toggles closed
         if(this.openedByClick) {
            this.close();
         }
         else {
            this.openedByClick = true;
         }
      }
      else if(this.wTooltip) {
         this.clearTimeout();
         this.showTooltip(true);
         this.openedByClick = this.tooltipShowing();
      }
   }

   private addOutsideListener(): void {
      this.clearOutsideListener();

      if(!this.tooltipOnClick || !this.tooltipRef) {
         return;
      }

      const doc: Document = this.hostRef.nativeElement.ownerDocument;
      const tip = this.tooltipRef.location.nativeElement as HTMLElement;
      this.outsideDoc = doc;
      this.outsideDown = (e: Event) => {
         const target = e.target as Node;

         if(!this.hostRef.nativeElement.contains(target) && !tip.contains(target)) {
            this.close();
         }
      };
      this.zone.runOutsideAngular(() => doc.addEventListener("pointerdown", this.outsideDown, true));
   }

   private clearOutsideListener(): void {
      if(this.outsideDown) {
         this.outsideDoc.removeEventListener("pointerdown", this.outsideDown, true);
         this.outsideDown = null;
         this.outsideDoc = null;
      }
   }

   private clearSuppress(): void {
      this.suppressFocusTip = false;

      if(this.suppressTimeout != null) {
         clearTimeout(this.suppressTimeout);
         this.suppressTimeout = null;
      }
   }

   private startGrace(): void {
      this.clearGrace();
      this.graceTimeout = setTimeout(() => {
         this.graceTimeout = null;
         this.close();
      }, this.tooltipCloseGrace);
   }

   private clearGrace(): void {
      if(this.graceTimeout != null) {
         clearTimeout(this.graceTimeout);
         this.graceTimeout = null;
      }
   }

   private addTooltipListeners(): void {
      this.clearTooltipListeners();

      if(this.tooltipHoverable && this.tooltipRef) {
         const el = this.tooltipRef.location.nativeElement;
         this.tooltipEnterListener = this.renderer.listen(el, "mouseenter", () => this.clearGrace());
         this.tooltipLeaveListener = this.renderer.listen(el, "mouseleave", () => this.startGrace());
      }
   }

   private clearTooltipListeners(): void {
      if(this.tooltipEnterListener) {
         this.tooltipEnterListener();
         this.tooltipEnterListener = null;
      }

      if(this.tooltipLeaveListener) {
         this.tooltipLeaveListener();
         this.tooltipLeaveListener = null;
      }
   }

   /**
    * Escape dismisses a tooltip that opens on focus or can be hovered, wherever the pointer and the
    * focus are (WCAG 1.4.13). Listens on the document, in the capture phase, only while the tooltip
    * shows. It stops the keydown, and the matching keyup, so the global Escape handlers do not also
    * act on the same key press.
    */
   private addEscapeListener(): void {
      this.clearEscapeListener();

      if(!this.tooltipOnFocus && !this.tooltipHoverable && !this.tooltipOnClick) {
         return;
      }

      const doc: Document = this.hostRef.nativeElement.ownerDocument;
      this.escapeDoc = doc;
      this.escapeKeydown = (e: KeyboardEvent) => {
         if(e.key === "Escape" || e.key === "Esc") {
            if(this.tooltipShowing()) {
               this.close();
               e.stopPropagation();
               this.swallowEscapeKeyup(doc);
            }
         }
      };
      this.zone.runOutsideAngular(() => doc.addEventListener("keydown", this.escapeKeydown, true));
   }

   private clearEscapeListener(): void {
      if(this.escapeKeydown) {
         this.escapeDoc.removeEventListener("keydown", this.escapeKeydown, true);
         this.escapeKeydown = null;
         this.escapeDoc = null;
      }
   }

   private swallowEscapeKeyup(doc: Document): void {
      this.clearSwallow();
      this.swallowDoc = doc;
      this.swallowKeyup = (e: KeyboardEvent) => {
         if(e.key === "Escape" || e.key === "Esc") {
            e.stopPropagation();
            this.clearSwallow();
         }
      };
      doc.addEventListener("keyup", this.swallowKeyup, true);
      this.swallowTimeout = setTimeout(() => this.clearSwallow(), 500);
   }

   private clearSwallow(): void {
      if(this.swallowKeyup) {
         this.swallowDoc.removeEventListener("keyup", this.swallowKeyup, true);
         this.swallowKeyup = null;
         this.swallowDoc = null;
      }

      if(this.swallowTimeout != null) {
         clearTimeout(this.swallowTimeout);
         this.swallowTimeout = null;
      }
   }

   private isTooltipHandled(event: MouseEvent): boolean {
      return !!((<any> event).tooltipHandled);
   }

   private setTooltipHandled(event: MouseEvent): void {
      (<any> event).tooltipHandled = true;
   }

   private showTooltip(fromFocus: boolean = false) {
      if(!this.followCursor) {
         this.clearMousemoveListener();
      }

      const tooltipStr = this.getTooltipContent();

      if(typeof tooltipStr == "string" && !(<string> tooltipStr).trim() || tooltipStr == null) {
         return;
      }

      this.tooltipRef = this.tooltipService.createTooltip();
      this.tooltipRef.onDestroy(() => {
         this.tooltipRef = null;
         this.openedByClick = false;
      });
      const tooltip = this.tooltipRef.instance;
      tooltip.content = tooltipStr;
      tooltip.tooltipCSS = this.tooltipCSS;
      tooltip.dark = this.resolveDark();
      tooltip.modern = this.tooltipModern;
      tooltip.hoverable = this.tooltipHoverable;

      if(fromFocus || this.tooltipHoverable) {
         // left-aligned, 4px under the host, as the offsets are added back when positioning
         const rect = (this.hostRef.nativeElement as HTMLElement).getBoundingClientRect();
         this.mousePosition = new Point(rect.left - this.offsetLeft,
                                        rect.bottom + 4 - this.offsetTop);
      }

      this.tooltipRef.instance.updateView();
      this.positionTooltipWithinViewport();
      this.addTooltipListeners();
      this.addEscapeListener();
      this.addOutsideListener();
   }

   /**
    * Whether the tooltip about to be shown belongs to a dark surface.
    *
    * Read from the hovered element upwards, not from the body: the tooltip is reparented to the
    * document body, so it has no assembly ancestor of its own, and the body's dark class follows the
    * org property while an assembly's palette follows its mark. Those two disagree in both
    * directions -- a dark-marked chart in a light org, a light-marked one in a dark org -- and either
    * mismatch is visible as a tooltip in the wrong palette on a mixed dashboard.
    *
    * The nearest wrapper decides, because viz-modern and viz-dark are bound together onto the same
    * assembly element. No wrapper means light, and the body's dark class is deliberately NOT
    * consulted as a fallback: viz-shell-dark redefines only the --inet-viz-* state tokens and paints
    * no surface, so the shell's own surfaces -- the repository and asset trees, the query panes, the
    * worksheet detail pane, combo-box lists -- stay light even in a dark org, and a dark tooltip over
    * them would be the same mismatch in a different place. It also settles the unmarked case: a
    * legacy assembly carries neither class and renders light, so its tooltip is light too.
    *
    * Light here means the shell's tooltip palette. A dark shell (shell-dark on <html>) redefines the
    * shell tokens that palette reads, so there a tooltip from a light assembly is drawn dark: like
    * every body-attached popup it is shell chrome. Only a dark mark selects the viz dark palette.
    */
   private resolveDark(): boolean {
      const host = this.hostRef?.nativeElement as HTMLElement;
      const wrapper = host?.closest(".viz-modern, .viz-dark");

      return !!wrapper && wrapper.classList.contains("viz-dark");
   }

   /**
    * The room a tooltip has. On a phone the viewer toolbar is not part of it: a tooltip over it
    * would hide the selected component's buttons, so it goes below the point instead.
    */
   private usableBounds(container: HTMLElement): Rectangle {
      const bounds = Rectangle.fromClientRect(container.getBoundingClientRect());
      const toolbar = GuiTool.isMobileDevice() ?
         document.querySelector(".viewer-toolbar.mobile") : null;
      const covered = toolbar ? toolbar.getBoundingClientRect().bottom - bounds.y : 0;

      return covered > 0 && covered < bounds.height ?
         new Rectangle(bounds.x, bounds.y + covered, bounds.width, bounds.height - covered) :
         bounds;
   }

   private positionTooltipWithinViewport() {
      if(!!this.tooltipRef && !!this.mousePosition) {
         const tooltipElement = this.tooltipRef.location.nativeElement as HTMLElement;
         const container = tooltipElement.parentElement;

         if(!!container) {
            if(this.showTail && this.positionWithTail(tooltipElement, container)) {
               return;
            }

            const tooltipBounds = Rectangle.fromClientRect(tooltipElement.getBoundingClientRect());
            const restrictBounds = this.usableBounds(container);
            const naturalRightBound = this.mousePosition.x + this.offsetLeft + tooltipBounds.width;
            const naturalBottomBound = this.mousePosition.y + this.offsetTop + tooltipBounds.height;
            const tooltipIntersectsRightBoundary = naturalRightBound
               > restrictBounds.x + restrictBounds.width;
            const tooltipIntersectsBottomBoundary = naturalBottomBound
               > restrictBounds.y + restrictBounds.height;
            let xPosition: number;
            let yPosition: number;

            if(tooltipIntersectsRightBoundary) {
               xPosition = restrictBounds.x + restrictBounds.width - tooltipBounds.width;
            }
            else {
               xPosition = this.mousePosition.x + this.offsetLeft;
            }

            if(tooltipIntersectsBottomBoundary && tooltipIntersectsRightBoundary) {
               yPosition = this.mousePosition.y - this.offsetTop - tooltipBounds.height;
            }
            else if(tooltipIntersectsBottomBoundary) {
               yPosition = restrictBounds.y + restrictBounds.height - tooltipBounds.height;
            }
            else {
               yPosition = this.mousePosition.y + this.offsetTop;
            }

            xPosition = Math.max(xPosition, 0);
            // only a phone's bounds start below the viewer toolbar
            yPosition = Math.max(yPosition, GuiTool.isMobileDevice() ? restrictBounds.y : 0, 0);
            this.renderer.setStyle(tooltipElement, "top", yPosition + "px");
            this.renderer.setStyle(tooltipElement, "left", xPosition + "px");
            this.tooltipRef.instance.updateView();
         }
      }
   }

   /**
    * Places the box against the hovered mark's rect with a tail pointing at it;
    * returns false, falling back to the cursor-offset path, when no anchor is
    * available or the box cannot clear the anchor.
    */
   private positionWithTail(tooltipElement: HTMLElement, container: HTMLElement): boolean {
      const anchor = !!this.tailAnchor ? this.tailAnchor() : null;

      if(!anchor) {
         this.applyTail(null, 0, null);
         return false;
      }

      const key = `${anchor.x},${anchor.y}`;

      // The anchor is the mark, so the box holds still while the cursor moves across it.
      if(key === this.lastAnchorKey) {
         return true;
      }

      const bounds = Rectangle.fromClientRect(tooltipElement.getBoundingClientRect());
      const placement = computeTailPlacement({
         anchor,
         hostWidth: bounds.width,
         hostHeight: bounds.height,
         container: this.usableBounds(container),
         axis: this.tailAxis,
         modern: this.tooltipModern
      });

      if(!placement) {
         this.lastAnchorKey = null;
         this.applyTail(null, 0, null);
         return false;
      }

      this.lastAnchorKey = key;
      const top = Math.max(placement.y, 0);
      const left = Math.max(placement.x, 0);
      this.renderer.setStyle(tooltipElement, "top", top + "px");
      this.renderer.setStyle(tooltipElement, "left", left + "px");
      this.applyTail(placement.tailSide, placement.tailOffset, {
         width: bounds.width - 2 * TOOLTIP_INSET,
         height: bounds.height - 2 * TOOLTIP_INSET
      });

      return true;
   }

   private applyTail(tailSide: TailSide | null, tailOffset: number,
                     boxSize: { width: number, height: number } | null): void
   {
      const tooltip = this.tooltipRef.instance;
      tooltip.tailSide = tailSide;
      tooltip.tailOffset = tailOffset;
      tooltip.boxSize = boxSize;
      tooltip.updateView();
   }

   private tooltipShowing(): boolean {
      return !!this.tooltipRef;
   }

   private clearTimeout() {
      if(this.timeout != null) {
         clearTimeout(this.timeout);
         this.timeout = null;
      }
   }

   private clearMousemoveListener() {
      if(!!this.mousemoveListener) {
         this.mousemoveListener();
         this.mousemoveListener = null;
      }
   }

   private clearMouseenterListener() {
      if(!!this.mouseenterListener) {
         this.mouseenterListener();
         this.mouseenterListener = null;
      }
   }

   private clearMouseleaveListener() {
      if(!!this.mouseleaveListener) {
         this.mouseleaveListener();
         this.mouseleaveListener = null;
      }
   }

   private clearMousedownListener() {
      if(!!this.mousedownListener) {
         this.mousedownListener();
         this.mousedownListener = null;
      }
   }

   private getTooltipContent(): string | TemplateRef<any> {
      return (this.wTooltip instanceof Function) ? this.wTooltip() : this.wTooltip;
   }
}
