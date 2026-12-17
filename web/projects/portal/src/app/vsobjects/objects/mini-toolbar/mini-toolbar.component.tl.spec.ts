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
 * MiniToolbar - resident kebab, rendered
 *
 * mini-toolbar.component.spec.ts exercises the component's TS logic (isFocused, actionButtonGroups,
 * kebabAction, showToolbarContainer) by direct construction, with no template/CSS involved. That
 * suite cannot answer "does the kebab actually render where and how it is supposed to at rest" —
 * only a real Angular render, with the component's own compiled SCSS injected into the document,
 * can. This file is that render.
 *
 * Covers (fix-review round):
 *   - SPEC GAP:    kebab renders (and is visible) at rest under the gate; no action button does.
 *   - Critical 1:  the kebab is a child of .mini-toolbar-container, not a sibling — so it inherits
 *                  the pinned 24px row height and button chrome instead of bare btn-sm metrics.
 *   - Important 2: covered in mini-toolbar.component.spec.ts (onKeyUp is pure logic once the
 *                  container element is available); not duplicated here.
 *   - Important 3: .mini-toolbar-container does not render at all for an empty action list — what
 *                  the sub-32px rung of the fit ladder sends down.
 *   - Important 4: bd-selected-cell lands on the exact rendered button for the focused (i, j),
 *                  both before and after the Step 8 restructure's riskiest case — the kebab
 *                  sharing a group with an action button.
 *
 * Resting-kebab invisibility fix: the resting assertions now read the rendered outcome rather than
 * declared values. The invariant that catches this whole failure mode is zeroingAncestors() below —
 * walk from the rendered kebab up to the strip host and require that no ancestor contributes
 * opacity: 0 or visibility: hidden. The version of this suite that shipped the bug asserted a
 * declared opacity: 0 on the container and a declared opacity: 0.55 on the kebab inside it, in the
 * same test, and passed while the kebab rendered at 0 x 0.55 = 0.
 */

import { render } from "@testing-library/angular";
import { readFileSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";

import { AssemblyAction } from "../../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../../common/action/assembly-action-group";
import { TestUtils } from "../../../common/test/test-utils";
import { GuiTool } from "../../../common/util/gui-tool";
import { ChartActions } from "../../action/chart-actions";
import { ComposerContextProviderFactory, ContextProvider } from "../../context-provider.service";
import { VSChartModel } from "../../model/vs-chart-model";
import { PopComponentService } from "../data-tip/pop-component.service";
import { MiniToolbar } from "./mini-toolbar.component";
import { MiniToolbarService } from "./mini-toolbar.service";

function makeAction(id: string, overrides: Partial<AssemblyAction> = {}): AssemblyAction {
   return {
      id: () => id,
      label: () => id,
      icon: () => "icon",
      visible: () => true,
      enabled: () => true,
      action: vi.fn(),
      ...overrides
   };
}

async function renderWithActions(actions: any, anchorInTitleLane: boolean,
                                forceHide: boolean = false, cornerKebab: boolean = false,
                                extraInputs: any = {})
{
   const miniToolbarService = new MiniToolbarService(
      { runOutsideAngular: (fn: () => any) => fn() } as any);

   return render(MiniToolbar, {
      providers: [
         { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
         { provide: MiniToolbarService, useValue: miniToolbarService },
         { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
      ],
      componentInputs: {
         actions,
         top: 10,
         left: 0,
         width: 100,
         assembly: "Chart1",
         anchorInTitleLane,
         cornerKebab,
         forceHide,
         ...extraInputs
      }
   });
}

async function renderToolbar(groups: AssemblyActionGroup[], anchorInTitleLane: boolean,
                             forceHide: boolean = false, cornerKebab: boolean = false)
{
   return renderWithActions({ showingActions: groups } as any, anchorInTitleLane, forceHide,
                            cornerKebab);
}

/**
 * Every element from `el`'s parent up to and including `stopAt` that would make `el` invisible no
 * matter what `el` itself declares. opacity is the one that matters and the one that got missed:
 * it is not escapable by a descendant, so an opacity: 0 ancestor multiplies any nested opacity to 0.
 * visibility is listed too because an ancestor's hidden still wins wherever the descendant does not
 * declare its own value. Returns descriptions rather than a boolean so a failure names the culprit.
 */
function zeroingAncestors(el: HTMLElement, stopAt: HTMLElement): string[] {
   const offenders: string[] = [];

   for(let node = el.parentElement; node; node = node.parentElement) {
      const style = window.getComputedStyle(node);

      if(style.opacity === "0" || style.visibility === "hidden") {
         offenders.push(`${node.className || node.tagName}` +
            ` (opacity=${style.opacity}, visibility=${style.visibility})`);
      }

      if(node === stopAt) {
         break;
      }
   }

   return offenders;
}

describe("MiniToolbar rendered - kebab placement and resting visibility", () => {
   it("renders the kebab inside .mini-toolbar-container, not as a sibling of it", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("chart open-max-mode")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      const container = fixture.nativeElement.querySelector(".mini-toolbar-container");
      const kebab = fixture.nativeElement.querySelector(".mini-toolbar-kebab");

      expect(container).not.toBeNull();
      expect(kebab).not.toBeNull();
      // Critical 1: a sibling kebab would sit outside .mini-toolbar-container entirely, laying
      // out on its own line below the right-aligned pill instead of inside it.
      expect(container.contains(kebab)).toBe(true);
      // Inheriting the container's :host-context(.viz-modern) button rules (24px pinned height,
      // border/background overrides) requires being a .mini-toolbar-container > button, same as
      // the two action buttons alongside it.
      const actionButton = fixture.nativeElement.querySelector(".mini-toolbar-button-group button");
      expect(kebab.closest(".mini-toolbar-container")).toBe(actionButton.closest(".mini-toolbar-container"));
   });

   // Resting-kebab invisibility fix. The previous version of this test asserted
   // containerStyle.opacity === "0" and kebabStyle.opacity === "0.55" side by side and passed,
   // encoding the bug as correct: opacity is not escapable by a descendant — it applies to an
   // element and its whole subtree as one composited group — so those two declared values multiply
   // to 0 x 0.55 = 0 and the kebab rendered fully transparent. The assertions below are on the
   // rendered outcome instead: nothing between the kebab and the strip host may zero it out.
   // The resting dim itself no longer comes from opacity: it moved onto the glyph colour's alpha,
   // so kebabStyle.opacity === "1" here is the expected state, not a regression.
   it("at rest: no ancestor of the kebab zeroes it out, and the kebab itself is undimmed by opacity and clickable", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const kebab: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-kebab");
      const kebabStyle = window.getComputedStyle(kebab);

      // No hover/focus has been simulated, so this is genuinely the resting state.
      // The invariant: walking up from the rendered kebab to the strip host, no element may
      // contribute opacity: 0 or visibility: hidden. Both are per-element computed-style reads, so
      // jsdom can answer them without any layout. Reported as a list so a regression names the
      // offending element rather than just failing a boolean.
      expect(zeroingAncestors(kebab, host)).toEqual([]);
      // The glyph colour's alpha (the resting dimmer now) is a var()-valued color property, which
      // cssstyle leaves unexpanded, so it is not assertable here; the unit spec covers it instead.
      expect(kebabStyle.opacity).toBe("1");
      expect(kebabStyle.visibility).toBe("visible");
      expect(kebabStyle.pointerEvents).toBe("auto");
      // The pill keeps its chrome at rest — that is what makes the lone kebab read as a button — so
      // the container carries no resting opacity/visibility override of its own. (Its background,
      // border and radius are all var()-valued, which cssstyle leaves unexpanded, so those exact
      // declarations are not readable through getComputedStyle in jsdom; not being switched off is.)
      const containerStyle = window.getComputedStyle(host.querySelector(".mini-toolbar-container"));
      expect(containerStyle.opacity).not.toBe("0");
      expect(containerStyle.visibility).toBe("visible");
   });

   // Slice 3: the guard generalizes to any contributing ancestor, not just declarations inside
   // MiniToolbar's own stylesheet. vs-selection.component.scss's `.selection-list__header-buttons`
   // is visibility: hidden at rest — exactly the shape this guard exists to catch if a selection
   // host ever ended up an ancestor of the resident kebab.
   it("flags a selection host's resting visibility: hidden as a zeroing ancestor", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const kebab: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-kebab");

      const selectionHeader = document.createElement("div");
      selectionHeader.className = "selection-list__header-buttons";
      selectionHeader.style.visibility = "hidden";
      host.replaceWith(selectionHeader);
      selectionHeader.appendChild(host);

      const offenders = zeroingAncestors(kebab, selectionHeader);
      expect(offenders.some(o => o.includes("selection-list__header-buttons"))).toBe(true);
   });

   it("at rest: the action groups are out of layout, so the pill can shrink-wrap the kebab", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      const actionGroup = fixture.nativeElement.querySelector(
         ".mini-toolbar-button-group:not(.mini-toolbar-kebab-group)");
      const kebabGroup = fixture.nativeElement.querySelector(".mini-toolbar-kebab-group");

      expect(actionGroup).not.toBeNull();
      // display: none, not opacity/visibility: .mini-toolbar-button-group sets pointer-events: all
      // unconditionally, so a merely-transparent action button would still be clickable, and a box
      // still in layout would leave a wide empty pill at rest.
      expect(window.getComputedStyle(actionGroup).display).toBe("none");
      expect(window.getComputedStyle(kebabGroup).display).not.toBe("none");
      // The base `.mini-toolbar-button-group + .mini-toolbar-button-group` divider matches on DOM
      // adjacency, which display: none does not break, so it would draw a stray line down the left
      // edge of the kebab-only pill.
      expect(window.getComputedStyle(kebabGroup).borderLeftStyle).toBe("none");
   });

   it("does not take the non-kebab action groups out of layout when not anchored", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], false);

      const groups = fixture.nativeElement.querySelectorAll(".mini-toolbar-button-group");

      expect(groups.length).toBeGreaterThan(0);
      groups.forEach((g: HTMLElement) =>
         expect(window.getComputedStyle(g).display).not.toBe("none"));
   });

   // The height bands live in AbstractVSActions.showingActions, not in this component: what arrives
   // here below the 32px floor is an empty action list, which is all this asserts.
   it("renders no .mini-toolbar-container and no kebab when the action list is empty", async () => {
      const { fixture } = await renderToolbar([], true);

      expect(fixture.nativeElement.querySelector(".mini-toolbar-container")).toBeNull();
      expect(fixture.nativeElement.querySelector(".mini-toolbar-kebab")).toBeNull();
   });

   it("does not render a .mini-toolbar-kebab when not anchored, even with a trailing overflow kebab", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data"), makeAction("more actions")])
      ], false);

      // Not anchored: the legacy width-overflow kebab (if any) renders inline as an ordinary
      // button — this task adds no .mini-toolbar-kebab class or separate element for it.
      expect(fixture.nativeElement.querySelector(".mini-toolbar-kebab")).toBeNull();
      const buttons = fixture.nativeElement.querySelectorAll(".mini-toolbar-button-group button");
      expect(buttons.length).toBe(2);
   });
});

