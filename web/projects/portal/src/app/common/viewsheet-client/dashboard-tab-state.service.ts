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

import { Injectable, Injector, NgZone } from "@angular/core";
import { StompClientService } from "../../../../../shared/stomp/stomp-client.service";
import { TouchAssetEvent } from "../../composer/gui/ws/socket/touch-asset-event";
import { ViewsheetClientService } from "./viewsheet-client.service";

const TOUCH_ASSET_URI: string = "/events/composer/touch-asset";
const CLOSE_VIEWSHEET_SOCKET_URI: string = "/events/composer/viewsheet/close";

interface ParkedDashboard {
   runtimeId: string;
   client: ViewsheetClientService;
   timer: any;
   parkedAt: number;
}

/**
 * Remembers the runtime viewsheet of a dashboard tab that the user switched away from, so that
 * returning to the tab reopens the same runtime (with its selections, drills and brushes)
 * instead of a fresh one.
 *
 * While parked, the runtime is kept alive on the server by a light keep-alive event sent over a
 * dedicated connection. A parked runtime is released after MAX_PARK_TIME so that an abandoned
 * tab does not hold server memory for the whole session.
 */
@Injectable({
   providedIn: "root"
})
export class DashboardTabStateService {
   static readonly KEEP_ALIVE_INTERVAL = 60000;
   static readonly MAX_PARK_TIME = 60 * 60 * 1000;
   // each parked runtime holds server memory and a websocket (the per-user limit is 20)
   static readonly MAX_PARKED = 5;

   private parked = new Map<string, ParkedDashboard>();

   // the connection services are resolved only when a runtime is parked, so that injecting this
   // service (logout, dashboard delete) needs no websocket infrastructure
   constructor(private injector: Injector) {
   }

   /**
    * Keeps the runtime of a dashboard alive after its viewer is destroyed.
    */
   park(dashboard: string, runtimeId: string): void {
      if(!dashboard || !runtimeId) {
         return;
      }

      // a stale entry of the same dashboard is replaced and closed
      this.release(dashboard);

      const client = new ViewsheetClientService(this.injector.get(StompClientService), this.injector.get(NgZone));
      client.runtimeId = runtimeId;
      client.connect();

      const entry: ParkedDashboard = {runtimeId, client, timer: null, parkedAt: Date.now()};
      entry.timer = setInterval(() => this.keepAlive(dashboard, entry),
         DashboardTabStateService.KEEP_ALIVE_INTERVAL);
      this.parked.set(dashboard, entry);

      // keep the most recent ones: a Map iterates in insertion order, so the first is the oldest
      while(this.parked.size > DashboardTabStateService.MAX_PARKED) {
         this.release(this.parked.keys().next().value);
      }
   }

   /**
    * Takes the parked runtime of a dashboard, if any. The caller reopens it and becomes
    * responsible for it again.
    */
   take(dashboard: string): string | null {
      const entry = this.parked.get(dashboard);

      if(!entry) {
         return null;
      }

      this.parked.delete(dashboard);
      this.stop(entry);

      return entry.runtimeId;
   }

   /**
    * Closes the parked runtime of a dashboard on the server.
    */
   release(dashboard: string): void {
      const entry = this.parked.get(dashboard);

      if(!entry) {
         return;
      }

      this.parked.delete(dashboard);
      entry.client.sendEvent(CLOSE_VIEWSHEET_SOCKET_URI);
      // give the queued close event time to be sent before the connection goes away
      clearInterval(entry.timer);
      setTimeout(() => entry.client.ngOnDestroy(), 2000);
   }

   releaseAll(): void {
      Array.from(this.parked.keys()).forEach(name => this.release(name));
   }

   has(dashboard: string): boolean {
      return this.parked.has(dashboard);
   }

   private keepAlive(dashboard: string, entry: ParkedDashboard): void {
      if(Date.now() - entry.parkedAt > DashboardTabStateService.MAX_PARK_TIME) {
         this.release(dashboard);
         return;
      }

      const event = new TouchAssetEvent();
      event.setDesign(false);
      event.setChanged(false);
      event.setUpdate(false);
      entry.client.sendEvent(TOUCH_ASSET_URI, event);
   }

   private stop(entry: ParkedDashboard): void {
      clearInterval(entry.timer);
      entry.client.ngOnDestroy();
   }
}
