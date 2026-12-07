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
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Time;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82586: a selection list on a TIME column with milliseconds showed one item per distinct
 * time (two items "00:00:00"), selecting an item matched only the row of the exact second
 * (the item value is "HH:mm:ss"), and a time that exists only with milliseconds could not be
 * selected. An item stands for one second now: the rows of the second are merged into one item,
 * and the selection matches all of them, in the selection set (in memory) and in the condition
 * (pushed to the database).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, SelectionListTimeMillisTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionListTimeMillisTest {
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
   void rowsOfOneSecondAreOneItem() throws Exception {
      SelectionList list = refresh(null);
      assertEquals(List.of("00:00:00", "08:00:00", "13:45:30"), values(list));
   }

   @Test
   void timeThatExistsOnlyWithMillisecondsCanBeSelected() throws Exception {
      // the selected value is parsed from the item value, so it has no milliseconds
      SelectionSet selected = new SelectionSet();
      selected.add(Time.valueOf("08:00:00"));
      SelectionList list = refresh(selected);

      assertTrue(item(list, "08:00:00").isSelected());
      assertFalse(item(list, "00:00:00").isSelected());
      assertFalse(item(list, "13:45:30").isSelected());
   }

   @Test
   void selectedSecondIsOneSelectedItem() throws Exception {
      SelectionSet selected = new SelectionSet();
      selected.add(Time.valueOf("13:45:30"));
      SelectionList list = refresh(selected);

      assertTrue(item(list, "13:45:30").isSelected());
      assertEquals(3, list.getSelectionValueCount());
   }

   @Test
   void selectionSetMatchesTheSecond() {
      SelectionSet set = new SelectionSet();
      set.add(Time.valueOf("00:00:00"));

      assertTrue(set.contains(ms("00:00:00", 0)));
      assertTrue(set.contains(ms("00:00:00", 500)));
      assertTrue(set.contains(ms("00:00:00", 999)));
      assertFalse(set.contains(ms("00:00:01", 0)));
      assertFalse(set.contains(ms("23:59:59", 999)));
   }

   @Test
   void conditionMatchesEveryRowOfTheSelectedSeconds() {
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(), List.of(Time.valueOf("00:00:00"), Time.valueOf("13:45:30")));

      assertTrue(matches(conds, ms("00:00:00", 0)));
      assertTrue(matches(conds, ms("00:00:00", 500)));
      assertTrue(matches(conds, ms("13:45:30", 0)));
      assertTrue(matches(conds, ms("13:45:30", 250)));
      assertFalse(matches(conds, ms("08:00:00", 500)));
      assertFalse(matches(conds, ms("00:00:01", 0)));
      assertFalse(matches(conds, ms("13:45:29", 999)));

      conds = VSUtil.createSelectionConditionList(ref(), List.of(Time.valueOf("08:00:00")));
      assertTrue(matches(conds, ms("08:00:00", 500)));
      assertFalse(matches(conds, ms("00:00:00", 0)));
   }

   @Test
   void conditionOfLastSecondOfTheDayDoesNotWrap() {
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(), List.of(Time.valueOf("23:59:59")));

      assertTrue(matches(conds, ms("23:59:59", 0)));
      assertTrue(matches(conds, ms("23:59:59", 999)));
      assertFalse(matches(conds, ms("23:59:58", 999)));
      assertFalse(matches(conds, ms("00:00:00", 0)));
   }

   /**
    * The measure query of a calc field measure groups a TIME column to the second, like the
    * selection item (a pushed down GROUP BY at full precision returns one row per millisecond
    * group and the fold keeps only the last), and the group value is the time of the second.
    */
   @Test
   void measureQueryGroupsTimeToTheSecond() {
      VSDimensionRef dim = AbstractSelectionVSAQuery.createMeasureDimensionRef(ref());
      // truncate to hh:mm:ss, not the second-of-minute part (which would merge 00:00:00
      // with 13:45:00)
      assertEquals(XConstants.SECOND_DATE_GROUP, dim.getDateLevel());
      assertNotEquals(XConstants.SECOND_OF_MINUTE_DATE_GROUP, dim.getDateLevel());

      // Bug #83220: a TIMESTAMP column is grouped to the second too
      ColumnRef ts = new ColumnRef(new AttributeRef(null, COL));
      ts.setDataType(XSchema.TIME_INSTANT);
      assertEquals(XConstants.SECOND_DATE_GROUP,
                   AbstractSelectionVSAQuery.createMeasureDimensionRef(ts).getDateLevel());

      ColumnRef str = new ColumnRef(new AttributeRef(null, COL));
      str.setDataType(XSchema.STRING);
      assertEquals(XConstants.NONE_DATE_GROUP,
                   AbstractSelectionVSAQuery.createMeasureDimensionRef(str).getDateLevel());
   }

   @Test
   void secondGroupValueIsTheItemKey() {
      Object g1 = DateRangeRef.getData(DateRangeRef.SECOND_INTERVAL, ms("13:45:30", 0));
      Object g2 = DateRangeRef.getData(DateRangeRef.SECOND_INTERVAL, ms("13:45:30", 250));
      Object g3 = DateRangeRef.getData(DateRangeRef.SECOND_INTERVAL, ms("13:45:00", 0));

      assertEquals(g1, g2);
      assertNotEquals(g1, g3);
      assertInstanceOf(Time.class, g1);
      assertEquals(SelectionSet.normalize(ms("13:45:30", 250)), SelectionSet.normalize(g1));
   }

   @Test
   void datetimeGroupOfTimeDimensionKeysAsTheTimeItem() {
      // SQL Server / Sybase return the second group of a TIME column as 1900-01-01 hh:mm:ss
      java.sql.Timestamp group = java.sql.Timestamp.valueOf("1900-01-01 13:45:30.0");
      Object key = SelectionSet.normalize(
         AbstractSelectionVSAQuery.toMeasureKey(group, XSchema.TIME));
      assertEquals(SelectionSet.normalize(ms("13:45:30", 250)), key);

      // other types and values are untouched
      assertSame(group, AbstractSelectionVSAQuery.toMeasureKey(group, XSchema.TIME_INSTANT));
      Time t = ms("13:45:30", 0);
      assertSame(t, AbstractSelectionVSAQuery.toMeasureKey(t, XSchema.TIME));
      assertNull(AbstractSelectionVSAQuery.toMeasureKey(null, XSchema.TIME));
   }

   @Test
   void conditionKeepsNullAndOtherTypesExact() {
      ColumnRef ref = ref();
      List<Object> objs = new ArrayList<>();
      objs.add(null);
      objs.add(Time.valueOf("08:00:00"));
      objs.add(Time.valueOf("08:00:00"));
      ConditionList conds = VSUtil.createSelectionConditionList(ref, objs);

      // the second (>= and <, grouped), or, null
      assertEquals(5, conds.getSize());
      assertTrue(matches(conds, null));
      assertTrue(matches(conds, ms("08:00:00", 500)));
      assertNull(VSUtil.createSelectionConditionList(ref, new ArrayList<>()));

      // not a time column: the same as createConditionList
      ColumnRef str = new ColumnRef(new AttributeRef(null, COL));
      str.setDataType(XSchema.STRING);
      ConditionList strConds = VSUtil.createSelectionConditionList(str, List.of("a", "b"));
      assertEquals(1, strConds.getSize());
      assertEquals(XCondition.ONE_OF,
                   ((ConditionItem) strConds.getItem(0)).getXCondition().getOperation());
   }

   /** Evaluates the condition list in memory, with the filter that applies a selection. */
   private static boolean matches(ConditionList conds, Time time) {
      DefaultTableLens lens = new DefaultTableLens(new Object[][] { { COL }, { time } });
      ConditionFilter filter = new ConditionFilter(
         lens, new ConditionGroup(conds, Map.of(COL, 0)));
      return filter.moreRows(1);
   }

   private static Time ms(String time, int millis) {
      return new Time(Time.valueOf(time).getTime() + millis);
   }

   private static ColumnRef ref() {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, COL));
      ref.setDataType(XSchema.TIME);
      return ref;
   }

   /** Runs SelectionListVSAQuery.refreshSelectionValue0 on the column of the issue. */
   private SelectionList refresh(SelectionSet selected) throws Exception {
      Time[] times = {
         ms("00:00:00", 0), ms("00:00:00", 500), ms("13:45:30", 0), ms("13:45:30", 250),
         ms("08:00:00", 500) };
      Object[][] rows = new Object[times.length + 1][];
      rows[0] = new Object[] { COL };
      SelectionSet vset = new SelectionSet();

      for(int i = 0; i < times.length; i++) {
         rows[i + 1] = new Object[] { times[i] };
         vset.add(times[i]);
      }

      String name = NAME + (++count);
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, name);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName("R");
      info.setDataRef(ref());
      info.setSortTypeValue(XConstants.SORT_ASC);
      viewsheet.addAssembly(list);

      Map<String, Set<Object>> values = new HashMap<>();
      values.put(COL, vset);
      Map<String, Map<String, Collection<Object>>> all = new HashMap<>();

      if(selected != null) {
         Map<String, Collection<Object>> cols = new HashMap<>();
         cols.put(COL, selected);
         all.put("R", cols);
      }

      new SelectionListVSAQuery(box, name).refreshSelectionValue0(
         new DefaultTableLens(rows), all, new HashMap<>(), values,
         new SelectionMeasureAggregation(false));
      return list.getSelectionList();
   }

   private static SelectionValue item(SelectionList list, String value) {
      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         if(value.equals(list.getSelectionValue(i).getValue())) {
            return list.getSelectionValue(i);
         }
      }

      return fail("no item " + value);
   }

   private static List<String> values(SelectionList list) {
      List<String> result = new ArrayList<>();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         result.add(list.getSelectionValue(i).getValue());
      }

      return result;
   }

   private static final String NAME = "SelectionList";
   private static final String COL = "TV";

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
