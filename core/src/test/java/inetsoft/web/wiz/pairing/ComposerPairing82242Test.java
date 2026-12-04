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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AssetEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #82242: one pairing per Composer browser tab, not per sheet.
 *
 * <p>A Composer code is bound to the page's socket and owner, never to a runtime; its session
 * survives the sheets it was minted over, is invisible to every sheet endpoint, re-points on a
 * reconnect of the same page, and ends (after a grace) when the page's socket goes away.
 */
@Tag("core")
class ComposerPairing82242Test {
   private static final String ALICE_KEY = new IdentityID("alice", "host-org").convertToKey();
   private static final String SOCK = "sock-1";

   private final AtomicLong now = new AtomicLong(1_000_000L);
   private final Map<String, inetsoft.report.composition.RuntimeSheet> worksheets = new HashMap<>();
   private final Map<String, inetsoft.report.composition.RuntimeSheet> viewsheets = new HashMap<>();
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
      when(runtimeAccess.getRuntimeSheetDirect(any(), anyString())).thenAnswer(inv -> {
         SheetType type = inv.getArgument(0);
         String id = inv.getArgument(1);
         return type == SheetType.WORKSHEET ? worksheets.get(id)
            : type == SheetType.VIEWSHEET ? viewsheets.get(id) : null;
      });
      broadcast = mock(SheetAgentBroadcastService.class);
      pairing = new SheetPairingService(now::get, worksheets::get, viewsheets::get);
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

   private String mint(String focused) throws PairingException {
      return pairing.mintComposer(ALICE_KEY, SOCK, "alice-dest", "tab-A", focused, alice);
   }

   // ---------------------------------------------------------------------------------------------
   // mint
   // ---------------------------------------------------------------------------------------------

   @Test
   void composerMintNeedsNoRuntime() throws PairingException {
      String code = mint(null);
      PairingGrant grant = pairing.peek(code);

      assertEquals(SheetType.COMPOSER, grant.sheetType());
      // named by the page's tab id, which survives a reconnect (a new code from the same tab
      // names the same Composer)
      assertEquals(SheetPairingService.COMPOSER_RUNTIME_PREFIX + "tab-A", grant.runtimeId());
      assertNull(grant.editorContext());
      assertEquals("tab-A", grant.composer().tabId());
      assertNull(grant.composer().focusedRuntimeId());
      assertSame(alice, grant.composer().browser());
   }

