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
import { throwError } from "rxjs";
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

// Bug #85245, a new task the user never saved is removed again when the editor is left
describe("ScheduleTaskEditorComponent (portal) unsaved new task", () => {
   function create(newTask: boolean, postResult: any = { subscribe: vi.fn() }) {
      const post = vi.fn().mockReturnValue(postResult);
      const navigate = vi.fn();
      const editor = new ScheduleTaskEditorComponent(
         { post } as any, { navigate } as any, {} as any, null, new UntypedFormBuilder(), null,
         null, null);
      editor.model = { name: "admin:Task1", label: "Task1" } as any;
      editor.newTask = newTask;
      (editor as any).notifications = { success: vi.fn() };
      (editor as any).originalModel = {};
      return { editor, post, navigate };
   }

   it("removes the placeholder task once on destroy", () => {
      const { editor, post } = create(true);
      editor.ngOnDestroy();
      editor.ngOnDestroy();

      expect(post).toHaveBeenCalledTimes(1);
      expect(post.mock.calls[0][0]).toContain("remove");
      expect(post.mock.calls[0][1][0].name).toBe("admin:Task1");
   });

   it("keeps the task once it was saved, and drops newTask from the address", () => {
      const { editor, post, navigate } = create(true);
      editor.saveSuccess();
      editor.ngOnDestroy();

      expect(post).not.toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith([], expect.objectContaining({
         queryParams: { newTask: null }, queryParamsHandling: "merge", replaceUrl: true }));
   });

   it("a reload after the save opens the task without newTask, so Close removes nothing", () => {
      // the address no longer carries newTask, so a new editor instance reads newTask=false
      const { editor, post } = create(false);
      editor.ngOnDestroy();

      expect(post).not.toHaveBeenCalled();
   });

   it("does not touch the address when saving an existing task", () => {
      const { editor, navigate } = create(false);
      editor.saveSuccess();

      expect(navigate).not.toHaveBeenCalled();
   });

   it("never removes an existing task", () => {
      const { editor, post } = create(false);
      editor.ngOnDestroy();

      expect(post).not.toHaveBeenCalled();
   });

   it("ignores a failed removal and does not retry", () => {
      const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
      const { editor, post } = create(true, throwError(() => new Error("boom")));

      expect(() => editor.ngOnDestroy()).not.toThrow();
      editor.ngOnDestroy();
      expect(post).toHaveBeenCalledTimes(1);
      expect(warn).toHaveBeenCalledTimes(1);
      warn.mockRestore();
   });
});
