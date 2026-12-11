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
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;

import java.security.Principal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #83790: the Composer user can end every agent connection to their tab.
 *
 * <p>The message ends the tab's Composer sessions and its whole-sheet design sessions (matched by
 * owner and by tab id / socket id), revokes the tab's unredeemed Composer codes, leaves the sheets
 * and every other tab, user and pane/viewer session alone, tombstones each ended token with the
 * {@code user-disconnected} reason, and always tells the page's own socket it is not connected.
 */
@Tag("core")
class ComposerDisconnect83790Test {
   private static final String ALICE_KEY = new IdentityID("alice", "host-org").convertToKey();
   private static final String BOB_KEY = new IdentityID("bob", "host-org").convertToKey();
   private static final String SOCK = "sock-1";

   private final AtomicLong now = new AtomicLong(1_000_000L);
   private final Map<String, RuntimeSheet> worksheets = new HashMap<>();
   private final Set<String> liveSockets = new HashSet<>();

   private SheetAgentFeature feature;
   private SheetRuntimeAccess runtimeAccess;
   private SheetAgentBroadcastService broadcast;
   private SheetPairingService pairing;
   private SheetSessionService sessions;
   private SheetJoinService join;
   private Principal alice;
   private Principal bob;

   @BeforeEach
   void setUp() {
      feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);
      runtimeAccess = mock(SheetRuntimeAccess.class);
      broadcast = mock(SheetAgentBroadcastService.class);
      pairing = new SheetPairingService(now::get, worksheets::get, id -> null);
      sessions = new SheetSessionService(now::get, broadcast);
      join = new SheetJoinService(pairing, sessions, feature, runtimeAccess, broadcast,
                                  liveSockets::contains);
      alice = TestPrincipals.user("alice", "host-org");
      bob = TestPrincipals.user("bob", "host-org");
      liveSockets.add(SOCK);
   }

   private RuntimeWorksheet worksheetOf(Principal owner) {
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      lenient().when(rws.getUser()).thenReturn(owner);
      AssetEntry entry = mock(AssetEntry.class);
      lenient().when(entry.toView()).thenReturn("Sales WS");
      lenient().when(rws.getEntry()).thenReturn(entry);
      return rws;
   }

   private String mint(String tab, String sock, String focused) throws PairingException {
      return pairing.mintComposer(ALICE_KEY, sock, "alice-dest", tab, focused, alice);
   }

   private JoinSession joinComposer(String tab) throws PairingException {
      return join.joinComposer(mint(tab, SOCK, null), alice).session();
   }

   private boolean disconnect(String tab, Principal who, String sock) {
      return join.disconnectComposer(tab, who, sock, "dest") > 0;
   }

   // ---------------------------------------------------------------------------------------------
   // what ends
   // ---------------------------------------------------------------------------------------------

   @Test
   void endsEveryComposerSessionOfTheTabAndNotifiesOnce() throws PairingException {
      String first = joinComposer("tab-A").sessionToken();
      String second = joinComposer("tab-A").sessionToken();
      clearInvocations(broadcast);

      assertTrue(disconnect("tab-A", alice, SOCK));

      assertNull(sessions.peekComposer(first, ALICE_KEY));
      assertNull(sessions.peekComposer(second, ALICE_KEY));
      assertEquals(SheetSessionService.USER_DISCONNECTED, sessions.endedReason(first));
      assertEquals(SheetSessionService.USER_DISCONNECTED, sessions.endedReason(second));
      // the page is told it is not connected (the session-ended notice and the always-sent
      // re-sync may both reach it; either is harmless, none would leave a stale "connected")
      verify(broadcast, atLeastOnce()).sendComposerAgentActive(SOCK, false, null);
      verify(broadcast, never()).sendComposerAgentActive(eq(SOCK), eq(true), any());
   }

   @Test
   void endsTheTabsWholeSheetSessionsIncludingTheFocusedOneAndAnOldSocket()
      throws PairingException
   {
      worksheets.put("ws-own", worksheetOf(alice));
      SheetJoinService.ComposerJoinOutcome outcome =
         join.joinComposer(mint("tab-A", SOCK, "ws-own"), alice);
      String focused = outcome.focusedSheet().session().sessionToken();
      String opened = sessions.open("ws-2", ALICE_KEY, SheetType.WORKSHEET, SOCK, null, null)
         .sessionToken();
      // the page reconnected: the Composer session moved to the new socket, a sheet session
      // opened earlier still carries the old socket id
      join.rebindComposer("tab-A", alice, "sock-2", "dest");
      String onNewSock = sessions.open("ws-3", ALICE_KEY, SheetType.WORKSHEET, "sock-2", null, null)
         .sessionToken();
      assertNotNull(sessions.resolve(opened, ALICE_KEY));

      assertTrue(disconnect("tab-A", alice, "sock-2"));

      for(String t : List.of(focused, opened, onNewSock)) {
         assertNull(sessions.resolve(t, ALICE_KEY), t);
         assertEquals(SheetSessionService.USER_DISCONNECTED, sessions.endedReason(t));
      }

      verify(broadcast, times(3)).sendAgentInactive(any());
   }

   @Test
   void leavesPaneViewerOtherTabOtherUserAndSheetsAlone() throws PairingException {
      String composer = joinComposer("tab-A").sessionToken();
      JoinSession pane = sessions.open("ws-1", ALICE_KEY, SheetType.WORKSHEET, SOCK, null,
         new EditorContext("worksheetExpression", "T1", "c1", null, false));
      JoinSession viewer = sessions.open("vs-1", ALICE_KEY, SheetType.VIEWSHEET, SOCK, null, null,
                                         JoinSession.ConnectionMode.VIEWER);
      // another tab of the same user, on its own socket
      liveSockets.add("sock-B");
      String otherTab = join.joinComposer(mint("tab-B", "sock-B", null), alice).session()
         .sessionToken();
      JoinSession otherTabSheet =
         sessions.open("ws-9", ALICE_KEY, SheetType.WORKSHEET, "sock-B", null, null);
      // another user that happens to be bound to the same socket id string
      JoinSession bobsSheet = sessions.open("ws-b", BOB_KEY, SheetType.WORKSHEET, SOCK, null, null);

      assertTrue(disconnect("tab-A", alice, SOCK));

      assertNull(sessions.peekComposer(composer, ALICE_KEY));
      assertNotNull(sessions.resolve(pane.sessionToken(), ALICE_KEY), "pane session kept");
      assertNotNull(sessions.resolve(viewer.sessionToken(), ALICE_KEY), "viewer session kept");
      assertNotNull(sessions.peekComposer(otherTab, ALICE_KEY), "other tab kept");
      assertNotNull(sessions.resolve(otherTabSheet.sessionToken(), ALICE_KEY));
      assertNotNull(sessions.resolve(bobsSheet.sessionToken(), BOB_KEY), "other user kept");
      assertNull(sessions.endedReason(pane.sessionToken()));
   }

   @Test
   void anotherUserCannotEndTheTab() throws PairingException {
      String composer = joinComposer("tab-A").sessionToken();

      // bob guesses the tab id and sends it from his own socket
      assertFalse(disconnect("tab-A", bob, "sock-bob"));

      assertNotNull(sessions.peekComposer(composer, ALICE_KEY));
   }

   @Test
   void theSheetsAndTheirRuntimesAreNotTouched() throws PairingException {
      RuntimeWorksheet rws = worksheetOf(alice);
      worksheets.put("ws-own", rws);
      join.joinComposer(mint("tab-A", SOCK, "ws-own"), alice);
      clearInvocations(runtimeAccess);

      assertTrue(disconnect("tab-A", alice, SOCK));

      verify(rws, never()).dispose();
      verifyNoInteractions(runtimeAccess);
   }

   @Test
   void noPairingStillResyncsThePageToNotConnected() {
      assertFalse(disconnect("tab-A", alice, SOCK));

      verify(broadcast).sendComposerAgentActive(SOCK, false, null);
   }

   @Test
   void aDisabledFeatureDoesNothing() throws PairingException {
      String composer = joinComposer("tab-A").sessionToken();
      when(feature.isEnabled()).thenReturn(false);
      clearInvocations(broadcast);

      assertFalse(disconnect("tab-A", alice, SOCK));

      assertNotNull(sessions.peekComposer(composer, ALICE_KEY));
      verifyNoInteractions(broadcast);
   }

   @Test
   void theAgentsOwnDetachStillLeavesSheetSessionsAlone() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));
      SheetJoinService.ComposerJoinOutcome outcome =
         join.joinComposer(mint("tab-A", SOCK, "ws-own"), alice);

      sessions.close(outcome.session().sessionToken());

      assertNotNull(sessions.resolve(outcome.focusedSheet().session().sessionToken(), ALICE_KEY));
      assertNull(sessions.endedReason(outcome.session().sessionToken()));
   }

   // ---------------------------------------------------------------------------------------------
   // outstanding codes
   // ---------------------------------------------------------------------------------------------

   @Test
   void anUnredeemedComposerCodeOfTheTabIsRevoked() throws PairingException {
      String code = mint("tab-A", SOCK, null);
      String otherTabCode = mint("tab-B", "sock-B", null);
      String sheetCode = pairing.mint("ws-1", ALICE_KEY, SOCK, null, SheetType.WORKSHEET, null);
      liveSockets.add("sock-B");

      disconnect("tab-A", alice, SOCK);

      assertNull(pairing.peek(code), "the code the user showed is dead");
      assertNotNull(pairing.peek(otherTabCode), "another tab's code stays");
      assertNotNull(pairing.peek(sheetCode), "a sheet-scope code stays");
      assertThrows(PairingException.class, () -> join.joinComposer(code, alice));
   }

   @Test
   void aCodeMintedWithoutATabIdIsRevokedBySocket() throws PairingException {
      // no tab id: the sentinel runtime id is built from the socket id
      String code = pairing.mintComposer(ALICE_KEY, SOCK, "alice-dest", "  ", null, alice);
      assertNotNull(pairing.peek(code));

      disconnect("tab-A", alice, SOCK);

      assertNull(pairing.peek(code));
   }

   // ---------------------------------------------------------------------------------------------
   // what the agent is told
   // ---------------------------------------------------------------------------------------------

   @Test
   void notLiveTextNamesTheUserDisconnectAndNotAReload() throws PairingException {
      String composer = joinComposer("tab-A").sessionToken();
      disconnect("tab-A", alice, SOCK);

      PairingException e =
         SheetSessionService.notLive(sessions, composer, "Invalid or expired session: x");

      assertEquals(PairingException.Kind.SESSION_EXPIRED, e.getKind());
      assertEquals(SheetSessionService.USER_DISCONNECTED_TEXT, e.getMessage());
      assertTrue(e.getMessage().contains("ended the Composer pairing"), e.getMessage());
      assertFalse(e.getMessage().contains("reloaded"), e.getMessage());
   }

   @Test
   void notLiveKeepsTheGenericTextForAnyOtherEnd() {
      PairingException e =
         SheetSessionService.notLive(sessions, "never-existed", "Invalid or expired session: x");

      assertEquals(PairingException.Kind.SESSION_EXPIRED, e.getKind());
      assertEquals("Invalid or expired session: x", e.getMessage());
   }

   @Test
   void theTombstoneIsSweptWithTheOthers() throws PairingException {
      String composer = joinComposer("tab-A").sessionToken();
      disconnect("tab-A", alice, SOCK);
      assertEquals(SheetSessionService.USER_DISCONNECTED, sessions.endedReason(composer));

      now.addAndGet(SheetSessionService.TTL_MILLIS + 1);
      sessions.evictExpired();

      assertNull(sessions.endedReason(composer));
   }

   // ---------------------------------------------------------------------------------------------
   // the STOMP message
   // ---------------------------------------------------------------------------------------------

   @Test
   void theStompMessageUsesTheAccessorsSocketAndThePrincipalNotThePayload() {
      SheetJoinService joinService = mock(SheetJoinService.class);
      SheetPairingController c = new SheetPairingController(
         pairing, sessions, feature, broadcast, joinService, true);
      SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create();
      accessor.setSessionId("sock-accessor");

      c.composerDisconnectViaSocket(new SheetPairingController.ComposerDisconnectRequest("tab-A"),
                                    alice, accessor);

      verify(joinService).disconnectComposer(eq("tab-A"), eq(alice), eq("sock-accessor"),
                                             anyString());
   }

   @Test
   void theStompMessageToleratesAMissingPayload() {
      SheetJoinService joinService = mock(SheetJoinService.class);
      SheetPairingController c = new SheetPairingController(
         pairing, sessions, feature, broadcast, joinService, true);
      SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.create();
      accessor.setSessionId("sock-accessor");

      c.composerDisconnectViaSocket(null, alice, accessor);

      verify(joinService).disconnectComposer(isNull(), eq(alice), eq("sock-accessor"), any());
   }
}
