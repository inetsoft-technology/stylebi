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
import { ComposerContextProviderFactory, ViewerContextProviderFactory } from "../context-provider.service";
import { VSSelectionTreeModel } from "../model/vs-selection-tree-model";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";
import { SelectionTreeActions } from "./selection-tree-actions";

describe("SelectionTreeActions", () => {
   const createModel: () => VSSelectionTreeModel = () => {
      return Object.assign({
         root: null,
         mode: 1,
         expandAll: false,
         levels: 1
      }, TestUtils.createMockVSSelectionBaseModel("VSSelectionTree", "name"));
   };

   //bug #17886, selection tree should have select subtree and clear subtree menus
   //bug #18179, should subtree action only when select cell
   it("check status of menu actions and toolbar actions of selection tree in composer", () => {
      const expectedMenu = [
         [
            { id: "selection-tree properties", visible: true },
            { id: "selection-tree show-format-pane", visible: true }
         ],
         [
            { id: "selection-tree select-all", visible: false },
            { id: "selection-tree select-subtree", visible: false },
            { id: "selection-tree clear-subtree", visible: false }
         ],
         [
            { id: "vs-object copy", visible: true },
            { id: "vs-object cut", visible: true },
            { id: "vs-object remove", visible: true },
            { id: "vs-object group", visible: true },
            { id: "vs-object ungroup", visible: true }
         ],
         [
            { id: "vs-object bring-forward", visible: true },
            { id: "vs-object bring-to-front", visible: true },
            { id: "vs-object send-backward", visible: true },
            { id: "vs-object send-to-back", visible: true }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "selection-tree search", visible: true },
            { id: "selection-tree sort", visible: true },
            { id: "selection-tree sort-asc", visible: false },
            { id: "selection-tree sort-desc", visible: false },
            { id: "selection-tree unselect", visible: true },
            { id: "selection-tree apply", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new SelectionTreeActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //Bug #21436
      expect(TestUtils.toString(toolbarActions[1].actions[3].label())).toBe("Sort Ascending");
      expect(TestUtils.toString(toolbarActions[1].actions[4].label())).toBe("Sort Descending");
      expect(TestUtils.toString(toolbarActions[1].actions[5].label())).toBe("Sort Hide Others");

      model.contextMenuCell = TestUtils.createMockSelectionValues();
      model.selectedRegions = [{
         col: false,
         colIndex: -1,
         dataType: "string",
         index: 0,
         level: 0,
         path: [],
         row: true,
         type: 2048}];
      expect(menuActions[1].actions[1].visible()).toBeTruthy();
      expect(menuActions[1].actions[2].visible()).toBeTruthy();
      // will hidden `select/clear subtree` action when contextMenu on leaf cell.
      expect(menuActions[1].actions[1].enabled()).toBeFalsy();
      expect(menuActions[1].actions[2].enabled()).toBeFalsy();
   });

   it("check status of menu actions and toolbar actions of selection tree in viewer and preview", () => {
      const expectedMenu = [
         [
            { id: "selection-tree properties", visible: false },
            { id: "selection-tree show-format-pane", visible: false }
         ],
         [
            { id: "selection-tree select-all", visible: false },
            { id: "selection-tree select-subtree", visible: false },
            { id: "selection-tree clear-subtree", visible: false }
         ],
         [
            { id: "vs-object copy", visible: false },
            { id: "vs-object cut", visible: false },
            { id: "vs-object remove", visible: false },
            { id: "vs-object group", visible: false },
            { id: "vs-object ungroup", visible: false }
         ],
         [
            { id: "vs-object bring-forward", visible: false },
            { id: "vs-object bring-to-front", visible: false },
            { id: "vs-object send-backward", visible: false },
            { id: "vs-object send-to-back", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "selection-tree search", visible: true },
            { id: "selection-tree sort", visible: true },
            { id: "selection-tree sort-asc", visible: false },
            { id: "selection-tree sort-desc", visible: false },
            { id: "selection-tree unselect", visible: true },
            { id: "selection-tree apply", visible: false }
         ]
      ];

      //check status in viewer
      const model = createModel();
      const actions1 = new SelectionTreeActions(model, ViewerContextProviderFactory(false));
      const menuActions1 = actions1.menuActions;
      const toolbarActions1 = actions1.toolbarActions;

      expect(menuActions1).toMatchSnapshot();
      expect(toolbarActions1).toMatchSnapshot();

      //check status in preview
      const model2 = createModel();
      const actions2 = new SelectionTreeActions(model2, ViewerContextProviderFactory(true));
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;

      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions of selection tree in viewer when single selection", () => {
      const expectedToolbar = [
         [
            { id: "selection-tree search", visible: true },
            { id: "selection-tree sort", visible: true },
            { id: "selection-tree sort-asc", visible: false },
            { id: "selection-tree sort-desc", visible: false },
            { id: "selection-tree unselect", visible: false },
            { id: "selection-tree apply", visible: false }
         ]
      ];

      const model = createModel();
      model.singleSelection = true;
      const actions = new SelectionTreeActions(model, ViewerContextProviderFactory(false));
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(toolbarActions).toMatchSnapshot();

      //Bug #21010 should disable select/clear subtree when is single selection
      model.contextMenuCell = TestUtils.createMockSelectionValues();
      expect(menuActions[1].actions[1].enabled()).toBeFalsy();
      expect(menuActions[1].actions[2].enabled()).toBeFalsy();
   });

   it("check status of toolbar actions of selection tree in composer when is dropdown", () => {
      const expectedToolbar = [
         [
            { id: "selection-tree search", visible: false },
            { id: "selection-tree sort", visible: false },
            { id: "selection-tree sort-asc", visible: false },
            { id: "selection-tree sort-desc", visible: false },
            { id: "selection-tree unselect", visible: true },
            { id: "selection-tree apply", visible: false }
         ]
      ];

      const model = createModel();
      model.dropdown = true;
      model.hidden = true;
      const actions = new SelectionTreeActions(model, ComposerContextProviderFactory());
      const toolbarActions = actions.toolbarActions;

      expect(toolbarActions).toMatchSnapshot();
   });

   //Bug #19986 should not display menu action when as data tip component
   it("should not display menu action when as data tip component", () => {
      const dataTipService: any = { isDataTip: vi.fn() };
      dataTipService.isDataTip.mockImplementation(() => true);
      const model = createModel();
      const actions = new SelectionTreeActions(model, ViewerContextProviderFactory(false), false, null, dataTipService);
      const menuActions = actions.menuActions;

      expect(menuActions.length).toBe(0);
   });

   // Max mode was toolbar-only on both selection types, so right-click reached the one action whose
   // purpose is rescuing an assembly too small to read. Ungated: it adds reachability and removes
   // nothing, and the gap predates the anchoring work.
   describe("max mode is reachable from the menu", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      const viewerActions = (overrides: any = {}) => {
         const model = Object.assign(createModel(), overrides);
         return new SelectionTreeActions(model, ViewerContextProviderFactory(false));
      };

      it("adds the pair to the menu with the toolbar's own ids", () => {
         const menu = ids(viewerActions().menuActions);

         expect(menu).toContain("selection-tree open-max-mode");
         expect(menu).toContain("selection-tree close-max-mode");
      });

      it("appends the pair last, so existing positional assertions do not shift", () => {
         const groups = viewerActions().menuActions;
         const last = ids([groups[groups.length - 1]]);

         expect(last).toEqual(
            ["selection-tree open-max-mode", "selection-tree close-max-mode"]);
      });

      it("shows exactly one of the pair at a time", () => {
         const visible = (overrides: any) => viewerActions(overrides).menuActions
            .reduce((acc, g) => acc.concat(g.actions), [] as any[])
            .filter(a => a.id().endsWith("max-mode") && a.visible())
            .map(a => a.id());

         expect(visible({ maxMode: false })).toEqual(["selection-tree open-max-mode"]);
         expect(visible({ maxMode: true })).toEqual(["selection-tree close-max-mode"]);
      });

      it("renders label-only, carrying no toolbar glyph", () => {
         const entries = viewerActions().menuActions
            .reduce((acc, g) => acc.concat(g.actions), [] as any[])
            .filter(a => a.id().endsWith("max-mode"));

         expect(entries.length).toBe(2);
         entries.forEach(a => expect(a.icon()).toBeNull());
      });

      it("is present with the gate off, since the fix is ungated", () => {
         const actions = viewerActions();
         expect(actions.getModel().vizModern).toBe(false);
         expect(ids(actions.menuActions)).toContain("selection-tree open-max-mode");
      });
   });

   // #84696: the modern kebab is divided View, Selection, Toolbar, as the list's is.
   it("divides the modern kebab into View, Selection and Toolbar, and leaves Classic alone", () => {
      const model = Object.assign(createModel(), { vizModern: true });
      const actions = new SelectionTreeActions(model, ViewerContextProviderFactory(false), false,
         null, null, null,
         new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));
      const groups = actions.getMoreActions().map(g => g.actions.map(a => a.id()));
      const view = groups.findIndex(g => g.indexOf("selection-tree open-max-mode") >= 0);
      const selection = groups.findIndex(g => g.indexOf("selection-tree reverse") >= 0);

      expect(view).toBe(0);
      expect(selection).toBe(1);
      expect(groups[view]).not.toContain("selection-tree reverse");
      expect(groups[groups.length - 1]).toEqual(["vs-assembly hide-mini-toolbar"]);

      const classic = new SelectionTreeActions(createModel(), ViewerContextProviderFactory(false));
      const same = [{ actions: [] }] as any;
      expect((<any> classic).arrangeKebab(same)).toBe(same);
   });

   // #84703: an enlarged modern strip is three fixed buttons (search, sort, unselect) and the kebab;
   // the kebab keeps the rest, once.
   describe("enlarged strip (#84703)", () => {
      const strip = (overrides: any = {}, mobile = false, toolbarBack = false) => {
         const model = Object.assign(createModel(), { vizModern: true, maxMode: true, sortType: 8 },
                                     overrides);
         model.objectFormat.height = 400;
         const context = ViewerContextProviderFactory(false);
         context.maxModeBackInToolbar = () => toolbarBack;
         const actions = new SelectionTreeActions(model, context, false, null, null,
            null, new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));
         (<any> actions).mobileDevice = mobile;
         return actions;
      };

      const shown = (actions: SelectionTreeActions) => actions.showingActions
         .map(g => g.actions.filter(a => a.visible()).map(a => a.id()))
         .reduce((a, g) => a.concat(g), [] as string[]);

      it("shows search, sort and unselect, then the kebab, when the viewer toolbar draws the Back control", () => {
         expect(shown(strip({}, false, true))).toEqual(["selection-tree search", "selection-tree sort",
                                                         "selection-tree unselect", "more actions"]);
      });

      it("carries the Back button last, before the kebab, where the toolbar does not (#84760)", () => {
         expect(shown(strip())).toEqual(["selection-tree search", "selection-tree sort", "selection-tree unselect",
                                         "selection-tree close-max-mode", "more actions"]);
      });

      it("keeps the Back item in the kebab only when the strip has no Back button", () => {
         const inKebab = (actions: SelectionTreeActions) => {
            shown(actions);
            return actions.getMoreActions().reduce((a, g) => a.concat(g.actions.filter(x => x.visible()).map(x => x.id())), [] as string[]);
         };

         expect(inKebab(strip())).not.toContain("selection-tree close-max-mode");
         expect(inKebab(strip({}, false, true))).toContain("selection-tree close-max-mode");
      });

      it("follows the sort state", () => {
         expect(shown(strip({ sortType: 1 }))).toContain("selection-tree sort-asc");
         expect(shown(strip({ sortType: 2 }))).toContain("selection-tree sort-desc");
         expect(shown(strip({ sortType: 2 }))).not.toContain("selection-tree sort");
      });

      it("leaves the three out of the kebab, which keeps the rest in its groups", () => {
         const actions = strip({}, false, true);
         shown(actions);
         const kebab = actions.getMoreActions()
            .map(g => g.actions.filter(a => a.visible()).map(a => a.id()))
            .filter(g => g.length > 0);
         const flat = kebab.reduce((a, g) => a.concat(g), [] as string[]);

         expect(flat).not.toContain("selection-tree search");
         expect(flat).not.toContain("selection-tree sort");
         expect(flat).not.toContain("selection-tree unselect");
         expect(kebab[0]).toContain("selection-tree close-max-mode");
         expect(kebab[kebab.length - 1]).toEqual(["vs-assembly hide-mini-toolbar"]);
         expect(flat).toContain("selection-tree reverse");
      });

      it("keeps the kebab alone when not enlarged, on touch, and in Classic", () => {
         expect(shown(strip({ maxMode: false }))).toEqual(["more actions"]);
         expect(shown(strip({}, true))).toEqual(["more actions"]);
         expect((<any> strip({ vizModern: false })).enlargedStrip()).toBeNull();
         expect((<any> strip()).enlargedStrip()).not.toBeNull();
      });
   });
});