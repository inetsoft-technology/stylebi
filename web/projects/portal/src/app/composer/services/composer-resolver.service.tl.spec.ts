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
 * composerResolver (wiz migration D34): the principal command the Composer resolves before it
 * starts tells WizAvailabilityService whether the server has the wiz service.
 *
 * HTTP: MSW serves ../api/viewsheet/get-principal; requests are recorded on the wire.
 */
import { provideHttpClient } from "@angular/common/http";
import { TestBed } from "@angular/core/testing";
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { http, HttpResponse } from "msw";
import { firstValueFrom, Observable } from "rxjs";
import { server } from "@test-mocks/server";
import { SetPrincipalCommand } from "../../vsobjects/command/set-principal-command";
import { WizAvailabilityService } from "../gui/wiz/services/wiz-availability.service";
import { composerResolver } from "./composer-resolver.service";

const PRINCIPAL = {
   principal: "admin", securityEnabled: false, viewsheetPermission: true,
   worksheetPermission: true, scriptPermission: true, tableStylePermission: true,
   aiAssistantPermission: false, autoSaveFiles: []
};

let requests: string[];
const record = ({ request }: { request: Request }) => {
   requests.push(new URL(request.url).pathname);
};

function resolve(): Promise<SetPrincipalCommand> {
   const result = TestBed.runInInjectionContext(() => composerResolver(
      {} as ActivatedRouteSnapshot, {} as RouterStateSnapshot));
   return firstValueFrom(result as Observable<SetPrincipalCommand>);
}

beforeEach(() => {
   requests = [];
   server.events.on("request:start", record);
   TestBed.configureTestingModule({
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: { open: vi.fn() } },
         { provide: Router, useValue: { navigate: vi.fn() } },
      ]
   });
});

afterEach(() => {
   server.events.removeListener("request:start", record);
   TestBed.resetTestingModule();
});

describe("composerResolver — wiz service availability [D34]", () => {
   it("leaves it off for a community principal, and asks the wiz service nothing", async () => {
      server.use(http.get("*/api/viewsheet/get-principal", () => HttpResponse.json(PRINCIPAL)));

      const command = await resolve();

      expect(command.principal).toBe("admin");
      expect(TestBed.inject(WizAvailabilityService).available).toBe(false);
      expect(requests).toEqual(["/api/viewsheet/get-principal"]);
   });

   it("turns it on when the principal says the server has the wiz service", async () => {
      server.use(http.get("*/api/viewsheet/get-principal",
         () => HttpResponse.json({ ...PRINCIPAL, wizAvailable: true })));

      const command = await resolve();

      expect(command.principal).toBe("admin");
      expect(TestBed.inject(WizAvailabilityService).available).toBe(true);
   });
});
