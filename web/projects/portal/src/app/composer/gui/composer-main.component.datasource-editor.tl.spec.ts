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
 * The hosting API of Composer for data source editors: open a tab, focus the existing tab of the
 * same key, close with the unsaved changes question, and the unload warning. The editor inside the
 * tab is covered by datasource-editor-tab.component.tl.spec.ts.
 */
import "@angular/compiler";
import { of } from "rxjs";
import { vi } from "vitest";
import { DatasourceEditorAsset } from "../data/datasource-editor-asset";
import { DatasourceEditorService } from "../services/datasource-editor.service";
import { renderComponent } from "./composer-main.spec-helpers";

afterEach(() => vi.restoreAllMocks());

async function setup() {
   const result = await renderComponent();
   const service = result.fixture.debugElement.injector.get(DatasourceEditorService);
   // the permission check of the Portal guards is covered by datasource-editor-access.spec.ts
   vi.spyOn(service, "checkAccess").mockReturnValue(of(true));
   return { ...result, service };
}

const assetOf = (tab: { asset: any }) => <DatasourceEditorAsset> tab.asset;

describe("ComposerMainComponent - data source editor tabs", () => {
   it("should open an editor as the focused tab without changing the address", async () => {
      const { comp, service } = await setup();
      const href = window.location.href;

      service.open({ kind: "datasource", path: "Sales/Orders" });

      expect(comp.openedTabs.length).toBe(1);
      expect(comp.openedTabs[0].type).toBe("datasourceEditor");
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
      expect(assetOf(comp.openedTabs[0]).label).toBe("Orders");
      expect(comp.openedTabs[0].asset.isFocused).toBe(true);
      expect(window.location.href).toBe(href);
   });

   it("should focus the existing tab for the same path and open a tab for another path",
      async () => {
         const { comp, service } = await setup();

         service.open({ kind: "datasource", path: "Sales/Orders" });
         service.open({ kind: "datasource", path: "Sales/Customers" });
         expect(comp.openedTabs.length).toBe(2);
         expect(comp.focusedTab).toBe(comp.openedTabs[1]);

         service.open({ kind: "datasource", path: "Sales/Orders" });
         expect(comp.openedTabs.length).toBe(2);
         expect(comp.focusedTab).toBe(comp.openedTabs[0]);
         expect(comp.openedTabs[0].asset.isFocused).toBe(true);
         expect(comp.openedTabs[1].asset.isFocused).toBe(false);
      });

   it("should open each new data source in its own tab", async () => {
      const { comp, service } = await setup();

      service.open({ kind: "datasource", datasourceType: "REST", parentPath: "Sales" });
      service.open({ kind: "datasource", datasourceType: "REST", parentPath: "Sales" });

      expect(comp.openedTabs.length).toBe(2);
      expect(assetOf(comp.openedTabs[0]).id).not.toBe(assetOf(comp.openedTabs[1]).id);
   });

   it("should keep the tab when leaving is declined and close it when it is allowed", async () => {
      const { comp, service } = await setup();
      service.open({ kind: "datasource", path: "Sales/Orders" });
      const asset = assetOf(comp.openedTabs[0]);
      const canLeave = vi.fn().mockResolvedValue(false);
      asset.host = { canLeave };

      comp.onTabClosed(comp.openedTabs[0]);
      await Promise.resolve();
      await Promise.resolve();
      expect(canLeave).toHaveBeenCalledTimes(1);
      expect(comp.openedTabs.length).toBe(1);

      canLeave.mockResolvedValue(true);
      comp.onTabClosed(comp.openedTabs[0]);
      await Promise.resolve();
      await Promise.resolve();
      expect(comp.openedTabs.length).toBe(0);
      expect(comp.focusedTab).toBeFalsy();
   });

   it("should close a tab when the host asks, and focus the tab that remains", async () => {
      const { comp, service } = await setup();
      service.open({ kind: "datasource", path: "Sales/Orders" });
      service.open({ kind: "datasource", path: "Sales/Customers" });

      service.closeTab(assetOf(comp.openedTabs[1]));

      expect(comp.openedTabs.length).toBe(1);
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
   });

   it("should focus a model browser tab only when it is open", async () => {
      const { comp, service } = await setup();
      service.open({ kind: "modelBrowser", database: "Sales" });
      service.open({ kind: "datasource", path: "Sales/Orders" });
      expect(comp.focusedTab).toBe(comp.openedTabs[1]);

      service.focusIfOpen({ kind: "modelBrowser", params: {}, queryParams: { databaseName: "Sales" } });
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);

      service.focusIfOpen({ kind: "modelBrowser", params: {}, queryParams: { databaseName: "Other" } });
      expect(comp.openedTabs.length).toBe(2);
      expect(comp.focusedTab).toBe(comp.openedTabs[0]);
   });

   it("should label two same-named models of different databases with the database", async () => {
      const { comp, service } = await setup();
      service.open({ kind: "vpm", database: "Sales", name: "Rules" });
      expect(assetOf(comp.openedTabs[0]).label).toBe("Rules");

      service.open({ kind: "vpm", database: "HR", name: "Rules" });
      expect(assetOf(comp.openedTabs[0]).label).toBe("Rules (Sales)");
      expect(assetOf(comp.openedTabs[1]).label).toBe("Rules (HR)");
   });

   it("should open no tab when the user may not open the editor", async () => {
      const { comp, service } = await setup();
      vi.spyOn(service, "checkAccess").mockReturnValue(of(false));

      service.open({ kind: "physicalView", database: "Sales", name: "V" });

      expect(comp.openedTabs.length).toBe(0);
   });

   it("should warn on unload while an editor has unsaved changes", async () => {
      const { comp, service } = await setup();
      service.open({ kind: "datasource", path: "Sales/Orders" });
      comp.openedTabs[0].asset.isModified = true;

      const event: any = {};
      expect(comp.beforeunloadHandler(event)).toBeTruthy();
   });
});
