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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.Painter;
import inetsoft.report.internal.Common;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Draws a resolved rich title onto any graphics.
 */
public class RichTitlePainter implements Painter {
   public RichTitlePainter(ResolvedRichTitle rt) {
      this.rt = rt;
   }

   @Override
   public void paint(Graphics g, int x, int y, int w, int h) {
      int top = y + rt.getOffsetY();

      for(ResolvedCell cell : rt.getCells()) {
         int cx = x + cell.getX();
         int cy = top + cell.getY();
         Graphics2D g2 = (Graphics2D) g.create();

         try {
            g2.clipRect(cx, cy, cell.getWidth(), cell.getHeight());
            fillBox(g2, cell, cx, cy);

            for(ResolvedLine line : cell.getLines()) {
               for(ResolvedRun run : line.getRuns()) {
                  drawRun(g2, run, cx + line.getX() + run.getX(),
                          cy + line.getTop() + run.getTop() + run.getAscent());
               }
            }
         }
         finally {
            g2.dispose();
         }
      }
   }

   private void fillBox(Graphics2D g2, ResolvedCell cell, int cx, int cy) {
      if(cell.getBackgroundColor() == null) {
         return;
      }

      int arc = Math.min(2 * cell.getRadius(), Math.min(cell.getBoxWidth(), cell.getBoxHeight()));
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setColor(cell.getBackgroundColor());
      g2.fillRoundRect(cx + cell.getBoxX(), cy + cell.getBoxY(), cell.getBoxWidth(),
                       cell.getBoxHeight(), arc, arc);
   }

   protected void drawRun(Graphics g, ResolvedRun run, float x, float baseline) {
      g.setFont(run.getAwtFont());
      g.setColor(run.getAwtColor());
      Common.drawString(g, run.getText(), x, baseline);
   }

   @Override
   public Dimension getPreferredSize() {
      return new Dimension(rt.getWidth(), rt.getOffsetY() + rt.getContentHeight());
   }

   @Override
   public boolean isScalable() {
      return true;
   }

   /**
    * Paints the title to a transparent image at the given scale.
    */
   public static BufferedImage toImage(ResolvedRichTitle rt, int width, int height,
                                       double scale)
   {
      BufferedImage img = new BufferedImage((int) Math.ceil(width * scale),
                                            (int) Math.ceil(height * scale),
                                            BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.scale(scale, scale);
         new RichTitlePainter(rt).paint(g, 0, 0, width, height);
      }
      finally {
         g.dispose();
      }

      return img;
   }

   private final ResolvedRichTitle rt;
}
