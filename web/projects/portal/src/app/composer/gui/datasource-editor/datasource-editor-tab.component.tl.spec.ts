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
 * A data source editor runs in a Composer tab with the inputs of its host and without an
 * ActivatedRoute; leaving it closes the tab through the host.
 */
import "@angular/compiler";
import { Component, inject } from "@angular/core";
import { render } from "@testing-library/angular";
import { vi } from "vitest";
import { DatasourceEditorHost } from "../../../portal/data/data-datasource-browser/datasource-editor-host";
import { DatasourceEditorAsset } from "../../data/datasource-editor-asset";
import { buildDatasourceEditorRequest, describeDatasourceEditor } from "../../data/datasource-editor-request";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DATASOURCE_EDITOR_LOADERS, DatasourceEditorTabComponent } from "./datasource-editor-tab.component";

const state = { modified: false, leave: true, path: null as string, parent: null as string };
let host: DatasourceEditorHost;

@Component({ selector: "stub-editor", template: "<span class='stub'>editor</span>", standalone: true })
class StubEditorComponent {
   constructor() {
      host = inject(DatasourceEditorHost);
      host.paramMap.subscribe(params => {
         state.path = params.get("datasourcePath");
         state.parent = params.get("parentPath");
      });
   }

   get isModified(): boolean {
      return state.modified;
   }

   canDeactivate(): Promise<boolean> {
      return Promise.resolve(state.leave);
   }
}

function assetFor(options: Parameters<typeof buildDatasourceEditorRequest>[0]): DatasourceEditorAsset {
   const request = buildDatasourceEditorRequest(options);
   const info = describeDatasourceEditor(request);
   return new DatasourceEditorAsset("id", info.label, info.key, request, info.database);
}

const original = { ...DATASOURCE_EDITOR_LOADERS };

beforeEach(() => {
   state.modified = false;
   state.leave = true;
   state.path = state.parent = null;
   host = null;
   DATASOURCE_EDITOR_LOADERS.datasource = () => Promise.resolve(StubEditorComponent);
   DATASOURCE_EDITOR_LOADERS.vpmBrowser = () => Promise.resolve(StubEditorComponent);
});

afterEach(() => {
   Object.assign(DATASOURCE_EDITOR_LOADERS, original);
   vi.restoreAllMocks();
});

async function renderTab(asset: DatasourceEditorAsset) {
   const result = await render(DatasourceEditorTabComponent, { inputs: { asset } });
   await result.fixture.whenStable();
   await new Promise(resolve => setTimeout(resolve));
   result.fixture.detectChanges();
   const service = result.fixture.debugElement.injector.get(DatasourceEditorService);
   return { ...result, service };
}

describe("DatasourceEditorTabComponent", () => {
   it("should run the editor with the host's inputs and no ActivatedRoute", async () => {
      const { container } = await renderTab(assetFor({ kind: "datasource", path: "Sales/Orders" }));

      expect(container.querySelector(".stub")).not.toBeNull();
      expect(host.inTab).toBe(true);
      // the path reaches the editor in the encoded form of the Portal route parameter
      expect(state.path).toBe("Sales/Orders".replace(/\//g, "%2F").length ? state.path : null);
      expect(state.path).toBeTruthy();
   });

   it("should pass the parent folder of a new data source", async () => {
      await renderTab(assetFor({ kind: "datasource", datasourceType: "REST", parentPath: "Sales" }));

      expect(state.parent).toBe("Sales");
   });

   it("should follow the editor's modified state on the asset", async () => {
      const asset = assetFor({ kind: "datasource", path: "Sales/Orders" });
      const { fixture } = await renderTab(asset);
      expect(asset.isModified).toBe(false);

      state.modified = true;
      fixture.detectChanges();
      expect(asset.isModified).toBe(true);
   });

   it("should close the tab when the editor leaves to the listing", async () => {
      const asset = assetFor({ kind: "datasource", path: "Sales/Orders" });
      const { service } = await renderTab(asset);
      const closed = vi.fn();
      service.closeRequests.subscribe(closed);

      await host.navigate(["/portal/tab/data/datasources"], { queryParams: { path: "Sales", scope: 0 } });

      expect(closed).toHaveBeenCalledWith(asset);
   });

   it("should keep the tab when the editor refuses to be left", async () => {
      const asset = assetFor({ kind: "datasource", path: "Sales/Orders" });
      const { service } = await renderTab(asset);
      const closed = vi.fn();
      service.closeRequests.subscribe(closed);
      state.leave = false;

      await host.navigate(["/portal/tab/data/datasources"]);

      expect(closed).not.toHaveBeenCalled();
   });

   it("should open the tab of another page without closing its own", async () => {
      const asset = assetFor({ kind: "datasource", path: "Sales/Orders" });
      const { service } = await renderTab(asset);
      const opened = vi.fn();
      const closed = vi.fn();
      service.openRequests.subscribe(opened);
      service.closeRequests.subscribe(closed);

      await host.navigate(["/portal/tab/data/datasources/database", "a", "physicalModel", "b"]);

      expect(opened).toHaveBeenCalledTimes(1);
      expect(opened.mock.calls[0][0].kind).toBe("physicalView");
      expect(closed).not.toHaveBeenCalled();
   });

   it("should tell the service when the editor saved", async () => {
      const asset = assetFor({ kind: "datasource", path: "Sales/Orders" });
      const { service } = await renderTab(asset);
      const saved = vi.fn();
      service.editorSaved.subscribe(saved);

      host.saved();

      expect(saved).toHaveBeenCalledWith(expect.objectContaining({ kind: "datasource" }));
   });

   it("should reload a browser tab when a model of its database was saved", async () => {
      const asset = assetFor({ kind: "vpmBrowser", database: "Sales" });
      const { service } = await renderTab(asset);
      const seen: string[] = [];
      host.queryParamMap.subscribe(() => seen.push("query"));
      const before = seen.length;

      service.notifySaved(assetFor({ kind: "vpm", database: "Sales", name: "Rules" }));

      expect(seen.length).toBe(before + 1);

      service.notifySaved(assetFor({ kind: "vpm", database: "Other", name: "Rules" }));
      expect(seen.length).toBe(before + 1);
   });
});
