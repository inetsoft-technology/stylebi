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
import { HttpClient } from "@angular/common/http";
import { Component, EventEmitter, Input, OnInit, Output } from "@angular/core";
import { UntypedFormGroup, FormsModule } from "@angular/forms";
import { Annotation } from "../../../common/data/annotation";
import { AnnotationFormatDialogModel } from "./annotation-format-dialog-model";
import { LineArrowTypeDropdown } from "../../../widget/format/line-arrow-type-dropdown.component";
import { AlphaDropdown } from "../../../widget/format/alpha-dropdown.component";
import { RadiusDropdown } from "../../../widget/format/radius-dropdown.component";
import { ColorEditor } from "../../../widget/color-picker/color-editor.component";
import { StyleDropdown } from "../../../widget/format/style-dropdown.component";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

const INIT_VIEWSHEET_FORMAT_URI = "../annotation/resetViewsheetFormat";
const INIT_ASSEMBLY_FORMAT_URI = "../annotation/resetAssemblyFormat";
const INIT_DATA_FORMAT_URI = "../annotation/resetDataFormat";

@Component({
    selector: "annotation-format-dialog",
    templateUrl: "annotation-format-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    StyleDropdown,
    ColorEditor,
    RadiusDropdown,
    AlphaDropdown,
    FormsModule,
    LineArrowTypeDropdown
]
})
export class AnnotationFormatDialog implements OnInit {
   // Modern visualization only: colour popups use the Format panel look (#84141)
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: AnnotationFormatDialogModel;
   @Input() annotationType: Annotation.Type;
   @Input() forChart: boolean = false;
   @Output() onCommit = new EventEmitter<AnnotationFormatDialogModel>();
   @Output() onCancel = new EventEmitter<string>();
   form: UntypedFormGroup;
   alphaInvalid: boolean = false;

   ngOnInit(): void {
      this.form = new UntypedFormGroup({
         roundCornerForm: new UntypedFormGroup({})
      });
   }

   constructor(private http: HttpClient) {
   }

   public showLine() {
      return !Annotation.isViewsheetAnnotation(this.annotationType);
   }

   /**
    * Reset the dialog to the initialized state.
    */
   async reset() {
      if(this.forChart) {
         this.model = await this.http.get<AnnotationFormatDialogModel>(INIT_ASSEMBLY_FORMAT_URI).toPromise();
         return;
      }

      const uris: [string, (t) => boolean][] = [
         [INIT_VIEWSHEET_FORMAT_URI, Annotation.isViewsheetAnnotation],
         [INIT_ASSEMBLY_FORMAT_URI, Annotation.isAssemblyAnnotation],
         [INIT_DATA_FORMAT_URI, Annotation.isDataAnnotation]
      ];

      const [matchedUri] = uris.find(([uri, predicate]) => predicate(this.annotationType));
      this.model = await this.http.get<AnnotationFormatDialogModel>(matchedUri).toPromise();
   }

   ok() {
      this.onCommit.emit(this.model);
   }

   cancel() {
      this.onCancel.emit("cancel");
   }

   changeAlphaWarning(event) {
      this.alphaInvalid = event;
   }
}
