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
package inetsoft.uql.viewsheet.internal.richtitle;

/**
 * What the layout needs to draw a trend run, its sizes in px.
 * @param endDot true to mark the last point, never for bars.
 * @param fixedWidth the fixed width, or 0 for a trend that takes the rest of its line.
 * @param minWidth the narrowest the trend is drawn.
 * @param height the trend's height.
 * @param scale the font scale of the title, which strokes and dots follow.
 */
public record TrendSpec(TrendPoints points, TrendRun.Type type, boolean endDot, int fixedWidth,
                        int minWidth, int height, float scale)
{
   public TrendSpec {
      endDot = endDot && type != TrendRun.Type.BARS;
   }
}
