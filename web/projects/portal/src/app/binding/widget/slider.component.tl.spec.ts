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
 * Slider — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 1] — ngOnInit/ngOnChanges: tick and label cache initialization
 *   Group 2 [Risk 2] — moveHandleHere: click-to-set value, emit sliderChanged/changeCompleted, clamp
 *   Group 3 [Risk 3] — mouseDown: document listener drag; value commit on mouseup; stale drag state
 *   Group 4 [Risk 3] — ngOnDestroy: cancel document mousemove/mouseup listeners
 *   Group 5 [Risk 2] — enabled guard: disabled slider must not register drag listeners
 *
 * HTTP: no HTTP — pure UI widget, no service calls
 *
 * Out of scope:
 *   getFractionDigits/fixNum/getJump — private tick-overlap helpers, covered via getTicks output
 *   dragNode — not used in binding widget Slider (viewer VSSlider has separate spec)
 */

import { NO_ERRORS_SCHEMA, Renderer2 } from "@angular/core";
import { fireEvent, render, screen } from "@testing-library/angular";
import { Slider } from "./slider.component";
import { SliderOptions } from "./slider-options";

// The #82409 look is the modern shell's (org-level Modern Visualization switch, body.viz-shell).
// The classic block at the end removes the class again.
beforeEach(() => document.body.classList.add("viz-shell"));
afterEach(() => document.body.classList.remove("viz-shell"));

// JSDOM does not implement canvas — stub getContext so tick overlap math does not throw
beforeAll(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: (text: string) => ({ width: text.length * 6 })
   } as any);
});

function createModel(overrides: Partial<SliderOptions> = {}): SliderOptions {
   const model = new SliderOptions();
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

async function renderSlider(
   modelOverrides: Partial<SliderOptions> = {},
   options: { enabled?: boolean } = {}
) {
   const result = await render(Slider, {
      schemas: [NO_ERRORS_SCHEMA],
      componentProperties: {
         model: createModel(modelOverrides),
         enabled: options.enabled ?? true
      }
   });
   result.fixture.detectChanges();
   return result;
}

describe("Slider — tick and label initialization [Group 1, Risk 1]", () => {
   it("should build ticks for min/max range and format the current label", async () => {
      const { container } = await renderSlider({ min: 0, max: 10, increment: 1, value: 5 });

      expect(container.querySelectorAll(".slider-tick").length).toBeGreaterThan(0);
      expect(screen.getByText("5")).toBeInTheDocument();
      expect((container.querySelector(".slider-tracked") as HTMLElement).style.width).toBe("132px");
   });

   it("should omit min tick when minVisible is false", async () => {
      const { container } = await renderSlider({
         min: 0, max: 10, increment: 1, value: 5, minVisible: false
      });

      expect(container.querySelectorAll(".slider-tick").length).toBe(10);
   });
});

function clickTrack(container: HTMLElement, offsetX: number): void {
   const track = container.querySelector(".slider-track") as HTMLElement;
   const event = new MouseEvent("click", { bubbles: true });
   Object.defineProperty(event, "offsetX", { value: offsetX });
   track.dispatchEvent(event);
}

describe("Slider — moveHandleHere [Group 2, Risk 2]", () => {
   it("should set model value from click offset and emit sliderChanged + changeCompleted", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 100, value: 0 });
      const changed = vi.fn();
      const completed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);
      fixture.componentInstance.changeCompleted.subscribe(completed);

      clickTrack(container, 132);

      expect(screen.getByText("50")).toBeInTheDocument();
      expect(changed).toHaveBeenCalledWith(50);
      expect(completed).toHaveBeenCalledWith(true);
      expect((container.querySelector(".slider-tracked") as HTMLElement).style.width).toBe("132px");
   });

   it("should clamp click position to line width", async () => {
      const { container } = await renderSlider({ min: 0, max: 100, value: 50 });

      clickTrack(container, 999);

      expect(screen.getByText("100")).toBeInTheDocument();
      expect((container.querySelector(".slider-tracked") as HTMLElement).style.width).toBe("264px");
   });
});