describe("MiniToolbar rendered - focus indices survive the Step 8 restructure", () => {
   it("puts bd-selected-cell on the exact rendered button for (i, j), including the kebab's own slot", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("chart open-max-mode"), makeAction("more actions")])
      ], true);
      const comp: MiniToolbar = fixture.componentInstance;

      // Bypass: focusedGroupIndex/focusedActionIndex are private; setting them directly isolates
      // the render-level assertion from getNextAction()'s own (separately covered) traversal
      // logic and its setTimeout-deferred DOM focus call.
      (comp as any).focusedGroupIndex = 1;
      (comp as any).focusedActionIndex = 0; // "chart open-max-mode" - a real action button
      fixture.detectChanges();

      let selected = fixture.nativeElement.querySelector(".bd-selected-cell");
      expect(selected.getAttribute("title")).toBe("chart open-max-mode");
      expect(selected.classList.contains("mini-toolbar-kebab")).toBe(false);

      (comp as any).focusedActionIndex = 1; // the kebab's own slot in the untrimmed list
      fixture.detectChanges();

      selected = fixture.nativeElement.querySelector(".bd-selected-cell");
      expect(selected.classList.contains("mini-toolbar-kebab")).toBe(true);
      // Exactly one button carries the class at a time — the restructure did not leave the
      // action button also marked selected once focus moved to the kebab's slot.
      expect(fixture.nativeElement.querySelectorAll(".bd-selected-cell").length).toBe(1);
   });
});

// Fix-review round 2, Critical (new): round 1's click-trap fix gave .mini-toolbar-kebab its own
// explicit `visibility: visible` so it would not inherit "hidden" from .mini-toolbar-container at
// rest. That same explicit value, being a declaration on the element itself, also beat the host's
// .hidden-mini-toolbar { visibility: hidden !important } once a live Hide MiniToolbar dismissal
// set that class — !important only wins competing declarations on the *same* element (the host),
// it does not reach down and override a descendant's own rule. The fix scopes every such
// descendant rule with :not(.hidden-mini-toolbar). Nothing before this round exercised forceHide
// against the real stylesheet at all, which is exactly why the regression shipped.
describe("MiniToolbar rendered - Hide MiniToolbar dismissal beats the resident kebab", () => {
   it("hides and de-clicks the kebab once forceHide sets .hidden-mini-toolbar", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true, true);

      const host = fixture.nativeElement.querySelector(".mini-toolbar");
      const kebab = fixture.nativeElement.querySelector(".mini-toolbar-kebab");

      expect(host.classList.contains("hidden-mini-toolbar")).toBe(true);
      expect(window.getComputedStyle(host).visibility).toBe("hidden");
      // The regression this test exists to catch: any descendant rule that declares
      // visibility: visible without :not(.hidden-mini-toolbar) makes this read "visible" despite the
      // host being forced hidden. The kebab now declares no visibility at all and inherits the
      // host's, which is the strongest form of the same guarantee.
      expect(window.getComputedStyle(kebab).visibility).toBe("hidden");
   });

   it("keeps the kebab visible and clickable when anchored but not dismissed", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true, false);

      const kebab = fixture.nativeElement.querySelector(".mini-toolbar-kebab");
      const kebabStyle = window.getComputedStyle(kebab);

      // Contrast case for the test above: forceHide is the only thing that differs, confirming
      // the :not(.hidden-mini-toolbar) scoping suppresses the kebab only when actually dismissed,
      // not unconditionally.
      expect(kebabStyle.visibility).toBe("visible");
      expect(kebabStyle.pointerEvents).toBe("auto");
   });
});

// Fix-review round 2, Important (new): jsdom does not evaluate stylesheet @media conditions for
// getComputedStyle (confirmed by an exploratory probe component during this round: a plain rule
// inside `@media (pointer: coarse) { .x { color: blue } }` never applied against a real render —
// the computed color stayed the unconditional rule's "red", and `window.matchMedia` is `undefined`
// in this test environment, matching the same limitation already documented in
// chart-area.component.interaction.tl.spec.ts). No assertion here can therefore observe whether
// the coarse-pointer override actually *matches* in a real browser; this test only confirms the
// declarations were not dropped from the compiled stylesheet, which is the most jsdom can verify.
// The "does it actually stop the clip" half is establishes by CSS reasoning, written up in the
// fix report rather than asserted here as if it were a passing behavioral test.
describe("MiniToolbar rendered - coarse-pointer touch target (compiled CSS only; see fix report)", () => {
   it("ships the 44px coarse-pointer override for both the container and the kebab in its compiled CSS", async () => {
      await renderToolbar([new AssemblyActionGroup([makeAction("more actions")])], true);

      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const coarseIndex = styleText.indexOf("pointer: coarse");

      expect(coarseIndex).toBeGreaterThan(-1);

      // Angular's emulated encapsulation rewrites selectors with long _ngcontent-*/_nghost-*
      // attribute qualifiers (visible in the failure output below if this regresses), so this
      // checks property text anywhere after the media query opens, not a short fixed-length
      // slice of it.
      const afterCoarse = styleText.slice(coarseIndex);

      // The container's clip-fix: height freed from the pinned 24px row (auto, not a literal
      // override of the mouse-pointer value) with a 44px floor, and overflow no longer hidden.
      expect(afterCoarse).toContain("height: auto");
      expect(afterCoarse).toContain("min-height: var(--inet-control-height-touch)");
      expect(afterCoarse).toContain("overflow: visible");
      // The kebab's own floor, unchanged from round 1.
      expect(afterCoarse).toContain("min-width: var(--inet-control-height-touch)");
   });
});

