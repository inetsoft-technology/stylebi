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
import { PaddingPaneModel } from "../../../vsobjects/model/padding-pane-model";

export interface LegendFormatGeneralPaneModel {
   title: string;
   titleValue: string;
   style: number;
   fillColor: string;
   position: string;
   alignment?: string;
   visible: boolean;
   notShowNull: boolean;
   notShowNullVisible: boolean;
   symbolSize: number;
   gap: number;
   gapFollowsDefault?: boolean;
   roundCorners: boolean;
   symbolRoundCorners: boolean;
   symbolRoundCornersVisible: boolean;
   symbolDot: boolean;
   symbolDotVisible: boolean;
   padding: PaddingPaneModel;
}
