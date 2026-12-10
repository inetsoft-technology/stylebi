/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
 * The largest scale a presenter image is requested at. The server applies the same limit.
 */
export const MAX_PRESENTER_IMAGE_SCALE = 3;

/**
 * The presenter image is a bitmap rendered on the server. Request one image pixel per device
 * pixel, i.e. the device pixel ratio times the viewsheet zoom, so it is not upscaled (and
 * blurred). The result is a whole number in [1, MAX_PRESENTER_IMAGE_SCALE].
 *
 * @param zoom  the current viewsheet zoom.
 * @param ratio the device pixel ratio, the window's by default.
 */
export function presenterImageScale(zoom: number = 1,
                                    ratio: number = typeof window !== "undefined"
                                       ? window.devicePixelRatio : 1): number
{
   const factor = (ratio || 1) * (zoom || 1);
   // The zoom is accumulated in steps of 0.2, so round away the floating point noise before
   // the ceiling to avoid a spurious step at exact integers.
   const scale = Math.ceil(Math.round(factor * 100) / 100);
   return Math.min(MAX_PRESENTER_IMAGE_SCALE, Math.max(1, scale));
}

/**
 * The query string suffix that requests a presenter image at the given scale. The 1x request
 * keeps the original url.
 */
export function presenterScaleParam(scale: number): string {
   return scale > 1 ? "&scale=" + scale : "";
}
