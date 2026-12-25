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
package inetsoft.web.wiz.viewsheet;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.composer.command.OpenComposerAssetCommand;
import inetsoft.web.wiz.pairing.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82242: a Composer session (bound to the Composer tab, not to a sheet) opens, creates and
 * attaches sheets after the sheet it was minted over is gone, as the browser's own principal.
 */
@Tag("core")
class SheetOpenServiceComposer82242Test {
   private static final String OWNER = new IdentityID("alice", "host-org").convertToKey();
   private static final String TOKEN = "tok-composer";
   private static final String SOCK = "sock-1";

   private SheetSessionService sheetSessions;
   private WorksheetService worksheetService;
   private ViewsheetService viewsheetService;
   private SheetRuntimeAccess runtimeAccess;
   private SheetAgentBroadcastService broadcast;
   private SheetOpenService service;
   private Principal browser;
   private Principal agent;

   @BeforeEach
   void setUp() throws Exception {
      sheetSessions = mock(SheetSessionService.class);
      worksheetService = mock(WorksheetService.class);
      viewsheetService = mock(ViewsheetService.class);
      runtimeAccess = mock(SheetRuntimeAccess.class);
      broadcast = mock(SheetAgentBroadcastService.class);
      SecurityProvider securityProvider = mock(SecurityProvider.class);
      when(securityProvider.checkPermission(any(Principal.class), any(ResourceType.class),
                                            eq("*"), eq(ResourceAction.ACCESS)))
         .thenReturn(true);
      browser = TestPrincipals.user("alice", "host-org");
      agent = TestPrincipals.user("alice", "host-org");

      JoinSession composer = new JoinSession(TOKEN, "composer:" + SOCK, OWNER, SheetType.COMPOSER,
                                             0L, SheetSessionService.TTL_MILLIS,
                                             JoinSession.ConnectionMode.PAIRED, SOCK, "alice-dest",
                                             null);
      when(sheetSessions.resolveActing(eq(TOKEN), eq(OWNER))).thenReturn(composer);
      when(sheetSessions.peekComposer(eq(TOKEN), eq(OWNER))).thenReturn(composer);
      when(sheetSessions.composerBrowser(TOKEN)).thenReturn(browser);
      when(sheetSessions.composerSocketIds(TOKEN)).thenReturn(Set.of(SOCK, "sock-0"));
      when(sheetSessions.findAllOnRuntime(anyString())).thenReturn(List.of());

      service = new SheetOpenService(mock(ViewsheetSessionService.class), sheetSessions,
                                     worksheetService, securityProvider, broadcast,
                                     viewsheetService, runtimeAccess);
   }

   private static JoinSession sheet(String token, String runtime, SheetType type) {
      return new JoinSession(token, runtime, OWNER, type, 0L, SheetSessionService.TTL_MILLIS,
                             JoinSession.ConnectionMode.PAIRED, SOCK, "alice-dest", null);
   }

   // ---------------------------------------------------------------------------------------------
   // open / create through the Composer session
   // ---------------------------------------------------------------------------------------------

   @Test
   void opensASavedSheetAsTheBrowserWithNoSheetOfItsOwn() throws Exception {
      when(viewsheetService.openViewsheet(any(AssetEntry.class), any(Principal.class), anyBoolean()))
         .thenReturn("vs-new");
      when(sheetSessions.open(eq("vs-new"), eq(OWNER), eq(SheetType.VIEWSHEET), eq(SOCK),
                              eq("alice-dest"), isNull()))
         .thenReturn(sheet("tok-vs", "vs-new", SheetType.VIEWSHEET));

      JoinSession opened = service.openSavedSheet(TOKEN, agent, SheetType.VIEWSHEET,
                                                  "Sales/Dashboard", null, false).session();

      assertEquals("tok-vs", opened.sessionToken());
      verify(viewsheetService).openViewsheet(any(AssetEntry.class), same(browser), eq(false));
      // a Composer session has no runtime to look up
      verify(runtimeAccess, never()).getSheetForPairing(any(), anyString(), any());
      verify(broadcast).sendToComposer(eq(SOCK), any(OpenComposerAssetCommand.class));
   }

