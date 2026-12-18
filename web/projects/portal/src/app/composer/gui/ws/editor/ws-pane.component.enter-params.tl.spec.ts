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
const URI_CHECK_SAVED_COLUMNS = "/events/ws/dialog/variable-input-dialog/check-columns";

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
   return mocks.wsClient.sendEvent.mock.calls.filter(c => c[0] === URI_VARIABLE_INPUT ||
                                                    c[0] === URI_CHECK_SAVED_COLUMNS);
}

describe("WSPaneComponent enterParams saved-columns check", () => {
   it("sends the open event and then the check on its own endpoint on the first open", async () => {
      const calls = await enterParams(false);

      expect(calls.map(c => c[0])).toEqual([URI_VARIABLE_INPUT, URI_CHECK_SAVED_COLUMNS]);
      expect(calls[0][1].initial).toBe(true);
   });

   it("sends only the normal event when the worksheet is already open", async () => {
      const calls = await enterParams(true);

      expect(calls.map(c => c[0])).toEqual([URI_VARIABLE_INPUT]);
      expect(calls[0][1].initial).toBe(false);
   });
});
