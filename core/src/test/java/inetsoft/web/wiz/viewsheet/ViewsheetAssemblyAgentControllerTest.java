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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.web.viewsheet.controller.UndoRedoServiceProxy;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.util.Catalog;
import inetsoft.util.InvalidUserException;
import inetsoft.util.MessageException;
import inetsoft.sree.security.CheckPermissionStrategy;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Permission;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.sree.security.User;
import inetsoft.sree.security.WizDelegatingCheckPermissionStrategy;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.VSBookmark;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.audit.AuditRecordUtils;
import inetsoft.util.audit.BookmarkRecord;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.event.VSEditBookmarkEvent;
import inetsoft.web.viewsheet.service.VSBookmarkService;
import inetsoft.web.viewsheet.service.ExportResponse;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.viewsheet.model.LayoutModel;
import inetsoft.web.wiz.viewsheet.model.ViewsheetModel;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.security.Principal;
import java.util.List;
import java.util.function.Predicate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class ViewsheetAssemblyAgentControllerTest {
   @Test
   void joinRefusesWhenTheFeatureIsDisabled() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(false);

      ViewsheetAssemblyAgentController controller = controllerWith(feature,
                                                           mock(ViewsheetSessionService.class),
                                                           mock(ViewsheetReadService.class));

      assertThrows(ResponseStatusException.class, () ->
         controller.join(new ViewsheetAssemblyAgentController.JoinRequest("ABCD2345"), principal()));
   }

   /**
    * The join response must carry the session's editorContext through -- otherwise a dropped
    * context doesn't surface as an error, it reads as an ordinary whole-sheet session,
    * indistinguishable from a legitimate toolbar mint, on the exact route an agent reads.
    */
   @Test
   void joinReturnsTheSessionsEditorContext() throws Exception {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      EditorContext ctx = new EditorContext("viewsheetOnLoad", null, null, null);
      JoinSession session = new JoinSession("tok-1", "Viewsheet/vs-1", "alice",
         SheetType.VIEWSHEET, 0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
         "alice", ctx);

      SheetJoinService joinService = mock(SheetJoinService.class);
      Principal agent = principal();
      when(joinService.join(eq("ABCD2345"), eq(agent)))
         .thenReturn(new SheetJoinService.JoinOutcome(session, null));

      ViewsheetAssemblyAgentController controller = controllerWithJoinService(feature, joinService);

      ViewsheetAssemblyAgentController.JoinResponse resp =
         controller.join(new ViewsheetAssemblyAgentController.JoinRequest("ABCD2345"), agent);

      assertEquals(ctx, resp.editorContext());
   }

   @Test
   void modelReturnsTheReadServiceResult() throws Exception {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetModel expected = new ViewsheetModel("vs1", List.of());
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      when(reader.read(rvs)).thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(feature, sessions, reader);

      assertSame(expected, controller.model("tok", principal()));
   }

   /**
    * PC-003 (bug corpus #76350): conditionVocabulary hardcoded {@code sessions.resolve(...)},
    * which forces a VIEWSHEET-typed {@code RuntimeViewsheet} lookup that a worksheet-only session
    * token can never satisfy -- every call from a worksheet session failed with "Viewsheet
    * runtime not found or expired", mislabeling a live worksheet session as an invalid viewsheet
    * one. {@code vocabulary()} takes no arguments and never uses the resolved object, so
    * {@code requireSession()} (sheet-type-agnostic) is enough to keep the same liveness/
    * ownership/pane-scope guarantee without the VIEWSHEET-only lookup.
    */
   @Test
   void conditionVocabularySucceedsForAWorksheetSession() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      AssemblyConditionService conditionService = mock(AssemblyConditionService.class);
      Map<String, Object> vocabulary = Map.of("operators", List.of("date_in"));
      when(conditionService.vocabulary()).thenReturn(vocabulary);

      ViewsheetAssemblyAgentController controller =
         controllerWithConditionService(sessions, conditionService);

      assertSame(vocabulary, controller.conditionVocabulary("tok", principal()));

      verify(sessions).requireSession(eq("tok"), any(Principal.class));
      verify(sessions, never()).resolve(anyString(), any(Principal.class));
   }

   /**
    * A bad {@code assembly} name (item D, corpus follow-on): {@code VSConditionDialogService
    * .getModel} now throws a named {@code IllegalArgumentException} instead of NPE-ing on the
    * dereference of {@code Viewsheet.getAssembly}'s documented {@code null} return. This asserts
    * the controller doesn't swallow or re-wrap that -- it reaches {@code WizControllerErrorHandler}
    * as the same named-field 400 the "not a field of" precedent already gets, never a bare 500.
    */
   @Test
   void browseConditionValuesPropagatesTheNamedFieldErrorForAnUnknownAssembly() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      AssemblyConditionService conditionService = mock(AssemblyConditionService.class);
      doThrow(new IllegalArgumentException("'NoSuchAssembly' is not an assembly in this viewsheet."))
         .when(conditionService).browseValues(anyString(), any(Principal.class), anyString(), anyString());

      ViewsheetAssemblyAgentController controller =
         controllerWithConditionService(sessions, conditionService);

      Exception thrown = assertThrows(IllegalArgumentException.class, () ->
         controller.browseConditionValues("tok", "NoSuchAssembly", "ORDER_DATE", principal()));

      assertTrue(thrown.getMessage().contains("NoSuchAssembly"));
   }

   /**
    * bug-76936 (VFL-010): the read-only selection-state endpoint delegates straight to
    * {@code SelectionRuntimeService.selectionState(...)}, the same GET-no-mutate shape as
    * {@code browseConditionValues}.
    */
   @Test
   void selectionStateReturnsTheServiceResult() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      SelectionRuntimeService selectionService = mock(SelectionRuntimeService.class);
      Map<String, Object> expected = Map.of("assembly", "Region", "computed", true);
      when(selectionService.selectionState(eq("tok"), any(Principal.class), eq("Region")))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller =
         controllerWithSelectionService(sessions, selectionService);

      assertSame(expected, controller.selectionState("tok", "Region", principal()));
   }

   /** Mirrors {@code browseConditionValuesPropagatesTheNamedFieldErrorForAnUnknownAssembly}'s own
    *  assertion style: a named-field error from the service must reach the caller unwrapped. */
   @Test
   void selectionStatePropagatesTheNamedFieldErrorForAnUnknownAssembly() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      SelectionRuntimeService selectionService = mock(SelectionRuntimeService.class);
      doThrow(new IllegalArgumentException("Unknown assembly 'NoSuchAssembly'."))
         .when(selectionService).selectionState(anyString(), any(Principal.class), anyString());

      ViewsheetAssemblyAgentController controller =
         controllerWithSelectionService(sessions, selectionService);

      Exception thrown = assertThrows(IllegalArgumentException.class, () ->
         controller.selectionState("tok", "NoSuchAssembly", principal()));

      assertTrue(thrown.getMessage().contains("NoSuchAssembly"));
   }

   /**
    * detach took the session token and nothing else, so any authenticated caller holding or
    * guessing another user's token could terminate their pairing session. Every other endpoint
    * binds the token to the caller through {@code sessions.resolve(token, user)}; this one
    * accepted {@code Principal} and ignored it. The script controller — which this was clearly
    * copied from — resolves first and only closes on a hit.
    */
   @Test
   void detachRefusesASessionThatIsNotTheCallersOwn() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      when(sessionService.resolve(anyString(), anyString())).thenReturn(null);

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, mock(ViewsheetSessionService.class),
                        mock(ViewsheetReadService.class), sessionService);

      controller.detach("someone-elses-token", principal());

      verify(sessionService, never()).close(anyString());
   }

   @Test
   void detachClosesTheCallersOwnSession() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      when(sessionService.resolve(anyString(), anyString()))
         .thenReturn(mock(JoinSession.class));

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, mock(ViewsheetSessionService.class),
                        mock(ViewsheetReadService.class), sessionService);

      controller.detach("my-token", principal());

      verify(sessionService).close("my-token");
   }

   /**
    * Task 1 (layout implementation plan, Phase 0): {@code LayoutSessionService} caches a preview
    * clone per session token, and this is the one real detach hook every wiz viewsheet session
    * already closes through -- so a layout clone must be flushed here rather than through a
    * second, parallel cleanup path.
    */
   @Test
   void detachDisposesTheLayoutSessionCacheForTheClosedToken() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      when(sessionService.resolve(anyString(), anyString()))
         .thenReturn(mock(JoinSession.class));
      LayoutSessionService layoutSessionService = mock(LayoutSessionService.class);

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, mock(ViewsheetSessionService.class),
                        mock(ViewsheetReadService.class), sessionService, layoutSessionService);

      controller.detach("my-token", principal());

      verify(layoutSessionService).disposeAll("my-token");
   }

   /**
    * A refused detach (not the caller's own session) must not dispose anything -- naming a
    * token that resolves to someone else's session should not let an outsider flush a layout
    * clone they never opened.
    */
   @Test
   void detachRefusalDoesNotDisposeTheLayoutSessionCache() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      when(sessionService.resolve(anyString(), anyString())).thenReturn(null);
      LayoutSessionService layoutSessionService = mock(LayoutSessionService.class);

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, mock(ViewsheetSessionService.class),
                        mock(ViewsheetReadService.class), sessionService, layoutSessionService);

      controller.detach("someone-elses-token", principal());

      verify(layoutSessionService, never()).disposeAll(anyString());
   }

   /** C2(a): detach must also notify the tab bar the agent is no longer attached. */
   @Test
   void detachNotifiesTabBar() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      JoinSession session = mock(JoinSession.class);
      when(sessionService.resolve(anyString(), anyString())).thenReturn(session);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, sessionService, broadcast);

      controller.detach("my-token", principal());

      verify(broadcast).sendAgentInactive(session);
   }

   /** A refused detach must not notify the tab bar -- there is no ended session to report. */
   @Test
   void detachRefusalDoesNotNotifyTabBar() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      SheetSessionService sessionService = mock(SheetSessionService.class);
      when(sessionService.resolve(anyString(), anyString())).thenReturn(null);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);

      ViewsheetAssemblyAgentController controller =
         controllerWith(feature, sessionService, broadcast);

      controller.detach("someone-elses-token", principal());

      verify(broadcast, never()).sendAgentInactive(any());
   }

   /**
    * {@code list_viewsheet_properties} / {@code get_viewsheet_properties} /
    * {@code set_viewsheet_properties} delegate straight through to {@link SheetPropertyService},
    * exactly as the assembly property trio delegates to {@link AssemblyPropertyService} — no
    * assembly name in the request, since the target is the sheet itself.
    */
   @Test
   void listViewsheetPropertiesDelegatesToTheService() throws Exception {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      Map<String, Object> expected = Map.of("properties", List.of());
      when(propertyService.list(eq("tok"), any(Principal.class))).thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(propertyService);

      assertSame(expected, controller.listViewsheetProperties("tok", principal()));
   }

   @Test
   void getViewsheetPropertiesDelegatesToTheService() throws Exception {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      Map<String, Object> expected = Map.of("desc", "hello");
      when(propertyService.get(eq("tok"), any(Principal.class), eq(false))).thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(propertyService);

      assertSame(expected, controller.getViewsheetProperties("tok", false, principal()));
   }

   @Test
   void setViewsheetPropertiesDelegatesToTheService() throws Exception {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(propertyService);
      Map<String, Object> patch = Map.of("desc", "new");

      controller.setViewsheetProperties(
         "tok", new ViewsheetAssemblyAgentController.ViewsheetPropertyPatchRequest(patch),
         "link", principal());

      verify(propertyService).set(eq("tok"), any(Principal.class), eq(patch), eq("link"));
   }

   /**
    * {@code list_hyperlink_targets} — the query params are forwarded exactly as received and the
    * service's return value passes through unchanged, matching every other read endpoint in this
    * file.
    */
   @Test
   void listHyperlinkTargetsDelegatesToTheService() throws Exception {
      AssemblyHyperlinkService hyperlinkService = mock(AssemblyHyperlinkService.class);
      Map<String, Object> expected = Map.of("targets", List.of(), "truncated", false);
      when(hyperlinkService.listLinkTargets(eq("tok"), any(Principal.class), eq("Reports"),
                                            eq("detail"), eq(50)))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(hyperlinkService);

      assertSame(expected, controller.listHyperlinkTargets(
         "tok", "Reports", "detail", 50, principal()));
   }

   /**
    * {@code get_hyperlink}'s {@code axis}/{@code emptyPlotLink} query params reach the
    * {@code Region} the service reads with — the same two fields {@code set_hyperlink}'s
    * {@code HyperlinkRequest.region()} already threads through, previously missing only from this
    * GET mapping (parity audit L7, Group F).
    */
   @Test
   void getHyperlinkThreadsAxisAndEmptyPlotLinkIntoTheRegion() throws Exception {
      AssemblyHyperlinkService hyperlinkService = mock(AssemblyHyperlinkService.class);
      Map<String, Object> expected = Map.of("linkType", "web");
      when(hyperlinkService.read(eq("tok"), any(Principal.class), eq("Chart1"),
         eq(new AssemblyHyperlinkService.Region(
            null, null, null, true, false, false, true))))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(hyperlinkService);

      assertSame(expected, controller.getHyperlink(
         "tok", "Chart1", null, null, null, true, false, false, true, principal()));
   }

   /**
    * {@code get_hyperlink text:true} must reach the {@code Region} the service reads with, as
    * {@code HyperlinkRequest.region()} already does for the write; the GET mapping used to
    * hardcode {@code text=false}, so a text-element link written by set_hyperlink could not be
    * read back (bug #79852).
    */
   @Test
   void getHyperlinkThreadsTextIntoTheRegion() throws Exception {
      AssemblyHyperlinkService hyperlinkService = mock(AssemblyHyperlinkService.class);
      Map<String, Object> expected = Map.of("linkType", "web", "text", true);
      when(hyperlinkService.read(eq("tok"), any(Principal.class), eq("Chart1"),
         eq(new AssemblyHyperlinkService.Region(
            null, null, "SALES", false, true, false, false))))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(hyperlinkService);

      assertSame(expected, controller.getHyperlink(
         "tok", "Chart1", null, null, "SALES", false, true, false, false, principal()));
   }

   /**
    * A refused patch (a bad key, or the {@code vsScriptPane} refusal) must surface as the same
    * named-field {@code IllegalArgumentException} the global {@code WizControllerErrorHandler}
    * turns into a 400 — never a bare 500 that reads as a server bug.
    */
   @Test
   void aRefusedPatchPropagatesTheNamedFieldError() throws Exception {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      doThrow(new IllegalArgumentException("'vsScriptPane' is not settable ... use update_script."))
         .when(propertyService).set(anyString(), any(Principal.class), anyMap(), anyString());

      ViewsheetAssemblyAgentController controller = controllerWith(propertyService);
      Map<String, Object> patch = Map.of("vsScriptPane", Map.of());

      Exception thrown = assertThrows(IllegalArgumentException.class, () ->
         controller.setViewsheetProperties(
            "tok", new ViewsheetAssemblyAgentController.ViewsheetPropertyPatchRequest(patch),
            "", principal()));

      assertTrue(thrown.getMessage().contains("update_script"));
   }

   /**
    * {@code sheetType} is reported by {@link SheetOpenService} through the {@link JoinSession} it
    * returns, never inferred by the controller — a plugin that guesses the runtime type files the
    * session under the wrong key and overwrites a live one while reporting success.
    */
   @Test
   void openBaseWorksheetReturnsTheJoinShapeWithSheetTypeReported() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      when(openService.openBaseWorksheet(eq("tok-vs"), any(), eq(false)))
         .thenReturn(new JoinSession("tok-ws", "ws-runtime-1", "alice", SheetType.WORKSHEET,
                                     0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                     "alice", null));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      var response = controller.openBaseWorksheet("tok-vs", null, principal());

      assertEquals("tok-ws", response.sessionToken());
      assertEquals("ws-runtime-1", response.runtimeId());
      // Reported by the server, never inferred: a plugin that guesses the runtime type files the
      // session under the wrong key and overwrites a live one while reporting success.
      assertEquals("worksheet", response.sheetType());
   }

   /**
    * PSM-006: a body-less request (a client predating this field, or the plugin's own default)
    * must default {@code force} to false, not throw on a null body.
    */
   @Test
   void openBaseWorksheetDefaultsForceToFalseWhenTheRequestBodyIsAbsent() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      when(openService.openBaseWorksheet(eq("tok-vs"), any(), eq(false)))
         .thenReturn(new JoinSession("tok-ws", "ws-runtime-1", "alice", SheetType.WORKSHEET,
                                     0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                     "alice", null));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      controller.openBaseWorksheet("tok-vs", null, principal());

      verify(openService).openBaseWorksheet(eq("tok-vs"), any(Principal.class), eq(false));
   }

   /** PSM-006: {@code force:true} in the request body must reach the service as {@code true}. */
   @Test
   void openBaseWorksheetPassesForceTrueThrough() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      when(openService.openBaseWorksheet(eq("tok-vs"), any(), eq(true)))
         .thenReturn(new JoinSession("tok-ws", "ws-runtime-1", "alice", SheetType.WORKSHEET,
                                     0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                     "alice", null));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      controller.openBaseWorksheet(
         "tok-vs", new ViewsheetAssemblyAgentController.OpenBaseWorksheetRequest(true),
         principal());

      verify(openService).openBaseWorksheet(eq("tok-vs"), any(Principal.class), eq(true));
   }

   /**
    * {@code openBaseWorksheet} is the second {@code JoinResponse} construction site in this
    * file (the first is {@link #join}) -- easy to miss because the file's other
    * {@code openBaseWorksheet} test above stubs a {@code null} editorContext, which a
    * hardcoded {@code null} in the controller would satisfy just as well. Stubbing a non-null
    * context here means only a real echo of {@code session.editorContext()} can pass.
    */
   @Test
   void openBaseWorksheetReturnsTheSessionsEditorContext() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      EditorContext ctx = new EditorContext("assemblyMain", "Chart1", null, null);
      when(openService.openBaseWorksheet(eq("tok-vs"), any(), eq(false)))
         .thenReturn(new JoinSession("tok-ws", "ws-runtime-1", "alice", SheetType.WORKSHEET,
                                     0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                     "alice", ctx));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      var response = controller.openBaseWorksheet("tok-vs", null, principal());

      assertEquals(ctx, response.editorContext());
   }

   @Test
   void openSheetRelaysTheOpenWarningsAndTheSessionShape() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      JoinSession session = new JoinSession("tok-ws", "ws-runtime-1", "alice", SheetType.WORKSHEET,
                                            0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                            "alice", null);
      when(openService.openSavedSheet(eq("tok-acting"), any(), eq(SheetType.WORKSHEET),
                                      eq("Sales/Orders"), isNull(), eq(false)))
         .thenReturn(new SheetOpenService.OpenedSheet(session, List.of("Failed to update A")));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      var response = controller.openSheet(
         new ViewsheetAssemblyAgentController.OpenSheetRequest(
            "tok-acting", "worksheet", "Sales/Orders", null, null),
         principal());

      assertEquals("tok-ws", response.sessionToken());
      assertEquals("ws-runtime-1", response.runtimeId());
      assertEquals("worksheet", response.sheetType());
      assertEquals(List.of("Failed to update A"), response.warnings());
   }

   @Test
   void openSheetReturnsEmptyWarningsForACleanOpen() throws Exception {
      SheetOpenService openService = mock(SheetOpenService.class);
      JoinSession session = new JoinSession("tok-vs", "vs-runtime-1", "alice", SheetType.VIEWSHEET,
                                            0L, 1000L, JoinSession.ConnectionMode.PAIRED, "sock-1",
                                            "alice", null);
      when(openService.openSavedSheet(eq("tok-acting"), any(), eq(SheetType.VIEWSHEET),
                                      eq("Sales/Dash"), isNull(), eq(false)))
         .thenReturn(new SheetOpenService.OpenedSheet(session, List.of()));

      var response = controllerWith(openService).openSheet(
         new ViewsheetAssemblyAgentController.OpenSheetRequest(
            "tok-acting", "viewsheet", "Sales/Dash", null, null),
         principal());

      assertEquals("viewsheet", response.sheetType());
      assertTrue(response.warnings().isEmpty());
   }

   /** Feature enabled, only {@code openService} wired -- for the open_base_worksheet test. */
   private static ViewsheetAssemblyAgentController controllerWith(SheetOpenService openService) {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          openService,
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   private static ViewsheetAssemblyAgentController controllerWith(SheetAgentFeature feature,
                                                          ViewsheetSessionService sessions,
                                                          ViewsheetReadService reader)
   {
      return controllerWith(feature, sessions, reader, mock(SheetSessionService.class));
   }

   /** Feature as given, only {@code joinService} wired -- for the successful-join test. */
   private static ViewsheetAssemblyAgentController controllerWithJoinService(
      SheetAgentFeature feature, SheetJoinService joinService)
   {
      return new ViewsheetAssemblyAgentController(feature, joinService,
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   private static ViewsheetAssemblyAgentController controllerWith(SheetAgentFeature feature,
                                                          ViewsheetSessionService sessions,
                                                          ViewsheetReadService reader,
                                                          SheetSessionService sessionService)
   {
      return controllerWith(feature, sessions, reader, sessionService,
                            mock(LayoutSessionService.class));
   }

   /** Overload that exposes {@code layoutSessionService} -- for the detach/disposeAll tests. */
   private static ViewsheetAssemblyAgentController controllerWith(SheetAgentFeature feature,
                                                          ViewsheetSessionService sessions,
                                                          ViewsheetReadService reader,
                                                          SheetSessionService sessionService,
                                                          LayoutSessionService layoutSessionService)
   {
      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          sessionService, sessions, reader,
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          layoutSessionService,
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Overload that exposes {@code broadcast} -- for the detach tab-bar-notification test. */
   private static ViewsheetAssemblyAgentController controllerWith(SheetAgentFeature feature,
                                                          SheetSessionService sessionService,
                                                          SheetAgentBroadcastService broadcast)
   {
      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          sessionService, mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          broadcast,
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, {@code sessions} and {@code conditionService} wired -- for the
    * conditionVocabulary worksheet-session test. */
   private static ViewsheetAssemblyAgentController controllerWithConditionService(
      ViewsheetSessionService sessions, AssemblyConditionService conditionService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          conditionService,
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   private static ViewsheetAssemblyAgentController controllerWithSelectionService(
      ViewsheetSessionService sessions, SelectionRuntimeService selectionService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          selectionService,
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, only {@code propertyService} wired -- for the property-trio tests. */
   private static ViewsheetAssemblyAgentController controllerWith(
      SheetPropertyService propertyService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          propertyService,
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, only {@code hyperlinkService} wired -- for the hyperlink-targets test. */
   private static ViewsheetAssemblyAgentController controllerWith(
      AssemblyHyperlinkService hyperlinkService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          hyperlinkService,
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /**
    * Regression for the highlight header-cell defect: omitting {@code row}/{@code col} must
    * reach {@link AssemblyHighlightService} as a {@code null} Region, not
    * {@code Region(0, 0, ...)}. A non-null Region there skips the service's fall-forward to the
    * first data cell, so every call that named no location landed on a table's header — which
    * has no highlightable fields — and was refused. An explicit {@code row}/{@code col} of 0 must
    * still arrive as a real Region: the caller asked for that cell, and second-guessing it would
    * highlight somewhere they did not request.
    */
   @Test
   void listHighlightsPassesANullRegionWhenNoLocationWasNamed() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);

      controller.listHighlights("tok", "Table1", null, null, null, null, null, principal());

      verify(highlightService).list(eq("tok"), any(Principal.class), eq("Table1"),
                                    isNull());
   }

   @Test
   void listHighlightsPassesARealRegionWhenALocationWasNamed() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);

      controller.listHighlights("tok", "Table1", 1, 1, null, null, null, principal());

      verify(highlightService).list(eq("tok"), any(Principal.class), eq("Table1"),
                                    eq(new AssemblyHighlightService.Region(1, 1, null, false,
                                                                          false)));
   }

   /**
    * {@code axis}/{@code text} were hardcoded {@code false} regardless of the caller's request —
    * the Region/service layer already supported them, but the wiz REST wire layer never forwarded
    * them (L8 parity finding 2).
    */
   @Test
   void listHighlightsPassesAxisAndTextRegionFlagsThrough() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);

      controller.listHighlights("tok", "Chart1", null, null, "Sum(Sales)", true, false,
                                principal());

      verify(highlightService).list(eq("tok"), any(Principal.class), eq("Chart1"),
                                    eq(new AssemblyHighlightService.Region(null, null,
                                                                          "Sum(Sales)", true,
                                                                          false)));
   }

   /**
    * {@code colName} is a standalone address, not a qualifier on {@code row}/{@code col} — a
    * chart has no rows or columns, so picking one of its measures to highlight is addressed by
    * {@code colName} alone, with {@code row}/{@code col} both omitted. An earlier version of
    * {@code highlightRegion} checked only {@code row}/{@code col} for null and dropped a
    * {@code colName}-only address into the "no location named" branch, silently losing it.
    */
   @Test
   void listHighlightsPassesARealRegionWhenOnlyColNameWasNamed() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);

      controller.listHighlights("tok", "Chart1", null, null, "Sum(Sales)", null, null,
                                principal());

      verify(highlightService).list(eq("tok"), any(Principal.class), eq("Chart1"),
                                    eq(new AssemblyHighlightService.Region(null, null,
                                                                          "Sum(Sales)", false,
                                                                          false)));
   }

   /** Same signal, reached through {@code HighlightRequest.region()} for set/delete. */
   @Test
   void setHighlightPassesANullRegionWhenNoLocationWasNamed() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of()));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "HighRevenue", null, "#FFDDDD", null, List.of(),
         false, false, null, null);

      controller.setHighlight("tok", request, "", principal());

      verify(highlightService).set(eq("tok"), any(Principal.class), eq("Table1"), isNull(),
                                   any(), eq(false), eq(""), isNull(), isNull());
   }

   /** Bug #78406: delete relays the warnings mutate captured, like set; clean stays an empty 200. */
   @Test
   void deleteHighlightRelaysTheCapturedWarnings() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.delete(any(), any(), any(), any(), any(), any()))
         .thenReturn(List.of("script failed"));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "Old", null, null, null, List.of(), false, false, null, null);

      assertEquals(java.util.Map.of("warnings", List.of("script failed")),
                   controller.deleteHighlight("tok", request, "", principal()));
   }

   @Test
   void deleteHighlightIsAnEmptyBodyWhenNothingWarned() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.delete(any(), any(), any(), any(), any(), any()))
         .thenReturn(List.of());
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "Old", null, null, null, List.of(), false, false, null, null);

      assertNull(controller.deleteHighlight("tok", request, "", principal()));
   }

   @Test
   void setHighlightPassesARealRegionWhenALocationWasNamed() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of()));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", 0, 0, null, null, null, "HighRevenue", null, "#FFDDDD", null, List.of(), false,
         false, null, null);

      controller.setHighlight("tok", request, "", principal());

      verify(highlightService).set(eq("tok"), any(Principal.class), eq("Table1"),
                                   eq(new AssemblyHighlightService.Region(0, 0, null, false,
                                                                          false)),
                                   any(), eq(false), eq(""), isNull(), isNull());
   }

   /** Same wiring for {@code set}, reached through {@code HighlightRequest.region()}. */
   @Test
   void setHighlightPassesAxisAndTextRegionFlagsThrough() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of()));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Chart1", null, null, "Sum(Sales)", false, true, "HighRevenue", null, "#FFDDDD", null,
         List.of(), false, false, null, null);

      controller.setHighlight("tok", request, "", principal());

      verify(highlightService).set(eq("tok"), any(Principal.class), eq("Chart1"),
                                   eq(new AssemblyHighlightService.Region(null, null, "Sum(Sales)",
                                                                          false, true)),
                                   any(), eq(false), eq(""), isNull(), isNull());
   }

   /** L8 parity finding 1: a {@code fontInfo} on the request reaches the built {@code Highlight}. */
   @Test
   void setHighlightBuildsTheHighlightsFontFromTheRequest() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of()));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var font = new ViewsheetAssemblyAgentController.FontRequest(
         "Arial", 12, true, false, true, false);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "HighRevenue", null, "#FFDDDD", font, List.of(),
         false, false, null, null);

      controller.setHighlight("tok", request, "", principal());

      ArgumentCaptor<AssemblyHighlightService.Highlight> captor =
         ArgumentCaptor.forClass(AssemblyHighlightService.Highlight.class);
      verify(highlightService).set(eq("tok"), any(Principal.class), eq("Table1"), isNull(),
                                   captor.capture(), eq(false), eq(""), isNull(), isNull());
      inetsoft.web.adhoc.model.FontInfo built = captor.getValue().font();
      assertNotNull(built);
      assertEquals("Arial", built.getFontFamily());
      assertEquals("12", built.getFontSize());
      assertEquals("bold", built.getFontWeight());
      assertEquals("normal", built.getFontStyle());
      assertEquals("underline", built.getFontUnderline());
      assertEquals("normal", built.getFontStrikethrough());
   }

   @Test
   void setHighlightReturnsOkWithoutAWarningKeyWhenThereAreNone() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of()));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "HighRevenue", null, "#FFDDDD", null, List.of(),
         false, false, null, null);

      Map<String, Object> out = controller.setHighlight("tok", request, "", principal());

      assertEquals(Boolean.TRUE, out.get("ok"));
      assertFalse(out.containsKey("warning"));
   }

   /** Bug #82309: newName/position reach the service and the applied values are echoed back. */
   @Test
   void setHighlightPassesNewNameAndPositionAndEchoesWhatWasApplied() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of(), "B2", 1));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "B", null, "#FFDDDD", null, List.of(),
         false, true, "B2", 1);

      Map<String, Object> out = controller.setHighlight("tok", request, "", principal());

      verify(highlightService).set(eq("tok"), any(Principal.class), eq("Table1"), isNull(),
                                   any(), eq(true), eq(""), eq("B2"), eq(1));
      assertEquals("B2", out.get("renamedTo"));
      assertEquals(1, out.get("position"));
   }

   /** Bug #78567: the plugin relays this field, so its name and joining are the contract. */
   @Test
   void setHighlightReturnsTheJoinedWarningsUnderWarning() throws Exception {
      AssemblyHighlightService highlightService = mock(AssemblyHighlightService.class);
      when(highlightService.set(any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
         .thenReturn(new AssemblyHighlightService.SetResult(List.of("a", "b")));
      ViewsheetAssemblyAgentController controller = controllerWith(highlightService);
      var request = new ViewsheetAssemblyAgentController.HighlightRequest(
         "Table1", null, null, null, null, null, "HighRevenue", null, "#FFDDDD", null, List.of(),
         false, false, null, null);

      Map<String, Object> out = controller.setHighlight("tok", request, "", principal());

      assertEquals(Boolean.TRUE, out.get("ok"));
      assertEquals("a b", out.get("warning"));
   }


   /**
    * The hierarchy-dimension routes. Worth pinning at this layer for the same reason as the
    * target-line routes (bug #76770): the field has no other way in, so a route that bound its
    * request record wrongly would put the caller back where bug #76771 found them.
    */
   @Test
   void listHierarchyDimensionsCallsThrough() throws Exception {
      HierarchyDimensionService hierarchyService = mock(HierarchyDimensionService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(hierarchyService);

      controller.listHierarchyDimensions("tok", "Chart1", principal());

      verify(hierarchyService).list(eq("tok"), any(Principal.class), eq("Chart1"));
   }

   @Test
   void addHierarchyDimensionForwardsEveryField() throws Exception {
      HierarchyDimensionService hierarchyService = mock(HierarchyDimensionService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(hierarchyService);

      controller.addHierarchyDimension(
         "tok",
         new ViewsheetAssemblyAgentController.HierarchyDimensionRequest(
            "Chart1", List.of("Country", "State", "City"), List.of("", "", "")),
         "", principal());

      verify(hierarchyService).add(eq("tok"), any(Principal.class), eq("Chart1"),
                                   eq(List.of("Country", "State", "City")),
                                   eq(List.of("", "", "")), eq(""));
   }

   @Test
   void removeHierarchyDimensionForwardsItsIndex() throws Exception {
      HierarchyDimensionService hierarchyService = mock(HierarchyDimensionService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(hierarchyService);

      controller.removeHierarchyDimension(
         "tok",
         new ViewsheetAssemblyAgentController.HierarchyDimensionDeleteRequest("Chart1", 1),
         "", principal());

      verify(hierarchyService).remove(eq("tok"), any(Principal.class), eq("Chart1"), eq(1), eq(""));
   }

   /**
    * The target-line routes. Worth pinning at this layer because the whole point of the tool
    * family is that the field has no other way in: a route that bound its request record wrongly
    * would put the caller back where VCG-007 found them, with no path at all.
    */
   @Test
   void listChartTargetLinesCallsThrough() throws Exception {
      ChartTargetLineService targetService = mock(ChartTargetLineService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(targetService);

      controller.listChartTargetLines("tok", "Chart1", principal());

      verify(targetService).list(eq("tok"), any(Principal.class), eq("Chart1"));
   }

   @Test
   void addChartTargetLineForwardsEveryField() throws Exception {
      ChartTargetLineService targetService = mock(ChartTargetLineService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(targetService);

      controller.addChartTargetLine(
         "tok",
         new ViewsheetAssemblyAgentController.TargetLineRequest(
            "Chart1", "Sum(Total)", "50000", "Goal {0}", "dashed", "#cc0000", "#c8e6c9",
            "#ffcdd2"),
         "", principal());

      verify(targetService).add(eq("tok"), any(Principal.class), eq("Chart1"), eq("Sum(Total)"),
                                eq("50000"), eq("Goal {0}"), eq("dashed"), eq("#cc0000"),
                                eq("#c8e6c9"), eq("#ffcdd2"), eq(""));
   }

   @Test
   void addChartStatisticsTargetForwardsFillsAndPercentageOf() throws Exception {
      ChartTargetLineService targetService = mock(ChartTargetLineService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(targetService);

      controller.addChartStatisticsTarget(
         "tok",
         new ViewsheetAssemblyAgentController.StatisticsTargetRequest(
            "Chart1", "Sum(Total)", "percentage", "80", null, true, "L", "dashed", "#cc0000",
            "#c8e6c9", "#ffcdd2", "Max"),
         "", principal());

      verify(targetService).addStatistics(
         eq("tok"), any(Principal.class), eq("Chart1"), eq("Sum(Total)"), eq("percentage"),
         eq("80"), isNull(), eq(true), eq("L"), eq("dashed"), eq("#cc0000"), eq("#c8e6c9"),
         eq("#ffcdd2"), eq("Max"), eq(""));
   }

   @Test
   void removeChartTargetLineForwardsItsIndexes() throws Exception {
      ChartTargetLineService targetService = mock(ChartTargetLineService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(targetService);

      controller.removeChartTargetLine(
         "tok",
         new ViewsheetAssemblyAgentController.TargetLineDeleteRequest("Chart1", List.of(0, 2)),
         "", principal());

      verify(targetService).remove(eq("tok"), any(Principal.class), eq("Chart1"),
                                   eq(List.of(0, 2)), eq(""));
   }

   @Test
   void editChartTargetForwardsTheIndexAndOnlyTheGivenFields() throws Exception {
      ChartTargetLineService targetService = mock(ChartTargetLineService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(targetService);

      controller.editChartTarget(
         "tok",
         new ViewsheetAssemblyAgentController.EditTargetRequest(
            "Chart1", 1, null, null, "#cc0000", null, null, null, null, null, null, null, "1500000",
            null, null, null, null, null, null, null),
         "", principal());

      ArgumentCaptor<ChartTargetLineService.EditFields> fields =
         ArgumentCaptor.forClass(ChartTargetLineService.EditFields.class);
      verify(targetService).edit(eq("tok"), any(Principal.class), eq("Chart1"), eq(1),
                                 fields.capture(), eq(""));
      assertEquals(List.of("lineColor", "to"), fields.getValue().given());
      assertEquals("1500000", fields.getValue().to());
   }

   /** Feature enabled, only {@code targetService} wired -- for the target-line route tests. */
   private static ViewsheetAssemblyAgentController controllerWith(
      ChartTargetLineService targetService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          targetService,
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, only {@code highlightService} wired -- for the highlight-region tests. */
   private static ViewsheetAssemblyAgentController controllerWith(
      AssemblyHighlightService highlightService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          highlightService,
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, only {@code hierarchyDimensionService} wired -- for the hierarchy-dimension
    *  route tests. */
   private static ViewsheetAssemblyAgentController controllerWith(
      HierarchyDimensionService hierarchyDimensionService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          hierarchyDimensionService,
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Feature enabled, {@code sessions}/{@code viewsheetService}/{@code broadcast} wired -- for the save tests. */
   private static ViewsheetAssemblyAgentController controllerWith(
      ViewsheetSessionService sessions,
      inetsoft.analytic.composition.ViewsheetService viewsheetService,
      SheetAgentBroadcastService broadcast)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          viewsheetService,
                                          broadcast,
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   private static ViewsheetAssemblyAgentController controllerWith(
      ViewsheetSessionService sessions,
      inetsoft.analytic.composition.ViewsheetService viewsheetService,
      SheetAgentBroadcastService broadcast,
      inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService viewsheetPropertyDialogService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          viewsheetService,
                                          broadcast,
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          viewsheetPropertyDialogService, null, null);
   }

   /** Feature enabled, {@code sessions}/{@code propertyService} wired -- for the
    *  set_viewsheet_data_source / convert_data_source_to_worksheet tests, which need both a
    *  live {@code sessions.resolve} (to reach resolveDataSourceEntry's own AssetRepository
    *  probe) and a mock to verify delegation into {@link SheetPropertyService}. */
   private static ViewsheetAssemblyAgentController controllerWith(
      ViewsheetSessionService sessions, SheetPropertyService propertyService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          propertyService,
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /** Same as the two-arg {@code controllerWith(sessions, propertyService)} above, but with
    *  {@code broadcast} also caller-supplied -- for the set_viewsheet_data_source Toolbox/Data
    *  panel refresh tests, which need to verify calls into {@link SheetAgentBroadcastService}. */
   private static ViewsheetAssemblyAgentController controllerWith(
      ViewsheetSessionService sessions, SheetPropertyService propertyService,
      SheetAgentBroadcastService broadcast)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          propertyService,
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          broadcast,
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class), mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   // ---------------------------------------------------------------------------
   // create_viewsheet -- closes the create half of PVA-007/bug 76332 that
   // attach_base_worksheet (PR #4900) explicitly deferred.
   // ---------------------------------------------------------------------------

   @Test
   void createViewsheetPassesNoDataSourceWhenBodyNamesNone() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      JoinSession created = new JoinSession("tok-vs-new", "vs-runtime-new", "alice~;~host-org",
         SheetType.VIEWSHEET, 0L, SheetSessionService.TTL_MILLIS,
         JoinSession.ConnectionMode.PAIRED, "sock-1", "alice-browser", null);

      SheetOpenService openService = mock(SheetOpenService.class);
      when(openService.createViewsheet(eq("tok-acting"), eq(agent), isNull()))
         .thenReturn(created);

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      ViewsheetAssemblyAgentController.JoinResponse response = controller.createViewsheet(
         new ViewsheetAssemblyAgentController.CreateViewsheetRequest(
            "tok-acting", null, null, null, null, null),
         agent);

      assertEquals("viewsheet", response.sheetType());
      assertEquals("vs-runtime-new", response.runtimeId());
      verify(openService).createViewsheet(eq("tok-acting"), eq(agent), isNull());
   }

   /**
    * Field-presence validation in resolveDataSourceEntry() runs BEFORE any repository access, so
    * this is fully testable without a live AssetRepository -- unlike a real logicalModel/
    * physicalTable resolution, which needs one and is exercised instead by
    * attach_base_worksheet's own tests against a mocked AssetRepository (both endpoints share
    * this exact resolveDataSourceEntry() code path, so that coverage carries over).
    */
   @Test
   void createViewsheetRefusesPhysicalTableMissingTableBeforeCallingSheetOpenService() {
      Principal agent = TestPrincipals.user("alice", "host-org");

      SheetOpenService openService = mock(SheetOpenService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.createViewsheet(
            new ViewsheetAssemblyAgentController.CreateViewsheetRequest(
               "tok-acting", null, null, "physicalTable", "Examples", null),
            agent));
      assertTrue(ex.getMessage().contains("table"));
      verifyNoInteractions(openService);
   }

   /**
    * Regression: the caret check on {@code path} lives in resolveDataSourceEntry() itself
    * (shared by both endpoints) precisely so create_viewsheet also gets it -- it used to be
    * checked only inside attach_base_worksheet's own body, leaving this sibling endpoint able to
    * build an AssetEntry whose orgID would be corrupted on any later
    * AssetEntry.createAssetEntry(identifier) round-trip. See the caret test alongside
    * attach_base_worksheet's own tests for the corruption mechanism.
    */
   @Test
   void createViewsheetRefusesAPathContainingACaretBeforeCallingSheetOpenService() {
      Principal agent = TestPrincipals.user("alice", "host-org");

      SheetOpenService openService = mock(SheetOpenService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.createViewsheet(
            new ViewsheetAssemblyAgentController.CreateViewsheetRequest(
               "tok-acting", "Sample^WS", null, "worksheet", null, null),
            agent));
      assertTrue(ex.getMessage().contains("path"));
      verifyNoInteractions(openService);
   }

   @Test
   void createViewsheetWrapsAnIllegalArgumentExceptionFromSheetOpenServiceAsPairingException()
      throws Exception
   {
      Principal agent = TestPrincipals.user("alice", "host-org");

      SheetOpenService openService = mock(SheetOpenService.class);
      when(openService.createViewsheet(any(), any(), any()))
         .thenThrow(new IllegalArgumentException("no data source was given and..."));

      ViewsheetAssemblyAgentController controller = controllerWith(openService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.createViewsheet(
            new ViewsheetAssemblyAgentController.CreateViewsheetRequest(
               "tok-acting", null, null, null, null, null),
            agent));
      assertTrue(ex.getMessage().contains("no data source was given"));
   }

   // ---------------------------------------------------------------------------
   // save -- PVA-001: no save-as for a first-time (never-saved) viewsheet
   // ---------------------------------------------------------------------------

   /**
    * Regression for Bug PVA-001: {@code save()} used to take no request body at all and refuse
    * unconditionally when the viewsheet's entry was still {@code TEMPORARY_SCOPE} -- there was no
    * way to name-and-save a first-time viewsheet through this tool. With a {@code name} supplied,
    * save must build a {@code GLOBAL_SCOPE} {@link AssetEntry} and persist under it, mirroring
    * {@code WorksheetAgentController.save()}'s already-working Save-As.
    */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveWithNameOnATemporaryEntrySavesAsANewGlobalAsset() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(3);
      when(rvs.getID()).thenReturn("rt-vs-1");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);

      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, viewsheetService, broadcast);

      try(org.mockito.MockedStatic<inetsoft.web.AutoSaveUtils> autoSave =
             mockStatic(inetsoft.web.AutoSaveUtils.class))
      {
         controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest("agent_vs_1", null), agent);

         ArgumentCaptor<AssetEntry> captor = ArgumentCaptor.forClass(AssetEntry.class);
         verify(viewsheetService).setViewsheet(any(), captor.capture(), any(), eq(true), eq(true));
         assertEquals(AssetRepository.GLOBAL_SCOPE, captor.getValue().getScope());
         assertEquals(AssetEntry.Type.VIEWSHEET, captor.getValue().getType());
         assertEquals("agent_vs_1", captor.getValue().getPath());
         verify(rvs).setEntry(captor.getValue());
         verify(rvs).setSavePoint(3);
         verify(broadcast).broadcastSave(eq(rvs), eq("rt-vs-1"), eq(agent));
      }
   }

   /**
    * Regression for the autosave-orphan gap the audit flagged: {@code SaveViewsheetDialogService
    * .saveViewsheet} (the UI's own commit path) deletes the pre-save entry's autosave draft
    * whenever that entry was still {@code TEMPORARY_SCOPE} -- this agent path never did, leaving
    * an orphaned draft file behind on every first save.
    */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveOutOfTemporaryScopeDeletesTheOldEntrysAutosaveDraft() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(3);
      when(rvs.getID()).thenReturn("rt-vs-1");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      try(org.mockito.MockedStatic<inetsoft.web.AutoSaveUtils> autoSave =
             mockStatic(inetsoft.web.AutoSaveUtils.class))
      {
         controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest("agent_vs_1", null), agent);

         autoSave.verify(() -> inetsoft.web.AutoSaveUtils.deleteAutoSaveFile(tempEntry, agent));
      }
   }

   /** Companion negative case: an ordinary re-save of an already-permanent entry must not touch
    *  the autosave draft -- there is no first-save transition to clean up after. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveOnAnAlreadyPermanentEntryDoesNotDeleteAnAutosaveDraft() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(1);
      when(rvs.getID()).thenReturn("rt-vs-2");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      try(org.mockito.MockedStatic<inetsoft.web.AutoSaveUtils> autoSave =
             mockStatic(inetsoft.web.AutoSaveUtils.class))
      {
         controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);

         autoSave.verifyNoInteractions();
      }
   }

   /** Companion negative case: the original refusal must survive when no name is supplied. */
   @Test
   void saveWithoutNameOnATemporaryEntryStillFailsLoud() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      assertThrows(PairingException.class, () -> controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent));
   }

   /** A plain save on an already-saved viewsheet (no name) must keep saving in-place. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveWithoutNameOnAnAlreadySavedEntrySavesInPlace() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(1);
      when(rvs.getID()).thenReturn("rt-vs-2");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);

      verify(viewsheetService).setViewsheet(any(), eq(savedEntry), any(), eq(true), eq(true));
      verify(rvs).setEntry(savedEntry);
   }

   /**
    * Regression: {@code name} is documented (this class's own javadoc, and the plugin's
    * {@code viewsheetTools.ts} description) to accept a full folder path like
    * {@code "My Folder/agent_vs_1"} -- {@code '/'} is a legal, expected separator here, unlike
    * the Composer's own save dialog, whose alias field only ever sees the LEAF name (the folder
    * is chosen separately there via {@code selectFolder()}). Only the leaf segment is validated
    * for banned characters/start character; the path separator itself must not be refused.
    */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveAcceptsALegalFolderPath() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(3);
      when(rvs.getID()).thenReturn("rt-vs-1");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      // the folder already exists, so save() must not try to create it
      AssetRepository repository = mock(AssetRepository.class);
      when(repository.containsEntry(any())).thenReturn(true);
      when(viewsheetService.getAssetRepository()).thenReturn(repository);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      try(org.mockito.MockedStatic<inetsoft.web.AutoSaveUtils> autoSave =
             mockStatic(inetsoft.web.AutoSaveUtils.class))
      {
         controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest("My Folder/agent_vs_1", null), agent);

         ArgumentCaptor<AssetEntry> captor = ArgumentCaptor.forClass(AssetEntry.class);
         verify(viewsheetService).setViewsheet(any(), captor.capture(), any(), eq(true), eq(true));
         assertEquals("My Folder/agent_vs_1", captor.getValue().getPath());
      }
   }

   /**
    * Regression for the missing-server-side-validation gap the audit flagged:
    * {@code save-viewsheet-dialog.component.ts} applies {@code FormValidators
    * .assetEntryBannedCharacters} client-side, but nothing enforced it server-side on this agent
    * path (or on the UI's own Java submit path either -- a pre-existing, StyleBI-wide gap). Only
    * the leaf segment is checked, so the banned character must be in the leaf, not the folder.
    */
   @Test
   void saveRefusesANameWhoseLeafContainsABannedCharacter() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () -> controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest("My Folder/bad<name", null), agent));
      assertTrue(ex.getMessage().contains("name"));

      verifyNoInteractions(viewsheetService);
   }

   /**
    * Regression for the missing-server-side-validation gap the audit flagged:
    * {@code save-viewsheet-dialog.component.ts} also applies {@code FormValidators
    * .assetNameStartWithCharDigit} client-side (the name must START with an alphanumeric or CJK
    * character) -- likewise never enforced server-side.
    */
   @Test
   void saveRefusesANameNotStartingWithAnAlnumOrCjkCharacter() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () -> controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest("-agent_vs_1", null), agent));
      assertTrue(ex.getMessage().contains("start with a letter or digit"));

      verifyNoInteractions(viewsheetService);
   }

   /** A name starting with a letter/digit is accepted -- companion positive case. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveAcceptsANameStartingWithALetterOrDigit() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(3);
      when(rvs.getID()).thenReturn("rt-vs-1");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      try(org.mockito.MockedStatic<inetsoft.web.AutoSaveUtils> autoSave =
             mockStatic(inetsoft.web.AutoSaveUtils.class))
      {
         controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest("agent_vs_1", null), agent);

         verify(viewsheetService).setViewsheet(any(), any(), any(), eq(true), eq(true));
      }
   }

   // ---------------------------------------------------------------------------
   // save -- had no overwrite/duplicate-name confirmation at all, unlike save_worksheet's own
   // already-fixed L2-Group10 guard and unlike the viewsheet UI's own
   // SaveViewsheetDialogService.validateSaveViewSheet.
   // ---------------------------------------------------------------------------

   /** A name colliding with an existing entry must be refused, not silently overwritten. */
   @Test
   void saveWithNameCollidingWithExistingEntryRefusesUnlessConfirmed() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.isDuplicatedEntry(any(), any())).thenReturn(true);

      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, viewsheetService, mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () -> controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest("Existing", null), agent));

      assertTrue(ex.getMessage().contains("already exists"), ex.getMessage());
      assertTrue(ex.getMessage().contains("confirmOverwrite"), ex.getMessage());
      verify(viewsheetService, never()).setViewsheet(any(), any(), any(), anyBoolean(), anyBoolean());
   }

   /** The same collision proceeds once confirmOverwrite:true is passed. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveWithNameCollidingButConfirmOverwriteTrueProceeds() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(0);
      when(rvs.getID()).thenReturn("rt-vs-4");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.isDuplicatedEntry(any(), any())).thenReturn(true);

      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, viewsheetService, mock(SheetAgentBroadcastService.class));

      controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest("Existing", null, true), agent);

      verify(viewsheetService).setViewsheet(any(), any(), any(), eq(true), eq(true));
   }

   /** No collision (the common case) must not be refused. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveWithNameNotCollidingSavesWithoutConfirmation() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry tempEntry = new AssetEntry(AssetRepository.TEMPORARY_SCOPE,
         AssetEntry.Type.VIEWSHEET, "__TEMPORARY__/vs-1", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(tempEntry);
      when(rvs.getCurrent()).thenReturn(0);
      when(rvs.getID()).thenReturn("rt-vs-5");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.isDuplicatedEntry(any(), any())).thenReturn(false);

      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, viewsheetService, mock(SheetAgentBroadcastService.class));

      controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest("agent_vs_2", null), agent);

      verify(viewsheetService).setViewsheet(any(), any(), any(), eq(true), eq(true));
   }

   // ---------------------------------------------------------------------------
   // save -- never propagated a pending binding rename to dependent assets at all, unlike either
   // of the viewsheet UI's own save paths (each of which does, conditionally).
   // ---------------------------------------------------------------------------

   /** A successful save must flush any pending rename to dependent assets. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveCallsRenameDependencyCascade() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(2);
      when(rvs.getID()).thenReturn("rt-vs-6");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);

      InOrder order = inOrder(viewsheetService);
      order.verify(viewsheetService).setViewsheet(any(), eq(savedEntry), any(), eq(true), eq(true));
      order.verify(viewsheetService).fixRenameDepEntry("rt-vs-6", savedEntry);
      order.verify(viewsheetService).renameDep("rt-vs-6");
   }

   /**
    * Bug #78662: when the save applied a pending rename to storage, the open runtime (which
    * renameDep never touches) is reloaded from the just-healed copy and the caller is told so;
    * write-then-renameDep order is unchanged.
    */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveReloadsRuntimeFromStorageWhenAPendingRenameWasApplied78662() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(2);
      when(rvs.getID()).thenReturn("rt-vs-78662");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.needRenameDep("rt-vs-78662")).thenReturn(true);
      AssetRepository repo = mock(AssetRepository.class);
      when(viewsheetService.getAssetRepository()).thenReturn(repo);
      inetsoft.uql.viewsheet.Viewsheet storedVs = mock(inetsoft.uql.viewsheet.Viewsheet.class);
      when(storedVs.clone()).thenReturn(storedVs);
      when(repo.getSheet(any(), any(), anyBoolean(), any())).thenReturn(storedVs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      Map<String, Object> result;

      try(MockedStatic<inetsoft.analytic.composition.event.VSEventUtil> util =
             mockStatic(inetsoft.analytic.composition.event.VSEventUtil.class))
      {
         result = controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);
      }

      InOrder order = inOrder(viewsheetService, rvs);
      order.verify(viewsheetService).setViewsheet(any(), eq(savedEntry), any(), eq(true), eq(true));
      order.verify(viewsheetService).fixRenameDepEntry("rt-vs-78662", savedEntry);
      order.verify(viewsheetService).renameDep("rt-vs-78662");
      order.verify(rvs).resetCheckpoints(any());
      order.verify(rvs).setViewsheet(any(inetsoft.uql.viewsheet.Viewsheet.class));
      assertEquals(Boolean.TRUE, result.get("reloaded"));
      assertTrue(result.get("message").toString().contains("reloaded"));
   }

   /** R3-1: a just-saved runtime reloads even if its layouts compare unequal to the stored copy. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveReloadsEvenWhenLayoutsCompareUnequal78662() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      inetsoft.uql.viewsheet.Viewsheet runtimeVs = mock(inetsoft.uql.viewsheet.Viewsheet.class);
      inetsoft.uql.viewsheet.vslayout.LayoutInfo layouts =
         new inetsoft.uql.viewsheet.vslayout.LayoutInfo();
      layouts.setPrintLayout(new inetsoft.uql.viewsheet.vslayout.PrintLayout());
      when(runtimeVs.getLayoutInfo()).thenReturn(layouts);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(runtimeVs);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(2);
      when(rvs.getID()).thenReturn("rt-vs-78662d");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.needRenameDep("rt-vs-78662d")).thenReturn(true);
      AssetRepository repo = mock(AssetRepository.class);
      when(viewsheetService.getAssetRepository()).thenReturn(repo);
      inetsoft.uql.viewsheet.Viewsheet storedVs = mock(inetsoft.uql.viewsheet.Viewsheet.class);
      when(storedVs.clone()).thenReturn(storedVs);
      when(repo.getSheet(any(), any(), anyBoolean(), any())).thenReturn(storedVs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      Map<String, Object> result;

      try(MockedStatic<inetsoft.analytic.composition.event.VSEventUtil> util =
             mockStatic(inetsoft.analytic.composition.event.VSEventUtil.class))
      {
         result = controller.save("tok",
            new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);
      }

      assertEquals(Boolean.TRUE, result.get("reloaded"));
      verify(rvs).setViewsheet(any(inetsoft.uql.viewsheet.Viewsheet.class));
   }

   /** Bug #78662: a failed reload after save must not fail the save; it is reported as a warning. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveReportsWarningWhenTheReloadFailsAfterAPendingRename78662() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(2);
      when(rvs.getID()).thenReturn("rt-vs-78662c");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(viewsheetService.needRenameDep("rt-vs-78662c")).thenReturn(true);
      AssetRepository repo = mock(AssetRepository.class);
      when(viewsheetService.getAssetRepository()).thenReturn(repo);
      when(repo.getSheet(any(), any(), anyBoolean(), any()))
         .thenThrow(new RuntimeException("storage unavailable"));

      ViewsheetAssemblyAgentController controller = controllerWith(sessions, viewsheetService,
         mock(SheetAgentBroadcastService.class));

      Map<String, Object> result = controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);

      assertNull(result.get("reloaded"));
      assertTrue(result.get("warning").toString().contains("storage unavailable"));
      verify(rvs, never()).setViewsheet(any());
   }

   /** Bug #78662: a save with nothing pending leaves the runtime alone, as before. */
   @ExtendWith(SaveAuditStubs.class)
   @Test
   void saveDoesNotReloadRuntimeWhenNoRenameWasPending78662() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      AssetEntry savedEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Existing VS", null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(savedEntry);
      when(rvs.getCurrent()).thenReturn(2);
      when(rvs.getID()).thenReturn("rt-vs-78662b");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      Map<String, Object> result = controller.save("tok",
         new ViewsheetAssemblyAgentController.SaveRequest(null, null), agent);

      verify(rvs, never()).setViewsheet(any());
      assertNull(result.get("reloaded"));
   }

   // ---------------------------------------------------------------------------
   // attachBaseWorksheet -- Bug 76332 / PVA-007: no mcp__composer-chat__* tool could attach an
   // existing worksheet asset as a baseless viewsheet's base. Viewsheet tracks "what worksheet
   // backs this sheet" in two fields (wentry via setBaseEntry, ws via reloadBaseWorksheet/update);
   // list_bindable_fields's backing tree-builder (VSEventUtil.refreshBaseWSTree) reads the cached
   // ws field, not wentry -- so a correct fix must populate both, in that order (reloadBaseWorksheet
   // reads wentry as an instance field). See docs/teams/2026-08-30-bug-76332/ for the full
   // deep-debug-workflow archive this fix comes from.
   // ---------------------------------------------------------------------------

   @Test
   void attachBaseWorksheetOnABaselessViewsheetSetsEntryThenReloads() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-3");
      ViewsheetSandbox sandbox = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(sandbox));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      inetsoft.analytic.composition.ViewsheetService viewsheetService =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, viewsheetService, broadcast);

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Sample Queries/customers", null),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      // Order matters: reloadBaseWorksheet(...) reads the wentry field setBaseEntry(...) sets, on
      // the same Viewsheet instance -- verified explicitly, not just that both were called.
      InOrder order = inOrder(vs, sandbox);
      order.verify(vs).setBaseEntry(entryCaptor.capture());
      order.verify(vs).reloadBaseWorksheet(eq(rep), eq(agent));
      // Called unconditionally on a successful attach/repoint, even the baseless-first-attach
      // case -- see the method's own javadoc for why gating this on hasBaseNow was rejected.
      order.verify(sandbox).resetRuntime();

      assertEquals(AssetRepository.GLOBAL_SCOPE, entryCaptor.getValue().getScope());
      assertEquals(AssetEntry.Type.WORKSHEET, entryCaptor.getValue().getType());
      assertEquals("Sample Queries/customers", entryCaptor.getValue().getPath());

      // Never persisted -- attach only mutates the paired session's in-memory Viewsheet.
      verifyNoInteractions(viewsheetService);
      // The write now routes through sessions.mutate(...), whose own finally block (not this
      // mocked path) is responsible for the checkpoint and broadcastRefresh -- see
      // attachBaseWorksheetChecksPointsSoItCanBeUndone for the dedicated regression test.
      verify(sessions).mutate(eq("tok"), eq(agent), any());
   }

   /**
    * Bug #76637: broadcastRefresh alone only repaints visible assembly canvases, which never
    * includes the Data panel/asset tree that would show the newly attached worksheet -- a second,
    * separate broadcast is required so the browser's tree refreshes without a manual reload.
    */
   @Test
   void attachBaseWorksheetAlsoBroadcastsABindingTreeRefresh() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-3");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class), broadcast);

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Sample Queries/customers", null),
         agent);

      verify(broadcast).broadcastBindingTreeRefresh(eq(rvs), eq("rt-vs-3"), eq(agent));
   }

   /**
    * Bug #76637 (reopen): neither broadcastRefresh nor broadcastBindingTreeRefresh ever writes
    * VSPane's this.vs.baseEntry client-side -- only a SetViewsheetInfoCommand does -- so the
    * Composer's bottom status-bar worksheet-path chip stayed blank after attach_base_worksheet
    * until a manual refresh. A third, separate broadcast is required.
    */
   @Test
   void attachBaseWorksheetAlsoBroadcastsAViewsheetInfoRefresh() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-3");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class), broadcast);

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Sample Queries/customers", null),
         agent);

      verify(broadcast).broadcastViewsheetInfoRefresh(eq(rvs), eq("rt-vs-3"), eq(agent));
   }

   /** Permission is actually enforced (getSheet's permission arg is true), not skipped. */
   @Test
   void attachBaseWorksheetProbesWithPermissionCheckingEnabled() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), any(), anyBoolean(), any(), anyBoolean()))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("Sample Queries/x", null),
         agent);

      // permission=true, distinct from the superficially similar existence-only probe used
      // elsewhere in this codebase (e.g. ComposerViewsheetService.checkWorksheetChanged, which
      // deliberately passes permission=false/user=null for a freshness check, not a security
      // gate) -- this endpoint resolves a caller-supplied path naming an arbitrary asset, so
      // skipping the permission check would let a caller confirm a worksheet's existence without
      // being able to read it.
      verify(rep).getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false));
   }

   /**
    * reloadBaseWorksheet performs its own independent getSheet call and can fail even after the
    * endpoint's earlier probe succeeded (permission change, storage error, corrupt worksheet XML
    * in the narrow window between the two fetches). Without a rollback, a failure here would leave
    * wentry set / ws null -- this bug's own exact broken state -- on a session the already-based
    * guard would then refuse to ever retry. Regression for docs/teams/2026-08-30-bug-76332's
    * 06-review-r1.md finding.
    */
   @Test
   void attachBaseWorksheetRollsBackSetBaseEntryWhenReloadBaseWorksheetFails() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      doThrow(new java.io.IOException("worksheet XML corrupt"))
         .when(vs).reloadBaseWorksheet(any(), any());

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               "Sample Queries/customers", null),
            agent));
      assertTrue(ex.getMessage().contains("Failed to attach base worksheet"));

      // setBaseEntry is called twice: once with the real entry (before reloadBaseWorksheet
      // throws), once with null to roll back -- confirms the failure path doesn't leave the
      // session in the wentry-set/ws-null state this bug is about.
      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs, times(2)).setBaseEntry(entryCaptor.capture());
      assertEquals("Sample Queries/customers", entryCaptor.getAllValues().get(0).getPath());
      assertNull(entryCaptor.getAllValues().get(1));
   }

   @Test
   void attachBaseWorksheetStillRefusesWhenAlreadyBasedAndNotForced() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      // Covers both force omitted (existing 2-arg request form) and force:false explicitly --
      // neither should repoint.
      for(ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest request : List.of(
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("Other WS", null),
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Other WS", null, null, null, null, false)))
      {
         AssetEntry existing = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
            AssetEntry.Type.WORKSHEET, "Existing WS", null);
         Viewsheet vs = mock(Viewsheet.class);
         when(vs.getBaseEntry()).thenReturn(existing);

         RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
         when(rvs.getViewsheet()).thenReturn(vs);
         AssetRepository rep = mock(AssetRepository.class);
         when(rvs.getAssetRepository()).thenReturn(rep);

         ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
         when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

         inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService viewsheetPropertyDialogService =
            mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class);
         ViewsheetAssemblyAgentController controller = controllerWith(sessions,
            mock(inetsoft.analytic.composition.ViewsheetService.class),
            mock(SheetAgentBroadcastService.class), viewsheetPropertyDialogService);

         PairingException ex = assertThrows(PairingException.class, () ->
            controller.attachBaseWorksheet("tok", request, agent));
         assertTrue(ex.getMessage().contains("Existing WS"));

         verifyNoInteractions(rep);
         verifyNoInteractions(viewsheetPropertyDialogService);
         verify(vs, never()).setBaseEntry(any());
         // The no-op refusal must never enter the checkpoint path -- a call that changes
         // nothing must not create an undo step or broadcast a refresh.
         verify(sessions, never()).mutate(any(), any(), any());
      }
   }

   /**
    * force:true on an already-based viewsheet must repoint (setBaseEntry then reloadBaseWorksheet,
    * same order as the baseless path) and then repair existing assembly bindings via
    * ViewsheetPropertyDialogService.updateBoundAssemblies -- a naive "just add force" patch that
    * merely skips the refusal, without calling updateBoundAssemblies, would leave assemblies bound
    * to fields/tables from the old source.
    */
   @Test
   void attachBaseWorksheetRepointsWhenForced() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry existing = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.WORKSHEET, "Existing WS", null);
      inetsoft.uql.asset.Worksheet oldWs = mock(inetsoft.uql.asset.Worksheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(existing);
      when(vs.getBaseWorksheet()).thenReturn(oldWs);

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      ViewsheetSandbox sandbox = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(sandbox));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService viewsheetPropertyDialogService =
         mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class), viewsheetPropertyDialogService);

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "New WS", null, null, null, null, true),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      InOrder order = inOrder(vs, viewsheetPropertyDialogService, sandbox);
      order.verify(vs).setBaseEntry(entryCaptor.capture());
      order.verify(vs).reloadBaseWorksheet(eq(rep), eq(agent));
      order.verify(viewsheetPropertyDialogService)
         .updateBoundAssemblies(eq(existing), eq(oldWs), eq(vs));
      order.verify(sandbox).resetRuntime();

      assertEquals("New WS", entryCaptor.getValue().getPath());
   }

   /**
    * A repoint that fails partway (reloadBaseWorksheet throws) must roll back to the viewsheet's
    * ORIGINAL base entry, not null -- an unconditional null rollback (correct only for the
    * baseless-attach case) would leave a previously-working viewsheet baseless.
    */
   @Test
   void attachBaseWorksheetRepointRollsBackToOldEntryNotNullOnReloadFailure() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry existing = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.WORKSHEET, "Existing WS", null);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(existing);
      when(vs.getBaseWorksheet()).thenReturn(mock(inetsoft.uql.asset.Worksheet.class));
      doThrow(new java.io.IOException("worksheet XML corrupt"))
         .when(vs).reloadBaseWorksheet(any(), any());

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService viewsheetPropertyDialogService =
         mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class), viewsheetPropertyDialogService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               "New WS", null, null, null, null, true),
            agent));
      assertTrue(ex.getMessage().contains("Failed to attach base worksheet"));

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs, times(2)).setBaseEntry(entryCaptor.capture());
      assertEquals("New WS", entryCaptor.getAllValues().get(0).getPath());
      // Rolled back to the ORIGINAL base, not null -- see javadoc above.
      assertSame(existing, entryCaptor.getAllValues().get(1));
      verifyNoInteractions(viewsheetPropertyDialogService);
   }

   /**
    * setBaseEntry only restores wentry, not ws/originalWs/wnames -- if reloadBaseWorksheet already
    * succeeded before updateBoundAssemblies throws, the rollback must also re-reload the OLD entry
    * so the worksheet content matches the restored entry too, not just the wentry field.
    */
   @Test
   void attachBaseWorksheetRepointRestoresOldWorksheetWhenUpdateBoundAssembliesFails()
      throws Exception
   {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetEntry existing = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.WORKSHEET, "Existing WS", null);
      inetsoft.uql.asset.Worksheet oldWs = mock(inetsoft.uql.asset.Worksheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(existing);
      when(vs.getBaseWorksheet()).thenReturn(oldWs);

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService viewsheetPropertyDialogService =
         mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class);
      doThrow(new RuntimeException("binding repair failed"))
         .when(viewsheetPropertyDialogService)
         .updateBoundAssemblies(any(), any(), any());
      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class), viewsheetPropertyDialogService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               "New WS", null, null, null, null, true),
            agent));
      assertTrue(ex.getMessage().contains("Failed to attach base worksheet"));
      assertFalse(ex.getMessage().contains("additionally failed to restore"));

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs, times(2)).setBaseEntry(entryCaptor.capture());
      assertEquals("New WS", entryCaptor.getAllValues().get(0).getPath());
      assertSame(existing, entryCaptor.getAllValues().get(1));
      // Repointed once, then restored to the OLD entry once -- the restore-reload is what actually
      // repopulates ws/originalWs/wnames, since setBaseEntry alone only touches wentry.
      verify(vs, times(2)).reloadBaseWorksheet(eq(rep), eq(agent));
   }

   @Test
   void attachBaseWorksheetRefusesOnANonexistentOrUnreadablePath() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), any(), anyBoolean(), any(), anyBoolean())).thenReturn(null);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("No Such WS", null),
            agent));

      verify(vs, never()).setBaseEntry(any());
   }

   /** A denied permission check throws out of getSheet -- must surface the same clean refusal. */
   @Test
   void attachBaseWorksheetRefusesWhenPermissionCheckThrows() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), any(), anyBoolean(), any(), anyBoolean()))
         .thenThrow(new SecurityException("no read permission"));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("Secret WS", null),
            agent));

      verify(vs, never()).setBaseEntry(any());
   }

   @Test
   void attachBaseWorksheetRefusesWhenNoPathSupplied() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(null, null), agent));
      assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("  ", null), agent));
   }

   /**
    * Regression: {@code AssetEntry.toIdentifier()} joins its fields with a literal, unescaped
    * '^', and {@code createAssetEntry(identifier)} recovers {@code orgID} using the FIRST '^'
    * after the user field rather than the last -- so a caret embedded in {@code path} corrupts
    * the orgID recovered on any later round-trip. Refused before any {@link AssetEntry} is built
    * or the repository is touched, mirroring the Composer's own asset-picker dialogs
    * (new-viewsheet-dialog, select-data-source-dialog, new-visualization-dialog), which reject
    * the same character client-side.
    */
   @Test
   void attachBaseWorksheetRefusesAPathContainingACaret() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest("Sample^WS", null),
            agent));
      assertTrue(ex.getMessage().contains("path"));

      verify(vs, never()).setBaseEntry(any());
      verify(rvs, never()).getAssetRepository();
   }

   /** Still behaves exactly as before when type is omitted -- backward compatible default. */
   @Test
   void attachBaseWorksheetDefaultsToWorksheetTypeWhenOmitted() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Sample Queries/customers", null),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs).setBaseEntry(entryCaptor.capture());
      assertEquals(AssetEntry.Type.WORKSHEET, entryCaptor.getValue().getType());
   }

   @Test
   void attachBaseWorksheetAcceptsLogicalModelType() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      // A non-empty getEntries() result IS the permission+existence probe for logicalModel --
      // no getSheet() call applies (a logical model is not an AbstractSheet).
      when(rep.getEntries(any(), eq(agent), eq(inetsoft.sree.security.ResourceAction.READ)))
         .thenReturn(new AssetEntry[] {
            new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                           "MyDataSource/MyModel/Orders", null)
         });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-lm");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "MyDataSource/MyModel", null, "logicalModel", null, null),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      InOrder order = inOrder(vs);
      order.verify(vs).setBaseEntry(entryCaptor.capture());
      order.verify(vs).reloadBaseWorksheet(eq(rep), eq(agent));

      assertEquals(AssetEntry.Type.LOGIC_MODEL, entryCaptor.getValue().getType());
      assertEquals("MyDataSource/MyModel", entryCaptor.getValue().getPath());
   }

   /**
    * Regression test for bug #76606: mocking {@code AssetRepository} directly (as
    * {@link #attachBaseWorksheetAcceptsLogicalModelType()} above does) proves nothing about
    * whether the probe entry is actually resolvable by the real
    * {@code AbstractAssetEngine.getQueryEntries}'s {@code isLogicModel()} branch, since that
    * branch resolves the data model from {@code entry.getProperty("prefix")}/
    * {@code entry.getProperty("source")}, not from the entry's path -- a stubbed
    * {@code getEntries()} return value passes regardless of whether those properties were ever
    * set. Assert directly on the entry argument captured at the {@code getEntries()} call site
    * so a fix that stops short of populating those properties still fails this test even though
    * the stubbed mock "succeeds".
    */
   @Test
   void attachBaseWorksheetLogicalModelProbesEntryWithPrefixAndSourceProperties() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getEntries(any(), eq(agent), eq(ResourceAction.READ)))
         .thenReturn(new AssetEntry[] {
            new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.TABLE,
                           "Examples/Orders/Order Model/Orders", null)
         });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-lm-props");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Examples/Orders/Order Model", null, "logicalModel", null, null),
         agent);

      ArgumentCaptor<AssetEntry> probeCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(rep).getEntries(probeCaptor.capture(), eq(agent), eq(ResourceAction.READ));

      AssetEntry probedEntry = probeCaptor.getValue();
      assertEquals("Examples/Orders", probedEntry.getProperty("prefix"));
      assertEquals("Order Model", probedEntry.getProperty("source"));
      assertEquals(XSourceInfo.MODEL + "", probedEntry.getProperty("type"));
   }

   /**
    * Regression test for bug #76606's {@code PairingException} guard: a bare model name with no
    * {@code /} at all (one of the four repro variants in the original bug report) can never be
    * split into a datasource/model pair, so it must be rejected immediately with a format-guidance
    * message rather than silently falling through to the generic "no logical model named ..."
    * not-found message.
    */
   @Test
   void attachBaseWorksheetRefusesLogicalModelMissingSeparator() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(mock(AssetRepository.class));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               "Order Model", null, "logicalModel", null, null),
            agent));
      assertTrue(ex.getMessage().contains("'path' must be \"<datasource>/<model>\""));
      assertFalse(ex.getMessage().contains("no logical model named"));
   }

   /** Flat case: the datasource's own root getEntries() call returns the matching table directly. */
   @Test
   void attachBaseWorksheetAcceptsPhysicalTableTypeFlat() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);

      AssetEntry tableEntry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE, "Examples/Orders", null);
      tableEntry.setProperty("source", "Orders");

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getEntries(any(), eq(agent), eq(inetsoft.sree.security.ResourceAction.READ)))
         .thenReturn(new AssetEntry[] { tableEntry });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-pt");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            null, null, "physicalTable", "Examples", "Orders"),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs).setBaseEntry(entryCaptor.capture());
      assertSame(tableEntry, entryCaptor.getValue(),
         "must attach the REAL repository-returned entry, never a hand-constructed one");

      ArgumentCaptor<AssetEntry> rootCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(rep).getEntries(rootCaptor.capture(), eq(agent),
         eq(inetsoft.sree.security.ResourceAction.READ));
      assertEquals("Examples", rootCaptor.getValue().getProperty("prefix"),
         "the hand-built root DATA_SOURCE entry passed to getEntries() must carry the " +
         "'prefix' property -- the real AbstractAssetEngine implementation (unlike this " +
         "any()-matching mock) reads it to resolve the datasource and silently returns an " +
         "empty result when it is null, regardless of whether the table actually exists");
   }

   /** Nested case: the root returns a folder first; the resolver must recurse into it. */
   @Test
   void attachBaseWorksheetAcceptsPhysicalTableTypeNested() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);

      AssetEntry schemaFolder = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_FOLDER, "Examples/dbo", null);
      AssetEntry tableEntry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE, "Examples/dbo/Orders", null);
      tableEntry.setProperty("source", "dbo.Orders");

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getEntries(any(), eq(agent), eq(inetsoft.sree.security.ResourceAction.READ)))
         .thenAnswer(inv -> {
            AssetEntry folder = inv.getArgument(0);

            if(folder.getPath().equals("Examples")) {
               return new AssetEntry[] { schemaFolder };
            }
            if(folder.getPath().equals("Examples/dbo")) {
               return new AssetEntry[] { tableEntry };
            }
            return new AssetEntry[0];
         });

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-pt-nested");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            null, null, "physicalTable", "Examples", "Orders"),
         agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(vs).setBaseEntry(entryCaptor.capture());
      assertSame(tableEntry, entryCaptor.getValue());

      ArgumentCaptor<AssetEntry> foldersCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(rep, atLeastOnce()).getEntries(foldersCaptor.capture(), eq(agent),
         eq(inetsoft.sree.security.ResourceAction.READ));
      AssetEntry root = foldersCaptor.getAllValues().stream()
         .filter(e -> "Examples".equals(e.getPath()))
         .findFirst()
         .orElseThrow(() -> new AssertionError("expected a getEntries() call for the root " +
            "'Examples' folder"));
      assertEquals("Examples", root.getProperty("prefix"),
         "the hand-built root DATA_SOURCE entry passed to getEntries() must carry the " +
         "'prefix' property -- the real AbstractAssetEngine implementation (unlike this " +
         "any()-matching mock) reads it to resolve the datasource and silently returns an " +
         "empty result when it is null, regardless of whether the table actually exists");
   }

   @Test
   void attachBaseWorksheetRefusesPhysicalTableMissingTable() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(mock(AssetRepository.class));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               null, null, "physicalTable", "Examples", null),
            agent));
      assertTrue(ex.getMessage().contains("table"));
   }

   @Test
   void attachBaseWorksheetRefusesUnknownType() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(mock(AssetRepository.class));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.attachBaseWorksheet("tok",
            new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
               "x", null, "query", null, null),
            agent));
      assertTrue(ex.getMessage().contains("worksheet"));
   }

   /**
    * Follow-up to bug 76724: a successful attach/repoint must go through
    * {@link ViewsheetSessionService#mutate} rather than {@link ViewsheetSessionService#resolve} for
    * its write, so it gets a checkpoint (undo step) and the write-revision bump every other mutating
    * endpoint on this controller gets -- {@code mutate}'s own {@code finally} block is what actually
    * adds the checkpoint, so this test pins that {@code attachBaseWorksheet} reaches {@code mutate}
    * at all (re-testing {@code mutate}'s own internals is out of scope here).
    */
   @Test
   void attachBaseWorksheetChecksPointsSoItCanBeUndone() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getBaseEntry()).thenReturn(null);
      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller = controllerWith(sessions,
         mock(inetsoft.analytic.composition.ViewsheetService.class),
         mock(SheetAgentBroadcastService.class));

      controller.attachBaseWorksheet("tok",
         new ViewsheetAssemblyAgentController.AttachBaseWorksheetRequest(
            "Sample Queries/customers", null),
         agent);

      verify(sessions).mutate(eq("tok"), eq(agent), any());
   }

   // ---------------------------------------------------------------------------
   // set_viewsheet_data_source / convert_data_source_to_worksheet -- Redmine #76739: the
   // Options dialog's Data Source Select/Clear buttons and its "Convert Source to Worksheet"
   // link had no plugin coverage at all. Entry resolution itself (worksheet/logicalModel/
   // physicalTable/caret/missing-field refusals) is resolveDataSourceEntry()'s own code path,
   // already covered by attach_base_worksheet's tests above -- these only check this endpoint's
   // own added behavior: the clear branch, its field-combination refusals, and delegation into
   // SheetPropertyService.
   // ---------------------------------------------------------------------------

   @Test
   void setDataSourceClearDelegatesWithANullEntry() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions, propertyService);

      controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            true, null, null, null, null, null),
         "link", agent);

      verify(propertyService).setDataSource(eq("tok"), eq(agent), isNull(), eq("link"));
   }

   /** The Toolbox/Data panel tree refresh gap attach_base_worksheet already hit (bug #76637) --
    *  confirmed live 2026-09-17 that this endpoint had the identical gap. Both broadcasts must
    *  fire after a successful clear, not just after a successful set. */
   @Test
   void setDataSourceClearAlsoBroadcastsTheBindingTreeAndViewsheetInfoRefresh() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn("rt-vs-clear");
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, propertyService, broadcast);

      controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            true, null, null, null, null, null),
         "", agent);

      verify(broadcast).broadcastBindingTreeRefresh(eq(rvs), eq("rt-vs-clear"), eq(agent));
      verify(broadcast).broadcastViewsheetInfoRefresh(eq(rvs), eq("rt-vs-clear"), eq(agent));
   }

   /** Same gap, reached through the set (non-clear) branch. */
   @Test
   void setDataSourceAlsoBroadcastsTheBindingTreeAndViewsheetInfoRefresh() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rvs.getID()).thenReturn("rt-vs-set");

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, propertyService, broadcast);

      controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            null, "Sample Queries/customers", null, null, null, null),
         "", agent);

      verify(broadcast).broadcastBindingTreeRefresh(eq(rvs), eq("rt-vs-set"), eq(agent));
      verify(broadcast).broadcastViewsheetInfoRefresh(eq(rvs), eq("rt-vs-set"), eq(agent));
   }

   /** Neither broadcast should fire when the request is refused before any write happens. */
   @Test
   void setDataSourceDoesNotBroadcastWhenTheRequestIsRefused() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(sessions, propertyService, broadcast);

      assertThrows(PairingException.class, () -> controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            true, "Sample Queries/customers", null, null, null, null),
         "", agent));

      verifyNoInteractions(broadcast);
   }

   @Test
   void setDataSourceRefusesClearCombinedWithPath() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.setDataSource("tok",
            new ViewsheetAssemblyAgentController.SetDataSourceRequest(
               true, "Sample Queries/customers", null, null, null, null),
            "", agent));

      assertTrue(ex.getMessage().contains("clear"));
      verifyNoInteractions(propertyService);
   }

   /** Symmetry with the path/type/datasource/table refusal above -- 'scope' is meaningless
    *  without a path, but it should be refused the same way rather than silently ignored. */
   @Test
   void setDataSourceRefusesClearCombinedWithScope() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.setDataSource("tok",
            new ViewsheetAssemblyAgentController.SetDataSourceRequest(
               true, null, "user", null, null, null),
            "", agent));

      assertTrue(ex.getMessage().contains("clear"));
      verifyNoInteractions(propertyService);
   }

   @Test
   void setDataSourceRefusesWhenNoFieldsAreSuppliedAtAll() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      assertThrows(PairingException.class, () ->
         controller.setDataSource("tok",
            new ViewsheetAssemblyAgentController.SetDataSourceRequest(
               null, null, null, null, null, null),
            "", agent));
      assertThrows(PairingException.class, () ->
         controller.setDataSource("tok", null, "", agent));

      verifyNoInteractions(propertyService);
   }

   @Test
   void setDataSourceResolvesTheEntryAndDelegatesToTheService() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getAssetRepository()).thenReturn(rep);

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions, propertyService);

      controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            null, "Sample Queries/customers", null, null, null, null),
         "link", agent);

      ArgumentCaptor<AssetEntry> entryCaptor = ArgumentCaptor.forClass(AssetEntry.class);
      verify(propertyService).setDataSource(eq("tok"), eq(agent), entryCaptor.capture(),
                                            eq("link"));
      assertEquals(AssetRepository.GLOBAL_SCOPE, entryCaptor.getValue().getScope());
      assertEquals(AssetEntry.Type.WORKSHEET, entryCaptor.getValue().getType());
      assertEquals("Sample Queries/customers", entryCaptor.getValue().getPath());
   }

   /** Unlike attach_base_worksheet, an already-based viewsheet must NOT be refused -- replacing
    *  an existing base is exactly what this endpoint is for. */
   @Test
   void setDataSourceReplacesAnAlreadyBasedViewsheet() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");

      AssetRepository rep = mock(AssetRepository.class);
      when(rep.getSheet(any(), eq(agent), eq(true), eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(inetsoft.uql.asset.Worksheet.class));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      // No vs.getBaseEntry() stub at all -- proves this endpoint never calls it, unlike
      // attachBaseWorksheet's own already-based refusal.

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), eq(agent))).thenReturn(rvs);

      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      ViewsheetAssemblyAgentController controller = controllerWith(sessions, propertyService);

      controller.setDataSource("tok",
         new ViewsheetAssemblyAgentController.SetDataSourceRequest(
            null, "Sample Queries/orders", null, null, null, null),
         "", agent);

      verify(propertyService).setDataSource(eq("tok"), eq(agent), any(AssetEntry.class), eq(""));
   }

   @Test
   void convertDataSourceToWorksheetDelegatesToTheService() throws Exception {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      Map<String, Object> expected = Map.of("path", "MyVS Worksheet", "hasMaterializedViews", false);
      Principal agent = TestPrincipals.user("alice", "host-org");
      when(propertyService.convertDataSourceToWorksheet(eq("tok"), eq(agent)))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      assertSame(expected, controller.convertDataSourceToWorksheet("tok", agent));
   }

   /**
    * Found live 2026-09-16: convertLogicModelToWorksheet's own "not a logical model" refusal is a
    * plain Exception, a type neither this controller's local
    * {@code @ExceptionHandler(PairingException.class)} nor the global WizControllerErrorHandler
    * recognizes -- left uncaught, it reached the client as an opaque 500 ("unexpected server
    * error") instead of naming the actual problem. Must be rewrapped as a PairingException, the
    * one type this controller's own handler turns into a clean 400.
    */
   @Test
   void convertDataSourceToWorksheetRewrapsAPlainServiceExceptionAsPairingException()
      throws Exception
   {
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      Principal agent = TestPrincipals.user("alice", "host-org");
      when(propertyService.convertDataSourceToWorksheet(eq("tok"), eq(agent)))
         .thenThrow(new Exception("Invalid data source type. Data source needs to be a logic model"));

      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.convertDataSourceToWorksheet("tok", agent));
      assertTrue(ex.getMessage().contains("logic model"));
   }

   /** Same rewrap requirement on the other new endpoint -- setViewsheetInfo's data-source branch
    *  calls Viewsheet.update(...), also declared to throw a plain Exception. */
   @Test
   void setDataSourceRewrapsAPlainServiceExceptionAsPairingException() throws Exception {
      Principal agent = TestPrincipals.user("alice", "host-org");
      SheetPropertyService propertyService = mock(SheetPropertyService.class);
      doThrow(new Exception("write conflict"))
         .when(propertyService).setDataSource(eq("tok"), eq(agent), isNull(), anyString());

      ViewsheetAssemblyAgentController controller =
         controllerWith(mock(ViewsheetSessionService.class), propertyService);

      PairingException ex = assertThrows(PairingException.class, () ->
         controller.setDataSource("tok",
            new ViewsheetAssemblyAgentController.SetDataSourceRequest(
               true, null, null, null, null, null),
            "", agent));
      assertTrue(ex.getMessage().contains("write conflict"));
   }

   // ---------------------------------------------------------------------------
   // Task 6 (layout implementation plan) -- wiring assertions for the eight new
   // layout endpoints. Each test only checks that the right service is called with the
   // right arguments for the right path; every hazard/validation behavior is already
   // covered by that service's own unit tests (Tasks 1-5).
   // ---------------------------------------------------------------------------

   @Test
   void listLayoutsDelegatesToTheReadService() throws Exception {
      LayoutReadService readService = mock(LayoutReadService.class);
      Map<String, Object> expected = Map.of("layouts", List.of());
      when(readService.list(eq("tok"), any(Principal.class))).thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         readService, mock(PrintDeviceLayoutPropertyService.class),
         mock(LayoutMutationService.class), mock(LayoutUndoService.class));

      assertSame(expected, controller.listLayouts("tok", principal()));
   }

   @Test
   void getLayoutDelegatesToTheReadService() throws Exception {
      LayoutReadService readService = mock(LayoutReadService.class);
      LayoutModel expected =
         new LayoutModel("Print Layout", "print", null, null, null, List.of(), null, null);
      when(readService.get(eq("tok"), any(Principal.class), eq("Print Layout")))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         readService, mock(PrintDeviceLayoutPropertyService.class),
         mock(LayoutMutationService.class), mock(LayoutUndoService.class));

      assertSame(expected, controller.getLayout("tok", "Print Layout", principal()));
   }

   @Test
   void setPrintLayoutDelegatesToThePropertyService() throws Exception {
      PrintDeviceLayoutPropertyService propertyService =
         mock(PrintDeviceLayoutPropertyService.class);
      Map<String, Object> patch = Map.of("scaleFont", 1.0);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), propertyService, mock(LayoutMutationService.class),
         mock(LayoutUndoService.class));

      controller.setPrintLayout("tok",
         new ViewsheetAssemblyAgentController.LayoutPrintPatchRequest(patch), "link",
         principal());

      verify(propertyService).setPrintLayout(eq("tok"), any(Principal.class), eq(patch),
                                             eq("link"));
   }

   @Test
   void clearPrintLayoutDelegatesAndReturnsTheServiceResult() throws Exception {
      PrintDeviceLayoutPropertyService propertyService =
         mock(PrintDeviceLayoutPropertyService.class);
      PrintDeviceLayoutPropertyService.ClearPrintLayoutResult expected =
         new PrintDeviceLayoutPropertyService.ClearPrintLayoutResult(true, 4);
      when(propertyService.clearPrintLayout(eq("tok"), any(Principal.class), eq(true),
                                            eq("link")))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), propertyService, mock(LayoutMutationService.class),
         mock(LayoutUndoService.class));

      assertSame(expected, controller.clearPrintLayout("tok",
         new ViewsheetAssemblyAgentController.LayoutPrintClearRequest(true), "link",
         principal()));
   }

   @Test
   void clearPrintLayoutWithNoBodyOrNoFlagIsUnconfirmed() throws Exception {
      PrintDeviceLayoutPropertyService propertyService =
         mock(PrintDeviceLayoutPropertyService.class);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), propertyService, mock(LayoutMutationService.class),
         mock(LayoutUndoService.class));

      controller.clearPrintLayout("tok", null, "", principal());
      controller.clearPrintLayout("tok",
         new ViewsheetAssemblyAgentController.LayoutPrintClearRequest(null), "", principal());

      verify(propertyService, times(2)).clearPrintLayout(eq("tok"), any(Principal.class),
                                                         eq(false), eq(""));
   }

   @Test
   void clearPrintLayoutIsRoutedAsAPostOnLayoutPrintClear() throws Exception {
      java.lang.reflect.Method method = ViewsheetAssemblyAgentController.class.getMethod(
         "clearPrintLayout", String.class,
         ViewsheetAssemblyAgentController.LayoutPrintClearRequest.class, String.class,
         Principal.class);

      org.springframework.web.bind.annotation.PostMapping mapping =
         method.getAnnotation(org.springframework.web.bind.annotation.PostMapping.class);

      assertNotNull(mapping);
      assertArrayEquals(
         new String[] { "/api/wiz/v1/agent/viewsheet/{sessionToken}/layout/print/clear" },
         mapping.value());
   }

   @Test
   void manageDeviceLayoutDelegatesToThePropertyService() throws Exception {
      PrintDeviceLayoutPropertyService propertyService =
         mock(PrintDeviceLayoutPropertyService.class);
      Map<String, Object> patch = Map.of("name", "Phone");

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), propertyService, mock(LayoutMutationService.class),
         mock(LayoutUndoService.class));

      controller.manageDeviceLayout("tok",
         new ViewsheetAssemblyAgentController.LayoutDevicePatchRequest("create", patch), "link",
         principal());

      verify(propertyService).manageDeviceLayout(eq("tok"), any(Principal.class), eq("create"),
                                                 eq(patch), eq("link"));
   }

   @Test
   void editLayoutObjectsDelegatesToTheMutationServiceWithTheContentRegion() throws Exception {
      LayoutMutationService mutationService = mock(LayoutMutationService.class);
      Map<String, Object> expected = Map.of("requiresConfirmation", false);
      List<Map<String, Object>> objects = List.of(Map.of("name", "Text1"));
      when(mutationService.editObjects(eq("tok"), any(Principal.class), eq("Print Layout"),
                                       eq("move_resize"), eq(VSLayoutService.CONTENT),
                                       eq(objects), eq(false)))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), mock(PrintDeviceLayoutPropertyService.class),
         mutationService, mock(LayoutUndoService.class));

      Map<String, Object> result = controller.editLayoutObjects("tok",
         new ViewsheetAssemblyAgentController.LayoutObjectsRequest(
            "Print Layout", "move_resize", objects, null, null),
         principal());

      assertSame(expected, result);
   }

   @Test
   void editLayoutObjectsPassesTheFooterAreaAsTheFooterRegion() throws Exception {
      LayoutMutationService mutationService = mock(LayoutMutationService.class);
      List<Map<String, Object>> objects = List.of(Map.of("name", "PageNo"));

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), mock(PrintDeviceLayoutPropertyService.class),
         mutationService, mock(LayoutUndoService.class));

      controller.editLayoutObjects("tok",
         new ViewsheetAssemblyAgentController.LayoutObjectsRequest(
            "Print Layout", "add", objects, null, "footer"),
         principal());

      verify(mutationService).editObjects(eq("tok"), any(Principal.class), eq("Print Layout"),
                                          eq("add"), eq(VSLayoutService.FOOTER), eq(objects),
                                          eq(false));
   }

   @Test
   void setLayoutTableOptionsDelegatesToTheMutationServiceWithTheContentRegion() throws Exception {
      LayoutMutationService mutationService = mock(LayoutMutationService.class);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), mock(PrintDeviceLayoutPropertyService.class),
         mutationService, mock(LayoutUndoService.class));

      controller.setLayoutTableOptions("tok",
         new ViewsheetAssemblyAgentController.LayoutTableOptionsRequest(
            "Print Layout", "Table1", 1),
         principal());

      verify(mutationService).setTableLayoutOptions(eq("tok"), any(Principal.class),
                                                    eq("Print Layout"), eq("Table1"),
                                                    eq(VSLayoutService.CONTENT), eq(1));
   }

   @Test
   void layoutUndoDelegatesToTheUndoService() throws Exception {
      LayoutUndoService undoService = mock(LayoutUndoService.class);
      Map<String, Object> expected = Map.of("applied", true);
      when(undoService.layoutUndo(eq("tok"), any(Principal.class), eq("Print Layout")))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), mock(PrintDeviceLayoutPropertyService.class),
         mock(LayoutMutationService.class), undoService);

      Map<String, Object> result = controller.layoutUndo("tok",
         new ViewsheetAssemblyAgentController.LayoutUndoRedoRequest("Print Layout"), principal());

      assertSame(expected, result);
   }

   @Test
   void layoutRedoDelegatesToTheUndoService() throws Exception {
      LayoutUndoService undoService = mock(LayoutUndoService.class);
      Map<String, Object> expected = Map.of("applied", true);
      when(undoService.layoutRedo(eq("tok"), any(Principal.class), eq("Print Layout")))
         .thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWithLayoutServices(
         mock(LayoutReadService.class), mock(PrintDeviceLayoutPropertyService.class),
         mock(LayoutMutationService.class), undoService);

      Map<String, Object> result = controller.layoutRedo("tok",
         new ViewsheetAssemblyAgentController.LayoutUndoRedoRequest("Print Layout"), principal());

      assertSame(expected, result);
   }

   /** Feature enabled, only the four Task 6 layout services wired -- for the layout-endpoint tests. */
   private static ViewsheetAssemblyAgentController controllerWithLayoutServices(
      LayoutReadService layoutReadService,
      PrintDeviceLayoutPropertyService printDeviceLayoutPropertyService,
      LayoutMutationService layoutMutationService, LayoutUndoService layoutUndoService)
   {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);

      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          mock(ViewsheetSessionService.class),
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          layoutReadService, printDeviceLayoutPropertyService,
                                          layoutMutationService, layoutUndoService,
                                          mock(VSBookmarkService.class), mock(VSExportService.class),
                                          mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   private static Principal principal() {
      return () -> "admin";
   }

   // ---------------------------------------------------------------------------
   // Whole-branch review finding 1 (CRITICAL) -- a pane-scoped code is not a
   // whole-sheet write handle
   // ---------------------------------------------------------------------------

   /**
    * Every endpoint on this controller resolves its session through
    * {@link ViewsheetSessionService#requireSession}, and none of them takes a
    * {@code ScriptTarget} to check a pane grant against. Before this guard, a code minted from
    * one chart's Script tab reached all of them -- the edit dispatcher, the condition and
    * highlight writers, the converts -- with the grant's {@code editorContext} simply unread.
    *
    * <p>Driven through a REAL {@link ViewsheetSessionService} over a REAL
    * {@link SheetSessionService} holding a genuinely pane-scoped session: mocking the session
    * service (as every other test in this class does) would assert nothing here, because the
    * refusal lives inside it.
    */
   @Test
   void aPaneScopedSessionIsRefusedOnThisWholeSheetSurface() {
      SheetSessionService store = new SheetSessionService();
      JoinSession pane = store.open("Viewsheet/vs-1", "admin", SheetType.VIEWSHEET, "sock-1",
                                    "admin",
                                    new EditorContext("calcField", "Query1", "Margin", null));

      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      ViewsheetAssemblyAgentController controller =
         controllerWith(featureOn(), realSessions(store), reader);

      PairingException thrown = assertThrows(PairingException.class,
         () -> controller.model(pane.sessionToken(), principal()));

      assertTrue(thrown.getMessage().contains("scoped to one script location"),
                 thrown.getMessage());
      // Names WHERE it is bound, so the agent can tell this from an expired session.
      assertTrue(thrown.getMessage().contains("Query1.Margin"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Connect to Claude"), thrown.getMessage());
      verifyNoInteractions(reader);
   }

   /**
    * The regression that would be worse than the bug. Whole-sheet toolbar pairing is in use by
    * other agents today; a session with no {@code editorContext} must pass straight through.
    */
   @Test
   void aWholeSheetToolbarSessionStillReachesTheSameEndpoint() throws Exception {
      SheetSessionService store = new SheetSessionService();
      JoinSession toolbar = store.open("Viewsheet/vs-1", "admin", SheetType.VIEWSHEET, "sock-1",
                                       "admin", null);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      SheetRuntimeAccess runtimeAccess = mock(SheetRuntimeAccess.class);
      when(runtimeAccess.getSheetForPairing(eq(SheetType.VIEWSHEET), eq("Viewsheet/vs-1"),
                                            any(Principal.class))).thenReturn(rvs);

      ViewsheetSessionService sessions = new ViewsheetSessionService(
         store, runtimeAccess, mock(SheetAgentBroadcastService.class), mock(UndoRedoServiceProxy.class));
      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      ViewsheetModel expected = new ViewsheetModel("vs1", List.of());
      when(reader.read(rvs)).thenReturn(expected);

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions, reader);

      assertSame(expected, controller.model(toolbar.sessionToken(), principal()));
   }

   static SheetAgentFeature featureOn() {
      SheetAgentFeature feature = mock(SheetAgentFeature.class);
      when(feature.isEnabled()).thenReturn(true);
      return feature;
   }

   /** A real {@link ViewsheetSessionService} over {@code store}; runtime access is never reached. */
   private static ViewsheetSessionService realSessions(SheetSessionService store) {
      return new ViewsheetSessionService(store, mock(SheetRuntimeAccess.class),
                                         mock(SheetAgentBroadcastService.class), mock(UndoRedoServiceProxy.class));
   }

   // ---------------------------------------------------------------------------
   // Bug #76331 -- render timeout
   // ---------------------------------------------------------------------------

   /**
    * This controller only ever declared a local handler for {@code PairingException} (line ~1001)
    * -- a {@code RenderNotReadyException} from {@code imageService.getViewsheetImage}/
    * {@code getAssemblyImage} has nothing local to catch it, so it must propagate out of
    * {@code image()} for {@code WizControllerErrorHandler}'s {@code @ControllerAdvice} (scoped to
    * {@code inetsoft.web.wiz}, which covers this controller's package) to map it to a 503 +
    * Retry-After -- see that class's {@code handleRenderNotReady} and its own test for the mapping
    * itself. If this controller ever grew a catch-all that swallowed it locally, this is the test
    * that would catch the regression.
    */
   @Test
   void imagePropagatesRenderNotReadyRatherThanSwallowingIt() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getViewsheetImage(eq(rvs), any(), any(), any(Principal.class)))
         .thenThrow(new inetsoft.web.wiz.service.RenderNotReadyException(2));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      inetsoft.web.wiz.service.RenderNotReadyException thrown = assertThrows(
         inetsoft.web.wiz.service.RenderNotReadyException.class,
         () -> controller.image("tok", null, null, null, principal()));
      assertEquals(2, thrown.getRetryAfter());
   }

   // ---------------------------------------------------------------------------
   // Bug 76765 (SSL-004) -- a ScriptException from a broken assembly script must not be
   // swallowed behind WizControllerErrorHandler's generic 500.
   // ---------------------------------------------------------------------------

   @Test
   void imageWrapsAScriptExceptionFromGetViewsheetImageAsAnInternalPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getViewsheetImage(eq(rvs), any(), any(), any(Principal.class)))
         .thenThrow(new inetsoft.util.script.ScriptException(
            "Script execution error in assembly: TotalRevenueText\nScript failed:\n" +
            "ReferenceError: formatShortDollar is not defined"));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.image("tok", null, null, null, principal()));
      assertEquals(PairingException.Kind.INTERNAL, ex.getKind());
      assertTrue(ex.getMessage().contains("formatShortDollar is not defined"));
   }

   @Test
   void imageWrapsAScriptExceptionFromGetAssemblyImageAsAnInternalPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), any(), any(), any(Principal.class)))
         .thenThrow(new inetsoft.util.script.ScriptException(
            "Script execution error in assembly: Chart1\nScript failed:\n" +
            "ReferenceError: formatShortDollar is not defined"));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.image("tok", "Chart1", null, null, principal()));
      assertEquals(PairingException.Kind.INTERNAL, ex.getKind());
      assertTrue(ex.getMessage().contains("formatShortDollar is not defined"));
   }

   // ---------------------------------------------------------------------------
   // Bug 79119 -- a MessageException (e.g. RadarGraphGenerator.checkValidity's "requires at
   // least two measures (Y), or one measure (Y) and one dimension (Break By)" validation
   // message) must not be swallowed behind WizControllerErrorHandler's generic 500 either --
   // the same gap Bug 76765 closed for ScriptException at these same call sites.
   // ---------------------------------------------------------------------------

   @Test
   void imageWrapsAMessageExceptionFromGetViewsheetImageAsABadRequestPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getViewsheetImage(eq(rvs), any(), any(), any(Principal.class)))
         .thenThrow(new MessageException(
            "Parallel coordinate requires at least two measures (Y), or one measure (Y) and " +
            "one dimension (Break By)."));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.image("tok", null, null, null, principal()));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, ex.getKind());
      assertTrue(ex.getMessage().contains("Break By"));
   }

   @Test
   void imageWrapsAMessageExceptionFromGetAssemblyImageAsABadRequestPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), any(), any(), any(Principal.class)))
         .thenThrow(new MessageException(
            "Parallel coordinate requires at least two measures (Y), or one measure (Y) and " +
            "one dimension (Break By)."));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.image("tok", "Chart1", null, null, principal()));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, ex.getKind());
      assertTrue(ex.getMessage().contains("Break By"));
   }

   // ---------------------------------------------------------------------------
   // Bug 79119 (round 2) -- InvalidUserException is also a MessageException subtype, but it
   // has its own dedicated WizControllerErrorHandler mapping (409, re-pair instruction) and
   // must keep propagating unwrapped rather than being caught by the new MessageException arm
   // above and turned into a generic 400 PairingException.
   // ---------------------------------------------------------------------------

   @Test
   void imageDoesNotWrapAnInvalidUserExceptionFromGetViewsheetImage()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getViewsheetImage(eq(rvs), any(), any(), any(Principal.class)))
         .thenThrow(new InvalidUserException("client1 no longer owns the sheet", principal()));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      InvalidUserException ex = assertThrows(InvalidUserException.class,
         () -> controller.image("tok", null, null, null, principal()));
      assertTrue(ex.getMessage().contains("client1 no longer owns the sheet"));
   }

   @Test
   void imageDoesNotWrapAnInvalidUserExceptionFromGetAssemblyImage()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(anyString(), any(Principal.class))).thenReturn(rvs);

      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), any(), any(), any(Principal.class)))
         .thenThrow(new InvalidUserException("client1 no longer owns the sheet", principal()));

      ViewsheetAssemblyAgentController controller = controllerWith(featureOn(), sessions,
                                                                    imageService);

      InvalidUserException ex = assertThrows(InvalidUserException.class,
         () -> controller.image("tok", "Chart1", null, null, principal()));
      assertTrue(ex.getMessage().contains("client1 no longer owns the sheet"));
   }

   /** Feature enabled, only {@code imageService} (and a fixed {@code sessions.resolve}) wired. */
   private static ViewsheetAssemblyAgentController controllerWith(
      SheetAgentFeature feature, ViewsheetSessionService sessions,
      inetsoft.web.wiz.script.ScriptImageService imageService)
   {
      return new ViewsheetAssemblyAgentController(feature, mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          imageService,
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), mock(VSBookmarkService.class),
                                          mock(VSExportService.class), mock(SecurityEngine.class),
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   // ---------------------------------------------------------------------------
   // Bookmark endpoints -- bug #76516 sub-capability 2 (dashboard-export's actual
   // "publish a specific view" mechanism).
   // ---------------------------------------------------------------------------

   @Test
   void listBookmarks_reportsNameTypeDefaultAndCurrentFlags() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      IdentityID owner = new IdentityID("admin", "host-org");
      VSBookmarkInfo shared = new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, owner,
                                                 true, System.currentTimeMillis());
      VSBookmarkInfo mine = new VSBookmarkInfo("My View", VSBookmarkInfo.PRIVATE, owner,
                                               false, System.currentTimeMillis());
      when(rvs.getDefaultBookmark()).thenReturn(new VSBookmark.DefaultBookmark("Q1 Report", owner));
      when(rvs.getOpenedBookmark()).thenReturn(mine);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(shared, mine));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      List<ViewsheetAssemblyAgentController.BookmarkInfo> result =
         controller.listBookmarks("tok", principal());

      assertEquals(List.of(
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "Q1 Report", "shared", "admin", true, true, false),
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "My View", "private", "admin", false, false, true)
      ), legacyFields(result));
   }

   /**
    * Regression for a review finding: {@code isDefault}/{@code isCurrent} used to compare
    * bookmark NAME only, ignoring owner. Two different users can legitimately share a bookmark
    * name (an admin's shared "Q1 Report" and this caller's own private "Q1 Report") -- only the
    * one that actually matches on BOTH name and owner should be flagged.
    */
   @Test
   void listBookmarks_defaultAndCurrentFlagsDistinguishSameNameDifferentOwner() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      IdentityID admin = new IdentityID("admin", "host-org");
      IdentityID caller = new IdentityID("caller", "host-org");
      VSBookmarkInfo adminsShared = new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin,
                                                       true, System.currentTimeMillis());
      VSBookmarkInfo callersOwn = new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, caller,
                                                     false, System.currentTimeMillis());
      // The default/current bookmark is the ADMIN's "Q1 Report" -- the caller's own same-named
      // one must NOT be flagged just because the names match.
      when(rvs.getDefaultBookmark()).thenReturn(new VSBookmark.DefaultBookmark("Q1 Report", admin));
      when(rvs.getOpenedBookmark()).thenReturn(adminsShared);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(adminsShared, callersOwn));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      List<ViewsheetAssemblyAgentController.BookmarkInfo> result =
         controller.listBookmarks("tok", principal());

      assertEquals(List.of(
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "Q1 Report", "shared", "admin", true, true, true),
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "Q1 Report", "private", "caller", false, false, false)
      ), legacyFields(result));
   }

   @Test
   void createBookmark_refusesANameCollisionWithoutCallingTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "private", null),
            principal()));
      assertTrue(thrown.getMessage().contains("already exists"));
      verifyNoInteractions(vsBookmarkService);
   }

   @Test
   void createBookmark_delegatesToAddBookmarkToViewSheetWhenNameIsFree() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(true), eq(true), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.createBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", true),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(true), eq(true), any(Principal.class));
   }

   @Test
   void updateBookmark_refusesWhenTheNameDoesNotExistYet() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Missing"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Missing", null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      // The bookmark-service is still consulted read-only (visibleBookmarks, to look for the
      // name among any OTHER visible bookmark before giving up) -- only the actual write must
      // never happen.
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   /**
    * Regression: omitting type/readOnly used to default them (private/read-only), silently
    * resetting an existing shared/writable bookmark's visibility on every "just refresh the
    * captured state" call. Now reads the current bookmark's own type/readOnly and reuses them
    * when the request doesn't specify.
    */
   @Test
   void updateBookmark_preservesExistingTypeAndReadOnlyWhenOmitted() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class));
   }

   // ---------------------------------------------------------------------------
   // update_bookmark concurrent-edit conflict detection -- bug #76846. bookmarkUpdated/
   // checkBookmark/getBookmarkInfo must all run BEFORE requireOwnBookmark's own containsBookmark
   // call, since containsBookmark unconditionally refreshes rvs's in-memory bookmark baseline for
   // this owner and running the conflict checks after that would always compare a just-refreshed
   // baseline against itself.
   // ---------------------------------------------------------------------------

   /** Bug #76950 -- agent create_bookmark writes the same CREATE audit record the native UI does. */
   @Test
   void createBookmark_writesCreateAuditRecord() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSBookmarkInfo info = new VSBookmarkInfo();
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      when(rvs.getBookmarkInfo(eq("Q1 Report"), any(IdentityID.class))).thenReturn(info);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class))).thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      try(MockedStatic<AuditRecordUtils> audit = mockStatic(AuditRecordUtils.class)) {
         controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", true),
            principal());

         audit.verify(() -> AuditRecordUtils.executeBookmarkRecord(
            vs, info, BookmarkRecord.ACTION_TYPE_CREATE, null));
      }
   }

   /** Bug #76950 -- agent update_bookmark writes the same MODIFY audit record the native UI does. */
   @Test
   void updateBookmark_writesModifyAuditRecord() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSBookmarkInfo info = new VSBookmarkInfo();
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.bookmarkUpdated(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      when(rvs.checkBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      when(rvs.getBookmarkInfo(eq("Q1 Report"), any(IdentityID.class))).thenReturn(info);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class))).thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      try(MockedStatic<AuditRecordUtils> audit = mockStatic(AuditRecordUtils.class)) {
         controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
            principal());

         audit.verify(() -> AuditRecordUtils.executeBookmarkRecord(
            vs, info, BookmarkRecord.ACTION_TYPE_MODIFY, null));
      }
   }

   /** Bug #80112: (Home) is the initial view; only the first user to open the dashboard may update it. */
   @Test
   void updateBookmark_homeRefusedWhenAnotherUsersSheetHoldsTheLock() throws Exception {
      inetsoft.uql.asset.AssetEntry entry = homeEntry();
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(new IdentityID("first", "host-org").convertToKey());
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> updateHome(entry, engine, vsBookmarkService));

      assertTrue(ex.getMessage().contains("(Home)"), ex.getMessage());
      assertTrue(ex.getMessage().contains("first user to open the dashboard"), ex.getMessage());
      assertTrue(ex.getMessage().contains("first"), ex.getMessage());
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(any(), any(), anyInt(),
         anyBoolean(), anyBoolean(), any(Principal.class), any(Principal.class));
      // the check must not leave its flag on the shared entry
      assertNull(entry.getProperty("homeBookmarkSaved"));
   }

   @Test
   void updateBookmark_homeAllowedForTheFirstOpener() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(ownerKeyOfCaller());
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);

      updateHome(homeEntry(), engine, vsBookmarkService);

      verify(vsBookmarkService).addBookmarkToViewSheet(any(), eq("(Home)"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_homeAllowedWhenNoOtherSheetIsOpen() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(null);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);

      updateHome(homeEntry(), engine, vsBookmarkService);

      verify(vsBookmarkService).addBookmarkToViewSheet(any(), eq("(Home)"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_otherBookmarksAreNotSubjectToTheFirstOpenerRule() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(homeEntry());
      when(rvs.checkBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), any(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);

      controllerForBookmarks(sessions, vsBookmarkService, permissionDenied(), engine).updateBookmark(
         "tok", new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         principal());

      verify(engine, never()).getLockOwner(any());
   }

   /** Bug #80165: (Home) is written into the dashboard asset, after every refusal check. */
   @Test
   void updateBookmark_homeWritesTheAssetBetweenTheChecksAndTheOwnStoreWrite() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(null);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);

      updateHome(homeEntry(), engine, vsBookmarkService);

      InOrder order = org.mockito.Mockito.inOrder(vsBookmarkService);
      order.verify(vsBookmarkService).checkAddBookmark(any(), eq("(Home)"), eq(true),
         any(Principal.class), any(Principal.class));
      order.verify(vsBookmarkService).saveHomeBookmarkAsset(any(), any(), any(), any(), any());
      order.verify(vsBookmarkService).addBookmarkToViewSheet(any(), eq("(Home)"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_homeRefusedByLockWritesNothing() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(new IdentityID("first", "host-org").convertToKey());
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);

      assertThrows(IllegalArgumentException.class,
         () -> updateHome(homeEntry(), engine, vsBookmarkService));

      verify(vsBookmarkService, never()).saveHomeBookmarkAsset(any(), any(), any(), any(), any());
   }

   @Test
   void updateBookmark_homeWithoutWritePermissionIsRefusedAndNothingIsWritten() throws Exception {
      try(org.mockito.MockedStatic<XSessionService> sessionService =
             mockStatic(XSessionService.class))
      {
         sessionService.when(XSessionService::getService).thenReturn(new XSessionService());
         homeWithoutWritePermission();
      }
   }

   private void homeWithoutWritePermission() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      AssetRepository repo = mock(AssetRepository.class);
      when(engine.getAssetRepository()).thenReturn(repo);
      when(engine.getLockOwner(any())).thenReturn(null);
      when(repo.containsEntry(any())).thenReturn(true);
      org.mockito.Mockito.doThrow(new MessageException("Write access denied")).when(repo)
         .checkAssetPermission(any(), any(), eq(ResourceAction.WRITE));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      IdentityID id = IdentityID.getIdentityIDFromKey("admin");
      SRPrincipal wiz = new SRPrincipal(id, new IdentityID[0], new String[0], id.orgID, 1L);
      wiz.setProperty("wiz", "true");

      PairingException ex = assertThrows(PairingException.class,
         () -> updateHome(homeEntry(), engine, vsBookmarkService, wiz));

      assertTrue(ex.getMessage().contains("(Home)"), ex.getMessage());
      assertTrue(ex.getMessage().contains("Write access denied"), ex.getMessage());
      verify(vsBookmarkService, never()).saveHomeBookmarkAsset(any(), any(), any(), any(), any());
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(any(), any(), anyInt(),
         anyBoolean(), anyBoolean(), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_homeEngineRefusalIsReportedByNameAndOwnStoreIsNotWritten() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      when(engine.getLockOwner(any())).thenReturn(null);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.saveHomeBookmarkAsset(any(), any(), any(), any(), any()))
         .thenThrow(new MessageException("Asset is locked"));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> updateHome(homeEntry(), engine, vsBookmarkService, principal(), false));

      assertTrue(ex.getMessage().contains("(Home)"), ex.getMessage());
      assertTrue(ex.getMessage().contains("Asset is locked"), ex.getMessage());
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(any(), any(), anyInt(),
         anyBoolean(), anyBoolean(), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_nonHomeNeverWritesTheAsset() throws Exception {
      inetsoft.analytic.composition.ViewsheetService engine =
         mock(inetsoft.analytic.composition.ViewsheetService.class);
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(homeEntry());
      when(rvs.checkBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), any(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);

      controllerForBookmarks(sessions, vsBookmarkService, permissionDenied(), engine).updateBookmark(
         "tok", new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         principal());

      verify(vsBookmarkService, never()).saveHomeBookmarkAsset(any(), any(), any(), any(), any());
   }

   private static inetsoft.uql.asset.AssetEntry homeEntry() {
      return new inetsoft.uql.asset.AssetEntry(inetsoft.uql.asset.AssetRepository.GLOBAL_SCOPE,
         inetsoft.uql.asset.AssetEntry.Type.VIEWSHEET, "Dash", null, "host-org");
   }

   private static String ownerKeyOfCaller() {
      return principal().getName();
   }

   private static void updateHome(inetsoft.uql.asset.AssetEntry entry,
                                  inetsoft.analytic.composition.ViewsheetService engine,
                                  VSBookmarkService vsBookmarkService) throws Exception
   {
      updateHome(entry, engine, vsBookmarkService, principal(), true);
   }

   private static void updateHome(inetsoft.uql.asset.AssetEntry entry,
                                  inetsoft.analytic.composition.ViewsheetService engine,
                                  VSBookmarkService vsBookmarkService, Principal caller)
      throws Exception
   {
      updateHome(entry, engine, vsBookmarkService, caller, true);
   }

   private static void updateHome(inetsoft.uql.asset.AssetEntry entry,
                                  inetsoft.analytic.composition.ViewsheetService engine,
                                  VSBookmarkService vsBookmarkService, Principal caller,
                                  boolean stubSave) throws Exception
   {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getEntry()).thenReturn(entry);
      when(rvs.bookmarkUpdated(eq("(Home)"), any(IdentityID.class))).thenReturn(false);
      when(rvs.checkBookmark(eq("(Home)"), any(IdentityID.class))).thenReturn(true);
      when(rvs.containsBookmark(eq("(Home)"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), any(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);
      when(vsBookmarkService.checkAddBookmark(any(), any(), anyBoolean(), any(Principal.class),
         any(Principal.class))).thenReturn(ok);

      if(stubSave) {
         when(vsBookmarkService.saveHomeBookmarkAsset(any(), any(), any(), any(), any()))
            .thenReturn(true);
      }

      controllerForBookmarks(sessions, vsBookmarkService, permissionDenied(), engine).updateBookmark(
         "tok", new ViewsheetAssemblyAgentController.SaveBookmarkRequest("(Home)", null, null),
         caller);
   }

   @Test
   void updateBookmark_succeedsNormallyWhenNoConflict() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.bookmarkUpdated(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      when(rvs.checkBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class))).thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_refusesWhenModifiedBySomeoneElse() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.bookmarkUpdated(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("was modified by someone else"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
      // The ordering fix itself: bookmarkUpdated must be checked BEFORE requireOwnBookmark's own
      // containsBookmark call ever refreshes the in-memory baseline it needs to compare against.
      verify(rvs, never()).containsBookmark(anyString(), any(IdentityID.class));
   }

   /**
    * Bug #80108 -- the conflict check must key on the bookmark's real owner, not the caller.
    * Stubs use eq(owner) so an owner mix-up cannot pass.
    */
   @Test
   void updateBookmark_otherOwnersWritableBookmark_staleBaseline_isRefused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      IdentityID ownerA = IdentityID.getIdentityIDFromKey("alice");
      when(rvs.bookmarkUpdated("Team View", ownerA)).thenReturn(true);
      when(rvs.bookmarkUpdated("Team View", caller)).thenReturn(false);
      when(rvs.checkBookmark("Team View", ownerA)).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Team View", VSBookmarkInfo.ALLSHARE, ownerA, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Team View", null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("Team View"));
      assertTrue(thrown.getMessage().contains("modified by someone else"));
      verify(rvs).bookmarkUpdated("Team View", ownerA);
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
      verify(rvs, never()).containsBookmark(anyString(), any(IdentityID.class));
      verify(rvs, never()).bookmarkWritable(anyString(), any(IdentityID.class));
   }

   @Test
   void updateBookmark_otherOwnersWritableBookmark_notStale_proceeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID ownerA = IdentityID.getIdentityIDFromKey("alice");
      when(rvs.bookmarkUpdated("Team View", ownerA)).thenReturn(false);
      when(rvs.checkBookmark("Team View", ownerA)).thenReturn(true);
      when(rvs.containsBookmark(eq("Team View"), any(IdentityID.class))).thenReturn(false);
      when(rvs.bookmarkWritable("Team View", ownerA)).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Team View", VSBookmarkInfo.ALLSHARE, ownerA, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Team View"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class))).thenReturn(ok);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Team View", null, null),
         principal());

      verify(rvs).bookmarkUpdated("Team View", ownerA);
      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Team View"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void updateBookmark_sameNameOwnedByCallerAndOther_usesCallersOwn() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      IdentityID ownerA = IdentityID.getIdentityIDFromKey("alice");
      when(rvs.bookmarkUpdated("Team View", ownerA)).thenReturn(true);
      when(rvs.bookmarkUpdated("Team View", caller)).thenReturn(false);
      when(rvs.checkBookmark("Team View", caller)).thenReturn(true);
      when(rvs.containsBookmark("Team View", caller)).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Team View", VSBookmarkInfo.ALLSHARE, ownerA, false,
                            System.currentTimeMillis()),
         new VSBookmarkInfo("Team View", VSBookmarkInfo.PRIVATE, caller, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Team View"), anyInt(),
         anyBoolean(), eq(true), any(Principal.class), any(Principal.class))).thenReturn(ok);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Team View", null, null),
         principal());

      verify(rvs).bookmarkUpdated("Team View", caller);
      verify(rvs, never()).bookmarkUpdated("Team View", ownerA);
   }

   @Test
   void updateBookmark_refusesWhenDeletedBySomeoneElse() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.bookmarkUpdated(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      when(rvs.checkBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      // Non-null: this session's own cached baseline DID know this name -- distinguishes a real
      // deletion from an ordinary typo/never-existed name (checkBookmark alone cannot tell the
      // two apart, since it is a stateless, always-fresh existence check).
      when(rvs.getBookmarkInfo(eq("Q1 Report"), any(IdentityID.class))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE,
                            IdentityID.getIdentityIDFromKey("admin"), false,
                            System.currentTimeMillis()));
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("was deleted by someone else"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
      verify(rvs, never()).containsBookmark(anyString(), any(IdentityID.class));
   }

   /**
    * A typo'd/never-existed name must NOT be misreported as a deletion: {@code checkBookmark}
    * alone cannot distinguish "deleted since this session last saw it" from "never existed" --
    * only a name this session's own cached baseline ({@code getBookmarkInfo}) actually knew about
    * gets the "deleted by someone else" wording. Everything else falls through to
    * {@code requireOwnBookmark}'s existing, generic not-found message.
    */
   @Test
   void updateBookmark_typoStillGetsTheGenericNotFoundMessageNotAFalseDeletedReport() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.bookmarkUpdated(eq("Q1 Reprot"), any(IdentityID.class))).thenReturn(false);
      when(rvs.checkBookmark(eq("Q1 Reprot"), any(IdentityID.class))).thenReturn(false);
      when(rvs.getBookmarkInfo(eq("Q1 Reprot"), any(IdentityID.class))).thenReturn(null);
      when(rvs.containsBookmark(eq("Q1 Reprot"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of());
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Reprot", null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      assertFalse(thrown.getMessage().contains("deleted"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   @Test
   void deleteBookmark_refusesWhenTheNameDoesNotExist() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Missing"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Missing"), "", principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      verify(vsBookmarkService, never()).deleteBookmark(any(), any(), any(), any(), any());
   }

   /**
    * Regression for a review finding: {@code list_bookmarks} shows shared/group bookmarks owned
    * by OTHER users, but delete/update/set-default only ever act on the caller's own. Without
    * this distinction, an agent that saw such a bookmark via list_bookmarks and then tried to
    * act on it got a plain "no bookmark named X" -- indistinguishable from "that name is free".
    */
   @Test
   void deleteBookmark_distinguishesNotOwnedFromNotExisting() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      // A genuinely different owner from whatever principal() resolves to -- "admin" alone
      // resolves to IdentityID("admin", "host-org") in this Spring-context-free test (the
      // default org fallback), so this fixture must differ by more than just the name.
      IdentityID someoneElse = new IdentityID("someone-else", "host-org");
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, someoneElse, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", principal()));
      assertTrue(thrown.getMessage().contains("owned by someone else"));
      verify(vsBookmarkService, never()).deleteBookmark(any(), any(), any(), any(), any());
   }

   /**
    * Regression for #76843: {@code getBookmarks()} synthesizes a {@code (Home)} entry
    * attributed to the calling user when no real one has been persisted for this session (the
    * case for a Composer/design-mode session, which never writes {@code (Home)} through),
    * while {@code containsBookmark} -- which only sees real, persisted rows -- reports {@code
    * false} for the same name. Without inspecting the matched entry's own owner,
    * {@code requireOwnBookmark} mistook that synthesized self-ownership for "owned by someone
    * else".
    */
   @Test
   void deleteBookmark_treatsTheSynthesizedHomeBookmarkAsOwnedByTheCaller() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq(VSBookmark.HOME_BOOKMARK), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      // The real RuntimeViewsheet#bookmarkWritable always returns true when owner == caller
      // (its own first branch, before consulting readOnly at all) -- stubbed here to reflect
      // that, since the guard now consults it instead of a literal owner-equality check.
      when(rvs.bookmarkWritable(eq(VSBookmark.HOME_BOOKMARK), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.deleteBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest(VSBookmark.HOME_BOOKMARK), "",
         principal());

      verify(vsBookmarkService).deleteBookmark(eq("runtime-1"), any(VSEditBookmarkEvent.class),
         any(Principal.class), any(), eq(""));
   }

   /** Same #76843 fix, exercised through {@code update_bookmark}. */
   @Test
   void updateBookmark_treatsTheSynthesizedHomeBookmarkAsOwnedByTheCaller() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq(VSBookmark.HOME_BOOKMARK), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      // The real RuntimeViewsheet#bookmarkWritable always returns true when owner == caller
      // (its own first branch, before consulting readOnly at all) -- stubbed here to reflect
      // that, since the guard now consults it instead of a literal owner-equality check.
      when(rvs.bookmarkWritable(eq(VSBookmark.HOME_BOOKMARK), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq(VSBookmark.HOME_BOOKMARK),
         anyInt(), anyBoolean(), eq(true), any(Principal.class), any(Principal.class)))
         .thenReturn(ok);
      when(vsBookmarkService.checkAddBookmark(any(), any(), anyBoolean(), any(Principal.class),
         any(Principal.class))).thenReturn(ok);
      when(vsBookmarkService.saveHomeBookmarkAsset(any(), any(), any(), any(), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest(VSBookmark.HOME_BOOKMARK, null, null),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq(VSBookmark.HOME_BOOKMARK),
         anyInt(), anyBoolean(), eq(true), any(Principal.class), any(Principal.class));
   }

   /** Same #76843 fix, exercised through {@code set_default_bookmark}. */
   @Test
   void setDefaultBookmark_treatsTheSynthesizedHomeBookmarkAsOwnedByTheCaller() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq(VSBookmark.HOME_BOOKMARK), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.setDefaultBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest(VSBookmark.HOME_BOOKMARK), principal());

      ArgumentCaptor<VSBookmark.DefaultBookmark> captor =
         ArgumentCaptor.forClass(VSBookmark.DefaultBookmark.class);
      verify(rvs).setDefaultBookmark(captor.capture());
      assertEquals(VSBookmark.HOME_BOOKMARK, captor.getValue().getName());
   }

   /**
    * Delegates to {@link VSBookmarkService#deleteBookmark} with {@code confirmed=false} so its
    * OWN schedule-task-usage check still runs -- {@code confirmed=true} would skip it entirely.
    */
   @Test
   void deleteBookmark_delegatesWithConfirmedFalseSoTheScheduleTaskCheckStillRuns() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.deleteBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", principal());

      ArgumentCaptor<VSEditBookmarkEvent> captor = ArgumentCaptor.forClass(VSEditBookmarkEvent.class);
      verify(vsBookmarkService).deleteBookmark(eq("runtime-1"), captor.capture(),
         any(Principal.class), any(), eq(""));
      assertEquals("Q1 Report", captor.getValue().vsBookmarkInfoModel().name());
      assertFalse(captor.getValue().confirmed());
   }

   /**
    * Regression for a live-testing finding: an event built without {@code owner} makes
    * {@link VSBookmarkService#deleteBookmark} look up the bookmark under an empty identity,
    * silently no-op the removal, and still report success -- the owner must be the CALLING
    * principal's, matching what {@code ownerOf(user)} already supplies to the existence check
    * two lines above.
    */
   @Test
   void deleteBookmark_setsOwnerToTheCallingPrincipalOnTheEvent() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.deleteBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", principal());

      ArgumentCaptor<VSEditBookmarkEvent> captor = ArgumentCaptor.forClass(VSEditBookmarkEvent.class);
      verify(vsBookmarkService).deleteBookmark(eq("runtime-1"), captor.capture(),
         any(Principal.class), any(), eq(""));
      assertEquals(IdentityID.getIdentityIDFromKey("admin"),
         captor.getValue().vsBookmarkInfoModel().owner());
   }

   @Test
   void setDefaultBookmark_refusesWhenTheNameDoesNotExist() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Missing"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(sessions, mock(VSBookmarkService.class));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.setDefaultBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Missing"), principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
   }

   /** Bug #80168: set_default_bookmark runs setDefault for the given principal/entry org combo. */
   private RuntimeViewsheet setDefaultOnOrgs(String entryOrg, String principalOrg,
                                              boolean globallyVisible) throws Exception
   {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.getOrgID()).thenReturn(entryOrg);
      when(rvs.getEntry()).thenReturn(entry);
      inetsoft.uql.XPrincipal user = mock(inetsoft.uql.XPrincipal.class);
      when(user.getOrgId()).thenReturn(principalOrg);
      when(user.getName()).thenReturn("admin");

      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(sessions, mock(VSBookmarkService.class));

      try(MockedStatic<inetsoft.sree.internal.SUtil> sutil =
             mockStatic(inetsoft.sree.internal.SUtil.class))
      {
         sutil.when(() -> inetsoft.sree.internal.SUtil.isDefaultVSGloballyVisible(user))
            .thenReturn(globallyVisible);
         controller.setDefaultBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), user);
      }

      return rvs;
   }

   @Test
   void setDefaultBookmark_refusesOtherOrgUserOnDefaultOrgDashboard() throws Exception {
      String defaultOrg = inetsoft.sree.security.Organization.getDefaultOrganizationID();
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.getOrgID()).thenReturn(defaultOrg);
      when(rvs.getEntry()).thenReturn(entry);
      inetsoft.uql.XPrincipal user = mock(inetsoft.uql.XPrincipal.class);
      when(user.getOrgId()).thenReturn("orgA");
      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(sessions, mock(VSBookmarkService.class));

      try(MockedStatic<inetsoft.sree.internal.SUtil> sutil =
             mockStatic(inetsoft.sree.internal.SUtil.class))
      {
         sutil.when(() -> inetsoft.sree.internal.SUtil.isDefaultVSGloballyVisible(user))
            .thenReturn(true);
         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.setDefaultBookmark("tok",
               new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), user));
         assertTrue(thrown.getMessage().startsWith("set_default_bookmark: "));
         assertTrue(thrown.getMessage().contains(Catalog.getCatalog()
            .getString(VSBookmarkService.DEFAULT_ORG_DENIED_KEY)));
      }

      verify(rvs, never()).setDefaultBookmark(any());
   }

   @Test
   void setDefaultBookmark_allowsSameOrgNonDefaultOrgEntryAndSiteAdmin() throws Exception {
      String defaultOrg = inetsoft.sree.security.Organization.getDefaultOrganizationID();
      verify(setDefaultOnOrgs(defaultOrg, defaultOrg, true)).setDefaultBookmark(any());
      verify(setDefaultOnOrgs("some-other-org-entry", "orgA", true)).setDefaultBookmark(any());
      verify(setDefaultOnOrgs(defaultOrg, "orgA", false)).setDefaultBookmark(any());
   }

   @Test
   void setDefaultBookmark_delegatesToRuntimeViewsheetSetDefaultBookmark() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);

      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(sessions, mock(VSBookmarkService.class));
      controller.setDefaultBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), principal());

      ArgumentCaptor<VSBookmark.DefaultBookmark> captor =
         ArgumentCaptor.forClass(VSBookmark.DefaultBookmark.class);
      verify(rvs).setDefaultBookmark(captor.capture());
      assertEquals("Q1 Report", captor.getValue().getName());
   }

   /**
    * Regression for a review finding: {@code set_default_bookmark} previously called
    * {@link RuntimeViewsheet#setDefaultBookmark} directly, which silently no-ops (no exception,
    * nothing persisted) for an unsaved (temporary-scope) viewsheet instead of a clear error --
    * the same "silently succeeds without doing anything" class of bug this PR's delete_bookmark
    * owner fix set out to close elsewhere in this file.
    */
   @Test
   void setDefaultBookmark_refusesOnAnUnsavedTemporaryScopeViewsheet() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      Viewsheet vs = mock(Viewsheet.class);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.getScope()).thenReturn(AssetRepository.TEMPORARY_SCOPE);
      when(vs.getRuntimeEntry()).thenReturn(entry);
      when(rvs.getViewsheet()).thenReturn(vs);

      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(sessions, mock(VSBookmarkService.class));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.setDefaultBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), principal()));
      assertTrue(thrown.getMessage().contains("must be saved"));
      verify(rvs, never()).setDefaultBookmark(any());
   }

   @Test
   void gotoBookmark_refusesWhenNoBookmarkOfThatNameIsVisible() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Missing"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of());
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.gotoBookmark("tok",
            new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Missing", null), "",
            principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      verify(vsBookmarkService, never()).gotoBookmark(any(), any(), any(), any(), any());
   }

   @Test
   void gotoBookmark_refusesAmbiguousNameWithoutOwner() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID alice = new IdentityID("alice", "host-org");
      IdentityID bob = new IdentityID("bob", "host-org");
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, alice, true,
                            System.currentTimeMillis()),
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, bob, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.gotoBookmark("tok",
            new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", null), "",
            principal()));
      assertTrue(thrown.getMessage().contains("alice"));
      assertTrue(thrown.getMessage().contains("bob"));
      verify(vsBookmarkService, never()).gotoBookmark(any(), any(), any(), any(), any());
   }

   @Test
   void gotoBookmark_resolvesToCallersOwnBookmarkWhenOwnerOmitted() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.gotoBookmark("tok",
         new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", null), "",
         principal());

      ArgumentCaptor<VSEditBookmarkEvent> captor = ArgumentCaptor.forClass(VSEditBookmarkEvent.class);
      verify(vsBookmarkService).gotoBookmark(eq("runtime-1"), captor.capture(),
         any(Principal.class), any(), eq(""));
      assertEquals(IdentityID.getIdentityIDFromKey("admin"),
         captor.getValue().vsBookmarkInfoModel().owner());
   }

   /** Bug #79947: a MessageException from the Home hop must reach the agent with its text. */
   @Test
   void gotoBookmark_surfacesMessageExceptionTextAsPairingException() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      doThrow(new inetsoft.util.MessageException(
         "Cannot go to (Home): the viewsheet has not been saved yet. Save the viewsheet first."))
         .when(vsBookmarkService).gotoBookmark(any(), any(), any(), any(), any());
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      inetsoft.web.wiz.pairing.PairingException thrown = assertThrows(
         inetsoft.web.wiz.pairing.PairingException.class,
         () -> controller.gotoBookmark("tok",
            new ViewsheetAssemblyAgentController.GotoBookmarkRequest("(Home)", null), "",
            principal()));
      assertTrue(thrown.getMessage().contains("(Home)")
                    && thrown.getMessage().contains("Save the viewsheet first"),
                 thrown.getMessage());
   }

   @Test
   void gotoBookmark_resolvesByExplicitOwnerAmongSeveralVisible() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      IdentityID bob = new IdentityID("bob", "host-org");
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, true,
                            System.currentTimeMillis()),
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, bob, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.gotoBookmark("tok",
         new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", "bob"), "",
         principal());

      ArgumentCaptor<VSEditBookmarkEvent> captor = ArgumentCaptor.forClass(VSEditBookmarkEvent.class);
      verify(vsBookmarkService).gotoBookmark(eq("runtime-1"), captor.capture(),
         any(Principal.class), any(), eq(""));
      assertEquals(bob, captor.getValue().vsBookmarkInfoModel().owner());
   }

   @Test
   void gotoBookmark_delegatesToVsBookmarkServiceGotoBookmark() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.gotoBookmark("tok",
         new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", null), "",
         principal());

      verify(vsBookmarkService).gotoBookmark(eq("runtime-1"), any(VSEditBookmarkEvent.class),
         any(Principal.class), any(), eq(""));
   }

   /** A runtime whose sheet has one Form table with an already-built lens (pending or not). */
   private static RuntimeViewsheet rvsWithFormTable(boolean pending) {
      inetsoft.uql.viewsheet.TableVSAssembly table = mock(inetsoft.uql.viewsheet.TableVSAssembly.class);
      inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo info =
         mock(inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo.class);
      when(info.isForm()).thenReturn(true);
      doReturn(info).when(table).getInfo();
      when(table.getAbsoluteName()).thenReturn("AdminTable");
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies(true)).thenReturn(new inetsoft.uql.asset.Assembly[] { table });
      inetsoft.report.composition.FormTableLens lens =
         mock(inetsoft.report.composition.FormTableLens.class);
      when(lens.isChanged()).thenReturn(pending);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getCachedFormTableLens("AdminTable")).thenReturn(lens);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.containsBookmark(anyString(), any(IdentityID.class))).thenReturn(true);
      return rvs;
   }

   /**
    * Bug #80876: goto_bookmark resets the whole sheet, dropping a Form table's pending edits. It
    * is refused before the runtime is touched, naming the table, for an ordinary bookmark and for
    * (Home).
    */
   @org.junit.jupiter.params.ParameterizedTest
   @org.junit.jupiter.params.provider.ValueSource(strings = { "Q1 Report", "(Home)" })
   void gotoBookmark_isRefusedWhileAFormTableHasPendingEdits(String bookmark) throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = rvsWithFormTable(true);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.gotoBookmark("tok",
            new ViewsheetAssemblyAgentController.GotoBookmarkRequest(bookmark, null), "",
            principal()));

      assertTrue(thrown.getMessage().contains("AdminTable"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("pending (not yet applied) row edits"),
                 thrown.getMessage());
      assertTrue(thrown.getMessage().contains("discardPending: true"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Nothing was changed"), thrown.getMessage());
      verify(vsBookmarkService, never()).gotoBookmark(any(), any(), any(), any(), any());
      verify(rvs, never()).resetUserBookmark(any());
      verify(rvs, never()).gotoBookmark(any(), any(), any());
   }

   @Test
   void gotoBookmark_proceedsWithDiscardPending() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      wireMutate(sessions, rvsWithFormTable(true));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.gotoBookmark("tok",
         new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", null, true), "",
         principal());

      verify(vsBookmarkService).gotoBookmark(eq("runtime-1"), any(VSEditBookmarkEvent.class),
         any(Principal.class), any(), eq(""));
   }

   @Test
   void gotoBookmark_proceedsWhenNoFormTableHasPendingEdits() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      wireMutate(sessions, rvsWithFormTable(false));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.gotoBookmark("tok",
         new ViewsheetAssemblyAgentController.GotoBookmarkRequest("Q1 Report", null), "",
         principal());

      verify(vsBookmarkService).gotoBookmark(eq("runtime-1"), any(VSEditBookmarkEvent.class),
         any(Principal.class), any(), eq(""));
   }

   @Test
   void gotoBookmarkRequest_absentDiscardPendingDeserializesToNull() throws Exception {
      com.fasterxml.jackson.databind.ObjectMapper mapper =
         new com.fasterxml.jackson.databind.ObjectMapper();

      assertNull(mapper.readValue("{\"name\":\"b\"}",
         ViewsheetAssemblyAgentController.GotoBookmarkRequest.class).discardPending());
      assertEquals(Boolean.TRUE, mapper.readValue("{\"name\":\"b\",\"discardPending\":true}",
         ViewsheetAssemblyAgentController.GotoBookmarkRequest.class).discardPending());
   }

   // ---------------------------------------------------------------------------
   // rename_bookmark -- bug #76827. Preserves the bookmark's own saved state (unlike
   // update_bookmark, which always recaptures the current runtime), via
   // VSBookmarkService#renameBookmarkInViewSheet -> RuntimeViewsheet#editBookmark. Restricted to
   // bookmarks the caller owns outright: editBookmark has no owner parameter of its own and
   // always operates on the runtime viewsheet's own owning principal's bookmarks, so (unlike
   // update_bookmark/delete_bookmark) a shared writable bookmark owned by someone else is refused
   // rather than silently mis-targeting the wrong bookmark.
   // ---------------------------------------------------------------------------

   @Test
   void renameBookmark_refusesWhenTheNameDoesNotExist() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Missing"), any(IdentityID.class))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of());
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Missing", "New Name", null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      verify(vsBookmarkService, never()).renameBookmarkInViewSheet(
         any(), any(), any(), anyInt(), anyBoolean(), anyBoolean(), any());
   }

   @Test
   void renameBookmark_missingNewNameRefusedWithoutCallingTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", "  ", null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("requires 'newName'"));
      verifyNoInteractions(vsBookmarkService);
   }

   @Test
   void renameBookmark_refusesTheHomeBookmarkWithoutCallingTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               VSBookmark.HOME_BOOKMARK, "New Name", null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains(VSBookmark.HOME_BOOKMARK));
      verifyNoInteractions(vsBookmarkService);
   }

   @Test
   void renameBookmark_refusesRenamingToTheHomeBookmarkWithoutCallingTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Some Bookmark", VSBookmark.HOME_BOOKMARK, null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains(VSBookmark.HOME_BOOKMARK));
      verifyNoInteractions(vsBookmarkService);
   }

   /**
    * A shared bookmark owned by someone else (even a writable one, unlike update_bookmark/
    * delete_bookmark) is refused -- RuntimeViewsheet#editBookmark has no owner parameter and
    * always operates on the runtime viewsheet's own owning principal's bookmarks, so reusing it
    * on a bookmark actually owned by someone else would silently target the wrong bookmark.
    */
   @Test
   void renameBookmark_ownedBySomeoneElse_refusedEvenWhenWritable() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", "Q1 Report Renamed", null, null, null),
            () -> "user0"));
      assertTrue(thrown.getMessage().contains("owned by someone else"));
      verify(vsBookmarkService, never()).renameBookmarkInViewSheet(
         any(), any(), any(), anyInt(), anyBoolean(), anyBoolean(), any());
   }

   @Test
   void renameBookmark_preservesExistingTypeAndReadOnlyWhenOmitted() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.GROUPSHARE, admin, false,
                            System.currentTimeMillis()));
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"),
         eq("Q1 Report"), eq(VSBookmarkInfo.GROUPSHARE), eq(false), eq(false), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.renameBookmark("tok",
         new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
            "Q1 Report", "Q1 Report v2", null, null, null),
         principal());

      verify(vsBookmarkService).renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"),
         eq("Q1 Report"), eq(VSBookmarkInfo.GROUPSHARE), eq(false), eq(false), any(Principal.class));
   }

   @Test
   void renameBookmark_passesConfirmedThroughToTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, true,
                            System.currentTimeMillis()));
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"),
         eq("Q1 Report"), anyInt(), anyBoolean(), eq(true), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.renameBookmark("tok",
         new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
            "Q1 Report", "Q1 Report v2", null, null, true),
         principal());

      verify(vsBookmarkService).renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"),
         eq("Q1 Report"), anyInt(), anyBoolean(), eq(true), any(Principal.class));
   }

   /** {@code requireOk} converts a non-OK {@link MessageCommand} into a thrown, tool-named
    *  error -- confirms rename_bookmark relies on that same shared convention. */
   @Test
   void renameBookmark_refusalFromServiceIsSurfacedAsAnError() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, true,
                            System.currentTimeMillis()));
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand refused = new MessageCommand();
      refused.setType(MessageCommand.Type.ERROR);
      refused.setMessage("used in a schedule task");
      when(vsBookmarkService.renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"),
         eq("Q1 Report"), anyInt(), anyBoolean(), eq(false), any(Principal.class)))
         .thenReturn(refused);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", "Q1 Report v2", null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("used in a schedule task"));
   }

   // ---------------------------------------------------------------------------
   // Bug #76845 -- a readOnly:false shared/group bookmark owned by someone else was rejected
   // identically to a readOnly:true one, because requireOwnBookmark never consulted
   // RuntimeViewsheet#bookmarkWritable at all (a literal owner-equality check only). Fixed by
   // consulting bookmarkWritable for update_bookmark/delete_bookmark, and by threading the
   // RESOLVED TARGET OWNER (not the caller) through to the actual write/delete -- otherwise the
   // write would silently land on a new, distinct (name, caller) bookmark instead of overriding
   // the shared one the guard approved. set_default_bookmark gets a separate, narrower guard
   // (requireVisibleBookmark) that drops the writability check entirely, since it never writes
   // to the target bookmark's own data.
   // ---------------------------------------------------------------------------

   @Test
   void updateBookmark_nonOwnerAllshareReadOnlyFalse_succeedsAndTargetsOriginalOwner() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      // caller is "user0" -- NOT "admin", the bookmark's actual owner.
      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         () -> "user0");

      ArgumentCaptor<Principal> ownerCaptor = ArgumentCaptor.forClass(Principal.class);
      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), ownerCaptor.capture(), any(Principal.class));
      assertEquals(admin, IdentityID.getIdentityIDFromKey(ownerCaptor.getValue().getName()));
   }

   @Test
   void updateBookmark_nonOwnerGroupshareReadOnlyFalse_succeedsAndTargetsOriginalOwner() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.GROUPSHARE, admin, false,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.GROUPSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class)))
         .thenReturn(ok);

      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
         () -> "user0");

      ArgumentCaptor<Principal> ownerCaptor = ArgumentCaptor.forClass(Principal.class);
      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.GROUPSHARE), eq(false), eq(true), ownerCaptor.capture(), any(Principal.class));
      assertEquals(admin, IdentityID.getIdentityIDFromKey(ownerCaptor.getValue().getName()));
   }

   /**
    * Negative regression guard: a readOnly:true shared bookmark owned by someone else must still
    * be rejected -- {@code bookmarkWritable} is stubbed to explicitly return {@code false} (its
    * real answer for this exact case) rather than left to Mockito's own false-for-unstubbed
    * default, so this proves the guard genuinely consults {@code bookmarkWritable} rather than
    * merely never reaching a stub that happens to default the same way.
    */
   @Test
   void updateBookmark_nonOwnerAllshareReadOnlyTrue_stillRejected() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, null),
            () -> "user0"));
      assertTrue(thrown.getMessage().contains("shared read-only by"));
      verify(rvs).bookmarkWritable(eq("Q1 Report"), eq(admin));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   @Test
   void deleteBookmark_nonOwnerAllshareReadOnlyFalse_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      // readOnly:false only lets others overwrite, never delete (the Viewer's Remove button is
      // owner-only) -- the delete must not reach VSBookmarkService at all.
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", () -> "user0"));
      assertTrue(thrown.getMessage().contains("only its owner can delete it"));
      verify(vsBookmarkService, never()).deleteBookmark(any(), any(), any(), any(), any());
   }

   @Test
   void deleteBookmark_nonOwnerGroupshareReadOnlyFalse_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.GROUPSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      // readOnly:false only lets others overwrite, never delete (the Viewer's Remove button is
      // owner-only) -- the delete must not reach VSBookmarkService at all.
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", () -> "user0"));
      assertTrue(thrown.getMessage().contains("only its owner can delete it"));
      verify(vsBookmarkService, never()).deleteBookmark(any(), any(), any(), any(), any());
   }

   /** Negative regression guard, same shape as {@code updateBookmark}'s own above. */
   @Test
   void deleteBookmark_nonOwnerAllshareReadOnlyTrue_stillRejected() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(admin))).thenReturn(false);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), "", () -> "user0"));
      assertTrue(thrown.getMessage().contains("owned by someone else"));
      verify(rvs).bookmarkWritable(eq("Q1 Report"), eq(admin));
      verify(vsBookmarkService, never()).deleteBookmark(any(), any(), any(), any(), any());
   }

   /**
    * {@code set_default_bookmark} never writes to the target bookmark's own data -- unlike
    * update/delete, this is the case a naive "consult bookmarkWritable everywhere" fix would
    * still get wrong: a readOnly:true shared bookmark still must be settable as the caller's own
    * default, matching the native "set as default" UI action, which performs no
    * ownership/writability check on the target at all.
    */
   @Test
   void setDefaultBookmark_nonOwnerReadOnlyTrue_succeedsAndTargetsOriginalOwner() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, true,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.setDefaultBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), () -> "user0");

      ArgumentCaptor<VSBookmark.DefaultBookmark> captor =
         ArgumentCaptor.forClass(VSBookmark.DefaultBookmark.class);
      verify(rvs).setDefaultBookmark(captor.capture());
      assertEquals("Q1 Report", captor.getValue().getName());
      assertEquals(admin, captor.getValue().getOwner());
      // bookmarkWritable must never even be consulted for this call site.
      verify(rvs, never()).bookmarkWritable(any(), any());
   }

   @Test
   void setDefaultBookmark_nonOwnerReadOnlyFalse_succeedsAndTargetsOriginalOwner() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      wireMutate(sessions, rvs);
      stubSavedAsset(rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, false,
                            System.currentTimeMillis())));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);
      controller.setDefaultBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("Q1 Report"), () -> "user0");

      ArgumentCaptor<VSBookmark.DefaultBookmark> captor =
         ArgumentCaptor.forClass(VSBookmark.DefaultBookmark.class);
      verify(rvs).setDefaultBookmark(captor.capture());
      assertEquals("Q1 Report", captor.getValue().getName());
      assertEquals(admin, captor.getValue().getOwner());
   }

   // ---------------------------------------------------------------------------
   // bookmarkTools parity with the Viewer's bookmark UI: owner-only visibility edits and
   // deletes, Share Bookmark / Share to All enforcement, the dialog's name rules, and "(Home)"
   // reported the way the native bookmark panel reports it.
   // ---------------------------------------------------------------------------

   @Test
   void updateBookmark_nonOwnerChangingType_refused() throws Exception {
      VSBookmarkService vsBookmarkService = nonOwnerWritableAllshare();
      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(nonOwnerSessions(), vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "private", null),
            () -> "user0"));
      assertTrue(thrown.getMessage().contains("only its owner can change its type/readOnly"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   @Test
   void updateBookmark_nonOwnerChangingReadOnly_refused() throws Exception {
      VSBookmarkService vsBookmarkService = nonOwnerWritableAllshare();
      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(nonOwnerSessions(), vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, true),
            () -> "user0"));
      assertTrue(thrown.getMessage().contains("only its owner can change its type/readOnly"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   @Test
   void updateBookmark_nonOwnerRepeatingExistingValues_writesThemUnchanged() throws Exception {
      VSBookmarkService vsBookmarkService = nonOwnerWritableAllshare();
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), anyString(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);
      ViewsheetAssemblyAgentController controller =
         controllerForBookmarks(nonOwnerSessions(), vsBookmarkService);

      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", false),
         () -> "user0");

      verify(vsBookmarkService).addBookmarkToViewSheet(any(), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void createBookmark_sharedWithoutShareBookmarkPermission_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      wireMutate(sessions, mock(RuntimeViewsheet.class));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareBookmark"));

      for(String type : List.of("shared", "group")) {
         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.createBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", type, null),
               principal()));
         assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
      }

      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
   }

   @Test
   void createBookmark_withoutShareToAll_refusesSharedButAllowsGroup() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = okAddBookmarkService();
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareToAll"));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", null),
            principal()));
      assertTrue(thrown.getMessage().contains("Share to All permission"));

      controller.createBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "group", null),
         principal());
      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.GROUPSHARE), eq(true), eq(true), any(Principal.class));
   }

   @Test
   void createBookmark_sharedOnMyDashboardsViewsheet_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.getScope()).thenReturn(AssetRepository.USER_SCOPE);
      when(rvs.getEntry()).thenReturn(entry);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "group", null),
            principal()));
      assertTrue(thrown.getMessage().contains("My Dashboards"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
   }

   /** The dialog keeps an existing shared type when its Shared section is hidden, so an owner
    *  who lost Share Bookmark can still refresh (not re-share) their own shared bookmark. */
   @Test
   void updateBookmark_ownerKeepingExistingSharedTypeWithoutSharePermission_succeeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      when(rvs.checkBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);

      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE, admin, true,
                            System.currentTimeMillis())));
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), anyString(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareBookmark", "ShareToAll"));

      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", null),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(true), eq(true), any(Principal.class), any(Principal.class));
   }

   /** The readOnly checkbox sits in the dialog's Shared section, hidden without Share Bookmark. */
   @Test
   void updateBookmark_ownerChangingReadOnlyOfSharedBookmarkWithoutShareBookmark_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      VSBookmarkService vsBookmarkService = visibleAdminBookmark(VSBookmarkInfo.GROUPSHARE, true);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareBookmark"));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.updateBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, false),
            principal()));
      assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
      verify(vsBookmarkService, never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   /** "All Users" gates only the type choice, not the readOnly checkbox. */
   @Test
   void updateBookmark_ownerChangingReadOnlyOfAllshareBookmarkWithoutShareToAll_succeeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      VSBookmarkService vsBookmarkService = visibleAdminBookmark(VSBookmarkInfo.ALLSHARE, true);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), anyString(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class), any(Principal.class))).thenReturn(ok);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareToAll"));

      controller.updateBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, false),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.ALLSHARE), eq(false), eq(true), any(Principal.class), any(Principal.class));
   }

   @Test
   void renameBookmark_sameNameReadOnlyChangeOfSharedBookmarkWithoutShareBookmark_refused() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.GROUPSHARE, admin, true,
                            System.currentTimeMillis()));
      VSBookmarkService vsBookmarkService = visibleAdminBookmark(VSBookmarkInfo.GROUPSHARE, true);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(
         sessions, vsBookmarkService, permissionDenied("ShareBookmark"));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", "Q1 Report", null, false, null),
            principal()));
      assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
      verify(vsBookmarkService, never()).renameBookmarkInViewSheet(
         any(), anyString(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
   }

   private IllegalArgumentException renameRefused(String newName, String type, Boolean readOnly,
                                                  boolean denyShare) throws Exception
   {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.GROUPSHARE, admin, true,
                            System.currentTimeMillis()));
      VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.GROUPSHARE, true);
      ViewsheetAssemblyAgentController controller = denyShare
         ? controllerForBookmarks(sessions, svc, permissionDenied("ShareBookmark"))
         : controllerForBookmarks(sessions, svc);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", newName, type, readOnly, null),
            principal()));
      verify(svc, never()).renameBookmarkInViewSheet(
         any(), anyString(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      return thrown;
   }

   @Test
   void renameBookmark_sameNameWithTypeEqualToCurrent_refusedAsNoOp() throws Exception {
      assertTrue(renameRefused("Q1 Report", "group", null, false).getMessage()
                    .contains("nothing would change"));
   }

   @Test
   void renameBookmark_sameNameWithReadOnlyEqualToCurrent_refusedAsNoOp() throws Exception {
      assertTrue(renameRefused("Q1 Report", null, true, false).getMessage()
                    .contains("nothing would change"));
   }

   @Test
   void renameBookmark_sameNameWithTypeAndReadOnlyEqualToCurrent_refusedAsNoOp() throws Exception {
      assertTrue(renameRefused("Q1 Report", "group", true, false).getMessage()
                    .contains("nothing would change"));
   }

   /** The no-op check runs before the Share Bookmark permission check. */
   @Test
   void renameBookmark_identicalSharedPropsWithoutShareBookmark_reportsNoOpNotPermission()
      throws Exception
   {
      String msg = renameRefused("Q1 Report", "group", true, true).getMessage();
      assertTrue(msg.contains("nothing would change"));
      assertFalse(msg.contains("Share Bookmark permission"));
   }

   @Test
   void renameBookmark_sameNameWithDifferentReadOnly_proceeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, true,
                            System.currentTimeMillis()));
      VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.PRIVATE, true);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(svc.renameBookmarkInViewSheet(any(), anyString(), anyString(), anyInt(), anyBoolean(),
                                         anyBoolean(), any())).thenReturn(ok);

      controllerForBookmarks(sessions, svc).renameBookmark("tok",
         new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
            "Q1 Report", "Q1 Report", null, false, null), principal());

      verify(svc).renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report"), eq("Q1 Report"),
         eq(VSBookmarkInfo.PRIVATE), eq(false), eq(false), any(Principal.class));
   }

   @Test
   void renameBookmark_differentNameWithIdenticalProps_proceeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, true,
                            System.currentTimeMillis()));
      VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.PRIVATE, true);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(svc.renameBookmarkInViewSheet(any(), anyString(), anyString(), anyInt(), anyBoolean(),
                                         anyBoolean(), any())).thenReturn(ok);

      controllerForBookmarks(sessions, svc).renameBookmark("tok",
         new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
            "Q1 Report", "Q1 Report v2", "private", true, null), principal());

      verify(svc).renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report v2"), eq("Q1 Report"),
         eq(VSBookmarkInfo.PRIVATE), eq(true), eq(false), any(Principal.class));
   }

   @Test
   void renameBookmark_sameNameWithNoStoredInfo_proceeds() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
      VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.PRIVATE, true);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(svc.renameBookmarkInViewSheet(any(), anyString(), anyString(), anyInt(), anyBoolean(),
                                         anyBoolean(), any())).thenReturn(ok);

      controllerForBookmarks(sessions, svc).renameBookmark("tok",
         new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
            "Q1 Report", "Q1 Report", "private", true, null), principal());

      verify(svc).renameBookmarkInViewSheet(eq(rvs), eq("Q1 Report"), eq("Q1 Report"),
         anyInt(), anyBoolean(), eq(false), any(Principal.class));
   }

   /** A runtime where the caller ("admin") owns "Q1 Report" and it is in sync. */
   private static RuntimeViewsheet ownerOfSharedBookmark(ViewsheetSessionService sessions)
      throws Exception
   {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
      when(rvs.containsBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      when(rvs.checkBookmark(eq("Q1 Report"), eq(admin))).thenReturn(true);
      wireMutate(sessions, rvs);
      return rvs;
   }

   private static VSBookmarkService visibleAdminBookmark(int type, boolean readOnly) {
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", type, IdentityID.getIdentityIDFromKey("admin"),
                            readOnly, System.currentTimeMillis())));
      return vsBookmarkService;
   }

   @Test
   void createBookmark_refusesNamesTheBookmarkDialogRejects() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      wireMutate(sessions, mock(RuntimeViewsheet.class));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      for(String name : List.of("a,b", "x/y", "Q1 (final)")) {
         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.createBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest(name, "private", null),
               principal()), name);
         assertTrue(thrown.getMessage().contains("may only contain"), name);
      }

      verifyNoInteractions(vsBookmarkService);
   }

   @Test
   void createBookmark_trimsTheNameAndAcceptsDateTimeNames() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = okAddBookmarkService();
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.createBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("  Q1 Report  ", "private", null),
         principal());
      controller.createBookmark("tok",
         new ViewsheetAssemblyAgentController.SaveBookmarkRequest("2026-01-31 08:00:00", "private", null),
         principal());

      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("Q1 Report"),
         eq(VSBookmarkInfo.PRIVATE), eq(true), eq(true), any(Principal.class));
      verify(vsBookmarkService).addBookmarkToViewSheet(eq(rvs), eq("2026-01-31 08:00:00"),
         eq(VSBookmarkInfo.PRIVATE), eq(true), eq(true), any(Principal.class));
   }

   @Test
   void renameBookmark_refusesAnInvalidNewNameWithoutCallingTheService() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      wireMutate(sessions, mock(RuntimeViewsheet.class));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.renameBookmark("tok",
            new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
               "Q1 Report", "Q1,Q2", null, null, null),
            principal()));
      assertTrue(thrown.getMessage().contains("'newName' may only contain"));
      verifyNoInteractions(vsBookmarkService);
   }

   /** Lookup names are not held to the creation rules -- a bookmark saved under older, looser
    *  rules must stay deletable. */
   @Test
   void deleteBookmark_stillReachesALegacyNameTheCreationRulesWouldReject() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("a,b"), any(IdentityID.class))).thenReturn(true);
      wireMutate(sessions, rvs);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      controller.deleteBookmark("tok",
         new ViewsheetAssemblyAgentController.BookmarkNameRequest("a,b"), "", principal());

      verify(vsBookmarkService).deleteBookmark(eq("runtime-1"), any(), any(Principal.class),
         any(), eq(""));
   }

   @Test
   void listBookmarks_reportsHomeAsSharedAndCurrentOnAFreshOpen() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      when(rvs.getOpenedBookmark()).thenReturn(null);

      IdentityID admin = new IdentityID("admin", "host-org");
      VSBookmarkInfo home = new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.PRIVATE,
                                               admin, true, System.currentTimeMillis());
      VSBookmarkInfo mine = new VSBookmarkInfo("My View", VSBookmarkInfo.PRIVATE, admin,
                                               false, System.currentTimeMillis());
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(home, mine));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      assertEquals(List.of(
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            VSBookmark.HOME_BOOKMARK, "shared", "admin", true, false, true),
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "My View", "private", "admin", false, false, false)
      ), legacyFields(controller.listBookmarks("tok", principal())));
   }

   // ---------------------------------------------------------------------------
   // Bug #80466 -- bookmark details in list_bookmarks, Override / Re-add on update_bookmark
   // ---------------------------------------------------------------------------

   private static final long T_CREATED = 1_700_000_000_000L;   // 2023-11-14T22:13:20Z
   private static final long T_MODIFIED = 1_700_100_000_000L;
   private static final long T_ACCESSED = 1_700_200_000_000L;

   @Test
   void listBookmarks_reportsAliasLabelAndIsoTimes_whenSecurityEnabled() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      IdentityID alice = IdentityID.getIdentityIDFromKey("alice");
      VSBookmarkInfo home = new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.PRIVATE,
                                               caller, true, System.currentTimeMillis());
      VSBookmarkInfo mine = new VSBookmarkInfo("Team View", VSBookmarkInfo.PRIVATE, caller, false,
                                               T_MODIFIED, T_ACCESSED, T_CREATED);
      VSBookmarkInfo hers = new VSBookmarkInfo("Team View", VSBookmarkInfo.ALLSHARE, alice, false,
                                               T_MODIFIED, -1, T_CREATED);
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any()))
         .thenReturn(List.of(home, mine, hers));
      SecurityEngine securityEngine = permissionDenied();
      when(securityEngine.isSecurityEnabled()).thenReturn(true);
      ViewsheetAssemblyAgentController controller =
         spy(controllerForBookmarks(sessions, vsBookmarkService, securityEngine));
      doReturn("Alice Liddell").when(controller).userAlias(alice);
      doReturn("Administrator").when(controller).userAlias(caller);

      List<ViewsheetAssemblyAgentController.BookmarkInfo> result =
         controller.listBookmarks("tok", principal());

      ViewsheetAssemblyAgentController.BookmarkInfo homeInfo = result.get(0);
      ViewsheetAssemblyAgentController.BookmarkInfo own = result.get(1);
      ViewsheetAssemblyAgentController.BookmarkInfo other = result.get(2);

      assertEquals(VSBookmark.HOME_BOOKMARK, homeInfo.name());
      assertNull(homeInfo.createdTime());
      assertNull(homeInfo.lastModified());
      assertNull(homeInfo.lastAccessed());

      // the caller's own bookmark reads as its bare name even with security on
      assertEquals("Team View", own.label());
      assertEquals("Administrator", own.ownerAlias());
      assertEquals("2023-11-14T22:13:20Z", own.createdTime());
      assertEquals("2023-11-16T02:00:00Z", own.lastModified());
      assertEquals("2023-11-17T05:46:40Z", own.lastAccessed());

      // another user's bookmark reads "name(ownerAlias)", exactly the Viewer's label; the bare
      // owner (what goto_bookmark/update_bookmark 'owner' takes) is unchanged
      assertEquals("Team View(Alice Liddell)", other.label());
      assertEquals("Alice Liddell", other.ownerAlias());
      assertEquals("alice", other.owner());
      assertEquals("shared", other.type());
      assertEquals("2023-11-16T02:00:00Z", other.lastModified());
      assertNull(other.lastAccessed());
   }

   @Test
   void listBookmarks_labelIsNameAndNoAlias_whenSecurityDisabled() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      IdentityID alice = IdentityID.getIdentityIDFromKey("alice");
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Team View", VSBookmarkInfo.ALLSHARE, alice, false,
                            T_MODIFIED, T_ACCESSED, T_CREATED)));
      ViewsheetAssemblyAgentController controller = controllerForBookmarks(sessions, vsBookmarkService);

      ViewsheetAssemblyAgentController.BookmarkInfo info =
         controller.listBookmarks("tok", principal()).get(0);

      assertEquals("Team View", info.label());
      assertNull(info.ownerAlias());
      assertEquals("alice", info.owner());
      assertEquals("2023-11-14T22:13:20Z", info.createdTime());
   }

   @Test
   void bookmarkRecords_jsonShapes() throws Exception {
      com.fasterxml.jackson.databind.ObjectMapper mapper =
         new com.fasterxml.jackson.databind.ObjectMapper();

      ViewsheetAssemblyAgentController.SaveBookmarkRequest plain = mapper.readValue(
         "{\"name\":\"x\"}", ViewsheetAssemblyAgentController.SaveBookmarkRequest.class);
      assertEquals("x", plain.name());
      assertNull(plain.onConflict());
      assertNull(plain.owner());

      ViewsheetAssemblyAgentController.SaveBookmarkRequest full = mapper.readValue(
         "{\"name\":\"x\",\"type\":\"shared\",\"readOnly\":false," +
            "\"onConflict\":\"override\",\"owner\":\"alice\"}",
         ViewsheetAssemblyAgentController.SaveBookmarkRequest.class);
      assertEquals("override", full.onConflict());
      assertEquals("alice", full.owner());
      assertEquals("shared", full.type());

      com.fasterxml.jackson.databind.JsonNode json = mapper.readTree(mapper.writeValueAsString(
         new ViewsheetAssemblyAgentController.UpdateBookmarkResult("modified", "override", "alice")));
      assertEquals("modified", json.get("conflict").asText());
      assertEquals("override", json.get("resolution").asText());
      assertEquals("alice", json.get("owner").asText());

      com.fasterxml.jackson.databind.JsonNode info = mapper.readTree(mapper.writeValueAsString(
         new ViewsheetAssemblyAgentController.BookmarkInfo(
            "n", "shared", "alice", false, false, false, "Alice", "n(Alice)", "c", "m", "a")));
      for(String key : List.of("name", "type", "owner", "readOnly", "isDefault", "isCurrent",
                               "ownerAlias", "label", "createdTime", "lastModified",
                               "lastAccessed"))
      {
         assertTrue(info.has(key), key);
      }
   }

   /** Builds a controller + runtime for the update tests; the service answers OK to every write. */
   private record UpdateFixture(RuntimeViewsheet rvs, VSBookmarkService service,
                                ViewsheetAssemblyAgentController controller) {}

   private static UpdateFixture updateFixture(List<VSBookmarkInfo> visible,
                                              SecurityEngine securityEngine) throws Exception
   {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      wireMutate(sessions, rvs);
      VSBookmarkService service = mock(VSBookmarkService.class);
      when(service.getVisibleBookmarks(any(), any())).thenReturn(visible);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(service.addBookmarkToViewSheet(eq(rvs), anyString(), anyInt(), anyBoolean(), eq(true),
                                          any(Principal.class), any(Principal.class)))
         .thenReturn(ok);
      return new UpdateFixture(rvs, service,
                               controllerForBookmarks(sessions, service, securityEngine));
   }

   private static UpdateFixture updateFixture(List<VSBookmarkInfo> visible) throws Exception {
      return updateFixture(visible, permissionDenied());
   }

   private static ViewsheetAssemblyAgentController.SaveBookmarkRequest updateRequest(
      String name, String onConflict, String owner)
   {
      return new ViewsheetAssemblyAgentController.SaveBookmarkRequest(
         name, null, null, onConflict, owner);
   }

   private static VSBookmarkInfo bookmark(String name, int type, String owner, boolean readOnly) {
      return new VSBookmarkInfo(name, type, IdentityID.getIdentityIDFromKey(owner), readOnly,
                                T_MODIFIED, T_ACCESSED, T_CREATED);
   }

   private static void verifyNothingWritten(UpdateFixture f) throws Exception {
      verify(f.service(), never()).addBookmarkToViewSheet(
         any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any(), any());
   }

   private static String principalName(UpdateFixture f, int type, boolean readOnly, String name)
      throws Exception
   {
      org.mockito.ArgumentCaptor<Principal> owner = org.mockito.ArgumentCaptor.forClass(Principal.class);
      verify(f.service()).addBookmarkToViewSheet(eq(f.rvs()), eq(name), eq(type), eq(readOnly),
                                                 eq(true), owner.capture(), any(Principal.class));
      // the owner principal carries the identity key ("name~;~org"), as the existing path does
      return IdentityID.getIdentityIDFromKey(owner.getValue().getName()).getName();
   }

   @Test
   void updateBookmark_override_overwritesAModifiedBookmark_andReportsIt() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.ALLSHARE, "admin", false)));
      when(f.rvs().bookmarkUpdated("Q1 Report", caller)).thenReturn(true);
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);
      when(f.rvs().containsBookmark("Q1 Report", caller)).thenReturn(true);

      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         f.controller().updateBookmark("tok", updateRequest("Q1 Report", "override", null),
                                       principal());

      assertEquals("modified", result.conflict());
      assertEquals("override", result.resolution());
      assertEquals("admin", result.owner());
      assertEquals("admin", principalName(f, VSBookmarkInfo.ALLSHARE, false, "Q1 Report"));
   }

   @Test
   void updateBookmark_withoutOnConflict_modifiedRefusalNamesTheChoice() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
      when(f.rvs().bookmarkUpdated("Q1 Report", caller)).thenReturn(true);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark("tok", updateRequest("Q1 Report", null, null),
                                             principal()));

      assertTrue(thrown.getMessage().contains("was modified by someone else"));
      assertTrue(thrown.getMessage().contains("onConflict:'override'"));
      assertTrue(thrown.getMessage().contains("goto_bookmark"));
      verifyNothingWritten(f);
   }

   @Test
   void updateBookmark_onConflictWithNoConflict_savesAndReportsNone() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");

      for(String choice : List.of("override", "readd")) {
         UpdateFixture f = updateFixture(List.of(
            bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
         when(f.rvs().bookmarkUpdated("Q1 Report", caller)).thenReturn(false);
         when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);
         when(f.rvs().containsBookmark("Q1 Report", caller)).thenReturn(true);

         ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
            f.controller().updateBookmark("tok", updateRequest("Q1 Report", choice, null),
                                          principal());

         assertEquals("none", result.conflict(), choice);
         assertEquals("none", result.resolution(), choice);
         principalName(f, VSBookmarkInfo.PRIVATE, false, "Q1 Report");
      }
   }

   @Test
   void updateBookmark_withoutOnConflict_resultIsNoneNone() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);
      when(f.rvs().containsBookmark("Q1 Report", caller)).thenReturn(true);

      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         f.controller().updateBookmark("tok", updateRequest("Q1 Report", null, null), principal());

      assertEquals(new ViewsheetAssemblyAgentController.UpdateBookmarkResult(
         "none", "none", "admin"), result);
   }

   @Test
   void updateBookmark_override_onOtherOwnersSharedBookmark_stillNeedsWritable() throws Exception {
      IdentityID alice = IdentityID.getIdentityIDFromKey("alice");

      // writable shared bookmark of another owner: the override lands in HER bookmark
      UpdateFixture writable = updateFixture(List.of(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false)));
      when(writable.rvs().bookmarkUpdated("Team View", alice)).thenReturn(true);
      when(writable.rvs().checkBookmark("Team View", alice)).thenReturn(true);
      when(writable.rvs().bookmarkWritable("Team View", alice)).thenReturn(true);

      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         writable.controller().updateBookmark(
            "tok", updateRequest("Team View", "override", null), principal());

      assertEquals("modified", result.conflict());
      assertEquals("alice", result.owner());
      assertEquals("alice", principalName(writable, VSBookmarkInfo.ALLSHARE, false, "Team View"));

      // the owner flipped it to read-only meanwhile: override does NOT bypass bookmarkWritable
      UpdateFixture readOnly = updateFixture(List.of(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", true)));
      when(readOnly.rvs().bookmarkUpdated("Team View", alice)).thenReturn(true);
      when(readOnly.rvs().checkBookmark("Team View", alice)).thenReturn(true);
      when(readOnly.rvs().bookmarkWritable("Team View", alice)).thenReturn(false);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> readOnly.controller().updateBookmark(
            "tok", updateRequest("Team View", "override", null), principal()));
      assertTrue(thrown.getMessage().contains("shared read-only"));
      verifyNothingWritten(readOnly);
   }

   @Test
   void updateBookmark_readd_recreatesOwnDeletedBookmark_withBaselineTypeAndReadOnly()
      throws Exception
   {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      // deleted: gone from the visible list, the session baseline still knows it
      UpdateFixture f = updateFixture(List.of());
      when(f.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
         bookmark("Q1 Report", VSBookmarkInfo.ALLSHARE, "admin", false));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(false);

      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         f.controller().updateBookmark("tok", updateRequest("Q1 Report", "readd", null),
                                       principal());

      assertEquals(new ViewsheetAssemblyAgentController.UpdateBookmarkResult(
         "deleted", "readd", "admin"), result);
      // shared + writable survives: never the private/read-only defaults
      assertEquals("admin", principalName(f, VSBookmarkInfo.ALLSHARE, false, "Q1 Report"));
      // RC2: updateVSBookmark would drop every other-owner baseline in the session
      verify(f.rvs(), never()).updateVSBookmark();
      verify(f.rvs(), never()).updateVSBookmark(anyBoolean());
      verify(f.rvs(), never()).containsBookmark(anyString(), any(IdentityID.class));
      verify(f.rvs(), never()).bookmarkWritable(anyString(), any(IdentityID.class));
   }

   @Test
   void updateBookmark_readd_keepsAPrivateReadOnlyBaselinePrivateReadOnly() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of());
      when(f.rvs().getBookmarkInfo("Mine", caller)).thenReturn(
         bookmark("Mine", VSBookmarkInfo.PRIVATE, "admin", true));
      when(f.rvs().checkBookmark("Mine", caller)).thenReturn(false);

      f.controller().updateBookmark("tok", updateRequest("Mine", "readd", null), principal());

      principalName(f, VSBookmarkInfo.PRIVATE, true, "Mine");
   }

   @Test
   void updateBookmark_readd_acceptsTheCallersOwnNameAsOwner() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of());
      when(f.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
         bookmark("Q1 Report", VSBookmarkInfo.GROUPSHARE, "admin", false));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(false);

      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         f.controller().updateBookmark("tok", updateRequest("Q1 Report", "readd", "admin"),
                                       principal());

      assertEquals("readd", result.resolution());
      principalName(f, VSBookmarkInfo.GROUPSHARE, false, "Q1 Report");
   }

   @Test
   void updateBookmark_readd_ofSharedNeedsShareBookmarkPermission() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(), permissionDenied("ShareBookmark"));
      when(f.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
         bookmark("Q1 Report", VSBookmarkInfo.ALLSHARE, "admin", false));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(false);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark("tok", updateRequest("Q1 Report", "readd", null),
                                             principal()));
      assertTrue(thrown.getMessage().contains("Share Bookmark"));
      verifyNothingWritten(f);

      // the escape the message names: re-add it private
      f.controller().updateBookmark("tok", new ViewsheetAssemblyAgentController.SaveBookmarkRequest(
         "Q1 Report", "private", true, "readd", null), principal());
      principalName(f, VSBookmarkInfo.PRIVATE, true, "Q1 Report");
   }

   @Test
   void updateBookmark_mismatchedChoicesAreRefused() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");

      // override on a deleted bookmark: names readd, nothing written
      UpdateFixture deleted = updateFixture(List.of());
      when(deleted.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false));
      when(deleted.rvs().checkBookmark("Q1 Report", caller)).thenReturn(false);

      IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
         () -> deleted.controller().updateBookmark(
            "tok", updateRequest("Q1 Report", "override", null), principal()));
      assertTrue(e1.getMessage().contains("was deleted by someone else"));
      assertTrue(e1.getMessage().contains("onConflict:'readd'"));
      verifyNothingWritten(deleted);

      // readd on a modified (not deleted) bookmark: names override, nothing written
      UpdateFixture modified = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
      when(modified.rvs().bookmarkUpdated("Q1 Report", caller)).thenReturn(true);
      when(modified.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);

      IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
         () -> modified.controller().updateBookmark(
            "tok", updateRequest("Q1 Report", "readd", null), principal()));
      assertTrue(e2.getMessage().contains("was modified by someone else"));
      assertTrue(e2.getMessage().contains("onConflict:'override'"));
      verifyNothingWritten(modified);
   }

   @Test
   void updateBookmark_withoutOnConflict_deletedRefusalOffersReadd() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(false);
      when(f.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark("tok", updateRequest("Q1 Report", null, null),
                                             principal()));
      assertTrue(thrown.getMessage().contains("was deleted by someone else"));
      assertTrue(thrown.getMessage().contains("onConflict:'readd'"));
   }

   @Test
   void updateBookmark_readd_ofAnotherOwnersDeletedBookmark_isRefusedWithNamedMessage()
      throws Exception
   {
      IdentityID alice = IdentityID.getIdentityIDFromKey("alice");

      // route (i): the opened bookmark (goto) is alice's and is gone from the store
      UpdateFixture opened = updateFixture(List.of());
      when(opened.rvs().getOpenedBookmark()).thenReturn(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false));
      when(opened.rvs().checkBookmark("Team View", alice)).thenReturn(false);

      IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
         () -> opened.controller().updateBookmark(
            "tok", updateRequest("Team View", "readd", null), principal()));
      assertTrue(e1.getMessage().contains("was deleted by someone else"));
      assertTrue(e1.getMessage().contains("alice"));
      assertTrue(e1.getMessage().contains("create_bookmark"));
      verifyNothingWritten(opened);
      verify(opened.rvs(), never()).updateVSBookmark();

      // route (ii): an explicit owner that is no longer visible but whose baseline is held
      UpdateFixture explicit = updateFixture(List.of());
      when(explicit.rvs().getBookmarkInfo("Team View", alice)).thenReturn(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false));
      when(explicit.rvs().checkBookmark("Team View", alice)).thenReturn(false);

      IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
         () -> explicit.controller().updateBookmark(
            "tok", updateRequest("Team View", "readd", "alice"), principal()));
      assertTrue(e2.getMessage().contains("alice"));
      verifyNothingWritten(explicit);
   }

   @Test
   void updateBookmark_readd_ofAnUnknownNameStaysAGenericNotFound() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of());
      when(f.rvs().checkBookmark("Typo", caller)).thenReturn(false);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark("tok", updateRequest("Typo", "readd", null),
                                             principal()));
      assertTrue(thrown.getMessage().contains("no bookmark named"));
      verifyNothingWritten(f);
   }

   @Test
   void updateBookmark_onConflict_isNormalizedAndValidated() throws Exception {
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)));
      when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);
      when(f.rvs().containsBookmark("Q1 Report", caller)).thenReturn(true);

      for(String spelled : List.of("Override", " OVERRIDE ", "re-add", "Re_Add")) {
         f.controller().updateBookmark("tok", updateRequest("Q1 Report", spelled, null),
                                       principal());
      }

      for(String bad : List.of("refresh", "cancel", "overwrite!", "yes")) {
         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> f.controller().updateBookmark("tok", updateRequest("Q1 Report", bad, null),
                                                principal()), bad);
         assertTrue(thrown.getMessage().contains("'onConflict' must be 'override' or 'readd'"),
                    thrown.getMessage());
      }
   }

   @Test
   void updateBookmark_owner_disambiguatesTwoOtherOwnersSameName() throws Exception {
      IdentityID bob = IdentityID.getIdentityIDFromKey("bob");
      List<VSBookmarkInfo> visible = List.of(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false),
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "bob", false));

      // no owner: fail loud, naming the candidates, instead of taking whichever the store lists first
      UpdateFixture ambiguous = updateFixture(visible);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> ambiguous.controller().updateBookmark(
            "tok", updateRequest("Team View", null, null), principal()));
      assertTrue(thrown.getMessage().contains("more than one visible bookmark"));
      assertTrue(thrown.getMessage().contains("alice, bob"));
      assertTrue(thrown.getMessage().contains("'owner'"));
      verifyNothingWritten(ambiguous);

      // bob named: the checks and the write both target bob
      UpdateFixture chosen = updateFixture(visible);
      when(chosen.rvs().checkBookmark("Team View", bob)).thenReturn(true);
      when(chosen.rvs().bookmarkWritable("Team View", bob)).thenReturn(true);
      ViewsheetAssemblyAgentController.UpdateBookmarkResult result =
         chosen.controller().updateBookmark(
            "tok", updateRequest("Team View", null, "bob"), principal());
      assertEquals("bob", result.owner());
      assertEquals("bob", principalName(chosen, VSBookmarkInfo.ALLSHARE, false, "Team View"));
      verify(chosen.rvs()).bookmarkUpdated("Team View", bob);
      verify(chosen.rvs(), never()).bookmarkUpdated("Team View",
         IdentityID.getIdentityIDFromKey("alice"));
   }

   @Test
   void updateBookmark_owner_validation() throws Exception {
      UpdateFixture f = updateFixture(List.of(
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false)));

      IllegalArgumentException label = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark(
            "tok", updateRequest("Team View", null, "Team View(Alice Liddell)"), principal()));
      assertTrue(label.getMessage().contains("looks like a label"));
      assertTrue(label.getMessage().contains("list_bookmarks"));

      IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
         () -> f.controller().updateBookmark(
            "tok", updateRequest("Team View", null, "carol"), principal()));
      assertTrue(unknown.getMessage().contains("owned by 'carol'"));
      assertTrue(unknown.getMessage().contains("alice"));
      verifyNothingWritten(f);
   }

   @Test
   void updateBookmark_explicitOtherOwner_winsOverTheCallersOwnSameNamed() throws Exception {
      IdentityID alice = IdentityID.getIdentityIDFromKey("alice");
      IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
      UpdateFixture f = updateFixture(List.of(
         bookmark("Team View", VSBookmarkInfo.PRIVATE, "admin", false),
         bookmark("Team View", VSBookmarkInfo.ALLSHARE, "alice", false)));
      when(f.rvs().checkBookmark("Team View", alice)).thenReturn(true);
      when(f.rvs().containsBookmark("Team View", caller)).thenReturn(true);
      when(f.rvs().bookmarkWritable("Team View", alice)).thenReturn(true);

      f.controller().updateBookmark("tok", updateRequest("Team View", null, "alice"), principal());

      assertEquals("alice", principalName(f, VSBookmarkInfo.ALLSHARE, false, "Team View"));
   }

   /** Only the six pre-#80466 fields: the detail fields (label/alias/times) have their own tests. */
   private static List<ViewsheetAssemblyAgentController.BookmarkInfo> legacyFields(
      List<ViewsheetAssemblyAgentController.BookmarkInfo> infos)
   {
      return infos.stream()
         .map(i -> new ViewsheetAssemblyAgentController.BookmarkInfo(
            i.name(), i.type(), i.owner(), i.readOnly(), i.isDefault(), i.isCurrent()))
         .collect(java.util.stream.Collectors.toList());
   }

   /** Sessions wired to a runtime where "Q1 Report" is admin's ALLSHARE readOnly:false
    *  bookmark, which the caller ("user0") may override but does not own. */
   private static ViewsheetSessionService nonOwnerSessions() throws Exception {
      ViewsheetSessionService sessions = realMutatingSessions();
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.containsBookmark(eq("Q1 Report"), any(IdentityID.class))).thenReturn(false);
      when(rvs.bookmarkWritable(eq("Q1 Report"), eq(IdentityID.getIdentityIDFromKey("admin"))))
         .thenReturn(true);
      wireMutate(sessions, rvs);
      return sessions;
   }

   private static VSBookmarkService nonOwnerWritableAllshare() {
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(List.of(
         new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.ALLSHARE,
                            IdentityID.getIdentityIDFromKey("admin"), false,
                            System.currentTimeMillis())));
      return vsBookmarkService;
   }

   private static VSBookmarkService okAddBookmarkService() throws Exception {
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      MessageCommand ok = new MessageCommand();
      ok.setType(MessageCommand.Type.OK);
      when(vsBookmarkService.addBookmarkToViewSheet(any(), anyString(), anyInt(), anyBoolean(),
         anyBoolean(), any(Principal.class))).thenReturn(ok);
      return vsBookmarkService;
   }

   /**
    * Bug #79486: Share Bookmark / Share to All are evaluated against the real user's grants even
    * though every plugin request carries a wiz-tagged principal. The engine here routes through a
    * real {@link WizDelegatingCheckPermissionStrategy}, so a check that still passed the wiz-tagged
    * principal would be approved unconditionally and these tests would fail.
    */
   @Nested
   class WizPrincipalSharePermission {
      private org.mockito.MockedStatic<XSessionService> sessionService;

      @BeforeEach
      void mockSessionService() {
         sessionService = mockStatic(XSessionService.class);
         sessionService.when(XSessionService::getService).thenReturn(new XSessionService());
      }

      @AfterEach
      void closeSessionService() {
         sessionService.close();
      }

      @Test
      void principalTheDelegateRefuses_isRefusedLikeTheViewer() throws Exception {
         // no fallback: a principal the real strategy refuses (no identity) is refused here too,
         // the same answer the Viewer gets for the same check
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = mock(VSBookmarkService.class);
         // Bookmark is approved so the refusal below can only come from the Share check
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(denyEverythingExcept("Bookmark"), false));

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.createBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", null),
               wizUser(false)));
         assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
         verify(svc, never()).addBookmarkToViewSheet(
            any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void noConfiguredDenyWithRoles_allowsSharing() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = okAddBookmarkService();
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(deny(), true));

         controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "group", null),
            wizUser(true));

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.GROUPSHARE),
            anyBoolean(), anyBoolean(), any());
      }

      @Test
      void shareBookmarkDenied_refusesCreateSharedAndGroup() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = mock(VSBookmarkService.class);
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(deny("ShareBookmark"), true));

         for(String type : List.of("shared", "group")) {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
               () -> controller.createBookmark("tok",
                  new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", type, null),
                  wizUser(true)));
            assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
         }

         verify(svc, never()).addBookmarkToViewSheet(
            any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void shareBookmarkDenied_refusesReadOnlyChangeOfSharedBookmark() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         ownerOfSharedBookmark(sessions);
         VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.GROUPSHARE, true);
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(deny("ShareBookmark"), true));

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.updateBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", null, false),
               wizUser(true)));
         assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
      }

      @Test
      void shareBookmarkDenied_refusesRenamingPrivateToShared() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         RuntimeViewsheet rvs = ownerOfSharedBookmark(sessions);
         IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
         when(rvs.getBookmarkInfo(eq("Q1 Report"), eq(admin))).thenReturn(
            new VSBookmarkInfo("Q1 Report", VSBookmarkInfo.PRIVATE, admin, false,
                               System.currentTimeMillis()));
         VSBookmarkService svc = visibleAdminBookmark(VSBookmarkInfo.PRIVATE, false);
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(deny("ShareBookmark"), true));

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.renameBookmark("tok",
               new ViewsheetAssemblyAgentController.RenameBookmarkRequest(
                  "Q1 Report", "Q1 Report", "shared", null, null),
               wizUser(true)));
         assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
         verify(svc, never()).renameBookmarkInViewSheet(
            any(), anyString(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void shareToAllDenied_refusesSharedButAllowsGroup() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = okAddBookmarkService();
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, engine(deny("ShareToAll"), true));

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.createBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", null),
               wizUser(true)));
         assertTrue(thrown.getMessage().contains("Share to All permission"));

         controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "group", null),
            wizUser(true));
         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.GROUPSHARE),
            anyBoolean(), anyBoolean(), any());
      }

      @Test
      void otherPermissionsKeepTheWizBypass() throws Exception {
         CheckPermissionStrategy delegate = deny("ShareBookmark");
         WizDelegatingCheckPermissionStrategy strategy =
            new WizDelegatingCheckPermissionStrategy(delegate);

         // OpenBookmark is not carved out; Bookmark is, at the controller's call site (#81326)
         assertTrue(strategy.checkPermission(wizUser(true), ResourceType.VIEWSHEET_ACTION,
                                             "OpenBookmark", ResourceAction.READ));
         verifyNoInteractions(delegate);
      }

      private SRPrincipal wizUser(boolean withRoles) {
         IdentityID id = IdentityID.getIdentityIDFromKey("admin");
         IdentityID[] roles = withRoles ? new IdentityID[] {new IdentityID("Everyone", id.orgID)}
            : new IdentityID[0];
         SRPrincipal principal = new SRPrincipal(id, roles, new String[0], id.orgID, 1L);
         principal.setProperty("wiz", "true");
         return principal;
      }

      /** Answers like the real strategy for a user holding no grant but the named denies. */
      private CheckPermissionStrategy deny(String... resources) throws Exception {
         CheckPermissionStrategy delegate = mock(CheckPermissionStrategy.class);
         when(delegate.checkPermission(any(), any(), nullable(String.class), any()))
            .thenAnswer(inv -> !List.of(resources).contains(inv.<String>getArgument(2)));
         return delegate;
      }

      /** Refuses every permission except the named VIEWSHEET_ACTION resources. */
      private CheckPermissionStrategy denyEverythingExcept(String... resources) throws Exception {
         CheckPermissionStrategy delegate = mock(CheckPermissionStrategy.class);
         when(delegate.checkPermission(any(), any(), nullable(String.class), any()))
            .thenAnswer(inv -> List.of(resources).contains(inv.<String>getArgument(2)));
         return delegate;
      }

      /** Mimics DefaultCheckPermissionStrategy's identity == null early return. */
      private CheckPermissionStrategy denyEverything() throws Exception {
         CheckPermissionStrategy delegate = mock(CheckPermissionStrategy.class);
         when(delegate.checkPermission(any(), any(), nullable(String.class), any()))
            .thenReturn(false);
         return delegate;
      }

      private SecurityEngine engine(CheckPermissionStrategy delegate, boolean providerKnowsUser)
         throws Exception
      {
         WizDelegatingCheckPermissionStrategy strategy =
            new WizDelegatingCheckPermissionStrategy(delegate);
         SecurityEngine engine = mock(SecurityEngine.class);
         when(engine.checkPermission(any(), any(), nullable(String.class), any()))
            .thenAnswer(inv -> strategy.checkPermission(inv.getArgument(0), inv.getArgument(1),
                                                        inv.getArgument(2), inv.getArgument(3)));
         SecurityProvider provider = mock(SecurityProvider.class);
         when(provider.getUser(any())).thenReturn(providerKnowsUser ? mock(User.class) : null);
         when(engine.getSecurityProvider()).thenReturn(provider);
         return engine;
      }
   }

   /**
    * Bug #79486: the same share check evaluated by a real {@link DefaultCheckPermissionStrategy}
    * (over a provider that knows the users) behind the real wiz-delegating wrapper, instead of a
    * delegate that returns whatever the test dictates.
    */
   @Nested
   class WizPrincipalSharePermissionRealStrategy {
      private static final String ORG = "org0";
      private org.mockito.MockedStatic<XSessionService> sessionService;
      private org.mockito.MockedStatic<inetsoft.sree.internal.SUtil> sutil;
      private org.mockito.MockedStatic<inetsoft.sree.security.OrganizationManager> orgManager;
      private org.mockito.MockedStatic<inetsoft.web.admin.security.action.ActionPermissionService>
         actions;
      private org.mockito.MockedStatic<inetsoft.sree.SreeEnv> sreeEnv;
      private SecurityProvider provider;
      private SecurityEngine engine;

      @BeforeEach
      void setUp() throws Exception {
         sessionService = mockStatic(XSessionService.class);
         sessionService.when(XSessionService::getService).thenReturn(new XSessionService());
         sutil = mockStatic(inetsoft.sree.internal.SUtil.class, CALLS_REAL_METHODS);
         sutil.when(inetsoft.sree.internal.SUtil::isMultiTenant).thenReturn(false);
         sutil.when(() -> inetsoft.sree.internal.SUtil.isInternalUser(any())).thenReturn(false);
         sreeEnv = mockStatic(inetsoft.sree.SreeEnv.class);
         // reads SreeEnv, which needs a Spring context; irrelevant outside multi-tenant mode
         actions = mockStatic(inetsoft.web.admin.security.action.ActionPermissionService.class);
         actions.when(() -> inetsoft.web.admin.security.action.ActionPermissionService
            .isOrgAdminAction(any(), any())).thenReturn(true);
         orgManager = mockStatic(inetsoft.sree.security.OrganizationManager.class,
                                 CALLS_REAL_METHODS);
         inetsoft.sree.security.OrganizationManager om =
            mock(inetsoft.sree.security.OrganizationManager.class);
         orgManager.when(inetsoft.sree.security.OrganizationManager::getInstance).thenReturn(om);
         orgManager.when(inetsoft.sree.security.OrganizationManager::getCurrentOrgName)
            .thenReturn(ORG);
         when(om.getCurrentOrgID()).thenReturn(ORG);
         when(om.getCurrentOrgID(any())).thenReturn(ORG);
         when(om.isSiteAdmin(any(Principal.class))).thenReturn(false);

         provider = mock(SecurityProvider.class);
         lenient().when(provider.getUser(any())).thenReturn(null);
         lenient().when(provider.getRoles(any())).thenReturn(new IdentityID[0]);
         lenient().when(provider.getUserGroups(any())).thenReturn(new String[0]);
         lenient().when(provider.isSystemAdministratorRole(any())).thenReturn(false);
         lenient().when(provider.isOrgAdministratorRole(any())).thenReturn(false);
         lenient().when(provider.getAllRoles(any(IdentityID[].class)))
            .thenAnswer(inv -> inv.getArgument(0));
         lenient().when(provider.getAllGroups(any(IdentityID[].class)))
            .thenAnswer(inv -> inv.getArgument(0));
         lenient().when(provider.getOrgNameFromID(anyString())).thenReturn(ORG);
         inetsoft.sree.security.Organization org =
            mock(inetsoft.sree.security.Organization.class);
         lenient().when(org.getOrganizationID()).thenReturn(ORG);
         lenient().when(provider.getOrganization(anyString())).thenReturn(org);

         WizDelegatingCheckPermissionStrategy strategy = new WizDelegatingCheckPermissionStrategy(
            new inetsoft.sree.security.DefaultCheckPermissionStrategy(provider));
         engine = mock(SecurityEngine.class);
         when(engine.checkPermission(any(), any(), nullable(String.class), any()))
            .thenAnswer(inv -> strategy.checkPermission(inv.getArgument(0), inv.getArgument(1),
                                                        inv.getArgument(2), inv.getArgument(3)));
      }

      @AfterEach
      void tearDown() {
         orgManager.close();
         actions.close();
         sreeEnv.close();
         sutil.close();
         sessionService.close();
      }

      /** A provider-known user holding the given roles. */
      private void knownUser(String name, String... roleNames) {
         IdentityID id = new IdentityID(name, ORG);
         IdentityID[] roles = java.util.Arrays.stream(roleNames)
            .map(r -> new IdentityID(r, ORG)).toArray(IdentityID[]::new);
         User user = mock(User.class);
         lenient().when(user.getIdentityID()).thenReturn(id);
         lenient().when(user.getName()).thenReturn(name);
         lenient().when(user.getOrganizationID()).thenReturn(ORG);
         lenient().when(user.getGroups()).thenReturn(new String[0]);
         lenient().when(user.getRoles()).thenReturn(roles);
         lenient().when(provider.getUser(eq(id))).thenReturn(user);
         lenient().when(provider.getRoles(eq(id))).thenReturn(roles);
      }

      /** READ on the resource is granted only to {@code role}; everyone else is denied. */
      private void restrictTo(String resource, String role) {
         Permission perm = new Permission();
         perm.setRoleGrantsForOrg(ResourceAction.READ, java.util.Set.of(role), ORG);
         perm.setOrgEditedGrantAll(java.util.Map.of(ORG, true));
         lenient().when(provider.getPermission(eq(ResourceType.VIEWSHEET_ACTION), eq(resource)))
            .thenReturn(perm);
         lenient().when(provider.getPermission(eq(ResourceType.VIEWSHEET_ACTION), eq(resource),
                                               nullable(String.class))).thenReturn(perm);
      }

      private SRPrincipal wizToken(String name, IdentityID... roles) {
         IdentityID id = new IdentityID(name, ORG);
         SRPrincipal principal = new SRPrincipal(id, roles, new String[0], ORG, 1L);
         principal.setProperty("wiz", "true");
         return principal;
      }

      /** Creates a shared bookmark; returns the service so the caller can verify the outcome. */
      private VSBookmarkService createShared(SRPrincipal user, boolean expectAllowed)
         throws Exception
      {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = okAddBookmarkService();
         ViewsheetAssemblyAgentController controller =
            controllerForBookmarks(sessions, svc, engine);
         ViewsheetAssemblyAgentController.SaveBookmarkRequest request =
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "shared", null);

         if(expectAllowed) {
            controller.createBookmark("tok", request, user);
         }
         else {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
               () -> controller.createBookmark("tok", request, user));
            assertTrue(thrown.getMessage().contains("Share to All permission"));
         }

         assertEquals("true", user.getProperty("wiz"), "caller principal lost its wiz tag");
         return svc;
      }

      @Test
      void configuredDeny_refusesProviderKnownUserWithEmptyClaims() throws Exception {
         knownUser("alice", "Viewer");
         restrictTo("ShareToAll", "Sharer");

         VSBookmarkService svc = createShared(wizToken("alice"), false);

         verify(svc, never()).addBookmarkToViewSheet(
            any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void configuredDeny_refusesUserWithClaimsOfAnotherRole() throws Exception {
         knownUser("alice", "Viewer");
         restrictTo("ShareToAll", "Sharer");

         createShared(wizToken("alice", new IdentityID("Viewer", ORG)), false);
      }

      @Test
      void configuredGrant_allowsHolderOfTheGrantedRole() throws Exception {
         knownUser("bob", "Sharer");
         restrictTo("ShareToAll", "Sharer");

         VSBookmarkService svc = createShared(wizToken("bob"), true);

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.ALLSHARE),
            anyBoolean(), anyBoolean(), any());
      }

      @Test
      void noConfiguredDeny_allowsProviderKnownUser() throws Exception {
         knownUser("alice", "Viewer");

         VSBookmarkService svc = createShared(wizToken("alice"), true);

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.ALLSHARE),
            anyBoolean(), anyBoolean(), any());
      }

      /** Creates a private bookmark; returns the service so the caller can verify the outcome. */
      private VSBookmarkService createPrivate(SRPrincipal user, boolean expectAllowed)
         throws Exception
      {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = okAddBookmarkService();
         ViewsheetAssemblyAgentController controller =
            controllerForBookmarks(sessions, svc, engine);
         ViewsheetAssemblyAgentController.SaveBookmarkRequest request =
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "private", null);

         if(expectAllowed) {
            controller.createBookmark("tok", request, user);
         }
         else {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
               () -> controller.createBookmark("tok", request, user));
            assertTrue(thrown.getMessage().contains("Open and Create Bookmark permission"));
         }

         return svc;
      }

      /** Redmine #81326. */
      @Test
      void bookmarkConfiguredDeny_refusesUserWithoutTheGrantedRole() throws Exception {
         knownUser("alice", "Viewer");
         restrictTo("Bookmark", "Creator");

         VSBookmarkService svc = createPrivate(wizToken("alice"), false);

         verify(svc, never()).addBookmarkToViewSheet(
            any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void bookmarkConfiguredGrant_allowsHolderOfTheGrantedRole() throws Exception {
         knownUser("bob", "Creator");
         restrictTo("Bookmark", "Creator");

         VSBookmarkService svc = createPrivate(wizToken("bob"), true);

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.PRIVATE),
            anyBoolean(), anyBoolean(), any());
      }

      @Test
      void bookmarkWithNoConfiguredGrant_allowsProviderKnownUser() throws Exception {
         knownUser("alice", "Viewer");

         VSBookmarkService svc = createPrivate(wizToken("alice"), true);

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.PRIVATE),
            anyBoolean(), anyBoolean(), any());
      }

      @Test
      void administratorIsAllowedDespiteTheRestriction() throws Exception {
         knownUser("root", "Administrator");
         restrictTo("ShareToAll", "Sharer");
         when(provider.isSystemAdministratorRole(eq(new IdentityID("Administrator", ORG))))
            .thenReturn(true);

         VSBookmarkService svc = createShared(wizToken("root"), true);

         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.ALLSHARE),
            anyBoolean(), anyBoolean(), any());
      }
   }

   /**
    * Redmine #81326: Open and Create Bookmark is enforced for create and overwrite, before any
    * write, and only there.
    */
   @Nested
   class BookmarkCreatePermission {
      @Test
      void createBookmark_withoutBookmarkPermission_refusedNamingIt() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = mock(VSBookmarkService.class);
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, permissionDenied("Bookmark"));

         for(String type : List.of("private", "shared", "group")) {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
               () -> controller.createBookmark("tok",
                  new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", type, null),
                  principal()));
            assertTrue(thrown.getMessage().contains("create_bookmark"));
            assertTrue(thrown.getMessage().contains("Open and Create Bookmark permission"));
         }

         verify(svc, never()).addBookmarkToViewSheet(
            any(), anyString(), anyInt(), anyBoolean(), anyBoolean(), any());
      }

      @Test
      void createBookmark_withBookmarkButWithoutShareBookmark_refusesOnlyTheShare()
         throws Exception
      {
         ViewsheetSessionService sessions = realMutatingSessions();
         wireMutate(sessions, mock(RuntimeViewsheet.class));
         VSBookmarkService svc = okAddBookmarkService();
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, permissionDenied("ShareBookmark"));

         controller.createBookmark("tok",
            new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q1 Report", "private", null),
            principal());
         verify(svc).addBookmarkToViewSheet(any(), eq("Q1 Report"), eq(VSBookmarkInfo.PRIVATE),
            anyBoolean(), anyBoolean(), any());

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> controller.createBookmark("tok",
               new ViewsheetAssemblyAgentController.SaveBookmarkRequest("Q2 Report", "shared", null),
               principal()));
         assertTrue(thrown.getMessage().contains("Share Bookmark permission"));
      }

      @Test
      void updateBookmark_withoutBookmarkPermission_refusedForOverrideReaddAndHome()
         throws Exception
      {
         IdentityID caller = IdentityID.getIdentityIDFromKey("admin");
         UpdateFixture f = updateFixture(List.of(
            bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false)),
            permissionDenied("Bookmark"));
         when(f.rvs().bookmarkUpdated("Q1 Report", caller)).thenReturn(true);
         when(f.rvs().checkBookmark("Q1 Report", caller)).thenReturn(true);
         when(f.rvs().containsBookmark("Q1 Report", caller)).thenReturn(true);
         when(f.rvs().getBookmarkInfo("Q1 Report", caller)).thenReturn(
            bookmark("Q1 Report", VSBookmarkInfo.PRIVATE, "admin", false));

         for(String onConflict : java.util.Arrays.asList("override", "readd", null)) {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
               () -> f.controller().updateBookmark("tok",
                  updateRequest("Q1 Report", onConflict, null), principal()));
            assertTrue(thrown.getMessage().contains("update_bookmark"));
            assertTrue(thrown.getMessage().contains("Open and Create Bookmark permission"));
         }

         // "(Home)" also writes the dashboard asset; nothing may be written for it either
         IllegalArgumentException home = assertThrows(IllegalArgumentException.class,
            () -> f.controller().updateBookmark("tok",
               updateRequest(VSBookmark.HOME_BOOKMARK, "override", null), principal()));
         assertTrue(home.getMessage().contains("Open and Create Bookmark permission"));

         verifyNothingWritten(f);
         verify(f.service(), never()).checkAddBookmark(any(), anyString(), anyBoolean(), any(), any());
         verify(f.service(), never()).saveHomeBookmarkAsset(any(), any(), any(), any(), any());
      }

      @Test
      void deleteAndSetDefault_stayUncheckedWithoutBookmarkPermission() throws Exception {
         ViewsheetSessionService sessions = realMutatingSessions();
         RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
         when(rvs.containsBookmark(eq(VSBookmark.HOME_BOOKMARK), any(IdentityID.class)))
            .thenReturn(false);
         IdentityID admin = IdentityID.getIdentityIDFromKey("admin");
         when(rvs.bookmarkWritable(eq(VSBookmark.HOME_BOOKMARK), eq(admin))).thenReturn(true);
         wireMutate(sessions, rvs);
         stubSavedAsset(rvs);
         VSBookmarkService svc = mock(VSBookmarkService.class);
         when(svc.getVisibleBookmarks(any(), any())).thenReturn(List.of(
            new VSBookmarkInfo(VSBookmark.HOME_BOOKMARK, VSBookmarkInfo.ALLSHARE, admin, false,
                               System.currentTimeMillis())));
         ViewsheetAssemblyAgentController controller = controllerForBookmarks(
            sessions, svc, permissionDenied("Bookmark"));

         controller.setDefaultBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest(VSBookmark.HOME_BOOKMARK),
            principal());
         verify(rvs).setDefaultBookmark(any());

         controller.deleteBookmark("tok",
            new ViewsheetAssemblyAgentController.BookmarkNameRequest(VSBookmark.HOME_BOOKMARK), "",
            principal());
         verify(svc).deleteBookmark(eq("runtime-1"), any(VSEditBookmarkEvent.class),
            any(Principal.class), any(), eq(""));
      }
   }

   /** Every action permission granted except the named VIEWSHEET_ACTION resources. */
   private static SecurityEngine permissionDenied(String... resources) throws Exception {
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      for(String resource : resources) {
         when(securityEngine.checkPermission(any(), eq(ResourceType.VIEWSHEET_ACTION),
            eq(resource), any())).thenReturn(false);
      }

      return securityEngine;
   }

   private static void stubSavedAsset(RuntimeViewsheet rvs) {
      Viewsheet vs = mock(Viewsheet.class);
      AssetEntry entry = mock(AssetEntry.class);
      when(entry.getScope()).thenReturn(AssetRepository.GLOBAL_SCOPE);
      when(vs.getRuntimeEntry()).thenReturn(entry);
      when(rvs.getViewsheet()).thenReturn(vs);
   }

   /** A bare, unconfigured mock -- every call site pairs this with a {@link #wireMutate} call
    *  right after, which is what actually makes {@code mutate} invoke the given lambda. */
   private static ViewsheetSessionService realMutatingSessions() {
      return mock(ViewsheetSessionService.class);
   }

   @SuppressWarnings("unchecked")
   private static void wireMutate(ViewsheetSessionService sessions, RuntimeViewsheet rvs) throws Exception {
      when(sessions.mutate(eq("tok"), any(Principal.class), any(ViewsheetSessionService.Mutation.class)))
         .thenAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "runtime-1", mock(inetsoft.web.wiz.dispatch.CapturingCommandDispatcher.class));
            return List.of();
         });
   }

   /** Feature enabled, only {@code sessions}/{@code vsBookmarkService} wired -- for the bookmark
    *  endpoint tests. */
   private static ViewsheetAssemblyAgentController controllerForBookmarks(
      ViewsheetSessionService sessions, VSBookmarkService vsBookmarkService)
   {
      // every action permission granted, so share-type checks pass unless a test says otherwise
      try {
         return controllerForBookmarks(sessions, vsBookmarkService, permissionDenied());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }

   private static ViewsheetAssemblyAgentController controllerForBookmarks(
      ViewsheetSessionService sessions, VSBookmarkService vsBookmarkService,
      SecurityEngine securityEngine)
   {
      return controllerForBookmarks(sessions, vsBookmarkService, securityEngine,
                                    mock(inetsoft.analytic.composition.ViewsheetService.class));
   }

   private static ViewsheetAssemblyAgentController controllerForBookmarks(
      ViewsheetSessionService sessions, VSBookmarkService vsBookmarkService,
      SecurityEngine securityEngine, inetsoft.analytic.composition.ViewsheetService viewsheetService)
   {
      return new ViewsheetAssemblyAgentController(featureOn(), mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          mock(inetsoft.web.wiz.script.ScriptImageService.class),
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          viewsheetService,
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), vsBookmarkService,
                                          mock(VSExportService.class), securityEngine,
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   // ---------------------------------------------------------------------------
   // export() -- bug #76516 sub-capability 1 (Interactive Export).
   //
   // Writes directly to a servlet response (same direct-write pattern as
   // WizViewsheetExportController, see that controller's own comment for why) rather than
   // returning a JSON/base64 body -- these tests capture what gets written to a mocked
   // HttpServletResponse instead of asserting on a return value.
   // ---------------------------------------------------------------------------

   /** A ServletOutputStream backed by a plain ByteArrayOutputStream so tests can capture what
    *  the controller writes -- mirrors WizViewsheetExportControllerTest's own helper of the same
    *  shape, for the same direct-servlet-write pattern. */
   private static ServletOutputStream capturingOutputStream(ByteArrayOutputStream sink) {
      return new ServletOutputStream() {
         @Override
         public boolean isReady() {
            return true;
         }

         @Override
         public void setWriteListener(WriteListener writeListener) {
         }

         @Override
         public void write(int b) {
            sink.write(b);
         }
      };
   }

   private static HttpServletResponse mockServletResponse(ByteArrayOutputStream written) throws Exception {
      HttpServletResponse response = mock(HttpServletResponse.class);
      when(response.getOutputStream()).thenReturn(capturingOutputStream(written));
      return response;
   }

   /** Stubs {@code exportService.exportViewsheet(...)} to write {@code bytes} into the
    *  {@link ExportResponse} argument it's called with, mimicking what the real service does. */
   private static void stubExportBytes(VSExportService exportService, byte[] bytes) throws Exception {
      doAnswer(invocation -> {
         ExportResponse response = invocation.getArgument(12);
         response.getOutputStream().write(bytes);
         return null;
      }).when(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
         anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
         anyBoolean(), any(CSVConfig.class), anyBoolean(), any(ExportResponse.class), any(Principal.class));
   }

   @Test
   void export_delegatesToVSExportServiceForTheWholeViewsheet() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      byte[] fakePdf = { 1, 2, 3 };
      stubExportBytes(exportService, fakePdf);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));
      ByteArrayOutputStream written = new ByteArrayOutputStream();
      HttpServletResponse servletResponse = mockServletResponse(written);

      controller.export("tok", "PDF", null, true, false, true, null, null, null, principal(),
         servletResponse);

      verify(exportService).exportViewsheet(eq(rvs), eq(FileFormatInfo.EXPORT_TYPE_PDF),
         eq(true), eq(false), eq(true), eq(false), eq(false), any(String[].class), eq(false),
         eq(false), any(CSVConfig.class), eq(false), any(ExportResponse.class), any(Principal.class));
      verify(servletResponse).setContentType("application/pdf");
      verify(servletResponse).setContentLength(fakePdf.length);
      assertArrayEquals(fakePdf, written.toByteArray());
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("export.pdf"));
   }

   /**
    * Snapshot (.vso) writes through the exact same VSExportService#exportViewsheet byte-stream
    * path as every other format -- it is StyleBI's own serialized-viewsheet-state format, not
    * the unrelated MV/cube-analysis feature an earlier pass here mistook it for.
    */
   @Test
   void export_supportsSnapshotFormat() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 9 });
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));
      HttpServletResponse servletResponse = mockServletResponse(new ByteArrayOutputStream());

      controller.export("tok", "Snapshot", null, null, null, null, null, null, null, principal(),
         servletResponse);

      verify(exportService).exportViewsheet(eq(rvs), eq(FileFormatInfo.EXPORT_TYPE_SNAPSHOT),
         eq(true), eq(false), eq(true), eq(false), eq(false), any(String[].class), eq(false),
         eq(false), any(CSVConfig.class), eq(false), any(ExportResponse.class), any(Principal.class));
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("export.vso"));
   }

   @Test
   void export_defaultsMatchAndCurrentToTrueAndExpandSelectionsToFalseWhenOmitted() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 9 });
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));
      HttpServletResponse servletResponse = mockServletResponse(new ByteArrayOutputStream());

      // PDF rather than CSV -- format=CSV forces match=false unconditionally (bug 76858), which
      // would otherwise mask the omitted-defaults-to-true behavior this test exists to check.
      controller.export("tok", "PDF", null, null, null, null, null, null, null, principal(),
         servletResponse);

      verify(exportService).exportViewsheet(eq(rvs), eq(FileFormatInfo.EXPORT_TYPE_PDF),
         eq(true), eq(false), eq(true), eq(false), eq(false), any(String[].class), eq(false),
         eq(false), any(CSVConfig.class), eq(false), any(ExportResponse.class), any(Principal.class));
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("export.pdf"));
   }

   /**
    * Bug 76858: CSV data must always be fully expanded rather than clipped to the on-screen
    * layout, regardless of what the caller asked for via {@code match} -- mirrors
    * {@code ExportController}/{@code WizExportController}'s own established "always expand
    * tables when export to csv" convention. Without this, a caller relying on the documented
    * {@code match} default (or passing {@code match:true} explicitly) would silently get a
    * viewport-clipped CSV rather than the full table.
    */
   @Test
   void export_forcesMatchFalseForCsvEvenWhenCallerAsksForMatchTrue() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 9 });
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("ExportExpandComponents"),
         eq(ResourceAction.READ))).thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));
      HttpServletResponse servletResponse = mockServletResponse(new ByteArrayOutputStream());

      controller.export("tok", "CSV", null, true, null, null, null, null, null, principal(),
         servletResponse);

      verify(exportService).exportViewsheet(eq(rvs), eq(FileFormatInfo.EXPORT_TYPE_CSV),
         eq(false), eq(false), eq(true), eq(false), eq(false), any(String[].class), eq(false),
         eq(false), any(CSVConfig.class), eq(false), any(ExportResponse.class), any(Principal.class));
      // CSV's real payload is a zip archive (VSExportService#getSuffix), not a literal .csv file
      // -- confirmed live against a real export. A wrong extension here would actively mislead
      // once the bytes are actually saved to disk under this name.
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("export.zip"));
   }

   // ---------------------------------------------------------------------------
   // Bug #80469: export_viewsheet CSV options, repeated target, single-table Excel, SVG.
   // ---------------------------------------------------------------------------

   private static final class ExportFixture {
      final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      final Viewsheet vs = mock(Viewsheet.class);
      final VSExportService exportService = mock(VSExportService.class);
      final inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      final ByteArrayOutputStream written = new ByteArrayOutputStream();
      final HttpServletResponse response;
      final ViewsheetAssemblyAgentController controller;

      ExportFixture() throws Exception {
         ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
         when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
         when(rvs.getViewsheet()).thenReturn(vs);
         when(exportService.hasCsvExportableTable(vs)).thenReturn(true);
         SecurityEngine securityEngine = mock(SecurityEngine.class);
         when(securityEngine.checkPermission(any(Principal.class),
            eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
            .thenReturn(true);
         response = mockServletResponse(written);
         controller = controllerForExport(sessions, exportService, securityEngine, imageService);
      }

      <T extends VSAssembly> T assembly(String name, Class<T> type) {
         T assembly = mock(type);
         when(vs.getAssembly(name)).thenReturn(assembly);
         return assembly;
      }

      ResponseEntity<?> export(String format, List<String> targets, String delimiter,
                               String quote, Boolean keepHeader, Boolean tabDelimited)
         throws Exception
      {
         return controller.export("tok", format, targets, null, null, null, null, null, null,
                                  delimiter, quote, keepHeader, tabDelimited, principal(),
                                  response);
      }

      CSVConfig exportedCsvConfig() throws Exception {
         ArgumentCaptor<CSVConfig> captor = ArgumentCaptor.forClass(CSVConfig.class);
         verify(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
            anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
            anyBoolean(), captor.capture(), anyBoolean(), any(ExportResponse.class),
            any(Principal.class));
         return captor.getValue();
      }
   }

   @Test
   void export_csvOptionsReachCsvConfigAndAreEchoedInTheAppliedHeader() throws Exception {
      ExportFixture f = new ExportFixture();

      f.export("CSV", null, ";", "", false, true);

      CSVConfig config = f.exportedCsvConfig();
      assertEquals(";", config.getDelimiter());
      // CSVConfig reads an empty quote back as null: no quoting
      assertNull(config.getQuote());
      assertFalse(config.isKeepHeader());
      assertTrue(config.isTabDelimited());

      ArgumentCaptor<String> header = ArgumentCaptor.forClass(String.class);
      verify(f.response).setHeader(eq("X-Wiz-Export-Applied"), header.capture());
      String json = java.net.URLDecoder.decode(header.getValue(),
         java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(json.contains("\"delimiter\":\";\""), json);
      assertTrue(json.contains("\"quote\":null"), json);
      assertTrue(json.contains("\"keepHeader\":false"), json);
      assertTrue(json.contains("\"tabDelimited\":true"), json);
      assertTrue(json.contains("\"targets\":0"), json);
   }

   @Test
   void export_plainCsvStillEmitsTheAppliedHeaderWithTheDefaultOptions() throws Exception {
      ExportFixture f = new ExportFixture();

      f.export("CSV", null, null, null, null, null);

      assertEquals(",", f.exportedCsvConfig().getDelimiter());
      verify(f.response).setHeader(eq("X-Wiz-Export-Applied"), anyString());
   }

   /**
    * Bug #80075 (5): this is the route export_viewsheet uses, and it never armed the exporter's
    * failed-query guard (only WizExportController did), so a table whose live query failed was
    * written as the fabricated design-time sample row. The flag rides the CSVConfig, which must
    * therefore be passed for every format, with or without CSV options or targets.
    */
   @Test
   void export_asksTheServiceToFailOnAFailedQueryForEveryFormat() throws Exception {
      for(String format : List.of("CSV", "Excel", "PDF", "PowerPoint", "HTML", "Snapshot")) {
         ExportFixture f = new ExportFixture();

         f.export(format, null, null, null, null, null);

         CSVConfig config = f.exportedCsvConfig();
         assertNotNull(config, format);
         assertTrue(config.isFailOnFailedQuery(), format);
      }
   }

   @Test
   void export_csvTargetsAndOptionsStillCarryTheFailOnFailedQueryFlag() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("T1", TableDataVSAssembly.class);

      try(MockedStatic<inetsoft.report.io.viewsheet.excel.CSVUtil> csvUtil =
             mockStatic(inetsoft.report.io.viewsheet.excel.CSVUtil.class))
      {
         csvUtil.when(() -> inetsoft.report.io.viewsheet.excel.CSVUtil.needExport(any()))
            .thenReturn(true);
         f.export("CSV", List.of("T1"), ";", "", false, true);
      }

      assertTrue(f.exportedCsvConfig().isFailOnFailedQuery());
   }

   @Test
   void export_defaultCsvConfigKeepsTheDefaultCsvOutputOptions() throws Exception {
      ExportFixture f = new ExportFixture();

      f.export("CSV", null, null, null, null, null);

      CSVConfig config = f.exportedCsvConfig();
      assertEquals(",", config.getDelimiter());
      assertNull(config.getQuote());
      assertTrue(config.isKeepHeader());
      assertFalse(config.isTabDelimited());
      assertNull(config.getExportAssemblies());
   }

   @Test
   void export_repeatedTargetsAllReachCsvExportAssemblies() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("T1", TableDataVSAssembly.class);
      f.assembly("T2", TableDataVSAssembly.class);

      try(MockedStatic<inetsoft.report.io.viewsheet.excel.CSVUtil> csvUtil =
             mockStatic(inetsoft.report.io.viewsheet.excel.CSVUtil.class))
      {
         csvUtil.when(() -> inetsoft.report.io.viewsheet.excel.CSVUtil.needExport(any()))
            .thenReturn(true);
         f.export("CSV", List.of("T1", "T2"), null, null, null, null);
      }

      assertEquals(List.of("T1", "T2"), f.exportedCsvConfig().getExportAssemblies());
      ArgumentCaptor<String> header = ArgumentCaptor.forClass(String.class);
      verify(f.response).setHeader(eq("X-Wiz-Export-Applied"), header.capture());
      assertTrue(java.net.URLDecoder.decode(header.getValue(),
         java.nio.charset.StandardCharsets.UTF_8).contains("\"targets\":2"));
   }

   @Test
   void export_csvOptionsWithNonCsvFormatAreRejectedByName() throws Exception {
      ExportFixture f = new ExportFixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.export("PDF", null, ";", null, null, true));

      assertTrue(e.getMessage().contains("delimiter"), e.getMessage());
      assertTrue(e.getMessage().contains("tabDelimited"), e.getMessage());
      assertTrue(e.getMessage().contains("CSV"), e.getMessage());
   }

   @Test
   void export_blankTargetEntryIsRejected() throws Exception {
      ExportFixture f = new ExportFixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.export("CSV", List.of("T1", " "), null, null, null, null));

      assertTrue(e.getMessage().contains("blank"), e.getMessage());
   }

   @Test
   void export_repeatedTargetWithExcelIsRejected() throws Exception {
      ExportFixture f = new ExportFixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.export("Excel", List.of("T1", "T2"), null, null, null, null));

      assertTrue(e.getMessage().contains("repeated"), e.getMessage());
   }

   @Test
   void export_targetWithPdfStillFailsAndListsTheSupportedFormats() throws Exception {
      ExportFixture f = new ExportFixture();

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.export("PDF", List.of("T1"), null, null, null, null));

      assertTrue(e.getMessage().contains("PNG, SVG, Excel or CSV"), e.getMessage());
   }

   @Test
   void export_excelTargetFollowsTheMimeAndFileNameTheTableExportReturned() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("T1", TableDataVSAssembly.class);
      // a large table comes back as CSV, not xlsx
      when(f.imageService.exportTable(eq(f.rvs), eq("T1"), any(), any(Principal.class)))
         .thenReturn(new inetsoft.web.viewsheet.controller.AssemblyImageService
            .SheetExportResult(new byte[] { 1, 2, 3 }, "sheet_T1", "text/csv", "csv"));

      f.export("Excel", List.of("T1"), null, null, null, null);

      verify(f.response).setContentType("text/csv");
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(f.response).setHeader(eq("Content-disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("sheet_T1.csv"), disposition.getValue());
      assertArrayEquals(new byte[] { 1, 2, 3 }, f.written.toByteArray());
      verify(f.exportService, never()).exportViewsheet(any(), anyInt(), anyBoolean(),
         anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class),
         anyBoolean(), anyBoolean(), any(), anyBoolean(), any(ExportResponse.class),
         any(Principal.class));
   }

   @Test
   void export_excelTargetMustBeATable() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("Chart1", ChartVSAssembly.class);

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> f.export("Excel", List.of("Chart1"), null, null, null, null));

      assertTrue(e.getMessage().contains("Table, Crosstab or Freehand Table"), e.getMessage());
   }

   @Test
   void export_excelTargetWithNoDataFailsLoud() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("T1", TableDataVSAssembly.class);
      when(f.imageService.exportTable(any(), any(), any(), any())).thenReturn(null);

      assertThrows(PairingException.class,
         () -> f.export("Excel", List.of("T1"), null, null, null, null));
   }

   @Test
   void export_svgChartTargetIsLabelledSvg() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("Chart1", ChartVSAssembly.class);
      byte[] svg = "<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
      when(f.imageService.getAssemblyImage(eq(f.rvs), eq("Chart1"), isNull(), isNull(),
         any(Principal.class), eq(true)))
         .thenReturn(new inetsoft.web.wiz.script.ScriptImageService.ChartImage(
            svg, false, 10, 10, null));

      f.export("svg", List.of("Chart1"), null, null, null, null);

      verify(f.response).setContentType("image/svg+xml");
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(f.response).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("Chart1.svg"), disposition.getValue());
      assertArrayEquals(svg, f.written.toByteArray());
   }

   @Test
   void export_svgFallsBackToPngLabelWhenTheRenderWasRaster() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("Chart1", ChartVSAssembly.class);
      when(f.imageService.getAssemblyImage(any(), any(), any(), any(), any(Principal.class),
         eq(true)))
         .thenReturn(new inetsoft.web.wiz.script.ScriptImageService.ChartImage(
            new byte[] { 5 }, true, 10, 10, null));

      f.export("SVG", List.of("Chart1"), null, null, null, null);

      verify(f.response).setContentType("image/png");
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(f.response).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("Chart1.png"), disposition.getValue());
   }

   @Test
   void export_svgRequiresAChartOrGaugeTarget() throws Exception {
      ExportFixture f = new ExportFixture();
      f.assembly("T1", TableDataVSAssembly.class);

      IllegalArgumentException noTarget = assertThrows(IllegalArgumentException.class,
         () -> f.export("SVG", null, null, null, null, null));
      assertTrue(noTarget.getMessage().contains("'target' is required"),
                 noTarget.getMessage());

      IllegalArgumentException table = assertThrows(IllegalArgumentException.class,
         () -> f.export("SVG", List.of("T1"), null, null, null, null));
      assertTrue(table.getMessage().contains("Chart or Gauge"), table.getMessage());
   }

   // ---------------------------------------------------------------------------
   // Bug #78577 (export-bookmarks): VSExportService#filterBookmarks silently drops a bookmark name
   // it does not recognize, so an unknown name used to produce an empty/partial export. The
   // controller now validates every requested name against the caller's visible bookmarks.
   // ---------------------------------------------------------------------------

   private static ViewsheetAssemblyAgentController exportControllerWithBookmarks(
      RuntimeViewsheet rvs, VSExportService exportService, List<VSBookmarkInfo> visible)
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      when(rvs.getEntry()).thenReturn(new inetsoft.uql.asset.AssetEntry(
         inetsoft.uql.asset.AssetRepository.GLOBAL_SCOPE, inetsoft.uql.asset.AssetEntry.Type.VIEWSHEET,
         "vs", null));
      VSBookmarkService vsBookmarkService = mock(VSBookmarkService.class);
      when(vsBookmarkService.getVisibleBookmarks(any(), any())).thenReturn(visible);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);
      return controllerForExport(sessions, exportService, securityEngine,
         mock(inetsoft.web.wiz.script.ScriptImageService.class), vsBookmarkService);
   }

   private static VSBookmarkInfo bookmarkOf(String name, String owner) {
      return new VSBookmarkInfo(name, VSBookmarkInfo.ALLSHARE,
         IdentityID.getIdentityIDFromKey(owner), true, System.currentTimeMillis());
   }

   private static void exportWith(ViewsheetAssemblyAgentController controller, String format,
                                  Boolean current, String bookmarks) throws Exception
   {
      controller.export("tok", format, null, null, null, current, null, null, bookmarks,
         principal(), mockServletResponse(new ByteArrayOutputStream()));
   }

   private static String[] exportedBookmarks(VSExportService exportService) throws Exception {
      ArgumentCaptor<String[]> names = ArgumentCaptor.forClass(String[].class);
      verify(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
         anyBoolean(), anyBoolean(), anyBoolean(), names.capture(), anyBoolean(), anyBoolean(),
         any(), anyBoolean(), any(ExportResponse.class), any(Principal.class));
      return names.getValue();
   }

   @Test
   void export_refusesAnUnknownBookmarkNamingItAndListingTheValidOnes() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      ViewsheetAssemblyAgentController controller = exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService,
         List.of(bookmarkOf("Narrow", "admin"), bookmarkOf("(Home)", "admin")));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> exportWith(controller, "Excel", false, "NoSuch"));

      assertTrue(thrown.getMessage().contains("'NoSuch'"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Narrow"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("(Home)"), thrown.getMessage());
      verifyNoInteractions(exportService);
   }

   @Test
   void export_refusesAPartiallyUnknownBookmarkList() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      ViewsheetAssemblyAgentController controller = exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService, List.of(bookmarkOf("Narrow", "admin")));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> exportWith(controller, "Excel", null, "Narrow,Typo"));

      assertTrue(thrown.getMessage().contains("unknown bookmark 'Typo'"), thrown.getMessage());
      verifyNoInteractions(exportService);
   }

   @Test
   void export_acceptsOwnPlainNameAndHomeAndPassesThemThrough() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 1 });
      ViewsheetAssemblyAgentController controller = exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService,
         List.of(bookmarkOf("Narrow", "admin"), bookmarkOf("(Home)", "admin")));

      exportWith(controller, "Excel", false, "Narrow, (Home)");

      assertArrayEquals(new String[] { "Narrow", "(Home)" }, exportedBookmarks(exportService));
   }

   @Test
   void export_acceptsAnotherOwnersBookmarkAsNameAliasAndAsUnambiguousPlainName() throws Exception {
      for(String requested : List.of("Shared(Bob)", "Shared")) {
         VSExportService exportService = mock(VSExportService.class);
         stubExportBytes(exportService, new byte[] { 1 });
         ViewsheetAssemblyAgentController controller = spy(exportControllerWithBookmarks(
            mock(RuntimeViewsheet.class), exportService, List.of(bookmarkOf("Shared", "bob"))));
         doReturn("Bob").when(controller)
            .bookmarkOwnerAlias(IdentityID.getIdentityIDFromKey("bob"));

         exportWith(controller, "Excel", false, requested);

         assertArrayEquals(new String[] { "Shared(Bob)" }, exportedBookmarks(exportService),
            requested);
      }
   }

   @Test
   void export_refusesAnAmbiguousPlainNameSharedByTwoOtherOwners() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      ViewsheetAssemblyAgentController controller = spy(exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService,
         List.of(bookmarkOf("Shared", "bob"), bookmarkOf("Shared", "carol"))));
      doReturn("Bob").when(controller).bookmarkOwnerAlias(IdentityID.getIdentityIDFromKey("bob"));
      doReturn("Carol").when(controller)
         .bookmarkOwnerAlias(IdentityID.getIdentityIDFromKey("carol"));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> exportWith(controller, "Excel", false, "Shared"));

      assertTrue(thrown.getMessage().contains("ambiguous"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Shared(Bob)"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Shared(Carol)"), thrown.getMessage());
      verifyNoInteractions(exportService);
   }

   @Test
   void export_refusesCurrentFalseWithNoBookmarksExceptForSnapshot() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 1 });
      ViewsheetAssemblyAgentController controller = exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService, List.of());

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> exportWith(controller, "Excel", false, null));
      assertTrue(thrown.getMessage().contains("nothing to export"), thrown.getMessage());
      verifyNoInteractions(exportService);

      exportWith(controller, "Snapshot", false, null);
      verify(exportService).exportViewsheet(any(), eq(FileFormatInfo.EXPORT_TYPE_SNAPSHOT),
         anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class),
         anyBoolean(), anyBoolean(), any(), anyBoolean(), any(ExportResponse.class),
         any(Principal.class));
   }

   @Test
   void export_withAKnownBookmarkAndCurrentOmittedStillIncludesTheCurrentView() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 1 });
      ViewsheetAssemblyAgentController controller = exportControllerWithBookmarks(
         mock(RuntimeViewsheet.class), exportService, List.of(bookmarkOf("Narrow", "admin")));

      exportWith(controller, "Excel", null, "Narrow");

      ArgumentCaptor<Boolean> current = ArgumentCaptor.forClass(Boolean.class);
      verify(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
         current.capture(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
         anyBoolean(), any(), anyBoolean(), any(ExportResponse.class), any(Principal.class));
      assertTrue(current.getValue());
   }

   @Test
   void export_refusesAnyBookmarkOnAnUnsavedViewsheet() throws Exception {
      VSExportService exportService = mock(VSExportService.class);
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(true);
      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> exportWith(controller, "Excel", false, "Anything"));

      assertTrue(thrown.getMessage().contains("'Anything'"), thrown.getMessage());
      verifyNoInteractions(exportService);
   }

   @Test
   void export_refusesWhenPermissionDenied() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(mock(RuntimeViewsheet.class));

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class),
         eq(ResourceType.VIEWSHEET_TOOLBAR_ACTION), eq("Export"), eq(ResourceAction.READ)))
         .thenReturn(false);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      assertThrows(IllegalArgumentException.class,
         () -> controller.export("tok", "PDF", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      verifyNoInteractions(exportService);
   }

   @Test
   void export_refusesAnUnrecognizedFormatWithoutCallingTheBackend() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(mock(RuntimeViewsheet.class));

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.export("tok", "JPEG", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(thrown.getMessage().contains("format"));
      verifyNoInteractions(exportService);
   }

   /**
    * A single table/chart export to anything but PNG or CSV needs
    * {@code AssemblyImageServiceProxy}'s cluster-aware table/chart export mechanism
    * ({@code ExportController}'s own {@code /export/vs-table}/{@code /export/vs-chart} split),
    * not yet wired here -- refused by name rather than silently exporting the whole sheet
    * instead. CSV (bug 76858) has its own, materially different mechanism --
    * {@link CSVConfig#setExportAssemblies} -- and is no longer rejected here; see
    * {@code export_scopedToATargetWithCsvFormatBuildsCsvConfigForThatAssembly} below.
    */
   @Test
   void export_refusesATargetWithANonPngFormat() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(mock(RuntimeViewsheet.class));

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);
      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, imageService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> controller.export("tok", "PDF", "Chart1", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(thrown.getMessage().contains("target"));
      verifyNoInteractions(exportService);
      verifyNoInteractions(imageService);
   }

   @Test
   void export_scopedToATargetWithPngFormatDelegatesToGetAssemblyImage() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);
      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      byte[] pngBytes = { 1, 2, 3 };
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), isNull(), isNull(),
         any(Principal.class)))
         .thenReturn(new inetsoft.web.wiz.script.ScriptImageService.ChartImage(
            pngBytes, true, 100, 100, null));

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, imageService);
      ByteArrayOutputStream written = new ByteArrayOutputStream();
      HttpServletResponse servletResponse = mockServletResponse(written);

      controller.export("tok", "PNG", "Chart1", null, null, null, null, null, null, principal(),
         servletResponse);

      assertArrayEquals(pngBytes, written.toByteArray());
      verify(servletResponse).setContentType("image/png");
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("Chart1.png"));
      verifyNoInteractions(exportService);
   }

   /**
    * Bug 76858: {@code target} + {@code format=CSV} scopes the export to just that one
    * table/crosstab/calc table via {@link CSVConfig#setExportAssemblies}, the same per-assembly
    * filter StyleBI's own Export dialog's CSV table-select checkbox already uses
    * ({@code CSVVSExporter#needExport}) -- rather than falling back to a whole-viewsheet export
    * or being rejected the way every other non-PNG format still is. {@code match} is forced to
    * {@code false} here too (see {@code export_forcesMatchFalseForCsvEvenWhenCallerAsksForMatchTrue}).
    */
   @Test
   void export_scopedToATargetWithCsvFormatBuildsCsvConfigForThatAssembly() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      Viewsheet viewsheet = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      TableDataVSAssembly table = mock(TableDataVSAssembly.class);
      when(viewsheet.getAssembly("TableView1")).thenReturn(table);

      VSExportService exportService = mock(VSExportService.class);
      stubExportBytes(exportService, new byte[] { 9 });
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));
      HttpServletResponse servletResponse = mockServletResponse(new ByteArrayOutputStream());

      try(org.mockito.MockedStatic<CSVUtil> csvUtil = mockStatic(CSVUtil.class)) {
         csvUtil.when(() -> CSVUtil.needExport(table)).thenReturn(true);
         controller.export("tok", "CSV", "TableView1", true, null, null, null, null, null,
            principal(), servletResponse);
      }

      ArgumentCaptor<CSVConfig> csvConfigCaptor = ArgumentCaptor.forClass(CSVConfig.class);
      verify(exportService).exportViewsheet(eq(rvs), eq(FileFormatInfo.EXPORT_TYPE_CSV),
         eq(false), eq(false), eq(true), eq(false), eq(false), any(String[].class), eq(false),
         eq(false), csvConfigCaptor.capture(), eq(false), any(ExportResponse.class),
         any(Principal.class));
      assertEquals(List.of("TableView1"), csvConfigCaptor.getValue().getExportAssemblies());
      ArgumentCaptor<String> disposition = ArgumentCaptor.forClass(String.class);
      verify(servletResponse).setHeader(eq("Content-Disposition"), disposition.capture());
      assertTrue(disposition.getValue().contains("export.zip"));
   }

   /**
    * Bug 76858: without this validation, a misspelled/nonexistent {@code target} would match no
    * real assembly in {@code CSVVSExporter#needExport}'s filter and silently stream an empty zip
    * with {@code ok:true} -- the exact "plausible-but-wrong, no error" failure mode CLAUDE.md's
    * tool-misuse rule warns against. Mirrors {@code ScriptImageService#getAssemblyImage}'s
    * existing nonexistent-target check on the PNG path.
    */
   @Test
   void export_refusesANonexistentTargetForCsvFormatInsteadOfSilentlyExportingNothing()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      Viewsheet viewsheet = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly("NoSuchTable")).thenReturn(null);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.export("tok", "CSV", "NoSuchTable", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(ex.getMessage().contains("NoSuchTable"));
      verifyNoInteractions(exportService);
   }

   /**
    * Bug 76958: a Chart {@code target} is a real assembly, so it passed the nonexistent-target
    * check above -- but {@code CSVVSExporter} writes table data only ({@code writeChart} is a
    * no-op), so the export streamed an empty 22-byte zip with a success summary. Refused by name
    * instead, pointing at the alternatives.
    */
   @Test
   void export_refusesAChartTargetForCsvFormatInsteadOfSilentlyExportingNothing()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      Viewsheet viewsheet = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly("SizeMix")).thenReturn(mock(ChartVSAssembly.class));

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> controller.export("tok", "CSV", "SizeMix", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(ex.getMessage().contains("\"SizeMix\" is a Chart"), ex.getMessage());
      assertTrue(ex.getMessage().contains("crosstab"), ex.getMessage());
      verifyNoInteractions(exportService);
   }

   /**
    * Bug 76958: a table-type {@code target} that CSV export itself would skip (hidden, a tooltip
    * or pop-up component, zero size -- {@code CSVUtil#needExport}) would also produce an empty
    * zip, so it is refused by name as well.
    */
   @Test
   void export_refusesANonExportableTableTargetForCsvFormat() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      Viewsheet viewsheet = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      TableDataVSAssembly table = mock(TableDataVSAssembly.class);
      when(viewsheet.getAssembly("HiddenTable")).thenReturn(table);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      try(org.mockito.MockedStatic<CSVUtil> csvUtil = mockStatic(CSVUtil.class)) {
         csvUtil.when(() -> CSVUtil.needExport(table)).thenReturn(false);
         IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> controller.export("tok", "CSV", "HiddenTable", null, null, null, null, null,
               null, principal(), mock(HttpServletResponse.class)));
         assertTrue(ex.getMessage().contains("HiddenTable"), ex.getMessage());
      }

      verifyNoInteractions(exportService);
   }

   /**
    * Bug 76958: a whole-sheet CSV export of a viewsheet with no exportable table produced the same
    * empty zip. Refused with the Export dialog's own message ({@code VSExportService}'s
    * "contains no tables" guard, which this endpoint's overload bypasses).
    */
   @Test
   void export_refusesWholeSheetCsvWhenTheViewsheetHasNoExportableTable() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);
      Viewsheet viewsheet = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);

      VSExportService exportService = mock(VSExportService.class);
      when(exportService.hasCsvExportableTable(viewsheet)).thenReturn(false);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> controller.export("tok", "CSV", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertEquals(Catalog.getCatalog().getString("common.repletAction.exportFailed.cvs"),
         ex.getMessage());
      verify(exportService).hasCsvExportableTable(viewsheet);
      verifyNoMoreInteractions(exportService);
   }

   @Test
   void exportWrapsAScriptExceptionFromGetAssemblyImageAsAnInternalPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);
      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), isNull(), isNull(),
         any(Principal.class)))
         .thenThrow(new inetsoft.util.script.ScriptException(
            "Script execution error in assembly: Chart1\nScript failed:\n" +
            "ReferenceError: formatShortDollar is not defined"));

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.export("tok", "PNG", "Chart1", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertEquals(PairingException.Kind.INTERNAL, ex.getKind());
      assertTrue(ex.getMessage().contains("formatShortDollar is not defined"));
      verifyNoInteractions(exportService);
   }

   /**
    * The whole-sheet branch (no {@code target}, any format) drives
    * {@code exportService.exportViewsheet} directly -- a distinct exposure point from
    * {@code getAssemblyImage}'s target+PNG branch above, both funneling into the same unguarded
    * {@code AbstractVSExporter.prepareSheet()} script loop.
    */
   @Test
   void exportWrapsAScriptExceptionFromExportViewsheetAsAnInternalPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      doThrow(new inetsoft.util.script.ScriptException(
            "Script execution error in assembly: TotalRevenueText\nScript failed:\n" +
            "ReferenceError: formatShortDollar is not defined"))
         .when(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
            anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
            anyBoolean(), any(CSVConfig.class), anyBoolean(), any(ExportResponse.class), any(Principal.class));
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.export("tok", "PDF", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertEquals(PairingException.Kind.INTERNAL, ex.getKind());
      assertTrue(ex.getMessage().contains("formatShortDollar is not defined"));
   }

   // ---------------------------------------------------------------------------
   // Bug 79119 -- a MessageException must not be swallowed behind WizControllerErrorHandler's
   // generic 500 on the export() side either.
   // ---------------------------------------------------------------------------

   @Test
   void exportWrapsAMessageExceptionFromGetAssemblyImageAsABadRequestPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);
      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), isNull(), isNull(),
         any(Principal.class)))
         .thenThrow(new MessageException(
            "Parallel coordinate requires at least two measures (Y), or one measure (Y) and " +
            "one dimension (Break By)."));

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, imageService);

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.export("tok", "PNG", "Chart1", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, ex.getKind());
      assertTrue(ex.getMessage().contains("Break By"));
      verifyNoInteractions(exportService);
   }

   /**
    * The whole-sheet branch (no {@code target}, any format) drives
    * {@code exportService.exportViewsheet} directly -- a distinct exposure point from
    * {@code getAssemblyImage}'s target+PNG branch above. A radar-invalid {@code MessageException}
    * escapes this path via {@code AbstractVSExporter}'s unguarded chart-write-phase
    * {@code getVGraphPair} call, which {@code ViewsheetSandbox.getVGraphPair} explicitly
    * rethrows (it only swallows other, non-{@code MessageException}/{@code ConfirmException}
    * chart-generation failures).
    */
   @Test
   void exportWrapsAMessageExceptionFromExportViewsheetAsABadRequestPairingException()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      doThrow(new MessageException(
            "Parallel coordinate requires at least two measures (Y), or one measure (Y) and " +
            "one dimension (Break By)."))
         .when(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
            anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
            anyBoolean(), any(CSVConfig.class), anyBoolean(), any(ExportResponse.class), any(Principal.class));
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      PairingException ex = assertThrows(PairingException.class,
         () -> controller.export("tok", "PDF", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertEquals(PairingException.Kind.INVALID_ARGUMENT, ex.getKind());
      assertTrue(ex.getMessage().contains("Break By"));
   }

   // ---------------------------------------------------------------------------
   // Bug 79119 (round 2) -- InvalidUserException must keep propagating unwrapped on the
   // export() side too, for the same reason as the image() tests above.
   // ---------------------------------------------------------------------------

   @Test
   void exportDoesNotWrapAnInvalidUserExceptionFromGetAssemblyImage()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);
      inetsoft.web.wiz.script.ScriptImageService imageService =
         mock(inetsoft.web.wiz.script.ScriptImageService.class);
      when(imageService.getAssemblyImage(eq(rvs), eq("Chart1"), isNull(), isNull(),
         any(Principal.class)))
         .thenThrow(new InvalidUserException("client1 no longer owns the sheet", principal()));

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, imageService);

      InvalidUserException ex = assertThrows(InvalidUserException.class,
         () -> controller.export("tok", "PNG", "Chart1", null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(ex.getMessage().contains("client1 no longer owns the sheet"));
      verifyNoInteractions(exportService);
   }

   @Test
   void exportDoesNotWrapAnInvalidUserExceptionFromExportViewsheet()
      throws Exception
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(sessions.resolve(eq("tok"), any(Principal.class))).thenReturn(rvs);

      VSExportService exportService = mock(VSExportService.class);
      doThrow(new InvalidUserException("client1 no longer owns the sheet", principal()))
         .when(exportService).exportViewsheet(any(), anyInt(), anyBoolean(), anyBoolean(),
            anyBoolean(), anyBoolean(), anyBoolean(), any(String[].class), anyBoolean(),
            anyBoolean(), any(CSVConfig.class), anyBoolean(), any(ExportResponse.class), any(Principal.class));
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), nullable(String.class), any()))
         .thenReturn(true);

      ViewsheetAssemblyAgentController controller = controllerForExport(sessions, exportService,
         securityEngine, mock(inetsoft.web.wiz.script.ScriptImageService.class));

      InvalidUserException ex = assertThrows(InvalidUserException.class,
         () -> controller.export("tok", "PDF", null, null, null, null, null, null, null,
            principal(), mock(HttpServletResponse.class)));
      assertTrue(ex.getMessage().contains("client1 no longer owns the sheet"));
   }

   /** Feature enabled, only {@code sessions}/{@code exportService}/{@code securityEngine}/
    *  {@code imageService} wired -- for the export() tests. */
   static ViewsheetAssemblyAgentController controllerForExport(
      ViewsheetSessionService sessions, VSExportService exportService,
      SecurityEngine securityEngine, inetsoft.web.wiz.script.ScriptImageService imageService)
   {
      return controllerForExport(sessions, exportService, securityEngine, imageService,
                                 mock(VSBookmarkService.class));
   }

   static ViewsheetAssemblyAgentController controllerForExport(
      ViewsheetSessionService sessions, VSExportService exportService,
      SecurityEngine securityEngine, inetsoft.web.wiz.script.ScriptImageService imageService,
      VSBookmarkService vsBookmarkService)
   {
      return new ViewsheetAssemblyAgentController(featureOn(), mock(SheetJoinService.class),
                                          mock(SheetSessionService.class),
                                          sessions,
                                          mock(ViewsheetReadService.class),
                                          mock(ViewsheetEditService.class),
                                          mock(ViewsheetFormatService.class),
                                          imageService,
                                          mock(AssemblyPropertyService.class),
                                          mock(SheetPropertyService.class),
                                          mock(AssemblyHyperlinkService.class),
                                          mock(ChartElementService.class),
                                          mock(ChartRegionPropertyService.class),
                                          mock(ChartTargetLineService.class),
                                          mock(HierarchyDimensionService.class),
                                          mock(AssemblyConditionService.class),
                                          mock(AssemblyHighlightService.class),
                                          mock(DateComparisonService.class),
                                          mock(AssemblyConvertService.class),
                                          mock(SelectionRuntimeService.class),
                                          mock(CalendarDisplayService.class),
                                          mock(InputValueService.class),
                                          mock(AssemblyMaxModeService.class),
                                          mock(SelectionLayoutService.class),
                                          mock(FormTableRowService.class),
                                          mock(FormTableImportService.class),
                                          mock(EmbeddedTableCellService.class),
                                          mock(ColumnOptionService.class),
                                          mock(ParameterCollectionService.class),
                                          mock(ParameterValueService.class),
                                          mock(inetsoft.analytic.composition.ViewsheetService.class),
                                          mock(SheetAgentBroadcastService.class),
                                          mock(SheetOpenService.class),
                                          mock(LayoutSessionService.class),
                                          mock(LayoutReadService.class),
                                          mock(PrintDeviceLayoutPropertyService.class),
                                          mock(LayoutMutationService.class),
                                          mock(LayoutUndoService.class), vsBookmarkService,
                                          exportService, securityEngine,
                                          mock(inetsoft.web.composer.vs.dialog.ViewsheetPropertyDialogService.class), null, null);
   }

   /**
    * Bug #79530: every plugin request carries a wiz-tagged principal, which the real strategy
    * approves for every check, so the engine's own WRITE checks in setSheet never refuse a
    * READ-only user. The save pre-check repeats them on a copy of the principal without the tag.
    */
   @Nested
   @ExtendWith(SaveAuditStubs.class)
   class SaveWritePermission79530 {
      private org.mockito.MockedStatic<XSessionService> sessionService;
      private AssetRepository repo;
      private inetsoft.analytic.composition.ViewsheetService viewsheetService;
      private RuntimeViewsheet rvs;
      private ViewsheetSessionService sessions;
      private SRPrincipal wiz;

      @BeforeEach
      void setUp() {
         sessionService = mockStatic(XSessionService.class);
         sessionService.when(XSessionService::getService).thenReturn(new XSessionService());
         IdentityID id = IdentityID.getIdentityIDFromKey("reader");
         wiz = new SRPrincipal(id, new IdentityID[] {new IdentityID("Everyone", id.orgID)},
                               new String[0], id.orgID, 1L);
         wiz.setProperty("wiz", "true");
         repo = mock(AssetRepository.class);
         viewsheetService = mock(inetsoft.analytic.composition.ViewsheetService.class);
         when(viewsheetService.getAssetRepository()).thenReturn(repo);
         rvs = mock(RuntimeViewsheet.class);
         sessions = mock(ViewsheetSessionService.class);
      }

      @AfterEach
      void tearDown() {
         sessionService.close();
      }

      private ViewsheetAssemblyAgentController controller(AssetEntry current) throws Exception {
         when(rvs.getEntry()).thenReturn(current);
         when(rvs.getID()).thenReturn("rt-vs-79530");
         when(sessions.resolve(eq("tok"), any())).thenReturn(rvs);
         return controllerWith(sessions, viewsheetService, mock(SheetAgentBroadcastService.class));
      }

      private AssetEntry saved(String path) {
         return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null);
      }

      private AssetEntry temp() {
         return new AssetEntry(AssetRepository.TEMPORARY_SCOPE, AssetEntry.Type.VIEWSHEET,
                               "__TEMPORARY__/vs-1", null);
      }

      private void stored(String... paths) throws Exception {
         List<String> list = List.of(paths);
         when(repo.containsEntry(any())).thenAnswer(
            inv -> list.contains(inv.<AssetEntry>getArgument(0).getPath()));
      }

      private void denyWriteOn(Predicate<AssetEntry> target) throws Exception {
         doAnswer(inv -> {
            AssetEntry e = inv.getArgument(1);
            throw new MessageException("Write access denied: " + e.getPath());
         }).when(repo).checkAssetPermission(any(), argThat(target::test),
                                            eq(ResourceAction.WRITE));
      }

      private void verifyNothingWritten() throws Exception {
         verify(viewsheetService, never())
            .setViewsheet(any(), any(), any(), anyBoolean(), anyBoolean());
      }

      @Test
      void overwriteWithoutWriteIsRefusedAndNothingIsWritten() throws Exception {
         stored("D");
         denyWriteOn(e -> e.getPath().equals("D"));
         ViewsheetAssemblyAgentController controller = controller(saved("D"));

         PairingException ex = assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest(null, null), wiz));

         assertTrue(ex.getMessage().contains("Write access denied: D"), ex.getMessage());
         verifyNothingWritten();
      }

      @Test
      void checkRunsOnANonWizCopyThatSkipsTheLoginCheckAndKeepsTheRoles() throws Exception {
         stored("D");
         ViewsheetAssemblyAgentController controller = controller(saved("D"));

         controller.save("tok", new ViewsheetAssemblyAgentController.SaveRequest(null, null), wiz);

         ArgumentCaptor<Principal> checked = ArgumentCaptor.forClass(Principal.class);
         verify(repo).checkAssetPermission(checked.capture(), any(), eq(ResourceAction.WRITE));
         SRPrincipal real = (SRPrincipal) checked.getValue();
         assertFalse(SRPrincipal.isWizPrincipal(real));
         assertTrue(real.isIgnoreLogin());
         assertEquals(wiz.getName(), real.getName());
         assertArrayEquals(wiz.getRoles(), real.getRoles());
         // the original stays tagged, and the write itself still runs as it
         assertTrue(SRPrincipal.isWizPrincipal(wiz));
         verify(viewsheetService).setViewsheet(any(), any(), same(wiz), eq(true), eq(true));
      }

      @Test
      void saveAsIntoAFolderWithoutWriteIsRefused() throws Exception {
         stored("Dir");
         denyWriteOn(e -> e.getPath().equals("Dir"));
         ViewsheetAssemblyAgentController controller = controller(temp());

         PairingException ex = assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest("Dir/New", null), wiz));

         assertTrue(ex.getMessage().contains("Write access denied: Dir"), ex.getMessage());
         verifyNothingWritten();
      }

      @Test
      void saveAsAtTheRootChecksWriteOnTheRoot() throws Exception {
         stored();
         denyWriteOn(AssetEntry::isRoot);
         ViewsheetAssemblyAgentController controller = controller(temp());

         PairingException ex = assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest("New", null), wiz));

         assertTrue(ex.getMessage().contains("Write access denied"), ex.getMessage());
         verifyNothingWritten();
      }

      @Test
      void saveAsIntoAMissingFolderChecksTheNearestAncestorBeforeCreatingAnything()
         throws Exception
      {
         stored("A");
         denyWriteOn(e -> e.getPath().equals("A"));
         // no repletRegistryService is wired in this harness: reaching ensureParentFolder would
         // fail with a different message instead of the engine's denial
         ViewsheetAssemblyAgentController controller = controller(temp());

         PairingException ex = assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest("A/B/New", null), wiz));

         assertTrue(ex.getMessage().contains("Write access denied: A"), ex.getMessage());
         verifyNothingWritten();
      }

      @Test
      void confirmOverwriteOverAnExistingNameWithoutWriteIsRefused() throws Exception {
         stored("Existing");
         denyWriteOn(e -> e.getPath().equals("Existing"));
         when(viewsheetService.isDuplicatedEntry(any(), any())).thenReturn(true);
         ViewsheetAssemblyAgentController controller = controller(temp());

         PairingException ex = assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest("Existing", null, true), wiz));

         assertTrue(ex.getMessage().contains("Write access denied: Existing"), ex.getMessage());
         verifyNothingWritten();
      }

      @Test
      void saveAsWithWriteOnTheParentProceeds() throws Exception {
         stored("Dir");
         ViewsheetAssemblyAgentController controller = controller(temp());

         controller.save("tok", new ViewsheetAssemblyAgentController.SaveRequest("Dir/New", null),
                         wiz);

         verify(viewsheetService).setViewsheet(any(), any(), same(wiz), eq(true), eq(true));
      }

      @Test
      void aNonWizPrincipalIsLeftToTheEnginesOwnChecks() throws Exception {
         stored("D");
         ViewsheetAssemblyAgentController controller = controller(saved("D"));

         controller.save("tok", new ViewsheetAssemblyAgentController.SaveRequest(null, null),
                         TestPrincipals.user("alice", "host-org"));

         verify(repo, never()).checkAssetPermission(any(), any(), any());
      }
   }
}
