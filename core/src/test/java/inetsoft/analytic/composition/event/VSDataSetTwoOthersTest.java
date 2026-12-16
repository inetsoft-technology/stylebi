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
package inetsoft.analytic.composition.event;

import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.filter.*;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83878. Show Details of a bar that is "Others" of two dimensions (Top N + Others on both)
 * expanded each dimension's Others independently and paired the members by index, so the points
 * were not the (group, value) combinations that the bar aggregates.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSDataSetTwoOthersTest {
   // G, V, M of the reporter's rows. G ranks C, B on top, A and D are Others. In A the top V
   // are abc and def; in D they are d1 and d2.
   private static final Object[][] ROWS = {
      { "A", "abc", 30 }, { "A", "def", 20 }, { "A", "", 1 }, { "A", null, 1 },
      { "B", "xyz", 31 }, { "B", "", 50 }, { "B", null, 60 }, { "B", "uvw", 1 },
      { "C", "c1", 100 }, { "C", "c2", 90 }, { "C", "", 1 },
      { "D", "d1", 10 }, { "D", "d2", 9 }, { "D", null, 2 }
   };

   @Test
   void othersOfBothDimensionsSelectsOnlyItsBaseRows() {
      // the bar sums 4: (A,''), (A,NULL), (D,NULL)
      assertEquals(Set.of("A|", "A|null", "D|null"), othersPoints(ROWS, "Others", "Others"));
   }

   @Test
   void independentOfInputOrder() {
      List<Object[]> rows = new ArrayList<>(Arrays.asList(ROWS));
      Collections.shuffle(rows, new Random(83878));

      assertEquals(Set.of("A|", "A|null", "D|null"),
                   othersPoints(rows.toArray(new Object[0][]), "Others", "Others"));
   }

   @Test
   void valueTopInOneGroupOnlyIsNotExcludedFromTheOthersOfAnother() {
      // abc is a top V of A but not of D, so (D,abc) is in Others/Others
      List<Object[]> rows = new ArrayList<>(Arrays.asList(ROWS));
      rows.add(new Object[] { "D", "abc", 1 });

      assertEquals(Set.of("A|", "A|null", "D|null", "D|abc"),
                   othersPoints(rows.toArray(new Object[0][]), "Others", "Others"));
   }

   @Test
   void groupOthersWithOneOthersDimensionKeepsItsPoints() {
      // top G (B), Others of V: one dimension is expanded, the points are of B only
      Set<String> points = othersPoints(ROWS, "B", "Others");

      assertTrue(points.contains("B|xyz"), points.toString());
      assertTrue(points.contains("B|uvw"), points.toString());
      assertFalse(points.contains("B|"), points.toString());
      assertFalse(points.contains("B|null"), points.toString());
      assertTrue(points.stream().allMatch(p -> p.startsWith("B|")), points.toString());

      // Others of G, top V (abc): points of abc only
      points = othersPoints(ROWS, "Others", "abc");

      assertTrue(points.contains("A|abc"), points.toString());
      assertTrue(points.stream().allMatch(p -> p.endsWith("|abc")), points.toString());
   }

   @Test
   void treemapHierarchyKeepsTheIndependentExpansion() {
      VSDataSet data = createData(ROWS);
      int row = findRow(data, "Others", "Others");

      // hierarchical dimensions are not changed by the fix and must not fail
      assertNotNull(data.getFieldValues(row, new String[] { "G", "V" }, new String[] { "G", "V" },
                                        true, true));
   }

   /** The points of the bar as "G|V" texts, null as "null". */
   private Set<String> othersPoints(Object[][] rows, String g, String v) {
      VSDataSet data = createData(rows);
      VSFieldValue[][] points = data.getFieldValues(
         findRow(data, g, v), new String[] { "G", "V" }, new String[] { "G", "V" }, true, false);
      Set<String> result = new HashSet<>();

      for(VSFieldValue[] point : points) {
         assertEquals(2, point.length);
         assertEquals("G", point[0].getFieldName());
         assertEquals("V", point[1].getFieldName());
         result.add(text(point[0]) + "|" + text(point[1]));
      }

      return result;
   }

   private static String text(VSFieldValue value) {
      return value.isNullValueIsObjectNull() ? "null" : value.getFieldValue().getValue();
   }

   private int findRow(VSDataSet data, String g, String v) {
      for(int i = 0; i < data.getRowCount(); i++) {
         if(g.equals(data.getData("G", i)) && v.equals(data.getData("V", i))) {
            return i;
         }
      }

      fail("no row " + g + "/" + v);
      return -1;
   }

   private VSDataSet createData(Object[][] values) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "G", "V", "M" });
      rows.addAll(Arrays.asList(values));

      SummaryFilter summary = new SummaryFilter(
         new SortFilter(new DefaultTableLens(rows.toArray(new Object[0][])), new int[] { 0, 1 },
                        new boolean[] { true, true }),
         new int[] { 0, 1 }, new int[] { 2 }, new SumFormula(), null);
      summary.setGroupOrder(0, new SortOrder(XConstants.SORT_ASC));
      summary.setGroupOrder(1, new SortOrder(XConstants.SORT_ASC));
      summary.setTopN(0, 0, 2, false, false, true);
      summary.setTopN(1, 0, 2, false, false, true);

      return new VSDataSet(summary, new VSDataRef[] { dimension("G"), dimension("V") });
   }

   private VSDimensionRef dimension(String name) {
      VSDimensionRef ref = new VSDimensionRef();
      ref.setDataRef(new AttributeRef(name));
      ref.setDataType(XSchema.STRING);
      ref.setOrder(XConstants.SORT_ASC);
      ref.setRankingOptionValue(XCondition.TOP_N + "");
      ref.setRankingNValue("2");
      ref.setGroupOthersValue("true");
      return ref;
   }
}
