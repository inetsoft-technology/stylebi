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
package inetsoft.uql.viewsheet.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.Date;
import java.util.function.BiConsumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The four optional Gantt dependency slots, Task ID, Predecessor, Link Type and Lag: dimension
 * fields that sit beside Start, End and Milestone as query columns but never receive aesthetic
 * frames and never enter the time scale.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttLinkBindingTest {
   private static final String[] NAMES = { "Id", "Pred", "Type", "Lag" };

   private ColumnSelection columns;
   private GanttVSChartInfo info;

   @BeforeEach
   void setUp() {
      columns = new ColumnSelection();
      columns.addAttribute(column("Task", XSchema.STRING));
      columns.addAttribute(column("Start", XSchema.DATE));
      columns.addAttribute(column("End", XSchema.DATE));
      columns.addAttribute(column("Base1", XSchema.DATE));
      columns.addAttribute(column("Base2", XSchema.DATE));

      for(String name : NAMES) {
         columns.addAttribute(column(name, XSchema.STRING));
      }

      info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      info.addYField(dim("Task"));
      info.setStartField(measure("Start", XSchema.DATE));
      info.setEndField(measure("End", XSchema.DATE));
      info.setTaskIdField(dim("Id"));
      info.setPredecessorField(dim("Pred"));
      info.setLinkTypeField(dim("Type"));
      info.setLagField(dim("Lag"));
   }

   @Test
   void eachFieldIsReadBack() {
      assertEquals("Id", info.getTaskIdField().getFullName());
      assertEquals("Pred", info.getPredecessorField().getFullName());
      assertEquals("Type", info.getLinkTypeField().getFullName());
      assertEquals("Lag", info.getLagField().getFullName());
      assertNull(info.getRTTaskIdField());
      assertNull(info.getRTPredecessorField());
      assertNull(info.getRTLinkTypeField());
      assertNull(info.getRTLagField());

      update();

      assertEquals("Id", info.getRTTaskIdField().getFullName());
      assertEquals("Pred", info.getRTPredecessorField().getFullName());
      assertEquals("Type", info.getRTLinkTypeField().getFullName());
      assertEquals("Lag", info.getRTLagField().getFullName());

      // unbinding is picked up by the next update
      info.setLagField(null);
      update();

      assertNull(info.getLagField());
      assertNull(info.getRTLagField());
      assertNotNull(info.getRTTaskIdField());
   }

   @Test
   void theFieldsAreInMergedRTFields() {
      info.setBaselineStartField(measure("Base1", XSchema.DATE));
      info.setBaselineEndField(measure("Base2", XSchema.DATE));
      update();

      String[] merged = Arrays.stream(info.getMergedRTFields())
         .map(VSDataRef::getFullName).toArray(String[]::new);

      for(String name : NAMES) {
         assertEquals(1, count(info.getMergedRTFields(), name), name);
         assertEquals(1, count(info.getFields(), name), name);
      }

      // after Baseline End, in the slot order
      int base = Arrays.asList(merged).indexOf(info.getRTBaselineEndField().getFullName());
      assertTrue(base >= 0);
      assertEquals(Arrays.asList(NAMES), Arrays.asList(merged).subList(base + 1, base + 5));

      for(boolean runtime : new boolean[] { true, false }) {
         ChartRef[] binding = info.getBindingRefs(runtime);

         for(String name : NAMES) {
            assertEquals(1, count(binding, name), name);
         }
      }
   }

   @Test
   void theFieldsAreNotGanttMeasures() {
      update();

      for(String name : NAMES) {
         assertTrue(info.getGanttFields(true).stream().noneMatch(r -> name.equals(r.getFullName())));
         assertTrue(info.getGanttFields(false).stream().noneMatch(r -> name.equals(r.getFullName())));
         assertTrue(info.getAestheticAggregateRefs(true).stream()
                       .noneMatch(r -> name.equals(r.getFullName())));
      }
   }

   @Test
   void xmlRoundTripKeepsTheFields() throws Exception {
      update();
      GanttVSChartInfo parsed = roundTrip(info);

      assertEquals("Id", parsed.getTaskIdField().getFullName());
      assertEquals("Pred", parsed.getPredecessorField().getFullName());
      assertEquals("Type", parsed.getLinkTypeField().getFullName());
      assertEquals("Lag", parsed.getLagField().getFullName());
      assertInstanceOf(VSChartDimensionRef.class, parsed.getTaskIdField());
      assertEquals(XConstants.SORT_NONE, ((VSChartDimensionRef) parsed.getLagField()).getOrder());

      StringWriter sw = new StringWriter();
      info.writeXML(new PrintWriter(sw, true));
      String xml = sw.toString();

      for(String tag : new String[] { "taskId", "predecessor", "linkType", "lag",
                                       "rtaskId", "rpredecessor", "rlinkType", "rlag" })
      {
         assertTrue(xml.contains("<" + tag + ">"), tag);
      }
   }

   @Test
   void oldXmlLoadsWithoutTheFields() throws Exception {
      info.setTaskIdField(null);
      info.setPredecessorField(null);
      info.setLinkTypeField(null);
      info.setLagField(null);
      GanttVSChartInfo parsed = roundTrip(info);

      assertNull(parsed.getTaskIdField());
      assertNull(parsed.getPredecessorField());
      assertNull(parsed.getLinkTypeField());
      assertNull(parsed.getLagField());
      assertNotNull(parsed.getStartField());
   }

   @Test
   void cloneAndEqualsContentCoverTheFields() {
      GanttVSChartInfo copy = (GanttVSChartInfo) info.clone();

      assertTrue(info.equalsContent(copy));
      assertNotSame(info.getTaskIdField(), copy.getTaskIdField());
      assertNotSame(info.getPredecessorField(), copy.getPredecessorField());
      assertNotSame(info.getLinkTypeField(), copy.getLinkTypeField());
      assertNotSame(info.getLagField(), copy.getLagField());

      check("TaskId", GanttVSChartInfo::setTaskIdField);
      check("Predecessor", GanttVSChartInfo::setPredecessorField);
      check("LinkType", GanttVSChartInfo::setLinkTypeField);
      check("Lag", GanttVSChartInfo::setLagField);
   }

   private void check(String slot, BiConsumer<GanttVSChartInfo, ChartRef> setter) {
      GanttVSChartInfo copy = (GanttVSChartInfo) info.clone();
      setter.accept(copy, dim("Other"));
      assertFalse(info.equalsContent(copy), slot + " changed");

      setter.accept(copy, null);
      assertFalse(info.equalsContent(copy), slot + " cleared");
   }

   @Test
   void renameDependedRenamesTheFields() {
      VSChartDimensionRef[] refs = {
         (VSChartDimensionRef) info.getTaskIdField(), (VSChartDimensionRef) info.getPredecessorField(),
         (VSChartDimensionRef) info.getLinkTypeField(), (VSChartDimensionRef) info.getLagField() };

      for(VSChartDimensionRef ref : refs) {
         ref.setSortByColValue("$(old)");
      }

      info.renameDepended("old", "new", new Viewsheet());

      for(VSChartDimensionRef ref : refs) {
         assertEquals("$(new)", ref.getSortByColValue(), ref.getFullName());
      }

      // the info exposes the dynamic values of the four slots, 7 each (sort by is not one)
      int with = info.getDynamicValues().size();
      info.setTaskIdField(null);
      info.setPredecessorField(null);
      info.setLinkTypeField(null);
      info.setLagField(null);

      assertEquals(4 * 7, with - info.getDynamicValues().size());
   }

   @Test
   void removeFieldsClearsThem() {
      update();
      info.removeFields();

      assertNull(info.getTaskIdField());
      assertNull(info.getPredecessorField());
      assertNull(info.getLinkTypeField());
      assertNull(info.getLagField());
   }

   @Test
   void getFieldByNameFindsTheFields() {
      update();

      for(String name : NAMES) {
         assertNotNull(info.getFieldByName(name, false), name);
         assertNotNull(info.getFieldByName(name, true), name);
         assertNotNull(info.getFieldByName(name, true, false), name);
         assertNotNull(info.getFieldByName(name, false, true), name);
      }

      assertSame(info.getRTLinkTypeField(), info.getFieldByName("Type", true));
      assertSame(info.getLinkTypeField(), info.getFieldByName("Type", false));
   }

   @Test
   void replaceFieldSwapsTheFields() {
      VSChartDimensionRef replacement = dim("Other");

      assertTrue(info.replaceField(info.getPredecessorField(), replacement));
      assertSame(replacement, info.getPredecessorField());
      assertEquals("Id", info.getTaskIdField().getFullName());
   }

   @Test
   void theGeneratorNamesCarryTheFields() {
      Date d = new Date(1767312000000L);
      Object[][] rows = {
         { "Task", "Min(Start)", "Max(End)", "Id", "Pred", "Type", "Lag" },
         { "A", d, new Date(d.getTime() + 86400000L * 5), "1", "", "", "" },
         { "B", d, new Date(d.getTime() + 86400000L * 9), "2", "1", "FS", "0" }
      };

      assertTrue(generate(rows, true).getElementCount() > 0);

      // a bound column the data lacks fails like any other Gantt field
      Object[][] missing = {
         { "Task", "Min(Start)", "Max(End)", "Id", "Type", "Lag" },
         { "A", d, new Date(d.getTime() + 86400000L * 5), "1", "", "" }
      };
      MessageException ex = assertThrows(MessageException.class, () -> generate(missing, true));
      assertTrue(ex.getMessage().contains("Pred"), ex.getMessage());
   }

   private EGraph generate(Object[][] rows, boolean modern) {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      VSChartDimensionRef task = dim("Task");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(task);
      gantt.setRTYFields(new ChartRef[] { task });
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      Function<String, VSChartDimensionRef> link = n -> {
         VSChartDimensionRef ref = dim(n);
         ref.setOrder(XConstants.SORT_NONE);
         return ref;
      };

      gantt.setRTTaskIdField(link.apply("Id"));
      gantt.setRTPredecessorField(link.apply("Pred"));
      gantt.setRTLinkTypeField(link.apply("Type"));
      gantt.setRTLagField(link.apply("Lag"));

      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(gantt);
      chart.setChartDescriptor(new ChartDescriptor());
      chart.setVizMark(modern ? VizMark.MODERN_LIGHT : null);

      GraphGenerator gen = GraphGenerator.getGenerator(
         chart, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE,
         new Dimension(600, 300));
      return gen.createEGraph();
   }

   private void update() {
      info.update(new Viewsheet(), columns, false, null, null, null);
   }

   private static GanttVSChartInfo roundTrip(GanttVSChartInfo src) throws Exception {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      src.writeXML(pw);
      pw.flush();

      GanttVSChartInfo parsed = new GanttVSChartInfo();
      parsed.parseXML(Tool.parseXML(new StringReader(sw.toString())).getDocumentElement());
      return parsed;
   }

   private static long count(VSDataRef[] refs, String name) {
      return Arrays.stream(refs).filter(r -> name.equals(r.getFullName())).count();
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef col = new ColumnRef(new AttributeRef(null, name));
      col.setDataType(type);
      return col;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(name);
      dim.setDataType(XSchema.STRING);
      dim.setOrder(XConstants.SORT_NONE);
      return dim;
   }

   private static VSChartAggregateRef measure(String name, String type) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(type);
      return ref;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new inetsoft.report.internal.binding.BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
