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
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.RelationElement;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSChartChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesColors;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.io.Serializable;
import java.lang.ref.WeakReference;
import java.util.*;

/**
 * The colour-legend series of a built graph and the colours the graph gives them: each measure
 * of a measure frame and each value of a categorical colour field. Taken from every element's
 * colour frames, so a hidden legend still supplies them, and brushing's dimmed colours never do.
 */
public final class ChartSeriesTable implements SeriesColors {
   /**
    * A series of the table.
    * @param key the series.
    * @param label the series' text in the legend.
    * @param color the series' colour in the plot.
    * @param fixed true when the colour is assigned to the series rather than taken from the
    *              palette by position.
    */
   public record Entry(SeriesKey key, String label, Color color, boolean fixed)
      implements Serializable
   {
   }

   private ChartSeriesTable(EGraph source, Map<SeriesKey, Entry> entries,
                            Set<SeriesKey> hidden, Map<SeriesKey, String> designNames)
   {
      this.source = new WeakReference<>(source);
      this.entries = Collections.unmodifiableMap(entries);
      this.hidden = Set.copyOf(hidden);
      this.designNames = Map.copyOf(designNames);
   }

   /**
    * Build the table of a graph.
    * @param graph the built graph.
    * @param info the chart's binding, or null for a chart without multiple styles.
    */
   public static ChartSeriesTable of(EGraph graph, VSChartInfo info) {
      Walk walk = new Walk(info != null && info.isMultiStyles());

      for(int i = 0; graph != null && i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);
         String aggregate = walk.aggregate(elem.getVarCount() > 0 ? elem.getVar(0) : null);
         walk.collect(elem.getColorFrame(), elem, aggregate, null);

         if(elem instanceof RelationElement) {
            walk.collect(((RelationElement) elem).getNodeColorFrame(), elem, aggregate, null);
         }
      }

