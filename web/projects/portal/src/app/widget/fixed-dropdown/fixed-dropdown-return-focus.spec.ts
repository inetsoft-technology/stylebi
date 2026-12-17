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

/**
 * Bug #84351: the opt-in returnFocusOnEsc. In the modern look, Esc closes the dropdown and focus goes
 * back to its trigger; a dropdown that does not opt in, and Classic, keep today's behaviour.
 */

import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";

@Component({
   selector: "return-focus-host",
   standalone: true,
   imports: [FixedDropdownDirective],
   template: `
     <button class="opt-in" [fixedDropdown]="menu" [returnFocusOnEsc]="true" [autoClose]="false">a</button>
     <button class="plain" [fixedDropdown]="menu" [autoClose]="false">b</button>
     <ng-template #menu><div class="menu-pane">menu</div></ng-template>
   `
})
class ReturnFocusHost {
}

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function pressEsc(): void {
   document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
   document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
}

describe("FixedDropdown returnFocusOnEsc (Bug #84351)", () => {
   let fixture: ComponentFixture<ReturnFocusHost>;
   const isOpen = () => document.body.querySelector(".menu-pane") != null;

   async function open(selector: string): Promise<HTMLButtonElement> {
      const trigger: HTMLButtonElement = fixture.nativeElement.querySelector(selector);
      trigger.click();
      fixture.detectChanges();
      await tick(10);
      fixture.detectChanges();
      expect(isOpen()).toBe(true);
      document.body.focus();
      (document.activeElement as HTMLElement)?.blur?.();
      return trigger;
   }

   beforeEach(() => {
      document.body.classList.add("viz-shell");
      TestBed.configureTestingModule({ imports: [ReturnFocusHost] });
      fixture = TestBed.createComponent(ReturnFocusHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   });

   afterEach(() => {
      document.body.classList.remove("viz-shell");
      fixture.destroy();
      document.body.querySelectorAll("fixed-dropdown").forEach((e) => e.remove());
   });

   it("modern: Esc closes the dropdown and focuses the trigger", async () => {
      const trigger = await open(".opt-in");
      pressEsc();
      await tick();
      expect(isOpen()).toBe(false);
      expect(document.activeElement).toBe(trigger);
   });

   it("a dropdown that did not opt in does not move the focus", async () => {
      const trigger = await open(".plain");
      pressEsc();
      await tick();
      expect(isOpen()).toBe(false);
      expect(document.activeElement).not.toBe(trigger);
   });

   // Bug #84144: keyboard behaviour is the same in both looks
   it("classic: Esc closes the dropdown and focuses the trigger too", async () => {
      document.body.classList.remove("viz-shell");
      const trigger = await open(".opt-in");
      pressEsc();
      await tick();
      expect(isOpen()).toBe(false);
      expect(document.activeElement).toBe(trigger);
   });
});
