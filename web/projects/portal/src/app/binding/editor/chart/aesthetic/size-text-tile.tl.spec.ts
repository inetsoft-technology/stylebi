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
 * The Size and Text tiles of the side panel (Bug #83489, criteria C8, C9, C14b, C17, C18, C20):
 * both keyboard reachable with the shared handler; the Text tile's wrapper modifier class. Their
 * layout is unchanged (the Text margin fix is a stylesheet rule, measured in the browser).
 */
import { render } from "@testing-library/angular";
import { DndService } from "../../../../common/dnd/dnd.service";
import { GraphTypes } from "../../../../common/graph-types";
import { StaticSizeModel } from "../../../../common/data/visual-frame-model";
import { TestUtils } from "../../../../common/test/test-utils";
import { UIContextService } from "../../../../common/services/ui-context.service";
import { ChartModel } from "../../../../graph/model/chart-model";
import { ChartSelection } from "../../../../graph/model/chart-selection";
import { ChartEditorService } from "../../../services/chart/chart-editor.service";
import { FIELD_MC_PROVIDERS } from "./field-mc-test-helpers";
import { SizeFieldMc } from "./size-field-mc.component";
import { TextFieldMc } from "./text-field-mc.component";
import { installTileHygiene, key, press } from "./shelf-tile-test-helpers";

function binding(): any {
   const aggr: any = TestUtils.createMockChartAggregateRef("Sum(qty)");
   aggr.view = "Sum(qty)";
   aggr.sizeFrame = Object.assign(new StaticSizeModel(), { size: 15 });
   const bm: any = TestUtils.createMockChartBindingModel();
   bm.chartType = GraphTypes.CHART_BAR;
   bm.rtchartType = GraphTypes.CHART_BAR;
   bm.yfields = [aggr];

   return bm;
}

function editorService() {
   return {
      bindingModel: null,
      measureName: null as string,
      textFormat: false,
      changeChartAesthetic: vi.fn(),
      isDropPaneAccept: vi.fn().mockReturnValue(true),
      getDNDType: vi.fn().mockReturnValue(0)
   };
}

async function renderSize(bm: any) {
   const result = await render(SizeFieldMc, {
      providers: [
         ...FIELD_MC_PROVIDERS,
         { provide: ChartEditorService, useValue: editorService() },
         { provide: DndService, useValue: {} },
         { provide: UIContextService, useValue: { isVS: () => false } }
      ],
      componentProperties: { bindingModel: bm, assemblyName: "Chart1" }
   });

   return { ...result, tile: result.container.querySelector(".field-icon") as HTMLElement };
}

async function renderText(bm: any, chartModel: Partial<ChartModel> = {}) {
   const result = await render(TextFieldMc, {
      providers: [
         ...FIELD_MC_PROVIDERS,
         { provide: ChartEditorService, useValue: editorService() },
         { provide: DndService, useValue: {} },
         { provide: UIContextService, useValue: { isVS: () => false } }
      ],
      componentProperties: {
         bindingModel: bm,
         chartModel: {
            chartSelection: { regions: [], chartObject: null } as unknown as ChartSelection,
            showValues: true, chartType: GraphTypes.CHART_BAR, scatterMatrix: false, ...chartModel
         } as ChartModel
      }
   });
   const emitted: string[] = [];
   result.fixture.componentInstance.onUpdateData.subscribe((e: string) => emitted.push(e));

   return { ...result, emitted, tile: result.container.querySelector(".field-icon") as HTMLElement };
}

describe("Size tile [#83489]", () => {
   installTileHygiene();

   it("is keyboard reachable: tabindex, role, popup attributes, the size title as its name (C8a, C9)", async() => {
      const { tile } = await renderSize(binding());

      expect(tile.getAttribute("tabindex")).toBe("0");
      expect(tile.getAttribute("role")).toBe("button");
      expect(tile.getAttribute("aria-haspopup")).toBe("dialog");
      expect(tile.getAttribute("aria-expanded")).toBe("false");
      expect(tile.getAttribute("aria-label")).toBe("_#(js:Edit Size) (_#(js:Static size) 15)");
   });

   it("keeps its glyph, native title and has no tooltip or count (C17)", async() => {
      const { container, tile } = await renderSize(binding());

      expect(container.querySelectorAll("svg.size-glyph circle").length).toBe(3);
      expect(container.querySelector(".visual-edit-icon").getAttribute("title"))
         .toBe("_#(js:Edit Size) (_#(js:Static size) 15)");
      expect(container.querySelector("[class*='shelf-tile__']")).toBeNull();
      tile.focus();
      expect(document.querySelector("w-tooltip")).toBeNull();
   });

   it("opens on Enter or Space keyup, with a dialog pane, and marks the tile open (C8e, C14b)", async() => {
      const { tile, fixture } = await renderSize(binding());
      key(tile, "keydown", " ");
      expect(fixture.componentInstance.dropdownOpen).toBe(false);
      key(tile, "keyup", " ");
      fixture.detectChanges();

      expect(fixture.componentInstance.dropdownOpen).toBe(true);
      expect(tile.classList.contains("field-icon--open")).toBe(true);
      const pane = document.querySelector(".dropdown-pane");
      expect(pane.getAttribute("role")).toBe("dialog");
      expect(pane.getAttribute("aria-label")).toBe("_#(js:Edit Size)");

      fixture.componentInstance.openChanged(false);
      fixture.detectChanges();
      expect(tile.classList.contains("field-icon--open")).toBe(false);
   });

   it("is disabled by isFrameEditEnabled(): tabindex -1, aria-disabled, no open on Enter (D26, C15e)", async() => {
      const bm = binding();
      bm.yfields = [];
      const { tile, fixture } = await renderSize(bm);

      expect(fixture.componentInstance.tileEnabled).toBe(fixture.componentInstance.isFrameEditEnabled());
      expect(tile.getAttribute("tabindex")).toBe("-1");
      expect(tile.getAttribute("aria-disabled")).toBe("true");
      press(tile, "Enter");
      expect(fixture.componentInstance.dropdownOpen).toBe(false);
   });

   describe("Classic look", () => {
      beforeEach(() => document.body.classList.remove("viz-shell"));

      it("has no keyboard attributes, no open class, a role-less pop-up root", async() => {
         const { tile, fixture } = await renderSize(binding());

         for(const a of ["tabindex", "role", "aria-label", "aria-haspopup", "aria-expanded", "aria-disabled"]) {
            expect(tile.hasAttribute(a)).toBe(false);
         }

         tile.dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1, clientX: 4, clientY: 4 }));
         fixture.detectChanges();
         expect(tile.classList.contains("field-icon--open")).toBe(false);
         expect(document.querySelector(".dropdown-pane").hasAttribute("role")).toBe(false);
      });
   });
});

