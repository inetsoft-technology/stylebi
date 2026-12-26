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

import inetsoft.sree.SreeEnv;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.viewsheet.ViewsheetInfo;

import java.awt.Dimension;
import java.awt.Insets;
import java.util.function.Supplier;

/**
 * Resolves the default row/header/control height for viewsheet assemblies from the org-scoped
 * modern-visualization density mode. Applied only where the assembly still carries the legacy
 * default; user-set heights always win and must be checked by the caller.
 *
 * The height matrix matches the browser-DOM density tokens in _viz-tokens.scss so the live
 * model, export, and non-assembly DOM surfaces agree. The row and header matrices are RENDERED
 * heights; a table stores them less the cell padding render adds back (see
 * excludedCellPaddingHeight). The title lane is the data row plus TITLE_LANE_EXTRA at every
 * density (see titleHeight()), so even dense no longer equals the legacy AssetUtil.defh lane:
 * a marked object takes a taller lane than its legacy default at every tier. Dense row height
 * still equals AssetUtil.defh. Control height steps up even at dense: a standalone form input
 * reads as cramped at the tightest data-row height (see controlHeight()).
 */
public final class VSDensityDefaults {
   private VSDensityDefaults() {
   }

   /**
    * Whether the modern-visualization gate is on for the current org.
    */
   public static boolean isModern() {
      return SreeEnv.getBooleanProperty("viewsheet.modernVisualization", false, true);
   }

   /**
    * Whether dark mode is on for the current org. Dark is a modifier of modern: it requires the
    * master modern gate and recolors only surfaces that are already modern.
    */
   public static boolean isDark() {
      return isDark(isModern());
   }

   /**
    * Same as isDark(), for a caller that already has the modern flag and would otherwise read the
    * gate property a second time.
    */
   static boolean isDark(boolean modern) {
      return modern && SreeEnv.getBooleanProperty("viewsheet.darkMode", false, true);
   }

   /**
    * The active density mode, defaulting to the shipped default when unset. Meaningful for any marked
    * assembly, whatever the org gate says: the mark decides whether an assembly honours density, not
    * which density is in force. That is why the browser's density body class is unconditional.
    */
   public static String mode() {
      String density = SreeEnv.getProperty("viewsheet.density", false, true);
      return density == null || density.isEmpty() ? COMPACT : density;
   }

   /**
    * The density mode for one dashboard: its own value when set, else the org's. Never null, and
    * always one of the three valid modes.
    */
   public static String mode(ViewsheetInfo info) {
      String density = info == null ? null : info.getVizDensity();
      return normalizeMode(density == null || density.isEmpty() ? mode() : density);
   }

   /**
    * Clamp a density mode to a recognized value, falling back to dense. Single source of truth for
    * the valid modes, shared by the EM density control and the browser body-class whitelist.
    */
   public static String normalizeMode(String mode) {
      return isValidMode(mode) ? mode : DENSE;
   }

   /**
    * Whether this is one of the three recognized modes. For a writer that must reject an unknown
    * value rather than clamp it - normalizeMode's fallback to dense would pin a dashboard to a
    * tier nobody chose, where rejecting leaves it inheriting the org.
    */
   public static boolean isValidMode(String mode) {
      return COMFORTABLE.equals(mode) || COMPACT.equals(mode) || DENSE.equals(mode);
   }

   /**
    * Default data-row height for the context's mode, or the legacy default when it is not modern.
    * The rendered height; a table stores rowHeight(VizContext, TableDataVSAssemblyInfo) instead.
    */
   public static int rowHeight(VizContext ctx) {
      return ctx.modern ? rowHeightForMode(ctx.density) : AssetUtil.defh;
   }

   /**
    * Default header-row height for the context's mode, or the legacy default when not modern.
    */
   public static int headerRowHeight(VizContext ctx) {
      return ctx.modern ? headerRowHeightForMode(ctx.density) : AssetUtil.defh;
   }