describe("Slider — mouseDown drag [Group 3, Risk 3]", () => {
   // 🔁 Regression-sensitive: drag uses document-level listeners; missing cleanup leaks handlers
   it("should update label during document mousemove and commit value on mouseup", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 100, value: 50 });
      const { listeners } = installRendererSpy(fixture);
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      fireEvent.mouseDown(container.querySelector(".slider-handle")!, { button: 0, pageX: 100 });

      const mousemove = listeners.find(l => l.event === "mousemove")!.fn;
      const mouseup = listeners.find(l => l.event === "mouseup")!.fn;

      mousemove({ pageX: 235 } as MouseEvent);
      fixture.detectChanges();
      expect(changed).toHaveBeenCalled();
      expect(container.querySelector(".slider-handle.is-dragging")).toBeTruthy();

      mouseup({} as MouseEvent);
      fixture.detectChanges();
      expect(container.querySelector(".slider-handle.is-dragging")).toBeFalsy();
      expect(parseInt(screen.getByText(/^\d+$/).textContent ?? "0", 10)).toBeGreaterThan(50);
      expect(listeners[0].cancel).toHaveBeenCalled();
      expect(listeners[1].cancel).toHaveBeenCalled();
   });

   it("should ignore non-left-button mousedown", async () => {
      const { fixture, container } = await renderSlider({});
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(container.querySelector(".slider-handle")!, { button: 2, pageX: 100 });

      expect(listeners).toHaveLength(0);
      expect(container.querySelector(".slider-handle.is-dragging")).toBeFalsy();
   });
});

describe("Slider — ngOnDestroy cleanup [Group 4, Risk 3]", () => {
   it("should cancel document listeners on destroy", async () => {
      const { fixture, container } = await renderSlider({});
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(container.querySelector(".slider-handle")!, { button: 0, pageX: 50 });
      fixture.destroy();

      expect(listeners[0].cancel).toHaveBeenCalled();
      expect(listeners[1].cancel).toHaveBeenCalled();
   });
});

describe("Slider — enabled guard [Group 5, Risk 2]", () => {
   it("should not start drag when disabled", async () => {
      const { fixture, container } = await renderSlider({}, { enabled: false });
      const { listeners } = installRendererSpy(fixture);

      expect(container.querySelector(".slider.disabled")).toBeTruthy();
      fireEvent.mouseDown(container.querySelector(".slider-handle")!, { button: 0, pageX: 100 });

      expect(listeners).toHaveLength(0);
      expect(container.querySelector(".slider-handle.is-dragging")).toBeFalsy();
   });
});

// ─── #82409 keyboard, semantics, Auto override, ticks and value-text placement ───
// Expected values come from issue #82409 (criteria rows in the test names), not from the code.

function getHandle(container: HTMLElement): HTMLElement {
   return container.querySelector(".slider-handle") as HTMLElement;
}

function valueText(container: HTMLElement): string {
   return (container.querySelector(".slider-value") as HTMLElement).textContent.trim();
}

describe("Slider — #82409 handle semantics [C13, D13, T4]", () => {
   it("C13: the handle is a focusable slider named Size with min, max, now and text", async () => {
      const { container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 9 });
      const handle = getHandle(container);

      expect(handle.getAttribute("role")).toBe("slider");
      expect(handle.getAttribute("aria-label")).toMatch(/Size/);
      expect(handle.getAttribute("tabindex")).toBe("0");
      expect(handle.hasAttribute("aria-disabled")).toBe(false);
      expect(handle.getAttribute("aria-valuemin")).toBe("1");
      expect(handle.getAttribute("aria-valuemax")).toBe("30");
      expect(handle.getAttribute("aria-valuenow")).toBe("9");
      expect(handle.getAttribute("aria-valuetext")).toBe("9");
      expect(valueText(container)).toBe("9");
   });
});

