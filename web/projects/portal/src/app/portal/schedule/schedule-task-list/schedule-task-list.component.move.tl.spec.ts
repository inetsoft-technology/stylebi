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
 * ScheduleTaskListComponent - the Move button in the tree view (#85248): the root folder is the
 * implicit current folder, so Move works as soon as a task is ticked.
 */

import { fireEvent } from "@testing-library/angular";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
   lastRenderedFixture,
   makeTask,
   makeTaskList,
   makeTreeNode,
   renderScheduleTaskList,
   resetMocks,
} from "./schedule-task-list.test-helpers";

describe("ScheduleTaskListComponent - Move button (#85248)", () => {
   beforeEach(() => resetMocks());
   afterEach(() => vi.restoreAllMocks());
   afterEach(() => lastRenderedFixture?.destroy());

   async function renderTree() {
      const {comp, fixture} = await renderScheduleTaskList();
      comp.showTasksAsList = false;
      comp.rootNode = makeTreeNode("Tasks", "/");
      comp.selectedNodes = [];
      comp.initTaskList(makeTaskList([makeTask({name: "A", label: "Task A"})]));
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const move = () => Array.from(root.querySelectorAll<HTMLButtonElement>(
         ".schedule-task-list-header__actions button"))
         .find(b => b.textContent.includes("_#(Move)"));
      return {comp, fixture, root, move};
   }

   it("is disabled until a task is ticked", async () => {
      const {move} = await renderTree();

      expect(move().disabled).toBe(true);
   });

   it("is enabled when a task is ticked and no folder was clicked", async () => {
      const {comp, fixture, move} = await renderTree();

      comp.selectedItems = ["A"];
      fixture.detectChanges();

      expect(comp.parentFolder?.path).toBe("/");
      expect(move().disabled).toBe(false);
   });

   it("stays disabled in the list view, which has no folders", async () => {
      const {comp, fixture, move} = await renderTree();

      comp.showTasksAsList = true;
      comp.selectedItems = ["A"];
      fixture.detectChanges();

      expect(move().disabled).toBe(true);
   });
});
