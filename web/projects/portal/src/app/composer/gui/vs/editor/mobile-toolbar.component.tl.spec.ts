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
 * MobileToolbarComponent — disabled menu items (Bug #85042)
 *
 * A disabled item must be announced as disabled (aria-disabled) and a click on it must not run
 * its action. The disable-link class only greys the item and blocks the pointer.
 */

import { EventEmitter } from "@angular/core";
import { render } from "@testing-library/angular";

import { AssemblyActionGroup } from "../../../../common/action/assembly-action-group";
import { AssemblyActionFactory } from "../../../../vsobjects/action/assembly-action-factory.service";
import { VSObjectModel } from "../../../../vsobjects/model/vs-object-model";
import { MobileToolbarComponent } from "./mobile-toolbar.component";

async function renderItem(enabled: boolean) {
   const action = vi.fn();
   const group = new AssemblyActionGroup([{
      id: () => "id",
      label: () => "label",
      icon: () => "icon",
      visible: () => true,
      enabled: () => enabled,
      action
   }]);
   const actionFactory = {
      createActions: () => ({
         onAssemblyActionEvent: new EventEmitter(),
         menuActions: [group],
         showingActions: [] as AssemblyActionGroup[],
         requiresMenuSeparator: () => false
      })
   };
   const { fixture } = await render(MobileToolbarComponent, {
      providers: [{ provide: AssemblyActionFactory, useValue: actionFactory }],
      componentInputs: { model: { absoluteName: "Chart1" } as VSObjectModel },
   });
   const host = fixture.nativeElement as HTMLElement;
   host.querySelector<HTMLButtonElement>("button.dropdown-toggle").click();
   fixture.detectChanges();
   expect(host.querySelector(".dropdown-menu").classList.contains("show")).toBe(true);
   const items = host.querySelectorAll<HTMLElement>("a.dropdown-item");
   expect(items).toHaveLength(1);

   return { item: items[0], action };
}

describe("MobileToolbarComponent — disabled items", () => {
   it("should mark a disabled item as aria-disabled and add no role", async () => {
      const { item } = await renderItem(false);
      expect(item.getAttribute("aria-disabled")).toBe("true");
      expect(item.hasAttribute("role")).toBe(false);
   });

   it("should not put aria-disabled on an enabled item", async () => {
      const { item } = await renderItem(true);
      expect(item.hasAttribute("aria-disabled")).toBe(false);
   });

   it("should not run the action when a disabled item is clicked", async () => {
      const { item, action } = await renderItem(false);
      item.click();
      expect(action).not.toHaveBeenCalled();
   });

   // the item is greyed for any falsy enabled(), so the click must be ignored for the same values
   it("should not run the action when enabled() returns undefined", async () => {
      const { item, action } = await renderItem(undefined);
      expect(item.getAttribute("aria-disabled")).toBe("true");
      item.click();
      expect(action).not.toHaveBeenCalled();
   });

   it("should run the action when an enabled item is clicked", async () => {
      const { item, action } = await renderItem(true);
      item.click();
      expect(action).toHaveBeenCalledTimes(1);
   });
});
