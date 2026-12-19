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
   HostListener,
   Input,
   OnDestroy,
   Output,
   Renderer2,
   ViewChild,
} from "@angular/core";
import { ModalDismissReasons } from "@ng-bootstrap/ng-bootstrap";
import { DropdownObserver } from "../services/dropdown-observer.service";
import { DialogService } from "./dialog-service.service";
import { SlideOutRef } from "./slide-out-ref";
import { NotificationsComponent } from "../notifications/notifications.component";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { BlockMouseDirective } from "../mouse-event/block-mouse.directive";
import { deepActiveElement, FOCUSABLE, isTextEntry, tryFocus } from "./slide-out-focus";


@Component({
    selector: "slide-out",
    templateUrl: "slide-out.component.html",
    styleUrls: ["slide-out.component.scss"],
    imports: [BlockMouseDirective, FixedDropdownDirective, NotificationsComponent]
})
export class SlideOutComponent implements AfterViewInit, OnDestroy {
   private static readonly FOCUS_WATCH_MS = 2000;
   @Input() limitResize: boolean = true;
   @Input() title: string = "";
   @Input() keyboard: boolean = true;
   @Input() size: "sm" | "lg" = null;
   @HostBinding("class") @Input() side: "left" | "right" = "left";
   @Input() windowClass: string = null;
   @Input() changedByOthers: boolean = false;
   @Output() dismiss: EventEmitter<any> = new EventEmitter<any>();
   public visible: boolean = true;
   open: boolean = true;
   @ViewChild("contentContainer") contentContainer: ElementRef;
   private resizeListener: () => void;
   private resizeEndListener: () => void;
   explicitWidth: number = null;
   resizeX: number = null;
   resizeW: number = null;
   minWidth: number = 200;

   private opener: Element = null;
   private focusObserver: MutationObserver = null;
   private focusTimer: any = null;
   private destroyed = false;

   constructor(private dialogService: DialogService, private renderer: Renderer2,
               private dropdownObserver: DropdownObserver, private host: ElementRef)
   {
   }

   // z-index, under modal 1050, and top slideout 10490
   @HostBinding("style.z-index") zIndex = 10480;

   // adding the 'modal' class at the top level ensures nested modal classes work
   @HostBinding("class") modalClass = "modal";

   @HostBinding("style.width") width = "auto";

   ngAfterViewInit(): void {
      this.dropdownObserver.onDropdownOpened();
   }

   ngOnDestroy(): void {
      this.destroyed = true;
      this.stopFocusWatch();

      if(this.open) {
         this.dropdownObserver.onDropdownClosed();
      }
   }

   /**
    * Move keyboard focus into the panel when it opens, the way a modal dialog does: an
    * element marked ngbAutofocus, else the first control of the dialog body, else the first
    * control of the panel. The content can render after the panel opens (a model that
    * arrives from the server, tabs), so the placement is retried while the panel's content
    * changes, for at most two seconds. Focus that something else already placed (the
    * dialog itself, or the user) is never taken away.
    *
    * @param opener the element that had focus when the panel was opened.
    */
   focusInitial(opener: Element = null): void {
      this.opener = opener;
      this.stopFocusWatch();

      if(this.destroyed || this.tryFocusInitial()) {
         return;
      }

      const host: HTMLElement = this.host.nativeElement;
      this.focusObserver = new MutationObserver(() => {
         if(this.tryFocusInitial()) {
            this.stopFocusWatch();
         }
      });
      this.focusObserver.observe(host, { childList: true, subtree: true });
      this.focusTimer = setTimeout(() => this.stopFocusWatch(), SlideOutComponent.FOCUS_WATCH_MS);
   }

   private stopFocusWatch(): void {
      this.focusObserver?.disconnect();
      this.focusObserver = null;

      if(this.focusTimer != null) {
         clearTimeout(this.focusTimer);
         this.focusTimer = null;
      }
   }

   /**
    * @return true when there is nothing more to do (focus is on a control of the panel, or
    *         somebody else owns it, or the panel is not showing), false when the content has
    *         no control yet and the panel itself holds the focus until one appears.
    */
   private tryFocusInitial(): boolean {
      const host: HTMLElement = this.host.nativeElement;
      const container: HTMLElement = this.contentContainer?.nativeElement;
      const active = deepActiveElement();

      if(!this.visible || !this.open) {
         return true;
      }

      // the page, the panel itself, or the dialog body that enterSubmit focuses to catch the
      // Enter key: none of them is a control, so the focus may still move on to one
      const placeholder = !active || active === document.body || active === container ||
         host.contains(active) && active.matches(".modal-body[tabindex='-1']");

      if(!placeholder) {
         // inside the panel: the dialog placed it. Elsewhere: the user moved on, unless it is
         // still the element that opened the panel, and that is not a field being typed in.
         if(host.contains(active) || active !== this.opener || isTextEntry(active)) {
            return true;
         }
      }

      for(const target of SlideOutComponent.findInitialTargets(host)) {
         if(tryFocus(target)) {
            return true;
         }
      }

      if(container && active !== container) {
         // the panel is only focusable while it holds the focus for the control that is
         // still to come; a permanent tabindex would make a click on blank space focus it
         if(!container.hasAttribute("tabindex")) {
            container.setAttribute("tabindex", "-1");
            container.addEventListener("blur", () => container.removeAttribute("tabindex"),
                                       { once: true });
         }

         container.focus({ preventScroll: true });
      }

      return false;
   }

