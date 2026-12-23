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
import { EventEmitter } from "@angular/core";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import { AssemblyActionEvent } from "../../common/action/assembly-action-event";
import { DateTipHelper } from "./data-tip/date-tip-helper";
import { makeComponent, makeDataTipService, makeObjectFormat, makeVSObject, makeVsInfo }
   from "./vs-object-container.component.test-helpers";

// Bug #76461 / #76458: a max-mode (enlarged) assembly and a different assembly's active
// Data Tip popup both received the identical +99999 z-index boost from
// getContainerZIndex(), so whichever assembly's own base zIndex() happened to be numerically
// higher won the stacking comparison -- nothing guaranteed the Data Tip always rendered on
// top of a merely-enlarged sibling.
describe("VSObjectContainer z-index boost tiering", () => {
   it("gives an active Data Tip a strictly higher z-index than a max-mode sibling with a higher base zIndex", () => {
      // Reproduces the reported bug directly: the enlarged chart's own base zIndex (10) is
      // *higher* than the data tip target's base zIndex (5) -- exactly the scenario that used
      // to let the max-mode chart win and hide the popup.
      const dataTipSvc = makeDataTipService({ dataTipName: "Chart2" });
      dataTipSvc.isCurrentDataTip = vi.fn((name: string) => name === "Chart2");
      const { comp } = makeComponent({ dataTipSvc });

      const maxModeChart = makeVSObject({
         absoluteName: "Chart1", objectFormat: { zIndex: 10 } as any,
         ...( { maxMode: true } as any),
      });
      const dataTipTarget = makeVSObject({ absoluteName: "Chart2", objectFormat: { zIndex: 5 } as any });

      expect(comp.needsZIndexBoost(maxModeChart)).toBe(true);
      expect(comp.needsZIndexBoost(dataTipTarget)).toBe(true);

      const maxModeContainerZIndex = comp.getContainerZIndex(maxModeChart);
      const dataTipContainerZIndex = comp.getContainerZIndex(dataTipTarget);

      expect(dataTipContainerZIndex).toBeGreaterThan(maxModeContainerZIndex);
   });

   it("still boosts a max-mode assembly, but only to the single (non-data-tip) tier when no data tip is active", () => {
      const { comp } = makeComponent();
      const maxModeChart = makeVSObject({
         absoluteName: "Chart1", objectFormat: { zIndex: 10 } as any, ...( { maxMode: true } as any),
      });

      expect(comp.getContainerZIndex(maxModeChart)).toBe(10 + DateTipHelper.getPopUpContentBoostZIndex());
   });

   it("gives a plain (non-boosted, non-max-mode, non-data-tip) assembly its own zIndex unchanged", () => {
      const { comp } = makeComponent();
      const plain = makeVSObject({ absoluteName: "Chart1", objectFormat: { zIndex: 42 } as any });

      expect(comp.getContainerZIndex(plain)).toBe(42);
   });

   it("boosts an embedded viewsheet containing the active data tip to the same higher tier as the data tip itself", () => {
      const dataTipSvc = makeDataTipService({ dataTipName: "VS1.Chart2" });
      const { comp } = makeComponent({ dataTipSvc });
      const embeddedVs = makeVSObject({
         absoluteName: "VS1", objectType: "VSViewsheet", objectFormat: { zIndex: 3 } as any,
      });

      expect(comp.needsZIndexBoost(embeddedVs)).toBe(true);
      expect(comp.getContainerZIndex(embeddedVs)).toBe(3 + DateTipHelper.getPopUpContentBoostZIndex() * 2);
   });
});

// Bug: the mini-toolbar of an assembly inside an embedded viewsheet is painted 28px *above*
// that viewsheet's box (MiniToolbar.topY / the forceAbove binding) but is ranked inside the
// embedded viewsheet assembly's own stacking context, so an outer assembly with a higher
// z-index painted over it. Verified in a browser against Examples/Hurricane: the toolbar stayed
// occluded even at z-index 999999, because no descendant z-index can escape its context --
// which is why the #75916 MINI_TOOLBAR_MIN_ZINDEX floor cannot address this case and the
// embedded viewsheet's own container has to be lifted instead.
describe("VSObjectContainer embedded-viewsheet hover boost", () => {
   const embeddedVs = () => makeVSObject({
      absoluteName: "Map1", objectType: "VSViewsheet", objectFormat: { zIndex: 6 } as any,
   });

   it("leaves an un-hovered embedded viewsheet at its authored z-index", () => {
      const { comp } = makeComponent();
      expect(comp.getContainerZIndex(embeddedVs())).toBe(6);
   });

   it("lifts a hovered embedded viewsheet above an outer sibling that outranks it", () => {
      const { comp } = makeComponent();
      const vs = embeddedVs();
      // Examples/Hurricane's real z-order: Map1=6 but Image1/Image2=1006/1007 and, in the
      // reported case, the banner text outranked the embedded viewsheet too.
      const outerSibling = makeVSObject({ absoluteName: "Text2", objectFormat: { zIndex: 1005 } as any });

      comp.onMouseEnter(vs, null);

      expect(comp.isHoveredEmbeddedViewsheet(vs)).toBe(true);
      expect(comp.getContainerZIndex(vs)).toBeGreaterThan(comp.getContainerZIndex(outerSibling));
      // the toolbar of an assembly inside it rides along on the lifted context
      expect(comp.getMiniToolbarZIndex(vs)).toBeGreaterThan(comp.getContainerZIndex(outerSibling));
   });

   it("restores the authored z-index on mouseleave so outer assemblies layer normally again", () => {
      const { comp } = makeComponent();
      const vs = embeddedVs();

      comp.onMouseEnter(vs, null);
      comp.onMouseLeave(vs);

      expect(comp.isHoveredEmbeddedViewsheet(vs)).toBe(false);
      expect(comp.getContainerZIndex(vs)).toBe(6);
   });

   it("does not boost a non-embedded-viewsheet assembly on hover", () => {
      const { comp } = makeComponent();
      const chart = makeVSObject({ absoluteName: "Chart1", objectFormat: { zIndex: 6 } as any });

      comp.onMouseEnter(chart, null);

      expect(comp.isHoveredEmbeddedViewsheet(chart)).toBe(false);
      expect(comp.getContainerZIndex(chart)).toBe(6);
   });

   it("only boosts the embedded viewsheet actually hovered", () => {
      const { comp } = makeComponent();
      const hovered = embeddedVs();
      const other = makeVSObject({
         absoluteName: "Viewsheet1", objectType: "VSViewsheet", objectFormat: { zIndex: 1008 } as any,
      });

      comp.onMouseEnter(hovered, null);

      expect(comp.getContainerZIndex(other)).toBe(1008);
      expect(comp.onMouseLeave(other as any)).toBeUndefined();
      // a mouseleave from a *different* embedded viewsheet must not clear the hovered one
      expect(comp.isHoveredEmbeddedViewsheet(hovered)).toBe(true);
   });

   it("keeps the hover boost below the pop-component/data-tip tiers", () => {
      const { comp } = makeComponent();
      const vs = embeddedVs();

      comp.onMouseEnter(vs, null);

      expect(comp.getContainerZIndex(vs)).toBeLessThan(6 + DateTipHelper.getPopUpContentBoostZIndex());
   });
});

