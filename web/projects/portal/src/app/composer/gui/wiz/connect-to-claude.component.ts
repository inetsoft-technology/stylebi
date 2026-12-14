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
import { Component, Input, NgZone, OnChanges, OnDestroy, OnInit, SimpleChanges } from "@angular/core";
import { NgIf } from "@angular/common";
import { NgbTooltip } from "@ng-bootstrap/ng-bootstrap";
import { ClipboardModule } from "ngx-clipboard";
import { Subscription } from "rxjs";
import { filter, take } from "rxjs/operators";
import { StompClientConnection } from "../../../../../../shared/stomp/stomp-client-connection";
import { ViewsheetClientService } from "../../../common/viewsheet-client";
import { draftTargetLabel, dynamicValueLabel, EditorContext, isDialogRadioSwitch } from "./editor-context";
import { FollowFocusService } from "./services/follow-focus.service";
import { ComposerClientService } from "../composer-client.service";
import { FormsModule } from "@angular/forms";

/**
 * Bound on one whole `requestCode()` call, from click to mint reply. `connected` and
 * `connectionErrorSubject` are ReplaySubjects a broken socket can simply never push to again (see
 * stomp-client.ts `reconnect()`), and the single mint reply frame is not replayed after a
 * reconnect, so without this a drop anywhere in the request left `loading` true forever. 30s is
 * comfortably longer than a normal connect or a single 10s reconnect retry.
 */
const MINT_REQUEST_TIMEOUT_MS = 30000;

@Component({
   selector: "wiz-connect-to-claude",
   templateUrl: "./connect-to-claude.component.html",
   standalone: true,
   imports: [NgIf, ClipboardModule, FormsModule, NgbTooltip]
})
export class ConnectToClaudeComponent implements OnInit, OnChanges, OnDestroy {
   @Input() runtimeId!: string;
   @Input() sheetType!: "WORKSHEET" | "VIEWSHEET";
   @Input() socketConnection!: ViewsheetClientService;
   /** Scopes the pairing session to a single script/formula location rather
    *  than the whole sheet. Omitted from the mint payload entirely (not sent
    *  as null) when absent, e.g. a whole-sheet toolbar mint. */
   @Input() editorContext?: EditorContext;
   /** Whether the pane's SQL/Script switch is on SQL. Left undefined by a host with no such
    *  switch, so nothing is reported for it. The user can flip it after the code was minted, so
    *  every change, and every fresh mint, is reported to the server, where it decides the syntax
    *  `get_pane_context` describes. It is a separate input, not part of `editorContext`, because
    *  that value is matched for equality when the pane is detached. */
   @Input() sqlMode?: boolean;
   /** Whether the pane's "Calculate Field From" choice is Aggregate rather than Detail. Reported
    *  together with `sqlMode`, for the same reasons: the user can flip it after the code was
    *  minted, and it decides whether `get_pane_context` describes a per-row or an aggregate
    *  formula. Undefined (read as Detail) for a host with no such choice. */
   @Input() aggregateMode?: boolean;
   /** The return type the pane currently shows (the worksheet Edit Expression dialog), which the
    *  user can change without confirming. Reported with `sqlMode` so `get_pane_context` lists
    *  the location's own column under it. Undefined for a host with no such choice. */
   @Input() returnType?: string;
   /**
    * Feature #80547. True when the host is the portal Viewer toolbar rather than the Composer.
    * The server decides the session's mode from the runtime itself and never from the browser, so
    * this flag carries nothing on the wire (the mint payload is unchanged). It only drives this
    * component's own behaviour: no Follow Focus block (a viewer has no panes to follow), a short
    * read-only note, and a `viewer-detach` for the old runtime when the viewer re-opens in the
    * same page (see {@link #ngOnChanges}). Default false, so every Composer host is unchanged.
    */
   @Input() viewerMode = false;

