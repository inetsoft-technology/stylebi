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
package inetsoft.web.composer.ws.dialog;

import inetsoft.report.composition.CSVInfo;
import inetsoft.test.*;
import inetsoft.uql.table.XSwappableTable;
import inetsoft.uql.util.filereader.TextFileType;
import inetsoft.util.DataCache;
import inetsoft.util.FileSystemService;
import inetsoft.util.Tool;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83227: the worksheet Excel upload (ImportCSVDialogService.loadData, the path the upload
 * preview and the import both take) types an integer-first column that later holds a decimal
 * as double, and a TRUE/FALSE column as boolean, also when the first decimal comes after the
 * 1000 rows the raw-table reuse would have scanned for the column type.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class ImportCSVDialogServiceExcelTypeTest {
   @AfterEach
   void deleteFiles() {
      files.forEach(Tool::deleteFile);
      files.clear();
   }

   /**
    * The reporter's sheet: UnitCost 120 first then decimals, Reorder TRUE/FALSE.
    */
   @Test
   void reporterSheetUploadsDecimalsAsDoublesAndBooleans() throws Exception {
      Object[][] rows = {
         { "SKU", "OnHand", "UnitCost", "Reorder", "LastCount" },
         { "A-100", 40, 120, true, LocalDate.of(2026, 1, 15) },
         { "A-101", 12, 52.4, false, LocalDate.of(2026, 1, 16) },
         { "A-102", 7, 26.75, true, LocalDate.of(2026, 1, 17) },
         { "A-103", 0, 6.2, false, LocalDate.of(2026, 1, 18) },
         { "A-104", 95, 64.99, true, LocalDate.of(2026, 1, 19) },
         { "A-105", 3, 18.3, false, LocalDate.of(2026, 1, 20) },
         { "A-106", 21, 15, true, LocalDate.of(2026, 1, 21) },
      };

      XSwappableTable table = loadData(rows);

      assertEquals(8, table.getRowCount());
      assertEquals("integer", Tool.getDataType(table.getColType(1)));
      assertEquals("double", Tool.getDataType(table.getColType(2)));
      assertEquals("boolean", Tool.getDataType(table.getColType(3)));
      assertEquals(List.of(120.0, 52.4, 26.75, 6.2, 64.99, 18.3, 15.0), column(table, 2));
      assertEquals(List.of(true, false, true, false, true, false, true), column(table, 3));
   }

   /**
    * Integer values for 1600 rows with one decimal at data row 1501: the column must still be
    * read as double with the decimal kept, not reused from the raw table typed from 1000 rows.
    */
   @Test
   void lateDecimalKeepsColumnDouble() throws Exception {
      Object[][] rows = new Object[1601][];
      rows[0] = new Object[] { "Id", "Qty" };

      for(int i = 1; i < rows.length; i++) {
         rows[i] = new Object[] { "R" + i, i == 1501 ? 52.4 : i };
      }

      XSwappableTable table = loadData(rows);
      List<Object> qty = column(table, 1);

      assertEquals("double", Tool.getDataType(table.getColType(1)));
      assertEquals(1600, qty.size());
      assertEquals(52.4, qty.get(1500));
      assertEquals(1500.0, qty.get(1499));
   }

   private XSwappableTable loadData(Object[][] rows) throws Exception {
      String name = "bug83227-" + UUID.randomUUID() + "_csv";
      FileSystemService fileSystem = FileSystemService.getInstance();
      File file = fileSystem.getCacheFile(name);
      files.add(file);
      writeWorkbook(rows, file);

      ImportCSVDialogService service = new ImportCSVDialogService(null, null, null, null, null);
      DataCache<String, File> fileCache =
         (DataCache<String, File>) ReflectionTestUtils.getField(service, "fileCache");
      fileCache.put(fileSystem.getCacheDirectory() + name, file, 120000L);

      CSVInfo info = new CSVInfo();
      info.setFileType(TextFileType.XLSX);
      info.setSheet(SHEET);
      info.setFirstRowAsHeader(true);

      // the import of a new table: no old types, no row limit
      Map<String, Object> result = ReflectionTestUtils.invokeMethod(
         service, "loadData", name, info, new HashMap<>(), -1, 1000, null, null, true);
      assertNotNull(result);
      return (XSwappableTable) result.get("dataTable");
   }

   // data rows of one column (row 0 is the header row)
   private static List<Object> column(XSwappableTable table, int col) {
      List<Object> values = new ArrayList<>();

      for(int r = 1; table.moreRows(r); r++) {
         values.add(table.getObject(r, col));
      }

      return values;
   }

   private static void writeWorkbook(Object[][] rows, File file) throws Exception {
      try(Workbook workbook = new XSSFWorkbook(); FileOutputStream out = new FileOutputStream(file)) {
         Sheet sheet = workbook.createSheet(SHEET);
         CellStyle dateStyle = workbook.createCellStyle();
         dateStyle.setDataFormat(workbook.createDataFormat().getFormat("yyyy-mm-dd"));

         for(int r = 0; r < rows.length; r++) {
            Row row = sheet.createRow(r);

            for(int c = 0; c < rows[r].length; c++) {
               Object value = rows[r][c];
               Cell cell = row.createCell(c);

               if(value instanceof Number number) {
                  cell.setCellValue(number.doubleValue());
               }
               else if(value instanceof Boolean bool) {
                  cell.setCellValue(bool);
               }
               else if(value instanceof LocalDate date) {
                  cell.setCellValue(date);
                  cell.setCellStyle(dateStyle);
               }
               else {
                  cell.setCellValue(value.toString());
               }
            }
         }

         workbook.write(out);
      }
   }

   private static final String SHEET = "Sheet1";
   private final List<File> files = new ArrayList<>();
}
