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
 * RepositoryFolderListComponent, the phone Repository list (Bug #85410), folder-at-a-time state.
 * Expected values: the issue's Note 3 (item ids in the test names).
 *   4.x  open a folder, back, the top level has no back arrow and shows Repository
 *   8.1  the last folder is restored; 8.2 the dashboard's folder wins
 *   7.x  a dashboard's folder is revealed and its row highlighted
 *   6.x  search and Favorites are flat lists with the folder path as a second line
 */
import { readFileSync } from "fs";
import { join } from "path";
import { TestBed } from "@angular/core/testing";
import { of } from "rxjs";
import { convertToKey } from "../../../../../../em/src/app/settings/security/users/identity-id";
import { RepositoryEntry } from "../../../../../../shared/data/repository-entry";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { CurrentUserService } from "../../../../../../shared/util/current-user.service";
import { LocalStorage } from "../../../common/util/local-storage.util";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { FOLDER_STORAGE_KEY, RepositoryFolderListComponent } from "./repository-folder-list.component";
import { RepositoryFolderState } from "./repository-folder-state";

const USER = {name: "admin", orgID: "host_org"};
const KEY = FOLDER_STORAGE_KEY + "-" + convertToKey(USER);

function folder(path: string, label: string): TreeNodeModel {
   return {label, leaf: false, children: [],
           data: {path, label, type: RepositoryEntryType.FOLDER}};
}

function dashboard(path: string, label: string, favorite = false): TreeNodeModel {
   return {label, leaf: true,
           data: {path, label, type: RepositoryEntryType.VIEWSHEET, favoritesUser: favorite,
                  entry: {identifier: "1^128^__NULL__^" + path, organization: "host_org"}}};
}

// what the server returns for each folder path
const FOLDERS: {[path: string]: () => TreeNodeModel[]} = {
   "F1": () => [folder("F1/F2", "F2"), dashboard("F1/D1", "D1")],
   "F1/F2": () => [folder("F1/F2/F3", "F3"), dashboard("F1/F2/Pipeline", "Pipeline")],
   "F1/F2/F3": () => [dashboard("F1/F2/F3/Deep", "Deep")]
};

function createRoot(): TreeNodeModel {
   return {label: "Repository", expanded: true, leaf: false, data: {path: "/"},
           children: [folder("F1", "F1"), dashboard("Top", "Top")]};
}

function entryOf(node: TreeNodeModel): RepositoryEntry {
   return node.data as RepositoryEntry;
}

describe("RepositoryFolderState", () => {
   it("[4.x] opens folders, climbs back and is at the top with an empty stack", () => {
      const root = createRoot();
      const state = new RepositoryFolderState(root);
      expect(state.atTop).toBe(true);
      expect(state.canGoBack).toBe(false);
      expect(state.current).toBe(root);
      expect(state.back()).toBe(false);

      const f1 = root.children[0];
      const f2 = folder("F1/F2", "F2");
      state.open(f1);
      state.open(f2);
      expect(state.current).toBe(f2);
      expect(state.ancestors).toEqual([root, f1]);
      expect(state.back()).toBe(true);
      expect(state.current).toBe(f1);
      expect(state.back()).toBe(true);
      expect(state.atTop).toBe(true);
   });
});

describe("RepositoryFolderListComponent folder state", () => {
   let service: {getFolder: ReturnType<typeof vi.fn>, getCSSIcon: ReturnType<typeof vi.fn>};
   let component: RepositoryFolderListComponent;
   let fixture: any;

   async function settle(): Promise<void> {
      for(let i = 0; i < 4; i++) {
         await new Promise(resolve => setTimeout(resolve));
         fixture.detectChanges();
      }
   }

   function create(root: TreeNodeModel = createRoot()): void {
      fixture = TestBed.createComponent(RepositoryFolderListComponent);
      component = fixture.componentInstance;
      fixture.componentRef.setInput("rootNode", root);
      fixture.detectChanges();
   }

   const labels = () => component.rows.map(r => r.label);

   beforeEach(() => {
      window.localStorage.clear();
      service = {
         getFolder: vi.fn((path: string) => of({children: FOLDERS[path]?.() ?? []})),
         getCSSIcon: vi.fn(() => "folder-icon")
      };

      TestBed.configureTestingModule({
         providers: [
            {provide: RepositoryTreeService, useValue: service},
            {provide: CurrentUserService, useValue: {
               getPortalCurrentUser: () => of({name: USER})
            }}
         ]
      });
   });

   afterEach(() => window.localStorage.clear());

   it("[4.7] starts at the top level: title Repository, no back arrow, top-level rows only", async () => {
      create();
      await settle();
      expect(component.title).toContain("Repository");
      expect(component.canGoBack).toBe(false);
      expect(fixture.nativeElement.querySelector(".folder-back")).toBeNull();
      expect(labels()).toEqual(["F1", "Top"]);
   });

   it("[4.1, 4.2, 4.5] opens a folder (its children only), then back climbs one level", async () => {
      create();
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      expect(component.title).toBe("F1");
      expect(labels()).toEqual(["F2", "D1"]);
      expect(fixture.nativeElement.querySelector(".folder-back")).not.toBeNull();

      component.tapRow(component.rows[0]);
      await settle();
      expect(component.title).toBe("F2");
      expect(component.pathText).toContain("F1");

      fixture.nativeElement.querySelector(".folder-back").click();
      await settle();
      expect(component.title).toBe("F1");
      fixture.nativeElement.querySelector(".folder-back").click();
      await settle();
      expect(component.canGoBack).toBe(false);
      expect(labels()).toEqual(["F1", "Top"]);
   });

   it("[5.3] the path is every ancestor from the repository root, not the current folder", async () => {
      create();
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      expect(component.title).toBe("F3");
      expect(component.pathText).toBe("_#(js:Repository) > F1 > F2");
   });

   it("[8.1] the last folder is stored and restored when the list is created again", async () => {
      create();
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      component.tapRow(component.rows[0]);
      await settle();
      expect(JSON.parse(window.localStorage.getItem(LocalStorage.prefix + KEY)).path).toBe("F1/F2");

      fixture.destroy();
      create();
      await settle();
      expect(component.title).toBe("F2");
      expect(labels()).toEqual(["F3", "Pipeline"]);
      expect(component.canGoBack).toBe(true);
   });

   it("[8.1] a stored folder that is gone falls back to the nearest folder that exists", async () => {
      LocalStorage.setItem(KEY, JSON.stringify({path: "F1/Gone/Deeper", host: false}));
      create();
      await settle();
      expect(component.title).toBe("F1");
   });

   it("[7.1, 7.3, 7.4] reveals the folder of an opened dashboard and highlights its row", async () => {
      const root = createRoot();
      create(root);
      await settle();
      const entry = dashboard("F1/F2/Pipeline", "Pipeline").data as RepositoryEntry;
      fixture.componentRef.setInput("selectedEntry", entry);
      await settle();
      expect(component.title).toBe("F2");
      expect(component.pathText).toBe("_#(js:Repository) > F1");
      const selected = component.rows.filter(r => r.selected);
      expect(selected.map(r => r.label)).toEqual(["Pipeline"]);
      expect(fixture.nativeElement.querySelector("[aria-current=true]")).not.toBeNull();

      // the dashboard closes (the route has no entry): the row stays highlighted
      fixture.componentRef.setInput("selectedEntry", null);
      await settle();
      expect(component.title).toBe("F2");
      expect(component.rows.filter(r => r.selected).length).toBe(1);
   });

   it("[7.2, 8.2] a dashboard opened from a link wins over the stored folder, also when it arrives before the data", async () => {
      LocalStorage.setItem(KEY, JSON.stringify({path: "F1", host: false}));
      fixture = TestBed.createComponent(RepositoryFolderListComponent);
      component = fixture.componentInstance;
      const entry = dashboard("F1/F2/F3/Deep", "Deep").data as RepositoryEntry;
      fixture.componentRef.setInput("selectedEntry", entry);
      fixture.detectChanges();
      await settle();
      expect(component.state).toBeNull();

      fixture.componentRef.setInput("rootNode", createRoot());
      await settle();
      expect(component.title).toBe("F3");
      expect(component.rows.find(r => r.selected)?.label).toBe("Deep");
   });

   it("[6.1, 6.3] search results are one flat list with the folder path as a second line", async () => {
      const results: TreeNodeModel = {
         label: "Repository", leaf: false, expanded: true, data: {path: "/"},
         children: [{
            ...folder("F1", "F1"),
            children: [{
               ...folder("F1/F2", "F2"),
               children: [dashboard("F1/F2/Pipeline", "Pipeline")]
            }]
         }, dashboard("Pipeline", "Pipeline")]
      };
      create();
      fixture.componentRef.setInput("flatRoot", results);
      fixture.componentRef.setInput("flatKind", "search");
      await settle();
      const rows = component.rows;
      expect(rows.map(r => r.folder)).toEqual([false, false]);
      expect(rows.map(r => r.subtitle)).toEqual(["F1 > F2", "_#(js:Repository)"]);
      expect(fixture.nativeElement.querySelector(".folder-title-bar")).toBeNull();
   });

   it("[6.2, N4] Favorites lists every favorite entry, folders too; a favorite folder opens in browse mode", async () => {
      const favorites: TreeNodeModel = {
         label: "Repository", leaf: false, expanded: true, data: {path: "/"},
         children: [{...folder("F1", "F1"), children: []}]
      };
      // the Favorites tree holds only the favorites and the folders above them
      service.getFolder.mockImplementation((path: string) => of({children: path === "F1" ? [
         {...folder("F1/F2", "F2"), data: {...folder("F1/F2", "F2").data, favoritesUser: true}},
         dashboard("F1/D1", "D1", true)
      ] : []}));

      try {
         create();
         await settle();
         const exited = vi.fn();
         component.flatExited.subscribe(exited);
         fixture.componentRef.setInput("flatRoot", favorites);
         fixture.componentRef.setInput("flatKind", "favorites");
         await settle();
         expect(component.rows.map(r => r.label)).toEqual(["F2", "D1"]);
         expect(component.rows.map(r => r.subtitle)).toEqual(["F1", "F1"]);

         component.tapRow(component.rows[0]);
         fixture.componentRef.setInput("flatKind", null);
         await settle();
         expect(exited).toHaveBeenCalled();
         expect(component.title).toBe("F2");
      }
      finally {
         service.getFolder.mockImplementation((path: string) => of({children: FOLDERS[path]?.() ?? []}));
      }
   });

   it("[3.2, 3.3] a folder row is one button whose chevron is decoration; a dashboard row has none", async () => {
      create();
      await settle();
      const rows = fixture.nativeElement.querySelectorAll(".folder-row");
      expect(rows.length).toBe(2);
      expect(rows[0].querySelectorAll("button, [role=button], .tree-node-toggle").length).toBe(0);
      expect(rows[0].querySelector(".folder-row-chevron").getAttribute("aria-hidden")).toBe("true");
      expect(rows[1].querySelector(".folder-row-chevron")).toBeNull();
   });

   it("[review 1] after opening a folder focus is on the title; after Back it returns to the row left", async () => {
      create();
      document.body.appendChild(fixture.nativeElement);
      await settle();

      try {
         const first = fixture.nativeElement.querySelectorAll(".folder-row")[0] as HTMLElement;
         first.focus();
         first.click();
         await settle();
         expect(component.title).toBe("F1");
         expect(document.activeElement).toBe(fixture.nativeElement.querySelector(".folder-title"));
         expect(fixture.nativeElement.querySelector(".folder-title").getAttribute("tabindex")).toBe("-1");

         (fixture.nativeElement.querySelector(".folder-back") as HTMLElement).click();
         await settle();
         expect(component.canGoBack).toBe(false);
         expect(document.activeElement).toBe(fixture.nativeElement.querySelectorAll(".folder-row")[0]);
      }
      finally {
         fixture.nativeElement.remove();
      }
   });

   it("[review 1] focus is not taken on first render, by a reveal or by search results", async () => {
      create();
      document.body.appendChild(fixture.nativeElement);
      const outside = document.createElement("button");
      document.body.appendChild(outside);
      outside.focus();

      try {
         await settle();
         expect(document.activeElement).toBe(outside);
         fixture.componentRef.setInput("selectedEntry",
            dashboard("F1/F2/Pipeline", "Pipeline").data as RepositoryEntry);
         await settle();
         expect(component.title).toBe("F2");
         expect(document.activeElement).toBe(outside);
      }
      finally {
         fixture.nativeElement.remove();
         outside.remove();
      }
   });

   it("[review 2] the rows are built once per state, not on every change-detection pass", async () => {
      create();
      await settle();
      const rows = component.rows;
      const calls = service.getCSSIcon.mock.calls.length;
      fixture.detectChanges();
      fixture.detectChanges();
      expect(component.rows).toBe(rows);
      expect(service.getCSSIcon.mock.calls.length).toBe(calls);

      component.tapRow(component.rows[0]);
      await settle();
      expect(component.rows).not.toBe(rows);
   });

   it("[3.x] tapping a dashboard emits it to open", async () => {
      create();
      await settle();
      const opened = vi.fn();
      component.entryOpened.subscribe(opened);
      component.tapRow(component.rows[1]);
      expect(opened).toHaveBeenCalledWith(entryOf(component.rows[1].node));
      expect(component.rows[1].selected).toBe(true);
   });
});

describe("RepositoryFolderListComponent stylesheet (rework 1)", () => {
   const scss = readFileSync(join(__dirname, "repository-folder-list.component.scss"), "utf-8");

   it("[C-5] the focus ring is !important, so the AI-assistant bundle's button:focus-visible reset cannot hide it", () => {
      expect(scss).toMatch(/&:focus-visible\s*\{[^}]*outline:\s*2px solid var\(--inet-text-color\) !important/);
   });

   it("[7.3] no rule gives a selected row a transparent fill; the global selected class paints it", () => {
      expect(scss).toMatch(/\.folder-row:not\(\.bg-portal-node-selected\)\s*\{\s*background-color:\s*transparent/);
      expect(scss).not.toMatch(/button\s*\{[^}]*background(-color)?:\s*transparent/);
   });

   it("[C-6] the accent bar is mixed toward the text colour, not the plain primary", () => {
      expect(scss).toMatch(/background:\s*color-mix\(in srgb, var\(--inet-primary-color\) 70%, var\(--inet-text-color\)\)/);
   });
});
