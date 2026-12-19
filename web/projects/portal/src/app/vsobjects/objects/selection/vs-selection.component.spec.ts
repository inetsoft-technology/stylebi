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
   createSelectionComponent,
   makeMockListModel,
   makeMockTreeModel
} from "./vs-selection.component.test-helpers";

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

   it("follows a dropdown's horizontal inset", async () => {
      const comp = await list({ padding: inset(16), dropdown: true, maxMode: false });

      expect(comp.getTitleTextLeft()).toBe(22);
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
