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
import { HyperlinkModel } from "../../common/data/hyperlink-model";
import { ChartModel } from "../../graph/model/chart-model";
import { VSFormatModel } from "./vs-format-model";
import { VSObjectModel } from "./vs-object-model";
import { RichTitleModel } from "./rich-title-model";

export interface VSChartModel extends VSObjectModel, ChartModel {
   // the authored size (device layout size, else the assembly size), not replaced by the
   // enlarged size; optional so that an older model reads as missing
   originalWidth?: number;
   originalHeight?: number;
   initialWidthRatio?: number;
   widthRatio?: number;
   initialHeightRatio?: number;
   heightRatio?: number;
   resized?: boolean;
   verticallyResizable?: boolean;
   horizontallyResizable?: boolean;
   maxHorizontalResize?: number;
   maxVerticalResize?: number;
   readonly hyperlinks: HyperlinkModel[];
   readonly showResizePreview: boolean;
   notAuto?: boolean;
   showPlotResizers?: boolean;
   titleFormat: VSFormatModel;
   title: string;
   richTitle?: RichTitleModel;
   richTitleSpoken?: string;
   // absent for a chart that draws no footer; the band is the height it takes off the plot
   footer?: RichTitleModel;
   footerSpoken?: string;
   footerBand?: number;
   titleVisible: boolean;
   titleSelected: boolean;
   multiSelect?: boolean;
   editedByWizard: boolean;
   // the chart areas may be loaded together with those of other charts
   parallelLoad?: boolean;
   // the label room inside padding.top (a hidden title); not part of the card inset
   topLabelOverhang?: number;
   axisFields: string[];
   plotHighlightEnabled: boolean;
   lastFlyover?: string;
   customPeriod: boolean;
   dateComparisonEnabled: boolean;
   dateComparisonDefined: boolean;
   appliedDateComparison: boolean;
   dateComparisonDescription: string;
   empty?: boolean;
   summarySortCol?: number;
   summarySortVal?: number;
   sendingFlyover?: boolean;
   readonly titleLinkModel?: HyperlinkModel;
   readonly emptyPlotLinkModel?: HyperlinkModel;
   // transient scroll/pan state updated by the chart component for annotation overlay positioning
   annotationScrollLeft?: number;
   annotationScrollTop?: number;
}
