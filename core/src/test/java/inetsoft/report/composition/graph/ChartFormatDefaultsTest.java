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
package inetsoft.report.composition.graph;

import inetsoft.graph.internal.GDefaults;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFormatDefaultsTest {
   // literal tokens, never read from the code under test
   private static final Color WHITE = new Color(0xFFFFFF);
   private static final Color PANEL_DARK = new Color(0x3E3C43);
   private static final Color LABEL_DARK = new Color(0xCAC4D0);
   private static final Color LABEL_LIGHT = new Color(0x6A685F);
   private static final Color CLASSIC_TEXT = new Color(0x4B4B4B);
   private static final int[] RELATION_TYPES = {
      GraphTypes.CHART_NETWORK, GraphTypes.CHART_CIRCULAR, GraphTypes.CHART_TREE
   };
   private static final int[] LAYOUTS = {
      LegendsDescriptor.TOP, LegendsDescriptor.BOTTOM, LegendsDescriptor.LEFT,
      LegendsDescriptor.RIGHT, LegendsDescriptor.IN_PLACE
   };

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.font.size", null);
      CSSDictionary.resetDictionaryCache();
   }

   private ChartVSAssemblyInfo chartInfo() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.initDefaultFormat();
      info.setVizMark(null);
      vs.addAssembly(chart);
      return info;
   }

   private CompositeTextFormat addColumnFormat(ChartVSAssemblyInfo info) {
      CompositeTextFormat fmt = new CompositeTextFormat();
      info.getVSChartInfo().getAxisDescriptor().setColumnLabelTextFormat("col", fmt);
      return fmt;
   }

   @Test
   void anAuthorObjectFontBecomesTheAxisLabelDefault() {
      ChartVSAssemblyInfo info = chartInfo();
      Font font = new Font("Arial", Font.BOLD, 14);
      info.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
         .setFontValue(font, true);

      ChartFormatDefaults.fix(info);

      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      assertEquals(font, axis.getAxisLabelTextFormat().getDefaultFormat().getFont());
   }

   @Test
   void anUnmarkedChartGetsTheLegacyPerColumnLabelColor() {
      ChartVSAssemblyInfo info = chartInfo();
      CompositeTextFormat fmt = addColumnFormat(info);
      fmt.getDefaultFormat().setColor(
         VSChartChromeDefaults.labelColor(VizContext.of(VizMark.MODERN_LIGHT)));

      ChartFormatDefaults.fix(info);

      assertEquals(GDefaults.DEFAULT_TEXT_COLOR, fmt.getDefaultFormat().getColor());
   }

   @Test
   void revertRestoresTheLegacyPerColumnLabelColor() {
      ChartVSAssemblyInfo info = chartInfo();
      CompositeTextFormat fmt = addColumnFormat(info);
      info.setVizMark(VizMark.MODERN_LIGHT);
      ChartFormatDefaults.fix(info);
      assertEquals(VSChartChromeDefaults.labelColor(VizContext.of(info)),
                   fmt.getDefaultFormat().getColor());

      info.setVizMark(null);
      ChartFormatDefaults.fix(info);

      assertEquals(GDefaults.DEFAULT_TEXT_COLOR, fmt.getDefaultFormat().getColor());
   }

   @Test
   void anUnmarkedChartOverwritesAnyPresetPerColumnLabelColor() {
      ChartVSAssemblyInfo info = chartInfo();
      CompositeTextFormat fmt = addColumnFormat(info);
      Color preset = new Color(0x123456);
      fmt.getDefaultFormat().setColor(preset);
      assertEquals(preset, fmt.getDefaultFormat().getColor());

      ChartFormatDefaults.fix(info);

      assertEquals(GDefaults.DEFAULT_TEXT_COLOR, fmt.getDefaultFormat().getColor());
   }

   @Test
   void aMarkedChartGetsTheModernPerColumnLabelColor() {
      ChartVSAssemblyInfo info = chartInfo();
      CompositeTextFormat fmt = addColumnFormat(info);
      info.setVizMark(VizMark.MODERN_LIGHT);

      ChartFormatDefaults.fix(info);

      assertEquals(VSChartChromeDefaults.labelColor(VizContext.of(info)),
                   fmt.getDefaultFormat().getColor());
   }

   @Test
   void legendTitleDefaultsMatchTheDescriptorsOwnInit() {
      ChartVSAssemblyInfo info = chartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);

      ChartFormatDefaults.fix(info);

      LegendsDescriptor expected = new LegendsDescriptor();
      expected.initDefaultFormat(VizContext.of(info));
      TextFormat actual = info.getChartDescriptor().getLegendsDescriptor()
         .getTitleTextFormat().getDefaultFormat();
      TextFormat want = expected.getTitleTextFormat().getDefaultFormat();
      assertEquals(want.getColor(), actual.getColor());
      assertEquals(want.getFont(), actual.getFont());
   }

   // a new chart is flagged, so a dimension on either node slot takes the modern legend
   @Test
   void aNewModernRelationChartTakesTheModernNodeLegend() {
      gateOn();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         for(int type : RELATION_TYPES) {
            for(boolean size : new boolean[] { false, true }) {
               String at = mark + " type " + type + (size ? " node size" : " node color");
               ChartVSAssemblyInfo info = relationChart(type, size, dim("Cluster"));
               info.setVizMark(mark);
               assertTrue(legends(info).isSeededNodeLegend(), "premise: a new chart " + at);

               ChartFormatDefaults.fix(info);

               TextFormat def = nodeDefault(info);
               assertEquals(mark == VizMark.MODERN_DARK ? LABEL_DARK : LABEL_LIGHT,
                            def.getColor(), at);
               assertNull(def.getBackground(), at);
               assertEquals(def.getColor(), nodeLegend(info).getContentTextFormat().getColor(),
                            at);
            }
         }
      }
   }

   // a legend over the plot keeps its fill, as every modern in-place legend does
   @Test
   void aModernNodeLegendInPlaceKeepsAFill() {
      gateOn();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         boolean dark = mark == VizMark.MODERN_DARK;
         ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_NETWORK, false, dim("Cluster"));
         info.setVizMark(mark);
         legends(info).setLayout(LegendsDescriptor.IN_PLACE);

         ChartFormatDefaults.fix(info);

         assertEquals(dark ? PANEL_DARK : WHITE, nodeDefault(info).getBackground(), "" + mark);
         assertEquals(dark ? LABEL_DARK : LABEL_LIGHT, nodeDefault(info).getColor(), "" + mark);
      }
   }

   // a marked chart loaded without the flag keeps the classic panel, comparison flag or not
   @Test
   void aMarkedChartWithoutTheFlagKeepsTheClassicPanel() {
      gateOn();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         for(boolean size : new boolean[] { false, true }) {
            String at = mark + (size ? " node size" : " node color");
            ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_NETWORK, size, dim("Cluster"));
            info.setVizMark(mark);
            legends(info).setSeededNodeLegend(false);
            legends(info).setSeededComparisonLegend(true);
            TextFormat before = (TextFormat) nodeDefault(info).clone();

            ChartFormatDefaults.fix(info);

            assertEquals(before, nodeDefault(info), at);
            assertEquals(CLASSIC_TEXT, nodeDefault(info).getColor(), at);
            assertEquals(WHITE, nodeDefault(info).getBackground(), at);
            assertEquals(50, nodeDefault(info).getAlpha(), at);
         }
      }
   }

   // an unflagged legend that came in already modern, as from Color, is left as it is
   @Test
   void aMarkedChartWithoutTheFlagKeepsWhatItsNodeLegendCarried() {
      gateOn();
      ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_NETWORK, false, dim("Cluster"));
      info.setVizMark(VizMark.MODERN_LIGHT);
      legends(info).setSeededNodeLegend(false);
      nodeLegend(info).initDefaultFormat(VizContext.of(info), LegendsDescriptor.RIGHT);
      TextFormat before = (TextFormat) nodeDefault(info).clone();
      assertEquals(LABEL_LIGHT, before.getColor(), "premise: modern values");

      ChartFormatDefaults.fix(info);

      assertEquals(before, nodeDefault(info));
   }

   // Modernize, or a light to dark switch, flags the chart; the next render takes the rules
   @Test
   void aModernRestyleGivesTheModernNodeLegend() {
      ChartVSAssemblyInfo classic = relationChart(GraphTypes.CHART_TREE, false, dim("Branch"));
      classic.setVizMark(null);
      legends(classic).setSeededNodeLegend(false);
      ChartFormatDefaults.fix(classic);
      assertEquals(WHITE, nodeDefault(classic).getBackground(), "premise: the classic panel");

      modernize(classic.getViewsheet());
      assertEquals(VizMark.MODERN_LIGHT, classic.getVizMark(), "premise: modernized");
      ChartFormatDefaults.fix(classic);

      assertEquals(LABEL_LIGHT, nodeDefault(classic).getColor());
      assertNull(nodeDefault(classic).getBackground());

      ChartVSAssemblyInfo light = relationChart(GraphTypes.CHART_NETWORK, true, dim("Cluster"));
      light.setVizMark(VizMark.MODERN_LIGHT);
      legends(light).setSeededNodeLegend(false);
      ChartFormatDefaults.fix(light);
      assertEquals(WHITE, nodeDefault(light).getBackground(), "premise: the classic panel");

      VizModernizeUtil.applyMark(light.getViewsheet(), VizMark.MODERN_DARK);
      ChartFormatDefaults.fix(light);

      assertEquals(LABEL_DARK, nodeDefault(light).getColor());
      assertNull(nodeDefault(light).getBackground());
   }

   // a classic chart's node legends hold what the constructor wrote, font included
   @Test
   void aClassicChartKeepsTheConstructorsValues() {
      for(String fontSize : new String[] { null, "+4", "20" }) {
         SreeEnv.setProperty("viewsheet.font.size", fontSize);

         for(boolean flagged : new boolean[] { true, false }) {
            for(boolean size : new boolean[] { false, true }) {
               String at = "font size " + fontSize + (flagged ? " flagged" : " unflagged") +
                  (size ? " node size" : " node color");
               ChartVSAssemblyInfo info =
                  relationChart(GraphTypes.CHART_NETWORK, size, dim("Cluster"));
               info.setVizMark(null);
               legends(info).setSeededNodeLegend(flagged);

               ChartFormatDefaults.fix(info);

               TextFormat def = nodeDefault(info);
               assertEquals(born(), def, at);
               assertEquals(CLASSIC_TEXT, def.getColor(), at);
               assertEquals(WHITE, def.getBackground(), at);
               assertEquals(50, def.getAlpha(), at);
            }
         }
      }

      // premise: the property moves the font the other legends of a chart take
      SreeEnv.setProperty("viewsheet.font.size", "+4");
      assertNotEquals(born().getFont(), VSAssemblyInfo.getDefaultFont(VSUtil.getDefaultFont()));
   }

   // a classic legend that came in from Color, with the viewsheet font and a chart colour, keeps it
   @Test
   void aClassicChartKeepsWhatItsNodeLegendCarried() {
      SreeEnv.setProperty("viewsheet.font.size", "+4");

      for(boolean flagged : new boolean[] { true, false }) {
         ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_NETWORK, false, dim("Cluster"));
         info.setVizMark(null);
         legends(info).setSeededNodeLegend(flagged);
         nodeLegend(info).initDefaultFormat(VizContext.of(info), LegendsDescriptor.RIGHT);
         nodeDefault(info).setColor(new Color(0x123456));
         TextFormat before = (TextFormat) nodeDefault(info).clone();
         assertNotEquals(born(), before, "premise: not the constructor's values");

         ChartFormatDefaults.fix(info);

         assertEquals(before, nodeDefault(info), flagged ? "flagged" : "unflagged");
      }
   }

   // Modernize then Revert gives the constructor's values back, over a copied chart font too
   @Test
   void modernizeThenRevertGivesTheConstructorsValues() {
      for(boolean size : new boolean[] { false, true }) {
         String at = size ? "node size" : "node color";
         ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_CIRCULAR, size, dim("Cluster"));
         info.setVizMark(null);
         legends(info).setSeededNodeLegend(false);
         info.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
            .setFontValue(new Font("Serif", Font.BOLD, 15), true);
         ChartFormatDefaults.fix(info);
         assertEquals(born(), nodeDefault(info), "premise: classic " + at);

         modernize(info.getViewsheet());
         ChartFormatDefaults.fix(info);
         assertEquals(LABEL_LIGHT, nodeDefault(info).getColor(), "premise: modern " + at);
         assertEquals(new Font("Serif", Font.BOLD, 15), nodeDefault(info).getFont(),
                      "premise: the chart font was copied " + at);

         VizModernizeUtil.revert(info.getViewsheet());
         assertNull(info.getVizMark(), "premise: reverted " + at);
         ChartFormatDefaults.fix(info);

         assertEquals(born(), nodeDefault(info), at);
         assertTrue(legends(info).isSeededNodeLegend(), "the flag stays " + at);
      }
   }

   // a cleared mark puts the constructor's values back at every position, light and dark
   @Test
   void aClearedMarkPutsTheConstructorsValuesBack() {
      gateOn();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         for(int layout : LAYOUTS) {
            String at = mark + " layout " + layout;
            ChartVSAssemblyInfo info =
               relationChart(GraphTypes.CHART_NETWORK, false, dim("Cluster"));
            info.setVizMark(mark);
            legends(info).setLayout(layout);
            ChartFormatDefaults.fix(info);
            assertEquals(mark == VizMark.MODERN_DARK ? LABEL_DARK : LABEL_LIGHT,
                         nodeDefault(info).getColor(), "premise: modern " + at);

            info.setVizMark(null);
            ChartFormatDefaults.fix(info);

            assertEquals(born(), nodeDefault(info), at);
         }
      }
   }

   // with the gate off a flagged chart draws classic, and modern again once it is on
   @Test
   void aGateOffOrgDrawsTheConstructorsValues() {
      gateOn();
      ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_TREE, false, dim("Branch"));
      info.setVizMark(VizMark.MODERN_DARK);
      ChartFormatDefaults.fix(info);
      assertEquals(LABEL_DARK, nodeDefault(info).getColor(), "premise: modern");

      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      ChartFormatDefaults.fix(info);
      assertEquals(born(), nodeDefault(info));

      gateOn();
      ChartFormatDefaults.fix(info);
      assertEquals(LABEL_DARK, nodeDefault(info).getColor());
   }

   // a measure on a node slot goes through the aesthetic loop, flagged or not
   @Test
   void aMeasureOnANodeSlotFollowsTheLoopAsBefore() {
      gateOn();

      for(boolean flagged : new boolean[] { true, false }) {
         VSChartAggregateRef weight = new VSChartAggregateRef();
         weight.setColumnValue("Weight");
         ChartVSAssemblyInfo info = relationChart(GraphTypes.CHART_NETWORK, false, weight);
         info.setVizMark(VizMark.MODERN_LIGHT);
         legends(info).setSeededNodeLegend(flagged);

         ChartFormatDefaults.fix(info);

         assertEquals(LABEL_LIGHT, nodeDefault(info).getColor(), "flagged " + flagged);
         assertNull(nodeDefault(info).getBackground(), "flagged " + flagged);
      }
   }

   // the query exclusion stays: a dimension on either node slot is not an aesthetic ref
   @Test
   void getAestheticRefsStillLeavesOutBothNodeDimensions() {
      RelationVSChartInfo rinfo = new RelationVSChartInfo();
      VSAestheticRef color = nodeRef(dim("Cluster"), false);
      VSAestheticRef size = nodeRef(dim("Branch"), true);
      rinfo.setNodeColorField(color);
      rinfo.setNodeSizeField(size);

      for(boolean runtime : new boolean[] { false, true }) {
         AestheticRef[] refs = rinfo.getAestheticRefs(runtime);
         assertFalse(Arrays.stream(refs).anyMatch(r -> r == color), "node color " + runtime);
         assertFalse(Arrays.stream(refs).anyMatch(r -> r == size), "node size " + runtime);
      }

      VSChartAggregateRef weight = new VSChartAggregateRef();
      weight.setColumnValue("Weight");
      VSAestheticRef measure = nodeRef(weight, false);
      rinfo.setNodeColorField(measure);
      assertTrue(Arrays.stream(rinfo.getAestheticRefs(false)).anyMatch(r -> r == measure),
                 "a measure still is");
   }

   private static void gateOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
   }

   private static void modernize(Viewsheet vs) {
      gateOn();
      SreeEnv.setProperty("viewsheet.darkMode", "false");
      VizModernizeUtil.modernize(vs);
   }

   // a chart created as a new one, then bound as a relation chart with one node slot
   private static ChartVSAssemblyInfo relationChart(int type, boolean size, DataRef node) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.initDefaultFormat();
      vs.addAssembly(chart);

      RelationVSChartInfo rinfo = new RelationVSChartInfo();
      rinfo.setChartType(type);
      rinfo.setSourceField(dim("Source"));
      rinfo.setTargetField(dim("Target"));

      if(size) {
         rinfo.setNodeSizeField(nodeRef(node, true));
      }
      else {
         rinfo.setNodeColorField(nodeRef(node, false));
      }

      info.setVSChartInfo(rinfo);
      return info;
   }

   private static VSAestheticRef nodeRef(DataRef data, boolean size) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setDataRef(data);
      ref.setVisualFrameWrapper(size ? new CategoricalSizeFrameWrapper() :
                                   new CategoricalColorFrameWrapper());
      return ref;
   }

   private static VSChartDimensionRef dim(String column) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue(column);
      return dim;
   }

   private static LegendsDescriptor legends(ChartVSAssemblyInfo info) {
      return info.getChartDescriptor().getLegendsDescriptor();
   }

   // the chart's one bound node slot
   private static LegendDescriptor nodeLegend(ChartVSAssemblyInfo info) {
      RelationChartInfo rinfo = (RelationChartInfo) info.getVSChartInfo();
      AestheticRef ref = rinfo.getNodeColorField() != null ?
         rinfo.getNodeColorField() : rinfo.getNodeSizeField();
      return ref.getLegendDescriptor();
   }

   private static TextFormat nodeDefault(ChartVSAssemblyInfo info) {
      return nodeLegend(info).getContentTextFormat().getDefaultFormat();
   }

   // what a new legend holds
   private static TextFormat born() {
      return new LegendDescriptor().getContentTextFormat().getDefaultFormat();
   }
}
