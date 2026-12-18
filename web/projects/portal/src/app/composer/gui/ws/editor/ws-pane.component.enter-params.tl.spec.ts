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
 * WSPaneComponent — enterParams: the saved columns are checked after a worksheet is first
 * opened, by a second event sent right after the open event.
 */

import { describe, expect, it, vi } from "vitest";
import { renderComponent, makeMocks } from "./ws-pane.component.test-helpers";

const URI_VARIABLE_INPUT = "/events/ws/dialog/variable-input-dialog";

async function enterParams(init: boolean) {
   const mocks = makeMocks();
   mocks.worksheet.init = init;
   const { comp } = await renderComponent(mocks);
   const model = { varInfos: [{ name: "site", type: "string", value: ["a"],
                                userSelected: false, usedInOneOf: false }] };
   mocks.modalService.open.mockReturnValue({ result: Promise.resolve(model) });
   mocks.wsClient.sendEvent.mockClear();
   comp.enterParams([] as any);
   await vi.waitFor(() => expect(mocks.wsClient.sendEvent).toHaveBeenCalled());
   await Promise.resolve();
   return mocks.wsClient.sendEvent.mock.calls.filter(c => c[0] === URI_VARIABLE_INPUT)
      .map(c => c[1]);
}

describe("WSPaneComponent enterParams saved-columns check", () => {
   it("sends the open event and then a check-only event on the first open", async () => {
      const events = await enterParams(false);

      expect(events.length).toBe(2);
      expect(events[0].initial).toBe(true);
      expect(events[0].checkSavedColumnsOnly).toBeFalsy();
      expect(events[1].initial).toBe(false);
      expect(events[1].checkSavedColumnsOnly).toBe(true);
   });

   it("sends only the normal event when the worksheet is already open", async () => {
      const events = await enterParams(true);

      expect(events.length).toBe(1);
      expect(events[0].initial).toBe(false);
      expect(events[0].checkSavedColumnsOnly).toBeFalsy();
   });
});