      return new ChartSeriesTable(graph, walk.entries, walk.hidden,
                                  designNames(walk.entries.keySet(), info));
   }

   // the name a key holds for each measure that date comparison renames at runtime
   private static Map<SeriesKey, String> designNames(Set<SeriesKey> keys, VSChartInfo info) {
      Map<String, String> design = new HashMap<>();
      VSDataRef[] refs = info == null ? null : info.getAggregateRefs();

      for(int i = 0; refs != null && i < refs.length; i++) {
         String name = SeriesNames.designName(refs[i]);

         if(name != null) {
            design.putIfAbsent(((VSAggregateRef) refs[i]).getFullName(), name);
         }
      }

      Map<SeriesKey, String> names = new HashMap<>();

      for(SeriesKey key : keys) {
         String name = design.get(key.getAggregate());

         if(name != null) {
            names.put(key, name);
         }
      }

      return names;
   }

   /**
    * Record the tables of a pair's graph on the chart, when the pair is not cancelled and its
    * active rich title has a run bound to a series or a key: the series table for a series run,
    * the key table for a key, each unless the chart holds one of this graph already.
    */
   public static void record(VGraphPair pair, ChartVSAssemblyInfo info) {
      RichTitle title = info == null ? null : info.getRichTitle();

      if(pair == null || pair.isCancelled() || title == null || !info.isRichTitleActive()) {
         return;
      }

      // a script may give a run a series' colour
      boolean series = title.hasSeries() ||
         title.hasOverrides() && title.runtimeTitle().hasSeries();
      boolean key = title.hasKey();

      if(!series && !key) {
         return;
      }

      EGraph graph = pair.getEGraph();

      if(series && graph != null) {
         recordSeries(graph, info);
      }

      if(key) {
         recordKey(graph, info);
      }
   }

   private static void recordSeries(EGraph graph, ChartVSAssemblyInfo info) {
      if(info.getSeriesColors() instanceof ChartSeriesTable table && table.isFrom(graph)) {
         return;
      }

      try {
         info.setSeriesColors(of(graph, info.getVSChartInfo()));
      }
      // the title falls back to its inherited colours, the chart still draws
      catch(RuntimeException ex) {
         LOG.warn("Failed to read the series colours of {}", info.getAbsoluteName(), ex);
         info.setSeriesColors(null);
      }
   }

   // a pair without a graph has no legend
   private static void recordKey(EGraph graph, ChartVSAssemblyInfo info) {
      if(graph == null) {
         info.setKeyEntries(null);
         return;
      }

      if(info.getKeyEntries() instanceof ChartKeyTable table && table.isFrom(graph)) {
         return;
      }

      try {
         int gap = VSChartChromeDefaults.legendItemGap(VizContext.of(info));
         info.setKeyEntries(ChartKeyTable.of(graph, gap));
      }
      // the key shows no entries, the chart still draws
      catch(RuntimeException ex) {
         LOG.warn("Failed to read the legend entries of {}", info.getAbsoluteName(), ex);
         info.setKeyEntries(null);
      }
   }

   /**
    * @return the series in legend order.
    */
   public List<Entry> getEntries() {
      return List.copyOf(entries.values());
   }

   /**
    * @return true when the legend hides the series' own item; a hidden legend as a whole
    *         hides no single item.
    */
   public boolean isLegendItemHidden(SeriesKey key) {
      return key != null && hidden.contains(key);
   }

   /**
    * @return the key as a title stores it: its measure under the name date comparison does not
    *         rename; the key itself when it has no design name.
    */
   public SeriesKey storedKey(SeriesKey key) {
      String name = key == null ? null : designNames.get(key);

      if(name == null) {
         return key;
      }

      return key.isMeasure() ? SeriesKey.measure(name) :
         SeriesKey.value(name, key.getField(), key.getValue());
   }

   @Override
   public Color colorOf(SeriesKey key) {
      Entry entry = key == null ? null : entries.get(key);

      if(entry == null && key != null) {
         entry = key.isMeasure() ? findMeasure(key) : findValue(key);
      }

      return entry == null ? null : entry.color();
   }

   // the first value of the field in legend order, so a multi-style switch keeps the key; when
   // both name a measure, it is the same one
   private Entry findValue(SeriesKey key) {
      for(Entry entry : entries.values()) {
         String aggregate = entry.key().getAggregate();

         if(Objects.equals(entry.key().getField(), key.getField()) &&
            Objects.equals(entry.key().getValue(), key.getValue()) &&
            (key.getAggregate() == null || aggregate == null ||
             key.getAggregate().equals(designNames.get(entry.key()))))
         {
            return entry;
         }
      }

      return null;
   }

   // the first measure whose name date comparison changed from the key's
   private Entry findMeasure(SeriesKey key) {
      for(Entry entry : entries.values()) {
         if(entry.key().isMeasure() &&
            Objects.equals(designNames.get(entry.key()), key.getAggregate()))
         {
            return entry;
         }
      }

      return null;
   }

   // by identity; a collected or deserialized source matches nothing
   private boolean isFrom(EGraph graph) {
      return source != null && source.get() == graph;
   }

   // one pass over a graph's colour frames; the first key wins
   private static final class Walk {
      Walk(boolean multiStyles) {
         this.multiStyles = multiStyles;
      }

      // the measure a multi-style value belongs to
      String aggregate(String var) {
         return multiStyles && var != null ? GraphUtil.getOriginalCol(var) : null;
      }

      /**
       * @param outer the legend aliases of an enclosing stacked frame, or null.
       */
      void collect(VisualFrame frame, GraphElement elem, String aggregate, TextFrame outer) {
         // brushing and highlight wrap the frame in a composite
         if(frame instanceof CompositeColorFrame) {
            CompositeColorFrame composite = (CompositeColorFrame) frame;

            for(int i = 0; i < composite.getFrameCount(); i++) {
               collect(composite.getFrame(i), elem, aggregate, outer);
            }
         }
         else if(frame instanceof StackedMeasuresColorFrame) {
            collectStacked((StackedMeasuresColorFrame) frame, elem, aggregate);
         }
         else if(frame instanceof MultiMeasureColorFrame) {
            collectMeasures((MultiMeasureColorFrame) frame, outer);
         }
         else if(frame instanceof CategoricalColorFrame) {
            collectValues((CategoricalColorFrame) frame, aggregate, outer);
         }
      }

      // as its legend: the measures' own frames, else the default frame
      private void collectStacked(StackedMeasuresColorFrame frame, GraphElement elem,
                                  String aggregate)
      {
         TextFrame aliases = frame.getLegendSpec().getTextFrame();

         if(frame.getFrames().isEmpty()) {
            collect(frame.getDefaultFrame(), elem, aggregate, aliases);
            return;
         }

         // a frame no var reaches has no known measure
         for(int i = 0; i < elem.getVarCount(); i++) {
            ColorFrame child = frame.getFrame(elem.getVar(i));

            if(child != null) {
               collect(child, elem, aggregate(elem.getVar(i)), aliases);
            }
         }
      }

      private void collectMeasures(MultiMeasureColorFrame frame, TextFrame outer) {
         Set<String> measures = frame.getMeasures();
         Set<String> names = new LinkedHashSet<>();
         Set<String> hiddenNames = new HashSet<>();
         Object[] values = frame.getValues();
         Object[] labels = frame.getLabels();

         // the legend's order, then any measure outside it
         for(int i = 0; i < values.length; i++) {
            String name = String.valueOf(values[i]);

            if(measures.contains(name) && names.add(name) &&
               isItemHidden(frame, values, labels, i))
            {
               hiddenNames.add(name);
            }
         }

         names.addAll(measures);

         for(String name : names) {
            add(SeriesKey.measure(name), label(frame, name, name, outer), frame.getColor(name),
                true, hiddenNames.contains(name));
         }
      }

      private void collectValues(CategoricalColorFrame frame, String aggregate,
                                 TextFrame outer)
      {
         String field = frame.getField();
         Object[] values = frame.getValues();
         Object[] labels = frame.getLabels();

         for(int i = 0; i < values.length; i++) {
            Object value = values[i];
            String text = SeriesKey.text(value);
            // a colour the render took from the palette is not an assigned one
            boolean fixed = frame.isStatic(value) && !frame.isDerived(value);
            add(SeriesKey.value(aggregate, field, text), label(frame, value, text, outer),
                frame.getColor(value), fixed, isItemHidden(frame, values, labels, i));
         }
      }

      private void add(SeriesKey key, String label, Color color, boolean fixed,
                       boolean itemHidden)
      {
         if(key != null && entries.putIfAbsent(key, new Entry(key, label, color, fixed)) == null &&
            itemHidden)
         {
            hidden.add(key);
         }
      }

      // as the legend tests an item: by its label, else its value
      private static boolean isItemHidden(VisualFrame frame, Object[] values, Object[] labels,
                                          int i)
      {
         Object label = i < labels.length && labels[i] != null ? labels[i] : values[i];
         return !frame.getLegendSpec().isVisible(label);
      }

      // the legend's alias of the value, else the value's text
      private static String label(VisualFrame frame, Object value, String text,
                                  TextFrame outer)
      {
         String alias = alias(outer, value);

         if(alias == null) {
            alias = alias(frame.getLegendSpec().getTextFrame(), value);
         }

         return alias != null ? alias : text;
      }

      private static String alias(TextFrame aliases, Object value) {
         Object alias = aliases == null ? null : aliases.getText(value);
         return alias == null || alias == value ? null : SeriesKey.text(alias);
      }

      private final boolean multiStyles;
      private final Map<SeriesKey, Entry> entries = new LinkedHashMap<>();
      private final Set<SeriesKey> hidden = new HashSet<>();
   }

   // weak, so the table keeps no cleared pair's graph alive
   private final transient WeakReference<EGraph> source;
   private final Map<SeriesKey, Entry> entries;
   // the series whose own legend item is hidden
   private final Set<SeriesKey> hidden;
   // an entry's key to the design name of its calculated aggregate
   private final Map<SeriesKey, String> designNames;
   private static final long serialVersionUID = 1L;
   private static final Logger LOG = LoggerFactory.getLogger(ChartSeriesTable.class);
}
