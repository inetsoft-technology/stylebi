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
import { Component, NO_ERRORS_SCHEMA, ViewChild } from "@angular/core";
import { ComponentFixture, fakeAsync, TestBed, tick } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { DropdownView } from "./dropdown-view.component";
import { FixedDropdownComponent } from "../fixed-dropdown/fixed-dropdown.component";
import { FixedDropdownService } from "../fixed-dropdown/fixed-dropdown.service";
import { DropdownStackService } from "../fixed-dropdown/dropdown-stack.service";
import { FixedDropdownDirective } from "../fixed-dropdown/fixed-dropdown.directive";

@Component({
   imports: [DropdownView],
   template: `
      <dropdown-view #dropdown label="Alignment">
         <button class="apply-button" type="button" (click)="dropdown.close()">Apply</button>
      </dropdown-view>
   `
})
class TestHostComponent {
   @ViewChild("dropdown") dropdown: DropdownView;
}

describe("DropdownView", () => {
   let fixture: ComponentFixture<TestHostComponent>;

   beforeEach(async () => {
      await TestBed.configureTestingModule({
         imports: [DropdownView, FixedDropdownComponent, TestHostComponent],
         providers: [FixedDropdownService, DropdownStackService],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();

      fixture = TestBed.createComponent(TestHostComponent);
      fixture.detectChanges();
   });

   it("restores focus to the trigger after an explicit close", fakeAsync(() => {
      const dropdownView = fixture.componentInstance.dropdown;
      const focusSpy = vi.spyOn(dropdownView, "focusTrigger");

      const trigger = fixture.debugElement.query(By.css(".dropdown-button")).nativeElement as HTMLButtonElement;
      trigger.click();
      fixture.detectChanges();
      tick();
      fixture.detectChanges();

      dropdownView.close();
      fixture.detectChanges();
      tick();
      fixture.detectChanges();

      expect(focusSpy).toHaveBeenCalled();
   }));

   // Bug #84144
   it("announces a popup and its open state on the trigger", fakeAsync(() => {
      const trigger = fixture.debugElement.query(By.css(".dropdown-button")).nativeElement as HTMLButtonElement;
      expect(trigger.getAttribute("aria-haspopup")).toBe("dialog");
      expect(trigger.getAttribute("aria-expanded")).toBe("false");

      trigger.click();
      fixture.detectChanges();
      tick();
      fixture.detectChanges();
      expect(trigger.getAttribute("aria-expanded")).toBe("true");

      fixture.componentInstance.dropdown.close();
      fixture.detectChanges();
      tick();
      fixture.detectChanges();
      expect(trigger.getAttribute("aria-expanded")).toBe("false");
   }));
});

// #84086 (G-5, G-6, C-16): the new placement input is the only opt-in; the directive's own inputs
// keep today's values unless placement is "bottom" and Modern visualization is on.
@Component({
   imports: [DropdownView],
   template: `
      <div #anchor class="anchor-box"></div>
      <dropdown-view #dropdown label="Border" [placement]="placement" [anchorElement]="anchor">
         <button type="button">Apply</button>
      </dropdown-view>
   `
})
class PlacementHostComponent {
   placement: "mouse" | "bottom" = "mouse";
}

describe("DropdownView placement [#84086 G-6]", () => {
   let fixture: ComponentFixture<PlacementHostComponent>;

   function directive(): FixedDropdownDirective {
      return fixture.debugElement.query(By.directive(FixedDropdownDirective))
         .injector.get(FixedDropdownDirective);
   }

   function create(placement: "mouse" | "bottom" | undefined, modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      fixture = TestBed.createComponent(PlacementHostComponent);

      if(placement) {
         fixture.componentInstance.placement = placement;
      }

      fixture.detectChanges();
   }

   beforeEach(async () => {
      await TestBed.configureTestingModule({
         imports: [PlacementHostComponent],
         providers: [FixedDropdownService, DropdownStackService],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();
   });

   afterEach(() => document.body.classList.remove("viz-shell"));

   it("keeps the mouse placement, no offset, no flip and no scroll-close when the input is unset",
      () => {
         create(undefined, true);
         const dir = directive();

         expect(dir.dropdownPlacement).toBe("mouse");
         expect(dir.dropdownOffset).toBe(0);
         expect(dir.flip).toBe(false);
         expect(dir.closeOnAncestorScroll).toBe(false);
         expect(dir.anchorElement).toBeNull();
      });

   it("keeps the mouse placement in the classic look even when placement is bottom", () => {
      create("bottom", false);
      const dir = directive();

      expect(dir.dropdownPlacement).toBe("mouse");
      expect(dir.dropdownOffset).toBe(0);
      expect(dir.flip).toBe(false);
      expect(dir.closeOnAncestorScroll).toBe(false);
   });

   it("forwards bottom, offset 4, flip, scroll-close and the anchor element only with bottom and " +
      "Modern", () => {
         create("bottom", true);
         const dir = directive();

         expect(dir.dropdownPlacement).toBe("bottom");
         expect(dir.dropdownOffset).toBe(4);
         expect(dir.flip).toBe(true);
         expect(dir.closeOnAncestorScroll).toBe(true);
         expect(dir.anchorElement).toBe(fixture.nativeElement.querySelector(".anchor-box"));
         expect(dir.followAnchor).toBe(false);
      });
});

// followAnchor is a second opt-in on top of bottom: off unless a host sets it
@Component({
   imports: [DropdownView],
   template: `
      <div #anchor class="anchor-box"></div>
      <dropdown-view label="Font" [placement]="placement" [anchorElement]="anchor"
                     [followAnchor]="follow">
         <button type="button">Apply</button>
      </dropdown-view>
   `
})
class FollowHostComponent {
   placement: "mouse" | "bottom" = "bottom";
   follow = true;
}

describe("DropdownView followAnchor", () => {
   function followOf(placement: "mouse" | "bottom", follow: boolean, modern: boolean): boolean {
      document.body.classList.toggle("viz-shell", modern);
      const fixture = TestBed.createComponent(FollowHostComponent);
      fixture.componentInstance.placement = placement;
      fixture.componentInstance.follow = follow;
      fixture.detectChanges();
      const result = fixture.debugElement.query(By.directive(FixedDropdownDirective))
         .injector.get(FixedDropdownDirective).followAnchor;
      fixture.destroy();
      return result;
   }

   beforeEach(async () => {
      await TestBed.configureTestingModule({
         imports: [FollowHostComponent],
         providers: [FixedDropdownService, DropdownStackService],
         schemas: [NO_ERRORS_SCHEMA]
      }).compileComponents();
   });

   afterEach(() => document.body.classList.remove("viz-shell"));

   it("forwards followAnchor only with bottom, Modern and the opt-in", () => {
      expect(followOf("bottom", true, true)).toBe(true);
      expect(followOf("bottom", false, true)).toBe(false);
      expect(followOf("bottom", true, false)).toBe(false);
      expect(followOf("mouse", true, true)).toBe(false);
   });
});
