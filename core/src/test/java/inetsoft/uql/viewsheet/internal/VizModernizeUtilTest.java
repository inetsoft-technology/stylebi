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

import inetsoft.graph.aesthetic.BluesColorFrame;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.TealColorFrame;
import inetsoft.uql.viewsheet.graph.aesthetic.SharedFrameParameters;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.PlotDescriptor;
import inetsoft.uql.viewsheet.graph.VSAestheticRef;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VizModernizeUtilTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   private void gateOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
   }

   private void gateOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
   }

   /** A sheet as a legacy asset would load: nothing marked anywhere. */
   private Viewsheet legacySheet() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TableVSAssembly(vs, "Table1"));
      return vs;
   }

   /**
    * A legacy Area chart as one actually exists: created unmarked, then switched to Area, which is
    * what turns smoothing on - the chart-type transition does it, and the wizard does it for a
    * recommended Area chart.
    */
   private Viewsheet legacyAreaChartSheet() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      chart.getVSChartInfo().setChartType(GraphTypes.CHART_AREA);
      chart.getChartDescriptor().getPlotDescriptor().setSmoothLines(true);
      vs.addAssembly(chart);
      return vs;
   }

   @Test
   void aLegacySheetHasUnmarkedContent() {
      assertTrue(VizModernizeUtil.hasUnmarked(legacySheet()));
   }

   @Test
   void aFullyModernSheetHasNone() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      assertFalse(VizModernizeUtil.hasUnmarked(vs));
   }

   @Test
   void modernizeStampsEveryUnmarkedAssemblyAndTheSheet() {
      Viewsheet vs = legacySheet();
      gateOn();

      assertEquals(3, VizModernizeUtil.modernize(vs), "two assemblies plus the sheet itself");

      assertEquals(VizMark.MODERN_LIGHT, vs.getVSAssemblyInfo().getVizMark());

      for(Assembly assembly : vs.getAssemblies(true)) {
         assertEquals(VizMark.MODERN_LIGHT,
                      ((VSAssembly) assembly).getVSAssemblyInfo().getVizMark());
      }

      assertFalse(VizModernizeUtil.hasUnmarked(vs), "and the sheet is no longer modernizable");
   }

   @Test
   void modernizeAlsoAppliesTheSeeds() {
      Viewsheet vs = legacySheet();
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly("Table1");
      assertEquals(0, table.getVSAssemblyInfo().getFormat().getDefaultFormat()
         .getRoundCornerValue(), "legacy: square");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VSObjectChromeDefaults.cardCornerRadius(),
                   table.getVSAssemblyInfo().getFormat().getDefaultFormat().getRoundCornerValue());
   }

   @Test
   void aLightDarkSwitchDoesNotRequestALegendCount() {
      Viewsheet vs = legacyAreaChartSheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      gateOn();
      VizModernizeUtil.modernize(vs);
      assertTrue(info.isLegendCountPending(), "Modernize takes a count");
      info.clearLegendCountPending();

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);

      assertEquals(VizMark.MODERN_DARK, info.getVizMark());
      assertFalse(info.isLegendCountPending(), "the saved verdict is reused");
   }

   @Test
   void modernizeIsANoOpWhenTheGateIsOff() {
      Viewsheet vs = legacySheet();
      gateOff();

      assertEquals(0, VizModernizeUtil.modernize(vs));
      assertNull(vs.getVSAssemblyInfo().getVizMark());
   }

   @Test
   void modernizeStampsAndSeedsTheGivenMarkOverTheGates() {
      Viewsheet vs = legacySheet();
      gateOn();
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(VizMark.MODERN_DARK, VizMark.fromGate(), "premise: the gate gives dark");

      assertEquals(3, VizModernizeUtil.modernize(vs, VizMark.MODERN_LIGHT));

      assertEquals(VizMark.MODERN_LIGHT, vs.getVSAssemblyInfo().getVizMark());

      for(Assembly assembly : vs.getAssemblies(true)) {
         assertEquals(VizMark.MODERN_LIGHT,
                      ((VSAssembly) assembly).getVSAssemblyInfo().getVizMark());
      }

      assertEquals(VSObjectChromeDefaults.pageBackgroundCss(VizContext.of(VizMark.MODERN_LIGHT)),
                   vs.getVSAssemblyInfo().getFormat().getDefaultFormat().getBackgroundValue(),
                   "the page is seeded for the given mark");
   }

   @Test
   void modernizeWithoutAMarkChangesNothing() {
      Viewsheet vs = legacySheet();
      gateOn();

      assertEquals(0, VizModernizeUtil.modernize(vs, null));
      assertNull(vs.getVSAssemblyInfo().getVizMark());
      assertNull(vs.getAssembly("Text1").getVSAssemblyInfo().getVizMark());
   }

   @Test
   void theChosenMarkFollowsTheChoiceElseTheGate() {
      gateOff();
      assertNull(VizModernizeUtil.chosenMark(false), "no mark while the gate is off");
      assertNull(VizModernizeUtil.chosenMark(null));

      gateOn();
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(VizMark.MODERN_DARK, VizModernizeUtil.chosenMark(null));
      assertEquals(VizMark.MODERN_LIGHT, VizModernizeUtil.chosenMark(false));

      SreeEnv.setProperty("viewsheet.darkMode", "false");
      assertEquals(VizMark.MODERN_LIGHT, VizModernizeUtil.chosenMark(null));
      assertEquals(VizMark.MODERN_DARK, VizModernizeUtil.chosenMark(true));
   }

   @Test
   void modernizeIsIdempotent() {
      Viewsheet vs = legacySheet();
      gateOn();

      assertEquals(3, VizModernizeUtil.modernize(vs));
      assertEquals(0, VizModernizeUtil.modernize(vs), "a second run touches nothing");
   }

   @Test
   void modernizeLeavesMarkedSiblingsAlone() {
      // the mixed dashboard: an already-modern assembly keeps the mark it has. A brand
      // new assembly inherits its host's mark (absence included - see AbstractVSAssembly), so a
      // sibling already carrying a mark is simulated directly, standing in for one modernized (or
      // created) in an earlier dark-mode pass.
      Viewsheet vs = legacySheet();
      TextVSAssembly dark = new TextVSAssembly(vs, "Text2");
      vs.addAssembly(dark);
      dark.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_DARK, dark.getVSAssemblyInfo().getVizMark(),
                   "an already-marked assembly is not re-stamped");
      assertEquals(VizMark.MODERN_LIGHT,
                   vs.getAssembly("Text1").getVSAssemblyInfo().getVizMark());
   }

   @Test
   void modernizeNeverTouchesAuthorProvenanceFlags() {
      Viewsheet vs = legacySheet();
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly("Table1");
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) table.getVSAssemblyInfo();
      info.setTitleHeightValue(44);
      info.setUserTitleHeight(true);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(info.isUserTitleHeight(), "userTitleHeight records an author's choice, not a mark");
      assertEquals(44, info.getTitleHeightValue(), "and the height they chose survives");
   }

   @Test
   void modernizeTakesTextsOwnEmphasis() {
      // Text builds its own object format, so it never took the base chrome at creation; it now
      // carries its own seeded value emphasis instead (TextVSAssemblyInfo.seedChromeDefaults), the
      // same way a selection list carries its own seeded title rule
      // (modernizeTakesTheSelectionListTitleRuleColour below) - the public entry point reaches a
      // type's own seed, just never the base's.
      //
      // Unlike the selection-list case, nothing observable here can prove the base body was
      // actually skipped (bypassesBaseChrome), rather than run and happening to agree:
      //  - isCornerSeedTarget() (VSAssemblyInfo:1299) already excludes TextVSAssemblyInfo, so the
      //    base would compute round corner 0 for it whether or not the bypass guard fired: the
      //    guard has no radius to clobber, unlike Tab, whose own non-zero radius (4) is what makes
      //    theHookDoesNothingForATabEvenUnderTheGate (SeedChromeDefaultsTest) able to tell.
      //  - VSObjectChromeDefaults.objectBorderColor (the base's border) and
      //    VSOutputChromeDefaults.valueBorderColor (this override's border) resolve to the same
      //    0xD9D5CC neutral in light mode and the same 0x49454F in dark, so the base writing its
      //    border would be indistinguishable from this override writing its own.
      // So this test only pins the real, meaningful behaviour change - modernize seeds Text's own
      // emphasis - and does not claim to guard the bypass; that is covered observably by
      // theHookDoesNothingForATabEvenUnderTheGate instead.
      Viewsheet vs = legacySheet();
      TextVSAssembly text = new TextVSAssembly(vs, "TextA");
      vs.addAssembly(text);
      // a real creation flow calls initDefaultFormat() after adding the assembly; without it
      // Text's own object format never installs a border to begin with
      text.getVSAssemblyInfo().initDefaultFormat();
      text.getVSAssemblyInfo().setVizMark(null);

      gateOn();
      VizContext ctx = VizContext.ofGate();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_LIGHT, text.getVSAssemblyInfo().getVizMark(),
                   "it is still stamped - the mark records provenance for every assembly");
      assertEquals(VSOutputChromeDefaults.valueBorderColor(ctx),
                   text.getVSAssemblyInfo().getFormat().getDefaultFormat()
                      .getBorderColorsValue().topColor,
                   "its own value emphasis is seeded by modernize");
      assertEquals(0, text.getVSAssemblyInfo().getFormat().getDefaultFormat().getRoundCornerValue(),
                   "documents that a modernized text assembly has no card radius - true, but not a "
                   + "guard: isCornerSeedTarget() already excludes Text, so this holds whether or "
                   + "not the bypass fired");
   }

   @Test
   void modernizeTakesTheSelectionListTitleRuleColour() {
      Viewsheet vs = legacySheet();
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "SelA");
      vs.addAssembly(list);
      // a real creation flow calls initDefaultFormat() after adding the assembly; without it the
      // list never installs its own TITLEPATH composite to begin with
      list.getVSAssemblyInfo().initDefaultFormat();
      list.getVSAssemblyInfo().setVizMark(null);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VSTitleChromeDefaults.titleBorderColor(VizContext.ofGate()),
                   list.getVSAssemblyInfo().getFormatInfo()
                      .getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat()
                      .getBorderColorsValue().bottomColor,
                   "a selection list installs its own title composite, but the hook re-runs " +
                   "against it, so modernize reaches it through the public entry point too");
   }

   @Test
   void modernizeGivesATableTheModernObjectChrome() {
      Viewsheet vs = legacySheet();
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly("Table1");

      gateOn();
      VizModernizeUtil.modernize(vs);

      VizContext ctx = VizContext.ofGate();
      assertEquals(VSObjectChromeDefaults.objectBorderColor(ctx),
                   table.getVSAssemblyInfo().getFormat().getDefaultFormat()
                      .getBorderColorsValue().topColor);
      assertEquals(VSObjectChromeDefaults.cardCornerRadius(),
                   table.getVSAssemblyInfo().getFormat().getDefaultFormat().getRoundCornerValue());
   }

   @Test
   void modernizeReachesAnEmbeddedViewsheetContainerButNotItsChildren() {
      Viewsheet vs = legacySheet();
      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setVizMark(null);
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      TextVSAssembly inner = new TextVSAssembly(embedded, "InnerText");
      embedded.addAssembly(inner);
      inner.getVSAssemblyInfo().setVizMark(null);
      vs.addAssembly(embedded);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_LIGHT, embedded.getVSAssemblyInfo().getVizMark(),
                   "the container is this sheet's content");
      assertNull(inner.getVSAssemblyInfo().getVizMark(),
                 "its children are the embedded asset's content and stay untouched");
   }

   @Test
   void aSheetWhoseOnlyUnmarkedItemIsAnEmbeddedContainerHasUnmarkedContent() {
      // this is the case getAssemblies(true) drops entirely - it flattens the container away and
      // yields only its (already-marked, out-of-scope) children - so hasUnmarked() must reach the
      // container through the direct-children pass, or the composer would never offer the action
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));

      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      vs.addAssembly(embedded);
      embedded.getVSAssemblyInfo().setVizMark(null);

      assertTrue(VizModernizeUtil.hasUnmarked(vs),
                 "the container is the sheet's only unmarked item");
   }

   @Test
   void aLegacySheetHasNothingToRevert() {
      assertFalse(VizModernizeUtil.hasMarked(legacySheet()));
   }

   @Test
   void aModernSheetHasSomethingToRevert() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      assertTrue(VizModernizeUtil.hasMarked(vs));
   }

   @Test
   void revertClearsEveryMarkIncludingTheSheetsOwn() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TableVSAssembly(vs, "Table1"));

      assertEquals(3, VizModernizeUtil.revert(vs), "two assemblies plus the sheet itself");

      assertNull(vs.getVSAssemblyInfo().getVizMark());

      for(Assembly assembly : vs.getAssemblies(true)) {
         assertNull(((VSAssembly) assembly).getVSAssemblyInfo().getVizMark());
      }

      assertFalse(VizModernizeUtil.hasMarked(vs), "and there is nothing left to revert");
   }

   @Test
   void revertAlsoUnSeedsTheChrome() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      vs.addAssembly(table);
      table.getVSAssemblyInfo().initDefaultFormat();
      assertEquals(VSObjectChromeDefaults.cardCornerRadius(),
                   table.getVSAssemblyInfo().getFormat().getDefaultFormat().getRoundCornerValue(),
                   "modern: rounded");

      VizModernizeUtil.revert(vs);

      assertEquals(0, table.getVSAssemblyInfo().getFormat().getDefaultFormat()
         .getRoundCornerValue(), "legacy: square");
   }

   @Test
   void revertIsOfferedAndWorksWithTheGateOff() {
      // no gate floor, unlike modernize(): reverting is offered under both gate states on purpose
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));

      gateOff();

      assertTrue(VizModernizeUtil.hasMarked(vs));
      assertEquals(2, VizModernizeUtil.revert(vs));
      assertNull(vs.getVSAssemblyInfo().getVizMark());
   }

   @Test
   void revertIsIdempotent() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));

      assertEquals(2, VizModernizeUtil.revert(vs));
      assertEquals(0, VizModernizeUtil.revert(vs), "a second run touches nothing");
   }

   @Test
   void revertLeavesUnmarkedSiblingsAlone() {
      // the mixed dashboard, backwards: reverting touches only what carries a mark
      Viewsheet vs = legacySheet();
      gateOn();
      TextVSAssembly modern = new TextVSAssembly(vs, "Text2");
      vs.addAssembly(modern);
      modern.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);

      assertEquals(1, VizModernizeUtil.revert(vs), "only the marked sibling");
      assertNull(modern.getVSAssemblyInfo().getVizMark());
   }

   @Test
   void revertReachesAnEmbeddedViewsheetContainerButNotItsChildren() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      embedded.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      TextVSAssembly inner = new TextVSAssembly(embedded, "InnerText");
      embedded.addAssembly(inner);
      inner.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      vs.addAssembly(embedded);

      VizModernizeUtil.revert(vs);

      assertNull(embedded.getVSAssemblyInfo().getVizMark(),
                 "the container is this sheet's content");
      assertEquals(VizMark.MODERN_LIGHT, inner.getVSAssemblyInfo().getVizMark(),
                   "its children are the embedded asset's content and stay untouched");
   }

   @Test
   void revertNeverTouchesAuthorProvenanceFlags() {
      gateOn();
      Viewsheet vs = new Viewsheet();
      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      vs.addAssembly(table);
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) table.getVSAssemblyInfo();
      info.setTitleHeightValue(44);
      info.setUserTitleHeight(true);

      VizModernizeUtil.revert(vs);

      assertTrue(info.isUserTitleHeight(), "userTitleHeight records an author's choice, not a mark");
      assertEquals(44, info.getTitleHeightValue(), "and the height they chose survives");
   }

   @Test
   void aModernizedThenRevertedSheetMatchesOneNeverModernized() {
      // the phase's headline property, and the reason reversal is routed through the
      // creation path: there is no separate reverser whose behaviour could drift
      Viewsheet reverted = legacySheet();
      TableVSAssembly a = (TableVSAssembly) reverted.getAssembly("Table1");
      a.getVSAssemblyInfo().initDefaultFormat();
      gateOn();
      VizModernizeUtil.modernize(reverted);
      VizModernizeUtil.revert(reverted);

      Viewsheet untouched = legacySheet();
      TableVSAssembly b = (TableVSAssembly) untouched.getAssembly("Table1");
      b.getVSAssemblyInfo().initDefaultFormat();

      VSFormat af = a.getVSAssemblyInfo().getFormat().getDefaultFormat();
      VSFormat bf = b.getVSAssemblyInfo().getFormat().getDefaultFormat();
      assertEquals(bf.getRoundCornerValue(), af.getRoundCornerValue());
      assertEquals(bf.getBorderColorsValue().topColor, af.getBorderColorsValue().topColor);
      assertEquals(bf.getBackgroundValue(), af.getBackgroundValue());
      assertNotNull(bf.getBordersValue(), "a legacy table has the 1px frame; guards a null pass");
      assertEquals(bf.getBordersValue(), af.getBordersValue());
      assertEquals(bf.getAlphaValue(), af.getAlphaValue());
      assertEquals(b.getPixelSize(), a.getPixelSize());
   }

   @Test
   void aModernizedThenRevertedAreaChartMatchesOneNeverModernized() {
      // the table case above cannot see a seed whose legacy value depends on the chart type.
      // smoothLines is on for every legacy Area chart, so writing a constant false on the legacy
      // branch would leave the reverted chart straight-lined and the untouched one smooth.
      Viewsheet reverted = legacyAreaChartSheet();
      ChartVSAssembly a = (ChartVSAssembly) reverted.getAssembly("Chart1");
      gateOn();
      VizModernizeUtil.modernize(reverted);
      VizModernizeUtil.revert(reverted);

      Viewsheet untouched = legacyAreaChartSheet();
      ChartVSAssembly b = (ChartVSAssembly) untouched.getAssembly("Chart1");

      PlotDescriptor ap = a.getChartDescriptor().getPlotDescriptor();
      PlotDescriptor bp = b.getChartDescriptor().getPlotDescriptor();
      assertTrue(bp.isSmoothLines(), "a legacy Area chart is smooth; guards a false pass on false");
      assertEquals(bp.isSmoothLines(), ap.isSmoothLines());
      assertEquals(bp.getBarCornerRadius(), ap.getBarCornerRadius(), 0.0001);
   }

   @Test
   void modernizeAndRevertMoveTheMeasureToColourRampBothWays() {
      // the linear re-seed runs only under a transition context, and nothing but these two build
      // one - so this is what proves the flag is actually threaded rather than merely readable
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      VSAestheticRef colorRef = new VSAestheticRef();
      colorRef.setVisualFrame(new BluesColorFrame());
      chart.getVSChartInfo().setColorField(colorRef);
      vs.addAssembly(chart);

      gateOn();
      VizModernizeUtil.modernize(vs);
      assertInstanceOf(TealColorFrame.class,
                       chart.getVSChartInfo().getColorField().getVisualFrame(),
                       "Modernize must advance the legacy default ramp to the house one");

      VizModernizeUtil.revert(vs);
      assertInstanceOf(BluesColorFrame.class,
                       chart.getVSChartInfo().getColorField().getVisualFrame(),
                       "and Revert must put it back");
   }

   /**
    * A design multi-styles chart whose overall type is not a smooth-lines default, but one of its
    * per-measure aggregates is. Multi-styles here is a design choice, not one forced by date
    * comparison.
    */
   private ChartVSAssembly multiStyleChartWithAggregate(Viewsheet vs, int aggregateChartType) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      VSChartInfo info = chart.getVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setMultiStyles(true);
      VSChartAggregateRef yRef = new VSChartAggregateRef();
      yRef.setChartType(aggregateChartType);
      info.addYField(yRef);
      vs.addAssembly(chart);
      return chart;
   }

   @Test
   void revertOnDesignMultiStylesChartWithSmoothAggregateLeavesSmoothLinesOn() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = multiStyleChartWithAggregate(vs, GraphTypes.CHART_AREA);

      gateOn();
      VizModernizeUtil.modernize(vs);
      VizModernizeUtil.revert(vs);

      assertTrue(chart.getChartDescriptor().getPlotDescriptor().isSmoothLines(),
                 "the overall type is Bar, but a design multi-styles Area aggregate still " +
                 "carries the smooth-lines default");
   }

   @Test
   void revertOnDesignMultiStylesChartWithNoSmoothAggregateTurnsSmoothLinesOff() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = multiStyleChartWithAggregate(vs, GraphTypes.CHART_BAR);

      gateOn();
      VizModernizeUtil.modernize(vs);
      VizModernizeUtil.revert(vs);

      assertFalse(chart.getChartDescriptor().getPlotDescriptor().isSmoothLines(),
                  "no aggregate carries a smooth-lines default, so the legacy value is off");
   }

   @Test
   void revertIgnoresDcRuntimeMultiStylesWhenDesignIsSingleStyle() {
      // date comparison can force a design single-style chart into runtime multi-styles.
      // legacySmoothLines must read the design answer, not the DC runtime one, or a chart
      // nobody made multi-styles would have its aggregates scanned anyway.
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      VSChartInfo info = chart.getVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setMultiStyles(false);

      // an Area aggregate that would flip smoothLines on if the aggregate scan ran
      VSChartAggregateRef yRef = new VSChartAggregateRef();
      yRef.setChartType(GraphTypes.CHART_AREA);
      info.addYField(yRef);

      // date comparison forces runtime multi-styles on a chart that is single-style by design
      info.setRuntimeDateComparisonRefs(new ChartRef[]{ new VSChartDimensionRef() });
      info.setRuntimeMulti(true);
      vs.addAssembly(chart);

      gateOn();
      VizModernizeUtil.modernize(vs);
      VizModernizeUtil.revert(vs);

      assertFalse(chart.getChartDescriptor().getPlotDescriptor().isSmoothLines(),
                  "design is single-style Bar; the DC-forced runtime multi-styles must not " +
                  "trigger the aggregate scan");
   }

   // ---- the sheet's shared colour frames outrank an assembly's own ---------------------------

   /**
    * A render clones the sheet's shared frame in preference to the assembly's own, and the cache
    * is not rebuilt just because a palette changed - so seeding a new palette without dropping the
    * cache leaves the old colours rendering. Every other path that mutates colour state clears it.
    */
   @Test
   void revertDropsTheSheetsSharedColorFrames() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);

      gateOn();
      VizModernizeUtil.modernize(vs);
      seedSharedFrame(vs);

      VizModernizeUtil.revert(vs);

      assertTrue(vs.getSharedFrames().isEmpty(),
                 "revert must drop the shared frames, or the modern palette keeps rendering");
   }

   @Test
   void modernizeDropsTheSheetsSharedColorFrames() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      seedSharedFrame(vs);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(vs.getSharedFrames().isEmpty(),
                 "modernize must drop them too, or the legacy palette keeps rendering");
   }

   @Test
   void aNoOpLeavesTheSharedFramesAlone() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      seedSharedFrame(vs);

      assertEquals(0, VizModernizeUtil.revert(vs), "precondition: nothing is marked");
      assertFalse(vs.getSharedFrames().isEmpty(),
                  "a revert that touched nothing must not invalidate another render's cache");
   }

   /**
    * The per-value colors are a second, separate runtime store: a render reloads them into the
    * color frame context and writes each back onto the frame, so a stale entry outranks the newly
    * seeded palette for the rest of the session even though nothing is persisted.
    */
   @Test
   void revertDropsTheSheetsPerValueDimensionColors() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);

      gateOn();
      VizModernizeUtil.modernize(vs);
      seedDimensionColors(vs);

      VizModernizeUtil.revert(vs);

      assertTrue(vs.getDimensionColors("Category").isEmpty(),
                 "revert must drop the per-value colors, or the modern ones keep being re-applied");
   }

   @Test
   void modernizeDropsTheSheetsPerValueDimensionColors() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      seedDimensionColors(vs);

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertTrue(vs.getDimensionColors("Category").isEmpty(), "modernize must drop them too");
   }

   @Test
   void aNoOpLeavesThePerValueDimensionColorsAlone() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      seedDimensionColors(vs);

      assertEquals(0, VizModernizeUtil.revert(vs), "precondition: nothing is marked");
      assertFalse(vs.getDimensionColors("Category").isEmpty(),
                  "a revert that touched nothing must not discard another chart's colors");
   }

   /** Per-value colors as a modern render leaves behind on the sheet. */
   private void seedDimensionColors(Viewsheet vs) {
      Map<String, Color> colors = new HashMap<>();
      colors.put("Business", new Color(0x00D4E8));
      vs.setDimensionColors("Category", colors);
   }

   /** A shared frame as a render leaves behind, keyed the way CategoricalColorFrameContext keys it. */
   private void seedSharedFrame(Viewsheet vs) {
      SharedFrameParameters params = new SharedFrameParameters();
      params.addParameter("Category");
      vs.getSharedFrames().put(params, new CategoricalColorFrame());
   }

   // ---- applyMark: the shared traversal behind modernize, revert and the Dark switch ----------

   @Test
   void applyMarkMovesALightSheetToDark() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(3, VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK),
                   "two assemblies plus the sheet itself");

      assertEquals(VizMark.MODERN_DARK, vs.getVSAssemblyInfo().getVizMark());

      for(Assembly assembly : vs.getAssemblies(true)) {
         assertEquals(VizMark.MODERN_DARK,
                      ((VSAssembly) assembly).getVSAssemblyInfo().getVizMark());
      }
   }

   @Test
   void applyMarkIsANoOpWhenNothingDiffers() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(0, VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT));
   }

   @Test
   void aLightToDarkFlipSwapsTheWhiteCardForTheTint() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly("Table1");
      VSFormat def = table.getVSAssemblyInfo().getFormat().getDefaultFormat();
      assertEquals(VSObjectChromeDefaults.cardBackgroundCss(VizContext.of(VizMark.MODERN_LIGHT)),
                   def.getBackgroundValue(), "light is the white card");
      assertEquals(100, def.getAlphaValue());
      Color light = VSObjectChromeDefaults.objectBorderColor(VizContext.of(VizMark.MODERN_LIGHT));
      Color dark = VSObjectChromeDefaults.objectBorderColor(VizContext.of(VizMark.MODERN_DARK));
      assertNotEquals(light, dark, "precondition: the border colour differs by mode");
      assertEquals(light, def.getBorderColorsValue().topColor);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);

      def = table.getVSAssemblyInfo().getFormat().getDefaultFormat();
      assertEquals(dark, def.getBorderColorsValue().topColor, "the flip re-seeded the table");
      assertEquals(VSObjectChromeDefaults.cardTintValue(), def.getBackgroundValue(),
                   "dark takes the tint");
      assertEquals(VSObjectChromeDefaults.CARD_TINT_ALPHA, def.getAlphaValue());
   }

   @Test
   void applyMarkClearsEveryMarkWhenGivenNull() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(3, VizModernizeUtil.applyMark(vs, null));
      assertFalse(VizModernizeUtil.hasMarked(vs));
   }

   @Test
   void applyMarkTouchesOnlyWhatDiffers() {
      Viewsheet vs = legacySheet();
      gateOn();
      TextVSAssembly text = (TextVSAssembly) vs.getAssembly("Text1");
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      assertEquals(2, VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK),
                   "the table and the sheet; the text already matches");
   }

   @Test
   void applyMarkSkipsATargetAlreadyOnTheTargetMark() {
      // why the dialog runs reseed as well as applyMark rather than as its else: an assembly that
      // already carries the target mark is collected by neither, and keeps the old density tier
      Viewsheet vs = legacySheet();
      TextVSAssembly pasted = (TextVSAssembly) vs.getAssembly("Text1");
      pasted.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      assertEquals(2, VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK),
                   "the table and the sheet move; the pasted assembly is skipped");
      assertEquals(3, VizModernizeUtil.reseed(vs),
                   "reseed is the traversal that still reaches the skipped one");
   }

   @Test
   void reseedLeavesADeliberateRampAlone() {
      // reseed is the density path and moves no mark, so it must not build a transition context -
      // that flag is what lets a seed replace the measure-to-colour ramp, a value an author chose
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      chart.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      VSAestheticRef colorRef = new VSAestheticRef();
      colorRef.setVisualFrame(new BluesColorFrame());
      chart.getVSChartInfo().setColorField(colorRef);
      vs.addAssembly(chart);

      VizModernizeUtil.reseed(vs);

      assertInstanceOf(BluesColorFrame.class,
                       chart.getVSChartInfo().getColorField().getVisualFrame(),
                       "a density change must not repaint a modern chart's chosen ramp");
   }

   @Test
   void reseedLeavesAnUnmarkedSiblingsRampAlone() {
      // the mixed dashboard, the other direction: reseed collects unmarked content too, so a
      // transition context would repaint a legacy chart's deliberate ramp as well
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      VSAestheticRef colorRef = new VSAestheticRef();
      colorRef.setVisualFrame(new TealColorFrame());
      chart.getVSChartInfo().setColorField(colorRef);
      vs.addAssembly(chart);

      VizModernizeUtil.reseed(vs);

      assertInstanceOf(TealColorFrame.class,
                       chart.getVSChartInfo().getColorField().getVisualFrame(),
                       "a density change must not repaint an unmarked chart's chosen ramp");
   }

   @Test
   void reseedTouchesEveryTargetWithoutMovingAnyMark() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(3, VizModernizeUtil.reseed(vs), "two assemblies plus the sheet itself");
      assertEquals(VizMark.MODERN_LIGHT, vs.getVSAssemblyInfo().getVizMark(), "marks unchanged");
   }

   @Test
   void reseedIsWhatADensityOnlyChangeNeeds() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(0, VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT),
                   "applyMark collects nothing when no mark moves, which is why reseed exists");
      assertEquals(3, VizModernizeUtil.reseed(vs));
   }

   @Test
   void reseedLeavesAMixedSheetMixed() {
      Viewsheet vs = legacySheet();
      TextVSAssembly text = (TextVSAssembly) vs.getAssembly("Text1");
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      VizModernizeUtil.reseed(vs);

      assertEquals(VizMark.MODERN_DARK, text.getVSAssemblyInfo().getVizMark());
      assertNull(((TableVSAssembly) vs.getAssembly("Table1")).getVSAssemblyInfo().getVizMark());
   }

   @Test
   void applyMarkClearsTheSharedFramesWhenItTouchesAnything() {
      Viewsheet vs = legacySheet();
      gateOn();
      VizModernizeUtil.modernize(vs);
      seedSharedFrame(vs);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);

      assertTrue(vs.getSharedFrames().isEmpty(),
                 "a render prefers the sheet's shared frame over an assembly's own");
   }

   // ---- the chart title lane over the card ----------------------------------------------------
   // a read of the title path copies the object fill into the stored title composite's default
   // tier, and that copy is saved with the asset, so every legacy chart carries a white band

   /** A legacy chart whose title composite already holds the copied white card. */
   private Viewsheet legacyChartWithCopiedTitleFill() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      assertNotNull(chartTitle(vs).getBackground(), "precondition: the read stored the white card");
      return vs;
   }

   private static VSCompositeFormat chartTitle(Viewsheet vs) {
      return vs.getAssembly("Chart1").getVSAssemblyInfo().getFormatInfo()
         .getFormat(VSAssemblyInfo.TITLEPATH, false);
   }

   @Test
   void modernizeClearsTheTitleFillALegacyChartCopied() {
      Viewsheet vs = legacyChartWithCopiedTitleFill();
      gateOn();
      VizModernizeUtil.modernize(vs);

      VSCompositeFormat title = chartTitle(vs);
      assertEquals(Color.WHITE, title.getBackground(), "the title lane takes the white card");
      assertEquals(100, title.getAlpha());
   }

   @Test
   void modernizeToDarkClearsTheTitleFillALegacyChartCopied() {
      Viewsheet vs = legacyChartWithCopiedTitleFill();
      gateOn();
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      VizModernizeUtil.modernize(vs);

      assertEquals(VizMark.MODERN_DARK, vs.getAssembly("Chart1").getVSAssemblyInfo().getVizMark());
      assertNull(chartTitle(vs).getBackground(), "no light band under the dark title ink");
   }

   @Test
   void aSavedLegacyChartClearsItsTitleFillOnModernize() throws Exception {
      Viewsheet saved = legacyChartWithCopiedTitleFill();
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      saved.getAssembly("Chart1").getVSAssemblyInfo().writeXML(writer);
      writer.flush();

      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().parseXML(
         Tool.parseXML(new StringReader(buf.toString())).getDocumentElement());
      vs.addAssembly(chart);
      assertNotNull(chartTitle(vs).getBackground(), "precondition: the copy was saved");

      gateOn();
      VizModernizeUtil.modernize(vs);

      assertEquals(Color.WHITE, chartTitle(vs).getBackground(),
                   "the title lane takes the white card, as the copied fill was");
   }

   @Test
   void anUpgradedDarkChartClearsItsCopiedCardFill() {
      // a dark chart saved before the tint: an opaque dark card, copied onto its title
      gateOff();
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      VSAssemblyInfo info = chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_DARK);
      info.getFormat().getDefaultFormat().setBackgroundValue("#252428");
      info.getFormat().getDefaultFormat().setAlphaValue(100);
      assertEquals(0x252428, chartTitle(vs).getBackground().getRGB() & 0xFFFFFF,
                   "precondition: the read stored the dark card");

      VizModernizeUtil.reseedRestored(chart);

      assertTrue(info.getFormat().isDefaultCardTint(), "precondition: the restore seeded the tint");
      assertNull(chartTitle(vs).getBackground());
   }

   @Test
   void aTitleThatDefinesItsOwnFillKeepsIt() {
      Viewsheet vs = legacyChartWithCopiedTitleFill();
      VSFormat titleDefault = vs.getAssembly("Chart1").getVSAssemblyInfo().getFormatInfo()
         .getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat();
      titleDefault.setBackgroundValue("#123456");
      titleDefault.setAlphaValue(60);
      gateOn();
      VizModernizeUtil.modernize(vs);

      VSCompositeFormat title = chartTitle(vs);
      assertEquals(0x123456, title.getBackground().getRGB() & 0xFFFFFF);
      assertEquals(60, title.getAlpha());
   }
}