// The lane rule lives here, at the one mount site that puts the strip inside the title lane. The
// five that float it (composer, binding pane, both wizard panes, embedded chart) render the same
// action list and must not lose their toolbar to a lane they never use, so asking this in the
// shared action layer is what emptied the composer's floating toolbar at dense.
describe("VSObjectContainer anchored-lane chrome suppression", () => {
   const anchored = (laneHeight: number, vizModern = true, objectType = "VSChart") =>
      makeVSObject({
         objectType,
         ...({ vizModern, titleVisible: true, titleFormat: { height: laneHeight } } as any),
      });

   it("suppresses the strip when the lane cannot hold it", () => {
      const { comp } = makeComponent();

      expect(comp.isChromeSuppressed(anchored(20))).toBe(false);
      expect(comp.isCornerKebab(anchored(20))).toBe(true);
      expect(comp.isChromeSuppressed(anchored(23))).toBe(false);
      expect(comp.isCornerKebab(anchored(23))).toBe(true);
   });

   it("draws the strip once the lane holds it, and anchors it", () => {
      const { comp } = makeComponent();

      expect(comp.isChromeSuppressed(anchored(24))).toBe(false);
      expect(comp.isChromeSuppressed(anchored(30))).toBe(false);
      expect(comp.isKebabResident(anchored(30))).toBe(true);
   });

   it("moves a hidden title, which resolves to a zero lane, to the corner", () => {
      const { comp } = makeComponent();
      const titleHidden = makeVSObject({
         ...({ vizModern: true, titleVisible: false, titleFormat: { height: 30 } } as any),
      });

      expect(comp.isChromeSuppressed(titleHidden)).toBe(false);
      expect(comp.isCornerKebab(titleHidden)).toBe(true);
   });

   it("still suppresses a card under the action floor", () => {
      const { comp } = makeComponent();
      const short = makeVSObject({
         objectFormat: makeObjectFormat({ height: 31 }),
         ...({ vizModern: true, titleVisible: false, titleFormat: { height: 30 } } as any),
      });

      expect(comp.isChromeSuppressed(short)).toBe(true);
      expect(comp.isCornerKebab(short)).toBe(false);
   });

   it("leaves a short lane alone when the gate is off", () => {
      const { comp } = makeComponent();

      expect(comp.isChromeSuppressed(anchored(20, false))).toBe(false);
   });

   it("leaves a type outside the anchored set alone at a short lane", () => {
      const { comp } = makeComponent();

      expect(comp.isChromeSuppressed(anchored(20, true, "VSRangeSlider"))).toBe(false);
      expect(comp.isChromeSuppressed(anchored(0, true, "VSText"))).toBe(false);
   });
});

