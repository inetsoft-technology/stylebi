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
import { anchoredLaneHeight, isAnchoredAssemblyType, isAnchoredChromeSuppressed, isAnchoredDesign, isAnchoredResident, isCornerKebab, MiniToolbarService }
   from "./mini-toolbar.service";

// The anchored set, asserted explicitly rather than left implied. It is now permanent rather than a
// rollout stage: every type with a title lane is in it, and the range slider is the one deliberate
// exclusion.
describe("isAnchoredAssemblyType", () => {
   it("anchors every type with a title lane", () => {
      expect(isAnchoredAssemblyType("VSChart")).toBe(true);
      expect(isAnchoredAssemblyType("VSTable")).toBe(true);
      expect(isAnchoredAssemblyType("VSCrosstab")).toBe(true);
      expect(isAnchoredAssemblyType("VSCalcTable")).toBe(true);
      expect(isAnchoredAssemblyType("VSSelectionList")).toBe(true);
      expect(isAnchoredAssemblyType("VSSelectionTree")).toBe(true);
      expect(isAnchoredAssemblyType("VSSelectionContainer")).toBe(true);
      expect(isAnchoredAssemblyType("VSCalendar")).toBe(true);
   });

   it("matches case-insensitively, as the Tool.equalsIgnoreCase calls it replaces did", () => {
      expect(isAnchoredAssemblyType("vschart")).toBe(true);
      expect(isAnchoredAssemblyType("VSCHART")).toBe(true);
      expect(isAnchoredAssemblyType("vstable")).toBe(true);
   });

   it("never anchors the range slider, which is excluded from the rollout permanently", () => {
      // Case 4: alone among the eight it declares no titleVisible, so it has no lane to anchor into.
      expect(isAnchoredAssemblyType("VSRangeSlider")).toBe(false);
   });

   // A laneless type must stay out of the set. Deleting the type test outright — which this
   // predicate's comment used to promise — would make isAnchoredChromeSuppressed true for every one
   // of these under the gate, emptying the toolbars they ship with today.
   it("does not anchor a type with no title lane", () => {
      expect(isAnchoredAssemblyType("VSText")).toBe(false);
      expect(isAnchoredAssemblyType("VSGauge")).toBe(false);
      expect(isAnchoredAssemblyType("VSImage")).toBe(false);
   });

   it("does not throw on a missing objectType", () => {
      expect(isAnchoredAssemblyType(null)).toBe(false);
      expect(isAnchoredAssemblyType(undefined)).toBe(false);
      expect(isAnchoredAssemblyType("")).toBe(false);
   });
});

// The gate-and-type half the two lane predicates are built from, and the whole of what the action
// layer asks: the strip's shape is a property of the assembly, so it holds in the five mount sites
// that float the strip as well as in the one that anchors it.
describe("isAnchoredDesign", () => {
   it("is true for an anchored type under the gate, at no lane at all", () => {
      expect(isAnchoredDesign("VSChart", true)).toBe(true);
      expect(isAnchoredDesign("VSSelectionList", true)).toBe(true);
   });

   it("is false with the gate off", () => {
      expect(isAnchoredDesign("VSChart", false)).toBe(false);
   });

   it("is false for a type outside the anchored set", () => {
      expect(isAnchoredDesign("VSRangeSlider", true)).toBe(false);
      expect(isAnchoredDesign("VSText", true)).toBe(false);
   });
});

describe("isAnchoredResident", () => {
   it("is false when the modern gate is off, regardless of lane", () => {
      expect(isAnchoredResident("VSChart", false, 30)).toBe(false);
   });

   it("is false for a type outside the anchored set, however tall its lane", () => {
      expect(isAnchoredResident("VSRangeSlider", true, 30)).toBe(false);
   });

   it("is false at the dense lane, which cannot hold the strip", () => {
      expect(isAnchoredResident("VSChart", true, 20)).toBe(false);
   });

   it("is true at the compact and comfortable lanes", () => {
      expect(isAnchoredResident("VSChart", true, 26)).toBe(true);
      expect(isAnchoredResident("VSChart", true, 30)).toBe(true);
   });

   // the compact lane IS the threshold, so a pixel either side decides it and nothing else does
   it("switches on exactly at the threshold", () => {
      expect(isAnchoredResident("VSChart", true, 25)).toBe(false);
      expect(isAnchoredResident("VSChart", true, 26)).toBe(true);
      expect(isAnchoredResident("VSChart", true, 27)).toBe(true);
   });

   it("anchors a lane that holds the strip exactly, and one pixel over", () => {
      expect(isAnchoredResident("VSChart", true, 26)).toBe(true);
      expect(isAnchoredResident("VSChart", true, 27)).toBe(true);
   });

   it("is false at a zero lane, which is what a hidden title resolves to", () => {
      expect(isAnchoredResident("VSChart", true, 0)).toBe(false);
   });
});

