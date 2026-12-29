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

function node(type: AssetType, path: string, properties: any = {}): TreeNodeModel {
   return {
      label: path, leaf: true,
      data: { scope: AssetConstants.QUERY_SCOPE, type, path, identifier: "x" + path, properties,
         folder: type === AssetType.DATA_SOURCE_FOLDER }
   } as any;
}

describe("AssetTreePane - Data Source root", () => {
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

   it("should list the data sources in the modern look without a worksheet, and not in the classic look", () => {
      comp.focusedSheet = { type: "viewsheet" } as any;
      expect(comp.showDataSources).toBe(true);

      document.body.classList.remove("viz-shell");
      expect(comp.showDataSources).toBe(false);

      comp.focusedSheet = { type: "worksheet" } as any;
      expect(comp.showDataSources).toBe(true);
   });

   it("should not list them in the deployed embed mode", () => {
      comp.deployed = true;
      comp.focusedSheet = null;

      expect(comp.showDataSources).toBe(false);
   });

   it("should show the root at the manager's root folder when it is selected", () => {
      comp.onNodesSelected([node(AssetType.DATA_SOURCE_FOLDER, "/")]);

      expect(show).toHaveBeenCalledWith({ path: "" });
   });

   it("should show a folder, and a source at its parent folder with the row selected", () => {
      comp.focusedSheet = { type: "viewsheet" } as any;
      comp.onNodesSelected([node(AssetType.DATA_SOURCE_FOLDER, "Examples/Sub")]);
      expect(show).toHaveBeenCalledWith({ path: "Examples/Sub" });

      comp.onNodesSelected([node(AssetType.DATA_SOURCE, "Examples/Sub/Sales")]);
      expect(show).toHaveBeenCalledWith({ path: "Examples/Sub", select: "Examples/Sub/Sales" });
      expect(open).not.toHaveBeenCalled();
   });

   it("should not leave a focused worksheet when a folder or source is clicked", () => {
      comp.focusedSheet = { type: "worksheet" } as any;
      comp.onNodesSelected([node(AssetType.DATA_SOURCE_FOLDER, "Examples")]);
      comp.onNodesSelected([node(AssetType.DATA_SOURCE, "Sales")]);

      expect(show).not.toHaveBeenCalled();
   });

   it("should do nothing in the classic look", () => {
      document.body.classList.remove("viz-shell");
      comp.onNodesSelected([node(AssetType.DATA_SOURCE_FOLDER, "/")]);
      comp.onNodesSelected([node(AssetType.DATA_SOURCE, "Sales")]);

      expect(show).not.toHaveBeenCalled();
      expect(comp.selectedNodes.length).toBe(1);
   });

   it("should ignore other tree nodes and a multi selection", () => {
      comp.onNodesSelected([node(AssetType.WORKSHEET, "ws")]);
      comp.onNodesSelected([node(AssetType.DATA_SOURCE, "a"), node(AssetType.DATA_SOURCE, "b")]);

      expect(show).not.toHaveBeenCalled();
   });

   it("should open the editor tab of a source on a double click, by its type", () => {
      comp.openNodeSheet(node(AssetType.DATA_SOURCE, "Sales", { "datasource.type": "jdbc" }));
      expect(open).toHaveBeenCalledWith({ kind: "database", path: "Sales", parentPath: "" });

      comp.openNodeSheet(node(AssetType.DATA_SOURCE, "Examples/Rest", { "datasource.type": "rest" }));
      expect(open).toHaveBeenCalledWith({ kind: "datasource", path: "Examples/Rest", parentPath: "Examples" });
   });

   it("should open the editor on Enter for a source and show a folder on Enter", async () => {
      comp.focusedSheet = { type: "viewsheet" } as any;
      comp.selectedNodes = [node(AssetType.DATA_SOURCE, "Sales", { "datasource.type": "jdbc" })];
      const target = document.createElement("div");
      fixture.nativeElement.appendChild(target);

      target.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      comp.onNodesSelected(comp.selectedNodes);

      expect(open).toHaveBeenCalledTimes(1);
      expect(show).not.toHaveBeenCalled();

      // Enter on an already selected folder (no new selection event) still shows it
      comp.selectedNodes = [node(AssetType.DATA_SOURCE_FOLDER, "Examples")];
      target.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
      await new Promise(resolve => setTimeout(resolve));

      expect(show).toHaveBeenCalledWith({ path: "Examples" });
   });

   it("should cancel the drag of a data source with no worksheet focused, and allow it with one", () => {
      comp.focusedSheet = { type: "viewsheet" } as any;
      comp.selectedNodes = [node(AssetType.DATA_SOURCE, "Sales")];
      const first = new Event("dragstart", { bubbles: true, cancelable: true });
      fixture.nativeElement.dispatchEvent(first);
      expect(first.defaultPrevented).toBe(true);

      comp.focusedSheet = { type: "worksheet" } as any;
      const second = new Event("dragstart", { bubbles: true, cancelable: true });
      fixture.nativeElement.dispatchEvent(second);
      expect(second.defaultPrevented).toBe(false);
   });

   it("should still let other nodes drag with no worksheet focused", () => {
      comp.focusedSheet = { type: "viewsheet" } as any;
      comp.selectedNodes = [node(AssetType.VIEWSHEET, "dash")];
      const event = new Event("dragstart", { bubbles: true, cancelable: true });
      fixture.nativeElement.dispatchEvent(event);

      expect(event.defaultPrevented).toBe(false);
   });

   describe("data model rows (#84706)", () => {
      const model = (name: string = "Order Model") =>
         node(AssetType.LOGIC_MODEL, "Examples/Orders/" + name,
            { prefix: "Examples/Orders", source: name });
      const entry = { kind: "logicalModel", name: "Order Model", database: "Examples/Orders",
         physicalView: "Order View", editable: true };
      let openModel: ReturnType<typeof vi.spyOn>;
      let list: ReturnType<typeof vi.spyOn>;

      beforeEach(() => {
         openModel = vi.spyOn(editors, "openModel").mockImplementation(() => {});
         list = vi.spyOn(TestBed.inject(DatasourceModelsService), "list")
            .mockReturnValue(of([{ ...entry, kind: "physicalView", name: "Order Model" } as any,
               entry as any]));
      });

      it("should show a clicked model in the shared Info tab", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         comp.onNodeClicked(model());

         expect(open).toHaveBeenCalledWith({ kind: "assetInfo", assetType: "logicalModel",
            path: "Examples/Orders/Order Model", database: "Examples/Orders", name: "Order Model" });
         expect(openModel).not.toHaveBeenCalled();
         expect(show).not.toHaveBeenCalled();
      });

      it("should show a clicked database table in the shared Info tab (#85719)", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         const table = node(AssetType.PHYSICAL_TABLE, "Examples/Orders/TABLE/SA/CONTACTS",
            { prefix: "Examples/Orders" });
         comp.onNodeClicked(table);

         expect(open).toHaveBeenCalledWith({ kind: "assetInfo", assetType: "physicalTable",
            path: "Examples/Orders/TABLE/SA/CONTACTS", database: "Examples/Orders",
            name: "CONTACTS", entry: table.data });
      });

      it("should open nothing on the mouse down that starts a drag, only on the click", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         comp.onNodesSelected([model()]);

         expect(open).not.toHaveBeenCalled();
         expect(show).not.toHaveBeenCalled();
      });

      it("should not navigate the manager while a worksheet is focused", () => {
         comp.focusedSheet = { type: "worksheet" } as any;
         comp.onNodesSelected([model()]);
         comp.onNodeClicked(model());

         expect(open).not.toHaveBeenCalled();
      });

      it("should open the model's editor tab on a double click, with its physical view", () => {
         const closeInfo = vi.spyOn(editors, "closeInfoFor");
         comp.openNodeSheet(model());

         expect(list).toHaveBeenCalledWith("Examples/Orders", false);
         expect(openModel).toHaveBeenCalledWith(entry);
         expect(closeInfo).toHaveBeenCalledWith("Examples/Orders/Order Model");
      });

      it("should not open a model the user cannot edit, or one that is gone", () => {
         const closeInfo = vi.spyOn(editors, "closeInfoFor");
         list.mockReturnValue(of([{ ...entry, editable: false } as any]));
         comp.openNodeSheet(model());
         list.mockReturnValue(of([]));
         comp.openNodeSheet(model());

         expect(openModel).not.toHaveBeenCalled();
         // a model that cannot be opened leaves the Info tab alone
         expect(closeInfo).not.toHaveBeenCalled();
      });

      it("should do nothing in the classic look", () => {
         document.body.classList.remove("viz-shell");
         (comp as any).assetTree = { selectNodes: vi.fn() };
         comp.onNodesSelected([model()]);
         comp.onNodeClicked(model());
         comp.openNodeSheet(model());

         expect(show).not.toHaveBeenCalled();
         expect(open).not.toHaveBeenCalled();
         expect(list).not.toHaveBeenCalled();
      });

      it("should leave an extended model alone", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         const extended = node(AssetType.EXTENDED_LOGIC_MODEL, "x/y/z", { prefix: "x", source: "z" });
         comp.onNodesSelected([extended]);
         comp.onNodeClicked(extended);

         expect(show).not.toHaveBeenCalled();
         expect(open).not.toHaveBeenCalled();
      });
   });

   describe("worksheet leaves (#84708)", () => {
      const sheet = () => node(AssetType.WORKSHEET, "Examples/Sales", {});
      let sheetOpened: ReturnType<typeof vi.fn>;
      let closeInfo: ReturnType<typeof vi.spyOn>;

      beforeEach(() => {
         sheetOpened = vi.fn();
         comp.onOpenSheet.subscribe(sheetOpened);
         (comp as any).assetTree = { selectNodes: vi.fn() };
         closeInfo = vi.spyOn(editors, "closeInfoFor");
      });

      it("should show a clicked worksheet in the shared Info tab, not open it", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         comp.onNodesSelected([sheet()]);
         expect(open).not.toHaveBeenCalled();

         comp.onNodeClicked(sheet());

         expect(open).toHaveBeenCalledWith({ kind: "assetInfo", assetType: "worksheet",
            path: "Examples/Sales", scope: AssetConstants.QUERY_SCOPE, name: "Sales" });
         expect(sheetOpened).not.toHaveBeenCalled();
      });

      it("should keep a single click quiet while a worksheet is focused", () => {
         comp.focusedSheet = { type: "worksheet" } as any;
         comp.onNodesSelected([sheet()]);
         comp.onNodeClicked(sheet());

         expect(open).not.toHaveBeenCalled();
      });

      it("should open the worksheet on a double click, replacing its Info tab", () => {
         comp.openNodeSheet(sheet());

         expect(closeInfo).toHaveBeenCalledWith("Examples/Sales");
         expect(sheetOpened).toHaveBeenCalledTimes(1);
         expect(open).not.toHaveBeenCalled();
      });

      it("should open the worksheet on Enter instead of showing its info", async () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         comp.selectedNodes = [sheet()];
         const target = document.createElement("div");
         fixture.nativeElement.appendChild(target);

         target.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));
         comp.onNodesSelected(comp.selectedNodes);

         expect(sheetOpened).toHaveBeenCalledTimes(1);
         expect(open).not.toHaveBeenCalled();
      });

      it("should not show info for a click on a folder or a viewsheet", () => {
         comp.focusedSheet = { type: "viewsheet" } as any;
         comp.onNodeClicked(node(AssetType.DATA_SOURCE_FOLDER, "Examples"));
         comp.onNodeClicked(node(AssetType.VIEWSHEET, "dash"));

         expect(open).not.toHaveBeenCalled();
      });

      it("should do nothing special in the classic look", () => {
         document.body.classList.remove("viz-shell");
         comp.onNodesSelected([sheet()]);
         comp.onNodeClicked(sheet());
         comp.openNodeSheet(sheet());

         expect(open).not.toHaveBeenCalled();
         expect(closeInfo).not.toHaveBeenCalled();
         expect(sheetOpened).toHaveBeenCalledTimes(1);
      });
   });

   it("should reload the data sources when the manager changes something", () => {
      const reload = vi.fn();
      (comp as any).assetTree = { addDeleteDataSources: reload };

      manager.notifyChanged();

      expect(reload).toHaveBeenCalledWith(true);
   });

   it("should highlight the folder the manager shows without opening it", () => {
      const folder = node(AssetType.DATA_SOURCE_FOLDER, "Examples");
      const root: any = { ...node(AssetType.DATA_SOURCE_FOLDER, "/"), children: [folder] };
      (comp as any).assetTree = { dataSourcesTree: root, selectedNodes: [] };

      manager.reportFolder("Examples");

      expect((comp as any).assetTree.selectedNodes).toEqual([folder]);
      expect(show).not.toHaveBeenCalled();
   });
});
