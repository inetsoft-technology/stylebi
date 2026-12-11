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
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82484: a simple named group whose name equals the automatic "Others" label must stay a
 * separate row from the automatic Others row (group others), on the list side and on the
 * per-row qualifier side of a freehand table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class FormulaFunctionsNamedOthersGroupTest {
   private static final String LABEL = Catalog.getCatalog().getString("Others");
   // the key of the automatic row when a named group is called like the label
   private static final String REST = LABEL + "  ";

   private static Object[] regions() {
      return new Object[] { "East", "West", null, "North" };
   }

   private static Object[] mapping(String name) {
      return new Object[] { new Object[] { "East" }, name };
   }

   private static List<Object> list(String name, String options) {
      return Arrays.asList((Object[]) FormulaFunctions.mapList(regions(), mapping(name), options));
   }

   private static Object scalar(Object value, String name, String options) {
      return FormulaFunctions.mapList(value, mapping(name), options);
   }

   @Test
   void namedGroupAndAutomaticRowAreDistinct() {
      for(String opts : new String[] { "", "sort=asc,sortotherslast=true", "sort=desc",
                                       "sort=desc,sortotherslast=true", "sort=false" })
      {
         List<Object> res = list(LABEL, opts);
         assertEquals(2, res.size(), opts);
         assertEquals(2, res.stream().distinct().count(), opts);
         assertTrue(res.contains(LABEL), opts);
         assertTrue(res.contains(REST), opts);
      }
   }

   @Test
   void namedGroupComesBeforeAutomaticRow() {
      assertEquals(List.of(LABEL, REST), list(LABEL, "sort=asc,sortotherslast=true"));
      assertEquals(List.of(LABEL, REST), list(LABEL, "sort=desc,sortotherslast=true"));
      assertEquals(List.of(LABEL, REST), list(LABEL, "sort=asc"));
   }

   @Test
   void qualifierSideSeparatesSourceRows() {
      // the per-row qualifier calls mapList with a scalar and compares it to the cell value
      String opts = "sort=asc,sortotherslast=true";
      assertEquals(LABEL, scalar("East", LABEL, opts));
      assertEquals(REST, scalar("West", LABEL, opts));
      assertEquals(REST, scalar("North", LABEL, opts));
      assertEquals(REST, scalar(null, LABEL, opts));
   }

   @Test
   void otherNamesAreUnchanged() {
      assertEquals(List.of("Ghost", LABEL), list("Ghost", "sort=asc,sortotherslast=true"));
      assertEquals("Ghost", scalar("East", "Ghost", ""));
      assertEquals(LABEL, scalar("West", "Ghost", ""));
      assertEquals(LABEL, scalar(null, "Ghost", ""));
   }

   @Test
   void leaveOthersIsUnchanged() {
      List<Object> res = list(LABEL, "others=leaveothers");
      assertFalse(res.contains(REST));
      assertEquals(1, res.stream().filter(LABEL::equals).count());
      assertEquals(LABEL, scalar("East", LABEL, "others=leaveothers"));
      assertEquals("West", scalar("West", LABEL, "others=leaveothers"));
   }

   @Test
   void noAutomaticRowWhenEverythingIsNamed() {
      Object[] res = (Object[]) FormulaFunctions.mapList(
         new Object[] { "East", "East" }, mapping(LABEL), "");
      assertArrayEquals(new Object[] { LABEL }, res);
   }

   private static DefaultTableLens table() {
      return new DefaultTableLens(new Object[][] {
         { "Region", "Total" }, { "East", 10 }, { "West", 5 }, { null, 7 }, { "North", 1 } });
   }

   /**
    * Describe a result independent of the labels: N named group, R automatic row,
    * T top n remainder, anything else as is.
    */
   private static List<String> shape(Object[] res, String name) {
      List<String> list = new java.util.ArrayList<>();

      for(Object val : res) {
         if(name.equals(val)) {
            list.add("N");
         }
         else if(REST.equals(val) || (!LABEL.equals(name) && LABEL.equals(val))) {
            list.add("R");
         }
         else if("Others ".equals(val)) {
            list.add("T");
         }
         else {
            list.add(String.valueOf(val));
         }
      }

      return list;
   }

   /**
    * A colliding name must behave exactly like any other name, apart from the label.
    */
   @Test
   void behavesLikeAnyOtherName() {
      String[] opts = {
         // plain label sorts depend on the label text itself, so only sorts that do not
         // compare the label are compared with the control name
         "", "sort=false", "sortotherslast=true", "sort=desc,sortotherslast=true",
         "field=Region,sorton=Total,sort=asc", "field=Region,sorton=Total,sort=desc",
         "field=Region,sorton=Total,sort=desc,sortotherslast=true",
         "field=Region,sorton=Total,sort=asc,sortotherslast=true",
         "field=Region,sorton=Total,sort=desc,maxrows=1",
         "field=Region,sorton=Total,sort=asc,maxrows=1",
         "field=Region,sorton=Total,sort=desc,maxrows=1,sortotherslast=true",
         "field=Region,sorton=Total,sort=asc,maxrows=1,sortotherslast=true",
         "field=Region,sorton=Total,sort=desc,maxrows=1,remainder=Others ",
         "field=Region,sorton=Total,sort=desc,maxrows=1,remainder=Others ,sortotherslast=true",
         "field=Region,manualvalues=West;NAME", "field=Region,manualvalues=NAME;West",
         "field=Region,manualvalues=NAME;West,sortotherslast=true"
      };

      for(String opt : opts) {
         Object src = opt.contains("field=") ? table() : regions();
         Object[] ghost = (Object[]) FormulaFunctions.mapList(
            src, mapping("Ghost"), opt.replace("NAME", "Ghost"));
         Object[] others = (Object[]) FormulaFunctions.mapList(
            src, mapping(LABEL), opt.replace("NAME", LABEL));
         assertEquals(shape(ghost, "Ghost"), shape(others, LABEL), opt);
      }
   }

   /**
    * Mimic the summary cell: a source row belongs to a list cell when its qualifier mapList
    * value equals the cell value; sum Total per cell.
    */
   @Test
   void perRowQualifierSumsAreSeparate() {
      String opts = "sort=asc,sortotherslast=true";
      Object[] cells = (Object[]) FormulaFunctions.mapList(regions(), mapping(LABEL), opts);
      Object[] totals = { 10, 5, 7, 1 };
      int[] sums = new int[cells.length];

      for(int r = 0; r < totals.length; r++) {
         Object key = FormulaFunctions.mapList(regions()[r], mapping(LABEL), opts);

         for(int c = 0; c < cells.length; c++) {
            if(key.equals(cells[c])) {
               sums[c] += (Integer) totals[r];
            }
         }
      }

      assertArrayEquals(new int[] { 10, 13 }, sums);
      assertEquals(23, sums[0] + sums[1]);
   }

   @Test
   void sortByValueKeepsRowsApart() {
      DefaultTableLens table = new DefaultTableLens(new Object[][] {
         { "Region", "Total" }, { "East", 10 }, { "West", 5 }, { null, 7 }, { "North", 1 } });
      Object[] map = mapping(LABEL);

      Object[] res = (Object[]) FormulaFunctions.mapList(
         table, map, "field=Region,sorton=Total,sort=asc,sortotherslast=true");
      // like any other name: ranked by value (automatic 5, named 10)
      assertArrayEquals(new Object[] { REST, LABEL }, res);

      res = (Object[]) FormulaFunctions.mapList(
         table, map, "field=Region,sorton=Total,sort=desc,sortotherslast=true");
      assertArrayEquals(new Object[] { LABEL, REST }, res);

      // not last: ordered by the sort value (named 10, automatic 5)
      res = (Object[]) FormulaFunctions.mapList(
         table, map, "field=Region,sorton=Total,sort=asc");
      assertArrayEquals(new Object[] { REST, LABEL }, res);
   }
}
