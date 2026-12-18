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
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { GradientColorModel } from "../../../../common/data/visual-frame-model";
import { ChartPaletteService } from "../../../../widget/color-picker/chart-palette.service";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
import { GradientColorEditor } from "./gradient-color-editor.component";
import { StaticColorEditor } from "./static-color-editor.component";

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

// Bug #84598 (A7, R10, A21): the From and To swatches of the Custom ramp open the shared shelf card
describe("Gradient color editor endpoints (Bug #84598)", () => {
   function render() {
      TestBed.configureTestingModule({
         imports: [GradientColorEditor],
         providers: [
            { provide: ChartPaletteService, useValue: { chartPalette: [["#ff0000", "#00ff00"]] } },
            { provide: NgbModal, useValue: { open: vi.fn() } }
         ]
      });
      const fixture = TestBed.createComponent(GradientColorEditor);
      const frame = new GradientColorModel();
      frame.fromColor = "#ff0000";
      frame.toColor = "#00ff00";
      fixture.componentRef.setInput("frame", frame);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      return fixture;
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      TestBed.resetTestingModule();
      document.body.querySelectorAll("fixed-dropdown, gradient-color-editor").forEach(e => e.remove());
   });

   it("passes the shelf setting to both swatches", () => {
      const fixture = render();
      const editors = fixture.debugElement.queryAll(By.directive(StaticColorEditor));
      expect(editors.length).toBe(2);
      editors.forEach(e => expect(e.componentInstance.shelfPicker).toBe(true));
   });

   it("opens the 316 px shelf card from From and To in the modern look, anchored", async () => {
      document.body.classList.add("viz-shell");
      const fixture = render();

      const buttons: HTMLButtonElement[] = Array.from(
         (fixture.nativeElement as HTMLElement).querySelectorAll("button.dropdown-toggle"));

      for(const button of buttons) {
         const directive = fixture.debugElement.query(
            d => d.nativeElement === button).injector.get(FixedDropdownDirective);
         expect(directive.dropdownPlacement).toBe("bottom");
         button.click();
         fixture.detectChanges();
         await tick(10);
         expect(document.querySelector("fixed-dropdown .dropdown-pane .color-picker-palette--shelf"))
            .not.toBeNull();
         directive.close();
         document.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      }
   });

   it("keeps the 202 px card in Classic (no pane wrapper, no shelf modifier)", async () => {
      const fixture = render();
      fixture.nativeElement.querySelector("button.dropdown-toggle").click();
      fixture.detectChanges();
      await tick(10);
      expect(document.querySelector("fixed-dropdown .color-picker-palette")).not.toBeNull();
      expect(document.querySelector(".color-picker-palette--shelf")).toBeNull();
      expect(document.querySelector("fixed-dropdown .dropdown-pane")).toBeNull();
   });

   it("keeps a disabled swatch closed", async () => {
      document.body.classList.add("viz-shell");
      const fixture = render();
      fixture.componentRef.setInput("isDisabled", true);
      fixture.detectChanges();
      fixture.nativeElement.querySelector("button.dropdown-toggle").click();
      fixture.detectChanges();
      await tick(10);
      expect(document.querySelector("fixed-dropdown")).toBeNull();
   });
});
