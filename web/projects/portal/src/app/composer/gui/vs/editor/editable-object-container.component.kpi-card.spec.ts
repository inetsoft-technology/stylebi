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
import { makeComponent, makeComposerObjectService } from "./editable-object-container.component.test-helpers";

describe("EditableObjectContainer — a toolbox entry dropped on an object", () => {
   function dropped(dragName: string): any {
      const composerObjectService = makeComposerObjectService();
      composerObjectService.getObjectType.mockReturnValue(111);
      const { comp } = makeComponent({
         composerObjectService,
         modalService: { open: vi.fn(() => ({ result: new Promise(() => {}) })) }
      });
      vi.spyOn(comp as any, "isDragBorderAll").mockReturnValue(true);
      comp.drop({
         preventDefault: vi.fn(), stopPropagation: vi.fn(),
         dataTransfer: { getData: () => JSON.stringify({ dragName: [dragName] }) }
      });
      return (comp as any).layoutOptionDialogModel;
   }

   it("should stay a KPI card when it is placed in a tab", () => {
      expect(dropped("dragkpicard")).toMatchObject({ newObjectType: 111, kpiCard: true });
   });

   it("should leave the model of a plain text as it was", () => {
      expect(dropped("dragtext").newObjectType).toBe(111);
      expect(dropped("dragtext")).not.toHaveProperty("kpiCard");
   });
});
