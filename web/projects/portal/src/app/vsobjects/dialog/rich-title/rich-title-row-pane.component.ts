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
import { FormsModule } from "@angular/forms";
import { NumberStepperComponent } from "../../../widget/number-stepper/number-stepper.component";
import { RichTitleDraft, RichTitleRowDraft } from "./rich-title-draft";

const DEFAULT_HEIGHT = 24;

@Component({
   selector: "rich-title-row-pane",
   templateUrl: "rich-title-row-pane.component.html",
   styleUrls: ["rich-title-groups.scss"],
   imports: [FormsModule, NumberStepperComponent]
})
export class RichTitleRowPane {
   @Input() draft: RichTitleDraft;
   @Input() row: number;
   @Output() changed = new EventEmitter<void>();
   @Output() deleteRow = new EventEmitter<number>();

   get rowDraft(): RichTitleRowDraft {
      return this.draft.rows[this.row];
   }

   get canDelete(): boolean {
      return this.draft.rows.length > 1;
   }

   setAuto(auto: boolean): void {
      this.rowDraft.height = auto ? 0 : DEFAULT_HEIGHT;
      this.changed.emit();
   }

   setHeight(height: number): void {
      this.rowDraft.height = height;
      this.changed.emit();
   }

   setVAlign(align: string): void {
      this.rowDraft.vAlign = <RichTitleRowDraft["vAlign"]> align;
      this.changed.emit();
   }
}
