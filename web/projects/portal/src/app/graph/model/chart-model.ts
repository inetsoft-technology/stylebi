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
import { Subject } from "rxjs";
import { FormatInfoModel } from "../../common/data/format-info-model";
import { Axis } from "./axis";
import { ChartSelection } from "./chart-selection";
import { Facet } from "./facet";
import { LegendContainer } from "./legend-container";
import { LegendOption } from "./legend-option";
import { Plot } from "./plot";
import { Title } from "./title";
import { RegionMeta } from "./region-meta";
import { Rectangle } from "../../common/data/rectangle";
import { ChartMaxBox } from "./chart-max-box";

export interface ChartModel {
   maxMode: boolean;
   // client only, never sent by the server: the box the chart takes while enlarged in the Portal
   // viewer, held by the chart component (see ChartMaxBox). Absent when not enlarged.
   maxBox?: ChartMaxBox;
   brushed: boolean;
   zoomed: boolean;
   hasFlyovers: boolean;
   flyOnClick: boolean;
   dataTipOnClick: boolean;
   axes: Axis[];
   facets: Facet[];
   legends: LegendContainer[];
   plot: Plot;
   titles: Title[];
   stringDictionary: string[];
   regionMetaDictionary: RegionMeta[];
   // identifies the graph the regions were created from, sent with the tooltip request of a
   // region that has a tipKey
   tipVersion?: number;
   // true if the regions carry a tipKey instead of a tooltip in the string dictionary
   lazyTips?: boolean;
   genTime: number;
   axisHidden: boolean;
   titleHidden: boolean;
   legendHidden: boolean;
   legendOption: LegendOption;
   chartSelection: ChartSelection;
   legendsBounds: Rectangle;
   contentBounds: Rectangle;
   // true when the y and y2 titles are a horizontal row above the plot (modern chart), sent by
   // the server rather than detected from the bounds
   titleLane: boolean;
   // the part of the title row inside contentBounds (0 for a classic chart or a row that sits
   // entirely above it)
   titleLaneHeight: number;
   // false when the server's hyperlink.indicator is not "true": the modern look then shows no
   // hover cue, touch dot or pointer for a link. Absent (an older model) means true.
   hyperlinkIndicator?: boolean;
   chartType: number;
   multiStyles: boolean;
   enableAdhoc: boolean;
   clearCanvasSubject: Subject<any>;
   showValues: boolean;
   invalid?: boolean;
   changedByScript?: boolean;
   hasLegend?: boolean;
   readonly plotHighlightEnabled?: boolean;
   scatterMatrix?: boolean;
   wordCloud: boolean;
   webMap?: boolean;
   navEnabled?: boolean;
   noData?: boolean;
   errorFormat?: FormatInfoModel;
   readonly mapInfo?: boolean;
   // server-resolved effective style; never "AUTO" (the design-only default is resolved server-side)
   tooltipStyle?: "DEFAULT" | "CARD";
   snapTooltip?: boolean;
   // server-resolved per chart: graph.svg.inline if set, else the chart's own mark
   inlineSvg?: boolean;
}
