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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { FormsModule } from "@angular/forms";
import { StaticSizePane } from "./static-size-pane.component";
import { BindingSizePane } from "./binding-size-pane.component";
import { CombinedSizePane } from "./combined-size-pane.component";
import { StaticSizeEditor } from "./static-size-editor.component";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";

// Issue #82409: Size pop-ups of the chart binding editor. Expected values are taken from the
// issue (criteria rows C*, D*, T* in the test names), not from the code under test.

const STATIC = "inetsoft.web.binding.model.graph.aesthetic.StaticSizeModel";
const LINEAR = "inetsoft.web.binding.model.graph.aesthetic.SizeFrameModel";

// In unit tests the server-side _#(...) substitution does not run, so "Auto" and "Size" from
// TypeScript keep their _#(js:...) wrappers.
const AUTO_JS = "_#(js:Auto)";
const SIZE_JS = "_#(js:Size)";
const AUTO = /Auto/;

function staticFrame(size: number, changed: boolean): any {
   return { clazz: STATIC, size, changed, smallest: 1, largest: 30 };
}

// jsdom has no canvas; the slider measures tick labels with one. Restored after each test.
let getContextSpy: any;

// The #82409 look is the modern shell's (org-level Modern Visualization switch, body.viz-shell).
// The classic block at the end removes the class again.
beforeEach(() => {
   document.body.classList.add("viz-shell");
   getContextSpy = vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: (text: string) => ({ width: text.length * 6 }),
      // the classic several-measures rows paint a size-cell canvas
      clearRect: vi.fn(),
      fillRect: vi.fn(),
      drawImage: vi.fn()
   } as any);
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   getContextSpy.mockRestore();
});

function expectModernContainer(root: HTMLElement): void {
   expect(root.querySelector(".sp-root.szp-root")).not.toBeNull();
   expect(root.querySelector(".popup-editor__container")).toBeNull();
   expect(root.querySelector(".popup-editor__button-group")).toBeNull();
   expect(root.querySelector(".container, .row, .col, .col-auto")).toBeNull();
   expect(root.querySelector("[style*='display:table'], [style*='display: table']")).toBeNull();
}