   @Test
   void createsAWorksheetAsTheBrowser() throws Exception {
      when(viewsheetService.openTemporaryWorksheet(any(Principal.class), isNull())).thenReturn("ws-new");
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getEntry()).thenReturn(new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
                                                     AssetEntry.Type.WORKSHEET, "Untitled-1", null));
      when(worksheetService.getWorksheet("ws-new", browser)).thenReturn(rws);
      when(sheetSessions.open(eq("ws-new"), eq(OWNER), eq(SheetType.WORKSHEET), eq(SOCK),
                              any(), isNull()))
         .thenReturn(sheet("tok-ws", "ws-new", SheetType.WORKSHEET));

      assertEquals("tok-ws", service.createWorksheet(TOKEN, agent).sessionToken());
      verify(viewsheetService).openTemporaryWorksheet(same(browser), isNull());
   }

   @Test
   void createViewsheetNeedsAnExplicitSourceFromAComposerSession() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                                                () -> service.createViewsheet(TOKEN, agent, null));
      assertTrue(e.getMessage().contains("Composer session"), e.getMessage());
   }

   @Test
   void refusesToOpenIntoAPageWhoseConnectionIsDown() {
      when(sheetSessions.isComposerDisconnected(TOKEN)).thenReturn(true);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () ->
         service.openSavedSheet(TOKEN, agent, SheetType.VIEWSHEET, "Sales/Dashboard", null, false));
      assertTrue(e.getMessage().contains("connection to the server dropped"), e.getMessage());
      verifyNoInteractions(viewsheetService);
   }

   @Test
   void aComposerPairingThatEndedWithItsTabSaysSo() {
      when(sheetSessions.resolveActing(eq("tok-gone"), eq(OWNER))).thenReturn(null);
      when(sheetSessions.endedReason("tok-gone")).thenReturn(SheetSessionService.COMPOSER_CLOSED);

      PairingException e = assertThrows(PairingException.class, () ->
         service.openSavedSheet("tok-gone", agent, SheetType.VIEWSHEET, "Sales/Dashboard", null,
                                false));
      assertEquals(SheetJoinService.COMPOSER_CLOSED_TEXT, e.getMessage());
   }

   @Test
   void aPairingTheUserDisconnectedSaysSoForTheComposerAndForASheetToken() {
      when(sheetSessions.resolveActing(eq("tok-gone"), eq(OWNER))).thenReturn(null);
      when(sheetSessions.endedReason("tok-gone")).thenReturn(SheetSessionService.USER_DISCONNECTED);

      // Bug #83790: the sheet token an open_*/create_* call is driven by is covered too, and the
      // text is not the "reloaded or closed" one
      PairingException open = assertThrows(PairingException.class, () ->
         service.openSavedSheet("tok-gone", agent, SheetType.VIEWSHEET, "Sales/Dashboard", null,
                                false));
      PairingException create = assertThrows(PairingException.class, () ->
         service.createWorksheet("tok-gone", agent));
      assertEquals(SheetSessionService.USER_DISCONNECTED_TEXT, open.getMessage());
      assertEquals(SheetSessionService.USER_DISCONNECTED_TEXT, create.getMessage());
      assertEquals(PairingException.Kind.SESSION_EXPIRED, open.getKind());
   }

   // ---------------------------------------------------------------------------------------------
   // list / attach the tabs open in the Composer
   // ---------------------------------------------------------------------------------------------

   private RuntimeViewsheet viewsheet(String id, String socket, Principal user, boolean viewer,
                                      boolean saved, boolean modified)
   {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      lenient().when(rvs.getID()).thenReturn(id);
      lenient().when(rvs.getSocketSessionId()).thenReturn(socket);
      lenient().when(rvs.getUser()).thenReturn(user);
      lenient().when(rvs.isViewer()).thenReturn(viewer);
      lenient().when(rvs.getEntry()).thenReturn(new AssetEntry(
         saved ? AssetRepository.GLOBAL_SCOPE : AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, saved ? "Sales/Dash " + id : "Untitled-" + id, null));
      lenient().when(rvs.getSavePoint()).thenReturn(1);
      lenient().when(rvs.getCurrent()).thenReturn(modified ? 2 : 1);
      return rvs;
   }

   @Test
   void listsOnlyTheUsersDesignTabsOnThisPage() throws Exception {
      Principal bob = TestPrincipals.user("bob", "host-org");
      RuntimeViewsheet mine = viewsheet("vs-1", SOCK, browser, false, true, false);
      RuntimeViewsheet unsaved = viewsheet("vs-2", "sock-0", browser, false, false, true);
      RuntimeViewsheet otherTab = viewsheet("vs-3", "sock-other", browser, false, true, false);
      RuntimeViewsheet viewer = viewsheet("vs-4", SOCK, browser, true, true, false);
      RuntimeViewsheet bobs = viewsheet("vs-5", SOCK, bob, false, true, false);
      RuntimeViewsheet preview = viewsheet(ViewsheetService.PREVIEW_VIEWSHEET + "vs-6", SOCK,
                                           browser, false, true, false);
      when(viewsheetService.getRuntimeViewsheets(same(browser)))
         .thenReturn(new RuntimeViewsheet[] { mine, unsaved, otherTab, viewer, bobs, preview });

      List<SheetOpenService.OpenSheetTab> tabs = service.listOpenSheets(TOKEN, agent);

      assertEquals(List.of("vs-1", "vs-2"), tabs.stream().map(SheetOpenService.OpenSheetTab::runtimeId).toList());
      assertEquals("Sales/Dash vs-1", tabs.get(0).path());
      assertFalse(tabs.get(0).modified());
      assertNull(tabs.get(1).path(), "an unsaved sheet has no path");
      assertTrue(tabs.get(1).modified());
   }

   @Test
   void attachesToAnOpenUnsavedTabOnThePagesCurrentSocket() throws Exception {
      RuntimeViewsheet unsaved = viewsheet("vs-2", "sock-0", browser, false, false, true);
      when(viewsheetService.getRuntimeViewsheets(same(browser)))
         .thenReturn(new RuntimeViewsheet[] { unsaved });
      when(sheetSessions.open(eq("vs-2"), eq(OWNER), eq(SheetType.VIEWSHEET), eq(SOCK), any(),
                              isNull()))
         .thenReturn(sheet("tok-vs2", "vs-2", SheetType.VIEWSHEET));

      JoinSession attached = service.attachOpenSheet(TOKEN, agent, "vs-2", false);

      assertEquals("tok-vs2", attached.sessionToken());
      verify(unsaved).setSocketSessionId(SOCK);
      verify(broadcast).sendAgentActive(attached);
   }

   @Test
   void refusesToAttachARuntimeThatIsNotAnOpenTabOfThisPage() throws Exception {
      Principal bob = TestPrincipals.user("bob", "host-org");
      RuntimeViewsheet bobs = viewsheet("vs-5", SOCK, bob, false, true, false);
      when(viewsheetService.getRuntimeViewsheets(same(browser)))
         .thenReturn(new RuntimeViewsheet[] { bobs });

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.attachOpenSheet(TOKEN, agent, "vs-5", false));
      assertTrue(e.getMessage().contains("attach_open_sheet without arguments"));
      verify(sheetSessions, never()).open(anyString(), anyString(), any(), any(), any(), any());
   }

   @Test
   void attachingTheWorksheetAlreadyHeldReturnsItsSession() throws Exception {
      RuntimeWorksheet ws = mock(RuntimeWorksheet.class);
      when(ws.getID()).thenReturn("ws-1");
      when(ws.getSocketSessionId()).thenReturn(SOCK);
      when(ws.getUser()).thenReturn(browser);
      when(worksheetService.getRuntimeSheets(same(browser))).thenReturn(new RuntimeSheet[] { ws });
      JoinSession held = sheet("tok-ws1", "ws-1", SheetType.WORKSHEET);
      when(sheetSessions.findOpen(OWNER, SheetType.WORKSHEET)).thenReturn(held);

      assertSame(held, service.attachOpenSheet(TOKEN, agent, "ws-1", false));
      verify(sheetSessions, never()).open(anyString(), anyString(), any(), any(), any(), any());
   }

   @Test
   void listingNeedsALiveComposerSession() {
      when(sheetSessions.peekComposer(eq("tok-sheet"), eq(OWNER))).thenReturn(null);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service.listOpenSheets("tok-sheet", agent));
      assertTrue(e.getMessage().contains("link icon"), e.getMessage());
   }
}
