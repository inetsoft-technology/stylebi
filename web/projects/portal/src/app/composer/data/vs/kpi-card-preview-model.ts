/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import { VSFormatModel } from "../../../vsobjects/model/vs-format-model";
import { KpiCardLookModel } from "../../../vsobjects/model/output/vs-text-model";
import { PaddingPaneModel } from "../../../vsobjects/model/padding-pane-model";
import { RichTitleModel } from "../../../vsobjects/model/rich-title-model";
import { DataOutputPaneModel } from "./data-output-pane-model";
import { KpiCardPaneModel } from "./kpi-card-model";
import { TextGeneralPaneModel } from "./text-general-pane-model";

/** The unsaved form as a preview needs it, without the title. */
export interface KpiCardDraft {
   pane: Pick<KpiCardPaneModel, "card" | "baseCard" | "restored">;
   data: Pick<DataOutputPaneModel, "table" | "column" | "aggregate" | "with" | "num" | "magnitude" | "columnType">;
   width: number;
   height: number;
   // the height is the content's, not the author's
   followContent: boolean;
   padding: PaddingPaneModel;
}

export interface KpiCardPreviewRequest extends KpiCardDraft {
   pane: Pick<KpiCardPaneModel, "card" | "baseCard" | "title" | "restored">;
}

export interface KpiCardPreviewModel {
   // the size that OK will give the card
   width: number;
   height: number;
   format: VSFormatModel;
   // absent for an unmarked card
   look?: KpiCardLookModel;
   title?: RichTitleModel;
   spoken?: string;
   // what is behind the card on the dashboard
   backdrop?: string | null;
   error?: string;
   // the table has more rows than the one that is read
   moreRows?: boolean;
   // a read reached its row limit
   limited?: boolean;
   // what the card has too little of to draw its whole trend
   trendRoom?: "WIDTH" | "HEIGHT";
   // what an unmarked card shows
   unmarkedText?: string;
}

/** A copy of the form's present settings, or null while the size isn't known. */
export function draftOf(pane: KpiCardPaneModel, data: DataOutputPaneModel,
                        general: TextGeneralPaneModel | null): KpiCardDraft | null
{
   const size = general?.sizePositionPaneModel;

   if(!(size?.width > 0) || !(size.height > 0)) {
      return null;
   }

   const { card, baseCard, restored } = pane;
   const { table, column, aggregate, with: second, num, magnitude, columnType } = data;
   return JSON.parse(JSON.stringify({
      pane: { card, baseCard, restored },
      data: { table, column, aggregate, with: second, num, magnitude, columnType },
      width: size.width, height: size.height, followContent: !!size.sizeFollowsDensity,
      padding: general.paddingPaneModel
   }));
}