describe("Size pop-ups (#82409)", () => {
   describe("static size pane", () => {
      let fixture: ComponentFixture<StaticSizePane>;
      let frame: any;
      let sizeChanged: any[];

      async function create(autoOnly: boolean = false, f: any = staticFrame(9, true)) {
         TestBed.configureTestingModule({ imports: [FormsModule, StaticSizePane] });
         fixture = TestBed.createComponent(StaticSizePane);
         frame = f;
         fixture.componentInstance.frameModel = frame;
         fixture.componentInstance.autoOnly = autoOnly;
         sizeChanged = [];
         fixture.componentInstance.sizeChanged.subscribe(v => sizeChanged.push(v));
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      }

      const el = (sel: string) => fixture.nativeElement.querySelector(sel) as HTMLElement;
      const handle = () => el(".slider-handle");

      it("C1: uses the shell container, no legacy container, table or grid", async () => {
         await create();
         expectModernContainer(fixture.nativeElement);
      });

      it("D21/D15: Auto is a checkbox wrapped by its row label, before the slider handle", async () => {
         await create();
         const label = el("label.szp-auto");
         expect(label).not.toBeNull();
         expect(label.querySelector("input#auto.form-check-input[type=checkbox]")).not.toBeNull();
         expect(label.textContent).toContain("Auto");

         const tabbable = Array.from<HTMLElement>(
            fixture.nativeElement.querySelectorAll("input, [tabindex='0']"));
         expect(tabbable.map(e => e.id || e.className.split(" ")[0]))
            .toEqual(["auto", "slider-handle"]);
      });

      it("D4/D22: keeps data-test=sizeSlider; the end labels are aria-hidden spans", async () => {
         await create();
         expect(el("slider[data-test=sizeSlider]")).not.toBeNull();
         const ends = el(".szp-ends");
         expect(ends.getAttribute("aria-hidden")).toBe("true");
         expect(Array.from(ends.querySelectorAll("span")).map(s => s.textContent.trim()))
            .toEqual(["_#(Smallest)", "_#(Largest)"]);
         expect(ends.querySelector("label")).toBeNull();
      });

      it("C13: an explicit size shows an enabled slider with min 1, max 30 and the size", async () => {
         await create();
         expect(el(".slider.disabled")).toBeNull();
         expect(handle().getAttribute("tabindex")).toBe("0");
         expect(handle().getAttribute("aria-valuemin")).toBe("1");
         expect(handle().getAttribute("aria-valuemax")).toBe("30");
         expect(handle().getAttribute("aria-valuenow")).toBe("9");
         expect(el(".slider-value").textContent.trim()).toBe("9");
         expect(el(".szp-ends--disabled")).toBeNull();
      });

      it("C18a-c: ticking Auto disables the slider and shows Auto before the server answers", async () => {
         await create();
         const auto = el("#auto") as HTMLInputElement;
         auto.click();
         fixture.detectChanges();

         // the frame is already Auto and one submit is requested; no new frame arrived
         expect(frame.changed).toBe(false);
         expect(sizeChanged).toEqual([true]);

         expect(el(".slider.disabled.slider--override")).not.toBeNull();
         expect(el(".slider-value").textContent.trim()).toMatch(AUTO);
         expect(handle().getAttribute("tabindex")).toBe("-1");
         expect(handle().getAttribute("aria-disabled")).toBe("true");
         expect(handle().getAttribute("aria-valuetext")).toMatch(AUTO);
         expect(el(".szp-ends.szp-ends--disabled")).not.toBeNull();
         expect(el(".szp-auto").className).not.toContain("disabled");
      });

      it("C19a/C19b: while Auto is ticked keys change nothing and Auto stays ticked", async () => {
         await create(false, staticFrame(1, false));
         const auto = el("#auto") as HTMLInputElement;
         expect(auto.checked).toBe(true);

         handle().dispatchEvent(new KeyboardEvent("keydown", { key: "End", bubbles: true }));
         handle().dispatchEvent(new KeyboardEvent("keyup", { key: "End", bubbles: true }));
         fixture.detectChanges();

         expect(frame.size).toBe(1);
         expect(frame.changed).toBe(false);
         expect(sizeChanged).toEqual([]);
         expect(auto.checked).toBe(true);
      });

      it("C20: unticking Auto enables the slider at the returned size", async () => {
         await create(false, staticFrame(1, false));
         (el("#auto") as HTMLInputElement).click();
         fixture.detectChanges();

         expect(frame.changed).toBe(true);
         expect(el(".slider.disabled")).toBeNull();
         expect(el(".slider--override")).toBeNull();
         expect(handle().getAttribute("tabindex")).toBe("0");
         expect(el(".slider-value").textContent.trim()).toBe("1");
      });

      it("C14/C25: a key on the handle writes the integer size, submits on release", async () => {
         await create();
         handle().dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowRight", bubbles: true }));
         expect(frame.size).toBe(10);
         expect(frame.changed).toBe(true);
         expect(sizeChanged).toEqual([]);

         handle().dispatchEvent(new KeyboardEvent("keyup", { key: "ArrowRight", bubbles: true }));
         expect(sizeChanged).toEqual([true]);
      });

      it("D16/D17: autoOnly disables the checkbox and the slider and shows Auto", async () => {
         await create(true);
         expect((el("#auto") as HTMLInputElement).disabled).toBe(true);
         expect(el(".slider.disabled.slider--override")).not.toBeNull();
         expect(el(".slider-value").textContent.trim()).toMatch(AUTO);
      });
   });

   describe("bound size pane", () => {
      let fixture: ComponentFixture<BindingSizePane>;

      function create(singleValue: boolean) {
         TestBed.configureTestingModule({ imports: [BindingSizePane] });
         fixture = TestBed.createComponent(BindingSizePane);
         fixture.componentInstance.frameModel = <any> { clazz: LINEAR, smallest: 1, largest: 15 };
         fixture.componentInstance.singleValue = singleValue;
         fixture.detectChanges();
      }

      it("C1: uses the shell container, no legacy container or inline table", () => {
         create(false);
         expectModernContainer(fixture.nativeElement);
      });

      it("C21: a labelled Apply btn-primary in .sp-footer keeps title=Apply and emits apply(false)", () => {
         create(false);
         const applied: any[] = [];
         fixture.componentInstance.apply.subscribe(v => applied.push(v));
         const buttons = fixture.nativeElement.querySelectorAll(".sp-footer button");
         expect(buttons.length).toBe(1);
         const apply = buttons[0] as HTMLButtonElement;
         expect(apply.type).toBe("button");
         expect(apply.classList).toContain("btn");
         expect(apply.classList).toContain("btn-primary");
         expect(apply.getAttribute("title")).toBe("_#(Apply)");
         expect(apply.textContent.trim()).toBe("_#(Apply)");
         expect(fixture.nativeElement.querySelector(".submit-icon")).toBeNull();

         apply.click();
         expect(applied).toEqual([false]);
      });

      it("D15: tab order is left handle, right handle, Apply", () => {
         create(false);
         const tabbable = Array.from<HTMLElement>(
            fixture.nativeElement.querySelectorAll("[tabindex='0'], button"));
         expect(tabbable.map(e => e.getAttribute("aria-label") || e.textContent.trim()))
            .toEqual(["_#(Smallest size)", "_#(Largest size)", "_#(Apply)"]);
      });

      it("D23/C25: range keys write the frame's smallest and largest as integers", () => {
         create(false);
         const [left, right] = fixture.nativeElement.querySelectorAll(".slider-handle");
         left.dispatchEvent(new KeyboardEvent("keydown", { key: "ArrowRight", bubbles: true }));
         right.dispatchEvent(new KeyboardEvent("keydown", { key: "PageUp", bubbles: true }));
         fixture.detectChanges();

         const frame = <any> fixture.componentInstance.frameModel;
         expect(frame.smallest).toBe(2);
         expect(frame.largest).toBe(20);
         expect(frame.changed).toBe(true);
         expect(fixture.nativeElement.querySelector(".slider-value").textContent.trim())
            .toBe("2" + String.fromCharCode(0x2013) + "20");
      });

      it("C21: the single-value (interval) form has the same footer and a slider", () => {
         create(true);
         expect(fixture.nativeElement.querySelector("slider")).not.toBeNull();
         expect(fixture.nativeElement.querySelector("range-slider")).toBeNull();
         expect(fixture.nativeElement.querySelectorAll(".sp-footer button.btn-primary").length)
            .toBe(1);
      });
   });

   describe("several-measures pane", () => {
      let fixture: ComponentFixture<CombinedSizePane>;
      let refs: any[];

      beforeEach(() => {
         TestBed.configureTestingModule({ imports: [CombinedSizePane] });
         fixture = TestBed.createComponent(CombinedSizePane);
         refs = [
            { fullName: "Sum(a)", view: "Sum(Median Income)", sizeFrame: staticFrame(9, true) },
            { fullName: "Sum(b)", view: "Sum(Degree Pct)", sizeFrame: staticFrame(1, false) }
         ];
         fixture.componentInstance.chartRefs = refs;
         fixture.detectChanges();
      });

      const rows = () => Array.from<HTMLElement>(
         fixture.nativeElement.querySelectorAll(".szp-list static-size-editor.szp-row"));
      const triggers = () => Array.from<HTMLButtonElement>(
         fixture.nativeElement.querySelectorAll("button.sp-btn.dropdown-toggle.szp-trigger"));

      it("C1: uses the shell container, no legacy container or Bootstrap grid", () => {
         expectModernContainer(fixture.nativeElement);
      });

      it("C22: one row per measure; names without ':' and with a title", () => {
         expect(rows().length).toBe(2);
         const names = rows().map(r => r.querySelector(".szp-name") as HTMLElement);
         expect(names.map(n => n.textContent.trim())).toEqual(["Sum(Median Income)", "Sum(Degree Pct)"]);
         expect(names.map(n => n.getAttribute("title"))).toEqual(["Sum(Median Income)", "Sum(Degree Pct)"]);
         expect(names.filter(n => n.textContent.trim().endsWith(":")).length).toBe(0);
      });

      it("C22/D18: a Done btn-primary footer outside the scrolling list emits apply(false)", () => {
         const applied: any[] = [];
         fixture.componentInstance.apply.subscribe(v => applied.push(v));
         const done = fixture.nativeElement.querySelector(".szp-root > .sp-footer > button.btn.btn-primary");
         expect(done).not.toBeNull();
         expect(done.textContent.trim()).toBe("_#(Done)");
         expect(fixture.nativeElement.querySelector(".szp-list .sp-footer")).toBeNull();

         done.click();
         expect(applied).toEqual([false]);
      });

      it("C23a/C23c/T9: row buttons read the size or Auto, with matching aria labels", () => {
         const t = triggers();
         expect(t.length).toBe(2);
         expect(t.map(b => b.type)).toEqual(["button", "button"]);
         expect(t.map(b => b.querySelector(".szp-trigger__value").textContent.trim()))
            .toEqual(["9", AUTO_JS]);
         expect(t[0].getAttribute("aria-label")).toBe(SIZE_JS + ": 9");
         expect(t[1].getAttribute("aria-label")).toBe(SIZE_JS + ": " + AUTO_JS);
         expect(t.map(b => b.getAttribute("aria-haspopup"))).toEqual(["true", "true"]);
         expect(t.map(b => b.getAttribute("aria-expanded"))).toEqual(["false", "false"]);
         expect(fixture.nativeElement.querySelector("size-cell, canvas")).toBeNull();
      });

      it("C23b/T9: every button holds a hidden Auto sizer in the value's grid cell", () => {
         for(const b of triggers()) {
            const cell = b.querySelector(".szp-trigger__cell");
            const sizer = cell.querySelector(":scope > .szp-trigger__sizer");
            expect(sizer).not.toBeNull();
            expect(sizer.getAttribute("aria-hidden")).toBe("true");
            expect(sizer.textContent.trim()).toBe("_#(Auto)");
            expect(cell.querySelector(":scope > .szp-trigger__value")).not.toBeNull();
         }
      });

      it("C24/C23c: the nested pop-up opens below the button; aria-expanded follows openChange", () => {
         const dirs = fixture.debugElement.queryAll(By.directive(FixedDropdownDirective))
            .map(d => d.injector.get(FixedDropdownDirective));
         expect(dirs.length).toBe(2);
         expect(dirs.map(d => d.dropdownPlacement)).toEqual(["bottom", "bottom"]);
         expect(dirs.map(d => d.autoClose)).toEqual([false, false]);

         dirs[0].openChange.emit(true);
         fixture.detectChanges();
         expect(triggers()[0].getAttribute("aria-expanded")).toBe("true");
         expect(triggers()[0].classList).toContain("szp-trigger--open");

         dirs[0].openChange.emit(false);
         fixture.detectChanges();
         expect(triggers()[0].getAttribute("aria-expanded")).toBe("false");
      });

      // replaces the size-cell repaint check of #77017 for the row button
      it("T3: a size changed in place and a static <-> linear frame swap update the button", () => {
         const editor = fixture.debugElement.queryAll(By.directive(StaticSizeEditor))[0];
         refs[0].sizeFrame.size = 12;
         fixture.detectChanges();
         expect(triggers()[0].querySelector(".szp-trigger__value").textContent.trim()).toBe("12");

         editor.componentInstance.sframe = <any> { clazz: LINEAR, smallest: 1, largest: 30 };
         fixture.detectChanges();
         expect(triggers()[0].querySelector(".szp-trigger__value")).toBeNull();
         expect(triggers()[0].querySelector("img.szp-trigger__icon").getAttribute("src"))
            .toBe("assets/size_linear.png");
         expect(triggers()[0].getAttribute("aria-label")).toBe(SIZE_JS);

         editor.componentInstance.sframe = staticFrame(5, true);
         fixture.detectChanges();
         expect(triggers()[0].querySelector(".szp-trigger__value").textContent.trim()).toBe("5");
         expect(triggers()[0].querySelector("img")).toBeNull();
      });
   });
});