   /**
    * Bug #82242. True for the Composer toolbar: the code pairs the whole Composer browser tab, not
    * a sheet. It is minted on {@link composerClient}'s connection (which every sheet of the page
    * shares, so it needs no sheet and outlives every sheet), with sheet type COMPOSER and no
    * runtime. The code and the connected state belong to the tab and survive switching sheets.
    * Pane hosts (script pane, formula editor) and the portal Viewer leave it false.
    */
   @Input() composerScope = false;
   /** With {@link composerScope}: the page's Composer connection. */
   @Input() composerClient?: ComposerClientService;
   /**
    * With {@link composerScope}: the sheet the user is looking at, if any, sent with the mint so
    * the agent is also handed that sheet. Changing it does not reset the component.
    */
   @Input() focusedRuntimeId?: string | null;
   /**
    * With {@link composerScope}: whether an agent is connected to this Composer tab, as the server
    * last said (ComposerAgentActiveCommand). What the connected status shows.
    */
   @Input() composerAgentConnected?: boolean;

   code: string | null = null;
   loading = false;
   error: string | null = null;
   copied = false;

   /**
    * An agent has redeemed a code minted from this exact component instance.
    *
    * One-shot by design: this says a pairing happened, not that one is still live. Tracking
    * liveness would mean reacting to a TTL that expires with no server-side event, which the
    * design spec records as deliberately out of scope.
    */
   connected = false;

   /**
    * The sheet-level agent state ({@code Sheet.agentConnected}, the source the tab icon reads,
    * driven by SetAgentActiveCommand). Passed only by the whole-sheet toolbar instance; pane-scoped
    * instances (script pane, formula editor) leave it undefined and keep the one-shot
    * {@link #connected}, since a whole-sheet flag says nothing about their own location.
    * Bug #80372.
    */
   @Input() sheetAgentConnected?: boolean;

   /** What the "Agent connected" status shows. */
   get isConnected(): boolean {
      if(this.composerScope && this.composerAgentConnected !== undefined) {
         return this.composerAgentConnected;
      }

      if(!this.editorContext && this.sheetAgentConnected !== undefined) {
         return this.sheetAgentConnected;
      }

      return this.connected;
   }

   private mintSubscription: Subscription | null = null;
   private activeRequest: { settled: boolean } | null = null;
   private requestTimer: ReturnType<typeof setTimeout> | null = null;
   private joinedSubscription: Subscription | null = null;
   /**
    * The outer `whenConnected()` subscription that `ngOnInit` uses to obtain the STOMP
    * connection. `take(1)` normally completes it on its own, but a component created before the
    * socket connects and destroyed before it does would otherwise leave this callback pending --
    * it would later open `joinedSubscription` on behalf of a component that no longer exists.
    */
   private connectSubscription: Subscription | null = null;
   /**
    * The `connectionError()` listener opened for the current `requestCode()` call. Torn down as
    * soon as that call settles (mint response, error, or timeout) or a new one starts, so a
    * connection problem that happens long after this call resolved does not retroactively set
    * `error` on an unrelated, possibly-already-successful request.
    */
   private connectErrorSubscription: Subscription | null = null;
   /**
    * The `whenConnected()`/`timeout()` listener opened for the current `requestCode()` call --
    * `connectErrorSubscription`'s racing sibling. Both listen for the SAME `requestCode()` call to
    * settle, from opposite outcomes, so each must cancel the other the instant it wins: without
    * this, a `connectionError()` firing first (error shown, loading cleared) left this listener
    * live, and a socket that then self-healed within the timeout window could still resolve it,
    * send the mint request, and set `code` -- leaving the stale error and a freshly-minted code
    * shown together. Torn down everywhere `connectErrorSubscription` is (a fresh `requestCode()`
    * call, a `runtimeId` change, or destroy), plus by its own two outcomes below.
    */
   private connectWaitSubscription: Subscription | null = null;
   /**
    * The `editorContext` that was actually SENT with the mint that produced `code` -- captured
    * when the code comes back, and what `detach()` sends.
    *
    * Whole-branch review finding 2: `detach()` used to send `this.editorContext`, the CURRENT
    * value, and the server matches a session by record equality on that field. Several hosts
    * derive `editorContext` from mutable state -- `viewsheet-script-pane` follows the
    * onInit/onLoad radio, `formula-editor-dialog` includes the editable `formulaName` -- so a
    * user who pairs on Init, clicks Load to compare, then cancels detached `viewsheetOnLoad`,
    * matched nothing, and left the `viewsheetOnInit` session live for its full TTL with the
    * editor gone. `socketClosed` does not help: the composer socket is still up.
    *
    * Null until a code has been minted; `detach()` then falls back to the current value, which is
    * correct because with no minted code there is no session of ours to end.
    */
   private mintedEditorContext: EditorContext | null = null;

