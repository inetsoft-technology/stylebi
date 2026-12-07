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

import inetsoft.report.filter.ConditionGroup;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.ConditionListHandler;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83179, #83180: exclude, zoom and brush on a chart dimension VS with the named groups
 * G = [abc, ''] and H = [ABC, abd]. Since #83009 G claims the NULL and '' rows, so excluding
 * G must remove them, and a lasso (ONE_OF) zoom of G must keep them. The condition lists are
 * built from real chart selections the way ChartVSAQuery.setSharedCondition builds them:
 * group names replaced by the members, then the exclude list negated. The rows each list keeps
 * are counted in memory (case-sensitive, as a database compares) against the expected rows,
 * and the list pushed to Oracle must bind no '', which Oracle stores as NULL.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  ChartNamedGroupExcludeConditionTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartNamedGroupExcludeConditionTest {
   @Configuration
   static class Cfg {
      @Bean
      XRepository repository() {
         return Mockito.mock(XRepository.class);
      }

      @Bean
      inetsoft.uql.service.DataSourceRegistry dataSourceRegistry() {
         return Mockito.mock(inetsoft.uql.service.DataSourceRegistry.class);
      }
   }

   /** VS, W. */
   private static final Object[][] ROWS = {
      { "abc", "x" }, { "abc", "y" }, { "ABC", "x" }, { "abc ", "y" }, { " abc", "x" },
      { "", "y" }, { "a%c", "x" }, { "a_c", "y" }, { "O'Brien", "x" }, { "null", "y" },
      { "abd", "x" }, { null, "y" }, { null, "x" }, { null, "y" }
   };

   private static final Predicate<Object[]> G = r -> r[0] == null || "abc".equals(r[0]) ||
      "".equals(r[0]);
   private static final Predicate<Object[]> H = r -> "ABC".equals(r[0]) || "abd".equals(r[0]);
   private static final Predicate<Object[]> WX = r -> "x".equals(r[1]);

   private static ColumnRef column(String name) {
      AttributeRef ref = new AttributeRef(null, name);
      ref.setDataType(XSchema.STRING);
      ColumnRef col = new ColumnRef(ref);
      col.setDataType(XSchema.STRING);
      return col;
   }

   /** A chart on VS (named groups G and H if grouped) and W. */
   private static ChartVSAssembly chart(boolean grouped) {
      return chart(grouped, false);
   }

   /**
    * @param wFirst W before VS. A lasso builds its condition tree in the order of the fields,
    *               so with W first several VS values under one W become VS ONE_OF[...].
    */
   private static ChartVSAssembly chart(boolean grouped, boolean wFirst) {
      VSChartDimensionRef vs = new VSChartDimensionRef(column("VS"));

      if(grouped) {
         SNamedGroupInfo info = new SNamedGroupInfo();
         AttributeRef gref = new AttributeRef(null, "VS");
         gref.setDataType(XSchema.STRING);
         info.setDataRef(gref);
         info.setGroupValue("G", Arrays.asList("abc", ""));
         info.setGroupValue("H", Arrays.asList("ABC", "abd"));
         vs.setNamedGroupInfo(info);
      }

      VSChartDimensionRef w = new VSChartDimensionRef(column("W"));
      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.getVSChartInfo().setRTXFields(wFirst ? new ChartRef[] { w, vs } :
                                          new ChartRef[] { vs, w });
      return chart;
   }

   /** A selection of points, each a list of field, value pairs. */
   private static VSSelection selection(int range, Object[]... points) {
      VSSelection selection = new VSSelection();
      selection.setRange(range);

      for(Object[] point : points) {
         VSPoint vpoint = new VSPoint();

         for(int i = 0; i < point.length; i += 2) {
            vpoint.addValue(new VSFieldValue((String) point[i], point[i + 1], true));
         }

         selection.addPoint(vpoint);
      }

      return selection;
   }

   private static ConditionItem item(String column, int op, Object... values) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(op);

      for(Object val : values) {
         cond.addValue(val);
      }

      return new ConditionItem(column(column), cond, 0);
   }

   private static Object[] point(Object... pairs) {
      return pairs;
   }

   /** The zoom condition list as ChartVSAQuery.setSharedCondition builds it. */
   private static ConditionList zoomConditions(ChartVSAssembly chart) {
      return chart.getZoomConditionList(
         null, c -> c == null ? null : VSAQuery.replaceGroupValues(c, chart));
   }

   private static int count(ConditionList conds) {
      ConditionList list = (ConditionList) conds.clone();

      for(int i = 0; i < list.getSize(); i++) {
         if(list.getItem(i) instanceof ConditionItem item &&
            item.getXCondition() instanceof Condition cond)
         {
            cond.setCaseSensitive(true);
         }
      }

      Map<String, Integer> index = new HashMap<>();
      index.put("VS", 0);
      index.put("W", 1);
      ConditionGroup group = new ConditionGroup(list, index);
      int n = 0;

      for(Object[] row : ROWS) {
         if(group.evaluate(row.clone())) {
            n++;
         }
      }

      return n;
   }

   private static int expected(Predicate<Object[]> keep) {
      return (int) Arrays.stream(ROWS).filter(keep).count();
   }

   /** The values the list binds when it is pushed to an Oracle data source. */
   private static List<Object> oracleBinds(ConditionList conds) throws Exception {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug83179-oracle");
      ds.setDriver("oracle.jdbc.OracleDriver");
      ds.setURL("jdbc:oracle:thin:@localhost:1521:x");
      ds.setRuntimeProductName("oracle");

      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      sql.setParseSQL(true);

      synchronized(sql) {
         sql.setSQLString("select t.VS, t.W from t");
         sql.wait();
      }

      VariableTable vars = new VariableTable();
      XFilterNode node = new ConditionListHandler()
         .createXFilterNode((ConditionList) conds.clone(), sql, vars);
      sql.setWhere(node);
      sql.clearSQLString();
      String text = sql.getSQLString();
      List<Object> binds = new ArrayList<>();
      Matcher m = Pattern.compile("\\$\\(([^)]+)\\)").matcher(text);

      while(m.find()) {
         Object val = vars.get(m.group(1));

         if(val instanceof Object[] arr) {
            binds.addAll(Arrays.asList(arr));
         }
         else {
            binds.add(val);
         }
      }

      return binds;
   }

   /** Checks the rows the chart's zoom/exclude conditions keep, and the Oracle SQL. */
   private static void check(ChartVSAssembly chart, Predicate<Object[]> keep, int rows)
      throws Exception
   {
      check(zoomConditions(chart), keep, rows);
   }

   /** Checks the rows a condition list keeps, and its Oracle SQL. */
   private static void check(ConditionList conds, Predicate<Object[]> keep, int rows)
      throws Exception
   {
      assertNotNull(conds);
      assertEquals(rows, expected(keep), "test data");
      assertEquals(rows, count(conds), conds.toString());
      List<Object> binds = oracleBinds(conds);
      assertFalse(binds.contains(""), "Oracle binds '': " + binds + " " + conds);
   }

   private static void exclude(ChartVSAssembly chart, int range, Object[]... points) {
      chart.setExcludeSelection(selection(range, points));
   }

   private static void zoom(ChartVSAssembly chart, int range, Object[]... points) {
      chart.setZoomSelection(selection(range, points));
   }

   /** Excluding G removes its NULL and '' rows as well (#83179). */
   @Test
   void excludeGroupWithBlankMember() throws Exception {
      ChartVSAssembly chart = chart(true);
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "G"));
      check(chart, G.negate(), 8);
   }

   /** Exclude G, then H: the second exclusion is merged into the first (OR of points). */
   @Test
   void excludeTwoGroups() throws Exception {
      ChartVSAssembly chart = chart(true);
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "G"), point("VS", "H"));
      check(chart, G.or(H).negate(), 6);
   }

   /** A lasso exclude of G and H is one ONE_OF item. */
   @Test
   void lassoExcludeTwoGroups() throws Exception {
      ChartVSAssembly chart = chart(true);
      exclude(chart, VSSelection.PHYSICAL_RANGE, point("VS", "G"), point("VS", "H"));
      check(chart, G.or(H).negate(), 6);
   }

   /** H claims no NULL, so excluding it keeps the NULL rows. */
   @Test
   void excludeGroupWithoutBlankKeepsNulls() throws Exception {
      ChartVSAssembly chart = chart(true);
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "H"));
      check(chart, H.negate(), 12);
   }

   /** No named group: excluding the null point removes only the NULL rows, as before. */
   @Test
   void excludeNullWithoutGroup() throws Exception {
      ChartVSAssembly chart = chart(false);
      exclude(chart, VSSelection.NONE_RANGE, point("VS", null));
      check(chart, r -> r[0] != null, 11);
   }

   /** A lasso zoom of G and H keeps G's NULL and '' rows (it kept no row). */
   @Test
   void lassoZoomTwoGroups() throws Exception {
      ChartVSAssembly chart = chart(true);
      zoom(chart, VSSelection.PHYSICAL_RANGE, point("VS", "G"), point("VS", "H"));
      check(chart, G.or(H), 8);
   }

   /**
    * ONE_OF[G,H] AND W = x, the shape of a brush or show-details list: the item after the
    * group's block must stay ANDed with the whole block, not join its OR chain.
    */
   @Test
   void groupOneOfFollowedByAnd() throws Exception {
      ChartVSAssembly chart = chart(true);
      ConditionList list = new ConditionList();
      list.append(item("VS", XCondition.ONE_OF, "G", "H"));
      list.append(new JunctionOperator(JunctionOperator.AND, 0));
      list.append(item("W", XCondition.EQUAL_TO, "x"));
      check(VSAQuery.replaceGroupValues(list, chart), G.or(H).and(WX), 4);
   }

   /**
    * A lasso over (x, G), (x, H), (y, G) of a chart on W, VS:
    * W = x AND VS ONE_OF[G,H] OR W = y AND VS = G. The OR after the group's block must not be
    * pulled into it.
    */
   @Test
   void lassoZoomOneOfFollowedByOr() throws Exception {
      ChartVSAssembly chart = chart(true, true);
      zoom(chart, VSSelection.PHYSICAL_RANGE, point("W", "x", "VS", "G"),
           point("W", "x", "VS", "H"), point("W", "y", "VS", "G"));
      assertTrue(chart.getZoomConditionList(null).toString().contains("[one of] [G,H]"),
                 chart.getZoomConditionList(null).toString());
      check(chart, WX.and(G.or(H)).or(WX.negate().and(G)), 8);
   }

   /** The same lasso zoom, then exclude G. */
   @Test
   void lassoZoomAndExclude() throws Exception {
      ChartVSAssembly chart = chart(true, true);
      zoom(chart, VSSelection.PHYSICAL_RANGE, point("W", "x", "VS", "G"),
           point("W", "x", "VS", "H"), point("W", "y", "VS", "G"));
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "G"));
      check(chart, WX.and(H), 2);
   }

   /** Zoom W = x and exclude G. */
   @Test
   void zoomAndExclude() throws Exception {
      ChartVSAssembly chart = chart(true);
      zoom(chart, VSSelection.NONE_RANGE, point("W", "x"));
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "G"));
      check(chart, WX.and(G.negate()), 5);
   }

   /** Exclude the point (G, x) of a two-dimension chart. */
   @Test
   void excludeGroupAndWPoint() throws Exception {
      ChartVSAssembly chart = chart(true);
      exclude(chart, VSSelection.NONE_RANGE, point("VS", "G", "W", "x"));
      check(chart, G.and(WX).negate(), 12);
   }
}
