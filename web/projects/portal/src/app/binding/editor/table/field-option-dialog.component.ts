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
import { Component, Input, Output, EventEmitter } from "@angular/core";
import { DefaultFocusDirective } from "../../../widget/directive/default-focus.directive";
import { FormsModule } from "@angular/forms";
import { GuiTool } from "../../../common/util/gui-tool";

@Component({
    selector: "field-option",
    templateUrl: "field-option-dialog.component.html",
    imports: [FormsModule, DefaultFocusDirective]
})

export class FieldOption {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() allRows: boolean;
   @Output() onCommit: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();

   okClicked(evt: MouseEvent): void {
      evt.stopPropagation();
      this.onCommit.emit(this.allRows);
   }

   cancelClicked(evt: MouseEvent): void {
      evt.stopPropagation();
      this.onCancel.emit("cancel");
   }
}
