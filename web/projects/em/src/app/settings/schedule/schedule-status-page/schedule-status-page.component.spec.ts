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
import { HttpClient } from "@angular/common/http";
import { MatDialog } from "@angular/material/dialog";
import { MatSnackBar } from "@angular/material/snack-bar";
import { of, throwError } from "rxjs";
import { describe, expect, it, vi } from "vitest";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { PageHeaderService } from "../../../page-header/page-header.service";
import { ScheduleStatusModel } from "../model/schedule-status-model";
import { ScheduleStatusPageComponent } from "./schedule-status-page.component";

// Bug #82627, the scheduler thread and heap dumps show the reason when there is no dump
describe("ScheduleStatusPageComponent (em) scheduler dumps", () => {
   function create(postResult = of(null)) {
      const http = { post: vi.fn(() => postResult) };
      const downloadService = { download: vi.fn() };
      const snackBar = { open: vi.fn() };
      const dialog = { open: vi.fn(() => ({ afterClosed: () => of(true) })) };
      const component = new ScheduleStatusPageComponent(
         http as unknown as HttpClient,
         downloadService as unknown as DownloadService,
         {} as PageHeaderService,
         snackBar as unknown as MatSnackBar,
         dialog as unknown as MatDialog);
      component.model = {
         clusterStatusTable: [{ server: "172.25.0.4" }]
      } as unknown as ScheduleStatusModel;
      return { component, http, downloadService, snackBar };
   }

   it("checks the thread dump response so that an error is shown", () => {
      const { component, downloadService } = create();
      component.changeSelection("172.25.0.4");

      component.getThreadDump();

      expect(downloadService.download).toHaveBeenCalledWith(
         "../em/monitoring/scheduler/get-thread-dump?checkForResponse=true&clusterNode=172.25.0.4");
   });

   it("checks the thread dump response without a selected node", () => {
      const { component, downloadService } = create();

      component.getThreadDump();

      expect(downloadService.download).toHaveBeenCalledWith(
         "../em/monitoring/scheduler/get-thread-dump?checkForResponse=true");
   });

   it("shows the server message when the heap dump request fails", () => {
      const error = { status: 404, error: { message: "No scheduler is running on the selected node" } };
      const { component, http, snackBar } = create(throwError(() => error));
      component.changeSelection("172.25.0.4");

      component.getHeapDump();

      expect(http.post).toHaveBeenCalledWith(
         "../api/em/monitoring/scheduler/get-heap-dump", { clusterNode: "172.25.0.4" });
      expect(snackBar.open).toHaveBeenCalledWith(
         "No scheduler is running on the selected node", expect.anything(), expect.anything());
   });

   it("shows nothing when the heap dump is queued", () => {
      const { component, http, snackBar } = create();

      component.getHeapDump();

      expect(http.post).toHaveBeenCalledTimes(1);
      expect(snackBar.open).not.toHaveBeenCalled();
   });
});
