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
import { TableLayoutPropertyDialogModel, ReportTableLayout } from "../../data/vs/table-layout-property-dialog-model";
import { FormsModule } from "@angular/forms";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

@Component({
    selector: "table-layout-property-dialog",
    templateUrl: "table-layout-property-dialog.component.html",
    imports: [ModalHeaderComponent, FormsModule]
})
export class TableLayoutPropertyDialog {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: TableLayoutPropertyDialogModel;
   @Output() onCommit = new EventEmitter<any>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   public ReportTableLayout = ReportTableLayout;

   close(): void {
      this.onCancel.emit("cancel");
   }

   ok(): void {
      this.onCommit.emit(this.model);
   }
}
