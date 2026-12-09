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
package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.DateCondition;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.util.XUtil;
import inetsoft.util.Tool;
import inetsoft.web.wiz.model.WorksheetTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests for {@link WorksheetTableService#buildConditionList}.
 *
 * <p>The bug: a {@code preAggregateCondition} that references a column NOT in the table's
 * {@link ColumnSelection} caused {@code appendConditionItem} to return early (the field resolved to
 * {@code null}) WITHOUT appending a {@code ConditionItem} — but the {@link inetsoft.uql.JunctionOperator}
 * for that item had already been appended by {@code buildConditionList}. The resulting
 * {@link ConditionList} violated its required item/operator alternation (a junction landed at an even
 * index), surfacing downstream as
 * {@code "class inetsoft.uql.JunctionOperator cannot be cast to class inetsoft.uql.ConditionItem"}.
 * With a single condition the same early-return silently DROPPED the filter (no error, wrong results).
 *
 * <p>The fix makes an unresolvable condition field fail loud with a clear, field-named error, so a
 * malformed {@code ConditionList} can never be built and a dropped filter is never silent.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetTableServiceConditionTest {
   private static final ObjectMapper MAPPER = new ObjectMapper();

   private static WorksheetTableService service() {
      // buildConditionList and its callees use only their parameters, never instance state,
      // so null dependencies are safe here.
      return new WorksheetTableService(null, null, null, null, null, null, null, null, null);
   }

   private static ColumnSelection columns(String... names) {
      ColumnSelection cs = new ColumnSelection();

      for(String n : names) {
         cs.addAttribute(new ColumnRef(new AttributeRef(null, n)));
      }

      return cs;
   }

   private static WorksheetTable request(String json) throws Exception {
      return MAPPER.readValue(json, WorksheetTable.class);
   }

   @Test
   void compoundConditionWithUnresolvedFieldFailsLoud() throws Exception {
      // Two leaves joined by "and"; the FIRST references a column not in the selection.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "deleted", "operation": "EQUAL_TO", "values": [{ "type": "VALUE", "value": 0 }] },
             { "field": "sales_stage", "operation": "EQUAL_TO", "junction": "and",
               "values": [{ "type": "VALUE", "value": "Closed Won" }] }
           ]
         }
         """);

      // 'deleted' is intentionally NOT selected; 'sales_stage' is.
      ColumnSelection cs = columns("sales_stage");

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
         service().buildConditionList(cs, req.getPreAggregateCondition(), new Worksheet(), false));
      assertTrue(ex.getMessage().contains("deleted"),
                 "error should name the unresolved column, got: " + ex.getMessage());
   }

   @Test
   void singleConditionWithUnresolvedFieldFailsLoud() throws Exception {
      // Previously silently dropped (no error, filter ignored) — must now fail loud.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "deleted", "operation": "EQUAL_TO", "values": [{ "type": "VALUE", "value": 0 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("sales_stage");

      assertThrows(IllegalArgumentException.class, () ->
         service().buildConditionList(cs, req.getPreAggregateCondition(), new Worksheet(), false));
   }

   @Test
   void compoundConditionWithResolvedFieldsBuildsAlternatingList() throws Exception {
      // Both columns selected → a well-formed alternating list: Condition, Junction, Condition.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "deleted", "operation": "EQUAL_TO", "values": [{ "type": "VALUE", "value": 0 }] },
             { "field": "sales_stage", "operation": "EQUAL_TO", "junction": "and",
               "values": [{ "type": "VALUE", "value": "Closed Won" }] }
           ]
         }
         """);

      ColumnSelection cs = columns("deleted", "sales_stage");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false);

      assertEquals(3, list.getSize(), "two leaves joined by a junction => 3 list elements");
      assertTrue(list.isConditionItem(0), "index 0 must be a ConditionItem");
      assertTrue(list.isJunctionOperator(1), "index 1 must be a JunctionOperator");
      assertTrue(list.isConditionItem(2), "index 2 must be a ConditionItem");
   }

   // ── equal=true expansion nesting. Regression for a silent-wrong-result bug: a >=/<= condition
   // expands to "(> OR =)", and that internal OR used to be emitted at the SAME level as the
   // surrounding AND junctions. XConditionGroup evaluates a flat ConditionList by level, so the OR
   // re-associated with its neighbours and silently rewrote the logic — e.g.
   // "seq=1 AND date>=lo AND date<hi" collapsed to "(seq=1 AND date>lo) OR (date=lo AND date<hi)",
   // dropping the date<hi bound and returning out-of-range rows with no error. The fix nests the
   // expanded pair one level deeper so it forms a self-contained group. ──

   @Test
   void equalExpansionNestsDeeperThanSurroundingJunctions() throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "seq", "operation": "EQUAL_TO", "values": [{ "type": "VALUE", "value": 1 }] },
             { "field": "d", "operation": "GREATER_THAN", "equal": true, "junction": "and",
               "values": [{ "type": "VALUE", "value": "2025-10-01" }] },
             { "field": "d", "operation": "LESS_THAN", "junction": "and",
               "values": [{ "type": "VALUE", "value": "2026-01-01" }] }
           ]
         }
         """);

      ColumnSelection cs = columns("seq", "d");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false);

      // seq=1 AND (d>lo OR d=lo) AND d<hi  →  7 elements.
      assertEquals(7, list.getSize(), "3 leaves, with the middle >= expanded to (> OR =), => 7 elements");
      assertTrue(list.isConditionItem(0), "0: seq condition");
      assertTrue(list.isJunctionOperator(1), "1: AND before the date-range");
      assertTrue(list.isConditionItem(2), "2: d > lo");
      assertTrue(list.isJunctionOperator(3), "3: the equal-expansion OR");
      assertTrue(list.isConditionItem(4), "4: d = lo");
      assertTrue(list.isJunctionOperator(5), "5: AND before the upper bound");
      assertTrue(list.isConditionItem(6), "6: d < hi");

      int expansionOrLevel = list.getItem(3).getLevel();
      int andBeforeRange = list.getItem(1).getLevel();
      int andBeforeUpper = list.getItem(5).getLevel();

      // The expansion OR must bind TIGHTER (deeper level) than the surrounding ANDs — otherwise it
      // leaks out and re-associates the neighbouring conditions (the bug).
      assertTrue(expansionOrLevel > andBeforeRange && expansionOrLevel > andBeforeUpper,
                 "the equal-expansion OR (level " + expansionOrLevel + ") must nest deeper than the " +
                 "surrounding AND junctions (levels " + andBeforeRange + ", " + andBeforeUpper + ")");
      // The two expanded ConditionItems sit at the same deeper level as their OR.
      assertEquals(expansionOrLevel, list.getItem(2).getLevel(), "d>lo at the expansion level");
      assertEquals(expansionOrLevel, list.getItem(4).getLevel(), "d=lo at the expansion level");
   }

   @Test
   void standaloneEqualExpansionStillBuildsOrPair() throws Exception {
      // A lone >= must still expand to "(> OR =)" (size 3, uniform level) — no regression for the
      // common single-condition case.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "amount", "operation": "GREATER_THAN", "equal": true,
               "values": [{ "type": "VALUE", "value": 100 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("amount");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false);

      assertEquals(3, list.getSize(), "lone >= expands to Condition, OR, Condition");
      assertTrue(list.isConditionItem(0));
      assertTrue(list.isJunctionOperator(1));
      assertTrue(list.isConditionItem(2));
      assertEquals(list.getItem(0).getLevel(), list.getItem(2).getLevel(),
                   "both expanded items share one uniform level (evaluates as a plain >=)");
   }

   // ── FIELD operand (compare a column against another column, e.g. amount > stage_avg). Regression
   // for the silent match-all bug: the FIELD arm used to wrap the bare column name in a JAVASCRIPT
   // ExpressionValue (an undefined JS identifier), so the operand evaluated to nothing and the filter
   // matched ALL rows. It must resolve to the referenced column's DataRef instead. ──

   @Test
   void fieldOperandResolvesToDataRefNotExpressionValue() throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "amount", "operation": "GREATER_THAN",
               "values": [{ "type": "FIELD", "value": "stage_avg" }] }
           ]
         }
         """);

      ColumnSelection cs = columns("amount", "stage_avg");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false);

      Condition cond = list.getConditionItem(0).getCondition();
      assertEquals(1, cond.getValueCount(), "FIELD operand => exactly one operand value");

      Object operand = cond.getValue(0);
      assertFalse(operand instanceof ExpressionValue,
                  "FIELD operand must NOT be a JS ExpressionValue (the bug)");
      assertTrue(operand instanceof DataRef,
                 "FIELD operand must be a DataRef, got: " + operand.getClass().getName());
      assertEquals("stage_avg", ((DataRef) operand).getName(),
                   "resolved DataRef must be the referenced column");
   }

   @Test
   void fieldOperandUnknownColumnFailsLoud() throws Exception {
      // An unresolvable FIELD column must throw (naming it), not silently drop to a no-op operand.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "amount", "operation": "GREATER_THAN",
               "values": [{ "type": "FIELD", "value": "nonexistent_col" }] }
           ]
         }
         """);

      ColumnSelection cs = columns("amount", "stage_avg");

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
         service().buildConditionList(cs, req.getPreAggregateCondition(), new Worksheet(), false));
      assertTrue(ex.getMessage().contains("nonexistent_col"),
                 "error should name the unresolved FIELD column, got: " + ex.getMessage());
   }

   // ── dateGroupLevel on a condition. Regression for the silent match-all bug: a condition's
   // dateGroupLevel wraps the column in a DateRangeRef but — unlike the working GROUP BY path in
   // applyAggregateInfo — never registered the synthetic column into the table's private
   // ColumnSelection. An unregistered column that fails to SQL-merge falls back to StyleBI's
   // in-memory evaluation, which can't resolve it and defaults to matching every row. The fix
   // threads the private ColumnSelection down so the synthetic column gets registered exactly
   // like applyAggregateInfo's GROUP BY wrap does. ──

   @Test
   void conditionWithIntervalDateGroupLevelRegistersSyntheticColumn() throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "order_date", "operation": "EQUAL_TO", "dateGroupLevel": "year",
               "values": [{ "type": "VALUE", "value": 2025 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("order_date");
      ColumnSelection privateCs = columns("order_date");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false, privateCs);

      String expectedName = DateRangeRef.getName(
         "order_date", inetsoft.web.wiz.service.WizDateLevelUtil.getDateGroupLevel("year"));

      DataRef conditionRef = list.getConditionItem(0).getAttribute();
      assertEquals(expectedName, conditionRef.getName(),
                   "condition must reference the date-grouped synthetic column");

      DataRef registered = privateCs.getAttribute(expectedName);
      assertNotNull(registered,
                     "synthetic date-group column must be registered into the private " +
                     "ColumnSelection so the query engine can resolve it");
      assertTrue(registered instanceof ColumnRef && !((ColumnRef) registered).isVisible(),
                 "synthetic date-group column must be a hidden helper, not an output column");
   }

   @Test
   void conditionWithPartDateGroupLevelRegistersSyntheticColumn() throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "order_date", "operation": "LESS_THAN", "dateGroupLevel": "month of year",
               "values": [{ "type": "VALUE", "value": 5 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("order_date");
      ColumnSelection privateCs = columns("order_date");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false, privateCs);

      String expectedName = DateRangeRef.getName(
         "order_date", inetsoft.web.wiz.service.WizDateLevelUtil.getDateGroupLevel("month of year"));

      DataRef conditionRef = list.getConditionItem(0).getAttribute();
      assertEquals(expectedName, conditionRef.getName(),
                   "condition must reference the date-grouped synthetic column");

      DataRef registered = privateCs.getAttribute(expectedName);
      assertNotNull(registered,
                     "Part-type dateGroupLevel synthetic column must also be registered — this " +
                     "is the case that previously silently matched every row");
   }

   @Test
   void rankingConditionWithPartDateGroupLevelRegistersSyntheticColumn() throws Exception {
      // Mirrors conditionWithPartDateGroupLevelRegistersSyntheticColumn but through
      // buildRankingConditionList (TOP_N), the ranking-condition path appendRankingConditionItem
      // also had to thread privateCs through.
      WorksheetTable req = request("""
         {
           "rankingCondition": [
             { "field": "order_date", "operation": "TOP_N", "dateGroupLevel": "month of year",
               "values": [{ "type": "VALUE", "value": 3 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("order_date");
      ColumnSelection privateCs = columns("order_date");

      ConditionList list = service().buildRankingConditionList(
         cs, req.getRankingCondition(), privateCs);

      String expectedName = DateRangeRef.getName(
         "order_date", inetsoft.web.wiz.service.WizDateLevelUtil.getDateGroupLevel("month of year"));

      DataRef conditionRef = list.getConditionItem(0).getAttribute();
      assertEquals(expectedName, conditionRef.getName(),
                   "ranking condition must reference the date-grouped synthetic column");

      DataRef registered = privateCs.getAttribute(expectedName);
      assertNotNull(registered,
                     "ranking condition's Part-type dateGroupLevel synthetic column must also " +
                     "be registered into the private ColumnSelection");
   }

   @Test
   void rankingConditionOnAnUnresolvableFieldIsRefusedNamingTheField() throws Exception {
      WorksheetTable req = request("""
         {
           "rankingCondition": [
             { "field": "NO_SUCH", "operation": "TOP_N",
               "values": [{ "type": "VALUE", "value": 3 }] }
           ]
         }
         """);
      ColumnSelection cs = columns("order_date");

      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> service().buildRankingConditionList(cs, req.getRankingCondition(), cs));

      assertTrue(e.getMessage().contains("rankingCondition"), e.getMessage());
      assertTrue(e.getMessage().contains("\"NO_SUCH\""), e.getMessage());
   }

   @Test
   void rankingConditionMissingFieldOrOperationIsRefused() throws Exception {
      WorksheetTable noOp = request("""
         { "rankingCondition": [ { "field": "order_date" } ] }
         """);
      WorksheetTable noField = request("""
         { "rankingCondition": [ { "operation": "TOP_N" } ] }
         """);
      ColumnSelection cs = columns("order_date");

      assertThrows(IllegalArgumentException.class,
         () -> service().buildRankingConditionList(cs, noOp.getRankingCondition(), cs));
      assertThrows(IllegalArgumentException.class,
         () -> service().buildRankingConditionList(cs, noField.getRankingCondition(), cs));
   }

   @Test
   void conditionDateGroupLevelReusesRegisteredColumnAcrossLeaves() throws Exception {
      // Two leaves on the same field + level must not create two private-selection entries.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "order_date", "operation": "GREATER_THAN", "dateGroupLevel": "year",
               "values": [{ "type": "VALUE", "value": 2020 }] },
             { "field": "order_date", "operation": "LESS_THAN", "dateGroupLevel": "year",
               "junction": "and",
               "values": [{ "type": "VALUE", "value": 2026 }] }
           ]
         }
         """);

      ColumnSelection cs = columns("order_date");
      ColumnSelection privateCs = columns("order_date");
      int before = privateCs.getAttributeCount();

      service().buildConditionList(cs, req.getPreAggregateCondition(), new Worksheet(), false, privateCs);

      assertEquals(before + 1, privateCs.getAttributeCount(),
                   "the same synthetic date-group column must be reused, not duplicated");
   }

   @Test
   void conditionWithoutDateGroupLevelLeavesPrivateSelectionUntouched() throws Exception {
      // No dateGroupLevel => no synthetic column, and a null privateCs (as existing callers pass)
      // must remain safe.
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "sales_stage", "operation": "EQUAL_TO",
               "values": [{ "type": "VALUE", "value": "Closed Won" }] }
           ]
         }
         """);

      ColumnSelection cs = columns("sales_stage");

      ConditionList list = service().buildConditionList(
         cs, req.getPreAggregateCondition(), new Worksheet(), false, null);

      assertEquals("sales_stage", list.getConditionItem(0).getAttribute().getName());
   }

   // ── DATE_IN named range (#83612). A label such as "Last year" stored as a plain string is
   // turned into the current instant by Condition.parseConditionValue on every XML read, so every
   // label read back as the same moment. The label must be stored as a DateCondition instead.

   private static ConditionList dateInList(String label, boolean negated) throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "order_date", "operation": "DATE_IN", "dateGroupLevel": "day",
               "negated": %s,
               "values": [{ "type": "VALUE", "value": "%s" }] }
           ]
         }
         """.formatted(negated, label));

      return service().buildConditionList(
         columns("order_date"), req.getPreAggregateCondition(), new Worksheet(), false,
         columns("order_date"));
   }

   private static ConditionList xmlRoundTrip(ConditionList list) throws Exception {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      list.writeXML(pw);
      pw.flush();
      ConditionList copy = new ConditionList();
      copy.parseXML(Tool.parseXML(new ByteArrayInputStream(
         sw.toString().getBytes(StandardCharsets.UTF_8))).getDocumentElement());
      return copy;
   }

   /** The year range the query engine filters on once the date condition is made SQL-mergeable. */
   private static int[] queryYears(ConditionList list) {
      XUtil.convertDateCondition(list, new VariableTable());
      Condition between = (Condition) list.getConditionItem(0).getXCondition();
      ZoneId zone = ZoneId.systemDefault();

      return new int[] {
         ((Date) between.getValue(0)).toInstant().atZone(zone).getYear(),
         ((Date) between.getValue(1)).toInstant().atZone(zone).getYear() };
   }

   @Test
   void dateInLabelIsStoredAsDateConditionNotAString() throws Exception {
      XCondition last = dateInList("Last year", false).getConditionItem(0).getXCondition();
      XCondition current = dateInList("This year", false).getConditionItem(0).getXCondition();

      assertInstanceOf(DateCondition.class, last);
      assertInstanceOf(DateCondition.class, current);
      assertEquals(XCondition.DATE_IN, last.getOperation());
      assertEquals("Last year", ((DateCondition) last).getName());
      assertEquals("This year", ((DateCondition) current).getName());
   }

   @Test
   void dateInLabelKeepsItsRelativeMeaningAfterXmlRoundTrip() throws Exception {
      int thisYear = LocalDate.now().getYear();

      ConditionList last = xmlRoundTrip(dateInList("Last year", false));
      ConditionList current = xmlRoundTrip(dateInList("This year", false));

      assertInstanceOf(DateCondition.class, last.getConditionItem(0).getXCondition());
      assertArrayEquals(new int[] { thisYear - 1, thisYear - 1 }, queryYears(last));
      assertArrayEquals(new int[] { thisYear, thisYear }, queryYears(current));
   }

   @Test
   void dateInLabelMatchesCaseInsensitively() throws Exception {
      XCondition resolved = dateInList("last YEAR", false).getConditionItem(0).getXCondition();

      assertEquals("Last year", ((DateCondition) resolved).getName());
   }

   @Test
   void dateInLabelKeepsNegation() throws Exception {
      assertTrue(dateInList("Last year", true).getConditionItem(0).getXCondition().isNegated());
      assertFalse(dateInList("Last year", false).getConditionItem(0).getXCondition().isNegated());
   }

   @Test
   void dateInUnknownLabelFailsLoudNamingTheField() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> dateInList("Sometime ago", false));

      assertTrue(ex.getMessage().contains("order_date"), ex.getMessage());
      assertTrue(ex.getMessage().contains("Sometime ago"), ex.getMessage());
   }

   @Test
   void dateInWithTwoValuesFailsLoudInsteadOfDroppingOne() throws Exception {
      WorksheetTable req = request("""
         {
           "preAggregateCondition": [
             { "field": "order_date", "operation": "DATE_IN",
               "values": [{ "type": "VALUE", "value": "Last year" },
                          { "type": "VALUE", "value": "This year" }] }
           ]
         }
         """);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
         service().buildConditionList(
            columns("order_date"), req.getPreAggregateCondition(), new Worksheet(), false, null));

      assertTrue(ex.getMessage().contains("order_date"), ex.getMessage());
      assertTrue(ex.getMessage().contains("exactly one"), ex.getMessage());
   }

   // -- Bug #83512 (#9484) tests, kept: a built-in label must become the built-in DateCondition. The
   // two behaviors below changed on purpose when #83612 merged with it: an unknown label now fails
   // loud naming the field (it used to be left as a raw string, which reads back as "now"), and a
   // DATE_IN with a count of labels other than one is rejected (the first used to win, the rest
   // were ignored). --

   @Test
   void dateInBuiltInLabelBecomesTheBuiltInDateCondition() throws Exception {
      ConditionList list = dateInList("This year", false);

      assertEquals(1, list.getSize());
      assertTrue(list.getConditionItem(0).getXCondition() instanceof DateCondition,
                 "a built-in label must be a DateCondition, not a raw string value");
      assertEquals("This year",
                   ((DateCondition) list.getConditionItem(0).getXCondition()).getName());
   }

   @Test
   void dateInBuiltInLabelMatchesCaseInsensitively() throws Exception {
      ConditionList list = dateInList("last 12 months", false);

      assertTrue(list.getConditionItem(0).getXCondition() instanceof DateCondition);
   }

   @Test
   void dateInBuiltInLabelIgnoresSurroundingWhitespace() throws Exception {
      ConditionList list = dateInList("  Last year ", false);

      assertEquals("Last year",
                   ((DateCondition) list.getConditionItem(0).getXCondition()).getName());
   }

   @Test
   void dateInUnknownLabelFailsLoudInsteadOfBeingLeftAsAString() {
      // #9484 asserted the unknown label was merely "not replaced"; a raw string value reads back
      // as the current time, so the label is refused instead.
      assertThrows(IllegalArgumentException.class, () -> dateInList("Not a range", false));
   }
}
