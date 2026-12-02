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
 * ScheduleTaskEditorPageComponent — Testing Library style
 *
 * Risk-first coverage:
 *   Group 1  [Risk 3]  — save(): taskChanged reset before HTTP response (it.failing — confirmed Bug A)
 *   Group 2  [Risk 2]  — valid getter: all sub-validators must pass simultaneously
 *   Group 3  [Risk 2]  — addAction / appendAction: new action always starts invalid
 *   Group 4  [Risk 2]  — copyCondition / copyAction: nested COPY_OF_PREFIX stripping
 *   Group 5  [Risk 2]  — canDeleteConditions / canDeleteActions: last-item protection
 *   Group 6  [Risk 2]  — scheduleSaveGuard: internalTask disabled form — form.value includes disabled control value (guard is safe)
 *   Group 7  [Risk 3]  — appendCondition: crash when timeZoneOptions is empty or null (boundary: API allows
 *     []/null but UI normally has options; users rarely click Add in this state — it.failing — Bug C)
 *   Group 8  [Risk 2]  — model.timeZone: toLocaleDateString().slice(4) (boundary: locale-dependent Intl
 *     format; it.failing case is not user-visible for most locales — see describe + test comments)
 *   Group 9  [Risk 2]  — appendCondition: new condition always defaults to timeZoneOptions[0] (client local TZ)
 *   Group 10 [Risk 2]  — save(): orgId from PageHeaderService included in request payload
 *   Group 11 [Risk 2]  — save(): selectedConditionIndex not clamped after updateLists (it.failing — confirmed Bug D)
 *   Group 12 [Risk 3]  — Bug #78728: Run Once date/time edits through the real editors set the condition
 *     flag and the Save button from fresh form validity
 *
 * Confirmed bugs (it.failing — remove wrapper once fixed):
 *
 *   Bug A — save() resets taskChanged before HTTP response (Group 1):
 *     `this.taskChanged = false` runs synchronously BEFORE the HTTP response arrives.
 *     On save failure, taskChanged stays false, permanently disabling the Save button.
 *     Fix: move `this.taskChanged = false` inside the subscribe success callback.
 *
 *   Bug C — appendCondition: crash on empty/null timeZoneOptions (Group 7, boundary):
 *     appendCondition() reads `this.model.timeZoneOptions[0].timeZoneId` without a guard.
 *     TypeError if []/null — uncommon in normal UI (backend usually populates options); still
 *     valid API/mutable-model edge case. Fix: null/empty check before index 0.
 *
 *   Bug D — selectedConditionIndex not clamped after save with fewer conditions (Group 11):
 *     After save, updateLists() rebuilds conditionItems from the server response but does
 *     not clamp selectedConditionIndex. If the server returns fewer conditions than the
 *     current index, the condition editor shows an empty placeholder instead of the
 *     first available condition.
 *     Fix: after updateLists(), clamp selectedConditionIndex to conditionItems.length - 1.
 *
 * KEY contracts:
 *   - `valid` = `(form.disabled || form.valid) && taskChanged && conditionsValid && actionsValid && optionsValid`
 *   - Every new action added via addAction() starts with item.valid=false (actionsValid=false).
 *   - COPY_OF_PREFIX is "_#(js:Copy of) "; repeated copies strip all existing prefixes before adding one.
 *   - canDelete* = selectedIndex >= 0 AND list.length > 1 (last item cannot be deleted).
 *   - appendCondition() always assigns timeZoneOptions[0] as the new condition's timezone.
 *   - save() payload always includes orgId from PageHeaderService.currentOrgId (may be null).
 */

import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { ReactiveFormsModule } from "@angular/forms";
import { MatDatepicker } from "@angular/material/datepicker";
import { MatDialog } from "@angular/material/dialog";
import { MatSnackBar } from "@angular/material/snack-bar";
import { By } from "@angular/platform-browser";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { ActivatedRoute, Router } from "@angular/router";
import { render, waitFor } from "@testing-library/angular";
import dayjs from "dayjs";
import { http, HttpResponse as MswHttpResponse } from "msw";

