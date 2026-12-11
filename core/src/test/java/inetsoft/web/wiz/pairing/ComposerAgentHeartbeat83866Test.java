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

import inetsoft.sree.security.IdentityID;
import inetsoft.web.wiz.viewsheet.ComposerAgentController;
import inetsoft.web.wiz.viewsheet.SheetOpenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #83866: a Composer pairing whose agent has gone is ended, so the toolbar returns to
 * Connect AI.
 *
 * <p>The plugin heartbeats every 30 s. A session the agent has heartbeated at least once is
 * ended by the sweep after {@link SheetSessionService#COMPOSER_AGENT_SILENCE_MILLIS} of silence;
 * a session never heartbeated (an older plugin) is not. The end goes through the same path as the
 * other Composer endings, so a second agent on the same tab keeps it connected.
 */
@Tag("core")
class ComposerAgentHeartbeat83866Test {
   private static final String ALICE_KEY = new IdentityID("alice", "host-org").convertToKey();
   private static final String SOCK = "sock-1";
   private static final long SILENCE = SheetSessionService.COMPOSER_AGENT_SILENCE_MILLIS;
   private static final long SWEEP = SheetSessionService.COMPOSER_SWEEP_MILLIS;

   private final AtomicLong now = new AtomicLong(1_000_000L);
   private SheetAgentBroadcastService broadcast;
   private SheetSessionService sessions;
   private ComposerAgentController controller;
   private Principal alice;

   @BeforeEach
   void setUp() {
      broadcast = mock(SheetAgentBroadcastService.class);
      sessions = new SheetSessionService(now::get, broadcast);
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);
      controller = new ComposerAgentController(feature, mock(SheetJoinService.class), sessions,
                                               mock(SheetOpenService.class), broadcast);
      alice = TestPrincipals.user("alice", "host-org");
   }

   private String composer(String socket) {
      return sessions.openComposer("composer:" + socket, ALICE_KEY, socket, null, "tab-" + socket,
                                   alice).sessionToken();
   }

   private boolean beat(String token) {
      return sessions.heartbeatComposer(token, ALICE_KEY);
   }

   private boolean live(String token) {
      return sessions.peekComposer(token, ALICE_KEY) != null;
   }

   /** Advances the clock in sweep-sized steps, running the sweep each time, like production. */
   private void advance(long millis) {
      for(long t = 0; t < millis; t += SWEEP) {
         now.addAndGet(Math.min(SWEEP, millis - t));
         sessions.evictClosedComposers();
      }
   }

   @Test
   void aHeartbeatArmsAndKeepsTheSessionAlive() {
      String token = composer(SOCK);
      assertTrue(beat(token));

      for(int i = 0; i < 10; i++) {
         advance(30_000);
         assertTrue(beat(token));
      }

      assertTrue(live(token));
      verify(broadcast, never()).sendComposerAgentActive(any(), eq(false), any());
   }

   @Test
   void aSilentAgentEndsThePairingAndTheTabIsToldItIsNotConnected() {
      String token = composer(SOCK);
      beat(token);

      advance(SILENCE - SWEEP);
      assertTrue(live(token), "still within the tolerance");

      advance(SWEEP + SWEEP);

      assertFalse(live(token));
      verify(broadcast, times(1)).sendComposerAgentActive(SOCK, false, null);
      assertEquals(SheetSessionService.AGENT_GONE, sessions.endedReason(token));
   }

   @Test
   void twoMissedBeatsStillKeepThePairing() {
      String token = composer(SOCK);
      beat(token);

      advance(75_000);

      assertTrue(live(token));
      assertTrue(beat(token));
      advance(75_000);
      assertTrue(live(token), "the late beat re-armed the window");
   }

   @Test
   void aSessionThatNeverHeartbeatedIsNeverSweptForSilence() {
      String token = composer(SOCK);

      advance(SILENCE * 5);

      assertTrue(live(token));
      verify(broadcast, never()).sendComposerAgentActive(any(), eq(false), any());
      assertNull(sessions.endedReason(token));
   }

   @Test
   void theTabStaysConnectedWhileAnotherAgentStillHeartbeats() {
      String gone = composer(SOCK);
      String other = composer(SOCK);
      beat(gone);
      beat(other);

      for(int i = 0; i < 5; i++) {
         advance(30_000);
         beat(other);
      }

      assertFalse(live(gone));
      assertTrue(live(other));
      verify(broadcast, never()).sendComposerAgentActive(any(), eq(false), any());

      advance(SILENCE + SWEEP);

      assertFalse(live(other));
      verify(broadcast, times(1)).sendComposerAgentActive(SOCK, false, null);
   }

   @Test
   void twoSilentAgentsOnOneTabAreToldOnce() {
      beat(composer(SOCK));
      beat(composer(SOCK));

      advance(SILENCE + SWEEP);

      verify(broadcast, times(1)).sendComposerAgentActive(SOCK, false, null);
   }

   @Test
   void paneAndSheetSessionsAreNotEnded() {
      String composer = composer(SOCK);
      beat(composer);
      JoinSession pane = sessions.open("ws-1", ALICE_KEY, SheetType.WORKSHEET, SOCK, null,
         new EditorContext("worksheetExpression", "T1", "c1", null, false));
      JoinSession sheet = sessions.open("ws-2", ALICE_KEY, SheetType.WORKSHEET, SOCK, null, null);

      advance(SILENCE + SWEEP);

      assertFalse(live(composer));
      assertNotNull(sessions.resolve(pane.sessionToken(), ALICE_KEY));
      assertNotNull(sessions.resolve(sheet.sessionToken(), ALICE_KEY));
      verify(broadcast, never()).sendAgentInactive(any());
   }

   @Test
   void aHeartbeatDoesNotSlideTheIdleTtl() {
      String token = composer(SOCK);
      long ttl = SheetSessionService.TTL_MILLIS;

      // beats every 30 s for the whole TTL: liveness is kept, but the idle TTL is not extended
      for(long t = 0; t < ttl - 60_000; t += 30_000) {
         now.addAndGet(30_000);
         beat(token);
      }

      now.addAndGet(120_000);
      beat(token);
      sessions.evictClosedComposers();

      assertFalse(live(token));
   }

   @Test
   void aHeartbeatOnADeadSessionAnswersLikeKeepAliveAndLeavesNothingBehind()
      throws PairingException
   {
      String token = composer(SOCK);
      sessions.close(token);

      assertFalse(beat(token));
      PairingException heartbeat =
         assertThrows(PairingException.class, () -> controller.heartbeat(token, alice));
      PairingException keepAlive =
         assertThrows(PairingException.class, () -> controller.keepAlive(token, alice));

      assertEquals(PairingException.Kind.SESSION_EXPIRED, heartbeat.getKind());
      assertEquals(keepAlive.getKind(), heartbeat.getKind());
      assertEquals(keepAlive.getMessage(), heartbeat.getMessage());
      assertTrue(sessions.hasNoHeartbeatEntryForTesting(token));
   }

   @Test
   void aHeartbeatOfAnotherUserIsRefusedAndRecordsNothing() {
      String token = composer(SOCK);

      assertFalse(sessions.heartbeatComposer(token, "bob~;~host-org"));
      advance(SILENCE * 2);

      assertTrue(live(token), "never armed, so never swept");
   }

   @Test
   void theHeartbeatRouteAnswersAliveForALiveSession() throws PairingException {
      String token = composer(SOCK);

      assertEquals(Map.of("alive", true), controller.heartbeat(token, alice));
   }

   @Test
   void aServerPauseDoesNotEndEveryHealthyPairing() {
      String first = composer(SOCK);
      String second = composer("sock-2");
      beat(first);
      beat(second);
      advance(30_000);
      beat(first);
      beat(second);

      // the server froze for ten minutes: one sweep sees a far later clock than its period
      now.addAndGet(600_000);
      sessions.evictClosedComposers();

      assertTrue(live(first));
      assertTrue(live(second));

      // the agents resume beating within the tolerance after the freeze
      advance(30_000);
      beat(first);
      advance(30_000);
      assertTrue(live(first));
      assertTrue(live(second), "second agent beat nothing, but its re-armed window has not run out");

      advance(SILENCE);
      assertFalse(live(second), "a pairing that stays silent after the freeze is still ended");
   }

   @Test
   void anExpiredComposerSessionFlipsTheIndicatorOnTheNextSweep() throws PairingException {
      String token = composer(SOCK);
      beat(token);

      // no keep-alive for two hours; the heartbeat alone does not extend the TTL
      now.addAndGet(SheetSessionService.TTL_MILLIS + 1_000);
      sessions.evictClosedComposers();

      assertFalse(live(token));
      verify(broadcast).sendComposerAgentActive(SOCK, false, null);
      assertEquals(SheetSessionService.COMPOSER_EXPIRED, sessions.endedReason(token));
      PairingException e = assertThrows(PairingException.class,
                                        () -> controller.heartbeat(token, alice));
      assertEquals(SheetSessionService.COMPOSER_EXPIRED_TEXT, e.getMessage());
   }

   @Test
   void theEndedAgentIsToldWhyOnItsNextCall() throws PairingException {
      String token = composer(SOCK);
      beat(token);
      advance(SILENCE + SWEEP);

      PairingException e = assertThrows(PairingException.class,
                                        () -> controller.keepAlive(token, alice));

      assertEquals(PairingException.Kind.SESSION_EXPIRED, e.getKind());
      assertEquals(SheetSessionService.AGENT_GONE_TEXT, e.getMessage());
      assertTrue(e.getMessage().contains("stopped responding"));
   }

   @Test
   void theKeepAliveStillSlidesTheTtlAndDoesNotArm() {
      String token = composer(SOCK);

      assertNotNull(sessions.touchComposer(token, ALICE_KEY));
      advance(SILENCE * 3);

      assertTrue(live(token), "keep-alive is not a heartbeat");
   }
}
