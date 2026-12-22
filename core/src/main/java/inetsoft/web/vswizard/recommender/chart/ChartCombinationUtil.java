/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.report.composition.graph.GraphTypeUtil;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.recommender.object.VSChartScoreComparator;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/**
 * Utility methods for chart combination.
 *
 * 1. get all numbers combination of x/y/inside.
 * 2. get all the combination of ref index.
 * 3. combination the two will get all the combination.

 * @version 13.2
 * @author InetSoft Technology Corp
 */
public class ChartCombinationUtil {
   /**
    * Method to filter chart combination.
    */
   public static List<ChartInfo> getChartInfos(AssetEntry[] entries, VSChartInfo temp,
                                               ColumnSelection geoCols, boolean autoOrder)
   {
      return getChartInfos(entries, temp, geoCols, autoOrder, VizContext.LEGACY);
   }

   /**
    * Method to filter chart combination.
    *
    * @param ctx the context the recommendations are seeded against, from the temp chart's mark.
    */
   public static List<ChartInfo> getChartInfos(AssetEntry[] entries, VSChartInfo temp,
                                               ColumnSelection geoCols, boolean autoOrder,
                                               VizContext ctx)
   {
      ChartRef[] groups = temp.getXFields();
      ChartRef[] aggs = temp.getYFields();
      int n = groups.length + aggs.length;

      if(n > 10) {
         LOG.error("Number of columns exceeds chart limit: " + n + " x: " +
                      Arrays.toString(groups) + " y: " + Arrays.toString(aggs));
         return new ArrayList<>();
      }

      List<List<ChartRef>> hgroup = getHierarchy(entries, temp);
      List<ChartTypeFilter> filters = createFilters(entries, temp, hgroup, geoCols, autoOrder, ctx);
      // let a not-logged-in principal surface as a distinct session-invalid message rather
      // than a misleading "no permission" result -- WizardEventAspect translates the resulting
      // MessageException into a client-visible command (76953).
      GraphTypeUtil.setStrictLoginCheck(true);

      try {
         return getChartInfos(n, filters);
      }
      finally {
         GraphTypeUtil.setStrictLoginCheck(false);
      }
   }

   /**
    * Preference-aware variant: each filter selects its best candidate using slot-field bonuses
    * from {@code pref} before the global score sort.
    * Returns a {@link ChartInfosResult} that carries both the sorted infos list and the score
    * map, so the caller can make score-based primary selection without relying solely on list order.
    */
   public static ChartInfosResult getChartInfosWithScores(AssetEntry[] entries, VSChartInfo temp,
                                                          ColumnSelection geoCols, boolean autoOrder,
                                                          ChartPreference pref)
   {
      return getChartInfosWithScores(entries, temp, geoCols, autoOrder, pref, VizContext.LEGACY);
   }

   /**
    * Preference-aware variant, seeded against the given context.
    *
    * @param ctx the context the recommendations are seeded against, from the temp chart's mark.
    */
   public static ChartInfosResult getChartInfosWithScores(AssetEntry[] entries, VSChartInfo temp,
                                                          ColumnSelection geoCols, boolean autoOrder,
                                                          ChartPreference pref, VizContext ctx)
   {
      ChartRef[] groups = temp.getXFields();
      ChartRef[] aggs = temp.getYFields();
      int n = groups.length + aggs.length;

      if(n > 10) {
         LOG.error("Number of columns exceeds chart limit: " + n + " x: " +
                      Arrays.toString(groups) + " y: " + Arrays.toString(aggs));
         return new ChartInfosResult(Collections.emptyList(), null);
      }

      List<List<ChartRef>> hgroup = getHierarchy(entries, temp);
      List<ChartTypeFilter> filters = createFilters(entries, temp, hgroup, geoCols, autoOrder, ctx);
      return getChartInfosWithScores(n, filters, pref);
   }

   /**
    * Carries a ChartInfo together with its preference-adjusted score.
    */
   public static class ScoredInfo {
      public ScoredInfo(ChartInfo info, int score) {
         this.info = info;
         this.score = score;
      }

      public ChartInfo getInfo() { return info; }
      public int getScore() { return score; }

      private final ChartInfo info;
      private final int score;
   }

