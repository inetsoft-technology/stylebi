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
package inetsoft.web.composer.vs.controller;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.vslayout.AbstractLayout;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import inetsoft.util.Catalog;
import inetsoft.web.composer.model.vs.VSLayoutObjectModel;
import inetsoft.web.composer.vs.event.AddVSLayoutObjectEvent;
import inetsoft.web.viewsheet.model.VSFormatModel;
import inetsoft.web.viewsheet.model.VSObjectModel;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
@ExtendWith(MockitoExtension.class)
class VSLayoutServiceTest {

   @BeforeEach
   void setup() {
      service = new VSLayoutService();
   }

   @Test
   void bottomTabsSingleChildFillsContentBand() {
      Viewsheet vs = new Viewsheet();

      // tab assembly with bottomTabs enabled
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
      tabInfo.setBottomTabsValue(true);

      // child assembly
      TextVSAssembly child = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(child);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1"});

      when(rvs.getViewsheet()).thenReturn(vs);

      // mock the object model service to return models with known formats
      int childHeight = 80;
      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel childModel = mockObjectModel();
      VSFormatModel childFmt = childModel.getObjectFormat();
      childFmt.setPositions(0, 0, 200, childHeight);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      // child is cloned inside createObjectModel, so match by type
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(childModel);

      int layoutX = 100;
      int layoutY = 300;
      int layoutW = 400;
      int layoutH = 30;
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(layoutX, layoutY), new Dimension(layoutW, layoutH));

      VSLayoutObjectModel result = service.createObjectModel(rvs, layout, objectModelService);

      // top is the visual top of the tab area (no shift for bottom tabs)
      assertEquals(layoutY, result.top(),
         "model top should be the visual top (layout position)");
      assertEquals(layoutX, result.left());

