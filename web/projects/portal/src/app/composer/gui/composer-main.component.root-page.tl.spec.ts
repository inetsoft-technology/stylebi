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
 * Bug #84831 step 2: the Data Worksheets root page tab of Composer (modern look): one tab, a
 * second click focuses it again, it never asks before closing, it sits beside the Data Sources
 * tab, nothing opens in the classic look or the deployed mode, and a worksheet opened from the
 * page joins the Recent list like one opened from the tree.
 */
import "@angular/compiler";
import { http, HttpResponse } from "msw";
import { vi } from "vitest";
import { server } from "@test-mocks/server";
import { DatasourcesManagerService } from "../services/datasources-manager.service";
import { makeMocks, renderComponent } from "./composer-main.spec-helpers";

const BROWSER = {
   root: true, worksheetAccess: true, currentFolder: [], folders: [], files: []
};

beforeEach(() => {
   document.body.classList.add("viz-shell");
   server.use(
      http.get("*/api/portal/data/browser", () => HttpResponse.json(BROWSER)),
      http.get("*/api/data/datasources/browser", () => HttpResponse.json({
         dataSourceList: [], currentFolder: [], root: true, newDatasourceEnabled: true,
         newVpmEnabled: true })),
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

describe("ComposerMainComponent - Data Worksheets root page tab", () => {
   it("should open one root page tab, focused", async () => {
      const { comp } = await setup();

      comp.openRootPage("worksheet");

      expect(comp.openedTabs.length).toBe(1);
      expect(comp.openedTabs[0].type).toBe("rootPage");
      expect(comp.openedTabs[0].asset.id).toBe("root-page:worksheet");
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
   });

   it("should focus the existing tab on a second click, never opening a second one", async () => {
      const { comp, manager } = await setup();
      comp.openRootPage("worksheet");
      manager.show();
      expect(comp.focusedTab.type).toBe("datasources");

      comp.openRootPage("worksheet");

      expect(comp.openedTabs.map(t => t.type)).toEqual(["rootPage", "datasources"]);
      expect(comp.focusedTab.type).toBe("rootPage");
   });

   it("should keep the Data Sources tab and the root page tab side by side", async () => {
      const { comp, manager } = await setup();

      manager.show();
      comp.openRootPage("worksheet");

      expect(comp.openedTabs.map(t => t.type)).toEqual(["datasources", "rootPage"]);
   });

   it("should close without asking", async () => {
      const { comp } = await setup();
      comp.openRootPage("worksheet");

      comp.onTabClosed(comp.openedTabs[0]);

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should do nothing in the classic look", async () => {
      const { comp } = await setup();
      document.body.classList.remove("viz-shell");

      comp.openRootPage("worksheet");

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should do nothing in the deployed mode", async () => {
      const { comp } = await setup(true);

      comp.openRootPage("worksheet");

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should add a worksheet opened from the page to the Recent list, then open it", async () => {
      const { comp, manager, mocks } = await setup();
      const open = vi.spyOn(comp, "openSheet").mockImplementation(() => {});
      const id = "1^2^__NULL__^Examples/ws^host-org";

      manager.requestOpenSheet({ type: "worksheet", assetId: id });

      expect(mocks.composerRecentService.addRecentlyViewed).toHaveBeenCalledTimes(1);
      expect((<any> mocks.composerRecentService.addRecentlyViewed).mock.calls[0][0].path)
         .toBe("Examples/ws");
      expect(open).toHaveBeenCalledWith({ type: "worksheet", assetId: id });
   });
});
