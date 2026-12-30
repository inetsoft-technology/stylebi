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
import { Location } from "@angular/common";
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { ActivatedRoute, convertToParamMap, Router } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { BehaviorSubject, of, Subject, throwError } from "rxjs";
import { RepositoryEntryType } from "../../../../../../shared/data/repository-entry-type.enum";
import { ComponentTool } from "../../../common/util/component-tool";
import { RepositoryClientService } from "../../../common/repository-client/repository-client.service";
import { GuiTool } from "../../../common/util/gui-tool";
import { FixedDropdownService } from "../../../widget/fixed-dropdown/fixed-dropdown.service";
import { RepositoryTreeAction } from "../../../widget/repository-tree/repository-tree-action.enum";
import { RepositoryTreeService } from "../../../widget/repository-tree/repository-tree.service";
import { ModelService } from "../../../widget/services/model.service";
import { HideNavService } from "../../services/hide-nav.service";
import { FolderContentsComponent } from "./folder-contents.component";
import { RepositoryFolderService } from "./repository-folder.service";

const ALL = [RepositoryTreeAction.RENAME, RepositoryTreeAction.DELETE, RepositoryTreeAction.NEW_FOLDER];
const folderNode = (path: string, label: string, op = ALL, children: any[] = []) => ({
   label, children, leaf: false,
   data: {type: RepositoryEntryType.FOLDER, path, op, defaultOrgAsset: false}
});
const dashboard = (path: string, label: string) => ({
   label, leaf: true,
   data: {
      type: RepositoryEntryType.VIEWSHEET, path, op: [], defaultOrgAsset: false, auditReport: true,
      entry: {identifier: path, modifiedUsername: "amy", modifiedDate: 1000, createdDate: 0}
   }
});

