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
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { TooltipDirective } from "./tooltip.directive";
import { TooltipService } from "./tooltip.service";
import { TailAnchor } from "./tooltip-tail-placement";

@Component({
   standalone: true,
   imports: [TooltipDirective],
   template: `<div [wTooltip]="'hover text'" [showTail]="showTail" [tailAxis]="'vertical'"
                   [tailAnchor]="anchor" [tooltipModern]="modern" [followCursor]="true"
                   [waitTime]="0"></div>`
})
class HostComponent {
   showTail = true;
   modern: boolean | null = null;
   mark: TailAnchor | null = { x: 510, y: 410 };
   anchor = () => this.mark;
}

function rect(left: number, top: number, width: number, height: number): DOMRect {
   return {
      left, top, width, height, right: left + width, bottom: top + height,
      x: left, y: top, toJSON: () => ({})
   } as DOMRect;
}

describe("TooltipDirective tail placement", () => {
   let fixture: ComponentFixture<HostComponent>;
   let host: HTMLElement;

   beforeEach(async() => {
      // jsdom has no layout; place the container at 1000x600 and the tooltip host at 206x106.
      vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function(this: Element) {
         return this.tagName.toLowerCase() === "w-tooltip" ? rect(0, 0, 206, 106) : rect(0, 0, 1000, 600);
      });

      await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
      fixture = TestBed.createComponent(HostComponent);
      fixture.detectChanges();
      host = fixture.nativeElement.querySelector("div");
   });

   afterEach(() => {
      document.querySelectorAll("w-tooltip").forEach(e => e.remove());
      vi.restoreAllMocks();
   });

   function hover(clientX: number, clientY: number): HTMLElement {
      host.dispatchEvent(new MouseEvent("mouseenter"));
      host.dispatchEvent(new MouseEvent("mousemove", { clientX, clientY }));
      return document.querySelector("w-tooltip");
   }

   it("places the tooltip from the mark's middle, not the cursor", () => {
      // Cursor is at (120, 120) but the mark's middle is (510, 410); the box goes above it.
      const tip = hover(120, 120);
      expect(tip.style.top).toBe("295px");
      expect(tip.style.left).toBe("407px");
   });

   it("renders a tail on the edge facing the anchor", () => {
      expect(hover(120, 120).querySelector(".tooltip-chrome__outline")).not.toBeNull();
   });

   // A 40px mark: the box clears its top edge rather than covering its upper half, and the tip
   // reaches 1px into it.
   it("points the tail at the edge of the mark facing the box", () => {
      fixture.componentInstance.mark = { x: 510, y: 410, top: 390, bottom: 430 };
      const tip = hover(120, 120);
      expect(tip.style.top).toBe("276px");
      expect(tip.style.left).toBe("407px");
   });

   it("does not reposition while the mark is unchanged", () => {
      const tip = hover(120, 120);
      const top = tip.style.top;
      host.dispatchEvent(new MouseEvent("mousemove", { clientX: 300, clientY: 300 }));
      expect(tip.style.top).toBe(top);
   });

   it("repositions when the mark changes", () => {
      const tip = hover(120, 120);
      const top = tip.style.top;
      fixture.componentInstance.mark = { x: 510, y: 50 };
      host.dispatchEvent(new MouseEvent("mousemove", { clientX: 121, clientY: 121 }));
      expect(tip.style.top).not.toBe(top);
   });

   // A wide donut wedge's middle is its polar mid-point, supplied by the renderer. It sits on
   // the wedge, unlike the bounding-box centre, which lands in the hole.
   it("places the tooltip at a wedge's polar mid-point", () => {
      fixture.componentInstance.mark = { x: 280, y: 430 };
      const tip = hover(300, 400);
      expect(tip.style.top).toBe("315px");
      expect(tip.style.left).toBe("177px");
   });

   // With snap-to-nearest on a stacked bar the highlight spans the column, but the tip
   // describes one segment, so the anchor is that segment's middle rather than the column's.
   it("places the tooltip at a stacked segment's middle", () => {
      fixture.componentInstance.mark = { x: 219, y: 200 };
      const tip = hover(195, 173);
      expect(tip.style.top).toBe("85px");
      expect(tip.style.left).toBe("116px");
   });

   it("falls back to cursor placement with no tail when there is no anchor", () => {
      fixture.componentInstance.mark = null;
      const tip = hover(120, 120);
      expect(tip.style.left).toBe("135px");
      expect(tip.style.top).toBe("135px");
      expect(tip.querySelector(".tooltip-chrome")).toBeNull();
   });

   it("uses cursor placement unchanged when showTail is off", () => {
      fixture.componentInstance.showTail = false;
      fixture.detectChanges();
      const tip = hover(120, 120);
      expect(tip.style.left).toBe("135px");
      expect(tip.style.top).toBe("135px");
      expect(tip.querySelector(".tooltip-chrome")).toBeNull();
   });

   it("draws a classic chart's tail with the classic radius in a gate-on org", () => {
      document.body.classList.add("viz-shell");

      try {
         fixture.componentInstance.modern = false;
         fixture.detectChanges();
         const tip = hover(120, 120);
         expect(tip.querySelector(".tooltip-chrome__outline").getAttribute("d"))
            .toContain("Q12,12 20,12");
         expect(tip.querySelector(".widget__tooltip--classic")).not.toBeNull();
      }
      finally {
         document.body.classList.remove("viz-shell");
      }
   });

   it("draws a modern chart's tail with the modern radius in a gate-off org", () => {
      fixture.componentInstance.modern = true;
      fixture.detectChanges();
      const tip = hover(120, 120);
      expect(tip.querySelector(".tooltip-chrome__outline").getAttribute("d"))
         .toContain("Q12,12 18,12");
      expect(tip.querySelector(".widget__tooltip--modern")).not.toBeNull();
   });

   it("marks neither look when the caller has no chart", () => {
      const tip = hover(120, 120);
      expect(tip.querySelector(".widget__tooltip--modern")).toBeNull();
      expect(tip.querySelector(".widget__tooltip--classic")).toBeNull();
   });
});

