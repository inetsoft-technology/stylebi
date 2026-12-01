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
package inetsoft.graph.guide.legend;

import inetsoft.graph.BoundedVisualizable;
import inetsoft.graph.aesthetic.LinearColorFrame;
import inetsoft.graph.internal.GTool;

import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;

/**
 * Color Legend band.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class ColorLegendBand extends BoundedVisualizable {
   /**
    * Contructor.
    * @param frame is the VisualFrame content legend informations.
    */
   public ColorLegendBand(LinearColorFrame frame) {
      this.colorFrame = frame;
   }

   /**
    * Paint the visual object on the graphics.
    * @param g the graphic.
    */
   @Override
   public void paint(Graphics2D g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Point2D pos = getPosition();
      double width = getSize().getWidth();
      double height = getSize().getHeight();
      Object[] values = colorFrame.getValues();
      boolean reversed = values.length != 0 && values[0] instanceof Comparable
         && ((Comparable) values[0]).compareTo(values[values.length - 1]) > 0;

      // each column on whole pixels, so neighbours on a half pixel don't blend lighter
      if(crisp) {
         g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
      }

      for(int i = 0; i < width; i++) {
         double ratio = (double) i / width;
         Color color = colorFrame.getColor(reversed ? (1 - ratio) : ratio);
         color = GTool.getColor(color, alpha);
         g2.setColor(color);
         g2.fill(new Rectangle2D.Double(
            pos.getX() + i, pos.getY() - TOP_PADDING, 1, height));
      }

      g2.dispose();
   }

   /**
    * Get preferred width.
    * @return preferred width.
    */
   @Override
   protected double getPreferredWidth0() {
      return BAND_PREF_WIDTH;
   }

   /**
    * Get preferred height.
    * @return preferred height.
    */
   @Override
   protected double getPreferredHeight0() {
      return getBandHeight();
   }

   /**
    * Get the min width.
    * @return min width.
    */
   @Override
   protected double getMinWidth0() {
      return BAND_MIN_WIDTH;
   }

   /**
    * Get the min height.
    * @return min height.
    */
   @Override
   protected double getMinHeight0() {
      return getBandHeight();
   }

   /**
    * Get the max width of band.
    * @return max width.
    */
   public double getMaxWidth() {
      return BAND_MAX_WIDTH;
   }

   /**
    * Get the max height of band.
    * @return max height.
    */
   public double getMaxHeight() {
      return getBandHeight();
   }

   /**
    * Set the color alpha of band.
    * @param alpha the color alpha.
    */
   void setAlpha(double alpha) {
      this.alpha = alpha;
   }

   /**
    * Set whether the band paints its columns without antialiasing.
    * @param crisp true to paint each column on whole pixels.
    */
   void setCrisp(boolean crisp) {
      this.crisp = crisp;
   }

   private double getBandHeight() {
      return colorFrame.getLegendSpec().getSymbolSize() + SYMBOL_SIZE_HEIGHT_OFFSET;
   }

   private static final int TOP_PADDING = 5;
   // Derived from original fixed height (18) minus default symbol size (12), so the
   // default appearance is preserved when symbol size has not been customized.
   private static final int SYMBOL_SIZE_HEIGHT_OFFSET = 6;
   private static final double BAND_MIN_WIDTH = 50;
   private static final double BAND_PREF_WIDTH = 80;
   private static final double BAND_MAX_WIDTH = 200;
   private final LinearColorFrame colorFrame;
   private double alpha = 1;
   private boolean crisp;
}
