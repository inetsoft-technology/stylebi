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
 * The header row of a child list in a selection container (#84662): a Tab stop in both states,
 * opened and closed with Enter and Space, modern viewer or preview only.
 */

import { createMockController, createSelectionComponent, makeMockListModel }
   from "./vs-selection.component.test-helpers";

async function make(model: any = {}, context: any = undefined) {
   const m = Object.assign(makeMockListModel(),
      { vizModern: true, enabled: true, dropdown: true, hidden: true, containerType: "VSSelectionContainer" }, model);
   const { comp } = await createSelectionComponent({ model: m, context });
   comp["_controller"] = createMockController(m);
   comp.onShow = vi.fn();
   comp.onHide = vi.fn();
   return comp;
}

function press(comp: any, key: string, init: any = {}, target?: any) {
   const el = document.createElement("div");
   const inner = document.createElement("button");
   el.appendChild(inner);
   const e = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true, ...init });
   Object.defineProperty(e, "target", { value: target === "inner" ? inner : el });
   Object.defineProperty(e, "currentTarget", { value: el });
   comp.kbHeaderKeydown(e);
   return e;
}

describe("VSSelection container header stop (#84662)", () => {
   it("is a stop in a modern viewer container, collapsed or expanded", async () => {
      const comp = await make();
      expect(comp.kbHeaderStop).toBe(true);
      comp.model.hidden = false;
      expect(comp.kbHeaderStop).toBe(true);
   });

   it("is also a stop in preview", async () => {
      expect((await make({}, { viewer: false, preview: true })).kbHeaderStop).toBe(true);
   });

   it.each([
      ["Classic", { vizModern: false }, undefined],
      ["a disabled child", { enabled: false }, undefined],
      ["a list outside a container", { containerType: null }, undefined],
      ["the composer", {}, { viewer: false, preview: false }],
   ])("is not a stop for %s", async (_n, model, ctx) => {
      expect((await make(model, ctx)).kbHeaderStop).toBe(false);
   });

   it("is not a stop on a touch device", async () => {
      const comp = await make();
      comp.mobileDevice = true;
      expect(comp.kbHeaderStop).toBe(false);
   });

   it("opens a collapsed child with Enter and Space, closes an expanded one", async () => {
      const comp = await make();
      expect(press(comp, "Enter").defaultPrevented).toBe(true);
      expect(press(comp, " ").defaultPrevented).toBe(true);
      expect(comp.onShow).toHaveBeenCalledTimes(2);
      comp.model.hidden = false;
      press(comp, "Enter");
      expect(comp.onHide).toHaveBeenCalledTimes(1);
   });

   it("leaves Tab, modified keys and keys from inside the row alone", async () => {
      const comp = await make();
      expect(press(comp, "Tab").defaultPrevented).toBe(false);
      expect(press(comp, "Tab", { shiftKey: true }).defaultPrevented).toBe(false);
      expect(press(comp, "Enter", { ctrlKey: true }).defaultPrevented).toBe(false);
      expect(press(comp, "Enter", {}, "inner").defaultPrevented).toBe(false);
      expect(comp.onShow).not.toHaveBeenCalled();
   });

   it("does nothing in Classic", async () => {
      const comp = await make({ vizModern: false });
      expect(press(comp, "Enter").defaultPrevented).toBe(false);
      expect(comp.onShow).not.toHaveBeenCalled();
   });
});
