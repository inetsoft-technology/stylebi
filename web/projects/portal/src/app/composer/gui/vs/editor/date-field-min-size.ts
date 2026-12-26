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
import { densityMetrics } from "../../../../vsobjects/objects/calendar/date-field-layout";

/** The minimum object width of a Date field (Bug #85437). */
export const DATE_FIELD_MIN_WIDTH = 120;

/**
 * The closed field height of a calendar model: the server's value, else the density metric
 * (26 / 30 / 20 at compact / comfortable / dense). It does not depend on the pointer.
 */
export function dateFieldClosedHeight(model: {dateFieldHeight?: number, vizDensity?: string}): number {
   return model?.dateFieldHeight || densityMetrics(model?.vizDensity).boxHeight;
}

/** The minimum size the Composer allows a Date field; the height is the closed field height. */
export function dateFieldMinSize(model: {dateFieldHeight?: number, vizDensity?: string})
   : {width: number, height: number}
{
   return {width: DATE_FIELD_MIN_WIDTH, height: dateFieldClosedHeight(model)};
}

/**
 * Raise a resized width or height to the Date field minimum. A dimension the resize did not
 * change is left as it is, so a stored height that is smaller than the closed field height is
 * never changed by a width-only resize (it renders clipped at the bottom).
 */
export function clampDateFieldSize(width: number, height: number, startWidth: number,
                                   startHeight: number,
                                   model: {dateFieldHeight?: number, vizDensity?: string})
   : {width: number, height: number}
{
   const min = dateFieldMinSize(model);

   return {
      width: width !== startWidth ? Math.max(width, min.width) : width,
      height: height !== startHeight ? Math.max(height, min.height) : height
   };
}
