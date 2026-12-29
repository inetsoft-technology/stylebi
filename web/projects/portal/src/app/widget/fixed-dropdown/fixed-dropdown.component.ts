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
  Component,
  ElementRef,
  EventEmitter,
  HostBinding,
  Inject,
  Input,
  OnDestroy,
  OnInit,
  Output,
  Renderer2,
  DOCUMENT
} from "@angular/core";
import { Point } from "../../common/data/point";
import { Rectangle } from "../../common/data/rectangle";
import { GuiTool } from "../../common/util/gui-tool";
import { DropdownStackService } from "./dropdown-stack.service";

// Dispatched (bubbling) from inside a dropdown pane after its content grew because of a user
// action; a pane opened with fitViewport then re-fits itself (see FixedDropdownComponent.reposition)
export const FIXED_DROPDOWN_REFIT_EVENT = "fixed-dropdown-refit";

// the pane keeps this many px from the viewport edge, in the shift and in the cap
const VIEWPORT_MARGIN = 8;
// a capped pane is not smaller than this (defensive minimum)
const MIN_CAPPED_HEIGHT = 240;
const MAX_HEIGHT_VAR = "--inet-dropdown-max-height";

@Component({
    selector: "fixed-dropdown",
    templateUrl: "fixed-dropdown.component.html",
    standalone: true
})
export class FixedDropdownComponent implements OnInit, AfterViewInit, OnDestroy {
   @Input() container: Element;
   @Input() allowPositionOutsideContainer: boolean = false;
   @Input() autoClose: boolean = true;
   @Input() closeOnOutsideClick: boolean = true;
   @Input() closeOnWindowResize: boolean = true;
   @Input() closeOnEsc: boolean = true;
   @Input() zIndex: number;
   // opt-in (default false): close while open when an ancestor of the anchor scrolls
   @Input() closeOnAncestorScroll: boolean = false;
   // the trigger element; focus returns to it when a scroll closes the dropdown
   @Input() anchor: Element;
   // opt-in (default false, Bug #84351): Esc closes the dropdown and focus goes back to the anchor
   // (modern look only), as for a select list; set only for the Bookmarks dropdown
   @Input() returnFocusOnEsc: boolean = false;
   // opt-in (default false): cap the height to the viewport, shift the pane up on a user expand
   @Input() fitViewport: boolean = false;
   // opt-in (default false, Bug #84086): open above the anchor when the pane does not fit below
   @Input() flip: boolean = false;
   // top of the anchor and the gap kept between it and the pane, set with flip
   flipAnchorTop: number = 0;
   flipGap: number = 0;
   // opt-in (default null): the element the open pane moves with, see startFollowingAnchor
   followAnchor: Element = null;
   // opt-in (default null): the x the pane's right edge is put at, see alignRight
   private alignRightEdge: number = null;
   @Output() onOpen = new EventEmitter<void>(true);
   @Output() onClose = new EventEmitter<void>();
   @HostBinding("class.fixed-dropdown") fixedDropdownCSS: boolean = true;
   protected listeners: Function[] = [];
   private listenerTick: any;
   private dropdownPosition: Point;
   private mobile = GuiTool.isMobileDevice();
   // Initially have opacity 0 to prevent showing the viewport repositioning.
   private opacity: number = 0;
   private resizeObserver: ResizeObserver;
   // watches followAnchor and its ancestors; followBox is the anchor's last box
   private followObserver: ResizeObserver;
   private followBox: DOMRect;
   // ngb-modal-window elements present when this dropdown opened; a modal not in this set was
   // opened after the dropdown and is above it
   private modalsAtOpen: Set<Element> = new Set();
   // set on an Esc keydown while a dialog opened after this dropdown is present
   private escDownWithDialogAbove: boolean = false;

   constructor(protected elementRef: ElementRef,
               protected renderer: Renderer2,
               @Inject(DOCUMENT) protected document: Document,
               protected dropdownService: DropdownStackService)
   {
      this.dropdownPosition = new Point();
   }

