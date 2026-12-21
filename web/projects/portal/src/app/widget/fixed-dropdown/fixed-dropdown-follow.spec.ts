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
 * FixedDropdownComponent / FixedDropdownDirective - followAnchor. An opted-in pane keeps the place
 * it took next to its anchor element (under it with the gap, or above it when it flipped) when the
 * layout moves the element; the option is off by default. jsdom has no layout, so the boxes are
 * stubbed and the resize observer is a fake whose callbacks the spec fires.
 */
import { ChangeDetectorRef, ElementRef, NgZone, Renderer2 } from "@angular/core";
import { Rectangle } from "../../common/data/rectangle";
import { DropdownOptions } from "./dropdown-options";
import { DropdownStackService } from "./dropdown-stack.service";
import { FixedDropdownComponent } from "./fixed-dropdown.component";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";
import { FixedDropdownService } from "./fixed-dropdown.service";

class FakeResizeObserver {
   static all: FakeResizeObserver[] = [];
   targets: Element[] = [];
   disconnected = false;

   constructor(private callback: () => void) {
      FakeResizeObserver.all.push(this);
   }

   observe(target: Element): void {
      this.targets.push(target);
   }

   unobserve(): void {
   }

   disconnect(): void {
      this.disconnected = true;
   }

   // fires the observers that watch the element, as a size change of it would
   static resize(target: Element): void {
      FakeResizeObserver.all
         .filter(o => !o.disconnected && o.targets.includes(target))
         .forEach(o => o.callback());
   }
}

function box(left: number, top: number, width: number, height: number): DOMRect {
   return { x: left, y: top, left, top, right: left + width, bottom: top + height, width, height,
            toJSON: () => ({}) } as DOMRect;
}

const VIEWPORT = 640;
const originalInnerHeight = Object.getOwnPropertyDescriptor(window, "innerHeight");
let parent: HTMLElement;
let anchorBox: DOMRect;

beforeEach(() => {
   FakeResizeObserver.all = [];
   vi.stubGlobal("ResizeObserver", FakeResizeObserver);
   Object.defineProperty(window, "innerHeight", { value: VIEWPORT, configurable: true });
   parent = document.createElement("div");
   document.body.appendChild(parent);
});

afterEach(() => {
   parent.remove();
   vi.unstubAllGlobals();

   if(originalInnerHeight) {
      Object.defineProperty(window, "innerHeight", originalInnerHeight);
   }
   else {
      delete (window as any).innerHeight;
   }
});

// an anchor inside the page; anchorBox is what it measures
function anchorAt(rect: DOMRect): HTMLElement {
   anchorBox = rect;
   const anchor = document.createElement("div");
   anchor.getBoundingClientRect = () => anchorBox;
   parent.appendChild(anchor);
   return anchor;
}

function create(): { comp: FixedDropdownComponent, host: HTMLElement } {
   const host = document.createElement("div");
   const comp = new FixedDropdownComponent(
      { nativeElement: host } as ElementRef,
      { listen: vi.fn(() => vi.fn()) } as unknown as Renderer2, document,
      {} as DropdownStackService);
   return { comp, host };
}

