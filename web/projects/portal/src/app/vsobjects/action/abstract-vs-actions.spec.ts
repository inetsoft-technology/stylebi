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
import { TestUtils } from "../../common/test/test-utils";
import { GuiTool } from "../../common/util/gui-tool";
import { BindingContextProviderFactory, ComposerContextProviderFactory, ViewerContextProviderFactory, VSWizardPreviewContextProviderFactory } from "../context-provider.service";
import { VSCalcTableModel } from "../model/vs-calctable-model";
import { VSCalendarModel } from "../model/calendar/vs-calendar-model";
import { VSChartModel } from "../model/vs-chart-model";
import { VSCrosstabModel } from "../model/vs-crosstab-model";
import { VSRangeSliderModel } from "../model/vs-range-slider-model";
import { VSSelectionContainerModel } from "../model/vs-selection-container-model";
import { VSSelectionListModel } from "../model/vs-selection-list-model";
import { VSSelectionTreeModel } from "../model/vs-selection-tree-model";
import { VSTableModel } from "../model/vs-table-model";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";
import { ToolbarActionsHandler } from "../toolbar-actions-handler";
import { CalcTableActions } from "./calc-table-actions";
import { CalendarActions } from "./calendar-actions";
import { ChartActions } from "./chart-actions";
import { CrosstabActions } from "./crosstab-actions";
import { RangeSliderActions } from "./range-slider-actions";
import { SelectionContainerActions } from "./selection-container-actions";
import { SelectionListActions } from "./selection-list-actions";
import { SelectionTreeActions } from "./selection-tree-actions";
import { TableActions } from "./table-actions";

