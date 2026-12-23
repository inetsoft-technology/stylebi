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
package inetsoft.report.filter;

import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.lens.FormulaTableLens;
import inetsoft.test.*;
import inetsoft.util.script.graal.GraalJavaScriptEnv;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A double-declared script formula column over a BIGINT column holds Long and Double values
 * mixed; sorting and grouping must keep 2^53+1 apart from 2^53 (bug #82941).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, LibManagerTestConfiguration.class, PluginsTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class MixedLongDoubleFormulaColumnTest {
   private static final long P = 1L << 53;

   private FormulaTableLens formula() {
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         {"K", "BIG"},
         {1, P - 1}, {2, P}, {3, P + 1}, {4, P + 2}, {5, P + 3}
      });
      GraalJavaScriptEnv senv = new GraalJavaScriptEnv();
      FormulaTableLens f = new FormulaTableLens(
         base, new String[] {"F"}, new String[] {"field['BIG']"}, senv, null);
      f.setColType(2, Double.class);
      return f;
   }

   private List<Object> column(TableLens lens, int col) {
      lens.moreRows(Integer.MAX_VALUE);
      List<Object> list = new ArrayList<>();

      for(int r = 1; r < lens.getRowCount(); r++) {
         list.add(lens.getObject(r, col));
      }

      return list;
   }

   @Test
   void formulaColumnHoldsLongsFrom2p53() {
      // the script returns a Double for the values a double holds and a Long for the others;
      // the column keeps Doubles below 2^53 and Longs from 2^53 on
      List<Object> values = column(formula(), 2);
      assertEquals(List.of((double) (P - 1), P, P + 1, P + 2, P + 3), values);
      assertEquals(Double.class, values.get(0).getClass());

      for(int i = 1; i < values.size(); i++) {
         assertEquals(Long.class, values.get(i).getClass(), "row " + (i + 1));
      }
   }

   @Test
   void descendingSortKeepsLongAboveNeighbouringDouble() {
      SortFilter sort = new SortFilter(formula(), new int[] {2}, false);
      List<Object> keys = column(sort, 0);
      assertEquals(List.of(5, 4, 3, 2, 1), keys);
   }

   @Test
   void groupingKeepsEachValueSeparate() {
      SortFilter sort = new SortFilter(formula(), new int[] {2}, true);
      SummaryFilter summary =
         new SummaryFilter(sort, new int[] {2}, new int[] {0}, new CountFormula(), null);
      summary.moreRows(Integer.MAX_VALUE);
      assertEquals(6, summary.getRowCount());
   }
}
