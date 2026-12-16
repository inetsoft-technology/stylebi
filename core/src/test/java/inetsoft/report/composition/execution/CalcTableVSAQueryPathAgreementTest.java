/*
 * inetsoft-core - StyleBI is a business intelligence web application.
 * Copyright © 2024, InetSoft Technology Corp, All Rights Reserved.
 *
 * The software and information contained herein are copyrighted and
 * proprietary to InetSoft Technology Corp. This software is furnished
 * pursuant to a written license agreement and may be used, copied,
 * transmitted, and stored only in accordance with the terms of such
 * license and with the inclusion of the above copyright notice. Please
 * refer to the file "COPYRIGHT" for further copyright and licensing
 * information. This software and information or any other copies
 * thereof may not be provided or otherwise made available to any other
 * person.
 */
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.report.*;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.internal.binding.OrderInfo;
import inetsoft.report.internal.binding.SimpleNamedGroupInfo;
import inetsoft.report.internal.binding.TopNInfo;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalcTableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.util.Tool;
import inetsoft.util.XMLSerializable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.zone.ZoneOffsetTransition;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.LongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import inetsoft.report.composition.graph.VSDataSet;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * A freehand table runs on one of two paths: the crosstab-optimized path (the layout becomes
 * temp crosstabs, see {@link CalcTableVSAQuery#quickCheck}) or the script path (every
 * formula cell sends the whole table there). The same layout must give the same cells on
 * both. Each scenario is run twice on the same embedded worksheet and layout; the second
 * run adds one constant formula cell in the header row, which forces the script path and
 * must not change any other cell. The quick path is asserted through the temp assemblies
 * that the sandbox is asked to bind.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  CalcTableVSAQueryPathAgreementTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class CalcTableVSAQueryPathAgreementTest {
   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class, withSettings().stubOnly());
      }

      // a selection applied to the viewsheet refreshes its runtime conditions through the registry
      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class, withSettings().stubOnly());
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider =
            mock(ObjectProvider.class, withSettings().stubOnly());
         when(provider.getObject()).thenReturn(
            mock(DistributedTableCacheStore.class, withSettings().stubOnly()));
         return new AssetDataCache(mock(DataSourceRegistry.class, withSettings().stubOnly()),
                                  provider);
      }
   }

   @AfterEach
   void tearDown() {
      if(box != null) {
         box.dispose();
         box = null;
      }
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("scenarios")
   void quickPathAndScriptPathGiveTheSameCells(Scenario sc) throws Exception {
      if(sc.knownQuickFailure != null) {
         // the quick path throws today; this turns red when it works again
         Exception e = assertThrows(Exception.class, () -> run(sc, false),
                                    sc.name + ": the quick path works now, remove the known " +
                                    "failure: " + sc.knownQuickFailure);
         assertTrue(causes(e).contains("Column not found: CF_Q"),
                    sc.name + ": the quick path fails for another reason: " + causes(e));
         // the script path does not prune: the same layout works there
         assertTrue(run(sc, true).size() > 1, sc.name + ": the script path gives no rows");
         return;
      }

      List<List<Object>> quick = run(sc, false);
      boolean quickRan = boundTables.stream().anyMatch(
         n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX));
      assertEquals(!sc.fallsBack, quickRan, sc.name + ": quick path ran: " + boundTables);

      if(sc.tempCrosstabs > 0) {
         long temps = boundTables.stream().filter(
            n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX)).count();
         assertEquals(sc.tempCrosstabs, temps, sc.name + ": temp crosstabs: " + boundTables);
      }

      List<List<Object>> script = run(sc, true);
      assertTrue(boundTables.stream().noneMatch(
                    n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX)),
                 sc.name + ": the script path ran a temp crosstab: " + boundTables);

      if(sc.expect != null) {
         sc.expect.accept(quick, "quick path");
         sc.expect.accept(script, "script path");
      }

      List<String> diffs = diff(quick, script, sc.cols, sc.nullIsEmpty);

      if(sc.knownDifference != null) {
         // pinned as the current behavior: this turns red when the difference is gone
         assertFalse(diffs.isEmpty(), sc.name + ": the known difference is gone, remove it: " +
                                      sc.knownDifference);
         assertEquals(sc.knownDiffs, diffs, sc.name + ": the cells that differ changed");
         return;
      }

      assertTrue(diffs.isEmpty(), sc.name + ": quick path vs script path\n  quick : " + quick +
                                  "\n  script: " + script + "\n  " + String.join("\n  ", diffs));
   }

   /**
    * Group values that differ only after the 12th digit are separate groups (the daily_pnl of
    * datatest VSScriptEffect/Crosstab1). Today the quick path gives every one of them the value of
    * the last one, the script path gives every one the sum of all of them (Bug #82972).
    */
   @Test
   void nearEqualDoubleGroupsKeepTheirOwnValueWithColumns() throws Exception {
      quickPathAndScriptPathGiveTheSameCells(nearEqualDoubleGroups("T3b Cat in the columns", true));
   }

   // ---- Bug #82990: a Freehand table shows a null group and an empty-string group as one blank
   // row, like the crosstab and the quick path, whether or not the table has a formula cell. The
   // group cells the script path generates list the two as one group (mergeblank) and every
   // lookup of that group selects the rows of both. A user's own toList() keeps them apart
   // (#82397).

   /** Region/Total = null 1.0, "" 2.0, a 4.0. */
   private static Object[][] nullAndEmptySales() {
      return sales(row(null, 1, 1.0), row("", 2, 2.0), row("a", 3, 4.0));
   }

   /** Group Region (g1) and the Sum of Total of each group. */
   private static Scenario nullAndEmptyScenario(String name, Object[][] data) {
      return new Scenario(name, data, 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
   }

   /** The second column of each row below the header, keyed by the first column. */
   private static Map<Object, Object> sumsByGroup(List<List<Object>> rows) {
      Map<Object, Object> sums = new LinkedHashMap<>();
      rows.stream().skip(1).forEach(r -> sums.put(r.get(0), r.get(1)));
      return sums;
   }

   @Test
   void aNullGroupAndAnEmptyGroupAreOneBlankRowOnTheScriptPath() throws Exception {
      Scenario sc = nullAndEmptyScenario("null and empty group", nullAndEmptySales());
      List<List<Object>> script = run(sc, true);

      assertEquals(List.of(List.of("", 3.0), List.of("a", 4.0)),
                   script.subList(1, script.size()), "script path");
   }

   // the decision asks for the same rows with and without a formula cell: the formula cell is
   // what sends the table to the script path
   @Test
   void aNullAndAnEmptyGroupGiveTheSameRowCountWithAndWithoutAFormulaCell() throws Exception {
      Scenario sc = nullAndEmptyScenario("null and empty group", nullAndEmptySales());
      List<List<Object>> quick = run(sc, false);
      assertTrue(boundTables.stream().anyMatch(
         n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX)), "the quick path ran");
      List<List<Object>> script = run(sc, true);

      assertEquals(3, quick.size(), "quick path rows: " + quick);
      assertEquals(quick.size(), script.size(), "script path rows: " + script);
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   // a null group alone keeps its value (null) on the script path; only its label differs from
   // the quick path's empty string, both show blank
   @Test
   void aNullGroupAloneIsOneRowOnBothPaths() throws Exception {
      Scenario sc = nullAndEmptyScenario("null group only", sales(row(null, 1, 1.0),
                                                                  row("a", 2, 2.0),
                                                                  row(null, 3, 4.0)));
      List<List<Object>> script = run(sc, true);

      assertEquals(Arrays.asList(null, 5.0), script.get(1), "script path");
      assertEquals(List.of("a", 2.0), script.get(2), "script path");
      assertEquals(3, script.size(), "script path rows");
      quickPathAndScriptPathGiveTheSameCells(sc.nullIsEmpty());
   }

   @Test
   void anEmptyGroupAloneIsOneRowOnBothPaths() throws Exception {
      quickPathAndScriptPathGiveTheSameCells(
         nullAndEmptyScenario("empty group only", sales(row("", 1, 1.0), row("a", 2, 2.0),
                                                        row("", 3, 4.0))));
   }

   // the outer group of a nested layout: its inner groups and summaries hold the rows of both
   @Test
   void aNullAndAnEmptyOuterGroupAreOneGroupOnBothPaths() throws Exception {
      Scenario sc = new Scenario("null and empty outer group", nestedTypes(), nested(
         nrow(null, "x", 1, 1.0), nrow("", "x", 2, 2.0), nrow("", "y", 3, 4.0),
         nrow(null, "z", 4, 8.0), nrow("E", "x", 5, 16.0)), 4, false, nestedLayout());
      List<List<Object>> script = run(sc, true);

      assertEquals(List.of(List.of("", "x", 3.0, 15.0), List.of("", "y", 4.0, 15.0),
                           List.of("", "z", 8.0, 15.0), List.of("E", "x", 16.0, 16.0)),
                   script.subList(1, script.size()), "script path");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   @Test
   void aNullAndAnEmptyInnerGroupAreOneGroupOnBothPaths() throws Exception {
      Scenario sc = new Scenario("null and empty inner group", nestedTypes(), nested(
         nrow("E", null, 1, 1.0), nrow("E", "", 2, 2.0), nrow("E", "x", 3, 4.0),
         nrow("W", null, 4, 8.0)), 4, false, nestedLayout());
      List<List<Object>> script = run(sc, true);

      assertEquals(4, script.size(), "script path rows: " + script);
      assertEquals(List.of("E", "", 3.0, 7.0), script.get(1), "script path");
      quickPathAndScriptPathGiveTheSameCells(sc.nullIsEmpty());
   }

   /** Region g1 > Cat g2, the Sum of Total per g2 and per g1. */
   private static Consumer<TableLayout> nestedLayout() {
      return l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding byInner = summary("Total", "Sum");
         byInner.setRowGroup("g2");
         l.setCellBinding(1, 2, byInner);
         l.setCellBinding(1, 3, summary("Total", "Sum"));
      };
   }

   @Test
   void aNullAndAnEmptyColumnGroupAreOneColumnOnBothPaths() throws Exception {
      Scenario sc = new Scenario("null and empty column group", nullAndEmptySales(), 4, false,
                                 l -> {
         TableCellBinding g = group("Region");
         g.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, g);
         l.setCellBinding(1, 1, summaryOfColumns("Total", "Sum"));
      });
      List<List<Object>> script = run(sc, true);

      assertEquals(Arrays.asList(null, "", "a", null), script.get(0), "script path header");
      assertEquals(Arrays.asList(null, 3.0, 4.0, null), script.get(1), "script path");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   /** Region/Total = null 1.0, "" 2.0, a 2.5, b 0.1. */
   private static Object[][] rankedBlanks() {
      return sales(row(null, 1, 1.0), row("", 2, 2.0), row("a", 3, 2.5), row("b", 4, 0.1));
   }

   // Top N without Others: the summaries and the grand total of a Top N group are restricted to
   // the listed groups (inGroups), which must take the null rows into the blank group
   @Test
   void aTopNWithoutOthersCountsTheNullRowsInTheBlankGroup() throws Exception {
      Scenario sc = new Scenario("top 2 with null and empty", rankedBlanks(), 3, false, l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, false));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
         TableCellBinding all = summary("Total", "Sum");
         all.setRowGroup(null);
         l.setCellBinding(1, 2, all);
      });
      List<List<Object>> script = run(sc, true);

      assertEquals(List.of(List.of("", 3.0, 5.5), List.of("a", 2.5, 5.5)),
                   script.subList(1, script.size()), "script path");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   // Top N with Others: the null rows belong to the blank group, not to Others
   @Test
   void aTopNWithOthersKeepsTheNullRowsOutOfOthers() throws Exception {
      Scenario sc = new Scenario("top 2 others with null and empty", rankedBlanks(), 2, false,
                                 l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, true));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);

      assertEquals(List.of(List.of("", 3.0), List.of("a", 2.5), List.of("Others", 0.1)),
                   trimLabels(quick.subList(1, quick.size())), "quick path");
      // the script path labels Others with a trailing space (accepted, see the Others scenarios)
      assertEquals(trimLabels(quick), trimLabels(script), "script path");
   }

   private static List<List<Object>> trimLabels(List<List<Object>> rows) {
      List<List<Object>> trimmed = new ArrayList<>();

      for(List<Object> row : rows) {
         List<Object> copy = new ArrayList<>(row);
         copy.set(0, copy.get(0) instanceof String ? ((String) copy.get(0)).trim() : copy.get(0));
         trimmed.add(copy);
      }

      return trimmed;
   }

   // the ranking of a Top N takes the rows of both: the blank group is 2.5, not the 1.0 of its
   // empty-string rows, so it is in the top 2
   @Test
   void aTopNRanksTheBlankGroupByTheRowsOfBoth() throws Exception {
      Scenario sc = new Scenario("top 2 ranks null and empty together",
                                 sales(row(null, 1, 1.5), row("", 2, 1.0), row("a", 3, 2.0),
                                       row("b", 4, 2.2)), 2, false, l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, false));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      List<List<Object>> script = run(sc, true);

      assertEquals(List.of(List.of("", 2.5), List.of("b", 2.2)),
                   script.subList(1, script.size()), "script path");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   // a user's formula cell that refers to the generated group cell selects the rows of the
   // blank group the generated summary next to it sums
   @Test
   void aUserFormulaOnTheGeneratedGroupCellSumsTheBlankGroup() throws Exception {
      Scenario sc = new Scenario("user formula on g1", nullAndEmptySales(), 3, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
         l.setCellBinding(1, 2, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum(data['Total@Region:$g1'])"));
      });
      List<List<Object>> rows = run(sc, false);

      assertEquals(List.of(List.of("", 3.0, 3.0), List.of("a", 4.0, 4.0)),
                   rows.subList(1, rows.size()));
   }

   /** A user's own group cell u1 (a formula) and the Sum of Total of its groups. */
   private static Scenario userListScenario(String list) {
      return new Scenario("user toList " + list, nullAndEmptySales(), 2, false, l -> {
         TableCellBinding u1 = new TableCellBinding(CellBinding.BIND_FORMULA, list);
         u1.setExpansion(TableCellBinding.EXPAND_V);
         u1.setCellName("u1");
         l.setCellBinding(1, 0, u1);
         l.setCellBinding(1, 1, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum(data['Total@Region:$u1'])"));
      });
   }

   // Bug #82397 stays fixed for a user's own script: a toList() without the option lists a null
   // and an empty string as two groups, and each sums only its own rows (null 1, "" 2)
   @Test
   void aUsersOwnToListSumsANullGroupAndAnEmptyGroupSeparately() throws Exception {
      Map<Object, Object> sums = sumsByGroup(run(userListScenario("toList(data['Region'])"), true));

      assertEquals(3, sums.size(), "groups: " + sums);
      assertEquals(1.0, ((Number) sums.get(null)).doubleValue(), "null group");
      assertEquals(2.0, ((Number) sums.get("")).doubleValue(), "empty group");
      assertEquals(4.0, ((Number) sums.get("a")).doubleValue(), "a group");
   }

   // the generated group formula copied into a cell ("switch to formula") keeps the option, and
   // the lookups of the cell follow it: one blank group of 3
   @Test
   void aUsersToListWithTheMergeOptionSumsTheBlankGroupOfBoth() throws Exception {
      List<List<Object>> rows = run(
         userListScenario("toList(data['Region'],'sort=asc,mergeblank=true')"), true);

      assertEquals(List.of(List.of("", 3.0), List.of("a", 4.0)), rows.subList(1, rows.size()));
   }

   // the typed matrix (every layout, every aggregate, both paths, values computed by hand) with
   // an empty-string group next to the null group: the two are one group, and only they are. A
   // JavaScript "" == 0 or "" == false must not take the null rows into a "0", "false" or 0 group
   @Test
   void anEmptyStringGroupAndTheNullGroupAreOneGroupInEveryLayout() throws Exception {
      String[] strings = { "", "0", "false", "x ", "undefined", "G5" };
      assertTypedGroupValues("string with an empty group", XSchema.STRING, i -> strings[i]);
   }

   @Test
   void aZeroGroupStaysApartFromTheNullGroupInEveryLayout() throws Exception {
      assertTypedGroupValues("integer from 0", XSchema.INTEGER, i -> i);
      assertTypedGroupValues("double from 0", XSchema.DOUBLE, i -> (double) i);
   }

   // ---- saved and opened again. A freehand table is stored as XML; a binding attribute that is
   // not written or not read back (a Top N, a sort by value, a row group, a formula) changes the
   // table only after the viewsheet is saved and opened, which no other test here does. Every
   // scenario is run as it is and on the assembly (layout, conditions, options) after an XML
   // round trip; the cells, on both paths, must be the same, and so must the path that ran.

   private static final int ROUND_TRIP_NONE = 0;
   private static final int ROUND_TRIP_ASSEMBLY = 1;

   private int roundTrip = ROUND_TRIP_NONE;

   private static String toXml(XMLSerializable obj) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      obj.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static Element parseElement(String xml) throws Exception {
      return Tool.parseXML(new StringReader(xml)).getDocumentElement();
   }

   private static TableLayout layoutAfterXml(TableLayout layout) throws Exception {
      TableLayout parsed = new TableLayout();
      parsed.parseXML(parseElement(toXml(layout)));
      return parsed;
   }

   private static CalcTableVSAssembly assemblyAfterXml(Viewsheet vs, CalcTableVSAssembly calc)
      throws Exception
   {
      CalcTableVSAssembly parsed = new CalcTableVSAssembly(vs, calc.getName());
      parsed.parseXML(parseElement(toXml(calc)));
      return parsed;
   }

   private Object cellsAfterRoundTrip(Scenario sc, boolean script, int mode) {
      roundTrip = mode;

      try {
         return cellsOrError(sc, script);
      }
      finally {
         roundTrip = ROUND_TRIP_NONE;
      }
   }

   private void assertSameAfterRoundTrip(Scenario sc, int mode, String what) {
      for(boolean script : new boolean[] { false, true }) {
         Object before = cellsOrError(sc, script);
         boolean quickBefore = boundTables.stream().anyMatch(
            n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX));
         Object after = cellsAfterRoundTrip(sc, script, mode);
         boolean quickAfter = boundTables.stream().anyMatch(
            n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX));
         String where = sc.name + " " + (script ? "script" : "quick") + " path, " + what;

         assertNull(firstDifference(before, after), where);
         assertEquals(quickBefore, quickAfter, where + ": the quick path ran");
      }
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("scenarios")
   void everyScenarioGivesTheSameCellsAfterTheAssemblyIsWrittenAndReadAsXml(Scenario sc) {
      assertSameAfterRoundTrip(sc, ROUND_TRIP_ASSEMBLY, "assembly written and read as XML");
   }

   @Test
   void aLayoutWrittenAfterReadingItIsTheSameXml() throws Exception {
      List<String> changed = new ArrayList<>();

      for(Scenario sc : scenarios().collect(Collectors.toList())) {
         TableLayout layout = new TableLayout();
         layout.setColCount(sc.cols + 1);
         sc.layout.accept(layout);
         String xml = toXml(layout);

         if(!xml.equals(toXml(layoutAfterXml(layout)))) {
            changed.add(sc.name);
         }
      }

      assertEquals(List.of(), changed, "the layouts whose XML changes when read and written again");
   }

   @Test
   void severalThreadsReadingTheSameLayoutXmlGetTheSameLayout() throws Exception {
      List<Scenario> all = scenarios().collect(Collectors.toList());
      Map<String, String> xml = new LinkedHashMap<>();

      for(Scenario sc : all) {
         TableLayout layout = new TableLayout();
         layout.setColCount(sc.cols + 1);
         sc.layout.accept(layout);
         xml.put(sc.name, toXml(layout));
      }

      final int threads = 8;
      CyclicBarrier start = new CyclicBarrier(threads);
      AtomicReference<String> wrong = new AtomicReference<>();
      Thread[] workers = new Thread[threads];

      for(int t = 0; t < threads; t++) {
         workers[t] = new Thread(() -> {
            try {
               start.await();

               for(int round = 0; round < 3; round++) {
                  for(Map.Entry<String, String> e : xml.entrySet()) {
                     TableLayout parsed = new TableLayout();
                     parsed.parseXML(parseElement(e.getValue()));

                     if(!e.getValue().equals(toXml(parsed))) {
                        wrong.compareAndSet(null, e.getKey());
                     }
                  }
               }
            }
            catch(Throwable ex) {
               wrong.compareAndSet(null, "exception " + causes(ex));
            }
         });
         workers[t].start();
      }

      for(Thread worker : workers) {
         worker.join();
      }

      assertNull(wrong.get(), "a layout read from XML by several threads came out different");
   }

   // ---- toList in a Freehand formula cell, end to end: the formula cell, the script engine and
   // the table behind data['*']. The function itself is covered by FormulaFunctionsTest and
   // FormulaFunctionsSortOrderTest; these cases check that the option string written in a cell
   // reaches it intact. A formula cell always runs on the script path.

   private static Scenario formulaCellScenario(String name, String formula, boolean expandDown) {
      Object[][] data = {
         { "customer", "amount" },
         { "Ann", 10.0 }, { "Bob", 50.0 }, { "Cy", 30.0 }, { "Di", 20.0 }, { "Ed", 40.0 },
         { "Bob", 5.0 } };
      return new Scenario(name, new String[] { XSchema.STRING, XSchema.DOUBLE }, data, 1, false,
                          l -> {
         TableCellBinding cell = new TableCellBinding(CellBinding.BIND_FORMULA, formula);

         if(expandDown) {
            cell.setExpansion(TableCellBinding.EXPAND_V);
         }

         l.setCellBinding(1, 0, cell);
      });
   }

   /** The values of the first column below the header row. */
   private List<Object> firstColumn(Scenario sc) throws Exception {
      List<Object> values = new ArrayList<>();
      run(sc, false).stream().skip(1).forEach(r -> values.add(r.get(0)));
      return values;
   }

   // Bug #81083: an unpaired quote or parenthesis in the remainder option swallowed the options
   // after it. The sums are Ann 10, Di 20, Cy 30, Ed 40, Bob 55; sorton ranks ascending (the
   // default sort), maxrows keeps the first three and the remainder label is added after them.
   @ParameterizedTest
   @ValueSource(strings = { "Don't know", "Others (misc", "Say \"hi", "Others)" })
   void toListRemainderWithAnUnpairedQuoteOrParenthesisKeepsTheOtherOptions(String remainder)
      throws Exception
   {
      Scenario sc = formulaCellScenario("remainder " + remainder,
         "toList(data['*'], \"remainder=" + remainder.replace("\"", "\\\"") +
         ",field=customer,sorton=sum(amount),maxrows=3\")", true);
      assertEquals(List.of("Ann", "Di", "Cy", remainder), firstColumn(sc));
   }

   // the same with the descending top 3
   @Test
   void toListRemainderWithAQuoteKeepsSortAndMaxrows() throws Exception {
      Scenario sc = formulaCellScenario("top 3 with remainder",
         "toList(data['*'], \"remainder=Don't know,field=customer,sorton=sum(amount)," +
         "sort=desc,maxrows=3\")", true);
      assertEquals(List.of("Bob", "Ed", "Cy", "Don't know"), firstColumn(sc));
   }

   // Bug #81071: the rows kept by maxrows were put back in ascending order
   @ParameterizedTest
   @CsvSource({
      "'sort=desc,maxrows=2', '4,3'",
      "'sort=asc,maxrows=2', '1,2'",
      "'sort=desc,maxrows=2,sort2=asc', '3,4'"
   })
   void toListKeepsTheSortDirectionOfTheRowsKeptByMaxrows(String options, String expected)
      throws Exception
   {
      Scenario sc = formulaCellScenario("toList " + options,
         "toList([4, 1, 3, 2], '" + options + "').join(',')", false);
      assertEquals(List.of(expected), firstColumn(sc));
   }

   // ---- column names with special characters (Bug #75665: a column called "YYYY, MMM D" came
   // out empty after the conversion; the converter itself is covered by VSTableConverterTest).
   // Here the names go through the layout of a freehand table: group, sum and count of such
   // columns on the crosstab path and on the script path. The UI refuses most of these characters
   // (only letters, digits and # % _ & - ! . are accepted), so a name reaches the layout only from
   // a database, Excel or JSON field.

   /** Names that work on both paths. */
   static Stream<String> specialColumnNames() {
      return Stream.of("YYYY, MMM D", "a,b", "Sales-Region", "Sales (USD)", "O'Brien", "say \"hi\"",
                       "a&b", "{braces}", "a.b", "a[0]", "50% off", "price $", "a:b",
                       "\u00e9t\u00e9 \u4e2d\u6587", "a=b", "=lead", "a#b", "a|b", "a~b");
   }

   /**
    * Names with a character that the range parser gives a meaning (@ ? ; and the backslash, and
    * the internal marker ^_^): no data on either path, Bug #82472.
    */
   static Stream<String> unsupportedColumnNames() {
      return Stream.of("a@b", "e-mail@work", "who?", "Active?", "a;b", "x=y;z", "back\\slash",
                       "end\\", "a^_^b");
   }

   private static Object[][] specialColumnData(String name) {
      return new Object[][] {
         { "g " + name, "v " + name },
         { "East", 10.0 }, { "West", 20.0 }, { "East", 30.0 }, { "North", 5.0 }, { "West", 15.0 } };
   }

   private static Scenario specialColumnScenario(String name) {
      String group = "g " + name;
      String value = "v " + name;
      return new Scenario("special column " + name,
                          new String[] { XSchema.STRING, XSchema.DOUBLE }, specialColumnData(name),
                          3, false, l -> {
         l.setCellBinding(1, 0, group(group));
         l.setCellBinding(1, 1, summary(value, "Sum"));
         l.setCellBinding(1, 2, summary(value, "Count"));
      }).expect((rows, path) -> {
         assertEquals(4, rows.size(), path + ": " + rows);
         String[] names = { "East", "North", "West" };
         double[] sums = { 40.0, 5.0, 35.0 };
         double[] counts = { 2.0, 1.0, 2.0 };

         for(int i = 0; i < 3; i++) {
            List<Object> row = rows.get(i + 1);
            assertEquals(names[i], row.get(0), path + ": " + rows);
            assertTrue(same(sums[i], row.get(1)), path + " sum of " + names[i] + ": " + rows);
            assertTrue(same(counts[i], row.get(2)), path + " count of " + names[i] + ": " + rows);
         }
      });
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("specialColumnNames")
   void aColumnNameWithSpecialCharactersWorksOnBothPaths(String name) throws Exception {
      quickPathAndScriptPathGiveTheSameCells(specialColumnScenario(name));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("unsupportedColumnNames")
   void aColumnNameWithAtQuestionMarkSemicolonOrBackslashWorksOnBothPaths(String name)
      throws Exception
   {
      quickPathAndScriptPathGiveTheSameCells(specialColumnScenario(name));
   }

   // the control of the case above: a plain crosstab on the same two columns is fine, so the data
   // is not lost before the freehand layout
   @ParameterizedTest(name = "{0}")
   @MethodSource("unsupportedColumnNames")
   void aPlainCrosstabOnAColumnWithSpecialCharactersGivesTheData(String name) throws Exception {
      String group = "g " + name;
      String value = "v " + name;

      Viewsheet vs = newViewsheet(new String[] { XSchema.STRING, XSchema.DOUBLE },
                                  specialColumnData(name));
      plainCrosstab(vs, group, value, AggregateFormula.SUM, false);
      openSandbox(vs, false);
      TableLens lens = (TableLens) box.getData("Crosstab1");
      assertNotNull(lens);
      lens.moreRows(TableLens.EOT);
      assertEquals(5, lens.getRowCount());
      String[] names = { "East", "North", "West", "Grand Total" };
      double[] sums = { 40.0, 5.0, 35.0, 80.0 };

      for(int i = 0; i < 4; i++) {
         assertEquals(names[i], lens.getObject(i + 1, 0));
         assertTrue(same(sums[i], lens.getObject(i + 1, 1)),
                    names[i] + ": " + lens.getObject(i + 1, 1));
      }
   }

   // ---- a table script of a freehand table that writes a component value to a bound text cell
   // (Bug #62888; #79806 made table[r][c] write to the runtime calc table and the label of a combo
   // box showed the placeholder again, Bug #80507 on the 13.x line). The cell is read from the
   // view table, the way the viewer shows it.

   static Stream<Arguments> tableScripts() {
      return Stream.of(
         Arguments.of(
            "table[0][0] = ComboBox1.selectedLabel;", "Label B"),
         Arguments.of(
            "this.table[0][0] = ComboBox1.selectedLabel;", "Label B"),
         Arguments.of(
            "table[0][0] = RadioButton1.selectedObject;", "r2"),
         Arguments.of(
            "table[0][0] = 'Chosen Label';", "Chosen Label"));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("tableScripts")
   void aTableScriptWritesAComponentValueToABoundTextCell(String script, String expected)
      throws Exception
   {
      Object[][] data = sales(row("East", 1, 10.0), row("West", 2, 20.0));
      Scenario sc = new Scenario("table script " + script, data, 2, false, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "placeholder"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "kept"));
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      }).setup((vs, calc) -> {
         ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, "ComboBox1");
         ListData comboData = new ListData();
         comboData.setValues(new Object[] { "va", "vb" });
         comboData.setLabels(new String[] { "Label A", "Label B" });
         combo.setListData(comboData);
         combo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
         combo.setSelectedObject("vb");
         vs.addAssembly(combo);
         RadioButtonVSAssembly radio = new RadioButtonVSAssembly(vs, "RadioButton1");
         ListData radioData = new ListData();
         radioData.setValues(new Object[] { "r1", "r2" });
         radioData.setLabels(new String[] { "R One", "R Two" });
         radio.setListData(radioData);
         radio.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
         radio.setSelectedObject("r2");
         vs.addAssembly(radio);
         CalcTableVSAssemblyInfo info = (CalcTableVSAssemblyInfo) calc.getVSAssemblyInfo();
         info.setScriptEnabled(true);
         info.setScript(script);
      });

      openLens(sc, false);
      box.processChange("ComboBox1", VSAssembly.INPUT_DATA_CHANGED | VSAssembly.OUTPUT_DATA_CHANGED,
                        new ChangedAssemblyList());
      TableLens view = box.getVSTableLens("Calc1", false);
      view.moreRows(TableLens.EOT);
      assertEquals(expected, String.valueOf(view.getObject(0, 0)), "the cell the script wrote");
      assertEquals("kept", String.valueOf(view.getObject(0, 1)), "a cell the script did not touch");
      assertEquals("East", view.getObject(1, 0));
      assertTrue(same(10.0, view.getObject(1, 1)), String.valueOf(view.getObject(1, 1)));
   }

   // ---- the week of a date follows the week.start setting (Bug #81261: toList date=week used
   // Sunday whatever the setting was, the crosstab Week of Year group followed it). The group
   // cell of a freehand table with the Week of Year level and with the Week level runs on the
   // crosstab path and, with a formula cell added, on the script path (toList date=week and
   // rounddate=week); both must follow week.start. The expected values are computed from the
   // definition: week 1 is the week that contains January 1, a week starts on week.start.

   private static final String[] WEEK_DATES = {
      "2022-12-31", "2023-01-01", "2023-01-02", "2023-01-07", "2023-01-08", "2023-01-09",
      "2023-12-30", "2023-12-31", "2024-01-01" };

   private static int firstDayOf(String weekStart) {
      switch(weekStart) {
      case "monday": return Calendar.MONDAY;
      case "tuesday": return Calendar.TUESDAY;
      case "wednesday": return Calendar.WEDNESDAY;
      case "thursday": return Calendar.THURSDAY;
      case "friday": return Calendar.FRIDAY;
      case "saturday": return Calendar.SATURDAY;
      default: return Calendar.SUNDAY;
      }
   }

   private static Object[][] weekData() {
      Object[][] rows = new Object[WEEK_DATES.length][];

      for(int i = 0; i < WEEK_DATES.length; i++) {
         rows[i] = drow(WEEK_DATES[i], (double) (1 << i));
      }

      return dated(rows);
   }

   private static void withWeekStart(String weekStart, ThrowingRunnable action) {
      WeekStartUtil.withWeekStart(weekStart, () -> {
         try {
            action.run();
         }
         catch(RuntimeException | Error e) {
            throw e;
         }
         catch(Exception e) {
            throw new RuntimeException(e);
         }
      });
   }

   private interface ThrowingRunnable {
      void run() throws Exception;
   }

   @ParameterizedTest(name = "week.start={0}")
   @ValueSource(strings = { "sunday", "monday", "wednesday", "saturday" })
   void weekOfYearGroupFollowsWeekStartOnBothPaths(String weekStart) throws Exception {
      withWeekStart(weekStart, () -> {
         // expected: week number -> sum of the totals of its dates
         Map<Integer, Double> expected = new TreeMap<>();

         for(int i = 0; i < WEEK_DATES.length; i++) {
            Calendar cal = new GregorianCalendar();
            cal.setFirstDayOfWeek(firstDayOf(weekStart));
            cal.setMinimalDaysInFirstWeek(1);
            cal.setTime(Date.valueOf(WEEK_DATES[i]));
            expected.merge(cal.get(Calendar.WEEK_OF_YEAR), (double) (1 << i), Double::sum);
         }

         Scenario sc = new Scenario("week of year, week.start=" + weekStart, datedTypes(),
                                    weekData(), 2, false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.WEEK_OF_YEAR_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).expect((rows, path) -> {
            assertEquals(expected.size() + 1, rows.size(), path + ": " + rows);
            int i = 1;

            for(Map.Entry<Integer, Double> e : expected.entrySet()) {
               assertEquals(e.getKey().intValue(), ((Number) rows.get(i).get(0)).intValue(),
                            path + " row " + i + ": " + rows);
               assertTrue(same(e.getValue(), rows.get(i).get(1)), path + " row " + i + ": " + rows);
               i++;
            }
         });
         quickPathAndScriptPathGiveTheSameCells(sc);
      });
   }

   @ParameterizedTest(name = "week.start={0}")
   @ValueSource(strings = { "sunday", "monday", "wednesday", "saturday" })
   void weekGroupStartsOnTheWeekStartOnBothPaths(String weekStart) throws Exception {
      withWeekStart(weekStart, () -> {
         // expected: the first day of the week of each date -> sum of the totals
         Map<LocalDate, Double> expected = new TreeMap<>();
         int first = firstDayOf(weekStart);

         for(int i = 0; i < WEEK_DATES.length; i++) {
            LocalDate day = LocalDate.parse(WEEK_DATES[i]);
            int dow = day.getDayOfWeek().getValue() % 7 + 1;   // Calendar numbering, Sunday = 1
            expected.merge(day.minusDays(Math.floorMod(dow - first, 7)), (double) (1 << i),
                           Double::sum);
         }

         Scenario sc = new Scenario("week, week.start=" + weekStart, datedTypes(), weekData(), 2,
                                    false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.WEEK_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).expect((rows, path) -> {
            assertEquals(expected.size() + 1, rows.size(), path + ": " + rows);
            int i = 1;

            for(Map.Entry<LocalDate, Double> e : expected.entrySet()) {
               assertTrue(same(Date.valueOf(e.getKey()), rows.get(i).get(0)),
                          path + " row " + i + ": expected " + e.getKey() + " in " + rows);
               assertTrue(same(e.getValue(), rows.get(i).get(1)), path + " row " + i + ": " + rows);
               i++;
            }
         });
         quickPathAndScriptPathGiveTheSameCells(sc);
      });
   }

   // ---- date groups at the edges of the JVM's time zone. The group of a date is the local year,
   // quarter, month, day or hour, so a row near midnight, new year or a clock change must land
   // in the group of its local time, on both paths. The rows are the instants around a few local
   // boundaries (the leap day, the end of a quarter and of a year) and around the first two clock
   // changes of 2025 in the zone, if it has any; the expected groups are computed with java.time
   // in the same zone. The zone is the JVM's (America/New_York in the build); to try another zone
   // run the class with _JAVA_OPTIONS=-Duser.timezone=Asia/Tokyo, which overrides the build's.

   private static List<ZonedDateTime> zoneEdges() {
      ZoneId zone = TimeZone.getDefault().toZoneId();
      List<ZonedDateTime> list = new ArrayList<>();

      for(String local : new String[] { "2024-02-29T23:59:59", "2024-03-01T00:00:00",
                                        "2025-03-31T23:59:59", "2025-04-01T00:00:00",
                                        "2025-12-31T23:59:59", "2026-01-01T00:00:00",
                                        "2026-01-04T12:00:00" })
      {
         list.add(LocalDateTime.parse(local).atZone(zone));
      }

      Instant end = LocalDate.of(2026, 1, 1).atStartOfDay(zone).toInstant();
      ZoneOffsetTransition t = zone.getRules().nextTransition(
         LocalDate.of(2025, 1, 1).atStartOfDay(zone).toInstant());

      for(int k = 0; k < 2 && t != null && t.getInstant().isBefore(end); k++) {
         for(long seconds : new long[] { -1, 0, 1800, 3660, 5400 }) {
            list.add(t.getInstant().plusSeconds(seconds).atZone(zone));
         }

         t = zone.getRules().nextTransition(t.getInstant());
      }

      return list;
   }

   /** The local value that the level groups by, as a number that orders like the group. */
   private static long dateKey(int level, ZonedDateTime z) {
      switch(level) {
      case XConstants.YEAR_DATE_GROUP: return z.getYear();
      case XConstants.QUARTER_DATE_GROUP: return z.getYear() * 10L + (z.getMonthValue() - 1) / 3;
      case XConstants.MONTH_DATE_GROUP: return z.getYear() * 100L + z.getMonthValue();
      case XConstants.DAY_DATE_GROUP: return z.toLocalDate().toEpochDay();
      case XConstants.HOUR_DATE_GROUP:
         return z.toLocalDateTime().truncatedTo(ChronoUnit.HOURS).toEpochSecond(ZoneOffset.UTC);
      case XConstants.QUARTER_OF_YEAR_DATE_GROUP: return (z.getMonthValue() - 1) / 3;
      case XConstants.MONTH_OF_YEAR_DATE_GROUP: return z.getMonthValue();
      case XConstants.DAY_OF_MONTH_DATE_GROUP: return z.getDayOfMonth();
      case XConstants.DAY_OF_WEEK_DATE_GROUP: return z.getDayOfWeek().getValue() % 7;
      case XConstants.HOUR_OF_DAY_DATE_GROUP: return z.getHour();
      case XConstants.MINUTE_DATE_GROUP:
         return z.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES).toEpochSecond(ZoneOffset.UTC);
      case XConstants.MINUTE_OF_HOUR_DATE_GROUP: return z.getMinute();
      default: throw new IllegalArgumentException("level " + level);
      }
   }

   static Stream<Arguments> timestampLevels() {
      return Stream.of(
         Arguments.of("year", XConstants.YEAR_DATE_GROUP),
         Arguments.of("quarter", XConstants.QUARTER_DATE_GROUP),
         Arguments.of("month", XConstants.MONTH_DATE_GROUP),
         Arguments.of("day", XConstants.DAY_DATE_GROUP),
         Arguments.of("hour", XConstants.HOUR_DATE_GROUP),
         Arguments.of("quarter of year", XConstants.QUARTER_OF_YEAR_DATE_GROUP),
         Arguments.of("month of year", XConstants.MONTH_OF_YEAR_DATE_GROUP),
         Arguments.of("day of month", XConstants.DAY_OF_MONTH_DATE_GROUP),
         Arguments.of("day of week", XConstants.DAY_OF_WEEK_DATE_GROUP),
         Arguments.of("hour of day", XConstants.HOUR_OF_DAY_DATE_GROUP),
         Arguments.of("minute", XConstants.MINUTE_DATE_GROUP),
         Arguments.of("minute of hour", XConstants.MINUTE_OF_HOUR_DATE_GROUP));
   }

   /** The levels a date (without a time) can be grouped by. */
   static Stream<Arguments> dateLevels() {
      Set<Integer> withTime = Set.of(XConstants.HOUR_DATE_GROUP, XConstants.HOUR_OF_DAY_DATE_GROUP,
                                     XConstants.MINUTE_DATE_GROUP,
                                     XConstants.MINUTE_OF_HOUR_DATE_GROUP);
      return timestampLevels().filter(a -> !withTime.contains((int) a.get()[1]));
   }

   /**
    * The two paths differ by one thing here that is not a difference of the table: the hour that
    * a clock change repeats has one label, "01:00", but each path may pick another of its two
    * instants. The labels are the same when they read the same in the zone.
    */
   private static List<String> labelDiffs(List<List<Object>> quick, List<List<Object>> script) {
      List<String> diffs = new ArrayList<>();

      if(quick.size() != script.size()) {
         diffs.add("row count: quick " + quick.size() + " script " + script.size());
         return diffs;
      }

      SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

      for(int r = 0; r < quick.size(); r++) {
         Object a = quick.get(r).get(0);
         Object b = script.get(r).get(0);
         boolean sameLabel = same(a, b) ||
            a instanceof java.util.Date && b instanceof java.util.Date &&
            format.format(a).equals(format.format(b));

         if(!sameLabel) {
            diffs.add("[" + r + ",0] quick=" + show(a) + " script=" + show(b));
         }

         if(!same(quick.get(r).get(1), script.get(r).get(1))) {
            diffs.add("[" + r + ",1] quick=" + show(quick.get(r).get(1)) + " script=" +
                      show(script.get(r).get(1)));
         }
      }

      return diffs;
   }

   private void assertDateGroupsAtTheZoneEdges(String type, int level) throws Exception {
      List<ZonedDateTime> edges = zoneEdges();

      if(level == XConstants.HOUR_DATE_GROUP) {
         // The group time is built from the local fields (the hour at minute 0). When a clock
         // change is not a whole hour (Pacific/Chatham, 02:45 to 03:45) a row in the partial hour
         // after it, 03:45, has the group time 03:00, which does not exist; it is moved to 04:00
         // and joins the rows of that hour, on both paths. Not covered here.
         edges.removeIf(z -> TimeZone.getDefault().toZoneId().getRules()
            .getValidOffsets(z.toLocalDateTime().truncatedTo(ChronoUnit.HOURS)).isEmpty());
      }

      Object[][] data = new Object[edges.size() + 1][];
      data[0] = new Object[] { "When", "Total" };
      Map<Long, Double> expected = new TreeMap<>();

      for(int i = 0; i < edges.size(); i++) {
         ZonedDateTime z = edges.get(i);
         double weight = 1L << i;
         Object when = type.equals(XSchema.DATE) ? Date.valueOf(z.toLocalDate())
            : Timestamp.from(z.toInstant());
         data[i + 1] = new Object[] { when, weight };
         expected.merge(dateKey(level, z), weight, Double::sum);
      }

      Scenario sc = new Scenario("zone edges " + type + " " + level, new String[] { type,
                                 XSchema.DOUBLE }, data, 2, false, l -> {
         l.setCellBinding(1, 0, dateGroup(level, 1));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      String where = TimeZone.getDefault().getID() + ", " + type + ", level " + level;
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(List.of(), labelDiffs(quick, script), where + ": quick path vs script path");

      for(List<List<Object>> rows : List.of(quick, script)) {
         List<Double> sums = rows.subList(1, rows.size()).stream()
            .map(r -> numberOf(r.get(1))).collect(Collectors.toList());
         assertEquals(new ArrayList<>(expected.values()), sums,
                      where + (rows == quick ? ", quick path: " : ", script path: ") + rows);
      }
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("timestampLevels")
   void aTimestampIsGroupedByItsLocalTimeAtTheEdgesOfTheZoneOnBothPaths(String name, int level)
      throws Exception
   {
      assertDateGroupsAtTheZoneEdges(XSchema.TIME_INSTANT, level);
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("dateLevels")
   void aDateIsGroupedByItsLocalDayAtTheEdgesOfTheZoneOnBothPaths(String name, int level)
      throws Exception
   {
      assertDateGroupsAtTheZoneEdges(XSchema.DATE, level);
   }

   // ---- the percent options of a summary cell. The Freehand editor offers Row Group (4), Row
   // GrandTotal (16), Col Group (8) and Col GrandTotal (32), by the groups the cell has; the
   // options 1 (Group) and 2 (GrandTotal) are not offered but can be in an older asset. The
   // expected values are computed by hand:
   //   one group: East 40, North 5, West 35, total 80
   //   nested: East x 40, East y 20, North z 1, West x 5, West y 25, West z 15, total 106 (East 60,
   //   North 1, West 45); the rows come as East/x, East/y, North/z, West/x, West/y, West/z
   //   horizontal: the same data with Cat across; East has no z, North has no x and y.

   private static final double[] ONE = { 1, 1, 1 };
   private static final double[] SHARE_OF_80 = { 40.0 / 80, 5.0 / 80, 35.0 / 80 };
   private static final double[] ALL_ONE_6 = { 1, 1, 1, 1, 1, 1 };
   private static final double[] NESTED_IN_PARENT = { 40.0 / 60, 20.0 / 60, 1, 5.0 / 45, 25.0 / 45,
                                                      15.0 / 45 };
   private static final double[] NESTED_IN_TOTAL = { 40.0 / 106, 20.0 / 106, 1.0 / 106, 5.0 / 106,
                                                     25.0 / 106, 15.0 / 106 };
   private static final double[] NESTED_OUTER = { 60.0 / 106, 60.0 / 106, 1.0 / 106, 45.0 / 106,
                                                  45.0 / 106, 45.0 / 106 };

   private static Object[][] percentPlain() {
      return sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                   row("North", 4, 5.0), row("West", 5, 15.0));
   }

   private static Object[][] percentNested() {
      return nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                    nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                    nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                    nrow("North", "z", 7, 1.0));
   }

   private static Scenario percentOneGroup(int code, double[] expected) {
      return new Scenario("percent one group Sum<" + code + ">", percentPlain(), 3, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
         l.setCellBinding(1, 2, summary("Total", "Sum<" + code + ">"));
      }).expect((rows, path) -> {
         for(int i = 0; i < 3; i++) {
            assertTrue(same(expected[i], rows.get(i + 1).get(2)),
                       path + " group " + i + ": " + rows);
         }
      });
   }

   private static Scenario percentNestedGroups(int code, double[] inner, double[] outer) {
      return new Scenario("percent nested Sum<" + code + ">", nestedTypes(), percentNested(), 4,
                          false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, cat);
         TableCellBinding in = summary("Total", "Sum<" + code + ">");
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", "Sum<" + code + ">"));
      }).expect((rows, path) -> {
         assertEquals(7, rows.size(), path + ": " + rows);

         for(int i = 0; i < 6; i++) {
            assertTrue(same(inner[i], rows.get(i + 1).get(2)), path + " inner " + i + ": " + rows);
            assertTrue(same(outer[i], rows.get(i + 1).get(3)), path + " outer " + i + ": " + rows);
         }
      });
   }

   /** Rows East, North, West; columns x, y, z; null for a pair without data. */
   private static Scenario percentHorizontal(int code, Double[][] expected) {
      return new Scenario("percent empty intersection Sum<" + code + ">", nestedTypes(),
                          percentNested(), 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding cell = summary("Total", "Sum<" + code + ">");
         cell.setRowGroup(GROUP_CELL);
         cell.setColGroup("g2");
         l.setCellBinding(1, 1, cell);
      }).expect((rows, path) -> {
         assertEquals(4, rows.size(), path + ": " + rows);

         for(int r = 0; r < 3; r++) {
            for(int c = 0; c < 3; c++) {
               // a pair without data is blank on both paths (Bug #82479, decision: blank)
               if(expected[r][c] != null) {
                  assertTrue(same(expected[r][c], rows.get(r + 1).get(c + 1)),
                             path + " [" + r + "," + c + "]: " + rows);
               }
               else {
                  assertNull(rows.get(r + 1).get(c + 1), path + " [" + r + "," + c + "]: " + rows);
               }
            }
         }
      });
   }

   static Stream<Scenario> percentScenarios() {
      Double[][] byRow = {
         { 40.0 / 45, 20.0 / 45, null }, { null, null, 1.0 / 16 },
         { 5.0 / 45, 25.0 / 45, 15.0 / 16 } };
      Double[][] byColumn = {
         { 40.0 / 60, 20.0 / 60, null }, { null, null, 1.0 }, { 5.0 / 45, 25.0 / 45, 15.0 / 45 } };

      return Stream.of(
         percentOneGroup(4, SHARE_OF_80), percentOneGroup(16, SHARE_OF_80),
         percentOneGroup(8, ONE), percentOneGroup(32, ONE),
         percentNestedGroups(4, NESTED_IN_PARENT, NESTED_OUTER),
         percentNestedGroups(16, NESTED_IN_TOTAL, NESTED_OUTER),
         percentNestedGroups(8, ALL_ONE_6, ALL_ONE_6),
         percentNestedGroups(32, ALL_ONE_6, ALL_ONE_6),
         percentHorizontal(4, byRow), percentHorizontal(16, byRow),
         percentHorizontal(8, byColumn), percentHorizontal(32, byColumn));
   }

   // The options Group (1) and GrandTotal (2): both paths give the shares (Bug #82480: the crosstab
   // path gave 100% for every group; the editor does not offer these options any more)
   @ParameterizedTest(name = "Sum<{0}>")
   @ValueSource(ints = { 1, 2 })
   void legacyPercentGroupAndGrandTotalGiveTheSharesOnBothPaths(int code) throws Exception {
      List<List<Object>> script = run(percentOneGroup(code, SHARE_OF_80), true);

      for(int i = 0; i < 3; i++) {
         assertTrue(same(SHARE_OF_80[i], script.get(i + 1).get(2)), "script path: " + script);
      }

      double[] inner = code == 1 ? NESTED_IN_PARENT : NESTED_IN_TOTAL;
      List<List<Object>> nested = run(percentNestedGroups(code, inner, NESTED_OUTER), true);

      for(int i = 0; i < 6; i++) {
         assertTrue(same(inner[i], nested.get(i + 1).get(2)), "script path inner: " + nested);
         assertTrue(same(NESTED_OUTER[i], nested.get(i + 1).get(3)), "script path outer: " + nested);
      }

      List<List<Object>> quick = run(percentOneGroup(code, SHARE_OF_80), false);

      for(int i = 0; i < 3; i++) {
         assertTrue(same(SHARE_OF_80[i], quick.get(i + 1).get(2)), "crosstab path: " + quick);
      }
   }

   // ---- the grand total after a Top N without Others covers the shown groups, on both paths and
   // for every function (Bug #82408, decision (a)). A Top N on the inner group agrees as well.

   private static Object[][] topNData() {
      return nested(nrow("A", "x", 1, 100.0), nrow("A", "y", 1, 50.0), nrow("B", "x", 1, 90.0),
                    nrow("B", "z", 1, 40.0), nrow("C", "x", 1, 80.0), nrow("C", "y", 1, 30.0),
                    nrow("D", "z", 1, 20.0), nrow("E", "y", 1, 10.0));
   }

   /** Columns in which the two paths of the scenario differ. */
   private Set<Integer> differingColumns(Scenario sc) throws Exception {
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(quick.size(), script.size(), sc.name + ": the groups differ");
      Set<Integer> cols = new TreeSet<>();

      for(String d : diff(quick, script, sc.cols, false)) {
         cols.add(Integer.parseInt(d.substring(d.indexOf(',') + 1, d.indexOf(']'))));
      }

      return cols;
   }

   @ParameterizedTest(name = "{0}")
   @ValueSource(strings = { "Sum", "Count", "Median", "Average", "DistinctCount" })
   void topNWithoutOthersAgreesOnBothPathsForEveryFunction(String f) throws Exception {
      // one group, top 2: group summary (1), grand total (2), grand total count (3)
      Scenario one = new Scenario("top 2 " + f, nestedTypes(), topNData(), 4, false, l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, false));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", f));
         TableCellBinding all = summary("Total", f);
         all.setRowGroup(null);
         l.setCellBinding(1, 2, all);
         TableCellBinding count = summary("Total", "Count");
         count.setRowGroup(null);
         l.setCellBinding(1, 3, count);
      });
      // Bug #82408: the grand totals cover the shown groups on both paths
      assertEquals(Set.of(), differingColumns(one), "one group, " + f);

      // outer group top 2: inner summary (2), outer summary (3), grand total (4)
      Scenario nestedTop = new Scenario("outer top 2 " + f, nestedTypes(), topNData(), 5, false,
                                        l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, false));
         l.setCellBinding(1, 0, g);
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding in = summary("Total", f);
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", f));
         TableCellBinding all = summary("Total", f);
         all.setRowGroup(null);
         l.setCellBinding(1, 4, all);
      });
      assertEquals(Set.of(), differingColumns(nestedTop), "outer group, " + f);
   }

   @ParameterizedTest(name = "{0}")
   @ValueSource(strings = { "Sum", "Count", "Median", "Average", "DistinctCount" })
   void topNOnTheInnerGroupAgreesOnBothPathsForEveryFunction(String f) throws Exception {
      Scenario sc = new Scenario("inner top 2 " + f, nestedTypes(), topNData(), 5, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         inner.setTopN(topN(2, false));
         l.setCellBinding(1, 1, inner);
         TableCellBinding in = summary("Total", f);
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", f));
         TableCellBinding all = summary("Total", f);
         all.setRowGroup(null);
         l.setCellBinding(1, 4, all);
      });
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   // ---- a Freehand table bound to another viewsheet assembly (SourceInfo.VS_ASSEMBLY). It never
   // runs as temp crosstabs: the data of the source assembly is the base table, so both runs use
   // the script path. The expected cells are computed by hand.

   private static TableVSAssembly vsTable(Viewsheet vs, String name) {
      TableVSAssembly t = new TableVSAssembly(vs, name);
      t.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      ColumnSelection cols = new ColumnSelection();

      for(String[] c : new String[][] { { "Region", XSchema.STRING }, { "Cat", XSchema.STRING },
                                        { "Qty", XSchema.INTEGER }, { "Total", XSchema.DOUBLE } })
      {
         ColumnRef ref = new ColumnRef(new AttributeRef(null, c[0]));
         ref.setDataType(c[1]);
         cols.addAttribute(ref);
      }

      t.setColumnSelection(cols);
      vs.addAssembly(t);
      return t;
   }

   /** Rows Region, optional column header Cat, Sum of Total. */
   private static CrosstabVSAssembly vsCrosstab(Viewsheet vs, String name, boolean totals,
                                                boolean colDim)
   {
      CrosstabVSAssembly ct = new CrosstabVSAssembly(vs, name);
      ct.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      VSCrosstabInfo info = ct.getVSCrosstabInfo();
      info.setDesignRowHeaders(new VSDimensionRef[] { CrosstabVSAQuerySupport.dim("Region") });
      info.setDesignColHeaders(colDim ? new VSDimensionRef[] { CrosstabVSAQuerySupport.dim("Cat") }
                                      : new VSDimensionRef[0]);
      info.setDesignAggregates(new VSAggregateRef[] {
         CrosstabVSAQuerySupport.agg("Total", AggregateFormula.SUM) });
      info.setRowTotalVisibleValue(totals + "");
      info.setColTotalVisibleValue(totals + "");
      vs.addAssembly(ct);
      return ct;
   }

   /** East 60 (x 40, y 20), West 20 (x 5, z 15), North 1 (z 1); Total. */
   private static Object[][] vsSourceData() {
      return nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                    nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                    nrow("West", "z", 5, 15.0), nrow("North", "z", 7, 1.0));
   }

   /** Source1 (table or crosstab) and a Freehand Calc1 over it: group Region, one summary. */
   private Scenario vsSourceScenario(String kind, String column, String formula, int cols) {
      return new Scenario("vs source " + kind, nestedTypes(), vsSourceData(), cols, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary(column, formula));
      }).setup((vs, calc) -> {
         switch(kind) {
         case "table" -> vsTable(vs, "Source1");
         case "crosstab" -> vsCrosstab(vs, "Source1", false, false);
         case "totals" -> vsCrosstab(vs, "Source1", true, false);
         default -> vsCrosstab(vs, "Source1", false, true);
         }

         calc.setSourceInfo(new SourceInfo(SourceInfo.VS_ASSEMBLY, null,
                                           Assembly.TABLE_VS_BOUND + "Source1"));
      });
   }

   @Test
   void freehandOverATableAssemblyGivesTheSameAsOverTheWorksheetTable() throws Exception {
      assertBothPaths(vsSourceScenario("table", "Total", "Sum", 2),
                      List.of(row(null, null), row("East", 60.0), row("North", 1.0),
                              row("West", 20.0)));
      assertBothPaths(vsSourceScenario("table", "Total", "Count", 2),
                      List.of(row(null, null), row("East", 3.0), row("North", 1.0), row("West", 2.0)));
      assertBothPaths(vsSourceScenario("table", "Total", "Max", 2),
                      List.of(row(null, null), row("East", 30.0), row("North", 1.0),
                              row("West", 15.0)));
   }

   /**
    * The data of a crosstab source gets its column names cleaned (parentheses become an
    * underscore): the column "Sum(Total)" is read as Sum_Total_.
    */
   @Test
   void freehandOverACrosstabAssemblyReadsTheAggregateColumnUnderTheCleanedName() throws Exception {
      List<List<Object>> expected =
         List.of(row(null, null), row("East", 60.0), row("North", 1.0), row("West", 20.0));
      assertBothPaths(vsSourceScenario("crosstab", "Sum_Total_", "Sum", 2), expected);

      // the name shown by the crosstab does not find the column: a calc table reads data[...]
      // strictly (#78685, #79226), so the cell shows an error, not a blank
      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "crosstab path (falls back)";
         List<List<Object>> rows = run(vsSourceScenario("crosstab", "Sum(Total)", "Sum", 2), script);
         assertEquals(Arrays.asList(null, "East", "North", "West"),
                      rows.stream().map(r -> r.get(0)).toList(), path);

         for(List<Object> r : rows.subList(1, rows.size())) {
            assertTrue(r.get(1) instanceof String s && s.startsWith(
                          "ERROR: JavaScript error: Column \"Sum(Total)\" not found in the data table"),
                       path + ": " + r);
         }
      }
   }

   /** The rows of the source are all data of the Freehand, the Grand Total row of a crosstab too. */
   @Test
   void freehandOverACrosstabAssemblyWithTotalsTreatsTheGrandTotalRowAsAGroup() throws Exception {
      assertBothPaths(vsSourceScenario("totals", "Sum_Total_", "Sum", 2),
                      List.of(row(null, null), row("East", 60.0), row("Grand Total", 81.0),
                              row("North", 1.0), row("West", 20.0)));
   }

   /** The columns of a crosstab with a column header are named by the values of the data. */
   @Test
   void freehandOverACrosstabAssemblyWithAColumnHeaderReadsTheColumnsByTheirValues() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(vsSourceScenario("columns", "x", "Sum", 2), script);
         assertEquals(row("East", 40.0), rows.get(1), "East x");
         assertEquals(row("West", 5.0), rows.get(3), "West x");
         Object north = rows.get(2).get(1);
         assertTrue(north == null || Double.valueOf(0.0).equals(north), "North has no x: " + north);
      }
   }

   /**
    * A condition on the source assembly changes the data of the Freehand table that is bound to it
    * after a reset of the source, as a selection or a brush does.
    */
   @Test
   void freehandOverAnAssemblyFollowsAConditionOnTheSource() throws Exception {
      for(String kind : new String[] { "table", "crosstab" }) {
         DynamicBindableVSAssembly source = openFreehandOverSource(kind);
         assertEquals("null,null ; East,60.0 ; North,1.0 ; West,20.0", sandboxRows("Calc1"), kind);

         Condition cond = new Condition(XSchema.STRING);
         cond.setOperation(XCondition.EQUAL_TO);
         cond.addValue("East");
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "Region")), cond, 0));
         source.setPreConditionList(list);
         box.reset(null, new Assembly[] { (Assembly) source }, new ChangedAssemblyList(), false, false,
                   null);
         assertEquals("null,null ; East,60.0", sandboxRows("Calc1"), kind + " with the condition");

         source.setPreConditionList(null);
         box.reset(null, new Assembly[] { (Assembly) source }, new ChangedAssemblyList(), false, false,
                   null);
         assertEquals("null,null ; East,60.0 ; North,1.0 ; West,20.0", sandboxRows("Calc1"),
                      kind + " with the condition removed");
      }
   }

   /** Opens a sandbox with the Source1 assembly and the Freehand Calc1 over it. */
   private DynamicBindableVSAssembly openFreehandOverSource(String kind) throws Exception {
      Viewsheet vs = newViewsheet(nestedTypes(), vsSourceData());
      DynamicBindableVSAssembly source = kind.equals("table") ? vsTable(vs, "Source1")
         : vsCrosstab(vs, "Source1", false, false);
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "Calc1");
      calc.setSourceInfo(new SourceInfo(SourceInfo.VS_ASSEMBLY, null,
                                        Assembly.TABLE_VS_BOUND + "Source1"));
      TableLayout layout = calc.getTableLayout();
      layout.setColCount(2);
      layout.setCellBinding(1, 0, group("Region"));
      layout.setCellBinding(1, 1, summary(kind.equals("table") ? "Total" : "Sum_Total_", "Sum"));
      vs.addAssembly(calc);
      openSandbox(vs, false);
      return source;
   }

   /** The first two columns of the data of an assembly, as "a,b ; c,d". */
   private String sandboxRows(String name) throws Exception {
      Object data = box.getData(name);
      TableLens lens = data instanceof VSDataSet ? ((VSDataSet) data).getTable() : (TableLens) data;
      lens.moreRows(TableLens.EOT);
      StringBuilder sb = new StringBuilder();

      for(int r = 0; r < lens.getRowCount(); r++) {
         sb.append(r > 0 ? " ; " : "");

         for(int c = 0; c < Math.min(lens.getColCount(), 2); c++) {
            sb.append(c > 0 ? "," : "").append(lens.getObject(r, c));
         }
      }

      return sb.toString();
   }

   // Bug #82915: a group value that is exactly * was taken for the * wildcard of the range
   // (data['v@g:*'] = all groups), so on the quick path the * row got the crosstab's Grand Total.
   @Test
   void aGroupValueThatIsAnAsteriskIsAGroupOfItsOwnInEveryLayout() throws Exception {
      run(sweepScenario("plain", "plain", new String[] { "*", "West", "North" }), false);
      assertTrue(boundTables.stream().anyMatch(
                    n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX)),
                 "the quick path ran no temp crosstab: " + boundTables);

      List<String> mismatches = new ArrayList<>();

      for(String kind : new String[] { "plain", "topn2", "topn2others", "sortval", "manual" }) {
         // * as the biggest group, and as the smallest one
         mismatches.addAll(sweepAll(kind, List.of("*"), false));

         for(String m : sweepMismatches(kind, "plain", new String[] { "East", "West", "*" })) {
            mismatches.add(kind + " value * (smallest) " + m);
         }
      }

      assertEquals(List.of(), mismatches);
   }

   // Bug #82915: * as the outer and as the inner group value of a nested layout.
   @Test
   void aNestedGroupValueThatIsAnAsteriskIsAGroupOfItsOwn() throws Exception {
      Scenario sc = nestedSumScenario("nested *", nested(
         nrow("*", "a", 1, 10.0), nrow("*", "b", 2, 20.0), nrow("East", "a", 3, 1.0),
         nrow("East", "*", 4, 2.0), nrow("West", "a", 5, 100.0)));
      assertBothPaths(sc, List.of(row(null, null, null, null),
                                  row("*", "a", 10.0, 30.0), row("*", "b", 20.0, 30.0),
                                  row("East", "*", 2.0, 3.0), row("East", "a", 1.0, 3.0),
                                  row("West", "a", 100.0, 100.0)));
   }

   // Bug #82915: $s['g1:$g1'] in the * row is the sum of the * group, while a * typed in the
   // range ($s['g1:*']) still means all the groups. A formula cell runs on the script path.
   @Test
   void aCellReferenceQualifiedByTheAsteriskGroupValueSelectsOnlyThatGroup() throws Exception {
      Scenario sc = new Scenario("$s * group", new String[] { XSchema.STRING, XSchema.DOUBLE },
                                 new Object[][] {
         { "g", "v" }, { "*", 10.0 }, { "West", 20.0 }, { "*", 30.0 }, { "North", 5.0 },
         { "West", 15.0 } }, 3, false, l -> {
         l.setCellBinding(0, 2, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum($s['g1:*'])"));
         l.setCellBinding(1, 0, group("g"));
         TableCellBinding s = summary("v", "Sum");
         s.setCellName("s");
         l.setCellBinding(1, 1, s);
         TableCellBinding f = new TableCellBinding(CellBinding.BIND_FORMULA, "sum($s['g1:$g1'])");
         f.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 2, f);
      });
      assertBothPaths(sc, List.of(row(null, null, (Object) 80.0), row("*", 40.0, 40.0),
                                  row("North", 5.0, 5.0), row("West", 35.0, 35.0)));
   }

   // ---- special characters in names and values of the generated script (escape sweep). The
   // layouts: plain group, Top N, Top N with Others, sort by value, manual order, named group.

   static final String[] SWEEP_TEXTS = { "O'Brien", "Say \"hi\"", "a,b", "a:b", "back\\slash", "x)y",
                                         "(x", "a=b", "x]y", "[x", "a;b", "a@b", "100%", "a|b" };

   /**
    * Sums: v0 = 40, v1 = 35, v2 = 5. Rows (v0, 10), (v1, 20), (v0, 30), (v2, 5), (v1, 15) in the
    * columns "g NAME" and "v NAME".
    */
   private static Scenario sweepScenario(String kind, String colName, String[] vals) {
      String group = "g " + colName;
      String value = "v " + colName;
      Object[][] data = {
         { group, value },
         { vals[0], 10.0 }, { vals[1], 20.0 }, { vals[0], 30.0 }, { vals[2], 5.0 },
         { vals[1], 15.0 } };
      return new Scenario("sweep " + kind, new String[] { XSchema.STRING, XSchema.DOUBLE }, data, 2,
                          false, l -> {
         TableCellBinding g = group(group);

         switch(kind) {
         case "topn2" -> g.setTopN(topN(2, false));
         case "topn2others" -> g.setTopN(topN(2, true));
         case "sortval" -> {
            g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC);
            g.getOrderInfo(true).setSortByCol(0);
         }
         case "manual" -> {
            OrderInfo o = g.getOrderInfo(true);
            o.setOrder(XConstants.SORT_SPECIFIC);
            o.setManualOrder(new ArrayList<>(List.of(vals[2], vals[0], vals[1])));
         }
         case "named" -> {
            OrderInfo o = new OrderInfo();
            SNamedGroupInfo ng = new SimpleNamedGroupInfo();
            ng.setGroupValue("Coast", new ArrayList<>(List.of(vals[0])));
            o.setNamedGroupInfo(ng);
            o.setOthers(GROUP_OTHERS);
            g.setOrderInfo(o);
         }
         default -> { }
         }

         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary(value, "Sum"));
      });
   }

   /** What the layout must give, as "name=sum" in the order of the rows. */
   private static List<String> sweepExpected(String kind, String[] vals) {
      return switch(kind) {
         case "topn2" -> List.of(vals[0] + "=40.0", vals[1] + "=35.0");
         case "topn2others" -> List.of(vals[0] + "=40.0", vals[1] + "=35.0", "Others=5.0");
         case "sortval" -> List.of(vals[0] + "=40.0", vals[1] + "=35.0", vals[2] + "=5.0");
         case "manual" -> List.of(vals[2] + "=5.0", vals[0] + "=40.0", vals[1] + "=35.0");
         case "named" -> List.of("Coast=40.0", "Others=40.0");
         default -> List.of(vals[0] + "=40.0", vals[1] + "=35.0", vals[2] + "=5.0");
      };
   }

   /** The differences from the expected rows on both paths; an empty list is a pass. */
   private List<String> sweepMismatches(String kind, String colName, String[] vals) {
      List<String> out = new ArrayList<>();
      boolean ordered = !kind.equals("plain") && !kind.equals("topn2") &&
         !kind.equals("topn2others") &&
         !kind.equals("named");

      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script" : "crosstab";

         try {
            List<List<Object>> rows = run(sweepScenario(kind, colName, vals), script);
            List<String> actual = new ArrayList<>();

            for(List<Object> r : rows.subList(1, rows.size())) {
               String label = String.valueOf(r.get(0));
               actual.add((label.startsWith("Others") ? "Others" : label) + "=" + r.get(1));
            }

            List<String> expected = sweepExpected(kind, vals);

            if(!ordered) {
               actual = new ArrayList<>(new TreeSet<>(actual));
               expected = new ArrayList<>(new TreeSet<>(expected));
            }

            if(!expected.equals(actual)) {
               out.add(path + ": expected " + expected + " got " + actual);
            }
         }
         catch(Throwable e) {
            out.add(path + ": exception " + causes(e));
         }
      }

      return out;
   }

   private static final String[] SWEEP_PLAIN_VALUES = { "East", "West", "North" };

   /** Column names with a backslash: no data in any layout, Bug #82472. */
   private static final Set<String> SWEEP_UNSUPPORTED_NAMES = Set.of("back\\slash");

   private static List<String> sweepNames(String... exclude) {
      Set<String> skip = new HashSet<>(SWEEP_UNSUPPORTED_NAMES);
      skip.addAll(List.of(exclude));
      return Arrays.stream(SWEEP_TEXTS).filter(t -> !skip.contains(t)).toList();
   }

   /** Mismatches of a layout for the column names, or the data values, of the texts. */
   private List<String> sweepAll(String kind, List<String> texts, boolean asName) {
      List<String> out = new ArrayList<>();

      for(String text : texts) {
         for(String m : asName ? sweepMismatches(kind, text, SWEEP_PLAIN_VALUES)
                               : sweepMismatches(kind, "plain",
                                                 new String[] { text, "West", "North" }))
         {
            out.add(kind + " " + (asName ? "column " : "value ") + text + " " + m);
         }
      }

      return out;
   }

   /**
    * Bug #82915: a group whose value is * gets a wrong sum on the quick path (rows of the other
    * groups are added in); the script path is right.
    */
   @Test
   void aGroupValueOfAnAsteriskGivesItsOwnSumInEveryLayout() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String kind : new String[] { "plain", "topn2", "topn2others", "sortval", "manual" }) {
         mismatches.addAll(sweepAll(kind, List.of("*"), false));
      }

      assertEquals(List.of(), mismatches);
   }

   /**
    * Bug #82916, incomplete fix of #82472: column names with ?, ; or @ give no data in the named
    * group layout (both paths), and names with @ give no data in Top N with Others on the script
    * path.
    */
   @Test
   void columnNamesWithQuestionMarkSemicolonAndAtGiveDataInTheNamedAndOthersLayouts()
      throws Exception
   {
      List<String> mismatches = new ArrayList<>();
      mismatches.addAll(sweepAll("named", List.of("?", "a?b", "?x", "a;b", "a@b?c;d"), true));
      mismatches.addAll(sweepAll("topn2others", List.of("a@b", "a@b?c;d"), true));
      assertEquals(List.of(), mismatches);
   }

   /**
    * #82564 (rejected, accepted difference): a Top N (no Others) on an INNER group. The outer-level summary and the grand
    * total add up the shown inner groups on the quick path (East 107, total 209) and all rows on
    * the script path (East 129, total 231). #82408 decided that totals cover the shown groups, and
    * its fix applies to the outermost Top N only; whether an inner Top N should follow is the
    * question of #82564. East has three inner groups (A 70, B 37, C 22), Top 2 hides C.
    * The 9 pinned cells are the accepted difference: update or remove this test when #82564 is
    * reopened or the totals of an inner Top N are changed.
    */
   @Test
   void totalsAfterATopNOnAnInnerGroupDifferBetweenThePaths() throws Exception {
      Object[][] data = nested(
         new Object[] { "East", "C", 22, 75.0 }, new Object[] { "North", "B", 28, 61.0 },
         new Object[] { "East", "A", 40, 15.0 }, new Object[] { "West", "C", null, 44.0 },
         new Object[] { "East", "A", 30, 47.0 }, new Object[] { "North", "A", 38, 99.0 },
         new Object[] { "South", "B", 22, 31.0 }, new Object[] { "West", "A", 0, 88.0 },
         new Object[] { "East", "B", 37, null }, new Object[] { "West", "B", 14, 38.0 });
      Scenario sc = new Scenario("inner top 2, outer total and grand total", nestedTypes(), data, 4,
                                 false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         inner.setTopN(topN(2, false));
         l.setCellBinding(1, 1, inner);
         l.setCellBinding(1, 2, summary("Qty", "Sum"));
         TableCellBinding all = summary("Qty", "Sum");
         all.setRowGroup(null);
         l.setCellBinding(1, 3, all);
      });
      // Bug #82564 was rejected: totals after an inner Top N differ between the paths and the
      // difference is accepted. Pinned as the current behavior: this turns red when it changes.
      assertEquals(List.of("[1,2] quick=107.0:Double script=129.0:Double",
                           "[1,3] quick=209.0:Double script=231.0:Double",
                           "[2,2] quick=107.0:Double script=129.0:Double",
                           "[2,3] quick=209.0:Double script=231.0:Double",
                           "[3,3] quick=209.0:Double script=231.0:Double",
                           "[4,3] quick=209.0:Double script=231.0:Double",
                           "[5,3] quick=209.0:Double script=231.0:Double",
                           "[6,3] quick=209.0:Double script=231.0:Double",
                           "[7,3] quick=209.0:Double script=231.0:Double"),
                   diff(run(sc, false), run(sc, true), 4, true));
   }

   // ---- random layouts: the same layout on the quick path and on the script path must give the
   // same cells. The two paths are two implementations of the same grouping, Top N, Others and
   // sorting; a seeded random sweep of small layouts and data finds the combinations that a hand
   // written scenario does not name. Left out on purpose: a Top N on an inner group (its totals
   // differ, #82564, see the pinned test above), and ranking by a formula whose values tie (counts,
   // variances of single rows): a tie has no defined order.

   private static final int FUZZ_SEEDS = 500;
   private static final String[] FUZZ_FORMULAS = { "Sum", "Count", "Average", "Max", "Min", "DistinctCount",
                                                   "Median", "Variance", "StandardDeviation" };

   private static Scenario randomScenario(long seed) {
      Random r = new Random(seed);
      boolean nested = r.nextBoolean();
      int rows = 6 + r.nextInt(30);
      String[] regions = { "East", "West", "North", "South" };
      String[] cats = { "A", "B", "C" };
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };

      for(int i = 1; i <= rows; i++) {
         String region = r.nextInt(10) == 0 ? null : regions[r.nextInt(regions.length)];
         String cat = r.nextInt(10) == 0 ? null : cats[r.nextInt(cats.length)];
         Integer qty = r.nextInt(10) == 0 ? null : r.nextInt(1_000_000);
         Double total = r.nextInt(10) == 0 ? null : Math.round(r.nextDouble() * 100000) / 100.0;
         data[i] = new Object[] { region, cat, qty, total };
      }

      String f1 = FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];
      String f2 = FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];
      String m1 = r.nextBoolean() ? "Qty" : "Total";
      String m2 = r.nextBoolean() ? "Qty" : "Total";
      int topN = r.nextInt(3) == 0 ? 1 + r.nextInt(3) : 0;
      boolean others = topN > 0 && r.nextBoolean();
      int sort = r.nextInt(3);   // 0 default, 1 group descending, 2 by value descending
      boolean keyKnown = List.of("Sum", "Count", "Average", "Max", "Min").contains(f1);

      if(sort == 2 && !keyKnown) {
         sort = 0;
      }

      final int sortMode = sort;
      boolean third = r.nextInt(3) == 0;

      if((topN > 0 || sort == 2) &&
         !List.of("Sum", "Average", "Max", "Min", "Median").contains(f1))
      {
         f1 = "Sum";   // counts and variances of single rows tie, and a tie has no defined order
         keyKnown = true;
      }

      final String fm1 = f1;

      String f3 = FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];
      int cols = (nested ? 4 : 3) + (third ? 1 : 0);
      String name = "seed " + seed + (nested ? " nested" : " flat") + " rows " + rows + " " + fm1 +
         "(" + m1 + ")" + " " + f2 + "(" + m2 + ")" + (topN > 0 ? " top" + topN : "") +
         (others ? " others" : "") + (sort == 1 ? " groupdesc" : sort == 2 ? " valdesc" : "") +
         (third ? " +" + f3 + "(Total)" : "");

      Scenario sc = new Scenario(name, nestedTypes(), data, cols, false, l -> {
         TableCellBinding g = group("Region");

         if(topN > 0) {
            g.setTopN(topN(topN, others));
         }

         if(sortMode == 1) {
            g.getOrderInfo(true).setOrder(XConstants.SORT_DESC);
         }
         else if(sortMode == 2) {
            g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC);
            g.getOrderInfo(true).setSortByCol(0);
         }

         l.setCellBinding(1, 0, g);

         if(nested) {
            TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
            cat.setCellName("g2");
            cat.setRowGroup(GROUP_CELL);

            l.setCellBinding(1, 1, cat);
            l.setCellBinding(1, 2, summary(m1, fm1));
            TableCellBinding in = summary(m2, f2);
            in.setRowGroup("g2");
            l.setCellBinding(1, 3, in);

            if(third) {
               l.setCellBinding(1, 4, summary("Total", f3));
            }
         }
         else {
            l.setCellBinding(1, 1, summary(m1, fm1));
            l.setCellBinding(1, 2, summary(m2, f2));

            if(third) {
               l.setCellBinding(1, 3, summary("Total", f3));
            }
         }
      });
      sc.fuzzSort = sortMode;
      sc.fuzzFormula = fm1;
      sc.fuzzMeasure = m1;
      return sc;
   }

   /** The value the outer group is sorted by: the formula of the first summary over its rows. */
   private static Double fuzzKey(Object[][] data, String region, String formula, String measure) {
      int col = measure.equals("Qty") ? 2 : 3;
      List<Double> values = new ArrayList<>();

      for(int i = 1; i < data.length; i++) {
         if(Objects.equals(data[i][0], region) && data[i][col] != null) {
            values.add(((Number) data[i][col]).doubleValue());
         }
      }

      if(values.isEmpty()) {
         return null;
      }

      return switch(formula) {
         case "Sum" -> values.stream().mapToDouble(Double::doubleValue).sum();
         case "Count" -> (double) values.size();
         case "Average" -> values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
         case "Max" -> values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
         default -> values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
      };
   }

   /** Rows that sort by value tie: compare the rows as a set, and the order by the sort value. */
   private static List<String> fuzzValueOrderProblems(Scenario sc, List<List<Object>> rows,
                                                      String path)
   {
      List<String> out = new ArrayList<>();
      Double last = null;
      Object lastRegion = "<start>";

      for(List<Object> row : rows.subList(1, rows.size())) {
         Object region = row.get(0) instanceof String ? ((String) row.get(0)).trim() : row.get(0);
         region = "".equals(region) ? null : region;

         if(Objects.equals(region, lastRegion)) {
            continue;
         }

         lastRegion = region;
         Double key = fuzzKey(sc.data, (String) region, sc.fuzzFormula, sc.fuzzMeasure);

         if(key != null && last != null && key > last + 1e-9) {
            out.add(path + ": group " + region + " (" + key + ") comes after a group with " + last);
         }

         if(key != null) {
            last = key;
         }
      }

      return out;
   }

   /** The rows with the differences of no interest removed: "Others " and "Others", "" and null. */
   private static List<List<Object>> fuzzNormalized(List<List<Object>> rows) {
      List<List<Object>> out = new ArrayList<>();

      for(List<Object> row : rows) {
         List<Object> copy = new ArrayList<>();

         for(Object o : row) {
            if(o instanceof String) {
               String s = ((String) o).trim();
               copy.add(s.isEmpty() ? null : s);
            }
            else if(o instanceof Double && ((Double) o).isNaN()) {
               copy.add(null);
            }
            else if(o instanceof Double) {
               // 9 significant digits: the two paths add floating point numbers in another order
               copy.add(new BigDecimal((Double) o).round(new MathContext(9)).doubleValue());
            }
            else {
               copy.add(o);
            }
         }

         out.add(copy);
      }

      return out;
   }

   @Test
   void randomLayoutsGiveTheSameCellsOnBothPaths() throws Exception {
      List<String> problems = new ArrayList<>();
      int compared = 0;
      int fellBack = 0;

      for(long seed = 1; seed <= FUZZ_SEEDS; seed++) {
         Scenario sc = randomScenario(seed);

         try {
            List<List<Object>> quick = run(sc, false);
            boolean quickRan = boundTables.stream().anyMatch(
               n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX));

            if(!quickRan) {
               fellBack++;
               continue;
            }

            List<List<Object>> script = run(sc, true);
            compared++;
            List<List<Object>> nq = fuzzNormalized(quick);
            List<List<Object>> ns = fuzzNormalized(script);
            List<String> diffs;

            if(sc.fuzzSort == 2) {
               // groups with the same sort value have no defined order: compare as sets
               Comparator<List<Object>> byText = Comparator.comparing(String::valueOf);
               diffs = diff(nq.stream().sorted(byText).toList(), ns.stream().sorted(byText).toList(),
                            sc.cols, true);
               diffs = new ArrayList<>(diffs);
               diffs.addAll(fuzzValueOrderProblems(sc, quick, "quick"));
               diffs.addAll(fuzzValueOrderProblems(sc, script, "script"));
            }
            else {
               diffs = diff(nq, ns, sc.cols, true);
            }

            if(!diffs.isEmpty()) {
               problems.add(sc.name + " :: " + String.join("; ", diffs.subList(0, Math.min(3, diffs.size()))));
            }
         }
         catch(Throwable e) {
            problems.add(sc.name + " :: exception " + causes(e));
         }
      }

      // measured 406 of 500; a quick path that falls back for most layouts leaves nothing compared
      assertTrue(compared >= 0.75 * FUZZ_SEEDS,
                 "the quick path ran in " + compared + " of " + FUZZ_SEEDS + " layouts, fell back in " +
                    fellBack);
      assertEquals(List.of(), problems);
   }

   // ---- random layouts, more dimensions: date groups, percent summaries and a horizontal group.
   // The same comparison as above (the quick path against the script path).

   private static final int FUZZ_DIM_SEEDS = 100;


   /** null: the two paths give the same cells; "SKIP": the quick path did not run; else the problem. */
   private String fuzzCompare(Scenario sc) {
      try {
         List<List<Object>> quick = run(sc, false);

         if(boundTables.stream().noneMatch(n -> n.startsWith(CalcTableVSAQuery.TEMP_ASSEMBLY_PREFIX))) {
            return "SKIP";
         }

         List<List<Object>> script = run(sc, true);
         List<String> diffs = diff(fuzzNormalized(quick), fuzzNormalized(script), sc.cols, true);
         return diffs.isEmpty() ? null :
            sc.name + " :: " + String.join("; ", diffs.subList(0, Math.min(3, diffs.size())));
      }
      catch(Throwable e) {
         return sc.name + " :: exception " + causes(e);
      }
   }

   private static final int[] FUZZ_DATE_LEVELS = {
      XConstants.YEAR_DATE_GROUP, XConstants.QUARTER_DATE_GROUP, XConstants.MONTH_DATE_GROUP,
      XConstants.DAY_DATE_GROUP, XConstants.QUARTER_OF_YEAR_DATE_GROUP,
      XConstants.MONTH_OF_YEAR_DATE_GROUP, XConstants.DAY_OF_MONTH_DATE_GROUP,
      XConstants.DAY_OF_WEEK_DATE_GROUP };

   private static Scenario randomDateScenario(long seed) {
      Random r = new Random(seed);
      int rows = 6 + r.nextInt(30);
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "When", "Total" };

      int sort = r.nextInt(3);

      for(int i = 1; i <= rows; i++) {
         Date when = r.nextInt(10) == 0 ? null :
            Date.valueOf(LocalDate.of(2022 + r.nextInt(3), 1 + r.nextInt(12),
                                                1 + r.nextInt(28)).toString());
         Double total = r.nextInt(10) == 0 && sort != 2 ? null :
            Math.round(r.nextDouble() * 100000) / 100.0;
         data[i] = new Object[] { when, total };
      }

      int level = FUZZ_DATE_LEVELS[r.nextInt(FUZZ_DATE_LEVELS.length)];
      int topN = r.nextInt(3) == 0 ? 1 + r.nextInt(3) : 0;
      boolean others = topN > 0 && r.nextBoolean();
      String f1 = FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];

      if((topN > 0 || sort == 2) && !List.of("Sum", "Average", "Max", "Min", "Median").contains(f1)) {
         f1 = "Sum";
      }

      final String fm1 = f1;
      String f2 = FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];
      boolean second = r.nextBoolean() && !f2.equals(f1);
      final int sortMode = sort;
      String name = "date seed " + seed + " level " + level + " rows " + rows + " " + f1 +
         (second ? " " + f2 : "") + (topN > 0 ? " top" + topN : "") + (others ? " others" : "") +
         (sort == 1 ? " groupdesc" : sort == 2 ? " valdesc" : "");

      return new Scenario(name, datedTypes(), data, second ? 3 : 2, false, l -> {
         TableCellBinding g = dateGroup(level, 1);

         if(topN > 0) {
            g.setTopN(topN(topN, others));
         }

         if(sortMode == 1) {
            g.getOrderInfo(true).setOrder(XConstants.SORT_DESC);
         }
         else if(sortMode == 2) {
            g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC);
            g.getOrderInfo(true).setSortByCol(0);
         }

         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", fm1));

         if(second) {
            l.setCellBinding(1, 2, summary("Total", f2));
         }
      });
   }

   private static final int[] FUZZ_PERCENT_CODES = { 1, 2, 4, 8, 16, 32 };

   private static Scenario randomPercentScenario(long seed) {
      Random r = new Random(seed);
      boolean nested = r.nextBoolean();
      int rows = 8 + r.nextInt(25);
      String[] regions = { "East", "West", "North" };
      String[] cats = { "x", "y", "z" };
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };

      for(int i = 1; i <= rows; i++) {
         String region = i <= 3 ? regions[i - 1] : regions[r.nextInt(regions.length)];
         String cat = i <= 3 ? cats[i - 1] : cats[r.nextInt(cats.length)];
         Integer qty = r.nextInt(10) == 0 ? null : 1 + r.nextInt(100);
         Double total = r.nextInt(10) == 0 ? null : 1 + (double) r.nextInt(1000);
         data[i] = new Object[] { region, cat, qty, total };
      }

      int code = FUZZ_PERCENT_CODES[r.nextInt(FUZZ_PERCENT_CODES.length)];
      int code2 = FUZZ_PERCENT_CODES[r.nextInt(FUZZ_PERCENT_CODES.length)];
      String name = "percent seed " + seed + (nested ? " nested" : " flat") + " rows " + rows +
         " Sum<" + code + ">" + (nested ? " Sum<" + code2 + ">" : "");

      return new Scenario(name, nestedTypes(), data, nested ? 4 : 3, false, l -> {
         l.setCellBinding(1, 0, group("Region"));

         if(nested) {
            TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
            cat.setCellName("g2");
            cat.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, cat);
            TableCellBinding in = summary("Total", "Sum<" + code + ">");
            in.setRowGroup("g2");
            l.setCellBinding(1, 2, in);
            l.setCellBinding(1, 3, summary("Total", "Sum<" + code2 + ">"));
         }
         else {
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            l.setCellBinding(1, 2, summary("Total", "Sum<" + code + ">"));
         }
      });
   }

   private static Scenario randomHorizontalScenario(long seed) {
      Random r = new Random(seed);
      int rows = 6 + r.nextInt(25);
      String[] regions = { "East", "West", "North" };
      String[] cats = { "x", "y", "z" };
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };

      for(int i = 1; i <= rows; i++) {
         String region = i <= 3 ? regions[i - 1] : regions[r.nextInt(regions.length)];
         String cat = i <= 3 ? cats[i - 1] : cats[r.nextInt(cats.length)];
         Integer qty = r.nextInt(10) == 0 ? null : r.nextInt(1_000_000);
         Double total = r.nextInt(10) == 0 ? null : Math.round(r.nextDouble() * 100000) / 100.0;
         data[i] = new Object[] { region, cat, qty, total };
      }

      boolean percent = r.nextInt(3) == 0;
      String formula = percent ? "Sum<" + FUZZ_PERCENT_CODES[r.nextInt(FUZZ_PERCENT_CODES.length)] + ">" :
         FUZZ_FORMULAS[r.nextInt(FUZZ_FORMULAS.length)];

      final String fm = formula;
      String measure = r.nextBoolean() ? "Qty" : "Total";
      int topN = r.nextInt(4) == 0 ? 1 + r.nextInt(2) : 0;
      String name = "horizontal seed " + seed + " rows " + rows + " " + fm + "(" + measure + ")" +
         (topN > 0 ? " rows top" + topN : "");

      return new Scenario(name, nestedTypes(), data, 4, false, l -> {
         TableCellBinding g = group("Region");

         if(topN > 0) {
            g.setTopN(topN(topN, false));
         }

         l.setCellBinding(1, 0, g);
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding cell = summary(measure, fm);
         cell.setRowGroup(GROUP_CELL);
         cell.setColGroup("g2");
         l.setCellBinding(1, 1, cell);
      });
   }

   /**
    * The quick path and the script path give the same cells for FUZZ_DIM_SEEDS random layouts.
    * The quick path must run in at least minCompared of them, or nothing was compared (measured:
    * date and horizontal layouts nearly always, percent summaries in half of them).
    */
   private void assertFuzzAgrees(LongFunction<Scenario> scenarios, double minCompared) {
      List<String> problems = new ArrayList<>();
      int compared = 0;

      for(long seed = 1; seed <= FUZZ_DIM_SEEDS; seed++) {
         String p = fuzzCompare(scenarios.apply(seed));

         if(p == null) {
            compared++;
         }
         else if(!p.equals("SKIP")) {
            problems.add(p);
         }
      }

      assertEquals(List.of(), problems);
      assertTrue(compared >= minCompared * FUZZ_DIM_SEEDS,
                 "the quick path ran in " + compared + " of " + FUZZ_DIM_SEEDS + " layouts");
   }

   @Test
   void randomDateGroupsGiveTheSameCellsOnBothPaths() {
      assertFuzzAgrees(CalcTableVSAQueryPathAgreementTest::randomDateScenario, 0.9);
   }

   @Test
   void randomPercentSummariesGiveTheSameCellsOnBothPaths() {
      assertFuzzAgrees(CalcTableVSAQueryPathAgreementTest::randomPercentScenario, 0.4);
   }

   @Test
   void randomHorizontalGroupsGiveTheSameCellsOnBothPaths() {
      assertFuzzAgrees(CalcTableVSAQueryPathAgreementTest::randomHorizontalScenario, 0.9);
   }

   /**
    * Bug #82226: Count and Distinct Count of a row/column pair without data are blank on both
    * paths, like every other formula. The script path showed 0, so one formula cell added to the
    * table changed the numbers. Rows East, North, West; columns x, y, z: East has no z, North has
    * only z.
    */
   @ParameterizedTest
   @ValueSource(strings = { "Count", "DistinctCount" })
   void countOfAnEmptyRowColumnPairIsTheSameOnBothPaths(String formula) throws Exception {
      Scenario sc = new Scenario("empty pair " + formula, nestedTypes(), percentNested(), 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding cell = summary("Total", formula);
         cell.setRowGroup(GROUP_CELL);
         cell.setColGroup("g2");
         l.setCellBinding(1, 1, cell);
      });
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(List.of(), diff(quick, script, 4, true));

      for(int[] cell : new int[][] { { 1, 3 }, { 2, 1 }, { 2, 2 } }) {
         assertNull(script.get(cell[0]).get(cell[1]), "script path: " + script);
      }
   }

   /** Group values with special characters, in every layout (the manual order but for ';'). */
   @Test
   void specialDataValuesGiveTheRightRowsInEveryLayout() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String kind : new String[] { "plain", "topn2", "topn2others", "sortval" }) {
         mismatches.addAll(sweepAll(kind, Arrays.asList(SWEEP_TEXTS), false));
      }

      mismatches.addAll(sweepAll("manual", sweepNames(), false));
      assertEquals(List.of(), mismatches);
   }

   /** The column names that work, per layout; the ones that fail are the disabled tests below. */
   @Test
   void specialColumnNamesWorkInEveryLayoutWhereTheyDo() throws Exception {
      List<String> mismatches = new ArrayList<>();
      // the plain group is covered by aColumnNameWithSpecialCharactersWorksOnBothPaths
      mismatches.addAll(sweepAll("manual", sweepNames(), true));
      mismatches.addAll(sweepAll("named", sweepNames("Say \"hi\""), true));
      mismatches.addAll(sweepAll("topn2", sweepNames("O'Brien", "a,b", "(x"), true));
      mismatches.addAll(sweepAll("topn2others",
                                 sweepNames("O'Brien", "a,b", "(x", "Say \"hi\""), true));
      mismatches.addAll(sweepAll("sortval", sweepNames("O'Brien", "a,b", "(x"), true));
      assertEquals(List.of(), mismatches);
   }

   @Test
   void topNWithOthersOnAColumnNameWithADoubleQuote() throws Exception {
      assertEquals(List.of(), sweepAll("topn2others", List.of("Say \"hi\""), true));
   }

   @Test
   void manualOrderValueWithASemicolon() throws Exception {
      assertEquals(List.of(), sweepAll("manual", List.of("a;b"), false));
   }

   // Bug #81699: a named group on a column name with a double quote. Fixed on the 13.8 line; on
   // main it works since the escapes of #82472 and #82483.
   @Test
   void namedGroupOnAColumnNameWithADoubleQuote() throws Exception {
      assertEquals(List.of(), sweepAll("named", List.of("Say \"hi\""), true));
   }

   // ---- Bug #82916: the group column name was also written, unescaped, into the rowValue[..]
   // read of the group spec (named group, date group with an interval > 1) or of the condition
   // (Top N with Others, the grand total under a Top N) of the data['..'] key, where
   // NamedCellRange cut the key at a '?' or ';' (group spec) or an '@' (condition): no data.

   private static final List<String> BUG_82916_NAMES =
      List.of("?", "a?b", "?x", "a;b", "a@b", "a@b?c;d");

   // Bug #82916
   @Test
   void namedGroupOnAColumnNameWithAQuestionMarkSemicolonOrAt() throws Exception {
      assertEquals(List.of(), sweepAll("named", BUG_82916_NAMES, true));
   }

   // Bug #82916
   @Test
   void topNWithOthersOnAColumnNameWithAQuestionMarkSemicolonOrAt() throws Exception {
      assertEquals(List.of(), sweepAll("topn2others", BUG_82916_NAMES, true));
   }

   // Bug #82916: the other layouts did not write the name twice; they must keep working.
   @Test
   void otherLayoutsOnAColumnNameWithAQuestionMarkSemicolonOrAt() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String kind : new String[] { "plain", "topn2", "sortval", "manual" }) {
         mismatches.addAll(sweepAll(kind, BUG_82916_NAMES, true));
      }

      assertEquals(List.of(), mismatches);
   }

   // Bug #82916: the grand total under a Top N group reads its rows with inGroups(..), whose
   // rowValue[..] read is in the condition of the key.
   @Test
   void topNGrandTotalOnAColumnNameWithAQuestionMarkSemicolonOrAt() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String name : BUG_82916_NAMES) {
         String group = "g " + name;
         String value = "v " + name;
         Object[][] data = {
            { group, value },
            { "East", 10.0 }, { "West", 20.0 }, { "East", 30.0 }, { "North", 5.0 },
            { "West", 15.0 } };
         Scenario sc = new Scenario("top 2 grand total " + name,
                                    new String[] { XSchema.STRING, XSchema.DOUBLE }, data, 3,
                                    false, l -> {
            TableCellBinding g = group(group);
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary(value, "Sum"));
            TableCellBinding all = summary(value, "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         });

         for(boolean script : new boolean[] { false, true }) {
            List<List<Object>> rows = run(sc, script);
            List<String> totals = new ArrayList<>();

            for(List<Object> r : rows.subList(1, rows.size())) {
               totals.add(String.valueOf(r.get(2)));
            }

            if(!totals.equals(List.of("75.0", "75.0"))) {
               mismatches.add(name + " " + (script ? "script" : "crosstab") + ": " + totals);
            }
         }
      }

      assertEquals(List.of(), mismatches);
   }

   // Bug #82916: a date group with an interval > 1 reads its bucket with toList(rowValue[..]) in
   // the group spec of the key.
   @Test
   void dateIntervalGroupOnAColumnNameWithAQuestionMarkSemicolonOrAt() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String name : BUG_82916_NAMES) {
         String date = "d " + name;
         String value = "t " + name;
         Object[][] data = intervalData();
         data[0] = new Object[] { date, value };
         Scenario sc = new Scenario("year every 2 " + name, datedTypes(), data, 2, false, l -> {
            TableCellBinding g = group(date);
            g.getOrderInfo(true).setInterval(2, XConstants.YEAR_DATE_GROUP);
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary(value, "Sum"));
         }).fallsBack();

         try {
            Map<String, Double> g = groups(run(sc, false));

            if(!Map.of("2018-1", 1.0, "2020-1", 14.0, "2022-1", 48.0).equals(g)) {
               mismatches.add(name + ": " + g);
            }
         }
         catch(Throwable e) {
            mismatches.add(name + ": exception " + causes(e));
         }
      }

      assertEquals(List.of(), mismatches);
   }

   // ---- named groups. A named group is never run as a temp crosstab, so both runs use the
   // script path; the expected cells are computed by hand.

   private static final int GROUP_OTHERS = OrderInfo.GROUP_OTHERS;
   private static final int LEAVE_OTHERS = OrderInfo.LEAVE_OTHERS;

   /** East 60, West 45, North 1, South 2 (Total); Cat and Qty vary. */
   private static Object[][] namedData() {
      return nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                    nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                    nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                    nrow("North", "z", 7, 1.0), nrow("South", "x", 8, 2.0));
   }

   /** Group cell on Region: Coast = East, and Inland = West + North when two is set. */
   private static TableCellBinding namedRegion(int others, boolean two, int order) {
      return namedGroup("Region", others, order, "Coast", List.of("East"),
                        two ? Map.of("Inland", List.of("West", "North")) : Map.of());
   }

   private static TableCellBinding namedGroup(String column, int others, int order, String name,
                                              List<String> members, Map<String, List<String>> more)
   {
      TableCellBinding g = group(column);
      OrderInfo o = new OrderInfo();
      SNamedGroupInfo ng = new SimpleNamedGroupInfo();
      ng.setGroupValue(name, new ArrayList<>(members));
      more.forEach((k, v) -> ng.setGroupValue(k, new ArrayList<>(v)));
      o.setNamedGroupInfo(ng);
      o.setOthers(others);
      o.setOrder(order);
      g.setOrderInfo(o);
      return g;
   }

   private static List<Object> row(Object... cells) {
      return Arrays.asList(cells);
   }

   private void assertBothPaths(Scenario sc, List<List<Object>> expected) throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         assertEquals(expected, run(sc, script),
                      script ? "script path" : "crosstab path (falls back)");
      }
   }

   @Test
   void namedGroupSumsTheMembersAndMergesTheRestIntoOthers() throws Exception {
      for(boolean last : new boolean[] { true, false }) {
         for(int order : new int[] { 1, 2, 0 }) {
            Scenario sc = new Scenario("named group", nestedTypes(), namedData(), 2, false, l -> {
               l.setCellBinding(1, 0, namedRegion(GROUP_OTHERS, true, order));
               l.setCellBinding(1, 1, summary("Total", "Sum"));
            }).setup((vs, calc) -> ((CalcTableVSAssemblyInfo) calc.getInfo()).setSortOthersLast(last));
            List<List<Object>> expected = new ArrayList<>();
            expected.add(row(null, null));

            if(order == 2) {
               expected.add(row("Inland", 46.0));
               expected.add(row("Coast", 60.0));
            }
            else {
               expected.add(row("Coast", 60.0));
               expected.add(row("Inland", 46.0));
            }

            // Others is sorted with the groups only when "sort Others last" is off and the
            // order is descending
            expected.add(!last && order == 2 ? 1 : expected.size(), row("Others", 2.0));
            assertBothPaths(sc, expected);
         }
      }
   }

   @Test
   void namedGroupWithLeaveOthersKeepsTheOtherValuesAsTheirOwnGroups() throws Exception {
      for(int order : new int[] { 1, 2, 0 }) {
         Scenario sc = new Scenario("leave others", nestedTypes(), namedData(), 2, false, l -> {
            l.setCellBinding(1, 0, namedRegion(LEAVE_OTHERS, false, order));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         });
         List<List<Object>> expected = switch(order) {
            case 1 -> List.of(row(null, null), row("Coast", 60.0), row("North", 1.0),
                              row("South", 2.0), row("West", 45.0));
            case 2 -> List.of(row(null, null), row("West", 45.0), row("South", 2.0),
                              row("North", 1.0), row("Coast", 60.0));
            default -> List.of(row(null, null), row("Coast", 60.0), row("West", 45.0),
                               row("North", 1.0), row("South", 2.0));
         };
         assertBothPaths(sc, expected);
      }
   }

   @Test
   void namedGroupAsTheOuterAndAsTheInnerGroupOfANestedLayout() throws Exception {
      Scenario outer = new Scenario("named outer", nestedTypes(), namedData(), 4, false, l -> {
         l.setCellBinding(1, 0, namedRegion(GROUP_OTHERS, false, 1));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, cat);
         TableCellBinding in = summary("Total", "Sum");
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", "Sum"));
      });
      assertBothPaths(outer, List.of(row(null, null, null, null),
                                     row("Coast", "x", 40.0, 60.0), row("Coast", "y", 20.0, 60.0),
                                     row("Others", "x", 7.0, 48.0), row("Others", "y", 25.0, 48.0),
                                     row("Others", "z", 16.0, 48.0)));

      Scenario inner = new Scenario("named inner", nestedTypes(), namedData(), 4, false, l -> {
         l.setCellBinding(1, 0, group("Cat"));
         TableCellBinding reg = namedRegion(GROUP_OTHERS, false, 1);
         reg.setCellName("g2");
         reg.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, reg);
         TableCellBinding in = summary("Total", "Sum");
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", "Sum"));
      });
      assertBothPaths(inner, List.of(row(null, null, null, null),
                                     row("x", "Coast", 40.0, 47.0), row("x", "Others", 7.0, 47.0),
                                     row("y", "Coast", 20.0, 45.0), row("y", "Others", 25.0, 45.0),
                                     row("z", "Others", 16.0, 16.0)));
   }

   @Test
   void namedGroupWithMedianDistinctCountAndTheGrandTotal() throws Exception {
      Scenario sc = new Scenario("named group functions", nestedTypes(), namedData(), 4, false, l -> {
         l.setCellBinding(1, 0, namedRegion(GROUP_OTHERS, false, 1));
         l.setCellBinding(1, 1, summary("Total", "Median"));
         l.setCellBinding(1, 2, summary("Cat", "DistinctCount"));
         TableCellBinding all = summary("Total", "Sum");
         all.setRowGroup(null);
         l.setCellBinding(1, 3, all);
      });
      // Coast: 10, 20, 30 and the Cats x, y; Others: 1, 2, 5, 15, 25 and the Cats x, y, z
      assertBothPaths(sc, List.of(row(null, null, null, null), row("Coast", 20.0, 2.0, 108.0),
                                  row("Others", 5.0, 3.0, 108.0)));
   }

   @Test
   void namedGroupWithTopNKeepsTheBestGroupAndSumsTheRestIntoOthers() throws Exception {
      Scenario without = new Scenario("named top 1", nestedTypes(), namedData(), 2, false, l -> {
         TableCellBinding g = namedRegion(GROUP_OTHERS, true, 1);
         g.setTopN(topN(1, false));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      assertBothPaths(without, List.of(row(null, null), row("Coast", 60.0)));

      Scenario with = new Scenario("named top 1 others", nestedTypes(), namedData(), 2, false, l -> {
         TableCellBinding g = namedRegion(GROUP_OTHERS, true, 1);
         g.setTopN(topN(1, true));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(with, script);
         assertEquals(3, rows.size());
         assertEquals(row("Coast", 60.0), rows.get(1));
         // Inland 46 + the rest 2; the label has a trailing space on this path (see the Top N tests)
         assertEquals(48.0, rows.get(2).get(1));
         assertTrue(String.valueOf(rows.get(2).get(0)).startsWith("Others"),
                    String.valueOf(rows.get(2)));
      }
   }

   @Test
   void namedGroupWithHorizontalExpansion() throws Exception {
      Scenario sc = new Scenario("named horizontal", nestedTypes(), namedData(), 3, false, l -> {
         TableCellBinding g = namedRegion(GROUP_OTHERS, false, 1);
         g.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, g);
         l.setCellBinding(1, 1, summaryOfColumns("Total", "Sum"));
      });
      assertBothPaths(sc, List.of(row(null, "Coast", "Others"), row(null, 60.0, 48.0)));
   }

   /** The texts that work today, as the group name and as a member value. */
   @ParameterizedTest
   @ValueSource(strings = { "plain", "a,b", "x]y", "[x", "100%" })
   void namedGroupNameAndMemberWithSpecialCharactersThatWork(String sp) throws Exception {
      assertEquals(List.of(), specialCharacterMismatches(sp, true, true));
   }

   @Test
   void namedGroupMemberWithAnApostropheWorks() throws Exception {
      assertEquals(List.of(), specialCharacterMismatches("O'Brien", true, false));
   }

   @Test
   void namedGroupNameAndMemberWithQuoteBackslashOrColon() throws Exception {
      List<String> mismatches = new ArrayList<>();

      for(String sp : new String[] { "Say \"hi\"", "back\\slash", "a:b", "a;b" }) {
         mismatches.addAll(specialCharacterMismatches(sp, true, true));
      }

      mismatches.addAll(specialCharacterMismatches("O'Brien", false, true));
      assertEquals(List.of(), mismatches);
   }

   /**
    * Data (sp, 10), (sp, 20), (West, 5), (North, 1). A: group G = {sp}, expected G 30, Others 6.
    * B: group sp = {West}, expected sp 5, Others 31. The returned list names the failing cells.
    */
   private List<String> specialCharacterMismatches(String sp, boolean asMember, boolean asName)
      throws Exception
   {
      Object[][] data = nested(nrow(sp, "x", 1, 10.0), nrow(sp, "y", 2, 20.0),
                               nrow("West", "x", 3, 5.0), nrow("North", "x", 4, 1.0));
      List<String> mismatches = new ArrayList<>();

      for(int variant = 0; variant < 2; variant++) {
         if(variant == 0 ? !asMember : !asName) {
            continue;
         }

         boolean member = variant == 0;
         Scenario sc = new Scenario("special", nestedTypes(), data, 2, false, l -> {
            l.setCellBinding(1, 0, member ?
               namedGroup("Region", GROUP_OTHERS, 1, "G", List.of(sp), Map.of()) :
               namedGroup("Region", GROUP_OTHERS, 1, sp, List.of("West"), Map.of()));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         });
         Map<String, Double> actual = new TreeMap<>();

         List<List<Object>> rows = run(sc, true);

         for(List<Object> r : rows.subList(1, rows.size())) {
            actual.put(String.valueOf(r.get(0)), (Double) r.get(1));
         }

         Map<String, Double> expected = new TreeMap<>(member ?
            Map.of("G", 30.0, "Others", 6.0) : Map.of(sp, 5.0, "Others", 31.0));

         if(!expected.equals(actual)) {
            mismatches.add((member ? "member " : "name ") + sp + ": expected " + expected +
                           " got " + actual);
         }
      }

      return mismatches;
   }

   @Test
   void namedGroupCalledOthersStaysApartFromTheAutomaticOthersRow() throws Exception {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("West", "x", 2, 5.0),
                               nrow(null, "x", 3, 7.0), nrow("North", "x", 4, 1.0));
      Scenario sc = new Scenario("named Others", nestedTypes(), data, 2, false, l -> {
         l.setCellBinding(1, 0,
            namedGroup("Region", GROUP_OTHERS, 1, "Others", List.of("East"), Map.of()));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      List<Double> sums = new ArrayList<>();
      List<List<Object>> rows = run(sc, true);

      for(List<Object> r : rows.subList(1, rows.size())) {
         sums.add((Double) r.get(1));
      }

      Collections.sort(sums);
      assertEquals(List.of(10.0, 13.0), sums);
   }

   // ---- the order of the rows of the data. The rows of the groups are mixed or sorted by the group;
   // the cells must be the same, and the time of the script path must not depend on the order
   // (Bug #82482: the selector visits every row between the first and the last row of a group).

   /**
    * Region, Cat, Qty, Total. The same rows in both orders: Region of row i is i % groups, the rows
    * of a group are spread over the table (mixed) or stably sorted by Region (sorted).
    */
   private static Object[][] groupedRows(int rows, int groups, boolean sorted) {
      List<Object[]> list = new ArrayList<>();

      for(int i = 0; i < rows; i++) {
         list.add(new Object[] { String.format("g%05d", i % groups), "c" + (i % 7), i,
                                 (double) (i % 97) });
      }

      if(sorted) {
         list.sort(Comparator.comparing(r -> (String) r[0]));
      }

      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };

      for(int i = 0; i < rows; i++) {
         data[i + 1] = list.get(i);
      }

      return data;
   }

   /** Group Region, nested group Cat, the Sum of the inner and of the outer group. */
   private static Scenario nestedSumScenario(String name, Object[][] data) {
      return new Scenario(name, nestedTypes(), data, 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, cat);
         TableCellBinding in = summary("Total", "Sum");
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", "Sum"));
      });
   }

   @Test
   void theCellsDoNotDependOnTheOrderOfTheRows() throws Exception {
      Scenario mixed = nestedSumScenario("mixed rows", groupedRows(3000, 300, false));
      Scenario sorted = nestedSumScenario("sorted rows", groupedRows(3000, 300, true));

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> a = run(mixed, script);
         List<List<Object>> b = run(sorted, script);
         assertEquals(300 * 7 + 1, a.size(), (script ? "script" : "crosstab") + " path");
         assertEquals(List.of(), diff(a, b, 4, false), (script ? "script" : "crosstab") + " path");
      }
   }

   @Test
   void theTimeOfTheScriptPathDoesNotDependOnTheOrderOfTheRows() throws Exception {
      Scenario mixed = nestedSumScenario("mixed rows", groupedRows(100000, 4000, false));
      Scenario sorted = nestedSumScenario("sorted rows", groupedRows(100000, 4000, true));
      run(sorted, true);   // warm up

      long t0 = System.nanoTime();
      run(sorted, true);
      long sortedMs = (System.nanoTime() - t0) / 1_000_000;
      t0 = System.nanoTime();
      run(mixed, true);
      long mixedMs = (System.nanoTime() - t0) / 1_000_000;

      assertTrue(mixedMs < 5 * sortedMs + 500,
                 "script path: mixed rows " + mixedMs + " ms, sorted rows " + sortedMs + " ms");
   }

   /**
    * Bug #82408: the denominator of a percentage of the grand total covers the same shown groups
    * as the numerator, so the percentage of the grand total on the grand total cell stays 100%.
    */
   @Test
   void percentOfGrandTotalOnTheGrandTotalCellStaysAHundredPercentWithATopN() throws Exception {
      for(String formula : new String[] { "Sum<2>", "Sum<16>", "Sum<32>" }) {
         Scenario sc = new Scenario("percent " + formula, sales(
            row("A", 1, 100.0), row("B", 1, 90.0), row("C", 1, 80.0), row("D", 1, 70.0),
            row("E", 1, 60.0), row("A", 1, 1.0)), 3, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", formula);
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         });
         List<List<Object>> script = run(sc, true);
         assertEquals(1.0, ((Number) script.get(1).get(2)).doubleValue(), 1e-9,
                      formula + ": " + script);
      }
   }

   // ---- Bug #82482: the script path read the rows of a group by walking the interval between
   // its first and its last row, which is the whole table when the rows of the groups are
   // interleaved. The same rows in another order must give the same cells.

   /**
    * Region group, a nested Cat group, the Sum of Total per (Region, Cat) and per Region. The
    * rows are the same for any order; the totals are whole numbers so a sum does not depend
    * on the order of the additions.
    */
   private static Scenario interleaveScenario(String name, int rows, int groups, boolean mixed) {
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };

      for(int i = 0; i < rows; i++) {
         int g = mixed ? i % groups : (int) ((long) i * groups / rows);
         data[i + 1] = nrow("R" + g, "C" + (i % 7), 1, (double) (i % 13));
      }

      return new Scenario(name, nestedTypes(), data, 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summary("Total", "Sum");
         s.setRowGroup("g2");
         l.setCellBinding(1, 2, s);
         l.setCellBinding(1, 3, summary("Total", "Sum"));
      });
   }

   @Test
   void interleavedGroupRowsGiveTheSameCellsAsSortedGroupRows() throws Exception {
      // the rows differ between the orders (the totals are assigned by index), so each order
      // is checked against the sums of its own rows
      for(boolean mixed : new boolean[] { false, true }) {
         Scenario sc = interleaveScenario(mixed ? "mixed" : "sorted", 700, 20, mixed);
         assertGroupSums(sc, run(sc, true));
         tearDown();
      }
   }

   // ---- Bug #82489: a manual order value that contains a semicolon was split in two when the
   // manual values option was read, so it matched no group and the group was sorted last.

   /** The values of a manual order that were never a problem and the one that was: a ';'. */
   private static String[] manualOrderValues() {
      return new String[] { "a;b", ";", "a;", ";b", "a;;b", "a,b", "a:b", "a'b", "a\"b", "a\\b",
                            "a(b", "a)b", "a[b", "a]b", "a=b", "a|b", "a%b", "plain" };
   }

   /**
    * A group with a manual order North, value, West: every value keeps its place on both paths,
    * and its own sum (North 5, value 40, West 35).
    */
   @Test
   void manualOrderValueWithSpecialCharactersKeepsItsPlaceOnBothPaths() throws Exception {
      List<String> wrong = new ArrayList<>();

      for(String value : manualOrderValues()) {
         Scenario sc = new Scenario("manual order " + value,
                                    sales(row("North", 1, 5.0), row(value, 2, 40.0),
                                          row("West", 3, 35.0)),
                                    2, false, l -> {
            TableCellBinding g = group("Region");
            OrderInfo order = g.getOrderInfo(true);
            order.setOrder(XConstants.SORT_SPECIFIC);
            order.setManualOrder(new ArrayList<>(List.of("North", value, "West")));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         });

         for(boolean script : new boolean[] { false, true }) {
            Map<String, Double> groups = groups(run(sc, script));
            List<Object> shown = new ArrayList<>(groups.entrySet());

            if(!List.of("North", value, "West").equals(new ArrayList<>(groups.keySet())) ||
               !List.of(5.0, 40.0, 35.0).equals(new ArrayList<>(groups.values())))
            {
               wrong.add("value=" + value + " script=" + script + " got " + shown);
            }

            tearDown();
         }
      }

      assertTrue(wrong.isEmpty(), "wrong order or sums:\n" + String.join("\n", wrong));
   }

   private static void assertGroupSums(Scenario sc, List<List<Object>> result) {
      Map<String, Double> byRegion = new TreeMap<>();
      Set<String> pairs = new TreeSet<>();

      for(int i = 1; i < sc.data.length; i++) {
         byRegion.merge((String) sc.data[i][0], (Double) sc.data[i][3], Double::sum);
         pairs.add(sc.data[i][0] + "|" + sc.data[i][1]);
      }

      assertEquals(pairs.size() + 1, result.size(), sc.name + ": a row per (Region, Cat)");

      Set<String> seen = new TreeSet<>();
      String region = null;
      double inner = 0;

      for(int i = 1; i < result.size(); i++) {
         List<Object> r = result.get(i);

         if(r.get(0) != null && !"".equals(r.get(0))) {
            region = (String) r.get(0);
         }

         assertNotNull(region, sc.name + ": row " + i);
         seen.add(region);
         assertEquals(byRegion.get(region), ((Number) r.get(3)).doubleValue(), 0.0,
                      sc.name + ": outer sum of " + region + " in row " + i);
         inner += ((Number) r.get(2)).doubleValue();
      }

      assertEquals(byRegion.keySet(), seen, sc.name);
      assertEquals(byRegion.values().stream().mapToDouble(Double::doubleValue).sum(), inner, 0.0,
                   sc.name + ": the inner sums add up to the table total");
   }

   /**
    * Timing probe for Bug #82482, not a test: 100,000 rows in 4,000 interleaved groups used to
    * take about 16 times as long as the same rows sorted. Run it by hand.
    */
   @Disabled("timing probe, run by hand")
   @Test
   void interleavedGroupRowsAreNotMuchSlowerThanSortedGroupRows() throws Exception {
      long[] ms = new long[2];

      for(int i = 0; i < 2; i++) {
         boolean mixed = i == 0;
         long t0 = System.nanoTime();
         run(interleaveScenario(mixed ? "mixed" : "sorted", 100_000, 4_000, mixed), true);
         ms[i] = (System.nanoTime() - t0) / 1_000_000;
         tearDown();
      }

      System.out.println("mixed " + ms[0] + " ms, sorted " + ms[1] + " ms");
      assertTrue(ms[0] < ms[1] * 3 + 500, "mixed " + ms[0] + " ms vs sorted " + ms[1] + " ms");
   }

   /**
    * A column name with a double quote, grouped with Top 2 and Others: each row is the sum of its
    * own group on both paths (East 40, West 35, Others 5), not the total of the table.
    */
   @Test
   void topNWithOthersOnAColumnNameWithADoubleQuoteSumsEachGroup() throws Exception {
      String g = "g Say \"hi\"";
      String v = "v Say \"hi\"";
      Object[][] data = {
         { g, v }, { "East", 10.0 }, { "West", 20.0 }, { "East", 30.0 }, { "North", 5.0 },
         { "West", 15.0 }
      };
      Scenario sc = new Scenario("double quote name, top 2 with Others",
                                 new String[] { XSchema.STRING, XSchema.DOUBLE }, data, 2, false,
                                 l -> {
         TableCellBinding grp = group(g);
         grp.setTopN(topN(2, true));
         l.setCellBinding(1, 0, grp);
         l.setCellBinding(1, 1, summary(v, "Sum"));
      });

      for(boolean script : new boolean[] { false, true }) {
         // the script path labels the rest "Others " with a trailing space, on purpose
         Map<String, Double> groups = new LinkedHashMap<>();
         groups(run(sc, script)).forEach((k, d) -> groups.put(k.trim(), d));
         assertEquals(Map.of("East", 40.0, "West", 35.0, "Others", 5.0), groups,
                      "script=" + script);
      }
   }

   // ---- date interval > 1: always the script path, so no second path to compare with.
   // The expected buckets are hand computed from CalcDateTime.date: a year goes to
   // floor(year / n) * n, a month to floor(month / n) * n inside its year (the same rule as
   // SortOrder, the grouping of tables and worksheets).

   private static Object[][] intervalData() {
      return dated(drow("2019-06-01", 1.0), drow("2020-03-01", 2.0), drow("2021-01-15", 4.0),
                   drow("2021-12-31", 8.0), drow("2022-01-01", 16.0), drow("2023-05-05", 32.0));
   }

   private static Scenario intervalScenario(String name, Object[][] data, int level, int interval,
                                            TopNInfo topn)
   {
      return new Scenario(name, datedTypes(), data, 2, false, l -> {
         TableCellBinding g = dateGroup(level, interval);

         if(topn != null) {
            g.setTopN(topn);
         }

         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      }).fallsBack();
   }

   private static String monthKey(Object o) {
      Calendar c = Calendar.getInstance();
      c.setTime((java.util.Date) o);
      return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1);
   }

   /** The data rows (the header row skipped) as group label -> sum, in the order shown. */
   private static Map<String, Double> groups(List<List<Object>> rows) {
      Map<String, Double> map = new LinkedHashMap<>();

      for(int i = 1; i < rows.size(); i++) {
         Object key = rows.get(i).get(0);
         map.put(key instanceof java.util.Date ? monthKey(key) : String.valueOf(key),
                 ((Number) rows.get(i).get(1)).doubleValue());
      }

      return map;
   }

   @Test
   void yearIntervalTwoGroupsByMultiplesOfTwoAndKeepsTheTotal() throws Exception {
      Map<String, Double> g = groups(run(
         intervalScenario("year every 2", intervalData(), XConstants.YEAR_DATE_GROUP, 2, null),
         false));

      // 2019 -> 2018; 2020 and 2021 -> 2020; 2022 and 2023 -> 2022
      assertEquals(Map.of("2018-1", 1.0, "2020-1", 14.0, "2022-1", 48.0), g);
      assertEquals(63.0, g.values().stream().mapToDouble(Double::doubleValue).sum(), "total");
   }

   @Test
   void yearIntervalThreeUsesMultiplesOfThree() throws Exception {
      Map<String, Double> g = groups(run(
         intervalScenario("year every 3", intervalData(), XConstants.YEAR_DATE_GROUP, 3, null),
         false));

      // floor(2019 / 3) * 3 = 2019; 2020 and 2021 -> 2019; floor(2022 / 3) * 3 = 2022
      assertEquals(Map.of("2019-1", 1.0 + 2.0 + 4.0 + 8.0, "2022-1", 16.0 + 32.0), g);
   }

   @Test
   void monthIntervalFiveRestartsEveryYear() throws Exception {
      Object[][] data = dated(drow("2021-01-15", 1.0), drow("2021-02-20", 2.0),
                              drow("2021-06-10", 4.0), drow("2021-12-31", 8.0),
                              drow("2022-01-01", 16.0));
      Map<String, Double> g = groups(run(
         intervalScenario("month every 5", data, XConstants.MONTH_DATE_GROUP, 5, null), false));

      // Jan, Feb -> January; June -> June; December -> November (floor(11 / 5) * 5 = 10)
      assertEquals(Map.of("2021-1", 3.0, "2021-6", 4.0, "2021-11", 8.0, "2022-1", 16.0), g);
   }

   @Test
   void yearIntervalWithTopNKeepsTheTwoLargestBuckets() throws Exception {
      // Bug #38292: the Top N did not work with a date period of 2
      Map<String, Double> g = groups(run(
         intervalScenario("year every 2, top 2", intervalData(), XConstants.YEAR_DATE_GROUP, 2,
                          topN(2, false)), false));

      assertEquals(Map.of("2020-1", 14.0, "2022-1", 48.0), g);
   }

   @Test
   void yearIntervalWithTopNAndOthersGroupsTheRest() throws Exception {
      Map<String, Double> g = groups(run(
         intervalScenario("year every 2, top 2 with Others", intervalData(),
                          XConstants.YEAR_DATE_GROUP, 2, topN(2, true)), false));

      assertEquals(63.0, g.values().stream().mapToDouble(Double::doubleValue).sum(),
                   "the buckets and Others still add up to the total: " + g);
      assertEquals(3, g.size(), "two buckets and Others: " + g);
      assertEquals(1.0, g.get("Others "), "the smallest bucket is the Others row");
   }

   // ---- week level with an interval: the bucket label is the start of a week group, so every
   // date of the bucket must lie in [label, label + interval weeks). This holds for any
   // week.start, so it does not depend on the setting. Each date has its own power of two as
   // the total, so the sum of a bucket tells which dates it holds.

   @Test
   void weekIntervalTwoPutsEveryDateInsideItsBucketWindow() throws Exception {
      String[] days = { "2021-01-01", "2021-01-03", "2021-01-10", "2021-01-17", "2021-01-24",
                        "2021-12-26", "2021-12-28", "2021-12-31", "2022-01-02", "2022-01-09" };
      Object[][] rows = new Object[days.length][];

      for(int i = 0; i < days.length; i++) {
         rows[i] = drow(days[i], (double) (1L << i));
      }

      List<List<Object>> result = run(
         intervalScenario("week every 2", dated(rows), XConstants.WEEK_DATE_GROUP, 2, null),
         false);
      long seen = 0;
      long window = 14L * 24 * 60 * 60 * 1000;

      for(int r = 1; r < result.size(); r++) {
         long label = ((java.util.Date) result.get(r).get(0)).getTime();
         long sum = ((Number) result.get(r).get(1)).longValue();

         for(int i = 0; i < days.length; i++) {
            if((sum & (1L << i)) != 0) {
               long d = Date.valueOf(days[i]).getTime();
               assertTrue(label <= d && d < label + window,
                          days[i] + " is in the bucket labeled " + new java.util.Date(label) +
                          ", which covers only two weeks from there: " + result);
            }
         }

         assertEquals(0L, seen & sum, "a date is in two buckets: " + result);
         seen |= sum;
      }

      assertEquals((1L << days.length) - 1, seen, "every date is in a bucket: " + result);
   }

   // ---- merged cells and page breaks of the expanded table (RuntimeCalcTableLens.postProcess).
   // Rows 1 to 6 are East/x, East/y, North/z, West/x, West/y, West/z; row 0 is the header.

   private static Scenario mergeScenario(String name, Consumer<TableCellBinding> outer) {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 1, 20.0),
                               nrow("North", "z", 1, 1.0), nrow("West", "x", 1, 5.0),
                               nrow("West", "y", 1, 6.0), nrow("West", "z", 1, 7.0));
      return new Scenario(name, nestedTypes(), data, 3, false, l -> {
         TableCellBinding g = group("Region");
         outer.accept(g);
         l.setCellBinding(1, 0, g);
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summary("Total", "Sum");
         s.setRowGroup("g2");
         l.setCellBinding(1, 2, s);
      });
   }

   /** The span of a cell as "widthxheight"; a cell without a span is 1x1. */
   private static String span(TableLens lens, int r, int c) {
      java.awt.Dimension d = lens.getSpan(r, c);
      return d == null ? "1x1" : d.width + "x" + d.height;
   }

   private static boolean breaksAfter(TableLens lens, int r) {
      return (lens.getRowBorder(r, 0) & TableLens.BREAK_BORDER) != 0;
   }

   @Test
   void mergedGroupCellSpansTheRowsOfEachGroupOnBothPaths() throws Exception {
      Scenario sc = mergeScenario("merge within the group", g -> {
         g.setMergeCells(true);
         g.setMergeRowGroup(GROUP_CELL);
      });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         String path = script ? "script path" : "quick path";

         assertEquals(7, lens.getRowCount(), path);
         assertEquals("East", lens.getObject(1, 0), path);
         assertEquals("1x2", span(lens, 1, 0), path + ", East has two inner rows");
         assertEquals("1x1", span(lens, 3, 0), path + ", North has one inner row");
         assertEquals("1x3", span(lens, 4, 0), path + ", West has three inner rows");
      }
   }

   @Test
   void groupCellWithoutMergeHasNoSpanOnBothPaths() throws Exception {
      Scenario sc = mergeScenario("no merge", g -> { });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);

         for(int r = 1; r <= 6; r++) {
            assertEquals("1x1", span(lens, r, 0),
                         (script ? "script path" : "quick path") + ", row " + r);
         }
      }
   }

   @Test
   void mergeWithoutAMergeGroupSpansTheWholeExpansion() throws Exception {
      // a merge group of null merges the entire expanded range into one cell, labeled with
      // the first value (documented behavior of the merge group option)
      Scenario sc = mergeScenario("merge the whole range", g -> {
         g.setMergeCells(true);
         g.setMergeRowGroup(null);
      });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         assertEquals("1x6", span(lens, 1, 0), script ? "script path" : "quick path");
         assertEquals("East", lens.getObject(1, 0));
      }
   }

   @Test
   void pageAfterBreaksAfterTheLastRowOfEachGroupButNotAfterTheTable() throws Exception {
      Scenario sc = mergeScenario("page after", g -> g.setPageAfter(true));

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         String path = script ? "script path" : "quick path";

         assertFalse(breaksAfter(lens, 1), path + ", East/x is followed by East/y");
         assertTrue(breaksAfter(lens, 2), path + ", the last East row");
         assertTrue(breaksAfter(lens, 3), path + ", the only North row");
         assertFalse(breaksAfter(lens, 4), path + ", West/x is followed by West/y");
         assertFalse(breaksAfter(lens, 5), path + ", West/y is followed by West/z");
         assertFalse(breaksAfter(lens, 6), path + ", the last row of the table");
      }
   }

   // ---- the same for columns (the column code of postProcess is a copy of the row code).
   // Runtime columns 1 to 6 are East/x, East/y, North/z, West/x, West/y, West/z; the outer
   // group is in header row 0, the inner group in header row 1 and the sums in row 2.

   private static Scenario horizontalMergeScenario(String name,
                                                   Consumer<TableCellBinding> outer)
   {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 1, 20.0),
                               nrow("North", "z", 1, 1.0), nrow("West", "x", 1, 5.0),
                               nrow("West", "y", 1, 6.0), nrow("West", "z", 1, 7.0));
      return new Scenario(name, nestedTypes(), data, 7, false, l -> {
         l.insertRow(0); // two header rows: the outer group above the inner one
         TableCellBinding g = group("Region");
         g.setExpansion(TableCellBinding.EXPAND_H);
         outer.accept(g);
         l.setCellBinding(0, 1, g);
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setExpansion(TableCellBinding.EXPAND_H);
         inner.setColGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summaryOfColumns("Total", "Sum");
         s.setColGroup("g2");
         l.setCellBinding(2, 1, s);
      });
   }

   private static void assertHorizontalLayout(TableLens lens, String path) {
      String[] outer = { "East", "East", "North", "West", "West", "West" };
      String[] inner = { "x", "y", "z", "x", "y", "z" };
      double[] sums = { 10, 20, 1, 5, 6, 7 };

      for(int i = 0; i < 6; i++) {
         // a merged cell shows its value in the first column only, so the outer row is not read
         assertEquals(inner[i], lens.getObject(1, i + 1), path + ", inner group, column " + (i + 1));
         assertEquals(sums[i], ((Number) lens.getObject(2, i + 1)).doubleValue(),
                      path + ", sum, column " + (i + 1));
      }

      assertEquals(outer[0], lens.getObject(0, 1), path + ", first outer cell");
   }

   @Test
   void mergedColumnGroupCellSpansTheColumnsOfEachGroupOnBothPaths() throws Exception {
      Scenario sc = horizontalMergeScenario("merge columns within the group", g -> {
         g.setMergeCells(true);
         g.setMergeColGroup(GROUP_CELL);
      });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         String path = script ? "script path" : "quick path";

         assertHorizontalLayout(lens, path);
         assertEquals("2x1", span(lens, 0, 1), path + ", East has two inner columns");
         assertEquals("1x1", span(lens, 0, 3), path + ", North has one inner column");
         assertEquals("3x1", span(lens, 0, 4), path + ", West has three inner columns");
      }
   }

   @Test
   void columnGroupCellWithoutMergeHasNoSpanOnBothPaths() throws Exception {
      Scenario sc = horizontalMergeScenario("no merge of columns", g -> { });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         String path = script ? "script path" : "quick path";

         assertHorizontalLayout(lens, path);

         for(int c = 1; c <= 6; c++) {
            assertEquals("1x1", span(lens, 0, c), path + ", column " + c);
         }
      }
   }

   @Test
   void columnMergeWithoutAMergeGroupSpansTheWholeExpansion() throws Exception {
      Scenario sc = horizontalMergeScenario("merge all columns", g -> {
         g.setMergeCells(true);
         g.setMergeColGroup(null);
      });

      for(boolean script : new boolean[] { false, true }) {
         TableLens lens = openLens(sc, script);
         String path = script ? "script path" : "quick path";

         assertHorizontalLayout(lens, path);
         assertEquals("6x1", span(lens, 0, 1), path);
      }
   }

   // ---- the named cells a formula, a highlight or a hyperlink can refer to
   // (RuntimeCalcTableLens.getKeyValuePairs and getFieldRowCol). The layout is the nested one
   // of the merge tests with the cells named g1 (Region), g2 (Cat) and s (the sum); rows 1 to
   // 6 are East/x 10, East/y 20, North/z 1, West/x 5, West/y 6, West/z 7.

   private static Scenario namedCellsScenario() {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 1, 20.0),
                               nrow("North", "z", 1, 1.0), nrow("West", "x", 1, 5.0),
                               nrow("West", "y", 1, 6.0), nrow("West", "z", 1, 7.0));
      return new Scenario("named cells", nestedTypes(), data, 3, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summary("Total", "Sum");
         s.setRowGroup("g2");
         s.setCellName("s");
         l.setCellBinding(1, 2, s);
      });
   }

   private RuntimeCalcTableLens openRuntimeLens(boolean script) throws Exception {
      TableLens lens = openLens(namedCellsScenario(), script);
      RuntimeCalcTableLens calc = (RuntimeCalcTableLens)
         inetsoft.report.internal.Util.getNestedTable(lens, RuntimeCalcTableLens.class);
      assertNotNull(calc, "the table is a RuntimeCalcTableLens");
      return calc;
   }

   @Test
   void keyValuePairsOfTheSummaryCellHoldItsGroupsAndItsOwnValue() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "quick path";
         Map<?, ?> kv = openRuntimeLens(script).getKeyValuePairs(2, 2, null);

         assertEquals("East", kv.get("g1"), path + ", group value of the outer group");
         assertEquals("y", kv.get("g2"), path + ", group value of the inner group");
         assertEquals(20.0, ((Number) kv.get("s")).doubleValue(), path + ", its own value");
      }
   }

   @Test
   void keyValuePairsOfAGroupCellFindTheNamedCellOfTheSameGroupsNotTheFirstOne() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "quick path";
         // West/y: the sum of this row is 6, the first sum of the table is 10
         Map<?, ?> kv = openRuntimeLens(script).getKeyValuePairs(5, 1, null);

         assertEquals("West", kv.get("g1"), path);
         assertEquals("y", kv.get("g2"), path);
         assertEquals(6.0, ((Number) kv.get("s")).doubleValue(), path + ", the sum of West/y");
         assertEquals(6.0, ((Number) kv.get(StyleConstants.COLUMN)).doubleValue(),
                      path + ", the column value follows the found cell");
      }
   }

   @Test
   void keyValuePairsOnlyAddNamedCellsOfTheGivenNamesButAlwaysTheGroups() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "quick path";
         RuntimeCalcTableLens calc = openRuntimeLens(script);

         Map<?, ?> none = calc.getKeyValuePairs(5, 1, Set.of());
         assertEquals(Set.of("g1", "g2"), none.keySet(), path + ", empty set: groups only");

         Map<?, ?> some = calc.getKeyValuePairs(5, 1, Set.of("s"));
         assertEquals(6.0, ((Number) some.get("s")).doubleValue(), path);
         assertTrue(some.containsKey("g1") && some.containsKey("g2"), path);
      }
   }

   @Test
   void keyValuePairsOfTheSameCellAreCachedAndOfAnotherCellAreNot() throws Exception {
      RuntimeCalcTableLens calc = openRuntimeLens(false);

      Map<?, ?> first = calc.getKeyValuePairs(5, 1, null);
      Object cached = keyValueCache(calc);
      // every call returns a copy of its own (Bug #82417), so the hit is checked by its content
      // and by the cache entry: a miss always stores a new one, a hit keeps it (63654)
      assertEquals(first, calc.getKeyValuePairs(5, 1, null), "the same cell");
      assertSame(cached, keyValueCache(calc), "the same cell is not computed again");
      assertEquals("x", calc.getKeyValuePairs(4, 1, null).get("g2"), "another cell");
      assertNotSame(cached, keyValueCache(calc), "another cell is computed");
      assertEquals("y", calc.getKeyValuePairs(5, 1, null).get("g2"), "back to the first cell");
   }

   /** The one-entry cache of {@link RuntimeCalcTableLens#getKeyValuePairs}, it has no accessor. */
   private static Object keyValueCache(RuntimeCalcTableLens calc) throws Exception {
      java.lang.reflect.Field field = RuntimeCalcTableLens.class.getDeclaredField("kvCache");
      field.setAccessible(true);
      Object cached = field.get(calc);
      assertNotNull(cached, "the cache entry of the last call");
      return cached;
   }

   /**
    * Two threads read the key-value pairs of one cell and two read another: every thread must see
    * the groups of its own cell (Bug #82417: the one-entry cache kept its key and its map in two
    * fields, so a thread could pair the key of one cell with the map of another).
    */
   @Test
   void keyValuePairsOfTwoCellsReadFromSeveralThreadsKeepTheirOwnGroups() throws Exception {
      RuntimeCalcTableLens calc = openRuntimeLens(false);
      String[] expected = { "x", "y", "x", "y" };
      int[] rows = { 4, 5, 4, 5 };
      AtomicReference<String> wrong =
         new AtomicReference<>();
      CyclicBarrier start = new CyclicBarrier(4);
      Thread[] threads = new Thread[4];

      for(int t = 0; t < threads.length; t++) {
         int id = t;
         threads[t] = new Thread(() -> {
            try {
               start.await();

               for(int i = 0; i < 200000 && wrong.get() == null; i++) {
                  Object g2 = calc.getKeyValuePairs(rows[id], 1, null).get("g2");

                  if(!expected[id].equals(g2)) {
                     wrong.compareAndSet(null, "thread " + id + " row " + rows[id] +
                                         " expected " + expected[id] + " got " + g2 +
                                         " at round " + i);
                  }
               }
            }
            catch(Throwable e) {
               wrong.compareAndSet(null, "thread " + id + " failed: " + e);
            }
         });
         threads[t].start();
      }

      for(Thread thread : threads) {
         thread.join();
      }

      assertNull(wrong.get(), "the key-value pairs of a cell came back with the groups of another");
   }

   // ---- the actions of one scheduled task run at the same time in one JVM, each in a sandbox of
   // its own, and share every static of the product (Bug #82549, #82417 were found that way). The
   // worker threads run all the scenarios in another order each; every table must be the same as
   // when it is run by one thread alone.

   /** The cells of the scenario's table, or the cause chain of the exception it throws. */
   private Object cellsOrError(Scenario sc, boolean script) {
      try {
         return run(sc, script);
      }
      catch(Throwable e) {
         return "ERROR: " + causes(e);
      }
   }

   /** The first difference between two results of {@link #cellsOrError}, null when they agree. */
   @SuppressWarnings("unchecked")
   private static String firstDifference(Object expected, Object actual) {
      if(expected instanceof String || actual instanceof String) {
         return Objects.equals(expected, actual) ? null : "expected " + expected + ", got " + actual;
      }

      List<List<Object>> e = (List<List<Object>>) expected;
      List<List<Object>> a = (List<List<Object>>) actual;

      if(e.size() != a.size()) {
         return "row count " + e.size() + ", got " + a.size();
      }

      for(int r = 0; r < e.size(); r++) {
         for(int c = 0; c < e.get(r).size(); c++) {
            if(!same(e.get(r).get(c), a.get(r).get(c))) {
               return "[" + r + "," + c + "] expected " + show(e.get(r).get(c)) + ", got " +
                  show(a.get(r).get(c));
            }
         }
      }

      return null;
   }

   @Test
   void severalThreadsRunningTheScenariosGiveTheSameTablesAsOneThread() throws Exception {
      final int threads = 8;
      final int rounds = 2;
      List<Scenario> all = scenarios().collect(Collectors.toList());
      Map<String, Object> expected = new LinkedHashMap<>();
      int unstable = 0;

      // the reference: one thread, twice; a table that is not the same twice cannot be compared
      for(Scenario sc : all) {
         for(boolean script : new boolean[] { false, true }) {
            Object first = cellsOrError(sc, script);
            Object second = cellsOrError(sc, script);

            if(firstDifference(first, second) == null) {
               expected.put(sc.name + (script ? " | script" : " | quick"), first);
            }
            else {
               unstable++;
            }
         }
      }

      assertEquals(0, unstable, "tables that differ between two runs of one thread");
      assertTrue(expected.size() > 100, "scenarios compared: " + expected.size());

      Queue<String> problems = new ConcurrentLinkedQueue<>();
      CyclicBarrier start = new CyclicBarrier(threads);
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      List<Future<?>> done = new ArrayList<>();

      for(int t = 0; t < threads; t++) {
         int id = t;
         done.add(pool.submit(() -> {
            CalcTableVSAQueryPathAgreementTest worker = new CalcTableVSAQueryPathAgreementTest();
            List<Scenario> mine = new ArrayList<>(all);
            Collections.shuffle(mine, new Random(id));

            try {
               start.await();

               for(int round = 0; round < rounds; round++) {
                  for(Scenario sc : mine) {
                     for(boolean script : new boolean[] { false, true }) {
                        String key = sc.name + (script ? " | script" : " | quick");
                        String diff = firstDifference(expected.get(key),
                                                      worker.cellsOrError(sc, script));

                        if(diff != null) {
                           problems.add("thread " + id + " round " + round + ", " + key +
                                        ": " + diff);
                        }
                     }
                  }
               }
            }
            catch(Throwable e) {
               problems.add("thread " + id + " failed: " + e);
            }
            finally {
               worker.tearDown();
            }
         }));
      }

      for(Future<?> f : done) {
         f.get(10, TimeUnit.MINUTES);
      }

      pool.shutdownNow();
      assertTrue(problems.isEmpty(), problems.size() + " tables differ from the single-thread " +
                 "result, the first ones:\n" +
                 String.join("\n", new ArrayList<>(problems).subList(0, Math.min(10, problems.size()))));
   }

   /**
    * Bug #82479 keeps the percent of an empty row/column pair blank. With "fill blank with zero" on
    * the pair is 0 on both paths, as a plain Sum of it is.
    */
   @ParameterizedTest(name = "Sum<{0}>")
   @ValueSource(ints = { 4, 8, 16, 32 })
   void percentOfAnEmptyIntersectionIsZeroOnBothPathsWithFillBlankWithZero(int code)
      throws Exception
   {
      Scenario sc = new Scenario("fill blank percent " + code, nestedTypes(), percentNested(), 4,
                                 true, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding cell = summary("Total", "Sum<" + code + ">");
         cell.setRowGroup(GROUP_CELL);
         cell.setColGroup("g2");
         l.setCellBinding(1, 1, cell);
      });
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(List.of(), diff(quick, script, sc.cols, false), "quick path against script path");

      // rows East, North, West, columns x, y, z: East/z, North/x and North/y have no data
      for(List<List<Object>> rows : List.of(quick, script)) {
         assertTrue(same(0.0, rows.get(1).get(3)), "East/z: " + rows);
         assertTrue(same(0.0, rows.get(2).get(1)), "North/x: " + rows);
         assertTrue(same(0.0, rows.get(2).get(2)), "North/y: " + rows);
      }
   }

   // ---- the type of the group column. The values of the groups are computed by hand from the data
   // (not taken from the other path, so a table that is wrong on both paths shows). Aggregates:
   // Sum, Count, Average and Max. Layouts: a plain group, Top 2, Top 2 with Others, sort by value,
   // sort by the group value descending.

   /** The group values of the matrix: name, schema type, the value of the group number i. */
   static Stream<Arguments> groupTypes() {
      return Stream.of(
         Arguments.of("string", XSchema.STRING, (IntFunction<Object>) i -> "Group" + i),
         Arguments.of("integer", XSchema.INTEGER, (IntFunction<Object>) i -> 10 + i),
         Arguments.of("integer near the limit", XSchema.INTEGER,
                      (IntFunction<Object>) i -> Integer.MAX_VALUE - i),
         Arguments.of("short", XSchema.SHORT, (IntFunction<Object>) i -> (short) (10 + i)),
         Arguments.of("byte", XSchema.BYTE, (IntFunction<Object>) i -> (byte) (10 + i)),
         Arguments.of("long", XSchema.LONG, (IntFunction<Object>) i -> 10L + i),
         Arguments.of("float", XSchema.FLOAT, (IntFunction<Object>) i -> 1.5f + i),
         Arguments.of("double", XSchema.DOUBLE, (IntFunction<Object>) i -> 1.5 + i),
         Arguments.of("decimal", XSchema.DECIMAL,
                      (IntFunction<Object>) i -> new BigDecimal("1.25").add(
                         BigDecimal.valueOf(i))),
         Arguments.of("boolean", XSchema.BOOLEAN, (IntFunction<Object>) i -> i % 2 == 0),
         Arguments.of("date", XSchema.DATE,
                      (IntFunction<Object>) i -> Date.valueOf(
                         LocalDate.of(2025, 1 + i, 10))),
         Arguments.of("timestamp", XSchema.TIME_INSTANT,
                      (IntFunction<Object>) i -> Timestamp.valueOf("2025-01-10 08:0" + i + ":00")),
         Arguments.of("time", XSchema.TIME,
                      (IntFunction<Object>) i -> Time.valueOf("0" + (1 + i) + ":30:00")));
   }

   private static final String[] MATRIX_FORMULAS = { "Sum", "Count", "Average", "Max" };

   /**
    * Six groups with 2, 6, 4, 1, 3 and 5 rows; the rows of group i are base_i, base_i + 1, ... so
    * that the Sum, the Count, the Average and the Max of the six groups are all different (no tie
    * for the Top N). A group of null with two rows of 7 comes last.
    */
   private static final int[] GROUP_ROWS = { 2, 6, 4, 1, 3, 5 };
   private static final double[] GROUP_BASE = { 50, 10, 70, 30, 90, 20 };

   private static Object[][] typedData(IntFunction<Object> value) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "g", "v" });

      for(int i = 0; i < GROUP_ROWS.length; i++) {
         for(int j = 0; j < GROUP_ROWS[i]; j++) {
            rows.add(new Object[] { value.apply(i), GROUP_BASE[i] + j });
         }
      }

      rows.add(new Object[] { null, 7.0 });
      rows.add(new Object[] { null, 7.0 });
      return rows.toArray(new Object[0][]);
   }

   /** The same key for the same group on both paths (the null group is "" on the quick path). */
   private static String groupKey(Object o) {
      if(o == null || "".equals(o)) {
         return "null";
      }

      if(o instanceof java.util.Date) {
         return "t" + ((java.util.Date) o).getTime();
      }

      if(o instanceof Number) {
         return new BigDecimal(o.toString()).stripTrailingZeros().toPlainString();
      }

      return String.valueOf(o).trim();
   }

   /** The number of a cell; NaN for an empty cell, which then shows as a wrong value. */
   private static double numberOf(Object cell) {
      return cell instanceof Number ? ((Number) cell).doubleValue() : Double.NaN;
   }

   private static double aggregateOf(String formula, List<Double> values) {
      switch(formula) {
      case "Sum": return values.stream().mapToDouble(Double::doubleValue).sum();
      case "Count": return values.size();
      case "Average": return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
      case "Max": return values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
      default: throw new IllegalArgumentException(formula);
      }
   }

   private static Scenario typedScenario(String name, String type, IntFunction<Object> value,
                                         String formula, String layout)
   {
      return new Scenario("types " + name + " " + formula + " " + layout,
                          new String[] { type, XSchema.DOUBLE }, typedData(value), 2, false, l -> {
         TableCellBinding g = group("g");

         switch(layout) {
         case "top2": g.setTopN(topN(2, false)); break;
         case "top2others": g.setTopN(topN(2, true)); break;
         case "valdesc": g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC); break;
         case "groupdesc": g.getOrderInfo(true).setOrder(XConstants.SORT_DESC); break;
         default: break;
         }

         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("v", formula));
      });
   }

   /** The problems of a table against the values computed from the data, empty when it is right. */
   private static List<String> typedProblems(List<List<Object>> table, IntFunction<Object> value,
                                             String formula, String layout)
   {
      Object[][] data = typedData(value);
      Map<String, List<Double>> byGroup = new LinkedHashMap<>();

      for(int i = 1; i < data.length; i++) {
         byGroup.computeIfAbsent(groupKey(data[i][0]), k -> new ArrayList<>()).add((Double) data[i][1]);
      }

      Map<String, Double> expected = new LinkedHashMap<>();
      byGroup.forEach((k, v) -> expected.put(k, aggregateOf(formula, v)));
      List<String> problems = new ArrayList<>();
      List<List<Object>> rows = table.subList(1, table.size());
      List<String> best = new ArrayList<>(expected.keySet());
      best.sort((a, b) -> Double.compare(expected.get(b), expected.get(a)));

      if(layout.equals("top2") || layout.equals("top2others")) {
         boolean others = layout.equals("top2others");

         if(rows.size() != (others ? 3 : 2)) {
            problems.add("row count " + rows.size() + ": " + rows);
            return problems;
         }

         for(int i = 0; i < 2; i++) {
            String key = groupKey(rows.get(i).get(0));
            double cell = numberOf(rows.get(i).get(1));

            if(!best.subList(0, 2).contains(key) || !same(expected.get(key), cell)) {
               problems.add("row " + i + " " + key + "=" + cell + ", expected a top 2 group (" +
                            best.subList(0, 2) + ") with its own value: " + rows);
            }
         }

         if(others) {
            // the rows of every other group, the null group included
            List<Double> rest = new ArrayList<>();
            byGroup.forEach((k, v) -> {
               if(!best.subList(0, 2).contains(k)) {
                  rest.addAll(v);
               }
            });
            double want = aggregateOf(formula, rest);

            if(!same(want, rows.get(2).get(1))) {
               problems.add("Others " + rows.get(2).get(1) + ", expected " + want);
            }
         }

         return problems;
      }

      if(rows.size() != expected.size()) {
         problems.add("row count " + rows.size() + ", expected " + expected.size() + ": " + rows);
         return problems;
      }

      double last = Double.MAX_VALUE;

      for(List<Object> row : rows) {
         String key = groupKey(row.get(0));
         double cell = numberOf(row.get(1));

         if(!expected.containsKey(key) || !same(expected.get(key), cell)) {
            problems.add(key + "=" + cell + ", expected " + expected.get(key) + ": " + rows);
            break;
         }

         if(layout.equals("valdesc") && cell > last) {
            problems.add("not sorted by value: " + rows);
            break;
         }

         last = cell;
      }

      return problems;
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("groupTypes")
   void everyTypeOfTheGroupColumnGivesTheValuesOfItsGroupsOnBothPaths(String name, String type,
                                                                     IntFunction<Object> value)
      throws Exception
   {
      assertTypedGroupValues(name, type, value);
   }

   @Test
   void aLongGroupColumnAboveTheIntRangeGivesTheValuesOfItsGroupsOnBothPaths() throws Exception {
      assertTypedGroupValues("long above the int range", XSchema.LONG, i -> 5_000_000_000L + i);
   }

   @Test
   void aDoubleGroupColumnAboveTheIntRangeGivesTheValuesOfItsGroupsOnBothPaths() throws Exception {
      assertTypedGroupValues("double above the int range", XSchema.DOUBLE,
                             i -> 198_606_050_000.0 + i * 6);
   }

   @Test
   void aDecimalGroupColumnAboveTheIntRangeGivesTheValuesOfItsGroupsOnBothPaths() throws Exception {
      assertTypedGroupValues("decimal above the int range", XSchema.DECIMAL,
                             i -> new BigDecimal("5000000000").add(
                                BigDecimal.valueOf(i)));
   }

   @Test
   void aCharacterGroupColumnGivesTheValuesOfItsGroupsOnBothPaths() throws Exception {
      assertTypedGroupValues("character", XSchema.CHARACTER, i -> (char) ('a' + i));
   }

   /**
    * Bug #82972: the group key of a fractional number kept only a few decimals (1.231 and 1.234
    * both keyed "1.23"), so each group of a shared key showed the last value (quick path) or the
    * sum (script path) of all of them. Double, float and decimal group columns on both paths.
    */
   @ParameterizedTest(name = "{0}")
   @MethodSource("closeFractionalGroups")
   void fractionalGroupsThatAgreeInTheFirstDecimalsGiveTheValuesOfTheirGroupsOnBothPaths(
      String name, String type, IntFunction<Object> value) throws Exception
   {
      assertTypedGroupValues(name, type, value);
   }

   static Stream<Arguments> closeFractionalGroups() {
      return Stream.of(
         Arguments.of("double 1.231 to 1.236", XSchema.DOUBLE,
                      (IntFunction<Object>) i -> 1.231 + i / 1000.0),
         Arguments.of("float 1.231 to 1.236", XSchema.FLOAT,
                      (IntFunction<Object>) i -> 1.231f + i / 1000f),
         Arguments.of("decimal 1.231 to 1.236", XSchema.DECIMAL,
                      (IntFunction<Object>) i -> new BigDecimal("1.231").add(BigDecimal.valueOf(i, 3))),
         Arguments.of("double of the report", XSchema.DOUBLE,
                      (IntFunction<Object>) i -> BUG_82972_REGIONS[i]));
   }

   /** Bug #82972: the reporter's regions; three and two of them agree to the 10th decimal. */
   private static final double[] BUG_82972_REGIONS = {
      -143294.14980999986, -143075.8567777793, -143075.85677777417, -143075.8567777645,
      -38957.283282176555, -38957.28328217655 };
   private static final double[] BUG_82972_TOTALS = { 1, 10, 20, 30, 4, 5 };

   @Test
   void theRegionsOfTheReportGiveTheirOwnSumsInRowsAndColumnsOnBothPaths() throws Exception {
      Object[][] data = new Object[7][];
      data[0] = new Object[] { "Region", "Total" };

      for(int i = 0; i < 6; i++) {
         // reversed, so that the rows are not already in the order of the groups
         data[6 - i] = new Object[] { BUG_82972_REGIONS[i], BUG_82972_TOTALS[i] };
      }

      String[] types = { XSchema.DOUBLE, XSchema.DOUBLE };
      List<List<Object>> expected = new ArrayList<>();
      expected.add(row(null, null));

      for(int i = 0; i < 6; i++) {
         expected.add(row(BUG_82972_REGIONS[i], BUG_82972_TOTALS[i]));
      }

      assertBothPaths(new Scenario("bug 82972 rows", types, data, 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      }), expected);

      Scenario columns = new Scenario("bug 82972 columns", types, data, 7, false, l -> {
         TableCellBinding g = group("Region");
         g.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, g);
         l.setCellBinding(1, 1, summaryOfColumns("Total", "Sum"));
      });

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> table = run(columns, script);
         List<Object> sums = new ArrayList<>();

         for(int i = 0; i < 6; i++) {
            assertEquals(BUG_82972_REGIONS[i], table.get(0).get(i + 1), "region, column " + (i + 1));
            sums.add(((Number) table.get(1).get(i + 1)).doubleValue());
         }

         assertEquals(Arrays.stream(BUG_82972_TOTALS).boxed().toList(), sums,
                      script ? "script path" : "quick path");
      }
   }

   /**
    * Bug #82781: on the script path the Others cell of a Top N with Others compares each row's
    * Long group value with the top values in inArray. A Long that a double cannot hold failed the
    * conversion (the row stayed in Others), and a Long a double can hold matched a different top
    * value by its double. Every layout, including top2others, must give the values of its groups.
    */
   @ParameterizedTest(name = "{0}")
   @MethodSource("longGroupsBeyondDoublePrecision")
   void aLongGroupColumnBeyondDoublePrecisionGivesTheValuesOfItsGroupsOnBothPaths(
      String name, IntFunction<Object> value) throws Exception
   {
      assertTypedGroupValues(name, XSchema.LONG, value);
   }

   static Stream<Arguments> longGroupsBeyondDoublePrecision() {
      return Stream.of(
         Arguments.of("long from 2^53", (IntFunction<Object>) i -> 9_007_199_254_740_992L + i),
         Arguments.of("long near the maximum", (IntFunction<Object>) i -> Long.MAX_VALUE - 8 + i),
         Arguments.of("long near the minimum", (IntFunction<Object>) i -> Long.MIN_VALUE + i));
   }

   // ---- group values that are distinct but almost equal (Bug #82972 was found this way: values
   // that differ after the 12th digit). Each group must keep its own rows on both paths.

   @Test
   void almostEqualNumericGroupValuesKeepTheirOwnRows() throws Exception {
      // double: relative difference about 3.5e-14; float: one ulp; decimal: the 15th digit
      assertTypedGroupValues("near-equal double", XSchema.DOUBLE,
                             i -> -143075.8567777793 + i * 5e-9);
      assertTypedGroupValues("near-equal float", XSchema.FLOAT, i -> {
         float f = 1.5f;

         for(int k = 0; k < i; k++) {
            f = Math.nextUp(f);
         }

         return f;
      });
      assertTypedGroupValues("near-equal decimal", XSchema.DECIMAL,
                             i -> new BigDecimal("1.25").add(new BigDecimal("0.000000000000001")
                                                                .multiply(BigDecimal.valueOf(i))));
   }

   /**
    * Bug #82972, script path: the cached lookup converted a group value to the class of its column
    * before keying it, and the conversion can lose digits. A decimal column has the class String,
    * whose text cuts a fraction at a run of six 0s or 9s; a double column narrows a BigDecimal (a
    * JDBC DECIMAL key) above 2^53, a float column narrows a Double, an integer column wraps a
    * Long. Distinct groups then shared one key and every one showed the sum of all of them.
    */
   @ParameterizedTest(name = "{0}")
   @MethodSource("lossyGroupKeyConversions")
   void groupValuesALossyConversionWouldMergeKeepTheirOwnRows(
      String name, String type, IntFunction<Object> value) throws Exception
   {
      assertTypedGroupValues(name, type, value, "plain", "valdesc");
   }

   static Stream<Arguments> lossyGroupKeyConversions() {
      return Stream.of(
         Arguments.of("decimal 12.5 + i*1e-8", XSchema.DECIMAL, (IntFunction<Object>) i ->
            new BigDecimal("12.5").add(new BigDecimal("0.00000001").multiply(BigDecimal.valueOf(i)))),
         Arguments.of("decimal with 999999", XSchema.DECIMAL, (IntFunction<Object>) i ->
            new BigDecimal("1.39999991").add(new BigDecimal("0.00000001").multiply(BigDecimal.valueOf(i)))),
         Arguments.of("double column, BigDecimal above 2^53", XSchema.DOUBLE, (IntFunction<Object>) i ->
            new BigDecimal(9_007_199_254_740_993L + 2L * i)),
         Arguments.of("float column, Double values", XSchema.FLOAT, (IntFunction<Object>) i ->
            -143075.8567777793 + i * 5e-9),
         Arguments.of("integer column, Long beyond int", XSchema.INTEGER, (IntFunction<Object>) i ->
            1L + i * (1L << 32)),
         Arguments.of("string column, Double values", XSchema.STRING, (IntFunction<Object>) i ->
            1.25 + i * 1e-15));
   }

   /**
    * Bug #82972, review: a literal lookup holds the text of the group value. In a double column
    * of BigDecimal ids above 2^53 (a JDBC DECIMAL key), each row keeps its exact number, so the
    * text must key by its own digits too, not by the double it rounds to.
    */
   @Test
   void aLiteralLookupOfAWholeNumberAboveTwoToThe53FindsItsGroup() throws Exception {
      Object[][] data = {
         { "g", "v" },
         { new BigDecimal("9007199254740993"), 1.0 },
         // 995 and 997 are the same double
         { new BigDecimal("9007199254740995"), 2.0 },
         { new BigDecimal("9007199254740997"), 4.0 },
         { new BigDecimal("1734567890123456789"), 8.0 },
         { new BigDecimal("1.25"), 16.0 } };
      String[] ids = { "9007199254740993", "9007199254740995", "9007199254740997",
                       "1734567890123456789", "1.25" };
      Scenario sc = new Scenario("literal lookup above 2^53",
                                 new String[] { XSchema.DOUBLE, XSchema.DOUBLE }, data, ids.length,
                                 false, l -> {
         for(int i = 0; i < ids.length; i++) {
            l.setCellBinding(1, i, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                        "sum(data['v@g:" + ids[i] + "'])"));
         }
      });

      for(boolean script : new boolean[] { false, true }) {
         List<Object> sums = new ArrayList<>();

         for(Object cell : run(sc, script).get(1)) {
            sums.add(numberOf(cell));
         }

         assertEquals(List.of(1.0, 2.0, 4.0, 8.0, 16.0), sums, script ? "script path" : "quick path");
      }
   }

   @Test
   void timestampGroupValuesOneMillisecondApartKeepTheirOwnRows() throws Exception {
      assertTypedGroupValues("timestamps 1 ms apart", XSchema.TIME_INSTANT,
                             i -> new Timestamp(Timestamp.valueOf("2025-01-10 08:00:00").getTime()
                                                + i));
   }

   // ---- string group values that look alike (the family of Bug #82972, for strings): trailing and
   // leading blanks, accents (composed and decomposed), blank only, digits as text, a long
   // value, an emoji. Each value is its own group with a sum that tells the groups apart (powers
   // of two), on both paths; the key is the exact string (no trim, unlike groupKey).

   private static final String[] LOOK_ALIKE = {
      "a", "a ", " a", "\u00e1", "a\u0301", " ", "10", "9", "x".repeat(300),
      "\uD83D\uDE00", "a\t", "a\u00a0" };

   private Map<String, Double> sumsByExactValue(boolean script, List<String> problems)
      throws Exception
   {
      Object[][] data = new Object[LOOK_ALIKE.length + 1][];
      data[0] = header();

      for(int i = 0; i < LOOK_ALIKE.length; i++) {
         data[i + 1] = row(LOOK_ALIKE[i], 1, (double) (1L << i));
      }

      Scenario sc = new Scenario("look-alike strings", data, 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      List<List<Object>> rows = run(sc, script);
      Map<String, Double> sums = new LinkedHashMap<>();

      for(int r = 1; r < rows.size(); r++) {
         String key = String.valueOf(rows.get(r).get(0));
         Object v = rows.get(r).get(1);

         if(sums.put(key, v instanceof Number ? ((Number) v).doubleValue() : Double.NaN) != null) {
            problems.add((script ? "script" : "quick") + ": the group [" + key + "] is listed twice");
         }
      }

      return sums;
   }

   @Test
   void lookAlikeStringGroupValuesKeepTheirOwnSumsOnBothPaths() throws Exception {
      List<String> problems = new ArrayList<>();

      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script" : "quick";
         Map<String, Double> sums = sumsByExactValue(script, problems);

         for(int i = 0; i < LOOK_ALIKE.length; i++) {
            Double sum = sums.get(LOOK_ALIKE[i]);

            if(sum == null || sum != (double) (1L << i)) {
               problems.add(path + ": value #" + i + " is " + sum + ", expected " + (1L << i));
            }
         }

         if(sums.size() != LOOK_ALIKE.length) {
            problems.add(path + ": " + sums.size() + " groups, expected " + LOOK_ALIKE.length);
         }
      }

      assertEquals(List.of(), problems);
   }

   /**
    * Bug #83010 (Dev feedback needed): "a" and "A" are one group on the quick path (the setting
    * string.compare.casesensitive is false by default, the crosstab follows it) and two groups on
    * the script path. Pinned as the current behavior; this fails when the two paths agree, then
    * remove it.
    */
   @Test
   void caseVariantsAreOneGroupOnTheQuickPathAndTwoOnTheScriptPathUntilDecided() throws Exception {
      Scenario sc = new Scenario("case variants", sales(row("a", 1, 1.0), row("A", 1, 2.0),
                                                        row("b", 1, 4.0)), 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      assertEquals(List.of(3.0, 4.0), sortedSums(run(sc, false)), "quick path");
      assertEquals(List.of(1.0, 2.0, 4.0), sortedSums(run(sc, true)), "script path");
   }

   // ---- Bug #83528: string groups that differ only by a leading or trailing blank are listed in
   // the same order on both paths (the crosstab compares strings as they are, the group cells the
   // script path generates used to trim them and kept the data order for the ties).

   /** Region/Total = abc 1, "abc " 2, " abc" 4, abd 8. */
   private static Object[][] paddedSales() {
      return sales(row("abc", 1, 1.0), row("abc ", 1, 2.0), row(" abc", 1, 4.0),
                   row("abd", 1, 8.0));
   }

   private static Scenario paddedScenario(String name, Object[][] data) {
      return new Scenario(name, data, 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
   }

   private static List<Object> labelsOf(List<List<Object>> rows) {
      return rows.stream().skip(1).map(r -> r.get(0)).collect(Collectors.toList());
   }

   @Test
   void blankPaddedStringGroupsHaveTheSameOrderOnBothPaths() throws Exception {
      Scenario sc = paddedScenario("blank padded groups", paddedSales());
      List<List<Object>> expected = List.of(List.of(" abc", 4.0), List.of("abc", 1.0),
                                            List.of("abc ", 2.0), List.of("abd", 8.0));

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(sc, script);
         assertEquals(expected, rows.subList(1, rows.size()), script ? "script path" : "quick path");
      }

      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   @Test
   void lookAlikeStringGroupValuesHaveTheSameOrderOnBothPaths() throws Exception {
      Object[][] data = new Object[LOOK_ALIKE.length + 1][];
      data[0] = header();

      for(int i = 0; i < LOOK_ALIKE.length; i++) {
         data[i + 1] = row(LOOK_ALIKE[i], 1, (double) (1L << i));
      }

      Scenario sc = paddedScenario("look-alike strings order", data);
      List<Object> quick = labelsOf(run(sc, false));
      List<Object> script = labelsOf(run(sc, true));
      assertEquals(quick, script, "the order of the look-alike strings");
      assertEquals(List.of(" ", " a"), quick.subList(0, 2), "the leading blanks come first");
   }

   @Test
   void blankPaddedNestedStringGroupsHaveTheSameOrderOnBothPaths() throws Exception {
      Scenario sc = new Scenario("blank padded nested groups", nestedTypes(), nested(
         nrow("E", "x", 1, 1.0), nrow("E", "x ", 2, 2.0), nrow("E", " x", 3, 4.0),
         nrow("W", "y", 4, 8.0), nrow(" W", "y", 5, 16.0)), 4, false, nestedLayout());
      List<List<Object>> script = run(sc, true);
      assertEquals(List.of(" W", "E", "E", "E", "W"),
                   script.stream().skip(1).map(r -> r.get(0)).collect(Collectors.toList()),
                   "script path outer groups");
      assertEquals(List.of(" x", "x", "x "),
                   script.stream().skip(2).limit(3).map(r -> r.get(1))
                      .collect(Collectors.toList()), "script path inner groups of E");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   @Test
   void blankPaddedColumnGroupsHaveTheSameOrderOnBothPaths() throws Exception {
      Scenario sc = new Scenario("blank padded column group", paddedSales(), 5, false, l -> {
         TableCellBinding g = group("Region");
         g.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, g);
         l.setCellBinding(1, 1, summaryOfColumns("Total", "Sum"));
      });
      List<List<Object>> script = run(sc, true);
      assertEquals(Arrays.asList(null, " abc", "abc", "abc ", "abd"),
                   script.get(0).subList(0, 5), "script path header");
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   @Test
   void aTopNWithOthersOverBlankPaddedStringsHasTheSameRowsOnBothPaths() throws Exception {
      Scenario sc = new Scenario("top 2 others over padded", sales(
         row(" a", 1, 5.0), row("a", 1, 4.0), row("a ", 1, 3.0), row("b", 1, 1.0)), 2, false, l -> {
         TableCellBinding g = group("Region");
         g.setTopN(topN(2, true));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      for(boolean script : new boolean[] { false, true }) {
         List<Object> labels = new ArrayList<>(labelsOf(run(sc, script)));
         // the label of Others has a trailing blank on the script path
         labels.set(2, String.valueOf(labels.get(2)).trim());
         assertEquals(List.of(" a", "a", "Others"), labels, script ? "script path" : "quick path");
      }

      // the sums agree too (only the Others label differs by its trailing blank, accepted)
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(quick.stream().skip(1).map(r -> r.get(1)).collect(Collectors.toList()),
                   script.stream().skip(1).map(r -> r.get(1)).collect(Collectors.toList()),
                   "the sums");
   }

   @Test
   void aNamedGroupOverBlankPaddedStringsHasTheSameOrderOnBothPaths() throws Exception {
      Scenario sc = new Scenario("named group over padded", sales(
         row("abc", 1, 1.0), row("abc ", 1, 2.0), row(" abc", 1, 4.0), row("East", 1, 8.0)), 2,
         false, l -> {
         l.setCellBinding(1, 0, namedGroup("Region", LEAVE_OTHERS, XConstants.SORT_ASC, "Coast",
                                           List.of("East"), Map.of()));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      }).fallsBack();
      List<Object> labels = labelsOf(run(sc, true));
      assertEquals(List.of(" abc", "abc", "abc "),
                   labels.stream().filter(l -> String.valueOf(l).contains("abc"))
                      .collect(Collectors.toList()), "script path: " + labels);
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   // a user's own toList() has no option: it keeps ignoring the blanks, so the ties keep the data
   // order (the generated cells are the only ones that carry untrimmedsort)
   @Test
   void aUserFormulaWithoutTheOptionKeepsTheTrimmedOrder() throws Exception {
      Scenario sc = new Scenario("user toList over padded", paddedSales(), 2, false, l -> {
         TableCellBinding u1 = new TableCellBinding(CellBinding.BIND_FORMULA,
                                                    "toList(data['Region'],'sort=asc')");
         u1.setExpansion(TableCellBinding.EXPAND_V);
         u1.setCellName("u1");
         l.setCellBinding(1, 0, u1);
         l.setCellBinding(1, 1, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum(data['Total@Region:$u1'])"));
      });
      assertEquals(List.of("abc", "abc ", " abc", "abd"), labelsOf(run(sc, true)),
                   "script path");
   }

   private static List<Double> sortedSums(List<List<Object>> rows) {
      List<Double> sums = new ArrayList<>();

      for(int r = 1; r < rows.size(); r++) {
         sums.add(((Number) rows.get(r).get(1)).doubleValue());
      }

      Collections.sort(sums);
      return sums;
   }

   // ---- random date groups with an oracle. The sweep of date levels above compares the two paths
   // with each other, and a date interval above 1 only has the script path, so a wrong bucket is
   // not seen. Here the dates are random, the total of row i is 2^i, so the sum of an output row
   // names the input rows it holds; the partition of the rows into groups is compared with the one
   // computed in Java from the level and the interval (the labels are not compared: their format
   // belongs to the level). A null date is a group of its own.

   private static final int RANDOM_DATE_SEEDS = 40;
   private static final int[] DATE_ORACLE_LEVELS = {
      XConstants.YEAR_DATE_GROUP, XConstants.QUARTER_DATE_GROUP, XConstants.MONTH_DATE_GROUP,
      XConstants.DAY_DATE_GROUP, XConstants.QUARTER_OF_YEAR_DATE_GROUP,
      XConstants.MONTH_OF_YEAR_DATE_GROUP, XConstants.DAY_OF_MONTH_DATE_GROUP,
      XConstants.DAY_OF_WEEK_DATE_GROUP };
   private static final int[] TIME_ORACLE_LEVELS = {
      XConstants.HOUR_DATE_GROUP, XConstants.MINUTE_DATE_GROUP,
      XConstants.HOUR_OF_DAY_DATE_GROUP, XConstants.MINUTE_OF_HOUR_DATE_GROUP };

   /** The group of a date for a level and an interval, as text; the same text, the same group. */
   private static String dateBucket(java.util.Date when, int level, int interval) {
      if(when == null) {
         return "null";
      }

      LocalDateTime t = when instanceof Timestamp ? ((Timestamp) when).toLocalDateTime() :
         ((Date) when).toLocalDate().atStartOfDay();

      switch(level) {
      case XConstants.YEAR_DATE_GROUP:
         return "y" + Math.floorDiv(t.getYear(), interval) * interval;
      case XConstants.QUARTER_DATE_GROUP:
         return "q" + t.getYear() + "-" + ((t.getMonthValue() - 1) / 3);
      case XConstants.MONTH_DATE_GROUP:
         return "m" + t.getYear() + "-" + Math.floorDiv(t.getMonthValue() - 1, interval) * interval;
      case XConstants.DAY_DATE_GROUP:
         return "d" + t.toLocalDate();
      case XConstants.QUARTER_OF_YEAR_DATE_GROUP:
         return "qoy" + ((t.getMonthValue() - 1) / 3);
      case XConstants.MONTH_OF_YEAR_DATE_GROUP:
         return "moy" + t.getMonthValue();
      case XConstants.DAY_OF_MONTH_DATE_GROUP:
         return "dom" + t.getDayOfMonth();
      case XConstants.DAY_OF_WEEK_DATE_GROUP:
         return "dow" + t.getDayOfWeek();
      case XConstants.HOUR_DATE_GROUP:
         return "h" + t.toLocalDate() + "T" + t.getHour();
      case XConstants.MINUTE_DATE_GROUP:
         return "mi" + t.toLocalDate() + "T" + t.getHour() + ":" + t.getMinute();
      case XConstants.HOUR_OF_DAY_DATE_GROUP:
         return "hod" + t.getHour();
      case XConstants.MINUTE_OF_HOUR_DATE_GROUP:
         return "moh" + t.getMinute();
      default:
         throw new IllegalArgumentException("level " + level);
      }
   }

   private static String randomDateOracleProblem(Scenario sc, java.util.Date[] dates, int level,
                                                 int interval, boolean script,
                                                 List<List<Object>> table)
   {
      Map<String, Long> expected = new TreeMap<>();

      for(int i = 0; i < dates.length; i++) {
         expected.merge(dateBucket(dates[i], level, interval), 1L << i, Long::sum);
      }

      List<Long> want = new ArrayList<>(expected.values());
      List<Long> got = new ArrayList<>();

      for(int r = 1; r < table.size(); r++) {
         Object sum = table.get(r).get(1);
         got.add(sum instanceof Number ? ((Number) sum).longValue() : -1L);
      }

      Collections.sort(want);
      Collections.sort(got);
      return want.equals(got) ? null : sc.name + (script ? " script" : " quick") +
         ": the rows are grouped " + got + ", expected " + want + " (" + expected + ")";
   }

   @Test
   void randomDateGroupsPartitionTheRowsAsTheLevelAndIntervalSay() throws Exception {
      List<String> problems = new ArrayList<>();

      for(boolean timestamps : new boolean[] { false, true }) {
         for(long seed = 1; seed <= RANDOM_DATE_SEEDS; seed++) {
            Random r = new Random(seed * 104729 + (timestamps ? 1 : 0));
            int rows = 5 + r.nextInt(18);
            java.util.Date[] dates = new java.util.Date[rows];
            Object[][] data = new Object[rows + 1][];
            data[0] = new Object[] { "When", "Total" };

            for(int i = 0; i < rows; i++) {
               if(r.nextInt(10) == 0) {
                  dates[i] = null;
               }
               else if(timestamps) {
                  dates[i] = new Timestamp(1_577_836_800_000L + (long) (r.nextDouble() * 1.5e11));
               }
               else {
                  dates[i] = Date.valueOf(LocalDate.of(2018 + r.nextInt(8), 1 + r.nextInt(12),
                                                       1 + r.nextInt(28)));
               }

               data[i + 1] = new Object[] { dates[i], (double) (1L << i) };
            }

            int[] pool = !timestamps ? DATE_ORACLE_LEVELS : IntStream.concat(
               Arrays.stream(DATE_ORACLE_LEVELS), Arrays.stream(TIME_ORACLE_LEVELS)).toArray();
            final int level = pool[r.nextInt(pool.length)];
            boolean intervalLevel = level == XConstants.YEAR_DATE_GROUP ||
               level == XConstants.MONTH_DATE_GROUP;
            final int interval = intervalLevel && r.nextBoolean() ? 2 + r.nextInt(4) : 1;
            Scenario sc = new Scenario("date seed " + seed + (timestamps ? " timestamp" : " date") +
                                       " level " + level + " interval " + interval + " rows " + rows,
                                       new String[] { timestamps ? XSchema.TIME_INSTANT : XSchema.DATE,
                                                      XSchema.DOUBLE },
                                       data, 2, false, l -> {
               l.setCellBinding(1, 0, dateGroup(level, interval));
               l.setCellBinding(1, 1, summary("Total", "Sum"));
            });

            if(interval > 1) {
               sc.fallsBack();
            }

            for(boolean script : new boolean[] { false, true }) {
               if(interval > 1 && script) {
                  continue;   // a date interval above 1 only has the script path
               }

               try {
                  String p = randomDateOracleProblem(sc, dates, level, interval, script,
                                                     run(sc, script));

                  if(p != null) {
                     problems.add(p);
                  }
               }
               catch(Throwable e) {
                  problems.add(sc.name + (script ? " script" : " quick") + " :: exception " +
                               causes(e));
               }
            }
         }
      }

      assertEquals(List.of(), problems);
   }

   // ---- random group values with an oracle. The quick path and the script path can be wrong in the
   // same way (Bug #82584 merged Long groups above 2^31 on both), so the sweep above that compares
   // them with each other misses it. Here every group column type gets seeded random distinct
   // values and every group is compared with the value computed by hand from the data, on both
   // paths. The values are chosen to be unambiguous: different as exact values, as doubles
   // (relative gap above 1e-9, the family of #82972) and, for text, with no case or blank
   // difference (#83010); the ambiguous pairs have their own tests.

   private static final int RANDOM_TYPED_SEEDS = 6;

   private static IntFunction<Object> randomGroupValues(String type, long seed) {
      Random r = new Random(seed * 7919 + type.hashCode());
      Object[] values = new Object[GROUP_ROWS.length];
      Set<String> seen = new HashSet<>();
      List<Double> doubles = new ArrayList<>();

      for(int i = 0; i < values.length; i++) {
         Object v;
         String key;
         int tries = 0;

         do {
            v = randomGroupValue(type, r);
            key = String.valueOf(v).toLowerCase();
            tries++;
         }
         while((!seen.add(key) || tooClose(v, doubles)) && tries < 200);

         if(v instanceof Number) {
            doubles.add(((Number) v).doubleValue());
         }

         values[i] = v;
      }

      return i -> values[i];
   }

   /** True when the number is within a relative 1e-9 of one already chosen. */
   private static boolean tooClose(Object v, List<Double> chosen) {
      if(!(v instanceof Number)) {
         return false;
      }

      double d = ((Number) v).doubleValue();

      for(double c : chosen) {
         if(Math.abs(d - c) <= 1e-9 * Math.max(Math.abs(d), Math.abs(c))) {
            return true;
         }
      }

      return false;
   }

   private static Object randomGroupValue(String type, Random r) {
      switch(type) {
      case XSchema.INTEGER:
         return switch(r.nextInt(4)) {
            case 0 -> r.nextInt();
            case 1 -> Integer.MAX_VALUE - r.nextInt(1000);
            case 2 -> Integer.MIN_VALUE + r.nextInt(1000);
            default -> r.nextInt(2000) - 1000;
         };
      case XSchema.SHORT:
         return (short) (r.nextInt(65536) - 32768);
      case XSchema.BYTE:
         return (byte) (r.nextInt(256) - 128);
      case XSchema.LONG:
         return switch(r.nextInt(5)) {
            case 0 -> r.nextLong();
            case 1 -> (1L << 53) + r.nextInt(100000) - 50000;
            case 2 -> Integer.MAX_VALUE + (long) r.nextInt(100000);
            case 3 -> Long.MAX_VALUE - r.nextInt(100000);
            default -> Long.MIN_VALUE + r.nextInt(100000);
         };
      case XSchema.DOUBLE: {
         // tiny values included: -4.1e-14 and -1.5e-21 were one group (Bug #82972)
         return (r.nextBoolean() ? 1 : -1) * r.nextDouble() * Math.pow(10, r.nextInt(40) - 20);
      }
      case XSchema.FLOAT: {
         return (r.nextBoolean() ? 1 : -1) * r.nextFloat() * (float) Math.pow(10, r.nextInt(20) - 10);
      }
      case XSchema.DECIMAL: {
         return new BigDecimal(r.nextInt(1_000_000_000)).movePointLeft(r.nextInt(11))
            .multiply(BigDecimal.valueOf(r.nextBoolean() ? 1 : -1));
      }
      case XSchema.DATE:
         return Date.valueOf(LocalDate.ofEpochDay(r.nextInt(47000)));
      case XSchema.TIME:
         return Time.valueOf(String.format("%02d:%02d:%02d", r.nextInt(24), r.nextInt(60),
                                           r.nextInt(60)));
      case XSchema.TIME_INSTANT:
         return new Timestamp(631152000000L + (long) (r.nextDouble() * 2.5e12));
      case XSchema.CHARACTER:
         return "abcdefghijkmnopqrstuvwxyz0123456789!#$%&*+-./<=>@^_~".charAt(r.nextInt(52));
      default:
         String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789,;:'\"()[]{}*?@#$%&^_-+=./|~!" + (char) 0xe9 + (char) 0x4e2d + (char) 92;
         int len = 1 + r.nextInt(12);
         StringBuilder sb = new StringBuilder();

         for(int k = 0; k < len; k++) {
            sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
         }

         return sb.toString();
      }
   }

   /**
    * Bug #82972 with an absolute trigger: seed 8 of the random sweep. -4.139497677507954E-14 and
    * -1.5486494504513725E-21 are one group (the quick path shows the value of the last row of the
    * cluster, the script path the sum of both), although they differ by a factor of 10^7; 8.78E-13
    * stays apart. So the comparison has an absolute tolerance of about 1e-13, not only a relative
    * one.
    */
   @Test
   void tinyDoubleGroupValuesKeepTheirOwnRows() throws Exception {
      double[] v = { -4.6621357831675637E8, 2.0671390739830097E14, 8.781486273971337E-13,
                     -0.009079864222432718, -1.5486494504513725E-21, -4.139497677507954E-14 };
      assertTypedGroupValues("tiny doubles", XSchema.DOUBLE, i -> v[i], "plain", "valdesc");
   }

   @Test
   void randomGroupValuesOfEveryTypeGiveTheirOwnValuesOnBothPaths() throws Exception {
      List<String> problems = new ArrayList<>();
      String[] types = { XSchema.STRING, XSchema.INTEGER, XSchema.SHORT, XSchema.BYTE, XSchema.LONG,
                         XSchema.DOUBLE, XSchema.FLOAT, XSchema.DECIMAL, XSchema.DATE, XSchema.TIME,
                         XSchema.TIME_INSTANT, XSchema.CHARACTER };

      for(String type : types) {
         for(long seed = 1; seed <= RANDOM_TYPED_SEEDS; seed++) {
            IntFunction<Object> values = randomGroupValues(type, seed);
            String label = type + " seed " + seed + " " +
               IntStream.range(0, GROUP_ROWS.length).mapToObj(i -> String.valueOf(values.apply(i)))
                  .collect(Collectors.toList());

            try {
               assertTypedGroupValues(label, type, values, "plain", "top2others", "valdesc");
            }
            catch(AssertionError e) {
               problems.add(label + " :: " + e.getMessage());
            }
         }
      }

      assertEquals(List.of(), problems);
   }

   private void assertTypedGroupValues(String name, String type, IntFunction<Object> value)
      throws Exception
   {
      assertTypedGroupValues(name, type, value,
                             "plain", "top2", "top2others", "valdesc", "groupdesc");
   }

   private void assertTypedGroupValues(String name, String type, IntFunction<Object> value,
                                       String... layouts)
      throws Exception
   {
      List<String> problems = new ArrayList<>();

      for(String formula : MATRIX_FORMULAS) {
         for(String layout : layouts) {
            Scenario sc = typedScenario(name, type, value, formula, layout);

            for(boolean script : new boolean[] { false, true }) {
               String where = formula + " " + layout + (script ? " script" : " quick");
               Object result = cellsOrError(sc, script);

               if(result instanceof String) {
                  problems.add(where + ": " + result);
                  continue;
               }

               @SuppressWarnings("unchecked")
               List<List<Object>> table = (List<List<Object>>) result;

               for(String p : typedProblems(table, value, formula, layout)) {
                  problems.add(where + ": " + p);
               }
            }
         }
      }

      assertEquals(List.of(), problems, "group column of type " + name);
   }

   // ---- the type of the aggregated column. The group column is a string; the value column has the
   // type of the matrix. Every group (and the cell without a group, the grand total) is compared
   // with the value computed by hand from the data, on both paths. A short or a byte that adds up
   // above its range, an int near its limit and a long above the int range are in the matrix on
   // purpose: the sum must not wrap around.

   private static final int[][] VALUE_ROWS = { { 0, 1, 2 }, { 3 }, { 1, 1 }, { 4, 0, 2, 2 } };

   /** The value column types: name, schema type, the value number k, the aggregates to check. */
   static Stream<Arguments> valueTypes() {
      String[] numeric = { "Sum", "Average", "Max", "Min", "Count", "DistinctCount" };
      String[] ordered = { "Max", "Min", "Count", "DistinctCount" };
      String[] counted = { "Count", "DistinctCount" };
      return Stream.of(
         Arguments.of("integer", XSchema.INTEGER, (IntFunction<Object>) k -> 10 + k, numeric),
         Arguments.of("integer near the limit", XSchema.INTEGER,
                      (IntFunction<Object>) k -> Integer.MAX_VALUE - k, numeric),
         Arguments.of("short", XSchema.SHORT, (IntFunction<Object>) k -> (short) (30000 + k),
                      numeric),
         Arguments.of("byte", XSchema.BYTE, (IntFunction<Object>) k -> (byte) (100 + k), numeric),
         Arguments.of("long", XSchema.LONG, (IntFunction<Object>) k -> 10L + k, numeric),
         Arguments.of("long above the int range", XSchema.LONG,
                      (IntFunction<Object>) k -> 5_000_000_000L + k, numeric),
         Arguments.of("float", XSchema.FLOAT, (IntFunction<Object>) k -> 1.5f + k, numeric),
         Arguments.of("double", XSchema.DOUBLE, (IntFunction<Object>) k -> 1.5 + k, numeric),
         Arguments.of("decimal", XSchema.DECIMAL,
                      (IntFunction<Object>) k -> new BigDecimal("1.25").add(BigDecimal.valueOf(k)),
                      numeric),
         Arguments.of("string", XSchema.STRING, (IntFunction<Object>) k -> "v" + k, ordered),
         Arguments.of("date", XSchema.DATE,
                      (IntFunction<Object>) k -> Date.valueOf(LocalDate.of(2025, 1 + k, 10)),
                      ordered),
         Arguments.of("timestamp", XSchema.TIME_INSTANT,
                      (IntFunction<Object>) k -> Timestamp.valueOf("2025-01-10 08:0" + k + ":00"),
                      ordered),
         Arguments.of("time", XSchema.TIME,
                      (IntFunction<Object>) k -> Time.valueOf("0" + (1 + k) + ":30:00"), ordered),
         Arguments.of("boolean", XSchema.BOOLEAN, (IntFunction<Object>) k -> k % 2 == 0, counted),
         Arguments.of("character", XSchema.CHARACTER, (IntFunction<Object>) k -> (char) ('a' + k),
                      ordered));
   }

   private static Object[][] valueData(IntFunction<Object> value) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "g", "v" });

      for(int g = 0; g < VALUE_ROWS.length; g++) {
         for(int k : VALUE_ROWS[g]) {
            rows.add(new Object[] { String.valueOf((char) ('A' + g)), value.apply(k) });
         }
      }

      return rows.toArray(new Object[0][]);
   }

   /** The value as it is compared: a number as a double, a date as its time, the rest as text. */
   private static Object comparable(Object o) {
      if(o instanceof Number) {
         return ((Number) o).doubleValue();
      }

      if(o instanceof java.util.Date) {
         return ((java.util.Date) o).getTime();
      }

      return String.valueOf(o);
   }

   /** The aggregate of the values of one group, computed here. */
   @SuppressWarnings({ "unchecked", "rawtypes" })
   private static Object expectedAggregate(String formula, List<Object> values) {
      switch(formula) {
      case "Count":
         return (double) values.size();
      case "DistinctCount":
         return (double) values.stream().map(CalcTableVSAQueryPathAgreementTest::comparable)
            .distinct().count();
      case "Sum":
         return values.stream().mapToDouble(v -> ((Number) v).doubleValue()).sum();
      case "Average":
         return values.stream().mapToDouble(v -> ((Number) v).doubleValue()).average().orElse(0);
      case "Max":
      case "Min": {
         Object best = null;

         for(Object v : values) {
            Comparable c = (Comparable) comparable(v);

            if(best == null || (formula.equals("Max") ? c.compareTo(best) > 0
                                : c.compareTo(best) < 0))
            {
               best = c;
            }
         }

         return best;
      }
      default:
         throw new IllegalArgumentException(formula);
      }
   }

   /** The expected value is already in the form of {@link #comparable}; the cell is converted. */
   private static boolean valueMatches(Object expected, Object actual) {
      Object cell = actual == null ? null : comparable(actual);

      if(expected instanceof Number) {
         return cell instanceof Number &&
            same(((Number) expected).doubleValue(), ((Number) cell).doubleValue());
      }

      return expected.equals(cell);
   }

   private void assertValueAggregates(String name, String type, IntFunction<Object> value,
                                      String[] formulas)
      throws Exception
   {
      Object[][] data = valueData(value);
      Map<String, List<Object>> byGroup = new LinkedHashMap<>();
      List<Object> all = new ArrayList<>();

      for(int i = 1; i < data.length; i++) {
         byGroup.computeIfAbsent((String) data[i][0], k -> new ArrayList<>()).add(data[i][1]);
         all.add(data[i][1]);
      }

      List<String> problems = new ArrayList<>();

      for(String formula : formulas) {
         Scenario sc = new Scenario("value types " + name + " " + formula,
                                    new String[] { XSchema.STRING, type }, data, 3, false, l -> {
            l.setCellBinding(1, 0, group("g"));
            l.setCellBinding(1, 1, summary("v", formula));
            TableCellBinding total = summary("v", formula);
            total.setRowGroup(null);
            l.setCellBinding(1, 2, total);
         });

         for(boolean script : new boolean[] { false, true }) {
            String where = formula + (script ? " script" : " quick");
            Object result = cellsOrError(sc, script);

            if(result instanceof String) {
               problems.add(where + ": " + result);
               continue;
            }

            @SuppressWarnings("unchecked")
            List<List<Object>> table = (List<List<Object>>) result;

            if(table.size() != byGroup.size() + 1) {
               problems.add(where + ": " + table.size() + " rows: " + table);
               continue;
            }

            Object grandExpected = expectedAggregate(formula, all);

            for(List<Object> row : table.subList(1, table.size())) {
               List<Object> values = byGroup.get(String.valueOf(row.get(0)));
               Object want = values == null ? null : expectedAggregate(formula, values);

               if(want == null || !valueMatches(want, row.get(1))) {
                  problems.add(where + ": group " + row.get(0) + " expected " + want + " got " +
                               show(row.get(1)));
               }

               if(!valueMatches(grandExpected, row.get(2))) {
                  problems.add(where + ": the cell without a group (group " + row.get(0) +
                               ") expected " + grandExpected + " got " + show(row.get(2)));
               }
            }
         }
      }

      assertEquals(List.of(), problems, "value column of type " + name);
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("valueTypes")
   void everyTypeOfTheAggregatedColumnGivesTheValuesOfItsGroupsOnBothPaths(
      String name, String type, IntFunction<Object> value, String[] formulas) throws Exception
   {
      assertValueAggregates(name, type, value, formulas);
   }

   @Test
   void fieldPositionOfAParentGroupIsTheSameRuntimeRowAndTheGroupColumn() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "quick path";
         RuntimeCalcTableLens calc = openRuntimeLens(script);

         // from the sum cell of West/y (row 5, column 2) to the outer group cell: Point(row, col)
         java.awt.Point group = calc.getFieldRowCol("g1", 5, 2);
         assertEquals(new java.awt.Point(5, 0), group, path + ", the group cell to the left");

         // from the inner group cell (row 5, column 1) to the sum cell on its right
         java.awt.Point sum = calc.getFieldRowCol("s", 5, 1);
         assertEquals(new java.awt.Point(5, 2), sum, path + ", the sum cell to the right");

         assertNull(calc.getFieldRowCol("noSuchCell", 5, 1), path + ", an unknown name");
      }
   }

   @Test
   void weightedAverageWithACalcFieldWeightGivesTheWeightedMeansOnTheScriptPath()
      throws Exception
   {
      List<List<Object>> rows = run(
         calcFieldScenario("weighted average", "WeightedAverage(CF_Q)"), true);
      Map<Object, Object> byRegion = new HashMap<>();
      rows.stream().skip(1).forEach(r -> byRegion.put(r.get(0), r.get(1)));

      // East: (10 * 1 + 30 * 3) / (1 + 3); West: (20 * 2 + 15 * 5) / (2 + 5); North: 5
      assertEquals(25.0, ((Number) byRegion.get("East")).doubleValue(), 1e-9);
      assertEquals(115.0 / 7, ((Number) byRegion.get("West")).doubleValue(), 1e-9);
      assertEquals(5.0, ((Number) byRegion.get("North")).doubleValue(), 1e-9);
   }

   /**
    * A pre-condition of the table that compares a column with a detail calc field: Total is
    * greater than CF_Limit = Qty * 8. CF_Limit is read nowhere else, so the pruning of unused
    * calc fields must see it in the value of the condition, not only in its attribute.
    */
   private static Scenario conditionAgainstACalcFieldScenario(boolean usedElsewhere) {
      Object[][] data = sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                              row("North", 4, 5.0), row("West", 5, 15.0));
      return new Scenario("condition against a calc field", data, usedElsewhere ? 3 : 2, false, l -> {
         l.setCellBinding(1, 0, group("CF_R"));
         l.setCellBinding(1, 1, summary("CF_T", "Sum"));

         if(usedElsewhere) {
            l.setCellBinding(1, 2, summary("CF_Limit", "Max"));
         }
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_R", "field['Region']", XSchema.STRING));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
         vs.addCalcField("D", detailCalc("CF_Limit", "field['Qty'] * 8", XSchema.DOUBLE));
         ColumnRef left = new ColumnRef(new AttributeRef(null, "Total"));
         left.setDataType(XSchema.DOUBLE);
         Condition cond = new Condition(XSchema.DOUBLE);
         cond.setOperation(XCondition.GREATER_THAN);
         cond.addValue(new ColumnRef(new AttributeRef(null, "CF_Limit")));
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(left, cond, 0));
         calc.setPreConditionList(list);
      });
   }

   @Test
   void conditionAgainstACalcFieldUsedByAnotherCellFiltersOnBothPaths() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(conditionAgainstACalcFieldScenario(true), script);

         // East 10 > 8 and 30 > 24; West 20 > 16 (15 > 40 is false); North 5 > 32 is false
         assertEquals(Map.of("East", 40.0, "West", 20.0), groups(rows),
                      (script ? "script path: " : "quick path: ") + rows);
      }
   }

   @Test
   void conditionAgainstACalcFieldNoOtherCellUsesFiltersOnBothPaths() throws Exception {
      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(conditionAgainstACalcFieldScenario(false), script);

         assertEquals(Map.of("East", 40.0, "West", 20.0), groups(rows),
                      (script ? "script path: " : "quick path: ") + rows);
      }
   }

   // ---- Bug #82487: column names with ' , ( " ) in a Top N or a sort by value. The script path
   // writes the names into the option string of toList(), where they were not escaped for the
   // option parser, so the rows were wrong or the script failed. The quick path was always
   // right, so both paths must give the same rows.

   /**
    * The names that broke the script path, and two controls. The other special characters are
    * covered in every layout by specialColumnNamesWorkInEveryLayoutWhereTheyDo.
    */
   static Stream<String> columnNames() {
      return Stream.of("O'Brien", "a,b", "(x", "\"q", "x)y(z", ")a(", "a',b", "plain",
                       "Year(Date)");
   }

   private static Object[][] rankedData(String name) {
      return new Object[][] {
         { "g " + name, "v " + name, "w " + name },
         { "East", 10.0, 1.0 }, { "West", 20.0, 5.0 }, { "East", 30.0, 2.0 },
         { "North", 5.0, 9.0 }, { "West", 15.0, 3.0 } };
   }

   /** The group column, the sum of the value column and the sum of a third column. */
   private static Scenario rankScenario(String name, Consumer<TableCellBinding> group, int cols) {
      String[] types = { XSchema.STRING, XSchema.DOUBLE, XSchema.DOUBLE };
      return new Scenario("rank " + name, types, rankedData(name), cols, false, l -> {
         TableCellBinding g = group("g " + name);
         group.accept(g);
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("v " + name, "Sum"));

         if(cols > 2) {
            l.setCellBinding(1, 2, summary("w " + name, "Sum"));
         }
      });
   }

   /** The rows after the header as "group=value", the label of Others trimmed. */
   private static List<String> rankRows(List<List<Object>> rows) {
      List<String> list = new ArrayList<>();

      for(int i = 1; i < rows.size(); i++) {
         list.add(String.valueOf(rows.get(i).get(0)).trim() + "=" +
                  ((Number) rows.get(i).get(1)).doubleValue());
      }

      return list;
   }

   private void assertRankRowsOnBothPaths(Scenario sc, List<String> expected) throws Exception {
      assertEquals(expected, rankRows(run(sc, false)), sc.name + ": quick path");
      assertEquals(expected, rankRows(run(sc, true)), sc.name + ": script path");
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("columnNames")
   void topNOfAColumnWithSpecialCharactersAgreesOnBothPaths(String name) throws Exception {
      Scenario sc = rankScenario(name, g -> g.setTopN(topN(2, false)), 2);
      assertRankRowsOnBothPaths(sc, List.of("East=40.0", "West=35.0"));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("columnNames")
   void topNWithOthersOfAColumnWithSpecialCharactersAgreesOnBothPaths(String name)
      throws Exception
   {
      Scenario sc = rankScenario(name, g -> g.setTopN(topN(2, true)), 2);
      assertRankRowsOnBothPaths(sc, List.of("East=40.0", "West=35.0", "Others=5.0"));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("columnNames")
   void sortByValueOfAColumnWithSpecialCharactersAgreesOnBothPaths(String name) throws Exception {
      Scenario sc = rankScenario(name, g -> {
         g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC);
         g.getOrderInfo(true).setSortByCol(0);
      }, 2);
      assertRankRowsOnBothPaths(sc, List.of("East=40.0", "West=35.0", "North=5.0"));
   }

   /** A Top N by the first sum and then a sort by the second sum: sorton and sorton2. */
   @ParameterizedTest(name = "{0}")
   @MethodSource("columnNames")
   void topNAndSortByAnotherValueOfAColumnWithSpecialCharactersAgreeOnBothPaths(String name)
      throws Exception
   {
      Scenario sc = rankScenario(name, g -> {
         g.setTopN(topN(2, false));
         g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC);
         g.getOrderInfo(true).setSortByCol(1);
      }, 3);
      // East 40 and West 35 are the two largest; West has the larger third column (8 > 3)
      assertRankRowsOnBothPaths(sc, List.of("West=35.0", "East=40.0"));
   }

   /** The messages of an exception and of all its causes. */
   // Bug #82483: a named group whose name or member value holds a special character.

   private static final String[] NAMED_GROUP_TEXTS = {
      "plain", "O'Brien", "Say \"hi\"", "a,b", "a:b", "back\\slash", "a;b", "a?b",
      "line1\nline2", "caf\u00e9 \u4e2d\u6587 \ud83d\ude00", "lit^_^eral", "a'b\"c\\d:e;f?g@h",
      "x".repeat(300)
   };

   static Stream<String> namedGroupTexts() {
      return Arrays.stream(NAMED_GROUP_TEXTS);
   }

   /** Region, Cat, Qty, Total: (sp, x, 1, 10), (sp, y, 2, 20), (West, x, 3, 5), (North, x, 4, 1). */
   private static Scenario namedGroupScenario(String name, String sp, String column, String type,
                                              String groupName, String... members)
   {
      Object[][] data = nested(nrow(sp, "x", 1, 10.0), nrow(sp, "y", 2, 20.0),
                               nrow("West", "x", 3, 5.0), nrow("North", "x", 4, 1.0));
      return new Scenario(name, nestedTypes(), data, 2, false, l -> {
         TableCellBinding g = group(column);
         SimpleNamedGroupInfo info = new SimpleNamedGroupInfo();
         AttributeRef ref = new AttributeRef(null, column);
         ref.setDataType(type);
         info.setDataRef(ref);
         info.setGroupValue(groupName, new ArrayList<>(Arrays.asList(members)));
         g.getOrderInfo(true).setNamedGroupInfo(info);
         g.getOrderInfo(true).setOthers(OrderInfo.GROUP_OTHERS);
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
   }

   /** The shown group names with the value of the summary next to them. */
   private static Map<String, Object> namedGroupRows(List<List<Object>> rows) {
      Map<String, Object> map = new LinkedHashMap<>();

      for(int r = 1; r < rows.size(); r++) {
         map.put(String.valueOf(rows.get(r).get(0)), rows.get(r).get(1));
      }

      return map;
   }

   private void assertNamedGroup(Scenario sc, String group, double groupTotal,
                                 double othersTotal, String what) throws Exception
   {
      Map<String, Object> rows = namedGroupRows(run(sc, true));
      assertEquals(new LinkedHashSet<>(Arrays.asList(group, "Others")), rows.keySet(),
                   what + ", the shown names");
      assertEquals(groupTotal, ((Number) rows.get(group)).doubleValue(), 0.0001, what + ", group");
      assertEquals(othersTotal, ((Number) rows.get("Others")).doubleValue(), 0.0001,
                   what + ", Others");
   }

   @ParameterizedTest(name = "member value {0}")
   @MethodSource("namedGroupTexts")
   void namedGroupMemberValueWithSpecialCharacters(String sp) throws Exception {
      assertNamedGroup(namedGroupScenario("A", sp, "Region", XSchema.STRING, "G", sp),
                       "G", 30.0, 6.0, "A");
   }

   @ParameterizedTest(name = "group name {0}")
   @MethodSource("namedGroupTexts")
   void namedGroupNameWithSpecialCharacters(String sp) throws Exception {
      assertNamedGroup(namedGroupScenario("B", "sp", "Region", XSchema.STRING, sp, "West"),
                       sp, 5.0, 31.0, "B");
   }

   @Test
   void namedGroupWithNumberMembersIsUnchanged() throws Exception {
      // Number members keep the Number(..) form
      assertNamedGroup(namedGroupScenario("numbers", "sp", "Qty", XSchema.INTEGER, "low", "1", "2"),
                       "low", 30.0, 6.0, "numbers");
   }

   private static String causes(Throwable e) {
      StringBuilder buf = new StringBuilder();

      for(Throwable t = e; t != null; t = t.getCause()) {
         buf.append(t.getMessage()).append(" <- ");
      }

      return buf.toString();
   }

   private static List<String> diff(List<List<Object>> quick, List<List<Object>> script,
                                    int cols, boolean nullIsEmpty)
   {
      List<String> diffs = new ArrayList<>();

      if(quick.size() != script.size()) {
         diffs.add("row count: quick " + quick.size() + " script " + script.size());
      }

      for(int r = 0; r < Math.min(quick.size(), script.size()); r++) {
         for(int c = 0; c < cols; c++) {
            Object a = quick.get(r).get(c);
            Object b = script.get(r).get(c);

            if(nullIsEmpty && (a == null || "".equals(a)) && (b == null || "".equals(b))) {
               continue;
            }

            if(!same(a, b)) {
               diffs.add("[" + r + "," + c + "] quick=" + show(a) + " script=" + show(b));
            }
         }
      }

      return diffs;
   }

   private static boolean same(Object a, Object b) {
      if(a == null || b == null) {
         return a == b;
      }

      if(a instanceof Number && b instanceof Number) {
         double x = ((Number) a).doubleValue();
         double y = ((Number) b).doubleValue();
         return Double.compare(x, y) == 0 || Math.abs(x - y) < 1e-9;
      }

      // the crosstab gives a Timestamp where the script path keeps the sql Date: same moment
      if(a instanceof java.util.Date && b instanceof java.util.Date) {
         return ((java.util.Date) a).getTime() == ((java.util.Date) b).getTime();
      }

      return a.equals(b);
   }

   private static String show(Object o) {
      return o == null ? "null" : o + ":" + o.getClass().getSimpleName();
   }

   /**
    * Runs the scenario's layout on its worksheet and returns the resulting table. The sandbox
    * stays open until the next call or the end of the test. The script path is forced with
    * one extra constant formula cell in the header row.
    */
   private TableLens openLens(Scenario sc, boolean forceScript) throws Exception {
      boundTables.clear();
      Viewsheet vs = newViewsheet(sc.types, sc.data);
      CalcTableVSAssembly calc = new CalcTableVSAssembly(vs, "Calc1");
      calc.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      ((CalcTableVSAssemblyInfo) calc.getVSAssemblyInfo()).setFillBlankWithZeroValue(sc.fillBlank);
      TableLayout layout = calc.getTableLayout();
      layout.setColCount(sc.cols + 1);
      sc.layout.accept(layout);

      if(sc.setup != null) {
         sc.setup.accept(vs, calc);
      }

      if(forceScript) {
         // a constant in the header row: forces the script path, no other cell depends on it
         layout.setCellBinding(0, sc.cols, new TableCellBinding(CellBinding.BIND_FORMULA, "1"));
      }

      if(roundTrip == ROUND_TRIP_ASSEMBLY) {
         calc = assemblyAfterXml(vs, calc);
      }

      vs.addAssembly(calc);
      SelectionListVSAssembly selection = sc.selectColumn == null ? null :
         selectionList(vs, sc.selectColumn);
      openSandbox(vs, true);

      if(selection != null) {
         applySelection(selection, sc.selectValues);
      }

      TableLens lens = new CalcTableVSAQuery(box, "Calc1", false).getTableLens();
      assertNotNull(lens, sc.name);
      lens.moreRows(TableLens.EOT);
      return lens;
   }

   /**
    * A viewsheet on a worksheet with the embedded table "D"; the sandbox of the last test step is
    * disposed. setBaseWorksheet is not public and no test helper opens a viewsheet on a bare
    * worksheet.
    */
   private Viewsheet newViewsheet(String[] types, Object[][] data) throws Exception {
      if(box != null) {
         box.dispose();
         box = null;
      }

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      table.setEmbeddedData(new XEmbeddedTable(types, data));
      ws.addAssembly(table);
      Viewsheet vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);
      return vs;
   }

   /** Opens {@link #box} on the viewsheet; trackBoundTables fills {@link #boundTables}. */
   private void openSandbox(Viewsheet vs, boolean trackBoundTables) {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "test/PathAgreement", null);
      vs.setEntry(entry);

      if(trackBoundTables) {
         box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry) {
            @Override
            public TableAssembly getBoundTable(TableAssembly assembly, String vassembly,
                                               boolean detail)
               throws Exception
            {
               boundTables.add(vassembly + (detail ? " (detail)" : ""));
               return super.getBoundTable(assembly, vassembly, detail);
            }
         };
      }
      else {
         box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      }

      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   /** A crosstab "Crosstab1" on the table D: one row dimension, one aggregate, no column header. */
   private static CrosstabVSAssembly plainCrosstab(Viewsheet vs, String rowDim, String column,
                                                   AggregateFormula formula, boolean colTotal)
   {
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      crosstab.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "D"));
      VSCrosstabInfo info = crosstab.getVSCrosstabInfo();
      info.setDesignRowHeaders(new VSDimensionRef[] { CrosstabVSAQuerySupport.dim(rowDim) });
      info.setDesignColHeaders(new VSDimensionRef[0]);
      info.setDesignAggregates(
         new VSAggregateRef[] { CrosstabVSAQuerySupport.agg(column, formula) });
      info.setRowTotalVisibleValue("true");

      if(colTotal) {
         info.setColTotalVisibleValue("true");
      }

      vs.addAssembly(crosstab);
      return crosstab;
   }

   /**
    * A plain crosstab (the quick path is built from the same CrossTabFilter) of the function
    * data: Region in the rows, one aggregate, row total shown. Returns the rows as text.
    */
   private List<String> crosstabRows(boolean nulls, String column, AggregateFormula formula)
      throws Exception
   {
      Viewsheet vs = newViewsheet(FUNCTION_TYPES, functionData(nulls));
      plainCrosstab(vs, "Region", column, formula, true);
      openSandbox(vs, false);

      TableLens lens = (TableLens) box.getData("Crosstab1");
      assertNotNull(lens);
      lens.moreRows(TableLens.EOT);
      List<String> rows = new ArrayList<>();

      for(int r = 0; r < lens.getRowCount(); r++) {
         StringBuilder buf = new StringBuilder();

         for(int c = 0; c < lens.getColCount(); c++) {
            buf.append(c > 0 ? " | " : "").append(lens.getObject(r, c));
         }

         rows.add(buf.toString());
      }

      return rows;
   }

   // Bug #82460
   @Test
   void crosstabConcatGrandTotalIgnoresAGroupWithoutValues() throws Exception {
      List<String> rows = crosstabRows(true, "Label", AggregateFormula.CONCAT);
      assertEquals("Grand Total | a,a,c | a,a,c", rows.get(rows.size() - 1));
   }

   @Test
   void crosstabConcatGrandTotalOfGroupsWithValuesJoinsTheRowsInRowOrder() throws Exception {
      List<String> rows = crosstabRows(false, "Label", AggregateFormula.CONCAT);
      assertEquals("East | a,b,a | a,b,a", rows.get(1));
      assertEquals("West | b,b | b,b", rows.get(3));
      assertEquals("Grand Total | a,b,a,b,b,c | a,b,a,b,b,c", rows.get(4));
   }

   /** The cells of the result, row by row. */
   private List<List<Object>> run(Scenario sc, boolean forceScript) throws Exception {
      TableLens lens = openLens(sc, forceScript);
      List<List<Object>> rows = new ArrayList<>();

      for(int r = 0; r < lens.getRowCount(); r++) {
         List<Object> row = new ArrayList<>();

         for(int c = 0; c < sc.cols; c++) {
            row.add(lens.getObject(r, c));
         }

         rows.add(row);
      }

      return rows;
   }

   private static TableCellBinding group(String column) {
      TableCellBinding b = TableCellBinding.getGroupBinding(column);
      b.setCellName(GROUP_CELL);
      return b;
   }

   /** A summary of the rows of the group cell, as the converter writes it. */
   private static TableCellBinding summary(String column, String formula) {
      TableCellBinding b = new TableCellBinding(CellBinding.BIND_COLUMN, column);
      b.setBType(CellBinding.SUMMARY);
      b.setFormula(formula);
      b.setRowGroup(GROUP_CELL);
      return b;
   }

   /** A summary of the columns of the group cell (horizontal expansion). */
   private static TableCellBinding summaryOfColumns(String column, String formula) {
      TableCellBinding b = summary(column, formula);
      b.setRowGroup(TableCellBinding.DEFAULT_GROUP);
      b.setColGroup(GROUP_CELL);
      return b;
   }

   /**
    * Region in the rows and two sibling groups in the header row (Cat, Qty), each with its own
    * summary: the layout is split into one crosstab per group and merged back by row index, so
    * the rows of every part must be the same rows in the same order. Both header groups hang on
    * the table root (without it they nest and the layout is not split).
    */
   private static Scenario parallelColumnGroups(String name, Consumer<TableCellBinding> region) {
      return parallelColumnGroups(name, region,
                                  nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                                         nrow("North", "z", 1, 1.0), nrow("West", "x", 1, 5.0),
                                         nrow("West", "y", 3, 6.0), nrow("West", "z", 3, 7.0),
                                         nrow("South", "x", 9, 2.0)));
   }

   private static Scenario parallelColumnGroups(String name, Consumer<TableCellBinding> region,
                                                Object[][] data)
   {
      return new Scenario(name, nestedTypes(), data, 5, false, l -> {
         TableCellBinding g = group("Region");

         if(region != null) {
            region.accept(g);
         }

         l.setCellBinding(1, 0, g);
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         cat.setColGroup(inetsoft.report.lens.CalcTableLens.ROOT_GROUP);
         l.setCellBinding(0, 1, cat);
         TableCellBinding s1 = summary("Total", "Sum");
         s1.setColGroup("g2");
         l.setCellBinding(1, 1, s1);
         TableCellBinding qty = TableCellBinding.getGroupBinding("Qty");
         qty.setCellName("g3");
         qty.setExpansion(TableCellBinding.EXPAND_H);
         qty.setColGroup(inetsoft.report.lens.CalcTableLens.ROOT_GROUP);
         l.setCellBinding(0, 2, qty);
         TableCellBinding s2 = summary("Qty", "Sum");
         s2.setColGroup("g3");
         l.setCellBinding(1, 2, s2);
      }).tempCrosstabs(2);
   }

   /** North has no Cat, West has no Qty, South has no total, Mid exists in the Cat part only. */
   private static Object[][] sparseParallelData() {
      return nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                    nrow("North", null, 4, 1.0), nrow("North", null, 5, 2.0),
                    nrow("West", "x", null, 5.0), nrow("West", "z", null, 7.0),
                    nrow("South", "x", 9, null), nrow("South", "y", 8, null),
                    nrow("Mid", "z", null, null));
   }

   /**
    * A double column as the group, with three values that differ only after the 12th digit (the
    * daily_pnl of VSScriptEffect/Crosstab1 in datatest): each value is its own group and keeps its
    * own sum.
    */
   private static Scenario nearEqualDoubleGroups(String name, boolean columns) {
      String[] types = { XSchema.DOUBLE, XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE };
      Object[][] data = nested(
         new Object[] { -143075.8567777793, "x", 1, 10.0 },
         new Object[] { -143075.85677777417, "y", 1, 20.0 },
         new Object[] { -143075.8567777645, "z", 1, 30.0 },
         new Object[] { -38957.283282176555, "y", 1, 4.0 },
         new Object[] { -38957.28328217655, "z", 1, 5.0 },
         new Object[] { -143294.14980999986, "x", 1, 1.0 });
      return new Scenario(name, types, data, columns ? 4 : 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));

         if(columns) {
            TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
            cat.setCellName("g2");
            cat.setExpansion(TableCellBinding.EXPAND_H);
            l.setCellBinding(0, 1, cat);
            TableCellBinding s = summary("Total", "Sum");
            s.setColGroup("g2");
            l.setCellBinding(1, 1, s);
         }
         else {
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }
      }).expect((rows, path) -> {
         double sum = 0;

         for(int i = 1; i < rows.size(); i++) {
            for(int c = 1; c < rows.get(i).size(); c++) {
               Object o = rows.get(i).get(c);
               sum += o instanceof Number ? ((Number) o).doubleValue() : 0;
            }
         }

         // 10 + 20 + 30 + 4 + 5 + 1: no value may be lost or counted twice
         assertEquals(70.0, sum, 1e-9, path + ": " + rows);
         assertEquals(7, rows.size(), path + ": one row per distinct value: " + rows);
      });
   }

   private static Object[][] plainSales() {
      return sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                   row("North", 4, 5.0), row("West", 5, 15.0));
   }

   /** Region, When (a date), Total. */
   private static Object[][] datedSales() {
      return new Object[][] {
         { "Region", "When", "Total" },
         { "East", java.sql.Date.valueOf("2021-01-15"), 10.0 },
         { "West", java.sql.Date.valueOf("2021-02-20"), 20.0 },
         { "East", java.sql.Date.valueOf("2021-03-25"), 30.0 },
         { "North", java.sql.Date.valueOf("2021-04-30"), 5.0 },
         { "West", java.sql.Date.valueOf("2021-05-05"), 15.0 } };
   }

   /**
    * A group of Region with Sum(Total) of the group, and a selection list on {@code column} of the
    * table with {@code values} selected. The sums of the groups that are left are checked by
    * {@code check} on both paths (the map is group -> sum).
    */
   private static Scenario selectionScenario(String name, Object[][] data, String column,
                                             String[] values, int cols,
                                             Consumer<Map<String, Double>> check)
   {
      String[] types = data == null || data[1][1] instanceof java.sql.Date ?
         new String[] { XSchema.STRING, XSchema.DATE, XSchema.DOUBLE } : types();
      Scenario sc = new Scenario(name, types, data, cols, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      });
      sc.selection(column, values);
      return sc.expect((rows, path) -> {
         Map<String, Double> sums = new LinkedHashMap<>();

         for(int r = 1; r < rows.size(); r++) {
            sums.put(String.valueOf(rows.get(r).get(0)), ((Number) rows.get(r).get(1)).doubleValue());
         }

         check.accept(sums);
      });
   }

   /** A selection list on {@code column} of the table D. */
   private static SelectionListVSAssembly selectionList(Viewsheet vs, String column) {
      SelectionListVSAssembly selection = new SelectionListVSAssembly(vs, "Sel1");
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) selection.getInfo();
      info.setTableName("D");
      info.setDataRef(new ColumnRef(new AttributeRef(null, column)));
      vs.addAssembly(selection);
      return selection;
   }

   /** Selects the values, as VSSelectionService.applySelection does. */
   private void applySelection(SelectionListVSAssembly selection, String[] values) throws Exception {
      box.lockWrite();

      try {
         SelectionList list = new SelectionList();
         SelectionValue[] selected = new SelectionValue[values.length];

         for(int i = 0; i < values.length; i++) {
            selected[i] = new SelectionValue(values[i], values[i]);
            selected[i].setState(SelectionValue.STATE_SELECTED);
         }

         list.setSelectionValues(selected);
         int hint = selection.setStateSelectionList(list);
         box.processChange(selection.getAbsoluteName(), hint, new ChangedAssemblyList());
      }
      finally {
         box.unlockWrite();
      }
   }

   private static TopNInfo topN(int n, boolean others) {
      TopNInfo topn = new TopNInfo();
      topn.setTopN(n);
      topn.setTopNSummaryCol(0);
      topn.setOthers(others);
      return topn;
   }

   private static Object[] header() {
      return new Object[] { "Region", "Qty", "Total" };
   }

   private static String[] types() {
      return new String[] { XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE };
   }

   private static String[] nestedTypes() {
      return new String[] { XSchema.STRING, XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE };
   }

   private static Object[][] nested(Object[]... rows) {
      Object[][] data = new Object[rows.length + 1][];
      data[0] = new Object[] { "Region", "Cat", "Qty", "Total" };
      System.arraycopy(rows, 0, data, 1, rows.length);
      return data;
   }

   private static Object[] nrow(String region, String cat, Integer qty, Double total) {
      return new Object[] { region, cat, qty, total };
   }

   private static String[] datedTypes() {
      return new String[] { XSchema.DATE, XSchema.DOUBLE };
   }

   private static Object[][] dated(Object[]... rows) {
      Object[][] data = new Object[rows.length + 1][];
      data[0] = new Object[] { "When", "Total" };
      System.arraycopy(rows, 0, data, 1, rows.length);
      return data;
   }

   private static Object[] drow(String date, Double total) {
      return new Object[] { date == null ? null : Date.valueOf(date), total };
   }

   /** A viewsheet calc field that reads the detail rows of the base table "D". */
   private static CalculateRef detailCalc(String name, String expression, String type) {
      CalculateRef calc = new CalculateRef(true);
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(expression);
      ref.setDataType(type);
      calc.setDataRef(ref);
      calc.setName(name);
      calc.setDataType(type);
      return calc;
   }

   /**
    * The sales table (Region, Qty, Total) read through detail calc fields CF_R, CF_Q and CF_T: a
    * group of CF_R and a summary of CF_T with the formula. CF_Q is read by the formula only, as
    * its second column.
    */
   private static Scenario calcFieldScenario(String name, String formula) {
      Object[][] data = sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                              row("North", 4, 5.0), row("West", 5, 15.0));
      return new Scenario(name, data, 2, false, l -> {
         l.setCellBinding(1, 0, group("CF_R"));
         l.setCellBinding(1, 1, summary("CF_T", formula));
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_R", "field['Region']", XSchema.STRING));
         vs.addCalcField("D", detailCalc("CF_Q", "field['Qty']", XSchema.DOUBLE));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
      });
   }

   // ---- G20: a calc field of each return type as the group, and as a detail column. The rows:
   // (East, 1, 10) (West, 2, 20) (East, 3, 30) (North, 4, 5) (West, 5, 15); CF_T is Total.

   /** Name, expression, return type, the sum of CF_T and the row count of each group key. */
   static Stream<Arguments> calcFieldGroupTypes() {
      return Stream.of(
         Arguments.of("string", "field['Region'] + '-x'", XSchema.STRING,
                      Map.of("East-x", List.of(40.0, 2.0), "North-x", List.of(5.0, 1.0),
                             "West-x", List.of(35.0, 2.0))),
         Arguments.of("double", "field['Qty'] % 2", XSchema.DOUBLE,
                      Map.of("0", List.of(25.0, 2.0), "1", List.of(55.0, 3.0))),
         Arguments.of("integer", "field['Qty'] % 2", XSchema.INTEGER,
                      Map.of("0", List.of(25.0, 2.0), "1", List.of(55.0, 3.0))),
         Arguments.of("boolean", "field['Qty'] > 2", XSchema.BOOLEAN,
                      Map.of("false", List.of(30.0, 2.0), "true", List.of(50.0, 3.0))));
   }

   private static Object[][] calcFieldSales() {
      return percentPlain();
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("calcFieldGroupTypes")
   void aCalcFieldOfEveryReturnTypeAsTheGroupGivesTheSumsOfItsGroupsOnBothPaths(
      String name, String expression, String type, Map<String, List<Double>> expected)
      throws Exception
   {
      Scenario sc = new Scenario("calc field group " + name, calcFieldSales(), 3, false, l -> {
         l.setCellBinding(1, 0, group("CF_G"));
         l.setCellBinding(1, 1, summary("CF_T", "Sum"));
         l.setCellBinding(1, 2, summary("CF_T", "Count"));
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_G", expression, type));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
      });

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(sc, script);
         Map<String, List<Double>> actual = new LinkedHashMap<>();

         for(List<Object> r : rows.subList(1, rows.size())) {
            actual.put(groupKey(r.get(0)), List.of(numberOf(r.get(1)), numberOf(r.get(2))));
         }

         assertEquals(expected, actual, (script ? "script path: " : "quick path: ") + rows);
      }
   }

   /** A calc field as the only detail cell: one row per row of the table, in the table's order. */
   @ParameterizedTest(name = "{0}")
   @CsvSource({ "CF_R", "CF_Q", "CF_T" })
   void aCalcFieldAsADetailCellGivesTheRowsOfTheTableOnBothPaths(String field) throws Exception {
      Scenario sc = new Scenario("calc field detail " + field, calcFieldSales(), 1, false, l -> {
         TableCellBinding d = new TableCellBinding(CellBinding.BIND_COLUMN, field);
         d.setBType(CellBinding.DETAIL);
         d.setExpansion(TableCellBinding.EXPAND_V);
         l.setCellBinding(1, 0, d);
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_R", "field['Region']", XSchema.STRING));
         vs.addCalcField("D", detailCalc("CF_Q", "field['Qty']", XSchema.DOUBLE));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
      });
      Object[] expected = { "East", "West", "East", "North", "West" };

      if(field.equals("CF_Q")) {
         expected = new Object[] { 1.0, 2.0, 3.0, 4.0, 5.0 };
      }
      else if(field.equals("CF_T")) {
         expected = new Object[] { 10.0, 20.0, 30.0, 5.0, 15.0 };
      }

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(sc, script);
         String where = field + (script ? ", script path: " : ", quick path: ") + rows;
         assertEquals(6, rows.size(), where);

         for(int i = 0; i < 5; i++) {
            assertTrue(same(expected[i], rows.get(i + 1).get(0)), where);
         }
      }
   }

   /**
    * Three detail cells side by side: with the left cell as their group ("(default)") they give
    * one row per row of the table. A cell without a group (null, the default of a new binding) is
    * an independent list, so three of them give every combination.
    */
   @Test
   void detailCellsSideBySideGiveTheRowsOfTheTableWhenTheyShareTheLeftCellAsGroup()
      throws Exception
   {
      String[] cols = { "CF_R", "CF_Q", "CF_T" };
      Scenario sc = new Scenario("side by side detail cells", calcFieldSales(), 3, false, l -> {
         for(int c = 0; c < 3; c++) {
            TableCellBinding d = new TableCellBinding(CellBinding.BIND_COLUMN, cols[c]);
            d.setBType(CellBinding.DETAIL);
            d.setExpansion(TableCellBinding.EXPAND_V);
            d.setRowGroup(c == 0 ? null : TableCellBinding.DEFAULT_GROUP);
            l.setCellBinding(1, c, d);
         }
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_R", "field['Region']", XSchema.STRING));
         vs.addCalcField("D", detailCalc("CF_Q", "field['Qty']", XSchema.DOUBLE));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
      });
      String[] regions = { "East", "West", "East", "North", "West" };
      double[] totals = { 10.0, 20.0, 30.0, 5.0, 15.0 };

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(sc, script);
         String where = (script ? "script path: " : "quick path: ") + rows;
         assertEquals(6, rows.size(), where);

         for(int i = 0; i < 5; i++) {
            assertEquals(regions[i], rows.get(i + 1).get(0), where);
            assertEquals(i + 1.0, numberOf(rows.get(i + 1).get(1)), 1e-9, where);
            assertEquals(totals[i], numberOf(rows.get(i + 1).get(2)), 1e-9, where);
         }
      }
   }

   private static Scenario calcOfCalcScenario(String name) {
      Object[][] data = sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                              row("North", 4, 5.0), row("West", 5, 15.0));
      return new Scenario(name, data, 2, false, l -> {
         l.setCellBinding(1, 0, group("CF_R"));
         l.setCellBinding(1, 1, summary("CF_T2", "Sum"));
      }).setup((vs, calc) -> {
         vs.addCalcField("D", detailCalc("CF_R", "field['Region']", XSchema.STRING));
         vs.addCalcField("D", detailCalc("CF_T", "field['Total']", XSchema.DOUBLE));
         vs.addCalcField("D", detailCalc("CF_T2", "field['CF_T'] * 2", XSchema.DOUBLE));
      });
   }

   private static Scenario calcDateScenario(String name, int level) {
      return new Scenario(name, datedTypes(), intervalData(), 2, false, l -> {
         TableCellBinding g = group("CF_D");
         g.getOrderInfo(true).setInterval(1, level);
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("Total", "Sum"));
      }).setup((vs, calc) ->
         vs.addCalcField("D", detailCalc("CF_D", "field['When']", XSchema.DATE)));
   }

   private static String[] timestampTypes() {
      return new String[] { XSchema.TIME_INSTANT, XSchema.DOUBLE };
   }

   private static Object[] trow(String timestamp, Double total) {
      return new Object[] { timestamp == null ? null : Timestamp.valueOf(timestamp), total };
   }

   private static TableCellBinding timeSeriesGroup(int level) {
      TableCellBinding g = dateGroup(level, 1);
      g.setTimeSeries(true);
      return g;
   }

   /** A date group cell of the given level; interval 1 runs as a crosstab, a larger one does not. */
   private static TableCellBinding dateGroup(int level, int interval) {
      TableCellBinding g = group("When");
      g.getOrderInfo(true).setInterval(interval, level);
      return g;
   }

   // #82472: a column name holding a character that NamedCellRange or JavaScript reads must give the
   // same cells as a plain name, on the quick path and on the script path.
   static Stream<Arguments> specialNames() {
      String bs = "\\";
      return Stream.of(
         Arguments.of("a@b", "Total"), Arguments.of("who?", "Total"), Arguments.of("a;b", "Total"),
         Arguments.of("x=y;z", "Total"), Arguments.of("back" + bs + "slash", "Total"),
         Arguments.of("end" + bs, "Total"), Arguments.of("a^_^b", "Total"),
         Arguments.of("Region", "v a@b"), Arguments.of("Region", "v" + bs + "w"),
         Arguments.of("Region", "v^_^w"), Arguments.of("a,b", "Total"),
         Arguments.of("O'Brien", "Total"), Arguments.of("Region", "v a;b"),
         Arguments.of("Region", "Total"));
   }

   @ParameterizedTest(name = "group={0} measure={1}")
   @MethodSource("specialNames")
   void specialColumnNamesGiveTheSameCellsOnBothPaths(String group, String measure)
      throws Exception
   {
      Object[][] data = {
         { group, "Qty", measure }, { "East", 1, 30.0 }, { "East", 1, 10.0 },
         { "North", 1, 5.0 }, { "West", 1, 20.0 }, { "West", 1, 15.0 } };
      Scenario sc = new Scenario("special " + group + " / " + measure, data, 3, false, l -> {
         l.setCellBinding(1, 0, group(group));
         l.setCellBinding(1, 1, summary(measure, "Sum"));
         l.setCellBinding(1, 2, summary("Qty", "Sum"));
      }).expect((rows, path) -> {
         Map<String, List<Double>> m = new LinkedHashMap<>();

         for(int i = 1; i < rows.size(); i++) {
            List<Object> r = rows.get(i);
            assertNotNull(r.get(1), path + " sum of " + measure + " for " + r.get(0));
            m.put(String.valueOf(r.get(0)), List.of(((Number) r.get(1)).doubleValue(),
                                                    ((Number) r.get(2)).doubleValue()));
         }

         assertEquals(Map.of("East", List.of(40.0, 2.0),
                             "North", List.of(5.0, 1.0), "West", List.of(35.0, 2.0)),
                      m, path);
      });
      quickPathAndScriptPathGiveTheSameCells(sc);
   }

   private static Object[][] sales(Object[]... rows) {
      Object[][] data = new Object[rows.length + 1][];
      data[0] = header();
      System.arraycopy(rows, 0, data, 1, rows.length);
      return data;
   }

   private static Object[] row(Object region, Integer qty, Double total) {
      return new Object[] { region, qty, total };
   }

   // ---- Bug #82479: a percent summary of a row/column intersection that has no rows is blank on
   // the crosstab path; the script path divided the empty (null) sum, which JavaScript turns into
   // 0, and showed 0%. Row Group (4), Row GrandTotal (16), Col Group (8) and Col GrandTotal (32)
   // all go through the same expression, so each of them is checked, on both paths.

   /**
    * Region group (rows) x Cat group (EXPAND_H columns) with the Sum of Total as a percentage.
    * Rows East, North, West; columns x, y, z. East has no z, North has only z, so East/z, North/x
    * and North/y are empty intersections.
    */
   private static Scenario emptyIntersectionPercentScenario(String name, String formula,
                                                            Object[][] data)
   {
      return new Scenario(name, nestedTypes(), data, 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding s = summary("Total", formula);
         s.setColGroup("g2");
         l.setCellBinding(1, 1, s);
      });
   }

   /** East x 40 (two rows), East y 20, West x 5, West y 25, West z 15, North z 1. */
   private static Object[][] emptyIntersectionData() {
      return nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                    nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                    nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                    nrow("North", "z", 7, 1.0));
   }

   /** Asserts the 3x3 body (rows East, North, West; columns x, y, z) on both paths. */
   private void assertEmptyIntersectionPercent(String formula, Double[][] expected)
      throws Exception
   {
      Scenario sc = emptyIntersectionPercentScenario("percent " + formula, formula,
                                                     emptyIntersectionData());
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);

      for(List<List<Object>> rows : List.of(quick, script)) {
         String path = formula + (rows == quick ? ", quick path" : ", script path");
         assertEquals(4, rows.size(), path + ": " + rows);

         for(int r = 0; r < 3; r++) {
            for(int c = 0; c < 3; c++) {
               Object actual = rows.get(r + 1).get(c + 1);
               Double want = expected[r][c];
               String cell = path + " [" + (r + 1) + "," + (c + 1) + "]: " + rows;

               if(want == null) {
                  assertNull(actual, cell);
               }
               else {
                  assertNotNull(actual, cell);
                  assertEquals(want, ((Number) actual).doubleValue(), 1e-9, cell);
               }
            }
         }
      }

      List<String> diffs = diff(quick, script, 4, false);
      assertTrue(diffs.isEmpty(), formula + ": quick path vs script path\n  " +
                                  String.join("\n  ", diffs));
   }

   @Test
   void percentOfRowGroupIsBlankForAnEmptyIntersectionOnBothPaths() throws Exception {
      // the percent of the column's total: x 45, y 45, z 16
      assertEmptyIntersectionPercent("Sum<4>", new Double[][] {
         { 40.0 / 45, 20.0 / 45, null },
         { null, null, 1.0 / 16 },
         { 5.0 / 45, 25.0 / 45, 15.0 / 16 }
      });
   }

   @Test
   void percentOfRowGrandTotalIsBlankForAnEmptyIntersectionOnBothPaths() throws Exception {
      // with one row group the grand total of the rows is the column total: x 45, y 45, z 16
      assertEmptyIntersectionPercent("Sum<16>", new Double[][] {
         { 40.0 / 45, 20.0 / 45, null },
         { null, null, 1.0 / 16 },
         { 5.0 / 45, 25.0 / 45, 15.0 / 16 }
      });
   }

   @Test
   void percentOfColGroupIsBlankForAnEmptyIntersectionOnBothPaths() throws Exception {
      // the percent of the row's total: East 60, North 1, West 45
      assertEmptyIntersectionPercent("Sum<8>", new Double[][] {
         { 40.0 / 60, 20.0 / 60, null },
         { null, null, 1.0 },
         { 5.0 / 45, 25.0 / 45, 15.0 / 45 }
      });
   }

   @Test
   void percentOfColGrandTotalIsBlankForAnEmptyIntersectionOnBothPaths() throws Exception {
      assertEmptyIntersectionPercent("Sum<32>", new Double[][] {
         { 40.0 / 60, 20.0 / 60, null },
         { null, null, 1.0 },
         { 5.0 / 45, 25.0 / 45, 15.0 / 45 }
      });
   }

   /**
    * Positive control: an intersection that has rows whose Total sums to 0 is not empty, so it
    * stays 0% on both paths (the fix tests the empty sum, not the value 0). East/y has two rows
    * summing to 0; East/z and North/x are empty and blank.
    */
   @Test
   void percentOfAnIntersectionWithRowsSummingToZeroStaysZeroOnBothPaths() throws Exception {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 5.0),
                               nrow("East", "y", 3, -5.0), nrow("West", "x", 4, 30.0),
                               nrow("West", "y", 5, 20.0), nrow("North", "z", 6, 4.0));

      for(String formula : new String[] { "Sum<4>", "Sum<8>", "Sum<16>", "Sum<32>" }) {
         Scenario sc = emptyIntersectionPercentScenario("zero " + formula, formula, data);
         List<List<Object>> quick = run(sc, false);
         List<List<Object>> script = run(sc, true);

         // rows East, North, West; columns x, y, z
         for(List<List<Object>> rows : List.of(quick, script)) {
            String path = formula + (rows == quick ? " quick: " : " script: ") + rows;
            assertNotNull(rows.get(1).get(2), path);
            assertEquals(0.0, ((Number) rows.get(1).get(2)).doubleValue(), 1e-9, path);
            assertNull(rows.get(1).get(3), path);
            assertNull(rows.get(2).get(1), path);
         }

         List<String> diffs = diff(quick, script, 4, false);
         assertTrue(diffs.isEmpty(), formula + ": quick path vs script path\n  quick : " + quick +
                                     "\n  script: " + script);
      }
   }

   /**
    * Bug #82226: the percentage of a Count or Distinct Count of an empty intersection is blank on
    * both paths, like Sum&lt;n&gt; (Bug #82479). It was 0% on the script path, where the Count of no
    * rows was 0.
    */
   @ParameterizedTest
   @ValueSource(strings = { "Count<4>", "DistinctCount<4>", "Count<8>", "DistinctCount<8>" })
   void countPercentOfAnEmptyIntersectionIsBlankOnBothPaths(String formula) throws Exception {
      Scenario sc = emptyIntersectionPercentScenario("percent " + formula, formula,
                                                     emptyIntersectionData());
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);

      for(int[] cell : new int[][] { { 1, 3 }, { 2, 1 }, { 2, 2 } }) {
         assertNull(quick.get(cell[0]).get(cell[1]), "quick path: " + quick);
         assertNull(script.get(cell[0]).get(cell[1]), "script path: " + script);
      }

      assertEquals(List.of(), diff(quick, script, 4, false), "quick path against script path");
   }

   /**
    * Bug #82226 positive control: a row/column pair that has rows whose Total is null is not
    * empty, so its Count and Distinct Count (and their percentages) stay 0 on both paths; only a
    * pair with no rows is blank. North/x and North/y have rows with a null Total, East/z has none.
    */
   @ParameterizedTest
   @ValueSource(strings = { "Count", "DistinctCount", "Count<4>", "DistinctCount<8>" })
   void countOfAPairWhoseRowsHaveANullMeasureStaysZeroOnBothPaths(String formula)
      throws Exception
   {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                               nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                               nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                               nrow("North", "z", 7, 1.0), nrow("North", "x", 8, null),
                               nrow("North", "y", 9, null), nrow("North", "y", 10, null));
      Scenario sc = emptyIntersectionPercentScenario("null measure " + formula, formula, data);
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);

      for(List<List<Object>> rows : List.of(quick, script)) {
         String path = formula + (rows == quick ? " quick: " : " script: ") + rows;
         assertNull(rows.get(1).get(3), "East/z, " + path);
         assertTrue(same(0.0, rows.get(2).get(1)), "North/x, " + path);
         assertTrue(same(0.0, rows.get(2).get(2)), "North/y, " + path);
      }

      assertEquals(List.of(), diff(quick, script, 4, false), "quick path against script path");
   }

   /**
    * Bug #82226: with "fill blank with zero" on, the Count and Distinct Count of an empty
    * row/column pair (and their percentages) are 0 on both paths.
    */
   @ParameterizedTest
   @ValueSource(strings = { "Count", "DistinctCount", "Count<4>", "DistinctCount<8>" })
   void countOfAnEmptyPairIsZeroOnBothPathsWithFillBlankWithZero(String formula)
      throws Exception
   {
      Scenario sc = new Scenario("fill blank count " + formula, nestedTypes(), percentNested(), 4,
                                 true, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, cat);
         TableCellBinding cell = summary("Total", formula);
         cell.setRowGroup(GROUP_CELL);
         cell.setColGroup("g2");
         l.setCellBinding(1, 1, cell);
      });
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(List.of(), diff(quick, script, sc.cols, false), "quick path against script path");

      // rows East, North, West, columns x, y, z: East/z, North/x and North/y have no data
      for(List<List<Object>> rows : List.of(quick, script)) {
         assertTrue(same(0.0, rows.get(1).get(3)), "East/z: " + rows);
         assertTrue(same(0.0, rows.get(2).get(1)), "North/x: " + rows);
         assertTrue(same(0.0, rows.get(2).get(2)), "North/y: " + rows);
      }
   }

   static Stream<Scenario> scenarios() {
      Object[][] plain = sales(row("East", 1, 10.0), row("West", 2, 20.0), row("East", 3, 30.0),
                               row("North", 4, 5.0), row("West", 5, 15.0));
      Object[][] nulls = sales(row("East", 1, 10.0), row("East", null, null),
                               row("West", null, null), row("West", null, null),
                               row("North", 4, 5.0));
      Object[][] special = sales(row(null, 1, 1.0), row("", 2, 2.0), row("a,b", 3, 4.0),
                                 row("say \"hi\"", 4, 8.0), row("O'Brien", 5, 16.0),
                                 row("x]y", 6, 32.0), row("(p", 7, 64.0), row("a,b", 8, 128.0));
      // a group of Region with its Concat of Cat and the Concat of the whole table
      Consumer<TableLayout> concatLayout = l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Cat", "Concat"));
         TableCellBinding all = summary("Cat", "Concat");
         all.setRowGroup(null);
         l.setCellBinding(1, 2, all);
      };

      Object[][] ranked = sales(row("A", 1, 100.0), row("B", 1, 90.0), row("C", 1, 80.0),
                                row("D", 1, 70.0), row("E", 1, 60.0), row("A", 1, 1.0));

      Consumer<TableLayout> oneGroup = l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
         l.setCellBinding(1, 2, summary("Qty", "Count"));
         l.setCellBinding(1, 3, summary("Total", "Max"));
         l.setCellBinding(1, 4, summary("Total", "Min"));
         l.setCellBinding(1, 5, summary("Total", "Average"));
      };

      Object[][] nestedData = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                                     nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                                     nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                                     nrow("North", "z", 7, 1.0));

      Object[][] dates = dated(drow("2021-01-15", 10.0), drow("2021-02-20", 20.0),
                               drow("2021-02-25", 5.0), drow("2022-01-10", 7.0),
                               drow("2022-03-01", 4.0));
      Object[][] datesWithNull = dated(drow("2021-01-15", 10.0), drow("2021-02-20", 20.0),
                                       drow(null, 3.0), drow("2022-01-10", 7.0),
                                       drow(null, 6.0));
      Object[][] topData = nested(nrow("A", "x", 1, 100.0), nrow("A", "y", 1, 50.0),
                                  nrow("B", "x", 1, 90.0), nrow("B", "z", 1, 40.0),
                                  nrow("C", "x", 1, 80.0), nrow("C", "y", 1, 30.0),
                                  nrow("D", "z", 1, 20.0), nrow("E", "y", 1, 10.0));

      return Stream.concat(Stream.of(
         new Scenario("D1 date group, year", datedTypes(), dates, 2, false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.YEAR_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }),
         new Scenario("D2 date group, month", datedTypes(), dates, 2, false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.MONTH_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }),
         new Scenario("D3 date group, year, with null dates", datedTypes(), datesWithNull, 2,
                      false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.YEAR_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).knownDifference("the quick path labels the null date group with an empty string, " +
                            "the script path with null; both show blank, the sums agree",
                            "[1,0] quick=:String script=null"),
         new Scenario("D4 date group, every 2 years (not a crosstab)", datedTypes(), dates, 2,
                      false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.YEAR_DATE_GROUP, 2));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).fallsBack(),
         // Bug #50302: the same hour of different days was merged
         new Scenario("H1 hour group: the same hour of two days is two groups", timestampTypes(),
                      dated(trow("2021-01-01 02:10:00", 1.0), trow("2021-01-02 02:20:00", 2.0),
                            trow("2021-01-01 03:05:00", 4.0), trow("2021-01-01 02:50:00", 8.0)),
                      2, false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.HOUR_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).expect((rows, path) -> {
            // Jan 1 02:00 (1 + 8), Jan 2 02:00 (2) and Jan 1 03:00 (4): three groups
            assertEquals(4, rows.size(), path + ": " + rows);
            assertEquals(9.0, ((Number) rows.get(1).get(1)).doubleValue(),
                         path + ", Jan 1 02:00: " + rows);
         }),
         new Scenario("H2 hour of day (part): the same hour of two days is one group",
                      timestampTypes(),
                      dated(trow("2021-01-01 02:10:00", 1.0), trow("2021-01-02 02:20:00", 2.0),
                            trow("2021-01-01 03:05:00", 4.0), trow("2021-01-01 02:50:00", 8.0)),
                      2, false, l -> {
            l.setCellBinding(1, 0, dateGroup(XConstants.HOUR_OF_DAY_DATE_GROUP, 1));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).expect((rows, path) -> {
            // hour 2 (1 + 2 + 8) and hour 3 (4): two groups
            assertEquals(3, rows.size(), path + ": " + rows);
            assertEquals(11.0, ((Number) rows.get(1).get(1)).doubleValue(),
                         path + ", hour 2: " + rows);
         }),
         new Scenario("S1 time series by year with a missing year", datedTypes(),
                      dated(drow("2021-03-01", 10.0), drow("2023-03-01", 5.0),
                            drow("2021-09-01", 20.0)),
                      2, false, l -> {
            l.setCellBinding(1, 0, timeSeriesGroup(XConstants.YEAR_DATE_GROUP));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).expect((rows, path) ->
            // 2021, 2022 (no data) and 2023
            assertEquals(4, rows.size(), path + ": " + rows)),
         new Scenario("S2 time series by year with a null date", datedTypes(),
                      dated(drow("2021-03-01", 10.0), drow(null, 3.0), drow("2023-03-01", 5.0)),
                      2, false, l -> {
            l.setCellBinding(1, 0, timeSeriesGroup(XConstants.YEAR_DATE_GROUP));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).knownDifference("the quick path labels the null date group with an empty string, " +
                            "the script path with null; both show blank, the sums agree",
                            "[1,0] quick=:String script=null"),
         new Scenario("T1 outer group top 2 without Others, inner group", nestedTypes(), topData,
                      3, false, l -> {
            TableCellBinding outer = group("Region");
            outer.setTopN(topN(2, false));
            l.setCellBinding(1, 0, outer);
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 2, s);
         }),
         new Scenario("T2 outer group top 2 with Others (not a crosstab)", nestedTypes(),
                      topData, 3, false, l -> {
            TableCellBinding outer = group("Region");
            outer.setTopN(topN(2, true));
            l.setCellBinding(1, 0, outer);
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 2, s);
         }).fallsBack(),
         new Scenario("T3 inner group top 2 with Others", nestedTypes(), topData, 3, false,
                      l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            inner.setTopN(topN(2, true));
            l.setCellBinding(1, 1, inner);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 2, s);
         }),
         // detail calc fields as the group and the summary: the same cells as plain columns
         calcFieldScenario("CF1 group and summary are detail calc fields", "Sum"),
         // the second column of a two-column formula is a detail calc field no other cell uses
         // (Bug #82231): the temp crosstab must keep it
         calcFieldScenario("CF2 WeightedAverage, the weight is a calc field",
                           "WeightedAverage(CF_Q)").expect((rows, path) -> {
            Map<Object, Object> byRegion = new HashMap<>();
            rows.stream().skip(1).forEach(r -> byRegion.put(r.get(0), r.get(1)));
            assertEquals(25.0, ((Number) byRegion.get("East")).doubleValue(), 1e-9, path);
            assertEquals(115.0 / 7, ((Number) byRegion.get("West")).doubleValue(), 1e-9, path);
            assertEquals(5.0, ((Number) byRegion.get("North")).doubleValue(), 1e-9, path);
         }),
         calcFieldScenario("CF3 Covariance, the second column is a calc field",
                           "Covariance(CF_Q)"),
         calcFieldScenario("CF4 Correlation, the second column is a calc field",
                           "Correlation(CF_Q)"),
         calcFieldScenario("CF5 First, the second column is a calc field", "First(CF_Q)"),
         calcFieldScenario("CF6 Last, the second column is a calc field", "Last(CF_Q)"),
         // a detail calc field that reads another detail calc field
         calcOfCalcScenario("CF7 calc field reads another calc field"),
         // a date calc field as the group, by year and by month
         calcDateScenario("CF8 date calc field grouped by year", DateRangeRef.YEAR_INTERVAL),
         calcDateScenario("CF9 date calc field grouped by month", DateRangeRef.MONTH_INTERVAL),

         // the summary of each group next to a grand total (a summary of no group)
         new Scenario("GT1 grand total of the table, no Top N (control)", sales(
            row("A", 1, 100.0), row("B", 1, 90.0), row("C", 1, 80.0), row("D", 1, 70.0),
            row("E", 1, 60.0), row("A", 1, 1.0)), 3, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         }),
         new Scenario("GT2 grand total of the table, top 2 without Others", sales(
            row("A", 1, 100.0), row("B", 1, 90.0), row("C", 1, 80.0), row("D", 1, 70.0),
            row("E", 1, 60.0), row("A", 1, 1.0)), 3, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         }).expect((rows, path) -> {
            // Bug #82408: the grand total covers the shown groups (A 101 + B 90), not all data
            assertEquals(191.0, ((Number) rows.get(1).get(2)).doubleValue(), path + ": " + rows);
            assertEquals(191.0, ((Number) rows.get(2).get(2)).doubleValue(), path + ": " + rows);
         }),
         new Scenario("GT3 grand total of the table, top 2 with Others", sales(
            row("A", 1, 100.0), row("B", 1, 90.0), row("C", 1, 80.0), row("D", 1, 70.0),
            row("E", 1, 60.0), row("A", 1, 1.0)), 3, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, true));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         }).knownDifference("the script path labels it \"Others \" with a trailing space, " +
                            "on purpose; the grand total is 401 on both paths",
                            "[3,0] quick=Others:String script=Others :String"),
         // Bug #82408: a total that lacks the Top N group of its chain covers the shown groups
         new Scenario("GT4 grand total of five aggregates, top 2 without Others", sales(
            row("A", 1, 100.0), row("B", 2, 90.0), row("C", 3, 80.0), row("D", 4, 70.0),
            row("E", 5, 60.0), row("A", 1, 1.0)), 11, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            String[] formulas = { "Sum", "Count", "Median", "Average", "DistinctCount" };

            for(int i = 0; i < formulas.length; i++) {
               l.setCellBinding(1, 1 + i, summary(i == 1 ? "Qty" : "Total", formulas[i]));
               TableCellBinding all = summary(i == 1 ? "Qty" : "Total", formulas[i]);
               all.setRowGroup(null);
               l.setCellBinding(1, 6 + i, all);
            }
         }).expect((rows, path) -> {
            // the shown groups are A (two rows) and B: Sum 191, Count 3, Median 90, Average
            // 63.67, DistinctCount 3
            List<Object> r = rows.get(1);
            assertEquals(191.0, ((Number) r.get(6)).doubleValue(), path + ": " + rows);
            assertEquals(3, ((Number) r.get(7)).intValue(), path + ": " + rows);
            assertEquals(90.0, ((Number) r.get(8)).doubleValue(), path + ": " + rows);
            assertEquals(191.0 / 3, ((Number) r.get(9)).doubleValue(), 1e-9, path + ": " + rows);
            assertEquals(3, ((Number) r.get(10)).intValue(), path + ": " + rows);
         }),
         new Scenario("GT5 nested, outer top 2 without Others, grand total and outer total",
                      nestedTypes(), topData, 4, false, l -> {
            TableCellBinding outer = group("Region");
            outer.setTopN(topN(2, false));
            l.setCellBinding(1, 0, outer);
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            l.setCellBinding(1, 2, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 3, all);
         }).expect((rows, path) -> {
            // A 150 + B 130 shown, C, D and E are not
            assertEquals(280.0, ((Number) rows.get(1).get(3)).doubleValue(), path + ": " + rows);
            assertEquals(150.0, ((Number) rows.get(1).get(2)).doubleValue(), path + ": " + rows);
         }),
         new Scenario("GT6 row total of a table with a top 2 column group without Others",
                      nestedTypes(), topData, 4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
            cat.setCellName("g2");
            cat.setExpansion(TableCellBinding.EXPAND_H);
            cat.setTopN(topN(2, false));
            l.setCellBinding(0, 1, cat);
            TableCellBinding cell = summary("Total", "Sum");
            cell.setColGroup("g2");
            l.setCellBinding(1, 1, cell);
            // the row total: the row group only, no column group
            l.setCellBinding(1, 2, summary("Total", "Sum"));
            // the grand total: no group at all
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 3, all);
         }),
         new Scenario("GT7 two independent chains, the totals keep covering all data",
                      nestedTypes(), topData, 5, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding other = TableCellBinding.getGroupBinding("Cat");
            other.setCellName("g2");
            other.setTopN(topN(2, false));
            l.setCellBinding(1, 2, other);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 3, s);
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 4, all);
         }).fallsBack().expect((rows, path) -> {
            // not a crosstab: unchanged, the grand total is the whole table
            assertEquals(420.0, ((Number) rows.get(1).get(4)).doubleValue(), path + ": " + rows);
         }),
         new Scenario("GT8 nested, inner top 2 without Others, grand total and outer total",
                      nestedTypes(), topData, 4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            inner.setTopN(topN(2, false));
            l.setCellBinding(1, 1, inner);
            l.setCellBinding(1, 2, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 3, all);
         }),
         new Scenario("GT9 nested, outer top 2 with Others, grand total and outer total",
                      nestedTypes(), topData, 4, false, l -> {
            TableCellBinding outer = group("Region");
            outer.setTopN(topN(2, true));
            l.setCellBinding(1, 0, outer);
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            l.setCellBinding(1, 2, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum");
            all.setRowGroup(null);
            l.setCellBinding(1, 3, all);
         }).fallsBack().expect((rows, path) -> {
            assertEquals(420.0, ((Number) rows.get(1).get(3)).doubleValue(), path + ": " + rows);
         }),
         new Scenario("CC1 Concat with null values and an empty group, group and grand total",
                      nestedTypes(), nested(nrow("East", "a", 1, 1.0), nrow("East", null, 2, 2.0),
                                            nrow("East", "a", 3, 3.0), nrow("North", "c", 4, 4.0),
                                            nrow("West", null, 5, 5.0),
                                            nrow("West", null, 6, 6.0)),
                      3, false, concatLayout).nullIsEmpty().expect((rows, path) -> {
            // Bug #82460: no stray comma in the grand total
            assertEquals("a,a,c", rows.get(rows.size() - 1).get(2), path + ": " + rows);
            assertEquals("a,a", rows.get(1).get(1), path + ": " + rows);
         }),
         new Scenario("CC2 Concat grand total is in row order, not in group order",
                      nestedTypes(), nested(nrow("East", "10", 1, 1.0), nrow("West", "20", 2, 2.0),
                                            nrow("East", "30", 3, 3.0), nrow("North", "5", 4, 4.0),
                                            nrow("West", "15", 5, 5.0),
                                            nrow("East", "20", 6, 6.0)),
                      3, false, concatLayout).expect((rows, path) -> {
            assertEquals("10,20,30,5,15,20", rows.get(rows.size() - 1).get(2),
                         path + ": " + rows);
            assertEquals("10,30,20", rows.get(1).get(1), path + ": " + rows);
         }),
         new Scenario("CC3 Concat with top 2 and Others", nestedTypes(),
                      nested(nrow("A", "x", 1, 100.0), nrow("B", "y", 1, 90.0),
                             nrow("C", null, 1, 80.0), nrow("D", null, 1, 70.0),
                             nrow("E", "z", 1, 60.0)),
                      3, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, true));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Cat", "Concat"));
            TableCellBinding all = summary("Cat", "Concat");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         }).nullIsEmpty().knownDifference("the script path labels it \"Others \" with a " +
                            "trailing space, on purpose; Others is z on both paths",
                            "[3,0] quick=Others:String script=Others :String"),
         new Scenario("P2a nested groups, summary of the inner group", nestedTypes(), nestedData,
                      3, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 2, s);
         }),
         new Scenario("P2b nested groups, the outer total repeated on each inner row",
                      nestedTypes(), nestedData, 4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
            inner.setCellName("g2");
            inner.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, inner);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 2, s);
            l.setCellBinding(1, 3, summary("Total", "Sum"));
         }),
         new Scenario("P2c two parallel groups with different group counts", nestedTypes(),
                      nestedData, 4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding other = TableCellBinding.getGroupBinding("Cat");
            other.setCellName("g2");
            l.setCellBinding(1, 2, other);
            TableCellBinding s = summary("Total", "Sum");
            s.setRowGroup("g2");
            l.setCellBinding(1, 3, s);
         }).fallsBack(),
         parallelColumnGroups("P2d two parallel column groups, rows in data order", null),
         parallelColumnGroups("P2e two parallel column groups, top 2 rows",
                              g -> g.setTopN(topN(2, false))),
         parallelColumnGroups("P2f two parallel column groups, rows sorted by value",
                              g -> g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC)),
         parallelColumnGroups("P2g two parallel column groups, top 2 with Others",
                              g -> g.setTopN(topN(2, true))),
         parallelColumnGroups("P2h two parallel column groups, sparse: a region without a Cat " +
                              "or without a Qty, a null total", null, sparseParallelData()),
         parallelColumnGroups("P2i the same sparse data, top 2 rows",
                              g -> g.setTopN(topN(2, false)), sparseParallelData()),
         parallelColumnGroups("P2j the same sparse data, rows sorted by value",
                              g -> g.getOrderInfo(true).setOrder(XConstants.SORT_VALUE_DESC),
                              sparseParallelData()),
         // ---- a selection list on the source table of the Freehand table (the viewer applies it as a
         // condition on the table): the same rows on both paths
         selectionScenario("SEL1 select two of three groups of the group column", plainSales(), "Region",
                           new String[] { "East", "North" }, 2, (m) -> {
            assertEquals(Map.of("East", 40.0, "North", 5.0), m);
         }),
         selectionScenario("SEL2 select on another column (Qty is an integer)", plainSales(), "Qty",
                           new String[] { "1", "3", "4" }, 2, (m) -> {
            assertEquals(Map.of("East", 40.0, "North", 5.0), m);
         }),
         selectionScenario("SEL3 select a date value, the group column is a string", datedSales(),
                           "When", new String[] { "2021-01-15", "2021-02-20" }, 2, (m) -> {
            assertEquals(Map.of("East", 10.0, "West", 20.0), m);
         }),
         new Scenario("P10 horizontal expansion", nestedTypes(), nestedData, 4, false, l -> {
            TableCellBinding g = group("Region");
            g.setExpansion(TableCellBinding.EXPAND_H);
            l.setCellBinding(0, 1, g);
            l.setCellBinding(1, 1, summaryOfColumns("Total", "Sum"));
         }),
         new Scenario("P1 one group, five aggregates", plain, 6, false, oneGroup),
         new Scenario("P1b the same, fill blank with zero", plain, 6, true, oneGroup),
         new Scenario("P6 aggregates with null values", nulls, 6, false, oneGroup),
         new Scenario("P6b aggregates with null values, fill blank with zero", nulls, 6, true,
                      oneGroup).knownDifference("accepted in #81084: Max/Min of an all-null " +
                                                "group are 0 on the quick path, empty on the " +
                                                "script path",
                            "[3,3] quick=0.0:Double script=null",
                            "[3,4] quick=0.0:Double script=null"),
         new Scenario("P5 special group values", special, 2, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }),
         new Scenario("P3 top 2 without Others", ranked, 2, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, false));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }),
         new Scenario("P4 top 2 with Others", ranked, 2, false, l -> {
            TableCellBinding g = group("Region");
            g.setTopN(topN(2, true));
            l.setCellBinding(1, 0, g);
            l.setCellBinding(1, 1, summary("Total", "Sum"));
         }).knownDifference("the script path labels it \"Others \" with a trailing space, " +
                            "on purpose (LayoutTool: told apart from a named group)",
                            "[3,0] quick=Others:String script=Others :String"),
         new Scenario("P7 percent of the group total", plain, 3, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            l.setCellBinding(1, 2, summary("Total", "Sum<4>"));
         }),
         // ---- Bug #82480: the legacy percentage options 1 (of group) and 2 (of grand total) have
         // no direction; the quick path treated them as "by column" and gave 100% on rows
         new Scenario("L1 legacy percent 1 and 2, one group", plain, 4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            l.setCellBinding(1, 2, summary("Total", "Sum<1>"));
            l.setCellBinding(1, 3, summary("Total", "Sum<2>"));
         }).expect((r, path) -> {
            // East 40, North 5, West 35 of 80
            assertPercents(path, r, 2, 0.5, 0.0625, 0.4375);
            assertPercents(path, r, 3, 0.5, 0.0625, 0.4375);
         }),
         new Scenario("L2 legacy percent next to 4 and 16 (the same aggregates twice)", plain, 6,
                      false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum<1>"));
            l.setCellBinding(1, 2, summary("Total", "Sum<4>"));
            l.setCellBinding(1, 3, summary("Total", "Sum<2>"));
            l.setCellBinding(1, 4, summary("Total", "Sum<16>"));
            l.setCellBinding(1, 5, summary("Total", "Sum"));
         }).expect((r, path) -> {
            for(int c = 1; c <= 4; c++) {
               assertPercents(path, r, c, 0.5, 0.0625, 0.4375);
            }
         }),
         new Scenario("L3 legacy percent 1 next to 8 (by row and by column)", plain, 3, false,
                      l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum<1>"));
            l.setCellBinding(1, 2, summary("Total", "Sum<8>"));
         }).fallsBack(),
         new Scenario("L4 legacy percent, three nested row groups", nestedTypes(),
                      nested(nrow("East", "x", 1, 10.0), nrow("East", "x", 3, 30.0),
                             nrow("East", "y", 2, 20.0), nrow("West", "x", 4, 5.0),
                             nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                             nrow("North", "z", 7, 1.0), nrow("West", "z", 8, 0.0)),
                      8, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding g2 = TableCellBinding.getGroupBinding("Cat");
            g2.setCellName("g2");
            g2.setRowGroup(GROUP_CELL);
            l.setCellBinding(1, 1, g2);
            TableCellBinding g3 = TableCellBinding.getGroupBinding("Qty");
            g3.setCellName("g3");
            g3.setRowGroup("g2");
            l.setCellBinding(1, 2, g3);
            String[] formulas = { "Sum<1>", "Sum<2>", "Sum<1>", "Sum<2>", "Sum<1>" };
            String[] levels = { "g3", "g3", "g2", "g2", GROUP_CELL };

            for(int i = 0; i < formulas.length; i++) {
               TableCellBinding s = summary("Total", formulas[i]);
               s.setRowGroup(levels[i]);
               l.setCellBinding(1, 3 + i, s);
            }
         }).expect((r, path) -> {
            // East/x/1 = 10, East/x = 40, East = 60, all = 106
            assertEquals("East", r.get(1).get(0), path);
            assertEquals(1, ((Number) r.get(1).get(2)).intValue(), path);
            assertEquals(10.0 / 40, ((Number) r.get(1).get(3)).doubleValue(), 1e-9, path);
            assertEquals(10.0 / 106, ((Number) r.get(1).get(4)).doubleValue(), 1e-9, path);
            assertEquals(40.0 / 60, ((Number) r.get(1).get(5)).doubleValue(), 1e-9, path);
            assertEquals(40.0 / 106, ((Number) r.get(1).get(6)).doubleValue(), 1e-9, path);
            assertEquals(60.0 / 106, ((Number) r.get(1).get(7)).doubleValue(), 1e-9, path);
         }),
         columnsOnlyLegacyScenario("Sum<1>", 30.0),
         columnsOnlyLegacyScenario("Sum<2>", 49.0),
         new Scenario("L7 legacy percent 1 on a grand total cell outside any group", plain, 3,
                      false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            l.setCellBinding(1, 1, summary("Total", "Sum"));
            TableCellBinding all = summary("Total", "Sum<1>");
            all.setRowGroup(null);
            l.setCellBinding(1, 2, all);
         }).knownDifference("Bug #82480 follow-up, a separate defect: for a cell outside any group the " +
                            "crosstab gives the grand total share 1.0 for option 1 (it was null before the " +
                            "calc table read data[...] strictly, #9730), the script path gives the " +
                            "raw sum for option 1 and 1.0 for the others",
                            "[1,2] quick=1.0:Double script=80.0:Double",
                            "[2,2] quick=1.0:Double script=80.0:Double",
                            "[3,2] quick=1.0:Double script=80.0:Double"),
         new Scenario("L6 legacy percent, groups in rows and columns (script path)",
                      nestedTypes(),
                      nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 1, 20.0),
                             nrow("North", "z", 1, 10.0), nrow("West", "x", 1, 5.0),
                             nrow("West", "y", 1, 15.0), nrow("West", "z", 1, 20.0)),
                      4, false, l -> {
            l.setCellBinding(1, 0, group("Region"));
            TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
            cat.setCellName("g2");
            cat.setExpansion(TableCellBinding.EXPAND_H);
            cat.setRowGroup(TableCellBinding.DEFAULT_GROUP);
            l.setCellBinding(0, 1, cat);
            TableCellBinding s = summary("Total", "Sum<2>");
            s.setRowGroup(GROUP_CELL);
            s.setColGroup("g2");
            l.setCellBinding(1, 1, s);
         }).fallsBack().expect((r, path) -> {
            // East/x = 10 of the grand total 80
            assertEquals(10.0 / 80, ((Number) r.get(1).get(1)).doubleValue(), 1e-9, path);
         })
      ), Stream.concat(functionScenarios(), percentScenarios()));
   }

   // ---- the aggregate functions of the summary cell, one scenario per function. Each has a
   // group cell (East, North, West) and a summary cell of the group next to a summary of no
   // group (the grand total of the table). The expected values are computed by hand from the
   // rows below, not taken from either path:
   //   East: Qty 1, 3, 2   Total 10, 30, 20   Label a, b, a
   //   West: Qty 2, 5      Total 20, 15       Label b, b
   //   North: Qty 4        Total 5            Label c
   // The null variant: East has Qty 1, 2, 3 with Total 10, null, 30 and Label a, null, a; West
   // has two rows without any value.

   /** An expected value that is not checked: the cell is pinned by a known difference. */
   private static final Object SKIP = new Object();

   private static final String[] FUNCTION_TYPES =
      { XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE, XSchema.STRING };

   private static Object[][] functionData(boolean nulls) {
      if(nulls) {
         return new Object[][] {
            { "Region", "Qty", "Total", "Label" },
            { "East", 1, 10.0, "a" }, { "East", 2, null, null }, { "East", 3, 30.0, "a" },
            { "West", null, null, null }, { "West", null, null, null },
            { "North", 4, 5.0, "c" } };
      }

      return new Object[][] {
         { "Region", "Qty", "Total", "Label" },
         { "East", 1, 10.0, "a" }, { "East", 3, 30.0, "b" }, { "East", 2, 20.0, "a" },
         { "West", 2, 20.0, "b" }, { "West", 5, 15.0, "b" },
         { "North", 4, 5.0, "c" } };
   }

   /**
    * @param expected the value of East, North, West, and of the grand total
    */
   private static Scenario functionScenario(String column, String formula, boolean nulls,
                                            Object... expected)
   {
      return new Scenario((nulls ? "F-null " : "F ") + column + " " + formula, FUNCTION_TYPES,
                          functionData(nulls), 3, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary(column, formula));
         TableCellBinding all = summary(column, formula);
         all.setRowGroup(null);
         l.setCellBinding(1, 2, all);
      }).expect((rows, path) -> {
         // header row, then East, North, West (ascending)
         String[] names = { "East", "North", "West" };

         for(int i = 0; i < 3; i++) {
            assertEquals(names[i], rows.get(i + 1).get(0), path);

            if(expected[i] != SKIP) {
               assertTrue(same(expected[i], rows.get(i + 1).get(1)),
                          path + " " + names[i] + ": expected " + show(expected[i]) +
                          " but was " + show(rows.get(i + 1).get(1)));
            }
         }

         if(expected[3] != SKIP) {
            assertTrue(same(expected[3], rows.get(1).get(2)),
                       path + " grand total: expected " + show(expected[3]) + " but was " +
                       show(rows.get(1).get(2)));
         }
      });
   }

   // ---- the script functions in a formula cell (G19). A formula cell next to a group cell runs
   // with data = the rows of its group, so sum(data['Total']) is the sum of the group. The
   // functions are covered by CalcTableScopeTest on arrays; these check the wiring in a table:
   // the arguments the formula cell hands them, the group rows, and the value that comes back.
   // The expected values are the same as the summary cells above, computed by hand from the rows
   // of functionData.

   /**
    * The formula cell of the group, in the order East, North, West; the rows of functionData.
    * A plain data['Col'] is the column of the whole table; the range of the group is
    * data['Col@Region:$g1'], where $g1 is the group cell.
    */
   private static Scenario formulaScenario(String formula, boolean nulls, Object... expected) {
      String script = formula.replaceAll("data\\['(\\w+)'\\]", "data['$1@Region:\\$g1']");
      Scenario sc = new Scenario((nulls ? "formula-null " : "formula ") + formula, FUNCTION_TYPES,
                                 functionData(nulls), 2, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cell = new TableCellBinding(CellBinding.BIND_FORMULA, script);
         l.setCellBinding(1, 1, cell);
      }).fallsBack().expect((rows, path) -> {
         String[] names = { "East", "North", "West" };
         assertEquals(4, rows.size(), path + ": " + rows);

         for(int i = 0; i < 3; i++) {
            assertEquals(names[i], rows.get(i + 1).get(0), path);
            assertTrue(same(expected[i], rows.get(i + 1).get(1)),
                       path + " " + names[i] + ": expected " + show(expected[i]) + " but was " +
                       show(rows.get(i + 1).get(1)));
         }
      });

      return sc;
   }

   static Stream<Scenario> formulaScenarios() {
      return Stream.of(
         // the functions of the summary cell, now written as a script
         formulaScenario("sum(data['Total'])", false, 60.0, 5.0, 35.0),
         formulaScenario("average(data['Total'])", false, 20.0, 5.0, 17.5),
         formulaScenario("count(data['Total'])", false, 3.0, 1.0, 2.0),
         formulaScenario("countDistinct(data['Label'])", false, 2.0, 1.0, 1.0),
         formulaScenario("max(data['Total'])", false, 30.0, 5.0, 20.0),
         formulaScenario("min(data['Total'])", false, 10.0, 5.0, 15.0),
         formulaScenario("product(data['Total'])", false, 6000.0, 5.0, 300.0),
         formulaScenario("variance(data['Total'])", false, 100.0, 0.0, 12.5),
         formulaScenario("standardDeviation(data['Total'])", false, 10.0, 0.0, Math.sqrt(12.5)),
         formulaScenario("populationVariance(data['Total'])", false, 200.0 / 3, 0.0, 6.25),
         formulaScenario("populationStandardDeviation(data['Total'])", false,
                         Math.sqrt(200.0 / 3), 0.0, 2.5),
         formulaScenario("median(data['Total'])", false, 20.0, 5.0, 17.5),
         // the array comes first, then N, as in the global functions (tableLens, n, column); a
         // single value has no second largest
         formulaScenario("nthLargest(data['Total'], 2)", false, 20.0, null, 15.0),
         formulaScenario("nthSmallest(data['Total'], 2)", false, 20.0, null, 20.0),
         formulaScenario("nthMostFrequent(data['Label'], 1)", false, "a", "c", "b"),
         formulaScenario("mode(data['Label'])", false, "a", "c", "b"),
         // two columns: the second column is the second array
         formulaScenario("correlation(data['Total'], data['Qty'])", false, 1.0, null, -1.0),
         formulaScenario("covariance(data['Total'], data['Qty'])", false, 20.0 / 3, 0.0, -3.75),
         formulaScenario("weightedAverage(data['Total'], data['Qty'])", false, 140.0 / 6, 5.0,
                         115.0 / 7),
         formulaScenario("first(data['Total'], data['Qty'])", false, 10.0, 5.0, 20.0),
         formulaScenario("last(data['Total'], data['Qty'])", false, 30.0, 5.0, 15.0),
         // a condition on the rows of the group
         formulaScenario("sum(data['Total@Region:$g1?Qty > 1'])", false, 50.0, 5.0, 35.0),
         formulaScenario("count(data['Total@Region:$g1?Qty > 2'])", false, 1.0, 1.0, 1.0),
         // control flow and arithmetic around the functions
         formulaScenario("sum(data['Total']) > 30 ? 'big' : 'small'", false, "big", "small",
                         "big"),
         formulaScenario("sum(data['Total']) / count(data['Total'])", false, 20.0, 5.0, 17.5),
         formulaScenario("(function() { var s = 0; for(var i = 0; i < data['Total'].length; i++)" +
                         " { s += data['Total'][i]; } return s; })()", false, 60.0, 5.0, 35.0),
         // West has no value at all, East has one null row
         formulaScenario("sum(data['Total'])", true, 40.0, 5.0, null),
         formulaScenario("count(data['Total'])", true, 2.0, 1.0, 0.0),
         formulaScenario("average(data['Total'])", true, 20.0, 5.0, null),
         formulaScenario("max(data['Total'])", true, 30.0, 5.0, null),
         formulaScenario("median(data['Total'])", true, 20.0, 5.0, null));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("formulaScenarios")
   void aFormulaCellCallsTheScriptFunctionsOnTheRowsOfItsGroup(Scenario sc) throws Exception {
      List<List<Object>> rows = run(sc, true);
      sc.expect.accept(rows, "script path");
   }

   /**
    * pthPercentile, nthLargest and nthSmallest take a cell range, "[row,col]:[row,col]", of the
    * table itself (they do not take the array of data['Col']): the sums of East, North and West
    * are 60, 5 and 35, in the rows 1 to 3 of column 1.
    */
   @ParameterizedTest(name = "{0}")
   @CsvSource({ "'nthLargest(2, \"[1,1]:[3,1]\")', 35.0",
                "'nthLargest(1, \"[1,1]:[3,1]\")', 60.0",
                "'nthSmallest(2, \"[1,1]:[3,1]\")', 35.0",
                "'nthSmallest(1, \"[1,1]:[3,1]\")', 5.0",
                "'pthPercentile(50, \"[1,1]:[3,1]\")', 35.0",
                "'median(\"[1,1]:[3,1]\")', 35.0",
                "'sum(\"[1,1]:[3,1]\")', 100.0",
                "'max(\"[1,1]:[3,1]\")', 60.0" })
   void aFormulaCellSummarizesACellRangeOfTheTable(String formula, double expected)
      throws Exception
   {
      Scenario sc = new Scenario("cell range " + formula, FUNCTION_TYPES, functionData(false), 3,
                                 false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         l.setCellBinding(1, 1, summary("Total", "Sum"));
         l.setCellBinding(1, 2, new TableCellBinding(CellBinding.BIND_FORMULA, formula));
      });
      List<List<Object>> rows = run(sc, true);
      assertEquals(4, rows.size(), rows.toString());

      for(int i = 1; i < rows.size(); i++) {
         assertTrue(same(expected, rows.get(i).get(2)),
                    formula + ", row " + i + ": expected " + expected + " but was " +
                    show(rows.get(i).get(2)));
      }
   }

   /**
    * Two nested groups (Region, then Cat) with the summary of the inner group and the summary of
    * the outer group on each inner row. The outer summary of a function that is not additive
    * (median, distinct count, deviation) is computed from the rows of the Region, not from the
    * inner results. The rows are East/x, East/y, North/z, West/x, West/y, West/z:
    *   East: x = Total 10, 30   y = 20      North: z = 1      West: x = 5   y = 25   z = 15
    * @param inner the inner summary of the six rows
    * @param outer the outer summary of East, North, West
    */
   private static Scenario nestedFunctionScenario(String formula, Object[] inner, Object[] outer) {
      Object[][] data = nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 2, 20.0),
                               nrow("East", "x", 3, 30.0), nrow("West", "x", 4, 5.0),
                               nrow("West", "z", 5, 15.0), nrow("West", "y", 6, 25.0),
                               nrow("North", "z", 7, 1.0));
      int[] regionOfRow = { 0, 0, 1, 2, 2, 2 };
      return new Scenario("F-nested Total " + formula, nestedTypes(), data, 4, false, l -> {
         l.setCellBinding(1, 0, group("Region"));
         TableCellBinding cat = TableCellBinding.getGroupBinding("Cat");
         cat.setCellName("g2");
         cat.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, cat);
         TableCellBinding in = summary("Total", formula);
         in.setRowGroup("g2");
         l.setCellBinding(1, 2, in);
         l.setCellBinding(1, 3, summary("Total", formula));
      }).expect((rows, path) -> {
         assertEquals(7, rows.size(), path + ": the rows are the header and six inner groups");

         for(int i = 0; i < 6; i++) {
            List<Object> row = rows.get(i + 1);
            assertTrue(same(inner[i], row.get(2)),
                       path + " " + row.get(0) + "/" + row.get(1) + " inner: expected " +
                       show(inner[i]) + " but was " + show(row.get(2)));
            assertTrue(same(outer[regionOfRow[i]], row.get(3)),
                       path + " " + row.get(0) + "/" + row.get(1) + " outer: expected " +
                       show(outer[regionOfRow[i]]) + " but was " + show(row.get(3)));
         }
      });
   }

   static Stream<Scenario> functionScenarios() {
      return Stream.of(
         functionScenario("Total", "Sum", false, 60.0, 5.0, 35.0, 100.0),
         functionScenario("Total", "Count", false, 3.0, 1.0, 2.0, 6.0),
         functionScenario("Total", "Average", false, 20.0, 5.0, 17.5, 100.0 / 6),
         functionScenario("Total", "Product", false, 6000.0, 5.0, 300.0, 9000000.0),
         // sample statistics (divide by n - 1); a group of one row gives 0, as the crosstab does
         // all rows: the sum of the squared deviations of Total from its mean is 1150/3
         functionScenario("Total", "Variance", false, 100.0, 0.0, 12.5, 1150.0 / 15),
         functionScenario("Total", "StandardDeviation", false, 10.0, 0.0, Math.sqrt(12.5),
                          Math.sqrt(1150.0 / 15)),
         functionScenario("Total", "PopulationVariance", false, 200.0 / 3, 0.0, 6.25,
                          1150.0 / 18),
         functionScenario("Total", "PopulationStandardDeviation", false, Math.sqrt(200.0 / 3),
                          0.0, 2.5, Math.sqrt(1150.0 / 18)),
         functionScenario("Total", "Median", false, 20.0, 5.0, 17.5, 17.5),
         // the second largest / smallest value counts duplicates (20, 20)
         functionScenario("Total", "NthLargest(2)", false, 20.0, null, 15.0, 20.0),
         functionScenario("Total", "NthSmallest(2)", false, 20.0, null, 20.0, 10.0),
         functionScenario("Total", "DistinctCount", false, 3.0, 1.0, 2.0, 5.0),
         // the second column is the order: the Total of the lowest / highest Qty
         functionScenario("Total", "First(Qty)", false, 10.0, 5.0, 20.0, 10.0),
         functionScenario("Total", "Last(Qty)", false, 30.0, 5.0, 15.0, 15.0),
         // all rows: sum of the products of the deviations -25/3, of Qty 65/6, of Total 1150/3
         functionScenario("Total", "Correlation(Qty)", false, 1.0, null, -1.0,
                          (-25.0 / 3) / Math.sqrt(65.0 / 6 * 1150.0 / 3)),
         // population covariance (the variance above divides by n - 1)
         functionScenario("Total", "Covariance(Qty)", false, 20.0 / 3, 0.0, -3.75, -25.0 / 18),
         functionScenario("Total", "WeightedAverage(Qty)", false, 140.0 / 6, 5.0, 115.0 / 7,
                          275.0 / 17),
         functionScenario("Label", "Mode", false, "a", "c", "b", "b"),
         functionScenario("Label", "Count", false, 3.0, 1.0, 2.0, 6.0),
         functionScenario("Label", "DistinctCount", false, 2.0, 1.0, 1.0, 3.0),
         functionScenario("Label", "Max", false, "b", "c", "b", "c"),
         functionScenario("Label", "Min", false, "a", "c", "b", "a"),
         functionScenario("Label", "First(Qty)", false, "a", "c", "b", "a"),
         functionScenario("Label", "Last(Qty)", false, "b", "c", "b", "b"),
         // a Sum or an Average of a string column has no value, on both paths
         functionScenario("Label", "Sum", false, null, null, null, null),
         functionScenario("Label", "Average", false, null, null, null, null),

         // nulls: West has no value at all, East has one null row
         functionScenario("Total", "Sum", true, 40.0, 5.0, null, 45.0),
         functionScenario("Total", "Count", true, 2.0, 1.0, 0.0, 3.0),
         functionScenario("Total", "Average", true, 20.0, 5.0, null, 15.0),
         functionScenario("Total", "Product", true, 300.0, 5.0, null, 1500.0),
         functionScenario("Total", "Variance", true, 200.0, 0.0, null, 175.0),
         functionScenario("Total", "PopulationVariance", true, 100.0, 0.0, null,
                          350.0 / 3),
         functionScenario("Total", "Median", true, 20.0, 5.0, null, 10.0),
         functionScenario("Total", "NthLargest(2)", true, 10.0, null, null, 10.0),
         functionScenario("Total", "NthSmallest(2)", true, 30.0, null, null, 10.0),
         functionScenario("Total", "DistinctCount", true, 2.0, 1.0, 0.0, 3.0),
         // the null Total row (Qty 2) is skipped, not the last row of East by Qty
         functionScenario("Total", "First(Qty)", true, 10.0, 5.0, null, 10.0),
         functionScenario("Total", "Last(Qty)", true, 30.0, 5.0, null, 5.0),
         functionScenario("Total", "WeightedAverage(Qty)", true, 25.0, 5.0, null, 15.0),
         functionScenario("Total", "Covariance(Qty)", true, 10.0, 0.0, null, 0.0),
         functionScenario("Label", "Mode", true, "a", "c", null, "a"),
         functionScenario("Label", "Count", true, 2.0, 1.0, 0.0, 3.0),
         functionScenario("Label", "DistinctCount", true, 1.0, 1.0, 0.0, 2.0),
         functionScenario("Label", "Max", true, "a", "c", null, "c"),

         nestedFunctionScenario("Median", new Object[] { 20.0, 20.0, 1.0, 5.0, 25.0, 15.0 },
                                new Object[] { 20.0, 1.0, 15.0 }),
         nestedFunctionScenario("DistinctCount", new Object[] { 2.0, 1.0, 1.0, 1.0, 1.0, 1.0 },
                                new Object[] { 3.0, 1.0, 3.0 }),
         nestedFunctionScenario("StandardDeviation",
                                new Object[] { Math.sqrt(200), 0.0, 0.0, 0.0, 0.0, 0.0 },
                                new Object[] { 10.0, 0.0, 10.0 }),
         nestedFunctionScenario("Product", new Object[] { 300.0, 20.0, 1.0, 5.0, 25.0, 15.0 },
                                new Object[] { 6000.0, 1.0, 1875.0 }),
         nestedFunctionScenario("NthLargest(2)",
                                new Object[] { 10.0, null, null, null, null, null },
                                new Object[] { 20.0, null, 15.0 }),

         // Concat (Bug #82460, fixed): the grand total is in row order on both paths and has no
         // comma for a group without values; an empty group is "" on the quick path, null on the
         // script path
         functionScenario("Total", "Concat", false, "10.0,30.0,20.0", "5.0", "20.0,15.0", SKIP),
         functionScenario("Label", "Concat", true, "a,a", "c", SKIP, SKIP).nullIsEmpty()
      );
   }

   /** Region and Cat expanded horizontally, one percent cell: East/x = 10 of the divisor. */
   private static Scenario columnsOnlyLegacyScenario(String formula, double divisor) {
      return new Scenario("L5 legacy percent " + formula + ", groups in columns only",
                          nestedTypes(),
                          nested(nrow("East", "x", 1, 10.0), nrow("East", "y", 1, 20.0),
                                 nrow("North", "z", 1, 1.0), nrow("West", "x", 1, 5.0),
                                 nrow("West", "y", 1, 6.0), nrow("West", "z", 1, 7.0)),
                          7, false, l -> {
         l.insertRow(0);
         TableCellBinding g = group("Region");
         g.setExpansion(TableCellBinding.EXPAND_H);
         l.setCellBinding(0, 1, g);
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setExpansion(TableCellBinding.EXPAND_H);
         inner.setColGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summaryOfColumns("Total", formula);
         s.setColGroup("g2");
         l.setCellBinding(2, 1, s);
      }).expect((r, path) -> {
         assertEquals(10.0 / divisor, ((Number) r.get(2).get(1)).doubleValue(), 1e-9, path);
         assertEquals(20.0 / divisor, ((Number) r.get(2).get(2)).doubleValue(), 1e-9, path);
      });
   }

   /** The values of a percentage column in the order of the groups, one row per group. */
   private static void assertPercents(String path, List<List<Object>> rows, int col,
                                      double... expected)
   {
      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i], ((Number) rows.get(i + 1).get(col)).doubleValue(), 1e-9,
                      path + ", column " + col + ", group row " + (i + 1));
      }
   }

   /**
    * Bug #82584: the groups of a Long column with values above Integer.MAX_VALUE must each
    * show their own sum on both paths.
    */
   @ParameterizedTest(name = "long groups from {0}")
   @ValueSource(longs = { 10L, 2147483645L, 2147483648L, 5000000000L })
   void aLongGroupColumnGivesTheSumOfEachGroupOnBothPaths(long base) throws Exception {
      double[] sums = { 10, 30, 20, 5, 15, 25 };
      Object[][] data = new Object[13][];
      data[0] = new Object[] { "G", "V" };

      for(int i = 0; i < 6; i++) {
         data[1 + 2 * i] = new Object[] { base + i, sums[i] / 2 };
         data[2 + 2 * i] = new Object[] { base + i, sums[i] / 2 };
      }

      Scenario sc = new Scenario("long", new String[] { XSchema.LONG, XSchema.DOUBLE }, data, 2,
                                 false, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "G"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "V"));
         l.setCellBinding(1, 0, group("G"));
         l.setCellBinding(1, 1, summary("V", "Sum"));
      });

      for(boolean script : new boolean[] { false, true }) {
         List<List<Object>> rows = run(sc, script);
         Map<String, Double> actual = new TreeMap<>();

         for(int r = 1; r < rows.size(); r++) {
            actual.put(String.valueOf(rows.get(r).get(0)),
                       ((Number) rows.get(r).get(1)).doubleValue());
         }

         Map<String, Double> expected = new TreeMap<>();

         for(int i = 0; i < 6; i++) {
            expected.put(String.valueOf(base + i), sums[i]);
         }

         assertEquals(expected, actual, (script ? "script" : "quick") + " path");
      }
   }

   /**
    * Bug #82617: Long group values above 2^53 that differ by 1 round to the same double. Each
    * group must still show its own sum on both paths, in a formula cell over the rows of the
    * group, and in a calc-cell reference by group value.
    */
   @Test
   void longGroupsAbove2Pow53ThatDifferBy1StayApartOnBothPaths() throws Exception {
      Object[][] data = {
         { "G", "V" },
         { 9007199254740992L, 1.0 }, { 9007199254740993L, 2.0 }, { 9007199254740994L, 4.0 } };
      double[] sums = { 1, 2, 4 };
      // the group and its summary only: the quick path stays available
      Scenario plain = new Scenario("long 2^53", new String[] { XSchema.LONG, XSchema.DOUBLE },
                                    data, 2, false, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "G"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "V"));
         l.setCellBinding(1, 0, group("G"));
         l.setCellBinding(1, 1, summary("V", "Sum"));
      });

      for(boolean script : new boolean[] { false, true }) {
         String path = script ? "script path" : "quick path";
         List<List<Object>> rows = run(plain, script);
         assertEquals(4, rows.size(), path + " " + rows);

         for(int i = 0; i < 3; i++) {
            List<Object> row = rows.get(i + 1);
            assertEquals(String.valueOf(9007199254740992L + i), String.valueOf(row.get(0)), path);
            assertEquals(sums[i], ((Number) row.get(1)).doubleValue(), path + " " + rows);
         }
      }

      // a formula over the rows of the group, and a reference to the summary by group value
      Scenario refs = new Scenario("long 2^53 refs",
                                   new String[] { XSchema.LONG, XSchema.DOUBLE }, data, 4, false,
                                   l -> {
         l.setCellBinding(1, 0, group("G"));
         TableCellBinding s = summary("V", "Sum");
         s.setCellName("s1");
         l.setCellBinding(1, 1, s);
         l.setCellBinding(1, 2, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum(data['V@G:$g1'])"));
         l.setCellBinding(1, 3, new TableCellBinding(CellBinding.BIND_FORMULA,
                                                     "sum($s1['g1:9007199254740993'])"));
      });
      List<List<Object>> rows = run(refs, true);
      assertEquals(4, rows.size(), rows.toString());

      for(int i = 0; i < 3; i++) {
         List<Object> row = rows.get(i + 1);
         assertEquals(String.valueOf(9007199254740992L + i), String.valueOf(row.get(0)));
         assertEquals(sums[i], ((Number) row.get(1)).doubleValue(), "summary " + rows);
         assertEquals(sums[i], ((Number) row.get(2)).doubleValue(), "formula " + rows);
         assertEquals(2.0, ((Number) row.get(3)).doubleValue(), "reference " + rows);
      }
   }

   /**
    * Bug #82585: the script engine returns a Character as a String, so the Top N group cells of
    * the script path (inGroups, inArray) never matched the Character group values. Both paths
    * must show the same groups and values for every aggregate, with and without Others.
    */
   @ParameterizedTest(name = "character group {0} others={1}")
   @MethodSource("characterGroupCases")
   void aCharacterGroupWithTopNAgreesOnBothPaths(String formula, boolean others) throws Exception {
      Scenario sc = characterScenario(formula, others);
      List<List<Object>> quick = run(sc, false);
      List<List<Object>> script = run(sc, true);
      assertEquals(normalizeOthers(quick), normalizeOthers(script), formula);
      // the two shown groups carry a value, not blank
      assertNotNull(script.get(1).get(1), formula);
      assertNotNull(script.get(2).get(1), formula);

      if(formula.equals("Sum")) {
         Map<String, Double> groups = new LinkedHashMap<>();
         groups(script).forEach((k, d) -> groups.put(k.trim(), d));
         Map<String, Double> expected = new LinkedHashMap<>();
         expected.put("b", 30.0);
         expected.put("f", 25.0);

         if(others) {
            expected.put("Others", 57.0);
         }

         assertEquals(expected, groups, "script path");
      }
   }

   /**
    * Bug #82781: the Long twin of the character case, on values from 2^53 up. The top groups
    * (2^53+1, 2^53+5) cannot be held by a double. inGroups and inArray get the row value as a
    * script function argument; it must arrive exact, and no condition may fail on the conversion.
    */
   @ParameterizedTest(name = "long group {0} others={1}")
   @MethodSource("characterGroupCases")
   void aLongGroupAbove2Pow53WithTopNAgreesOnBothPaths(String formula, boolean others)
      throws Exception
   {
      long base = 9_007_199_254_740_992L;
      Scenario sc = topNScenario("long 2^53 " + formula, XSchema.LONG, i -> base + i,
                                 formula, others);
      ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
         org.slf4j.LoggerFactory.getLogger(
            inetsoft.report.script.formula.FormulaEvaluator.class);
      ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
         new ch.qos.logback.core.read.ListAppender<>();
      appender.start();
      logger.addAppender(appender);
      List<List<Object>> quick;
      List<List<Object>> script;

      try {
         quick = run(sc, false);
         script = run(sc, true);
      }
      finally {
         logger.detachAppender(appender);
         appender.stop();
      }

      assertEquals(normalizeOthers(quick), normalizeOthers(script), formula);
      assertEquals(List.of(), appender.list.stream()
         .map(e -> e.getFormattedMessage() + " " + (e.getThrowableProxy() == null ? "" :
            e.getThrowableProxy().getMessage()))
         .filter(m -> m.contains("lossy"))
         .toList(), "conversion errors");

      if(formula.equals("Sum")) {
         Map<String, Double> groups = new LinkedHashMap<>();
         groups(script).forEach((k, d) -> groups.put(k.trim(), d));
         Map<String, Double> expected = new LinkedHashMap<>();
         expected.put(String.valueOf(base + 1), 30.0);
         expected.put(String.valueOf(base + 5), 25.0);

         if(others) {
            expected.put("Others", 57.0);
         }

         assertEquals(expected, groups, "script path");
      }
   }

   static Stream<Arguments> characterGroupCases() {
      List<Arguments> list = new ArrayList<>();

      for(String formula : new String[] { "Sum", "Count", "Average", "Max" }) {
         list.add(Arguments.of(formula, false));
         list.add(Arguments.of(formula, true));
      }

      return list.stream();
   }

   private static Scenario characterScenario(String formula, boolean others) {
      return topNScenario("character " + formula, XSchema.CHAR, i -> (char) ('a' + i), formula,
                          others);
   }

   /** Six groups with a Top 2 on the group, b and f on top, and a row without a group. */
   private static Scenario topNScenario(String name, String type, IntFunction<Object> value,
                                        String formula, boolean others)
   {
      double[] sums = { 10, 30, 20, 5, 15, 25 };
      int[] counts = { 1, 4, 2, 1, 1, 3 };
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "G", "V" });

      for(int i = 0; i < 6; i++) {
         for(int j = 0; j < counts[i]; j++) {
            rows.add(new Object[] { value.apply(i), sums[i] / counts[i] });
         }
      }

      rows.add(new Object[] { null, 7.0 });
      return new Scenario(name, new String[] { type, XSchema.DOUBLE },
                          rows.toArray(new Object[0][]), 2, false, l -> {
         l.setCellBinding(0, 0, new TableCellBinding(CellBinding.BIND_TEXT, "G"));
         l.setCellBinding(0, 1, new TableCellBinding(CellBinding.BIND_TEXT, "V"));
         TableCellBinding g = group("G");
         g.setTopN(topN(2, others));
         l.setCellBinding(1, 0, g);
         l.setCellBinding(1, 1, summary("V", formula));
      });
   }

   /** The cells as text; the script path labels the rest "Others " with a trailing space. */
   private static List<List<String>> normalizeOthers(List<List<Object>> rows) {
      List<List<String>> res = new ArrayList<>();

      for(List<Object> row : rows) {
         List<String> cells = new ArrayList<>();

         for(int c = 0; c < row.size(); c++) {
            Object o = row.get(c);
            cells.add(o == null ? null : o instanceof Number n && c > 0 ?
               String.valueOf(n.doubleValue()) : o.toString().trim());
         }

         res.add(cells);
      }

      return res;
   }

   /** Bug #82585: a Character outer group with Top N and a nested group agrees on both paths. */
   @ParameterizedTest(name = "character outer group top 2 others={0}")
   @ValueSource(booleans = { false, true })
   void aCharacterOuterGroupWithTopNAndAnInnerGroupAgreesOnBothPaths(boolean others)
      throws Exception
   {
      Object[][] data = nested(nrow("A", "x", 1, 100.0), nrow("A", "y", 1, 50.0),
                               nrow("B", "x", 1, 90.0), nrow("B", "z", 1, 40.0),
                               nrow("C", "x", 1, 80.0), nrow("C", "y", 1, 30.0),
                               nrow("D", "z", 1, 20.0), nrow("E", "y", 1, 10.0));

      for(int i = 1; i < data.length; i++) {
         data[i][0] = ((String) data[i][0]).charAt(0);
      }

      Scenario sc = new Scenario("character outer top 2", new String[] {
         XSchema.CHAR, XSchema.STRING, XSchema.INTEGER, XSchema.DOUBLE }, data, 3, false, l -> {
         TableCellBinding outer = group("Region");
         outer.setTopN(topN(2, others));
         l.setCellBinding(1, 0, outer);
         TableCellBinding inner = TableCellBinding.getGroupBinding("Cat");
         inner.setCellName("g2");
         inner.setRowGroup(GROUP_CELL);
         l.setCellBinding(1, 1, inner);
         TableCellBinding s = summary("Total", "Sum");
         s.setRowGroup("g2");
         l.setCellBinding(1, 2, s);
      });

      List<List<Object>> script = run(sc, true);
      assertEquals(normalizeOthers(run(sc, false)), normalizeOthers(script));
      assertFalse(script.stream().skip(1).anyMatch(r -> r.get(2) == null), "blank sums");
   }

   static final class Scenario {
      Scenario(String name, Object[][] data, int cols, boolean fillBlank,
               Consumer<TableLayout> layout)
      {
         this(name, types(), data, cols, fillBlank, layout);
      }

      Scenario(String name, String[] types, Object[][] data, int cols, boolean fillBlank,
               Consumer<TableLayout> layout)
      {
         this.name = name;
         this.data = data;
         this.cols = cols;
         this.fillBlank = fillBlank;
         this.layout = layout;
         this.types = types;
      }

      @Override
      public String toString() {
         return name;
      }

      /** Prepares the viewsheet and the calc table before it runs, e.g. adds calc fields. */
      Scenario setup(BiConsumer<Viewsheet, CalcTableVSAssembly> setup) {
         this.setup = setup;
         return this;
      }

      /** The quick path throws today; the reason is a bug number. */
      Scenario knownQuickFailure(String reason) {
         this.knownQuickFailure = reason;
         return this;
      }

      /** Hand computed checks of the rows, run on both paths; the second argument names the path. */
      Scenario expect(BiConsumer<List<List<Object>>, String> expect) {
         this.expect = expect;
         return this;
      }

      /**
       * An empty group is null on the script path and "" on the quick path (an empty Concat is
       * "" in the crosstab); both show blank, so the comparison treats them as equal.
       */
      Scenario nullIsEmpty() {
         this.nullIsEmpty = true;
         return this;
      }

      /** A selection list on this column of the table, with these values selected. */
      Scenario selection(String column, String... values) {
         this.selectColumn = column;
         this.selectValues = values;
         return this;
      }

      /** The layout is split into this many temp crosstabs on the quick path. */
      Scenario tempCrosstabs(int n) {
         this.tempCrosstabs = n;
         return this;
      }

      /** The layout is not run as temp crosstabs, so both runs use the script path. */
      Scenario fallsBack() {
         this.fallsBack = true;
         return this;
      }

      /**
       * The two paths differ today; the reason is a bug number or an accepted decision. The
       * differing cells are pinned too, so the scenario also fails when another cell changes.
       */
      Scenario knownDifference(String reason, String... diffs) {
         this.knownDifference = reason;
         this.knownDiffs = List.of(diffs);
         return this;
      }

      final String name;
      boolean fallsBack;
      String selectColumn;
      String[] selectValues;
      int tempCrosstabs;
      boolean nullIsEmpty;
      String knownDifference;
      List<String> knownDiffs;
      String knownQuickFailure;
      BiConsumer<Viewsheet, CalcTableVSAssembly> setup;
      BiConsumer<List<List<Object>>, String> expect;
      int fuzzSort;
      String fuzzFormula;
      String fuzzMeasure;
      final Object[][] data;
      final int cols;
      final boolean fillBlank;
      final Consumer<TableLayout> layout;
      final String[] types;
   }

   private static final String GROUP_CELL = "g1";
   private final List<String> boundTables =
      Collections.synchronizedList(new ArrayList<>());
   private ViewsheetSandbox box;
}
