/*
 * This file is part of StyleBI.
 * Copyright (C) 2027  InetSoft Technology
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
 * Bug #85261: Stop Now is available only while the task is running, and follows the changes the
 * server pushes without a reload.
 */
import { fireEvent, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { ScheduleTaskChange } from "../../../../../../shared/schedule/model/schedule-task-change";
import { server } from "@test-mocks/server";
import { ScheduleChangeService } from "../schedule-change.service";
import {
   lastRenderedFixture,
   makeTask,
   makeTaskList,
   renderScheduleTaskList,
   resetMocks,
} from "./schedule-task-list.test-helpers";

function task(running: boolean) {
   return makeTask({
      name: "A", label: "Task A",
      status: {
         lastRunStatus: running ? "Running" : "Finished", running, nextRunStatus: null,
         lastRunStart: 0, lastRunEnd: 0, nextRunStart: 0, errorMessage: null, cleanMessage: null
      }
   });
}

function activity(running: boolean): ScheduleTaskChange {
   return {name: "A", type: "ACTIVITY", task: task(running)} as ScheduleTaskChange;
}

describe("ScheduleTaskListComponent - Stop Now state (#85261)", () => {
   beforeEach(() => resetMocks());
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => lastRenderedFixture?.destroy());

   async function renderWithTask(running: boolean) {
      let stops = 0;
      server.use(http.get("*/api/portal/schedule/stop", () => {
         stops++;
         return new HttpResponse(null, {status: 200});
      }));
      const {comp, fixture} = await renderScheduleTaskList();
      comp.initTaskList(makeTaskList([task(running)]));
      fixture.detectChanges();
      const changes = fixture.debugElement.injector.get(ScheduleChangeService);
      const button = () => {
         fixture.detectChanges();
         return (fixture.nativeElement as HTMLElement)
            .querySelector<HTMLButtonElement>("td.actiones-container button.stop-icon");
      };

      return {comp, changes, button, stops: () => stops};
   }

   it("is unavailable for an idle task, says why and sends nothing", async () => {
      const {button, stops} = await renderWithTask(false);

      expect(button().getAttribute("aria-disabled")).toBe("true");
      expect(button().classList).toContain("disable-actions-fade");
      expect(button().title).toBe("_#(js:schedule.task.stopNotRunning)");
      // focusable, so that the reason can be reached from the keyboard
      expect(button().disabled).toBe(false);

      fireEvent.click(button());
      await new Promise(resolve => setTimeout(resolve, 50));
      expect(stops()).toBe(0);
   });

   it("stops a running task", async () => {
      const {button, stops} = await renderWithTask(true);

      expect(button().getAttribute("aria-disabled")).toBeNull();
      expect(button().title).toBe("_#(js:Stop Now)");

      fireEvent.click(button());
      await waitFor(() => expect(stops()).toBe(1));
   });

   it("follows a run that starts and ends on the server", async () => {
      const {changes, button} = await renderWithTask(false);

      changes.onChange.emit(activity(true));
      expect(button().getAttribute("aria-disabled")).toBeNull();

      changes.onChange.emit(activity(false));
      expect(button().getAttribute("aria-disabled")).toBe("true");
   });

   it("reloads the list after a reconnect", async () => {
      const {changes, button} = await renderWithTask(false);
      server.use(http.post("*/api/portal/scheduledTasks",
                           () => HttpResponse.json(makeTaskList([task(true)]))));

      changes.onReconnect.emit();

      await waitFor(() => expect(button().getAttribute("aria-disabled")).toBeNull());
   });

   it("keeps a change that arrives while an older list is still loading", async () => {
      const {comp, changes, button} = await renderWithTask(false);
      let respond: () => void;
      const held = new Promise<void>(resolve => respond = resolve);
      server.use(http.post("*/api/portal/scheduledTasks", async () => {
         await held;
         return HttpResponse.json(makeTaskList([task(false)]));
      }));

      comp.loadTasks();
      changes.onChange.emit(activity(true));
      respond();
      await waitFor(() => expect(comp.loading).toBe(false));

      expect(button().getAttribute("aria-disabled")).toBeNull();
   });
});
