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
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85396: an MV folds the case variants of a string into one list item (spelled by the case
 * sensitive smallest one), so a saved selection spelled differently (abc, item ABC) matched no
 * item, was dropped from the selection state and no longer filtered the other assemblies.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class,
               SelectionListCaseFoldedSelectionTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionListCaseFoldedSelectionTest {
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
   void savedSpellingSelectsTheFoldedItem() throws Exception {
      Map<String, Boolean> states = refresh(new String[] { "ABC", "xyz" }, "abc");
      assertEquals(Boolean.TRUE, states.get("ABC"));
      assertEquals(Boolean.FALSE, states.get("xyz"));
   }

   @Test
   void exactSpellingStillSelects() throws Exception {
      Map<String, Boolean> states = refresh(new String[] { "ABC", "xyz" }, "ABC");
      assertEquals(Boolean.TRUE, states.get("ABC"));
      assertEquals(Boolean.FALSE, states.get("xyz"));
   }

   @Test
   void otherValueIsNotSelected() throws Exception {
      Map<String, Boolean> states = refresh(new String[] { "ABC", "xyz" }, "zzz");
      assertEquals(Boolean.FALSE, states.get("ABC"));
   }

   /** Both spellings in the list (nothing folded): only the exact one is selected. */
   @Test
   void listWithBothSpellingsSelectsOnlyTheExactOne() throws Exception {
      Map<String, Boolean> states = refresh(new String[] { "abc", "ABC", "xyz" }, "abc");
      assertEquals(Boolean.TRUE, states.get("abc"));
      assertEquals(Boolean.FALSE, states.get("ABC"));
   }

   private Map<String, Boolean> refresh(String[] items, String selected) throws Exception {
      Object[][] rows = new Object[items.length + 1][];
      rows[0] = new Object[] { COL };

      for(int i = 0; i < items.length; i++) {
         rows[i + 1] = new Object[] { items[i] };
      }

      String name = NAME + (++count);
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, name);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      ColumnRef ref = new ColumnRef(new AttributeRef(null, COL));
      ref.setDataType(XSchema.STRING);
      info.setTableName("R");
      info.setDataRef(ref);
      info.setSortTypeValue(XConstants.SORT_ASC);
      viewsheet.addAssembly(list);

      SelectionSet sset = new SelectionSet();
      sset.add(selected);
      Map<String, Collection<Object>> columns = new HashMap<>();
      columns.put(COL, sset);
      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();
      all.put("R", columns);

      new SelectionListVSAQuery(box, name).refreshSelectionValue0(
         new DefaultTableLens(rows), all, new HashMap<>(), new HashMap<>(),
         new SelectionMeasureAggregation(false));

      SelectionList result = list.getSelectionList();
      Map<String, Boolean> states = new LinkedHashMap<>();

      for(int i = 0; i < result.getSelectionValueCount(); i++) {
         SelectionValue value = result.getSelectionValue(i);
         states.put(value.getValue(), value.isSelected());
      }

      return states;
   }

   private static final String NAME = "SelectionList";
   private static final String COL = "X";

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
