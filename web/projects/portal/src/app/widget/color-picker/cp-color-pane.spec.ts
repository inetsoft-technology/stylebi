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
import { TestBed } from "@angular/core/testing";
import { ColorPane } from "./cp-color-pane.component";
import { DefaultPalette } from "./default-palette";

describe("Color Picker Unit Test", () => {
   let modalService: any;
   let recentColorService: any;
   let colorPane: ColorPane;

   beforeEach(() => {
      modalService = { open: vi.fn() };
      recentColorService = { colorSelected: vi.fn() };
   });

   //for Bug #20049
   it("recent color is emited correctly", () => new Promise<void>((done) => {
      colorPane = new ColorPane(modalService, recentColorService);
      let counter = 0;
      let colors = ["#00ff00", "#ff00ff", "#00ff00"];
      colorPane.colorChanged.subscribe((value: string) => {
         expect(value).toEqual(colors[counter++]);

         if(counter == colors.length) {
            done();
         }
      });

      colorPane.selectColor("#00ff00");
      colorPane.selectColor("#ff00ff");
      colorPane.selectColor("#00ff00");
   }));

   //Bug #20721
   it("should support to set color", () => new Promise<void>((done) => {
      colorPane = new ColorPane(modalService, recentColorService);
      colorPane.colorChanged.subscribe((value: string) => {
         expect(value).toEqual("#111111");

         done();
      });
      colorPane.setColorValue("111111");
   }));
});

// #84086 (T-5, C-4, C-11, C-12, G-8): the framed card is opt-in and Modern only; the marker class
// is the product's own binding (color == swatch), which this issue does not change.
describe("ColorPane framed and selected marker [#84086]", () => {
   function render(color: string, framed: boolean, modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      const fixture = TestBed.createComponent(ColorPane);
      fixture.componentInstance.palette = DefaultPalette.MODERN_PALETTE;
      fixture.componentInstance.color = color;
      fixture.componentInstance.framed = framed;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   function marked(el: HTMLElement): HTMLElement[] {
      return Array.from(el.querySelectorAll<HTMLElement>(
         ".color-picker-palette-row:not(.color-picker-recent) .color-picker-selected"));
   }

   beforeEach(() => TestBed.configureTestingModule({ imports: [ColorPane] }));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("adds the frame class only when framed is set and Modern is on (CF-1)", () => {
      expect(render("#000000", true, true).querySelector(".color-picker-palette--framed"))
         .not.toBeNull();
   });

   it("adds no frame class when framed is not set (C-15c)", () => {
      expect(render("#000000", false, true).querySelector(".color-picker-palette--framed"))
         .toBeNull();
   });

   it("adds no frame class in the classic look (C-13)", () => {
      expect(render("#000000", true, false).querySelector(".color-picker-palette--framed"))
         .toBeNull();
   });

   it("marks exactly the black palette swatch for \"#000000\" (C-12)", () => {
      const swatches = marked(render("#000000", true, true));

      expect(swatches).toHaveLength(1);
      expect(swatches[0].style.backgroundColor).toBe("rgb(0, 0, 0)");
   });

   it("marks exactly the white palette swatch for \"#ffffff\" (C-11)", () => {
      const swatches = marked(render("#ffffff", true, true));

      expect(swatches).toHaveLength(1);
      expect(swatches[0].style.backgroundColor).toBe("rgb(255, 255, 255)");
   });

   it("marks no swatch for a color that is not in the palette (C-12)", () => {
      expect(marked(render("#123456", true, true))).toHaveLength(0);
   });
});

// #84144: the swatches select on mousedown; a keyboard press (Enter/Space on a focused button)
// arrives as a click with detail 0 and must select too, without a second select after a mouse click.
describe("ColorPane keyboard access [#84144]", () => {
   function render(): { fixture: any, pane: ColorPane, el: HTMLElement } {
      const fixture = TestBed.createComponent(ColorPane);
      fixture.componentInstance.palette = DefaultPalette.MODERN_PALETTE;
      fixture.componentInstance.color = "#000000";
      fixture.detectChanges();
      return { fixture, pane: fixture.componentInstance, el: fixture.nativeElement as HTMLElement };
   }

   function swatch(el: HTMLElement): HTMLButtonElement {
      return el.querySelector<HTMLButtonElement>(
         ".color-picker-palette-row:not(.color-picker-recent) button.color-picker-swatch");
   }

   beforeEach(() => TestBed.configureTestingModule({ imports: [ColorPane] }));

   it("selects a swatch on a keyboard click (detail 0)", () => {
      const { pane, el } = render();
      const spy = vi.spyOn(pane, "selectColor");

      swatch(el).dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 0 }));

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("selects once for a mouse press: mousedown selects, the click that follows does not", () => {
      const { pane, el } = render();
      const spy = vi.spyOn(pane, "selectColor");

      swatch(el).dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      swatch(el).dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 1 }));

      expect(spy).toHaveBeenCalledTimes(1);
   });

   it("opens the color editor from the keyboard", () => {
      const { pane, el } = render();
      const spy = vi.spyOn(pane, "openColorEditor").mockImplementation(() => {});
      const opener = el.querySelector<HTMLElement>("img.color-cell");

      expect(opener.getAttribute("role")).toBe("button");
      expect(opener.tabIndex).toBe(0);
      opener.dispatchEvent(new KeyboardEvent("keydown", { key: "Enter", bubbles: true }));

      expect(spy).toHaveBeenCalledTimes(1);
   });
});
