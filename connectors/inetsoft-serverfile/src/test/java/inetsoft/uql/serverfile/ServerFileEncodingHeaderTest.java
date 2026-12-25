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
import inetsoft.uql.tabular.*;
import inetsoft.web.wiz.service.TabularQueryContractSupport;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82780: a header-less GBK CSV was read as UTF-8 (mojibake) with its first data row taken as
 * the header. The encoding is now detected (capped, once per query) when unset, and
 * {@code describeDataset} accepts optional {@code encoding}/{@code firstRowHeader} that are applied
 * before the columns are read and echoed in {@code params}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  ServerFileSpringTestSupport.ConfigBeanConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class ServerFileEncodingHeaderTest {
   private static final String COMPANY = "华东精密制造有限公司";

   @TempDir
   File root;

   private ServerFileDataSource ds;

   @BeforeEach
   void setUp() throws Exception {
      ds = new ServerFileDataSource();
      ds.setName("encoding-test-ds");
      ds.setFile(root);

      try(InputStream in = getClass().getResourceAsStream("suppliers-gbk.csv")) {
         assertNotNull(in, "fixture missing");
         Files.write(new File(root, "suppliers-gbk.csv").toPath(), in.readAllBytes());
      }
   }

   @Test
   void defaultCall_detectsGbk_soNamesAreReadable() throws Exception {
      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(ds, "suppliers-gbk.csv");

      assertEquals(List.of("S001", COMPANY, "上海", "张伟", "A"), names(schema));
   }

   @Test
   void defaultCall_paramsStayIdentityOnly() throws Exception {
      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(ds, "suppliers-gbk.csv");

      assertEquals(Map.of("fileFolder", "suppliers-gbk.csv"), schema.params());
   }

   @Test
   void firstRowHeaderFalse_namesColumn0To4_andEchoesOptions() throws Exception {
      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(
         ds, "suppliers-gbk.csv", Map.of("firstRowHeader", "false"));

      assertEquals(List.of("Column0", "Column1", "Column2", "Column3", "Column4"), names(schema));
      assertEquals("false", schema.params().get("firstRowHeader"));
      assertFalse(schema.params().containsKey("encoding"));
   }

   @Test
   void explicitEncodingAndHeader_areEchoedAndRoundTripToAQueryThatReadsSixRows()
      throws Exception
   {
      Map<String, String> options = new LinkedHashMap<>();
      options.put("encoding", "GBK");
      options.put("firstRowHeader", "FALSE");

      TabularDatasetSchema schema =
         ServerFileCatalog.describeDataset(ds, "suppliers-gbk.csv", options);

      assertEquals("GBK", schema.params().get("encoding"));
      assertEquals("false", schema.params().get("firstRowHeader"));
      assertEquals("suppliers-gbk.csv", schema.params().get("fileFolder"));

      ServerFileQuery query = new ServerFileQuery();
      query.setDataSource(ds);
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(ServerFileQuery.class);
      TabularQuerySchema querySchema =
         new TabularSchemaExtractor().extract(query, ServerFileDataSource.TYPE);
      TabularQueryContractSupport.applyQueryContract(
         query, pmap, querySchema, new HashMap<>(schema.params()), ds.getName());

      assertEquals("GBK", query.getEncoding());
      assertFalse(query.isFirstRowHeader());

      XTableNode node = new ServerFileRuntime().runQuery(query, new VariableTable());
      List<String> companies = new ArrayList<>();

      while(node.next()) {
         companies.add(String.valueOf(node.getObject(1)));
      }

      assertEquals(6, companies.size(), companies.toString());
      assertEquals(COMPANY, companies.get(0));
   }

   @Test
   void dataReadUsesTheDetectedEncoding_notJustTheHeaderRead() throws Exception {
      // No options at all: the data read must agree with the header read.
      ServerFileQuery query = new ServerFileQuery();
      query.setDataSource(ds);
      query.setFileFolder(new File(root, "suppliers-gbk.csv"));
      query.setDelimiter(";");

      XTableNode node = new ServerFileRuntime().runQuery(query, new VariableTable());
      assertTrue(node.next());
      assertEquals("北京", String.valueOf(node.getObject(2)));
   }

   @Test
   void detectionIsCappedToTheStartOfTheFile() throws Exception {
      // ASCII past the cap, then GBK. An uncapped detector would reach the GBK bytes and say GBK;
      // the cap means only the ASCII start is looked at (undetected -> UTF8), and it must not read
      // the whole file.
      File big = new File(root, "big.csv");
      byte[] gbk = "S001;华东精密制造有限公司;上海;张伟;A\n".getBytes(Charset.forName("GBK"));

      try(FileOutputStream out = new FileOutputStream(big)) {
         byte[] line = "id;name;city\n1;abc;def\n".getBytes();

         for(int written = 0; written < ServerFileUtil.ENCODING_DETECT_BYTES * 4;
             written += line.length)
         {
            out.write(line);
         }

         out.write(gbk);
      }

      assertEquals("UTF8", ServerFileUtil.detectEncoding(big));
      assertEquals("GBK", ServerFileUtil.detectEncoding(new File(root, "suppliers-gbk.csv")));
   }

   @Test
   void missingOrEmptyFile_detectsUtf8() throws Exception {
      File empty = new File(root, "empty.csv");
      assertTrue(empty.createNewFile());

      assertEquals("UTF8", ServerFileUtil.detectEncoding(empty));
      assertEquals("UTF8", ServerFileUtil.detectEncoding(null));
   }

   @Test
   void utf8File_withDefaultCall_isStillReadAsUtf8() throws Exception {
      Files.writeString(new File(root, "u.csv").toPath(), "名称,城市\n华东,上海\n");

      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(ds, "u.csv");

      assertEquals(List.of("名称", "城市"), names(schema));
   }

   @Test
   void utf8WithBom_defaultCall_firstColumnHasNoBom() throws Exception {
      byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
      byte[] body = "id,名称\n1,华东\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
      byte[] all = new byte[bom.length + body.length];
      System.arraycopy(bom, 0, all, 0, bom.length);
      System.arraycopy(body, 0, all, bom.length, body.length);
      Files.write(new File(root, "bom.csv").toPath(), all);

      assertEquals(List.of("id", "名称"), names(ServerFileCatalog.describeDataset(ds, "bom.csv")));

      byte[] asciiBody = "id,name\n1,Ann\n".getBytes();
      byte[] ascii = new byte[bom.length + asciiBody.length];
      System.arraycopy(bom, 0, ascii, 0, bom.length);
      System.arraycopy(asciiBody, 0, ascii, bom.length, asciiBody.length);
      Files.write(new File(root, "bomascii.csv").toPath(), ascii);

      assertEquals(List.of("id", "name"),
                   names(ServerFileCatalog.describeDataset(ds, "bomascii.csv")));
   }

   @org.junit.jupiter.params.ParameterizedTest
   @org.junit.jupiter.params.provider.ValueSource(
      strings = {"UTF-8", "utf-8", "utf8", "Utf8", "UTF8"})
   void everyUtf8Spelling_stripsTheBom(String spelling) throws Exception {
      byte[] all = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'i', 'd', ',', 'n', '\n',
                               '1', ',', '2', '\n'};
      Files.write(new File(root, "bom3.csv").toPath(), all);

      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(
         ds, "bom3.csv", Map.of("encoding", spelling));

      assertEquals(List.of("id", "n"), names(schema));
   }

   @Test
   void explicitUtf8Spelling_alsoStripsTheBom() throws Exception {
      byte[] all = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'i', 'd', ',', 'n', '\n',
                               '1', ',', '2', '\n'};
      Files.write(new File(root, "bom2.csv").toPath(), all);

      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(
         ds, "bom2.csv", Map.of("encoding", "UTF-8"));

      assertEquals(List.of("id", "n"), names(schema));
   }

   @Test
   void plainAsciiAndUtf8WithoutBom_columnNamesUnchanged() throws Exception {
      Files.writeString(new File(root, "a.csv").toPath(), "id,name\n1,Ann\n");
      assertEquals(List.of("id", "name"), names(ServerFileCatalog.describeDataset(ds, "a.csv")));
   }

   @Test
   void illegalCharsetSyntax_isRefusedWithAFieldNamedMessage() {
      for(String bad : new String[] {"utf 8", "GBK (Chinese)"}) {
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> ServerFileCatalog.describeDataset(
               ds, "suppliers-gbk.csv", Map.of("encoding", bad)));
         assertTrue(e.getMessage().contains("encoding: unsupported value '" + bad + "'"),
                    e.getMessage());
         assertFalse(e.getMessage().contains("\n"));
      }
   }

   @Test
   void nonDefaultTextSuffix_usesTheSameDetection() throws Exception {
      Files.copy(new File(root, "suppliers-gbk.csv").toPath(), new File(root, "s.tbl").toPath());

      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(ds, "s.tbl");

      assertEquals(COMPANY, names(schema).get(1));
   }

   @Test
   void badOptions_areRefusedNamingTheField() {
      IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
         () -> ServerFileCatalog.describeDataset(
            ds, "suppliers-gbk.csv", Map.of("encoding", "NOT-A-CHARSET")));
      assertTrue(e1.getMessage().contains("encoding"));

      IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
         () -> ServerFileCatalog.describeDataset(
            ds, "suppliers-gbk.csv", Map.of("firstRowHeader", "maybe")));
      assertTrue(e2.getMessage().contains("firstRowHeader"));

      IllegalArgumentException e3 = assertThrows(IllegalArgumentException.class,
         () -> ServerFileCatalog.describeDataset(
            ds, "suppliers-gbk.csv", Map.of("delimiter", ";")));
      assertTrue(e3.getMessage().contains("delimiter"));
   }

   @Test
   void workbook_ignoresEncoding_butHonoursFirstRowHeader() throws Exception {
      try(XSSFWorkbook wb = new XSSFWorkbook()) {
         Sheet sheet = wb.createSheet("Sheet1");
         Row r0 = sheet.createRow(0);
         r0.createCell(0).setCellValue("a");
         r0.createCell(1).setCellValue("b");
         Row r1 = sheet.createRow(1);
         r1.createCell(0).setCellValue("x");
         r1.createCell(1).setCellValue("y");

         try(FileOutputStream out = new FileOutputStream(new File(root, "w.xlsx"))) {
            wb.write(out);
         }
      }

      Map<String, String> options = new LinkedHashMap<>();
      options.put("encoding", "GBK");
      options.put("firstRowHeader", "false");
      TabularDatasetSchema schema = ServerFileCatalog.describeDataset(ds, "w.xlsx", options);

      assertEquals(List.of("Column0", "Column1"), names(schema));
      assertFalse(schema.params().containsKey("encoding"));
      assertEquals("false", schema.params().get("firstRowHeader"));
   }

   private static List<String> names(TabularDatasetSchema schema) {
      return schema.columns().stream().map(TabularColumn::name).collect(Collectors.toList());
   }
}
