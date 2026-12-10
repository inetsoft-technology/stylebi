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

import inetsoft.report.Hyperlink;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #83691: the HTML, Excel and PowerPoint exports draw a modern-marked chart's rich
 * title as one picture over the title lane. Runs the real exporters, which need this module's
 * classes (Excel, PowerPoint) or batik to paint the chart (HTML).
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
class RichTitleOfficeExportTest {
   @Test
   void excelAddsOnePictureForTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      int without = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      int with = countEntries(export(FileFormatInfo.EXPORT_TYPE_EXCEL), "xl/media/");

      assertEquals(without + 1, with, "the rich title adds one picture");
   }

   @Test
   void pptAddsOnePictureForTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      int without = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      int with = countEntries(export(FileFormatInfo.EXPORT_TYPE_POWERPOINT), "ppt/media/");

      assertEquals(without + 1, with, "the rich title adds one picture");
   }

   @Test
   void htmlWritesTheTitleImageWithItsId() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      String without = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      String with = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      assertFalse(without.contains(TITLE_ID), "no rich title, no title image");
      assertTrue(with.contains("<img id='" + TITLE_ID + "'"), "the rich title image is written");
   }

   @Test
   void htmlCarriesTheTitleLinkOnTheTitleImage() throws Exception {
      ChartVSAssemblyInfo info = markedChart();
      info.setTitleLinkValue(new Hyperlink(LINK, Hyperlink.WEB_LINK));
      info.setRichTitle(RichTitleFixtures.pattern("A"));

      String html = new String(export(FileFormatInfo.EXPORT_TYPE_HTML), StandardCharsets.UTF_8);

      int start = html.indexOf("<img id='" + TITLE_ID + "'");
      assertTrue(start >= 0, "the rich title image is written");
      String img = html.substring(start, html.indexOf("/>", start));
      assertTrue(img.contains("window.open(\"" + LINK), "the image opens the title link: " +
         img.substring(0, Math.min(img.length(), 300)));
   }

   // the fixture's chart hides its title
   private ChartVSAssemblyInfo markedChart() {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      return info;
   }

   // the entries of the package folder, the folder's own entry left out
   private static int countEntries(byte[] ooxml, String folder) throws Exception {
      int count = 0;

      try(ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(ooxml))) {
         for(ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
            String name = entry.getName();

            if(name.startsWith(folder) && name.length() > folder.length()) {
               count++;
            }
         }
      }

      return count;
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
   private static final String TITLE_ID = "richTitle_" + CHART;
   private static final String LINK = "https://example.com/rich";
}
