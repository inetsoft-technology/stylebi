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
package inetsoft.report.lens;

import inetsoft.report.TableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Union (distinct), intersect and minus done in memory over two tables whose column holds the
 * same values in different Java types, as when the two tables come from different data sources
 * (an INTEGER or BIGINT column on one, a DOUBLE or DECIMAL column on the other). The rows are
 * matched by value, as in SQL; the expected results do not depend on the Java types.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SetTableLensMixedTypesTest {
   private static final Object[] LEFT = { 1L, 2, new BigDecimal("2.5"), -1, 7L };
   private static final Object[] RIGHT = { 1.0d, new BigDecimal("2.00"), new BigDecimal("2.50"),
                                           -1L, 8.0d };

   @Test
   void unionMergesEqualNumbersOfDifferentTypes() {
      UnionTableLens union = new UnionTableLens(table(LEFT), table(RIGHT));
      union.setDistinct(true);

      assertEquals(Arrays.asList(-1.0, 1.0, 2.0, 2.5, 7.0, 8.0), values(union));
   }

   @Test
   void unionAllKeepsEveryRow() {
      UnionTableLens union = new UnionTableLens(table(LEFT), table(RIGHT));
      union.setDistinct(false);

      assertEquals(LEFT.length + RIGHT.length, values(union).size());
   }

   @Test
   void intersectMatchesEqualNumbersOfDifferentTypes() {
      assertEquals(Arrays.asList(-1.0, 1.0, 2.0, 2.5),
                   values(new IntersectTableLens(table(LEFT), table(RIGHT))));
   }

   @Test
   void minusRemovesEqualNumbersOfDifferentTypes() {
      assertEquals(Collections.singletonList(7.0),
                   values(new MinusTableLens(table(LEFT), table(RIGHT))));
      assertEquals(Collections.singletonList(8.0),
                   values(new MinusTableLens(table(RIGHT), table(LEFT))));
   }

   @Test
   void setOperationsMatchTheSameInstantOfDifferentDateTypes() {
      Object[] left = {
         java.sql.Date.valueOf("2020-01-01"), Timestamp.valueOf("2020-01-02 10:00:00")
      };
      Object[] right = {
         Timestamp.valueOf("2020-01-01 00:00:00"),
         new java.util.Date(Timestamp.valueOf("2020-01-02 10:00:00").getTime()),
         Timestamp.valueOf("2020-01-02 10:00:00.001")
      };
      UnionTableLens union = new UnionTableLens(table(left), table(right));
      union.setDistinct(true);

      // a millisecond apart is a different value
      assertEquals(3, rows(union));
      assertEquals(2, rows(new IntersectTableLens(table(left), table(right))));
      assertEquals(0, rows(new MinusTableLens(table(left), table(right))));
      assertEquals(1, rows(new MinusTableLens(table(right), table(left))));
   }

   // ----------------------------------------------------------------------------------------
   // helpers

   private static TableLens table(Object... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "N" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      return new DefaultTableLens(rows);
   }

   private static int rows(TableLens table) {
      table.moreRows(TableLens.EOT);
      int count = 0;

      for(int r = table.getHeaderRowCount(); table.moreRows(r); r++) {
         count++;
      }

      return count;
   }

   /** The values of the data rows as doubles, sorted (the Java type kept is not checked). */
   private static List<Double> values(TableLens table) {
      table.moreRows(TableLens.EOT);
      List<Double> values = new ArrayList<>();

      for(int r = table.getHeaderRowCount(); table.moreRows(r); r++) {
         values.add(((Number) table.getObject(r, 0)).doubleValue());
      }

      Collections.sort(values);
      return values;
   }
}
