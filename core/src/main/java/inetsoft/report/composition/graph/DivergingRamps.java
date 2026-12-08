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
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.ChartInfo;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.PlotDescriptor;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.VisualFrameWrapper;
import inetsoft.uql.viewsheet.internal.PageMarkCheck;
import inetsoft.uql.viewsheet.internal.VSChartPaletteDefaults;
import inetsoft.uql.viewsheet.internal.VSObjectChromeDefaults;
import inetsoft.uql.viewsheet.internal.VizContext;

import java.awt.Color;
import java.awt.Dimension;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A marked chart draws its seeded Teal as a ramp that turns diverging when its data crosses zero,
 * and a dark contour draws it in reverse. The stored frame stays the seeded Teal; only the render
 * clone is replaced.
 */
public final class DivergingRamps {
   private DivergingRamps() {
   }

   /**
    * The frame to draw for a render clone of a colour frame: an auto-diverging Teal in place of
    * an unflagged seeded Teal on a marked chart, otherwise the frame itself.
    */
   public static VisualFrame substitute(VisualFrame frame, VisualFrameWrapper wrapper,
                                        VizContext ctx)
   {
      if(ctx == null || !ctx.modern || !isSeededTeal(frame, wrapper)) {
         return frame;
      }

      return AutoDivergingColorFrame.from((TealColorFrame) frame);
   }

   /**
    * Whether a chart-level ramp is the seeded Teal that a dark contour draws in reverse.
    */
   public static boolean followsMarkDirection(VisualFrameWrapper wrapper) {
      // the same rule as the writers of darkDirection
      return VSChartPaletteDefaults.isSeededTeal(wrapper) &&
         ((LinearColorFrameWrapper) wrapper).isDarkDirection();
   }

   /**
    * Whether a contour draws its Teal in reverse: a dark mark, a contour, a seeded Teal with the
    * dark direction, and no light surface painted by the chart under it.
    *
    * @param surface the surface from contourSurface, or null to follow the mark.
    */
   public static boolean drawsDarkDirection(VisualFrameWrapper wrapper, int chartType,
                                            VizContext ctx, Color surface)
   {
      return ctx != null && ctx.dark && GraphTypes.isContour(chartType) &&
         followsMarkDirection(wrapper) && (surface == null || PageMarkCheck.isDark(surface));
   }

   /**
    * The opaque surface a contour chart paints under its contour, or null when it paints none of
    * its own and the contour follows the mark. A contour map paints its land, unless it draws on
    * web map tiles. A scatter contour paints the plot background, else an author's or the CSS's
    * card background; the default card tint is not one.
    *
    * @param size the graph size for the web map test, or null to show no size message.
    */
   public static Color contourSurface(ChartInfo info, ChartDescriptor desc,
                                      VSCompositeFormat card, VizContext ctx, Dimension size)
   {
      if(info == null || desc == null || ctx == null) {
         return null;
      }

      PlotDescriptor plot = desc.getPlotDescriptor();

      if(GraphTypes.isMapContour(info.getChartType())) {
         if(MapGenerator.isWebMap(info, desc, size)) {
            return null;
         }

         return VSObjectChromeDefaults.flattenOver(GraphUtil.getMapEmptyColor(plot),
                                                   VSObjectChromeDefaults.cardComposite(ctx));
      }

      Color cardBg = card != null && card.isAuthorBackground() ? card.getBackground() : null;
      cardBg = VSObjectChromeDefaults.flattenOver(cardBg,
                                                  VSObjectChromeDefaults.pageBackground(ctx));
      Color plotBg = plot == null ? null : plot.getBackground();
      plotBg = VSObjectChromeDefaults.flattenOver(
         plotBg, cardBg != null ? cardBg : VSObjectChromeDefaults.cardComposite(ctx));
      return plotBg != null ? plotBg : cardBg;
   }

   // exact class, so a subclass or another ramp draws as stored; an author's pick draws as picked.
   // substitute's own rule: it reads a render clone, whose aesthetic-ref wrapper may be null
   private static boolean isSeededTeal(VisualFrame frame, VisualFrameWrapper wrapper) {
      if(frame == null || frame.getClass() != TealColorFrame.class) {
         return false;
      }

      return !(wrapper instanceof LinearColorFrameWrapper &&
         ((LinearColorFrameWrapper) wrapper).isAuthorRamp());
   }

   /**
    * The fields whose auto-diverging frame draws the diverging ramp, among each element's colour
    * frame and each relation element's node colour frame.
    */
   public static Set<String> drawnFields(EGraph graph) {
      Set<String> fields = new LinkedHashSet<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         GraphElement elem = graph.getElement(i);
         collect(elem.getColorFrame(), fields);

         if(elem instanceof RelationElement) {
            collect(((RelationElement) elem).getNodeColorFrame(), fields);
         }
      }

      return fields;
   }

   // highlight and brushing wrap the ramp in a composite
   private static void collect(VisualFrame frame, Set<String> fields) {
      if(frame instanceof CompositeColorFrame) {
         CompositeColorFrame composite = (CompositeColorFrame) frame;

         for(int i = 0; i < composite.getFrameCount(); i++) {
            collect(composite.getFrame(i), fields);
         }
      }
      else if(frame instanceof AutoDivergingColorFrame &&
         ((AutoDivergingColorFrame) frame).isDiverging() && frame.getField() != null)
      {
         fields.add(frame.getField());
      }
   }
}
