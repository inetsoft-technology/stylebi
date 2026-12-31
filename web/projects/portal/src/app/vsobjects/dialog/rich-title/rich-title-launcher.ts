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
import { HttpParams } from "@angular/common/http";
import { Tool } from "../../../../../../shared/util/tool";
import { ComponentTool } from "../../../common/util/component-tool";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ScriptPaneTreeModel, loadingScriptTreeModel }
   from "../../../widget/dialog/script-pane/script-pane-tree-model";
import { ModelService } from "../../../widget/services/model.service";
import { DialogService } from "../../../widget/slide-out/dialog-service.service";
import { ChangeChartFooterEvent } from "../../event/change-chart-footer-event";
import { ChangeRichTitleEvent } from "../../event/change-rich-title-event";
import { CHART_FOOTER, CHART_TITLE, RichTitleCapabilities } from "./rich-title-capabilities";
import {
   RichTitleDialogModel, RichTitleLegendSymbolEdits, RichTitlePreviewOverrides
} from "./rich-title-draft";
import { RichTitleDialog, RichTitleDialogResult } from "./rich-title-dialog.component";

const MODEL_URI = "../api/composer/vs/rich-title/model/";
const FOOTER_MODEL_URI = "../api/composer/vs/rich-title/footer-model/";
const SCRIPT_TREE_URI = "../api/vsscriptable/scriptTree";
const CHANGE_URI = "/events/composer/viewsheet/objects/changeRichTitle";
const CHANGE_FOOTER_URI = "/events/composer/viewsheet/objects/changeChartFooter";

export interface RichTitleLauncherDeps {
   modelService: ModelService;
   dialogService: DialogService;
}

export interface RichTitleLauncherArgs {
   runtimeId: string;
   objectId: string;
   variableValues: string[];
   seed?: RichTitleDialogModel;
   overrides?: RichTitlePreviewOverrides;
   // a Hide legend the host dialog holds pending from an earlier OK
   hideColorLegend?: boolean;
   // the legend symbol edits the host dialog holds pending from an earlier OK
   legendSymbols?: RichTitleLegendSymbolEdits;
   // what the object's title offers, a chart's when left out
   capabilities?: RichTitleCapabilities;
   // the host's colour for a bar, an icon and a trend, the default blue when left out
   accent?: string;
}

export function openRichTitleDialog(deps: RichTitleLauncherDeps, args: RichTitleLauncherArgs,
                                    onResult: (r: RichTitleDialogResult) => void): void
{
   // a seeded window belongs to the host dialog, which reports the object change itself
   if(args.seed) {
      open(deps, args, args.seed, onResult, false);
      return;
   }

   const uri = (args.capabilities?.footer ? FOOTER_MODEL_URI : MODEL_URI) + Tool.encodeURIPath(args.objectId) + "/" +
      Tool.byteEncode(args.runtimeId);
   deps.modelService.getModel<RichTitleDialogModel>(uri).subscribe(model => {
      if(model) {
         open(deps, args, model, onResult, true);
      }
   });
}

/** Opens the same dialog for the chart's footer; a result without a draft removes the footer. */
export function openChartFooterDialog(deps: RichTitleLauncherDeps, args: RichTitleLauncherArgs,
                                      onResult: (r: RichTitleDialogResult) => void): void
{
   openRichTitleDialog(deps, { ...args, capabilities: CHART_FOOTER }, onResult);
}

function open(deps: RichTitleLauncherDeps, args: RichTitleLauncherArgs,
              model: RichTitleDialogModel, onResult: (r: RichTitleDialogResult) => void,
              ownsObject: boolean): void
{
   const dialog = ComponentTool.showDialog(
      deps.dialogService, RichTitleDialog, onResult,
      { windowClass: "rich-title-dialog-window", popup: true,
        objectId: ownsObject ? args.objectId : undefined, limitResize: false });
   dialog.caps = args.capabilities ?? CHART_TITLE;
   dialog.accent = args.accent ?? null;
   dialog.draft = model.draft;
   dialog.rich = model.rich;
   dialog.scriptSetsTitle = !!model.scriptSetsTitle;
   dialog.scriptRunNames = model.scriptRunNames ?? [];
   dialog.runtimeId = args.runtimeId;
   dialog.objectId = args.objectId;
   dialog.overrides = args.overrides ?? null;
   dialog.hideColorLegend = !!args.hideColorLegend;
   dialog.legendSymbols = args.legendSymbols ?? null;
   dialog.variableValues = args.variableValues;
   dialog.scriptTreeModel = loadingScriptTreeModel;
   const params = new HttpParams()
      .set("vsId", args.runtimeId)
      .set("assemblyName", args.objectId);
   deps.modelService.getModel<ScriptPaneTreeModel>(SCRIPT_TREE_URI, params)
      .subscribe(tree => dialog.scriptTreeModel = tree);
}

export function sendRichTitle(viewsheetClient: ViewsheetClientService, objectName: string,
                              r: RichTitleDialogResult): void
{
   viewsheetClient.sendEvent(
      CHANGE_URI,
      new ChangeRichTitleEvent(objectName, r.draft, r.toPlain, !!r.hideColorLegend,
                               r.legendSymbols ?? null));
}

export function sendChartFooter(viewsheetClient: ViewsheetClientService, objectName: string,
                                r: RichTitleDialogResult): void
{
   viewsheetClient.sendEvent(CHANGE_FOOTER_URI, new ChangeChartFooterEvent(objectName, r.draft));
}
