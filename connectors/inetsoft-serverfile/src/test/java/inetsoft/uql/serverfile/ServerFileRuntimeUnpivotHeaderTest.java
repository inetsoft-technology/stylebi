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

import com.sun.nio.file.ExtendedOpenOption;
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

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Bug #86297: with Unpivot Data, a file of a folder that gives no column (a header-only sheet or
 * an empty file) must not supply the Dimension labels, and a missing or unopenable file must
 * fail with a message naming it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  ServerFileSpringTestSupport.ConfigBeanConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ServerFileRuntimeUnpivotHeaderTest {
   @TempDir
   File root;

   @ParameterizedTest
   @ValueSource(strings = { ".xlsx", ".xls" })
   void headerOnlyFirstFileTakesLabelsFromLaterFile(String ext) throws Exception {
      workbook(root, "a1" + ext, "B", HEADER);
      workbook(root, "b2" + ext, "B", HEADER, "b2-R1,10,100");

      assertEquals(List.of("b2-R1|Q1|10", "b2-R1|Q2|100"), readRows(query(root, 1)));
   }

   @Test
   void headerOnlyFileAfterFileWithoutSheetIsSkipped() throws Exception {
      workbook(root, "a1.xlsx", "A", HEADER, "a1-R1,1,2");
      workbook(root, "b2.xlsx", "B", HEADER);
      workbook(root, "c3.xlsx", "B", HEADER, "c3-R1,10,100");

      assertEquals(List.of("c3-R1|Q1|10", "c3-R1|Q2|100"), readRows(query(root, 1)));
   }

   @Test
   void headerOnlyFirstFileKeepsTwoHeaderColumns() throws Exception {
      workbook(root, "a1.xlsx", "B", "Region,City,Q1,Q2");
      workbook(root, "b2.xlsx", "B", "Region,City,Q1,Q2", "R1,C1,10,100");

      assertEquals(List.of("R1|C1|Q1|10", "R1|C1|Q2|100"), readRows(query(root, 2)));
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "\n" })
   void emptyFirstTextFileTakesLabelsFromLaterFile(String content) throws Exception {
      text(root, "a1.csv", content);
      text(root, "b2.csv", HEADER + "\nb2-R1,10,100\n");

      assertEquals(List.of("b2-R1|Q1|10", "b2-R1|Q2|100"), readRows(query(root, 1)));
   }

   @ParameterizedTest
   @ValueSource(strings = { "gone.xlsx", "gone.csv", "gone" })
   void missingFileThrowsMessage(String name) {
      for(boolean savedColumns : new boolean[] { true, false }) {
         ServerFileQuery query = query(new File(root, name), 1);
         // the default: the delimiter is detected from the file
         query.setDelimiter(null);

         if(!savedColumns) {
            query.setColumns(null);
         }

         assertMessage(query, name, "was not found");
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "book.xlsx", "data.csv" })
   void unopenableFileThrowsMessage(String name) throws Exception {
      File file = name.endsWith(".csv") ? text(root, name, HEADER + "\nR1,10,100\n") :
         workbook(root, name, "B", HEADER, "R1,10,100");

      try(Closeable ignore = lock(file)) {
         for(boolean savedColumns : new boolean[] { true, false }) {
            ServerFileQuery query = query(file, 1);
            query.setDelimiter(null);

            if(!savedColumns) {
               query.setColumns(null);
            }

            assertMessage(query, name, "could not be opened");
         }
      }
   }

   @Test
   void unopenableFirstFileOfFolderThrowsMessage() throws Exception {
      File first = workbook(root, "a1.xlsx", "B", HEADER, "a1-R1,1,2");
      workbook(root, "b2.xlsx", "B", HEADER, "b2-R1,10,100");

      try(Closeable ignore = lock(first)) {
         assertMessage(query(root, 1), "a1.xlsx", "could not be opened");
      }
   }

   @Test
   void unopenableFileThatLeavesNoHeaderThrowsMessage() throws Exception {
      workbook(root, "a1.xlsx", "B", HEADER);
      File locked = workbook(root, "b2.xlsx", "B", HEADER, "b2-R1,10,100");

      try(Closeable ignore = lock(locked)) {
         assertMessage(query(root, 1), "b2.xlsx", "could not be opened");
      }
   }

   @Test
   void unopenableFileIsSkippedWhenAnotherGivesHeader() throws Exception {
      workbook(root, "a1.xlsx", "B", HEADER);
      File locked = workbook(root, "b2.xlsx", "B", HEADER, "b2-R1,1,2");
      workbook(root, "c3.xlsx", "B", HEADER, "c3-R1,10,100");

      try(Closeable ignore = lock(locked)) {
         assertEquals(List.of("c3-R1|Q1|10", "c3-R1|Q2|100"), readRows(query(root, 1)));
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { ".csv", ".txt" })
   void unopenableTextFileAfterFileWithoutSheetThrowsMessage(String ext) throws Exception {
      workbook(root, "a1.xlsx", "A", HEADER, "a1-R1,1,2");
      text(root, "b2" + ext, HEADER + "\nb2-R1,10,100\n");
      text(root, "c3" + ext, HEADER + "\nc3-R1,10,100\n");
      // the listing order is the read order and is file system dependent, so lock the text
      // file that is read first
      File locked = ServerFileUtil.getFileList(root, null).stream()
         .filter(file -> file.getName().endsWith(ext))
         .findFirst()
         .orElseThrow();

      try(Closeable ignore = lock(locked)) {
         assertMessage(query(root, 1), locked.getName(), "could not be opened");
      }
   }

   private void assertMessage(ServerFileQuery query, String name, String text) {
      MessageException ex = assertThrows(MessageException.class,
         () -> new ServerFileRuntime().runQuery(query, new VariableTable()));
      assertTrue(ex.getMessage().contains("\"" + name + "\""), ex.getMessage());
      assertTrue(ex.getMessage().contains(text), ex.getMessage());
      // the file name only, not its server path
      assertFalse(ex.getMessage().contains(root.getAbsolutePath()), ex.getMessage());
   }

   /**
    * Makes the file exist but fail to open until the returned handle is closed. File.canRead()
    * and setReadable() ignore the ACL on Windows, so an exclusive handle is held there.
    */
   private static Closeable lock(File file) throws IOException {
      Path path = file.toPath();
      Closeable handle;

      if(File.separatorChar == '\\') {
         handle = Files.newByteChannel(
            path, Set.of(StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_READ));
      }
      else {
         Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"));
         handle = () -> Files.setPosixFilePermissions(
            path, PosixFilePermissions.fromString("rw-------"));
      }

      // a privileged user can open the file anyway
      boolean opened;

      try(InputStream ignore = new FileInputStream(file)) {
         opened = true;
      }
      catch(IOException ex) {
         opened = false;
      }

      if(opened) {
         handle.close();
      }

      assumeTrue(!opened, "the file can't be made unopenable here");
      return handle;
   }

   /**
    * An unpivot query on sheet B with saved columns: the header columns, Dimension and Measure.
    */
   private static ServerFileQuery query(File file, int headerColumns) {
      ServerFileQuery query = new ServerFileQuery();
      query.setFileFolder(file);
      query.setExcelSheet("B");
      query.setFirstRowHeader(true);
      query.setDelimiter(",");
      query.setUnpivotData(true);
      query.setHeaderColumnCount(headerColumns);
      List<String> names = new ArrayList<>(List.of("Region", "City").subList(0, headerColumns));
      names.add("Dimension");
      names.add("Measure");
      query.setColumns(names.stream().map(name -> {
         ColumnDefinition column = new ColumnDefinition();
         column.setName(name);
         column.setType(DataType.STRING);
         column.setSelected(true);
         return column;
      }).toArray(ColumnDefinition[]::new));
      return query;
   }

   /**
    * Runs the query and returns every data row (the header row skipped), its values joined by |.
    */
   private static List<String> readRows(ServerFileQuery query) throws Exception {
      XTableNode node = new ServerFileRuntime().runQuery(query, new VariableTable());
      List<String> rows = new ArrayList<>();

      while(node.next()) {
         if("Region".equals(node.getObject(0))) {
            continue;
         }

         StringJoiner row = new StringJoiner("|");

         for(int c = 0; c < node.getColCount(); c++) {
            row.add(String.valueOf(node.getObject(c)));
         }

         rows.add(row.toString());
      }

      node.close();
      rows.sort(null);
      return rows;
   }

   private static File text(File dir, String name, String content) throws IOException {
      File file = new File(dir, name);
      Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
      return file;
   }

   /**
    * Writes a workbook with one sheet. Each line is a row of comma separated cells, where a
    * number is written as a numeric cell.
    */
   private static File workbook(File dir, String name, String sheetName, String... lines)
      throws IOException
   {
      File file = new File(dir, name);

      try(Workbook wb = name.endsWith(".xls") ? new HSSFWorkbook() : new XSSFWorkbook()) {
         Sheet sheet = wb.createSheet(sheetName);

         for(int r = 0; r < lines.length; r++) {
            Row row = sheet.createRow(r);
            String[] cells = lines[r].split(",");

            for(int c = 0; c < cells.length; c++) {
               if(cells[c].matches("\\d+")) {
                  row.createCell(c).setCellValue(Integer.parseInt(cells[c]));
               }
               else {
                  row.createCell(c).setCellValue(cells[c]);
               }
            }
         }

         try(FileOutputStream out = new FileOutputStream(file)) {
            wb.write(out);
         }
      }

      return file;
   }

   private static final String HEADER = "Region,Q1,Q2";
}
