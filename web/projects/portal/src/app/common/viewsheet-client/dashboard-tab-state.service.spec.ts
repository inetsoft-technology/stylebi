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

import { NgZone } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { StompClientService } from "../../../../../shared/stomp/stomp-client.service";
import { DashboardTabStateService } from "./dashboard-tab-state.service";
import { ViewsheetClientService } from "./viewsheet-client.service";

describe("DashboardTabStateService", () => {
   let service: DashboardTabStateService;
   let sent: {runtimeId: string, dest: string}[];

   beforeEach(() => {
      vi.useFakeTimers();
      sent = [];
      vi.spyOn(ViewsheetClientService.prototype, "connect").mockImplementation(() => {});
      vi.spyOn(ViewsheetClientService.prototype, "ngOnDestroy").mockImplementation(() => {});
      vi.spyOn(ViewsheetClientService.prototype, "sendEvent").mockImplementation(
         function(this: ViewsheetClientService, dest: string) {
            sent.push({runtimeId: this.runtimeId, dest});
         });

      TestBed.configureTestingModule({
         providers: [
            DashboardTabStateService,
            {provide: StompClientService, useValue: {}},
            {provide: NgZone, useValue: new NgZone({})}
         ]
      });
      service = TestBed.inject(DashboardTabStateService);
   });

   afterEach(() => {
      service.releaseAll();
      vi.runOnlyPendingTimers();
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   it("returns the parked runtime id once", () => {
      service.park("Sales", "rt-1");
      expect(service.has("Sales")).toBe(true);
      expect(service.take("Sales")).toBe("rt-1");
      expect(service.take("Sales")).toBeNull();
   });

   it("returns null for an unknown dashboard", () => {
      expect(service.take("Nothing")).toBeNull();
   });

   it("ignores a park without a name or id", () => {
      service.park("", "rt-1");
      service.park("Sales", null);
      expect(service.has("Sales")).toBe(false);
   });

   it("keeps each parked runtime alive with a touch", () => {
      service.park("Sales", "rt-1");
      service.park("Construction", "rt-2");
      vi.advanceTimersByTime(DashboardTabStateService.KEEP_ALIVE_INTERVAL);

      const touches = sent.filter(s => s.dest.endsWith("touch-asset"));
      expect(touches.map(t => t.runtimeId).sort()).toEqual(["rt-1", "rt-2"]);
   });

   it("stops touching a runtime that was taken", () => {
      service.park("Sales", "rt-1");
      service.take("Sales");
      vi.advanceTimersByTime(DashboardTabStateService.KEEP_ALIVE_INTERVAL * 2);
      expect(sent.length).toBe(0);
   });

   it("closes a replaced parked runtime on the server", () => {
      service.park("Sales", "rt-1");
      service.park("Sales", "rt-2");
      expect(sent).toEqual([{runtimeId: "rt-1", dest: "/events/composer/viewsheet/close"}]);
      expect(service.take("Sales")).toBe("rt-2");
   });

   it("closes the oldest parked runtime when more than the maximum are parked", () => {
      for(let i = 0; i < DashboardTabStateService.MAX_PARKED + 1; i++) {
         service.park("d" + i, "rt-" + i);
      }

      expect(service.has("d0")).toBe(false);
      expect(service.has("d1")).toBe(true);
      expect(sent).toEqual([{runtimeId: "rt-0", dest: "/events/composer/viewsheet/close"}]);
   });

   it("releases a runtime parked longer than the maximum", () => {
      service.park("Sales", "rt-1");
      vi.advanceTimersByTime(DashboardTabStateService.MAX_PARK_TIME +
         DashboardTabStateService.KEEP_ALIVE_INTERVAL);
      expect(service.has("Sales")).toBe(false);
      expect(sent.some(s => s.dest.endsWith("viewsheet/close"))).toBe(true);
   });
});
