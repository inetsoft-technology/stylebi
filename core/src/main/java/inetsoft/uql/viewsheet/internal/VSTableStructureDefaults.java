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

import java.awt.Color;

/**
 * Supplies the modern table-structure palette (interior gridline, header background/text, grand-total
 * background) for viewsheet table assemblies, for the VizContext it is handed.
 *
 * The colors are overlaid onto a per-assembly clone of the shipped "Default Style" in
 * DataVSAQuery, so they behave as DEFAULTS: user cell/column/row formats merge on top and win, and a
 * table assigned a non-default style is left untouched.
 */
public final class VSTableStructureDefaults {
   private VSTableStructureDefaults() {
   }

   /** Interior gridline + outer border color (unifies the legacy #E6E6E6 body and #CCCCCC frame). */
   public static Color gridlineColor(VizContext ctx) {
      return ctx.dark ? GRIDLINE_DARK : GRIDLINE;
   }

   // ---- table structure (table, crosstab, freehand): light is quiet, dark is unchanged ----------
   //
   // Light keeps the body, the headers and the row headers unfilled, separates the regions by
   // weight and a rule, draws horizontal hairlines only, and spends one pale tint on the grand
   // total. Most BI and data-grid products do the same; the grey bands read as heavy on a white
   // card. Dark keeps the values above. The calendar uses the accessors above, not these.

   /** Interior and outer horizontal rule of a table. */
   public static Color tableGridline(VizContext ctx) {
      return ctx.dark ? GRIDLINE_DARK : TABLE_GRIDLINE;
   }

   /** Whether a table draws its interior and outer vertical rules: not in light. */
   public static boolean tableHasVerticalRules(VizContext ctx) {
      return ctx.dark;
   }

   /** The vertical rule between a crosstab's row labels and its data. */
   public static Color tableRowHeaderRule(VizContext ctx) {
      return ctx.dark ? HEADER_SEPARATOR_DARK : ROW_HEADER_RULE;
   }

   /** The rule under the column header and above a total: stronger than the gridline. */
   public static Color tableHeaderSeparator(VizContext ctx) {
      return ctx.dark ? HEADER_SEPARATOR_DARK : TABLE_HEADER_SEPARATOR;
   }

   /** Header-row and header-column background: none in light. */
   public static Color tableHeaderBackground(VizContext ctx) {
      return ctx.dark ? HEADER_BG_DARK : NO_FILL;
   }

   /** Grand-total background: the one pale tint in light. */
   public static Color tableTotalBackground(VizContext ctx) {
      return ctx.dark ? TOTAL_BG_DARK : TABLE_TOTAL_BG;
   }

   /** Interior group-subtotal background: none in light. */
   public static Color tableSubtotalBackground(VizContext ctx) {
      return ctx.dark ? SUBTOTAL_BG_DARK : NO_FILL;
   }

   /** Alternating-row background: none in light. */
   public static Color tableZebraBackground(VizContext ctx) {
      return ctx.dark ? ZEBRA_DARK : NO_FILL;
   }

   /** Header-row and header-column background. */
   public static Color headerBackground(VizContext ctx) {
      return ctx.dark ? HEADER_BG_DARK : HEADER_BG;
   }

   /** Header-row and header-column text color. */
   public static Color headerForeground(VizContext ctx) {
      return ctx.dark ? HEADER_FG_DARK : HEADER_FG;
   }

   /**
    * Header→body separator rule — stronger than the interior gridline for hierarchy. Matches the
    * title rule.
    */
   public static Color headerSeparator(VizContext ctx) {
      return ctx.dark ? HEADER_SEPARATOR_DARK : HEADER_SEPARATOR;
   }

   /** Grand-total (trailer row/column) background. */
   public static Color totalBackground(VizContext ctx) {
      return ctx.dark ? TOTAL_BG_DARK : TOTAL_BG;
   }

   /** Interior group-subtotal background — lighter than the grand-total band for hierarchy. */
   public static Color subtotalBackground(VizContext ctx) {
      return ctx.dark ? SUBTOTAL_BG_DARK : SUBTOTAL_BG;
   }