   /**
    * The location the agent's session is bound to now: {@link #mintedEditorContext} until the user
    * flips the dialog's radio (Script/onClick, onInit/onRefresh), then the script the session was
    * moved to with it (see {@link #followRadio}). What the pane state is reported against.
    * `detach()` still sends the minted context -- the server ends the session of that dialog
    * whichever of its two scripts it sits on.
    */
   private boundContext: EditorContext | null = null;

   /**
    * The session's LIVE target, tracked only on the whole-sheet (toolbar) instance --
    * {@code mintedEditorContext === null} -- since that is the only instance Follow Focus ever
    * retargets (a session must opt in, and only a whole-sheet session is ever pushed onto a
    * pane; see the design spec). {@code null} means "whole sheet," the same meaning
    * {@code editorContext}/{@code mintedEditorContext} give it elsewhere in this component.
    *
    * Set from the initial join notice and from every subsequent `focusChanged` notice
    * ({@link FollowFocusService}'s push/pop) -- see {@link #onJoined}.
    */
   currentTarget: EditorContext | null = null;

   /**
    * Whether this instance has an outstanding mint of its own.
    *
    * `mintedEditorContext === null` cannot answer that: it means both "I minted a whole-sheet
    * code" and "I never minted anything". Since a toolbar notice carries `editorContext: null`,
    * without this flag any instance that never minted -- a formula editor opened while a toolbar
    * code was still outstanding -- would match that notice and claim a pairing that was not its
    * own.
    */
   private hasMinted = false;

   constructor(private zone: NgZone, private followFocusService: FollowFocusService) {}

   /**
    * Whether the Follow Focus toggle should render at all -- on the whole-sheet (toolbar)
    * instance only. A pane's own {@code ConnectToClaudeComponent} has nothing meaningful to
    * toggle: Follow Focus opts in the OUTER session, not the pane session itself (see the design
    * spec's "what this changes" section).
    *
    * Deliberately NOT gated on {@link #connected}: `followFocusEnabled` is a per-`runtimeId`
    * preference the user can set before any agent has joined, so it takes effect the moment one
    * does -- and `connected` is a one-shot flag that `requestCode()`/`ngOnChanges` reset to
    * `false` on every fresh pairing code, which would otherwise hide the toggle (and make its
    * already-set value un-inspectable/un-changeable) for the entire window between "regenerated
    * a code" and "an agent redeemed it," even though the underlying setting neither changed nor
    * needs an agent present to be written (see FollowFocusService#setEnabled).
    */
   get followFocusToggleVisible(): boolean {
      return !this.editorContext && !this.viewerMode;
   }

   /**
    * What the checkbox shows: the Composer-wide "follow the agent's tab" flag, so it reads the same
    * on whichever sheet is focused (Bug #80379). The per-runtime pane-retarget flag is set by the
    * same click (see FollowFocusService#setEnabled) but is not what this displays.
    */
   get followFocusEnabled(): boolean {
      return this.followFocusService.isFollowTabsEnabled();
   }

   toggleFollowFocus(event: Event): void {
      const enabled = (event.target as HTMLInputElement).checked;

      if(this.composerScope && (!this.focusedRuntimeId || !this.socketConnection)) {
         this.followFocusService.setFollowTabsEnabled(enabled);
         return;
      }

      this.followFocusService.setEnabled(
         this.composerScope ? this.focusedRuntimeId : this.runtimeId, this.socketConnection,
         enabled);
   }

