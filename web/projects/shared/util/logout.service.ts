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

import { Inject, Injectable, DOCUMENT } from "@angular/core";
import { BehaviorSubject, Observable } from "rxjs";

declare const window: any;

@Injectable({
   providedIn: "root"
})
export class LogoutService {
   private logoutUrl = "../logout";
   private expiredUrl = "../sessionexpired";
   private loggingOut = false;
   private fromEm = false;
   private leavingPage = false;
   private inGracePeriod$ = new BehaviorSubject(false);

   constructor(@Inject(DOCUMENT) private document: HTMLDocument) {}

   get inGracePeriod(): Observable<boolean> {
      return this.inGracePeriod$.asObservable();
   }

   /**
    * Whether this page has started to navigate to the logout or session expired page.
    */
   get leaving(): boolean {
      return this.leavingPage;
   }

   setInGracePeriod(value: boolean): void {
      this.inGracePeriod$.next(value);
   }

   setLogoutUrl(url: string): void {
      this.logoutUrl = url;
   }

   setFromEm(em: boolean) {
      this.fromEm = em;
   }

   logout(indirect: boolean = false, em: boolean = false): void {
      this.setSessionExpired(false);

      if(indirect) {
         if(!this.loggingOut) {
            this.leavingPage = true;
            document.location.replace(this.expiredUrl + (!!em ? "?fromEm=true" : ""));
         }

         this.loggingOut = false;
      }
      else {
         // if explicitly logging out, a session timeout will be triggered immediately.
         // needs to ignore the next session expiration.
         this.loggingOut = true;
         this.leavingPage = true;
         document.location.replace(this.logoutUrl);
      }
   }

   /**
    * Goes to the session expired page.
    *
    * @param reason a fixed code for why the server ended the session, so the login page can say
    *               more than the generic inactivity message. Only "limit" is known; anything else
    *               is ignored and the generic message is shown.
    */
   sessionExpired(reason?: "limit"): void {
      try {
         if(reason === "limit") {
            window.sessionStorage?.setItem("inetsoftSessionEndReason", reason);
         }
         else {
            window.sessionStorage?.removeItem("inetsoftSessionEndReason");
         }
      }
      catch(e) {
         // storage may be unavailable, the generic message is shown
      }

      this.setSessionExpired(true);
      this.leavingPage = true;
      document.location.replace(this.expiredUrl + "?fromEm=" + this.fromEm);
   }

   private setSessionExpired(value: boolean): void {
      window.sessionStorage?.setItem("inetsoftSessionExpired", `${value}`);
   }
}
