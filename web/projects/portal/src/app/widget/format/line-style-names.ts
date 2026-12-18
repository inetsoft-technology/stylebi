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

/**
 * Accessible names of the line styles of the line-style pickers (Bug #84563), which draw a line
 * preview and no text. Keyed by the style name (LineStyle constants).
 */
export const LINE_STYLE_NAMES: {[style: string]: string} = {
   "NONE": "_#(js:None)",
   "ULTRA_THIN_LINE": "_#(js:Ultra thin line)",
   "THIN_THIN_LINE": "_#(js:Very thin line)",
   "THIN_LINE": "_#(js:Thin line)",
   "MEDIUM_LINE": "_#(js:Medium line)",
   "THICK_LINE": "_#(js:Thick line)",
   "DOUBLE_LINE": "_#(js:Double line)",
   "DOT_LINE": "_#(js:Dotted line)",
   "DASH_LINE": "_#(js:Dashed line)",
   "MEDIUM_DASH": "_#(js:Medium dashed line)",
   "LARGE_DASH": "_#(js:Large dashed line)",
   "RAISED_3D": "_#(js:Raised line)",
   "LOWERED_3D": "_#(js:Lowered line)",
   "DOUBLE_3D_RAISED": "_#(js:Double raised line)",
   "DOUBLE_3D_LOWERED": "_#(js:Double lowered line)",
   "Default": "_#(js:Default)"
};

/** The name of a picker's trigger: the field label and the selected style. */
export function lineStyleTriggerName(label: string, styleName: string): string {
   return label ? label + ": " + styleName : styleName;
}
