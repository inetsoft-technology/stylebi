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
   Directive,
   ElementRef,
   EventEmitter,
   HostListener,
   Input,
   Output
} from "@angular/core";

const ENABLED_ITEMS =
   "[role=menuitem]:not(.disabled):not([aria-disabled=true]):not(.disable-link)";

/**
 * Keyboard operation of a template menu (a role="menu" list in a fixed dropdown), modern look
 * (Bug #84830). Put it on the menu element. The menu's trigger is the bound value: when the menu was
 * opened from the keyboard (the trigger shows :focus-visible) the first enabled row takes focus.
 * Up and Down move with no wrap, Home and End go to the first and last enabled row, Space (and
 * Enter, for a row that has no enterClick of its own) activates the row, and Tab hands focus back
 * to the trigger before the browser moves on, and asks for the menu to be closed. Escape is the
 * fixed dropdown's returnFocusOnEsc. The rows carry role="menuitem" and tabindex -1 in the template.
 */
@Directive({
   selector: "[menuKeyboard]",
   standalone: true
})
export class MenuKeyboardDirective implements AfterViewInit {
   @Input("menuKeyboard") trigger: HTMLElement | null = null;
   @Output() closeMenu = new EventEmitter<void>();

   constructor(private host: ElementRef<HTMLElement>) {
   }

   ngAfterViewInit(): void {
      if(this.trigger && this.trigger.matches(":focus-visible")) {
         this.items()[0]?.focus({preventScroll: true});
      }
   }

   private items(): HTMLElement[] {
      return Array.from(this.host.nativeElement.querySelectorAll<HTMLElement>(ENABLED_ITEMS));
   }

   @HostListener("keydown", ["$event"])
   onKeydown(event: KeyboardEvent): void {
      // no trigger bound: the classic look, where the menu keeps its own keyboard behavior
      if(!this.trigger) {
         return;
      }

      if(event.altKey || event.ctrlKey || event.metaKey) {
         return;
      }

      const items = this.items();
      const row = (<Element> event.target)?.closest?.("[role=menuitem]") as HTMLElement;
      const index = row ? items.indexOf(row) : -1;
      let next: HTMLElement = null;

      switch(event.key) {
      case "ArrowDown":
         next = items[Math.min(items.length - 1, index + 1)];
         break;
      case "ArrowUp":
         next = items[Math.max(0, index - 1)];
         break;
      case "Home":
         next = items[0];
         break;
      case "End":
         next = items[items.length - 1];
         break;
      case " ":
      case "Enter":
         if(row && index >= 0 && (event.key === " " || !row.hasAttribute("enterclick"))) {
            event.preventDefault();
            row.click();
         }

         return;
      case "Tab":
         // focus on the trigger now, so the default action of this Tab moves on from it
         this.trigger?.focus({preventScroll: true});
         this.closeMenu.emit();
         return;
      default:
         return;
      }

      event.preventDefault();
      next?.focus({preventScroll: true});
   }
}