// Final-review round, Critical 1: the cap was passed to ToolbarActionsHandler as-is, but that helper
// spends one of the slots it is given on the overflow control, so "3" produced a two-button strip
// and the strip's Properties button never reached it at any width. Every existing test asserted the slot
// number, not the button count, which is how it survived five reviews — so this counts the buttons
// the browser actually renders, driven by a real ChartActions rather than hand-built groups.
describe("MiniToolbar rendered - three action buttons plus the kebab under the gate", () => {
   afterEach(() => {
      document.body.classList.remove("viz-density-compact");
   });

   async function renderChartStrip(width: number, height: number) {
      document.body.classList.add("viz-density-compact");
      // createMockVSChartModel declares no title lane, and without one nothing is anchored at all.
      const model: VSChartModel = TestUtils.withTitleLane(
         TestUtils.createMockVSChartModel("Chart1"));
      model.vizModern = true;
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      const actions = new ChartActions(model, { getPopComponent: () => "" } as any,
         ComposerContextProviderFactory(), false, null, null,
         new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));

      return renderWithActions(actions, true);
   }

   function buttonTitles(root: HTMLElement): string[] {
      return Array.from(root.querySelectorAll<HTMLElement>(
         ".mini-toolbar-button-group button:not(.mini-toolbar-kebab)"))
         .map(b => b.getAttribute("title"));
   }

   it("renders exactly three action buttons and one kebab on a wide, tall chart", async () => {
      const { fixture } = await renderChartStrip(2000, 400);
      const root: HTMLElement = fixture.nativeElement;

      expect(buttonTitles(root).length).toBe(3);
      expect(root.querySelectorAll(".mini-toolbar-kebab").length).toBe(1);
      // Identified by icon rather than title: labels are _#(js:...) resource keys that the i18n
      // step substitutes at build time, not in this environment. These three icons are the ones
      // ChartActions gives show-data / open-max-mode / edit, in stable-first order, for the
      // composer context renderChartStrip builds: stableFirst orders the Edit/Properties pair as
      // [edit, propertiesToolbar] in the composer, because Edit is the composer's primary action.
      // Properties is visible too, but lands fourth and so is what the cap of three pushes into
      // the kebab (asserted by id in abstract-vs-actions.spec.ts, which covers the viewer's
      // reversed order too). None of the three depends on the title lane.
      const icons = Array.from(root.querySelectorAll<HTMLElement>(
         ".mini-toolbar-button-group button:not(.mini-toolbar-kebab) i"))
         .map(i => i.className);

      expect(icons[0]).toContain("show-summary-icon");
      expect(icons[1]).toContain("expand-icon");
      expect(icons[2]).toContain("edit-icon");
   });

   it("renders the kebab alone between the 32px floor and 56px", async () => {
      const { fixture } = await renderChartStrip(2000, 40);
      const root: HTMLElement = fixture.nativeElement;

      expect(buttonTitles(root).length).toBe(0);
      expect(root.querySelectorAll(".mini-toolbar-kebab").length).toBe(1);
   });

   it("renders no chrome at all below the 32px floor", async () => {
      const { fixture } = await renderChartStrip(2000, 24);
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector(".mini-toolbar-container")).toBeNull();
      expect(root.querySelector(".mini-toolbar-kebab")).toBeNull();
   });

   it("drops action buttons before the kebab when width binds below the cap", async () => {
      const { fixture } = await renderChartStrip(120, 400);
      const root: HTMLElement = fixture.nativeElement;

      expect(buttonTitles(root).length).toBe(2);
      expect(root.querySelectorAll(".mini-toolbar-kebab").length).toBe(1);
   });

   // Touch defect (historical): the kebab used to render but tapping it opened nothing, because
   // allowedActionsNum() handed getMoreActions() a full budget it then skipped the leading
   // actions against. That split is gone now: on touch the mini-toolbar container does not render
   // at all, so there is nothing left to mis-wire a tap to. Assert on rendered DOM here, not just
   // an element count — that is what let the original defect through.
   describe("on touch", () => {
      let mobileSpy: any = null;

      afterEach(() => {
         if(mobileSpy) {
            mobileSpy.mockRestore();
            mobileSpy = null;
         }
      });

      async function renderTouchChartStrip(width: number, height: number) {
         // Before renderChartStrip so both ChartActions' and MiniToolbar's mobileDevice field
         // initializers see it.
         mobileSpy = vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(true);
         return renderChartStrip(width, height);
      }

      it("renders no container, no kebab and no action buttons for an anchored strip", async () => {
         const { fixture } = await renderTouchChartStrip(2000, 400);
         const root: HTMLElement = fixture.nativeElement;

         expect(root.querySelector(".mini-toolbar-container")).toBeNull();
         expect(root.querySelector(".mini-toolbar-kebab")).toBeNull();
         expect(buttonTitles(root).length).toBe(0);
      });

      // Not a rendering assertion: ChartActions still computes an overflow list on touch, it is
      // just that mini-toolbar no longer draws it anywhere (mobile is served by the page-level
      // viewer-mobile-toolbar instead, reading these same actions directly).
      it("still has the actions object compute an overflow list, even though nothing draws it", async () => {
         const { fixture } = await renderTouchChartStrip(2000, 400);
         const actions = fixture.componentInstance.actions as ChartActions;

         const more = actions.getMoreActions()
            .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

         expect(more.length).toBeGreaterThan(0);
         expect(more).toContain("chart show-data");
         expect(more).toContain("chart open-max-mode");
      });
   });
});

// Final-review round, Critical 2: <mini-toolbar> is a DOM sibling of .vs-object-parent-container, so
// the assembly-hover selectors in _moving-resize.scss stop matching the moment the pointer lands on
// an action button; without a :hover rule on the strip itself the container hid again 120ms later,
// the pointer fell through, hover re-fired, and the buttons were only intermittently clickable.
//
// jsdom has no pointer and does not evaluate :hover for getComputedStyle (same limitation as the
// @media probe above), so no assertion here can observe the reveal. This checks the rule ships in
// the compiled stylesheet, correctly scoped; the behavioural argument is in the fix report.
describe("MiniToolbar rendered - anchored hover persistence (compiled CSS only; see fix report)", () => {
   it("ships a :hover reveal that puts the action groups back in layout, scoped against a dismissed strip", async () => {
      await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      // Angular's emulated encapsulation inserts _ngcontent-*/_nghost-* attribute qualifiers into
      // every compound selector, so this matches the ordered parts of the selector rather than a
      // literal string. ":not(.hidden-mini-toolbar)" before ":hover" is the load-bearing part: an
      // unscoped rule would resurrect a strip dismissed via Hide MiniToolbar.
      expect(styleText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:hover[^{},]*\.mini-toolbar-button-group[^{},]*:not\(\.mini-toolbar-kebab-group\)[^{},]*[,{]/);
      expect(styleText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:has\([^)]*:focus-visible\)[^{},]*\.mini-toolbar-button-group[^{},]*:not\(\.mini-toolbar-kebab-group\)[^{},]*\{[^}]*display:\s*inline-flex/);
   });
});

