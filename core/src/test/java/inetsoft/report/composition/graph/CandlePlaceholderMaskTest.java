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
import inetsoft.graph.element.SchemaElement;
import inetsoft.graph.schema.CandlePainter;
import inetsoft.graph.schema.StockPainter;
import inetsoft.graph.visual.SchemaVO;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The placeholder graph a candle chart draws while its binding is incomplete carries the card
 * colour for the body's mask on a marked chart, as the regular element does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CandlePlaceholderMaskTest {
   @Test
   void aMarkedPlaceholderFallsBackToTheCard() {
      assertEquals(LIGHT_CARD, placeholder(new CandleVSChartInfo(), false, VizMark.MODERN_LIGHT)
         .getMaskFallback(), "light");
      assertEquals(DARK_CARD, placeholder(new CandleVSChartInfo(), false, VizMark.MODERN_DARK)
         .getMaskFallback(), "dark");
   }

   @Test
   void aPartlyBoundMarkedPlaceholderFallsBackToTheCard() {
      assertEquals(DARK_CARD, placeholder(new CandleVSChartInfo(), true, VizMark.MODERN_DARK)
         .getMaskFallback());
   }

   @Test
   void aClassicPlaceholderHasNoMaskFallback() {
      assertNull(placeholder(new CandleVSChartInfo(), false, null).getMaskFallback(), "no measure");
      assertNull(placeholder(new CandleVSChartInfo(), true, null).getMaskFallback(), "one measure");
   }

   @Test
   void aStockPlaceholderHasNoMaskFallback() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK, null }) {
         SchemaElement stock = placeholder(new StockVSChartInfo(), false, mark);

         assertInstanceOf(StockPainter.class, stock.getPainter(), "premise: a stock, " + mark);
         assertNull(stock.getMaskFallback(), String.valueOf(mark));
      }
   }

   @Test
   void aMarkedPlaceholderPaintsItsRisingBodiesInTheCard() {
      assertEquals(hex(DARK_CARD), hex(bodyPixel(VizMark.MODERN_DARK)), "dark");
      assertEquals(hex(LIGHT_CARD), hex(bodyPixel(VizMark.MODERN_LIGHT)), "light");
      assertEquals(hex(Color.WHITE), hex(bodyPixel(null)), "classic");
   }

   // the placeholder element of a chart with only the day bound, or the day and High
   private static SchemaElement placeholder(CandleVSChartInfo cinfo, boolean high, VizMark mark) {
      EGraph graph = generator(cinfo, high, mark).createEGraph();
      List<SchemaElement> elems = new ArrayList<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof SchemaElement elem) {
            elems.add(elem);
         }
      }

      assertEquals(1, elems.size(), "premise: one schema element");
      assertEquals("true", elems.get(0).getHint("_fake_"), "premise: the placeholder");
      return elems.get(0);
   }

   // a pixel inside the first rising body of the no-measure placeholder, clear of the outline
   // and the wick
   private static Color bodyPixel(VizMark mark) {
      GraphGenerator gen = generator(new CandleVSChartInfo(), false, mark);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, W, H);
      SchemaVO vo = null;

      for(int i = 0; i < vgraph.getVisualCount() && vo == null; i++) {
         if(vgraph.getVisual(i) instanceof SchemaVO candle) {
            vo = candle;
         }
      }

      assertNotNull(vo, "premise: a candle is drawn");
      assertInstanceOf(CandlePainter.class, ((SchemaElement) graph.getElement(0)).getPainter(),
                       "premise: a candle painter");
      Rectangle2D body = vo.getShapes()[1].getBounds2D();
      assertTrue(body.getWidth() > 8 && body.getHeight() > 4, "premise: a wide body " + body);

      BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
      Graphics2D g = img.createGraphics();
      g.setColor(Color.RED);
      g.fillRect(0, 0, W, H);
      vo.paint(g);
      g.dispose();

      return new Color(img.getRGB((int) body.getX() + 3, (int) body.getCenterY()));
   }

   private static GraphGenerator generator(CandleVSChartInfo cinfo, boolean high, VizMark mark) {
      VSChartDimensionRef day = new VSChartDimensionRef(new BaseField("Day"));
      day.setGroupColumnValue("Day");
      cinfo.addXField(day);
      Object[][] rows = { { "Day" }, { "D1" }, { "D2" }, { "D3" } };

      if(high) {
         VSChartAggregateRef ref = new VSChartAggregateRef();
         ref.setDataRef(new BaseField("High"));
         ref.setFormulaValue("Sum");
         cinfo.setHighField(ref);
         cinfo.setRTHighField(ref);
         String name = GraphUtil.getName(ref);
         rows = new Object[][] { { "Day", name }, { "D1", 12.0 }, { "D2", 14.0 }, { "D3", 13.0 } };
      }

      int type = cinfo instanceof StockVSChartInfo ? GraphTypes.CHART_STOCK :
         GraphTypes.CHART_CANDLE;
      cinfo.setChartType(type);
      cinfo.setRTChartType(type);
      cinfo.updateChartType(false);

      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);

      return GraphGenerator.getGenerator(assemblyInfo, null, new DefaultDataSet(rows),
                                         new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static String hex(Color color) {
      return String.format("#%06X", color.getRGB() & 0xFFFFFF);
   }

   private static final int W = 400;
   private static final int H = 240;
   private static final Color LIGHT_CARD = new Color(0xECEBE9);
   private static final Color DARK_CARD = new Color(0x313034);
}