   ngOnInit() {
      this.modalsAtOpen = new Set(this.document.querySelectorAll("ngb-modal-window"));

      // Capture phase: BlockMouseDirective stops the event before the bubble phase. Assigned on
      // every Esc keydown so a stale flag never survives to the next Esc.
      const onKeydown = (e: KeyboardEvent) => {
         if(e.key === "Escape" || e.key === "Esc") {
            this.escDownWithDialogAbove = this.hasDialogAbove();
         }
      };
      this.document.addEventListener("keydown", onKeydown, true);
      this.listeners.push(() => this.document.removeEventListener("keydown", onKeydown, true));

      if(this.fitViewport) {
         const refit = () => this.reposition(true);
         const host: HTMLElement = this.elementRef.nativeElement;
         host.addEventListener(FIXED_DROPDOWN_REFIT_EVENT, refit);
         this.listeners.push(() => host.removeEventListener(FIXED_DROPDOWN_REFIT_EVENT, refit));
      }

      // Wait a tick as the event that may have triggered the dynamic creation of this
      // component may not have bubbled to the document layer yet
      this.listenerTick = setTimeout(
         () => {
            if(this.container && this.container.tagName === "FORM") {
               this.listeners.push(
                  this.renderer.listen(this.container, "mousedown", (e) => this.documentMousedown(e)),
                  this.renderer.listen(this.container, "click", (e) => this.documentClick(e)),
               )
            }
            else {
               this.listeners.push(
                  this.renderer.listen("document", "mousedown", (e) => this.documentMousedown(e)),
                  this.renderer.listen("document", "click", (e) => this.documentClick(e)),
               )
            }

            this.listeners.push(
               this.renderer.listen("document", "keyup.esc", (e) => this.closeFromOutsideEsc(e)),
               this.renderer.listen("window", "resize", (e) => this.closeFromWindowResize(e)),
            );

            if(this.closeOnAncestorScroll) {
               // scroll does not bubble: capture it on the document to see every scroller
               const onScroll = (e: Event) => this.closeFromAncestorScroll(e);
               this.document.addEventListener("scroll", onScroll, true);
               this.listeners.push(() => this.document.removeEventListener("scroll", onScroll, true));
            }
         }, 0);
   }

   ngAfterViewInit() {
      this.onOpen.emit();
   }

   ngOnDestroy() {
      clearTimeout(this.listenerTick);
      this.listeners.forEach((callback) => callback());
      this.resizeObserver?.disconnect();
      this.resizeObserver = null;
      this.followObserver?.disconnect();
      this.followObserver = null;
      // a late onOpen must not start following a closed pane
      this.followAnchor = null;
   }

   @HostBinding("style.top.px")
   get topPosition() {
      return this.dropdownPosition.y;
   }

   @HostBinding("style.left.px")
   get leftPosition() {
      return this.dropdownPosition.x;
   }

   @HostBinding("style.z-index")
   get _zIndex() {
      return this.zIndex;
   }

   @HostBinding("style.opacity")
   get _opacity() {
      return this.opacity;
   }

   /**
    * Set the boundaries of the dropdown. If a container element defined then use those boundaries
    * to calculate the position; otherwise fall back to viewport bounds so the dropdown is never
    * clipped at the edge of the screen.
    */
   set dropdownBounds(dropdownBounds: Rectangle) {
      // set the position of the dropdown
      const x = this.alignRightEdge != null && dropdownBounds.width > 0
         ? Math.max(0, this.alignRightEdge - dropdownBounds.width) : dropdownBounds.x;
      this.dropdownPosition = new Point(x, dropdownBounds.y);
      this.opacity = 1;

      let restrictBounds: Rectangle;

      if(this.container) {
         const containerElement = this.container;
         restrictBounds = Rectangle.fromClientRect(containerElement.getBoundingClientRect());

         // Restricting to an empty rectangle (such as when the body size is 0) doesn't really
         // make sense so use the viewport size instead
         if(restrictBounds.isEmpty() || this.allowPositionOutsideContainer) {
            [restrictBounds.x, restrictBounds.y] = [0, 0];
            [restrictBounds.width, restrictBounds.height] = GuiTool.getViewportSize();
         }

         // for mobile device the body client height maybe not same with the viewport height
         // such as hide the url input.
         if(GuiTool.isMobileDevice() && containerElement == document.body) {
            restrictBounds.height = window.innerHeight;
         }
      }
      else {
         // No container supplied — clamp to the viewport so the dropdown is never cut off.
         const [vw, vh] = GuiTool.getViewportSize();
         restrictBounds = new Rectangle(0, 0, vw, vh);
      }

      const dropdownRight = x + dropdownBounds.width;
      const dropdownBottom = dropdownBounds.y + dropdownBounds.height;
      const restrictRight = restrictBounds.x + restrictBounds.width;
      const restrictBottom = restrictBounds.y + restrictBounds.height;

      if(dropdownRight > restrictRight) {
         this.dropdownPosition.x = Math.max(0, restrictRight - dropdownBounds.width);
      }

      if(dropdownBottom > restrictBottom) {
         const flipTop = this.flipAnchorTop - this.flipGap - dropdownBounds.height;

         // decided with the height known at open: above the anchor when it fits there, else the
         // clamp below
         if(this.flip && dropdownBounds.height > 0 && flipTop >= VIEWPORT_MARGIN) {
            this.dropdownPosition.y = flipTop;
         }
         else {
            this.dropdownPosition.y = Math.max(0, restrictBottom - dropdownBounds.height);
         }
      }
   }

