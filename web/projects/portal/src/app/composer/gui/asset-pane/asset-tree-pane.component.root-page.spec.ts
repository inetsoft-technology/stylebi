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
 * Bug #84831 steps 2 and 3: a click on the "Data Worksheet" or "Dashboard" root opens its page (one request, no tree
 * expansion); the chevron never opens a page; the subfolders and the Private roots keep today's
 * behaviour; nothing happens in the classic look or the deployed mode.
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
import { TreeNodeComponent } from "../../../widget/tree/tree-node.component";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { DatasourceEditorService } from "../../services/datasource-editor.service";
import { DatasourcesManagerService } from "../../services/datasources-manager.service";
import { ComposerRecentService } from "../composer-recent.service";
import { AssetTreePane } from "./asset-tree-pane.component";

function folder(scope: number, path: string, type = AssetType.FOLDER): TreeNodeModel {
   return {
      label: path, leaf: false,
      data: { scope, type, path, identifier: scope + "^1^__NULL__^" + path + "^host-org",
         properties: {}, folder: true }
   } as any;
}

function dataSourceRoot(): TreeNodeModel {
   return {
      label: "Data Source", leaf: false,
      data: { scope: AssetConstants.QUERY_SCOPE, type: AssetType.DATA_SOURCE_FOLDER, path: "/",
         identifier: "x/", properties: {}, folder: true }
   } as any;
}

