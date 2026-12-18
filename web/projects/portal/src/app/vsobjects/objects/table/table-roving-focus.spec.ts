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

import { controlName } from "./table-a11y-names";
import { rovingFocusIn, rovingKeydown, syncRovingStops } from "./table-roving-focus";
import { Tool } from "../../../../../../shared/util/tool";

describe("roving tab stops (#84551)", () => {
   let container: HTMLElement;

   const build = (links: number, sorts: number) => {
      container = document.createElement("div");
      container.innerHTML =
         Array.from({ length: sorts }, () => `<i data-roving="sort" tabindex="-1"></i>`).join("") +
         Array.from({ length: links }, () => `<div data-roving="link" tabindex="-1"></div>`).join("") +
         `<div tabindex="0" id="plain"></div>`;
      document.body.appendChild(container);
   };

   const stops = (group: string) =>
      container.querySelectorAll(`[data-roving="${group}"][tabindex="0"]`).length;

   afterEach(() => container.remove());

   it("leaves one tab stop per group however many members there are", () => {
      build(99, 7);
      syncRovingStops(container);
      expect(stops("link")).toBe(1);
      expect(stops("sort")).toBe(1);
      // the first member, and nothing else changed
      expect(container.querySelector("[data-roving=link]").getAttribute("tabindex")).toBe("0");
      expect(container.querySelector("#plain").getAttribute("tabindex")).toBe("0");
   });

   it("keeps the stop on a member that was focused, and repairs it when that member is gone", () => {
      build(5, 0);
      syncRovingStops(container);
      const third = container.querySelectorAll<HTMLElement>("[data-roving=link]")[2];
      rovingFocusIn(container, third);
      expect(third.getAttribute("tabindex")).toBe("0");
      expect(stops("link")).toBe(1);
      third.remove();
      syncRovingStops(container);
      expect(stops("link")).toBe(1);
   });

   it("moves with the arrow keys, Home and End inside the group, and stops at the ends", () => {
      build(4, 2);
      syncRovingStops(container);
      const links = Array.from(container.querySelectorAll<HTMLElement>("[data-roving=link]"));
      const press = (key: string, target: HTMLElement) => {
         const event = new KeyboardEvent("keydown", { key, bubbles: true, cancelable: true });
         Object.defineProperty(event, "target", { value: target });
         return { used: rovingKeydown(container, event), event };
      };

      links[0].focus();
      expect(press("ArrowDown", links[0]).used).toBe(true);
      expect(document.activeElement).toBe(links[1]);
      press("End", links[1]);
      expect(document.activeElement).toBe(links[3]);
      press("ArrowDown", links[3]);
      expect(document.activeElement).toBe(links[3]);
      press("Home", links[3]);
      expect(document.activeElement).toBe(links[0]);
      expect(press("a", links[0]).used).toBe(false);
      expect(press("ArrowDown", container.querySelector("#plain")).used).toBe(false);
   });
});

describe("control names (#84551)", () => {
   beforeEach(() => {
      vi.spyOn(Tool, "formatCatalogString").mockImplementation(
         (fmt: string, args: any[]) => fmt.replace(/^_#\(js:(.*)\)$/, "$1")
            .replace(/\{(\d)\}/g, (_m, i) => String(args[Number(i)])));
   });

   afterEach(() => vi.restoreAllMocks());

   const name = (table: any, cell: any) =>
      controlName("_#(js:Sort by {0})", "_#(js:Sort by {0}, {1})", table, cell, "2022");

   it("keeps the short name in a plain table", () => {
      expect(name({ headerRowCount: 1, headerColCount: 0 }, { field: "x", row: 0, col: 1 }))
         .toBe("Sort by 2022");
   });

   it("tells a crosstab row header from a column header with the same text", () => {
      const t = { headerRowCount: 1, headerColCount: 1 };
      expect(name(t, { field: "Year", row: 2, col: 0 })).toBe("Sort by 2022, Year");
      expect(name(t, { field: "2022", row: 0, col: 2 })).toBe("Sort by 2022, column");
      expect(name(t, { field: "", row: 2, col: 0 })).toBe("Sort by 2022, row");
   });
});