   /**
    * The connection mints and join notices travel on: the page's Composer connection for a
    * Composer-scope instance, otherwise the sheet's own.
    */
   private get connection(): { whenConnected(): any; connectionError(): any } | null {
      return this.composerScope ? this.composerClient ?? null : this.socketConnection ?? null;
   }

   /**
    * Human-readable label for {@link currentTarget}, e.g. "Whole sheet" or "Chart1 → onClick" --
    * the exact shape the design spec's indicator calls for.
    */
   get currentTargetLabel(): string {
      if(this.composerScope) {
         return "This Composer tab";
      }

      // A pane instance's session is scoped to its own location, never the whole sheet.
      const target = this.currentTarget ?? this.mintedEditorContext;

      if(!target) {
         return "Whole sheet";
      }

      // A cell grant carries its coordinate in `name`; show it as row/col, never as a name.
      if(target.kind === "calcTableCell") {
         const cell = (target.name || "").split(",");
         return `${target.assembly} → row ${cell[0]}, col ${cell[1]}`;
      }

      // A condition value's name is "filter" or "highlight:<name>", the grant's wire form.
      if(target.kind === "vsConditionValue") {
         const highlight = (target.name || "").startsWith("highlight:")
            ? target.name.substring("highlight:".length) : null;
         return highlight != null
            ? `${target.assembly} → highlight '${highlight}' condition value`
            : `${target.assembly} → filter condition value`;
      }

      // A dynamic value's name is a property key, optionally namespaced ("dateComparison:level").
      if(target.kind === "dynamicValue") {
         return `${target.assembly} → ${dynamicValueLabel(target.name)}`;
      }

      const draftLabel = draftTargetLabel(target);

      if(draftLabel != null) {
         return draftLabel;
      }

      const base = target.assembly ?`${target.assembly} → ${target.kind}` : target.kind;
      return target.name ? `${base}: ${target.name}` : base;
   }

   /**
    * Opens the standing subscription for join notices.
    *
    * Standing, not per-mint: the agent may redeem the code seconds or minutes after it is
    * displayed, long after the mint round-trip has completed and unsubscribed itself.
    */
   ngOnInit(): void {
      if(!this.connection) {
         return;
      }

      this.connectSubscription = this.connection.whenConnected().pipe(take(1)).subscribe(
         (conn: StompClientConnection) => {
            this.joinedSubscription = conn.subscribe(
               "/user/commands/wiz/pairing/joined", (msg: any) => this.onJoined(msg));
         });
   }

   ngOnChanges(changes: SimpleChanges): void {
      if((changes["sqlMode"] && !changes["sqlMode"].firstChange) ||
         (changes["aggregateMode"] && !changes["aggregateMode"].firstChange) ||
         (changes["returnType"] && !changes["returnType"].firstChange))
      {
         this.reportPaneState();
      }

      // A Composer-scope code belongs to the tab, not to the sheet in focus (Bug #82242).
      if(changes["runtimeId"] && !changes["runtimeId"].firstChange && !this.composerScope) {
         // The viewer re-opened in the same page
         // (reopenExpiredViewsheet) on the SAME socket, so the server never sees a socket close
         // and must be told to end the session paired to the runtime that is going away.
         if(this.viewerMode) {
            this.detachViewer(changes["runtimeId"].previousValue);
         }

         this.code = null;
         this.error = null;
         this.loading = false;
         this.copied = false;
         this.connected = false;
         this.mintedEditorContext = null;
         this.boundContext = null;
         this.hasMinted = false;
         this.currentTarget = null;
         this.cancelRequest();
      }

      if(changes["editorContext"]) {
         this.followRadio();
      }
   }

