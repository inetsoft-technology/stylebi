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
import { Component, Injector, Input, OnInit, ViewChild } from "@angular/core";
import { UntypedFormControl, UntypedFormGroup, FormsModule, ReactiveFormsModule } from "@angular/forms";
import { FormValidators } from "../../../../../shared/util/form-validators";
import { TreeNodeModel } from "../../widget/tree/tree-node-model";
import { TableViewGeneralPaneModel } from "../model/table-view-general-pane-model";
import { SizePositionPane } from "./size-position-pane.component";
import { TableStylePane } from "../../widget/table-style/table-style-pane.component";
import { TitlePropPane } from "./title-prop-pane.component";
import { GeneralPropPane } from "./general-prop-pane.component";
import { PaddingPane } from "./padding-pane.component";
import { ModelService } from "../../widget/services/model.service";
import { DialogService } from "../../widget/slide-out/dialog-service.service";
import { TABLE_TITLE } from "./rich-title/rich-title-capabilities";
import { draftFromPlain } from "./rich-title/rich-title-draft-ops";
import { RichTitleDialogResult } from "./rich-title/rich-title-dialog.component";
import { openRichTitleDialog } from "./rich-title/rich-title-launcher";


import { NumberStepperComponent } from "../../widget/number-stepper/number-stepper.component";
@Component({
    selector: "table-view-general-pane",
    templateUrl: "table-view-general-pane.component.html",
    imports: [
    GeneralPropPane,
    TitlePropPane,
    FormsModule,
    ReactiveFormsModule,
    TableStylePane,
    PaddingPane,
    SizePositionPane, NumberStepperComponent]
})
export class TableViewGeneralPane implements OnInit {
   @Input() model: TableViewGeneralPaneModel;
   @Input() assemblyName: string;
   @Input() form: UntypedFormGroup;
   @Input() variableValues: string[];
   @Input() vsId: string;
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;
   @ViewChild(SizePositionPane) sizePositionPane: SizePositionPane;
   openRichTitle = openRichTitleDialog;

   constructor(private injector: Injector) {
   }

   initForm(): void {
      this.form.addControl("maxRows", new UntypedFormControl(this.model.maxRows,
                                                      FormValidators.positiveIntegerInRange));
      this.form.addControl("generalPropPaneForm", new UntypedFormGroup({}));
      this.form.addControl("sizePositionPaneForm", new UntypedFormGroup({}));
   }

   ngOnInit(): void {
      this.initForm();
   }

   editRichTitle(): void {
      const tp = this.model.titlePropPaneModel;
      const size = this.model.sizePositionPaneModel;
      const pad = this.model.paddingPaneModel;
      const follows = size.titleHeightFollowsDensity;

      this.openRichTitle(
         {
            modelService: this.injector.get(ModelService),
            dialogService: this.injector.get(DialogService)
         },
         {
            runtimeId: this.vsId,
            objectId: this.assemblyName,
            variableValues: this.variableValues,
            capabilities: TABLE_TITLE,
            seed: {
               draft: tp.richTitle ?? draftFromPlain(tp.title ?? ""), rich: !!tp.richTitle,
               ...(tp.scriptSetsTitle ? {scriptSetsTitle: true} : {}),
               ...(tp.scriptRunNames ? {scriptRunNames: tp.scriptRunNames} : {})
            },
            overrides: {
               width: size.width,
               padding: {top: pad.top, left: pad.left, bottom: pad.bottom, right: pad.right},
               userTitleHeight: follows == null ? undefined : !follows,
               titleHeight: size.titleHeight
            }
         },
         r => this.applyRichTitleResult(r));
   }

   private applyRichTitleResult(r: RichTitleDialogResult): void {
      const tp = this.model.titlePropPaneModel;

      if(r.toPlain) {
         tp.richTitle = null;
         tp.title = r.plainValue;
         tp.flatTitle = null;
         return;
      }

      const wasPlain = !tp.richTitle;
      tp.richTitle = r.draft;
      tp.flatTitle = r.flatText;

      if(wasPlain && this.model.sizePositionPaneModel.titleHeightFollowsDensity != null) {
         this.sizePositionPane?.titleHeightFollowChanged(true);
      }
   }
}
