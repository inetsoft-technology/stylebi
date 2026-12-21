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
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { Searchable } from "../../../searchable";
import { ContextHelp } from "../../../context-help";
import { PresentationSettingsChanges } from "../presentation-settings-view/presentation-settings-view.component";
import { PresentationSettingsType } from "../presentation-settings-view/presentation-settings-type.enum";
import { PresentationAISettingsModel } from "./presentation-ai-settings-model";
import { MatInput } from "@angular/material/input";
import { MatFormField, MatLabel, MatHint, MatError } from "@angular/material/form-field";
import { FormsModule, ReactiveFormsModule, UntypedFormControl, UntypedFormGroup } from "@angular/forms";
import { FormValidators } from "../../../../../../shared/util/form-validators";
import { MatCheckbox } from "@angular/material/checkbox";
import { MatCard, MatCardTitle, MatCardContent } from "@angular/material/card";
import { ErrorStateMatcher } from "@angular/material/core";


@Searchable({
   route: "/settings/presentation/settings#ai-integration",
   title: "AI Integration",
   keywords: ["em.settings", "em.settings.ai", "em.settings.ai.assistant", "em.settings.ai.chatAppServerUrl"]
})
@ContextHelp({
   route: "/settings/presentation/settings#ai-integration",
   link: "EMPresentationAIIntegration"
})
@Component({
    selector: "em-presentation-ai-settings-view",
    templateUrl: "./presentation-ai-settings-view.component.html",
    styleUrls: ["./presentation-ai-settings-view.component.scss"],
    imports: [MatCard, MatCardTitle, MatCardContent, MatCheckbox, FormsModule, ReactiveFormsModule, MatFormField, MatLabel, MatInput, MatHint, MatError]
})
export class PresentationAISettingsViewComponent {
   @Output() modelChanged = new EventEmitter<PresentationSettingsChanges>();
   passwordForm: UntypedFormGroup = this.createPasswordForm("");
   passwordErrorMatcher: ErrorStateMatcher = {
      isErrorState: () => !!this.passwordForm.errors?.passwordsMatch
   };
   private _model: PresentationAISettingsModel;
   private initialPassword = "";

   /**
    * The page reloads the model after every save, so setting a model re-initialises the
    * password fields from it and no typed password outlives the model it was typed against.
    */
   @Input()
   get model(): PresentationAISettingsModel {
      return this._model;
   }

   set model(model: PresentationAISettingsModel) {
      this._model = model;
      this.initialPassword = model?.wizEventsRedisPassword ?? "";
      this.passwordForm.reset({ password: this.initialPassword, verifyPassword: this.initialPassword });
   }

   /**
    * Whether to show the wiz settings. Only a server with the wiz service reads and writes them,
    * and it always sends both keys (a missing URL as null); a community server sends neither, and
    * the page then shows only its own settings (wiz migration D33).
    */
   get wizSettingsVisible(): boolean {
      return !!this.model && "wizServiceUrl" in this.model;
   }

   /**
    * Whether to show the identity events Redis settings. A server that does not know them does
    * not send the URL key and the page shows nothing of them.
    */
   get wizEventsVisible(): boolean {
      return this.wizSettingsVisible && "wizEventsRedisUrl" in this.model;
   }

   /** Whether a URL is set while no password is stored or entered. */
   get passwordMissing(): boolean {
      return !!this.model?.wizEventsRedisUrl?.trim() && !this.passwordForm.value.password;
   }

   emitModel(): void {
      let valid = true;

      if(this.wizEventsVisible) {
         valid = this.applyPassword();
      }

      this.modelChanged.emit({
         model: this.model,
         modelType: PresentationSettingsType.AI_SETTINGS_MODEL,
         valid: valid
      });
   }

   /**
    * Writes the password fields into the model. An untouched password goes back as it came (the
    * server treats the placeholder as "keep"), a typed one must match the verify field, and two
    * emptied fields clear a stored password.
    *
    * @return false when the two fields do not match.
    */
   private applyPassword(): boolean {
      const password: string = this.passwordForm.value.password ?? "";
      const verify: string = this.passwordForm.value.verifyPassword ?? "";

      if(password !== verify) {
         return false;
      }

      this.model.wizEventsRedisPassword = password;

      if(password === "" && password !== this.initialPassword &&
         this.model.wizEventsRedisPasswordSet)
      {
         this.model.wizEventsRedisPasswordClear = true;
      }
      else {
         delete this.model.wizEventsRedisPasswordClear;
      }

      return true;
   }

   private createPasswordForm(password: string): UntypedFormGroup {
      return new UntypedFormGroup({
         password: new UntypedFormControl(password),
         verifyPassword: new UntypedFormControl(password)
      }, FormValidators.passwordsMatch("password", "verifyPassword"));
   }
}
