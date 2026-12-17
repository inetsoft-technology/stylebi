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
 * Bug #84144: keyboard access to a list of clickable rows.
 */

import { Component } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { ListboxNavDirective } from "./listbox-nav.directive";

@Component({
   selector: "listbox-nav-host",
   standalone: true,
   imports: [ListboxNavDirective],
   template: `
     <ul listboxNav role="listbox" [listboxNavFocusOnInit]="focusOnInit">
       @for (v of values; track v) {
         <li role="option" [attr.aria-selected]="v === selected" (click)="clicked.push(v)">{{v}}</li>
       }
     </ul>
   `
})
class ListboxNavHost {
   values = ["a", "b", "c"];
   selected = "b";
   focusOnInit = true;
   clicked: string[] = [];
}

const tick = (ms: number = 0) => new Promise<void>((resolve) => setTimeout(resolve, ms));

describe("ListboxNavDirective (Bug #84144)", () => {
   let fixture: ComponentFixture<ListboxNavHost>;

   const rows = (): HTMLElement[] =>
      Array.from(fixture.nativeElement.querySelectorAll("li"));

   function key(target: HTMLElement, k: string): KeyboardEvent {
      const event = new KeyboardEvent("keydown", { key: k, bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      return event;
   }

   async function create(focusOnInit: boolean = true): Promise<void> {
      TestBed.configureTestingModule({ imports: [ListboxNavHost] });
      fixture = TestBed.createComponent(ListboxNavHost);
      fixture.componentInstance.focusOnInit = focusOnInit;
      document.body.appendChild(fixture.nativeElement);
      fixture.detectChanges();
      await tick(5);
   }

   afterEach(() => {
      fixture.destroy();
   });

   it("makes the selected row the only tab stop and focuses it", async () => {
      await create();
      expect(rows().map(r => r.tabIndex)).toEqual([-1, 0, -1]);
      expect(document.activeElement).toBe(rows()[1]);
   });

   it("does not take the focus when it is not asked to", async () => {
      await create(false);
      expect(rows().map(r => r.tabIndex)).toEqual([-1, 0, -1]);
      expect(document.activeElement).not.toBe(rows()[1]);
   });

   it("moves the focus with the arrow keys, Home and End, and stops at the ends", async () => {
      await create();
      key(rows()[1], "ArrowDown");
      expect(document.activeElement).toBe(rows()[2]);
      expect(rows().map(r => r.tabIndex)).toEqual([-1, -1, 0]);
      key(rows()[2], "ArrowDown");
      expect(document.activeElement).toBe(rows()[2]);
      key(rows()[2], "Home");
      expect(document.activeElement).toBe(rows()[0]);
      key(rows()[0], "ArrowUp");
      expect(document.activeElement).toBe(rows()[0]);
      key(rows()[0], "End");
      expect(document.activeElement).toBe(rows()[2]);
   });

   it("does not choose a row by moving the focus", async () => {
      await create();
      key(rows()[1], "ArrowDown");
      key(rows()[2], "ArrowUp");
      expect(fixture.componentInstance.clicked).toEqual([]);
   });

   it("chooses the focused row with Enter and with Space", async () => {
      await create();
      const enter = key(rows()[1], "Enter");
      key(rows()[2], " ");
      expect(fixture.componentInstance.clicked).toEqual(["b", "c"]);
      expect(enter.defaultPrevented).toBe(true);
   });

   it("ignores other keys", async () => {
      await create();
      const event = key(rows()[1], "a");
      expect(event.defaultPrevented).toBe(false);
      expect(fixture.componentInstance.clicked).toEqual([]);
   });
});
