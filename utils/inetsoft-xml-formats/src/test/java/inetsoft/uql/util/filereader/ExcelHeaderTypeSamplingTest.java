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
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83570: XLSFileReader.importHeader read only two rows, so a column was typed from its
 * first data row alone. A decimal after a whole number was truncated and text after a number
 * was lost. It must sample the same rows as XLSXFileReader.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome
@Tag("core")
class ExcelHeaderTypeSamplingTest {
   @Test
   void xlsTypesColumnsFromAllRows() throws Exception {
      assertTypes(false);
   }

   @Test
   void xlsxTypesColumnsFromAllRows() throws Exception {
      assertTypes(true);
   }

   @Test
   void xlsZeroRowLimitSamplesAllRows() throws Exception {
      // the Load Columns callers pass 0 as the row limit
      XTypeNode meta = importHeader(false, 0);
      assertEquals("double", ((XTypeNode) meta.getChild(1)).getType());
      assertEquals("string", ((XTypeNode) meta.getChild(2)).getType());
   }

   private static void assertTypes(boolean xlsx) throws Exception {
      XTypeNode meta = importHeader(xlsx, 50000);
      assertEquals("string", ((XTypeNode) meta.getChild(0)).getType());
      assertEquals("double", ((XTypeNode) meta.getChild(1)).getType());
      assertEquals("string", ((XTypeNode) meta.getChild(2)).getType());
   }

   private static XTypeNode importHeader(boolean xlsx, int rowLimit) throws Exception {
      byte[] bytes;

      try(Workbook workbook = xlsx ? new XSSFWorkbook() : new HSSFWorkbook();
          ByteArrayOutputStream out = new ByteArrayOutputStream())
      {
         Sheet sheet = workbook.createSheet(SHEET);
         Row header = sheet.createRow(0);
         header.createCell(0).setCellValue("SKU");
         header.createCell(1).setCellValue("UnitCost");
         header.createCell(2).setCellValue("Code");
         String[] skus = { "A-1", "A-2", "A-3", "A-4" };
         double[] costs = { 120, 52.4, 7.25, 15.5 };

         for(int i = 0; i < skus.length; i++) {
            Row row = sheet.createRow(i + 1);
            row.createCell(0).setCellValue(skus[i]);
            row.createCell(1).setCellValue(costs[i]);

            if(i == 1) {
               row.createCell(2).setCellValue("TBD");
            }
            else {
               row.createCell(2).setCellValue(100 * (i + 1));
            }
         }

         workbook.write(out);
         bytes = out.toByteArray();
      }

      TextOutput output = new TextOutput();
      output.setHeaderInfo(createInfo(0, 0));
      output.setBodyInfo(createInfo(1, -1));
      ExcelFileReader reader = xlsx ? new XLSXFileReader() : new XLSFileReader();
      return reader.importHeader(new ByteArrayInputStream(bytes), null, output, rowLimit, -1);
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

   private static final String SHEET = "Sheet1";
}
