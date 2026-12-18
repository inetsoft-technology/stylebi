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
 * Move a sheet tab into a new composer window.
 */
import "@angular/compiler";
import { vi } from "vitest";
import { ComponentTool } from "../../common/util/component-tool";
import { ComposerMainComponent } from "./composer-main.component";
import { ComposerTabModel } from "./composer-tab-model";
import { Viewsheet } from "../data/vs/viewsheet";
import { Worksheet } from "../data/ws/worksheet";
import { SheetTabSelectorComponent } from "./tab-selector/sheet-tab-selector.component";
import { renderComponent } from "./composer-main.spec-helpers";
import { readOwnedSheets } from "../services/owned-sheets";

afterEach(() => vi.restoreAllMocks());

describe("ComposerMainComponent — onTabMoved", () => {
   it("should hand a viewsheet's runtime sheet to the new window and close the tab locally",
      async () => {
         const { comp } = await renderComponent();
         const vs = new Viewsheet(null as any);
         vs.id = "1^128^__NULL__^dash";
         vs.runtimeId = "rt-1";
         const open = vi.spyOn(window, "open").mockReturnValue({} as any);
         const closed = vi.spyOn(comp, "onSheetClosed").mockImplementation(() => {});

         comp.onTabMoved(new ComposerTabModel("viewsheet", vs));

         const url = new URL(String(open.mock.calls[0][0]), "http://x/sree/app/composer");
         expect(url.pathname.endsWith("/composer")).toBe(true);
         expect(url.searchParams.get("vsId")).toBe(vs.id);
         expect(url.searchParams.get("runtimeId")).toBe("rt-1");
         expect(vs.closeOnServer).toBe(false);
         expect(closed).toHaveBeenCalledWith(vs, true);
      });

   it("should keep the tab, and the runtime sheet, when the window is blocked", async () => {
      const { comp } = await renderComponent();
      const vs = new Viewsheet(null as any);
      vs.id = "1^128^__NULL__^dash";
      vs.runtimeId = "rt-1";
      vi.spyOn(window, "open").mockReturnValue(null);
      const closed = vi.spyOn(comp, "onSheetClosed").mockImplementation(() => {});

      comp.onTabMoved(new ComposerTabModel("viewsheet", vs));

      expect(vs.closeOnServer).toBe(true);
      expect(closed).not.toHaveBeenCalled();
   });

   it("should refuse to move a modified worksheet", async () => {
      const { comp } = await renderComponent();
      const ws = new Worksheet();
      ws.id = "1^2^__NULL__^ws";
      ws.runtimeId = "ws-rt";
      vi.spyOn(ws, "isModified").mockReturnValue(true);
      const open = vi.spyOn(window, "open").mockReturnValue({} as any);
      const dialog = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue("ok");

      comp.onTabMoved(new ComposerTabModel("worksheet", ws));

      expect(dialog).toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
   });

   it("should open a saved worksheet by id in the new window and close it here", async () => {
      const { comp } = await renderComponent();
      const ws = new Worksheet();
      ws.id = "1^2^__NULL__^ws";
      ws.runtimeId = "ws-rt";
      vi.spyOn(ws, "isModified").mockReturnValue(false);
      const open = vi.spyOn(window, "open").mockReturnValue({} as any);
      const closed = vi.spyOn(comp, "onSheetClosed").mockImplementation(() => {});

      comp.onTabMoved(new ComposerTabModel("worksheet", ws));

      const url = new URL(String(open.mock.calls[0][0]), "http://x/sree/app/composer");
      expect(url.searchParams.get("wsId")).toBe(ws.id);
      expect(url.searchParams.has("runtimeId")).toBe(false);
      expect(closed).toHaveBeenCalledWith(ws, true);
   });
});

describe("SheetTabSelectorComponent — canMove", () => {
   const comp = new SheetTabSelectorComponent(null, null, null);

   it("should allow saved viewsheets and worksheets only", () => {
      const vs = new Viewsheet(null as any);
      vs.id = "x";
      expect(comp.canMove(new ComposerTabModel("viewsheet", vs))).toBe(true);

      vs.newSheet = true;
      expect(comp.canMove(new ComposerTabModel("viewsheet", vs))).toBe(false);

      const ws = new Worksheet();
      ws.id = "w";
      expect(comp.canMove(new ComposerTabModel("worksheet", ws))).toBe(true);
      expect(comp.canMove(new ComposerTabModel("script", <any> { id: "s" }))).toBe(false);
   });

   it("should not move a preview viewsheet", () => {
      const vs = new Viewsheet(null as any);
      vs.id = "x";
      vs.preview = true;
      expect(comp.canMove(new ComposerTabModel("viewsheet", vs))).toBe(false);
   });
});

describe("ComposerMainComponent — status bar requests", () => {
   it("should move the sheet of the tab that matches the status bar request", async () => {
      const { comp } = await renderComponent();
      const vs = new Viewsheet(null as any);
      const tab = new ComposerTabModel("viewsheet", vs);
      comp.openedTabs = [tab];
      const moved = vi.spyOn(comp, "onTabMoved").mockImplementation(() => {});

      comp.onSheetMoveRequested(vs);
      comp.onSheetMoveRequested(new Viewsheet(null as any));

      expect(moved).toHaveBeenCalledTimes(1);
      expect(moved).toHaveBeenCalledWith(tab);
   });

   it("should close through the tab selector so the usual checks run", async () => {
      const { comp } = await renderComponent();
      const vs = new Viewsheet(null as any);
      const tab = new ComposerTabModel("viewsheet", vs);
      comp.openedTabs = [tab];
      comp.tabSelector = <any> { closeTab: vi.fn() };

      comp.onSheetCloseRequested(vs);

      expect(comp.tabSelector.closeTab).toHaveBeenCalledWith(tab);
   });
});

describe("ComposerMainComponent — sheets of a reloaded tab", () => {
   afterEach(() => window.sessionStorage.clear());

   it("should remember the runtime ids of its sheets when the page goes away", async () => {
      const { comp } = await renderComponent();
      const vs = new Viewsheet(null as any);
      vs.runtimeId = "rt-1";
      const ws = new Worksheet();
      ws.runtimeId = "rt-2";
      const unsaved = new Viewsheet(null as any);
      comp.sheets = [vs, ws, unsaved];
      // a modified sheet keeps the page open for the confirmation; the ids are saved either way
      vi.spyOn(vs, "isModified").mockReturnValue(true);

      comp.beforeunloadHandler({});

      expect(readOwnedSheets()).toEqual(["rt-1", "rt-2"]);
   });
});
