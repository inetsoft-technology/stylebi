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
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { ChartPaletteService } from "../../../../widget/color-picker/chart-palette.service";
import { FixedDropdownService } from "../../../../widget/fixed-dropdown/fixed-dropdown.service";
import { FixedDropdownDirective } from "../../../../widget/fixed-dropdown/fixed-dropdown.directive";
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

// Bug #84598 (A9, A12, A13, R12, A21): the swatch card is anchored under its swatch in the modern
// look, and keeps the mouse placement in Classic
describe("Static color editor swatch card anchoring (Bug #84598)", () => {
   let fixture: ComponentFixture<StaticColorEditor>;

   function create(modern: boolean) {
      if(modern) {
         document.body.classList.add("viz-shell");
      }

      TestBed.configureTestingModule({
         imports: [StaticColorEditor],
         providers: [
            { provide: ChartPaletteService, useValue: { chartPalette: [["#ff0000", "#00ff00"]] } },
            { provide: NgbModal, useValue: { open: vi.fn() } }
         ]
      });
      fixture = TestBed.createComponent(StaticColorEditor);
      fixture.componentRef.setInput("color", "#123456");
      fixture.componentRef.setInput("shelfPicker", true);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      return fixture.nativeElement.querySelector("button.dropdown-toggle") as HTMLButtonElement;
   }

   async function open(button: HTMLButtonElement) {
      button.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
   }

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach(e => e.remove());
   });

   it("sets bottom, offset 4, flip and scroll-close on the swatch button in the modern look, with no anchor element", () => {
      const directive = fixtureDirective(create(true));
      expect(directive.dropdownPlacement).toBe("bottom");
      expect(directive.dropdownOffset).toBe(4);
      expect(directive.flip).toBe(true);
      expect(directive.closeOnAncestorScroll).toBe(true);
      expect(directive.anchorElement).toBeNull();
      expect(directive.returnFocusOnEsc).toBe(false);
   });

   it("keeps the mouse placement and the existing inputs in Classic", () => {
      const directive = fixtureDirective(create(false));
      expect(directive.dropdownPlacement).toBe("mouse");
      expect(directive.dropdownOffset).toBe(0);
      expect(directive.flip).toBe(false);
      expect(directive.closeOnAncestorScroll).toBe(false);
      expect(directive.autoClose).toBe(false);
   });

   function fixtureDirective(button: HTMLButtonElement): FixedDropdownDirective {
      return fixture.debugElement.query(By.directive(FixedDropdownDirective))
         .injector.get(FixedDropdownDirective);
   }

   // jsdom has no layout, and the card re-reads its own (empty) box when it opens, so the placement
   // the swatch asks for is read from the options it hands to the service
   it("asks for its left edge on the swatch's left edge and its top 4 px under it, flipping (A9)", async () => {
      const button = create(true);
      const service = TestBed.inject(FixedDropdownService);
      const open$ = vi.spyOn(service, "open");
      button.getBoundingClientRect = () => ({
         left: 120, right: 160, top: 300, bottom: 325, width: 40, height: 25, x: 120, y: 300,
         toJSON: () => ({})
      });
      await open(button);
      const options = open$.mock.calls[0][1];
      expect(options.position).toEqual({ x: 120, y: 329 });
      expect(options.flip).toBe(true);
      expect(options.flipAnchorTop).toBe(300);
      expect(options.flipGap).toBe(4);
      expect(options.closeOnAncestorScroll).toBe(true);
   });

   it("asks for the mouse position in Classic (A21)", async () => {
      const button = create(false);
      const service = TestBed.inject(FixedDropdownService);
      const open$ = vi.spyOn(service, "open");
      button.dispatchEvent(new MouseEvent("click", { bubbles: true, clientX: 33, clientY: 44, detail: 1 }));
      fixture.detectChanges();
      await tick(10);
      const options = open$.mock.calls[0][1];
      expect(options.position).toEqual({ x: 33, y: 44 });
      expect(options.flip).toBeFalsy();
      expect(options.closeOnAncestorScroll).toBeFalsy();
   });

   it("closes on Esc and puts the focus on the swatch (A12)", async () => {
      const button = create(true);
      await open(button);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(1);
      document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
      fixture.detectChanges();
      await tick(10);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(0);
      expect(document.activeElement).toBe(button);
   });

   it("closes when an element that holds the swatch scrolls, not when the card scrolls (A13)", async () => {
      const button = create(true);
      await open(button);
      const card = document.querySelector("fixed-dropdown .dropdown-pane") as HTMLElement;
      card.dispatchEvent(new Event("scroll"));
      await tick(10);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(1);

      fixture.nativeElement.dispatchEvent(new Event("scroll"));
      await tick(10);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(0);
   });

   it("does not close on a scroll in Classic (A21)", async () => {
      const button = create(false);
      await open(button);
      fixture.nativeElement.dispatchEvent(new Event("scroll"));
      await tick(10);
      expect(document.querySelectorAll("fixed-dropdown").length).toBe(1);
   });
});
