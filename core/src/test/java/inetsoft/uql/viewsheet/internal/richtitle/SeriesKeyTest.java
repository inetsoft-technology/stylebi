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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SeriesKeyTest {
   @Test
   void measureAndValueKeysRoundTrip() {
      for(SeriesKey key : new SeriesKey[] { SeriesKey.measure("Sum(Sales)"),
                                            SeriesKey.value("Region", "West"),
                                            SeriesKey.value("Sum(Sales)", "Region", "West") })
      {
         assertEquals(key, SeriesKey.parse(key.toAttribute()), key.toAttribute());
      }

      assertTrue(SeriesKey.measure("Sum(Sales)").isMeasure());
      assertFalse(SeriesKey.value("Region", "West").isMeasure());
   }

   @Test
   void oddCharactersRoundTrip() {
      SeriesKey key = SeriesKey.value("Sum(Sales;1)", "Region=East;x", "a;b=c% + ü");
      SeriesKey parsed = SeriesKey.parse(key.toAttribute());

      assertEquals(key, parsed);
      assertEquals("Sum(Sales;1)", parsed.getAggregate());
      assertEquals("Region=East;x", parsed.getField());
      assertEquals("a;b=c% + ü", parsed.getValue());
      assertEquals(key.hashCode(), parsed.hashCode());
   }

   @Test
   void malformedTextParsesToNull() {
      for(String text : new String[] { "", "q=1", "f=Region", "f=%ZZ;v=x", null }) {
         assertNull(SeriesKey.parse(text), String.valueOf(text));
      }
   }

   @Test
   void emptyPartsGiveNoKey() {
      assertNull(SeriesKey.measure(null));
      assertNull(SeriesKey.measure(""));
      assertNull(SeriesKey.value(null, "x"));
      assertNull(SeriesKey.value("", "x"));
      assertNull(SeriesKey.value("Region", null));
   }

   @Test
   void renameColumnWithParentheses() {
      assertEquals(SeriesKey.value("Sum(Sales)", "Area", "East"),
                   SeriesKey.value("Sum(Sales)", "Region (EU)", "East")
                      .renameColumn("Region (EU)", "Area"));
      assertEquals(SeriesKey.measure("Revenue"),
                   SeriesKey.measure("Sales (USD)").renameColumn("Sales (USD)", "Revenue"));
      assertEquals(SeriesKey.measure("Revenue"),
                   SeriesKey.measure("Sum(Sales)").renameColumn("Sum(Sales)", "Revenue"));
      assertEquals(SeriesKey.measure("Sum(Revenue (EU))"),
                   SeriesKey.measure("Sum(Sales (EU))").renameColumn("Sales (EU)", "Revenue (EU)"));
   }

   @Test
   void renameColumn() {
      assertEquals(SeriesKey.measure("Sum(Revenue)"),
                   SeriesKey.measure("Sum(Sales)").renameColumn("Sales", "Revenue"));
      assertEquals(SeriesKey.measure("Revenue"),
                   SeriesKey.measure("Sales").renameColumn("Sales", "Revenue"));
      assertEquals(SeriesKey.value("Sum(Revenue)", "Region", "East"),
                   SeriesKey.value("Sum(Sales)", "Region", "East").renameColumn("Sales", "Revenue"));
      assertEquals(SeriesKey.value("Year(ShipDate)", "2024"),
                   SeriesKey.value("Year(OrderDate)", "2024").renameColumn("OrderDate", "ShipDate"));

      assertEquals(SeriesKey.measure("First(Revenue, OrderDate)"),
                   SeriesKey.measure("First(Sales, OrderDate)").renameColumn("Sales", "Revenue"));
      assertEquals(SeriesKey.measure("First(Sales, ShipDate)"),
                   SeriesKey.measure("First(Sales, OrderDate)")
                      .renameColumn("OrderDate", "ShipDate"));
      assertEquals(SeriesKey.measure("NthLargest(Revenue, 2)"),
                   SeriesKey.measure("NthLargest(Sales, 2)").renameColumn("Sales", "Revenue"));
      assertEquals(SeriesKey.measure("Count(Qty)"),
                   SeriesKey.measure("Count(Count)").renameColumn("Count", "Qty"));
      assertEquals(SeriesKey.measure("Sum(Revenue)"),
                   SeriesKey.measure("Sum(m)").renameColumn("m", "Revenue"));

      SeriesKey byValue = SeriesKey.value("Region", "Sales");
      assertSame(byValue, byValue.renameColumn("Sales", "Revenue"));

      SeriesKey other = SeriesKey.measure("Sum(Profit)");
      assertSame(other, other.renameColumn("Sales", "Revenue"));
      assertSame(other, other.renameColumn("Sales", "Sales"));
   }

   @Test
   void textUsesTheDataString() {
      assertNull(SeriesKey.text(null));
      assertEquals("West", SeriesKey.text("West"));
      assertEquals(Tool.getDataString(2024), SeriesKey.text(2024));
   }
}
