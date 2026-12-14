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
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83898: the selection tree built its item text from the normalized datum, so a whole Float
 * of 2^31 or more read 2.147483648E9 in the tree and 2147483648 in the list, and the neighbor sync
 * (matched by item text) could not unselect it. The list, the tree and the ID tree on the same
 * column must show the same item text for every value class.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, SelectionItemTextConsistencyTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionItemTextConsistencyTest {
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
   void listTreeAndIdTreeShowTheSameText() throws Exception {
      Object[] values = {
         2147483648f, 1.0E10f, 123456792f, 0.1f, -0.1f, 2.718f, 9007199254740993L, 42, 7L,
         3000000000L, 2147483647, new BigDecimal("19.90"), new BigDecimal("3000000000"),
         new java.math.BigInteger("3000000000"), new BigDecimal("12345678901234567890.5"), 2147483648d, 1.0E10, 0.1d,
         new Date(1_700_000_000_000L), new java.sql.Date(1_700_000_000_000L) };

      for(Object v : values) {
         String type = Tool.getDataType(v.getClass());
         String list = listText(v, type);
         assertEquals(list, treeText(v, type), "tree " + v.getClass().getSimpleName() + " " + v);
         assertEquals(list, idTreeText(v, type),
                      "id tree " + v.getClass().getSimpleName() + " " + v);
      }

      // the reported values: no exponent text in either tree
      assertEquals("2147483648", treeText(2147483648f, "float"));
      assertEquals("10000000000", treeText(1.0E10f, "float"));
      assertEquals("2147483648", idTreeText(2147483648f, "float"));
   }

   @Test
   void savedChildPathWrittenWithTheOldTextStillSelects() throws Exception {
      // a saved child selection carries the text of the normalized datum written before #83898
      Object[][] cases = { { 3000000000L, "3.0E9", "long" }, { new BigDecimal("19.90"), "19.9",
         "decimal" }, { 2147483648f, "2.147483648E9", "float" }, { 7L, "7", "long" } };

      for(Object[] c : cases) {
         SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "S" + (++count));
         tree.setTableName("R");
         tree.setDataRefs(new DataRef[] { ref("L", "string"), ref("C", (String) c[2]) });
         viewsheet.addAssembly(tree);

         SelectionList inner = new SelectionList();
         SelectionValue child = new SelectionValue((String) c[1], (String) c[1]);
         child.setState(SelectionValue.STATE_SELECTED);
         inner.addSelectionValue(child);
         CompositeSelectionValue parent = new CompositeSelectionValue("x", "x");
         parent.setState(SelectionValue.STATE_SELECTED);
         parent.setSelectionList(inner);
         SelectionList top = new SelectionList();
         top.addSelectionValue(parent);
         CompositeSelectionValue state = new CompositeSelectionValue();
         state.setLevel(-1);
         state.setSelectionList(top);
         tree.setStateCompositeSelectionValue(state);

         Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
         tree.getSelection(all, false);
         new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
            new DefaultTableLens(new Object[][] { { "L", "C" }, { "x", c[0] } }), all,
            new HashMap<>(), new HashMap<>(), new SelectionMeasureAggregation(false));
         CompositeSelectionValue root = tree.getCompositeSelectionValue();
         CompositeSelectionValue p =
            (CompositeSelectionValue) root.getSelectionList().getSelectionValue(0);
         assertTrue(p.getSelectionList().getSelectionValue(0).isSelected(),
                    "saved child " + c[1] + " must stay selected");
      }
   }

   private String listText(Object v, String type) throws Exception {
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, "L" + (++count));
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName("R");
      info.setDataRef(ref("V", type));
      info.setSortTypeValue(XConstants.SORT_ASC);
      viewsheet.addAssembly(list);
      new SelectionListVSAQuery(box, list.getName()).refreshSelectionValue0(
         new DefaultTableLens(new Object[][] { { "V" }, { v } }), new HashMap<>(), new HashMap<>(),
         new HashMap<>(), new SelectionMeasureAggregation(false));
      return list.getSelectionList().getSelectionValue(0).getValue();
   }

   private String treeText(Object v, String type) throws Exception {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "T" + (++count));
      tree.setTableName("R");
      tree.setDataRefs(new DataRef[] { ref("V", type) });
      viewsheet.addAssembly(tree);
      new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(new Object[][] { { "V" }, { v } }), new HashMap<>(), new HashMap<>(),
         new HashMap<>(), new SelectionMeasureAggregation(false));
      return tree.getCompositeSelectionValue().getSelectionList().getSelectionValue(0).getValue();
   }

   private String idTreeText(Object v, String type) throws Exception {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "I" + (++count));
      tree.setTableName("R");
      tree.setMode(SelectionTreeVSAssemblyInfo.ID);
      tree.setIDValue("V");
      tree.setParentIDValue("P");
      tree.setLabelValue("N");
      tree.setDataRefs(new DataRef[] { ref("V", type), ref("P", type), ref("N", "string") });
      viewsheet.addAssembly(tree);
      new SelectionTreeVSAQuery2(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(new Object[][] { { "V", "P", "N" }, { v, null, "n" } }),
         new HashMap<>(), new HashMap<>(), new HashMap<>(), new SelectionMeasureAggregation(true));
      return tree.getCompositeSelectionValue().getSelectionList().getSelectionValue(0).getValue();
   }

   private static ColumnRef ref(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
