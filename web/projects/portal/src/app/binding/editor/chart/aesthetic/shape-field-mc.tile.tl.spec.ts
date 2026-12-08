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
 * The Shape shelf tile of the side panel, for the Shape, Texture and Line frames (Bug #83489,
 * criteria C2, C3, C5a, C6, C8, C9, C11, C15, C20 of the issue). Expected values are the issue's,
 * not the code's. Ink and pixel geometry need a browser.
 */
import { render } from "@testing-library/angular";
import { DndService } from "../../../../common/dnd/dnd.service";
import { GraphTypes } from "../../../../common/graph-types";
import { TestUtils } from "../../../../common/test/test-utils";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { FIELD_MC_PROVIDERS } from "./field-mc-test-helpers";
import { ShapeFieldMc } from "./shape-field-mc.component";
import { TexturePatternContext } from "./texture-pattern-context";
import {
   hover, installTileHygiene, key, measures, MeasureKind, press, spyFormat, tipRows, tooltip, unhover
} from "./shelf-tile-test-helpers";

const EDIT = "_#(js:Edit Shape)";

const CHART_OF: Record<MeasureKind, number> = {
   color: GraphTypes.CHART_POINT,
   shape: GraphTypes.CHART_POINT,
   texture: GraphTypes.CHART_BAR,
   line: GraphTypes.CHART_LINE
};

async function renderShape(bindingModel: any) {
   const editorService = {
      changeChartAesthetic: vi.fn(),
      isDropPaneAccept: vi.fn().mockReturnValue(true),
      getDNDType: vi.fn().mockReturnValue(0)
   };
   const modern = new TexturePatternContext();
   modern.modern.set(true);
   const result = await render(ShapeFieldMc, {
      providers: [
         ...FIELD_MC_PROVIDERS,
         { provide: ChartEditorService, useValue: editorService },
         { provide: DndService, useValue: {} },
         { provide: UIContextService, useValue: { isVS: () => false } },
         { provide: TexturePatternContext, useValue: modern }
      ],
      componentProperties: { bindingModel, assemblyName: "Chart1" }
   });
   const tile = result.container.querySelector(".field-icon") as HTMLElement;
   return { ...result, tile };
}

function modelOf(n: number, kind: MeasureKind = "shape", names?: string[]): any {
   const bm: any = TestUtils.createMockChartBindingModel();
   bm.chartType = CHART_OF[kind];
   bm.rtchartType = CHART_OF[kind];
   bm.yfields = measures(n, kind, names);
   return bm;
}

async function keyboardOpen(tile: HTMLElement, fixture: any): Promise<HTMLElement> {
   press(tile, "Enter");
   await Promise.resolve();
   fixture.detectChanges();
   await new Promise(r => setTimeout(r, 5));

   return document.querySelector("[data-shelf-pane]") as HTMLElement;
}

function showTip(tile: HTMLElement) {
   vi.useFakeTimers();
   hover(tile);
   vi.advanceTimersByTime(600);
}

