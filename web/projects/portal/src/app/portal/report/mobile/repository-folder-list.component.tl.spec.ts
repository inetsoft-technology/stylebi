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
 * The phone Repository list as a person uses it (Bug #85410, Note 3 required test 2):
 *   3.1  a folder row opens on a tap anywhere on it (icon, label, empty part, chevron)
 *   5.1, 5.3, 5.4  the path under the title is collapsed by default, a tap expands it to every
 *                  ancestor from the repository root, a second tap collapses it
 * The service and the user are mocks; no global is changed, so nothing needs restoring.
 */
import { fireEvent, render, screen, waitFor } from "@testing-library/angular";
import { of } from "rxjs";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { CurrentUserService } from "../../../../../../shared/util/current-user.service";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { RepositoryFolderListComponent } from "./repository-folder-list.component";

function folder(path: string, label: string): TreeNodeModel {
   return {label, leaf: false, children: [],
           data: {path, label, type: RepositoryEntryType.FOLDER}};
}

const CHILDREN: {[path: string]: TreeNodeModel[]} = {
   "North": [folder("North/West", "West")],
   "North/West": [folder("North/West/Region", "Region")],
   "North/West/Region": [{label: "Pipeline", leaf: true, data: {
      path: "North/West/Region/Pipeline", type: RepositoryEntryType.VIEWSHEET,
      entry: {identifier: "vs-1", organization: "host_org"}}}]
};

async function renderList() {
   const root: TreeNodeModel = {
      label: "Repository", leaf: false, expanded: true, data: {path: "/"},
      children: [folder("North", "North"), folder("South", "South")]
   };

   return render(RepositoryFolderListComponent, {
      inputs: {rootNode: root},
      providers: [
         {provide: RepositoryTreeService, useValue: {
            getFolder: (path: string) => of({children: CHILDREN[path] ?? []}),
            getCSSIcon: () => "folder-icon"
         }},
         {provide: CurrentUserService, useValue: {
            getPortalCurrentUser: () => of({name: {name: "tl-user", orgID: "host_org"}})
         }}
      ]
   });
}

const title = () => screen.getByRole("heading", {level: 2}).textContent.trim();

describe("RepositoryFolderListComponent (testing library)", () => {
   beforeEach(() => window.localStorage.clear());
   afterEach(() => window.localStorage.clear());

   it("[3.1] a folder row opens on a tap anywhere on it", async () => {
      const {container} = await renderList();
      await waitFor(() => expect(container.querySelectorAll(".folder-row").length).toBe(2));

      // the row itself, the icon, the label and the chevron: each opens the folder
      const spots = [
         (row: Element) => row,
         (row: Element) => row.querySelector(".folder-row-icon"),
         (row: Element) => row.querySelector(".folder-row-label"),
         (row: Element) => row.querySelector(".folder-row-text"),
         (row: Element) => row.querySelector(".folder-row-chevron")
      ];

      for(const spot of spots) {
         const row = container.querySelector(".folder-row");
         expect(row.textContent).toContain("North");
         fireEvent.click(spot(row));
         await waitFor(() => expect(title()).toBe("North"));
         expect(container.querySelectorAll(".folder-row").length).toBe(1);
         fireEvent.click(screen.getByRole("button", {name: /Back/}));
         await waitFor(() => expect(container.querySelectorAll(".folder-row").length).toBe(2));
      }
   });

   it("[5.1, 5.3, 5.4] the path line expands to every ancestor and collapses again", async () => {
      const {container} = await renderList();
      await waitFor(() => expect(container.querySelectorAll(".folder-row").length).toBe(2));
      fireEvent.click(container.querySelector(".folder-row"));
      await waitFor(() => expect(title()).toBe("North"));
      fireEvent.click(container.querySelector(".folder-row"));
      await waitFor(() => expect(title()).toBe("West"));
      fireEvent.click(container.querySelector(".folder-row"));
      await waitFor(() => expect(title()).toBe("Region"));

      const path = container.querySelector(".folder-path");
      expect(path.getAttribute("aria-expanded")).toBe("false");
      expect(path.classList.contains("folder-path-expanded")).toBe(false);

      fireEvent.click(path);
      expect(path.getAttribute("aria-expanded")).toBe("true");
      expect(path.classList.contains("folder-path-expanded")).toBe(true);
      const text = path.textContent.replace(/\s+/g, " ").trim();
      // every ancestor from the repository root, in order
      expect(text.indexOf("Repository")).toBeGreaterThanOrEqual(0);
      expect(text.indexOf("Repository")).toBeLessThan(text.indexOf("North"));
      expect(text.indexOf("North")).toBeLessThan(text.indexOf("West"));
      expect(text).not.toContain("Region");

      fireEvent.click(path);
      expect(path.getAttribute("aria-expanded")).toBe("false");
      expect(path.classList.contains("folder-path-expanded")).toBe(false);
   });

   it("[4.4] the top level shows no back arrow", async () => {
      await renderList();
      expect(screen.queryByRole("button", {name: /Back/})).toBeNull();
   });
});
