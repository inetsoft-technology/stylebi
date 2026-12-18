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
   EventEmitter,
   Input,
   Output,
} from "@angular/core";
import { TableStylePaneModel } from "../../widget/table-style/table-style-pane-model";
import { TableStylePane } from "../../widget/table-style/table-style-pane.component";
import { BlockMouseDirective } from "../../widget/mouse-event/block-mouse.directive";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "table-style-dialog",
    templateUrl: "table-style-dialog.component.html",
    imports: [
        ModalHeaderComponent,
        EnterSubmitDirective,
        BlockMouseDirective,
        TableStylePane,
    ]
})
export class TableStyleDialog {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() styleModel: TableStylePaneModel;
   @Output() onCommit: EventEmitter<string> = new EventEmitter<string>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();

   constructor() {
   }

   ok(): void {
      this.onCommit.emit(this.styleModel.tableStyle);
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }
}
