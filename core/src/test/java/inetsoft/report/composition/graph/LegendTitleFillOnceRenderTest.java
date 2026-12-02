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
import inetsoft.graph.aesthetic.CompositeColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalShapeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

/**
 * GraphGenerator marks a modern chart's colour, shape and size legend specs to paint a title row's
 * own fill once, and copies the mark onto a composite colour frame's guide
 * (rows D22, E5, E6, T5).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendTitleFillOnceRenderTest {
   // D22: colour, shape and size legends of a modern chart
   @Test
   void aModernChartsLegendsPaintTheTitleFillOnce() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         GraphElement elem = element(mark, false);
         assertTrue(elem.getColorFrame().getLegendSpec().isTitleFillOnce(), mark + " colour");
         assertTrue(elem.getShapeFrame().getLegendSpec().isTitleFillOnce(), mark + " shape");
         assertTrue(elem.getSizeFrame().getLegendSpec().isTitleFillOnce(), mark + " size");
      }
   }

   // E6a: a classic chart paints as today
   @Test
   void aClassicChartsLegendsDoNot() {
      GraphElement elem = element(null, false);
      assertFalse(elem.getColorFrame().getLegendSpec().isTitleFillOnce());
      assertFalse(elem.getShapeFrame().getLegendSpec().isTitleFillOnce());
      assertFalse(elem.getSizeFrame().getLegendSpec().isTitleFillOnce());
   }

   // E5: under a highlight the painted legend is the composite's guide frame
   @Test
   void theGuideFrameOfAHighlightCompositeTakesTheFlag() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_DARK, null }) {
         VisualFrame color = element(mark, true).getColorFrame();
         assertTrue(color instanceof CompositeColorFrame, "premise: a highlight composite");
         VisualFrame guide = ((CompositeColorFrame) color).getGuideFrame();
         assertNotNull(guide, "premise: a guide frame");
         assertEquals("Region", guide.getField(), "premise: the Region legend is the guide");
         assertEquals(mark != null, guide.getLegendSpec().isTitleFillOnce(), "" + mark);
      }
   }

   // a point chart: colour and shape by Region, size by a measure
   private static GraphElement element(VizMark mark, boolean highlight) {
      Object[][] rows = {
         { "State", "Region", "Sum(Total)", "Sum(Qty)" },
         { "CA", "West", 100.0, 5.0 },
         { "NY", "East", 200.0, 9.0 },
         { "TX", "South", 300.0, 2.0 },
      };

      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartAggregateRef qty = new VSChartAggregateRef();
      qty.setDataRef(new BaseField("Qty"));
      qty.setFormulaValue("Sum");

      if(highlight) {
         highlight(total);
      }

      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(region());
      color.setRTDataRef(region());
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      VSAestheticRef shape = new VSAestheticRef();
      shape.setDataRef(region());
      shape.setRTDataRef(region());
      shape.setVisualFrameWrapper(new CategoricalShapeFrameWrapper());
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(qty);
      size.setRTDataRef(qty);
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());

      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_POINT);
      cinfo.setRTChartType(GraphTypes.CHART_POINT);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("State")));
      cinfo.addYField(total);
      cinfo.setColorField(color);
      cinfo.setShapeField(shape);
      cinfo.setSizeField(size);
      cinfo.updateChartType(false);

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);

      EGraph graph = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null).createEGraph();
      GraphElement elem = graph.getElement(0);
      assertNotNull(elem.getColorFrame(), "premise: a colour frame");
      assertEquals("Region", elem.getShapeFrame().getField(), "premise: a shape legend");
      assertNotNull(elem.getSizeFrame().getField(), "premise: a size legend");
      return elem;
   }

   private static VSChartDimensionRef region() {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Region"));
      dim.setGroupColumnValue("Region");
      return dim;
   }

   private static void highlight(VSChartAggregateRef agg) {
      TextHighlight h = new TextHighlight();
      h.setName("small");
      h.setForeground(new Color(0xFF00FF));
      AssetCondition c = new AssetCondition(XSchema.DOUBLE);
      c.setOperation(XCondition.LESS_THAN);
      c.addValue(150.0);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(
         new ColumnRef(new AttributeRef(null, GraphUtil.getName(agg))), c, 0));
      h.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("small", h);
      agg.setHighlightGroup(group);
   }
}
