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
import { Injectable, NgZone } from "@angular/core";
import { BehaviorSubject, Observable, ReplaySubject, Subject } from "rxjs";
import { StompClientService } from "../../common/viewsheet-client";
import { StompClientConnection } from "../../../../../shared/stomp/stomp-client-connection";
import { ComposerAgentActiveCommand } from "../command/composer-agent-active-command";
import { FocusSheetCommand } from "../command/focus-sheet-command";
import { WizAvailabilityService } from "./wiz/services/wiz-availability.service";

/** Whether an agent is connected to this Composer tab (Bug #82242), and as whom. */
export interface ComposerAgentState {
   active: boolean;
   ownerLabel?: string | null;
}

@Injectable()
export class ComposerClientService {
   private connection: StompClientConnection;
   private connecting: boolean = false;
   private editComposerAssetSubject: Subject<any> = new Subject<any>();
   private focusSheetSubject: Subject<FocusSheetCommand> = new Subject<FocusSheetCommand>();
   private agentStateSubject = new BehaviorSubject<ComposerAgentState>({ active: false });
   private connected = new ReplaySubject<StompClientConnection>(1);
   private connectionErrorSubject = new ReplaySubject<string>(1);

   /**
    * This page's own id (Bug #82242), sent with a Composer pairing mint and with the rebind after
    * a reconnect, so the server can re-point the page's Composer pairing at its new socket. New on
    * every page load, so a reload never inherits the old page's pairing.
    */
   readonly tabId: string = ComposerClientService.newTabId();

   /**
    * Creates a new instance of <tt>ComposerClientService</tt>.
    */
   constructor(private client: StompClientService, private zone: NgZone,
               private wizAvailability?: WizAvailabilityService)
   {
   }

   /**
    * Connects to the server.
    */
   public connect(): void {
      if(!this.connecting && !this.connection) {
         this.client.whenDisconnected().subscribe(() => {
            this.connectionErrorSubject.next("Client disconnected!");
         });
         this.client.reconnectError().subscribe((error) => {
            this.connectionErrorSubject.next(error);

            // a null error is a successful reconnect: the page now holds a new socket session
            if(error == null) {
               this.rebindComposerPairing();
            }
         });
         this.client.connect("../vs-events").subscribe(
            (connection) => {
               this.connecting = false;
               this.connection = connection;
               this.subscribe();
               this.connectionErrorSubject.next(null);
               this.connected.next(connection);
            },
            (error: any) => {
               this.connecting = false;
               this.connectionErrorSubject.next("Client disconnected!");
               console.error("Failed to connect to server: ", error);
               this.editComposerAssetSubject.error(error);
            }
         );
      }
   }

   /**
    * Subscribes the to the composer-client topic.
    */
   private subscribe(): void {
      this.connection.subscribe("/user/composer-client", (message) => {
         this.zone.run(() => {
            let event: any = !!message.frame.body ? JSON.parse(message.frame.body) : null;

            // the topic carries two kinds of command; a Follow Focus hint is not an open-asset
            // command and must not reach that handler
            if(event?.type === "focusSheet") {
               this.focusSheetSubject.next(event);
            }
            else if(event?.type === "composerAgentActive") {
               const command = event as ComposerAgentActiveCommand;
               this.agentStateSubject.next(
                  { active: !!command.active, ownerLabel: command.ownerLabel ?? null });
            }
            else {
               this.editComposerAssetSubject.next(event);
            }
         });
      });
   }

   /**
    * Tells the server that this composer window was focused, so edit commands are routed
    * here rather than to another composer window of the same user.
    */
   public focus(): void {
      if(this.connection) {
         this.connection.send("/user/composer-client/focus", null, null);
      }
   }

   /**
    * The page's connection, once it is up: what a Composer pairing is minted on (Bug #82242). Every
    * sheet of this page shares it, so it outlives any sheet.
    */
   public whenConnected(): Observable<StompClientConnection> {
      return this.connected.asObservable();
   }

   /** Like ViewsheetClientService.connectionError: non-null while the socket is down. */
   public connectionError(): Observable<string> {
      return this.connectionErrorSubject.asObservable();
   }

   /** Whether an agent is connected to this Composer tab, as the server last said. */
   public get agentState(): Observable<ComposerAgentState> {
      return this.agentStateSubject.asObservable();
   }

   /** The last {@link agentState}. */
   public get agentStateValue(): ComposerAgentState {
      return this.agentStateSubject.value;
   }

   /**
    * After a reconnect the page has a new socket session id; tells the server so a Composer
    * pairing of this page follows it (Bug #82242). Nothing happens unless one exists. Sent only to
    * a server with the wiz service (wiz migration D34).
    */
   private rebindComposerPairing(): void {
      if(this.connection && this.wizAvailability?.available) {
         this.connection.send("/events/wiz/pairing/rebind", {},
                              JSON.stringify({ runtimeId: "composer", tabId: this.tabId }));
      }
   }

   /**
    * The Composer's Disconnect button: asks the server to end every agent connection to this page
    * (Bug #83790). Fire-and-forget; the server answers with a {@code composerAgentActive}
    * command, which is what flips the connected state shown in the toolbar.
    */
   disconnectAgent(): void {
      if(this.connection) {
         this.connection.send("/events/wiz/pairing/composer-disconnect", {},
                              JSON.stringify({ tabId: this.tabId }));
      }
   }

   private static newTabId(): string {
      const bytes = new Uint8Array(16);
      globalThis.crypto?.getRandomValues?.(bytes);

      if(bytes.every(b => b === 0)) {
         for(let i = 0; i < bytes.length; i++) {
            bytes[i] = Math.floor(Math.random() * 256);
         }
      }

      return Array.from(bytes, b => b.toString(16).padStart(2, "0")).join("");
   }

   private unsubscribe(): void {
      this.connection.send("/user/composer-client/leave", null, null);
   }

   /**
    * Disconnects from the server.
    */
   public disconnect(): void {
      if(this.editComposerAssetSubject) {
         this.editComposerAssetSubject.complete();
         this.editComposerAssetSubject = null;
      }

      if(this.focusSheetSubject) {
         this.focusSheetSubject.complete();
         this.focusSheetSubject = null;
      }

      if(this.connection) {
         this.unsubscribe();
         this.connection.disconnect();
         this.connection = null;
      }
   }

   /**
    * The observable from which the edit composer asset events are received.
    */
   public get editAsset(): Observable<any> {
      return this.editComposerAssetSubject.asObservable();
   }

   /**
    * The observable from which the Follow Focus hints ("an agent edited this sheet") are received.
    */
   public get focusSheet(): Observable<FocusSheetCommand> {
      return this.focusSheetSubject.asObservable();
   }
}
