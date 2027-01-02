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
import { UntypedFormBuilder } from "@angular/forms";
import { describe, expect, it, vi } from "vitest";
import { ScheduleTaskEditorComponent } from "./schedule-task-editor.component";

// Bug #77856, a task name made only of whitespace is required, like an empty one
describe("ScheduleTaskEditorComponent (portal) task name", () => {
   function create(): ScheduleTaskEditorComponent {
      const editor = new ScheduleTaskEditorComponent(
         null, null, null, null, new UntypedFormBuilder(), null, null, null);
      editor.model = { label: "Task" } as any;
      return editor;
   }

   it.each(["", " ", "   "])("rejects %j as required", (name) => {
      const editor = create();
      const control = editor.form.get("name");
      control.setValue(name);

      expect(control.errors).toEqual({ required: true });
      expect(editor.form.valid).toBe(false);
   });

   it.each(["Task", " a", "a "])("accepts %j", (name) => {
      const editor = create();
      editor.form.get("name").setValue(name);

      expect(editor.form.valid).toBe(true);
      // the name is saved as typed, not trimmed
      expect(editor.model.label).toBe(name);
   });
});

// Bug #85245, a new task is not stored on the server until its first save
describe("ScheduleTaskEditorComponent (portal) new task after a save", () => {
   function create(newTask: boolean) {
      const navigate = vi.fn();
      const editor = new ScheduleTaskEditorComponent(
         null, { navigate } as any, {} as any, null, new UntypedFormBuilder(), null, null, null);
      editor.model = { name: "admin:Task1", label: "Task1" } as any;
      editor.newTask = newTask;
      (editor as any).notifications = { success: vi.fn() };
      return { editor, navigate };
   }

   it("drops newTask from the address, so a reload opens the saved task", () => {
      const { editor, navigate } = create(true);
      editor.saveSuccess();

      expect(navigate).toHaveBeenCalledWith([], expect.objectContaining({
         queryParams: { newTask: null }, queryParamsHandling: "merge", replaceUrl: true }));
   });

   it("does not touch the address when saving an existing task", () => {
      const { editor, navigate } = create(false);
      editor.saveSuccess();

      expect(navigate).not.toHaveBeenCalled();
   });
});
