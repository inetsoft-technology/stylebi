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
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.internal.GDefaults;
import inetsoft.report.StyleConstants;
import inetsoft.uql.viewsheet.graph.LegendsDescriptor;

import java.awt.Color;
import java.awt.Insets;

/**
 * Supplies the modern in-graph chart-chrome palette for viewsheet charts, for the VizContext it is
 * handed: gridline / facet-grid / legend-border colors, and the axis/legend label and title text
 * colors.
 *
 * The gridline and legend-border colors are written to the CSS tier of the descriptor CompositeValues
 * (in CSSChartStyles.apply) as a baseline that the format.css dictionary overrides and a user picker
 * (USER tier) beats; the CSS tier is not serialized, so this behaves as a default without dirtying
 * saved charts. The label/title text colors seed descriptor default formats.
 */
public final class VSChartChromeDefaults {
   /** Bar corner radius of a modern chart, as a fraction of the bar thickness. */
   public static final double BAR_CORNER_RADIUS = 0.08;
   /** Tree node corner radius of a modern chart, as a fraction of the node's short side. */
   public static final double NODE_CORNER_RADIUS = 0.08;

   private VSChartChromeDefaults() {
   }

   /** Interior gridline / facet-grid color — matches the table gridline so chrome reads as one system. */
   public static Color gridlineColor(VizContext ctx) {
      return ctx.dark ? GRIDLINE_DARK : GRIDLINE;
   }

   /** Legend border color — the same hairline neutral as the gridlines. */
   public static Color legendBorderColor(VizContext ctx) {
      return ctx.dark ? GRIDLINE_DARK : GRIDLINE;
   }

   /** Chrome label text color (axis tick labels, legend content) — quiet muted neutral. */
   public static Color labelColor(VizContext ctx) {
      return ctx.dark ? LABEL_DARK : LABEL;
   }

   /** Whether a colour is one a modern seed writes as the label colour, light or dark. */
   public static boolean isModernLabelColor(Color color) {
      return LABEL.equals(color) || LABEL_DARK.equals(color);
   }

   /** Chrome title text color (axis titles, legend title) — slightly stronger than labels. */
   public static Color titleColor(VizContext ctx) {
      return ctx.dark ? TITLE_DARK : TITLE;
   }

   /**
    * A framed legend's background: a dark surface in dark mode so the light legend text stays
    * legible; white otherwise (light modern and legacy unchanged).
    */
   public static Color legendBackground(VizContext ctx) {
      return ctx.dark ? LEGEND_BG_DARK : Color.WHITE;
   }

   /**
    * Whether a legend draws its border and fill: always on a classic chart, and on a modern one
    * only when it floats over the plot.
    */
   public static boolean legendFramed(VizContext ctx, int layout) {
      return !ctx.modern || layout == LegendsDescriptor.IN_PLACE;
   }

   /** The legend border style for the context and legend layout. */
   public static int legendBorder(VizContext ctx, int layout) {
      return legendFramed(ctx, layout) ? StyleConstants.THIN_LINE : StyleConstants.NONE;
   }

   /**
    * Whether a legend shows its title by default: always on a classic chart, and on a modern one
    * unless it sits at the top or bottom.
    */
   public static boolean legendTitleVisible(VizContext ctx, int layout) {
      return !ctx.modern || layout != LegendsDescriptor.TOP && layout != LegendsDescriptor.BOTTOM;
   }

   /** The legend fill for the context and legend layout; null draws none. */
   public static Color legendFill(VizContext ctx, int layout) {
      return legendFramed(ctx, layout) ? legendBackground(ctx) : null;
   }

   /**
    * Resolve an axis-line color: when the context is modern and the color is still the legacy
    * default, substitute the modern axis-line neutral; otherwise (a customer/user color, or a
    * legacy context) leave it unchanged. Compared against the hardcoded fallback so a format.css
    * or user-picker color, which resolves to something else, is preserved.
    */
   public static Color resolveAxisLineColor(Color current, VizContext ctx) {
      return ctx.modern && GDefaults.DEFAULT_LINE_COLOR.equals(current)
         ? axisLineColor(ctx) : current;
   }

