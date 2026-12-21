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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A viewsheet top-N is applied within each value of the dimensions grouped before the ranked
 * one, so the recommender must place a ranked dimension inside the other dimensions. Its
 * cardinality is capped to N, which used to sort it outermost and turn a per-group top-N
 * (e.g. top 3 products per category) into a global one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartTypeFilterRankedOrderTest {
   @Test
   void rankedDimensionSortsInsideGroupDimension() {
      ChartTypeFilter filter = newFilter(true);
      List<ChartRef> refs = List.of(dimension("PRODUCT"), dimension("CATEGORY"));

      assertEquals(List.of("CATEGORY", "PRODUCT"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)),
         "ranked PRODUCT (capped cardinality 3) goes inside CATEGORY (cardinality 8)");
   }

   @Test
   void unrankedDimensionsStillSortByCardinality() {
      ChartTypeFilter filter = newFilter(false);
      List<ChartRef> refs = List.of(dimension("CATEGORY"), dimension("PRODUCT"));

      assertEquals(List.of("PRODUCT", "CATEGORY"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)),
         "without a ranking the lower-cardinality dimension stays outermost");
   }

   @Test
   void rankedDimensionIsInnermostOnXAndY() {
      ChartTypeFilter filter = newFilter(true);
      List<ChartRef> refs = List.of(dimension("PRODUCT"), dimension("CATEGORY"),
                                    aggregate("SALES"));

      VSChartInfo xinfo = new VSChartInfo();
      filter.addXFields(xinfo, IntArrayList.of(0, 1), refs);
      assertEquals(List.of("CATEGORY", "PRODUCT"), names(Arrays.asList(xinfo.getXFields())));

      VSChartInfo yinfo = new VSChartInfo();
      filter.addYFields(yinfo, IntArrayList.of(0, 2, 1), refs);
      assertEquals(List.of("CATEGORY", "PRODUCT", "SALES"),
         names(Arrays.asList(yinfo.getYFields())), "dimensions before measures, ranked last");
   }

   @Test
   void dateDimensionStaysOutsideRankedDimension() {
      ChartTypeFilter filter = newFilter(true);
      VSChartDimensionRef year = dimension("ORDER_DATE");
      year.setDataType(XSchema.DATE);
      List<ChartRef> refs = List.of(dimension("PRODUCT"), year);

      assertEquals(List.of("ORDER_DATE", "PRODUCT"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)));
   }

   @Test
   void ranksOutsideGroupDetectsGlobalPlacements() {
      ChartTypeFilter filter = newFilter(true);

      VSChartInfo nested = new VSChartInfo();
      nested.addXField(dimension("CATEGORY"));
      nested.addXField(dimension("PRODUCT"));
      nested.addYField(aggregate("SALES"));
      assertFalse(filter.ranksOutsideGroup(nested), "x=[CATEGORY, PRODUCT] ranks per category");

      VSChartInfo outer = new VSChartInfo();
      outer.addXField(dimension("PRODUCT"));
      outer.addXField(dimension("CATEGORY"));
      outer.addYField(aggregate("SALES"));
      assertTrue(filter.ranksOutsideGroup(outer), "x=[PRODUCT, CATEGORY] ranks globally");

      VSChartInfo colorGroup = new VSChartInfo();
      colorGroup.addXField(dimension("PRODUCT"));
      colorGroup.addYField(aggregate("SALES"));
      colorGroup.setColorField(aesthetic(dimension("CATEGORY")));
      assertTrue(filter.ranksOutsideGroup(colorGroup),
         "ranked on x with the group on color is grouped before the color dimension");

      VSChartInfo colorRanked = new VSChartInfo();
      colorRanked.addXField(dimension("CATEGORY"));
      colorRanked.addYField(aggregate("SALES"));
      colorRanked.setColorField(aesthetic(dimension("PRODUCT")));
      assertFalse(filter.ranksOutsideGroup(colorRanked),
         "ranked on color is grouped after the x dimension, so it ranks per group");
   }

   @Test
   void ranksOutsideGroupFalseWithoutRanking() {
      ChartTypeFilter filter = newFilter(false);
      VSChartInfo info = new VSChartInfo();
      info.addXField(dimension("PRODUCT"));
      info.addXField(dimension("CATEGORY"));
      info.addYField(aggregate("SALES"));

      assertFalse(filter.ranksOutsideGroup(info));
   }

   @Test
   void globalPlacementsRankBelowPerGroupAndKeepTheirOrder() {
      Map<ChartInfo, Integer> base = new IdentityHashMap<>();
      ChartTypeFilter filter = scoredFilter(entries(true), base);

      VSChartInfo perGroupLow = chart(List.of("CATEGORY"), "PRODUCT");
      VSChartInfo globalHigh = chart(List.of("PRODUCT"), "CATEGORY");
      VSChartInfo globalLow = chart(List.of("PRODUCT", "CATEGORY"), null);
      base.put(perGroupLow, 5);
      base.put(globalHigh, 20);
      base.put(globalLow, 10);

      assertNotNull(filter.getClassyInfo(perGroupLow));
      assertNotNull(filter.getClassyInfo(globalHigh), "a global placement is kept as a fallback");
      assertNotNull(filter.getClassyInfo(globalLow));

      int perGroup = filter.getScores().get(perGroupLow.hashCode());
      int high = filter.getScores().get(globalHigh.hashCode());
      int low = filter.getScores().get(globalLow.hashCode());

      assertTrue(perGroup > high, "every per-group placement outranks every global one");
      assertTrue(high > low, "global fallbacks keep their base-score order");
      assertTrue(low >= 0, "scores stay non-negative");
   }

   @Test
   void scoresUnchangedWithoutRanking() {
      Map<ChartInfo, Integer> base = new IdentityHashMap<>();
      ChartTypeFilter filter = scoredFilter(entries(false), base);
      VSChartInfo info = chart(List.of("PRODUCT", "CATEGORY"), null);
      base.put(info, 20);

      filter.getClassyInfo(info);
      assertEquals(20, filter.getScores().get(info.hashCode()));
   }

   @Test
   void noOpRankingDoesNotChangeLayout() {
      // top 10 of 8 categories cuts nothing: CATEGORY is not treated as ranked
      AssetEntry category = entry("CATEGORY", 8);
      category.setProperty("topN", "10");
      AssetEntry product = entry("PRODUCT", 3);
      ChartTypeFilter filter = new ChartTypeFilter(new AssetEntry[] { category, product },
                                                   new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(dimension("CATEGORY"), dimension("PRODUCT"));

      assertEquals(List.of("PRODUCT", "CATEGORY"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)));
      assertFalse(ChartRecommenderUtil.isRankedEntry(category));
   }

   @Test
   void rankedDateDimensionSortsInsideGroupDimension() {
      // top 3 months in each region: the ranked month goes inside the region
      AssetEntry region = entry("REGION", 4);
      AssetEntry date = rankedDateEntry("ORDER_DATE", "3");
      ChartTypeFilter filter = new ChartTypeFilter(new AssetEntry[] { region, date },
                                                   new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(dateDimension("ORDER_DATE"), dimension("REGION"));

      assertEquals(List.of("REGION", "ORDER_DATE"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)),
         "a ranked date dimension ranks per group, so it goes inside the unranked region");
   }

   @Test
   void unrankedDateDimensionStaysOutermost() {
      AssetEntry region = entry("REGION", 4);
      AssetEntry date = entry("ORDER_DATE", 0);
      date.setProperty("dtype", XSchema.DATE);
      ChartTypeFilter filter = new ChartTypeFilter(new AssetEntry[] { region, date },
                                                   new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(dimension("REGION"), dateDimension("ORDER_DATE"));

      assertEquals(List.of("ORDER_DATE", "REGION"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)));
   }

   @Test
   void rankedDateDimensionOutsideGroupIsLiftedBelowPerGroupPlacement() {
      AssetEntry[] entries = { entry("CATEGORY", 8), rankedDateEntry("ORDER_DATE", "3") };
      Map<ChartInfo, Integer> base = new IdentityHashMap<>();
      ChartTypeFilter filter = scoredFilter(entries, base);

      VSChartInfo outer = new VSChartInfo();
      outer.addXField(dateDimension("ORDER_DATE"));
      outer.addXField(dimension("CATEGORY"));
      outer.addYField(aggregate("SALES"));
      base.put(outer, 20);

      VSChartInfo inner = new VSChartInfo();
      inner.addXField(dimension("CATEGORY"));
      inner.addXField(dateDimension("ORDER_DATE"));
      inner.addYField(aggregate("SALES"));
      base.put(inner, 20);

      assertTrue(filter.ranksOutsideGroup(outer),
         "a ranked date before an unranked dimension ranks over the whole result");
      assertFalse(filter.ranksOutsideGroup(inner));

      filter.getClassyInfo(outer);
      filter.getClassyInfo(inner);
      assertTrue(filter.getScores().get(inner.hashCode()) > filter.getScores().get(outer.hashCode()),
         "the per-group placement outranks the global one");
   }

   @Test
   void rankedDateOnXBeforeUnrankedColorIsOutsideGroup() {
      AssetEntry[] entries = { entry("CATEGORY", 8), rankedDateEntry("ORDER_DATE", "3") };
      ChartTypeFilter filter = new ChartTypeFilter(entries, new VSChartInfo(), new ArrayList<>(),
                                                   true);
      VSChartInfo info = new VSChartInfo();
      info.addXField(dateDimension("ORDER_DATE"));
      info.addYField(aggregate("SALES"));
      info.setColorField(aesthetic(dimension("CATEGORY")));

      assertTrue(filter.ranksOutsideGroup(info), "ranked date on x, unranked category on color");
   }

   @Test
   void rankedDateWithoutOtherDimensionIsNotOutsideAnyGroup() {
      AssetEntry[] entries = { rankedDateEntry("ORDER_DATE", "3") };
      ChartTypeFilter filter = new ChartTypeFilter(entries, new VSChartInfo(), new ArrayList<>(),
                                                   true);
      VSChartInfo info = new VSChartInfo();
      info.addXField(dateDimension("ORDER_DATE"));
      info.addYField(aggregate("SALES"));

      assertFalse(filter.ranksOutsideGroup(info));
   }

   @Test
   void noOpDateRankingDoesNotChangeLayout() {
      // top 20 of 12 months cuts nothing: the date is not treated as ranked
      AssetEntry region = entry("REGION", 4);
      AssetEntry date = rankedDateEntry("ORDER_DATE", "20");
      date.setProperty("cardinality", "12");
      assertFalse(ChartRecommenderUtil.isRankedEntry(date));
      ChartTypeFilter filter = new ChartTypeFilter(new AssetEntry[] { region, date },
                                                   new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(dimension("REGION"), dateDimension("ORDER_DATE"));

      assertEquals(List.of("ORDER_DATE", "REGION"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)));
   }

   @Test
   void twoRankedDateDimensionsKeepLevelOrder() {
      ChartTypeFilter filter = new ChartTypeFilter(
         new AssetEntry[] { rankedDateEntry("YEAR_DATE", "2"), rankedDateEntry("MONTH_DATE", "3") },
         new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(levelDate("MONTH_DATE", DateRangeRef.MONTH_INTERVAL),
                                    levelDate("YEAR_DATE", DateRangeRef.YEAR_INTERVAL));

      assertEquals(List.of("YEAR_DATE", "MONTH_DATE"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)),
         "the date hierarchy order is kept between two ranked dates");
   }

   @Test
   void rankedDateGoesInsideUnrankedDate() {
      // ranked ordering comes first, then the date level, so one total order covers any mix
      ChartTypeFilter filter = new ChartTypeFilter(
         new AssetEntry[] { rankedDateEntry("YEAR_DATE", "2"), entry("MONTH_DATE", 0) },
         new VSChartInfo(), new ArrayList<>(), true);
      List<ChartRef> refs = List.of(levelDate("YEAR_DATE", DateRangeRef.YEAR_INTERVAL),
                                    levelDate("MONTH_DATE", DateRangeRef.MONTH_INTERVAL));

      assertEquals(List.of("MONTH_DATE", "YEAR_DATE"),
         names(filter.getSortRefs(IntArrayList.of(0, 1), refs)));
   }

   @Test
   void mixedDimensionsSortToTheSameOrderForEveryInputOrder() {
      // ranked year (Y), unranked month (M) and unranked string (R) used to form a cycle
      // (Y < M by level, M < R as a date, R < Y as unranked), so the result depended on the
      // input order
      VSChartDimensionRef yr = levelDate("YR", DateRangeRef.YEAR_INTERVAL);
      VSChartDimensionRef mr = levelDate("MR", DateRangeRef.MONTH_INTERVAL);
      VSChartDimensionRef mu = levelDate("MU", DateRangeRef.MONTH_INTERVAL);
      VSChartDimensionRef du = levelDate("DU", DateRangeRef.DAY_INTERVAL);
      VSChartDimensionRef r = dimension("R");
      VSChartDimensionRef t = dimension("T");
      VSChartDimensionRef str = dimension("S");
      // the recommender keys both maps by the full name, which carries the date level
      Map<String, Integer> cardinalities =
         Map.of(r.getFullName(), 5, t.getFullName(), 9, str.getFullName(), 3);
      Set<String> rankedNames = Set.of(yr.getFullName(), mr.getFullName(), str.getFullName());
      ChartRefComparator comparator = new ChartRefComparator(cardinalities, rankedNames);
      List<ChartRef> refs = List.of(yr, mr, mu, du, r, t, str, aggregate("SALES"));
      List<String> expected =
         List.of("MU", "DU", "R", "T", "YR", "MR", "S", "SALES");
      int[] count = { 0 };

      permute(new ArrayList<>(refs), 0, permutation -> {
         List<ChartRef> sorted = new ArrayList<>(permutation);
         sorted.sort(comparator);
         count[0]++;
         assertEquals(expected, names(sorted), "input order " + names(permutation));
      });

      assertEquals(40320, count[0]);

      List<ChartRef> cycle = new ArrayList<>(List.of(yr, mu, r));
      permute(cycle, 0, permutation -> {
         List<ChartRef> sorted = new ArrayList<>(permutation);
         sorted.sort(comparator);
         assertEquals(List.of("MU", "R", "YR"), names(sorted), "input order " + names(permutation));
      });
   }

   private static void permute(List<ChartRef> refs, int index, Consumer<List<ChartRef>> action) {
      if(index == refs.size()) {
         action.accept(refs);
         return;
      }

      for(int i = index; i < refs.size(); i++) {
         Collections.swap(refs, index, i);
         permute(refs, index + 1, action);
         Collections.swap(refs, index, i);
      }
   }

   private static VSChartDimensionRef levelDate(String field, int level) {
      VSChartDimensionRef dim = dateDimension(field);
      dim.setDateLevelValue(String.valueOf(level));
      return dim;
   }

   private static ChartTypeFilter scoredFilter(AssetEntry[] entries, Map<ChartInfo, Integer> base) {
      return new ChartTypeFilter(entries, new VSChartInfo(), new ArrayList<>(), true) {
         @Override
         protected int getScore(ChartInfo chart) {
            return base.get(chart);
         }
      };
   }

   private static VSChartInfo chart(List<String> xdims, String color) {
      VSChartInfo info = new VSChartInfo();
      xdims.forEach(x -> info.addXField(dimension(x)));
      info.addYField(aggregate("SALES"));

      if(color != null) {
         info.setColorField(aesthetic(dimension(color)));
      }

      return info;
   }

   private static AssetEntry rankedDateEntry(String name, String topN) {
      AssetEntry date = entry(name, 0);
      date.setProperty("dtype", XSchema.DATE);
      date.setProperty("topN", topN);
      return date;
   }

   private static VSChartDimensionRef dateDimension(String field) {
      VSChartDimensionRef dim = dimension(field);
      dim.setDataType(XSchema.DATE);
      return dim;
   }

   private static ChartTypeFilter newFilter(boolean ranked) {
      return new ChartTypeFilter(entries(ranked), new VSChartInfo(), new ArrayList<>(), true);
   }

   private static AssetEntry[] entries(boolean ranked) {
      AssetEntry category = entry("CATEGORY", 8);
      AssetEntry product = entry("PRODUCT", 3);
      AssetEntry date = entry("ORDER_DATE", 0);
      date.setProperty("dtype", XSchema.DATE);

      if(ranked) {
         // as stamped by the external service's auto-binding for a top-3 ranking of 50 products; the
         // recorded cardinality is already capped to N by WizardRecommenderUtil
         product.setProperty("topN", "3");
         product.setProperty(ChartRecommenderUtil.UNCAPPED_CARDINALITY, "50");
      }

      return new AssetEntry[] { category, product, date };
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
      // the runtime ref a wizard binding carries; names and equality derive from it
      dim.setDataRef(new AttributeRef(field));
      dim.setDataType(XSchema.STRING);
      return dim;
   }

   private static VSChartAggregateRef aggregate(String column) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue(column);
      agg.setFormulaValue("Sum");
      agg.setAggregated(true);
      return agg;
   }

   private static VSAestheticRef aesthetic(ChartRef ref) {
      VSAestheticRef aref = new VSAestheticRef();
      aref.setDataRef(ref);
      return aref;
   }

   private static List<String> names(List<ChartRef> refs) {
      return refs.stream()
         .map(r -> r instanceof VSChartAggregateRef ? ((VSChartAggregateRef) r).getColumnValue()
            : ((VSChartDimensionRef) r).getGroupColumnValue())
         .collect(Collectors.toList());
   }
}
