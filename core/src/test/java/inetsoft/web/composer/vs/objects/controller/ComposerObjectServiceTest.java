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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.ImageVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionTreeVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.event.CopyVSObjectsEvent;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.web.composer.vs.objects.event.ChangeRichTitleEvent;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.objects.event.LockVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.ResizeVSObjectEvent;
import inetsoft.web.composer.vs.objects.event.ResizeVSObjectTitleEvent;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
class ComposerObjectServiceTest {
   @BeforeEach
   void setup() throws Exception {
      service = new ComposerObjectService(vsObjectTreeService, coreLifecycleService,
                                          engine, assemblyHandler, objectModelService,
                                          vsObjectService, vsCompositionService);
   }

   @Test
   void imageLockTest() throws Exception {
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(assembly);
      when(event.getName()).thenReturn("Assembly1");

      service.changeLockState(runtimeViewsheetRef.getRuntimeId(), event, principal, dispatcher);
      verify(vsObjectTreeService, times(1)).getObjectTree(rvs);
   }

   /**
    * Resizing a child from the top edge (y changes but bottom stays fixed) must not displace
    * the tab bar in bottom-tabs mode. move() translates the tab bar by the child's top-Y
    * delta; the correction block must undo that shift so the bar stays flush with the
    * child's unchanged bottom edge.
    */
   @Test
   void resizeChildTopEdgeInBottomTabsKeepsTabBarAtChildBottom() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");

      TabVSAssembly tab = new TabVSAssembly();
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      tabInfo.setName("Tab1");
      tabInfo.setBottomTabsValue(true);
      tabInfo.setPixelOffset(new Point(0, 100)); // tab bar initially at y=100
      tabInfo.setPixelSize(new Dimension(200, 30));
      vs.addAssembly(tab);