   /**
    * Put the pane's right edge at this x. The pane stays hidden until its width has been measured
    * (the next dropdownBounds).
    */
   alignRight(edge: number): void {
      this.alignRightEdge = edge;
      this.opacity = 0;
   }

   /**
    * Fit the pane into the viewport (only with fitViewport). The pane keeps VIEWPORT_MARGIN from the
    * viewport edge. With userExpand (the content grew because the user asked) a pane that would
    * run past the bottom shifts up by the overflow, never down and never above the margin. Either
    * way its height is capped to the room left below its top, and the pane body scrolls
    * (.dropdown-pane--fit). Growth that comes later without a user action never moves the pane:
    * the resize observer only recomputes the cap.
    */
   reposition(userExpand: boolean = false): void {
      if(!this.fitViewport) {
         return;
      }

      const host: HTMLElement = this.elementRef.nativeElement;
      const viewport = GuiTool.getViewportSize()[1];

      if(viewport <= 0) {
         return;
      }

      host.style.removeProperty(MAX_HEIGHT_VAR);
      const height = host.getBoundingClientRect().height;
      const top = this.dropdownPosition.y;
      let newTop = top;

      if(userExpand && top + height > viewport - VIEWPORT_MARGIN) {
         newTop = Math.min(top, Math.max(VIEWPORT_MARGIN, viewport - VIEWPORT_MARGIN - height));
      }

      // the capped pane is not below the defensive minimum: shift up instead, never above the margin
      if(height > viewport - newTop - VIEWPORT_MARGIN &&
         viewport - newTop - VIEWPORT_MARGIN < MIN_CAPPED_HEIGHT)
      {
         newTop = Math.min(newTop, Math.max(VIEWPORT_MARGIN,
                                            viewport - VIEWPORT_MARGIN - MIN_CAPPED_HEIGHT));
      }

      if(newTop !== top) {
         this.dropdownPosition = new Point(this.dropdownPosition.x, newTop);
         host.style.top = newTop + "px";
      }

      this.applyCap(height);
      this.observeSize();
   }

   // the cap is derived from the current top and never moves the pane
   private applyCap(naturalHeight?: number): void {
      const host: HTMLElement = this.elementRef.nativeElement;
      const viewport = GuiTool.getViewportSize()[1];

      if(viewport <= 0) {
         return;
      }

      if(naturalHeight == null) {
         host.style.removeProperty(MAX_HEIGHT_VAR);
         naturalHeight = host.getBoundingClientRect().height;
      }

      const cap = viewport - this.dropdownPosition.y - VIEWPORT_MARGIN;

      if(naturalHeight > cap) {
         host.style.setProperty(MAX_HEIGHT_VAR, cap + "px");
      }
      else {
         host.style.removeProperty(MAX_HEIGHT_VAR);
      }
   }

   private observeSize(): void {
      if(this.resizeObserver || typeof ResizeObserver === "undefined") {
         return;
      }

      this.resizeObserver = new ResizeObserver(() => this.applyCap());
      this.resizeObserver.observe(this.elementRef.nativeElement);
   }

   /**
    * Only with followAnchor, called once the pane is placed: while open, the pane keeps the place it
    * took next to the anchor (under it with its gap, or above it when it flipped) when the layout
    * moves the anchor. Content above the anchor growing or shrinking resizes the anchor's ancestors,
    * so the anchor and its ancestors are watched; a scroll is left to closeOnAncestorScroll.
    */
   startFollowingAnchor(): void {
      if(!this.followAnchor || this.followObserver || typeof ResizeObserver === "undefined") {
         return;
      }

      this.followBox = this.followAnchor.getBoundingClientRect();
      this.followObserver = new ResizeObserver(() => this.followAnchorMove());

      for(let node = this.followAnchor; node; node = node.parentElement) {
         this.followObserver.observe(node);
      }
   }

   // moves the pane by the distance the anchor moved since the last check
   private followAnchorMove(): void {
      const anchor = this.followAnchor;

      if(!anchor || !this.followBox || !anchor.isConnected) {
         return;
      }

      const box = anchor.getBoundingClientRect();

      // a hidden anchor has no box: leave the pane where it is
      if(!box.width && !box.height) {
         return;
      }

      const dx = box.left - this.followBox.left;
      const dy = box.top - this.followBox.top;

      if(!dx && !dy) {
         return;
      }

      this.followBox = box;
      this.dropdownPosition = new Point(this.dropdownPosition.x + dx, this.dropdownPosition.y + dy);
      const host: HTMLElement = this.elementRef.nativeElement;
      host.style.left = this.dropdownPosition.x + "px";
      host.style.top = this.dropdownPosition.y + "px";
   }

