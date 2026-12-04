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
package inetsoft.graph;

import inetsoft.graph.guide.VMeasureTitle;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.guide.axis.GridLine;
import inetsoft.graph.visual.*;

import java.util.Collections;
import java.util.Set;

public class GraphPaintContextImpl implements GraphPaintContext {
   public GraphPaintContextImpl(boolean paintLegends,
                                boolean paintTitles,
                                boolean paintAxes,
                                boolean paintVOVisuals,
                                boolean paintBackground)
   {
      this(paintLegends, paintTitles, paintAxes, paintVOVisuals, paintBackground, false);
   }

   public GraphPaintContextImpl(boolean paintLegends,
                                boolean paintTitles,
                                boolean paintAxes,
                                boolean paintVOVisuals,
                                boolean paintBackground,
                                boolean classicPaint)
   {
      this(paintLegends, paintTitles, paintAxes, paintVOVisuals, paintBackground, classicPaint,
           Collections.emptySet());
   }

   private GraphPaintContextImpl(boolean paintLegends,
                                 boolean paintTitles,
                                 boolean paintAxes,
                                 boolean paintVOVisuals,
                                 boolean paintBackground,
                                 boolean classicPaint,
                                 Set<Axis> joinAxes)
   {
      this.classicPaint = classicPaint;
      this.paintLegends = paintLegends;
      this.paintTitles = paintTitles;
      this.paintAxes = paintAxes;
      this.paintVOVisuals = paintVOVisuals;
      this.paintBackground = paintBackground;
      this.joinAxes = joinAxes;
   }

   /**
    * @inheritDoc
    */
   @Override
   public boolean paintBackground() {
      return paintBackground;
   }

   /**
    * @inheritDoc
    */
   @Override
   public boolean paintLegends() {
      return paintLegends;
   }

   /**
    * @inheritDoc
    */
   @Override
   public boolean paintTitles() {
      return paintTitles;
   }

   /**
    * The rule of the classic look, as before the tile bleed guards of the modern look. (Bug #82505)
    */
   private boolean paintClassicVisual(Visualizable visual) {
      if(visual instanceof GridLine) {
         return paintAxes || ((GridLine) visual).getAxis() == null;
      }
      else if(visual instanceof Axis) {
         return paintAxes;
      }
      else if(!paintVOVisuals && !(visual instanceof FormVO && !((FormVO) visual).isInPlot()) &&
              (visual instanceof VisualObject || visual instanceof VOText ||
               visual instanceof VMeasureTitle))
      {
         return false;
      }

      return true;
   }

   /**
    * @inheritDoc
    */
   @Override
   public boolean paintVisual(Visualizable visual) {
      // an axis where stacked panels meet is part of the plot
      if(visual instanceof Axis && joinAxes.contains(visual)) {
         return true;
      }

      if(classicPaint) {
         return paintClassicVisual(visual);
      }

      if(visual instanceof Axis) {
         return paintAxes;
      }
      else if(!paintVOVisuals) {
         // GraphVO is a facet sub-graph container — allow it so axis tiles can show
         // sub-graph axis labels and backgrounds.
         if(visual instanceof ElementVO && !(visual instanceof GraphVO)) {
            return false;
         }
         // Data labels and measure titles can sit at the plot boundary and bleed into
         // adjacent axis tiles via sub-pixel antialiasing.
         if(visual instanceof VOText || visual instanceof VMeasureTitle) {
            return false;
         }
         // In-plot forms (reference lines, bands) can also overlap the boundary.
         // Out-of-plot forms live in the axis/title area and must be allowed through.
         if(visual instanceof FormVO && ((FormVO) visual).isInPlot()) {
            return false;
         }
      }

      return true;
   }

   public static class Builder {
      public Builder paintLegends(boolean paintLegends) {
         this.paintLegends = paintLegends;
         return this;
      }

      public Builder paintTitles(boolean paintTitles) {
         this.paintTitles = paintTitles;
         return this;
      }

      public Builder paintAxes(boolean paintAxes) {
         this.paintAxes = paintAxes;
         return this;
      }

      public Builder paintVOVisuals(boolean paintVOVisuals) {
         this.paintVOVisuals = paintVOVisuals;
         return this;
      }

      public Builder paintBackground(boolean paintBackground) {
         this.paintBackground = paintBackground;
         return this;
      }

      /**
       * Paint the visuals by the classic rule (no tile bleed guards of the modern look).
       */
      public Builder classicPaint(boolean classicPaint) {
         this.classicPaint = classicPaint;
         return this;
      }

      /**
       * Axes painted even with the axes off, such as where stacked panels meet.
       */
      public Builder paintJoinAxes(Set<Axis> joinAxes) {
         this.joinAxes = joinAxes;
         return this;
      }

      public GraphPaintContextImpl build() {
         return new GraphPaintContextImpl(paintLegends, paintTitles, paintAxes,
                                          paintVOVisuals, paintBackground, classicPaint,
                                          joinAxes);
      }

      private boolean paintLegends = true;
      private boolean paintTitles = true;
      private boolean paintAxes = true;
      private boolean paintVOVisuals = true;
      private boolean paintBackground = true;
      private boolean classicPaint = false;
      private Set<Axis> joinAxes = Collections.emptySet();
   }

   private final boolean paintLegends;
   private final boolean paintTitles;
   private final boolean paintAxes;
   private final boolean paintVOVisuals;
   private final boolean paintBackground;
   private final boolean classicPaint;
   private final Set<Axis> joinAxes;
}
