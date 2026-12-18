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
   Input,
   Output,
   EventEmitter,
   SimpleChanges,
   ChangeDetectionStrategy,
   OnInit,
   OnChanges, ChangeDetectorRef, NgZone
} from "@angular/core";
import { UntypedFormControl, ValidatorFn, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { HttpErrorResponse } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { Observable } from "rxjs";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { ComponentTool } from "../../../common/util/component-tool";

import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

export interface NameDescResult {
   name: string;
   description: string;
}

export interface ValidatorMessageInfo {
   validatorName: string;
   message: string;
}
@Component({
    selector: "input-name-desc-dialog",
    templateUrl: "input-name-desc-dialog.component.html",
    styleUrls: ["input-name-desc-dialog.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ModalHeaderComponent, EnterSubmitDirective, FormsModule, DefaultFocusDirective, ReactiveFormsModule]
})
export class InputNameDescDialog implements OnChanges, OnInit {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() validators: ValidatorFn[] = [
      FormValidators.required
   ];
   @Input() validatorMessages: ValidatorMessageInfo[] = [
      {validatorName: "required", message: "_#(js:viewer.nameValid)"},
      {validatorName: "pattern", message: "_#(js:data.databases.enterValidName)"}
   ];
   @Input() namePattern: RegExp;
   @Input() title: string = "_#(js:Input)";
   @Input() label: string = "_#(js:Name)";
   @Input() value: string;
   @Input() descLabel: string = "_#(js:Description)";
   @Input() description: string = "";
   @Input() introTitle: string = "";
   @Input() introMessage: string = "";
   @Input() hasDuplicateCheck: (string) => Observable<boolean>;
   @Input() duplicateMessage: string = "_#(js:Duplicate Name)";
   @Input() helpLinkKey: string;
   @Output() onCommit = new EventEmitter<NameDescResult>();
   @Output() onCancel = new EventEmitter<string>();
   control: UntypedFormControl;

   formValid = () => !!this.control && !this.control.errors;
   constructor(private zone: NgZone,
               private modalService: NgbModal,
               private changeDetectorRef: ChangeDetectorRef)
   {
   }

   ngOnChanges(changes: SimpleChanges) {
      this.initFormControl();
   }

   ngOnInit() {
      this.initFormControl();
   }

   private initFormControl() {
      this.control = new UntypedFormControl(this.value, this.validators);
   }

   ok(): void {
      if(!!this.hasDuplicateCheck && this.value != this.control.value.trim()) {
         this.hasDuplicateCheck(this.control.value).subscribe(
            (duplicate: boolean) => {
               if(duplicate) {
                  this.zone.run(() => {
                     this.changeDetectorRef.detach();
                     ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)",
                        this.duplicateMessage).then(() =>
                     {
                        this.changeDetectorRef.reattach();
                     });
                  });
               }
               else {
                  this.onCommit.emit({
                     name: this.control.value,
                     description: this.description
                  });
               }
            },
            (error: HttpErrorResponse) => {
               this.zone.run(() => {
                  const message = error?.status === 403
                     ? "_#(js:data.datasets.unauthorized)"
                     : "_#(js:internal.error)";
                  this.changeDetectorRef.detach();
                  ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)", message).then(() => {
                     this.changeDetectorRef.reattach();
                     this.onCancel.emit("cancel");
                  });
               });
            }
         );
      }
      else {
         this.onCommit.emit({
            name: this.control.value,
            description: this.description
         });
      }
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }

   get errorMessage(): string {
      for(let msgInfo of this.validatorMessages) {
         if(this.control.errors && this.control.errors[msgInfo.validatorName]) {
            return msgInfo.message;
         }
      }

      return null;
   }
}
