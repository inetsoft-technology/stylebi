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
 * ScheduleTaskEditorComponent - the page look of the task editor (#84939, #84940): the footer order and
 * reason line of each pane in the modern look, Classic footer markup unchanged, the Dashboard field not
 * showing "undefined", the Name field not red on open, and the tab semantics still working.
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
import { TimeConditionType } from "../../../../../../shared/schedule/model/time-condition-model";
import { ScheduleTaskEditorComponent } from "./schedule-task-editor.component";
import {
   makeScheduleTaskDialogModel,
   makeTaskActionPaneModel,
   makeTaskConditionPaneModel,
} from "./schedule-task-editor.component.test-helpers";

const URL = "/portal/tab/schedule/tasks/T";

function setLook(modern: boolean): void {
   document.body.classList.toggle("viz-shell", modern);
   document.body.classList.toggle("viz-classic", !modern);
}

// complete: a schedule that is complete, so the modern look has no "Needs attention" row (#85302)
async function openEditor(modern: boolean, label = "T", complete = false) {
   setLook(modern);
   const model: ScheduleTaskDialogModel = makeScheduleTaskDialogModel({
      name: "admin~;~host-org:T",
      label,
      taskConditionPaneModel: makeTaskConditionPaneModel({
         conditions: complete ? [{conditionType: "TimeCondition", label: "W", type: TimeConditionType.EVERY_WEEK,
                                  hour: 1, minute: 30, second: 0, interval: 1, daysOfWeek: [1],
                                  monthsOfYear: [], timeZoneOffset: 0, timeZone: null, date: 0} as any] : [],
         taskDefaultTime: complete ? true : undefined
      }),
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
   const select = async (name: string) => {
      fireEvent.click(tab(name));
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
   };
   // the visible text of each footer control, in markup order
   const footer = (selector: string) =>
      Array.from(root.querySelector(selector).children).map(
         (e: Element) => e.classList.contains("dialog-footer-reason") ? "[reason]" : e.textContent.trim());
   return {comp, harness, root, tab, select, footer};
}

afterEach(() => {
   document.body.classList.remove("viz-shell", "viz-classic");
   vi.restoreAllMocks();
});

describe("ScheduleTaskEditorComponent - page look (#84939, #84940)", () => {
   it("modern, Action tab: reason, Close, primary Save, and the reason names the dashboard", async () => {
      const {root, select, footer} = await openEditor(true);
      await select("action");

      expect(footer(".task-action-pane__footer")).toEqual(
         ["[reason]", "_#(Close)", "_#(Save)"]);
      const reason = root.querySelector<HTMLElement>(".task-action-pane__footer .dialog-footer-reason");
      const save = root.querySelector<HTMLButtonElement>(".task-action-pane__footer .btn-primary");

      expect(save.textContent.trim()).toBe("_#(Save)");
      expect(save.disabled).toBe(true);
      expect(reason.getAttribute("aria-live")).toBe("polite");
      expect(reason.textContent.trim()).toBe("_#(js:Must select a dashboard)");
      expect(save.getAttribute("aria-describedby")).toBe(reason.id);
      // the Multiple Actions button that carried this is gone in the modern look (#85302)
   });

   it("the Dashboard field is empty, not the text undefined, in both looks", async () => {
      for(const modern of [true, false]) {
         TestBed.resetTestingModule();
         const {root, select} = await openEditor(modern);
         await select("action");
         const input = root.querySelector<HTMLInputElement>("#dashboardLabel");

         expect(input).not.toBeNull();
         expect(input.value).toBe("");
         expect(input.placeholder).toBe("_#(Select a Dashboard)");
      }
   });

   it("classic, Action tab: the footer markup is as on main (Multiple Actions, Save, Close) with no reason line", async () => {
      const {root, select, footer} = await openEditor(false);
      await select("action");

      expect(footer(".task-action-pane__footer")).toEqual(["_#(Multiple Actions)", "_#(Save)", "_#(Close)"]);
      expect(root.querySelector(".schedule-page-footer")).toBeNull();
      expect(root.querySelector(".dialog-footer-reason")).toBeNull();
   });

   it("modern, Condition and Options tabs: reason line, Close, primary Save", async () => {
      const {root, select, footer} = await openEditor(true, "");
      await select("options");

      expect(footer(".task-options-pane__footer")).toEqual(["[reason]", "_#(Close)", "_#(Save)"]);
      const reason = root.querySelector<HTMLElement>(".task-options-pane__footer .dialog-footer-reason");
      expect(reason.textContent.trim()).toBe("_#(js:viewer.nameValid)");
      expect(root.querySelector(".task-options-pane__footer .btn-primary").getAttribute("aria-describedby"))
         .toBe(reason.id);

      await select("condition");
      expect(footer(".condition-edit-view__footer")).toEqual(
         ["[reason]", "_#(Close)", "_#(Save)"]);
      expect(root.querySelector(".condition-edit-view__footer .btn-primary").textContent.trim()).toBe("_#(Save)");
   });

   it("classic, Condition and Options tabs: footer markup as on main", async () => {
      const {root, select, footer} = await openEditor(false);
      await select("options");
      expect(footer(".task-options-pane__footer")).toEqual(["_#(Save)", "_#(Close)"]);
      await select("condition");
      expect(footer(".condition-edit-view__footer")).toEqual(["_#(Multiple Schedules)", "_#(Save)", "_#(Close)"]);
      expect(root.querySelector(".dialog-footer-reason")).toBeNull();
   });

   it("a valid pane has an empty reason line and an enabled Save", async () => {
      const {root, select, comp} = await openEditor(true, "T", true);
      await select("options");
      const reason = root.querySelector<HTMLElement>(".task-options-pane__footer .dialog-footer-reason");
      const save = root.querySelector<HTMLButtonElement>(".task-options-pane__footer .btn-primary");

      expect(reason.textContent.trim()).toBe("");
      expect(save.disabled).toBe(false);
      expect(save.getAttribute("aria-describedby")).toBeNull();
   });

   it("the Name field is not red on open in the modern look until it is touched; Classic is red at once", async () => {
      let editor = await openEditor(true, "");
      let name = editor.root.querySelector<HTMLInputElement>("#taskName");
      expect(name.classList.contains("is-invalid")).toBe(false);

      name.dispatchEvent(new Event("input"));
      editor.comp.form.controls["name"].markAsDirty();
      editor.harness.detectChanges();
      expect(name.classList.contains("is-invalid")).toBe(true);

      TestBed.resetTestingModule();
      editor = await openEditor(false, "");
      name = editor.root.querySelector<HTMLInputElement>("#taskName");
      expect(name.classList.contains("is-invalid")).toBe(true);
   });

   it("keeps the tab semantics in the modern look", async () => {
      const {comp, tab, harness} = await openEditor(true);
      expect(tab("condition").getAttribute("aria-selected")).toBe("true");
      expect(tab("condition").getAttribute("tabindex")).toBe("0");

      tab("condition").focus();
      fireEvent.keyDown(tab("condition"), {key: "ArrowRight"});
      expect(document.activeElement).toBe(tab("action"));
      fireEvent.keyDown(tab("action"), {key: "Enter"});
      harness.detectChanges();
      expect(comp.selectedTab).toBe("action");
      expect(tab("action").getAttribute("aria-selected")).toBe("true");
   });
});
