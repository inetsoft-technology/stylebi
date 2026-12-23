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
import { Component, Input, ViewChild } from "@angular/core";
import { UntypedFormGroup } from "@angular/forms";
import { TreeNodeModel } from "../../../widget/tree/tree-node-model";
import { ChartGeneralPaneModel } from "../../model/chart-general-pane-model";
import { TipPane } from "./tip-pane.component";
import { SizePositionPane } from "../size-position-pane.component";
import { PaddingPane } from "../padding-pane.component";
import { TitlePropPane } from "../title-prop-pane.component";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { draftFromPlain, newFooter } from "../rich-title/rich-title-draft-ops";
import { RichTitleDialogResult } from "../rich-title/rich-title-dialog.component";
import { openChartFooterDialog, openRichTitleDialog } from "../rich-title/rich-title-launcher";

import { GeneralPropPane } from "../general-prop-pane.component";

@Component({
    selector: "chart-general-pane",
    templateUrl: "chart-general-pane.component.html",
    imports: [
    GeneralPropPane,
    TitlePropPane,
    TipPane,
    PaddingPane,
    SizePositionPane
]
})
export class ChartGeneralPane {
   @Input() vsId: string;
   @Input() assemblyName: string;
   @Input() model: ChartGeneralPaneModel;
   @Input() form: UntypedFormGroup;
   @Input() variableValues: string[];
   @Input() columnTreeRoot: TreeNodeModel = null;
   @Input() functionTreeRoot: TreeNodeModel = null;
   @Input() operatorTreeRoot: TreeNodeModel = null;
   @Input() scriptDefinitions: any = null;

   @ViewChild(TipPane) tipPane: TipPane;
   @ViewChild(SizePositionPane) sizePositionPane: SizePositionPane;
   openRichTitle = openRichTitleDialog;
   openFooter = openChartFooterDialog;

   constructor(private modelService: ModelService, private dialogService: DialogService) {
   }

   get alphaInvalid(): boolean {
      return this.tipPane && this.tipPane.alphaInvalid;
   }

   get titleHeightEnable() {
      return this.model.generalPropPaneModel.enabled == "True" && this.model.titlePropPaneModel.visible;
   }

   editRichTitle(): void {
      const tp = this.model.titlePropPaneModel;
      const size = this.model.sizePositionPaneModel;
      const pad = this.model.paddingPaneModel;
      const follows = size.titleHeightFollowsDensity;

      this.openRichTitle(
         {modelService: this.modelService, dialogService: this.dialogService},
         {
            runtimeId: this.vsId,
            objectId: this.assemblyName,
            variableValues: this.variableValues,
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
            },
            hideColorLegend: !!tp.hideColorLegend,
            legendSymbols: tp.legendSymbols
         },
         r => this.applyRichTitleResult(r));
   }

   editFooter(): void {
      const tp = this.model.titlePropPaneModel;
      const size = this.model.sizePositionPaneModel;
      const pad = this.model.paddingPaneModel;
      const follows = size.titleHeightFollowsDensity;

      this.openFooter(
         {modelService: this.modelService, dialogService: this.dialogService},
         {
            runtimeId: this.vsId,
            objectId: this.assemblyName,
            variableValues: this.variableValues,
            seed: {draft: this.model.footer ?? newFooter(), rich: !!this.model.footer},
            overrides: {
               width: size.width,
               height: size.height,
               padding: {top: pad.top, left: pad.left, bottom: pad.bottom, right: pad.right},
               titleVisible: tp.visible,
               userTitleHeight: follows == null ? undefined : !follows,
               titleHeight: size.titleHeight
            }
         },
         r => this.model.footer = r.draft);
   }

   private applyRichTitleResult(r: RichTitleDialogResult): void {
      const tp = this.model.titlePropPaneModel;

      if(r.toPlain) {
         tp.richTitle = null;
         tp.title = r.plainValue;
         tp.flatTitle = null;
         tp.hideColorLegend = undefined;
         tp.legendSymbols = undefined;
         return;
      }

      const wasPlain = !tp.richTitle;
      tp.richTitle = r.draft;
      tp.flatTitle = r.flatText;
      tp.hideColorLegend = r.hideColorLegend ? true : undefined;
      tp.legendSymbols = r.legendSymbols ?? undefined;

      if(wasPlain && this.model.sizePositionPaneModel.titleHeightFollowsDensity != null) {
         this.sizePositionPane?.titleHeightFollowChanged(true);
      }
   }
}
