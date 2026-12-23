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
import {
  Component,
  EventEmitter,
  Input, OnChanges,
  OnInit,
  Output,
  SimpleChanges,
  AfterViewInit,
  ViewChild,
  ElementRef
} from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EditTaskFolderDialogModel } from "../../../../../../../em/src/app/settings/schedule/model/edit-task-folder-dialog-model";
import { HttpClient } from "@angular/common/http";
import { Tool } from "../../../../../../../shared/util/tool";
import { CheckDuplicateResponse } from "../../../data/commands/check-duplicate-response";
import { FormValidators } from "../../../../../../../shared/util/form-validators";
import { ModalHeaderComponent } from "../../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../../common/util/gui-tool";


const TASK_FOLDER_CHECK_DUPLICATE_URI: string = "../api/portal/schedule/rename/checkDuplicate";

@Component({
    selector: "c-edit-task-folder-dialog",
    templateUrl: "./edit-task-folder-dialog.component.html",
    styleUrls: ["./edit-task-folder-dialog.component.scss"],
    imports: [FormsModule, ReactiveFormsModule, ModalHeaderComponent]
})
export class EditTaskFolderDialog implements OnInit, OnChanges, AfterViewInit {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

  @Input() model: EditTaskFolderDialogModel;
  @Output() onCommit = new EventEmitter<EditTaskFolderDialogModel>();
  @Output() onCancel = new EventEmitter<string>();
  @ViewChild("inputFocus") inputFocus: ElementRef;
  oldModel: EditTaskFolderDialogModel;
  form: UntypedFormGroup;
  duplicate: boolean = false;
  unchanged: boolean = false;

  constructor(private http: HttpClient) {}

  ngOnChanges(changes: SimpleChanges) {
    this.initFormControl();
  }

  ngOnInit() {
    this.oldModel = Tool.clone(this.model);
    this.initFormControl();
  }

  ngAfterViewInit() {
     this.inputFocus.nativeElement.focus();
  }

  private initFormControl() {
    this.form = new UntypedFormGroup({
      "folderName": new UntypedFormControl(this.model.folderName,
         [FormValidators.required, FormValidators.invalidTaskName])
    });

    this.form.get("folderName").valueChanges.subscribe(() => {
      this.duplicate = false;
      this.unchanged = false;
    });
  }

  /**
   * The modern look's one line of text for the footer: why OK is off, or what OK answered. Shown as plain
   * muted text, so an empty field may carry it before it is touched. The duplicate and unchanged answers
   * come back from OK and show at once.
   */
  get reasonMessage(): string {
    const errors = this.form?.controls["folderName"]?.errors;

    if(errors?.required) {
      return "_#(js:viewer.nameValid)";
    }

    if(errors?.invalidTaskName) {
      return "_#(js:schedule.task.name.invalid)";
    }

    if(this.duplicate) {
      return "_#(js:Duplicate Name)";
    }

    return this.unchanged ? "_#(js:Name is unchanged)" : null;
  }

  /** The modern look's red field: an empty required field waits until it is touched or edited. */
  get fieldMessage(): string {
    const control = this.form?.controls["folderName"];

    if(control?.errors?.required && !control.dirty && !control.touched) {
      return null;
    }

    return this.reasonMessage;
  }

  ok(): void {
    if(this.form.invalid) {
      return;
    }

    this.model.folderName = this.form.get("folderName").value;

    if(this.model.folderName == this.oldModel.folderName &&
       this.model.owner == this.oldModel.owner)
    {
      this.unchanged = true;
      return;
    }

    this.http.post<CheckDuplicateResponse>(TASK_FOLDER_CHECK_DUPLICATE_URI, this.model)
       .subscribe(res => {
         if(res.duplicate) {
           this.duplicate = true;
         }
         else {
           this.onCommit.emit(this.model);
         }
       });
  }

  cancel(): void {
    this.onCancel.emit("cancel");
  }
}
