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
 * Bug #84831 step 4: the Library root page tab of Composer (modern look): one tab, a second click
 * focuses it again, it sits beside the other page tabs, it never asks before closing, nothing
 * opens in the classic look or the deployed mode, and the requests of the page (open a script or
 * a table style, new table style, new script) reach the same Composer routines as the tree's.
 */
import "@angular/compiler";
import { http, HttpResponse } from "msw";
import { vi } from "vitest";
import { server } from "@test-mocks/server";
import { DatasourcesManagerService } from "../services/datasources-manager.service";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";

beforeEach(() => {
   document.body.classList.add("viz-shell");
   server.use(
      http.get("*/api/portal/data/browser", () => HttpResponse.json({
         root: true, worksheetAccess: true, currentFolder: [], folders: [], files: [] })),
      http.get("*/api/data/datasources/browser", () => HttpResponse.json({
         dataSourceList: [], currentFolder: [], root: true, newDatasourceEnabled: true,
         newVpmEnabled: true })),
      http.get("*/api/portal/dashboard-tab-model", () => HttpResponse.json({})),
      http.post("*/api/data/datasources/statuses", () => HttpResponse.json([])));
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

async function setup(deployed = false) {
   const mocks = makeMocks();
   const result = await renderComponent({ deployed }, mocks);
   const injector = result.fixture.debugElement.injector;
   return { ...result, mocks, manager: injector.get(DatasourcesManagerService) };
}

describe("ComposerMainComponent - Library root page tab", () => {
   it("A1 should open one root page tab, focused", async () => {
      const { comp } = await setup();

      comp.openRootPage("library");

      expect(comp.openedTabs.length).toBe(1);
      expect(comp.openedTabs[0].type).toBe("rootPage");
      expect(comp.openedTabs[0].asset.id).toBe("root-page:library");
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
   });

   it("A1 should focus the existing tab on a second click, never opening a second one", async () => {
      const { comp, manager } = await setup();
      comp.openRootPage("library");
      manager.show();
      expect(comp.focusedTab.type).toBe("datasources");

      comp.openRootPage("library");

      expect(comp.openedTabs.map(t => t.type)).toEqual(["rootPage", "datasources"]);
      expect(comp.focusedTab.type).toBe("rootPage");
   });

   it("A11 should keep the other page tabs when the Library page opens", async () => {
      const { comp } = await setup();

      comp.openRootPage("worksheet");
      comp.openRootPage("library");

      expect(comp.openedTabs.map(t => t.asset.id))
         .toEqual(["root-page:worksheet", "root-page:library"]);
      expect(comp.focusedTab.asset.id).toBe("root-page:library");
   });

   it("A11 should close without asking", async () => {
      const { comp } = await setup();
      comp.openRootPage("library");

      comp.onTabClosed(comp.openedTabs[0]);

      expect(comp.openedTabs.length).toBe(0);
   });

   it("A12 should do nothing in the classic look", async () => {
      const { comp } = await setup();
      document.body.classList.remove("viz-shell");

      comp.openRootPage("library");

      expect(comp.openedTabs.length).toBe(0);
   });

   it("A12 should do nothing in the deployed mode", async () => {
      const { comp } = await setup(true);

      comp.openRootPage("library");

      expect(comp.openedTabs.length).toBe(0);
   });

   it("E6 should add a style or script opened from the page to the Recent list, then open it", async () => {
      const { comp, manager, mocks } = await setup();
      const open = vi.spyOn(comp, "openLibraryAsset").mockImplementation(() => {});
      const id = "16^1048576^__NULL__^Script Function/f1^host-org";
      const event: any = { assetId: id, type: "script" };

      manager.requestOpenLibraryAsset(event);

      expect(mocks.composerRecentService.addRecentlyViewed).toHaveBeenCalledTimes(1);
      expect((<any> mocks.composerRecentService.addRecentlyViewed).mock.calls[0][0].path)
         .toBe("Script Function/f1");
      expect(open).toHaveBeenCalledWith(event);
   });

   it("E3 should start a new table style as the tree does", async () => {
      const { comp, manager } = await setup();
      const spy = vi.spyOn(comp, "onNewTableStyle").mockImplementation(() => {});

      manager.requestNewTableStyle();

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("E4 should start a new script function as the tree does", async () => {
      const { comp, manager } = await setup();
      const spy = vi.spyOn(comp, "openNewScriptAsset").mockImplementation(() => {});

      manager.requestNewScript();

      expect(spy).toHaveBeenCalledTimes(1);
   });
});
