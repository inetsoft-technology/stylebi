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
 * Draws a rich title's info footnote onto any graphics.
 */
public class RichTitleFootnotePainter implements Painter {
   /**
    * @param altText the notes a tagged output gives the footnote as alternative text, or null.
    */
   public RichTitleFootnotePainter(ResolvedFootnote fn, String altText) {
      this(fn, altText, null);
   }

   /**
    * @param altText the notes a tagged output gives the footnote as alternative text, or null.
    * @param pen     draws the footnote's text, or null to draw it as is.
    */
   public RichTitleFootnotePainter(ResolvedFootnote fn, String altText, TextPen pen) {
      this.fn = fn;
      this.altText = altText;
      this.pen = pen;
   }

   @Override
   public void paint(Graphics g, int x, int y, int w, int h) {
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         g2.clipRect(x, y, w, h);
         float top = y;

         for(ResolvedFootnote.Line line : fn.getLines()) {
            for(ResolvedFootnote.Run run : line.runs()) {
               drawRun(g2, run, x + run.x(), top + fn.getAscent());
            }

            top += fn.getLineHeight();
         }
      }
      finally {
         g2.dispose();
      }
   }

   public ResolvedFootnote getFootnote() {
      return fn;
   }

   /**
    * @return the footnote's alternative text, or null.
    */
   public String getAltText() {
      return altText;
   }

   protected void drawRun(Graphics g, ResolvedFootnote.Run run, float x, float baseline) {
      g.setFont(run.font());
      g.setColor(run.color());

      if(pen == null) {
         Common.drawString(g, run.text(), x, baseline);
      }
      else {
         pen.draw(g, run.text(), x, baseline);
      }
   }

   @Override
   public Dimension getPreferredSize() {
      return new Dimension(fn.getWidth(), fn.getHeight());
   }

   @Override
   public boolean isScalable() {
      return true;
   }

   /**
    * Paints the footnote to a transparent image at the given scale.
    */
   public static BufferedImage toImage(ResolvedFootnote fn, int width, int height,
                                       double scale)
   {
      BufferedImage img = new BufferedImage((int) Math.ceil(width * scale),
                                            (int) Math.ceil(height * scale),
                                            BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.scale(scale, scale);
         new RichTitleFootnotePainter(fn, null).paint(g, 0, 0, width, height);
      }
      finally {
         g.dispose();
      }

      return img;
   }

   private final ResolvedFootnote fn;
   private final String altText;
   // painters are serialized with a report, a pen belongs to one output
   private final transient TextPen pen;
}
