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

import java.awt.Color;

/**
 * The resolved bar of a progress run, its sizes in px.
 * @param fixedWidth the fixed width, or 0 for a bar that takes the rest of its line.
 * @param minWidth the narrowest the bar is drawn.
 * @param height the bar's height.
 * @param track the track colour.
 * @param fraction the part of the track the fill covers, 0 to 1.
 */
public record ProgressBar(int fixedWidth, int minWidth, int height, Color track,
                          double fraction)
{
   public ProgressBar {
      // a non-finite fraction draws no fill
      fraction = Double.isFinite(fraction) ? Math.max(0, Math.min(1, fraction)) : 0;
   }
}
