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
import { LinearTexturePane } from "./linear-texture-pane.component";
import { TexturePatternContext } from "./texture-pattern-context";
import * as Visual from "../../../../common/data/visual-frame-model";

/**
 * Bug #83518: the Linear picker shows four swatches per row for a modern chart, a neutral
 * placeholder while the chart look is pending, and the old pictures for a classic chart, a failed
 * lookup or no signal, in both layout branches.
 */
describe("LinearTexturePane strips", () => {
   function render(context: TexturePatternContext | null, vizShell: boolean): HTMLElement {
      document.body.classList.toggle("viz-shell", vizShell);

      if(context) {
         TestBed.configureTestingModule({
            providers: [{ provide: TexturePatternContext, useValue: context }]
         });
      }

      const fixture = TestBed.createComponent(LinearTexturePane);
      fixture.componentInstance.frameModel = new Visual.LeftTiltTextureModel();
      fixture.detectChanges();
      return fixture.nativeElement;
   }

   afterEach(() => document.body.classList.remove("viz-shell"));

   for(const vizShell of [true, false]) {
      describe(vizShell ? "modern layout" : "classic layout", () => {
         it("a modern chart shows four swatches per row, in the four rows", () => {
            const context = new TexturePatternContext();
            context.set(true);
            const el = render(context, vizShell);
            const strips = el.querySelectorAll("svg.ltp-swatches");

            expect(strips.length).toBe(4);
            expect(el.querySelector("img")).toBeNull();
            strips.forEach(strip => {
               expect(strip.querySelectorAll("g.ltp-swatch").length).toBe(4);
               expect(strip.getAttribute("width")).toBe("56");
            });

            // Left Tilt: 1, 2, 3, 4 horizontal lines; Right Tilt vertical; Grid both
            const count = (row: string, cls: string) =>
               Array.from(el.querySelector(`svg[data-strip=${row}]`).querySelectorAll("g.ltp-swatch"))
                  .map(g => g.querySelectorAll(cls).length);
            expect(count("leftTilt", ".ltp-line-h")).toEqual([1, 2, 3, 4]);
            expect(count("leftTilt", ".ltp-line-v")).toEqual([0, 0, 0, 0]);
            expect(count("rightTilt", ".ltp-line-v")).toEqual([1, 2, 3, 4]);
            expect(count("rightTilt", ".ltp-line-h")).toEqual([0, 0, 0, 0]);
            expect(count("grid", ".ltp-line-h")).toEqual([1, 2, 3, 4]);
            expect(count("grid", ".ltp-line-v")).toEqual([1, 2, 3, 4]);
            // the swatches sit at x = 0, 15, 29, 44
            expect(Array.from(el.querySelector("svg[data-strip=grid]").querySelectorAll("g.ltp-swatch"))
               .map(g => g.getAttribute("transform")))
               .toEqual(["translate(0 0)", "translate(15 0)", "translate(29 0)", "translate(44 0)"]);
            // the Orientation swatches draw tiles
            const tiles = Array.from(el.querySelector("svg[data-strip=orientation]")
               .querySelectorAll("g.ltp-swatch")).map(g => g.querySelectorAll("g g").length > 0);
            expect(tiles).toEqual([true, true, true, true]);
         });

         it("clip ids are unique per pane instance", () => {
            const context = new TexturePatternContext();
            context.set(true);
            const a = render(context, vizShell);
            const ids = Array.from(a.querySelectorAll("clipPath")).map(c => c.id);
            const b = TestBed.createComponent(LinearTexturePane);
            b.componentInstance.frameModel = new Visual.LeftTiltTextureModel();
            b.detectChanges();
            const ids2 = Array.from((b.nativeElement as HTMLElement).querySelectorAll("clipPath"))
               .map(c => c.id);

            expect(ids.length).toBe(4);
            expect(ids2.length).toBe(4);
            expect(new Set([...ids, ...ids2]).size).toBe(8);
         });

         it("pending shows a neutral placeholder, never the old pictures", () => {
            const context = new TexturePatternContext();
            const el = render(context, vizShell);

            expect(context.pending()).toBe(true);
            expect(el.querySelectorAll("[data-strip=pending]").length).toBe(4);
            expect(el.querySelector("[data-strip=pending]").getAttribute("aria-hidden"))
               .toBe("true");
            expect(el.querySelector("img")).toBeNull();
            expect(el.querySelector("svg.ltp-swatches")).toBeNull();
            // the rows and radios stay usable
            expect(el.querySelectorAll("input[type=radio]").length).toBe(4);
         });

         it("a classic chart keeps the old pictures", () => {
            const context = new TexturePatternContext();
            context.set(false);
            const el = render(context, vizShell);
            const images = Array.from(el.querySelectorAll("img"))
               .map(i => i.getAttribute("src"));

            expect(images).toEqual(["assets/left_texture.png", "assets/right_texture.png",
                                    "assets/grid.png", "assets/orientation.png"]);
            expect(el.querySelector("svg.ltp-swatches")).toBeNull();
         });

         it("a place with no signal shows the old pictures", () => {
            const el = render(null, vizShell);

            expect(el.querySelectorAll("img").length).toBe(4);
            expect(el.querySelector("[data-strip=pending]")).toBeNull();
         });

         it("follows the chart look when it changes while open", () => {
            const context = new TexturePatternContext();
            context.set(true);
            TestBed.configureTestingModule({
               providers: [{ provide: TexturePatternContext, useValue: context }]
            });
            document.body.classList.toggle("viz-shell", vizShell);
            const fixture = TestBed.createComponent(LinearTexturePane);
            fixture.componentInstance.frameModel = new Visual.LeftTiltTextureModel();
            fixture.detectChanges();
            const el: HTMLElement = fixture.nativeElement;

            expect(el.querySelectorAll("svg.ltp-swatches").length).toBe(4);
            context.set(null);
            fixture.detectChanges();
            expect(el.querySelectorAll("[data-strip=pending]").length).toBe(4);
            context.set(false);
            fixture.detectChanges();
            expect(el.querySelectorAll("img").length).toBe(4);
            context.set(true);
            fixture.detectChanges();
            expect(el.querySelectorAll("svg.ltp-swatches").length).toBe(4);
         });
      });
   }
});
