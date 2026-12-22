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
import { MenuKeyboardDirective } from "./menu-keyboard.directive";

@Component({
   selector: "menu-keyboard-host",
   standalone: true,
   imports: [MenuKeyboardDirective],
   template: `
     <button type="button" class="trigger">open</button>
     <ul role="menu" class="menu" [menuKeyboard]="trigger" (closeMenu)="closed = closed + 1">
       <li class="row a" role="menuitem" tabindex="-1" (click)="clicked.push('a')">A</li>
       <li class="row b disabled" role="menuitem" tabindex="-1" aria-disabled="true"
           (click)="clicked.push('b')">B</li>
       <li class="row c" role="menuitem" tabindex="-1" (click)="clicked.push('c')">C</li>
       <li class="row d" role="menuitem" tabindex="-1" enterClick (click)="clicked.push('d')">D</li>
     </ul>
   `
})
class MenuKeyboardHost {
   trigger: HTMLElement = null;
   closed = 0;
   clicked: string[] = [];
}

// Bug #84830: keyboard operation of the Portal navbar and strip menus (modern look)
describe("MenuKeyboardDirective (Bug #84830)", () => {
   let fixture: ComponentFixture<MenuKeyboardHost>;

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [MenuKeyboardHost] });
      fixture = TestBed.createComponent(MenuKeyboardHost);
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      fixture.componentInstance.trigger = el(".trigger");
      fixture.detectChanges();
   });

   afterEach(() => {
      fixture.destroy();
      vi.restoreAllMocks();
   });

   const el = (sel: string) => fixture.nativeElement.querySelector(sel) as HTMLElement;
   const press = (key: string, target: HTMLElement = document.activeElement as HTMLElement) => {
      const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      return event;
   };

   it("moves with Down and Up, skips a disabled row and does not wrap", () => {
      el(".a").focus();
      press("ArrowDown");
      expect(document.activeElement).toBe(el(".c"));
      press("ArrowDown");
      expect(document.activeElement).toBe(el(".d"));
      press("ArrowDown");
      expect(document.activeElement).toBe(el(".d"));
      press("ArrowUp");
      press("ArrowUp");
      expect(document.activeElement).toBe(el(".a"));
      press("ArrowUp");
      expect(document.activeElement).toBe(el(".a"));
   });

   it("goes to the first and last enabled row with Home and End", () => {
      el(".c").focus();
      press("End");
      expect(document.activeElement).toBe(el(".d"));
      press("Home");
      expect(document.activeElement).toBe(el(".a"));
   });

   it("activates the focused row with Space, and with Enter unless the row has enterClick", () => {
      const host = fixture.componentInstance;
      el(".a").focus();
      press(" ");
      press("Enter");
      el(".d").focus();
      press(" ");
      press("Enter");
      expect(host.clicked).toEqual(["a", "a", "d"]);
   });

   it("hands focus to the trigger on Tab, without cancelling it, and asks for a close", () => {
      el(".c").focus();
      const event = press("Tab");
      expect(document.activeElement).toBe(el(".trigger"));
      expect(event.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.closed).toBe(1);
   });

   it("focuses the first enabled row at open only when the trigger shows :focus-visible", () => {
      const f2 = TestBed.createComponent(MenuKeyboardHost);
      document.body.appendChild(f2.nativeElement);
      const trigger = f2.nativeElement.querySelector(".trigger") as HTMLElement;
      f2.componentInstance.trigger = trigger;
      vi.spyOn(trigger, "matches").mockImplementation((s: string) => s === ":focus-visible");
      f2.detectChanges();
      expect(document.activeElement).toBe(f2.nativeElement.querySelector(".a"));
      f2.destroy();

      const f3 = TestBed.createComponent(MenuKeyboardHost);
      document.body.appendChild(f3.nativeElement);
      (document.activeElement as HTMLElement)?.blur();
      f3.componentInstance.trigger = f3.nativeElement.querySelector(".trigger");
      f3.detectChanges();
      expect(document.activeElement).not.toBe(f3.nativeElement.querySelector(".a"));
      f3.destroy();
   });

   it("does nothing when no trigger is bound (classic look)", () => {
      const host = fixture.componentInstance;
      host.trigger = null;
      fixture.detectChanges();
      el(".c").focus();
      for(const key of ["ArrowDown", "ArrowUp", "Home", "End", " ", "Tab"]) {
         const event = press(key);
         expect(event.defaultPrevented).toBe(false);
      }

      expect(document.activeElement).toBe(el(".c"));
      expect(host.clicked).toEqual([]);
      expect(host.closed).toBe(0);
   });
});
