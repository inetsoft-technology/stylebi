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
package inetsoft.web.wiz.service;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.web.wiz.model.DimensionFieldInfo;
import inetsoft.web.wiz.model.MeasureFieldInfo;
import inetsoft.web.wiz.model.SimpleFieldInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83881: change_chart_type on a single-value (histogram) chart failed with
 * "Unknown field(s) in fieldConfigs: [Range@m]". The rendered chart carries the recommender's
 * generated Range@ dimension, which is a calc field and not a worksheet column, and the changeType
 * rebuild passed the derived list to selectBindColumns as authoritative.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizAutoBindingServiceRebuildFieldConfigsTest {
   private static ColumnRef col(String name) {
      return new ColumnRef(new AttributeRef(null, name));
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef d = new VSChartDimensionRef();
      d.setGroupColumnValue(name);
      d.setDataRef(col(name));
      return d;
   }

   private static VSChartAggregateRef measure(String name, String formula) {
      VSChartAggregateRef m = new VSChartAggregateRef();
      m.setColumnValue(name);
      m.setFormulaValue(formula);
      m.setDataRef(col(name));
      return m;
   }

   private static ChartVSAssembly chart(List<VSChartDimensionRef> xs,
                                        List<VSChartAggregateRef> ys)
   {
      VSChartInfo info = new VSChartInfo();
      xs.forEach(info::addXField);
      ys.forEach(info::addYField);
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      when(chart.getVSChartInfo()).thenReturn(info);
      when(chart.getName()).thenReturn("Chart1");
      return chart;
   }

   private static WizAutoBindingService service() {
      WizVsService wizVsService = new WizVsService(null, null, null, null, null, null);
      return new WizAutoBindingService(null, null, null, null, null, wizVsService, null, null);
   }

   private static Map<String, SimpleFieldInfo> byField(List<SimpleFieldInfo> configs) {
      Map<String, SimpleFieldInfo> map = new HashMap<>();
      configs.forEach(fc -> map.put(fc.getField(), fc));
      return map;
   }

   @Test
   void histogramRangeDimensionIsNotPartOfTheRebuildList() {
      ChartVSAssembly histogram = chart(List.of(dim("Range@ordering_customers")),
         List.of(measure("ordering_customers", "DistinctCount")));

      // The rendered chart really does bind the generated dimension...
      assertTrue(service().deriveFieldConfigs(histogram).stream()
         .anyMatch(fc -> "Range@ordering_customers".equals(fc.getField())));

      List<SimpleFieldInfo> configs = service().deriveRebuildFieldConfigs(histogram);

      assertEquals(1, configs.size(), configs.toString());
      assertInstanceOf(MeasureFieldInfo.class, configs.get(0));
      assertEquals("ordering_customers", configs.get(0).getField());
   }

   @Test
   void rebuildListIsAcceptedAgainstTheWorksheetColumns() {
      ChartVSAssembly histogram = chart(List.of(dim("Range@ordering_customers")),
         List.of(measure("ordering_customers", "DistinctCount")));
      List<ColumnRef> worksheet = List.of(col("ordering_customers"));

      List<SimpleFieldInfo> configs = service().deriveRebuildFieldConfigs(histogram);
      List<ColumnRef> bound = assertDoesNotThrow(
         () -> WizAutoBindingService.selectBindColumns(worksheet, byField(configs)));

      assertEquals(1, bound.size());
      assertEquals("ordering_customers", bound.get(0).getDisplayName());
   }

   @Test
   void realMeasureKeepsItsOwnAggregateFormula() {
      ChartVSAssembly histogram = chart(List.of(dim("Range@ordering_customers")),
         List.of(measure("ordering_customers", "DistinctCount")));

      MeasureFieldInfo measure = (MeasureFieldInfo) service().deriveRebuildFieldConfigs(histogram).get(0);

      assertEquals("DistinctCount", measure.getAggregateFormula());
   }

   @Test
   void donutTotalMeasureIsDroppedWhenTheRealMeasureIsBound() {
      ChartVSAssembly donut = chart(List.of(dim("region")),
         List.of(measure("sales", "Sum"), measure("Total@sales", "Sum")));

      List<SimpleFieldInfo> configs = service().deriveRebuildFieldConfigs(donut);

      assertEquals(2, configs.size(), configs.toString());
      assertInstanceOf(DimensionFieldInfo.class, byField(configs).get("region"));
      assertInstanceOf(MeasureFieldInfo.class, byField(configs).get("sales"));
      assertNull(byField(configs).get("Total@sales"));
   }

   @Test
   void loneTotalMeasureFoldsIntoItsBaseColumn() {
      ChartVSAssembly chart = chart(List.of(), List.of(measure("Total@sales", "Sum")));

      List<SimpleFieldInfo> configs = service().deriveRebuildFieldConfigs(chart);

      assertEquals(1, configs.size(), configs.toString());
      assertEquals("sales", configs.get(0).getField());
   }

   @Test
   void ordinaryChartIsUnchanged() {
      ChartVSAssembly bar = chart(List.of(dim("region")), List.of(measure("sales", "Sum")));

      assertEquals(service().deriveFieldConfigs(bar).stream().map(SimpleFieldInfo::getField).toList(),
         service().deriveRebuildFieldConfigs(bar).stream().map(SimpleFieldInfo::getField).toList());
   }
}
