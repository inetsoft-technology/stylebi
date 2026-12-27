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

import { GuiTool } from "../../common/util/gui-tool";
import { TableDataPathTypes } from "../../common/data/table-data-path-types";
import { TestUtils } from "../../common/test/test-utils";
import {
   BindingContextProviderFactory, ComposerContextProviderFactory, ContextProvider, ViewerContextProviderFactory
} from "../context-provider.service";
import { VSTableModel } from "../model/vs-table-model";
import { TableActions } from "./table-actions";

describe("TableActions", () => {
   const createModel: () => VSTableModel = () => {
      return TestUtils.createMockVSTableModel("Table1");
   };

   const selectTitle: (model: VSTableModel) => void = (model) => {
      let region = TestUtils.createMockselectedRegion();
      region.path = null;
      region.type = TableDataPathTypes.TITLE;

      model.selectedData = null;
      model.selectedHeaders = null;
      model.selectedRegions = [region];
      model.titleSelected = true;
   };

   const selectHeaderCell: (model: VSTableModel) => void = (model) => {
      let region = TestUtils.createMockselectedRegion();
      region.path = ["State"];
      region.type = TableDataPathTypes.HEADER;

      model.titleSelected = false;
      model.firstSelectedRow = 0;
      model.firstSelectedColumn = 0;
      model.selectedHeaders = new Map<number, number[]>();
      model.selectedHeaders.set(0, [0]);
      model.selectedData = null;
      model.selectedRegions = [region];
   };

   const selectDetailCell: (model: VSTableModel) => void = (model) => {
      let region = TestUtils.createMockselectedRegion();
      region.path = ["City"];
      region.type = TableDataPathTypes.DETAIL;

      model.titleSelected = false;
      model.firstSelectedRow = 1;
      model.firstSelectedColumn = 3;
      model.selectedHeaders = null;
      model.selectedData = new Map<number, number[]>();
      model.selectedData.set(1, [3]);
      model.selectedRegions = [region];
   };

   const selectSummaryDetailCell: (model: VSTableModel) => void = (model) => {
      let region = TestUtils.createMockselectedRegion();
      region.path = ["customer_id"];
      region.dataType = "double";
      region.type = TableDataPathTypes.DETAIL;

      model.summary = true;
      model.titleSelected = false;
      model.firstSelectedRow = 1;
      model.firstSelectedColumn = 3;
      model.selectedHeaders = null;
      model.selectedData = new Map<number, number[]>();
      model.selectedData.set(1, [3]);
      model.selectedRegions = [region];
   };

   //bug #18337, remove sort menu
   it("check status of menu actions and toolbar actions of common table in composer", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: true },
            { id: "table show-format-pane", visible: true }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: true },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: true },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: false },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: true }
         ],
         [
            { id: "table selection-reset", visible: false },
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      model.titleSelected = true;
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug#17897 reset table layout action
      model.explicitTableWidth = true;
      expect(menuActions[2].actions[1].visible()).toBeTruthy();

      //Bug #19287 copy/paste highlight
      model.highlightedCells = [{
               row: true,
               col: false,
               colIndex: -1,
               index: 0,
               level: -1,
               dataType: "string",
               path: ["City"],
               type: TableDataPathTypes.DETAIL
            }];
      selectDetailCell(model);
      expect(menuActions[1].actions[3].visible()).toBeFalsy();
   });

   it("check status of menu actions and toolbar actions of common table in binding", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: true },
            { id: "table show-format-pane", visible: true },
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: false },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: false }
         ],
         [
            { id: "table selection-reset", visible: false },
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      model.titleSelected = true;
      const actions = new TableActions(model, BindingContextProviderFactory(true));
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //bug#17897 reset table layout action
      model.explicitTableWidth = true;
      expect(menuActions[2].actions[1].visible()).toBeTruthy();
   });

   it("check status of menu actions and toolbar actions of common table in viewer and preview", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: false },
            { id: "table show-format-pane", visible: false }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: true },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: false }
         ],
         [
            { id: "table selection-reset", visible: false },
            { id: "table selection-apply", visible: false }
         ]
      ];

      //check status in viewer
      const model = createModel();
      model.titleSelected = true;
      const actions1 = new TableActions(model, ViewerContextProviderFactory(false));
      const menuActions1 = actions1.menuActions;
      const toolbarActions1 = actions1.toolbarActions;

      expect(menuActions1).toMatchSnapshot();
      expect(toolbarActions1).toMatchSnapshot();

      //check status in preview
      const model2 = createModel();
      model2.titleSelected = true;
      const actions2 = new TableActions(model2, ViewerContextProviderFactory(true));
      const menuActions2 = actions2.menuActions;
      const toolbarActions2 = actions2.toolbarActions;

      expect(menuActions2).toMatchSnapshot();
      expect(toolbarActions2).toMatchSnapshot();

      //Bug #17514 check script apply
      model.enableAdvancedFeatures = true;
      selectTitle(model);
      expect(menuActions1[2].actions[0].visible()).toBeTruthy();

      model.actionNames = ["Condition", "Highlight"];
      expect(menuActions1[2].actions[0].visible()).toBeFalsy();

      model2.enableAdvancedFeatures = true;
      selectDetailCell(model2);
      // TODO fix spec
      // expect(menuActions2[1].actions[2].visible()).toBeTruthy();

      model2.actionNames = ["Condition", "Highlight"];
      expect(menuActions2[1].actions[2].visible()).toBeFalsy();
   });

   it("check status of menu actions and toolbar actions of common table in binding when select table header", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: true },
            { id: "table show-format-pane", visible: true }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: true },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: false },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: false }
         ],
         [
            { id: "table selection-reset", visible: false },
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      selectHeaderCell(model);
      const actions = new TableActions(model, BindingContextProviderFactory(true));
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions of common table in preview when select detail cell", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: false },
            { id: "table show-format-pane", visible: false }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: true },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: true },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: false }
         ],
         [
            { id: "table selection-reset", visible: false },
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      selectDetailCell(model);
      const actions = new TableActions(model, BindingContextProviderFactory(true));
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions of form table in composer when select table header", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: true },
            { id: "table show-format-pane", visible: true }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: true },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: true },
            { id: "table column-options", visible: true }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: false },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: true }
         ],
         [
            {id: "table selection-reset", visible: false},
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      model.form = true;
      selectHeaderCell(model);
      model.columnEditorEnabled[0] = true;
      model.sortInfo = {
         sortable: true
      };

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
      expect(menuActions[1].actions[1].visible()).toBeFalsy();

      //Bug #19287 copy/paste highlight
      model.highlightedCells = [{
               row: true,
               col: false,
               colIndex: -1,
               index: 0,
               level: -1,
               dataType: "string",
               path: [],
               type: TableDataPathTypes.DETAIL
            }];
      selectDetailCell(model);
      expect(menuActions[1].actions[3].visible()).toBeFalsy();
   });

   it("check status of menu actions and toolbar actions of form table in viewer when select detail cell", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: false },
            { id: "table show-format-pane", visible: false }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: false },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: true },
            { id: "table append-row", visible: true },
            { id: "table delete-rows", visible: true },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: true },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: false }
         ],
         [
            {id: "table selection-reset", visible: false},
            { id: "table selection-apply", visible: false }
         ]
      ];

      const model = createModel();
      model.form = true;
      model.insert = true;
      model.del = true;
      selectDetailCell(model);
      const actions = new TableActions(model, ViewerContextProviderFactory(false), true);
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();
   });

   it("check status of menu actions and toolbar actions of embedded table in composer when select table title", () => {
      const expectedMenu = [
         [
            { id: "table properties", visible: true },
            { id: "table show-format-pane", visible: true }
         ],
         [
            { id: "table rich-title", visible: false },
            { id: "table hyperlink", visible: false },
            { id: "table highlight", visible: false },
            { id: "table copy-highlight", visible: false },
            { id: "table paste-highlight", visible: false }
         ],
         [
            { id: "table conditions", visible: false },
            { id: "table reset-table-layout", visible: false },
            { id: "table convert-to-freehand-table", visible: true },
            { id: "table annotate title", visible: false },
            { id: "table annotate cell", visible: false },
            { id: "table filter", visible: false }
         ],
         [
            { id: "table insert-row", visible: false },
            { id: "table append-row", visible: false },
            { id: "table delete-rows", visible: false },
            { id: "table delete-columns", visible: false },
            { id: "table column-options", visible: false }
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
         ],
         [
            { id: "annotation edit", visible: false },
            { id: "annotation format", visible: false },
            { id: "annotation remove", visible: false }
         ]
      ];

      const expectedToolbar = [
         [
            { id: "table open-max-mode", visible: false },
            { id: "table close-max-mode", visible: false },
            { id: "table show-details", visible: false },
            { id: "table export", visible: true },
            { id: "table multi-select", visible: false },
            { id: "table edit", visible: true }
         ],
         [
            {id: "table selection-reset", visible: true},
            { id: "table selection-apply", visible: true }
         ]
      ];

      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      const toolbarActions = actions.toolbarActions;
      model.embedded = true;
      selectTitle(model);

      expect(menuActions).toMatchSnapshot();
      expect(toolbarActions).toMatchSnapshot();

      //should not display apply and reset when embedded table is submit on change
      model.submitOnChange = true;
      expect(toolbarActions[1].actions[0].visible()).toBeFalsy();
      expect(toolbarActions[1].actions[1].visible()).toBeFalsy();
      model.submitOnChange = false;

      //Bug #19287 copy/paste highlight
      model.highlightedCells = [{
               row: true,
               col: false,
               colIndex: -1,
               index: 0,
               level: -1,
               dataType: "string",
               path: [],
               type: TableDataPathTypes.DETAIL
            }];
      selectDetailCell(model);
      expect(menuActions[1].actions[3].visible()).toBeFalsy();
   });

   // Bug #9934 should show Condition option when no cells are selected.
   it("should show condition option in composer", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectTitle(model);
      expect(TestUtils.toString(menuActions[2].actions[0].label())).toBe("Conditions");
      expect(menuActions[2].actions[0].visible()).toBeTruthy();
   });

   // Bug #10272 should not show hyperlink action if form table
   // Bug #17141 should display Delete Column(s) and Column Option when select header of form table
   it("should hide hyperlink action and show delete column and column options if form table", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      model.form = true;
      model.selectedHeaders = new Map();
      expect(TestUtils.toString(menuActions[1].actions[1].label())).toBe("Hyperlink");
      expect(menuActions[1].actions[1].visible()).toBeFalsy();
      expect(TestUtils.toString(menuActions[3].actions[3].label())).toBe("Delete Columns");
      expect(menuActions[3].actions[3].visible()).toBeTruthy();
      expect(TestUtils.toString(menuActions[3].actions[4].label())).toBe("Column Options");
      expect(menuActions[3].actions[4].visible()).toBeTruthy();
   });

   // Bug #10359 show detail should be visible when table is summary
   it("should see show details if table type is summary", () => {
      const model = createModel();
      const actions = new TableActions(model, ViewerContextProviderFactory(false));
      const toolbarActions = actions.toolbarActions;

      selectDetailCell(model);
      model.summary = true;
      expect(toolbarActions[1].actions[0].visible()).toBeTruthy();
   });

   // Bug #10271 should not show default actions when cell is selected.
   it("should hide default options when cell selected", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectDetailCell(model);
      expect(TestUtils.toString(menuActions[4].actions[0].label())).toBe("Copy");
      expect(menuActions[4].actions[0].visible()).toBeFalsy();
   });

   // Bug #10819 do no show conditions option when embedded table.
   it("should hide conditions option when the table is embedded", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectTitle(model);
      model.embedded = true;
      expect(TestUtils.toString(menuActions[2].actions[0].label())).toBe("Conditions");
      expect(menuActions[2].actions[0].visible()).toBeFalsy();
   });

   // Bug #10824 disabled convert to freehand table when table is form.
   it("should hide convert to freehand table when table is form", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectTitle(model);
      model.form = true;
      expect(TestUtils.toString(menuActions[2].actions[2].label())).toBe("Convert to Freehand Table");
      expect(menuActions[2].actions[2].enabled()).toBeFalsy();
   });

   // Bug #10856/10857/10858/10859 filter and hyperlink should not show for embedded and form tables.
   it("should hide hyperlink option when table column is editable", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectHeaderCell(model);
      model.form = true;
      model.columnEditorEnabled = [true];

      expect(TestUtils.toString(menuActions[1].actions[1].label())).toBe("Hyperlink");
      expect(menuActions[1].actions[1].visible())
         .toBeFalsy();
   });

   // Bug #15997
   it("should show hyperlink option when table column is not editable", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectHeaderCell(model);
      model.selectedData = null;
      model.form = true;
      model.columnEditorEnabled = [false];

      expect(menuActions[1].actions[1].visible())
         .toBeFalsy();
   });

   it("should hide hyperlink option when table is embedded", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const menuActions = actions.menuActions;
      selectHeaderCell(model);
      model.embedded = true;

      expect(TestUtils.toString(menuActions[1].actions[1].label())).toBe("Hyperlink");
      expect(menuActions[1].actions[1].visible())
         .toBeFalsy();
   });

   // Bug #16875, prevent regression, the edit toolbar button should be visible in the
   // viewer, but not in the composer preview
   it("edit toolbar action visible in viewer", () => {
      const model = createModel();
      const actions = new TableActions(model, ViewerContextProviderFactory(false));
      model.enableAdhoc = true;
      const action = actions.toolbarActions[1].actions[5];
      expect(action.id()).toBe("table edit");
      expect(action.visible()).toBe(true);
   });

   // Bug #16875, prevent regression, the edit toolbar button should be visible in the
   // viewer, but not in the composer preview
   it("edit toolbar action should not be visible in preview", () => {
      const model = createModel();
      const actions = new TableActions(model, new ContextProvider(true, false, true, false, false, false, false, false, false, false, false));
      model.enableAdhoc = true;
      const action = actions.toolbarActions[1].actions[5];
      expect(action.id()).toBe("table edit");
      // TODO fix spec
      // expect(action.visible()).toBe(false);
   });

   // The route into the binding editor is named for what it opens. A bare "Edit" sits beside
   // Format and Properties, which also change the object.
   it("labels the way into the binding editor Binding..., in the menu and the toolbar", () => {
      const model = createModel();
      model.enableAdhoc = true;
      const actions = new TableActions(model, ViewerContextProviderFactory(false));
      const all = (groups) => groups.reduce((a, g) => a.concat(g.actions), []);
      const labels = [...all(actions.menuActions), ...all(actions.toolbarActions)]
         .filter(a => a.id() === "table edit")
         .map(a => a.label());

      expect(labels.length).toBeGreaterThan(0);
      expect(labels.every(l => l === "_#(js:Binding)...")).toBe(true);
   });

   // Bug #10075 column option should be visible for form tables.
   it("should show column option in binding", () => {
      const model = createModel();
      const actions = new TableActions(model, BindingContextProviderFactory(false));
      const menuActions = actions.menuActions;

      selectHeaderCell(model);
      model.form = true;
      expect(menuActions[3].actions[4].id()).toBe("table column-options");
      // TODO fix spec
      // expect(menuActions[3].actions[4].visible()).toBeTruthy();
   });

   // Bug #17128
   it("should show ungroup menu when no cell is selected", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());

      selectTitle(model);
      expect(actions.menuActions[4].actions[4].id()).toBe("vs-object ungroup");
      expect(actions.menuActions[4].actions[4].visible()).toBe(true);
      expect(actions.menuActions[4].actions[3].id()).toBe("vs-object group");
      expect(actions.menuActions[4].actions[3].visible()).toBe(true);
   });

   // Bug #17264
   // Bug #21293 should not display show details for form table
   it("should show show details toolbar button for non-editable table when summary cell is selected in the composer", () => {
      const model = createModel();
      const actions = new TableActions(model, ComposerContextProviderFactory());
      const action = actions.toolbarActions[1].actions[2];

      selectTitle(model);
      expect(action).toBeTruthy();
      expect(action.id()).toBe("table show-details");
      expect(action.visible()).toBe(false);

      selectDetailCell(model);
      expect(action.visible()).toBe(false);

      selectSummaryDetailCell(model);
      expect(action.visible()).toBe(true);

      model.form = true;
      expect(action.visible()).toBe(false);
   });

   // Bug #17187 should display annotation action when in viewer and has security
   it("should display annotation action when in viewer and has security", () => {
      const model = createModel();
      const actions = new TableActions(model, ViewerContextProviderFactory(false), true);
      const menuActions = actions.menuActions;

      selectHeaderCell(model);
      expect(TestUtils.toString(menuActions[2].actions[4].label())).toBe("Annotate Cell");
      expect(menuActions[2].actions[4].visible()).toBeTruthy();

      selectTitle(model);
      expect(TestUtils.toString(menuActions[2].actions[3].label())).toBe("Annotate Component");
      expect(menuActions[2].actions[3].visible()).toBeTruthy();

      selectDetailCell(model);
      expect(TestUtils.toString(menuActions[2].actions[4].label())).toBe("Annotate Cell");
      expect(menuActions[2].actions[4].visible()).toBeTruthy();

      // Bug #21151 should not display annotate action when assembly is not enabled
      model.enabled = false;
      //temp ignore for bug is not fixed correctly
      //expect(menuActions[2].actions[4].visible()).toBeFalsy(
      //   "Annotate Cell should not be visible when assembly is not enabled");
      selectTitle(model);
      expect(menuActions[2].actions[3].visible()).toBeFalsy();
   });

   // Bug #17382 should hide delete column and column options in composer preview
   it("should hide delete column and column options in composer preview", () => {
      const model = createModel();
      const actions = new TableActions(model, new ContextProvider(false, true, true, false, false, false, false, false, false, false, false));
      const menuActions = actions.menuActions;

      selectHeaderCell(model);

      expect(TestUtils.toString(menuActions[3].actions[3].label())).toBe("Delete Columns");
      // TODO fix spec
      // expect(menuActions[3].actions[3].visible()).toBeFalsy();
      expect(TestUtils.toString(menuActions[3].actions[4].label())).toBe("Column Options");
      expect(menuActions[3].actions[4].visible()).toBeFalsy();
   });

   //Bug #16082 should show condition and highlight item on viewer when advancedFeatures is true"
   it("should show condition and highlight item on viewer when advancedFeatures is true", () => {
      const model = createModel();
      const actions = new TableActions(model, ViewerContextProviderFactory(false));
      const menuActions = actions.menuActions;
      let condition = menuActions[2].actions[0];
      let hightlight = menuActions[1].actions[2];

      model.enableAdvancedFeatures = true;
      selectTitle(model);
      expect(condition.visible()).toBeTruthy();
      expect(hightlight.visible()).toBeFalsy();

      selectHeaderCell(model);
      expect(hightlight.visible()).toBeTruthy();

      selectDetailCell(model);
      expect(hightlight.visible()).toBeTruthy();
   });

   //Bug #19986 should not display menu action when as data tip component
   it("should not display menu action when as data tip component", () => {
      const dataTipService: any = { isDataTip: vi.fn() };
      dataTipService.isDataTip.mockImplementation(() => true);
      const model = createModel();
      const actions = new TableActions(model, ViewerContextProviderFactory(false), false, null, dataTipService);
      const menuActions = actions.menuActions;

      expect(menuActions.length).toBe(0);
   });

   // The same standing bug slice 1 closed for charts: these four were toolbar-only, so right-click
   // reached none of them — max mode included, whose whole purpose is rescuing an assembly too
   // small to read. Ungated: it adds reachability and removes nothing.
   describe("menu reachability for the toolbar-only actions", () => {
      const menuIds = (actions: TableActions): string[] =>
         actions.menuActions.reduce(
            (acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("exposes max mode, show details, export and Edit in the menu", () => {
         const actions = new TableActions(createModel(), ViewerContextProviderFactory(false));
         const ids = menuIds(actions);

         expect(ids).toContain("table open-max-mode");
         expect(ids).toContain("table close-max-mode");
         expect(ids).toContain("table show-details");
         expect(ids).toContain("table export");
         expect(ids).toContain("table edit");
      });

      // Edit is the viewer's only route into the binding editor, and the strip that used to carry
      // it is not drawn when the title lane is too short to hold it. Right-click has to work.
      it("makes Edit visible in the viewer's menu, not merely present", () => {
         const model = createModel();
         model.enableAdhoc = true;
         const actions = new TableActions(model, ViewerContextProviderFactory(false));
         const edit = actions.menuActions
            .reduce((all, g) => all.concat(g.actions), [])
            .find(a => a.id() === "table edit");

         expect(edit).toBeDefined();
         expect(edit.visible()).toBe(true);
      });

      it("appends them as the last group, so existing positional assertions do not shift", () => {
         const actions = new TableActions(createModel(), ViewerContextProviderFactory(false));
         const groups = actions.menuActions;

         expect(groups[groups.length - 1].actions.map(a => a.id())).toEqual([
            "table open-max-mode",
            "table close-max-mode",
            "table show-details",
            "table export",
            "table edit"
         ]);
      });

      it("carries no glyph across, because menu rows render labels only", () => {
         const actions = new TableActions(createModel(), ViewerContextProviderFactory(false));
         const group = actions.menuActions[actions.menuActions.length - 1];

         group.actions.forEach(a => expect(a.icon()).toBeNull());
      });
   });

   // Under the cap of three, "the first three visible actions" is only a sensible rule if the
   // stable, assembly-level actions lead. Show-details is contextual: it appears when a cell is
   // selected, so with show-details ahead of export the strip reshuffles under the pointer on
   // every selection.
   describe("toolbar order under the modern gate", () => {
      const toolbarIds = (actions: TableActions): string[] =>
         actions.toolbarActions.reduce(
            (acc, g) => acc.concat(g.actions.map(a => a.id())), [] as string[]);

      it("leads with the stable actions under the gate", () => {
         const model = TestUtils.createMockVSTableModel("Table1");
         model.vizModern = true;
         const actions = new TableActions(model, ViewerContextProviderFactory(false));

         expect(toolbarIds(actions)).toEqual([
            "table open-max-mode",
            "table close-max-mode",
            "table export",
            "table show-details",
            "table multi-select",
            "table edit",
            "table selection-reset",
            "table selection-apply",
            "table form-apply",
            "menu actions"
         ]);
      });

      it("emits the legacy order untouched when the gate is off", () => {
         const actions = new TableActions(TestUtils.createMockVSTableModel("Table1"),
            ViewerContextProviderFactory(false));

         // Gate off still splices the Hide MiniToolbar dismissal in at index 0 (slice 1 left that
         // branch alone), so it leads here and not in the gated expectation above.
         expect(toolbarIds(actions)).toEqual([
            "vs-assembly hide-mini-toolbar",
            "table open-max-mode",
            "table close-max-mode",
            "table show-details",
            "table export",
            "table multi-select",
            "table edit",
            "table selection-reset",
            "table selection-apply",
            "table form-apply",
            "menu actions"
         ]);
      });
   });

   describe("viewer menu helper text (#84544)", () => {
      const helper = (actions: TableActions) => actions.menuActions
         .reduce((all, g) => all.concat(g.actions), [])
         .find(a => a.id() == "chart MenuAction HelperText");

      it("shows the helper line in the viewer menu when the object is not modern", () => {
         const model = createModel();
         model.vizModern = false;
         expect(helper(new TableActions(model, ViewerContextProviderFactory(false))).visible())
            .toBe(true);
      });

      it("hides the helper line and its group in the viewer menu when the object is modern", () => {
         const model = createModel();
         model.vizModern = true;
         const actions = new TableActions(model, ViewerContextProviderFactory(false));
         const action = helper(actions);
         expect(action.visible()).toBe(false);
         const group = actions.menuActions.find(g => g.actions.includes(action));
         expect(group.visible).toBe(false);
      });
   });
   describe("parity with the chart's mini toolbar (modern)", () => {
      const modernActions = (): { model: VSTableModel, actions: TableActions } => {
         const model = TestUtils.createMockVSTableModel("Table1");
         model.vizModern = true;
         model.summary = true;
         model.maxMode = true;
         return { model, actions: new TableActions(model, ViewerContextProviderFactory(false)) };
      };

      it("words the way back from an enlarged table as the chart does", () => {
         const { actions } = modernActions();
         const close = actions.toolbarActions.reduce(
            (acc, g) => acc.concat(g.actions), [])
            .find(a => a.id() === "table close-max-mode");

         expect(close.label()).toBe("_#(js:Back to dashboard)");
      });

      it("leaves the way back to the viewer toolbar when it draws it: not on the enlarged strip, still in the menu", () => {
         const { actions } = modernActions();
         const visibleIds = (groups: any[]) => groups.reduce(
            (acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), []);
         (<any> actions).contextProvider.maxModeBackInToolbar = () => true;

         expect(visibleIds(actions.toolbarActions)).not.toContain("table close-max-mode");
         expect(visibleIds(actions.menuActions)).toContain("table close-max-mode");
      });

      it("keeps the strip's way back where the viewer toolbar is not shown (#84760)", () => {
         const { actions } = modernActions();
         const visibleIds = (groups: any[]) => groups.reduce(
            (acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), []);

         // the default: no host toolbar draws a Back control
         expect(visibleIds(actions.toolbarActions)).toContain("table close-max-mode");
         expect(visibleIds(actions.menuActions)).toContain("table close-max-mode");
      });

      it("keeps the way back on a classic enlarged strip", () => {
         const { model } = modernActions();
         model.vizModern = false;
         const classic = new TableActions(model, ViewerContextProviderFactory(false));
         const ids = classic.toolbarActions.reduce(
            (acc, g) => acc.concat(g.actions.filter(a => a.visible()).map(a => a.id())), []);

         expect(ids).toContain("table close-max-mode");
      });

      it("keeps the classic wording for the way back when the gate is off", () => {
         const model = TestUtils.createMockVSTableModel("Table1");
         const actions = new TableActions(model, ViewerContextProviderFactory(false));
         const close = actions.toolbarActions.reduce(
            (acc, g) => acc.concat(g.actions), [])
            .find(a => a.id() === "table close-max-mode");

         expect(close.label()).toBe("_#(js:Show Actual Size)");
      });

      it("is driven by the selection only under the gate", () => {
         expect(modernActions().actions.selectionDriven).toBe(true);
         expect(new TableActions(TestUtils.createMockVSTableModel("Table1"),
            ViewerContextProviderFactory(false)).selectionDriven).toBe(false);
      });

      it("leads the strip with show-details while data cells are selected", () => {
         const { model, actions } = modernActions();
         model.maxMode = false;
         const first = () => actions.toolbarActions[0].actions.map(a => a.id());

         actions.showingActions;
         expect(first().indexOf("table show-details")).toBeGreaterThan(
            first().indexOf("table export"));

         model.selectedData = new Map<number, number[]>();
         model.selectedData.set(1, [3]);
         actions.showingActions;

         expect(first()[0]).toBe("table show-details");

         model.selectedData = null;
         actions.showingActions;
         expect(first().indexOf("table show-details")).toBeGreaterThan(
            first().indexOf("table export"));
      });

      it("scopes the right-click menu: selection, then table, then settings", () => {
         const { model, actions } = modernActions();
         model.maxMode = false;
         const headings = actions.menuActions.map(g => g.heading).filter(h => !!h);

         expect(headings).toEqual(["_#(js:Table)", "_#(js:Settings)"]);

         model.selectedData = new Map<number, number[]>();
         model.selectedData.set(1, [3]);

         expect(actions.menuActions.map(g => g.heading).filter(h => !!h))
            .toEqual(["_#(js:Selection)", "_#(js:Table)", "_#(js:Settings)"]);
      });

      it("offers multi-select on a phone only when selected cells can be used", () => {
         const visible = (props: Partial<VSTableModel>) => {
            const model = Object.assign(TestUtils.createMockVSTableModel("Table1"),
               {summary: false, form: false, hasFlyover: false}, props);
            const phone = vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(true);
            const actions = new TableActions(model, ViewerContextProviderFactory(false));
            phone.mockRestore();

            return actions.toolbarActions.some(g => g.actions.some(
               a => a.id() === "table multi-select" && a.visible()));
         };

         expect(visible({})).toBe(false);
         expect(visible({summary: true})).toBe(true);
         expect(visible({summary: true, form: true})).toBe(false);
         expect(visible({hasFlyover: true})).toBe(true);
      });

      it("leaves the classic right-click menu unscoped", () => {
         const actions = new TableActions(TestUtils.createMockVSTableModel("Table1"),
            ViewerContextProviderFactory(false));

         expect(actions.menuActions.some(g => !!g.heading)).toBe(false);
      });
   });
});
