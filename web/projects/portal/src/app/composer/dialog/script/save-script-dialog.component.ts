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
import { Component, EventEmitter, Input, NgZone, OnDestroy, OnInit, Output } from "@angular/core";
import { Subscription } from "rxjs";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { ComponentTool } from "../../../common/util/component-tool";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ModelService } from "../../../widget/services/model.service";
import { HttpClient } from "@angular/common/http";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { AssetEntry } from "../../../../../../shared/data/asset-entry";
import { SaveScriptDialogModel } from "../../data/script/save-script-dialog-model";
import { SaveLibraryDialogModelValidator } from "../../data/tablestyle/save-library-dialog-model-validator";
import { AssetTreeComponent } from "../../../widget/asset-tree/asset-tree.component";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { InputTrimDirective } from "../../../widget/directive/input-trim.directive";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

const SAVE_SCRIPT_DIALOG_VALIDATION_URI = "../api/composer/script/save-script-dialog/";
const CONFIRM_MESSAGE = {
   title: "_#(js:Confirm)",
   options: {"yes": "_#(js:Yes)", "no": "_#(js:No)"},
   optionsOnlyOk: {"ok": "_#(js:OK)"},
   optionsWithCancel: {"yes": "_#(js:Yes)", "no": "_#(js:No)", "cancel": "_#(js:Cancel)"}
};
@Component({
    selector: "save-script-dialog",
    templateUrl: "save-script-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    FormsModule,
    ReactiveFormsModule,
    InputTrimDirective,
    DefaultFocusDirective,
    AssetTreeComponent
]
})
export class SaveScriptDialog implements OnInit, OnDestroy {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() defaultFolder: AssetEntry;
   @Input() model: SaveScriptDialogModel;
   @Output() onCommit = new EventEmitter<SaveScriptDialogModel>();
   @Output() onCancel = new EventEmitter<string>();
   form: UntypedFormGroup;
   formValid = () => this.model.name && this.form && this.form.valid;
   private validateSubscription: Subscription;

   constructor(private zone: NgZone,
               private modalService: NgbModal,
               private modelService: ModelService,
               private http: HttpClient)
   {
   }

   cancelChanges(): void {
      this.onCancel.emit();
   }

   ngOnInit() {
      if(this.defaultFolder.path == "/" || this.defaultFolder.path == "Script Function") {
         this.defaultFolder.path = "/Script Function";
      }

      this.initForm();
   }

   initForm() {
      this.form = new UntypedFormGroup({
         name: new UntypedFormControl(this.model.name, [
            Validators.required,
            FormValidators.invalidJSFunctionName])});

      this.form.get("name").valueChanges.subscribe((val) => {
         if(this.model.name != val) {
            this.model.name = val;
         }
      });
   }

   ok(){
      this.validateSubscription = this.http.post<SaveLibraryDialogModelValidator>(
         SAVE_SCRIPT_DIALOG_VALIDATION_URI, this.model).subscribe((res) => {
         let validator: SaveLibraryDialogModelValidator = res;
         let promise = Promise.resolve(true);

         if(!!validator.permissionDenied) {
            ComponentTool.showMessageDialog(
               this.modalService, "_#(js:Error)", validator.permissionDenied);
            return;
         }

         if(!!validator.alreadyExists) {
            promise = promise.then(() => {
               return validator.allowOverwrite ?
                  ComponentTool.showConfirmDialog(this.modalService,
                     CONFIRM_MESSAGE.title, validator.alreadyExists,
                     CONFIRM_MESSAGE.options)
                  .then((buttonClicked) => buttonClicked === "yes") :
                  ComponentTool.showConfirmDialog(this.modalService,
                     "_#(js:Error)", "_#(js:agile.replet.duplicated)",
                     CONFIRM_MESSAGE.optionsOnlyOk).then(() => false);
            });
         }

         promise.then((confirmed) => {
            if(confirmed) {
               this.onCommit.emit(this.model);
            }
         });
      });
   }

   selectFolder(node: TreeNodeModel) {
      if(!node.leaf) {
         this.model.identifier = node.data.identifier;
      }
      else {
         this.model.identifier = node.data.identifier;
         this.model.name = node.label;
         this.form.get("name").setValue(node.label);
      }
   }

   enter() {
      this.zone.run(() => this.ok());
   }

   ngOnDestroy(): void {
      this.validateSubscription?.unsubscribe();
   }
}
