/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.report.io.viewsheet.excel.PoiExcelVSUtil;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.RichTextString;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #79459 (fixed on the 13.8 line): exporting a table alone to Excel threw "The maximum length
 * of cell contents (text) is 32767 characters" for a cell with a longer text, the table writer
 * stopped, and the file held the first row only. The whole-dashboard export cuts the text to the
 * limit; the table-alone writer (WSTableHelper) did not.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WSTableHelperLongCellTest {
   private static final int LIMIT = 32767;

   @Test
   void aCellLongerThanTheExcelLimitIsCutAndTheLaterRowsAreKept() throws Exception {
      DefaultTableLens lens = new DefaultTableLens(4, 2);
      lens.setObject(0, 0, "head");
      lens.setObject(0, 1, "other");
      lens.setObject(1, 0, "short first");
      lens.setObject(1, 1, "b1");
      lens.setObject(2, 0, "x".repeat(LIMIT + 7000));
      lens.setObject(2, 1, "b2");
      lens.setObject(3, 0, "last row");
      lens.setObject(3, 1, "b3");

      try(XSSFWorkbook book = new XSSFWorkbook()) {
         Sheet sheet = book.createSheet("s");
         new WSTableHelper(book, sheet).writeData(
            lens, new ArrayList<>(), new Class[] { String.class, String.class }, new HashMap<>());

         assertEquals("head", sheet.getRow(0).getCell(0).getStringCellValue());
         assertEquals("short first", sheet.getRow(1).getCell(0).getStringCellValue());
         Cell longCell = sheet.getRow(2).getCell(0);
         assertNotNull(longCell, "the long cell was not written");
         assertEquals(LIMIT, longCell.getStringCellValue().length(), "the long cell is cut");
         assertNotNull(sheet.getRow(3), "the row after the long cell was not written");
         assertEquals("last row", sheet.getRow(3).getCell(0).getStringCellValue());
      }
   }

   @Test
   void onlyTheCellRichTextIsCutToTheExcelLimit() throws Exception {
      String text = "y".repeat(LIMIT + 10);

      try(XSSFWorkbook book = new XSSFWorkbook()) {
         RichTextString cellText = PoiExcelVSUtil.createCellRichTextString(book, text);
         assertEquals(LIMIT, cellText.length(), "a cell text is cut");
         Cell cell = book.createSheet("s").createRow(0).createCell(0);
         cell.setCellValue(cellText);
         assertEquals(LIMIT, cell.getStringCellValue().length());

         // text boxes and comments have no cell limit, so their text is kept whole
         assertEquals(text.length(), PoiExcelVSUtil.createRichTextString(book, text).length());
         assertEquals("short", PoiExcelVSUtil.createCellRichTextString(book, "short").getString());
         assertEquals("", PoiExcelVSUtil.createCellRichTextString(book, null).getString());
      }
   }
}
