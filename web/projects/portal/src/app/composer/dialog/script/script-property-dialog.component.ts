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
import { NgIf } from "@angular/common";
import { Component, EventEmitter, Input, Output, OnInit } from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";

import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import { GuiTool } from "../../../common/util/gui-tool";
@Component({
    selector: "script-property-dialog",
    templateUrl: "script-property-dialog.component.html",
    imports: [
        NgIf,
        ModalHeaderComponent,
        EnterSubmitDirective,
        FormsModule,
        ReactiveFormsModule, NumberStepperComponent]
})
export class ScriptPropertyDialogComponent implements OnInit{
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() comment: string;
   @Input() fontSize: number = 14;
   @Output() onCommit = new EventEmitter<{comment: string, size: number}>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   form: UntypedFormGroup;

   saveChanges(): void {
      this.onCommit.emit({
         comment: this.comment,
         size: this.form.get("fontSize").value
      });
   }

   cancelChanges(): void {
      this.onCancel.emit();
   }

   ngOnInit(): void {
      this.initForm();
   }

   initForm(): void {
      this.form = new UntypedFormGroup({
         fontSize: new UntypedFormControl(this.fontSize, [
            Validators.required,
            FormValidators.positiveNonZeroIntegerInRange,
         ]),
      });
   }
}
