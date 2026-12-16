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

package inetsoft.report.composition;

import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83312: restoring the current checkpoint after a refused programmatic call must not empty the
 * selection lists and trees. A checkpoint is stored without their loaded data, so the restore
 * itself has to carry the data (and what is selected in it) over to the restored sheet.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RuntimeViewsheetSelectionRestoreTest {
   @BeforeEach
   void setUp() throws Exception {
      live = new Viewsheet();

      SelectionListVSAssembly list = new SelectionListVSAssembly(live, LIST);
      list.setTableName("Ids");
      list.setDataRef(column("label"));
      live.addAssembly(list);

      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(live, TREE);
      tree.setTableName("Ids");
      tree.setDataRefs(new ColumnRef[] { column("region"), column("city") });
      live.addAssembly(tree);

      rvs = mock(RuntimeViewsheet.class, CALLS_REAL_METHODS);
      rvs.points = new RuntimeSheet.XSwappableSheetList(null);
      doReturn(null).when(rvs).getAssetRepository();
      doNothing().when(rvs).updateLayoutInfo(any());
      doNothing().when(rvs).resetRuntime();
      doAnswer(call -> live).when(rvs).getViewsheet();
      doAnswer(call -> {
         live = call.getArgument(0);
         return null;
      }).when(rvs).setViewsheet(any());
   }

   @Test
   void restoreKeepsLoadedListAndTreeAndTheirSelection() throws Exception {
      checkpoint();
      SelectionList loadedList = loadList("East", "West");
      loadedList.getSelectionValue(0).setSelected(true);
      list().setSelectionList(loadedList);
      CompositeSelectionValue loadedTree = loadTree();
      tree().setCompositeSelectionValue(loadedTree);

      assertTrue(rvs.restoreCurrentCheckpoint());

      assertNotNull(list().getSelectionList(), "the list keeps its items");
      assertEquals(2, list().getSelectionList().getSelectionValueCount());
      assertTrue(list().getSelectionList().getSelectionValue(0).isSelected(),
                 "what was selected stays selected");
      assertSame(loadedTree, tree().getCompositeSelectionValue(), "the tree keeps its items");
   }

   @Test
   void restoringTwiceKeepsTheData() throws Exception {
      checkpoint();
      list().setSelectionList(loadList("East", "West"));
      tree().setCompositeSelectionValue(loadTree());

      assertTrue(rvs.restoreCurrentCheckpoint());
      assertTrue(rvs.restoreCurrentCheckpoint());

      assertEquals(2, list().getSelectionList().getSelectionValueCount());
      assertNotNull(tree().getCompositeSelectionValue());
   }

   @Test
   void anAssemblyRebindByTheRefusedCallDoesNotKeepItsOldData() throws Exception {
      checkpoint();
      list().setSelectionList(loadList("East", "West"));
      tree().setCompositeSelectionValue(loadTree());
      // the refused call had already rebound both before it threw
      list().setDataRef(column("other"));
      tree().setDataRefs(new ColumnRef[] { column("city") });

      assertTrue(rvs.restoreCurrentCheckpoint());

      assertNull(list().getSelectionList(), "data of the undone binding is not carried over");
      assertNull(tree().getCompositeSelectionValue());
   }

   @Test
   void anAssemblyWithoutLoadedDataStaysEmpty() throws Exception {
      checkpoint();

      assertTrue(rvs.restoreCurrentCheckpoint());

      assertNull(list().getSelectionList());
      assertNull(tree().getCompositeSelectionValue());
   }

   private void checkpoint() {
      rvs.points.add(live.prepareCheckpoint());
      rvs.point = 0;
   }

   private SelectionListVSAssembly list() {
      return (SelectionListVSAssembly) live.getAssembly(LIST);
   }

   private SelectionTreeVSAssembly tree() {
      return (SelectionTreeVSAssembly) live.getAssembly(TREE);
   }

   private static SelectionList loadList(String... labels) {
      SelectionList list = new SelectionList();

      for(String label : labels) {
         list.addSelectionValue(new SelectionValue(label, label));
      }

      return list;
   }

   private static CompositeSelectionValue loadTree() {
      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setSelectionList(loadList("East", "West"));
      return root;
   }

   private static ColumnRef column(String name) {
      return new ColumnRef(new AttributeRef(null, name));
   }

   private static final String LIST = "LabelList";
   private static final String TREE = "Geo";
   private Viewsheet live;
   private RuntimeViewsheet rvs;
}