      // child positioned at the visual top of the layout area
      assertEquals(layoutX, (int) childFmt.getLeft(),
         "child left should match layout position");
      assertEquals(layoutY, (int) childFmt.getTop(),
         "child top should be at the visual top of the layout area");
   }

   @Test
   void bottomTabsMultipleChildrenFlushWithTabBar() {
      Viewsheet vs = new Viewsheet();

      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
      tabInfo.setBottomTabsValue(true);

      TextVSAssembly child1 = new TextVSAssembly(vs, "Text1");
      TextVSAssembly child2 = new TextVSAssembly(vs, "Text2");
      vs.addAssembly(child1);
      vs.addAssembly(child2);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1", "Text2"});

      when(rvs.getViewsheet()).thenReturn(vs);

      int child1Height = 60;
      int child2Height = 120;

      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel childModel1 = mockObjectModel();
      VSObjectModel childModel2 = mockObjectModel();
      childModel1.getObjectFormat().setPositions(0, 0, 200, child1Height);
      childModel2.getObjectFormat().setPositions(0, 0, 200, child2Height);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(childModel1, childModel2);

      int layoutY = 300;
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(50, layoutY), new Dimension(400, 30));

      VSLayoutObjectModel result = service.createObjectModel(rvs, layout, objectModelService);

      // top is the visual top (no shift), same for all tab types
      assertEquals(layoutY, result.top(),
         "model top should be the visual top (layout position)");

      // the tab bar is drawn below the tallest child, so both children are
      // bottom-aligned to it rather than stacked at the visual top
      assertEquals(layoutY + (child2Height - child1Height),
         (int) childModel1.getObjectFormat().getTop(),
         "shorter child should be pushed down so its bottom meets the tab bar");
      assertEquals(layoutY,
         (int) childModel2.getObjectFormat().getTop(),
         "tallest child should start at the visual top of the layout area");
      assertEquals(layoutY + child2Height,
         (int) (childModel1.getObjectFormat().getTop() + child1Height),
         "child1 bottom should be flush with the tab bar");
      assertEquals(layoutY + child2Height,
         (int) (childModel2.getObjectFormat().getTop() + child2Height),
         "child2 bottom should be flush with the tab bar");
   }

   /**
    * Bug #76022 repro: a radio button (40px) sharing a bottom-tab container
    * with a gauge (140px) floated 100px above the tab strip.
    */
   @Test
   void bottomTabsShortChildFlushWithTabBar() {
      Viewsheet vs = new Viewsheet();

      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
      tabInfo.setBottomTabsValue(true);

      TextVSAssembly radio = new TextVSAssembly(vs, "Text1");
      TextVSAssembly gauge = new TextVSAssembly(vs, "Text2");
      vs.addAssembly(radio);
      vs.addAssembly(gauge);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1", "Text2"});

      when(rvs.getViewsheet()).thenReturn(vs);

      int radioHeight = 40;
      int gaugeHeight = 140;

      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel radioModel = mockObjectModel();
      VSObjectModel gaugeModel = mockObjectModel();
      radioModel.getObjectFormat().setPositions(0, 0, 200, radioHeight);
      gaugeModel.getObjectFormat().setPositions(0, 0, 140, gaugeHeight);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(radioModel, gaugeModel);

      int layoutY = 80;
      // height is the tab bar (24) plus the tallest child
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(80, layoutY), new Dimension(200, 164));

      service.createObjectModel(rvs, layout, objectModelService);

      assertEquals(layoutY + gaugeHeight - radioHeight,
         (int) radioModel.getObjectFormat().getTop(),
         "radio button should sit directly above the tab strip");
      assertEquals(layoutY,
         (int) gaugeModel.getObjectFormat().getTop(),
         "gauge fills the content band");
   }

   @Test
   void scriptSetBottomTabsPositionedCorrectly() {
      Viewsheet vs = new Viewsheet();

      // tab assembly with bottomTabs set via script (rValue only, dValue=false)
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
      tabInfo.setBottomTabs(true);

      TextVSAssembly child = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(child);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1"});

      when(rvs.getViewsheet()).thenReturn(vs);

      int childHeight = 80;
      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel childModel = mockObjectModel();
      childModel.getObjectFormat().setPositions(0, 0, 200, childHeight);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(childModel);

      int layoutX = 100;
      int layoutY = 300;
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(layoutX, layoutY), new Dimension(400, 30));

      VSLayoutObjectModel result = service.createObjectModel(rvs, layout, objectModelService);

      assertEquals(layoutY, result.top());
      assertEquals(layoutX, result.left());

      // child positioned at the visual top, same as dValue-set bottom tabs
      assertEquals(layoutX, (int) childModel.getObjectFormat().getLeft());
      assertEquals(layoutY, (int) childModel.getObjectFormat().getTop());
   }

   @Test
   void scriptOverrideToNonBottomTabsPositionedCorrectly() {
      Viewsheet vs = new Viewsheet();

      // dValue=true (UI), rValue=false (script override)
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getInfo();
      tabInfo.setBottomTabsValue(true);
      tabInfo.setBottomTabs(false);

      TextVSAssembly child = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(child);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1"});

      when(rvs.getViewsheet()).thenReturn(vs);

      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel childModel = mockObjectModel();
      childModel.getObjectFormat().setPositions(0, 0, 200, 80);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(childModel);

      int layoutY = 300;
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(50, layoutY), new Dimension(400, 30));

      VSLayoutObjectModel result = service.createObjectModel(rvs, layout, objectModelService);

      // rValue=false overrides dValue=true, so top tabs behavior
      assertEquals(layoutY, result.top(),
         "model top should not be shifted for script-overridden non-bottom tabs");

      // children should not be repositioned for non-bottom-tabs
      assertEquals(0, (int) childModel.getObjectFormat().getTop(),
         "child top should not be changed for non-bottom-tabs");
   }

   @Test
   void nonBottomTabsTopNotShifted() {
      Viewsheet vs = new Viewsheet();

      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      // bottomTabs defaults to false

      TextVSAssembly child = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(child);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{"Text1"});

      when(rvs.getViewsheet()).thenReturn(vs);

      VSObjectModel tabModel = mockObjectModel();
      VSObjectModel childModel = mockObjectModel();
      childModel.getObjectFormat().setPositions(0, 0, 200, 80);

      when(objectModelService.createModel(any(TabVSAssembly.class), eq(rvs))).thenReturn(tabModel);
      when(objectModelService.createModel(any(TextVSAssembly.class), eq(rvs)))
         .thenReturn(childModel);

      int layoutY = 300;
      VSAssemblyLayout layout = new VSAssemblyLayout(
         "Tab1", new Point(50, layoutY), new Dimension(400, 30));

      VSLayoutObjectModel result = service.createObjectModel(rvs, layout, objectModelService);

      // top should NOT be shifted for non-bottom tabs
      assertEquals(layoutY, result.top(),
         "model top should not be shifted for non-bottom tabs");
   }

   /**
    * Bug #76584 repro: a viewsheet that has never had a print layout configured has
    * LayoutInfo.printLayout == null. findViewsheetLayout must report that as "not found"
    * (Optional.empty()) rather than throwing NullPointerException via Optional.of(null).
    */
   @Test
   void findViewsheetLayoutReturnsEmptyForUnconfiguredPrintLayout() {
      Viewsheet vs = new Viewsheet();

      Optional<AbstractLayout> result = service.findViewsheetLayout(
         vs, Catalog.getCatalog().getString("Print Layout"));

      assertTrue(result.isEmpty(),
         "findViewsheetLayout should return Optional.empty() for a viewsheet with no " +
         "print layout configured yet, not throw NullPointerException");
   }

   /**
    * VAR-002 (Redmine #76629): getPageNumber(int, int) is a 1-indexed ceiling-division page
    * lookup that must special-case y &lt;= 0 back to page 1, since Math.ceil(0 / height) would
    * otherwise degenerate to 0.
    */
   @Test
   void getPageNumberIntOverloadHandlesTheOriginBoundary() {
      int pageHeight = 720;

      assertEquals(1, service.getPageNumber(0, pageHeight),
         "y=0 is still the first page, not the ceiling-division degenerate 0");
      assertEquals(1, service.getPageNumber(1, pageHeight));
      assertEquals(1, service.getPageNumber(pageHeight, pageHeight),
         "an object whose top edge exactly touches the page bottom is still that page -- "
         + "deliberate boundary-inclusive convention, not left untested by oversight");
      assertEquals(2, service.getPageNumber(pageHeight + 1, pageHeight));
      assertEquals(-1, service.getPageNumber(100, 0), "pageHeight=0 is not computable");
   }

   /**
    * Same VAR-002 boundary, via the VSAssemblyLayout/Dimension overload used by LayoutReadService.
    */
   @Test
   void getPageNumberLayoutOverloadHandlesTheOriginBoundary() {
      int pageHeight = 720;
      Dimension pageSize = new Dimension(500, pageHeight);

      assertEquals(1, service.getPageNumber(
         new VSAssemblyLayout("Text1", new Point(0, 0), new Dimension(30, 40)), pageSize),
         "y=0 is still the first page, not the ceiling-division degenerate 0");
      assertEquals(1, service.getPageNumber(
         new VSAssemblyLayout("Text1", new Point(0, 1), new Dimension(30, 40)), pageSize));
      assertEquals(1, service.getPageNumber(
         new VSAssemblyLayout("Text1", new Point(0, pageHeight), new Dimension(30, 40)), pageSize),
         "boundary-inclusive convention, same as the int overload");
      assertEquals(2, service.getPageNumber(
         new VSAssemblyLayout("Text1", new Point(0, pageHeight + 1), new Dimension(30, 40)),
         pageSize));
      assertEquals(-1, service.getPageNumber(
         new VSAssemblyLayout("Text1", new Point(0, 100), new Dimension(30, 40)),
         new Dimension(500, 0)), "pageSize.height=0 is not computable");
   }

   private VSObjectModel mockObjectModel() {
      VSObjectModel model = mock(VSObjectModel.class);
      VSFormatModel fmt = new VSFormatModel();
      lenient().when(model.getObjectFormat()).thenReturn(fmt);
      return model;
   }

   @Mock RuntimeViewsheet rvs;
   @Mock VSObjectModelFactoryService objectModelService;

   // a layout-only text is never reached by a dashboard density change, so it keeps the legacy height
   @Test
   void aLayoutTextKeepsTheLegacyHeightOnAMarkedDashboard() {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("comfortable");
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      AddVSLayoutObjectEvent event = new AddVSLayoutObjectEvent();
      event.setType(AbstractSheet.TEXT_ASSET);

      VSAssembly text = service.createVSAssembly(event, null, vs, "Text1");

      assertEquals(20, text.getVSAssemblyInfo().getPixelSize().height);
   }

   private VSLayoutService service;
}
