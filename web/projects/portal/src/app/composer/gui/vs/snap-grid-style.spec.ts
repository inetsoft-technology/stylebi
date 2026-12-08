/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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

import {
   isDarkGuideLine,
   readSnapGridColors,
   SNAP_GRID_FALLBACK,
   snapGridBackgroundImage,
   snapGridDotColor,
   SnapGridColorCache,
} from "./snap-grid-style";

// The string both panes built before the colour was a parameter, for a 20px grid.
const LIGHT_GRID_20 = "url" + "(data:image/svg+xml;charset=UTF-8,%3Csvg%20xmlns%3D%22http%3A%2F%2Fwww.w3.org%2F2000%2Fsvg%22%20width%3D%22"
   + 20 + "%22%20height%3D%22" + 20 + "%22%3E%3Ccircle%20cx%3D%220.5%22%20cy%3D%220.5%22%20r%3D%220.5%22%20stroke-width%3D%220%22%20fill%3D%22%23999%22%2F%3E%3C%2Fsvg%3E)";

afterEach(() => vi.restoreAllMocks());

describe("snap grid style", () => {
   it("lightGridIsTodaysString", () => {
      expect(snapGridBackgroundImage(20, "#999")).toBe(LIGHT_GRID_20);
   });

   it("darkDotIsEncoded", () => {
      expect(snapGridBackgroundImage(20, "#FFFFFF4D")).toContain("fill%3D%22%23FFFFFF4D%22");
   });

   it("gridFallsBackWhenTheTokensAreEmpty", () => {
      const spy = vi.spyOn(window, "getComputedStyle").mockReturnValue({
         getPropertyValue: () => "",
      } as any);
      const expected = {light: SNAP_GRID_FALLBACK, dark: SNAP_GRID_FALLBACK};

      expect(readSnapGridColors(document.createElement("div"))).toEqual(expected);
      expect(expected).toEqual({light: "#999", dark: "#999"});

      spy.mockClear();
      expect(readSnapGridColors(null)).toEqual(expected);
      expect(readSnapGridColors({} as any)).toEqual(expected);
      expect(spy).not.toHaveBeenCalled();
   });

   it("readsTheTokensFromTheElement", () => {
      vi.spyOn(window, "getComputedStyle").mockReturnValue({
         getPropertyValue: (name: string) =>
            name === "--inet-composer-snap-grid-light" ? " #999 " : "#FFFFFF4D",
      } as any);

      expect(readSnapGridColors(document.createElement("div")))
         .toEqual({light: "#999", dark: "#FFFFFF4D"});
   });

   it("cacheKeepsTheFirstRealElementRead", () => {
      let light = "#111";
      vi.spyOn(window, "getComputedStyle").mockImplementation(() => ({
         getPropertyValue: (name: string) =>
            name === "--inet-composer-snap-grid-light" ? light : "#222",
      } as any));
      const cache = new SnapGridColorCache();

      expect(cache.get(document.createElement("div"))).toEqual({light: "#111", dark: "#222"});
      light = "#333";
      expect(cache.get(document.createElement("section"))).toEqual({light: "#111", dark: "#222"});
   });

   it("cacheDoesNotKeepAMissingElement", () => {
      let light = "#111";
      vi.spyOn(window, "getComputedStyle").mockImplementation(() => ({
         getPropertyValue: (name: string) =>
            name === "--inet-composer-snap-grid-light" ? light : "#222",
      } as any));
      const cache = new SnapGridColorCache();
      const fallback = {light: SNAP_GRID_FALLBACK, dark: SNAP_GRID_FALLBACK};

      expect(cache.get(null)).toEqual(fallback);
      expect(cache.get(undefined)).toEqual(fallback);
      expect(cache.get({} as any)).toEqual(fallback);
      expect(cache.get(document.createElement("div"))).toEqual({light: "#111", dark: "#222"});
      light = "#333";
      expect(cache.get(document.createElement("div"))).toEqual({light: "#111", dark: "#222"});
   });

   it("dotColorFollowsGuideLineColor", () => {
      const colors = {light: "L", dark: "D"};
      expect(snapGridDotColor(colors, "#ffffff")).toBe("D");
      expect(snapGridDotColor(colors, "#000000")).toBe("L");
      expect(snapGridDotColor(colors, undefined)).toBe("L");
   });

   it("darkGuideLineIsTheLightContrastColor", () => {
      expect(isDarkGuideLine("#ffffff")).toBe(true);
      expect(isDarkGuideLine("#000000")).toBe(false);
      expect(isDarkGuideLine(undefined)).toBe(false);
   });
});
