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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82586: grouping a SQL Server TIME column by hour/minute/second must not use the datetime
 * templates, whose datepart(year, ...) fails on the time data type (error 9810).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DateRangeRefSqlServerTimeTest {
   private static String expr(String db, int option, String otype) {
      return DateRangeRef.getExpression(db, new AttributeRef(null, "c"), option, otype);
   }

   @Test
   void sqlServerTimeSecondTruncatesWithStyle108() {
      String e = expr("sql server", DateRangeRef.SECOND_INTERVAL, XSchema.TIME);
      assertFalse(e.contains("datepart(year"), e);
      assertTrue(e.contains("108") && e.contains("time(0)"), e);
      assertTrue(e.contains("varchar(8)"), e);
      assertFalse(e.contains("convert(time"), e);
   }

   @Test
   void sqlServerTimeMinuteAndHour() {
      String m = expr("sql server", DateRangeRef.MINUTE_INTERVAL, XSchema.TIME);
      String h = expr("sql server", DateRangeRef.HOUR_INTERVAL, XSchema.TIME);

      for(String e : new String[] { m, h }) {
         assertFalse(e.contains("datepart(year"), e);
         assertTrue(e.contains("108") && e.contains("time(0)"), e);
      }

      assertTrue(m.contains("varchar(5)"), m);
      assertTrue(h.contains("varchar(2)"), h);
   }

   @Test
   void sqlServerTimeIsStillMergeable() {
      assertTrue(DateRangeRef.isMergeable("sql server", DateRangeRef.SECOND_INTERVAL));
   }

   @Test
   void sqlServerDatetimeColumnIsUnchanged() {
      for(String otype : new String[] { XSchema.TIME_INSTANT, XSchema.DATE, null }) {
         String e = expr("sql server", DateRangeRef.SECOND_INTERVAL, otype);
         assertTrue(e.contains("datepart(year"), e);
         assertFalse(e.contains("time(0)"), e);
      }
   }

   @Test
   void otherDialectsTimeExpressionsAreUnchanged() {
      assertTrue(expr("mysql", DateRangeRef.SECOND_INTERVAL, XSchema.TIME)
                    .startsWith("time(concat(hour("));
      assertTrue(expr("postgresql", DateRangeRef.SECOND_INTERVAL, XSchema.TIME)
                    .contains("date_trunc('second',cast("));
      assertTrue(expr("oracle", DateRangeRef.SECOND_INTERVAL, XSchema.TIME)
                    .equals(expr("oracle", DateRangeRef.SECOND_INTERVAL, XSchema.TIME_INSTANT)));
   }
}
