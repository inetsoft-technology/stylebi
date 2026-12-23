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
import { XConstants } from "../../common/util/xconstants";
import { AssemblyAction } from "../../common/action/assembly-action";
import { TestUtils } from "../../common/test/test-utils";
import { ComposerContextProviderFactory, ViewerContextProviderFactory } from "../context-provider.service";
import { BaseTableActions } from "./base-table-actions";
import { CalcTableActions } from "./calc-table-actions";
import { CrosstabActions } from "./crosstab-actions";
import { TableActions } from "./table-actions";

describe("BaseTableActions.sortIcon", () => {
   function iconFor(sortValue: number): string {
      const actions: any = Object.create(BaseTableActions.prototype);
      actions.model = { sortInfo: { sortValue } };
      return actions.sortIcon;
   }

   it("returns valid ineticons names for every sort state", () => {
      expect(iconFor(XConstants.SORT_ASC)).toBe("sort-ascending-icon");
      expect(iconFor(XConstants.SORT_DESC)).toBe("sort-descending-icon");
      expect(iconFor(XConstants.SORT_VALUE_ASC)).toBe("sort-value-ascending-icon");
      expect(iconFor(XConstants.SORT_VALUE_DESC)).toBe("sort-value-descending-icon");
      expect(iconFor(0)).toBe("sort-icon");
   });
});

describe("BaseTableActions Rich Title...", () => {
   const KINDS: [string, any, () => any][] = [
      ["table", TableActions, () => TestUtils.createMockVSTableModel("Table1")],
      ["crosstab", CrosstabActions, () => TestUtils.createMockVSCrosstabModel("Crosstab1")],
      ["calc-table", CalcTableActions, () => TestUtils.createMockVSCalcTableModel("Calc1")]
   ];

   describe.each(KINDS)("%s", (prefix, Actions, createModel) => {
      function entries(context: any, change: any = {}): AssemblyAction[] {
         const model = Object.assign(createModel(), {
            vizModern: true, titleSelected: true, selectedData: null, selectedHeaders: null
         }, change);
         const actions = new Actions(model, context);
         return actions.menuActions.flatMap((g: any) => g.actions)
            .filter((a: AssemblyAction) => a.id().endsWith(" rich-title"));
      }

      const composer = () => ComposerContextProviderFactory();

      it("is offered once for a modern table's selected title in the composer", () => {
         const found = entries(composer());
         expect(found.map(a => a.id())).toEqual([prefix + " rich-title"]);
         expect(found[0].visible()).toBe(true);
         expect(found[0].enabled()).toBe(true);
         expect(found[0].label()).toBe("_#(js:Rich Title)...");
         expect(found[0].icon()).toBe("text-size-icon");
      });

      it("isn't offered on a classic table or without the title selected", () => {
         expect(entries(composer(), { vizModern: false })[0].visible()).toBe(false);
         expect(entries(composer(), { vizModern: undefined })[0].visible()).toBe(false);
         expect(entries(composer(), { titleSelected: false })[0].visible()).toBe(false);
         expect(entries(composer(), {
            titleSelected: false, selectedHeaders: new Map([[0, [0]]])
         })[0].visible()).toBe(false);
      });

      it("isn't offered in the viewer or a wizard", () => {
         expect(entries(ViewerContextProviderFactory(false))[0].visible()).toBe(false);
         expect(entries({ ...composer(), vsWizard: true })[0].visible()).toBe(false);
         expect(entries({ ...composer(), vsWizardPreview: true })[0].visible()).toBe(false);
      });
   });
});
