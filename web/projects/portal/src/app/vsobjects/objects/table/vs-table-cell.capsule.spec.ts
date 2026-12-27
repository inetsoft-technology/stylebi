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
import { capsuleLeft } from "./vs-table-cell.component";

describe("capsuleLeft: the sort and drill buttons follow the label", () => {
   const row = {left: 100, width: 300};

   it("starts just after the text", () => {
      expect(capsuleLeft({right: 140, width: 40}, row, 300, 40)).toBe(44);
   });

   it("takes out the viewer's zoom", () => {
      expect(capsuleLeft({right: 120, width: 20}, {left: 100, width: 150}, 300, 40)).toBe(44);
   });

   it("stays at the edge when there is no room after the text, or no text", () => {
      expect(capsuleLeft({right: 380, width: 280}, row, 300, 40)).toBeNull();
      expect(capsuleLeft({right: 100, width: 0}, row, 300, 40)).toBeNull();
   });
});
