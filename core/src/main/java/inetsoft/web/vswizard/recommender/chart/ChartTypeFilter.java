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

import inetsoft.util.data.CommonKVModel;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.vswizard.recommender.ChartRecommenderUtil;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.recommender.object.VSChartScoreComparator;
import it.unimi.dsi.fastutil.ints.IntList;

import java.util.*;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

public class ChartTypeFilter {
   public ChartTypeFilter(AssetEntry[] entries, VSChartInfo temp, List<List<ChartRef>> hgroup,
                          boolean autoOrder)
   {
      this(entries, temp, autoOrder);
      this.hierarchyGroups = hgroup;
   }

   public ChartTypeFilter(AssetEntry[] entries, VSChartInfo temp, List<List<ChartRef>> hgroup) {
      this(entries, temp, hgroup, true);
   }

   /** For auto-order:
    *  1. for treemap and its children type, no need to fix auto-order, for its order will
    *  according to hierarchy(complete match)
    *  2. for others chart, x/y will also order by cardinality from smaller to large.
    *
    *  3. auto order affect for the two cases:
    *   (1) if x/y not hierarchy, change cols of x/y and inside.
    *   (2) change cols in inside.
    */
   public ChartTypeFilter(AssetEntry[] entries, VSChartInfo temp, boolean autoOrder) {
      this.entries = entries;
      this.temp = temp;
      this.autoOrder = autoOrder;
      scores = new HashMap<>();
      infos = new ArrayList<>();

      initValues();
   }

   private void initValues() {
      this.dateDimCount = getDateCount(temp);
   }

   /**
    * The context every seed in this filter resolves against. Set once by the factory that builds
    * the filter list, so a filter added later inherits it without a constructor change; a filter
    * nobody sets keeps the legacy default and seeds exactly what it seeded before. Package-private
    * on purpose: only the filter factory may name a filter's context, and only before it runs.
    */
   void setVizContext(VizContext vizContext) {
      this.vizContext = vizContext == null ? VizContext.LEGACY : vizContext;
   }

   VizContext getVizContext() {
      return vizContext;
   }

   public boolean isValid(ChartRefCombination comb) {
      return true;
   }

   public VSChartInfo createChartInfo(ChartRefCombination comb) {
      return new VSChartInfo();
   }

   public void addChartInfo(ChartInfo info) {
      infos.add(info);
   }

   public List<ChartInfo> filter() {
      if(infos.isEmpty()) {
         return infos;
      }

      VSChartScoreComparator scoreComp = new VSChartScoreComparator(scores);
      Collections.sort(infos, scoreComp);

      return infos.stream().limit(getStyleCount()).collect(Collectors.toList());
   }

   /**
    * Produces both the default-ranked list (base data-score) and a preference-ranked list
    * (base score + slot-match bonuses) in a single pass.
    * The {@link FilterResult#defaultRanked} list mirrors what {@link #filter()} returns and
    * is used to build the recommendations list. The {@link FilterResult#prefRanked} list is
    * used only for primary visualization selection.
    */
   protected FilterResult filterWithPreference(ChartPreference pref) {
      List<ChartInfo> defaultList = filter();

      if(pref == null || pref.isEmpty() || infos.isEmpty()) {
         return new FilterResult(defaultList, Collections.emptyList());
      }

      Map<String, Set<String>> slotFields = pref.getSlotFields();
      Map<Integer, Integer> adjustedScores = new HashMap<>(scores);
      // IdentityHashMap avoids hashCode collisions when mapping per-instance bonuses
      Map<ChartInfo, Integer> prefBonuses = new IdentityHashMap<>();

      for(ChartInfo info : infos) {
         if(info instanceof VSChartInfo vsci) {
            int bonus = computePreferenceBonus(vsci, slotFields);

            if(bonus > 0) {
               prefBonuses.put(info, bonus * PREFERENCE_SLOT_BONUS);
               adjustedScores.merge(info.hashCode(), bonus * PREFERENCE_SLOT_BONUS, Integer::sum);
            }
         }
      }

      List<ChartInfo> prefSorted = new ArrayList<>(infos);
      prefSorted.sort(new VSChartScoreComparator(adjustedScores));

      List<ChartCombinationUtil.ScoredInfo> prefRanked = prefSorted.stream()
         .limit(getStyleCount())
         .map(ci -> new ChartCombinationUtil.ScoredInfo(
            ci, scores.getOrDefault(ci.hashCode(), 0) + prefBonuses.getOrDefault(ci, 0)))
         .collect(Collectors.toList());

      return new FilterResult(defaultList, prefRanked);
   }

