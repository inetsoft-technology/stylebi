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
import { NgZone } from "@angular/core";
import { BehaviorSubject, of, Subject } from "rxjs";
import { GuiTool } from "../../common/util/gui-tool";
import { RepositoryFolderService } from "./folder/repository-folder.service";
import {
   createReportTabCurrentRouteStub, createReportTabModel, createReportTabRootNode,
   createReportTabViewsheetClientStub
} from "./report-tab.component.test-helpers";
import { ReportTabComponent } from "./report-tab.component";

describe("ReportTabComponent folder address (Bug #85721)", () => {
   beforeEach(() => {
      vi.spyOn(GuiTool, "isVizShell").mockReturnValue(true);
      vi.spyOn(GuiTool, "isMobileDevice").mockReturnValue(false);
   });

   afterEach(() => vi.restoreAllMocks());

   function create(currentRoute: any, router: any,
                   service: RepositoryFolderService): ReportTabComponent
   {
      return new ReportTabComponent(
         {onNotification: new Subject(), getRootFolder: () => of(createReportTabRootNode())} as any,
         {} as any,
         {data: new BehaviorSubject({reportTabModel: createReportTabModel()})} as any,
         router, {get: () => of({name: {name: "alice"}})} as any, {} as any,
         {appendParameter: (params: any) => params} as any,
         {detectChanges: vi.fn()} as any, {isHistoryBarEnabled: false} as any,
         currentRoute, createReportTabViewsheetClientStub() as any,
         new NgZone({enableLongStackTrace: false}),
         {composerOpen: new BehaviorSubject(false)} as any, {} as any, {} as any,
         {setContextTypeFieldValue: vi.fn()} as any, {onViewerClosed: new Subject()} as any,
         undefined, undefined, service);
   }

   it("[19] replaces the history entry of a folder that is not available, also at the root", () => {
      const service = new RepositoryFolderService();
      const router: any = {
         events: new Subject<unknown>(),
         navigate: vi.fn().mockResolvedValue(true)
      };
      create(createReportTabCurrentRouteStub(), router, service);

      service.openFolder.next(
         {folder: {path: "A", global: false}, focusHeading: false, replaceUrl: true});
      service.openFolder.next(
         {folder: {path: "/", global: false}, focusHeading: false, replaceUrl: true});
      service.openFolder.next({folder: {path: "B", global: false}, focusHeading: false});

      expect(router.navigate.mock.calls.map(([commands, extras]) => [commands[0], extras.replaceUrl]))
         .toEqual([["/portal/tab/report/folder", true], ["/portal/tab/report/folder", true],
            ["/portal/tab/report/folder", undefined]]);
      // the root's address has no path
      expect(router.navigate.mock.calls.map(([, extras]) => extras.queryParams))
         .toEqual([{path: "A"}, {}, {path: "B"}]);
   });

   it("keeps a folder of the Favorites tree to the favorites", () => {
      const service = new RepositoryFolderService();
      const router: any = {
         events: new Subject<unknown>(),
         navigate: vi.fn().mockResolvedValue(true)
      };
      create(createReportTabCurrentRouteStub(), router, service);

      service.openFolder.next(
         {folder: {path: "/", global: false, favorites: true}, focusHeading: false});
      service.openFolder.next(
         {folder: {path: "A", global: false, favorites: true}, focusHeading: false});

      expect(router.navigate.mock.calls.map(([, extras]) => extras.queryParams))
         .toEqual([{favorites: "true"}, {path: "A", favorites: "true"}]);
   });

   it("[15c] tells the tree the folder although its address arrives before the model", () => {
      const currentRoute = createReportTabCurrentRouteStub();
      const service = new RepositoryFolderService();
      const router: any = {
         events: new Subject<unknown>(),
         parseUrl: (url: string) =>
            ({queryParams: {path: new URL(url, "http://x").searchParams.get("path")}})
      };
      const component = create(currentRoute, router, service);

      // the address is known before ngOnInit has read the model
      currentRoute.repositoryUrl$.next("/folder?path=FX%2FLong");
      expect(service.shown.value).toBeNull();

      component.ngOnInit();

      expect(service.shown.value).toEqual({path: "FX/Long", global: false});
   });
});
