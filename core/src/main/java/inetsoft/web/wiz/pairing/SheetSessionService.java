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
package inetsoft.web.wiz.pairing;

import inetsoft.web.wiz.script.PaneScopeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

@Service
public class SheetSessionService {
   private static final Logger LOG = LoggerFactory.getLogger(SheetSessionService.class);

   public static final long TTL_MILLIS = 2 * 60 * 60_000L;
   private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

   private final ConcurrentHashMap<String, JoinSession> sessions;

   /**
    * Follow Focus's stack storage -- keyed by {@code sessionToken}, holding the *previous*
    * {@code editorContext} values a session has been {@link #retarget}ed through, most recent on
    * top. An absent/empty deque means "nothing left to pop" -- {@link #popFocus} then leaves the
    * session exactly as it is, which is what makes an EXHAUSTED stack idempotent under repeated
    * pops, whatever the session's original scope happened to be (including a non-null one, for a
    * session that was itself opened already pane-scoped). {@code JoinSession} stays one flat
    * value, unaware this history exists.
    *
    * <p>Wrapped in {@link FocusFrame} rather than storing {@code EditorContext} directly:
    * {@link java.util.concurrent.ConcurrentLinkedDeque} refuses {@code null} elements, and the
    * FIRST retarget away from a whole-sheet session legitimately needs to push {@code null} (that
    * session's original, whole-sheet scope) -- {@code FocusFrame} is a non-null box around a
    * possibly-null value, exactly so "a frame exists, and it holds null" stays distinguishable
    * from "no frame exists at all".
    */
   private final ConcurrentHashMap<String, Deque<FocusFrame>> focusStacks;

   /**
    * What each open pane last reported about itself ({@link PaneState}), keyed by the browser
    * socket, the runtime and the pane's {@link EditorContext} as minted. Not keyed by session: the
    * browser reports a change the moment the user makes it, which can be before an agent has
    * joined, and it never holds the agent's session token. A session reads its own pane's entry
    * through {@link #paneStateOf}; an entry for a location the session has since been retargeted
    * away from is simply not the one that lookup finds.
    */
   private final ConcurrentHashMap<PaneKey, PaneState> paneStates;

   /**
    * Tombstones for {@link JoinSession.ConnectionMode#VIEWER} sessions that ended because their
    * page went away (socket closed, or the page re-opened its dashboard in a new runtime):
    * {@code sessionToken -> epoch millis it ended}. Lets the agent's next call be answered with
    * "the dashboard page was closed or reloaded, ask for a new code" instead of the generic
    * "invalid or expired session". In-memory like every other pairing map; swept by
    * {@link #evictExpired} once older than the session TTL (after which no token could have
    * resolved anyway).
    */
   private final ConcurrentHashMap<String, Long> viewerTombstones;

   /** What {@link #endedReason} answers for a viewer session that ended with its page. */
   public static final String VIEWER_CLOSED = "viewer-closed";

   /**
    * What {@link #endedReason} answers for a Composer session (Bug #82242) that ended because its
    * Composer browser tab was reloaded or closed.
    */
   public static final String COMPOSER_CLOSED = "composer-closed";

   /**
    * What {@link #endedReason} answers for a session the user ended with the Composer's
    * Disconnect button.
    */
   public static final String USER_DISCONNECTED = "user-disconnected";

   /** Why a session or code no longer works: the user disconnected the agent in the Composer. */
   public static final String USER_DISCONNECTED_TEXT =
      "The user ended the Composer pairing (Disconnect in the Composer toolbar), which ended " +
      "every agent connection to that Composer tab. The sheets and any unsaved edits are still " +
      "open in the Composer. Do not retry: ask the user to click the link icon in the Composer " +
      "toolbar for a new code and run connect_sheet with it.";

   /** What {@link #endedReason} answers for a Composer session whose agent stopped heartbeating. */
   public static final String AGENT_GONE = "agent-gone";

   /** What {@link #endedReason} answers for a Composer session whose idle TTL ran out. */
   public static final String COMPOSER_EXPIRED = "composer-expired";

   /** Why a session no longer works: its agent ended or stopped responding. */
   public static final String AGENT_GONE_TEXT =
      "The agent session that held this Composer pairing ended or stopped responding (no sign of " +
      "life for about 2 minutes), so the Composer ended the pairing and shows Connect AI again. " +
      "The sheets and any unsaved edits are still open in the Composer. Do not retry: ask the " +
      "user to click the link icon in the Composer toolbar for a new code and run connect_sheet " +
      "with it.";

   /** Why a session no longer works: the Composer pairing idled out. */
   public static final String COMPOSER_EXPIRED_TEXT =
      "The Composer pairing expired after two hours without use, so the Composer ended it. The " +
      "sheets and any unsaved edits are still open in the Composer. Do not retry: ask the user " +
      "to click the link icon in the Composer toolbar for a new code and run connect_sheet with it.";

   /**
    * How long a Composer agent may stay silent before its pairing is ended: the plugin's 30 s
    * heartbeat interval, three missed beats, plus a margin for a slow request.
    */
   public static final long COMPOSER_AGENT_SILENCE_MILLIS = 100_000L;

   /** How often {@link #evictClosedComposers} runs. */
   static final long COMPOSER_SWEEP_MILLIS = 10_000L;

   /**
    * The exception for a token that no longer resolves: the user-disconnected text when that is
    * why, otherwise {@code genericText}. Same kind either way, so the plugin's reaper still clears
    * the session.
    */
   public static PairingException notLive(SheetSessionService sessions, String token,
                                          String genericText)
   {
      String reason = sessions == null ? null : sessions.endedReason(token);

      if(USER_DISCONNECTED.equals(reason)) {
         return new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                     USER_DISCONNECTED_TEXT);
      }

      if(AGENT_GONE.equals(reason)) {
         return new PairingException(PairingException.Kind.SESSION_EXPIRED, AGENT_GONE_TEXT);
      }

