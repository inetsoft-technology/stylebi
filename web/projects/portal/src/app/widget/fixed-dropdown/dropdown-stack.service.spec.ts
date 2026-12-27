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
import { DropdownStackService } from "./dropdown-stack.service";

describe("DropdownStackService.closeAll", () => {
   const stack = () => new DropdownStackService(
      {onDropdownOpened: vi.fn(), onDropdownClosed: vi.fn()} as any);

   it("closes a submenu and then the menu it came from", () => {
      const service = stack();
      const closed: string[] = [];
      const dropdown = (name: string) => {
         const d: any = {onClose: {emit: () => { closed.push(name); service.pop(d); }}};
         return d;
      };
      service.push(dropdown("menu"));
      service.push(dropdown("submenu"));

      service.closeAll();

      expect(closed).toEqual(["submenu", "menu"]);
      expect(service.isDropdownOpened()).toBe(false);
   });

   it("stops if a dropdown does not close", () => {
      const service = stack();
      const emit = vi.fn();
      service.push({onClose: {emit}} as any);

      service.closeAll();

      expect(emit).toHaveBeenCalledTimes(1);
   });
});
