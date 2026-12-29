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
import { GuiTool } from "../../common/util/gui-tool";
import {
   ChangeDetectorRef,
   Directive,
   ElementRef,
   EventEmitter,
   HostListener,
   Input, NgZone,
   OnDestroy,
   Output,
   TemplateRef
} from "@angular/core";
import { Point } from "../../common/data/point";
import { DropdownOptions } from "./dropdown-options";
import { DropdownRef } from "./fixed-dropdown-ref";
import { FixedDropdownService } from "./fixed-dropdown.service";

@Directive({
    selector: "[fixedDropdown]",
    exportAs: "fixedDropdown",
    standalone: true
})
export class FixedDropdownDirective implements OnDestroy {
   @Input() fixedDropdown: TemplateRef<any>;
   @Input() dropdownPlacement: "mouse" | "bottom" | "right" = "mouse";
   @Input() disabled: boolean = false;
   @Input() id: string;
   @Input() disabledSelfAction: boolean = false;
   @Output() openChange = new EventEmitter<boolean>();
   private _autoClose: boolean = true;
   private _closeOnOutsideClick: boolean = true;
   private _closeOnWindowResize: boolean = true;
   private _closeOnEsc: boolean = true;
   // opt-in (default false): see DropdownOptions
   @Input() closeOnAncestorScroll: boolean = false;
   @Input() fitViewport: boolean = false;
   // opt-in (Bug #84351, default false): Esc returns focus to this element (modern look)
   @Input() returnFocusOnEsc: boolean = false;
   // opt-in (Bug #84830): the element that takes focus back on Esc when it is not this element
   // (a focusable child of a non-focusable host)
   @Input() returnFocusElement: Element = null;
   // opt-ins of the Format panel popups (Bug #84086), all off by default: a gap in px between the
   // anchor and a "bottom" popup, the element whose box positions the popup (default: this
   // element; focus and scroll-close still use this element), and opening above the anchor when
   // the popup does not fit below
   @Input() dropdownOffset: number = 0;
   @Input() anchorElement: Element = null;
   @Input() flip: boolean = false;
   // opt-in (default false): an open "bottom" popup moves with its anchor element when the layout
   // moves the element
   @Input() followAnchor: boolean = false;
   // opt-in (Bug #85747, default false): a "bottom" popup's right edge lines up with the anchor's
   @Input() alignRight: boolean = false;
   // opt-in (Bug #85747, default false): Enter or Space toggles the popup in every look, even after
   // a mouse press closed it (see clicked())
   @Input() keyboardToggle: boolean = false;
   private _zIndex: number = null;
   private dropdown: DropdownRef = null;
   private isDropdownOpenOnMousedown: boolean;

   constructor(private dropdownService: FixedDropdownService,
               private elementRef: ElementRef,
               private changeRef: ChangeDetectorRef,
               private zone: NgZone)
   {
   }

   ngOnDestroy() {
      this.close();
   }

   @Input()
   set autoClose(flag: boolean) {
      this._autoClose = flag;

      if(this.dropdown) {
         this.dropdown.dropdownInstance.autoClose = this.autoClose;
      }
   }

   get autoClose(): boolean {
      return this._autoClose;
   }

   @Input()
   set zIndex(flag: number) {
      this._zIndex = flag;

      if(this.dropdown) {
         this.dropdown.dropdownInstance.zIndex = this.zIndex;
      }
   }

   get zIndex(): number {
      return this._zIndex;
   }

   @Input()
   set closeOnOutsideClick(flag: boolean) {
      this._closeOnOutsideClick = flag;

      if(this.dropdown) {
         this.dropdown.dropdownInstance.closeOnOutsideClick = this.closeOnOutsideClick;
      }
   }

   get closeOnOutsideClick(): boolean {
      return this._closeOnOutsideClick;
   }

   @Input()
   set closeOnWindowResize(flag: boolean) {
      this._closeOnWindowResize = flag;

      if(this.dropdown) {
         this.dropdown.dropdownInstance.closeOnWindowResize = this.closeOnWindowResize;
      }
   }

   get closeOnWindowResize(): boolean {
      return this._closeOnWindowResize;
   }

   @Input()
   set closeOnEsc(flag: boolean) {
      this._closeOnEsc = flag;

      if(this.dropdown) {
         this.dropdown.dropdownInstance.closeOnEsc = this._closeOnEsc;
      }
   }

   get closeOnEsc(): boolean {
      return this._closeOnEsc;
   }

   get closed(): boolean {
      return !this.dropdown || this.dropdown?.closed;
   }

