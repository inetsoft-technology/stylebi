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

/**
 * VSUtil.showDropdownMenus, the one function every viewer component's kebab and "more" menu goes
 * through (Redmine #84579). Modern only (keyboardNav = the assembly's vizModern): a menu opened by
 * a key press takes focus, moves with the arrow keys and gives focus back to the kebab; the
 * trigger carries aria-expanded while the menu is open. Mouse-opened and classic menus keep their
 * markup and key handling.
 */
import { TestBed } from "@angular/core/testing";
import { AssemblyAction } from "../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { VSUtil } from "./vs-util";

function action(label: string): AssemblyAction {
   return { id: () => label, label: () => label, icon: () => "", visible: () => true,
            enabled: () => true, action: vi.fn() };
}

describe("VSUtil.showDropdownMenus keyboard operation (#84579)", () => {
   let trigger: HTMLButtonElement;
   let service: FixedDropdownService;
   let items: AssemblyAction[];

   // the dropdown opens and focuses its first item on an async onOpen; the first test in a worker
   // also compiles the component, so give it room
   const wait = () => new Promise(resolve => setTimeout(resolve, 200));
   const menu = () => document.body.querySelector("actions-contextmenu") as HTMLElement;
   const anchors = () => Array.from(document.body.querySelectorAll("a.dropdown-item")) as HTMLElement[];
   const press = (key: string) => {
      const target = (document.activeElement as HTMLElement) || document.body;
      target.dispatchEvent(new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true }));
   };

   function open(type: string, detail: number, keyboardNav: boolean) {
      const event = new MouseEvent(type, { bubbles: true, detail });
      Object.defineProperty(event, "target", { value: trigger });
      VSUtil.showDropdownMenus(event, [new AssemblyActionGroup(items)], service, [], false,
                               keyboardNav);
   }

   beforeEach(() => {
      TestBed.configureTestingModule({});
      service = TestBed.inject(FixedDropdownService);
      trigger = document.createElement("button");
      trigger.setAttribute("aria-expanded", "false");
      document.body.appendChild(trigger);
      trigger.focus();
      items = [action("One"), action("Two"), action("Three")];
   });

   afterEach(() => {
      menu()?.remove();
      trigger.remove();
      vi.restoreAllMocks();
   });

   it("[1] a keyboard click opens a menu with roles, first item focused, and aria-expanded true", async () => {
      open("click", 0, true);
      await wait();
      expect(menu().querySelector("[role=menu]")).not.toBeNull();
      expect(anchors().every(a => a.getAttribute("role") === "menuitem")).toBe(true);
      expect(document.activeElement).toBe(anchors()[0]);
      expect(trigger.getAttribute("aria-expanded")).toBe("true");
      expect(menu().querySelector(".contextmenu-focus-ring")).not.toBeNull();
   });

   it("[1] the menu opens under its button, not at the 0,0 of a keyboard click", async () => {
      const open$ = vi.spyOn(service, "open");
      trigger.getBoundingClientRect = () => ({ left: 120, bottom: 80, top: 56, right: 150,
         width: 30, height: 24, x: 120, y: 56, toJSON: () => ({}) });
      open("click", 0, true);
      await wait();
      expect(open$.mock.calls[0][1].position).toEqual({ x: 120, y: 82 });
   });

   it("[5] a mouse click keeps the pointer position", async () => {
      const open$ = vi.spyOn(service, "open");
      const event = new MouseEvent("click", { bubbles: true, detail: 1, clientX: 40, clientY: 50 });
      Object.defineProperty(event, "target", { value: trigger });
      VSUtil.showDropdownMenus(event, [new AssemblyActionGroup(items)], service, [], false, true);
      await wait();
      expect(open$.mock.calls[0][1].position).toEqual({ x: 41, y: 50 });
   });

   it("[1] arrows, Home and End move focus", async () => {
      open("click", 0, true);
      await wait();
      press("ArrowDown");
      expect(document.activeElement).toBe(anchors()[1]);
      press("End");
      expect(document.activeElement).toBe(anchors()[2]);
      press("ArrowUp");
      expect(document.activeElement).toBe(anchors()[1]);
      press("Home");
      expect(document.activeElement).toBe(anchors()[0]);
   });

   it("[1] Enter runs the item, closes the menu, returns focus and resets aria-expanded", async () => {
      open("click", 0, true);
      await wait();
      press("ArrowDown");
      press("Enter");
      await wait();
      expect(items[1].action).toHaveBeenCalledTimes(1);
      expect(menu()).toBeNull();
      expect(document.activeElement).toBe(trigger);
      expect(trigger.getAttribute("aria-expanded")).toBe("false");
   });

   it("[1] Escape closes the menu, returns focus to the trigger and resets aria-expanded", async () => {
      open("click", 0, true);
      await wait();
      press("Escape");
      await wait();
      expect(menu()).toBeNull();
      expect(document.activeElement).toBe(trigger);
      expect(trigger.getAttribute("aria-expanded")).toBe("false");
      expect(items.every(i => !(i.action as any).mock.calls.length)).toBe(true);
   });

   it("[1] Escape and Enter focus the trigger while it still reports aria-expanded (its hover strip is revealed)", async () => {
      for(const key of ["Escape", "Enter"]) {
         open("click", 0, true);
         await wait();
         const seen: string[] = [];
         const focus = trigger.focus.bind(trigger);
         trigger.focus = () => {
            seen.push(trigger.getAttribute("aria-expanded"));
            focus();
         };
         press(key);
         await wait();
         expect(seen[0]).toBe("true");
         expect(document.activeElement).toBe(trigger);
         expect(menu()).toBeNull();
         delete (<any> trigger).focus;
      }
   });

   it("[1] disabled items carry aria-disabled in a keyboard menu only", async () => {
      items[0].enabled = () => false;
      open("click", 0, true);
      await wait();
      expect(anchors()[0].getAttribute("aria-disabled")).toBe("true");
      expect(anchors()[1].getAttribute("aria-disabled")).toBeNull();
   });

   it("[5] a mouse click keeps the menu as before: no roles, no tabindex, no focus move", async () => {
      open("click", 1, true);
      await wait();
      expect(menu().querySelector("[role]")).toBeNull();
      expect(menu().querySelector("[tabindex]")).toBeNull();
      expect(document.activeElement).toBe(trigger);
      // the state is still reported on the trigger
      expect(trigger.getAttribute("aria-expanded")).toBe("true");
   });

   it("[5] classic (keyboardNav false): nothing changes even for a keyboard click", async () => {
      open("click", 0, false);
      await wait();
      expect(menu().querySelector("[role]")).toBeNull();
      expect(menu().querySelector("[tabindex]")).toBeNull();
      expect(document.activeElement).toBe(trigger);
      expect(trigger.getAttribute("aria-expanded")).toBe("false");
   });

   it("[5] a right-click (contextmenu) is not treated as a keyboard open", async () => {
      open("contextmenu", 0, true);
      await wait();
      expect(menu().querySelector("[role]")).toBeNull();
      expect(document.activeElement).toBe(trigger);
   });
});
