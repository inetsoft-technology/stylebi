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
package inetsoft.report.io.viewsheet;

import inetsoft.graph.VGraph;
import inetsoft.graph.coord.RelationCoord;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.internal.DimensionD;
import inetsoft.report.*;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.storage.*;
import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Where an export writes a chart's footer, and what makes room for it. Core has no batik to draw
 * the plot and the texts with.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartFooterExportTest {
   @BeforeEach
   void setUp() {
      info = chart.info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setPixelOffset(new Point(37, 53));
      info.setPixelSize(new Dimension(600, 400));
      info.setPadding(new Insets(5, 7, 9, 11));
      info.setTitleValue("Trials");
      info.setFooter(FooterFixtures.twoRows());
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @ParameterizedTest
   @ValueSource(strings = { "plain", "hidden", "rich", "note" })
   void theFooterIsWrittenLastAtTheBottomOfTheContentBox(String title) throws Exception {
      title(title);
      Pdf exporter = export(new Pdf());
      Insets insets = info.getFootnoteInsets();
      int band = info.getFooterBand(600, 400, false);
      Rectangle footer = exporter.boxes.get(exporter.boxes.size() - 1);

      assertEquals("footer", exporter.order.get(exporter.order.size() - 1));
      assertEquals(band, exporter.cut, "the plot is cut above it");
      assertEquals(switch(title) {
         case "rich" -> List.of("chart", "title", "footer");
         case "note" -> List.of("chart", "title", "footnote", "footer");
         default -> List.of("chart", "footer");
      }, exporter.order);
      assertEquals(new Rectangle(37 + insets.left, 53 + 400 - insets.bottom - (band - 4),
                                 600 - insets.left - insets.right, band - 4), footer);

      if(title.equals("note")) {
         Rectangle note = exporter.boxes.get(exporter.boxes.size() - 2);
         assertEquals(footer.y - 4, note.y + note.height, "the footnote is above it");
         info.setFooter(null);
         Rectangle alone = export(new Pdf()).boxes.get(1);
         assertEquals(alone.y - band, note.y);
         assertEquals(alone.getSize(), note.getSize());
      }
   }

   @Test
   void aChartWithoutAnActiveFooterWritesNone() throws Exception {
      info.setVizMark(null);
      assertEquals(List.of("chart"), export(new Pdf()).order);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(null);
      assertEquals(List.of("chart"), export(new Pdf()).order);
      info.setFooter(FooterFixtures.twoRows());
      info.setPixelSize(new Dimension(600, 100));
      assertEquals(List.of("chart"), export(new Pdf()).order, "too small");
   }

   // the data is embedded, so its time is missing; before the plot is read it is blank
   @ParameterizedTest
   @ValueSource(strings = { "hidden", "note" })
   void theTimeIsThatOfThePlotBeingWritten(String title) throws Exception {
      title(title);
      info.setFooter(FooterFixtures.updated());

      Pdf exporter = new Pdf();
      exporter.forgetTime = true;
      assertEquals("Source: Billing|Updated \u2014", FooterFixtures.drawn(export(exporter).drawn));
   }

   // in a small chart; never the footer without the plot
   @Test
   void theFootnoteGivesWayToTheFooter() throws Exception {
      title("note");
      int both = 0;
      int footerOnly = 0;

      for(int height : new int[] { 100, 130, 160, 190, 300 }) {
         info.setPixelSize(new Dimension(600, height));
         List<String> order = export(new Pdf()).order;
         assertEquals(info.getFooterBand(600, height, false) > 0, order.contains("footer"));

         if(order.contains("footer")) {
            both += order.contains("footnote") ? 1 : 0;
            footerOnly += order.contains("footnote") ? 0 : 1;
         }
      }

      assertTrue(both > 0, "premise: " + both + " " + footerOnly);
   }

   @Test
   void aFooterThatFailsIsLeftOutAndACancelIsNot() throws Exception {
      title("note");
      Pdf exporter = new Pdf();
      exporter.failure = new IllegalStateException("footer");
      assertEquals(List.of("chart", "title", "footnote", "footer"), export(exporter).order);

      Pdf cancelled = new Pdf();
      cancelled.failure = new CancellationException();
      assertThrows(CancellationException.class, () -> export(cancelled));
   }

   // the plot would be right without it, but the file would show a wrong value
   @Test
   void dataLostInAFooterValueFailsTheExport() throws Exception {
      info.setFooter(FooterFixtures.texts("=4", "=1"));
      TableLoadException lost = new TableLoadException("no rows", null);
      TextRun run = (TextRun) info.getFooter().getRun("r2");
      ReflectionTestUtils.setField(run, "value", new DynamicValue2("=1", XSchema.STRING) {
         @Override
         public void setRValue(Object value) {
            if(value != null) {
               throw lost;
            }

            super.setRValue(null);
         }
      });

      Throwable thrown = assertThrows(Exception.class, () -> export(new Pdf()));
      assertSame(lost, TableLoadException.find(thrown), "" + thrown);
   }

   @Test
   void anEmptyPlotLinkEndsAboveTheBands() throws Exception {
      title("note");
      info.setEmptyPlotLinkValue(new Hyperlink("http://example.com", Hyperlink.WEB_LINK));
      Rectangle2D with = export(new Pdf()).link;
      int band = info.getFooterBand(600, 400, false);
      info.setFooter(null);
      Rectangle2D without = export(new Pdf()).link;

      assertEquals(new Rectangle2D.Double(without.getX(), without.getY(), without.getWidth(),
                                          without.getHeight() - band), with);
   }

   @ParameterizedTest
   @CsvSource({ "60,0", "0,40", "60,40" })
   void theGraphIsCutAtTheUpperBand(int note, int band) {
      info.setPixelOffset(new Point(0, 0));
      // three rows of slices
      info.setPixelSize(new Dimension(300, 2300));
      AbstractVSExporter exporter = mock(AbstractVSExporter.class, CALLS_REAL_METHODS);
      exporter.chartFootnote = note == 0 ? null : new ResolvedFootnote(
         List.of(new ResolvedFootnote.Line(List.of())), note, 10, 280, "note");
      exporter.chartFooterBand = band;
      VGraphPair pair = mock(VGraphPair.class);
      List<Double> cuts = new ArrayList<>();
      when(pair.getImage(anyBoolean(), any(Point.class), any(Dimension.class), any(),
                         anyDouble()))
         .thenAnswer(inv -> {
            cuts.add(inv.getArgument(4));
            return new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
         });

      exporter.writeSliceChart(chart.chart(), null, pair, false, true);

      double top = 2300 - info.getFootnoteInsets().bottom -
         (band == 0 ? note : note == 0 ? band - 4 : band + note);
      assertEquals(List.of(top, top, top), cuts);
   }

   // grown for a graph 600 high, whatever is drawn under it
   @Test
   void anExpandedChartGrowsByTheBands() throws Exception {
      title("note");
      int with = expandedPlotHeight();
      info.setFooter(null);
      int without = expandedPlotHeight();

      assertTrue(without >= 600, "premise: " + without);
      assertTrue(with >= 600, "the plot keeps the graph's height: " + with);
      assertTrue(with < 600 + 20 + 1, "and the chart grows by whole rows only: " + with);
   }

   private int expandedPlotHeight() throws Exception {
      info.setPixelSize(new Dimension(400, 300));
      VGraph real = mock(VGraph.class);
      when(real.getCoordinate()).thenReturn(mock(RelationCoord.class));
      VGraph expanded = mock(VGraph.class);
      when(expanded.getSize()).thenReturn(new DimensionD(400, 600));
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.isCompleted()).thenReturn(true);
      when(pair.getRealSizeVGraph()).thenReturn(real);
      when(pair.getExpandedVGraph()).thenReturn(expanded);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVGraphPair(TitleRunScriptFixture.CHART)).thenReturn(pair);
      ReflectionTestUtils.invokeMethod(new Pdf(), "expandChart", chart.chart(), box, true);
      Insets pad = info.getLayoutPadding();
      return VSUtil.getContentSize(chart.chart(), info.getPixelSize(), true).height - pad.top -
         pad.bottom;
   }

   private void title(String kind) {
      info.setTitleVisibleValue(!kind.equals("hidden"));
      info.setTitleVisible(!kind.equals("hidden"));

      if(kind.equals("rich") || kind.equals("note")) {
         SymbolRun symbol = new SymbolRun("r9", SymbolShape.INFO);
         symbol.setTooltipValue("What it means");
         RichTitle rich = TitleRunScriptFixture.title(new TextRun("r1", "Revenue"), symbol);
         rich.setInfoFootnote(kind.equals("note"));
         info.setRichTitle(rich);
      }
   }

   private <T extends AbstractVSExporter> T export(T exporter) throws Exception {
      exporter.export(chart.box(), "Current View", 0, null);
      assertEquals(0, exporter.chartFooterBand, "the next chart has its own");
      return exporter;
   }

   /**
    * Exports only the chart, without its plot, and keeps where its texts are written.
    */
   private static final class Pdf extends PDFVSExporter {
      Pdf() {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && assembly != null &&
            TitleRunScriptFixture.CHART.equals(assembly.getAbsoluteName());
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
         order.add("chart");
         cut = ((AbstractVSExporter) this).chartFooterBand;
      }

      // the last step before a chart is written
      @Override
      protected void writeChartBackgroundShape(ChartVSAssembly chart, ChartVSAssemblyInfo info,
                                               Point pos, Dimension size)
      {
         if(forgetTime) {
            info.setDataTime(null);
         }
      }

      @Override
      protected void writeText(VSAssembly assembly, String txt) {
      }

      @Override
      protected void writeEmptyPlotHyperlink(Hyperlink.Ref ref, VGraph vgraph,
                                             Rectangle2D bounds)
      {
         link = bounds;
      }

      @Override
      protected void writeRichTitle(TextVSAssembly titleObj, RichTitleAssemblyInfo info,
                                    ResolvedRichTitle rich)
      {
         add("title", titleObj);
      }

      @Override
      protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                                  ResolvedFootnote footnote, String alt)
      {
         add("footnote", box);
      }

      @Override
      protected void drawFooter(ChartVSAssemblyInfo info, TextVSAssembly box,
                                ResolvedRichTitle footer, String alt)
      {
         add("footer", box);
         drawn = footer;

         if(failure != null) {
            throw failure;
         }
      }

      private void add(String name, TextVSAssembly box) {
         order.add(name);
         boxes.add(new Rectangle(box.getPixelOffset(), box.getPixelSize()));
      }

      private final List<String> order = new ArrayList<>();
      private final List<Rectangle> boxes = new ArrayList<>();
      private Rectangle2D link;
      private ResolvedRichTitle drawn;
      private int cut;
      private boolean forgetTime;
      private RuntimeException failure;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private ChartVSAssemblyInfo info;
}
