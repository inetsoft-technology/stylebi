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
import { Component, Input, Output, EventEmitter, OnInit } from "@angular/core";
import { Tool } from "../../../../../shared/util/tool";
import { TrapInfo } from "../../common/data/trap-info";
import { SelectionListPropertyDialogModel } from "../../composer/data/vs/selection-list-property-dialog-model";
import { CrosstabPropertyDialogModel } from "../model/crosstab-property-dialog-model";
import { UntypedFormGroup } from "@angular/forms";
import { ScriptPaneTreeModel } from "../../widget/dialog/script-pane/script-pane-tree-model";
import { UIContextService } from "../../common/services/ui-context.service";
import { PropertyDialogService } from "../util/property-dialog.service";
import { PropertyDialog } from "../../composer/dialog/vs/property-dialog.component";
import { TableViewGeneralPaneModel } from "../model/table-view-general-pane-model";
import { CrosstabAdvancedPaneModel } from "../model/crosstab-advanced-pane-model";
import { HierarchyPropertyPaneModel } from "../model/hierarchy-property-pane-model";
import { VSAssemblyScriptPaneModel } from "../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane-model";
import { ContextProvider } from "../context-provider.service";
import { VSTrapService } from "../util/vs-trap.service";
import { ApplyButtonComponent } from "../../widget/slide-out/apply-button.component";
import { VSAssemblyScriptPane } from "../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane.component";
import { HierarchyPropertyPane } from "./cube/hierarchy-property-pane.component";
import { CrosstabAdvancedPane } from "./crosstab-advanced-pane.component";
import { confirmTitleReplaced } from "./confirm-title-replaced";
import { TableViewGeneralPane } from "./table-view-general-pane.component";
import { NgbModal, NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../common/util/gui-tool";

const CHECK_TRAP_URI: string = "../api/composer/vs/crosstab-property-dialog-model/checkTrap/";

@Component({
    selector: "crosstab-property-dialog",
    templateUrl: "crosstab-property-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    NgbNav,
    NgbNavItem,
    NgbNavLink,
    NgbNavLinkBase,
    NgbNavContent,
    TableViewGeneralPane,
    CrosstabAdvancedPane,
    HierarchyPropertyPane,
    VSAssemblyScriptPane,
    NgbNavOutlet,
    ApplyButtonComponent
]
})
export class CrosstabPropertyDialog extends PropertyDialog implements OnInit {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: CrosstabPropertyDialogModel;
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   form: UntypedFormGroup;
   generalTab: string = "crosstab-view-property-dialog-general-tab";
   scriptTab: string = "crosstab-view-property-dialog-script-tab";
   formValid = () => this.form && this.form.valid;

   public constructor(protected uiContextService: UIContextService,
                      protected propertyDialogService: PropertyDialogService,
                      protected trapService: VSTrapService,
                      private contextProvider: ContextProvider,
                      private modalService: NgbModal)
   {
      super(uiContextService, trapService, propertyDialogService);
   }

   ngOnInit(): void {
      super.ngOnInit();
      this.form = new UntypedFormGroup({
         tableViewForm: new UntypedFormGroup({}),
         crosstabAdvancedForm: new UntypedFormGroup({})
      });
   }

   get composer(): boolean {
      return !!this.contextProvider.composer || !!this.contextProvider.composerBinding;
   }

   get defaultTab(): string {
      return this.openToScript ? this.scriptTab
         : this.uiContextService.getDefaultTab("crosstab-property-dialog", this.generalTab);
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab("crosstab-property-dialog", tab);
   }

   protected getScripts(): string[] {
      return [this.model.vsAssemblyScriptPaneModel.expression];
   }

   protected closing(isApply: boolean, collapse: boolean = false) {
      confirmTitleReplaced(
         this.modalService, this.model.tableViewGeneralPaneModel?.titlePropPaneModel,
         () => this.checkAndEmit(isApply, collapse));
   }

   private checkAndEmit(isApply: boolean, collapse: boolean): void {
      let hierarchyPropertyPaneModel = {
         isCube: this.model.hierarchyPropertyPaneModel?.isCube,
         hierarchyEditorModel: this.model.hierarchyPropertyPaneModel?.hierarchyEditorModel,
         columnList: [],
         dimensions: this.model.hierarchyPropertyPaneModel?.dimensions
      };

      // remove fields that are not used on the server side to reduce the transmission size
      let model = {
         tableViewGeneralPaneModel: this.model.tableViewGeneralPaneModel,
         crosstabAdvancedPaneModel: this.model.crosstabAdvancedPaneModel,
         hierarchyPropertyPaneModel: hierarchyPropertyPaneModel,
         vsAssemblyScriptPaneModel: this.model.vsAssemblyScriptPaneModel,
      };

      const payload = {collapse: collapse, result: model};
      // Only a final commit (OK) carries the revision it was read at -- Apply leaves the
      // dialog open with its held model never refreshed, so echoing this back on Apply would
      // make the dialog conflict with its own prior Apply on the next one.
      const commitModel = {...model, revision: this.model.revision};
      const trapInfo = new TrapInfo(CHECK_TRAP_URI,
         this.model.tableViewGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.name,
         this.runtimeId, model);

      this.trapService.checkTrap(trapInfo,
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(commitModel),
         () => {},
         () => isApply ? this.onApply.emit(payload) : this.onCommit.emit(commitModel)
      );
   }
}
