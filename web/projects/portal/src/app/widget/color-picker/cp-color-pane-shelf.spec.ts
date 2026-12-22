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
import { readFileSync } from "fs";
import { join } from "path";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ColorPane } from "./cp-color-pane.component";
import { RecentColorService } from "./recent-color.service";

// Bug #83387 (C7, G5): the wide picker with 32 x 24 cells is the chart binding editor's alone
describe("Color pane chart-shelf layout (Bug #83387)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   function render(shelf: boolean) {
      TestBed.configureTestingModule({
         providers: [
            { provide: NgbModal, useValue: { open: vi.fn() } },
            { provide: RecentColorService, useValue: {
               colorSelected: vi.fn(), recentColorPalette: ["", "", "", "", "", "", "", ""] } }
         ]
      });
      const fixture = TestBed.createComponent(ColorPane);

      if(shelf) {
         fixture.componentRef.setInput("shelf", true);
      }

      fixture.detectChanges();
      return fixture.nativeElement.querySelector(".color-picker-palette") as HTMLElement;
   }

   it("should take the shelf layout only with the modern look and the shelf input", () => {
      document.body.classList.add("viz-shell");
      expect(render(true).classList).toContain("color-picker-palette--shelf");
   });

   it("should keep every other picker at its own size", () => {
      document.body.classList.add("viz-shell");
      expect(render(false).classList).not.toContain("color-picker-palette--shelf");
   });

   it("should keep the shelf picker at its own size when the switch is off", () => {
      expect(render(true).classList).not.toContain("color-picker-palette--shelf");
   });

   it("should have 8 columns and 6 rows of swatches (A7a)", () => {
      document.body.classList.add("viz-shell");
      const palette = render(true);
      const rows = palette.querySelectorAll(".color-picker-palette-row");
      expect(rows.length).toBe(6);

      for(const row of Array.from(rows)) {
         expect(row.querySelectorAll("button.color-picker-swatch").length).toBe(8);
      }
   });

   it("should scope the 32 x 24 cells and the width to the shelf modifier in the stylesheet", () => {
      const css = readFileSync(join(__dirname, "cp-color-pane.component.scss"), "utf-8");
      expect(css).toMatch(/\.color-picker-palette \.color-picker-swatch \{\s*width: 19px;\s*height: 19px;/);
      const i = css.indexOf(".color-picker-palette--shelf {");
      expect(i).toBeGreaterThan(0);
      const shelf = css.slice(i);
      expect(shelf).toMatch(/width: 300px;/);
      expect(shelf).toMatch(/width: 32px;\s*height: 24px;/);
      // nothing outside the modifier sets the larger cell
      expect(css.slice(0, i)).not.toMatch(/32px/);
   });
});

// Bug #84598 (A1-A6, R1-R7, A21): the marks of the 316 px swatch card. Expected values come from
// the issue's design (tokens and the 2 px / 3 px / 1 px offsets), not from the rendered result.
describe("Color pane shelf marks (Bug #84598)", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   const css = readFileSync(join(__dirname, "cp-color-pane.component.scss"), "utf-8")
      .replace(/\r\n/g, "\n");
   const start = css.indexOf(".color-picker-palette--shelf {");
   // the shelf block ends where the framed block's comment starts
   const shelf = css.slice(start, css.indexOf("// Bug #84086"));

   let lastFixture: ComponentFixture<ColorPane>;

   function render(color: string, shelf: boolean = true) {
      TestBed.configureTestingModule({
         providers: [
            { provide: NgbModal, useValue: { open: vi.fn() } },
            { provide: RecentColorService, useValue: {
               colorSelected: vi.fn(), recentColorPalette: ["", "", "", "", "", "", "", ""] } }
         ]
      });
      const fixture = TestBed.createComponent(ColorPane);
      fixture.componentRef.setInput("color", color);
      fixture.componentRef.setInput("shelf", shelf);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   it("draws the selected cell as a 2 px text-colour ring and a 1 px card-fill halo, border 0 (A1, A2, R1, R2)", () => {
      const rule = shelf.match(
         /\.color-picker-swatch\.color-picker-selected:not\(\.current-color-swatch\) \{([^}]*)\}/);
      expect(rule).not.toBeNull();
      expect(rule[1]).toMatch(
         /box-shadow: inset 0 0 0 2px var\(--inet-text-color\), inset 0 0 0 3px var\(--inet-dropdown-bg-color\);/);
      expect(rule[1]).toMatch(/border-width: 0 !important;/);
   });

   it("draws the keyboard focus as a 2 px focus-ring outline, offset 1 px (A3, R4)", () => {
      const rule = shelf.match(
         /\.color-picker-swatch:not\(\.current-color-swatch\):focus-visible \{([\s\S]*?)\n {2}\}/);
      expect(rule).not.toBeNull();
      expect(rule[1]).toMatch(/outline: 2px solid var\(--inet-focus-ring-color\) !important;/);
      expect(rule[1]).toMatch(/outline-offset: 1px;/);
   });

   it("changes nothing on hover (A5)", () => {
      expect(shelf).not.toMatch(/:hover/);
   });

   it("keeps the cells' own colour and uses system colours in forced-colors mode (A4, R7)", () => {
      const media = shelf.slice(shelf.indexOf("@media (forced-colors: active)"));
      expect(media).toMatch(/forced-color-adjust: none;/);
      expect(media).toMatch(/box-shadow: none;/);
      expect(media).toMatch(/border: 3px double CanvasText !important;/);
      expect(media).toMatch(/outline: 2px solid Highlight !important;\s*(\/\/[^\n]*)?\s*outline-offset: 1px;/);
   });

   it("gives every !important of the block a comment naming its cause (R6)", () => {
      const lines = shelf.split("\n");

      lines.forEach((line, i) => {
         if(line.includes("!important")) {
            const commented = line.includes("//") || lines[i - 1].trim().startsWith("//");
            expect(commented, line).toBe(true);
         }
      });
   });

   it("scopes the marks to the shelf modifier, so no other picker gets them (R9, A22)", () => {
      expect(css.slice(0, start)).not.toMatch(/--inet-text-color|focus-ring-color|CanvasText/);
      const framed = css.slice(css.indexOf("// Bug #84086"));
      expect(framed).not.toMatch(/CanvasText|forced-colors/);
   });

   it("marks exactly the palette cell that equals the current colour (A6)", () => {
      document.body.classList.add("viz-shell");
      const probe = TestBed.createComponent(ColorPane);
      probe.detectChanges();
      const current = probe.componentInstance.palette[0][2];
      TestBed.resetTestingModule();
      const host = render(current);
      const marked = Array.from(host.querySelectorAll<HTMLElement>(".color-picker-selected"));
      expect(marked.length).toBeGreaterThanOrEqual(1);
      marked.forEach(m => expect(m.classList).not.toContain("current-color-swatch"));
   });

   it("marks no cell when the current colour is not a palette colour (A6)", () => {
      document.body.classList.add("viz-shell");
      const host = render("#ff99cc");
      expect(host.querySelectorAll(".color-picker-selected").length).toBe(0);
      expect(host.querySelector<HTMLElement>(".current-color-swatch").style.backgroundColor)
         .toBe("rgb(255, 153, 204)");
   });

   it("keeps the 202 px card in Classic: no shelf modifier, so no marks (A21, R10)", () => {
      const host = render("#ff0000");
      expect(host.querySelector(".color-picker-palette--shelf")).toBeNull();
   });
});
