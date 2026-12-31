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
 * ComposerMainComponent -- closing a sheet from its own tab while another tab is in view: the view
 * stays where it is, a modified sheet is shown before the save question, and the previous tab
 * comes back once it closes.
 */

import "@angular/compiler";
import { ComponentTool } from "../../common/util/component-tool";
import { DatasourcesAsset } from "../data/datasources-asset";
import { Worksheet } from "../data/ws/worksheet";
import { ComposerTabModel } from "./composer-tab-model";
import { renderComponent } from "./composer-main.spec-helpers";

beforeAll(() => {
   (window as any).BroadcastChannel = (window as any).BroadcastChannel ?? class {
      onmessage: any = null;
      postMessage() {}
      close() {}
      addEventListener() {}
      removeEventListener() {}
   };
});

afterEach(() => {
   vi.restoreAllMocks();
   localStorage.clear();
});

async function setup() {
   const { comp: rendered } = await renderComponent();
   const comp = rendered as any;
   const sheets = ["a", "b", "c"].map((name, i) => {
      const ws = new Worksheet();
      ws.id = name;
      ws.label = name;
      ws.localId = i + 1;
      ws.runtimeId = "R-" + name;
      ws.closeOnServer = false;
      comp.sheets.push(ws);
      comp.openedTabs.push(new ComposerTabModel("worksheet", ws));
      return ws;
   });
   const page = new DatasourcesAsset();
   comp.openedTabs.push(new ComposerTabModel(page.type, page));
   const focus = (index: number) => comp.selectTab(comp.openedTabs[index]);
   const inView = () => comp.focusedTab.asset;
   return { comp, sheets, page, focus, inView };
}

const flush = () => new Promise(resolve => setTimeout(resolve));

function modify(sheet: Worksheet): void {
   vi.spyOn(sheet, "isModified").mockReturnValue(true);
}

describe("ComposerMainComponent - closing a tab that is not in view", () => {
   it("keeps the sheet in view", async () => {
      const { comp, sheets, focus, inView } = await setup();
      focus(2);
      comp.onSheetClosed(sheets[0]);

      expect(comp.sheets).toEqual([sheets[1], sheets[2]]);
      expect(inView()).toBe(sheets[2]);
   });

   it("keeps a page tab in view", async () => {
      const { comp, sheets, page, focus, inView } = await setup();
      focus(3);
      comp.onSheetClosed(sheets[1]);

      expect(comp.sheets).toEqual([sheets[0], sheets[2]]);
      expect(inView()).toBe(page);
   });

   it("still moves to the neighbor when the tab in view closes", async () => {
      const { comp, sheets, focus, inView } = await setup();
      focus(1);
      comp.onSheetClosed(sheets[1]);

      expect(inView()).toBe(sheets[2]);
   });

   it("shows a modified sheet while asking, then returns after Don't Save", async () => {
      const { comp, sheets, page, focus, inView } = await setup();
      modify(sheets[0]);
      let asked: any = null;
      vi.spyOn(ComponentTool, "showMessageDialog").mockImplementation(() => {
         asked = inView();
         return Promise.resolve("no");
      });
      focus(3);
      comp.onSheetClosed(sheets[0]);
      await flush();

      expect(asked).toBe(sheets[0]);
      expect(comp.sheets).toEqual([sheets[1], sheets[2]]);
      expect(inView()).toBe(page);
   });

   it("returns after Save, once the sheet has closed", async () => {
      const { comp, sheets, focus, inView } = await setup();
      modify(sheets[0]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("yes");
      vi.spyOn(comp, "saveAndClose").mockImplementation(() => {});
      focus(2);
      comp.onSheetClosed(sheets[0]);
      await flush();

      expect(inView()).toBe(sheets[0]);
      comp.onSheetClosed(sheets[0], true);
      expect(inView()).toBe(sheets[2]);
   });

   it("stays on the sheet after Cancel and forgets where it came from", async () => {
      const { comp, sheets, focus, inView } = await setup();
      modify(sheets[0]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("cancel");
      focus(2);
      comp.onSheetClosed(sheets[0]);
      await flush();

      expect(inView()).toBe(sheets[0]);
      comp.onSheetClosed(sheets[0], true);
      expect(inView()).toBe(sheets[1]);
   });

   async function askAndSave(sheet: number, from: number) {
      const context = await setup();
      modify(context.sheets[sheet]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("yes");
      vi.spyOn(context.comp, "saveAndClose").mockImplementation(() => {});
      context.focus(from);
      context.comp.onSheetClosed(context.sheets[sheet]);
      await flush();
      return context;
   }

   it("does not return once the user has picked a tab after an abandoned save", async () => {
      const { comp, sheets, inView } = await askAndSave(0, 2);
      comp.onTabSelected(comp.openedTabs[1]);
      comp.onTabSelected(comp.openedTabs[0]);
      comp.onSheetClosed(sheets[0], true);

      expect(inView()).toBe(sheets[1]);
   });

   it("still returns when another tab is closed while the save runs", async () => {
      const { comp, sheets, page, inView } = await askAndSave(0, 3);
      comp.onSheetClosed(sheets[1]);
      comp.onSheetClosed(sheets[0], true);

      expect(inView()).toBe(page);
   });

   it("returns when both worksheets were replaced by a reload during the save", async () => {
      const { comp, sheets, inView } = await askAndSave(0, 2);
      const closing = new Worksheet(sheets[0]);
      const previous = new Worksheet(sheets[2]);
      comp.updateSheet([sheets[0], closing]);
      comp.updateSheet([sheets[2], previous]);
      comp.onSheetClosed(closing, true);

      expect(inView()).toBe(previous);
   });
});