   /**
    * Carries the recommendation result:
    * {@code infos} — sorted by base data-score (for the recommendations list);
    * {@code prefInfos} — sorted by preference-adjusted score (for primary selection), or
    * {@code null} when no preference was supplied.
    */
   public static class ChartInfosResult {
      public ChartInfosResult(List<ChartInfo> infos, List<ScoredInfo> prefInfos) {
         this.infos = infos;
         this.prefInfos = prefInfos;
      }

      public List<ChartInfo> getInfos() { return infos; }
      public List<ScoredInfo> getPrefInfos() { return prefInfos; }

      private final List<ChartInfo> infos;
      private final List<ScoredInfo> prefInfos;
   }

   public static List<List<ChartRef>> getHierarchy(AssetEntry[] entries, VSChartInfo temp) {
      List<List<AssetEntry>>  hierarchy = WizardRecommenderUtil.getSortedHierarchyLists(entries);
      return ChartRecommenderUtil.getHierarchyGroups(getAllRefs(temp), hierarchy);
   }

   public static List<ChartRef> getAllRefs(VSChartInfo temp) {
      return Arrays.asList(temp.getBindingRefs(false));
   }

   // package-private so the context handoff below can be asserted directly
   static List<ChartTypeFilter> createFilters(AssetEntry[] entries, VSChartInfo temp,
                                              List<List<ChartRef>> hgroup,
                                              ColumnSelection geoCols, boolean autoOrder,
                                              VizContext ctx)
   {
      List<ChartTypeFilter> filters = new ArrayList<>();
      // These styles will be primary chart.
      filters.add(new MapChartFilter(entries, temp, geoCols, hgroup, autoOrder));
      filters.add(new ContourMapChartFilter(entries, temp, geoCols, hgroup, autoOrder));
      filters.add(new LineChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetLineChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new AreaChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetAreaChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new StepChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetStepChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new StepAreaChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetStepAreaChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new JumpChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetJumpChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new BarChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetBarChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetHBarChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new PointChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetPointChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new ScatterChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new ContourScatterChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetScatterChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new RadarChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetRadarChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new WordCloudFilter(entries, temp, hgroup, autoOrder));
      // These styles will be secondary chart.
      filters.add(new Y2ChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new PieChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetPieChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new DonutChartFilter(entries, temp, hgroup));
      filters.add(new HistogramChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new HeatMapFilter(entries, temp, hgroup, autoOrder));
      filters.add(new DotPlotFilter(entries, temp, hgroup, autoOrder));
      filters.add(new TreemapChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new CirclePackingChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new SunburstChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new IcicleChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new ScatterMatrixFilter(entries, temp, hgroup, autoOrder));
      filters.add(new MekkoChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new WaterfallChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new ParetoChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new BoxChartFilter(entries, temp, hgroup, autoOrder));
      filters.add(new FacetBoxChartFilter(entries, temp, hgroup, autoOrder));

      // one handoff for the whole list, so a filter added above cannot be left seeding the
      // pre-modern ramp by a constructor nobody remembered to widen
      filters.forEach(filter -> filter.setVizContext(ctx));

      return filters;
   }

   /**
    * Method to get all the combination for chart.
    * The i j inside indicate the ref counts for x y inside. For example, if there are 3 refs,
    * it will return strings such as: 003, 012, 021....
    */
   private static List<ChartInfo> getChartInfos(int n, List<ChartTypeFilter> filters) {
      return getChartInfosWithScores(n, filters, null).getInfos();
   }

