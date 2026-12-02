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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The render pass over the date-comparison copies' legends (rows D9-D11, L1-L3, L5, L7, L8,
 * L10, O1, O3). Expected values are literal tokens, never read from the code under test.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComparisonLegendDefaultsTest {
   private static final Color WHITE = new Color(0xFFFFFF);
   private static final Color PANEL_DARK = new Color(0x3E3C43);
   private static final Color LABEL_DARK = new Color(0xCAC4D0);
   private static final Color LABEL_LIGHT = new Color(0x6A685F);
   private static final Color CLASSIC_TEXT = new Color(0x4B4B4B);
   private static final int[] LAYOUTS = {
      LegendsDescriptor.TOP, LegendsDescriptor.BOTTOM, LegendsDescriptor.LEFT,
      LegendsDescriptor.RIGHT, LegendsDescriptor.IN_PLACE
   };

   @AfterEach
   void reset() {
      CSSDictionary.resetDictionaryCache();
   }

   // D9, L1, L2, L3, L6: a marked, flagged chart, every position, both copies, dark and light
   @Test
   void aFlaggedChartTakesTheModernLegendRules() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_DARK, VizMark.MODERN_LIGHT }) {
         boolean dark = mark == VizMark.MODERN_DARK;

         for(int layout : LAYOUTS) {
            ChartVSAssemblyInfo info = dcChart(mark, true, layout);
            ChartFormatDefaults.fix(info);
            boolean inPlace = layout == LegendsDescriptor.IN_PLACE;
            boolean topOrBottom = layout == LegendsDescriptor.TOP ||
               layout == LegendsDescriptor.BOTTOM;
            String at = mark + " layout " + layout;

            for(LegendDescriptor legend : legends(info)) {
               CompositeTextFormat fmt = legend.getContentTextFormat();
               assertEquals(inPlace ? (dark ? PANEL_DARK : WHITE) : null,
                            fmt.getDefaultFormat().getBackground(), at);
               assertEquals(50, fmt.getDefaultFormat().getAlpha(), at);
               assertEquals(dark ? LABEL_DARK : LABEL_LIGHT,
                            fmt.getDefaultFormat().getColor(), at);
               assertEquals(!topOrBottom, legend.isTitleVisible(), at);
            }
         }
      }
   }

   // D10, O1a: a marked chart not flagged keeps the white box and title; only the colour moves
   @Test
   void aMarkedChartThatIsNotFlaggedKeepsTheBox() {
      for(int layout : new int[] { LegendsDescriptor.TOP, LegendsDescriptor.IN_PLACE }) {
         ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_DARK, false, layout);
         ChartFormatDefaults.fix(info);

         for(LegendDescriptor legend : legends(info)) {
            TextFormat def = legend.getContentTextFormat().getDefaultFormat();
            assertEquals(WHITE, def.getBackground());
            assertEquals(50, def.getAlpha());
            assertEquals(LABEL_DARK, def.getColor());
            assertTrue(legend.isTitleVisible());
         }
      }
   }

   // D11, O3a-c: Revert brings back the classic box, title and text colour
   @Test
   void revertRestoresTheClassicLegend() {
      for(int layout : LAYOUTS) {
         ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_DARK, true, layout);
         ChartFormatDefaults.fix(info);

         info.setVizMark(null);
         ChartFormatDefaults.fix(info);

         assertTrue(info.getChartDescriptor().getLegendsDescriptor().isSeededComparisonLegend(),
                    "X4: the flag stays");

         for(LegendDescriptor legend : legends(info)) {
            TextFormat def = legend.getContentTextFormat().getDefaultFormat();
            assertEquals(WHITE, def.getBackground(), "layout " + layout);
            assertEquals(50, def.getAlpha(), "layout " + layout);
            assertEquals(CLASSIC_TEXT, def.getColor(), "layout " + layout);
            assertTrue(legend.isTitleVisible(), "layout " + layout);
         }
      }
   }

   // D11: a chart that was never modern holds the values it already had
   @Test
   void aClassicChartKeepsItsBirthValues() {
      ChartVSAssemblyInfo info = dcChart(null, false, LegendsDescriptor.TOP);
      ChartFormatDefaults.fix(info);

      for(LegendDescriptor legend : legends(info)) {
         TextFormat def = legend.getContentTextFormat().getDefaultFormat();
         TextFormat born = new LegendDescriptor().getContentTextFormat().getDefaultFormat();
         assertEquals(born.getBackground(), def.getBackground());
         assertEquals(born.getAlpha(), def.getAlpha());
         assertEquals(CLASSIC_TEXT, def.getColor());
         assertTrue(legend.isTitleVisible());
      }
   }

   // L7, O3d: no row writes the font, on any mark
   @Test
   void theFontIsTheBirthFontOnEveryMark() {
      Font born = new LegendDescriptor().getContentTextFormat().getDefaultFormat().getFont();

      for(VizMark mark : new VizMark[] { VizMark.MODERN_DARK, VizMark.MODERN_LIGHT, null }) {
         for(boolean flagged : new boolean[] { true, false }) {
            ChartVSAssemblyInfo info = dcChart(mark, flagged, LegendsDescriptor.TOP);
            ChartFormatDefaults.fix(info);
            info.setVizMark(null);
            ChartFormatDefaults.fix(info);

            for(LegendDescriptor legend : legends(info)) {
               assertEquals(born, legend.getContentTextFormat().getDefaultFormat().getFont(),
                            mark + " " + flagged);
            }
         }
      }
   }

   // L8: the author's values win; a title the author chose is never rewritten
   @Test
   void authorValuesWin() {
      ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_DARK, true, LegendsDescriptor.TOP);
      Color author = new Color(0xFFCC00);

      for(LegendDescriptor legend : legends(info)) {
         legend.getContentTextFormat().getUserDefinedFormat().setBackground(author, true);
         legend.getContentTextFormat().getUserDefinedFormat().setAlpha(80, true);
         legend.setAuthorTitleVisible(true);
      }

      ChartFormatDefaults.fix(info);

      for(LegendDescriptor legend : legends(info)) {
         assertEquals(author, legend.getContentTextFormat().getBackground());
         assertEquals(80, legend.getContentTextFormat().getAlpha());
         assertTrue(legend.isTitleVisible(), "a title the author showed at the top");
      }

      info.getChartDescriptor().getLegendsDescriptor().setLayout(LegendsDescriptor.RIGHT);

      for(LegendDescriptor legend : legends(info)) {
         legend.setAuthorTitleVisible(false);
      }

      ChartFormatDefaults.fix(info);

      for(LegendDescriptor legend : legends(info)) {
         assertFalse(legend.isTitleVisible(), "a title the author hid at the side");
      }
   }

   // L5: the fill follows the drawn (runtime) position, the title the saved one
   @Test
   void theFillFollowsTheDrawnPositionAndTheTitleTheSavedOne() {
      ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_DARK, true, LegendsDescriptor.TOP);
      ChartDescriptor drawn = (ChartDescriptor) info.getChartDescriptor().clone();
      drawn.getLegendsDescriptor().setLayout(LegendsDescriptor.IN_PLACE);
      info.setRTChartDescriptor(drawn);

      ChartFormatDefaults.fix(info);

      for(LegendDescriptor legend : legends(info)) {
         assertEquals(PANEL_DARK, legend.getContentTextFormat().getDefaultFormat().getBackground());
         assertFalse(legend.isTitleVisible());
      }
   }

   // L10: a comparison on Shape follows the same rules for its shape legend
   @Test
   void aComparisonOnShapeFollowsTheSameRules() {
      ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_LIGHT, true, LegendsDescriptor.TOP);

      for(ChartRef ref : info.getVSChartInfo().getRuntimeDateComparisonRefs()) {
         VSChartAggregateRef aggr = (VSChartAggregateRef) ref;
         aggr.setShapeField(aggr.getColorField());
         aggr.setColorField(null);
      }

      ChartFormatDefaults.fix(info);

      for(LegendDescriptor legend : legends(info)) {
         assertNull(legend.getContentTextFormat().getDefaultFormat().getBackground());
         assertFalse(legend.isTitleVisible());
      }
   }

   // a value + change chart's two aggregate copies, each with its own period legend
   private static ChartVSAssemblyInfo dcChart(VizMark mark, boolean flagged, int layout) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.initDefaultFormat();
      vs.addAssembly(chart);
      info.setVizMark(mark);
      LegendsDescriptor legends = info.getChartDescriptor().getLegendsDescriptor();
      legends.setSeededComparisonLegend(flagged);
      legends.setLayout(layout);
      info.getVSChartInfo().setRuntimeDateComparisonRefs(new ChartRef[] {
         copy("Sum(Total)"), copy("Change of Sum(Total)") });
      return info;
   }

   private static VSChartAggregateRef copy(String column) {
      VSChartAggregateRef aggr = new VSChartAggregateRef();
      aggr.setColumnValue(column);
      VSChartDimensionRef period = new VSChartDimensionRef();
      period.setGroupColumnValue("Period");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(period);
      aggr.setColorField(color);
      return aggr;
   }

   // every legend of every copy; the test fails on an empty list
   private static List<LegendDescriptor> legends(ChartVSAssemblyInfo info) {
      List<LegendDescriptor> list = new ArrayList<>();

      for(ChartRef ref : info.getVSChartInfo().getRuntimeDateComparisonRefs()) {
         VSChartAggregateRef aggr = (VSChartAggregateRef) ref;

         for(AestheticRef aes : new AestheticRef[] { aggr.getColorField(), aggr.getShapeField(),
                                                     aggr.getSizeField() })
         {
            if(aes != null) {
               list.add(aes.getLegendDescriptor());
            }
         }
      }

      assertEquals(2, list.size(), "premise: one legend on each copy");
      return list;
   }
}
