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

/*
 * Fitting the viewer toolbar to a narrow window (#84827).
 *
 * The toolbar is one non-wrapping row, right-aligned, so whatever does not fit is lost off the LEFT
 * edge, where it can be neither seen nor scrolled to. Rather than guess a width, the row is measured:
 * the labelled controls are tried first, and each step below drops something the row can do without
 * until the first and last control are both inside the toolbar. Every step is a class on the toolbar
 * that viewer-app.component.scss styles:
 *
 *   1  the Back to dashboard and Clear filters pills lose their labels (icon only)
 *   2  the Full Screen button is hidden and the Back pill's margins close up
 *   3  the buttons narrow from 32px to 28px
 *   4  (modern look only: the rules are in _themeable.scss, #84847) the 4px gaps between the buttons and the band padding close up
 *
 * Back keeps its aria-label and title at every step, and stays in the tab order.
 */
export const TOOLBAR_COMPACT_CLASSES = [
   "viewer-toolbar-compact-1", "viewer-toolbar-compact-2", "viewer-toolbar-compact-3",
   "viewer-toolbar-compact-4"
];

/** Tolerance for sub-pixel layout, in px. */
const EDGE_TOLERANCE = 0.5;

/** Tolerance for the scrollWidth test, in px: scrollWidth and clientWidth are integers. */
const SCROLL_TOLERANCE = 1;

/**
 * Whether the toolbar scrolls, or its first or last drawn child lies outside it. A child with no width
 * (display: none) is not drawn and is skipped.
 */
export function toolbarOverflows(toolbar: HTMLElement): boolean {
   const box = toolbar.getBoundingClientRect();
   let first: DOMRect = null;
   let last: DOMRect = null;

   for(let i = 0; i < toolbar.children.length; i++) {
      const rect = toolbar.children[i].getBoundingClientRect();

      if(rect.width > 0) {
         first = first || rect;
         last = rect;
      }
   }

   // the band's own padding is not a child edge, but it is part of scrollWidth: a row that fits
   // between the first and last child can still be scrollable (#84847). jsdom has no layout and
   // reports 0 for both.
   // (both are rounded to whole pixels, so 1px is the smallest difference that is real). Modern look
   // only: Classic keeps the child-edge test it always had.
   const scrolls = !!toolbar.ownerDocument?.body?.classList.contains("viz-shell") &&
      toolbar.scrollWidth > toolbar.clientWidth + SCROLL_TOLERANCE;

   return scrolls || (!!first && (first.left < box.left - EDGE_TOLERANCE || last.right > box.right + EDGE_TOLERANCE));
}

/**
 * Applies the fewest compacting steps that make the toolbar fit, measuring after each. The classes are
 * cleared and re-applied in one synchronous pass, so nothing is painted in between and the result
 * depends only on the current widths, never on an earlier state.
 *
 * @return the step applied, 0 when the toolbar already fits.
 */
export function fitToolbar(toolbar: HTMLElement): number {
   toolbar.classList.remove(...TOOLBAR_COMPACT_CLASSES);
   let level = 0;

   while(level < TOOLBAR_COMPACT_CLASSES.length && toolbarOverflows(toolbar)) {
      // each step keeps the earlier ones, so the classes are cumulative
      toolbar.classList.add(TOOLBAR_COMPACT_CLASSES[level++]);
   }

   return level;
}
