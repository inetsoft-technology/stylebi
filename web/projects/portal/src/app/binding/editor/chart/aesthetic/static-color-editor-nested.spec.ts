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
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ChartPaletteService } from "../../../../widget/color-picker/chart-palette.service";
import { StaticColorEditor } from "./static-color-editor.component";

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

// Bug #83387, C6: the nested Colour picker of a Categorical or Combined slot
describe("Static color editor nested picker (Bug #83387)", () => {
   let fixture: ComponentFixture<StaticColorEditor>;
   const picked: string[] = [];

   async function open(shelfPicker: boolean) {
      TestBed.configureTestingModule({
         imports: [StaticColorEditor],
         providers: [
            { provide: ChartPaletteService, useValue: { chartPalette: [["#ff0000", "#00ff00"]] } },
            { provide: NgbModal, useValue: { open: vi.fn() } }
         ]
      });
      fixture = TestBed.createComponent(StaticColorEditor);
      fixture.componentRef.setInput("color", "#123456");
      fixture.componentRef.setInput("shelfPicker", shelfPicker);
      fixture.componentInstance.colorChanged.subscribe(c => picked.push(c));
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      fixture.nativeElement.querySelector("button.dropdown-toggle").click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      picked.length = 0;
   });

   it("should frame the nested picker like the other modern pop-ups and mark it as the shelf picker",
      async () => {
         document.body.classList.add("viz-shell");
         await open(true);
         expect(document.querySelector("fixed-dropdown .dropdown-pane .color-picker-palette--shelf"))
            .not.toBeNull();
      });

   it("should keep the classic nested picker unframed and at its own size", async () => {
      await open(true);
      expect(document.querySelector("fixed-dropdown .dropdown-pane")).toBeNull();
      expect(document.querySelector("fixed-dropdown .color-picker-palette")).not.toBeNull();
      expect(document.querySelector(".color-picker-palette--shelf")).toBeNull();
   });

   it("should not widen the picker of an editor that does not opt in", async () => {
      document.body.classList.add("viz-shell");
      await open(false);
      expect(document.querySelector("fixed-dropdown .dropdown-pane")).toBeNull();
      expect(document.querySelector(".color-picker-palette--shelf")).toBeNull();
   });

   it("should close only the nested picker and apply the pick to the slot", async () => {
      document.body.classList.add("viz-shell");
      await open(true);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(1);

      const swatches = document.querySelectorAll<HTMLElement>(
         "fixed-dropdown .color-picker-palette-row:not(.color-picker-recent) button.color-picker-swatch");
      swatches[0].dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      fixture.detectChanges();
      await tick(10);

      expect(picked).toEqual(["#ff0000"]);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(0);
      // the slot itself stays
      expect(fixture.nativeElement.querySelector("button.dropdown-toggle")).not.toBeNull();
   });
});
