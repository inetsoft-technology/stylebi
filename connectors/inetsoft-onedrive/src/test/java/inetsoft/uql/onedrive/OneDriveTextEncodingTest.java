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
package inetsoft.uql.onedrive;

import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.util.ConfigurationContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

/**
 * A text file with no explicit encoding is described and read with the encoding detected from the
 * downloaded file (the Composer dialog does the same through {@code getEncodingTypes}), not with a
 * fixed UTF-8. {@code getFile()} is stubbed with the file bytes, so no Graph client is involved.
 */
@Tag("core")
class OneDriveTextEncodingTest {
   @BeforeAll
   static void installContext() {
      previous = OneDriveTestSupport.installMockContext();
   }

   @AfterAll
   static void clearContext() {
      OneDriveTestSupport.clearContext(previous);
   }

   private static final String HEADER = "供应商编号,供应商名称,城市,联系人\n";
   private static final String ROWS = "S001,北京华通贸易有限公司,北京,张伟\n" +
      "S002,上海联创供应链有限公司,上海,李娜\n" + "S003,广州粤海物流有限公司,广州,王芳\n";
   private static final String[] NAMES = {"供应商编号", "供应商名称", "城市", "联系人"};

   @Test
   void unsetEncodingDescribesGbkFile() {
      OneDriveQuery query = query(bytes(HEADER + ROWS, "GBK"), null);
      assertArrayEquals(NAMES, names(OneDriveFileUtil.getColumnDefinition(query)));
      assertEquals("GBK", query.resolveEncoding());
   }

   @Test
   void explicitEncodingWins() {
      OneDriveQuery query = query(bytes(HEADER + ROWS, "GBK"), "GBK");
      assertArrayEquals(NAMES, names(OneDriveFileUtil.getColumnDefinition(query)));
      assertEquals("GBK", query.resolveEncoding());
   }

   @Test
   void utf8FileIsUnchanged() {
      OneDriveQuery query = query(bytes(HEADER + ROWS, "UTF-8"), null);
      assertArrayEquals(NAMES, names(OneDriveFileUtil.getColumnDefinition(query)));
      assertEquals("UTF8", query.resolveEncoding());
   }

   @Test
   void utf8BomIsStrippedFromFirstHeader() {
      byte[] body = bytes(HEADER + ROWS, "UTF-8");
      byte[] bom = new byte[body.length + 3];
      bom[0] = (byte) 0xEF;
      bom[1] = (byte) 0xBB;
      bom[2] = (byte) 0xBF;
      System.arraycopy(body, 0, bom, 3, body.length);
      OneDriveQuery query = query(bom, null);
      assertArrayEquals(NAMES, names(OneDriveFileUtil.getColumnDefinition(query)));
      assertEquals("UTF8", query.resolveEncoding());
   }

   @Test
   void asciiFileIsUtf8() {
      OneDriveQuery query = query("id,name\n1,a\n2,b\n".getBytes(StandardCharsets.US_ASCII), null);
      assertArrayEquals(new String[] {"id", "name"},
                        names(OneDriveFileUtil.getColumnDefinition(query)));
      assertEquals("UTF8", query.resolveEncoding());
   }

   @Test
   void detectionFollowsTheDownloadedFile() {
      OneDriveQuery query = query(bytes(HEADER + ROWS, "GBK"), null);
      OneDriveFileUtil.getColumnDefinition(query);
      assertEquals("GBK", query.resolveEncoding());

      // a re-download of different content is detected again, not served from the cache
      byte[] utf8 = bytes(HEADER + ROWS, "UTF-8");
      doAnswer(invocation -> new ByteArrayInputStream(utf8)).when(query).getFile();
      query.loadFile();
      assertEquals("UTF8", query.resolveEncoding());
   }

   private static OneDriveQuery query(byte[] content, String encoding) {
      OneDriveQuery query = spy(new OneDriveQuery());
      query.setDataSource(OneDriveTestSupport.fakeDataSource("OneDrive Test"));
      query.setName("OneDrive Test Query");
      query.setPath("Test/encoding.csv");

      if(encoding != null) {
         query.setEncoding(encoding);
      }

      doAnswer(invocation -> new ByteArrayInputStream(content)).when(query).getFile();
      return query;
   }

   private static byte[] bytes(String text, String charset) {
      return text.getBytes(Charset.forName(charset));
   }

   private static String[] names(ColumnDefinition[] columns) {
      assertNotNull(columns);
      String[] names = new String[columns.length];

      for(int i = 0; i < names.length; i++) {
         names[i] = columns[i].getName();
      }

      return names;
   }

   private static ConfigurationContext previous;
}
