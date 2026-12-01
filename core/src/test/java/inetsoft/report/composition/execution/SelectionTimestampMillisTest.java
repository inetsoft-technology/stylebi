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
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82932: a selection list or tree on a timestamp (TIME_INSTANT) column with milliseconds
 * showed one item per distinct timestamp (two items "2026-01-01 00:00:00"), selecting an item
 * matched only the row of the exact second (the item value is "yyyy-MM-dd HH:mm:ss"), and a
 * timestamp that exists only with milliseconds could not be selected. As for a time (#82586),
 * an item stands for one second now: the rows of the second are one item (node), and the
 * selection matches all of them, in the selection set (in memory) and in the condition (pushed
 * to the database) of the list and the tree.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, SelectionTimestampMillisTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionTimestampMillisTest {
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

   // ---- selection list ----

   @Test
   void rowsOfOneSecondAreOneItem() throws Exception {
      SelectionList list = refreshList(null);
      assertEquals(List.of(S0, S8, S13), values(list));
   }

   @Test
   void timestampThatExistsOnlyWithMillisecondsCanBeSelected() throws Exception {
      // the selected value is parsed from the item value, so it has no milliseconds
      SelectionSet selected = new SelectionSet();
      selected.add(Tool.getData(XSchema.TIME_INSTANT, S8));
      SelectionList list = refreshList(selected);

      assertTrue(item(list, S8).isSelected());
      assertFalse(item(list, S0).isSelected());
      assertFalse(item(list, S13).isSelected());
   }

   @Test
   void selectedSecondIsOneSelectedItem() throws Exception {
      SelectionSet selected = new SelectionSet();
      selected.add(Tool.getData(XSchema.TIME_INSTANT, S13));
      SelectionList list = refreshList(selected);

      assertTrue(item(list, S13).isSelected());
      assertEquals(3, list.getSelectionValueCount());
   }

   @Test
   void selectionSetMatchesTheSecond() {
      SelectionSet set = new SelectionSet();
      set.add(Timestamp.valueOf(S0));

      assertTrue(set.contains(ms(S0, 0)));
      assertTrue(set.contains(ms(S0, 500)));
      assertTrue(set.contains(ms(S0, 999)));
      // a plain date (a normalized timestamp) is the same value
      assertTrue(set.contains(new Date(ms(S0, 500).getTime())));
      assertFalse(set.contains(ms("2026-01-01 00:00:01", 0)));
      assertFalse(set.contains(ms("2025-12-31 23:59:59", 999)));
   }

   @Test
   void selectionSetFloorsTimesBefore1970() {
      // -500ms is in the second [-1000, 0), not [0, 1000)
      SelectionSet set = new SelectionSet();
      set.add(new Timestamp(-1000L));

      assertTrue(set.contains(new Timestamp(-500L)));
      assertFalse(set.contains(new Timestamp(0L)));
   }

   @Test
   void conditionMatchesEveryRowOfTheSelectedSeconds() {
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(COL, XSchema.TIME_INSTANT), selected(S0, S13));

      assertTrue(matches(conds, ms(S0, 0)));
      assertTrue(matches(conds, ms(S0, 500)));
      assertTrue(matches(conds, ms(S13, 0)));
      assertTrue(matches(conds, ms(S13, 250)));
      assertFalse(matches(conds, ms(S8, 500)));
      assertFalse(matches(conds, ms("2026-01-01 00:00:01", 0)));
      assertFalse(matches(conds, ms("2026-01-01 13:45:29", 999)));

      conds = VSUtil.createSelectionConditionList(ref(COL, XSchema.TIME_INSTANT), selected(S8));
      assertTrue(matches(conds, ms(S8, 500)));
      assertFalse(matches(conds, ms(S0, 0)));
   }

   @Test
   void conditionFloorsTimesBefore1970() {
      List<Object> objs = new ArrayList<>();
      objs.add(new Timestamp(-500L));
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(COL, XSchema.TIME_INSTANT), objs);

      assertTrue(matches(conds, new Timestamp(-1000L)));
      assertTrue(matches(conds, new Timestamp(-1L)));
      assertFalse(matches(conds, new Timestamp(0L)));
   }

   @Test
   void conditionKeepsNullExactAndGroupsTheSecond() {
      List<Object> objs = new ArrayList<>();
      objs.add(null);
      objs.add(Tool.getData(XSchema.TIME_INSTANT, S8));
      objs.add(Tool.getData(XSchema.TIME_INSTANT, S8));
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(COL, XSchema.TIME_INSTANT), objs);

      // the second (>= and <, grouped), or, null
      assertEquals(5, conds.getSize());
      assertTrue(matches(conds, null));
      assertTrue(matches(conds, ms(S8, 500)));
      assertFalse(matches(conds, ms(S0, 0)));
   }

   @Test
   void cubeAndDateColumnsKeepTheExactCondition() {
      DataRef cubeRef = new CubeTimestampRef(COL);
      ConditionList conds = VSUtil.createSelectionConditionList(cubeRef, selected(S0, S8));
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.ONE_OF,
                   ((ConditionItem) conds.getItem(0)).getXCondition().getOperation());

      conds = VSUtil.createSelectionCondition(cubeRef, Tool.getData(XSchema.TIME_INSTANT, S0));
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.EQUAL_TO,
                   ((ConditionItem) conds.getItem(0)).getXCondition().getOperation());

      ColumnRef date = ref(COL, XSchema.DATE);
      List<Object> dates = new ArrayList<>();
      dates.add(java.sql.Date.valueOf("2026-01-01"));
      dates.add(java.sql.Date.valueOf("2026-01-02"));
      conds = VSUtil.createSelectionConditionList(date, dates);
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.ONE_OF,
                   ((ConditionItem) conds.getItem(0)).getXCondition().getOperation());
   }

   @Test
   void mergedItemsRoundTripThroughTheSavedStateOfTheList() throws Exception {
      // the items as the user sees them, two of them merged from rows with milliseconds
      SelectionList shown = refreshList(null);
      SelectionList state = new SelectionList();

      for(String value : List.of(S0, S8)) {
         SelectionValue sval = new SelectionValue(value, value);
         sval.setState(SelectionValue.STATE_SELECTED);
         state.addSelectionValue(sval);
      }

      assertEquals(List.of(S0, S8, S13), values(shown));

      // saved and restored as a bookmark keeps it (value strings without milliseconds)
      StringWriter xml = new StringWriter();
      state.writeXML(new PrintWriter(xml));
      SelectionList restored = new SelectionList();
      restored.parseXML(Tool.parseXML(new StringReader(xml.toString())).getDocumentElement());

      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, "Restored");
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName("R");
      info.setDataRef(ref(COL, XSchema.TIME_INSTANT));
      viewsheet.addAssembly(list);
      list.setStateSelectionList(restored);

      // the condition of the list matches every row of the two seconds
      ConditionList conds = list.getConditionList();
      assertTrue(matches(conds, ms(S0, 0)));
      assertTrue(matches(conds, ms(S0, 500)));
      assertTrue(matches(conds, ms(S8, 500)));
      assertFalse(matches(conds, ms(S13, 0)));
      assertFalse(matches(conds, ms(S13, 250)));

      // the selection passed to the other assemblies (association) contains the rows too
      Map<String, Map<String, Collection<Object>>> map = new HashMap<>();
      list.getSelection(map, true);
      Collection<Object> selected = map.get("R").get(COL);
      assertTrue(selected.contains(ms(S0, 500)));
      assertTrue(selected.contains(ms(S8, 500)));
      assertFalse(selected.contains(ms(S13, 250)));

      // and a refresh with that selection selects the two merged items, not the other one
      SelectionList refreshed = refreshList((SelectionSet) selected);
      assertEquals(List.of(S0, S8, S13), values(refreshed));
      assertTrue(item(refreshed, S0).isSelected());
      assertTrue(item(refreshed, S8).isSelected());
      assertFalse(item(refreshed, S13).isSelected());
   }

   @Test
   void plainDateWithMillisecondsAndLastSecondOfTheDayMatchTheirSecond() {
      // a script may set a java.util.Date with milliseconds as the selected object
      List<Object> objs = new ArrayList<>();
      objs.add(new Date(ms(S8, 750).getTime()));
      objs.add(Tool.getData(XSchema.TIME_INSTANT, "2026-01-01 23:59:59"));
      ConditionList conds = VSUtil.createSelectionConditionList(
         ref(COL, XSchema.TIME_INSTANT), objs);

      assertTrue(matches(conds, ms(S8, 0)));
      assertTrue(matches(conds, ms(S8, 500)));
      assertFalse(matches(conds, ms("2026-01-01 08:00:01", 0)));
      assertTrue(matches(conds, ms("2026-01-01 23:59:59", 500)));
      assertTrue(matches(conds, ms("2026-01-01 23:59:59", 999)));
      // the second after 23:59:59 is the next day, it isn't matched
      assertFalse(matches(conds, ms("2026-01-02 00:00:00", 0)));
      assertFalse(matches(conds, ms("2026-01-01 23:59:58", 999)));
   }

   // ---- selection tree ----

   @Test
   void treeRowsOfOneSecondAreOneNode() throws Exception {
      SelectionTreeVSAssembly tree = refreshTree(new String[] { COL }, new Object[][] {
         { ms(S0, 0) }, { ms(S0, 500) }, { ms(S8, 500) }, { ms(S13, 0) }, { ms(S13, 250) } });
      assertEquals(List.of(S0, S8, S13), values(tree.getCompositeSelectionValue()
                                                   .getSelectionList()));
   }

   @Test
   void treeLeavesOfOneSecondAreOneNode() throws Exception {
      SelectionTreeVSAssembly tree = refreshTree(new String[] { GRP, COL }, new Object[][] {
         { "A", ms(S0, 0) }, { "A", ms(S0, 500) }, { "A", ms(S8, 500) },
         { "B", ms(S0, 500) } });
      SelectionList roots = tree.getCompositeSelectionValue().getSelectionList();

      assertEquals(List.of("A", "B"), values(roots));
      assertEquals(List.of(S0, S8), values(children(item(roots, "A"))));
      assertEquals(List.of(S0), values(children(item(roots, "B"))));
   }

   @Test
   void treeLeafConditionMatchesTheSecondUnderItsParent() {
      SelectionTreeVSAssembly tree = tree(new String[] { GRP, COL },
         node(0, "A", node(1, S0)), node(0, "B", node(1, S8)));
      ConditionList conds = tree.getConditionList();

      assertTrue(matches(conds, "A", ms(S0, 0)));
      assertTrue(matches(conds, "A", ms(S0, 500)));
      assertTrue(matches(conds, "B", ms(S8, 500)));
      assertFalse(matches(conds, "B", ms(S0, 500)));
      assertFalse(matches(conds, "A", ms(S8, 500)));
   }

   @Test
   void treeParentConditionIsTheSecondAndedWithTheChild() {
      SelectionTreeVSAssembly tree = tree(new String[] { COL, GRP },
         node(0, S0, node(1, "A")), node(0, S8, node(1, "B")));
      ConditionList conds = tree.getConditionList();

      assertTrue(matches(conds, "A", ms(S0, 0)));
      assertTrue(matches(conds, "A", ms(S0, 500)));
      assertTrue(matches(conds, "B", ms(S8, 500)));
      assertFalse(matches(conds, "B", ms(S0, 500)));
      assertFalse(matches(conds, "A", ms(S8, 500)));
      assertFalse(matches(conds, "A", ms("2026-01-01 00:00:01", 0)));
   }

   // ---- helpers ----

   /** A cube (XMLA) timestamp column, a member is passed to the cube query as is. */
   private static class CubeTimestampRef extends ColumnRef {
      CubeTimestampRef(String name) {
         super(new AttributeRef(null, name));
         setDataType(XSchema.TIME_INSTANT);
      }

      @Override
      public int getRefType() {
         return DataRef.CUBE_DIMENSION;
      }
   }

   /** Evaluates the condition list in memory, with the filter that applies a selection. */
   private static boolean matches(ConditionList conds, Date ts) {
      DefaultTableLens lens = new DefaultTableLens(new Object[][] { { COL }, { ts } });
      ConditionFilter filter = new ConditionFilter(
         lens, new ConditionGroup(conds, Map.of(COL, 0)));
      return filter.moreRows(1);
   }

   private static boolean matches(ConditionList conds, String grp, Date ts) {
      DefaultTableLens lens = new DefaultTableLens(
         new Object[][] { { GRP, COL }, { grp, ts } });
      ConditionFilter filter = new ConditionFilter(
         lens, new ConditionGroup(conds, Map.of(GRP, 0, COL, 1)));
      return filter.moreRows(1);
   }

   /** The selected objects of the items, as SelectionListVSAssembly parses them. */
   private static List<Object> selected(String... values) {
      List<Object> objs = new ArrayList<>();

      for(String value : values) {
         objs.add(Tool.getData(XSchema.TIME_INSTANT, value));
      }

      return objs;
   }

   private static Timestamp ms(String ts, int millis) {
      return new Timestamp(Timestamp.valueOf(ts).getTime() + millis);
   }

   private static ColumnRef ref(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   /** Runs SelectionListVSAQuery.refreshSelectionValue0 on the column of the issue. */
   private SelectionList refreshList(SelectionSet selected) throws Exception {
      Timestamp[] times = {
         ms(S0, 0), ms(S0, 500), ms(S13, 0), ms(S13, 250), ms(S8, 500) };
      Object[][] rows = new Object[times.length + 1][];
      rows[0] = new Object[] { COL };
      SelectionSet vset = new SelectionSet();

      for(int i = 0; i < times.length; i++) {
         rows[i + 1] = new Object[] { times[i] };
         vset.add(times[i]);
      }

      String name = "SelectionList" + (++count);
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet, name);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) list.getInfo();
      info.setTableName("R");
      info.setDataRef(ref(COL, XSchema.TIME_INSTANT));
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

   /** Runs SelectionTreeVSAQuery.refreshSelectionValue0 on rows sorted by the columns. */
   private SelectionTreeVSAssembly refreshTree(String[] columns, Object[][] data)
      throws Exception
   {
      Object[][] rows = new Object[data.length + 1][];
      rows[0] = columns;
      System.arraycopy(data, 0, rows, 1, data.length);
      SelectionTreeVSAssembly tree = newTree(columns);

      new SelectionTreeVSAQuery(box, tree.getName()).refreshSelectionValue0(
         new DefaultTableLens(rows), new HashMap<>(), new HashMap<>(), new HashMap<>(),
         new SelectionMeasureAggregation(false));
      return tree;
   }

   private SelectionTreeVSAssembly tree(String[] columns, CompositeSelectionValue... nodes) {
      SelectionTreeVSAssembly tree = newTree(columns);
      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setLevel(-1);
      SelectionList slist = new SelectionList();

      for(CompositeSelectionValue node : nodes) {
         slist.addSelectionValue(node);
      }

      root.setSelectionList(slist);
      tree.setStateCompositeSelectionValue(root);
      return tree;
   }

   private SelectionTreeVSAssembly newTree(String[] columns) {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      tree.setTableName("R");
      DataRef[] refs = new DataRef[columns.length];

      for(int i = 0; i < columns.length; i++) {
         refs[i] = ref(columns[i], COL.equals(columns[i]) ? XSchema.TIME_INSTANT : XSchema.STRING);
      }

      tree.setDataRefs(refs);
      viewsheet.addAssembly(tree);
      return tree;
   }

   private static CompositeSelectionValue node(int level, String value,
                                               CompositeSelectionValue... children)
   {
      CompositeSelectionValue cval = new CompositeSelectionValue(value, value);
      cval.setLevel(level);
      cval.setState(SelectionValue.STATE_SELECTED);
      SelectionList slist = new SelectionList();

      for(CompositeSelectionValue child : children) {
         slist.addSelectionValue(child);
      }

      cval.setSelectionList(slist);
      return cval;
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

   private static final String COL = "TS";
   private static final String GRP = "grp";
   private static final String S0 = "2026-01-01 00:00:00";
   private static final String S8 = "2026-01-01 08:00:00";
   private static final String S13 = "2026-01-01 13:45:30";

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
}
