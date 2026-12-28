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
package inetsoft.web.vswizard.recommender.chart;

import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Orientation of bar charts when the user pins a field to an axis. Runs the full filter chain for
 * one category dimension, a color dimension PAID (2 values) and SUM(QUANTITY).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class BarChartFilterPinsTest {
   @Test
   void xPinKeepsHighCardinalityDimensionOnX() throws Exception {
      VSChartInfo bar = pinnedStackedBar(14, XSchema.STRING,
                                         Map.of("x", Set.of("STATE"), "color", Set.of("PAID")));

      assertOrientation(bar, "STATE", "QUANTITY");
   }

   @Test
   void yPinPutsLowCardinalityDimensionOnY() throws Exception {
      VSChartInfo bar = pinnedStackedBar(8, XSchema.STRING,
                                         Map.of("y", Set.of("STATE"), "color", Set.of("PAID")));

      assertOrientation(bar, "QUANTITY", "STATE");
   }

   @Test
   void yPinPutsDateDimensionOnY() throws Exception {
      VSChartInfo bar = pinnedStackedBar(8, XSchema.DATE,
                                         Map.of("y", Set.of("STATE"), "color", Set.of("PAID")));

      assertOrientation(bar, "QUANTITY", "STATE");
   }

   @Test
   void measureOnXPinRotatesBar() throws Exception {
      VSChartInfo bar = pinnedStackedBar(8, XSchema.STRING,
                                         Map.of("x", Set.of("QUANTITY"), "color", Set.of("PAID")));

      assertOrientation(bar, "QUANTITY", "STATE");
   }

   @Test
   void measureOnYPinKeepsBarUpright() throws Exception {
      VSChartInfo bar = pinnedStackedBar(14, XSchema.STRING,
                                         Map.of("y", Set.of("QUANTITY"), "color", Set.of("PAID")));

      assertOrientation(bar, "STATE", "QUANTITY");
   }

   @Test
   void colorOnlyPinKeepsCardinalityRule() throws Exception {
      Map<String, Set<String>> pins = Map.of("color", Set.of("PAID"));

      assertOrientation(pinnedStackedBar(14, XSchema.STRING, pins), "QUANTITY", "STATE");
      assertOrientation(pinnedStackedBar(8, XSchema.STRING, pins), "STATE", "QUANTITY");
   }

   @Test
   void unpinnedKeepsCardinalityRule() throws Exception {
      assertOrientation(stackedBar(recommend(14, XSchema.STRING, null).getInfos()),
                        "QUANTITY", "STATE");
      assertOrientation(stackedBar(recommend(8, XSchema.STRING, null).getInfos()),
                        "STATE", "QUANTITY");
   }

   private static VSChartInfo pinnedStackedBar(int cardinality, String type,
                                               Map<String, Set<String>> pins) throws Exception
   {
      return stackedBar(recommend(cardinality, type, new ChartPreference(pins)).getPrefInfos()
         .stream()
         .map(ChartCombinationUtil.ScoredInfo::getInfo)
         .toList());
   }

   private static VSChartInfo stackedBar(List<ChartInfo> infos) {
      return infos.stream()
         .map(VSChartInfo.class::cast)
         .filter(info -> info.getChartType() == GraphTypes.CHART_BAR_STACK)
         .findFirst()
         .orElseThrow(() -> new AssertionError("no stacked bar candidate"));
   }

   private static void assertOrientation(VSChartInfo info, String x, String y) {
      assertEquals(List.of(x), names(info.getXFields()), "x fields");
      assertEquals(List.of(y), names(info.getYFields()), "y fields");
   }

   private static List<String> names(ChartRef[] refs) {
      return Arrays.stream(refs)
         .map(ref -> ref instanceof VSChartDimensionRef dim
            ? dim.getGroupColumnValue() : ((VSChartAggregateRef) ref).getColumnValue())
         .toList();
   }

   private static ChartCombinationUtil.ChartInfosResult recommend(int cardinality, String type,
                                                                  ChartPreference pref)
      throws Exception
   {
      VSChartInfo temp = new VSChartInfo();
      temp.addXField(dimension("STATE", type));
      temp.addXField(dimension("PAID", XSchema.STRING));
      temp.addYField(aggregate("QUANTITY"));

      AssetEntry state = entry("STATE", type, cardinality);
      AssetEntry paid = entry("PAID", XSchema.STRING, 2);

      AssetEntry quantity = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                           "ws/T/QUANTITY", null);
      quantity.setProperty("attribute", "QUANTITY");
      quantity.setProperty("dtype", XSchema.DOUBLE);
      quantity.setProperty("refType", "0");
      quantity.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.MEASURES));

      // every chart type is permitted; the chart-type permission check needs a logged-in user
      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.checkPermission(any(), eq(ResourceType.CHART_TYPE), anyString(),
                                  eq(ResourceAction.READ))).thenReturn(true);

      try(MockedStatic<SecurityEngine> security = mockStatic(SecurityEngine.class)) {
         security.when(SecurityEngine::getSecurity).thenReturn(engine);
         return ChartCombinationUtil.getChartInfosWithScores(
            new AssetEntry[] { state, paid, quantity }, temp, new ColumnSelection(), true, pref);
      }
   }

   private static AssetEntry entry(String name, String type, int cardinality) {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                        "ws/T/" + name, null);
      entry.setProperty("attribute", name);
      entry.setProperty("dtype", type);
      entry.setProperty("refType", String.valueOf(DataRef.DIMENSION));
      entry.setProperty("cardinality", String.valueOf(cardinality));
      return entry;
   }

   private static VSChartDimensionRef dimension(String field, String type) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(field);
      dim.setDataRef(new AttributeRef(field));
      dim.setDataType(type);
      return dim;
   }

   private static VSChartAggregateRef aggregate(String column) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue(column);
      agg.setDataRef(new AttributeRef(column));
      agg.setFormulaValue("Sum");
      agg.setAggregated(true);
      return agg;
   }
}
