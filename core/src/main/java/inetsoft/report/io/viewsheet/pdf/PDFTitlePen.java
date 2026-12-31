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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.PDFPrinter;
import inetsoft.report.StyleFont;
import inetsoft.report.internal.Common;
import inetsoft.report.internal.j2d.GlyphFallback;
import inetsoft.uql.viewsheet.internal.richtitle.TextPen;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.*;
import java.text.Normalizer;
import java.util.List;

import static inetsoft.report.StyleConstants.NO_BORDER;

/**
 * Draws title text on a PDF printer as text, at the width it was laid out with. Characters the
 * PDF font lacks are drawn as outlines, which are not extractable.
 */
public final class PDFTitlePen implements TextPen {
   @Override
   public void draw(Graphics g, String text, float x, float baseline) {
      if(text == null || text.isEmpty()) {
         return;
      }

      PDFPrinter printer = (PDFPrinter) g;
      Font font = g.getFont();
      // composed first, so a base letter is not parted from its accent
      text = Normalizer.normalize(text, Normalizer.Form.NFC);
      boolean bidi = Common.requiresBidi(text);
      List<GlyphFallback.Run> runs =
         GlyphFallback.runs(text, font, font, cp -> isShown(printer, font, cp));
      // the letter spacing of earlier text is still in force
      printer.emit("0 Tc");

      if(runs.stream().noneMatch(GlyphFallback.Run::fallback)) {
         drawText(printer, font, text, x, baseline, bidi);
      }
      // reordered or combined characters only draw right together
      else if(bidi || runs.stream().anyMatch(PDFTitlePen::startsWithMark)) {
         fillOutline(printer, font, text, x, baseline);
      }
      else {
         for(GlyphFallback.Run run : runs) {
            if(run.fallback()) {
               fillOutline(printer, font, run.text(), x, baseline);
            }
            else {
               drawText(printer, font, run.text(), x, baseline, false);
            }

            x += width(run.text(), font);
         }
      }

      // a shape in the same colour would be drawn inside the text object
      printer.checkTextObj(false);
   }

   private static boolean isShown(PDFPrinter printer, Font font, int cp) {
      // control characters and direction marks are never drawn
      return Character.isISOControl(cp) || cp == 0x200E || cp == 0x200F ||
         font.canDisplay(cp) && printer.showsCharacter(font, cp);
   }

   private static boolean startsWithMark(GlyphFallback.Run run) {
      return run.fallback() &&
         Character.getType(run.text().codePointAt(0)) == Character.NON_SPACING_MARK;
   }

   private static void drawText(PDFPrinter printer, Font font, String text, float x,
                                float baseline, boolean bidi)
   {
      printer.setFont(font);

      if(bidi || printer.keepsWidth(text)) {
         Common.drawString(printer, text, x, baseline);
         return;
      }

      int start = 0;

      // each word at its place in the layout, or each character of a word that does not fit
      for(String word : text.split("(?<= )")) {
         printer.setFont(font);

         if(printer.keepsWidth(word)) {
            Common.drawString(printer, word, x + width(text.substring(0, start), font), baseline);
         }
         else {
            drawCharacters(printer, font, text, start, start + word.length(), x, baseline);
         }

         start += word.length();
      }
   }

   private static void drawCharacters(PDFPrinter printer, Font font, String text, int start,
                                      int end, float x, float baseline)
   {
      for(int i = start; i < end; ) {
         int next = i + Character.charCount(text.codePointAt(i));
         // a math symbol leaves its own font set
         printer.setFont(font);
         Common.drawString(printer, text.substring(i, next),
                           x + width(text.substring(0, i), font), baseline);
         i = next;
      }
   }

   private static void fillOutline(PDFPrinter printer, Font font, String text, float x,
                                   float baseline)
   {
      Shape outline = GlyphFallback.outline(text, font, FRC);
      printer.checkTextObj(false);

      if(!outline.getBounds2D().isEmpty()) {
         printer.fill(toCubic(outline, AffineTransform.getTranslateInstance(x, baseline)));
      }

      if(font instanceof StyleFont style) {
         // the lines Common.drawString draws with text
         if((style.getStyle() & StyleFont.STRIKETHROUGH) != 0) {
            float mid = baseline - Common.getAscent(style) + Common.getHeight(style) / 2 -
               Common.getLineWidth(style.getStrikelineStyle()) / 2;
            Common.drawHLine(printer, mid, x, x + width(text, font), style.getStrikelineStyle(),
                             NO_BORDER, NO_BORDER);
         }

         if((style.getStyle() & StyleFont.UNDERLINE) != 0) {
            Common.drawHLine(printer, baseline + Common.getDescent(style), x,
                             x + width(text, font), style.getUnderlineStyle(), NO_BORDER,
                             NO_BORDER);
         }
      }
   }

   private static float width(String text, Font font) {
      return Common.stringWidth(text, font, Common.getFractionalFontMetrics(font));
   }

   // PDF has only cubic curves, and the printer writes a quadratic one distorted
   private static Shape toCubic(Shape shape, AffineTransform transform) {
      Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);
      double[] c = new double[6];

      for(PathIterator iter = shape.getPathIterator(transform); !iter.isDone(); iter.next()) {
         switch(iter.currentSegment(c)) {
         case PathIterator.SEG_MOVETO:
            path.moveTo(c[0], c[1]);
            break;
         case PathIterator.SEG_LINETO:
            path.lineTo(c[0], c[1]);
            break;
         case PathIterator.SEG_QUADTO:
            Point2D from = path.getCurrentPoint();
            path.curveTo((from.getX() + 2 * c[0]) / 3, (from.getY() + 2 * c[1]) / 3,
                         (c[2] + 2 * c[0]) / 3, (c[3] + 2 * c[1]) / 3, c[2], c[3]);
            break;
         case PathIterator.SEG_CUBICTO:
            path.curveTo(c[0], c[1], c[2], c[3], c[4], c[5]);
            break;
         default:
            path.closePath();
         }
      }

      return path;
   }

   // how the layout measures text
   private static final FontRenderContext FRC = new FontRenderContext(null, false, true);
}