// Operator decision of #82409: with the organization's Modern Visualization switch off (no
// body.viz-shell) the Size pop-ups keep the main branch markup, the way #82528 keeps the Shape
// pop-ups. Expected markup is the pre-#82409 templates.
describe("Size pop-ups, classic (modern switch off)", () => {
   beforeEach(() => document.body.classList.remove("viz-shell"));

   function expectClassicContainer(root: HTMLElement): void {
      expect(root.querySelector(".popup-editor__container")).not.toBeNull();
      expect(root.querySelector(".sp-root, .szp-root, .sp-footer")).toBeNull();
   }

   describe("static size pane", () => {
      let fixture: ComponentFixture<StaticSizePane>;
      let sizeChanged: any[];

      async function create(autoOnly: boolean = false, f: any = staticFrame(9, true)) {
         TestBed.configureTestingModule({ imports: [FormsModule, StaticSizePane] });
         fixture = TestBed.createComponent(StaticSizePane);
         fixture.componentInstance.frameModel = f;
         fixture.componentInstance.autoOnly = autoOnly;
         sizeChanged = [];
         fixture.componentInstance.sizeChanged.subscribe(v => sizeChanged.push(v));
         fixture.detectChanges();
         await fixture.whenStable();
         fixture.detectChanges();
      }

      const el = (sel: string) => fixture.nativeElement.querySelector(sel) as HTMLElement;

      it("keeps the main container, form-check Auto row, slider row and label row", async () => {
         await create();
         expectClassicContainer(fixture.nativeElement);
         expect(el(".form-check > input#auto.form-check-input[type=checkbox]")).not.toBeNull();
         expect(el("label.form-check-label[for=auto]").textContent.trim()).toBe("_#(Auto)");
         expect(el(".slider-container > slider[data-test=sizeSlider]")).not.toBeNull();
         expect(Array.from<HTMLElement>(
            fixture.nativeElement.querySelectorAll(".slider-label-container > label"))
            .map(l => l.textContent.trim())).toEqual(["_#(Smallest)", "_#(Largest)"]);
      });

      it("keeps the main slider: 270px, no slider role or tab stop, value under the handle", async () => {
         await create();
         expect(el(".slider").style.width).toBe("270px");
         const handle = el(".slider-handle");
         expect(handle.getAttribute("role")).toBeNull();
         expect(handle.getAttribute("tabindex")).toBeNull();
         expect(el(".slider-value").textContent.trim()).toBe("9");
         expect(el(".slider-value").style.left).toBe(handle.style.left);
      });

      it("ticking Auto submits but leaves the slider enabled with its value (main behaviour)", async () => {
         await create();
         (el("#auto") as HTMLInputElement).click();
         fixture.detectChanges();
         expect(sizeChanged).toEqual([true]);
         expect(el(".slider.disabled")).toBeNull();
         expect(el(".slider--override")).toBeNull();
         expect(el(".slider-value").textContent.trim()).toBe("9");
      });

      it("autoOnly disables the checkbox and the slider", async () => {
         await create(true);
         expect((el("#auto") as HTMLInputElement).disabled).toBe(true);
         expect(el(".slider.disabled")).not.toBeNull();
         expect(el(".slider--override")).toBeNull();
      });
   });

   describe("bound size pane", () => {
      let fixture: ComponentFixture<BindingSizePane>;

      function create(singleValue: boolean) {
         TestBed.configureTestingModule({ imports: [BindingSizePane] });
         fixture = TestBed.createComponent(BindingSizePane);
         fixture.componentInstance.frameModel = <any> { clazz: LINEAR, smallest: 1, largest: 15 };
         fixture.componentInstance.singleValue = singleValue;
         fixture.detectChanges();
      }

      it("keeps the icon Apply button that emits apply(false), and no labelled footer", () => {
         create(false);
         expectClassicContainer(fixture.nativeElement);
         const applied: any[] = [];
         fixture.componentInstance.apply.subscribe(v => applied.push(v));
         const apply = fixture.nativeElement.querySelector(
            ".popup-editor__button-group > button.popup-editor__button") as HTMLButtonElement;
         expect(apply.getAttribute("title")).toBe("_#(Apply)");
         expect(apply.querySelector("i.submit-icon")).not.toBeNull();
         expect(apply.textContent.trim()).toBe("");

         apply.click();
         expect(applied).toEqual([false]);
      });

      it("keeps the main range slider: 270px, '..' range text, no slider roles", () => {
         create(false);
         const root = fixture.nativeElement as HTMLElement;
         expect((root.querySelector(".range-slider-container") as HTMLElement).style.width)
            .toBe("270px");
         expect(root.querySelector(".slider-value").textContent.trim()).toBe("1..15");
         expect(root.querySelectorAll("[role=slider], [tabindex]").length).toBe(0);
         expect(Array.from(root.querySelectorAll("label")).map(l => l.textContent.trim()))
            .toEqual(["_#(Smallest)", "_#(Largest)"]);
      });

      it("the single-value form keeps the main slider in the same container", () => {
         create(true);
         expectClassicContainer(fixture.nativeElement);
         expect(fixture.nativeElement.querySelector(".slider-container slider")).not.toBeNull();
         expect(fixture.nativeElement.querySelector("range-slider")).toBeNull();
      });
   });

   describe("several-measures pane", () => {
      let fixture: ComponentFixture<CombinedSizePane>;

      beforeEach(() => {
         TestBed.configureTestingModule({ imports: [CombinedSizePane] });
         fixture = TestBed.createComponent(CombinedSizePane);
         fixture.componentInstance.chartRefs = <any[]> [
            { fullName: "Sum(a)", view: "Sum(Median Income)", sizeFrame: staticFrame(9, true) },
            { fullName: "Sum(b)", view: "Sum(Degree Pct)", sizeFrame: staticFrame(1, false) }
         ];
         fixture.detectChanges();
      });

      it("keeps the icon Apply, the Bootstrap rows with 'name:' and a size-cell per row", () => {
         const root = fixture.nativeElement as HTMLElement;
         expectClassicContainer(root);
         const rows = Array.from(root.querySelectorAll(".container > .row.form-row-float-label"));
         expect(rows.length).toBe(2);
         expect(rows.map(r => r.querySelector(".text-style").textContent.trim()))
            .toEqual(["Sum(Median Income):", "Sum(Degree Pct):"]);
         expect(rows.map(r => r.querySelectorAll("static-size-editor size-cell").length))
            .toEqual([1, 1]);
         expect(root.querySelector("button.szp-trigger, .szp-name")).toBeNull();

         const applied: any[] = [];
         fixture.componentInstance.apply.subscribe(v => applied.push(v));
         const apply = root.querySelector(".popup-editor__button-group > button") as HTMLButtonElement;
         expect(apply.querySelector("i.submit-icon")).not.toBeNull();
         apply.click();
         expect(applied).toEqual([false]);
      });

      it("the size-cell opens the static size pop-up (autoClose off)", () => {
         const dirs = fixture.debugElement.queryAll(By.directive(FixedDropdownDirective));
         expect(dirs.map(d => d.nativeElement.tagName.toLowerCase()))
            .toEqual(["size-cell", "size-cell"]);
         expect(dirs.map(d => d.injector.get(FixedDropdownDirective).autoClose))
            .toEqual([false, false]);
      });
   });
});
