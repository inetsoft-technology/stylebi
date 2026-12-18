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

/**
 * Modern look only (#84551): one Tab stop per kind of control in a table.
 *
 * A table can hold hundreds of hyperlinked cells and, for a crosstab, a sort capsule and a drill
 * chip on every header. Making each a Tab stop would bury the controls after the table. Instead
 * the controls of one kind form a roving group: exactly one member is tabindex 0 (the last one
 * focused, else the first), the others are -1 and are reached with the arrow keys, Home and End
 * in DOM order. A group is marked with data-roving="link|drill|sort". There is no cell grid and
 * no selection here, only the move between controls of one kind.
 */
export const ROVING_ATTR = "data-roving";

function members(container: HTMLElement, group: string): HTMLElement[] {
   return Array.from(container.querySelectorAll<HTMLElement>(`[${ROVING_ATTR}="${group}"]`));
}

/** Keeps exactly one tab stop per group present: new or re-created members start at -1. */
export function syncRovingStops(container: HTMLElement): void {
   if(!container) {
      return;
   }

   const all = Array.from(container.querySelectorAll<HTMLElement>(`[${ROVING_ATTR}]`));

   if(all.length === 0) {
      return;
   }

   const stopped = new Set<string>();

   for(const el of all) {
      const group = el.getAttribute(ROVING_ATTR);

      if(el.getAttribute("tabindex") === "0") {
         if(stopped.has(group)) {
            el.setAttribute("tabindex", "-1");
         }
         else {
            stopped.add(group);
         }
      }
   }

   for(const el of all) {
      const group = el.getAttribute(ROVING_ATTR);

      if(!stopped.has(group)) {
         el.setAttribute("tabindex", "0");
         stopped.add(group);
      }
   }
}

/** The focused member becomes its group's tab stop, so Shift+Tab and Tab return to it. */
export function rovingFocusIn(container: HTMLElement, target: EventTarget): void {
   const el = (target as HTMLElement)?.closest?.(`[${ROVING_ATTR}]`) as HTMLElement;

   if(!el || !container.contains(el)) {
      return;
   }

   const group = el.getAttribute(ROVING_ATTR);

   for(const other of members(container, group)) {
      other.setAttribute("tabindex", other === el ? "0" : "-1");
   }
}

/**
 * Arrow keys, Home and End move focus inside the group of the focused control. Returns true when
 * the key was used (the caller keeps the page from scrolling).
 */
export function rovingKeydown(container: HTMLElement, event: KeyboardEvent): boolean {
   if(event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) {
      return false;
   }

   const el = event.target as HTMLElement;

   // only the control itself, not something nested in it (a drill chip inside a link cell)
   if(!el?.hasAttribute?.(ROVING_ATTR) || !container.contains(el)) {
      return false;
   }

   const list = members(container, el.getAttribute(ROVING_ATTR));
   const index = list.indexOf(el);
   let next = -1;

   switch(event.key) {
   case "ArrowDown":
   case "ArrowRight":
      next = Math.min(list.length - 1, index + 1);
      break;
   case "ArrowUp":
   case "ArrowLeft":
      next = Math.max(0, index - 1);
      break;
   case "Home":
      next = 0;
      break;
   case "End":
      next = list.length - 1;
      break;
   default:
      return false;
   }

   event.preventDefault();

   if(next >= 0 && next !== index) {
      list[next].focus();
   }

   return true;
}
