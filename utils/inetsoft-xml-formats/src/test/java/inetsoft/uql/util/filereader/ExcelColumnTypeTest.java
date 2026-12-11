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
package inetsoft.uql.util.filereader;

import inetsoft.test.*;
import inetsoft.uql.XTableNode;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83227: the column types the .xlsx reader sniffs for a sheet. An integer-valued column
 * that later held a decimal (UnitCost: 120, then 52.4) was typed string instead of double, and
 * the sheet-wide "mixed type" flag then turned every later type decision on any other column
 * into string as well, so an all-boolean Reorder column was typed string too. Runs the real
 * {@link XLSXFileReader} the way the OneDrive and Server File connectors (header sniff) and the
 * worksheet Excel upload (sniff, then read with the sniffed types) call it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class ExcelColumnTypeTest {
   /**
    * The reporter's sheet: General-formatted numbers, UnitCost integer first then decimal,
    * Reorder TRUE/FALSE boolean cells, a date column.
    */
   @Test
   void reporterSheetTypesDecimalColumnDoubleAndBooleanColumnBoolean() throws Exception {
      byte[] bytes = createWorkbook(new Object[][] {
         { "SKU", "OnHand", "UnitCost", "Reorder", "LastCount" },
         { "A-100", 40, 120, true, LocalDate.of(2026, 1, 15) },
         { "A-101", 12, 52.4, false, LocalDate.of(2026, 1, 16) },
         { "A-102", 7, 26, true, LocalDate.of(2026, 1, 17) },
         { "A-103", 0, 6.75, false, LocalDate.of(2026, 1, 18) },
         { "A-104", 95, 64, true, LocalDate.of(2026, 1, 19) },
      });

      XLSXFileReader reader = new XLSXFileReader();
      Map<String, String> types = getTypes(reader.importHeader(
         new ByteArrayInputStream(bytes), "UTF8", createOutput(), 0, -1));

      assertEquals("string", types.get("SKU"));
      assertEquals("integer", types.get("OnHand"));
      assertEquals("double", types.get("UnitCost"));
      assertEquals("boolean", types.get("Reorder"));
      assertEquals("date", types.get("LastCount"));
   }

   /**
    * A real conflict (numbers, then text) still makes that column string, but only that
    * column: the boolean column next to it, and an integer column whose first value comes after
    * the conflict, keep their own types.
    */
   @Test
   void conflictInOneColumnDoesNotRetypeOtherColumns() throws Exception {
      byte[] bytes = createWorkbook(new Object[][] {
         { "Code", "Reorder", "Late" },
         { 100, true, null },
         { 101, false, null },
         { "n/a-x", true, null },
         { 103, false, 5 },
         { 104, true, 6 },
      });

      XLSXFileReader reader = new XLSXFileReader();
      Map<String, String> types = getTypes(reader.importHeader(
         new ByteArrayInputStream(bytes), "UTF8", createOutput(), 0, -1));

      assertEquals("string", types.get("Code"));
      assertEquals("boolean", types.get("Reorder"));
      assertEquals("integer", types.get("Late"));
   }

   /**
    * The upload path: a widened column must stay off the raw-table reuse in
    * ImportCSVDialogService ({@code isMixedTypeColumns()} stays true), and reading the sheet
    * with the sniffed types gives doubles for UnitCost and booleans for Reorder.
    */
   @Test
   void uploadReadsWidenedColumnAsDoubles() throws Exception {
      byte[] bytes = createWorkbook(new Object[][] {
         { "UnitCost", "Reorder" },
         { 120, true },
         { 52.4, false },
         { 26, true },
      });

      TextOutput output = createOutput();
      DateParseInfo parseInfo = new DateParseInfo();
      XLSXFileReader reader = new XLSXFileReader();
      XTypeNode meta = reader.importHeader(
         new ByteArrayInputStream(bytes), null, output, 50000, 100, parseInfo);
      Map<String, String> types = getTypes(meta);

      assertEquals("double", types.get("UnitCost"));
      assertEquals("boolean", types.get("Reorder"));
      assertTrue(reader.isMixedTypeColumns(), "a widened column must not reuse the raw table");

      ((ExcelFileInfo) output.getHeaderInfo()).setEndColumn(meta.getChildCount() - 1);
      ((ExcelFileInfo) output.getBodyInfo()).setEndColumn(meta.getChildCount() - 1);
      XSelection spec = new XSelection();
      int[] sel = new int[meta.getChildCount()];

      for(int i = 0; i < meta.getChildCount(); i++) {
         XTypeNode column = (XTypeNode) meta.getChild(i);
         spec.addColumn(column.getName());
         spec.setConversion(column.getName(), column.getType(),
                            (String) column.getAttribute("format"));
         spec.setFormatFixed(column.getName(), true);
         sel[i] = i;
      }

      output.setTableSpec(spec);
      output.setSelectedCols(sel);
      XTableNode table = spec.select(reader.read(
         new ByteArrayInputStream(bytes), null, null, output, 101, meta.getChildCount(), true,
         null, false, parseInfo));
      List<Object> costs = new ArrayList<>();
      List<Object> reorder = new ArrayList<>();

      while(table.next()) {
         costs.add(table.getObject(0));
         reorder.add(table.getObject(1));
      }

      assertEquals(List.of(120.0, 52.4, 26.0), costs);
      assertEquals(List.of(true, false, true), reorder);
   }

   /**
    * Controls: a sheet whose types never change is not flagged as mixed (the upload may reuse
    * the raw table as before), and a decimal-first column was already typed double.
    */
   @Test
   void sheetWithoutTypeChangesIsNotMixed() throws Exception {
      byte[] bytes = createWorkbook(new Object[][] {
         { "UnitCost", "Reorder", "OnHand" },
         { 52.4, true, 1 },
         { 120, false, 2 },
         { 26, true, 3 },
      });

      XLSXFileReader reader = new XLSXFileReader();
      Map<String, String> types = getTypes(reader.importHeader(
         new ByteArrayInputStream(bytes), "UTF8", createOutput(), 0, -1));

      assertEquals("double", types.get("UnitCost"));
      assertEquals("boolean", types.get("Reorder"));
      assertEquals("integer", types.get("OnHand"));
      assertFalse(reader.isMixedTypeColumns());
   }

   // the header and body infos OneDriveFileUtil/ServerFileUtil.getExcelHeader build
   private static TextOutput createOutput() {
      TextOutput output = new TextOutput();
      output.setHeaderInfo(createInfo(0, 0));
      output.setBodyInfo(createInfo(1, -1));
      return output;
   }

   private static ExcelFileInfo createInfo(int startRow, int endRow) {
      ExcelFileInfo info = new ExcelFileInfo();
      info.setSheet(SHEET);
      info.setStartRow(startRow);
      info.setEndRow(endRow);
      info.setStartColumn(0);
      info.setEndColumn(-1);
      return info;
   }

   private static Map<String, String> getTypes(XTypeNode meta) {
      Map<String, String> types = new LinkedHashMap<>();

      for(int i = 0; i < meta.getChildCount(); i++) {
         XTypeNode column = (XTypeNode) meta.getChild(i);
         types.put(column.getName(), column.getType());
      }

      return types;
   }

   private static byte[] createWorkbook(Object[][] rows) throws Exception {
      try(Workbook workbook = new XSSFWorkbook();
          ByteArrayOutputStream out = new ByteArrayOutputStream())
      {
         Sheet sheet = workbook.createSheet(SHEET);
         CellStyle dateStyle = workbook.createCellStyle();
         dateStyle.setDataFormat(workbook.createDataFormat().getFormat("yyyy-mm-dd"));

         for(int r = 0; r < rows.length; r++) {
            Row row = sheet.createRow(r);

            for(int c = 0; c < rows[r].length; c++) {
               Object value = rows[r][c];

               if(value == null) {
                  continue;
               }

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
         return out.toByteArray();
      }
   }

   private static final String SHEET = "Sheet1";
}
