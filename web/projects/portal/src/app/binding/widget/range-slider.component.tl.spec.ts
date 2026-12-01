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

/**
 * RangeSlider — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 1] — getRangeX/getRangeWidth/getCurrentLabel: range cache from model
 *   Group 2 [Risk 1] — getTicks: step-based tick positions and labels
 *   Group 3 [Risk 3] — left handle drag: selectStart clamped to min and selectEnd
 *   Group 4 [Risk 3] — right handle drag: selectEnd clamped to max and selectStart
 *   Group 5 [Risk 3] — middle handle drag: moves both ends preserving range width
 *   Group 6 [Risk 3] — ngOnDestroy: document listener cleanup
 *
 * HTTP: no HTTP — pure UI widget, no service calls
 *
 * Out of scope:
 *   getFractionDigits/fixNum/getJump — private tick helpers, covered via getTicks output
 */

import { NO_ERRORS_SCHEMA, Renderer2 } from "@angular/core";
import { fireEvent, render, screen } from "@testing-library/angular";
import { RangeSlider } from "./range-slider.component";
import { RangeSliderOptions } from "./range-slider-options";

// The #82409 look is the modern shell's (org-level Modern Visualization switch, body.viz-shell).
// The classic block at the end removes the class again.
beforeEach(() => document.body.classList.add("viz-shell"));
afterEach(() => document.body.classList.remove("viz-shell"));

function createModel(overrides: Partial<RangeSliderOptions> = {}): RangeSliderOptions {
   const model = new RangeSliderOptions();
   Object.assign(model, overrides);
   return model;
}

interface DocumentListener {
   event: string;
   fn: (event: MouseEvent) => void;
   cancel: ReturnType<typeof vi.fn>;
}

function installRendererSpy(fixture: { debugElement: { injector: { get: (token: unknown) => Renderer2 } } }): {
   listeners: DocumentListener[];
} {
   const listeners: DocumentListener[] = [];
   const renderer = fixture.debugElement.injector.get(Renderer2);
   vi.spyOn(renderer, "listen").mockImplementation((_target: unknown, event: string, fn: (event: MouseEvent) => void) => {
      const cancel = vi.fn();
      listeners.push({ event, fn, cancel });
      return cancel;
   });
   return { listeners };
}

function mockSliderGeometry(container: HTMLElement, width: number, rangeX: number): void {
   const slider = container.querySelector(".range-slider-container") as HTMLElement;
   const leftHandle = container.querySelector(".slider-handle") as HTMLElement;
   if(!slider || !leftHandle) {
      return;
   }

   const rect = { left: 0, top: 0, width, height: 20, right: width, bottom: 20, x: 0, y: 0, toJSON: () => ({}) };
   slider.getBoundingClientRect = () => rect as DOMRect;
   leftHandle.getBoundingClientRect = () =>
      ({ left: rangeX, top: 0, width: 10, height: 20, right: rangeX + 10, bottom: 20, x: rangeX, y: 0, toJSON: () => ({}) } as DOMRect);
}

async function renderRangeSlider(modelOverrides: Partial<RangeSliderOptions> = {}) {
   const model = createModel(modelOverrides);
   const result = await render(RangeSlider, {
      schemas: [NO_ERRORS_SCHEMA],
      componentProperties: { model }
   });
   result.fixture.detectChanges();
   const rangeX = ((model.selectStart - model.min) / (model.max - model.min)) * model.width;
   mockSliderGeometry(result.container as HTMLElement, model.width, rangeX);
   return result;
}

function getHandles(container: HTMLElement): HTMLElement[] {
   return Array.from(container.querySelectorAll(".slider-handle"));
}

describe("RangeSlider — range cache [Group 1, Risk 1]", () => {
   it("should compute rangeX, rangeWidth, and currentLabel from model", async () => {
      const { container } = await renderRangeSlider({
         width: 200, min: 0, max: 100, selectStart: 25, selectEnd: 75
      });

      const tracked = container.querySelector(".slider-tracked") as HTMLElement;
      expect(tracked.style.left).toBe("50px");
      expect(tracked.style.width).toBe("100px");
      expect(screen.getByText("25\u201375")).toBeInTheDocument();
   });
});

