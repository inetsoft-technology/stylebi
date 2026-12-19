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
 * The Data Sources workspace tab of Composer (modern look): one tab, appended after the open
 * tabs, never asks before closing, closing an editor returns to it, and nothing exists in the
 * classic look or the deployed embed mode.
 */
import "@angular/compiler";
import { http, HttpResponse } from "msw";
import { of } from "rxjs";
import { vi } from "vitest";
import { server } from "@test-mocks/server";
import { DatasourcesAsset } from "../data/datasources-asset";
import { DatasourceEditorService } from "../services/datasource-editor.service";
import { DatasourcesManagerService } from "../services/datasources-manager.service";
import { renderComponent } from "./composer-main.spec-helpers";

beforeEach(() => {
   document.body.classList.add("viz-shell");
   server.use(
      http.get("*/api/data/datasources/browser", () => HttpResponse.json({
         dataSourceList: [], currentFolder: [], root: true, newDatasourceEnabled: true,
         newVpmEnabled: true })),
      http.post("*/api/data/datasources/statuses", () => HttpResponse.json([])));
});

afterEach(() => {
   document.body.classList.remove("viz-shell");
   vi.restoreAllMocks();
});

async function setup() {
   const result = await renderComponent({ deployed: false });
   const injector = result.fixture.debugElement.injector;
   const editors = injector.get(DatasourceEditorService);
   vi.spyOn(editors, "checkAccess").mockReturnValue(of(true));
   return { ...result, editors, manager: injector.get(DatasourcesManagerService) };
}

describe("ComposerMainComponent - Data Sources tab", () => {
   it("should open one Data Sources tab, focused, and focus it again instead of opening a second", async () => {
      const { comp, manager } = await setup();

      manager.show();
      expect(comp.openedTabs.length).toBe(1);
      expect(comp.openedTabs[0].type).toBe("datasources");
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
      expect(comp.openedTabs[0].asset.isFocused).toBe(true);

      manager.show({ path: "Examples" });
      expect(comp.openedTabs.length).toBe(1);
   });

   it("should append the tab after the tabs that are already open", async () => {
      const { comp, manager, editors } = await setup();
      editors.open({ kind: "datasource", path: "Sales/Orders" });

      manager.show();

      expect(comp.openedTabs.map(t => t.type)).toEqual(["datasourceEditor", "datasources"]);
      expect(comp.focusedTab.type).toBe("datasources");
   });

   it("should hand a target to a tab that is being created and to one that exists", async () => {
      const { comp, manager } = await setup();
      const navigate = vi.spyOn(manager, "navigate");

      manager.show({ path: "Examples", select: "Examples/Sales" });
      expect(navigate).not.toHaveBeenCalled();

      manager.show({ path: "Other" });
      expect(navigate).toHaveBeenCalledWith({ path: "Other" });
      expect(comp.openedTabs.length).toBe(1);
   });

   it("should close without asking and without a modified marker", async () => {
      const { comp, manager } = await setup();
      manager.show();
      const asset = <DatasourcesAsset> comp.openedTabs[0].asset;
      expect(asset.isModified).toBe(false);

      comp.onTabClosed(comp.openedTabs[0]);

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should return to the Data Sources tab when an editor tab closes", async () => {
      const { comp, manager, editors } = await setup();
      manager.show();
      editors.open({ kind: "datasource", path: "Sales/Orders" });
      editors.open({ kind: "datasource", path: "Sales/Customers" });
      expect(comp.focusedTab.type).toBe("datasourceEditor");

      comp.onTabClosed(comp.openedTabs[2]);
      await Promise.resolve();
      await Promise.resolve();

      expect(comp.focusedTab.type).toBe("datasources");
   });

   it("should open nothing in the classic look", async () => {
      const { comp, manager } = await setup();
      document.body.classList.remove("viz-shell");

      manager.show();

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should open nothing in the deployed embed mode", async () => {
      const { comp, manager } = await setup();
      comp.deployed = true;

      manager.show();

      expect(comp.openedTabs.length).toBe(0);
   });
});
