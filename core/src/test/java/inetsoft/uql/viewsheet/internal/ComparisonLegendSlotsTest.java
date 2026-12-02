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

import inetsoft.report.composition.graph.ChartFormatDefaults;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Reset all and Modernize reach the date-comparison copies' legends through the chart's slots
 * (rows D19, D20, R1, R2).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ComparisonLegendSlotsTest {
   private static final Color AUTHOR_FILL = new Color(0xFFCC00);

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      CSSDictionary.resetDictionaryCache();
   }

   // D19: each copy's legend gets its text, title and placement slots, addressed by index
   @Test
   void theWalkAddsEachCopysOwnLegendSlots() {
      ChartVSAssemblyInfo info = dcChart(null);
      List<String> keys = info.chromeSlots().stream().map(ChromeSlot::key).toList();

      for(int i = 0; i < 2; i++) {
         String prefix = "chart:rt:dc[" + i + "]=";
         List<String> copy = keys.stream().filter(k -> k.startsWith(prefix)).toList();

         for(String suffix : new String[] { ":color:legend:FONT", ":color:legend:COLOR",
                                            ":color:legend:BACKGROUND", ":color:legend:ALPHA",
                                            ":color:legend:placement",
                                            ":color:legend:titleVisible" })
         {
            assertTrue(copy.stream().anyMatch(k -> k.endsWith(suffix)), prefix + suffix);
         }

         // the copies' frames and data refs are not the legend's own slots
         assertTrue(copy.stream().noneMatch(k -> k.contains(":frame") || k.contains(":data")),
                    copy.toString());
      }
   }

   // R1a, R1b, R1c: Reset all clears the author's legend formatting, title choice and place
   @Test
   void resetAllClearsTheCopiesAuthorFormatting() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      ChartVSAssemblyInfo info = dcChart(VizMark.MODERN_DARK);
      List<LegendDescriptor> legends = legends(info);
      LegendDescriptor typed = legends.get(1);
      XFormatInfo number = new XFormatInfo("DecimalFormat", "#,##0.0");

      for(LegendDescriptor legend : legends) {
         TextFormat user = legend.getContentTextFormat().getUserDefinedFormat();
         user.setBackground(AUTHOR_FILL, true);
         // the Format-pane Reset limit: a defined alpha of 100
         user.setAlpha(100, true);
         user.setColor(Color.RED, true);
         user.setFont(new Font("Serif", Font.BOLD, 15));
         user.setFormat(number);
         legend.setAuthorTitleVisible(true);
         legend.setPreferredSize(new Dimension(120, 80));
         legend.setPosition(new Point2D.Double(0.2, 0.3));
         legend.setLabelAlias("2024", "This year");
      }

      typed.setAuthorTitleValue("Periods");

      VizModernizeUtil.resetToModern(info.getViewsheet());

      assertTrue(info.getChartDescriptor().getLegendsDescriptor().isSeededComparisonLegend(),
                 "F4");

      for(LegendDescriptor legend : legends) {
         TextFormat user = legend.getContentTextFormat().getUserDefinedFormat();
         assertFalse(user.isBackgroundDefined());
         assertFalse(user.isAlphaDefined());
         assertFalse(user.isColorDefined());
         assertFalse(user.isFontDefined());
         assertEquals(50, legend.getContentTextFormat().getAlpha(), "R1c: alpha 50 again");
         assertNull(legend.getPreferredSize());
         assertNull(legend.getPosition());
         assertNull(legend.getPlotPosition());
         // R1b: kept
         assertEquals(number, user.getFormat());
         assertEquals("This year", legend.getLabelAlias("2024"));
      }

      assertFalse(legends.get(0).isUserTitleVisible(), "a title choice without text is cleared");
      assertTrue(typed.isUserTitleVisible(), "typed title text keeps its choice");
      assertEquals("Periods", typed.getTitleValue());
   }

   // R2a, R2b, R2c: Modernize drops classic-equal values only, never the title or position
   @Test
   void modernizeDropsOnlyClassicEqualValues() {
      ChartVSAssemblyInfo info = dcChart(null);
      ChartFormatDefaults.fix(info);
      List<LegendDescriptor> legends = legends(info);
      LegendDescriptor residue = legends.get(0);
      LegendDescriptor kept = legends.get(1);
      Font classicFont = residue.getContentTextFormat().getFont();
      Point2D place = new Point2D.Double(0.4, 0.1);

      TextFormat user = residue.getContentTextFormat().getUserDefinedFormat();
      user.setBackground(Color.WHITE, true);
      user.setAlpha(50, true);
      user.setColor(new Color(0x4B4B4B), true);
      user.setFont(classicFont);
      residue.setAuthorTitleVisible(false);
      residue.setPosition(place);

      kept.getContentTextFormat().getUserDefinedFormat().setBackground(AUTHOR_FILL, true);

      VizModernizeUtil.clearResidue(info);

      assertFalse(user.isBackgroundDefined(), "R2a white");
      assertFalse(user.isAlphaDefined(), "R2a 50");
      assertFalse(user.isColorDefined(), "R2a #4B4B4B");
      assertFalse(user.isFontDefined(), "R2a classic font");
      assertEquals(AUTHOR_FILL, kept.getContentTextFormat().getBackground(), "R2b");
      assertTrue(residue.isUserTitleVisible(), "R2c title choice");
      assertFalse(residue.isTitleVisible(), "R2c title choice");
      assertEquals(place, residue.getPosition(), "R2c position");
   }

   private static ChartVSAssemblyInfo dcChart(VizMark mark) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.initDefaultFormat();
      vs.addAssembly(chart);
      info.setVizMark(mark);
      info.getChartDescriptor().getLegendsDescriptor().setSeededComparisonLegend(false);
      info.getVSChartInfo().setRuntimeDateComparisonRefs(new ChartRef[] {
         copy("Total"), copy("Cost") });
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

   private static List<LegendDescriptor> legends(ChartVSAssemblyInfo info) {
      List<LegendDescriptor> list = new ArrayList<>();

      for(ChartRef ref : info.getVSChartInfo().getRuntimeDateComparisonRefs()) {
         list.add(((VSChartAggregateRef) ref).getColorField().getLegendDescriptor());
      }

      assertEquals(2, list.size(), "premise: two copies");
      return list;
   }
}
