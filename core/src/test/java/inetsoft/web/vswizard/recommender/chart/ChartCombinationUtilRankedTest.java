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
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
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
 * Runs the full chart-type filter chain with real scoring through
 * {@link ChartCombinationUtil#getChartInfosWithScores}, the call
 * VSChartDefaultRecommendationFactory.recommend (and so the external-service auto-binding) makes, for
 * CATEGORY (8 values) + PRODUCT ranked top 3 of 50 + SUM(SALES).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartCombinationUtilRankedTest {
   @Test
   void topRecommendationRanksProductPerCategory() throws Exception {
      List<ChartInfo> infos = recommend(true);

      assertFalse(infos.isEmpty());
      List<String> order = groupingOrder((VSChartInfo) infos.get(0));
      assertTrue(order.indexOf("CATEGORY") < order.indexOf("PRODUCT"),
         "top recommendation groups CATEGORY outside the ranked PRODUCT: " + order);
   }

   @Test
   void topRecommendationWithoutRankingUnchanged() throws Exception {
      List<ChartInfo> infos = recommend(false);

      assertFalse(infos.isEmpty());
      List<String> order = groupingOrder((VSChartInfo) infos.get(0));
      assertTrue(order.indexOf("PRODUCT") < order.indexOf("CATEGORY"),
         "without a ranking the lower-cardinality PRODUCT stays outermost: " + order);
   }

   private static List<ChartInfo> recommend(boolean ranked) throws Exception {
      VSChartInfo temp = new VSChartInfo();
      temp.addXField(dimension("PRODUCT"));
      temp.addXField(dimension("CATEGORY"));
      temp.addYField(aggregate("SALES"));

      AssetEntry category = entry("CATEGORY", 8);
      AssetEntry product = entry("PRODUCT", 3);

      if(ranked) {
         product.setProperty("topN", "3");
         product.setProperty(ChartRecommenderUtil.UNCAPPED_CARDINALITY, "50");
      }

      AssetEntry sales = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                        "ws/T/SALES", null);
      sales.setProperty("attribute", "SALES");
      sales.setProperty("dtype", XSchema.DOUBLE);
      sales.setProperty("refType", "0");
      sales.setProperty(AssetEntry.CUBE_COL_TYPE, String.valueOf(AssetEntry.MEASURES));

      // every chart type is permitted; the chart-type permission check needs a logged-in user
      SecurityEngine engine = mock(SecurityEngine.class);
      when(engine.checkPermission(any(), eq(ResourceType.CHART_TYPE), anyString(),
                                  eq(ResourceAction.READ))).thenReturn(true);

      try(MockedStatic<SecurityEngine> security = mockStatic(SecurityEngine.class)) {
         security.when(SecurityEngine::getSecurity).thenReturn(engine);
         return ChartCombinationUtil.getChartInfosWithScores(
            new AssetEntry[] { product, category, sales }, temp, new ColumnSelection(), true, null)
            .getInfos();
      }
   }

   /**
    * Dimension order as the chart query groups them (AbstractChartInfo.getRTFields): x/y (y
    * first when y holds the measure), then group/path fields, then aesthetic fields.
    */
   private static List<String> groupingOrder(VSChartInfo info) {
      List<ChartRef> refs = new ArrayList<>();

      if(info.containYMeasure()) {
         refs.addAll(Arrays.asList(info.getYFields()));
         refs.addAll(Arrays.asList(info.getXFields()));
      }
      else {
         refs.addAll(Arrays.asList(info.getXFields()));
         refs.addAll(Arrays.asList(info.getYFields()));
      }

      refs.addAll(Arrays.asList(info.getGroupFields()));

      for(AestheticRef aref : AbstractChartInfo.getAestheticRefs(info)) {
         if(aref.getDataRef() instanceof ChartRef) {
            refs.add((ChartRef) aref.getDataRef());
         }
      }

      List<String> names = new ArrayList<>();

      for(ChartRef ref : refs) {
         if(ref instanceof VSChartDimensionRef) {
            names.add(((VSChartDimensionRef) ref).getGroupColumnValue());
         }
      }

      return names;
   }

   private static AssetEntry entry(String name, int cardinality) {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.COLUMN,
                                        "ws/T/" + name, null);
      entry.setProperty("attribute", name);
      entry.setProperty("dtype", XSchema.STRING);
      entry.setProperty("refType", String.valueOf(DataRef.DIMENSION));
      entry.setProperty("cardinality", String.valueOf(cardinality));
      return entry;
   }

   private static VSChartDimensionRef dimension(String field) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(field);
      dim.setDataRef(new AttributeRef(field));
      dim.setDataType(XSchema.STRING);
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
