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
 * The Color shelf tile of the side panel (Bug #83489, criteria C2-C12, C14, C20, D-rows of the
 * issue): per-measure cells and count, tooltip, keyboard, states, Classic look. Expected values
 * are the issue's, not the code's. Geometry that needs layout is in the browser pass.
 */
import { render } from "@testing-library/angular";
import { of } from "rxjs";
import { DndService } from "../../../../common/dnd/dnd.service";
import { GraphTypes } from "../../../../common/graph-types";
import {
   CategoricalColorModel,
   GradientColorModel,
   StaticColorModel
} from "../../../../common/data/visual-frame-model";
import { TestUtils } from "../../../../common/test/test-utils";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { ModelService } from "../../../../widget/services/model.service";
import { FIELD_MC_PROVIDERS } from "./field-mc-test-helpers";
import { ColorFieldMc } from "./color-field-mc.component";
import {
   hover, installTileHygiene, key, measures, press, spyFormat, tipRows, tooltip, unhover
} from "./shelf-tile-test-helpers";

const EDIT = "_#(js:Edit Color)";

async function renderColor(bindingModel = TestUtils.createMockChartBindingModel(),
                           extra: Record<string, unknown> = {})
{
   const editorService = {
      changeChartAesthetic: vi.fn(),
      isDropPaneAccept: vi.fn().mockReturnValue(true),
      getDNDType: vi.fn().mockReturnValue(0),
      getCustomChartFrames: vi.fn().mockReturnValue(of([]))
   };
   const result = await render(ColorFieldMc, {
      providers: [
         ...FIELD_MC_PROVIDERS,
         { provide: ChartEditorService, useValue: editorService },
         { provide: DndService, useValue: {} },
         { provide: UIContextService, useValue: { isVS: () => false } },
         { provide: ModelService, useValue: { getModel: vi.fn().mockReturnValue(of([])), sendModel: vi.fn().mockReturnValue(of({ body: null })) } }
      ],
      componentProperties: { bindingModel, assemblyName: "Chart1", ...extra }
   });
   const tile = result.container.querySelector(".field-icon") as HTMLElement;
   return { ...result, editorService, bindingModel, tile };
}

function modelOf(n: number, names?: string[]): any {
   const bm: any = TestUtils.createMockChartBindingModel();
   bm.chartType = GraphTypes.CHART_BAR;
   bm.rtchartType = GraphTypes.CHART_BAR;
   bm.yfields = measures(n, "color", names);
   return bm;
}

/**
 * jsdom has no layout: the tile is a 32x32 box at (left, top), the tooltip 206x106, everything
 * else (the body, the tooltip container) a 1000x600 viewport.
 */
function mockRects(tile: HTMLElement, left: number, top: number) {
   const box = (l: number, t: number, w: number, h: number) =>
      ({ left: l, top: t, width: w, height: h, right: l + w, bottom: t + h, x: l, y: t, toJSON: () => ({}) });

   vi.spyOn(Element.prototype, "getBoundingClientRect").mockImplementation(function(this: Element) {
      return this === tile ? box(left, top, 32, 32) :
         this.tagName.toLowerCase() === "w-tooltip" ? box(0, 0, 206, 106) : box(0, 0, 1000, 600);
   });
}

/** Opens the pop-up from the keyboard and returns its root, after the view refreshed. */
async function keyboardOpen(tile: HTMLElement, fixture: any): Promise<HTMLElement> {
   press(tile, "Enter");
   await Promise.resolve();
   fixture.detectChanges();
   await new Promise(r => setTimeout(r, 5));

   return document.querySelector("[data-shelf-pane]") as HTMLElement;
}

/** Runs the fake clock past the tooltip's show delay (500 ms). */
function showTip(tile: HTMLElement) {
   vi.useFakeTimers();
   hover(tile);
   vi.advanceTimersByTime(600);
}

