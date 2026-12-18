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
import { DatabaseDataSource } from "../../../../../../shared/util/model/database-data-source";
import { TabularDataSourceTypeModel } from "../../../../../../shared/util/model/tabular-data-source-type-model";

import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

export enum WSObjectType {
   EMBEDDED_TABLE,
   UPLOAD_FILE,
   DATABASE_QUERY,
   VARIABLE,
   GROUPING,
   TABULAR,
   MASHUP
}

@Component({
    selector: "new-worksheet-dialog",
    templateUrl: "new-worksheet-dialog.component.html",
    styleUrls: ["new-worksheet-dialog.component.scss"],
    imports: [ModalHeaderComponent, EnterSubmitDirective]
})
export class NewWorksheetDialog {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() tabularDataSourceTypes: TabularDataSourceTypeModel[];
   @Input() databaseDataSources: DatabaseDataSource[];
   @Input() sqlEnabled: boolean;
   @Output() onCommit: EventEmitter<any> = new EventEmitter<any>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   WSObjectType = WSObjectType;
   submitOnEnter = () => false;

   selectObjectType(type: WSObjectType): void {
      this.onCommit.emit({objectType: type});
   }

   selectDatabaseQuery(dataSource: string): void {
      this.onCommit.emit({objectType: WSObjectType.DATABASE_QUERY, dataSource});
   }

   selectTabularQuery(tabularType: TabularDataSourceTypeModel): void {
      this.onCommit.emit({objectType: WSObjectType.TABULAR, tabularType });
   }

   ok() {
      this.onCommit.emit({objectType: null, tabularType: null});
   }

   cancel() {
      this.onCancel.emit("cancel");
   }
}
