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

import inetsoft.graph.aesthetic.*;

import java.awt.*;
import java.awt.geom.Point2D;

/**
 * This class renders a line legend item.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class LineLegendItem extends LegendItem {
   /**
    * Create a legend item.
    * @param label the text label.
    * @param value the value of this label.
    * @param frame the frame to get aesthetic attribute.
    */
   public LineLegendItem(Object label, Object value, VisualFrame frame) {
      super(label, value, frame);
   }

   /**
    * Paint the symbol at the specified location.
    * @param x is the symbol position x.
    * @param y is the symbol position y.
    */
   @Override
   protected void paintSymbol(Graphics2D g, double x, double y) {
      paintLine(g, x, y + getSymbolSize() / 2.0, LINESYMBOL_WIDTH);
   }

   /**
    * Paint the line scaled in length only, so its width and dashes stay the legend's.
    * @param x is the symbol position x.
    * @param y is the symbol position y.
    * @param scale the swatch size over the symbol size.
    */
   @Override
   public void paintKeySymbol(Graphics2D g, double x, double y, double scale) {
      paintLine(g, x, y + getKeySymbolSize() * scale / 2, LINESYMBOL_WIDTH * scale);
   }

   /**
    * Get the default symbol size, as the legend's line is the same length at any size.
    */
   @Override
   public int getKeySymbolSize() {
      return DEFAULT_SYMBOL_SIZE;
   }

   // the line from (x, y), length long
   private void paintLine(Graphics2D g, double x, double y, double length) {
      LineFrame frame = (LineFrame) getVisualFrame();
      GLine gline = frame.getLine(getValue());
      Point2D start = new Point2D.Double(x, y);
      Point2D end = new Point2D.Double(x + length, y);
      double size = gline.getLineWidth();
      Shape shape = gline.getShape(start, end, size, size, gline, gline);
      Color lineColor = getSymbolColor();

      gline.paint(g, start, end, lineColor, lineColor, shape);
   }
}
