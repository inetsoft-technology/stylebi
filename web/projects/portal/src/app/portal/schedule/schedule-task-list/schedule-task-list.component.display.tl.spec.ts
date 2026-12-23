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
 * ScheduleTaskListComponent - readable Schedule column and the error window
 * (#85261).
 */

import { fireEvent } from "@testing-library/angular";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { formatScheduleLabel } from "./schedule-label";
import {
   lastRenderedFixture,
   makeTask,
   makeTaskList,
   renderScheduleTaskList,
   resetMocks,
} from "./schedule-task-list.test-helpers";

describe("formatScheduleLabel (#85261)", () => {
   it("drops the condition type prefix of every condition", () => {
      expect(formatScheduleLabel("TimeCondition: every day at 01:30AM(UTC)"))
         .toBe("every day at 01:30AM(UTC)");
      expect(formatScheduleLabel("TimeCondition: at 2026-12-23 09:00, CompletionCondition: Task2"))
         .toBe("at 2026-12-23 09:00, Task2");
   });

   it("shows a system task by its label", () => {
      expect(formatScheduleLabel("CompletionCondition: INETSOFT_SYSTEM:__asset file backup__"))
         .toBe("asset file backup");
   });

   it("keeps text without a prefix and handles empty values", () => {
      expect(formatScheduleLabel("every hour")).toBe("every hour");
      expect(formatScheduleLabel("")).toBe("");
      expect(formatScheduleLabel(null)).toBe("");
   });
});

describe("ScheduleTaskListComponent - display (#85261)", () => {
   beforeEach(() => resetMocks());
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => document.body.classList.remove("viz-shell"));
   afterEach(() => lastRenderedFixture?.destroy());

   async function renderWithTasks(...tasks: ReturnType<typeof makeTask>[]) {
      const {comp, fixture} = await renderScheduleTaskList();
      comp.initTaskList(makeTaskList(tasks));
      fixture.detectChanges();
      return {comp, fixture, root: fixture.nativeElement as HTMLElement};
   }

   const status = (lastRunStatus: string) =>
      ({lastRunStatus, nextRunStatus: "", lastRunStart: 1, lastRunEnd: 0, nextRunStart: 0,
        cleanMessage: "", errorMessage: null});

   it("never shows TimeCondition in the Schedule column and keeps the full text as title", async () => {
      const full = "TimeCondition: every day at 01:30AM(UTC)";
      const {root} = await renderWithTasks(makeTask({schedule: full}));
      const cell = root.querySelector<HTMLElement>("td.schedule-container");

      expect(cell.textContent).not.toContain("TimeCondition");
      expect(cell.textContent.trim()).toBe("every day at 01:30AM(UTC)");
      expect(cell.getAttribute("title")).toBe(full);
   });

   function fakeWindow() {
      const doc = document.implementation.createHTMLDocument("");
      const win = {document: doc, close: vi.fn()} as any;
      vi.spyOn(window, "open").mockReturnValue(win);
      return {doc, win};
   }

   const failed = () => makeTask({
      label: "Task A",
      status: {...status("Failed"), errorMessage: "The task failed"}
   });

   it("modern: the error window has a heading, the page colours and a working Close", async () => {
      document.body.classList.add("viz-shell");
      document.body.style.backgroundColor = "rgb(18, 20, 24)";
      document.body.style.color = "rgb(230, 232, 236)";
      const {comp} = await renderWithTasks(failed());
      const {doc, win} = fakeWindow();

      comp.openError(comp.tasks[0]);

      expect(doc.querySelector("h1").textContent).toContain("Task A");
      expect(doc.body.textContent).toContain("The task failed");
      expect(doc.body.style.backgroundColor).toBe("rgb(18, 20, 24)");
      expect(doc.body.style.color).toBe("rgb(230, 232, 236)");
      doc.querySelector("button").click();
      expect(win.close).toHaveBeenCalled();
      document.body.style.backgroundColor = "";
      document.body.style.color = "";
   });

   it("classic: the error window is written as before", async () => {
      const {comp} = await renderWithTasks(failed());
      const {doc} = fakeWindow();

      comp.openError(comp.tasks[0]);

      expect(Array.from(doc.querySelectorAll("title")).map(t => t.textContent))
         .toContain("Error for Task A");
      expect(doc.querySelector("button")).toBeNull();
      expect((doc.body.firstElementChild as any).innerText).toBe("The task failed");
   });
});
