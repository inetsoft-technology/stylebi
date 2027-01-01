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

/** Bug #86266 7.3/2.5: an asset added without a drag goes through the steps of a drop. */

import "@angular/compiler";
import { of } from "rxjs";
import { ComponentTool } from "../../../../common/util/component-tool";
import { makeComponent, makeWorksheet } from "./ws-assembly-graph-pane.component.test-helpers";

const ENTRY: any = {identifier: "table:a", type: "PHYSICAL_TABLE", properties: {}};
const CHECK = "../api/composer-worksheet/open-asset/check-trap/rt1";

afterEach(() => vi.restoreAllMocks());

function setup(body: any) {
   const modelService = {sendModel: vi.fn(() => of({body}))};
   const worksheet = makeWorksheet({runtimeId: "rt1", id: "ws:self"} as any);
   const made = makeComponent({modelService, worksheet});
   const notified: any[] = [];
   made.comp.onNotification.subscribe(n => notified.push(n));
   return {...made, notified, modelService};
}

describe("worksheet graph pane: addAssets", () => {
   it("checks for a trap, then opens the asset, and greets the first data block", () => {
      const {comp, mocks, modelService, notified} = setup(null);

      comp.addAssets([ENTRY]);

      expect(notified.map(n => n.message)).toEqual(["_#(js:composer.ws.graphPane.checkDataBlock)"]);
      expect((modelService.sendModel.mock.calls[0] as any[])[0]).toBe(CHECK);
      const [uri, event] = mocks.wsClient.sendEvent.mock.calls[0];
      expect(uri).toBe("/events/composer/worksheet/open-asset");
      expect(event).toBe((modelService.sendModel.mock.calls[0] as any[])[1]);
      expect(event.entries).toEqual([ENTRY]);
      expect([event.top, event.left]).toEqual([30, 30]);
   });

   it("waits for the trap alert's answer", async () => {
      const {comp, mocks} = setup({trapMessage: "trap"});
      const alert = vi.spyOn(ComponentTool, "showTrapAlert").mockResolvedValue("no");

      comp.addAssets([ENTRY]);
      await Promise.resolve();

      expect(alert).toHaveBeenCalled();
      expect(mocks.wsClient.sendEvent).not.toHaveBeenCalled();
   });

   // rework 1: a keyboard add must not cover a block
   it("goes to a free place, also while an earlier add has not arrived", () => {
      const {comp, mocks} = setup(null);
      const block = (left: number, top: number) => ({left, top, width: 150, height: 80} as any);
      (comp as any).jspContainerMain = {
         nativeElement: {scrollTop: 0, scrollLeft: 0, clientWidth: 400}
      };
      vi.spyOn(mocks.worksheet, "assemblies").mockReturnValue([block(30, 30)]);

      comp.addAssets([ENTRY]);
      comp.addAssets([ENTRY]);
      vi.mocked(mocks.worksheet.assemblies)
         .mockReturnValue([block(30, 30), block(200, 30), block(30, 130)]);
      comp.addAssets([ENTRY]);

      expect(mocks.wsClient.sendEvent.mock.calls.map(c => [c[1].left, c[1].top]))
         .toEqual([[200, 30], [30, 130], [200, 130]]);
   });

   it("looks for the free place in the visible part of the canvas", () => {
      const {comp, mocks} = setup(null);
      (comp as any).jspContainerMain = {
         nativeElement: {scrollTop: 500, scrollLeft: 100, clientWidth: 400}
      };

      comp.addAssets([ENTRY]);

      const event = mocks.wsClient.sendEvent.mock.calls[0][1];
      expect([event.left, event.top]).toEqual([130, 530]);
   });

   it("reuses the place of an add that was undone", () => {
      const {comp, mocks} = setup(null);
      (comp as any).jspContainerMain = {
         nativeElement: {scrollTop: 0, scrollLeft: 0, clientWidth: 400}
      };
      const assemblies = vi.spyOn(mocks.worksheet, "assemblies").mockReturnValue([]);

      comp.addAssets([ENTRY]);
      assemblies.mockReturnValue([{left: 30, top: 30, width: 150, height: 80} as any]);
      comp.ngDoCheck();
      assemblies.mockReturnValue([]);
      comp.addAssets([ENTRY]);

      expect(mocks.wsClient.sendEvent.mock.calls.map(c => [c[1].left, c[1].top]))
         .toEqual([[30, 30], [30, 30]]);
   });

   it("frees the place of an add cancelled at the trap alert", async () => {
      const {comp, mocks} = setup({trapMessage: "trap"});
      (comp as any).jspContainerMain = {
         nativeElement: {scrollTop: 0, scrollLeft: 0, clientWidth: 400}
      };
      const alert = vi.spyOn(ComponentTool, "showTrapAlert").mockResolvedValue("no");

      comp.addAssets([ENTRY]);
      await Promise.resolve();
      alert.mockResolvedValue("yes");
      comp.addAssets([ENTRY]);
      await Promise.resolve();

      expect(mocks.wsClient.sendEvent.mock.calls.map(c => [c[1].left, c[1].top]))
         .toEqual([[30, 30]]);
   });

   it("refuses the worksheet itself", () => {
      const {comp, mocks, modelService} = setup(null);
      vi.spyOn(console, "warn").mockImplementation(() => {});

      comp.addAssets([{identifier: "ws:self", type: "WORKSHEET", properties: {}} as any]);

      expect(modelService.sendModel).not.toHaveBeenCalled();
      expect(mocks.wsClient.sendEvent).not.toHaveBeenCalled();
   });
});
