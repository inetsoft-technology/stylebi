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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TimeSliderVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.viewsheet.command.UpdateZIndexesCommand;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.viewsheet.service.VSCompositionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.awt.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith(MockitoExtension.class)
@Tag("core")
class GroupingServiceTest {
   @Mock RuntimeViewsheet rvs;
   @Mock CommandDispatcher dispatcher;
   @Mock CoreLifecycleService coreLifecycleService;
   @Mock VSLayoutService vsLayoutService;

   private Viewsheet parentVS;
   private GroupingService service;

   @BeforeEach
   void setUp() {
      service = new GroupingService(coreLifecycleService, vsLayoutService,
                                    new VSCompositionService());

      parentVS = new Viewsheet();
      parentVS.getVSAssemblyInfo().setName("parentVS");
   }

   /**
    * Adding a child to a bottom-tabs tab container must position the child above
    * the tab bar, using the child's actual pixel height.
    */
   @Test
   void addChildToBottomTabsPositionsAboveTabBar() throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      TabVSAssembly tab = new TabVSAssembly();
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      tabInfo.setName("Tab1");
      tabInfo.setBottomTabsValue(true);
      tabInfo.setPixelOffset(new Point(0, 300));
      tabInfo.setPixelSize(new Dimension(200, 30));
      tabInfo.setAssemblies(new String[0]);
      parentVS.addAssembly(tab);

      TextVSAssembly child = new TextVSAssembly();
      child.getVSAssemblyInfo().setName("Text1");
      child.getVSAssemblyInfo().setPixelOffset(new Point(50, 50));
      child.getVSAssemblyInfo().setPixelSize(new Dimension(200, 150));
      parentVS.addAssembly(child);

      service.groupComponents(rvs, tab, child, false, "", dispatcher);