   /**
    * The host's `editorContext` follows the dialog's radio, but the session was bound to the
    * location a code was minted for. When the user flips the radio of an agent-connected dialog
    * (Script/onClick, onInit/onRefresh), tells the server to move the session along, so the
    * paired location, `status` and the script tools' default target stay on the script being
    * looked at (Bug #81676). Nothing to move before an agent has joined -- there is no session
    * yet -- so a join notice runs this again. The host's getter hands out a new object on every
    * change detection, hence the comparison by value in {@link isDialogRadioSwitch}.
    */
   private followRadio(): void {
      const live = this.editorContext;

      if(!this.connected || !this.hasMinted || this.mintedEditorContext === null ||
         !this.socketConnection || !isDialogRadioSwitch(this.boundContext, live))
      {
         return;
      }

      this.followFocusService.switchPane(
         this.runtimeId, this.socketConnection, this.boundContext, live);
      this.boundContext = live;
      this.reportPaneState();
   }

   /**
    * Ends the in-flight `requestCode()` call, if any: marks it settled so nothing it left pending
    * (a late mint reply, a late connection error, the timer) can still touch component state, and
    * releases the timer and every subscription it opened.
    */
   private cancelRequest(): void {
      if(this.activeRequest) {
         this.activeRequest.settled = true;
         this.activeRequest = null;
      }

      if(this.requestTimer != null) {
         clearTimeout(this.requestTimer);
         this.requestTimer = null;
      }

      if(this.mintSubscription) {
         this.mintSubscription.unsubscribe();
         this.mintSubscription = null;
      }

      if(this.connectErrorSubscription) {
         this.connectErrorSubscription.unsubscribe();
         this.connectErrorSubscription = null;
      }

      if(this.connectWaitSubscription) {
         this.connectWaitSubscription.unsubscribe();
         this.connectWaitSubscription = null;
      }
   }

   /**
    * Each call settles exactly once. The first of {mint reply, a connection error seen after the
    * click, the request timer, a new request / runtimeId change / destroy} wins: it clears
    * `loading`, tears down the timer and every listener, and anything arriving later is ignored,
    * so a late reply never shows next to an error and a first error is never replaced.
    *
    * The timer bounds the WHOLE request, including send -> reply: the reply frame is not replayed
    * if the socket drops after the send, so without it `loading` stayed true forever.
    */
   requestCode(): void {
      this.cancelRequest();

      this.loading = true;
      this.code = null;
      this.error = null;
      this.copied = false;
      this.connected = false;
      this.hasMinted = false;
      this.currentTarget = null;

      // Read ONCE, here, and carry this exact value through to the response handler: the getters
      // that supply it are live, so re-reading it later (in detach, or even in this same
      // subscribe callback) can yield a context the server never saw. See mintedEditorContext.
      const requestedContext = this.editorContext;
      const request = { settled: false };
      this.activeRequest = request;

      const settle = (apply: () => void) => {
         if(request.settled) {
            return;
         }

         this.cancelRequest();
         this.zone.run(() => {
            this.loading = false;
            apply();
         });
      };

      // connectionError() is a ReplaySubject: it replays a stored non-null value synchronously at
      // subscribe, and VCS stores a non-null value exactly while the socket is down (null is
      // pushed on every successful (re)connect). So a synchronous non-null here means the socket
      // is already down at click; anything delivered later is a genuine post-click error.
      let subscribing = true;
      let downAtClick: string | null = null;
      const connection = this.connection;

      if(!connection) {
         this.loading = false;
         this.error = "Not connected to the server. Please try again.";
         this.activeRequest = null;
         return;
      }

      this.connectErrorSubscription = connection.connectionError().pipe(
         filter((message) => message != null)
      ).subscribe((message) => {
         if(subscribing) {
            downAtClick = message;
         }
         else {
            settle(() => this.error = message);
         }
      });
      subscribing = false;

      if(downAtClick != null) {
         const message = downAtClick;
         settle(() => this.error = message);
         return;
      }

      this.requestTimer = setTimeout(() => {
         this.requestTimer = null;
         settle(() => this.error = "Timed out connecting to the server. Please try again.");
      }, MINT_REQUEST_TIMEOUT_MS);

      this.connectWaitSubscription = connection.whenConnected().pipe(take(1))
         .subscribe((conn: StompClientConnection) => {
            if(request.settled) {
               return;
            }

            this.mintSubscription = conn.subscribe("/user/commands/wiz/pairing/mint", (msg: any) => {
               settle(() => {
                  try {
                     const body = JSON.parse(msg.frame.body);

                     if(body.code) {
                        this.code = body.code;
                        this.mintedEditorContext = requestedContext ?? null;
                        this.boundContext = this.mintedEditorContext;
                        this.hasMinted = true;
                        this.reportPaneState();
                     }
                     else {
                        this.error = body.error ?? "Failed to generate pairing code";
                     }
                  }
                  catch(e) {
                     this.error = "Failed to generate pairing code";
                  }
               });
            });

            const payload: any = this.composerScope
               ? { sheetType: "COMPOSER", tabId: this.composerClient?.tabId ?? null,
                   focusedRuntimeId: this.focusedRuntimeId ?? null }
               : { runtimeId: this.runtimeId, sheetType: this.sheetType };

            if(requestedContext && !this.composerScope) {
               payload.editorContext = requestedContext;
            }

            conn.send("/events/wiz/pairing/mint", {}, JSON.stringify(payload));
         });
   }

