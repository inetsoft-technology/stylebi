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
import { Component } from "@angular/core";
import { fireEvent, render } from "@testing-library/angular";
import { SelectableRowsDirective } from "./selectable-rows.directive";

@Component({
   selector: "host",
   imports: [SelectableRowsDirective],
   template: `
      <div (keydown)="bubbled.push($event.key)">
         <table role="grid" selectableRows>
            <tbody>
               @for (name of names; track name; let i = $index) {
                  <tr [attr.aria-selected]="selected === i" (click)="select(i, $event)">
                     <td><input type="text" [attr.aria-label]="'a' + i"></td>
                     <td><input type="text" [attr.aria-label]="'b' + i"></td>
                  </tr>
               }
            </tbody>
         </table>
      </div>`
})
class Host {
   names = ["x", "y", "z"];
   selected = -1;
   clicks: string[] = [];
   bubbled: string[] = [];

   select(i: number, event: MouseEvent): void {
      this.selected = i;
      this.clicks.push(`${i}${event.ctrlKey ? "c" : ""}${event.shiftKey ? "s" : ""}`);
   }
}

async function setup() {
   const { fixture, container } = await render(Host);
   const host = fixture.componentInstance;
   const rows = () => Array.from(container.querySelectorAll<HTMLElement>("tbody tr"));
   const input = (label: string) =>
      container.querySelector<HTMLInputElement>(`[aria-label="${label}"]`);
   // the directive follows the DOM with a MutationObserver, which reports asynchronously
   const settle = async () => {
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
   };
   const key = async (target: Element, value: string, init: KeyboardEventInit = {}) => {
      const notCancelled = fireEvent.keyDown(target, { key: value, ...init });
      await settle();
      return !notCancelled;
   };
   const focus = async (target: HTMLElement) => {
      target.focus();
      await settle();
   };
   const tabStops = () => rows().map(r => r.tabIndex);

   await settle();
   return { host, rows, input, settle, key, focus, tabStops };
}

describe("SelectableRowsDirective", () => {
   it("makes the first row the tab stop when none is selected, else the selected one", async () => {
      const { host, tabStops, settle } = await setup();
      expect(tabStops()).toEqual([0, -1, -1]);

      host.selected = 2;
      await settle();
      expect(tabStops()).toEqual([-1, -1, 0]);
   });

   it("moves the focus with the arrow, Home and End keys without selecting", async () => {
      const { host, rows, key, focus, tabStops } = await setup();
      await focus(rows()[0]);
      await key(rows()[0], "ArrowDown");
      expect(document.activeElement).toBe(rows()[1]);
      await key(rows()[1], "End");
      expect(document.activeElement).toBe(rows()[2]);
      expect(tabStops()).toEqual([-1, -1, 0]);
      await key(rows()[2], "Home");
      await key(rows()[0], "ArrowUp");
      expect(document.activeElement).toBe(rows()[0]);
      expect(host.clicks).toEqual([]);
   });

   it("selects with Space, passing the modifier keys, and keeps the key from ancestors", async () => {
      const { host, rows, key } = await setup();
      expect(await key(rows()[1], " ", { ctrlKey: true })).toBe(true);
      await key(rows()[2], " ", { shiftKey: true });
      expect(host.clicks).toEqual(["1c", "2s"]);
      expect(host.bubbled).toEqual([]);
   });

   it("selects with Enter, but leaves Enter on a selected row to the dialog", async () => {
      const { host, rows, key } = await setup();
      expect(await key(rows()[1], "Enter")).toBe(true);
      expect(host.clicks).toEqual(["1"]);
      expect(await key(rows()[1], "Enter")).toBe(false);
      expect(host.clicks).toEqual(["1"]);
      expect(host.bubbled).toEqual(["Enter"]);
   });

   it("returns the tab stop to the selected row when the focus leaves", async () => {
      const { host, rows, key, focus, tabStops, settle } = await setup();
      host.selected = 0;
      await settle();
      await focus(rows()[0]);
      await key(rows()[0], "ArrowDown");
      (document.activeElement as HTMLElement).blur();
      await settle();
      expect(tabStops()).toEqual([0, -1, -1]);
   });

   it("leaves only the tab stop row's inputs tabbable", async () => {
      const { host, input, settle } = await setup();
      expect([input("a0"), input("a1"), input("b2")].map(i => i.getAttribute("tabindex")))
         .toEqual([null, "-1", "-1"]);

      host.selected = 1;
      await settle();
      expect([input("a0"), input("a1"), input("b2")].map(i => i.getAttribute("tabindex")))
         .toEqual(["-1", null, "-1"]);
   });

   it("selects the row of an input focused from the keyboard", async () => {
      const { host, input, focus } = await setup();
      await focus(input("b1"));
      expect(host.clicks).toEqual(["1"]);
   });

   it("leaves the selection to the click when an input is focused with the mouse", async () => {
      const { host, input, focus } = await setup();
      fireEvent.mouseDown(input("b1"));
      await focus(input("b1"));
      fireEvent.mouseUp(input("b1"));
      expect(host.clicks).toEqual([]);
   });

   it("moves between rows with Up and Down in a text input, in the same column", async () => {
      const { host, input, key, focus } = await setup();
      await focus(input("b0"));
      await key(input("b0"), "ArrowDown");
      expect(document.activeElement).toBe(input("b1"));
      expect(host.selected).toBe(1);
      await key(input("b1"), "ArrowUp");
      expect(document.activeElement).toBe(input("b0"));
   });

   it("does not take other keys from an input", async () => {
      const { host, input, key, focus } = await setup();
      await focus(input("a0"));
      expect(await key(input("a0"), " ")).toBe(false);
      expect(await key(input("a0"), "Enter")).toBe(false);
      expect(await key(input("a0"), "Home")).toBe(false);
      expect(host.clicks).toEqual(["0"]);
   });
});
