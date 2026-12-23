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
import { AbstractControl, FormArray, FormGroup } from "@angular/forms";

/**
 * The modern look's footer line of the task editor pages: the first reason Save is disabled, as true
 * text. The Name field is checked first (it sits on top of the page), then the pane's own fields in
 * the order they were declared, then the nested groups (the accordion's "action" group).
 */
export function taskNameReason(parentForm: AbstractControl): string | null {
   const errors = (<FormGroup> parentForm)?.controls?.["name"]?.errors;

   if(errors?.["required"]) {
      return "_#(js:viewer.nameValid)";
   }

   if(errors?.["invalidTaskName"]) {
      return "_#(js:schedule.task.name.invalid)";
   }

   return errors ? "_#(js:schedule.page.fixFields)" : null;
}

/** Name of the first enabled, invalid leaf control of a group, or null. */
export function firstInvalidControl(group: AbstractControl, skip: string[] = []): string | null {
   if(!group || group.valid) {
      return null;
   }

   let children: { [key: string]: AbstractControl } = null;

   if(group instanceof FormGroup) {
      children = group.controls;
   }
   else if(group instanceof FormArray) {
      children = {};
      group.controls.forEach((control, i) => children[String(i)] = control);
   }

   if(!children) {
      return null;
   }

   for(const key of Object.keys(children)) {
      if(skip.indexOf(key) >= 0 || children[key].valid) {
         continue;
      }

      return firstInvalidControl(children[key]) || key;
   }

   return null;
}

/**
 * The reason line of a pane whose Save is disabled.
 * @param parentForm  the editor form (Name and the groups the panes add)
 * @param form        the pane's own form
 * @param labels      control name to the visible label of the field
 */
export function paneFooterReason(parentForm: AbstractControl, form: AbstractControl,
                                 labels: { [control: string]: string } = {}): string | null
{
   const name = taskNameReason(parentForm);

   if(name) {
      return name;
   }

   const own = firstInvalidControl(form);

   if(own) {
      return labels[own] ? "_#(js:schedule.page.fixField) " + labels[own]
         : "_#(js:schedule.page.fixFields)";
   }

   return parentForm?.invalid || form?.invalid ? "_#(js:schedule.page.fixFields)" : null;
}
