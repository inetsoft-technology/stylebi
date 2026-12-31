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
package inetsoft.uql.serverfile;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.uql.tabular.DataType;
import inetsoft.util.MessageException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85994: a query on an Excel sheet that the file (or every file of the folder) lacks must
 * fail with a message naming the sheet, instead of giving a table with only the header row, or a
 * NullPointerException with Unpivot Data. A folder where some files have the sheet keeps giving
 * their rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  ServerFileSpringTestSupport.ConfigBeanConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ServerFileRuntimeMissingSheetTest {
   @TempDir
   File root;

   @ParameterizedTest
   @ValueSource(strings = { ".xlsx", ".xls" })
   void singleFileMissingSheetThrowsMessage(String ext) throws Exception {
      File book = workbook(root, "book" + ext, "A");

      for(boolean unpivot : new boolean[] { false, true }) {
         ServerFileQuery query = query(book, "B", unpivot);

         MessageException ex = assertThrows(MessageException.class,
            () -> new ServerFileRuntime().runQuery(query, new VariableTable()),
            "unpivot=" + unpivot);
         assertTrue(ex.getMessage().contains("\"B\""), ex.getMessage());
         assertTrue(ex.getMessage().contains(book.getName()), ex.getMessage());
         // the file name only, not its server path
         assertFalse(ex.getMessage().contains(root.getAbsolutePath()), ex.getMessage());
      }
   }

   @Test
   void folderWhereNoFileHasSheetThrowsMessage() throws Exception {
      workbook(root, "a1.xlsx", "A");
      workbook(root, "b2.xls", "A");

      for(boolean unpivot : new boolean[] { false, true }) {
         ServerFileQuery query = query(root, "C", unpivot);

         MessageException ex = assertThrows(MessageException.class,
            () -> new ServerFileRuntime().runQuery(query, new VariableTable()),
            "unpivot=" + unpivot);
         assertTrue(ex.getMessage().contains("\"C\""), ex.getMessage());
         assertTrue(ex.getMessage().contains(root.getName()), ex.getMessage());
         assertFalse(ex.getMessage().contains(root.getParentFile().getAbsolutePath()),
                     ex.getMessage());
      }
   }

   @Test
   void folderWhereFirstFileLacksSheetUnpivotReturnsLaterRows() throws Exception {
      workbook(root, "a1.xlsx", "A");
      workbook(root, "b2.xlsx", "A", "B");

      List<String> rows = readRows(query(root, "B", true));

      // the Dimension labels come from b2's header, since a1 has no sheet B to take them from
      assertEquals(List.of("b2-B-R1|Q1|10", "b2-B-R1|Q2|100", "b2-B-R2|Q1|20", "b2-B-R2|Q2|200"),
                   rows);
   }

   @Test
   void nullSheetReadsFirstSheetAfterLazyColumnLoad() throws Exception {
      File book = workbook(root, "book.xlsx", "Data");

      // no sheet and no columns: the column load picks the first sheet, which is not Sheet1
      ServerFileQuery query = new ServerFileQuery();
      query.setFileFolder(book);
      query.setFirstRowHeader(true);

      assertEquals(List.of("book-Data-R1|10|100", "book-Data-R2|20|200"), readRows(query));
      assertEquals("Data", query.getExcelSheet());

      ServerFileQuery unpivot = new ServerFileQuery();
      unpivot.setFileFolder(book);
      unpivot.setFirstRowHeader(true);
      unpivot.setUnpivotData(true);
      unpivot.setHeaderColumnCount(1);

      assertEquals(List.of("book-Data-R1|Q1|10", "book-Data-R1|Q2|100",
                           "book-Data-R2|Q1|20", "book-Data-R2|Q2|200"), readRows(unpivot));
   }

   @Test
   void folderWhereSomeFilesLackSheetReturnsOthersRows() throws Exception {
      workbook(root, "a1.xlsx", "A");
      workbook(root, "b2.xlsx", "A", "B");

      List<String> rows = readRegions(query(root, "B", false));

      assertEquals(List.of("b2-B-R1", "b2-B-R2"), rows);
   }

   @Test
   void mixedFolderReturnsTextRows() throws Exception {
      Files.writeString(new File(root, "a.csv").toPath(),
                        "Region,Q1,Q2\ncsv-R1,1,2\ncsv-R2,3,4\n", StandardCharsets.UTF_8);
      workbook(root, "b.xlsx", "A");

      List<String> rows = readRegions(query(root, "B", false));

      assertEquals(List.of("csv-R1", "csv-R2"), rows);
   }

   @Test
   void emptyFolderGivesNoRowsAndNoError() throws Exception {
      for(boolean unpivot : new boolean[] { false, true }) {
         assertEquals(List.of(), readRegions(query(root, "B", unpivot)), "unpivot=" + unpivot);
      }
   }

   @Test
   void unreadableWorkbookGivesNoRowsAndNoError() throws Exception {
      // its sheet names can't be read, so the query keeps running as before
      File book = new File(root, "bad.xlsx");
      Files.writeString(book.toPath(), "not a workbook", StandardCharsets.UTF_8);

      assertEquals(List.of(), readRegions(query(book, "B", false)));
   }

   private static ServerFileQuery query(File file, String sheet, boolean unpivot) {
      ServerFileQuery query = new ServerFileQuery();
      query.setFileFolder(file);
      query.setExcelSheet(sheet);
      query.setFirstRowHeader(true);
      query.setDelimiter(",");
      query.setUnpivotData(unpivot);
      query.setHeaderColumnCount(1);
      String[] names = unpivot ? new String[] { "Region", "Dimension", "Measure" } :
         new String[] { "Region", "Q1", "Q2" };
      ColumnDefinition[] columns = new ColumnDefinition[names.length];

      for(int i = 0; i < names.length; i++) {
         columns[i] = new ColumnDefinition();
         columns[i].setName(names[i]);
         columns[i].setType(DataType.STRING);
         columns[i].setSelected(true);
      }

      query.setColumns(columns);
      return query;
   }

   /**
    * Runs the query and returns the first column of every data row (the header row skipped).
    */
   private static List<String> readRegions(ServerFileQuery query) throws Exception {
      return readRows(query, 1);
   }

   /**
    * Runs the query and returns every data row (the header row skipped), its values joined by |.
    */
   private static List<String> readRows(ServerFileQuery query) throws Exception {
      return readRows(query, Integer.MAX_VALUE);
   }

   private static List<String> readRows(ServerFileQuery query, int maxCols) throws Exception {
      XTableNode node = new ServerFileRuntime().runQuery(query, new VariableTable());
      List<String> values = new ArrayList<>();

      while(node.next()) {
         if("Region".equals(node.getObject(0))) {
            continue;
         }

         List<String> row = new ArrayList<>();

         for(int c = 0; c < Math.min(maxCols, node.getColCount()); c++) {
            Object value = node.getObject(c);
            row.add(value == null ? null : value.toString());
         }

         values.add(maxCols == 1 ? row.get(0) : String.join("|", row));
      }

      node.close();
      values.sort(null);
      return values;
   }

   /**
    * Writes a workbook whose sheets each have the header Region,Q1,Q2 and two rows.
    */
   private static File workbook(File dir, String name, String... sheets) throws Exception {
      File file = new File(dir, name);
      String prefix = name.substring(0, name.indexOf('.'));

      try(Workbook wb = name.endsWith(".xls") ? new HSSFWorkbook() : new XSSFWorkbook()) {
         for(String sheetName : sheets) {
            Sheet sheet = wb.createSheet(sheetName);
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Region");
            header.createCell(1).setCellValue("Q1");
            header.createCell(2).setCellValue("Q2");

            for(int r = 1; r <= 2; r++) {
               Row row = sheet.createRow(r);
               row.createCell(0).setCellValue(prefix + "-" + sheetName + "-R" + r);
               row.createCell(1).setCellValue(r * 10);
               row.createCell(2).setCellValue(r * 100);
            }
         }

         try(FileOutputStream out = new FileOutputStream(file)) {
            wb.write(out);
         }
      }

      return file;
   }
}
