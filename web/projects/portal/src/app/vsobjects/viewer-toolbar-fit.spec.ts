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

import { fitToolbar, TOOLBAR_COMPACT_CLASSES, toolbarOverflows } from "./viewer-toolbar-fit";

/**
 * jsdom has no layout, so each child's width is computed from the classes on the toolbar: a stand-in
 * for the stylesheet. The toolbar is right-aligned like the real one, so a row that is too wide
 * runs off the left edge.
 */
describe("viewer toolbar fit (#84827)", () => {
   let toolbar: HTMLElement;
   let widths: { full: number, c1: number, c2: number, c3: number, c4: number };

   function rect(left: number, width: number): DOMRect {
      return {left, right: left + width, width, top: 0, bottom: 32, height: 32, x: left, y: 0,
              toJSON: () => ({})} as DOMRect;
   }

   function build(viewport: number, w: { full: number, c1: number, c2: number, c3: number, c4: number }): void {
      widths = w;
      toolbar = document.createElement("div");
      const group = document.createElement("div");
      toolbar.appendChild(group);
      toolbar.getBoundingClientRect = () => rect(0, viewport);
      group.getBoundingClientRect = () => {
         const has = (n: number) => toolbar.classList.contains(TOOLBAR_COMPACT_CLASSES[n]);
         const width = has(3) ? widths.c4 : has(2) ? widths.c3 : has(1) ? widths.c2 : has(0) ? widths.c1 : widths.full;
         // right-aligned, as justify-content: flex-end lays it out
         return rect(viewport - width, width);
      };
   }

   it("applies no step when the labelled toolbar fits", () => {
      build(540, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});

      expect(fitToolbar(toolbar)).toBe(0);
      expect(toolbar.className).toBe("");
   });

   it("drops the labels first when that is enough", () => {
      build(480, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});

      expect(fitToolbar(toolbar)).toBe(1);
      expect(toolbar.classList.contains(TOOLBAR_COMPACT_CLASSES[0])).toBe(true);
      expect(toolbar.classList.contains(TOOLBAR_COMPACT_CLASSES[1])).toBe(false);
   });

   it("goes on to hide Full Screen, then narrow the buttons, only as far as needed", () => {
      build(390, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});
      expect(fitToolbar(toolbar)).toBe(2);

      build(360, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});
      expect(fitToolbar(toolbar)).toBe(3);
   });

   it("closes the gaps as the fourth step when narrowing the buttons is not enough (#84847)", () => {
      build(320, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});

      expect(fitToolbar(toolbar)).toBe(4);
      expect(toolbar.classList.contains(TOOLBAR_COMPACT_CLASSES[3])).toBe(true);
      expect(toolbarOverflows(toolbar)).toBe(false);
   });

   it("stops at the last step even when nothing fits", () => {
      build(200, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});

      expect(fitToolbar(toolbar)).toBe(4);
      expect(toolbarOverflows(toolbar)).toBe(true);
   });

   it("depends on the current width, not on an earlier fit", () => {
      build(390, {full: 540, c1: 418, c2: 386, c3: 350, c4: 300});
      expect(fitToolbar(toolbar)).toBe(2);

      // the window grows: the classes from the narrow state must not stay
      toolbar.getBoundingClientRect = () => rect(0, 600);
      const group = toolbar.firstElementChild as HTMLElement;
      const inner = group.getBoundingClientRect;
      group.getBoundingClientRect = () => {
         const r = inner();
         return rect(600 - r.width, r.width);
      };

      expect(fitToolbar(toolbar)).toBe(0);
      expect(toolbar.className).toBe("");
   });

   it("counts the band's own padding in the modern look: a row that scrolls overflows (#84847)", () => {
      build(600, {full: 100, c1: 100, c2: 100, c3: 100, c4: 100});
      const scroll = (sw: number, cw: number) => {
         Object.defineProperty(toolbar, "scrollWidth", {value: sw, configurable: true});
         Object.defineProperty(toolbar, "clientWidth", {value: cw, configurable: true});
      };
      document.body.classList.add("viz-shell");

      try {
         scroll(442, 438);
         expect(toolbarOverflows(toolbar)).toBe(true);
         // a rounding difference of less than a pixel is not overflow
         scroll(439, 438);
         expect(toolbarOverflows(toolbar)).toBe(false);

         // Classic keeps the child-edge test only
         document.body.classList.remove("viz-shell");
         scroll(442, 438);
         expect(toolbarOverflows(toolbar)).toBe(false);
      }
      finally {
         document.body.classList.remove("viz-shell");
      }
   });

   it("ignores a child that is not drawn", () => {
      build(300, {full: 100, c1: 100, c2: 100, c3: 100, c4: 100});
      const hidden = document.createElement("div");
      hidden.getBoundingClientRect = () => rect(-500, 0);
      toolbar.insertBefore(hidden, toolbar.firstChild);

      expect(toolbarOverflows(toolbar)).toBe(false);
   });
});
