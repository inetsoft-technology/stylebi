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
 * Bug #84831 step 2: a click on the "Data Worksheet" root opens its page (one request, no tree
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

describe("AssetTreePane - Data Worksheet root", () => {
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

   it("should leave a subfolder, the Private roots and the Dashboard root alone", () => {
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "Examples")]);
      comp.onNodesSelected([folder(AssetConstants.USER_SCOPE, "/")]);
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/", AssetType.REPOSITORY_FOLDER)]);
      expect(openRootPage).not.toHaveBeenCalled();
   });

   it("should do nothing in the classic look and in the deployed mode", () => {
      document.body.classList.remove("viz-shell");
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
      document.body.classList.add("viz-shell");
      comp.deployed = true;
      comp.onNodesSelected([folder(AssetConstants.GLOBAL_SCOPE, "/")]);
      expect(openRootPage).not.toHaveBeenCalled();
   });

   it("should handle a root that was selected while Enter is pressed (the tree's Enter-click)", () => {
      vi.useFakeTimers();
      (comp as any).selectedNodes = [folder(AssetConstants.GLOBAL_SCOPE, "/")];
      (comp as any).onTreeKeydown(<any> { key: "Enter", target: document.body });
      vi.runAllTimers();
      vi.useRealTimers();
      expect(openRootPage).toHaveBeenCalledWith("worksheet");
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
});
