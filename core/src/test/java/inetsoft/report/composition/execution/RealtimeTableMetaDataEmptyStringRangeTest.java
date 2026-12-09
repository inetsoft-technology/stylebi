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

package inetsoft.report.composition.execution;

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.internal.RangeCondition;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82974: the association of a selection list on the first column of a composite range
 * slider. The meta data keeps an empty string and a null as one null item, so a range with the
 * empty string as a bound must still keep the blank item compatible.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RealtimeTableMetaDataEmptyStringRangeTest {
   private static final String[] COLS = { "VS", "PID" };

   // product 6 has '', 12 and 25 have NULL, 5 has ' abc'
   private static final Object[][] ROWS = {
      { " abc", 5 }, { "", 6 }, { "a%c", 7 }, { null, 12 }, { null, 25 }, { null, 3 }
   };

   private static RealtimeTableMetaData metaData() {
      DefaultTableLens table = new DefaultTableLens(ROWS.length + 1, COLS.length);
      table.setHeaderRowCount(1);

      for(int c = 0; c < COLS.length; c++) {
         table.setObject(0, c, COLS[c]);
      }

      for(int r = 0; r < ROWS.length; r++) {
         for(int c = 0; c < COLS.length; c++) {
            table.setObject(r + 1, c, ROWS[r][c]);
         }
      }

      RealtimeTableMetaData md = new RealtimeTableMetaData("test");
      md.process(table, COLS, new ArrayList<>());
      return md;
   }

   private static Set<Object> blankAndValues(Object[] mins, Object[] maxes) throws Exception {
      return targetValues("VS", mins, maxes);
   }

   private static Set<Object> targetValues(String target, Object[] mins, Object[] maxes)
      throws Exception
   {
      DataRef[] refs = {
         new AttributeRef(null, "VS"), new AttributeRef(null, "PID") };
      ((AttributeRef) refs[0]).setDataType(XSchema.STRING);
      ((AttributeRef) refs[1]).setDataType(XSchema.INTEGER);
      Constructor<RangeCondition> ctor = RangeCondition.class.getDeclaredConstructor(
         Object[].class, Object[].class, DataRef[].class,
         boolean.class, boolean.class, boolean.class, String.class);
      ctor.setAccessible(true);
      RangeCondition range = ctor.newInstance(mins, maxes, refs, true, true, true, "Slider1");

      Map<String, Collection<Object>> sel = new HashMap<>();
      sel.put(SelectionVSAssembly.RANGE + VSUtil.getSelectionKey(refs),
              new ArrayList<>(List.of(range)));
      SelectionSet set = metaData().getAssociatedValues(
         "List1", sel, new DataRef[] { new AttributeRef(null, target) }, null,
         new SelectionMeasureAggregation(false));
      Set<Object> result = new HashSet<>();

      for(Object tuple : set) {
         result.add(String.valueOf(tuple));
      }

      return result;
   }

   @Test
   void rangeEndingOnEmptyStringKeepsBlankItemCompatible() throws Exception {
      // ticks ::6 .. ' abc'::5 selects products 5 and 6
      Set<Object> result = blankAndValues(new Object[] { "", 6 }, new Object[] { " abc", 5 });
      assertEquals(2, result.size(), result.toString());
      assertTrue(result.contains("null"), result.toString());
   }

   @Test
   void rangeStartingOnNullAndEndingOnEmptyStringKeepsBlankItemCompatible() throws Exception {
      Set<Object> result = blankAndValues(new Object[] { "__null__", 25 }, new Object[] { "", 6 });
      assertEquals(1, result.size(), result.toString());
      assertTrue(result.contains("null"), result.toString());
   }

   @Test
   void rangeWithoutBlankRowsExcludesBlankItem() throws Exception {
      // a..a%c does not contain the blank item
      Set<Object> result = blankAndValues(new Object[] { "a%c", 7 }, new Object[] { "a%c", 7 });
      assertEquals(1, result.size(), result.toString());
      assertFalse(result.contains("null"), result.toString());
   }

   @Test
   void otherColumnKeepsNullAndEmptyStringApart() throws Exception {
      // ::6 .. ' abc'::5 selects products 5 and 6, not the NULL rows 12, 25 and 3
      Set<Object> result = targetValues(
         "PID", new Object[] { "", 6 }, new Object[] { " abc", 5 });
      assertEquals(Set.of("5.0", "6.0"), result);
   }

   @Test
   void rangeEndingOnEmptyStringDoesNotIncludeOtherNullRows() throws Exception {
      // the NULL ticks sort ahead of the empty string: product 3 is before 25
      Set<Object> result = targetValues(
         "PID", new Object[] { "__null__", 25 }, new Object[] { "", 6 });
      assertEquals(Set.of("6.0", "25.0"), result);
   }
}
