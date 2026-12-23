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

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.aesthetic.BluesColorFrame;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.CategoricalShapeFrame;
import inetsoft.graph.aesthetic.ColorValueColorFrame;
import inetsoft.graph.aesthetic.LinearColorFrame;
import inetsoft.graph.aesthetic.StaticColorFrame;
import inetsoft.graph.aesthetic.TealColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.BoxDataSet;
import inetsoft.graph.internal.DimensionD;
import inetsoft.graph.internal.GDefaults;
import inetsoft.report.Hyperlink;
import inetsoft.report.StyleConstants;
import inetsoft.report.StyleFont;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.Common;
import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.ConditionUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.VisualFrameWrapper;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLocalization;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleResolver;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedTitleCache;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleSpeech;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleText;
import inetsoft.uql.viewsheet.internal.richtitle.RunContent;
import inetsoft.uql.viewsheet.internal.richtitle.RunTranslator;
import inetsoft.uql.viewsheet.internal.richtitle.KeyEntries;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesColors;
import inetsoft.uql.viewsheet.internal.richtitle.TextMeasurer;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleProperty;
import inetsoft.util.*;
import inetsoft.util.css.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.*;
import java.io.PrintWriter;
import java.io.Serializable;
import java.util.List;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * ChartVSAssemblyInfo, the assembly info of a chart assembly.
 *
 * @version 10.0
 * @author InetSoft Technology Corp
 */
