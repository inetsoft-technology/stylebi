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
import { VSChart } from "./vs-chart.component";

describe("VSChart selection around the enlarged view", () => {
   const run = (method: string, mobileDevice: boolean, maxMode: boolean = false) => {
      const chart: any = {
         mobileDevice,
         model: {maxMode},
         clearSelection: vi.fn(),
         clearSelectionOnPhone: (VSChart.prototype as any).clearSelectionOnPhone,
         // stop at the next step; only what comes before it is under test
         markMaxToggleRequested: () => { throw new Error("stop"); }
      };

      expect(() => (VSChart.prototype as any)[method].call(chart)).toThrow("stop");

      return chart.clearSelection;
   };

   it("is dropped on a phone, entering and leaving", () => {
      expect(run("openMaxMode", true)).toHaveBeenCalled();
      expect(run("closeMaxMode", true)).toHaveBeenCalled();
   });

   it("is kept when an enlarged chart is measured again", () => {
      expect(run("openMaxMode", true, true)).not.toHaveBeenCalled();
   });

   it("is kept elsewhere", () => {
      expect(run("openMaxMode", false)).not.toHaveBeenCalled();
      expect(run("closeMaxMode", false)).not.toHaveBeenCalled();
   });
});
