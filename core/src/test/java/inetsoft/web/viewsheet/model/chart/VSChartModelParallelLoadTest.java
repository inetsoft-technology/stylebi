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
package inetsoft.web.viewsheet.model.chart;

import inetsoft.test.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85335: only the charts whose graphs can be built in any order are loaded in parallel.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelParallelLoadTest {
   @BeforeEach
   void createViewsheet() {
      vs = new Viewsheet();
   }

   @Test
   void chartsColoredByDifferentColumnsAreParallel() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setColorField(dimension("Region"));
      chart2.getVSChartInfo().setColorField(dimension("Product"));
      ChartVSAssembly plain = chart("Chart3");

      assertTrue(isParallelLoad(chart1));
      assertTrue(isParallelLoad(chart2));
      assertTrue(isParallelLoad(plain));
   }

   @Test
   void chartsSharingAColorColumnAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setColorField(dimension("Region"));
      chart2.getVSChartInfo().setColorField(dimension("Region"));
      ChartVSAssembly other = chart("Chart3");

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
      assertTrue(isParallelLoad(other));
   }

   @Test
   void chartsSharingAShapeColumnAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setShapeField(dimension("Region"));
      chart2.getVSChartInfo().setShapeField(dimension("Region"));

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
   }

   // a logical model shares the frame by the attribute, whatever the formula is
   @Test
   void chartsColoredByDiscreteAggregatesOfOneColumnAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setColorField(discrete("Sum"));
      chart2.getVSChartInfo().setColorField(discrete("Average"));

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
   }

   @Test
   void aChartWithAScriptIsOrdered() {
      ChartVSAssembly chart = chart("Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setScriptEnabled(true);
      info.setScript("title = 'x'");

      assertFalse(isParallelLoad(chart));
   }

   // size and text fields have no shared frame
   @Test
   void chartsSharingASizeOrTextColumnAreParallel() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setSizeField(dimension("Region"));
      chart1.getVSChartInfo().setTextField(dimension("Product"));
      chart2.getVSChartInfo().setSizeField(dimension("Region"));
      chart2.getVSChartInfo().setTextField(dimension("Product"));
      ChartVSAssembly colored = chart("Chart3");
      colored.getVSChartInfo().setColorField(dimension("Region"));

      assertTrue(isParallelLoad(chart1));
      assertTrue(isParallelLoad(chart2));
      assertTrue(isParallelLoad(colored));
   }

   @Test
   void chartsSharingTheColorColumnOfOneAggregateAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      VSChartInfo info = chart1.getVSChartInfo();
      VSChartAggregateRef aggregate = new VSChartAggregateRef();
      aggregate.setColumnValue("Sales");
      aggregate.setFormulaValue("Sum");
      aggregate.setDataRef(new AttributeRef("Sales"));
      aggregate.setColorField(dimension("Region"));
      info.setMultiStyles(true);
      info.addYField(aggregate);
      chart2.getVSChartInfo().setColorField(dimension("Region"));

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
   }

   @Test
   void chartsSharingARelationNodeColorColumnAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      RelationVSChartInfo relation = new RelationVSChartInfo();
      relation.setNodeColorField(dimension("Region"));
      chart1.setVSChartInfo(relation);
      chart2.getVSChartInfo().setColorField(dimension("Region"));

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
   }

   // the column of a logical model is named with its entity
   @Test
   void chartsColoredByOneLogicalModelAttributeAreOrdered() {
      ChartVSAssembly chart1 = chart("Chart1");
      ChartVSAssembly chart2 = chart("Chart2");
      chart1.getVSChartInfo().setColorField(dimension("Customer:Region"));
      chart2.getVSChartInfo().setColorField(dimension("Region"));

      assertFalse(isParallelLoad(chart1));
      assertFalse(isParallelLoad(chart2));
   }

   @Test
   void aChartWithADynamicColorIsOrdered() {
      ChartVSAssembly variable = chart("Chart1");
      ChartVSAssembly expression = chart("Chart2");
      variable.getVSChartInfo().setColorField(dimension("$(field)"));
      expression.getVSChartInfo().setShapeField(dimension("='Region'"));

      ChartVSAssembly aggregate = chart("Chart3");
      AestheticRef measure = discrete("Sum");
      ((VSChartAggregateRef) measure.getDataRef()).setColumnValue("$(measure)");
      aggregate.getVSChartInfo().setColorField(measure);
      ChartVSAssembly node = chart("Chart4");
      RelationVSChartInfo relation = new RelationVSChartInfo();
      relation.setNodeColorField(dimension("$(node)"));
      node.setVSChartInfo(relation);

      assertFalse(isParallelLoad(variable));
      assertFalse(isParallelLoad(expression));
      assertFalse(isParallelLoad(aggregate));
      assertFalse(isParallelLoad(node));
   }

   @Test
   void aChartWithDateComparisonIsOrdered() {
      ChartVSAssembly chart = chart("Chart1");
      chart.getVSChartInfo().setRuntimeDateComparisonRefs(
         new ChartRef[] { new VSChartDimensionRef(new AttributeRef("Date")) });

      assertFalse(isParallelLoad(chart));
   }

   // an embedded viewsheet has its own shared frames
   @Test
   void chartsOfDifferentViewsheetsDoNotShare() {
      ChartVSAssembly chart1 = chart("Chart1");
      chart1.getVSChartInfo().setColorField(dimension("Region"));
      Viewsheet other = new Viewsheet();
      ChartVSAssembly chart2 = new ChartVSAssembly(other, "Chart1");
      other.addAssembly(chart2);
      chart2.getVSChartInfo().setColorField(dimension("Region"));

      assertTrue(isParallelLoad(chart1));
      assertTrue(isParallelLoad(chart2));
   }

   private ChartVSAssembly chart(String name) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      vs.addAssembly(chart);
      return chart;
   }

   private static AestheticRef dimension(String column) {
      VSChartDimensionRef dimension = new VSChartDimensionRef(new AttributeRef(column));
      dimension.setGroupColumnValue(column);
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(dimension);
      return ref;
   }

   private static AestheticRef discrete(String formula) {
      VSChartAggregateRef aggregate = new VSChartAggregateRef();
      aggregate.setColumnValue("Sales");
      aggregate.setFormulaValue(formula);
      aggregate.setDiscrete(true);
      aggregate.setDataRef(new AttributeRef("Sales"));
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(aggregate);
      return ref;
   }

   private static boolean isParallelLoad(ChartVSAssembly chart) {
      return VSChartModel.VSChartModelFactory.isParallelLoad(chart);
   }

   private Viewsheet vs;
}
