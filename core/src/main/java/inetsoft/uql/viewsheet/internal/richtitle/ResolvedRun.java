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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.report.StyleFont;

import java.awt.Color;
import java.awt.Font;
import java.io.Serializable;
import java.util.List;

/**
 * A positioned run of text, a symbol box or a badge pill; x and top are relative to its
 * line.
 */
public final class ResolvedRun implements Serializable {
   /**
    * A text run.
    */
   public ResolvedRun(String text, Font font, Color color, int x, int top, int width,
                      int height, int ascent)
   {
      this(RunKind.TEXT, text, font, color, x, top, width, height, ascent, null, null, null,
           null);
   }

   private ResolvedRun(RunKind kind, String text, Font font, Color color, int x, int top,
                       int width, int height, int ascent, SymbolShape shape,
                       ResolvedBadge badge, String tooltip, String label)
   {
      this.tooltip = tooltip;
      this.label = label;
      this.kind = kind;
      this.text = text;
      this.font = font;
      this.color = color;
      this.x = x;
      this.top = top;
      this.width = width;
      this.height = height;
      this.ascent = ascent;
      this.shape = shape;
      this.badge = badge;
   }

   /**
    * A symbol in a square box of the size.
    */
   public static ResolvedRun symbol(SymbolShape shape, Font font, Color ink, int x, int top,
                                    int size)
   {
      return new ResolvedRun(RunKind.SYMBOL, "", font, ink, x, top, size, size, 0, shape, null, null,
                             null);
   }

   /**
    * An info symbol with its tooltip and the text it is about.
    */
   public static ResolvedRun info(SymbolShape shape, Font font, Color ink, int x, int top,
                                  int size, String tooltip, String label)
   {
      return new ResolvedRun(RunKind.SYMBOL, "", font, ink, x, top, size, size, 0, shape, null,
                             tooltip, label);
   }

   /**
    * A badge; the box is the pill and the ascent is its text's.
    */
   public static ResolvedRun badge(String text, Font font, Color ink, int x, int top,
                                   int width, int height, int ascent, ResolvedBadge badge)
   {
      return new ResolvedRun(RunKind.BADGE, text, font, ink, x, top, width, height, ascent,
                             null, badge, null, null);
   }

   /**
    * A key; x, tops and the more text's x are in its own box.
    */
   public static ResolvedRun key(Font font, Color color, int x, int top, int width, int height,
                                 int ascent, List<ResolvedKeyEntry> entries, String more,
                                 int moreX)
   {
      return key(font, color, x, top, width, height, ascent, entries, more, moreX, 0, 1);
   }

   /**
    * A key on one or two lines; the more text sits at moreTop in its box.
    */
   public static ResolvedRun key(Font font, Color color, int x, int top, int width, int height,
                                 int ascent, List<ResolvedKeyEntry> entries, String more,
                                 int moreX, int moreTop, int lines)
   {
      ResolvedRun run = new ResolvedRun(RunKind.KEY, "", font, color, x, top, width, height,
                                        ascent, null, null, null, null);
      run.entries = entries;
      run.more = more;
      run.moreX = more == null ? null : moreX;
      run.moreTop = more == null || moreTop <= 0 ? null : moreTop;
      run.keyLines = lines;
      return run;
   }

   /**
    * A progress bar; the box is the track, the fill starts at its left.
    * @param fill the fill colour.
    * @param fillWidth the fill's width, kept within the track.
    */
   public static ResolvedRun progress(Font font, Color fill, int x, int top, int width,
                                      int height, Color track, int fillWidth)
   {
      ResolvedRun run = new ResolvedRun(RunKind.PROGRESS, "", font, fill, x, top, width, height,
                                        0, null, null, null, null);
      run.track = track;
      run.fillWidth = Math.max(0, Math.min(width, fillWidth));
      return run;
   }

   /**
    * An icon in a square box of the size.
    * @param shapes the filled paths in the box, in drawing order.
    */
   public static ResolvedRun icon(Font font, Color ink, int x, int top, int size,
                                  List<ResolvedShape> shapes)
   {
      return shapes(RunKind.ICON, font, ink, x, top, size, size, shapes);
   }

