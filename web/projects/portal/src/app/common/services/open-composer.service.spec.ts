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
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
   COMPOSER_CHANNEL, COMPOSER_PING, COMPOSER_PONG, OpenComposerService
} from "./open-composer.service";

describe("OpenComposerService", () => {
   let service: OpenComposerService;
   let http: HttpTestingController;
   let composerTab: BroadcastChannel | null = null;

   beforeEach(() => {
      vi.useFakeTimers();
      TestBed.configureTestingModule({
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      service = TestBed.inject(OpenComposerService);
      http = TestBed.inject(HttpTestingController);
   });

   afterEach(() => {
      composerTab?.close();
      composerTab = null;
      vi.useRealTimers();
   });

   it("reports not open without pinging when the server has no composer", () => {
      let result: boolean | undefined;
      service.composerOpen.subscribe(v => result = v);
      http.expectOne("../api/portal/is-composer-open").flush(false);
      expect(result).toBe(false);
      http.expectNone("../api/portal/clear-composer-open");
   });

   it("clears a stale registration when no composer tab answers", () => {
      let result: boolean | undefined;
      service.composerOpen.subscribe(v => result = v);
      http.expectOne("../api/portal/is-composer-open").flush(true);
      expect(result).toBeUndefined();

      vi.advanceTimersByTime(600);
      http.expectOne("../api/portal/clear-composer-open").flush(null);
      expect(result).toBe(false);
   });

   it("keeps the registration when the clear request fails", () => {
      let result: boolean | undefined;
      service.composerOpen.subscribe(v => result = v);
      http.expectOne("../api/portal/is-composer-open").flush(true);
      vi.advanceTimersByTime(600);
      http.expectOne("../api/portal/clear-composer-open")
         .flush("", { status: 500, statusText: "error" });
      expect(result).toBe(true);
   });

   it("reports open without clearing when a composer tab answers the ping", async () => {
      vi.useRealTimers();
      composerTab = new BroadcastChannel(COMPOSER_CHANNEL);
      composerTab.onmessage = (evt) => {
         if(evt.data === COMPOSER_PING) {
            composerTab!.postMessage(COMPOSER_PONG);
         }
      };

      const result = new Promise<boolean>(resolve => service.composerOpen.subscribe(resolve));
      http.expectOne("../api/portal/is-composer-open").flush(true);
      expect(await result).toBe(true);
      http.expectNone("../api/portal/clear-composer-open");
   });
});