import { EMPTY, NEVER, of, throwError } from "rxjs";
import { server } from "@test-mocks/server";
import { ScheduleTaskEditorPageComponent, TaskItem } from "./schedule-task-editor-page.component";
import { ScheduleTaskEditorDataService } from "./schedule-task-editor-data.service";
import { PageHeaderService } from "../../../page-header/page-header.service";
import { TimeZoneService } from "../../../../../../shared/schedule/time-zone.service";
import { ScheduleTaskNamesService } from "../../../../../../shared/schedule/schedule-task-names.service";
import { ScheduleUsersService } from "../../../../../../shared/schedule/schedule-users.service";
import { ScheduleTaskDialogModel } from "../../../../../../shared/schedule/model/schedule-task-dialog-model";
import { TimeConditionModel, TimeConditionType } from "../../../../../../shared/schedule/model/time-condition-model";
import { RunOnceConditionEditorComponent } from "../task-condition-pane/run-once-condition-editor/run-once-condition-editor.component";

// ---------------------------------------------------------------------------
// Fixtures
// ---------------------------------------------------------------------------

function makeDialogModel(overrides: Partial<ScheduleTaskDialogModel> = {}): ScheduleTaskDialogModel {
   return {
      name: "TestTask",
      label: "Test Task",
      internalTask: false,
      timeZone: "EST",
      timeZoneOptions: [{ timeZoneId: "America/New_York", label: "EST" }],
      taskConditionPaneModel: {
         conditions: [{ label: "Cond 1", conditionType: "TimeCondition" } as any],
         timeZoneOffset: 0
      },
      taskActionPaneModel: {
         actions: [{ label: "Action 1", actionType: "ViewsheetAction", actionClass: "GeneralActionModel" }]
      },
      taskOptionsPaneModel: {} as any,
      ...overrides,
   } as any;
}

// ---------------------------------------------------------------------------
// Render helper
// ---------------------------------------------------------------------------

async function renderComponent(opts: {
   orgId?: string | null;
   model?: ScheduleTaskDialogModel;
} = {}) {
   const model = opts.model ?? makeDialogModel();

   server.use(
      http.get("*/api/em/schedule/edit", () => MswHttpResponse.json(model)),
   );

   const dialogMock = { open: vi.fn().mockReturnValue({ afterClosed: () => of(false) }) };
   const snackBarMock = { open: vi.fn() };
   const routerMock = { navigate: vi.fn(), events: NEVER };

   const result = await render(ScheduleTaskEditorPageComponent, {
      imports: [ReactiveFormsModule],
      schemas: [NO_ERRORS_SCHEMA],
      providers: [
         provideHttpClient(),
         { provide: MatDialog,    useValue: dialogMock },
         { provide: MatSnackBar,  useValue: snackBarMock },
         { provide: Router,       useValue: routerMock },
         {
            provide: ActivatedRoute,
            useValue: { params: of({ task: "TestTask" }), snapshot: { queryParams: {} } }
         },
         {
            provide: PageHeaderService,
            useValue: { title: "", currentOrgId: opts.orgId !== undefined ? opts.orgId : "org1" }
         },
         { provide: TimeZoneService, useValue: {
            updateTimeZoneOptions: vi.fn((tzOpts: any) => tzOpts)
         }},
         { provide: ScheduleTaskNamesService, useValue: { loadScheduleTaskNames: vi.fn() } },
         {
            provide: ScheduleUsersService,
            useValue: {
               getOwners: () => of([]),
               getAdminName: () => EMPTY,
               getSSOEnable: () => EMPTY,
               getEmailUsers: () => EMPTY,
               getEmailGroups: () => EMPTY,
            }
         },
         ScheduleTaskEditorDataService,
      ],
   });

   const comp = result.fixture.componentInstance;
   await waitFor(() => expect(comp.model).toBeDefined());

   return { ...result, comp, dialogMock, snackBarMock, routerMock };
}

