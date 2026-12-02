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

import inetsoft.report.StyleConstants;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Top N / Bottom N on a crosstab row or column dimension, with and without "Group all others
 * together", compared with independent computations over the base table.
 *
 * <ul>
 * <li>With Others: the groups outside the top N are relabeled "Others" in a copy of the base
 * table and aggregated by a plain crosstab; every cell of the Top N crosstab (details,
 * Others, subtotals, grand totals) must equal the cell of that crosstab.</li>
 * <li>Without Others: a detail cell must equal the cell of the crosstab of all rows; a
 * total must equal the total of all rows, or, when "aggregate top N only" is on, of the rows
 * that stayed in the top N.</li>
 * </ul>
 *
 * The ranking is by Sum of the first measure within the parent group (rows: within the outer
 * dimension; columns: within the year), computed here with a plain loop. The wiring is the one
 * AbstractCrosstabVSAQuery uses: setRowTopN / setColTopN with the ranking's group-others flag
 * and setAggregateTopN.
 *
 * Callers: CrosstabVSAQuery (viewer crosstab) through AbstractCrosstabVSAQuery:1097 and 1100;
 * the Others on an outer dimension is not offered by the binding editor and not covered.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CrossTabFilterTopNTest {
   // columns: 0 Outer, 1 Cat, 2 Year, 3 Month, 4..8 measures
   private static final String[] MEASURES = { "Sum", "Count", "Avg", "Max", "Min" };
   private static final int CAT = 1;
   private static final int MONTH = 3;

   // ---- values ----

   static Stream<Arguments> rowConfigs() {
      List<Arguments> list = new ArrayList<>();

      for(int rl = 1; rl <= 2; rl++) {
         for(int cl = 1; cl <= 2; cl++) {
            for(int n : new int[] { 1, 3 }) {
               for(boolean reverse : new boolean[] { false, true }) {
                  for(boolean others : new boolean[] { true, false }) {
                     for(boolean aggTopN : new boolean[] { false, true }) {
                        list.add(Arguments.of(
                           rl, cl, n, reverse, others, aggTopN));
                     }
                  }
               }
            }
         }
      }

      return list.stream();
   }

   /** Top N on the innermost row dimension. */
   @ParameterizedTest(name = "rows={0} cols={1} n={2} bottom={3} others={4} aggregateTopN={5}")
   @MethodSource("rowConfigs")
   void rowTopNMatchesTheIndependentComputation(int rowLevels, int colLevels, int n,
                                                boolean reverse, boolean others, boolean aggTopN)
   {
      List<Object[]> rows = baseRows();
      boolean parentLevel = rowLevels == 2;
      Map<String, Set<Object>> kept = keptGroups(rows, CAT, 0, n, reverse, parentLevel);
      Map<String, Object> actual =
         cells(build(rows, rowLevels, colLevels, n, null, reverse, others, aggTopN));
      Map<String, Object> expected = new TreeMap<>();

      if(others) {
         expected = cells(build(relabelOthers(rows, CAT, kept, 0, parentLevel), rowLevels,
                                colLevels, null, null, false, false, false));
      }
      else {
         Map<String, Object> all = cells(build(rows, rowLevels, colLevels, null, null, false,
                                               false, false));
         Map<String, Object> top = cells(build(onlyKept(rows, CAT, kept, 0, parentLevel),
                                               rowLevels, colLevels, null, null, false, false, false));

         for(String key : actual.keySet()) {
            boolean total = isTotal(key, rowLevels, colLevels);
            expected.put(key, (total && aggTopN ? top : all).get(key));
         }
      }

      assertSame(expected, actual);
   }

   static Stream<Arguments> columnConfigs() {
      List<Arguments> list = new ArrayList<>();

      for(int rl = 1; rl <= 2; rl++) {
         for(int cl = 1; cl <= 2; cl++) {
            for(int n : new int[] { 1, 3 }) {
               for(boolean reverse : new boolean[] { false, true }) {
                  for(boolean aggTopN : new boolean[] { false, true }) {
                     list.add(Arguments.of(
                        rl, cl, n, reverse, aggTopN));
                  }
               }
            }
         }
      }

      return list.stream();
   }

   /** Top N on the innermost column dimension, without Others. */
   @ParameterizedTest(name = "rows={0} cols={1} n={2} bottom={3} aggregateTopN={4}")
   @MethodSource("columnConfigs")
   void columnTopNMatchesTheIndependentComputation(int rowLevels, int colLevels, int n,
                                                   boolean reverse, boolean aggTopN)
   {
      List<Object[]> rows = baseRows();
      boolean parentLevel = colLevels == 2;
      Map<String, Set<Object>> kept = keptGroups(rows, MONTH, 2, n, reverse, parentLevel);
      Map<String, Object> actual =
         cells(build(rows, rowLevels, colLevels, null, n, reverse, false, aggTopN));
      Map<String, Object> all = cells(build(rows, rowLevels, colLevels, null, null, false, false,
                                            false));
      Map<String, Object> top = cells(build(onlyKept(rows, MONTH, kept, 2, parentLevel),
                                            rowLevels, colLevels, null, null, false, false, false));
      Map<String, Object> expected = new TreeMap<>();

      for(String key : actual.keySet()) {
         boolean total = isTotal(key, rowLevels, colLevels);
         // a row whose data all lies in removed columns stays as an empty row; it is not in the
         // crosstab of the kept rows
         Map<String, Object> source = total && aggTopN ? top : all;
         expected.put(key, source.containsKey(key) ? source.get(key) : actual.get(key));
      }

      assertSame(expected, actual);
   }

   /** Top N with Others on the innermost column dimension. */
   @ParameterizedTest(name = "rows={0} cols={1} n={2} bottom={3} aggregateTopN={4}")
   @MethodSource("columnConfigs")
   void columnOthersMatchTheIndependentComputation(int rowLevels, int colLevels, int n,
                                                   boolean reverse, boolean aggTopN)
   {
      List<Object[]> rows = baseRows();
      boolean parentLevel = colLevels == 2;
      Map<String, Set<Object>> kept = keptGroups(rows, MONTH, 2, n, reverse, parentLevel);
      Map<String, Object> actual =
         cells(build(rows, rowLevels, colLevels, null, n, reverse, true, aggTopN));
      Map<String, Object> expected =
         cells(build(relabelOthers(rows, MONTH, kept, 2, parentLevel), rowLevels, colLevels, null,
                     null, false, false, false));

      assertSame(expected, actual);
   }

   /** The Others group is the last row, after every kept group of its parent. */
   @ParameterizedTest(name = "rows={0}")
   @ValueSource(ints = { 1, 2 })
   void othersIsTheLastRowOfItsGroup(int rowLevels) {
      CrossTabFilter f = build(baseRows(), rowLevels, 1, 2, null, false, true, false);
      List<String> labels = new ArrayList<>();

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         CrossFilter.Tuple tuple = f.getRowTuple(r);

         if(tuple.size() == rowLevels) {
            labels.add(tuple instanceof CrossFilter.MergedTuple ? "Others" : "detail");
         }
         else if(tuple.size() > 0) {
            labels.add("subtotal");
         }
      }

      for(int i = 0; i < labels.size(); i++) {
         if("Others".equals(labels.get(i))) {
            assertTrue(i + 1 == labels.size() || !"detail".equals(labels.get(i + 1)),
                       "a detail row follows Others: " + labels);
         }
      }

      assertTrue(labels.contains("Others"), labels.toString());
   }

   // ---- where the Others row goes ----

   /**
    * Cat x1..x6 with totals 500, 40, 300, 20, 100, 60: the top two are x1 (500) and x3 (300), the
    * Others group is 220.
    */
   private static List<String> orderOfRows(boolean sortOthersLast, Boolean sortByValueAscending) {
      Object[][] data = {
         { "Cat", "Month", "V" },
         { "x1", "m1", 500.0 }, { "x2", "m1", 40.0 }, { "x3", "m1", 300.0 },
         { "x4", "m1", 20.0 }, { "x5", "m1", 100.0 }, { "x6", "m1", 60.0 }
      };
      CrossTabFilter f = new CrossTabFilter(new DefaultTableLens(data), new int[] { 0 },
                                            new int[] { 1 }, new int[] { 2 },
                                            new Formula[] { new SumFormula() });
      f.setRowHeaders(List.of("Cat"));
      f.setColHeaders(List.of("Month"));
      f.setSuppressRowGrandTotal(true);
      f.setSuppressColumnGrandTotal(true);
      f.setSummarySideBySide(true);
      f.setAggregateTopN(true);
      f.setRowTopN(0, 0, 2, false, true);
      f.setSortOthersLast(sortOthersLast);

      if(sortByValueAscending != null) {
         f.setRowSortByValInfo(0, 0, sortByValueAscending);
      }

      f.moreRows(Integer.MAX_VALUE);
      List<String> rows = new ArrayList<>();

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         Object[] tuple = f.getRowTuple(r).getRow();
         rows.add(tuple[0] + "=" + ((Number) f.getObject(r, f.getHeaderColCount())).intValue());
      }

      return rows;
   }

   @ParameterizedTest(name = "sortByValueAscending={0}")
   @ValueSource(strings = { "none", "asc", "desc" })
   void othersIsLastWhenSortOthersLastIsOn(String sort) {
      List<String> rows = orderOfRows(true, sortFlag(sort));

      assertEquals("Others=220", rows.get(rows.size() - 1), rows.toString());
      assertEquals(3, rows.size());
   }

   /** With the option off, Others is sorted by its value like any group. */
   @Test
   void othersIsSortedByValueWhenSortOthersLastIsOff() {
      assertEquals(List.of("Others=220", "x3=300", "x1=500"), orderOfRows(false, true));
      assertEquals(List.of("x1=500", "x3=300", "Others=220"), orderOfRows(false, false));
   }

   /** With the option off and no sort by value, the label "Others" is sorted as a label. */
   @Test
   void othersIsSortedByItsLabelWhenSortOthersLastIsOffAndThereIsNoSortByValue() {
      assertEquals(List.of("Others=220", "x1=500", "x3=300"), orderOfRows(false, null));
   }

   private static Boolean sortFlag(String sort) {
      return "none".equals(sort) ? null : "asc".equals(sort);
   }

   // ---- cells without data ----

   private static CrossTabFilter emptyCellCrosstab(Integer n, boolean others, boolean aggTopN,
                                                   boolean fillZero)
   {
      // the cell a2 x m1 has no base row
      Object[][] data = {
         { "Cat", "Month", "Sales", "Qty", "Dc", "Pr", "Hi", "Lo" },
         { "a1", "m1", 10.0, 1.0, 1.0, 5.0, 7.0, 3.0 },
         { "a1", "m1", 20.0, 2.0, 2.0, 6.0, 8.0, 4.0 },
         { "a2", "m2", 30.0, 3.0, 3.0, 7.0, 9.0, 5.0 },
         { "a3", "m1", 40.0, 4.0, 4.0, 8.0, 1.0, 2.0 }
      };
      CrossTabFilter f = new CrossTabFilter(
         new DefaultTableLens(data), new int[] { 0 }, new int[] { 1 },
         new int[] { 2, 3, 4, 5, 6, 7 },
         new Formula[] { new SumFormula(), new CountFormula(), new DistinctCountFormula(),
                         new AverageFormula(), new MaxFormula(), new MinFormula() });
      f.setRowHeaders(List.of("Cat"));
      f.setColHeaders(List.of("Month"));
      f.setSuppressRowGrandTotal(false);
      f.setSuppressColumnGrandTotal(false);
      f.setSummarySideBySide(true);
      f.setFillBlankWithZero(fillZero);
      f.setAggregateTopN(aggTopN);

      if(n != null) {
         f.setRowTopN(0, 0, n, false, others);
      }

      f.moreRows(Integer.MAX_VALUE);
      return f;
   }

   /** The value of the empty cell a2 x m1 for the measure with the data path name. */
   private static Object emptyCell(CrossTabFilter f, String measure) {
      TableDataDescriptor desc = f.getDescriptor();
      int row = -1;

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         if("[a2]".equals(Arrays.toString(f.getRowTuple(r).getRow()))) {
            row = r;
         }
      }

      assertTrue(row >= 0, "the row a2 must exist");

      for(int c = f.getHeaderColCount(); c < f.getColCount(); c++) {
         if("[m1]".equals(Arrays.toString(f.getColTuple(c).getRow())) &&
            measure.equals(lastPath(desc.getCellDataPath(row, c))))
         {
            return f.getObject(row, c);
         }
      }

      throw new AssertionError("no cell for " + measure);
   }

   private static final String[] ALL = { "Sales", "Qty", "Dc", "Pr", "Hi", "Lo" };
   private static final String[] COUNTS = { "Qty", "Dc" };
   private static final String[] OTHERS_SAFE = { "Sales", "Pr", "Hi", "Lo" };

   static Stream<Arguments> emptyCellOptions() {
      return Stream.of(
         Arguments.of(null, false, false),
         Arguments.of(100, false, false),
         Arguments.of(100, true, false),
         Arguments.of(100, false, true),
         Arguments.of(100, true, true));
   }

   /**
    * Cells without data are blank for Sum, Average, Max and Min: without Top N, with a Top N that
    * keeps everything, with Others and with "aggregate top N" (which the viewer always sets).
    */
   @ParameterizedTest(name = "topN={0} others={1} aggregateTopN={2}")
   @MethodSource("emptyCellOptions")
   void emptyCellsOfTheNonCountFormulasAreBlank(Integer n, boolean others, boolean aggTopN) {
      CrossTabFilter f = emptyCellCrosstab(n, others, aggTopN, false);

      for(String measure : OTHERS_SAFE) {
         assertNull(emptyCell(f, measure), measure);
      }
   }

   /**
    * Without a Top N, and with one that does not aggregate top N or group Others, Count is blank,
    * as for every other formula (Bug #82226: a Count of a cell without rows is blank).
    */
   @ParameterizedTest(name = "topN={0}")
   @ValueSource(ints = { 0, 100 })
   void emptyCountCellsAreBlankWithoutAggregateTopNOrOthers(int n) {
      CrossTabFilter f = emptyCellCrosstab(n == 0 ? null : n, false, false, false);

      for(String measure : COUNTS) {
         assertNull(emptyCell(f, measure), measure);
      }
   }

   /**
    * Count and Count Distinct give the same value in a cell without data with and without a Top N:
    * blank, like every other formula. Bug #82226: with Others, or with "aggregate top N" (always on
    * in the viewer), the cell held an empty formula clone that read 0.
    */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void emptyCountCellsAreTheSameWithAndWithoutTopN(boolean others, boolean aggTopN) {
      CrossTabFilter withoutTopN = emptyCellCrosstab(null, false, false, false);
      CrossTabFilter withTopN = emptyCellCrosstab(100, others, aggTopN, false);

      for(String measure : COUNTS) {
         assertNull(emptyCell(withoutTopN, measure), measure);
         assertEquals(emptyCell(withoutTopN, measure), emptyCell(withTopN, measure), measure);
      }
   }

   static Stream<Arguments> emptyCountOptions() {
      return Stream.of(
         Arguments.of(true, false),
         Arguments.of(false, true),
         Arguments.of(true, true));
   }

   /** "Fill blank with zero" turns every empty cell into 0, with or without Top N. */
   @ParameterizedTest(name = "topN={0} others={1} aggregateTopN={2}")
   @MethodSource("emptyCellOptions")
   void fillBlankWithZeroFillsEveryEmptyCell(Integer n, boolean others, boolean aggTopN) {
      CrossTabFilter f = emptyCellCrosstab(n, others, aggTopN, true);

      for(String measure : ALL) {
         Object value = emptyCell(f, measure);
         assertInstanceOf(Number.class, value, measure);
         assertEquals(0.0, ((Number) value).doubleValue(), measure);
      }
   }

   // ---- Bug #82226: cells without rows after the Top N ----

   // Nul is null on every row; the groups are ranked by Sales:
   // Top 2 rows = a1, a2; Others = a3, a4, a5. m2 only has a3 and m3 only has a4, a5.
   private static final Object[][] SPARSE = {
      { "Cat", "Month", "Sales", "Qty", "Nul" },
      { "a1", "m1", 100.0, 1.0, null },
      { "a2", "m1", 90.0, 1.0, null },
      { "a3", "m2", 80.0, 1.0, null },
      { "a4", "m3", 20.0, 1.0, null },
      { "a5", "m3", 10.0, 1.0, null }
   };

   private static CrossTabFilter sparseCrosstab(Integer n, boolean others, boolean aggTopN,
                                                boolean fillZero)
   {
      CrossTabFilter f = new CrossTabFilter(
         new DefaultTableLens(SPARSE), new int[] { 0 }, new int[] { 1 }, new int[] { 2, 3, 4 },
         new Formula[] { new SumFormula(), new CountFormula(), new CountFormula() });
      f.setRowHeaders(List.of("Cat"));
      f.setColHeaders(List.of("Month"));
      f.setSuppressRowGrandTotal(false);
      f.setSuppressColumnGrandTotal(false);
      f.setSummarySideBySide(true);
      f.setFillBlankWithZero(fillZero);
      f.setAggregateTopN(aggTopN);
      f.setSortOthersLast(true);

      if(n != null) {
         f.setRowTopN(0, 0, n, false, others);
      }

      f.moreRows(Integer.MAX_VALUE);
      return f;
   }

   /** The cell of the row tuple (e.g. "[a1]", "[]" for the total) x column tuple x measure. */
   private static Object cellOf(CrossTabFilter f, String row, String col, String measure) {
      TableDataDescriptor desc = f.getDescriptor();

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         if(!row.equals(Arrays.toString(f.getRowTuple(r).getRow()))) {
            continue;
         }

         for(int c = f.getHeaderColCount(); c < f.getColCount(); c++) {
            if(col.equals(Arrays.toString(f.getColTuple(c).getRow())) &&
               measure.equals(lastPath(desc.getCellDataPath(r, c))))
            {
               return f.getObject(r, c);
            }
         }
      }

      throw new AssertionError("no cell " + row + " x " + col + " " + measure);
   }

   private static double num(Object value) {
      assertInstanceOf(Number.class, value);
      return ((Number) value).doubleValue();
   }

   /** The grand total cell that lost every row to the Top N is blank for Count, not 0. */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void grandTotalCellEmptiedByTheTopNIsBlank(boolean others, boolean aggTopN) {
      CrossTabFilter withoutTopN = sparseCrosstab(null, false, false, false);
      CrossTabFilter f = sparseCrosstab(2, others, aggTopN, false);

      assertEquals(2.0, num(cellOf(withoutTopN, "[]", "[m3]", "Qty")));

      if(aggTopN && !others) {
         // aggregate top N only: the total counts the kept rows a1, a2, which have no m3 row
         assertNull(cellOf(f, "[]", "[m3]", "Qty"));
         assertNull(cellOf(f, "[]", "[m3]", "Sales"));
         assertNull(cellOf(f, "[]", "[m2]", "Qty"));
      }

      // the totals over real data are unchanged
      assertEquals(2.0, num(cellOf(f, "[]", "[m1]", "Qty")));
   }

   /** An Others cell whose merged groups have no row is blank for Count, not 0. */
   @ParameterizedTest(name = "aggregateTopN={0}")
   @ValueSource(booleans = { false, true })
   void othersCellWithoutRowsIsBlank(boolean aggTopN) {
      CrossTabFilter f = sparseCrosstab(2, true, aggTopN, false);

      assertNull(cellOf(f, "[Others]", "[m1]", "Qty"));
      assertNull(cellOf(f, "[Others]", "[m1]", "Sales"));
      assertEquals(1.0, num(cellOf(f, "[Others]", "[m2]", "Qty")));
      assertEquals(2.0, num(cellOf(f, "[Others]", "[m3]", "Qty")));
      assertEquals(3.0, num(cellOf(f, "[Others]", "[]", "Qty")));
   }

   private static CrossTabFilter sparseColumnTopN(boolean others, boolean aggTopN) {
      CrossTabFilter f = new CrossTabFilter(
         new DefaultTableLens(SPARSE), new int[] { 0 }, new int[] { 1 }, new int[] { 2, 3, 4 },
         new Formula[] { new SumFormula(), new CountFormula(), new CountFormula() });
      f.setRowHeaders(List.of("Cat"));
      f.setColHeaders(List.of("Month"));
      f.setSuppressRowGrandTotal(false);
      f.setSuppressColumnGrandTotal(false);
      f.setSummarySideBySide(true);
      f.setAggregateTopN(aggTopN);
      f.setSortOthersLast(true);
      // by Sales: m1 = 190 is kept, m2 = 80 and m3 = 30 are Others
      f.setColTopN(0, 0, 1, false, others);
      f.moreRows(Integer.MAX_VALUE);
      return f;
   }

   /**
    * Top 1 (+ Others) on the columns: a row whose rows all lie in the kept month has a blank Count
    * in the Others column, and with "aggregate top N" a row whose rows all lie in removed months has
    * a blank Count in its total column.
    */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void columnTopNCellWithoutRowsIsBlank(boolean others, boolean aggTopN) {
      CrossTabFilter f = sparseColumnTopN(others, aggTopN);

      assertEquals(1.0, num(cellOf(f, "[a1]", "[m1]", "Qty")));

      if(others) {
         assertNull(cellOf(f, "[a1]", "[Others]", "Qty"));
         assertNull(cellOf(f, "[a2]", "[Others]", "Qty"));
         assertNull(cellOf(f, "[a1]", "[Others]", "Sales"));
         assertEquals(1.0, num(cellOf(f, "[a3]", "[Others]", "Qty")));
         assertEquals(3.0, num(cellOf(f, "[]", "[Others]", "Qty")));
         // a row with rows, whose measure is null, still counts 0
         assertEquals(0.0, num(cellOf(f, "[a3]", "[Others]", "Nul")));
      }

      if(aggTopN && !others) {
         // the total column counts only the kept month m1, where a3, a4, a5 have no row
         assertNull(cellOf(f, "[a3]", "[]", "Qty"));
         assertNull(cellOf(f, "[a4]", "[]", "Qty"));
         assertEquals(1.0, num(cellOf(f, "[a1]", "[]", "Qty")));
         assertEquals(2.0, num(cellOf(f, "[]", "[]", "Qty")));
      }
   }

   /** A cell with rows whose measure is null still counts 0, with and without a Top N. */
   @ParameterizedTest(name = "topN={0} others={1} aggregateTopN={2}")
   @MethodSource("emptyCellOptions")
   void cellWithRowsButNullMeasureStillCountsZero(Integer n, boolean others, boolean aggTopN) {
      CrossTabFilter f = sparseCrosstab(n == null ? null : 2, others, aggTopN, false);

      assertEquals(0.0, num(cellOf(f, "[a1]", "[m1]", "Nul")));
      assertEquals(0.0, num(cellOf(f, "[a2]", "[]", "Nul")));
      assertEquals(0.0, num(cellOf(f, "[]", "[m1]", "Nul")));
      assertEquals(0.0, num(cellOf(f, "[]", "[]", "Nul")));
   }

   /** A Top N that keeps every group changes no cell, blank or not. */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void topNThatKeepsEverythingChangesNoCell(boolean others, boolean aggTopN) {
      Map<String, Object> expected = sparseCells(sparseCrosstab(null, false, false, false));
      Map<String, Object> actual = sparseCells(sparseCrosstab(100, others, aggTopN, false));

      assertNull(expected.get("[a1] x [m2] Qty"));
      assertEquals(expected, actual);
   }

   /** "Fill blank with zero" still turns the emptied cells into 0. */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void fillBlankWithZeroFillsTheEmptiedCells(boolean others, boolean aggTopN) {
      CrossTabFilter f = sparseCrosstab(2, others, aggTopN, true);

      assertEquals(0.0, num(cellOf(f, "[a1]", "[m2]", "Qty")));
      if(others) {
         assertEquals(0.0, num(cellOf(f, "[Others]", "[m1]", "Qty")));
      }

      if(aggTopN && !others) {
         assertEquals(0.0, num(cellOf(f, "[]", "[m3]", "Qty")));
      }
   }

   /** A Count shown as a percentage is blank in a cell without rows too. */
   @ParameterizedTest(name = "others={0} aggregateTopN={1}")
   @MethodSource("emptyCountOptions")
   void percentageCountOfACellWithoutRowsIsBlank(boolean others, boolean aggTopN) {
      CountFormula count = new CountFormula();
      count.setPercentageType(StyleConstants.PERCENTAGE_OF_GRANDTOTAL);
      CrossTabFilter f = new CrossTabFilter(
         new DefaultTableLens(SPARSE), new int[] { 0 }, new int[] { 1 }, new int[] { 3 },
         new Formula[] { count });
      f.setRowHeaders(List.of("Cat"));
      f.setColHeaders(List.of("Month"));
      f.setSuppressRowGrandTotal(false);
      f.setSuppressColumnGrandTotal(false);
      f.setSummarySideBySide(true);
      f.setPercentageDirection(StyleConstants.PERCENTAGE_BY_COL);
      f.setAggregateTopN(aggTopN);
      f.setSortOthersLast(true);
      f.setRowTopN(0, 0, 2, false, others);
      f.moreRows(Integer.MAX_VALUE);

      assertNull(cellOf(f, "[a1]", "[m2]", "Qty"));
      assertNotNull(cellOf(f, "[a1]", "[m1]", "Qty"));
   }

   private static Map<String, Object> sparseCells(CrossTabFilter f) {
      Map<String, Object> map = new TreeMap<>();
      TableDataDescriptor desc = f.getDescriptor();

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         for(int c = f.getHeaderColCount(); c < f.getColCount(); c++) {
            map.put(Arrays.toString(f.getRowTuple(r).getRow()) + " x " +
                       Arrays.toString(f.getColTuple(c).getRow()) + " " +
                       lastPath(desc.getCellDataPath(r, c)), f.getObject(r, c));
         }
      }

      return map;
   }

   /**
    * In 1 and 2 level layouts that rank rows (Top 3) or columns (Top 1), no Count cell reads 0:
    * every base row has a Count measure (M2) of 1 to 9, so a Count of 0 is a cell without rows. The
    * column cases include the none-detail column totals (Year) of a 2 level column header.
    */
   @ParameterizedTest(name = "rowLevels={0} colLevels={1} others={2} aggregateTopN={3} columns={4}")
   @MethodSource("layoutOptions")
   void noCountCellReadsZeroInAnyLayout(int rl, int cl, boolean others, boolean aggTopN,
                                        boolean onColumns)
   {
      CrossTabFilter f = onColumns ? build(baseRows(), rl, cl, null, 1, false, others, aggTopN)
         : build(baseRows(), rl, cl, 3, null, false, others, aggTopN);
      int checked = 0;

      for(Map.Entry<String, Object> e : cells(f).entrySet()) {
         if(e.getKey().startsWith("M2 ")) {
            checked++;
            assertFalse(e.getValue() instanceof Number &&
                           ((Number) e.getValue()).doubleValue() == 0, e.getKey());
         }
      }

      assertTrue(checked > 0);
   }

   static Stream<Arguments> layoutOptions() {
      List<Arguments> list = new ArrayList<>();

      for(int rl = 1; rl <= 2; rl++) {
         for(int cl = 1; cl <= 2; cl++) {
            for(boolean others : new boolean[] { false, true }) {
               for(boolean agg : new boolean[] { false, true }) {
                  for(boolean onColumns : new boolean[] { false, true }) {
                     list.add(Arguments.of(rl, cl, others, agg, onColumns));
                  }
               }
            }
         }
      }

      return list.stream();
   }

   // ---- crosstab under test ----

   private static CrossTabFilter build(List<Object[]> rowsIn, int rowLevels, int colLevels,
                                       Integer rowTopN, Integer colTopN, boolean reverse,
                                       boolean others, boolean aggTopN)
   {
      List<Object[]> all = new ArrayList<>();
      all.add(new Object[] { "Outer", "Cat", "Year", "Month", "M1", "M2", "M3", "M4", "M5" });
      all.addAll(rowsIn);
      int[] rows = rowLevels == 1 ? new int[] { CAT } : new int[] { 0, CAT };
      int[] cols = colLevels == 1 ? new int[] { MONTH } : new int[] { 2, MONTH };
      Formula[] formulas = {
         new SumFormula(), new CountFormula(), new AverageFormula(), new MaxFormula(),
         new MinFormula()
      };
      CrossTabFilter f = new CrossTabFilter(new DefaultTableLens(all.toArray(new Object[0][])),
                                            rows, cols, new int[] { 4, 5, 6, 7, 8 }, formulas);
      f.setRowHeaders(rowLevels == 1 ? List.of("Cat") : List.of("Outer", "Cat"));
      f.setColHeaders(colLevels == 1 ? List.of("Month") : List.of("Year", "Month"));

      if(rowLevels == 2) {
         f.setSuppressRowGroupTotal(false, 0);
      }

      if(colLevels == 2) {
         f.setSuppressColumnGroupTotal(false, 0);
      }

      f.setSuppressRowGrandTotal(false);
      f.setSuppressColumnGrandTotal(false);
      f.setSummarySideBySide(true);
      f.setAggregateTopN(aggTopN);

      if(rowTopN != null) {
         f.setRowTopN(rowLevels - 1, 0, rowTopN, reverse, others);
      }

      if(colTopN != null) {
         f.setColTopN(colLevels - 1, 0, colTopN, reverse, others);
      }

      f.setSortOthersLast(true);
      f.moreRows(Integer.MAX_VALUE);
      return f;
   }

   // ---- independent computation ----

   /** Outer {b1, b2} x Cat {a1..a6} x Year {2022, 2023} x Month {1..4}, sparse, no ties in Sum. */
   private static List<Object[]> baseRows() {
      Random rnd = new Random(1);
      List<Object[]> rows = new ArrayList<>();
      int cats = 6;

      for(String outer : new String[] { "b1", "b2" }) {
         for(int c = 0; c < cats; c++) {
            for(int year = 2022; year <= 2023; year++) {
               for(int month = 1; month <= 4; month++) {
                  for(int k = 0; k < 1 + rnd.nextInt(2); k++) {
                     if(rnd.nextInt(5) == 0) {
                        continue;
                     }

                     double base = (cats - c) * 1000 + ("b1".equals(outer) ? 0 : 70) * (c + 1) +
                        month * 13 + (year - 2022) * 97;
                     rows.add(new Object[] {
                        outer, "a" + (c + 1), year, month, base + rnd.nextInt(40),
                        (double) (1 + rnd.nextInt(9)), (double) rnd.nextInt(500),
                        (double) rnd.nextInt(500), (double) rnd.nextInt(500)
                     });
                  }
               }
            }
         }
      }

      return rows;
   }

   /**
    * The groups of dimension {@code dim} that stay in the top N (or bottom N) by Sum of the first
    * measure, per value of the parent dimension, or in total when there is no parent.
    */
   private static Map<String, Set<Object>> keptGroups(List<Object[]> rows, int dim, int parentDim,
                                                       int n, boolean reverse, boolean hasParent)
   {
      Map<String, Map<Object, Double>> totals = new TreeMap<>();

      for(Object[] row : rows) {
         String parent = hasParent ? String.valueOf(row[parentDim]) : "*";
         totals.computeIfAbsent(parent, k -> new HashMap<>())
            .merge(row[dim], (Double) row[4], Double::sum);
      }

      Map<String, Set<Object>> kept = new HashMap<>();

      for(Map.Entry<String, Map<Object, Double>> e : totals.entrySet()) {
         List<Map.Entry<Object, Double>> list = new ArrayList<>(e.getValue().entrySet());
         list.sort((a, b) -> reverse ? Double.compare(a.getValue(), b.getValue())
            : Double.compare(b.getValue(), a.getValue()));
         Set<Object> set = new HashSet<>();

         for(int i = 0; i < Math.min(n, list.size()); i++) {
            set.add(list.get(i).getKey());
         }

         kept.put(e.getKey(), set);
      }

      return kept;
   }

   private static List<Object[]> relabelOthers(List<Object[]> rows, int dim,
                                               Map<String, Set<Object>> kept, int parentDim,
                                               boolean hasParent)
   {
      List<Object[]> out = new ArrayList<>();

      for(Object[] row : rows) {
         Object[] copy = row.clone();
         String parent = hasParent ? String.valueOf(row[parentDim]) : "*";

         if(!kept.get(parent).contains(row[dim])) {
            copy[dim] = CrossFilter.OTHERS;
         }

         out.add(copy);
      }

      return out;
   }

   private static List<Object[]> onlyKept(List<Object[]> rows, int dim,
                                          Map<String, Set<Object>> kept, int parentDim,
                                          boolean hasParent)
   {
      List<Object[]> out = new ArrayList<>();

      for(Object[] row : rows) {
         String parent = hasParent ? String.valueOf(row[parentDim]) : "*";

         if(kept.get(parent).contains(row[dim])) {
            out.add(row);
         }
      }

      return out;
   }

   /** Every measure cell, keyed by measure, row tuple and column tuple. */
   private static Map<String, Object> cells(CrossTabFilter f) {
      Map<String, Object> map = new TreeMap<>();
      TableDataDescriptor desc = f.getDescriptor();

      for(int r = f.getHeaderRowCount(); r < f.getRowCount(); r++) {
         for(int c = f.getHeaderColCount(); c < f.getColCount(); c++) {
            String measure = lastPath(desc.getCellDataPath(r, c));

            if(Arrays.asList("M1", "M2", "M3", "M4", "M5").contains(measure)) {
               map.put(measure + " " + Arrays.toString(f.getRowTuple(r).getRow()) + " x " +
                          Arrays.toString(f.getColTuple(c).getRow()), f.getObject(r, c));
            }
         }
      }

      return map;
   }

   private static boolean isTotal(String key, int rowLevels, int colLevels) {
      String[] parts = key.substring(key.indexOf('[')).split(" x ");
      int rowSize = tupleSize(parts[0]);
      int colSize = tupleSize(parts[1]);
      return rowSize < rowLevels || colSize < colLevels;
   }

   private static int tupleSize(String tuple) {
      return "[]".equals(tuple) ? 0 : tuple.split(",").length;
   }

   private static String lastPath(TableDataPath path) {
      return path == null || path.getPath().length == 0 ? null :
         path.getPath()[path.getPath().length - 1];
   }

   /**
    * Every cell of actual equals the cell of expected. A Count cell without rows is blank in both,
    * also when the crosstab ranks with Others or with "aggregate top N" (Bug #82226).
    */
   private static void assertSame(Map<String, Object> expected, Map<String, Object> actual) {
      List<String> problems = new ArrayList<>();

      for(Map.Entry<String, Object> e : actual.entrySet()) {
         if(!expected.containsKey(e.getKey())) {
            problems.add(e.getKey() + " has no expected cell");
            continue;
         }

         Object want = expected.get(e.getKey());
         Object have = e.getValue();

         if(!same(want, have)) {
            problems.add(e.getKey() + " expected=" + want + " actual=" + have);
         }
      }

      assertTrue(problems.isEmpty(), problems.size() + " cells differ:\n"
         + String.join("\n", problems.subList(0, Math.min(10, problems.size()))));
      assertFalse(actual.isEmpty());
   }

   private static boolean same(Object want, Object have) {
      if(want == null || have == null) {
         return want == have;
      }

      if(want instanceof Number && have instanceof Number) {
         double w = ((Number) want).doubleValue();
         return Math.abs(w - ((Number) have).doubleValue()) < 1e-6 * Math.max(1, Math.abs(w));
      }

      return want.equals(have);
   }
}