describe("AbstractVSActions", () => {
   const popService: any = { getPopComponent: vi.fn() };
   const composerContext = ComposerContextProviderFactory();
   // A real instance (not a mock): allowedActionsNum()/showingActions divide the actual pixel
   // widths getActionsWidth()/getActionCount() compute from the DOM, and faking that arithmetic
   // would just re-encode the production formula a second time in the test.
   const miniToolbarService = new MiniToolbarService({runOutsideAngular: (fn: () => any) => fn()} as any);
   popService.getPopComponent.mockImplementation(() => "");

   // Many tests below toggle the gate by adding viz-density-compact directly to document.body
   // (only two of the nested describes had their own matching cleanup). Cascades to every nested
   // describe/it in this file, so a class one test adds can never leak into the next test - in
   // this file or, since Vitest doesn't reset document.body between spec files that share a
   // worker, any spec file that happens to run after this one.
   afterEach(() => {
      document.body.classList.remove(
         "viz-density-dense", "viz-density-compact", "viz-density-comfortable");
   });

   // AbstractVSActions is abstract; ChartActions is the cheapest concrete subclass to exercise
   // the shared createToolbarActions()/createMenuActions() logic through. Reused by later tests
   // appended to this file.
   // AbstractVSActions.resident/isAnchoredChromeSuppressed read model.vizModern rather than the
   // global gate, so each helper below takes it as an explicit parameter instead of reading a body
   // class the test toggles to simulate the gate.
   function actionsFor(width: number, height: number, vizModern: boolean,
                       laneHeight: number = 30): ChartActions
   {
      const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new ChartActions(model, popService, composerContext, false, null, null,
         miniToolbarService);
   }

   // The anchoring host. actionsFor() above uses the composer context, where the strip floats and
   // lane height is irrelevant. A lane of 0 means the title is hidden.
   function viewerActionsFor(width: number, height: number, vizModern: boolean,
                             laneHeight: number): ChartActions
   {
      const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = laneHeight > 0;
      (<any> model).titleFormat = {height: laneHeight};
      return new ChartActions(model, popService, ViewerContextProviderFactory(false), false, null,
         null, miniToolbarService);
   }

   // The context menu renders only visible actions — ActionsContextmenuComponent filters groups
   // through getVisible() — so the lane assertions below filter the same way. The older id
   // assertions in this file list every built id instead, which is why they do not see this.
   function visibleMenuIds(actions: any): string[] {
      return actions.menuActions.reduce(
         (acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())),
         [] as string[]);
   }

   // A non-chart concrete subclass, for the "gate + cap is chart-only" tests. Constructor
   // parameter order differs from ChartActions (popService is positional 6th here, not 2nd) —
   // verified against calendar-actions.ts rather than assumed.
   function calendarActionsFor(width: number, height: number, vizModern: boolean,
                               laneHeight: number = 30): CalendarActions
   {
      const model: VSCalendarModel = TestUtils.createMockVSCalendarModel("Calendar1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new CalendarActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   // A table concrete subclass, for the rollout's first family. Constructor parameter order differs
   // again from both ChartActions and CalendarActions: popService is positional 6th and
   // miniToolbarService 7th — verified against table-actions.ts rather than assumed.
   function tableActionsFor(width: number, height: number, vizModern: boolean,
                            laneHeight: number = 30): TableActions
   {
      const model: VSTableModel = TestUtils.createMockVSTableModel("Table1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new TableActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   // The selection family. Same constructor order as TableActions and CalendarActions —
   // popService positional 6th, miniToolbarService 7th — verified against selection-list-actions.ts
   // and selection-tree-actions.ts rather than assumed.
   function selectionListActionsFor(width: number, height: number, vizModern: boolean,
                                    laneHeight: number = 30): SelectionListActions
   {
      const model: VSSelectionListModel = TestUtils.createMockVSSelectionListModel("SelectionList1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new SelectionListActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   function selectionTreeActionsFor(width: number, height: number, vizModern: boolean,
                                    laneHeight: number = 30): SelectionTreeActions
   {
      const model: VSSelectionTreeModel = TestUtils.createMockVSSelectionTreeModel("SelectionTree1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new SelectionTreeActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   // The remaining two anchored table-family types, for the kebabOnly negative assertions only.
   function crosstabActionsFor(width: number, height: number, vizModern: boolean,
                               laneHeight: number = 30): CrosstabActions
   {
      const model: VSCrosstabModel = TestUtils.createMockVSCrosstabModel("Crosstab1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new CrosstabActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   function calcTableActionsFor(width: number, height: number, vizModern: boolean,
                              laneHeight: number = 30): CalcTableActions
   {
      const model: VSCalcTableModel = TestUtils.createMockVSCalcTableModel("CalcTable1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new CalcTableActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   // The type that stays outside the anchored set once slices 4 and 5 land, and therefore the
   // control for every "a non-anchored type is untouched" assertion. Case 4 excludes it
   // permanently: it declares no titleVisible, so it has no lane to anchor into. adhocFilter is
   // set because that is the only shape in which it gets a mini-toolbar at all.
   function rangeSliderActionsFor(width: number, height: number, vizModern: boolean,
                                  laneHeight: number = 30): RangeSliderActions
   {
      const model: VSRangeSliderModel = TestUtils.createMockVSRangeSliderModel("RangeSlider1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).adhocFilter = true;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new RangeSliderActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   // Slice 4. Same constructor order as TableActions and the selection family — popService
   // positional 6th, miniToolbarService 7th.
   function selectionContainerActionsFor(width: number, height: number, vizModern: boolean,
                                         laneHeight: number = 30): SelectionContainerActions
   {
      const model: VSSelectionContainerModel =
         TestUtils.createMockVSSelectionContainerModel("SelectionContainer1");
      model.objectFormat.width = width;
      model.objectFormat.height = height;
      model.vizModern = vizModern;
      (<any> model).titleVisible = true;
      (<any> model).titleFormat = {height: laneHeight};
      return new SelectionContainerActions(model, composerContext, false, null, null, popService,
         miniToolbarService);
   }

   it("keeps the dismissal off the toolbar under the gate", () => {
      document.body.classList.add("viz-density-compact");
      const ids = actionsFor(400, 200, true).toolbarActions
         .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      expect(ids).not.toContain("vs-assembly hide-mini-toolbar");
   });

   it("still prepends the dismissal to the toolbar when the gate is off", () => {
      const ids = actionsFor(400, 200, false).toolbarActions
         .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      expect(ids[0]).toBe("vs-assembly hide-mini-toolbar");
   });

   // Composer context, so the lane term the tests below exercise does not apply here.
   it("exposes the dismissal in the menu under the gate", () => {
      document.body.classList.add("viz-density-compact");
      const ids = actionsFor(400, 200, true).menuActions
         .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      expect(ids).toContain("vs-assembly hide-mini-toolbar");
   });

   it("does not expose the dismissal in the menu when the gate is off", () => {
      const ids = actionsFor(400, 200, false).menuActions
         .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      expect(ids).not.toContain("vs-assembly hide-mini-toolbar");
   });

   // A lane under ANCHORED_LANE_MIN puts the kebab in the corner; below the height floor nothing
   // is drawn, so the dismissal there names a control that does not exist.
   describe("corner budget", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("gives the corner no toolbar slots", () =>
         expect(viewerActionsFor(400, 200, true, 0).allowedActionsNum()).toBe(0));
      it("keeps the floating hosts' slots whatever the lane", () =>
         expect(actionsFor(400, 200, true, 0).allowedActionsNum()).toBeGreaterThan(0));
      it("opens the whole inventory from the corner kebab, flattened and deduplicated", () => {
         const more = ids(viewerActionsFor(400, 200, true, 0).getMoreActions());
         expect(more).toContain("chart show-data");
         expect(more).toContain("chart open-max-mode");
         expect(more).not.toContain("menu actions");
         expect(new Set(more).size).toBe(more.length);
      });
   });

   describe("dismissal against the corner and the floor", () => {
      it("offers the dismissal in the viewer when a short lane puts the kebab in the corner", () =>
         expect(visibleMenuIds(viewerActionsFor(400, 200, true, 20)))
            .toContain("vs-assembly hide-mini-toolbar"));
      it("offers the dismissal in the viewer when the title is hidden", () =>
         expect(visibleMenuIds(viewerActionsFor(400, 200, true, 0)))
            .toContain("vs-assembly hide-mini-toolbar"));
      it("hides the dismissal below the height floor, where nothing is drawn", () =>
         expect(visibleMenuIds(viewerActionsFor(400, 30, true, 0)))
            .not.toContain("vs-assembly hide-mini-toolbar"));

      it("keeps the dismissal in the viewer when the lane can hold the strip", () => {
         expect(visibleMenuIds(viewerActionsFor(400, 200, true, 26)))
            .toContain("vs-assembly hide-mini-toolbar");
      });

      // The composer floats the strip rather than anchoring it, so a short lane changes nothing
      // there. This is the regression an ungated lane test would cause.
      it("keeps the dismissal in the composer whatever the lane", () => {
         expect(visibleMenuIds(actionsFor(400, 200, true, 20)))
            .toContain("vs-assembly hide-mini-toolbar");
      });

      it("leaves the classic toolbar dismissal alone when the lane is short", () => {
         const actions = viewerActionsFor(400, 200, false, 20);
         const toolbar = actions.toolbarActions
            .reduce((acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())),
                    [] as string[]);

         expect(toolbar[0]).toBe("vs-assembly hide-mini-toolbar");
         expect(visibleMenuIds(actions)).not.toContain("vs-assembly hide-mini-toolbar");
      });

      // The range slider is outside ANCHORED_ASSEMBLY_TYPES, so no lane of any height suppresses it.
      it("leaves a non-anchored type alone when the lane is short", () => {
         const model: VSRangeSliderModel =
            TestUtils.createMockVSRangeSliderModel("RangeSlider1");
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = true;
         (<any> model).adhocFilter = true;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: 20};
         const actions = new RangeSliderActions(model, ViewerContextProviderFactory(false), false,
            null, null, popService, miniToolbarService);

         expect(visibleMenuIds(actions)).toContain("vs-assembly hide-mini-toolbar");
      });
   });

   describe("fit ladder", () => {
      // allowedActionsNum() is in toolbar *slots*, one of which ToolbarActionsHandler spends on the
      // overflow control, so a cap of three action buttons is four slots. The rendered-button counts
      // these numbers are supposed to produce are asserted separately below and, at the DOM level,
      // in mini-toolbar.component.tl.spec.ts.
      it("caps at three actions plus the kebab under the gate however wide the assembly", () => {
         document.body.classList.add("viz-density-compact");
         expect(actionsFor(2000, 400, true).allowedActionsNum()).toBe(4);
      });

      it("does not cap when the gate is off", () => {
         expect(actionsFor(2000, 400, false).allowedActionsNum()).toBeGreaterThan(4);
      });

      it("allows no actions below the 32px control floor", () => {
         document.body.classList.add("viz-density-compact");
         expect(actionsFor(400, 24, true).allowedActionsNum()).toBe(0);
      });

      it("allows no action buttons between 32 and 56px, leaving the kebab", () => {
         document.body.classList.add("viz-density-compact");
         expect(actionsFor(400, 40, true).allowedActionsNum()).toBe(0);
      });

      it("allows three actions at 56px and above", () => {
         document.body.classList.add("viz-density-compact");
         expect(actionsFor(400, 70, true).allowedActionsNum()).toBe(4);
      });

      it("still lets width bind below the cap on a narrow assembly", () => {
         document.body.classList.add("viz-density-compact");
         expect(actionsFor(60, 200, true).allowedActionsNum()).toBeLessThan(4);
      });

      it("does not cap a type outside the anchored set even under the gate", () => {
         document.body.classList.add("viz-density-compact");
         expect(rangeSliderActionsFor(2000, 400, true).allowedActionsNum()).toBeGreaterThan(4);
      });
   });

   // The cap's whole point is how many buttons end up on the strip, and allowedActionsNum() alone
   // cannot show that: ToolbarActionsHandler.getShowingActions() reserves one of the slots for the
   // overflow control, so the slot number and the button count differ by one whenever anything
   // overflows. These assert the ids that actually reach showingActions.
   describe("cap yields three action buttons plus the kebab", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("puts the first three stable actions and the kebab on a wide strip", () => {
         const actions = actionsFor(2000, 400, true);

         // actionsFor() builds a composer context, where Edit leads the Edit/Properties pair, so
         // Edit is the third stable action here and Properties is what the cap pushes over.
         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "chart edit", "more actions"]);
         // Nothing is dropped — the rest moves into the kebab, with the full right-click menu
         // inlined after it rather than behind a "More" row.
         const more = ids(actions.getMoreActions());

         expect(more).toContain("chart properties");
         expect(more).not.toContain("menu actions");
         expect(new Set(more).size).toBe(more.length);
      });

      it("keeps all three when exactly three action buttons are available", () => {
         // Viewer with the mock model's enableAdhoc=false: chart edit is not visible, leaving
         // exactly three action buttons plus the "menu actions" wrapper.
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.objectFormat.width = 2000;
         model.objectFormat.height = 400;
         model.vizModern = true;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: 30};
         const actions = new ChartActions(model, popService, ViewerContextProviderFactory(false),
            false, null, null, miniToolbarService);

         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "chart properties", "more actions"]);
         // The wrapper is the only thing that overflows, so the kebab carries the menu itself
         // rather than a lone row opening onto it.
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
         expect(ids(actions.getMoreActions())).toContain("vs-assembly hide-mini-toolbar");
      });

      it("still overflows the wrapper into a non-empty kebab when fewer than three real actions are available", () => {
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.objectFormat.width = 2000;
         model.objectFormat.height = 400;
         model.vizModern = true;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: 30};
         model.actionNames = ["Properties"];
         const actions = new ChartActions(model, popService, ViewerContextProviderFactory(false),
            false, null, null, miniToolbarService);

         // Pre-kebab-fix this asserted the wrapper staying on the strip beside an appended-but-empty
         // kebab — the same duplicate-menu-affordance defect reported for the table family, just on
         // chart's low-real-action edge (vschart is itself in ANCHORED_ASSEMBLY_TYPES). The kebab-fix
         // budget (realActions + 1, see allowedActionsNum()) overflows the wrapper unconditionally
         // once it's visible at all, so this now matches the table's fixed behaviour instead of
         // special-casing chart.
         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "more actions"]);
         // The wrapper still leaves the strip; the kebab it lands in carries the menu inline.
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
         expect(ids(actions.getMoreActions())).toContain("vs-assembly hide-mini-toolbar");
      });

      it("gives up action buttons before the kebab when width binds below the cap", () => {
         const actions = actionsFor(120, 400, true);
         const showing = ids(actions.showingActions);

         // 120px fits three buttons, one of which is the kebab.
         expect(showing.length).toBe(3);
         expect(showing[showing.length - 1]).toBe("more actions");
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
         expect(ids(actions.getMoreActions())).toContain("vs-assembly hide-mini-toolbar");
      });

      it("still leaves only the kebab between the floor and 56px", () => {
         expect(ids(actionsFor(2000, 40, true).showingActions)).toEqual(["more actions"]);
      });

      it("still removes all chrome below the 32px floor", () => {
         expect(ids(actionsFor(2000, 24, true).showingActions)).toEqual([]);
      });
   });

   describe("kebab residency", () => {
      it("keeps a kebab at 40px where no action buttons fit", () => {
         const ids = actionsFor(400, 40, true).showingActions
            .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

         expect(ids).toEqual(["more actions"]);
      });

      it("removes all chrome below 32px", () => {
         const ids = actionsFor(400, 24, true).showingActions
            .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

         expect(ids).toEqual([]);
      });

      it("still appends a kebab rather than throwing when every toolbar action is suppressed", () => {
         // actionNames suppression is only honored by isActionVisibleInViewer() in viewer/preview
         // mode (composer ignores it), so this needs a viewer context to actually zero out every
         // action rather than the shared composer-context actionsFor() helper.
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = true;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: 30};
         // Suppress every named chart toolbar/menu action so both groups end up with zero
         // visible actions — the scenario that leaves ToolbarActionsHandler.copyActions()
         // with nothing to append the kebab onto without the this.showing.length===0 guard.
         model.actionNames = [
            "Show Data", "Show Summary Data", "Show Enlarged", "Open Max Mode", "Maximize",
            "Show Actual Size", "Close Max Mode", "Properties", "Edit", "Menu Actions"
         ];
         const actions = new ChartActions(model, popService, ViewerContextProviderFactory(false),
            false, null, null, miniToolbarService);

         let ids: string[];
         expect(() => {
            ids = actions.showingActions
               .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
         }).not.toThrow();

         expect(ids).toEqual(["more actions"]);
      });

      it("does not cap or gate-remove chrome for a type outside the anchored set", () => {
         document.body.classList.add("viz-density-compact");
         const ids = rangeSliderActionsFor(2000, 400, true).showingActions
            .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

         expect(ids).not.toContain("more actions");
      });
   });

   // On touch, mini-toolbar.component.html renders the action-button groups inside
   // @if (!mobileDevice), so no action button ever reaches the DOM and the resident kebab is the
   // only control. allowedActionsNum() has to agree with that, because it is also the budget
   // getMoreActions() subtracts: a non-zero budget makes it skip the leading actions it believes
   // are already on the strip, so the kebab opened a short list — or, when three or fewer actions
   // were visible, nothing at all, which is the reported "tapping the kebab opens nothing".
   describe("touch: the kebab carries the whole list", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
      let mobileSpy: any = null;

      // mobileDevice is an AbstractVSActions field initializer, and chart-actions' visible()
      // predicates read it, so the stub has to be installed before the constructor runs.
      function onTouch(): void {
         mobileSpy = vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(true);
      }

      afterEach(() => {
         if(mobileSpy) {
            mobileSpy.mockRestore();
            mobileSpy = null;
         }
      });

      it("uses the same predicate the template guard evaluates", () => {
         onTouch();

         expect((actionsFor(2000, 400, false) as any).mobileDevice).toBe(GuiTool.isMobileDevice());
      });

      it("allows no action-button slots on a chart under the gate", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();

         expect(actionsFor(2000, 400, true).allowedActionsNum()).toBe(0);
      });

      it("leaves the kebab alone on the strip, as in the 32-56px band", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();

         expect(ids(actionsFor(2000, 400, true).showingActions)).toEqual(["more actions"]);
      });

      it("gives the kebab a non-empty list containing the actions the cap would have put on the strip", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();
         const more = ids(actionsFor(2000, 400, true).getMoreActions());

         // The symptom: this list was empty, so VSUtil.showDropdownMenus() opened nothing.
         expect(more.length).toBeGreaterThan(0);
         // The first two of ChartActions' stable-first order — on a pointer device these are the
         // leading strip buttons, and they are exactly what getMoreActions() used to skip.
         expect(more).toContain("chart show-data");
         expect(more).toContain("chart open-max-mode");
         // Nothing visible is dropped: every visible toolbar action is reachable from the kebab.
         // Asserted by membership rather than by count, because the flattened kebab also carries
         // the menu -- see "inlines the menu instead of chaining to it" below.
         ids(ToolbarActionsHandler.getVisibleToolbarActions(actionsFor(2000, 400, true).toolbarActions))
            .filter(id => id !== "menu actions")
            .forEach(id => expect(more).toContain(id));
      });

      it("does not change the pointer case", () => {
         document.body.classList.add("viz-density-compact");
         const actions = actionsFor(2000, 400, true);

         expect(actions.allowedActionsNum()).toBe(4);
         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "chart edit", "more actions"]);
         expect(ids(actions.getMoreActions())).toContain("chart properties");
      });

      it("does not zero a type outside the anchored set on touch, even under the gate", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();

         expect(rangeSliderActionsFor(2000, 400, true).allowedActionsNum()).toBeGreaterThan(4);
      });

      it("does not zero a chart on touch when the gate is off", () => {
         onTouch();

         expect(actionsFor(2000, 400, false).allowedActionsNum()).toBeGreaterThan(4);
      });
   });

   // Zeroing the budget puts every visible *toolbar* action in the kebab, but the right-click menu
   // is a separate list, reached only through the trailing "menu actions" wrapper whose
   // childAction() is menuActions. That wrapper carried a pre-existing !mobileDevice conjunct, so on
   // touch the kebab ended at the toolbar actions and nothing in the menu had any route at all —
   // right-click does not exist there either. The relaxation is scoped to the same resident type
   // test the cap uses, so it is the wrapper's presence in getMoreActions() that has to move, and
   // only for a chart under the gate. Ids, not counts: the count is identical in two of these four
   // states.
   describe("touch: the kebab reaches the full menu", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
      const find = (groups: any[], id: string) =>
         groups.reduce((acc, g) => acc.concat(g.actions), [] as any[]).find(a => a.id() === id);
      let mobileSpy: any = null;

      function onTouch(): void {
         mobileSpy = vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(true);
      }

      afterEach(() => {
         if(mobileSpy) {
            mobileSpy.mockRestore();
            mobileSpy = null;
         }
      });

      it("inlines the menu instead of chaining to it, so nothing sits three taps deep", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();
         const actions = actionsFor(2000, 400, true);
         const more = ids(actions.getMoreActions());

         // The kebab sorts by scope now, not by overflow order: the selection verbs lead, and the
         // toolbar's own actions follow in their scope groups.
         expect(more.slice(0, 6)).toEqual(["chart drill-down", "chart drill-up", "chart brush",
                                           "chart zoom", "chart exclude-data",
                                           "chart show-details"]);
         expect(more).toEqual(expect.arrayContaining(
            ["chart show-data", "chart open-max-mode", "chart edit", "chart multi-select"]));
         // The wrapper is gone. Nesting the menu behind a "More" row put a one-tap action three
         // taps away, and repeated every id the menu shares with the toolbar across two panels.
         expect(more).not.toContain("menu actions");
         expect(new Set(more).size).toBe(more.length);
         // The menu is genuinely merged in, not merely unlinked.
         ids(actions.menuActions).filter(id => id !== "menu actions")
            .forEach(id => expect(more).toContain(id));
      });

      it("overflows into the kebab for a type outside the anchored set on touch", () => {
         document.body.classList.add("viz-density-compact");
         onTouch();
         // 60px: the range slider has only one real toolbar action, so it takes a narrower
         // width than the calendar's did to force an overflow at all.
         const more = ids(rangeSliderActionsFor(60, 400, true).getMoreActions());

         // Only the overflow itself is asserted here. The wrapper's own visible() carries
         // !mobileDevice, so on touch it is filtered out before any overflow arithmetic runs and a
         // negative assertion on it could not fail. The pointer twin below is where it measures.
         expect(more).toContain("range-slider unselect");
      });

      it("keeps the entry for a type outside the anchored set on a pointer device", () => {
         document.body.classList.add("viz-density-compact");

         expect(ids(rangeSliderActionsFor(60, 400, true).getMoreActions()))
            .toContain("menu actions");
      });

      it("does not add the entry for a chart on touch when the gate is off", () => {
         onTouch();
         const more = ids(actionsFor(120, 400, false).getMoreActions());

         expect(more).toEqual(["chart multi-select", "chart edit"]);
         expect(more).not.toContain("menu actions");
      });

      it("keeps the entry for a chart on a pointer device when the gate is off", () => {
         expect(ids(actionsFor(120, 400, false).getMoreActions()))
            .toEqual(["chart open-max-mode", "chart edit", "menu actions"]);
      });

      it("inlines the menu for a marked chart on a pointer device too", () => {
         document.body.classList.add("viz-density-compact");
         const more = ids(actionsFor(2000, 400, true).getMoreActions());

         expect(more).toContain("chart properties");
         expect(more).not.toContain("menu actions");
      });
   });

   // The rollout's first family. Tables inherit the chart's treatment unchanged; these assert that
   // the shared machinery actually reaches them, rather than that the predicate returns true.
   //
   // Counted, not enumerated. The chart's equivalents pin exact id arrays because ChartActions'
   // stable-first order is fixed by that same slice; a table's visible set depends on model state
   // (openMaxModeVisible, showDetailsVisible) that these tests do not control, and hardcoding a
   // guessed array would either be wrong or have to be back-filled from a first run — which is not
   // a test, it is a transcript. The cap arithmetic is what this task changes, so that is what is
   // asserted: four strip entries, three of them buttons and the last the kebab.
   describe("the table family is anchored", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      // tableActionsFor() uses the composer context: table open-max-mode is hidden there
      // (openMaxModeVisible requires !composer), but table export (viewer/preview-only
      // suppression, so true in composer) and table edit (composer branch of its visible()
      // predicate) are both visible — 2 real actions. The kebab-fix budget (realActions + 1, see
      // allowedActionsNum()) always overflows the trailing "menu actions" wrapper into the kebab
      // on an anchored assembly, so the strip is those 2 real actions plus the kebab: 3 entries,
      // not the pre-fix 4 (which wrongly kept the wrapper on the strip beside an empty kebab).
      it("caps a table's strip at its real action count plus the kebab under the gate", () => {
         document.body.classList.add("viz-density-compact");
         const showing = ids(tableActionsFor(2000, 400, true).showingActions);

         expect(showing).toEqual(["table export", "table edit", "more actions"]);
      });

      it("does not cap a table when the gate is off", () => {
         // Gate off and wide enough for every action, showingActions returns toolbarActions whole.
         expect(ids(tableActionsFor(2000, 400, false).showingActions).length).toBeGreaterThan(4);
      });

      it("leaves a table only its kebab between the 32px floor and 56px", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(tableActionsFor(2000, 40, true).showingActions)).toEqual(["more actions"]);
      });

      // Where no action button renders, the kebab is the whole strip. Nesting the menu behind a
      // "More" row there cost three taps to reach a one-tap action, and repeated the four entries
      // the menu-reachability fix shares with the toolbar across two adjacent panels.
      it("flattens the kebab into one panel where no action button renders", () => {
         document.body.classList.add("viz-density-compact");
         const more = ids(tableActionsFor(2000, 40, true).getMoreActions());

         expect(more).not.toContain("menu actions");
         expect(new Set(more).size).toBe(more.length);
         expect(more).toContain("table open-max-mode");
         expect(more).toContain("table properties");
      });

      // The anchored budget is min(3, realActions) + 1, so on a table the wrapper is the only
      // thing that ever overflows and the kebab would otherwise open onto a single "More" row.
      // Where real actions overflow beside it, see "the marked kebab is one level" below.
      it("flattens the kebab where the wrapper is the only thing that overflows", () => {
         document.body.classList.add("viz-density-compact");
         const more = ids(tableActionsFor(2000, 400, true).getMoreActions());

         expect(more).not.toContain("menu actions");
         expect(more).toContain("table properties");
         expect(new Set(more).size).toBe(more.length);
      });

      it("removes all chrome from a table below the 32px floor", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(tableActionsFor(2000, 24, true).showingActions)).toEqual([]);
      });
   });

   // Reproduces the reported defect: the anchored table strip showed two real buttons plus the
   // "menu actions" wrapper (duplicating open-max-mode/export via a second menu affordance) and a
   // kebab that opened empty. allowedActionsNum()'s budget must be sized off the count of real
   // (non-wrapper) visible actions, not the raw slot formula, so the wrapper is the only thing that
   // ever overflows into the kebab on an anchored assembly.
   describe("kebab fix: the wrapper is the only thing that overflows on an anchored table", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      // Viewer context, not composer: table open-max-mode requires !composer, and the mock's
      // enableAdhoc=false keeps table edit hidden regardless of context. This isolates the two
      // real actions (open-max-mode, export) the probe found with nothing selected.
      function viewerTableActionsFor(width: number, height: number, vizModern: boolean,
                                      configure?: (model: VSTableModel) => void,
                                      laneHeight: number = 30): TableActions
      {
         const model: VSTableModel = TestUtils.createMockVSTableModel("Table1");
         model.objectFormat.width = width;
         model.objectFormat.height = height;
         model.vizModern = vizModern;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: laneHeight};

         if(configure) {
            configure(model);
         }

         return new TableActions(model, ViewerContextProviderFactory(false), false, null, null,
            popService, miniToolbarService);
      }

      it("shows exactly the two real actions plus a non-empty kebab with nothing selected", () => {
         const actions = viewerTableActionsFor(2000, 400, true);

         expect(ids(actions.showingActions)).toEqual(
            ["table open-max-mode", "table export", "more actions"]);
         // The defect: this used to be empty because the wrapper never overflowed. It overflows
         // alone, so the kebab carries the menu inline rather than a lone row opening onto it.
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
         expect(ids(actions.getMoreActions())).toContain("table properties");
      });

      it("shows three real actions plus a non-empty kebab with a cell selected", () => {
         // showDetailsVisible needs summary && selectedData.size > 0 && !form (isActionVisibleInViewer
         // is unconditionally true here since viewer=false/preview=false in ViewerContextProviderFactory(false)).
         const actions = viewerTableActionsFor(2000, 400, true, model => {
            model.summary = true;
            model.selectedData = new Map([[0, [0]]]);
         });

         expect(ids(actions.showingActions)).toEqual(
            ["table open-max-mode", "table export", "table show-details", "more actions"]);
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
         expect(ids(actions.getMoreActions())).toContain("table properties");
      });

      it("still overflows the chart's wrapper beside a real action (3 real actions, budget 4)", () => {
         const actions = actionsFor(2000, 400, true);

         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "chart edit", "more actions"]);
         expect(ids(actions.getMoreActions())).toContain("chart properties");
         expect(ids(actions.getMoreActions())).not.toContain("menu actions");
      });

      it("does not push a real action into the kebab when the wrapper itself is hidden", () => {
         // actionNames=["Menu Actions"] makes the wrapper's own visible() predicate false (via
         // isActionVisibleInViewer, which reads actionNames in viewer/preview mode) without
         // removing it from toolbarActions structurally — so it is filtered out of
         // getVisibleToolbarActions rather than absent from the array. That is the case the naive
         // "cap the budget to the total visible count" fix gets wrong: with the wrapper gone the
         // total visible count equals realActions (2), and a budget of exactly 2 would force one of
         // the two real actions into the kebab. This asserts both stay on the strip.
         const actions = viewerTableActionsFor(2000, 400, true, model => {
            model.actionNames = ["Menu Actions"];
         });

         // What this test exists to guard is unchanged: both real actions stay on the strip.
         // The trailing kebab was incidental to that, and went on 2026-08-20 — nothing overflows
         // here, so it would have opened onto an empty list.
         expect(ids(actions.showingActions)).toEqual(
            ["table open-max-mode", "table export"]);
         // Nothing to overflow — the wrapper was never visible in the first place.
         expect(ids(actions.getMoreActions())).toEqual([]);
      });
   });

   // kebabOnly is a permanent property of the selection family, not a rollout stage — which is why
   // it is a capability on the actions class rather than a second entry in the anchored type set.
   // Asserting it on all eight anchored types is what stops a later slice widening it by accident.
   describe("kebabOnly capability", () => {
      it("is set on the selection family", () => {
         expect((selectionListActionsFor(400, 200, false) as any).kebabOnly).toBe(true);
         expect((selectionTreeActionsFor(400, 200, false) as any).kebabOnly).toBe(true);
      });

      it("is not set on the chart pilot or the table family", () => {
         expect((actionsFor(400, 200, false) as any).kebabOnly).toBe(false);
         expect((tableActionsFor(400, 200, false) as any).kebabOnly).toBe(false);
         expect((crosstabActionsFor(400, 200, false) as any).kebabOnly).toBe(false);
         expect((calcTableActionsFor(400, 200, false) as any).kebabOnly).toBe(false);
      });

      it("is not kebab-only for the calendar, which takes the table treatment", () => {
         expect((calendarActionsFor(400, 200, false) as any).kebabOnly).toBe(false);
      });

      it("is kebab-only for the selection container, as for the rest of its family", () => {
         expect((selectionContainerActionsFor(400, 200, false) as any).kebabOnly).toBe(true);
      });
   });

   // Rendered-control counts, not allowedActionsNum(): that returns *slots*, one of which
   // ToolbarActionsHandler spends on the overflow control. Substituting slots for buttons is what
   // hid the slot-vs-button defect through the whole chart pilot.
   describe("the selection family is kebab-only", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("allows no action-button slots at any width under the gate", () => {
         expect(selectionListActionsFor(150, 200, true).allowedActionsNum()).toBe(0);
         expect(selectionListActionsFor(400, 200, true).allowedActionsNum()).toBe(0);
         expect(selectionListActionsFor(800, 200, true).allowedActionsNum()).toBe(0);
      });

      it("renders the kebab and nothing else at any width under the gate", () => {
         expect(ids(selectionListActionsFor(150, 200, true).showingActions)).toEqual(["more actions"]);
         expect(ids(selectionListActionsFor(400, 200, true).showingActions)).toEqual(["more actions"]);
         expect(ids(selectionListActionsFor(800, 200, true).showingActions)).toEqual(["more actions"]);
      });

      it("treats the tree the same as the list", () => {
         expect(selectionTreeActionsFor(400, 200, true).allowedActionsNum()).toBe(0);
         expect(ids(selectionTreeActionsFor(400, 200, true).showingActions)).toEqual(["more actions"]);
      });

      it("leaves the width-derived number alone when the gate is off", () => {
         expect(selectionListActionsFor(800, 200, false).allowedActionsNum()).toBeGreaterThan(1);
         expect(selectionTreeActionsFor(800, 200, false).allowedActionsNum()).toBeGreaterThan(1);
      });

      // Every selection list takes the flattened branch permanently, because no action button ever
      // renders. Leaving the menu nested behind a "More" row would cost three taps to reach what
      // the strip exists to put one tap away.
      it("flattens the kebab into one panel with no wrapper row", () => {
         const more = ids(selectionListActionsFor(400, 200, true).getMoreActions());

         expect(more).not.toContain("menu actions");
         expect(more).toContain("selection-list search");
         expect(more).toContain("selection-list unselect");
      });

      it("still removes all chrome below the 32px control floor", () => {
         expect(ids(selectionListActionsFor(400, 24, true).showingActions)).toEqual([]);
      });

      // flattenedMoreActions() dedupes by id, and these entries reuse their toolbar twins' ids
      // exactly for that reason. A fresh id would put Maximize in the kebab twice, in adjacent
      // groups.
      it("shows one Maximize row in the flattened kebab, not two", () => {
         const model = TestUtils.createMockVSSelectionListModel("SelectionList1");
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = true;
         (<any> model).titleVisible = true;
         (<any> model).titleFormat = {height: 30};
         const actions = new SelectionListActions(model, ViewerContextProviderFactory(false),
            false, null, null, popService, miniToolbarService);
         const ids = actions.getMoreActions()
            .reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

         // A set, not a count: a divergent menu id would add a member here even though the
         // known-good id still appears exactly once.
         expect(new Set(ids.filter(id => /max-mode/.test(id)))).toEqual(
            new Set(["selection-list open-max-mode", "selection-list close-max-mode"]));
      });
   });

   // The lane is the anchoring mount site's business, not this list's. Six templates render
   // <mini-toolbar> and only vs-object-container binds anchorInTitleLane; the other five overlay the
   // strip on the assembly, so a lane that cannot hold a strip nobody is putting there must not
   // change what they render. Suppressing here instead emptied the composer's floating toolbar
   // whenever the title lane fell below ANCHORED_LANE_MIN — at dense, or at any author-set title
   // height under 24px — and took the composer's mobile toolbar with it. The lane rule now lives in
   // VSObjectContainer.isChromeSuppressed; these assert it is gone from here.
   describe("the lane does not reach this list", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("keeps the strip at the dense lane, at a card height that is otherwise ample", () => {
         expect(ids(actionsFor(2000, 400, true, 20).showingActions).length).toBeGreaterThan(0);
      });

      it("keeps the selection family's kebab at the dense lane", () => {
         expect(ids(selectionListActionsFor(800, 200, true, 20).showingActions))
            .toContain("more actions");
      });

      it("renders the same capped strip whatever the lane height", () => {
         // The shape of the strip is a property of the assembly, not of a lane the floating mount
         // sites never use, so a short lane must not silently restore the uncapped toolbar.
         expect(ids(actionsFor(2000, 400, true, 20).showingActions))
            .toEqual(ids(actionsFor(2000, 400, true, 30).showingActions));
         expect(actionsFor(2000, 400, true, 20).allowedActionsNum()).toBe(4);
      });

      it("keeps the strip with the title hidden, which resolves to a zero lane", () => {
         expect(ids(actionsFor(2000, 400, true, 0).showingActions).length).toBeGreaterThan(0);
      });

      it("leaves a type outside the anchored set uncapped at the dense lane", () => {
         // The range slider is outside ANCHORED_ASSEMBLY_TYPES, so neither the cap nor the lane
         // ever reached it.
         expect(rangeSliderActionsFor(2000, 400, true, 20).allowedActionsNum()).toBeGreaterThan(4);
      });

      it("leaves an anchored type uncapped when the gate is off", () => {
         expect(actionsFor(2000, 400, false, 20).allowedActionsNum()).toBeGreaterThan(4);
      });

      it("still draws nothing below the 32px control floor, which is the card's rung", () => {
         expect(ids(actionsFor(2000, 24, true, 30).showingActions)).toEqual([]);
      });
   });

   // The binding pane hosts chart, table, crosstab and calc table
   // (vsview/view/vs-object-view.component.html) but routes toolbar actions for the three table
   // types only — vsview/action/ holds no chart handler — so a chart's Properties gear dispatches
   // nowhere. Both extras were gated on the assembly's mark alone, which put them on every modern
   // chart edited here.
   describe("binding pane", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
      // toolbarActions carries every action whether or not it renders; the strip filters on
      // visible(). Properties is always in the array, so only the predicate can be asserted.
      const visibleIds = (groups: any[]) =>
         groups.reduce((acc, g) =>
            acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), [] as string[]);

      // Both flavours — opened from the composer, and opened from the viewer, which sets viewer
      // alongside binding. The mock chart hides its title, so the lane is 0 unless one is given.
      function bindingChartActions(vizModern: boolean, fromComposer: boolean,
                                   laneHeight?: number): ChartActions
      {
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = vizModern;

         if(laneHeight != null) {
            TestUtils.withTitleLane(model, laneHeight);
         }

         return new ChartActions(model, popService, BindingContextProviderFactory(fromComposer),
            false, null, null, miniToolbarService);
      }

      it("keeps Properties off the strip, opened from the composer", () => {
         expect(visibleIds(bindingChartActions(true, true).toolbarActions))
            .not.toContain("chart properties");
      });

      it("keeps Properties off the strip, opened from the viewer", () => {
         expect(visibleIds(bindingChartActions(true, false).toolbarActions))
            .not.toContain("chart properties");
      });

      it("still shows Properties outside the binding pane", () => {
         expect(visibleIds(actionsFor(400, 200, true).toolbarActions))
            .toContain("chart properties");
      });

      it("leaves the dismissal on the toolbar instead of moving it to the menu", () => {
         const actions = bindingChartActions(true, true);

         expect(ids(actions.toolbarActions)[0]).toBe("vs-assembly hide-mini-toolbar");
         expect(ids(actions.menuActions)).not.toContain("vs-assembly hide-mini-toolbar");
      });

      // The kebab renders with the gate off too, so it is not something the gate adds here.
      // What the gate changed was the toolbar losing the dismissal and the menu gaining it, so
      // assert the whole strip rather than one button: the binding pane should look the same
      // whether or not the chart is marked.
      it("renders the same strip marked as unmarked", () => {
         expect(visibleIds(bindingChartActions(true, true).toolbarActions))
            .toEqual(visibleIds(bindingChartActions(false, true).toolbarActions));
      });

      // Opened from the viewer the pane sets viewer alongside binding, so a lane rule written for
      // the anchoring host can reach it. It still floats its strip, so no lane may change it.
      it("renders the same strip marked as unmarked, opened from the viewer", () => {
         expect(visibleIds(bindingChartActions(true, false).toolbarActions))
            .toEqual(visibleIds(bindingChartActions(false, false).toolbarActions));
      });

      it("keeps the dismissal on the strip at a lane too short to anchor", () => {
         expect(ids(bindingChartActions(true, false, 20).toolbarActions)[0])
            .toBe("vs-assembly hide-mini-toolbar");
         expect(visibleIds(bindingChartActions(true, false, 20).toolbarActions))
            .toContain("vs-assembly hide-mini-toolbar");
      });
   });

   // The object wizard's preview pane is the second host with no route for these actions:
   // wizard-preview-container declares onAssemblyActionEvent and nothing under vs-wizard/ binds to
   // it, so a toolbar action there fires into an unsubscribed @Output. Its context sets
   // vsWizardPreview and leaves binding false, so the binding test above never reached it.
   describe("object wizard preview", () => {
      const visibleIds = (groups: any[]) =>
         groups.reduce((acc, g) =>
            acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), [] as string[]);
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      function wizardChartActions(vizModern: boolean): ChartActions {
         const model: VSChartModel = TestUtils.createMockVSChartModel("Chart1");
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = vizModern;
         return new ChartActions(model, popService, VSWizardPreviewContextProviderFactory(),
            false, null, null, miniToolbarService);
      }

      it("keeps Properties off the strip", () => {
         expect(visibleIds(wizardChartActions(true).toolbarActions))
            .not.toContain("chart properties");
      });

      // Without this the dismissal is unreachable here, not merely relocated: it moves into the
      // menu, and the menu's own wrapper is already hidden by !vsWizardPreview.
      it("leaves the dismissal on the toolbar, where the menu wrapper cannot carry it", () => {
         const actions = wizardChartActions(true);

         expect(ids(actions.toolbarActions)[0]).toBe("vs-assembly hide-mini-toolbar");
         expect(ids(actions.menuActions)).not.toContain("vs-assembly hide-mini-toolbar");
      });

      it("renders the same strip marked as unmarked", () => {
         expect(visibleIds(wizardChartActions(true).toolbarActions))
            .toEqual(visibleIds(wizardChartActions(false).toolbarActions));
      });
   });

   // needsKebab keys off resident, which reads the mark and the body density class and never the
   // host, so a marked chart at compact-or-above got a kebab in every host whether anything
   // overflowed or not. The design tolerates an empty kebab because the trailing "menu actions"
   // wrapper stays on the strip and carries the menu — but that wrapper is hidden in the wizard
   // (!vsWizardPreview) and vs-wizard/ has no contextmenu anchor either, so there the control
   // opened onto nothing at all.
   describe("kebab appears only where it opens onto something", () => {
      const visibleIds = (groups: any[]) =>
         groups.reduce((acc, g) =>
            acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), [] as string[]);

      function wizardChartActions(): ChartActions {
         const model: VSChartModel = TestUtils.withTitleLane(
            TestUtils.createMockVSChartModel("Chart1"));
         model.objectFormat.width = 400;
         model.objectFormat.height = 200;
         model.vizModern = true;
         return new ChartActions(model, popService, VSWizardPreviewContextProviderFactory(),
            false, null, null, miniToolbarService);
      }

      // Two visible actions against a cap of three — nothing overflows.
      it("omits the kebab in the wizard, where nothing overflows into it", () => {
         document.body.classList.add("viz-density-compact");
         const actions = wizardChartActions();

         expect(visibleIds(actions.getMoreActions())).toEqual([]);
         expect(visibleIds(actions.showingActions)).not.toContain("more actions");
      });

      // The counter-case, so the guard cannot be satisfied by dropping the kebab everywhere.
      it("still appends the kebab where actions do overflow", () => {
         document.body.classList.add("viz-density-compact");
         const actions = actionsFor(2000, 400, true);

         expect(visibleIds(actions.getMoreActions()).length).toBeGreaterThan(0);
         expect(visibleIds(actions.showingActions)).toContain("more actions");
      });

      // Touch and the 32-56px band take the flattened list, which carries the whole menu, so the
      // one route that has nothing else must keep its kebab.
      it("keeps the kebab where it is the entire strip", () => {
         document.body.classList.add("viz-density-compact");
         const actions = selectionListActionsFor(400, 40, true);

         expect(actions.allowedActionsNum()).toBe(0);
         expect(visibleIds(actions.showingActions)).toContain("more actions");
      });
   });

   // Slice 4. The container's lane is full width rather than titleRatio-split, and its children are
   // excluded from a strip of their own by isMiniToolbarVisible, so anchoring it needs no geometry
   // beyond what the six earlier types already established.
   describe("slice 4: the selection container", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("allows no action buttons at any width, leaving the kebab as the whole strip", () => {
         document.body.classList.add("viz-density-compact");
         expect(selectionContainerActionsFor(2000, 400, true).allowedActionsNum()).toBe(0);
      });

      it("draws the kebab at the compact lane", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(selectionContainerActionsFor(2000, 400, true, 26).showingActions))
            .toContain("more actions");
      });

      it("still draws the kebab in a zero-height lane, which only the container suppresses", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(selectionContainerActionsFor(2000, 400, true, 0).showingActions))
            .toContain("more actions");
      });

      it("keeps its uncapped floating toolbar when the gate is off", () => {
         expect(selectionContainerActionsFor(2000, 400, false).allowedActionsNum())
            .toBeGreaterThan(4);
      });
   });

   // Slice 5. The calendar takes the table treatment — three action buttons plus the kebab — because
   // it has the largest toolbar in the rollout at six actions. Its pre-density lane is 36 rather
   // than the defh 20 every other type carries, so it clears the threshold marked or not.
   describe("slice 5: the calendar", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("caps at three actions plus the kebab under the gate", () => {
         document.body.classList.add("viz-density-compact");
         expect(calendarActionsFor(2000, 400, true).allowedActionsNum()).toBe(4);
      });

      it("draws chrome at the compact lane", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(calendarActionsFor(2000, 400, true, 26).showingActions).length)
            .toBeGreaterThan(0);
      });

      it("draws chrome at its taller author-set lane", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(calendarActionsFor(2000, 400, true, 36).showingActions).length)
            .toBeGreaterThan(0);
      });

      it("still draws chrome in a zero-height lane, which only the container suppresses", () => {
         document.body.classList.add("viz-density-compact");
         expect(ids(calendarActionsFor(2000, 400, true, 0).showingActions).length)
            .toBeGreaterThan(0);
      });

      it("keeps its uncapped floating toolbar when the gate is off", () => {
         expect(calendarActionsFor(2000, 400, false).allowedActionsNum()).toBeGreaterThan(4);
      });
   });

   // A marked assembly's kebab already is "More", so a "More" row inside it is a menu within a menu.
   // It used to be inlined only where the wrapper overflowed alone (the calendar: four slots, three
   // real actions) and stayed nested wherever a real action overflowed beside it — the viewer chart
   // with Edit. It is now inlined wherever the wrapper overflows, and only on a marked assembly.
   describe("the marked kebab is one level", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);
      const visibleIds = (groups: any[]) =>
         groups.reduce((acc, g) =>
            acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), [] as string[]);

      // Viewer context; enableAdhoc puts Edit on the toolbar, which the cap pushes into the kebab.
      function viewerAdhocChartActions(width: number, vizModern: boolean,
                                       actionNames?: string[]): ChartActions
      {
         const model: VSChartModel = TestUtils.withTitleLane(
            TestUtils.createMockVSChartModel("Chart1"));
         model.objectFormat.width = width;
         model.objectFormat.height = 400;
         model.vizModern = vizModern;
         model.enableAdhoc = true;

         if(actionNames) {
            model.actionNames = actionNames;
         }

         return new ChartActions(model, popService, ViewerContextProviderFactory(false), false,
            null, null, miniToolbarService);
      }

      it("inlines the menu beside an overflowed Edit in the viewer", () => {
         document.body.classList.add("viz-density-compact");
         const actions = viewerAdhocChartActions(2000, true);

         expect(ids(actions.showingActions)).toEqual(
            ["chart show-data", "chart open-max-mode", "chart properties", "more actions"]);

         const more = visibleIds(actions.getMoreActions());

         expect(more).toContain("chart edit");
         expect(more).not.toContain("menu actions");
         expect(more).toContain("chart save-image-as");
         expect(more).toContain("vs-assembly hide-mini-toolbar");
         // The strip's three buttons, the gear among them, are not listed again.
         expect(more).not.toContain("chart properties");
         expect(more).not.toContain("chart show-data");
         expect(more).not.toContain("chart open-max-mode");
         expect(new Set(more).size).toBe(more.length);
      });

      // The same chart unmarked keeps its legacy overflow: More stays a nested row.
      it("leaves an unmarked chart's overflow nested", () => {
         const more = ids(viewerAdhocChartActions(120, false).getMoreActions());

         expect(more).toContain("menu actions");
         expect(more).not.toContain("chart save-image-as");
      });

      // Inlining is keyed on the wrapper being in the overflow, so a script that hides Menu Actions
      // keeps the menu out of the kebab as it keeps the wrapper off the strip.
      it("does not inline the menu where a script hides Menu Actions", () => {
         document.body.classList.add("viz-density-compact");
         const more = visibleIds(
            viewerAdhocChartActions(2000, true, ["Menu Actions"]).getMoreActions());

         expect(more).toEqual(["chart edit"]);
      });

      it("flattens the menu into the kebab", () => {
         document.body.classList.add("viz-density-compact");
         const actions = calendarActionsFor(2000, 400, true, 26);

         // Not the allowedActionsNum() === 0 route — the calendar has a budget, and action
         // buttons render beside this kebab.
         expect(actions.allowedActionsNum()).toBe(4);

         const more = ids(actions.getMoreActions());

         expect(more).not.toContain("menu actions");
         expect(more).toContain("vs-assembly hide-mini-toolbar");
         expect(more).toContain("calendar apply");
      });

      it("inlines the menu where a real action overflows beside the wrapper", () => {
         document.body.classList.add("viz-density-compact");
         const more = ids(actionsFor(2000, 400, true).getMoreActions());

         expect(more).toContain("chart properties");
         expect(more).not.toContain("menu actions");
         // The overflowed gear and the menu's Properties share an id, so it is listed once.
         expect(more.filter(id => id === "chart properties").length).toBe(1);
      });

      // The menu carries copies of the toolbar actions so they survive a lane too short to draw the
      // strip. Flattened, those copies would otherwise list the very buttons rendered beside the
      // kebab.
      it("omits what the strip is already rendering", () => {
         document.body.classList.add("viz-density-compact");
         const actions = calendarActionsFor(2000, 400, true, 26);
         const onStrip = ids(actions.showingActions).filter(id => id !== "more actions");
         const inKebab = ids(actions.getMoreActions());

         expect(onStrip.length).toBeGreaterThan(0);
         onStrip.forEach(id => expect(inKebab).not.toContain(id));
      });

      // The other half of the same rule: where no action button renders, nothing is excluded and the
      // kebab is still the whole inventory.
      it("keeps every action where the strip renders no buttons", () => {
         document.body.classList.add("viz-density-compact");
         const actions = selectionContainerActionsFor(2000, 400, true, 26);

         expect(ids(actions.showingActions).filter(id => id !== "more actions")).toEqual([]);
         expect(ids(actions.getMoreActions())).toContain("selection-container unselect-all");
      });
   });
});