/**
 * A tooltip's palette follows the assembly it describes, not the shell.
 *
 * The two disagree by design: an assembly's dark state comes from its seed mark, while the body's
 * viz-shell-dark comes from the live org property. Keying the tooltip off the body drew a light
 * tooltip on a dark chart whenever the org was light, and a dark tooltip on a light chart whenever
 * the org was dark -- both reported from a real dashboard. The tooltip is reparented to the body, so
 * it has no assembly ancestor to inherit from and the directive has to resolve this at show time.
 */
@Component({
   standalone: true,
   imports: [TooltipDirective],
   template: `<div class="wrapper" [class.viz-modern]="modern" [class.viz-dark]="dark">
                <div class="inner" [wTooltip]="'hover text'" [followCursor]="true" [waitTime]="0"></div>
              </div>`
})
class ScopedHostComponent {
   modern = true;
   dark = false;
}

describe("TooltipDirective dark resolution", () => {
   let fixture: ComponentFixture<ScopedHostComponent>;

   beforeEach(async() => {
      await TestBed.configureTestingModule({ imports: [ScopedHostComponent] }).compileComponents();
      fixture = TestBed.createComponent(ScopedHostComponent);
      fixture.detectChanges();
   });

   afterEach(() => {
      document.querySelectorAll("w-tooltip").forEach(e => e.remove());
      document.body.classList.remove("viz-shell-dark");
   });

   function hover(): HTMLElement {
      const inner: HTMLElement = fixture.nativeElement.querySelector(".inner");
      inner.dispatchEvent(new MouseEvent("mouseenter"));
      inner.dispatchEvent(new MouseEvent("mousemove", { clientX: 10, clientY: 10 }));
      return document.querySelector("w-tooltip");
   }

   function isDark(tip: HTMLElement): boolean {
      return !!tip.querySelector(".widget__tooltip--dark");
    }

   it("is dark inside a dark-marked assembly", () => {
      fixture.componentInstance.dark = true;
      fixture.detectChanges();
      expect(isDark(hover())).toBe(true);
   });

   it("is light inside a light-marked assembly, even with a dark shell", () => {
      document.body.classList.add("viz-shell-dark");
      fixture.componentInstance.dark = false;
      fixture.detectChanges();
      // the reported second defect: the org was dark, the chart was light, the tooltip went dark
      expect(isDark(hover())).toBe(false);
   });

   it("is dark inside a dark-marked assembly even with no dark shell", () => {
      fixture.componentInstance.dark = true;
      fixture.detectChanges();
      // the reported first defect: the org was light, the chart was dark, the tooltip stayed light
      expect(document.body.classList.contains("viz-shell-dark")).toBe(false);
      expect(isDark(hover())).toBe(true);
   });

   // Deliberately NOT a shell fallback. viz-shell-dark redefines only the --inet-viz-* state tokens
   // and paints no surface, so the shell's own surfaces -- repository and asset trees, query panes,
   // the worksheet detail pane -- stay light in a dark org. A tooltip over one of them must stay
   // light too, or the mismatch just moves somewhere else.
   it("stays light outside any assembly, even when the shell is dark", () => {
      document.body.classList.add("viz-shell-dark");
      fixture.componentInstance.modern = false;
      fixture.componentInstance.dark = false;
      fixture.detectChanges();
      expect(isDark(hover())).toBe(false);
   });

   // An unmarked (legacy) assembly carries neither class and renders light, so its tooltip is light
   // even in a dark org. This is the direction a shell fallback used to get wrong.
   it("stays light on an unmarked assembly in a dark org", () => {
      document.body.classList.add("viz-shell-dark");
      fixture.componentInstance.modern = false;
      fixture.detectChanges();
      expect(isDark(hover())).toBe(false);
   });

   it("is light when neither the assembly nor the shell is dark", () => {
      fixture.componentInstance.modern = false;
      fixture.detectChanges();
      expect(isDark(hover())).toBe(false);
   });
});

