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
   ElementRef,
   EventEmitter,
   OnInit,
   Output,
   TemplateRef,
   ViewChild
} from "@angular/core";
import { HttpResponse } from "@angular/common/http";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { update } from "lodash";
import { ModelService } from "../../widget/services/model.service";
import { PreferencesDialogModel } from "./preferences-dialog-model";
import { Tool } from "../../../../../shared/util/tool";
import { UntypedFormControl, ValidationErrors, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { FileTypes } from "../../common/data/file-types";
import { ComponentTool } from "../../common/util/component-tool";
import { ChangePasswordDialog } from "./change-password-dialog.component";
import { DialogButtonsDirective } from "../../widget/standard-dialog/dialog-buttons.directive";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { DefaultFocusDirective } from "../../widget/directive/default-focus.directive";

import { DialogContentDirective } from "../../widget/standard-dialog/dialog-content.directive";
import { StandardDialogComponent } from "../../widget/standard-dialog/standard-dialog.component";

const PREFERENCES_DIALOG_MODEL_URI: string = "../api/portal/preferences-dialog-model";

@Component({
    selector: "preferences-dialog",
    templateUrl: "preferences-dialog.component.html",
    styleUrls: ["preferences-dialog.component.scss"],
    imports: [StandardDialogComponent, DialogContentDirective, FormsModule, DefaultFocusDirective, ReactiveFormsModule, EnterClickDirective, DialogButtonsDirective, ChangePasswordDialog]
})
export class PreferencesDialog implements OnInit {
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @ViewChild("changePasswordDialog") changePasswordDialog: TemplateRef<any>;
   @ViewChild("historyBarInput") historyBarInput: ElementRef<HTMLInputElement>;
   model: PreferencesDialogModel;
   emailControl: UntypedFormControl;
   isButtonEnabled: boolean = false;
   // the Appearance as loaded, so OK sends a choice only when the user changed it
   initialAppearance: "default" | "light" | "dark" | null = null;

   constructor(private modalService: NgbModal,
               private modelService: ModelService)
   {
   }

   ngOnInit(): void {
      this.modelService.getModel(PREFERENCES_DIALOG_MODEL_URI).subscribe(
         (data) => {
            this.model = <PreferencesDialogModel>data;
            this.initialAppearance = this.model.shellAppearance ?? null;

            if(this.model.disable) {
               this.emailControl.disable();
            }

            // the Email field takes the focus when it is there, otherwise the first field does
            if(this.model.emailHidden) {
               setTimeout(() => this.historyBarInput?.nativeElement.focus());
            }
         },
         (error) => {
            this.closeDialog();
         }
      );

      this.emailControl = new UntypedFormControl(null,
         [FormValidators.emailList(), FormValidators.duplicateTokens()]);
   }

   closeDialog(): void {
      this.onCancel.emit("cancel");
   }

   okClicked(): void {
      // null means "no change" to the server, so an untouched, locked or hidden row keeps the stored choice
      const model: PreferencesDialogModel = {
         ...this.model,
         shellAppearance: this.appearanceChanged() ? this.model.shellAppearance : null
      };

      this.modelService.sendModel<PreferencesDialogModel>(PREFERENCES_DIALOG_MODEL_URI, model).subscribe(
         (response: HttpResponse<PreferencesDialogModel>) => {
            this.onCommit.emit("ok");
            const shellDark = response?.body?.shellDark;

            // the server renders the shell class on <html> and on every framed viewer page, so only a
            // reload shows the new mode everywhere (the response echoes the other fields as sent)
            if(this.model.shellAppearanceVisible && typeof shellDark === "boolean" &&
               shellDark !== PreferencesDialog.isShellDark())
            {
               this.reloadPortal();
            }
         },
         (error) => {
            if(!!error && error.message) {
               ComponentTool.showMessageDialog(this.modalService, "_#(js:Error)", error.message);
            }
         }
      );
   }

   changePasswordClicked(): void {
      this.modalService.open(this.changePasswordDialog).result.then(
         () => {
         },
         () => {
         });
   }

   isValid(): boolean {
      return this.emailControl && this.emailControl.valid;
   }

   updateOkState(): boolean {
      this.isButtonEnabled = true;
      return this.isButtonEnabled;
   }

   /**
    * Check the email format when the value is not null
    */
   emailFormatIfNotNull(control: UntypedFormControl): ValidationErrors {
      if(!control.value) {
         return null;
      }

      return FormValidators.emailSpecialCharacters(control) != null ?
         {emailFormatIfNotNull: true} : null;
   }

   disableForSSO(): boolean {
      return this.model.disable;
   }

   protected readonly update = update;

   /**
    * Whether OK will reload the portal: the row is offered and not locked, and the pending choice
    * resolves to a mode other than the one the page shows.
    */
   appearanceWillReload(): boolean {
      if(!this.model?.shellAppearanceVisible || this.model.shellAppearanceLocked) {
         return false;
      }

      const pending = this.model.shellAppearance;

      if(pending !== "default" && pending !== "light" && pending !== "dark") {
         return false;
      }

      const dark = pending === "dark" || pending === "default" && !!this.model.shellDefaultDark;
      return dark !== PreferencesDialog.isShellDark();
   }

   /**
    * Reloads the portal in the saved mode. A URL that opened this dialog (?openDialog=preferences)
    * is replaced by the same URL without that parameter, so the reload does not reopen the dialog.
    */
   protected reloadPortal(): void {
      const url = new URL(window.location.href);

      if(url.searchParams.has("openDialog")) {
         url.searchParams.delete("openDialog");
         window.location.replace(url.toString());
      }
      else {
         window.location.reload();
      }
   }

   private appearanceChanged(): boolean {
      return !!this.model.shellAppearanceVisible && !this.model.shellAppearanceLocked &&
         this.model.shellAppearance != null && this.model.shellAppearance !== this.initialAppearance;
   }

   private static isShellDark(): boolean {
      return document.documentElement.classList.contains("shell-dark");
   }
}