   /**
    * The data-row height a table stores: the rendered height less the cell padding render adds
    * back (see excludedCellPaddingHeight), so the sum lands on this tier.
    */
   public static int rowHeight(VizContext ctx, TableDataVSAssemblyInfo info) {
      return rowHeight(ctx) - excludedCellPaddingHeight(ctx, info);
   }

   /**
    * The header-row height a table stores for the context's mode, on the same terms as
    * rowHeight(VizContext, TableDataVSAssemblyInfo).
    */
   public static int headerRowHeight(VizContext ctx, TableDataVSAssemblyInfo info) {
      return headerRowHeight(ctx) - excludedCellPaddingHeight(ctx, info);
   }

   /**
    * The vertical cell padding a table's stored row height leaves out, for render to add back:
    * the DEFAULT tier while the density owns the padding, since that is what the cell draws;
    * under an author padding the DEFAULT tier stops following the density, so the tier in force.
    * Zero when not modern.
    */
   public static int excludedCellPaddingHeight(VizContext ctx, TableDataVSAssemblyInfo info) {
      return ctx.modern ? excludedHeight(info, () -> ctx) : 0;
   }

   /**
    * The same, for a table lens, which holds no context and asks once per cell. The mark stands in
    * for ctx.modern: Revert leaves a DEFAULT tier under an author padding that a reverted row never
    * took out. The context is built only for an author padding.
    */
   public static int excludedCellPaddingHeight(TableDataVSAssemblyInfo info) {
      return info != null && info.getVizMark() != null ?
         excludedHeight(info, () -> VizContext.of(info)) : 0;
   }

   private static int excludedHeight(TableDataVSAssemblyInfo info, Supplier<VizContext> ctx) {
      if(info == null) {
         return 0;
      }

      Insets padding = info.isUserCellPadding() ?
         cellPadding(ctx.get()) : info.getDefaultCellPadding();
      return padding == null ? 0 : padding.top + padding.bottom;
   }

   /**
    * Default selection-list cell height. Selection cells are a data surface, so they share the
    * table row-height matrix.
    */
   public static int cellHeight(VizContext ctx) {
      return ctx.modern ? rowHeightForMode(ctx.density) : AssetUtil.defh;
   }

   /**
    * The title lane's height: the data row plus 8px at every density (28 / 32 / 36). That is one
    * step taller than the header row and the 26px strip band, so the title has air and the strip
    * anchors in every tier, dense included.
    */
   public static int titleHeight(VizContext ctx) {
      return ctx.modern ? titleHeightForMode(ctx.density) : AssetUtil.defh;
   }

   /**
    * Default height for a modern form-input control (combo box, spinner, text input, submit),
    * or the legacy default when not modern. Unlike row/header height, dense does not equal
    * AssetUtil.defh here: a standalone control needs a bit more room than a data row even at the
    * tightest density, matching the browser's --inet-viz-control-height token. Applied at
    * creation and re-applied on a density change, as long as the stored height is still the
    * type's legacy default or a prior density tier - never to a control resized off those values.
    */
   public static int controlHeight(VizContext ctx) {
      return ctx.modern ? controlHeightForMode(ctx.density) : AssetUtil.defh;
   }

   /**
    * Whether height is one of the three tier control heights (24/28/30), at any tier.
    */
   public static boolean isControlHeight(int height) {
      return height == controlHeightForMode(DENSE) || height == controlHeightForMode(COMPACT) ||
         height == controlHeightForMode(COMFORTABLE);
   }

   /**
    * Whether a closed selection dropdown's stored height is one a rule wrote, at any tier: the
    * legacy default, a control height (24 / 28 / 30) or a title lane (28 / 32 / 36). Any other
    * height was typed by the author.
    */
   public static boolean isSeededDropdownHeight(int height) {
      return isSeededControlHeight(height) || height == titleHeightForMode(DENSE) ||
         height == titleHeightForMode(COMPACT) || height == titleHeightForMode(COMFORTABLE);
   }

