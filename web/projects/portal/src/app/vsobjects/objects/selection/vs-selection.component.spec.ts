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

import { TestUtils } from "../../../common/test/test-utils";
import { VSFormatModel } from "../../model/vs-format-model";
import { VSSelection } from "./vs-selection.component";
import {
   createMockController,
   createSelectionComponent,
   makeMockListModel,
   makeMockTreeModel,
   makeSelectionValue
} from "./vs-selection.component.test-helpers";
import { NavigationKeys } from "../navigation-keys";

function fmt(width: number, height: number): VSFormatModel {
   const format = TestUtils.createMockVSFormatModel();
   format.width = width;
   format.height = height;
   return format;
}

async function createComponent(fields: any = {}): Promise<VSSelection> {
   const model = Object.assign(makeMockListModel(), fields);
   const { comp } = await createSelectionComponent({ model });
   return comp;
}

describe("VSSelection card inset", () => {
   const inset = { top: 16, left: 16, bottom: 16, right: 16 };

   it("takes the inset out of the body height", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset
      });

      expect(component.getBodyHeight()).toBe(140);
   });

   it("takes the inset out of the body width", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset
      });

      expect(component.getBodyWidth()).toBe(100);
   });

   it("aNestedListInsetsLikeAStandaloneOne", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset,
         containerType: "VSSelectionContainer"
      });

      // the container takes no inset of its own, so a child carries its own, and the 2px is the
      // contained chrome allowance that predates the inset
      expect(component.inContainer).toBe(true);
      expect(component.getBodyHeight()).toBe(140);
      expect(component.getBodyWidth()).toBe(132 - 2 - 32);
   });

   it("aNestedListTakesTheOffsetTooNotJustTheShrink", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset,
         containerType: "VSSelectionContainer"
      });

      expect(component.inContainer).toBe(true);
      expect(component.getContentLeft()).toBe(16);
      expect(component.getContentTop()).toBe(16);
   });

   it("aDropdownPanelIsUnchanged", async () => {
      // cellHeight 30 so the panel's 150 cannot be confused with the final branch's 202 - 30 - 32
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), dropdown: true,
         maxMode: false, listHeight: 5, cellHeight: 30, padding: inset
      });

      expect(component.getBodyHeight()).toBe(150);
   });

   it("an assembly with no inset is unchanged", async () => {
      const component = await createComponent({
         objectFormat: fmt(100, 120), titleFormat: fmt(100, 20)
      });

      expect(component.getBodyHeight()).toBe(100);
      expect(component.getBodyWidth()).toBe(100);
      expect(component.getContentLeft()).toBe(0);
      expect(component.getContentTop()).toBe(0);
   });

   it("moves the body in by the inset as well as shrinking it", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset
      });

      expect(component.getContentLeft()).toBe(16);
      expect(component.getContentTop()).toBe(16);
   });

   it("leaves the inset band on the far edge of the card, not dead space", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset
      });

      expect(component.getContentTop() + 30 + component.getBodyHeight()).toBe(202 - 16);
      expect(component.getContentLeft() + component.getBodyWidth()).toBe(132 - 16);
   });

   it("drops the scroll track into the inset with the rows it scrolls", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), padding: inset,
         titleVisible: true
      });

      expect(component.verticalScrollbarTop).toBe(30 + 16);
   });

   it("aDropdownPanelTakesNoVerticalOffset", async () => {
      const component = await createComponent({
         objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), dropdown: true,
         maxMode: false, listHeight: 5, cellHeight: 30, padding: inset
      });

      // the panel's height comes off the cell height, so there is no band above it to move into;
      // its width still comes off the card, so the horizontal offset mirrors that subtraction
      expect(component.getContentTop()).toBe(0);
      expect(component.getContentLeft()).toBe(16);
      expect(component.getContentLeft() + component.getBodyWidth()).toBe(132 - 16);
   });
});

