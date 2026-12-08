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

import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.util.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt Progress binding slot: a numeric measure that lives beside Start, End and Milestone
 * but never receives aesthetic frames.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttProgressBindingTest {
   private ColumnSelection columns;
   private GanttVSChartInfo info;

   @BeforeEach
   void setUp() {
      columns = new ColumnSelection();
      columns.addAttribute(column("Task", XSchema.STRING));
      columns.addAttribute(column("Start", XSchema.DATE));
      columns.addAttribute(column("End", XSchema.DATE));
      columns.addAttribute(column("Pct", XSchema.DOUBLE));

      info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      info.addYField(dim("Task"));
      info.setStartField(measure("Start", XSchema.DATE));
      info.setEndField(measure("End", XSchema.DATE));
      info.setProgressField(measure("Pct", XSchema.DOUBLE));
   }

   @Test
   void testProgressXmlRoundTrip() throws Exception {
      GanttVSChartInfo parsed = roundTrip(info);

      assertNotNull(parsed.getProgressField());
      assertEquals(info.getProgressField().getFullName(), parsed.getProgressField().getFullName());
   }

   @Test
   void testOldXmlLoadsWithoutProgress() throws Exception {
      info.setProgressField(null);
      GanttVSChartInfo parsed = roundTrip(info);

      assertNull(parsed.getProgressField());
      assertNotNull(parsed.getStartField());
   }

   @Test
   void testProgressInFieldsAndMergedRuntimeFields() {
      update();

      assertEquals(1, count(info.getFields(), "Pct"));
      assertEquals(1, count(info.getMergedRTFields(), "Pct"));
      assertNotNull(info.getRTProgressField());
      assertTrue(Arrays.stream(info.getBindingRefs(true))
                    .anyMatch(r -> "Pct".equals(r.getFullName())));
      assertTrue(Arrays.stream(info.getBindingRefs(false))
                    .anyMatch(r -> "Pct".equals(r.getFullName())));
   }

   @Test
   void testRuntimeProgressIsRecomputedOnUpdate() {
      update();
      assertNotNull(info.getRTProgressField());

      info.setProgressField(null);
      update();

      assertNull(info.getRTProgressField());
   }

   @Test
   void testProgressNotAnAestheticAggregate() {
      update();

      assertTrue(info.getAestheticAggregateRefs(true).stream()
                    .noneMatch(r -> "Pct".equals(r.getFullName())));
      assertTrue(info.getAestheticAggregateRefs(false).stream()
                    .noneMatch(r -> "Pct".equals(r.getFullName())));
      assertTrue(info.getGanttFields(false).stream()
                    .noneMatch(r -> "Pct".equals(r.getFullName())));
      assertTrue(info.getGanttFields(true).stream()
                    .noneMatch(r -> "Pct".equals(r.getFullName())));
   }

   @Test
   void testCloneAndEquals() {
      GanttVSChartInfo copy = (GanttVSChartInfo) info.clone();

      assertTrue(info.equalsContent(copy));
      assertNotSame(info.getProgressField(), copy.getProgressField());

      copy.setProgressField(measure("Other", XSchema.DOUBLE));
      assertFalse(info.equalsContent(copy));

      copy.setProgressField(null);
      assertFalse(info.equalsContent(copy));
   }

   @Test
   void testRemoveFieldsClearsProgress() {
      info.removeFields();

      assertNull(info.getProgressField());
   }

   @Test
   void testChangeToBarKeepsProgressAsMeasure() {
      ChartInfo result = new ChangeChartTypeProcessor(
         GraphTypes.CHART_GANTT, GraphTypes.CHART_BAR, null, info).process();

      assertFalse(result instanceof GanttChartInfo && ((GanttChartInfo) result).getProgressField() != null);
      assertTrue(Arrays.stream(result.getYFields()).anyMatch(r -> "Pct".equals(r.getFullName())),
                 "Progress must be carried to Y");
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
      return dim;
   }

   private static VSChartAggregateRef measure(String name, String type) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(name);
      ref.setOriginalDataType(type);
      return ref;
   }
}
