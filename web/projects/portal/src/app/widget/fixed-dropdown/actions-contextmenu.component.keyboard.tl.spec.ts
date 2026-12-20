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
 * ActionsContextmenuComponent - the opt-in keyboard operation used by the link menu of an axis
 * label (Bug #83491, criteria 3.2-3.4 and 3.7). Every other opener leaves keyboardNav off and its
 * markup and key handling are as before (3.7).
 */
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";
import { AssemblyAction } from "../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { ActionsContextmenuComponent } from "./actions-contextmenu.component";
import { FixedDropdownService } from "./fixed-dropdown.service";

function action(label: string, over: Partial<AssemblyAction> = {}): AssemblyAction {
   return { id: () => label, label: () => label, icon: () => "", visible: () => true,
            enabled: () => true, action: vi.fn(), ...over };
}

async function renderMenu(keyboard: boolean, actions: AssemblyAction[]) {
   const { fixture } = await render(ActionsContextmenuComponent, {
      providers: [{ provide: FixedDropdownService, useValue: { open: vi.fn() } }],
      schemas: [NO_ERRORS_SCHEMA]
   });
   const comp = fixture.componentInstance;
   comp.keyboardNav = keyboard;
   comp.actions = [new AssemblyActionGroup(actions)];
   comp.changeDetectorRef.detectChanges();
   const root = fixture.nativeElement as HTMLElement;
   return { comp, fixture, root, items: () => Array.from(root.querySelectorAll("a.dropdown-item")) as HTMLElement[] };
}

const press = (el: HTMLElement, key: string, over: any = {}) => {
   const e = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true, ...over });
   el.dispatchEvent(e);
   return e;
};

afterEach(() => vi.restoreAllMocks());