// ---------------------------------------------------------------------------
// Group 1 [Risk 3] — save(): taskChanged reset before HTTP response
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — save(): taskChanged timing", () => {

   // 🔁 Regression-sensitive: after a successful save, taskChanged must be false —
   // the task is now in sync with the server.
   it("should set taskChanged=false after a successful save", async () => {
      const { comp } = await renderComponent();

      // Use synchronous observable to avoid async CD race that triggers NG0100
      vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(makeDialogModel()));
      comp.taskChanged = true;
      comp.save();
      await waitFor(() => expect(comp.taskChanged).toBe(false));
   });

   // 🔁 Regression-sensitive (Bug A — fixed):
   //   `taskChanged = false` was previously set synchronously BEFORE the HTTP response arrived.
   //   Now it is only set inside the subscribe callback on success.
   //   Using NEVER so the observable never resolves/rejects (no unhandled rejection noise).
   //  Issue #74514
   it("should keep taskChanged=true after a failed save so the user can retry", async () => {
      const { comp } = await renderComponent();

      // NEVER: observable that neither emits nor errors — isolates the synchronous bug
      vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(NEVER);

      comp.taskChanged = true;
      comp.save();

      // taskChanged must stay true until a successful response so the user can retry
      expect(comp.taskChanged).toBe(true);
   });

   // Boundary: valid getter reflects taskChanged immediately after reset.
   it("should set valid=false immediately when taskChanged is false", async () => {
      const { comp } = await renderComponent();

      comp.taskChanged = false;
      comp.form.controls["taskName"].setValue("ValidName");

      expect(comp.valid).toBe(false);
      expect(comp.taskChanged).toBe(false); // taskChanged is the cause
      expect(comp.form.valid).toBe(true);   // form is not the cause
   });

});

// ---------------------------------------------------------------------------
// Group 2 [Risk 2] — valid getter: composite sub-validator contract
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — valid getter: all sub-validators", () => {

   // 🔁 Regression-sensitive: all four sub-validators must pass simultaneously for valid=true.
   it("should return true only when taskChanged, form valid, and all items valid", async () => {
      const { comp } = await renderComponent();

      comp.taskChanged = true;
      comp.form.controls["taskName"].setValue("ValidName");
      comp.conditionItems = [new TaskItem("c1", "Cond"), Object.assign(new TaskItem("c2", "Cond 2"), { valid: true })];
      comp.actionItems  = [new TaskItem("a1", "Act"),  Object.assign(new TaskItem("a2", "Act 2"),  { valid: true })];

      expect(comp.valid).toBe(true);
   });

   // 🔁 Regression-sensitive: one invalid action item must block valid even when everything else is fine.
   it("should return false when any action item is invalid", async () => {
      const { comp } = await renderComponent();

      comp.taskChanged = true;
      comp.form.controls["taskName"].setValue("ValidName");
      comp.actionItems = [Object.assign(new TaskItem("a1", "Act"), { valid: false })];

      expect(comp.valid).toBe(false);
      expect(comp.actionsValid).toBe(false);  // actionsValid is the cause
      expect(comp.conditionsValid).toBe(true); // not caused by conditions
   });

});

// ---------------------------------------------------------------------------
// Group 3 [Risk 2] — addAction: new action starts invalid
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — addAction: new item starts invalid", () => {

   // 🔁 Regression-sensitive: addAction() appends a TaskItem with valid=false,
   // so actionsValid immediately becomes false and the Save button is blocked
   // until the user configures the new action.
   it("should set actionsValid=false and set selectedActionIndex to the new item after addAction", async () => {
      const { comp } = await renderComponent();

      const prevLength = comp.actionItems.length;
      comp.addAction();

      expect(comp.actionItems).toHaveLength(prevLength + 1);
      expect(comp.actionItems[comp.selectedActionIndex].valid).toBe(false);
      expect(comp.actionsValid).toBe(false); // new item is the cause
   });

   // Happy: once the new action is configured (valid=true via onActionChanged), actionsValid recovers.
   it("should set actionsValid=true after the new action reports valid state", async () => {
      const { comp } = await renderComponent();

      comp.addAction();
      const newIndex = comp.selectedActionIndex;
      comp.actionItems[newIndex].valid = true;

      expect(comp.actionsValid).toBe(true);
   });

});

