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
import { NO_ERRORS_SCHEMA, NgModule } from "@angular/core";
import { ComponentFixture, fakeAsync, TestBed, tick } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { FormsModule, ReactiveFormsModule } from "@angular/forms";
import { NgbModule } from "@ng-bootstrap/ng-bootstrap";
import { ColorPicker } from "./color-picker.component";
import { ColorPane } from "./cp-color-pane.component";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";
import { FixedDropdownService } from "../fixed-dropdown/fixed-dropdown.service";
import { DropDownTestModule } from "../../common/test/test-module";

describe("Color Picker Unit Test", () => {
   let fixture: ComponentFixture<ColorPicker>;
   let colorPicker: ColorPicker;

   beforeEach(() => {
      TestBed.configureTestingModule({
         imports: [
            ReactiveFormsModule,
            FormsModule,
            NgbModule,
            DropDownTestModule,
            ColorPicker,
            ColorPane,
            FixedDropdownDirective,
         ],
         
         providers: [ FixedDropdownService ],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();

      fixture = TestBed.createComponent(ColorPicker);
      colorPicker = <ColorPicker>fixture.componentInstance;
   });

   //Bug #19987
   it("default color is not right", () => {
      fixture.detectChanges();
      let colorSpan: Element = fixture.nativeElement.querySelector(".color-picker button > span");
      expect(colorSpan.attributes["style"].value).toContain("background-color: rgb(0, 0, 0)");
   });

   it("restores focus to the trigger after selecting a color", fakeAsync(() => {
      fixture.detectChanges();
      const trigger = fixture.debugElement.query(By.css(".color-picker button")).nativeElement as HTMLButtonElement;
      trigger.click();
      fixture.detectChanges();
      tick();
      fixture.detectChanges();
      const swatch = document.querySelector(".color-picker-palette-row:not(.color-picker-recent) .color-picker-swatch") as HTMLButtonElement;
      expect(swatch).toBeTruthy();
      swatch.dispatchEvent(new MouseEvent("mousedown", { bubbles: true }));
      fixture.detectChanges();
      tick();
      fixture.detectChanges();
      expect(document.activeElement).toBe(trigger);
   }));
});

// #84086 (CF-4, N-15, C-16): with popupAnchor the popup opens under that element (bottom, 4 px,
// flip, scroll-close) in the Modern look; without it, or in the classic look, nothing changes.
describe("Color Picker popupAnchor [#84086]", () => {
   let fixture: ComponentFixture<ColorPicker>;
   const anchor = document.createElement("div");

   function directive(): FixedDropdownDirective {
      return fixture.debugElement.query(By.directive(FixedDropdownDirective))
         .injector.get(FixedDropdownDirective);
   }

   function create(popupAnchor: Element, modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      fixture = TestBed.createComponent(ColorPicker);
      fixture.componentInstance.popupAnchor = popupAnchor;
      fixture.detectChanges();
   }

   beforeEach(() => TestBed.configureTestingModule({
      imports: [ColorPicker, ColorPane],
      providers: [FixedDropdownService],
      schemas: [NO_ERRORS_SCHEMA]
   }));
   afterEach(() => document.body.classList.remove("viz-shell"));

   it("opens bottom, 4 px below, with flip, scroll-close and the anchor when passed", () => {
      create(anchor, true);
      const dir = directive();

      expect(dir.dropdownPlacement).toBe("bottom");
      expect(dir.dropdownOffset).toBe(4);
      expect(dir.flip).toBe(true);
      expect(dir.closeOnAncestorScroll).toBe(true);
      expect(dir.anchorElement).toBe(anchor);
   });

   it("keeps the mouse placement and no extras without popupAnchor", () => {
      create(null, true);
      const dir = directive();

      expect(dir.dropdownPlacement).toBe("mouse");
      expect(dir.dropdownOffset).toBe(0);
      expect(dir.flip).toBe(false);
      expect(dir.closeOnAncestorScroll).toBe(false);
   });

   it("keeps the mouse placement in the classic look even with popupAnchor", () => {
      create(anchor, false);

      expect(directive().dropdownPlacement).toBe("mouse");
   });
});
