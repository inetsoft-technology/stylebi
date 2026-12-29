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
import { of, Subject } from "rxjs";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { RepositoryFolderService } from "../folder/repository-folder.service";
import { RepositoryTreeViewComponent } from "./repository-tree-view.component";

const folder = (path: string, children: any[] = []): any =>
   ({label: path, children, data: {type: RepositoryEntryType.FOLDER, path, defaultOrgAsset: false}});

describe("RepositoryTreeViewComponent and the shown folder (Bug #85721)", () => {
   let component: RepositoryTreeViewComponent;
   let service: RepositoryFolderService;
   let tree: any;
   let treeService: any;

   beforeEach(() => {
      vi.useFakeTimers();
      service = new RepositoryFolderService();
      treeService = {
         entryAction: new Subject(),
         getFolder: vi.fn(() => of(folder("A", [folder("A/B")])))
      };
      tree = {
         tree: {selectAndExpandToNode: vi.fn()},
         deselectAllNodes: vi.fn(),
         scrollSelectedIntoView: vi.fn()
      };
      component = new RepositoryTreeViewComponent(null, null,
         {onRefreshPage: new Subject()} as any, {detectChanges: vi.fn()} as any,
         {getPortalCurrentUser: () => of({name: {name: "u", orgID: "o"}})} as any,
         service, treeService);
      component.repositoryTree = tree;
      component.ngOnInit();
      component.rootNode = folder("/", [folder("A")]);
   });

   afterEach(() => {
      component.ngOnDestroy();
      vi.useRealTimers();
   });

   it("[15a] loads down to the shown folder, highlights it and scrolls to it", () => {
      service.shown.next({path: "A/B", global: false});
      vi.runAllTimers();

      expect(component.selectedNode.data.path).toBe("A/B");
      expect(tree._selectedNode).toBe(component.selectedNode);
      expect(tree.scrollSelectedIntoView).toHaveBeenCalled();
   });

   it("[16a] keeps the folder marked when the parent has no open entry", () => {
      service.shown.next({path: "A", global: false});
      component.selectedEntry = undefined;
      vi.runAllTimers();

      expect(component.selectedNode.data.path).toBe("A");
   });

   it("[15b] adds no node to search results that do not hold the folder", () => {
      component.searchMode = true;
      component.searchRootNode = folder("/");
      service.shown.next({path: "A/B", global: false});
      vi.runAllTimers();

      expect(component.selectedNode).toBeNull();
      expect(treeService.getFolder).not.toHaveBeenCalled();
   });

   it("[10a] puts the listed children into the tree's folder", () => {
      const node = component.rootNode.children[0];
      node.expanded = true;
      service.listed.next({folder: {path: "A", global: false}, children: [folder("A/New")]});

      expect(node.children.map(n => n.data.path)).toEqual(["A/New"]);
   });
});
