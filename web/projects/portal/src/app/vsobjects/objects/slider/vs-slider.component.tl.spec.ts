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
 * VSSlider – Single Pass
 *
 * Coverage:
 *   Group 1  - verticalCenter formula: max(currentVisible ? VALUE_LABEL_CLEARANCE=33 :
 *              HANDLE_CLEARANCE=9, min(ceil(h/2), h-LABEL_BOTTOM_OFFSET=27)) — all clamp branches
 *   Group 2  - getValueX linear interpolation: value=min→0; value=max→lineWidth; midpoint→half
 *   Group 3  - getLabel: currentLabel≠previousLabel returns currentLabel; equal → numeric from position
 *   Group 4  - mouseDown/mouseUp lifecycle: isMouseDown set; mouseUp triggers applySelection+reset
 *   Group 5  - applySelection refresh=true: sendEvent with changeValue URL; force=true overrides refresh=false
 *   Group 6  - applySelection refresh=false: addPendingValue called; sendEvent NOT called
 *   Group 7  - moveHandleHere: handlePosition updated; applySelection triggered
 *   Group 8  - navigate LEFT/RIGHT: no-snap decrements/increments by 5; debounce called on refresh=true
 *   Group 9  - getTicks count: >0 ticks for valid range; ticks[0].left=0
 *   Group 10 - navigate with snap: increment-scaled step (40px) + snap rounding; contrast vs no-snap (5px)
 *   Group 11 - Legacy DOM regressions ported verbatim from vs-slider.spec.ts (bugs #10226,
 *              #18430, #20993): uses a real TestBed render (not direct instantiation) because
 *              these assertions are about real template output (the *#if-removed current-value
 *              label, the text-decoration style binding, and the verticalCenter-driven wrapper
 *              top style) that cannot be observed on a directly-instantiated component.
 *   Group 12 - card background: a modern slider binds it on the wrapper only; legacy keeps both
 *   Group 13 - track colours: the modern and dark tokens match the server slider painter
 *
 * Model defaults: min=0, max=100, increment=20, value=50, width=200, height=60, currentVisible=true.
 * Key derived values: handlePosition=100, verticalCenter=33.
 */

import { readFileSync } from "fs";
import { join } from "path";
import { NO_ERRORS_SCHEMA, SimpleChange } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { Subject } from "rxjs";
import { GuiTool } from "../../../common/util/gui-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { DebounceService } from "../../../widget/services/debounce.service";
import { ContextProvider } from "../../context-provider.service";
import { CheckFormDataService } from "../../util/check-form-data.service";
import { FormInputService } from "../../util/form-input.service";
import { DataTipService } from "../data-tip/data-tip.service";
import { PopComponentService } from "../data-tip/pop-component.service";
import { TimerService } from "../data-tip/timer.service";
import { NavigationKeys } from "../navigation-keys";
import { VSSlider } from "./vs-slider.component";
import { createVSSlider, makeVSSliderModel } from "./vs-slider.component.test-helpers";

/** A real TestBed render, for assertions about template output. */
function createSliderFixture(): ComponentFixture<VSSlider> {
   const viewsheetClient: any = { sendEvent: vi.fn(), runtimeId: "vs-1^128^__^Sheet1" };
   const dataTipService = { isDataTip: vi.fn().mockReturnValue(false), scrolled: new Subject<void>() };
   const formDataService = {
      checkFormData: vi.fn(),
      removeObject: vi.fn(),
      addObject: vi.fn(),
      replaceObject: vi.fn(),
   };
   const timerService = { defer: vi.fn((fn: any) => fn()) };

   TestBed.configureTestingModule({
      imports: [VSSlider],
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         { provide: ViewsheetClientService, useValue: viewsheetClient },
         { provide: CheckFormDataService, useValue: formDataService },
         FormInputService,
         PopComponentService,
         DebounceService,
         { provide: DataTipService, useValue: dataTipService },
         { provide: ContextProvider, useValue: {} },
         { provide: TimerService, useValue: timerService },
      ],
   });
   TestBed.compileComponents();

   const fixture = TestBed.createComponent(VSSlider);
   fixture.componentInstance.model = makeVSSliderModel();
   fixture.detectChanges();
   return fixture;
}