   /**
    * Accepts a join notice only when this instance minted the code AND it is for this sheet AND
    * this location.
    *
    * The destination is per socket session, not per sheet and not per pane, so every instance on
    * the page receives every notice. This component is reused by the composer toolbar, the
    * viewsheet script pane and the formula editor dialog, so more than one instance is routinely
    * alive at once. Dropping any of these filters makes an instance announce a pairing that did
    * not happen to it — a false statement, which is worse than the missing indicator this whole
    * change exists to fix.
    */
   private onJoined(msg: any): void {
      let body: any;

      try {
         body = JSON.parse(msg.frame.body);
      }
      catch(e) {
         return;
      }

      if(!this.hasMinted) {
         return;
      }

      // A Composer-scope code is joined as the Composer session; its notice names no sheet.
      if(this.composerScope) {
         if(body.sheetType !== "COMPOSER" || body.focusChanged) {
            return;
         }

         this.zone.run(() => {
            this.connected = true;
            this.code = null;
            this.error = null;
         });
         return;
      }

      if(body.sheetType === "COMPOSER" || body.runtimeId !== this.runtimeId) {
         return;
      }

      /*
       * Follow Focus retargeted/popped an already-connected session -- a DIFFERENT event from a
       * fresh mint being redeemed, and one the strict editorContext match below cannot handle:
       * the whole point of a retarget is that editorContext no longer matches what THIS instance
       * originally minted. Only the whole-sheet (toolbar) instance tracks this live, since that
       * is the only kind of session Follow Focus ever retargets (see currentTarget's doc).
       */
      if(body.focusChanged) {
         if(this.mintedEditorContext !== null) {
            return;
         }

         this.zone.run(() => {
            this.currentTarget = body.editorContext ?? null;
         });
         return;
      }

      if(!this.sameEditorContext(body.editorContext, this.mintedEditorContext)) {
         return;
      }

      this.zone.run(() => {
         this.connected = true;
         // The code is single-use and has now been used. Leaving it on screen invites an attempt
         // to redeem it again.
         this.code = null;
         this.error = null;

         // currentTarget is meaningful only on the whole-sheet (toolbar) instance -- a pane
         // instance's own join already IS its target, with no further movement to track.
         if(this.mintedEditorContext === null) {
            this.currentTarget = body.editorContext ?? null;
         }

         // The user may have flipped the radio between minting and the agent joining.
         this.followRadio();
      });
   }

   /**
    * Compares two editor contexts, treating an absent field and an explicit null as equal.
    *
    * Required, not defensive: the server sends a Java record, and Jackson writes its unset
    * components as explicit nulls, while the browser omits those keys from the mint payload
    * entirely. A structural comparison (JSON.stringify, or === per key) would therefore never
    * match a pane pairing, and the indicator would never appear for one.
    */
   private sameEditorContext(a: EditorContext | null | undefined,
                             b: EditorContext | null | undefined): boolean {
      if(!a && !b) {
         return true;
      }

      if(!a || !b) {
         return false;
      }

      return a.kind === b.kind &&
         (a.assembly ?? null) === (b.assembly ?? null) &&
         (a.name ?? null) === (b.name ?? null) &&
         (a.table ?? null) === (b.table ?? null);
   }

