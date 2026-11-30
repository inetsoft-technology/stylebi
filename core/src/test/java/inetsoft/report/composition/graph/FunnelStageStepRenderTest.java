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
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.IntervalElement;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.internal.OKLab;
import inetsoft.graph.visual.BarVO;
import inetsoft.graph.visual.VOText;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A marked funnel with no colour field and no author colour steps its stages from its own
 * colour toward the card, top stage first; its values take the ink of the stage they sit on.
 * A colour field, an author colour, a highlight and a classic funnel draw as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FunnelStageStepRenderTest {
   // stage names sort ascending by value, as the funnel's forced value sort leaves them
   private static final Object[][] FN5 = {
      { "A", 520.0 }, { "B", 900.0 }, { "C", 2100.0 }, { "D", 4800.0 }, { "E", 12000.0 } };
   private static final Object[][] FN8 = {
      { "A", 300.0 }, { "B", 400.0 }, { "C", 500.0 }, { "D", 600.0 }, { "E", 700.0 },
      { "F", 800.0 }, { "G", 900.0 }, { "H", 1000.0 } };
   private static final Color AUTHOR = new Color(0x00AA00);
   private static final Color HIGHLIGHT = new Color(0xFF00FF);
   private static final int W = 600;
   private static final int H = 480;

   // the batik SVG support is not on the test classpath; seed a stub and restore the cache after
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void reset() {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedFunnelStepsItsStagesFromTheTop() {
      Render r = render(funnel(), VizMark.MODERN_LIGHT, a -> { }, FN5);
      IntervalElement elem = (IntervalElement) r.graph.getElement(0);
      List<Stage> stages = stages(r);
      Color slot1 = VSChartPaletteDefaults.staticPalette(VizContext.of(VizMark.MODERN_LIGHT))[0];

      assertEquals(5, stages.size(), "premise: a stage per value");
      assertEquals(slot1, elem.getStageStepBase(), "the funnel steps from slot 1");
      assertEquals(new Color(0xECEBE9), elem.getStageStepCard());
      assertWidestOnTop(stages);
      assertRgb(slot1, stages.get(0).pixel);
      assertLightening(stages, true);
      assertNear(new Color(0x67AEFB), stages.get(4).pixel);
   }

   @Test
   void aDarkFunnelStepsTowardTheDarkCard() {
      Render r = render(funnel(), VizMark.MODERN_DARK, a -> { }, FN8);
      IntervalElement elem = (IntervalElement) r.graph.getElement(0);
      List<Stage> stages = stages(r);
      Color slot1 = VSChartPaletteDefaults.staticPalette(VizContext.of(VizMark.MODERN_DARK))[0];

      assertEquals(8, stages.size(), "premise: a stage per value");
      assertEquals(slot1, elem.getStageStepBase());
      assertEquals(new Color(0x313034), elem.getStageStepCard());
      assertWidestOnTop(stages);
      assertRgb(slot1, stages.get(0).pixel);
      assertLightening(stages, false);
      assertNear(new Color(0x4A80BD), stages.get(7).pixel);
   }

   @Test
   void eachValueTakesTheInkOfItsStage() {
      Render r = render(funnel(), VizMark.MODERN_DARK, a -> { }, FN8);
      List<Stage> stages = stages(r);
      List<Color> inks = new ArrayList<>();

      for(Stage stage : stages) {
         VOText text = stage.bar.getVOText();

         assertNotNull(text, "premise: a value on each stage");
         assertTrue(text.getZIndex() >= 0, "premise: the value fits " + text.getText());
         assertRgb(stage.pixel, text.getAutoBackground());
         assertEquals(GTool.getTextColor(stage.pixel, true), text.getColor(), text.getText());
         inks.add(text.getColor());
      }

      assertNotEquals(hex(stages.get(0).pixel), hex(stages.get(7).pixel),
                      "premise: the last stage steps");
      // even the last dark stage keeps black, the higher contrast ink
      inks.forEach(ink -> assertEquals(Color.BLACK, ink));
   }

   @Test
   void noLegendIsAdded() {
      Render r = render(funnel(), VizMark.MODERN_LIGHT, a -> { }, FN5);
      VGraph vgraph = Plotter.getPlotter(r.graph).plotAndLayout(r.gen.getData(), 0, 0, W, H);
      LegendGroup legends = vgraph.getLegendGroup();

      assertTrue(legends == null || legends.getLegendCount() == 0);
   }

   @Test
   void aColourFieldKeepsItsColours() {
      Render r = render(funnel(), VizMark.MODERN_LIGHT, a -> {
         VSChartInfo cinfo = a.getVSChartInfo();
         VSChartDimensionRef state = dim("State");
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(state);
         color.setRTDataRef(state);
         color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
         cinfo.setColorField(color);
      }, FN5);
      IntervalElement elem = (IntervalElement) r.graph.getElement(0);

      assertNull(elem.getStageStepBase());

      for(Stage stage : stages(r)) {
         assertRgb(stage.fill, stage.pixel);
      }
   }

   @Test
   void anAuthorColourStaysSolid() {
      Render r = render(funnel(), VizMark.MODERN_LIGHT, a -> {
         VSChartAggregateRef agg = (VSChartAggregateRef) a.getVSChartInfo().getAggregateRefs()[0];
         ((StaticColorFrameWrapper) agg.getColorFrameWrapper()).setUserColor(AUTHOR);
      }, FN5);
      IntervalElement elem = (IntervalElement) r.graph.getElement(0);

      assertNull(elem.getStageStepBase());
      stages(r).forEach(stage -> assertRgb(AUTHOR, stage.pixel));
   }

   @Test
   void aHighlightedStageKeepsItsColour() {
      Render r = render(funnel(), VizMark.MODERN_LIGHT, a -> {
         VSChartAggregateRef agg = (VSChartAggregateRef) a.getVSChartInfo().getAggregateRefs()[0];
         HighlightGroup group = new HighlightGroup();
         group.addHighlight("small", highlight(GraphUtil.getName(agg)));
         agg.setHighlightGroup(group);
      }, FN5);
      List<Stage> stages = stages(r);

      // the bottom stage, below 600, is highlighted
      assertRgb(HIGHLIGHT, stages.get(4).pixel);
      assertNear(new Color(0x56A7FD), stages.get(3).pixel);
      assertRgb(((IntervalElement) r.graph.getElement(0)).getStageStepBase(), stages.get(0).pixel);
   }

   @Test
   void aClassicFunnelIsUnchanged() {
      Render r = render(funnel(), null, a -> { }, FN5);
      IntervalElement elem = (IntervalElement) r.graph.getElement(0);
      List<Stage> stages = stages(r);

      assertNull(elem.getStageStepBase());
      assertNull(elem.getStageStepCard());

      for(Stage stage : stages) {
         assertRgb(stages.get(0).fill, stage.fill);
         assertRgb(stage.fill, stage.pixel);
      }
   }

   // ---- harness -----------------------------------------------------------------------------

   private record Render(GraphGenerator gen, EGraph graph) {
   }

   // a drawn stage: its bar, its frame colour and the colour painted inside it
   private record Stage(BarVO bar, Color fill, Color pixel, double width) {
   }

   // the stages from the top of the painted funnel down
   private static List<Stage> stages(Render r) {
      VGraph vgraph = Plotter.getPlotter(r.graph).plotAndLayout(r.gen.getData(), 0, 0, W, H);
      BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      vgraph.paintGraph(g, false);
      g.dispose();

      List<Stage> stages = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof BarVO bar) {
            Rectangle2D box = bar.getShapes()[0].getBounds2D();
            // a quarter of the band above the centre, clear of the value
            int x = (int) box.getCenterX();
            int y = (int) Math.round(H - 1 - (box.getCenterY() + box.getHeight() / 4));
            Color frame = ((ElementGeometry) bar.getGeometry()).getColor(0);
            stages.add(new Stage(bar, frame, new Color(image.getRGB(x, y), true), box.getWidth()));
         }
      }

      // chart y runs up, so the top stage has the highest centre
      stages.sort(Comparator.comparingDouble(
         (Stage s) -> s.bar.getShapes()[0].getBounds2D().getCenterY()).reversed());
      return stages;
   }

   private static void assertWidestOnTop(List<Stage> stages) {
      for(int i = 1; i < stages.size(); i++) {
         assertTrue(stages.get(i - 1).width >= stages.get(i).width,
                    "premise: the funnel narrows downward at stage " + i);
      }
   }

   // each stage lighter (or darker) than the one above it in OKLab lightness
   private static void assertLightening(List<Stage> stages, boolean lighter) {
      for(int i = 1; i < stages.size(); i++) {
         double above = OKLab.fromColor(stages.get(i - 1).pixel)[0];
         double below = OKLab.fromColor(stages.get(i).pixel)[0];

         assertTrue(lighter ? below > above : below < above,
                    "stage " + i + ": " + hex(stages.get(i - 1).pixel) + " then " +
                    hex(stages.get(i).pixel));
      }
   }

   private static void assertRgb(Color expected, Color actual) {
      assertEquals(hex(expected), hex(actual));
   }

   // each channel within 1 for rounding
   private static void assertNear(Color expected, Color actual) {
      String msg = "expected " + hex(expected) + ", got " + hex(actual);
      assertEquals(expected.getRed(), actual.getRed(), 1, msg);
      assertEquals(expected.getGreen(), actual.getGreen(), 1, msg);
      assertEquals(expected.getBlue(), actual.getBlue(), 1, msg);
   }

   private static String hex(Color c) {
      return c == null ? "null" : String.format("#%06X", c.getRGB() & 0xFFFFFF);
   }

   // stages on Y and the measure on X, as a change to a funnel leaves them
   private static VSChartInfo funnel() {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      info.addYField(dim("State"));
      info.addXField(agg("V"));
      info.setChartType(GraphTypes.CHART_FUNNEL);
      info.setRTChartType(GraphTypes.CHART_FUNNEL);
      info.updateChartType(false);
      return info;
   }

   private static Render render(VSChartInfo cinfo, VizMark mark,
                                Consumer<ChartVSAssemblyInfo> setup, Object[][] data)
   {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);
      assemblyInfo.getChartDescriptor().getPlotDescriptor().setValuesVisible(true);
      GraphUtil.fixStaticColorFrame(cinfo.getAggregateRefs()[0], cinfo, null,
                                    VizContext.of(assemblyInfo));
      setup.accept(assemblyInfo);
      String value = GraphUtil.getName(cinfo.getAggregateRefs()[0]);
      Object[][] rows = new Object[data.length + 1][];
      rows[0] = new Object[] { "State", value };
      System.arraycopy(data, 0, rows, 1, data.length);
      GraphGenerator gen = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null);
      return new Render(gen, gen.createEGraph());
   }

   private static TextHighlight highlight(String column) {
      TextHighlight h = new TextHighlight();
      h.setName("small");
      h.setForeground(HIGHLIGHT);
      AssetCondition c = new AssetCondition(XSchema.DOUBLE);
      c.setOperation(XCondition.LESS_THAN);
      c.addValue(600.0);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new ColumnRef(new AttributeRef(null, column)), c, 0));
      h.setConditionGroup(list);
      return h;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }
}
