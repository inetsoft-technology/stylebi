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
 * Bug #86447: each table whose rows were selectable only with the mouse is wired to
 * selectableRows. Behaviour of the directive itself is in selectable-rows.directive.tl.spec.ts.
 */
import { NO_ERRORS_SCHEMA, Type } from "@angular/core";
import { fireEvent, render } from "@testing-library/angular";
import { FiltersPane } from "../../composer/dialog/vs/filters-pane.component";
import { LocalizationPane } from "../../composer/dialog/vs/localization-pane.component";
import { TabListPane } from "../../composer/dialog/vs/tab-list-pane.component";
import { AliasPane } from "../../graph/dialog/alias-pane.component";
import {
   EditableTableComponent
} from "../../portal/schedule/schedule-task-editor/editable-table/editable-table.component";
import { AutoDrillDialog } from "../dialog/auto-drill-dialog/auto-drill-dialog.component";
import {
   ValueRangeSelectableList
} from "../dialog/value-range-selectable-list/value-range-selectable-list.component";
import {
   VariableListEditor
} from "../dialog/variable-list-dialog/variable-list-editor/variable-list-editor.component";

async function setup<T>(component: Type<T>, componentInputs: any) {
   const { fixture, container } = await render(component, {
      schemas: [NO_ERRORS_SCHEMA], componentInputs
   });
   const settle = async () => {
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
   };
   const all = (selector: string) =>
      Array.from((container as HTMLElement).querySelectorAll<HTMLElement>(selector));
   // Space on the row, then the rows' aria-selected values
   const space = async (rows: string, index: number, init: KeyboardEventInit = {}) => {
      fireEvent.keyDown(all(rows)[index], { key: " ", ...init });
      await settle();
      return all(rows).map(row => row.getAttribute("aria-selected"));
   };

   await settle();
   return { all, space };
}

const column = (name: string) => ({ column: name, filterId: name });

describe("selectable table rows (#86447)", () => {
   it("dashboard filters: both tables, with Ctrl+Space adding to the selection", async () => {
      const { all, space } = await setup(FiltersPane, {
         model: { filters: [column("a"), column("b")], sharedFilters: [column("c"), column("d")] }
      });

      expect(all("[role=grid]").length).toBe(2);
      expect(await space("td.filters-col", 1)).toEqual(["false", "true"]);
      expect(await space("td.filters-col", 0, { ctrlKey: true })).toEqual(["true", "true"]);
      expect(await space("tbody tr:has(input)", 1)).toEqual(["false", "true"]);
   });

   it("dashboard localization", async () => {
      const { space } = await setup(LocalizationPane, {
         model: {
            components: { label: "root", leaf: false, children: [] },
            localized: [{ name: "a", textId: "a" }, { name: "b", textId: "b" }]
         }
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
      expect(await space("tbody tr", 0, { ctrlKey: true })).toEqual(["true", "true"]);
   });

   it("tab list", async () => {
      const { space } = await setup(TabListPane, {
         model: { assemblies: ["a", "b"], labels: ["a", "b"] }
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
   });

   it("chart alias", async () => {
      const { space } = await setup(AliasPane, {
         model: { aliasList: [{ value: "a", label: "a" }, { value: "b", label: "b" }] }
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
   });

   it("auto drill", async () => {
      const { all, space } = await setup(AutoDrillDialog, {
         model: { drills: [["Name"], ["a"], ["b"]] }
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
      expect(all(".modal-footer button").some(b => (b as HTMLButtonElement).disabled))
         .toBe(false);
   });

   it("value range list", async () => {
      const { space } = await setup(ValueRangeSelectableList, {
         rangeList: [{ key: "0-1", label: "a" }, { key: "1-2", label: "b" }], selectedIndex: 0
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
   });

   it("variable list", async () => {
      const { all, space } = await setup(VariableListEditor, {
         variableList: [{ label: "a", value: "1" }, { label: "b", value: "2" }],
         dataType: "string"
      });

      expect(await space("tbody tr", 1)).toEqual(["false", "true"]);
      expect((all("[data-test=move-up-button]")[0] as HTMLButtonElement).disabled).toBe(false);
   });

   it("schedule editable table: Shift+Space selects a range", async () => {
      const { space } = await setup(EditableTableComponent, {
         items: ["a", "b", "c"], title: "Items", selectedItems: []
      });

      expect(await space("tbody tr", 0)).toEqual(["true", "false", "false"]);
      expect(await space("tbody tr", 2, { shiftKey: true })).toEqual(["true", "true", "true"]);
   });
});