describe("FixedDropdownComponent - followAnchor", () => {
   it("does nothing unless it opted in", () => {
      const { comp } = create();
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);

      expect(comp.followAnchor).toBeNull();
      comp.startFollowingAnchor();

      expect(FakeResizeObserver.all).toHaveLength(0);
   });

   it("watches the anchor and every element that holds it", () => {
      const { comp } = create();
      const anchor = anchorAt(box(40, 300, 288, 30));
      comp.followAnchor = anchor;
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);
      comp.startFollowingAnchor();

      expect(FakeResizeObserver.all).toHaveLength(1);
      expect(FakeResizeObserver.all[0].targets)
         .toEqual([anchor, parent, document.body, document.documentElement]);
   });

   it("keeps the 4 px gap under the anchor when the layout moves it down, up or sideways", () => {
      const { comp, host } = create();
      comp.followAnchor = anchorAt(box(40, 300, 288, 30));
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);
      comp.startFollowingAnchor();

      anchorBox = box(40, 314, 288, 30);
      FakeResizeObserver.resize(parent);
      expect(comp.topPosition).toBe(348);
      expect(comp.leftPosition).toBe(40);
      expect(host.style.top).toBe("348px");
      expect(host.style.left).toBe("40px");

      anchorBox = box(52, 306, 288, 30);
      FakeResizeObserver.resize(document.body);
      expect(comp.topPosition).toBe(340);
      expect(comp.leftPosition).toBe(52);
      expect(host.style.top).toBe("340px");
      expect(host.style.left).toBe("52px");
   });

   it("keeps a flipped pane 4 px above the anchor", () => {
      const { comp, host } = create();
      comp.flip = true;
      comp.flipAnchorTop = 400;
      comp.flipGap = 4;
      comp.followAnchor = anchorAt(box(20, 400, 288, 30));
      // 434 + 319 > 640 below; above: 400 - 4 - 319 = 77
      comp.dropdownBounds = new Rectangle(20, 434, 316, 319);
      expect(comp.topPosition).toBe(77);
      comp.startFollowingAnchor();

      anchorBox = box(20, 410, 288, 30);
      FakeResizeObserver.resize(parent);

      expect(comp.topPosition).toBe(87);
      expect(comp.topPosition + 319).toBe(410 - 4);
      expect(host.style.top).toBe("87px");
   });

   it("does not move for a resize that leaves the anchor in place", () => {
      const { comp, host } = create();
      comp.followAnchor = anchorAt(box(40, 300, 288, 30));
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);
      comp.startFollowingAnchor();

      FakeResizeObserver.resize(parent);

      expect(comp.topPosition).toBe(334);
      expect(host.style.top).toBe("");
   });

   it("stays put while the anchor is hidden and follows it when it shows again", () => {
      const { comp } = create();
      comp.followAnchor = anchorAt(box(40, 300, 288, 30));
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);
      comp.startFollowingAnchor();

      anchorBox = box(0, 0, 0, 0);
      FakeResizeObserver.resize(parent);
      expect(comp.topPosition).toBe(334);
      expect(comp.leftPosition).toBe(40);

      anchorBox = box(40, 320, 288, 30);
      FakeResizeObserver.resize(parent);
      expect(comp.topPosition).toBe(354);
   });

   it("stops watching when it closes, and a late open does not start again", () => {
      const { comp } = create();
      comp.followAnchor = anchorAt(box(40, 300, 288, 30));
      comp.dropdownBounds = new Rectangle(40, 334, 316, 200);
      comp.startFollowingAnchor();
      const observer = FakeResizeObserver.all[0];

      comp.ngOnDestroy();
      expect(observer.disconnected).toBe(true);

      comp.startFollowingAnchor();
      expect(FakeResizeObserver.all).toEqual([observer]);
   });
});

describe("FixedDropdownDirective - followAnchor", () => {
   function directive() {
      const own = document.createElement("button");
      own.getBoundingClientRect = () => box(100, 200, 80, 20);
      let opened: DropdownOptions = null;
      const service = {
         open: vi.fn((content: any, options: DropdownOptions) => {
            opened = options;
            return { closed: false, close: vi.fn(),
                     closeEvent: { subscribe: () => ({ unsubscribe: vi.fn() }) } };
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

   it("is off by default", () => {
      const { dir, options } = directive();
      dir.toggleDropdown(null);

      expect(dir.followAnchor).toBe(false);
      expect(options().followAnchor).toBeUndefined();
   });

   it("passes the anchor element of a bottom popup that opted in", () => {
      const { dir, options } = directive();
      const wrapper = anchorAt(box(40, 300, 288, 30));
      dir.anchorElement = wrapper;
      dir.followAnchor = true;
      dir.toggleDropdown(null);

      expect(options().followAnchor).toBe(wrapper);
   });

   it("passes its own element when there is no anchor element", () => {
      const { dir, own, options } = directive();
      dir.followAnchor = true;
      dir.toggleDropdown(null);

      expect(options().followAnchor).toBe(own);
   });

   it("does not follow a mouse placement", () => {
      const { dir, options } = directive();
      dir.dropdownPlacement = "mouse";
      dir.followAnchor = true;
      dir.toggleDropdown({ clientX: 7, clientY: 9, detail: 1 } as MouseEvent);

      expect(options().followAnchor).toBeUndefined();
   });
});