   /** Whether the Disconnect button shows: the Composer toolbar's instance while connected. */
   get disconnectVisible(): boolean {
      return this.composerScope && !this.viewerMode && this.isConnected;
   }

   /**
    * Ends every agent connection to this Composer tab (Bug #83790). The displayed state is not
    * changed here: the server answers with the command that flips it, so the toolbar never shows
    * "disconnected" while the server still holds a pairing.
    */
   disconnectAgent(): void {
      this.composerClient?.disconnectAgent();
      this.code = null;
      this.connected = false;
      this.error = null;
   }

   onCopySuccess(): void {
      this.copied = true;
      setTimeout(() => {
         this.zone.run(() => {
            this.copied = false;
         });
      }, 2000);
   }

   onCopyError(): void {
      this.error = "Could not copy to clipboard — please copy the code manually.";
   }

   /**
    * Ends any pane-scoped session paired from this exact location. Called explicitly by the
    * script pane / formula editor that hosts this component from their own `ngOnDestroy`, so a
    * pane session dies with its editor -- a user who pairs then cancels or closes the dialog
    * does not leave a live write handle behind.
    *
    * A whole-sheet ("Connect to Claude" toolbar) mint has no `editorContext` and must never
    * reach this endpoint -- its session is TTL-only by design, so this is a no-op there.
    */
   detach(): void {
      // The context the session was MINTED with, not whatever the host's live getter says now --
      // see mintedEditorContext. Falls back to the current value only when nothing was ever
      // minted from this component.
      const context = this.mintedEditorContext ?? this.editorContext;

      if(!context || !this.socketConnection) {
         return;
      }

      this.socketConnection.whenConnected().pipe(take(1)).subscribe((conn: StompClientConnection) => {
         conn.send("/events/wiz/pairing/detach", {},
                   JSON.stringify({ editorContext: context }));
      });
   }

   /**
    * Fire-and-forget: ends this socket's viewer-mode sessions on {@code runtimeId}, the runtime
    * the viewer just left. The server binds it to the caller's own socket session and ignores any
    * identity in the payload. Viewer hosts only.
    */
   private detachViewer(runtimeId: string | null | undefined): void {
      if(!runtimeId || !this.socketConnection) {
         return;
      }

      this.socketConnection.whenConnected().pipe(take(1)).subscribe((conn: StompClientConnection) => {
         conn.send("/events/wiz/pairing/viewer-detach", {}, JSON.stringify({ runtimeId }));
      });
   }

   /**
    * Tells the server what the pane shows now, for the location the code was minted with (the one
    * the agent's session is bound to). Nothing to report until a code exists for a pane-scoped
    * mint, or when the host has no SQL/Script switch.
    */
   private reportPaneState(): void {
      const context = this.boundContext;

      if(this.sqlMode === undefined || !this.hasMinted || !context || !this.socketConnection) {
         return;
      }

      this.followFocusService.reportPaneState(
         this.runtimeId, this.socketConnection, context, this.sqlMode,
         this.aggregateMode === true, this.returnType);
   }

   ngOnDestroy(): void {
      this.cancelRequest();

      // Releases the outer whenConnected() wait itself, not just what it produces -- otherwise a
      // component destroyed before the socket connects still has its callback fire later and open
      // joinedSubscription on behalf of a component that is already gone.
      if(this.connectSubscription) {
         this.connectSubscription.unsubscribe();
         this.connectSubscription = null;
      }

      // The formula editor dialog creates and destroys this component repeatedly; a standing
      // subscription that outlives its component is a leak.
      if(this.joinedSubscription) {
         this.joinedSubscription.unsubscribe();
         this.joinedSubscription = null;
      }
   }
}
