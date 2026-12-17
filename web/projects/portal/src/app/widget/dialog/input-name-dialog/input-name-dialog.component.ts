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
   ViewChild,
   ElementRef,
   AfterViewInit,
   NgZone,
   ChangeDetectorRef,
   OnInit,
   OnChanges,
   OnDestroy
} from "@angular/core";
import { UntypedFormControl, ValidatorFn, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { HttpErrorResponse } from "@angular/common/http";
import { Observable, Subscription } from "rxjs";
import { ComponentTool } from "../../../common/util/component-tool";
import { GuiTool } from "../../../common/util/gui-tool";

import { EnterSubmitDirective } from "../../directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../modal-header/modal-header.component";

export interface ValidatorMessageInfo {
   validatorName: string;
   message: string;
}
@Component({
    selector: "input-name-dialog",
    templateUrl: "input-name-dialog.component.html",
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ModalHeaderComponent, EnterSubmitDirective, FormsModule, ReactiveFormsModule]
})
export class InputNameDialog implements OnChanges, OnInit, AfterViewInit, OnDestroy {
   @Input() validators: ValidatorFn[] = [
      FormValidators.required,
      FormValidators.alphanumericalCharacters,
   ];
   @Input() validatorMessages: ValidatorMessageInfo[] = [
      {validatorName: "required", message: "Name is required"},
      {validatorName: "alphanumericalCharacters", message: "Name must contain alphanumeric characters"}
   ];
   @Input() title: string = "Input";
   @Input() label: string = "Name";
   @Input() value: string;
   @Input() hasDuplicateCheck: (string) => Observable<boolean>;
   @Input() duplicateMessage: string = "_#(js:Duplicate Name)";
   @Input() helpLinkKey: string = "GroupingCrosstabHeaders";
   @Output() onCommit = new EventEmitter<string>();
   @Output() onCancel = new EventEmitter<string>();
   @ViewChild("input") input: ElementRef;

   control: UntypedFormControl;
   formValid = () => !!this.control && !this.control.errors;
   private duplicateCheckSubscription: Subscription;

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

   ngAfterViewInit() {
      this.input.nativeElement.focus();
      this.input.nativeElement.select();
   }

   private initFormControl() {
      this.control = new UntypedFormControl(this.value, this.validators);
   }

   ok(): void {
      let newName: string = this.control.value;
      // eslint-disable-next-line no-control-regex
      newName = newName.replace(/[\x00-\x1F\x7F]/g, "");

      if(!!this.hasDuplicateCheck && this.value != this.control.value.trim()) {
         this.duplicateCheckSubscription = this.hasDuplicateCheck(newName).subscribe(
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
                  this.onCommit.emit(newName);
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
         this.onCommit.emit(newName);
      }
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }

   ngOnDestroy(): void {
      this.duplicateCheckSubscription?.unsubscribe();
   }

   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   /**
    * The modern look's reason: the same message, but not while an empty field has not been touched yet
    * (a new name dialog opens empty, and shouldn't open already red). A prefilled invalid value, or
    * any edit, shows it at once.
    */
   get reasonMessage(): string {
      const message = this.errorMessage;
      return message && (this.control.dirty || this.control.touched || !!this.control.value)
         ? message : null;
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
