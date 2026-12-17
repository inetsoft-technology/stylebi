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
   Output,
   OnInit,
   EventEmitter,
   Input
} from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, Validators, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { VSBookmarkInfoModel, VSBookmarkType } from "../model/vs-bookmark-info-model";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { EnterClickDirective } from "../../widget/directive/enter-click.directive";
import { InputTrimDirective } from "../../widget/directive/input-trim.directive";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";
import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { CustomSelectOption, CustomSelectComponent } from "../../widget/custom-select/custom-select.component";
import { GuiTool } from "../../common/util/gui-tool";

@Component({
    selector: "bookmark-property-dialog",
    templateUrl: "bookmark-property-dialog.component.html",
    styleUrls: ["bookmark-property-dialog.component.scss"],
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    FormsModule,
    ReactiveFormsModule,
    InputTrimDirective,
    EnterClickDirective, CustomSelectComponent]
})
export class BookmarkPropertyDialog implements OnInit {
   @Input() model: VSBookmarkInfoModel;
   @Input() runtimeId: string;
   @Input() shareToAllDisabled: boolean;
   @Output() onCommit: EventEmitter<VSBookmarkInfoModel> = new EventEmitter<VSBookmarkInfoModel>();
   @Output() onCancel: EventEmitter<string> = new EventEmitter<string>();
   @Input() assetId: string;
   @Input() isSharedBookmarkPermitted: boolean = true;
   form: UntypedFormGroup;
   // Bug #84351: the modern look shows the reason once in the footer instead of a banner
   vizShell: boolean = GuiTool.isVizShell();
   sharedOption: VSBookmarkType = VSBookmarkType.ALLSHARE;
   VSBookmarkType = VSBookmarkType;
   formValid = () => this.model && this.form && this.form.valid;

   readonly shareTypeOptions: CustomSelectOption<VSBookmarkType>[] = [
      { label: "_#(All Users)", value: VSBookmarkType.ALLSHARE },
      { label: "_#(Same Groups)", value: VSBookmarkType.GROUPSHARE }
   ];

   ngOnInit(): void {
      if(this.model.type == VSBookmarkType.GROUPSHARE || this.shareToAllDisabled) {
         this.sharedOption = VSBookmarkType.GROUPSHARE;
      }

      this.initForm();
   }

   initForm(): void {
      this.form = new UntypedFormGroup({
         name: new UntypedFormControl(this.model.name, [
            Validators.required,
            FormValidators.bookmarkSpecialCharacters,
         ])
      });
   }

   /** Why the name is not accepted (modern look): the first failing rule, or null. */
   get nameReason(): string | null {
      const errors = this.form?.controls["name"]?.errors;

      if(errors?.["required"]) {
         return "_#(js:Enter a bookmark name.)";
      }

      if(errors?.["bookmarkSpecialCharacters"]) {
         return "_#(js:viewer.viewsheet.bookmark.nameCharacters)";
      }

      return null;
   }

   selectType(type: VSBookmarkType): void {
      this.model.type = type;
   }

   cancelChanges(): void {
      this.onCancel.emit("cancel");
   }

   saveChanges(): void {
      this.model.name = this.model.name.trim();
      this.onCommit.emit(this.model);
   }

   isGlobalScope(): boolean {
      return (!!this.assetId && this.assetId.startsWith("1^")) || this.assetId === "";
   }
}