describe("AssetTreePane - Data Worksheet and Dashboard roots", () => {
   let fixture: ComponentFixture<AssetTreePane>;
   let comp: AssetTreePane;
   let manager: DatasourcesManagerService;
   let editors: DatasourceEditorService;
   let show: ReturnType<typeof vi.spyOn>;
   let open: ReturnType<typeof vi.spyOn>;
   let openRootPage: ReturnType<typeof vi.fn>;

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
      openRootPage = vi.fn();
      comp.onOpenRootPage.subscribe(openRootPage);
      document.body.classList.add("viz-shell");
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.nativeElement.remove();
      vi.restoreAllMocks();
   });

   it("should open the page once when the root is selected, and not expand the tree", () => {
      const root = folder(AssetConstants.GLOBAL_SCOPE, "/");
      const expand = vi.fn();
      (comp as any).assetTree = { expandNode: expand, selectNodes: vi.fn() };

      comp.onNodesSelected([root]);

      expect(openRootPage).toHaveBeenCalledTimes(1);
      expect(openRootPage).toHaveBeenCalledWith("worksheet");
      expect(expand).not.toHaveBeenCalled();
      expect(root.expanded).toBeFalsy();
   });

   it("should open the page for the root while a worksheet is focused", () => {
      comp.focusedSheet = { type: "worksheet" } as any;
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
      expect(openRootPage).toHaveBeenCalledWith("worksheet");
   });

   it("should leave a subfolder and the Private root alone", () => {
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "Examples")]);
      comp.onNodesSelected([folder(AssetConstants.USER_SCOPE, "/")]);
      expect(openRootPage).not.toHaveBeenCalled();
   });

   describe("the Library root (step 4, A6, A10)", () => {
      const library = (path: string, type: AssetType) =>
         folder(AssetConstants.COMPONENT_SCOPE, path, type);

      it("A10 should open the Library page once when the root is selected, and not expand the tree", () => {
         const root = library("/", AssetType.LIBRARY_FOLDER);
         const expand = vi.fn();
         (comp as any).assetTree = { expandNode: expand, selectNodes: vi.fn() };
         comp.onNodesSelected([root]);
         expect(openRootPage.mock.calls).toEqual([["library"]]);
         expect(expand).not.toHaveBeenCalled();
         expect(root.expanded).toBeFalsy();
         expect(show).not.toHaveBeenCalled();
      });

      it("A10 should leave the Table Styles row, the Scripts row, a style folder, a style and a script alone", () => {
         comp.onNodesSelected([library("/Table Style", AssetType.TABLE_STYLE_FOLDER)]);
         comp.onNodesSelected([library("/Script Function", AssetType.SCRIPT_FOLDER)]);
         comp.onNodesSelected([library("Table Style/Blue", AssetType.TABLE_STYLE_FOLDER)]);
         comp.onNodesSelected([library("Table Style/Blue/s1", AssetType.TABLE_STYLE)]);
         comp.onNodesSelected([library("Script Function/f1", AssetType.SCRIPT)]);
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("A10 should not take a Library folder of another scope for the root", () => {
         comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/", AssetType.LIBRARY_FOLDER)]);
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("A8 should open the page while a worksheet is focused", () => {
         comp.focusedSheet = { type: "worksheet" } as any;
         comp.onNodesSelected([library("/", AssetType.LIBRARY_FOLDER)]);
         expect(openRootPage).toHaveBeenCalledWith("library");
      });

      it("I1, I2 should do nothing in the classic look and in the deployed mode", () => {
         const root = library("/", AssetType.LIBRARY_FOLDER);
         document.body.classList.remove("viz-shell");
         comp.onNodesSelected([root]);
         document.body.classList.add("viz-shell");
         comp.deployed = true;
         comp.onNodesSelected([root]);
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("A6 should not select the node for a chevron click, so no Library page opens", () => {
         const toggle = document.createElement("i");
         const tree = { selectNode: vi.fn() };
         const treeNode: any = Object.create(TreeNodeComponent.prototype);
         treeNode.toggleElement = { nativeElement: toggle };
         treeNode.tree = tree;
         treeNode.node = { leaf: false };
         treeNode.nodeSelectable = true;
         treeNode.selectOnClick = false;
         treeNode.mousedownSelectNode(<any> { target: toggle, button: 0 });
         expect(tree.selectNode).not.toHaveBeenCalled();
         expect(openRootPage).not.toHaveBeenCalled();
      });
   });

   describe("the Dashboard root (step 3, A6-A8)", () => {
      it("should open the Dashboards page once when the root is selected, and not expand the tree", () => {
         const root = folder(AssetConstants.GLOBAL_SCOPE, "/", AssetType.REPOSITORY_FOLDER);
         const expand = vi.fn();
         (comp as any).assetTree = { expandNode: expand, selectNodes: vi.fn() };
         comp.onNodesSelected([root]);
         expect(openRootPage).toHaveBeenCalledTimes(1);
         expect(openRootPage).toHaveBeenCalledWith("dashboard");
         expect(expand).not.toHaveBeenCalled();
         expect(root.expanded).toBeFalsy();
         expect(show).not.toHaveBeenCalled();
      });

      it("should leave a dashboard folder, the Private Dashboard root and a dashboard alone", () => {
         comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "Examples", AssetType.REPOSITORY_FOLDER)]);
         comp.onNodesSelected([folder(AssetConstants.USER_SCOPE, "/", AssetType.REPOSITORY_FOLDER)]);
         comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "db1", AssetType.VIEWSHEET)]);
         comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
         // only the Data Worksheet root of these opened a page
         expect(openRootPage.mock.calls).toEqual([["worksheet"]]);
      });

      it("should open the page while a worksheet is focused", () => {
         comp.focusedSheet = { type: "worksheet" } as any;
         comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/", AssetType.REPOSITORY_FOLDER)]);
         expect(openRootPage).toHaveBeenCalledWith("dashboard");
      });

      it("should do nothing in the classic look and in the deployed mode", () => {
         const root = folder(AssetConstants.GLOBAL_SCOPE, "/", AssetType.REPOSITORY_FOLDER);
         document.body.classList.remove("viz-shell");
         comp.onNodesSelected([root]);
         document.body.classList.add("viz-shell");
         comp.deployed = true;
         comp.onNodesSelected([root]);
         expect(openRootPage).not.toHaveBeenCalled();
      });
   });

   it("should do nothing in the classic look and in the deployed mode", () => {
      document.body.classList.remove("viz-shell");
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
      document.body.classList.add("viz-shell");
      comp.deployed = true;
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
      expect(openRootPage).not.toHaveBeenCalled();
   });

   it("should not act on an Enter whose target is not a tree row (the fallback covers no root)", () => {
      vi.useFakeTimers();
      (comp as any).selectedNodes = [folder(AssetConstants.GLOBAL_SCOPE, "/")];
      (comp as any).onTreeKeydown(<any> { key: "Enter", target: document.body });
      vi.runAllTimers();
      vi.useRealTimers();
      expect(openRootPage).not.toHaveBeenCalled();
   });

   describe("the chevron", () => {
      /** A tree node with the toggle element as the target of the event: the tree ignores it. */
      function chevronClick(): { selectNode: ReturnType<typeof vi.fn> } {
         const toggle = document.createElement("i");
         const tree = { selectNode: vi.fn() };
         const treeNode: any = Object.create(TreeNodeComponent.prototype);
         treeNode.toggleElement = { nativeElement: toggle };
         treeNode.tree = tree;
         treeNode.node = { leaf: false };
         treeNode.nodeSelectable = true;
         treeNode.selectOnClick = false;
         treeNode.mousedownSelectNode(<any> { target: toggle, button: 0 });
         return tree;
      }

      it("should not select the node, so no page opens, for the Data Worksheet root", () => {
         const tree = chevronClick();
         expect(tree.selectNode).not.toHaveBeenCalled();
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("should not select the node, so nothing is shown, for the Data Source root", () => {
         chevronClick();
         expect(show).not.toHaveBeenCalled();
         expect(openRootPage).not.toHaveBeenCalled();
      });

      it("should still show the Data Source root for a click on its row", () => {
         comp.onNodesSelected([dataSourceRoot()]);
         expect(show).toHaveBeenCalledWith({ path: "" });
         expect(openRootPage).not.toHaveBeenCalled();
      });
   });

   it("should leave the Data Source behaviour as it is", () => {
      comp.onNodesSelected([dataSourceRoot()]);
      expect(open).not.toHaveBeenCalled();
   });

   describe("the tree's own open-asset test is unchanged (G12)", () => {
      /** The tree's substring test over the parent node's path: pinned as it is today. */
      function openTab(parentPath: string, id = "1^2^__NULL__^" + parentPath + "/ws^host-org") {
         (<any> comp).opendTabs = [{ asset: { id } }];
         (<any> comp).assetTree = {
            root: {},
            findAssetTreeNodeParentFromIdentifier: () => ({ data: { path: parentPath } })
         };
      }

      const entry = (path: string) => ({ scope: 1, type: AssetType.FOLDER, path, folder: true,
         identifier: "1^1^__NULL__^" + path + "^host-org", properties: {} }) as any;

      it("should still refuse a folder whose path is a substring of the open item's folder", () => {
         openTab("Examples2");
         // the over-refusal of the tree (Examples2 contains Examples): kept as it was
         expect((<any> comp).isAssetOpened(entry("Examples"))).toBe(true);
         expect((<any> comp).containsOpenedLibraryAssets(entry("Examples")).length).toBe(1);
      });

      it("should not refuse an unrelated folder", () => {
         openTab("Other");
         expect((<any> comp).isAssetOpened(entry("Examples"))).toBe(false);
      });

      it("should hand the same tests to the shared service for the tree's own operations", () => {
         openTab("Examples2");
         const ctx = (<any> comp).operationsContext;
         expect(ctx.isOpened(entry("Examples"))).toBe(true);
         expect(ctx.openedTabs(entry("Examples")).length).toBe(1);
      });
   });
});
