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
 * ScheduleTaskEditorComponent - keyboard semantics of the tab list and the name label (#84938).
 */

import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { RouterTestingHarness } from "@angular/router/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { fireEvent, waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { of } from "rxjs";
import { afterEach, describe, expect, it, vi } from "vitest";

import { server } from "@test-mocks/server";
import { ScheduleTaskDialogModel } from "../../../../../../shared/schedule/model/schedule-task-dialog-model";
import { ScheduleTaskNamesService } from "../../../../../../shared/schedule/schedule-task-names.service";
import { ScheduleUsersService } from "../../../../../../shared/schedule/schedule-users.service";
import { PortalModelService } from "../../services/portal-model.service";
import { PORTAL_MODEL_MOCK } from "./actions/task-action-pane.test-helpers";
import { ScheduleTaskEditorComponent } from "./schedule-task-editor.component";
import {
   makeScheduleTaskDialogModel,
   makeTaskActionPaneModel,
   makeTaskConditionPaneModel,
} from "./schedule-task-editor.component.test-helpers";

const URL = "/portal/tab/schedule/tasks/T";

async function openEditor(internalTask = false) {
   const model: ScheduleTaskDialogModel = makeScheduleTaskDialogModel({
      name: "admin~;~host-org:T",
      label: "T",
      internalTask,
      taskConditionPaneModel: makeTaskConditionPaneModel({conditions: [], taskDefaultTime: undefined}),
      taskActionPaneModel: makeTaskActionPaneModel({actions: []}),
   });
   server.use(http.get("*/api/portal/schedule/edit", () => HttpResponse.json(model)));
   window.history.replaceState(null, "", "/app" + URL);

   TestBed.configureTestingModule({
      providers: [
         provideHttpClient(),
         provideRouter([{path: "portal/tab/schedule/tasks/:task", component: ScheduleTaskEditorComponent}]),
         {provide: NgbModal, useValue: {open: vi.fn()}},
         {provide: PortalModelService, useValue: PORTAL_MODEL_MOCK},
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
            useValue: {loadScheduleTaskNames: vi.fn(), getAllTasks: () => of([]), isLoading: false},
         },
      ],
   });

   const harness = await RouterTestingHarness.create();
   const comp = await harness.navigateByUrl(URL, ScheduleTaskEditorComponent);
   await waitFor(() => expect(comp.model).toBeDefined());
   harness.detectChanges();
   await harness.fixture.whenStable();
   harness.detectChanges();
   const root: HTMLElement = harness.fixture.nativeElement;
   const tab = (name: string) => root.querySelector<HTMLElement>(`[role=tab][data-tab="${name}"]`);
   return {comp, harness, root, tab};
}

describe("ScheduleTaskEditorComponent - keyboard (#84938)", () => {
   afterEach(() => vi.restoreAllMocks());

   it("labels the task name input", async () => {
      const {root} = await openEditor();
      expect(root.querySelector("label[for=taskName]")).toBeTruthy();
      expect(root.querySelector("#taskName")).toBeTruthy();
   });

   it("exposes one tab stop with aria-selected on the active tab", async () => {
      const {root, tab} = await openEditor();
      expect(root.querySelector("[role=tablist]")).toBeTruthy();
      expect(tab("condition").getAttribute("aria-selected")).toBe("true");
      expect(tab("action").getAttribute("aria-selected")).toBe("false");
      expect(tab("options").getAttribute("aria-selected")).toBe("false");
      expect(tab("condition").getAttribute("tabindex")).toBe("0");
      expect(tab("action").getAttribute("tabindex")).toBe("-1");
      expect(tab("options").getAttribute("tabindex")).toBe("-1");
   });

   it("moves focus with the arrow keys, wraps, and Home/End jump to the ends", async () => {
      const {tab, harness} = await openEditor();
      tab("condition").focus();

      fireEvent.keyDown(tab("condition"), {key: "ArrowRight"});
      expect(document.activeElement).toBe(tab("action"));
      fireEvent.keyDown(tab("action"), {key: "ArrowRight"});
      expect(document.activeElement).toBe(tab("options"));
      fireEvent.keyDown(tab("options"), {key: "ArrowRight"});
      expect(document.activeElement).toBe(tab("condition"));
      fireEvent.keyDown(tab("condition"), {key: "ArrowLeft"});
      expect(document.activeElement).toBe(tab("options"));
      fireEvent.keyDown(tab("options"), {key: "Home"});
      expect(document.activeElement).toBe(tab("condition"));
      fireEvent.keyDown(tab("condition"), {key: "End"});
      expect(document.activeElement).toBe(tab("options"));
      // moving focus alone does not switch the tab
      harness.detectChanges();
      expect(tab("condition").getAttribute("aria-selected")).toBe("true");
   });

   it("activates the focused tab with Enter and Space and rolls the tab stop", async () => {
      const {comp, tab, harness} = await openEditor();

      fireEvent.keyDown(tab("options"), {key: "Enter"});
      harness.detectChanges();
      expect(comp.selectedTab).toBe("options");
      expect(tab("options").getAttribute("aria-selected")).toBe("true");
      expect(tab("options").getAttribute("tabindex")).toBe("0");
      expect(tab("condition").getAttribute("tabindex")).toBe("-1");

      fireEvent.keyDown(tab("condition"), {key: " "});
      harness.detectChanges();
      expect(comp.selectedTab).toBe("condition");
   });

   it("keeps the Action tab disabled and out of the arrow order for an internal task", async () => {
      const {comp, tab, harness} = await openEditor(true);
      expect(tab("action").getAttribute("aria-disabled")).toBe("true");

      fireEvent.keyDown(tab("action"), {key: "Enter"});
      harness.detectChanges();
      expect(comp.selectedTab).toBe("condition");

      tab("condition").focus();
      fireEvent.keyDown(tab("condition"), {key: "ArrowRight"});
      expect(document.activeElement).toBe(tab("options"));
   });
});