   /**
    * Whether a single control's height is one the control-height rule writes or replaces: the
    * legacy default or a tier height.
    */
   public static boolean isSeededControlHeight(int height) {
      return height == AssetUtil.defh || isControlHeight(height);
   }

   /**
    * The default box of a checkbox or radio button: its title lane over one option row.
    */
   public static int optionBoxHeight(VizContext ctx) {
      return ctx.modern ? optionBoxHeightForMode(ctx.density) : LEGACY_OPTION_BOX_HEIGHT;
   }

   /**
    * Whether a checkbox or radio box height is one a seed wrote: the legacy box, a tier box, or
    * a box the earlier doubled-control-height seed wrote.
    */
   public static boolean isSeededOptionBoxHeight(int height) {
      return height == LEGACY_OPTION_BOX_HEIGHT
         || height == optionBoxHeightForMode(COMFORTABLE)
         || height == optionBoxHeightForMode(COMPACT)
         || height == optionBoxHeightForMode(DENSE)
         || isFormerOptionBoxHeight(height);
   }

   /**
    * Whether a box height is one the earlier seed wrote: twice a control height.
    */
   public static boolean isFormerOptionBoxHeight(int height) {
      return height % 2 == 0 && isControlHeight(height / 2);
   }

   /**
    * Whether an option row is one the earlier seed wrote: a former box less the legacy lane.
    */
   public static boolean isFormerOptionRow(int height) {
      return isFormerOptionBoxHeight(height + AssetUtil.defh);
   }

   static int optionBoxHeightForMode(String mode) {
      return titleHeightForMode(mode) + rowHeightForMode(mode);
   }

   private static final int LEGACY_OPTION_BOX_HEIGHT = 2 * AssetUtil.defh;

   /**
    * The default size of a selection list or tree: the card inset around a title lane and five
    * data rows. Five because that is what the legacy 100x120 default showed, and because a row
    * count that varied by tier would be a worse inconsistency than the one the inset removes.
    *
    * The width's content half stays at defw: density has an opinion about row height and the
    * title lane, and none about how wide a label column should be.
    */
   public static Dimension selectionSize(VizContext ctx) {
      if(!ctx.modern) {
         return legacySelectionSize();
      }

      return selectionSizeForMode(ctx.density);
   }

   /**
    * Whether a size is one selectionSize() could have written - the legacy default, or a tier
    * default. Anything else is an author size, and the seed must leave it alone.
    *
    * An author cell height takes the assembly out of this set too, since the size it produced
    * will not match any tier. That is correct: an author who sized the rows has an opinion about
    * the box as well.
    */
   public static boolean isSeededSelectionSize(Dimension size) {
      if(size == null) {
         return false;
      }

      return size.equals(legacySelectionSize())
         || size.equals(selectionSizeForMode(COMFORTABLE))
         || size.equals(selectionSizeForMode(COMPACT))
         || size.equals(selectionSizeForMode(DENSE));
   }

   /**
    * The pre-density default. Read by both the producer and the recogniser, so the two cannot
    * drift: were they to disagree, every legacy-sized assembly would fall outside the recognised
    * set and silently stop being resized.
    */
   private static Dimension legacySelectionSize() {
      return new Dimension(AssetUtil.defw, AssetUtil.defh * (SELECTION_ROWS + 1));
   }

   /** The height of a range slider's track and labels, without the card inset. */
   static final int RANGE_SLIDER_CONTENT_HEIGHT = 50;

   /**
    * The default size of a range slider: the card inset around the legacy-width, 50px-tall
    * content. Legacy is 200x40.
    */
   public static Dimension rangeSliderSize(VizContext ctx) {
      return ctx.modern ? rangeSliderSizeForMode(ctx.density) : legacyRangeSliderSize();
   }

