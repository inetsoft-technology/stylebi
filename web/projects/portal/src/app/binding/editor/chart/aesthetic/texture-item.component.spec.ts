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
import { TestBed } from "@angular/core/testing";
import { ChartConfig } from "../../../../common/util/chart-config";
import { TEXTURE_PATTERNS } from "./texture-patterns";
import { TextureItem } from "./texture-item.component";
import { TexturePatternContext } from "./texture-pattern-context";

describe("TextureItem", () => {
   // the modern (upright svg) patterns, unless a test asks for the classic icons
   function render(texture: number, modern: boolean = true): HTMLElement {
      const fixture = TestBed.createComponent(TextureItem);
      fixture.componentInstance.texture = texture;
      fixture.componentInstance.modern = modern;
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   beforeEach(() => TestBed.configureTestingModule({}));

   describe("classic", () => {
      const CLASSIC_ICONS = [
         "shape-pattern-solid-icon", "shape-pattern-R60-thin-dense-icon",
         "shape-pattern-cross-thin-dense-icon", "shape-pattern-L30-thin-sparse-icon",
         "shape-pattern-L30-thick-dense-icon", "shape-pattern-R30-thin-sparse-icon",
         "shape-pattern-cross-thick-sparse-icon", "shape-pattern-R30-thin-dense-icon",
         "shape-pattern-L30-thick-sparse-icon", "shape-pattern-L60-thin-sparse-icon",
         "shape-pattern-R60-thick-dense-icon", "shape-pattern-R60-thin-sparse-icon",
         "shape-pattern-L60-thick-dense-icon", "shape-pattern-L30-thin-dense-icon",
         "shape-pattern-cross-thick-dense-icon", "shape-pattern-R30-thick-dense-icon",
         "shape-pattern-R30-thick-sparse-icon", "shape-pattern-cross-thin-sparse-icon",
         "shape-pattern-L60-thick-sparse-icon", "shape-pattern-L60-thin-dense-icon",
         "shape-pattern-R60-thick-sparse-icon"
      ];

      it("shows the icon font pattern of each texture, with no svg", () => {
         ChartConfig.TEXTURE_STYLES.forEach((style, i) => {
            const el = render(style, false);
            const icon = el.querySelector("i");

            expect(icon).not.toBeNull();
            expect(icon.classList.contains(CLASSIC_ICONS[i])).toBe(true);
            expect(icon.classList.contains("icon-size-medium")).toBe(true);
            expect(el.querySelector("svg")).toBeNull();
         });
      });

      it("is the default with no input and no context", () => {
         const fixture = TestBed.createComponent(TextureItem);
         fixture.componentInstance.texture = 3;
         fixture.detectChanges();

         expect(fixture.nativeElement.querySelector("i.shape-pattern-L30-thick-dense-icon"))
            .not.toBeNull();
         expect(fixture.nativeElement.querySelector("svg")).toBeNull();
      });
   });

   describe("pattern context", () => {
      function renderIn(context: TexturePatternContext, modern: boolean = null): HTMLElement {
         TestBed.configureTestingModule({
            providers: [{ provide: TexturePatternContext, useValue: context }]
         });
         const fixture = TestBed.createComponent(TextureItem);
         fixture.componentInstance.texture = 3;
         fixture.componentInstance.modern = modern;
         fixture.detectChanges();
         return fixture.nativeElement;
      }

      it("shows the modern patterns when the chart is modern", () => {
         const context = new TexturePatternContext();
         context.modern.set(true);
         const el = renderIn(context);

         expect(el.querySelector("svg")).not.toBeNull();
         expect(el.querySelector("i")).toBeNull();
      });

      it("shows the classic icons when the chart is classic", () => {
         const el = renderIn(new TexturePatternContext());

         expect(el.querySelector("i")).not.toBeNull();
         expect(el.querySelector("svg")).toBeNull();
      });

      it("lets the input override the context", () => {
         const context = new TexturePatternContext();
         context.modern.set(true);

         expect(renderIn(context, false).querySelector("i")).not.toBeNull();
      });
   });

   it("has a design for each of the 20 patterns", () => {
      // the solid fill (-1) plus the patterns 0 to 19
      expect(ChartConfig.TEXTURE_STYLES.length).toBe(TEXTURE_PATTERNS.length + 1);
      expect(ChartConfig.TEXTURE_STYLES[0]).toBe(-1);
   });

   it("draws the solid fill as one square in a frame", () => {
      const el = render(-1);

      expect(el.querySelectorAll("g").length).toBe(0);
      // the fill and the frame
      expect(el.querySelectorAll("rect").length).toBe(2);
      expect(el.querySelector("rect[width='16']")).not.toBeNull();
   });

   it("draws every pattern differently, with no diagonal line", () => {
      const seen = new Set<string>();

      for(const style of ChartConfig.TEXTURE_STYLES.slice(1)) {
         const el = render(style);

         expect(el.querySelectorAll("g").length).toBeGreaterThan(0);
         expect(el.querySelector("line")).toBeNull();
         // the stripes of the old patterns were lines at an angle; nothing is rotated
         expect(el.innerHTML).not.toContain("rotate");
         // svg paint references (url(#id)) break under a <base href> in some browsers
         expect(el.innerHTML).not.toContain("url(");

         const html = el.querySelector("svg svg").innerHTML.replace(/<!--.*?-->/g, "");
         expect(seen.has(html)).toBe(false);
         seen.add(html);
      }

      expect(seen.size).toBe(TEXTURE_PATTERNS.length);
   });

   it("starts the tiles at the bottom-left corner of the swatch", () => {
      for(let i = 0; i < TEXTURE_PATTERNS.length; i++) {
         const el = render(i);
         const tiles = Array.from(el.querySelectorAll("g")).map(g => {
            const m = /translate\(([-\d.e]+) ([-\d.e]+)\) scale\(([\d.]+)\)/
               .exec(g.getAttribute("transform"));
            return { x: Number(m[1]), y: Number(m[2]), scale: Number(m[3]) };
         });
         const scale = tiles[0].scale;
         const h = TEXTURE_PATTERNS[i].h * scale;

         // the lowest row of tiles ends at the bottom of the 16px swatch, the first column
         // starts at its left, and the whole swatch is covered
         expect(Math.max(...tiles.map(t => t.y)) + h).toBeCloseTo(16, 5);
         expect(Math.min(...tiles.map(t => t.x))).toBe(0);
         expect(Math.min(...tiles.map(t => t.y))).toBeLessThanOrEqual(0.01);
      }
   });

   it("shows at least two tiles across, so a large tile is not cut off", () => {
      for(let i = 0; i < TEXTURE_PATTERNS.length; i++) {
         const el = render(i);
         const xs = new Set(Array.from(el.querySelectorAll("g"))
            .map(g => /translate\(([-\d.e]+)/.exec(g.getAttribute("transform"))[1]));

         expect(xs.size).toBeGreaterThanOrEqual(2);
      }
   });

   it("treats an unknown texture as the solid fill", () => {
      expect(render(999).querySelectorAll("g").length).toBe(0);
   });
});

// Bug #83489: the size input of the per-measure tile.
describe("TextureItem size [#83489]", () => {
   beforeEach(() => TestBed.configureTestingModule({}));

   function render(modern: boolean, size: number | null): HTMLElement {
      const fixture = TestBed.createComponent(TextureItem);
      fixture.componentInstance.texture = ChartConfig.TEXTURE_STYLES[1];
      fixture.componentInstance.modern = modern;
      fixture.componentInstance.size = size;
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   it("draws the modern svg at the size over the same 20-unit viewBox", () => {
      const svg = render(true, 13).querySelector("svg");
      expect(svg.getAttribute("width")).toBe("13");
      expect(svg.getAttribute("height")).toBe("13");
      expect(svg.getAttribute("viewBox")).toBe("0 0 20 20");
   });

   it("keeps the 20px svg when no size is given", () => {
      const svg = render(true, null).querySelector("svg");
      expect(svg.getAttribute("width")).toBe("20");
   });

   it("sizes the classic icon by font-size and drops icon-size-medium only when sized", () => {
      const sized = render(false, 13).querySelector("i");
      expect(sized.style.fontSize).toBe("13px");
      expect(sized.classList.contains("icon-size-medium")).toBe(false);

      const plain = render(false, null).querySelector("i");
      expect(plain.classList.contains("icon-size-medium")).toBe(true);
      expect(plain.hasAttribute("style")).toBe(false);
   });
});
