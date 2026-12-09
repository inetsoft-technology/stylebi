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
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Tool;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Gantt Baseline binding slots: Baseline Start and Baseline End measures plus the strip color
 * and follow-bar flag. They never receive aesthetic frames.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttBaselineBindingTest {
   private ColumnSelection columns;
   private GanttVSChartInfo info;

   @BeforeEach
   void setUp() {
      columns = new ColumnSelection();
      columns.addAttribute(column("Task", XSchema.STRING));
      columns.addAttribute(column("Start", XSchema.DATE));
      columns.addAttribute(column("End", XSchema.DATE));
      columns.addAttribute(column("BStart", XSchema.DATE));
      columns.addAttribute(column("BEnd", XSchema.DATE));

      info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);
      info.addYField(dim("Task"));
      info.setStartField(measure("Start", XSchema.DATE));
      info.setEndField(measure("End", XSchema.DATE));
      info.setBaselineStartField(measure("BStart", XSchema.DATE));
      info.setBaselineEndField(measure("BEnd", XSchema.DATE));
      info.setBaselineColor(new Color(0x12, 0x34, 0x56));
      info.setBaselineFollowsBar(true);
   }

   @Test
   void testXmlRoundTrip() throws Exception {
      GanttVSChartInfo parsed = roundTrip(info);

      assertEquals("BStart", parsed.getBaselineStartField().getFullName());
      assertEquals("BEnd", parsed.getBaselineEndField().getFullName());
      assertEquals(new Color(0x12, 0x34, 0x56), parsed.getBaselineColor());
      assertTrue(parsed.isBaselineFollowsBar());
   }

   @Test
   void testMalformedStyleColorFallsBackToDefault() throws Exception {
      String xml = xml(info).replace(" color=\"#", " color=\"zz#");
      assertTrue(xml.contains("color=\"zz"), "premise: the color is malformed");

      GanttVSChartInfo parsed = new GanttVSChartInfo();
      parsed.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());

      assertNull(parsed.getBaselineColor(), "the default gray");
      assertTrue(parsed.isBaselineFollowsBar(), "the rest of the style still loads");
      assertEquals("BStart", parsed.getBaselineStartField().getFullName());
   }

   @Test
   void testDefaultStyleWritesNothing() {
      info.setBaselineColor(null);
      info.setBaselineFollowsBar(false);

      assertFalse(xml(info).contains("<baselineStyle"));
   }

   @Test
   void testOldXmlLoadsWithoutBaseline() throws Exception {
      info.setBaselineStartField(null);
      info.setBaselineEndField(null);
      info.setBaselineColor(null);
      info.setBaselineFollowsBar(false);
      GanttVSChartInfo parsed = roundTrip(info);

      assertNull(parsed.getBaselineStartField());
      assertNull(parsed.getBaselineEndField());
      assertNull(parsed.getBaselineColor());
      assertFalse(parsed.isBaselineFollowsBar());
      assertNotNull(parsed.getStartField());
   }

   @Test
   void testFieldsInBindingAndMergedRuntimeFields() {
      update();

      for(String name : new String[] {"BStart", "BEnd"}) {
         assertEquals(1, count(info.getFields(), name));
         assertEquals(1, count(info.getMergedRTFields(), name));
         assertEquals(1, Arrays.stream(info.getBindingRefs(true))
                         .filter(r -> name.equals(r.getFullName())).count());
         assertTrue(Arrays.stream(info.getBindingRefs(false))
                       .anyMatch(r -> name.equals(r.getFullName())));
      }

      assertNotNull(info.getRTBaselineStartField());
      assertNotNull(info.getRTBaselineEndField());
   }

   @Test
   void testNotAestheticAggregates() {
      update();

      for(String name : new String[] {"BStart", "BEnd"}) {
         assertTrue(info.getAestheticAggregateRefs(true).stream()
                       .noneMatch(r -> name.equals(r.getFullName())));
         assertTrue(info.getAestheticAggregateRefs(false).stream()
                       .noneMatch(r -> name.equals(r.getFullName())));
         assertTrue(info.getGanttFields(false).stream()
                       .noneMatch(r -> name.equals(r.getFullName())));
         assertTrue(info.getGanttFields(true).stream()
                       .noneMatch(r -> name.equals(r.getFullName())));
      }
   }

   @Test
   void testCloneAndEquals() {
      GanttVSChartInfo copy = (GanttVSChartInfo) info.clone();

      assertTrue(info.equalsContent(copy));
      assertNotSame(info.getBaselineStartField(), copy.getBaselineStartField());
      assertEquals(info.getBaselineColor(), copy.getBaselineColor());
      assertTrue(copy.isBaselineFollowsBar());

      copy.setBaselineStartField(measure("Other", XSchema.DATE));
      assertFalse(info.equalsContent(copy));

      copy = (GanttVSChartInfo) info.clone();
      copy.setBaselineEndField(null);
      assertFalse(info.equalsContent(copy));

      copy = (GanttVSChartInfo) info.clone();
      copy.setBaselineColor(Color.RED);
      assertFalse(info.equalsContent(copy));

      copy = (GanttVSChartInfo) info.clone();
      copy.setBaselineFollowsBar(false);
      assertFalse(info.equalsContent(copy));
   }

   @Test
   void testRemoveFieldsClearsBaseline() {
      info.removeFields();

      assertNull(info.getBaselineStartField());
      assertNull(info.getBaselineEndField());
      assertNull(info.getBaselineColor());
      assertFalse(info.isBaselineFollowsBar());
   }

   @Test
   void testChangeToBarKeepsBaselineAsMeasures() {
      ChartInfo result = new ChangeChartTypeProcessor(
         GraphTypes.CHART_GANTT, GraphTypes.CHART_BAR, null, info).process();

      assertFalse(result instanceof GanttChartInfo &&
                  ((GanttChartInfo) result).getBaselineStartField() != null);
      assertTrue(Arrays.stream(result.getYFields()).anyMatch(r -> "BStart".equals(r.getFullName())));
      assertTrue(Arrays.stream(result.getYFields()).anyMatch(r -> "BEnd".equals(r.getFullName())));
   }

   private void update() {
      info.update(new Viewsheet(), columns, false, null, null, null);
   }

   private static String xml(GanttVSChartInfo src) {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      src.writeXML(pw);
      pw.flush();
      return sw.toString();
   }

   private static GanttVSChartInfo roundTrip(GanttVSChartInfo src) throws Exception {
      GanttVSChartInfo parsed = new GanttVSChartInfo();
      parsed.parseXML(Tool.parseXML(new StringReader(xml(src))).getDocumentElement());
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
