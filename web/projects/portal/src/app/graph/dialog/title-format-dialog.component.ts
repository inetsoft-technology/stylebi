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
import { Component, Output, EventEmitter, Input } from "@angular/core";
import { TitleFormatDialogModel } from "../model/dialog/title-format-dialog-model";
import { ApplyButtonComponent } from "../../widget/slide-out/apply-button.component";
import { TitleFormatPane } from "./title-format-pane.component";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "title-format-dialog",
    templateUrl: "title-format-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    TitleFormatPane,
    ApplyButtonComponent
]
})
export class TitleFormatDialog {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: TitleFormatDialogModel;
   @Input() variableValues: string[] = [];
   @Input() viewer: boolean = false;
   @Input() vsId: string = null;
   @Input() assemblyName: string = null;
   @Input() axisTitleType: string = null;
   formValid = () => this.isValid();
   @Output() onCommit: EventEmitter<TitleFormatDialogModel> =
      new EventEmitter<TitleFormatDialogModel>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @Output() onApply = new EventEmitter<{collapse: boolean, result: any}>();

   ok(): void {
      this.onCommit.emit(this.model);
   }

   apply(event: boolean): void {
      this.onApply.emit({collapse: event, result: this.model});
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }

   isValid() {
      return true;
   }
}
