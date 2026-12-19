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
import inetsoft.graph.LegendSpec;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.uql.viewsheet.internal.richtitle.KeyEntries;
import inetsoft.uql.viewsheet.internal.richtitle.KeyEntry;

import java.lang.ref.WeakReference;
import java.util.*;

/**
 * The colour legend's items of a built graph, in the order of one top-legend row.
 */
public final class ChartKeyTable implements KeyEntries {
   private ChartKeyTable(EGraph source, List<KeyEntry> entries, int total, int entryGap) {
      this.source = new WeakReference<>(source);
      this.entries = List.copyOf(entries);
      this.total = total;
      this.entryGap = entryGap;
   }

   /**
    * Build the table of a graph.
    * @param graph the built graph.
    * @param entryGap the gap between entries.
    */
   public static ChartKeyTable of(EGraph graph, int entryGap) {
      return of(graph, entryGap, Collections.emptyMap());
   }

   /**
    * Build the table of a graph, painting a frame's swatches from another spec.
    * @param graph the built graph.
    * @param entryGap the gap between entries.
    * @param symbolSpecs the spec to paint from, by key frame identity.
    */
   public static ChartKeyTable of(EGraph graph, int entryGap,
                                  Map<VisualFrame, LegendSpec> symbolSpecs)
   {
      List<KeyEntry> entries = new ArrayList<>();
      int total = 0;

      for(VisualFrame frame : graph == null ? new VisualFrame[0] : graph.getKeyFrames()) {
         boolean key = frame != null && isKeyFrame(graph, frame);
         Legend legend = key ? Legend.createLegend(frame, graph) : null;
         LegendSpec symbolSpec = key ? symbolSpecs.get(frame) : null;

         for(LegendItem item : legend == null ? List.<LegendItem>of() : legend.getRowItems()) {
            if(entries.size() < MAX_ENTRIES) {
               if(symbolSpec != null) {
                  item.setKeySymbolSpec(symbolSpec);
               }

               entries.add(new KeyEntry(item.getLabel(), new LegendKeySwatch(item)));
            }

            total++;
         }
      }

      return new ChartKeyTable(graph, entries, total, entryGap);
   }

   // a colour legend, or a shape, line or texture legend the colour legend is merged into
   static boolean isKeyFrame(EGraph graph, VisualFrame frame) {
      if(!(frame instanceof CategoricalFrame || frame instanceof StackedMeasuresFrame) ||
         frame instanceof SizeFrame)
      {
         return false;
      }

      if(frame instanceof ColorFrame) {
         return true;
      }

      return (frame instanceof ShapeFrame || frame instanceof LineFrame ||
         frame instanceof TextureFrame) && isMerged(graph, frame);
   }

   // as EGraph merges a colour frame into a legend of its field
   private static boolean isMerged(EGraph graph, VisualFrame frame) {
      String id = frame.getShareId();

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);

         for(VisualFrame frame0 : elem.getVisualFrames()) {
            VisualFrame held = keyGuide(frame0);

            if(held == null || held instanceof ColorFrame || !held.isKeyVisible() ||
               !elem.supportsFrame(held) || !Objects.equals(id, held.getShareId()))
            {
               continue;
            }

            VisualFrame shared = keyGuide(elem.getSharedColorFrame(held));

            if(shared != null && Objects.equals(id, shared.getShareId())) {
               return true;
            }
         }
      }

      return false;
   }

   // the part of a composite the key reads
   private static VisualFrame keyGuide(VisualFrame frame) {
      while(frame instanceof CompositeVisualFrame composite) {
         frame = composite.getKeyGuideFrame();
      }

      return frame;
   }

   /**
    * @return true if the table was built from the graph.
    */
   public boolean isFrom(EGraph graph) {
      return graph != null && source.get() == graph;
   }

   @Override
   public List<KeyEntry> entries() {
      return entries;
   }

   @Override
   public int total() {
      return total;
   }

   @Override
   public int entryGap() {
      return entryGap;
   }

   @Override
   public boolean equals(Object obj) {
      return obj == this || obj instanceof ChartKeyTable table && total == table.total &&
         entryGap == table.entryGap && entries.equals(table.entries);
   }

   @Override
   public int hashCode() {
      return Objects.hash(entries, total, entryGap);
   }

   static final int MAX_ENTRIES = 30;
   // weak, so the table keeps no cleared pair's graph alive
   private final WeakReference<EGraph> source;
   private final List<KeyEntry> entries;
   private final int total;
   private final int entryGap;
}
