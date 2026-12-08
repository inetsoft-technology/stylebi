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
 * ShapeItem size input (Bug #83489, T11.1-15): the image branch takes the size as the width and
 * height of the img, never as a transform; without the input the markup is unchanged.
 */
import { TestBed } from "@angular/core/testing";
import { ChartConfig } from "../../../../common/util/chart-config";
import { ShapeItem } from "./shape-item.component";

describe("ShapeItem size [#83489 T11.1-15]", () => {
   // an uploaded image shape: not a numeric shape index, not one of the built-in icon sources
   const IMAGE = "uploaded-shape.png";

   function render(size: number | null, shape: string = IMAGE): HTMLElement {
      const fixture = TestBed.createComponent(ShapeItem);
      fixture.componentInstance.shapeStr = shape;
      if(size !== null) {
         fixture.componentInstance.size = size;
      }
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   beforeEach(() => TestBed.configureTestingModule({}));

   it("draws the image at the size, with no transform", () => {
      const el = render(14);
      const img = el.querySelector("img");

      expect(img).not.toBeNull();
      expect(img.getAttribute("src")).toBe(ChartConfig.getShapeSource(IMAGE, false));
      expect(img.style.width).toBe("14px");
      expect(img.style.height).toBe("14px");
      expect(el.innerHTML).not.toContain("transform");
   });

   it("keeps the image without inline size when no size is given", () => {
      const img = render(null).querySelector("img");

      expect(img).not.toBeNull();
      expect(img.hasAttribute("style")).toBe(false);
   });

   it("sizes a font shape by font-size and leaves it unstyled by default", () => {
      expect(render(14, "8").querySelector("i").style.fontSize).toBe("14px");
      expect(render(null, "8").querySelector("i").hasAttribute("style")).toBe(false);
   });
});
