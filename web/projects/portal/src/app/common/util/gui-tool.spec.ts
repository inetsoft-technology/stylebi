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

import { afterEach, describe, expect, it } from "vitest";
import { Dimension } from "../data/dimension";
import { AssetType } from "../../../../../shared/data/asset-type";
import { GuiTool } from "./gui-tool";

describe("GuiTool.getMiniToolbarHeight", () => {
   it("returns the legacy height (28) when vizModern is false", () => {
      expect(GuiTool.getMiniToolbarHeight(false)).toBe(GuiTool.MINI_TOOLBAR_HEIGHT);
      expect(GuiTool.getMiniToolbarHeight(false)).toBe(28);
   });

   it("returns the compact height (26) when vizModern is true", () => {
      expect(GuiTool.getMiniToolbarHeight(true)).toBe(GuiTool.MINI_TOOLBAR_HEIGHT_MODERN);
      expect(GuiTool.getMiniToolbarHeight(true)).toBe(26);
   });
});

describe("GuiTool retired global reads", () => {
   it("no longer exposes a global modern-visualization read", () => {
      // The gate is per-assembly from P5 on. A global read cannot answer "is THIS assembly modern",
      // and leaving one available invites a caller that silently regresses a mixed dashboard.
      expect((GuiTool as any).isVizModern).toBeUndefined();
   });
});

describe("GuiTool.isVizShell", () => {
   afterEach(() => {
      document.body.classList.remove("viz-shell");
   });

   it("returns false when the shell class is off the body", () => {
      expect(GuiTool.isVizShell()).toBe(false);
   });

   it("returns true when .viz-shell is on the body", () => {
      document.body.classList.add("viz-shell");
      expect(GuiTool.isVizShell()).toBe(true);
   });
});

describe("GuiTool.isVizModernElement", () => {
   let container: HTMLElement;

   afterEach(() => {
      if(container) {
         container.remove();
         container = null;
      }

      document.body.classList.remove("viz-shell");
   });

   it("returns true when the element itself carries viz-modern", () => {
      container = document.createElement("div");
      container.classList.add("viz-modern");
      document.body.appendChild(container);

      expect(GuiTool.isVizModernElement(container)).toBe(true);
   });

   it("returns true when an ancestor carries viz-modern", () => {
      container = document.createElement("div");
      container.classList.add("viz-modern");
      const child = document.createElement("div");
      const grandchild = document.createElement("span");
      child.appendChild(grandchild);
      container.appendChild(child);
      document.body.appendChild(container);

      // native closest matches self-or-ancestor, so a nested descendant still finds it
      expect(GuiTool.isVizModernElement(grandchild)).toBe(true);
   });

   it("returns false when neither the element nor any ancestor carries viz-modern", () => {
      container = document.createElement("div");
      const child = document.createElement("span");
      container.appendChild(child);
      document.body.appendChild(container);

      expect(GuiTool.isVizModernElement(child)).toBe(false);
   });

   it("returns false for a null element without throwing", () => {
      expect(GuiTool.isVizModernElement(null)).toBe(false);
   });

   it("ignores the org-level viz-shell class on the body", () => {
      document.body.classList.add("viz-shell");
      container = document.createElement("div");
      document.body.appendChild(container);

      // viz-shell is a body-level flag; the per-assembly mark must not read it
      expect(GuiTool.isVizModernElement(container)).toBe(false);
   });
});

