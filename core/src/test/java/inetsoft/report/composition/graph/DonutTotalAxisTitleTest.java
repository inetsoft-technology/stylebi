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
import inetsoft.graph.aesthetic.DefaultTextFrame;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #85588: a donut draws its centre total from a second "Total@" measure. That measure is
 * internal and must not be named by the default y axis title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DonutTotalAxisTitleTest {
   @Test
   void axisTitleOmitsTheDonutTotal() throws Exception {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_PIE);
      info.setDonut(true);
      info.setMultiStyles(true);
      info.setSeparatedGraph(false);

      VSChartAggregateRef price = measure("PRICE");
      VSChartAggregateRef total = measure("Total@PRICE");
      VSAestheticRef text = new VSAestheticRef();
      text.setDataRef(total);
      text.setVisualFrame(new DefaultTextFrame());
      total.setTextField(text);
      info.addYField(price);
      info.addYField(total);
      GraphUtil.fixVisualFrames(info);

      DefaultTableLens data = new DefaultTableLens(new Object[][] {
         { "Sum(PRICE)", "Sum(Total@PRICE)" }, { 3, null }, { null, 3 } });

      try(MockedStatic<SecurityEngine> security = allowAllChartStyles()) {
         info.updateChartType(false);
         EGraph graph = GraphGenerator.getGenerator(
            info, new ChartDescriptor(), null, null,
            new VSDataSet(data, new VSDataRef[0]),
            new VariableTable(), XSourceInfo.NONE, null).createEGraph();

         assertEquals("Sum(PRICE)", graph.getYTitleSpec().getLabel());
      }
   }

   // the chart style permission check needs a logged-in principal; grant it
   private static MockedStatic<SecurityEngine> allowAllChartStyles() throws Exception {
      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      MockedStatic<SecurityEngine> security = mockStatic(SecurityEngine.class);
      security.when(SecurityEngine::getSecurity).thenReturn(engine);
      return security;
   }

   private static VSChartAggregateRef measure(String column) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setColumnValue(column);
      ref.setDataRef(new ColumnRef(new AttributeRef(null, column)));
      ref.setFormulaValue("Sum");
      ref.setChartType(GraphTypes.CHART_PIE);
      ref.setRTChartType(GraphTypes.CHART_PIE);
      return ref;
   }
}
