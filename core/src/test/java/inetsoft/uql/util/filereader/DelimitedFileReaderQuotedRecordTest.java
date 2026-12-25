/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.XTableNode;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A quoted value in a delimited text file may hold a line break whatever the delimiter, so a
 * record is not cut at that line break. The expected rows are written from the file layout, not
 * from running the reader.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DelimitedFileReaderQuotedRecordTest {
   private static String file(String delimiter, String... lines) {
      return String.join("\r\n", lines).replace("~", delimiter) + "\r\n";
   }

   private static List<String> read(String content, String delimiter, boolean removeQuote)
      throws Exception
   {
      TextOutput output = new TextOutput();
      XTableNode table = new DelimitedFileReader().read(
         new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), "UTF8", null,
         output, -1, 3, true, delimiter, removeQuote);
      List<String> rows = new ArrayList<>();

      while(table.next()) {
         rows.add(table.getObject(0) + "|" + table.getObject(1) + "|" + table.getObject(2));
      }

      return rows;
   }

   /** The record with a quoted line break is one row, for tab, semicolon, pipe and a custom delimiter. */
   @ParameterizedTest
   @ValueSource(strings = { "\t", ";", "|", "::" })
   void quotedLineBreakKeepsRecordInOneRowForEveryDelimiter(String delimiter) throws Exception {
      String content = file(delimiter, "id~c~n", "M-1~A~1", "M-3~\"two", "lines\"~3", "M-4~D~4");

      for(boolean removeQuote : new boolean[] { true, false }) {
         List<String> rows = read(content, delimiter, removeQuote);

         assertEquals(3, rows.size(), "removeQuote=" + removeQuote + " rows=" + rows);
         assertEquals("M-1|A|1", rows.get(0));
         assertEquals("M-4|D|4", rows.get(2));
         // the joined value keeps a real line feed; the cell after it is not lost
         assertTrue(rows.get(1).startsWith("M-3|"), rows.get(1));
         assertTrue(rows.get(1).endsWith("|3"), rows.get(1));
         assertTrue(rows.get(1).contains("two\nlines"), rows.get(1));
      }
   }

   /** Positive control: the same content with a comma delimiter is one row per record. */
   @Test
   void commaDelimiterIsUnchanged() throws Exception {
      List<String> rows =
         read(file(",", "id~c~n", "M-1~A~1", "M-3~\"two", "lines\"~3", "M-4~D~4"), ",", true);

      assertEquals(3, rows.size(), rows.toString());
      assertEquals("M-4|D|4", rows.get(2));
      assertTrue(rows.get(1).endsWith("|3"), rows.get(1));
   }

   /** A line break inside a quoted comma value stays a line feed, it is not the text {@code \n}. */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void commaQuotedLineBreakStaysALineFeed(boolean removeQuote) throws Exception {
      List<String> rows =
         read(file(",", "id~c~n", "M-1~\"two", "lines\"~1"), ",", removeQuote);
      String quote = removeQuote ? "" : "\"";

      assertEquals(List.of("M-1|" + quote + "two\nlines" + quote + "|1"), rows);
   }

   /** Only the real line break becomes a line feed, a typed {@code \n} or {@code \\n} is kept. */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void commaQuotedValueKeepsTypedEscapesBesideALineBreak(boolean removeQuote) throws Exception {
      List<String> rows =
         read(file(",", "id~c~n", "M-1~\"a", "b\\nc\\\\nd\"~1"), ",", removeQuote);
      String quote = removeQuote ? "" : "\"";

      assertEquals(List.of("M-1|" + quote + "a\nb\\nc\\\\nd" + quote + "|1"), rows);
   }

   /** Controls: a comma record without a line break reads its escapes as before. */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void commaRecordWithoutLineBreakKeepsEscapes(boolean removeQuote) throws Exception {
      List<String> rows = read(
         file(",", "id~c~n", "M-1~\"C:\\new\"~1", "M-2~\"v\"\\n~2", "M-3~C:\\new~3"),
         ",", removeQuote);
      String quote = removeQuote ? "" : "\"";

      // an unquoted value loses the \n, which is not changed by the handling of quoted values
      assertEquals(List.of("M-1|" + quote + "C:\\new" + quote + "|1",
                           "M-2|" + quote + "v" + quote + "|2",
                           "M-3|C:ew|3"), rows);
   }

   /** A quoted comma header cell keeps its line break too. */
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void commaQuotedHeaderLineBreakStaysALineFeed(boolean removeQuote) throws Exception {
      TextOutput output = new TextOutput();
      XTableNode table = new DelimitedFileReader().read(
         new ByteArrayInputStream(file(",", "id~\"my", "col\"~n", "M-1~x~1")
                                     .getBytes(StandardCharsets.UTF_8)),
         "UTF8", null, output, -1, 3, true, ",", removeQuote);
      String quote = removeQuote ? "" : "\"";

      assertEquals(quote + "my\ncol" + quote, table.getName(1));
   }

   /** Control: a quote inside an unquoted value does not open a quoted value. */
   @ParameterizedTest
   @ValueSource(strings = { "\t", ";" })
   void strayQuoteInUnquotedValueDoesNotJoinLines(String delimiter) throws Exception {
      List<String> rows = read(
         file(delimiter, "id~c~n", "M-1~5\" tall~1", "M-2~B~2", "M-3~C~3"), delimiter, true);

      assertEquals(3, rows.size(), rows.toString());
      assertEquals("M-1|5\" tall|1", rows.get(0));
      assertEquals("M-3|C|3", rows.get(2));
   }

   /** A doubled quote inside a quoted value is an escaped quote, not the end of the value. */
   @Test
   void doubledQuoteInsideQuotedValueDoesNotEndIt() throws Exception {
      List<String> rows = read(
         file("\t", "id~c~n", "M-1~\"say \"\"hi\"\"", "now\"~1", "M-2~B~2"), "\t", true);

      assertEquals(2, rows.size(), rows.toString());
      assertEquals("M-2|B|2", rows.get(1));
      assertTrue(rows.get(0).endsWith("|1"), rows.get(0));
   }

   /** The header peek reads the same record the body does, so the column types come from the full row. */
   @Test
   void headerPeekJoinsQuotedLineBreakForTab() throws Exception {
      String content = file("\t", "id~c~n", "M-3~\"two", "lines\"~3");
      TextOutput output = new TextOutput();
      DelimitedFileInfo info = new DelimitedFileInfo();
      info.setDelimiter("\t");
      output.setHeaderInfo(info);
      output.setBodyInfo(info);

      XTypeNode meta = new DelimitedFileReader().importHeader(
         new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), "UTF8", output,
         false, true);

      assertEquals(3, meta.getChildCount());
      assertEquals(XSchema.INTEGER, ((XTypeNode) meta.getChild(2)).getType());
   }

   /** The header itself may hold a quoted line break. */
   @Test
   void headerRecordWithQuotedLineBreakIsOneRecord() throws Exception {
      String content = file("\t", "id~\"my", "col\"~n", "M-3~x~3");
      TextOutput output = new TextOutput();
      DelimitedFileInfo info = new DelimitedFileInfo();
      info.setDelimiter("\t");
      output.setHeaderInfo(info);
      output.setBodyInfo(info);

      XTypeNode meta = new DelimitedFileReader().importHeader(
         new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), "UTF8", output,
         false, true);

      assertEquals(3, meta.getChildCount());
      assertEquals(XSchema.INTEGER, ((XTypeNode) meta.getChild(2)).getType());
   }

   @Test
   void recordReaderEdgeCases() throws Exception {
      // an unterminated quote takes the rest of the input as one record
      BufferedReader open = new BufferedReader(new StringReader("a\t\"b\nc\nd\n"));
      assertEquals("a\t\"b\nc\nd", TextUtil.readDelimitedRecord(open, "\t"));
      assertNull(TextUtil.readDelimitedRecord(open, "\t"));

      // an empty line is its own record and a missing delimiter reads physical lines
      BufferedReader plain = new BufferedReader(new StringReader("\n\"x\ny\n"));
      assertEquals("", TextUtil.readDelimitedRecord(plain, "\t"));
      assertEquals("\"x", TextUtil.readDelimitedRecord(plain, null));
   }
}
