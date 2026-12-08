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
package inetsoft.uql.util;

import inetsoft.test.*;
import inetsoft.uql.XTableNode;
import inetsoft.util.pojava.datetime.DateTimeConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82029: a date-time text with a UTC offset never shifts a date column. Since Bug #82350 a
 * date-time next to plain dates makes a timestamp column (the time is no longer dropped), and
 * texts the date check does not accept stay raw text in a string column.
 *
 * Bug #83250 deliberately reverses Bug #82350's choice to keep the written wall clock in that
 * timestamp column (a product decision): an offset is converted to the instant it denotes, as
 * JDBC, OData and Datagov do, so the value no longer depends on reading the offset as server time.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class JsonTableOffsetDateTest {
   private TimeZone defaultZone;

   @BeforeEach
   void saveZone() {
      defaultZone = TimeZone.getDefault();
   }

   @AfterEach
   void restoreZone() {
      setZone(defaultZone);
   }

   // the date parser caches the default zone, so it is rebuilt after the zone changes
   private static void setZone(TimeZone zone) {
      TimeZone.setDefault(zone);
      DateTimeConfig.setGlobalDefault(null);
   }

   private static List<Object> load(String... values) {
      List<Object> records = new ArrayList<>();

      for(String value : values) {
         records.add(Collections.singletonMap("v", value));
      }

      JsonTable table = new JsonTable();
      table.load(records);
      List<Object> cells = new ArrayList<>();
      XTableNode node = table;
      node.rewind();

      while(node.next()) {
         cells.add(node.getObject(0));
      }

      return cells;
   }

   private static List<Object> columnCells(String... values) {
      return load(values);
   }

   // a plain date first, then a date-time text with an offset: the column becomes a timestamp
   // column (Bug #82350, the time is not dropped) and the offset is converted to the instant
   // (Bug #83250), whatever the zone of the server
   private static void assertConvertsToInstant(String text, String utcInstant) {
      assertEquals(Arrays.asList(Timestamp.valueOf("2026-03-01 00:00:00"),
                                 Timestamp.from(java.time.Instant.parse(utcInstant))),
                   columnCells("2026-03-01", text), text);
   }

   // a plain date first, then a date-time text without an offset: read in the server zone
   private static void assertKeepsWallClock(String text, String wallClock) {
      assertEquals(Arrays.asList(Timestamp.valueOf("2026-03-01 00:00:00"),
                                 Timestamp.valueOf(wallClock)),
                   columnCells("2026-03-01", text), text);
   }

   // spellings that are not recognized as dates make the column a string column with raw text
   private static void assertKeepsRawText(String text) {
      assertEquals(Arrays.asList("2026-03-01", text), columnCells("2026-03-01", text), text);
   }

   @ParameterizedTest
   @ValueSource(strings = { "UTC", "America/New_York", "Asia/Shanghai", "Pacific/Kiritimati" })
   void offsetSpellingsConvertToTheInstant(String zone) {
      setZone(TimeZone.getTimeZone(zone));

      assertConvertsToInstant("2026-03-01T01:00:00+02:00", "2026-02-28T23:00:00Z");
      assertConvertsToInstant("2026-03-01T01:00:00Z", "2026-03-01T01:00:00Z");
      assertConvertsToInstant("2026-03-01T01:00:00+0200", "2026-02-28T23:00:00Z");
      assertConvertsToInstant("2026-03-01T01:00:00.123+02:00", "2026-02-28T23:00:00.123Z");
      assertConvertsToInstant("2026-03-01T23:00:00-05:00", "2026-03-02T04:00:00Z");
      assertConvertsToInstant("2026-03-01T01:00:00-0530", "2026-03-01T06:30:00Z");
      assertKeepsRawText("2026-03-01T01:00:00+02:00[Europe/Paris]");
      // the value of Bug #83250: 08:30 at +08:00 is 00:30 UTC
      assertEquals(Timestamp.from(java.time.Instant.parse("2026-04-09T00:30:00Z")),
                   columnCells("2026-04-09T08:30:00+08:00", "2026-04-10T08:30:00+08:00").get(0));
      assertKeepsRawText("2026-03-01 01:00:00 +02:00");
      assertKeepsRawText("2026-03-01T01:00+02");
   }

   @ParameterizedTest
   @ValueSource(strings = { "UTC", "America/New_York" })
   void plainDateAndOffsetlessDateTime(String zone) {
      setZone(TimeZone.getTimeZone(zone));

      assertEquals(Arrays.asList(Date.valueOf("2026-03-01"), Date.valueOf("2026-03-02")),
                   columnCells("2026-03-01", "2026-03-02"));
      assertKeepsWallClock("2026-03-01T01:00:00", "2026-03-01 01:00:00");
      assertKeepsWallClock("2026-03-01 01:00:00", "2026-03-01 01:00:00");
   }

   @Test
   void plainDateAfterOffsetCellKeepsTheWrittenDate() {
      setZone(TimeZone.getTimeZone("UTC"));

      assertEquals(Arrays.asList(Timestamp.valueOf("2026-03-01 00:00:00"),
                                 Timestamp.valueOf("2026-02-28 23:00:00"),
                                 Timestamp.valueOf("2026-03-02 00:00:00")),
                   columnCells("2026-03-01", "2026-03-01T01:00:00+02:00", "2026-03-02"));
   }

   // Bug #83250 reverses what Bug #82029 pinned here: the wall clock of an offset timestamp is no
   // longer kept (2026-03-01 01:00:00), the offset is converted to the instant
   @Test
   void timestampColumnConvertsTheOffset() {
      setZone(TimeZone.getTimeZone("UTC"));

      List<Object> cells = load("2026-03-01T01:00:00+02:00", "2026-03-01T05:30:00+02:00");
      assertEquals(Arrays.asList(
         java.sql.Timestamp.valueOf("2026-02-28 23:00:00"),
         java.sql.Timestamp.valueOf("2026-03-01 03:30:00")), cells);
   }

   @Test
   void convertedInstantIsTheSameInEveryZone() {
      for(String zone : new String[] { "UTC", "America/New_York", "Asia/Shanghai" }) {
         setZone(TimeZone.getTimeZone(zone));
         List<Object> cells = load("2026-04-09T08:30:00+08:00", "2026-04-09T08:30:00+0800");
         assertEquals(((Timestamp) cells.get(0)).getTime(), ((Timestamp) cells.get(1)).getTime());
         assertEquals(java.time.Instant.parse("2026-04-09T00:30:00Z").toEpochMilli(), ((Timestamp) cells.get(0)).getTime(), zone);
      }
   }
}
