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

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #81071: the trailing sort of toList/mapList (applied after maxrows) must follow the
 * sort option unless sort2 is given explicitly.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class FormulaFunctionsSortOrderTest {
   private static Object[] input() {
      return new Object[] { 4, 1, 3, 2 };
   }

   private static List<Object> toList(String options) {
      return Arrays.asList((Object[]) FormulaFunctions.toList(input(), options));
   }

   private static List<Object> mapList(String options) {
      return Arrays.asList(
         (Object[]) FormulaFunctions.mapList(input(), new Object[] { 9, 9 }, options));
   }

   @Test
   void toListDescMaxRowsKeepsDescendingOrder() {
      assertEquals(List.of(4, 3), toList("sort=desc,maxrows=2"));
   }

   @Test
   void toListAscMaxRows() {
      assertEquals(List.of(1, 2), toList("sort=asc,maxrows=2"));
   }

   @Test
   void toListExplicitSort2Wins() {
      assertEquals(List.of(3, 4), toList("sort=desc,maxrows=2,sort2=asc"));
      assertEquals(List.of(4, 3), toList("sort=desc,maxrows=2,sort2=desc"));
   }

   @Test
   void toListNegativeMaxRows() {
      // sorted desc: 4,3,2,1; last two are 2,1 and keep the descending order
      assertEquals(List.of(2, 1), toList("sort=desc,maxrows=-2"));
   }

   @Test
   void toListSortFalseKeepsInputOrder() {
      assertEquals(List.of(4, 1), toList("sort=false,maxrows=2"));
   }

   @Test
   void mapListDescMaxRowsKeepsDescendingOrder() {
      assertEquals(List.of(4.0, 3.0), mapList("sort=desc,maxrows=2,others=leaveothers"));
   }

   @Test
   void mapListExplicitSort2Wins() {
      assertEquals(List.of(3.0, 4.0), mapList("sort=desc,maxrows=2,sort2=asc,others=leaveothers"));
      assertEquals(List.of(4.0, 3.0), mapList("sort=desc,maxrows=2,sort2=desc,others=leaveothers"));
   }

   @Test
   void mapListSortFalseKeepsInputOrder() {
      assertEquals(List.of(4.0, 1.0), mapList("sort=false,maxrows=2,others=leaveothers"));
   }

   private static DefaultTableLens groupTable() {
      return new DefaultTableLens(new Object[][] {
         { "g", "v" }, { "a", 1 }, { "b", 5 }, { "c", 3 }, { "d", 4 }
      });
   }

   // mapList with an empty mapping must order a table like toList does
   @Test
   void mapListOnATableSortedOnASummaryFollowsTheOrderOfToList() {
      String options = "field=g,sorton=sum(v),sort=desc,maxrows=2";
      Object[] fromToList = (Object[]) FormulaFunctions.toList(groupTable(), options);
      Object[] fromMapList = (Object[]) FormulaFunctions.mapList(
         groupTable(), new Object[0], options + ",others=leaveothers");
      assertEquals(java.util.Set.of("b", "d"), java.util.Set.copyOf(Arrays.asList(fromToList)));
      assertEquals(Arrays.asList(fromToList), Arrays.asList(fromMapList));
   }

   // Bug #83528: the untrimmedsort option written for generated group cells
   private static List<Object> strings(String options, Object... values) {
      return Arrays.asList((Object[]) FormulaFunctions.toList(values, options));
   }

   @Test
   void theUntrimmedSortOptionOrdersBlankPaddedStringsLikeACrosstab() {
      assertEquals(Arrays.asList(" abc", "abc", "abc ", "abd"),
                   strings("sort=asc,untrimmedsort=true", "abc", "abc ", " abc", "abd"));
      assertEquals(Arrays.asList("abd", "abc ", "abc", " abc"),
                   strings("sort=desc,untrimmedsort=true", "abc", "abc ", " abc", "abd"));
   }

   @Test
   void withoutTheOptionBlanksAreStillIgnored() {
      assertEquals(Arrays.asList("abc", "abc ", " abc", "abd"),
                   strings("sort=asc", "abc", "abc ", " abc", "abd"));
      assertEquals(Arrays.asList("abc", " abd"), strings("sort=asc", "abc", " abd"));
   }

   @Test
   void theUntrimmedSortKeepsControlCharactersAndNoBreakSpaceInCodeOrder() {
      String tab = "a" + (char) 9;
      String nbsp = "a" + (char) 0xA0;
      assertEquals(Arrays.asList("a", tab, "a ", nbsp),
                   strings("sort=asc,untrimmedsort=true", nbsp, tab, "a ", "a"));
   }

   @Test
   void theUntrimmedSortOrdersNumberTextAsText() {
      assertEquals(Arrays.asList(" 9", "10", "100", "9"),
                   strings("sort=asc,untrimmedsort=true", "9", " 9", "100", "10"));
   }

   @Test
   void theTopNOthersLabelIsStillLastWithTheUntrimmedSort() {
      DefaultTableLens table = new DefaultTableLens(new Object[][] {
         { "g", "v" }, { " b", 5 }, { "b", 4 }, { "a ", 3 }, { "c", 1 }, { "d", 2 }
      });
      String options = "field=g,remainder=Others ,sortotherslast=true,sort=desc,sort2=asc," +
         "sorton=sum(v),maxrows=3,untrimmedsort=true";
      Object[] res = (Object[]) FormulaFunctions.toList(table, options);
      assertEquals(Arrays.asList(" b", "a ", "b", "Others "), Arrays.asList(res));
   }

   @Test
   void aStringComparedWithANumberIsStillTrimmed() {
      assertEquals(Arrays.asList(9, " 10"), strings("sort=asc,untrimmedsort=true", " 10", 9));
      assertEquals(Arrays.asList(9, " 10"), strings("sort=asc", " 10", 9));
   }

   @Test
   void mapListHonoursTheUntrimmedSortOption() {
      Object[] values = { "abc", "abc ", " abc" };
      Object[] map = new Object[] { "zz", "zz" };
      assertEquals(Arrays.asList(" abc", "abc", "abc "), Arrays.asList((Object[])
         FormulaFunctions.mapList(values, map, "sort=asc,others=leaveothers,untrimmedsort=true")));
      assertEquals(Arrays.asList("abc", "abc ", " abc"), Arrays.asList((Object[])
         FormulaFunctions.mapList(values, map, "sort=asc,others=leaveothers")));
   }

   @Test
   void rowListIgnoresTheOption() throws Exception {
      // rowList sorts through its own comparators and never reads the option; the call must
      // not fail and keeps the same order with or without it
      DefaultTableLens table = new DefaultTableLens(new Object[][] {
         { "g", "v" }, { "abc", 1 }, { " abc", 2 }
      });
      String base = "sort=asc,sortcolumn=g";
      Object[] plain = ((TableValueList) FormulaFunctions.rowList(table, "g", base)).getValues();
      Object[] with = ((TableValueList) FormulaFunctions.rowList(
         table, "g", base + ",untrimmedsort=true")).getValues();
      assertEquals(Arrays.asList(plain), Arrays.asList(with));
   }

}
