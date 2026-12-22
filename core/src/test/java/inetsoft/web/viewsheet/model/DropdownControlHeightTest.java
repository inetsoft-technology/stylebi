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
package inetsoft.web.viewsheet.model;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A closed dropdown selection field is the title lane collapsed: 28 / 32 / 36, level with the
 * title of the open lists beside it, not the form-control height (24 / 28 / 30). Inside a
 * selection container the child keeps the lane, and an author lane or an unmarked list keeps its
 * own value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DropdownControlHeightTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   private static SelectionListVSAssembly dropdown(Viewsheet vs, String name, VizMark mark) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, name);
      vs.addAssembly(list);
      SelectionListVSAssemblyInfo info = list.getSelectionListInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      info.setShowTypeValue(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      return list;
   }

   private static RuntimeViewsheet runtimeFor(Viewsheet vs) {
      RuntimeViewsheet rvs = Mockito.mock(RuntimeViewsheet.class);
      Mockito.when(rvs.getViewsheet()).thenReturn(vs);
      return rvs;
   }

   @ParameterizedTest
   @CsvSource({ "dense, 28", "compact, 32", "comfortable, 36" })
   void aTopLevelDropdownIsTheLaneNotTheControlHeight(String density, int lane) {
      SreeEnv.setProperty("viewsheet.density", density);
      SelectionListVSAssemblyInfo info =
         dropdown(new Viewsheet(), "Sel1", VizMark.MODERN_LIGHT).getSelectionListInfo();

      assertEquals(lane, info.getDropdownTitleHeight(), "the field is the lane");
      assertEquals(lane, info.getTitleHeight(), "the lane itself is unchanged");
   }

   @ParameterizedTest
   @CsvSource({ "dense, 28", "compact, 32", "comfortable, 36" })
   void theModelHeaderIsTheFieldHeight(String density, int lane) {
      // the closed field is drawn at titleFormat.height; its open panel is placed from it
      SreeEnv.setProperty("viewsheet.density", density);
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertTrue(model.isDropdown());
      assertEquals(lane, model.getTitleFormat().getHeight(), 0.01);
   }

   @ParameterizedTest
   @CsvSource({ "dense, 24, 28", "compact, 28, 32", "comfortable, 30, 36" })
   void aDropdownSavedAtTheOldControlHeightDrawsItsBoxAtTheLane(String density, int old, int lane) {
      SreeEnv.setProperty("viewsheet.density", density);
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setPixelSize(new Dimension(120, old));

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(lane, model.getObjectFormat().getHeight(), 0.01, "box follows the lane");
      assertEquals(lane, model.getTitleFormat().getHeight(), 0.01);
   }

   @Test
   void aMarkedDropdownWithATypedHeightKeepsItsBox() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setPixelSize(new Dimension(120, 26));

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(26, model.getObjectFormat().getHeight(), 0.01, "a typed height stays");
      assertEquals(32, model.getTitleFormat().getHeight(), 0.01);
   }

   @ParameterizedTest
   @CsvSource({ "24", "28", "30", "32", "36" })
   void aUserSizedDropdownKeepsItsBoxAtEverySeededValue(int height) {
      // C1: a size the author set stays, even when it equals a value a rule writes
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setPixelSize(new Dimension(120, height));
      list.getSelectionListInfo().setUserSize(true);

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(height, model.getObjectFormat().getHeight(), 0.01, "an author size stays");
      assertEquals(32, model.getTitleFormat().getHeight(), 0.01, "the field is still the lane");
   }

   @ParameterizedTest
   @CsvSource({ "compact, 28", "compact, 36", "dense, 32", "comfortable, 28" })
   void aStoredLaneHeightAtAnotherDensityIsRedrawn(String density, int stored) {
      // C2, C5: the lane branch of isSeededDropdownHeight
      SreeEnv.setProperty("viewsheet.density", density);
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setPixelSize(new Dimension(120, stored));
      int lane = list.getSelectionListInfo().getDropdownTitleHeight();

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(lane, model.getObjectFormat().getHeight(), 0.01);
   }

   @Test
   void aNullStoredSizeDrawsTheLane() {
      // C5: no stored size at all
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setPixelSize(null);

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(32, model.getObjectFormat().getHeight(), 0.01);
   }

   @Test
   void anUnmarkedDropdownKeepsItsStoredBox() {
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", null);
      list.getSelectionListInfo().setPixelSize(new Dimension(120, 26));

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertEquals(26, model.getObjectFormat().getHeight(), 0.01);
   }

   @Test
   void anOpenListKeepsTheLaneInTheModel() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      list.getSelectionListInfo().setShowTypeValue(SelectionVSAssemblyInfo.LIST_SHOW_TYPE);

      VSSelectionListModel model = new VSSelectionListModel(list, runtimeFor(vs));

      assertFalse(model.isDropdown());
      assertEquals(32, model.getTitleFormat().getHeight(), 0.01, "opened as a list: the lane");
   }

   @Test
   void aDropdownChildInAContainerKeepsTheLane() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = dropdown(vs, "Sel1", VizMark.MODERN_LIGHT);
      CurrentSelectionVSAssembly container = new CurrentSelectionVSAssembly(vs, "Container1");
      vs.addAssembly(container);
      container.setAssemblies(new String[] { "Sel1" });

      assertEquals(32, list.getSelectionListInfo().getDropdownTitleHeight(), "C7c");
      assertEquals(32, new VSSelectionListModel(list, runtimeFor(vs)).getTitleFormat().getHeight(),
                   0.01);
   }

   @Test
   void anAuthorLaneAndAnUnmarkedListKeepTheirOwnHeight() {
      SreeEnv.setProperty("viewsheet.density", "comfortable");
      SelectionListVSAssemblyInfo author =
         dropdown(new Viewsheet(), "Sel1", VizMark.MODERN_LIGHT).getSelectionListInfo();
      author.setTitleHeightValue(34);
      author.setUserTitleHeight(true);
      assertEquals(34, author.getDropdownTitleHeight(), "C8d: an author lane wins");

      SelectionListVSAssemblyInfo unmarked =
         dropdown(new Viewsheet(), "Sel2", null).getSelectionListInfo();
      assertEquals(20, unmarked.getDropdownTitleHeight(), "C8: unmarked keeps the lane 20");
   }

   @Test
   void aTreeDropdownIsTheLaneToo() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = new Viewsheet();
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "Tree1");
      vs.addAssembly(tree);
      SelectionTreeVSAssemblyInfo info = tree.getSelectionTreeInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      info.setShowTypeValue(SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE);

      assertEquals(32, info.getDropdownTitleHeight());
      assertEquals(32, info.getTitleHeight());
   }

   @ParameterizedTest
   @CsvSource({ "dense, 28", "compact, 32", "comfortable, 36" })
   void aBottomTabChildFollowsItsFieldOrLane(String density, int lane) {
      // the dropdown stands on the strip by its field (lane) height, an open list by its box
      SreeEnv.setProperty("viewsheet.density", density);
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssemblyInfo info =
         dropdown(vs, "Sel1", VizMark.MODERN_LIGHT).getSelectionListInfo();
      info.setPixelSize(new Dimension(100, 20));

      assertEquals(lane, TabVSAssemblyInfo.getBottomTabChildHeight(info, info.getPixelSize()));

      info.setShowTypeValue(SelectionVSAssemblyInfo.LIST_SHOW_TYPE);
      info.setPixelSize(new Dimension(100, 144));
      assertEquals(144, TabVSAssemblyInfo.getBottomTabChildHeight(info, info.getPixelSize()));
      assertEquals(lane, info.getTitleHeight());
   }
}