// A shrunk table in a bottom-tabs tab publishes how far its card draws below objectFormat.top;
// a marked table's strip and focus outline follow the card, an unmarked table's stay put.
describe("VSObjectContainer chrome on a shifted table card", () => {
   const scrollless = { scrollHeight: 600, clientHeight: 600 } as any;

   const shiftedTable = (overrides: any = {}): any => Object.assign(makeVSObject({
      absoluteName: "Table1",
      objectType: "VSTable",
      objectFormat: makeObjectFormat({ top: 40, left: 250, width: 400, height: 300 }),
      container: "Tab1",
      containerType: "VSTab",
   }), {
      vizModern: true,
      shrink: true,
      titleVisible: true,
      titleFormat: { height: 30 },
      padding: { top: 12, left: 10, bottom: 12, right: 6 },
      objectHeight: 180,
      cardTopShift: 120,
   }, overrides);

   const viewerComponent = (obj: any) => {
      const { comp } = makeComponent({
         context: { viewer: true, preview: false, binding: false } as any,
         vsObjectActions: [{ showingActions: [], toolbarActions: [] } as any],
      });
      comp.containerRef = scrollless;
      comp.vsInfo = makeVsInfo([obj]);
      return comp;
   };

   it("anchors a marked table's strip in the title lane of the shifted card", () => {
      const obj = shiftedTable();
      const comp = viewerComponent(obj);

      expect(comp.isToolbarAnchored(obj)).toBe(true);
      // card top, then the lane's inset top and the centring (30 - 26) / 2, less the 6px lift that
      // centres the lane between the card edge and the grid (half the 12px top inset)
      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 120 + 12 + 2 - 6);
   });

   it("keeps the strip on objectFormat.top when nothing or zero is published", () => {
      for(const cardTopShift of [undefined, 0]) {
         const obj = shiftedTable({ cardTopShift });
         const comp = viewerComponent(obj);

         expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 2 - 6);
         expect(comp.getVsObjectPosition(obj, 0, true)).toBe(40);
      }
   });

   it("leaves the strip's horizontal geometry alone", () => {
      const obj = shiftedTable({ realWidth: 320 });
      const comp = viewerComponent(obj);

      expect(comp.getToolbarLeft(obj, 0)).toBe(250 + 10);
      expect(comp.getAnchoredToolbarWidth(obj)).toBe(320 - 10 - 6);
   });

   it("puts a marked table's focus outline on the shifted card", () => {
      const obj = shiftedTable();
      const comp = viewerComponent(obj);

      expect(comp.getVsObjectPosition(obj, 0, true)).toBe(40 + 120);
      expect(comp.getVsObjectPosition(obj, 0, false)).toBe(250);
      expect(comp.getVsObjectHeight(obj)).toBe(300 - 120);
   });

   it("ends the outline on the card bottom for a crosstab with a hidden title", () => {
      // objectHeight is published before the crosstab takes its hidden title off the card
      const obj = shiftedTable({
         absoluteName: "Crosstab1", objectType: "VSCrosstab", titleVisible: false,
         objectHeight: 194, cardTopShift: 126,
      });
      const comp = viewerComponent(obj);

      expect(comp.getVsObjectPosition(obj, 0, true)).toBe(40 + 126);
      expect(comp.getVsObjectPosition(obj, 0, true) + comp.getVsObjectHeight(obj)).toBe(40 + 300);
   });

   it("still moves the outline at dense, where the lane holds only the corner kebab", () => {
      const obj = shiftedTable({ titleFormat: { height: 20 } });
      const comp = viewerComponent(obj);

      expect(comp.isChromeSuppressed(obj)).toBe(false);
      expect(comp.isCornerKebab(obj)).toBe(true);
      expect(comp.getVsObjectPosition(obj, 0, true)).toBe(40 + 120);
   });

   it("leaves an unmarked table's floating strip and outline where they were", () => {
      const obj = shiftedTable({ vizModern: false, padding: undefined, cardTopShift: 200 });
      const comp = viewerComponent(obj);

      expect(comp.isToolbarAnchored(obj)).toBe(false);
      expect(comp.getToolbarTop(obj, 0)).toBe(40);
      expect(comp.getVsObjectPosition(obj, 0, true)).toBe(40);
      expect(comp.getVsObjectHeight(obj)).toBe(180);
   });

   it("ignores a stale shift in max mode", () => {
      const obj = shiftedTable({ maxMode: true });
      const comp = viewerComponent(obj);

      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 2 - 6);
      expect(comp.getVsObjectPosition(obj, 0, true)).toBeNull();
   });

   it("does not lift the strip of a classic table or of a table with no title shown", () => {
      for(const o of [{ vizModern: false }, { titleVisible: false }]) {
         const obj = shiftedTable(o);
         const comp = viewerComponent(obj);

         if(comp.isToolbarAnchored(obj)) {
            expect(comp.getToolbarTop(obj, 0)).toBe(40 + 120 + 12 + 2);
         }
      }
   });

   it("keeps the outline height rule for assemblies without a shift", () => {
      const comp = viewerComponent(shiftedTable());
      const list = makeVSObject({ objectType: "VSSelectionList", ...({ objectHeight: 30 } as any) });
      const chart = makeVSObject({ objectType: "VSChart" });

      expect(comp.getVsObjectHeight(list)).toBe(30);
      expect(comp.getVsObjectHeight(chart)).toBe(100);
      expect(comp.getVsObjectHeight(shiftedTable({ cardTopShift: undefined }))).toBe(180);
   });
});