// Bug #83687: the box an enlarged chart takes keeps the authored shape of the chart.
describe("GuiTool.getChartMaxBox", () => {
   const box = (pw: number, ph: number, w0: number, h0: number, reserve?: any) =>
      GuiTool.getChartMaxBox(new Dimension(pw, ph), w0, h0, reserve);

   // criterion 1: 320x240 at the four measured panes
   it.each([
      [1068, 783, 1018, 764, 25, 9],
      [1428, 963, 1258, 944, 85, 9],
      [756, 651, 737, 552, 9, 49],
      [939, 1251, 920, 690, 9, 280]
   ])("320x240 in pane %ix%i is %ix%i at (%i, %i)", (pw, ph, w, h, x, y) => {
      expect(box(pw, ph, 320, 240)).toEqual({width: w, height: h, left: x, top: y});
   });

   // criterion 2: 444x111
   it.each([
      [1068, 783, 1049, 262, 9, 260],
      [939, 1251, 920, 230, 9, 510]
   ])("444x111 in pane %ix%i is %ix%i at (%i, %i)", (pw, ph, w, h, x, y) => {
      expect(box(pw, ph, 444, 111)).toEqual({width: w, height: h, left: x, top: y});
   });

   // criterion 4: extreme ratios
   it("a 400x20 chart in pane 1068x783 is 1049x52", () => {
      const b = box(1068, 783, 400, 20, {width: 2, height: 26});
      expect(b.width).toBe(1049);
      expect(b.height).toBe(52);
   });

   it("a 60x300 chart in pane 939x1251 is 246x1232", () => {
      const b = box(939, 1251, 60, 300, {width: 2, height: 26});
      expect(b.width).toBe(246);
      expect(b.height).toBe(1232);
   });

   // criterion 6: the pane is smaller than the chart
   it("fits a 320x240 chart in pane 300x250 (A 281x231) as 281x210", () => {
      expect(box(300, 250, 320, 240)).toEqual({width: 281, height: 210, left: 9, top: 20});
   });

   it("fits a 320x240 chart in pane 500x200 (A 481x181) as 241x181", () => {
      expect(box(500, 200, 320, 240)).toEqual({width: 241, height: 181, left: 129, top: 9});
   });

   // the box ratio of criterion 3, in a landscape and a portrait pane
   it.each([[320, 240], [444, 111], [300, 300], [240, 320], [480, 270], [200, 400]])(
      "keeps the %ix%i shape in a landscape and a portrait pane", (w0, h0) =>
   {
      for(const [pw, ph] of [[1068, 783], [939, 1251]]) {
         const b = box(pw, ph, w0, h0);
         const widthLimited = b.width === pw - 19;

         if(widthLimited) {
            expect(Math.abs(b.height - b.width * h0 / w0)).toBeLessThanOrEqual(1);
            expect(b.height).toBeLessThanOrEqual(ph - 19);
         }
         else {
            expect(b.height).toBe(ph - 19);
            expect(Math.abs(b.width - b.height * w0 / h0)).toBeLessThanOrEqual(1);
         }

         expect(b.width).toBeLessThanOrEqual(pw - 19);
         expect(b.left).toBe(Math.floor((pw - b.width) / 2));
         expect(b.top).toBe(Math.floor((ph - b.height) / 2));
      }
   });

   it("is never larger than the pane minus the 19 px reserve", () => {
      const b = box(1068, 783, 320, 240);
      expect(b.width).toBeLessThanOrEqual(1049);
      expect(b.height).toBeLessThanOrEqual(764);
   });

   it("takes the width branch when the ratios are equal (cross-multiplication)", () => {
      // A is 400x300, the chart is 4:3, so both limits give the same box
      const b = box(419, 319, 4, 3);
      expect(b).toEqual({width: 400, height: 300, left: 9, top: 9});
   });

   it("is at least the authored size in both directions when the pane allows it", () => {
      const b = box(1068, 783, 400, 20, {width: 2, height: 26});
      expect(b.width).toBeGreaterThanOrEqual(400);
      expect(b.height).toBeGreaterThanOrEqual(20);
      const c = box(939, 1251, 60, 300);
      expect(c.width).toBeGreaterThanOrEqual(60);
      expect(c.height).toBeGreaterThanOrEqual(300);
   });

   // criterion 5: the guards give today's box, the pane minus 19 px at the top-left
   it.each([[0, 240], [320, 0], [-1, 240], [320, -5], [undefined, 240], [320, null],
            [NaN, 240], [Infinity, 240]])(
      "gives today's box for the original size %s x %s", (w0, h0) =>
   {
      expect(box(1068, 783, <any> w0, <any> h0)).toEqual(
         {width: 1049, height: 764, left: 0, top: 0});
   });

   it("gives today's box when the content area would be under 1 px", () => {
      // 400x20 in pane 300x250: the box would be 281x14, under the 26 px the title and border take
      expect(box(300, 250, 400, 20, {width: 2, height: 26})).toEqual(
         {width: 281, height: 231, left: 0, top: 0});
   });

   it("keeps the fitted box when the content area is exactly 1 px", () => {
      const b = box(1068, 783, 400, 20, {width: 2, height: 51});
      expect(b.height).toBe(52);
      expect(b.left).toBe(9);
   });

   it("gives today's box for a pane smaller than the reserve", () => {
      expect(box(10, 10, 320, 240)).toEqual({width: -9, height: -9, left: 0, top: 0});
   });
});

