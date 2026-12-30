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
import { Subject } from "rxjs";
import { LogoutService } from "../util/logout.service";
import { StompClient } from "./stomp-client";
import { StompClientConnection } from "./stomp-client-connection";

// Bug #77220: the websocket close code decides what the page does when the HTTP session ends.
describe("StompClient close codes", () => {
   let ws: any;
   let logoutService: any;
   let reload: any;
   let originalLocation: Location;

   function createClient(customElement: boolean = false): StompClient {
      return new StompClient("../vs-events", vi.fn(), vi.fn(), {} as any, logoutService,
                             false, "", customElement, new Subject<void>());
   }

   function close(code: number): void {
      ws.onclose({ code });
   }

   beforeEach(() => {
      ws = { onclose: vi.fn() };
      const stompClient: any = {
         ws,
         connect: vi.fn((headers: any, onConnect: () => void) => onConnect())
      };
      (globalThis as any).Stomp = { over: vi.fn(() => stompClient) };
      logoutService = { logout: vi.fn(), sessionExpired: vi.fn() };
      reload = vi.fn();
      originalLocation = window.location;
      Object.defineProperty(window, "location", {
         configurable: true,
         value: { ...originalLocation, href: originalLocation.href, reload }
      });
      window.sessionStorage.clear();
   });

   afterEach(() => {
      Object.defineProperty(window, "location", { configurable: true, value: originalLocation });
      delete (globalThis as any).Stomp;
      window.sessionStorage.clear();
   });

   it("redirects to the logout page on 4001", () => {
      createClient();
      close(4001);
      expect(logoutService.logout).toHaveBeenCalledWith(true, false);
      expect(reload).not.toHaveBeenCalled();
   });

   it("redirects to the session expired page on 4002", () => {
      createClient();
      close(4002);
      expect(logoutService.sessionExpired).toHaveBeenCalled();
      expect(reload).not.toHaveBeenCalled();
   });

   it("redirects to the session expired page with the limit reason on 4004", () => {
      createClient();
      close(4004);
      expect(logoutService.sessionExpired).toHaveBeenCalledWith("limit");
      expect(logoutService.logout).not.toHaveBeenCalled();
      expect(reload).not.toHaveBeenCalled();
   });

   it("reloads the page on 4003 so a new guest session is created", async () => {
      vi.resetModules();
      const { StompClient: FreshStompClient } = await import("./stomp-client");
      new FreshStompClient("../vs-events", vi.fn(), vi.fn(), {} as any, logoutService,
                           false, "", false, new Subject<void>());
      close(4003);
      close(4003);
      expect(reload).toHaveBeenCalledTimes(1);
      expect(logoutService.logout).not.toHaveBeenCalled();
      expect(logoutService.sessionExpired).not.toHaveBeenCalled();
   });

   it("does not reload on 4003 again right after a guest reload", async () => {
      vi.resetModules();
      window.sessionStorage.setItem("inetsoftGuestSessionReload", `${Date.now()}`);
      const { StompClient: FreshStompClient } = await import("./stomp-client");
      new FreshStompClient("../vs-events", vi.fn(), vi.fn(), {} as any, logoutService,
                           false, "", false, new Subject<void>());
      close(4003);
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not reload an embedding host page on 4003", () => {
      createClient(true);
      close(4003);
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not reload on a normal close", () => {
      createClient();
      close(1000);
      expect(reload).not.toHaveBeenCalled();
      expect(logoutService.logout).not.toHaveBeenCalled();
      expect(logoutService.sessionExpired).not.toHaveBeenCalled();
   });
});

