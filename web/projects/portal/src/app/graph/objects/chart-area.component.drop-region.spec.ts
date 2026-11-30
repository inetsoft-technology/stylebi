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
import "@angular/compiler";
import { ChartArea } from "./chart-area.component";

// jsdom cannot resolve the cascade, so these feed getDropRegionColors computed values directly; where
// the tokens resolve (authoring roots) and where they stay empty is guarded by the SCSS text test and
// the live computed-style check.
function colorsFor(stroke: string, halo: string) {
   const element = document.createElement("canvas");
   const component: any = Object.create(ChartArea.prototype);
   component.dropRegionCanvas = { nativeElement: element };
   const values: any = {
      "--inet-composer-drop-region-stroke": stroke,
      "--inet-composer-drop-region-halo": halo,
   };
   const spy = vi.spyOn(window, "getComputedStyle").mockReturnValue(
      <any> { getPropertyValue: (name: string) => values[name] });

   try {
      return component.getDropRegionColors();
   }
   finally {
      spy.mockRestore();
   }
}

describe("chart area drop region colours", () => {
   it("viewerKeepsTodaysStroke", () => {
      expect(colorsFor("", "")).toBeNull();
      expect(colorsFor("  ", "  ")).toBeNull();
   });

   it("themedKeepsTodaysStroke", () => {
      expect(colorsFor("#123C44", "  ")).toBeNull();
      expect(colorsFor("", "#FFFFFF")).toBeNull();
   });

   it("authoringReturnsTrimmedColors", () => {
      expect(colorsFor(" #123C44 ", "  #FFFFFF\n")).toEqual({ stroke: "#123C44", halo: "#FFFFFF" });
   });
});