// Bug #83687, criterion 26: the body cap is a property of the measurement, not of the box
describe("GuiTool.getMaxModeSize body cap", () => {
   afterEach(() => {
      delete (<any> document.body).clientWidth;
      delete (<any> document.body).clientHeight;
   });

   it("returns the body size for a pane larger than the body, and the box takes that as the pane",
      () =>
   {
      Object.defineProperty(document.body, "clientWidth", {configurable: true, value: 900});
      Object.defineProperty(document.body, "clientHeight", {configurable: true, value: 700});
      const pane = document.createElement("div");
      pane.getClientRects = () => <any> [{width: 1200, height: 1000, top: 0, left: 0,
                                         right: 1200, bottom: 1000}];
      Object.defineProperty(pane, "offsetWidth", {configurable: true, value: 1200});
      Object.defineProperty(pane, "offsetHeight", {configurable: true, value: 1000});

      const size = GuiTool.getMaxModeSize(pane);
      expect(size.width).toBe(900);
      expect(size.height).toBe(700);
      expect(GuiTool.getChartMaxBox(size, 320, 240)).toEqual(
         {width: 881, height: 660, left: 9, top: 20});
   });
});

describe("GuiTool.getTreeNodeIconClass section roots", () => {
   const node = (type: string, path: string, label: string, properties: any = {}): any =>
      ({label, type, data: {type, path, properties}});

   it("shows the Data Source root as a database, not a folder", () => {
      expect(GuiTool.getTreeNodeIconClass(
         node(AssetType.DATA_SOURCE_FOLDER, "/", "Data Source"), "")).toContain("database-icon");
   });

   it("keeps a data source sub-folder as a folder", () => {
      const css = GuiTool.getTreeNodeIconClass(
         node(AssetType.DATA_SOURCE_FOLDER, "Sales", "Sales"), "");
      expect(css).toContain("data-source-folder-icon");
      expect(css).not.toContain("database-icon");
   });

   it("shows the Data Worksheet and Dashboard roots with the worksheet and dashboard icons", () => {
      const ws = GuiTool.getTreeNodeIconClass(
         node(AssetType.FOLDER, "/", "_#(js:Global Worksheet)"), "");
      const vs = GuiTool.getTreeNodeIconClass(
         node(AssetType.REPOSITORY_FOLDER, "/", "_#(js:Global Viewsheet)"), "");
      expect(ws).toContain("worksheet-icon");
      expect(ws).not.toContain("shared-worksheet-icon");
      expect(vs).toContain("viewsheet-icon");
      expect(vs).not.toContain("shared-viewsheet-icon");
   });
});

describe("GuiTool.getChartMaxModeSize binding editor status lane", () => {
   afterEach(() => {
      document.body.innerHTML = "";
      delete (<any> document.body).clientWidth;
      delete (<any> document.body).clientHeight;
   });

   function buildEditor(withStatusLane: boolean): void {
      Object.defineProperty(document.body, "clientWidth", {configurable: true, value: 2000});
      Object.defineProperty(document.body, "clientHeight", {configurable: true, value: 2000});
      document.body.innerHTML =
         `<div class="right-container split"><div class="right-binding-container` +
         `${withStatusLane ? " has-status-bar" : ""}" style="padding-bottom: ${withStatusLane ? 44 : 0}px">` +
         `<div class="right-top-container"></div></div></div>`;
      const pane = <HTMLElement> document.querySelector(".right-container");
      pane.getClientRects = () => <any> [{width: 1000, height: 800, top: 0, left: 0,
                                         right: 1000, bottom: 800}];
      Object.defineProperty(pane, "offsetWidth", {configurable: true, value: 1000});
      Object.defineProperty(pane, "offsetHeight", {configurable: true, value: 800});
      const top = <HTMLElement> document.querySelector(".right-top-container");
      top.getClientRects = () => <any> [{width: 1000, height: 100, top: 0, left: 0,
                                        right: 1000, bottom: 100}];
      Object.defineProperty(top, "offsetWidth", {configurable: true, value: 1000});
      Object.defineProperty(top, "offsetHeight", {configurable: true, value: 100});
   }

   it("leaves the Console status lane out of the chart's max size", () => {
      buildEditor(false);
      const without = GuiTool.getChartMaxModeSize(null);
      buildEditor(true);
      const withLane = GuiTool.getChartMaxModeSize(null);

      expect(withLane.width).toBe(without.width);
      expect(without.height - withLane.height).toBe(44);
   });

   it("takes the full pane width and the height of the chart's own shape", () => {
      buildEditor(true);
      const filled = GuiTool.getChartMaxModeSize(null);
      const wide = GuiTool.getChartMaxModeSize(null, false, 4);

      expect(wide.width).toBe(filled.width);
      expect(wide.height).toBe(Math.floor(filled.width / 4));
   });

   it("fits a chart too tall for the pane at its own shape", () => {
      buildEditor(true);
      const filled = GuiTool.getChartMaxModeSize(null);
      const tall = GuiTool.getChartMaxModeSize(null, false, 0.5);

      expect(tall.height).toBe(filled.height);
      expect(tall.width).toBe(Math.floor(filled.height * 0.5));
   });
});