describe("MiniToolbar rendered - resting opacity (compiled CSS only)", () => {
   async function compiledStyleText(): Promise<string> {
      await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      return Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
   }

   it("hides the anchored pill at rest only where the device can hover", async () => {
      const styleText = await compiledStyleText();
      const hoverBlock = /@media \(hover: ?hover\)\s*\{[^@]*\.mini-toolbar--anchored[^{}]*\.mini-toolbar-container[^{}]*\{[^}]*opacity:\s*0/;
      expect(styleText).toMatch(hoverBlock);

      const restRule = /\.mini-toolbar--anchored[^{}]*\.mini-toolbar-container[^{}]*\{[^}]*opacity:\s*0/g;
      const hoverMedia = /@media \(hover: ?hover\)\s*\{/g;
      const total = (styleText.match(restRule) || []).length;
      let inside = 0;
      let m: RegExpExecArray;

      while((m = hoverMedia.exec(styleText)) != null) {
         let depth = 1;
         let i = m.index + m[0].length;
         const start = i;

         while(depth > 0 && i < styleText.length) {
            depth += styleText[i] == "{" ? 1 : styleText[i] == "}" ? -1 : 0;
            i++;
         }

         inside += (styleText.substring(start, i).match(restRule) || []).length;
      }

      expect(total).toBeGreaterThan(0);
      expect(inside).toBe(total);
   });

   it("reveals the pill on strip hover and on keyboard focus, never on a dismissed strip", async () => {
      const styleText = await compiledStyleText();
      expect(styleText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:has\([^)]*:focus-visible\)[^{},]*\.mini-toolbar-container[^{},]*\{[^}]*opacity:\s*1/);
      expect(styleText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:hover[^{},]*\.mini-toolbar-container[^{},]*[,{][^}]*opacity:\s*1/);
   });

   it("gives the corner pill the dark surface", async () => {
      const styleText = await compiledStyleText();
      expect(styleText).toMatch(
         /\.mini-toolbar--corner[^{}]*\.mini-toolbar-container[^{}]*\{[^}]*background-color:\s*var\(--inet-viz-surface-dark\)/);
   });

   // Bodies of every @media (hover: hover) block.
   function hoverMediaBlocks(styleText: string): string[] {
      const hoverMedia = /@media \(hover: ?hover\)\s*\{/g;
      const blocks: string[] = [];
      let m: RegExpExecArray;

      while((m = hoverMedia.exec(styleText)) != null) {
         let depth = 1;
         let i = m.index + m[0].length;
         const start = i;

         while(depth > 0 && i < styleText.length) {
            depth += styleText[i] == "{" ? 1 : styleText[i] == "}" ? -1 : 0;
            i++;
         }

         blocks.push(styleText.substring(start, i));
      }

      return blocks;
   }

   // No pseudo-class anywhere in the selector, so a reveal cannot satisfy these.
   const restGroup =
      /\.mini-toolbar--anchored[^{},:]*\.mini-toolbar-kebab-group[^{},:]*[,{][^}]*pointer-events:\s*none/g;
   const restKebab =
      /\.mini-toolbar--anchored[^{},:]*\.mini-toolbar-kebab(?![-\w])[^{},:]*[,{][^}]*pointer-events:\s*none/g;

   it("takes the transparent kebab out of hit-testing at rest only where the device can hover", async () => {
      const styleText = await compiledStyleText();
      const blocks = hoverMediaBlocks(styleText);
      const count = (text: string, re: RegExp) => (text.match(re) || []).length;

      for(const rest of [restGroup, restKebab]) {
         const inside = blocks.reduce((sum, block) => sum + count(block, rest), 0);

         expect(inside).toBeGreaterThan(0);
         // a device that cannot hover draws the kebab at rest and must keep it clickable
         expect(count(styleText, rest)).toBe(inside);
      }
   });

   it("puts the kebab back in hit-testing on strip hover and keyboard focus, never on a dismissed strip", async () => {
      const hoverText = hoverMediaBlocks(await compiledStyleText()).join("\n");

      expect(hoverText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:hover[^{},]*\.mini-toolbar-kebab-group[^{},]*[,{][^}]*pointer-events:\s*auto/);
      expect(hoverText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:hover[^{},]*\.mini-toolbar-kebab(?![-\w])[^{},]*[,{][^}]*pointer-events:\s*auto/);
      expect(hoverText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:has\([^)]*:focus-visible\)[^{},]*\.mini-toolbar-kebab-group[^{},]*[,{][^}]*pointer-events:\s*auto/);
      expect(hoverText).toMatch(
         /\.mini-toolbar--anchored[^{},]*:not\(\.hidden-mini-toolbar\)[^{},]*:has\([^)]*:focus-visible\)[^{},]*\.mini-toolbar-kebab(?![-\w])[^{},]*[,{][^}]*pointer-events:\s*auto/);
   });

   // The TL render injects only component styles, so the global rule is read as source.
   it("puts the kebab back in hit-testing on assembly hover too, from the global stylesheet", () => {
      const source = readFileSync(
         join(dirname(fileURLToPath(import.meta.url)), "../../../../scss/internal/_moving-resize.scss"),
         "utf-8").replace(/\r\n/g, "\n");
      const reveals = new RegExp([
         ".vs-object-parent-container:not(.popup-showing):hover + mini-toolbar > ",
         ".object-editor:not(.moving-resizing):hover + mini-toolbar > ",
         ".vs-object-container:hover ",
         ".force-show-toolbar.vs-object-parent-container + mini-toolbar > "
      ].map(prefix => (prefix + ".mini-toolbar--anchored:not(.hidden-mini-toolbar)")
         .replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join(",\\s*") + "\\s*\\{", "g");
      const bodies: string[] = [];
      let m: RegExpExecArray;

      while((m = reveals.exec(source)) != null) {
         let depth = 1;
         let i = m.index + m[0].length;

         while(depth > 0 && i < source.length) {
            depth += source[i] == "{" ? 1 : source[i] == "}" ? -1 : 0;
            i++;
         }

         bodies.push(source.substring(m.index + m[0].length, i));
      }

      expect(bodies.length).toBe(1);
      expect(bodies[0]).toMatch(
         /(^|\n)\s*\.mini-toolbar-container\s*\{[^}]*opacity:\s*1;[^}]*pointer-events:\s*auto;/);
      expect(bodies[0]).toMatch(
         /\.mini-toolbar-container \.mini-toolbar-button-group,\s*\.mini-toolbar-container \.mini-toolbar-button-group \.mini-toolbar-kebab\s*\{\s*pointer-events:\s*auto;/);
   });
});

// Alignment fix: the anchored strip is right-aligned by layout, not by geometry. The host's box is
// the whole title lane (its inline width is the lane width the container binds) and the pill —
// `width: fit-content !important`, which the template's non-important [style.min-width.px] cannot
// beat — right-aligns inside it via an auto left margin. That replaces subtracting an estimated
// strip width from the right inset, which left the strip at the lane's *left* inset because the
// pill's box never spanned the assembly.
//
// These two assertions are layout-free by construction: they read an inline style attribute and one
// resolved declaration. jsdom performs no flow layout, so neither one proves the pill's right edge
// lands on the inset — that follows from `margin-left: auto` on a definite-width block box, argued
// in the fix report. What they do prove is that the two inputs that argument depends on are
// actually present: a lane-wide host box and an auto left margin on the pill.
describe("MiniToolbar rendered - anchored strip spans the lane and the pill margin auto-aligns", () => {
   it("puts the bound lane width on the anchored host box", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      // width: 100 is the input renderWithActions binds; anchored, that is the lane width from
      // VSObjectContainer.getAnchoredToolbarWidth().
      expect(host.style.width).toBe("100px");
   });

   // Each test renders once: two render() calls in one test re-enter TestBed.configureTestingModule
   // after instantiation, which throws.
   it("leaves a non-anchored host box shrink-to-fit, with no inline width", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")])
      ], false);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.style.width).toBe("");
   });

   it("resolves margin-left: auto on the anchored pill", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);
      const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");

      expect(window.getComputedStyle(pill).marginLeft).toBe("auto");
   });

   it("does not give a non-anchored pill an auto left margin", async () => {
      const { fixture } = await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")])
      ], false);
      const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");

      expect(window.getComputedStyle(pill).marginLeft).not.toBe("auto");
   });
});

// Dark, the floating strip. Every declaration is var()-valued and cssstyle leaves var() unexpanded,
// so no getComputedStyle read can observe these colours -- the same limitation the resting-kebab and
// coarse-pointer suites above document. What IS checkable, and is the half that carries the risk, is
// the scoping: the seamless treatment took the anchored strip's fill, border and radius away so an
// author-set card colour shows through, and a dark fill that reached the anchored path would put the
// pill straight back. So this asserts the exclusion travels with the rule rather than asserting a
// colour.
describe("MiniToolbar rendered - dark floating strip (compiled CSS only)", () => {
   // The rule is emitted whether or not this render is dark: it is a stylesheet assertion, not a
   // rendered-state one. Anchored is used so the tone rules are present in the same sheet and a
   // mis-ordered override would be visible in the failure output.
   async function compiledStyles(): Promise<string> {
      await renderToolbar([
         new AssemblyActionGroup([makeAction("chart show-data")]),
         new AssemblyActionGroup([makeAction("more actions")])
      ], true);

      return Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
   }

   it("scopes the dark surface to the floating strip, excluding the anchored path by name", async () => {
      const styleText = await compiledStyles();
      const fillIndex = styleText.indexOf("--inet-viz-surface-dark");

      expect(fillIndex).toBeGreaterThan(-1);

      // The selector precedes the declaration. Angular's emulated encapsulation rewrites it with
      // _ngcontent-*/_nghost-* qualifiers, so this reads back from the declaration to the opening
      // brace rather than matching the authored selector text.
      const selector = styleText.slice(0, fillIndex).slice(
         styleText.slice(0, fillIndex).lastIndexOf("}") + 1);

      expect(selector).toContain(".viz-dark");
      expect(selector).toContain(":not(.mini-toolbar--anchored)");
   });

   it("excludes the anchored path from the dark group divider too", async () => {
      const styleText = await compiledStyles();
      const dividerIndex = styleText.indexOf("border-left-color: var(--inet-viz-hairline-dark)");

      expect(dividerIndex).toBeGreaterThan(-1);

      const selector = styleText.slice(0, dividerIndex).slice(
         styleText.slice(0, dividerIndex).lastIndexOf("}") + 1);

      expect(selector).toContain(":not(.mini-toolbar--anchored)");
   });
});