describe("Color shelf tile [#83489]", () => {
   installTileHygiene();

   describe("per-measure cells and count (C2a, C2d, C3a, D4-D6)", () => {
      it.each([[2, null], [3, "+1"], [5, "+3"], [20, "+18"], [30, "+28"]])(
         "N=%i draws two cells and the label %s", async(n, label) => {
            const { container } = await renderColor(modelOf(n));
            const cells = container.querySelectorAll(".shelf-tile__cell");

            expect(cells.length).toBe(2);
            expect(container.querySelectorAll(".visual-cell-container .visual-cell color-cell").length).toBe(2);
            const more = container.querySelector(".shelf-tile__more");

            if(label) {
               expect(more.textContent.trim()).toBe(label);
               expect(more.getAttribute("aria-hidden")).toBe("true");
            }
            else {
               expect(more).toBeNull();
            }
         });

      it.each([[2], [20]])("places the cells at left 1 and 16, top 3, at N=%i (C2c)", async(n) => {
         const { container } = await renderColor(modelOf(n));
         const cells = Array.from(container.querySelectorAll<HTMLElement>(".shelf-tile__cell"));

         expect(cells.map(c => [c.style.left, c.style.top])).toEqual([["1px", "3px"], ["16px", "3px"]]);
      });

      it("rings each swatch, sized 13x13, in the first two measures' colors in frame order (C2e, C5d)", async() => {
         const { container } = await renderColor(modelOf(3));
         const swatches = Array.from(container.querySelectorAll<HTMLElement>(".shelf-tile__cell .visual-cell"));

         expect(swatches.length).toBe(2);
         swatches.forEach(s => {
            expect(s.classList.contains("color-cell__ring")).toBe(true);
            expect(s.style.width).toBe("13px");
            expect(s.style.height).toBe("13px");
         });
         expect(swatches[0].style.backgroundColor).toBe("rgb(4, 144, 255)");
         expect(swatches[1].style.backgroundColor).toBe("rgb(255, 90, 53)");
      });

      it("never renders a .shelf-tile__* element for a single value (D6)", async() => {
         const bm = modelOf(1);
         bm.yfields[0].colorFrame.color = "#518db9";
         const { container } = await renderColor(bm);

         expect(container.querySelector("[class*='shelf-tile__']")).toBeNull();
         expect(container.querySelector("[data-test='colorIcon']")).toBeNull();
      });

      it("has no native title on the tile or the stack in per-measure state (D15)", async() => {
         const { container, tile } = await renderColor(modelOf(3));

         expect(tile.hasAttribute("title")).toBe(false);
         expect(container.querySelector(".visual-cell-container").hasAttribute("title")).toBe(false);
         expect(container.querySelectorAll("[title]").length).toBe(0);
      });
   });

   describe("tooltip (C6a-c, C7a, D18, D19)", () => {
      it("shows a header and one row per measure in frame order", async() => {
         const spy = spyFormat();
         const { tile } = await renderColor(modelOf(3));
         showTip(tile);

         expect(spy).toHaveBeenCalledWith("_#(js:shelf.tile.perMeasure)", [EDIT, 3]);
         expect(tooltip().querySelector(".shelf-tip__header").textContent)
            .toBe("_#(js:shelf.tile.perMeasure)[" + EDIT + "|3]");
         expect(tipRows()).toEqual(["Sum(m1)", "Sum(m2)", "Sum(m3)"]);
         // each row has a 10x10 ringed swatch
         const sw = tooltip().querySelectorAll<HTMLElement>(".shelf-tip__swatch .visual-cell");
         expect(sw.length).toBe(3);
         sw.forEach(s => {
            expect(s.classList.contains("color-cell__ring")).toBe(true);
            expect(s.style.width).toBe("10px");
         });
      });

      it("lists all 20 measures at N=20", async() => {
         const { tile } = await renderColor(modelOf(20));
         showTip(tile);

         expect(tooltip().querySelectorAll(".shelf-tip__swatch").length).toBe(20);
      });

      it.each([[31, 1], [32, 2]])("N=%i lists 30 rows and 'and %i more'", async(n, k) => {
         const spy = spyFormat();
         const { tile } = await renderColor(modelOf(n));
         showTip(tile);

         expect(spy).toHaveBeenCalledWith("_#(js:shelf.tile.moreMeasures)", [k]);
         expect(tooltip().querySelectorAll(".shelf-tip__swatch").length).toBe(30);
         const rows = tipRows();
         // 30 measures, then the "and k more" line
         expect(rows.length).toBe(31);
         expect(rows[29]).toBe("Sum(m30)");
         expect(rows[30]).toBe("_#(js:shelf.tile.moreMeasures)[" + k + "]");
      });

      it("renders a measure name with HTML characters as text (C7a)", async() => {
         const { tile } = await renderColor(modelOf(2, ["<b>x</b>", "Sum(m2)"]));
         showTip(tile);

         expect(tooltip().querySelector("b")).toBeNull();
         expect(tipRows()[0]).toBe("<b>x</b>");
      });

      it("falls back to the row number when framesMap and frames do not line up (D19)", async() => {
         const { fixture } = await renderColor(modelOf(2));
         const comp: any = fixture.componentInstance;
         comp.framesMap = [comp.framesMap[0]];

         expect(() => comp.computeTileRows()).not.toThrow();
         expect(comp.computeTileRows().map(r => r.name)).toEqual(["1", "2"]);
      });

      it("a waterfall with one measure is two cells, rows 'Sum(x)' and 'Sum(x) (Summary)', plain header", async() => {
         const spy = spyFormat();
         const bm = modelOf(1, ["Sum(x)"]);
         bm.chartType = GraphTypes.CHART_WATERFALL;
         bm.rtchartType = GraphTypes.CHART_WATERFALL;
         bm.waterfall = true;
         bm.yfields[0].summaryColorFrame = Object.assign(new StaticColorModel(), { color: "#000000" });
         const { container, tile } = await renderColor(bm);
         showTip(tile);

         expect(container.querySelectorAll(".shelf-tile__cell").length).toBe(2);
         expect(container.querySelector(".shelf-tile__more")).toBeNull();
         expect(tipRows()).toEqual(["Sum(x)", "Sum(x) (_#(js:Summary))"]);
         expect(tooltip().querySelector(".shelf-tip__header").textContent).toBe(EDIT);
         expect(spy).not.toHaveBeenCalledWith("_#(js:shelf.tile.perMeasure)", expect.anything());
      });

      it("a candle lists Up and Down under a plain header, with no count (D18)", async() => {
         const bm = modelOf(1, ["Sum(close)"]);
         bm.chartType = GraphTypes.CHART_CANDLE;
         bm.rtchartType = GraphTypes.CHART_CANDLE;
         bm.upColorFrame = Object.assign(new StaticColorModel(), { color: "#00aa00" });
         bm.downColorFrame = Object.assign(new StaticColorModel(), { color: "#aa0000" });
         const { container, tile } = await renderColor(bm);
         showTip(tile);

         expect(container.querySelector(".shelf-tile__more")).toBeNull();
         expect(tipRows()).toEqual(["_#(js:Up)", "_#(js:Down)"]);
         expect(tooltip().querySelector(".shelf-tip__header").textContent).toBe(EDIT);
      });

      it("a waterfall's Increase, Decrease and Total show '+1' and a plain header (C3c)", async() => {
         const bm = modelOf(1, ["Sum(v)"]);
         bm.chartType = GraphTypes.CHART_WATERFALL;
         bm.rtchartType = GraphTypes.CHART_WATERFALL;
         bm.waterfall = true;
         bm.upColorFrame = Object.assign(new StaticColorModel(), { color: "#00aa00" });
         bm.downColorFrame = Object.assign(new StaticColorModel(), { color: "#aa0000" });
         bm.yfields[0].summaryColorFrame = Object.assign(new StaticColorModel(), { color: "#000000" });
         const { container, tile } = await renderColor(bm);
         showTip(tile);

         expect(container.querySelector(".shelf-tile__more").textContent.trim()).toBe("+1");
         expect(tipRows()).toEqual(["_#(js:Increase)", "_#(js:Decrease)", "_#(js:Total)"]);
         expect(tooltip().querySelector(".shelf-tip__header").textContent).toBe(EDIT);
      });

      it("a multi-styles aggregate lists its own two rows", async() => {
         const bm = modelOf(1, ["Sum(a)"]);
         bm.chartType = GraphTypes.CHART_WATERFALL;
         bm.rtchartType = GraphTypes.CHART_WATERFALL;
         bm.waterfall = true;
         const aggr: any = bm.yfields[0];
         aggr.summaryColorFrame = Object.assign(new StaticColorModel(), { color: "#000000" });
         const { tile } = await renderColor(bm, { aggr });
         showTip(tile);

         expect(tipRows()).toEqual(["Sum(a)", "Sum(a) (_#(js:Summary))"]);
      });

      it("shows no tooltip for a single value (C8c)", async() => {
         const bm = modelOf(1);
         bm.yfields[0].colorFrame.color = "#518db9";
         const { tile } = await renderColor(bm);
         showTip(tile);

         expect(tooltip()).toBeNull();
      });
   });

   describe("hoverable and Escape (C23a-b, C8d)", () => {
      it("stays open 100 ms after the pointer leaves, gone at 160 ms", async() => {
         const { tile } = await renderColor(modelOf(3));
         showTip(tile);
         unhover(tile);
         vi.advanceTimersByTime(100);
         expect(tooltip()).not.toBeNull();
         vi.advanceTimersByTime(60);
         expect(tooltip()).toBeNull();
      });

      it("a mouseenter on the tooltip keeps it, a mouseleave from it closes after the grace", async() => {
         const { tile } = await renderColor(modelOf(3));
         showTip(tile);
         unhover(tile);
         vi.advanceTimersByTime(100);
         const el = document.querySelector("w-tooltip");
         el.dispatchEvent(new MouseEvent("mouseenter"));
         vi.advanceTimersByTime(500);
         expect(tooltip()).not.toBeNull();
         el.dispatchEvent(new MouseEvent("mouseleave"));
         vi.advanceTimersByTime(149);
         expect(tooltip()).not.toBeNull();
         vi.advanceTimersByTime(2);
         expect(tooltip()).toBeNull();
      });

      it("makes the tooltip pointer-hoverable and places it under the tile (C23d, C23e)", async() => {
         const { tile } = await renderColor(modelOf(3));
         mockRects(tile, 50, 100);
         showTip(tile);
         const el = document.querySelector("w-tooltip") as HTMLElement;

         expect(el.classList.contains("w-tooltip--hoverable")).toBe(true);
         expect(el.style.left).toBe("50px");
         expect(el.style.top).toBe("136px");
      });

      it("a mousedown on the tile closes it at once", async() => {
         const { tile } = await renderColor(modelOf(3));
         showTip(tile);
         tile.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));

         expect(tooltip()).toBeNull();
      });

      it("Escape closes a hover tooltip, stops the keydown and swallows the matching keyup", async() => {
         const { tile } = await renderColor(modelOf(3));
         showTip(tile);
         const down = vi.fn();
         const up = vi.fn();
         document.body.addEventListener("keydown", down);
         document.body.addEventListener("keyup", up);

         try {
            const e = key(document.body, "keydown", "Escape");
            expect(tooltip()).toBeNull();
            expect(down).not.toHaveBeenCalled();
            key(document.body, "keyup", "Escape");
            expect(up).not.toHaveBeenCalled();
            // one-shot: a second keyup passes
            key(document.body, "keyup", "Escape");
            expect(up).toHaveBeenCalledTimes(1);
         }
         finally {
            document.body.removeEventListener("keydown", down);
            document.body.removeEventListener("keyup", up);
         }
      });

      it("Escape with no tooltip showing is not stopped", async() => {
         await renderColor(modelOf(3));
         const down = vi.fn();
         document.body.addEventListener("keydown", down);

         try {
            key(document.body, "keydown", "Escape");
            expect(down).toHaveBeenCalledTimes(1);
         }
         finally {
            document.body.removeEventListener("keydown", down);
         }
      });

      it("shows no tooltip while the pop-up is open, even with the pointer on the tile (C8d)", async() => {
         const { tile, fixture } = await renderColor(modelOf(3));
         vi.useFakeTimers();
         hover(tile);
         tile.click();
         fixture.detectChanges();
         vi.advanceTimersByTime(600);
         tile.dispatchEvent(new MouseEvent("mousemove", { bubbles: true, clientX: 12, clientY: 12 }));
         vi.advanceTimersByTime(1200);

         expect(fixture.componentInstance.dropdownOpen).toBe(true);
         expect(tooltip()).toBeNull();

         // closing lets hover show it again
         fixture.componentInstance.openChanged(false);
         fixture.detectChanges();
         tile.dispatchEvent(new MouseEvent("mousemove", { bubbles: true, clientX: 14, clientY: 14 }));
         vi.advanceTimersByTime(600);
         expect(tooltip()).not.toBeNull();
      });
   });

   describe("focus and keyboard (C8a-i, C9)", () => {
      it("is in the tab order with role button (C8a)", async() => {
         const { tile } = await renderColor(modelOf(2));

         expect(tile.getAttribute("tabindex")).toBe("0");
         expect(tile.getAttribute("role")).toBe("button");
         expect(tile.hasAttribute("aria-disabled")).toBe(false);
      });

      it("a disabled tile is out of the tab order with aria-disabled (C8a, C9d)", async() => {
         const { tile } = await renderColor(TestUtils.createMockChartBindingModel());

         expect(tile.getAttribute("tabindex")).toBe("-1");
         expect(tile.getAttribute("aria-disabled")).toBe("true");
      });

      it("shows the tooltip on focus-visible at once, 4 px under the tile (C8b)", async() => {
         const { tile } = await renderColor(modelOf(3));
         vi.useFakeTimers();
         mockRects(tile, 20, 40);
         tile.focus();

         expect(tooltip()).not.toBeNull();
         const el = document.querySelector("w-tooltip") as HTMLElement;
         expect(el.style.left).toBe("20px");
         expect(el.style.top).toBe("76px");

         tile.blur();
         expect(tooltip()).toBeNull();
      });

      it("shows no tooltip on focus for a single value (C8c)", async() => {
         const bm = modelOf(1);
         bm.yfields[0].colorFrame.color = "#518db9";
         const { tile } = await renderColor(bm);
         tile.focus();

         expect(tooltip()).toBeNull();
      });

      it("shows no tooltip on focus for a disabled tile (C8c)", async() => {
         const { tile } = await renderColor(TestUtils.createMockChartBindingModel());
         tile.focus();

         expect(tooltip()).toBeNull();
      });

      it.each([["Enter"], [" "], ["Spacebar"]])("key %j acts on keyup after a keydown on the tile (C8e)", async(k) => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.focus();
         const down = key(tile, "keydown", k);
         expect(down.defaultPrevented).toBe(true);
         expect(fixture.componentInstance.dropdownOpen).toBe(false);
         expect(document.querySelector(".dropdown-pane")).toBeNull();

         key(tile, "keyup", k);
         fixture.detectChanges();
         expect(fixture.componentInstance.dropdownOpen).toBe(true);
         expect(document.querySelector(".dropdown-pane").getAttribute("role")).toBe("dialog");
      });

      it("ignores a keyup with no keydown, a repeat, and keys from a child (C8e)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         key(tile, "keyup", "Enter");
         expect(fixture.componentInstance.dropdownOpen).toBe(false);

         key(tile, "keydown", "Enter", { repeat: true });
         key(tile, "keyup", "Enter");
         expect(fixture.componentInstance.dropdownOpen).toBe(false);

         const child = tile.querySelector(".shelf-tile__cell") as HTMLElement;
         key(child, "keydown", "Enter");
         key(child, "keyup", "Enter");
         expect(fixture.componentInstance.dropdownOpen).toBe(false);
      });

      it("a disabled tile does not open on Enter (C15e)", async() => {
         const { tile, fixture } = await renderColor(TestUtils.createMockChartBindingModel());
         const click = vi.spyOn(tile, "click");
         press(tile, "Enter");

         expect(click).not.toHaveBeenCalled();
         expect(fixture.componentInstance.dropdownOpen).toBe(false);
      });

      it("a mouse click leaves no field-icon--open after the pop-up closes (C8i, C14b)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         tile.dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1, clientX: 5, clientY: 5 }));
         fixture.detectChanges();
         expect(tile.classList.contains("field-icon--open")).toBe(true);
         expect(tile.getAttribute("aria-expanded")).toBe("true");

         fixture.componentInstance.openChanged(false);
         fixture.detectChanges();
         expect(tile.classList.contains("field-icon--open")).toBe(false);
         expect(tile.getAttribute("aria-expanded")).toBe("false");
      });

      it("Enter opens again after a mouse press on the open tile closed it (stale flag)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.click();
         fixture.detectChanges();
         expect(fixture.componentInstance.dropdownOpen).toBe(true);
         // a mouse press on the open tile, then the outside-click close that follows
         tile.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
         fixture.componentInstance.openChanged(false);
         fixture.detectChanges();
         expect(fixture.componentInstance.dropdownOpen).toBe(false);

         press(tile, "Enter");
         fixture.detectChanges();
         expect(fixture.componentInstance.dropdownOpen).toBe(true);
      });

      it.each(["close", "apply"])("moves focus into the pane on keyboard open and back to the tile on %s, with no tooltip", async(how) => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.focus();
         const pane = await keyboardOpen(tile, fixture);
         vi.useFakeTimers();
         expect(document.activeElement).toBe(pane);
         expect(pane.getAttribute("tabindex")).toBe("-1");
         expect(pane.getAttribute("aria-label")).toBe(EDIT);

         const focus = vi.spyOn(tile, "focus");

         if(how === "close") {
            // Escape, or a click outside: the directive closes the pop-up
            fixture.componentInstance.dropdowns.forEach(d => d.close());
         }
         else {
            fixture.componentInstance.openChanged(false);
         }

         expect(document.activeElement).toBe(tile);
         // closing emits openChange two or three times: the tile is focused once
         expect(focus).toHaveBeenCalledTimes(1);
         vi.advanceTimersByTime(600);
         expect(tooltip()).toBeNull();
      });

      it("a mouse-opened pop-up never has focus moved (C8g)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         const focus = vi.spyOn(HTMLElement.prototype, "focus");
         tile.dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1, clientX: 5, clientY: 5 }));
         fixture.detectChanges();
         await Promise.resolve();
         fixture.componentInstance.openChanged(false);

         expect(focus).not.toHaveBeenCalled();
      });

      it("Enter inside the pane does not reopen it (keyArmed guard)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         const pane = await keyboardOpen(tile, fixture);
         // Enter in the pane closes the pop-up and focus returns to the tile; the keyup of that
         // key lands on the tile with no armed keydown
         key(pane, "keydown", "Enter");
         fixture.componentInstance.openChanged(false);
         key(tile, "keyup", "Enter");
         fixture.detectChanges();

         expect(fixture.componentInstance.dropdownOpen).toBe(false);
      });

      it.each([[false], [true]])("Tab past the last control (shift %s on the root) closes the pane and focuses the tile", async(shift) => {
         const { tile, fixture } = await renderColor(modelOf(2));
         const pane = await keyboardOpen(tile, fixture);
         const btn = document.createElement("button");
         pane.appendChild(btn);
         btn.focus();
         const e = key(shift ? pane : btn, "keydown", "Tab", { shiftKey: shift });

         expect(e.defaultPrevented).toBe(true);
         expect(fixture.componentInstance.dropdownOpen).toBe(false);
         expect(document.activeElement).toBe(tile);
      });

      it("Tab inside a mouse-opened pane is left alone (C8h)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1, clientX: 5, clientY: 5 }));
         fixture.detectChanges();
         const pane = document.querySelector("[data-shelf-pane]") as HTMLElement;
         const e = key(pane, "keydown", "Tab");

         expect(e.defaultPrevented).toBe(false);
         expect(fixture.componentInstance.dropdownOpen).toBe(true);
      });

      it("a nested pop-up or modal outside the pane does not close it (C8h)", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         await keyboardOpen(tile, fixture);
         const nested = document.createElement("button");
         document.body.appendChild(nested);

         try {
            nested.focus();
            key(nested, "keydown", "Tab");
            expect(fixture.componentInstance.dropdownOpen).toBe(true);
         }
         finally {
            nested.remove();
         }
      });
   });

   describe("accessible names (C9a-c)", () => {
      it("names the per-measure tile with the header and the measure names", async() => {
         spyFormat();
         const { tile } = await renderColor(modelOf(3));

         expect(tile.getAttribute("aria-label")).toBe(
            "_#(js:shelf.tile.perMeasure)[" + EDIT + "|3]: Sum(m1), Sum(m2), Sum(m3)");
         expect(tile.getAttribute("aria-haspopup")).toBe("dialog");
      });

      it("lists 30 names then 'and 2 more' at N=32", async() => {
         spyFormat();
         const { tile } = await renderColor(modelOf(32));
         const label = tile.getAttribute("aria-label");

         expect(label.endsWith("Sum(m30), _#(js:shelf.tile.moreMeasures)[2]")).toBe(true);
         expect(label).not.toContain("Sum(m31)");
         // cells and the count are hidden from assistive technology
         expect(tile.querySelectorAll(".shelf-tile__cell[aria-hidden='true']").length).toBe(2);
      });

      it("a disabled tile says it is not available (C15d)", async() => {
         spyFormat();
         const { tile } = await renderColor(TestUtils.createMockChartBindingModel());

         expect(tile.getAttribute("title")).toBe(EDIT + "\n_#(js:shelf.tile.unavailable)");
         expect(tile.getAttribute("aria-label")).toBe(EDIT + ", _#(js:shelf.tile.unavailable)");
      });
   });

   describe("states (C10, C12a, D16, D29)", () => {
      it("no color set: the grey palette, title 'Edit Color' (state 1)", async() => {
         const bm = modelOf(1);
         bm.yfields[0].colorFrame = Object.assign(new StaticColorModel(), { color: "" });
         const { container, tile } = await renderColor(bm);

         expect(container.querySelector("[data-test='colorIcon'] .palette-icon")).not.toBeNull();
         expect(container.querySelector(".visual-cell-container")).toBeNull();
         expect(tile.getAttribute("title")).toBe(EDIT);
      });

      it.each(["color", "cssColor", "defaultColor"])("a %s sets a swatch with the ring (state 2)", async(prop) => {
         spyFormat();
         const bm = modelOf(1);
         bm.yfields[0].colorFrame = Object.assign(new StaticColorModel(), { color: "", [prop]: "#518db9" });
         const { container, tile } = await renderColor(bm);
         const swatch = container.querySelector<HTMLElement>("color-cell .visual-cell");

         expect(container.querySelector("[data-test='colorIcon']")).toBeNull();
         expect(swatch.classList.contains("color-cell__ring")).toBe(true);
         expect(swatch.style.backgroundColor).toBe("rgb(81, 141, 185)");
         expect(tile.getAttribute("title")).toBe(EDIT + "\n_#(js:shelf.tile.staticColor)");
      });

      it("a color field keeps the categorical tile and says where the color comes from (3a)", async() => {
         spyFormat();
         const bm = TestUtils.createMockChartBindingModel();
         const dim: any = TestUtils.createMockChartDimensionRef("state");
         dim.view = "State";
         bm.colorField = { fullName: "state", dataInfo: dim, frame: new CategoricalColorModel() };
         const { container, tile } = await renderColor(bm);

         expect(container.querySelector("color-cell")).not.toBeNull();
         expect(container.querySelector("[data-test='colorIcon']")).toBeNull();
         expect(tile.getAttribute("title")).toBe(EDIT + "\n_#(js:shelf.tile.colorFromField)[State]");
      });

      it("a contour keeps the plain title", async() => {
         const bm = TestUtils.createMockChartBindingModel();
         bm.chartType = GraphTypes.CHART_MAP_CONTOUR;
         bm.yfields = [TestUtils.createMockChartAggregateRef("Sum(qty)")];
         bm.colorFrame = new GradientColorModel();
         const { tile } = await renderColor(bm);

         expect(tile.getAttribute("title")).toBe(EDIT);
      });

      it("is null-safe for a binding model with colorFrame null (isEmptyColor)", async() => {
         const bm = TestUtils.createMockChartBindingModel();
         bm.yfields = [TestUtils.createMockChartAggregateRef("Sum(qty)")];
         bm.colorFrame = null;
         const { fixture } = await renderColor(bm);

         expect(() => fixture.componentInstance.isEmptyColor()).not.toThrow();
      });

      it("mixed frames draw the diagonal swatch and say 'Mixed colors' (state 5)", async() => {
         spyFormat();
         const bm = modelOf(2);
         bm.multiStyles = true;
         const a1: any = bm.yfields[0];
         const a2: any = bm.yfields[1];
         const all: any = TestUtils.createMockChartAggregateRef("all");
         all.classType = "allaggregate";
         all.colorFrame = Object.assign(new StaticColorModel(), { color: "#0490ff" });
         a1.colorFrame = Object.assign(new StaticColorModel(), { color: "#0490ff" });
         a2.colorFrame = Object.assign(new StaticColorModel(), { color: "#ff5a35" });
         bm.allChartAggregate = all;
         const { container, tile } = await renderColor(bm, { aggr: all });

         expect(container.querySelector(".color-cell__mixed svg polygon.color-cell__categorical-1")).not.toBeNull();
         expect(container.querySelector(".color-cell__mixed svg polygon.color-cell__categorical-2")).not.toBeNull();
         expect(tile.getAttribute("title")).toBe(EDIT + "\n_#(js:shelf.tile.mixedColors)");
      });
   });

   describe("Classic look (C10, C20)", () => {
      beforeEach(() => document.body.classList.remove("viz-shell"));

      it("keeps all frames in .visual-cell-container, no stack, no count, no new attributes", async() => {
         const { container, tile } = await renderColor(modelOf(3));

         expect(container.querySelectorAll(".visual-cell-container .visual-cell color-cell").length).toBe(3);
         expect(container.querySelector("[class*='shelf-tile__']")).toBeNull();
         for(const a of ["tabindex", "role", "aria-label", "aria-haspopup", "aria-expanded", "aria-disabled", "title"]) {
            expect(tile.hasAttribute(a)).toBe(false);
         }
         expect(container.querySelector(".visual-cell-container").getAttribute("title")).toBe("_#(Edit Color)");
         expect(tile.classList.contains("field-icon--open")).toBe(false);
      });

      it("keeps the tinted palette icon for any set color, and a mixed static frame draws nothing", async() => {
         const bm = modelOf(1);
         bm.yfields[0].colorFrame = Object.assign(new StaticColorModel(), { color: "#518db9" });
         const { container } = await renderColor(bm);
         const icon = container.querySelector<HTMLElement>("[data-test='colorIcon'] i.palette-icon");

         expect(icon).not.toBeNull();
         expect(icon.style.color).toBe("rgb(81, 141, 185)");
         expect(container.querySelector(".color-cell__mixed")).toBeNull();
         expect(container.querySelector(".color-cell__ring")).toBeNull();
      });

      it("the pop-up root has no role", async() => {
         const { tile, fixture } = await renderColor(modelOf(2));
         tile.dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1, clientX: 5, clientY: 5 }));
         fixture.detectChanges();
         const pane = document.querySelector(".dropdown-pane");

         expect(pane).not.toBeNull();
         for(const a of ["role", "aria-label", "tabindex", "data-shelf-pane"]) {
            expect(pane.hasAttribute(a)).toBe(false);
         }
      });
   });
});

