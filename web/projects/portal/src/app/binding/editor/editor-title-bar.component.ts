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
import { Component, EventEmitter, inject, Input, OnChanges, Output, SimpleChanges } from "@angular/core";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ComponentTool } from "../../common/util/component-tool";
import { GuiTool } from "../../common/util/gui-tool";
import { AiAssistantService } from "../../../../../shared/ai-assistant/ai-assistant.service";
import { AiAssistantDialogService } from "../../common/services/ai-assistant-dialog.service";
import { VSWizardConstants } from "../../vs-wizard/model/vs-wizard-constants";
import { VSWizardUtil } from "../../vs-wizard/util/vs-wizard-util";
import { ToolbarActionGroup } from "../../widget/toolbar/toolbar-action-group";
import { ToolbarAction } from "../../widget/toolbar/toolbar-action";
import { HelpLinkDirective } from "../../widget/help-link/help-link.directive";
import { ToolbarGroup } from "../../widget/toolbar/toolbar-group/toolbar-group.component";

@Component({
    selector: "editor-title-bar",
    templateUrl: "editor-title-bar-return.component.html",
    styleUrls: ["editor-title-bar.component.scss",
        "../../composer/gui/toolbar/composer-toolbar.component.scss"],
    imports: [ToolbarGroup, HelpLinkDirective]
})
export class EditorTitleBar implements OnChanges {
   private _elementName: string;

   @Input() set elementName(name: string) {
      this._elementName = name;
   }

   get elementName(): string {
      if(VSWizardUtil.isTempAssembly(this._elementName)) {
         // the recommender's temporary assembly is being edited in the full editor (modern shell);
         // the classic look keeps the temporary assembly's name
         return this.vizShell && this.objectType == "VSChart" ? "_#(js:Full chart editor)" :
            VSWizardConstants.TEMP_ASSEMBLY;
      }

      return this._elementName;
   }

   @Input() sourceName: string;
   /** The name of the sheet being edited, shown in the breadcrumb beside the way back to it. */
   @Input() sheetName: string;
   @Input() objectType: string;
   assemblyTypeIcon: string = "";
   @Input() goToWizardVisible: boolean = false;
   /** Whether the way to the full editor is offered, as the recommender does. */
   @Input() fullEditorVisible: boolean = false;
   // Bug #84429, false while the shown preview is about to be replaced
   @Input() fullEditorEnabled: boolean = true;
   /** The help topic, when it is not one that follows from the type of the object. */
   @Input() helpLinkName: string;
   /** The name of the object the AI assistant is asked about, when it is not the element name. */
   @Input() aiObjectName: string;
   @Input() backToReportWizardVisible: boolean = false;
   @Input() reportMode: number;
   @Output() onClose = new EventEmitter<boolean>();
   @Output() onOpenWizardPane = new EventEmitter<any>();
   @Output() onOpenFullEditor = new EventEmitter<void>();
   @Output() onOpenReportWizard = new EventEmitter<any>();
   @Output() onChangeReportMode = new EventEmitter<number>();

   private readonly modalService = inject(NgbModal);

   constructor(public aiAssistantDialogService: AiAssistantDialogService, private aiAssistantService: AiAssistantService) {
   }

   /** The org's modern shell is on: the return band, otherwise the classic (composer) title bar. */
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   ngOnChanges(changes: SimpleChanges): void {
      if(changes["objectType"]) {
         this.assemblyTypeIcon = this.getAssemblyTypeIcon();
      }
   }

   done() {
      this.onClose.emit(true);
   }

   cancel() {
      this.onClose.emit(false);
   }

   openFullEditor() {
      this.onOpenFullEditor.emit();
   }

   /**
    * Go back to the sheet the editor was opened from. The editor does not know whether anything was
    * changed, so it asks what to do with the edit: apply it (as Done does), discard it (as Cancel
    * does) or keep editing.
    */
   back(): void {
      ComponentTool.showMessageDialog(this.modalService, "_#(js:Return to the dashboard)",
         "_#(js:Apply or discard your changes before returning to the dashboard.)",
         {
            apply: "_#(js:Apply and return)",
            discard: "_#(js:Discard changes)",
            keep: "_#(js:Keep editing)"
         })
         .then(choice => {
            if(choice == "apply") {
               this.done();
            }
            else if(choice == "discard") {
               this.cancel();
            }
         })
         .catch(() => {
            // a duplicate message was ignored; the dialog is already open
         });
   }

   getAssemblyTypeIcon(): string {
      switch(this.objectType) {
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

   get helpLink(): string {
      if(this.helpLinkName) {
         return this.helpLinkName;
      }

      switch(this.objectType) {
         case "VSTable":
            return "CreatingTable";
         case "VSChart":
            return "CreatingaChart";
         case "VSCrosstab":
            return "CreatingCrosstab";
         case "VSCalcTable":
            return "CreatingFreehand";
         default:
            return null;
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
            // this list is the classic toolbar only; the modern one has its own Recommender button
            label: "_#(js:To Wizard)",
            iconClass: "edit-icon",
            buttonClass: "wizard-button",
            tooltip: () => "<b>_#(js:Go To Wizard)</b>",
            enabled: () => true,
            visible: () => this.goToWizardVisible,
            action: () => this.onOpenWizardPane.emit()
         },
         {
            label: "_#(js:Full Editor)",
            iconClass: "edit-icon",
            buttonClass: "full-editor-button",
            tooltip: () => "<b>_#(js:Go To Full Editor)</b>",
            enabled: () => this.fullEditorEnabled,
            visible: () => this.fullEditorVisible,
            action: () => this.openFullEditor()
         },
         {
            label: "_#(js:To Wizard)",
            iconClass: "edit-icon",
            buttonClass: "wizard-button",
            tooltip: () => "<b>_#(js:Back To Wizard)</b>",
            enabled: () => true,
            visible: () => this.backToReportWizardVisible,
            action: () => this.onOpenReportWizard.emit()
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
            tooltip: () => "<b>_#(js:Cancel)<b>",
            enabled: () => true,
            visible: () => true,
            action: () => this.cancel()
         }
      ];

   openAiAssistantDialog(): void {
      const name = this.aiObjectName || this.elementName;
      this.aiAssistantService.lastBindingObject =
         (this.objectType && name) ? this.objectType + "^^" + name : "";
      this.aiAssistantDialogService.openAiAssistantDialog();
   }
}
