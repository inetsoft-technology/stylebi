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
import inetsoft.report.filter.*;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionTreeVSAssemblyInfo;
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
 * Bug #82942: a selection tree with Suppress Blank hid the node whose text is the string "null"
 * when the column also had a real blank row ('' or NULL), because the blank test treated the text
 * "null" as blank. Only a real blank (NULL or '') is suppressed, at every level of the tree.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class,
               SelectionTreeSuppressBlankNullTextTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionTreeSuppressBlankNullTextTest {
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
   void textNullStaysWhenRealBlanksAreSuppressed() throws Exception {
      SelectionTreeVSAssembly tree = refresh(true, new String[] { "c" }, new Object[][] {
         { "abc" }, { "null" }, { "" }, { null } });

      Set<String> roots = new HashSet<>(values(rootList(tree)));
      assertEquals(Set.of("abc", "null"), roots);
   }

   @Test
   void textNullStaysWithoutBlankRows() throws Exception {
      SelectionTreeVSAssembly tree = refresh(true, new String[] { "c" }, new Object[][] {
         { "abc" }, { "null" } });

      assertEquals(Set.of("abc", "null"), new HashSet<>(values(rootList(tree))));
   }

   @Test
   void blanksAreKeptWhenSuppressBlankIsOff() throws Exception {
      SelectionTreeVSAssembly tree = refresh(false, new String[] { "c" }, new Object[][] {
         { "abc" }, { "null" }, { "" }, { null } });

      Set<String> roots = new HashSet<>(values(rootList(tree)));
      assertTrue(roots.contains("abc"));
      assertTrue(roots.contains("null"));
      assertTrue(roots.contains(""));
      assertTrue(roots.contains(null));
   }

   @Test
   void textNullAsParentKeepsItsChildren() throws Exception {
      SelectionTreeVSAssembly tree = refresh(true, new String[] { "p", "c" }, new Object[][] {
         { "abc", "x" }, { "null", "y" }, { "null", "z" }, { "", "w" }, { null, "v" } });

      SelectionList roots = rootList(tree);
      assertEquals(Set.of("abc", "null"), new HashSet<>(values(roots)));
      assertEquals(Set.of("y", "z"), new HashSet<>(values(children(item(roots, "null")))));
      assertEquals(Set.of("x"), new HashSet<>(values(children(item(roots, "abc")))));
   }

   @Test
   void textNullAsChildStaysAndRealBlankChildrenGo() throws Exception {
      SelectionTreeVSAssembly tree = refresh(true, new String[] { "p", "c" }, new Object[][] {
         { "a", "" }, { "a", "null" }, { "a", "x" }, { "a", null },
         { "b", "null" }, { "b", null }, { "d", "" } });

      SelectionList roots = rootList(tree);
      assertEquals(Set.of("a", "b", "d"), new HashSet<>(values(roots)));
      assertEquals(Set.of("null", "x"), new HashSet<>(values(children(item(roots, "a")))));
      assertEquals(Set.of("null"), new HashSet<>(values(children(item(roots, "b")))));
      // a parent whose children were all blank becomes a leaf
      assertFalse(item(roots, "d") instanceof CompositeSelectionValue);
   }

   // ---- helpers ----

   private SelectionTreeVSAssembly refresh(boolean suppress, String[] columns, Object[][] data)
      throws Exception
   {
      Object[][] rows = new Object[data.length + 1][];
      rows[0] = columns;
      System.arraycopy(data, 0, rows, 1, data.length);

      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("R");
      DataRef[] refs = new DataRef[columns.length];

      for(int i = 0; i < columns.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, columns[i]));
         ref.setDataType(XSchema.STRING);
         refs[i] = ref;
      }

      tree.setDataRefs(refs);
      ((SelectionTreeVSAssemblyInfo) tree.getInfo()).setSuppressBlankValue(suppress);
      viewsheet.addAssembly(tree);

      new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), new HashMap<>(), new HashMap<>(), new HashMap<>(),
         new SelectionMeasureAggregation(false));
      return tree;
   }

   private static SelectionList rootList(SelectionTreeVSAssembly tree) {
      return tree.getCompositeSelectionValue().getSelectionList();
   }

   private static SelectionList children(SelectionValue node) {
      return ((CompositeSelectionValue) node).getSelectionList();
   }

   private static SelectionValue item(SelectionList list, String value) {
      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         if(value.equals(list.getSelectionValue(i).getValue())) {
            return list.getSelectionValue(i);
         }
      }

      return fail("no item " + value + " in " + values(list));
   }

   private static List<String> values(SelectionList list) {
      List<String> result = new ArrayList<>();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         result.add(list.getSelectionValue(i).getValue());
      }

      return result;
   }

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