   /** Whether a height is one rangeSliderSize() could have written; anything else is the author's. */
   public static boolean isSeededRangeSliderHeight(int height) {
      return height == legacyRangeSliderSize().height
         || height == rangeSliderSizeForMode(COMFORTABLE).height
         || height == rangeSliderSizeForMode(COMPACT).height
         || height == rangeSliderSizeForMode(DENSE).height;
   }

   /** Whether a width is one rangeSliderSize() could have written; anything else is the author's. */
   public static boolean isSeededRangeSliderWidth(int width) {
      return width == legacyRangeSliderSize().width
         || width == rangeSliderSizeForMode(COMFORTABLE).width
         || width == rangeSliderSizeForMode(COMPACT).width
         || width == rangeSliderSizeForMode(DENSE).width;
   }

   private static Dimension legacyRangeSliderSize() {
      return new Dimension(2 * AssetUtil.defw, 2 * AssetUtil.defh);
   }

   private static Dimension rangeSliderSizeForMode(String mode) {
      Insets inset = chartPaddingForMode(mode);
      return new Dimension(inset.left + 2 * AssetUtil.defw + inset.right,
                           inset.top + RANGE_SLIDER_CONTENT_HEIGHT + inset.bottom);
   }

   private static Dimension selectionSizeForMode(String mode) {
      Insets inset = chartPaddingForMode(mode);
      return new Dimension(inset.left + AssetUtil.defw + inset.right,
                           inset.top + titleHeightForMode(mode)
                              + SELECTION_ROWS * rowHeightForMode(mode) + inset.bottom);
   }

   /**
    * The default size of a selection container: twelve title lanes (the legacy 300x240 held twelve
    * at 20px). Its children collapse to one lane each, so capacity counts lanes, not rows. The
    * width has no density opinion and the container no inset.
    */
   public static Dimension containerSize(VizContext ctx) {
      if(!ctx.modern) {
         return legacyContainerSize();
      }

      return containerSizeForMode(ctx.density);
   }

   /**
    * Whether a size is one containerSize() could have written. Anything else is an author size.
    */
   public static boolean isSeededContainerSize(Dimension size) {
      if(size == null) {
         return false;
      }

      return size.equals(legacyContainerSize())
         || size.equals(containerSizeForMode(COMFORTABLE))
         || size.equals(containerSizeForMode(COMPACT))
         || size.equals(containerSizeForMode(DENSE));
   }

   private static Dimension legacyContainerSize() {
      return new Dimension(3 * AssetUtil.defw, CONTAINER_LANES * AssetUtil.defh);
   }

   private static Dimension containerSizeForMode(String mode) {
      return new Dimension(3 * AssetUtil.defw, CONTAINER_LANES * titleHeightForMode(mode));
   }

   /**
    * Five data rows. The legacy default was defh * 6 - a title lane over five rows - so the lane
    * is counted separately in both the legacy and tier sizes and this constant means one thing.
    */
   private static final int SELECTION_ROWS = 5;

   /**
    * Twelve container lanes. Each child selection in a container collapses to one lane.
    */
   private static final int CONTAINER_LANES = 12;

   /**
    * The default size of a calendar: its title lane, the month band and seven rows - the weekday
    * header and six weeks. Rows fill the box, so this is the only way density reaches them.
    * No tier equals the legacy 300x300 (the 306px compact box is a lane taller than it). Density has
    * no opinion on the width.
    */
   public static Dimension calendarSize(VizContext ctx) {
      if(!ctx.modern) {
         return legacyCalendarSize();
      }

      return calendarSizeForMode(ctx.density);
   }

   /**
    * Whether a size is one calendarSize() could have written. Anything else is an author size.
    */
   public static boolean isSeededCalendarSize(Dimension size) {
      if(size == null) {
         return false;
      }

      return size.equals(legacyCalendarSize())
         || size.equals(calendarSizeForMode(COMFORTABLE))
         || size.equals(calendarSizeForMode(COMPACT))
         || size.equals(calendarSizeForMode(DENSE));
   }

