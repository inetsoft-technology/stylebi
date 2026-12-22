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
 * CalcTableLayoutPane: the rendered colors of selected cells (Bug #85043).
 *
 * The pane sets the fill on the td and calc-table-cell sets the text color on its own div, so both
 * are read from the rendered DOM. The layout is 2 x 3: "Header" is merged over (0,0)-(0,1), "User"
 * at (1,0) has its own colors, and every other cell has only the inherited text color.
 */

import { render } from "@testing-library/angular";
import { Subject } from "rxjs";
import { AiAssistantService } from "../../../../../shared/ai-assistant/ai-assistant.service";
import { GetTableLayoutCommand } from "../../binding/command/get-table-layout-command";
import { VSCalcTableEditorService } from "../../binding/services/table/vs-calc-table-editor.service";
import { Rectangle } from "../../common/data/rectangle";
import { DndService } from "../../common/dnd/dnd.service";
import { TestUtils } from "../../common/test/test-utils";
import { ViewsheetClientService } from "../../common/viewsheet-client/index";
import { CalcTableLayoutPane } from "./vs-calc-table-layout.component";

const LIGHT_BLUE = "rgb(178, 216, 255)";
const DARK_FILL = "var(--inet-viz-cell-selected-bg-dark)";
const DARK_TEXT = "var(--inet-viz-selected-text)";
const USER_FILL = "rgb(0, 0, 128)";
const USER_TEXT = "rgb(255, 0, 0)";
const DARK_MARK = { vizModern: true, vizDark: true };

function makeLayout(foreground: string): any {
   const cell = (row: number, col: number, text: string, overrides: any = {}) => ({
      row, col, text, span: null, baseInfo: null, bindingType: 0,
      cellPath: { path: [`Cell [${row},${col}]`] },
      vsFormat: { ...TestUtils.createMockVSFormatModel(), foreground, background: null },
      ...overrides
   });
   const userFormat = {
      ...TestUtils.createMockVSFormatModel(), foreground: USER_TEXT, background: USER_FILL
   };

   return {
      tableRows: [
         { row: 0, height: 20, tableCells: [
            cell(0, 0, "Header", { span: { width: 2, height: 1 } }),
            cell(0, 1, "", { baseInfo: new Rectangle(0, 0, 2, 1) }),
            cell(0, 2, "Plain"),
         ] },
         { row: 1, height: 20, tableCells: [
            cell(1, 0, "User", { vsFormat: userFormat }), cell(1, 1, "B"), cell(1, 2, "C"),
         ] },
      ],
      tableColumns: [{ col: 0, width: 80 }, { col: 1, width: 80 }, { col: 2, width: 80 }],
      selectedCells: [], selectedRect: null, selectedRegions: []
   };
}

async function renderPane(mark: { vizModern: boolean; vizDark: boolean }, foreground: string) {
   let layout: any = null;
   const editorService = {
      loadTableModel: () => {}, loadCellBinding: () => {},
      getTableLayout: () => layout, setTableLayout: (value: any) => layout = value,
      getSelectCells: () => layout?.selectedCells,
   };
   const aiAssistantService = {
      setCalcTableScriptContext: () => {}, setCalcTableRetrievalScriptContext: () => {},
      setCalcTableBindingContext: () => {},
   };
   const { fixture, container } = await render(CalcTableLayoutPane, {
      providers: [
         { provide: VSCalcTableEditorService, useValue: editorService },
         { provide: AiAssistantService, useValue: aiAssistantService },
         { provide: ViewsheetClientService,
           useValue: { commands: new Subject<any>(), sendEvent: () => {} } },
         { provide: DndService, useValue: {} },
      ],
      componentInputs: {
         vsObject: { ...TestUtils.createMockVSObjectModel("VSCalcTable", "Calc1"), ...mark } as any
      },
   });
   const pane = fixture.componentInstance;
   (pane as any).processGetTableLayoutCommand(
      { layout: makeLayout(foreground), cellBindings: {} } as unknown as GetTableLayoutCommand);
   pane.detectChanges();

   const colors = (row: number, col: number) => {
      const td = container.querySelectorAll("tr")[row].querySelectorAll("td")[col];
      const text = td.querySelector("[draggable='true']") as HTMLElement;
      return [td.style.backgroundColor, text.style.color];
   };

   // clickCell defers the selection with a timer
   const click = (row: number, col: number, init: any = {}) => {
      pane.clickCell(new MouseEvent("mousedown", init), pane.tableModel.tableRows[row].tableCells[col]);
      vi.runAllTimers();
   };

   return { colors, click };
}

describe("CalcTableLayoutPane selected cell colors", () => {
   beforeEach(() => vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] }));
   afterEach(() => vi.useRealTimers());

   it("shows a selected plain cell in the dark pair and restores it when deselected", async () => {
      const { colors, click } = await renderPane(DARK_MARK, "#e6e0e9");
      const normal = ["", "rgb(230, 224, 233)"];
      expect(colors(0, 2)).toEqual(normal);

      click(0, 2);
      expect(colors(0, 2)).toEqual([DARK_FILL, DARK_TEXT]);
      expect(colors(1, 1)).toEqual(normal);

      click(1, 1);
      expect(colors(0, 2)).toEqual(normal);
      expect(colors(1, 1)).toEqual([DARK_FILL, DARK_TEXT]);
   });

   it("shows every part of a selected merged cell in the dark pair", async () => {
      const { colors, click } = await renderPane(DARK_MARK, "#e6e0e9");

      click(0, 1); // the covered part selects the base cell
      expect(colors(0, 0)).toEqual([DARK_FILL, DARK_TEXT]);
      expect(colors(0, 1)).toEqual([DARK_FILL, DARK_TEXT]);
      expect(colors(0, 2)[0]).toBe("");
   });

   it("covers a multi-selection and gives back the colors the user set", async () => {
      const { colors, click } = await renderPane(DARK_MARK, "#e6e0e9");
      expect(colors(1, 0)).toEqual([USER_FILL, USER_TEXT]);

      click(1, 0);
      click(1, 1, { shiftKey: true });
      expect(colors(1, 0)).toEqual([DARK_FILL, DARK_TEXT]);
      expect(colors(1, 1)).toEqual([DARK_FILL, DARK_TEXT]);
      expect(colors(1, 2)[0]).toBe("");

      click(0, 2);
      expect(colors(1, 0)).toEqual([USER_FILL, USER_TEXT]);
   });

   it.each([
      ["light", { vizModern: true, vizDark: false }],
      ["classic", { vizModern: false, vizDark: false }],
   ])("keeps the light blue fill and the cell's own text for %s", async (_name, mark) => {
      const { colors, click } = await renderPane(mark, "#000000");

      click(0, 1);
      expect(colors(0, 0)).toEqual([LIGHT_BLUE, "rgb(0, 0, 0)"]);
      expect(colors(0, 1)).toEqual([LIGHT_BLUE, "rgb(0, 0, 0)"]);

      click(1, 0);
      expect(colors(1, 0)).toEqual([LIGHT_BLUE, USER_TEXT]);
      expect(colors(0, 0)).toEqual(["", "rgb(0, 0, 0)"]);
   });
});
