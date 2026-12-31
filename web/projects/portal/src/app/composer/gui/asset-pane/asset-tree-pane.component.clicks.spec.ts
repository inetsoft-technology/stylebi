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
 * The Data Source root of the Composer sidebar in the modern look: always listed, a click shows
 * a folder or source in the manager (no worksheet focused), Enter opens a source's editor, a
 * source is not draggable without a worksheet. The classic look is unchanged.
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { provideHttpClient } from "@angular/common/http";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { of } from "rxjs";
import { AssetType } from "../../../../../../shared/data/asset-type";
import { AssetConstants } from "../../../common/data/asset-constants";
import { DomService } from "../../../widget/dom-service/dom.service";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { DragService } from "../../../widget/services/drag.service";
import { ModelService } from "../../../widget/services/model.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourceModelsService } from "../../services/datasource-models.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { ComposerRecentService } from "../composer-recent.service";
import { AssetTreePane } from "./asset-tree-pane.component";

function node(type: AssetType, path: string, scope: number = AssetConstants.GLOBAL_SCOPE,
              properties: any = {}): TreeNodeModel {
   return {
      label: path, leaf: true,
      data: { scope, type, path, identifier: scope + "^" + type + "^" + path, properties }
   } as any;
}

// Bug #85963
describe("AssetTreePane - single click shows, double-click edits", () => {
   let fixture: ComponentFixture<AssetTreePane>;
   let comp: AssetTreePane;
   let manager: DatasourcesManagerService;
   let editors: DatasourceEditorService;
   let show: ReturnType<typeof vi.spyOn>;
   let open: ReturnType<typeof vi.spyOn>;

   beforeEach(() => {
      TestBed.configureTestingModule({
         providers: [
            provideHttpClient(), provideHttpClientTesting(),
            { provide: NgbModal, useValue: { open: vi.fn() } },
            { provide: FixedDropdownService, useValue: { open: vi.fn() } },
            { provide: DragService, useValue: { getDragData: vi.fn().mockReturnValue({}) } },
            { provide: DomService, useValue: {} },
            { provide: ModelService, useValue: { getModel: vi.fn().mockReturnValue(of([])) } },
            { provide: ComposerRecentService, useValue: {
               addRecentlyViewed: vi.fn(), removeRecentlyViewed: vi.fn(), removeNonExistItems: vi.fn(),
               recentlyViewedChange: vi.fn().mockReturnValue(of([])) } }
         ]
      });
      TestBed.overrideComponent(AssetTreePane, { set: { imports: [], schemas: [NO_ERRORS_SCHEMA] } });
      fixture = TestBed.createComponent(AssetTreePane);
      comp = fixture.componentInstance;
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      manager = TestBed.inject(DatasourcesManagerService);
      editors = TestBed.inject(DatasourceEditorService);
      show = vi.spyOn(manager, "show");
      open = vi.spyOn(editors, "open").mockImplementation(() => {});
      document.body.classList.add("viz-shell");
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.nativeElement.remove();
      vi.restoreAllMocks();
   });

   let folder: ReturnType<typeof vi.spyOn>;
   let rootPage: ReturnType<typeof vi.spyOn>;
   let close: ReturnType<typeof vi.spyOn>;

   beforeEach(() => {
      folder = vi.spyOn(manager, "showRootFolder");
      rootPage = vi.spyOn(comp.onOpenRootPage, "emit");
      close = vi.spyOn(editors, "closeInfoFor");
      comp.focusedSheet = { type: "viewsheet" } as any;
   });

   it("should show a worksheet or dashboard folder on its root page", () => {
      comp.onNodeClicked(node(AssetType.FOLDER, "Sample Queries"));
      expect(folder).toHaveBeenLastCalledWith("worksheet", "Sample Queries");
      expect(rootPage).toHaveBeenLastCalledWith("worksheet");

      comp.onNodeClicked(node(AssetType.REPOSITORY_FOLDER, "Examples"));
      expect(folder).toHaveBeenLastCalledWith("dashboard", "Examples");
      expect(rootPage).toHaveBeenLastCalledWith("dashboard");
   });

   it("should show the Private folders on their root pages", () => {
      comp.onNodeClicked(node(AssetType.FOLDER, "/", AssetConstants.USER_SCOPE));
      expect(folder).toHaveBeenLastCalledWith("worksheet", "User Worksheet");

      comp.onNodeClicked(node(AssetType.REPOSITORY_FOLDER, "/", AssetConstants.USER_SCOPE));
      expect(folder).toHaveBeenLastCalledWith("dashboard", "User Viewsheet");
   });

   it("should return a root page to its top when the root row is selected", () => {
      comp.onNodesSelected([node(AssetType.FOLDER, "/")]);
      expect(folder).toHaveBeenLastCalledWith("worksheet", "");
      expect(rootPage).toHaveBeenLastCalledWith("worksheet");

      comp.onNodesSelected([node(AssetType.REPOSITORY_FOLDER, "/")]);
      expect(folder).toHaveBeenLastCalledWith("dashboard", "");
      expect(rootPage).toHaveBeenLastCalledWith("dashboard");

      const section = vi.spyOn(manager, "showLibrarySection");
      const library = node(AssetType.LIBRARY_FOLDER, "/", AssetConstants.COMPONENT_SCOPE);
      comp.onNodesSelected([library]);
      expect(section).toHaveBeenLastCalledWith("");
      expect(rootPage).toHaveBeenLastCalledWith("library");
   });

   it("should show a clicked dashboard in the Info tab and not open it", () => {
      const sheet = vi.spyOn(comp.onOpenSheet, "emit");
      comp.onNodeClicked(node(AssetType.VIEWSHEET, "Examples/Census"));

      expect(open).toHaveBeenCalledWith({ kind: "assetInfo", assetType: "dashboard",
         path: "Examples/Census", scope: AssetConstants.GLOBAL_SCOPE, name: "Census" });
      expect(sheet).not.toHaveBeenCalled();
   });

   it("should close only that dashboard's Info tab when it opens for editing", () => {
      comp.assetTree = { selectNodes: vi.fn() } as any;
      comp.openNodeSheet(node(AssetType.VIEWSHEET, "Examples/Projection"));

      expect(close).toHaveBeenCalledWith("dashboard:" + AssetConstants.GLOBAL_SCOPE +
         ":Examples/Projection");
   });

   it("should show nothing for a folder or dashboard with a worksheet in front", () => {
      comp.focusedSheet = { type: "worksheet" } as any;
      comp.onNodeClicked(node(AssetType.REPOSITORY_FOLDER, "Examples"));
      comp.onNodeClicked(node(AssetType.VIEWSHEET, "Examples/Census"));

      expect(folder).not.toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
   });

   it("should open nothing on the selection alone, which a drag also makes", () => {
      comp.onNodesSelected([node(AssetType.REPOSITORY_FOLDER, "Examples")]);
      comp.onNodesSelected([node(AssetType.VIEWSHEET, "Examples/Census")]);

      expect(folder).not.toHaveBeenCalled();
      expect(open).not.toHaveBeenCalled();
   });

   function doubleClickSource(openTabs: any[]): any {
      const source = node(AssetType.DATA_SOURCE, "Sales", AssetConstants.QUERY_SCOPE);
      const tab = { type: "datasources" };
      comp.opendTabs = openTabs;
      comp.onNodesSelected([source]);
      comp.opendTabs = openTabs.length ? openTabs : [tab as any];
      comp.onNodesSelected([source]);
      comp.openNodeSheet(source);
      return comp.opendTabs[0];
   }

   it("should close the Data Sources tab that a double-click itself opened", () => {
      const closed = vi.spyOn(comp.onTabClose, "emit");
      const tab = doubleClickSource([]);

      expect(closed).toHaveBeenCalledWith(tab);
      expect(open).toHaveBeenCalledWith(expect.objectContaining({ path: "Sales" }));
   });

   it("should keep a Data Sources tab that was open before", () => {
      const closed = vi.spyOn(comp.onTabClose, "emit");
      doubleClickSource([{ type: "datasources" }]);

      expect(closed).not.toHaveBeenCalled();
   });
});
