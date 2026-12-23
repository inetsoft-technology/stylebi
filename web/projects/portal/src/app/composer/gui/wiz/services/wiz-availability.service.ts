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
import { Injectable } from "@angular/core";
import { BehaviorSubject, Observable } from "rxjs";

/**
 * Whether the server has the wiz service (wiz migration D34). The wiz web client lives in
 * community, but only a server with the wiz service may see its requests: the pairing feature
 * request, `?wizComposer=true`, the pairing rebind after a reconnect, the Connect to Claude
 * controls and the column tree a pairing-aware dynamic value scopes to its assembly.
 *
 * Such a server adds the extension property {@link WizAvailabilityService.PROPERTY} (always
 * `true`) to the principal command the Composer resolves before it starts and to the viewsheet
 * info every viewer gets when a viewsheet opens. A community server never sends it, so on a
 * community server this stays `false` and the page looks and talks like it did without the wiz
 * client. Once seen, it stays on for the page: the server does not lose the service.
 *
 * Has no dependencies, so any component can inject it without a test having to provide more.
 */
@Injectable({
   providedIn: "root"
})
export class WizAvailabilityService {
   /** The extension property a server with the wiz service sets. */
   static readonly PROPERTY = "wizAvailable";
   private readonly availableSubject = new BehaviorSubject<boolean>(false);

   /** Whether `wiz.agent.pairing.enabled` is on, as answered to {@link WizService}. */
   pairingEnabled = false;

   /** Whether the server said it has the wiz service. */
   get available(): boolean {
      return this.availableSubject.value;
   }

   /** Whether to offer Connect to Claude: false until the server has said pairing is on. */
   get pairingOffered(): boolean {
      return this.available && this.pairingEnabled;
   }

   /** {@link available}, now and on every change (it only ever changes to true, once). */
   get available$(): Observable<boolean> {
      return this.availableSubject.asObservable();
   }

   /**
    * Reads the extension properties of a server command (the principal command, the viewsheet
    * info). Anything but the property set to `true` changes nothing.
    */
   applyServerProperties(properties: object | null | undefined): void {
      if(!this.available && (properties as any)?.[WizAvailabilityService.PROPERTY] === true) {
         this.availableSubject.next(true);
      }
   }
}