describe("VSObjectContainer corner kebab", () => {
   const scrollless = { scrollHeight: 600, clientHeight: 600 } as any;

   const cornerObject = (overrides: any = {}): any => Object.assign(makeVSObject({
      absoluteName: "Chart1",
      objectType: "VSChart",
      objectFormat: makeObjectFormat({ top: 40, left: 250, width: 400, height: 300 }),
   }), {
      vizModern: true,
      titleVisible: false,
      titleFormat: { height: 30 },
      padding: { top: 12, left: 10, bottom: 12, right: 6 },
   }, overrides);

   const viewerComponent = (obj: any) => {
      const { comp } = makeComponent({
         context: { viewer: true, preview: false, binding: false } as any,
         vsObjectActions: [{ showingActions: [], toolbarActions: [] } as any],
      });
      comp.containerRef = scrollless;
      comp.vsInfo = makeVsInfo([obj]);
      return comp;
   };

   it("places an untitled chart's kebab in the corner", () => {
      const obj = cornerObject();
      const comp = viewerComponent(obj);

      expect(comp.isChromeSuppressed(obj)).toBe(false);
      expect(comp.isCornerKebab(obj)).toBe(true);
      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 2);   // (30 - 26) / 2, as the strip
      expect(comp.getToolbarLeft(obj, 0)).toBe(250 + 10);
      expect(comp.getCornerToolbarWidth(obj)).toBe(400 - 10 - 6 - 4);
   });

   it("uses the corner for a visible lane under 24px", () => {
      const obj = cornerObject({ titleVisible: true, titleFormat: { height: 20 } });
      const comp = viewerComponent(obj);

      expect(comp.isCornerKebab(obj)).toBe(true);
      expect(comp.isChromeSuppressed(obj)).toBe(false);
   });

   it("draws nothing for an untitled chart under 32px", () => {
      const obj = cornerObject({ objectFormat: makeObjectFormat({ height: 30 }) });
      const comp = viewerComponent(obj);

      expect(comp.isChromeSuppressed(obj)).toBe(true);
      expect(comp.isCornerKebab(obj)).toBe(false);
   });

   it("drops a shifted card's corner by its card shift", () => {
      const obj = cornerObject({ absoluteName: "Table1", objectType: "VSTable", cardTopShift: 120 });
      const comp = viewerComponent(obj);

      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 120 + 12 + 2);
   });

   it("leaves a chart's top label room out of the corner kebab's inset", () => {
      const obj = cornerObject({ padding: { top: 18, left: 10, bottom: 12, right: 6 },
                                 topLabelOverhang: 6 });
      const comp = viewerComponent(obj);

      // the same height as the strip of the chart with its title shown (padding.top 12)
      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 2);
   });

   it("keeps the corner inset when the hidden title has no configured lane", () => {
      const obj = cornerObject({ titleFormat: { height: 0 } });
      const comp = viewerComponent(obj);

      expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 4);
   });

   describe("rich title lane", () => {
      const richChart = (overrides: any = {}): any => cornerObject({
         titleVisible: true, richTitle: { rows: [] }, ...overrides,
      });

      it("marks the lane of an anchored chart with a rich title", () => {
         const obj = richChart();
         const comp = viewerComponent(obj);

         expect(comp.isToolbarAnchored(obj)).toBe(true);
         expect(comp.hasRichTitleLane(obj)).toBe(true);
      });

      it("leaves a plain-title chart beside it unchanged", () => {
         const obj = richChart({ richTitle: undefined });
         const comp = viewerComponent(obj);

         expect(comp.isToolbarAnchored(obj)).toBe(true);
         expect(comp.hasRichTitleLane(obj)).toBe(false);
      });

      it("does not mark a strip that is not anchored", () => {
         const obj = richChart({ vizModern: false });
         const comp = viewerComponent(obj);

         expect(comp.isToolbarAnchored(obj)).toBe(false);
         expect(comp.hasRichTitleLane(obj)).toBe(false);
      });

      // a 56px lane, where a plain title centres the strip 15px down
      const twoRows = (rowHeights: number[]): any => richChart({
         titleFormat: { height: 56 }, richTitle: { rowHeights, cells: [] },
      });

      it("keeps the strip on row 1 of a two-row lane with a small first row", () => {
         // a 13pt label over a 30pt figure, and a 16pt label over a row with a chip
         for(const rowHeights of [[18, 38], [21, 23]]) {
            const obj = twoRows(rowHeights);
            const comp = viewerComponent(obj);

            expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12);
         }
      });

      it("centres the strip on a first row taller than the strip", () => {
         const obj = twoRows([40, 16]);
         const comp = viewerComponent(obj);

         expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 7);   // (40 - 26) / 2
      });

      it("puts the strip at the lane's top inset when the rich title has no rows", () => {
         for(const richTitle of [{ cells: [] }, { rowHeights: [], cells: [] }]) {
            const obj = richChart({ titleFormat: { height: 56 }, richTitle });
            const comp = viewerComponent(obj);

            expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12);
         }
      });

      it("keeps a plain anchored lane's centring", () => {
         const obj = richChart({ titleFormat: { height: 56 }, richTitle: undefined });
         const comp = viewerComponent(obj);

         expect(comp.getToolbarTop(obj, 0)).toBe(40 + 12 + 15);   // (56 - 26) / 2
      });

      it("the anchored width on a rich lane clears an info button", () => {
         const infoRun = {
            text: "", x: 10, top: 5, width: 14, height: 14, ascent: 11, cssFont: "", color: "",
            kind: "symbol", path: "M0 0", tooltip: "About revenue"
         };
         const richTitle = (runs: any[]) => ({
            offsetY: 0, rowHeights: [24],
            cells: [{ row: 0, x: 300, y: 0,
                      lines: [{ x: 50, top: 0, width: 80, height: 24, runs }] }]
         });
         const titleFormat = { height: 30, padding: { top: 0, left: 6, bottom: 0, right: 0 },
                               border: { left: "1px solid #000" } };
         const obj = richChart({ titleFormat, richTitle: richTitle([infoRun]) });
         const comp = viewerComponent(obj);
         const lane = 400 - 10 - 6;

         // the pill is not measured yet
         expect(comp.getAnchoredToolbarWidth(obj)).toBe(lane);

         comp.setPillWidth(obj, 60);

         // the button spans 300 + 50 + 5 .. + 24 in the title, 7px in from the lane
         expect(comp.getAnchoredToolbarWidth(obj)).toBe(7 + 355 - 4);

         const plain = richChart({ titleFormat, richTitle: richTitle([]) });
         const plainComp = viewerComponent(plain);
         plainComp.setPillWidth(plain, 60);
         expect(plainComp.getAnchoredToolbarWidth(plain)).toBe(lane);
         expect(comp.getRevealShift(obj)).toBe(0);
         expect(plainComp.getRevealShift(plain)).toBe(0);
      });

      // an enlarged chart's row 1 keeps a lead clear for the way back at the lane's end
      it("keeps the whole lane at rest when row 1 keeps a lead, and steps aside only revealed", () => {
         const infoRun = {
            text: "", x: 10, top: 5, width: 14, height: 14, ascent: 11, cssFont: "", color: "",
            kind: "symbol", path: "M0 0", tooltip: "About revenue"
         };
         const richTitle = (runs: any[]) => ({
            offsetY: 0, rowHeights: [24], lead: 150,
            cells: [{ row: 0, x: 150, y: 0,
                      lines: [{ x: 50, top: 0, width: 80, height: 24, runs }] }]
         });
         const titleFormat = { height: 30, padding: { top: 0, left: 6, bottom: 0, right: 0 },
                               border: { left: "1px solid #000" } };
         const obj = richChart({ titleFormat, richTitle: richTitle([infoRun]), maxMode: true });
         const comp = viewerComponent(obj);
         const lane = 400 - 10 - 6;

         // the marker, the gap and the pill (150) cover the button at 7 + 150 + 50 + 5
         comp.setPillWidth(obj, 150);

         expect(comp.getAnchoredToolbarWidth(obj)).toBe(lane);
         expect(comp.getRevealShift(obj)).toBe(lane - (7 + 205 - 4));

         // a row 1 clear of the pill: nothing to step aside for
         const clear = richChart({ titleFormat, richTitle: richTitle([]), maxMode: true });
         const clearComp = viewerComponent(clear);
         clearComp.setPillWidth(clear, 150);
         expect(clearComp.getAnchoredToolbarWidth(clear)).toBe(lane);
         expect(clearComp.getRevealShift(clear)).toBe(0);
      });
   });

   describe.each(["VSTable", "VSCrosstab", "VSCalcTable"])("rich title lane of a %s", (objectType) => {
      const richTable = (richTitle: any, overrides: any = {}): any => cornerObject({
         absoluteName: "Table1", objectType, titleVisible: true, titleFormat: { height: 60 },
         richTitle, ...overrides,
      });

      it("marks the lane as rich, and a plain one not", () => {
         const obj = richTable({ rowHeights: [40, 16], offsetY: 10, cells: [] });
         expect(viewerComponent(obj).hasRichTitleLane(obj)).toBe(true);

         const plain = richTable(undefined);
         expect(viewerComponent(plain).hasRichTitleLane(plain)).toBe(false);
      });

      it("gets the viewer's Tab steps for its info buttons", () => {
         const html = readFileSync(join(dirname(fileURLToPath(import.meta.url)),
                                        "vs-object-container.component.html"), "utf-8");
         const tag = { VSTable: "vs-table", VSCrosstab: "vs-crosstab", VSCalcTable: "vs-calctable" };
         const open = new RegExp(`<${tag[objectType]}\\s[^<]*>`).exec(html);

         expect(open[0]).toContain('[keyNavigation]="keyNavigation"');
      });

      it("raises the strip as much as the title", () => {
         const top = (richTitle: any) => {
            const obj = richTable(richTitle);
            return viewerComponent(obj).getToolbarTop(obj, 0);
         };

         // centred on row 1, (40 - 26) / 2
         expect(top({ rowHeights: [40, 16], offsetY: 10, cells: [] })).toBe(40 + 12 + 7 - 6);
         expect(top({ rowHeights: [40, 16], offsetY: 2, cells: [] })).toBe(40 + 12 + 7 - 2);
         expect(top({ rowHeights: [40, 16], offsetY: 0, cells: [] })).toBe(40 + 12 + 7);
         // a plain title in the same lane, (60 - 26) / 2
         expect(top(undefined)).toBe(40 + 12 + 17 - 6);
      });

      it("ends the strip left of an info button, on the shrunk card", () => {
         const richTitle = {
            offsetY: 0, rowHeights: [24],
            cells: [{ row: 0, x: 150, y: 0, lines: [{ x: 0, top: 0, width: 80, height: 24, runs: [{
               text: "", x: 5, top: 5, width: 14, height: 14, ascent: 11, cssFont: "", color: "",
               kind: "symbol", path: "M0 0", tooltip: "About revenue" }] }] }]
         };
         const obj = richTable(richTitle, { realWidth: 240 });
         const comp = viewerComponent(obj);
         const lane = 240 - 10 - 6;

         expect(comp.getAnchoredToolbarWidth(obj)).toBe(lane);

         comp.setPillWidth(obj, 60);

         expect(comp.getAnchoredToolbarWidth(obj)).toBe(150 - 4);
         expect(comp.getRevealShift(obj)).toBe(0);
      });
   });

   it("leaves an untitled max-mode selection list on the floating strip", () => {
      const obj = cornerObject({
         absoluteName: "SelectionList1", objectType: "VSSelectionList", maxMode: true,
      });
      const comp = viewerComponent(obj);

      expect(comp.isCornerKebab(obj)).toBe(false);
      expect(comp.isChromeSuppressed(obj)).toBe(false);
      expect(comp.isToolbarAnchored(obj)).toBe(false);
   });

   it("suppresses the corner on mobile", () => {
      const obj = cornerObject();
      const comp = viewerComponent(obj);
      comp.mobile = true;

      expect(comp.isChromeSuppressed(obj)).toBe(true);
      expect(comp.isCornerKebab(obj)).toBe(false);
   });

   it("leaves gate-off assemblies alone", () => {
      const obj = cornerObject({ vizModern: false });
      const comp = viewerComponent(obj);

      expect(comp.isChromeSuppressed(obj)).toBe(false);
      expect(comp.isCornerKebab(obj)).toBe(false);
   });

   it("marks only corner-placed assemblies for the reserve", () => {
      const untitled = cornerObject();
      const titled = cornerObject({ titleVisible: true, titleFormat: { height: 30 } });
      const dropdown = cornerObject({
         absoluteName: "SelectionList1", objectType: "VSSelectionList", dropdown: true,
         titleVisible: false,
      });

      expect(viewerComponent(untitled).isCornerKebab(untitled)).toBe(true);
      expect(viewerComponent(titled).isCornerKebab(titled)).toBe(false);
      expect(viewerComponent(dropdown).isCornerKebab(dropdown)).toBe(false);
   });

   // The reserve follows the template's mount gate, so no gap opens where no kebab draws
   it("reserves the corner only where its kebab can draw", () => {
      const untitled = cornerObject({ enabled: true });
      const comp = viewerComponent(untitled);

      expect(comp.hasCornerReserve(untitled)).toBe(true);

      comp.hideMiniToolbar = true;
      expect(comp.hasCornerReserve(untitled)).toBe(false);

      const disabled = cornerObject({ enabled: false });
      expect(viewerComponent(disabled).hasCornerReserve(disabled)).toBe(false);

      const titled = cornerObject({ enabled: true, titleVisible: true, titleFormat: { height: 30 } });
      expect(viewerComponent(titled).hasCornerReserve(titled)).toBe(false);
   });

   // The title keeps clear of the resident kebab only where that kebab draws in the lane
   // (viz-lane-kebab, #84649): not for a corner kebab, a dropdown, a container child, a disabled or
   // hidden-toolbar object, a classic object, touch or a floating max-mode strip.
   it("reserves the lane kebab only where the resident kebab draws in the title lane", () => {
      const list = (overrides: any = {}) => cornerObject({
         absoluteName: "SelectionList1", objectType: "VSSelectionList", enabled: true,
         titleVisible: true, titleFormat: { height: 30 }, ...overrides,
      });
      const titled = list();
      expect(viewerComponent(titled).hasLaneKebab(titled)).toBe(true);

      const hidden = viewerComponent(titled);
      hidden.hideMiniToolbar = true;
      expect(hidden.hasLaneKebab(titled)).toBe(false);

      const touch = viewerComponent(titled);
      touch.mobile = true;
      expect(touch.hasLaneKebab(titled)).toBe(false);

      for(const other of [
         list({ enabled: false }), list({ vizModern: false }), list({ dropdown: true }),
         list({ containerType: "VSSelectionContainer" }), list({ maxMode: true }),
         list({ titleVisible: false }), list({ titleFormat: { height: 20 } }),
      ])
      {
         expect(viewerComponent(other).hasLaneKebab(other)).toBe(false);
      }
   });
});

