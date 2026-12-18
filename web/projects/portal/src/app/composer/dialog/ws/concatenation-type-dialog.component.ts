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

import { ConcatenationTypeDialogModel } from "../../data/ws/concatenation-type-dialog-model";
import { XConstants } from "../../../common/util/xconstants";
import { FormsModule } from "@angular/forms";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";
import { NgClass } from "@angular/common";
import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { CustomSelectOption, CustomSelectComponent } from "../../../widget/custom-select/custom-select.component";
import { GuiTool } from "../../../common/util/gui-tool";

const SOCKET_URI: string = "/events/composer/worksheet/concatenation-type-dialog";

@Component({
    selector: "concatenation-type-dialog",
    templateUrl: "concatenation-type-dialog.component.html",
    imports: [ModalHeaderComponent, EnterSubmitDirective, FormsModule, NgClass, CustomSelectComponent]
})
export class ConcatenationTypeDialog {
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: ConcatenationTypeDialogModel;
   @Output() onCommit: EventEmitter<any> = new EventEmitter<any>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   concatenationTypes = {
      union: XConstants.UNION,
      intersect: XConstants.INTERSECT,
      minus: XConstants.MINUS
   };

   get operationSelectOptions(): CustomSelectOption<number>[] {
      return [
         { label: "_#(Union)", value: this.concatenationTypes.union },
         { label: "_#(Intersect)", value: this.concatenationTypes.intersect },
         { label: "_#(Minus)", value: this.concatenationTypes.minus }
      ];
   }

   ok(): void {
      this.onCommit.emit({controller: SOCKET_URI, model: this.model});
   }

   cancel(): void {
      this.onCancel.emit("cancel");
   }

   updateOperation(value: string) {
      this.model.operator.operation = +value;

      if(this.keepDisabled()) {
         this.model.operator.distinct = true;
      }
   }

   keepDisabled(): boolean {
      return this.model.operator.operation !== this.concatenationTypes.union;
   }
}
