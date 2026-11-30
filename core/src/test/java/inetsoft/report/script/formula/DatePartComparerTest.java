/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.script.formula;

import inetsoft.report.filter.DefaultComparer;
import inetsoft.test.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import inetsoft.util.script.CalcDateTime;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class DatePartComparerTest {
   private DefaultComparer monthNameComparer;
   private DefaultComparer weekdayNameComparer;

   @BeforeEach
   void setUp() {
      monthNameComparer = DatePartComparer.getMonthNameComparer();
      weekdayNameComparer = DatePartComparer.getWeekdayNameComparer();
   }

   @Test
   void testCompareMonthNames() {
      assertTrue(monthNameComparer.compare(Calendar.JANUARY, Calendar.FEBRUARY) < 0);
      assertTrue(monthNameComparer.compare(Calendar.DECEMBER, Calendar.NOVEMBER) > 0);
      assertTrue(monthNameComparer.compare(Calendar.DECEMBER, Calendar.JANUARY) > 0);
      assertEquals(0, monthNameComparer.compare(Calendar.MARCH, Calendar.MARCH));
   }

   @Test
   void testCompareWeekdayNames() {
      assertTrue(weekdayNameComparer.compare(Calendar.SUNDAY, Calendar.MONDAY) < 0);
      assertTrue(weekdayNameComparer.compare(Calendar.SATURDAY, Calendar.FRIDAY) > 0);
      assertEquals(0, weekdayNameComparer.compare(Calendar.WEDNESDAY, Calendar.WEDNESDAY));
   }

   // Bug #82545: the name maps are built from the current date. On the 29th-31st,
   // setting the month to a shorter month rolled the date into the next month,
   // so February (and the 30-day months on the 31st) were missing from the map.
   @Test
   void testMonthMapHasEveryMonthWhenBuiltAtMonthEnd() {
      for(int day = 28; day <= 31; day++) {
         Calendar cal = new GregorianCalendar(2021, Calendar.JANUARY, day);
         Map<String, Integer> map = DatePartComparer.createMonthMap(cal);

         for(int month = Calendar.JANUARY; month <= Calendar.DECEMBER; month++) {
            String name = CalcDateTime.monthname(
               new GregorianCalendar(2021, month, 1).getTime());
            Integer seq = map.get(name);

            assertNotNull(seq, name + " missing when built on January " + day);
            assertEquals(month, seq.intValue(), name + " built on January " + day);
         }
      }
   }

   @Test
   void testWeekdayMapHasEveryWeekdayWhenBuiltAtMonthEnd() {
      Calendar cal = new GregorianCalendar(2021, Calendar.JANUARY, 31);
      Map<String, Integer> map = DatePartComparer.createWeekdayMap(cal);

      // 2021-03-14 is a Sunday
      for(int i = 0; i < 7; i++) {
         String name = CalcDateTime.weekdayname(
            new GregorianCalendar(2021, Calendar.MARCH, 14 + i).getTime());

         assertEquals(Integer.valueOf(i), map.get(name), name);
      }
   }
}
