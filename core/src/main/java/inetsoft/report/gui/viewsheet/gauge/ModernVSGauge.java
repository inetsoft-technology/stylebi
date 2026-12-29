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
package inetsoft.report.gui.viewsheet.gauge;

import inetsoft.report.StyleFont;
import inetsoft.report.internal.Common;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.GaugeVSAssemblyInfo;
import inetsoft.util.graphics.SVGSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Base class of the modern gauge faces. A modern face draws itself in code, in the face's design
 * coordinates scaled to the assembly's size, instead of compositing SVG panel, needle and label
 * art. The same drawing feeds the image, SVG and export paths, so what the viewer shows is what
 * exports. Colours come from {@link ModernGaugeStyle}.
 *
 * A subclass implements only {@link #paintFace(Graphics2D, Face)}.
 */
public abstract class ModernVSGauge extends VSGauge {
   /**
    * The degrade ladder of a modern face by rendered width in pixels: 3 shows everything, 2 drops
    * the scale labels and caption, 1 keeps the mark and the number, 0 keeps only the number.
    */
   static int ladder(double renderedWidth) {
      if(renderedWidth >= 200) {
         return 3;
      }

      if(renderedWidth >= 140) {
         return 2;
      }

      return renderedWidth >= 100 ? 1 : 0;
   }

   @Override
   public BufferedImage getContentImage() {
      adjust();
      int w = Math.max(1, contentSize.width);
      int h = Math.max(1, contentSize.height);
      BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_4BYTE_ABGR);
      Graphics2D g = image.createGraphics();

      try {
         if(isDrawbg()) {
            drawBackground(g);
         }

         paintScaled(g);
      }
      catch(Exception e) {
         LOG.error(e.getMessage(), e);
      }
      finally {
         g.dispose();
      }

      return image;
   }

   @Override
   public Graphics2D getContentSvg(boolean isShadow) {
      adjust();
      GaugeVSAssemblyInfo info = getGaugeAssemblyInfo();
      Graphics2D g = null;

      try {
         Color bg = isDrawbg() ? getBackground() : null;
         g = SVGSupport.getInstance().getSVGGraphics(
            getConvertURLString(VSGauge.class.getResource(panelPath)), new Dimension(contentSize),
            isShadow, bg, scale, info.getFormat().getRoundCorner());
         paintScaled(g);
      }
      catch(Exception e) {
         LOG.error(e.getMessage(), e);
      }

      return g;
   }

   /**
    * Paint the face into a graphics whose origin is the content's top-left, scaling the design
    * coordinates to the pixel size. Does nothing for an unusable number range.
    */
   private void paintScaled(Graphics2D g) {
      GaugeVSAssemblyInfo info = getGaugeAssemblyInfo();

      if(!(info.getMax() > info.getMin())) {
         return;
      }

      RenderingHints hints = new RenderingHints(null);
      hints.put(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      hints.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      hints.put(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      g.setRenderingHints(hints);
      g.scale(scale, scale);
      paintFace(g, new Face(info, ModernGaugeStyle.of(info), contentSize.width, valueFmt,
                            labelFmt));
   }

   /**
    * Paint the face in design coordinates (0,0 to defaultSize).
    */
   protected abstract void paintFace(Graphics2D g, Face face);

   /** The design width of the face. */
   protected final double designWidth() {
      return defaultSize.width;
   }

   /** The design height of the face. */
   protected final double designHeight() {
      return defaultSize.height;
   }

   /**
    * Draw text centred on x with the given baseline, shrinking the font until it fits maxWidth.
    */
   protected static void drawFitted(Graphics2D g, String text, double cx, double baseline,
                                    int fontSize, int style, Color color, double maxWidth)
   {
      if(text == null || text.isEmpty()) {
         return;
      }

      Font font = new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, style, fontSize);
      FontMetrics fm = Common.getFontMetrics(font);

      while(fm.stringWidth(text) > maxWidth && font.getSize() > 6) {
         font = font.deriveFont((float) (font.getSize() - 1));
         fm = Common.getFontMetrics(font);
      }

      g.setFont(font);
      g.setColor(color);
      Common.drawString(g, text, (float) (cx - fm.stringWidth(text) / 2.0), (float) baseline);
   }

   /**
    * Draw text with its left edge at x (anchor left) or its right edge at x (anchor right).
    */
   protected static void drawAnchored(Graphics2D g, String text, double x, double baseline,
                                      int fontSize, int style, Color color, boolean right)
   {
      if(text == null || text.isEmpty()) {
         return;
      }

      Font font = new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, style, fontSize);
      FontMetrics fm = Common.getFontMetrics(font);
      g.setFont(font);
      g.setColor(color);
      double left = right ? x - fm.stringWidth(text) : x;
      Common.drawString(g, text, (float) left, (float) baseline);
   }

   /**
    * Draw the caption: the authored text in the authored colour and font, else the scale-label
    * colour and a small plain default font. Centred on x, or with its left edge on x when
    * {@code left}; shrunk to fit maxWidth. Nothing is drawn when there is no caption or the face
    * is too small for one.
    */
   protected static void drawCaption(Graphics2D g, Face f, double x, double baseline,
                                     double maxWidth, boolean left, int defaultSize)
   {
      if(f.captionText == null || f.ladder < 1) {
         return;
      }

      Font font = f.captionFont != null ? f.captionFont.deriveFont(
         f.captionFont.getSize() > 0 ? (float) f.captionFont.getSize() : defaultSize) :
         new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.PLAIN, defaultSize);
      FontMetrics fm = Common.getFontMetrics(font);

      while(fm.stringWidth(f.captionText) > maxWidth && font.getSize() > 6) {
         font = font.deriveFont((float) (font.getSize() - 1));
         fm = Common.getFontMetrics(font);
      }

      g.setFont(font);
      g.setColor(f.captionColor);
      double start = left ? x : x - fm.stringWidth(f.captionText) / 2.0;
      Common.drawString(g, f.captionText, (float) start, (float) baseline);
   }

   /**
    * Draw the end marker: a card-coloured dot with a text-coloured ring, centred on the end of the
    * value. The same marker on every modern face (arc, ring and progress bar).
    */
   protected static void drawMarker(Graphics2D g, Face f, double cx, double cy, double diameter) {
      java.awt.geom.Ellipse2D shape = new java.awt.geom.Ellipse2D.Double(
         cx - diameter / 2, cy - diameter / 2, diameter, diameter);
      g.setColor(f.style.card);
      g.fill(shape);
      g.setStroke(new BasicStroke(2.4f));
      g.setColor(f.textColor);
      g.draw(shape);
   }

   /** The values a face needs, resolved once per paint. */
   protected final class Face {
      Face(GaugeVSAssemblyInfo info, ModernGaugeStyle style, int renderedWidth,
           VSCompositeFormat valueFmt, VSCompositeFormat labelFmt)
      {
         this.info = info;
         this.style = style;
         // the Format pane (or format.css) text colour applies to the value text and the scale
         // labels; the track and the marker ring follow it. The value font and size stay the
         // face's own bold, fitted default.
         Color authoredText = ModernGaugeStyle.authoredForeground(valueFmt);
         this.textColor = authoredText != null ? authoredText : style.ink;
         Color authoredScale = ModernGaugeStyle.authoredForeground(labelFmt);
         this.scaleColor = authoredScale != null ? authoredScale :
            ModernGaugeStyle.mix(textColor, style.card, 0.45);
         this.track = ModernGaugeStyle.alpha(textColor, style.dark ? 0.14 : 0.12);
         this.min = info.getMin();
         this.max = info.getMax();
         this.value = DefaultFullVSGauge.getTotalValue(info);
         double r = (value - min) / (max - min);
         this.rate = Double.isNaN(r) ? 0 : Math.max(0, Math.min(1, r));
         this.ranges = info.getRanges() == null ? new double[0] : info.getRanges();
         this.colors = info.getRangeRenderColors();
         this.gradient = info.isRangeGradient();
         this.explicitColor = info.getValueFillColor();
         this.valueColor = ModernGaugeStyle.resolveValueColor(
            explicitColor, value, ranges, colors, style.accent);
         this.ladder = ModernVSGauge.ladder(renderedWidth);
         this.valueText = DefaultFullVSGauge.formatTotalValue(info);
         this.captionText = info.getCaption();
         Color authoredCaption = info.getCaptionColor();
         this.captionColor = authoredCaption != null ? authoredCaption : scaleColor;
         this.captionFont = parseFont(info.getCaptionFont());
      }

      private Font parseFont(String str) {
         if(str == null) {
            return null;
         }

         // "Family-STYLE-size"; a size of 0 keeps the face's default caption size
         int last = str.lastIndexOf('-');
         int prev = last > 0 ? str.lastIndexOf('-', last - 1) : -1;

         try {
            if(prev <= 0) {
               return null;
            }

            String style = str.substring(prev + 1, last).toUpperCase();
            int size = Math.max(0, Integer.parseInt(str.substring(last + 1).trim()));
            int flags = (style.contains("BOLD") ? Font.BOLD : 0) |
               (style.contains("ITALIC") ? Font.ITALIC : 0);
            return new StyleFont(str.substring(0, prev), flags, size);
         }
         catch(Exception e) {
            LOG.debug("Invalid caption font: {}", str, e);
            return null;
         }
      }

      /** The paint of the value mark between two points, honouring the gradient option. */
      Paint valuePaint(java.awt.geom.Point2D from, java.awt.geom.Point2D to) {
         if(!gradient || from.distance(to) < 1) {
            return valueColor;
         }

         Color[] stops = style.gradientStops(explicitColor, min, value, ranges, colors,
                                             style.accent);
         float[] fractions = stops.length == 3 ?
            new float[] { 0f, 0.5f, 1f } : new float[] { 0f, 1f };

         return new LinearGradientPaint(from, to, fractions, stops,
                                        MultipleGradientPaint.CycleMethod.NO_CYCLE);
      }

      final GaugeVSAssemblyInfo info;
      final ModernGaugeStyle style;
      /** The value text colour, also the marker ring and the basis of the track. */
      final Color textColor;
      /** The scale label colour. */
      final Color scaleColor;
      /** The unfilled track colour: the text colour at low alpha. */
      final Color track;
      final double min;
      final double max;
      final double value;
      /** The value as a fraction of the scale, clamped to 0..1. */
      final double rate;
      final double[] ranges;
      final Color[] colors;
      final boolean gradient;
      final Color explicitColor;
      final Color valueColor;
      final int ladder;
      final String valueText;
      /** The caption text, or null for none. */
      final String captionText;
      /** The caption colour: the authored colour, else the scale label colour. */
      final Color captionColor;
      /** The authored caption font, or null for the face's default. */
      final Font captionFont;
   }

   private static final Logger LOG = LoggerFactory.getLogger(ModernVSGauge.class);
}