   public static class FilterResult {
      FilterResult(List<ChartInfo> defaultRanked, List<ChartCombinationUtil.ScoredInfo> prefRanked) {
         this.defaultRanked = defaultRanked;
         this.prefRanked = prefRanked;
      }

      final List<ChartInfo> defaultRanked;
      final List<ChartCombinationUtil.ScoredInfo> prefRanked;
   }

   // score bonus per matched slot when selecting the primary recommendation
   protected static final int PREFERENCE_SLOT_BONUS = 5;

   private int computePreferenceBonus(VSChartInfo info, Map<String, Set<String>> slotFields) {
      int bonus = 0;
      bonus += countSlotMatches(info.getXFields(), slotFields.get("x"));
      bonus += countSlotMatches(info.getYFields(), slotFields.get("y"));
      bonus += countSlotMatches(info.getGroupFields(), slotFields.get("group"));
      bonus += countAestheticMatch(info.getColorField(), slotFields.get("color"));
      bonus += countAestheticMatch(info.getShapeField(), slotFields.get("shape"));
      bonus += countAestheticMatch(info.getSizeField(), slotFields.get("size"));
      bonus += countAestheticMatch(info.getTextField(), slotFields.get("text"));
      return bonus;
   }

   private int countSlotMatches(ChartRef[] refs, Set<String> preferred) {
      if(refs == null || preferred == null || preferred.isEmpty()) {
         return 0;
      }

      int count = 0;

      for(ChartRef ref : refs) {
         if(preferred.contains(getRefFieldName(ref))) {
            count++;
         }
      }

      return count;
   }

   private int countAestheticMatch(AestheticRef aesthetic, Set<String> preferred) {
      if(aesthetic == null || preferred == null || preferred.isEmpty()) {
         return 0;
      }

      DataRef dataRef = aesthetic.getDataRef();
      return dataRef != null && preferred.contains(getRefFieldName(dataRef)) ? 1 : 0;
   }

   private String getRefFieldName(DataRef ref) {
      return WizardRecommenderUtil.getChartRefFieldName(ref);
   }

   // ── Strict explicit pins ──────────────────────────────────────────────────────
   // Slot-name → field names the user pinned there. When set, (a) readability guards
   // in getAestheticScore are relaxed for pinned placements (warn, don't veto), and
   // (b) filterWithConstraints() keeps only candidates satisfying EVERY pin.
   private Map<String, Set<String>> pinnedSlots = Collections.emptyMap();

   public void setPinnedSlots(Map<String, Set<String>> pinnedSlots) {
      this.pinnedSlots = pinnedSlots == null ? Collections.emptyMap() : pinnedSlots;
   }

   protected boolean isPinnedTo(String slot, DataRef ref) {
      Set<String> fields = pinnedSlots.get(slot);
      return fields != null && ref != null && fields.contains(getRefFieldName(ref));
   }

   /**
    * True iff every pinned (slot, field) pair is realized by this candidate.
    * Per-pin set containment (NOT a bonus-count equality: a field bound twice in one
    * slot would make a count exceed the pin total and wrongly drop a satisfying candidate).
    */
   protected boolean satisfiesPins(VSChartInfo info, Map<String, Set<String>> slotFields) {
      for(Map.Entry<String, Set<String>> e : slotFields.entrySet()) {
         Set<String> bound = boundFieldNames(info, e.getKey());

         if(!bound.containsAll(e.getValue())) {
            return false;
         }
      }

      return true;
   }