      // child must be positioned so its bottom edge is flush with the tab bar top
      // y = tabY - childHeight = 300 - 150 = 150
      assertEquals(150, child.getVSAssemblyInfo().getPixelOffset().y,
                   "child must be positioned above tab bar (tabY - childHeight)");
   }

   /**
    * Adding a child to a top-tabs tab container must position the child below
    * the tab bar.
    */
   @Test
   void addChildToTopTabsPositionsBelowTabBar() throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      TabVSAssembly tab = new TabVSAssembly();
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      tabInfo.setName("Tab1");
      tabInfo.setPixelOffset(new Point(0, 100));
      tabInfo.setPixelSize(new Dimension(200, 30));
      tabInfo.setAssemblies(new String[0]);
      parentVS.addAssembly(tab);

      TextVSAssembly child = new TextVSAssembly();
      child.getVSAssemblyInfo().setName("Text1");
      child.getVSAssemblyInfo().setPixelOffset(new Point(50, 50));
      child.getVSAssemblyInfo().setPixelSize(new Dimension(200, 150));
      parentVS.addAssembly(child);

      service.groupComponents(rvs, tab, child, false, "", dispatcher);

      // child must be positioned below tab bar: y = tabY + tabHeight = 100 + 30 = 130
      assertEquals(130, child.getVSAssemblyInfo().getPixelOffset().y,
                   "child must be positioned below tab bar (tabY + tabHeight)");
   }

   /**
    * Adding an embedded viewsheet to a bottom-tabs tab container must use the
    * embedded viewsheet's actual computed size for positioning, not the (100, 20)
    * fallback.
    */
   @Test
   void addEmbeddedViewsheetToBottomTabsUsesCorrectSize() throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      TabVSAssembly tab = new TabVSAssembly();
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
      tabInfo.setName("Tab1");
      tabInfo.setBottomTabsValue(true);
      tabInfo.setPixelOffset(new Point(0, 400));
      tabInfo.setPixelSize(new Dimension(300, 30));
      tabInfo.setAssemblies(new String[0]);
      parentVS.addAssembly(tab);

      // Create an embedded viewsheet with a child at (0,0) size (250, 300).
      // After layout, the embedded VS's pixel size should be (250, 300).
      Viewsheet embeddedVS = new Viewsheet();
      embeddedVS.getVSAssemblyInfo().setName("Viewsheet1");

      TextVSAssembly innerChild = new TextVSAssembly();
      innerChild.getVSAssemblyInfo().setName("InnerText");
      innerChild.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      innerChild.getVSAssemblyInfo().setPixelSize(new Dimension(250, 300));
      embeddedVS.addAssembly(innerChild);

      parentVS.addAssembly(embeddedVS);
      // layout computes size from children and stores it on the info
      embeddedVS.layout();

      Dimension embeddedSize = embeddedVS.getPixelSize();
      assertEquals(300, embeddedSize.height,
                   "embedded VS pixel height must reflect child bounds");

      service.groupComponents(rvs, tab, embeddedVS, false, "", dispatcher);

      // child must be positioned using actual height (300), not fallback (20)
      // y = tabY - embeddedHeight = 400 - 300 = 100
      assertEquals(100, embeddedVS.getVSAssemblyInfo().getPixelOffset().y,
                   "embedded VS must be positioned using its actual height, not (100,20) fallback");
   }

   /**
    * Bug #81981: a group dragged into a tab takes the tab's z-index. Its children must be
    * renumbered above the group's new z-index, and the client told, or the group paints over
    * its own children until the next renumbering.
    */
   @Test
   void groupMovedIntoTabRenumbersItsChildren() throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      TabVSAssembly tab = new TabVSAssembly(parentVS, "Tab1");
      tab.getVSAssemblyInfo().setPixelOffset(new Point(0, 100));
      tab.getVSAssemblyInfo().setPixelSize(new Dimension(200, 30));
      tab.setAssemblies(new String[0]);
      parentVS.addAssembly(tab);

      TextVSAssembly text1 = new TextVSAssembly(parentVS, "Text1");
      text1.getVSAssemblyInfo().setPixelOffset(new Point(10, 300));
      text1.getVSAssemblyInfo().setPixelSize(new Dimension(100, 20));
      parentVS.addAssembly(text1);

      TextVSAssembly text2 = new TextVSAssembly(parentVS, "Text2");
      text2.getVSAssemblyInfo().setPixelOffset(new Point(10, 330));
      text2.getVSAssemblyInfo().setPixelSize(new Dimension(100, 20));
      parentVS.addAssembly(text2);

      GroupContainerVSAssembly group = new GroupContainerVSAssembly(parentVS, "Group1");
      group.getVSAssemblyInfo().setPixelOffset(new Point(10, 300));
      group.getVSAssemblyInfo().setPixelSize(new Dimension(100, 50));
      group.setAssemblies(new String[] { "Text1", "Text2" });
      parentVS.addAssembly(group);

      // set after addAssembly, which assigns its own z-index
      group.setZIndex(1);
      text1.setZIndex(2);
      text2.setZIndex(3);
      tab.setZIndex(51);

      service.groupComponents(rvs, tab, group, false, "", dispatcher);

      assertEquals(51, group.getZIndex(), "the group takes the tab's z-index");
      assertTrue(text1.getZIndex() > group.getZIndex(), "Text1 must be above its group");
      assertTrue(text2.getZIndex() > text1.getZIndex(), "Text2 keeps its order above Text1");
      verify(dispatcher).sendCommand(any(), any(UpdateZIndexesCommand.class));
   }

   /**
    * Verifies that calling layout() on an embedded viewsheet after addAssembly()
    * stores the correct pixel size computed from child bounds, replacing the
    * default (100, 20) from the AssemblyInfo constructor.
    */
   @Test
   void embeddedViewsheetLayoutSetsPixelSize() {
      Viewsheet parent = new Viewsheet();
      parent.getVSAssemblyInfo().setName("parent");

      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("Embedded1");

      TextVSAssembly text = new TextVSAssembly();
      text.getVSAssemblyInfo().setName("Text1");
      text.getVSAssemblyInfo().setPixelOffset(new Point(10, 20));
      text.getVSAssemblyInfo().setPixelSize(new Dimension(180, 250));
      embedded.addAssembly(text);

      parent.addAssembly(embedded);

      // Before layout, the pixel size is the default (100, 20) from AssemblyInfo
      Dimension before = embedded.getVSAssemblyInfo().getPixelSize();
      assertEquals(100, before.width, "default width before layout");
      assertEquals(20, before.height, "default height before layout");

      embedded.layout();

      Dimension after = embedded.getVSAssemblyInfo().getPixelSize();
      // bounds = bottomRight - upperLeft = (10+180, 20+250) - (10, 20) = (180, 250)
      assertEquals(180, after.width, "width must match child extent after layout");
      assertEquals(250, after.height, "height must match child extent after layout");
   }

   // nobody sized the box, so it is the tier box
   @Test
   void aNeverSizedMarkedListDroppedIntoAContainerTakesItsTierBox() throws Exception {
      assertEquals(208, droppedHeight(VizMark.MODERN_LIGHT, false));
   }

   // lane 36 + 6 rows of 28 + inset 16 + 16
   @Test
   void anAuthorSizedMarkedListDroppedIntoAContainerFitsItsRows() throws Exception {
      assertEquals(236, droppedHeight(VizMark.MODERN_LIGHT, true));
   }

   @Test
   void anUnmarkedListDroppedIntoAContainerKeepsTheLegacyHeight() throws Exception {
      assertEquals(140, droppedHeight(null, false));
   }

   @ParameterizedTest
   @EnumSource(VizMark.class)
   void aMarkedListDroppedIntoAContainerLosesItsCard(VizMark mark) throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(parentVS, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(mark);
      container.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      container.getVSAssemblyInfo().setPixelSize(new Dimension(300, 360));
      container.setAssemblies(new String[0]);
      parentVS.addAssembly(container);

      SelectionListVSAssembly list = new SelectionListVSAssembly(parentVS, "SelectionList1");
      parentVS.addAssembly(list);
      list.getSelectionListInfo().setVizMark(mark);
      list.getSelectionListInfo().initDefaultFormat();
      VSFormat card = list.getVSAssemblyInfo().getFormat().getDefaultFormat();
      assertNotNull(card.getBackgroundValue(), "precondition: a free-standing list is a card");
      assertEquals(mark == VizMark.MODERN_DARK ? 15 : 100, card.getAlphaValue(), "precondition");

      service.groupComponents(rvs, container, list, true, "", dispatcher);

      VSFormat def = list.getVSAssemblyInfo().getFormat().getDefaultFormat();
      assertNull(def.getBackgroundValue(), "the container is the card");
      assertEquals(100, def.getAlphaValue());
      assertEquals(new Insets(1, 0, 1, 0), def.getBordersValue(),
                   "the separators the drop writes survive");
   }

   @Test
   void aMarkedSliderDroppedIntoAContainerStoresItsBody() throws Exception {
      assertEquals(82, droppedSliderHeight(VizMark.MODERN_LIGHT, false, 60));
   }

   @Test
   void aHiddenMarkedSliderDroppedIntoAContainerKeepsItsLane() throws Exception {
      assertEquals(36, droppedSliderHeight(VizMark.MODERN_LIGHT, true, 60));
   }

   @Test
   void anUnmarkedSliderDroppedIntoAContainerKeepsItsHeight() throws Exception {
      assertEquals(60, droppedSliderHeight(null, false, 60));
   }

   private int droppedSliderHeight(VizMark mark, boolean hidden, int height) throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      parentVS.getViewsheetInfo().setVizDensity("comfortable");

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(parentVS, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(mark);
      container.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      container.getVSAssemblyInfo().setPixelSize(new Dimension(300, 360));
      container.setAssemblies(new String[0]);
      parentVS.addAssembly(container);

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(parentVS, "RangeSlider1");
      parentVS.addAssembly(slider);
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      info.setHidden(hidden);
      slider.setPixelSize(new Dimension(400, height));

      service.groupComponents(rvs, container, slider, true, "", dispatcher);

      return slider.getPixelSize().height;
   }

   private int droppedHeight(VizMark mark, boolean userSize) throws Exception {
      when(rvs.getViewsheet()).thenReturn(parentVS);
      parentVS.getViewsheetInfo().setVizDensity("comfortable");

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(parentVS, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(mark);
      container.getVSAssemblyInfo().setPixelOffset(new Point(0, 0));
      container.getVSAssemblyInfo().setPixelSize(new Dimension(300, 360));
      container.setAssemblies(new String[0]);
      parentVS.addAssembly(container);

      SelectionListVSAssembly list = new SelectionListVSAssembly(parentVS, "SelectionList1");
      parentVS.addAssembly(list);
      list.getSelectionListInfo().setVizMark(mark);
      list.getSelectionListInfo().initDefaultFormat();
      list.getSelectionListInfo().setListHeight(6);
      list.getSelectionListInfo().setUserSize(userSize);

      service.groupComponents(rvs, container, list, true, "", dispatcher);

      return list.getPixelSize().height;
   }
}
