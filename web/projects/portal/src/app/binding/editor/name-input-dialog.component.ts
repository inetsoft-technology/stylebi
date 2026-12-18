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
import { Component, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";

import { DefaultFocusDirective } from "../../widget/directive/default-focus.directive";
import { BlockMouseDirective } from "../../widget/mouse-event/block-mouse.directive";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "name-input-dialog",
    templateUrl: "name-input-dialog.component.html",
    imports: [
    BlockMouseDirective,
    FormsModule,
    ReactiveFormsModule,
    DefaultFocusDirective
]
})
export class NameInputDialog implements OnInit {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() title: string = "_#(js:Input Name)";
   @Input() existedNames: string[];
   @Input() inputName: string;
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   form: UntypedFormGroup;

   ngOnInit(): void {
      this.initForm();
   }

   initForm() {
      this.form = new UntypedFormGroup({
         name: new UntypedFormControl(null, [Validators.required,
            FormValidators.exists(this.existedNames, {trimSurroundingWhitespace: true})])
      });
   }

   okClicked(evt: MouseEvent): void {
      evt.stopPropagation();
      this.onCommit.emit(this.inputName);
   }

   cancelClicked(evt: MouseEvent): void {
      evt.stopPropagation();
      this.onCancel.emit("cancel");
   }
}
