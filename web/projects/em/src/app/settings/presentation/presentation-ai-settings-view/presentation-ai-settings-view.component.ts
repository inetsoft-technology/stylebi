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
import { MatFormField, MatLabel, MatHint } from "@angular/material/form-field";
import { FormsModule, ReactiveFormsModule, UntypedFormControl } from "@angular/forms";
import { MatCheckbox } from "@angular/material/checkbox";
import { MatCard, MatCardTitle, MatCardContent } from "@angular/material/card";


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
    imports: [MatCard, MatCardTitle, MatCardContent, MatCheckbox, FormsModule, ReactiveFormsModule, MatFormField, MatLabel, MatInput, MatHint]
})
export class PresentationAISettingsViewComponent {
   @Output() modelChanged = new EventEmitter<PresentationSettingsChanges>();
   passwordControl = new UntypedFormControl("");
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
      this.passwordControl.reset(this.initialPassword);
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

   /** Whether a stored password will be removed: it was stored and the field is now empty. */
   get passwordRemoved(): boolean {
      return !!this.model?.wizEventsRedisPasswordSet && !this.passwordControl.value;
   }

   /** Whether a URL is set while no password is stored or entered. */
   get passwordMissing(): boolean {
      return !!this.model?.wizEventsRedisUrl?.trim() && !this.passwordControl.value &&
         !this.passwordRemoved;
   }

   /**
    * Selects the untouched placeholder when the field gets the focus, so that the first keystroke
    * replaces all of it instead of editing the placeholder into a new password.
    */
   selectPlaceholder(event: Event): void {
      if(this.initialPassword !== "" && this.passwordControl.value === this.initialPassword) {
         (event.target as HTMLInputElement).select();
      }
   }

   emitModel(): void {
      if(this.wizEventsVisible) {
         this.applyPassword();
      }

      this.modelChanged.emit({
         model: this.model,
         modelType: PresentationSettingsType.AI_SETTINGS_MODEL,
         valid: true
      });
   }

   /**
    * Writes the password field into the model. An untouched password goes back as it came (the
    * server treats the placeholder as "keep"), a typed one is sent, and an emptied field clears
    * a stored password.
    */
   private applyPassword(): void {
      const password: string = this.passwordControl.value ?? "";
      this.model.wizEventsRedisPassword = password;

      if(password === "" && this.model.wizEventsRedisPasswordSet) {
         this.model.wizEventsRedisPasswordClear = true;
      }
      else {
         delete this.model.wizEventsRedisPasswordClear;
      }
   }
}
