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
 * ColorCell.imageSrc: the tile on the Color shelf for a frame drawn from an image. A frame with no
 * image of its own showed the pastel tile of the categorical frame (the default), so a measure on
 * Color, which gets Teal in a modern dashboard, looked like a category field.
 *
 * Not rendered: imageSrc is a plain getter of the frame's class name.
 */
import { existsSync } from "fs";
import { dirname, join } from "path";
import { fileURLToPath } from "url";
import * as models from "../../../../common/data/visual-frame-model";
import { TestBed } from "@angular/core/testing";
import { ColorCell } from "./color-cell.component";

const __dirname = dirname(fileURLToPath(import.meta.url));
const assets = join(__dirname, "../../../../../assets");

const CATEGORICAL = "assets/color_categorical.png";

// the frames the cell draws itself, as colours or a gradient, or with its own markup
const NOT_AN_IMAGE = new Set([
   "ColorFrameModel", "StaticColorModel", "CategoricalColorModel", "GradientColorModel",
   "HSLColorModel", "BrightnessColorModel", "SaturationColorModel"
]);

function imageOf(frame: models.ColorFrameModel): string {
   const cell = new ColorCell();
   cell.frameModel = frame;
   return cell.imageSrc;
}

describe("ColorCell imageSrc", () => {
   it("should show the categorical tile for the categorical frame", () => {
      expect(imageOf(new models.CategoricalColorModel())).toBe(CATEGORICAL);
   });

   it("should show the modern ramps' own tiles, not the categorical one", () => {
      expect(imageOf(new models.TealColorModel())).toBe("assets/color_Teal.png");
      expect(imageOf(new models.AmberColorModel())).toBe("assets/color_Amber.png");
      expect(imageOf(new models.VarianceColorModel())).toBe("assets/color_Variance.png");
   });

   // a frame added without a tile would fall back to the categorical one without a sound
   it("should give every frame that is drawn from an image a tile of its own that exists", () => {
      const checked: string[] = [];

      for(const [name, Model] of Object.entries(models)) {
         if(!name.endsWith("ColorModel") || NOT_AN_IMAGE.has(name)) {
            continue;
         }

         const src = imageOf(new (Model as new () => models.ColorFrameModel)());

         expect(src, name).not.toBe(CATEGORICAL);
         expect(existsSync(join(assets, src.replace(/^assets\//, ""))), `${name}: ${src}`).toBe(true);
         checked.push(name);
      }

      // the sequential, diverging and modern ramps are all covered
      expect(checked).toEqual(expect.arrayContaining(
         ["BluesColorModel", "SpectralColorModel", "RainbowColorModel", "TealColorModel",
          "AmberColorModel", "VarianceColorModel"]));
   });
});

// Bug #83489: the Mixed swatch and the ringed static swatch.
describe("ColorCell mixed and ring [#83489]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function render(modern: boolean, props: Partial<ColorCell>): HTMLElement {
      document.body.classList.toggle("viz-shell", modern);
      const fixture = TestBed.createComponent(ColorCell);
      const frame = new models.StaticColorModel();
      frame.color = "#336699";
      fixture.componentInstance.frameModel = frame;
      Object.assign(fixture.componentInstance, props);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   beforeEach(() => TestBed.configureTestingModule({}));

   it("draws Mixed as a diagonal two-colour swatch in a modern dashboard", () => {
      const el = render(true, { isMixed: true });
      expect(el.querySelectorAll(".color-cell__mixed svg polygon").length).toBe(2);
      expect(el.querySelector(".color-cell__categorical-1")).not.toBeNull();
      expect(el.querySelector(".color-cell__categorical-2")).not.toBeNull();
      expect(el.querySelector(".visual-cell")).toBeNull();
   });

   it("draws nothing for Mixed in a classic dashboard", () => {
      const el = render(false, { isMixed: true });
      expect(el.querySelector(".color-cell__mixed")).toBeNull();
      expect(el.querySelector("svg")).toBeNull();
   });

   it("rings a static swatch at the cell size when ring is set, and not otherwise", () => {
      const ringed = render(true, { ring: true, cellWidth: 13, cellHeight: 13 })
         .querySelector<HTMLElement>(".visual-cell");
      expect(ringed.classList.contains("color-cell__ring")).toBe(true);
      expect(ringed.style.width).toBe("13px");
      expect(ringed.style.height).toBe("13px");

      const plain = render(true, {}).querySelector<HTMLElement>(".visual-cell");
      expect(plain.classList.contains("color-cell__ring")).toBe(false);
      expect(plain.style.width).toBe("");
   });

   it("paints the swatchColor over the frame colour", () => {
      const el = render(true, { ring: true, swatchColor: "#ff0000" }).querySelector<HTMLElement>(".visual-cell");
      expect(el.style.backgroundColor).toBe("rgb(255, 0, 0)");
   });
});

// Issue #83363: the reversed class mirrors a ramp image only when the input is set.
describe("ColorCell reversed [#83363]", () => {
   beforeEach(() => TestBed.configureTestingModule({}));

   function img(reversed?: boolean): HTMLImageElement {
      const fixture = TestBed.createComponent(ColorCell);
      fixture.componentInstance.frameModel = new models.TealColorModel();

      if(reversed !== undefined) {
         fixture.componentInstance.reversed = reversed;
      }

      fixture.detectChanges();
      return fixture.nativeElement.querySelector("img");
   }

   it("does not mirror the image by default", () => {
      expect(img().classList.contains("color-cell__img--reversed")).toBe(false);
   });

   it("mirrors the image with the input", () => {
      const el = img(true);
      expect(el.getAttribute("src")).toBe("assets/color_Teal.png");
      expect(el.classList.contains("color-cell__img--reversed")).toBe(true);
   });

   it("does not mirror the image when the input is false", () => {
      expect(img(false).classList.contains("color-cell__img--reversed")).toBe(false);
   });
});

// Feature #85036: a dark chart's cell shows Teal and Amber with the dark stops
describe("ColorCell dark [#85036]", () => {
   function darkImageOf(frame: models.ColorFrameModel): string {
      const cell = new ColorCell();
      cell.frameModel = frame;
      cell.dark = true;
      return cell.imageSrc;
   }

   it("shows the dark tiles of Teal and Amber, which exist", () => {
      for(const [frame, src] of [
         [new models.TealColorModel(), "assets/color_Teal_dark.png"],
         [new models.AmberColorModel(), "assets/color_Amber_dark.png"]
      ] as [models.ColorFrameModel, string][]) {
         expect(darkImageOf(frame)).toBe(src);
         expect(existsSync(join(assets, "..", src))).toBe(true);
      }
   });

   it("shows the same tile for any other ramp", () => {
      for(const frame of [new models.VarianceColorModel(), new models.BluesColorModel(),
                          new models.CategoricalColorModel()])
      {
         expect(darkImageOf(frame)).toBe(imageOf(frame));
      }
   });
});