   /** Field names currently bound to the given slot of this candidate. */
   private Set<String> boundFieldNames(VSChartInfo info, String slot) {
      Set<String> names = new HashSet<>();

      switch(slot) {
      case "x" -> addRefNames(names, info.getXFields());
      case "y" -> addRefNames(names, info.getYFields());
      case "group" -> addRefNames(names, info.getGroupFields());
      case "color" -> addAestheticName(names, info.getColorField());
      case "shape" -> addAestheticName(names, info.getShapeField());
      case "size" -> addAestheticName(names, info.getSizeField());
      case "text" -> addAestheticName(names, info.getTextField());
      // Non-chart slots (crosstab rows/cols/aggregates/details) are intentionally a no-op:
      // a chart VSChartInfo has no such slots, so there is nothing to bind here. Those pins
      // are enforced on the crosstab path, not in this chart filter.
      default -> { }
      }

      return names;
   }

   private void addRefNames(Set<String> names, ChartRef[] refs) {
      if(refs != null) {
         for(ChartRef ref : refs) {
            if(ref != null) {
               names.add(getRefFieldName(ref));
            }
         }
      }
   }

   private void addAestheticName(Set<String> names, AestheticRef aref) {
      if(aref != null && aref.getDataRef() != null) {
         names.add(getRefFieldName(aref.getDataRef()));
      }
   }

   /**
    * Like {@link #filterWithPreference} but pins are CONSTRAINTS: the prefRanked list
    * contains only candidates satisfying every pin, sorted by base score.
    *
    * <p>defaultRanked intentionally remains the FULL candidate universe (same as
    * {@link #filter()}), NOT the pin-satisfying subset. Pins only constrain the primary
    * selection (driven by prefRanked); the recommendation list shown to the user lists
    * every feasible chart type so they can still switch to a type the pins don't fit.
    */
   protected FilterResult filterWithConstraints(ChartPreference pref) {
      List<ChartInfo> defaultList = filter();

      if(pref == null || pref.isEmpty() || infos.isEmpty()) {
         return new FilterResult(defaultList, Collections.emptyList());
      }

      Map<String, Set<String>> slotFields = pref.getSlotFields();
      List<ChartCombinationUtil.ScoredInfo> satisfying = new ArrayList<>();

      for(ChartInfo info : infos) {
         if(info instanceof VSChartInfo vsci && satisfiesPins(vsci, slotFields)) {
            satisfying.add(new ChartCombinationUtil.ScoredInfo(
               info, scores.getOrDefault(info.hashCode(), 0)));
         }
      }

      satisfying.sort(Comparator.comparingInt(ChartCombinationUtil.ScoredInfo::getScore).reversed());
      return new FilterResult(defaultList, satisfying);
   }

   /**
    * Aesthetic cardinality caps for the given chart, in slot order {color, shape, size}.
    * Mirrors the (previously inline) thresholds in getAestheticScore — shape is 5 for
    * line / 16 for point, size is 200 for word cloud. It is intended to be the single
    * source of truth for these caps, so a future post-selection warning can report the
    * same threshold the scorer applied.
    */
   public static int[] aestheticCaps(VSChartInfo info) {
      if(info == null) {
         return new int[] { 40, 8, 10 };
      }

      int maxShapes = 8;
      int maxSize = 10;

      if(GraphTypes.isLine(info.getChartType())) {
         maxShapes = 5;
      }
      else if(GraphTypes.isPoint(info.getChartType())) {
         maxShapes = 16;

         // word cloud
         if(info.getTextField() != null) {
            maxSize = 200;
         }
      }

      return new int[] { 40, maxShapes, maxSize };
   }

   /**
    * Get the scores from chart info (hash) to it's score.
    */
   public Map<Integer, Integer> getScores() {
      return scores;
   }

   // To be override.
   protected int getScore(ChartInfo chart) {
      return 1;
   }

   protected int getStyleCount() {
      return 1;
   }

   protected int getDimCount() {
      return this.temp.getXFields() == null ? 0 : this.temp.getXFields().length;
   }

   protected int getMeaCount() {
      return this.temp.getYFields() == null ? 0 : this.temp.getYFields().length;
   }

   protected ChartRef getDim(int i) {
      return this.temp.getXFields() == null ? null : this.temp.getXFields()[i];
   }

   protected boolean hasXDimension(ChartRefCombination comb) {
      if(comb.xDimension != null) {
         return comb.xDimension;
      }

      return comb.xDimension = hasDimension(comb.getX());
   }

   protected boolean hasYDimension(ChartRefCombination comb) {
      if(comb.yDimension != null) {
         return comb.yDimension;
      }

      return comb.yDimension = hasDimension(comb.getY());
   }

