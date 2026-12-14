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
import inetsoft.uql.XTableNode;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.text.TextOutput;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83226: a delimited text file whose date-time column is in ISO 8601 form, read the way the
 * OneDrive and ServerFile connectors read it: the column type and format come from
 * {@link DelimitedFileReader#importHeader}, the rows are converted by {@link XSelection} with that
 * format and then by {@link Tool#getData(String, Object)}. Date parsing needs a Spring context
 * (without one, {@code Tool.getData} gives midnight for these values), and the JVM zone is not UTC
 * so a lost offset shows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IsoDateTimeTypingTest {
   @BeforeEach
   void setZone() {
      zone = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
   }

   @AfterEach
   void restoreZone() {
      TimeZone.setDefault(zone);
   }

   // the reported file
   @Test
   void isoDateTimeWithOffsetKeepsItsTime() throws Exception {
      Column col = read("""
         OrderId;ShippedAt;Amount
         E-201;2026-02-05T14:30:00+01:00;10
         E-202;2026-02-06T09:00:00+01:00;20
         """, 1);

      assertEquals(XSchema.TIME_INSTANT, col.type);
      assertEquals("yyyy-MM-dd'T'HH:mm:ssXXX", col.format);
      assertInstant("2026-02-05T13:30:00Z", col.values.get(0));
      assertInstant("2026-02-06T08:00:00Z", col.values.get(1));
   }

   @Test
   void isoDateTimeShapesKeepTheirTime() throws Exception {
      assertInstant("2026-02-05T13:30:00.123Z",
                    readOne("2026-02-05T14:30:00.123+01:00", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX"));
      assertInstant("2026-02-05T14:30:00Z",
                    readOne("2026-02-05T14:30:00Z", "yyyy-MM-dd'T'HH:mm:ssXXX"));
      assertInstant("2026-02-05T13:30:00Z",
                    readOne("2026-02-05T14:30:00+0100", "yyyy-MM-dd'T'HH:mm:ssXX"));
      assertInstant("2026-02-05T13:30:00Z",
                    readOne("2026-02-05 14:30:00+01:00", "yyyy-MM-dd HH:mm:ssXXX"));
      assertInstant("2026-02-05T14:30:00Z",
                    readOne("2026-02-05 14:30:00Z", "yyyy-MM-dd HH:mm:ssXXX"));
      // no zone: the local time is kept (it used to be midnight)
      assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30),
                  readOne("2026-02-05T14:30:00", "yyyy-MM-dd'T'HH:mm:ss"));
      assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30),
                  readOne("2026-02-05T14:30", "yyyy-MM-dd'T'HH:mm"));
   }

   @Test
   void zoneNamesAreApplied() throws Exception {
      Column col = read("""
         Id;At
         1;2026-02-05 14:30 PST
         2;2026-02-05 14:30 CET
         3;2026-02-05 14:30 UTC
         4;2026-02-05 14:30 GMT+01:00
         5;2026-02-05 14:30 CEST
         """, 1);

      assertEquals(XSchema.TIME_INSTANT, col.type);
      assertEquals("yyyy-MM-dd HH:mm z", col.format);
      assertInstant("2026-02-05T22:30:00Z", col.values.get(0));
      assertInstant("2026-02-05T13:30:00Z", col.values.get(1));
      assertInstant("2026-02-05T14:30:00Z", col.values.get(2));
      assertInstant("2026-02-05T13:30:00Z", col.values.get(3));
      assertInstant("2026-02-05T12:30:00Z", col.values.get(4));

      assertInstant("2026-02-05T19:30:00Z",
                    readOne("2026-02-05 2:30 PM EST", "yyyy-MM-dd h:mm a z"));
      assertInstant("2026-02-05T14:30:00Z",
                    readOne("2026-02-05T14:30:00 UTC", "yyyy-MM-dd'T'HH:mm:ss z"));
   }

   // more than 10 rows that the column format can't read make XSelection switch to DateTime.parse
   // for the rest of the column; the ISO rows after the switch still keep their time and offset
   @Test
   void rowsAfterTheParserSwitchKeepTheirTime() throws Exception {
      StringBuilder file = new StringBuilder("Id;At\n1;2026-02-05T14:30:00+01:00\n");

      for(int i = 0; i < 12; i++) {
         file.append("d").append(i).append(";2026-02-").append(10 + i).append('\n');
      }

      file.append("2;2026-02-05T14:30:00+01:00\n");
      file.append("3;2026-02-06T09:00:00Z\n");
      file.append("4;2026-02-07T10:15:00.250-05:00\n");
      Column col = read(file.toString(), 1);

      assertEquals(XSchema.TIME_INSTANT, col.type);
      assertEquals("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", col.format);
      assertEquals(16, col.values.size());
      assertInstant("2026-02-05T13:30:00Z", col.values.get(0));

      for(int i = 1; i <= 12; i++) {
         assertInstanceOf(Date.class, col.values.get(i), "date-only row " + i);
      }

      assertInstant("2026-02-05T13:30:00Z", col.values.get(13));
      assertInstant("2026-02-06T09:00:00Z", col.values.get(14));
      assertInstant("2026-02-07T15:15:00.250Z", col.values.get(15));
   }

   // Bug #83918: a fraction of 1-9 digits is a decimal, kept to milliseconds (extra digits are cut)
   @ParameterizedTest(name = "{0} digits, {1}")
   @MethodSource("fractionCases")
   void fractionOfAnyWidthKeepsTheTime(int digits, String suffix) throws Exception {
      String fraction = "123456789".substring(0, digits);
      String value = "2026-02-05T14:30:00." + fraction + suffix;
      String millis = (fraction + "000").substring(0, 3);
      String format = "yyyy-MM-dd'T'HH:mm:ss.SSS" + (suffix.isEmpty() ? "" : "XXX");
      Object parsed = readOne(value, format);

      if(suffix.isEmpty()) {
         assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30, 0, Integer.parseInt(millis) * 1_000_000),
                     parsed);
      }
      else {
         String hour = "Z".equals(suffix) ? "14" : "13";
         assertInstant("2026-02-05T" + hour + ":30:00." + millis + "Z", parsed);
      }
   }

   static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> fractionCases() {
      List<org.junit.jupiter.params.provider.Arguments> list = new ArrayList<>();

      for(int digits : new int[] { 1, 2, 3, 4, 6, 9 }) {
         for(String suffix : new String[] { "Z", "+01:00", "" }) {
            list.add(org.junit.jupiter.params.provider.Arguments.of(digits, suffix));
         }
      }

      return list.stream();
   }

   @Test
   void fractionsOfDifferentWidthsInOneColumn() throws Exception {
      Column col = read("Id;At\n1;2026-02-05T14:30:00.123Z\n2;2026-02-05T14:30:00.123456Z\n", 1);
      assertEquals(XSchema.TIME_INSTANT, col.type);
      assertEquals("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", col.format);
      assertInstant("2026-02-05T14:30:00.123Z", col.values.get(0));
      assertInstant("2026-02-05T14:30:00.123Z", col.values.get(1));

      col = read("Id;At\n1;2026-02-05T14:30:00.5Z\n2;2026-02-05T14:30:00.123456789+01:00\n", 1);
      assertInstant("2026-02-05T14:30:00.500Z", col.values.get(0));
      assertInstant("2026-02-05T13:30:00.123Z", col.values.get(1));
   }

   // whole-second rows of a fractional column are read, whichever comes first
   @Test
   void rowsWithoutAFractionInAFractionalColumn() throws Exception {
      Column col = read("Id;At\n1;2026-02-05 14:30:00\n2;2026-02-06 14:30:00.123456\n", 1);
      assertEquals("yyyy-MM-dd HH:mm:ss.SSS", col.format);
      assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30), col.values.get(0));
      assertLocal(LocalDateTime.of(2026, 2, 6, 14, 30, 0, 123_000_000), col.values.get(1));

      col = read("Id;At\n1;2026-02-06 14:30:00.123456\n2;2026-02-05 14:30:00\n", 1);
      assertLocal(LocalDateTime.of(2026, 2, 6, 14, 30, 0, 123_000_000), col.values.get(0));
      assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30), col.values.get(1));
   }

   // Python isoformat() leaves the fraction out when it is zero, so the first row has none
   @Test
   void zoneColumnWhoseFirstRowHasNoFraction() throws Exception {
      for(String order : new String[] { "1;2026-02-05T14:30:00Z\n2;2026-02-05T14:30:00.123456Z\n",
                                        "1;2026-02-05T14:30:00.123456Z\n2;2026-02-05T14:30:00Z\n" })
      {
         Column col = read("Id;At\n" + order, 1);
         assertEquals(XSchema.TIME_INSTANT, col.type);
         assertEquals("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", col.format);
         assertEquals(2, col.values.size());

         for(Object value : col.values) {
            Date date = assertInstanceOf(Date.class, value);
            long millis = date.getTime() % 1000;
            assertTrue(millis == 0 || millis == 123);
            assertEquals(Instant.parse("2026-02-05T14:30:00Z").getEpochSecond(),
                         Math.floorDiv(date.getTime(), 1000));
         }
      }
   }

   // a fraction directly after the minutes is not read as seconds (it would be 2 minutes off)
   @Test
   void fractionAfterMinutesIsNotSeconds() throws Exception {
      Column col = read("Id;At\n1;2026-02-05T14:30.123456Z\n", 1);
      assertEquals(XSchema.DATE, col.type);
      assertEquals("yyyy-MM-dd", col.format);
      col = read("Id;At\n1;5:30.123456\n", 1);
      assertEquals(XSchema.STRING, col.type);
   }

   private Object readOne(String value, String expectedFormat) throws Exception {
      Column col = read("Id;At\n1;" + value + "\n", 1);
      assertEquals(XSchema.TIME_INSTANT, col.type, value);
      assertEquals(expectedFormat, col.format, value);
      assertEquals(1, col.values.size(), value);
      return col.values.get(0);
   }

   /**
    * Reads a ;-delimited file with a header row as OneDriveFileUtil does for a file that is not
    * .csv: getTextHeader -> setupColumnTypes -> readText -> OneDriveRuntime.nextBatch.
    */
   private static Column read(String content, int column) throws Exception {
      byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
      DelimitedFileReader reader = new DelimitedFileReader();

      TextOutput headerOutput = createOutput();
      XTypeNode header = reader.importHeader(
         new ByteArrayInputStream(bytes), "UTF-8", headerOutput, false, true,
         DelimitedFileReader.TYPE_ROWS);

      TextOutput output = createOutput();
      XSelection spec = new XSelection();

      for(int i = 0; i < header.getChildCount(); i++) {
         XTypeNode child = (XTypeNode) header.getChild(i);
         String name = "column" + i;
         spec.addColumn(name);
         spec.setAlias(i, child.getName());
         spec.setConversion(name, child.getType(), child.getFormat());
         spec.setFormatFixed(name, true);
      }

      output.setTableSpec(spec);
      XTableNode node = reader.read(new ByteArrayInputStream(bytes), "UTF-8", null, output, -1,
                                    header.getChildCount(), true, ";", true);
      node = spec.select(node);

      XTypeNode child = (XTypeNode) header.getChild(column);
      Column result = new Column(child.getType(), child.getFormat());

      while(node.next()) {
         result.values.add(Tool.getData(child.getType(), node.getObject(column)));
      }

      return result;
   }

   private static TextOutput createOutput() {
      TextOutput output = new TextOutput();
      DelimitedFileInfo headerInfo = new DelimitedFileInfo();
      headerInfo.setDelimiter(";");
      headerInfo.setRemoveQuotation(true);
      output.setHeaderInfo(headerInfo);
      DelimitedFileInfo bodyInfo = new DelimitedFileInfo();
      bodyInfo.setDelimiter(";");
      bodyInfo.setRemoveQuotation(true);
      output.setBodyInfo(bodyInfo);
      return output;
   }

   private static void assertInstant(String expected, Object value) {
      Date date = assertInstanceOf(Date.class, value);
      assertEquals(Instant.parse(expected), Instant.ofEpochMilli(date.getTime()));
   }

   private static void assertLocal(LocalDateTime expected, Object value) {
      Date date = assertInstanceOf(Date.class, value);
      Instant instant = Instant.ofEpochMilli(date.getTime());
      assertEquals(expected, LocalDateTime.ofInstant(instant, ZoneId.systemDefault()));
   }

   private record Column(String type, String format, List<Object> values) {
      Column(String type, String format) {
         this(type, format, new ArrayList<>());
      }
   }

   private TimeZone zone;
}
