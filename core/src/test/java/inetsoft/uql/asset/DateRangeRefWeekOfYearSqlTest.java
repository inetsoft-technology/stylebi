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
package inetsoft.uql.asset;

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82200: the Week of Year level pushed to SQL ({@code week_part} of {@code sqlhelper.xml})
 * gave other weeks than the in-memory value of {@link DateRangeRef#getData(int, java.util.Date)},
 * and did not follow the Week Start Day.
 * <p>
 * The in-memory definition is: a week starts on the Week Start Day, the week that has January 1 is
 * week 1 (so the last days of December can be week 1). The SQL of each database is built from
 * the day of the year, the day of the week and the leap year, and has the Week Start Day as a
 * literal. The SQL itself was run on a real PostgreSQL and MySQL by a manual check (see the bug);
 * this test pins that the template takes the Week Start Day, that the integer arithmetic the
 * templates use is the in-memory definition for every day from 1900 to 2100, and the callers
 * ({@code isMergeable}, other levels).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DateRangeRefWeekOfYearSqlTest {
   private static final List<String> DATABASES =
      List.of("oracle", "postgresql", "mysql", "sql server", "db2");

   /** the databases without a week_part function, the group is computed in memory */
   private static final List<String> UNPUSHED =
      List.of("sybase", "ingres", "access", "vertica", "impala", "derby", "informix", "h2");

   private String savedWeekStart;

   @BeforeEach
   void setUp() {
      savedWeekStart = SreeEnv.getProperty("week.start");
   }

   @AfterEach
   void tearDown() {
      if(savedWeekStart == null) {
         SreeEnv.remove("week.start");
      }
      else {
         SreeEnv.setProperty("week.start", savedWeekStart);
      }

      Tool.clearWeekStartCache();
   }

   private static void setWeekStart(String day) {
      SreeEnv.setProperty("week.start", day);
      Tool.clearWeekStartCache();
   }

   private static String sql(String db, int option) {
      return DateRangeRef.getExpression(db, new AttributeRef(null, "c"), option);
   }

   @Test
   void everyPushedDatabaseHasTheWeekStartAsLiteral() {
      String[] days = { "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday",
                        "Saturday" };

      for(String db : DATABASES) {
         String previous = null;

         for(int f = 0; f < 7; f++) {
            setWeekStart(days[f]);
            String sql = sql(db, DateRangeRef.WEEK_OF_YEAR_PART);

            assertFalse(sql.isEmpty(), db);
            assertTrue(sql.contains("field['c']"), db + ": " + sql);
            // the placeholder is substituted, and nothing is left of the template
            assertFalse(sql.contains("{"), db + ": " + sql);
            assertFalse(sql.contains("''"), db + ": " + sql);
            // a week start in a template without a placeholder would not change the text
            assertNotEquals(previous, sql, db + " Week Start Day " + days[f]);
            assertTrue(sql.contains("- " + f + " + 7"), db + " " + days[f] + ": " + sql);
            previous = sql;
         }
      }
   }

   @Test
   void theWeekStartChangesOnlyTheWeekOfYear() {
      setWeekStart("Sunday");
      String[] sunday = new String[DATABASES.size()];

      for(int i = 0; i < sunday.length; i++) {
         sunday[i] = others(DATABASES.get(i));
      }

      setWeekStart("Wednesday");

      for(int i = 0; i < sunday.length; i++) {
         assertEquals(sunday[i], others(DATABASES.get(i)), DATABASES.get(i));
      }
   }

   private static String others(String db) {
      return sql(db, DateRangeRef.MONTH_OF_YEAR_PART) + sql(db, DateRangeRef.DAY_OF_WEEK_PART) +
         sql(db, DateRangeRef.YEAR_INTERVAL);
   }

   @Test
   void isMergeableDoesNotDependOnTheWeekStart() {
      for(String week : new String[] { "Sunday", "Monday", "Saturday" }) {
         setWeekStart(week);

         for(String db : DATABASES) {
            assertTrue(DateRangeRef.isMergeable(db, DateRangeRef.WEEK_OF_YEAR_PART),
                       db + " " + week);
         }

         for(String db : UNPUSHED) {
            assertFalse(DateRangeRef.isMergeable(db, DateRangeRef.WEEK_OF_YEAR_PART),
                        db + " " + week);
            assertEquals("", sql(db, DateRangeRef.WEEK_OF_YEAR_PART), db);
         }
      }
   }

   @Test
   void anInvalidWeekStartFallsBackToSunday() {
      setWeekStart("Sunday");
      List<String> sunday = DATABASES.stream()
         .map(db -> sql(db, DateRangeRef.WEEK_OF_YEAR_PART)).toList();
      setWeekStart("not a day");

      for(int i = 0; i < DATABASES.size(); i++) {
         assertEquals(sunday.get(i), sql(DATABASES.get(i), DateRangeRef.WEEK_OF_YEAR_PART));
      }
   }

   /**
    * No day is added to the column: a 9999-12-31 end date must not overflow (MySQL gives NULL,
    * Oracle and SQL Server raise an error when a day is added to it).
    */
   @Test
   void theTemplatesDoNotAddDaysToTheColumn() {
      for(String db : DATABASES) {
         String sql = sql(db, DateRangeRef.WEEK_OF_YEAR_PART).toLowerCase();

         for(String forbidden : new String[] { "date_add", "dateadd", "interval", "::" }) {
            assertFalse(sql.contains(forbidden), db + " contains " + forbidden + ": " + sql);
         }
      }
   }

   /**
    * The arithmetic of the templates, in Java: with {@code doy} the day of the year, {@code dow}
    * the day of the week (0 for Sunday) and {@code F} the Week Start Day, the end of the week is
    * {@code doy + 6 - (dow - F + 7) mod 7}; it is week 1 when that is after the last day of
    * the year, else {@code (end - 1) / 7 + 1}. This is the in-memory definition (Calendar, the
    * first week has January 1) for every day from 1900 to 2100 and every Week Start Day.
    */
   @Test
   void templateArithmeticIsTheInMemoryDefinition() {
      for(int f = 0; f < 7; f++) {
         GregorianCalendar cal = new GregorianCalendar();
         cal.setMinimalDaysInFirstWeek(1);
         cal.setFirstDayOfWeek(f + Calendar.SUNDAY);

         for(LocalDate d = LocalDate.of(1900, 1, 1); d.getYear() <= 2100; d = d.plusDays(1)) {
            cal.clear();
            cal.set(d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
            assertEquals(cal.get(Calendar.WEEK_OF_YEAR), templateWeek(d, f),
                         d + " week start " + f);
         }
      }
   }

   private static int templateWeek(LocalDate d, int f) {
      int year = d.getYear();
      int doy = d.getDayOfYear();
      int dow = d.getDayOfWeek() == DayOfWeek.SUNDAY ? 0 : d.getDayOfWeek().getValue();
      boolean leap = year % 4 == 0 && (year % 100 > 0 || year % 400 == 0);
      int end = doy + 6 - (dow - f + 7) % 7;
      return end > 365 + (leap ? 1 : 0) ? 1 : (end - 1) / 7 + 1;
   }

   /**
    * The in-memory value, which the date comparison code (DCMergeDatePartFilter.fixWeekOfYear,
    * which expects 1 for the last days of December) is written for, is what the templates give.
    */
   @ParameterizedTest
   @ValueSource(strings = { "Sunday", "Monday", "Wednesday", "Saturday" })
   void inMemoryValueFollowsTheWeekStartLikeTheTemplate(String week) {
      setWeekStart(week);
      int f = Tool.getFirstDayOfWeek() - Calendar.SUNDAY;

      for(LocalDate d : new LocalDate[] {
         LocalDate.of(2002, 12, 30), LocalDate.of(2003, 12, 31), LocalDate.of(2004, 12, 27),
         LocalDate.of(2005, 1, 1), LocalDate.of(2004, 2, 29), LocalDate.of(2002, 1, 6),
         LocalDate.of(2024, 12, 31), LocalDate.of(2026, 1, 1) })
      {
         GregorianCalendar cal = new GregorianCalendar(d.getYear(), d.getMonthValue() - 1,
                                                       d.getDayOfMonth(), 12, 0, 0);
         Object value = DateRangeRef.getData(DateRangeRef.WEEK_OF_YEAR_PART, cal.getTime());
         assertEquals(templateWeek(d, f), ((Number) value).intValue(), d + " " + week);
      }
   }
}