describe("VSSelection header corners", () => {
   function corners(card: number, title: number, fields: any = {}): Promise<VSSelection> {
      const objectFormat = fmt(132, 202);
      const titleFormat = fmt(132, 30);
      objectFormat.roundCorner = card;
      titleFormat.roundCorner = title;
      return createComponent({ objectFormat, titleFormat, ...fields });
   }

   it("rounds the header's top corners with the card", async () => {
      const component = await corners(6, 0);

      expect(component.headerBorderRadius).toBe("6px 6px 0px 0px");
   });

   it("takes the card's radius over the title's at the card edge", async () => {
      const component = await corners(6, 2);

      expect(component.headerBorderRadius).toBe("6px 6px 2px 2px");
   });

   it("keeps the title's own radius on a square card", async () => {
      const component = await corners(0, 4);

      expect(component.headerBorderRadius).toBe("4px 4px 4px 4px");
   });

   it("rounds all four corners of a collapsed dropdown, which is all header", async () => {
      const component = await corners(6, 0, { dropdown: true, maxMode: false });

      expect(component.isHidden).toBe(true);
      expect(component.headerBorderRadius).toBe("6px 6px 6px 6px");
   });

   it("keeps the bottom corners of an open dropdown's header square", async () => {
      const component = await corners(6, 0, { dropdown: true, maxMode: false });
      // a list that becomes a dropdown starts collapsed
      component.model.hidden = false;

      expect(component.headerBorderRadius).toBe("6px 6px 0px 0px");
   });
});

describe("VSSelection title alignment", () => {
   const inset = (px: number) => ({ top: px, left: px, bottom: px, right: px });
   const modern = (fields: any = {}) =>
      ({ objectFormat: fmt(132, 202), titleFormat: fmt(132, 30), vizModern: true, ...fields });
   const list = (fields: any = {}) => createComponent(modern(fields));

   async function tree(fields: any = {}): Promise<VSSelection> {
      const model = Object.assign(makeMockTreeModel(), modern(fields));
      return (await createSelectionComponent({ model })).comp;
   }

   it("starts a modern list's title over its checkbox", async () => {
      expect((await list({ padding: inset(8) })).getTitleTextLeft()).toBe(14);
      expect((await list({ padding: inset(12) })).getTitleTextLeft()).toBe(18);
      expect((await list({ padding: inset(16) })).getTitleTextLeft()).toBe(22);
   });

   it("starts a multi-level tree's title over its root toggle", async () => {
      expect((await tree({ levels: 2, padding: inset(16) })).getTitleTextLeft()).toBe(18);
   });

   it("treats a one-level tree like a list", async () => {
      expect((await tree({ levels: 1, padding: inset(16) })).getTitleTextLeft()).toBe(22);
   });

   it("aligns a zero-inset list with its checkbox", async () => {
      expect((await list({ padding: inset(0) })).getTitleTextLeft()).toBe(6);
   });

   it("follows a dropdown's horizontal inset where the dropdown is not the modern field", async () => {
      const model = Object.assign(makeMockListModel(), modern({ padding: inset(16), dropdown: true, maxMode: false }));
      const { comp } = await createSelectionComponent({
         model, context: { viewer: false, preview: false } });

      expect(comp.getTitleTextLeft()).toBe(22);
   });

   it("starts the modern dropdown field's title 10px inside the field", async () => {
      const comp = await list({ padding: inset(16), dropdown: true, maxMode: false });

      expect(comp.ddModern).toBe(true);
      expect(comp.getTitleTextLeft()).toBe(10);
   });

   it("keeps a legacy list's title even with an inset", async () => {
      expect((await list({ vizModern: false, padding: inset(16) })).getTitleTextLeft()).toBeNull();
   });

   it("leaves a container child's title alone", async () => {
      const comp = await list({ padding: inset(16), containerType: "VSSelectionContainer" });

      expect(comp.getTitleTextLeft()).toBeNull();
   });

   it("leaves a centered or right-aligned title alone", async () => {
      for(const hAlign of ["center", "right"]) {
         const titleFormat = fmt(132, 30);
         titleFormat.hAlign = hAlign;

         expect((await list({ padding: inset(16), titleFormat })).getTitleTextLeft()).toBeNull();
      }
   });
});

describe("VSSelection search bar Escape", () => {
   it("closes a displayed search bar and stops the event", async () => {
      const component = await createComponent({ searchDisplayed: true });
      const event = { stopPropagation: vi.fn() } as any;

      component.onSearchEscape(event);

      expect(component.model.searchDisplayed).toBe(false);
      expect(event.stopPropagation).toHaveBeenCalled();
   });

   it("leaves a hidden search bar and the event alone", async () => {
      const component = await createComponent({ searchDisplayed: false });
      const event = { stopPropagation: vi.fn() } as any;

      component.onSearchEscape(event);

      expect(component.model.searchDisplayed).toBe(false);
      expect(event.stopPropagation).not.toHaveBeenCalled();
   });
});

