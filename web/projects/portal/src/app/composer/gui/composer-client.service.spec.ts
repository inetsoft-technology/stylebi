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
import { NgZone } from "@angular/core";
import { of, Subject } from "rxjs";
import { ComposerClientService } from "./composer-client.service";
import { WizAvailabilityService } from "./wiz/services/wiz-availability.service";

/**
 * Bug #80379: /user/composer-client carries two kinds of command. A Follow Focus hint must reach
 * only the focus handler, and an open-asset command only the open handler.
 */
describe("ComposerClientService", () => {
   let service: ComposerClientService;
   let deliver: (body: any) => void;
   let connection: { subscribe: ReturnType<typeof vi.fn>; send: ReturnType<typeof vi.fn>;
                     disconnect: ReturnType<typeof vi.fn> };
   let reconnectError: Subject<string>;
   let wizAvailability: WizAvailabilityService;

   beforeEach(() => {
      deliver = null;
      connection = {
         subscribe: vi.fn((dest: string, cb: (m: any) => void) => {
            if(dest === "/user/composer-client") {
               deliver = (body: any) => cb({ frame: { body: JSON.stringify(body) } });
            }
         }),
         send: vi.fn(),
         disconnect: vi.fn(),
      };
      reconnectError = new Subject<string>();
      const client: any = {
         connect: vi.fn(() => of(connection)),
         whenDisconnected: vi.fn(() => new Subject<void>().asObservable()),
         reconnectError: vi.fn(() => reconnectError.asObservable()),
      };
      const zone = { run: (fn: () => any) => fn() } as unknown as NgZone;
      wizAvailability = new WizAvailabilityService();
      // the principal of a server with the wiz service (wiz migration D34)
      wizAvailability.applyServerProperties({ wizAvailable: true });
      service = new ComposerClientService(client, zone, wizAvailability);
      service.connect();
   });

   it("routes a focusSheet command to focusSheet only", () => {
      const focus = vi.fn();
      const open = vi.fn();
      service.focusSheet.subscribe(focus);
      service.editAsset.subscribe(open);

      deliver({ type: "focusSheet", runtimeId: "W-2" });

      expect(focus).toHaveBeenCalledWith({ type: "focusSheet", runtimeId: "W-2" });
      expect(open).not.toHaveBeenCalled();
   });

   it("routes an open-asset command (no type) to editAsset only", () => {
      const focus = vi.fn();
      const open = vi.fn();
      service.focusSheet.subscribe(focus);
      service.editAsset.subscribe(open);

      deliver({ assetId: "a", viewsheet: false, runtimeId: "W-3" });

      expect(open).toHaveBeenCalledWith({ assetId: "a", viewsheet: false, runtimeId: "W-3" });
      expect(focus).not.toHaveBeenCalled();
   });

   it("completes focusSheet on disconnect", () => {
      const done = vi.fn();
      service.focusSheet.subscribe({ complete: done });

      service.disconnect();

      expect(done).toHaveBeenCalled();
   });
   describe("Composer pairing (Bug #82242)", () => {
      it("routes a composerAgentActive command to agentState only", () => {
         const open = vi.fn();
         const states: any[] = [];
         service.editAsset.subscribe(open);
         service.agentState.subscribe(s => states.push(s));

         deliver({ type: "composerAgentActive", active: true, ownerLabel: "alice" });

         expect(states[states.length - 1]).toEqual({ active: true, ownerLabel: "alice" });
         expect(service.agentStateValue.active).toBe(true);
         expect(open).not.toHaveBeenCalled();

         deliver({ type: "composerAgentActive", active: false });
         expect(service.agentStateValue).toEqual({ active: false, ownerLabel: null });
      });

      it("exposes the page connection for minting", () => {
         const seen = vi.fn();
         service.whenConnected().subscribe(seen);
         expect(seen).toHaveBeenCalledWith(connection);
      });

      it("re-points its Composer pairing once after a reconnect, by its own tab id", () => {
         reconnectError.next("lost");
         expect(connection.send).not.toHaveBeenCalled();

         reconnectError.next(null);

         expect(connection.send).toHaveBeenCalledTimes(1);
         expect(connection.send).toHaveBeenCalledWith(
            "/events/wiz/pairing/rebind", {},
            JSON.stringify({ runtimeId: "composer", tabId: service.tabId }));
      });

      // wiz migration D34: a community server has no pairing to rebind
      it("sends no rebind after a reconnect to a server without the wiz service", () => {
         const zone = { run: (fn: () => any) => fn() } as unknown as NgZone;
         const errors = new Subject<string>();
         const other = new ComposerClientService({
            connect: vi.fn(() => of(connection)),
            whenDisconnected: vi.fn(() => new Subject<void>().asObservable()),
            reconnectError: vi.fn(() => errors.asObservable()),
         } as any, zone, new WizAvailabilityService());
         other.connect();
         connection.send.mockClear();

         errors.next(null);

         expect(connection.send).not.toHaveBeenCalled();
      });

      it("has a tab id unique to the page", () => {
         const zone = { run: (fn: () => any) => fn() } as unknown as NgZone;
         const other = new ComposerClientService({} as any, zone);
         expect(service.tabId).toMatch(/^[0-9a-f]{32}$/);
         expect(other.tabId).not.toBe(service.tabId);
      });
   });
});

describe("ComposerClientService focus", () => {
   function create() {
      const connection = { subscribe: vi.fn(), send: vi.fn(), disconnect: vi.fn() };
      const client: any = {
         connect: vi.fn().mockReturnValue(of(connection)),
         whenDisconnected: vi.fn(() => new Subject<void>().asObservable()),
         reconnectError: vi.fn(() => new Subject<string>().asObservable()),
      };
      const zone = { run: (f: () => any) => f() } as unknown as NgZone;
      return { connection, service: new ComposerClientService(client, zone) };
   }

   it("should tell the server when focused while connected", () => {
      const { connection, service } = create();
      service.connect();

      service.focus();

      expect(connection.send).toHaveBeenCalledWith("/user/composer-client/focus", null, null);
   });

   it("should do nothing when not connected", () => {
      const { connection, service } = create();

      service.focus();

      expect(connection.send).not.toHaveBeenCalled();
   });
});