// ---------------------------------------------------------------------------
// Group 4 [Risk 2] — copyCondition / copyAction: COPY_OF_PREFIX stripping
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — copyCondition: label prefix handling", () => {

   // 🔁 Regression-sensitive: copying a condition must prepend COPY_OF_PREFIX to the base label.
   it("should prepend COPY_OF_PREFIX to the condition label on copy", async () => {
      const { comp } = await renderComponent();

      comp.selectedConditionIndex = 0;
      comp.conditionItems[0].label = "Morning Run";
      comp.model.taskConditionPaneModel.conditions[0].label = "Morning Run";

      comp.copyCondition();

      const copiedLabel = comp.conditionItems[comp.selectedConditionIndex].label;
      expect(copiedLabel).toMatch(/^_#\(js:Copy of\) Morning Run/);
   });

   // 🔁 Regression-sensitive: "Copy of Copy of X" must not double-nest the prefix —
   // the while-loop strips all existing prefixes before adding one fresh prefix.
   it("should strip nested COPY_OF_PREFIX before adding one when copying a copy", async () => {
      const { comp } = await renderComponent();

      const prefix = "_#(js:Copy of) ";
      comp.selectedConditionIndex = 0;
      const nestedLabel = `${prefix}${prefix}Original`;
      comp.conditionItems[0].label = nestedLabel;
      comp.model.taskConditionPaneModel.conditions[0] = { label: nestedLabel } as any;

      comp.copyCondition();

      const copiedLabel = comp.conditionItems[comp.selectedConditionIndex].label;
      expect(copiedLabel).toBe(`${prefix}Original`);
   });

});

// ---------------------------------------------------------------------------
// Group 5 [Risk 2] — canDeleteConditions / canDeleteActions
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — canDelete: last-item protection", () => {

   // 🔁 Regression-sensitive: the last condition must never be deletable — the UI
   // disables the delete button when canDeleteConditions=false.
   it("should return false for canDeleteConditions when only one condition exists", async () => {
      const { comp } = await renderComponent();

      comp.conditionItems = [new TaskItem("c1", "Only Condition")];
      comp.selectedConditionIndex = 0;

      expect(comp.canDeleteConditions).toBe(false);
   });

   // Happy: two or more conditions with a valid selection → delete is allowed.
   it("should return true for canDeleteConditions when multiple conditions exist and one is selected", async () => {
      const { comp } = await renderComponent();

      comp.conditionItems = [new TaskItem("c1", "Cond 1"), new TaskItem("c2", "Cond 2")];
      comp.selectedConditionIndex = 0;

      expect(comp.canDeleteConditions).toBe(true);
   });

});

// ---------------------------------------------------------------------------
// Group 6 [Risk 2] — scheduleSaveGuard: internalTask form.value and guard safety
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — scheduleSaveGuard: internalTask disabled form", () => {

   // Happy: regular (non-internal) task — form enabled, form.value["taskName"] equals model.label.
   it("should have form.value.taskName equal to model.label for a regular task", async () => {
      const { comp } = await renderComponent();

      expect(comp.form.value["taskName"]).toBe(comp.model.label);
   });

   // 🔁 Regression-sensitive: Angular 17's FormGroup.value includes disabled controls' values
   //   (unlike older Angular which excluded them). The guard reads form.value["taskName"] and
   //   compares to model.label — for internalTask these must still match so no false positive fires.
   it("should have form.value.taskName equal to model.label for internalTask (disabled control value is still included)", async () => {
      const internalModel = makeDialogModel({ internalTask: true, name: "SystemTask", label: "System Task" });
      const { comp } = await renderComponent({ model: internalModel });

      // Angular 17: FormGroup.value includes the value of disabled controls.
      // form.value["taskName"] === model.label → guard condition is false → no false positive.
      expect(comp.form.value["taskName"]).toBe(comp.model.label);
   });

   // Boundary: confirm the taskName control is actually disabled for internalTask,
   // so future Angular upgrades that change form.value behavior will surface here first.
   it("should disable the taskName control for internalTask", async () => {
      const internalModel = makeDialogModel({ internalTask: true, name: "SystemTask", label: "System Task" });
      const { comp } = await renderComponent({ model: internalModel });

      expect(comp.form.controls["taskName"].disabled).toBe(true);
   });

});

