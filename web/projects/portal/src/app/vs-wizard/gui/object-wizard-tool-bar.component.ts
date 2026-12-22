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
import { HttpClient, HttpErrorResponse, HttpParams } from "@angular/common/http";
import { Component, EventEmitter, Input, Output } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { EditorTitleBar } from "../../binding/editor/editor-title-bar.component";
import { VSObjectModel } from "../../vsobjects/model/vs-object-model";
import { ComponentTool } from "../../common/util/component-tool";
import { GuiTool } from "../../common/util/gui-tool";

/**
 * The assembly the full editor opens, as the server resolved it.
 */
interface FullEditorAssembly {
   absoluteName: string;
   objectType: string;
}

/**
 * The header of the recommender. It is the header of the full editor, so that Back, the trail of
 * where we are and the Cancel and Done buttons are the same in both; what is its own is how the
 * full editor is opened from here.
 */
@Component({
    selector: "object-wizard-tool-bar",
    templateUrl: "object-wizard-tool-bar.component.html",
    imports: [EditorTitleBar]
})
export class ObjectWizardToolBarComponent {
   @Input() runtimeId: string;
   @Input() sourceName: string;
   /** The name of the dashboard being edited, for the trail beside Back. */
   @Input() sheetName: string;
   @Input() assemblyType: number;
   @Input() vsObject: VSObjectModel;
   @Input() isFullEditorVisible: boolean = false;
   /** Bug #84429, a new recommendation is pending; the shown preview is about to be replaced. */
   @Input() recommendPending: boolean = false;
   @Output() onClose: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() onFullEditor = new EventEmitter<VSObjectModel>();
   /** The header text follows the org switch: Recommender in the modern shell, as classic was. */
   get elementName(): string {
      return GuiTool.isVizShell() ? "_#(js:Recommender)" : "_#(js:Visualization Recommender)";
   }

   constructor(private http: HttpClient,
               private modalService: NgbModal)
   {
   }

   get helpLink(): string {
      return "CreatingaViewsheet";
   }

   openFullEditor() {
      // Bug #84429, never open the previous preview while a new one is pending
      if(this.recommendPending) {
         return;
      }

      let params = new HttpParams().set("id", this.runtimeId);

      if(!!this.vsObject) {
         params = params.set("assemblyName", this.vsObject.absoluteName);
      }

      this.http.get<FullEditorAssembly>("../api/vswizard/object/toolbar/full-editor",
                                        {params: params})
         .subscribe((assembly) => this.onFullEditor.emit(this.getFullEditorObject(assembly)),
            (error: HttpErrorResponse) => {
               ComponentTool.showHttpError("_#(js:Error)", error, this.modalService);
            });
   }

   /**
    * Bug #78734, the preview object may not have reached the client when Full Editor was
    * clicked, or may arrive only after the response. Open the assembly the server resolved
    * then, with its own type, which may differ from the original's. Without an answer from the
    * server (no preview assembly), emit null so that the original object is opened.
    */
   private getFullEditorObject(assembly: FullEditorAssembly): VSObjectModel {
      if(!!this.vsObject) {
         return this.vsObject;
      }

      if(!!assembly?.absoluteName && !!assembly.objectType) {
         return <VSObjectModel> {
            absoluteName: assembly.absoluteName,
            objectType: assembly.objectType
         };
      }

      return null;
   }
}
