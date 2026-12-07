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
import { TestBed } from "@angular/core/testing";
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
