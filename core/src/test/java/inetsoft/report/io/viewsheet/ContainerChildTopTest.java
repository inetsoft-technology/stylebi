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
package inetsoft.report.io.viewsheet;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ContainerChildTopTest {
   private static final String[] CHILDREN = { "L1", "S1", "L2", "S2" };

   // the lane is the comfortable 36 (C1i, 84709): 38 + lane + two out rows of one lane = 146, then the
   // dropdown (a lane, 36), the slider (40 + lane = 76) and the stored 230 list
   @Test
   void exportDrawsAMarkedContainersChildrenWhereTheBrowserStacksThem() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT);
      assertArrayEquals(new float[] { 146, 182, 258, 488 }, exportTops(container));
   }

   @Test
   void exportDrawsAnUnmarkedContainersChildrenAsBefore() {
      CurrentSelectionVSAssembly container = container(null);
      assertArrayEquals(new float[] { 98, 118, 178, 318 }, exportTops(container));
   }

   @Test
   void drawnHeightsAreUnchanged() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT);
      int[] heights = new int[CHILDREN.length];

      for(int i = 0; i < CHILDREN.length; i++) {
         heights[i] = CoordinateHelper.getAssemblySize(child(container, CHILDREN[i]), null).height;
      }

      assertArrayEquals(new int[] { 36, 76, 230, 36 }, heights);
   }

   // the legacy stacking ignores a slider's lane; out of scope, and its exports still read it
   @Test
   void anUnmarkedContainerKeepsItsLegacyStacking() {
      CurrentSelectionVSAssembly container = container(null);
      container.layout();
      assertArrayEquals(new int[] { 98, 118, 158, 298 }, storedTops(container));
   }

   @Test
   void theContainerOwnsTheRule() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT);
      float[] tops = new float[CHILDREN.length];

      for(int i = 0; i < CHILDREN.length; i++) {
         tops[i] = container.getChildTop(child(container, CHILDREN[i]), 38);
      }

      assertArrayEquals(new float[] { 146, 182, 258, 488 }, tops);
   }

   @Test
   void aMarkedContainerStoresTheStackItDraws() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT);
      container.layout();
      assertArrayEquals(new int[] { 146, 182, 258, 488 }, storedTops(container));
   }

   @Test
   void aMissingChildIsSkipped() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT);
      container.setAssemblies(new String[] { "L1", "Gone", "S1", "L2", "S2" });

      container.layout();

      assertArrayEquals(new int[] { 146, 182, 258, 488 }, storedTops(container));
   }

   private static CurrentSelectionVSAssemblyInfo info(CurrentSelectionVSAssembly container) {
      return (CurrentSelectionVSAssemblyInfo) container.getVSAssemblyInfo();
   }

   // two 36px rows (C1i) from the container top, then the dropdown, the slider (40 + 36) and the list
   @Test
   void aMarkedContainerWithAHiddenTitleDrawsItsChildrenFromItsTop() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT, "comfortable", false);
      assertArrayEquals(new float[] { 110, 146, 222, 452 }, exportTops(container));
   }

   @Test
   void aMarkedContainerWithAHiddenTitleStoresTheStackItDraws() {
      CurrentSelectionVSAssembly container = container(VizMark.MODERN_LIGHT, "comfortable", false);
      container.layout();
      assertArrayEquals(new int[] { 110, 146, 222, 452 }, storedTops(container));
   }

   @Test
   void anUnmarkedContainerWithAHiddenTitleKeepsTheLaneAsBefore() {
      CurrentSelectionVSAssembly container = container(null, "comfortable", false);
      assertArrayEquals(new float[] { 98, 118, 178, 318 }, exportTops(container));
      container.layout();
      assertArrayEquals(new int[] { 98, 118, 158, 298 }, storedTops(container));
   }

   // the first child sits under the two out rows, and under the title lane only while it shows;
   // the lane is 36 / 32 / 28 (C1i), so visible = 38 + 3 lanes and hidden = 38 + 2 lanes
   @ParameterizedTest
   @CsvSource({ "comfortable, 146, 110", "compact, 134, 102", "dense, 122, 94" })
   void aHiddenTitleGivesUpItsLaneAtEveryTier(String density, float visible, float hidden) {
      assertEquals(visible, exportTops(container(VizMark.MODERN_LIGHT, density, true))[0]);
      assertEquals(hidden, exportTops(container(VizMark.MODERN_LIGHT, density, false))[0]);
   }

   @ParameterizedTest
   @CsvSource({ "comfortable", "compact", "dense" })
   void anUnmarkedContainerKeepsAHiddenTitlesLaneAtEveryTier(String density) {
      assertEquals(98f, exportTops(container(null, density, false))[0]);
   }

   @Test
   void onlyAMarkedContainersHiddenTitleDropsTheLane() {
      assertTrue(info(container(VizMark.MODERN_LIGHT, "comfortable", false)).isTitleLaneDropped());
      assertEquals(0, info(container(VizMark.MODERN_LIGHT, "comfortable", false)).getTitleLaneHeight());
      assertEquals(36, info(container(VizMark.MODERN_LIGHT, "comfortable", true)).getTitleLaneHeight());
      assertFalse(info(container(null, "comfortable", false)).isTitleLaneDropped());
      assertEquals(20, info(container(null, "comfortable", false)).getTitleLaneHeight());
      assertEquals(20, info(container(null, "comfortable", true)).getTitleLaneHeight());
   }

   private static float[] exportTops(CurrentSelectionVSAssembly container) {
      float[] tops = new float[CHILDREN.length];

      for(int i = 0; i < CHILDREN.length; i++) {
         tops[i] = CoordinateHelper.getContainerChildTop(
            container, child(container, CHILDREN[i]), 38, null);
      }

      return tops;
   }

   private static int[] storedTops(CurrentSelectionVSAssembly container) {
      int[] tops = new int[CHILDREN.length];

      for(int i = 0; i < CHILDREN.length; i++) {
         tops[i] = child(container, CHILDREN[i]).getPixelOffset().y;
      }

      return tops;
   }

   private static VSAssembly child(CurrentSelectionVSAssembly container, String name) {
      return (VSAssembly) container.getViewsheet().getAssembly(name);
   }

   private static CurrentSelectionVSAssembly container(VizMark mark) {
      return container(mark, "comfortable", true);
   }

   // every mark is pinned, because construction takes the org gate's
   private static CurrentSelectionVSAssembly container(VizMark mark, String density,
                                                       boolean titleVisible)
   {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity(density);
      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "CurrentSelection1");
      vs.addAssembly(container);
      container.getVSAssemblyInfo().setVizMark(mark);
      container.getVSAssemblyInfo().setPixelOffset(new Point(418, 38));
      container.getVSAssemblyInfo().setPixelSize(new Dimension(300, 600));
      info(container).setTitleVisibleValue(titleVisible);
      int lane = mark != null ? 36 : 20;

      list(vs, "L1", mark, SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE, lane);
      slider(vs, "S1", mark, false, 40);
      list(vs, "L2", mark, SelectionVSAssemblyInfo.LIST_SHOW_TYPE, mark != null ? 230 : 140);
      slider(vs, "S2", mark, true, lane);
      list(vs, "Outside1", null, SelectionVSAssemblyInfo.LIST_SHOW_TYPE, 120);
      list(vs, "Outside2", null, SelectionVSAssemblyInfo.LIST_SHOW_TYPE, 120);

      container.setAssemblies(CHILDREN);
      container.setShowCurrentSelectionValue(true);
      container.updateOutSelection();
      assertEquals(2, container.getOutSelectionTitles().length, "the two lists outside");
      return container;
   }

   private static void list(Viewsheet vs, String name, VizMark mark, int showType, int height) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, name);
      vs.addAssembly(list);
      list.getSelectionListInfo().setVizMark(mark);
      list.getSelectionListInfo().setShowTypeValue(showType);
      list.getSelectionListInfo().setPixelOffset(new Point(0, 0));
      list.getSelectionListInfo().setPixelSize(new Dimension(300, height));
   }

   private static void slider(Viewsheet vs, String name, VizMark mark, boolean hidden, int height) {
      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, name);
      vs.addAssembly(slider);
      TimeSliderVSAssemblyInfo info = (TimeSliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.setHidden(hidden);
      info.setPixelOffset(new Point(0, 0));
      info.setPixelSize(new Dimension(300, height));
   }
}