public class ChartVSAssemblyInfo extends DataVSAssemblyInfo
   implements TipVSAssemblyInfo, ContentObject, TitledVSAssemblyInfo, DateCompareAbleAssemblyInfo
{
   /**
    * The title of a new chart, before it gets one from its binding or from its author.
    */
   public static final String DEFAULT_TITLE = "Chart";

   /**
    * Constructor.
    */
   public ChartVSAssemblyInfo() {
      super();

      tipOptionValue = new DynamicValue2(TOOLTIP_OPTION + "", XSchema.INTEGER);
      flyClickValue = new DynamicValue("false", XSchema.BOOLEAN);
      tipClickValue = new DynamicValue("false", XSchema.BOOLEAN);

      summarySortCol = new DynamicValue2("-1", XSchema.INTEGER);
      summarySortVal = new DynamicValue2("0", XSchema.INTEGER);

      setPixelSize(new Dimension(400, 240));
      cinfo = new DefaultVSChartInfo();
   }

   /**
    * Initialize the default format.
    */
   @Override
   public void initDefaultFormat() {
      setDefaultFormat(true, true, true);
   }

   @Override
   protected Insets legacyObjectBorders() {
      return new Insets(StyleConstants.THIN_LINE, StyleConstants.THIN_LINE,
                        StyleConstants.THIN_LINE, StyleConstants.THIN_LINE);
   }

   @Override
   protected void setDefaultFormat(boolean border, boolean setFormat, boolean fill) {
      setPadding(new Insets(10, 10, 10, 10));
      super.setDefaultFormat(border, setFormat, fill);
      // Enable round corners by default for newly created charts.
      // Existing charts loaded from XML default to false for backward compatibility.
      getChartDescriptor().getLegendsDescriptor().setRoundCorners(true);
      // a new chart's date-comparison legend follows the modern legend rules once marked
      getChartDescriptor().getLegendsDescriptor().setSeededComparisonLegend(true);
      // so do a relation chart's node legends
      getChartDescriptor().getLegendsDescriptor().setSeededNodeLegend(true);

      VSCompositeFormat tFormat = new VSCompositeFormat();
      tFormat.getCSSFormat().setCSSType(getObjCSSType() + CSSConstants.TITLE);
      tFormat.getDefaultFormat().setFontValue(getDefaultFont(Font.BOLD, 11));
      tFormat.getDefaultFormat().setAlignmentValue(StyleConstants.H_LEFT | StyleConstants.V_CENTER);
      getFormatInfo().setFormat(TITLEPATH, tFormat);
      // super seeded the title composite this method just replaced; re-run against the real one.
      // The hook is a set of unconditional writes, so running it twice changes nothing else
      seedChromeDefaults(VizContext.of(this));
      requestLegendCount();
   }

   @Override
   protected void seedChromeDefaults(VizContext ctx) {
      super.seedChromeDefaults(ctx);
      VSCompositeFormat objFormat = getFormat();

      // modern takes the base's tint; legacy restores the white card on every pass
      if(objFormat != null && !ctx.modern) {
         VSFormat def = objFormat.getDefaultFormat();
         def.setBackgroundValue(VSObjectChromeDefaults.cardBackgroundCss(ctx));

         // only a stale tint's alpha; an old asset's own alpha stays
         if(def.getAlphaValue() == VSObjectChromeDefaults.CARD_TINT_ALPHA) {
            def.setAlphaValue(100);
         }
      }

      // the card inset. Seeded rather than resolved at read time so it travels in an exported
      // asset. isUserPadding is the author's opinion, and setCSSDefaults installs a CSS padding
      // just before this hook runs, so both are left alone. An unmarked chart opened or re-seeded
      // outside Modernize and Revert keeps its inset too (seedsPadding)
      if(seedsPadding(ctx)) {
         setPadding(defaultPadding(ctx));
      }

      // the title's text colour. A chart title carries no rule on either branch, so both rule
      // fields are cleared to drop one an earlier seed wrote. No background write: this type's
      // title composite has never carried one
      VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH);

      if(titleFormat != null) {
         VSFormat def = titleFormat.getDefaultFormat();
         def.setBordersValue(null);
         def.setBorderColorsValue(null);
         // a legacy restore keeps a stored title foreground that no modern seed wrote
         if(!ctx.keepsStored(def.getForegroundValue(),
                             VSTitleChromeDefaults.modernForegroundValues()))
         {
            def.setForegroundValue(
               ctx.modern ? VSTitleChromeDefaults.titleForegroundValue(ctx) : null);
         }

         // getForeground() falls back to the fg field when fgval yields nothing, so the legacy
         // branch has to null both or a runtime foreground survives the clear
         if(!ctx.keepsStored(def.getForegroundValue())) {
            def.setForeground(null);
         }
      }

      PlotDescriptor plotDesc = getChartDescriptor().getPlotDescriptor();

      if(ctx.modern) {
         // an author-set value has no tier to protect it, so the flag stands in: skip the write
         // on both branches or Revert would destroy the author's value instead of restore doing it
         if(!isUserBarCornerRadius()) {
            plotDesc.setBarCornerRadius(VSChartChromeDefaults.BAR_CORNER_RADIUS);
         }

         // on every chart, so a later change into a tree takes it
         if(!plotDesc.isUserNodeCornerRadius()) {
            plotDesc.setNodeCornerRadius(VSChartChromeDefaults.NODE_CORNER_RADIUS);
         }

         // the plot's structural lines. Seeded rather than resolved at render so they travel in
         // an exported asset, and so the composer pane and the canvas read one stored value
         Color gridline = VSChartChromeDefaults.gridlineColor(ctx);
         plotDesc.setXGridColor(gridline, CompositeValue.Type.DEFAULT);
         plotDesc.setYGridColor(gridline, CompositeValue.Type.DEFAULT);
         plotDesc.setFacetGridColor(gridline, CompositeValue.Type.DEFAULT);
         plotDesc.setDiagonalColor(gridline, CompositeValue.Type.DEFAULT);
         plotDesc.setQuadrantColor(gridline, CompositeValue.Type.DEFAULT);
         // a map's regions without data
         plotDesc.setEmptyColor(gridline, CompositeValue.Type.DEFAULT);
         // the pareto line, in the second palette colour
         plotDesc.setParetoLineColor(VSChartPaletteDefaults.activePalette(ctx)[1],
                                     CompositeValue.Type.DEFAULT);

         // the data-label ink. Seeded, so PlotDescriptor.initDefaultFormat no longer writes a
         // colour at all - it ran on every render and overwrote this
         plotDesc.getTextFormat().getDefaultFormat()
            .setColor(VSChartChromeDefaults.titleColor(ctx));

         getChartDescriptor().getLegendsDescriptor().setBorderColor(
            VSChartChromeDefaults.legendBorderColor(ctx), CompositeValue.Type.DEFAULT);
      }
      else {
         // Revert calls this with an unmarked context and needs the legacy values written, not
         // left alone. Value-identical at gate-off creation, where each field already holds these.
         if(!isUserBarCornerRadius()) {
            plotDesc.setBarCornerRadius(0);
         }

         // what every new chart holds; a released file's square corner is flagged
         if(!plotDesc.isUserNodeCornerRadius()) {
            plotDesc.setNodeCornerRadius(PlotDescriptor.DEFAULT_NODE_CORNER_RADIUS);
         }

         // smoothLines also has a chart-type default, so the legacy value is type-dependent: a
         // constant false would straight-line an Area chart no legacy Area chart ever was.
         if(!isUserSmoothLines()) {
            plotDesc.setSmoothLines(legacySmoothLines());
         }

         // each line restores its own constructed default, not a literal: four run a format.css
         // lookup and the facet does not, so a customer's ChartPlotLine rule survives a Revert
         plotDesc.setXGridColor(
            ChartLineColor.getPlotLineColor(GDefaults.DEFAULT_GRIDLINE_COLOR, "x"),
            CompositeValue.Type.DEFAULT);
         plotDesc.setYGridColor(
            ChartLineColor.getPlotLineColor(GDefaults.DEFAULT_GRIDLINE_COLOR, "y"),
            CompositeValue.Type.DEFAULT);
         plotDesc.setFacetGridColor(GDefaults.DEFAULT_LINE_COLOR, CompositeValue.Type.DEFAULT);
         plotDesc.setDiagonalColor(
            ChartLineColor.getPlotLineColor(GDefaults.DEFAULT_GRIDLINE_COLOR, "diagonal"),
            CompositeValue.Type.DEFAULT);
         plotDesc.setQuadrantColor(
            ChartLineColor.getPlotLineColor(GDefaults.DEFAULT_GRIDLINE_COLOR, "quadrant"),
            CompositeValue.Type.DEFAULT);
         // null, so the server property is read again at render
         plotDesc.setEmptyColor(null, CompositeValue.Type.DEFAULT);
         plotDesc.setParetoLineColor(CategoricalColorFrame.COLOR_PALETTE.get(0),
                                     CompositeValue.Type.DEFAULT);

         plotDesc.getTextFormat().getDefaultFormat().setColor(GDefaults.DEFAULT_TEXT_COLOR);

         getChartDescriptor().getLegendsDescriptor().setBorderColor(
            GDefaults.DEFAULT_LINE_COLOR, CompositeValue.Type.DEFAULT);
      }

      // only a deliberate restyle into a modern mark; a restore or a move to classic keeps it
      if(ctx.transition && ctx.modern) {
         getChartDescriptor().getLegendsDescriptor().setSeededComparisonLegend(true);
         getChartDescriptor().getLegendsDescriptor().setSeededNodeLegend(true);
      }

      // the legend frame, on both branches, so a re-seed without a render holds the right tier
      seedLegendBorder(getChartDescriptor(), ctx);
      // a script-made runtime copy, which the render prefers; its user tier stays
      seedLegendBorder(getRTChartDescriptor(), ctx);
      seedLegendAlignment(getChartDescriptor(), ctx);
      seedLegendAlignment(getRTChartDescriptor(), ctx);

      // seedPalette is total across the mark, so no ctx.modern check is needed here
      seedColorPalette(ctx);
      seedShapeLists(ctx);
      // only a marked chart saves its seeded tiers
      getChartDescriptor().setSaveDefaults(ctx.modern);

      ResolvedChartType now = ResolvedChartType.of(getVSChartInfo());
      seedTypeDefaults(ctx, now);
      seededType = now;
      seededLegendKey = VSChartTypeDefaults.legendBindingKey(getVSChartInfo());
   }

   @Override
   protected Insets defaultPadding(VizContext ctx) {
      return VSDensityDefaults.chartPadding(ctx);
   }

   // about half the default axis label height (11px font), the part of the top y-axis label
   // that rises above the first gridline
   private static final int TOP_LABEL_OVERHANG = 6;

   /**
    * The padding the chart is laid out, drawn and positioned with. It is the author's padding,
    * except that a marked chart whose title is hidden takes extra top space: the top y-axis
    * label is centred on the first gridline, so half its height sticks out above the plot and
    * would otherwise eat into the top padding, leaving it visibly tighter than the bottom. With
    * the title shown the title sits above the plot and absorbs the overhang. Unmarked (legacy)
    * charts are untouched. Always a copy, never the stored instance.
    */
   public Insets getLayoutPadding() {
      Insets padding = getPadding();

      if(padding == null) {
         return null;
      }

      padding = (Insets) padding.clone();
      padding.top += getTopLabelOverhang();

      return padding;
   }

   /**
    * The extra top padding getLayoutPadding adds for the top y-axis label, 0 when none is added.
    * With a y title row the row owns the space above the plot, so no extra space is added.
    */
   public int getTopLabelOverhang() {
      return getVizMark() != null && !isTitleVisible() && !hasYTitleLane() ?
         TOP_LABEL_OVERHANG : 0;
   }

   /**
    * Check whether a marked chart draws a y or y2 title as a row above the plot. The descriptor
    * is all that is known here: a title the layout drops (empty text, small chart, non-rectangular
    * coordinate) still counts.
    */
   private boolean hasYTitleLane() {
      ChartDescriptor desc = getChartDescriptor();
      TitlesDescriptor titles = desc == null ? null : desc.getTitlesDescriptor();

      if(getVizMark() == null || titles == null) {
         return false;
      }

      // a chart type that keeps the rotated strip has no row (an unknown type is assumed to)
      VSChartInfo cinfo = getVSChartInfo();

      if(cinfo != null && !GraphGenerator.isLaneChart(cinfo)) {
         return false;
      }

      TitleDescriptor y = titles.getYTitleDescriptor();
      TitleDescriptor y2 = titles.getY2TitleDescriptor();
      return y != null && y.isVisible() || y2 != null && y2.isVisible();
   }

   /**
    * Adds the chart's text, plot, legend, axis, shape and colour slots.
    */
   @Override
   protected List<ChromeSlot> chromeSlots() {
      List<ChromeSlot> slots = new ArrayList<>(formatSlots());
      slots.addAll(ChartChromeSlots.of(this));
      return slots;
   }

   /**
    * The format and padding slots, without the chart's own.
    */
   List<ChromeSlot> formatSlots() {
      return super.chromeSlots();
   }

   /**
    * The object font also resets whole: chart text takes it as its default.
    */
   @Override
   protected boolean resetsWholeFont(TableDataPath path) {
      return OBJECTPATH.equals(path) || super.resetsWholeFont(path);
   }

   /**
    * Writes the mark-appropriate palette onto every bound colour aesthetic, so Modernize and Revert
    * keep the chart's colours in step with the rest of its chrome: the categorical palette on every
    * call, and the measure-to-colour ramp on a mark transition only. It also moves each measure's
    * default colour by palette position.
    */
   private void seedColorPalette(VizContext ctx) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      seedMeasureColors(info, ctx);

      // the chart-level ramp, as the aesthetic-ref ramps below: a mark transition only
      if(ctx.transition && isOtherMarkSeededLinearFrame(info.getColorFrameWrapper(), ctx)) {
         info.setColorFrame(VSChartPaletteDefaults.defaultLinearFrame(ctx));
      }

      // a contour moving to a modern mark draws its seeded Teal in reverse on dark
      if(ctx.transition && ctx.modern && GraphTypes.isContour(info.getChartType())) {
         VSChartPaletteDefaults.markDarkDirection(info.getColorFrameWrapper(), ctx);
      }

      for(boolean runtime : new boolean[]{ false, true }) {
         for(AestheticRef ref : info.getAestheticRefs(runtime)) {
            seedColorFrame(ref, ctx);
         }
      }

      // A relation chart keeps a VSDimensionRef-backed node color out of getAestheticRefs() so
      // its dimension stays out of the GROUP BY, so the loop above cannot reach it and a tree
      // chart's node colors would be the one binding Modernize and Revert never repaint.
      // GraphUtil.fixVisualFrames0 carries the same branch for the same reason. Seeding is
      // idempotent, so this is unguarded rather than repeating that exclusion's own test - a
      // measure-backed node color the loop already reached simply takes the same write twice.
      if(info instanceof RelationChartInfo) {
         seedColorFrame(((RelationChartInfo) info).getNodeColorField(), ctx);
      }
   }

   // swaps each categorical shape list that is a default; an author's list stays
   private void seedShapeLists(VizContext ctx) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      for(boolean runtime : new boolean[]{ false, true }) {
         for(AestheticRef ref : info.getAestheticRefs(runtime)) {
            seedShapeList(ref, ctx);
         }

         for(ChartRef ref : info.getBindingRefs(runtime)) {
            if(ref instanceof ChartAggregateRef) {
               seedShapeList(((ChartAggregateRef) ref).getShapeField(), ctx);
            }
         }
      }

      seedShapeList(info.getShapeField(), ctx);
   }

   private void seedShapeList(AestheticRef ref, VizContext ctx) {
      if(ref != null && ref.getVisualFrame() instanceof CategoricalShapeFrame) {
         ModernShapes.swap((CategoricalShapeFrame) ref.getVisualFrame(), ctx.modern);
      }
   }

   // moves each static default colour to the same position in the mark's palette
   private void seedMeasureColors(VSChartInfo info, VizContext ctx) {
      // the classic branch reads the modern milestone slot before the mapping moves it
      if(!ctx.modern) {
         seedMilestoneColor(info, ctx);
      }

      for(boolean runtime : new boolean[]{ false, true }) {
         for(ChartRef ref : info.getBindingRefs(runtime)) {
            if(ref instanceof ChartAggregateRef) {
               reseatStaticDefault(((ChartAggregateRef) ref).getColorFrameWrapper(), ctx);
            }
         }
      }

      if(ctx.modern) {
         seedMilestoneColor(info, ctx);
      }

      seedNodeColor(info, ctx);
   }

   // a modern Gantt milestone on slot one takes the second slot, off the bars' colour; a classic
   // one on the modern second slot goes back to the classic slot one
   private void seedMilestoneColor(VSChartInfo info, VizContext ctx) {
      if(!(info instanceof GanttChartInfo)) {
         return;
      }

      GanttChartInfo gantt = (GanttChartInfo) info;
      Color slotOne = VSChartPaletteDefaults.staticPalette(ctx)[0];

      for(boolean runtime : new boolean[]{ false, true }) {
         ChartRef ref = runtime ? gantt.getRTMilestoneField() : gantt.getMilestoneField();

         if(!(ref instanceof ChartAggregateRef) ||
            !(((ChartAggregateRef) ref).getColorFrameWrapper() instanceof StaticColorFrameWrapper))
         {
            continue;
         }

         ChartAggregateRef milestone = (ChartAggregateRef) ref;
         StaticColorFrameWrapper sw = (StaticColorFrameWrapper) milestone.getColorFrameWrapper();

         if(ctx.modern && slotOne.equals(sw.getDefaultColor())) {
            GraphUtil.fixMilestoneColor(milestone, gantt, runtime, ctx);
         }
         else if(!ctx.modern &&
            VSChartPaletteDefaults.isModernSecondSlotColor(sw.getDefaultColor()))
         {
            sw.setDefaultColor(slotOne);
         }
      }
   }

   // the relation node frame; a fresh relation info starts it at the classic slot one
   private void seedNodeColor(VSChartInfo info, VizContext ctx) {
      if(info instanceof RelationChartInfo) {
         reseatStaticDefault(((RelationChartInfo) info).getNodeColorFrameWrapper(), ctx);
      }
   }

   private void reseatStaticDefault(ColorFrameWrapper wrapper, VizContext ctx) {
      if(wrapper instanceof StaticColorFrameWrapper) {
         StaticColorFrameWrapper sw = (StaticColorFrameWrapper) wrapper;
         sw.setDefaultColor(VSChartPaletteDefaults.reseatStaticColor(sw.getDefaultColor(), ctx));
      }
   }

   private void seedColorFrame(AestheticRef ref, VizContext ctx) {
      if(ref != null && ref.getVisualFrame() instanceof CategoricalColorFrame) {
         CategoricalColorFrame ccf = (CategoricalColorFrame) ref.getVisualFrame();
         ccf.setDefaultColors(VSChartPaletteDefaults.seedPalette(ctx));
         // a per-value color outranks the palette, so the ones a render derived from the old
         // palette have to go or they keep rendering for the rest of the session
         ccf.clearDerivedColors();
      }
      // "use column values as colors": a value that is not a color falls back to the first slot.
      // The frame is not saved, so a reopened chart gets the fallback from ChartFormatDefaults
      // at render; this keeps it right in the session, and puts the classic one back on a Revert
      else if(ref != null && ref.getVisualFrame() instanceof ColorValueColorFrame) {
         ((ColorValueColorFrame) ref.getVisualFrame()).setDefaultColor(
            VSChartPaletteDefaults.seedPalette(ctx)[0]);
      }
      // transition only, unlike the categorical branch above: this one replaces the frame
      // outright, and the house ramps are offered to a classic chart too, so on the restore
      // path - which runs on every state and bookmark restore - it would silently discard a
      // deliberate Teal. A Modernize or a Revert is the only moment the seeded default is
      // stale by definition
      else if(ctx.transition && ref != null
         && isOtherMarkSeededLinearFrame(ref.getVisualFrameWrapper(), ctx))
      {
         ref.setVisualFrame(VSChartPaletteDefaults.defaultLinearFrame(ctx));
      }
   }

   /**
    * Whether frame is exactly the linear ramp the *other* mark seeds by default - Blues on a
    * chart becoming modern, Teal on a chart becoming legacy. A ramp the author picked deliberately
    * is some other class (Spectral, Amber, Variance, a gradient, ...) and is left alone, whatever
    * its changed flag says: linear-color-pane never sets that flag, so keying on it would discard
    * real choices on the first revert after upgrade.
    *
    * An author's pick is flagged on its wrapper, so even a Teal or Blues pick is kept.
    *
    * Only a mark transition may ask: the other mark's default is a class an author of a chart on
    * *this* mark can equally have chosen, so outside a transition there is nothing to distinguish
    * the two and the caller must not guess.
    */
   private static boolean isOtherMarkSeededLinearFrame(VisualFrameWrapper wrapper,
                                                        VizContext ctx)
   {
      if(wrapper instanceof LinearColorFrameWrapper
         && ((LinearColorFrameWrapper) wrapper).isAuthorRamp())
      {
         return false;
      }

      VisualFrame frame = wrapper == null ? null : wrapper.getVisualFrame();

      if(!(frame instanceof LinearColorFrame)) {
         return false;
      }

      Class<?> otherMarkDefault = ctx.modern ? BluesColorFrame.class : TealColorFrame.class;
      return frame.getClass() == otherMarkDefault;
   }

   /**
    * The smoothLines a legacy chart of this type carries: on for non-step Area, Area Stack and
    * Circular Network, off otherwise. Design types and design multi-styles only - an AUTO chart
    * whose runtime type is Area never had the type default applied, so resolving AUTO here would
    * write a value no legacy chart holds, and a chart date comparison has forced into runtime
    * multi-styles is still single-style by design. Multi-style charts carry a type per measure, so
    * the aggregates are checked too.
    */
   private boolean legacySmoothLines() {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return false;
      }

      if(GraphTypes.isSmoothLinesDefault(info.getChartType())) {
         return true;
      }

      return info.isMultiStyles(true)
         && (anySmoothLinesAggregate(info.getXFields())
            || anySmoothLinesAggregate(info.getYFields()));
   }

   private static boolean anySmoothLinesAggregate(ChartRef[] refs) {
      if(refs == null) {
         return false;
      }

      for(ChartRef ref : refs) {
         if(ref instanceof ChartAggregateRef
            && GraphTypes.isSmoothLinesDefault(((ChartAggregateRef) ref).getChartType()))
         {
            return true;
         }
      }

      return false;
   }

   // smoothing that differs from the type's classic default is the author's
   private boolean derivedUserSmoothLines() {
      PlotDescriptor plot = plotOf(desc);
      return plot != null && plot.isSmoothLines() != legacySmoothLines();
   }

   // a radius with no stored flag is the author's
   private boolean derivedUserBarCornerRadius() {
      PlotDescriptor plot = plotOf(desc);
      return plot != null && plot.getBarCornerRadius() != 0;
   }

   // the legends' layout decides; the render re-resolves it after a layout change
   private static void seedLegendBorder(ChartDescriptor desc, VizContext ctx) {
      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();

      if(legends != null) {
         legends.setBorder(VSChartChromeDefaults.legendBorder(ctx, legends.getLayout()),
                           CompositeValue.Type.DEFAULT);
      }
   }

   // a modern top or bottom legend starts at the plot's left edge; unset is today's layout
   private static void seedLegendAlignment(ChartDescriptor desc, VizContext ctx) {
      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();

      if(legends != null) {
         legends.setAlignment(ctx.modern ? GraphConstants.LEFT_ALIGNMENT : 0,
                              CompositeValue.Type.DEFAULT);
      }
   }

   /**
    * Re-seed a marked chart's axis lines for its current type.
    */
   public void reseedAxisLines() {
      if(getVizMark() != null) {
         seedAxisLines(VizContext.of(this), ResolvedChartType.of(getVSChartInfo()));
      }
   }

   private void seedAxisLines(VizContext ctx, ResolvedChartType type) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      boolean v = ctx.modern ? VSChartTypeDefaults.valueAxisLineVisible(type) : true;
      seedAxisLine(info.getAxisDescriptor(), v);
      seedAxisLine(info.getAxisDescriptor2(), v);
      // script-made runtime copies, which the render prefers
      seedAxisLine(info.getRTAxisDescriptor(), v);
      seedAxisLine(info.getRTAxisDescriptor2(), v);

      // the runtime refs too, as an update clones them before the type re-seed runs
      for(ChartRef[] refs : new ChartRef[][] { info.getXFields(), info.getYFields(),
                                               info.getRTXFields(), info.getRTYFields() }) {
         for(ChartRef ref : refs == null ? new ChartRef[0] : refs) {
            if(ref != null) {
               boolean line = ref.isMeasure() ? v : true;
               seedAxisLine(ref.getAxisDescriptor(), line);

               if(ref instanceof VSChartRef vref) {
                  seedAxisLine(vref.getRTAxisDescriptor(), line);
               }
            }
         }
      }
   }

   private static void seedAxisLine(AxisDescriptor desc, boolean visible) {
      if(desc != null && !desc.isUserLineVisible()) {
         desc.setLineVisible(visible);
      }
   }

   // the chart's own value axis, which a candle's panels scale by
   private void seedSharedRange(VizContext ctx, ResolvedChartType type) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      boolean shared = !ctx.modern || VSChartTypeDefaults.sharedRange(type);
      seedSharedRange(info.getAxisDescriptor(), shared);
      // a script-made runtime copy, which the render prefers
      seedSharedRange(info.getRTAxisDescriptor(), shared);
   }

   private static void seedSharedRange(AxisDescriptor desc, boolean shared) {
      if(desc != null && !desc.isUserSharedRange()) {
         desc.setSharedRange(shared);
      }
   }

   private void seedAxisTitles(VizContext ctx, ResolvedChartType type) {
      seedAxisTitles(getChartDescriptor(), ctx, type);
      // a script-made runtime copy, which the render prefers; its user tier stays
      seedAxisTitles(getRTChartDescriptor(), ctx, type);
   }

   private static void seedAxisTitles(ChartDescriptor desc, VizContext ctx,
                                      ResolvedChartType type)
   {
      TitlesDescriptor titles = desc == null ? null : desc.getTitlesDescriptor();

      if(titles == null) {
         return;
      }

      seedAxisTitle(titles.getXTitleDescriptor(), "x", ctx, type);
      seedAxisTitle(titles.getX2TitleDescriptor(), "x2", ctx, type);
      seedAxisTitle(titles.getYTitleDescriptor(), "y", ctx, type);
      seedAxisTitle(titles.getY2TitleDescriptor(), "y2", ctx, type);
   }

   private static void seedAxisTitle(TitleDescriptor title, String axis, VizContext ctx,
                                     ResolvedChartType type)
   {
      if(title != null) {
         // an author's text keeps its title
         boolean visible = !ctx.modern || VSChartTypeDefaults.axisTitleVisible(type, axis)
            || title.isUserTitle();
         title.setVisible(visible, CompositeValue.Type.DEFAULT);
      }
   }

   @Override
   public void clearBinding() {
      super.clearBinding();
      cinfo = new DefaultVSChartInfo();
   }

   /**
    * Set brushing selections.
    * @param bselection the specified brushing selections.
    */
   public int setBrushSelection(VSSelection bselection) {
      if(!Tool.equals(this.bselection, bselection)) {
         this.bselection = bselection;
         return VSAssembly.INPUT_DATA_CHANGED | VSAssembly.OUTPUT_DATA_CHANGED;
      }

      return 0;
   }

   /**
    * Get brushing selections.
    * @return the brushing selections.
    */
   public VSSelection getBrushSelection() {
      return bselection;
   }

   /**
    * Get the brush condition list.
    * @param expothers true to expand 'Others' into individual items.
    */
   public ConditionList getBrushConditionList(ColumnSelection cols, boolean expothers) {
      VSSelection selection = getBrushSelection();

      if(!expothers && selection != null) {
         VSSelection parent = selection;
         selection = selection.getOrigSelection();
         // bc
         selection = selection == null ? parent : selection;
      }

      ConditionList conds = getConditionList(selection, cols);

      // for backward compatibility
      if(conds == null && selection != null) {
         if(!selection.isEmpty()) {
            LOG.info("Discard brush for backward compatibility");
         }

         setBrushSelection(null);
      }

      return conds;
   }

   /**
    * Set zoom selections.
    */
   public int setZoomSelection(VSSelection zselection) {
      if(!Tool.equals(this.zselection, zselection)) {
         this.zselection = zselection;
         return VSAssembly.INPUT_DATA_CHANGED;
      }

      return 0;
   }

   /**
    * Get zoom selections.
    */
   public VSSelection getZoomSelection() {
      return zselection;
   }

   /**
    * Set exclude selections.
    */
   public int setExcludeSelection(VSSelection xselection) {
      if(!Tool.equals(this.xselection, xselection)) {
         this.xselection = xselection;
         return VSAssembly.INPUT_DATA_CHANGED;
      }

      return 0;
   }

   /**
    * Get exclude selections.
    */
   public VSSelection getExcludeSelection() {
      return xselection;
   }

   /**
    * Get the zoom condition list.
    */
   public ConditionList getZoomConditionList(ColumnSelection cols) {
      return getZoomConditionList(cols, null);
   }

   /**
    * Get the zoom condition list.
    * @param cols the specified column selection.
    * @param replacer applied to the zoom and the exclude condition lists before the exclude
    *                 list is negated, e.g. to replace named group names with their members.
    *                 The exclude list must be negated on the member values: on a group name,
    *                 the null-safe "or is null" that the negation adds would keep the null
    *                 rows a group claims. Null for no replacement.
    */
   public ConditionList getZoomConditionList(ColumnSelection cols,
                                             UnaryOperator<ConditionList> replacer)
   {
      VSSelection zselection = getZoomSelection();
      VSSelection xselection = getExcludeSelection();
      ConditionList zconds = getConditionList(zselection, cols);
      ConditionList xconds = getConditionList(xselection, cols);

      if(replacer != null) {
         if(zconds != null && !zconds.isEmpty()) {
            zconds = replacer.apply(zconds);
         }

         if(xconds != null && !xconds.isEmpty()) {
            xconds = replacer.apply(xconds);
         }
      }

      if(zconds == null) {
         zconds = new ConditionList();
      }

      if(xconds != null && !xconds.isEmpty()) {
         xconds = ConditionUtil.negate(xconds);
      }

      if(!zconds.isEmpty() && xconds != null && !xconds.isEmpty()) {
         // need ident?
         if(zconds.getSize() > 1) {
            zconds.indent(1);
         }

         // need indent?
         if(xconds.getSize() > 1) {
            xconds.indent(1);
         }

         zconds.append(new JunctionOperator(JunctionOperator.AND, 0));

         for(int i = 0; i < xconds.getSize(); i++) {
            zconds.append(xconds.getItem(i));
         }
      }
      else if(zconds.isEmpty()) {
         zconds = xconds;
      }

      if(zconds != null) {
         zconds.validate();
      }

      return zconds == null || zconds.isEmpty() ? null : zconds;
   }

   /**
    * Get the condition list from a selection.
    * @param selection the specified selection.
    * @param cols the specified column selection.
    */
   public ConditionList getConditionList(VSSelection selection, ColumnSelection cols) {
      if(selection == null || selection.isEmpty() || cinfo == null) {
         return null;
      }

      // multi aesthetic, ignore performance enhance, otherwise will
      // cause different result with same selection but different selection
      // AssetUtil.filter is not enhanced well.
      // also ignore for treemap since the relationship between different layers (e.g. sunburst)
      // need to be reflected in condition.
      if(cinfo.isMultiStyles() || GraphTypes.isTreemap(cinfo.getChartType())) {
         return createNoneSelectionCondition(selection, cols);
      }

      int range = selection.getRange();

      synchronized(cinfo) {
         switch(range) {
         case VSSelection.NONE_RANGE:
            return createNoneSelectionCondition(selection, cols);
         case VSSelection.PHYSICAL_RANGE:
            return createPhysicalRangeCondition(selection, cols);
         default:
            return createLogicalRangeCondition(selection, cols);
         }
      }
   }

   /**
    * Check if selection across multi measures.
    */
   private boolean selectionCrossMeasures(VSSelection selection) {
      Set<String> ofields = null;

      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);

         if(point == null) {
            continue;
         }

         Set<String> fields = new HashSet<>();

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue pair = point.getValue(j);

            if(pair == null) {
               continue;
            }

            String field = pair.getFieldName();
            fields.add(field);
         }

         if(fields.size() <= 0) {
            continue;
         }

         if(ofields == null) {
            ofields = fields;
            continue;
         }

         if(!ofields.equals(fields)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Create condition list for logical range selection.
    * @param selection the specified selection.
    * @param cols the specified column selection.
    */
   private ConditionList createNoneSelectionCondition(VSSelection selection, ColumnSelection cols) {
      if(selection == null || selection.isEmpty()) {
         return null;
      }

      List<ConditionList> list = new ArrayList<>();

      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);
         ConditionList conds = new ConditionList();

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue pair = point.getValue(j);
            ConditionItem citem = createCondition(pair, 0, cols);

            if(citem == null) {
               continue;
            }

            if(conds.getSize() > 0) {
               JunctionOperator op = new JunctionOperator(JunctionOperator.AND, 0);
               conds.append(op);
            }

            conds.append(citem);
         }

         if(conds.getSize() > 0) {
            list.add(conds);
         }
      }

      if(list.size() == 0) {
         return null;
      }

      return ConditionUtil.mergeConditionList(list, JunctionOperator.OR);
   }

   /**
    * Create condition list for physical range, here use tree structure to
    * build efficient condition list, here is a sample illustrates the
    * transformation:
    * (a && b && c) || (a && b && d) || (a && e && f)
    * = a && ((b && [c..d]) || (e && f))
    * @param selection the specified selection.
    * @param cols the specified column selection.
    */
   private ConditionList createPhysicalRangeCondition0(VSSelection selection,
                                                       ColumnSelection cols)
   {
      if(selection == null || selection.isEmpty()) {
         return null;
      }

      List<String> dims = getDimensionName();
      XNode root = new XNode("root");
      XNode parent;

      for(int i = 0; i < selection.getPointCount(); i++) {
         parent = root;
         VSPoint point = selection.getPoint(i);

         if(point == null) {
            continue;
         }

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue pair = point.getValue(j);

            if(pair == null) {
               continue;
            }

            XNode node = new XNode(i + "-" + j);
            node.setValue(pair);
            // here depend on the selection structure, it must be
            // composed from outer dimension to inner dimension
            parent = insertNode(parent, node, dims);
         }
      }

      ConditionList conds = new ConditionList();
      buildCondition(root, conds, cols, 1);
      conds = ConditionUtil.shrinkCondition(conds);
      return conds;
   }

   /**
    * Convert tree to condition.
    */
   private void buildCondition(XNode node, ConditionList conds,
                               ColumnSelection cols, int level) {
      if(level > 1 && node.getChildCount() > 0) {
         JunctionOperator op = new JunctionOperator(
            JunctionOperator.AND, level - 1);
         conds.append(op);
      }

      // when all child without child, we can use one of
      boolean useOneOf = true;
      Map<String, Set<Object>> f2vals = new HashMap<>();
      Map<String, ConditionItem> f2conds = new HashMap<>();
      Set<String> failed = new HashSet<>();

      for(int i = 0; i < node.getChildCount(); i++) {
         XNode child = node.getChild(i);

         if(child.getChildCount() > 0) {
            useOneOf = false;
            break;
         }

         VSFieldValue pair = (VSFieldValue) child.getValue();
         String field = pair.getFieldName();
         ConditionItem citem = createCondition(pair, level, cols);
         Condition cond = citem.getCondition();

         // for null, we could not convert it to in
         if(cond.getOperation() == XCondition.NULL) {
            failed.add(field);
         }

         f2conds.putIfAbsent(field, citem);
         Set<Object> vals = f2vals.computeIfAbsent(field, k -> new HashSet<>());
         Object val = cond.getValue(0);
         vals.add(val);
      }

      Set<String> processed = new HashSet<>();

      for(int i = 0; i < node.getChildCount(); i++) {
         XNode child = node.getChild(i);
         VSFieldValue pair = (VSFieldValue) child.getValue();
         String field = pair.getFieldName();
         Set<Object> vals = f2vals.get(field);
         ConditionItem oneOfItem = f2conds.get(field);
         boolean oneOf = useOneOf && !failed.contains(field) && vals != null &&
            vals.size() > 1 && oneOfItem != null;

         if(oneOf && processed.contains(field)) {
            continue;
         }

         if(i > 0) {
            JunctionOperator op = new JunctionOperator(
               JunctionOperator.OR, level - 1);
            conds.append(op);
         }

         if(oneOf) {
            processed.add(field);
            Condition ncond = oneOfItem.getCondition();
            ncond.setOperation(XCondition.ONE_OF);
            ncond.removeAllValues();

            for(Object val : vals) {
               ncond.addValue(val);
            }

            conds.append(oneOfItem);
            continue;
         }

         ConditionItem citem = createCondition(pair, level, cols);
         conds.append(citem);
         buildCondition(child, conds, cols, level + 1);
      }
   }

   /**
    * Append a node the parent.
    */
   private XNode insertNode(XNode parent, XNode node, List<String> dims) {
      VSFieldValue pair = (VSFieldValue) node.getValue();
      String field = pair.getFieldName();
      boolean isDim = dims.contains(field);

      for(int i = 0; i < parent.getChildCount(); i++) {
         XNode child = parent.getChild(i);
         VSFieldValue cpair = (VSFieldValue) child.getValue();

         if(Tool.equals(pair, cpair)) {
            return isDim ? child : parent;
         }
      }

      parent.addChild(node);
      return node;
   }

   /**
    * Create dimension name.
    */
   private List<String> getDimensionName() {
      List<String> names = new ArrayList<>();
      VSDataRef[] refs = cinfo.getRTFields();

      for(VSDataRef ref : refs) {
         if(ref instanceof XDimensionRef) {
            String name = ref.getFullName();

            if(!names.contains(name)) {
               names.add(name);
            }
         }
      }

      return names;
   }

   /**
    * Create condition list for physical range.
    * @param selection the specified selection.
    * @param cols the specified column selection.
    */
   private ConditionList createPhysicalRangeCondition(VSSelection selection, ColumnSelection cols) {
      if(selection == null || selection.isEmpty()) {
         return null;
      }

      PRComparator comp = new PRComparator(selection);
      ConditionList conds = new ConditionList();
      selection.sort(comp);
      VSPoint lpoint = null;
      String[] arr = comp.getFields();

      // here is a sample illustrates the transformation:
      // (a && b && c) || (a && b && d) || (a && e && f)
      // = a && ((b && [c..d]) || (e && f))
      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);
         int lvl = comp.getGroupLevel(lpoint, point);

         // first row
         if(lpoint == null) {
            for(int j = 0; j < arr.length; j++) {
               VSFieldValue pair = point.getValue(arr[j]);
               ConditionItem citem = createCondition(pair, 0, cols);

               if(citem == null) {
                  continue;
               }

               if(conds.getSize() > 0) {
                  JunctionOperator op = new JunctionOperator(JunctionOperator.AND, (j - 1) * 2 + 1);
                  conds.append(op);
               }

               conds.append(citem);
            }
         }
         // same row
         else if(lvl == arr.length) {
            continue;
         }
         // normal row
         else {
            for(int j = lvl; j < arr.length; j++) {
               VSFieldValue pair = point.getValue(arr[j]);
               ConditionItem citem = createCondition(pair, 0, cols);
               JunctionOperator op;

               if(citem == null) {
                  continue;
               }

               if(j == lvl) {
                  op = new JunctionOperator(JunctionOperator.OR, lvl * 2);
                  conds.append(op);
               }
               else {
                  op = new JunctionOperator(JunctionOperator.AND, (j - 1) * 2 + 1);
                  conds.append(op);
               }

               conds.append(citem);
            }
         }

         lpoint = point;
      }

      // convert or to in if possible
      convertOr2In(conds, (arr.length - 1) * 2);
      // validate condition items
      conds.validate(false);
      return conds.isEmpty() ? null : conds;
   }

   /**
    * Convert or to in.
    */
   private void convertOr2In(ConditionList conds, int level) {
      int end = -1;

      // iterate junction from end to start
      for(int i = conds.getSize() - 2; i >= 0; i -= 2) {
         JunctionOperator op = conds.getJunctionOperator(i);
         int start;

         // same level(last)/op(or)
         if(op.getJunction() == JunctionOperator.OR && op.getLevel() == level) {
            // no end? initialize end
            if(end == -1) {
               end = i;
            }

            // first one? perform replacement
            if(i == 1) {
               start = i;
            }
            // middle one? continue
            else {
               continue;
            }
         }
         // different level/op
         else {
            start = i + 2;
         }

         // perform replacement
         if(start >= 0 && end >= start) {
            ConditionItem first = conds.getConditionItem(start - 1);
            ConditionItem nitem = (ConditionItem) first.clone();
            Condition ncond = nitem.getCondition();
            ncond.setOperation(XCondition.ONE_OF);
            ncond.removeAllValues();
            boolean success = true;

            for(int j = start - 1; j <= end + 1; j += 2) {
               ConditionItem citem = conds.getConditionItem(j);
               Condition cond = citem.getCondition();

               // for null, we could not convert it to in
               if(cond.getOperation() == XCondition.NULL ||
                  // @by yanie: bug1421999533635
                  // Since bug1420530104336, between is used insteadof equal
                  // to compare float values, between cannot be merged to in
                  cond.getOperation() == XCondition.BETWEEN)
               {
                  success = false;
                  break;
               }

               Object val = cond.getValue(0);
               ncond.addValue(val);
            }

            // replace the or-ed items with one in-ed item
            if(success) {
               for(int j = end + 1; j >= start; j--) {
                  conds.remove(j);
               }

               conds.setItem(start - 1, nitem);
            }
         }

         end = -1;
      }
   }

   /**
    * Check if selection is valid in the given column selection.
    */
   public boolean isSelectionValid(VSSelection selection, ColumnSelection cols) {
      if(selection == null) {
         return true;
      }

      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue pair = point.getValue(j);
            DataRef ref = getDataRef(pair);

            if(ref == null) {
               continue;
            }

            // measure?
            if(ref instanceof VSAggregateRef) {
               AggregateRef aggregate =
                  ((VSAggregateRef) ref).createAggregateRef(cols);

               if(aggregate == null || aggregate.getDataRef() == null) {
                  return false;
               }
            }
            // dimension?
            else {
               GroupRef group = ((VSDimensionRef) ref).createGroupRef(cols);

               if(group == null || group.getDataRef() == null) {
                  return false;
               }
            }
         }
      }

      return true;
   }

   /**
    * Create a condition by the specified field value and level.
    */
   private ConditionItem createCondition(VSFieldValue pair, int level, ColumnSelection cols) {
      DataRef ref = getDataRef(pair);

      if(ref == null || (ref instanceof VSChartAggregateRef &&
         ((VSChartAggregateRef) ref).isDiscrete()) )
      {
         return null;
      }

      // a measure is computed (summed in a different order by the database), a dimension is a
      // value of the data and is selected by its own text
      boolean measure = ref instanceof VSAggregateRef;

      // measure?
      if(ref instanceof VSAggregateRef) {
         AggregateRef aggregate = ((VSAggregateRef) ref).createAggregateRef(cols);

         if(aggregate == null) {
            return null;
         }

         ref = aggregate.getDataRef();
      }
      // dimension?
      else {
         GroupRef group = ((VSDimensionRef) ref).createGroupRef(cols);

         if(group == null) {
            return null;
         }

         ref = group.getDataRef();
      }

      String dtype = ref.getDataType();

      // handle time column type (49878) (50021).
      if(XSchema.isDateType(dtype) && ref instanceof ColumnRef &&
         ((ColumnRef) ref).getDataRef() instanceof DateRangeRef)
      {
         dtype = ((DateRangeRef) ((ColumnRef) ref).getDataRef()).getOriginalType();
      }

      Object val = pair.getFieldValue().getObject(dtype);

      if(val == null && !pair.isNullValueIsObjectNull()) {
         val = pair.getFieldValue().getValue();
      }

      // bug #83007: a decimal value is not parsed by getObject() and stays a string, which a
      // database such as PostgreSQL does not compare with a numeric column
      val = toDecimal(dtype, val);

      // bug #83008: a number with more digits than a double holds is selected by its exact
      // decimal, parsing it as a double (dtype double of a DECIMAL column) drops the digits
      java.math.BigDecimal exact = toExactDecimal(dtype, pair.getFieldValue());
      java.math.BigDecimal exact2 = toExactDecimal(dtype, pair.getFieldValue2());
      boolean exactDecimal = exact != null || exact2 != null;

      if(exact != null) {
         val = exact;
      }

      Object val2 = null;

      // val could be 'Others'
      if(val == null) {
         val = pair.getFieldValue().getValue();

         if(!"Others".equals(val)) {
            val = null;
         }
      }

      if(pair.getFieldValue2() != null) {
         val2 = exact2 != null ? exact2 :
            toDecimal(dtype, pair.getFieldValue2().getObject(dtype));
      }

      boolean convertType = true;

      if(XSchema.BOOLEAN.equals(dtype) && pair.isStringData()) {
         val = pair.getFieldValue().getValue();
         convertType = false;
      }

      boolean isModel = (ref.getRefType() & DataRef.CUBE_MODEL_DIMENSION) ==
         DataRef.CUBE_MODEL_DIMENSION;

      if(!isModel && (ref.getRefType() & DataRef.CUBE_DIMENSION) == DataRef.CUBE_DIMENSION) {
         // dimension member with no value is meaningless
         if(val == null) {
            return null;
         }
      }

      Condition cond = new Condition(dtype);
      int operation = val2 != null ? XCondition.BETWEEN : XCondition.EQUAL_TO;
      boolean isfloat = val instanceof Number &&
         ((Number) val).doubleValue() != ((Number) val).longValue();
      // bug #83089: the blank bar of a string dimension is the '' value, which is not the NULL
      // value (a separate bar). Select it by '' so that it does not select the NULL rows when
      // the condition is pushed to the database (IS NULL does not match '').
      boolean emptyString = "".equals(val) && XSchema.STRING.equals(dtype) &&
         (ref.getRefType() & DataRef.CUBE_DIMENSION) != DataRef.CUBE_DIMENSION;

      if(val == null || StringUtils.isEmpty(val) && !emptyString) {
         operation = XCondition.NULL;
      }
      else if(isfloat && !exactDecimal) {
         operation = XCondition.BETWEEN;

         // use between for float number to account for rounding error
         float moe = (float) 0.0001;

         if(XSchema.FLOAT.equals(dtype)) {
            float fval1 = ((Number) val).floatValue();
            float fval2 = val2 != null ? ((Number) val2).floatValue() : fval1;
            cond.addValue(fval1 - moe);
            cond.addValue(fval2 + moe);
         }
         else {
            double fval1 = ((Number) val).doubleValue();
            double fval2 = val2 != null ? ((Number) val2).doubleValue() : fval1;

            // Bug #83008, a value of the data is selected exactly: the text of a double or a
            // decimal cell is its own shortest text and parses back to the same value, so no
            // margin is needed; and a margin turns a bound into a text that a database which
            // binds a number that is not a Double as text (DB2; a Double is bound by setDouble) rounds
            // or truncates to a different number (1.0000001 + 16 ulps is tidied to 1). A Double bound
            // is compared by the database as it is typed by its expression, see ConditionListHandler.toDoubleField. The text of a float cell (e.g. 0.1) is a
            // float, not the double 0.1, so the bound is the double that is exactly that
            // float, which is how a database and Condition compare a float with a double.
            // (a measure whose cell is a float, e.g. the none formula of a REAL column, is the same)
            if(pair.isFloatData()) {
               fval1 = toFloatValue(pair.getFieldValue(), fval1);
               fval2 = val2 != null ? toFloatValue(pair.getFieldValue2(), fval2) : fval1;
            }
            // a computed value only absorbs binary round-off (a few ulps); a fixed 1e-4 selected
            // neighbouring decimal values (e.g. 2.4999 and 2.5001 for 2.5)
            else if(measure) {
               fval1 -= doubleMargin(fval1);
               fval2 += doubleMargin(fval2);
            }

            cond.addValue(fval1);
            cond.addValue(fval2);
         }
      }
      else {
         cond.addValue(val);

         if(!StringUtils.isEmpty(val2)) {
            cond.addValue(val2);
         }
      }

      cond.setOperation(operation);
      // '' must not be converted to null
      cond.setConvertingType(convertType && !emptyString);

      if(GraphTypes.isBoxplot(cinfo.getChartType()) && pair.getFieldValue2() == null &&
         operation == XCondition.BETWEEN)
      {
         final String attr = ref.getAttribute().trim();
         ref = new ColumnRef(new AttributeRef(BoxDataSet.OUTLIER_PREFIX + attr));
      }

      return new ConditionItem(ref, cond, level);
   }

   // the most significant digits the text of a double has (Double.toString)
   private static final int MAX_DOUBLE_DIGITS = 17;
   // 2^53, from which a whole number is no longer safely a double: the database compares 2^53 and
   // 2^53 + 1 equal as doubles, so 2^53 itself is selected exactly too (bug #83757)
   private static final java.math.BigDecimal MAX_EXACT_DOUBLE_INTEGER =
      new java.math.BigDecimal(9007199254740992L);
   private static final java.util.regex.Pattern PLAIN_WHOLE_NUMBER =
      java.util.regex.Pattern.compile("[+-]?\\d+");

   /**
    * Get the exact decimal of a number text that has more significant digits than a double holds
    * (17), so that the digits are not lost by parsing it as a double (bug #83008). The text of a
    * double or a float cell never has more digits, so only the text of a decimal cell qualifies.
    * @param dtype the data type of the column.
    * @param value the text of the selected value, may be null.
    * @return the decimal, or null if the text is not such a number.
    */
   private static java.math.BigDecimal toExactDecimal(String dtype, VSValue value) {
      if(value == null || value.getValue() == null ||
         !XSchema.DOUBLE.equals(dtype) && !XSchema.DECIMAL.equals(dtype))
      {
         return null;
      }

      try {
         java.math.BigDecimal decimal = new java.math.BigDecimal(value.getValue().trim());

         if(decimal.stripTrailingZeros().precision() > MAX_DOUBLE_DIGITS) {
            return decimal;
         }

         // bug #83757: a whole number of 2^53 or more written in plain digits (the text of a decimal
         // cell; a double cell is written with an exponent) is not always a double (2^53 + 1),
         // parsing it as a double selects the rows of the neighbouring double
         String text = value.getValue().trim();

         if(PLAIN_WHOLE_NUMBER.matcher(text).matches() &&
            decimal.abs().compareTo(MAX_EXACT_DOUBLE_INTEGER) >= 0)
         {
            return decimal;
         }

         return null;
      }
      catch(NumberFormatException ex) {
         // not a number (e.g. Others)
         return null;
      }
   }

   /**
    * Convert a numeric string of a decimal column to a number. Other values are returned as is.
    */
   private static Object toDecimal(String dtype, Object val) {
      if(XSchema.DECIMAL.equals(dtype) && val instanceof String) {
         try {
            return new java.math.BigDecimal(((String) val).trim());
         }
         catch(NumberFormatException ignore) {
            // not a number (e.g. Others), keep the string
         }
      }

      return val;
   }

   /**
    * Get the double that is exactly the float the text of a float cell stands for. A float is
    * shown by its shortest float text (0.1 for the float nearest to 0.1), parsing it as a double
    * gives a different number than the cell (widened to a double) has.
    * @param value the text of the cell.
    * @param parsed the text parsed as a double, used when the text is not a number.
    */
   private static double toFloatValue(VSValue value, double parsed) {
      try {
         return Float.parseFloat(value.getValue().trim());
      }
      catch(NumberFormatException | NullPointerException ex) {
         return (float) parsed;
      }
   }

   /**
    * Get the margin used to absorb binary round-off of a double value (e.g. 0.1 + 0.2 vs 0.3).
    * It is a few ulps of the value, so for any magnitude double can resolve it stays far below
    * the step of a decimal column and never reaches the next stored value.
    */
   static double doubleMargin(double val) {
      return 16 * Math.ulp(val);
   }

   /**
    * Create condition list for logical range selection.
    * @param selection the specified selection.
    * @param cols the specified column selection.
    */
   private ConditionList createLogicalRangeCondition(VSSelection selection,
                                                     ColumnSelection cols)
   {
      if(selection == null || selection.isEmpty()) {
         return null;
      }

      Map<DataRef, RangeCondition> rmap = new HashMap<>(); // range condition map

      for(int i = 0; i < selection.getPointCount(); i++) {
         VSPoint point = selection.getPoint(i);

         for(int j = 0; j < point.getValueCount(); j++) {
            VSFieldValue pair = point.getValue(j);
            DataRef ref = getDataRef(pair);

            if(ref == null) {
               continue;
            }

            boolean measure = ref instanceof VSAggregateRef;

            // measure?
            if(ref instanceof VSAggregateRef) {
               AggregateRef aggregate = ((VSAggregateRef) ref).createAggregateRef(cols);
               ref = aggregate.getDataRef();
            }
            // dimension?
            else {
               GroupRef group = ((VSDimensionRef) ref).createGroupRef(cols);
               ref = group.getDataRef();
            }

            String dtype = ref.getDataType();
            Object val = pair.getFieldValue().getObject(dtype);
            java.math.BigDecimal exact = toExactDecimal(dtype, pair.getFieldValue());

            // bug #83008, a number with more digits than a double holds is kept exact
            if(exact != null) {
               val = exact;
            }

            // bug #83008, the bound of a float cell is the double that is exactly the float
            if(pair.isFloatData() && val instanceof Double) {
               val = toFloatValue(pair.getFieldValue(), (Double) val);
            }

            RangeCondition cc = rmap.get(ref);

            if(cc == null) {
               cc = new RangeCondition(measure && !pair.isFloatData());
               rmap.put(ref, cc);
            }

            cc.addObject(val);
         }
      }

      List<ConditionList> list = rmap.entrySet().stream()
         .map(e -> e.getValue().createConditionList(e.getKey()))
         .collect(Collectors.toList());

      if(list.size() == 0) {
         return null;
      }

      return ConditionUtil.mergeConditionList(list, JunctionOperator.AND);
   }

   /**
    * Get the index of an axis data ref.
    */
   private int indexOfAxisDataRef(String name, VSDataRef[] refs) {
      for(int i = 0; i < refs.length; i++) {
         if(refs[i].getFullName().equals(name)) {
            return i;
         }
      }

      return -1;
   }


   /**
    * Get the data ref from a field value.
    */
   public DataRef getDataRef(VSFieldValue val) {
      if(val == null) {
         return null;
      }

      VSChartInfo cinfo = getVSChartInfo();
      // include the relation chart node color/size dimension, which a legend item selects on
      VSDataRef[] refs = cinfo.getRTSelectionFields();
      DataRef ref = findDataRef(refs, val);

      if(ref != null) {
         return ref;
      }

      VSDataRef[] tempRefs = cinfo.getDcTempGroups();
      return findDataRef(tempRefs, val);
   }

   private DataRef findDataRef(VSDataRef[] refs, VSFieldValue val) {
      if(refs == null || refs.length == 0 || val == null) {
         return null;
      }

      for(VSDataRef ref : refs) {
         if(ref.getFullName().equals(val.getFieldName())) {
            return ref;
         }

         if(isRightField(ref, val.getFieldName())) {
            return ref;
         }

         if(ref instanceof XAggregateRef) {
            XAggregateRef aref = (XAggregateRef) ref;

            if(aref.getFullName(false).equals(val.getFieldName())) {
               return aref;
            }

            if(isRightField(aref, val.getFieldName())) {
               return aref;
            }
         }
      }

      return null;
   }

   /**
    * Check attribute with filed name for olap backward compatibility.
    */
   private boolean isRightField(DataRef ref, String fieldName) {
      if((ref.getRefType() & DataRef.CUBE) == DataRef.CUBE) {
         return ref.getAttribute().equals(fieldName);
      }

      return false;
   }

   /**
    * Set the xcube.
    * @param cube the specified xcube.
    */
   public void setXCube(XCube cube) {
      this.cube = cube;
   }

   /**
    * Get the xcube.
    * @return the xcube.
    */
   public XCube getXCube() {
      return cube;
   }

   /**
    * Set the chart data info.
    * @param info the chart data info.
    */
   public void setVSChartInfo(VSChartInfo info) {
      this.cinfo = info;
   }

   /**
    * Get the chart data info.
    * @return the chart data info.
    */
   public VSChartInfo getVSChartInfo() {
      // stamped on read, so every route that replaces cinfo, and every Modernize or Revert,
      // still resolves the AUTO tooltip style from this chart's own mark
      if(cinfo != null) {
         cinfo.setOwnerModern(getVizMark() != null);
      }

      return cinfo;
   }

   /**
    * Set the chart descriptor.
    * @param desc the specified chart descriptor.
    */
   public void setChartDescriptor(ChartDescriptor desc) {
      this.desc = desc;
   }

   /**
    * Get the chart descriptor.
    * @return the chart desciptor.
    */
   public ChartDescriptor getChartDescriptor() {
      return desc;
   }

   /**
    * Let the chart descriptor save its default tiers only while this chart is marked.
    */
   public void syncSavedDefaults() {
      if(desc != null) {
         desc.setSaveDefaults(getVizMark() != null);
      }
   }

   /**
    * Set the runtime chart descriptor.
    * @param rdesc the specified chart descriptor.
    */
   public void setRTChartDescriptor(ChartDescriptor rdesc) {
      this.rdesc = rdesc;
   }

   /**
    * Get the runtime chart descriptor.
    * @return the chart desciptor.
    */
   public ChartDescriptor getRTChartDescriptor() {
      return rdesc;
   }

   /**
    * Get the run time tip option.
    */
   @Override
   public int getTipOption() {
      return tipOptionValue.getIntValue(false, TOOLTIP_OPTION);
   }

   /**
    * Set the run time tip option.
    */
   @Override
   public void setTipOption(int tipOption) {
      tipOptionValue.setRValue(tipOption);
   }

   /**
    * Get the design time tip option.
    */
   @Override
   public int getTipOptionValue() {
      return tipOptionValue.getIntValue(true, TOOLTIP_OPTION);
   }

   /**
    * Set the design time tip option.
    */
   @Override
   public void setTipOptionValue(int tipOption) {
      tipOptionValue.setDValue(tipOption + "");
   }

   /**
    * Get the runtime tip view.
    * @return the runtime tip view.
    */
   public String getRuntimeTipView() {
      return getTipOption() == VIEWTIP_OPTION ? getTipView() : null;
   }

   /**
    * Get the run time tip view.
    */
   @Override
   public String getTipView() {
      Object tipView = tipViewValue.getRValue();
      return tipView == null ? null : tipView + "";
   }

   /**
    * Set the run time tip view.
    */
   @Override
   public void setTipView(String tipView) {
      tipViewValue.setRValue(tipView);
   }

   /**
    * Get the design time tip view.
    */
   @Override
   public String getTipViewValue() {
      return tipViewValue.getDValue();
   }

   /**
    * Set the design time tip view.
    */
   @Override
   public void setTipViewValue(String tipView) {
      tipViewValue.setDValue(tipView);
   }

   /**
    * Get the run time alpha.
    */
   @Override
   public String getAlpha() {
      Object alpha = alphaValue.getRValue();
      return alpha == null ? null : alpha + "";
   }

   /**
    * Set the run time alpha.
    */
   @Override
   public void setAlpha(String alpha) {
      alphaValue.setRValue(alpha);
   }

   /**
    * Get the design time alpha.
    */
   @Override
   public String getAlphaValue() {
      return alphaValue.getDValue();
   }

   /**
    * Set the design time alpha.
    */
   @Override
   public void setAlphaValue(String alpha) {
      alphaValue.setDValue(alpha);
   }

   /**
    * Get the views to apply filtering on mouse flyover over this assembly.
    */
   @Override
   public String[] getFlyoverViews() {
      return flyoverValue.getRValue();
   }

   /**
    * Set the views to apply filtering on mouse flyover over this assembly.
    */
   @Override
   public void setFlyoverViews(String[] views) {
      flyoverValue.setRValue(views);
   }

   /**
    * Get the views to apply filtering on mouse flyover over this assembly.
    */
   @Override
   public String[] getFlyoverViewsValue() {
      return flyoverValue.getDValue();
   }

   /**
    * Set the views to apply filtering on mouse flyover over this assembly.
    */
   @Override
   public void setFlyoverViewsValue(String[] views) {
      flyoverValue.setDValue(views);
   }

   /**
    * Clone this object.
    * @param shallow <tt>true</tt> to perform shallow clone,
    * <tt>false</tt> to perform deep clone.
    * @return the cloned object.
    */
   @Override
   public ChartVSAssemblyInfo clone(boolean shallow) {
      try {
         ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) super.clone(shallow);

         if(!shallow) {
            if(desc != null) {
               info.desc = (ChartDescriptor) desc.clone();
            }

            if(rdesc != null) {
               info.rdesc = (ChartDescriptor) rdesc.clone();
            }

            if(cube instanceof VSCube) {
               info.cube = (XCube) ((VSCube) cube).clone();
            }

            if(cinfo != null) {
               info.cinfo = cinfo.clone();
            }

            if(zselection != null) {
               info.zselection = zselection.clone();
            }

            if(xselection != null) {
               info.xselection = xselection.clone();
            }

            if(bselection != null) {
               info.bselection = bselection.clone();
            }

            if(titleInfo != null) {
               info.titleInfo = (TitleInfo) titleInfo.clone();
            }

            if(tipOptionValue != null) {
               info.tipOptionValue = (DynamicValue2) tipOptionValue.clone();
            }

            if(tipViewValue != null) {
               info.tipViewValue = tipViewValue.clone();
            }

            if(flyClickValue != null) {
               info.flyClickValue = (DynamicValue) flyClickValue.clone();
            }

            if(tipClickValue != null) {
               info.tipClickValue = (DynamicValue) tipClickValue.clone();
            }

            if(drillFilter != null) {
               info.drillFilter = drillFilter.clone();
            }

            if(dateComparison != null) {
               info.dateComparison = dateComparison.clone();
            }

            if(titleLinkValue != null) {
               info.titleLinkValue = (Hyperlink) titleLinkValue.clone();
            }

            if(emptyPlotLinkValue != null) {
               info.emptyPlotLinkValue = (Hyperlink) emptyPlotLinkValue.clone();
            }
         }

         // a clone never carries a guard armed mid-drill
         info.drillCountGuard = false;
         info.drillCountPending = false;
         info.richTitleCache = null;

         return info;
      }
      catch(Exception ex) {
         LOG.error("Failed to clone ChartVSAssemblyInfo", ex);
      }

      return null;
   }

   /**
    * Write attributes.
    */
   @Override
   protected void writeAttributes(PrintWriter writer) {
      super.writeAttributes(writer);

      writer.print(" tipOption=\"" + getTipOption() + "\"");
      writer.print(" tipOptionValue=\"" + getTipOptionValue() + "\"");
      writer.print(" flyClick=\"" + isFlyOnClick() + "\"");

      // an unset value must not be written as the literal "null", which reloads as true
      if(getFlyOnClickValue() != null) {
         writer.print(" flyClickValue=\"" + getFlyOnClickValue() + "\"");
      }

      writer.print(" tipClick=\"" + isTipOnClick() + "\"");

      if(getTipOnClickValue() != null) {
         writer.print(" tipClickValue=\"" + getTipOnClickValue() + "\"");
      }

      writer.print(" summarySortCol=\"" + getSummarySortCol() + "\"");
      writer.print(" summarySortVal=\"" + getSummarySortValValue() + "\"");
      writer.print(" userBarCornerRadius=\"" + isUserBarCornerRadius() + "\"");
      DerivedUserFlag.write(writer, "userSmoothLines", isUserSmoothLines(),
                            derivedUserSmoothLines());

      // a reverted chart writes no verdict
      if(legendCrowded && getVizMark() != null) {
         writer.print(" legendCrowded=\"true\"");
      }

      if(cubeType != null) {
         writer.print(" cubeType=\"" + cubeType + "\"");
      }

      if(maxModeZIndex != -1) {
         writer.print(" maxModeZIndex=\"" + maxModeZIndex + "\"");
      }

      if(maxSize != null) {
         writer.print(" maxSizeWidth=\"" + maxSize.width + "\"");
         writer.print(" maxSizeHeight=\"" + maxSize.height + "\"");

         if(maxModeLead > 0) {
            writer.print(" maxModeLead=\"" + maxModeLead + "\"");
         }
      }
   }

   /**
    * Parse attributes.
    */
   @Override
   protected void parseAttributes(Element element) {
      super.parseAttributes(element);
      String prop = getAttributeStr(element, "tipOption", "" + TOOLTIP_OPTION);
      setTipOptionValue(Integer.parseInt(prop));

      // a missing value keeps the default, and "null" was written for an unset value
      // by older versions, so it is treated the same (Bug #77413)
      prop = Tool.getAttribute(element, "flyClickValue");

      if(prop != null && !"null".equals(prop)) {
         setFlyOnClickValue(prop);
      }

      prop = Tool.getAttribute(element, "tipClickValue");

      if(prop != null && !"null".equals(prop)) {
         setTipOnClickValue(prop);
      }

      prop = getAttributeStr(element, "summarySortCol", "-1");
      setSummarySortColValue(Integer.parseInt(prop));

      prop = getAttributeStr(element, "summarySortVal", "0");
      setSummarySortValValue(Integer.parseInt(prop));

      cubeType = Tool.getAttribute(element, "cubeType");

      String maxModeZIndexString = Tool.getAttribute(element, "maxModeZIndex");

      if(maxModeZIndexString != null) {
         maxModeZIndex = Integer.parseInt(maxModeZIndexString);
      }

      String maxSizeWidth = Tool.getAttribute(element, "maxSizeWidth");
      String maxSizeHeight = Tool.getAttribute(element, "maxSizeHeight");

      if(maxSizeWidth != null && maxSizeHeight != null) {
         maxSize = new Dimension(Integer.parseInt(maxSizeWidth), Integer.parseInt(maxSizeHeight));
         String lead = Tool.getAttribute(element, "maxModeLead");
         maxModeLead = lead == null ? 0 : Integer.parseInt(lead);
      }
   }

   /**
    * Write contents.
    * @param writer the specified writer.
    */
   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);
      VSUtil.setIgnoreCSSFormat(false);

      if(titleInfo != null) {
         titleInfo.writeXML(writer, getFormatInfo().getFormat(TITLEPATH),
                            getViewsheet(), getName());
      }

      if(tipViewValue != null && tipViewValue.getDValue() != null) {
         writer.print("<tipViewValue>");
         writer.print("<![CDATA[" + tipViewValue.getDValue() + "]]>");
         writer.println("</tipViewValue>");
      }

      if(tipViewValue != null && getTipView() != null) {
         writer.print("<tipView>");
         writer.print("<![CDATA[" + getTipView() + "]]>");
         writer.println("</tipView>");
      }

      if(alphaValue != null && alphaValue.getDValue() != null) {
         writer.print("<alphaValue>");
         writer.print("<![CDATA[" + alphaValue.getDValue() + "]]>");
         writer.println("</alphaValue>");
      }

      if(alphaValue != null && getAlpha() != null) {
         writer.print("<alpha>");
         writer.print("<![CDATA[" + getAlpha() + "]]>");
         writer.println("</alpha>");
      }

      if(flyoverValue.getDValue() != null) {
         writer.println("<flyoverViewValues>");

         for(String view : flyoverValue.getDValue()) {
            writer.println("<flyoverViewValue><![CDATA[" + view +
                           "]]></flyoverViewValue>");
         }

         writer.println("</flyoverViewValues>");
      }

      if(flyoverValue.getRValue() != null) {
         writer.println("<flyoverViews>");

         for(String view : flyoverValue.getRValue()) {
            writer.println("<flyoverView><![CDATA[" + view +
                           "]]></flyoverView>");
         }

         writer.println("</flyoverViews>");
      }

      if(desc != null) {
         // a descriptor swapped in without a re-seed follows this chart's mark
         syncSavedDefaults();
         desc.writeXML(writer);
      }

      if(cube instanceof VSCube) {
         ((VSCube) cube).writeXML(writer);
      }

      if(cinfo != null) {
         cinfo.writeXML(writer);
      }

      if(zselection != null) {
         writer.print("<zoomSelection>");
         zselection.writeXML(writer);
         writer.println("</zoomSelection>");
      }

      if(xselection != null) {
         writer.print("<excludeSelection>");
         xselection.writeXML(writer);
         writer.println("</excludeSelection>");
      }

      if(titleLinkValue != null) {
         writer.print("<titleLinkValue>");
         titleLinkValue.writeXML(writer);
         writer.println("</titleLinkValue>");
      }

      if(emptyPlotLinkValue != null) {
         writer.print("<emptyPlotLinkValue>");
         emptyPlotLinkValue.writeXML(writer);
         writer.println("</emptyPlotLinkValue>");
      }

      if(bselection != null) {
         writer.print("<brushSelection>");
         bselection.writeXML(writer);
         writer.println("</brushSelection>");

         if(bselection.getOrigSelection() != null) {
            writer.print("<origSelection>");
            bselection.getOrigSelection().writeXML(writer);
            writer.println("</origSelection>");
         }
      }

      drillFilter.writeXML(writer);
      writer.print("<dateComparison comparisonShareFrom=\""+
                      (comparisonShareFrom == null ? "" : comparisonShareFrom) + "\">");
      DateComparisonInfo dComparison = getDateComparisonInfo();

      if(dComparison != null) {
         dComparison.writeXML(writer);
      }

      writer.print("</dateComparison>");
   }

   /**
    * Parse contents.
    * @param elem the specified xml element.
    * @param isSiteAdminImport flag to force into current organization if site admin.
    */
   @Override
   protected void parseContents(Element elem, boolean isSiteAdminImport) throws Exception {
      super.parseContents(elem, isSiteAdminImport);

      titleInfo.parseXML(elem, getLegacyTitleHeight());

      Element anode = Tool.getChildNodeByTagName(elem, "tipViewValue");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "tipView") : anode;

      if(Tool.getValue(anode) != null) {
         tipViewValue.setDValue(Tool.getValue(anode));
      }

      anode = Tool.getChildNodeByTagName(elem, "alphaValue");
      anode = anode == null ? Tool.getChildNodeByTagName(elem, "alpha") : anode;

      if(Tool.getValue(anode) != null) {
         alphaValue.setDValue(Tool.getValue(anode));
      }

      anode = Tool.getChildNodeByTagName(elem, "flyoverViewValues");

      if(anode != null) {
         NodeList views = Tool.getChildNodesByTagName(anode, "flyoverViewValue");
         String[] arr = new String[views.getLength()];

         for(int i = 0; i < arr.length; i++) {
            arr[i] = Tool.getValue(views.item(i));
         }

         flyoverValue.setDValue(arr);
      }

      Element desNode = Tool.getChildNodeByTagName(elem, "chartDescriptor");

      if(desNode != null) {
         desc = new ChartDescriptor();
         desc.parseXML(desNode);
      }

      Element dnode = Tool.getChildNodeByTagName(elem, "VSCube");

      if(dnode != null) {
         cube = new VSCube();
         ((VSCube) cube).parseXML(dnode);
      }

      Element enode = Tool.getChildNodeByTagName(elem, "VSChartInfo");

      if(enode != null) {
         cinfo = VSChartInfo.createVSChartInfo(enode);
      }

      Element zoomNode = Tool.getChildNodeByTagName(elem, "zoomSelection");

      if(zoomNode != null) {
         Element node2 = Tool.getChildNodeByTagName(zoomNode, "VSSelection");

         if(node2 != null) {
            zselection = new VSSelection();
            zselection.parseXML(node2);
         }
      }

      Element excludeNode = Tool.getChildNodeByTagName(elem, "excludeSelection");

      if(excludeNode != null) {
         Element node2 = Tool.getChildNodeByTagName(excludeNode, "VSSelection");

         if(node2 != null) {
            xselection = new VSSelection();
            xselection.parseXML(node2);
         }
      }

      Element titleLinkNode = Tool.getChildNodeByTagName(elem, "titleLinkValue");

      if(titleLinkNode != null) {
         Element node2 = Tool.getChildNodeByTagName(titleLinkNode, "Hyperlink");

         if (node2 != null) {
            titleLinkValue = new Hyperlink();
            titleLinkValue.parseXML(node2);
         }
      }

      Element emptyPlotLinkNode = Tool.getChildNodeByTagName(elem, "emptyPlotLinkValue");

      if(emptyPlotLinkNode != null) {
         Element node2 = Tool.getChildNodeByTagName(emptyPlotLinkNode, "Hyperlink");

         if (node2 != null) {
            emptyPlotLinkValue = new Hyperlink();
            emptyPlotLinkValue.parseXML(node2);
         }
      }

      Element brushNode = Tool.getChildNodeByTagName(elem, "brushSelection");

      if(brushNode != null) {
         Element node2 = Tool.getChildNodeByTagName(brushNode, "VSSelection");

         if(node2 != null) {
            bselection = new VSSelection();
            bselection.parseXML(node2);
         }

         brushNode = Tool.getChildNodeByTagName(elem, "origSelection");

         if(brushNode != null) {
            node2 = Tool.getChildNodeByTagName(brushNode, "VSSelection");

            if(node2 != null) {
               VSSelection sel2 = new VSSelection();
               sel2.parseXML(node2);
               bselection.setOrigSelection(sel2);
            }
         }
         // for bc problem
         else if(bselection != null) {
            bselection.setOrigSelection(bselection.clone());
         }
      }

      drillFilter.parseXML(elem);

      Element dateComparisonNode = Tool.getChildNodeByTagName(elem, "dateComparison");

      if(dateComparisonNode != null) {
         comparisonShareFrom = Tool.getAttribute(dateComparisonNode, "comparisonShareFrom");
         DateComparisonInfo dcomparison = new DateComparisonInfo();
         dcomparison.parseXML(dateComparisonNode);

         if(dcomparison.getPeriods() != null && dcomparison.getInterval() != null) {
            dateComparison = dcomparison;
         }
      }

      // after the plot and the chart info, as the derivation reads both
      userSmoothLines = DerivedUserFlag.parse(Tool.getAttribute(elem, "userSmoothLines"),
                                              derivedUserSmoothLines());
      // a missing attribute means a released build saved the chart, where any radius is the author's
      userBarCornerRadius = DerivedUserFlag.parse(Tool.getAttribute(elem, "userBarCornerRadius"),
                                                  derivedUserBarCornerRadius());
      legendCrowded = "true".equals(Tool.getAttribute(elem, "legendCrowded"));
   }

   /**
    * Get the deepest Y level a Gantt shows for this viewer, clamped to the Y fields.
    * Unset means fully expanded.
    */
   public int getGanttDeepestLevel() {
      String[] names = ganttYFieldNames();
      int last = Math.max(0, names.length - 1);

      // a level set on other Y fields no longer applies
      if(ganttDeepestLevel == null || !Arrays.equals(ganttLevelYFields, names)) {
         return last;
      }

      return Math.max(0, Math.min(ganttDeepestLevel, last));
   }

   /**
    * Set the deepest Y level a Gantt shows for this viewer.
    */
   public void setGanttDeepestLevel(int level) {
      ganttDeepestLevel = level;
      ganttLevelYFields = ganttYFieldNames();
   }

   private String[] ganttYFieldNames() {
      return Arrays.stream(getVSChartInfo().getRTYFields()).map(ChartRef::getFullName)
         .toArray(String[]::new);
   }

   /**
    * Check if the Gantt hides any of its Y levels.
    */
   public boolean isGanttCollapsed() {
      return getGanttDeepestLevel() < Math.max(0, ganttYFieldNames().length - 1);
   }

   /**
    * Copy the view part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return <tt>true</tt> if changed, <tt>false</tt> otherwise.
    */
   @Override
   protected boolean copyViewInfo(VSAssemblyInfo info, boolean deep) {
      boolean result = super.copyViewInfo(info, deep);
      ChartVSAssemblyInfo ninfo = (ChartVSAssemblyInfo) info;

      if(!Tool.equalsContent(desc, ninfo.desc)) {
         desc = ninfo.desc;
         // the key travels with the values, so the next update re-seeds a mismatch
         seededType = ninfo.seededType;
         seededLegendKey = ninfo.seededLegendKey;
         result = true;
      }

      if(legendCrowded != ninfo.legendCrowded) {
         legendCrowded = ninfo.legendCrowded;
         result = true;
      }

      // a copy never loses a request
      legendCountPending = legendCountPending || ninfo.legendCountPending;

      // the level carries its binding snapshot, so a changed binding invalidates it on read
      ganttDeepestLevel = ninfo.ganttDeepestLevel;
      ganttLevelYFields = ninfo.ganttLevelYFields;

      if(!Tool.equalsContent(rdesc, ninfo.rdesc)) {
         rdesc = ninfo.rdesc;
         result = true;
      }

      if(!Tool.equals(tipOptionValue, ninfo.tipOptionValue) ||
         !Tool.equals(getTipOption(), ninfo.getTipOption()))
      {
         tipOptionValue = ninfo.tipOptionValue;
         result = true;
      }

      if(!Tool.equals(tipViewValue, ninfo.tipViewValue) ||
         !Tool.equals(getTipView(), ninfo.getTipView()))
      {
         tipViewValue = ninfo.tipViewValue;
         result = true;
      }

      if(!Tool.equals(alphaValue, ninfo.alphaValue) ||
         !Tool.equals(getAlpha(), ninfo.getAlpha()))
      {
         alphaValue = ninfo.alphaValue;
         result = true;
      }

      if(!Tool.equals(getFlyoverViewsValue(), ninfo.getFlyoverViewsValue()) ||
         !Tool.equals(getFlyoverViews(), ninfo.getFlyoverViews()))
      {
         flyoverValue = ninfo.flyoverValue;
         result = true;
      }

      if(!Tool.equals(getFlyOnClickValue(), ninfo.getFlyOnClickValue()) ||
         !Tool.equals(isFlyOnClick(), ninfo.isFlyOnClick()))
      {
         flyClickValue = ninfo.flyClickValue;
         result = true;
      }

      if(!Tool.equals(getTipOnClickValue(), ninfo.getTipOnClickValue()) ||
         !Tool.equals(isTipOnClick(), ninfo.isTipOnClick()))
      {
         tipClickValue = ninfo.tipClickValue;
         result = true;
      }

      if(cinfo.getUnitWidthRatio() !=
         ninfo.getVSChartInfo().getUnitWidthRatio())
      {
         cinfo.setUnitWidthRatio(ninfo.getVSChartInfo().getUnitWidthRatio());
         result = true;
      }

      if(cinfo.getUnitHeightRatio() !=
         ninfo.getVSChartInfo().getUnitHeightRatio())
      {
         cinfo.setUnitHeightRatio(ninfo.getVSChartInfo().getUnitHeightRatio());
         result = true;
      }

      if(cinfo.isWidthResized() != ninfo.getVSChartInfo().isWidthResized()) {
         cinfo.setWidthResized(ninfo.getVSChartInfo().isWidthResized());
         result = true;
      }

      if(cinfo.isHeightResized() != ninfo.getVSChartInfo().isHeightResized()) {
         cinfo.setHeightResized(ninfo.getVSChartInfo().isHeightResized());
         result = true;
      }

      if(!Tool.equals(cinfo.getToolTip(), ninfo.getVSChartInfo().getToolTip())) {
         cinfo.setToolTip(ninfo.getVSChartInfo().getToolTip());
         cinfo.setToolTipValue(ninfo.getVSChartInfo().getToolTipValue());
         result = true;
      }

      if(cinfo.isCombinedToolTip() != ninfo.getVSChartInfo().isCombinedToolTip()) {
         cinfo.setCombinedToolTip(ninfo.getVSChartInfo().isCombinedToolTip());
         cinfo.setCombinedToolTipValue(ninfo.getVSChartInfo().getCombinedToolTipValue());
         result = true;
      }

      ChartRef preiod = cinfo.getPeriodField();
      ChartRef npreiod = ninfo.getVSChartInfo().getPeriodField();

      if(!Tool.equals(preiod, npreiod) || !Tool.equalsContent(preiod, npreiod)) {
         cinfo.setPeriodField(npreiod);
         result = true;
      }

      if(!Tool.equals(maxSize, ninfo.maxSize)) {
         maxSize = ninfo.maxSize;
         result = true;
      }

      if(maxModeLead != ninfo.maxModeLead) {
         maxModeLead = ninfo.maxModeLead;
         result = true;
      }

      if(!Tool.equals(titleInfo, ninfo.titleInfo)) {
         titleInfo = ninfo.titleInfo;
         result = true;
      }

      if(userBarCornerRadius != ninfo.userBarCornerRadius) {
         userBarCornerRadius = ninfo.userBarCornerRadius;
         result = true;
      }

      if(userSmoothLines != ninfo.userSmoothLines) {
         userSmoothLines = ninfo.userSmoothLines;
         result = true;
      }

      if(!Tool.equals(titleLinkValue, ninfo.getTitleLinkValue())) {
         titleLinkValue = ninfo.getTitleLinkValue();
         result = true;
      }

      if(!Tool.equals(emptyPlotLinkValue, ninfo.getEmptyPlotLinkValue())) {
         emptyPlotLinkValue = ninfo.getEmptyPlotLinkValue();
         result = true;
      }

      return result;
   }

   /**
    * Copy the input data part assembly info.
    * @param info the specified viewsheet assembly info.
    * @return new hint.
    */
   @Override
   protected int copyInputDataInfo(VSAssemblyInfo info, int hint) {
      ChartVSAssemblyInfo ninfo = (ChartVSAssemblyInfo) info;
      SourceInfo source = getSourceInfo();
      boolean srcChanged = !Tool.equals(source, ninfo.getSourceInfo());

      hint = super.copyInputDataInfo(info, hint);
      source = getSourceInfo();

      if(source != null && source.getType() == SourceInfo.ASSET &&
         !Tool.equals(cube, ninfo.cube))
      {
         cube = ninfo.cube;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
         hint |= VSAssembly.BINDING_CHANGED;
      }

      if(!Tool.equalsContent(cinfo, ninfo.cinfo)) {
         cinfo = ninfo.cinfo;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
         hint |= VSAssembly.BINDING_CHANGED;
      }

      // reset unit size if binding changed
      if(srcChanged) {
         cinfo.setUnitWidthRatio(1);
         cinfo.setUnitHeightRatio(1);
         cinfo.setWidthResized(false);
         cinfo.setHeightResized(false);
         cinfo.setUnitWidthRatioPercent(0);
         cinfo.setUnitHeightRatioPercent(0);
      }

      if(!Tool.equals(drillFilter, ninfo.getDrillFilterInfo())) {
         drillFilter = ninfo.getDrillFilterInfo().clone();
         hint |= VSAssembly.BINDING_CHANGED;
      }

      if(!Tool.equals(dateComparison, ninfo.getDateComparisonInfo())) {
         dateComparison = ninfo.getDateComparisonInfo() != null ?
            ninfo.getDateComparisonInfo().clone() : null;
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      if(!Tool.equals(comparisonShareFrom, ninfo.getComparisonShareFrom())) {
         comparisonShareFrom = ninfo.getComparisonShareFrom();
         hint |= VSAssembly.INPUT_DATA_CHANGED;
      }

      return hint;
   }

   /**
    * Print the key to identify this content object. If the keys of two content
    * objects are equal, the content objects are equal too.
    */
   @Override
   public boolean printKey(PrintWriter writer) throws Exception {
      throw new RuntimeException("Unsupported method called!");
   }

   /**
    * Check if equals another object in content.
    * @param obj the specified object.
    * @return <tt>true</tt> if equals the object in content, <tt>false</tt>
    * otherwise.
    */
   @Override
   public boolean equalsContent(Object obj) {
      if(!(obj instanceof ChartVSAssemblyInfo)) {
         return false;
      }

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) obj;
      VSChartInfo cinfo2 = info.cinfo;
      XCube cube2 = info.cube;
      ChartDescriptor desc2 = info.desc;
      ChartDescriptor rdesc2 = info.rdesc;

      return Tool.equals(tipOptionValue, info.tipOptionValue) &&
         Tool.equals(getTipOption(), info.getTipOption()) &&
         Tool.equals(tipViewValue, info.tipViewValue) &&
         Tool.equals(alphaValue, info.alphaValue) &&
         Tool.equals(flyClickValue, info.flyClickValue) &&
         Tool.equals(tipClickValue, info.tipClickValue) &&
         Tool.equals(getTipView(), info.getTipView()) &&
         Tool.equals(getAlpha(), info.getAlpha()) &&
         Tool.equals(getFlyoverViewsValue(), info.getFlyoverViewsValue()) &&
         Tool.equals(getFlyoverViews(), info.getFlyoverViews()) &&
         Tool.equals(bselection, info.bselection) &&
         Tool.equals(zselection, info.zselection) &&
         Tool.equals(xselection, info.xselection) &&
         Tool.equalsContent(cinfo, cinfo2) &&
         Tool.equals(cube, cube2) &&
         Tool.equalsContent(desc, desc2) &&
         Tool.equalsContent(rdesc, rdesc2);
   }

   /**
    * Get the dynamic values of the chart title: the rich title's values when one is set, else the
    * plain value. They are part of {@link #getDynamicValues()}, but unlike the other assemblies
    * the chart title is not a view dynamic value.
    */
   public List<DynamicValue> getTitleDynamicValues() {
      RichTitle rich = titleInfo.getRichTitle();

      // the plain value is neither drawn nor read while a rich title is set
      return rich != null ? rich.getDynamicValues() : titleInfo.getViewDynamicValues();
   }

   /**
    * Get the dynamic property values. Dynamic properties are properties that
    * can be a variable or a script.
    * @return the dynamic values.
    */
   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> list = super.getDynamicValues();
      // @by ankitmathur, Fix Bug #6253, Need to first add the ChartDescriptor
      // DynamicValues set so that when they are executed, the correct Runtime
      // ChartDescriptor is set.
      list.addAll(desc.getDynamicValues());
      list.addAll(getTitleDynamicValues());

      // if rt chart descriptor exists, it's used for graph generation. needs to make sure
      // it's dynamic value is executed. (42014)
      if(rdesc != null) {
         list.addAll(rdesc.getDynamicValues());
      }

      if(cinfo != null) {
         List<DynamicValue> list2 = cinfo.getDynamicValues();
         list.addAll(list2);
      }

      DateComparisonInfo rtComparison = getDateComparisonInfo();

      if(rtComparison != null) {
         list.addAll(rtComparison.getDynamicValues());
      }

      return list;
   }

   /**
    * Get the hyperlink dynamic property values.
    * @return the dynamic values.
    */
   @Override
   public List<DynamicValue> getHyperlinkDynamicValues() {
      List<DynamicValue> list = super.getHyperlinkDynamicValues();

      if(cinfo != null) {
         List<DynamicValue> list2 = cinfo.getHyperlinkDynamicValues();
         list.addAll(list2);
      }

      if(titleLinkValue != null && VSUtil.isScriptValue(titleLinkValue.getLinkValue())) {
         list.add(titleLinkValue.getDLink());
      }

      if(emptyPlotLinkValue != null && VSUtil.isScriptValue(emptyPlotLinkValue.getLinkValue())) {
         list.add(emptyPlotLinkValue.getDLink());
      }

      return list;
   }

   /**
    * Update the info to fill in runtime value.
    * @param vs the specified viewsheet.
    * @param columns the specified column selection.
    */
   @Override
   public void update(Viewsheet vs, ColumnSelection columns) throws Exception {
      super.update(vs, columns);

      VSChartDimensionRef dim = null;
      String table = getTableName();
      CalendarVSAssembly calendar = VSUtil.getPeriodCalendar(vs, table);

      if(calendar != null && !GraphTypes.isMekko(cinfo.getChartType())) {
         int dtype = calendar.getDateType();
         DataRef ref = calendar.getDataRef();
         dim = new VSChartDimensionRef(ref);
         dim.setTimeSeries(false);
         dim.setDateLevel(VSUtil.getPeriodDateLevel(dtype));
         dim.setDates(calendar.getDates());

         ChartRef periodRef = cinfo.getPeriodField();

         if(Tool.equals(dim, periodRef)) {
            dim.setAxisDescriptor(periodRef.getAxisDescriptor());

            if(periodRef instanceof VSChartDimensionRef) {
               dim.setHyperlink(((VSChartDimensionRef) periodRef).getHyperlink());
            }
         }
      }

      if(cinfo != null) {
         SourceInfo source = getSourceInfo();

         if(source == null) {
            return;
         }

         if(cube == null) {
            cube = AssetUtil.getCube(source.getPrefix(), source.getSource());
         }

         if(table != null && table.startsWith(Assembly.CUBE_VS)) {
            cubeType = VSUtil.getCubeType(source.getPrefix(), table);
         }

         DateComparisonInfo dcInfo = DateComparisonUtil.resolveDateComparisonForUpdate(this, vs);
         cinfo.setChartDescriptor(getChartDescriptor());

         VSChartInfo clone = dcInfo == null ? cinfo : cinfo.clone();
         clone.update(vs, columns, !cinfo.isMultiStyles(), dim, source.getSource(), dcInfo);
         cinfo = clone;
         reseedIfResolvedTypeChanged();
         removeUselessChildRefs();
         chartTree.updateHierarcy(cinfo, cube, cubeType);
         updateSelections();
         updateChartTypeCssAttribute();
      }
   }

   public void updateSelections() {
      if(bselection != null && !bselection.isValid(cinfo) &&
         !DateComparisonUtil.appliedDateComparison(this))
      {
         bselection = null;
      }

      if(zselection != null && !zselection.isValid(cinfo) &&
         !DateComparisonUtil.appliedDateComparison(this))
      {
         zselection = null;
      }

      if(xselection != null && !xselection.isValid(cinfo) &&
         !DateComparisonUtil.appliedDateComparison(this))
      {
         xselection = null;
      }
   }

   /**
    * If date range field using variable dlevel, should remove the useless childrefs
    * when runtime dlevel changed to avoid keeping the wrong childref.
    */
   private void removeUselessChildRefs() {
      ChartRef[] refs = cinfo.getRTXFields();

      if(refs != null && refs.length != 0) {
         for(DataRef ref : refs) {
            if(ref instanceof VSDimensionRef && ((VSDimensionRef) ref).runtimeDateLevelChange()) {
               chartTree.removeXChildRef(((VSDimensionRef) ref).getFullName());
            }
         }
      }

      refs = cinfo.getRTYFields();

      if(refs != null && refs.length != 0) {
         for(DataRef ref : refs) {
            if(ref instanceof VSDimensionRef && ((VSDimensionRef) ref).runtimeDateLevelChange()) {
               chartTree.removeYChildRef(((VSDimensionRef) ref).getFullName());
            }
         }
      }

      refs = cinfo.getRTGroupFields();

      if(refs != null && refs.length != 0) {
         for(DataRef ref : refs) {
            if(ref instanceof VSDimensionRef && ((VSDimensionRef) ref).runtimeDateLevelChange()) {
               chartTree.removeGChildRef(((VSDimensionRef) ref).getFullName());
            }
         }
      }

      if(!GraphTypes.isTreemap(cinfo.getRTChartType())) {
         return;
      }

      if(cinfo instanceof RelationChartInfo) {
         ChartRef sourceField = ((RelationChartInfo) cinfo).getRTSourceField();

         if(sourceField != null && ((VSDimensionRef) sourceField).runtimeDateLevelChange()) {
            chartTree.removeTChildRef(sourceField.getFullName());
         }

         ChartRef targetField = ((RelationChartInfo) cinfo).getRTTargetField();

         if(targetField != null && ((VSDimensionRef) sourceField).runtimeDateLevelChange()) {
            chartTree.removeTChildRef(targetField.getFullName());
         }
      }
   }

   /**
    * Physical range comparator.
    */
   private class PRComparator implements Comparator<VSPoint>, Serializable {
      PRComparator(VSSelection selection) {
         final Map<String, Integer> map = new HashMap<>();
         List<String> axisList = new ArrayList<>();
         List<String> aestheticList = new ArrayList<>();
         VSDataRef[] arefs = cinfo.getRTAxisFields();
         Set<String> processed = new HashSet<>();

         for(int k = 0; k < selection.getPointCount(); k++) {
            VSPoint point = selection.getPoint(k);

            for(int i = 0; i < point.getValueCount(); i++) {
               VSFieldValue val = point.getValue(i);
               DataRef ref = getDataRef(val);

               if(ref == null) {
                  continue;
               }

               String fname = val.getFieldName();

               if(processed.contains(fname)) {
                  continue;
               }

               processed.add(fname);
               int index = indexOfAxisDataRef(fname, arefs);

               if(index >= 0) {
                  axisList.add(fname);
                  map.put(fname, index);
               }
               else {
                  aestheticList.add(fname);
               }
            }
         }

         // outer dimension first, then inner dimension or measure,
         // so that we might produce condition list of high performance
         axisList.sort((a, b) -> {
            int va = map.get(a);
            int vb = map.get(b);
            return va - vb;
         });

         xycnt = axisList.size();
         arr = new String[axisList.size() + aestheticList.size()];

         for(int i = 0; i < axisList.size(); i++) {
            arr[i] = axisList.get(i);
         }

         for(int i = 0; i < aestheticList.size(); i++) {
            arr[i + xycnt] = aestheticList.get(i);
         }
      }

      /**
       * Get the field size.
       */
      public int size() {
         return arr.length;
      }

      /**
       * Get all the fields.
       */
      public String[] getFields() {
         return arr;
      }

      /**
       * Get the group level at which index the values are not equal.
       */
      public int getGroupLevel(VSPoint a, VSPoint b) {
         if(a == null || b == null) {
            return 0;
         }

         for(int i = 0; i < arr.length; i++) {
            VSFieldValue vala = a.getValue(arr[i]);
            VSFieldValue valb = b.getValue(arr[i]);

            if(vala == valb) {
               continue;
            }

            // if two points contains different comparison value, don't group the values, e.g.
            // (state == NJ && price == 1) || (state == NJ && total == 100)
            // where fields are [state, total, price], will be grouped into
            // (state == NJ && price == 1) || (total == 100)
            // if we want to allow grouping in these cases, we need to handle the case where
            // comparisons are performed at different levels (41707).
            if(vala == null || valb == null) {
               return 0;
            }

            int val = vala.compareTo(valb);

            if(val != 0) {
               return i;
            }
         }

         return size();
      }

      /**
       * Compare two points.
       */
      @Override
      public int compare(VSPoint pa, VSPoint pb) {
         for(String name : arr) {
            VSFieldValue vala = pa.getValue(name);
            VSFieldValue valb = pb.getValue(name);

            if(vala == null) {
               vala = new VSFieldValue();
            }

            if(valb == null) {
               valb = new VSFieldValue();
            }

            int val = vala.compareTo(valb);

            if(val != 0) {
               return val;
            }
         }

         return 0;
      }

      private final int xycnt;
      private final String[] arr;
   }

   /**
    * Range condition, min <= val <= max
    */
   private static class RangeCondition {
      RangeCondition(boolean measure) {
         super();
         this.measure = measure;
      }

      // add to range, update min or max if necessary
      public void addObject(Object obj) {
         if(obj == null) {
            nflag = true;
            return;
         }

         if(min == null) {
            min = obj;
            max = obj;
            return;
         }

         int val = CoreTool.compare(obj, min, false, true);
         min = val < 0 ? obj : min;
         val = CoreTool.compare(obj, max, false, true);
         max = val > 0 ? obj : max;
      }

      /**
       * Create condition list.
       */
      ConditionList createConditionList(DataRef ref) {
         ConditionList conds = new ConditionList();
         String dtype = ref.getDataType();

         // null
         if(nflag) {
            Condition cond = new Condition(dtype);
            int operation = XCondition.NULL;
            cond.setOperation(operation);
            ConditionItem citem = new ConditionItem(ref, cond, 0);
            conds.append(citem);
         }

         // only null
         if(min == null) {
            return conds;
         }
         // one value
         else if(min == max) {
            if(conds.getSize() > 0) {
               JunctionOperator op =
                  new JunctionOperator(JunctionOperator.OR, 0);
               conds.append(op);
            }

            Condition cond = new Condition(dtype);
            int operation = XCondition.EQUAL_TO;
            cond.setOperation(operation);
            cond.addValue(min);
            ConditionItem citem = new ConditionItem(ref, cond, 0);
            conds.append(citem);
            return conds;
         }
         // more than one different values
         else {
            if(conds.getSize() > 0) {
               JunctionOperator op =
                  new JunctionOperator(JunctionOperator.OR, 0);
               conds.append(op);
            }

            int level = conds.getSize() > 0 ? 1 : 0;

            // boolean? (col == false || col == true)
            if(Tool.equals(XSchema.BOOLEAN, dtype)) {
               Condition cond = new Condition(dtype);
               cond.addValue(min);
               ConditionItem citem = new ConditionItem(ref, cond, level);
               conds.append(citem);
               int jop = JunctionOperator.OR;
               JunctionOperator op = new JunctionOperator(jop, level);
               conds.append(op);

               cond = new Condition(dtype);
               cond.addValue(max);
               citem = new ConditionItem(ref, cond, level);
               conds.append(citem);
            }
            // normal? (min <= col <= max)
            else {
               Object min = this.min;
               Object max = this.max;

               // handle rounding error for double comparison, once per range. A value of the
               // data (a dimension) is selected exactly, see createCondition (bug #83008).
               if(measure && min instanceof Double && max instanceof Double) {
                  min = (Double) min - doubleMargin((Double) min);
                  max = (Double) max + doubleMargin((Double) max);
               }

               Condition cond = new Condition(dtype);
               int operation = XCondition.GREATER_THAN;
               cond.setOperation(operation);
               cond.setEqual(true);
               cond.addValue(min);
               ConditionItem citem = new ConditionItem(ref, cond, level);
               conds.append(citem);
               int jop = JunctionOperator.AND;
               JunctionOperator op = new JunctionOperator(jop, level);
               conds.append(op);

               cond = new Condition(dtype);
               operation = XCondition.LESS_THAN;
               cond.setOperation(operation);
               cond.setEqual(true);
               cond.addValue(max);
               citem = new ConditionItem(ref, cond, level);
               conds.append(citem);
            }

            return conds;
         }
      }

      private Object min; // min object
      private Object max; // max object
      private boolean nflag; // null flag
      private final boolean measure; // computed value (margin) or value of the data (exact)
   }

   /**
    * Get the object css default type.
    */
   @Override
   public String getObjCSSType() {
      return CSSConstants.CHART;
   }

   /**
    * Get binding cube type if any.
    * @return binding cube type.
    */
   public String getCubeType() {
      return cubeType;
   }

   /**
    * Set binding cube type.
    * @param cubeType binding cube type.
    */
   public void setCubeType(String cubeType) {
      this.cubeType = cubeType;
   }

   /**
    * Get the chart style.
    */
   public int getChartStyle() {
      return getVSChartInfo().getChartStyle();
   }

   /**
    * Set the chart style.
    * @param value represent the specific chart style.
    */
   public void setChartStyle(int value) {
      if(getChartStyle() != value && !cinfo.isMultiStyles()) {
         ChangeChartTypeProcessor processor = new ChangeChartTypeProcessor(
            getChartStyle(), value, false, false, null, getVSChartInfo(),
       true, getChartDescriptor(), VizContext.of(this));
         // a script-made contour draws today's direction
         processor.setStampsDarkDirection(false);
         this.cinfo = (VSChartInfo) processor.process();
      }

      if(!cinfo.isMultiStyles()) {
         cinfo.setChartType(value);
      }
      else {
         ChartRef[] xrefs = cinfo.getRTXFields();
         ChartRef[] yrefs = cinfo.getRTYFields();
         ChangeChartTypeProcessor processor = new ChangeChartTypeProcessor(
            getChartStyle(), value, true, true, null, getVSChartInfo(),
            true, getChartDescriptor(), VizContext.of(this));
         processor.setStampsDarkDirection(false);

         for(ChartRef[] refs : new ChartRef[][] {yrefs, xrefs}) {
            for(ChartRef ref : refs) {
               if(!GraphUtil.isMeasure(ref)) {
                  continue;
               }

               ChartAggregateRef mref = (ChartAggregateRef) ref;
               processor.fixShapeField(mref, getVSChartInfo(), value);
               mref.setChartType(value);
            }
         }
      }

      cinfo.updateChartType(!cinfo.isMultiStyles());
   }

   /**
    * Set map type.
    */
   public void setMapType(String type) {
      if(getVSChartInfo() instanceof VSMapInfo) {
         VSMapInfo minfo = (VSMapInfo) getVSChartInfo();
         minfo.setMeasureMapType(type);
      }
   }

   /**
    * Get map type.
    */
   public String getMapType() {
      return getVSChartInfo().getMapType();
   }

   /**
    * Check if only apply flyover when clicked.
    */
   public String getFlyOnClickValue() {
      return flyClickValue.getDValue();
   }

   /**
    * Set if only apply flyover when clicked.
    */
   public void setFlyOnClickValue(String val) {
      flyClickValue.setDValue(val);
   }

   /**
    * Check if only apply flyover when clicked.
    */
   public boolean isFlyOnClick() {
      return (Boolean) flyClickValue.getRuntimeValue(true);
   }

   /**
    * Set if only apply flyover when clicked.
    */
   public void setFlyOnClick(boolean val) {
      flyClickValue.setRValue(val);
   }

   /**
    * Check if only show data tip when clicked.
    */
   public String getTipOnClickValue() {
      return tipClickValue.getDValue();
   }

   /**
    * Set if only show data tip when clicked.
    */
   public void setTipOnClickValue(String val) {
      tipClickValue.setDValue(val);
   }

   /**
    * Check if only show data tip when clicked.
    */
   public boolean isTipOnClick() {
      return (Boolean) tipClickValue.getRuntimeValue(true);
   }

   /**
    * Set if only show data tip when clicked.
    */
   public void setTipOnClick(boolean val) {
      tipClickValue.setRValue(val);
   }

   /**
    * Reset runtime values.
    */
   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      tipOptionValue.setRValue(null);
      tipViewValue.setRValue(null);
      flyoverValue.setRValue(null);
      flyClickValue.setRValue(null);
      tipClickValue.setRValue(null);
      alphaValue.setRValue(null);
      summarySortCol.setRValue(null);
      summarySortVal.setRValue(null);

      setRTChartDescriptor(null);

      if(cinfo == null) {
         return;
      }

      cinfo.setToolTip(null);
      cinfo.clearRuntimeTooltipVisible();
      cinfo.clearCombinedTooltipValue();
      cinfo.clearTooltipRuntimeValues();
      cinfo.setRTAxisDescriptor(null);
      cinfo.setRTAxisDescriptor2(null);

      ChartRef[][] nrefs = {cinfo.getRTXFields(), cinfo.getRTYFields(),
                            cinfo.getRTGroupFields()};

      for(ChartRef[] refs : nrefs) {
         for(ChartRef ref : refs) {
            VSChartRef nref = (VSChartRef) ref;
            nref.setRTAxisDescriptor(null);

            if(ref instanceof VSChartAggregateRef) {
               ChartRef origRef =
                  cinfo.getFieldByName(ref.getFullName(), false);

               if(origRef instanceof VSChartAggregateRef) {
                  ((VSChartAggregateRef) ref).setChartType(
                     ((VSChartAggregateRef) origRef).getChartType());
               }
            }
         }
      }

      titleInfo.resetRuntimeValues();
      setDateComparisonRef(null);
   }

   /**
    * Rename the flyover views.
    */
   @Override
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      super.renameDepended(oname, nname, vs);

      String[] arr = getFlyoverViewsValue();

      if(arr != null) {
         for(int i = 0; i < arr.length; i++) {
            if(Tool.equals(arr[i], oname)) {
               arr[i] = nname;
            }
         }

         setFlyoverViewsValue(arr);
      }

      DateComparisonExpressions.keepCalls(
         getRichTitle(), () -> titleInfo.renameDepended(oname, nname, vs));
   }

   /**
    * Get scaling ratio.
    */
   public DimensionD getScalingRatio() {
      return scalingRatio;
   }

   /**
    * Set scaling ratio.
    */
   public void setScalingRatio(DimensionD ratio) {
      this.scalingRatio = ratio;
   }

   /**
    * Return the max mode size of the chart.
    */
   @Override
   public Dimension getMaxSize() {
      return maxSize;
   }

   /**
    * If set, should pass this value to
    * {@link inetsoft.report.composition.execution.ViewsheetSandbox#getVGraphPair}
    * to generate a graph with this max size.
    */
   public void setMaxSize(Dimension maxSize) {
      this.maxSize = maxSize;
   }

   /**
    * Get the width the rich title's rows beside the lane's top right keep clear at their right
    * end while the chart is enlarged, where the viewer draws the way back to the dashboard.
    * @return the width in pixels, or 0 when the chart is not enlarged or nothing is drawn there.
    */
   public int getMaxModeLead() {
      return maxSize == null ? 0 : maxModeLead;
   }

   /**
    * Set the width the rich title's rows beside the way back keep clear while the chart is
    * enlarged.
    * @param lead the width in pixels, 0 for none.
    */
   public void setMaxModeLead(int lead) {
      this.maxModeLead = Math.max(0, lead);
   }

   /**
    * @return the z-index value when in max mode
    */
   public int getMaxModeZIndex() {
      return maxModeZIndex > 0 ? maxModeZIndex : getZIndex();
   }

   /**
    * Set the z-index value when in max mode
    */
   public void setMaxModeZIndex(int maxModeZIndex) {
      this.maxModeZIndex = maxModeZIndex;
   }

   /**
    * Get the run time title.
    * @return the title of assembly.
    */
   public String getTitle() {
      return getTitle(getRuntimeRichTitle());
   }

   private String getTitle(RichTitle rich) {
      if(rich != null) {
         return RichTitleText.flatten(rich, getFormatInfo().getFormat(TITLEPATH, false),
                                      getRunTranslator());
      }

      return titleInfo.getTitle(getFormatInfo().getFormat(TITLEPATH),
                                getViewsheet(), getName());
   }

   /**
    * Get the translator of the chart's text IDs for its rich title runs.
    * @return the translator, which leaves every run as it is when the chart has no text IDs.
    */
   public RunTranslator getRunTranslator() {
      return RichTitleLocalization.translator(getViewsheet(), getName());
   }

   /**
    * Get the sentence a screen reader says for the rich title.
    * @return the spoken title, or null when the rich title is not active or says nothing.
    */
   public String getSpokenTitle() {
      return isRichTitleActive() ? getSpokenTitle(getRuntimeRichTitle()) : null;
   }

   /**
    * Get what a screen reader says for the title as the running script reads it: the sentence
    * of an active rich title, else the one-line title.
    * @return the spoken title, or null when it says nothing.
    */
   public String getScriptSpokenTitle() {
      RichTitle rich = getScriptRichTitle();
      return isRichTitleActive() ? getSpokenTitle(rich) : getTitle(rich);
   }

   // the rich title without what stronger scripts made of the values the script changes
   private RichTitle getScriptRichTitle() {
      RichTitle rich = getRichTitle();
      return rich == null ? null : rich.scriptTitle();
   }

   private String getSpokenTitle(RichTitle rich) {
      return RichTitleSpeech.sentence(
         rich, getFormatInfo().getFormat(TITLEPATH, false), getRunTranslator(),
         getKeyEntries());
   }

   /**
    * Get the rich title.
    * @return the rich title, or null when the title is plain text.
    */
   public RichTitle getRichTitle() {
      return titleInfo.getRichTitle();
   }

   /**
    * Get the rich title with the values scripts gave it, to draw and read; never store it.
    * @return the runtime title, or null when the title is plain text.
    */
   public RichTitle getRuntimeRichTitle() {
      RichTitle rich = getRichTitle();
      return rich == null ? null : rich.runtimeTitle();
   }

   /**
    * Set the rich title.
    * @param richTitle the rich title, or null for a plain text title.
    */
   public void setRichTitle(RichTitle richTitle) {
      titleInfo.setRichTitle(richTitle);
   }

   /**
    * Check whether the rich title is drawn, which needs a modern marked chart.
    * @return true if a rich title is set and the chart is modern marked.
    */
   public boolean isRichTitleActive() {
      return getRichTitle() != null && VizContext.of(this).modern;
   }

   /**
    * Get the legend entries of the chart's last built plot, for the rich title's keys.
    * @return the key entries, or {@link KeyEntries#NONE} before any are recorded.
    */
   public KeyEntries getKeyEntries() {
      KeyEntries keys = keyEntries;
      return keys == null ? KeyEntries.NONE : keys;
   }

   /**
    * Set the legend entries of the chart's last built plot.
    * @param keys the key entries, or null for none.
    */
   public void setKeyEntries(KeyEntries keys) {
      this.keyEntries = keys;
   }

   /**
    * Get the series colours of the chart's last built plot.
    * @return the series colours, or {@link SeriesColors#NONE} before any are recorded.
    */
   public SeriesColors getSeriesColors() {
      SeriesColors colors = seriesColors;
      return colors == null ? SeriesColors.NONE : colors;
   }

   /**
    * Set the series colours of the chart's last built plot.
    * @param seriesColors the series colours, or null for none.
    */
   public void setSeriesColors(SeriesColors seriesColors) {
      this.seriesColors = seriesColors;
   }

   /**
    * Resolve the rich title at the lane width of the chart's own pixel size.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle() {
      return resolveRichTitle(VizContext.of(this).dark);
   }

   /**
    * Resolve the rich title at the lane width of the chart's own pixel size for a given look.
    * @param dark true to resolve tones for a dark chart.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(boolean dark) {
      return resolveRichTitle(dark, false);
   }

   /**
    * Resolve the rich title at the lane width of the chart's own pixel size for a given look.
    * @param dark true to resolve tones for a dark chart.
    * @param export true to leave out the info symbols, as an export draws it.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(boolean dark, boolean export) {
      if(!isRichTitleActive()) {
         return null;
      }

      return resolveRichTitle(getRichTitleLaneWidth(getPixelSize().width), dark, export);
   }

   /**
    * Resolve the rich title at a given lane width.
    * @param laneWidth the width of the lane's content box.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(int laneWidth) {
      return resolveRichTitle(laneWidth, VizContext.of(this).dark);
   }

   /**
    * Resolve the rich title at a given lane width for a given look.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark chart.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark) {
      return resolveRichTitle(laneWidth, dark, false);
   }

   /**
    * Resolve the rich title at a given lane width for a given look.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark chart.
    * @param export true to leave out the info symbols, as an export draws it.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark, boolean export) {
      return resolveRichTitle(laneWidth, dark, export, 0);
   }

   /**
    * Resolve the rich title at a given lane width clear of a lead at the lane's top right.
    * @param laneWidth the width of the lane's content box.
    * @param dark true to resolve tones for a dark chart.
    * @param export true to leave out the info symbols, as an export draws it.
    * @param lead the width the rows beside the lane's top right keep clear, 0 for none.
    * @return the resolved title, or null unless the rich title is active.
    */
   public ResolvedRichTitle resolveRichTitle(int laneWidth, boolean dark, boolean export,
                                             int lead)
   {
      if(!isRichTitleActive()) {
         return null;
      }

      int author = isUserTitleHeight() ? getTitleHeightValue() : 0;
      VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH, false);
      RichTitle rt = getRuntimeRichTitle();
      Insets insets = getRichTitleInsets(titleFormat);
      int minHeight = VSDensityDefaults.titleHeight(VizContext.of(this));
      Map<String, RunContent> content = RichTitleResolver.content(
         rt, titleFormat, dark, getSeriesColors(), getKeyEntries(), export, getRunTranslator());

      synchronized(this) {
         if(richTitleCache == null) {
            richTitleCache = new ResolvedTitleCache();
         }
      }

      return richTitleCache.get(
         rt, content, insets, laneWidth, minHeight, author, dark, lead,
         () -> RichTitleResolver.resolve(rt, content, insets, laneWidth, minHeight, author,
                                         dark, lead, TextMeasurer.common()));
   }

   /**
    * Resolve the rich title an enlarged chart draws: at the lane of its max size, its rows
    * clear of the viewer's way back to the dashboard.
    * @return the resolved title, or null unless the chart is enlarged and its rich title is
    *         active.
    */
   public ResolvedRichTitle resolveMaxModeRichTitle() {
      Dimension size = maxSize;

      if(size == null) {
         return null;
      }

      return resolveRichTitle(getRichTitleLaneWidth(size.width), VizContext.of(this).dark, false,
                              getMaxModeLead());
   }

   /**
    * Get the title height when the chart is drawn at a given width.
    * @param objectWidth the width the chart is drawn at.
    * @return the height of the rich title lane at that width, or the title height.
    */
   public int getTitleHeight(int objectWidth) {
      return getTitleHeight(objectWidth, false);
   }

   /**
    * Get the title height when the chart is drawn at a given width.
    * @param objectWidth the width the chart is drawn at.
    * @param export true for the export layout, which leaves out info symbols.
    * @return the height of the rich title lane at that width, or the title height.
    */
   public int getTitleHeight(int objectWidth, boolean export) {
      return getTitleHeight(objectWidth, export, 0);
   }

   private int getTitleHeight(int objectWidth, boolean export, int lead) {
      if(isRichTitleActive() && !isUserTitleHeight()) {
         return resolveRichTitle(getRichTitleLaneWidth(objectWidth),
                                 VizContext.of(this).dark, export, lead).getLaneHeight();
      }

      return getTitleHeight();
   }

   /**
    * Get the title height of an enlarged chart, its rich title's rows clear of the viewer's way
    * back to the dashboard.
    * @return the height of the rich title lane at the max size, or the title height.
    */
   public int getMaxModeTitleHeight() {
      Dimension size = maxSize;
      return size == null ? getTitleHeight() :
         getTitleHeight(size.width, false, getMaxModeLead());
   }

   /**
    * Get the info footnote an export or print draws at the bottom of the chart.
    * @param objectWidth the width the chart is drawn at.
    * @param objectHeight the height the chart is drawn at.
    * @param dark true for the dark look's ink.
    * @return the footnote, or null unless a visible, active rich title asks for one, has an
    *         info symbol with text, and leaves the plot room under the export title.
    */
   public ResolvedFootnote getFootnote(int objectWidth, int objectHeight, boolean dark) {
      RichTitle rt = getRuntimeRichTitle();

      if(rt == null || !rt.isInfoFootnote() || !isTitleVisible() || !isRichTitleActive()) {
         return null;
      }

      VSCompositeFormat titleFormat = getFormatInfo().getFormat(TITLEPATH, false);
      List<RichTitleFootnote.Note> notes = RichTitleFootnote.notes(rt, titleFormat, getRunTranslator());

      if(notes.isEmpty()) {
         return null;
      }

      Insets insets = getFootnoteInsets();
      Font font = titleFormat == null ? null : titleFormat.getFont();
      font = font == null ? new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.BOLD, 11) : font;
      // the band and its gap take at most a third of the chart
      int maxHeight = objectHeight / 3 - ResolvedFootnote.GAP;
      ResolvedFootnote fn = RichTitleFootnote.layout(
         notes, font, objectWidth - insets.left - insets.right, maxHeight, dark,
         TextMeasurer.common());

      // no band that would leave the plot no room or reach the title
      if(fn != null && objectHeight - insets.top - insets.bottom -
         getTitleHeight(objectWidth, true) - fn.getBand() <= 0)
      {
         return null;
      }

      return fn;
   }

   /**
    * Get the height an export or print takes off the plot for the info footnote.
    * @param objectWidth the width the chart is drawn at.
    * @param objectHeight the height the chart is drawn at.
    * @return the footnote height plus its gap above, or 0 when there is no footnote.
    */
   public int getFootnoteBand(int objectWidth, int objectHeight) {
      ResolvedFootnote fn = getFootnote(objectWidth, objectHeight, false);
      return fn == null ? 0 : fn.getBand();
   }

   /**
    * Get the space between the chart's edges and its info footnote.
    * @return the chart padding plus the chart border.
    */
   public Insets getFootnoteInsets() {
      Insets padding = getPadding();
      Insets insets = padding == null ? new Insets(0, 0, 0, 0) : (Insets) padding.clone();
      VSCompositeFormat format = getFormat();
      Insets borders = format == null ? null : format.getBorders();

      if(borders != null) {
         insets.top += (int) Math.ceil(Common.getLineWidth(borders.top));
         insets.left += (int) Math.ceil(Common.getLineWidth(borders.left));
         insets.bottom += (int) Math.ceil(Common.getLineWidth(borders.bottom));
         insets.right += (int) Math.ceil(Common.getLineWidth(borders.right));
      }

      return insets;
   }

   /**
    * Get the title height of an export, drawn at the chart's own width.
    * @return the height of the rich title lane without info symbols, or the title height.
    */
   public int getExportTitleHeight() {
      if(isTitleVisible() && isRichTitleActive()) {
         return getTitleHeight(getPixelSize().width, true);
      }

      return getTitleHeight();
   }

   /**
    * Get the title height when the rich title lane's content box has a given width.
    * @param laneWidth the width of the lane's content box.
    * @return the height of the rich title lane at that width, or the title height.
    */
   public int getTitleHeightAtLane(int laneWidth) {
      return getTitleHeightAtLane(laneWidth, false);
   }

   /**
    * Get the title height when the rich title lane's content box has a given width.
    * @param laneWidth the width of the lane's content box.
    * @param export true for the export layout, which leaves out info symbols.
    * @return the height of the rich title lane at that width, or the title height.
    */
   public int getTitleHeightAtLane(int laneWidth, boolean export) {
      if(isRichTitleActive() && !isUserTitleHeight()) {
         return resolveRichTitle(laneWidth, VizContext.of(this).dark, export).getLaneHeight();
      }

      return getTitleHeight();
   }

   /**
    * Get the space between the title lane's edges and its rich content.
    * @return the title border, as the browser draws it, plus the title padding.
    */
   public Insets getRichTitleInsets() {
      return getRichTitleInsets(getFormatInfo().getFormat(TITLEPATH, false));
   }

   private Insets getRichTitleInsets(VSCompositeFormat titleFormat) {
      Insets tp = getTitlePadding();
      Insets border = VSCSSUtil.getBorderWidths(titleFormat);

      if(tp == null) {
         return border;
      }

      return new Insets(tp.top + border.top, tp.left + border.left,
                        tp.bottom + border.bottom, tp.right + border.right);
   }

   /**
    * Get the width of the rich title's content box in a chart drawn at a given width.
    * @param objectWidth the width the chart is drawn at.
    * @return the width less the chart padding, the title border and the title padding.
    */
   public int getRichTitleLaneWidth(int objectWidth) {
      Insets cp = getPadding();
      Insets insets = getRichTitleInsets();
      return objectWidth - (cp == null ? 0 : cp.left + cp.right) - insets.left - insets.right;
   }

   /**
    * Set the run time title.
    * @param value the specified title.
    */
   public void setTitle(String value) {
      RichTitle rich = titleInfo.getRichTitle();

      if(rich == null) {
         titleInfo.setTitle(value);
         return;
      }

      // a script write goes to the title run, and a symbol or no such run ignores it
      if(rich.getRun(RichTitleLocalization.TITLE_RUN_ID) instanceof TextRun run) {
         // the later write wins
         if(rich.isRunOverridden(run.getId(), TitleProperty.VALUE)) {
            rich.overrideRun(run.getId(), TitleProperty.VALUE, RichTitle.INHERIT);
         }

         run.getValue().setRValue(value);
         titleWritten = true;
      }
   }

   /**
    * Get the title a script reads: the text of the rich title's title run, else the one-line
    * title.
    * @return the title text, or null when the title run has no value.
    */
   public String getScriptTitle() {
      RichTitle rich = getScriptRichTitle();

      if(rich != null && rich.getRun(RichTitleLocalization.TITLE_RUN_ID) instanceof TextRun run) {
         if(run.getValue().getRuntimeValue(true) == null) {
            return null;
         }

         return RichTitleText.runText(run, getFormatInfo().getFormat(TITLEPATH, false),
                                      getRunTranslator());
      }

      return getTitle(rich);
   }

   /**
    * Take the mark of a script write to the rich title.
    * @return true if a script changed the title since the mark was last taken.
    */
   public boolean takeTitleWritten() {
      RichTitle rich = getRichTitle();
      boolean overridden = rich != null && rich.takeWritten();
      boolean written = titleWritten;
      titleWritten = false;
      return written || overridden;
   }

   /**
    * Get the title value in design time.
    * @return the title value of assembly.
    */
   public String getTitleValue() {
      return titleInfo.getTitleValue();
   }

   /**
    * Set the design time title value.
    * @param value the specified title value.
    */
   public void setTitleValue(String value) {
      titleInfo.setTitleValue(value);
   }

   /**
    * Check whether current assembly title is visible in run time.
    * @return true if title is visible, otherwise false.
    */
   public boolean isTitleVisible() {
      return titleInfo.isTitleVisible();
   }

   /**
    * Set the runtime title visible.
    * @param visible true if title is visible, otherwise false.
    */
   public void setTitleVisible(boolean visible) {
      titleInfo.setTitleVisible(visible);
   }

   /**
    * Check whether current assembly title is visible in design time.
    * @return true if title is visible, otherwise false.
    */
   public boolean getTitleVisibleValue() {
      return titleInfo.getTitleVisibleValue();
   }

   /**
    * Set the design time title visible value.
    * @param visible true if title is visible, otherwise false.
    */
   public void setTitleVisibleValue(boolean visible) {
      titleInfo.setTitleVisibleValue(visible + "");
   }

   /**
    * Copy the design time title visible value of another chart, an expression as it is.
    */
   public void copyTitleVisibleValue(ChartVSAssemblyInfo from) {
      titleInfo.copyTitleVisibleValue(from.titleInfo);
   }

   /**
    * Get the run time title height.
    * @return the title height of assembly.
    */
   public int getTitleHeight() {
      if(isRichTitleActive() && !isUserTitleHeight()) {
         return resolveRichTitle().getLaneHeight();
      }

      return VSDensityDefaults.titleHeight(this, titleInfo.getTitleHeight());
   }

   /**
    * Set the run time title height.
    * @param value the specified title height.
    */
   public void setTitleHeight(int value) {
      titleInfo.setTitleHeight(value);
   }

   /**
    * Get the title height value in design time.
    * @return the title height value of assembly.
    */
   public int getTitleHeightValue() {
      return titleInfo.getTitleHeightValue();
   }

   /**
    * Set the design time title height value.
    * @param value the specified title height value.
    */
   public void setTitleHeightValue(int value) {
      titleInfo.setTitleHeightValue(value);
   }

   @Override
   public boolean isUserTitleHeight() {
      return titleInfo.isUserTitleHeight();
   }

   @Override
   public void setUserTitleHeight(boolean user) {
      titleInfo.setUserTitleHeight(user);
   }

   /**
    * Whether the author set the plot's bar corner radius. Distinguishes a deliberate value from
    * the mark-dependent seed, so seedChromeDefaults substitutes for the latter only.
    */
   public boolean isUserBarCornerRadius() {
      return userBarCornerRadius;
   }

   /**
    * Set whether the bar corner radius was set by the author.
    */
   public void setUserBarCornerRadius(boolean userBarCornerRadius) {
      this.userBarCornerRadius = userBarCornerRadius;
   }

   /**
    * Whether the author set the plot's smooth-lines option. Distinguishes a deliberate value from
    * the mark-dependent seed, so seedChromeDefaults substitutes for the latter only.
    */
   public boolean isUserSmoothLines() {
      return userSmoothLines;
   }

   /**
    * Set whether the smooth-lines option was set by the author.
    */
   public void setUserSmoothLines(boolean userSmoothLines) {
      this.userSmoothLines = userSmoothLines;
   }

   /**
    * Whether the legend's entry count last measured as crowded.
    */
   public boolean isLegendCrowded() {
      return legendCrowded;
   }

   public void setLegendCrowded(boolean legendCrowded) {
      this.legendCrowded = legendCrowded;
   }

   /**
    * Ask for the next draw to count the legend's entries.
    */
   public void requestLegendCount() {
      legendCountPending = true;
   }

   public void clearLegendCountPending() {
      legendCountPending = false;
   }

   public boolean isLegendCountPending() {
      return legendCountPending;
   }

   /**
    * Whether a count is pending on a marked chart whose legend position is not the author's.
    */
   public boolean needsLegendCount() {
      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();
      return legendCountPending && getVizMark() != null && legends != null &&
         !legends.isUserLayout();
   }

   /**
    * Save a legend count's verdict and re-seed the legend position and titles from it.
    * @return true when the design legend layout changed.
    */
   public boolean applyLegendCount(boolean crowded) {
      // only a marked chart keeps a verdict
      if(getVizMark() == null) {
         return false;
      }

      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();
      int layout = legends == null ? 0 : legends.getLayout();
      VizContext ctx = VizContext.of(this);

      setLegendCrowded(crowded);
      clearLegendCountPending();
      seedLegendPlacement(ctx, ResolvedChartType.of(getVSChartInfo()));
      seedLegendTitles(ctx);

      return legends != null && legends.getLayout() != layout;
   }

   /**
    * The key the per-type seed last ran for, or null before the first observation.
    */
   public ResolvedChartType getSeededType() {
      return seededType;
   }

   protected void seedTypeDefaults(VizContext ctx, ResolvedChartType type) {
      seedLegendPlacement(ctx, type);
      seedLegendTitles(ctx);
      // a type change can rebuild the shape frame as a classic list
      seedShapeLists(ctx);
      // values that depend on the resolved type; written on both branches
      seedAxisLines(ctx, type);
      seedSharedRange(ctx, type);
      seedAxisTitles(ctx, type);
      seedXGrid(ctx, type);
      seedYGrid(ctx, type);
      seedPlotAlpha(ctx, type);
      // the legacy branch replaces only a modern value
      seedChartColor(ctx, type);
      // a measure a conversion made, such as the one that shaded a map, starts on the classic
      // slot; the same position mapping as Modernize and Revert, so a chosen colour stays
      if(getVSChartInfo() != null) {
         seedMeasureColors(getVSChartInfo(), ctx);
      }

      // a position mapping, so a classic value stays on the legacy branch
      seedNodeColor(getVSChartInfo(), ctx);
      // modern only; the classic value stays in legacySmoothLines()
      seedSmoothLines(ctx, type);
      seedValuesVisible(ctx, type);
      seedSizeLegend(ctx, type);
      seedDirectionColors(ctx, type);
      seedSummaryColors(ctx);
   }

   // up and down frames follow the resolved type; whether they draw is decided at render
   private void seedDirectionColors(VizContext ctx, ResolvedChartType type) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      if(ctx.modern && VSChartDirectionColors.isDirectionType(type.type())) {
         StaticColorFrameWrapper up = info.getUpColorFrameWrapper();
         StaticColorFrameWrapper down = info.getDownColorFrameWrapper();

         if(up == null) {
            up = new StaticColorFrameWrapper();
            info.setUpColorFrameWrapper(up);
         }

         if(down == null) {
            down = new StaticColorFrameWrapper();
            info.setDownColorFrameWrapper(down);
         }

         up.setDefaultColor(VSChartPaletteDefaults.directionUp(ctx));
         down.setDefaultColor(VSChartPaletteDefaults.directionDown(ctx));
      }
      else {
         if(isSeedOnly(info.getUpColorFrameWrapper())) {
            info.setUpColorFrameWrapper(null);
         }

         if(isSeedOnly(info.getDownColorFrameWrapper())) {
            info.setDownColorFrameWrapper(null);
         }
      }
   }

   // a frame holding no author or stylesheet colour
   private static boolean isSeedOnly(StaticColorFrameWrapper wrapper) {
      return wrapper != null && wrapper.getUserColor() == null &&
         !(wrapper.getVisualFrame() instanceof StaticColorFrame &&
           ((StaticColorFrame) wrapper.getVisualFrame()).getCssColor() != null);
   }

   // the waterfall Total, on every aggregate so a measure that becomes a waterfall holds it
   private void seedSummaryColors(VizContext ctx) {
      VSChartInfo info = getVSChartInfo();

      if(info == null) {
         return;
      }

      for(boolean runtime : new boolean[]{ false, true }) {
         for(ChartRef ref : info.getBindingRefs(runtime)) {
            if(!(ref instanceof ChartAggregateRef)) {
               continue;
            }

            ColorFrameWrapper summary = ((ChartAggregateRef) ref).getSummaryColorFrameWrapper();

            if(!(summary instanceof StaticColorFrameWrapper)) {
               continue;
            }

            StaticColorFrameWrapper sw = (StaticColorFrameWrapper) summary;
            Color current = sw.getDefaultColor();
            boolean neutral = VSChartPaletteDefaults.isNeutralToken(current);

            if(ctx.modern) {
               if(neutral || VSChartAggregateRef.DEFAULT_SUMMARY_COLOR.equals(current)) {
                  sw.setDefaultColor(VSChartPaletteDefaults.directionNeutral(ctx));
               }
            }
            else if(neutral) {
               sw.setDefaultColor(VSChartAggregateRef.DEFAULT_SUMMARY_COLOR);
            }
         }
      }
   }

   // the chart-level colour, which relation edges, maps and radar draw; default tier only
   private void seedChartColor(VizContext ctx, ResolvedChartType type) {
      VSChartInfo info = getVSChartInfo();
      ColorFrameWrapper wrapper = info == null ? null : info.getColorFrameWrapper();

      if(wrapper instanceof StaticColorFrameWrapper) {
         StaticColorFrameWrapper sw = (StaticColorFrameWrapper) wrapper;
         Color current = sw.getDefaultColor();
         sw.setDefaultColor(ctx.modern ? modernChartColor(current, ctx, type) :
                               legacyChartColor(current, type));
      }
   }

   private static Color modernChartColor(Color current, VizContext ctx, ResolvedChartType type) {
      if(GraphTypes.isRelation(type.type())) {
         return VSChartChromeDefaults.axisLineColor(ctx);
      }

      if(type.mapPolygonOnly()) {
         return GraphUtil.getMapDefaultColor(ctx);
      }

      if(isPaletteColor(current, ctx)) {
         return VSChartPaletteDefaults.reseatStaticColor(current, ctx);
      }

      // the grey, a map tint or the classic region colour left by another type
      if(VSChartPaletteDefaults.isModernChartColor(current) ||
         GraphUtil.MAP_DEFAULT_COLOR.equals(current))
      {
         return VSChartPaletteDefaults.activePalette(ctx)[0];
      }

      return current;
   }

   private static Color legacyChartColor(Color current, ResolvedChartType type) {
      // a classic value stays, so a classic chart's XML is unchanged
      if(!VSChartPaletteDefaults.isModernChartColor(current)) {
         return current;
      }

      if(type.mapPolygonOnly()) {
         return GraphUtil.getMapDefaultColor();
      }

      return isPaletteColor(current, VizContext.LEGACY) ?
         VSChartPaletteDefaults.reseatStaticColor(current, VizContext.LEGACY) :
         CategoricalColorFrame.COLOR_PALETTE.get(0);
   }

   // a colour the position mapping knows, in the context's palette or another
   private static boolean isPaletteColor(Color color, VizContext ctx) {
      return color != null &&
         (!color.equals(VSChartPaletteDefaults.reseatStaticColor(color, ctx)) ||
          Arrays.asList(VSChartPaletteDefaults.staticPalette(ctx)).contains(color));
   }

   private void seedXGrid(VizContext ctx, ResolvedChartType type) {
      int style = ctx.modern ? VSChartTypeDefaults.xGridStyle(type) : StyleConstants.NONE;
      seedXGrid(getChartDescriptor(), style);
      // a script-made runtime copy, which the render prefers; its user tier stays
      seedXGrid(getRTChartDescriptor(), style);
   }

   private static void seedXGrid(ChartDescriptor desc, int style) {
      PlotDescriptor plot = desc == null ? null : desc.getPlotDescriptor();

      if(plot != null) {
         plot.setXGridStyle(style, CompositeValue.Type.DEFAULT);
      }
   }

   private void seedYGrid(VizContext ctx, ResolvedChartType type) {
      int style = ctx.modern ? VSChartTypeDefaults.yGridStyle(type) : StyleConstants.THIN_LINE;
      seedYGrid(getChartDescriptor(), style);
      // a script-made runtime copy, which the render prefers; its user tier stays
      seedYGrid(getRTChartDescriptor(), style);
   }

   private static void seedYGrid(ChartDescriptor desc, int style) {
      PlotDescriptor plot = plotOf(desc);

      if(plot != null) {
         plot.setYGridStyle(style, CompositeValue.Type.DEFAULT);
      }
   }

   // an author's choice stands; the legacy branch turns a seeded value back off
   private void seedValuesVisible(VizContext ctx, ResolvedChartType type) {
      PlotDescriptor plot = plotOf(getChartDescriptor());

      if(plot == null || plot.isUserValuesVisible()) {
         return;
      }

      VSChartInfo info = getVSChartInfo();
      boolean textBound = info != null && info.getTextField() != null;
      boolean show = ctx.modern && VSChartTypeDefaults.valuesVisible(type, textBound);
      PlotDescriptor rplot = plotOf(getRTChartDescriptor());

      // a script-made runtime copy follows unless the script changed its value
      if(rplot != null && rplot.isValuesVisible() == plot.isValuesVisible()) {
         rplot.setValuesVisible(show);
      }

      plot.setValuesVisible(show);
   }

   // the treemap family hides its size legend while the author has not chosen; others show it
   private void seedSizeLegend(VizContext ctx, ResolvedChartType type) {
      boolean show = !ctx.modern || VSChartTypeDefaults.sizeLegendVisible(type);

      for(ChartDescriptor chartDesc : new ChartDescriptor[] { desc, rdesc }) {
         LegendsDescriptor legends = chartDesc == null ? null : chartDesc.getLegendsDescriptor();
         LegendDescriptor size = legends == null ? null : legends.getSizeLegendDescriptor();

         if(size != null && !size.isUserVisible()) {
            size.setVisible(show);
            size.setMaxModeVisible(show);
         }
      }
   }

   // the fill transparency; -1 is auto, so a legacy chart keeps the element's own
   private void seedPlotAlpha(VizContext ctx, ResolvedChartType type) {
      double alpha = ctx.modern ? VSChartTypeDefaults.plotAlpha(type) : -1;
      seedPlotAlpha(getChartDescriptor(), alpha);
      // a script-made runtime copy, which the render prefers; its user tier stays
      seedPlotAlpha(getRTChartDescriptor(), alpha);
   }

   private static void seedPlotAlpha(ChartDescriptor desc, double alpha) {
      PlotDescriptor plot = plotOf(desc);

      if(plot != null) {
         plot.setAlpha(alpha, CompositeValue.Type.DEFAULT);
      }
   }

   private void seedSmoothLines(VizContext ctx, ResolvedChartType type) {
      PlotDescriptor plot = plotOf(getChartDescriptor());

      if(!ctx.modern || isUserSmoothLines() || plot == null) {
         return;
      }

      boolean smooth = VSChartTypeDefaults.smoothLines(type.type());
      PlotDescriptor rplot = plotOf(getRTChartDescriptor());

      // a script-made runtime copy follows unless the script changed its value
      if(rplot != null && rplot.isSmoothLines() == plot.isSmoothLines()) {
         rplot.setSmoothLines(smooth);
      }

      plot.setSmoothLines(smooth);
   }

   // writes the position while the author has not chosen one; legacy keeps the classic right
   private void seedLegendPlacement(VizContext ctx, ResolvedChartType type) {
      int layout = ctx.modern ?
         VSChartTypeDefaults.legendLayout(type, VSChartTypeDefaults.colorRamp(getVSChartInfo()),
                                          isLegendCrowded()) : LegendsDescriptor.RIGHT;

      for(ChartDescriptor chartDesc : new ChartDescriptor[] { desc, rdesc }) {
         LegendsDescriptor legends = chartDesc == null ? null : chartDesc.getLegendsDescriptor();

         if(legends != null && !legends.isUserLayout()) {
            legends.setLayout(layout);
         }
      }
   }

   /**
    * Re-run the legend position seed for the current resolved type, on a marked chart only.
    */
   public void reseedLegendPlacement() {
      if(getVizMark() != null) {
         seedLegendPlacement(VizContext.of(this), ResolvedChartType.of(getVSChartInfo()));
      }
   }

   // hides the title of a modern top or bottom legend unless the author chose its visibility
   private void seedLegendTitles(VizContext ctx) {
      LegendsDescriptor legends = desc == null ? null : desc.getLegendsDescriptor();

      if(legends == null) {
         return;
      }

      boolean visible = VSChartChromeDefaults.legendTitleVisible(ctx, legends.getLayout());
      Set<LegendDescriptor> all = Collections.newSetFromMap(new IdentityHashMap<>());

      for(ChartDescriptor chartDesc : new ChartDescriptor[] { desc, rdesc }) {
         LegendsDescriptor ld = chartDesc == null ? null : chartDesc.getLegendsDescriptor();

         if(ld != null) {
            all.add(ld.getColorLegendDescriptor());
            all.add(ld.getShapeLegendDescriptor());
            all.add(ld.getSizeLegendDescriptor());
         }
      }

      VSChartInfo vinfo = getVSChartInfo();

      if(vinfo != null) {
         for(boolean runtime : new boolean[] { false, true }) {
            for(AestheticRef aref : vinfo.getAestheticRefs(runtime)) {
               all.add(aref.getLegendDescriptor());
            }
         }
      }

      for(LegendDescriptor legend : all) {
         if(legend != null && !legend.isUserTitleVisible()) {
            legend.setTitleVisible(visible);
         }
      }
   }

   /**
    * Re-run the legend title seed for the current position, on a marked chart only.
    */
   public void reseedLegendTitles() {
      if(getVizMark() != null) {
         seedLegendTitles(VizContext.of(this));
      }
   }

   private static PlotDescriptor plotOf(ChartDescriptor desc) {
      return desc == null ? null : desc.getPlotDescriptor();
   }

   /**
    * Re-run the per-type seed when a marked chart's resolved type changed; otherwise only record.
    */
   public void reseedIfResolvedTypeChanged() {
      ResolvedChartType now = ResolvedChartType.of(cinfo);

      List<String> key = VSChartTypeDefaults.legendBindingKey(cinfo);
      boolean guard = drillCountGuard;
      drillCountGuard = false;

      if(getVizMark() != null && seededType != null && !seededType.equals(now)) {
         seedTypeDefaults(VizContext.of(this), now);
         requestLegendCount();
      }
      else if(getVizMark() != null && seededLegendKey != null && !seededLegendKey.equals(key)) {
         seedLegendPlacement(VizContext.of(this), now);
         seedLegendTitles(VizContext.of(this));
         seedValuesVisible(VizContext.of(this), now);
         seedSizeLegend(VizContext.of(this), now);
         requestLegendCount();
      }

      if(guard) {
         legendCountPending = drillCountPending;
      }

      seededType = now;
      seededLegendKey = key;
   }

   /**
    * Called before a drill: the re-seed it causes may run, but must not leave a count request
    * behind. An edit not yet seen stays an edit.
    */
   public void guardLegendCountFromDrill() {
      // sticky, so a second field of one action does not compare against the first's changes
      if(drillCountGuard) {
         return;
      }

      drillCountGuard = seededType != null && seededLegendKey != null &&
         seededType.equals(ResolvedChartType.of(cinfo)) &&
         seededLegendKey.equals(VSChartTypeDefaults.legendBindingKey(cinfo));
      drillCountPending = legendCountPending;
   }

   /**
    * Called when the drill's own update is done, so a guard never outlives the drill.
    */
   public void disarmLegendCountGuard() {
      drillCountGuard = false;
   }

   /**
    * Re-seed after a descriptor swap; an unmarked chart only when a marked one shared it.
    */
   public void reseedTypeDefaults(boolean sharedWithMarked) {
      ResolvedChartType now = ResolvedChartType.of(cinfo);

      if(getVizMark() != null) {
         seedTypeDefaults(VizContext.of(this), now);
      }
      else if(sharedWithMarked) {
         seedChromeDefaults(VizContext.of(this));
      }

      seededType = now;
      seededLegendKey = VSChartTypeDefaults.legendBindingKey(cinfo);
   }

   @Override
   public Insets getTitlePadding() {
      return titleInfo.getPadding();
   }

   @Override
   public void setTitlePadding(Insets padding, CompositeValue.Type type) {
      titleInfo.setPadding(padding, type);
   }

   public ConditionList getDrillFilterConditionList(String field) {
      return drillFilter.getDrillFilterConditionList(field);
   }

   public void setDrillFilterConditionList(String field, ConditionList drillCondition) {
      drillFilter.setDrillFilterConditionList(field, drillCondition);
   }

   public DrillFilterInfo getDrillFilterInfo() {
      return drillFilter;
   }

   public void setDrillFilterInfo(DrillFilterInfo info) {
      drillFilter = info;
   }

   public ChartTree getChartTree() {
      return chartTree;
   }

   @Override
   public DateComparisonInfo getDateComparisonInfo() {
      return this.dateComparison;
   }

   @Override
   public void setDateComparisonInfo(DateComparisonInfo info) {
      dateComparison = info;
   }

   @Override
   public void clearRuntimeDateComparisonRefs() {
      setDateComparisonRef(null);

      if(cinfo != null) {
         cinfo.setRuntimeDateComparisonRefs(null);
      }
   }

   @Override
   public void resetRuntimeDateComparisonInfo() {
      comparisonShareFrom = null;
      setDateComparisonRef(null);
      setDateComparisonInfo(null);

      if(cinfo != null) {
         cinfo.setRuntimeDateComparisonRefs(null);
      }
   }

   @Override
   public String getComparisonShareFrom() {
      return comparisonShareFrom;
   }

   @Override
   public void setComparisonShareFrom(String assemblyFullName) {
      comparisonShareFrom = assemblyFullName;
   }

   @Override
   public void setDateComparisonRef(VSDataRef ref) {
      if(cinfo != null) {
         cinfo.setDateComparisonRef(ref);
      }
   }

   @Override
   public VSDataRef getDateComparisonRef() {
      return cinfo != null ? cinfo.getDateComparisonRef() : null;
   }

   public boolean isNoData() {
      return noData;
   }

   public void setNoData(boolean noData) {
      this.noData = noData;
   }

   public Integer getSummarySortCol() {
      return summarySortCol.getIntValue(false, -1);
   }

   public void setSummarySortCol(int summarySortCol) {
      this.summarySortCol.setRValue(summarySortCol + "");
   }

   public Integer getSummarySortColValue() {
      return summarySortCol.getIntValue(true, -1);
   }

   public void setSummarySortColValue(int summarySortCol) {
      this.summarySortCol.setDValue(summarySortCol + "");
   }

   public Integer getSummarySortVal() {
      return summarySortVal.getIntValue(false, -1);
   }

   public void setSummarySortVal(int summarySortVal) {
      this.summarySortVal.setRValue(summarySortVal + "");
   }

   public Integer getSummarySortValValue() {
      return summarySortVal.getIntValue(true, 0);
   }

   public void setSummarySortValValue(int summarySortVal) {
      this.summarySortVal.setDValue(summarySortVal + "");
   }

   /**
    * Return fields which are temporarily generated for expand the data as dc required,
    * and this part of temp fields also used to date compare(other temp fields are not used
    * in date compare, just used to expand the data).
    */
   @Override
   public XDimensionRef[] getTempDateGroupRef() {
      DateComparisonInfo dinfo =
         DateComparisonUtil.getDateComparison(this, getViewsheet());
      return dinfo == null ? null : dinfo.getTempDateGroupRef(this);
   }

   @Override
   public boolean supportDateComparison() {
      VSChartInfo vsChartInfo = getVSChartInfo();

      if(vsChartInfo == null) {
         return false;
      }

      return DateComparisonUtil.supportDateComparison(vsChartInfo, true);
   }

   @Override
   public DataRef getDCBIndingRef(String refName) {
      if(DateComparisonUtil.getDateComparison(this, vs) == null || !supportDateComparison()) {
         return null;
      }

      VSChartInfo chartInfo = getVSChartInfo();

      if(chartInfo == null) {
         return null;
      }

      ChartRef[] refs = chartInfo.getRuntimeDateComparisonRefs();

      for(ChartRef ref : refs) {
         if(ref != null && Tool.equals(ref.getFullName(), refName)) {
            return ref;
         }
      }

      return null;
   }

   public void updateChartTypeCssAttribute() {
      FormatInfo formatInfo = getFormatInfo();
      VSCompositeFormat fmt = formatInfo.getFormat(VSAssemblyInfo.OBJECTPATH);

      if(fmt != null) {
         CSSChartStyles.ChartType chartType = CSSChartStyles.getChartType(getVSChartInfo());
         CSSAttr attr = new CSSAttr("type", chartType.getCssName());
         fmt.getCSSFormat().getCSSParam().setCSSAttributes(attr);
      }
   }

   public ArrayList<CSSParameter> getCssParentParameters() {
      FormatInfo formatInfo = getFormatInfo();
      VSCompositeFormat objFmt = formatInfo.getFormat(VSAssemblyInfo.OBJECTPATH);

      if(objFmt == null) {
         return null;
      }

      ArrayList<CSSParameter> parentParams = new ArrayList<>();
      VSCompositeFormat sheetFormat = formatInfo.getFormat(VSAssemblyInfo.SHEETPATH);

      if(sheetFormat != null) {
         parentParams.add(sheetFormat.getCSSFormat().getCSSParam());
      }

      VSCSSFormat cssFormat = objFmt.getCSSFormat();
      parentParams.add(cssFormat.getCSSParam());
      parentParams.trimToSize();
      return parentParams;
   }

   public void setTitleLinkValue(Hyperlink titleLinkValue) {
      this.titleLinkValue = titleLinkValue;
   }

   public Hyperlink getTitleLinkValue() {
      return this.titleLinkValue;
   }

   public void setEmptyPlotLinkValue(Hyperlink emptyPlotLinkValue) {
      this.emptyPlotLinkValue = emptyPlotLinkValue;
   }

   public Hyperlink getEmptyPlotLinkValue() {
      return this.emptyPlotLinkValue;
   }

   private Dimension maxSize = null;
   private int maxModeLead = 0;
   private int maxModeZIndex = -1;
   private VSSelection bselection = null;
   private VSSelection zselection = null;
   private VSSelection xselection = null;
   private VSChartInfo cinfo;
   private XCube cube = null;
   private ChartDescriptor desc = new ChartDescriptor();
   private ChartDescriptor rdesc; // runtime chart descriptor
   private DynamicValue2 tipOptionValue;
   private DynamicValue flyClickValue;
   private DynamicValue tipClickValue;
   private DynamicValue tipViewValue = new DynamicValue();
   private DynamicValue alphaValue = new DynamicValue();
   private ClazzHolder<String[]> flyoverValue = new ClazzHolder<>();
   private Hyperlink titleLinkValue;
   private Hyperlink emptyPlotLinkValue;
   private String cubeType = null;
   private DimensionD scalingRatio = new DimensionD(1.0, 1.0);
   private TitleInfo titleInfo = new TitleInfo(DEFAULT_TITLE);
   private final ChartTree chartTree = new ChartTree();
   private DrillFilterInfo drillFilter = new DrillFilterInfo();
   private String comparisonShareFrom;
   private DateComparisonInfo dateComparison;
   private boolean noData = false;
   private DynamicValue2 summarySortCol;
   private DynamicValue2 summarySortVal;
   private boolean userBarCornerRadius = false;
   private boolean userSmoothLines = false;
   // not saved, not serialized; a clone carries it
   private transient ResolvedChartType seededType;
   private boolean legendCrowded = false;
   // not saved, not serialized; a clone carries it
   private transient boolean legendCountPending = false;
   private transient boolean drillCountGuard = false;
   private transient boolean drillCountPending = false;
   private transient boolean titleWritten = false;
   // fitted titles; a clone starts empty
   private transient ResolvedTitleCache richTitleCache;
   // the last plot's series colours; not saved, a clone carries it
   private transient volatile SeriesColors seriesColors;
   private transient volatile KeyEntries keyEntries;
   private transient List<String> seededLegendKey;
   // the viewer's Gantt collapse level; null is fully expanded. Not saved, a clone carries it
   private transient Integer ganttDeepestLevel;
   // the full names of the Y fields the level was set on; never mutated
   private transient String[] ganttLevelYFields;

   private static final Logger LOG = LoggerFactory.getLogger(ChartVSAssemblyInfo.class);
}
