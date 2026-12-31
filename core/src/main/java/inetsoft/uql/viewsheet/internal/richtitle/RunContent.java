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

import java.awt.Color;
import java.awt.Font;
import java.util.Objects;

/**
 * The resolved text, symbol or badge of one run, with its font and colours.
 */
public final class RunContent {
   /**
    * Text content.
    */
   public RunContent(String text, Font font, Color color) {
      this(RunKind.TEXT, text, font, color, null, null, null, 0, false, null, null);
   }

   /**
    * Text of a label.
    * @param shortTexts how the label gives way, or null to be cut anywhere.
    */
   static RunContent label(String text, Font font, Color color, ShortTexts shortTexts) {
      RunContent content = new RunContent(text, font, color);
      content.shortTexts = shortTexts;
      return content;
   }

   private RunContent(RunKind kind, String text, Font font, Color color, Color fill,
                      SymbolShape shape, String compact, float floor, boolean valueRun,
                      String tooltip, String label)
   {
      this(kind, text, font, color, fill, shape, compact, floor, valueRun, tooltip, label, null,
           null);
   }

   private RunContent(RunKind kind, String text, Font font, Color color, Color fill,
                      SymbolShape shape, String compact, float floor, boolean valueRun,
                      String tooltip, String label, KeyEntries keys, String more)
   {
      this.keys = keys;
      this.more = more;
      this.tooltip = tooltip;
      this.label = label;
      this.compact = compact;
      this.floor = floor;
      this.valueRun = valueRun;
      this.kind = kind;
      this.text = text;
      this.font = font;
      this.color = color;
      this.fill = fill;
      this.shape = shape;
   }

   /**
    * @param shape the resolved shape, never AUTO.
    * @param font the font whose size sizes the symbol.
    */
   public static RunContent symbol(SymbolShape shape, Font font, Color ink) {
      return new RunContent(RunKind.SYMBOL, null, font, ink, null, shape, null, 0, false,
                            null, null);
   }

   /**
    * An info symbol.
    * @param tooltip the tooltip text.
    * @param label the text the symbol is about, or null.
    */
   public static RunContent info(Font font, Color ink, String tooltip, String label) {
      return new RunContent(RunKind.SYMBOL, null, font, ink, null, SymbolShape.INFO, null, 0,
                            false, tooltip, label);
   }

   /**
    * A box's matched fill, which the layout paints instead of the box's own.
    */
   public static RunContent boxFill(Color fill) {
      return new RunContent(null, null, null, null, fill, null, null, 0, false, null, null);
   }

   /**
    * @param leading the resolved leading symbol, never AUTO, or null for none.
    */
   public static RunContent badge(String text, Font font, Color ink, Color fill,
                                  SymbolShape leading)
   {
      return new RunContent(RunKind.BADGE, text, font, ink, fill, leading, null, 0, false,
                            null, null);
   }

   /**
    * Text of a value run, which the layout may shrink toward its floor or swap for its
    * compact form.
    * @param compact the compact text, or null for none.
    * @param floor the smallest font size the run may be drawn at.
    */
   public static RunContent value(String text, String compact, Font font, Color color,
                                  float floor)
   {
      return new RunContent(RunKind.TEXT, text, font, color, null, null, compact, floor, true,
                            null, null);
   }

   /**
    * A key.
    * @param keys the entries the host recorded.
    * @param more the translated pattern of the overflow note.
    */
   public static RunContent key(Font font, Color color, KeyEntries keys, String more) {
      return new RunContent(RunKind.KEY, null, font, color, null, null, null, 0, false, null,
                            null, keys, more);
   }

   /**
    * A progress bar.
    * @param font the font whose line the bar sits on.
    * @param fill the fill colour.
    */
   public static RunContent progress(Font font, Color fill, ProgressBar bar) {
      RunContent content = new RunContent(RunKind.PROGRESS, null, font, fill, null, null, null,
                                          0, false, null, null);
      content.bar = bar;
      return content;
   }

