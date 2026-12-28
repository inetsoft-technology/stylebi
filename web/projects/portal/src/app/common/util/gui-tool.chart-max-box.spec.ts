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
import { Dimension } from "../data/dimension";
import { GuiTool } from "./gui-tool";

describe("GuiTool.getChartMaxBox on a phone", () => {
   const phone = new Dimension(419, 669);
   const box = (width: number, height: number, keepHeight: boolean, pane = phone) =>
      GuiTool.getChartMaxBox(pane, width, height, {width: 0, height: 0}, keepHeight);

   it("keeps a wide chart at its authored height instead of a strip", () => {
      expect(box(1000, 300, false).height).toBe(120);
      expect(box(1000, 300, true)).toMatchObject({width: 400, height: 300});
   });

   it("takes no more than the pane allows", () => {
      expect(box(2000, 900, true).height).toBe(650);
   });

   it("leaves a chart its shape already makes tall enough", () => {
      expect(box(390, 240, true)).toEqual(box(390, 240, false));
      expect(box(300, 900, true)).toEqual(box(300, 900, false));
   });
});