   // check if target is the backdrop of a modal dialog
   private isBackdrop(target: Element): boolean {
      return target.classList.contains("modal") && target.classList.contains("fade");
   }

   private isDropdown(element: Element): boolean {
      return GuiTool.parentContainsClass(element, "fixed-dropdown");
   }

   private documentMousedown(event: MouseEvent) {
      // Bug #62941, when inside the shadow dom, event.target points to the shadow root instead of
      // the actual element that triggered the event so use event.composedPath instead. Need to get
      // the target here before setTimeout, otherwise composedPath will be empty
      let target = event.composedPath()[0] || event.target;

      // Bug #78604, decide now whether the target is inside this dropdown or inside one
      // stacked above it. Chromium can dispatch the click before the timer below, and an
      // autoClose dropdown above this one then closes itself and detaches the target first,
      // which would make the deferred check treat the click as an outside click.
      const insideStackedDropdown = this.elementContainsTarget(target) ||
         !this.dropdownService.isCurrent(this) && this.isDropdown(target as Element);

      // wait until a newly popped up fixed dropdown to set the current dropdown so
      // the isCurrent() check would work properly
      setTimeout(() => this.documentMousedown0(event, target, insideStackedDropdown), 0);
   }

   private documentMousedown0(event: MouseEvent, target: EventTarget,
                              insideStackedDropdown: boolean = false)
   {
      const element = target as Element;
      const containsTarget = this.elementContainsTarget(target);
      const currentDropdown = this.dropdownService.isCurrent(this);
      const shouldClose = this.closeOnOutsideClick && !insideStackedDropdown && !containsTarget &&
         !this.isBackdrop(element) &&
         (!this.isDropdown(element) || currentDropdown);

      if(shouldClose)
      {
         this.onClose.emit();
         event.stopPropagation();
      }
   }

   private documentClick(event: MouseEvent) {
      const currentDropdown = this.dropdownService.isCurrent(this);
      const shouldClose = event.button !== 2 && this.autoClose && currentDropdown;

      if(shouldClose) {
         this.onClose.emit();
         event.stopPropagation();
      }
   }

   private hasDialogAbove(): boolean {
      return Array.from(this.document.querySelectorAll("ngb-modal-window"))
         .some(modal => !this.modalsAtOpen.has(modal));
   }

   private closeFromOutsideEsc(event: KeyboardEvent) {
      // Esc acts on the top layer only: a dialog opened after this dropdown owns this Esc
      if(this.escDownWithDialogAbove) {
         this.escDownWithDialogAbove = false;
         return;
      }

      if(this.closeOnEsc) {
         // One Esc closes one thing, in every look (Bug #84144). A dropdown open above this one
         // (a list in a popup) takes this Esc; the dropdown under it stays open.
         const top = this.dropdownService.current();

         if(top && top !== this && top.closeOnEsc) {
            return;
         }

         // focus is not on the trigger while its list is open (it is on the page body): put
         // it back on the trigger when Esc closes the list
         if(this.closeOnAncestorScroll && this.anchor) {
            this.onClose.emit();
            (this.anchor as HTMLElement).focus?.();
            return;
         }

         if(this.returnFocusOnEsc && this.anchor) {
            this.onClose.emit();
            (this.anchor as HTMLElement).focus?.();
            return;
         }

         this.onClose.emit();
      }
   }

   /**
    * Close when an element that holds the anchor scrolls (the anchor moves away from the menu).
    * A scroll inside the menu, or of an unrelated element, leaves it open. Nothing is selected;
    * focus goes back to the anchor.
    */
   private closeFromAncestorScroll(event: Event) {
      const target = event.target as Node;
      const menu: HTMLElement = this.elementRef.nativeElement;

      if(!this.closeOnAncestorScroll || !this.anchor || !target || !target.contains ||
         !target.contains(this.anchor) || menu.contains(target))
      {
         return;
      }

      this.onClose.emit();
      (this.anchor as HTMLElement).focus?.();
   }

   private closeFromWindowResize(event: Event) {
      // opening keyboard on mobile causes window resize
      if(this.closeOnWindowResize && !this.mobile) {
         this.onClose.emit();
      }
   }

   tryClose() {
      if(this.autoClose) {
         this.onClose.emit();
      }
   }

   protected elementContainsTarget(target: EventTarget): boolean {
      return this.elementRef.nativeElement.contains(target);
   }

   /**
    * True if the node is inside this dropdown (used to tell a parent popup from an unrelated one).
    */
   public containsNode(node: EventTarget): boolean {
      return this.elementContainsTarget(node);
   }
}