@Component({
   standalone: true,
   imports: [TooltipDirective],
   template: `<button [wTooltip]="text" [tooltipOnFocus]="onFocus" [tooltipHoverable]="hoverable"
                      [tooltipOnClick]="onClick" [waitTime]="0" [tooltipCloseGrace]="150">x</button>`
})
class FocusHostComponent {
   text: string | null = "tip";
   onFocus = true;
   hoverable = true;
   onClick = false;
}

// Bug #83489: the opt-in focus, hover and Escape behaviour of the shelf tile tooltip.
describe("TooltipDirective focus, hoverable and Escape [#83489]", () => {
   let fixture: ComponentFixture<FocusHostComponent>;
   let host: HTMLElement;
   let directive: TooltipDirective;
   let focusVisible: boolean;

   beforeEach(async() => {
      vi.useFakeTimers();
      focusVisible = true;
      vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function(this: Element) {
         return rect(10, 10, 20, 20);
      });
      const matches = Element.prototype.matches;
      vi.spyOn(Element.prototype, "matches").mockImplementation(function(this: Element, s: string) {
         return s === ":focus-visible" ? focusVisible : matches.call(this, s);
      });

      await TestBed.configureTestingModule({ imports: [FocusHostComponent] }).compileComponents();
      fixture = TestBed.createComponent(FocusHostComponent);
      fixture.detectChanges();
      host = fixture.nativeElement.querySelector("button");
      directive = fixture.debugElement.query(el => el.nativeElement === host)
         .injector.get(TooltipDirective);
   });

   afterEach(() => {
      fixture.destroy();
      document.querySelectorAll("w-tooltip").forEach(e => e.remove());
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   const tip = () => document.querySelector("w-tooltip") as HTMLElement;
   const focus = () => host.dispatchEvent(new FocusEvent("focus"));
   const esc = (type = "keydown") => {
      const e = new KeyboardEvent(type, { key: "Escape", bubbles: true, cancelable: true });
      document.body.dispatchEvent(e);
      return e;
   };

   it("shows on a focus-visible focus and closes on blur", () => {
      focus();
      expect(tip()).not.toBeNull();
      expect(directive.isShowing()).toBe(true);
      host.dispatchEvent(new FocusEvent("blur"));
      expect(tip()).toBeNull();
   });

   it("does not show for a focus that is not focus-visible (a mouse focus)", () => {
      focusVisible = false;
      focus();
      expect(tip()).toBeNull();
   });

   it("suppressNextFocusTip skips exactly one focus", () => {
      directive.suppressNextFocusTip();
      focus();
      expect(tip()).toBeNull();
      focus();
      expect(tip()).not.toBeNull();
   });

   it("suppressNextFocusTip lapses after 300 ms", () => {
      directive.suppressNextFocusTip();
      vi.advanceTimersByTime(301);
      focus();
      expect(tip()).not.toBeNull();
   });

   it("does not show on focus when the content is null", () => {
      fixture.componentInstance.text = null;
      fixture.detectChanges();
      focus();
      expect(tip()).toBeNull();
   });

   it("Escape closes the tooltip, stops the keydown and swallows the matching keyup", () => {
      focus();
      const down = vi.fn();
      const up = vi.fn();
      // a bubble-phase listener stands for a global Escape handler
      window.addEventListener("keydown", down);
      window.addEventListener("keyup", up);
      esc("keydown");
      expect(tip()).toBeNull();
      expect(down).not.toHaveBeenCalled();
      esc("keyup");
      expect(up).not.toHaveBeenCalled();
      // only one keyup is swallowed
      esc("keyup");
      expect(up).toHaveBeenCalledTimes(1);
      window.removeEventListener("keydown", down);
      window.removeEventListener("keyup", up);
   });

   it("an Escape with no tooltip showing is left alone and the document has no listener", () => {
      const add = vi.spyOn(document, "addEventListener");
      const down = vi.fn();
      window.addEventListener("keydown", down);
      esc("keydown");
      expect(down).toHaveBeenCalledTimes(1);
      expect(add).not.toHaveBeenCalled();
      window.removeEventListener("keydown", down);
   });

   it("removes the document Escape listener when the tooltip closes and on destroy", () => {
      const add = vi.spyOn(document, "addEventListener");
      const remove = vi.spyOn(document, "removeEventListener");
      focus();
      expect(add.mock.calls.filter(c => c[0] === "keydown").length).toBe(1);
      host.dispatchEvent(new FocusEvent("blur"));
      expect(remove.mock.calls.filter(c => c[0] === "keydown").length).toBe(1);
      focus();
      fixture.destroy();
      expect(remove.mock.calls.filter(c => c[0] === "keydown").length).toBe(2);
   });

   it("keeps a hoverable tooltip open for the grace period after the pointer leaves the host", () => {
      host.dispatchEvent(new MouseEvent("mouseenter"));
      host.dispatchEvent(new MouseEvent("mousemove", { clientX: 5, clientY: 5 }));
      vi.advanceTimersByTime(10);
      expect(tip()).not.toBeNull();
      host.dispatchEvent(new MouseEvent("mouseleave"));
      vi.advanceTimersByTime(100);
      expect(tip()).not.toBeNull();
      vi.advanceTimersByTime(60);
      expect(tip()).toBeNull();
   });

   it("entering the tooltip cancels the grace; leaving it restarts it", () => {
      host.dispatchEvent(new MouseEvent("mouseenter"));
      host.dispatchEvent(new MouseEvent("mousemove", { clientX: 5, clientY: 5 }));
      vi.advanceTimersByTime(10);
      host.dispatchEvent(new MouseEvent("mouseleave"));
      tip().dispatchEvent(new MouseEvent("mouseenter"));
      vi.advanceTimersByTime(1000);
      expect(tip()).not.toBeNull();
      tip().dispatchEvent(new MouseEvent("mouseleave"));
      vi.advanceTimersByTime(151);
      expect(tip()).toBeNull();
   });

   describe("tooltipOnClick", () => {
      it("opens on click and closes on a tap elsewhere", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new PointerEvent("pointerdown", { bubbles: true }));
         expect(tip()).not.toBeNull();
         document.body.dispatchEvent(new PointerEvent("pointerdown", { bubbles: true }));
         expect(tip()).toBeNull();
      });

      it("toggles closed on a second click", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).toBeNull();
      });

      it("hover, wait, mousedown and click: still open", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("mouseenter"));
         host.dispatchEvent(new MouseEvent("mousemove", { clientX: 5, clientY: 5 }));
         vi.advanceTimersByTime(10);
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).toBeNull();
      });

      it("focus, click without mousedown: still open", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         focus();
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
      });

      it("click-opened, click again: closes", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         expect(tip()).not.toBeNull();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).toBeNull();
      });

      it("Escape closes a click-opened tooltip", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
         esc();
         esc("keyup");
         expect(tip()).toBeNull();
      });

      it("a tooltip taken over by another host does not leave the host click-opened", () => {
         fixture.componentInstance.onClick = true;
         fixture.detectChanges();
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).not.toBeNull();
         TestBed.inject(TooltipService).createTooltip();
         expect(directive.isShowing()).toBe(false);
         focus();
         expect(directive.isShowing()).toBe(true);
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(directive.isShowing()).toBe(true);
      });

      it("does nothing on click without tooltipOnClick", () => {
         host.dispatchEvent(new MouseEvent("click", { bubbles: true }));
         expect(tip()).toBeNull();
      });
   });

   describe("defaults off", () => {
      beforeEach(() => {
         fixture.componentInstance.onFocus = false;
         fixture.componentInstance.hoverable = false;
         fixture.detectChanges();
      });

      it("ignores focus, adds no document listener and closes at once on mouseleave", () => {
         const add = vi.spyOn(document, "addEventListener");
         focus();
         expect(tip()).toBeNull();
         host.dispatchEvent(new MouseEvent("mouseenter"));
         host.dispatchEvent(new MouseEvent("mousemove", { clientX: 5, clientY: 5 }));
         vi.advanceTimersByTime(10);
         expect(tip()).not.toBeNull();
         expect(add.mock.calls.filter(c => c[0] === "keydown").length).toBe(0);
         host.dispatchEvent(new MouseEvent("mouseleave"));
         expect(tip()).toBeNull();
      });
   });
});

