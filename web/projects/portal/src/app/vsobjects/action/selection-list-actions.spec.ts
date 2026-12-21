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

import * as fs from "fs";
import * as path from "path";
import { TestUtils } from "../../common/test/test-utils";
import { ComposerContextProviderFactory, ViewerContextProviderFactory } from "../context-provider.service";
import { MiniToolbarService } from "../objects/mini-toolbar/mini-toolbar.service";
import { SelectionListActions } from "./selection-list-actions";

describe("SelectionListActions", () => {
   const createModel = () => TestUtils.createMockVSSelectionListModel("SelectionList1");

   it("check status of menu actions and toolbar actions of selection list in composer", () => {
      const expectedMenu = [
         [
            { id: "selection-list properties", visible: true },
            { id: "selection-list show-format-pane", visible: true },
            { id: "selection-list convert-to-range-slider", visible: false }
         ],
         [
            { id: "selection-list select-all", visible: false }
         ],
         [
            { id: "vs-object remove", visible: false },
            { id: "selection-list viewer-remove-from-container", visible: false }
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
            { id: "selection-list search", visible: true },
            { id: "selection-list sort", visible: true },
            { id: "selection-list sort-asc", visible: false },
            { id: "selection-list sort-desc", visible: false },
            { id: "selection-list reverse", visible: true },
            { id: "selection-list unselect", visible: true },
            { id: "selection-list apply", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new SelectionListActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //Bug #21436
      expect(TestUtils.toString(toolbarActions[1].actions[3].label())).toBe("Sort Ascending");
      expect(TestUtils.toString(toolbarActions[1].actions[4].label())).toBe("Sort Descending");
      expect(TestUtils.toString(toolbarActions[1].actions[5].label())).toBe("Sort Hide Others");

      //bug #18449, selection list in group container
      model.container = "group1";
      model.containerType = "VSGroupContainer";
      const actions2 = new SelectionListActions(model, ComposerContextProviderFactory());
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;
      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions of selection list in viewer and preview", () => {
      const expectedMenu = [
         [
            { id: "selection-list properties", visible: false },
            { id: "selection-list show-format-pane", visible: false },
            { id: "selection-list convert-to-range-slider", visible: false },
         ],
         [
            { id: "selection-list select-all", visible: false }
         ],
         [
            { id: "vs-object remove", visible: false },
            { id: "selection-list viewer-remove-from-container", visible: false }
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
            { id: "selection-list search", visible: true },
            { id: "selection-list sort", visible: true },
            { id: "selection-list sort-asc", visible: false },
            { id: "selection-list sort-desc", visible: false },
            { id: "selection-list reverse", visible: true },
            { id: "selection-list unselect", visible: true },
            { id: "selection-list apply", visible: false }
         ]
      ];

      //check status in viewer
      const model = createModel();
      const actions1 = new SelectionListActions(model, ViewerContextProviderFactory(false));
      const menuActions1 = actions1.menuActions;
      const toolbarActions1 = actions1.toolbarActions;

      expect(menuActions1).toMatchSnapshot();
      expect(toolbarActions1).toMatchSnapshot();

      //check status in preview
      const model2 = createModel();
      const actions2 = new SelectionListActions(model2, ViewerContextProviderFactory(true));
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;

      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();
   });

   it("check status of toolbar actions of selection list in viewer when single selection", () => {
      const expectedToolbar = [
         [
            { id: "selection-list open-max-mode", visible: true },
            { id: "selection-list search", visible: true },
            { id: "selection-list sort", visible: true },
            { id: "selection-list sort-asc", visible: false },
            { id: "selection-list sort-desc", visible: false },
            { id: "selection-list reverse", visible: false },
            { id: "selection-list unselect", visible: false },
            { id: "selection-list apply", visible: false }
         ]
      ];

      const model = createModel();
      model.singleSelection = true;
      const actions = new SelectionListActions(model, ViewerContextProviderFactory(false));
      const toolbarActions = actions.toolbarActions;

      expect(toolbarActions).toMatchSnapshot();
   });

   //bug#18022, bug#18105
   it("check status of menu actions and toolbar actions of selection list in composer when in selection container", () => {
      const expectedMenu = [
         [
            { id: "selection-list properties", visible: true },
            { id: "selection-list convert-to-range-slider", visible: true },
         ],
         [
            { id: "selection-list select-all", visible: false }
         ],
         [
            { id: "vs-object remove", visible: true },
            { id: "selection-list viewer-remove-from-container", visible: false }
         ],
      ];

      const expectedToolbar = [
         [
            { id: "selection-list search", visible: true },
            { id: "selection-list sort", visible: true },
            { id: "selection-list sort-asc", visible: false },
            { id: "selection-list sort-desc", visible: false },
            { id: "selection-list reverse", visible: true },
            { id: "selection-list unselect", visible: true },
            { id: "selection-list apply", visible: false }
         ]
      ];
      const model = createModel();
      model.container = "aa";
      model.containerType = "VSSelectionContainer";
      const actions = new SelectionListActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug#18046, viewer remove action
      const actions2 = new SelectionListActions(model, ViewerContextProviderFactory(false));
      const menuActions2 = actions2.menuActions;
      expect(menuActions2[2].actions[0].visible()).toBeFalsy();
      expect(menuActions2[2].actions[1].visible()).toBeTruthy();
   });

   //bug#18064
   it("check status of menu actions and toolbar actions of selection list in composer when" +
      " triggered by filter", () => {
      const expectedMenu = [
         [
            { id: "selection-list properties", visible: false },
            { id: "selection-list show-format-pane", visible: false },
            { id: "selection-list convert-to-range-slider", visible: false },
         ],
         [
            { id: "selection-list select-all", visible: false }
         ],
         [
            { id: "vs-object remove", visible: false },
            { id: "selection-list viewer-remove-from-container", visible: false }
         ],
      ];

      const expectedToolbar = [
         [
            { id: "selection-list search", visible: true },
            { id: "selection-list sort", visible: true },
            { id: "selection-list sort-asc", visible: false },
            { id: "selection-list sort-desc", visible: false },
            { id: "selection-list reverse", visible: true },
            { id: "selection-list unselect", visible: true },
            { id: "selection-list apply", visible: false }
         ]
      ];

      const model = createModel();
      model.adhocFilter = true;
      const actions = new SelectionListActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("unselect action should not be present when Single Selection is true", () => {
      const model = createModel();
      model.singleSelection = true;
      const actions = new SelectionListActions(model, ViewerContextProviderFactory(false));
      const toolbarActions = actions.toolbarActions;
      const group = toolbarActions[1];
      const unselectAction = group.actions.find((action) => action.label().indexOf("Unselect") >= 0);

      expect(unselectAction.visible()).toBeFalsy();
   });

   //Bug #19986 should not display menu action when as data tip component
   it("should not display menu action when as data tip component", () => {
      const dataTipService: any = { isDataTip: vi.fn() };
      dataTipService.isDataTip.mockImplementation(() => true);
      const model = createModel();
      const actions = new SelectionListActions(model, ViewerContextProviderFactory(false), false, null, dataTipService);
      const menuActions = actions.menuActions;

      expect(menuActions.length).toBe(0);
   });

   it("uses no Font Awesome icons (ineticons only)", () => {
      const src = fs.readFileSync(
         path.resolve(__dirname, "selection-list-actions.ts"), "utf8");
      expect(src).not.toMatch(/icon:\s*\(\)\s*=>\s*"fa /);
   });

   // #84696: the modern kebab is divided into View, Selection and Toolbar; the composer's own groups
   // keep to themselves; Classic is untouched.
   describe("kebab groups (#84696)", () => {
      const kebab = (actions: SelectionListActions) => actions.getMoreActions()
         .map(g => g.actions.map(a => a.id()))
         .filter(g => g.length > 0);

      const modern = (overrides: any = {}, composer = false) => {
         const model = Object.assign(createModel(), { vizModern: true }, overrides);
         const context = composer ? ComposerContextProviderFactory() :
            ViewerContextProviderFactory(false);
         return new SelectionListActions(model, context, false, null, null, null,
            new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));
      };

      it("divides the viewer kebab into View, Selection and Toolbar", () => {
         const groups = modern({ sortType: 1 }).getMoreActions();
         const visible = groups.map(g => g.actions.filter(a => a.visible()).map(a => a.id()))
            .filter(g => g.length > 0);

         // the fixture has no values (no Select All) and a card too short for the toolbar dismissal
         expect(visible).toEqual([
            ["selection-list open-max-mode", "selection-list search", "selection-list sort-asc"],
            ["selection-list reverse", "selection-list unselect"]
         ]);
         // Toolbar is the last group, as its own
         expect(groups[groups.length - 1].actions.map(a => a.id()))
            .toEqual(["vs-assembly hide-mini-toolbar"]);
      });

      it("shows the way back in View while enlarged", () => {
         const view = modern({ maxMode: true, sortType: 8 }).getMoreActions()[0].actions;

         expect(view.filter(a => a.visible()).map(a => a.id())).toEqual([
            "selection-list close-max-mode", "selection-list search", "selection-list sort"
         ]);
      });

      it("keeps the composer's own groups apart, after View and Selection and before Toolbar", () => {
         const groups = kebab(modern({}, true));
         const flat = groups.reduce((a, g) => a.concat(g), [] as string[]);
         const group = (id: string) => groups.findIndex(g => g.indexOf(id) >= 0);

         expect(group("selection-list properties")).toBeGreaterThan(group("selection-list reverse"));
         expect(group("selection-list properties")).toBe(group("selection-list show-format-pane"));
         expect(group("selection-list properties")).not.toBe(group("vs-object copy"));
         expect(group("vs-object copy")).not.toBe(group("vs-object order"));
         expect(flat.filter(id => id === "selection-list select-all").length).toBe(1);
         expect(group("vs-assembly hide-mini-toolbar")).toBe(groups.length - 1);
      });

      it("leaves the Classic toolbar and menu as they were", () => {
         const actions = new SelectionListActions(createModel(), ViewerContextProviderFactory(false));

         expect(actions.getModel().vizModern).toBe(false);
         expect((<any> actions).arrangeKebab([])).toEqual([]);
         const groups = [{ actions: [] }] as any;
         expect((<any> actions).arrangeKebab(groups)).toBe(groups);
      });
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
         const actions = new SelectionListActions(model, context, false, null, null,
            null, new MiniToolbarService({ runOutsideAngular: (fn: () => any) => fn() } as any));
         (<any> actions).mobileDevice = mobile;
         return actions;
      };

      const shown = (actions: SelectionListActions) => actions.showingActions
         .map(g => g.actions.filter(a => a.visible()).map(a => a.id()))
         .reduce((a, g) => a.concat(g), [] as string[]);

      it("shows search, sort and unselect, then the kebab, when the viewer toolbar draws the Back control", () => {
         expect(shown(strip({}, false, true))).toEqual(["selection-list search", "selection-list sort",
                                                         "selection-list unselect", "more actions"]);
      });

      it("carries the Back button last, before the kebab, where the toolbar does not (#84760)", () => {
         expect(shown(strip())).toEqual(["selection-list search", "selection-list sort", "selection-list unselect",
                                         "selection-list close-max-mode", "more actions"]);
      });

      it("keeps the Back item in the kebab only when the strip has no Back button", () => {
         const inKebab = (actions: SelectionListActions) => {
            shown(actions);
            return actions.getMoreActions().reduce((a, g) => a.concat(g.actions.filter(x => x.visible()).map(x => x.id())), [] as string[]);
         };

         expect(inKebab(strip())).not.toContain("selection-list close-max-mode");
         expect(inKebab(strip({}, false, true))).toContain("selection-list close-max-mode");
      });

      it("follows the sort state", () => {
         expect(shown(strip({ sortType: 1 }))).toContain("selection-list sort-asc");
         expect(shown(strip({ sortType: 2 }))).toContain("selection-list sort-desc");
         expect(shown(strip({ sortType: 2 }))).not.toContain("selection-list sort");
      });

      it("leaves the three out of the kebab, which keeps the rest in its groups", () => {
         const actions = strip({}, false, true);
         shown(actions);
         const kebab = actions.getMoreActions()
            .map(g => g.actions.filter(a => a.visible()).map(a => a.id()))
            .filter(g => g.length > 0);
         const flat = kebab.reduce((a, g) => a.concat(g), [] as string[]);

         expect(flat).not.toContain("selection-list search");
         expect(flat).not.toContain("selection-list sort");
         expect(flat).not.toContain("selection-list unselect");
         expect(kebab[0]).toContain("selection-list close-max-mode");
         expect(kebab[kebab.length - 1]).toEqual(["vs-assembly hide-mini-toolbar"]);
         expect(flat).toContain("selection-list reverse");
      });

      it("keeps the kebab alone when not enlarged, on touch, and in Classic", () => {
         expect(shown(strip({ maxMode: false }))).toEqual(["more actions"]);
         expect(shown(strip({}, true))).toEqual(["more actions"]);
         expect((<any> strip({ vizModern: false })).enlargedStrip()).toBeNull();
         expect((<any> strip()).enlargedStrip()).not.toBeNull();
      });
   });

   // Max mode was toolbar-only on both selection types, so right-click reached the one action whose
   // purpose is rescuing an assembly too small to read. Ungated: it adds reachability and removes
   // nothing, and the gap predates the anchoring work.
   describe("max mode is reachable from the menu", () => {
      const ids = (groups: any[]) =>
         groups.reduce((acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      const viewerActions = (overrides: any = {}) => {
         const model = Object.assign(createModel(), overrides);
         return new SelectionListActions(model, ViewerContextProviderFactory(false));
      };

      it("adds the pair to the menu with the toolbar's own ids", () => {
         const menu = ids(viewerActions().menuActions);

         expect(menu).toContain("selection-list open-max-mode");
         expect(menu).toContain("selection-list close-max-mode");
      });

      it("appends the pair last, so existing positional assertions do not shift", () => {
         const groups = viewerActions().menuActions;
         const last = ids([groups[groups.length - 1]]);

         expect(last).toEqual(
            ["selection-list open-max-mode", "selection-list close-max-mode"]);
      });

      it("shows exactly one of the pair at a time", () => {
         const visible = (overrides: any) => viewerActions(overrides).menuActions
            .reduce((acc, g) => acc.concat(g.actions), [] as any[])
            .filter(a => a.id().endsWith("max-mode") && a.visible())
            .map(a => a.id());

         expect(visible({ maxMode: false })).toEqual(["selection-list open-max-mode"]);
         expect(visible({ maxMode: true })).toEqual(["selection-list close-max-mode"]);
      });

      // AssemblyAction.icon is a required member (icon: () => string), so a menu entry declares it
      // returning null rather than omitting it — the precedent the table family's menu group set.
      // actions-contextmenu.component.html renders label() and an optional child arrow, nothing
      // else, so no glyph reaches the row either way.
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
         expect(ids(actions.menuActions)).toContain("selection-list open-max-mode");
      });
   });
});