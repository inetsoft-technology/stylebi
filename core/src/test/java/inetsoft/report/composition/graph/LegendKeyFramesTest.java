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

import inetsoft.graph.*;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.coord.RectCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.*;
import inetsoft.graph.guide.legend.*;
import inetsoft.graph.scale.CategoricalScale;
import inetsoft.graph.scale.LinearScale;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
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
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The frames a chart's key is built from: the colour legend as if the author had not hidden it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LegendKeyFramesTest {
   @Test
   void authorHiddenColorLegendIsKeyVisible() {
      EGraph graph = bar(false).graph();
      VisualFrame color = graph.getElement(0).getColorFrame();

      assertTrue(color.getLegendSpec().isAuthorHidden());
      assertFalse(color.isVisible());
      assertTrue(color.isKeyVisible());
      assertTrue(holds(graph.getKeyFrames(), color));
      assertFalse(holds(graph.getVisualFrames(), color));
   }

   @Test
   void aShownColorLegendIsNotAuthorHidden() {
      EGraph graph = bar(true).graph();
      VisualFrame color = graph.getElement(0).getColorFrame();

      assertFalse(color.getLegendSpec().isAuthorHidden());
      assertTrue(color.isKeyVisible());
      assertEquals(names(graph.getVisualFrames()), names(graph.getKeyFrames()));
   }

   @Test
   void engineHidesStay() {
      for(boolean shown : new boolean[] { true, false }) {
         EGraph graph = sparkline(shown).graph();
         VisualFrame color = graph.getElement(0).getColorFrame();

         assertFalse(color.getLegendSpec().isAuthorHidden(), "sparkline, shown " + shown);
         assertFalse(color.isKeyVisible(), "sparkline, shown " + shown);
         assertEquals(List.of(), names(graph.getKeyFrames()), "sparkline, shown " + shown);
      }

      for(boolean shown : new boolean[] { true, false }) {
         EGraph graph = linePoints(shown).graph();
         VisualFrame line = colorOf(graph, LineElement.class);
         VisualFrame points = colorOf(graph, PointElement.class);
         assertNotSame(line, points, "premise: the points carry their own colour frame");
         VisualFrame[] keys = graph.getKeyFrames();

         assertTrue(line.isKeyVisible(), "line, shown " + shown);
         assertFalse(points.isKeyVisible(), "points, shown " + shown);
         assertEquals(1, keys.length, "shown " + shown);
         assertSame(line, keys[0], "shown " + shown);
      }
   }

   @Test
   void laterSetVisibleClearsTheAuthorHide() {
      LegendSpec spec = new LegendSpec();
      spec.setAuthorHidden(true);
      assertTrue(spec.isAuthorHidden(), "premise");

      spec.setVisible(false);

      assertFalse(spec.isAuthorHidden());
   }

   @Test
   void theAuthorHideIsNotPartOfEquality() {
      LegendSpec plain = new LegendSpec();
      LegendSpec hidden = plain.clone();
      int hash = hidden.hashCode();
      hidden.setAuthorHidden(true);

      assertEquals(plain, hidden);
      assertEquals(hash, hidden.hashCode());
      assertTrue(hidden.clone().isAuthorHidden(), "a copy keeps it");
   }

   @Test
   void keyFramesChangeNoFrame() {
      EGraph two = twoBars(false);
      assertEquals(0, two.getVisualFrames().length, "premise: no colour legend shows");
      assertEquals(1, two.getKeyFrames().length, "premise: the key merges the two frames");
      List<EGraph> graphs = List.of(twoBars(false), twoBars(true), bar(false).graph(),
                                    linePoints(false).graph(), pointColorShape(false).graph(),
                                    pointColorShape(true).graph(), pointThreeLegends().graph());

      for(EGraph graph : graphs) {
         graph.getVisualFrames();
         Map<VisualFrame, VisualFrame> before = new IdentityHashMap<>();

         for(VisualFrame frame : allFrames(graph)) {
            before.put(frame, frame.getLegendFrame());
         }

         graph.getKeyFrames();

         for(Map.Entry<VisualFrame, VisualFrame> e : before.entrySet()) {
            assertSame(e.getValue(), e.getKey().getLegendFrame(), String.valueOf(e.getKey()));
         }
      }
   }

   @Test
   void visualFramesUnchanged() {
      assertEquals(List.of("Color:Region"), names(bar(true).graph().getVisualFrames()), "bar");
      assertEquals(List.of(), names(sparkline(true).graph().getVisualFrames()), "sparkline");
      assertEquals(List.of("Color:Region"), names(linePoints(true).graph().getVisualFrames()),
                   "line points");
      assertEquals(List.of("Shape:Region"), names(pointColorShape(true).graph().getVisualFrames()),
                   "colour and shape on one field");
      assertEquals(List.of("Color:Region"),
                   names(stackedBar(GraphConstants.TOP, false).graph().getVisualFrames()),
                   "stacked bar");
      assertEquals(List.of("Color:Region", "Size:Total", "Shape:Tier"),
                   names(pointThreeLegends().graph().getVisualFrames()), "colour, size and shape");
      assertEquals(List.of("Color:Region"), names(twoBars(true).getVisualFrames()), "two bars");

      // the merged frames still point to the legend that shows them
      EGraph two = twoBars(true);
      two.getVisualFrames();
      assertSame(two.getElement(0).getColorFrame(),
                 two.getElement(1).getColorFrame().getLegendFrame());
      assertNull(two.getElement(0).getColorFrame().getLegendFrame());
      EGraph merged = pointColorShape(true).graph();
      merged.getVisualFrames();
      assertSame(merged.getElement(0).getShapeFrame(),
                 merged.getElement(0).getColorFrame().getLegendFrame());
   }

   @Test
   void mergedShapeLegendIsTheKeySource() {
      for(boolean shown : new boolean[] { true, false }) {
         VisualFrame[] keys = pointColorShape(shown).graph().getKeyFrames();

         assertEquals(1, keys.length, "shown " + shown);
         assertInstanceOf(ShapeFrame.class, keys[0], "shown " + shown);
         assertEquals("Region", keys[0].getField(), "shown " + shown);
      }
   }

   @Test
   void anAuthorHiddenGuideStillKeysItsComposite() {
      CategoricalColorFrame region = regionColor(false);
      CompositeColorFrame composite = new CompositeColorFrame();
      composite.addFrame(new StaticColorFrame(Color.RED));
      composite.addFrame(region);
      composite.getLegendSpec().setAuthorHidden(true);
      EGraph graph = graphOf(composite);

      assertEquals(0, graph.getVisualFrames().length, "premise: no colour legend shows");
      assertArrayEquals(new VisualFrame[] { region }, graph.getKeyFrames());

      // a later engine hide through the composite
      composite.getLegendSpec().setVisible(false);

      assertEquals(0, graph.getKeyFrames().length);
   }

   @Test
   void aPartFlagAloneDoesNotKeyItsComposite() {
      CompositeColorFrame composite = new CompositeColorFrame();
      composite.addFrame(new StaticColorFrame(Color.RED));
      composite.addFrame(regionColor(false));

      assertNull(composite.getKeyGuideFrame());
      assertEquals(0, graphOf(composite).getKeyFrames().length);
   }

   @Test
   void aHighlightedBarStillKeysItsColorFrame() {
      EGraph graph = highlightedBar(false).graph();
      assertInstanceOf(CompositeColorFrame.class, graph.getElement(0).getColorFrame(),
                       "premise: a highlight composite");
      assertEquals(0, graph.getVisualFrames().length, "premise: no colour legend shows");

      VisualFrame[] keys = graph.getKeyFrames();

      assertEquals(List.of("Color:Region"), names(keys));
      assertInstanceOf(CategoricalColorFrame.class, keys[0]);
      assertEquals(names(highlightedBar(true).graph().getVisualFrames()), names(keys),
                   "the legend the author would see");
   }

   @Test
   void aHighlightedBarKeepsItsDots() {
      EGraph graph = highlightedBar(true, VizMark.MODERN_LIGHT, true).graph();
      assertInstanceOf(CompositeColorFrame.class, graph.getElement(0).getColorFrame(),
                       "premise: a highlight composite");
      assertTrue(graph.getKeyFrames()[0].getLegendSpec().isSymbolDot());

      EGraph classic = highlightedBar(true, null, true).graph();
      assertFalse(classic.getKeyFrames()[0].getLegendSpec().isSymbolDot());
   }

   @Test
   void aHiddenHighlightedBarKeepsItsDots() {
      EGraph graph = highlightedBar(false, VizMark.MODERN_LIGHT, true).graph();
      assertEquals(0, graph.getVisualFrames().length, "premise: no colour legend shows");
      assertTrue(graph.getKeyFrames()[0].getLegendSpec().isSymbolDot());
   }

   @Test
   void aHighlightedShowPointsDuplicateIsNotKeyed() {
      EGraph graph = highlightedLinePoints(false).graph();
      VisualFrame line = colorOf(graph, LineElement.class);
      VisualFrame points = colorOf(graph, PointElement.class);
      assertInstanceOf(CompositeColorFrame.class, line, "premise: a highlight composite");
      assertInstanceOf(CompositeColorFrame.class, points, "premise: a highlight composite");
      assertNotSame(line, points, "premise: the points carry their own copy");
      VisualFrame lineGuide = ((CompositeColorFrame) line).getKeyGuideFrame();

      assertNotNull(lineGuide);
      assertEquals("Region", lineGuide.getField());
      assertNull(((CompositeColorFrame) points).getKeyGuideFrame());
      assertArrayEquals(new VisualFrame[] { lineGuide }, graph.getKeyFrames());
   }

   @Test
   void aHighlightFrameNeverKeys() {
      HLColorFrame highlight = new HLColorFrame("Total", null, null);
      highlight.getLegendSpec().setVisible(false);
      highlight.getLegendSpec().setAuthorHidden(true);

      assertFalse(highlight.isKeyVisible());
      assertEquals(0, graphOf(highlight).getKeyFrames().length);
   }

   @Test
   void aFailedCheckDoesNotKey() {
      CategoricalColorFrame broken = new CategoricalColorFrame() {
         @Override
         public Object[] getValues() {
            throw new IllegalStateException("no values");
         }
      };
      broken.getLegendSpec().setVisible(false);
      broken.getLegendSpec().setAuthorHidden(true);

      assertFalse(broken.isKeyVisible());
   }

   @Test
   void aStaticFrameNeverKeys() {
      StaticColorFrame fixed = new StaticColorFrame(Color.RED);
      fixed.setField("Region");
      fixed.getLegendSpec().setVisible(false);
      fixed.getLegendSpec().setAuthorHidden(true);

      assertFalse(fixed.isKeyVisible());
   }

   @Test
   void aForcedMeasureLegendKeysItsOneItem() {
      MultiMeasureColorFrame forced = measureColors(true);
      assertTrue(forced.isVisible(), "premise: a forced legend shows one item");
      MultiMeasureColorFrame plain = measureColors(false);
      assertFalse(plain.isVisible(), "premise: one item shows no legend");

      for(MultiMeasureColorFrame frame : List.of(forced, plain)) {
         frame.getLegendSpec().setVisible(false);
         frame.getLegendSpec().setAuthorHidden(true);
      }

      assertTrue(forced.isKeyVisible());
      assertFalse(plain.isKeyVisible());
   }

   @Test
   void rowItemsReadLikeATopRow() {
      for(boolean regionOnX : new boolean[] { false, true }) {
         Chart top = stackedBar(GraphConstants.TOP, regionOnX);
         List<String> drawn = drawnRow(top.vgraph());
         // a real stack lists its top segment first, a cluster reads left to right
         assertEquals(regionOnX ? List.of("A", "B", "C") : List.of("C", "B", "A"), drawn,
                      "premise: the top legend row, region on X " + regionOnX);

         assertEquals(drawn, labels(Legend.createLegend(top.graph().getKeyFrames()[0], top.graph())
                                       .getRowItems()), "region on X " + regionOnX);

         // a side legend's key reads the same row
         EGraph right = stackedBar(GraphConstants.RIGHT, regionOnX).graph();
         assertEquals(GraphConstants.RIGHT, right.getLegendLayout(), "premise: a right legend");
         assertEquals(drawn,
                      labels(Legend.createLegend(right.getKeyFrames()[0], right).getRowItems()),
                      "right legend, region on X " + regionOnX);
      }
   }

   @Test
   void keySymbolBridges() {
      CategoricalLineFrame lines = new CategoricalLineFrame("Region");
      lines.getLegendSpec().setSymbolSize(16);
      lines.init(new DefaultDataSet(ROWS));
      CategoricalColorFrame colors = new CategoricalColorFrame("Region");
      colors.getLegendSpec().setSymbolSize(16);
      EGraph graph = graphOf(colors);

      LegendItem line = Legend.createLegend(lines, graph).getRowItems().get(0);
      LegendItem color = Legend.createLegend(colors, graph).getRowItems().get(0);

      assertEquals(30, line.getKeySymbolWidth());
      assertEquals(LegendItem.DEFAULT_SYMBOL_SIZE, line.getKeySymbolSize());
      assertEquals(16, color.getKeySymbolWidth());
      assertEquals(16, color.getKeySymbolSize());

      BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();
      color.paintKeySymbol(g, 2, 2);
      g.dispose();
      assertNotEquals(0, image.getRGB(10, 10) >>> 24, "the swatch is painted");
   }

   private static Chart bar(boolean colorShown) {
      return chart(GraphTypes.CHART_BAR, null, info -> info.setColorField(color("Region")),
                   desc -> showColor(desc, colorShown));
   }

   private static Chart sparkline(boolean colorShown) {
      return chart(GraphTypes.CHART_BAR, null, info -> info.setColorField(color("Region")),
                   desc -> {
                      desc.setSparkline(true);
                      showColor(desc, colorShown);
                   });
   }

   private static Chart linePoints(boolean colorShown) {
      return chart(GraphTypes.CHART_LINE, null, info -> info.setColorField(color("Region")),
                   desc -> {
                      desc.getPlotDescriptor().setPointLine(true);
                      showColor(desc, colorShown);
                   });
   }

   private static Chart pointColorShape(boolean colorShown) {
      return chart(GraphTypes.CHART_POINT, null, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Region", new CategoricalShapeFrameWrapper()));
      }, desc -> showColor(desc, colorShown));
   }

   private static Chart highlightedBar(boolean colorShown) {
      return highlightedBar(colorShown, null, false);
   }

   private static Chart highlightedBar(boolean colorShown, VizMark mark, boolean dot) {
      return chart(GraphTypes.CHART_BAR, mark, info -> {
         info.setColorField(color("Region"));
         highlight(info);
      }, desc -> {
         showColor(desc, colorShown);
         desc.getLegendsDescriptor().getColorLegendDescriptor().setSymbolDot(dot);
      });
   }

   private static Chart highlightedLinePoints(boolean colorShown) {
      return chart(GraphTypes.CHART_LINE, null, info -> {
         info.setColorField(color("Region"));
         highlight(info);
      }, desc -> {
         desc.getPlotDescriptor().setPointLine(true);
         showColor(desc, colorShown);
      });
   }

   // a highlight on Total below 25
   private static void highlight(VSChartInfo info) {
      VSChartAggregateRef total = (VSChartAggregateRef) info.getYField(0);
      TextHighlight highlight = new TextHighlight();
      highlight.setName("small");
      highlight.setForeground(new Color(0xFF00FF));
      AssetCondition cond = new AssetCondition(XSchema.DOUBLE);
      cond.setOperation(XCondition.LESS_THAN);
      cond.addValue(25.0);
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(
         new ColumnRef(new AttributeRef(null, GraphUtil.getName(total))), cond, 0));
      highlight.setConditionGroup(conds);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("small", highlight);
      total.setHighlightGroup(group);
   }

   private static Chart stackedBar(int layout, boolean regionOnX) {
      return chart(GraphTypes.CHART_BAR_STACK, VizMark.MODERN_LIGHT, info -> {
         if(regionOnX) {
            info.addXField(new VSChartDimensionRef(new BaseField("Region")));
         }

         info.setColorField(color("Region"));
      }, desc -> desc.getLegendsDescriptor().setAuthorLayout(layout));
   }

   private static Chart pointThreeLegends() {
      return chart(GraphTypes.CHART_POINT, null, info -> {
         info.setColorField(color("Region"));
         info.setShapeField(aesthetic("Tier", new CategoricalShapeFrameWrapper()));
         VSAestheticRef size = new VSAestheticRef();
         size.setALLDataRef(total());
         size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
         info.setSizeField(size);
      }, desc -> { });
   }

   // two bars, each with its own colour frame on Region
   private static EGraph twoBars(boolean colorShown) {
      EGraph graph = graphOf(regionColor(colorShown));
      IntervalElement second = new IntervalElement();
      second.addDim("Year");
      second.addVar("Total");
      second.setColorFrame(regionColor(colorShown));
      graph.addElement(second);
      Plotter.getPlotter(graph).plotAndLayout(new DefaultDataSet(ROWS), 0, 0, 800, 400);
      return graph;
   }

   // a colour frame on Region, hidden by the author when not shown
   private static CategoricalColorFrame regionColor(boolean shown) {
      CategoricalColorFrame color = new CategoricalColorFrame("Region");

      if(!shown) {
         color.getLegendSpec().setVisible(false);
         color.getLegendSpec().setAuthorHidden(true);
      }

      return color;
   }

   // a bar of Total by Year coloured by the frame
   private static EGraph graphOf(ColorFrame color) {
      DefaultDataSet data = new DefaultDataSet(ROWS);
      IntervalElement bar = new IntervalElement();
      bar.addDim("Year");
      bar.addVar("Total");
      bar.setColorFrame(color);
      color.init(data);
      EGraph graph = new EGraph();
      graph.addElement(bar);
      CategoricalScale x = new CategoricalScale("Year");
      x.init(data);
      LinearScale y = new LinearScale("Total");
      y.init(data);
      graph.setCoordinate(new RectCoord(x, y));
      return graph;
   }

   private static MultiMeasureColorFrame measureColors(boolean force) {
      return new MultiMeasureColorFrame(force, new String[] { "Total" }, new Color[] { Color.RED });
   }

   private static void showColor(ChartDescriptor desc, boolean shown) {
      desc.getLegendsDescriptor().getColorLegendDescriptor().setVisible(shown);
   }

   private static Chart chart(int type, VizMark mark, Consumer<VSChartInfo> bind,
                              Consumer<ChartDescriptor> describe)
   {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(total());
      bind.accept(cinfo);
      cinfo.updateChartType(false);

      ChartDescriptor desc = new ChartDescriptor();
      describe.accept(desc);
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(new Viewsheet());

      GraphGenerator generator = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(ROWS), new VariableTable(), null,
         XSourceInfo.NONE, null);
      EGraph graph = generator.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(generator.getData(), 0, 0, 800, 400);
      return new Chart(graph, vgraph);
   }

   private static VSAestheticRef color(String field) {
      return aesthetic(field, new CategoricalColorFrameWrapper());
   }

   private static VSAestheticRef aesthetic(String field, VisualFrameWrapper wrapper) {
      VSAestheticRef ref = new VSAestheticRef();
      ref.setALLDataRef(new VSChartDimensionRef(new BaseField(field)));
      ref.setVisualFrameWrapper(wrapper);
      return ref;
   }

   private static VSChartAggregateRef total() {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField("Total"));
      return ref;
   }

   // the colour frame of the first element of the class
   private static VisualFrame colorOf(EGraph graph, Class<? extends GraphElement> type) {
      for(int i = 0; i < graph.getElementCount(); i++) {
         if(type.isInstance(graph.getElement(i))) {
            return graph.getElement(i).getColorFrame();
         }
      }

      return fail("no " + type.getSimpleName());
   }

   // every element frame and the parts of a composite
   private static List<VisualFrame> allFrames(EGraph graph) {
      List<VisualFrame> all = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         for(VisualFrame frame : graph.getElement(i).getVisualFrames()) {
            if(frame instanceof CompositeVisualFrame composite) {
               for(int j = 0; j < composite.getFrameCount(); j++) {
                  all.add(composite.getFrame(j));
               }
            }

            if(frame != null) {
               all.add(frame);
            }
         }
      }

      return all;
   }

   private static boolean holds(VisualFrame[] frames, VisualFrame frame) {
      return Arrays.stream(frames).anyMatch(f -> f == frame);
   }

   // the frame type and field of each frame, in order
   private static List<String> names(VisualFrame[] frames) {
      return Arrays.stream(frames).map(f -> f.getFrameType() + ":" + f.getField()).toList();
   }

   private static List<String> labels(List<LegendItem> items) {
      return items.stream().map(LegendItem::getLabel).toList();
   }

   // the labels of the plotted legend, left to right
   private static List<String> drawnRow(VGraph vgraph) {
      List<LegendItem> items = new ArrayList<>();
      LegendGroup group = vgraph.getLegendGroup();

      for(int i = 0; i < group.getLegendCount(); i++) {
         Legend legend = group.getLegend(i);

         for(int j = 0; j < legend.getVisualCount(); j++) {
            if(legend.getVisual(j) instanceof LegendItem item) {
               items.add(item);
            }
         }
      }

      items.sort(Comparator.comparingDouble(item -> item.getBounds().getX()));
      return labels(items);
   }

   private record Chart(EGraph graph, VGraph vgraph) {
   }

   private static final Object[][] ROWS = {
      { "Year", "Region", "Tier", "Total" },
      { "2020", "A", "Gold", 10.0 },
      { "2020", "B", "Silver", 20.0 },
      { "2020", "C", "Bronze", 30.0 },
      { "2021", "A", "Silver", 15.0 },
      { "2021", "B", "Bronze", 25.0 },
      { "2021", "C", "Gold", 35.0 },
   };
}
