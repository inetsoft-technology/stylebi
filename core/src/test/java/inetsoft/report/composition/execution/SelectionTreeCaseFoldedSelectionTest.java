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
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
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

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85396: an MV folds the case variants of a string into one item, so a saved selection of
 * a selection tree spelled differently (abc, item ABC) matched no node and was dropped from the
 * selection state. The root level and a child level select the folded node.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class,
               SelectionTreeCaseFoldedSelectionTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionTreeCaseFoldedSelectionTest {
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
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive(null);
   }

   @AfterEach
   void tearDown() {
      caseSensitive(oldSensitive);
   }

   private static void caseSensitive(String value) {
      if(value == null) {
         SreeEnv.remove("string.compare.casesensitive");
      }
      else {
         SreeEnv.setProperty("string.compare.casesensitive", value);
      }

      Tool.invalidateCaseSensitive();
   }

   @Test
   void rootSavedSpellingSelectsTheFoldedNode() throws Exception {
      SelectionList roots = refresh(DATA1, "abc", null);
      assertTrue(item(roots, "ABC").isSelected());
      assertFalse(item(roots, "xyz").isSelected());
   }

   @Test
   void rootExactSpellingStillSelects() throws Exception {
      SelectionList roots = refresh(DATA1, "ABC", null);
      assertTrue(item(roots, "ABC").isSelected());
   }

   @Test
   void rootCaseSensitiveSettingKeepsTheExactMatch() throws Exception {
      caseSensitive("true");
      SelectionList roots = refresh(DATA1, "abc", null);
      assertFalse(item(roots, "ABC").isSelected());
   }

   @Test
   void childSavedPathSelectsTheFoldedNode() throws Exception {
      SelectionList roots = refresh(DATA2, null, "abc/X");
      SelectionList children = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      assertTrue(item(children, "x").isSelected());
      assertFalse(item(children, "y").isSelected());
   }

   @Test
   void childExactPathStillSelects() throws Exception {
      SelectionList roots = refresh(DATA2, null, "ABC/x");
      SelectionList children = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      assertTrue(item(children, "x").isSelected());
   }

   @Test
   void childCaseSensitiveSettingKeepsTheExactMatch() throws Exception {
      caseSensitive("true");
      SelectionList roots = refresh(DATA2, null, "abc/X");
      SelectionList children = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      assertFalse(item(children, "x").isSelected());
   }

   @Test
   void childBothSpellingsSelectsOnlyTheExactOne() throws Exception {
      SelectionList roots = refresh(DATA3, "ABC", "ABC/x");
      SelectionList children = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      assertTrue(item(children, "x").isSelected());
      assertFalse(item(children, "X").isSelected());
   }

   @Test
   void parentBothSpellingsSelectsTheChildOfTheExactParentOnly() throws Exception {
      SelectionList roots = refresh(DATA4, "ABC", "ABC/x");
      SelectionList upper = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      SelectionList lower = ((CompositeSelectionValue) item(roots, "abc")).getSelectionList();
      assertTrue(item(upper, "x").isSelected());
      assertFalse(item(lower, "x").isSelected());
   }

   @Test
   void idModeSavedSpellingSelectsTheFoldedNodes() throws Exception {
      SelectionList roots = refreshId(new HashSet<>(Set.of("abc", "kid")), false);
      assertTrue(item(roots, "ABC").isSelected());
      SelectionList kids = ((CompositeSelectionValue) item(roots, "ABC")).getSelectionList();
      assertTrue(item(kids, "Kid").isSelected());
   }

   @Test
   void idModeExactSpellingSelectsOnlyTheExactNode() throws Exception {
      SelectionList roots = refreshId(new HashSet<>(Set.of("ABC")), true);
      assertTrue(item(roots, "ABC").isSelected());
      assertFalse(item(roots, "abc").isSelected());
   }

   @Test
   void idModeCaseSensitiveSettingKeepsTheExactMatch() throws Exception {
      caseSensitive("true");
      SelectionList roots = refreshId(new HashSet<>(Set.of("abc")), false);
      assertFalse(item(roots, "ABC").isSelected());
   }

   private SelectionList refreshId(Set<Object> saved, boolean both) throws Exception {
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

      Map<String, Collection<Object>> columnSels = new HashMap<>();
      columnSels.put("V", new SelectionSet(saved));
      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
      all.put("R", columnSels);

      Object[][] rows = both ?
         new Object[][] { { "V", "P", "N" }, { "ABC", null, "a" }, { "abc", null, "b" } } :
         new Object[][] { { "V", "P", "N" }, { "ABC", null, "a" }, { "Kid", "ABC", "k" } };
      new SelectionTreeVSAQuery2(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), all, new HashMap<>(), new HashMap<>(),
         new SelectionMeasureAggregation(false));
      return tree.getCompositeSelectionValue().getSelectionList();
   }

   /**
    * @param rootSelection the saved root value, or null
    * @param path          the saved path of the child level, or null
    */
   private SelectionList refresh(Object[][] data, String rootSelection, String path)
      throws Exception
   {
      String[] columns = (String[]) data[0];
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("R");
      DataRef[] refs = new DataRef[columns.length];

      for(int i = 0; i < columns.length; i++) {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, columns[i]));
         ref.setDataType(XSchema.STRING);
         refs[i] = ref;
      }

      tree.setDataRefs(refs);
      viewsheet.addAssembly(tree);

      Map<String, Collection<Object>> columnSels = new HashMap<>();

      if(rootSelection != null) {
         columnSels.put(columns[0], new SelectionSet(new HashSet<>(Set.of(rootSelection))));
      }

      if(path != null) {
         columnSels.put(SelectionVSAssembly.SELECTION_PATH + VSUtil.getSelectionKey(
            Arrays.copyOfRange(refs, 0, 1)), new HashSet<>(Set.of(path)));
      }

      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
      all.put("R", columnSels);

      Object[][] rows = Arrays.copyOfRange(data, 0, data.length);
      rows[0] = columns;

      new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), all, new HashMap<>(), new HashMap<>(),
         new SelectionMeasureAggregation(false));
      return tree.getCompositeSelectionValue().getSelectionList();
   }

   private static SelectionValue item(SelectionList list, String value) {
      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         if(value.equals(list.getSelectionValue(i).getValue())) {
            return list.getSelectionValue(i);
         }
      }

      return fail("no item " + value);
   }

   // the first row of the data is the column names
   private static final Object[][] DATA1 = {
      new String[] { "p" }, { "ABC" }, { "xyz" } };
   private static final Object[][] DATA2 = {
      new String[] { "p", "c" }, { "ABC", "x" }, { "ABC", "y" }, { "xyz", "z" } };
   private static final Object[][] DATA3 = {
      new String[] { "p", "c" }, { "ABC", "X" }, { "ABC", "x" } };
   private static final Object[][] DATA4 = {
      new String[] { "p", "c" }, { "ABC", "x" }, { "abc", "x" } };

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
   private String oldSensitive;
}
