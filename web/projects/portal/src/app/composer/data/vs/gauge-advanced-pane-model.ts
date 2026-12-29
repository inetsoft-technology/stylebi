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
import { RangePaneModel } from "./range-pane-model";

export interface GaugeAdvancedPaneModel {
   rangePaneModel: RangePaneModel;
   showValue: boolean;
   /** Whether the end marker (the dot at the end of the value) is shown on the modern faces. */
   showMarker: boolean;
   /** Whether the range indicator (outer band, strip, unlit segment tints) is drawn. */
   showRangeBand?: boolean;
   /** The target line colour as #rrggbb, or null for the face's default. */
   targetColor?: string;
   /** A target colour the colour editor cannot show; carried back unchanged on save. */
   targetColorRaw?: string;
   /** The caption text of the modern faces (empty for none). */
   caption?: string;
   /** The caption colour as #rrggbb, or null for the face's default. */
   captionColor?: string;
   /** The caption font family ("Default" for the face's default). */
   captionFontFamily?: string;
   /** The caption font size in pixels; 0 for the face's default. */
   captionFontSize?: number;
   captionBold?: boolean;
   captionItalic?: boolean;
   /** A caption colour or font the fields cannot express; carried back unchanged on save. */
   captionColorRaw?: string;
   captionFontRaw?: string;
}