describe("Slider — #82409 keys [C14, D13, T4]", () => {
   it("C14: arrows step by 1, Page keys by 5, Home/End go to 1/30, each key prevented", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 9 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);
      const handle = getHandle(container);
      const steps: [string, number][] = [
         ["ArrowRight", 10], ["ArrowUp", 11], ["ArrowLeft", 10], ["ArrowDown", 9],
         ["PageUp", 14], ["PageDown", 9], ["End", 30], ["Home", 1]
      ];

      for(const [key, expected] of steps) {
         const notPrevented = fireEvent.keyDown(handle, { key });
         fixture.detectChanges();

         expect(notPrevented).toBe(false);
         expect(handle.getAttribute("aria-valuenow")).toBe(expected + "");
         expect(handle.getAttribute("aria-valuetext")).toBe(expected + "");
         expect(valueText(container)).toBe(expected + "");
         expect(changed).toHaveBeenLastCalledWith(expected);
      }
   });

   it("C14: changeCompleted fires once on key release, after a key changed the value", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 9 });
      const completed = vi.fn();
      fixture.componentInstance.changeCompleted.subscribe(completed);
      const handle = getHandle(container);

      fireEvent.keyDown(handle, { key: "ArrowRight" });
      fireEvent.keyDown(handle, { key: "ArrowRight" }); // auto-repeat
      expect(completed).not.toHaveBeenCalled();

      fireEvent.keyUp(handle, { key: "ArrowRight" });
      expect(completed).toHaveBeenCalledTimes(1);
      expect(fixture.componentInstance.model.value).toBe(11);

      // End twice: the second press changes nothing and does not complete again
      fireEvent.keyDown(handle, { key: "End" });
      fireEvent.keyUp(handle, { key: "End" });
      fireEvent.keyDown(handle, { key: "End" });
      fireEvent.keyUp(handle, { key: "End" });
      expect(completed).toHaveBeenCalledTimes(2);
   });

   it("C17: Escape and other keys are not handled", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, value: 9 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      expect(fireEvent.keyDown(getHandle(container), { key: "Escape" })).toBe(true);
      expect(fireEvent.keyDown(getHandle(container), { key: "a" })).toBe(true);
      expect(changed).not.toHaveBeenCalled();
   });

   it("C14: focus stays on the handle and the value stays when the model is rebuilt", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 9 });
      const handle = getHandle(container);
      handle.focus();
      fireEvent.keyDown(handle, { key: "ArrowRight" });
      fireEvent.keyUp(handle, { key: "ArrowRight" });

      // what static-size-pane does when the server answers: a new options object, same size
      fixture.componentRef.setInput("model", createModel({ min: 1, max: 30, increment: 1, value: 10 }));
      fixture.detectChanges();

      expect(document.activeElement).toBe(handle);
      expect(getHandle(container)).toBe(handle);
      expect(handle.getAttribute("aria-valuenow")).toBe("10");
   });
});

describe("Slider — #82409 enabled guard [C19a, D16, T5]", () => {
   it("C18c/C19a: a disabled handle is not a tab stop and ignores keys and track clicks", async () => {
      const { fixture, container } = await renderSlider(
         { min: 1, max: 30, increment: 1, value: 9 }, { enabled: false });
      const changed = vi.fn();
      const completed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);
      fixture.componentInstance.changeCompleted.subscribe(completed);
      const handle = getHandle(container);

      expect(handle.getAttribute("tabindex")).toBe("-1");
      expect(handle.getAttribute("aria-disabled")).toBe("true");

      fireEvent.keyDown(handle, { key: "ArrowRight" });
      fireEvent.keyUp(handle, { key: "ArrowRight" });
      clickTrack(container, 200);
      fixture.detectChanges();

      expect(changed).not.toHaveBeenCalled();
      expect(completed).not.toHaveBeenCalled();
      expect(fixture.componentInstance.model.value).toBe(9);
      expect(handle.getAttribute("aria-valuenow")).toBe("9");
   });
});

describe("Slider — #82409 labelOverride [C18b, D17, T6]", () => {
   it("C18b: shows the override text, hides pill and fill by class, keeps the handle and every tick", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 1 });
      const tickCount = container.querySelectorAll(".slider-tick").length;
      fixture.componentRef.setInput("enabled", false);
      fixture.componentRef.setInput("labelOverride", "Auto");
      fixture.detectChanges();
      const handle = getHandle(container);

      expect(container.querySelector(".slider.slider--override.disabled")).toBeTruthy();
      expect(valueText(container)).toBe("Auto");
      expect(handle).toBeTruthy();
      expect(handle.getAttribute("role")).toBe("slider");
      expect(handle.getAttribute("aria-valuetext")).toBe("Auto");
      expect(handle.getAttribute("aria-valuenow")).toBe("1");
      expect(handle.getAttribute("aria-disabled")).toBe("true");
      expect(container.querySelectorAll(".slider-tick").length).toBe(tickCount);
      expect(container.querySelectorAll(".slider-tick--near-handle").length).toBe(0);
   });

   it("C20: clearing the override shows the value again", async () => {
      const { fixture, container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 1 });
      fixture.componentRef.setInput("labelOverride", "Auto");
      fixture.detectChanges();
      fixture.componentRef.setInput("labelOverride", null);
      fixture.detectChanges();

      expect(container.querySelector(".slider--override")).toBeFalsy();
      expect(valueText(container)).toBe("1");
      expect(getHandle(container).getAttribute("aria-valuetext")).toBe("1");
   });
});

