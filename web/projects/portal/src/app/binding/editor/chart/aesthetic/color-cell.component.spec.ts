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
