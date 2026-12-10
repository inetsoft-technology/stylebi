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
 * The accessible value of a plot-resize slider: the current size as a percent of the original plot
 * size, for example "120%". The slider minimum is the original size (initialWidthRatio /
 * initialHeightRatio), so the percent is value / minimum. Returns null, which removes the
 * attribute and leaves the native value exposed, when the minimum is undefined or 0 or when
 * either number is not finite.
 */
export function plotResizerValueText(value: number | string | null | undefined,
                                     minimum: number | null | undefined): string | null
{
   const current = Number(value);

   if(value == null || !minimum || !Number.isFinite(minimum) || !Number.isFinite(current)) {
      return null;
   }

   return Math.round(current / minimum * 100) + "%";
}
