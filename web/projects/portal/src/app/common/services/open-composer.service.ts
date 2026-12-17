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
import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable, of } from "rxjs";
import { switchMap } from "rxjs/operators";

const COMPOSER_CHECK_URI: string = "../api/portal/is-composer-open";
const COMPOSER_CLEAR_URI: string = "../api/portal/clear-composer-open";
export const COMPOSER_CHANNEL = "composer";
export const COMPOSER_PING = "composer-ping";
export const COMPOSER_PONG = "composer-pong";
const COMPOSER_PING_TIMEOUT = 500;

@Injectable({
   providedIn: "root"
})
export class OpenComposerService {
   constructor(private http: HttpClient) {
   }

   /**
    * Emits true only if a composer is registered on the server and a composer tab of this
    * browser answers a ping. A registration without a live tab is stale (e.g. the tab crashed
    * and the disconnect was never seen); it is cleared on the server and false is emitted.
    */
   public get composerOpen(): Observable<boolean> {
      return this.http.get<boolean>(COMPOSER_CHECK_URI).pipe(
         switchMap(open => {
            if(!open) {
               return of(false);
            }

            return new Observable<boolean>(subscriber => {
               if(typeof BroadcastChannel === "undefined") {
                  subscriber.next(true);
                  subscriber.complete();
                  return undefined;
               }

               const bc = new BroadcastChannel(COMPOSER_CHANNEL);
               let done = false;
               const finish = (live: boolean) => {
                  if(done) {
                     return;
                  }

                  done = true;
                  clearTimeout(timer);
                  bc.close();

                  if(live) {
                     subscriber.next(true);
                     subscriber.complete();
                  }
                  else {
                     // stale registration: clear it, then report not open
                     this.http.post(COMPOSER_CLEAR_URI, null).subscribe({
                        next: () => { subscriber.next(false); subscriber.complete(); },
                        error: () => { subscriber.next(true); subscriber.complete(); }
                     });
                  }
               };

               bc.onmessage = (evt) => {
                  if(evt.data === COMPOSER_PONG) {
                     finish(true);
                  }
               };
               const timer = setTimeout(() => finish(false), COMPOSER_PING_TIMEOUT);
               bc.postMessage(COMPOSER_PING);

               return () => {
                  if(!done) {
                     done = true;
                     clearTimeout(timer);
                     bc.close();
                  }
               };
            });
         })
      );
   }
}
