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
   (ctx.comp as any).dataLoaded = true;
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
      (comp as any).dataLoaded = false;

      expect(comp.showEmptyState).toBe(false);
   });

   it("is not shown while a load is running or pending", () => {
      const running = emptyModern();
      (running.comp as any).loading = 1;
      expect(running.comp.showEmptyState).toBe(false);

      const pending = emptyModern();
      (pending.comp as any).loadPending = true;
      expect(pending.comp.showEmptyState).toBe(false);

      const assemblyLoading = emptyModern();
      (assemblyLoading.comp as any).loadingCount = 1;
      expect(assemblyLoading.comp.showEmptyState).toBe(false);
   });

   it("is not shown when a data row exists", () => {
      expect(emptyModern({ rowCount: 2 }).comp.showEmptyState).toBe(false);
   });

   it("is not shown outside the viewer", () => {
      const ctx = createTableComponent({
         model: { vizModern: true, rowCount: 1, headerRowCount: 1 },
         contextProvider: {
            viewer: false, preview: false, binding: false, composer: true,
            vsWizardPreview: false, vsWizard: false, embedAssembly: false,
         },
      });
      (ctx.comp as any).dataLoaded = true;

      expect(ctx.comp.showEmptyState).toBe(false);
   });

   it("places the line under the header rows", () => {
      const { comp } = emptyModern({ headerRowHeights: [30] });

      expect(comp.emptyStateTop).toBe(comp.tableWrapperTop + 30);
   });
});