   @HostListener("mousedown")
   public mousedown() {
      if(this.disabledSelfAction) {
         return;
      }

      // If dropdown is open on mousedown, don't open it on click.
      this.isDropdownOpenOnMousedown = this.dropdown && !this.dropdown.closed;
   }

   @HostListener("click", ["$event"])
   public clicked(event: MouseEvent) {
      if(this.disabledSelfAction) {
         return;
      }

      // A click made from the keyboard (detail 0) has no mousedown before it, so a flag left by an
      // earlier mouse press must not swallow it. Modern look only (Bug #83489), or opted in.
      if((this.keyboardToggle || GuiTool.isVizShell()) && event && event.detail === 0) {
         this.isDropdownOpenOnMousedown = false;
      }

      this.toggleDropdown(event);
   }

   public toggleDropdown(event: MouseEvent) {
      if(!this.disabled && (!this.dropdown || this.dropdown.closed) && !!this.fixedDropdown &&
         !this.isDropdownOpenOnMousedown)
      {
         const position = this.getDropdownPosition(event);
         const options: DropdownOptions = {
            position,
            contextmenu: false,
            autoClose: this.autoClose,
            closeOnOutsideClick: this.closeOnOutsideClick,
            closeOnWindowResize: this.closeOnWindowResize,
            zIndex: this.zIndex,
         };

         if(this.closeOnAncestorScroll) {
            options.closeOnAncestorScroll = true;
            options.anchor = this.elementRef.nativeElement;
         }

         if(this.returnFocusOnEsc) {
            options.returnFocusOnEsc = true;
            options.anchor = this.returnFocusElement || this.elementRef.nativeElement;
         }

         if(this.fitViewport) {
            options.fitViewport = true;
         }

         if(this.flip && this.dropdownPlacement === "bottom") {
            options.flip = true;
            options.flipAnchorTop = this.getPositionAnchor().getBoundingClientRect().top;
            options.flipGap = this.dropdownOffset || 0;
         }

         if(this.followAnchor && this.dropdownPlacement === "bottom") {
            options.followAnchor = this.getPositionAnchor();
         }

         if(this.alignRight && this.dropdownPlacement === "bottom") {
            // opened at the left edge so the pane is measured at its natural width
            options.alignRightEdge = position.x +
               this.getPositionAnchor().getBoundingClientRect().width;
            options.position = {x: 0, y: position.y};
         }

         this.openChange.emit(true);
         this.dropdown = this.dropdownService.open(this.fixedDropdown, options);
         const dropdownRef = this.dropdown;

         this.zone.run(() => {
            this.changeRef.detectChanges();
         });

         const sub = dropdownRef.closeEvent.subscribe(() => {
            this.openChange.emit(false);
            if(this.dropdown === dropdownRef) {
               this.dropdown = null;
            }
            sub.unsubscribe();
         });
      }
      else if(this.dropdown) {
         this.close();
      }
   }

   public open(event: MouseEvent) {
      if(this.dropdown == null || this.dropdown.closed) {
         this.isDropdownOpenOnMousedown = false;
         this.toggleDropdown(event);
      }
   }

   public close(): void {
      if(this.dropdown) {
         const closed = this.dropdown.close();
         if(closed) {
            this.openChange.emit(false);
         }
         this.dropdown = null;
      }
   }

   // the element whose box positions a "bottom" popup
   private getPositionAnchor(): Element {
      return this.anchorElement || this.elementRef.nativeElement;
   }

   private getDropdownPosition(event: MouseEvent): Point {
      const box = this.elementRef.nativeElement.getBoundingClientRect();
      let position: Point;

      switch(this.dropdownPlacement) {
      case "mouse":
         // A click made from the keyboard (Enter or Space on a button) has no pointer position
         // (detail 0, clientX/Y 0): anchor it under the element instead of the page's corner.
         // Modern look only (Bug #83387).
         if(GuiTool.isVizShell() && event && event.detail === 0 && !event.clientX &&
            !event.clientY)
         {
            position = {x: box.left, y: box.bottom};
         }
         else {
            position = {x: event.clientX, y: event.clientY};
         }

         break;
      case "bottom": {
         const anchorBox = this.getPositionAnchor().getBoundingClientRect();
         position = {x: anchorBox.left, y: anchorBox.bottom + (this.dropdownOffset || 0)};
      }
         break;
      case "right":
         position = {x: box.right, y: box.top};
         break;
      default:
         position = {x: 0, y: 0};
      }

      return position;
   }
}