describe("Slider — #82409 ticks near the pill [C10, D10, T7]", () => {
   // track 264px wide (D11): value v of 0..10 is at x = v * 26.4; a tick within 9px is hidden
   function checkNear(container: HTMLElement, handleX: number): void {
      const ticks = Array.from(container.querySelectorAll(".slider-tick")) as HTMLElement[];
      expect(ticks.length).toBeGreaterThan(2);

      for(const tick of ticks) {
         const near = Math.abs(parseFloat(tick.style.left) - handleX) < 9;
         expect(tick.classList.contains("slider-tick--near-handle")).toBe(near);
      }
   }

   it("C10: hides only the tick under the pill, and follows the handle on keys", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 10, increment: 1, value: 5 });

      checkNear(container, 132);
      expect(container.querySelectorAll(".slider-tick--near-handle").length).toBe(1);

      fireEvent.keyDown(getHandle(container), { key: "ArrowRight" });
      fixture.detectChanges();
      checkNear(container, 158.4);
   });

   it("C10: follows the handle during a drag", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 10, increment: 1, value: 0 });
      const { listeners } = installRendererSpy(fixture);

      fireEvent.mouseDown(getHandle(container), { button: 0, pageX: 0 });
      listeners.find(l => l.event === "mousemove")!.fn({ pageX: 264 } as MouseEvent);
      fixture.detectChanges();

      checkNear(container, 264);
   });
});

describe("Slider — #82409 value-text placement [C4, D12, T8]", () => {
   // jsdom has no layout: stub the text's width on the element itself (no global change)
   async function placeValue(value: number, width: number, override: string = null) {
      const result = await renderSlider({ min: 0, max: 10, increment: 1, value });
      const text = result.container.querySelector(".slider-value") as HTMLElement;
      Object.defineProperty(text, "offsetWidth", { configurable: true, value: width });

      if(override != null) {
         result.fixture.componentRef.setInput("labelOverride", override);
      }

      result.fixture.componentRef.changeDetectorRef.markForCheck();
      result.fixture.detectChanges();
      return text;
   }

   // left = clamp(centre - w/2, -12, 276 - w) on the 264px track (issue #82409 section 2)
   it("C4: centred under the handle in the middle of the track", async () => {
      expect((await placeValue(5, 40)).style.left).toBe("112px");
   });

   it("C4: clamped to the left cap at the minimum", async () => {
      expect((await placeValue(0, 40)).style.left).toBe("-12px");
   });

   it("C4: clamped to the right cap at the maximum", async () => {
      expect((await placeValue(10, 40)).style.left).toBe("236px");
   });

   it("C18b: centred on the track middle (x 132) while the override is shown", async () => {
      expect((await placeValue(0, 30, "Auto")).style.left).toBe("117px");
   });

   it("D12: the text has no inline translateX(-50%)", async () => {
      expect((await placeValue(5, 40)).style.transform).toBe("");
   });
});

// Operator decision of #82409: with the modern switch off the slider keeps the main branch markup
// and look (pre-#82409 template), the way #82528 keeps the Shape pop-ups.
describe("Slider — classic (modern switch off)", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("renders main's markup: 270px, no slider role, tab stop or override class", async () => {
      const { container } = await renderSlider({ min: 1, max: 30, increment: 1, value: 9 });
      const slider = container.querySelector(".slider") as HTMLElement;
      const handle = container.querySelector(".slider-handle") as HTMLElement;

      expect(slider.style.width).toBe("270px");
      expect(handle.getAttribute("role")).toBeNull();
      expect(handle.getAttribute("tabindex")).toBeNull();
      expect(container.querySelector(".slider--override, .slider-tick--near-handle")).toBeNull();
   });

   it("puts the value text at the handle's left, as main does", async () => {
      const { container } = await renderSlider({ min: 0, max: 10, increment: 1, value: 5 });
      const value = container.querySelector(".slider-value") as HTMLElement;

      expect(value.textContent.trim()).toBe("5");
      expect(value.style.left).toBe((container.querySelector(".slider-handle") as HTMLElement).style.left);
      expect(value.style.left).toBe("135px");
   });

   it("ignores keys on the handle (main has no keyboard support)", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 10, increment: 1, value: 5 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      fireEvent.keyDown(container.querySelector(".slider-handle") as HTMLElement, { key: "ArrowRight" });

      expect(changed).not.toHaveBeenCalled();
      expect(fixture.componentInstance.model.value).toBe(5);
   });

   it("still sets the value from a track click", async () => {
      const { fixture, container } = await renderSlider({ min: 0, max: 100, value: 0 });
      const changed = vi.fn();
      fixture.componentInstance.sliderChanged.subscribe(changed);

      clickTrack(container as HTMLElement, 135);

      expect(changed).toHaveBeenCalledWith(50);
   });
});
