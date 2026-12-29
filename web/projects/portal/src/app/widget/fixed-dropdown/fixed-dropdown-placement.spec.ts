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
 * FixedDropdownDirective and FixedDropdownComponent - dropdownOffset, anchorElement and flip
 * (#84086, criteria G-5, C-16, C-10a, C-10d, C-10c). Every expected value is taken from the issue:
 * a "bottom" popup opens at (anchor.left, anchor.bottom + offset); the new inputs default to off, so
 * the existing "bottom" users keep (anchor.left, anchor.bottom); the popup flips above the anchor,
 * with the same gap, when y + height > restrictBottom and anchorTop - gap - height >= 8; otherwise
 * today's viewport clamp. Focus and scroll-close keep the directive's own element as options.anchor.
 */
import { ChangeDetectorRef, ElementRef, NgZone, Renderer2 } from "@angular/core";
import { Rectangle } from "../../common/data/rectangle";
import { DropdownOptions } from "./dropdown-options";
import { DropdownStackService } from "./dropdown-stack.service";
import { FixedDropdownComponent } from "./fixed-dropdown.component";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";
import { FixedDropdownService } from "./fixed-dropdown.service";

function box(left: number, top: number, width: number, height: number): DOMRect {
   return { x: left, y: top, left, top, right: left + width, bottom: top + height, width, height,
            toJSON: () => ({}) } as DOMRect;
}

function element(rect: DOMRect): HTMLElement {
   const el = document.createElement("div");
   el.getBoundingClientRect = () => rect;
   return el;
}

function directive() {
   const own = element(box(100, 200, 80, 20));
   let opened: DropdownOptions = null;
   const service = {
      open: vi.fn((content: any, options: DropdownOptions) => {
         opened = options;
         return { closed: false, close: vi.fn(), closeEvent: { subscribe: () => ({ unsubscribe: vi.fn() }) } };
      })
   };
   const dir = new FixedDropdownDirective(
      service as unknown as FixedDropdownService, { nativeElement: own } as ElementRef,
      { detectChanges: vi.fn() } as unknown as ChangeDetectorRef,
      { run: (fn: () => void) => fn() } as unknown as NgZone);
   dir.fixedDropdown = {} as any;
   dir.dropdownPlacement = "bottom";
   return { dir, own, options: () => opened };
}

describe("FixedDropdownDirective - offset, anchor element, flip [#84086 G-5, C-16]", () => {
   it("keeps (anchor.left, anchor.bottom) and no flip for a bottom user that sets nothing (C-16)", () => {
      const { dir, options } = directive();
      dir.toggleDropdown(null);

      expect(dir.dropdownOffset).toBe(0);
      expect(dir.anchorElement).toBeNull();
      expect(dir.flip).toBe(false);
      expect(options().position).toEqual({ x: 100, y: 220 });
      expect(options().flip).toBeUndefined();
      expect(options().closeOnAncestorScroll).toBeUndefined();
   });

   it("adds dropdownOffset to the bottom only when it is set (G-5)", () => {
      const { dir, options } = directive();
      dir.dropdownOffset = 4;
      dir.toggleDropdown(null);

      expect(options().position).toEqual({ x: 100, y: 224 });
   });

   it("positions against anchorElement but keeps its own element as options.anchor (C-9, N-12)", () => {
      const { dir, own, options } = directive();
      const wrapper = element(box(40, 300, 288, 30));
      dir.anchorElement = wrapper;
      dir.dropdownOffset = 4;
      dir.closeOnAncestorScroll = true;
      dir.toggleDropdown(null);

      expect(options().position).toEqual({ x: 40, y: 334 });
      expect(options().anchor).toBe(own);
      expect(options().closeOnAncestorScroll).toBe(true);
   });

   it("passes the flip data only when flip is set, measured from the anchor element (C-10a)", () => {
      const { dir, options } = directive();
      dir.anchorElement = element(box(40, 300, 288, 30));
      dir.dropdownOffset = 4;
      dir.flip = true;
      dir.toggleDropdown(null);

      expect(options().flip).toBe(true);
      expect(options().flipAnchorTop).toBe(300);
      expect(options().flipGap).toBe(4);
   });

   it("does not offset or flip a mouse placement", () => {
      const { dir, options } = directive();
      dir.dropdownPlacement = "mouse";
      dir.dropdownOffset = 4;
      dir.flip = true;
      dir.toggleDropdown({ clientX: 7, clientY: 9, detail: 1 } as MouseEvent);

      expect(options().position).toEqual({ x: 7, y: 9 });
      expect(options().flip).toBeUndefined();
   });
});

describe("FixedDropdownComponent - flip [#84086 C-10a, C-10d]", () => {
   const VIEWPORT = 640;
   const original = Object.getOwnPropertyDescriptor(window, "innerHeight");

   beforeEach(() => {
      Object.defineProperty(window, "innerHeight", { value: VIEWPORT, configurable: true });
   });

   afterEach(() => {
      if(original) {
         Object.defineProperty(window, "innerHeight", original);
      }
      else {
         delete (window as any).innerHeight;
      }
   });

   function create(flip: boolean, anchorTop = 400, gap = 4) {
      const comp = new FixedDropdownComponent(
         { nativeElement: document.createElement("div") } as ElementRef,
         { listen: vi.fn(() => vi.fn()) } as unknown as Renderer2, document,
         {} as DropdownStackService);
      comp.flip = flip;
      comp.flipAnchorTop = anchorTop;
      comp.flipGap = gap;
      return comp;
   }

   it("opens above the anchor, 4 px from it, when it overflows below and fits above", () => {
      // field at 400..430, popup 319 high: below 434 + 319 > 640; above 400 - 4 - 319 = 77 >= 8
      const comp = create(true);
      comp.dropdownBounds = new Rectangle(20, 434, 316, 319);

      expect(comp.topPosition).toBe(77);
   });

   it("keeps the clamp when it does not fit above either (needs anchorTop - 4 - height >= 8)", () => {
      const comp = create(true, 300);
      comp.dropdownBounds = new Rectangle(20, 334, 316, 319);

      expect(comp.topPosition).toBe(VIEWPORT - 319);
   });

   it("keeps the clamp when flip is off, as before", () => {
      const comp = create(false);
      comp.dropdownBounds = new Rectangle(20, 434, 316, 319);

      expect(comp.topPosition).toBe(VIEWPORT - 319);
   });

   it("does not move a popup that fits below", () => {
      const comp = create(true, 100);
      comp.dropdownBounds = new Rectangle(20, 134, 316, 319);

      expect(comp.topPosition).toBe(134);
   });

   it("is not decided again for a popup that was already flipped (C-10d)", () => {
      const comp = create(true);
      comp.dropdownBounds = new Rectangle(20, 434, 316, 319);
      comp.dropdownBounds = new Rectangle(20, comp.topPosition, 316, 319);

      expect(comp.topPosition).toBe(77);
   });

   it("ignores the flip while the height is unknown (the first, zero size call)", () => {
      const comp = create(true);
      comp.dropdownBounds = new Rectangle(20, 634, 0, 0);

      expect(comp.topPosition).toBe(634);
   });
});

describe("FixedDropdownComponent - right-edge alignment [#85747 8]", () => {
   function create() {
      return new FixedDropdownComponent(
         { nativeElement: document.createElement("div") } as ElementRef,
         { listen: vi.fn(() => vi.fn()) } as unknown as Renderer2, document,
         {} as DropdownStackService);
   }

   it("[8] places the menu's right edge on the given x once its width is known", () => {
      const comp = create();
      comp.alignRight(800);
      comp.dropdownBounds = new Rectangle(0, 100, 180, 200);

      expect(comp.leftPosition + 180).toBe(800);
   });

   it("[8] leaves the position of a dropdown that did not opt in", () => {
      const comp = create();
      comp.dropdownBounds = new Rectangle(20, 100, 180, 200);

      expect(comp.leftPosition).toBe(20);
   });
});
