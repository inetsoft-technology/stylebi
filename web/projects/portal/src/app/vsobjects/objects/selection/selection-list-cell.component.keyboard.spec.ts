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
 * SelectionListCell keyboard access (#84648): tabindex, role and the Space/Enter activation that the
 * owning VSSelection drives. Direct instantiation, as the other cell specs.
 */

import { CellRegion } from "./cell-region";
import { createComp, makeSelectionValue, makeViewerContext } from "./selection-list-cell.component.test-helpers";

beforeAll(() => {
   vi.spyOn(HTMLCanvasElement.prototype, "getContext").mockReturnValue({
      font: "",
      measureText: () => ({ width: 0 }),
   } as any);
});

afterEach(() => vi.restoreAllMocks());

describe("SelectionListCell keyboard access", () => {
   it("keeps tabindex -1 when the list does not offer keyboard operation", () => {
      const { comp } = createComp();

      expect(comp.tabIndex).toBe(-1);
      expect(comp.kbRoving).toBe(false);
      expect(comp.cellRole).toBe("listitem");
   });

   it("takes the tabindex the list assigns", () => {
      const { comp, vsSelection } = createComp();
      vsSelection.kbRoving = true;
      vsSelection.cellTabIndex = vi.fn((v) => v === comp.selectionValue ? 0 : -1);

      expect(comp.tabIndex).toBe(0);
      expect(vsSelection.cellTabIndex).toHaveBeenCalledWith(comp.selectionValue);
   });

   it("is not focusable at all when the list says null (disabled)", () => {
      const { comp, vsSelection } = createComp();
      vsSelection.kbRoving = true;
      vsSelection.cellTabIndex = vi.fn(() => null);

      expect(comp.tabIndex).toBeNull();
   });

   it("is an option in a keyboard list and a treeitem in a tree", () => {
      const list = createComp();
      list.vsSelection.kbRoving = true;
      const tree = createComp({ model: { ...createComp().vsSelection.model, objectType: "VSSelectionTree" } });
      tree.vsSelection.kbRoving = true;

      expect(list.comp.cellRole).toBe("option");
      expect(tree.comp.cellRole).toBe("treeitem");
   });

   it("activates as an unmodified left click on the label", () => {
      const { comp } = createComp({ contextProvider: makeViewerContext() });
      const changed = vi.fn();
      const region = vi.fn();
      comp.selectionStateChanged.subscribe(changed);
      comp.regionClicked.subscribe(region);

      comp.activate();

      expect(changed).toHaveBeenCalledWith({ toggle: false, toggleAll: false });
      expect(region).toHaveBeenCalledTimes(1);
      expect(region.mock.calls[0][0].region).toBe(CellRegion.LABEL);
      expect(region.mock.calls[0][0].event.altKey).toBe(false);
      expect(region.mock.calls[0][0].event.shiftKey).toBe(false);
   });

   it("activates the Others cell and a single-selection cell the same way as a click", () => {
      const { comp } = createComp({
         contextProvider: makeViewerContext(),
         selectionValue: makeSelectionValue({ others: true })
      });
      comp.singleSelection = true;
      const changed = vi.fn();
      comp.selectionStateChanged.subscribe(changed);

      comp.activate();

      expect(changed).toHaveBeenCalledWith({ toggle: false, toggleAll: false });
   });
});

describe("SelectionListCell in the modern dropdown (#84653)", () => {
   const selectThis = (comp: any, vsSelection: any) => {
      vsSelection.getIdentifier.mockReturnValue("id");
      comp.keyNav = true;
      comp.selectedCells = new Map([["id", new Map([[CellRegion.LABEL, true]])]]);
   };

   it("does not take focus from the field when the arrow keys make it the active cell", () => {
      const { comp, vsSelection } = createComp();
      vsSelection.ddModern = true;
      const focus = vi.spyOn(comp.cell.nativeElement, "focus");

      selectThis(comp, vsSelection);

      expect(focus).not.toHaveBeenCalled();
      expect(comp.labelSelected).toBe(true);
      expect(comp.ddKeyActive).toBe(true);
   });

   it("still takes focus outside the modern dropdown", () => {
      const { comp, vsSelection } = createComp();
      vsSelection.ddModern = false;
      const focus = vi.spyOn(comp.cell.nativeElement, "focus");

      selectThis(comp, vsSelection);

      expect(focus).toHaveBeenCalledTimes(1);
      expect(comp.ddKeyActive).toBe(false);
   });

   it("is not the active cell when not selected by key navigation", () => {
      const { comp, vsSelection } = createComp();
      vsSelection.ddModern = true;
      selectThis(comp, vsSelection);
      comp.selectedCells = new Map();

      expect(comp.ddKeyActive).toBe(false);
   });
});