describe("Text tile [#83489]", () => {
   installTileHygiene();

   it("the wrapper carries visual-edit-icon--tile and the tile is a named button (C18d, D21)", async() => {
      const { container, tile } = await renderText(binding());
      const wrapper = tile.parentElement;

      expect(wrapper.classList.contains("visual-edit-icon")).toBe(true);
      expect(wrapper.classList.contains("visual-edit-icon--tile")).toBe(true);
      expect(container.querySelector(".text_field_id .visual-edit-icon i, .visual-edit-icon i")).toBe(tile);
      expect(tile.getAttribute("tabindex")).toBe("0");
      expect(tile.getAttribute("role")).toBe("button");
      expect(tile.getAttribute("aria-label")).toBe("_#(js:Edit Text)");
      expect(tile.hasAttribute("aria-hidden")).toBe(false);
      // no pop-up: no popup attributes
      expect(tile.hasAttribute("aria-haspopup")).toBe(false);
      expect(tile.hasAttribute("aria-expanded")).toBe(false);
      expect(tile.getAttribute("title")).toBe("_#(Edit Text)");
   });

   it.each([["Enter"], [" "], ["Spacebar"]])("key %j on keyup emits showTextFormat once (C8e)", async(k) => {
      const { tile, emitted } = await renderText(binding());
      key(tile, "keydown", k);
      expect(emitted.filter(e => e === "showTextFormat").length).toBe(0);
      key(tile, "keyup", k);

      expect(emitted.filter(e => e === "showTextFormat").length).toBe(1);
   });

   it.each([["Enter"], [" "]])("C8j, D24: key %j on the tile asks for the focus on the Format tab, after showTextFormat", async(k) => {
      const { tile, emitted } = await renderText(binding());
      press(tile, k);

      expect(emitted).toEqual(["showTextFormat", "focusFormatTab"]);
   });

   it("C8j: a mouse click and the measure roller ask for no focus move", async() => {
      const { tile, emitted, fixture } = await renderText(binding());
      tile.click();
      fixture.componentInstance.next();
      fixture.componentInstance.prev();

      expect(emitted).not.toContain("focusFormatTab");
      expect(emitted.filter(e => e === "showTextFormat").length).toBe(3);
   });

   it("a keyup with no keydown, or a repeat, does nothing", async() => {
      const { tile, emitted } = await renderText(binding());
      key(tile, "keyup", "Enter");
      key(tile, "keydown", "Enter", { repeat: true });
      key(tile, "keyup", "Enter");

      expect(emitted.filter(e => e === "showTextFormat").length).toBe(0);
   });

   it("a disabled tile has tabindex -1 and aria-disabled and emits nothing (C15e)", async() => {
      const bm = binding();
      bm.yfields = [];
      const { tile, emitted } = await renderText(bm);

      expect(tile.getAttribute("tabindex")).toBe("-1");
      expect(tile.getAttribute("aria-disabled")).toBe("true");
      press(tile, "Enter");
      expect(emitted.filter(e => e === "showTextFormat").length).toBe(0);
   });

   it("the mouse path is unchanged: a click emits showTextFormat", async() => {
      const { tile, emitted } = await renderText(binding());
      tile.click();

      expect(emitted.filter(e => e === "showTextFormat").length).toBe(1);
   });

   describe("Classic look", () => {
      beforeEach(() => document.body.classList.remove("viz-shell"));

      it("keeps aria-hidden, adds no attributes and no modifier class", async() => {
         const { tile } = await renderText(binding());

         expect(tile.getAttribute("aria-hidden")).toBe("true");
         for(const a of ["tabindex", "role", "aria-label", "aria-disabled"]) {
            expect(tile.hasAttribute(a)).toBe(false);
         }
         expect(tile.parentElement.classList.contains("visual-edit-icon--tile")).toBe(false);
      });
   });
});
