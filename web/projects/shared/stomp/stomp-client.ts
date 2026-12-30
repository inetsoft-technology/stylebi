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
import { EventEmitter, NgZone } from "@angular/core";
import { Router } from "@angular/router";
import { AsyncSubject, Observable, of as observableOf, Subject, Subscription } from "rxjs";
import { SsoHeartbeatService } from "../sso/sso-heartbeat.service";
import { LogoutService } from "../util/logout.service";
import { StompClientChannel } from "./stomp-client-channel";
import { StompClientConnection } from "./stomp-client-connection";

const SockJS = require("sockjs-client");
declare const window: any;
const GUEST_RELOAD_KEY = "inetsoftGuestSessionReload";
const GUEST_RELOAD_INTERVAL = 60000;
let guestReloading = false;

/**
 * Reactive wrapper for the StompJS client.
 */
export class StompClient {
   private client: Stomp.Client;
   private clientSubject = new Subject<Stomp.Client>();
   private clientChannel = new StompClientChannel(this.clientSubject);
   private referenceCount = 0;
   private connected = false;
   private heartbeatTimeoutId: any = null;
   private reconnectCnt = 0;
   private pendingConnections: Subject<StompClientConnection>[] = [];
   private heartbeat: EventEmitter<any> = new EventEmitter<any>();
   private emClient: boolean = false;
   private redirecting = false;
   private sessionEnded = false;
   private heartbeatSubscription?: Subscription;
   private heartbeatSource$?: Observable<void>;

   public reloadOnFailure: boolean;

   constructor(private endpoint: string, private onDisconnect: (endpoint: string) => any,
               private onReconnectError: (error: string) => any,
               private ssoHeartbeatService: SsoHeartbeatService,
               private logoutService: LogoutService, emClient: boolean, private baseHref: string,
               private customElement: boolean, heartbeatSource$?: Observable<void>)
   {
      this.emClient = emClient;

      if(heartbeatSource$) {
         this.heartbeatSource$ = heartbeatSource$;
         this.heartbeatSubscription = heartbeatSource$.subscribe(() => {
            this.heartbeat.emit({});
         });
      }

      this.client = this.createStompClient();
      this.client.connect({},
         () => {
            this.attachOnClose();
            this.clientSubject.next(this.client);
            this.pendingConnections.forEach((sub) => {
               sub.next(this.createConnection());
               sub.complete();
            });
            this.connected = true;
            this.pendingConnections = null;
         },
         (error: any) => {
            if(this.pendingConnections) {
               console.error("Disconnected from server: ", error);

               if(this.pendingConnections != null) {
                  this.pendingConnections.forEach((sub) => {
                     sub.error(error);
                  });
               }

               this.connected = false;
               this.pendingConnections = [];
               this.destroyHeartbeat();
               this.onDisconnect(this.endpoint);
               this.clientSubject.next(null);
               this.clientSubject.complete();
            }
            // this could be called after the connect callback has been received if the
            // connection was unexpectedly closed from the server side
            else if(this.connected) {
               this.reconnect(false);
            }
         });
   }

   private destroyHeartbeat(): void {
      if(this.heartbeatSubscription) {
         this.heartbeatSubscription.unsubscribe();
         this.heartbeatSubscription = null;
      }

      clearTimeout(this.heartbeatTimeoutId);
      this.heartbeatTimeoutId = null;
   }

   private resetHeartbeatTimer() {
      clearTimeout(this.heartbeatTimeoutId);
      this.heartbeatTimeoutId = setTimeout(() => {
         this.heartbeat.emit({});
         this.resetHeartbeatTimer();
      }, 25000);
   }

   private createStompClient(): Stomp.Client {
      /* use this to simulate a downgraded socket connection
      const transports = ["xhr-streaming"];
      const socket: any = new SockJS(resolveURL(this.endpoint), null, {transports});
       */
      let connectURL = this.resolveURL(this.endpoint);

      if(this.emClient) {
         try {
            let url = new URL(connectURL);
            url.searchParams.append("emClient", "true");
            connectURL = url.toString();
         }
         catch(e) {
            let url = new URL(connectURL, window.location.href);
            url.searchParams.append("emClient", "true");
            connectURL = url.pathname + url.search;
         }
      }

      const socket: any = new SockJS(connectURL);
      const client = Stomp.over(socket);
      // TODO find where to change server message size limit
      // If a message above 64kb is sent, the socket connection closes stating message size
      // too large, stomp default frame size is 16kb
      client.maxWebSocketFrameSize = 64 * 1024;
      client.debug = null; // comment this out to trace the messages
      if(!this.heartbeatSource$) {
         this.resetHeartbeatTimer();
      }
      return client;
   }

