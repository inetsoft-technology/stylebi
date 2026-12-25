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
 * EditableObjectContainer — the Date field in the Composer (Bug #85437, criteria G4, G13, G15).
 * Expected values are the issue's: minimum width 120, minimum height the closed field height
 * (26 / 30 / 20 at compact / comfortable / dense), a smaller stored height is kept, no dropdown
 * body shift for a bottom-tab child.
 */
import { Viewsheet } from "../../../data/vs/viewsheet";
import { VSUtil } from "../../../../vsobjects/util/vs-util";
import {
   makeComponent,
   makeVsObjectModel,
} from "./editable-object-container.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

function dateField(width: number, height: number, density = "compact"): any {
   const model = makeVsObjectModel("VSCalendar", "Cal1") as any;
   model.dateField = true;
   model.dateRange = true;
   model.vizDensity = density;
   model.dateFieldHeight = density === "dense" ? 20 : density === "comfortable" ? 30 : 26;
   model.dropdownCalendar = true;
   model.calendarsShown = true;
   model.objectFormat.width = width;
   model.objectFormat.height = height;
   model.objectFormat.border = { top: "", bottom: "", left: "", right: "" };
   return model;
}

function resizeEvent(dx: number, dy: number, dw: number, dh: number, dl = 0, dt = 0): any {
   return {dx, dy, deltaRect: {width: dw, height: dh, left: dl, top: dt}, shiftKey: false};
}

function resize(model: any, event: any) {
   const {comp} = makeComponent();
   comp.vsObjectModel = model;
   comp.onResizeStart({stopPropagation: vi.fn(), target: {}});
   comp.onResizeMove(event);
   return comp;
}

describe("Date field in the Composer (G4, G13)", () => {
   it("G4 refuses a width below 120 at the resize handle", () => {
      const model = dateField(300, 26);
      resize(model, resizeEvent(-250, 0, -250, 0));
      expect(model.objectFormat.width).toBe(120);
      expect(model.objectFormat.height).toBe(26);
   });

   it.each([["compact", 26], ["comfortable", 30], ["dense", 20]])(
      "G4 refuses a height below the closed field height (%s %d)", (density, closed) => {
         const model = dateField(300, closed + 40, density as string);
         resize(model, resizeEvent(0, -100, 0, -100));
         expect(model.objectFormat.height).toBe(closed);
         expect(model.objectFormat.width).toBe(300);
      });

   it("G13 keeps a stored height smaller than the closed field height on a width-only resize", () => {
      const model = dateField(300, 20, "compact");
      resize(model, resizeEvent(40, 0, 40, 0));
      expect(model.objectFormat.width).toBe(340);
      expect(model.objectFormat.height).toBe(20);
   });

   it("G13 a left-edge resize past the minimum width gives the left edge back", () => {
      const model = dateField(130, 26);
      model.objectFormat.left = 100;
      resize(model, resizeEvent(50, 0, -50, 0, 50, 0));
      expect(model.objectFormat.width).toBe(120);
      expect(model.objectFormat.left).toBe(110);
   });

   it("G4 a Classic calendar has no such floor", () => {
      const model = dateField(300, 100);
      model.dateField = false;
      resize(model, resizeEvent(-290, -90, -290, -90));
      expect(model.objectFormat.width).toBe(10);
      expect(model.objectFormat.height).toBe(10);
   });

   it("G13 a Date range keeps the stored width, it is never doubled", () => {
      const model = dateField(300, 26);
      model.dateRange = true;
      const {comp} = makeComponent();
      comp.vsObjectModel = model;
      expect(model.objectFormat.width).toBe(300);
      model.dateRange = false;
      expect(model.objectFormat.width).toBe(300);
   });

   it("G13 the container keeps the stored object height as its minimum height, clipped not changed", () => {
      const model = dateField(300, 20);
      const {comp} = makeComponent();
      comp.vsObjectModel = model;
      expect(comp.getMinHeight()).toBe(20);
   });
});

describe("Date field as a bottom-tab child (G15, H2)", () => {
   function inBottomTab(model: any) {
      const vs = new Viewsheet();
      const tab = makeVsObjectModel("VSTab", "Tab1") as any;
      tab.bottomTabs = true;
      tab.absoluteName = "Tab1";
      vs.vsObjects.push(tab);
      model.container = "Tab1";
      const {comp} = makeComponent({vs});
      comp.vsObjectModel = model;
      return comp;
   }

   it.each([["compact", 26], ["comfortable", 30], ["dense", 20]])(
      "G15 min height is the closed field height with no body shift (%s %d)", (density, closed) => {
         const model = dateField(300, closed, density as string);
         model.titleFormat.height = 20;
         const comp = inBottomTab(model);
         expect(comp.getMinHeight()).toBe(closed);
         expect(comp.getMinHeight()).not.toBe(20 + VSUtil.CALENDAR_BODY_HEIGHT);
      });

   it("G15 the top position has no CALENDAR_BODY_HEIGHT shift while the panel is open", () => {
      const model = dateField(300, 26);
      model.objectFormat.top = 300;
      const comp = inBottomTab(model);
      expect((comp as any).containerBottomTabs).toBe(true);
      expect(comp.getTopPosition()).toBe(300 - (comp as any).selectionBorderOffset);
   });

   it("G15 a Classic dropdown calendar still shifts by the body height", () => {
      const model = dateField(300, 26);
      model.dateField = false;
      model.titleFormat.height = 20;
      const comp = inBottomTab(model);
      expect(comp.getMinHeight()).toBe(20 + VSUtil.CALENDAR_BODY_HEIGHT);
   });
});
