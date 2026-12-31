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

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.KeyEntry;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendRef;
import inetsoft.web.viewsheet.controller.chart.VSChartLegendsVisibilityService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static inetsoft.report.composition.graph.ChartKeyTableTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Hiding a legend that shows the colours in lines, markers or patterns: the chart draws none, and
 * the title's legend keeps its swatches.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MergedLegendHideTest {
   enum Binding { LINE, MARKER, TEXTURE, STACKED_TEXTURE, MULTI_STYLE, TWO_MEASURES }

   @ParameterizedTest
   @EnumSource(Binding.class)
   void aHiddenMergedLegendKeepsItsSwatches(Binding binding) {
      EGraph shown = chart(binding).build();
      assertMerged(shown);
      Chart chart = chart(binding);
      chart.hide(ChartArea.COLOR_LEGEND);
      chart.hide(ChartArea.SHAPE_LEGEND);

      EGraph hidden = chart.build();

      assertEquals(List.of(), names(hidden.getVisualFrames()), "no legend is drawn");
      assertSameKey(shown, hidden);
   }

   @ParameterizedTest
   @EnumSource(Binding.class)
   void theDialogHidesTheMergedLegend(Binding binding) {
      Chart chart = chart(binding);
      EGraph shown = chart.build();
      assertMerged(shown);

      chart.dialogHide(shown);
      EGraph hidden = chart.build();

      assertEquals(List.of(), names(hidden.getVisualFrames()), "no legend is drawn");
      assertSameKey(shown, hidden);
   }

   @Test
   void theDialogHidesALegendAnEqualHiddenOneStandsForInTheKey() {
      Chart chart = multiStyle(color("Region"), line("Region"), color("Region"), line("Region"));
      ChartAggregateRef first = (ChartAggregateRef) chart.info().getYField(0);
      first.getColorField().getLegendDescriptor().setVisible(false);
      first.getShapeField().getLegendDescriptor().setVisible(false);
      EGraph graph = chart.build();
      assertEquals(List.of("Line:Region"), names(graph.getVisualFrames()),
                   "premise: the other measure's legend is drawn");

      chart.dialogHide(graph);

      assertEquals(List.of(), names(chart.build().getVisualFrames()));
   }

   @Test
   void aShapeLegendOfAnotherFieldStays() {
      for(Chart chart : List.of(
         single(GraphTypes.CHART_LINE, info -> {
            info.setColorField(color("Region"));
            info.setShapeField(line("Tier"));
         }),
         multiStyle(color("Region"), line("Tier"), null, null)))
      {
         EGraph shown = chart.build();
         assertTrue(names(shown.getVisualFrames()).containsAll(
            List.of("Color:Region", "Line:Tier")), "premise: two legends");

         chart.dialogHide(shown);

         assertEquals(List.of("Line:Tier"), names(chart.build().getVisualFrames()));
      }
   }

   @Test
   void theKeyDrawsLinesWhileOnlyTheColourLegendShows() {
      EGraph shown = chart(Binding.LINE).build();
      Chart chart = chart(Binding.LINE);
      chart.hide(ChartArea.SHAPE_LEGEND);

      EGraph graph = chart.build();

      assertEquals(List.of("Color:Region"), names(graph.getVisualFrames()));
      assertSameKey(shown, graph);
   }

   @Test
   void aSparklineKeysNothingWhateverTheAuthorHides() {
      for(boolean hide : new boolean[] { false, true }) {
         Chart chart = chart(Binding.LINE);
         chart.desc().setSparkline(true);

         if(hide) {
            chart.hide(ChartArea.COLOR_LEGEND);
            chart.hide(ChartArea.SHAPE_LEGEND);
         }

         assertEquals(0, chart.build().getKeyFrames().length, "hidden " + hide);
      }
   }

   private static Chart chart(Binding binding) {
      return switch(binding) {
      case LINE -> single(GraphTypes.CHART_LINE, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(line("Region"));
      });
      case MARKER -> single(GraphTypes.CHART_POINT, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      });
      case TEXTURE -> single(GraphTypes.CHART_BAR, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(texture("Region"));
      });
      case STACKED_TEXTURE -> multiStyle(GraphTypes.CHART_BAR_STACK, color("Region"),
                                         texture("Region"), color("Tier"), texture("Tier"));
      case MULTI_STYLE -> multiStyle(color("Region"), line("Region"), color("Tier"), line("Tier"));
      case TWO_MEASURES -> single(GraphTypes.CHART_LINE, info -> {
         VSChartAggregateRef profit = measure("Profit");
         profit.setLineFrameWrapper(new StaticLineFrameWrapper());
         ((StaticLineFrameWrapper) profit.getLineFrameWrapper())
            .setLine(StyleConstants.DASH_LINE);
         info.addYField(profit);
      });
      };
   }

   private static Chart single(int type, Consumer<VSChartInfo> bind) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setMultiStyles(false);
      info.setChartType(type);
      info.setRTChartType(type);
      info.addXField(new VSChartDimensionRef(new BaseField("Year")));
      info.addYField(measure("Total"));
      bind.accept(info);
      info.updateChartType(false);
      return new Chart(info, new ChartDescriptor());
   }

   private static Chart multiStyle(VSAestheticRef color1, VSAestheticRef shape1,
                                   VSAestheticRef color2, VSAestheticRef shape2)
   {
      return multiStyle(GraphTypes.CHART_LINE, color1, shape1, color2, shape2);
   }

   // Total and Profit of one type, each with its own colour and shape
   private static Chart multiStyle(int type, VSAestheticRef color1, VSAestheticRef shape1,
                                   VSAestheticRef color2, VSAestheticRef shape2)
   {
      VSChartAggregateRef total = measure("Total");
      total.setColorField(color1);
      total.setShapeField(shape1);
      VSChartAggregateRef profit = measure("Profit");
      profit.setColorField(color2);
      profit.setShapeField(shape2);
      VSChartDimensionRef year = new VSChartDimensionRef(new BaseField("Year"));
      VSChartInfo info = new DefaultVSChartInfo();
      info.setMultiStyles(true);
      info.addXField(year);

      for(VSChartAggregateRef ref : List.of(total, profit)) {
         ref.setChartType(type);
         ref.setRTChartType(type);
         info.addYField(ref);
      }

      info.setRTXFields(new ChartRef[] { year });
      info.setRTYFields(new ChartRef[] { total, profit });
      return new Chart(info, new ChartDescriptor());
   }

   private static VSAestheticRef line(String field) {
      return aesthetic(field, new CategoricalLineFrameWrapper());
   }

   private static VSAestheticRef texture(String field) {
      return aesthetic(field, new CategoricalTextureFrameWrapper());
   }

   private static void assertMerged(EGraph graph) {
      List<String> names = names(graph.getVisualFrames());
      assertFalse(names.isEmpty(), "premise: a legend is drawn");
      assertTrue(names.stream().noneMatch(name -> name.startsWith("Color:")),
                 "premise: the colours are merged: " + names);
   }

   // same labels, sizes and painted pixels
   private static void assertSameKey(EGraph expected, EGraph actual) {
      List<KeyEntry> entries = ChartKeyTable.of(expected, 12).entries();
      List<KeyEntry> entries2 = ChartKeyTable.of(actual, 12).entries();
      assertTrue(entries.size() > 1, "premise: several entries");
      assertEquals(entries.stream().map(KeyEntry::label).toList(),
                   entries2.stream().map(KeyEntry::label).toList());

      for(int i = 0; i < entries.size(); i++) {
         KeyEntry entry = entries.get(i);
         assertEquals(entry.swatch().width(12), entries2.get(i).swatch().width(12), entry.label());
         int[] pixels = pixels(entry);
         assertTrue(Arrays.stream(pixels).anyMatch(p -> p != 0), "premise: a painted swatch");
         assertArrayEquals(pixels, pixels(entries2.get(i)), entry.label());
      }
   }

   private static int[] pixels(KeyEntry entry) {
      BufferedImage image = new BufferedImage(40, 16, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      // painting a shape asks SVGSupport whether the graphics is SVG
      SVGSupport saved = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);

      try {
         entry.swatch().paint(g, 2, 2, 12);
      }
      finally {
         SVGSupport._CACHE[0] = saved;
         g.dispose();
      }

      return image.getRGB(0, 0, 40, 16, null, 0, 40);
   }

   private static List<String> names(VisualFrame[] frames) {
      return Arrays.stream(frames).map(f -> f.getFrameType() + ":" + f.getField()).toList();
   }

   private record Chart(VSChartInfo info, ChartDescriptor desc) {
      EGraph build() {
         return generate(info, null, desc, ROWS);
      }

      void hide(String type) {
         GraphUtil.getLegendDescriptors(info, desc.getLegendsDescriptor(), type)
            .forEach(legend -> legend.setVisible(false));
      }

      // as OK with Hide legend
      void dialogHide(EGraph graph) {
         ChartVSAssemblyInfo assembly = new ChartVSAssemblyInfo();
         assembly.setVSChartInfo(info);
         assembly.setChartDescriptor(desc);
         VSChartLegendsVisibilityService.hideColorLegends(
            assembly, ChartKeyLegends.colorLegends(graph).stream()
               .map(RichTitleLegendRef::of).toList());
      }
   }
}