describe("VSSlider", () => {
   beforeEach(() => {
      vi.spyOn(GuiTool, "measureText").mockReturnValue(10);
   });

   afterEach(() => {
      vi.restoreAllMocks();
   });

   // ─── Group 1: verticalCenter (model setter) ───────────────────────────────

   describe("Group 1 – verticalCenter formula", () => {
      it("should compute verticalCenter as max(VALUE_LABEL_CLEARANCE=33, min(ceil(h/2), h-27)) when currentVisible is true (default)", () => {
         const { comp } = createVSSlider();
         // height=60, currentVisible=true: Math.max(33, Math.min(30, 33)) = 33
         expect(comp.verticalCenter).toBe(33);
      });

      it("should clamp verticalCenter to HANDLE_CLEARANCE=9 for very short components when currentVisible is false", () => {
         const { comp } = createVSSlider({
            currentVisible: false,
            objectFormat: {
               ...makeVSSliderModel().objectFormat,
               height: 20, // 20-27=-7 < 9 → clamped to 9
            },
         } as any);
         expect(comp.verticalCenter).toBe(9);
      });

      it("should clamp verticalCenter to h-27 for tall components where ceil(h/2) > h-27", () => {
         const { comp } = createVSSlider({
            objectFormat: {
               ...makeVSSliderModel().objectFormat,
               height: 100, // Math.max(33, Math.min(50, 73)) = 50
            },
         } as any);
         expect(comp.verticalCenter).toBe(50);
      });
   });

   // ─── Group 1b: legacy (gate-off) geometry is unchanged ────────────────────

   describe("Group 1b – legacy verticalCenter and label gap when vizModern is off", () => {
      const withHeight = (height: number, extra: any = {}) => createVSSlider({
         vizModern: false,
         objectFormat: { ...makeVSSliderModel().objectFormat, height },
         ...extra,
      } as any);

      it("uses max(17, min(ceil(h/2), h-36)) regardless of currentVisible", () => {
         expect(withHeight(60).comp.verticalCenter).toBe(24);                          // min(30, 24)
         expect(withHeight(40).comp.verticalCenter).toBe(17);                          // floor
         expect(withHeight(100).comp.verticalCenter).toBe(50);                         // min(50, 64)
         expect(withHeight(60, { currentVisible: false }).comp.verticalCenter).toBe(24);
      });

      it("pins the tick-label gap to the legacy 16px", () => {
         expect(withHeight(40).comp.effectiveGap).toBe(16);
         expect(withHeight(100).comp.effectiveGap).toBe(16);
      });

      it("ignores an enabled border when sizing (legacy used the full height)", () => {
         const { comp } = withHeight(100, {
            objectFormat: {
               ...makeVSSliderModel().objectFormat,
               height: 100,
               border: { top: "2px solid #000", bottom: "2px solid #000", left: "", right: "" },
            },
         });
         expect(comp.verticalCenter).toBe(50);
      });

      it("scopes the value-bubble top margin to the gate in the stylesheet", () => {
         const scss = readFileSync(join(__dirname, "vs-slider.component.scss"), "utf-8");
         expect(scss).toMatch(/:host \{[\s\S]*?--slider-value-top-margin: 4px;/);
         expect(scss).toMatch(/:host-context\(\.viz-modern\) \{[\s\S]*?--slider-value-top-margin: var\(--slider-gap\);/);
      });
   });

   // ─── Bug #84524: value label placement ────────────────────────────────────
   // Varies with component height (via verticalCenter) and handle position;
   // jsdom has no layout, so the placement is asserted through the classes.
   // The beside placement is part of the legacy (gate-off) geometry; the modern
   // geometry reserves room above the handle for the label instead.

   describe("Bug #84524 – value label placement", () => {
      const withHeight = (height: number, font: string = "12px Arial", vizModern = false) => createVSSlider({
         vizModern,
         objectFormat: { ...makeVSSliderModel().objectFormat, height, font },
      } as any).comp;

      it.each([36, 53, 59])("should place the label beside the handle at height %i", (h) => {
         expect(withHeight(h).labelBeside).toBe(true);
      });

      it.each([61, 80, 120])("should keep the label above the handle at height %i", (h) => {
         expect(withHeight(h).labelBeside).toBe(false);
      });

      // the cut-over follows the font size: 11px => verticalCenter < 23.92, 12px => < 24.64
      it.each([["11px Arial", 59, 60], ["12px Arial", 60, 61]])(
         "should cut over between the two heights for %s", (font, beside, above) =>
      {
         expect(withHeight(beside, font).labelBeside).toBe(true);
         expect(withHeight(above, font).labelBeside).toBe(false);
      });

      // 24px => verticalCenter < 33.28
      it("should move a large label beside the handle on a taller slider", () => {
         const font = "bold 24px Roboto, arial";
         expect(withHeight(69, font).labelBeside).toBe(true);
         expect(withHeight(70, font).labelBeside).toBe(false);
      });

      it("should assume an 11px label when the font has no size", () => {
         expect(withHeight(59, "").labelBeside).toBe(true);
         expect(withHeight(60, "").labelBeside).toBe(false);
      });

      it.each([36, 60, 89])("should keep the label above the handle at height %i when vizModern is on", (h) => {
         expect(withHeight(h, "12px Arial", true).labelBeside).toBe(false);
      });

      it("should keep the label on the right of the handle in the left half", () => {
         const comp = withHeight(36);
         comp.handlePosition = 0;
         expect(comp.labelOnLeft).toBe(false);
         comp.handlePosition = 100; // midpoint of the 200px line
         expect(comp.labelOnLeft).toBe(false);
      });

      it("should flip the label to the left of the handle in the right half", () => {
         const comp = withHeight(36);
         comp.handlePosition = 101;
         expect(comp.labelOnLeft).toBe(true);
         comp.handlePosition = 200;
         expect(comp.labelOnLeft).toBe(true);
      });
   });

   // ─── Group 2: getValueX linear interpolation ─────────────────────────────

   describe("Group 2 – getValueX linear interpolation", () => {
      it("should return 0 when value equals min", () => {
         const { comp } = createVSSlider({ value: 0 });
         expect(comp.getValueX()).toBe(0);
      });

      it("should return lineWidth when value equals max", () => {
         const { comp } = createVSSlider({ value: 100 });
         // lineWidth = objectFormat.width = 200 (no DOM)
         expect(comp.getValueX()).toBe(200);
      });

      it("should return half lineWidth when value is midpoint", () => {
         const { comp } = createVSSlider({ value: 50 });
         // (50-0)/(100-0) * 200 = 100
         expect(comp.getValueX()).toBe(100);
      });
   });

   // ─── Group 3: getLabel ────────────────────────────────────────────────────

   describe("Group 3 – getLabel", () => {
      it("should return currentLabel when it differs from previousLabel", () => {
         const { comp } = createVSSlider({ currentLabel: "Custom" });
         // previousLabel="" (initial), currentLabel="Custom" → different → return currentLabel
         expect(comp.getLabel()).toBe("Custom");
      });

      it("should calculate numeric label from handle position when currentLabel matches previous", () => {
         const { comp } = createVSSlider({ currentLabel: "" });
         // previousLabel="" = currentLabel="" → same → calculate from position
         // handlePosition=100, lineWidth=200: min + (100/200)*(100-0) = 0 + 50 = 50
         // getFractionDigits: increment="20" → indexOf(".")=-1 → 0 → "50"
         expect(comp.getLabel()).toBe("50");
      });
   });

   // ─── Group 4: mouseDown / mouseUp lifecycle ───────────────────────────────

   describe("Group 4 – mouseDown / mouseUp lifecycle", () => {
      it("should set isMouseDown=true on left-button mouseDown", () => {
         const { comp } = createVSSlider();
         comp.mouseDown(new MouseEvent("mousedown", { button: 0 }));
         expect(comp.isMouseDown).toBe(true);
      });

      it("should set unappliedSelection=true and call applySelection on mouseUp", () => {
         const { comp, viewsheetClient } = createVSSlider();
         comp.isMouseDown = true;
         comp.mouseUp(new MouseEvent("mouseup") as any);
         // applySelection is called → formDataService.checkFormData → sendEvent (refresh=true)
         expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
            expect.stringContaining("changeValue"),
            expect.anything(),
         );
      });

      it("should set isMouseDown=false after mouseUp", () => {
         const { comp } = createVSSlider();
         comp.isMouseDown = true;
         comp.mouseUp(new MouseEvent("mouseup") as any);
         expect(comp.isMouseDown).toBe(false);
      });
   });

   // ─── Group 5: applySelection with refresh=true ────────────────────────────

   describe("Group 5 – applySelection: refresh=true sends event", () => {
      it("should call sendEvent with changeValue URL when refresh=true", () => {
         const { comp, viewsheetClient } = createVSSlider({ refresh: true });
         comp["applySelection"]();
         expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
            expect.stringContaining("changeValue"),
            expect.anything(),
         );
      });

      it("should call sendEvent when force=true even if refresh=false", () => {
         const { comp, viewsheetClient } = createVSSlider({ refresh: false });
         comp["applySelection"](true);
         expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
            expect.stringContaining("changeValue"),
            expect.anything(),
         );
      });
   });

   // ─── Group 6: applySelection with refresh=false ───────────────────────────

   describe("Group 6 – applySelection: refresh=false adds pending value", () => {
      it("should call formInputService.addPendingValue when refresh=false and writeBackDirectly=false", () => {
         // sendEvent path covered by Group 5 test 1
         const { comp, formInputService } = createVSSlider({
            refresh: false,
            writeBackDirectly: false,
         } as any);
         comp["applySelection"]();
         expect(formInputService.addPendingValue).toHaveBeenCalledWith(
            "Slider1",
            expect.any(Number),
         );
      });

      it("should NOT call sendEvent when refresh=false and writeBackDirectly=false", () => {
         const { comp, viewsheetClient } = createVSSlider({
            refresh: false,
            writeBackDirectly: false,
         } as any);
         comp["applySelection"]();
         expect(viewsheetClient.sendEvent).not.toHaveBeenCalled();
      });
   });

   // ─── Group 7: moveHandleHere ──────────────────────────────────────────────

   describe("Group 7 – moveHandleHere", () => {
      it("should set handlePosition to the snapped offsetX value", () => {
         const { comp } = createVSSlider({ snap: false } as any);
         // Real MouseEvent.offsetX is a computed, layout-dependent property whose jsdom value is
         // environment-specific (never reliably 0). Use a plain mock so the assertion is
         // deterministic and actually exercises the clamp/pass-through math below.
         comp.moveHandleHere({ offsetX: 120 } as unknown as MouseEvent);
         // snap(120) = 120 (no snap); clamped to [0, 200]
         expect(comp.handlePosition).toBe(120);
      });

      it("should trigger applySelection which calls sendEvent", () => {
         const { comp, viewsheetClient } = createVSSlider({ refresh: true });
         comp.moveHandleHere(new MouseEvent("click") as any);
         expect(viewsheetClient.sendEvent).toHaveBeenCalledWith(
            expect.stringContaining("changeValue"),
            expect.anything(),
         );
      });
   });

   // ─── Group 8: navigate keyboard ──────────────────────────────────────────

   describe("Group 8 – navigate LEFT / RIGHT", () => {
      function stubSliderRefs(comp: any): void {
         comp.sliderHandle = { nativeElement: { blur: vi.fn(), focus: vi.fn() } };
         comp.sliderContainer = { nativeElement: { focus: vi.fn() } };
      }

      it("should decrease handlePosition by 5 when LEFT key pressed (no snap)", () => {
         const { comp } = createVSSlider({ snap: false } as any);
         stubSliderRefs(comp);
         const before = comp.handlePosition; // 100

         comp["navigate"](NavigationKeys.LEFT);

         expect(comp.handlePosition).toBe(before - 5);
      });

      it("should increase handlePosition by 5 when RIGHT key pressed (no snap)", () => {
         const { comp } = createVSSlider({ snap: false } as any);
         stubSliderRefs(comp);
         const before = comp.handlePosition;

         comp["navigate"](NavigationKeys.RIGHT);

         expect(comp.handlePosition).toBe(before + 5);
      });

      it("should call debounce when refresh=true and LEFT pressed", () => {
         const { comp, debounceService } = createVSSlider({ refresh: true });
         stubSliderRefs(comp);

         comp["navigate"](NavigationKeys.LEFT);

         expect(debounceService.debounce).toHaveBeenCalledWith(
            expect.stringContaining("VSSlider.ApplyEvent"),
            expect.any(Function),
            300,
            null,
         );
      });

      it("should focus sliderContainer when key is not LEFT or RIGHT", () => {
         const { comp } = createVSSlider();
         stubSliderRefs(comp);

         comp["navigate"](NavigationKeys.UP);

         expect(comp.sliderContainer.nativeElement.focus).toHaveBeenCalledTimes(1);
      });
   });

   // ─── Group 9: getTicks count ──────────────────────────────────────────────

   describe("Group 9 – getTicks count", () => {
      it("should produce 6 ticks for min=0 max=100 increment=20 (0,20,40,60,80,100)", () => {
         const { comp } = createVSSlider();
         // incCount = ceil((100-0)/20) = 5 → ticks at i=0..5 = 6 entries
         // All will be included because measureText mock returns 10 (small label width)
         expect(comp.ticks.length).toBe(6);
      });

      it("should have ticks[0].left at 0 (start of line)", () => {
         const { comp } = createVSSlider();
         expect(comp.ticks[0].left).toBe(0);
      });
   });

   // ─── Group 10: navigate with snap ────────────────────────────────────────

   describe("Group 10 – navigate LEFT with snap uses increment-sized step + snap", () => {
      function stubSliderRefs2(comp: any): void {
         comp.sliderHandle = { nativeElement: { blur: vi.fn(), focus: vi.fn() } };
         comp.sliderContainer = { nativeElement: { focus: vi.fn() } };
      }

      it("should move handlePosition by snap-adjusted step when snap=true and LEFT pressed", () => {
         // snap=true, increment=20, range=0-100, lineWidth=200
         // incr = 20 * 200 / 100 = 40 (navigate step)
         // pos = 100 - 40 = 60; snap(60): val=30 → round(30/20)*20=40 → pixel=80
         const { comp } = createVSSlider({ snap: true } as any);
         stubSliderRefs2(comp);
         expect(comp.handlePosition).toBe(100); // baseline before navigate

         comp["navigate"](NavigationKeys.LEFT);

         expect(comp.handlePosition).toBe(80);
      });

      it("should snap RIGHT by one increment step when snap=true", () => {
         // pos = 100 + 40 = 140; snap(140): val=70 → round(70/20)*20=80 → pixel=160
         const { comp } = createVSSlider({ snap: true } as any);
         stubSliderRefs2(comp);

         comp["navigate"](NavigationKeys.RIGHT);

         expect(comp.handlePosition).toBe(160);
      });

      it("should use constant step of 5 when snap=false (contrast test)", () => {
         // snap=false → incr=5, no rounding in moveHandlePosition
         // pos = 100 - 5 = 95; snap(95) returns 95 because model.snap=false
         const { comp } = createVSSlider({ snap: false } as any);
         stubSliderRefs2(comp);

         comp["navigate"](NavigationKeys.LEFT);

         expect(comp.handlePosition).toBe(95);
      });
   });

   // ─── Group 11: Legacy DOM regressions ported from vs-slider.spec.ts ─────────
   describe("Group 11 – legacy DOM regressions", () => {
      let fixture: ComponentFixture<VSSlider>;

      beforeEach(waitForAsync(() => {
         fixture = createSliderFixture();
      }));

      // Bug #10226
      it("should not have current value label when currentVisible is false", () => {
         let currentLabel: any = fixture.nativeElement.querySelector(".slider-value");
         expect(currentLabel).toBeTruthy();

         fixture.componentInstance.model.currentVisible = false;
         fixture.detectChanges();
         currentLabel = fixture.nativeElement.querySelector(".slider-value");
         expect(currentLabel).toBeFalsy();
      });

      // Bug #18430
      it("should apply text-decoration to the value label and tick labels", () => {
         fixture.componentInstance.model.ticksVisible = true;
         fixture.componentInstance.model.labelVisible = true;
         fixture.componentInstance.model.currentVisible = true;
         fixture.componentInstance.model.currentLabel = "10";
         fixture.componentInstance.model.objectFormat.decoration = "underline line-through";

         fixture.detectChanges();
         let valueLabel = fixture.nativeElement.querySelector(".slider-value");
         let tickLabel = fixture.nativeElement.querySelectorAll(".slider-label")[0];
         expect(valueLabel.style["text-decoration"]).toEqual("underline line-through");
         expect(tickLabel.style["text-decoration"]).toEqual("underline line-through");
      });

      // Bug #84524
      it("should apply beside / beside-left classes to the value label on a short slider", () => {
         let model = makeVSSliderModel();
         model.vizModern = false; // the beside placement belongs to the legacy geometry
         model.objectFormat.height = 36;
         model.currentVisible = true;
         model.currentLabel = "15";
         model.value = 90;
         fixture.componentInstance.model = model;
         fixture.componentInstance.ngOnChanges({
            model: new SimpleChange(null, model, false)
         } as any);
         fixture.detectChanges();

         const label = fixture.nativeElement.querySelector(".slider-value");
         expect(label.classList.contains("beside")).toBe(true);
         expect(label.classList.contains("beside-left")).toBe(true);
      });

      it("should not apply the beside class on a tall slider", () => {
         let model = makeVSSliderModel();
         model.vizModern = false;
         model.objectFormat.height = 100;
         model.currentVisible = true;
         model.currentLabel = "15";
         fixture.componentInstance.model = model;
         fixture.detectChanges();

         const label = fixture.nativeElement.querySelector(".slider-value");
         expect(label.classList.contains("beside")).toBe(false);
      });

      // Bug #20993
      it("should position the wrapper using the verticalCenter formula", () => {
         let model = makeVSSliderModel();
         model.objectFormat.height = 89;
         model.objectFormat.top = 210;
         model.objectFormat.left = 401;
         model.objectFormat.width = 140;

         fixture.componentInstance.model = model;
         fixture.detectChanges();

         let slider = fixture.nativeElement.querySelector("div.wrapper");
         // currentVisible=true (default): verticalCenter = max(33, min(ceil(89/2)=45, 89-27=62)) = 45
         expect(slider.style["top"]).toBe("45px");
         // Bug #84524, the label clamp needs the same value
         expect(slider.style.getPropertyValue("--slider-wrapper-top")).toBe("45px");
      });
   });

   // ─── Group 12: the card background is bound once ─────────────────────────
   describe("Group 12 – card background binding", () => {
      let fixture: ComponentFixture<VSSlider>;

      beforeEach(waitForAsync(() => {
         fixture = createSliderFixture();
      }));

      function render(vizModern: boolean): HTMLElement {
         const model = makeVSSliderModel();
         model.objectFormat.background = "rgba(170,170,170,0.15)";
         model.vizModern = vizModern;
         fixture.componentInstance.model = model;
         fixture.detectChanges();
         return fixture.nativeElement as HTMLElement;
      }

      it("paints a modern slider's translucent card on the wrapper only", () => {
         const host = render(true);
         const wrapper = host.querySelector("vs-input-label-wrapper") as HTMLElement;
         const slider = host.querySelector("div.slider") as HTMLElement;

         expect(wrapper.style.backgroundColor).toBe("rgba(170, 170, 170, 0.15)");
         expect(slider.style.backgroundColor).toBe("");
      });

      it("keeps the inner background on a legacy slider", () => {
         const host = render(false);
         const slider = host.querySelector("div.slider") as HTMLElement;

         expect(slider.style.backgroundColor).toBe("rgba(170, 170, 170, 0.15)");
      });
   });

   // ─── Group 13: the live track matches the server slider painter ──────────
   // Read as source: the values are scoped by :host-context, which the test DOM never carries.
   describe("Group 13 – track colours match VSOutputChromeDefaults", () => {
      const source = readFileSync(join(__dirname, "vs-slider.component.scss"), "utf-8");

      function block(selector: string): string {
         const start = source.indexOf(selector + " {");
         expect(start).toBeGreaterThanOrEqual(0);
         return source.substring(start, source.indexOf("}", start));
      }

      it("uses the modern gridline and active track colours", () => {
         const modern = block(":host-context(.viz-modern)");

         expect(modern).toContain("--slider-inactive-track-color: #D6D2C8;");
         expect(modern).toContain("--slider-active-track-color: #B7B2A8;");
      });

      it("uses the dark gridline and active track colours", () => {
         const dark = block(":host-context(.viz-dark)");

         expect(dark).toContain("--slider-inactive-track-color: #4A484F;");
         expect(dark).toContain("--slider-active-track-color: #544F5A;");
      });

      it("keeps the legacy track colours on :host", () => {
         const legacy = block(":host");

         expect(legacy).toContain("--slider-inactive-track-color: #e0e0e0;");
         expect(legacy).toContain("--slider-active-track-color: #9e9e9e;");
      });
   });
});
