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
import { SliderPropertyDialogModel } from "../../data/vs/slider-property-dialog-model";
import { UntypedFormGroup } from "@angular/forms";
import { ScriptPaneTreeModel } from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { UIContextService } from "../../../common/services/ui-context.service";
import { PropertyDialogService } from "../../../vsobjects/util/property-dialog.service";
import { PropertyDialog } from "./property-dialog.component";
import { ApplyButtonComponent } from "../../../widget/slide-out/apply-button.component";
import { VSAssemblyScriptPane } from "../../../widget/dialog/vsassembly-script-pane/vsassembly-script-pane.component";
import { InputLabelPane } from "./input-label-pane.component";
import { SliderAdvancedPane } from "./slider-advanced-pane.component";
import { DataInputPane } from "./data-input-pane.component";
import { SliderGeneralPane } from "./slider-general-pane.component";
import { NgbNav, NgbNavItem, NgbNavLink, NgbNavLinkBase, NgbNavContent, NgbNavOutlet } from "@ng-bootstrap/ng-bootstrap";
import { EnterSubmitDirective } from "../../../widget/directive/enter-submit.directive";

import { ModalHeaderComponent } from "../../../widget/modal-header/modal-header.component";
import { GuiTool } from "../../../common/util/gui-tool";

@Component({
    selector: "slider-property-dialog",
    templateUrl: "slider-property-dialog.component.html",
    imports: [
    ModalHeaderComponent,
    EnterSubmitDirective,
    NgbNav,
    NgbNavItem,
    NgbNavLink,
    NgbNavLinkBase,
    NgbNavContent,
    SliderGeneralPane,
    DataInputPane,
    SliderAdvancedPane,
    InputLabelPane,
    VSAssemblyScriptPane,
    NgbNavOutlet,
    ApplyButtonComponent
]
})
export class SliderPropertyDialog extends PropertyDialog {
   // org-level modern switch: with it off the dialog keeps the main footer order
   get vizShell(): boolean {
      return GuiTool.isVizShell();
   }

   @Input() model: SliderPropertyDialogModel;
   @Input() scriptTreeModel: ScriptPaneTreeModel;
   form: UntypedFormGroup;
   generalTab: string = "slider-property-property-dialog-general-tab";
   scriptTab: string = "slider-property-dialog-script-tab";
   validGeneral: boolean = true;
   validLabel: boolean = true;
   formValid = () => this.model && this.form && this.form.valid && this.validGeneral && this.validLabel;

   public constructor(protected uiContextService: UIContextService,
                      protected propertyDialogService: PropertyDialogService)
   {
      super(uiContextService, null, propertyDialogService);
      this.form = new UntypedFormGroup({
         sliderGeneralForm: new UntypedFormGroup({})
      });
   }

   get defaultTab(): string {
      return this.openToScript ? this.scriptTab
         : this.uiContextService.getDefaultTab("slider-property-dialog", this.generalTab);
   }

   set defaultTab(tab: string) {
      this.uiContextService.setDefaultTab("slider-property-dialog", tab);
   }

   protected getScripts(): string[] {
      return [this.model.vsAssemblyScriptPaneModel.expression];
   }

   protected closing(isApply: boolean, collapse: boolean = false) {
      const payload = {collapse: collapse, result: this.model};
      isApply ? this.onApply.emit(payload) : this.onCommit.emit(this.model);
   }

   onGeneralValidChanged(valid: boolean) {
      this.validGeneral = valid;
   }

   onLabelValidChanged(valid: boolean) {
      this.validLabel = valid;
   }
}
