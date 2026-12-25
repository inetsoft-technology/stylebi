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
import { NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed, waitForAsync } from "@angular/core/testing";
import { NEVER, of, ReplaySubject, Subject } from "rxjs";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { ConnectToClaudeComponent } from "./connect-to-claude.component";
import { FollowFocusService } from "./services/follow-focus.service";

describe("ConnectToClaudeComponent", () => {
   let fixture: ComponentFixture<ConnectToClaudeComponent>;
   let component: ConnectToClaudeComponent;
   let mockSocketConnection: any;
   let mockStompConnection: { subscribe: ReturnType<typeof vi.fn>; send: ReturnType<typeof vi.fn> };
   let mockConnectionErrorSubject: Subject<string>;

   beforeEach(waitForAsync(() => {
      mockStompConnection = {
         subscribe: vi.fn(),
         send: vi.fn()
      };

      mockConnectionErrorSubject = new Subject<string>();

      mockSocketConnection = {
         whenConnected: vi.fn(() => of(mockStompConnection)),
         connectionError: vi.fn(() => mockConnectionErrorSubject.asObservable())
      };

      // Default: subscribe returns a Subscription-like object
      mockStompConnection.subscribe.mockReturnValue({ unsubscribe: vi.fn() });

      TestBed.configureTestingModule({
         imports: [ConnectToClaudeComponent],
         providers: [
            { provide: ViewsheetClientService, useValue: mockSocketConnection }
         ],
         schemas: [NO_ERRORS_SCHEMA]
      });

      TestBed.compileComponents();

      fixture = TestBed.createComponent(ConnectToClaudeComponent);
      component = fixture.componentInstance;
      component.runtimeId = "rt-1";
      component.sheetType = "WORKSHEET";
      component.socketConnection = mockSocketConnection;
      fixture.detectChanges();
   }));

   it("Connect to Claude button calls requestCode", () => {
      const button: HTMLButtonElement = fixture.nativeElement.querySelector("button");
      expect(button).toBeTruthy();
      expect(button.disabled).toBeFalsy();

      button.click();
      fixture.detectChanges();

      expect(component.loading).toBe(true);
      expect(button.disabled).toBeTruthy();
      expect(mockSocketConnection.whenConnected).toHaveBeenCalled();
   });

   it("requestCode subscribes to /user/commands/wiz/pairing/mint and sends mint request", () => {
      component.requestCode();

      expect(mockStompConnection.subscribe).toHaveBeenCalledWith(
         "/user/commands/wiz/pairing/mint",
         expect.any(Function)
      );
      expect(mockStompConnection.send).toHaveBeenCalledWith(
         "/events/wiz/pairing/mint",
         {},
         JSON.stringify({ runtimeId: "rt-1", sheetType: "WORKSHEET" })
      );
   });

   it("displays code when response arrives", () => {
      let capturedHandler: ((msg: any) => void) | null = null;
      const subSpy = { unsubscribe: vi.fn() };
      mockStompConnection.subscribe.mockImplementation((_dest: string, handler: (msg: any) => void) => {
         capturedHandler = handler;
         return subSpy;
      });

      component.requestCode();
      expect(capturedHandler).not.toBeNull();

      capturedHandler!({ frame: { body: JSON.stringify({ code: "ABC123" }) } });
      fixture.detectChanges();

      expect(component.code).toBe("ABC123");
      expect(component.loading).toBe(false);
      expect(subSpy.unsubscribe).toHaveBeenCalled();

      const codeEl: HTMLElement = fixture.nativeElement.querySelector(".wiz-connect-value");
      expect(codeEl).toBeTruthy();
      expect(codeEl.textContent?.trim()).toBe("ABC123");
   });

   it("shows error when response has error field", () => {
      let capturedHandler: ((msg: any) => void) | null = null;
      mockStompConnection.subscribe.mockImplementation((_dest: string, handler: (msg: any) => void) => {
         capturedHandler = handler;
         return { unsubscribe: vi.fn() };
      });

      component.requestCode();
      capturedHandler!({ frame: { body: JSON.stringify({ error: "Feature disabled" }) } });
      fixture.detectChanges();

      expect(component.error).toBe("Feature disabled");
      expect(component.code).toBeNull();
      expect(component.loading).toBe(false);
   });

   describe("connection failure (bug 76489: silent hang on a broken socket)", () => {
      /*
       * whenConnected() only ever emits on a successful connect -- a socket that fails or keeps
       * failing to (re)connect never pushes to it, so before this fix the loading spinner hung
       * forever with no error. connectionError() is the sibling stream that does fire on that
       * path; requestCode() must listen to it.
       */
      it("surfaces a connection error instead of hanging forever", () => {
         mockSocketConnection.whenConnected = vi.fn(() => NEVER);

         component.requestCode();
         expect(component.loading).toBe(true);

         mockConnectionErrorSubject.next("Client disconnected!");
         fixture.detectChanges();

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Client disconnected!");
         expect(fixture.nativeElement.querySelector(".wiz-connect-error")?.textContent?.trim())
            .toBe("Client disconnected!");
      });

      it("ignores a null connectionError emission (the success/reset marker)", () => {
         mockSocketConnection.whenConnected = vi.fn(() => NEVER);

         component.requestCode();
         mockConnectionErrorSubject.next(null);

         expect(component.loading).toBe(true);
         expect(component.error).toBeNull();
      });

      it("re-enables the Connect to Claude button so the user can retry", () => {
         mockSocketConnection.whenConnected = vi.fn(() => NEVER);

         component.requestCode();
         mockConnectionErrorSubject.next("Client disconnected!");
         fixture.detectChanges();

         const button: HTMLButtonElement = fixture.nativeElement.querySelector("button");
         expect(button.disabled).toBe(false);
      });

      // connectionError() is backed by a long-lived Subject; unsubscribing only the component's
      // OWN reference (not the Subject's registration of it) leaves a closure permanently
      // registered on the Subject, invisible to ngOnDestroy(), once per failed attempt.
      it("unsubscribes from connectionError() after it fires, instead of leaking the registration", () => {
         mockSocketConnection.whenConnected = vi.fn(() => NEVER);

         component.requestCode();
         expect(mockConnectionErrorSubject.observers.length).toBe(1);

         mockConnectionErrorSubject.next("Client disconnected!");

         expect(mockConnectionErrorSubject.observers.length).toBe(0);
      });

      // Independent backstop for when connectionError() itself never fires -- see
      // MINT_CONNECT_TIMEOUT_MS in connect-to-claude.component.ts.
      it("falls back to a timeout when neither whenConnected() nor connectionError() ever fire", () => {
         vi.useFakeTimers();
         mockSocketConnection.whenConnected = vi.fn(() => NEVER);

         component.requestCode();
         expect(component.loading).toBe(true);

         vi.advanceTimersByTime(30000);

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Timed out connecting to the server. Please try again.");

         vi.useRealTimers();
      });

      // Fix round 2: connectionError() and the whenConnected()/timeout() wait raced each other in
      // only one direction -- a successful whenConnected() cancelled a pending connectionError(),
      // but not the reverse. So a connectionError() firing first left the whenConnected() wait
      // live, and a socket that self-healed moments later within the timeout window could still
      // resolve it, send the mint request, and set `code` -- next to the stale error the template
      // never cleared.
      it("cancels the whenConnected()/timeout() wait once connectionError() fires, so a socket " +
         "that self-heals moments later cannot still set code next to the stale error", () => {
         const whenConnectedSubject = new Subject<any>();
         mockSocketConnection.whenConnected = vi.fn(() => whenConnectedSubject.asObservable());

         component.requestCode();
         mockConnectionErrorSubject.next("Client disconnected!");
         fixture.detectChanges();

         expect(component.error).toBe("Client disconnected!");
         expect(component.loading).toBe(false);

         // The socket self-heals within the timeout window -- whenConnected() would otherwise
         // resolve and this component would mint a code from it.
         whenConnectedSubject.next(mockStompConnection);
         fixture.detectChanges();

         expect(mockStompConnection.send).not.toHaveBeenCalled();
         expect(component.code).toBeNull();
         expect(component.error).toBe("Client disconnected!");
      });

      // Companion to the connectionError() leak test above: the whenConnected()/timeout() wait
      // predates this component's other teardown-on-destroy discipline and was still fire-and-
      // forget -- a destroyed component's callback could still run zone.run() against it up to
      // 30s later. Now stored in connectWaitSubscription and torn down like its siblings.
      it("tears down the whenConnected()/timeout() wait on destroy, not just connectionError()", () => {
         const whenConnectedSubject = new Subject<any>();
         mockSocketConnection.whenConnected = vi.fn(() => whenConnectedSubject.asObservable());

         component.requestCode();
         expect(whenConnectedSubject.observers.length).toBe(1);

         fixture.destroy();

         expect(whenConnectedSubject.observers.length).toBe(0);
      });
   });

   describe("settle-once request (bug 78589: hang when the socket drops mid-mint)", () => {
      let mintHandler: ((msg: any) => void) | null;
      let mintSub: { unsubscribe: ReturnType<typeof vi.fn> };
      let errors: ReplaySubject<string | null>;
      let connected: ReplaySubject<any>;

      const reply = (body: any) => mintHandler!({ frame: { body: JSON.stringify(body) } });

      beforeEach(() => {
         vi.useFakeTimers();
         mintHandler = null;
         mintSub = { unsubscribe: vi.fn() };
         mockStompConnection.subscribe.mockImplementation((_d: string, h: any) => {
            mintHandler = h;
            return mintSub;
         });
         errors = new ReplaySubject<string | null>(1);
         connected = new ReplaySubject<any>(1);
         mockSocketConnection.connectionError = vi.fn(() => errors.asObservable());
         mockSocketConnection.whenConnected = vi.fn(() => connected.asObservable());
      });

      afterEach(() => vi.useRealTimers());

      // Timing: socket drops after send, before the reply, and never recovers.
      it("times out when no reply ever arrives after the send, re-enabling the button", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         expect(mockStompConnection.send).toHaveBeenCalledTimes(1);
         vi.advanceTimersByTime(29999);
         expect(component.loading).toBe(true);

         vi.advanceTimersByTime(1);
         fixture.detectChanges();

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Timed out connecting to the server. Please try again.");
         expect(fixture.nativeElement.querySelector("button").disabled).toBe(false);
         expect(mintSub.unsubscribe).toHaveBeenCalled();
      });

      // Timing: drop after send, before reply; error seen while the socket reconnects.
      it("settles on a connection error pushed after the send (during reconnect)", () => {
         connected.next(mockStompConnection);
         errors.next(null);
         component.requestCode();

         errors.next("Client disconnected!");

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Client disconnected!");
         expect(errors.observers.length).toBe(0);
         expect(mintSub.unsubscribe).toHaveBeenCalled();
      });

      // Timing: reconnect pushes null, then the reply arrives -- the healthy path.
      it("ignores null connection pushes and still accepts a reply after a reconnect", () => {
         connected.next(mockStompConnection);
         errors.next(null);
         component.requestCode();

         errors.next(null);
         vi.advanceTimersByTime(5000);
         reply({ code: "ABC123" });

         expect(component.code).toBe("ABC123");
         expect(component.loading).toBe(false);
         expect(component.error).toBeNull();
      });

      // Timing: socket down before the click (stale connection AND stored error replayed).
      it("settles immediately, with no mint, when the socket is already down at click (6)", () => {
         connected.next(mockStompConnection);
         errors.next("Client disconnected!");

         component.requestCode();

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Client disconnected!");
         expect(mockStompConnection.send).not.toHaveBeenCalled();
         expect(mockStompConnection.subscribe).not.toHaveBeenCalledWith(
            "/user/commands/wiz/pairing/mint", expect.any(Function));
         expect(errors.observers.length).toBe(0);

         // the first error is neither replaced by the timer nor accompanied by a late code
         vi.advanceTimersByTime(60000);
         expect(component.error).toBe("Client disconnected!");
         expect(component.code).toBeNull();
      });

      // Timing: never connected, error already stored (initial connect failed).
      it("keeps the first error when never connected and an error is replayed at click", () => {
         errors.next("Client disconnected!");

         component.requestCode();
         vi.advanceTimersByTime(60000);

         expect(component.error).toBe("Client disconnected!");
         expect(component.loading).toBe(false);
         expect(mockStompConnection.send).not.toHaveBeenCalled();
      });

      // Timing: never connected, no error either.
      it("times out when the socket never connects and nothing is reported", () => {
         component.requestCode();
         vi.advanceTimersByTime(30000);

         expect(component.loading).toBe(false);
         expect(component.error).toBe("Timed out connecting to the server. Please try again.");
      });

      // Timing: timer fires, then the reply arrives late.
      it("drops a late reply after the timer settled the request (7)", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         vi.advanceTimersByTime(30000);

         reply({ code: "LATE" });

         expect(component.code).toBeNull();
         expect(component.error).toBe("Timed out connecting to the server. Please try again.");
      });

      // Timing: reply, then a connection error much later.
      it("ignores a connection error after the reply settled the request (8)", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         reply({ code: "ABC123" });

         errors.next("Client disconnected!");
         vi.advanceTimersByTime(60000);

         expect(component.code).toBe("ABC123");
         expect(component.error).toBeNull();
         expect(errors.observers.length).toBe(0);
      });

      it("clears the request timer once the reply settles it", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         reply({ error: "Feature disabled" });

         expect(vi.getTimerCount()).toBe(0);
         expect(component.error).toBe("Feature disabled");
      });

      it("a second click after a timeout starts a fresh request", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         vi.advanceTimersByTime(30000);

         component.requestCode();
         expect(component.loading).toBe(true);
         expect(component.error).toBeNull();
         reply({ code: "SECOND" });

         expect(component.code).toBe("SECOND");
         expect(mockStompConnection.send).toHaveBeenCalledTimes(2);
      });

      it("tears down timer and listeners on destroy", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         fixture.destroy();

         expect(vi.getTimerCount()).toBe(0);
         expect(errors.observers.length).toBe(0);
         expect(mintSub.unsubscribe).toHaveBeenCalled();
      });

      it("runtimeId change settles the request and drops its late reply", () => {
         connected.next(mockStompConnection);
         component.requestCode();
         component.runtimeId = "rt-2";
         component.ngOnChanges({ runtimeId: { firstChange: false } as any });

         expect(component.loading).toBe(false);
         expect(vi.getTimerCount()).toBe(0);
         reply({ code: "STALE" });
         expect(component.code).toBeNull();
      });
   });

   it("copy button uses the ngxClipboard directive instead of navigator.clipboard", () => {
      // navigator.clipboard is undefined in insecure contexts (plain http on a
      // non-localhost host); the copy button must not depend on it directly.
      let capturedHandler: ((msg: any) => void) | null = null;
      mockStompConnection.subscribe.mockImplementation((_dest: string, handler: (msg: any) => void) => {
         capturedHandler = handler;
         return { unsubscribe: vi.fn() };
      });

      component.requestCode();
      capturedHandler!({ frame: { body: JSON.stringify({ code: "ABC123" }) } });
      fixture.detectChanges();

      const copyButton: HTMLButtonElement = fixture.nativeElement.querySelector(".wiz-connect-code button");
      expect(copyButton.hasAttribute("ngxclipboard")).toBe(true);
      expect((component as any).copyCode).toBeUndefined();
   });

   it("onCopySuccess shows the copied indicator then clears it after a delay", () => {
      vi.useFakeTimers();

      component.onCopySuccess();
      expect(component.copied).toBe(true);

      vi.advanceTimersByTime(2000);
      expect(component.copied).toBe(false);

      vi.useRealTimers();
   });

   it("onCopyError sets an error message", () => {
      component.onCopyError();
      expect(component.error).toBe("Could not copy to clipboard — please copy the code manually.");
   });

   it("ngOnDestroy unsubscribes pending mint", () => {
      const subSpy = { unsubscribe: vi.fn() };
      mockStompConnection.subscribe.mockReturnValue(subSpy);

      component.requestCode();
      fixture.destroy();

      expect(subSpy.unsubscribe).toHaveBeenCalled();
   });

   it("includes editorContext in the mint payload when one is supplied", () => {
      component.runtimeId = "vs-1";
      component.sheetType = "VIEWSHEET";
      component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };
      component.requestCode();

      const sent = JSON.parse(mockStompConnection.send.mock.calls[0][2]);
      expect(sent.editorContext).toEqual({ kind: "assemblyMain", assembly: "Chart1" });
   });

   it("omits editorContext entirely for a toolbar mint", () => {
      component.runtimeId = "vs-1";
      component.sheetType = "VIEWSHEET";
      component.requestCode();

      const sent = JSON.parse(mockStompConnection.send.mock.calls[0][2]);
      expect("editorContext" in sent).toBe(false);
   });

   // JSON.stringify drops keys whose value is `undefined` on its own, so a test that
   // merely leaves editorContext unset (the previous test) would pass even without the
   // `if(this.editorContext)` guard in requestCode(). Setting it to `null` explicitly
   // forces the guard to do the work: without it, `payload.editorContext = null` would
   // survive JSON.stringify and this assertion would fail.
   it("omits editorContext when it is explicitly set to null", () => {
      component.runtimeId = "vs-1";
      component.sheetType = "VIEWSHEET";
      component.editorContext = null;
      component.requestCode();

      const sent = JSON.parse(mockStompConnection.send.mock.calls[0][2]);
      expect("editorContext" in sent).toBe(false);
   });

   describe("detach (G2 Task 9)", () => {
      it("sends a detach message naming this location's editorContext", () => {
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };

         component.detach();

         expect(mockSocketConnection.whenConnected).toHaveBeenCalled();
         expect(mockStompConnection.send).toHaveBeenCalledWith(
            "/events/wiz/pairing/detach",
            {},
            JSON.stringify({ editorContext: { kind: "assemblyMain", assembly: "Chart1" } })
         );
      });

      it("is a no-op for a whole-sheet (toolbar) mint with no editorContext", () => {
         component.editorContext = undefined;

         component.detach();

         // Asserts the behaviour directly rather than via "no socket was opened": ngOnInit now
         // opens one for the join-notice subscription, so the old proxy assertion measured the
         // component's startup instead of detach(). What matters is that no detach was sent.
         expect(mockStompConnection.send).not.toHaveBeenCalledWith(
            "/events/wiz/pairing/detach", expect.anything(), expect.anything());
      });

      it("is a no-op when there is no socket connection", () => {
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };
         component.socketConnection = undefined as any;

         expect(() => component.detach()).not.toThrow();
      });
   });

   /*
    * Whole-branch review finding 2. The existing detach tests above all vary the context
    * BEFORE minting, or not at all -- which is exactly why this survived a per-task review.
    * The failure needs the context to change AFTER a code came back.
    */
   describe("detach keys on the context the code was minted with", () => {
      function mintWith(context: any): void {
         let handler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (_dest: string, h: (msg: any) => void) => {
               handler = h;
               return { unsubscribe: vi.fn() };
            });

         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         component.editorContext = context;
         component.requestCode();
         handler!({ frame: { body: JSON.stringify({ code: "ABC123" }) } });
      }

      function lastDetachPayload(): any {
         const call = mockStompConnection.send.mock.calls
            .filter((c: any[]) => c[0] === "/events/wiz/pairing/detach")
            .pop();
         return call === undefined ? undefined : JSON.parse(call[2]);
      }

      /*
       * The reported failure, end to end: pair on Init, click Load to compare, Cancel. The host
       * (viewsheet-script-pane) derives editorContext from the onInit/onLoad radio, so its getter
       * now says viewsheetOnLoad -- which matches no session on the server, leaving the
       * viewsheetOnInit session live for its full 30-minute TTL with the editor gone.
       */
      it("detaches the minted context, not the host's current one", () => {
         mintWith({ kind: "viewsheetOnInit" });

         component.editorContext = { kind: "viewsheetOnLoad" };
         component.detach();

         expect(lastDetachPayload().editorContext).toEqual({ kind: "viewsheetOnInit" });
      });

      /* The same shape from the other host: formula-editor-dialog puts the user-editable
       * formulaName straight into the context. */
      it("detaches the minted name after the user renames the formula", () => {
         mintWith({ kind: "calcField", assembly: "Query1", name: "Margin" });

         component.editorContext = { kind: "calcField", assembly: "Query1", name: "Renamed" };
         component.detach();

         expect(lastDetachPayload().editorContext).toEqual(
            { kind: "calcField", assembly: "Query1", name: "Margin" });
      });

      /* The mint payload must be the same single read, so what was sent and what is remembered
       * cannot disagree even if the getter changes between the send and the response. */
      it("sends the same context it remembers", () => {
         mintWith({ kind: "calcField", assembly: "Query1", name: "Margin" });

         const mint = mockStompConnection.send.mock.calls
            .filter((c: any[]) => c[0] === "/events/wiz/pairing/mint").pop();

         component.detach();

         expect(lastDetachPayload().editorContext)
            .toEqual(JSON.parse(mint[2]).editorContext);
      });

      /* No code was ever minted, so there is no session of ours to end -- falling back to the
       * current value is what the pre-existing detach tests above rely on. */
      it("falls back to the current context when nothing was ever minted", () => {
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };

         component.detach();

         expect(lastDetachPayload().editorContext)
            .toEqual({ kind: "assemblyMain", assembly: "Chart1" });
      });

      /* A new runtime resets the component's pairing state; a remembered context from the old
       * runtime would name a session that no longer exists. */
      it("forgets the minted context when the runtimeId changes", () => {
         mintWith({ kind: "viewsheetOnInit" });

         component.runtimeId = "vs-2";
         component.ngOnChanges(
            { runtimeId: { currentValue: "vs-2", previousValue: "vs-1",
                           firstChange: false, isFirstChange: () => false } } as any);
         component.editorContext = { kind: "viewsheetOnLoad" };
         component.detach();

         expect(lastDetachPayload().editorContext).toEqual({ kind: "viewsheetOnLoad" });
      });
   });

   describe("connected indicator", () => {
      /** Captures the handler for a given destination, since the component now holds two. */
      function handlerFor(dest: string): (msg: any) => void {
         const call = mockStompConnection.subscribe.mock.calls
            .filter((c: any[]) => c[0] === dest).pop();
         expect(call).toBeTruthy();
         return call[1];
      }

      function notice(body: any): any {
         return { frame: { body: JSON.stringify(body) } };
      }

      /**
       * Performs a real toolbar mint (no editorContext) so `hasMinted` is set, mirroring what a
       * user does before a notice can legitimately reach this instance. Also leaves
       * `component.code` populated the way a real mint would, for tests that assert it gets
       * cleared.
       */
      function mintFromToolbar(): void {
         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") {
                  mintHandler = h;
               }

               return { unsubscribe: vi.fn() };
            });

         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
      }

      it("subscribes to the joined destination on init", () => {
         expect(mockStompConnection.subscribe).toHaveBeenCalledWith(
            "/user/commands/wiz/pairing/joined",
            expect.any(Function)
         );
      });

      it("shows connected and drops the consumed code for a matching notice", () => {
         mintFromToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", editorContext: null }));
         fixture.detectChanges();

         expect(component.connected).toBe(true);
         expect(component.code).toBeNull();
         expect(fixture.nativeElement.querySelector(".wiz-connect-connected")).toBeTruthy();
         expect(fixture.nativeElement.querySelector(".wiz-connect-code")).toBeNull();
      });

      it("ignores a notice for another runtime", () => {
         mintFromToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-other", sheetType: "WORKSHEET", editorContext: null }));

         expect(component.connected).toBe(false);
      });

      /*
       * The failure this filter exists for: the destination is per-user, so a pane pairing is
       * delivered to the toolbar instance too. Without the editorContext check the toolbar would
       * claim an agent joined it, which is a false statement rather than a missing feature.
       */
      it("ignores a pane notice on a toolbar instance", () => {
         mintFromToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                     editorContext: { kind: "calcField", assembly: "Query1", name: "Margin" } }));

         expect(component.connected).toBe(false);
      });

      /*
       * Jackson serializes a Java record's absent components as explicit nulls, while the browser
       * never sent those keys at all. Comparing them naively (JSON.stringify, or === on each key)
       * makes every pane notice a mismatch and the indicator never appears.
       */
      it("matches a pane notice whose absent fields arrive as explicit nulls", () => {
         let handler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") { handler = h; }
               return { unsubscribe: vi.fn() };
            });
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };
         component.requestCode();
         handler!(notice({ code: "ABC123" }));

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                     editorContext: { kind: "assemblyMain", assembly: "Chart1",
                                      name: null, table: null } }));

         expect(component.connected).toBe(true);
      });

      it("clears the indicator when the runtimeId changes", () => {
         mintFromToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", editorContext: null }));
         expect(component.connected).toBe(true);

         component.runtimeId = "rt-2";
         component.ngOnChanges(
            { runtimeId: { currentValue: "rt-2", previousValue: "rt-1",
                           firstChange: false, isFirstChange: () => false } } as any);

         expect(component.connected).toBe(false);
      });

      /*
       * The template renders the code with `*ngIf="code && !connected"`, so a stale connected flag
       * hides the next code completely. One sheet can be paired by more than one agent, so
       * re-pairing is an ordinary flow rather than an edge case.
       */
      it("clears the indicator when a new code is requested", () => {
         mintFromToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", editorContext: null }));
         expect(component.connected).toBe(true);

         component.requestCode();

         expect(component.connected).toBe(false);
      });

      it("releases the joined subscription on destroy", () => {
         const subs: Array<{ unsubscribe: ReturnType<typeof vi.fn> }> = [];
         mockStompConnection.subscribe.mockImplementation(() => {
            const s = { unsubscribe: vi.fn() };
            subs.push(s);
            return s;
         });

         const f = TestBed.createComponent(ConnectToClaudeComponent);
         f.componentInstance.runtimeId = "rt-1";
         f.componentInstance.sheetType = "WORKSHEET";
         f.componentInstance.socketConnection = mockSocketConnection;
         f.detectChanges();
         f.destroy();

         expect(subs.some(s => s.unsubscribe.mock.calls.length > 0)).toBe(true);
      });

      /*
       * The distinction the context filter turns on. detach() shipped a real bug by reading the
       * live input instead of the minted one, which is why mintedEditorContext exists at all;
       * without these two cases, onJoined could regress to the live value and stay green.
       */
      describe("keys on the context the code was minted with", () => {
         /** Mints with one context, then leaves the live input pointing at another. */
         function mintThenDrift(minted: any, drifted: any): void {
            let mintHandler: ((msg: any) => void) | null = null;
            mockStompConnection.subscribe.mockImplementation(
               (dest: string, h: (msg: any) => void) => {
                  if(dest === "/user/commands/wiz/pairing/mint") {
                     mintHandler = h;
                  }

                  return { unsubscribe: vi.fn() };
               });

            component.editorContext = minted;
            component.requestCode();
            mintHandler!(notice({ code: "ABC123" }));
            component.editorContext = drifted;
         }

         it("accepts a notice for the minted context after the live input drifted", () => {
            mintThenDrift({ kind: "viewsheetOnInit" }, { kind: "viewsheetOnLoad" });

            handlerFor("/user/commands/wiz/pairing/joined")(
               notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                        editorContext: { kind: "viewsheetOnInit", assembly: null,
                                         name: null, table: null } }));

            expect(component.connected).toBe(true);
         });

         it("rejects a notice matching the drifted live context but not the minted one", () => {
            mintThenDrift({ kind: "viewsheetOnInit" }, { kind: "viewsheetOnLoad" });

            handlerFor("/user/commands/wiz/pairing/joined")(
               notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                        editorContext: { kind: "viewsheetOnLoad", assembly: null,
                                         name: null, table: null } }));

            expect(component.connected).toBe(false);
         });
      });

      /*
       * The joined destination is per-user, not per-runtime, so a runtimeId change must reset the
       * filter input and nothing else. Releasing the subscription here would leave the component
       * permanently deaf with no error anywhere.
       */
      it("keeps the joined subscription across a runtimeId change", () => {
         const byDest = new Map<string, { unsubscribe: ReturnType<typeof vi.fn> }>();
         mockStompConnection.subscribe.mockImplementation((dest: string) => {
            const sub = { unsubscribe: vi.fn() };
            byDest.set(dest, sub);
            return sub;
         });

         const f = TestBed.createComponent(ConnectToClaudeComponent);
         f.componentInstance.runtimeId = "rt-1";
         f.componentInstance.sheetType = "WORKSHEET";
         f.componentInstance.socketConnection = mockSocketConnection;
         f.detectChanges();

         const joined = byDest.get("/user/commands/wiz/pairing/joined");
         expect(joined).toBeTruthy();

         f.componentInstance.runtimeId = "rt-2";
         f.componentInstance.ngOnChanges(
            { runtimeId: { currentValue: "rt-2", previousValue: "rt-1",
                           firstChange: false, isFirstChange: () => false } } as any);

         expect(joined!.unsubscribe).not.toHaveBeenCalled();
      });

      /*
       * The ambiguity hasMinted resolves. A formula editor opened while a toolbar code was still
       * outstanding has mintedEditorContext === null, and a toolbar notice carries
       * editorContext: null -- so without the flag it would light up for someone else's pairing.
       */
      it("ignores a toolbar notice on an instance that never minted", () => {
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", editorContext: null }));

         expect(component.connected).toBe(false);
      });
   });

   describe("pane status target label (bug 81056)", () => {
      let joinedHandler: ((msg: any) => void) | null = null;

      function notice(body: any): any {
         return { frame: { body: JSON.stringify(body) } };
      }

      function pair(ctx: any): string {
         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") {
                  mintHandler = h;
               }
               else if(dest === "/user/commands/wiz/pairing/joined") {
                  joinedHandler = h;
               }

               return { unsubscribe: vi.fn() };
            });

         component.ngOnInit();

         if(ctx) {
            component.editorContext = ctx;
         }

         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
         joinedHandler!(notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                                 editorContext: ctx ?? null }));
         fixture.detectChanges();
         return fixture.nativeElement.querySelector(".wiz-connect-target").textContent;
      }

      it("toolbar instance reads Whole sheet", () => {
         expect(pair(null)).toContain("Whole sheet");
      });

      it("expression-column pane names its column", () => {
         const text = pair({ kind: "worksheetExpression", assembly: "Orders", name: "Col1" });
         expect(text).not.toMatch(/whole sheet/i);
         expect(text).toContain("Col1");
      });

      it("Create Expression pane (pending) names its column", () => {
         const text = pair({ kind: "worksheetExpression", assembly: "Orders",
                             name: "Expression1", pending: true });
         expect(text).not.toMatch(/whole sheet/i);
         expect(text).toContain("Expression1");
      });

      it("script pane names its target", () => {
         const text = pair({ kind: "viewsheetOnInit" });
         expect(text).not.toMatch(/whole sheet/i);
         expect(text).toContain("viewsheetOnInit");
      });

      it("calc-field pane names its field", () => {
         const text = pair({ kind: "calcField", assembly: "Query1", name: "Margin" });
         expect(text).not.toMatch(/whole sheet/i);
         expect(text).toContain("Margin");
      });

      // Bug #80459: the grant's wire name ("highlight:<name>") is not what a user should read.
      it("viewsheet filter condition pane reads as a filter condition value", () => {
         const text = pair({ kind: "vsConditionValue", assembly: "Table1", name: "filter" });
         expect(text).toContain("Table1 → filter condition value");
         expect(text).not.toContain("vsConditionValue");
      });

      it("viewsheet highlight condition pane names its highlight", () => {
         const text = pair({ kind: "vsConditionValue", assembly: "Chart1",
                             name: "highlight:High Sales" });
         expect(text).toContain("Chart1 → highlight 'High Sales' condition value");
         expect(text).not.toContain("vsConditionValue");
      });
   });

   describe("Follow Focus toggle + live target indicator (Phase 3)", () => {
      function notice(body: any): any {
         return { frame: { body: JSON.stringify(body) } };
      }

      function handlerFor(dest: string): (msg: any) => void {
         const call = mockStompConnection.subscribe.mock.calls
            .filter((c: any[]) => c[0] === dest).pop();
         expect(call).toBeTruthy();
         return call[1];
      }

      /** Real toolbar mint + join, so hasMinted/mintedEditorContext land in the "whole-sheet
       *  owner" state the toggle and the live-target tracking both require. */
      function connectAsToolbar(): void {
         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") {
                  mintHandler = h;
               }

               return { unsubscribe: vi.fn() };
            });

         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", editorContext: null }));
         fixture.detectChanges();
      }

      // The toggle is a per-runtimeId preference (FollowFocusService), settable before any agent
      // has joined so it's already active the moment one does -- it must not wait on `connected`,
      // a one-shot flag `requestCode()` resets on every fresh code (see the getter's own doc).
      it("shows the toggle on a toolbar instance even before a session is connected", () => {
         expect(component.followFocusToggleVisible).toBe(true);
         expect(fixture.nativeElement.querySelector("#wiz-follow-focus-toggle")).toBeTruthy();
      });

      it("keeps showing the toggle once the whole-sheet session is connected", () => {
         connectAsToolbar();

         expect(component.followFocusToggleVisible).toBe(true);
         expect(fixture.nativeElement.querySelector("#wiz-follow-focus-toggle")).toBeTruthy();
      });

      // requestCode() resets `connected` to false on every fresh pairing code -- the toggle must
      // not disappear (and its already-set value become un-inspectable/un-changeable) for the
      // whole window between "regenerated a code" and "an agent redeemed it."
      it("keeps showing the toggle across a code regeneration, not just after the first connect", () => {
         connectAsToolbar();
         component.requestCode();

         expect(component.connected).toBe(false);
         expect(component.followFocusToggleVisible).toBe(true);
      });

      it("hides the toggle on a pane instance even once connected", () => {
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };

         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") { mintHandler = h; }
               return { unsubscribe: vi.fn() };
            });
         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                     editorContext: { kind: "assemblyMain", assembly: "Chart1",
                                      name: null, table: null } }));

         expect(component.connected).toBe(true);
         expect(component.followFocusToggleVisible).toBe(false);
      });

      it("toggling sends the toggle request and flips followFocusEnabled", () => {
         connectAsToolbar();
         expect(component.followFocusEnabled).toBe(false);

         component.toggleFollowFocus({ target: { checked: true } } as unknown as Event);

         expect(component.followFocusEnabled).toBe(true);
         expect(mockStompConnection.send).toHaveBeenCalledWith(
            "/events/wiz/pairing/follow-focus", {},
            JSON.stringify({ runtimeId: "rt-1", enabled: true }));
      });

      // Bug #80379: one checkbox, Composer-wide for tab following, so it reads the same on
      // whichever sheet is focused after the agent's edit switches the tab
      it("shows the checkbox ticked on another sheet once it was ticked on a different one", () => {
         connectAsToolbar();
         const followFocus = TestBed.inject(FollowFocusService);
         followFocus.setEnabled("rt-other", mockSocketConnection, true);

         expect(component.runtimeId).toBe("rt-1");
         expect(component.followFocusEnabled).toBe(true);
         fixture.detectChanges();
         expect(fixture.nativeElement.querySelector("#wiz-follow-focus-toggle")).toBeTruthy();
      });

      it("defaults the live target to Whole sheet on join", () => {
         connectAsToolbar();

         expect(component.currentTarget).toBeNull();
         expect(component.currentTargetLabel).toBe("Whole sheet");
      });

      it("updates the live target label from a focusChanged notice on the toolbar instance", () => {
         connectAsToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", focusChanged: true,
                     editorContext: { kind: "onClick", assembly: "Chart1", name: null, table: null } }));

         expect(component.currentTarget).toEqual(
            { kind: "onClick", assembly: "Chart1", name: null, table: null });
         expect(component.currentTargetLabel).toBe("Chart1 → onClick");
      });

      it("labels a dynamic value target as assembly and property, bare or namespaced", () => {
         connectAsToolbar();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "VIEWSHEET", focusChanged: true,
                     editorContext: { kind: "dynamicValue", assembly: "Text1", name: "visible" } }));
         expect(component.currentTargetLabel).toBe("Text1 → visible");

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "VIEWSHEET", focusChanged: true,
                     editorContext: { kind: "dynamicValue", assembly: "Chart1",
                                      name: "dateComparison:periodsBack" } }));
         expect(component.currentTargetLabel).toBe("Chart1 → dateComparison periodsBack");
      });

      it("labels the draft-only targets by what they edit, never as kind: name", () => {
         connectAsToolbar();
         const labelOf = (editorContext: any) => {
            handlerFor("/user/commands/wiz/pairing/joined")(
               notice({ runtimeId: "rt-1", sheetType: "VIEWSHEET", focusChanged: true,
                        editorContext }));
            return component.currentTargetLabel;
         };

         expect(labelOf({ kind: "worksheetVariableDefault", assembly: "Var1", pending: false }))
            .toBe("Var1 → default value");
         expect(labelOf({ kind: "worksheetVariableDefault", assembly: "Var1", pending: true }))
            .toBe("Var1 → default value (new variable)");
         expect(labelOf({ kind: "vsHyperlinkExpression", assembly: "Table1", name: "cell[2,1]" }))
            .toBe("Table1 → hyperlink: cell row 2, col 1");
         expect(labelOf({ kind: "vsHyperlinkExpression", assembly: "Chart1",
                          name: "field[Total Sales]" }))
            .toBe("Chart1 → hyperlink: field 'Total Sales'");
         expect(labelOf({ kind: "worksheetSqlQuery", assembly: "SQL Query1", pending: true }))
            .toBe("SQL Query1 → SQL (new query)");
      });

      it("returns the live target to Whole sheet from a focusChanged pop notice", () => {
         connectAsToolbar();
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", focusChanged: true,
                     editorContext: { kind: "onClick", assembly: "Chart1", name: null, table: null } }));

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", focusChanged: true,
                     editorContext: null }));

         expect(component.currentTargetLabel).toBe("Whole sheet");
      });

      /*
       * A pane's own ConnectToClaudeComponent (mintedEditorContext !== null) must never adopt a
       * focusChanged notice as its own live target -- Follow Focus only ever retargets the
       * whole-sheet session, and a pane instance has no "live target" concept of its own.
       */
      it("ignores a focusChanged notice on a pane instance", () => {
         component.editorContext = { kind: "assemblyMain", assembly: "Chart1" };
         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") { mintHandler = h; }
               return { unsubscribe: vi.fn() };
            });
         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET",
                     editorContext: { kind: "assemblyMain", assembly: "Chart1",
                                      name: null, table: null } }));

         // The pane's own join must not populate currentTarget -- only the toolbar instance
         // tracks a live target at all.
         expect(component.currentTarget).toBeNull();

         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", focusChanged: true,
                     editorContext: { kind: "onClick", assembly: "Chart2", name: null, table: null } }));

         expect(component.currentTarget).toBeNull();
      });

      // Toggle visibility is independent of `connected`/runtimeId churn (see the getter's own
      // doc) -- only the live target indicator, which genuinely has no meaning for a runtime that
      // was just switched away from, resets here.
      it("resets the live target but keeps the toggle visible when the runtimeId changes", () => {
         connectAsToolbar();
         handlerFor("/user/commands/wiz/pairing/joined")(
            notice({ runtimeId: "rt-1", sheetType: "WORKSHEET", focusChanged: true,
                     editorContext: { kind: "onClick", assembly: "Chart1", name: null, table: null } }));

         component.runtimeId = "rt-2";
         component.ngOnChanges(
            { runtimeId: { currentValue: "rt-2", previousValue: "rt-1",
                           firstChange: false, isFirstChange: () => false } } as any);

         expect(component.currentTarget).toBeNull();
         expect(component.followFocusToggleVisible).toBe(true);
      });
   });


   // Bug #80372: the whole-sheet (toolbar) instance follows Sheet.agentConnected -- the same source
   // as the tab icon -- instead of the one-shot join notice.
   describe("sheet-level agent state", () => {
      it("shows connected when the sheet says an agent is attached, with no join notice", () => {
         component.sheetAgentConnected = true;
         expect(component.isConnected).toBe(true);
      });

      it("clears when the sheet's agent goes away, even after a join notice set connected", () => {
         component.sheetAgentConnected = true;
         component.connected = true;
         component.sheetAgentConnected = false;
         expect(component.isConnected).toBe(false);
      });

      it("keeps following the sheet across a runtimeId change", () => {
         component.sheetAgentConnected = true;
         component.runtimeId = "rt-2";
         component.ngOnChanges(
            { runtimeId: { currentValue: "rt-2", previousValue: "rt-1",
                           firstChange: false, isFirstChange: () => false } } as any);
         expect(component.isConnected).toBe(true);
      });

      it("does not light a pane-scoped instance on a whole-sheet flag", () => {
         component.editorContext = { kind: "onClick", assembly: "Chart1", name: null, table: null } as any;
         component.sheetAgentConnected = true;
         expect(component.isConnected).toBe(false);
      });

      it("renders the connected status from the sheet flag and removes it on detach", () => {
         const status = () => fixture.nativeElement.querySelector(".wiz-connect-connected");

         component.sheetAgentConnected = true;
         fixture.detectChanges();
         expect(status()).not.toBeNull();

         component.sheetAgentConnected = false;
         fixture.detectChanges();
         expect(status()).toBeNull();
      });

      it("falls back to the one-shot connected when no sheet state is passed", () => {
         component.connected = true;
         expect(component.isConnected).toBe(true);
      });
   });

   /*
    * Bug #81541: the formula dialog's SQL/Script switch can be flipped after the code was minted,
    * so the component reports it, for the context the code was minted with, on every change and
    * on every fresh mint.
    */
   describe("pane state (bug #81541)", () => {
      const calcField = { kind: "calcField", assembly: "Orders", name: "Margin", pending: true };

      function mint(context: any, sqlMode?: boolean): void {
         let handler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (_dest: string, h: (msg: any) => void) => {
               handler = h;
               return { unsubscribe: vi.fn() };
            });

         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         component.editorContext = context;
         component.sqlMode = sqlMode;
         component.requestCode();
         handler!({ frame: { body: JSON.stringify({ code: "ABC123" }) } });
      }

      function paneStates(): any[] {
         return mockStompConnection.send.mock.calls
            .filter((c: any[]) => c[0] === "/events/wiz/pairing/pane-state")
            .map((c: any[]) => JSON.parse(c[2]));
      }

      function flip(sqlMode: boolean): void {
         component.sqlMode = sqlMode;
         component.ngOnChanges(
            { sqlMode: { currentValue: sqlMode, previousValue: !sqlMode,
                         firstChange: false, isFirstChange: () => false } } as any);
      }

      it("reports the current switch right after the code is minted", () => {
         mint(calcField, true);

         expect(paneStates()).toEqual(
            [{ runtimeId: "vs-1", editorContext: calcField, sql: true, aggregate: false }]);
      });

      it("reports every flip after the mint, in order, and can flip back", () => {
         mint(calcField, false);
         flip(true);
         flip(false);

         expect(paneStates().map((s) => s.sql)).toEqual([false, true, false]);
      });

      it("names the minted context, not the one the host derives now", () => {
         mint(calcField, false);

         component.editorContext = { ...calcField, name: "Renamed" };
         flip(true);

         expect(paneStates().pop().editorContext).toEqual(calcField);
      });

      it("reports the Detail/Aggregate choice with the switch, and every flip of it (bug #81628)", () => {
         mint(calcField, false);

         component.aggregateMode = true;
         component.ngOnChanges(
            { aggregateMode: { currentValue: true, previousValue: false,
                               firstChange: false, isFirstChange: () => false } } as any);
         component.aggregateMode = false;
         component.ngOnChanges(
            { aggregateMode: { currentValue: false, previousValue: true,
                               firstChange: false, isFirstChange: () => false } } as any);

         expect(paneStates().map((s) => s.aggregate)).toEqual([false, true, false]);
      });

      it("reports nothing before a code exists, so a flip alone sends no message", () => {
         component.editorContext = calcField as any;
         flip(true);

         expect(paneStates()).toEqual([]);
      });

      it("reports nothing for a host with no SQL/Script switch", () => {
         mint({ kind: "assemblyMain", assembly: "Chart1" }, undefined);
         component.ngOnChanges(
            { sqlMode: { currentValue: undefined, previousValue: true,
                         firstChange: false, isFirstChange: () => false } } as any);

         expect(paneStates()).toEqual([]);
      });

      it("ignores the first binding of the input", () => {
         mint(calcField, false);
         mockStompConnection.send.mockClear();

         component.ngOnChanges(
            { sqlMode: { currentValue: true, previousValue: undefined,
                         firstChange: true, isFirstChange: () => true } } as any);

         expect(paneStates()).toEqual([]);
      });

      it("reports nothing for a whole-sheet toolbar mint", () => {
         mint(undefined, true);

         expect(paneStates()).toEqual([]);
      });
   });

   /*
    * Bug #81676: the dialog hosts two scripts behind a radio and its editorContext getter follows
    * it, but the agent's session was bound to the location a code was minted for. A flip after an
    * agent joined must move the session; before a join there is no session to move.
    */
   describe("follows the dialog radio (Bug #81676)", () => {
      const script = { kind: "assemblyMain", assembly: "Submit1" };
      const onClick = { kind: "assemblyOnClick", assembly: "Submit1" };

      function notice(body: any): any {
         return { frame: { body: JSON.stringify(body) } };
      }

      function mintAt(context: any): void {
         let mintHandler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation(
            (dest: string, h: (msg: any) => void) => {
               if(dest === "/user/commands/wiz/pairing/mint") { mintHandler = h; }
               return { unsubscribe: vi.fn() };
            });
         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         component.editorContext = context;
         component.requestCode();
         mintHandler!(notice({ code: "ABC123" }));
      }

      function agentJoins(context: any): void {
         const call = mockStompConnection.subscribe.mock.calls
            .filter((c: any[]) => c[0] === "/user/commands/wiz/pairing/joined").pop();
         call[1](notice({ runtimeId: "vs-1", sheetType: "VIEWSHEET", editorContext: context }));
      }

      function flipTo(context: any): void {
         component.editorContext = context;
         component.ngOnChanges({ editorContext: { currentValue: context, firstChange: false,
                                                  isFirstChange: () => false } } as any);
      }

      function switches(): any[] {
         return mockStompConnection.send.mock.calls
            .filter((c: any[]) => c[0] === "/events/wiz/pairing/pane-switch")
            .map((c: any[]) => JSON.parse(c[2]));
      }

      it("sends a pane-switch from the bound location to the new radio position", () => {
         mintAt(script);
         agentJoins(script);

         flipTo({ ...onClick });

         expect(switches()).toEqual([{ runtimeId: "vs-1", from: script, to: onClick }]);
      });

      it("does not resend while the getter keeps handing out the same location", () => {
         mintAt(script);
         agentJoins(script);

         flipTo({ ...script });
         flipTo({ ...script });

         expect(switches()).toEqual([]);
      });

      it("a second flip moves from where the first one went", () => {
         mintAt(script);
         agentJoins(script);

         flipTo({ ...onClick });
         flipTo({ ...script });

         expect(switches()).toEqual([
            { runtimeId: "vs-1", from: script, to: onClick },
            { runtimeId: "vs-1", from: onClick, to: script }]);
      });

      it("sends nothing before an agent has joined, then moves the session when it joins", () => {
         mintAt(script);

         flipTo({ ...onClick });
         expect(switches()).toEqual([]);

         agentJoins(script);

         expect(switches()).toEqual([{ runtimeId: "vs-1", from: script, to: onClick }]);
      });

      it("covers the viewsheet Script dialog's onInit/onRefresh radio too", () => {
         mintAt({ kind: "viewsheetOnInit" });
         agentJoins({ kind: "viewsheetOnInit" });

         flipTo({ kind: "viewsheetOnLoad" });

         expect(switches()).toEqual([{ runtimeId: "vs-1", from: { kind: "viewsheetOnInit" },
                                      to: { kind: "viewsheetOnLoad" } }]);
      });

      it("never sends for anything but the two scripts of one dialog", () => {
         mintAt({ kind: "calcField", assembly: "Query1", name: "Margin" });
         agentJoins({ kind: "calcField", assembly: "Query1", name: "Margin" });

         flipTo({ kind: "calcField", assembly: "Query1", name: "Renamed" });
         flipTo({ kind: "assemblyOnClick", assembly: "Query1" });

         expect(switches()).toEqual([]);
      });

      it("never sends for a whole-sheet (toolbar) instance", () => {
         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         component.requestCode();
         flipTo({ ...onClick });

         expect(switches()).toEqual([]);
      });

      it("still detaches with the context the code was minted with", () => {
         mintAt(script);
         agentJoins(script);
         flipTo({ ...onClick });

         component.detach();

         const detach = mockStompConnection.send.mock.calls
            .filter((c: any[]) => c[0] === "/events/wiz/pairing/detach").pop();
         expect(JSON.parse(detach[2]).editorContext).toEqual(script);
      });
   });

   /*
    * Feature #80547: the portal Viewer hosts this component with viewerMode. A1 / C1 (client half)
    * / A7 / C6. Composer hosts leave viewerMode at its default and must behave exactly as before.
    */
   describe("viewer host (Feature #80547)", () => {
      const DETACH = "/events/wiz/pairing/viewer-detach";

      const detachCalls = () =>
         mockStompConnection.send.mock.calls.filter((c: any[]) => c[0] === DETACH);

      const mintCalls = () =>
         mockStompConnection.send.mock.calls.filter((c: any[]) => c[0] === "/events/wiz/pairing/mint");

      const asViewer = (viewer: boolean) => {
         component.runtimeId = "rt-viewer-1";
         component.sheetType = "VIEWSHEET";
         component.viewerMode = viewer;
         fixture.detectChanges();
      };

      /** Completes the mint round trip so the instance holds a code of its own. */
      const mintCode = () => {
         let handler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation((dest: string, h: (msg: any) => void) => {
            if(dest === "/user/commands/wiz/pairing/mint") {
               handler = h;
            }

            return { unsubscribe: vi.fn() };
         });
         component.requestCode();
         handler!({ frame: { body: JSON.stringify({ code: "VIEW-123" }) } });
      };

      const changeRuntime = (previous: string, current: string) => {
         component.runtimeId = current;
         component.ngOnChanges(
            { runtimeId: { currentValue: current, previousValue: previous,
                           firstChange: false, isFirstChange: () => false } } as any);
      };

      it("[C1/A1] mints with exactly {runtimeId, sheetType:VIEWSHEET}: no mode, no editorContext", () => {
         asViewer(true);
         component.requestCode();

         expect(mintCalls().length).toBe(1);
         expect(mintCalls()[0][2]).toBe(
            JSON.stringify({ runtimeId: "rt-viewer-1", sheetType: "VIEWSHEET" }));
         expect(Object.keys(JSON.parse(mintCalls()[0][2])).sort()).toEqual(["runtimeId", "sheetType"]);
      });

      it("shows the read-only note and no Follow Focus for a viewer host", () => {
         asViewer(true);

         expect(component.followFocusToggleVisible).toBe(false);
         expect(fixture.nativeElement.querySelector("#wiz-follow-focus-toggle")).toBeNull();
         expect(fixture.nativeElement.querySelector(".wiz-viewer-note")).toBeTruthy();
      });

      it("[C6] a Composer host (viewerMode default false) keeps Follow Focus and has no note", () => {
         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         fixture.detectChanges();

         expect(component.viewerMode).toBe(false);
         expect(component.followFocusToggleVisible).toBe(true);
         expect(fixture.nativeElement.querySelector("#wiz-follow-focus-toggle")).toBeTruthy();
         expect(fixture.nativeElement.querySelector(".wiz-viewer-note")).toBeNull();
      });

      it("[A7] a runtime change after a mint detaches the PREVIOUS runtime", () => {
         asViewer(true);
         mintCode();
         expect(component.code).toBe("VIEW-123");

         changeRuntime("rt-viewer-1", "rt-viewer-2");

         expect(detachCalls().length).toBe(1);
         expect(detachCalls()[0][1]).toEqual({});
         expect(detachCalls()[0][2]).toBe(JSON.stringify({ runtimeId: "rt-viewer-1" }));
         // and the existing reset still happens
         expect(component.code).toBeNull();
         expect(component.connected).toBe(false);
      });

      it("[A7] detaches even after the agent joined (the code is consumed, the session is live)", () => {
         asViewer(true);
         mintCode();
         const joined = mockStompConnection.subscribe.mock.calls
            .find((c: any[]) => c[0] === "/user/commands/wiz/pairing/joined")[1];
         joined({ frame: { body: JSON.stringify(
            { runtimeId: "rt-viewer-1", sheetType: "VIEWSHEET", editorContext: null }) } });
         expect(component.connected).toBe(true);

         changeRuntime("rt-viewer-1", "rt-viewer-2");

         expect(detachCalls().length).toBe(1);
         expect(JSON.parse(detachCalls()[0][2]).runtimeId).toBe("rt-viewer-1");
      });

      // Rule changed (review r1 F1): a viewer host detaches whenever there is a previous runtime id,
      // not only when this instance holds a minted code. The server ignores a detach with no
      // matching session, and a failed or in-flight re-mint must not leave a live one behind.
      it("[A7] a viewer host detaches the previous runtime even when nothing was minted (server ignores it)", () => {
         asViewer(true);

         changeRuntime("rt-viewer-1", "rt-viewer-2");

         expect(detachCalls().length).toBe(1);
         expect(JSON.parse(detachCalls()[0][2]).runtimeId).toBe("rt-viewer-1");
      });

      it("[A7] F1: mint, then a re-mint that fails, then a runtime change: exactly one detach for the previous id", () => {
         asViewer(true);
         let handler: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation((dest: string, h: (msg: any) => void) => {
            if(dest === "/user/commands/wiz/pairing/mint") {
               handler = h;
            }

            return { unsubscribe: vi.fn() };
         });
         component.requestCode();
         handler!({ frame: { body: JSON.stringify({ code: "VIEW-123" }) } });
         component.requestCode();
         handler!({ frame: { body: JSON.stringify({ error: "Feature disabled" }) } });
         expect(component.error).toBe("Feature disabled");

         changeRuntime("rt-viewer-1", "rt-viewer-2");

         expect(detachCalls().length).toBe(1);
         expect(JSON.parse(detachCalls()[0][2]).runtimeId).toBe("rt-viewer-1");
      });

      it("[A7] F1: re-mint still in flight (no reply) when the runtime changes: one detach", () => {
         asViewer(true);
         mintCode();
         component.requestCode();
         expect(component.loading).toBe(true);

         changeRuntime("rt-viewer-1", "rt-viewer-2");

         expect(detachCalls().length).toBe(1);
         expect(JSON.parse(detachCalls()[0][2]).runtimeId).toBe("rt-viewer-1");
      });

      it("[A7] each runtime change detaches the id it leaves, one detach per change", () => {
         asViewer(true);
         mintCode();

         changeRuntime("rt-viewer-1", "rt-viewer-2");
         changeRuntime("rt-viewer-2", "rt-viewer-3");

         expect(detachCalls().map((c: any[]) => JSON.parse(c[2]).runtimeId))
            .toEqual(["rt-viewer-1", "rt-viewer-2"]);
      });

      it("[A7] a mint for the new runtime is detached on the next change, with the new id", () => {
         asViewer(true);
         mintCode();
         changeRuntime("rt-viewer-1", "rt-viewer-2");
         mintCode();
         changeRuntime("rt-viewer-2", "rt-viewer-3");

         expect(detachCalls().map((c: any[]) => JSON.parse(c[2]).runtimeId))
            .toEqual(["rt-viewer-1", "rt-viewer-2"]);
      });

      it("[A7] ignores the first binding of runtimeId", () => {
         asViewer(true);
         mintCode();

         component.ngOnChanges(
            { runtimeId: { currentValue: "rt-viewer-1", previousValue: undefined,
                           firstChange: true, isFirstChange: () => true } } as any);

         expect(detachCalls().length).toBe(0);
      });

      it("[C6] never sends viewer-detach from a Composer host, even after a mint and a runtime change", () => {
         component.runtimeId = "vs-1";
         component.sheetType = "VIEWSHEET";
         fixture.detectChanges();
         mintCode();

         changeRuntime("vs-1", "vs-2");

         expect(detachCalls().length).toBe(0);
         // no other destination was added for a whole-sheet Composer mint either
         const destinations = mockStompConnection.send.mock.calls.map((c: any[]) => c[0]);
         expect(destinations).toEqual(["/events/wiz/pairing/mint"]);
      });

      it("[C6] a Composer worksheet host mint payload is unchanged", () => {
         component.runtimeId = "ws-1";
         component.sheetType = "WORKSHEET";
         fixture.detectChanges();
         component.requestCode();

         expect(mintCalls()[0][2]).toBe(JSON.stringify({ runtimeId: "ws-1", sheetType: "WORKSHEET" }));
      });

      it("sends nothing and does not throw when there is no previous runtime id", () => {
         asViewer(true);
         mintCode();

         changeRuntime(undefined as any, "rt-viewer-2");

         expect(detachCalls().length).toBe(0);
      });
   });
   describe("Composer-scope pairing (Bug #82242)", () => {
      let composerConn: { subscribe: ReturnType<typeof vi.fn>; send: ReturnType<typeof vi.fn> };
      let composerClient: any;
      let handlers: Map<string, (msg: any) => void>;

      function composerComponent(focusedRuntimeId: string | null = null) {
         const f = TestBed.createComponent(ConnectToClaudeComponent);
         const c = f.componentInstance;
         c.composerScope = true;
         c.composerClient = composerClient;
         c.focusedRuntimeId = focusedRuntimeId;
         f.detectChanges();
         return { f, c };
      }

      const reply = (dest: string, body: any) =>
         handlers.get(dest)!({ frame: { body: JSON.stringify(body) } });

      beforeEach(() => {
         handlers = new Map();
         composerConn = {
            subscribe: vi.fn((dest: string, handler: (msg: any) => void) => {
               handlers.set(dest, handler);
               return { unsubscribe: vi.fn() };
            }),
            send: vi.fn()
         };
         composerClient = {
            tabId: "tab-1",
            whenConnected: vi.fn(() => of(composerConn)),
            connectionError: vi.fn(() => new Subject<string>().asObservable()),
            disconnectAgent: vi.fn()
         };
      });

      it("mints on the Composer connection with sheet type COMPOSER and no runtime", () => {
         const { c } = composerComponent();
         c.requestCode();

         expect(composerConn.send).toHaveBeenCalledWith(
            "/events/wiz/pairing/mint", {},
            JSON.stringify({ sheetType: "COMPOSER", tabId: "tab-1", focusedRuntimeId: null }));
         expect(mockStompConnection.send).not.toHaveBeenCalled();
      });

      it("sends the focused sheet as a hint", () => {
         const { c } = composerComponent("rt-focus");
         c.requestCode();

         const payload = JSON.parse(composerConn.send.mock.calls[0][2]);
         expect(payload.focusedRuntimeId).toBe("rt-focus");
         expect(payload.runtimeId).toBeUndefined();
      });

      it("keeps the code when the focused sheet changes", () => {
         const { f, c } = composerComponent("rt-a");
         c.requestCode();
         reply("/user/commands/wiz/pairing/mint", { code: "ABC" });
         c.runtimeId = "rt-b";
         c.ngOnChanges({ runtimeId: { previousValue: "rt-a", currentValue: "rt-b",
                                      firstChange: false, isFirstChange: () => false } } as any);
         f.detectChanges();

         expect(c.code).toBe("ABC");
      });

      it("shows connected on the Composer's join notice and ignores sheet notices", () => {
         const { c } = composerComponent();
         c.requestCode();
         reply("/user/commands/wiz/pairing/mint", { code: "ABC" });

         reply("/user/commands/wiz/pairing/joined", { runtimeId: "rt-x", sheetType: "VIEWSHEET" });
         expect(c.isConnected).toBe(false);

         reply("/user/commands/wiz/pairing/joined",
               { runtimeId: "composer:s1", sheetType: "COMPOSER" });
         expect(c.isConnected).toBe(true);
         expect(c.code).toBeNull();
      });

      it("reads the Composer-level state when the host passes it", () => {
         const { c } = composerComponent();
         c.composerAgentConnected = true;
         expect(c.isConnected).toBe(true);
         c.composerAgentConnected = false;
         expect(c.isConnected).toBe(false);
         expect(c.currentTargetLabel).toBe("This Composer tab");
      });

      describe("Disconnect (Bug #83790)", () => {
         const button = (f: any): HTMLButtonElement | null =>
            f.nativeElement.querySelector(".wiz-disconnect");

         it("shows only while the server says an agent is connected", () => {
            const { f, c } = composerComponent();
            c.composerAgentConnected = false;
            f.detectChanges();
            expect(button(f)).toBeNull();

            c.composerAgentConnected = true;
            f.detectChanges();
            expect(button(f)).not.toBeNull();
            expect(button(f)!.textContent).toContain("Disconnect");
         });

         it("asks the Composer client to disconnect and does not flip the state itself", () => {
            const { f, c } = composerComponent();
            c.composerAgentConnected = true;
            f.detectChanges();

            button(f)!.click();
            f.detectChanges();

            expect(composerClient.disconnectAgent).toHaveBeenCalledTimes(1);
            // still shown as connected until the server's composerAgentActive command arrives
            expect(c.isConnected).toBe(true);
            expect(button(f)).not.toBeNull();

            c.composerAgentConnected = false;
            f.detectChanges();
            expect(button(f)).toBeNull();
            expect(f.nativeElement.querySelector(".wiz-connect-connected")).toBeNull();
         });

         it("clears a stale code and lets the user mint a new one without a reload", () => {
            const { f, c } = composerComponent();
            c.requestCode();
            reply("/user/commands/wiz/pairing/mint", { code: "ABC" });
            c.composerAgentConnected = true;
            f.detectChanges();

            c.disconnectAgent();
            c.composerAgentConnected = false;
            composerConn.send.mockClear();
            c.requestCode();

            expect(c.code).toBeNull();
            expect(composerConn.send).toHaveBeenCalledWith(
               "/events/wiz/pairing/mint", {}, expect.stringContaining('"tabId":"tab-1"'));
         });

         it("is never shown by a pane-scoped, sheet-scoped or viewer host", () => {
            const f = TestBed.createComponent(ConnectToClaudeComponent);
            const c = f.componentInstance;
            c.runtimeId = "rt-1";
            c.sheetType = "WORKSHEET";
            c.socketConnection = mockSocketConnection;
            c.sheetAgentConnected = true;
            f.detectChanges();
            expect(c.isConnected).toBe(true);
            expect(button(f)).toBeNull();

            const v = TestBed.createComponent(ConnectToClaudeComponent);
            v.componentInstance.composerScope = true;
            v.componentInstance.viewerMode = true;
            v.componentInstance.composerClient = composerClient;
            v.componentInstance.composerAgentConnected = true;
            v.detectChanges();
            expect(button(v)).toBeNull();
         });
      });

      it("a sheet-scope instance ignores a Composer join notice", () => {
         let joined: ((msg: any) => void) | null = null;
         let mint: ((msg: any) => void) | null = null;
         mockStompConnection.subscribe.mockImplementation((dest: string, h: (msg: any) => void) => {
            if(dest === "/user/commands/wiz/pairing/joined") { joined = h; }
            if(dest === "/user/commands/wiz/pairing/mint") { mint = h; }
            return { unsubscribe: vi.fn() };
         });
         const f = TestBed.createComponent(ConnectToClaudeComponent);
         const c = f.componentInstance;
         c.runtimeId = "rt-1";
         c.sheetType = "WORKSHEET";
         c.socketConnection = mockSocketConnection;
         f.detectChanges();
         c.requestCode();
         mint!({ frame: { body: JSON.stringify({ code: "XYZ" }) } });

         joined!({ frame: { body: JSON.stringify({ runtimeId: "rt-1", sheetType: "COMPOSER" }) } });
         expect(c.connected).toBe(false);
      });
   });
});
