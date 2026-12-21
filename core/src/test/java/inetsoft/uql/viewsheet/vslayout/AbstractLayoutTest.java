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
package inetsoft.uql.viewsheet.vslayout;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for tab positioning in {@link AbstractLayout#apply(Viewsheet)}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class AbstractLayoutTest {
   /**
    * Bug #76022: children of a bottom-tabs container must end flush with the
    * top of the tab bar. Only the tallest child fills the content band, so a
    * shorter child (a radio button next to a gauge) used to float above it.
    */
   @Test
   void applyBottomTabsChildrenFlushWithTabBar() {
      Viewsheet applied = createTabLayout().apply(createTabViewsheet(true));

      // tab bar goes at the end of the content band
      int tabBarY = LAYOUT_Y + TALL_HEIGHT;
      assertEquals(tabBarY, layoutTop(applied, "Tab1"), "tab bar position");

      assertEquals(LAYOUT_Y, layoutTop(applied, "Tall"),
                   "tallest child fills the content band");
      assertEquals(tabBarY - SHORT_HEIGHT, layoutTop(applied, "Short"),
                   "shorter child should be pushed down against the tab bar");
   }

   @Test
   void applyTopTabsChildrenBelowTabBar() {
      Viewsheet applied = createTabLayout().apply(createTabViewsheet(false));

      assertEquals(LAYOUT_Y, layoutTop(applied, "Tab1"), "tab bar position");
      assertEquals(LAYOUT_Y + TAB_HEIGHT, layoutTop(applied, "Tall"),
                   "children sit below the tab bar");
      assertEquals(LAYOUT_Y + TAB_HEIGHT, layoutTop(applied, "Short"),
                   "children sit below the tab bar");
   }

   private ViewsheetLayout createTabLayout() {
      ViewsheetLayout layout = new ViewsheetLayout();
      layout.setVSAssemblyLayouts(List.of(
         new VSAssemblyLayout("Tab1", new Point(LAYOUT_X, LAYOUT_Y),
                              new Dimension(200, TAB_HEIGHT + TALL_HEIGHT))));

      return layout;
   }

   private Viewsheet createTabViewsheet(boolean bottomTabs) {
      Viewsheet vs = new Viewsheet();

      TextVSAssembly tall = new TextVSAssembly(vs, "Tall");
      tall.setPixelOffset(new Point(160, 204));
      tall.setPixelSize(new Dimension(140, TALL_HEIGHT));

      TextVSAssembly shrt = new TextVSAssembly(vs, "Short");
      shrt.setPixelOffset(new Point(160, 304));
      shrt.setPixelSize(new Dimension(200, SHORT_HEIGHT));

      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setPixelOffset(new Point(160, 344));
      tab.setPixelSize(new Dimension(200, TAB_HEIGHT));
      ((TabVSAssemblyInfo) tab.getInfo()).setBottomTabsValue(bottomTabs);

      vs.addAssembly(tall);
      vs.addAssembly(shrt);
      vs.addAssembly(tab);
      tab.setAssemblies(new String[]{ "Tall", "Short" });

      return vs;
   }

   private int layoutTop(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo()
         .getLayoutPosition().y;
   }

   private static final int LAYOUT_X = 80;
   private static final int LAYOUT_Y = 80;
   private static final int TAB_HEIGHT = 24;
   private static final int TALL_HEIGHT = 140;
   private static final int SHORT_HEIGHT = 40;

   // nobody sized the box, so it is the tier box
   @Test
   void aMarkedContainedListTakesItsTierHeightInADeviceLayout() {
      Viewsheet applied = containerLayout().apply(containerViewsheet(VizMark.MODERN_LIGHT, false));
      // comfortable tier box: inset 16 + lane 36 + 5 rows of 28 + inset 16 (C1f, 84709)
      assertEquals(208, layoutHeight(applied, "SelectionList1"));
   }

   // lane 36 (C1f, 84709) + 6 rows of 28 + inset 16 + 16
   @Test
   void anAuthorSizedMarkedContainedListFitsItsRowsInADeviceLayout() {
      Viewsheet applied = containerLayout().apply(containerViewsheet(VizMark.MODERN_LIGHT, true));
      assertEquals(236, layoutHeight(applied, "SelectionList1"));
   }

   // 6 rows of defh with no title, as before
   @Test
   void anUnmarkedContainedListKeepsTheLegacyDeviceLayoutHeight() {
      Viewsheet applied = containerLayout().apply(containerViewsheet(null, false));
      assertEquals(6 * AssetUtil.defh, layoutHeight(applied, "SelectionList1"));
   }

   // stored at the old 20px lane; read as open it would take listHeight x defh
   @Test
   void aMarkedCollapsedSliderKeepsItsHeightInADeviceLayout() {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("comfortable");

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "RangeSlider1");
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setListHeight(2);
      info.setHidden(true);
      slider.setPixelOffset(new Point(160, 230));
      slider.setPixelSize(new Dimension(300, 20));

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      container.setPixelOffset(new Point(160, 200));
      container.setPixelSize(new Dimension(300, 360));

      vs.addAssembly(slider);
      vs.addAssembly(container);
      container.setAssemblies(new String[]{ "RangeSlider1" });

      Viewsheet applied = containerLayout().apply(vs);
      assertEquals(20, layoutHeight(applied, "RangeSlider1"));
   }

   @Test
   void aMarkedExpandedSliderTakesItsBodyInADeviceLayout() {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("comfortable");

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      container.setPixelOffset(new Point(160, 200));
      container.setPixelSize(new Dimension(300, 360));

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "RangeSlider1");
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setListHeight(2);
      info.setHidden(false);
      slider.setPixelOffset(new Point(160, 230));
      slider.setPixelSize(new Dimension(300, 112));

      vs.addAssembly(container);
      vs.addAssembly(slider);
      container.setAssemblies(new String[]{ "RangeSlider1" });

      Viewsheet applied = containerLayout().apply(vs);
      assertEquals(82, layoutHeight(applied, "RangeSlider1"));
   }

   private ViewsheetLayout containerLayout() {
      ViewsheetLayout layout = new ViewsheetLayout();
      layout.setVSAssemblyLayouts(List.of(
         new VSAssemblyLayout("CurrentSelection1", new Point(LAYOUT_X, LAYOUT_Y),
                              new Dimension(300, 360))));
      return layout;
   }

   private Viewsheet containerViewsheet(VizMark mark, boolean userSize) {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("comfortable");

      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelectionList1");
      list.getSelectionListInfo().setVizMark(mark);
      list.getSelectionListInfo().initDefaultFormat();
      list.getSelectionListInfo().setListHeight(6);
      list.getSelectionListInfo().setUserSize(userSize);
      list.setPixelOffset(new Point(160, 230));
      list.setPixelSize(new Dimension(300, 150));

      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "CurrentSelection1");
      container.getVSAssemblyInfo().setVizMark(mark);
      container.setPixelOffset(new Point(160, 200));
      container.setPixelSize(new Dimension(300, 360));

      vs.addAssembly(list);
      vs.addAssembly(container);
      container.setAssemblies(new String[]{ "SelectionList1" });
      return vs;
   }

   private int layoutHeight(Viewsheet vs, String name) {
      return ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo().getLayoutSize().height;
   }
}
