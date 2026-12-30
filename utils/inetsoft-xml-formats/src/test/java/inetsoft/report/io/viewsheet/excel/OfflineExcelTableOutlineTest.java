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
package inetsoft.report.io.viewsheet.excel;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rounded outline of a form table is drawn once, on the sheet that shows the table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class OfflineExcelTableOutlineTest {
   @BeforeEach
   void setUp() {
      // a modern table is rounded
      TableVSAssemblyInfo info = (TableVSAssemblyInfo)
         RichTitleTable.TABLE.add(chart.chart(), "Orders1", null).getTableDataVSAssemblyInfo();
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      info.setFormValue(true);
      info.setForm(true);
      info.setMaxRows(8);
      assertTrue(info.getFormat().getRoundCorner() > 0, "premise");
      log.start();
      logger.addAppender(log);
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(log);
   }

   @Test
   void aFormTableHasOneOutline() throws Exception {
      XSSFWorkbook book = export(false);
      XSSFDrawing drawing = book.getSheetAt(0).getDrawingPatriarch();

      assertNotNull(book.getSheet(book.getSheetName(0) + "_Backup"), "premise: a backup sheet");
      assertEquals(1, drawing.getShapes().stream()
         .filter(XSSFSimpleShape.class::isInstance).count());
   }

   @Test
   void aFileOfDataOnlyIsWrittenWithoutAnError() throws Exception {
      export(true);
      assertEquals(0, log.list.stream().filter(e -> e.getLevel() == Level.ERROR).count(),
                   log.list.toString());
   }

   private XSSFWorkbook export(boolean dataOnly) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      VSExporter exporter = AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_EXCEL, PortalThemesManager.getColorTheme(), out);
      exporter.setMatchLayout(false);
      ((AbstractVSExporter) exporter).setOnlyDataComponents(dataOnly);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private final Logger logger = (Logger) LoggerFactory.getLogger(PoiExcelVSExporter.class);
   private final ListAppender<ILoggingEvent> log = new ListAppender<>();
}
