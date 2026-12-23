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
 * Bug #84429 - the pane's "recommendation pending" state, which disables Full Editor from the
 * moment a field is ticked until the preview of the new recommendation arrives.
 */
import {
   BINDING_TREE_MOCK,
   makeVSObject,
   renderComponent,
   resetMocks,
   tempName,
} from "./object-wizard-pane.test-fixtures";

beforeEach(() => {
   resetMocks();
});

function tick(count: number = 1): void {
   BINDING_TREE_MOCK.recommendRequestedSubject.next(count);
}

function refresh(comp: any, ts: number): void {
   comp["processRefreshVSObjectCommand"]({ info: makeVSObject({ absoluteName: tempName(ts) }) });
}

describe("ObjectWizardPane - recommendPending (Bug #84429)", () => {
   it("is false until a field is ticked and true right after, before any server answer", async () => {
      const { comp } = await renderComponent();
      expect(comp.recommendPending).toBe(false);

      tick();

      expect(comp.recommendPending).toBe(true);
   });

   it("stays pending on a refresh of the previous preview, clears for the new preview", async () => {
      const { comp } = await renderComponent();
      refresh(comp, 1000);
      tick();

      refresh(comp, 1000); // data refresh of the old preview
      expect(comp.recommendPending).toBe(true);

      refresh(comp, 2000); // preview of the new recommendation
      expect(comp.recommendPending).toBe(false);
   });

   it("clears when the first preview arrives", async () => {
      const { comp } = await renderComponent();
      tick();

      refresh(comp, 1000);

      expect(comp.recommendPending).toBe(false);
   });

   it("is not pending when the selection became empty", async () => {
      const { comp } = await renderComponent();
      tick(1);
      tick(0);

      expect(comp.recommendPending).toBe(false);
   });

   it("clears when the preview is removed", async () => {
      const { comp } = await renderComponent();
      refresh(comp, 1000);
      tick();

      (comp as any)["processRemoveVSObjectCommand"]({ name: tempName(1000) });

      expect(comp.recommendPending).toBe(false);
   });

   it("clears on an error message but not on info, warning or progress messages", async () => {
      const { comp } = await renderComponent();
      tick();

      (comp as any)["processMessageCommand"]({ message: "limit", type: "INFO" });
      expect(comp.recommendPending).toBe(true);
      (comp as any)["processMessageCommand"]({ message: "building", type: "PROGRESS" });
      expect(comp.recommendPending).toBe(true);
      (comp as any)["processMessageCommand"]({ message: "warn", type: "WARNING" });
      expect(comp.recommendPending).toBe(true);

      (comp as any)["processMessageCommand"]({ message: "failed", type: "ERROR" });
      expect(comp.recommendPending).toBe(false);
   });

   it("clears by itself when the request is lost", async () => {
      vi.useFakeTimers();

      try {
         const { comp } = await renderComponent();
         tick();
         expect(comp.recommendPending).toBe(true);

         vi.advanceTimersByTime(30001);

         expect(comp.recommendPending).toBe(false);
      }
      finally {
         vi.useRealTimers();
      }
   });
});
