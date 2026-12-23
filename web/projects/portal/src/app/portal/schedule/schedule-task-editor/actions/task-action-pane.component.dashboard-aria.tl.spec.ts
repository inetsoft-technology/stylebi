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
 * #85260: the dashboard inputs take their accessible name from the "Select a Dashboard" message
 * key, not a hard-coded lowercase English string.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import {
   makeAction,
   makeModel,
   renderTaskActionPane,
   resetMocks,
} from "./task-action-pane.test-helpers";

beforeEach(() => resetMocks());
afterEach(() => vi.restoreAllMocks());

describe("TaskActionPane dashboard input accessible name (#85260)", () => {
   it("uses the Select a Dashboard key for the visible and the hidden input", async () => {
      const model = makeModel();
      model.viewsheetEnabled = true;
      const { fixture } = await renderTaskActionPane(model);
      const root: HTMLElement = fixture.nativeElement;

      for(const id of ["dashboardLabel", "dashboard"]) {
         expect(root.querySelector("#" + id).getAttribute("aria-label")).toBe("_#(Select a Dashboard)");
      }
   });
});
