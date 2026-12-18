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

/**
 * BaseTable.showEmptyState: the modern viewer line shown when a table, crosstab or freehand table
 * has finished loading and holds no data row. The three components share the getter.
 */

import { createTableComponent } from "./vs-table.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

function emptyModern(overrides: any = {}) {
   const ctx = createTableComponent({ model: { vizModern: true, rowCount: 1, headerRowCount: 1, ...overrides } });
   (ctx.comp as any).emptyResult = true;
   return ctx;
}

describe("BaseTable.showEmptyState", () => {
   it("is shown for a loaded, modern viewer table with no data row", () => {
      expect(emptyModern().comp.showEmptyState).toBe(true);
   });

   it("is not shown on the classic look", () => {
      expect(emptyModern({ vizModern: false }).comp.showEmptyState).toBe(false);
   });

   it("is not shown before the first load command has been applied", () => {
      const { comp } = emptyModern();
      (comp as any).emptyResult = false;

      expect(comp.showEmptyState).toBe(false);
   });

   it("stays shown while a reload runs, so a refresh does not blink it off", () => {
      const running = emptyModern();
      (running.comp as any).loading = 1;
      (running.comp as any).loadPending = true;
      running.comp.model = { ...running.comp.model, rowCount: 0, headerRowCount: 0 } as any;

      expect(running.comp.showEmptyState).toBe(true);
   });

   it("is not shown for a table with no data source", () => {
      expect(emptyModern({ sourceType: -1 }).comp.showEmptyState).toBe(false);
   });

   it("is not shown when the applied result held a data row", () => {
      const { comp } = emptyModern();
      (comp as any).emptyResult = false;

      expect(comp.showEmptyState).toBe(false);
   });

   it("is not shown outside the viewer", () => {
      const ctx = createTableComponent({
         model: { vizModern: true, rowCount: 1, headerRowCount: 1 },
         contextProvider: {
            viewer: false, preview: false, binding: false, composer: true,
            vsWizardPreview: false, vsWizard: false, embedAssembly: false,
         },
      });
      (ctx.comp as any).emptyResult = true;

      expect(ctx.comp.showEmptyState).toBe(false);
   });

   it("places the line under the header rows", () => {
      const { comp } = emptyModern({ headerRowHeights: [30] });

      expect(comp.emptyStateTop).toBe(comp.tableWrapperTop + 30);
   });
});
