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
   AfterViewInit, Directive, ElementRef, HostListener, Input, OnDestroy
} from "@angular/core";

const DEFAULT_ROWS = "tbody > tr";
const CONTROLS = "input, select, textarea, button, a[href]";
const PARKED = "data-selectable-row-parked";

/**
 * Keyboard access for a table or list whose rows are selected by clicking (Bug #86447). Put it on
 * the table (role="grid") or list (role="listbox"); the template binds aria-selected on each row,
 * and the row's own mouse handler stays the only selection logic.
 *
 * - One tab stop: the focused row, else the first selected row, else the first row.
 * - Up/Down/Home/End move the focus without selecting.
 * - Space selects, by sending the row the mouse event it already handles with the same Ctrl, Shift
 *   and Meta keys. Enter does the same for an unselected row; on a selected row it is left alone,
 *   so it still submits the enclosing dialog.
 * - Only the tab stop row's inputs are tabbable, so tabbing out of the table does not walk through,
 *   and select, every later row. Focusing an input from the keyboard selects its row, and Up/Down
 *   in a text input go to the same input of the next row.
 */
@Directive({
   selector: "[selectableRows]",
   standalone: true
})
export class SelectableRowsDirective implements AfterViewInit, OnDestroy {
   // selector of the rows (or cells) that are selected; default "tbody > tr"
   @Input() selectableRows: string = "";
   // the event the row's mouse handler listens to
   @Input() selectableRowsEvent: "click" | "mousedown" = "click";

   private observer: MutationObserver;
   // set while a mouse button is down, so that focus from a click is left to the click handler
   private pointerDown = false;
   private readonly releasePointer = () => this.pointerDown = false;

   constructor(private elementRef: ElementRef<HTMLElement>) {
   }

   private get host(): HTMLElement {
      return this.elementRef.nativeElement;
   }

   private get rows(): HTMLElement[] {
      return Array.from(this.host.querySelectorAll<HTMLElement>(this.selectableRows || DEFAULT_ROWS));
   }

   ngAfterViewInit(): void {
      document.addEventListener("mouseup", this.releasePointer, true);
      this.observer = new MutationObserver(() => this.sync(document.activeElement));
      this.observer.observe(this.host, {
         childList: true, subtree: true, attributes: true, attributeFilter: ["aria-selected"]
      });
      this.sync(document.activeElement);
   }

   ngOnDestroy(): void {
      document.removeEventListener("mouseup", this.releasePointer, true);
      this.observer?.disconnect();
   }

   @HostListener("mousedown")
   onMousedown(): void {
      this.pointerDown = true;
   }

   @HostListener("focusin", ["$event"])
   onFocusin(event: FocusEvent): void {
      const target = event.target as HTMLElement;
      const row = this.rows.find(r => r.contains(target));

      if(row && row !== target && target.matches(CONTROLS) && !this.pointerDown &&
         !this.isSelected(row))
      {
         this.activate(row);
      }

      this.sync(target);
   }

   @HostListener("focusout", ["$event"])
   onFocusout(event: FocusEvent): void {
      if(!this.host.contains(event.relatedTarget as Node)) {
         this.sync(event.relatedTarget as Element);
      }
   }

   @HostListener("keydown", ["$event"])
   onKeydown(event: KeyboardEvent): void {
      this.pointerDown = false;
      const rows = this.rows;
      const target = event.target as HTMLElement;
      const current = rows.findIndex(row => row.contains(target));

      if(current < 0 || event.altKey) {
         return;
      }

      if(rows[current] !== target) {
         this.moveControl(event, rows, current);
         return;
      }

      if(event.key === " " || event.key === "Enter" && !this.isSelected(target)) {
         this.consume(event);
         this.activate(target, event);
         return;
      }

      let next: number;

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
      default:
         return;
      }

      this.consume(event);
      rows[next].tabIndex = 0;
      rows[next].focus();
   }

   // Up/Down in a text input: the same input of the row above or below
   private moveControl(event: KeyboardEvent, rows: HTMLElement[], current: number): void {
      const offset = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0;
      const target = event.target as HTMLElement;

      if(!offset || event.ctrlKey || event.metaKey || event.shiftKey ||
         !(target instanceof HTMLInputElement) || target.type !== "text")
      {
         return;
      }

      const column = Array.from(rows[current].querySelectorAll<HTMLElement>(CONTROLS)).indexOf(target);
      const control = rows[current + offset]?.querySelectorAll<HTMLElement>(CONTROLS)[column];

      if(control) {
         this.consume(event);
         control.focus();
      }
   }

   // the key is handled here; keep it from the dialog's Enter handling and other listeners
   private consume(event: KeyboardEvent): void {
      event.preventDefault();
      event.stopPropagation();
   }

   private activate(row: HTMLElement, keys?: KeyboardEvent): void {
      row.dispatchEvent(new MouseEvent(this.selectableRowsEvent, {
         bubbles: true,
         cancelable: true,
         ctrlKey: !!keys?.ctrlKey,
         shiftKey: !!keys?.shiftKey,
         metaKey: !!keys?.metaKey
      }));
   }

   private isSelected(row: HTMLElement): boolean {
      return row.getAttribute("aria-selected") === "true";
   }

   // set the tab stop for the focus being on (or moving to) the given element
   private sync(focused: Element): void {
      const rows = this.rows;
      const stop = rows.find(row => row.contains(focused)) ??
         rows.find(row => this.isSelected(row)) ?? rows[0];

      for(const row of rows) {
         const tabIndex = row === stop ? "0" : "-1";

         if(row.getAttribute("tabindex") !== tabIndex) {
            row.setAttribute("tabindex", tabIndex);
            row.setAttribute("data-selectable-row", "");
         }

         row.querySelectorAll<HTMLElement>(CONTROLS).forEach(control => {
            if(row !== stop && !control.hasAttribute("tabindex")) {
               control.setAttribute("tabindex", "-1");
               control.setAttribute(PARKED, "");
            }
            else if(row === stop && control.hasAttribute(PARKED)) {
               control.removeAttribute("tabindex");
               control.removeAttribute(PARKED);
            }
         });
      }
   }
}
