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

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.composer.vs.event.CopyVSObjectsEvent;
import inetsoft.web.composer.vs.objects.controller.ClipboardControllerService;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.ComposerGroupService;
import inetsoft.web.composer.vs.objects.controller.GroupingService;
import inetsoft.web.composer.vs.objects.event.AddNewVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.ChangeVSObjectLayerEvent;
import inetsoft.web.composer.vs.objects.event.LockVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.MoveVSObjectEvent;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.web.viewsheet.controller.VSRefreshService;
import inetsoft.web.viewsheet.event.RefreshVSAssemblyEvent;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CurrentSelectionVSAssembly;
import inetsoft.uql.viewsheet.GroupContainerVSAssembly;
import inetsoft.uql.viewsheet.ImageVSAssembly;
import inetsoft.uql.viewsheet.LockableVSAssembly;
import inetsoft.uql.viewsheet.RectangleVSAssembly;
import inetsoft.uql.viewsheet.SelectionListVSAssembly;
import inetsoft.uql.viewsheet.ShapeVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.report.composition.FormTableLens;
import inetsoft.uql.viewsheet.TabVSAssembly;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.web.wiz.viewsheet.model.AssemblyNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import inetsoft.web.wiz.viewsheet.model.ViewsheetModel;
import inetsoft.web.composer.vs.objects.event.MultiMoveVsObjectEvent;
import inetsoft.web.composer.vs.objects.event.ResizeVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.ResizeVSObjectTitleEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.awt.Dimension;
import java.awt.Point;
import java.security.Principal;
import inetsoft.report.composition.WorksheetService;
import inetsoft.util.script.ScriptException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
class ViewsheetEditServiceTest {
   /**
    * Covers only the second half of the move contract — the anchored-line fix-up. This test used to
    * be named "moveDelegatesTheNewPosition…" and was the sole move test, which is how the missing
    * {@code moveObject} call survived: {@code moveObjects} is a fix-up hook that moves nothing, so
    * asserting it alone certified a no-op. The actual move is covered by
    * {@link #moveCallsMoveObjectBecauseMoveObjectsOnlyUpdatesAnchoredLines()}.
    */
   @Test
   void moveAlsoTriggersTheAnchoredLineFixUp() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)));

      service.apply("tok", principal(), edit("move", "Gauge1", 120, 240), "");

      ArgumentCaptor<MultiMoveVsObjectEvent> captor =
         ArgumentCaptor.forClass(MultiMoveVsObjectEvent.class);
      verify(objects).moveObjects(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                  anyString());
      assertEquals("Gauge1", captor.getValue().getEvents()[0].getName());
      assertEquals(120, captor.getValue().getEvents()[0].getxOffset());
      assertEquals(240, captor.getValue().getEvents()[0].getyOffset());
   }

   @Test
   void resizeDelegatesTheNewSize() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)));

      EditRequest request = request("resize", "Gauge1");
      request = new EditRequest(request.op(), request.assembly(), null, null, 300, 150,
                                null, null, null, null, null, null, null, null);
      service.apply("tok", principal(), request, "");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(300, captor.getValue().getWidth());
      assertEquals(150, captor.getValue().getHeight());
   }

   /**
    * Bug #78901: layout re-derives a group container's size from its members, and an embedded
    * viewsheet's from its contents, so {@code resize} on either is refused before anything is
    * written instead of reporting a resize that is thrown away. The real-class version is
    * {@code ViewsheetEditServiceResizeTest}.
    */
   @Test
   void resizeOnAGroupContainerFailsLoudRatherThanSilentlyReverting() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWithRuntime(
         runtimeWith("GroupContainer1", mock(GroupContainerVSAssembly.class)),
         readerReturning(new AssemblyNode("GroupContainer1", "GroupContainer", 20, 380, 300, 220,
                                          0, null, true)), objects);

      Exception thrown = assertThrows(IllegalArgumentException.class, () -> service.apply(
         "tok", principal(), sized("resize", "GroupContainer1", 600, 400), ""));
      assertTrue(thrown.getMessage().contains("GroupContainer1"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("group container"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("member"), thrown.getMessage());
      verifyNoInteractions(objects);
   }

   @Test
   void resizeOnAnEmbeddedViewsheetFailsLoudRatherThanSilentlyReverting() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWithRuntime(
         runtimeWith("Viewsheet1", mock(Viewsheet.class)),
         readerReturning(new AssemblyNode("Viewsheet1", "Viewsheet", 40, 60, 100, 50, 0, null,
                                          true)), objects);

      Exception thrown = assertThrows(IllegalArgumentException.class, () -> service.apply(
         "tok", principal(), sized("resize", "Viewsheet1", 400, 300), ""));
      assertTrue(thrown.getMessage().contains("Viewsheet1"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("embedded viewsheet"), thrown.getMessage());
      verifyNoInteractions(objects);
   }

   /** A rectangle, a tab and a selection container own their size and still resize. */
   @ParameterizedTest
   @ValueSource(strings = { "Rectangle", "Tab", "CurrentSelection" })
   void resizeStillAppliesToAssembliesThatOwnTheirSize(String type) throws Exception {
      VSAssembly assembly = switch(type) {
         case "Rectangle" -> mock(RectangleVSAssembly.class);
         case "Tab" -> mock(TabVSAssembly.class);
         default -> mock(CurrentSelectionVSAssembly.class);
      };
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWithRuntime(runtimeWith("Obj1", assembly),
         readerReturning(new AssemblyNode("Obj1", type, 10, 10, 150, 30, 0, null, true)),
         objects);

      service.apply("tok", principal(), sized("resize", "Obj1", 250, 40), "");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals("Obj1", captor.getValue().getName());
      assertEquals(250, captor.getValue().getWidth());
      assertEquals(40, captor.getValue().getHeight());
   }

   @Test
   void resizeTitleDelegatesTheTitleHeight() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Table1", "Table", 10, 20, 300, 150, 0, null, true)));

      EditRequest request = new EditRequest("resize_title", "Table1", null, null, null, 28,
                                            null, null, null, null, null, null, null, null);
      service.apply("tok", principal(), request, "");

      ArgumentCaptor<ResizeVSObjectTitleEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectTitleEvent.class);
      verify(objects).resizeObjectTitle(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                        anyString());
      assertEquals(28, captor.getValue().getTitleHeight());
   }

   @Test
   void unknownOpFailsLoudNamingTheOp() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("teleport", "Gauge1"), ""));
      assertTrue(thrown.getMessage().contains("teleport"),
                 "the error should name the rejected op, got: " + thrown.getMessage());
   }

   @Test
   void moveWithoutCoordinatesFailsLoudRatherThanMovingToTheOrigin() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("move", "Gauge1"), ""));
      assertTrue(thrown.getMessage().contains("x"));
   }

   @Test
   void removeDelegatesTheAssemblyNameToComposerObjectService() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)));

      service.apply("tok", principal(), request("remove", "Gauge1"), "");

      verify(objects).removeObject(eq("rt1"), eq("Gauge1"), anyString(), any(Principal.class),
                                   any());
   }

   /**
    * Regression for Bug PVA-010: a worksheet-side change made after a chart is already bound
    * (e.g. a ranking/aggregate edit) does not propagate to the chart's render, and nothing under
    * {@code plugin/composer/src/tools} could force a requery scoped to one assembly --
    * {@code refresh_data} is worksheet-scoped only. {@code edit op:"refresh"} must reach
    * {@code VSRefreshService.refreshVsAssembly} (the requery path the Composer UI itself uses
    * when a binding-pane change touches an assembly), not the render-only
    * {@code refreshVsAssemblyView} sibling, which never resets the sandbox or re-executes the
    * query.
    */
   @Test
   void refreshDelegatesToVSRefreshServiceForTheNamedAssembly() throws Exception {
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetEditService service = serviceWithRefresh(readerReturning(
         new AssemblyNode("Chart1", "Chart", 0, 0, 400, 300, 0, null, true)), refreshService);

      service.apply("tok", principal(), request("refresh", "Chart1"), "linkUri1");

      ArgumentCaptor<RefreshVSAssemblyEvent> captor =
         ArgumentCaptor.forClass(RefreshVSAssemblyEvent.class);
      verify(refreshService).refreshVsAssembly(eq("rt1"), captor.capture(), any(),
                                               eq("linkUri1"), any(Principal.class));
      assertEquals("Chart1", captor.getValue().getAssemblyName());
      verify(refreshService, never()).refreshVsAssemblyView(any(), any(), any(), any(), any());
   }

   /**
    * Bug #80147: {@code edit op:"refresh"} reported ok but a data-bound assembly stayed on the
    * pre-change rows after the worksheet source changed. The per-assembly refresh re-executes the
    * assembly, but the sandbox serves its query result from a cache that is discarded only when
    * the runtime's touch timestamp moves past the entry's creation time, and only the whole-sheet
    * refresh advanced it. The timestamps must move, on both the runtime and the sandbox, before
    * the assembly is re-executed, or the re-execution reads the cached stale table.
    */
   @Test
   void refreshAdvancesTheTouchTimestampsBeforeReExecutingTheAssembly() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvs, readerReturning(new AssemblyNode("Chart1", "Chart", 0, 0, 400, 300, 0, null, true)),
         refreshService);
      long before = System.currentTimeMillis();

      service.apply("tok", principal(), request("refresh", "Chart1"), "linkUri1");

      ArgumentCaptor<Long> rvsTs = ArgumentCaptor.forClass(Long.class);
      ArgumentCaptor<Long> boxTs = ArgumentCaptor.forClass(Long.class);
      InOrder order = inOrder(box, rvs, refreshService);
      order.verify(box).lockWrite();
      order.verify(rvs).setTouchTimestamp(rvsTs.capture());
      order.verify(box).setTouchTimestamp(boxTs.capture());
      order.verify(box).unlockWrite();
      order.verify(refreshService).refreshVsAssembly(eq("rt1"), any(), any(), eq("linkUri1"),
                                                     any(Principal.class));
      assertTrue(rvsTs.getValue() >= before, "the runtime timestamp must be advanced to now");
      assertEquals(rvsTs.getValue(), boxTs.getValue());
   }

   /**
    * Bug #80147, selection assemblies: the values a selection list/tree shows are kept in the
    * sandbox's table metadata, which a timestamp bump does not clear, so refreshing the
    * selection must drop the metadata of every table it filters.
    */
   @Test
   void refreshingASelectionDropsTheCachedMetadataOfItsTables() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      Viewsheet vs = mock(Viewsheet.class);
      SelectionListVSAssembly list = mock(SelectionListVSAssembly.class);
      when(list.getTableNames()).thenReturn(List.of("Orders", "Returns"));
      when(vs.getAssembly("List1")).thenReturn(list);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvs, readerReturning(new AssemblyNode("List1", "SelectionList", 0, 0, 100, 100, 0, null,
                                               true)),
         mock(VSRefreshService.class));

      service.apply("tok", principal(), request("refresh", "List1"), "");

      verify(box).resetTableMetaData("Orders");
      verify(box).resetTableMetaData("Returns");
   }

   @Test
   void refreshingAChartLeavesTheSelectionMetadataAlone() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvs, readerReturning(new AssemblyNode("Chart1", "Chart", 0, 0, 400, 300, 0, null, true)),
         mock(VSRefreshService.class));

      service.apply("tok", principal(), request("refresh", "Chart1"), "");

      verify(box, never()).resetTableMetaData(any());
   }

   @Test
   void refreshRequiresAnAssemblyAndFailsLoudWithoutOne() {
      ViewsheetEditService service = serviceWithRefresh(mock(ViewsheetReadService.class),
         mock(VSRefreshService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("refresh", null), ""));
      assertTrue(thrown.getMessage().contains("assembly"));
   }

   /**
    * Regression for bug PSM-004 (fix C): no agent-API endpoint reached the sheet-level
    * {@code /vs/refresh} the Composer UI's own Refresh toolbar button uses -- {@code edit
    * op:"refresh"} only ever reaches the per-assembly {@code refreshVsAssembly}. Asserts
    * {@code refresh_viewsheet} calls the whole-sheet {@code refreshViewsheet} instead, and that
    * it needs no {@code assembly} (a sibling of {@code refresh}, not a synonym).
    */
   @Test
   void refreshViewsheetDelegatesToTheWholeSheetRefresh() throws Exception {
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetEditService service = serviceWithRefresh(mock(ViewsheetReadService.class),
         refreshService);

      service.apply("tok", principal(), request("refresh_viewsheet", null), "linkUri1");

      ArgumentCaptor<VSRefreshEvent> captor = ArgumentCaptor.forClass(VSRefreshEvent.class);
      verify(refreshService).refreshViewsheet(eq("rt1"), captor.capture(), any(Principal.class),
                                              any(), eq("linkUri1"));
      verify(refreshService, never()).refreshVsAssembly(any(), any(), any(), any(), any());
      assertFalse(captor.getValue().confirmed());
   }

   /**
    * Bug #81549: the Layout dropdown only learns the layout list from SetViewsheetInfoCommand, so
    * refresh_viewsheet must push it to the paired browser after the sheet refresh. Sending it
    * through the mutation dispatcher only captured it (it never reached the Composer), so the push
    * must go through the session service's broadcast.
    */
   @Test
   void refreshViewsheetPushesTheViewsheetInfoToThePairedBrowser() throws Exception {
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetSessionService sessions = mutatingSessions();
      ViewsheetEditService service = serviceWithRefresh(sessions, mock(ViewsheetReadService.class),
                                                        refreshService);

      service.apply("tok", principal(), request("refresh_viewsheet", null), "linkUri1");

      InOrder order = inOrder(refreshService, sessions);
      order.verify(refreshService).refreshViewsheet(eq("rt1"), any(VSRefreshEvent.class),
                                                    any(Principal.class), any(), eq("linkUri1"));
      order.verify(sessions).broadcastViewsheetInfo(any(RuntimeViewsheet.class), eq("rt1"),
                                                    any(Principal.class));
   }

   @Test
   void addRequiresATypeAndFailsLoudWithoutOne() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));
      EditRequest request = new EditRequest("add", null, 10, 10, null, null, null, null,
                                            null, null, null, null, null, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
                                      () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("type"));
   }

   @Test
   void addDelegatesTheAssetTypeAndPosition() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects);
      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 111, null);

      service.apply("tok", principal(), request, "");

      ArgumentCaptor<AddNewVSObjectEvent> captor =
         ArgumentCaptor.forClass(AddNewVSObjectEvent.class);
      verify(objects).addNewObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(111, captor.getValue().getType());
      assertEquals(40, captor.getValue().getxOffset());
   }

   /**
    * Regression for Bug PVA-004: {@code edit op:"add"} used to silently drop a caller-supplied
    * {@code assembly} name -- {@code addNewObject} always auto-names the new assembly, and
    * nothing chained a rename afterward. With {@code addNewObject} now returning the new
    * assembly's name, {@code add} must chain a rename through
    * {@code VSObjectPropertyService.editObjectProperty} when {@code assembly} is supplied.
    */
   @Test
   void addWithAssemblyNameRenamesTheNewObject() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenReturn("Chart1");

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly assembly = mock(VSAssembly.class);
      VSAssemblyInfo info = mock(VSAssemblyInfo.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Chart1")).thenReturn(assembly);
      when(assembly.getVSAssemblyInfo()).thenReturn(info);

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      when(propertyService.editObjectProperty(any(), any(), anyString(), anyString(), anyString(),
                                              any(Principal.class), any(), eq(true), any()))
         .thenReturn(true);
      EditRequest request = new EditRequest("add", "MyChart", 40, 60, null, null, null, null,
                                            null, null, null, null, 1000, null);
      service.apply("tok", principal(), request, "linkUri1");

      verify(propertyService).editObjectProperty(eq(rvs), eq(info), eq("Chart1"), eq("MyChart"),
                                                 eq("linkUri1"), any(Principal.class), any(),
                                                 eq(true), isNull());
      verify(objects, never()).resizeObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   /**
    * Bug #77044 (1): {@code add} naming the new assembly after an existing one must fail loud
    * before {@code addNewObject} -- no orphan auto-named assembly, no resize of the other one.
    */
   @Test
   void addWithACollidingAssemblyNameFailsBeforeCreatingAnything() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.containsAssembly("Collide2")).thenReturn(true);

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      EditRequest request = new EditRequest("add", "Collide2", 40, 60, 222, 77, null, null,
                                            null, null, null, null, 111, null);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().contains("Collide2"), thrown.getMessage());
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
      verify(objects, never()).resizeObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
      verifyNoInteractions(propertyService);
   }

   /**
    * Regression for Bug PVA-004: with {@code width}/{@code height} supplied, {@code add} must
    * chain a resize on the newly-created assembly -- seeded from the position {@code add()}
    * itself already placed the assembly at ({@code request.x()}/{@code request.y()}), not left
    * unset, which would silently teleport it to 0,0 (the same pitfall {@code resize()}'s own
    * wrapper already guards against).
    */
   @Test
   void addWithSizeResizesTheNewObjectSeedingItsOwnPosition() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenReturn("Chart1");

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, 900, 600, null, null,
                                            null, null, null, null, 1000, null);
      service.apply("tok", principal(), request, "linkUri1");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   eq("linkUri1"));
      assertEquals("Chart1", captor.getValue().getName());
      assertEquals(900, captor.getValue().getWidth());
      assertEquals(600, captor.getValue().getHeight());
      assertEquals(40, captor.getValue().getxOffset());
      assertEquals(60, captor.getValue().getyOffset());
   }

   /**
    * A plain {@code add} with no name/size hints must stay a single mutate/undo step -- no
    * rename, no resize -- so the fix for PVA-004 does not change behavior for the common case.
    */
   @Test
   void addWithoutAssemblyOrSizeDoesNotRenameOrResize() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenReturn("Chart1");

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 1000, null);
      service.apply("tok", principal(), request, "");

      verify(objects, never()).resizeObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
      verifyNoInteractions(propertyService);
   }

   /**
    * Mirrors {@code resize()}'s own "both or neither" contract: a partial size on {@code add}
    * must fail loud rather than be silently ignored or clamped.
    */
   @Test
   void addWithOnlyWidthFailsLoudRatherThanIgnoringIt() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));
      EditRequest request = new EditRequest("add", null, 40, 60, 900, null, null, null,
                                            null, null, null, null, 1000, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("height"));
   }

   /**
    * Regression for Bug #76928: {@code edit op:"add", type:200} (an embedded/reference viewsheet
    * -- the same type the Composer's own asset-tree "drag a viewsheet onto another viewsheet's
    * canvas" gesture creates) requires {@code path} naming the existing viewsheet asset to embed.
    * This agent surface used to have no way to supply that entry at all, so every {@code type:200}
    * attempt was refused client-side by the plugin's own type whitelist before it ever reached
    * here.
    */
   @Test
   void addViewsheetTypeRequiresAPathAndFailsLoudWithoutOne() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));
      EditRequest request = new EditRequest("add", null, 10, 10, null, null, null, null,
                                            null, null, null, null, 200, null, null, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
                                      () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("path"));
   }

   @Test
   void addViewsheetTypeResolvesPathToAPermissionCheckedEntryAndSetsItOnTheEvent()
      throws Exception
   {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));

      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Sample Dashboards/Sales Summary", null);
      service.apply("tok", principal(), request, "");

      ArgumentCaptor<AddNewVSObjectEvent> captor =
         ArgumentCaptor.forClass(AddNewVSObjectEvent.class);
      verify(objects).addNewObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(200, captor.getValue().getType());
      assertNotNull(captor.getValue().getEntry());
      assertEquals("Sample Dashboards/Sales Summary", captor.getValue().getEntry().getPath());
      assertEquals(AssetRepository.GLOBAL_SCOPE, captor.getValue().getEntry().getScope());
   }

   @Test
   void addViewsheetTypeWithUserScopeResolvesAUserOwnedEntry() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));

      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "My Reports/Draft", "user");
      service.apply("tok", principal(), request, "");

      ArgumentCaptor<AddNewVSObjectEvent> captor =
         ArgumentCaptor.forClass(AddNewVSObjectEvent.class);
      verify(objects).addNewObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(AssetRepository.USER_SCOPE, captor.getValue().getEntry().getScope());
   }

   /**
    * Bug #78192 (S5): addNewObject returns null for an embedded viewsheet, which used to skip the
    * rename/resize blocks entirely.
    */
   @Test
   void addViewsheetTypeHonorsAssemblyNameAndSize() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly embedded = mock(VSAssembly.class);
      VSAssemblyInfo info = mock(VSAssemblyInfo.class);
      java.util.concurrent.atomic.AtomicBoolean added =
         new java.util.concurrent.atomic.AtomicBoolean();
      when(rvs.getViewsheet()).thenReturn(vs);
      when(embedded.getVSAssemblyInfo()).thenReturn(info);
      when(vs.getAssembly("Viewsheet1")).thenAnswer(i -> added.get() ? embedded : null);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenAnswer(i -> {
            added.set(true);
            return null;
         });
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      when(propertyService.editObjectProperty(any(), any(), anyString(), anyString(), anyString(),
                                              any(Principal.class), any(), eq(true), any()))
         .thenReturn(true);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      EditRequest request = new EditRequest("add", "MyEmbed", 40, 60, 400, 300, null, null,
                                            null, null, null, null, 200, null,
                                            "Sample Dashboards/Sales Summary", null);
      assertEquals("MyEmbed", service.apply("tok", principal(), request, "").assembly());

      verify(propertyService).editObjectProperty(eq(rvs), eq(info), eq("Viewsheet1"),
                                                 eq("MyEmbed"), anyString(), any(Principal.class),
                                                 any(), eq(true), isNull());
      ArgumentCaptor<ResizeVSObjectEvent> resize =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), resize.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals("MyEmbed", resize.getValue().getName());
      assertEquals(400, resize.getValue().getWidth());
      assertEquals(300, resize.getValue().getHeight());
   }

   /** Bug #78192 r1: with no 'assembly' requested, add reports the generated embed name. */
   @Test
   void addViewsheetTypeReportsTheGeneratedNameWhenNoneIsRequested() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly embedded = mock(VSAssembly.class);
      java.util.concurrent.atomic.AtomicBoolean added =
         new java.util.concurrent.atomic.AtomicBoolean();
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Viewsheet1")).thenAnswer(i -> added.get() ? embedded : null);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenAnswer(i -> {
            added.set(true);
            return null;
         });
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Sample Dashboards/Sales Summary", null);

      assertEquals("Viewsheet1", service.apply("tok", principal(), request, "").assembly());
   }

   @Test
   void addFailsLoudWhenTheRenameIsRefused() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      when(objects.addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString()))
         .thenReturn("Chart1");
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly assembly = mock(VSAssembly.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Chart1")).thenReturn(assembly);
      when(assembly.getVSAssemblyInfo()).thenReturn(mock(VSAssemblyInfo.class));

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      when(propertyService.editObjectProperty(any(), any(), anyString(), anyString(), anyString(),
                                              any(Principal.class), any(), eq(true), any()))
         .thenReturn(false);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      EditRequest request = new EditRequest("add", "Bad*Name", 40, 60, 222, 77, null, null,
                                            null, null, null, null, 111, null);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().contains("Bad*Name"), thrown.getMessage());
      verify(objects, never()).resizeObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   /** Bug #78192 (S6): "private"/""/garbage must be refused, never resolved to global. */
   @ParameterizedTest
   @ValueSource(strings = {"private", "bogus", ""})
   void addViewsheetTypeRefusesAnUnknownScope(String scope) throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Sample Dashboards/Sales Summary", scope);
      Exception thrown = assertThrows(Exception.class,
         () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().contains("scope"), thrown.getMessage());
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   @ParameterizedTest
   @ValueSource(strings = {"User ", "USER", " user"})
   void addViewsheetTypeNormalizesTheScopeToUser(String scope) throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "My Reports/Draft", scope);
      service.apply("tok", principal(), request, "");

      ArgumentCaptor<AddNewVSObjectEvent> captor =
         ArgumentCaptor.forClass(AddNewVSObjectEvent.class);
      verify(objects).addNewObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(AssetRepository.USER_SCOPE, captor.getValue().getEntry().getScope());
   }

   /** Bug #78192 (S7): mirrors ClipboardControllerService's paste-time "Cannot use self". */
   @Test
   void addViewsheetTypeRefusesEmbeddingTheHostItself() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(mock(Viewsheet.class));
      inetsoft.sree.security.IdentityID uname =
         inetsoft.sree.security.IdentityID.getIdentityIDFromKey(principal().getName());
      when(rvs.getEntry()).thenReturn(new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "Folder/Host", null, uname.orgID));
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Folder/Host", null);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().toLowerCase().contains("self"), thrown.getMessage());
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   @Test
   void addViewsheetTypeFailsLoudWhenThePathDoesNotResolve() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      AssetRepository rep = mock(AssetRepository.class);
      when(rvs.getAssetRepository()).thenReturn(rep);
      when(rep.getSheet(any(AssetEntry.class), any(Principal.class), eq(true),
                        eq(AssetContent.ALL), eq(false)))
         .thenReturn(null);

      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Nonexistent/Path", null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("Nonexistent/Path"));
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   /**
    * A caret in {@code path} would corrupt the orgID recovered on a later round-trip through
    * {@code AssetEntry.createAssetEntry(identifier)} -- see {@code WizUtil#requireNoCaret}'s own
    * javadoc for the mechanism. Refused before any repository lookup, so it never reaches
    * {@code addNewObject}.
    */
   @Test
   void addViewsheetTypeRejectsACaretInThePath() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, mock(VSObjectPropertyService.class));

      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null, 200, null,
                                            "Sample^Dashboards/Sales Summary", null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("'^'"));
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   /** Bug #77044 (1): {@code rename} onto an existing name fails loud, naming both assemblies. */
   @Test
   void renameOntoAnExistingAssemblyNameFailsLoudWithoutEditing() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly assembly = mock(VSAssembly.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Collide1")).thenReturn(assembly);
      when(vs.containsAssembly("Collide2")).thenReturn(true);

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs,
         readerReturning(new AssemblyNode("Collide1", "Text", 0, 0, 10, 10, 0, null, true)),
         mock(ComposerObjectService.class), propertyService);

      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), new EditRequest("rename", "Collide1", null, null, null, null, null, null, null, null,
                          null, "Collide2", null, null, null, null), ""));

      assertTrue(thrown.getMessage().contains("Collide1")
                 && thrown.getMessage().contains("'Collide2' already exists"),
                 thrown.getMessage());
      verifyNoInteractions(propertyService);
   }

   /** Bug #78655: rename enforces the Composer assembly-name rule before touching anything. */
   @Test
   void renameToAnInvalidAssemblyNameFailsLoudWithoutEditing() throws Exception {
      for(String bad : new String[] { "1Chart", "a/b" }) {
         RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
         VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
         ViewsheetEditService service = serviceWithRuntime(rvs,
            readerReturning(new AssemblyNode("Chart1", "Chart", 0, 0, 10, 10, 0, null, true)),
            mock(ComposerObjectService.class), propertyService);

         IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
            () -> service.apply("tok", principal(), new EditRequest("rename", "Chart1", null,
               null, null, null, null, null, null, null, null, bad, null, null, null, null), ""));

         assertTrue(thrown.getMessage().contains("\"" + bad + "\"")
                    && thrown.getMessage().contains("not a valid assembly name"),
                    thrown.getMessage());
         verifyNoInteractions(propertyService);
      }
   }

   /** Bug #78655: a name such as {@code Sales Chart!} is valid in the Composer and must pass. */
   @Test
   void renameToAValidAssemblyNameWithPunctuationIsAccepted() throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly assembly = mock(VSAssembly.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Chart1")).thenReturn(assembly);

      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs,
         readerReturning(new AssemblyNode("Chart1", "Chart", 0, 0, 10, 10, 0, null, true)),
         mock(ComposerObjectService.class), propertyService);

      service.apply("tok", principal(), new EditRequest("rename", "Chart1", null, null, null,
         null, null, null, null, null, null, "Sales Chart!", null, null, null, null), "");

      verify(propertyService).editObjectProperty(any(), any(), eq("Chart1"),
         eq("Sales Chart!"), anyString(), any(Principal.class), any());
   }

   /** Bug #78655: add with an invalid {@code assembly} name fails before creating anything. */
   @Test
   void addWithAnInvalidAssemblyNameFailsBeforeCreatingAnything() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
      ViewsheetEditService service = serviceWithRuntime(rvs, mock(ViewsheetReadService.class),
         objects, propertyService);

      EditRequest request = new EditRequest("add", "2bad", 40, 60, 222, 77, null, null,
                                            null, null, null, null, 111, null);
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().contains("2bad"), thrown.getMessage());
      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
      verifyNoInteractions(propertyService);
   }

   @Test
   void renameRequiresANewNameAndFailsLoudWithoutOne() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("rename", "Gauge1"), ""));
      assertTrue(thrown.getMessage().contains("newName"));
   }

   @Test
   void copyDelegatesTheAssemblyNames() throws Exception {
      ClipboardControllerService clipboard = mock(ClipboardControllerService.class);
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), clipboard);
      EditRequest request = new EditRequest("copy", null, null, null, null, null, null, null,
                                            null, null, List.of("Gauge1", "Text1"), null,
                                            null, null);

      service.apply("tok", principal(), request, "");

      ArgumentCaptor<CopyVSObjectsEvent> captor =
         ArgumentCaptor.forClass(CopyVSObjectsEvent.class);
      verify(clipboard).copyOrCut(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                  anyString());
      assertArrayEquals(new String[]{ "Gauge1", "Text1" }, captor.getValue().getObjects());
   }

   @Test
   void pasteDelegatesTheTargetPosition() throws Exception {
      ClipboardControllerService clipboard = mock(ClipboardControllerService.class);
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), clipboard);

      service.apply("tok", principal(), edit("paste", null, 15, 25), "");

      verify(clipboard).pasteObject(eq("rt1"), eq(15), eq(25), any(Principal.class), any(),
                                    anyString());
   }

   @Test
   void alignLeftMovesEveryAssemblyToTheLeftmostEdge() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 50, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Text", 20, 60, 100, 20, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("align", List.of("A", "B"), "left"), "");

      MoveVSObjectEvent[] moves = capturedMoves(objects);
      assertEquals(2, moves.length);
      assertEquals(20, moves[0].getxOffset());
      assertEquals(20, moves[1].getxOffset());
      assertEquals(10, moves[0].getyOffset(), "align left must not change y");
   }

   @Test
   void alignRightUsesTheRightmostEdgeAndAccountsForWidth() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 50, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Text", 20, 60, 40, 20, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("align", List.of("A", "B"), "right"), "");

      MoveVSObjectEvent[] moves = capturedMoves(objects);
      assertEquals(50, moves[0].getxOffset(), "A already ends at the rightmost edge 150");
      assertEquals(110, moves[1].getxOffset(), "B must end at 150, so x = 150 - 40");
   }

   @Test
   void alignCenterCentersEveryAssemblyOnTheSetsHorizontalMidpoint() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 40, 40, 200, 60, 0, null, true),
         new AssemblyNode("B", "Text", 100, 160, 80, 120, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("align", List.of("A", "B"), "center"), "");

      MoveVSObjectEvent[] moves = capturedMoves(objects);
      assertEquals(40, moves[0].getxOffset(), "A spans the whole set so it stays put");
      assertEquals(100, moves[1].getxOffset(), "B centred on x = 140");
      assertEquals(160, moves[1].getyOffset(), "align center must not change y");
   }

   @Test
   void alignMiddleCentersEveryAssemblyOnTheSetsVerticalMidpoint() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 40, 40, 200, 60, 0, null, true),
         new AssemblyNode("B", "Text", 100, 160, 80, 120, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("align", List.of("A", "B"), "Middle"), "");

      MoveVSObjectEvent[] moves = capturedMoves(objects);
      assertEquals(130, moves[0].getyOffset(), "set spans y 40..280, midpoint 160, A is 60 high");
      assertEquals(100, moves[1].getyOffset(), "B is 120 high so y = 160 - 60");
      assertEquals(40, moves[0].getxOffset(), "align middle must not change x");
   }

   @Test
   void resizeToMaxWidthGivesEveryAssemblyTheWidestWidthAndKeepsPositions() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 40, 40, 200, 60, 0, null, true),
         new AssemblyNode("B", "Text", 100, 160, 80, 120, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("resize_to", List.of("A", "B"), "max_width"), "");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects, times(1)).resizeObject(eq("rt1"), captor.capture(),
                                             any(Principal.class), any(), anyString());
      ResizeVSObjectEvent event = captor.getValue();
      assertEquals("B", event.getName(), "A already has the widest width");
      assertEquals(200, event.getWidth());
      assertEquals(120, event.getHeight(), "height unchanged");
      assertEquals(100, event.getxOffset());
      assertEquals(160, event.getyOffset());
   }

   @Test
   void resizeToMinHeightShrinksTheTallerAssemblies() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 40, 40, 200, 60, 0, null, true),
         new AssemblyNode("B", "Text", 100, 160, 80, 120, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), arrange("resize_to", List.of("A", "B"), "min_height"), "");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals("B", captor.getValue().getName());
      assertEquals(60, captor.getValue().getHeight());
      assertEquals(80, captor.getValue().getWidth());
   }

   @Test
   void resizeToRejectsAnUnknownAxis() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(),
                             arrange("resize_to", List.of("A", "B"), "widest"), ""));
      assertTrue(thrown.getMessage().contains("widest"));
      assertTrue(thrown.getMessage().contains("max_width"));
   }

   @Test
   void distributeHorizontallySpreadsTheMiddleAssembliesEvenly() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 0, 0, 10, 10, 0, null, true),
         new AssemblyNode("B", "Text", 5, 0, 10, 10, 0, null, true),
         new AssemblyNode("C", "Text", 100, 0, 10, 10, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(),
                    arrange("distribute", List.of("A", "B", "C"), "horizontal"), "");

      MoveVSObjectEvent[] moves = capturedMoves(objects);
      assertEquals(0, moves[0].getxOffset(), "the first assembly anchors");
      assertEquals(50, moves[1].getxOffset(), "the middle one sits halfway");
      assertEquals(100, moves[2].getxOffset(), "the last assembly anchors");
   }

   /**
    * Distribute must equalize the GAPS, not the left edges. Spreading positions evenly looks right
    * only when every assembly is the same width; with mixed widths the visible spacing comes out
    * uneven, which is neither what Composer's distribute does nor what "distribute horizontally"
    * means to anyone asking for it.
    *
    * <p>Widths 100, 300, 100 across 0..600: edges-even would put the middle at 250 (gaps of 150
    * and 50). Gap-even puts it at 200, for equal gaps of 100.
    */
   @Test
   void distributeEqualizesTheGapsNotTheEdges() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("A", "Text", 0, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Text", 250, 10, 300, 20, 0, null, true),
         new AssemblyNode("C", "Text", 600, 10, 100, 20, 0, null, true)));

      service.apply("tok", principal(),
                    arrange("distribute", List.of("A", "B", "C"), "horizontal"), "");

      ArgumentCaptor<MoveVSObjectEvent> captor = ArgumentCaptor.forClass(MoveVSObjectEvent.class);
      verify(objects, times(3)).moveObject(eq("rt1"), captor.capture(), any(Principal.class),
                                           any(), anyString());
      Map<String, Integer> byName = new java.util.HashMap<>();

      for(MoveVSObjectEvent move : captor.getAllValues()) {
         byName.put(move.getName(), move.getxOffset());
      }

      assertEquals(0, byName.get("A"), "the first assembly anchors the range");
      assertEquals(600, byName.get("C"), "the last assembly anchors the range");
      assertEquals(200, byName.get("B"),
                   "equal gaps put B at 200 (gap 100 either side); 250 would be edge-even");
   }

   /** Nothing stopped an agent parking an assembly off-canvas where the user cannot select it. */
   @Test
   void moveRejectsNegativeCoordinatesRatherThanHidingTheAssembly() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class),
                                                 readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), edit("move", "Gauge1", -50, 20), ""));

      assertTrue(thrown.getMessage().contains("-50"), thrown.getMessage());
   }

   /**
    * {@code container} was in the tool schema and in {@code EditRequest}, and nothing read it:
    * {@code moveFromContainer} builds the event from name/x/y and lets the Composer infer the
    * parent. So an agent could name the wrong container, or one the assembly is not in, and get
    * {@code ok: true} — the accepted-and-ignored shape CLAUDE.md calls out by name.
    */
   @Test
   void moveFromContainerRefusesAContainerTheAssemblyIsNotIn() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class),
                                                 readerReturning(
         new AssemblyNode("Text1", "Text", 10, 10, 100, 20, 0, "Group1", true)));
      EditRequest request = new EditRequest("move_from_container", "Text1", 20, 30, null, null,
                                            null, null, null, "SomeOtherGroup", null, null,
                                            null, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
                                      () -> service.apply("tok", principal(), request, ""));

      assertTrue(thrown.getMessage().contains("SomeOtherGroup"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("Group1"),
                 "the message must name the container it is actually in, got: " +
                 thrown.getMessage());
   }

   /** Naming the right container is accepted, so the parameter is worth passing. */
   @Test
   void moveFromContainerAcceptsTheContainerTheAssemblyIsActuallyIn() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, movingOutOf("Group1"));
      EditRequest request = new EditRequest("move_from_container", "Text1", 20, 30, null, null,
                                            null, null, null, "Group1", null, null, null, null);

      service.apply("tok", principal(), request, "");

      verify(objects).moveFromContainer(eq("rt1"), any(), any(Principal.class), any(),
                                        anyString());
   }

   // ------------------------------------------------------------------------------------------
   /** The model before the move (in the container) and after (out of it), one read each. */
   private static ViewsheetReadService movingOutOf(String container) {
      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      AssemblyNode in = new AssemblyNode("Text1", "Text", 30, 30, 100, 20, 0, container, true);
      AssemblyNode out = new AssemblyNode("Text1", "Text", 20, 400, 100, 20, 0, null, true);
      when(reader.read(any())).thenReturn(new ViewsheetModel("vs", List.of(in)),
                                          new ViewsheetModel("vs", List.of(out)));
      return reader;
   }

   private static EditRequest moveOut(String assembly, int x, int y) {
      return new EditRequest("move_from_container", assembly, x, y, null, null, null, null, null,
                             null, null, null, null, null);
   }

   /**
    * Bug #79913: a point inside a Selection Container's rectangle is "dropped back in" -- the
    * Composer service returns without removing it, and the call used to report "Applied".
    */
   @Test
   void moveFromContainerWithAPointInsideASelectionContainerFailsLoudNamingTheCause() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("CurrentSelection1", "CurrentSelection", 20, 20, 200, 120, 0, null, true),
         new AssemblyNode("Text1", "Text", 30, 30, 100, 20, 0, "CurrentSelection1", true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), moveOut("Text1", 40, 60), ""));

      assertTrue(thrown.getMessage().contains("CurrentSelection1"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("(40, 60)"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("inside"), thrown.getMessage());
   }

   @Test
   void moveFromContainerWithAPointOutsideTheContainerSucceeds() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, movingOutOf("CurrentSelection1"));

      service.apply("tok", principal(), moveOut("Text1", 20, 400), "");

      verify(objects).moveFromContainer(eq("rt1"), any(), any(Principal.class), any(),
                                        anyString());
   }

   /** The Composer service returns silently for an assembly in no container (omitted 'container'). */
   @Test
   void moveFromContainerOnAnAssemblyInNoContainerFailsLoudInsteadOfApplied() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Text1", "Text", 10, 10, 100, 20, 0, null, true)));

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), moveOut("Text1", 20, 30), ""));

      assertTrue(thrown.getMessage().contains("not in any container"), thrown.getMessage());
      verifyNoInteractions(objects);
   }

   /**
    * A Group container's inside point legitimately repositions the child within the group, so it
    * is not refused -- but it is reported as a warning, never as having left the group.
    */
   @Test
   void moveFromContainerInsideAGroupRepositionsAndWarnsInsteadOfFailing() throws Exception {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Group1", "GroupContainer", 20, 20, 200, 120, 0, null, true),
         new AssemblyNode("Text1", "Text", 30, 30, 100, 20, 0, "Group1", true));
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      CapturingCommandDispatcher dispatcher = mock(CapturingCommandDispatcher.class);
      doAnswer(invocation -> {
         ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
         mutation.run(null, "rt1", dispatcher);
         return null;
      }).when(sessions).mutate(anyString(), any(Principal.class), any());
      doAnswer(invocation -> {
         ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
         mutation.run(null, "rt1", dispatcher);
         return null;
      }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      ViewsheetEditService service = new ViewsheetEditService(
         sessions, objects, mock(ClipboardControllerService.class),
         mock(VSObjectPropertyService.class), reader, mock(ComposerGroupService.class),
         mock(GroupingService.class), mock(VSRefreshService.class),
         mock(CoreLifecycleService.class));

      service.apply("tok", principal(), moveOut("Text1", 40, 60), "");

      ArgumentCaptor<inetsoft.web.viewsheet.command.MessageCommand> captor =
         ArgumentCaptor.forClass(inetsoft.web.viewsheet.command.MessageCommand.class);
      verify(dispatcher).sendCommand(eq("Text1"), captor.capture());
      assertTrue(captor.getValue().getMessage().contains("still in Group 'Group1'"));
   }

   // Regression tests for VAR-001 (Redmine #76629): move/resize/resize_title/move_from_container
   // never checked LockableVSAssembly.islocked(), unlike align/distribute (see
   // alignExcludesALockedAssemblyFromBothTheMovedSetAndTheReferenceEdge below) -- a locked
   // Image/Shape could still be dragged or resized through the agent path even though the
   // Composer UI itself never offers drag handles for a locked object.
   // ------------------------------------------------------------------------------------------

   @Test
   void moveOnALockedAssemblyFailsLoudRatherThanMovingIt() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = lockedRuntimeWith("Rect1");
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, null, true)), objects);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), edit("move", "Rect1", 50, 60), ""));
      assertTrue(thrown.getMessage().contains("Rect1"));
      assertTrue(thrown.getMessage().contains("locked"), thrown.getMessage());
      verifyNoInteractions(objects);
   }

   @Test
   void resizeOnALockedAssemblyFailsLoudRatherThanResizingIt() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = lockedRuntimeWith("Rect1");
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, null, true)), objects);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), sized("resize", "Rect1", 200, 100), ""));
      assertTrue(thrown.getMessage().contains("Rect1"));
      verifyNoInteractions(objects);
   }

   @Test
   void moveFromContainerOnALockedAssemblyFailsLoudRatherThanMovingIt() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = lockedRuntimeWith("Rect1");
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, "Group1", true)), objects);
      EditRequest request = new EditRequest("move_from_container", "Rect1", 20, 30, null, null,
                                            null, null, null, null, null, null, null, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("Rect1"));
      verifyNoInteractions(objects);
   }

   /**
    * resize_title's own requireTitled() already refuses every Lockable type (Image/Shape are
    * never TitledVSAssembly -- see requireTitled's Javadoc), so no real assembly can be both
    * titled and locked. This test forces that combination onto a mock purely to exercise the
    * requireUnlocked() call resize_title() shares with the other three ops, per the fix
    * proposal's instruction that all four sites get the same guard -- it documents
    * defense-in-depth, not a case reachable through any current VSAssembly subtype.
    */
   @Test
   void resizeTitleOnALockedAssemblyFailsLoud() {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ChartVSAssembly locked = mock(ChartVSAssembly.class,
                                    withSettings().extraInterfaces(LockableVSAssembly.class));
      when(((LockableVSAssembly) locked).islocked()).thenReturn(true);
      RuntimeViewsheet rvs = runtimeWith("Chart1", locked);
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true)), objects);
      EditRequest request = new EditRequest("resize_title", "Chart1", null, null, null, 40, null,
                                            null, null, null, null, null, null, null);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("Chart1"));
      verifyNoInteractions(objects);
   }

   /** Locking is not permanent -- an unlocked Shape still goes through the drag-family ops. */
   @ParameterizedTest
   @ValueSource(strings = { "move", "resize", "move_from_container" })
   void unlockingAnAssemblyAllowsDragFamilyOpsAgain(String op) throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ShapeVSAssembly unlocked = mock(ShapeVSAssembly.class);
      when(unlocked.islocked()).thenReturn(false);
      RuntimeViewsheet rvs = runtimeWith("Rect1", unlocked);
      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      when(reader.read(any())).thenReturn(
         new ViewsheetModel("vs", List.of(
            new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, "Group1", true))),
         new ViewsheetModel("vs", List.of(
            new AssemblyNode("Rect1", "Rectangle", 20, 30, 80, 40, 0, null, true))));
      ViewsheetEditService service = serviceWithRuntime(rvs, reader, objects);

      EditRequest request = "move".equals(op) ? edit("move", "Rect1", 50, 60)
         : "resize".equals(op) ? sized("resize", "Rect1", 200, 100)
         : new EditRequest("move_from_container", "Rect1", 20, 30, null, null, null, null, null,
                           null, null, null, null, null);

      assertDoesNotThrow(() -> service.apply("tok", principal(), request, ""));
   }

   /** A type with no lock concept at all (Text) is unaffected by the new guard. */
   @Test
   void moveOnANonLockableAssemblyStillWorksRegardlessOfLockChecks() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = runtimeWith("Text1", mock(TextVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Text1", "Text", 140, 440, 100, 20, 0, null, true)), objects);

      service.apply("tok", principal(), edit("move", "Text1", 50, 60), "");

      verify(objects).moveObject(eq("rt1"), any(), any(Principal.class), any(), anyString());
   }

   private static RuntimeViewsheet lockedRuntimeWith(String name) {
      ShapeVSAssembly locked = mock(ShapeVSAssembly.class);
      when(locked.islocked()).thenReturn(true);
      return runtimeWith(name, locked);
   }

   @Test
   void alignRejectsAnUnknownAxis() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(),
                             arrange("align", List.of("A", "B"), "sideways"), ""));
      assertTrue(thrown.getMessage().contains("sideways"));
   }

   @Test
   void alignRejectsFewerThanTwoAssemblies() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), arrange("align", List.of("A"), "left"), ""));
      assertTrue(thrown.getMessage().contains("assemblies"));
   }

   @Test
   void alignNamesTheUnknownAssemblyRatherThanSkippingIt() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 0, 0, 10, 10, 0, null, true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      Exception thrown = assertThrows(
         Exception.class,
         () -> service.apply("tok", principal(), arrange("align", List.of("A", "Ghost"), "left"), ""));
      assertTrue(thrown.getMessage().contains("Ghost"));
   }

   @Test
   void setZIndexDelegatesTheLayerChange() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)));
      EditRequest request = new EditRequest("set_z_index", "Gauge1", null, null, null, null,
                                            7, null, null, null, null, null, null, null);

      service.apply("tok", principal(), request, "");

      ArgumentCaptor<ChangeVSObjectLayerEvent> captor =
         ArgumentCaptor.forClass(ChangeVSObjectLayerEvent.class);
      verify(objects).changeZIndex(eq("rt1"), captor.capture(), any(Principal.class), any());
      assertEquals(7, captor.getValue().getzIndex());
   }

   @Test
   void setLockDelegatesTheLockState() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, null, true)));
      EditRequest request = new EditRequest("set_lock", "Rect1", null, null, null, null,
                                            null, null, Boolean.TRUE, null, null, null,
                                            null, null);

      service.apply("tok", principal(), request, "");

      ArgumentCaptor<LockVSObjectEvent> captor = ArgumentCaptor.forClass(LockVSObjectEvent.class);
      verify(objects).changeLockState(eq("rt1"), captor.capture(), any(Principal.class), any());
      assertTrue(captor.getValue().isLocked());
   }

   /**
    * {@code ComposerObjectService.changeLockState} tests {@code instanceof ImageVSAssembly} /
    * {@code instanceof ShapeVSAssembly} with no {@code else} branch -- a Chart (or Table,
    * Crosstab, Text, Gauge, CalcTable, ...) fell through both checks, so the lock write was
    * silently dropped while set_lock still reported success.
    */
   @Test
   void setLockOnANonLockableAssemblyFailsLoud() {
      RuntimeViewsheet rvs = runtimeWith("Chart1", mock(ChartVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true)));

      EditRequest request = new EditRequest("set_lock", "Chart1", null, null, null, null, null,
                                            null, Boolean.TRUE, null, null, null, null, null);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("Chart1"));
   }

   /** An Image assembly -- one of the two lockable types -- still goes through. */
   @Test
   void setLockStillWorksOnAnImageAssembly() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = runtimeWith("Image1", mock(ImageVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Image1", "Image", 10, 10, 80, 40, 0, null, true)), objects);

      EditRequest request = new EditRequest("set_lock", "Image1", null, null, null, null, null,
                                            null, Boolean.TRUE, null, null, null, null, null);
      service.apply("tok", principal(), request, "");

      verify(objects).changeLockState(eq("rt1"), any(), any(Principal.class), any());
   }

   /** A Shape assembly -- the other lockable type -- still goes through. */
   @Test
   void setLockStillWorksOnAShapeAssembly() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = runtimeWith("Rect1", mock(ShapeVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Rect1", "Rectangle", 10, 10, 80, 40, 0, null, true)), objects);

      EditRequest request = new EditRequest("set_lock", "Rect1", null, null, null, null, null,
                                            null, Boolean.TRUE, null, null, null, null, null);
      service.apply("tok", principal(), request, "");

      verify(objects).changeLockState(eq("rt1"), any(), any(Principal.class), any());
   }

   /**
    * Mirrors composer-toolbar.component.ts's layoutAlign, which filters {@code locked === true}
    * assemblies out BEFORE computing the reference edge from what's left -- so a locked assembly
    * is excluded from the moved set AND cannot skew where the unlocked ones land, even though its
    * own position (x=5) would otherwise be the leftmost edge.
    */
   @Test
   void alignExcludesALockedAssemblyFromBothTheMovedSetAndTheReferenceEdge() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 50, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Rectangle", 5, 60, 100, 20, 0, null, true),
         new AssemblyNode("C", "Text", 20, 110, 100, 20, 0, null, true));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly a = mock(TextVSAssembly.class);
      ShapeVSAssembly lockedB = mock(ShapeVSAssembly.class);
      VSAssembly c = mock(TextVSAssembly.class);
      when(lockedB.islocked()).thenReturn(true);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(lockedB);
      when(vs.getAssembly("C")).thenReturn(c);

      ViewsheetEditService service = serviceWithRuntime(rvs, reader, objects);

      service.apply("tok", principal(), arrange("align", List.of("A", "B", "C"), "left"), "");

      ArgumentCaptor<MoveVSObjectEvent> captor = ArgumentCaptor.forClass(MoveVSObjectEvent.class);
      verify(objects, times(2)).moveObject(eq("rt1"), captor.capture(), any(Principal.class),
                                           any(), anyString());
      List<MoveVSObjectEvent> moves = captor.getAllValues();
      assertTrue(moves.stream().noneMatch(m -> "B".equals(m.getName())),
                 "the locked assembly must not move");
      assertTrue(moves.stream().allMatch(m -> m.getxOffset() == 20),
                 "the reference edge must be A/C's own leftmost (20), not B's x=5 -- a locked " +
                 "assembly must not skew the edge the others align to");
   }

   /**
    * Same exclusion for distribute's bounding box (topLeft/bottomRight/totalSize). Uses four
    * assemblies (one locked) so the three remaining unlocked ones still satisfy distribute's own
    * minimum of 3 -- see {@link #distributeRejectsWhenOnlyTwoUnlockedAssembliesRemain}.
    */
   @Test
   void distributeExcludesALockedAssemblyFromBothTheMovedSetAndTheBoundingBox() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 0, 0, 10, 10, 0, null, true),
         new AssemblyNode("B", "Rectangle", 100, 0, 10, 10, 0, null, true),
         new AssemblyNode("C", "Text", 40, 0, 10, 10, 0, null, true),
         new AssemblyNode("D", "Text", 70, 0, 10, 10, 0, null, true));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly a = mock(TextVSAssembly.class);
      ShapeVSAssembly lockedB = mock(ShapeVSAssembly.class);
      VSAssembly c = mock(TextVSAssembly.class);
      VSAssembly d = mock(TextVSAssembly.class);
      when(lockedB.islocked()).thenReturn(true);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(lockedB);
      when(vs.getAssembly("C")).thenReturn(c);
      when(vs.getAssembly("D")).thenReturn(d);

      ViewsheetEditService service = serviceWithRuntime(rvs, reader, objects);

      service.apply("tok", principal(),
                    arrange("distribute", List.of("A", "B", "C", "D"), "horizontal"), "");

      ArgumentCaptor<MoveVSObjectEvent> captor = ArgumentCaptor.forClass(MoveVSObjectEvent.class);
      verify(objects, times(3)).moveObject(eq("rt1"), captor.capture(), any(Principal.class),
                                           any(), anyString());
      List<MoveVSObjectEvent> moves = captor.getAllValues();
      assertTrue(moves.stream().noneMatch(m -> "B".equals(m.getName())),
                 "the locked assembly must not move");
      assertTrue(moves.stream().anyMatch(m -> "A".equals(m.getName()) && m.getxOffset() == 0));
      assertTrue(moves.stream().anyMatch(m -> "D".equals(m.getName()) && m.getxOffset() == 70),
                 "with B excluded, D is the last (rightmost) unlocked assembly and stays put " +
                 "at its own edge (70), not B's x=100");
   }

   /** Excluding locked assemblies must not silently proceed with fewer than 2 to arrange. */
   @Test
   void alignRejectsWhenLockingLeavesFewerThanTwoUnlockedAssemblies() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 50, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Rectangle", 5, 60, 100, 20, 0, null, true));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly a = mock(TextVSAssembly.class);
      ShapeVSAssembly lockedB = mock(ShapeVSAssembly.class);
      when(lockedB.islocked()).thenReturn(true);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(lockedB);

      ViewsheetEditService service =
         serviceWithRuntime(rvs, reader, mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), arrange("align", List.of("A", "B"), "left"), ""));
      assertTrue(thrown.getMessage().contains("unlocked"), thrown.getMessage());
   }

   /**
    * Regression: composer-toolbar.component.ts's own layoutDistributeEnabled getter requires
    * MORE than 2 qualifying objects (i.e. >= 3) -- unlike layoutAlignEnabled/layoutResizeEnabled,
    * which only require >= 2. At exactly 2 unlocked assemblies, the UI's Distribute button is
    * disabled; the agent path must refuse the same "evenly distribute between exactly two items"
    * request rather than silently allowing it.
    */
   @Test
   void distributeRejectsWhenOnlyTwoUnlockedAssembliesRemain() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 0, 0, 10, 10, 0, null, true),
         new AssemblyNode("B", "Rectangle", 100, 0, 10, 10, 0, null, true),
         new AssemblyNode("C", "Text", 40, 0, 10, 10, 0, null, true));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly a = mock(TextVSAssembly.class);
      ShapeVSAssembly lockedB = mock(ShapeVSAssembly.class);
      VSAssembly c = mock(TextVSAssembly.class);
      when(lockedB.islocked()).thenReturn(true);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(lockedB);
      when(vs.getAssembly("C")).thenReturn(c);

      ViewsheetEditService service =
         serviceWithRuntime(rvs, reader, mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(),
                             arrange("distribute", List.of("A", "B", "C"), "horizontal"), ""));
      assertTrue(thrown.getMessage().contains("3"), thrown.getMessage());
   }

   /**
    * Regression: composer-toolbar.component.ts's alignObjects filter is
    * {@code (obj) => !obj.container && obj.locked !== true} -- it excludes a Tab/GroupContainer
    * member the same way it excludes a locked assembly, not merely the locked ones. Before this
    * fix, a grouped/tabbed assembly still participated in align/distribute via the agent path.
    */
   @Test
   void alignExcludesAContainerMemberFromBothTheMovedSetAndTheReferenceEdge() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Text", 50, 10, 100, 20, 0, null, true),
         new AssemblyNode("B", "Text", 5, 60, 100, 20, 0, "Tab1", true),
         new AssemblyNode("C", "Text", 20, 110, 100, 20, 0, null, true));

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      VSAssembly a = mock(TextVSAssembly.class);
      VSAssembly groupedB = mock(TextVSAssembly.class);
      VSAssembly c = mock(TextVSAssembly.class);
      TabVSAssembly tab = mock(TabVSAssembly.class);
      when(groupedB.getContainer()).thenReturn(tab);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(groupedB);
      when(vs.getAssembly("C")).thenReturn(c);

      ViewsheetEditService service = serviceWithRuntime(rvs, reader, objects);

      service.apply("tok", principal(), arrange("align", List.of("A", "B", "C"), "left"), "");

      ArgumentCaptor<MoveVSObjectEvent> captor = ArgumentCaptor.forClass(MoveVSObjectEvent.class);
      verify(objects, times(2)).moveObject(eq("rt1"), captor.capture(), any(Principal.class),
                                           any(), anyString());
      List<MoveVSObjectEvent> moves = captor.getAllValues();
      assertTrue(moves.stream().noneMatch(m -> "B".equals(m.getName())),
                 "the container-member assembly must not move");
      assertTrue(moves.stream().allMatch(m -> m.getxOffset() == 20),
                 "the reference edge must be A/C's own leftmost (20), not B's x=5 -- a " +
                 "container-member assembly must not skew the edge the others align to");
   }

   @Test
   void ungroupDelegatesTheContainerName() throws Exception {
      ComposerGroupService groups = mock(ComposerGroupService.class);
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class),
                                                 mock(ClipboardControllerService.class),
                                                 readerReturning(new AssemblyNode(
                                                    "Group1", "GroupContainer", 0, 0, 200, 200,
                                                    0, null, true)), groups);

      service.apply("tok", principal(), request("ungroup", "Group1"), "");

      verify(groups).ungroup(eq("rt1"), eq("Group1"), anyString(), any(Principal.class), any());
   }

   /**
    * PVA-013: ungroup on a Tab (created by group_as_tab) must fail loud rather than silently
    * doing nothing. {@code ComposerGroupService.ungroup} only unwraps a GroupContainerVSAssembly
    * and returns null on anything else, so without this guard the op would report success while
    * leaving the tab untouched.
    */
   @Test
   void ungroupOnATabFailsLoudInsteadOfSilentlyDoingNothing() {
      ComposerGroupService groups = mock(ComposerGroupService.class);
      RuntimeViewsheet rvs = runtimeWith("Tab1", mock(TabVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(new AssemblyNode(
         "Tab1", "Tab", 0, 0, 200, 200, 0, null, true)), mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("ungroup", "Tab1"), ""));

      assertTrue(thrown.getMessage().contains("Tab1"));
      assertTrue(thrown.getMessage().contains("Tab"));
   }

   /**
    * Same failure class as PVA-013, for the Selection Container this bug's fix introduces:
    * {@code ComposerGroupService.ungroup} only unwraps a GroupContainerVSAssembly, so without
    * this guard "ungroup" on a Selection Container would report success while leaving it intact.
    */
   @Test
   void ungroupOnASelectionContainerFailsLoudInsteadOfSilentlyDoingNothing() {
      ComposerGroupService groups = mock(ComposerGroupService.class);
      RuntimeViewsheet rvs = runtimeWith("Selection1", mock(CurrentSelectionVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(new AssemblyNode(
         "Selection1", "CurrentSelection", 0, 0, 200, 200, 0, null, true)),
         mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("ungroup", "Selection1"), ""));

      assertTrue(thrown.getMessage().contains("Selection1"));
      assertTrue(thrown.getMessage().contains("Selection Container"));
      verifyNoInteractions(groups);
   }

   /** Bug #79619: ungroup on an assembly that is not a group used to report ok and do nothing. */
   @Test
   void ungroupOnAPlainAssemblyFailsLoudInsteadOfSilentlyDoingNothing() {
      ComposerGroupService groups = mock(ComposerGroupService.class);
      RuntimeViewsheet rvs = runtimeWith("Text1", mock(VSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(new AssemblyNode(
         "Text1", "Text", 0, 0, 100, 20, 0, null, true)), mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("ungroup", "Text1"), ""));

      assertTrue(thrown.getMessage().contains("Text1"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("not a Group"), thrown.getMessage());
      verifyNoInteractions(groups);
   }

   /** A child of a Tab is not in a group either; the message points at move_from_container. */
   @Test
   void ungroupOnAChildOfATabPointsAtMoveFromContainer() {
      VSAssembly tab = mock(TabVSAssembly.class);
      when(tab.getName()).thenReturn("Tab1");
      VSAssembly child = mock(VSAssembly.class);
      when(child.getContainer()).thenReturn(tab);
      RuntimeViewsheet rvs = runtimeWith("Text1", child);
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(new AssemblyNode(
         "Text1", "Text", 0, 0, 100, 20, 0, "Tab1", true)), mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request("ungroup", "Text1"), ""));

      assertTrue(thrown.getMessage().contains("Text1"), thrown.getMessage());
      assertTrue(thrown.getMessage().contains("move_from_container"), thrown.getMessage());
   }

   /** Control: a real group, and a child of a group (which ungroups its parent), still succeed. */
   @Test
   void ungroupStillSucceedsForAGroupAndForAChildOfAGroup() throws Exception {
      ComposerGroupService groups = mock(ComposerGroupService.class);
      VSAssembly group = mock(GroupContainerVSAssembly.class);
      VSAssembly child = mock(VSAssembly.class);
      when(child.getContainer()).thenReturn(group);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("Group1")).thenReturn(group);
      when(vs.getAssembly("Text1")).thenReturn(child);
      ViewsheetEditService service = serviceWithRuntimeAndGroups(rvs, readerReturning(
         new AssemblyNode("Group1", "GroupContainer", 0, 0, 200, 200, 0, null, true),
         new AssemblyNode("Text1", "Text", 0, 0, 100, 20, 0, "Group1", true)), groups);

      service.apply("tok", principal(), request("ungroup", "Group1"), "");
      service.apply("tok", principal(), request("ungroup", "Text1"), "");

      verify(groups).ungroup(eq("rt1"), eq("Group1"), anyString(), any(Principal.class), any());
      verify(groups).ungroup(eq("rt1"), eq("Text1"), anyString(), any(Principal.class), any());
   }

   /** Bug #79619: a negative x/y is refused by add (sized or not), paste and move_from_container. */
   @Test
   void addWithANegativePositionIsRefusedBeforeCreatingAnything() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects);

      for(Integer[] size : new Integer[][]{ { null, null }, { 100, 30 } }) {
         EditRequest request = new EditRequest("add", null, -50, -40, size[0], size[1], null,
                                               null, null, null, null, null, 111, null);
         Exception thrown = assertThrows(IllegalArgumentException.class,
            () -> service.apply("tok", principal(), request, ""));

         assertTrue(thrown.getMessage().contains("'x'") && thrown.getMessage().contains("'y'"),
                    thrown.getMessage());
      }

      verify(objects, never()).addNewObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
      verify(objects, never()).resizeObject(anyString(), any(), any(Principal.class), any(),
                                            anyString());
   }

   @Test
   void addAtANonNegativePositionStillWorks() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects);
      EditRequest request = new EditRequest("add", null, 10, 20, null, null, null, null, null,
                                            null, null, null, 111, null);

      service.apply("tok", principal(), request, "");

      verify(objects).addNewObject(eq("rt1"), any(), any(Principal.class), any(), anyString());
   }

   @Test
   void pasteWithANegativePositionIsRefusedAndPastesNothing() throws Exception {
      ClipboardControllerService clipboard = mock(ClipboardControllerService.class);
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), clipboard);

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), edit("paste", null, -70, -60), ""));

      assertTrue(thrown.getMessage().contains("'x'"), thrown.getMessage());
      verifyNoInteractions(clipboard);
   }

   @Test
   void moveFromContainerWithANegativePositionIsRefusedAndMovesNothing() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects, readerReturning(
         new AssemblyNode("Text1", "Text", 10, 10, 100, 20, 0, "Group1", true)));

      Exception thrown = assertThrows(IllegalArgumentException.class,
         () -> service.apply("tok", principal(), edit("move_from_container", "Text1", -30, -20),
                             ""));

      assertTrue(thrown.getMessage().contains("'x'"), thrown.getMessage());
      verify(objects, never()).moveFromContainer(anyString(), any(), any(Principal.class), any(),
                                                 anyString());
   }

   @Test
   void groupAsTabRejectsFewerThanTwoAssemblies() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), arrange("group_as_tab", List.of("A"), null), ""));
      assertTrue(thrown.getMessage().contains("two"));
   }

   /**
    * The first two names form the tab; each additional name is folded into that same tab by
    * calling GroupingService again against the first assembly, which by then is already a member
    * of the tab -- see GroupingService.groupComponents's "target/targetContainer is already a
    * Tab" branch.
    */
   @Test
   void groupAsTabCallsGroupingComponentsOnceForFirstPairAndOncePerAdditionalName()
      throws Exception
   {
      GroupingService grouping = mock(GroupingService.class);
      VSAssembly a = mock(ChartVSAssembly.class);
      VSAssembly b = mock(ChartVSAssembly.class);
      VSAssembly c = mock(ChartVSAssembly.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(b);
      when(vs.getAssembly("C")).thenReturn(c);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "Chart", 0, 0, 100, 100, 0, null, true),
         new AssemblyNode("B", "Chart", 100, 0, 100, 100, 0, null, true),
         new AssemblyNode("C", "Chart", 200, 0, 100, 100, 0, null, true));
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(rvs, reader, grouping);

      service.apply("tok", principal(),
                    arrange("group_as_tab", List.of("A", "B", "C"), null), "");

      verify(grouping).groupComponents(eq(rvs), eq(a), eq(b), eq(false), anyString(), any());
      verify(grouping).groupComponents(eq(rvs), eq(a), eq(c), eq(false), anyString(), any());
      verifyNoMoreInteractions(grouping);
   }

   /**
    * A Tab over the given members, backed by a real info so the selected page is read back the
    * way the renderer reads it. The member mocks point at the Tab through getContainer().
    */
   private static TabVSAssembly tabOf(String name, String selected, VSAssembly... members) {
      TabVSAssembly tab = mock(TabVSAssembly.class);
      TabVSAssemblyInfo info = selectionState(selected);
      when(tab.getAbsoluteName()).thenReturn(name);
      when(tab.getVSAssemblyInfo()).thenReturn(info);
      when(tab.getSelected()).thenAnswer(invocation -> info.getSelected());
      when(tab.getSelectedValue()).thenAnswer(invocation -> info.getSelectedValue());
      String[] names = Arrays.stream(members).map(VSAssembly::getAbsoluteName)
         .toArray(String[]::new);
      when(tab.getAssemblies()).thenReturn(names);

      for(VSAssembly member : members) {
         when(member.getContainer()).thenReturn(tab);
      }

      return tab;
   }

   /**
    * Stands in for a real info (whose constructor needs the server's Spring context): holds the
    * design-time and runtime selected value the way DynamicValue does, the runtime one falling
    * back to the design-time one while it is unset.
    */
   private static TabVSAssemblyInfo selectionState(String selected) {
      String[] state = { selected, null };
      TabVSAssemblyInfo info = mock(TabVSAssemblyInfo.class);
      doAnswer(invocation -> state[0] = invocation.getArgument(0)).when(info).setSelectedValue(any());
      doAnswer(invocation -> state[1] = invocation.getArgument(0)).when(info).setSelected(any());
      when(info.getSelectedValue()).thenAnswer(invocation -> state[0]);
      when(info.getSelected()).thenAnswer(invocation -> state[1] != null ? state[1] : state[0]);
      return info;
   }

   private static VSAssembly member(String name) {
      VSAssembly member = mock(ChartVSAssembly.class);
      when(member.getAbsoluteName()).thenReturn(name);
      return member;
   }

   private static EditRequest selectTab(String assembly, String page) {
      return new EditRequest("select_tab", assembly, null, null, null, null, null, null, null,
                             null, null, null, null, null, null, null, page);
   }

   private static RuntimeViewsheet runtimeWithAssemblies(VSAssembly... assemblies) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      for(VSAssembly assembly : assemblies) {
         when(vs.getAssembly(assembly.getAbsoluteName())).thenReturn(assembly);
      }

      when(vs.getAssemblies()).thenReturn(assemblies);
      return rvs;
   }

   private static ViewsheetReadService readerOfNames(String... names) {
      return readerReturning(Arrays.stream(names)
         .map(n -> new AssemblyNode(n, "Chart", 0, 0, 100, 100, 0, null, true))
         .toArray(AssemblyNode[]::new));
   }

   /**
    * select_tab writes the design-time selected value, clears the runtime one so it re-derives,
    * and notifies the client with VIEW_CHANGED -- the same three steps as a click on a tab
    * button (VSTabService.changeTab). group_as_tab leaves the last-added member selected, so
    * pick the first.
    */
   @Test
   void selectTabSetsTheSelectedPageAndNotifiesTheClient() throws Exception {
      VSAssembly a = member("A");
      VSAssembly b = member("B");
      TabVSAssembly tab = tabOf("Tab1", "B", a, b);
      RuntimeViewsheet rvs = runtimeWithAssemblies(tab, a, b);
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         rvs, readerOfNames("Tab1", "A", "B"), mock(GroupingService.class), lifecycle);

      service.apply("tok", principal(), selectTab("Tab1", "A"), "");

      TabVSAssemblyInfo info = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      assertEquals("A", info.getSelectedValue());
      assertEquals("A", info.getSelected());
      verify(lifecycle).execute(eq(rvs), eq("Tab1"), anyString(),
                                eq(VSAssembly.VIEW_CHANGED), any());
   }

   /** The Tab may be addressed by one of its members: the tab holding it is resolved. */
   @Test
   void selectTabResolvesAMemberNameToItsTab() throws Exception {
      VSAssembly a = member("A");
      VSAssembly b = member("B");
      TabVSAssembly tab = tabOf("Tab1", "B", a, b);
      RuntimeViewsheet rvs = runtimeWithAssemblies(tab, a, b);
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         rvs, readerOfNames("Tab1", "A", "B"), mock(GroupingService.class), lifecycle);

      service.apply("tok", principal(), selectTab("B", "A"), "");

      assertEquals("A", ((TabVSAssemblyInfo) tab.getVSAssemblyInfo()).getSelectedValue());
      verify(lifecycle).execute(eq(rvs), eq("Tab1"), anyString(),
                                eq(VSAssembly.VIEW_CHANGED), any());
   }

   @Test
   void selectTabRejectsAnAssemblyThatIsNeitherATabNorAMember() {
      VSAssembly lone = member("Chart1");
      RuntimeViewsheet rvs = runtimeWithAssemblies(lone);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         rvs, readerOfNames("Chart1"), mock(GroupingService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab("Chart1", "A"), ""));

      assertTrue(thrown.getMessage().contains("'Chart1' is not a Tab"));
   }

   @Test
   void selectTabRejectsAPageThatIsNotAMemberNamingThePages() {
      VSAssembly a = member("A");
      VSAssembly b = member("B");
      TabVSAssembly tab = tabOf("Tab1", "B", a, b);
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         runtimeWithAssemblies(tab, a, b), readerOfNames("Tab1", "A", "B"),
         mock(GroupingService.class), lifecycle);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab("Tab1", "Z"), ""));

      assertTrue(thrown.getMessage().contains("'Z' is not a page of Tab 'Tab1'"));
      assertTrue(thrown.getMessage().contains("A, B"));
      assertEquals("B", ((TabVSAssemblyInfo) tab.getVSAssemblyInfo()).getSelectedValue());
      verifyNoInteractions(lifecycle);
   }

   @Test
   void selectTabOnAnEmptyTabFailsLoud() {
      TabVSAssembly tab = tabOf("Tab1", null);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         runtimeWithAssemblies(tab), readerOfNames("Tab1"), mock(GroupingService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab("Tab1", "A"), ""));

      assertTrue(thrown.getMessage().contains("not a page of Tab 'Tab1'"));
   }

   @Test
   void selectTabRejectsAnUnknownAssembly() {
      TabVSAssembly tab = tabOf("Tab1", null);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         runtimeWithAssemblies(tab), readerOfNames("Tab1"), mock(GroupingService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab("Nope", "A"), ""));

      assertTrue(thrown.getMessage().contains("Unknown assembly 'Nope'"));
   }

   @Test
   void selectTabRequiresAssemblyAndPage() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      Exception noPage = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab("Tab1", null), ""));
      assertTrue(noPage.getMessage().contains("'page'"));

      Exception noAssembly = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), selectTab(null, "A"), ""));
      assertTrue(noAssembly.getMessage().contains("'assembly'"));
   }

   /** The read model names the page a Tab shows; every other assembly carries no selectedPage. */
   @Test
   void readModelReportsTheTabsSelectedPageOnlyOnATab() {
      VSAssembly a = member("A");
      VSAssembly b = member("B");
      TabVSAssembly tab = tabOf("Tab1", "A", a, b);
      ViewsheetModel model = new ViewsheetReadService().read(runtimeWithAssemblies(tab, a, b));

      assertEquals("A", model.assemblies().stream()
         .filter(n -> n.name().equals("Tab1")).findFirst().orElseThrow().selectedPage());
      assertNull(model.assemblies().stream()
         .filter(n -> n.name().equals("A")).findFirst().orElseThrow().selectedPage());
   }

   /** Bug #82401: a Selection Container may wrap a single filter; only none at all is refused. */
   @Test
   void groupAsSelectionContainerRefusesNullOrEmptyAssemblies() {
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class));

      for(List<String> names : Arrays.asList(null, List.<String>of())) {
         Exception thrown = assertThrows(
            IllegalArgumentException.class,
            () -> service.apply("tok", principal(),
               arrange("group_as_selection_container", names, null), ""));
         assertTrue(thrown.getMessage().contains("at least one assembly name"),
                    thrown.getMessage());
      }
   }

   /** A repeated name would add the same child to the container twice. */
   @Test
   void groupAsSelectionContainerRefusesDuplicateNamesBeforeCreatingAnything() throws Exception {
      GroupingService grouping = mock(GroupingService.class);
      CoreLifecycleService coreLifecycleService = mock(CoreLifecycleService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(
         rvs, readerReturning(), grouping, coreLifecycleService);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(),
            arrange("group_as_selection_container", List.of("A", "A"), null), ""));

      assertTrue(thrown.getMessage().contains("distinct"), thrown.getMessage());
      verifyNoInteractions(grouping, coreLifecycleService);
   }

   /** Bug #82401: one filter is enough; the container holds that child and is reflowed. */
   @Test
   void groupAsSelectionContainerAcceptsASingleFilter() throws Exception {
      GroupingService grouping = mock(GroupingService.class);
      CoreLifecycleService coreLifecycleService = mock(CoreLifecycleService.class);
      VSAssembly a = mock(SelectionListVSAssembly.class);
      CurrentSelectionVSAssembly container = mock(CurrentSelectionVSAssembly.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getPixelPositionInViewsheet(any())).thenAnswer(inv -> new Point(10, 20));
      when(vs.getPixelSize(any())).thenAnswer(inv -> new Dimension(100, 100));
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "SelectionList", 10, 20, 100, 100, 0, null, true));
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(rvs, reader, grouping,
         coreLifecycleService);

      try(MockedStatic<VSEventUtil> vsEventUtil = mockStatic(VSEventUtil.class)) {
         vsEventUtil.when(() ->
            VSEventUtil.createVSAssembly(rvs, AbstractSheet.CURRENTSELECTION_ASSET))
            .thenReturn(container);

         service.apply("tok", principal(),
                       arrange("group_as_selection_container", List.of("A"), null), "");
      }

      verify(container).setPixelOffset(new Point(10, 20));
      verify(container).setPixelSize(new Dimension(100, 100));
      verify(coreLifecycleService).addDeleteVSObject(eq(rvs), eq(container), any());
      verify(grouping).groupComponents(eq(rvs), eq(container), eq(a), eq(true), anyString(), any());
      verify(container).layout();
      verify(coreLifecycleService).refreshVSAssembly(eq(rvs), eq(container), any());
      verifyNoMoreInteractions(grouping);
   }

   /** Bug #82401: add type 128 (CURRENTSELECTION_ASSET) reaches addNewObject, creating an empty container. */
   @Test
   void addSelectionContainerTypeDelegatesToAddNewObject() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetEditService service = serviceWith(objects);
      EditRequest request = new EditRequest("add", null, 40, 60, null, null, null, null,
                                            null, null, null, null,
                                            AbstractSheet.CURRENTSELECTION_ASSET, null);

      service.apply("tok", principal(), request, "");

      ArgumentCaptor<AddNewVSObjectEvent> captor =
         ArgumentCaptor.forClass(AddNewVSObjectEvent.class);
      verify(objects).addNewObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(128, captor.getValue().getType());
   }

   /**
    * VBM-008: only Selection List/Tree/Time Slider/Calendar (AbstractSelectionVSAssembly) can
    * join a Selection Container -- a Chart, say, cannot. The error must name the offending
    * assembly and its actual type, not just fail generically.
    */
   @Test
   void groupAsSelectionContainerRejectsANonSelectionAssemblyNamingTheOffender() {
      VSAssembly a = mock(SelectionListVSAssembly.class);
      VSAssembly bad = mock(ChartVSAssembly.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("Chart1")).thenReturn(bad);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "SelectionList", 0, 0, 100, 100, 0, null, true),
         new AssemblyNode("Chart1", "Chart", 100, 0, 100, 100, 0, null, true));
      ViewsheetEditService service = serviceWithRuntime(rvs, reader,
         mock(ComposerObjectService.class));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(),
            arrange("group_as_selection_container", List.of("A", "Chart1"), null), ""));

      assertTrue(thrown.getMessage().contains("Chart1"));
   }

   /**
    * Unlike group_as_tab, GroupingService's selection=true mode has no lazy-create fallback, so
    * the container must be built once up front (via VSEventUtil.createVSAssembly, notified to the
    * client via coreLifecycleService.addDeleteVSObject) and then each member folded in with its
    * own groupComponents call -- once per member, not pairwise.
    */
   @Test
   void groupAsSelectionContainerCreatesContainerOnceAndCallsGroupComponentsOncePerMember()
      throws Exception
   {
      GroupingService grouping = mock(GroupingService.class);
      CoreLifecycleService coreLifecycleService = mock(CoreLifecycleService.class);
      VSAssembly a = mock(SelectionListVSAssembly.class);
      VSAssembly b = mock(SelectionListVSAssembly.class);
      CurrentSelectionVSAssembly container = mock(CurrentSelectionVSAssembly.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly("A")).thenReturn(a);
      when(vs.getAssembly("B")).thenReturn(b);
      when(vs.getPixelPositionInViewsheet(any())).thenAnswer(inv -> new Point(0, 0));
      when(vs.getPixelSize(any())).thenAnswer(inv -> new Dimension(100, 100));
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("A", "SelectionList", 0, 0, 100, 100, 0, null, true),
         new AssemblyNode("B", "SelectionList", 100, 0, 100, 100, 0, null, true));
      ViewsheetEditService service = serviceWithRuntimeAndGrouping(rvs, reader, grouping,
         coreLifecycleService);

      try(MockedStatic<VSEventUtil> vsEventUtil = mockStatic(VSEventUtil.class)) {
         vsEventUtil.when(() ->
            VSEventUtil.createVSAssembly(rvs, AbstractSheet.CURRENTSELECTION_ASSET))
            .thenReturn(container);

         service.apply("tok", principal(),
                       arrange("group_as_selection_container", List.of("A", "B"), null), "");
      }

      verify(coreLifecycleService).addDeleteVSObject(eq(rvs), eq(container), any());
      verify(grouping).groupComponents(eq(rvs), eq(container), eq(a), eq(true), anyString(), any());
      verify(grouping).groupComponents(eq(rvs), eq(container), eq(b), eq(true), anyString(), any());
      verify(container).layout();
      verifyNoMoreInteractions(grouping);
   }

   private static MoveVSObjectEvent[] capturedMoves(ComposerObjectService objects)
      throws Exception
   {
      ArgumentCaptor<MultiMoveVsObjectEvent> captor =
         ArgumentCaptor.forClass(MultiMoveVsObjectEvent.class);
      verify(objects).moveObjects(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                  anyString());
      return captor.getValue().getEvents();
   }

   // ------------------------------------------------------------------------------------------
   // Regression tests for the "partially-populated Composer event" defect class.
   //
   // ComposerObjectService reads fields off these events that the caller must fill in. Populating
   // only the fields the op is "about" leaves the rest at 0, and the service applies those zeroes
   // as real values. Live symptoms: move did nothing, resize teleported the assembly to 0,0, and
   // resize_title collapsed it to 1x1 at 0,0 — each returning ok.
   //
   // Note these assert the CONTENT of the event, not merely which method was called. The previous
   // move test asserted `verify(objects).moveObjects(...)` and so certified the broken call.
   // ------------------------------------------------------------------------------------------

   @Test
   void moveCallsMoveObjectBecauseMoveObjectsOnlyUpdatesAnchoredLines() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), edit("move", "Gauge1", 380, 480), "");

      ArgumentCaptor<MoveVSObjectEvent> captor = ArgumentCaptor.forClass(MoveVSObjectEvent.class);
      verify(objects).moveObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                 anyString());
      assertEquals("Gauge1", captor.getValue().getName());
      assertEquals(380, captor.getValue().getxOffset());
      assertEquals(480, captor.getValue().getyOffset());
   }

   @Test
   void resizeCarriesTheCurrentPositionSoTheAssemblyIsNotTeleportedToTheOrigin() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(), sized("resize", "Chart1", 420, 260), "");

      ArgumentCaptor<ResizeVSObjectEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectEvent.class);
      verify(objects).resizeObject(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                   anyString());
      assertEquals(420, captor.getValue().getWidth());
      assertEquals(260, captor.getValue().getHeight());
      assertEquals(240, captor.getValue().getxOffset(), "resize must preserve x");
      assertEquals(100, captor.getValue().getyOffset(), "resize must preserve y");
   }

   @Test
   void resizeTitleCarriesTheCurrentSizeSoTheAssemblyIsNotCollapsed() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true));
      ViewsheetEditService service = serviceWith(objects, reader);

      service.apply("tok", principal(),
                    new EditRequest("resize_title", "Chart1", null, null, null, 40, null, null,
                                    null, null, null, null, null, null), "");

      ArgumentCaptor<ResizeVSObjectTitleEvent> captor =
         ArgumentCaptor.forClass(ResizeVSObjectTitleEvent.class);
      verify(objects).resizeObjectTitle(eq("rt1"), captor.capture(), any(Principal.class), any(),
                                        anyString());
      assertEquals(40, captor.getValue().getTitleHeight());
      assertEquals(400, captor.getValue().getWidth(), "resize_title must preserve width");
      assertEquals(240, captor.getValue().getHeight(), "resize_title must preserve height");
      assertEquals(240, captor.getValue().getxOffset(), "resize_title must preserve x");
      assertEquals(100, captor.getValue().getyOffset(), "resize_title must preserve y");
   }

   /**
    * {@code resizeObjectTitle} delegates to {@code resizeObject}, which silently no-ops the
    * title-height write for a non-titled assembly (Text/Image/Shape) rather than casting -- so
    * the op reported success while quietly doing an ordinary geometric resize instead of the
    * title-bar resize the caller actually asked for. Mirrors set_title's own
    * ClassCastException-turned-clear-error guard.
    */
   @Test
   void resizeTitleOnANonTitledAssemblyFailsLoud() {
      RuntimeViewsheet rvs = runtimeWith("Text1", mock(TextVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Text1", "Text", 140, 440, 100, 20, 0, null, true)));

      EditRequest request = new EditRequest("resize_title", "Text1", null, null, null, 40, null,
                                            null, null, null, null, null, null, null);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("Text1"));
      assertTrue(thrown.getMessage().contains("resize_title"),
                 "the error should name the actual op, got: " + thrown.getMessage());
   }

   /** A titled assembly still goes through resize_title. */
   @Test
   void resizeTitleStillWorksOnATitledAssembly() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = runtimeWith("Chart1", mock(ChartVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true)), objects);

      EditRequest request = new EditRequest("resize_title", "Chart1", null, null, null, 40, null,
                                            null, null, null, null, null, null, null);
      service.apply("tok", principal(), request, "");

      verify(objects).resizeObjectTitle(eq("rt1"), any(), any(Principal.class), any(),
                                        anyString());
   }

   /**
    * Only {@code height == null} was rejected -- {@code resize -50} on the title bar clamped to
    * 1x1 like resize()'s own bug, and reported success. Mirrors resize()'s requirePositive guard.
    */
   @Test
   void resizeTitleRejectsNonPositiveHeightRatherThanCollapsingTheAssembly() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      EditRequest request = new EditRequest("resize_title", "Chart1", null, null, null, -10,
                                            null, null, null, null, null, null, null, null);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), request, ""));
      assertTrue(thrown.getMessage().contains("height"));
   }

   @Test
   void editOnAnUnknownAssemblyFailsLoudRatherThanSilentlyDoingNothing() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), sized("resize", "NoSuchAssembly1", 120, 80), ""));
      assertTrue(thrown.getMessage().contains("NoSuchAssembly1"));
   }

   /**
    * The same guard belongs on <em>every</em> op that addresses an existing assembly, not just the
    * three geometry ones. It was wired into move, resize and resize_title only, so renaming
    * Text1 and then calling set_title on "Text1" returned a cheerful ok — the composer layer looks
    * the assembly up, gets null, falls through every instanceof guard and returns normally.
    *
    * <p>That is the worst shape of failure for an agent: the rename succeeded, the follow-up
    * silently did nothing, and both reported success, so the caller believes the title was set.
    * Found live on local-1197 while testing rename tracking.
    */
   @ParameterizedTest
   @ValueSource(strings = { "set_title", "set_z_index", "set_lock", "remove", "rename",
                            "ungroup", "move_from_container" })
   void everyOpAddressingAnAssemblyFailsLoudOnAnUnknownName(String op) {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), full(op, "NoSuchAssembly1"), ""),
         op + " must refuse an assembly that does not exist");
      assertTrue(thrown.getMessage().contains("NoSuchAssembly1"),
                 op + " must name the assembly it could not find, got: " + thrown.getMessage());
   }

   /**
    * Not every assembly has a title bar. {@code ComposerObjectService.changeTitle} casts to
    * {@code TitledVSAssembly}, so set_title on a Text produced a raw
    * {@code ClassCastException: TextVSAssembly cannot be cast to TitledVSAssembly} as a bare 500 —
    * an internal type name, and no hint that the op simply does not apply to this assembly.
    *
    * <p>Checked with {@code instanceof} rather than a list of type names, so it cannot drift from
    * whatever actually implements the interface. Found live on local-1198.
    */
   @Test
   void setTitleOnAnAssemblyWithNoTitleBarSaysSoRatherThanThrowingAClassCastException() {
      RuntimeViewsheet rvs = runtimeWith("Text1", mock(TextVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Text1", "Text", 140, 440, 100, 20, 0, null, true)));

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), full("set_title", "Text1"), ""));

      assertTrue(thrown.getMessage().contains("Text1"));
      assertFalse(thrown.getMessage().contains("TitledVSAssembly"),
                  "an internal interface name is not an explanation, got: " + thrown.getMessage());
   }

   /** A titled assembly still goes through. */
   @Test
   void setTitleStillWorksOnAnAssemblyThatHasATitle() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      RuntimeViewsheet rvs = runtimeWith("Chart1", mock(ChartVSAssembly.class));
      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Chart1", "Chart", 240, 100, 400, 240, 0, null, true)), objects);

      service.apply("tok", principal(), full("set_title", "Chart1"), "");

      verify(objects).changeTitle(eq("rt1"), any(), any(Principal.class), any());
   }

   private static RuntimeViewsheet runtimeWith(String name, VSAssembly assembly) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly(name)).thenReturn(assembly);
      return rvs;
   }

   /** Every field populated, so an op fails on the missing assembly rather than a missing field. */
   private static EditRequest full(String op, String assembly) {
      return new EditRequest(op, assembly, 10, 10, 100, 100, 2, "A title", true, "Container1",
                             List.of(assembly), "NewName1", 111, "left");
   }

   @Test
   void resizeRejectsNonPositiveDimensionsRatherThanCollapsingTheAssembly() {
      ViewsheetReadService reader = readerReturning(
         new AssemblyNode("Text1", "Text", 140, 440, 100, 20, 0, null, true));
      ViewsheetEditService service = serviceWith(mock(ComposerObjectService.class), reader);

      Exception thrown = assertThrows(
         IllegalArgumentException.class,
         () -> service.apply("tok", principal(), sized("resize", "Text1", -50, -20), ""));
      assertTrue(thrown.getMessage().contains("width"));
   }

   /**
    * Bug #76331: resizeObject's own loadTableLens call has no bound of its own, so a
    * TableDataVSAssembly (Crosstab/Table) whose query hasn't run yet in this runtime made the
    * whole resize request block for however long that query took. Warming the table's data ahead
    * of resizeObject, bounded, means a slow-but-not-stuck table surfaces as a live
    * RenderNotReadyException instead of a raw timeout — and, since this happens before
    * resizeObject runs, the resize is not silently applied underneath the failure the caller sees.
    */
   @Test
   void resizeThrowsRenderNotReadyWhenTableDataIsSlowAndDoesNotDelegate() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      TableDataVSAssembly table = mock(TableDataVSAssembly.class);
      ViewsheetSandbox sandbox = mock(ViewsheetSandbox.class);
      RuntimeViewsheet rvs = runtimeWithSandbox("Crosstab1", table, sandbox);

      when(sandbox.getVSTableLens("Crosstab1", false)).thenAnswer(invocation -> {
         Thread.sleep(3_000);
         return null;
      });

      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Crosstab1", "Crosstab", 10, 20, 300, 150, 0, null, true)), objects);

      assertThrows(RenderNotReadyException.class,
         () -> service.apply("tok", principal(), sized("resize", "Crosstab1", 300, 150), ""));
      verifyNoInteractions(objects);
   }

   /** A table whose data is already warm (or warms within the bound) resizes normally. */
   @Test
   void resizeDelegatesOnceTableDataIsReady() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      TableDataVSAssembly table = mock(TableDataVSAssembly.class);
      ViewsheetSandbox sandbox = mock(ViewsheetSandbox.class);
      RuntimeViewsheet rvs = runtimeWithSandbox("Crosstab1", table, sandbox);

      ViewsheetEditService service = serviceWithRuntime(rvs, readerReturning(
         new AssemblyNode("Crosstab1", "Crosstab", 10, 20, 300, 150, 0, null, true)), objects);

      service.apply("tok", principal(), sized("resize", "Crosstab1", 300, 150), "");

      verify(objects).resizeObject(eq("rt1"), any(), any(Principal.class), any(), anyString());
   }

   private static RuntimeViewsheet runtimeWithSandbox(String name, VSAssembly assembly,
                                                      ViewsheetSandbox sandbox)
   {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(vs.getAssembly(name)).thenReturn(assembly);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(sandbox));
      return rvs;
   }

   private static EditRequest sized(String op, String assembly, Integer width, Integer height) {
      return new EditRequest(op, assembly, null, null, width, height, null, null, null, null,
                             null, null, null, null);
   }

   private static ViewsheetReadService readerReturning(AssemblyNode... nodes) {
      ViewsheetReadService reader = mock(ViewsheetReadService.class);
      when(reader.read(any())).thenReturn(new ViewsheetModel("vs", List.of(nodes)));
      return reader;
   }

   private static EditRequest arrange(String op, List<String> assemblies, String axis) {
      return new EditRequest(op, null, null, null, null, null, null, null, null, null,
                             assemblies, null, null, axis);
   }

   private static EditRequest request(String op, String assembly) {
      return new EditRequest(op, assembly, null, null, null, null, null, null, null, null,
                             null, null, null, null);
   }

   private static EditRequest edit(String op, String assembly, Integer x, Integer y) {
      return new EditRequest(op, assembly, x, y, null, null, null, null, null, null,
                             null, null, null, null);
   }

   private static Principal principal() {
      return () -> "admin";
   }

   /**
    * A session service whose mutate() runs the mutation immediately against runtime "rt1",
    * so these tests exercise op dispatch and validation without a live runtime.
    */
   private static ViewsheetEditService serviceWith(ComposerObjectService objects) {
      return serviceWith(objects, mock(ClipboardControllerService.class));
   }

   private static ViewsheetEditService serviceWith(ComposerObjectService objects,
                                                   ViewsheetReadService reader)
   {
      return serviceWith(objects, mock(ClipboardControllerService.class), reader,
                         mock(ComposerGroupService.class));
   }

   private static ViewsheetEditService serviceWith(ComposerObjectService objects,
                                                   ClipboardControllerService clipboard)
   {
      return serviceWith(objects, clipboard, mock(ViewsheetReadService.class),
                         mock(ComposerGroupService.class));
   }

   // Bug #78406: the ops that can re-run a table hand back the warnings mutate() returned.

   @Test
   void refreshReturnsTheWarningsMutateReturned() throws Exception {
      ViewsheetEditService service = serviceWarning(
         List.of("W1"), mock(ComposerObjectService.class), mock(ClipboardControllerService.class),
         readerReturning(new AssemblyNode("Table1", "Table", 0, 0, 400, 300, 0, null, true)),
         mock(VSRefreshService.class));

      ViewsheetEditService.EditResult result =
         service.apply("tok", principal(), request("refresh", "Table1"), "");

      assertEquals(List.of("W1"), result.warnings());
      assertNull(result.assembly());
   }

   /** A sheet with one Form table whose already-built lens holds a pending edit. */
   private static RuntimeViewsheet rvsWithPendingFormTable(ViewsheetSandbox box, boolean changed) {
      TableVSAssembly table = mock(TableVSAssembly.class);
      TableVSAssemblyInfo info = mock(TableVSAssemblyInfo.class);
      when(info.isForm()).thenReturn(true);
      doReturn(info).when(table).getInfo();
      when(table.getAbsoluteName()).thenReturn("AdminTable");
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies(true)).thenReturn(new inetsoft.uql.asset.Assembly[] { table });
      FormTableLens lens = mock(FormTableLens.class);
      when(lens.isChanged()).thenReturn(changed);
      when(box.getCachedFormTableLens("AdminTable")).thenReturn(lens);

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      return rvs;
   }

   /**
    * Bug #80482: refresh_viewsheet protects a Form table's pending edits before the refresh runs
    * and clears the protection afterwards (fails without either call in refreshWholeSheet).
    */
   @Test
   void refreshViewsheetProtectsPendingFormEditsAroundTheRefresh() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, true), mock(ViewsheetReadService.class), refreshService);

      service.apply("tok", principal(), request("refresh_viewsheet", null), "");

      InOrder order = inOrder(box, refreshService);
      order.verify(box).addScriptChangedForm("AdminTable");
      order.verify(refreshService).refreshViewsheet(eq("rt1"), any(VSRefreshEvent.class),
                                                    any(Principal.class), any(), anyString());
      order.verify(box).clearScriptChangedFormSet();
      verify(box, never()).getFormTableLens(anyString());
   }

   @Test
   void refreshViewsheetClearsTheProtectionWhenTheRefreshThrows() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VSRefreshService refreshService = mock(VSRefreshService.class);
      doThrow(new IllegalStateException("boom")).when(refreshService)
         .refreshViewsheet(anyString(), any(VSRefreshEvent.class), any(Principal.class), any(),
                           anyString());
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, true), mock(ViewsheetReadService.class), refreshService);

      assertThrows(Exception.class,
                   () -> service.apply("tok", principal(), request("refresh_viewsheet", null), ""));

      verify(box).addScriptChangedForm("AdminTable");
      verify(box).clearScriptChangedFormSet();
   }

   @Test
   void refreshViewsheetLeavesAFormTableWithoutPendingEditsUnprotected() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, false), mock(ViewsheetReadService.class),
         mock(VSRefreshService.class));

      service.apply("tok", principal(), request("refresh_viewsheet", null), "");

      verify(box, never()).addScriptChangedForm(anyString());
      verify(box).clearScriptChangedFormSet();
   }

   /**
    * Bug #80876: the per-assembly refresh also re-executes (and so drops) a Form table's pending
    * edits; it protects them before the refresh and clears the protection afterwards.
    */
   @Test
   void refreshProtectsPendingFormEditsAroundTheAssemblyRefresh() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VSRefreshService refreshService = mock(VSRefreshService.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, true),
         readerReturning(new AssemblyNode("AdminTable", "Table", 0, 0, 400, 300, 0, null, true)),
         refreshService);

      service.apply("tok", principal(), request("refresh", "AdminTable"), "");

      InOrder order = inOrder(box, refreshService);
      order.verify(box).addScriptChangedForm("AdminTable");
      order.verify(refreshService).refreshVsAssembly(eq("rt1"), any(RefreshVSAssemblyEvent.class),
                                                     any(), anyString(), any(Principal.class));
      order.verify(box).clearScriptChangedFormSet();
      verify(box, never()).getFormTableLens(anyString());
   }

   @Test
   void refreshClearsTheProtectionWhenTheAssemblyRefreshThrows() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      VSRefreshService refreshService = mock(VSRefreshService.class);
      doThrow(new IllegalStateException("boom")).when(refreshService)
         .refreshVsAssembly(anyString(), any(RefreshVSAssemblyEvent.class), any(), anyString(),
                            any(Principal.class));
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, true),
         readerReturning(new AssemblyNode("AdminTable", "Table", 0, 0, 400, 300, 0, null, true)),
         refreshService);

      assertThrows(Exception.class,
                   () -> service.apply("tok", principal(), request("refresh", "AdminTable"), ""));

      verify(box).addScriptChangedForm("AdminTable");
      verify(box).clearScriptChangedFormSet();
   }

   /** A protected Form table is not reloaded, so the result must say so (no silent ok). */
   @Test
   void refreshWarnsThatAProtectedFormTableWasNotReloaded() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, true),
         readerReturning(new AssemblyNode("AdminTable", "Table", 0, 0, 400, 300, 0, null, true)),
         mock(VSRefreshService.class));

      List<String> warnings =
         service.apply("tok", principal(), request("refresh", "AdminTable"), "").warnings();

      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("AdminTable"), warnings.get(0));
      assertTrue(warnings.get(0).contains("pending (not yet applied) row edits"), warnings.get(0));
      assertTrue(warnings.get(0).contains("NOT reloaded"), warnings.get(0));
   }

   @Test
   void refreshWithNoPendingFormEditsAddsNoWarningAndProtectsNothing() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      ViewsheetEditService service = serviceWithRuntimeAndRefresh(
         rvsWithPendingFormTable(box, false),
         readerReturning(new AssemblyNode("AdminTable", "Table", 0, 0, 400, 300, 0, null, true)),
         mock(VSRefreshService.class));

      List<String> warnings =
         service.apply("tok", principal(), request("refresh", "AdminTable"), "").warnings();

      assertTrue(warnings.isEmpty(), warnings.toString());
      verify(box, never()).addScriptChangedForm(anyString());
      verify(box).clearScriptChangedFormSet();
   }

   @Test
   void refreshViewsheetReturnsTheWarningsMutateReturned() throws Exception {
      ViewsheetEditService service = serviceWarning(
         List.of("W1"), mock(ComposerObjectService.class), mock(ClipboardControllerService.class),
         mock(ViewsheetReadService.class), mock(VSRefreshService.class));

      assertEquals(List.of("W1"),
                   service.apply("tok", principal(), request("refresh_viewsheet", null), "")
                      .warnings());
   }

   @Test
   void pasteReturnsTheWarningsMutateReturned() throws Exception {
      ViewsheetEditService service = serviceWarning(
         List.of("W1"), mock(ComposerObjectService.class), mock(ClipboardControllerService.class),
         mock(ViewsheetReadService.class), mock(VSRefreshService.class));

      assertEquals(List.of("W1"),
                   service.apply("tok", principal(), edit("paste", null, 15, 25), "").warnings());
   }

   @Test
   void addReturnsTheNewNameAndTheWarnings() throws Exception {
      ComposerObjectService objects = mock(ComposerObjectService.class);
      when(objects.addNewObject(any(), any(), any(Principal.class), any(), any()))
         .thenReturn("Text1");
      ViewsheetEditService service = serviceWarning(
         List.of("W1"), objects, mock(ClipboardControllerService.class),
         mock(ViewsheetReadService.class), mock(VSRefreshService.class));
      EditRequest request = new EditRequest("add", null, 10, 20, null, null, null, null,
                                            null, null, null, null, 111, null);

      ViewsheetEditService.EditResult result =
         service.apply("tok", principal(), request, "");

      assertEquals("Text1", result.assembly());
      assertEquals(List.of("W1"), result.warnings());
   }

   @Test
   void everyOpReturnsTheWarningsMutateReturned() throws Exception {
      ViewsheetEditService service = serviceWarning(
         List.of("W1"), mock(ComposerObjectService.class), mock(ClipboardControllerService.class),
         readerReturning(new AssemblyNode("Gauge1", "Gauge", 340, 440, 140, 140, 0, null, true)),
         mock(VSRefreshService.class));

      assertEquals(List.of("W1"),
                   service.apply("tok", principal(), edit("move", "Gauge1", 120, 240), "")
                      .warnings());
      assertEquals(List.of("W1"),
                   service.apply("tok", principal(), request("remove", "Gauge1"), "").warnings());
   }

   @Test
   void aCleanRefreshCarriesNoWarnings() throws Exception {
      ViewsheetEditService service = serviceWithRefresh(mock(ViewsheetReadService.class),
                                                        mock(VSRefreshService.class));

      assertEquals(List.of(),
                   service.apply("tok", principal(), request("refresh_viewsheet", null), "")
                      .warnings());
   }

   /**
    * Bug #79623: a script that fails while the refresh resets the sheet is only recorded in
    * ASSET_EXCEPTIONS; refresh_viewsheet must hand it back as a warning (fails without the
    * collect() wrap in refreshWholeSheet).
    */
   @Test
   void refreshViewsheetReportsAScriptFailureRecordedDuringTheRefresh() throws Exception {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      doAnswer(invocation -> {
         WorksheetService.ASSET_EXCEPTIONS.get().add(new ScriptException(
            "Script execution error in assembly: T\nTo fix: define F\nScript failed:\n" +
            "ReferenceError: F is not defined"));
         return new ArrayList<String>();
      }).when(sessions).mutate(anyString(), any(Principal.class), any());
      doAnswer(invocation -> {
         WorksheetService.ASSET_EXCEPTIONS.get().add(new ScriptException(
            "Script execution error in assembly: T\nTo fix: define F\nScript failed:\n" +
            "ReferenceError: F is not defined"));
         return new ArrayList<String>();
      }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      ViewsheetEditService service = new ViewsheetEditService(
         sessions, mock(ComposerObjectService.class), mock(ClipboardControllerService.class),
         mock(VSObjectPropertyService.class), mock(ViewsheetReadService.class),
         mock(ComposerGroupService.class), mock(GroupingService.class),
         mock(VSRefreshService.class), mock(CoreLifecycleService.class));

      List<String> warnings =
         service.apply("tok", principal(), request("refresh_viewsheet", null), "").warnings();

      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("assembly: T"), warnings.get(0));
      assertTrue(warnings.get(0).contains("F is not defined"), warnings.get(0));
   }

   /** Exposes {@code refreshService} -- for the refresh op tests. */
   private static ViewsheetEditService serviceWithRefresh(ViewsheetReadService reader,
                                                          VSRefreshService refreshService)
   {
      return serviceWithRefresh(mutatingSessions(), reader, refreshService);
   }

   private static ViewsheetSessionService mutatingSessions() {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return sessions;
   }

   private static ViewsheetEditService serviceWithRefresh(ViewsheetSessionService sessions,
                                                          ViewsheetReadService reader,
                                                          VSRefreshService refreshService)
   {
      return new ViewsheetEditService(sessions, mock(ComposerObjectService.class),
                                      mock(ClipboardControllerService.class),
                                      mock(VSObjectPropertyService.class), reader,
                                      mock(ComposerGroupService.class),
                                      mock(GroupingService.class), refreshService,
                                      mock(CoreLifecycleService.class));
   }

   /** Runs the mutation against a supplied runtime, for the guards that inspect the assembly. */
   private static ViewsheetEditService serviceWithRuntime(RuntimeViewsheet rvs,
                                                          ViewsheetReadService reader)
   {
      return serviceWithRuntime(rvs, reader, mock(ComposerObjectService.class));
   }

   private static ViewsheetEditService serviceWithRuntime(RuntimeViewsheet rvs,
                                                          ViewsheetReadService reader,
                                                          ComposerObjectService objects)
   {
      return serviceWithRuntime(rvs, reader, objects, mock(VSObjectPropertyService.class));
   }

   private static ViewsheetEditService serviceWithRuntime(RuntimeViewsheet rvs,
                                                          ViewsheetReadService reader,
                                                          ComposerObjectService objects,
                                                          VSObjectPropertyService propertyService)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, objects, mock(ClipboardControllerService.class),
                                      propertyService, reader,
                                      mock(ComposerGroupService.class),
                                      mock(GroupingService.class),
                                      mock(VSRefreshService.class),
                                      mock(CoreLifecycleService.class));
   }

   /** Runs the mutation against a supplied runtime with a supplied refresh service. */
   private static ViewsheetEditService serviceWithRuntimeAndRefresh(
      RuntimeViewsheet rvs, ViewsheetReadService reader, VSRefreshService refreshService)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, mock(ComposerObjectService.class),
                                      mock(ClipboardControllerService.class),
                                      mock(VSObjectPropertyService.class), reader,
                                      mock(ComposerGroupService.class),
                                      mock(GroupingService.class), refreshService,
                                      mock(CoreLifecycleService.class));
   }

   /** Runs the mutation against a supplied runtime with a supplied (verifiable) group service. */
   private static ViewsheetEditService serviceWithRuntimeAndGroups(RuntimeViewsheet rvs,
                                                                   ViewsheetReadService reader,
                                                                   ComposerGroupService groups)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, mock(ComposerObjectService.class),
                                      mock(ClipboardControllerService.class),
                                      mock(VSObjectPropertyService.class), reader, groups,
                                      mock(GroupingService.class), mock(VSRefreshService.class),
                                      mock(CoreLifecycleService.class));
   }

   private static ViewsheetEditService serviceWith(ComposerObjectService objects,
                                                   ClipboardControllerService clipboard,
                                                   ViewsheetReadService reader,
                                                   ComposerGroupService groups)
   {
      return serviceWith(objects, clipboard, reader, groups, mock(GroupingService.class));
   }

   /** Runs the mutation against a supplied runtime, for group_as_tab's GroupingService calls. */
   private static ViewsheetEditService serviceWithRuntimeAndGrouping(RuntimeViewsheet rvs,
                                                                     ViewsheetReadService reader,
                                                                     GroupingService grouping)
   {
      return serviceWithRuntimeAndGrouping(rvs, reader, grouping,
                                           mock(CoreLifecycleService.class));
   }

   /**
    * Exposes {@code coreLifecycleService} too -- for group_as_selection_container's
    * addDeleteVSObject call.
    */
   private static ViewsheetEditService serviceWithRuntimeAndGrouping(
      RuntimeViewsheet rvs, ViewsheetReadService reader, GroupingService grouping,
      CoreLifecycleService coreLifecycleService)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(rvs, "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, mock(ComposerObjectService.class),
                                      mock(ClipboardControllerService.class),
                                      mock(VSObjectPropertyService.class), reader,
                                      mock(ComposerGroupService.class), grouping,
                                      mock(VSRefreshService.class), coreLifecycleService);
   }

   private static ViewsheetEditService serviceWith(ComposerObjectService objects,
                                                   ClipboardControllerService clipboard,
                                                   ViewsheetReadService reader,
                                                   ComposerGroupService groups,
                                                   GroupingService grouping)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return null;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return null;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, objects, clipboard,
                                     mock(VSObjectPropertyService.class), reader, groups,
                                     grouping, mock(VSRefreshService.class),
                                     mock(CoreLifecycleService.class));
   }

   /** mutate() runs the mutation, then answers with the given warnings (Bug #78406). */
   private static ViewsheetEditService serviceWarning(List<String> warnings,
                                                      ComposerObjectService objects,
                                                      ClipboardControllerService clipboard,
                                                      ViewsheetReadService reader,
                                                      VSRefreshService refreshService)
   {
      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);

      try {
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return warnings;
         }).when(sessions).mutate(anyString(), any(Principal.class), any());
         doAnswer(invocation -> {
            ViewsheetSessionService.Mutation mutation = invocation.getArgument(2);
            mutation.run(mock(RuntimeViewsheet.class), "rt1", null);
            return warnings;
         }).when(sessions).mutateWithoutCheckpoint(anyString(), any(Principal.class), any());
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }

      return new ViewsheetEditService(sessions, objects, clipboard,
                                      mock(VSObjectPropertyService.class), reader,
                                      mock(ComposerGroupService.class),
                                      mock(GroupingService.class), refreshService,
                                      mock(CoreLifecycleService.class));
   }
}