// Bug #85709: what happens to the client while the server is away.
describe("StompClient reconnect", () => {
   let stomps: any[];
   let requests: any[];
   let reload: any;
   let originalLocation: Location;
   let FreshStompClient: typeof StompClient;

   class FakeRequest {
      status = 0;
      url: string;
      headers: Record<string, string> = {};
      onload: () => void;

      open(method: string, url: string): void {
         this.url = url;
      }

      setRequestHeader(name: string, value: string): void {
         this.headers[name] = value;
      }

      send(): void {
         requests.push(this);
      }

      respond(status: number): void {
         this.status = status;
         this.onload();
      }
   }

   function createFakeStomp(): any {
      const fake: any = {
         ws: { onclose: null, transport: "websocket" },
         send: vi.fn(),
         subscribe: vi.fn(() => ({ unsubscribe: vi.fn() })),
         disconnect: vi.fn(),
         connect: vi.fn((headers: any, onConnect: () => void, onError: (e: any) => void) => {
            fake.succeed = () => {
               // like StompJS, install the socket close handler when connecting
               fake.ws.onclose = () => onError("lost");
               onConnect();
            };
            fake.fail = () => onError("failed");
         })
      };
      stomps.push(fake);
      return fake;
   }

   function latest(): any {
      return stomps[stomps.length - 1];
   }

   function connect(customElement: boolean = false, logoutService: any = {}) {
      const client = new FreshStompClient(
         "../vs-events", vi.fn(), vi.fn(), { heartbeat: vi.fn() } as any, logoutService, false,
         "/sree", customElement, new Subject<void>());
      let connection: StompClientConnection;
      client.connect().subscribe((c) => connection = c);
      latest().succeed();
      return { client, connection };
   }

   function drop(code: number = 1006): void {
      latest().ws.onclose({ code });
   }

   // fail the pending attempt and the delayed one after it, answering 401 to any session check
   function failTwice(): void {
      for(let i = 0; i < 2; i++) {
         latest().fail();
         requests.splice(0).forEach((request) => request.respond(401));
         vi.advanceTimersByTime(10000);
      }
   }

   function createLogoutService(): LogoutService {
      return new LogoutService({ location: { replace: vi.fn() } } as any);
   }

   // open a sheet the way ViewsheetClientService does
   function open(client: StompClient): void {
      let connection: StompClientConnection;
      client.connect().subscribe((c) => connection = c);
      expect(() => connection.transport).not.toThrow();
      connection.subscribe("/user/commands", () => {});
      connection.send("/events/open", null, "{}");
   }

   function expectDelivered(stomp: any): void {
      expect(stomp.subscribe).toHaveBeenCalledWith("/user/commands", expect.any(Function));
      expect(stomp.send).toHaveBeenCalledWith("/events/open", null, "{}");
      expect(stomp.subscribe.mock.invocationCallOrder[0])
         .toBeLessThan(stomp.send.mock.invocationCallOrder[0]);
   }

   beforeEach(async () => {
      stomps = [];
      requests = [];
      vi.useFakeTimers();
      (globalThis as any).Stomp = { over: vi.fn(() => createFakeStomp()) };
      vi.stubGlobal("XMLHttpRequest", FakeRequest);
      reload = vi.fn();
      originalLocation = window.location;
      Object.defineProperty(window, "location", {
         configurable: true,
         value: { ...originalLocation, href: originalLocation.href, reload }
      });
      window.sessionStorage.clear();
      // the reload guard is module state
      vi.resetModules();
      FreshStompClient = (await import("./stomp-client")).StompClient;
   });

   afterEach(() => {
      Object.defineProperty(window, "location", { configurable: true, value: originalLocation });
      delete (globalThis as any).Stomp;
      delete (window as any).inetsoftConnected;
      vi.unstubAllGlobals();
      vi.useRealTimers();
      window.sessionStorage.clear();
   });

   it("delivers a sheet opened during the first reconnect attempt", () => {
      const { client } = connect();
      drop();
      expect(stomps.length).toBe(2);
      open(client);
      expect(stomps[0].send).not.toHaveBeenCalled();
      latest().succeed();
      expectDelivered(latest());
   });

   it("delivers a sheet opened during the wait after a later drop", () => {
      const { client } = connect();
      drop();
      latest().succeed();
      drop();
      expect(stomps.length).toBe(2);
      open(client);
      expect(stomps[1].send).not.toHaveBeenCalled();
      vi.advanceTimersByTime(10000);
      latest().succeed();
      expect(stomps.length).toBe(3);
      expectDelivered(latest());
   });

   it("reloads once when a failed attempt finds the session gone", () => {
      connect();
      drop();
      latest().fail();
      // not after the immediate attempt, the session may only be being replaced
      expect(requests.length).toBe(0);
      vi.advanceTimersByTime(10000);
      latest().fail();
      expect(requests.length).toBe(1);
      expect(requests[0].url).toBe("/sree/../vs-events/info");
      expect(requests[0].headers["X-Requested-With"]).toBe("XMLHttpRequest");
      requests[0].respond(401);
      vi.advanceTimersByTime(10000);
      latest().fail();
      requests[1].respond(401);
      expect(reload).toHaveBeenCalledTimes(1);
   });

   it("keeps retrying without a reload on any other answer", () => {
      connect();
      drop();
      latest().fail();
      vi.advanceTimersByTime(10000);

      for(const status of [200, 502, 503]) {
         latest().fail();
         requests[requests.length - 1].respond(status);
         vi.advanceTimersByTime(10000);
      }

      // a network error never calls onload
      latest().fail();
      vi.advanceTimersByTime(10000);
      expect(stomps.length).toBe(7);
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not check the session when a connection drops", () => {
      connect();
      drop();
      latest().succeed();
      drop();
      expect(requests.length).toBe(0);
   });

   it("ignores a late 401 after the socket has reconnected", () => {
      connect();
      drop();
      latest().fail();
      vi.advanceTimersByTime(10000);
      latest().fail();
      vi.advanceTimersByTime(10000);
      latest().succeed();
      requests[0].respond(401);
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not check the session for an embedded element with a remote server", () => {
      connect(true);
      drop();
      failTwice();
      expect(reload).not.toHaveBeenCalled();
      expect(requests.length).toBe(0);
   });

   it("does not check the session in a web component bundle", () => {
      // set by main-base-element.ts
      (window as any).inetsoftConnected = {};
      connect();
      drop();
      failTwice();
      expect(reload).not.toHaveBeenCalled();
   });

   for(const code of [4001, 4002, 4004]) {
      it(`does not reload after the session was ended with ${code}`, () => {
         connect(false, { logout: vi.fn(), sessionExpired: vi.fn() });
         drop(code);
         failTwice();
         failTwice();
         expect(reload).not.toHaveBeenCalled();
      });
   }

   it("does not add a second reload path to a guest session expiry", () => {
      window.sessionStorage.setItem("inetsoftGuestSessionReload", `${Date.now()}`);
      connect();
      drop(4003);
      vi.advanceTimersByTime(60000);
      failTwice();
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not reload over an explicit logout", () => {
      const logoutService = createLogoutService();
      connect(false, logoutService);
      logoutService.logout();
      drop();
      failTwice();
      expect(reload).not.toHaveBeenCalled();
   });

   it("does not reload over a session expired navigation", () => {
      const logoutService = createLogoutService();
      connect(false, logoutService);
      drop();
      latest().fail();
      vi.advanceTimersByTime(10000);
      latest().fail();
      // the navigation starts while the session check is pending
      logoutService.sessionExpired();
      requests[0].respond(401);
      expect(reload).not.toHaveBeenCalled();
   });

   it("reloads once the interval has passed after a recent reload", () => {
      window.sessionStorage.setItem("inetsoftGuestSessionReload", `${Date.now()}`);
      connect();
      drop();
      failTwice();
      failTwice();
      failTwice();
      expect(reload).not.toHaveBeenCalled();
      failTwice();
      expect(reload).toHaveBeenCalledTimes(1);
   });
});
