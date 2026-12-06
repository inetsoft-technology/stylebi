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
 * Bug #83370 (B4): Esc acts on the top layer only. A dropdown does not close on Esc while a dialog
 * (ngb-modal-window) that opened after it is present.
 *
 * Criteria (criteria.md / issue 83370):
 *   B4.1  the set of modal windows present at open is captured (a set, not a count)
 *   B4.2/B4.4  a modal added after open skips the Esc close; a modal present at open does not
 *   D3    a closing modal left in the DOM does not count; the listener is removed on destroy
 *   9a/13 without a dialog above, Esc closes the dropdown as before
 *   B4.4  the skip leaves no stale flag: the next Esc without a dialog closes
 */

import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FixedDropdownDirective } from "./fixed-dropdown.directive";

@Component({
   selector: "esc-dropdown-host",
   standalone: true,
   imports: [FixedDropdownDirective],
   template: `
     <div class="menu-toggle" [fixedDropdown]="menu" [autoClose]="false"></div>
     <ng-template #menu><div class="menu-pane">menu</div></ng-template>
   `
})
class EscDropdownHost {
}

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

function pressEsc(): void {
   document.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
   document.dispatchEvent(new KeyboardEvent("keyup", { key: "Escape", bubbles: true }));
}

function addModal(): HTMLElement {
   const modal = document.createElement("ngb-modal-window");
   document.body.appendChild(modal);
   return modal;
}

describe("FixedDropdownComponent Esc with a dialog above (Bug #83370)", () => {
   let fixture: ComponentFixture<EscDropdownHost>;
   const added: HTMLElement[] = [];

   async function openDropdown(): Promise<void> {
      fixture.nativeElement.querySelector(".menu-toggle").click();
      fixture.detectChanges();
      // the document listeners are registered after a 0 ms tick
      await tick(10);
      fixture.detectChanges();
      expect(isOpen()).toBe(true);
   }

   const isOpen = () => document.body.querySelector(".menu-pane") != null;

   function track(modal: HTMLElement): HTMLElement {
      added.push(modal);
      return modal;
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [EscDropdownHost] });
      fixture = TestBed.createComponent(EscDropdownHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
   });

   afterEach(() => {
      vi.restoreAllMocks();
      fixture.destroy();
      added.splice(0).forEach(m => m.remove());
      document.body.querySelectorAll("fixed-dropdown").forEach((e) => e.remove());
   });

   it("[13] should close on Esc when no dialog is open", async () => {
      await openDropdown();

      pressEsc();
      await tick();

      expect(isOpen()).toBe(false);
   });

   it("[B4.2] should skip the Esc close when a modal was added after it opened", async () => {
      await openDropdown();
      track(addModal());

      pressEsc();
      await tick();

      expect(isOpen()).toBe(true);
   });

   it("[B4.2] should close on Esc when the modal was already present at open", async () => {
      track(addModal());
      await openDropdown();

      pressEsc();
      await tick();

      expect(isOpen()).toBe(false);
   });

   it("[D3] should not count a closing modal that is still in the DOM", async () => {
      const closing = track(addModal());
      await openDropdown();
      // ngb fades the window out before removing it; it stays in the DOM and in the captured set
      closing.classList.add("fade");
      closing.classList.remove("show");

      pressEsc();
      await tick();

      expect(isOpen()).toBe(false);
   });

   it("[B4.1] should compare a set, not a count: a new modal replacing a present one is above",
      async () => {
         const old = track(addModal());
         await openDropdown();
         old.remove();
         track(addModal());

         pressEsc();
         await tick();

         expect(isOpen()).toBe(true);
      });

   it("[B4.4] should leave no stale flag: the Esc after the dialog is gone closes", async () => {
      await openDropdown();
      const modal = track(addModal());

      pressEsc();
      await tick();
      expect(isOpen()).toBe(true);

      modal.remove();
      pressEsc();
      await tick();

      expect(isOpen()).toBe(false);
   });

   it("[D3] should remove the capture-phase keydown listener when destroyed", async () => {
      const add = vi.spyOn(document, "addEventListener");
      const remove = vi.spyOn(document, "removeEventListener");
      await openDropdown();

      const added0 = add.mock.calls.find(c => c[0] === "keydown" && c[2] === true);
      expect(added0).toBeTruthy();
      expect(remove.mock.calls.some(c => c[0] === "keydown" && c[1] === added0![1]))
         .toBe(false);

      fixture.nativeElement.querySelector(".menu-toggle").click();
      fixture.detectChanges();
      await tick(10);

      expect(isOpen()).toBe(false);
      expect(remove.mock.calls.some(
         c => c[0] === "keydown" && c[1] === added0![1] && c[2] === true)).toBe(true);
   });
});
