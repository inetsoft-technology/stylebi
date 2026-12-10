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

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.util.Tool;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.security.Principal;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Pairing-authorized join. Validates the feature flag, consumes the single-use pairing code,
 * verifies the agent is the same logical user as the runtime owner, and opens a reusable JoinSession.
 *
 * Security contract:
 * - Feature flag checked FIRST — code is never consumed when the capability is disabled.
 * - Code is single-use (consumed by SheetPairingService.consume).
 * - Same-logical-user enforced via PairingUtil.sameLogicalUser (IdentityID name+org match).
 * - Every join attempt (success + failure) is audit-logged.
 * - Failed lookups (invalid/expired code or user mismatch) are throttled per caller: after
 *   {@link #MAX_FAILED_ATTEMPTS} failures within {@link SheetPairingService#TTL_MILLIS}, the
 *   caller is locked out for {@link #LOCKOUT_MILLIS} to blunt a guessing-driven load pattern
 *   against the pairing grant map. This is an in-memory, best-effort throttle — not a substitute
 *   for the code's own entropy, which already makes brute force impractical.
 */
@Service
public class SheetJoinService {
   private static final Logger LOG = LoggerFactory.getLogger(SheetJoinService.class);

   /** Failed lookups allowed within the attempt window before a caller is locked out. */
   private static final int MAX_FAILED_ATTEMPTS = 8;

   /** How long a caller is locked out once {@link #MAX_FAILED_ATTEMPTS} is exceeded. */
   private static final long LOCKOUT_MILLIS = 60_000L;

   @Autowired
   public SheetJoinService(SheetPairingService pairing,
                           SheetSessionService sessions,
                           SheetAgentFeature feature,
                           SheetRuntimeAccess runtimeAccess,
                           SheetAgentBroadcastService broadcast,
                           ObjectProvider<SimpUserRegistry> userRegistry) {
      this(pairing, sessions, feature, runtimeAccess, broadcast, registryCheck(userRegistry));
   }

   /**
    * No STOMP registry, so a viewer join never checks its socket. Package-private on purpose:
    * production wiring must use the injected constructor above.
    */
   SheetJoinService(SheetPairingService pairing,
                    SheetSessionService sessions,
                    SheetAgentFeature feature,
                    SheetRuntimeAccess runtimeAccess,
                    SheetAgentBroadcastService broadcast) {
      this(pairing, sessions, feature, runtimeAccess, broadcast, (Predicate<String>) null);
   }

   /**
    * @param socketConnected whether a STOMP session id is currently connected, or {@code null} to
    *                        skip the check (no registry available)
    */
   SheetJoinService(SheetPairingService pairing,
                    SheetSessionService sessions,
                    SheetAgentFeature feature,
                    SheetRuntimeAccess runtimeAccess,
                    SheetAgentBroadcastService broadcast,
                    Predicate<String> socketConnected) {
      this.pairing = pairing;
      this.sessions = sessions;
      this.feature = feature;
      this.runtimeAccess = runtimeAccess;
      this.broadcast = broadcast;
      this.socketConnected = socketConnected == null ? id -> true : socketConnected;
   }

   /**
    * The live-socket test, from Spring's STOMP user registry (it drops a session on disconnect).
    * Resolved per call, so a registry that is absent in a context contributes "connected".
    */
   private static Predicate<String> registryCheck(ObjectProvider<SimpUserRegistry> provider) {
      return id -> {
         SimpUserRegistry registry = provider == null ? null : provider.getIfAvailable();

         if(registry == null) {
            return true;
         }

         for(SimpUser user : registry.getUsers()) {
            if(user.getSession(id) != null) {
               return true;
            }
         }

         return false;
      };
   }

   /**
    * The result of a successful {@link #join}: the reusable session, a best-effort human-readable
    * label for the sheet it joined (sourced from {@code AssetEntry.toView()}, for display
    * alongside the raw {@code runtimeId}), and how many sessions (including this one) are now
    * live on the exact same runtime (PSM-001 Change B) -- self-inclusive, so a solo join reports
    * {@code 1}, never {@code 0}.
    *
    * <p>Kept as a join-time-only wrapper rather than fields on {@link JoinSession} itself:
    * {@code JoinSession} is reconstructed at 8+ call sites across this file ({@code resolve()},
    * {@code retarget()}, {@code withEditorContext}/{@code withFollowFocusEnabled}), and both of
    * these values would either need threading through every one of them or go stale immediately
    * (a co-occupancy count in particular is only meaningful at the instant of joining, not on
    * every later refresh). Both are computed once, at join, and never refreshed.
    */
   public record JoinOutcome(JoinSession session, String sheetLabel, int concurrentSessionCount) {
      /**
       * Back-compat constructor predating {@code concurrentSessionCount} (PSM-001) -- defaults it
       * to {@code 1} (self-inclusive "just me", the same value a real solo join computes), so the
       * existing hand-built {@code new JoinOutcome(session, label)} fixtures across the
       * worksheet/viewsheet/script/binding controller test packages -- none of which exercise
       * co-occupancy -- do not all need updating for one new field on a record none of them
       * otherwise touch.
       */
      public JoinOutcome(JoinSession session, String sheetLabel) {
         this(session, sheetLabel, 1);
      }
   }

   /**
    * Validate flag + code + same-logical-user, consume it, open and return a reusable JoinSession.
    *
    * @param code      the single-use pairing code the agent presents
    * @param agentUser the agent's authenticated principal
    * @throws PairingException if the flag is off, code is invalid/expired, or user doesn't match
    */
   public JoinOutcome join(String code, Principal agentUser) throws PairingException {
      String throttleKey = throttleKey(agentUser);
      long now = System.currentTimeMillis();
      assertNotLockedOut(throttleKey, now);

      // 1. Gate FIRST: do NOT consume the code when the capability is disabled.
      if(!feature.isEnabled()) {
         LOG.warn("Sheet agent pairing join rejected: feature disabled (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.FEATURE_DISABLED, "Sheet agent pairing is disabled");
      }

      // A missing code is a malformed request, not a guess: reject it like an unknown code but do
      // NOT count it toward the per-user lockout (a client that drops the code would lock itself out).
      if(code == null) {
         LOG.warn("Sheet agent pairing join rejected: missing code (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Invalid or expired pairing code");
      }

      // A Composer code (Bug #82242) presented here comes from a plugin that predates Composer
      // pairing: it asks the sheet join for every code. With no sheet focused at mint there is
      // nothing such a plugin can hold, so it is refused BEFORE the code is spent; with one, the
      // plugin gets that sheet's session, i.e. the per-sheet behavior it was built for.
      PairingGrant peeked = pairing.peek(code);

      if(peeked != null && peeked.sheetType() == SheetType.COMPOSER &&
         (peeked.composer() == null || peeked.composer().focusedRuntimeId() == null) &&
         PairingUtil.sameLogicalUser(peeked.ownerIdentity(), agentUser))
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            LEGACY_COMPOSER_CODE_TEXT);
      }

      // 2. Consume the code (single-use).
      PairingGrant grant = pairing.consume(code);
      if(grant == null) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Sheet agent pairing join rejected: invalid/expired code (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, "Invalid or expired pairing code");
      }

      // 3. Same-logical-user check: the agent must be the identity recorded at mint time.
      if(!PairingUtil.sameLogicalUser(grant.ownerIdentity(), agentUser)) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Sheet agent pairing join rejected: user mismatch (owner={}, agent={})",
                  PairingUtil.label(grant.ownerIdentity()), PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.USER_MISMATCH, "Pairing code does not belong to this user");
      }

      if(grant.sheetType() == SheetType.COMPOSER) {
         PairingGrant focused = focusedSheetGrant(grant);

         if(focused == null) {
            // the guard above saw a focused sheet; a concurrent change cannot add one, so this
            // is unreachable in practice, but a null grant must never reach the runtime lookup
            throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                       LEGACY_COMPOSER_CODE_TEXT);
         }

         LOG.info("Composer pairing code redeemed by a plugin without Composer sessions; " +
                  "pairing the focused sheet only (runtimeId={}, agent={})",
                  focused.runtimeId(), PairingUtil.label(agentUser));
         grant = focused;
      }

      return joinGrant(grant, agentUser, throttleKey, now);
   }

   /**
    * What a plugin predating Composer pairing is told when it redeems a Composer code minted with
    * no sheet focused (Bug #82242).
    */
   static final String LEGACY_COMPOSER_CODE_TEXT =
      "This pairing code connects the whole Composer, which this version of the composer-chat " +
      "plugin cannot hold. Update the composer-chat plugin, or open a sheet in the Composer, " +
      "click the link icon again and use the new code. This code was not used.";

   /**
    * The sheet grant a Composer grant's focused sheet stands for, or {@code null} when it has
    * none. Its runtime was checked at mint to be a design runtime of the same user.
    */
   private static PairingGrant focusedSheetGrant(PairingGrant composer) {
      PairingGrant.ComposerScope scope = composer.composer();

      if(scope == null || scope.focusedRuntimeId() == null || scope.focusedSheetType() == null) {
         return null;
      }

      return new PairingGrant(composer.code(), scope.focusedRuntimeId(), composer.ownerIdentity(),
                              composer.socketSessionId(), composer.socketUserName(),
                              composer.createdAt(), composer.ttlMillis(),
                              scope.focusedSheetType(), null, PairingGrant.RuntimeKind.DESIGN);
   }

   /**
    * The rest of {@link #join} for a consumed sheet grant whose owner already matched: binds it to
    * the runtime's real owner, derives the mode and opens the session.
    */
   private JoinOutcome joinGrant(PairingGrant grant, Principal agentUser, String throttleKey,
                                 long now)
      throws PairingException
   {

      // 3b. Runtime-ownership check. Step 3 only proves agent == the identity recorded at mint;
      // that identity is the CALLER's, taken from the mint request, NOT from the runtime. So a
      // user could mint a code naming another user's runtimeId and pass step 3 (attacker ==
      // attacker). The pairing access path (SheetRuntimeAccess.getSheetForPairing) deliberately
      // bypasses the per-session matches() check, so this is the one place that binds the grant
      // to the runtime's real owner. Compare logical identity (name+org) against the runtime's
      // owner; a mismatch means the caller is trying to pair into a runtime they do not own.
      //
      // A null owner (runtime not in this node's cache / no user) is not treated as a mismatch:
      // getSheetDirect is node-local, so the runtime — and thus any data access — only exists on
      // its hosting node, where this lookup returns the real owner and the check bites.
      //
      // Resolved once and reused below for resolveSheetLabel, rather than re-resolved via the
      // throwing getSheetForPairing: this same runtimeId/sheetType pair must get one consistent
      // answer to "is it here right now", not a tolerant one here and a fatal one later.
      RuntimeSheet runtimeSheet = runtimeAccess.getRuntimeSheetDirect(grant.sheetType(), grant.runtimeId());
      Principal runtimeOwner = runtimeSheet == null ? null : runtimeSheet.getUser();

      if(runtimeOwner != null && !PairingUtil.sameLogicalUser(runtimeOwner, agentUser)) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Sheet agent pairing join rejected: runtime not owned by agent " +
                  "(runtimeId={}, agent={})",
                  grant.runtimeId(), PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.USER_MISMATCH,
                                    "Pairing code does not belong to this user");
      }

      // 3b'. Derive the session's mode from the runtime itself, AFTER the user and ownership checks
      // above so a rejected join never reveals it. Nothing the client sent is read: the grant
      // carries no mode and the mint validates nothing for a whole-sheet code. A portal Viewer
      // runtime yields a read + export VIEWER session (ViewerModePolicy); a Composer runtime, or
      // one this node cannot resolve, stays PAIRED -- and ViewerModeInterceptor re-derives the
      // mode from the live runtime on every call, so an unresolved runtime is still gated once it
      // resolves as a viewer.
      //
      // The grant's runtimeKind (derived at mint) also counts: either source saying viewer makes a
      // VIEWER session. The lookup here is null for a runtime this node cannot resolve, so it alone
      // must never decide PAIRED: an unresolved viewsheet is only PAIRED when the mint recorded
      // design, otherwise the join is refused rather than guessed. (Grants are node-local, so the
      // join runs on the minting node; this is defence in depth.)
      boolean viewer = grant.runtimeKind() == PairingGrant.RuntimeKind.VIEWER ||
         ViewerModePolicy.isViewerRuntime(runtimeSheet);

      if(!viewer && grant.sheetType() == SheetType.VIEWSHEET && runtimeSheet == null &&
         grant.runtimeKind() != PairingGrant.RuntimeKind.DESIGN)
      {
         LOG.warn("Sheet agent pairing join rejected: viewsheet runtime cannot be resolved and " +
                  "its mode was not recorded at mint (runtimeId={}, agent={})",
                  grant.runtimeId(), PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
            "The dashboard could not be found on this server, so Claude cannot tell whether it " +
            "is open for viewing or editing and did not pair. Ask the user to click Connect to " +
            "Claude again once the page has finished loading.");
      }

      JoinSession.ConnectionMode mode = viewer
         ? JoinSession.ConnectionMode.VIEWER : JoinSession.ConnectionMode.PAIRED;

      // A viewer session lives only as long as the page it was minted from, and
      // SheetSessionService.socketClosed is a one-shot event: a page whose socket closed between
      // mint and join (the code lives minutes) would otherwise get a session nothing ever reaps,
      // whose keep-alive holds the orphaned runtime open (C7). Refuse it with the same text an
      // already-reaped viewer session gets. Design (PAIRED) sessions are not subject to this: they
      // deliberately survive a socket drop. The code is spent; the user clicks Connect again.
      if(mode == JoinSession.ConnectionMode.VIEWER && grant.socketSessionId() != null &&
         !socketConnected.test(grant.socketSessionId()))
      {
         LOG.warn("Sheet agent pairing join rejected: viewer page socket is gone " +
                  "(runtimeId={}, agent={})", grant.runtimeId(), PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    ViewerModePolicy.VIEWER_CLOSED_TEXT);
      }

      // 3c. Stamp the runtime's socket session from THIS grant, unconditionally, exactly once.
      // grant.socketSessionId()/socketUserName() were captured moments ago from the live STOMP
      // mint request, so at this specific instant they are provably fresher than whatever the
      // runtime already holds -- including a stale id left over from a browser reconnect the
      // runtime was never told about. This is the ONLY place that gets to make that assumption:
      // applySocketSession (ViewsheetSessionService/WorksheetEditService/ScriptEditService),
      // called on every SUBSEQUENT resolve/mutate under this same long-lived JoinSession, must
      // NOT repeat this unconditional overwrite -- JoinSession.socketSessionId() is frozen at
      // this exact moment for the rest of the token's life (SheetSessionService.resolve() only
      // bumps lastAccess/TTL and copies the same value forward, never re-derives it), so
      // reapplying it on every later call would silently undo a human's own later recovery (a
      // manual Refresh unconditionally re-stamps the runtime from a live dispatcher -- see
      // CoreLifecycleService/VSLifecycleControllerService) the very next time the agent makes
      // any call at all on the un-re-paired token. Confirmed live: an agent-paired viewsheet's
      // edits silently stopped reaching the browser after its socket went stale; re-pairing with
      // a fresh code is what actually fixes it, which only works if THIS join-time stamp exists.
      if(runtimeSheet != null) {
         if(grant.socketSessionId() != null) {
            runtimeSheet.setSocketSessionId(grant.socketSessionId());
         }

         if(grant.socketUserName() != null) {
            runtimeSheet.setSocketUserName(grant.socketUserName());
         }
      }

      // 4. Open a reusable session, carrying the browser's socket session ID for broadcast.
      JoinSession session = sessions.open(grant.runtimeId(), grant.ownerIdentity(),
                                          grant.sheetType(), grant.socketSessionId(),
                                          grant.socketUserName(), grant.editorContext(), mode);
      failedAttempts.remove(throttleKey);

      // Close the loop back to the browser that minted this code — it has no other way to learn
      // the code was redeemed, since the join arrived over HTTP from the agent. Best-effort by
      // design: the session above is already open and valid, so a lost notice degrades the
      // Composer's indicator and must never turn a successful pairing into a failed one.
      try {
         broadcast.sendPairingJoined(session);
      }
      catch(Exception ex) {
         LOG.warn("Pairing joined, but notifying the browser failed (runtimeId={})",
                  grant.runtimeId(), ex);
      }

      // Tells the Composer tab bar an agent is now attached to this runtime. Kept as its own
      // independent best-effort try/catch (not merged with the notice above) so a failure in one
      // is logged distinctly and never suppresses the other.
      try {
         broadcast.sendAgentActive(session);
      }
      catch(Exception ex) {
         LOG.warn("Pairing joined, but notifying the tab bar failed (runtimeId={})",
                  grant.runtimeId(), ex);
      }

      String sheetLabel = resolveSheetLabel(runtimeSheet, grant.runtimeId());

      // Self-inclusive: session is already in SheetSessionService's map by this point (opened
      // just above), so this counts itself plus any other live session already on this exact
      // runtime -- a solo join reports 1, never 0. Advisory only, never a refusal (PSM-001 Change
      // B) -- the co-occupant is a different, unrelated caller by construction, and refusing here
      // would break legitimate concurrent/collaborative use.
      int concurrentSessionCount = sessions.findAllOnRuntime(session.runtimeId()).size();

      LOG.info("Sheet agent pairing join granted (runtimeId={}, sheetType={}, mode={}, agent={})",
               grant.runtimeId(), grant.sheetType(), mode, PairingUtil.label(agentUser));
      return new JoinOutcome(session, sheetLabel, concurrentSessionCount);
   }

   /**
    * The result of {@link #joinComposer}.
    *
    * @param session      the Composer session
    * @param focusedSheet the session for the sheet the user had focused when they minted, or
    *                     {@code null} when none was focused or it could not be paired
    */
   public record ComposerJoinOutcome(JoinSession session, JoinOutcome focusedSheet) {}

   /**
    * Redeems a Composer pairing code (Bug #82242): opens a Composer session bound to the minting
    * page's socket and owner, and, when the user had a sheet focused, a sheet session for that
    * sheet too, so pairing from a sheet still lets the agent edit it right away.
    *
    * <p>Same gate, single use, same-logical-user check, throttle and audit as {@link #join}. A
    * sheet code is refused without being spent (the caller should use the sheet join). The page's
    * socket must still be connected: a Composer session lives as long as its tab.
    */
   public ComposerJoinOutcome joinComposer(String code, Principal agentUser)
      throws PairingException
   {
      String throttleKey = throttleKey(agentUser);
      long now = System.currentTimeMillis();
      assertNotLockedOut(throttleKey, now);

      if(!feature.isEnabled()) {
         LOG.warn("Composer pairing join rejected: feature disabled (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.FEATURE_DISABLED,
                                    "Sheet agent pairing is disabled");
      }

      if(code == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Invalid or expired pairing code");
      }

      PairingGrant peeked = pairing.peek(code);

      if(peeked != null && peeked.sheetType() != SheetType.COMPOSER &&
         PairingUtil.sameLogicalUser(peeked.ownerIdentity(), agentUser))
      {
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
            "This pairing code is for one " + peeked.sheetType().name().toLowerCase() +
            ", not for the Composer; it was not used. Join it with the " +
            peeked.sheetType().name().toLowerCase() + " join.");
      }

      PairingGrant grant = pairing.consume(code);

      if(grant == null) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Composer pairing join rejected: invalid/expired code (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Invalid or expired pairing code");
      }

      if(!PairingUtil.sameLogicalUser(grant.ownerIdentity(), agentUser)) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Composer pairing join rejected: user mismatch (owner={}, agent={})",
                  PairingUtil.label(grant.ownerIdentity()), PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.USER_MISMATCH,
                                    "Pairing code does not belong to this user");
      }

      if(grant.sheetType() != SheetType.COMPOSER) {
         // consumed between the peek and here by a concurrent change of the grant: unreachable
         // in practice, refused rather than opened as the wrong kind
         throw new PairingException(PairingException.Kind.INVALID_ARGUMENT,
                                    "This pairing code is not for the Composer.");
      }

      if(grant.socketSessionId() == null || !socketConnected.test(grant.socketSessionId())) {
         LOG.warn("Composer pairing join rejected: the Composer tab's socket is gone (agent={})",
                  PairingUtil.label(agentUser));
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED, COMPOSER_CLOSED_TEXT);
      }

      PairingGrant.ComposerScope scope = grant.composer();
      JoinSession session = sessions.openComposer(
         grant.runtimeId(), grant.ownerIdentity(), grant.socketSessionId(),
         grant.socketUserName(), scope == null ? null : scope.tabId(),
         scope == null ? null : scope.browser());
      failedAttempts.remove(throttleKey);

      try {
         broadcast.sendPairingJoined(session);
      }
      catch(Exception ex) {
         LOG.warn("Composer pairing joined, but notifying the browser failed", ex);
      }

      try {
         broadcast.sendComposerAgentActive(session.socketSessionId(), true,
                                           PairingUtil.label(session.ownerIdentity()));
      }
      catch(Exception ex) {
         LOG.warn("Composer pairing joined, but notifying the toolbar failed", ex);
      }

      JoinOutcome focused = null;
      PairingGrant focusedGrant = focusedSheetGrant(grant);

      if(focusedGrant != null) {
         try {
            focused = joinGrant(focusedGrant, agentUser, throttleKey, now);
         }
         catch(PairingException ex) {
            // the Composer session stands on its own; the agent can still open the sheet
            LOG.info("Composer pairing joined without its focused sheet (runtimeId={}): {}",
                     focusedGrant.runtimeId(), ex.getMessage());
         }
      }

      LOG.info("Composer pairing join granted (focusedRuntimeId={}, agent={})",
               focused == null ? null : focused.session().runtimeId(),
               PairingUtil.label(agentUser));
      return new ComposerJoinOutcome(session, focused);
   }

   /** Why a Composer session or code no longer works: its tab went away (Bug #82242). */
   public static final String COMPOSER_CLOSED_TEXT =
      "The Composer browser tab this pairing belonged to was reloaded or closed, which ends the " +
      "pairing. Ask the user to click the link icon in the Composer toolbar for a new code and " +
      "run connect_sheet with it.";

   /**
    * What a pairing code points at, read WITHOUT redeeming it.
    *
    * @param runtimeId the runtime the code was minted against
    * @param sheetType that runtime's own type
    */
   public record PeekOutcome(String runtimeId, SheetType sheetType) {}

   /**
    * Non-consuming lookup of a pairing code, for its own owner.
    *
    * <p>Exists because the agent plugin has a decision to make that only the code's
    * {@code runtimeId} can settle — "is this code for the sheet I am already holding, or a
    * different one?" — and {@link #join} is the only way it could previously ask. That forced the
    * plugin to spend the single-use code before it could refuse the connect, so the retry its own
    * refusal advised ("pass {@code additive: true}") then failed with "Invalid or expired pairing
    * code", and the session the burned join had already opened was abandoned to its 2 h TTL, where
    * it kept the asset open long enough to collide with a re-create. See VSS-001 / Redmine #76955.
    *
    * <p>Deliberately narrower than {@link #join}: it reports only {@code runtimeId} and
    * {@code sheetType}, never {@code editorContext} or a sheet label (the label does not exist
    * until a runtime is resolved at join time anyway), and it performs no runtime-ownership
    * lookup — nothing here touches a runtime, so there is nothing to bind a grant to yet. Step 3b
    * of {@link #join} remains the one place that check happens, on the path that actually opens a
    * session.
    *
    * <p>Shares {@link #join}'s throttle deliberately, and by the same key. Without that, this
    * endpoint would be an unthrottled oracle for guessing codes that sidesteps the very lockout
    * {@code join} has — cheaper to abuse than {@code join}, since a peek costs the attacker
    * nothing. A success does NOT clear the attempt window (only an actual join does): holding one
    * valid code should not wipe the record of guessing at others.
    *
    * <p>An unknown, expired or foreign-owned code all raise the same
    * {@link PairingException.Kind#SESSION_EXPIRED} with the same message, so a caller can never
    * use this to tell "someone else has a live code" from "no such code".
    *
    * @param code      the pairing code to describe; it is NOT consumed
    * @param agentUser the agent's authenticated principal
    * @throws PairingException if the caller is locked out, the flag is off, or the code is
    *                          invalid/expired/not theirs
    */
   public PeekOutcome peek(String code, Principal agentUser) throws PairingException {
      String throttleKey = throttleKey(agentUser);
      long now = System.currentTimeMillis();
      assertNotLockedOut(throttleKey, now);

      if(!feature.isEnabled()) {
         LOG.warn("Sheet agent pairing peek rejected: feature disabled (agent={})",
                  agentUser == null ? "?" : agentUser.getName());
         throw new PairingException(PairingException.Kind.FEATURE_DISABLED,
                                    "Sheet agent pairing is disabled");
      }

      // Missing code: same rejection as an unknown code, not counted toward the lockout (see join).
      if(code == null) {
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Invalid or expired pairing code");
      }

      PairingGrant grant = pairing.peek(code);

      // One branch for "no such code" and "not yours" on purpose -- see the class comment above.
      if(grant == null || !PairingUtil.sameLogicalUser(grant.ownerIdentity(), agentUser)) {
         recordFailedAttempt(throttleKey, now);
         LOG.warn("Sheet agent pairing peek rejected: invalid/expired/foreign code (agent={})",
                  agentUser == null ? "?" : agentUser.getName());
         throw new PairingException(PairingException.Kind.SESSION_EXPIRED,
                                    "Invalid or expired pairing code");
      }

      return new PeekOutcome(grant.runtimeId(), grant.sheetType());
   }

   /**
    * Best-effort resolution of a human-readable label for the joined sheet, sourced from
    * {@code AssetEntry.toView()}. Never throws: a label failure must never turn a successful join
    * into a failed one, mirroring {@link #join}'s treatment of {@code sendPairingJoined}.
    *
    * <p>Takes the {@code RuntimeSheet} already resolved by {@code join()}'s step 3b (via the
    * null-tolerant {@link SheetRuntimeAccess#getRuntimeSheetDirect}) rather than re-resolving it
    * through the throwing {@link SheetRuntimeAccess#getSheetForPairing} — that second, independent
    * lookup used to answer "is this runtime here" differently (fatal-on-not-found) than step 3b's
    * ownership check does (tolerant-of-not-found) for what is the same runtime, moments apart,
    * silently losing the label whenever the two disagreed.
    */
   private String resolveSheetLabel(RuntimeSheet runtimeSheet, String runtimeId) {
      try {
         return runtimeSheet == null ? null : runtimeSheet.getEntry().toView();
      }
      catch(Exception ex) {
         LOG.warn("Pairing joined, but resolving the sheet label failed (runtimeId={})",
                  runtimeId, ex);
         return null;
      }
   }

   // -------------------------------------------------------------------------
   // Failed-attempt throttling
   // -------------------------------------------------------------------------

   /**
    * Tracks failed join lookups for a caller within a sliding window.
    *
    * @param failures    number of failed attempts recorded in the current window
    * @param windowStart when the current window started
    * @param lockedUntil non-zero once {@link #MAX_FAILED_ATTEMPTS} is reached; the caller is
    *                    rejected until this timestamp
    */
   private record AttemptWindow(int failures, long windowStart, long lockedUntil) {}

   private void assertNotLockedOut(String key, long now) throws PairingException {
      AttemptWindow window = failedAttempts.get(key);

      if(window != null && window.lockedUntil() != 0 && now < window.lockedUntil()) {
         LOG.warn("Sheet agent pairing join rejected: too many failed attempts (caller={})", key);
         throw new PairingException(PairingException.Kind.RATE_LIMITED,
            "Too many failed pairing attempts; try again shortly");
      }
   }

   private void recordFailedAttempt(String key, long now) {
      failedAttempts.compute(key, (k, prev) -> {
         boolean freshWindow = prev == null || now - prev.windowStart() > SheetPairingService.TTL_MILLIS;
         long windowStart = freshWindow ? now : prev.windowStart();
         int failures = freshWindow ? 1 : prev.failures() + 1;
         long lockedUntil = failures >= MAX_FAILED_ATTEMPTS ? now + LOCKOUT_MILLIS : 0L;
         return new AttemptWindow(failures, windowStart, lockedUntil);
      });
   }

   /** Removes attempt-tracking entries that are no longer relevant to any lockout decision. */
   @Scheduled(fixedDelay = 10 * 60_000)
   void evictStaleAttempts() {
      long now = System.currentTimeMillis();
      failedAttempts.values().removeIf(w ->
         now - w.windowStart() > SheetPairingService.TTL_MILLIS && now >= w.lockedUntil());
   }

   /**
    * Caller key for attempt throttling. Prefers the authenticated agent identity: {@code join} is
    * only reached with a JWT-validated principal (rebuilt by {@code WizServiceAuthenticationFilter}),
    * so the identity cannot be forged to reset the attempt window. The client IP is used only as a
    * fallback when there is no authenticated identity (e.g. direct/unit-test invocation), and is
    * deliberately NOT preferred: {@code Tool.getRemoteAddr} honors the client-supplied
    * {@code remote_ip} header, which an attacker could vary per request to defeat the lockout when
    * the deployment's edge does not strip it. Falls back to a constant key if neither is available.
    */
   private static String throttleKey(Principal agentUser) {
      if(agentUser != null && agentUser.getName() != null) {
         return "user:" + agentUser.getName();
      }

      try {
         ServletRequestAttributes attrs =
            (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
         HttpServletRequest request = attrs.getRequest();
         String addr = Tool.getRemoteAddr(request);

         if(addr != null && !addr.isBlank()) {
            return "ip:" + addr;
         }
      }
      catch(IllegalStateException e) {
         // No servlet request bound to this thread and no authenticated identity.
      }

      return "user:anonymous";
   }

   /**
    * Re-points a paired sheet at the browser's current websocket session after that browser
    * reconnected. A reconnect gives the page a new session id, but the runtime and the sessions an
    * agent holds still carry the id they were stamped with at {@link #join}, so every later push
    * is addressed to a session that no longer exists and is dropped.
    *
    * <p>The one place besides {@link #join} entitled to re-stamp, for the same reason: the new id
    * comes from this live request ({@code socketSessionId}/{@code socketUserName} are the STOMP
    * accessor's, never the payload's). {@code runtimeId} is client-submitted, so it is accepted
    * only when {@code browser} is the runtime's own owner; the same logical-identity comparison
    * {@link #join} applies, failing closed on an unowned or unknown runtime. It does nothing
    * unless the browser's user holds a whole-sheet session on the runtime, i.e. an agent is
    * actually attached to it. The runtime's type is not sent: the page only knows its runtime id,
    * and a runtime id names a worksheet or a viewsheet, never both.
    *
    * @return whether a sheet was re-pointed
    */
   public boolean rebindSocket(String runtimeId, Principal browser, String socketSessionId,
                               String socketUserName)
   {
      if(!feature.isEnabled() || runtimeId == null || browser == null || socketSessionId == null) {
         return false;
      }

      RuntimeSheet runtimeSheet = null;

      for(SheetType sheetType : SheetType.values()) {
         runtimeSheet = runtimeAccess.getRuntimeSheetDirect(sheetType, runtimeId);

         if(runtimeSheet != null) {
            break;
         }
      }

      String browserKey = PairingUtil.identityKey(browser);

      if(runtimeSheet == null || browserKey == null ||
         !browserKey.equals(PairingUtil.identityKey(runtimeSheet.getUser())))
      {
         return false;
      }

      boolean paired =
         !sessions.rebindSocket(runtimeId, browserKey, socketSessionId, socketUserName).isEmpty();

      // The runtime is re-stamped with the page's new socket even when no agent is attached yet
      // (Bug #82242): it is the browser's own runtime and its own live socket, and a Composer
      // pairing finds the tabs of its page by that socket (SheetOpenService.listOpenSheets). A
      // runtime left on the old id would be missing from the list after any reconnect.
      runtimeSheet.setSocketSessionId(socketSessionId);

      if(socketUserName != null) {
         runtimeSheet.setSocketUserName(socketUserName);
      }

      if(!paired) {
         return false;
      }

      LOG.info("Pairing socket session re-stamped after reconnect (runtimeId={}, sessionId={})",
               runtimeId, socketSessionId);
      return true;
   }

   /**
    * Re-points the Composer session(s) of page {@code tabId} at the page's new socket after the
    * page reconnected (Bug #82242). {@code tabId} comes from the page and is matched only against
    * the browser user's own sessions; the socket id and user name are the STOMP accessor's.
    *
    * @return whether a session was re-pointed
    */
   public boolean rebindComposer(String tabId, Principal browser, String socketSessionId,
                                 String socketUserName)
   {
      String browserKey = PairingUtil.identityKey(browser);

      if(!feature.isEnabled() || browserKey == null || socketSessionId == null) {
         return false;
      }

      List<JoinSession> rebound =
         sessions.rebindComposer(browserKey, tabId, socketSessionId, socketUserName);

      if(rebound.isEmpty()) {
         // Nothing to re-point: the page's pairing ended while it was away (or it had none).
         // Its toolbar may still show "connected" from before the drop, and the "not connected"
         // notice went to the dead socket, so say it again on the new one (Bug #82242).
         try {
            broadcast.sendComposerAgentActive(socketSessionId, false, null);
         }
         catch(Exception ex) {
            LOG.warn("Composer rebind found no pairing, and notifying the toolbar failed", ex);
         }

         return false;
      }

      try {
         broadcast.sendComposerAgentActive(socketSessionId, true,
                                           PairingUtil.label(browserKey));
      }
      catch(Exception ex) {
         LOG.warn("Composer pairing re-pointed, but notifying the toolbar failed", ex);
      }

      LOG.info("Composer pairing re-pointed after reconnect (sessions={}, sessionId={})",
               rebound.size(), socketSessionId);
      return true;
   }

   /**
    * The Composer's Disconnect button: ends every agent connection to the page {@code tabId} of
    * {@code browser} and revokes its unredeemed Composer codes. The sheets stay open with their
    * unsaved edits. The page is always told it is not connected afterwards, so a toolbar that
    * still showed "connected" re-syncs even when nothing was found. {@code tabId} comes from the
    * page and is matched only against the browser user's own sessions; the socket id and user
    * name are the STOMP accessor's.
    *
    * @return how many sessions ended
    */
   public int disconnectComposer(String tabId, Principal browser, String socketSessionId,
                                 String socketUserName)
   {
      String browserKey = PairingUtil.identityKey(browser);

      if(!feature.isEnabled() || browserKey == null || socketSessionId == null) {
         return 0;
      }

      List<JoinSession> ended = sessions.endAgentSessionsOfTab(browserKey, tabId, socketSessionId);
      int revoked = pairing.revokeComposerGrants(browserKey, tabId, socketSessionId);

      try {
         broadcast.sendComposerAgentActive(socketSessionId, false, null);
      }
      catch(Exception ex) {
         LOG.warn("Composer disconnect ended the pairing, but notifying the toolbar failed", ex);
      }

      LOG.info("Composer disconnected by the user (sessions={}, codesRevoked={}, sessionId={})",
               ended.size(), revoked, socketSessionId);
      return ended.size();
   }

   private final SheetPairingService pairing;
   private final SheetSessionService sessions;
   private final SheetAgentFeature feature;
   private final SheetRuntimeAccess runtimeAccess;
   private final SheetAgentBroadcastService broadcast;
   private final Predicate<String> socketConnected;
   private final ConcurrentHashMap<String, AttemptWindow> failedAttempts = new ConcurrentHashMap<>();
}
