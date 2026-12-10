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
import { EventEmitter, NgZone } from "@angular/core";
import { of, Subject } from "rxjs";
import { HyperlinkService, KeyboardMenu } from "./hyperlink.service";

/*
 * Bug #83491 (criteria 3.1, 3.6, 3.7): a link menu opened by a mouse is exactly as before; one
 * opened by the keyboard (the event carries keyboardMenu) is operated from the keyboard.
 */
class TestHyperlinkService extends HyperlinkService {
   showURL = vi.fn();
}

function make() {
   const router: any = { url: "/viewer/view", events: new Subject() };
   const appInfo: any = { getCurrentOrgInfo: () => of({ key: "host-org" }) };
   const zone = new NgZone({ enableLongStackTrace: false });
   const service = new TestHyperlinkService(zone, {} as any, {} as any, router, {} as any, appInfo);
   const contextmenu: any = { onClose: new EventEmitter<void>(), focusFirst: vi.fn() };
   const dropdownInstance = { onClose: new EventEmitter<void>(), onOpen: new EventEmitter<void>() };
   const ref: any = { componentInstance: contextmenu, dropdownInstance, close: vi.fn() };
   const dropdown: any = { open: vi.fn(() => ref) };
   return { service, contextmenu, dropdownInstance, ref, dropdown };
}

const links: any[] = [{ label: "Inventory", linkType: 1, link: "a" },
                      { label: "Category Sales", linkType: 1, link: "b" }];

describe("HyperlinkService link menu from the keyboard (Bug #83491)", () => {
   it("[3.6, 3.7] a mouse event opens the menu at the pointer and leaves keyboard mode off", () => {
      const t = make();
      const event: any = { clientX: 40, clientY: 50, ctrlKey: false, preventDefault: vi.fn() };
      t.service.showHyperlinks(event, links, t.dropdown);
      expect(t.dropdown.open.mock.calls[0][1].position).toEqual({ x: 40, y: 50 });
      expect(t.contextmenu.keyboardNav).toBeUndefined();
      t.dropdownInstance.onOpen.emit();
      expect(t.contextmenu.focusFirst).not.toHaveBeenCalled();
   });

   it("[3.1] a keyboard event opens the menu at its anchor in keyboard mode and focuses the first item once open", () => {
      const t = make();
      const returnFocus = document.createElement("div");
      const closed = vi.fn();
      const keyboard: KeyboardMenu = { returnFocus, closed };
      const event: any = { clientX: 103, clientY: 25, ctrlKey: false, keyboardMenu: keyboard,
                           preventDefault: vi.fn() };
      t.service.showHyperlinks(event, links, t.dropdown);
      expect(t.dropdown.open.mock.calls[0][1].position).toEqual({ x: 103, y: 25 });
      expect(t.contextmenu.keyboardNav).toBe(true);
      expect(t.contextmenu.returnFocus).toBe(returnFocus);
      expect(t.contextmenu.focusFirst).not.toHaveBeenCalled();
      t.dropdownInstance.onOpen.emit();
      expect(t.contextmenu.focusFirst).toHaveBeenCalledTimes(1);
   });

   it("[3.3] closing from the menu closes the dropdown and reports it once", () => {
      const t = make();
      const closed = vi.fn();
      const event: any = { clientX: 1, clientY: 2, ctrlKey: false, preventDefault: vi.fn(),
                           keyboardMenu: { returnFocus: document.createElement("div"), closed } };
      t.service.showHyperlinks(event, links, t.dropdown);
      t.contextmenu.onClose.emit();
      expect(t.ref.close).toHaveBeenCalledTimes(1);
      t.dropdownInstance.onClose.emit();
      expect(closed).toHaveBeenCalledTimes(1);
   });

   it("[3.5] one link is followed at once, from the keyboard as from the mouse", () => {
      const t = make();
      const event: any = { clientX: 1, clientY: 2, ctrlKey: false, preventDefault: vi.fn(),
                           keyboardMenu: { returnFocus: document.createElement("div") } };
      vi.spyOn(t.service, "clickLink").mockImplementation(() => {});
      t.service.showHyperlinks(event, [links[0]], t.dropdown);
      expect(t.dropdown.open).not.toHaveBeenCalled();
   });
});
