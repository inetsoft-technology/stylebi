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
 * TaskConditionPane - inline one-line validation and the Time Zone reason (Bug #85256).
 * The modern look (body.viz-shell) shows no error block before interaction and one announced
 * line after; Classic keeps the shell-alert block.
 */

import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { TaskConditionPane } from "./task-condition-pane.component";
import {
   makeModel, makeWeeklyCondition, renderTaskConditionPane, resetMocks
} from "./task-condition-pane.test-helpers";

let fixtureToDestroy: { destroy(): void } | null = null;

beforeEach(() => resetMocks());
afterEach(() => {
   fixtureToDestroy?.destroy();
   fixtureToDestroy = null;
   document.body.classList.remove("viz-shell");
});

async function setup(modern: boolean) {
   document.body.classList.toggle("viz-shell", modern);
   const model = makeModel({ conditions: [makeWeeklyCondition({ daysOfWeek: [], interval: 1 })] });
   const result = await renderTaskConditionPane({ model });
   fixtureToDestroy = result.fixture;
   return result;
}

describe("TaskConditionPane - validation display (Bug #85256)", () => {
   it("modern: a required-empty weekday group shows no error before interaction", async () => {
      const { comp, fixture } = await setup(true);
      expect(comp.form.get("weekdays").errors).toBeTruthy();
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector(".shell-alert--danger")).toBeNull();
      expect(el.querySelector(".condition-edit-view__error")).toBeNull();
      expect(el.querySelector("[aria-invalid='true']")).toBeNull();
   });

   it("modern: Deselect All shows one announced line tied to the weekday group", async () => {
      const { comp, fixture } = await setup(true);
      const el: HTMLElement = fixture.nativeElement;
      (el.querySelector(".deselect_all_weeklyWeekdays_id") as HTMLElement).click();
      fixture.detectChanges();
      const line = el.querySelector(".condition-edit-view__error") as HTMLElement;
      expect(line).not.toBeNull();
      expect(line.id).toBe("task-condition-error-weekdays");
      expect(line.getAttribute("aria-live")).toBe("polite");
      expect(el.querySelector(".shell-alert--danger")).toBeNull();
      const group = el.querySelector("[aria-invalid='true']") as HTMLElement;
      expect(group.getAttribute("aria-describedby")).toBe("task-condition-error-weekdays");
   });

   it("modern: a bad value (interval 0) is flagged at once, on the real input", async () => {
      document.body.classList.add("viz-shell");
      const model = makeModel({ conditions: [makeWeeklyCondition({ daysOfWeek: [1], interval: 0 })] });
      const { fixture } = await renderTaskConditionPane({ model });
      fixtureToDestroy = fixture;
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      const line = el.querySelector("#task-condition-error-interval");
      expect(line).not.toBeNull();
      const input = el.querySelector("number-stepper input") as HTMLElement;
      expect(input.getAttribute("aria-invalid")).toBe("true");
      expect(input.getAttribute("aria-describedby")).toBe("task-condition-error-interval");
   });

   it("modern: the weekday group has a role and a name, and is described by its error", async () => {
      const { fixture } = await setup(true);
      const el: HTMLElement = fixture.nativeElement;
      (el.querySelector(".deselect_all_weeklyWeekdays_id") as HTMLElement).click();
      fixture.detectChanges();
      const group = el.querySelector("[role='group'][aria-invalid='true']") as HTMLElement;
      expect(group.getAttribute("aria-label")).toBeTruthy();
      expect(el.querySelector("#" + group.getAttribute("aria-describedby"))).not.toBeNull();
   });

   it("Classic: the error block is unchanged and shows at once", async () => {
      const { fixture } = await setup(false);
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector(".shell-alert--danger")).not.toBeNull();
      expect(el.querySelector(".condition-edit-view__error")).toBeNull();
      expect(el.querySelector("[aria-invalid]")).toBeNull();
   });

   it("modern: a disabled Time Zone shows its reason, removed when it is enabled", async () => {
      const { comp, fixture } = await setup(true);
      comp.form.get("timeZone").disable();
      comp.serverTimeZone = true;
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      const reason = el.querySelector(".condition-edit-view__timezone-reason");
      expect(reason?.textContent).toContain("schedule.condition.timeZone.server");
      expect(reason?.getAttribute("aria-live")).toBe("polite");
      expect(el.querySelector("custom-select button")?.getAttribute("aria-describedby"))
         .toBe("task-condition-timezone-reason");
      comp.form.get("timeZone").enable();
      fixture.detectChanges();
      expect(el.querySelector(".condition-edit-view__timezone-reason")).toBeNull();
   });

   it("Classic: no Time Zone reason line", async () => {
      const { comp, fixture } = await setup(false);
      comp.form.get("timeZone").disable();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector(".condition-edit-view__timezone-reason")).toBeNull();
   });
});

describe("TaskConditionPane - Chained list names (Bug #85261)", () => {
   it("shows a system task by its readable name and leaves other labels alone", async () => {
      const { comp } = await setup(false);
      comp.allTasks = [
         { name: "INETSOFT_SYSTEM:__asset file backup__", label: "INETSOFT_SYSTEM:__asset file backup__" },
         { name: "admin:Report A", label: "Report A" }
      ];
      const options = comp.completionTaskSelectOptions;
      expect(options[0].label).toBe("asset file backup");
      expect(options[0].value).toBe("INETSOFT_SYSTEM:__asset file backup__");
      expect(options[1].label).toBe("Report A");
      expect(TaskConditionPane.readableTaskLabel(null)).toBeNull();
      expect(TaskConditionPane.readableTaskLabel("__x__ y")).toBe("__x__ y");
   });
});