// The composer's mount: the strip is positioned over the assembly, not inside its title lane, so
// anchorInTitleLane is never bound there. It went blank whenever the lane fell below the strip's
// 24px fit threshold - at dense, and at any author-set title height under 24 - because the lane
// rule was applied to the shared action list instead of to the mount site that anchors.
describe("MiniToolbar rendered - the floating strip ignores the title lane", () => {
   afterEach(() => {
      document.body.classList.remove("viz-density-compact");
   });

   async function renderFloatingStrip(laneHeight: number, titleVisible: boolean = true) {
      document.body.classList.add("viz-density-compact");
      const model: VSChartModel = TestUtils.withTitleLane(
         TestUtils.createMockVSChartModel("Chart1"), laneHeight);
      (<any> model).titleVisible = titleVisible;
      model.vizModern = true;
      model.objectFormat.width = 2000;
      model.objectFormat.height = 400;
      const actions = new ChartActions(model, { getPopComponent: () => "" } as any,
         ComposerContextProviderFactory(), false, null, null,
         new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));

      return renderWithActions(actions, false);
   }

   // Not split out as .mini-toolbar-kebab here: residency is the in-lane treatment, so on a
   // floating strip the overflow control stays an ordinary trailing button. Three capped actions
   // plus that one.
   function buttonIcons(root: HTMLElement): string[] {
      return Array.from(root.querySelectorAll<HTMLElement>(
         ".mini-toolbar-button-group button i")).map(i => i.className);
   }

   // The same three capped actions the anchored strip renders at a 30px lane above, so the lane
   // changes neither whether the strip draws nor what it carries.
   it("renders the strip at the dense 20px lane", async () => {
      const { fixture } = await renderFloatingStrip(20);
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector(".mini-toolbar-container")).not.toBeNull();

      const icons = buttonIcons(root);

      expect(icons.length).toBe(4);
      expect(icons[0]).toContain("show-summary-icon");
      expect(icons[1]).toContain("expand-icon");
      expect(icons[2]).toContain("edit-icon");
   });

   it("renders the strip with the title hidden, which resolves to a zero lane", async () => {
      const { fixture } = await renderFloatingStrip(30, false);
      const root: HTMLElement = fixture.nativeElement;

      expect(root.querySelector(".mini-toolbar-container")).not.toBeNull();
      expect(buttonIcons(root).length).toBe(4);
   });
});

describe("MiniToolbar rendered - corner kebab", () => {
   const kebabGroups = () => [
      new AssemblyActionGroup([]), new AssemblyActionGroup([makeAction("more actions")])];

   it("renders the kebab alone, on the anchored and corner host classes", async () => {
      const { fixture } = await renderToolbar(kebabGroups(), false, false, true);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.classList).toContain("mini-toolbar--corner");
      expect(host.classList).toContain("mini-toolbar--anchored");
      expect(host.querySelectorAll(".mini-toolbar-kebab").length).toBe(1);
      expect(host.querySelectorAll(
         ".mini-toolbar-button-group:not(.mini-toolbar-kebab-group)").length).toBe(0);
   });

   it("spans the bound width so the pill can right-align", async () => {
      const { fixture } = await renderToolbar(kebabGroups(), false, false, true);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.style.width).toBe("100px");
   });

   it("keeps the host's resolved top", async () => {
      const { fixture } = await renderToolbar(kebabGroups(), false, false, true);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.style.top).toBe("10px");
   });

   it("draws no container when every group is empty", async () => {
      const { fixture } = await renderToolbar(
         [new AssemblyActionGroup([]), new AssemblyActionGroup([])], false, false, true);

      expect(fixture.nativeElement.querySelector(".mini-toolbar-container")).toBeNull();
   });

   it("draws no container for an empty floating strip either", async () => {
      const { fixture } = await renderToolbar(
         [new AssemblyActionGroup([]), new AssemblyActionGroup([])], false);

      expect(fixture.nativeElement.querySelector(".mini-toolbar-container")).toBeNull();
   });
});

// Bug #82971: a classic (unmarked) strip is main's: the container spans the object and each action
// button is a white, gray-bordered bg-white2 bd-gray button. The pill chrome and its !important
// declarations (which beat the template's [style.min-width.px] binding) are modern-only.
describe("MiniToolbar rendered - classic strip keeps main's buttons, modern gets the pill", () => {
   const groups = () => [new AssemblyActionGroup([makeAction("chart show-data")])];

   it("binds bg-white2 and bd-gray on a classic strip's action buttons", async () => {
      const { fixture } = await renderWithActions({ showingActions: groups() } as any, false);
      const button = fixture.nativeElement.querySelector(".mini-toolbar-button-group button");

      expect(button.classList.contains("bg-white2")).toBe(true);
      expect(button.classList.contains("bd-gray")).toBe(true);
   });

   it("leaves them off a modern strip, whose chrome comes from the stylesheet", async () => {
      const { fixture } = await renderWithActions(
         { showingActions: groups(), getModel: () => ({ vizModern: true }) } as any, false);
      const button = fixture.nativeElement.querySelector(".mini-toolbar-button-group button");

      expect(button.classList.contains("bg-white2")).toBe(false);
      expect(button.classList.contains("bd-gray")).toBe(false);
   });

   it("scopes the pill's fit-content, min-width and button chrome under .viz-modern", async () => {
      await renderToolbar(groups(), false);
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join(" ");

      // the selector of the rule that declares each !important pill override
      const selectorOf = (declaration: string): string => {
         const index = styleText.indexOf(declaration);
         expect(index, declaration).toBeGreaterThan(-1);
         const before = styleText.slice(0, index);
         return before.slice(before.lastIndexOf("}") + 1);
      };

      for(const declaration of ["width: fit-content !important", "min-width: unset !important",
         "border: none !important", "background-color: transparent !important"])
      {
         expect(selectorOf(declaration), declaration).toContain(".viz-modern");
      }
   });

   it("gives the classic buttons main's fill and border tokens, outside .viz-modern", async () => {
      await renderToolbar(groups(), false);
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join(" ");

      const index = styleText.indexOf("--inet-toolbar-bg-color: #fcfcfc");
      expect(index).toBeGreaterThan(-1);
      const before = styleText.slice(0, index);
      const selector = before.slice(before.lastIndexOf("}") + 1);
      const rule = styleText.slice(index, styleText.indexOf("}", index));

      // only the buttons the template marks classic (bg-white2), never a modern scope
      expect(selector).toContain("button.bg-white2");
      // a custom-theme page takes the theme's own tokens, as on main
      expect(selector).toContain(".custom-theme");
      expect(selector).toContain(":not(.custom-theme)");
      expect(selector).not.toContain(".viz-modern");
      expect(rule).toContain("--inet-default-border-color: #e0e0e0");
   });
});