// Modern dropdown (#84633): a field with a summary and a panel, no kebab; gated on vizModern.
describe("VSSelection modern dropdown", () => {
   const modernDropdown = (extra: any = {}) =>
      ({ vizModern: true, dropdown: true, maxMode: false, hidden: true, ...extra });

   async function create(fields: any = {}, overrides: any = {}) {
      const model = Object.assign(makeMockListModel(), modernDropdown(fields));
      const { comp } = await createSelectionComponent({ model, ...overrides });
      comp.controller = createMockController(model);
      comp.model.hidden = fields.hidden ?? true;
      return comp;
   }

   it("is on for a modern dropdown in the viewer", async () => {
      expect((await create()).ddModern).toBe(true);
   });

   it("is off for the classic look", async () => {
      expect((await create({ vizModern: false })).ddModern).toBe(false);
   });

   it("is off for a list, an enlarged dropdown and a container child", async () => {
      expect((await create({ dropdown: false })).ddModern).toBe(false);
      expect((await create({ maxMode: true })).ddModern).toBe(false);
      expect((await create({ containerType: "VSSelectionContainer" })).ddModern).toBe(false);
   });

   it("is off in the composer, which keeps the mini menu", async () => {
      const comp = await create({}, { context: { viewer: false, preview: false } });
      expect(comp.ddModern).toBe(false);
   });

   it("is on in preview", async () => {
      const comp = await create({}, { context: { viewer: false, preview: true } });
      expect(comp.ddModern).toBe(true);
   });

   it("reports open only when the dropdown is not hidden", async () => {
      expect((await create({ hidden: true })).ddOpen).toBe(false);
      expect((await create({ hidden: false })).ddOpen).toBe(true);
   });

   describe("summary", () => {
      it("says All when nothing is selected", async () => {
         const comp = await create();
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "A", value: "a", state: 8 }),
            makeSelectionValue({ label: "B", value: "b", state: 8 })];
         expect(comp.ddSummary).toBe("_#(js:All)");
      });

      it("names the one selected value", async () => {
         const comp = await create();
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "Asia", value: "asia", state: 9 }),
            makeSelectionValue({ label: "B", value: "b", state: 8 })];
         expect(comp.ddSummary).toBe("Asia");
      });

      it("names several selected values in order, comma separated", async () => {
         const comp = await create();
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "Berlin", value: "b", state: 9 }),
            makeSelectionValue({ label: "Skip", value: "s", state: 8 }),
            makeSelectionValue({ label: "Cairo", value: "c", state: 1 }),
            makeSelectionValue({ label: "Lagos", value: "l", state: 9 })];
         expect(comp.ddSummary).toBe("Berlin, Cairo, Lagos");
         expect(comp.ddCount).toBe(3);
      });

      it("lists the selected leaves of a tree, in order", async () => {
         const comp = await create();
         const leaf = (label: string, state: number) =>
            makeSelectionValue({ label, value: label, state });
         comp.controller.model = <any> {
            root: {
               label: "root", value: "root", state: 8,
               selectionList: { selectionValues: [
                  { label: "EU", value: "EU", state: 9, selectionList: { selectionValues: [
                     leaf("Berlin", 9), leaf("Paris", 8), leaf("Rome", 9)] } },
                  { label: "AF", value: "AF", state: 8, selectionList: { selectionValues: [
                     leaf("Cairo", 9)] } }] }
            }
         };
         expect(comp.ddSummary).toBe("Berlin, Rome, Cairo");
         expect(comp.ddCount).toBe(3);
      });

      it("has no count for nothing or one selected value", async () => {
         const comp = await create();
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "A", value: "a", state: 8 })];
         expect(comp.ddCount).toBe(0);
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "A", value: "a", state: 9 })];
         expect(comp.ddCount).toBe(0);
      });

      it("puts the whole list and the count in the accessible name", async () => {
         const comp = await create({ title: "Cities" });
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "Berlin", value: "b", state: 9 }),
            makeSelectionValue({ label: "Cairo", value: "c", state: 9 })];
         expect(comp.ddAriaLabel).toMatch(/^Cities: Berlin, Cairo, .*selected/);
         comp.controller.model.selectionList.selectionValues = [
            makeSelectionValue({ label: "Berlin", value: "b", state: 9 })];
         expect(comp.ddAriaLabel).toBe("Cities: Berlin");
      });
   });

   describe("geometry", () => {
      it("adds the gap and the top row to the open panel only", async () => {
         expect((await create({ hidden: false })).ddPanelExtra).toBe(40);
         expect((await create({ hidden: true })).ddPanelExtra).toBe(0);
         expect((await create({ vizModern: false, hidden: false })).ddPanelExtra).toBe(0);
      });

      it("takes no card inset into the panel", async () => {
         const comp = await create({ padding: { top: 16, left: 16, bottom: 16, right: 16 } });
         expect(comp.getContentLeft()).toBe(0);
         expect(comp.getContentTop()).toBe(0);
      });

      it("keeps the classic inset for the classic dropdown", async () => {
         const comp = await create({
            vizModern: false, padding: { top: 16, left: 16, bottom: 16, right: 16 } });
         expect(comp.getContentLeft()).toBe(16);
      });

      it("ignores the old search bar row in the modern dropdown", async () => {
         const modern = await create({ searchDisplayed: true });
         const classic = await create({ searchDisplayed: true, vizModern: false });
         expect(modern.searchRowDisplayed).toBe(false);
         expect(classic.searchRowDisplayed).toBe(true);
         expect(modern.getBodyHeight()).toBe(modern.cellHeight * modern.model.listHeight);
      });
   });

   describe("keyboard", () => {
      const key = (k: string, target: any) =>
         ({ key: k, target, stopPropagation: vi.fn(), preventDefault: vi.fn() }) as any;

      async function withHeader(fields: any = {}) {
         const comp = await create(fields);
         const header = { focus: vi.fn() };
         comp.ddHeader = { nativeElement: header } as any;
         return { comp, header };
      }

      it("opens on Enter and on Space", async () => {
         for(const k of ["Enter", " "]) {
            const { comp, header } = await withHeader();
            const event = key(k, header);
            comp.ddHeaderKeydown(event);
            expect(comp.controller.showSelf).toHaveBeenCalled();
            expect(event.stopPropagation).toHaveBeenCalled();
         }
      });

      it("opens on ArrowDown and moves to the first item", async () => {
         const { comp, header } = await withHeader();
         comp.controller.showSelf = vi.fn(() => comp.model.hidden = false);
         comp.ddHeaderKeydown(key("ArrowDown", header));
         expect(comp.model.hidden).toBe(false);
      });

      it("closes on Escape and returns focus to the field", async () => {
         const { comp, header } = await withHeader({ hidden: false });
         comp.controller.hideSelf = vi.fn(() => comp.model.hidden = true);
         comp.ddHeaderKeydown(key("Escape", header));
         expect(comp.controller.hideSelf).toHaveBeenCalled();
         expect(header.focus).toHaveBeenCalled();
      });

      it("leaves Escape alone when closed", async () => {
         const { comp, header } = await withHeader({ hidden: true });
         const event = key("Escape", header);
         comp.ddHeaderKeydown(event);
         expect(event.stopPropagation).not.toHaveBeenCalled();
      });

      it("ignores keys that do not come from the field itself", async () => {
         const { comp } = await withHeader();
         comp.ddHeaderKeydown(key("Enter", {}));
         expect(comp.controller.showSelf).not.toHaveBeenCalled();
      });

      it("does nothing in the classic dropdown", async () => {
         const { comp, header } = await withHeader({ vizModern: false });
         comp.ddHeaderKeydown(key("Enter", header));
         expect(comp.controller.showSelf).not.toHaveBeenCalled();
      });

      it("steps through the items with the arrow keys", async () => {
         const { comp, header } = await withHeader({ hidden: false });
         comp.ddHeaderKeydown(key("ArrowDown", header));
         expect(comp.lastCellSelectedIndex).toBe(0);
         comp.ddHeaderKeydown(key("ArrowDown", header));
         expect(comp.lastCellSelectedIndex).toBe(1);
         comp.ddHeaderKeydown(key("ArrowUp", header));
         expect(comp.lastCellSelectedIndex).toBe(0);
      });

      it("returns from the first item to the field", async () => {
         const { comp, header } = await withHeader({ hidden: false });
         comp.ddHeaderKeydown(key("ArrowDown", header));
         comp.ddHeaderKeydown(key("ArrowUp", header));
         expect(comp.lastCellSelectedIndex).toBe(-1);
      });

      it("a header click toggles the modern dropdown", async () => {
         const comp = await create({ hidden: true });
         comp.headerClick();
         expect(comp.controller.showSelf).toHaveBeenCalled();
      });
   });
});
