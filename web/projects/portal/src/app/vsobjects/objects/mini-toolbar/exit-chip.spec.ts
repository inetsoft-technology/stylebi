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
import { GuiTool } from "../../../common/util/gui-tool";
import { EXIT_CHIP_CHROME, EXIT_CHIP_GAP, EXIT_MAX_MODE_LABEL, exitChipLead } from "./exit-chip";

describe("exitChipLead", () => {
   afterEach(() => {
      vi.restoreAllMocks();
   });

   it("is the chip's label in its 12 px text and inherited family, its chrome and a gap", () => {
      const measure = vi.spyOn(GuiTool, "measureText").mockReturnValue(100);

      expect(exitChipLead("Roboto, sans-serif")).toBe(40 + 100 + 8);
      expect(measure).toHaveBeenCalledWith(EXIT_MAX_MODE_LABEL, "12px Roboto, sans-serif");
      expect(EXIT_CHIP_CHROME + EXIT_CHIP_GAP).toBe(48);
   });

   it("grows with the measured label", () => {
      vi.spyOn(GuiTool, "measureText")
         .mockImplementation((text: string) => text.length * 6);

      expect(exitChipLead("Roboto")).toBe(48 + EXIT_MAX_MODE_LABEL.length * 6);
   });
});