// ---------------------------------------------------------------------------
// Group 7 [Risk 3] — appendCondition: crash when timeZoneOptions is empty or null (Bug C)
// Boundary: backend normally fills options; []/null is a contract/mutation edge case.
// End users rarely click Add with no timezone options; crash is still worth guarding in code.
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — appendCondition: timeZoneOptions empty crash", () => {

   // Boundary / low user impact: appendCondition() uses timeZoneOptions[0] without a guard → TypeError.
   it.fails("should not throw when addCondition is called with an empty timeZoneOptions array", async () => {
      const { comp } = await renderComponent();
      comp.model.timeZoneOptions = [];

      expect(() => comp.addCondition()).not.toThrow();
   });

   // Boundary: same crash path when timeZoneOptions is null.
   it.fails("should not throw when addCondition is called with null timeZoneOptions", async () => {
      const { comp } = await renderComponent();
      (comp.model as any).timeZoneOptions = null;

      expect(() => comp.addCondition()).not.toThrow();
   });

});

// ---------------------------------------------------------------------------
// Group 8 [Risk 2] — model.timeZone: client-locale derivation via slice(4)
// Boundary: wrong truncation only when Intl emits "DD TimezoneName" (no comma) instead of "DD, …".
// Typical en-US-style output matches slice(4); end users usually do not notice any defect.
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — model.timeZone: toLocaleDateString().slice(4)", () => {

   afterEach(() => vi.restoreAllMocks());

   // Happy: standard 'DD, TimezoneName' format (en-US style) — slice(4) removes "DD, " correctly.
   it("should extract the timezone name by removing the first 4 chars for 'DD, TimezoneName' format", async () => {
      vi.spyOn(Date.prototype, "toLocaleDateString").mockImplementation(
         function(_locales: any, options: any) {
            return (options?.timeZoneName === "long") ? "09, Eastern Standard Time" : "01/01/2024";
         }
      );

      const { comp } = await renderComponent();

      expect(comp.model.timeZone).toBe("Eastern Standard Time");
   });

   // Boundary / low user impact: slice(4) assumes a fixed "DD, " prefix. A single-space separator
   // ("DD TimezoneName") drops the first character of the zone name. Mocked here; most real locales
   // still produce "DD, …", so this mismatch is rarely visible to end users.
   it.fails("should extract the full timezone name when the day-to-timezone separator is only one char", async () => {
      vi.spyOn(Date.prototype, "toLocaleDateString").mockImplementation(
         function(_locales: any, options: any) {
            // Single-space separator: "09 Central European Time"
            // slice(4) → "entral European Time" (missing leading "C")
            return (options?.timeZoneName === "long") ? "09 Central European Time" : "01/01/2024";
         }
      );

      const { comp } = await renderComponent();

      // Fails: actual value is "entral European Time"
      expect(comp.model.timeZone).toBe("Central European Time");
   });

});

// ---------------------------------------------------------------------------
// Group 9 [Risk 2] — appendCondition: new condition defaults to timeZoneOptions[0]
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — appendCondition: new condition inherits client local TZ", () => {

   // 🔁 Regression-sensitive: new conditions must carry timeZoneOptions[0] as their timezone.
   //   TimeZoneService.updateTimeZoneOptions inserts the client local timezone at index 0.
   //   If this contract changes, newly added conditions silently run in the wrong timezone.
   it("should assign timeZoneOptions[0] as the default timezone for a newly added condition", async () => {
      const { comp } = await renderComponent();

      const prevCount = comp.model.taskConditionPaneModel.conditions.length;
      comp.addCondition();

      const newCond = comp.model.taskConditionPaneModel.conditions[prevCount] as TimeConditionModel;
      // timeZoneOptions[0] is "America/New_York" from fixture;
      // in production it is the client local TZ injected by TimeZoneService.updateTimeZoneOptions
      expect(newCond.timeZone).toBe(comp.model.timeZoneOptions[0].timeZoneId);
      expect(newCond.timeZoneLabel).toBe(comp.model.timeZoneOptions[0].label);
   });

});