// The way back from max mode is a labelled chip at the right end of the strip, past the kebab (#84716).
// It reuses the strip's own close action.
describe("VSObjectContainer exit-enlarged button", () => {
   it("sends the chart's close-max-mode action", () => {
      const { comp } = makeComponent();
      const chart = makeVSObject({ absoluteName: "Chart1", ...({ maxMode: true } as any) });
      const emitted: AssemblyActionEvent<any>[] = [];
      const onAssemblyActionEvent = new EventEmitter<AssemblyActionEvent<any>>();
      onAssemblyActionEvent.subscribe(e => emitted.push(e));
      comp.vsInfo = makeVsInfo([chart]) as any;
      comp.vsObjectActions = [{ onAssemblyActionEvent } as any];

      comp.onLeadingItemClick(chart, { id: "exit-max-mode", icon: "", tooltip: "",
                                       actionId: "chart close-max-mode" });

      expect(emitted.length).toBe(1);
      expect(emitted[0].id).toBe("chart close-max-mode");
      expect(emitted[0].model).toBe(chart);
   });

   it("uses the table's, the crosstab's and the freehand table's own close action", () => {
      for(const [objectType, id] of [["VSTable", "table close-max-mode"],
                                     ["VSCrosstab", "crosstab close-max-mode"],
                                     ["VSCalcTable", "calc-table close-max-mode"]])
      {
         const { comp } = makeComponent();
         const object = makeVSObject({ absoluteName: "T1", objectType, ...({ maxMode: true } as any) });
         const emitted: AssemblyActionEvent<any>[] = [];
         const onAssemblyActionEvent = new EventEmitter<AssemblyActionEvent<any>>();
         onAssemblyActionEvent.subscribe(e => emitted.push(e));
         comp.vsInfo = makeVsInfo([object]) as any;
         comp.vsObjectActions = [{ onAssemblyActionEvent } as any];

         expect(comp.hasMaxModeAction(object)).toBe(true);
         comp.onLeadingItemClick(object, { id: "exit-max-mode", icon: "", tooltip: "", actionId: id });
         expect(emitted[0].id).toBe(id);
      }
   });

   it("uses the selection list's and tree's own close action, so Esc and the toolbar button work (#84696)", () => {
      for(const [objectType, id] of [["VSSelectionList", "selection-list close-max-mode"],
                                     ["VSSelectionTree", "selection-tree close-max-mode"]])
      {
         const { comp } = makeComponent();
         const object = makeVSObject({
            absoluteName: "S1", objectType, vizModern: true, ...({ maxMode: true } as any)
         });
         const emitted: AssemblyActionEvent<any>[] = [];
         const onAssemblyActionEvent = new EventEmitter<AssemblyActionEvent<any>>();
         onAssemblyActionEvent.subscribe(e => emitted.push(e));
         comp.vsInfo = makeVsInfo([object]) as any;
         comp.vsObjectActions = [{ onAssemblyActionEvent } as any];

         expect(comp.hasMaxModeAction(object)).toBe(true);
         expect(comp.getExitableMaxModeObject()).toBe(object);
         expect(comp.isFloatingMaxModeSelection(object)).toBe(true);
         expect(comp.exitActiveMaxMode()).toBe(true);
         expect(emitted.map(e => e.id)).toEqual([id]);
      }
   });

   it("sends the selection container's close action from the viewer toolbar and Esc (#84826)", () => {
      const { comp } = makeComponent();
      const object = makeVSObject({
         absoluteName: "C1", objectType: "VSSelectionContainer", vizModern: true,
         ...({ maxMode: true } as any)
      });
      const emitted: AssemblyActionEvent<any>[] = [];
      const onAssemblyActionEvent = new EventEmitter<AssemblyActionEvent<any>>();
      onAssemblyActionEvent.subscribe(e => emitted.push(e));
      comp.vsInfo = makeVsInfo([object]) as any;
      comp.vsObjectActions = [{ onAssemblyActionEvent } as any];

      expect(comp.hasMaxModeAction(object)).toBe(true);
      expect(comp.getExitableMaxModeObject()).toBe(object);
      expect(comp.exitActiveMaxMode()).toBe(true);
      expect(emitted.map(e => e.id)).toEqual(["selection-container close-max-mode"]);
   });

   it("draws no way back on the card: the viewer toolbar carries the one (#84760)", () => {
      const { comp } = makeComponent();
      const exitOf = (object: any) =>
         comp.getLeadingItems(object).find(item => item.id === "exit-max-mode");
      const modern = (extra: any) => makeVSObject({
         vizModern: true, enabled: true, ...({ maxMode: true } as any), ...extra
      });

      for(const objectType of ["VSSelectionList", "VSSelectionTree"]) {
         const object = modern({ objectType });

         expect(comp.isFloatingMaxModeSelection(object)).toBe(true);
         expect(comp.hasMaxModeAction(object)).toBe(true);
         expect(comp.getLeadingItems(object)).toEqual([]);
      }

      expect(exitOf(modern({ objectType: "VSChart", titleVisible: true,
                             titleFormat: { height: 30 } }))).toBeUndefined();
      expect(exitOf(modern({ objectType: "VSTable", titleVisible: false }))).toBeUndefined();
      expect(exitOf(modern({ objectType: "VSCalcTable" }))).toBeUndefined();
   });

   it("hands the strip the title lane its controls size to (#84716)", () => {
      const { comp } = makeComponent();
      const list = makeVSObject({ objectType: "VSSelectionList", ...({ maxMode: true } as any),
                                  titleVisible: true, titleFormat: { height: 26 } } as any);

      expect(comp.getStripLaneHeight(list)).toBe(26);
      (<any> list).titleVisible = false;
      expect(comp.getStripLaneHeight(list)).toBe(0);
   });

   it("starts the enlarged strip's box at the card's origin and spans the card (#84703)", () => {
      const { comp, miniToolbarSvc } = makeComponent();
      const list = makeVSObject({
         objectType: "VSSelectionList", vizModern: true, enabled: true,
         ...({ maxMode: true } as any)
      });
      list.objectFormat.left = 20;
      list.objectFormat.width = 1381;
      comp.vsObjectActions = [{ showingActions: [] } as any];

      expect(comp.getToolbarLeft(list, 0)).toBe(0);
      expect(comp.getFloatingToolbarWidth(list)).toBe(1381);
      // the title clears the strip alone (#84703, #84760: no pill), never less than the lone
      // kebab's room: 0 strip + 8, floored at 48
      expect(comp.getFloatingReserve(list, 0)).toBe(48);
      (miniToolbarSvc.getEnlargedStripWidth as any).mockReturnValue(141);
      expect(comp.getFloatingReserve(list, 0)).toBe(149);
   });

   it("keeps an enlarged list's title clear of its floating kebab, modern only (#84696)", () => {
      const { comp } = makeComponent();
      const list = (extra: any) => makeVSObject({
         objectType: "VSSelectionList", vizModern: true, enabled: true,
         ...({ maxMode: true } as any), ...extra
      });

      expect(comp.hasFloatingKebab(list({}))).toBe(true);
      expect(comp.hasFloatingKebab(list({ vizModern: false }))).toBe(false);
      expect(comp.hasFloatingKebab(list({ maxMode: false }))).toBe(false);
      expect(comp.hasFloatingKebab(list({ dropdown: true }))).toBe(false);
   });

   it("offers the button only for components whose strip has a close action", () => {
      const { comp } = makeComponent();
      expect(comp.hasMaxModeAction(makeVSObject({ objectType: "VSGauge" } as any))).toBe(false);
      expect(comp.hasMaxModeAction(makeVSObject({ objectType: "VSTable" } as any))).toBe(true);
      expect(comp.hasMaxModeAction(makeVSObject({ objectType: "VSChart" } as any))).toBe(true);
   });
});

