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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import * as V from "../../../../common/data/visual-frame-model";
import { StyleConstants } from "../../../../common/util/style-constants";
import { ShapeCell } from "./shape-cell.component";

describe("ShapeCell", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   let fixture: ComponentFixture<ShapeCell>;

   function render(frame: V.VisualFrameModel, isMixed: boolean = false): HTMLElement {
      fixture = TestBed.createComponent(ShapeCell);
      fixture.componentInstance.frameModel = frame;
      fixture.componentInstance.isMixed = isMixed;
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   beforeEach(() => TestBed.configureTestingModule({}));

   it("draws a from-data shape as a triangle, circle and square, with no frame of its own", () => {
      const el = render(new V.CategoricalShapeModel());
      const glyph = el.querySelector("svg.shape-cell__glyph");

      expect(glyph).not.toBeNull();
      expect(glyph.querySelector("polygon")).not.toBeNull();
      expect(glyph.querySelector("circle")).not.toBeNull();
      expect(glyph.querySelector("rect")).not.toBeNull();
      // the tile's border is the only frame: nothing is stroked inside it
      expect(glyph.querySelector("[stroke]")).toBeNull();
   });

   it("draws from-data textures and lines without an inner frame", () => {
      const texture = render(new V.CategoricalTextureModel());
      expect(texture.querySelectorAll("svg.shape-cell__glyph rect").length).toBe(9);
      expect(texture.querySelector("svg.shape-cell__glyph [stroke]")).toBeNull();

      const line = render(new V.CategoricalLineModel());
      expect(line.querySelectorAll("svg.shape-cell__glyph rect").length).toBe(15);
      expect(line.querySelector("svg.shape-cell__glyph [stroke]")).toBeNull();
   });

   it("draws a static 'none' shape (a polygon map's default) as a crossed-out circle", () => {
      const none = new V.StaticShapeModel();
      none.shape = StyleConstants.NIL + "";
      const el = render(none);

      expect(el.querySelector("svg.shape-cell__glyph--none")).not.toBeNull();
      expect(el.querySelector("shape-item")).toBeNull();
      expect(el.firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:No shape))");

      // a real static shape still goes through shape-item
      const circle = render(new V.StaticShapeModel());
      expect(circle.querySelector("svg.shape-cell__glyph--none")).toBeNull();
      expect(circle.querySelector("shape-item")).not.toBeNull();
   });

   it("names the state in the tooltip", () => {
      expect(render(new V.StaticShapeModel()).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Static shape))");
      expect(render(new V.StaticShapeModel(), true).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Mixed shapes))");
      expect(render(new V.CategoricalShapeModel()).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Shape from data))");
      expect(render(new V.CategoricalTextureModel()).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Texture from data))");
      expect(render(new V.StaticLineModel()).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Static line))");
      expect(render(new V.CategoricalLineModel()).firstElementChild.getAttribute("title"))
         .toBe("_#(js:Edit Shape) (_#(js:Line from data))");
   });
});

// Bug #83489: the per-measure tile draws the glyph through the size input, with no title of its own.
describe("ShapeCell size and showTitle [#83489]", () => {
   beforeEach(() => {
      document.body.classList.add("viz-shell");
      TestBed.configureTestingModule({});
   });
   afterEach(() => document.body.classList.remove("viz-shell"));

   function render(frame: V.VisualFrameModel, props: Partial<ShapeCell> = {}): HTMLElement {
      const fixture = TestBed.createComponent(ShapeCell);
      fixture.componentInstance.frameModel = frame;
      Object.assign(fixture.componentInstance, props);
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   it("has no title when showTitle is false, and the title by default", () => {
      expect(render(new V.StaticShapeModel(), { showTitle: false }).firstElementChild.hasAttribute("title"))
         .toBe(false);
      expect(render(new V.StaticShapeModel()).firstElementChild.hasAttribute("title")).toBe(true);
   });

   it("draws the from-data glyph at 20 by default and at the size input otherwise", () => {
      const def = render(new V.CategoricalShapeModel()).querySelector("svg.shape-cell__glyph");
      expect(def.getAttribute("width")).toBe("20");
      expect(def.getAttribute("viewBox")).toBe("0 0 20 20");

      const small = render(new V.CategoricalShapeModel(), { size: 13 }).querySelector("svg.shape-cell__glyph");
      expect(small.getAttribute("width")).toBe("13");
      expect(small.getAttribute("height")).toBe("13");
      expect(small.getAttribute("viewBox")).toBe("0 0 20 20");
      expect(small.outerHTML).not.toContain("transform");
   });

   it("item size is null at the default 20, the size otherwise, and 14 or 13 per measure", () => {
      const cell = new ShapeCell();
      cell.frameModel = new V.StaticShapeModel();
      expect(cell.itemSize).toBeNull();
      cell.size = 12;
      expect(cell.itemSize).toBe(12);
      cell.perMeasure = true;
      expect(cell.itemSize).toBe(14);
      cell.frameModel = new V.StaticLineModel();
      expect(cell.itemSize).toBe(13);
   });
});
