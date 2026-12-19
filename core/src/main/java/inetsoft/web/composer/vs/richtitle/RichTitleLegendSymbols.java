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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.graph.LegendSpec;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.report.composition.graph.ChartKeyLegends;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.web.graph.model.dialog.LegendFormatDialogModel;

import java.util.*;

/**
 * Reads and writes the symbol settings of the legends a title's legend draws from.
 */
public final class RichTitleLegendSymbols {
   private RichTitleLegendSymbols() {
   }

   /**
    * Find the descriptors the refs name, as Legend Properties finds them.
    * @return the descriptors that resolve, once each, in ref order.
    */
   public static List<LegendDescriptor> descriptors(VSChartInfo cinfo, LegendsDescriptor legends,
                                                    List<RichTitleLegendRef> refs)
   {
      List<LegendDescriptor> result = new ArrayList<>();

      for(RichTitleLegendRef ref : refs == null ? List.<RichTitleLegendRef>of() : refs) {
         LegendDescriptor descriptor = resolve(cinfo, legends, ref);

         if(descriptor != null && !containsSame(result, descriptor)) {
            result.add(descriptor);
         }
      }

      return result;
   }

   /**
    * @return the legends that resolve against the stored descriptor and the first one's stored
    * symbol size, or null if none resolves.
    */
   public static RichTitleLegendSymbolsModel model(ChartVSAssemblyInfo info,
                                                   List<ChartKeyLegends.Source> sources)
   {
      ChartDescriptor desc = info.getChartDescriptor();
      VSChartInfo cinfo = info.getVSChartInfo();

      if(desc == null || cinfo == null || sources == null) {
         return null;
      }

      Set<RichTitleLegendRef> refs = new LinkedHashSet<>();
      LegendDescriptor first = null;
      LegendDescriptor shaped = null;
      boolean shapeVisible = false;
      boolean dotVisible = false;
      VizContext ctx = VizContext.of(info);

      for(ChartKeyLegends.Source source : sources) {
         RichTitleLegendRef ref = RichTitleLegendRef.of(source.ref());
         LegendDescriptor descriptor = resolve(cinfo, desc.getLegendsDescriptor(), ref);

         if(descriptor != null) {
            refs.add(ref);
            first = first == null ? descriptor : first;

            if(offersShape(ref, ctx)) {
               shapeVisible = true;
               shaped = shaped == null ? descriptor : shaped;
            }

            dotVisible = dotVisible || offersDot(ref, ctx);
         }
      }

      if(first == null) {
         return null;
      }

      RichTitleLegendSymbolsModel model = new RichTitleLegendSymbolsModel();
      model.setLegends(new ArrayList<>(refs));
      model.setSymbolSize(first.getSymbolSize());
      model.setShapeVisible(shapeVisible);
      model.setDotVisible(dotVisible);

      if(shaped != null) {
         model.setSymbolRoundCorners(shaped.isSymbolRoundCorners());
         model.setSymbolDot(shaped.isSymbolDot());
      }

      return model;
   }

   /**
    * Find every descriptor an edit is written to: the ones the refs name, then the colour
    * legends.
    */
   public static List<LegendDescriptor> targets(VSChartInfo cinfo, LegendsDescriptor legends,
                                                List<RichTitleLegendRef> refs)
   {
      List<LegendDescriptor> result = descriptors(cinfo, legends, refs);

      for(LegendDescriptor descriptor :
         GraphUtil.getLegendDescriptors(cinfo, legends, ChartArea.COLOR_LEGEND))
      {
         if(!containsSame(result, descriptor)) {
            result.add(descriptor);
         }
      }

      return result;
   }

   /**
    * Copy the spec of each edited legend's frame with the edits set, without a shape.
    * @return the specs by frame identity.
    */
   public static Map<VisualFrame, LegendSpec> previewSpecs(List<ChartKeyLegends.Source> sources,
                                                           RichTitleLegendSymbolEdits edits)
   {
      return previewSpecs(sources, edits, null);
   }

