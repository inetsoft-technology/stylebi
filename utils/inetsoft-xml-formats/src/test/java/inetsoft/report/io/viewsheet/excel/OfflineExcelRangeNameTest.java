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

import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.util.Catalog;
import inetsoft.web.viewsheet.service.ImportXLSInspection.TableCheck;
import inetsoft.web.viewsheet.service.PoiImportXLSService;
import org.apache.poi.ss.usermodel.Name;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A form table's name is the start of defined names in the Excel file. Excel refuses a file with a
 * defined name that reads as a cell, row or column reference.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class OfflineExcelRangeNameTest {
   @ParameterizedTest
   // Bug #85977 names the cells, see PoiExcelVSUtilCellReferenceTest for the names it changes
   @CsvSource({ "T1,_T1", "Q1,_Q1", "R1C1,_R1C1", "C2024,_C2024", "R1Sales,_R1Sales",
                "Sales$,Sales_", "Orders1,Orders1", "C20240101,C20240101" })
   void anExportedFormTableIsReadBack(String table, String base, @TempDir Path dir)
      throws Exception
   {
      TableVSAssemblyInfo info = (TableVSAssemblyInfo)
         RichTitleTable.TABLE.add(chart.chart(), table, null).getTableDataVSAssemblyInfo();
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      info.setFormValue(true);
      info.setForm(true);
      info.setMaxRows(8);
      ColumnSelection columns = new ColumnSelection();
      info.getColumnSelection().stream().map(FormRef::toFormRef).forEach(columns::addAttribute);
      // a drop-down list has a name of its own
      ListData list = new ListData();
      list.setLabels(new String[] { "a", "b" });
      list.setValues(new Object[] { "a", "b" });
      ComboBoxColumnOption option = new ComboBoxColumnOption(
         ComboBoxVSAssembly.EMBEDDED_SOURCE, XSchema.STRING, null, true);
      option.setListData(list);
      ((FormRef) columns.getAttribute(0)).setOption(option);
      info.setColumnSelection(columns);
      Path file = dir.resolve("export.xlsx");
      export(file);

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         List<String> names = book.getAllNames().stream().map(Name::getNameName).toList();
         // the header's and the data rows' names are built from the table's name plus a suffix, so
         // they are legal as they are
         String header = PoiExcelVSUtil.TableCellNames.of(table).header();
         assertTrue(names.contains(base), "the title's name: " + names);
         assertTrue(names.contains(header), "the header's name: " + names);
      }

      TableCheck check = new PoiImportXLSService()
         .inspect(file, "xlsx", viewer.getRuntimeViewsheet(), Catalog.getCatalog())
         .tables().get(0);
      assertTrue(check.inFile(), check.toString());
      assertEquals(8, check.lensRows(), "premise");
      assertEquals(8, check.dataRows(), check.toString());
      assertEquals(8, check.namedRows(), check.toString());
      assertEquals(0, check.unbackedRows(), check.toString());
   }

   private void export(Path file) throws Exception {
      try(OutputStream out = Files.newOutputStream(file)) {
         VSExporter exporter = AbstractVSExporter.getVSExporter(
            FileFormatInfo.EXPORT_TYPE_EXCEL, PortalThemesManager.getColorTheme(), out);
         exporter.setMatchLayout(false);
         exporter.export(chart.box(), "Current View", 0, null);
         exporter.write();
      }
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
}
