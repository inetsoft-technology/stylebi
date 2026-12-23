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
import { injectTitleCaps } from "./rich-title-capabilities";
import { findingText } from "./rich-title-checks";
import { RichTitleDraft } from "./rich-title-draft";

@Component({
   selector: "rich-title-title-pane",
   templateUrl: "rich-title-title-pane.component.html",
   styleUrls: ["rich-title-groups.scss", "rich-title-warning-line.scss", "rich-title-title-pane.component.scss"]
})
export class RichTitleTitlePane {
   @Input() draft: RichTitleDraft;
   // the generated sentence, shown while the field is empty
   @Input() spoken: string | null = null;
   // "" is a failure with no message
   @Input() altTextError: string | null = null;
   @Output() changed = new EventEmitter<void>();

   private readonly titleCaps = injectTitleCaps();

   get errorText(): string | null {
      return this.altTextError == null ? null : findingText(
         { kind: "SCRIPT", field: "VALUE", message: this.altTextError }, this.titleCaps(), false);
   }

   setAltText(text: string): void {
      this.draft.altText = text == null || text.trim() === "" ? null : text;
      this.changed.emit();
   }
}
