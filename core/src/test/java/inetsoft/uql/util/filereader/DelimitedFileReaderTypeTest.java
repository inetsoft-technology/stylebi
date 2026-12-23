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
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83223, #83253: the column types of a delimited text file loaded by the OneDrive and
 * Server File connectors are merged from the rows of the file, not taken from the first data
 * row. The files are read the way {@code OneDriveFileUtil.getTextHeader} reads them.
 * The ISO 'T', offset and zone-name formats come from {@link TextUtil#getType} (Bug #83226);
 * the cases here check how a column of them is merged over several rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DelimitedFileReaderTypeTest {
   // ---- #83223: an empty first cell ----

   private static final String NOTES =
      "OrderId,Amount,Note\n" +
      "O-1001,10.5,\n" +
      "O-1002,20,\"Gift wrap, red\"\n" +
      "O-1003,30,\n" +
      "O-1007,40,Return\n";

   @ParameterizedTest(name = "csv={0} removeQuote={1}")
   @CsvSource({ "true, true", "true, false", "false, true", "false, false" })
   void emptyFirstCellOfATextColumnIsAString(boolean csv, boolean removeQuote) throws Exception {
      XTypeNode header = read(NOTES, csv, true, removeQuote, DelimitedFileReader.TYPE_ROWS);

      assertType(header, "OrderId", XSchema.STRING);
      assertType(header, "Amount", XSchema.DOUBLE);
      assertType(header, "Note", XSchema.STRING);
   }

   @Test
   void quotedEmptyAndBlankFirstCellsGiveNoType() throws Exception {
      String quoted = "OrderId,Note\nO-1001,\"\"\nO-1007,Return\n";
      String blank = "OrderId,Note\nO-1001,   \nO-1007,Return\n";

      assertType(read(quoted, true, true, true, DelimitedFileReader.TYPE_ROWS), "Note",
                 XSchema.STRING);
      assertType(read(blank, true, true, true, DelimitedFileReader.TYPE_ROWS), "Note",
                 XSchema.STRING);
   }

   @Test
   void emptyFirstCellWithoutAHeaderRow() throws Exception {
      String text = "O-1001,,10\nO-1002,\"Gift wrap, red\",20\nO-1007,Return,30\n";
      XTypeNode header = read(text, true, false, true, DelimitedFileReader.TYPE_ROWS);

      assertEquals(3, header.getChildCount());
      assertType(header, 0, XSchema.STRING);
      assertType(header, 1, XSchema.STRING);
      assertType(header, 2, XSchema.INTEGER);
   }

   // ---- #83253: a whole number before a decimal or a text value ----

   @ParameterizedTest(name = "csv={0}")
   @CsvSource({ "true", "false" })
   void laterDecimalMakesADoubleColumn(boolean csv) throws Exception {
      String budget = "Department,Owner,Jan,Feb,Mar,Apr\n" +
         "Marketing,Li,12000,15000,9500,11000\n" +
         "Operations,Zhao,8000,8500.5,9000,8000\n";
      XTypeNode header = read(budget, csv, true, true, DelimitedFileReader.TYPE_ROWS);

      assertType(header, "Department", XSchema.STRING);
      assertType(header, "Jan", XSchema.INTEGER);
      assertType(header, "Feb", XSchema.DOUBLE);
      assertType(header, "Mar", XSchema.INTEGER);
      assertType(header, "Apr", XSchema.INTEGER);
   }

   @ParameterizedTest(name = "csv={0}")
   @CsvSource({ "true", "false" })
   void laterTextMakesAStringColumn(boolean csv) throws Exception {
      String orders = "OrderId,ShipDays\n1,3\n2,5\n3,TBD\n4,2\n";
      XTypeNode header = read(orders, csv, true, true, DelimitedFileReader.TYPE_ROWS);

      assertType(header, "OrderId", XSchema.INTEGER);
      assertType(header, "ShipDays", XSchema.STRING);
   }

   @Test
   void laterTextWithoutAHeaderRow() throws Exception {
      XTypeNode header = read("1,3\n2,TBD\n", true, false, true, DelimitedFileReader.TYPE_ROWS);

      assertType(header, 0, XSchema.INTEGER);
      assertType(header, 1, XSchema.STRING);
   }

   // ---- numbers ----

   // ~ is an empty value
   @ParameterizedTest(name = "{0} -> {1}")
   @CsvSource(delimiter = '|', value = {
      // an empty first cell must not decide: 3.5 would be truncated as an integer
      "~,20,3.5 | double",
      "~,20,30 | integer",
      "~,~,~ | string",
      "0.5,2.5e3,1e-05,Infinity,-Infinity,1E+10 | double",
      "12,1E+3 | double",
      "12,7d | string",
      "12,0x1p3 | string",
      "299.99,$24.99 | string",
      "$24.99,$5 | double",
      "12,N/A | string",
      "1.5,- | string",
   })
   void numberColumns(String values, String type) throws Exception {
      StringBuilder text = new StringBuilder("Id,Value\n");
      int row = 0;

      for(String value : values.split(",", -1)) {
         text.append("r").append(row++).append(',').append(value.replace("~", "")).append('\n');
      }

      assertType(read(text.toString(), true, true, true, DelimitedFileReader.TYPE_ROWS),
                 "Value", type);
   }

   @Test
   void shortRowsGiveNoType() throws Exception {
      XTypeNode header = read("A,B,C\n1\n2,x\n3,y,4\n", true, true, true,
                              DelimitedFileReader.TYPE_ROWS);

      assertType(header, "A", XSchema.INTEGER);
      assertType(header, "B", XSchema.STRING);
      assertType(header, "C", XSchema.INTEGER);
   }

   @Test
   void headerOnlyFileIsAllStrings() throws Exception {
      XTypeNode header = read("A,B\n", true, true, true, DelimitedFileReader.TYPE_ROWS);

      assertEquals(2, header.getChildCount());
      assertType(header, "A", XSchema.STRING);
      assertType(header, "B", XSchema.STRING);
   }

   // ---- dates and times ----

   @ParameterizedTest(name = "{0} -> {1} {2}")
   @CsvSource(delimiter = '|', value = {
      "9:00,14:30 | time | H:mm",
      "9:05 PM,10:15 AM | time | h:mm a",
      "2026-02-05,2026-02-06 14:30:00 | timeInstant | yyyy-MM-dd HH:mm:ss",
      "2026-02-05 14:30:00,2026-02-06 | timeInstant | yyyy-MM-dd HH:mm:ss",
      "2026-02-05 14:30:00,2026-02-06 14:30:00.123 | timeInstant | yyyy-MM-dd HH:mm:ss.SSS",
      "2026-02-05,02/06/2026 | date | yyyy-MM-dd",
      // the format that extends the first value's format is kept
      "2026-02-05,02/06/2026,2026-02-07 14:30:00 | timeInstant | yyyy-MM-dd HH:mm:ss",
      // one-digit and two-digit fields parse the same values
      "2026-2-5,2026-12-15 | date | yyyy-M-d",
      // two-digit years are not a prefix of four-digit years
      "1/5/26,1/6/2026 | date | M/d/yy",
      "2026-02-05,~,2026-02-07 | date | yyyy-MM-dd",
   })
   void dateColumns(String values, String type, String format) throws Exception {
      StringBuilder text = new StringBuilder("Id;When\n");
      int row = 0;

      for(String value : values.split(",", -1)) {
         text.append("r").append(row++).append(';').append(value.replace("~", "")).append('\n');
      }

      XTypeNode header = read(text.toString(), false, true, true, ";",
                              DelimitedFileReader.TYPE_ROWS);
      XTypeNode col = child(header, "When");

      assertEquals(type, col.getType());
      assertEquals(format, col.getFormat());
   }

   @ParameterizedTest(name = "{0}")
   @CsvSource(delimiter = '|', value = {
      "2026-02-05,12",
      "12,2026-02-05",
      "9:00,2026-02-05",
      "2026-02-05,Return",
   })
   void mixedDateColumnsAreStrings(String values) throws Exception {
      StringBuilder text = new StringBuilder("Id;When\n");
      int row = 0;

      for(String value : values.split(",", -1)) {
         text.append("r").append(row++).append(';').append(value.replace("~", "")).append('\n');
      }

      XTypeNode col = child(read(text.toString(), false, true, true, ";",
                                 DelimitedFileReader.TYPE_ROWS), "When");

      assertEquals(XSchema.STRING, col.getType());
      assertNull(col.getFormat());
   }

   // ---- ISO date-times, offsets and zone names (#83226) merged over several rows ----

   @Test
   void isoOffsetColumnWithAnEmptyCell() throws Exception {
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXXX",
                       "", "2026-02-05T14:30:00+01:00", "2026-02-06T09:00:00Z");
   }

   @Test
   void isoOffsetExtendsAPlainDate() throws Exception {
      // the date-only format is a prefix of the ISO format, either order
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXXX",
                       "2026-02-05", "2026-02-06T09:00:00+01:00");
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXXX",
                       "2026-02-06T09:00:00+01:00", "2026-02-05");
      // an offset extends the same time without one
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                       "2026-02-05T14:30:00", "2026-02-06T09:00:00.123+01:00");
   }

   @Test
   void differentOffsetWidthsKeepTheFirstFormat() throws Exception {
      // XX (+0100) is not a prefix of XXX (+01:00): the first one is kept, the other rows are
      // read by the fallback at run time
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXX",
                       "2026-02-05T14:30:00+0100", "2026-02-06T09:00:00+01:00");
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXXX",
                       "2026-02-06T09:00:00+01:00", "2026-02-05T14:30:00+0100");
   }

   @Test
   void zoneNameExtendsTheSameTime() throws Exception {
      assertDateColumn(XSchema.TIME_INSTANT, "yyyy-MM-dd HH:mm z",
                       "2026-02-05 14:30", "2026-02-05 14:30 PST", "2026-02-06 09:00 CET");
   }

   @Test
   void isoDateTimeMixedWithANumberIsAString() throws Exception {
      assertDateColumn(XSchema.STRING, null, "2026-02-05T14:30:00+01:00", "12");
   }

   private static void assertDateColumn(String type, String format, String... values)
      throws Exception
   {
      StringBuilder text = new StringBuilder("Id;When\n");

      for(int i = 0; i < values.length; i++) {
         text.append("r").append(i).append(';').append(values[i]).append('\n');
      }

      XTypeNode col = child(read(text.toString(), false, true, true, ";",
                                 DelimitedFileReader.TYPE_ROWS), "When");

      assertEquals(type, col.getType(), String.join(" | ", values));
      assertEquals(format, col.getFormat(), String.join(" | ", values));
   }

   // ---- the window ----

   @Test
   void typesComeFromAtMostTypeRowsRows() throws Exception {
      String text = "A\n1\n2\n3\n4.5\n";

      assertType(read(text, true, true, true, 3), "A", XSchema.INTEGER);
      assertType(read(text, true, true, true, 4), "A", XSchema.DOUBLE);
      // without a header row the first line is the first data row
      assertType(read("1\n2\n3\n4.5\n", true, false, true, 3), 0, XSchema.INTEGER);
      assertType(read("1\n2\n3\n4.5\n", true, false, true, 4), 0, XSchema.DOUBLE);
   }

   @Test
   void valueAfterTheTypeRowsWindowIsNotRead() throws Exception {
      StringBuilder text = new StringBuilder("A,B\n");

      for(int i = 0; i < DelimitedFileReader.TYPE_ROWS; i++) {
         text.append(i).append(",x\n");
      }

      text.append("0.5,x\n");
      XTypeNode header = read(text.toString(), true, true, true, DelimitedFileReader.TYPE_ROWS);

      assertType(header, "A", XSchema.INTEGER);
      assertType(header, "B", XSchema.STRING);
   }

   @Test
   void fiveArgumentImportHeaderReadsOneRow() throws Exception {
      TextOutput output = output(true, true, ",");
      XTypeNode header = new DelimitedFileReader().importHeader(
         stream("A,B\n1,\n2.5,x\n"), "UTF8", output, true, false);

      assertType(header, "A", XSchema.INTEGER);
      // an empty cell is no evidence, even with one row
      assertType(header, "B", XSchema.STRING);
   }

   // ---- helpers ----

   private static XTypeNode read(String text, boolean csv, boolean firstRowHeader,
                                 boolean removeQuote, int typeRows) throws Exception
   {
      return read(text, csv, firstRowHeader, removeQuote, ",", typeRows);
   }

   private static XTypeNode read(String text, boolean csv, boolean firstRowHeader,
                                 boolean removeQuote, String delimiter, int typeRows)
      throws Exception
   {
      TextOutput output = output(firstRowHeader, removeQuote, delimiter);
      return new DelimitedFileReader().importHeader(stream(text), "UTF8", output, csv, !csv,
                                                    typeRows);
   }

   // the same set-up as OneDriveFileUtil/ServerFileUtil.getTextHeader
   private static TextOutput output(boolean firstRowHeader, boolean removeQuote,
                                    String delimiter)
   {
      TextOutput output = new TextOutput();

      if(firstRowHeader) {
         DelimitedFileInfo headerInfo = new DelimitedFileInfo();
         headerInfo.setDelimiter(delimiter);
         headerInfo.setRemoveQuotation(removeQuote);
         output.setHeaderInfo(headerInfo);
      }

      DelimitedFileInfo bodyInfo = new DelimitedFileInfo();
      bodyInfo.setDelimiter(delimiter);
      bodyInfo.setRemoveQuotation(removeQuote);
      output.setBodyInfo(bodyInfo);
      return output;
   }

   private static ByteArrayInputStream stream(String text) {
      return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
   }

   private static XTypeNode child(XTypeNode header, String name) {
      for(int i = 0; i < header.getChildCount(); i++) {
         if(name.equals(header.getChild(i).getName())) {
            return (XTypeNode) header.getChild(i);
         }
      }

      fail("No column " + name);
      return null;
   }

   private static void assertType(XTypeNode header, String name, String type) {
      assertEquals(type, child(header, name).getType(), name);
   }

   private static void assertType(XTypeNode header, int index, String type) {
      assertEquals(type, ((XTypeNode) header.getChild(index)).getType(), "column " + index);
   }
}