   /**
    * An icon.
    * @param font the font whose line the icon sits on.
    * @param ink the glyph's colour.
    */
   public static RunContent icon(Font font, Color ink, IconGlyph icon) {
      RunContent content = new RunContent(RunKind.ICON, null, font, ink, null, null, null, 0,
                                          false, null, null);
      content.icon = icon;
      return content;
   }

   /**
    * A trend.
    * @param font the font whose line the trend sits on.
    * @param ink the colour its shapes are drawn in.
    */
   public static RunContent trend(Font font, Color ink, TrendSpec trend) {
      RunContent content = new RunContent(RunKind.TREND, null, font, ink, null, null, null, 0,
                                          false, null, null);
      content.trend = trend;
      return content;
   }

   /**
    * @return an icon run's icon, or null for another run.
    */
   public IconGlyph getIcon() {
      return icon;
   }

   /**
    * @return a trend run's trend, or null for another run.
    */
   public TrendSpec getTrend() {
      return trend;
   }

   /**
    * @return a progress run's bar, or null for another run.
    */
   public ProgressBar getProgress() {
      return bar;
   }

   /**
    * @return a key's entries, or null for another run.
    */
   public KeyEntries getKeys() {
      return keys;
   }

   /**
    * @return a key's translated overflow pattern, or null for another run.
    */
   public String getMore() {
      return more;
   }

   /**
    * @return how a label gives way, or null to be cut anywhere.
    */
   ShortTexts getShortTexts() {
      return shortTexts;
   }

   public boolean isValueRun() {
      return valueRun;
   }

   /**
    * @return the compact text of a value run, or null.
    */
   public String getCompactText() {
      return compact;
   }

   /**
    * @return the smallest font size of a value run, or 0 for another run.
    */
   public float getFloor() {
      return floor;
   }

   public RunKind getKind() {
      return kind;
   }

   /**
    * @return the text, or null for a symbol.
    */
   public String getText() {
      return text;
   }

   public Font getFont() {
      return font;
   }

   /**
    * @return the text colour, or a symbol's or badge's ink.
    */
   public Color getColor() {
      return color;
   }

   /**
    * @return a badge's pill fill, or null.
    */
   public Color getFill() {
      return fill;
   }

   /**
    * @return a symbol's shape or a badge's leading symbol, or null.
    */
   public SymbolShape getShape() {
      return shape;
   }

   /**
    * @return an info symbol's tooltip text, or null.
    */
   public String getTooltip() {
      return tooltip;
   }

   /**
    * @return the text an info symbol is about, or null.
    */
   public String getLabel() {
      return label;
   }

   @Override
   public boolean equals(Object obj) {
      if(this == obj) {
         return true;
      }

      if(!(obj instanceof RunContent)) {
         return false;
      }

      RunContent c = (RunContent) obj;
      return kind == c.kind && valueRun == c.valueRun &&
         Float.compare(floor, c.floor) == 0 && Objects.equals(text, c.text) &&
         Objects.equals(compact, c.compact) && Objects.equals(font, c.font) &&
         Objects.equals(color, c.color) && Objects.equals(fill, c.fill) && shape == c.shape &&
         Objects.equals(tooltip, c.tooltip) && Objects.equals(label, c.label) &&
         Objects.equals(keys, c.keys) && Objects.equals(more, c.more) &&
         Objects.equals(bar, c.bar) && Objects.equals(icon, c.icon) &&
         Objects.equals(trend, c.trend) && Objects.equals(shortTexts, c.shortTexts);
   }

   @Override
   public int hashCode() {
      return Objects.hash(kind, text, compact, font, color, fill, shape, floor, valueRun, tooltip,
                          label, keys, more, bar, icon, trend, shortTexts);
   }

   private final RunKind kind;
   private final String text;
   private final Font font;
   private final Color color;
   private final Color fill;
   private final SymbolShape shape;
   private final String compact;
   private final float floor;
   private final boolean valueRun;
   private final String tooltip;
   private final String label;
   private final KeyEntries keys;
   private final String more;
   private ProgressBar bar;
   private IconGlyph icon;
   private TrendSpec trend;
   private ShortTexts shortTexts;
}
