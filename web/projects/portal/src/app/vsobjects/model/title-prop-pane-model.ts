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
import { RichTitleDraft, RichTitleLegendSymbolEdits } from "../dialog/rich-title/rich-title-draft";

export interface TitlePropPaneModel {
   visible: boolean;
   title: string;
   richTitle?: RichTitleDraft | null;
   richTitleMarked?: boolean;
   flatTitle?: string | null;
   hideColorLegend?: boolean;
   legendSymbols?: RichTitleLegendSymbolEdits;
   scriptSetsTitle?: boolean;
   scriptRunNames?: string[] | null;
}
