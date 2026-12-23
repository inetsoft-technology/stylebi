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
import { of } from "rxjs";
import { ComponentTool } from "../../common/util/component-tool";
import { TitlePropPaneModel } from "../model/title-prop-pane-model";
import { CalcTablePropertyDialog } from "./calc-table-property-dialog.component";
import { CrosstabPropertyDialog } from "./crosstab-property-dialog.component";
import { TableViewPropertyDialog } from "./table-view-property-dialog.component";

describe("typing over a rich title on a table that is no longer modern", () => {
   const ui: any = {
      getDefaultTab: vi.fn(), setDefaultTab: vi.fn(), getObjectChange: () => of()
   };
   const property: any = {};
   const modal: any = {};
   const trap: any = {
      checkTrap: vi.fn((_info: any, ok: () => void) => ok())
   };

   function dialogModel(tp: Partial<TitlePropPaneModel>): any {
      return {
         tableViewGeneralPaneModel: {
            generalPropPaneModel: { basicGeneralPaneModel: { name: "Table1" } },
            titlePropPaneModel: { visible: true, title: "Flat", ...tp }
         },
         calcTableAdvancedPaneModel: {
            headerRowCount: 1, headerColCount: 0, rowCount: 5, colCount: 3,
            approxVisibleRows: 5, approxVisibleCols: 3
         },
         vsAssemblyScriptPaneModel: { expression: "" }
      };
   }

   const DIALOGS: [string, () => any][] = [
      ["table", () => new TableViewPropertyDialog(ui, property, modal)],
      ["crosstab", () => new CrosstabPropertyDialog(ui, property, trap, {} as any, modal)],
      ["freehand table", () => {
         const dialog: any = new CalcTablePropertyDialog(ui, property, modal);
         dialog.initialHeaderRows = 1;
         dialog.initialHeaderColumns = 0;
         return dialog;
      }]
   ];

   function open(create: () => any, tp: Partial<TitlePropPaneModel>) {
      const dialog = create();
      dialog.model = dialogModel(tp);
      const out: any[] = [];
      dialog.onCommit.subscribe((v: any) => out.push(["ok", v]));
      dialog.onApply.subscribe((v: any) => out.push(["apply", v]));
      return { dialog, out, title: dialog.model.tableViewGeneralPaneModel.titlePropPaneModel };
   }

   afterEach(() => vi.restoreAllMocks());

   describe.each(DIALOGS)("%s", (_name, create) => {
      it("asks nothing when there is nothing to lose", () => {
         const ask = vi.spyOn(ComponentTool, "showConfirmDialog");

         for(const tp of [
            {}, { richTitleMarked: false }, { richTitleMarked: false, flatTitle: "Flat" },
            { richTitleMarked: true, flatTitle: "Old" }
         ]) {
            const { dialog, out } = open(create, tp);
            dialog.closing(false);
            dialog.closing(true, true);
            expect(out.map(o => o[0])).toEqual(["ok", "apply"]);
            expect(out[1][1].collapse).toBe(true);
         }

         expect(ask).not.toHaveBeenCalled();
      });

      it("puts the title back on No", async () => {
         const ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("no");
         const { dialog, out, title } =
            open(create, { richTitleMarked: false, flatTitle: "Old", title: "New" });
         dialog.closing(false);
         expect(out).toEqual([]);
         await Promise.resolve();
         expect(ask.mock.calls[0][0]).toBe(modal);
         expect(out.length).toBe(1);
         expect(title.title).toBe("Old");
         expect(title.flatTitle).toBe("Old");
      });

      it("replaces it on Yes and asks once", async () => {
         const ask = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("yes");
         const { dialog, out, title } =
            open(create, { richTitleMarked: false, flatTitle: "Old", title: "New" });
         dialog.closing(true);
         await Promise.resolve();
         dialog.closing(false);
         expect(out.map(o => o[0])).toEqual(["apply", "ok"]);
         expect(ask).toHaveBeenCalledTimes(1);
         expect(title.title).toBe("New");
         expect(title.flatTitle).toBeNull();
      });

      it("stays open when the question is dismissed", async () => {
         vi.spyOn(ComponentTool, "showConfirmDialog").mockRejectedValue("esc");
         const { dialog, out, title } =
            open(create, { richTitleMarked: false, flatTitle: "Old", title: "New" });
         dialog.closing(false);
         await Promise.resolve();
         await Promise.resolve();
         expect(out).toEqual([]);
         expect(title.title).toBe("New");
         expect(title.flatTitle).toBe("Old");
      });
   });
});
