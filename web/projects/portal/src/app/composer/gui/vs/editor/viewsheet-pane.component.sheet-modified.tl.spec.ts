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

/**
 * VSPane — SheetModifiedCommand: the server refused a save because the sheet was saved
 * elsewhere after this tab opened it. The pane asks Save As / Overwrite / Cancel and emits
 * the choice for the composer to act on.
 */
import { vi } from "vitest";
import { of } from "rxjs";
import { makeMocks, renderComponent } from "./viewsheet-pane.component.test-helpers";
import { ComponentTool } from "../../../../common/util/component-tool";

afterEach(() => vi.restoreAllMocks());

async function dispatchWithChoice(choice: string | null) {
   const spy = vi.spyOn(ComponentTool, "showMessageDialog").mockReturnValue(
      choice == null ? Promise.reject("cancel") : Promise.resolve(choice));
   const mocks = makeMocks();
   const { comp } = await renderComponent(mocks);
   const emitted: any[] = [];
   comp.onSheetModified.subscribe((e: any) => emitted.push(e));
   comp.vs.saving = true;
   mocks.dispatchCommand("SheetModifiedCommand",
                         { message: "saved by bob", close: true, updateDepend: false });
   await new Promise(resolve => setTimeout(resolve));
   return { comp, spy, emitted };
}

describe("VSPane — processSheetModifiedCommand", () => {
   it("should clear saving, show the message and emit overwrite", async () => {
      const { comp, spy, emitted } = await dispatchWithChoice("overwrite");

      expect(comp.vs.saving).toBe(false);
      expect(spy.mock.calls[0][2]).toBe("saved by bob");
      expect(emitted).toEqual([
         { sheet: comp.vs, choice: "overwrite", close: true, updateDepend: false }]);
   });

   it("should emit saveAs", async () => {
      const { emitted } = await dispatchWithChoice("saveAs");

      expect(emitted.length).toBe(1);
      expect(emitted[0].choice).toBe("saveAs");
   });

   it("should emit nothing on cancel", async () => {
      const { comp, emitted } = await dispatchWithChoice("cancel");

      expect(comp.vs.saving).toBe(false);
      expect(emitted).toEqual([]);
   });
});

describe("VSPane — open in another window", () => {
   async function open(openElsewhere: boolean) {
      const spy = vi.spyOn(ComponentTool, "showMessageDialog").mockReturnValue(Promise.resolve("ok"));
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      mocks.modelService.sendModel.mockReturnValue(
         of({ body: { autoSaveFileExists: false, forbiddenSourcesMessage: "", openElsewhere } }));
      comp.openExistingViewsheet(<any> { entryId: "e1", runtimeViewsheetId: null });
      await new Promise(resolve => setTimeout(resolve));
      return { mocks, spy };
   }

   it("should warn, then still open, when the sheet is open elsewhere", async () => {
      const { mocks, spy } = await open(true);

      expect(spy.mock.calls[0][2]).toBe("_#(js:composer.sheetOpenElsewhere)");
      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
   });

   it("should not warn otherwise", async () => {
      const { mocks, spy } = await open(false);

      expect(spy).not.toHaveBeenCalled();
      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
   });
});

describe("VSPane — sheet moved from another window", () => {
   it("should attach to its runtime sheet without the autosave and elsewhere checks", async () => {
      const mocks = makeMocks();
      const { comp } = await renderComponent(mocks);
      comp.vs.closeOnServer = false;
      mocks.modelService.sendModel.mockClear();

      comp.openExistingViewsheet(<any> { entryId: "e1", runtimeViewsheetId: "rt-1" });

      expect(mocks.modelService.sendModel).not.toHaveBeenCalled();
      expect(mocks.vsClient.sendEvent).toHaveBeenCalledWith("/events/open", expect.anything());
   });
});