// The other half of the split. Deliberately not the negation of isAnchoredResident: negation would be
// true for every non-anchored type and every gate-off assembly, stripping toolbars that ship today.
describe("isAnchoredChromeSuppressed", () => {
   it("is true for an anchored type whose lane cannot hold the strip", () => {
      expect(isAnchoredChromeSuppressed("VSChart", true, 20, 33)).toBe(true);
      expect(isAnchoredChromeSuppressed("VSChart", true, 25, 33)).toBe(true);
   });

   it("is true at a zero lane, which is what a hidden title resolves to", () => {
      expect(isAnchoredChromeSuppressed("VSChart", true, 0, 33)).toBe(true);
   });

   it("is false at the height floor, where the corner kebab draws", () => {
      expect(isAnchoredChromeSuppressed("VSChart", true, 0, 34)).toBe(false);
   });

   it("is false when the lane holds the strip even below the floor", () => {
      expect(isAnchoredChromeSuppressed("VSChart", true, 26, 33)).toBe(false);
   });

   it("is false once the lane holds the strip", () => {
      expect(isAnchoredChromeSuppressed("VSChart", true, 26, 33)).toBe(false);
      expect(isAnchoredChromeSuppressed("VSChart", true, 30, 33)).toBe(false);
   });

   it("is false with the gate off, so a legacy assembly keeps its toolbar", () => {
      expect(isAnchoredChromeSuppressed("VSChart", false, 20, 31)).toBe(false);
   });

   it("is false for a type outside the anchored set, so its toolbar is untouched", () => {
      expect(isAnchoredChromeSuppressed("VSRangeSlider", true, 20, 31)).toBe(false);
   });

   it("is false for a laneless type under the gate, whose toolbar must be untouched", () => {
      expect(isAnchoredChromeSuppressed("VSText", true, 0, 31)).toBe(false);
      expect(isAnchoredChromeSuppressed("VSGauge", true, 0, 31)).toBe(false);
   });
});

describe("anchoredLaneHeight", () => {
   it("is the title format height when the title is visible", () => {
      expect(anchoredLaneHeight(<any> {titleVisible: true, titleFormat: {height: 26}})).toBe(26);
   });

   it("is zero when the title is hidden, whatever the format says", () => {
      expect(anchoredLaneHeight(<any> {titleVisible: false, titleFormat: {height: 30}})).toBe(0);
   });

   it("is zero for a model with no title lane at all", () => {
      expect(anchoredLaneHeight(<any> {})).toBe(0);
   });

   it("is zero when titleVisible is absent, which is a model with no lane to anchor into", () => {
      expect(anchoredLaneHeight(<any> {titleFormat: {height: 30}})).toBe(0);
   });

   it("rounds a fractional lane, which the composer's drag path produces at zoom", () => {
      expect(anchoredLaneHeight(<any> {titleVisible: true, titleFormat: {height: 25.97}})).toBe(26);
      expect(anchoredLaneHeight(<any> {titleVisible: true, titleFormat: {height: 25.4}})).toBe(25);
   });
});

// The selection component has two kebabs: the anchored strip the container mounts, and an inline
// mini-menu in its own header (vs-selection.component.html, .selection-list__header-buttons). They
// are mutually exclusive — the inline one renders only for dropdown and container-child selections,
// which are exactly the cases isMiniToolbarVisible() excludes. Neither file states the other's half
// of that contract, so it is asserted here.
describe("isMiniToolbarVisible: the anchored strip and the inline header kebab never co-render", () => {
   const service = new MiniToolbarService(
      { runOutsideAngular: (fn: () => any) => fn() } as any);

   // isMiniToolbarVisible reads only these four fields, so a literal is clearer than a full mock.
   const selection = (overrides: any = {}) => Object.assign(
      { objectType: "VSSelectionList", enabled: true, dropdown: false, containerType: null },
      overrides) as any;

   it("suppresses the anchored strip for a dropdown selection, which mounts the inline kebab", () => {
      expect(service.isMiniToolbarVisible(selection({ dropdown: true }))).toBe(false);
   });

   it("suppresses the anchored strip for a container child, which mounts the inline kebab", () => {
      expect(service.isMiniToolbarVisible(
         selection({ containerType: "VSSelectionContainer" }))).toBe(false);
   });

   it("allows the anchored strip for a standalone selection, which mounts no inline kebab", () => {
      expect(service.isMiniToolbarVisible(selection())).toBe(true);
   });
});