      if(COMPOSER_EXPIRED.equals(reason)) {
         return new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                     COMPOSER_EXPIRED_TEXT);
      }

      return new PairingException(PairingException.Kind.SESSION_EXPIRED, genericText);
   }

   /**
    * How long a Composer session outlives its socket. A page that reconnects re-points the
    * session within this window ({@link #rebindComposer}); a reload or a closed tab never does, so
    * the session ends once it elapses. The old socket's disconnect can be processed before or
    * after the new connection's rebind, which is why this is a grace and not an immediate end.
    */
   public static final long COMPOSER_GRACE_MILLIS = 30_000L;

   /**
    * Server-only facts about each live Composer session, keyed by token: the page's own tab id,
    * the browser principal sheets are opened as, and every socket id the page has used (the
    * mint's and each reconnect's), so the tab's open sheets can still be found by the socket id a
    * runtime was stamped with before a reconnect. Removed with the session.
    */
   private final ConcurrentHashMap<String, ComposerInfo> composerInfos;

   /** Composer sessions whose socket closed, keyed by token: when it closed. Cleared by a rebind. */
   private final ConcurrentHashMap<String, Long> composerDisconnectedAt;

   /** Like {@link #viewerTombstones}, for Composer sessions that ended with their tab. */
   private final ConcurrentHashMap<String, Long> composerTombstones;

   /**
    * Like {@link #viewerTombstones}, for Composer sessions and the tab's sheet sessions that the
    * user ended with the Composer's Disconnect button.
    */
   private final ConcurrentHashMap<String, Long> userDisconnectTombstones;

   /**
    * When the agent behind each Composer session last sent a heartbeat ({@link #heartbeatComposer}),
    * keyed by token. An entry exists only for a session its agent has heartbeated at least once,
    * which is what arms the silence sweep: an older plugin never heartbeats, is never armed and so
    * is never ended for silence. Removed with the session.
    */
   private final ConcurrentHashMap<String, Long> composerLastSeen;

   /**
    * Composer sessions that ended because their agent went silent or their idle TTL ran out:
    * {@code token -> reason and when}. Like {@link #viewerTombstones}, so the agent's next call
    * is told why.
    */
   private final ConcurrentHashMap<String, EndedComposer> composerEndedTombstones;

   /** When {@link #evictClosedComposers} last ran, for its clock-jump guard; 0 before the first run. */
   private volatile long lastComposerSweep;

   private record EndedComposer(String reason, long endedAt) {}

   private record ComposerInfo(String tabId, Principal browser, Set<String> socketIds) {}

   private record PaneKey(String socketSessionId, String runtimeId, EditorContext editorContext) {}

   /** Non-null wrapper around a possibly-null {@code editorContext} -- see {@link #focusStacks}. */
   private record FocusFrame(EditorContext editorContext) {}

   private final SecureRandom random = new SecureRandom();
   private final LongSupplier clock;

   /**
    * The {@link SheetPairingService} whose {@code validateEditorContext} {@link #retarget}
    * reuses before moving a live session's target -- a retarget to a location the runtime
    * doesn't actually have must fail the same way a mint to one does today.
    */
   private final SheetPairingService pairing;

   /**
    * Notifies the Composer tab bar of session-ended events from {@link #evictExpired},
    * {@link #socketClosed}, and {@link #detach(String, EditorContext)} -- see those methods'
    * javadoc. {@code null} on every back-compat/test constructor below (guarded at each call
    * site): those fixtures do not exercise this feature, so they simply never broadcast, which
    * is correct -- not a degraded production path.
    */
   private final SheetAgentBroadcastService broadcast;

   /** Production constructor -- Spring injects the real, runtime-validating SheetPairingService. */
   @Autowired
   public SheetSessionService(SheetPairingService pairing, SheetAgentBroadcastService broadcast) {
      this.clock = System::currentTimeMillis;
      this.pairing = pairing;
      this.broadcast = broadcast;
      this.sessions = new ConcurrentHashMap<>();
      this.focusStacks = new ConcurrentHashMap<>();
      this.paneStates = new ConcurrentHashMap<>();
      this.viewerTombstones = new ConcurrentHashMap<>();
      this.composerInfos = new ConcurrentHashMap<>();
      this.composerDisconnectedAt = new ConcurrentHashMap<>();
      this.composerTombstones = new ConcurrentHashMap<>();
      this.userDisconnectTombstones = new ConcurrentHashMap<>();
      this.composerLastSeen = new ConcurrentHashMap<>();
      this.composerEndedTombstones = new ConcurrentHashMap<>();
   }

   /**
    * Back-compat/convenience constructor: builds its own {@link SheetPairingService} using ITS
    * OWN back-compat constructor, which validates against no configured runtime (mirrors
    * {@code SheetPairingService()}'s own javadoc). Fine for the wide set of existing tests that
    * construct a bare {@code new SheetSessionService()} and never exercise {@link #retarget}'s
    * validation branch; retarget on one of these simply refuses any editorContext naming a real
    * assembly, exactly like an unconfigured mint would.
    */
   public SheetSessionService() { this(System::currentTimeMillis, new SheetPairingService()); }

   SheetSessionService(LongSupplier clock) { this(clock, new SheetPairingService()); }

   SheetSessionService(LongSupplier clock, SheetPairingService pairing) {
      this.clock = clock;
      this.pairing = pairing;
      this.broadcast = null;
      this.sessions = new ConcurrentHashMap<>();
      this.focusStacks = new ConcurrentHashMap<>();
      this.paneStates = new ConcurrentHashMap<>();
      this.viewerTombstones = new ConcurrentHashMap<>();
      this.composerInfos = new ConcurrentHashMap<>();
      this.composerDisconnectedAt = new ConcurrentHashMap<>();
      this.composerTombstones = new ConcurrentHashMap<>();
      this.userDisconnectTombstones = new ConcurrentHashMap<>();
      this.composerLastSeen = new ConcurrentHashMap<>();
      this.composerEndedTombstones = new ConcurrentHashMap<>();
   }

   /** Test-only constructor: exercises the {@link #broadcast} call sites without needing the
    *  full production constructor's {@link SheetPairingService} wiring. */
   SheetSessionService(LongSupplier clock, SheetAgentBroadcastService broadcast) {
      this.clock = clock;
      this.pairing = new SheetPairingService();
      this.broadcast = broadcast;
      this.sessions = new ConcurrentHashMap<>();
      this.focusStacks = new ConcurrentHashMap<>();
      this.paneStates = new ConcurrentHashMap<>();
      this.viewerTombstones = new ConcurrentHashMap<>();
      this.composerInfos = new ConcurrentHashMap<>();
      this.composerDisconnectedAt = new ConcurrentHashMap<>();
      this.composerTombstones = new ConcurrentHashMap<>();
      this.userDisconnectTombstones = new ConcurrentHashMap<>();
      this.composerLastSeen = new ConcurrentHashMap<>();
      this.composerEndedTombstones = new ConcurrentHashMap<>();
   }

   /** Test constructor: shares the sessions map (and focus stacks) of an existing service with a
    *  different clock. */
   SheetSessionService(LongSupplier clock, SheetSessionService source) {
      this.clock = clock;
      this.pairing = source.pairing;
      this.broadcast = source.broadcast;
      this.sessions = source.sessions;
      this.focusStacks = source.focusStacks;
      this.paneStates = source.paneStates;
      this.viewerTombstones = source.viewerTombstones;
      this.composerInfos = source.composerInfos;
      this.composerDisconnectedAt = source.composerDisconnectedAt;
      this.composerTombstones = source.composerTombstones;
      this.userDisconnectTombstones = source.userDisconnectTombstones;
      this.composerLastSeen = source.composerLastSeen;
      this.composerEndedTombstones = source.composerEndedTombstones;
   }

   public JoinSession open(String runtimeId, String ownerIdentity, SheetType sheetType,
                           String socketSessionId, String socketUserName,
                           EditorContext editorContext)
   {
      return open(runtimeId, ownerIdentity, sheetType, socketSessionId, socketUserName,
                  editorContext, JoinSession.ConnectionMode.PAIRED);
   }

   /**
    * Opens a session in an explicit {@link JoinSession.ConnectionMode}. Only
    * {@link SheetJoinService#join} passes {@code VIEWER}, and it derives that from the runtime
    * itself -- never from anything a client sent. The 6-arg overload above stays {@code PAIRED}
    * so every opener that mints a design session behaves exactly as before.
    */
   public JoinSession open(String runtimeId, String ownerIdentity, SheetType sheetType,
                           String socketSessionId, String socketUserName,
                           EditorContext editorContext, JoinSession.ConnectionMode mode)
   {
      String token = newToken();
      JoinSession s = new JoinSession(token, runtimeId, ownerIdentity, sheetType,
                                      clock.getAsLong(), TTL_MILLIS,
                                      mode == null ? JoinSession.ConnectionMode.PAIRED : mode,
                                      socketSessionId, socketUserName, editorContext);
      sessions.put(token, s);
      return s;
   }

   /**
    * Opens a Composer session (Bug #82242): bound to the owner and the Composer tab's socket, to
    * no runtime. Its {@code runtimeId} is the sentinel the grant carried and never changes, so it
    * matches no runtime-keyed lookup here. Only {@link #resolveActing} and the Composer-only
    * methods below ever return it; {@link #resolve} and {@link #peek} do not, so no sheet endpoint
    * can act on a Composer token.
    *
    * @param tabId   the page's own id, used to re-point the session after a reconnect
    * @param browser the browser principal sheets opened through this session are opened as
    */
   public JoinSession openComposer(String runtimeId, String ownerIdentity, String socketSessionId,
                                   String socketUserName, String tabId, Principal browser)
   {
      String token = newToken();
      JoinSession s = new JoinSession(token, runtimeId, ownerIdentity, SheetType.COMPOSER,
                                      clock.getAsLong(), TTL_MILLIS,
                                      JoinSession.ConnectionMode.PAIRED, socketSessionId,
                                      socketUserName, null);
      Set<String> socketIds = ConcurrentHashMap.newKeySet();
      socketIds.add(socketSessionId);
      composerInfos.put(token, new ComposerInfo(tabId, browser, socketIds));
      sessions.put(token, s);
      return s;
   }

   /** Whether {@code s} is a Composer session rather than a sheet session. */
   public static boolean isComposer(JoinSession s) {
      return s != null && s.sheetType() == SheetType.COMPOSER;
   }

   /**
    * Returns the session (TTL refreshed) iff present, unexpired, owned by agentIdentity and a
    * SHEET session; else null. A Composer session is never returned here: every sheet endpoint
    * resolves through this, and a Composer token names no sheet. See {@link #resolveActing}.
    */
   public JoinSession resolve(String token, String agentIdentity) {
      return resolve(token, agentIdentity, false);
   }

   /**
    * {@link #resolve} that also accepts a Composer session, for the callers that only need a
    * session's browser connection and owner: opening, creating and attaching a sheet. A Composer
    * session whose socket has been gone longer than {@link #COMPOSER_GRACE_MILLIS} is ended here
    * and answers {@code null} with {@link #endedReason} {@link #COMPOSER_CLOSED}.
    */
   public JoinSession resolveActing(String token, String agentIdentity) {
      return resolve(token, agentIdentity, true);
   }

   private JoinSession resolve(String token, String agentIdentity, boolean allowComposer) {
      if (token == null) return null;
      JoinSession s = sessions.get(token);
      if (s == null || s.isExpired(clock.getAsLong()) || !s.ownerIdentity().equals(agentIdentity)) return null;
      if (isComposer(s) && (!allowComposer || endComposerIfGone(s))) return null;
      // Full 11-arg canonical constructor, NOT the 10-arg back-compat overload -- that overload
      // defaults followFocusEnabled to false, which would silently un-opt-in every session on
      // its very next refresh. Must carry s.followFocusEnabled() through explicitly.
      JoinSession refreshed = new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(),
                                              s.sheetType(), clock.getAsLong(), s.ttlMillis(),
                                              s.connectionMode(), s.socketSessionId(),
                                              s.socketUserName(), s.editorContext(),
                                              s.followFocusEnabled());

      // Compare-and-set, not put: a concurrent rebind (rebindComposer/rebindSocket) or end of
      // this session must not be undone by a refresh based on the value read above (Bug #82242).
      // When the entry changed meanwhile, the current one is answered, re-checked like above.
      if(sessions.replace(token, s, refreshed)) {
         return refreshed;
      }

      JoinSession current = sessions.get(token);

      if(current == null || current.isExpired(clock.getAsLong()) ||
         !current.ownerIdentity().equals(agentIdentity) || isComposer(current) && !allowComposer)
      {
         return null;
      }

      return current;
   }

   /**
    * Like {@link #resolve} but does not refresh the TTL: returns the session iff present,
    * unexpired and owned by agentIdentity, else null. For callers that must not extend the
    * session's lifetime (the keep-alive).
    */
   public JoinSession peek(String token, String agentIdentity) {
      if (token == null) return null;
      JoinSession s = sessions.get(token);
      if (s == null || isComposer(s) || s.isExpired(clock.getAsLong()) || !s.ownerIdentity().equals(agentIdentity)) return null;
      return s;
   }

   /**
    * The Composer session {@code token} names, if it is live and owned by {@code agentIdentity};
    * else {@code null}. Does not refresh the TTL. Ends a session whose socket outlived its grace,
    * like {@link #resolveActing}.
    */
   public JoinSession peekComposer(String token, String agentIdentity) {
      if (token == null) return null;
      JoinSession s = sessions.get(token);
      if (!isComposer(s) || s.isExpired(clock.getAsLong()) || !s.ownerIdentity().equals(agentIdentity)) return null;
      return endComposerIfGone(s) ? null : s;
   }

   /**
    * Whether the Composer session {@code token} has lost its socket and is waiting out its grace
    * (a reconnect may still re-point it). {@code false} for any other token.
    */
   public boolean isComposerDisconnected(String token) {
      return token != null && composerDisconnectedAt.containsKey(token);
   }

   /** The browser principal of Composer session {@code token}, or {@code null}. */
   public Principal composerBrowser(String token) {
      ComposerInfo info = token == null ? null : composerInfos.get(token);
      return info == null ? null : info.browser();
   }

   /**
    * Every socket id the page of Composer session {@code token} has used (the mint's and each
    * reconnect's); empty for any other token.
    */
   public Set<String> composerSocketIds(String token) {
      ComposerInfo info = token == null ? null : composerInfos.get(token);
      return info == null ? Set.of() : Set.copyOf(info.socketIds());
   }

   /**
    * Whether a live Composer session other than {@code exceptToken} is bound to
    * {@code socketSessionId}: the tab stays shown as connected while one is.
    */
   public boolean hasComposerSessionOn(String socketSessionId, String exceptToken) {
      if(socketSessionId == null) {
         return false;
      }

      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         if(isComposer(s) && !s.isExpired(now) && !s.sessionToken().equals(exceptToken) &&
            socketSessionId.equals(s.socketSessionId()))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Ends {@code s}, a Composer session, if its socket closed more than
    * {@link #COMPOSER_GRACE_MILLIS} ago, leaving a {@link #COMPOSER_CLOSED} tombstone.
    *
    * @return whether it ended
    */
   private boolean endComposerIfGone(JoinSession s) {
      Long closedAt = composerDisconnectedAt.get(s.sessionToken());

      if(closedAt == null || clock.getAsLong() - closedAt < COMPOSER_GRACE_MILLIS) {
         return false;
      }

      List<JoinSession> ended =
         removeSessionsIf(x -> x.sessionToken().equals(s.sessionToken()));
      tombstoneComposerSessions(ended);
      notifyAgentInactive(ended);
      return true;
   }

   /**
    * Ends the Composer sessions that no longer have an agent or a tab: those whose socket has been
    * gone longer than its grace, whose idle TTL ran out, or whose agent has stopped heartbeating
    * for {@link #COMPOSER_AGENT_SILENCE_MILLIS}. Every one ends through {@link #removeSessionsIf}
    * and {@link #notifyAgentInactive}, so the tab flips to Connect AI by push, and stays connected
    * while another agent's Composer session remains on its socket. Only Composer sessions are
    * considered: pane-scoped and sheet sessions, and the open sheets, are never touched.
    *
    * <p>The silence check only covers a session its agent has heartbeated at least once (an older
    * plugin never does). A pass that runs far later than its period (the server was paused, the
    * machine suspended) re-arms every heartbeat instead of judging them, since every agent would
    * look silent at once.
    */
   @Scheduled(fixedDelay = COMPOSER_SWEEP_MILLIS)
   void evictClosedComposers() {
      long now = clock.getAsLong();
      long previous = lastComposerSweep;
      lastComposerSweep = now;
      composerLastSeen.keySet().removeIf(t -> !sessions.containsKey(t));

      if(previous != 0 && now - previous > 2 * COMPOSER_SWEEP_MILLIS) {
         composerLastSeen.replaceAll((t, seen) -> now);
      }

      List<JoinSession> closed = removeSessionsIf(s -> {
         Long closedAt = composerDisconnectedAt.get(s.sessionToken());
         return isComposer(s) && closedAt != null && now - closedAt >= COMPOSER_GRACE_MILLIS;
      });
      tombstoneComposerSessions(closed);
      List<JoinSession> expired = removeSessionsIf(s -> isComposer(s) && s.isExpired(now));
      tombstoneComposerEnded(expired, COMPOSER_EXPIRED);
      List<JoinSession> silent = removeSessionsIf(s -> {
         Long seen = composerLastSeen.get(s.sessionToken());
         return isComposer(s) && seen != null &&
            !composerDisconnectedAt.containsKey(s.sessionToken()) &&
            now - seen >= COMPOSER_AGENT_SILENCE_MILLIS;
      });
      tombstoneComposerEnded(silent, AGENT_GONE);

      List<JoinSession> ended = new ArrayList<>(closed);
      ended.addAll(expired);
      ended.addAll(silent);
      notifyAgentInactive(ended);
   }

   private void tombstoneComposerEnded(List<JoinSession> ended, String reason) {
      long now = clock.getAsLong();

      for(JoinSession s : ended) {
         composerEndedTombstones.put(s.sessionToken(), new EndedComposer(reason, now));
      }
   }

   private void tombstoneComposerSessions(List<JoinSession> ended) {
      long now = clock.getAsLong();

      for(JoinSession s : ended) {
         if(isComposer(s)) {
            composerTombstones.put(s.sessionToken(), now);
         }
      }
   }

   /**
    * Points every Composer session {@code ownerIdentity} holds for the page {@code tabId} at the
    * page's new socket, after that page reconnected (Bug #82242), and lifts the end the old
    * socket's disconnect scheduled. A reload makes a new page with a new tab id, so it never
    * matches and its sessions end with their grace. The {@code runtimeId} sentinel is kept.
    *
    * @return the sessions that were re-pointed
    */
   public List<JoinSession> rebindComposer(String ownerIdentity, String tabId,
                                           String socketSessionId, String socketUserName)
   {
      List<JoinSession> rebound = new ArrayList<>();

      if(ownerIdentity == null || tabId == null || tabId.isBlank() || socketSessionId == null) {
         return rebound;
      }

      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         ComposerInfo info = composerInfos.get(s.sessionToken());

         if(!isComposer(s) || info == null || s.isExpired(now) ||
            !ownerIdentity.equals(s.ownerIdentity()) || !tabId.equals(info.tabId()))
         {
            continue;
         }

         JoinSession updated = new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(),
                                               s.sheetType(), s.lastAccess(), s.ttlMillis(),
                                               s.connectionMode(), socketSessionId,
                                               socketUserName, s.editorContext(),
                                               s.followFocusEnabled());

         if(sessions.replace(s.sessionToken(), s, updated)) {
            info.socketIds().add(socketSessionId);
            composerDisconnectedAt.remove(s.sessionToken());
            rebound.add(updated);
         }
      }

      return rebound;
   }

   /**
    * Records that the agent behind Composer session {@code token} is alive (the plugin's
    * heartbeat), arming the silence sweep for it. Does not touch the session's idle TTL.
    *
    * @return whether the session is a live Composer session of the agent; {@code false} records
    *         nothing
    */
   public boolean heartbeatComposer(String token, String agentIdentity) {
      if(peekComposer(token, agentIdentity) == null) {
         return false;
      }

      composerLastSeen.put(token, clock.getAsLong());

      // the session may have ended between the check and the put; do not leave an orphan entry
      if(!sessions.containsKey(token)) {
         composerLastSeen.remove(token);
         return false;
      }

      return true;
   }

   /**
    * Refreshes a Composer session's idle TTL (the agent's keep-alive). A Composer session ends
    * with its tab, so keeping it from idling out while the agent is running is intended.
    *
    * @return the session, or {@code null} when it is not a live Composer session of the agent
    */
   public JoinSession touchComposer(String token, String agentIdentity) {
      JoinSession s = peekComposer(token, agentIdentity);

      if(s == null) {
         return null;
      }

      JoinSession refreshed = new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(),
                                              s.sheetType(), clock.getAsLong(), s.ttlMillis(),
                                              s.connectionMode(), s.socketSessionId(),
                                              s.socketUserName(), s.editorContext(),
                                              s.followFocusEnabled());
      return sessions.replace(token, s, refreshed) ? refreshed : s;
   }

   public void close(String token) {
      if(token != null) {
         sessions.remove(token);
         focusStacks.remove(token);
         composerInfos.remove(token);
         composerDisconnectedAt.remove(token);
         composerLastSeen.remove(token);
      }
   }

   /**
    * Whether {@code token} still names a live (present, unexpired) session -- regardless of
    * owner. For internal cleanup use only (see {@code LayoutSessionService}'s own scheduled
    * sweep, which has no {@code Principal} to check against and no need for one: it is deciding
    * whether to free a resource, not authorizing an action). NOT an authorization check --
    * callers that need to verify the caller actually owns the session must still use
    * {@link #resolve}.
    */
   public boolean isLive(String token) {
      if(token == null) {
         return false;
      }

      JoinSession s = sessions.get(token);
      return s != null && !s.isExpired(clock.getAsLong()) && !composerDisconnectedAt.containsKey(token);
   }

   /**
    * Ends every pane-scoped session bound to {@code socketSessionId} -- called when that
    * WebSocket session disconnects (crash, network drop, or a killed tab; see
    * {@code SheetSessionSocketCleanup}). A pane-scoped session (nullable
    * {@link JoinSession#editorContext()} non-null) is meant to live only "while a script pane
    * is active"; once its socket is gone, that is no longer knowable to be true, so it is
    * expired immediately rather than given a reconnect grace period. A user who legitimately
    * blips and reconnects just re-pairs -- cheap, one click -- versus leaving a live write
    * handle open for an unknown gap, which is the exact hole this task exists to close.
    *
    * <p>Whole-sheet (editorContext == null) <b>design</b> sessions are deliberately left
    * untouched here -- they keep today's TTL-only lifetime so a toolbar-paired user does not lose
    * their session to a transient socket blip. This is the regression this method must never
    * cause.
    *
    * <p>The one exception is a whole-sheet {@link JoinSession.ConnectionMode#VIEWER} session: it
    * is bound to a portal Viewer page, and a viewer reload opens a NEW runtime, so the old
    * session would otherwise keep reading (and keep-alive-ing) a runtime the user no longer sees.
    * It ends with its socket and leaves a tombstone ({@link #endedReason}) so the agent's next
    * call is told why. A page that reconnects re-points its sessions first
    * ({@link #rebindSocket}), so a blip the page recovers from does not reach this branch.
    */
   public void socketClosed(String socketSessionId) {
      if(socketSessionId == null) return;
      paneStates.keySet().removeIf(k -> socketSessionId.equals(k.socketSessionId()));
      List<JoinSession> ended = removeSessionsIf(
         s -> socketSessionId.equals(s.socketSessionId()) &&
              (s.editorContext() != null || isViewerSession(s)));
      tombstoneViewerSessions(ended);
      notifyAgentInactive(ended);

      // A Composer session (Bug #82242) ends with its tab, but not on the spot: a page that
      // reconnects re-points it (rebindComposer) within COMPOSER_GRACE_MILLIS.
      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         if(isComposer(s) && socketSessionId.equals(s.socketSessionId())) {
            composerDisconnectedAt.putIfAbsent(s.sessionToken(), now);
         }
      }
   }

   /**
    * Ends every {@link JoinSession.ConnectionMode#VIEWER} session bound to BOTH
    * {@code socketSessionId} and {@code runtimeId} -- the browser's own "this runtime is no longer
    * what I am showing" message (the same page re-opened its dashboard in a new runtime on the
    * same socket, so the socket never closed). {@code socketSessionId} is the caller's own, from
    * the STOMP accessor, never from a payload: a page can only end sessions that were minted
    * from its own connection. Design ({@code PAIRED}) sessions are never touched.
    *
    * @return the sessions that ended, empty when none matched
    */
   public List<JoinSession> endViewerSessions(String socketSessionId, String runtimeId) {
      if(socketSessionId == null || runtimeId == null) {
         return List.of();
      }

      List<JoinSession> ended = removeSessionsIf(
         s -> isViewerSession(s) && socketSessionId.equals(s.socketSessionId()) &&
              runtimeId.equals(s.runtimeId()));
      tombstoneViewerSessions(ended);
      notifyAgentInactive(ended);
      return ended;
   }

   /**
    * Why {@code token} no longer resolves, when it is known: {@link #VIEWER_CLOSED} for a viewer
    * session that ended with its page, otherwise {@code null} (unknown, expired, or closed
    * through the ordinary detach). Not an authorization check and it reveals only the reason
    * text, never anything about the sheet; the token is a 24-character random secret.
    */
   public String endedReason(String token) {
      if(token == null) {
         return null;
      }

      if(userDisconnectTombstones.containsKey(token)) {
         return USER_DISCONNECTED;
      }

      if(viewerTombstones.containsKey(token)) {
         return VIEWER_CLOSED;
      }

      EndedComposer ended = composerEndedTombstones.get(token);

      if(ended != null) {
         return ended.reason();
      }

      return composerTombstones.containsKey(token) ? COMPOSER_CLOSED : null;
   }

   /**
    * The Composer's Disconnect button: ends every agent connection to the page {@code tabId} of
    * {@code owner}. That is the owner's Composer sessions of the tab and the whole-sheet design
    * sessions bound to any socket the tab has used, so an agent that opened or attached sheets
    * through the Composer loses them too. Pane-scoped and viewer sessions are left alone (they
    * end with their own page or pane), as are the sheets themselves and their unsaved edits.
    * {@code tabId} comes from the page and is only matched against {@code owner}'s sessions;
    * {@code socketSessionId} is the accessor's own.
    *
    * @return the sessions that ended, each tombstoned with {@link #USER_DISCONNECTED}
    */
   public List<JoinSession> endAgentSessionsOfTab(String owner, String tabId,
                                                  String socketSessionId)
   {
      if(owner == null || socketSessionId == null) {
         return List.of();
      }

      // before removal: removeSessionsIf clears composerInfos
      Set<String> tabSockets = new HashSet<>();
      tabSockets.add(socketSessionId);
      Set<String> tabTokens = new HashSet<>();

      for(JoinSession s : sessions.values()) {
         ComposerInfo info = composerInfos.get(s.sessionToken());

         if(isComposer(s) && owner.equals(s.ownerIdentity()) &&
            (info != null && tabId != null && tabId.equals(info.tabId()) ||
             socketSessionId.equals(s.socketSessionId())))
         {
            tabTokens.add(s.sessionToken());
            if(s.socketSessionId() != null) {
               tabSockets.add(s.socketSessionId());
            }

            if(info != null) {
               tabSockets.addAll(info.socketIds());
            }
         }
      }

      List<JoinSession> ended = removeSessionsIf(s -> owner.equals(s.ownerIdentity()) &&
         (tabTokens.contains(s.sessionToken()) ||
          (s.sheetType() == SheetType.VIEWSHEET || s.sheetType() == SheetType.WORKSHEET) &&
          s.connectionMode() == JoinSession.ConnectionMode.PAIRED &&
          s.editorContext() == null && tabSockets.contains(s.socketSessionId())));
      long now = clock.getAsLong();

      for(JoinSession s : ended) {
         userDisconnectTombstones.put(s.sessionToken(), now);
      }

      notifyAgentInactive(ended);
      return ended;
   }

   private static boolean isViewerSession(JoinSession s) {
      return s.connectionMode() == JoinSession.ConnectionMode.VIEWER;
   }

   private void tombstoneViewerSessions(List<JoinSession> ended) {
      long now = clock.getAsLong();

      for(JoinSession s : ended) {
         if(isViewerSession(s)) {
            viewerTombstones.put(s.sessionToken(), now);
         }
      }
   }

   /**
    * Points every whole-sheet session that {@code ownerIdentity} holds on {@code runtimeId} at the
    * browser's new websocket session, after that browser reconnected and so lost the id the
    * session was minted with (see {@link SheetJoinService#rebindSocket}).
    *
    * <p>Pane-scoped sessions (non-null {@link JoinSession#editorContext()}) are left alone on
    * purpose: {@link #socketClosed} ends them when their socket goes away, matching on the socket
    * id they were minted with, and the old socket's disconnect can be processed after the new
    * connection's rebind. Rewriting their id here would let one survive the very drop that is
    * meant to end it.
    *
    * @return the sessions that were re-pointed, empty when the owner holds none on the runtime
    */
   List<JoinSession> rebindSocket(String runtimeId, String ownerIdentity, String socketSessionId,
                                  String socketUserName)
   {
      List<JoinSession> rebound = new ArrayList<>();

      if(runtimeId == null || ownerIdentity == null || socketSessionId == null) {
         return rebound;
      }

      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         if(s.editorContext() != null || s.isExpired(now) ||
            !runtimeId.equals(s.runtimeId()) || !ownerIdentity.equals(s.ownerIdentity()))
         {
            continue;
         }

         JoinSession updated = new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(),
                                               s.sheetType(), s.lastAccess(), s.ttlMillis(),
                                               s.connectionMode(), socketSessionId,
                                               socketUserName, s.editorContext(),
                                               s.followFocusEnabled());

         if(sessions.replace(s.sessionToken(), s, updated)) {
            rebound.add(updated);
         }
      }

      return rebound;
   }

   /**
    * Ends the pane-scoped session(s) bound to {@code socketSessionId} and to the dialog
    * {@code editorContext} names, if any -- called explicitly when the script pane or formula
    * editor that produced it is destroyed (its dialog closed or cancelled). Scoped to that
    * location, not just the socket, so closing one pane does not end a session paired from a
    * different pane/dialog still open on the same browser socket.
    *
    * <p>"That location" is the exact {@code editorContext} OR a dialog sibling of it
    * ({@link PaneScopeService#areDialogSiblings}: Script/onClick of the same assembly, or
    * onInit/onRefresh): the dialog detaches with the context it minted, and a session the user
    * has since moved with {@link #switchWithinDialog} sits on the sibling. Matching only the
    * minted context would leave that session live after its dialog closed (Bug #81676).
    *
    * <p>Distinct from {@link #socketClosed}, which reacts to the transport itself going away
    * (crash/network drop) rather than a deliberate, in-app close.
    */
   public void detach(String socketSessionId, EditorContext editorContext) {
      if(socketSessionId == null || editorContext == null) return;
      paneStates.keySet().removeIf(k -> sameDialogLocation(editorContext, k.editorContext()) &&
                                        socketSessionId.equals(k.socketSessionId()));
      List<JoinSession> ended = removeSessionsIf(
         s -> sameDialogLocation(editorContext, s.editorContext()) &&
              socketSessionId.equals(s.socketSessionId()));
      notifyAgentInactive(ended);
   }

   /**
    * Records what the pane at {@code editorContext}, open on this browser socket and runtime,
    * currently shows -- sent when the user changes it (the calculated field formula dialog's
    * SQL/Script switch) and again when a code is minted, so a session that joins later reads the
    * current value. The latest report replaces the previous one. Ignored when any key part is
    * missing.
    *
    * <p>The state only changes what {@link #paneStateOf} answers for sessions of this same socket,
    * runtime and location, which in turn only changes the guidance {@code get_pane_context}
    * returns; it grants nothing and writes nothing.
    */
   public void setPaneState(String socketSessionId, String runtimeId, EditorContext editorContext,
                            PaneState state)
   {
      if(socketSessionId == null || runtimeId == null || editorContext == null || state == null) {
         return;
      }

      paneStates.put(new PaneKey(socketSessionId, runtimeId, editorContext), state);
   }

   /**
    * What the pane {@code session} is bound to last reported about itself, or
    * {@link PaneState#DEFAULT} when it never reported one (or the session is whole-sheet).
    */
   public PaneState paneStateOf(JoinSession session) {
      if(session == null || session.editorContext() == null) {
         return PaneState.DEFAULT;
      }

      return paneStates.getOrDefault(
         new PaneKey(session.socketSessionId(), session.runtimeId(), session.editorContext()),
         PaneState.DEFAULT);
   }

   /**
    * Returns an unexpired session of {@code sheetType} owned by {@code ownerIdentity}, or null if
    * none is held.
    *
    * <p>Used to refuse silently replacing a session the user may be editing -- e.g.
    * {@code open_base_worksheet} refusing to open a second worksheet runtime out from under one
    * already paired, naming its runtime id instead of ending it with a success response.
    */
   public JoinSession findOpen(String ownerIdentity, SheetType sheetType) {
      if(ownerIdentity == null) {
         return null;
      }

      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         if(!s.isExpired(now) && s.sheetType() == sheetType &&
            ownerIdentity.equals(s.ownerIdentity()))
         {
            return s;
         }
      }

      return null;
   }

   /**
    * Returns every unexpired session bound to {@code runtimeId}, across every owner and token --
    * advisory only (PSM-001 Change B), used to warn a joining agent when it has landed on a
    * document someone (possibly the same agent, via a different session) already has open. Unlike
    * {@link #findOpen}, which is scoped to one {@code (ownerIdentity, sheetType)} and used to
    * refuse a silent replace, this scans by runtime alone and is never a refusal ground -- it
    * exists purely to report a count.
    *
    * <p>Self-inclusive by construction: called from {@link SheetJoinService#join} right after
    * {@link #open} has already put the new session into {@link #sessions}, so a solo join returns
    * a list of size 1, not 0 -- there is no separate "am I the only one" branch to keep in sync.
    */
   public List<JoinSession> findAllOnRuntime(String runtimeId) {
      if(runtimeId == null) {
         return List.of();
      }

      long now = clock.getAsLong();
      List<JoinSession> result = new ArrayList<>();

      for(JoinSession s : sessions.values()) {
         if(!s.isExpired(now) && runtimeId.equals(s.runtimeId())) {
            result.add(s);
         }
      }

      return result;
   }

   /**
    * Returns the unexpired session bound to both {@code socketSessionId} and {@code runtimeId},
    * or {@code null} if none is held.
    *
    * <p>The browser-known identity Follow Focus retargets by (see the plan's "Design refinement"
    * section): the browser never holds the agent's own {@code sessionToken} -- only the agent
    * that joined does -- so a client-driven retarget/pop/toggle has to address a session by what
    * the browser DOES know: {@code socketSessionId} (server-derived from the STOMP session,
    * unspoofable by the client) plus {@code runtimeId} (the sheet it is editing). Sibling to
    * {@link #findOpen}, which keys on {@code (ownerIdentity, sheetType)} instead -- a different
    * lookup, not an overload of that one into ambiguity.
    */
   public JoinSession findBySocketAndRuntime(String socketSessionId, String runtimeId) {
      if(socketSessionId == null || runtimeId == null) {
         return null;
      }

      long now = clock.getAsLong();

      for(JoinSession s : sessions.values()) {
         if(!s.isExpired(now) && runtimeId.equals(s.runtimeId()) &&
            socketSessionId.equals(s.socketSessionId()))
         {
            return s;
         }
      }

      return null;
   }

   /**
    * Turns Follow Focus on or off for the session bound to {@code (socketSessionId, runtimeId)}.
    * This is the server-side half of "explicit" (see the design doc): {@link #retarget} refuses
    * to move a session's target while this is {@code false}, independent of whatever the
    * Angular UI shows -- even a compromised or buggy browser tab cannot retarget a session that
    * never had Follow Focus turned on for it.
    *
    * <p>A no-op (returns {@code null}, touches nothing) if no session matches -- mirroring
    * {@link #detach}'s silent-no-op shape for a non-matching case, since the caller (the STOMP
    * toggle endpoint) is fire-and-forget with no reply to report a refusal on.
    */
   public JoinSession setFollowFocus(String socketSessionId, String runtimeId, boolean enabled) {
      JoinSession session = findBySocketAndRuntime(socketSessionId, runtimeId);

      if(session == null) {
         return null;
      }

      JoinSession updated = withFollowFocusEnabled(session, enabled);
      sessions.put(session.sessionToken(), updated);
      return updated;
   }

   /**
    * Retargets an opted-in session's {@code editorContext} in place, keyed by
    * {@code (socketSessionId, runtimeId)} -- see {@link #findBySocketAndRuntime}. This is the
    * mechanism that removes per-pane re-pairing friction: the session's {@code sessionToken}
    * never changes, so the agent's very next tool call against that SAME token simply resolves
    * against the new target, with no {@code connect_sheet} and no action on the agent side at
    * all (the Phase 1 exit criterion).
    *
    * <p>Refuses, named, rather than silently no-opping, and touches nothing on any refusal:
    * <ul>
    *   <li>no session matches {@code (socketSessionId, runtimeId)};</li>
    *   <li>the matched session has never had Follow Focus enabled ({@link #setFollowFocus}) --
    *       the server-side half of "explicit and visible" this whole mechanism depends on;</li>
    *   <li>{@code next} names a location the runtime does not actually have, per
    *       {@link SheetPairingService#validateEditorContext} -- reused, not re-derived, so a
    *       retarget to a location that does not exist fails the same way a mint to one does
    *       today, rather than silently storing garbage.</li>
    * </ul>
    *
    * <p>On success: the session's CURRENT {@code editorContext} (possibly {@code null}, for a
    * session still at its original whole-sheet scope) is pushed onto its focus stack before the
    * session is reconstructed with {@code editorContext = next} and stored back under the same
    * token -- the reconstruct-and-replace shape {@link #resolve} already uses to refresh
    * {@code lastAccess}.
    */
   public JoinSession retarget(String socketSessionId, String runtimeId, EditorContext next)
      throws PairingException
   {
      JoinSession session = findBySocketAndRuntime(socketSessionId, runtimeId);

      if(session == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "No live session for socket " + socketSessionId + " and runtime " + runtimeId);
      }

      if(!session.followFocusEnabled()) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "Follow Focus is not enabled for this session -- enable it before retargeting.");
      }

      pairing.validateEditorContext(session.sheetType(), runtimeId, session.ownerIdentity(), next);

      focusStacks.computeIfAbsent(session.sessionToken(), k -> new ConcurrentLinkedDeque<>())
         .push(new FocusFrame(session.editorContext()));
      JoinSession retargeted = withEditorContext(session, next);
      sessions.put(session.sessionToken(), retargeted);
      return retargeted;
   }

   /**
    * Moves the pane-scoped session(s) that are bound to {@code from} on {@code (socketSessionId,
    * runtimeId)} to {@code to}, when the user flips the radio of the dialog that hosts both
    * scripts (Script/onClick, or onInit/onRefresh) -- the paired location follows what the user
    * is looking at. The token, TTL and Follow Focus flag are kept; no focus-stack frame is
    * pushed, because this is not a move onto another pane.
    *
    * <p>It does not widen what a session may touch and so needs no Follow Focus opt-in: the
    * session is looked up by the browser socket (server-derived, never from a payload) AND its
    * current location, so a whole-sheet session or one paired elsewhere is never moved, and
    * {@code to} must be a dialog sibling of {@code from} on the SAME assembly
    * ({@link PaneScopeService#areDialogSiblings}) -- both already inside the grant
    * {@link PaneScopeService#matchesGrant} gives either of them. Moving to another assembly or
    * kind family stays the opt-in {@link #retarget}. {@code to} is validated like a mint.
    *
    * <p>The reported pane state ({@link #setPaneState}) moves with the session.
    *
    * @return the sessions that moved, never empty
    * @throws PairingException on a missing argument, a {@code to} that is not a dialog sibling,
    *                          a location the runtime does not have, or when no live session is
    *                          bound to {@code from}; nothing is changed on any of them
    */
   public List<JoinSession> switchWithinDialog(String socketSessionId, String runtimeId,
                                               EditorContext from, EditorContext to)
      throws PairingException
   {
      if(socketSessionId == null || runtimeId == null || from == null || to == null) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "runtimeId, from and to are required");
      }

      if(!PaneScopeService.areDialogSiblings(from, to)) {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "A pane session can only follow the radio of its own dialog (Script/onClick of the " +
            "same assembly, or onInit/onRefresh); it cannot move from " + from.kind() + " to " +
            to.kind() + (java.util.Objects.equals(from.assembly(), to.assembly())
               ? "" : " on another assembly") + ".");
      }

      long now = clock.getAsLong();
      List<JoinSession> bound = new ArrayList<>();

      for(JoinSession s : sessions.values()) {
         if(!s.isExpired(now) && runtimeId.equals(s.runtimeId()) &&
            socketSessionId.equals(s.socketSessionId()) && from.equals(s.editorContext()))
         {
            bound.add(s);
         }
      }

      if(bound.isEmpty()) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "No live pane session on socket " + socketSessionId + " and runtime " + runtimeId +
            " is bound to " + from.kind());
      }

      pairing.validateEditorContext(bound.get(0).sheetType(), runtimeId,
                                    bound.get(0).ownerIdentity(), to);

      List<JoinSession> moved = new ArrayList<>();

      for(JoinSession s : bound) {
         JoinSession switched = withEditorContext(s, to);

         if(sessions.replace(s.sessionToken(), s, switched)) {
            moved.add(switched);
         }
      }

      PaneState state = paneStates.remove(new PaneKey(socketSessionId, runtimeId, from));

      if(state != null) {
         paneStates.put(new PaneKey(socketSessionId, runtimeId, to), state);
      }

      return moved;
   }

   /** The exact location, or the other script its dialog hosts behind a radio. */
   private static boolean sameDialogLocation(EditorContext requested, EditorContext bound) {
      return requested.equals(bound) || PaneScopeService.areDialogSiblings(requested, bound);
   }

   /**
    * Pops the session bound to {@code (socketSessionId, runtimeId)} back to whatever
    * {@code editorContext} preceded its most recent {@link #retarget}.
    *
    * <p>Popping past the bottom of an already-empty (or never-pushed) stack is a no-op that
    * leaves the session's {@code editorContext} <b>exactly as it already is</b> -- not an error
    * and not a further change. This is deliberately NOT "reset to null": a session's original
    * scope is whatever it was AT OPEN TIME, which is only null for a whole-sheet session --
    * forcing null here would incorrectly widen a session that was itself opened already
    * pane-scoped, the first time its stack ran out.
    *
    * <p>Returns {@code null} both when no session matches {@code (socketSessionId, runtimeId)}
    * and when a session matched but its stack was already exhausted. Those two cases differ in
    * what happened to STATE (nothing existed to touch, versus a genuine no-op on a real
    * session) but are identical in what a caller needs to do about the RETURN VALUE: nothing
    * moved, so there is nothing to react to. {@link SheetPairingController#popFocusViaSocket}
    * depends on this -- it broadcasts a {@code focusChanged} notice whenever this returns
    * non-null -- so returning the unchanged session on an exhausted stack (as an earlier
    * version of this method did) fired a spurious broadcast on every no-op pop.
    */
   public JoinSession popFocus(String socketSessionId, String runtimeId) {
      JoinSession session = findBySocketAndRuntime(socketSessionId, runtimeId);

      if(session == null) {
         return null;
      }

      Deque<FocusFrame> stack = focusStacks.get(session.sessionToken());
      FocusFrame frame = stack == null ? null : stack.poll();

      if(frame == null) {
         // Exhausted (or never pushed): the session's editorContext is left untouched -- see
         // the javadoc above -- but null is still returned, same as "no session matched", so a
         // caller with no other use for the return value (popFocusViaSocket) sees one signal
         // for "nothing changed" rather than having to compare the returned session against
         // what it already had.
         return null;
      }

      // the pane being left no longer has a session bound to it through this focus
      paneStates.remove(new PaneKey(session.socketSessionId(), session.runtimeId(),
                                    session.editorContext()));
      JoinSession restored = withEditorContext(session, frame.editorContext());
      sessions.put(session.sessionToken(), restored);
      return restored;
   }

   private static JoinSession withEditorContext(JoinSession s, EditorContext editorContext) {
      return new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(), s.sheetType(),
                             s.lastAccess(), s.ttlMillis(), s.connectionMode(),
                             s.socketSessionId(), s.socketUserName(), editorContext,
                             s.followFocusEnabled());
   }

   private static JoinSession withFollowFocusEnabled(JoinSession s, boolean enabled) {
      return new JoinSession(s.sessionToken(), s.runtimeId(), s.ownerIdentity(), s.sheetType(),
                             s.lastAccess(), s.ttlMillis(), s.connectionMode(),
                             s.socketSessionId(), s.socketUserName(), s.editorContext(), enabled);
   }

   /**
    * Test-only: whether {@code token} still has a live {@link #focusStacks} entry. No
    * production caller needs this -- it exists purely so a leak-regression test can observe
    * {@link #removeSessionsIf}'s cleanup without a public accessor on production code.
    */
   boolean hasFocusStackEntryForTesting(String token) {
      return focusStacks.containsKey(token);
   }

   /** Test-only: whether {@code token} has no {@link #composerLastSeen} entry (no leak check). */
   boolean hasNoHeartbeatEntryForTesting(String token) {
      return !composerLastSeen.containsKey(token);
   }

   @Scheduled(fixedDelay = 10 * 60_000)
   void evictExpired() {
      long now = clock.getAsLong();
      List<JoinSession> ended = removeSessionsIf(s -> s.isExpired(now));
      viewerTombstones.values().removeIf(endedAt -> now - endedAt > TTL_MILLIS);
      composerTombstones.values().removeIf(endedAt -> now - endedAt > TTL_MILLIS);
      composerEndedTombstones.values().removeIf(e -> now - e.endedAt() > TTL_MILLIS);
      userDisconnectTombstones.values().removeIf(endedAt -> now - endedAt > TTL_MILLIS);
      notifyAgentInactive(ended);
   }

   /**
    * Removes every session matching {@code predicate} from {@link #sessions}, and its
    * {@link #focusStacks} entry alongside it, returning whatever was removed so callers can
    * broadcast over it. Every removal path in this class (explicit {@link #close},
    * socket-close/detach cleanup, and scheduled {@link #evictExpired}) must go through this
    * rather than calling {@code sessions.values().removeIf(...)} directly -- {@code sessionToken}s
    * are never reused, so a {@code focusStacks} entry left behind after its owning session is gone
    * is a permanent leak for the remaining life of the process, not a harmless stale value some
    * later {@code retarget} will overwrite.
    *
    * <p>{@link #close(String)} deliberately does NOT go through this helper -- it is called only
    * by the four REST controllers' {@code detach} endpoints, which already broadcast
    * {@code sendAgentInactive} explicitly at the controller layer (where the acting principal and
    * any error handling the endpoint wants live). If this helper also broadcast, every one of
    * those calls would double-broadcast for the exact same session.
    */
   private List<JoinSession> removeSessionsIf(Predicate<JoinSession> predicate) {
      List<JoinSession> removed = new ArrayList<>();
      sessions.values().removeIf(s -> {
         if(predicate.test(s)) {
            focusStacks.remove(s.sessionToken());
            composerInfos.remove(s.sessionToken());
            composerDisconnectedAt.remove(s.sessionToken());
            composerLastSeen.remove(s.sessionToken());
            removed.add(s);
            return true;
         }

         return false;
      });
      return removed;
   }

   /**
    * Best-effort tab-bar notification for every session {@link #removeSessionsIf} just removed.
    * A {@code null} {@link #broadcast} (every back-compat/test constructor) means this is simply
    * a no-op -- those fixtures never exercise this feature. Never throws: a failed notification
    * must never turn a real cleanup into a failure, mirroring {@code SheetJoinService.join}'s
    * treatment of {@code sendPairingJoined}/{@code sendAgentActive}.
    */
   private void notifyAgentInactive(List<JoinSession> ended) {
      if(broadcast == null) {
         return;
      }

      Set<String> composerTabsNotified = new HashSet<>();

      for(JoinSession s : ended) {
         try {
            if(isComposer(s)) {
               // the tab stays connected while another agent's Composer session is on it, and is
               // told once however many of its Composer sessions ended together
               if(!hasComposerSessionOn(s.socketSessionId(), s.sessionToken()) &&
                  composerTabsNotified.add(s.socketSessionId()))
               {
                  broadcast.sendComposerAgentActive(s.socketSessionId(), false, null);
               }
            }
            else {
               broadcast.sendAgentInactive(s);
            }
         }
         catch(Exception ex) {
            LOG.warn("Session ended, but notifying the tab bar failed (runtimeId={})",
                     s.runtimeId(), ex);
         }
      }
   }

   private String newToken() {
      StringBuilder sb = new StringBuilder(24);
      for (int i = 0; i < 24; i++) {
         sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
      }
      return sb.toString();
   }
}
