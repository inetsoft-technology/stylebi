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

import inetsoft.report.StyleFont;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.PageMarkCheck;
import inetsoft.util.Catalog;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.util.HashMap;
import java.util.Map;

/**
 * Resolves a rich title's run content and sizes its lane.
 */
public final class RichTitleResolver {
   /**
    * How far below the lane's top a lead reaches: the height of the backdrop the viewer draws
    * the way back to the dashboard on (.mini-toolbar--rich-lane .mini-toolbar-leading in
    * mini-toolbar.component.scss, GuiTool.MINI_TOOLBAR_HEIGHT_MODERN).
    */
   public static final int LEAD_HEIGHT = 26;
   // the least contrast of an accent with the track, below that of the default fills
   private static final double MIN_TRACK_CONTRAST = 1.5;

   private RichTitleResolver() {
   }

   /**
    * Resolves for a light chart.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, VSCompositeFormat titleFormat,
                                           Insets insets, int laneWidth,
                                           int minLaneHeight, int authorHeight,
                                           TextMeasurer m)
   {
      return resolve(rt, titleFormat, insets, laneWidth, minLaneHeight, authorHeight, false, m);
   }

   /**
    * @param insets the space between the lane's edges and its content box (the title border
    *               and padding), or null for none.
    * @param laneWidth the width of the content box.
    * @param authorHeight the author's lane height, or 0 or less for automatic.
    * @param dark true to resolve tones for a dark chart.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, VSCompositeFormat titleFormat,
                                           Insets insets, int laneWidth,
                                           int minLaneHeight, int authorHeight,
                                           boolean dark, TextMeasurer m)
   {
      return resolve(rt, content(rt, titleFormat, dark), insets, laneWidth, minLaneHeight,
                     authorHeight, dark, m);
   }

   /**
    * Resolves every visible run's content.
    */
   public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat,
                                                 boolean dark)
   {
      return content(rt, titleFormat, dark, SeriesColors.NONE, KeyEntries.NONE, false,
                     RunTranslator.NONE);
   }

   /**
    * Resolves every visible run's content.
    * @param series the colours the plot gives its series.
    * @param export true for a layout that leaves out info symbols.
    */
   public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat,
                                                 boolean dark, SeriesColors series,
                                                 boolean export)
   {
      return content(rt, titleFormat, dark, series, KeyEntries.NONE, export, RunTranslator.NONE);
   }

   /**
    * Resolves every visible run's content, its texts read through the translator.
    * @param series the colours the plot gives its series.
    * @param export true for a layout that leaves out info symbols.
    * @param tr the translator of the title's texts, or null for none.
    */
   public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat,
                                                 boolean dark, SeriesColors series,
                                                 boolean export, RunTranslator tr)
   {
      return content(rt, titleFormat, dark, series, KeyEntries.NONE, export, tr);
   }

   /**
    * Resolves every visible run's content, its texts read through the translator.
    * @param series the colours the plot gives its series.
    * @param keys the entries the host recorded for a key, or null for none.
    * @param export true for a layout that leaves out info symbols.
    * @param tr the translator of the title's texts, or null for none.
    */
   public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat,
                                                 boolean dark, SeriesColors series,
                                                 KeyEntries keys, boolean export,
                                                 RunTranslator tr)
   {
      return content(rt, titleFormat, dark, series, keys, export, tr, TrendPoints.NONE, null);
   }

   /**
    * Resolves every visible run's content, its texts read through the translator.
    * @param series the colours the plot gives its series.
    * @param keys the entries the host recorded for a key, or null for none.
    * @param export true for a layout that leaves out info symbols.
    * @param tr the translator of the title's texts, or null for none.
    * @param points the points of the title's trends, or null for none.
    * @param accent the colour of a bar, an icon or a trend that has none of its own, its alpha
    *               ignored, or null for the default one.
    */
   public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat,
                                                 boolean dark, SeriesColors series,
                                                 KeyEntries keys, boolean export,
                                                 RunTranslator tr, TrendPoints points,
                                                 Color accent)
   {
      KeyEntries entries = keys == null ? KeyEntries.NONE : keys;
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      Map<String, RunContent> content = new HashMap<>();
      SeriesColors colors = series == null ? SeriesColors.NONE : series;
      // a tint over a see-through colour would come out stronger than the colour
      Color shapeInk = accent == null ? ProgressRun.defaultFill(dark) :
         new Color(accent.getRed(), accent.getGreen(), accent.getBlue());

      for(TitleCell cell : rt.getCells()) {
         CellBox box = cell.getBox();
         RunHighlight boxMatch = box == null ? null : box.getMatch();
         RunColor boxFg = boxMatch != null && boxMatch.getRunForeground() != null ?
            boxMatch.getRunForeground() : box == null ? null : box.getForeground();
         Color boxColor = ink(boxFg, dark);

         if(boxMatch != null && boxMatch.getRunBackground() != null) {
            content.put(CellBox.contentKey(cell), RunContent.boxFill(
               boxMatch.getRunBackground().resolve(RunColor.Role.FILL, dark)));
         }

         Color inherited = boxColor != null ? boxColor : titleInk(titleFormat);

         for(TitleRun run : cell.getRuns()) {
            if(run.getId() == null || run.isHidden()) {
               continue;
            }

            if(run instanceof BadgeRun) {
               content.put(run.getId(), badge((BadgeRun) run, titleFormat, inherited, dark, translator));
            }
            else if(run instanceof TextRun) {
               TextRun text = (TextRun) run;
               String shown = RichTitleText.runText(text, titleFormat, translator);
               Font font = font(run, titleFormat, true);
               Color color = ink(run, inherited, dark, colors);

               if(text.isValueRun()) {
                  content.put(run.getId(), RunContent.value(
                     shown, RichTitleLocalization.translatedText(text, translator) != null ?
                        null : RichTitleText.compactText(text, titleFormat, translator), font,
                     color, floor(titleFormat)));
               }
               else {
                  ShortTexts texts = text.getShortTexts();
                  // not those of a text that was replaced or got more words
                  content.put(run.getId(), RunContent.label(
                     shown, font, color,
                     texts != null && texts.text().equals(shown) ? texts : null));
               }
            }
            else if(run instanceof KeyRun) {
               content.put(run.getId(), RunContent.key(
                  font(run, titleFormat, false),
                  ink(run, Tone.MUTED.ink(dark), dark, SeriesColors.NONE), entries,
                  Catalog.getCatalog().getString("+{0} more")));
            }
            else if(run instanceof ProgressRun) {
               content.put(run.getId(), progress((ProgressRun) run, titleFormat, shapeInk, dark));
            }
            else if(run instanceof IconRun) {
               // an unknown icon has no content
               if(((IconRun) run).getIcon() != null) {
                  content.put(run.getId(), icon((IconRun) run, titleFormat, shapeInk, dark));
               }
            }
            else if(run instanceof TrendRun) {
               // nor has a trend that would draw nothing
               if(points != null && points.isDrawable()) {
                  content.put(run.getId(), trend((TrendRun) run, titleFormat, points, shapeInk,
                                                 dark));
               }
            }
            else if(run instanceof SymbolRun) {
               SymbolRun symbol = (SymbolRun) run;
               Font font = font(run, titleFormat, false);

               if(symbol.getShape() == SymbolShape.INFO) {
                  if(!export) {
                     Color ink = ink(run, Tone.MUTED.ink(dark), dark, colors);
                     content.put(run.getId(), RunContent.info(
                        font, ink, RichTitleLocalization.tooltipText(symbol, translator),
                        RichTitleText.infoLabel(cell, run, titleFormat, translator)));
                  }
               }
               else {
                  content.put(run.getId(), RunContent.symbol(
                     symbol.direction(), font, ink(run, inherited, dark, colors)));
               }
            }
         }
      }

      return content;
   }

   /**
    * Sizes the lane around the laid-out content.
    * @param insets the space between the lane's edges and its content box, or null for none.
    * @param laneWidth the width of the content box.
    * @param authorHeight the author's lane height, or 0 or less for automatic.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, Map<String, RunContent> content,
                                           Insets insets, int laneWidth, int minLaneHeight,
                                           int authorHeight, boolean dark, TextMeasurer m)
   {
      return resolve(rt, content, insets, laneWidth, minLaneHeight, authorHeight, dark, 0, m);
   }

   /**
    * Sizes the lane around the content laid out clear of a lead at the lane's top right.
    * @param lead the width kept clear at the right end of every row that starts within
    *             LEAD_HEIGHT of the lane's top, 0 for none.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, Map<String, RunContent> content,
                                           Insets insets, int laneWidth, int minLaneHeight,
                                           int authorHeight, boolean dark, int lead,
                                           TextMeasurer m)
   {
      return resolve(rt, content, insets, laneWidth, minLaneHeight, authorHeight, dark, lead,
                     false, m);
   }

   /**
    * Sizes the lane around the content laid out clear of a lead at the lane's top right.
    * @param lead the width kept clear at the right end of every row that starts within
    *             LEAD_HEIGHT of the lane's top, 0 for none.
    * @param wholeValues true to never show part of a value in a Fill cell either, as in an Auto
    *                    cell that is cut.
    */
   public static ResolvedRichTitle resolve(RichTitle rt, Map<String, RunContent> content,
                                           Insets insets, int laneWidth, int minLaneHeight,
                                           int authorHeight, boolean dark, int lead,
                                           boolean wholeValues, TextMeasurer m)
   {
      int top = insets == null ? 0 : insets.top;
      // from the content's top, which a lane taller than its content only moves down; the
      // first row always, since the way back centres on a first row taller than it
      int reach = Math.max(1, LEAD_HEIGHT - top);
      int right = insets == null ? 0 : insets.right;
      ResolvedRichTitle resolved =
         RichTitleLayout.layout(rt, content, laneWidth, m, dark, lead, reach, right,
                                wholeValues);
      int bottom = insets == null ? 0 : insets.bottom;

      if(authorHeight > 0) {
         resolved.setLaneHeight(authorHeight);
         resolved.setOffsetY(0);
      }
      else {
         int ch = resolved.getContentHeight();
         int lane = Math.max(ch + top + bottom, minLaneHeight);
         resolved.setLaneHeight(lane);
         resolved.setOffsetY((lane - top - bottom - ch) / 2);
      }

      int below = resolved.getLaneHeight() - top - resolved.getOffsetY();

      if(clips(resolved, laneWidth + right, below)) {
         resolved.setShortened(true);
      }

      return resolved;
   }

   /**
    * @param right how far right of the content box's left edge the lane still shows.
    * @param bottom how far below the content's top the lane still shows.
    * @return true if a line reaches past the lane's right edge, or a cell or the lane cuts
    *         its baseline.
    */
   private static boolean clips(ResolvedRichTitle resolved, int right, int bottom) {
      for(ResolvedCell cell : resolved.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            if(line.getRuns().isEmpty()) {
               continue;
            }

            int baseline = line.getTop() + line.getAscent();

            if(cell.getX() + line.getX() + line.getWidth() > right || baseline < 0 ||
               baseline > cell.getHeight() || cell.getY() + baseline > bottom)
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * @return the smallest size a value run is drawn at: the title font, at least 10 pixels
    * before the font scale.
    */
   static float floor(VSCompositeFormat titleFormat) {
      Font font = titleFormat == null ? null : titleFormat.getFont();

      if(font == null) {
         return 11;
      }

      // the browser draws whole pixels
      return (float) Math.ceil(Math.max(font.getSize2D(), 10 * titleFormat.getRScaleFont()));
   }

   /**
    * @return the colour a run draws when neither it nor its cell box sets one.
    */
   public static Color titleInk(VSCompositeFormat titleFormat) {
      Color color = titleFormat == null ? null : titleFormat.getForeground();
      return color == null ? Color.BLACK : color;
   }

   private static RunContent badge(BadgeRun run, VSCompositeFormat titleFormat, Color inherited,
                                   boolean dark, RunTranslator tr)
   {
      RunHighlight match = run.getMatch();
      RunColor bg = match != null && match.getRunBackground() != null ?
         match.getRunBackground() : run.getBackground();
      RunColor fg = match != null && match.getRunForeground() != null ?
         match.getRunForeground() : run.getForeground();
      Color fill = bg == null ? Tone.NEUTRAL.fill(dark) : bg.resolve(RunColor.Role.FILL, dark);
      Color ink = ink(fg, dark);

      if(ink == null) {
         if(bg == null) {
            ink = Tone.NEUTRAL.ink(dark);
         }
         else if(bg.getTone() != null) {
            ink = bg.getTone().ink(dark);
         }
         else {
            ink = inherited;
         }
      }

      String text = RichTitleText.runText(run, titleFormat, tr);
      String word = RichTitleLocalization.stateWord(run, tr);

      if(word != null) {
         text = text == null || text.isEmpty() ? word : text + " " + word;
      }

      return RunContent.badge(text, font(run, titleFormat, true), ink, fill,
                              run.leadingDirection());
   }

   // the box's and the title's ink never colour a bar
   private static RunContent progress(ProgressRun run, VSCompositeFormat titleFormat,
                                      Color accent, boolean dark)
   {
      RunColor track = run.getTrack();
      Color trackColor = track == null ? null : track.resolve(RunColor.Role.FILL, dark);

      if(trackColor == null) {
         trackColor = Tone.MUTED.fill(dark);
      }

      Color fill = ink(run, accentOn(trackColor, accent, dark), dark, SeriesColors.NONE);
      float scale = scale(titleFormat);
      int fixed = run.isFill() ? 0 : scaled(run.getBarWidth(), scale, 1);
      int min = run.isFill() ? scaled(ProgressRun.FILL_MIN_WIDTH, scale, 1) : fixed;
      int height = scaled(run.getBarHeight(), scale, ProgressRun.MIN_HEIGHT);
      ProgressBar bar = new ProgressBar(fixed, min, height, trackColor, run.fraction());
      return RunContent.progress(font(run, titleFormat, false), fill, bar);
   }

   // the accent, or the default fill where the accent would be lost on the track
   private static Color accentOn(Color track, Color accent, boolean dark) {
      Color usual = ProgressRun.defaultFill(dark);
      double contrast = PageMarkCheck.contrast(accent, track);
      return contrast >= MIN_TRACK_CONTRAST ||
         contrast >= PageMarkCheck.contrast(usual, track) ? accent : usual;
   }

   // the box's and the title's ink never colour an icon or a trend
   private static RunContent icon(IconRun run, VSCompositeFormat titleFormat, Color inherited,
                                  boolean dark)
   {
      Color ink = ink(run, inherited, dark, SeriesColors.NONE);
      return RunContent.icon(font(run, titleFormat, false), ink, IconGlyph.of(
         run.getIcon(), scaled(run.getSize(), scale(titleFormat), 1), run.isCircle(), ink, dark));
   }

   private static RunContent trend(TrendRun run, VSCompositeFormat titleFormat,
                                   TrendPoints points, Color inherited, boolean dark)
   {
      Color ink = ink(run, inherited, dark, SeriesColors.NONE);
      float scale = scale(titleFormat);
      int fixed = run.isFill() ? 0 : scaled(run.getWidth(), scale, 1);
      int min = run.isFill() ? scaled(TrendRun.FILL_MIN_WIDTH, scale, 1) : fixed;
      return RunContent.trend(font(run, titleFormat, false), ink, new TrendSpec(
         points, run.getType(), run.isEndDot(), fixed, min,
         scaled(run.getHeight(), scale, 1), scale));
   }

   private static float scale(VSCompositeFormat titleFormat) {
      return titleFormat == null ? 1 : titleFormat.getRScaleFont();
   }

   private static int scaled(int px, float scale, int least) {
      return Math.max(least, Math.round(px * scale));
   }

   private static Color ink(TitleRun run, Color inherited, boolean dark, SeriesColors series) {
      RunHighlight match = run.getMatch();
      RunColor fg = match != null && match.getRunForeground() != null ?
         match.getRunForeground() : run.getForeground();
      Color color = ink(fg, dark);

      if(color == null && fg != null && fg.getSeries() != null) {
         color = series.colorOf(fg.getSeries());
      }

      return color == null ? inherited : color;
   }

   private static Color ink(RunColor color, boolean dark) {
      return color == null ? null : color.resolve(RunColor.Role.INK, dark);
   }

   // a symbol ignores the rule's font
   static Font font(TitleRun run, VSCompositeFormat titleFormat, boolean useRule) {
      RunHighlight match = useRule ? run.getMatch() : null;
      Font font = match != null && match.getFont() != null ? match.getFont() : run.getFont();

      if(font != null && titleFormat != null) {
         float scale = titleFormat.getRScaleFont();

         if(scale != 1) {
            font = font.deriveFont(font.getSize2D() * scale);
         }
      }

      if(font == null && titleFormat != null) {
         font = titleFormat.getFont();
      }

      if(font == null) {
         font = new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.BOLD, 11);
      }

      return font;
   }
}
