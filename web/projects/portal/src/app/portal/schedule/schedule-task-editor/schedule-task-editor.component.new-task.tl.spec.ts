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
 * ScheduleTaskEditorComponent - New Task stores nothing until the first Save (Bug #85245)
 *
 * The real router with the real scheduleSaveGuard, the real editor and Condition pane, MSW for
 * every request. Each test reads the requests the server got: whatever way the editor is left
 * before a Save (the browser tab included, which sends nothing at all), none of them may store a
 * task.
 */

import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { provideRouter } from "@angular/router";
import { RouterTestingHarness } from "@angular/router/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { waitFor } from "@testing-library/angular";
import { delay, http, HttpResponse } from "msw";
import { of } from "rxjs";
import { afterEach, describe, expect, it, vi } from "vitest";

import { server } from "@test-mocks/server";
import { TimeConditionModel, TimeConditionType } from "../../../../../../shared/schedule/model/time-condition-model";
import { ScheduleTaskNamesService } from "../../../../../../shared/schedule/schedule-task-names.service";
import { ScheduleUsersService } from "../../../../../../shared/schedule/schedule-users.service";
import { ComponentTool } from "../../../common/util/component-tool";
import { PortalModelService } from "../../services/portal-model.service";
import { scheduleSaveGuard } from "../schedule-save.guard";
import { PORTAL_MODEL_MOCK } from "./actions/task-action-pane.test-helpers";
import { TaskConditionPane } from "./conditions/task-condition-pane.component";
import { ScheduleTaskEditorComponent } from "./schedule-task-editor.component";
import {
   makeScheduleTaskDialogModel,
   makeTaskConditionPaneModel,
} from "./schedule-task-editor.component.test-helpers";

const EDITOR = "/portal/tab/schedule/tasks/Task1";
const NEW_URL = EDITOR + "?taskDefaultTime=true&path=%2Ffolder&newTask=true";
const LIST = "/portal/tab/schedule/tasks";
const NAME = "admin~;~host-org:Task1";

interface Sent {
   path: string;
   body: any;
}

function dailyCondition(): TimeConditionModel {
   return {
      conditionType: "TimeCondition",
      label: "Daily 01:30",
      type: TimeConditionType.EVERY_DAY,
      hour: 1, minute: 30, second: 0,
      hourEnd: 2, minuteEnd: 30, secondEnd: 0,
      interval: 1,
      weekdayOnly: false,
      daysOfWeek: [],
      monthsOfYear: [],
      date: 0,
      timeZoneOffset: 0,
      timeZone: "Etc/UTC",
      timeZoneLabel: null,
   };
}

function draft() {
   return makeScheduleTaskDialogModel({
      name: NAME,
      label: "Task1",
      // a new task starts with one daily 01:30 condition
      taskConditionPaneModel: makeTaskConditionPaneModel({
         conditions: [dailyCondition()],
         taskDefaultTime: undefined,
      }),
   });
}

function serve(sent: Sent[], createDelay = 0): void {
   const record = async (request: Request) => {
      const path = new URL(request.url).pathname.replace(/^.*\/api\/portal\/schedule\//, "");
      const body = request.method === "POST" ? await request.json() : null;
      sent.push({ path, body });
   };

   server.use(
      http.post("*/api/portal/schedule/new", async ({ request }) => {
         await record(request);
         return HttpResponse.json(draft());
      }),
      http.post("*/api/portal/schedule/create", async ({ request }) => {
         await record(request);
         await delay(createDelay);
         return HttpResponse.json(draft());
      }),
      http.post("*/api/portal/schedule/save", async ({ request }) => {
         await record(request);
         return HttpResponse.json(draft());
      }),
      http.post("*/api/portal/schedule/remove", async ({ request }) => {
         await record(request);
         return HttpResponse.json(null);
      }),
      http.get("*/api/portal/schedule/edit", async ({ request }) => {
         await record(request);
         return HttpResponse.json(draft());
      }),
   );
}

function configure(): void {
   TestBed.configureTestingModule({
      providers: [
         provideHttpClient(),
         provideRouter([
            {
               path: "portal/tab/schedule/tasks/:task",
               component: ScheduleTaskEditorComponent,
               canDeactivate: [scheduleSaveGuard]
            },
            { path: "portal/tab/schedule/tasks", children: [] },
         ]),
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: PortalModelService, useValue: PORTAL_MODEL_MOCK },
         {
            provide: ScheduleUsersService,
            useValue: {
               getEmailUsers: () => of([]), getEmailGroups: () => of([]),
               getOwners: () => of([]), getGroups: () => of([]), getAdminName: () => of("admin"),
               isLoading: false,
            },
         },
         {
            provide: ScheduleTaskNamesService,
            useValue: { loadScheduleTaskNames: vi.fn(), getAllTasks: () => of([]), isLoading: false },
         },
      ],
   });
}

async function open(url: string) {
   window.history.replaceState(null, "", "/app" + url);
   const harness = await RouterTestingHarness.create();
   const comp = await harness.navigateByUrl(url, ScheduleTaskEditorComponent);
   await waitFor(() => expect(comp.model).toBeDefined());
   await settle(harness);
   return { harness, comp };
}

async function settle(harness: RouterTestingHarness): Promise<void> {
   harness.detectChanges();
   await harness.fixture.whenStable();
   harness.detectChanges();
}

// the Condition pane's own save(), the method its Save button calls
async function save(harness: RouterTestingHarness, sent: Sent[]): Promise<void> {
   const pane = harness.fixture.debugElement.query(By.directive(TaskConditionPane));
   const count = sent.length;
   (pane.componentInstance as TaskConditionPane).save(true);
   await waitFor(() => expect(sent.length).toBe(count + 1));
   const comp = harness.fixture.debugElement.query(By.directive(ScheduleTaskEditorComponent));
   await waitFor(() => expect(comp.componentInstance.isSaving).toBe(false));
   await settle(harness);
}

const paths = (sent: Sent[]) => sent.map(s => s.path);

describe("ScheduleTaskEditorComponent (portal) new task", () => {
   afterEach(() => vi.restoreAllMocks());

   it("asks for the new task instead of reading it, in the folder of the address", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { comp } = await open(NEW_URL);

      expect(comp.newTask).toBe(true);
      expect(paths(sent)).toEqual(["new"]);
      expect(sent[0].body.parentPath).toBe("/folder");
   });

   it("stores nothing when the editor is left without a Save", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { harness } = await open(NEW_URL);
      const prompt = vi.spyOn(ComponentTool, "showConfirmDialog");

      // Close, the breadcrumb and a tab switch are all this navigation
      await harness.navigateByUrl(LIST);

      expect(prompt).not.toHaveBeenCalled();
      expect(paths(sent)).toEqual(["new"]);
   });

   it("discards without a request on Cancel", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { harness, comp } = await open(NEW_URL);
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");
      const close = vi.spyOn(comp, "onCloseEditor");

      comp.onCancelTask();
      await waitFor(() => expect(close).toHaveBeenCalled());
      await settle(harness);

      expect(paths(sent)).toEqual(["new"]);
   });

   it("creates the task on the first Save and saves it after that", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { harness } = await open(NEW_URL);

      await save(harness, sent);

      expect(paths(sent)).toEqual(["new", "create"]);
      expect(sent[1].body.parentPath).toBe("/folder");
      expect(sent[1].body.conditionModel).toEqual(sent[0].body.conditionModel);
      expect(sent[1].body.task.taskName).toBe("Task1");

      await save(harness, sent);

      expect(paths(sent)).toEqual(["new", "create", "save"]);
      expect(sent[2].body.oldTaskName).toBe(NAME);
   });

   it("creates the task once when Save is pressed twice", async () => {
      const sent: Sent[] = [];
      serve(sent, 50);
      configure();
      const { comp } = await open(NEW_URL);

      const first = comp.saveTask();
      const second = comp.saveTask();
      await Promise.all([first, second]);

      expect(paths(sent)).toEqual(["new", "create"]);
   });

   it("removes the task on Cancel once it was saved", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { harness, comp } = await open(NEW_URL);
      await save(harness, sent);
      vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");

      comp.onCancelTask();

      await waitFor(() => expect(paths(sent)).toEqual(["new", "create", "remove"]));
      expect(sent[2].body[0].name).toBe(NAME);
   });

   it("keeps creating after a refused first Save", async () => {
      const sent: Sent[] = [];
      serve(sent);
      server.use(http.post("*/api/portal/schedule/create", () => {
         sent.push({ path: "create", body: null });
         return HttpResponse.json({ message: "Duplicate" }, { status: 409 });
      }));
      configure();
      const { harness, comp } = await open(NEW_URL);
      const dialog = vi.spyOn(ComponentTool, "showConfirmDialog").mockResolvedValue("ok");

      comp.saveTask();
      await waitFor(() => expect(dialog).toHaveBeenCalled());
      await waitFor(() => expect(comp.isSaving).toBe(false));
      comp.saveTask();

      await waitFor(() => expect(paths(sent)).toEqual(["new", "create", "create"]));
      await settle(harness);
   });

   it("reads an existing task by name and saves it", async () => {
      const sent: Sent[] = [];
      serve(sent);
      configure();
      const { harness } = await open(EDITOR + "?newTask=false");

      await save(harness, sent);

      expect(paths(sent)).toEqual(["edit", "save"]);
   });
});
