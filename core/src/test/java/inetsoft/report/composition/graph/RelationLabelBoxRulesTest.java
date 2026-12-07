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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.TextSpec;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.RelationElement;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The box GraphGenerator sets up behind relation labels drawn outside their nodes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RelationLabelBoxRulesTest {
   private static final Map<VizMark, Color> CARDS = Map.of(
      VizMark.MODERN_LIGHT, new Color(0xECEBE9), VizMark.MODERN_DARK, new Color(0x313034));
   private static final Color PLOT = new Color(0xF3EFE6);
   private static final int[] OUTSIDE_LABEL_TYPES = {
      GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR };
   private static final int[] RELATION_TYPES = {
      GraphTypes.CHART_TREE, GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR };

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedNetworkOrCircularNetworkFallsBackToTheCard() {
      for(int type : OUTSIDE_LABEL_TYPES) {
         for(Map.Entry<VizMark, Color> card : CARDS.entrySet()) {
            RelationElement elem = relation(type, card.getKey(), null);
            String msg = "chart type " + type + ", " + card.getKey();

            assertFalse(elem.isLabelInside(), "premise: labels outside, " + msg);
            assertEquals(card.getValue(), elem.getLabelBoxFallback(), msg);
         }
      }
   }

   @Test
   void aMarkedTreeHasTheFallbackForALabelAScriptMovesOutside() {
      for(Map.Entry<VizMark, Color> card : CARDS.entrySet()) {
         RelationElement elem = relation(GraphTypes.CHART_TREE, card.getKey(), null);

         assertTrue(elem.isLabelInside(), "premise: tree labels inside");
         assertEquals(card.getValue(), elem.getLabelBoxFallback(), card.getKey().toString());
      }
   }

   @Test
   void aMarkedChartWritesNoLabelBackground() {
      for(int type : OUTSIDE_LABEL_TYPES) {
         for(VizMark mark : CARDS.keySet()) {
            for(Color plot : new Color[] { null, PLOT }) {
               RelationElement elem = relation(type, mark, plot);
               String msg = "chart type " + type + ", " + mark + ", plot " + plot;

               assertNull(sourceSpec(elem).getBackground(), "source, " + msg);
               assertNull(targetSpec(elem).getBackground(), "target, " + msg);
            }
         }
      }
   }

   @Test
   void aClassicChartWritesThePlotBackgroundAt80() {
      Color expected = new Color(0xF3, 0xEF, 0xE6, 204);

      for(int type : OUTSIDE_LABEL_TYPES) {
         RelationElement elem = relation(type, null, PLOT);
         String msg = "chart type " + type;

         assertEquals(expected, sourceSpec(elem).getBackground(), "source, " + msg);
         assertEquals(expected, targetSpec(elem).getBackground(), "target, " + msg);
      }
   }

   @Test
   void aClassicChartWithoutAPlotColourWritesNothing() {
      for(int type : OUTSIDE_LABEL_TYPES) {
         RelationElement elem = relation(type, null, null);
         String msg = "chart type " + type;

         assertNull(sourceSpec(elem).getBackground(), "source, " + msg);
         assertNull(targetSpec(elem).getBackground(), "target, " + msg);
      }
   }

   @Test
   void anUnmarkedChartHasNoFallback() {
      for(int type : RELATION_TYPES) {
         assertNull(relation(type, null, null).getLabelBoxFallback(), "chart type " + type);
         assertNull(relation(type, null, PLOT).getLabelBoxFallback(), "chart type " + type);
      }
   }

   private static TextSpec sourceSpec(RelationElement elem) {
      TextSpec spec = elem.getTextSpec(elem.getSourceDim());
      assertNotNull(spec, "premise: a source label spec");
      return spec;
   }

   private static TextSpec targetSpec(RelationElement elem) {
      TextSpec spec = elem.getTextSpec(elem.getTargetDim());
      assertNotNull(spec, "premise: a target label spec");
      return spec;
   }

   private static RelationElement relation(int chartType, VizMark mark, Color plot) {
      ChartDescriptor desc = new ChartDescriptor();

      if(plot != null) {
         desc.getPlotDescriptor().setBackground(plot);
      }

      VSChartAggregateRef qty = new VSChartAggregateRef();
      qty.setDataRef(new BaseField("Qty"));
      qty.setFormulaValue("Sum");
      Object[][] rows = {
         { "Parent", "Child", GraphUtil.getName(qty) },
         { "A", "B", 3.0 }, { "A", "C", 7.0 }, { "B", "D", 11.0 } };
      EGraph graph = generator(relationChart(chartType, qty), rows, mark, desc).createEGraph();
      RelationElement relation = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof RelationElement elem) {
            relation = elem;
         }
      }

      assertNotNull(relation, "premise: a relation element");
      return relation;
   }

   private static GraphGenerator generator(VSChartInfo info, Object[][] rows, VizMark mark,
                                           ChartDescriptor desc)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(info);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);

      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, null);
   }

   // Parent to Child, edges sized by Qty
   private static VSChartInfo relationChart(int chartType, VSChartAggregateRef qty) {
      VSChartDimensionRef source = dim("Parent");
      VSChartDimensionRef target = dim("Child");
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(qty);
      size.setRTDataRef(qty);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
      RelationVSChartInfo cinfo = new RelationVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.setSourceField(source);
      cinfo.setTargetField(target);
      cinfo.setRTSourceField(source);
      cinfo.setRTTargetField(target);
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);
      return cinfo;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }
}
