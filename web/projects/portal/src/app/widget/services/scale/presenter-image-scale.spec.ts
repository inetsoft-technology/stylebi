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
import { presenterImageScale, presenterScaleParam } from "./presenter-image-scale";

describe("presenterImageScale", () => {
   it("should be 1 at a device pixel ratio and zoom of 1", () => {
      expect(presenterImageScale(1, 1)).toBe(1);
   });

   it("should follow the device pixel ratio", () => {
      expect(presenterImageScale(1, 2)).toBe(2);
   });

   it("should follow the zoom", () => {
      expect(presenterImageScale(1.4, 1)).toBe(2);
      expect(presenterImageScale(2, 1)).toBe(2);
   });

   it("should round a fractional factor up", () => {
      expect(presenterImageScale(1, 1.25)).toBe(2);
      expect(presenterImageScale(1.2, 2)).toBe(3);
   });

   it("should limit the scale to 3", () => {
      expect(presenterImageScale(2, 3)).toBe(3);
      expect(presenterImageScale(1, 4)).toBe(3);
   });

   it("should stay at 1 when the factor is below 1", () => {
      expect(presenterImageScale(0.6, 1)).toBe(1);
   });

   it("should ignore floating point noise from the accumulated zoom", () => {
      expect(presenterImageScale(1.0000000000000002, 1)).toBe(1);
      expect(presenterImageScale(1.9999999999999998, 1)).toBe(2);
      expect(presenterImageScale(1.9999999999999998, 1.5)).toBe(3);
   });

   it("should default missing or invalid inputs to 1", () => {
      expect(presenterImageScale(undefined, 1)).toBe(1);
      expect(presenterImageScale(NaN, 1)).toBe(1);
      expect(presenterImageScale(1, 0)).toBe(1);
   });
});

describe("presenterScaleParam", () => {
   it("should keep the original url at 1x", () => {
      expect(presenterScaleParam(1)).toBe("");
   });

   it("should request a higher scale", () => {
      expect(presenterScaleParam(2)).toBe("&scale=2");
   });
});
