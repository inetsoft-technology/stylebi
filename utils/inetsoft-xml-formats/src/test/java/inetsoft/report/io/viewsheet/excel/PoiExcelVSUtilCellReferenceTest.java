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

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** The column letters of the references that the defined names and drop-down lists use. */
@Tag("core")
class PoiExcelVSUtilCellReferenceTest {
   @ParameterizedTest
   @CsvSource({
      "1, A", "25, Y", "26, Z", "27, AA", "51, AY", "52, AZ", "53, BA", "78, BZ", "676, YZ",
      "677, ZA", "701, ZY", "702, ZZ", "703, AAA", "859, AGA", "1378, AZZ", "16384, XFD"
   })
   void aColumnHasItsLetters(int column, String letters) {
      assertEquals("!$" + letters + "$5", PoiExcelVSUtil.getCellReference(5, 5, column, column));
      assertEquals("!$" + letters + "$5:$" + letters + "$9",
                   PoiExcelVSUtil.getCellReference(5, 9, column, column));
   }

   @ParameterizedTest
   @CsvSource({ "25, 26, Y, Z", "26, 27, Z, AA", "26, 52, Z, AZ", "52, 53, AZ, BA",
                "1, 702, A, ZZ", "702, 703, ZZ, AAA" })
   void aRangeHasTheLettersOfBothColumns(int first, int last, String from, String to) {
      assertEquals("!$" + from + "$2:$" + to + "$2",
                   PoiExcelVSUtil.getCellReference(2, 2, first, last));
   }

   // the import reads the references that the export writes
   @Test
   void theReferenceOfEveryColumnIsReadBack() throws Exception {
      try(Workbook book = new XSSFWorkbook()) {
         Sheet sheet = book.createSheet("Current View");
         Name name = book.createName();
         name.setNameName("Table1");
         List<String> wrong = new ArrayList<>();

         for(int column = 1; column <= 16384; column++) {
            String reference = PoiExcelVSUtil.getCellReference(5, 5, column, column);
            name.setRefersToFormula("'Current View'" + reference);
            int[] cell = read(name, sheet);

            if(cell[0] != 4 || cell[1] != column - 1) {
               wrong.add(reference + " is read as " + Arrays.toString(cell));
            }
         }

         assertTrue(wrong.isEmpty(), () -> wrong.size() + " columns, first " + wrong.get(0));
      }
   }

   @ParameterizedTest
   @CsvSource({ "25, 27", "51, 54", "77, 80", "701, 704", "16383, 16384" })
   void aRangeIsReadBack(int first, int last) throws Exception {
      try(Workbook book = new XSSFWorkbook()) {
         Sheet sheet = book.createSheet("Current View");
         List<Object> values = new ArrayList<>();

         for(int column = first; column <= last; column++) {
            values.add("Column" + column);
            PoiExcelVSUtil.getCell(column - 1, PoiExcelVSUtil.getRow(4, sheet))
               .setCellValue("Column" + column);
         }

         PoiExcelVSUtil.setCellName(4, 4, first - 1, last - 1, "Table1", sheet);
         assertEquals(values, List.of(
            PoiExcelVSUtil.getDataByName(book.getName("Table1"), sheet)));
      }
   }

   private static int[] read(Name name, Sheet sheet) {
      try {
         Cell cell = PoiExcelVSUtil.getCellByName(name, sheet);
         return new int[] { cell.getRowIndex(), cell.getColumnIndex() };
      }
      catch(IllegalArgumentException e) {
         return new int[] { -1, -1 };
      }
   }

   @Test
   void aNamedCellIsFoundAgain() throws Exception {
      try(Workbook book = new XSSFWorkbook()) {
         Sheet sheet = book.createSheet("Current View");

         for(int column : new int[] { 24, 25, 26, 51, 52, 701, 702, 858 }) {
            String name = "Name_" + column;
            PoiExcelVSUtil.setCellName(4, column, name, sheet);
            Cell cell = sheet.getRow(4).getCell(column);
            Name found = PoiExcelVSUtil.getCellName(cell, sheet);

            assertNotNull(found, name);
            assertEquals(name, found.getNameName());
         }
      }
   }
}
