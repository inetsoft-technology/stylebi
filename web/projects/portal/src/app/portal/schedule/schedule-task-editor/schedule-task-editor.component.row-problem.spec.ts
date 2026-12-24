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
 * The task-wide "first incomplete row" (Redmine #85302, B4c/B4d): Save is disabled on every tab while
 * any schedule or action is incomplete, and the footer names it. Modern look only.
 */
import { UntypedFormBuilder, UntypedFormGroup } from "@angular/forms";
import { of } from "rxjs";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { TimeConditionType } from "../../../../../../shared/schedule/model/time-condition-model";
import { ScheduleTaskEditorComponent } from "./schedule-task-editor.component";
import { TaskOptionsPane } from "./options/task-options-pane.component";
import { rowsProblemReason } from "./schedule-footer-reason";

function weekly(daysOfWeek: number[]): any {
   return {conditionType: "TimeCondition", label: "W", type: TimeConditionType.EVERY_WEEK, hour: 1, minute: 30, second: 0,
           interval: 1, daysOfWeek, monthsOfYear: [], timeZoneOffset: 0, timeZone: null, date: 0};
}

function editorWith(conditions: any[], actions: any[]): ScheduleTaskEditorComponent {
   const editor = new ScheduleTaskEditorComponent(
      null, null, null, null, new UntypedFormBuilder(), null, null, null);
   editor.model = {
      label: "Task", startTimeEnabled: true, timeRangeEnabled: true, timeRanges: [],
      taskConditionPaneModel: {conditions},
      taskActionPaneModel: {actions}
   } as any;
   return editor;
}

const COMPLETE_ACTION = {actionType: "ViewsheetAction", actionClass: "GeneralActionModel", sheet: "1^128^x"};

describe("ScheduleTaskEditorComponent rowsProblem", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("is null when every schedule and action is complete", () => {
      expect(editorWith([weekly([1])], [COMPLETE_ACTION]).rowsProblem).toBeNull();
   });

   it("names the first incomplete schedule, 0-based", () => {
      const problem = editorWith([weekly([1]), weekly([])], [COMPLETE_ACTION]).rowsProblem;
      expect(problem.kind).toBe("condition");
      expect(problem.index).toBe(1);
      expect(problem.problem).toBe("days");
   });

   it("names an incomplete action when every schedule is complete", () => {
      const problem = editorWith([weekly([1])], [COMPLETE_ACTION, {...COMPLETE_ACTION, sheet: null}])
         .rowsProblem;
      expect(problem.kind).toBe("action");
      expect(problem.index).toBe(1);
      expect(problem.problem).toBe("dashboard");
   });

   it("a schedule is named before an action", () => {
      const problem = editorWith([weekly([])], [{...COMPLETE_ACTION, sheet: null}]).rowsProblem;
      expect(problem.kind).toBe("condition");
   });

   it("returns the same object while the problem does not change (no ExpressionChanged)", () => {
      const editor = editorWith([weekly([])], [COMPLETE_ACTION]);
      expect(editor.rowsProblem).toBe(editor.rowsProblem);
   });

   it("is null in the Classic look, whatever the rows", () => {
      document.body.classList.remove("viz-shell");
      expect(editorWith([weekly([])], [{...COMPLETE_ACTION, sheet: null}]).rowsProblem).toBeNull();
   });

   it("a cleared start time on a row makes that row the problem", () => {
      const row = weekly([1]);
      const editor = editorWith([row], [COMPLETE_ACTION]);
      expect(editor.rowsProblem).toBeNull();
      editor.clearedStartTimes.add(row);
      editor.model.timeRanges = [];
      expect(editor.rowsProblem?.problem).toBe("time");
   });
});

describe("TaskOptionsPane Save and reason with a row problem", () => {
   function pane(rowsProblem: any): TaskOptionsPane {
      const options = new TaskOptionsPane(
         null, {getOwners: () => of([]), getGroups: () => of([]), getAdminName: () => of("")} as any, null);
      options.form = new UntypedFormGroup({});
      options.parentForm = new UntypedFormGroup({});
      options.rowsProblem = rowsProblem;
      return options;
   }

   it("Save is enabled and the reason empty without a problem", () => {
      const options = pane(null);
      expect(options.saveDisabled).toBe(false);
      expect(options.footerReason).toBeNull();
   });

   it("Save is disabled and the reason names the tab and row with a problem", () => {
      const problem = {kind: "condition", index: 1, problem: "days"} as any;
      const options = pane(problem);
      expect(options.saveDisabled).toBe(true);
      expect(options.footerReason).toBe(rowsProblemReason(problem, "options"));
      expect(options.footerReason).not.toBeNull();
   });
});