   /**
    * The controls that may take the initial focus, best first: what the dialog marks as its
    * default (defaultFocus, autofocus, ngbAutofocus), the controls of the dialog body, the
    * controls outside the dialog header, then any control.
    */
   private static findInitialTargets(host: HTMLElement): HTMLElement[] {
      const content: HTMLElement = host.querySelector(".content-div");

      if(!content) {
         return [];
      }

      const usable = (el: Element): boolean => {
         const e = <HTMLElement> el;
         return !e.closest("[hidden], [inert], fieldset[disabled]") && !(<any> e).disabled &&
            (typeof e.checkVisibility != "function" ||
               e.checkVisibility({ visibilityProperty: true }));
      };
      const all = (root: ParentNode, selector: string,
                   accept: (el: Element) => boolean = () => true): HTMLElement[] =>
         <HTMLElement[]> Array.from(root.querySelectorAll(selector))
            .filter(el => usable(el) && accept(el));
      const body = content.querySelector(".modal-body");

      return [
         ...all(content, "[defaultFocus], [autofocus], [ngbAutofocus]"),
         ...(body ? all(body, FOCUSABLE) : []),
         ...all(content, FOCUSABLE, el => !el.closest(".modal-header")),
         ...all(content, FOCUSABLE)
      ];
   }

   setOnTop(onTop: boolean) {
      this.zIndex = onTop ? 10490 : 10480;
   }

   isOnTop(): boolean {
      return this.zIndex > 10480;
   }

   isSlideoutOnTop(idx: number): boolean {
      return this.dialogService.isSlideoutOnTop(idx);
   }

   setExpanded(expanded: boolean): void {
      if(expanded !== this.open) {
         if(expanded) {
            this.dropdownObserver.onDropdownOpened();
         }
         else {
            this.dropdownObserver.onDropdownClosed();
         }
      }

      const expanding = expanded && !this.open;
      this.open = expanded;

      if(expanding) {
         this.focusAfterExpand();
      }
   }

   isExpanded(): boolean {
      return this.open;
   }

   toggle(): void {
      this.open = !this.open;

      if(this.open) {
         this.dropdownObserver.onDropdownOpened();
         this.focusAfterExpand();
      }
      else {
         this.dropdownObserver.onDropdownClosed();
      }
   }

   /**
    * Collapsing removes the panel's content, which drops the focus to the page; when it is
    * expanded again the focus goes back into it, unless the user has put it somewhere else.
    */
   private focusAfterExpand(): void {
      setTimeout(() => this.focusInitial(null));
   }

   get sizeClass(): string {
      return this.size ? "modal-" + this.size : null;
   }

   @HostListener("document:keyup.esc", ["$event"])
   escKey(event): void {
      if(this.keyboard && !event.defaultPrevented && this.dialogService.openPopups == 0) {
         this.dismissComponent(ModalDismissReasons.ESC);
      }
   }

   dismissComponent(reason: any): void {
      this.dismiss.emit(reason);
   }

   getCurrentSlideouts(): SlideOutRef[] {
      return this.dialogService.getCurrentSlideOuts();
   }

   dismissAll() {
      this.dialogService.dismissAllSlideouts();
   }

   showSlideout(idx: number) {
      this.dialogService.showSlideout(idx);
   }

   startResize(event: MouseEvent) {
      event.preventDefault();
      this.resizeX = event.pageX;
      this.explicitWidth = this.contentContainer.nativeElement.getBoundingClientRect().width;
      this.resizeW = this.explicitWidth;

      if(!this.limitResize && !!this.contentContainer) {
         this.renderer.setStyle(this.contentContainer.nativeElement, "max-width", "100%");
      }

      this.resizeListener = this.renderer.listen("document", "mousemove", (evt: MouseEvent) => {
         this.explicitWidth = this.resizeW + evt.pageX - this.resizeX;
         evt.preventDefault();
      });
      this.resizeEndListener = this.renderer.listen("document", "mouseup", () => {
         this.resizeListener();
         this.resizeEndListener();
      });
   }

   renameTitle(oldObjectId: string, newObjectId: string): void {
      if(!!newObjectId && !!this.title) {
         this.title = this.title.replace(oldObjectId, newObjectId);
      }
   }

   get actualWidth(): number {
      return this.explicitWidth != null && this.explicitWidth < this.minWidth ? this.minWidth
         : this.explicitWidth;
   }
}