describe("ActionsContextmenuComponent keyboard operation (Bug #83491)", () => {
   it("[3.7] by default the markup has no role or tabindex and no key is handled", async () => {
      const first = action("One");
      const m = await renderMenu(false, [first, action("Two")]);
      expect(m.root.querySelector("[role]")).toBeNull();
      expect(m.root.querySelector("[tabindex]")).toBeNull();
      // focusFirst does nothing when the menu is not in keyboard mode
      m.comp.focusFirst();
      const e = press(m.items()[0], "ArrowDown");
      expect(e.defaultPrevented).toBe(false);
      press(m.items()[0], "Enter");
      expect(first.action).not.toHaveBeenCalled();
   });

   it("[3.2] the first item is focused with the existing focused-item style", async () => {
      const m = await renderMenu(true, [action("Inventory"), action("Category Sales")]);
      m.comp.focusFirst();
      m.fixture.detectChanges();
      const items = m.items();
      expect(m.root.querySelector("[role=menu]")).not.toBeNull();
      expect(items.every(i => i.getAttribute("role") === "menuitem")).toBe(true);
      expect(document.activeElement).toBe(items[0]);
      expect(items[0].classList.contains("selected")).toBe(true);
      expect(items[1].classList.contains("selected")).toBe(false);
   });

   it("[3.2] Down, Up, Home and End move, with no wrap", async () => {
      const m = await renderMenu(true, [action("A"), action("B"), action("C")]);
      m.comp.focusFirst();
      const at = () => m.items().indexOf(document.activeElement as HTMLElement);
      press(m.items()[0], "ArrowUp");
      expect(at()).toBe(0);
      press(m.items()[0], "ArrowDown");
      expect(at()).toBe(1);
      press(m.items()[1], "End");
      expect(at()).toBe(2);
      press(m.items()[2], "ArrowDown");
      expect(at()).toBe(2);
      press(m.items()[2], "Home");
      expect(at()).toBe(0);
      expect(m.items()[0].classList.contains("selected")).toBe(true);
   });

   it("[3.2] a disabled item is skipped", async () => {
      const m = await renderMenu(true, [action("A"), action("B", { enabled: () => false }),
                                        action("C")]);
      m.comp.focusFirst();
      press(m.items()[0], "ArrowDown");
      expect(document.activeElement).toBe(m.items()[2]);
   });

   it("[3.2] Enter and Space run the item with the source event, close the menu and return focus", async () => {
      const a = action("A");
      const b = action("B");
      const m = await renderMenu(true, [a, b]);
      const trigger = document.createElement("div");
      trigger.tabIndex = 0;
      document.body.append(trigger);
      m.comp.returnFocus = trigger;
      const closed = vi.fn();
      m.comp.onClose.subscribe(closed);
      const source = {} as any;
      m.comp.sourceEvent = source;
      m.comp.focusFirst();
      press(m.items()[0], "ArrowDown");
      press(m.items()[1], "Enter");
      expect(b.action).toHaveBeenCalledWith(source);
      expect(closed).toHaveBeenCalledTimes(1);
      expect(document.activeElement).toBe(trigger);
      m.comp.focusFirst();
      press(m.items()[0], " ");
      expect(a.action).toHaveBeenCalledTimes(1);
      trigger.remove();
   });

   it("[3.3] Escape closes the menu and returns focus to the trigger", async () => {
      const m = await renderMenu(true, [action("A")]);
      const trigger = document.createElement("div");
      trigger.tabIndex = 0;
      document.body.append(trigger);
      m.comp.returnFocus = trigger;
      const closed = vi.fn();
      m.comp.onClose.subscribe(closed);
      m.comp.focusFirst();
      const e = press(m.items()[0], "Escape");
      expect(closed).toHaveBeenCalledTimes(1);
      expect(e.defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(trigger);
      trigger.remove();
   });

   it("[3.4] Tab closes the menu and is left to the browser: focus is on the trigger, the Tab continues", async () => {
      const m = await renderMenu(true, [action("A")]);
      const trigger = document.createElement("div");
      trigger.tabIndex = 0;
      document.body.append(trigger);
      m.comp.returnFocus = trigger;
      const closed = vi.fn();
      m.comp.onClose.subscribe(closed);
      m.comp.focusFirst();
      const e = press(m.items()[0], "Tab");
      expect(closed).toHaveBeenCalledTimes(1);
      expect(e.defaultPrevented).toBe(false);
      expect(document.activeElement).toBe(trigger);
      trigger.remove();
   });

   it("[3.2] Alt, Ctrl and Meta with a key are ignored", async () => {
      const a = action("A");
      const m = await renderMenu(true, [a, action("B")]);
      m.comp.focusFirst();
      press(m.items()[0], "ArrowDown", { altKey: true });
      expect(document.activeElement).toBe(m.items()[0]);
      press(m.items()[0], "Enter", { ctrlKey: true });
      expect(a.action).not.toHaveBeenCalled();
   });

   it("[3.2] a link item is followed with Enter by clicking its anchor", async () => {
      const link = action("Link", { link: () => "https://example.org/", target: () => "_blank" } as any);
      const m = await renderMenu(true, [link]);
      m.comp.focusFirst();
      const clicked = vi.fn((e: Event) => e.preventDefault());
      m.items().forEach(a => a.addEventListener("click", clicked));
      // the action's own anchor first, then its link anchor
      expect(m.items().length).toBe(2);
      press(m.items()[0], "ArrowDown");
      expect(document.activeElement).toBe(m.items()[1]);
      press(m.items()[1], "Enter");
      expect(clicked).toHaveBeenCalledTimes(1);
      expect(link.action).not.toHaveBeenCalled();
   });
});

describe("ActionsContextmenuComponent item attributes (Bug #84664)", () => {
   it("[B26a] draws aria-current from ariaCurrent() on a label item", async () => {
      const m = await renderMenu(false, [action("Open", { ariaCurrent: () => "page" }),
                                         action("Other")]);
      const items = m.items();
      expect(items[0].getAttribute("aria-current")).toBe("page");
      expect(items[1].hasAttribute("aria-current")).toBe(false);
   });

   it("[B27] draws title from itemTitle() on a label item", async () => {
      const m = await renderMenu(false, [action("Sales", { itemTitle: () => "/Reports/Sales" }),
                                         action("Other")]);
      const items = m.items();
      expect(items[0].getAttribute("title")).toBe("/Reports/Sales");
      expect(items[1].hasAttribute("title")).toBe(false);
   });

   it("[D10] an action that sets neither gets neither, whatever its tooltip says", async () => {
      const m = await renderMenu(true, [action("Plain", { tooltip: () => "long tooltip" }),
                                        action("Empty", { ariaCurrent: () => "", itemTitle: () => "" })]);

      for(const item of m.items()) {
         expect(item.hasAttribute("aria-current")).toBe(false);
         expect(item.hasAttribute("title")).toBe(false);
      }
   });

   it("[B26a, B27] a link item draws them too", async () => {
      const m = await renderMenu(false, [action("Link", {
         link: () => "http://example.test/x", target: () => "_blank", ariaCurrent: () => "page", itemTitle: () => "full path"
      })]);
      const links = Array.from(m.root.querySelectorAll("a.dropdown-item[href]"));
      expect(links.length).toBe(1);
      expect(links[0].getAttribute("aria-current")).toBe("page");
      expect(links[0].getAttribute("title")).toBe("full path");
   });
});
