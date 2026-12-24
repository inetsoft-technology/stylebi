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
import inetsoft.uql.viewsheet.graph.VSMapInfo;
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
 * and a dark contour draws it in reverse. Any other dark chart draws Teal and Amber, seeded or
 * picked, with their dark stops, so that the high values are the bright ones. The stored frame stays
 * as it is; only the render clone is changed or replaced.
 */
public final class DivergingRamps {
   private DivergingRamps() {
   }

   /**
    * The frame to draw for a render clone of a colour frame: an auto-diverging Teal in place of
    * an unflagged seeded Teal on a marked chart, otherwise the frame itself.
    *
    * @param frame    a clone, never the stored frame; a dark chart changes its stops.
    * @param darkRamp whether the chart draws the dark stops, from drawsDarkRamp.
    */
   public static VisualFrame substitute(VisualFrame frame, VisualFrameWrapper wrapper,
                                        VizContext ctx, boolean darkRamp)
   {
      if(ctx == null || !ctx.modern) {
         return frame;
      }

      if(darkRamp && frame instanceof HouseSequentialColorFrame) {
         ((HouseSequentialColorFrame) frame).setDark(true);
      }

      return isSeededTeal(frame, wrapper) ?
         AutoDivergingColorFrame.from((TealColorFrame) frame) : frame;
   }

   /**
    * Whether a chart draws Teal and Amber with their dark stops: a dark mark and no light surface
    * painted by the chart under its marks. A map on web map tiles doesn't either: Google's are
    * always light, and a Mapbox style is unknown. A contour never does; it has drawsDarkDirection.
    *
    * @param size the graph size for the web map test, or null to show no size message.
    */
   public static boolean drawsDarkRamp(ChartInfo info, ChartDescriptor desc,
                                       VSCompositeFormat card, VizContext ctx, Dimension size)
   {
      if(ctx == null || !ctx.dark || info == null || GraphTypes.isContour(info.getChartType())) {
         return false;
      }

      // isFacet of a map is that of its last draw, and true before the first; on a facet the tiles
      // are not drawn, so without this a first draw would miss them. X/Y dimensions still count
      if(info instanceof VSMapInfo && desc != null && desc.getPlotDescriptor().isWebMap()) {
         info = ((VSMapInfo) info).clone();
         info.setFacet(false);
      }

      Color surface = markSurface(info, desc, card, ctx, size);
      // a map always has a land colour, so one without a surface draws on web map tiles
      return surface == null ? !GraphTypes.isGeo(info.getChartType()) :
         PageMarkCheck.isDark(surface);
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
    * its own and the contour follows the mark.
    *
    * @param size the graph size for the web map test, or null to show no size message.
    */
   public static Color contourSurface(ChartInfo info, ChartDescriptor desc,
                                      VSCompositeFormat card, VizContext ctx, Dimension size)
   {
      return markSurface(info, desc, card, ctx, size);
   }

   /**
    * The opaque surface a chart paints under its marks, or null when it paints none of its own and
    * the marks follow the chart's mark. A map paints its land, unless it draws on web map tiles.
    * Any other chart paints the plot background, else an author's or the CSS's card background;
    * the default card tint is not one.
    */
   private static Color markSurface(ChartInfo info, ChartDescriptor desc,
                                    VSCompositeFormat card, VizContext ctx, Dimension size)
   {
      if(info == null || desc == null || ctx == null) {
         return null;
      }

      PlotDescriptor plot = desc.getPlotDescriptor();

      if(GraphTypes.isGeo(info.getChartType())) {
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

   // exact class, so a subclass or another ramp never diverges, and neither does an author's pick.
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
