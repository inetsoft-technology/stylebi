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
 * ComposerMainComponent.goHome -- Bug #84912: the Home button asks about each modified sheet the way
 * closing its tab does (Save / Don't Save / Cancel), and leaves for the landing page only when no
 * sheet is modified. Axis: no modified sheet / one modified sheet x answer (no, cancel, yes).
 */

import "@angular/compiler";
import { ComponentTool } from "../../common/util/component-tool";
import { Viewsheet } from "../data/vs/viewsheet";
import { ComposerTabModel } from "./composer-tab-model";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";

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

async function setup(modified: boolean[]) {
   const { comp: rendered } = await renderComponent({ homeLink: "/landing" });
   const comp = rendered as any;
   const sheets = modified.map((m, i) => {
      const vs = new Viewsheet();
      vs.localId = i + 1;
      vs.runtimeId = "R-" + (i + 1);
      vs.closeOnServer = false;
      vi.spyOn(vs, "isModified").mockImplementation(() => m && comp.sheets.includes(vs));
      comp.sheets.push(vs);
      comp.openedTabs.push(new ComposerTabModel("viewsheet", vs));
      return vs;
   });
   const leave = vi.spyOn(comp, "navigateHome").mockImplementation(() => {});
   // the real one focuses the sheet at the index; closeSheet reads the focused sheet
   vi.spyOn(comp, "navigateToExisting").mockImplementation((i: number) => {
      comp._focusedSheet = comp.sheets[i];
   });
   comp._focusedSheet = sheets[0];
   const selected = vi.spyOn(comp, "onSheetSelected");
   selected.mockImplementation(() => {});
   return { comp, sheets, leave, selected };
}

const flush = () => new Promise(resolve => setTimeout(resolve));

describe("goHome [Bug #84912]", () => {
   it("leaves at once when no sheet is modified, without a dialog", async () => {
      const { comp, leave } = await setup([false, false]);
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog");
      comp.goHome();

      expect(dialog).not.toHaveBeenCalled();
      expect(leave).toHaveBeenCalledTimes(1);
   });

   it("Don't Save closes the sheet and leaves", async () => {
      const { comp, sheets, leave } = await setup([true]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("no");
      comp.goHome();
      await flush();

      expect(comp.sheets.includes(sheets[0])).toBe(false);
      expect(leave).toHaveBeenCalledTimes(1);
   });

   it("Cancel keeps the sheet and stays", async () => {
      const { comp, sheets, leave } = await setup([true]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockRejectedValue("cancel");
      comp.goHome();
      await flush();

      expect(comp.sheets.includes(sheets[0])).toBe(true);
      expect(leave).not.toHaveBeenCalled();
   });

   it("asks about every modified sheet in turn and leaves after the last", async () => {
      const { comp, leave } = await setup([true, false, true]);
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("no");
      comp.goHome();
      await flush();
      await flush();

      expect(dialog).toHaveBeenCalledTimes(2);
      expect(leave).toHaveBeenCalledTimes(1);
   });

   it("Cancel on the second sheet stops there", async () => {
      const { comp, leave } = await setup([true, true]);
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog")
         .mockResolvedValueOnce("no").mockRejectedValueOnce("cancel");
      comp.goHome();
      await flush();
      await flush();

      expect(dialog).toHaveBeenCalledTimes(2);
      expect(leave).not.toHaveBeenCalled();
   });

   it("Save leaves only after the server closes the saved sheet", async () => {
      const { comp, sheets, leave } = await setup([true]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("yes");
      const save = vi.spyOn(comp, "saveAndClose").mockImplementation(() => {});
      comp.goHome();
      await flush();

      expect(save).toHaveBeenCalledWith(sheets[0]);
      expect(leave).not.toHaveBeenCalled();

      comp.onSheetClosed(sheets[0], true);

      expect(leave).toHaveBeenCalledTimes(1);
   });

   it("a Save that is abandoned (focus moved on) does not leave when the sheet closes later", async () => {
      const { comp, sheets, leave, selected } = await setup([true]);
      vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("yes");
      vi.spyOn(comp, "saveAndClose").mockImplementation(() => {});
      comp.goHome();
      await flush();
      selected.mockRestore();
      comp.onSheetSelected({ type: "worksheet" });
      comp.onSheetClosed(sheets[0], true);

      expect(leave).not.toHaveBeenCalled();
   });
});
