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
 * ScheduleTaskListComponent - keyboard reach and names of the row actions, the collapse handle,
 * the checkboxes and the error status (#84938).
 */

import { fireEvent } from "@testing-library/angular";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
   lastRenderedFixture,
   makeTask,
   makeTaskList,
   renderScheduleTaskList,
   resetMocks,
} from "./schedule-task-list.test-helpers";

describe("ScheduleTaskListComponent - keyboard (#84938)", () => {
   beforeEach(() => resetMocks());
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => lastRenderedFixture?.destroy());

   async function renderWithTasks(...tasks: ReturnType<typeof makeTask>[]) {
      const {comp, fixture} = await renderScheduleTaskList();
      comp.initTaskList(makeTaskList(tasks));
      fixture.detectChanges();
      return {comp, fixture, root: fixture.nativeElement as HTMLElement};
   }

   it("renders the four row actions as named buttons", async () => {
      const {root} = await renderWithTasks(makeTask({name: "A", label: "Task A", enabled: true}));
      const buttons = Array.from(root.querySelectorAll<HTMLButtonElement>(
         "td.actiones-container button.schedule-button"));

      expect(buttons).toHaveLength(4);
      expect(buttons.every(b => b.type === "button")).toBe(true);
      expect(buttons.map(b => b.getAttribute("aria-label")))
         .toEqual(["_#(Edit)", "_#(Run Now)", "_#(Stop Now)", "_#(Disable)"]);
      // an idle task's Stop Now says why it is unavailable instead
      expect(buttons.map(b => b.title)).toEqual(
         ["_#(Edit)", "_#(Run Now)", "_#(js:schedule.task.stopNotRunning)", "_#(Disable)"]);
   });

   it("names the Enable button for a disabled task", async () => {
      const {root} = await renderWithTasks(makeTask({name: "A", label: "Task A", enabled: false}));
      const toggle = root.querySelectorAll<HTMLButtonElement>("td.actiones-container button")[3];

      expect(toggle.getAttribute("aria-label")).toBe("_#(Enable)");
   });

   it("runs a task when its button is clicked", async () => {
      const {comp, root} = await renderWithTasks(makeTask({name: "A", label: "Task A"}));
      const run = vi.spyOn(comp, "runTask").mockImplementation(() => {});

      fireEvent.click(root.querySelectorAll<HTMLButtonElement>("td.actiones-container button")[1]);

      expect(run).toHaveBeenCalledTimes(1);
   });

   it("does not toggle a task that cannot be changed and marks the button aria-disabled", async () => {
      const {comp, root} = await renderWithTasks(
         makeTask({name: "A", label: "Task A", editable: false, removable: false, canDelete: false}));
      const toggle = root.querySelectorAll<HTMLButtonElement>("td.actiones-container button")[3];
      const spy = vi.spyOn(comp, "disableTask").mockImplementation(() => {});

      expect(toggle.getAttribute("aria-disabled")).toBe("true");
      fireEvent.click(toggle);
      expect(spy).not.toHaveBeenCalled();
   });

   it("makes the collapse handle a named button with aria-expanded", async () => {
      const {comp, fixture, root} = await renderWithTasks();
      const handle = root.querySelector<HTMLButtonElement>("button.collapse-pane-button");

      expect(handle).toBeTruthy();
      expect(handle.type).toBe("button");
      expect(handle.getAttribute("aria-label")).toBe("_#(Show as Tree)");
      expect(handle.getAttribute("aria-expanded")).toBe("false");

      comp.showTasksAsList = false;
      fixture.detectChanges();
      expect(handle.getAttribute("aria-label")).toBe("_#(Show as List)");
      expect(handle.getAttribute("aria-expanded")).toBe("true");
   });

   it("names the select-all and row checkboxes", async () => {
      const ctx = await renderWithTasks(makeTask({name: "A", label: "Task A"}));
      const {root} = ctx;

      expect(root.querySelector("thead input[type=checkbox]").getAttribute("aria-label"))
         .toBe("_#(Select All)");
      // the test catalog does not substitute {0}, so check the call itself
      const {comp} = ctx;
      expect(comp.getSelectTaskLabel(makeTask({label: "Task A"}))).toContain("Select");
      expect(root.querySelector("tbody input[type=checkbox]").getAttribute("aria-label"))
         .toBe(comp.getSelectTaskLabel(comp.tasks[0]));
   });

   it("opens the error message from a status button", async () => {
      const {comp, root} = await renderWithTasks(makeTask({
         name: "A", label: "Task A",
         status: {lastRunStatus: "FAILED", errorMessage: "boom"} as any,
      }));
      const open = vi.spyOn(comp, "openError").mockImplementation(() => {});
      const status = root.querySelector<HTMLButtonElement>("td.status-container button");

      expect(status.type).toBe("button");
      expect(status.textContent.trim()).toBe("FAILED");
      fireEvent.click(status);
      expect(open).toHaveBeenCalledTimes(1);
   });
});

describe("ScheduleTaskListComponent - sortable headers (#85255)", () => {
   beforeEach(() => resetMocks());
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => lastRenderedFixture?.destroy());

   async function render() {
      const {comp, fixture} = await renderScheduleTaskList();
      comp.initTaskList(makeTaskList([
         makeTask({name: "B", label: "b task", owner: {name: "u", orgID: "o"}}),
         makeTask({name: "A", label: "a task", owner: {name: "u", orgID: "o"}})],
         {showOwners: true}));
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const headers = Array.from(root.querySelectorAll<HTMLElement>("thead th[sortColumn]"));
      return {comp, fixture, root, headers};
   }

   it("makes every sortable header a Tab stop with aria-sort none", async () => {
      const {headers} = await render();

      expect(headers).toHaveLength(6);
      expect(headers.every(h => h.getAttribute("tabindex") === "0")).toBe(true);
      expect(headers.every(h => h.getAttribute("aria-sort") === "none")).toBe(true);
   });

   it("sorts on Enter and Space, reverses on the second press, one aria-sort at a time", async () => {
      const {comp, fixture, headers} = await render();
      const press = (el: HTMLElement, key: string) => {
         const e = new KeyboardEvent("keydown", {key, bubbles: true, cancelable: true});
         el.dispatchEvent(e);
         fixture.detectChanges();
         return e;
      };

      expect(press(headers[0], "Enter").defaultPrevented).toBe(true);
      expect(comp.tasks.map(t => t.label)).toEqual(["a task", "b task"]);
      expect(press(headers[0], " ").defaultPrevented).toBe(true);
      expect(comp.tasks.map(t => t.label)).toEqual(["b task", "a task"]);
      expect(headers.map(h => h.getAttribute("aria-sort")))
         .toEqual(["descending", "none", "none", "none", "none", "none"]);

      press(headers[2], "Enter");
      expect(headers.filter(h => h.getAttribute("aria-sort") !== "none")).toHaveLength(1);
      expect(headers[2].getAttribute("aria-sort")).toBe("ascending");
   });
});