      TextVSAssembly child = new TextVSAssembly();
      child.getVSAssemblyInfo().setName("Text1");
      child.getVSAssemblyInfo().setPixelOffset(new Point(0, 50)); // bottom = 50+50 = 100
      child.getVSAssemblyInfo().setPixelSize(new Dimension(200, 50));
      vs.addAssembly(child);
      tabInfo.setAssemblies(new String[]{"Text1"});

      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);

      // Drag top edge up: y 50→30, height 50→70; bottom edge stays at 100
      ResizeVSObjectEvent resizeEvent = new ResizeVSObjectEvent();
      resizeEvent.setName("Text1");
      resizeEvent.setxOffset(0);
      resizeEvent.setyOffset(30);
      resizeEvent.setWidth(200);
      resizeEvent.setHeight(70);

      service.resizeObject(runtimeViewsheetRef.getRuntimeId(), resizeEvent, principal, dispatcher, "/test");

      // Tab bar must still be at y=100 (child bottom edge did not change)
      assertEquals(100, tabInfo.getPixelOffset().y);
      // Child must be at y=30 with its new height — move() placed it correctly
      assertEquals(30, child.getVSAssemblyInfo().getPixelOffset().y);
   }

   /**
    * Bug #77865: ctrl-drag copy of an image whose uploaded image is missing must not put a
    * null image into the viewsheet, which would make every later save fail.
    */
   @Test
   void copyImageWithMissingUploadKeepsViewsheetSavable() throws Exception {
      Viewsheet vs = new Viewsheet();
      ImageVSAssembly image = new ImageVSAssembly(vs, "Image1");
      ((ImageVSAssemblyInfo) image.getInfo()).setImageValue(ImageVSAssemblyInfo.UPLOADED_IMAGE + "reg.png");
      vs.addAssembly(image);
      vs.addUploadedImage("reg.png", new byte[] { 1, 2, 3 });
      // the image is deleted in the image dialog, Image1 still refers to it
      vs.removeUploadedImage("reg.png");

      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);

      CopyVSObjectsEvent copyEvent = new CopyVSObjectsEvent();
      copyEvent.setObjects(new String[] { "Image1" });
      copyEvent.setxOffset(200);
      copyEvent.setyOffset(200);

      service.copyObject("vs1", copyEvent, principal, dispatcher, "/test");

      assertEquals(2, Arrays.stream(vs.getAssemblies())
         .filter(ImageVSAssembly.class::isInstance).count());
      // saving the viewsheet (and its undo checkpoints) must still work
      assertDoesNotThrow(() -> writeXml(vs));
      assertDoesNotThrow(() -> writeXml(vs.clone()));
      // no phantom entry for the missing image in the image dialog
      assertArrayEquals(new String[0], vs.getUploadedImageNames());
   }

   private static String writeXml(Viewsheet vs) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      vs.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   @Test
   void aDraggedContainerIsFlaggedButNotItsChildren() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");

      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getVSAssemblyInfo().setPixelSize(new Dimension(300, 30));
      vs.addAssembly(list);

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "CurrentSelection1");
      container.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      container.getVSAssemblyInfo().setPixelSize(new Dimension(300, 360));
      vs.addAssembly(container);
      container.setAssemblies(new String[] { "SelectionList1" });

      resize(vs, "CurrentSelection1", 300, 240);

      assertTrue(container.getVSAssemblyInfo().isUserSize());
      assertFalse(list.getVSAssemblyInfo().isUserSize(), "its re-widened children are not the author's");
   }

   @Test
   void aTallerTextInputIsFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextInputVSAssembly input = new TextInputVSAssembly(vs, "TextInput1");
      input.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      input.getVSAssemblyInfo().setPixelSize(new Dimension(100, 30));
      vs.addAssembly(input);

      resize(vs, "TextInput1", 100, 44);

      assertTrue(input.getVSAssemblyInfo().isUserSize());
   }

   @Test
   void aWiderTextInputIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextInputVSAssembly input = new TextInputVSAssembly(vs, "TextInput1");
      input.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      input.getVSAssemblyInfo().setPixelSize(new Dimension(100, 30));
      vs.addAssembly(input);

      resize(vs, "TextInput1", 300, 30);

      assertFalse(input.getVSAssemblyInfo().isUserSize(), "density owns only the height");
   }

   @Test
   void aDraggedListIsFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      list.getVSAssemblyInfo().setPixelSize(new Dimension(132, 208));
      vs.addAssembly(list);

      resize(vs, "SelectionList1", 100, 120);

      assertTrue(list.getVSAssemblyInfo().isUserSize());
   }

   @Test
   void aListResizedToItsOwnSizeIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      list.getVSAssemblyInfo().setPixelSize(new Dimension(132, 208));
      vs.addAssembly(list);

      resize(vs, "SelectionList1", 132, 208);

      assertFalse(list.getVSAssemblyInfo().isUserSize(), "a position-only change is not the author's size");
   }

   @Test
   void aTextInputResizedToItsOwnSizeIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextInputVSAssembly input = new TextInputVSAssembly(vs, "TextInput1");
      input.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      input.getVSAssemblyInfo().setPixelSize(new Dimension(100, 30));
      vs.addAssembly(input);

      resize(vs, "TextInput1", 100, 30);

      assertFalse(input.getVSAssemblyInfo().isUserSize(), "a position-only change is not the author's size");
   }

   @Test
   void aDraggedTreeIsFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "SelectionTree1");
      tree.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      tree.getVSAssemblyInfo().setPixelSize(new Dimension(132, 208));
      vs.addAssembly(tree);

      resize(vs, "SelectionTree1", 100, 120);

      assertTrue(tree.getVSAssemblyInfo().isUserSize());
   }

   @Test
   void aDraggedCalendarIsFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      calendar.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      calendar.getVSAssemblyInfo().setPixelSize(new Dimension(300, 332));
      vs.addAssembly(calendar);

      resize(vs, "Calendar1", 300, 400);

      assertTrue(calendar.getVSAssemblyInfo().isUserSize());
   }

   @Test
   void aCalendarResizedToItsOwnSizeIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      calendar.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      calendar.getVSAssemblyInfo().setPixelSize(new Dimension(300, 332));
      vs.addAssembly(calendar);

      resize(vs, "Calendar1", 300, 332);

      assertFalse(calendar.getVSAssemblyInfo().isUserSize(), "a position-only change is not the author's size");
   }

   @Test
   void aDraggedTableIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      table.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      table.getVSAssemblyInfo().setPixelSize(new Dimension(400, 200));
      vs.addAssembly(table);

      resize(vs, "Table1", 300, 150);

      assertFalse(table.getVSAssemblyInfo().isUserSize(), "a type without a density size stays clean");
   }

   @Test
   void aTallerTextIsFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      text.getVSAssemblyInfo().setPixelSize(new Dimension(100, 28));
      vs.addAssembly(text);

      resize(vs, "Text1", 100, 44);

      assertTrue(text.getVSAssemblyInfo().isUserSize());
   }

   @Test
   void aWiderTextIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      text.getVSAssemblyInfo().setPixelSize(new Dimension(100, 28));
      vs.addAssembly(text);

      resize(vs, "Text1", 300, 28);

      assertFalse(text.getVSAssemblyInfo().isUserSize(), "density owns only the height");
   }

   @Test
   void anAutoSizeTextIsNotFlagged() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setAutoSizeValue(true);
      text.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      text.getVSAssemblyInfo().setPixelSize(new Dimension(100, 20));
      vs.addAssembly(text);

      resize(vs, "Text1", 200, 40);

      assertFalse(text.getVSAssemblyInfo().isUserSize(), "an auto-size text takes no density size");
   }

   // a 36/32/28 lane over 28/24/20 rows inside 16/12/8 of inset on each edge: six whole rows
   @ParameterizedTest
   @CsvSource({ "comfortable, 236", "compact, 200", "dense, 164" })
   void aDraggedMarkedListStoresTheRowsItsBoxHolds(String density, int height) throws Exception {
      Viewsheet vs = tierViewsheet(density);
      SelectionListVSAssembly list = markedList(vs);
      list.getSelectionListInfo().setListHeight(10);

      resize(vs, "SelectionList1", list.getPixelSize().width, height);

      assertEquals(6, list.getSelectionListInfo().getListHeight());
   }

   // ten rows would rebuild 348, and a box nobody sized 208
   @Test
   void aDraggedMarkedListRebuildsTheBoxItWasDraggedTo() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);
      list.getSelectionListInfo().setListHeight(10);

      resize(vs, "SelectionList1", 132, 236);

      assertTrue(list.getSelectionListInfo().isUserSize());
      assertEquals(236, list.getSelectionListInfo().getContainedListHeight(),
                   "what a container expand and a switch back from Dropdown rebuild");
   }

   @Test
   void aMarkedListDraggedBelowOneRowKeepsOne() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);

      resize(vs, "SelectionList1", 132, 70);

      assertEquals(1, list.getSelectionListInfo().getListHeight(), "70 - 36 - 32 leaves 2px");
   }

   // Align and Distribute resend the height unchanged, and a width drag changes no row
   @Test
   void aMarkedListWhoseHeightIsUnchangedKeepsItsRows() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);
      list.getSelectionListInfo().setListHeight(9);

      resize(vs, "SelectionList1", 300, 208);

      assertEquals(9, list.getSelectionListInfo().getListHeight());
   }

   // a width drag claims no box: it stays the tier box a switch from Dropdown rebuilds
   @Test
   void aWidenedMarkedListStaysNeverSized() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);
      SelectionListVSAssemblyInfo info = list.getSelectionListInfo();
      assertEquals(new Dimension(132, 208), info.getPixelSize());

      resize(vs, "SelectionList1", 200, 208);

      assertFalse(info.isUserSize());
      assertEquals(6, info.getListHeight());
      assertEquals(208, info.getContainedListHeight());
   }

   // Align and Match Width move or re-widen a box and resend its height
   @Test
   void anArrangeThatKeepsTheHeightDoesNotFlagAMarkedList() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);

      resize(vs, "SelectionList1", 40, 60, 300, 208);

      assertFalse(list.getSelectionListInfo().isUserSize());
      assertEquals(208, list.getSelectionListInfo().getContainedListHeight());
   }

   @Test
   void aWidenedMarkedTreeOpensToItsTierBox() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "SelectionTree1");
      SelectionTreeVSAssemblyInfo info = tree.getSelectionTreeInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setPixelOffset(new Point(0, 0));
      vs.addAssembly(tree);
      assertEquals(new Dimension(132, 208), info.getPixelSize());

      resize(vs, "SelectionTree1", 200, 208);

      assertFalse(info.isUserSize());
      assertEquals(208, info.getContainedListHeight());
   }

   // the rule is the type's, not the mark's; the unmarked rows are written as before
   @Test
   void aWidenedUnmarkedListIsNotFlaggedAndKeepsTheLegacyRows() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = unmarkedList(vs);
      list.getVSAssemblyInfo().setPixelSize(new Dimension(100, 120));

      resize(vs, "SelectionList1", 200, 120);

      assertFalse(list.getVSAssemblyInfo().isUserSize());
      assertEquals(5, list.getSelectionListInfo().getListHeight(), "(120 - 20) / 20");
   }

   // a dropdown's box is its title lane and its rows are the author's Height; Arrange can still
   // stretch the box
   @Test
   void aStretchedMarkedDropdownKeepsTheAuthorsRows() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);
      SelectionListVSAssemblyInfo info = list.getSelectionListInfo();
      info.setShowTypeValue(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setListHeight(10);
      info.setPixelSize(new Dimension(132, 30));

      resize(vs, "SelectionList1", 132, 400);

      assertEquals(10, info.getListHeight());
   }

   // the lane grows by 10 and the box with it: 212 - 40 - 32 holds five 28px rows, which rebuild
   // the box as dragged
   @Test
   void aTitleLaneDragFitsAMarkedListsRowsToItsBox() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = markedList(vs);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      ResizeVSObjectTitleEvent event = new ResizeVSObjectTitleEvent();
      event.setName("SelectionList1");
      event.setxOffset(0);
      event.setyOffset(0);
      event.setWidth(132);
      event.setHeight(212);
      event.setTitleHeight(40);

      service.resizeObjectTitle(runtimeViewsheetRef.getRuntimeId(), event, principal, dispatcher,
                                "/test");

      assertEquals(5, list.getSelectionListInfo().getListHeight());
      assertEquals(212, list.getSelectionListInfo().getContainedListHeight());
   }

   // the list's own mark decides, not the dashboard's density: (230 - 20) / 20, written even for
   // an unchanged size, exactly as before
   @Test
   void anUnmarkedListKeepsTheLegacyRowCount() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = unmarkedList(vs);
      list.getVSAssemblyInfo().setPixelSize(new Dimension(100, 230));

      resize(vs, "SelectionList1", 100, 230);

      assertEquals(10, list.getSelectionListInfo().getListHeight());
   }

   @Test
   void anUnmarkedListNoTallerThanItsTitleIsNotWritten() throws Exception {
      Viewsheet vs = tierViewsheet("comfortable");
      SelectionListVSAssembly list = unmarkedList(vs);

      resize(vs, "SelectionList1", 100, 20);

      assertEquals(6, list.getSelectionListInfo().getListHeight());
   }

   @Test
   void aDraftIsStoredAndRefreshed() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");

      changeRichTitle(vs, "Chart1", draft, false);

      RichTitle stored = chart.getChartInfo().getRichTitle();
      assertNotNull(stored);
      assertEquals("Sales", ((TextRun) stored.getRuns().get(0)).getValue().getDValue());
      verify(coreLifecycleService, times(1)).refreshVSAssembly(rvs, chart, dispatcher);
   }

   @Test
   void aFirstRichTitleClearsTheAuthorHeight() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setUserTitleHeight(true);
      chart.getChartInfo().setTitleHeightValue(60);

      changeRichTitle(vs, "Chart1", RichTitleDrafts.fromPlain("Sales"), false);

      assertFalse(chart.getChartInfo().isUserTitleHeight());
   }

   @Test
   void replacingARichTitleKeepsTheAuthorHeight() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("A")));
      chart.getChartInfo().setUserTitleHeight(true);
      chart.getChartInfo().setTitleHeightValue(60);

      changeRichTitle(vs, "Chart1", RichTitleDrafts.fromPlain("B"), false);

      assertTrue(chart.getChartInfo().isUserTitleHeight());
      assertEquals(60, chart.getChartInfo().getTitleHeightValue());
   }

   @Test
   void convertingToPlainStoresTheD7Value() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("=revenue")));

      changeRichTitle(vs, "Chart1", null, true);

      assertEquals("=revenue", chart.getChartInfo().getTitleValue());
      assertNull(chart.getChartInfo().getRichTitle());

      RichTitleDraft two = RichTitleDrafts.fromPlain("Revenue");
      RichTitleDraft.Column column = new RichTitleDraft.Column();
      two.getColumns().add(column);
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      cell.setCol(1);
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setId("r2");
      run.setValue("Q3");
      cell.getRuns().add(run);
      two.getCells().add(cell);
      chart.getChartInfo().setRichTitle(RichTitleDrafts.toRichTitle(two));

      changeRichTitle(vs, "Chart1", null, true);

      assertEquals("Revenue · Q3", chart.getChartInfo().getTitleValue());
      assertNull(chart.getChartInfo().getRichTitle());
   }

   @Test
   void convertingToPlainTakesTheDraftsSingleRunAsWritten() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Stored")));

      changeRichTitle(vs, "Chart1", RichTitleDrafts.fromPlain("=edited"), true);

      assertEquals("=edited", chart.getChartInfo().getTitleValue());
      assertNull(chart.getChartInfo().getRichTitle());
      verify(coreLifecycleService, times(1)).refreshVSAssembly(rvs, chart, dispatcher);
   }

   @Test
   void convertingToPlainFlattensTheDraftsRuns() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setRichTitle(
         RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Stored")));
      RichTitleDraft two = RichTitleDrafts.fromPlain("Revenue");
      two.getColumns().add(new RichTitleDraft.Column());
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      cell.setCol(1);
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setId("r2");
      run.setValue("Q4");
      cell.getRuns().add(run);
      two.getCells().add(cell);

      changeRichTitle(vs, "Chart1", two, true);

      assertEquals("Revenue · Q4", chart.getChartInfo().getTitleValue());
      assertNull(chart.getChartInfo().getRichTitle());
   }

   @Test
   void anEventWithNoDraftThatIsNotAConversionDoesNothing() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      chart.getChartInfo().setUserTitleHeight(true);

      changeRichTitle(vs, "Chart1", null, false);

      assertNull(chart.getChartInfo().getRichTitle());
      assertTrue(chart.getChartInfo().isUserTitleHeight());
      verify(coreLifecycleService, never()).refreshVSAssembly(any(), any(VSAssembly.class), any());
   }

   @Test
   void anUnmarkedChartIsRefused() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, false);

      changeRichTitle(vs, "Chart1", RichTitleDrafts.fromPlain("Sales"), false);

      assertNull(chart.getChartInfo().getRichTitle());
      verify(coreLifecycleService, never()).refreshVSAssembly(any(), any(VSAssembly.class), any());
   }

   @Test
   void aMissingChartIsIgnored() throws Exception {
      Viewsheet vs = new Viewsheet();
      richChart(vs, true);

      changeRichTitle(vs, "Nope", RichTitleDrafts.fromPlain("Sales"), false);

      verify(coreLifecycleService, never()).refreshVSAssembly(any(), any(VSAssembly.class), any());
   }

   @Test
   void theIdsSentAreKept() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = richChart(vs, true);
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      draft.getCells().get(0).getRuns().get(0).setId("r9");

      changeRichTitle(vs, "Chart1", draft, false);

      assertEquals("r9", chart.getChartInfo().getRichTitle().getRuns().get(0).getId());
   }

   private static ChartVSAssembly richChart(Viewsheet vs, boolean marked) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getChartInfo().setVizMark(marked ? VizMark.MODERN_LIGHT : null);
      vs.addAssembly(chart);
      return chart;
   }

   private void changeRichTitle(Viewsheet vs, String name, RichTitleDraft draft, boolean toPlain)
      throws Exception
   {
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(name);
      event.setDraft(draft);
      event.setToPlain(toPlain);
      service.changeRichTitle(runtimeViewsheetRef.getRuntimeId(), event, principal, dispatcher);
   }

   private static Viewsheet tierViewsheet(String density) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      vs.getViewsheetInfo().setVizDensity(density);
      return vs;
   }

   // the composer's creation order: the mark, then the default format, which runs the seed
   private static SelectionListVSAssembly markedList(Viewsheet vs) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getSelectionListInfo().setVizMark(VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().initDefaultFormat();
      list.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      vs.addAssembly(list);
      return list;
   }

   // pinned, because construction takes the host's mark
   private static SelectionListVSAssembly unmarkedList(Viewsheet vs) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getSelectionListInfo().setVizMark(null);
      list.getSelectionListInfo().initDefaultFormat();
      list.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      vs.addAssembly(list);
      return list;
   }

   private void resize(Viewsheet vs, String name, int width, int height) throws Exception {
      resize(vs, name, 0, 0, width, height);
   }

   // Bug #85437 (G4): the Composer never resizes a Date field below its closed field height (26
   // at compact) or the minimum width 120; a Classic calendar has no such floor
   @Test
   void aDateFieldIsNotResizedBelowItsClosedFieldHeightAndMinimumWidth() throws Exception {
      Viewsheet vs = tierViewsheet("compact");
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setDateControlValue("field");
      info.setPixelSize(new Dimension(300, 26));
      vs.addAssembly(calendar);

      resize(vs, "Calendar1", 0, 0, 80, 10);

      assertEquals(new Dimension(120, 26), info.getPixelSize());
   }

   @Test
   void aDateFieldWithASmallerStoredHeightKeepsItWhenOnlyTheWidthIsResized() throws Exception {
      Viewsheet vs = tierViewsheet("compact");
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setDateControlValue("field");
      info.setPixelSize(new Dimension(300, 18));
      vs.addAssembly(calendar);

      resize(vs, "Calendar1", 0, 0, 340, 18);

      assertEquals(new Dimension(340, 18), info.getPixelSize());
   }

   @Test
   void aClassicCalendarHasNoDateFieldFloor() throws Exception {
      Viewsheet vs = tierViewsheet("compact");
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setPixelSize(new Dimension(300, 300));
      vs.addAssembly(calendar);

      resize(vs, "Calendar1", 0, 0, 80, 10);

      assertEquals(new Dimension(80, 10), info.getPixelSize());
   }

   private void resize(Viewsheet vs, String name, int x, int y, int width, int height)
      throws Exception
   {
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      ResizeVSObjectEvent event = new ResizeVSObjectEvent();
      event.setName(name);
      event.setxOffset(x);
      event.setyOffset(y);
      event.setWidth(width);
      event.setHeight(height);
      service.resizeObject(runtimeViewsheetRef.getRuntimeId(), event, principal, dispatcher, "/test");
   }

   @Mock RuntimeViewsheetRef runtimeViewsheetRef;
   @Mock VSObjectTreeService vsObjectTreeService;
   @Mock
   CoreLifecycleService coreLifecycleService;
   @Mock ViewsheetService engine;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock VSAssembly assembly;
   @Mock LockVSObjectEvent event;
   @Mock Principal principal;
   @Mock CommandDispatcher dispatcher;
   @Mock VSAssemblyInfoHandler assemblyHandler;
   @Mock VSObjectModelFactoryService objectModelService;
   @Mock VSObjectService vsObjectService;
   @Mock VSCompositionService vsCompositionService;

   private ComposerObjectService service;
}