   /**
    * A trend.
    * @param shapes the filled paths in the box, in drawing order.
    */
   public static ResolvedRun trend(Font font, Color ink, int x, int top, int width, int height,
                                   List<ResolvedShape> shapes)
   {
      return shapes(RunKind.TREND, font, ink, x, top, width, height, shapes);
   }

   private static ResolvedRun shapes(RunKind kind, Font font, Color ink, int x, int top,
                                     int width, int height, List<ResolvedShape> shapes)
   {
      ResolvedRun run = new ResolvedRun(kind, "", font, ink, x, top, width, height, 0, null,
                                        null, null, null);
      run.shapes = List.copyOf(shapes);
      return run;
   }

   /**
    * @return "symbol", "badge", "key", "progress", "icon" or "trend", or null for text.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getKind() {
      switch(kind) {
      case SYMBOL:
         return "symbol";
      case BADGE:
         return "badge";
      case KEY:
         return "key";
      case PROGRESS:
         return "progress";
      case ICON:
         return "icon";
      case TREND:
         return "trend";
      default:
         return null;
      }
   }

   public String getText() {
      return text;
   }

   public int getX() {
      return x;
   }

   public int getTop() {
      return top;
   }

   public int getWidth() {
      return width;
   }

   public int getHeight() {
      return height;
   }

   public int getAscent() {
      return ascent;
   }

   @JsonIgnore
   public Font getAwtFont() {
      return font;
   }

   @JsonIgnore
   public Color getAwtColor() {
      return color;
   }

   public String getCssFont() {
      return VSCSSUtil.getFont(font);
   }

   /**
    * @return the CSS text-decoration of the font's underline and strike-through, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getDecoration() {
      if(!(font instanceof StyleFont)) {
         return null;
      }

      boolean under = (font.getStyle() & StyleFont.UNDERLINE) != 0;
      boolean strike = (font.getStyle() & StyleFont.STRIKETHROUGH) != 0;

      if(under && strike) {
         return "underline line-through";
      }

      return under ? "underline" : strike ? "line-through" : null;
   }

   public String getColor() {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   /**
    * @return a symbol's shape, or null.
    */
   @JsonIgnore
   public SymbolShape getShape() {
      return shape;
   }

   /**
    * @return a symbol's SVG path on the 10 by 10 grid, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getPath() {
      return shape == null ? null : shape.svgPath();
   }

   /**
    * @return a badge's pill parts, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public ResolvedBadge getBadge() {
      return badge;
   }

   /**
    * @return an info symbol's tooltip text, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getTooltip() {
      return tooltip;
   }

   /**
    * @return the text an info symbol is about, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getLabel() {
      return label;
   }

   /**
    * @return a key's entries, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public List<ResolvedKeyEntry> getEntries() {
      return entries;
   }

   /**
    * @return a key's "+N more" text, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getMore() {
      return more;
   }

   /**
    * @return where a key's "+N more" starts, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Integer getMoreX() {
      return moreX;
   }

   /**
    * @return where a key's "+N more" sits below the box top, or null on line one.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Integer getMoreTop() {
      return moreTop;
   }

   /**
    * @return the lines a key lays out on, 1 for other runs.
    */
   @JsonIgnore
   public int getKeyLines() {
      return keyLines;
   }

   /**
    * @return a progress bar's track colour as #rrggbb, or null.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public String getTrackColor() {
      return track == null ? null : String.format("#%06x", track.getRGB() & 0xFFFFFF);
   }

   /**
    * @return a progress bar's track colour, or null.
    */
   @JsonIgnore
   public Color getAwtTrack() {
      return track;
   }

   /**
    * @return the width of a progress bar's fill, or null for another run.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public Integer getFillWidth() {
      return fillWidth;
   }

   /**
    * @return the filled paths of an icon or a trend in its box, in drawing order, or null for
    *         another run.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public List<ResolvedShape> getShapes() {
      return shapes;
   }

   private final RunKind kind;
   private final String text;
   private final Font font;
   private final Color color;
   private final int x;
   private final int top;
   private final int width;
   private final int height;
   private final int ascent;
   private final SymbolShape shape;
   private final ResolvedBadge badge;
   private final String tooltip;
   private final String label;
   private List<ResolvedKeyEntry> entries;
   private String more;
   private Integer moreX;
   private Integer moreTop;
   private int keyLines = 1;
   private Color track;
   private Integer fillWidth;
   private List<ResolvedShape> shapes;
}
