/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
 * RepositoryTreeViewComponent, the phone folder-list gate and the guards for a missing tree
 * (Bug #85410, criteria 9.x, N3, review findings 6).
 */
import { of, Subject } from "rxjs";
import { RepositoryTreeViewComponent } from "./repository-tree-view.component";

describe("RepositoryTreeViewComponent folder mode", () => {
   const refresh$ = new Subject<any>();
   let component: RepositoryTreeViewComponent;

   function create(isMobile: boolean): RepositoryTreeViewComponent {
      const c = new RepositoryTreeViewComponent(null, null, {onRefreshPage: refresh$} as any, null,
         {getPortalCurrentUser: () => of({name: {name: "u", orgID: "o"}})} as any);
      c.isMobile = isMobile;
      return c;
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      document.documentElement.classList.remove("custom-theme");
      component?.ngOnDestroy();
   });

   it("[9.1-9.3] folderMode is true only on a phone, in the modern look, without a custom theme", () => {
      component = create(true);
      expect(component.folderMode).toBe(false); // Classic

      document.body.classList.add("viz-shell");
      expect(component.folderMode).toBe(true);

      document.documentElement.classList.add("custom-theme");
      expect(component.folderMode).toBe(false); // custom theme

      document.documentElement.classList.remove("custom-theme");
      component.isMobile = false;
      expect(component.folderMode).toBe(false); // desktop
   });

   it("[N3] onRefreshPage, refreshTree and selectedEntry do not throw without a tree", () => {
      component = create(true);
      component.rootNode = {label: "Repository", children: [], data: {path: "/"}};
      const entry: any = {type: 0x40, path: "A/B", owner: null, entry: {identifier: "i", organization: "o"}};

      expect(() => refresh$.next({id: "1^128^__NULL__^A/B"})).not.toThrow();
      expect(() => component.refreshTree()).not.toThrow();
      expect(() => component.selectedEntry = entry).not.toThrow();
      expect(() => component.selectedEntry = null).not.toThrow();
   });
});