describe("Shape shelf tile [#83489]", () => {
   installTileHygiene();

   describe.each<MeasureKind>(["shape", "texture", "line"])("%s frames", (kind) => {
      it.each([[2, null], [3, "+1"], [5, "+3"], [20, "+18"], [30, "+28"]])(
         "N=%i draws two transparent cells and the label %s (C2, C3)", async(n, label) => {
            const { container } = await renderShape(modelOf(n, kind));
            const cells = Array.from(container.querySelectorAll<HTMLElement>(".shelf-tile__cell"));

            expect(cells.length).toBe(2);
            expect(container.querySelectorAll(".visual-cell-container .visual-cell shape-cell").length).toBe(2);
            expect(cells.map(c => [c.style.left, c.style.top])).toEqual([["1px", "3px"], ["16px", "3px"]]);
            // glyph cells are transparent: no ring, no swatch, nothing painted on them
            cells.forEach(c => {
               expect(c.classList.contains("shelf-tile__cell--color")).toBe(false);
               expect(c.style.background).toBe("");
               expect(c.style.boxShadow).toBe("");
               expect(container.querySelector(".color-cell__ring")).toBeNull();
            });
            const more = container.querySelector(".shelf-tile__more");

            if(label) {
               expect(more.textContent.trim()).toBe(label);
            }
            else {
               expect(more).toBeNull();
            }
         });

      it("sizes the glyph through the size input, not a transform (C5a)", async() => {
         const { container } = await renderShape(modelOf(2, kind));
         const cell = container.querySelector<HTMLElement>(".shelf-tile__cell");

         expect(cell.innerHTML).not.toContain("transform");

         if(kind === "shape") {
            expect(cell.querySelector<HTMLElement>("shape-item > i").style.fontSize).toBe("14px");
         }
         else if(kind === "line") {
            const icon = cell.querySelector<HTMLElement>("line-item > i");
            expect(icon.style.fontSize).toBe("13px");
            expect(icon.classList.contains("icon-size-medium")).toBe(false);
         }
         else {
            const svg = cell.querySelector("texture-item svg");
            expect(svg.getAttribute("width")).toBe("13");
            expect(svg.getAttribute("height")).toBe("13");
            expect(svg.getAttribute("viewBox")).toBe("0 0 20 20");
         }
      });

      it("has no title on the cells or the tile in per-measure state (D15)", async() => {
         const { container, tile } = await renderShape(modelOf(3, kind));

         expect(tile.hasAttribute("title")).toBe(false);
         expect(container.querySelectorAll("[title]").length).toBe(0);
      });

      it("the tooltip header uses the Shape wording and one glyph row per measure (C6a, D27)", async() => {
         const spy = spyFormat();
         const { tile } = await renderShape(modelOf(3, kind));
         showTip(tile);

         expect(spy).toHaveBeenCalledWith("_#(js:shelf.tile.perMeasure)", [EDIT, 3]);
         expect(tipRows()).toEqual(["Sum(m1)", "Sum(m2)", "Sum(m3)"]);
         expect(tooltip().querySelectorAll(".shelf-tip__glyph shape-cell").length).toBe(3);
         // the glyph rows are 12 through the size input
         if(kind === "shape") {
            expect(tooltip().querySelector<HTMLElement>(".shelf-tip__glyph shape-item > i").style.fontSize)
               .toBe("12px");
         }
         else if(kind === "texture") {
            expect(tooltip().querySelector(".shelf-tip__glyph svg").getAttribute("width")).toBe("12");
         }
         else {
            expect(tooltip().querySelector<HTMLElement>(".shelf-tip__glyph line-item > i").style.fontSize)
               .toBe("12px");
         }
      });
   });

   it("N=31 and 32 list 30 rows and 'and k more'", async() => {
      const spy = spyFormat();
      const { tile } = await renderShape(modelOf(32));
      showTip(tile);

      expect(spy).toHaveBeenCalledWith("_#(js:shelf.tile.moreMeasures)", [2]);
      const rows = tipRows();
      expect(rows.length).toBe(31);
      expect(rows[30]).toBe("_#(js:shelf.tile.moreMeasures)[2]");
   });

   it("N=1 never renders .shelf-tile__* and keeps the static glyph's own title (C11)", async() => {
      const { container, tile } = await renderShape(modelOf(1));

      expect(container.querySelector("[class*='shelf-tile__']")).toBeNull();
      expect(container.querySelector("shape-cell > div").getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Static shape))");
      expect(tile.hasAttribute("title")).toBe(false);
      tile.focus();
      expect(tooltip()).toBeNull();
   });

   it("names a single static shape for a screen reader like its title (C9b)", async() => {
      const { tile } = await renderShape(modelOf(1));

      expect(tile.getAttribute("aria-label")).toBe("_#(js:Edit Shape) (_#(js:Static shape))");
   });

   it("names the per-measure tile with the header and the names (C9a)", async() => {
      spyFormat();
      const { tile } = await renderShape(modelOf(3));

      expect(tile.getAttribute("aria-label"))
         .toBe("_#(js:shelf.tile.perMeasure)[" + EDIT + "|3]: Sum(m1), Sum(m2), Sum(m3)");
   });

   it("a disabled tile has the unavailable title, tabindex -1 and aria-disabled (C15)", async() => {
      spyFormat();
      const { tile, container } = await renderShape(TestUtils.createMockChartBindingModel());

      expect(tile.getAttribute("tabindex")).toBe("-1");
      expect(tile.getAttribute("aria-disabled")).toBe("true");
      expect(tile.getAttribute("title")).toBe(EDIT + "\n_#(js:shelf.tile.unavailable)");
      // the faded glyph has no title of its own that would hide the tile's
      expect(container.querySelector("svg title")).toBeNull();
   });

   it("Enter on a keyboard-focused tile opens the pane, focus goes in and comes back (C8)", async() => {
      const { tile, fixture } = await renderShape(modelOf(2));
      tile.focus();
      const pane = await keyboardOpen(tile, fixture);

      expect(pane.getAttribute("role")).toBe("dialog");
      expect(pane.getAttribute("aria-label")).toBe(EDIT);
      expect(document.activeElement).toBe(pane);
      expect(tile.classList.contains("field-icon--open")).toBe(true);
      expect(tile.getAttribute("aria-expanded")).toBe("true");

      key(pane, "keydown", "Tab");
      fixture.componentInstance.openChanged(false);
      fixture.detectChanges();

      expect(document.activeElement).toBe(tile);
      expect(tile.classList.contains("field-icon--open")).toBe(false);
   });

   it("shows the tooltip on focus only in per-measure state", async() => {
      const { tile } = await renderShape(modelOf(3));
      tile.focus();

      expect(tooltip()).not.toBeNull();
   });

   describe("Classic look (C20)", () => {
      beforeEach(() => document.body.classList.remove("viz-shell"));

      it("keeps every frame in .visual-cell-container, no stack, no attributes, the old title", async() => {
         const { container, tile } = await renderShape(modelOf(3));

         expect(container.querySelectorAll(".visual-cell-container .visual-cell shape-cell").length).toBe(3);
         expect(container.querySelector("[class*='shelf-tile__']")).toBeNull();
         for(const a of ["tabindex", "role", "aria-label", "aria-haspopup", "aria-expanded", "title"]) {
            expect(tile.hasAttribute(a)).toBe(false);
         }
         expect(container.querySelector(".visual-cell-container").getAttribute("title")).toBe("_#(Edit Shape)");
         // no inline sizes: the glyphs keep their 20px
         expect(container.querySelector("shape-item > i").hasAttribute("style")).toBe(false);
      });
   });
});

// Bug #83489 C8g: when focus is returned to the tile by code after the pop-up closed, no tooltip
// shows, not at once and not after the show delay, even with the pointer parked on the tile
// (its position armed the delayed show when the tooltip content came back). Hover still works.
describe("Shape tile tooltip after the pop-up closes, real timing (C8g) [#83489]", () => {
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
      const { tile, fixture } = await renderShape(modelOf(3));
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
      const { tile, fixture } = await renderShape(modelOf(3));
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