   /**
    * Copy the spec of each edited legend's frame with the edits set.
    * @param ctx the chart's context, which says which legends offer Shape.
    * @return the specs by frame identity.
    */
   public static Map<VisualFrame, LegendSpec> previewSpecs(List<ChartKeyLegends.Source> sources,
                                                           RichTitleLegendSymbolEdits edits,
                                                           VizContext ctx)
   {
      Map<VisualFrame, LegendSpec> specs = new IdentityHashMap<>();

      if(edits == null || edits.isEmpty() || sources == null) {
         return specs;
      }

      List<RichTitleLegendRef> refs = edits.getLegends() == null ? List.of() : edits.getLegends();

      for(ChartKeyLegends.Source source : sources) {
         RichTitleLegendRef ref = RichTitleLegendRef.of(source.ref());

         if(refs.contains(ref)) {
            LegendSpec spec = source.frame().getLegendSpec().clone();

            if(edits.getSymbolSize() != null) {
               spec.setSymbolSize(edits.getSymbolSize());
            }

            if(edits.getSymbolRoundCorners() != null && offersShape(ref, ctx)) {
               spec.setSymbolRoundCorners(edits.getSymbolRoundCorners());
            }

            if(edits.getSymbolDot() != null && offersDot(ref, ctx)) {
               spec.setSymbolDot(edits.getSymbolDot());
            }

            specs.put(source.frame(), spec);
         }
      }

      return specs;
   }

   /**
    * Write the edited values to the design descriptor's legends and the runtime one's.
    */
   public static void apply(ChartVSAssemblyInfo info, RichTitleLegendSymbolEdits edits) {
      VSChartInfo cinfo = info.getVSChartInfo();

      if(edits == null || edits.isEmpty() || cinfo == null) {
         return;
      }

      VizContext ctx = VizContext.of(info);

      for(ChartDescriptor desc : new ChartDescriptor[] { info.getChartDescriptor(),
                                                         info.getRTChartDescriptor() })
      {
         if(desc != null) {
            LegendsDescriptor legends = desc.getLegendsDescriptor();

            if(edits.getSymbolSize() != null) {
               for(LegendDescriptor descriptor : targets(cinfo, legends, edits.getLegends())) {
                  descriptor.setSymbolSize(edits.getSymbolSize());
               }
            }

            for(RichTitleLegendRef ref :
               edits.getLegends() == null ? List.<RichTitleLegendRef>of() : edits.getLegends())
            {
               LegendDescriptor descriptor = resolve(cinfo, legends, ref);

               if(descriptor == null) {
                  continue;
               }

               if(edits.getSymbolRoundCorners() != null && offersShape(ref, ctx)) {
                  descriptor.setSymbolRoundCorners(edits.getSymbolRoundCorners());
               }

               if(edits.getSymbolDot() != null && offersDot(ref, ctx)) {
                  descriptor.setSymbolDot(edits.getSymbolDot());
               }
            }
         }
      }
   }

   private static boolean offersShape(RichTitleLegendRef ref, VizContext ctx) {
      return ctx != null &&
         LegendFormatDialogModel.isSymbolShapeVisible(ref.getType(), ref.isDimension(), ctx);
   }

   private static boolean offersDot(RichTitleLegendRef ref, VizContext ctx) {
      return ctx != null &&
         LegendFormatDialogModel.isSymbolDotVisible(ref.getType(), ref.isDimension(), ctx);
   }

   private static LegendDescriptor resolve(VSChartInfo cinfo, LegendsDescriptor legends,
                                           RichTitleLegendRef ref)
   {
      return GraphUtil.getLegendDescriptor(cinfo, legends, ref.getField(), ref.getTargets(),
                                           ref.getType(), ref.isNode());
   }

   private static boolean containsSame(List<LegendDescriptor> list, LegendDescriptor descriptor) {
      return list.stream().anyMatch(item -> item == descriptor);
   }
}