   /**
    * The pre-density default, read by both the producer and the recognizer so they cannot drift.
    * Must equal the size CalendarVSAssemblyInfo's constructor sets.
    */
   private static Dimension legacyCalendarSize() {
      return new Dimension(CALENDAR_WIDTH, LEGACY_CALENDAR_HEIGHT);
   }

   private static Dimension calendarSizeForMode(String mode) {
      return new Dimension(CALENDAR_WIDTH, titleHeightForMode(mode) + CALENDAR_NAV_BAND
         + CALENDAR_ROWS * calendarRowHeightForMode(mode));
   }

   private static final int CALENDAR_WIDTH = 300;
   private static final int LEGACY_CALENDAR_HEIGHT = 300;

   /**
    * The browser's month band, which holds the 32px navigation buttons at every tier.
    */
   private static final int CALENDAR_NAV_BAND = 36;

   /**
    * The weekday header and six weeks.
    */
   private static final int CALENDAR_ROWS = 7;

   /**
    * Title-lane height for one assembly: the density row when the assembly is marked, its author
    * has not set a height, and the stored height is still the type's pre-density default;
    * otherwise the stored height unchanged. The stored height is a parameter so a composer dialog
    * can pass its design-time value and still get the substitution.
    *
    * The three cheap tests run before the context is built - VizContext reads the density
    * property, and an unmarked or author-set assembly must not pay for that.
    */
   public static <T extends VSAssemblyInfo & TitledVSAssemblyInfo> int titleHeight(T info, int stored) {
      if(info.getVizMark() == null || info.isUserTitleHeight() ||
         stored != info.getLegacyTitleHeight())
      {
         return stored;
      }

      return titleHeight(VizContext.of(info));
   }

   /**
    * Rendered data-row height for a density mode. Unrecognized modes fall back to dense.
    */
   static int rowHeightForMode(String mode) {
      switch(mode) {
      case COMFORTABLE:
         return 28;
      case COMPACT:
         return 24;
      default:
         return 20;
      }
   }

   /**
    * Rendered header-row height for a density mode. Unrecognized modes fall back to dense.
    */
   static int headerRowHeightForMode(String mode) {
      switch(mode) {
      case COMFORTABLE:
         return 30;
      case COMPACT:
         return 26;
      default:
         return 22;
      }
   }

   /**
    * Title-lane height for a density mode: the data row plus TITLE_LANE_EXTRA. Unrecognized modes
    * fall back to dense.
    */
   static int titleHeightForMode(String mode) {
      return rowHeightForMode(mode) + TITLE_LANE_EXTRA;
   }

   /**
    * Rendered data-row height of a table, crosstab or freehand table that a mobile device shows
    * enlarged (max mode), where a finger selects the cells. Replaces the density tier and any
    * height the author set, which were chosen for a mouse; see BaseTableService.isMobileMax.
    */
   public static final int MOBILE_MAX_ROW_HEIGHT = 40;

   /**
    * Rendered header-row height for the same enlarged mobile view.
    */
   public static final int MOBILE_MAX_HEADER_ROW_HEIGHT = 44;

   /**
    * What the title lane holds over a data row, so the title has air and the strip band (26px)
    * has clearance in every tier.
    */
   static final int TITLE_LANE_EXTRA = 8;

   /**
    * Form-input control height for a density mode. Unrecognized modes fall back to dense.
    */
   static int controlHeightForMode(String mode) {
      switch(mode) {
      case COMFORTABLE:
         return 30;
      case COMPACT:
         return 28;
      default:
         return 24;
      }
   }

