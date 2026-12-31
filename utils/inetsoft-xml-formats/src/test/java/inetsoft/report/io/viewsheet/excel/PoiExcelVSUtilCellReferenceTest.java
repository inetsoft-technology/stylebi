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