// ---------------------------------------------------------------------------
// Group 10 [Risk 2] — save(): orgId in request payload
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — save(): orgId in request payload", () => {

   // 🔁 Regression-sensitive: orgId must flow from PageHeaderService into the save payload
   //   so the server stores the task under the correct organization in multi-tenant mode.
   it("should include PageHeaderService.currentOrgId in the save request body", async () => {
      const { comp } = await renderComponent();
      const saveTaskSpy = vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(makeDialogModel()));

      comp.taskChanged = true;
      comp.save();
      await waitFor(() => expect(saveTaskSpy).toHaveBeenCalled());

      expect(saveTaskSpy.mock.calls[0][0].orgId).toBe("org1");
   });

   // Boundary: null orgId (non-multi-tenant / global context) must be serialized as null, not omitted.
   // Risk Point: if null is silently dropped, the server may assign the wrong org context.
   it("should pass null orgId in the save payload when PageHeaderService.currentOrgId is null", async () => {
      const { comp } = await renderComponent({ orgId: null });
      const saveTaskSpy = vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(makeDialogModel()));

      comp.taskChanged = true;
      comp.save();
      await waitFor(() => expect(saveTaskSpy).toHaveBeenCalled());

      expect(saveTaskSpy.mock.calls[0][0].orgId).toBeNull();
   });

});

// ---------------------------------------------------------------------------
// Group 11 [Risk 2] — save(): selectedConditionIndex after updateLists
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — save(): selectedConditionIndex after updateLists", () => {

   // Happy: same condition count returned by server — selected index stays valid and the
   // condition editor continues to show the previously selected condition.
   it("should preserve a valid selectedConditionIndex when the server returns the same number of conditions", async () => {
      const { comp } = await renderComponent();

      comp.addCondition();
      comp.selectedConditionIndex = 1;

      const saveResponse = makeDialogModel({
         taskConditionPaneModel: {
            conditions: [
               { label: "Cond 1", conditionType: "TimeCondition" } as any,
               { label: "New Condition", conditionType: "TimeCondition" } as any,
            ],
            timeZoneOffset: 0
         } as any
      });
      vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(saveResponse));

      comp.taskChanged = true;
      comp.save();
      await waitFor(() => expect(comp.conditionItems.length).toBe(2));

      expect(comp.selectedConditionIndex).toBe(1);
      expect(comp.conditionItems[comp.selectedConditionIndex]).toBeDefined();
   });

   // Boundary / low user impact (Issue #74531):
   //   updateLists() rebuilds conditionItems from the server response. If the server returns fewer
   //   conditions than the client currently has selected (e.g., server-side normalization / response
   //   mismatch), selectedConditionIndex can become out-of-range and the editor may show a blank
   //   placeholder. Normal UI flows typically return the same count, so most users won't notice.
   it("should clamp selectedConditionIndex to the last valid index when the server returns fewer conditions", async () => {
      const { comp } = await renderComponent();

      // Build 3 conditions and select the last one (index 2)
      comp.addCondition();
      comp.addCondition();
      comp.selectedConditionIndex = 2;

      vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(makeDialogModel()));

      comp.taskChanged = true;
      comp.save();
      // Wait for the response to rebuild conditionItems (response returns 1 condition)
      await waitFor(() => expect(comp.conditionItems.length).toBe(1));

      // Bug: selectedConditionIndex stays at 2; conditionItems.length is now 1
      expect(comp.selectedConditionIndex).toBeLessThan(comp.conditionItems.length);
   });

});

// ---------------------------------------------------------------------------
// Group 12 [Risk 3] — Bug #78728: Run Once condition validity through the real editors
// ---------------------------------------------------------------------------

