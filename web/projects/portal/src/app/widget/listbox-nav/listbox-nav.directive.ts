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
import { AfterViewInit, Directive, ElementRef, HostListener, Input } from "@angular/core";

/**
 * Keyboard access for a plain list of clickable rows (Bug #84144). Put it on the list element
 * (role="listbox") whose rows are role="option" elements that act on click.
 *
 * - One tab stop: the selected row (else the first) has tabindex 0, the others -1.
 * - Up/Down/Home/End move the focus, Enter and Space click the focused row. The focus move does
 *   not select, so a list whose selection is costly (a server round trip) is not hit per key.
 * - When the list sits in a popup (fixed-dropdown) the selected row takes the focus as the popup
 *   opens, so the list can be used without the mouse. Elsewhere the focus is not moved.
 *
 * Rows are read from the DOM on every key, so a list that re-renders needs nothing more.
 */
@Directive({
   selector: "[listboxNav]",
   standalone: true
})
export class ListboxNavDirective implements AfterViewInit {
   // selector of the rows
   @Input() listboxNavOption: string = "[role=option]";
   // move the focus into the list on creation; default: only when inside a popup
   @Input() listboxNavFocusOnInit: boolean = null;

   constructor(private elementRef: ElementRef<HTMLElement>) {
   }

   private get host(): HTMLElement {
      return this.elementRef.nativeElement;
   }

   private get rows(): HTMLElement[] {
      return Array.from(this.host.querySelectorAll<HTMLElement>(this.listboxNavOption));
   }

   ngAfterViewInit(): void {
      const focus = this.listboxNavFocusOnInit ?? this.host.closest("fixed-dropdown") != null;

      // rows may still be rendering (an async list): wait a tick
      setTimeout(() => {
         const target = this.selectedRow() ?? this.rows[0];
         this.setTabStop(target);

         if(focus && target) {
            target.focus();
         }
      });
   }

   @HostListener("keydown", ["$event"])
   onKeydown(event: KeyboardEvent): void {
      const rows = this.rows;
      const current = rows.findIndex(row => row === event.target || row.contains(event.target as Node));

      if(current < 0) {
         return;
      }

      let next = -1;

      switch(event.key) {
      case "ArrowDown":
         next = Math.min(current + 1, rows.length - 1);
         break;
      case "ArrowUp":
         next = Math.max(current - 1, 0);
         break;
      case "Home":
         next = 0;
         break;
      case "End":
         next = rows.length - 1;
         break;
      case "Enter":
      case " ":
         event.preventDefault();
         rows[current].click();
         return;
      default:
         return;
      }

      event.preventDefault();
      this.setTabStop(rows[next]);
      rows[next].focus();
   }

   private selectedRow(): HTMLElement | null {
      return this.rows.find(row => row.getAttribute("aria-selected") === "true") ?? null;
   }

   private setTabStop(target: HTMLElement | null): void {
      this.rows.forEach(row => row.tabIndex = row === target ? 0 : -1);
   }
}
