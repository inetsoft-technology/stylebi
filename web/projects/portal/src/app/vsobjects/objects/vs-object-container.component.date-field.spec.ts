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

import { VSUtil } from "../util/vs-util";
import {
   makeComponent, makeContextProvider, makeObjectFormat, makeVSObject, makeVsInfo
} from "./vs-object-container.component.test-helpers";

// Bug #85437 (G15, H2): a Date field as a bottom-tab child stands on the strip at the top the
// server gave it (the server already used the closed field height 26 / 30 / 20); the viewer does
// not add the dropdown body shift of the Classic calendar, whose panel is inside the object.
describe("VSObjectContainer bottom-tab Date field position (Bug #85437)", () => {
   function position(dateField: boolean, calendarsShown: boolean) {
      const tab = makeVSObject({absoluteName: "Tab1", objectType: "VSTab", bottomTabs: true,
         objectFormat: makeObjectFormat({top: 400, zIndex: 1})} as any);
      const cal = makeVSObject({absoluteName: "Cal1", objectType: "VSCalendar", container: "Tab1", containerType: "VSTab",
         dropdownCalendar: true, calendarsShown, dateField, dateFieldHeight: 26,
         objectFormat: makeObjectFormat({top: 374, height: 26, zIndex: 2,
            border: {top: "", bottom: "", left: "", right: ""}})} as any);
      const context = makeContextProvider();
      context.viewer = true;
      const comp = makeComponent({context, vsInfo: makeVsInfo([tab, cal])}).comp;
      return comp.getVsObjectPosition(cal, 0, true);
   }

   it("G15 a Date field is not shifted by the dropdown body height while its panel is open", () => {
      expect(position(true, true)).toBe(374);
      expect(position(true, false)).toBe(374);
   });

   it("G15 a Classic dropdown calendar keeps its body shift", () => {
      expect(position(false, true)).toBe(374 - VSUtil.CALENDAR_BODY_HEIGHT);
      expect(position(false, false)).toBe(374);
   });
});