   private static ChartInfosResult getChartInfosWithScores(int n, List<ChartTypeFilter> filters,
                                                            ChartPreference pref)
   {
      // Pins must be visible during scoring: getClassyInfo prunes score<0 candidates at
      // generation time, so the aesthetic-guard relaxation has to fire inside getScore.
      //
      // Pins are broadcast to ALL filters by slot name, including map/geo filters
      // (MapChartFilter, ContourMapChartFilter) where x/y mean longitude/latitude rather
      // than user-facing fields. A geo pin like x=country simply won't match there, so
      // geo candidates drop out of prefInfos — expected, not a bug.
      if(pref != null && !pref.isEmpty()) {
         filters.forEach(f -> f.setPinnedSlots(pref.getSlotFields()));
      }

      getChartCombination(n, filters);

      List<ChartInfo> allDefaultInfos = new ArrayList<>();
      List<ScoredInfo> allPrefInfos = pref != null ? new ArrayList<>() : null;
      Map<Integer, Integer> baseScores = new HashMap<>();

      filters.forEach(f -> {
         if(pref != null) {
            ChartTypeFilter.FilterResult result = f.filterWithConstraints(pref);
            baseScores.putAll(f.getScores());

            result.defaultRanked.stream()
               .filter(ci -> GraphTypeUtil.checkChartStylePermission(ci.getChartType()))
               .forEach(ci -> allDefaultInfos.add(ci));

            result.prefRanked.stream()
               .filter(si -> GraphTypeUtil.checkChartStylePermission(si.getInfo().getChartType()))
               .forEach(si -> allPrefInfos.add(si));
         }
         else {
            List<ChartInfo> charts = f.filter();
            baseScores.putAll(f.getScores());
            charts.stream()
               .filter(ci -> GraphTypeUtil.checkChartStylePermission(ci.getChartType()))
               .forEach(ci -> allDefaultInfos.add(ci));
         }
      });

      allDefaultInfos.sort(new VSChartScoreComparator(baseScores));

      if(allPrefInfos != null) {
         allPrefInfos.sort(Comparator.comparingInt(ScoredInfo::getScore).reversed());
      }

      return new ChartInfosResult(allDefaultInfos, allPrefInfos);
   }

   private static void getChartCombination(int n, List<ChartTypeFilter> filters) {
      IntList indexes = new IntArrayList();

      for(int i = 0; i < n; i++) {
         indexes.add(i);
      }

      // xcount: i   ycount: j   inside count: n - i - j
      for(int i = 0; i <= n; i++) {
         for(int j = 0; j <= n - i; j++) {
            createChartCombination(i, j, indexes, filters);
         }
      }
   }

   /**
    * The xcount/ycount/icount saves the ref counts in x/y/inside.
    * The index saves the order of all refs.
    * Combination them will get all combination of chart.
    *
    * Such as there are 4 refs:
    * xcount/ycount/icont will be 1:1:2 1:2:1 ....
    */
   private static void createChartCombination(int xCount, int yCount, IntList list,
                                              List<ChartTypeFilter> filters)
   {
      List<IntList> xCombinations = getCombinationResult(xCount, list);

      for(IntList x : xCombinations) {
         IntList list0 = new IntArrayList(list);
         list0.removeAll(x);
         List<IntList> yCombinations = getCombinationResult(yCount, list0);

         for(IntList y : yCombinations) {
            IntList inside = new IntArrayList(list0);
            inside.removeAll(y);
            ChartRefCombination chartRefCombination = new ChartRefCombination(x, y, inside);

            filterCombination(filters, chartRefCombination);
         }
      }
   }

   private static List<IntList> getCombinationResult(final int num, IntList list) {
      List<IntList> result = new ArrayList<>();

      if(num == 0) {
         result.add(new IntArrayList(0));
         return result;
      }
      else if(num == 1) {
         list.forEach((IntConsumer) item -> {
            IntList single = new IntArrayList(1);
            single.add(item);
            result.add(single);
         });

         return result;
      }
      else if(num >= list.size()) {
         result.add(new IntArrayList(list));
         return result;
      }

      for(int i = 0; i < list.size() - num + 1; i++) {
         IntList newList = list.subList(i + 1, list.size());
         List<IntList> subCom = getCombinationResult(num - 1, newList);
         int item = list.getInt(i);

         subCom.forEach(com -> {
            com.add(0, item);
            result.add(com);
         });
      }

      return result;
   }

   private static void filterCombination(List<ChartTypeFilter> filters,
                                         ChartRefCombination chartRefCombination)
   {
      for(int i = 0; i < filters.size(); i++) {
         ChartTypeFilter filter = filters.get(i);

         if(!filter.isValid(chartRefCombination)) {
            continue;
         }

         ChartInfo info = filter.createChartInfo(chartRefCombination);

         if(info == null) {
            continue;
         }

         filter.addChartInfo(info);
      }
   }

   private static final Logger LOG = LoggerFactory.getLogger(ChartCombinationUtil.class);
}
