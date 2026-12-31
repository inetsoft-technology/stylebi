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
import { HyperlinkModel } from "../../../common/data/hyperlink-model";
import { Insets } from "../../../common/data/insets";
import { RichTitleModel } from "../rich-title-model";
import { VSOutputModel } from "./vs-output-model";

export type KpiCardSide = "top" | "left" | "bottom" | "right";

export interface KpiCardLookModel {
   stripes: KpiCardSide[];
   stripeWidth: number;
   stripeColor: string;
   // the corner radius inside the border
   innerCorner: number;
   // stripes and padding, without the border
   padding: Insets;
}

export interface VSTextModel extends VSOutputModel {
   text: string;
   shadow: boolean;
   autoSize: boolean;
   url: boolean;
   hyperlinks: HyperlinkModel[];
   presenter: boolean;
   breakAll?: boolean;
   editing?: boolean;
   expressionText?: boolean;
   externalUrls?: {[name: string]: string};
   parameters?: string[];
   // a card, also when it is not modern-marked
   kpiCard?: boolean;
   // the next three are set for a modern-marked card only
   cardLook?: KpiCardLookModel;
   richTitle?: RichTitleModel;
   richTitleSpoken?: string;
}
