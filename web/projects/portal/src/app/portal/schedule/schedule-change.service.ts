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
import { EventEmitter, Injectable, NgZone, OnDestroy } from "@angular/core";
import { Subscription } from "rxjs";
import { StompClientService } from "../../common/viewsheet-client";
import { StompClientConnection } from "../../../../../shared/stomp/stomp-client-connection";
import { ScheduleTaskChange } from "../../../../../shared/schedule/model/schedule-task-change";

@Injectable()
export class ScheduleChangeService implements OnDestroy {
   private subscriptions: Subscription = new Subscription();
   private connection: StompClientConnection;
   onChange = new EventEmitter<ScheduleTaskChange>();
   onFolderChange = new EventEmitter();
   onReconnect = new EventEmitter<void>();

   constructor(private stompClient: StompClientService, private zone: NgZone) {
      this.stompClient.connect("../vs-events").subscribe(
         (connection) => {
            this.connection = connection;
            this.subscriptions.add(connection.onReconnected.subscribe(
               () => this.zone.run(() => this.onReconnect.emit())));
            this.subscriptions.add(connection.subscribe(
                  "/user/schedule-changed",
                  (message) => this.zone.run(() => this.taskChanged(JSON.parse(message.frame.body))))
            );

            this.subscriptions.add(connection.subscribe(
               "/user/schedule-folder-changed",
               (message) => this.zone.run(() => this.onFolderChange.emit()))
            );
         }
      );
   }

   ngOnDestroy(): void {
      if(this.subscriptions) {
         this.subscriptions.unsubscribe();
         this.subscriptions = null;
      }

      if(this.connection) {
         this.connection.disconnect();
         this.connection = null;
      }
   }

   private taskChanged(change: ScheduleTaskChange) {
      this.onChange.emit(change);
   }
}