// The viewer toolbar's Back to dashboard button and the Escape key return the enlarged component
// through the container.
describe("VSObjectContainer exiting the enlarged component", () => {
   function enlarged(extra: any, withActions = true) {
      const { comp } = makeComponent();
      const object = makeVSObject({ absoluteName: "Chart1", ...({ maxMode: true } as any), ...extra });
      const emitted: AssemblyActionEvent<any>[] = [];
      const onAssemblyActionEvent = new EventEmitter<AssemblyActionEvent<any>>();
      onAssemblyActionEvent.subscribe(e => emitted.push(e));
      comp.vsInfo = makeVsInfo([object]) as any;

      if(withActions) {
         comp.vsObjectActions = [{ onAssemblyActionEvent } as any];
      }

      return { comp, object, emitted };
   }

   it("finds the enlarged modern chart and sends its close action", () => {
      const { comp, object, emitted } = enlarged({ vizModern: true });

      expect(comp.getExitableMaxModeObject()).toBe(object);
      expect(comp.exitActiveMaxMode()).toBe(true);
      expect(emitted.map(e => e.id)).toEqual(["chart close-max-mode"]);
   });

   it("leaves a classic component alone, since its menu says Show Actual Size", () => {
      const { comp, emitted } = enlarged({ vizModern: false });

      expect(comp.getExitableMaxModeObject()).toBeNull();
      expect(comp.exitActiveMaxMode()).toBe(false);
      expect(emitted.length).toBe(0);
   });

   it("has nothing to exit when no component is enlarged or its type has no close action", () => {
      expect(enlarged({ vizModern: true, maxMode: false }).comp.getExitableMaxModeObject())
         .toBeNull();
      expect(enlarged({ vizModern: true, objectType: "VSGauge" }).comp.getExitableMaxModeObject())
         .toBeNull();
   });
});