describe("isCornerKebab", () => {
   const ANCHORED = ["VSChart", "VSTable", "VSCrosstab", "VSCalcTable", "VSSelectionList",
                     "VSSelectionTree", "VSSelectionContainer", "VSCalendar"];

   it("puts every anchored type in the corner when its title is hidden", () =>
      ANCHORED.forEach(t => expect(isCornerKebab(t, true, 0, 200)).toBe(true)));
   it("uses the corner below the lane minimum", () =>
      expect(isCornerKebab("VSChart", true, 25, 200)).toBe(true));
   it("leaves a lane that holds the strip to the lane", () =>
      expect(isCornerKebab("VSChart", true, 26, 200)).toBe(false));
   it("draws nothing below the height floor", () =>
      expect(isCornerKebab("VSChart", true, 0, 33)).toBe(false));
   it("starts exactly at the floor", () =>
      expect(isCornerKebab("VSChart", true, 0, 34)).toBe(true));
   it("is false with the gate off", () =>
      expect(isCornerKebab("VSChart", false, 0, 200)).toBe(false));
   it("is false outside the anchored set", () => {
      expect(isCornerKebab("VSRangeSlider", true, 0, 200)).toBe(false);
      expect(isCornerKebab("VSText", true, 0, 200)).toBe(false);
   });
});

// getActionsWidth() is called from templates for every object on every change detection;
// #84703: the enlarged strip's width, from its buttons and the kebab's box
describe("MiniToolbarService.getEnlargedStripWidth", () => {
   const service = () => new MiniToolbarService({ runOutsideAngular: (f: any) => f() } as any);
   const action = (id: string, visible = true) => ({ id: () => id, visible: () => visible });

   it("is a button each, then the kebab's 22px box and 5px inset", () => {
      const group = { visible: true, actions: [action("a"), action("b"), action("c"),
                                                action("more actions")] } as any;
      const button = 18 + 2 * 2 + 2 * 0.5 * (parseInt(
         getComputedStyle(document.documentElement)["font-size"], 10) || 16);

      expect(service().getEnlargedStripWidth([group])).toBe(3 * button + 27);
   });

   it("skips an action that is not visible and a strip with no kebab", () => {
      const group = { visible: true, actions: [action("a"), action("b", false)] } as any;
      const none = { visible: false, actions: [action("c")] } as any;
      const width = service().getEnlargedStripWidth([group, none]);

      expect(width).toBeGreaterThan(30);
      expect(width).toBe(service().getEnlargedStripWidth([group]));
      expect(service().getEnlargedStripWidth([])).toBe(0);
   });
});

// reading the computed style each time forced a page-wide style recalculation while charts
// were replacing their pictures.
describe("MiniToolbarService.getActionsWidth root font size", () => {
   afterEach(() => vi.restoreAllMocks());

   it("should read the root font size once for repeated calls", () => {
      const service = new MiniToolbarService({ runOutsideAngular: (f: any) => f() } as any);
      const spy = vi.spyOn(window, "getComputedStyle");
      const actions = [{ visible: true, actions: [{ visible: () => true }, { visible: () => true }] }] as any;

      const first = service.getActionsWidth(actions);

      for(let i = 0; i < 50; i++) {
         expect(service.getActionsWidth(actions)).toBe(first);
      }

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("should remove its resize listener when destroyed", () => {
      const service = new MiniToolbarService({ runOutsideAngular: (f: any) => f() } as any);
      const remove = vi.spyOn(window, "removeEventListener");
      service.getActionsWidth(
         [{ visible: true, actions: [{ visible: () => true }] }] as any);

      service.ngOnDestroy();

      expect(remove).toHaveBeenCalledWith("resize", expect.any(Function));
   });
});
