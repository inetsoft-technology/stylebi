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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.xslf.usermodel.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Excel export draws a progress run in the rich title's picture and the PowerPoint export as
 * two shapes, at the bar the export resolves.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleProgressOfficeExportTest {
   @Test
   void anExcelTitlePictureCarriesTheBar() throws Exception {
      ChartVSAssemblyInfo info = boardChart();

      byte[] excel = export(FileFormatInfo.EXPORT_TYPE_EXCEL);

      assertBarAtItsBox(titlePicture(excel, "xl/media/", info), info.resolveRichTitle(false, true));
   }

   @Test
   void aPowerPointTitleHasTheBarAsShapes() throws Exception {
      ChartVSAssemblyInfo info = boardChart();

      XSLFGroupShape title = titleGroup(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT));

      ResolvedRichTitle rich = info.resolveRichTitle(false, true);
      Rectangle box = box(rich);
      int fillWidth = onlyBar(rich).getFillWidth();
      assertTrue(fillWidth > 0 && fillWidth < box.width, "premise: a part filled: " + fillWidth);
      List<XSLFAutoShape> bars = bars(title);
      assertEquals(2, bars.size(), "the track and the fill");
      assertBar(bars.get(0), TRACK, box, title);
      assertBar(bars.get(1), FILL, new Rectangle(box.x, box.y, fillWidth, box.height), title);
   }

   @Test
   void aTitleWithoutABarDrawsNoBarColour() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      info.setRichTitle(RichTitleFixtures.pattern("A"));

      BufferedImage img =
         titlePicture(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/", info);

      for(int x = 0; x < img.getWidth(); x++) {
         for(int y = 0; y < img.getHeight(); y++) {
            int p = img.getRGB(x, y) | 0xff000000;
            assertNotEquals(FILL.getRGB(), p, "a fill pixel at " + x + "," + y);
            assertNotEquals(TRACK.getRGB(), p, "a track pixel at " + x + "," + y);
         }
      }

      assertEquals(0, bars(titleGroup(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT))).size());
   }

   private static void assertBar(XSLFAutoShape bar, Color color, Rectangle box,
                                 XSLFGroupShape title)
   {
      Rectangle2D lane = title.getAnchor();
      Rectangle2D anchor = bar.getAnchor();
      assertEquals(color, bar.getFillColor());
      assertEquals(lane.getX() + box.x * 0.75, anchor.getX(), 0.01);
      assertEquals(lane.getY() + box.y * 0.75, anchor.getY(), 0.01);
      assertEquals(box.width * 0.75, anchor.getWidth(), 0.01);
      assertEquals(box.height * 0.75, anchor.getHeight(), 0.01);
      assertEquals(ShapeType.ROUND_RECT, bar.getShapeType());
   }

   // the shapes in a bar's colours
   private static List<XSLFAutoShape> bars(XSLFGroupShape title) {
      return title.getShapes().stream()
         .filter(s -> s.getClass() == XSLFAutoShape.class).map(s -> (XSLFAutoShape) s)
         .filter(s -> FILL.equals(s.getFillColor()) || TRACK.equals(s.getFillColor())).toList();
   }

   // the only group on the slide
   private static XSLFGroupShape titleGroup(byte[] ppt) throws Exception {
      try(XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(ppt))) {
         List<XSLFShape> groups = show.getSlides().get(0).getShapes().stream()
            .filter(s -> s instanceof XSLFGroupShape).toList();
         assertEquals(1, groups.size());
         return (XSLFGroupShape) groups.get(0);
      }
   }

   // centre row of the bar: the fill colour inside its share, the track colour after it
   private static void assertBarAtItsBox(BufferedImage img, ResolvedRichTitle rich) {
      int scale = AbstractVSExporter.RICH_TITLE_IMAGE_SCALE;
      Rectangle box = box(rich);
      int fillWidth = onlyBar(rich).getFillWidth();
      assertTrue(fillWidth > 0 && fillWidth < box.width, "premise: a part filled: " + fillWidth);
      int y = scale * box.y + scale * box.height / 2;
      int left = scale * box.x;
      int end = scale * (box.x + fillWidth);
      int right = scale * (box.x + box.width);

      for(int x = left + scale; x < end - scale; x++) {
         assertEquals(FILL.getRGB(), img.getRGB(x, y), "fill at " + x);
      }

      for(int x = end + scale; x < right - scale; x++) {
         assertEquals(TRACK.getRGB(), img.getRGB(x, y), "track at " + x);
      }

      assertEquals(0, img.getRGB(left, scale * box.y) >>> 24 & 0xf0, "the bar's corner is round");
   }

   // the picture the title is drawn as: the title's content box at the export scale
   private static BufferedImage titlePicture(byte[] ooxml, String folder, ChartVSAssemblyInfo info)
      throws Exception
   {
      ResolvedRichTitle rich = info.resolveRichTitle(false, true);
      Insets insets = info.getRichTitleInsets();
      int scale = AbstractVSExporter.RICH_TITLE_IMAGE_SCALE;
      int width = scale * rich.getWidth();
      int height = scale * (rich.getLaneHeight() - insets.top - insets.bottom);
      List<BufferedImage> found = new ArrayList<>();

      for(BufferedImage img : pictures(ooxml, folder)) {
         if(img.getWidth() == width && img.getHeight() == height) {
            found.add(img);
         }
      }

      assertEquals(1, found.size(), "one picture of " + width + "x" + height);
      return found.get(0);
   }

   // the bar's box in the title's own coordinates
   private static Rectangle box(ResolvedRichTitle rich) {
      for(ResolvedCell cell : rich.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  return new Rectangle(cell.getX() + line.getX() + run.getX(),
                                       rich.getOffsetY() + cell.getY() + line.getTop() +
                                          run.getTop(), run.getWidth(), run.getHeight());
               }
            }
         }
      }

      throw new AssertionError("no bar");
   }

   private static ResolvedRun onlyBar(ResolvedRichTitle rich) {
      List<ResolvedRun> bars = new ArrayList<>();

      for(ResolvedCell cell : rich.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  bars.add(run);
               }
            }
         }
      }

      assertEquals(1, bars.size(), "one bar");
      return bars.get(0);
   }

   // the images of a package folder
   private static List<BufferedImage> pictures(byte[] ooxml, String folder) throws Exception {
      List<BufferedImage> found = new ArrayList<>();

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(ooxml))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            String name = entry.getName();

            if(name.startsWith(folder) && name.length() > folder.length()) {
               BufferedImage img = ImageIO.read(new ByteArrayInputStream(zip.readAllBytes()));

               if(img != null) {
                  found.add(img);
               }
            }
         }
      }

      return found;
   }

   // a title line, then "72%", a bar of 72 against 100 and "Target $3.2M"
   private ChartVSAssemblyInfo boardChart() {
      ChartVSAssemblyInfo info = markedChart();
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell top = new TitleCell(0, 0);
      top.getRuns().add(new TextRun("r1", "Quota attainment"));
      TitleCell bottom = new TitleCell(1, 0);
      bottom.getRuns().add(new TextRun("r2", "72%"));
      bottom.getRuns().add(new ProgressRun("r3", "72", "100"));
      bottom.getRuns().add(new TextRun("r4", "Target $3.2M"));
      title.getCells().add(top);
      title.getCells().add(bottom);
      info.setRichTitle(title);
      return info;
   }

   // the fixture's chart hides its title
   private ChartVSAssemblyInfo markedChart() {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setPixelSize(new Dimension(500, 300));
      return info;
   }

   private byte[] export(int type) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      AbstractVSExporter exporter = (AbstractVSExporter) AbstractVSExporter.getVSExporter(
         type, PortalThemesManager.getColorTheme(), out, false, null);
      exporter.setSandbox(box);
      exporter.setAssetEntry(rvs.getEntry());
      exporter.setRuntimeViewsheet(rvs);
      exporter.export(box, "Current View", 0, null);
      exporter.write();
      return out.toByteArray();
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static final String CHART = "Chart1";
   private static final Color FILL = ProgressRun.defaultFill(false);
   private static final Color TRACK = Tone.MUTED.fill(false);
}