   private attachOnClose(): void {
      // StompJS replaces the onclose of the websocket in its connect() method. We need to monkey
      // patch it in the connect callback so that we can trap close events caused by a session
      // timeout.
      const onclose = this.client.ws.onclose;
      this.client.ws.onclose = (event) => {
         // queue sends from the moment the socket is lost, the next connect attempt may be
         // several seconds away and a closed socket drops whatever it is given
         this.clientSubject.next(null);

         // the server ended the session on purpose, the handling of these codes below decides
         // where the page goes and checkSessionLost() must not reload over it
         if(event?.code >= 4001 && event?.code <= 4004) {
            this.sessionEnded = true;
         }

         if(!this.customElement) {
            if(event?.code === 4001) {
               // logged out by a different window
               this.logoutService.logout(true, this.emClient);
            }
            else if(event?.code === 4002) {
               // session timeout with security enabled
               this.logoutService.sessionExpired();
            }
            else if(event?.code === 4004) {
               // signed out because a newer login exceeded the per-client session limit
               this.logoutService.sessionExpired("limit");
            }
            else if(event?.code === 4003) {
               // guest session expired, reload so that a new guest session is created
               this.reloadForGuestSession();
            }
         }

         if(onclose) {
            onclose.apply(this.client.ws, event);
         }
      };
   }

   /**
    * Checks, after a failed reconnect attempt, if the HTTP session is gone (e.g. the server was
    * restarted). The websocket requests never create a new one, so an idle page has to be
    * reloaded to get it. SockJS hides the HTTP status, so ask for it separately. Only a 401
    * counts, anything else (no network, server still starting) keeps retrying.
    */
   private checkSessionLost(): void {
      if(!this.canReloadForLostSession()) {
         return;
      }

      const request = new XMLHttpRequest();
      request.open("GET", this.resolveURL(this.endpoint) + "/info");
      request.setRequestHeader("X-Requested-With", "XMLHttpRequest");
      request.onload = () => {
         // a reconnect may have succeeded while this request was pending
         // or the user may have started to log out
         if(request.status === 401 && this.reconnectCnt > 0 && this.canReloadForLostSession()) {
            this.reloadForGuestSession();
         }
      };
      request.send();
   }

   private canReloadForLostSession(): boolean {
      // never reload the page that hosts an embedded web component, or over a logout or session
      // expired navigation
      return !this.customElement && !window.inetsoftConnected && this.referenceCount > 0 &&
         !this.sessionEnded && !this.logoutService.leaving;
   }

   private reloadForGuestSession(): void {
      // reload at most once per page load, and not again if the previous page load was itself
      // a recent guest reload, to prevent a reload loop. Otherwise fall back to reconnecting.
      if(guestReloading) {
         return;
      }

      const now = Date.now();
      let last = 0;

      try {
         last = Number(window.sessionStorage?.getItem(GUEST_RELOAD_KEY)) || 0;
      }
      catch(e) {
         // ignore, storage may not be available
      }

      if(now - last > GUEST_RELOAD_INTERVAL) {
         // only record actual reloads, or repeated calls would keep the interval from elapsing
         try {
            window.sessionStorage?.setItem(GUEST_RELOAD_KEY, `${now}`);
         }
         catch(e) {
            // ignore
         }

         guestReloading = true;
         window.location.reload();
      }
   }

   /**
    * @param delayed false for the attempt made as soon as the connection is lost. A 401 at that
    *                moment may only mean that the session is being replaced.
    */
   private reconnect(delayed: boolean): void {
      this.reconnectCnt++;
      this.clientSubject.next(null);
      this.client = this.createStompClient();
      this.client.connect({},
         () => {
            this.reconnectCnt = 0;
            this.attachOnClose();
            this.clientSubject.next(this.client);
            this.onReconnectError(null);
         },
         (error: any) => {
            if(this.reconnectCnt > 0) {
               this.onReconnectError(error);

               if(delayed) {
                  this.checkSessionLost();
               }
            }

            if(this.reconnectCnt > 30) {
               if(this.reloadOnFailure) {
                  console.error("Failed to reconnect to server, reloading: ", error);
                  window.location.reload(true);
               }

               console.error("Failed to reconnect to server: ", error);
               this.connected = false;
               this.pendingConnections = [];
               this.destroyHeartbeat();
               this.onDisconnect(this.endpoint);
               this.clientSubject.complete();
            }
            else {
               setTimeout(() => this.reconnect(true), 10000);
            }
         });
   }

   connect(): Observable<StompClientConnection> {
      this.referenceCount = this.referenceCount + 1;

      if(this.connected) {
         return observableOf(this.createConnection());
      }
      else {
         const subject: AsyncSubject<StompClientConnection> =
            new AsyncSubject<StompClientConnection>();
         this.pendingConnections.push(subject);
         return subject.asObservable();
      }
   }

   private onConnectionDisconnect(): void {
      this.referenceCount = this.referenceCount - 1;

      if(this.referenceCount == 0) {
         this.connected = false;
         this.client.disconnect(() => {});
         this.client = null;
         this.clientSubject.next(null);
         this.clientSubject.complete();
         this.destroyHeartbeat();
         this.onDisconnect(this.endpoint);
      }
   }

   private createConnection(): StompClientConnection {
      return new StompClientConnection(
         this.clientChannel, this.heartbeat, () => this.onConnectionDisconnect(),
         this.ssoHeartbeatService, this.emClient);
   }

   resolveURL(url: string): string {
      return this.baseHref + "/" + url;
   }
}