   protected boolean hasInsideDimension(ChartRefCombination comb) {
      if(comb.insideDimension != null) {
         return comb.insideDimension;
      }

      return comb.insideDimension = hasDimension(comb.getInside());
   }

   private boolean hasDimension(IntList list) {
      return list.stream().anyMatch(this::isDimension);
   }

   protected boolean hasXMeasure(ChartRefCombination comb) {
      if(comb.xMeasure != null) {
         return comb.xMeasure;
      }

      return comb.xMeasure = hasMeasure(comb.getX());
   }

   protected boolean hasYMeasure(ChartRefCombination comb) {
      if(comb.yMeasure != null) {
         return comb.yMeasure;
      }

      return comb.yMeasure = hasMeasure(comb.getY());
   }

   protected boolean hasInsideMeasure(ChartRefCombination comb) {
      if(comb.insideMeasure != null) {
         return comb.insideMeasure;
      }

      return comb.insideMeasure = hasMeasure(comb.getInside());
   }

   private boolean hasMeasure(IntList list) {
      return list.stream().anyMatch(this::isMeasure);
   }

   protected int getMeasureCount(IntList inside) {
      return (int) inside.stream().filter(this::isMeasure).count();
   }

   protected int getDimensionCount(IntList inside) {
      return inside.size() - getMeasureCount(inside);
   }

   protected boolean hasStringDimension(IntList list) {
      return list.stream().anyMatch(this::isStringDimension);
   }

   protected boolean isStringDimension(int index) {
      if(isMeasure(index)) {
         return false;
      }

      VSChartDimensionRef ref = (VSChartDimensionRef) getDim(index);
      return XSchema.STRING.equals(ref.getDataType());
   }

   protected List<ChartRef> getAllRefs(boolean clone) {
      // clone to avoid change made in one filter affecting others
      return ChartCombinationUtil.getAllRefs(temp)
         .stream()
         .map(r -> {
            ChartRef ref = clone ? (ChartRef) r.clone() : r;

            // clear any setting created from wizard so they can be auto-created as part
            // of new recommendation
            if(ref instanceof VSChartAggregateRef && clone) {
               ((VSChartAggregateRef) ref).setSizeFrameWrapper(new StaticSizeFrameWrapper());
            }

            if(ref instanceof HyperlinkRef) {
               ((HyperlinkRef) ref).setHyperlink(null);
            }

            return ref;
         })
         .collect(Collectors.toList());
   }

   protected void addXFields(VSChartInfo info, IntList x, List<ChartRef> refs) {
      if(autoOrder) {
         getSortRefs(x, refs).forEach(ref -> addXYField(info, ref, true));
      }
      else {
         getRefs(x, refs).forEach(ref -> addXYField(info, ref, true));
      }
   }

   protected void addYFields(VSChartInfo info, IntList y, List<ChartRef> refs) {
      if(autoOrder) {
         getSortRefs(y, refs).forEach(ref -> addXYField(info, ref, false));
      }
      else {
         getRefs(y, refs).forEach(ref -> addXYField(info, ref, false));
      }
   }

   // For x/y/inside, we will put the dimension always by the order. So sort by default.
   // Sort refs by this:
   // dimension before aggregate
   // ranked (top-/bottom-N) non-date dimension inside the unranked ones
   // dimension sort by cardinality
   protected List<ChartRef> getSortRefs(IntList indexs, List<ChartRef> refs) {
      List<ChartRef> srefs = new ArrayList<>();
      Map<String, Integer> cands = new HashMap<>();
      Set<String> ranked = new HashSet<>();

      indexs.forEach((IntConsumer) index -> {
         ChartRef ref = refs.get(index);
         srefs.add(ref);

         if(ref instanceof VSDimensionRef) {
            cands.put(ref.getFullName(), getCardinality(ref));

            if(ChartRecommenderUtil.isRanked(ref, entries)) {
               ranked.add(ref.getFullName());
            }
         }
      });

      List<List<ChartRef>> hierarchyRefs = findHierarchy(srefs);
      ChartRefComparator scoreComp = new ChartRefComparator(cands, ranked);
      removeHierarchy(srefs, hierarchyRefs);
      Collections.sort(srefs, scoreComp);
      addHierarchy(srefs, hierarchyRefs);

      return srefs;
   }

