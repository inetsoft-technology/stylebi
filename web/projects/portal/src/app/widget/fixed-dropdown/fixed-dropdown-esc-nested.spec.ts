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
/**
 * Bug #84144: one Esc closes one thing, in every look. With a list open above a popup, Esc
 * closes only the list; a second Esc closes the popup.
 */

import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";

@Component({
   selector: "esc-nested-host",
   standalone: true,
   imports: [FixedDropdownDirective],
   template: `
     <button class="outer-toggle" [fixedDropdown]="outerMenu" [autoClose]="false">o</button>
     <ng-template #outerMenu>
       <div class="outer-pane">
         <button class="inner-toggle" [fixedDropdown]="innerMenu" [autoClose]="false">i</button>
       </div>
     </ng-template>
     <ng-template #innerMenu><div class="inner-pane">list</div></ng-template>
   `
})
class EscNestedHost {
}

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function pressEsc(): void {
   document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
   document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
}

describe("FixedDropdown nested Esc (Bug #84144)", () => {
   let fixture: ComponentFixture<EscNestedHost>;
   const outerOpen = () => document.body.querySelector(".outer-pane") != null;
   const innerOpen = () => document.body.querySelector(".inner-pane") != null;

   async function open(selector: string): Promise<void> {
      document.body.querySelector<HTMLElement>(selector).click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
   }

   beforeEach(async () => {
      TestBed.configureTestingModule({ imports: [EscNestedHost] });
      fixture = TestBed.createComponent(EscNestedHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      await open(".outer-toggle");
      await open(".inner-toggle");
      expect(outerOpen() && innerOpen()).toBe(true);
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach((e) => e.remove());
   });

   for(const look of ["classic", "modern"]) {
      it(`${look}: Esc closes only the inner list, the next Esc closes the popup`, async () => {
         if(look === "modern") {
            document.body.classList.add("viz-shell");
         }

         pressEsc();
         await tick();
         fixture.detectChanges();
         expect(innerOpen()).toBe(false);
         expect(outerOpen()).toBe(true);

         pressEsc();
         await tick();
         fixture.detectChanges();
         expect(outerOpen()).toBe(false);
      });
   }
});