// Bug #83489 T11.1-4: the one-shot keyup swallow after Escape expires when no keyup comes.
describe("TooltipDirective Escape keyup swallow expiry [#83489 T11.1-4]", () => {
   let fixture: ComponentFixture<FocusHostComponent>;

   beforeEach(async() => {
      vi.useFakeTimers();
      vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function(this: Element) {
         return rect(10, 10, 20, 20);
      });
      const matches = Element.prototype.matches;
      vi.spyOn(Element.prototype, "matches").mockImplementation(function(this: Element, s: string) {
         return s === ":focus-visible" ? true : matches.call(this, s);
      });
      await TestBed.configureTestingModule({ imports: [FocusHostComponent] }).compileComponents();
      fixture = TestBed.createComponent(FocusHostComponent);
      fixture.detectChanges();
   });

   afterEach(() => {
      fixture.destroy();
      document.querySelectorAll("w-tooltip").forEach(e => e.remove());
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   it("removes the capture keyup listener after 500 ms and lets a later keyup through", () => {
      const add = vi.spyOn(document, "addEventListener");
      const remove = vi.spyOn(document, "removeEventListener");
      const up = vi.fn();
      window.addEventListener("keyup", up);

      fixture.nativeElement.querySelector("button").dispatchEvent(new FocusEvent("focus"));
      expect(document.querySelector("w-tooltip")).not.toBeNull();
      document.body.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      expect(add.mock.calls.filter(c => c[0] === "keyup").length).toBe(1);
      expect(remove.mock.calls.filter(c => c[0] === "keyup").length).toBe(0);

      vi.advanceTimersByTime(499);
      expect(remove.mock.calls.filter(c => c[0] === "keyup").length).toBe(0);
      vi.advanceTimersByTime(2);
      expect(remove.mock.calls.filter(c => c[0] === "keyup").length).toBe(1);

      document.body.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
      expect(up).toHaveBeenCalledTimes(1);
      window.removeEventListener("keyup", up);
   });
});