   // Find hierarchy in currrent indexs.
   private List<List<ChartRef>> findHierarchy(List<ChartRef> srefs) {
      List<List<ChartRef>> lists = new ArrayList<>();

      hierarchyGroups.forEach(hierarchy -> {
         List<ChartRef> list = new ArrayList<>();

         hierarchy.forEach(ref -> {
            srefs.forEach(sref -> {
               if(sref.getName().equals(ref.getName())) {
                  list.add(sref);
               }
            });
         });

         if(list.size() > 1) {
            lists.add(list);
         }
      });

      return lists;
   }

   // Using only top field in current hierarchy to sorting.
   private void removeHierarchy(List<ChartRef> srefs, List<List<ChartRef>> hierarchys) {
      hierarchys.forEach(hierarchy -> {
         for(int i = 1; i < hierarchy.size(); i++) {
            srefs.remove(hierarchy.get(i));
         }
      });
   }

   // Find top one in list and insert others in hierarchy.
   private void addHierarchy(List<ChartRef> srefs, List<List<ChartRef>> hierarchys) {
      hierarchys.forEach(hierarchy -> {
         String name = hierarchy.get(0).getName();
         int idx = -1;

         for(int i = 0; i < srefs.size(); i++) {
            if(name.equals(srefs.get(i).getName())) {
               idx = i;
            }
         }

         for(int j = 1; j < hierarchy.size(); j++) {
            srefs.add(idx + j, hierarchy.get(j));
         }
      });
   }

   protected List<ChartRef> getRefs(IntList indexs, List<ChartRef> arefs) {
      List<ChartRef> refs = new ArrayList<>();

      indexs.forEach((IntConsumer) index -> {
         refs.add(arefs.get(index));
      });

      return refs;
   }

   protected void addXYField(VSChartInfo info, ChartRef ref, boolean x) {
      if(x) {
         info.addXField(ref);
      }
      else {
         info.addYField(ref);
      }
   }

   protected void addInsideField(VSChartInfo info, ChartRefCombination comb, List<ChartRef> refs) {
      if(autoOrder) {
         getSortRefs(comb.getInside(), refs).forEach(ref -> putInside(info, ref));
      }
      else {
         getRefs(comb.getInside(), refs).forEach(ref -> putInside(info, ref));
      }

      GraphUtil.fixVisualFrames(info, vizContext);
   }

   // Filter info. Can be override to filter some infos in own type.
   protected VSChartInfo getClassyInfo(VSChartInfo info) {
      int score = getScore(info);

      if(score < 0) {
         return null;
      }

      // A placement that groups a ranked dimension before an unranked one (e.g. ranked on x,
      // group on color or facet) turns a per-group top-N into a global one. Keep it as a
      // fallback but rank it below every placement that keeps the ranking per group. Scores
      // stay non-negative (they are surfaced as normalized chart-type candidate scores), so the
      // per-group placements are lifted into a higher tier instead of penalizing the others;
      // the base score still orders candidates within each tier.
      if(hasRankedEntry() && !ranksOutsideGroup(info)) {
         score += RANKED_PER_GROUP_TIER;
      }

      scores.put(info.hashCode(), score);
      return info;
   }

