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
 * Keyboard focus helpers of the slide out (Redmine #84507).
 */

// the controls a Tab press can reach, as in ng-bootstrap's modal focus handling
export const FOCUSABLE =
   "a[href], button:not([disabled]), input:not([disabled]):not([type='hidden']), " +
   "select:not([disabled]), textarea:not([disabled]), [contenteditable='true'], " +
   "[tabindex]:not([tabindex='-1'])";

// input types that take typed text
const NON_TEXT_INPUTS = ["button", "checkbox", "color", "file", "image", "radio", "range",
                         "reset", "submit"];

/**
 * The element that really holds the focus, also when it is inside a shadow root (the embedded
 * viewer), where document.activeElement is only the shadow host.
 */
export function deepActiveElement(): Element {
   let active = document.activeElement;

   while(active?.shadowRoot?.activeElement) {
      active = active.shadowRoot.activeElement;
   }

   return active;
}

/** True for a control the user types into (the caret must not be taken away from it). */
export function isTextEntry(el: Element): boolean {
   if(!el) {
      return false;
   }

   const tag = el.tagName?.toLowerCase();

   if(tag === "textarea" || tag === "select") {
      return true;
   }

   if(tag === "input") {
      return !NON_TEXT_INPUTS.includes((<HTMLInputElement> el).type);
   }

   return (<HTMLElement> el).isContentEditable === true ||
      !!el.closest?.(".CodeMirror, .cm-editor");
}

/**
 * Focus an element and report whether the focus landed (a hidden or disabled element
 * silently refuses it).
 */
export function tryFocus(el: Element): boolean {
   (<HTMLElement> el).focus({ preventScroll: true });
   return deepActiveElement() === el;
}

/**
 * Give the focus back to the element that opened a panel. When that element cannot take it
 * (a toolbar that is hidden again once the panel closes), the nearest focusable element
 * around it gets it.
 */
export function restoreFocus(opener: Element): boolean {
   if(!opener?.isConnected || typeof (<HTMLElement> opener).focus != "function") {
      return false;
   }

   if(tryFocus(opener)) {
      return true;
   }

   let ancestor = opener.parentElement?.closest(FOCUSABLE);

   while(ancestor) {
      if(tryFocus(ancestor)) {
         return true;
      }

      ancestor = ancestor.parentElement?.closest(FOCUSABLE);
   }

   return false;
}
