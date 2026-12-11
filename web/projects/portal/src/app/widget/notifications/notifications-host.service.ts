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
import { Injectable } from "@angular/core";
import { NotificationsComponent } from "./notifications.component";

/**
 * Lets any component show a toast in the app-level notifications component without a view of
 * its own (a toast inside a scaled dashboard object would be positioned and clipped by the
 * object). Does nothing when no host is registered, for example in the embed viewer.
 */
@Injectable({
   providedIn: "root"
})
export class NotificationsHostService {
   private host: NotificationsComponent = null;

   register(host: NotificationsComponent): void {
      this.host = host;
   }

   unregister(host: NotificationsComponent): void {
      if(this.host === host) {
         this.host = null;
      }
   }

   info(message: string): void {
      this.host?.info(message);
   }
}