   /** The modern axis-line neutral. */
   public static Color axisLineColor(VizContext ctx) {
      return ctx.dark ? AXIS_LINE_DARK : AXIS_LINE;
   }

   /** Resolve a radar spoke color: modern default becomes the gridline neutral, else unchanged. */
   public static Color resolveSpokeColor(Color current, VizContext ctx) {
      return ctx.modern && GDefaults.DEFAULT_LINE_COLOR.equals(current)
         ? gridlineColor(ctx) : current;
   }

   /**
    * Resolve a gridline color for display: when the context is modern and the color is still the
    * legacy default, substitute the modern gridline neutral; otherwise (a customer/user color, or a
    * legacy context) leave it unchanged. Compared against the hardcoded fallback so a format.css or
    * user-picker color is preserved.
    */
   public static Color resolveGridlineColor(Color current, VizContext ctx) {
      return ctx.modern && GDefaults.DEFAULT_GRIDLINE_COLOR.equals(current)
         ? (ctx.dark ? GRIDLINE_DARK : GRIDLINE) : current;
   }

   /**
    * Resolve a legend-border color for display: modern neutral iff the context is modern and the
    * color is still the legacy default; otherwise unchanged.
    */
   public static Color resolveLegendBorderColor(Color current, VizContext ctx) {
      return ctx.modern && GDefaults.DEFAULT_LINE_COLOR.equals(current)
         ? (ctx.dark ? GRIDLINE_DARK : GRIDLINE) : current;
   }

   /**
    * Resolve the gap between an axis's labels and the plot: the density's default when the context
    * is modern and the descriptor carries no opinion, otherwise unchanged. An author's zero is an
    * opinion.
    */
   public static int resolveAxisLabelGap(int current, boolean hasOpinion, VizContext ctx) {
      return ctx.modern && !hasOpinion ? axisLabelGapForMode(ctx.density) : current;
   }

   /**
    * The title gap before resolution. A legacy custom title takes only an author's own gap, so a
    * stylesheet gap never moves it.
    */
   public static int axisTitleGapSource(int labelGap, boolean authorSet, boolean customTitle,
                                        VizContext ctx)
   {
      return ctx.modern || !customTitle || authorSet ? labelGap : 0;
   }

   /**
    * Resolve the gap between an axis title and what it abuts: the plot-adjacent gap when its own
    * labels are not drawn, its own gap when they are. This is the card's "hidden means zero" rule -
    * each gap belongs to the element on its inner side, so a hidden label band hands its gap to
    * whatever now abuts the plot, and no band degrades to an empty stub.
    *
    * Whether the labels are drawn is a parameter rather than a lookup: the answer is mode-dependent
    * (GraphGenerator reads isMaxModeLabelVisible in max mode) and only the caller knows the mode.
    *
    * Gated on the context as well as on the opinion: unmarked, a title gap of 0 against a rendered
    * label gap of 2 would move a legacy chart's axis title by 2px whenever its labels are hidden.
    */
   public static int resolveAxisTitleGap(int current, boolean hasOpinion,
                                         boolean abuttingLabelsDrawn, VizContext ctx)
   {
      if(!ctx.modern || hasOpinion) {
         return current;
      }

      return abuttingLabelsDrawn ? axisTitleGapForMode(ctx.density)
         : axisLabelGapForMode(ctx.density);
   }

   /**
    * Resolve the gap between the legend column and the plot. VGraph adds a fixed 2px of its own
    * between the legend area and the content, so the descriptor carries the density's total minus
    * that 2. Do not "correct" the values without also removing VGraph's constant.
    */
   public static int resolveLegendGap(int current, boolean hasOpinion, VizContext ctx,
                                      int layout)
   {
      if(!ctx.modern || hasOpinion) {
         return current;
      }

      // a top or bottom legend sits one density step further from the plot
      boolean horizontal = layout == LegendsDescriptor.TOP || layout == LegendsDescriptor.BOTTOM;
      return legendGapForMode(ctx.density) + (horizontal ? 4 : 0);
   }