   @Test
   void focusedSheetHintIsKeptOnlyForTheUsersOwnDesignRuntime() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));
      worksheets.put("ws-bob", worksheetOf(bob));
      RuntimeViewsheet viewer = mock(RuntimeViewsheet.class);
      when(viewer.isViewer()).thenReturn(true);
      lenient().when(viewer.getUser()).thenReturn(alice);
      viewsheets.put("vs-viewer", viewer);

      assertEquals("ws-own", pairing.peek(mint("ws-own")).composer().focusedRuntimeId());
      assertEquals(SheetType.WORKSHEET, pairing.peek(mint("ws-own")).composer().focusedSheetType());
      // another user's runtime, a portal Viewer runtime and a missing one are dropped silently
      assertNull(pairing.peek(mint("ws-bob")).composer().focusedRuntimeId());
      assertNull(pairing.peek(mint("vs-viewer")).composer().focusedRuntimeId());
      assertNull(pairing.peek(mint("nope")).composer().focusedRuntimeId());
   }

   @Test
   void sheetMintRefusesTheComposerType() {
      PairingException e = assertThrows(PairingException.class, () ->
         pairing.mint("x", ALICE_KEY, SOCK, null, SheetType.COMPOSER, null));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, e.getKind());
   }

   // ---------------------------------------------------------------------------------------------
   // join
   // ---------------------------------------------------------------------------------------------

   @Test
   void composerJoinOpensASessionBoundToNoSheet() throws PairingException {
      SheetJoinService.ComposerJoinOutcome outcome = join.joinComposer(mint(null), alice);
      JoinSession s = outcome.session();

      assertEquals(SheetType.COMPOSER, s.sheetType());
      assertEquals(SOCK, s.socketSessionId());
      assertNull(outcome.focusedSheet());
      assertSame(alice, sessions.composerBrowser(s.sessionToken()));
      verify(broadcast).sendComposerAgentActive(eq(SOCK), eq(true), any());
      verify(broadcast, never()).sendAgentActive(any());
   }

   @Test
   void composerJoinAlsoPairsTheFocusedSheet() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));

      SheetJoinService.ComposerJoinOutcome outcome = join.joinComposer(mint("ws-own"), alice);

      assertNotNull(outcome.focusedSheet());
      JoinSession sheet = outcome.focusedSheet().session();
      assertEquals("ws-own", sheet.runtimeId());
      assertEquals(SheetType.WORKSHEET, sheet.sheetType());
      assertEquals("Sales WS", outcome.focusedSheet().sheetLabel());
      assertNotEquals(outcome.session().sessionToken(), sheet.sessionToken());
   }

   @Test
   void composerJoinIsSingleUseAndSameUserOnly() throws PairingException {
      String code = mint(null);
      assertThrows(PairingException.class, () -> join.joinComposer(code, bob));
      // a foreign attempt does not hand the code to anyone else either
      assertThrows(PairingException.class, () -> join.joinComposer(code, alice));

      String code2 = mint(null);
      join.joinComposer(code2, alice);
      assertThrows(PairingException.class, () -> join.joinComposer(code2, alice));
   }

   @Test
   void composerJoinRefusesWhenTheTabIsGone() throws PairingException {
      String code = mint(null);
      liveSockets.remove(SOCK);

      PairingException e = assertThrows(PairingException.class, () -> join.joinComposer(code, alice));
      assertEquals(SheetJoinService.COMPOSER_CLOSED_TEXT, e.getMessage());
   }

   @Test
   void composerJoinRefusesASheetCodeWithoutSpendingIt() throws PairingException {
      String sheetCode = pairing.mint("ws-1", ALICE_KEY, SOCK, null, SheetType.WORKSHEET, null);

      PairingException e = assertThrows(PairingException.class,
                                        () -> join.joinComposer(sheetCode, alice));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, e.getKind());
      assertNotNull(pairing.peek(sheetCode), "the sheet code must still be usable");
   }

   /** A plugin predating Composer pairing joins every code through the sheet join. */
   @Test
   void legacySheetJoinOfAComposerCodeWithNoFocusIsRefusedUnspent() throws PairingException {
      String code = mint(null);

      PairingException e = assertThrows(PairingException.class, () -> join.join(code, alice));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, e.getKind());
      assertTrue(e.getMessage().contains("Update the composer-chat plugin"));
      assertNotNull(pairing.peek(code), "the code must not be spent");
   }

   @Test
   void legacySheetJoinOfAComposerCodeGetsTheFocusedSheet() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));

      JoinSession s = join.join(mint("ws-own"), alice).session();

      assertEquals("ws-own", s.runtimeId());
      assertEquals(SheetType.WORKSHEET, s.sheetType());
      assertTrue(sessions.composerSocketIds(s.sessionToken()).isEmpty());
   }

   // ---------------------------------------------------------------------------------------------
   // the session: survives sheets, invisible to sheet endpoints, ends with its tab
   // ---------------------------------------------------------------------------------------------

   private JoinSession joinComposer() throws PairingException {
      return join.joinComposer(mint(null), alice).session();
   }

   @Test
   void sheetEndpointsNeverSeeAComposerSession() throws PairingException {
      String token = joinComposer().sessionToken();

      assertNull(sessions.resolve(token, ALICE_KEY));
      assertNull(sessions.peek(token, ALICE_KEY));
      assertNotNull(sessions.resolveActing(token, ALICE_KEY));
      assertNotNull(sessions.peekComposer(token, ALICE_KEY));
      assertNull(sessions.resolveActing(token, PairingUtil.identityKey(bob)));
   }

   @Test
   void aComposerTokenOnARuntimeLookupIsRefusedCleanly() {
      SheetRuntimeAccess real = new SheetRuntimeAccess(worksheets::get, viewsheets::get);
      PairingException e = assertThrows(PairingException.class, () ->
         real.getSheetForPairing(SheetType.COMPOSER, "composer:x", alice));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, e.getKind());
      assertEquals(SheetRuntimeAccess.COMPOSER_SESSION_TEXT, e.getMessage());
      assertNull(real.getRuntimeSheetDirect(SheetType.COMPOSER, "composer:x"));
   }

   /** The bug: pair on a sheet, close it, and the pairing must still work. */
   @Test
   void composerSessionOutlivesTheFocusedSheetSession() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));
      SheetJoinService.ComposerJoinOutcome outcome = join.joinComposer(mint("ws-own"), alice);
      String sheetToken = outcome.focusedSheet().session().sessionToken();

      // the sheet's tab is closed: its session goes, the runtime with it
      sessions.close(sheetToken);
      worksheets.remove("ws-own");

      assertNull(sessions.resolve(sheetToken, ALICE_KEY));
      assertNotNull(sessions.resolveActing(outcome.session().sessionToken(), ALICE_KEY));
   }

   @Test
   void aSocketBlipWithinTheGraceKeepsThePairingWhenThePageRebinds() throws PairingException {
      String token = joinComposer().sessionToken();

      sessions.socketClosed(SOCK);
      assertTrue(sessions.isComposerDisconnected(token));
      now.addAndGet(5_000);
      assertNotNull(sessions.resolveActing(token, ALICE_KEY), "still within the grace");

      assertTrue(join.rebindComposer("tab-A", alice, "sock-2", "alice-dest"));

      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS * 2);
      sessions.evictClosedComposers();
      JoinSession s = sessions.resolveActing(token, ALICE_KEY);
      assertNotNull(s);
      assertEquals("sock-2", s.socketSessionId());
      assertFalse(sessions.isComposerDisconnected(token));
      assertEquals(Set.of(SOCK, "sock-2"), sessions.composerSocketIds(token));
   }

   @Test
   void aRebindAfterTheOldDisconnectIsProcessedLateStillHolds() throws PairingException {
      String token = joinComposer().sessionToken();

      // the new connection's rebind is processed before the old socket's disconnect
      assertTrue(join.rebindComposer("tab-A", alice, "sock-2", "alice-dest"));
      sessions.socketClosed(SOCK);

      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS * 2);
      sessions.evictClosedComposers();
      assertNotNull(sessions.resolveActing(token, ALICE_KEY));
   }

   @Test
   void aReloadEndsThePairingAfterTheGraceWithAReason() throws PairingException {
      String token = joinComposer().sessionToken();

      sessions.socketClosed(SOCK);
      // a reload is a new page with a new tab id: its rebind does not match
      assertFalse(join.rebindComposer("tab-B", alice, "sock-9", "alice-dest"));
      // and another user's rebind with the same tab id does not match either
      assertFalse(join.rebindComposer("tab-A", bob, "sock-8", "bob-dest"));

      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS);
      sessions.evictClosedComposers();

      assertNull(sessions.resolveActing(token, ALICE_KEY));
      assertEquals(SheetSessionService.COMPOSER_CLOSED, sessions.endedReason(token));
      verify(broadcast).sendComposerAgentActive(SOCK, false, null);
   }

   @Test
   void aPageThatComesBackAfterItsPairingEndedIsToldItIsNotConnected() throws PairingException {
      String token = joinComposer().sessionToken();
      sessions.socketClosed(SOCK);
      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS);
      sessions.evictClosedComposers();
      clearInvocations(broadcast);

      assertFalse(join.rebindComposer("tab-A", alice, "sock-2", "alice-dest"));

      // the earlier "not connected" went to the dead socket; the new one hears it too
      verify(broadcast).sendComposerAgentActive("sock-2", false, null);
      assertNull(sessions.resolveActing(token, ALICE_KEY));
   }

   @Test
   void aRefreshNeverUndoesARebind() throws PairingException {
      String token = joinComposer().sessionToken();
      join.rebindComposer("tab-A", alice, "sock-2", "alice-dest");

      JoinSession refreshed = sessions.resolveActing(token, ALICE_KEY);

      assertEquals("sock-2", refreshed.socketSessionId());
      assertEquals("sock-2", sessions.peekComposer(token, ALICE_KEY).socketSessionId());
   }

   @Test
   void anExpiredGraceIsEnforcedOnResolveEvenBeforeTheSweep() throws PairingException {
      String token = joinComposer().sessionToken();
      sessions.socketClosed(SOCK);
      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS + 1);

      assertNull(sessions.resolveActing(token, ALICE_KEY));
      assertEquals(SheetSessionService.COMPOSER_CLOSED, sessions.endedReason(token));
   }

   @Test
   void theTabStaysConnectedWhileAnotherComposerSessionIsOnIt() throws PairingException {
      String first = joinComposer().sessionToken();
      joinComposer();
      clearInvocations(broadcast);

      sessions.socketClosed(SOCK);
      now.addAndGet(SheetSessionService.COMPOSER_GRACE_MILLIS);
      sessions.evictClosedComposers();

      // both ended with the same socket; exactly one "inactive" for the tab
      assertNull(sessions.resolveActing(first, ALICE_KEY));
      verify(broadcast, times(1)).sendComposerAgentActive(SOCK, false, null);
   }

   @Test
   void socketCloseStillEndsPaneSessionsAtOnceAndLeavesWholeSheetSessions() throws PairingException {
      JoinSession pane = sessions.open("ws-1", ALICE_KEY, SheetType.WORKSHEET, SOCK, null,
                                       new EditorContext("worksheetExpression", "T1", "c1", null, false));
      JoinSession whole = sessions.open("ws-1", ALICE_KEY, SheetType.WORKSHEET, SOCK, null, null);
      String composer = joinComposer().sessionToken();

      sessions.socketClosed(SOCK);

      assertNull(sessions.resolve(pane.sessionToken(), ALICE_KEY));
      assertNotNull(sessions.resolve(whole.sessionToken(), ALICE_KEY));
      assertNotNull(sessions.resolveActing(composer, ALICE_KEY), "composer is in its grace");
   }

   @Test
   void keepAliveRefreshesAComposerSession() throws Exception {
      String token = joinComposer().sessionToken();
      SheetKeepAliveService keepAlive = new SheetKeepAliveService(sessions, runtimeAccess);

      now.addAndGet(SheetSessionService.TTL_MILLIS - 1_000);
      keepAlive.keepAlive(token, alice);
      now.addAndGet(5_000);

      assertNotNull(sessions.peekComposer(token, ALICE_KEY), "the keep-alive slid its TTL");
      verify(runtimeAccess, never()).keepAlive(any(), anyString());
   }

   @Test
   void detachingTheComposerLeavesSheetSessionsAlone() throws PairingException {
      worksheets.put("ws-own", worksheetOf(alice));
      SheetJoinService.ComposerJoinOutcome outcome = join.joinComposer(mint("ws-own"), alice);

      sessions.close(outcome.session().sessionToken());

      assertNull(sessions.peekComposer(outcome.session().sessionToken(), ALICE_KEY));
      assertNotNull(sessions.resolve(outcome.focusedSheet().session().sessionToken(), ALICE_KEY));
   }
}