   /**
    * Check if the chart groups a ranked dimension, date or not, before an unranked dimension.
    * The order mirrors the query grouping order (AbstractChartInfo.getRTFields): x/y (y first
    * when y holds the measure), then group/path fields, then aesthetic fields. The viewsheet
    * top-N is applied within each value of the dimensions grouped before the ranked one
    * (AssetQuery.getRankingTableLens), so an unranked dimension after the ranked one is not a
    * group for its ranking.
    */
   protected boolean ranksOutsideGroup(VSChartInfo info) {
      List<ChartRef> dims = new ArrayList<>();
      ChartRef[] xs = info.getXFields();
      ChartRef[] ys = info.getYFields();

      if(info.containYMeasure()) {
         addDimensions(dims, ys);
         addDimensions(dims, xs);
      }
      else {
         addDimensions(dims, xs);
         addDimensions(dims, ys);
      }

      addDimensions(dims, info.getGroupFields());
      addDimension(dims, info.getPathField());

      if(!info.isMultiAesthetic()) {
         for(AestheticRef aref : AbstractChartInfo.getAestheticRefs(info)) {
            addDimension(dims, aref.getDataRef());
         }
      }
      else {
         for(ChartRef[] axis : new ChartRef[][] { xs, ys }) {
            for(ChartRef ref : axis) {
               if(ref instanceof ChartBindable) {
                  for(AestheticRef aref : AbstractChartInfo.getAestheticRefs((ChartBindable) ref)) {
                     addDimension(dims, aref.getDataRef());
                  }
               }
            }
         }
      }

      boolean rankedSeen = false;

      for(ChartRef dim : dims) {
         boolean ranked = ChartRecommenderUtil.isRanked(dim, entries);

         if(ranked) {
            rankedSeen = true;
         }
         else if(!ranked && rankedSeen) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check if any selected dimension, date or not, carries a ranking that cuts its values. The
    * result is the same for every filter of one recommendation, so the per-group tier is
    * applied uniformly.
    */
   private boolean hasRankedEntry() {
      if(hasRankedEntry == null) {
         hasRankedEntry = entries != null && Arrays.stream(entries)
            .anyMatch(ChartRecommenderUtil::isRankedEntry);
      }

      return hasRankedEntry;
   }

   private static void addDimensions(List<ChartRef> dims, ChartRef[] refs) {
      if(refs != null) {
         for(ChartRef ref : refs) {
            addDimension(dims, ref);
         }
      }
   }

   private static void addDimension(List<ChartRef> dims, DataRef ref) {
      if(ref instanceof VSDimensionRef && ref instanceof ChartRef) {
         dims.add((ChartRef) ref);
      }
   }

   // To be override.
   protected void putInside(VSChartInfo info, ChartRef ref) {
   }

   protected VSAestheticRef createAestheticRef(ChartRef ref0) {
      VSAestheticRef aref = new VSAestheticRef();
      ChartRef ref = (ChartRef) ref0.clone();
      aref.setDataRef(ref);

      return aref;
   }

   protected VSAestheticRef getAestheticRef(int idx) {
      List<ChartRef> refs = getAllRefs(true);

      if(idx < refs.size()) {
         return createAestheticRef(refs.get(idx));
      }

      return null;
   }

   public int getCardinality(ChartRef ref) {
      return ChartRecommenderUtil.getCardinality(ref, entries);
   }

   protected boolean isDateDimension(int index) {
      if(isMeasure(index)) {
         return false;
      }

      return isDateRef(getDim(index));
   }

   protected boolean isDateRef(ChartRef ref) {
      if(ref == null || !(ref instanceof VSChartDimensionRef)) {
         return false;
      }

      VSChartDimensionRef dim = (VSChartDimensionRef) ref;
      return XSchema.isDateType(dim.getDataType());
   }

   protected boolean isMatchHierarchy(ChartRef[] refs, List<ChartRef> hierarchy) {
      return ChartRecommenderUtil.isMatchHierarchy(refs, hierarchy);
   }

   protected boolean hasXDate(ChartRefCombination comb) {
      if(comb.xDate != null) {
         return comb.xDate;
      }

      return comb.xDate = hasDate(comb.getX());
   }

   protected boolean hasYDate(ChartRefCombination comb) {
      if(comb.yDate != null) {
         return comb.yDate;
      }

      return comb.yDate = hasDate(comb.getY());
   }

   protected boolean hasInsideDate(ChartRefCombination comb) {
      if(comb.insideDate != null) {
         return comb.insideDate;
      }

      return comb.insideDate = hasDate(comb.getInside());
   }

   private boolean hasDate(IntList list) {
      return list.stream().anyMatch(this::isDateDimension);
   }

   protected boolean allDateDimension(IntList list) {
      return list.stream().allMatch(this::isDateDimension);
   }

   protected int getDateCount(VSChartInfo temp) {
      return (int) Arrays.stream(temp.getXFields()).filter(this::isDateRef).count();
   }

   // For refs will put by this: all dims + all aggs. So index < getDimCount will be dimensions.
   // and index >= getDimCount will be measures.
   protected boolean isDimension(int index) {
      return index < getDimCount();
   }

   protected boolean isMeasure(int index) {
      return index >= getDimCount();
   }

   // If auto order, we will put col with less cardinality to color, but is not auto order,
   // ignore it.
   protected int getAestheticScore(VSChartInfo info) {
      // Note: the hard over-cap guard below applies regardless of autoOrder — binding a
      // high-cardinality dimension to color/shape/size is infeasible (unreadable legend) whether or
      // not auto-ordering is on. Only the graduated ordering *preference* depends on autoOrder.
      int score = 0;

      AestheticRef[] arefs = { info.getColorField(), info.getShapeField(), info.getSizeField() };
      int[] maxN = aestheticCaps(info);
      String[] slotNames = { "color", "shape", "size" };

      for(int i = 0; i < arefs.length; i++) {
         AestheticRef aref = arefs[i];

         if(aref != null) {
            ChartRef ref = (ChartRef) aref.getDataRef();

            if(ref instanceof VSChartDimensionRef) {
               // user pinned this dimension here: readability is a warning upstream, not a veto
               if(isPinnedTo(slotNames[i], ref)) {
                  continue;
               }

               int n = getCardinality(ref);
               double max = autoOrder ? maxN[i] : (maxN[i] * 1.5);

               if(n > max) {
                  return -1000;
               }
               else if(autoOrder) {
                  score -= n * 4 / max;
               }
            }
         }
      }

      return score;
   }

   // clear formula from aggregates on x/y
   protected List<CommonKVModel<String, String>> clearFormula(VSChartInfo info) {
      List<CommonKVModel<String, String>> clearedFormula = new ArrayList<>();

      Arrays.stream(info.getXFields())
         .filter(f -> f instanceof VSChartAggregateRef)
         .map(f -> (VSChartAggregateRef) f)
         .forEach(f -> clearFormula(f, clearedFormula));
      Arrays.stream(info.getYFields())
         .filter(f -> f instanceof VSChartAggregateRef)
         .map(f -> (VSChartAggregateRef) f)
         .forEach(f -> clearFormula(f, clearedFormula));

      return clearedFormula;
   }

   private void clearFormula(VSChartAggregateRef ref,
                             List<CommonKVModel<String, String>> clearedFormula)
   {
      String fullName = ref.getFullName();
      clearFormula(ref);
      String displayFormula = ref.getFormulaValue();

      clearedFormula.add(new CommonKVModel<>(fullName, displayFormula));
   }

   private void clearFormula(VSChartAggregateRef ref) {
      if(ref != null) {
         ref.setFormulaValue(AggregateFormula.NONE.getFormulaName());
         ref.setDiscrete(false);
      }
   }

   protected boolean hasAggCalc(VSChartInfo info) {
      List<ChartRef> refs = new ArrayList();
      refs.addAll(Arrays.asList(info.getXFields()));
      refs.addAll(Arrays.asList(info.getYFields()));

      return refs.stream().anyMatch(ref -> ChartRecommenderUtil.isAggCalc(ref, entries));
   }

   // base score for primary chart types, e.g. bar/line/point
   protected static final int PRIMARY_SCORE = 20;
   // base score for chart type with a narrow focus and strict matching criteria, e.g. sunburst
   protected static final int SPECIAL_PURPOSE_SCORE = 15;
   // base score for secondary chart type, e.g. pie
   protected static final int SECOND_SCORE = 10;
   // base score for misc chart type, e.g. waterfall
   protected static final int OTHER_SCORE = 5;
   // Score tier for a placement that keeps a top-N ranking per group when a ranked dimension
   // is selected. Base scores stay far below it (PRIMARY_SCORE plus small adjustments and
   // preference bonuses), so every per-group placement outranks every global one.
   protected static final int RANKED_PER_GROUP_TIER = 100;

   protected AssetEntry[] entries;
   protected VSChartInfo temp;
   protected List<List<ChartRef>> hierarchyGroups;
   protected Map<Integer, Integer> scores;
   protected List<ChartInfo> infos;
   protected boolean autoOrder = true;
   protected int dateDimCount = 0;
   protected VizContext vizContext = VizContext.LEGACY;
   private Boolean hasRankedEntry;
}
