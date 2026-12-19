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
import { AiAssistantService } from "../../../../../shared/ai-assistant/ai-assistant.service";
import { AiAssistantDialogService } from "../../common/services/ai-assistant-dialog.service";
import { ContextProvider } from "../../vsobjects/context-provider.service";
import { VSObjectModel } from "../../vsobjects/model/vs-object-model";
import { ComponentTool } from "../../common/util/component-tool";
import { ToolbarAction } from "../../widget/toolbar/toolbar-action";
import { ToolbarActionGroup } from "../../widget/toolbar/toolbar-action-group";
import { HelpLinkDirective } from "../../widget/help-link/help-link.directive";
import { ToolbarGroup } from "../../widget/toolbar/toolbar-group/toolbar-group.component";

/**
 * The assembly the full editor opens, as the server resolved it.
 */
interface FullEditorAssembly {
   absoluteName: string;
   objectType: string;
}

@Component({
    selector: "object-wizard-tool-bar",
    templateUrl: "../../binding/editor/editor-title-bar.component.html",
    styleUrls: ["../../binding/editor/editor-title-bar.component.scss",
        "../../composer/gui/toolbar/composer-toolbar.component.scss"],
    imports: [ToolbarGroup, HelpLinkDirective]
})
export class ObjectWizardToolBarComponent {
   @Input() runtimeId: string;
   @Input() sourceName: string;
   @Input() assemblyType: number;
   @Input() vsObject: VSObjectModel;
   @Input() isFullEditorVisible: boolean = false;
   /** Bug #84429, a new recommendation is pending; the shown preview is about to be replaced. */
   @Input() recommendPending: boolean = false;
   @Output() onClose: EventEmitter<boolean> = new EventEmitter<boolean>();
   @Output() onFullEditor = new EventEmitter<VSObjectModel>();
   elementName: string = "_#(js:Visualization Recommender)";

   constructor(public aiAssistantDialogService: AiAssistantDialogService,
               private aiAssistantService: AiAssistantService,
               private context: ContextProvider,
               private http: HttpClient,
               private modalService: NgbModal)
   {
   }

   get helpLink(): string {
      return "CreatingaViewsheet";
   }

   done() {
      this.close(true);
   }

   cancel() {
      this.close(false);
   }

   private close(ok: boolean) {
      this.onClose.emit(ok);
   }

   openFullEditor() {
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

   getAssemblyTypeIcon(): string {
      if(!this.vsObject) {
         return "";
      }

      switch (this.vsObject.objectType) {
         case "VSChart":
            return "chart-icon";
         case "VSCrosstab":
            return "crosstab-icon";
         case "VSTable":
            return "table-icon";
         case "VSGauge":
            return "gauge-icon";
         case "VSText":
            return "text-icon";
         case "VSSelectionList":
            return "selection-list-icon";
         case "VSSelectionTree":
            return "selection-tree-icon";
         case "VSCalendar":
            return "calendar-icon";
         case "VSRangeSlider":
            return "range-slider-icon";
         default:
            return "";
      }
   }

   get actionGroup(): ToolbarActionGroup {
      return <ToolbarActionGroup> {
         label: "",
         iconClass: "",
         buttonClass: "",
         enabled: () => true,
         visible: () => true,
         action: () => {},
         actions: this.actions
      };
   }

   actions: ToolbarAction[] =
      [
         {
            label: "_#(js:Full Editor)",
            iconClass: "edit-icon",
            buttonClass: "full-editor-button",
            tooltip: () => "<b>_#(js:Go To Full Editor)</b>",
            enabled: () => !this.recommendPending,
            visible: () => this.isFullEditorVisible,
            action: () => {
               // Bug #84429, never open the previous preview while a new one is pending
               if(!this.recommendPending) {
                  this.openFullEditor();
               }
            }
         },
         {
            label: "_#(js:Finish)",
            iconClass: "submit-icon",
            buttonClass: "finish-button",
            tooltip: () => "<b>_#(js:Finish Editing)</b>",
            enabled: () => true,
            visible: () => true,
            action: () => this.done()
         },
         {
            label: "_#(js:Cancel)",
            iconClass: "close-icon",
            buttonClass: "close-button",
            tooltip: () => "<b>_#(js:Cancel)</b>",
            enabled: () => true,
            visible: () => true,
            action: () => this.cancel()
         }
      ];

   openAiAssistantDialog(): void {
      this.aiAssistantService.lastBindingObject =
         !!this.vsObject ? this.vsObject.objectType + "^^" + this.vsObject.absoluteName : "";
      this.aiAssistantDialogService.openAiAssistantDialog();
   }
}
