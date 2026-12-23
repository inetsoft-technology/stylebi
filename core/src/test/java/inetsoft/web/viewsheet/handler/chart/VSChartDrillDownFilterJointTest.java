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
package inetsoft.web.viewsheet.handler.chart;

import inetsoft.report.filter.ConditionGroup;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.DrillFilterInfo;
import inetsoft.util.CoreTool;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84131. A Drill Down Filter of a selection whose points are correlated (the Others/Others
 * bar: (A,''), (A,NULL), (D,abc), ...) must filter by the points, not by the cartesian product of
 * the values of each drilled field. The rows are the table of the bug, counted in memory with
 * the condition list the handler stores.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  CredentialService.class,
                                  VSChartDrillDownFilterJointTest.Cfg.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartDrillDownFilterJointTest {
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

   /** id, G, V, H. */
   private static final Object[][] ROWS = {
      { 1, "A", "abc", "h1" }, { 2, "A", "def", "h1" }, { 3, "A", "", "h1" },
      { 4, "A", null, "h2" }, { 5, "B", "xyz", "h1" }, { 6, "B", "", "h2" },
      { 7, "B", null, "h1" }, { 8, "B", "uvw", "h1" }, { 9, "C", "c1", "h1" },
      { 10, "C", "c2", "h1" }, { 11, "C", "", "h1" }, { 12, "D", "d1", "h1" },
      { 13, "D", "d2", "h1" }, { 14, "D", "abc", "h2" }, { 15, "D", null, "h1" },
      { 16, null, "abc", "h1" }, { 17, null, "q", "h1" }, { 18, null, "", "h2" },
      { 19, null, null, "h1" }
   };

   private final VSChartDrillHandler handler = new VSChartDrillHandler(null, null, null);

   /** The Others/Others bar of the report: rows 3, 4, 14, 15, 18, 19. */
   @Test
   void correlatedSelectionFiltersByThePoints() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", ""), point("G", "A", "V", null),
                   point("G", "D", "V", "abc"), point("G", "D", "V", null),
                   point("G", null, "V", ""), point("G", null, "V", null)),
         List.of("G", "V"), chart);

      assertEquals(Set.of(3, 4, 14, 15, 18, 19), rows(chart));

      // stored under the key of each drilled field, applied once
      ConditionList g = chart.getDrillFilterConditionList("G.self");
      ConditionList v = chart.getDrillFilterConditionList("V.self");
      assertNotNull(g);
      assertEquals(g, v);
      assertTrue(DrillFilterInfo.isJointCondition(g));
      assertEquals(Set.of("G.self", "V.self"), chart.getDrillFilterInfo().getFields());
   }

   /** The Others/abc bar is (A,abc), (D,abc): a product, unchanged per field conditions. */
   @Test
   void productSelectionKeepsThePerFieldConditions() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", "abc"), point("G", "D", "V", "abc")),
         List.of("G", "V"), chart);

      assertEquals(Set.of(1, 14), rows(chart));
      assertFalse(DrillFilterInfo.isJointCondition(chart.getDrillFilterConditionList("G.self")));
      assertFalse(DrillFilterInfo.isJointCondition(chart.getDrillFilterConditionList("V.self")));
      assertEquals(Set.of("G.self", "V.self"), chart.getDrillFilterInfo().getFields());
   }

   /** NULL and '' are different values: (A,''), (A,NULL) is a product of {A} x {'', NULL}. */
   @Test
   void nullAndEmptyAreDifferentValuesOfTheProductTest() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", ""), point("G", "A", "V", null)),
         List.of("G", "V"), chart);

      assertEquals(Set.of(3, 4), rows(chart));
      assertFalse(DrillFilterInfo.isJointCondition(chart.getDrillFilterConditionList("V.self")));
   }

   /** Two bars that do not form a rectangle are not the product of their values. */
   @Test
   void twoDiagonalBarsAreNotAProduct() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", "abc"), point("G", "B", "V", "xyz")),
         List.of("G", "V"), chart);

      assertEquals(Set.of(1, 5), rows(chart));
   }

   /** Only one drilled field: the per field condition. */
   @Test
   void singleFieldIsNotJoint() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A"), point("G", "D")), List.of("G"), chart);

      assertEquals(Set.of(1, 2, 3, 4, 12, 13, 14, 15), rows(chart));
      assertNull(chart.getDrillFilterConditionList("V.self"));
   }

   /** A field that is not drilled does not end up in the filter, whatever the points carry. */
   @Test
   void undrilledFieldsAreNotFiltered() {
      ChartVSAssembly chart = chart("G", "V", "H");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", "", "H", "h1"), point("G", "A", "V", null, "H", "h2"),
                   point("G", "D", "V", "abc", "H", "h2"), point("G", "D", "V", null, "H", "h1"),
                   point("G", null, "V", "", "H", "h2"),
                   point("G", null, "V", null, "H", "h1")),
         List.of("G", "V"), chart);

      assertEquals(Set.of(3, 4, 14, 15, 18, 19), rows(chart));
      assertNull(chart.getDrillFilterConditionList("H.self"));
      assertEquals(Set.of("G.self", "V.self"), chart.getDrillFilterInfo().getFields());
   }

   @Test
   void threeFields() {
      ChartVSAssembly chart = chart("G", "V", "H");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", "abc", "H", "h1"), point("G", "A", "V", null, "H", "h2"),
                   point("G", "D", "V", "abc", "H", "h2")),
         List.of("G", "V", "H"), chart);

      assertEquals(Set.of(1, 4, 14), rows(chart));
      assertEquals(Set.of("G.self", "V.self", "H.self"),
                   chart.getDrillFilterInfo().getFields());
   }

   /** Drill up of any one of the fields removes the whole joint filter. */
   @Test
   void drillUpOfAnyFieldRemovesTheJointFilter() {
      for(String field : new String[] { "G", "V" }) {
         ChartVSAssembly chart = jointChart();
         assertTrue(chart.hasDrillFilter());
         chart.setDrillFilterConditionList(field + ".self", null);

         assertFalse(chart.hasDrillFilter(), field);
         assertEquals(19, rows(chart).size(), field);
      }
   }

   /** Drill up removes only the latest drill of the field, as it always did. */
   @Test
   void drillUpKeepsTheOtherFilters() {
      ChartVSAssembly chart = chart("G", "V", "H");
      handler.processDrillDownFilter(selection(point("H", "h1")), List.of("H"), chart);
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", "abc"), point("G", "B", "V", "xyz")),
         List.of("G", "V"), chart);

      assertEquals(Set.of(1, 5), rows(chart));
      chart.setDrillFilterConditionList("V.self", null);

      assertEquals(Set.of("H.self"), chart.getDrillFilterInfo().getFields());
      assertEquals(Set.of(1, 2, 3, 5, 7, 8, 9, 10, 11, 12, 13, 15, 16, 17, 19), rows(chart));
   }

   /** The state is the plain per field XML, a restored joint filter is removed the same way. */
   @Test
   void jointFilterSurvivesTheSavedState() throws Exception {
      ChartVSAssembly chart = jointChart();
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      chart.writeDrillState(writer);
      writer.flush();

      String xml = buf.toString();
      // the format is unchanged: one drill_filter with a field and its conditions per key
      assertEquals(2, xml.split("<drill_filter>", -1).length - 1);
      assertFalse(xml.contains("joint"));

      Document doc = CoreTool.parseXML(new StringReader("<state>" + xml + "</state>"));
      ChartVSAssembly restored = chart("G", "V");
      restored.parseDrillState(doc.getDocumentElement());

      assertEquals(Set.of(3, 4, 14, 15, 18, 19), rows(restored));
      assertEquals(Set.of("G.self", "V.self"), restored.getDrillFilterInfo().getFields());

      restored.setDrillFilterConditionList("G.self", null);
      assertFalse(restored.hasDrillFilter());
   }

   @Test
   void cloneKeepsTheJointFilter() {
      ChartVSAssembly chart = jointChart();
      DrillFilterInfo copy = chart.getDrillFilterInfo().clone();

      assertEquals(chart.getDrillFilterInfo(), copy);
      copy.setDrillFilterConditionList("V.self", null);
      assertTrue(copy.getFields().isEmpty());
      assertEquals(Set.of("G.self", "V.self"), chart.getDrillFilterInfo().getFields());
   }

   /** A date level change in the binding editor drops the joint filter, which has two copies. */
   @Test
   void dateLevelChangeRemovesTheJointFilter() {
      VSChartDimensionRef year = dateDimension(String.valueOf(DateRangeRef.YEAR_INTERVAL));
      ChartVSAssembly chart = chart("V", "H");
      drillByDateAndValue(chart, year, point("H", "h1"));
      assertEquals(3, chart.getDrillFilterInfo().getFields().size());

      changeToQuarter(chart, year);

      assertEquals(Set.of("H.self"), chart.getDrillFilterInfo().getFields());
      assertEquals("H", ((ConditionItem) chart.getAllDrillFilterConditions().getItem(0))
         .getAttribute().getName());
   }

   /** The per field conditions of a product selection only lose the date field. */
   @Test
   void dateLevelChangeKeepsTheOtherPerFieldCondition() {
      VSChartDimensionRef year = dateDimension(String.valueOf(DateRangeRef.YEAR_INTERVAL));
      ChartVSAssembly chart = chart("V");
      drill(chart, year, point(year.getFullName(), "2001", "V", "abc"),
            point(year.getFullName(), "2004", "V", "abc"));

      changeToQuarter(chart, year);

      assertEquals(Set.of("V.self"), chart.getDrillFilterInfo().getFields());
   }

   /**
    * A change of a dynamic date level drops the joint filter whole. Cutting the date items out
    * of it left V='' AND V='abc', which matches no row, for the first reader.
    */
   @Test
   void dynamicDateLevelChangeDropsTheJointFilterWhole() {
      Viewsheet vs = new Viewsheet();
      VSChartDimensionRef design = dateDimension("$(lvl)");
      ChartVSAssembly chart = chart("V", "H");
      VSChartDimensionRef year = update(design, vs, DateRangeRef.YEAR_INTERVAL);
      drillByDateAndValue(chart, year, point("H", "h1"));
      chart.getVSChartInfo().addXField(design);
      assertEquals(3, chart.getDrillFilterInfo().getFields().size());

      update(design, vs, DateRangeRef.QUARTER_INTERVAL);
      assertTrue(design.runtimeDateLevelChange());

      String first = chart.getAllDrillFilterConditions().toString();
      assertEquals(first, chart.getAllDrillFilterConditions().toString());
      assertEquals(Set.of("H.self"), chart.getDrillFilterInfo().getFields());
      assertFalse(first.contains("abc"), first);
      assertTrue(first.contains("h1"), first);
   }

   /**
    * A crosstab path condition constrains several fields too, but it is not a joint filter: the
    * condition of the parent field stays, as before.
    */
   @Test
   void dynamicDateLevelChangeKeepsTheCrosstabParentCondition() {
      Viewsheet vs = new Viewsheet();
      VSDimensionRef design = dateDimension("$(lvl)");
      update(design, vs, DateRangeRef.YEAR_INTERVAL);
      update(design, vs, DateRangeRef.QUARTER_INTERVAL);
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      VSCrosstabInfo info = new VSCrosstabInfo();
      info.setDesignRowHeaders(new DataRef[] { design });
      crosstab.setVSCrosstabInfo(info);

      ColumnRef date = new ColumnRef(new DateRangeRef(
         "Year(DT)", new AttributeRef(null, "DT"), DateRangeRef.YEAR_INTERVAL));
      date.setDataType(XSchema.DATE);
      ConditionList path = new ConditionList();
      path.append(new ConditionItem(date, equalTo(XSchema.INTEGER, 2001), 0));
      path.append(new JunctionOperator(JunctionOperator.AND, 0));
      path.append(new ConditionItem(column("State"), equalTo(XSchema.STRING, "NJ"), 0));
      assertTrue(DrillFilterInfo.isJointCondition(path));
      crosstab.setDrillFilterConditionList("City.self", path);

      for(int i = 0; i < 2; i++) {
         ConditionList result = crosstab.getAllDrillFilterConditions();
         assertEquals(Set.of("City.self"), crosstab.getDrillFilterInfo().getFields());
         assertTrue(result.toString().contains("NJ"), result.toString());
      }
   }

   // ----- helpers

   private static Condition equalTo(String type, Object value) {
      Condition condition = new Condition(type);
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue(value);
      return condition;
   }

   private static VSChartDimensionRef dateDimension(String level) {
      VSChartDimensionRef dim = new VSChartDimensionRef(dateColumn());
      dim.setGroupColumnValue("DT");
      dim.setDataType(XSchema.DATE);
      dim.setDateLevelValue(level);
      return dim;
   }

   private static ColumnRef dateColumn() {
      AttributeRef ref = new AttributeRef(null, "DT");
      ref.setDataType(XSchema.DATE);
      ColumnRef col = new ColumnRef(ref);
      col.setDataType(XSchema.DATE);
      return col;
   }

   /** Run the dimension as a query does, with the variable of the date level set. */
   private static VSChartDimensionRef update(VSDimensionRef dim, Viewsheet vs, int level) {
      dim.getDynamicValues().stream()
         .filter(value -> "$(lvl)".equals(value.getDValue()))
         .forEach(value -> value.setRValue(level));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(dateColumn());
      return (VSChartDimensionRef) dim.update(vs, columns).get(0);
   }

   private void drill(ChartVSAssembly chart, VSChartDimensionRef date, Object[]... points) {
      List<ChartRef> refs = new ArrayList<>(List.of(chart.getVSChartInfo().getRTXFields()));
      refs.add(0, date);
      chart.getVSChartInfo().setRTXFields(refs.toArray(new ChartRef[0]));
      handler.processDrillDownFilter(
         selection(points), List.of(date.getFullName(), "V"), chart);
   }

   /** Drill H first, then a correlated selection of the date and V. */
   private void drillByDateAndValue(ChartVSAssembly chart, VSChartDimensionRef date,
                                    Object[] other)
   {
      handler.processDrillDownFilter(selection(other), List.of("H"), chart);
      drill(chart, date, point(date.getFullName(), "2001", "V", ""),
            point(date.getFullName(), "2004", "V", "abc"));
      assertTrue(DrillFilterInfo.isJointCondition(chart.getDrillFilterConditionList("V.self")));
   }

   private static void changeToQuarter(ChartVSAssembly chart, VSChartDimensionRef year) {
      VSChartDimensionRef quarter = year.clone();
      quarter.setDateLevelValue(String.valueOf(DateRangeRef.QUARTER_INTERVAL));
      new VSAssemblyInfoHandler(null, null, null, null, null).dateLevelChanged(
         chart.getDrillFilterInfo(), new DataRef[] { year }, new DataRef[] { quarter });
   }

   private ChartVSAssembly jointChart() {
      ChartVSAssembly chart = chart("G", "V");
      handler.processDrillDownFilter(
         selection(point("G", "A", "V", ""), point("G", "A", "V", null),
                   point("G", "D", "V", "abc"), point("G", "D", "V", null),
                   point("G", null, "V", ""), point("G", null, "V", null)),
         List.of("G", "V"), chart);
      return chart;
   }

   private static ColumnRef column(String name) {
      AttributeRef ref = new AttributeRef(null, name);
      ref.setDataType(XSchema.STRING);
      ColumnRef col = new ColumnRef(ref);
      col.setDataType(XSchema.STRING);
      return col;
   }

   private static ChartVSAssembly chart(String... fields) {
      ChartRef[] refs = new ChartRef[fields.length];

      for(int i = 0; i < refs.length; i++) {
         refs[i] = new VSChartDimensionRef(column(fields[i]));
      }

      ChartVSAssembly chart = new ChartVSAssembly(new Viewsheet(), "Chart1");
      chart.getVSChartInfo().setRTXFields(refs);
      return chart;
   }

   /** A point as field, value pairs. */
   private static Object[] point(Object... pairs) {
      return pairs;
   }

   private static VSSelection selection(Object[]... points) {
      VSSelection selection = new VSSelection();
      selection.setRange(VSSelection.NONE_RANGE);

      for(Object[] point : points) {
         VSPoint vpoint = new VSPoint();

         for(int i = 0; i < point.length; i += 2) {
            VSFieldValue value = new VSFieldValue((String) point[i], point[i + 1], true);
            value.setStringData(true);
            vpoint.addValue(value);
         }

         selection.addPoint(vpoint);
      }

      return selection;
   }

   /** The ids of the rows the drill filters of the chart keep, compared as a database does. */
   private static Set<Integer> rows(ChartVSAssembly chart) {
      ConditionList list = chart.getAllDrillFilterConditions();
      Set<Integer> ids = new TreeSet<>();

      if(list == null || list.isEmpty()) {
         for(Object[] row : ROWS) {
            ids.add((Integer) row[0]);
         }

         return ids;
      }

      list = list.clone();

      for(int i = 0; i < list.getSize(); i++) {
         if(list.getItem(i) instanceof ConditionItem item &&
            item.getXCondition() instanceof Condition cond)
         {
            cond.setCaseSensitive(true);
         }
      }

      Map<String, Integer> index = new HashMap<>();
      index.put("G", 0);
      index.put("V", 1);
      index.put("H", 2);
      ConditionGroup group = new ConditionGroup(list, index);

      for(Object[] row : ROWS) {
         if(group.evaluate(new Object[] { row[1], row[2], row[3] })) {
            ids.add((Integer) row[0]);
         }
      }

      return ids;
   }
}
