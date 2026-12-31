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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { render } from "@testing-library/angular";

import { WSCompositeTableBreadcrumbComponent } from "./ws-composite-table-breadcrumb.component";

async function renderBand(tableClassType: string) {
   const breadcrumb = <any> { compositeTable: { name: "Data", tableClassType } };
   const { container } = await render(WSCompositeTableBreadcrumbComponent, {
      componentProperties: { breadcrumbs: [breadcrumb], selectedBreadcrumb: breadcrumb },
      schemas: [NO_ERRORS_SCHEMA]
   });

   return container.querySelector(".composite-breadcrumb-label");
}

describe("WSCompositeTableBreadcrumbComponent mode label", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   it.each([
      ["RelationalJoinTableAssembly", "_#(Editing join):"],
      ["MergeJoinTableAssembly", "_#(Editing join):"],
      ["ConcatenatedTableAssembly", "_#(Editing concatenation):"]
   ])("names what is being edited in the modern look (%s)", async (type, text) => {
      document.body.classList.add("viz-shell");

      expect((await renderBand(type)).textContent.trim()).toBe(text);
   });

   it("has no label in the classic look", async () => {
      expect(await renderBand("RelationalJoinTableAssembly")).toBeNull();
   });
});
