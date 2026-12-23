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
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.GShape;
import inetsoft.graph.element.*;
import inetsoft.graph.geometry.ElementGeometry;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.BarVO;
import inetsoft.report.PDFPrinter;
import inetsoft.report.StyleConstants;
import inetsoft.report.io.ArabicTextUtil;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.test.dc.DcShape;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticShapeFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.util.Tool;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A multi-style point chart with a cleared shape, comparing "Value and Change" without facet,
 * after a save and reopen: the values are bars and the change points have a white outline.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonReopenedClearedPointTest {
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private MockedStatic<SVGSupport> svgSupport;
   private MockedStatic<ArabicTextUtil> arabicTextUtil;
   private VGraphPair pair;

   @BeforeEach
   void setUp() throws Exception {
      fixture.setUp();
      // no implementation of either in core tests
      SVGSupport svg = Mockito.mock(SVGSupport.class);
      svgSupport = Mockito.mockStatic(SVGSupport.class);
      svgSupport.when(SVGSupport::getInstance).thenReturn(svg);
      ArabicTextUtil arabic = Mockito.mock(ArabicTextUtil.class);
      arabicTextUtil = Mockito.mockStatic(ArabicTextUtil.class);
      arabicTextUtil.when(ArabicTextUtil::getInstance).thenReturn(arabic);
      pair = reopenedChart();
      assertChangePointsClearedWithOutline();
   }

   @AfterEach
   void tearDown() {
      arabicTextUtil.close();
      svgSupport.close();
      fixture.tearDown();
   }

   @Test
   void paintsOnAnImage() {
      BufferedImage img = pair.getImage(true, 72);
      VGraph graph = pair.getRealSizeVGraph();

      for(BarVO bar : bars()) {
         Rectangle2D box = bar.getBounds();
         int rgb = img.getRGB((int) box.getCenterX(),
                              img.getHeight() - (int) box.getCenterY());
         assertEquals(color(bar), new Color(rgb), "bar at " + box);
      }

      // graph y goes up, image y goes down
      int plotBottom = img.getHeight() - (int) graph.getPlotBounds().getMinY();
      int axisPixels = 0;

      for(int y = plotBottom + 3; y < img.getHeight(); y++) {
         for(int x = 0; x < img.getWidth(); x++) {
            Color pixel = new Color(img.getRGB(x, y), true);
            axisPixels += pixel.getAlpha() > 0 && pixel.getRed() < 200 ? 1 : 0;
         }
      }

      assertTrue(axisPixels > 0, "x axis labels");
   }

   @Test
   void paintsOnAPdf() {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PDFPrinter pdf = new PDFPrinter(out);
      pdf.setCompressText(false);
      pair.paintChart(pdf, true);
      pdf.dispose();
      pdf.close();
      String content = out.toString(StandardCharsets.ISO_8859_1);

      assertTrue(content.contains(" Tj"), "labels");

      List<BarVO> bars = bars();
      Color color = color(bars.get(0));
      long fills = Pattern.compile("(\\S+) (\\S+) (\\S+) rg").matcher(content).results()
         .filter(m -> color.equals(new Color(level(m.group(1)), level(m.group(2)),
                                             level(m.group(3)))))
         .count();
      // the legend uses the color too
      assertTrue(fills >= bars.size(), "bar fills: " + fills);
   }

   private static int level(String value) {
      return (int) Math.round(Double.parseDouble(value) * 255);
   }

   private List<BarVO> bars() {
      List<BarVO> bars = GTool.getVOs(pair.getRealSizeVGraph()).stream()
         .filter(BarVO.class::isInstance).map(BarVO.class::cast).toList();
      assertFalse(bars.isEmpty(), "bars");
      return bars;
   }

   private static Color color(BarVO bar) {
      return ((ElementGeometry) bar.getGeometry()).getColor(0);
   }

   private void assertChangePointsClearedWithOutline() {
      EGraph graph = pair.getEGraph();
      int points = 0;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point) {
            points++;
            assertSame(GShape.NIL, point.getShapeFrame().getShape(point.getVar(0)),
                       "premise: the shape is cleared");
            assertEquals(Color.WHITE, point.getOutlineColor(), "premise: outline");
         }
      }

      assertEquals(1, points, "premise: the change is drawn as points");
   }

   private VGraphPair reopenedChart() throws Exception {
      List<Object[]> rows = new ArrayList<>();

      for(LocalDate day = LocalDate.of(2023, 1, 1); day.getYear() < 2026; day = day.plusDays(7)) {
         rows.add(new Object[] { java.sql.Date.valueOf(day),
                                 DcInMemoryViewsheetFixture.dayValue(day) });
      }

      DcInMemoryViewsheetFixture.Sheet sheet = fixture.open("Date", "Paid", rows);
      ChartVSAssembly chart = chart(sheet);
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      chart.writeXML(writer);
      writer.flush();
      sheet.vs().addAssembly(AbstractVSAssembly.createVSAssembly(
         Tool.parseXML(new StringReader(xml.toString())).getDocumentElement(), sheet.vs()));

      return sheet.box().getVGraphPair(DcInMemoryViewsheetFixture.CHART);
   }

   private static ChartVSAssembly chart(DcInMemoryViewsheetFixture.Sheet sheet) {
      ColumnRef date = new ColumnRef(new AttributeRef(null, "Date"));
      date.setDataType(XSchema.DATE);
      VSChartDimensionRef dim = new VSChartDimensionRef(date);
      dim.setGroupColumnValue("Date");
      dim.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
      dim.setTimeSeries(true);

      StaticShapeFrameWrapper cleared = new StaticShapeFrameWrapper();
      cleared.setShape(StyleConstants.NIL + "");
      VSChartAggregateRef paid = new VSChartAggregateRef();
      paid.setColumnValue("Paid");
      paid.setFormulaValue("Sum");
      paid.setChartType(GraphTypes.CHART_POINT);
      paid.setShapeFrameWrapper(cleared);

      ChartVSAssembly chart = new ChartVSAssembly(sheet.vs(), DcInMemoryViewsheetFixture.CHART);
      chart.setSourceInfo((SourceInfo) sheet.source().clone());
      VSChartInfo info = chart.getVSChartInfo();
      info.addXField(dim);
      info.addYField(paid);
      info.setMultiStyles(true);
      info.setChartType(GraphTypes.CHART_POINT);

      DateComparisonInfo comparison = DcShape.byId("Y-all-gM").toInfo(
         "2025-12-31", false, true, DateComparisonInfo.CHANGE_VALUE, 2, true);
      comparison.setUseFacet(false);
      ChartVSAssemblyInfo assembly = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      assembly.setPixelSize(new Dimension(600, 400));
      assembly.setDateComparisonEnabled(true);
      assembly.setDateComparisonInfo(comparison);

      return chart;
   }
}
