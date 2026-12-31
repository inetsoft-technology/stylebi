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
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/**
 * Draws a resolved rich title onto any graphics.
 */
public class RichTitlePainter implements Painter {
   public RichTitlePainter(ResolvedRichTitle rt) {
      this(rt, null);
   }

   /**
    * @param altText the sentence a tagged output gives the title as alternative text, or null.
    */
   public RichTitlePainter(ResolvedRichTitle rt, String altText) {
      this(rt, altText, null);
   }

   /**
    * @param altText the sentence a tagged output gives the title as alternative text, or null.
    * @param pen     draws the title's text, or null to draw it as is.
    */
   public RichTitlePainter(ResolvedRichTitle rt, String altText, TextPen pen) {
      this.rt = rt;
      this.altText = altText;
      this.pen = pen;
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
                  float rx = cx + line.getX() + run.getX();
                  float ry = cy + line.getTop() + run.getTop();

                  if("symbol".equals(run.getKind())) {
                     if(isSymbolShown(cell, line)) {
                        fillSymbol(g2, run, rx, ry);
                     }
                  }
                  else if("badge".equals(run.getKind())) {
                     drawBadge(g2, run, rx, ry);
                  }
                  else if("key".equals(run.getKind())) {
                     drawKey(g2, run, rx, ry);
                  }
                  else if("progress".equals(run.getKind())) {
                     drawProgress(g2, run, rx, ry);
                  }
                  else if(run.getShapes() != null) {
                     fillShapes(g2, run, rx, ry);
                  }
                  else {
                     drawRun(g2, run, rx, ry + run.getAscent());
                  }
               }
            }
         }
         finally {
            g2.dispose();
         }
      }
   }

   /**
    * Check whether the symbols of a line are drawn, for an output that leaves out a cut text.
    */
   protected boolean isSymbolShown(ResolvedCell cell, ResolvedLine line) {
      return true;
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

   private void fillSymbol(Graphics2D g2, ResolvedRun run, float x, float top) {
      Shape outline = run.getShape() == null ? null : run.getShape().outline();

      if(outline == null) {
         return;
      }

      AffineTransform at = AffineTransform.getTranslateInstance(x, top);
      at.scale(run.getWidth() / 10.0, run.getWidth() / 10.0);
      fillAntialiased(g2, at.createTransformedShape(outline), run.getAwtColor());
   }

   // an icon's or a trend's paths, in the run's box
   private void fillShapes(Graphics2D g2, ResolvedRun run, float x, float top) {
      AffineTransform at = AffineTransform.getTranslateInstance(x, top);

      for(ResolvedShape shape : run.getShapes()) {
         fillAntialiased(g2, at.createTransformedShape(shape.shape()), shape.color());
      }
   }

   private void fillAntialiased(Graphics2D g2, Shape shape, Color color) {
      // a badge may have no fill
      if(color == null) {
         return;
      }

      Object hint = g2.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
      Paint paint = g2.getPaint();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setColor(color);
      g2.fill(shape);
      g2.setPaint(paint);
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                          hint == null ? RenderingHints.VALUE_ANTIALIAS_DEFAULT : hint);
   }

   private void drawBadge(Graphics2D g2, ResolvedRun run, float x, float top) {
      ResolvedBadge badge = run.getBadge();
      float arc = Math.min(2 * badge.getRadius(), Math.min(run.getWidth(), run.getHeight()));
      fillAntialiased(g2, new RoundRectangle2D.Float(x, top, run.getWidth(), run.getHeight(),
                                                     arc, arc), badge.getAwtFill());

      ResolvedRun symbol = badge.getSymbol();

      if(symbol != null) {
         fillSymbol(g2, symbol, x + symbol.getX(), top + symbol.getTop());
      }

      drawRun(g2, run, x + badge.getTextX(), top + badge.getTextTop() + run.getAscent());
   }

   private void drawKey(Graphics2D g2, ResolvedRun run, float x, float top) {
      float baseline = top + run.getAscent();

      for(ResolvedKeyEntry entry : run.getEntries()) {
         KeySwatch swatch = entry.getKeySwatch();

         if(swatch != null) {
            Graphics2D sg = (Graphics2D) g2.create();

            try {
               swatch.paint(sg, Math.round(x + entry.getSwatchX()),
                            Math.round(top + entry.getSwatchTop()), entry.getSwatchHeight());
            }
            finally {
               sg.dispose();
            }
         }

         drawString(g2, run, entry.getLabel(), x + entry.getTextX(), baseline + entry.getTop());
      }

      if(run.getMore() != null) {
         Integer moreTop = run.getMoreTop();
         drawString(g2, run, run.getMore(), x + run.getMoreX(),
                    baseline + (moreTop == null ? 0 : moreTop));
      }
   }

   // the round-ended track, then the fill as its own round-ended bar from the track's left
   private void drawProgress(Graphics2D g2, ResolvedRun run, float x, float top) {
      int w = run.getWidth();
      int h = run.getHeight();
      float trackArc = Math.min(w, h);
      Shape track = new RoundRectangle2D.Float(x, top, w, h, trackArc, trackArc);

      if(run.getAwtTrack() != null) {
         fillAntialiased(g2, track, run.getAwtTrack());
      }

      Integer fill = run.getFillWidth();

      if(fill != null && fill > 0) {
         float arc = Math.min(fill, h);
         Shape bar = new RoundRectangle2D.Float(x, top, fill, h, arc, arc);

         // a fill narrower than the bar is tall would poke out of the track's round end
         if(fill < h) {
            Area inside = new Area(bar);
            inside.intersect(new Area(track));
            bar = inside;
         }

         fillAntialiased(g2, bar, run.getAwtColor());
      }
   }

   private void drawString(Graphics g, ResolvedRun run, String text, float x, float baseline) {
      g.setFont(run.getAwtFont());
      g.setColor(run.getAwtColor());
      if(pen == null) {
         Common.drawString(g, text, x, baseline);
      }
      else {
         pen.draw(g, text, x, baseline);
      }
   }

   public ResolvedRichTitle getTitle() {
      return rt;
   }

   /**
    * @return the title's alternative text, or null.
    */
   public String getAltText() {
      return altText;
   }

   protected void drawRun(Graphics g, ResolvedRun run, float x, float baseline) {
      drawString(g, run, run.getText(), x, baseline);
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
   private final String altText;
   // painters are serialized with a report, a pen belongs to one output
   private final transient TextPen pen;
}