describe("RangeSlider — getTicks [Group 2, Risk 1]", () => {
   it("should produce tick positions spanning min to max", async () => {
      const { container } = await renderRangeSlider({ width: 270, min: 1, max: 31 });

      const ticks = container.querySelectorAll(".slider-tick");
      expect(ticks.length).toBeGreaterThan(1);
      expect((ticks[0] as HTMLElement).style.left).toBe("0px");
      expect(parseInt((ticks[ticks.length - 1] as HTMLElement).style.left, 10)).toBeGreaterThan(0);
   });
});

describe("RangeSlider — left handle drag [Group 3, Risk 3]", () => {
   it("should move selectStart and emit sliderChanged during drag", async () => {
      const { fixture, container } = await renderRangeSlider(
         { width: 270, min: 1, max: 30, selectStart: 10, selectEnd: 20 }
      );
      const { listeners } = installRendererSpy(fixture);
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      fireEvent.mouseDown(getHandles(container)[0], { button: 0, pageX: 100 });
      listeners.find(l => l.event === "mousemove")!.fn({ pageX: 50 } as MouseEvent);
      fixture.detectChanges();

      expect(screen.getByText(/\d+\u2013\d+/)).toBeInTheDocument();
      const label = screen.getByText(/\d+\u2013\d+/).textContent ?? "";
      const [startStr, endStr] = label.split("\u2013");
      const start = parseInt(startStr, 10);
      const end = parseInt(endStr, 10);
      expect(start).toBeLessThan(10);
      expect(start).toBeGreaterThanOrEqual(1);
      expect(start).toBeLessThanOrEqual(end);
      expect(changed).toHaveBeenCalledWith([start, end]);
   });
});

describe("RangeSlider — right handle drag [Group 4, Risk 3]", () => {
   it("should move selectEnd toward max without crossing selectStart", async () => {
      const { fixture, container } = await renderRangeSlider(
         { width: 270, min: 1, max: 30, selectStart: 5, selectEnd: 10 }
      );
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(getHandles(container)[1], { button: 0, pageX: 100 });
      listeners.find(l => l.event === "mousemove")!.fn({ pageX: 250 } as MouseEvent);
      fixture.detectChanges();

      const label = screen.getByText(/\d+\u2013\d+/).textContent ?? "";
      const [startStr, endStr] = label.split("\u2013");
      const start = parseInt(startStr, 10);
      const end = parseInt(endStr, 10);
      expect(end).toBeGreaterThan(10);
      expect(end).toBeLessThanOrEqual(30);
      expect(end).toBeGreaterThanOrEqual(start);
   });
});

describe("RangeSlider — middle handle drag [Group 5, Risk 3]", () => {
   it("should shift both selectStart and selectEnd preserving range width", async () => {
      const { fixture, container } = await renderRangeSlider(
         { width: 270, min: 1, max: 30, selectStart: 5, selectEnd: 15 }
      );
      const { listeners } = installRendererSpy(fixture);

      const initialLabel = screen.getByText(/\d+\u2013\d+/).textContent ?? "";
      const [, initialEndStr] = initialLabel.split("\u2013");
      const initialStart = parseInt(initialLabel.split("\u2013")[0], 10);
      const initialEnd = parseInt(initialEndStr, 10);
      const initialRange = initialEnd - initialStart;

      fireEvent.mouseDown(container.querySelector(".slider-tracked")!, { button: 0, pageX: 100 });
      listeners.find(l => l.event === "mousemove")!.fn({ pageX: 200 } as MouseEvent);
      fixture.detectChanges();

      const label = screen.getByText(/\d+\u2013\d+/).textContent ?? "";
      const [startStr, endStr] = label.split("\u2013");
      const start = parseInt(startStr, 10);
      const end = parseInt(endStr, 10);
      expect(end - start).toBe(initialRange);
      expect(start).toBeGreaterThan(5);
   });
});

