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
package inetsoft.uql.viewsheet;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A clone of {@link ViewsheetInfo} (and so every viewsheet clone, including undo checkpoints)
 * must own its localization text IDs and shared filter IDs: changing them on one copy must not
 * change them on the other.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetInfoCloneTest {
   private static final String TABLE_TITLE = "TableView1^_^Title";
   private static final String GRID_TITLE = "Grid^_^Title";

   @Test
   void cloneKeepsTextIdWhenOriginalIsRenamed() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setLocalID(TABLE_TITLE, "table1.title");
      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      info.renameLocalID("TableView1", "Grid");

      assertEquals("table1.title", info.getLocalID(GRID_TITLE));
      assertEquals("table1.title", copy.getLocalID(TABLE_TITLE));
      assertNull(copy.getLocalID(GRID_TITLE));
      assertArrayEquals(new String[] { TABLE_TITLE }, copy.getLocalComponents());
   }

   @Test
   void cloneKeepsTextIdsWhenOriginalIsEdited() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setLocalID(TABLE_TITLE, "table1.title");
      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      info.setLocalID(TABLE_TITLE, "table1.title.v2");
      info.setLocalID("Chart1^_^Title", "chart1.title");

      assertEquals("table1.title", copy.getLocalID(TABLE_TITLE));
      assertNull(copy.getLocalID("Chart1^_^Title"));

      info.removeLocalID("TableView1", true);

      assertEquals("table1.title", copy.getLocalID(TABLE_TITLE));
      assertArrayEquals(new String[] { TABLE_TITLE }, copy.getLocalComponents());
   }

   @Test
   void originalKeepsTextIdsWhenCloneIsChanged() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setLocalID(TABLE_TITLE, "table1.title");
      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      copy.renameLocalID("TableView1", "Grid");
      copy.setLocalID(GRID_TITLE, "grid.title");
      copy.setLocalID("Chart1^_^Title", "chart1.title");

      assertEquals("table1.title", info.getLocalID(TABLE_TITLE));
      assertArrayEquals(new String[] { TABLE_TITLE }, info.getLocalComponents());

      copy.removeLocalID("Grid", true);

      assertNull(copy.getLocalID(GRID_TITLE));
      assertEquals("table1.title", info.getLocalID(TABLE_TITLE));
   }

   @Test
   void cloneKeepsFilterIdsWhenOriginalIsChanged() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setFilterID("SelectionList1", "region");
      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      // a rename moves the shared filter ID to the new name
      info.setFilterID("SelectionList1", null);
      info.setFilterID("Regions", "region");
      info.setFilterID("Slider1", "amount");

      assertEquals("region", copy.getFilterID("SelectionList1"));
      assertNull(copy.getFilterID("Regions"));
      assertNull(copy.getFilterID("Slider1"));
      assertEquals(List.of("SelectionList1"), copy.getFilterColumns("region"));
   }

   @Test
   void originalKeepsFilterIdsWhenCloneIsChanged() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setFilterID("SelectionList1", "region");
      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      copy.setFilterID("SelectionList1", "state");
      copy.setFilterID("Slider1", "amount");

      assertEquals("region", info.getFilterID("SelectionList1"));
      assertNull(info.getFilterID("Slider1"));
   }

   @Test
   void cloneKeepsFilterIdOrder() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setFilterID("b", "1");
      info.setFilterID("a", "2");
      info.setFilterID("c", "3");

      ViewsheetInfo copy = (ViewsheetInfo) info.clone();

      assertArrayEquals(new String[] { "b", "a", "c" }, copy.getFilterColumns());
   }

   @Test
   void undoCheckpointKeepsTextIdOfRenamedObject() {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new ChartVSAssembly(vs, "Chart1"));
      vs.addAssembly(new TableVSAssembly(vs, "TableView1"));
      vs.getViewsheetInfo().setLocalID(TABLE_TITLE, "table1.title");
      Viewsheet beforeRename = vs.prepareCheckpoint();

      assertTrue(vs.renameAssembly("TableView1", "Grid"));
      Viewsheet afterRename = vs.prepareCheckpoint();

      assertEquals("table1.title", vs.getViewsheetInfo().getLocalID(GRID_TITLE));
      assertEquals("table1.title", beforeRename.getViewsheetInfo().getLocalID(TABLE_TITLE));
      assertNull(beforeRename.getViewsheetInfo().getLocalID(GRID_TITLE));

      // undo restores a clone of the earlier checkpoint, redo a clone of the later one
      Viewsheet undone = beforeRename.clone();
      assertEquals("table1.title", undone.getViewsheetInfo().getLocalID(TABLE_TITLE));
      assertNull(undone.getViewsheetInfo().getLocalID(GRID_TITLE));

      Viewsheet redone = afterRename.clone();
      assertEquals("table1.title", redone.getViewsheetInfo().getLocalID(GRID_TITLE));
      assertNull(redone.getViewsheetInfo().getLocalID(TABLE_TITLE));
   }

   @Test
   void undoCheckpointKeepsTextIdWhenLiveSheetIsEdited() {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TableVSAssembly(vs, "TableView1"));
      vs.getViewsheetInfo().setLocalID(TABLE_TITLE, "table1.title");
      Viewsheet checkpoint = vs.prepareCheckpoint();

      vs.getViewsheetInfo().setLocalID(TABLE_TITLE, "table1.title.v2");
      assertEquals("table1.title", checkpoint.getViewsheetInfo().getLocalID(TABLE_TITLE));

      vs.getViewsheetInfo().removeLocalID("TableView1", true);
      assertEquals("table1.title", checkpoint.getViewsheetInfo().getLocalID(TABLE_TITLE));

      // a sheet restored from the checkpoint is edited without changing the checkpoint
      Viewsheet restored = checkpoint.clone();
      restored.getViewsheetInfo().setLocalID(TABLE_TITLE, "table1.title.v3");
      assertEquals("table1.title", checkpoint.getViewsheetInfo().getLocalID(TABLE_TITLE));
   }
}
