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

/**
 * WizService and WizAvailabilityService (wiz migration D34): the pairing feature request goes out
 * only after the server said it has the wiz service, once, and never on a community server. Its
 * answer is what offers Connect to Claude (bug #85240).
 *
 * HTTP: MSW. Every request that reaches the network is recorded, so "no request" is asserted on
 * the wire, not on a spy.
 */
import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { waitFor } from "@testing-library/angular";
import { http, HttpResponse } from "msw";
import { server } from "@test-mocks/server";
import { WizAvailabilityService } from "./wiz-availability.service";
import { WizService } from "./wiz.service";

const FEATURE = "*/api/wiz/pairing/feature";

let requests: string[];
const record = ({ request }: { request: Request }) => {
   requests.push(new URL(request.url).pathname);
};

/** Lets an HTTP request that was going to be sent reach MSW. */
async function settle(): Promise<void> {
   for(let i = 0; i < 5; i++) {
      await new Promise(resolve => setTimeout(resolve, 0));
   }
}

function wizRequests(): string[] {
   return requests.filter(path => path.includes("/api/wiz/"));
}

beforeEach(() => {
   requests = [];
   server.events.on("request:start", record);
   TestBed.configureTestingModule({ providers: [provideHttpClient()] });
});

afterEach(() => {
   server.events.removeListener("request:start", record);
   TestBed.resetTestingModule();
});

describe("WizAvailabilityService", () => {
   it("is off until the server sends the property set to true", () => {
      const availability = TestBed.inject(WizAvailabilityService);

      expect(availability.available).toBe(false);

      for(const properties of [null, undefined, {}, { wizAvailable: false },
         { wizAvailable: "true" }, { wizAvailable: 1 }, { other: true }])
      {
         availability.applyServerProperties(properties);
         expect(availability.available).toBe(false);
      }

      availability.applyServerProperties({ principal: "admin", wizAvailable: true });
      expect(availability.available).toBe(true);
   });

   it("stays on for the page once seen", () => {
      const availability = TestBed.inject(WizAvailabilityService);
      const seen: boolean[] = [];
      availability.available$.subscribe(value => seen.push(value));

      availability.applyServerProperties({ wizAvailable: true });
      availability.applyServerProperties({});
      availability.applyServerProperties({ wizAvailable: true });

      expect(availability.available).toBe(true);
      expect(seen).toEqual([false, true]);
   });
});

describe("WizService — pairing feature request [community: no wiz service]", () => {
   it("sends no /api/wiz request when the server never says it has the wiz service", async () => {
      const service = TestBed.inject(WizService);
      const availability = TestBed.inject(WizAvailabilityService);
      // a community principal command and viewsheet info: no extension property
      availability.applyServerProperties({ principal: "admin", securityEnabled: false });
      availability.applyServerProperties({ info: {}, assemblyInfo: {} });
      await settle();

      expect(wizRequests()).toEqual([]);
      expect(service.sheetAgentPairingEnabled).toBe(false);
   });
});

describe("WizService — pairing feature request [server with the wiz service]", () => {
   it("asks once on creation when the Composer already learned it from the principal", async () => {
      server.use(http.get(FEATURE, () => HttpResponse.json({ enabled: true })));
      TestBed.inject(WizAvailabilityService).applyServerProperties({ wizAvailable: true });

      const service = TestBed.inject(WizService);

      await waitFor(() => expect(service.sheetAgentPairingEnabled).toBe(true));
      expect(TestBed.inject(WizAvailabilityService).pairingOffered).toBe(true);
      expect(wizRequests()).toEqual(["/api/wiz/pairing/feature"]);
   });

   it("asks when a viewer learns it later from the viewsheet info, and only once", async () => {
      server.use(http.get(FEATURE, () => HttpResponse.json({ enabled: true })));
      const service = TestBed.inject(WizService);
      const availability = TestBed.inject(WizAvailabilityService);
      await settle();
      expect(wizRequests()).toEqual([]);

      availability.applyServerProperties({ info: {}, wizAvailable: true, chatSessionId: null });
      availability.applyServerProperties({ info: {}, wizAvailable: true, chatSessionId: null });

      await waitFor(() => expect(service.sheetAgentPairingEnabled).toBe(true));
      await settle();
      expect(wizRequests()).toEqual(["/api/wiz/pairing/feature"]);
   });

   it("keeps the feature off when the server says it is disabled", async () => {
      server.use(http.get(FEATURE, () => HttpResponse.json({ enabled: false })));
      TestBed.inject(WizAvailabilityService).applyServerProperties({ wizAvailable: true });

      const service = TestBed.inject(WizService);

      await waitFor(() => expect(wizRequests()).toEqual(["/api/wiz/pairing/feature"]));
      await settle();
      expect(service.sheetAgentPairingEnabled).toBe(false);
      expect(TestBed.inject(WizAvailabilityService).pairingOffered).toBe(false);
   });

   it("treats a failed request as off", async () => {
      server.use(http.get(FEATURE, () => new HttpResponse(null, { status: 500 })));
      TestBed.inject(WizAvailabilityService).applyServerProperties({ wizAvailable: true });

      const service = TestBed.inject(WizService);

      await waitFor(() => expect(wizRequests()).toEqual(["/api/wiz/pairing/feature"]));
      await settle();
      expect(service.sheetAgentPairingEnabled).toBe(false);
      expect(TestBed.inject(WizAvailabilityService).pairingOffered).toBe(false);
   });
});