describe("RangeSlider — ngOnDestroy cleanup [Group 6, Risk 3]", () => {
   // 🔁 Regression-sensitive: document drag listeners must cancel on destroy to avoid leaks
   it("should cancel document listeners on destroy", async () => {
      const { fixture, container } = await renderRangeSlider({});
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(getHandles(container)[0], { button: 0, pageX: 50 });
      fixture.destroy();

      expect(listeners[0].cancel).toHaveBeenCalled();
      expect(listeners[1].cancel).toHaveBeenCalled();
   });

   it("should ignore non-left-button mousedown", async () => {
      const { fixture, container } = await renderRangeSlider({});
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(getHandles(container)[0], { button: 2, pageX: 50 });

      expect(listeners).toHaveLength(0);
   });
});

// ─── #82409 keyboard, semantics, ticks and value-text placement ───
// Expected values come from issue #82409 (criteria rows in the test names), not from the code.

const EN_DASH = String.fromCharCode(0x2013);

function rangeText(container: HTMLElement): string {
   return (container.querySelector(".slider-value") as HTMLElement).textContent.trim();
}

describe("RangeSlider — #82409 handle semantics [C15, D13, T4]", () => {
   it("C15: both handles are focusable sliders named Smallest size / Largest size", async () => {
      const { container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 1, selectEnd: 15 });
      const [left, right] = getHandles(container);

      for(const handle of [left, right]) {
         expect(handle.getAttribute("role")).toBe("slider");
         expect(handle.getAttribute("tabindex")).toBe("0");
         expect(handle.getAttribute("aria-valuemin")).toBe("1");
         expect(handle.getAttribute("aria-valuemax")).toBe("30");
         expect(handle.getAttribute("aria-valuetext")).toBe("1" + EN_DASH + "15");
      }

      expect(left.getAttribute("aria-label")).toMatch(/Smallest size/);
      expect(right.getAttribute("aria-label")).toMatch(/Largest size/);
      expect(left.getAttribute("aria-valuenow")).toBe("1");
      expect(right.getAttribute("aria-valuenow")).toBe("15");
   });

   it("D23: the range text uses an en dash (U+2013)", async () => {
      const { container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 1, selectEnd: 15 });

      expect(rangeText(container)).toBe("1" + EN_DASH + "15");
   });
});

describe("RangeSlider — #82409 keys [C15, D13, T4]", () => {
   it("C15: keys move one handle, emit the range and update the text", async () => {
      const { fixture, container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 5, selectEnd: 15 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);
      const [left, right] = getHandles(container);
      const steps: [HTMLElement, string, number, number][] = [
         [left, "ArrowRight", 6, 15], [left, "ArrowUp", 7, 15], [left, "ArrowLeft", 6, 15],
         [left, "ArrowDown", 5, 15], [left, "PageUp", 10, 15], [left, "PageDown", 5, 15],
         [left, "Home", 1, 15], [right, "ArrowLeft", 1, 14], [right, "PageUp", 1, 19],
         [right, "End", 1, 30]
      ];

      for(const [handle, key, start, end] of steps) {
         expect(fireEvent.keyDown(handle, { key })).toBe(false);
         fixture.detectChanges();

         expect(changed).toHaveBeenLastCalledWith([start, end]);
         expect(rangeText(container)).toBe(start + EN_DASH + end);
      }
   });

   it("C15: a handle stops at the other handle", async () => {
      const { fixture, container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 9, selectEnd: 11 });
      const [left, right] = getHandles(container);

      fireEvent.keyDown(left, { key: "PageUp" });
      fireEvent.keyDown(left, { key: "End" });
      fixture.detectChanges();
      expect(fixture.componentInstance.model.selectStart).toBe(11);

      fireEvent.keyDown(right, { key: "Home" });
      fireEvent.keyDown(right, { key: "PageDown" });
      fixture.detectChanges();
      expect(fixture.componentInstance.model.selectEnd).toBe(11);
      expect(left.getAttribute("aria-valuenow")).toBe("11");
      expect(right.getAttribute("aria-valuenow")).toBe("11");
   });

   it("C17: Escape is not handled", async () => {
      const { fixture, container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 5, selectEnd: 15 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      expect(fireEvent.keyDown(getHandles(container)[0], { key: "Escape" })).toBe(true);
      expect(changed).not.toHaveBeenCalled();
   });
});

