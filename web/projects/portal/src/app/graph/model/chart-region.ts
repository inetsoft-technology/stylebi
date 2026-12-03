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
import { Point } from "../../common/data/point";

export interface ChartRegion {
   segTypes: number[][];
   pts: number[][][][];
   centroid?: Point;
   index?: number;
   tipIdx: number;
   // set instead of tipIdx (-1) when the chart has too many points for a tooltip per point
   // in the string dictionary: the key to request the tooltip from the server on hover.
   tipKey?: number;
   // for a value label, the index of the label within the point of tipKey
   tipSub?: number;
   rowIdx: number;
   metaIdx?: number;
   valIdx: number;
   hyperlinks: HyperlinkModel[];
   noselect: boolean;
   grouped: boolean;
   isAggr?: boolean;
   boundaryIdx: number;
   parentVals?: number[];
   legendItemIdx?: number;
   period?: boolean;
   selectRows?: number[];
   cornerRadius?: number;
   barDirection?: number; // 0=up, 1=down, 2=right, 3=left
   stackDimension?: number;
   outerEdgeOffset?: number;
   innerEdgeOffset?: number;
}