// State icons (Date Comparison, drill filter) drawn left of an anchored strip (#83896)
describe("MiniToolbar leading items", () => {
   const items = [
      { id: "date-comparison", icon: "calendar-double-icon", tooltip: "Compared to last year",
        warning: true, actionId: "chart date-comparison" },
      { id: "drill-filter", icon: "chart-funnel-icon", tooltip: "Filtered by Region" }
   ];

   async function renderLeading(anchored: boolean, leadingItem = vi.fn(), extra: any = {}) {
      const miniToolbarService = new MiniToolbarService(
         { runOutsideAngular: (fn: () => any) => fn() } as any);

      return render(MiniToolbar, {
         providers: [
            { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
            { provide: MiniToolbarService, useValue: miniToolbarService },
            { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
         ],
         componentInputs: {
            actions: { showingActions: [] } as any,
            top: 10, left: 0, width: 300, assembly: "Chart1",
            anchorInTitleLane: anchored,
            leadingItems: items,
            ...extra
         },
         on: { leadingItemClick: leadingItem }
      });
   }

   it("draws the items, before the strip, only when anchored", async () => {
      const { container } = await renderLeading(true);
      const buttons = container.querySelectorAll(".mini-toolbar-leading .mini-toolbar-leading-item");
      expect(buttons.length).toBe(2);
      expect(buttons[0].getAttribute("title")).toBe("Compared to last year");
      expect(buttons[0].classList.contains("mini-toolbar-leading-warning")).toBe(true);
      expect(buttons[1].classList.contains("mini-toolbar-leading-static")).toBe(true);
      expect(container.querySelector(".mini-toolbar--has-leading")).not.toBeNull();
   });

   it("has no pinned class at rest", async () => {
      const { container } = await renderLeading(true);
      expect(container.querySelector(".mini-toolbar--pinned")).toBeNull();
   });

   it("carries the pinned class when pinned and resident (click to pin)", async () => {
      const { container } = await renderLeading(true, vi.fn(), { pinned: true });
      expect(container.querySelector(".mini-toolbar--pinned")).not.toBeNull();
   });

   it("ignores pinned when the strip is not resident", async () => {
      const { container } = await renderLeading(false, vi.fn(), { pinned: true });
      expect(container.querySelector(".mini-toolbar--pinned")).toBeNull();
   });

   it("draws an item with a label as a chip that still emits its action", async () => {
      const leadingItem = vi.fn();
      const { container } = await renderLeading(true, leadingItem, {
         leadingItems: [{ id: "date-comparison", icon: "calendar-double-icon", tooltip: "t",
                          label: "Year over year", actionId: "chart date-comparison" }]
      });
      expect(container.querySelector(".mini-toolbar-chip-text").textContent).toBe("Year over year");

      container.querySelector<HTMLElement>(".mini-toolbar-chip-body").click();
      expect(leadingItem).toHaveBeenCalled();
   });

   it("draws the items as icons beside the corner kebab when there is no title lane", async () => {
      const leadingItem = vi.fn();
      const { container } = await renderLeading(false, leadingItem, {
         cornerKebab: true,
         leadingItems: [{ id: "date-comparison", icon: "calendar-double-icon", tooltip: "t",
                          actionId: "chart date-comparison" }]
      });
      const button = container.querySelector<HTMLElement>(
         ".mini-toolbar--corner .mini-toolbar-leading .mini-toolbar-leading-item");
      expect(button).not.toBeNull();
      expect(container.querySelector(".mini-toolbar-chip")).toBeNull();
      button.click();
      expect(leadingItem).toHaveBeenCalled();
   });

   it("drops the label and the own-state chip in the corner", async () => {
      const { container } = await renderLeading(false, vi.fn(), {
         cornerKebab: true,
         leadingItems: [{ id: "states", icon: "filter-active-icon", tooltip: "x",
                          states: [{ kind: "drill", text: "Year = 2023", scope: "dashboard",
                                     own: true }] }]
      });
      expect(container.querySelector(".mini-toolbar-chip")).toBeNull();
      expect(container.querySelector(".mini-toolbar-leading-item")).not.toBeNull();
   });

   it("draws nothing when the strip is not anchored", async () => {
      const { container } = await renderLeading(false);
      expect(container.querySelector(".mini-toolbar-leading")).toBeNull();
      expect(container.querySelector(".mini-toolbar--has-leading")).toBeNull();
   });

   it("emits only for an item that carries an action", async () => {
      const spy = vi.fn();
      const { container } = await renderLeading(true, spy);
      const buttons = container.querySelectorAll<HTMLElement>(".mini-toolbar-leading-item");
      buttons[1].click();
      expect(spy).not.toHaveBeenCalled();
      buttons[0].click();
      expect(spy).toHaveBeenCalledWith(items[0]);
   });
});


describe("MiniToolbar state marker (#83893)", () => {
   const states = [
      { kind: "drill", text: "Year = 2023", scope: "dashboard" },
      { kind: "brush", text: "Category = Tech", scope: "dashboard", source: "Chart1" }
   ];

   async function renderMarker(clear = vi.fn(), clearAll = vi.fn(), markerStates: any[] = states) {
      const miniToolbarService = new MiniToolbarService(
         { runOutsideAngular: (fn: () => any) => fn() } as any);

      return render(MiniToolbar, {
         providers: [
            { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
            { provide: MiniToolbarService, useValue: miniToolbarService },
            { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
         ],
         componentInputs: {
            actions: { showingActions: [] } as any,
            top: 10, left: 0, width: 300, assembly: "Chart1", anchorInTitleLane: true,
            leadingItems: [{ id: "states", icon: "chart-funnel-icon", tooltip: "x", states: markerStates }]
         },
         on: { stateClear: clear, stateClearAll: clearAll }
      });
   }

   it("opens a popover with one row per state and Clear all", async () => {
      const { container, fixture } = await renderMarker();
      expect(container.querySelector(".mini-toolbar-states")).toBeNull();

      container.querySelector<HTMLElement>(".mini-toolbar-chip-body").click();
      fixture.detectChanges();
      expect(container.querySelectorAll(".mini-toolbar-state-row").length).toBe(2);
      expect(container.querySelector(".mini-toolbar-state-clear-all")).not.toBeNull();
   });

   it("emits the state to clear, and all states for Clear all", async () => {
      const clear = vi.fn();
      const clearAll = vi.fn();
      const { container, fixture } = await renderMarker(clear, clearAll);

      container.querySelector<HTMLElement>(".mini-toolbar-chip-body").click();
      fixture.detectChanges();
      container.querySelectorAll<HTMLElement>(".mini-toolbar-state-clear")[1].click();
      expect(clear).toHaveBeenCalledWith(states[1]);

      fixture.detectChanges();
      container.querySelector<HTMLElement>(".mini-toolbar-chip-body").click();
      fixture.detectChanges();
      container.querySelector<HTMLElement>(".mini-toolbar-state-clear-all").click();
      expect(clearAll).toHaveBeenCalledWith(states);
   });

   it("shows only the icon on a component that merely receives the state, still opening the popover", async () => {
      const received = [{ kind: "drill", text: "Year = 2023", scope: "dashboard", own: false }];
      const { container, fixture } = await renderMarker(vi.fn(), vi.fn(), received);
      expect(container.querySelector(".mini-toolbar-chip-text")).toBeNull();

      container.querySelector<HTMLElement>(".mini-toolbar-leading-item").click();
      fixture.detectChanges();
      expect(container.querySelectorAll(".mini-toolbar-state-row").length).toBe(1);
   });

   it("keeps the labelled chip when any state is set on the component", async () => {
      const mixed = [
         { kind: "drill", text: "Year = 2023", scope: "dashboard", own: false },
         { kind: "zoom", text: "2023", scope: "chart", source: "Chart1", own: true }
      ];
      const { container } = await renderMarker(vi.fn(), vi.fn(), mixed);
      expect(container.querySelector(".mini-toolbar-chip-text")).not.toBeNull();
   });

   it("shows the count on the chip, which has no x of its own: the popover clears", async () => {
      const { container } = await renderMarker();
      expect(container.querySelector(".mini-toolbar-chip-text").textContent).toContain("2");
      expect(container.querySelector(".mini-toolbar-chip-clear")).toBeNull();
   });
});

// A rich title fills its lane, so its strip keeps every action as an ordinary hover strip, sitting
// right-aligned in the lane. Its buttons stay tab stops at rest, so the strip is transparent and
// takes no clicks there instead of being visibility: hidden.
describe("MiniToolbar rendered - rich title lane strip", () => {
   async function renderRichLane(forceHide: boolean = false, extra: any = {}, on: any = {}) {
      const miniToolbarService = new MiniToolbarService(
         { runOutsideAngular: (fn: () => any) => fn() } as any);

      return render(MiniToolbar, {
         providers: [
            { provide: ContextProvider, useValue: { composer: false, vsWizard: false, binding: false } },
            { provide: MiniToolbarService, useValue: miniToolbarService },
            { provide: PopComponentService, useValue: { isPopComponentShow: () => false } }
         ],
         componentInputs: {
            actions: {
               showingActions: [
                  new AssemblyActionGroup([makeAction("chart show-data")]),
                  new AssemblyActionGroup([makeAction("more actions")])
               ]
            } as any,
            top: 10,
            left: 0,
            width: 100,
            assembly: "Chart1",
            anchorInTitleLane: true,
            richTitleLane: true,
            forceHide,
            ...extra
         },
         on
      });
   }

   // the state marker on a rich lane: icons only, at the lane's right inset
   const ownState = { id: "states", icon: "filter-active-icon", tooltip: "Brush: Region = North",
      states: [{ kind: "brush", text: "Region = North", scope: "dashboard", own: true }] };
   const dateComparison = { id: "date-comparison", icon: "calendar-double-icon", tooltip: "t",
      label: "Date Comparison", actionId: "chart date-comparison" };

   it("draws the state marker and Date Comparison as icons, never labelled chips", async () => {
      const leadingItem = vi.fn();
      const { fixture } = await renderRichLane(false, { leadingItems: [dateComparison, ownState] },
                                               { leadingItemClick: leadingItem });
      const root: HTMLElement = fixture.nativeElement;
      const icons = root.querySelectorAll<HTMLElement>(".mini-toolbar-leading .mini-toolbar-leading-item");

      expect(root.querySelector(".mini-toolbar-chip")).toBeNull();
      expect(root.querySelector(".mini-toolbar-chip-text")).toBeNull();
      expect(icons.length).toBe(2);
      expect(root.querySelector(".mini-toolbar--has-leading")).not.toBeNull();

      icons[0].click();
      expect(leadingItem).toHaveBeenCalledWith(dateComparison);

      icons[1].click();
      fixture.detectChanges();
      expect(root.querySelectorAll(".mini-toolbar-state-row").length).toBe(1);
   });

   it("keeps the way back from max mode a labelled chip; the other items stay icons", async () => {
      const exitMaxMode = { id: "exit-max-mode", icon: "contract-icon", tooltip: "Back to dashboard (Esc)",
         label: "Back to dashboard", actionId: "chart close-max-mode" };
      const leadingItem = vi.fn();
      const { fixture } = await renderRichLane(false,
         { leadingItems: [dateComparison, ownState, exitMaxMode] }, { leadingItemClick: leadingItem });
      const root: HTMLElement = fixture.nativeElement;
      const lead = root.querySelector<HTMLElement>(".mini-toolbar-leading");
      const chips = lead.querySelectorAll<HTMLElement>(".mini-toolbar-chip");

      expect(chips.length).toBe(1);
      expect(chips[0].querySelector(".mini-toolbar-chip-text").textContent).toBe("Back to dashboard");
      expect(chips[0].querySelector("button").title).toBe("Back to dashboard (Esc)");
      expect(lead.querySelectorAll(".mini-toolbar-leading-item").length).toBe(2);
      // nearest the strip, as the container orders it
      expect(lead.lastElementChild).toBe(chips[0]);

      chips[0].querySelector("button").click();
      expect(leadingItem).toHaveBeenCalledWith(exitMaxMode);
   });

   it("draws the chip on the marker's backdrop, which is its outline", async () => {
      await renderRichLane(false, { leadingItems: [ownState] });
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const chip = "\\.mini-toolbar--rich-lane[^{},]*\\.mini-toolbar-leading[^{},]*\\.mini-toolbar-chip[^{},.]*\\{[^}]*";

      expect(styleText).toMatch(new RegExp(chip + "height:\\s*100%"));
      expect(styleText).toMatch(new RegExp(chip + "margin:\\s*0"));
      expect(styleText).toMatch(new RegExp(chip + "border:\\s*0"));
      expect(styleText).toMatch(new RegExp(chip + "background:\\s*transparent"));
   });

   // an enlarged chart's row 1 keeps a lead for the way back, so the box stays whole at rest
   it("steps only the revealed strip aside by the shift it is given", async () => {
      const { fixture } = await renderRichLane(false, { revealShift: 120, pinned: true });
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const reveal = (state: string) => new RegExp(
         "\\.mini-toolbar--rich-lane[^{}]*" + state +
         "[^{}]*\\{\\s*padding-right:\\s*var\\(--mini-toolbar-reveal-shift,\\s*0px\\)");

      expect(host.style.getPropertyValue("--mini-toolbar-reveal-shift")).toBe("120px");
      expect(host.style.width).toBe("100px");
      expect(styleText).toMatch(reveal(":hover"));
      expect(styleText).toMatch(reveal("\\.mini-toolbar--pinned"));
      expect(styleText).toMatch(reveal(":has\\(:focus-visible\\)"));
   });

   it("a strip with no shift carries none", async () => {
      const { fixture } = await renderRichLane(false, { pinned: true });
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.style.getPropertyValue("--mini-toolbar-reveal-shift")).toBe("");
      expect(host.getAttribute("style")).not.toContain("reveal-shift");
   });

   // the popover is placed against the strip host, whose revealed box ends the shift further right;
   // opened without a click, which jsdom counts as hovering the strip
   async function openStates(pinned: boolean): Promise<HTMLElement> {
      const { fixture } = await renderRichLane(false,
         { revealShift: 120, pinned, leadingItems: [ownState] });
      fixture.componentInstance.statesOpen = true;
      fixture.detectChanges();
      return fixture.nativeElement.querySelector(".mini-toolbar-states");
   }

   it("opens the states popover from the revealed strip's end", async () => {
      const popover = await openStates(true);
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const reveal = (state: string) => new RegExp(
         "\\.mini-toolbar--rich-lane[^{}]*" + state +
         "[^{},]*\\.mini-toolbar-states[^{},]*[,{][^}]*right:\\s*var\\(--mini-toolbar-reveal-shift,\\s*0px\\)");

      expect(popover).not.toBeNull();
      expect(window.getComputedStyle(popover).right).toBe("var(--mini-toolbar-reveal-shift, 0px)");
      expect(styleText).toMatch(reveal(":hover"));
      expect(styleText).toMatch(reveal("\\.mini-toolbar--pinned"));
      expect(styleText).toMatch(reveal(":has\\([^)]*:focus-visible\\)"));
   });

   // at rest the chip is at the lane's end, and so is the popover
   it("opens the states popover from the lane's end at rest", async () => {
      const popover = await openStates(false);

      expect(popover).not.toBeNull();
      expect(window.getComputedStyle(popover).right).toBe("0px");
   });

   it("pinned: reveals the pill and takes its clicks", async () => {
      const { fixture } = await renderRichLane(false, { pinned: true });
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const pill: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-container");
      const groups = Array.from<HTMLElement>(
         fixture.nativeElement.querySelectorAll(".mini-toolbar-button-group"));

      expect(host.classList.contains("mini-toolbar--pinned")).toBe(true);
      expect(window.getComputedStyle(pill).opacity).toBe("1");
      groups.forEach(g => expect(window.getComputedStyle(g).pointerEvents).toBe("all"));
   });

   it("pinned: a dismissed strip stays hidden", async () => {
      const { fixture } = await renderRichLane(true, { pinned: true });
      const pill: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-container");

      expect(window.getComputedStyle(pill).opacity).toBe("0");
   });

   it("gives the marker the strip's backdrop, light and dark, and a gap before the revealed pill", async () => {
      await renderRichLane(false, { leadingItems: [ownState] });
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const marker = "\\.mini-toolbar--rich-lane[^{},]*\\.mini-toolbar-leading[^{},.]*\\{[^}]*";

      expect(styleText).toMatch(new RegExp(marker + "background-color:\\s*var\\(--inet-shell-surface-default\\)"));
      expect(styleText).toMatch(new RegExp(marker + "border:\\s*1px solid var\\(--inet-default-border-color\\)"));
      expect(styleText).toMatch(new RegExp(marker + "border-radius:\\s*var\\(--inet-radius-xl\\)"));
      expect(styleText).toMatch(new RegExp(marker + "height:\\s*26px"));
      expect(styleText).toMatch(new RegExp("\\.viz-dark[^{},]*" + marker +
         "background-color:\\s*var\\(--inet-viz-surface-dark\\)[^}]*border-color:\\s*var\\(--inet-viz-hairline-dark\\)"));
      expect(styleText).toMatch(new RegExp("\\.mini-toolbar--has-leading\\.mini-toolbar--rich-lane" +
         "[^{},]*\\.mini-toolbar-container[^{},]*\\{[^}]*margin-left:\\s*var\\(--inet-space-2\\)"));
   });

   it("with a marker, the pill leaves the flow at rest and rejoins it on every reveal", async () => {
      await renderRichLane(false, { leadingItems: [ownState] });
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");
      const lane = "\\.mini-toolbar--has-leading\\.mini-toolbar--rich-lane";

      expect(styleText).toMatch(new RegExp(lane + "[^{},]*\\.mini-toolbar-container[^{},]*\\{[^}]*position:\\s*absolute"));

      for(const state of [":hover", "\\.mini-toolbar--pinned", ":has\\([^)]*:focus-visible\\)"]) {
         expect(styleText).toMatch(new RegExp(lane + "[^{},]*" + state +
            "[^{},]*\\.mini-toolbar-container[^{},]*[,{][^}]*position:\\s*static"));
      }
   });

   it("right-aligns the pill in the lane", async () => {
      const { fixture } = await renderRichLane();
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const pill: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-container");

      expect(host.classList.contains("mini-toolbar--rich-lane")).toBe(true);
      expect(host.style.width).toBe("100px");
      expect(window.getComputedStyle(pill).marginLeft).toBe("auto");
   });

   it("at rest: keeps its buttons tab stops, transparent and out of hit-testing", async () => {
      const { fixture } = await renderRichLane();
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");
      const pill: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar-container");
      const groups = Array.from<HTMLElement>(
         fixture.nativeElement.querySelectorAll(".mini-toolbar-button-group"));

      expect(window.getComputedStyle(host).visibility).not.toBe("hidden");
      expect(window.getComputedStyle(pill).visibility).not.toBe("hidden");
      expect(window.getComputedStyle(pill).opacity).toBe("0");
      expect(groups.length).toBe(2);
      groups.forEach(g => {
         expect(window.getComputedStyle(g).pointerEvents).toBe("none");
         expect(window.getComputedStyle(g).display).not.toBe("none");
      });
   });

   it("stays hidden once dismissed", async () => {
      const { fixture } = await renderRichLane(true);
      const host: HTMLElement = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(window.getComputedStyle(host).visibility).toBe("hidden");
   });

   it("reveals on strip hover and keyboard focus, never on a dismissed strip", async () => {
      await renderRichLane();
      const styleText = Array.from(document.querySelectorAll("style"))
         .map(s => s.textContent)
         .join("\n");

      for(const state of [":hover", ":has\\([^)]*:focus-visible\\)"]) {
         const lane = "\\.mini-toolbar--rich-lane[^{},]*:not\\(\\.hidden-mini-toolbar\\)[^{},]*" +
            state + "[^{},]*";
         expect(styleText).toMatch(
            new RegExp(lane + "\\.mini-toolbar-container[^{},]*[,{][^}]*opacity:\\s*1"));
         expect(styleText).toMatch(
            new RegExp(lane + "\\.mini-toolbar-button-group[^{},]*[,{][^}]*pointer-events:\\s*all"));
      }
   });

   // The TL render injects only component styles, so the global rule is read as source.
   it("reveals on assembly hover and on keyboard focus in the chart, from the global stylesheet", () => {
      const source = readFileSync(
         join(dirname(fileURLToPath(import.meta.url)), "../../../../scss/internal/_moving-resize.scss"),
         "utf-8").replace(/\r\n/g, "\n");
      const reveals = new RegExp([
         ".vs-object-parent-container:not(.popup-showing):hover + mini-toolbar > ",
         ".object-editor:not(.moving-resizing):hover + mini-toolbar > ",
         ".vs-object-container:hover ",
         ".force-show-toolbar.vs-object-parent-container + mini-toolbar > ",
         ".vs-object-parent-container:not(.popup-showing):has(:focus-visible) + mini-toolbar > ",
         "mini-toolbar:has(:focus-visible) > "
      ].map(prefix => (prefix + ".mini-toolbar--rich-lane:not(.hidden-mini-toolbar)")
         .replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join(",\\s*") + "\\s*\\{");
      const m = reveals.exec(source);

      expect(m).not.toBeNull();
      let depth = 1;
      let i = m.index + m[0].length;

      while(depth > 0 && i < source.length) {
         depth += source[i] == "{" ? 1 : source[i] == "}" ? -1 : 0;
         i++;
      }

      const body = source.substring(m.index + m[0].length, i);
      expect(body).toMatch(/(^|\n)\s*\.mini-toolbar-container\s*\{[^}]*opacity:\s*1;/);
      expect(body).toMatch(
         /\.mini-toolbar-container \.mini-toolbar-button-group\s*\{\s*pointer-events:\s*all;/);
      // the old visibility-only focus rule is gone
      expect(source).not.toMatch(/mini-toolbar--rich-lane\s*\{\s*visibility:\s*visible/);
   });
});


describe("MiniToolbar rendered - alignEnd on the composer's modern strip", () => {
   const groups = () => [new AssemblyActionGroup([makeAction("chart show-data")])];
   const modernActions = () =>
      ({ showingActions: groups(), getModel: () => ({ vizModern: true }) } as any);

   const styleText = () => Array.from(document.querySelectorAll("style"))
      .map(s => s.textContent)
      .join(" ");

   it("spans the bound width and aligns the pill to the end for a modern floating strip",
      async () => {
         const { fixture } = await renderWithActions(modernActions(), false, false, false,
                                                     { alignEnd: true });
         const host = fixture.nativeElement.querySelector(".mini-toolbar");

         expect(host.classList.contains("mini-toolbar--align-end")).toBe(true);
         expect(host.style.width).toBe("100px");

         const text = styleText();
         const index = text.indexOf("mini-toolbar--align-end");
         expect(index).toBeGreaterThan(-1);
         const selector = text.slice(text.lastIndexOf("}", index) + 1,
                                     text.indexOf("{", index));
         const rule = text.slice(text.indexOf("{", index), text.indexOf("}", index));

         expect(selector).toContain(".viz-modern");
         expect(selector).toContain(".mini-toolbar-container");
         expect(rule).toContain("margin-left: auto");
      });

   it("keeps a narrow card's pill at the left edge by never shifting the host", async () => {
      const { fixture } = await renderWithActions(modernActions(), false, false, false,
                                                  { alignEnd: true, width: 120, left: 40 });
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.style.width).toBe("120px");
      expect(host.style.left).toBe("40px");
      expect(styleText()).not.toMatch(/mini-toolbar--align-end[^{]*\{[^}]*margin-right/);
   });

   it("leaves a classic strip unchanged", async () => {
      const { fixture } = await renderWithActions({ showingActions: groups() } as any, false,
                                                  false, false, { alignEnd: true });
      const host = fixture.nativeElement.querySelector(".mini-toolbar");
      const pill = fixture.nativeElement.querySelector(".mini-toolbar-container");

      expect(host.classList.contains("mini-toolbar--align-end")).toBe(false);
      expect(host.style.width).toBe("");
      expect(pill.style.minWidth).toBe("100px");
   });

   it("ignores alignEnd on an anchored or corner strip", async () => {
      const anchored = await renderWithActions(modernActions(), true, false, false,
                                               { alignEnd: true });
      const anchoredHost = anchored.fixture.nativeElement.querySelector(".mini-toolbar");

      expect(anchoredHost.classList.contains("mini-toolbar--align-end")).toBe(false);
      expect(anchoredHost.style.width).toBe("100px");
   });

   it("ignores alignEnd on a corner strip", async () => {
      const corner = await renderWithActions(modernActions(), false, false, true,
                                             { alignEnd: true });
      const cornerHost = corner.fixture.nativeElement.querySelector(".mini-toolbar");

      expect(cornerHost.classList.contains("mini-toolbar--align-end")).toBe(false);
   });

   it("does not align a modern strip by default", async () => {
      const { fixture } = await renderWithActions(modernActions(), false);
      const host = fixture.nativeElement.querySelector(".mini-toolbar");

      expect(host.classList.contains("mini-toolbar--align-end")).toBe(false);
      expect(host.style.width).toBe("");
   });
});
