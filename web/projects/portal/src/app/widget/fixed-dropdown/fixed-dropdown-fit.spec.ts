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
 * FixedDropdownComponent - fitViewport and closeOnAncestorScroll (#83368)
 *
 * Direct instantiation, no Angular rendering: the host element's measurements are stubbed. Every
 * expected value is taken from the issue (B5, B6) and criteria rows 11 to 17 and 26: m = 8 px
 * margin, newTop = max(8, V - 8 - H) never below the original top, cap = V - top - 8.
 */
import { ElementRef, Renderer2 } from "@angular/core";
import { DropdownStackService } from "./dropdown-stack.service";
import { FIXED_DROPDOWN_REFIT_EVENT, FixedDropdownComponent } from "./fixed-dropdown.component";
import { Rectangle } from "../../common/data/rectangle";

const VIEWPORT = 700;
const CAP_VAR = "--inet-dropdown-max-height";

let resizeCallbacks: Array<() => void> = [];
let disconnected = 0;
const originalInnerHeight = Object.getOwnPropertyDescriptor(window, "innerHeight");

class FakeResizeObserver {
   constructor(cb: () => void) {
      resizeCallbacks.push(cb);
   }

   observe(): void {
   }

   disconnect(): void {
      disconnected++;
   }
}

function create(height: number) {
   const element = document.createElement("div");
   let naturalHeight = height;
   // the cap, when present, limits what the host measures, as max-height does on the pane
   element.getBoundingClientRect = () => {
      const cap = parseFloat(element.style.getPropertyValue(CAP_VAR));
      const h = isNaN(cap) ? naturalHeight : Math.min(naturalHeight, cap);
      return { x: 0, y: 0, left: 0, top: 0, right: 100, bottom: h, width: 100, height: h,
               toJSON: () => ({}) } as DOMRect;
   };
   const renderer = { listen: vi.fn(() => vi.fn()) };
   const dropdownService = { isCurrent: vi.fn(() => true) };
   const comp = new FixedDropdownComponent(
      { nativeElement: element } as ElementRef,
      renderer as unknown as Renderer2,
      document,
      dropdownService as unknown as DropdownStackService,
   );
   return { comp, element, setHeight: (h: number) => naturalHeight = h };
}

function openAt(comp: FixedDropdownComponent, top: number) {
   comp.dropdownBounds = new Rectangle(20, top, 0, 0);
}

beforeEach(() => {
   resizeCallbacks = [];
   disconnected = 0;
   Object.defineProperty(window, "innerHeight", { value: VIEWPORT, configurable: true });
   vi.stubGlobal("ResizeObserver", FakeResizeObserver);
});

afterEach(() => {
   vi.unstubAllGlobals();

   if(originalInnerHeight) {
      Object.defineProperty(window, "innerHeight", originalInnerHeight);
   }
   else {
      delete (window as any).innerHeight;
   }
});

describe("FixedDropdownComponent - fitViewport [#83368 criteria 11 to 17]", () => {
   it("should do nothing unless it opted in (default false, criterion S3)", () => {
      const { comp, element } = create(900);
      openAt(comp, 100);

      expect(comp.fitViewport).toBe(false);
      comp.reposition(true);

      expect(comp.topPosition).toBe(100);
      expect(element.style.getPropertyValue(CAP_VAR)).toBe("");
      expect(resizeCallbacks).toHaveLength(0);
   });

   it("should not move the pane when it fits, on a user expand either (11a)", () => {
      const { comp } = create(300);
      comp.fitViewport = true;
      openAt(comp, 100);

      comp.reposition(true);

      expect(comp.topPosition).toBe(100);
   });

   it("should shift the pane up by the overflow only on a user expand (13a)", () => {
      const { comp, setHeight } = create(300);
      comp.fitViewport = true;
      openAt(comp, 450);
      comp.reposition(false);
      expect(comp.topPosition).toBe(450);

      setHeight(374.5);
      comp.reposition(true);

      // V - 8 - H = 700 - 8 - 374.5 = 317.5: the pane moves up by 450 - 317.5 = 132.5
      expect(comp.topPosition).toBe(317.5);
   });

   it("should not shift without a user expand (the first measure, a late growth)", () => {
      const { comp } = create(374.5);
      comp.fitViewport = true;
      openAt(comp, 450);

      comp.reposition(false);

      expect(comp.topPosition).toBe(450);
   });

   it("should never shift the pane above 8 px, nor down (13a)", () => {
      const { comp } = create(900);
      comp.fitViewport = true;
      openAt(comp, 300);

      comp.reposition(true);

      // taller than the viewport: the top stops at the margin, the cap is what is left
      expect(comp.topPosition).toBe(8);
      const lower = create(300);
      lower.comp.fitViewport = true;
      openAt(lower.comp, 20);
      lower.comp.reposition(true);
      expect(lower.comp.topPosition).toBe(20);
   });

   it("should cap the height to V - top - 8 when it does not fit, and not otherwise (15e, 17)", () => {
      const { comp, element, setHeight } = create(900);
      comp.fitViewport = true;
      openAt(comp, 100);

      comp.reposition(false);
      expect(element.style.getPropertyValue(CAP_VAR)).toBe(`${VIEWPORT - 100 - 8}px`);

      // exactly at the cap: no cap, so no scrollbar and no shadow
      setHeight(VIEWPORT - 100 - 8);
      comp.reposition(false);
      expect(element.style.getPropertyValue(CAP_VAR)).toBe("");
   });

   it("should keep a capped pane at 240 px or more by shifting it up (B6 defensive minimum)", () => {
      const { comp } = create(900);
      comp.fitViewport = true;
      openAt(comp, 600);

      comp.reposition(false);

      // V - 8 - 240 = 452; the room below the top is 240 then
      expect(comp.topPosition).toBe(452);
   });

   it("should recompute the cap, never the top, when the pane grows later (14)", () => {
      const { comp, element, setHeight } = create(200);
      comp.fitViewport = true;
      openAt(comp, 450);
      comp.reposition(false);
      expect(resizeCallbacks).toHaveLength(1);
      expect(element.style.getPropertyValue(CAP_VAR)).toBe("");

      setHeight(500);
      resizeCallbacks[0]();

      expect(comp.topPosition).toBe(450);
      expect(element.style.getPropertyValue(CAP_VAR)).toBe(`${VIEWPORT - 450 - 8}px`);
   });

   it("should re-fit on the refit event the pane content sends after a user expand", () => {
      const { comp, element, setHeight } = create(300);
      comp.fitViewport = true;
      comp.ngOnInit();
      openAt(comp, 450);
      setHeight(374.5);

      element.dispatchEvent(new CustomEvent(FIXED_DROPDOWN_REFIT_EVENT, { bubbles: true }));

      expect(comp.topPosition).toBe(317.5);
      comp.ngOnDestroy();
   });

   it("should ignore the refit event and make no observer without fitViewport", () => {
      const { comp, element } = create(900);
      comp.ngOnInit();
      openAt(comp, 450);

      element.dispatchEvent(new CustomEvent(FIXED_DROPDOWN_REFIT_EVENT, { bubbles: true }));

      expect(comp.topPosition).toBe(450);
      expect(resizeCallbacks).toHaveLength(0);
      comp.ngOnDestroy();
   });

   it("should disconnect its observer when destroyed (no leak)", () => {
      const { comp } = create(300);
      comp.fitViewport = true;
      openAt(comp, 100);
      comp.reposition(false);

      comp.ngOnDestroy();

      expect(disconnected).toBe(1);
   });
});

describe("FixedDropdownComponent - closeOnAncestorScroll [#83368 criterion 26]", () => {
   let addSpy: ReturnType<typeof vi.spyOn>;
   let removeSpy: ReturnType<typeof vi.spyOn>;
   let nodes: HTMLElement[];

   function open() {
      vi.useFakeTimers();
      const { comp, element } = create(100);
      const body = document.createElement("div");
      const anchor = document.createElement("button");
      const unrelated = document.createElement("div");
      body.appendChild(anchor);
      document.body.append(body, unrelated, element);
      nodes.push(body, unrelated, element);
      comp.closeOnAncestorScroll = true;
      comp.anchor = anchor;
      const closed = vi.fn();
      comp.onClose.subscribe(closed);
      const focus = vi.spyOn(anchor, "focus");
      comp.ngOnInit();
      vi.runAllTimers();
      return { comp, element, body, anchor, unrelated, closed, focus };
   }

   beforeEach(() => {
      nodes = [];
      addSpy = vi.spyOn(document, "addEventListener");
      removeSpy = vi.spyOn(document, "removeEventListener");
   });

   afterEach(() => {
      vi.useRealTimers();
      addSpy.mockRestore();
      removeSpy.mockRestore();
      nodes.forEach(n => n.remove());
   });

   function scroll(target: EventTarget) {
      target.dispatchEvent(new Event("scroll", { bubbles: false }));
   }

   function scrollListeners(spy: ReturnType<typeof vi.spyOn>): number {
      return spy.mock.calls.filter(c => c[0] === "scroll" && c[2] === true).length;
   }

   it("should close and focus the anchor when an element that holds the anchor scrolls (26a)", () => {
      const { body, closed, focus, comp } = open();

      scroll(body);

      expect(closed).toHaveBeenCalledTimes(1);
      expect(focus).toHaveBeenCalled();
      comp.ngOnDestroy();
   });

   it("should stay open when the menu scrolls inside itself (26b)", () => {
      const { element, closed, comp } = open();
      const list = document.createElement("div");
      element.appendChild(list);

      scroll(list);
      scroll(element);

      expect(closed).not.toHaveBeenCalled();
      comp.ngOnDestroy();
   });

   it("should stay open when an unrelated element scrolls (26c)", () => {
      const { unrelated, closed, comp } = open();

      scroll(unrelated);

      expect(closed).not.toHaveBeenCalled();
      comp.ngOnDestroy();
   });

   it("should add the capturing scroll listener once and remove it on destroy (26f)", () => {
      const { comp } = open();
      expect(scrollListeners(addSpy)).toBe(1);
      expect(scrollListeners(removeSpy)).toBe(0);

      comp.ngOnDestroy();

      expect(scrollListeners(removeSpy)).toBe(1);
   });

   it("should add no scroll listener unless it opted in (default false, S3)", () => {
      vi.useFakeTimers();
      const { comp } = create(100);
      comp.ngOnInit();
      vi.runAllTimers();

      expect(comp.closeOnAncestorScroll).toBe(false);
      expect(scrollListeners(addSpy)).toBe(0);
      comp.ngOnDestroy();
   });
});

describe("FixedDropdownComponent - Esc with a select list open [#83368 criterion 25]", () => {
   let nodes: HTMLElement[];

   // a dropdown whose document keyup.esc handler is captured; `stack` is what the stack service
   // reports as the top dropdown
   function make(stack: { top: FixedDropdownComponent }) {
      vi.useFakeTimers();
      const element = document.createElement("div");
      const handlers: Array<(e: KeyboardEvent) => void> = [];
      const renderer = {
         listen: vi.fn((target: string, event: string, cb: (e: KeyboardEvent) => void) => {
            if(target === "document" && event === "keyup.esc") {
               handlers.push(cb);
            }

            return vi.fn();
         })
      };
      const dropdownService = { isCurrent: (d: any) => stack.top === d, current: () => stack.top };
      const comp = new FixedDropdownComponent(
         { nativeElement: element } as ElementRef, renderer as unknown as Renderer2, document,
         dropdownService as unknown as DropdownStackService);
      const closed = vi.fn();
      comp.onClose.subscribe(closed);
      comp.ngOnInit();
      vi.runAllTimers();
      return { comp, closed, esc: () => handlers.forEach(h => h(new KeyboardEvent("keyup", { key: "Escape" }))) };
   }

   // the pane is opened first, so its handler is registered first and runs first
   function paneAndList() {
      const stack = { top: null as FixedDropdownComponent };
      const pane = make(stack);
      const list = make(stack);
      const anchor = document.createElement("button");
      document.body.appendChild(anchor);
      nodes.push(anchor);
      list.comp.closeOnAncestorScroll = true;
      list.comp.anchor = anchor;
      const focus = vi.spyOn(anchor, "focus");
      stack.top = list.comp;
      return { stack, pane, list, focus };
   }

   beforeEach(() => {
      nodes = [];
      document.body.classList.add("viz-shell");
   });

   afterEach(() => {
      vi.useRealTimers();
      document.body.classList.remove("viz-shell");
      nodes.forEach(n => n.remove());
   });

   it("should close only the list, not the pane under it, and focus the trigger (25a, 25b)", () => {
      const { pane, list, focus } = paneAndList();

      pane.esc();
      list.esc();

      expect(pane.closed).not.toHaveBeenCalled();
      expect(list.closed).toHaveBeenCalledTimes(1);
      expect(focus).toHaveBeenCalled();
   });

   it("should close the pane on the next Esc, once the list is gone (25c)", () => {
      const { stack, pane, list } = paneAndList();
      pane.esc();
      list.esc();
      stack.top = pane.comp;

      pane.esc();

      expect(pane.closed).toHaveBeenCalledTimes(1);
   });

   // Bug #84144: the main look closes only the list too (it closed both before)
   it("should close only the list on the main look (25e)", () => {
      document.body.classList.remove("viz-shell");
      const { pane, list, focus } = paneAndList();

      pane.esc();
      list.esc();

      expect(pane.closed).not.toHaveBeenCalled();
      expect(list.closed).toHaveBeenCalledTimes(1);
      expect(focus).toHaveBeenCalledTimes(1);
   });

   it("should close a pane with no list above it (Esc in a stepper or on a checkbox, 25d)", () => {
      const stack = { top: null as FixedDropdownComponent };
      const pane = make(stack);
      stack.top = pane.comp;

      pane.esc();

      expect(pane.closed).toHaveBeenCalledTimes(1);
   });
});