   /**
    * The height of the closed Date field box (and so the object height of a Date field calendar):
    * 26 / 30 / 20 at compact / comfortable / dense. A Date field is drawn the same whatever the
    * dashboard's mark, so this does not depend on the modern flag, and the browser keeps the same
    * value at a coarse pointer (Bug #85437). Unrecognized modes fall back to dense.
    */
   public static int dateFieldHeight(String mode) {
      if(COMFORTABLE.equals(mode)) {
         return 30;
      }

      return COMPACT.equals(mode) ? 26 : 20;
   }

   /**
    * Whether a height is one of the three closed Date field heights (26 / 30 / 20).
    */
   public static boolean isDateFieldHeight(int height) {
      return height == dateFieldHeight(COMPACT) || height == dateFieldHeight(COMFORTABLE) ||
         height == dateFieldHeight(DENSE);
   }

   /**
    * The closed Date field height for the density of the assembly's own dashboard.
    */
   public static int dateFieldHeight(VSAssemblyInfo info) {
      return dateFieldHeight(VizContext.of(info).density);
   }

   /**
    * Calendar row height for a density mode. Unrecognized modes fall back to dense.
    */
   static int calendarRowHeightForMode(String mode) {
      switch(mode) {
      case COMFORTABLE:
         return 38;
      case COMPACT:
         return 34;
      default:
         return 30;
      }
   }

   /**
    * The chart's card inset for the context's mode, or the legacy inset when not modern. The
    * legacy branch matters as much as the modern one: Revert calls the seed with an unmarked
    * context and needs the legacy value written, not left alone.
    */
   public static Insets chartPadding(VizContext ctx) {
      return ctx.modern ? chartPaddingForMode(ctx.density) : new Insets(10, 10, 10, 10);
   }

   /**
    * A table's card inset for the context's mode. Legacy is zero on all four edges - a table has
    * never drawn a card inset, so that is the value Revert has to restore.
    *
    * The seed and the padding reset both read this, so the two cannot drift apart.
    */
   public static Insets tablePadding(VizContext ctx) {
      return ctx.modern ? tablePaddingForMode(ctx.density) : new Insets(0, 0, 0, 0);
   }

   /**
    * A table cell's content padding, or null when not modern. Null rather than a zero Insets
    * because null is what the cell pipeline already reads as "nothing defined here", falling
    * through to the 1px/2px in vs-table-cell.component.scss and to no inset at all in export.
    */
   public static Insets cellPadding(VizContext ctx) {
      return ctx.modern ? cellPaddingForMode(ctx.density) : null;
   }

   /**
    * Card inset for a density mode, uniform on all four edges. Unrecognized modes fall back to
    * dense. Compact holds the value the flat modern inset shipped at, so the org default mode
    * reflows nothing. A fresh Insets every call: the type is mutable.
    */
   static Insets chartPaddingForMode(String mode) {
      int inset;

      switch(mode) {
      case COMFORTABLE:
         inset = 16;
         break;
      case COMPACT:
         inset = 12;
         break;
      default:
         inset = 8;
      }

      return new Insets(inset, inset, inset, inset);
   }

   /**
    * A table's card inset for a density mode. Deliberately the chart's matrix rather than a
    * second one: a table card and a chart card beside it are the same object with different
    * contents, and two matrices would drift.
    */
   static Insets tablePaddingForMode(String mode) {
      return chartPaddingForMode(mode);
   }

   /**
    * Cell content padding for a density mode. The two axes carry different values because they
    * do different work - vertical sets the scan rhythm, horizontal the column rhythm.
    * Unrecognized modes fall back to dense. A fresh Insets every call.
    */
   static Insets cellPaddingForMode(String mode) {
      switch(mode) {
      case COMFORTABLE:
         return new Insets(6, 8, 6, 8);
      case COMPACT:
         return new Insets(4, 6, 4, 6);
      default:
         return new Insets(3, 4, 3, 4);
      }
   }

   static final String COMFORTABLE = "comfortable";
   static final String COMPACT = "compact";
   static final String DENSE = "dense";
}
