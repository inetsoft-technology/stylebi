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
package inetsoft.uql.viewsheet.internal;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.uql.asset.AssemblyRef;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.awt.Insets;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

/**
 * Fits, measures and reads the rich title of a host in the lane the host gives it.
 */
final class RichTitleLane {
   private RichTitleLane() {
   }

   /**
    * @return the title fitted at the lane width, or null unless the rich title is active.
    */
   static ResolvedRichTitle resolve(RichTitleAssemblyInfo host, int laneWidth, boolean dark,
                                    boolean export, int lead)
   {
      if(!host.isRichTitleActive()) {
         return null;
      }

      int author = host.getRichTitleSetHeight();
      VSCompositeFormat titleFormat = host.getRichTitleFormat();
      RichTitle rt = host.getDrawnRichTitle(dark);
      Insets insets = host.getRichTitleInsets();
      int minHeight = host.getRichTitleMinHeight();
      Map<String, RunContent> content = RichTitleResolver.content(
         rt, titleFormat, dark, host.getSeriesColors(), host.getKeyEntries(), export,
         host.getRunTranslator(), host.getTrendPoints(), host.getRichTitleAccent(dark));

      return host.getRichTitleCache().get(
         rt, content, insets, laneWidth, minHeight, author, dark, lead,
         () -> RichTitleResolver.resolve(rt, content, insets, laneWidth, minHeight, author,
                                         dark, lead, host.isRichTitleValueWhole(),
                                         TextMeasurer.common()));
   }

   /**
    * @return the title border, as the browser draws it, plus the title padding.
    */
   static Insets insets(RichTitleAssemblyInfo host) {
      Insets tp = host instanceof TitledVSAssemblyInfo titled ? titled.getTitlePadding() : null;
      Insets border = VSCSSUtil.getBorderWidths(host.getRichTitleFormat());

      if(tp == null) {
         return border;
      }

      return new Insets(tp.top + border.top, tp.left + border.left,
                        tp.bottom + border.bottom, tp.right + border.right);
   }

   /**
    * @param plain the title height when the rich title doesn't set it, read only then.
    * @return the title height when the host is drawn at a given width.
    */
   static int height(RichTitleAssemblyInfo host, int objectWidth, boolean export, int lead,
                     IntSupplier plain)
   {
      return !host.isRichTitleAutoHeight() ? plain.getAsInt() :
         host.resolveRichTitle(host.getRichTitleLaneWidth(objectWidth),
                               host.getRichTitleContext().dark, export, lead).getLaneHeight();
   }

   /**
    * @param plain the title height when the rich title doesn't set it, read only then.
    * @return the title height when the lane's content box has a given width.
    */
   static int heightAtLane(RichTitleAssemblyInfo host, int laneWidth, boolean export,
                           IntSupplier plain)
   {
      return !host.isRichTitleAutoHeight() ? plain.getAsInt() :
         host.resolveRichTitle(laneWidth, host.getRichTitleContext().dark, export)
            .getLaneHeight();
   }

   /**
    * @return a version of the host's rich title as one line of text.
    */
   static String flatText(RichTitleAssemblyInfo host, RichTitle rich) {
      return RichTitleText.flatten(rich, host.getRichTitleFormat(), host.getRunTranslator());
   }

   /**
    * @return what a screen reader says for a version of the host's rich title.
    */
   static String spoken(RichTitleAssemblyInfo host, RichTitle rich) {
      return RichTitleSpeech.sentence(rich, host.getRichTitleFormat(), host.getRunTranslator(),
                                      host.getKeyEntries(), host.getTrendPoints());
   }

   /**
    * @return the title as the running script reads it.
    */
   static String scriptText(RichTitleAssemblyInfo host) {
      RichTitle rich = scriptTitle(host);

      if(rich != null && rich.getRun(RichTitleLocalization.TITLE_RUN_ID) instanceof TextRun run) {
         if(run.getValue().getRuntimeValue(true) == null) {
            return null;
         }

         return RichTitleText.runText(run, host.getRichTitleFormat(), host.getRunTranslator());
      }

      return oneLine(host, rich);
   }

   /**
    * @return what a screen reader says for the title as the running script reads it.
    */
   static String scriptSpoken(RichTitleAssemblyInfo host) {
      RichTitle rich = scriptTitle(host);
      return host.isRichTitleActive() ? spoken(host, rich) : oneLine(host, rich);
   }

   // the rich title without what stronger scripts made of the values the script changes
   private static RichTitle scriptTitle(RichTitleAssemblyInfo host) {
      RichTitle rich = host.getRichTitle();
      return rich == null ? null : rich.scriptTitle();
   }

   private static String oneLine(RichTitleAssemblyInfo host, RichTitle rich) {
      if(rich != null) {
         return flatText(host, rich);
      }

      return host instanceof TitledVSAssemblyInfo titled ? titled.getTitle() : null;
   }

   /**
    * Adds the assemblies the thresholds of a title's rules read.
    */
   static void dependeds(RichTitle rich, Viewsheet vs, Set<AssemblyRef> set) {
      for(TitleRun run : rich.getRuns()) {
         VSUtil.getHighlightDependeds(run.getHighlightGroup(), set, vs);
      }

      for(TitleCell cell : rich.getCells()) {
         if(cell.getBox() != null) {
            VSUtil.getHighlightDependeds(cell.getBox().getHighlightGroup(), set, vs);
         }
      }
   }
}