// A click pins the strip open on the chart and on the table family alike.
describe("VSObjectContainer click pins the strip", () => {
   function click(objectType: string, vizModern = true) {
      const { comp } = makeComponent();
      const object = makeVSObject({ absoluteName: "O1", objectType, vizModern } as any);
      vi.spyOn(comp, "isToolbarAnchored").mockReturnValue(true);
      comp.onObjectMouseDown({ clientX: 5, clientY: 5 } as any);
      comp.onObjectClick(object, { clientX: 5, clientY: 5 } as any);
      return comp.pinnedToolbar;
   }

   it("pins a chart, a table, a crosstab and a freehand table", () => {
      for(const type of ["VSChart", "VSTable", "VSCrosstab", "VSCalcTable"]) {
         expect(click(type)).toBe("O1");
      }
   });

   it("does not pin a classic table or another type", () => {
      expect(click("VSTable", false)).toBeNull();
      expect(click("VSGauge")).toBeNull();
   });
});

// #84709 C4, R6: the strip is centred in the title lane. A selection list, tree and calendar draw
// the lane inside a 1px card border with no inset above it, so the strip top takes that border,
// in the anchored position and in the hidden-title corner position alike; other types add none.
describe("VSObjectContainer strip centring in the title lane (#84709)", () => {
   const scrollless = { scrollHeight: 600, clientHeight: 600 } as any;
   // lane 28 / 32 / 36: the 26px band has 1 / 3 / 5px of clearance, the kebab 3 / 5 / 7
   const lanes: Array<[number, number]> = [[28, 1], [32, 3], [36, 5]];

   const anchoredObject = (objectType: any, lane: number, overrides: any = {}): any =>
      Object.assign(makeVSObject({
         absoluteName: objectType + "1",
         objectType,
         objectFormat: makeObjectFormat({ top: 40, left: 250, width: 400, height: 300 }),
      }), {
         vizModern: true,
         titleVisible: true,
         titleFormat: { height: lane },
         padding: undefined,
      }, overrides);

   const viewerComponent = (obj: any) => {
      const { comp } = makeComponent({
         context: { viewer: true, preview: false, binding: false } as any,
         vsObjectActions: [{ showingActions: [], toolbarActions: [] } as any],
      });
      comp.containerRef = scrollless;
      comp.vsInfo = makeVsInfo([obj]);
      return comp;
   };

   for(const type of ["VSSelectionList", "VSSelectionTree", "VSCalendar"]) {
      it(`adds the 1px card border to the ${type} strip top at every lane`, () => {
         for(const [lane, clearance] of lanes) {
            const obj = anchoredObject(type, lane);
            const comp = viewerComponent(obj);

            expect(comp.isToolbarAnchored(obj)).toBe(true);
            // card top + border + band clearance, so the band sits inside the lane
            expect(comp.getToolbarTop(obj, 0)).toBe(40 + 1 + clearance);
            // kebab centre (strip top + 13) is the lane centre (card top + border + lane / 2)
            expect(comp.getToolbarTop(obj, 0) + 13).toBe(40 + 1 + lane / 2);
         }
      });

      it(`adds the border to the ${type} corner kebab of a hidden title`, () => {
         for(const [lane, clearance] of lanes) {
            const obj = anchoredObject(type, lane, { titleVisible: false });
            const comp = viewerComponent(obj);

            expect(comp.isCornerKebab(obj)).toBe(true);
            expect(comp.getToolbarTop(obj, 0)).toBe(40 + 1 + clearance);
         }
      });
   }

   it("adds no border in max mode, where the strip floats on the object's own top", () => {
      const obj = anchoredObject("VSSelectionList", 32, { maxMode: true });
      const comp = viewerComponent(obj);

      expect(comp.getToolbarTop(obj, 0)).toBe(40);
   });

   it("adds no border to a classic list", () => {
      const obj = anchoredObject("VSSelectionList", 32, { vizModern: false });
      const comp = viewerComponent(obj);

      expect(comp.isToolbarAnchored(obj)).toBe(false);
      expect(comp.getToolbarTop(obj, 0)).toBe(40);
   });

   it("keeps the chart and container strip exact without the border term", () => {
      for(const [lane, clearance] of lanes) {
         const chart = anchoredObject("VSChart", lane, { padding: { top: 12, left: 10, bottom: 12, right: 6 } });
         const container = anchoredObject("VSSelectionContainer", lane);

         expect(viewerComponent(chart).getToolbarTop(chart, 0)).toBe(40 + 12 + clearance);
         expect(viewerComponent(container).getToolbarTop(container, 0)).toBe(40 + clearance);
      }
   });

   it("anchors at dense now that the lane holds the 26px band", () => {
      const obj = anchoredObject("VSSelectionList", 28);
      const comp = viewerComponent(obj);

      expect(comp.isCornerKebab(obj)).toBe(false);
      expect(comp.isToolbarAnchored(obj)).toBe(true);
   });
});