describe("RangeSlider — #82409 ticks near a pill [C10, D10, T7]", () => {
   it("C10: hides the ticks within 9px of either pill, and follows key moves", async () => {
      // 264px track (D11), 1..30: value v is at x = (v - 1) * 264 / 29
      const { fixture, container } = await renderRangeSlider(
         { width: 264, min: 1, max: 30, selectStart: 1, selectEnd: 15 });
      const check = (start: number, end: number) => {
         const xs = [start, end].map(v => (v - 1) * 264 / 29);
         const ticks = Array.from(container.querySelectorAll(".slider-tick")) as HTMLElement[];
         expect(ticks.length).toBeGreaterThan(2);

         for(const tick of ticks) {
            const x = parseFloat(tick.style.left);
            const near = xs.some(hx => Math.abs(x - hx) < 9);
            expect(tick.classList.contains("slider-tick--near-handle")).toBe(near);
         }
      };

      check(1, 15);
      expect(container.querySelectorAll(".slider-tick--near-handle").length).toBeGreaterThan(0);

      fireEvent.keyDown(getHandles(container)[0], { key: "PageUp" });
      fixture.detectChanges();
      check(6, 15);
   });
});

describe("RangeSlider — #82409 value-text placement [C4, D12, T8]", () => {
   // jsdom has no layout: stub the text's width on the element itself (no global change)
   async function placeRange(start: number, end: number, width: number) {
      const result = await renderRangeSlider(
         { width: 264, min: 1, max: 30, selectStart: start, selectEnd: end });
      const text = result.container.querySelector(".slider-value") as HTMLElement;
      Object.defineProperty(text, "offsetWidth", { configurable: true, value: width });
      result.fixture.componentRef.changeDetectorRef.markForCheck();
      result.fixture.detectChanges();
      return text;
   }

   // left = clamp(centre - w/2, -12, 276 - w), centre = the middle of the range (issue #82409)
   it("C4: both handles at 1 -> clamped to the left cap", async () => {
      expect((await placeRange(1, 1, 30)).style.left).toBe("-12px");
   });

   it("C4: both handles at 30 -> clamped to the right cap", async () => {
      expect((await placeRange(30, 30, 40)).style.left).toBe("236px");
   });

   it("C4: a full range is centred on the track", async () => {
      expect((await placeRange(1, 30, 40)).style.left).toBe("112px");
   });
});

// Operator decision of #82409: with the modern switch off the range slider keeps the main branch
// markup and look (pre-#82409 template), the way #82528 keeps the Shape pop-ups.
describe("RangeSlider — classic (modern switch off)", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("renders main's markup: 270px default width, '..' range text, no slider roles", async () => {
      const { container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 1, selectEnd: 15 });

      expect((container.querySelector(".range-slider-container") as HTMLElement).style.width).toBe("270px");
      expect(container.querySelector(".slider-value").textContent.trim()).toBe("1..15");
      expect(container.querySelectorAll("[role=slider], [tabindex]").length).toBe(0);
      expect(container.querySelector(".slider-tick--near-handle")).toBeNull();
   });

   it("centres the range text between the handles with a bound left, as main does", async () => {
      const { container } = await renderRangeSlider({ width: 280, min: 0, max: 10, selectStart: 2, selectEnd: 6 });

      // rangeX 56, rangeWidth 112: centre 112
      expect((container.querySelector(".slider-value") as HTMLElement).style.left).toBe("112px");
   });

   it("ignores keys on a handle (main has no keyboard support)", async () => {
      const { fixture, container } = await renderRangeSlider({ min: 1, max: 30, selectStart: 5, selectEnd: 15 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      fireEvent.keyDown(getHandles(container as HTMLElement)[0], { key: "ArrowRight" });

      expect(changed).not.toHaveBeenCalled();
      expect(fixture.componentInstance.model.selectStart).toBe(5);
   });
});