describe("FolderContentsComponent (Bug #85721)", () => {
   let fixture: ComponentFixture<FolderContentsComponent>;
   let listings: {[path: string]: any};
   let treeService: any;
   let router: any;
   let service: RepositoryFolderService;
   let opened: any[];
   let menu: any;

   function create(path: string, model: any = {dateFormat: "YYYY-MM-DD"},
                   focusHeading = false,
                   favorites = false): HTMLElement
   {
      TestBed.configureTestingModule({
         imports: [FolderContentsComponent],
         providers: [
            RepositoryFolderService,
            {provide: RepositoryTreeService, useValue: treeService},
            {provide: ModelService, useValue: {}},
            {provide: NgbModal, useValue: {}},
            {provide: Router, useValue: router},
            {provide: ActivatedRoute, useValue: {
               parent: {data: new BehaviorSubject({reportTabModel: model})},
               queryParamMap: new BehaviorSubject(convertToParamMap(
                  {path, ...(favorites ? {favorites: "true"} : {})}))
            }},
            {provide: FixedDropdownService, useValue: {open: () => ({
               componentInstance: menu, dropdownInstance: {onOpen: new Subject<void>()},
               afterClosed: new Subject<void>(), close: vi.fn()
            })}},
            {provide: HideNavService, useValue: {appendParameter: (p: any) => p}},
            {provide: Location, useValue: {prepareExternalUrl: (url: string) => url}}
         ],
         schemas: [NO_ERRORS_SCHEMA]
      });
      TestBed.overrideComponent(FolderContentsComponent, {set: {providers: [
         {provide: RepositoryClientService, useValue: {
            connect: vi.fn(), disconnect: vi.fn(), repositoryChanged: new Subject()
         }}
      ]}});
      service = TestBed.inject(RepositoryFolderService);
      service.focusHeading = focusHeading;
      opened = [];
      service.openFolder.subscribe(request => opened.push(request));
      fixture = TestBed.createComponent(FolderContentsComponent);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   const text = (root: HTMLElement, selector: string) =>
      Array.from(root.querySelectorAll(selector)).map(e => e.textContent.trim());

   beforeEach(() => {
      menu = {onClose: new Subject<void>(), focusFirst: vi.fn()};
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(true);
      vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(false);
      // no permitted action: no operations, and no favorites for an audit entry
      const auditFolder = folderNode("A/Sub", "Sub", []);
      (auditFolder.data as any).auditReport = true;
      listings = {
         "/": folderNode("/", "Repository", ALL, [folderNode("A", "Alias A")]),
         "A": folderNode("A", "Alias A", ALL,
            [auditFolder, dashboard("A/Dash", "Dash")])
      };
      router = {
         navigate: vi.fn().mockResolvedValue(true),
         createUrlTree: (commands: any[]) => commands[0],
         serializeUrl: (url: string) => url
      };
      treeService = {
         getFolder: vi.fn((path: string) => listings[path] instanceof Error ?
            throwError(() => listings[path]) : of(listings[path])),
         getCSSIcon: () => "folder-icon",
         getContentSource: () => "content",
         notify: vi.fn(),
         entryAction: new Subject()
      };
   });

   afterEach(() => {
      vi.useRealTimers();
      vi.restoreAllMocks();
      fixture?.nativeElement.remove();
   });

   it("[1a, 2c, 4b, 8c, 18d] lists the children under the folder's name", () => {
      const root = create("A");

      expect(text(root, "h1")).toEqual(["Alias A"]);
      expect(text(root, "tbody .col-name a")).toEqual(["Sub", "Dash"]);
      expect(text(root, "tbody tr:first-child .col-modified")).toEqual([""]);
      expect(text(root, "tbody tr:first-child .col-modified-by")).toEqual([""]);
      expect(text(root, "tbody tr:last-child .col-modified-by")).toEqual(["amy"]);
      // a row with no permitted action has its cell and no button
      expect(root.querySelector("tbody tr:first-child .col-menu button")).toBeNull();
      expect(root.querySelector("[data-part='new-folder']")).not.toBeNull();
      expect(root.querySelector("th[aria-sort]")).toBeNull();
   });

   it("lists the root's contents at the address without a path", () => {
      const root = create(null);

      expect(router.navigate).not.toHaveBeenCalled();
      expect(treeService.getFolder.mock.calls.map(([path]) => path)).toEqual(["/"]);
      expect(text(root, "h1")).toEqual(["Repository"]);
      expect(root.querySelector(".crumb")).toBeNull();
      expect(text(root, "tbody .col-name a")).toEqual(["Alias A"]);
      expect(root.querySelector("[data-part='new-folder']")).not.toBeNull();
   });

   it("lists only the favorites in Favorites, and says when there are none", () => {
      listings["/"] = folderNode("/", "Favorites", ALL, []);
      const root = create(null, undefined, false, true);

      // the fifth argument asks the server for the favorites only
      expect(treeService.getFolder.mock.calls[0][4]).toBe(true);
      expect(text(root, "h1")).toEqual(["Favorites"]);
      expect(text(root, ".folder-state p")).toEqual(["_#(This folder is empty)"]);
      // a new folder would not be in the list
      expect(root.querySelector("[data-part='new-folder']")).toBeNull();
      expect(root.querySelector("[data-part='empty-new']")).toBeNull();
   });

   it("[8a, 9b] gives a folder row the tree's folder menu", () => {
      listings["A"].children[0] = folderNode("A/Sub", "Sub");
      const root = create("A");

      root.querySelector<HTMLElement>("tbody .col-menu button").click();
      const ids = menu.actions.flatMap((group: any) => group.actions.map((a: any) => a.id()));

      expect(ids).toEqual(["rename-entry", "remove-entry", "new-folder", "edit-folder",
         "add-favorites"].map(id => "repository-tree " + id));
   });

   it("in Favorites, offers a folder row what the Favorites tree offers and stays filtered", () => {
      const favorite = folderNode("A", "Alias A");
      (favorite.data as any).favoritesUser = true;
      listings["/"] = folderNode("/", "Favorites", ALL, [favorite]);
      const root = create(null, undefined, false, true);

      root.querySelector<HTMLElement>("tbody .col-menu button").click();
      const ids = menu.actions.flatMap((group: any) => group.actions.map((a: any) => a.id()));

      expect(ids).not.toContain("repository-tree new-folder");
      expect(ids).not.toContain("repository-tree rename-entry");
      expect(ids).not.toContain("repository-tree remove-entry");

      root.querySelector<HTMLElement>("tbody .col-name a").click();
      expect(opened[0].folder).toEqual({path: "A", global: false, favorites: true});
   });

   it("[22b] moves focus to the next row's name when the focused row is gone", () => {
      const root = create("A");
      document.body.appendChild(root);
      root.querySelectorAll<HTMLElement>("tbody .col-name a")[0].focus();
      vi.useFakeTimers();
      listings["A"] = folderNode("A", "Alias A", ALL, [dashboard("A/Dash", "Dash")]);

      treeService.entryAction.next({type: "remove", entry: {path: "A/Sub"}});
      vi.advanceTimersByTime(300);

      expect(document.activeElement.textContent.trim()).toBe("Dash");
   });

   it("[5a, 5b] opens a folder row and a dashboard row", () => {
      const root = create("A");
      const entries: any[] = [];
      service.openEntry.subscribe(entry => entries.push(entry));
      const links = root.querySelectorAll<HTMLElement>("tbody .col-name a");

      links[0].click();
      links[1].click();

      expect(opened).toEqual([{folder: {path: "A/Sub", global: false}, focusHeading: true}]);
      expect(entries.map(e => e.path)).toEqual(["A/Dash"]);
   });

   it("[7a, 22c] sorts from a header, names the order and announces it", () => {
      const root = create("A");
      const header = root.querySelector<HTMLElement>("th button");

      header.click();
      header.click();
      fixture.detectChanges();

      expect(root.querySelector("th[aria-sort]").getAttribute("aria-sort")).toBe("descending");
      expect(text(root, "[role='status']")[0]).toContain("Descending");
   });

   it("[18b] shows the empty state with New Folder", () => {
      listings["A"] = folderNode("A", "Alias A", ALL, []);
      const root = create("A");

      expect(root.textContent).toContain("This folder is empty");
      expect(root.querySelector("[data-part='empty-new']")).not.toBeNull();
   });

   it("[18c, 18d] shows the failed state with Retry and no New Folder, and Retry loads", () => {
      const listing = listings["A"];
      listings["A"] = new Error("500");
      const root = create("A");

      expect(root.querySelector("[role='alert']")).not.toBeNull();
      expect(root.querySelector("[data-part='new-folder']")).toBeNull();

      listings["A"] = listing;
      root.querySelector<HTMLElement>("[data-part='retry']").click();
      fixture.detectChanges();

      expect(text(root, "tbody .col-name a")).toEqual(["Sub", "Dash"]);
   });

   it("[19] leaves a folder its parent no longer lists, with a warning", () => {
      create("A/Gone");

      expect(treeService.notify).toHaveBeenCalledWith(expect.objectContaining({type: "warning"}));
      expect(opened).toEqual(
         [{folder: {path: "A", global: false}, focusHeading: false, replaceUrl: true}]);
   });

   it("[22b] leaves focus outside the list when a folder opened from it is removed", () => {
      vi.useFakeTimers();
      const root = create("A", undefined, true);
      document.body.appendChild(root);
      vi.advanceTimersByTime(1);
      const search = document.body.appendChild(document.createElement("input"));
      search.focus();

      listings["/"] = folderNode("/", "Repository", ALL, []);
      treeService.entryAction.next({type: "remove", entry: {path: "A"}});
      vi.advanceTimersByTime(300);

      expect(opened).toEqual(
         [{folder: {path: "/", global: false}, focusHeading: false, replaceUrl: true}]);
      expect(document.activeElement).toBe(search);
      search.remove();
   });

   it("[22b] gives the parent's heading focus when the removed folder held it", () => {
      vi.useFakeTimers();
      const root = create("A", undefined, true);
      document.body.appendChild(root);
      vi.advanceTimersByTime(1);

      listings["/"] = folderNode("/", "Repository", ALL, []);
      treeService.entryAction.next({type: "remove", entry: {path: "A"}});
      vi.advanceTimersByTime(300);

      expect(opened).toEqual(
         [{folder: {path: "/", global: false}, focusHeading: true, replaceUrl: true}]);
   });

   it("[22b] keeps the row's menu button when \"Option\" renames the folder", () => {
      listings["A"].children[0] = folderNode("A/Sub", "Sub");
      (listings["A"].children[0].data as any).name = "Sub";
      let commit: () => void;
      vi.spyOn(ComponentTool, "showDialog").mockImplementation(((modal, type, onCommit) => {
         commit = onCommit as () => void;
         return {nameControl: {value: "Renamed"}};
      }) as any);
      const root = create("A");
      document.body.appendChild(root);
      const button = () => root.querySelector<HTMLElement>("tbody tr:first-child .col-menu button");

      button().click();
      menu.actions.flatMap((group: any) => group.actions)
         .find((a: any) => a.id() === "repository-tree edit-folder").action(null);
      vi.useFakeTimers();
      listings["A"] = folderNode("A", "Alias A", ALL,
         [folderNode("A/Renamed", "Renamed"), dashboard("A/Dash", "Dash")]);
      commit();
      vi.advanceTimersByTime(300);

      expect(document.activeElement.getAttribute("aria-label")).toContain("Renamed");
   });

   it("[26b] goes to the Repository root outside the modern desktop tree view", () => {
      create("A", {showRepositoryAsList: true});

      expect(router.navigate).toHaveBeenCalledWith(["/portal/tab/report"], {replaceUrl: true});
      expect(treeService.getFolder).not.toHaveBeenCalled();
   });
});
