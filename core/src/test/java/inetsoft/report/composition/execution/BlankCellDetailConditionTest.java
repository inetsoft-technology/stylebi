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
package inetsoft.report.composition.execution;

import inetsoft.report.*;
import inetsoft.report.filter.ConditionGroup;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.*;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableConditionUtil;
import inetsoft.util.Catalog;
import inetsoft.web.viewsheet.controller.table.BaseTableShowDetailsService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.util.*;

import static inetsoft.report.composition.execution.CrosstabVSAQuerySupport.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82547: "is null" matches only null in memory, so every generator that turns a blank
 * cell or member of a string column into a condition builds "is null or = ''" (negated
 * "is not null and not (= '')"), which keeps the rows it matched before: a blank cell is the
 * '' and the null rows, "not blank" is neither. The grand total of a measure is the rows the
 * aggregate counts, where '' is a value: "is not null" alone. Each test builds a real crosstab
 * or freehand table over an in-memory table with '' and null values, asks the generator for the
 * condition of a cell (show details, drill, flyover) and evaluates the condition on the rows
 * in memory.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class BlankCellDetailConditionTest {
   private static final String[] NAMES = { "id", "g", "v", "m" };
   private static final String[] TYPES = { XSchema.INTEGER, XSchema.STRING, XSchema.STRING,
                                           XSchema.INTEGER };
   private static final Map<String, Integer> COLUMNS = Map.of("id", 0, "g", 1, "v", 2, "m", 3);
   /** In each g, the blank ('' and null) has the largest Sum(m), then abc / xyz, then def / uvw. */
   private static final List<Object[]> ROWS = List.of(
      new Object[] { 1, "A", "abc", 30 },
      new Object[] { 2, "A", "", 50 },
      new Object[] { 3, "A", null, 60 },
      new Object[] { 4, "A", "def", 1 },
      new Object[] { 5, "B", "xyz", 31 },
      new Object[] { 6, "B", "", 50 },
      new Object[] { 7, "B", null, 60 },
      new Object[] { 8, "B", "uvw", 1 });
   private static final List<Integer> BLANK = List.of(2, 3, 6, 7);
   private static final List<Integer> NOT_BLANK = List.of(1, 4, 5, 8);
   /** The rows Count(v) counts: '' is a value, only null is not. */
   private static final List<Integer> NOT_NULL = List.of(1, 2, 4, 5, 6, 8);
   private static final String OTHERS = Catalog.getCatalog().getString("Others");

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private DcInMemoryViewsheetFixture.RuntimeSheet sheet;

   @BeforeEach
   void setUp() throws Exception {
      fixture.setUp();
      sheet = fixture.openRuntime(NAMES, TYPES, ROWS);
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   // ---- TableConditionUtil.createCrosstabConditions: a blank row header ----

   @Test
   void crosstabBlankHeader() throws Exception {
      CrosstabVSAssembly crosstab = add(sheet, "C1", new VSDimensionRef[] { dim("v") },
                                        new VSDimensionRef[0], agg("m", AggregateFormula.SUM));
      TableLens lens = data(sheet, "C1");
      List<Integer> rows = headerRows(lens, 0, null, BlankCellDetailConditionTest::isBlank);
      assertFalse(rows.isEmpty(), "no blank row header: " + grid(lens));

      for(int row : rows) {
         ConditionList conds = new ConditionList();
         TableConditionUtil.createCrosstabConditions(
            crosstab, conds, crosstab.getVSCrosstabInfo().getRuntimeRowHeaders(), row, lens,
            false, null, 0, lens.getDescriptor().getCellDataPath(row, 0), false);
         conds.trim();
         assertEquals(BLANK, ids(conds), "blank header at row " + row + ": " + conds);
      }
   }

   // ---- TableConditionUtil.createOthersCondition (via createCrosstabConditions) ----

   // the crosstab shows '' and null as one blank group, Sum(m) 220, the largest

   /** Top 1: only the blank is shown, Others is every non-blank value (hasNull, one value). */
   @Test
   void othersWhenOnlyTheBlankIsShown() throws Exception {
      assertOthers(false, 1, NOT_BLANK);
   }

   /** Top 2: the blank and xyz are shown (hasNull with another value). */
   @Test
   void othersWhenTheBlankAndAValueAreShown() throws Exception {
      assertOthers(false, 2, List.of(1, 4, 8));
   }

   /**
    * Inner row header, top 2 in each g: the blank and abc (A), the blank and xyz (B) are
    * shown. The Others condition is a level down in the crosstab's condition.
    */
   @Test
   void othersOfAnInnerRowHeader() throws Exception {
      assertOthers(true, 2, List.of(4), List.of(8));
   }

   /**
    * Inner row header, top 2 in each g: A shows abc and def only, so its Others stands for the
    * blank rows of A; the not-in part must not leak the rows of B (Bug #83219). Level 1 is the base
    * level of the flyover caller, which must keep the same rows.
    */
   @ParameterizedTest
   @ValueSource(ints = { 0, 1 })
   void othersOfAnInnerRowHeaderWithoutTheBlankShown(int level) throws Exception {
      List<Object[]> rows = List.of(
         new Object[] { 1, "A", "abc", 30 },
         new Object[] { 2, "A", "def", 20 },
         new Object[] { 3, "A", "", 1 },
         new Object[] { 4, "A", null, 1 },
         new Object[] { 5, "B", "xyz", 31 },
         new Object[] { 6, "B", "", 50 },
         new Object[] { 7, "B", null, 60 },
         new Object[] { 8, "B", "uvw", 1 });
      sheet = fixture.openRuntime(NAMES, TYPES, rows);
      VSDimensionRef v = dim("v");
      v.setRankingOptionValue(XCondition.TOP_N + "");
      v.setRankingNValue("2");
      v.setRankingColValue("m");
      v.setGroupOthersValue("true");
      CrosstabVSAssembly crosstab = add(sheet, "C3", new VSDimensionRef[] { dim("g"), v },
                                        new VSDimensionRef[0], agg("m", AggregateFormula.SUM));
      crosstab.getVSCrosstabInfo().setRowTotalVisibleValue("false");
      TableLens lens = data(sheet, "C3");
      List<Integer> others = headerRows(lens, 1, null, OTHERS::equals);
      assertEquals(2, others.size(), "Others rows: " + grid(lens));
      List<List<Integer>> expected = List.of(List.of(3, 4), List.of(8));

      for(int i = 0; i < others.size(); i++) {
         int row = others.get(i);
         ConditionList conds = new ConditionList();
         TableConditionUtil.createCrosstabConditions(
            crosstab, conds, crosstab.getVSCrosstabInfo().getRuntimeRowHeaders(), row, lens,
            false, null, 0, lens.getDescriptor().getCellDataPath(row, 1), false,
            level);
         conds.trim();
         assertEquals(expected.get(i), ids(conds, rows),
                      "Others at row " + row + ": " + conds + "; crosstab " + grid(lens));
      }
   }

   private void assertOthers(boolean inner, int topN, List<Integer>... expected) throws Exception {
      VSDimensionRef v = dim("v");
      v.setRankingOptionValue(XCondition.TOP_N + "");
      v.setRankingNValue(topN + "");
      v.setRankingColValue("m");
      v.setGroupOthersValue("true");
      VSDimensionRef[] rows = inner ? new VSDimensionRef[] { dim("g"), v } :
         new VSDimensionRef[] { v };
      CrosstabVSAssembly crosstab = add(sheet, "C2", rows, new VSDimensionRef[0],
                                        agg("m", AggregateFormula.SUM));
      crosstab.getVSCrosstabInfo().setRowTotalVisibleValue("false");
      TableLens lens = data(sheet, "C2");
      int vcol = inner ? 1 : 0;
      List<Integer> others = headerRows(lens, vcol, null, OTHERS::equals);
      assertEquals(expected.length, others.size(), "Others rows: " + grid(lens));

      for(int i = 0; i < others.size(); i++) {
         int row = others.get(i);
         ConditionList conds = new ConditionList();
         TableConditionUtil.createCrosstabConditions(
            crosstab, conds, crosstab.getVSCrosstabInfo().getRuntimeRowHeaders(), row, lens,
            false, null, 0, lens.getDescriptor().getCellDataPath(row, vcol), false);
         conds.trim();
         assertEquals(expected[i], ids(conds),
                      "Others at row " + row + ": " + conds + "; crosstab " + grid(lens));
      }
   }

   // ---- BaseTableShowDetailsService.createCrosstabConditions ----

   /** No header, Count(v): the grand total shows the rows it counts, '' included. */
   @Test
   void showDetailsOfTheGrandTotal() throws Exception {
      CrosstabVSAssembly crosstab = add(sheet, "C3", new VSDimensionRef[0],
                                        new VSDimensionRef[0],
                                        agg("v", AggregateFormula.COUNT_ALL));
      TableLens lens = data(sheet, "C3");
      int row = lens.getRowCount() - 1;
      int col = lens.getColCount() - 1;
      assertEquals(NOT_NULL.size(), ((Number) lens.getObject(row, col)).intValue(),
                   grid(lens).toString());
      ConditionList conds = showDetails(crosstab, Map.of(row, new int[] { col }));
      assertEquals(NOT_NULL, ids(conds), conds + "; crosstab " + grid(lens));
   }

   /** No header, no aggregation: a blank detail cell shows the '' and the null rows. */
   @Test
   void showDetailsOfAPlainBlankCell() throws Exception {
      CrosstabVSAssembly crosstab = add(sheet, "C4", new VSDimensionRef[0],
                                        new VSDimensionRef[0], agg("v", AggregateFormula.NONE));
      TableLens lens = data(sheet, "C4");
      assertEquals(1, lens.getColCount(), grid(lens).toString());
      List<Integer> rows = headerRows(lens, 0, null, BlankCellDetailConditionTest::isBlank);
      assertFalse(rows.isEmpty(), "no blank cell: " + grid(lens));

      for(int row : rows) {
         ConditionList conds = showDetails(crosstab, Map.of(row, new int[] { 0 }));
         assertEquals(BLANK, ids(conds), "blank cell at row " + row + ": " + conds);
      }
   }

   private ConditionList showDetails(CrosstabVSAssembly crosstab, Map<Integer, int[]> cells)
      throws Exception
   {
      Method m = BaseTableShowDetailsService.class.getDeclaredMethod(
         "createCrosstabConditions", CrosstabVSAssembly.class, ViewsheetSandbox.class,
         String.class, Map.class, boolean.class);
      m.setAccessible(true);
      ConditionList conds = (ConditionList) m.invoke(null, crosstab, sheet.box(),
                                                     crosstab.getAbsoluteName(), cells, false);
      assertNotNull(conds);
      return conds;
   }

   // ---- TableConditionUtil.createCalcTableConditions (freehand table) ----

   /** A blank group cell (drill, show details) is the '' and the null rows. */
   @Test
   void freehandBlankGroupCell() throws Exception {
      CalcTableVSAssembly calc = calc("Calc1", layout -> {
         layout.setColCount(2);
         TableCellBinding group = TableCellBinding.getGroupBinding("v");
         group.setCellName("g1");
         layout.setCellBinding(1, 0, group);
         TableCellBinding sum = summary("m", "Sum");
         sum.setRowGroup("g1");
         layout.setCellBinding(1, 1, sum);
      });
      TableLens lens = calcData("Calc1");
      List<Integer> rows = headerRows(lens, 0, 1, BlankCellDetailConditionTest::isBlank);
      assertFalse(rows.isEmpty(), "no blank group cell: " + grid(lens));

      for(int row : rows) {
         ConditionList conds = TableConditionUtil.createCalcTableConditions(
            calc, new int[][] { { 0, row } }, "Calc1", sheet.box());
         assertEquals(BLANK, ids(conds), "blank group cell at row " + row + ": " + conds);
      }
   }

   /** A summary cell without a group is the grand total: the rows Count(v) counts. */
   @Test
   void freehandGrandTotal() throws Exception {
      CalcTableVSAssembly calc = calc("Calc2", layout -> {
         layout.setColCount(1);
         layout.setCellBinding(1, 0, summary("v", "Count"));
      });
      TableLens lens = calcData("Calc2");
      int row = lens.getRowCount() - 1;
      assertEquals(NOT_NULL.size(), ((Number) lens.getObject(row, 0)).intValue(),
                   grid(lens).toString());
      ConditionList conds = TableConditionUtil.createCalcTableConditions(
         calc, new int[][] { { 0, row } }, "Calc2", sheet.box());
      assertEquals(NOT_NULL, ids(conds), conds + "; table " + grid(lens));
   }

   private CalcTableVSAssembly calc(String name,
                                    java.util.function.Consumer<TableLayout> layout)
   {
      CalcTableVSAssembly calc = new CalcTableVSAssembly(sheet.vs(), name);
      calc.setSourceInfo((SourceInfo) sheet.source().clone());
      layout.accept(calc.getTableLayout());
      sheet.vs().addAssembly(calc);
      return calc;
   }

   private TableLens calcData(String name) throws Exception {
      TableLens lens = (TableLens) sheet.box().getData(name);
      assertNotNull(lens, name);
      lens.moreRows(TableLens.EOT);
      return lens;
   }

   private static TableCellBinding summary(String column, String formula) {
      TableCellBinding b = new TableCellBinding(CellBinding.BIND_COLUMN, column);
      b.setBType(CellBinding.SUMMARY);
      b.setFormula(formula);
      return b;
   }

   // ---- helpers ----

   private static boolean isBlank(Object val) {
      return val == null || "".equals(val);
   }

   /** The body rows whose cell in the column passes the test. */
   private static List<Integer> headerRows(TableLens lens, int col, Integer firstRow,
                                           java.util.function.Predicate<Object> test)
   {
      List<Integer> rows = new ArrayList<>();
      int start = firstRow != null ? firstRow : lens.getHeaderRowCount();

      for(int r = start; lens.moreRows(r); r++) {
         if(test.test(lens.getObject(r, col))) {
            rows.add(r);
         }
      }

      return rows;
   }

   /** The ids of the rows the condition matches, evaluated in memory. */
   private static List<Integer> ids(ConditionList conds) {
      return ids(conds, ROWS);
   }

   private static List<Integer> ids(ConditionList conds, List<Object[]> data) {
      assertNotNull(conds);
      assertFalse(conds.isEmpty(), "no condition");

      for(int i = 0; i < conds.getSize(); i += 2) {
         String attr = conds.getConditionItem(i).getAttribute().getAttribute();
         assertTrue(COLUMNS.containsKey(attr), "unknown column " + attr + " in " + conds);
      }

      ConditionGroup group = new ConditionGroup(conds, COLUMNS);
      List<Integer> ids = new ArrayList<>();

      for(Object[] row : data) {
         if(group.evaluate(row)) {
            ids.add((Integer) row[0]);
         }
      }

      return ids;
   }

   private static List<List<Object>> grid(TableLens lens) {
      List<List<Object>> rows = new ArrayList<>();

      for(int r = 0; lens.moreRows(r); r++) {
         List<Object> row = new ArrayList<>();

         for(int c = 0; c < lens.getColCount(); c++) {
            row.add(lens.getObject(r, c));
         }

         rows.add(row);
      }

      return rows;
   }
}
