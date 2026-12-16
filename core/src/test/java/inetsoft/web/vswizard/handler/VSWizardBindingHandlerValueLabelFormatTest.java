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
package inetsoft.web.vswizard.handler;

import inetsoft.graph.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.visual.GraphVO;
import inetsoft.graph.visual.VOText;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.lang.reflect.Constructor;
import java.util.List;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #84300: a field format applied with {@link VSWizardBindingHandler#applyFieldFormats} reached the
 * value axis but not the value labels (Show Values) of the same measure. Builds the real VGraph and
 * reads the text of the labels it draws.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSWizardBindingHandlerValueLabelFormatTest {
   private static final List<String> RAW_REVENUE = List.of("1200", "3500", "5375");
   private static final List<String> DOLLAR_REVENUE = List.of("$1,200.00", "$3,500.00", "$5,375.00");
   private static final List<String> RAW_COST = List.of("2000", "4100", "900");

   @BeforeEach
   void setUp() throws Exception {
      Viewsheet viewsheet = new Viewsheet();
      chart = new ChartVSAssembly(viewsheet, "Chart1");
      viewsheet.addAssembly(chart);
      info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      chart.setVSChartInfo(info);
      chart.getChartDescriptor().getPlotDescriptor().setValuesVisible(true);

      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));

      Constructor<?> ctor = VSWizardBindingHandler.class.getConstructors()[0];
      Object[] args = new Object[ctor.getParameterCount()];

      for(int i = 0; i < args.length; i++) {
         args[i] = mock(ctor.getParameterTypes()[i]);
      }

      handler = (VSWizardBindingHandler) ctor.newInstance(args);
   }

   @Test
   void valueLabelsOfAVerticalBarTakeTheFieldFormatAndAClearRestoresThem() throws Exception {
      info.addXField(dimension("Region"));
      info.addYField(aggregate("Revenue", "Sum"));
      assertEquals(RAW_REVENUE, valueLabels("Sum(Revenue)"));

      apply("Sum(Revenue)", dollars());
      assertEquals(DOLLAR_REVENUE, valueLabels("Sum(Revenue)"));

      apply("Sum(Revenue)", null);
      assertEquals(RAW_REVENUE, valueLabels("Sum(Revenue)"));
   }

   @Test
   void valueLabelsOfAHorizontalBarTakeTheFieldFormat() throws Exception {
      info.addXField(aggregate("Revenue", "Sum"));
      info.addYField(dimension("Region"));

      apply("Sum(Revenue)", dollars());

      assertEquals(DOLLAR_REVENUE, valueLabels("Sum(Revenue)"));
   }

   /** Formulas such as Count key the format by full name instead of the bare column. */
   @Test
   void valueLabelsOfACountTakeTheFieldFormat() throws Exception {
      info.addXField(dimension("Region"));
      info.addYField(aggregate("Revenue", "Count"));

      apply("Count(Revenue)", dollars());

      assertEquals(DOLLAR_REVENUE, valueLabels("Count(Revenue)"));
   }

   @Test
   void valueLabelsOfAnUnnamedMeasureAreUntouched() throws Exception {
      info.addXField(dimension("Region"));
      info.addYField(aggregate("Revenue", "Sum"));
      info.addYField(aggregate("Cost", "Sum"));

      apply("Sum(Revenue)", dollars());

      assertEquals(DOLLAR_REVENUE, valueLabels("Sum(Revenue)"));
      assertEquals(RAW_COST, valueLabels("Sum(Cost)"));
   }

   private void apply(String field, VSFormat format) {
      assertEquals(Set.of(),
                   handler.applyFieldFormats(rvs, chart, Collections.singletonMap(field, format)));
   }

   /** The text of every label drawn for the measure in the laid-out graph, sorted. */
   private List<String> valueLabels(String measure) throws Exception {
      String other = "Sum(Cost)";
      DataSet data = new DefaultDataSet(new Object[][] {
         { "Region", measure.equals(other) ? "Sum(Revenue)" : measure, other },
         { "East", 1200.0, 900.0 }, { "West", 5375.0, 4100.0 }, { "North", 3500.0, 2000.0 }
      });
      info.setRTXFields(info.getXFields());
      info.setRTYFields(info.getYFields());
      GraphGenerator generator = GraphGenerator.getGenerator(
         (ChartVSAssemblyInfo) chart.getVSAssemblyInfo(), null, data, new VariableTable(), null, 0,
         new Dimension(700, 420));
      EGraph egraph = generator.createEGraph();
      VGraph vgraph = Plotter.getPlotter(egraph)
         .plotAndLayout(generator.getData(), 0, 0, 700, 420);
      List<String> labels = new ArrayList<>();
      collect(vgraph, measure, labels);
      Collections.sort(labels);
      return labels;
   }

   private static void collect(VGraph graph, String measure, List<String> labels) {
      for(int i = 0; i < graph.getVisualCount(); i++) {
         Visualizable visual = graph.getVisual(i);

         if(visual instanceof VOText text && measure.equals(text.getMeasureName())) {
            labels.add(text.getText());
         }
         else if(visual instanceof GraphVO nested) {
            collect(nested.getVGraph(), measure, labels);
         }
      }
   }

   private static VSFormat dollars() {
      VSFormat format = new VSFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0.00");
      return format;
   }

   private static VSChartAggregateRef aggregate(String column, String formula) {
      VSChartAggregateRef aggregate = new VSChartAggregateRef();
      aggregate.setDataRef(column(column, XSchema.DOUBLE));
      aggregate.setColumnValue(column);
      aggregate.setFormulaValue(formula);
      return aggregate;
   }

   private static VSChartDimensionRef dimension(String column) {
      VSChartDimensionRef dimension = new VSChartDimensionRef();
      dimension.setDataRef(column(column, XSchema.STRING));
      dimension.setGroupColumnValue(column);
      return dimension;
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private ChartVSAssembly chart;
   private VSChartInfo info;
   private RuntimeViewsheet rvs;
   private VSWizardBindingHandler handler;
}