// Bug #83489 C8g: when focus is returned to the tile by code after the pop-up closed, no tooltip
// shows, not at once and not after the show delay, even with the pointer parked on the tile
// (its position armed the delayed show when the tooltip content came back). Hover still works.
describe("Color tile tooltip after the pop-up closes, real timing (C8g) [#83489]", () => {
   installTileHygiene();

   const closers: Record<string, (tile: HTMLElement, pane: HTMLElement, fixture: any) => void> = {
      "Escape": (tile, pane, fixture) => fixture.componentInstance.dropdowns.forEach((d: any) => d.close()),
      "Tab out": (tile, pane) => {
         const btn = document.createElement("button");
         pane.appendChild(btn);
         btn.focus();
         key(btn, "keydown", "Tab");
      },
      "Shift+Tab out": (tile, pane) => key(pane, "keydown", "Tab", { shiftKey: true }),
      "pick or Apply": (tile, pane, fixture) => fixture.componentInstance.openChanged(false)
   };

   it.each(Object.keys(closers))("C8g: after %s focus is on the tile and no tooltip shows at 150 ms, 600 ms, 2 s", async(how) => {
      const { tile, fixture } = await renderColor(modelOf(3));
      // the pointer is parked on the tile
      hover(tile);
      tile.focus();
      const pane = await keyboardOpen(tile, fixture);
      expect(pane).not.toBeNull();
      vi.useFakeTimers();

      closers[how](tile, pane, fixture);
      fixture.detectChanges();
      expect(document.activeElement).toBe(tile);

      for(const ms of [150, 450, 1400]) {
         vi.advanceTimersByTime(ms);
         expect(tooltip(), how + " at +" + ms).toBeNull();
      }
   });

   it("C8g: a fresh hover after the return still shows the tooltip", async() => {
      const { tile, fixture } = await renderColor(modelOf(3));
      hover(tile);
      tile.focus();
      const pane = await keyboardOpen(tile, fixture);
      vi.useFakeTimers();
      fixture.componentInstance.dropdowns.forEach((d: any) => d.close());
      fixture.detectChanges();
      vi.advanceTimersByTime(1000);
      expect(tooltip()).toBeNull();

      unhover(tile);
      hover(tile);
      vi.advanceTimersByTime(600);
      expect(tooltip()).not.toBeNull();
   });
});