   /**
    * Grand-total/subtotal band text color, or null to keep the shipped default. In light mode the
    * bands are light, so their default dark text stays legible and is left untouched (null); in dark
    * mode the bands are dark, so band text must lift to the header neutral to stay readable.
    */
   public static Color bandForeground(VizContext ctx) {
      return ctx.dark ? HEADER_FG_DARK : null;
   }

   /**
    * Data-cell text color, or null to keep the shipped default (#404040) in light/legacy. The shipped
    * Default Style hardcodes dark-gray body text, which is dark-on-dark once the interior darkens, so
    * dark mode lifts it to the strong light neutral (brighter than the muted header text).
    */
   public static Color bodyForeground(VizContext ctx) {
      return ctx.dark ? BODY_FG_DARK : null;
   }

   /**
    * Data-cell background for non-striped rows: always null, so cells stay transparent over the
    * translucent card in both modes.
    */
   public static Color bodyBackground(VizContext ctx) {
      return null;
   }

   /**
    * Alternating-row (zebra) background: a translucent tint, stronger in light than in dark. Only
    * called for modern tables. The zebra is a style Specification that wins over the body
    * background, so it is recolored on the spec itself.
    */
   public static Color zebraBackground(VizContext ctx) {
      return ctx.dark ? ZEBRA_DARK : ZEBRA;
   }

   // modern warm-neutral structure palette (light mode). One family: the header band is the anchor,
   // and the subtotal and grand-total bands, and the zebra tint, are further steps along the same
   // hue vector (header 1.0, subtotal 1.3, total 1.6 of the card-to-header step; zebra 0.65), so the
   // surfaces differ in strength, not in hue. The header text is 4.5:1 or better on the header and
   // the total band
   private static final Color GRIDLINE = new Color(0xD6D2C8);
   private static final Color HEADER_SEPARATOR = new Color(0xC7C4BB);
   private static final Color HEADER_BG = new Color(0xDEDCD7);
   private static final Color HEADER_FG = new Color(0x55534B);
   private static final Color TOTAL_BG = new Color(0xD6D3CC);
   private static final Color SUBTOTAL_BG = new Color(0xDAD8D2);

   // table structure, light: a transparent fill is a fill that is not drawn, so it also hides the
   // shipped Default Style's own band colour, which a null would leave in place
   private static final Color NO_FILL = new Color(0, 0, 0, 0);
   private static final Color TABLE_GRIDLINE = new Color(0xECE9E3);
   private static final Color ROW_HEADER_RULE = new Color(0xE0DDD5);
   private static final Color TABLE_HEADER_SEPARATOR = new Color(0xBDB9AE);
   // the warm neutral of the zebra tint, at 7%, so the total reads as a step over the card
   private static final Color TABLE_TOTAL_BG = new Color(0x88, 0x7C, 0x64, 18);

   // dark structure palette; the fills are neutral steps above the dark card (header +8, subtotal
   // +12, total +16 per channel) so they carry no hue of their own; the rules and text keep the
   // shared dark chrome values the chart uses
   private static final Color GRIDLINE_DARK = new Color(0x4A484F);
   private static final Color HEADER_SEPARATOR_DARK = new Color(0x544F5A);
   private static final Color HEADER_BG_DARK = new Color(0x38383A);
   private static final Color HEADER_FG_DARK = new Color(0xCAC4D0);
   private static final Color TOTAL_BG_DARK = new Color(0x404042);
   private static final Color SUBTOTAL_BG_DARK = new Color(0x3C3C3E);
   // dark data-cell text = strong light neutral; zebra = translucent tint over the card
   private static final Color BODY_FG_DARK = new Color(0xE6E0E9);
   private static final Color ZEBRA = new Color(0x88, 0x7C, 0x64, 23);
   private static final Color ZEBRA_DARK = new Color(0xAA, 0xAA, 0xAA, 13);
}
