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
package inetsoft.report.io.viewsheet;

import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.RichTitleAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.report.LibManagerProvider;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.List;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * An export draws a scripted rich title as it draws the same title typed in the dialog.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunExportTest {
   @BeforeEach
   void setUp() {
      chart.use(all());
      chart.info().getRichTitle().setInfoFootnote(true);
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @Test
   void aScriptedTitleIsDrawnAsItsTypedTwin() throws Exception {
      Exported design = export();
      chart.script(SCRIPT);
      Exported scripted = export();
      assertFalse(design.sameImages(scripted), "premise: the script changes what is drawn");
      assertNotEquals(design.laneHeight, scripted.laneHeight, "premise: and the lane");

      chart.script("");
      type();
      Exported typed = export();

      assertEquals(typed.laneHeight, scripted.laneHeight);
      assertEquals(typed.alt, scripted.alt);
      assertTrue(typed.sameImages(scripted), "the title and the footnote, pixel for pixel");
   }

   @Test
   void aScriptedBarIsDrawnAsItsTypedTwin() throws Exception {
      // a spanning cell, so the bar is long enough to compare
      ProgressRun bar = new ProgressRun("r9", "=20", "=100");
      bar.setBarWidth(240);
      bar.setBarHeight(12);
      bar.setName("quota");
      chart.info().getRichTitle().getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      cell(chart.info().getRichTitle(), 3, 0, bar).setColSpan(3);
      Exported design = export();

      for(String target : new String[] { "50", "null", "0", "10" }) {
         chart.script("titleRun('quota').value = 31; titleRun('quota').target = " + target +
                         "; titleRun('quota').color = 'bad'; titleRun('quota').track = '#112233';");
         Exported scripted = export();
         assertFalse(design.sameImages(scripted), "premise: the script changes the bar");

         chart.script("");
         bar.setValue("=31");
         bar.setTarget("=" + target);
         bar.setForeground(RunColor.tone(Tone.BAD));
         bar.setTrack(RunColor.fixed(new Color(0x112233)));
         Exported typed = export();
         assertEquals(typed.alt, scripted.alt, target);
         assertTrue(typed.sameImages(scripted), "pixel for pixel, target " + target);

         bar.setValue("=20");
         bar.setTarget("=100");
         bar.setForeground(null);
         bar.setTrack(null);
      }

      assertTrue(design.sameImages(export()), "premise: the design is back");
   }

   @Test
   void anOnLoadWriteIsInTheExport() throws Exception {
      Exported design = export();
      chart.vs().getViewsheetInfo().setOnLoad(
         SCRIPT.replace("titleRun(", "Chart1.titleRun(").replace("titleCell(", "Chart1.titleCell(")
            .replace("titleAltText", "Chart1.titleAltText"));
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      Exported scripted = export();
      assertFalse(design.sameImages(scripted), "premise");

      chart.vs().getViewsheetInfo().setOnLoad(null);
      chart.info().resetRuntimeValues();
      type();
      Exported typed = export();

      assertEquals(typed.laneHeight, scripted.laneHeight);
      assertEquals(typed.alt, scripted.alt);
      assertTrue(typed.sameImages(scripted));
   }

   @Test
   void anExportShowsTheStateItIsTakenIn() throws Exception {
      chart.box().getVariableTable().put("goal", 5);
      Exported design = export();
      chart.script("if(parameter.goal > 10) { " + SCRIPT + " }");
      assertTrue(design.sameImages(export()));

      // a changed parameter runs the view again, and the export uses its result
      chart.box().getVariableTable().put("goal", 20);
      chart.view();
      assertFalse(design.sameImages(export()), "premise: the script writes now");

      chart.box().getVariableTable().put("goal", 5);
      chart.view();
      Exported again = export();
      assertTrue(design.sameImages(again));
      assertEquals(design.alt, again.alt);
   }

   @Test
   void aReadAndAppendHasOneSuffixInEveryExport() throws Exception {
      chart.script("titleRun('title').value = titleRun('title').value + ' YTD';");

      for(int i = 0; i < 3; i++) {
         String alt = export().alt.get(0);
         assertTrue(alt.contains("Revenue YTD") && !alt.contains("YTD YTD"), alt);
      }
   }

   // the design that shows what SCRIPT writes
   private void type() {
      RichTitle title = chart.info().getRichTitle();
      ((TextRun) title.getRun("title")).setValue("Sales");
      TextRun amount = (TextRun) title.getRun("r1");
      amount.setValue("=7000000");
      amount.setForeground(RunColor.tone(Tone.BAD));
      amount.setFont(StyleFont.decode("Roboto-BOLD-22"));
      amount.setFormat(new XFormatInfo("DecimalFormat", "0.0"));
      ((SymbolRun) title.getRun("r2")).setShape(SymbolShape.DOWN);
      title.getRun("r3").setDriver("=-0.2");
      ((BadgeRun) title.getRun("r3")).setShowStateWord(true);
      ((SymbolRun) title.getRun("r5")).setTooltipValue("Scripted note");
      title.getRun("r7").setDriver("=3");
      ((ProgressRun) title.getRun("r8")).setValue("=31");
      ((ProgressRun) title.getRun("r8")).setTrack(RunColor.tone(Tone.BAD));
      CellBox box = new CellBox();
      box.setBackground(RunColor.tone(Tone.GOOD));
      box.setPadding(new Insets(3, 8, 3, 8));
      title.getCell(0, 0).setBox(box);
      title.getCell(1, 2).getBox().setForeground(RunColor.fixed(new Color(0x1a7f37)));
      title.setAltTextValue("Said");
   }

   private Exported export() throws Exception {
      Exporter exporter = new Exporter();
      exporter.export(chart.box(), "Current View", 0, null);
      assertEquals(2, exporter.result.images.size(), "premise: a title and a footnote");
      return exporter.result;
   }

   private static final class Exported {
      private boolean sameImages(Exported other) {
         for(int i = 0; i < images.size(); i++) {
            BufferedImage a = images.get(i);
            BufferedImage b = other.images.get(i);

            if(a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight() ||
               !Arrays.equals(pixels(a), pixels(b)))
            {
               return false;
            }
         }

         return true;
      }

      private static int[] pixels(BufferedImage img) {
         return img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
      }

      private final List<BufferedImage> images = new ArrayList<>();
      private final List<String> alt = new ArrayList<>();
      private int laneHeight;
   }

   /**
    * Exports only the chart and keeps its title and footnote as images. The plot isn't painted, as that
    * needs batik, which core lacks.
    */
   private static final class Exporter extends PDFVSExporter {
      private Exporter() {
         super(LibManagerProvider.getInstance(), Cluster.getInstance(),
               FileSystemService.getInstance(), DataSpace.getDataSpace(),
               new ByteArrayOutputStream());
      }

      @Override
      protected boolean needExport(VSAssembly assembly) {
         return super.needExport(assembly) && assembly != null &&
            CHART.equals(assembly.getAbsoluteName());
      }

      @Override
      protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph, DataSet data,
                                boolean imgOnly)
      {
      }

      @Override
      protected void writeSliceChart(ChartVSAssembly assembly, DataSet data, VGraphPair pair,
                                     boolean match, boolean imgOnly)
      {
      }

      @Override
      protected void writeText(VSAssembly assembly, String txt) {
      }

      @Override
      protected void writeRichTitle(TextVSAssembly titleObj, RichTitleAssemblyInfo info,
                                    ResolvedRichTitle rich)
      {
         result.laneHeight = rich.getLaneHeight();
         super.writeRichTitle(titleObj, info, rich);
      }

      @Override
      protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                   ResolvedRichTitle rich, Insets insets, String alt)
      {
         int height = rich.getLaneHeight() - insets.top - insets.bottom;
         result.images.add(RichTitlePainter.toImage(rich, rich.getWidth(), height, 2));
         result.alt.add(alt);
      }

      @Override
      protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                                  ResolvedFootnote footnote, String alt)
      {
         result.images.add(RichTitleFootnotePainter.toImage(
            footnote, footnote.getWidth(), footnote.getHeight(), 2));
         result.alt.add(alt);
      }

      private final Exported result = new Exported();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);

   private static final String SCRIPT = "titleRun('title').value = 'Sales'; " +
      "titleRun('amount').value = 7000000; titleRun('amount').color = 'bad'; " +
      "titleRun('amount').font = 'Roboto-BOLD-22'; titleRun('amount').format = '0.0'; " +
      "titleRun('symbol1').shape = 'down'; titleRun('badge1').driver = -0.2; " +
      "titleRun('badge1').showStateWord = true; titleRun('info1').tooltip = 'Scripted note'; " +
      "titleRun('delta').driver = 3; titleRun('progress1').value = 31; " +
      "titleRun('progress1').track = 'bad'; titleCell(0, 0).background = 'good'; " +
      "titleCell(1, 2).foreground = '#1a7f37'; titleAltText = 'Said';";
}
