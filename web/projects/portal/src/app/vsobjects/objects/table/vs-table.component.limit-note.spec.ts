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
 * BaseTable.showLimitNote (#84578): the modern viewer note shown when the Max Rows Warning option
 * is on and the row cap cut the result (the server sets limitMessage). Shared by the three tables.
 */

import { createTableComponent } from "./vs-table.component.test-helpers";

afterEach(() => vi.restoreAllMocks());

function limited(overrides: any = {}) {
   return createTableComponent({
      model: { vizModern: true, limitMessage: "cut", titleVisible: true,
               titleFormat: { height: 24 }, ...overrides }
   });
}

describe("BaseTable.showLimitNote", () => {
   it("is shown on the modern viewer when the server sent a limit message", () => {
      expect(limited().comp.showLimitNote).toBe(true);
   });

   it("is not shown on the classic look", () => {
      expect(limited({ vizModern: false }).comp.showLimitNote).toBe(false);
   });

   it("is not shown when there is no limit message", () => {
      expect(limited({ limitMessage: "" }).comp.showLimitNote).toBe(false);
      expect(limited({ limitMessage: undefined }).comp.showLimitNote).toBe(false);
   });

   it("sits in the title lane, at the title height, when the title is visible", () => {
      const { comp } = limited();

      expect(comp.limitNoteInTitle).toBe(true);
      expect(comp.limitNoteHeight).toBe(24);
   });

   it("falls back to the card corner when the title is hidden", () => {
      const { comp } = limited({ titleVisible: false });

      expect(comp.limitNoteInTitle).toBe(false);
      expect(comp.limitNoteHeight).toBeNull();
   });
});