   /**
    * The gap after each entry of a modern top or bottom legend: the density's whole legend gap,
    * VGraph's fixed share included.
    */
   public static int legendItemGap(VizContext ctx) {
      return legendGapForMode(ctx.density) + VGRAPH_LEGEND_GAP;
   }

   // gap scale per density, px; compact is the shipped value. Each legend value is 2 under its
   // total because VGraph adds a fixed 2.

   /**
    * The gap between the y and y2 titles when they share the row above the plot.
    */
   public static int titleLaneGap(VizContext ctx) {
      return axisLabelGapForMode(ctx.density);
   }

   /** Axis label distance for a density mode; unrecognized modes fall back to dense. */
   static int axisLabelGapForMode(String mode) {
      switch(mode) {
      case VSDensityDefaults.COMFORTABLE:
         return 12;
      case VSDensityDefaults.COMPACT:
         return 8;
      default:
         return 6;
      }
   }

   /** Axis title distance for a density mode; unrecognized modes fall back to dense. */
   static int axisTitleGapForMode(String mode) {
      switch(mode) {
      case VSDensityDefaults.COMFORTABLE:
         return 6;
      case VSDensityDefaults.COMPACT:
         return 4;
      default:
         return 2;
      }
   }

   /** Legend distance for a density mode; unrecognized modes fall back to dense. */
   static int legendGapForMode(String mode) {
      switch(mode) {
      case VSDensityDefaults.COMFORTABLE:
         return 18;
      case VSDensityDefaults.COMPACT:
         return 14;
      default:
         return 10;
      }
   }

   /**
    * Resolve the legend padding: the density's value when the context is modern and the
    * descriptor carries no opinion, otherwise unchanged. Null means the engine's built-in insets.
    */
   public static Insets resolveLegendPadding(Insets current, boolean hasOpinion, VizContext ctx) {
      return ctx.modern && !hasOpinion ? legendPaddingForMode(ctx.density) : current;
   }

   /**
    * Legend padding for a density mode, a new instance per call; compact is null, the engine's
    * built-in insets. Unrecognized modes fall back to dense.
    */
   static Insets legendPaddingForMode(String mode) {
      switch(mode) {
      case VSDensityDefaults.COMFORTABLE:
         return new Insets(1, 6, 2, 6);
      case VSDensityDefaults.COMPACT:
         return null;
      default:
         return new Insets(0, 2, 0, 2);
      }
   }

   /**
    * Resolve whether legend swatches (Color/Size/Texture) are drawn with rounded corners: only a
    * modern chart honours the descriptor's value; a classic (unmarked) chart or a report chart
    * draws square swatches, as before the modern look existed.
    */
   public static boolean resolveSymbolRoundCorners(boolean current, VizContext ctx) {
      return ctx.modern && current;
   }

   /**
    * Resolve whether colour legend swatches are drawn as dots: only a modern chart honours the
    * descriptor's value.
    */
   public static boolean resolveSymbolDot(boolean current, VizContext ctx) {
      return ctx.modern && current;
   }

   // modern warm-neutral chrome. Warmer/subtler than the legacy GDefaults #EEEEEE, and equal to
   // VSTableStructureDefaults.gridlineColor().
   private static final Color AXIS_LINE = new Color(0x85827A);
   private static final Color AXIS_LINE_DARK = new Color(0x7E7B86);
   private static final Color GRIDLINE = new Color(0xD6D2C8);
   // label = shell muted text (= table headerForeground); title = shell default text. Quieter than
   // today's GDefaults #4B4B4B label / #2B2B2B title while staying legible.
   private static final Color LABEL = new Color(0x6A685F);
   private static final Color TITLE = new Color(0x35342F);

   // dark chrome; gridline matches the table gridline, label/title lift for on-dark legibility
   private static final Color GRIDLINE_DARK = new Color(0x4A484F);
   private static final Color LABEL_DARK = new Color(0xCAC4D0);
   private static final Color TITLE_DARK = new Color(0xE6E0E9);
   // dark legend panel, lifted above the translucent dark card
   private static final Color LEGEND_BG_DARK = new Color(0x3E3C43);
   // VGraph's own gap between the legend area and the content
   private static final int VGRAPH_LEGEND_GAP = 2;
}
