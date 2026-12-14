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
import { FormsModule } from "@angular/forms";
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
    imports: [MatCard, MatCardTitle, MatCardContent, MatCheckbox, FormsModule, MatFormField, MatLabel, MatInput, MatHint]
})
export class PresentationAISettingsViewComponent {
   @Input() model: PresentationAISettingsModel;
   @Output() modelChanged = new EventEmitter<PresentationSettingsChanges>();

   /**
    * Whether to show the wiz settings. Only a server with the wiz service reads and writes them,
    * and it always sends both keys (a missing URL as null); a community server sends neither, and
    * the page then shows only its own settings (wiz migration D33).
    */
   get wizSettingsVisible(): boolean {
      return !!this.model && "wizServiceUrl" in this.model;
   }

   emitModel(): void {
      this.modelChanged.emit({
         model: this.model,
         modelType: PresentationSettingsType.AI_SETTINGS_MODEL,
         valid: true
      });
   }
}
