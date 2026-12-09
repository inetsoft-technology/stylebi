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
import { dashboardPaper } from "./dashboard-paper";

describe("dashboardPaper (PR14)", () => {
   it("maps the gauge's mark to its dashboard paper", () => {
      expect(dashboardPaper({ vizModern: false, vizDark: false })).toBe("classic");
      expect(dashboardPaper({ vizModern: true, vizDark: false })).toBe("light");
      expect(dashboardPaper({ vizModern: true, vizDark: true })).toBe("dark");
      // vizDark is never true without vizModern, but classic wins
      expect(dashboardPaper({ vizModern: false, vizDark: true })).toBe("classic");
   });
});
