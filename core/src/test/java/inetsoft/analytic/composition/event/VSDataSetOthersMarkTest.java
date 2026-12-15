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
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83878 (round 2). Show Details of a mark is exactly the base rows the mark sums, for the
 * hierarchical (treemap) nodes, for a bar that is Others of one dimension and a value that is
 * Others in another group, and for the axis labels of a nested axis.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSDataSetOthersMarkTest {
   // G, V, M. G ranks C, B on top, A, D and the NULL group are Others. The top V of A are abc,
   // def, of B null, '', of C c1, c2, of D d1, d2, of the NULL group p, q.
   private static final Object[][] ROWS = {
      { "A", "abc", 30 }, { "A", "def", 20 }, { "A", "", 1 }, { "A", null, 1 },
      { "A", "null", 1 },
      { "B", "xyz", 31 }, { "B", "", 50 }, { "B", null, 60 }, { "B", "uvw", 1 },
      { "C", "c1", 100 }, { "C", "c2", 90 }, { "C", "", 1 },
      { "D", "d1", 10 }, { "D", "d2", 9 }, { "D", null, 2 }, { "D", "abc", 1 },
      { "D", "Others", 1 },
      { null, "p", 3 }, { null, "q", 2 }
   };

   private static final Set<String> OTHERS_OTHERS = Set.of(
      "'A'|''", "'A'|<null>", "'A'|'null'", "'D'|<null>", "'D'|'abc'", "'D'|'Others'");

   private static final Set<String> GROUPS = Set.of("'A'", "'D'", "<null>");

   // ----- INDEX: path, the data region

   @Test
   void othersOthersBar() {
      assertEquals(OTHERS_OTHERS, indexPoints(ROWS, "Others", "Others", false, null));
   }

   @Test
   void othersOthersTreemapLeaf() {
      assertEquals(OTHERS_OTHERS,
                   indexPoints(ROWS, "Others", "Others", true, Set.of("G", "V")));
      assertEquals(OTHERS_OTHERS, indexPoints(ROWS, "Others", "Others", true, null));
   }

   @Test
   void othersOfOneGroupWithAValueThatIsOthersInAnotherGroup() {
      // abc is top in A, Others in D: only (A,abc) is summed by Others/abc
      Set<String> expected = Set.of("'A'|'abc'");

      assertEquals(expected, indexPoints(ROWS, "Others", "abc", false, null));
      assertEquals(expected, indexPoints(ROWS, "Others", "abc", true, Set.of("G", "V")));
   }

   @Test
   void treemapParentIsTheUnionOfItsRowsWhateverRowWasClicked() {
      // the parent is not a row of the data set, any of its leaf rows can be the INDEX row
      for(String v : new String[] { "abc", "def", "Others", "d1", "p", "q" }) {
         assertEquals(GROUPS, indexPoints(ROWS, "Others", v, true, Set.of("G")), v);
      }
   }

   @Test
   void topGroupParentKeepsItsLiteralValue() {
      // no Others in the node: unchanged, G is the literal B (V is dropped by the caller)
      Set<String> points = indexPoints(ROWS, "B", "Others", true, Set.of("G"));
      assertFalse(points.isEmpty());
      assertTrue(points.stream().allMatch(p -> p.startsWith("'B'|")), points.toString());
   }

   @Test
   void othersValueOfTopGroupIsOnlyTheOthersOfThatGroup() {
      assertEquals(Set.of("'B'|'xyz'", "'B'|'uvw'"), indexPoints(ROWS, "B", "Others", false, null));
      assertEquals(Set.of("'B'|'xyz'", "'B'|'uvw'"),
                   indexPoints(ROWS, "B", "Others", true, Set.of("G", "V")));
      assertEquals(Set.of("'C'|''"), indexPoints(ROWS, "C", "Others", false, null));
   }

   @Test
   void independentOfInputOrder() {
      List<Object[]> rows = new ArrayList<>(Arrays.asList(ROWS));
      Collections.shuffle(rows, new Random(83878));
      Object[][] shuffled = rows.toArray(new Object[0][]);

      assertEquals(OTHERS_OTHERS, indexPoints(shuffled, "Others", "Others", true,
                                              Set.of("G", "V")));
      assertEquals(Set.of("'A'|'abc'"), indexPoints(shuffled, "Others", "abc", false, null));
      assertEquals(GROUPS, indexPoints(shuffled, "Others", "def", true, Set.of("G")));
   }

   @Test
   void threeLevelTreemapParents() {
      // H is a plain dimension, G and V are Top 2 + Others inside each H
      Object[][] rows = {
         { "h1", "A", "abc", 30 }, { "h1", "A", "x", 1 },
         { "h1", "B", "b1", 100 }, { "h1", "B", "b2", 90 },
         { "h1", "C", "c1", 80 }, { "h1", "C", "c2", 70 }, { "h1", "C", "c3", 1 },
         { "h1", "D", "d1", 5 },
         { "h2", "A", "a1", 5 }, { "h2", "B", "b1", 4 }
      };
      VSDataSet data = createData3(rows);
      String[] hdrs = { "H", "G", "V" };

      // G=Others under h1 covers A and D; h2 has no Others
      int row = findRow(data, "h1", "Others", "x");
      assertEquals(Set.of("'h1'|'A'", "'h1'|'D'"),
                   points(data.getFieldValues(row, hdrs, hdrs, true, true, Set.of("H", "G"))));
      row = findRow(data, "h1", "Others", "abc");
      assertEquals(Set.of("'h1'|'A'", "'h1'|'D'"),
                   points(data.getFieldValues(row, hdrs, hdrs, true, true, Set.of("H", "G"))));

      // the leaf of h1/Others/x and a group that has its own Others
      assertEquals(Set.of("'h1'|'A'|'x'"),
                   points(data.getFieldValues(findRow(data, "h1", "Others", "x"), hdrs, hdrs, true,
                                              true, Set.of("H", "G", "V"))));
      assertEquals(Set.of("'h1'|'C'|'c3'"),
                   points(data.getFieldValues(findRow(data, "h1", "C", "Others"), hdrs, hdrs, true,
                                              true, Set.of("H", "G", "V"))));
   }

   @Test
   void singleOthersDimensionKeepsItsPoints() {
      // Top N on G only: Others/abc is (A,abc) and (D,abc)
      VSDataSet data = createData(ROWS, true, false);
      int row = findRow(data, "Others", "abc");
      assertEquals(Set.of("'A'|'abc'", "'D'|'abc'"),
                   points(data.getFieldValues(row, new String[] { "G", "V" },
                                              new String[] { "G", "V" }, true, false)));
      // Top N on V only: Others of V under each G
      data = createData(ROWS, false, true);
      row = findRow(data, "B", "Others");
      assertEquals(Set.of("'B'|'xyz'", "'B'|'uvw'"),
                   points(data.getFieldValues(row, new String[] { "G", "V" },
                                              new String[] { "G", "V" }, true, false)));
   }

   @Test
   void noBaseRowsKeepsTheOldWay() {
      // no Top N: nothing is retained, the old reconstruction is used and does not fail
      VSDataSet data = createData(new Object[][] { { "A", "x", 1 }, { "Others", "y", 2 } },
                                  false, false);
      int row = findRow(data, "Others", "y");
      assertNotNull(data.getFieldValues(row, new String[] { "G", "V" }, new String[] { "G", "V" },
                                        true, false));
      assertNotNull(data.getFieldValues(row, new String[] { "G", "V" }, new String[] { "G", "V" },
                                        true, true, Set.of("G")));
      assertNull(data.getOthersLabelPoints(List.of("G"), Arrays.asList("Others")));
   }

   // ----- VALUE: path, the axis labels, through ChartVSSelectionUtil

   @Test
   void nestedAxisInnerOthersUnderOuterOthers() {
      VSDataSet data = createData(ROWS, true, true);
      int row = findRow(data, "Others", "Others");
      Set<String> points = labelPoints(data, "V^VALUE:Others^INDEX:" + row +
                                       "^AND^G^VALUE:Others");

      assertEquals(OTHERS_OTHERS, points);
      assertTrue(points.contains("'D'|'abc'"));
   }

   @Test
   void nestedAxisInnerOthersUnderTopGroup() {
      VSDataSet data = createData(ROWS, true, true);
      int row = findRow(data, "B", "Others");

      assertEquals(Set.of("'B'|'xyz'", "'B'|'uvw'"),
                   labelPoints(data, "V^VALUE:Others^INDEX:" + row + "^AND^G^VALUE:B"));
   }

   @Test
   void nestedAxisInnerTopValueUnderOuterOthers() {
      VSDataSet data = createData(ROWS, true, true);
      int row = findRow(data, "Others", "abc");

      assertEquals(Set.of("'A'|'abc'"),
                   labelPoints(data, "V^VALUE:abc^INDEX:" + row + "^AND^G^VALUE:Others"));
   }

   @Test
   void outerAxisLabelDoesNotDependOnTheIndexRow() {
      VSDataSet data = createData(ROWS, true, true);

      for(String v : new String[] { "abc", "Others", "d1", "def", "p" }) {
         int row = findRow(data, "Others", v);
         // the top groups B, C are never members of the Others of G
         assertEquals(GROUPS, labelPoints(data, "G^VALUE:Others^INDEX:" + row), v);
      }
   }

   @Test
   void innerLabelWithoutParentLabelIsNotScopedByTheIndexRow() {
      // includeParent=false: the label V=Others is the union of the Others of V in all groups,
      // whatever the INDEX row; the top V of a group are never in it. Bug #84131: the points
      // are the (G, V) of the base rows, V alone would select the V of the other groups too.
      VSDataSet data = createData(ROWS, true, true);
      Set<String> expected = Set.of("'B'|'xyz'", "'B'|'uvw'", "'C'|''", "'A'|''", "'A'|<null>",
                                    "'A'|'null'", "'D'|<null>", "'D'|'abc'", "'D'|'Others'");

      for(String[] r : new String[][] { { "B", "Others" }, { "Others", "Others" },
                                        { "C", "Others" } })
      {
         int row = findRow(data, r[0], r[1]);
         assertEquals(expected, labelPoints(data, "V^VALUE:Others^INDEX:" + row), r[0]);
      }
   }

   @Test
   void literalLabelsAreNotOthers() {
      VSDataSet data = createData(ROWS, true, true);
      // a label without Others keeps the old way, the null label is null
      assertEquals(Set.of("'A'|'abc'"),
                   labelPoints(data, "V^VALUE:abc^INDEX:" + findRow(data, "Others", "abc") +
                               "^AND^G^VALUE:Others"));
      assertEquals(Set.of("'B'|<null>"),
                   labelPoints(data, "V^VALUE:" + Tool.FAKE_NULL + "^INDEX:0^AND^G^VALUE:B"));
      assertEquals(Set.of("'B'|''"), labelPoints(data, "V^VALUE:^INDEX:0^AND^G^VALUE:B"));
   }

   // ----- bug #84131, a legend (or an axis label without its ancestors) selects Others by its own
   // column; the points are the correlated (G, V) of the base rows, not the V of all the groups

   @Test
   void legendOthersKeepsTheOuterGroup() {
      VSDataSet data = createData(ROWS, true, true);
      Set<String> expected = new HashSet<>(OTHERS_OTHERS);
      expected.addAll(Set.of("'B'|'xyz'", "'B'|'uvw'", "'C'|''"));

      assertEquals(expected, points(data.getOthersLabelPoints(List.of("V"),
                                                              Arrays.asList("Others"))));
      // a label that carries all its ancestors is the same as before
      assertEquals(OTHERS_OTHERS, points(data.getOthersLabelPoints(
         List.of("G", "V"), Arrays.asList("Others", "Others"))));
   }

   @Test
   void legendOthersWithOnlyTheInnerDimensionRanked() {
      // Top N on V only: the Others of V are the Others inside each G
      VSDataSet data = createData(ROWS, false, true);
      Set<String> expected = Set.of("'A'|''", "'A'|<null>", "'A'|'null'", "'B'|'xyz'",
                                    "'B'|'uvw'", "'C'|''", "'D'|<null>", "'D'|'abc'",
                                    "'D'|'Others'");

      assertEquals(expected, points(data.getOthersLabelPoints(List.of("V"),
                                                              Arrays.asList("Others"))));
   }

   @Test
   void legendOthersOfTheOuterDimensionIsUnchanged() {
      // G is the outer group, nothing is added to it
      VSDataSet data = createData(ROWS, true, true);

      assertEquals(GROUPS, points(data.getOthersLabelPoints(List.of("G"),
                                                            Arrays.asList("Others"))));
   }

   @Test
   void legendValueThatIsNotOthersKeepsTheOldWay() {
      VSDataSet data = createData(ROWS, true, true);
      assertNull(data.getOthersLabelPoints(List.of("V"), Arrays.asList("abc")));
   }

   // ----- helpers

   private Set<String> indexPoints(Object[][] rows, String g, String v, boolean hier,
                                   Set<String> treeFields)
   {
      VSDataSet data = createData(rows, true, true);
      String[] hdrs = { "G", "V" };
      return points(data.getFieldValues(findRow(data, g, v), hdrs, hdrs, true, hier,
                                        treeFields));
   }

   private Set<String> labelPoints(VSDataSet data, String selected) {
      VSChartDimensionRef g = new VSChartDimensionRef();
      g.setGroupColumnValue("G");
      g.setDataType(XSchema.STRING);
      VSChartDimensionRef v = new VSChartDimensionRef();
      v.setGroupColumnValue("V");
      v.setDataType(XSchema.STRING);
      ColumnSelection columns = new ColumnSelection();

      for(String name : new String[] { "G", "V" }) {
         ColumnRef col = new ColumnRef(new AttributeRef(null, name));
         col.setDataType(XSchema.STRING);
         columns.addAttribute(col);
      }

      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(g);
      info.addXField(v);
      info.update(new Viewsheet(), columns, false, null, null, null);

      VSSelection selection = ChartVSSelectionUtil.getVSSelection(
         selected, data, null, data, false, info, false, null, true, false, false);
      Set<String> result = new HashSet<>();

      for(int i = 0; i < selection.getPointCount(); i++) {
         result.add(point(selection.getPoint(i)));
      }

      assertEquals(selection.getPointCount(), result.size(), "duplicate points");
      return result;
   }

   private static Set<String> points(VSFieldValue[][] pts) {
      Set<String> result = new HashSet<>();

      for(VSFieldValue[] pt : pts) {
         VSPoint point = new VSPoint();

         for(VSFieldValue value : pt) {
            point.addValue(value);
         }

         result.add(point(point));
      }

      assertEquals(pts.length, result.size(), "duplicate points");
      return result;
   }

   /** A point as "g|v", the values quoted, NULL as &lt;null&gt;. */
   private static String point(VSPoint point) {
      StringBuilder buf = new StringBuilder();

      // in the order of the dimensions, whatever the order of the values in the point
      for(String name : new String[] { "H", "G", "V" }) {
         VSFieldValue value = point.getValue(name);

         if(value == null) {
            continue;
         }

         if(buf.length() > 0) {
            buf.append('|');
         }

         buf.append(value.isNullValueIsObjectNull() ? "<null>" :
                       "'" + value.getFieldValue().getValue() + "'");
      }

      return buf.toString();
   }

   private int findRow(VSDataSet data, String g, String v) {
      return findRow(data, new String[] { "G", "V" }, new String[] { g, v });
   }

   private int findRow(VSDataSet data, String h, String g, String v) {
      return findRow(data, new String[] { "H", "G", "V" }, new String[] { h, g, v });
   }

   private int findRow(VSDataSet data, String[] cols, String[] values) {
      for(int i = 0; i < data.getRowCount(); i++) {
         boolean match = true;

         for(int c = 0; c < cols.length; c++) {
            match = match && values[c].equals(data.getData(cols[c], i));
         }

         if(match) {
            return i;
         }
      }

      fail("no row " + Arrays.toString(values));
      return -1;
   }

   private VSDataSet createData(Object[][] values, boolean topG, boolean topV) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "G", "V", "M" });
      rows.addAll(Arrays.asList(values));

      SummaryFilter summary = new SummaryFilter(
         new SortFilter(new DefaultTableLens(rows.toArray(new Object[0][])), new int[] { 0, 1 },
                        new boolean[] { true, true }),
         new int[] { 0, 1 }, new int[] { 2 }, new SumFormula(), null);
      summary.setGroupOrder(0, new SortOrder(XConstants.SORT_ASC));
      summary.setGroupOrder(1, new SortOrder(XConstants.SORT_ASC));

      if(topG) {
         summary.setTopN(0, 0, 2, false, false, true);
      }

      if(topV) {
         summary.setTopN(1, 0, 2, false, false, true);
      }

      return new VSDataSet(summary, new VSDataRef[] {
         dimension("G", topG), dimension("V", topV) });
   }

   private VSDataSet createData3(Object[][] values) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "H", "G", "V", "M" });
      rows.addAll(Arrays.asList(values));

      SummaryFilter summary = new SummaryFilter(
         new SortFilter(new DefaultTableLens(rows.toArray(new Object[0][])),
                        new int[] { 0, 1, 2 }, new boolean[] { true, true, true }),
         new int[] { 0, 1, 2 }, new int[] { 3 }, new SumFormula(), null);

      for(int i = 0; i < 3; i++) {
         summary.setGroupOrder(i, new SortOrder(XConstants.SORT_ASC));
      }

      summary.setTopN(1, 0, 2, false, false, true);
      summary.setTopN(2, 0, 2, false, false, true);

      return new VSDataSet(summary, new VSDataRef[] {
         dimension("H", false), dimension("G", true), dimension("V", true) });
   }

   private VSDimensionRef dimension(String name, boolean top) {
      VSDimensionRef ref = new VSDimensionRef();
      ref.setDataRef(new AttributeRef(name));
      ref.setDataType(XSchema.STRING);
      ref.setOrder(XConstants.SORT_ASC);

      if(top) {
         ref.setRankingOptionValue(XCondition.TOP_N + "");
         ref.setRankingNValue("2");
         ref.setGroupOthersValue("true");
      }

      return ref;
   }
}