describe("ScheduleTaskEditorPageComponent — Bug #78728: Run Once date and time edits update the condition flag and Save", () => {

   // The Run Once editor emits its validity from inside the edited control's valueChanges, before
   // the parent groups recompute. Typing, pasting or picking a date into an empty or incomplete
   // field used to flag the condition and keep Save disabled; clearing the hour of the start time
   // used to report valid=true, leave Save enabled and save 00:00.
   const RUN_AT = Date.UTC(2026, 9, 7, 9, 30);

   function makeRunOnceModel(): ScheduleTaskDialogModel {
      const condition = {
         conditionType: "TimeCondition",
         type: TimeConditionType.AT,
         label: "Cond 1",
         date: RUN_AT,
         timeZoneOffset: 0,
         timeZone: "UTC",
         timeZoneLabel: "UTC",
         hour: 9,
         minute: 30,
         second: 0,
      } as TimeConditionModel;

      return makeDialogModel({
         timeZone: "UTC",
         startTimeEnabled: true,
         timeRangeEnabled: true,
         timeZoneOptions: [{ timeZoneId: "UTC", label: "UTC" }],
         taskConditionPaneModel: {
            conditions: [condition],
            timeZoneOffset: 0,
            timeZoneOptions: [{ timeZoneId: "UTC", label: "UTC" }],
         },
         taskActionPaneModel: { actions: [] },
      } as any);
   }

   async function settle(fixture: ComponentFixture<unknown>, rounds = 5) {
      for(let i = 0; i < rounds; i++) {
         fixture.detectChanges();
         await new Promise(res => setTimeout(res, 10));
      }
   }

   async function renderRunOnce() {
      server.use(
         http.get("*/api/em/schedule/edit", () => MswHttpResponse.json(makeRunOnceModel())),
         http.get("*/api/em/navbar/organization", () => MswHttpResponse.json("host-org")),
         http.get("*/api/first-day-of-week", () => MswHttpResponse.json({ javaFirstDay: 1, isoFirstDay: 1 })),
      );

      const result = await render(ScheduleTaskEditorPageComponent, {
         imports: [ReactiveFormsModule, NoopAnimationsModule],
         schemas: [NO_ERRORS_SCHEMA],
         providers: [
            provideHttpClient(),
            { provide: MatDialog, useValue: { open: vi.fn().mockReturnValue({ afterClosed: () => of(false) }) } },
            { provide: MatSnackBar, useValue: { open: vi.fn() } },
            { provide: Router, useValue: { navigate: vi.fn(), events: NEVER } },
            { provide: ActivatedRoute, useValue: { params: of({ task: "TestTask" }), snapshot: { queryParams: {} } } },
            { provide: PageHeaderService, useValue: { title: "", currentOrgId: "host-org" } },
            TimeZoneService,
            { provide: ScheduleTaskNamesService, useValue: { loadScheduleTaskNames: vi.fn() } },
            {
               provide: ScheduleUsersService,
               useValue: {
                  getOwners: () => of([]),
                  getAdminName: () => EMPTY,
                  getSSOEnable: () => EMPTY,
                  getEmailUsers: () => EMPTY,
                  getEmailGroups: () => EMPTY,
               }
            },
            ScheduleTaskEditorDataService,
         ],
      });

      const fixture = result.fixture;
      let editor: RunOnceConditionEditorComponent = null;

      // Poll instead of waitFor: the editor appears after the HTTP load and change detection.
      for(let i = 0; i < 100 && !editor; i++) {
         fixture.detectChanges();
         await new Promise(res => setTimeout(res, 20));
         editor = fixture.debugElement.query(By.directive(RunOnceConditionEditorComponent))?.componentInstance;
      }

      expect(editor).toBeTruthy();
      await settle(fixture);

      const page = fixture.componentInstance;
      const root = fixture.nativeElement as HTMLElement;

      const type = async (text: string) => {
         const input = root.querySelector("input.date-picker-input") as HTMLInputElement;
         input.value = text;
         input.dispatchEvent(new Event("input"));
         await settle(fixture, 1);
      };

      const pick = async (date: string) => {
         const picker = fixture.debugElement.query(By.directive(MatDatepicker))
            .injector.get(MatDatepicker) as MatDatepicker<dayjs.Dayjs>;
         picker.select(dayjs(date, "YYYY-MM-DD"));
         await settle(fixture, 1);
      };

      // The hour box of the real em-time-picker; emptying it makes the picker emit null.
      const setHour = async (value: string) => {
         const hour = root.querySelector("em-time-picker input") as HTMLInputElement;
         hour.value = value;
         hour.dispatchEvent(new Event("change"));
         await settle(fixture, 1);
      };

      const clearHour = () => setHour("");

      const saveButton = () => {
         fixture.detectChanges();
         return Array.from(root.querySelectorAll("em-editor-panel button"))
            .find(b => /Save/.test(b.textContent)) as HTMLButtonElement;
      };

      const conditionFlagged = () => {
         fixture.detectChanges();
         return !!root.querySelector("a.list-label.mat-error");
      };

      const storedDate = () =>
         new Date((page.condition as TimeConditionModel).date).toISOString();

      return { page, editor, type, pick, setHour, clearHour, saveButton, conditionFlagged, storedDate };
   }

   type RunOnceFixture = Awaited<ReturnType<typeof renderRunOnce>>;

   function expectSaveEnabled(s: RunOnceFixture, date: string) {
      expect(s.storedDate()).toBe(date);
      expect(s.page.conditionItems[0].valid).toBe(true);
      expect(s.conditionFlagged()).toBe(false);
      expect(s.saveButton()).toBeTruthy();
      expect(s.saveButton().disabled).toBe(false);
   }

   it("enables Save after typing a full date character by character", async () => {
      const s = await renderRunOnce();
      const text = "2026-10-20";

      for(let i = 1; i <= text.length; i++) {
         await s.type(text.substring(0, i));
      }

      expectSaveEnabled(s, "2026-10-20T09:30:00.000Z");
   });

   it("enables Save after clearing the date and pasting a new one", async () => {
      const s = await renderRunOnce();

      await s.type("");
      await s.type("2026-10-22");

      expectSaveEnabled(s, "2026-10-22T09:30:00.000Z");
   });

   it("enables Save after clearing the date and picking one from the calendar", async () => {
      const s = await renderRunOnce();

      await s.type("");
      await s.pick("2026-10-25");

      expectSaveEnabled(s, "2026-10-25T09:30:00.000Z");
   });

   it("enables Save after deleting the last digit and typing a new one", async () => {
      const s = await renderRunOnce();

      await s.type("2026-10-0");
      await s.type("2026-10-09");

      expectSaveEnabled(s, "2026-10-09T09:30:00.000Z");
   });

   it("still enables Save when a date is picked into a filled field", async () => {
      const s = await renderRunOnce();

      await s.pick("2026-10-25");

      expectSaveEnabled(s, "2026-10-25T09:30:00.000Z");
   });

   it("keeps the condition valid and Save enabled when only the start time hour changes", async () => {
      const s = await renderRunOnce();

      await s.setHour("11");

      expectSaveEnabled(s, "2026-10-07T11:30:00.000Z");

      await s.type("");
      await s.type("2026-10-20");
      await s.setHour("12");

      expectSaveEnabled(s, "2026-10-20T12:30:00.000Z");
   });

   it("flags the condition and disables Save when the start time hour is cleared", async () => {
      const s = await renderRunOnce();

      await s.type("2026-10-08");
      expectSaveEnabled(s, "2026-10-08T09:30:00.000Z");

      await s.clearHour();

      expect(s.editor.form.get("startTime").value).toBeNull();
      expect(s.page.conditionItems[0].valid).toBe(false);
      expect(s.conditionFlagged()).toBe(true);
      expect(s.saveButton().disabled).toBe(true);
   });

});

describe("ScheduleTaskEditorPageComponent — Bug #83031: task time zone added to the options", () => {
   it("passes the task level time zone to updateTimeZoneOptions on load and after save", async () => {
      const model = makeDialogModel({
         taskOptionsPaneModel: { timeZone: "America/New_York" } as any
      });
      const { comp } = await renderComponent({ model });
      const spy = comp["timeZoneService"].updateTimeZoneOptions as any;

      expect(spy).toHaveBeenCalledWith(expect.anything(), expect.anything(), "America/New_York");

      spy.mockClear();
      vi.spyOn(comp["dataService"], "saveTask").mockReturnValue(of(makeDialogModel({
         taskOptionsPaneModel: { timeZone: "America/New_York" } as any
      })));
      comp.taskChanged = true;
      comp.save();
      await waitFor(() => expect(spy).toHaveBeenCalledWith(
         expect.anything(), expect.anything(), "America/New_York"));
   });
});
