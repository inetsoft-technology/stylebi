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

export interface RichTitleRunModel {
   text: string;
   x: number;
   top: number;
   width: number;
   height: number;
   ascent: number;
   cssFont: string;
   color: string;
   decoration?: string;
   kind?: "symbol" | "badge" | "key" | "progress" | "icon" | "trend";
   path?: string;
   badge?: RichTitleBadgeModel;
   tooltip?: string;
   label?: string;
   entries?: RichTitleKeyEntryModel[];
   more?: string;
   moreX?: number;
   moreTop?: number;
   // a progress bar's track colour, and its fill's width in px
   trackColor?: string;
   fillWidth?: number;
   // an icon's or a trend's filled paths, in px from the run's top left, drawn in order
   shapes?: RichTitleShapeModel[];
}

export interface RichTitleShapeModel {
   path: string;
   color: string;
   // absent when opaque
   opacity?: number;
}

export interface RichTitleKeyEntryModel {
   label: string;
   textX: number;
   top?: number;
   swatchX: number;
   swatchTop: number;
   swatchWidth: number;
   swatchHeight: number;
   swatch?: string;
}

export interface RichTitleBadgeModel {
   background: string;
   radius: number;
   textX: number;
   textTop: number;
   textHeight: number;
   symbol?: RichTitleRunModel;
}

export interface RichTitleLineModel {
   x: number;
   top: number;
   width: number;
   height: number;
   ascent: number;
   runs: RichTitleRunModel[];
}

export interface RichTitleCellModel {
   row: number;
   col: number;
   rowSpan: number;
   colSpan: number;
   x: number;
   y: number;
   width: number;
   height: number;
   background?: string;
   radius: number;
   boxX: number;
   boxY: number;
   boxWidth: number;
   boxHeight: number;
   lines: RichTitleLineModel[];
}

export interface RichTitleModel {
   width: number;
   columnWidths: number[];
   rowHeights: number[];
   columnGap: number;
   rowGap: number;
   contentHeight: number;
   laneHeight: number;
   offsetY: number;
   // true when the title draws less than its whole text
   shortened?: boolean;
   // the width the rows beside the strip's way back keep clear; absent for none
   lead?: number;
   cells: RichTitleCellModel[];
}
