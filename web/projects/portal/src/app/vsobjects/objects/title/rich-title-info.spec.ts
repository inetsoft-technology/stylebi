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
import { describe, expect, it } from "vitest";
import { RichTitleModel } from "../../model/rich-title-model";
import { NavigationKeys } from "../navigation-keys";
import { focusInfoButton, InfoBox, infoButtonBoxes, infoButtonCount, richLaneToolbarWidth,
         richTitleContentLeft } from "./rich-title-info";

function text(x: number): any {
   return { text: "Revenue", x, top: 0, width: 50, height: 14, ascent: 11, cssFont: "", color: "" };
}

function info(x: number, top: number): any {
   return { text: "", x, top, width: 14, height: 14, ascent: 11, cssFont: "", color: "",
            kind: "symbol", path: "M0 0", tooltip: "About revenue" };
}

function line(x: number, top: number, width: number, height: number, runs: any[]): any {
   return { x, top, width, height, ascent: 11, runs };
}

function cell(row: number, col: number, x: number, y: number, lines: any[]): any {
   return { row, col, rowSpan: 1, colSpan: 1, x, y, width: 120, height: 40, radius: 0,
            boxX: 0, boxY: 0, boxWidth: 0, boxHeight: 0, lines };
}

function title(cells: any[], offsetY = 5): RichTitleModel {
   return { width: 300, columnWidths: [], rowHeights: [24, 20], columnGap: 0, rowGap: 0,
            contentHeight: 50, laneHeight: 60, offsetY, cells };
}

function box(left: number, row = 0, width = 24): InfoBox {
   return { left, top: 0, width, height: 24, row };
}

describe("rich title info buttons", () => {
   it("infoButtonBoxes lists info runs in reading order with offsets", () => {
      const model = title([
         cell(1, 0, 0, 30, [line(10, 2, 100, 20, [text(0), info(40, 3)])]),
         cell(0, 1, 200, 0, [line(0, 0, 60, 24, [
            info(30, 5),
            { ...info(0, 0), tooltip: undefined },
            { ...text(0), kind: "badge" }
         ])]),
         cell(0, 0, 0, 0, [line(4, 0, 120, 24, [info(90, 5)])])
      ]);

      // each button grows to 24px around its icon, inside its line
      expect(infoButtonBoxes(model)).toEqual([
         { left: 0 + 4 + 85, top: 5, width: 24, height: 24, row: 0 },
         { left: 200 + 0 + 25, top: 5, width: 24, height: 24, row: 0 },
         { left: 0 + 10 + 35, top: 5 + 30 + 2, width: 24, height: 20, row: 1 }
      ]);
   });

   it("infoButtonBoxes is empty without a title or info runs", () => {
      expect(infoButtonBoxes(null)).toEqual([]);
      expect(infoButtonBoxes(<any> { rows: [] })).toEqual([]);
      expect(infoButtonBoxes(title([cell(0, 0, 0, 0, [line(0, 0, 60, 24, [text(0)])])])))
         .toEqual([]);
   });

   it("no overlap keeps the full width", () => {
      expect(richLaneToolbarWidth(300, 80, [], 0)).toBe(300);
      expect(richLaneToolbarWidth(300, 80, [box(100)], 0)).toBe(300);
      // ends where the pill starts
      expect(richLaneToolbarWidth(300, 80, [box(196)], 0)).toBe(300);
   });

   it("an overlapping row-1 button moves the pill left of it", () => {
      expect(richLaneToolbarWidth(300, 80, [box(250)], 6)).toBe(6 + 250 - 4);
      // the leftmost of the overlapping buttons
      expect(richLaneToolbarWidth(300, 80, [box(100), box(270), box(230)], 6))
         .toBe(6 + 230 - 4);
      expect(richLaneToolbarWidth(300, 80, [box(250)], 6, 8)).toBe(6 + 250 - 8);
   });

   it("a pill moved onto a second row-1 button moves on past it", () => {
      // clear of the pill at first; the first step ends the pill at 246, over 190 .. 214
      expect(richLaneToolbarWidth(300, 80, [box(250), box(190)], 0)).toBe(190 - 4);
      // a third step would pass the lane's start
      expect(richLaneToolbarWidth(200, 80, [box(170), box(110), box(50)], 0)).toBe(80);
   });

   it("a button on row 2 is ignored", () => {
      expect(richLaneToolbarWidth(300, 80, [box(250, 1)], 6)).toBe(300);
   });

   it("the width never goes below the pill", () => {
      expect(richLaneToolbarWidth(100, 80, [box(10)], 0)).toBe(80);
   });

   it("the content box starts inside the title's border and padding", () => {
      expect(richTitleContentLeft(<any> { border: { left: "2px solid #000" },
                                          padding: { left: 6 } })).toBe(8);
      expect(richTitleContentLeft(<any> { border: { left: null } })).toBe(0);
      expect(richTitleContentLeft(null)).toBe(0);
   });
});

describe("infoButtonCount", () => {
   const two = title([cell(0, 0, 0, 0, [line(0, 0, 120, 24, [info(0, 5), info(60, 5)])])]);

   it("counts the buttons of a chart and of every table", () => {
      for(const objectType of ["VSChart", "VSTable", "VSCrosstab", "VSCalcTable"]) {
         expect(infoButtonCount(<any> { objectType, richTitle: two })).toBe(2);
      }
   });

   it("is 0 without an object, a rich title or a button", () => {
      expect(infoButtonCount(null)).toBe(0);
      expect(infoButtonCount(undefined)).toBe(0);
      expect(infoButtonCount(<any> { objectType: "VSTable" })).toBe(0);
      expect(infoButtonCount(<any> { objectType: "VSTable", richTitle: title([]) })).toBe(0);
   });
});

describe("focusInfoButton", () => {
   let root: HTMLElement;
   let buttons: HTMLElement[];
   const send = (name: string, key: NavigationKeys, index: number) =>
      focusInfoButton(root, "Table1", { focused: name ? <any> { absoluteName: name } : null, key, index });

   beforeEach(() => {
      root = document.createElement("div");
      root.innerHTML = `<button class="rich-title-info"></button>` +
         `<button class="rich-title-info"></button><button></button>`;
      document.body.appendChild(root);
      buttons = Array.from(root.querySelectorAll("button"));
   });

   afterEach(() => root.remove());

   it("focuses the button of the index and ignores any other key", () => {
      send("Table1", NavigationKeys.TAB, 1);
      expect(document.activeElement).toBe(buttons[1]);
      send("Table1", NavigationKeys.SHIFT_TAB, 0);
      expect(document.activeElement).toBe(buttons[0]);
      send("Table1", NavigationKeys.DOWN, 1);
      send("Table1", NavigationKeys.TAB, 5);
      expect(document.activeElement).toBe(buttons[0]);
   });

   it("lets go of its own button only", () => {
      send("Table1", NavigationKeys.TAB, 0);
      send(null, NavigationKeys.TAB, -1);
      expect(document.activeElement).toBe(document.body);

      buttons[2].focus();
      send("List1", NavigationKeys.TAB, -1);
      expect(document.activeElement).toBe(buttons[2]);
   });

   it("copes with no container and no event", () => {
      expect(() => focusInfoButton(null, "Table1",
                                   { focused: null, key: NavigationKeys.TAB, index: -1 })).not.toThrow();
      expect(() => focusInfoButton(root, "Table1", null)).not.toThrow();
   });
});
