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
import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";
import { FixedDropdownService } from "./fixed-dropdown.service";

@Component({
   selector: "keyboard-dropdown-host",
   standalone: true,
   imports: [FixedDropdownDirective],
   template: `
     <button type="button" class="toggle" style="margin: 120px 0 0 90px"
             [fixedDropdown]="menu" [autoClose]="false">toggle</button>
     <ng-template #menu><div class="menu-pane">menu</div></ng-template>
   `
})
class KeyboardDropdownHost {
}

// Bug #83387, B9: a pop-up opened from the keyboard is anchored at its slot, not at the page corner
describe("FixedDropdownDirective keyboard-opened position (Bug #83387)", () => {
   let fixture: ComponentFixture<KeyboardDropdownHost>;
   let open: any;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [KeyboardDropdownHost] });
      open = vi.spyOn(FixedDropdownService.prototype, "open");
      fixture = TestBed.createComponent(KeyboardDropdownHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
      open.mockRestore();
   });

   const toggle = () => fixture.nativeElement.querySelector(".toggle") as HTMLElement;
   const position = () => open.mock.calls[0][1].position;

   it("should anchor a keyboard click under the element in the modern look", () => {
      document.body.classList.add("viz-shell");
      toggle().dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 0 }));
      const box = toggle().getBoundingClientRect();
      expect(position()).toEqual({ x: box.left, y: box.bottom });
   });

   it("should keep the pointer position of a mouse click", () => {
      document.body.classList.add("viz-shell");
      toggle().dispatchEvent(
         new MouseEvent("click", { bubbles: true, detail: 1, clientX: 50, clientY: 60 }));
      expect(position()).toEqual({ x: 50, y: 60 });
   });

   it("should not change the classic look", () => {
      toggle().dispatchEvent(new MouseEvent("click", { bubbles: true, detail: 0 }));
      expect(position()).toEqual({ x: 0, y: 0 });
   });
});
