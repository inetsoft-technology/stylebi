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

import { HttpClient } from "@angular/common/http";
import { render, screen } from "@testing-library/angular";
import { BehaviorSubject, of, throwError } from "rxjs";
import { AssetEntry, createAssetEntry } from "../../../../../../shared/data/asset-entry";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { ComposerRecentService } from "../composer-recent.service";
import { ComposerStartPage } from "./composer-start-page.component";

const dashboard = createAssetEntry("1^128^__NULL__^Examples/Sales^host-org");
const worksheet = createAssetEntry("4^2^admin^Orders^host-org");
const folder = createAssetEntry("1^4^__NULL__^Examples^host-org");

async function setup(inputs: Partial<ComposerStartPage> = {}, recent: AssetEntry[] = [],
                     browse = of({ newDatasourceEnabled: true }))
{
   const recentService = {
      recentlyViewedChange: () => new BehaviorSubject(recent),
      removeNonExistItems: vi.fn(),
      addRecentlyViewed: vi.fn()
   };
   const editors = { open: vi.fn() };
   const result = await render(ComposerStartPage, {
      componentProperties: inputs,
      providers: [
         { provide: HttpClient, useValue: { get: vi.fn(() => browse) } },
         { provide: ComposerRecentService, useValue: recentService },
         { provide: DatasourceEditorService, useValue: editors }
      ]
   });

   return { ...result, component: result.fixture.componentInstance, recentService, editors };
}

const button = (name: string) => screen.queryByRole("button", { name: new RegExp(name, "i") });

describe("ComposerStartPage (Bug #85698)", () => {
   it("shows one card per thing the user may create", async () => {
      await setup({ viewsheetPermission: true, worksheetPermission: false,
                    dataSourcesEnabled: true });

      expect(button("New dashboard")).not.toBeNull();
      expect(button("New Worksheet")).toBeNull();
      expect(button("New data source")).not.toBeNull();
   });

   it.each([
      ["without the permission", true, of({ newDatasourceEnabled: false })],
      ["on an error", true, throwError(() => new Error("403"))],
      ["where disabled", false, of({ newDatasourceEnabled: true })]
   ])("shows no data source card %s", async (_case, enabled, browse) => {
      await setup({ dataSourcesEnabled: enabled }, [], browse as any);

      expect(button("New data source")).toBeNull();
   });

   it("opens the data source listing at the root", async () => {
      const { editors } = await setup({ dataSourcesEnabled: true });
      button("New data source").click();

      expect(editors.open).toHaveBeenCalledWith({ kind: "listing", parentPath: "" });
   });

   it("replaces a card description with the administrator's messages", async () => {
      const { component } = await setup({ customMessageModel: {
         viewsheetCreateMessage: "Make one.", viewsheetEditMessage: "Or edit one.",
         worksheetCreateMessage: " " } as any });

      expect(component.dashboardDescription).toBe("Make one. Or edit one.");
      expect(component.worksheetDescription).toContain("Join, filter");
   });

   it("lists openable recent assets with type and folder, at most five", async () => {
      const many = [1, 2, 3, 4, 5, 6].map(i =>
         createAssetEntry("1^128^__NULL__^Board" + i + "^host-org"));
      const { component } = await setup({}, [folder, dashboard, worksheet, ...many]);

      expect(component.recent.length).toBe(5);
      expect(component.recent[0]).toMatchObject({ name: "Sales", folder: "Examples" });
      expect(component.recent[1].folder).toContain("User Worksheet");
      expect(component.recent[2].folder).toBe("/");
   });

   it("opens a recent row and checks for deleted assets once", async () => {
      const { component, recentService } = await setup({}, [dashboard]);
      const opened = vi.fn();
      component.onOpenSheet.subscribe(opened);
      button("Sales").click();

      expect(opened).toHaveBeenCalledWith({ type: "viewsheet", assetId: dashboard.identifier });
      expect(recentService.addRecentlyViewed).toHaveBeenCalledWith(dashboard);
      expect(recentService.removeNonExistItems).toHaveBeenCalledTimes(1);
   });

   it("hides Recent when disabled, and a table style that has no id", async () => {
      const style = createAssetEntry("1^524288^__NULL__^Striped^host-org");
      const { container, component } = await setup({ recentEnabled: false }, [style, dashboard]);

      expect(component.recent.map(row => row.name)).toEqual(["Sales"]);
      expect(container.querySelector(".start-recent")).toBeNull();
   });

   it("hides the Recent section when there is no history", async () => {
      const { container, recentService } = await setup();

      expect(container.querySelector(".start-recent")).toBeNull();
      expect(recentService.removeNonExistItems).not.toHaveBeenCalled();
   });
});
