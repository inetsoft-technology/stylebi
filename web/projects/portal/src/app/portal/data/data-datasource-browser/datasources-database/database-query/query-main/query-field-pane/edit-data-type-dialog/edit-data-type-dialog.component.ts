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
import { XSchema } from "../../../../../../../../common/data/xschema";
import { CustomSelectOption, CustomSelectComponent } from "../../../../../../../../widget/custom-select/custom-select.component";

import { FormsModule } from "@angular/forms";
import { ModalHeaderComponent } from "../../../../../../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../../../../../../common/util/gui-tool";

@Component({
    selector: "edit-data-type-dialog",
    templateUrl: "./edit-data-type-dialog.component.html",
    styleUrls: ["./edit-data-type-dialog.component.scss"],
    imports: [ModalHeaderComponent, FormsModule, CustomSelectComponent]
})
export class EditDataTypeDialogComponent {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() columnName: string;
   @Input() dataType: string;
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   readonly dataTypeList = XSchema.standardDataTypeList;

   get dataTypeSelectOptions(): CustomSelectOption<string>[] {
      return (this.dataTypeList || []).map((dataType) => ({
         value: dataType.data,
         label: dataType.label
      }));
   }

   ok() {
      this.onCommit.emit(this.dataType);
   }

   cancel() {
      this.onCancel.emit();
   }
}
