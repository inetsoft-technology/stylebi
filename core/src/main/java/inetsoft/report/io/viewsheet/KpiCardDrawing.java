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
package inetsoft.report.io.viewsheet;

import inetsoft.report.io.excel.SheetMaxRowsException;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardBox;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.util.CancelledException;
import inetsoft.util.LockRestoreException;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.CancellationException;

/**
 * What an export draws for one KPI card, worked out before anything is drawn.
 *
 * @param box      a copy of the card at the size it is drawn at.
 * @param info     the info of the copy.
 * @param geometry the places and colours of the frame's parts.
 * @param frame    draws the fill, the stripes and the border over the whole box.
 * @param title    the card's pieces, or null for none.
 * @param insets   the space from the card's edges to the pieces: border, stripe, padding.
 * @param alt      the sentence read for the card, or null.
 */
public record KpiCardDrawing(TextVSAssembly box, TextVSAssemblyInfo info, KpiCardBox geometry,
                             KpiCardPainter frame, ResolvedRichTitle title, Insets insets,
                             String alt)
{
   /**
    * Check whether an export draws a text as a card. It writes any other as text.
    */
   public static boolean isDrawn(TextVSAssembly text) {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      return info.isCard() && info.isRichTitleActive();
   }

   /**
    * Work out a card at its own pixel size, whatever size it is scaled to on the screen.
    * @param vars the values of the parameters inside the card's texts.
    */
   static KpiCardDrawing of(TextVSAssembly card, VariableTable vars) {
      return of(card, card.getPixelSize(), vars);
   }

   /**
    * Work out a card at another size, e.g. that of a print layout.
    */
   public static KpiCardDrawing of(TextVSAssembly card, Dimension size, VariableTable vars) {
      TextVSAssembly copy = copy(card, size, vars);
      return of(copy, getInfo(copy).getRichTitleContext().dark);
   }

   /**
    * Work out a card for a page that shows nothing behind it: its fill is opaque, and the ink is
    * the one that can be read on that fill.
    */
   public static KpiCardDrawing opaque(TextVSAssembly card, VariableTable vars) {
      TextVSAssembly copy = copy(card, card.getPixelSize(), vars);
      TextVSAssemblyInfo info = getInfo(copy);
      VizContext look = info.getRichTitleContext();
      VSCompositeFormat format = info.getFormat();
      Color surface = VSObjectChromeDefaults.cardBackground(look);
      Color fill = format.getBackground();
      boolean filled = fill != null && fill.getAlpha() > 0;

      if(filled || info.getKpiCard().isTinted()) {
         setFill(format, filled ? VSObjectChromeDefaults.flattenOver(fill, surface) : surface);
      }

      Color shown = info.getCardBox(info.getCardSize(), look.dark).fill();
      // a page without a fill of its own is white
      boolean dark = shown != null && shown.getAlpha() > 0 && PageMarkCheck.isDark(shown);

      if(dark != look.dark) {
         format.getDefaultFormat().setForegroundValue(VSOutputChromeDefaults.valueForegroundValue(
            VizContext.of(dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT)));
      }

      return of(copy, dark);
   }

   private static KpiCardDrawing of(TextVSAssembly copy, boolean dark) {
      TextVSAssemblyInfo info = getInfo(copy);
      KpiCardBox box = info.getCardBox(info.getCardSize(), dark);
      return new KpiCardDrawing(
         copy, info, box, new KpiCardPainter(box, info.getFormat()),
         info.resolveCardTitle(dark, true), box.contentInsets(), info.getSpokenTitle());
   }

   private static TextVSAssembly copy(TextVSAssembly card, Dimension size, VariableTable vars) {
      TextVSAssembly copy = (TextVSAssembly) card.clone();
      TextVSAssemblyInfo info = getInfo(copy);
      info.setPixelSize(new Dimension(size));
      // clears the size on a scaled screen as well
      info.setLayoutSize(null);
      info.setTextParameters(vars);
      return copy;
   }

   private static void setFill(VSCompositeFormat format, Color fill) {
      VSFormat user = format.getUserDefinedFormat();
      user.setBackgroundValue(String.format("#%06x", fill.getRGB() & 0xFFFFFF));
      user.setBackground(fill);
      user.setAlphaValue(100);
      user.setAlpha(100);
   }

   private static TextVSAssemblyInfo getInfo(TextVSAssembly card) {
      return (TextVSAssemblyInfo) card.getVSAssemblyInfo();
   }

   /**
    * Get a painter that draws the whole card, its pieces included.
    */
   public KpiCardPainter painter() {
      return frame.withTitle(title, insets, alt);
   }

   /**
    * Paint the whole card to a transparent image.
    * @param scale the pixels of the image per pixel of the card.
    */
   public BufferedImage toImage(double scale) {
      Dimension size = info.getPixelSize();
      BufferedImage img = new BufferedImage(Math.max(1, (int) Math.ceil(size.width * scale)),
                                            Math.max(1, (int) Math.ceil(size.height * scale)),
                                            BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.scale(scale, scale);
         painter().paint(g, 0, 0, size.width, size.height);
      }
      finally {
         g.dispose();
      }

      return img;
   }

   /**
    * Rethrow what ends an export: a cancel, a stopped script, a row limit, a table that failed to
    * load, or data that is lost or not ready. Any other failure costs only the card.
    */
   public static void rethrowStop(Exception failure) {
      Throwable cause = failure;

      for(int depth = 0; cause != null && depth < 16; cause = cause.getCause(), depth++) {
         if(cause instanceof LockRestoreException || cause instanceof ConfirmException ||
            cause instanceof CancellationException || cause instanceof SheetMaxRowsException)
         {
            throw (RuntimeException) cause;
         }
      }

      TableLoadException.rethrow(failure);
      DataUnavailable.rethrow(failure);
      ScriptTimeoutGuard.rethrowStop(failure);
      CancelledException cancel = CancelledException.find(failure);

      if(cancel != null) {
         throw cancel;
      }
   }
}
