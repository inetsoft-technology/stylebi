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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.script.viewsheet.SelectionTreeVSAScriptable;
import inetsoft.test.*;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85839: {@code Tree.selectedObjects = [...]} in a viewsheet's onInit script runs before
 * the selection tree's data is built, so {@code setSelectedObjects} threw an NPE and the value
 * was lost. The value must be kept and applied once the tree is refreshed, with the same result
 * as setting it on a tree whose data is built.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class,
               SelectionTreeScriptSelectedBeforeDataTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionTreeScriptSelectedBeforeDataTest {
   @Configuration
   static class TestConfig {
      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }
   }

   @BeforeEach
   void setUp() {
      viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs1");

      box = mock(ViewsheetSandbox.class);
      when(box.getID()).thenReturn("vs1");
      when(box.getViewsheet()).thenReturn(viewsheet);
      when(box.getMode()).thenReturn(RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE);
      when(box.isRuntime()).thenReturn(true);
   }

   @Test
   void topLevelValueSetBeforeDataIsKeptAndApplied() throws Exception {
      SelectionTreeVSAssembly tree = tree(false, "vs");
      assertNull(tree.getCompositeSelectionValue());

      assertDoesNotThrow(() -> scriptable(tree).setSelectedObjects(new Object[] { "abc" }));
      assertArrayEquals(new Object[] { "abc" }, tree.getScriptSelectedValues());

      // reading the selection while the data is still missing keeps the value pending
      assertDoesNotThrow(() -> { tree.getConditionList(); });
      assertDoesNotThrow(() -> tree.getSelectedObjects());
      assertArrayEquals(new Object[] { "abc" }, tree.getScriptSelectedValues());

      refresh(tree, DATA1);

      assertNull(tree.getScriptSelectedValues());
      assertEquals(List.of("abc"), tree.getSelectedObjects());
      ConditionList conds = tree.getConditionList();
      assertNotNull(conds, "the tree must filter by the onInit value");
      assertEquals(direct(DATA1, false, "abc").toString(), conds.toString());
   }

   @Test
   void childLevelValueSetBeforeDataGivesTheSameConditionAsOnBuiltData() throws Exception {
      SelectionTreeVSAssembly tree = tree(false, "p", "c");
      scriptable(tree).setSelectedObjects(new Object[] { "x" });
      refresh(tree, DATA2);

      ConditionList conds = tree.getConditionList();
      assertNotNull(conds, "a child-level value must produce a condition");
      ConditionList expected = direct(DATA2, false, "x");
      assertNotNull(expected);
      assertEquals(expected.toString(), conds.toString());
      assertTrue(conds.toString().contains("x"), conds.toString());
   }

   @Test
   void singleSelectionValueSetBeforeDataAppliesRightAfterTheRefresh() throws Exception {
      SelectionTreeVSAssembly tree = tree(true, "vs");
      scriptable(tree).setSelectedObjects(new Object[] { "xyz" });
      refresh(tree, DATA1);

      ConditionList conds = tree.getConditionList();
      assertNotNull(conds, "the condition must be there right after the refresh");
      assertEquals(direct(DATA1, true, "xyz").toString(), conds.toString());
      assertEquals(List.of("xyz"), tree.getSelectedObjects());
      assertNull(tree.getScriptSelectedValues());
   }

   @Test
   void idModeValueSetBeforeDataIsApplied() throws Exception {
      assertIdModeApplied();
   }

   @Test
   void idModeValueSetBeforeDataIsAppliedOnAUseMetadataViewsheet() throws Exception {
      viewsheet.getViewsheetInfo().setMetadata(true);
      assertIdModeApplied();
   }

   private void assertIdModeApplied() throws Exception {
      SelectionTreeVSAssembly tree = idTree();
      assertDoesNotThrow(() -> scriptable(tree).setSelectedObjects(new Object[] { "Kid" }));
      refreshId(tree);

      assertNull(tree.getScriptSelectedValues());
      assertFalse(((SelectionTreeVSAssemblyInfo) tree.getInfo()).isUsingMetaData());
      assertEquals(List.of("Kid"), tree.getSelectedObjects());

      SelectionTreeVSAssembly built = idTree();
      refreshId(built);
      scriptable(built).setSelectedObjects(new Object[] { "Kid" });
      ConditionList conds = tree.getConditionList();
      assertNotNull(conds);
      assertEquals(built.getConditionList().toString(), conds.toString());
   }

   @Test
   void userClickAfterTheScriptValueWins() throws Exception {
      SelectionTreeVSAssembly tree = tree(false, "vs");
      scriptable(tree).setSelectedObjects(new Object[] { "abc" });
      refresh(tree, DATA1);
      assertEquals(List.of("abc"), tree.getSelectedObjects());

      // the user selects xyz instead
      CompositeSelectionValue click = new CompositeSelectionValue();
      click.setLevel(-1);
      SelectionList slist = new SelectionList();
      SelectionValue xyz = new SelectionValue("xyz", "xyz");
      xyz.setState(SelectionValue.STATE_SELECTED);
      xyz.setLevel(0);
      slist.addSelectionValue(xyz);
      click.setSelectionList(slist);
      tree.setStateCompositeSelectionValue(click);
      refresh(tree, DATA1);

      assertEquals(List.of("xyz"), tree.getSelectedObjects());
      assertEquals(direct(DATA1, false, "xyz").toString(), tree.getConditionList().toString());
   }

   /** The condition of the same value set on a tree whose data is already built. */
   private ConditionList direct(Object[][] data, boolean single, String value) throws Exception {
      String[] columns = Arrays.stream(data[0]).map(String::valueOf).toArray(String[]::new);
      SelectionTreeVSAssembly tree = tree(single, columns);
      refresh(tree, data);
      scriptable(tree).setSelectedObjects(new Object[] { value });
      return tree.getConditionList();
   }

   private SelectionTreeVSAScriptable scriptable(SelectionTreeVSAssembly tree) {
      SelectionTreeVSAScriptable scriptable = new SelectionTreeVSAScriptable(box);
      scriptable.setAssembly(tree.getName());
      return scriptable;
   }

   private SelectionTreeVSAssembly tree(boolean single, String... columns) {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("R");
      DataRef[] refs = new DataRef[columns.length];

      for(int i = 0; i < columns.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, columns[i]));
         ref.setDataType(XSchema.STRING);
         refs[i] = ref;
      }

      tree.setDataRefs(refs);
      ((SelectionTreeVSAssemblyInfo) tree.getInfo()).setSingleSelection(single);
      viewsheet.addAssembly(tree);
      return tree;
   }

   private SelectionTreeVSAssembly idTree() {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Id" + (++count));
      tree.setTableName("R");
      tree.setMode(SelectionTreeVSAssemblyInfo.ID);
      tree.setIDValue("V");
      tree.setParentIDValue("P");
      tree.setLabelValue("N");
      String[] names = { "V", "P", "N" };
      DataRef[] refs = new DataRef[3];

      for(int i = 0; i < 3; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, names[i]));
         ref.setDataType(XSchema.STRING);
         refs[i] = ref;
      }

      tree.setDataRefs(refs);
      viewsheet.addAssembly(tree);
      return tree;
   }

   /** Refresh the tree the way the reset after onInit does: selections first, then the query. */
   private void refresh(SelectionTreeVSAssembly tree, Object[][] rows) throws Exception {
      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
      Map<String, Map<String, Collection<Object>>> applied = new HashMap<>();
      tree.getSelection(all, false);
      tree.getSelection(applied, true);
      new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), all, applied, new HashMap<>(),
         new SelectionMeasureAggregation(false));
   }

   private void refreshId(SelectionTreeVSAssembly tree) throws Exception {
      Object[][] rows = { { "V", "P", "N" }, { "ABC", null, "a" }, { "Kid", "ABC", "k" } };
      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
      Map<String, Map<String, Collection<Object>>> applied = new HashMap<>();
      tree.getSelection(all, false);
      tree.getSelection(applied, true);
      new SelectionTreeVSAQuery2(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), all, applied, new HashMap<>(),
         new SelectionMeasureAggregation(false));
   }

   private static final Object[][] DATA1 = { { "vs" }, { "abc" }, { "xyz" } };
   private static final Object[][] DATA2 = {
      { "p", "c" }, { "ABC", "x" }, { "ABC", "y" }, { "xyz", "z" } };

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
