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
package inetsoft.web.wiz.worksheet;

import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XValueNode;
import inetsoft.web.wiz.pairing.TestWorksheets;
import inetsoft.web.wiz.pairing.WizAgentTestSupport;
import inetsoft.web.wiz.worksheet.model.WorksheetModel;
import inetsoft.web.wiz.worksheet.model.WorksheetPropertiesModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.MockedStatic;

import java.awt.Point;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@WizAgentTestSupport
class WorksheetReadServiceTest {

   @Test
   void readsColumnsAggregatesConditionsSort() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "a", "b");
      TestWorksheets.withGroupSumAndSort(t, "a", "b");
      ws.addAssembly(t);

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);

      assertFalse(m.tables().isEmpty());
      WorksheetModel.TableModel tm = m.tables().get(0);
      assertEquals("T", tm.name());
      assertTrue(tm.columns().stream().anyMatch(c -> "a".equals(c.name())));
      assertNotNull(tm.aggregates());
      assertEquals(1, tm.aggregates().groups().size());
      assertEquals("a", tm.aggregates().groups().get(0).field());
      assertNull(tm.aggregates().groups().get(0).dateLevel());
      assertEquals(1, tm.aggregates().aggregates().size());
      assertFalse(tm.sorts().isEmpty());
   }

   @Test
   void readsDateGroupLevelOnGroupedColumn() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "orderDate", "total");
      ((ColumnRef) t.getColumnSelection(false).getAttribute("orderDate"))
         .setDataType(inetsoft.uql.schema.XSchema.DATE);
      ws.addAssembly(t);

      // Round-trip through the actual production mutator (not a hand-built GroupRef)
      // so this exercises the real shape applyAggregateInfo produces for a dateLevel
      // group - a GroupRef wrapping ColumnRef(DateRangeRef(...)), not a plain ColumnRef
      // with only setDateGroup() called - which is what WorksheetReadService's
      // field-extraction branch actually has to unwrap.
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("orderDate", "QUARTER")),
         List.of(new WorksheetMutationSupport.AggregateSpec("total", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.GroupModel group = m.tables().get(0).aggregates().groups().get(0);
      assertEquals("orderDate", group.field());
      assertEquals("QUARTER", group.dateLevel());
      assertFalse(group.timeSeries());
   }

   // Bug #83430: `field` reports the wrapped base column for any group over a date-range
   // column, so a raw group on D and a group on the range column Year(D) read back identically.
   // `column` carries the real grouped-output key name for every group kind.
   @Test
   void readsRealGroupColumnForRawDateLevelAndDirectRangeGroups() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "orderDate", "total");
      ((ColumnRef) t.getColumnSelection(false).getAttribute("orderDate"))
         .setDataType(inetsoft.uql.schema.XSchema.DATE);
      ws.addAssembly(t);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      List<WorksheetMutationSupport.AggregateSpec> aggs =
         List.of(new WorksheetMutationSupport.AggregateSpec("total", "SUM", null));

      // raw group
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("orderDate")), aggs);
      WorksheetModel.AggregateModel.GroupModel raw =
         new WorksheetReadService().read(rws).tables().get(0).aggregates().groups().get(0);
      assertEquals("orderDate", raw.field());
      assertEquals("orderDate", raw.column());
      assertNull(raw.dateLevel());

      // dateLevel group: field unchanged (base column), column is the range column
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("orderDate", "YEAR")), aggs);
      WorksheetModel.AggregateModel.GroupModel lvl =
         new WorksheetReadService().read(rws).tables().get(0).aggregates().groups().get(0);
      assertEquals("orderDate", lvl.field());
      assertEquals("YEAR", lvl.dateLevel());
      assertEquals("Year(orderDate)", lvl.column());

      // group put directly on the existing range column: same field as a raw group,
      // no dateLevel, but column names the range column
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("Year(orderDate)")), aggs);
      WorksheetModel.AggregateModel.GroupModel direct =
         new WorksheetReadService().read(rws).tables().get(0).aggregates().groups().get(0);
      assertEquals("orderDate", direct.field());
      assertNull(direct.dateLevel());
      assertEquals("Year(orderDate)", direct.column());
   }

   // Bug #76502 WBS-024: set_group_aggregate's timeSeries flag is genuinely applied to the
   // GroupRef on write (WorksheetMutationSupport#applyAggregateInfo calls gr.setTimeSeries(true))
   // but readAggregates never called gr.isTimeSeries() and GroupModel had no slot to carry it,
   // so a caller could never tell the flag was set (or confirm it wasn't) from the read model.
   @Test
   void readsTimeSeriesFlagOnDateGroupedColumn() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "orderDate", "total");
      ((ColumnRef) t.getColumnSelection(false).getAttribute("orderDate"))
         .setDataType(inetsoft.uql.schema.XSchema.DATE);
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("orderDate", "QUARTER", true)),
         List.of(new WorksheetMutationSupport.AggregateSpec("total", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.GroupModel group = m.tables().get(0).aggregates().groups().get(0);
      assertEquals("orderDate", group.field());
      assertEquals("QUARTER", group.dateLevel());
      assertTrue(group.timeSeries());
   }

   // Bug #76627 WBS-045: set_group_aggregate's namedGroup option is genuinely applied to the
   // GroupRef on write (WorksheetMutationSupport#applyAggregateInfo calls
   // gr.setNamedGroupAssembly(...)) but readAggregates never called
   // gr.getNamedGroupAssembly() and GroupModel had no slot to carry it, so a caller could never
   // tell which (if any) named group governs a group-by field from the read model.
   @Test
   void readsNamedGroupOnGroupedColumn() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "state", "amount");
      ws.addAssembly(t);

      ColumnRef stateCol = (ColumnRef) t.getColumnSelection(false).getAttribute("state");
      namedGroup(ws, "NortheastGroup", new SourceInfo(SourceInfo.ASSET, null, "T"), stateCol,
         "Northeast", new WorksheetMutationSupport.GroupMapping("Northeast", List.of("NY", "NJ")));

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("state", null, null, "NortheastGroup")),
         List.of(new WorksheetMutationSupport.AggregateSpec("amount", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.GroupModel group = m.tables().get(0).aggregates().groups().get(0);
      assertEquals("state", group.field());
      assertEquals("NortheastGroup", group.namedGroup());
   }

   @Test
   void reportsNullNamedGroupWhenUnset() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "state", "amount");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("state", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("amount", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.GroupModel group = m.tables().get(0).aggregates().groups().get(0);
      assertEquals("state", group.field());
      assertNull(group.namedGroup());
   }

   /**
    * PWA-004: read_worksheet_model must report the same post-aggregation column shape that
    * list_bindable_fields/preview_worksheet_data already do. A grouped table's public column
    * selection carries only columns that are a group key or an aggregate output (a raw column
    * that is neither is dropped, per AbstractTableAssembly's own public-selection regeneration);
    * the private (pre-aggregation) selection this method used to read unconditionally keeps every
    * raw column regardless. None of this file's other aggregate fixtures can catch a regression
    * here: readsColumnsAggregatesConditionsSort sets its AggregateInfo directly
    * (t.setAggregateInfo), which never flips isAggregate() true, so
    * t.getColumnSelection(t.isAggregate()) resolves identically to the old unconditional
    * getColumnSelection(false) there regardless of this fix; readsDateGroupLevelOnGroupedColumn
    * and readsNForParametrizedFormula do go through applyAggregateInfo (isAggregate() true), but
    * their 2-column fixtures make every raw column either the group key or the aggregated column,
    * so private and public selections have the identical shape either way. This fixture adds a
    * 3rd, untouched raw column ("region") specifically so the two selections differ in shape.
    */
   @Test
   void groupedTableReportsOnlyThePublicAggregateOutputColumns() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val", "region");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("cat", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("val", "SUM", null)));

      // applyAggregateInfo itself only regenerates the public selection when a secondary
      // aggregate forces a cs2 rebuild (see its own setColumnSelection(cs2) call) -- a plain
      // single-group/single-aggregate call, the common case here, does not. In production this
      // regeneration instead happens via WorksheetEventUtil.refreshColumnSelection, called by
      // WorksheetAgentController right after set_group_aggregate, which needs a live
      // AssetQuerySandbox this unit test has no reason to stand up. Forcing the same
      // setColumnSelection(private, false) regeneration directly is the same idiom this file's own
      // concatenationReportsWhetherItsSourcesLineUpByType test already uses for the identical
      // reason (public selection holds clones taken when private was installed).
      t.setColumnSelection(t.getColumnSelection(false), false);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");
      List<String> names = tm.columns().stream().map(WorksheetModel.ColumnModel::name).toList();

      assertTrue(names.contains("cat"));
      assertTrue(names.contains("val"));
      assertFalse(names.contains("region"),
         "\"region\" is neither a group key nor an aggregate output -- the public selection " +
            "list_bindable_fields/preview_worksheet_data already read drops it, and " +
            "read_worksheet_model must agree rather than keep reporting the private, " +
            "pre-aggregation column list: " + names);
   }

   /** The fix must be a no-op for a non-grouped table: isAggregate() is false, so
    *  t.getColumnSelection(t.isAggregate()) resolves to the same private selection
    *  getColumnSelection(false) always read here -- byte-identical to the pre-fix behaviour. */
   @Test
   void nonGroupedTableStillReportsAllItsRawColumns() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val", "region");
      ws.addAssembly(t);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");
      List<String> names = tm.columns().stream().map(WorksheetModel.ColumnModel::name).toList();

      assertEquals(List.of("cat", "val", "region"), names);
   }

   // Bug #75954: even after set_group_aggregate correctly applied N, read_worksheet_model
   // reported the formula as bare "NthLargest" with N gone — this is the read-back half
   // of that bug.
   @Test
   void readsNForParametrizedFormula() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("cat", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("val", "NthLargest", null, 5)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.AggregateRefModel agg =
         m.tables().get(0).aggregates().aggregates().get(0);
      assertEquals("NthLargest", agg.formula());
      assertEquals(5, agg.n());
   }

   // Bug #81983 (BUG-53): the By column of Last and the With column of Correlation read back, so a
   // caller can see which column a two-column aggregate uses; a one-column formula reports none.
   @Test
   void readsSecondaryColumnForTwoColumnFormulas() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val", "when");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("cat", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("val", "Last", "LastVal", null, "when", null),
                 new WorksheetMutationSupport.AggregateSpec("val", "Correlation", "Corr", null, "when", null),
                 new WorksheetMutationSupport.AggregateSpec("when", "Count", "Cnt", null, null, null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      List<WorksheetModel.AggregateModel.AggregateRefModel> aggs =
         new WorksheetReadService().read(rws).tables().get(0).aggregates().aggregates();
      assertEquals(3, aggs.size());

      for(WorksheetModel.AggregateModel.AggregateRefModel agg : aggs) {
         if(agg.formula().toUpperCase().startsWith("COUNT")) {
            assertNull(agg.secondaryColumn());
         }
         else {
            assertEquals("when", agg.secondaryColumn(), agg.formula());
         }
      }
   }

   // N must not be surfaced for a formula that doesn't use it, even if the underlying
   // AggregateRef.num happens to be nonzero from a prior formula switch.
   @Test
   void omitsNForNonParametrizedFormula() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("cat", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("val", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      WorksheetModel.AggregateModel.AggregateRefModel agg =
         m.tables().get(0).aggregates().aggregates().get(0);
      assertEquals("SUM", agg.formula());
      assertNull(agg.n());
   }

   // Bug #81559: the Percentage setting reads back in set_group_aggregate's own vocabulary.
   @Test
   void readsPercentageOfBackInWriteVocabulary() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "cat", "val", "val2");
      ws.addAssembly(t);

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("cat", null)),
         List.of(new WorksheetMutationSupport.AggregateSpec("val", "SUM", null, null, null, "group"),
                 new WorksheetMutationSupport.AggregateSpec("val2", "SUM", null)));

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      List<WorksheetModel.AggregateModel.AggregateRefModel> aggs =
         m.tables().get(0).aggregates().aggregates();
      assertEquals("group", aggs.get(0).percentageOf());
      assertNull(aggs.get(1).percentageOf());
   }

   @Test
   void nullOrEmptyAggregateInfoReturnsNullAggregates() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T2", "x");
      ws.addAssembly(t);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);
      assertNull(m.tables().get(0).aggregates());
      assertTrue(m.tables().get(0).sorts().isEmpty());
   }

   @Test
   void tableTypeIsEmbeddedForEmbeddedTable() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "E", "col");
      ws.addAssembly(t);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      WorksheetModel m = new WorksheetReadService().read(rws);
      assertEquals("EMBEDDED", m.tables().get(0).type());
   }

   @Test
   void rankingConditionSurfacesVariableReferenceInValues() {
      // Regression: extractValues() previously returned an empty list for ANY
      // RankingCondition, so a Top-N count bound to $(topN) (Bug #75950) was invisible to
      // findVariableReferences (stylebi-wiz's worksheetTools.ts), which scans
      // rankingConditions[].values for "$(name)" tokens to warn rename_variable/delete_variable
      // about dangling references -- a ranking-only reference would silently report as none.
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "total");
      ws.addAssembly(t);
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("total", "$(topN)", "TOP_N", false));

      WorksheetModel.FilterModel ranking = tableNamed(read(ws), "T").rankingConditions().get(0);
      assertEquals(List.of("$(topN)"), ranking.values());
   }

   // Bug #79067: the ranking's `of` (RankingCondition.getDataRef()) was dropped at the read
   // boundary, so "top N by Total" and "top N by the group value" read back identically.
   private static EmbeddedTableAssembly groupedState(Worksheet ws, List<WorksheetMutationSupport.AggregateSpec> aggs) throws Exception {
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "state", "qty");
      ws.addAssembly(t);
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("state")), aggs);
      return t;
   }

   @Test
   void rankingByAliasedAggregateReportsOfAlias() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = groupedState(ws,
         List.of(new WorksheetMutationSupport.AggregateSpec("qty", "SUM", "Total")));
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("state", 2, "TOP_N", false, "Total"));

      assertEquals("Total", tableNamed(read(ws), "T").rankingConditions().get(0).of());
   }

   @Test
   void rankingByUnaliasedAggregateReportsOfColumn() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = groupedState(ws,
         List.of(new WorksheetMutationSupport.AggregateSpec("qty", "SUM", null)));
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("state", 2, "TOP_N", false, "qty"));

      assertEquals("qty", tableNamed(read(ws), "T").rankingConditions().get(0).of());
   }

   // Bug #80039: a ranking condition on an aliased group column must report the alias in its
   // own field, consistent with aggregates.groups[].field, so set_ranking/set_rankings round-
   // trips the read-back field instead of receiving a physical column name that is not any
   // visible column.
   @Test
   void rankingOnAliasedGroupColumnReportsTheAliasNotTheSourceColumn() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "state", "qty");
      ws.addAssembly(t);

      for(int i = 0; i < t.getColumnSelection(false).getAttributeCount(); i++) {
         if(t.getColumnSelection(false).getAttribute(i) instanceof ColumnRef cr &&
            "state".equals(cr.getAttribute()))
         {
            cr.setAlias("StateAlias");
         }
      }

      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("StateAlias")),
         List.of(new WorksheetMutationSupport.AggregateSpec("qty", "SUM", "Total")));
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("StateAlias", 2, "TOP_N", false, "Total"));

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");
      assertEquals("StateAlias", tm.aggregates().groups().get(0).field());
      assertEquals("StateAlias", tm.rankingConditions().get(0).field());
   }

   @Test
   void rankingWithoutOfAndNonRankingConditionsHaveNoOf() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = groupedState(ws,
         List.of(new WorksheetMutationSupport.AggregateSpec("qty", "SUM", "Total")));
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("state", 2, "TOP_N", false));

      assertNull(tableNamed(read(ws), "T").rankingConditions().get(0).of());
   }

   @Test
   void rankingOfIsViewFormWhenAggregatesShareTheOutputName() {
      AggregateRef sum = new AggregateRef(new ColumnRef(new AttributeRef(null, "qty")), AggregateFormula.SUM);
      AggregateRef avg = new AggregateRef(new ColumnRef(new AttributeRef(null, "qty")), AggregateFormula.AVG);
      AggregateInfo info = new AggregateInfo();
      info.addAggregate(sum, false);
      info.addAggregate(avg, false);

      assertEquals(avg.toView(), WorksheetReadService.rankingOf(avg, info));
      assertTrue(avg.toView().contains("("));
      info.removeAggregate(sum);
      assertEquals("qty", WorksheetReadService.rankingOf(avg, info));
   }

   @Test
   void rankingOfCoversColumnRefAndGroupRef() {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "qty"));
      assertEquals("qty", WorksheetReadService.rankingOf(col, null));
      col.setAlias("Q");
      assertEquals("Q", WorksheetReadService.rankingOf(col, null));
      assertEquals("qty", WorksheetReadService.rankingOf(new GroupRef(new ColumnRef(new AttributeRef(null, "qty"))), null));
      assertNull(WorksheetReadService.rankingOf(null, null));
   }

   @Test
   void rankingConditionSurfacesNumericNInValues() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "total");
      ws.addAssembly(t);
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("total", 5, "TOP_N", false));

      WorksheetModel.FilterModel ranking = tableNamed(read(ws), "T").rankingConditions().get(0);
      assertEquals(List.of("5"), ranking.values());
   }

   // Bug #76483 WBS-017: operationName() had no case for DATE_IN (ordinal 11), so a date_in
   // pre-condition reported operation:"11" instead of "DATE_IN", and extractValues()'s
   // "instanceof Condition" check excludes DateCondition (a sibling of Condition, not a
   // subtype), so the range name was silently dropped to []. Round-trips through the actual
   // production mutator (WorksheetMutationSupport.addFilter), matching this file's own
   // convention of exercising the real mutation path rather than hand-building the condition.
   @Test
   void dateInPreConditionReportsAReadableOperationAndTheRangeName() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "orderDate");
      ((ColumnRef) t.getColumnSelection(false).getAttribute("orderDate")).setDataType(XSchema.DATE);
      ws.addAssembly(t);

      WorksheetMutationSupport.addFilter(t, "orderDate", "DATE_IN", "Last quarter");

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertEquals("DATE_IN", condition.operation());
      assertEquals(List.of("Last quarter"), condition.values());
   }

   // Same operationName() gap, systemic across any XCondition subtype that isn't a plain
   // Condition: RankingCondition's own operation (TOP_N/BOTTOM_N) fell to the same
   // String.valueOf(ordinal) default as DATE_IN did. extractValues() already handles
   // RankingCondition correctly (Bug #75950) -- only the operation name was still raw.
   @Test
   void bottomNRankingConditionReportsAReadableOperationName() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "total");
      ws.addAssembly(t);
      WorksheetMutationSupport.setRanking(t,
         new WorksheetMutationSupport.RankingSpec("total", 10, "BOTTOM_N", false));

      WorksheetModel.FilterModel ranking = tableNamed(read(ws), "T").rankingConditions().get(0);

      assertEquals("BOTTOM_N", ranking.operation());
      assertEquals(List.of("10"), ranking.values());
   }

   // ---------------------------------------------------------------------------
   // MV incremental-refresh conditions (Bug #76626 WBS-044)
   // ---------------------------------------------------------------------------

   /**
    * Round-trips all five MV incremental-refresh fields through the real
    * {@link WorksheetMutationSupport#setMVConditions} mutator, then reads them back through
    * {@link WorksheetReadService} -- confirming the read side (previously entirely absent, per
    * the bug's diagnosis) surfaces what the (also new) write side sets, matching this file's own
    * convention of exercising the real mutation path rather than hand-building the condition.
    */
   @Test
   void readsMVIncrementalRefreshConditions() {
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "a");
      ws.addAssembly(t);

      WorksheetMutationSupport.setMVConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "=", List.of("1"), false, null), null, 0)),
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "=", List.of("2"), false, null), null, 0)),
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "=", List.of("3"), false, null), null, 0)),
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "=", List.of("4"), false, null), null, 0)),
         true);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");

      assertEquals(List.of("1"), tm.mvUpdatePreConditions().get(0).values());
      assertEquals(List.of("2"), tm.mvUpdatePostConditions().get(0).values());
      assertEquals(List.of("3"), tm.mvDeletePreConditions().get(0).values());
      assertEquals(List.of("4"), tm.mvDeletePostConditions().get(0).values());
      assertTrue(tm.mvForceAppendUpdates());
   }

   /** Absent MV conditions must read back as empty lists, not null, matching preConditions etc. */
   @Test
   void mvIncrementalRefreshConditionsAreEmptyWhenUnset() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "a");
      ws.addAssembly(t);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");

      assertTrue(tm.mvUpdatePreConditions().isEmpty());
      assertTrue(tm.mvUpdatePostConditions().isEmpty());
      assertTrue(tm.mvDeletePreConditions().isEmpty());
      assertTrue(tm.mvDeletePostConditions().isEmpty());
      assertFalse(tm.mvForceAppendUpdates());
   }

   // ---------------------------------------------------------------------------
   // referencedVariables (WSQ-001)
   // ---------------------------------------------------------------------------

   /**
    * WSQ-001: a SQL-bound table's name-placeholder tokens must be surfaced, resolved the same
    * way {@code SQLBoundTableAssembly.getAllVariables()} itself resolves them for the native
    * Composer SQL Query dialog and {@code add_sql_query}'s own undeclared-variable detection --
    * i.e. via {@code XDataService.getQueryParameters}, not a regex over the raw SQL string.
    */
   @Test
   void sqlBoundTableReportsVariableResolvedFromQueryParameters() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly t = new SQLBoundTableAssembly(ws, "SqlTable1");
      JDBCQuery query = new JDBCQuery();
      ((SQLBoundTableAssemblyInfo) t.getInfo()).setQuery(query);
      ws.addAssembly(t);

      AssetRepository assetRepository = mock(AssetRepository.class);
      when(assetRepository.getSession()).thenReturn(new Object());
      XRepository xRepository = mock(XRepository.class);
      UserVariable stateVar = new UserVariable("state");
      when(xRepository.getQueryParameters(any(), eq(query), eq(true)))
         .thenReturn(new UserVariable[]{ stateVar });

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<XRepository> xrepositoryStatic = mockStatic(XRepository.class))
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(false)).thenReturn(assetRepository);
         xrepositoryStatic.when(XRepository::getRepository).thenReturn(xRepository);

         WorksheetModel.TableModel tm = tableNamed(read(ws), "SqlTable1");
         assertEquals(List.of("state"), tm.referencedVariables());
      }
   }

   /**
    * The field must show every referenced variable, declared or not -- unlike
    * {@code detectUndeclaredVariables}, which filters out anything already present in the live
    * {@code VariableTable} (see the WSQ-001 refute's recheck round 2). Declaring "state" as a
    * worksheet variable assembly must not make it disappear from referencedVariables.
    */
   @Test
   void sqlBoundTableStillReportsAVariableThatIsAlreadyDeclared() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly t = new SQLBoundTableAssembly(ws, "SqlTable1");
      JDBCQuery query = new JDBCQuery();
      ((SQLBoundTableAssemblyInfo) t.getInfo()).setQuery(query);
      ws.addAssembly(t);

      DefaultVariableAssembly declared = new DefaultVariableAssembly(ws, "state");
      declared.setVariable(new AssetVariable("state"));
      ws.addAssembly(declared);

      AssetRepository assetRepository = mock(AssetRepository.class);
      when(assetRepository.getSession()).thenReturn(new Object());
      XRepository xRepository = mock(XRepository.class);
      when(xRepository.getQueryParameters(any(), eq(query), eq(true)))
         .thenReturn(new UserVariable[]{ new UserVariable("state") });

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<XRepository> xrepositoryStatic = mockStatic(XRepository.class))
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(false)).thenReturn(assetRepository);
         xrepositoryStatic.when(XRepository::getRepository).thenReturn(xRepository);

         WorksheetModel.TableModel tm = tableNamed(read(ws), "SqlTable1");
         assertEquals(List.of("state"), tm.referencedVariables(),
            "a declared variable must still be reported -- referencedVariables is not the "
               + "undeclared-only filter detectUndeclaredVariables applies");
      }
   }

   @Test
   void sqlBoundTableWithNoPlaceholderTokensReportsEmptyNotNull() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly t = new SQLBoundTableAssembly(ws, "SqlTable1");
      JDBCQuery query = new JDBCQuery();
      ((SQLBoundTableAssemblyInfo) t.getInfo()).setQuery(query);
      ws.addAssembly(t);

      AssetRepository assetRepository = mock(AssetRepository.class);
      when(assetRepository.getSession()).thenReturn(new Object());
      XRepository xRepository = mock(XRepository.class);
      when(xRepository.getQueryParameters(any(), eq(query), eq(true)))
         .thenReturn(new UserVariable[0]);

      try(MockedStatic<AssetUtil> assetUtil = mockStatic(AssetUtil.class);
          MockedStatic<XRepository> xrepositoryStatic = mockStatic(XRepository.class))
      {
         assetUtil.when(() -> AssetUtil.getAssetRepository(false)).thenReturn(assetRepository);
         xrepositoryStatic.when(XRepository::getRepository).thenReturn(xRepository);

         WorksheetModel.TableModel tm = tableNamed(read(ws), "SqlTable1");
         assertNotNull(tm.referencedVariables());
         assertTrue(tm.referencedVariables().isEmpty());
      }
   }

   /**
    * Refute recheck round 2, point 3: a non-SQL-bound table is not guaranteed to report an empty
    * list -- {@code AbstractTableAssembly.getAllVariables()} resolves whatever its own filter
    * conditions reference. An embedded table with a variable-bound filter must report it, the
    * same as a SQL-bound table would.
    */
   @Test
   void nonSqlBoundTableReportsVariableReferencedByItsOwnFilterCondition() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "region");
      ws.addAssembly(t);

      WorksheetMutationSupport.addFilter(t, "region", "=", "$(region)");

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");
      assertEquals(List.of("region"), tm.referencedVariables());
   }

   // -------------------------------------------------------------------------
   // choiceQuery read-back (WBS-069 / bug #76800): set_conditions/edit_condition's
   // ConditionSpec.choiceQuery is applied to the condition's UserVariable value
   // (WorksheetMutationSupport.buildConditionList), but extractValues() collapsed every
   // condition value to Object.toString() before it ever reached FilterModel, silently
   // dropping the browse-query marker.
   // -------------------------------------------------------------------------

   @Test
   void filterConditionSurfacesChoiceQueryWhenSet() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "region");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "region", "=", List.of("$(region)"), false,
               null, null, "CUSTOMER]:[STATE"),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertEquals("CUSTOMER]:[STATE", condition.choiceQuery());
   }

   @Test
   void filterConditionChoiceQueryIsNullWhenUnset() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "region");
      ws.addAssembly(t);

      WorksheetMutationSupport.addFilter(t, "region", "=", "$(region)");

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertNull(condition.choiceQuery());
   }

   // -------------------------------------------------------------------------
   // valueSpecs read-back (bug #76922): extractValues() collapses a field-reference or
   // expression condition value (written via set_conditions/set_post_conditions's own
   // valueSpecs) to a bare Object.toString() string, indistinguishable from a plain literal.
   // extractValueSpecs() recovers each such value's real identity, indexed to match its
   // position in the pre-existing (unchanged) values list.
   // -------------------------------------------------------------------------

   @Test
   void filterConditionSurfacesValueSpecsForUnaliasedFieldReference() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = new EmbeddedTableAssembly(ws, "T");

      // TestWorksheets.tableWithColumns builds columns with a null entity (getName() then
      // renders as the bare attribute), so build the column selection directly here with a
      // real entity name to exercise the "entity.attr" qualified-name collapse the diagnosis
      // observed live (e.g. "MixedValuesProbe.B").
      ColumnSelection cs = new ColumnSelection();
      cs.addAttribute(new ColumnRef(new AttributeRef("T", "A")));
      cs.addAttribute(new ColumnRef(new AttributeRef("T", "B")));
      t.setColumnSelection(cs, false);
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "A", "ONE_OF", List.of("5"), false, null,
               List.of(new WorksheetMutationSupport.ConditionValueSpec(
                  "field", "T.B", null, null))),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      // values is unchanged (backward compat) -- the field reference still collapses to its
      // qualified name there.
      assertEquals(List.of("5", "T.B"), condition.values());

      assertEquals(
         List.of(new WorksheetModel.ValueSpecModel(1, "field", "T.B", null, null)),
         condition.valueSpecs());
   }

   @Test
   void filterConditionSurfacesValueSpecsForAliasedFieldReferenceAsBareAlias() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      // Give column B a display alias -- ColumnRef.getName() then returns the bare alias
      // instead of "entity.attr" (AbstractDataRef.getName0()'s convention), so the read-back
      // "field" value must be the bare alias too, not a qualified name.
      var cs = t.getColumnSelection(false);

      for(int i = 0; i < cs.getAttributeCount(); i++) {
         if(cs.getAttribute(i) instanceof ColumnRef cr && "B".equals(cr.getAttribute())) {
            cr.setAlias("BAlias");
         }
      }

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "A", "ONE_OF", List.of("5"), false, null,
               List.of(new WorksheetMutationSupport.ConditionValueSpec(
                  "field", "BAlias", null, null))),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertEquals(
         List.of(new WorksheetModel.ValueSpecModel(1, "field", "BAlias", null, null)),
         condition.valueSpecs());
   }

   @Test
   void filterConditionSurfacesValueSpecsForJsExpression() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "A", "ONE_OF", List.of("7"), false, null,
               List.of(new WorksheetMutationSupport.ConditionValueSpec(
                  "expression", null, "field['B']*2", "js"))),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertEquals(
         List.of(new WorksheetModel.ValueSpecModel(
            1, "expression", null, "field['B']*2", "js")),
         condition.valueSpecs());
   }

   @Test
   void filterConditionValueSpecsIsNullWhenEveryValueIsLiteral() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "region");
      ws.addAssembly(t);

      WorksheetMutationSupport.addFilter(t, "region", "=", "East");

      WorksheetModel.FilterModel condition =
         tableNamed(read(ws), "T").preConditions().get(0);

      assertNull(condition.valueSpecs());
   }

   // -------------------------------------------------------------------------
   // Bug #79224: a SubQueryValue condition value (StyleBI's native "Use a Subquery in a
   // Condition" feature) reads back as a valueSpecs entry with valueType="subquery", not just
   // the lossy "Query[<table>]" literal fallback extractValues() already produces generically.
   // -------------------------------------------------------------------------

   private static SubQueryValue subQueryValue79224(String table, String column,
                                                    String correlationColumn, String mainColumn)
   {
      SubQueryValue sv = new SubQueryValue();
      sv.setQuery(table);
      sv.setAttribute(new AttributeRef(null, column));

      if(correlationColumn != null) {
         sv.setSubAttribute(new AttributeRef(null, correlationColumn));
         sv.setMainAttribute(new AttributeRef(null, mainColumn));
      }

      return sv;
   }

   // Read-side coverage for an uncorrelated/correlated SubQueryValue's valueSpecs shape is owned
   // by WorksheetSubQueryConditionValue79221Test (Bug #79221's own read-side tests,
   // readReportsUncorrelatedSubQueryAsSubqueryValueSpec/readReportsCorrelatedSubQueryWithWhere) --
   // not duplicated here, since read_worksheet_model's subquery read path is unchanged by Bug
   // #79224 (only the write side gained the ability to construct one). The round-trip test below
   // is the one piece of coverage specific to #79224: that a read_worksheet_model readback can be
   // fed back into set_conditions and reconstruct an equivalent, queryable SubQueryValue.

   /**
    * The literal round-trip acceptance bar both Bug #79224 and Bug #79221 state: a SubQueryValue
    * condition built the way the native UI would (hand-built here, never written through
    * set_conditions' own valueSpecs on this table), read back via WorksheetReadService, then fed
    * straight into WorksheetMutationSupport.setConditions on a SECOND, unfiltered copy of the
    * same two tables -- exactly the resubmit a caller doing read_worksheet_model ->
    * set_conditions would perform -- reconstructs an equals()-equal SubQueryValue.
    */
   @Test
   void subQueryConditionRoundTripsThroughReadAndWrite() {
      Worksheet ws1 = new Worksheet();
      EmbeddedTableAssembly t1 = TestWorksheets.tableWithColumns(ws1, "T", "a", "key");
      EmbeddedTableAssembly s1 = TestWorksheets.tableWithColumns(ws1, "S", "v", "k");
      ws1.addAssembly(t1);
      ws1.addAssembly(s1);

      SubQueryValue original = subQueryValue79224("S", "v", "k", "key");

      AssetCondition cond = new AssetCondition();
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(original);
      ConditionList cl = new ConditionList();
      cl.append(new ConditionItem(new AttributeRef(null, "a"), cond, 0));
      t1.setPreConditionList(cl);

      WorksheetModel.FilterModel readBack = tableNamed(read(ws1), "T").preConditions().get(0);
      assertEquals(1, readBack.valueSpecs().size());
      WorksheetModel.ValueSpecModel vs = readBack.valueSpecs().get(0);
      assertEquals("subquery", vs.valueType());

      Worksheet ws2 = new Worksheet();
      TableAssembly t2 = TestWorksheets.nonEmbeddedTableWithColumns(ws2, "T", "a", "key");
      TableAssembly s2 = TestWorksheets.nonEmbeddedTableWithColumns(ws2, "S", "v", "k");
      ws2.addAssembly(t2);
      ws2.addAssembly(s2);

      WorksheetMutationSupport.ConditionValueSpec spec =
         new WorksheetMutationSupport.ConditionValueSpec(
            vs.valueType(), vs.field(), vs.expression(), vs.expressionType(),
            vs.subQueryName(), vs.inSubQueryColumn(), vs.where(), vs.index());

      WorksheetMutationSupport.setConditions(t2, List.of(
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               readBack.field(), readBack.operation(), readBack.values(), readBack.negated(),
               null, List.of(spec)),
            null, 0)),
         false);

      Condition c2 = (Condition) ((ConditionItem) t2.getPreConditionList().getConditionList()
         .getItem(0)).getXCondition();
      assertEquals(1, c2.getValueCount());
      SubQueryValue reconstructed = (SubQueryValue) c2.getValue(0);

      // Compared by field identity rather than SubQueryValue.equals(): equals() also compares
      // the resolved transient `table` clone via equalsContent(), which is sensitive to
      // incidental table-construction details (e.g. embedded data identity) unrelated to this
      // bug -- the round-trip claim this test exists to prove is that query/ref/sref/mref
      // resolve to the SAME names, which is exactly what the four assertions below check.
      assertEquals(original.getQuery(), reconstructed.getQuery());
      assertEquals(original.getAttribute().getName(), reconstructed.getAttribute().getName());
      assertEquals(original.getSubAttribute().getName(),
                   reconstructed.getSubAttribute().getName());
      assertEquals(original.getMainAttribute().getName(),
                   reconstructed.getMainAttribute().getName());
      assertNotNull(reconstructed.getTable(),
         "the reconstructed SubQueryValue must be queryable, not just correctly shaped");
   }

   // -------------------------------------------------------------------------
   // Bug #77003 (WSC-005): negation reported for every operator, not just the three
   // (=/ONE_OF/NULL) whose negation operationName() already encodes into the operator string.
   // -------------------------------------------------------------------------

   @Test
   void filterConditionSurfacesNegatedForAnOperatorThatDoesNotEncodeItInOperation() {
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "a");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "BETWEEN", List.of("1", "10"), true, null),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition = tableNamed(read(ws), "T").preConditions().get(0);

      assertEquals("BETWEEN", condition.operation(),
         "BETWEEN's own operator string never encodes negation either way");
      assertTrue(condition.negated(),
         "a negated BETWEEN must be distinguishable from a non-negated one via 'negated'");
   }

   @Test
   void filterConditionNegatedIsFalseWhenNotNegated() {
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "a");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "BETWEEN", List.of("1", "10"), false, null),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition = tableNamed(read(ws), "T").preConditions().get(0);
      assertFalse(condition.negated());
   }

   @Test
   void filterConditionSurfacesNegatedRedundantlyForOperatorsThatAlreadyEncodeIt() {
      // EQUAL_TO's own operator string already becomes "!=" when negated -- 'negated' must still
      // independently report true (harmless redundancy, not a double-negation), per FilterModel's
      // own javadoc.
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "a");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t,
         List.of(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               "a", "!=", List.of("5"), false, null),
            null, 0)),
         false);

      WorksheetModel.FilterModel condition = tableNamed(read(ws), "T").preConditions().get(0);
      assertEquals("!=", condition.operation());
      assertTrue(condition.negated());
   }

   // -------------------------------------------------------------------------
   // Bug #77003 (WSC-006): nesting level (both a condition item's own level and the PRECEDING
   // junction's own level) reported so (A=1 OR A=7) AND B=2 and A=1 OR (A=7 AND B=2) read back
   // distinguishably, and each resubmits back into the SAME filter -- see FilterModel's own
   // javadoc for the level/junctionLevel reconstruction rule this exercises.
   // -------------------------------------------------------------------------

   /** Reconstructs set_conditions' flat, alternating ConditionNode list from a readback, exactly
    *  the way FilterModel's own javadoc describes: a junction node (level = junctionLevel) before
    *  the condition node it precedes (level = level), for every FilterModel entry in order. */
   private static List<WorksheetMutationSupport.ConditionNode> toConditionNodes(
      List<WorksheetModel.FilterModel> conditions)
   {
      List<WorksheetMutationSupport.ConditionNode> nodes = new java.util.ArrayList<>();

      for(WorksheetModel.FilterModel fm : conditions) {
         if(fm.junction() != null) {
            nodes.add(new WorksheetMutationSupport.ConditionNode(null,
               new WorksheetMutationSupport.JunctionSpec(fm.junction(), fm.junctionLevel()),
               fm.junctionLevel()));
         }

         List<WorksheetMutationSupport.ConditionValueSpec> valueSpecs = fm.valueSpecs() == null
            ? null
            : fm.valueSpecs().stream()
               .map(vs -> new WorksheetMutationSupport.ConditionValueSpec(
                  vs.valueType(), vs.field(), vs.expression(), vs.expressionType(), vs.index()))
               .toList();

         nodes.add(new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec(
               fm.field(), fm.operation(), fm.values(), fm.negated(), null, valueSpecs),
            null, fm.level()));
      }

      return nodes;
   }

   @Test
   void filterConditionReportsDistinctLevelsForOrInsideAnd() {
      // (A=1 OR A=7) AND B=2
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t, List.of(
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("1"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("OR", 1), 1),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("7"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("AND", 0), 0),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("B", "=", List.of("2"), false, null),
            null, 0)
      ), false);

      List<WorksheetModel.FilterModel> conditions = tableNamed(read(ws), "T").preConditions();
      assertEquals(3, conditions.size());

      assertEquals(1, conditions.get(0).level());
      assertNull(conditions.get(0).junction());
      assertNull(conditions.get(0).junctionLevel());

      assertEquals(1, conditions.get(1).level());
      assertEquals("OR", conditions.get(1).junction());
      assertEquals(1, conditions.get(1).junctionLevel());

      assertEquals(0, conditions.get(2).level());
      assertEquals("AND", conditions.get(2).junction());
      assertEquals(0, conditions.get(2).junctionLevel());
   }

   @Test
   void filterConditionReportsDistinctLevelsForAndInsideOrAndDiffersFromOrInsideAnd() {
      // A=1 OR (A=7 AND B=2)
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t, List.of(
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("1"), false, null),
            null, 0),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("OR", 0), 0),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("7"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("AND", 1), 1),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("B", "=", List.of("2"), false, null),
            null, 1)
      ), false);

      List<WorksheetModel.FilterModel> conditions = tableNamed(read(ws), "T").preConditions();
      assertEquals(3, conditions.size());

      assertEquals(0, conditions.get(0).level());
      assertNull(conditions.get(0).junction());

      assertEquals(1, conditions.get(1).level());
      assertEquals("OR", conditions.get(1).junction());
      assertEquals(0, conditions.get(1).junctionLevel());

      assertEquals(1, conditions.get(2).level());
      assertEquals("AND", conditions.get(2).junction());
      assertEquals(1, conditions.get(2).junctionLevel());

      // Distinguishable from (A=1 OR A=7) AND B=2's readback above: same field/operation/values/
      // junction sequence, but the second condition's own level (1 vs 1... the OR's junctionLevel
      // is the tell: 0 here vs 1 there) differs -- the two shapes are not observationally
      // identical the way they were before this fix.
   }

   @Test
   void filterConditionRoundTripsOrInsideAndBackIntoTheSameFilter() {
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t, List.of(
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("1"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("OR", 1), 1),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("7"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("AND", 0), 0),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("B", "=", List.of("2"), false, null),
            null, 0)
      ), false);

      List<WorksheetModel.FilterModel> original = tableNamed(read(ws), "T").preConditions();

      // Resubmit the readback (reconstructed the way a caller feeding it back into
      // set_conditions' flat 'conditions' array would) onto a second, fresh table.
      TableAssembly t2 = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T2", "A", "B");
      ws.addAssembly(t2);
      WorksheetMutationSupport.setConditions(t2, toConditionNodes(original), false);

      List<WorksheetModel.FilterModel> resubmitted = tableNamed(read(ws), "T2").preConditions();
      assertEquals(original, resubmitted,
         "resubmitting the readback must reproduce the exact same filter, level for level");
   }

   @Test
   void filterConditionRoundTripsAndInsideOrBackIntoTheSameFilter() {
      Worksheet ws = new Worksheet();
      TableAssembly t = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T", "A", "B");
      ws.addAssembly(t);

      WorksheetMutationSupport.setConditions(t, List.of(
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("1"), false, null),
            null, 0),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("OR", 0), 0),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("A", "=", List.of("7"), false, null),
            null, 1),
         new WorksheetMutationSupport.ConditionNode(
            null, new WorksheetMutationSupport.JunctionSpec("AND", 1), 1),
         new WorksheetMutationSupport.ConditionNode(
            new WorksheetMutationSupport.ConditionSpec("B", "=", List.of("2"), false, null),
            null, 1)
      ), false);

      List<WorksheetModel.FilterModel> original = tableNamed(read(ws), "T").preConditions();

      TableAssembly t2 = TestWorksheets.nonEmbeddedTableWithColumns(ws, "T2", "A", "B");
      ws.addAssembly(t2);
      WorksheetMutationSupport.setConditions(t2, toConditionNodes(original), false);

      List<WorksheetModel.FilterModel> resubmitted = tableNamed(read(ws), "T2").preConditions();
      assertEquals(original, resubmitted,
         "resubmitting the readback must reproduce the exact same filter, level for level");
   }

   // -------------------------------------------------------------------------
   // Variable choices (WBS-030 / bug #76502): read_worksheet_model never surfaced a variable's
   // "Values" picker -- readVariable() only read alias/type/default, never choices/values/
   // tableName/labelAttribute/valueAttribute/displayStyle. These round-trip through the real
   // applyVariableChoices mutator so each fixture exercises the exact object shape the write
   // path produces, not a hand-built AssetVariable that might miss a field the mutator sets.
   // -------------------------------------------------------------------------

   @Test
   void variableWithEmbeddedChoicesRoundTripsThroughChoicesModel() {
      Worksheet ws = new Worksheet();
      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, "region");
      AssetVariable var = new AssetVariable("region");
      va.setVariable(var);
      ws.addAssembly(va);

      WorksheetMutationSupport.applyVariableChoices(ws, var,
         new WorksheetMutationSupport.VariableChoicesSpec(
            List.of("east", "west"), List.of("East Region", "West Region"),
            null, null, null, "list"));

      WorksheetModel.ChoicesModel choices = variableNamed(read(ws), "region").choices();
      assertNotNull(choices);
      assertEquals(List.of("east", "west"), choices.values());
      assertEquals(List.of("East Region", "West Region"), choices.labels());
      assertNull(choices.table());
      assertNull(choices.labelColumn());
      assertNull(choices.valueColumn());
      assertEquals("list", choices.displayStyle());
   }

   @Test
   void variableWithQueryModeChoicesRoundTripsThroughChoicesModel() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "Regions", "code", "name");
      ws.addAssembly(t);

      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, "region");
      AssetVariable var = new AssetVariable("region");
      va.setVariable(var);
      ws.addAssembly(va);

      WorksheetMutationSupport.applyVariableChoices(ws, var,
         new WorksheetMutationSupport.VariableChoicesSpec(
            null, null, "Regions", "name", "code", "combobox"));

      WorksheetModel.ChoicesModel choices = variableNamed(read(ws), "region").choices();
      assertNotNull(choices);
      assertNull(choices.values());
      assertNull(choices.labels());
      assertEquals("Regions", choices.table());
      assertEquals("name", choices.labelColumn());
      assertEquals("code", choices.valueColumn());
      assertEquals("combobox", choices.displayStyle());
   }

   @Test
   void variableWithNoPickerReportsNullChoices() {
      Worksheet ws = new Worksheet();
      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, "region");
      va.setVariable(new AssetVariable("region"));
      ws.addAssembly(va);

      assertNull(variableNamed(read(ws), "region").choices());
   }

   /**
    * {@code applyVariableChoices} only clears {@code choices}/{@code values}/{@code table} when a
    * NEW {@code values}/{@code table} source is supplied in the same call -- a caller that
    * supplies only {@code displayStyle: "none"} (turning the picker off without resupplying or
    * explicitly clearing its source, a very natural "turn this picker off" call, reachable as-is
    * through {@code edit_variable}) leaves the old embedded list on the {@code AssetVariable}
    * object untouched. The read side must not report that stale, self-contradictory combination
    * (a fully populated picker alongside a "none" style) -- it must read back as no picker at all,
    * matching how {@code VariableAssemblyDialogService} (the native Composer dialog's own reader)
    * treats {@code NONE} as authoritative over any leftover {@code choices}/{@code table} data.
    */
   @Test
   void variableWithDisplayStyleSetToNoneAloneReportsNullChoicesNotStaleData() {
      Worksheet ws = new Worksheet();
      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, "region");
      AssetVariable var = new AssetVariable("region");
      va.setVariable(var);
      ws.addAssembly(va);

      WorksheetMutationSupport.applyVariableChoices(ws, var,
         new WorksheetMutationSupport.VariableChoicesSpec(
            List.of("east", "west"), null, null, null, null, "list"));

      WorksheetMutationSupport.applyVariableChoices(ws, var,
         new WorksheetMutationSupport.VariableChoicesSpec(null, null, null, null, null, "none"));

      assertNull(variableNamed(read(ws), "region").choices());
   }

   /**
    * {@code DATE_COMBOBOX} has no forward case in {@code parseVariableDisplayStyle} -- it is
    * reachable only via StyleBI's native, non-agent Composer variable dialog, never via
    * {@code add_variable}/{@code edit_variable}. The read side must still report it (as
    * {@code "date_combobox"}) rather than silently dropping the variable or crashing.
    */
   @Test
   void variableWithDateComboboxDisplayStyleReadsBackWithoutCrashing() {
      Worksheet ws = new Worksheet();
      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, "asOf");
      AssetVariable var = new AssetVariable("asOf");
      var.setSortValue(false);
      var.setDisplayStyle(UserVariable.DATE_COMBOBOX);
      var.setChoices(new Object[]{ "Today", "Yesterday" });
      var.setValues(new Object[]{ "TODAY", "YESTERDAY" });
      va.setVariable(var);
      ws.addAssembly(va);

      WorksheetModel.ChoicesModel choices = variableNamed(read(ws), "asOf").choices();
      assertNotNull(choices);
      assertEquals(List.of("TODAY", "YESTERDAY"), choices.values());
      assertEquals(List.of("Today", "Yesterday"), choices.labels());
      assertEquals("date_combobox", choices.displayStyle());
   }

   // -------------------------------------------------------------------------
   // Bug #82399: numeric range options and variable default kind on the read model
   // -------------------------------------------------------------------------

   /** A numeric range column built the way addNumericRangeColumn builds one. */
   private static EmbeddedTableAssembly tableWithNumericRange(
      Worksheet ws, boolean lessThanMin, boolean greaterThanMax, InclusiveType inclusive)
   {
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "amount", "other");
      ColumnSelection cs = t.getColumnSelection(false);
      ColumnRef base = (ColumnRef) cs.getAttribute("amount");
      NumericRangeRef range = new NumericRangeRef("amount_range", base.getDataRef());
      ValueRangeInfo info = new ValueRangeInfo();
      info.setValues(new double[] { 50, 200 });
      info.setShowBottomValue(lessThanMin);
      info.setShowTopValue(greaterThanMax);
      info.setInclusiveType(inclusive);
      range.setValueRangeInfo(info);
      ColumnRef colRef = new ColumnRef(range);
      colRef.setDataType(XSchema.STRING);
      cs.addAttribute(colRef);
      t.setColumnSelection(cs, false);
      ws.addAssembly(t);
      return t;
   }

   private static WorksheetModel.ColumnModel columnNamed(WorksheetModel m, String name) {
      return tableNamed(m, "T").columns().stream().filter(c -> name.equals(c.name()))
         .findFirst().orElseThrow();
   }

   @ParameterizedTest
   @CsvSource({
      "true,  true,  LOWER",
      "true,  true,  UPPER",
      "false, false, UPPER",
      "false, true,  LOWER",
      "true,  false, UPPER"
   })
   void numericRangeColumnReportsItsRangeOptions(boolean lessThanMin, boolean greaterThanMax,
                                                 InclusiveType inclusive)
   {
      Worksheet ws = new Worksheet();
      tableWithNumericRange(ws, lessThanMin, greaterThanMax, inclusive);

      WorksheetModel.RangeOptionsModel options =
         columnNamed(read(ws), "amount_range").rangeOptions();

      assertNotNull(options);
      assertEquals(lessThanMin, options.lessThanMin());
      assertEquals(greaterThanMax, options.greaterThanMax());
      assertEquals(inclusive == InclusiveType.UPPER, options.upperInclusive());
      assertNull(options.inclusiveType(), "only NONE needs the raw name");
   }

   @Test
   void numericRangeColumnWithNoInclusiveTypeReportsTheRawName() {
      Worksheet ws = new Worksheet();
      tableWithNumericRange(ws, true, true, InclusiveType.NONE);

      WorksheetModel.RangeOptionsModel options =
         columnNamed(read(ws), "amount_range").rangeOptions();

      assertFalse(options.upperInclusive());
      assertEquals("NONE", options.inclusiveType());
   }

   @Test
   void otherColumnsHaveNoRangeOptionsAndTheirJsonIsUnchanged() throws Exception {
      Worksheet ws = new Worksheet();
      tableWithNumericRange(ws, true, true, InclusiveType.LOWER);
      WorksheetModel m = read(ws);

      assertNull(columnNamed(m, "amount").rangeOptions());
      String plain = new com.fasterxml.jackson.databind.ObjectMapper()
         .writeValueAsString(columnNamed(m, "amount"));
      assertFalse(plain.contains("rangeOptions"), plain);
      String range = new com.fasterxml.jackson.databind.ObjectMapper()
         .writeValueAsString(columnNamed(m, "amount_range"));
      assertTrue(range.contains("\"rangeOptions\":{\"lessThanMin\":true,\"greaterThanMax\":true,"
                                + "\"upperInclusive\":false}"), range);
   }

   private static DefaultVariableAssembly variable(Worksheet ws, String name, String type,
                                                   XValueNode valueNode, boolean noNode)
   {
      AssetVariable var = new AssetVariable(name);
      var.setTypeNode(XSchema.createPrimitiveType(type));

      if(valueNode != null) {
         var.setValueNode(valueNode);
      }
      else if(noNode) {
         var.setValueNode(null);
      }

      DefaultVariableAssembly va = new DefaultVariableAssembly(ws, name);
      va.setVariable(var);
      ws.addAssembly(va);
      return va;
   }

   @Test
   void variableReportsWhetherItsDefaultIsAValueAnExpressionOrNone() throws Exception {
      Worksheet ws = new Worksheet();
      ExpressionValue ev = new ExpressionValue();
      ev.setType(ExpressionValue.JAVASCRIPT);
      ev.setExpression("new Date()");
      variable(ws, "expr", "date", XValueNode.createValueNodeByType("expr", "date", ev), false);
      variable(ws, "lit", "string", XValueNode.createValueNodeByType("lit", "string", "=user"),
               false);
      // createVariable with no default: a typed node holding no value (setTypeNode creates it)
      variable(ws, "empty", "integer", null, false);
      // the native "None": no node at all
      variable(ws, "none", "integer", null, true);

      WorksheetModel m = read(ws);

      WorksheetModel.VariableModel expr = variableNamed(m, "expr");
      assertEquals("new Date()", expr.defaultValue(), "the script, not ExpressionValue.toString");
      assertEquals("expression", expr.defaultValueType());
      assertNull(expr.none());

      WorksheetModel.VariableModel lit = variableNamed(m, "lit");
      assertEquals("=user", lit.defaultValue());
      assertEquals("value", lit.defaultValueType());
      assertNull(lit.none());

      for(String name : new String[] { "empty", "none" }) {
         WorksheetModel.VariableModel v = variableNamed(m, name);
         assertNull(v.defaultValue(), name);
         assertNull(v.defaultValueType(), name);
         assertEquals(Boolean.TRUE, v.none(), name);
      }

      String json = new com.fasterxml.jackson.databind.ObjectMapper()
         .writeValueAsString(variableNamed(m, "lit"));
      assertFalse(json.contains("\"none\""), json);
   }

   private static WorksheetModel.TableModel tableNamed(WorksheetModel m, String name) {
      return m.tables().stream().filter(t -> name.equals(t.name())).findFirst().orElseThrow();
   }

   private static WorksheetModel.VariableModel variableNamed(WorksheetModel m, String name) {
      return m.variables().stream().filter(v -> name.equals(v.name())).findFirst().orElseThrow();
   }

   private static WorksheetModel read(Worksheet ws) {
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      return new WorksheetReadService().read(rws);
   }

   private static ConcatenatedTableAssembly concat(Worksheet ws, String name, int operation,
                                                   TableAssembly... sources)
   {
      int[] operations = new int[sources.length - 1];

      for(int i = 0; i < operations.length; i++) {
         operations[i] = operation;
      }

      return concat(ws, name, operations, sources);
   }

   /** One operation per adjacent pair, so a mixed concatenation can be built. */
   private static ConcatenatedTableAssembly concat(Worksheet ws, String name, int[] operations,
                                                   TableAssembly... sources)
   {
      TableAssemblyOperator[] operators = new TableAssemblyOperator[sources.length - 1];

      for(int i = 0; i < operators.length; i++) {
         TableAssemblyOperator top = new TableAssemblyOperator();
         TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
         op.setOperation(operations[i]);
         top.addOperator(op);
         operators[i] = top;
      }

      return new ConcatenatedTableAssembly(ws, name, sources, operators);
   }

   /**
    * The order is the point, not just the membership: a concatenation takes its whole column list
    * from whichever subtable is first, so a caller that knows the names but not their order still
    * cannot tell which table decides the shape.
    */
   @Test
   void concatenationReportsItsSubtablesInOrder() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(concat(ws, "U", TableAssemblyOperator.UNION, a, b));

      WorksheetModel.TableModel u = tableNamed(read(ws), "U");

      assertEquals("CONCAT", u.type());
      assertEquals(List.of("A", "B"), u.sources());
      assertEquals("UNION", u.concatType());
   }

   /**
    * A concatenation whose operator map disagrees with its subtable list must not take the whole
    * worksheet down with it.
    *
    * <p>{@code getOperatorCount()} reports the map's size while {@code getOperator(int)} indexes
    * {@code tnames}, so reading the operators by iterating {@code 0..getOperatorCount()} walks
    * off the end of the array as soon as the map holds a pair that is not adjacent. That is how
    * a single bad assembly turned every {@code read} of its worksheet into an HTTP 500 -- the
    * agent could no longer see ANY table, including the ones it needed in order to repair the
    * broken one.</p>
    *
    * <p>The way the map got into that state has been fixed (see
    * {@code CompositeTableAssembly.reorderTableAssemblies}), but the read must not depend on
    * that being the only way in: it is the one call an agent makes to find out what is wrong.
    * Subtable count is the honest bound, and it is what {@code readConcatCompatible} already
    * guards for the same reason.</p>
    */
   @Test
   void inconsistentOperatorMapDoesNotFailTheWholeRead() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);

      ConcatenatedTableAssembly u = concat(ws, "U", TableAssemblyOperator.UNION, a, b, c);
      ws.addAssembly(u);

      // (A,C) is not an adjacent pair, so the map now holds three operators for three subtables.
      u.setOperator("A", "C", unionOperator());

      WorksheetModel m = assertDoesNotThrow(() -> read(ws));

      assertEquals("UNION", tableNamed(m, "U").concatType());
      assertEquals(List.of("A", "B", "C"), tableNamed(m, "U").sources());
      assertEquals(4, m.tables().size(), "the other tables must still be readable");
   }

   private static TableAssemblyOperator unionOperator() {
      TableAssemblyOperator top = new TableAssemblyOperator();
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(TableAssemblyOperator.UNION);
      top.addOperator(op);

      return top;
   }

   @Test
   void concatenationReportsIntersectAndMinus() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(concat(ws, "I", TableAssemblyOperator.INTERSECT, a, b));
      ws.addAssembly(concat(ws, "M", TableAssemblyOperator.MINUS, a, b));

      WorksheetModel m = read(ws);

      assertEquals("INTERSECT", tableNamed(m, "I").concatType());
      assertEquals("MINUS", tableNamed(m, "M").concatType());
   }

   /**
    * Reports the flag's <em>effective</em> value, which for a mirror whose source lives in the same
    * worksheet is always {@code true} no matter what was set: {@code MirrorAssemblyImpl} answers
    * {@code auto || !isOuterMirror()} and its setter returns early for anything that is not an
    * outer mirror, so the assignment is dropped without a word. That is exactly why this field is
    * worth exposing — a caller that sets the flag and reads back {@code true} can tell the setting
    * did not take, which was previously unknowable through any API.
    */
   @Test
   void mirrorReportsItsSourceAndEffectiveAutoUpdateFlag() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly base = TestWorksheets.tableWithColumns(ws, "BASE", "col");
      ws.addAssembly(base);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "M", base);
      ws.addAssembly(mirror);
      mirror.setAutoUpdate(false);

      WorksheetModel.TableModel m = tableNamed(read(ws), "M");

      assertEquals("MIRROR", m.type());
      assertEquals(List.of("BASE"), m.sources());
      assertEquals(Boolean.TRUE, m.autoUpdate());
      assertNull(m.concatType());
   }

   /**
    * A hidden column stays in the model but leaves the data, and is also excluded from the public
    * column selection a concatenation counts. Without this flag a caller comparing the model
    * against real rows reads a hidden column as a missing one, and a caller comparing source
    * column counts gets a number the server would not agree with.
    */
   @Test
   void hiddenColumnIsReportedButMarkedNotVisible() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "keep", "hide");
      ((ColumnRef) t.getColumnSelection(false).getAttribute("hide")).setVisible(false);
      ws.addAssembly(t);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "T");

      assertEquals(2, tm.columns().size());
      assertTrue(columnNamed(tm, "keep").visible());
      assertFalse(columnNamed(tm, "hide").visible());
   }

   private static WorksheetModel.ColumnModel columnNamed(WorksheetModel.TableModel t, String name) {
      return t.columns().stream().filter(c -> name.equals(c.name())).findFirst().orElseThrow();
   }

   /**
    * A plain table has no sources, and must not be confused with a composite whose sources simply
    * were not reported — which is exactly the ambiguity this field exists to remove.
    */
   @Test
   void plainTableReportsNoSourcesAndNoCompositeFields() {
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, "T", "col"));

      WorksheetModel.TableModel t = tableNamed(read(ws), "T");

      assertTrue(t.sources().isEmpty());
      assertNull(t.concatType());
      assertNull(t.concatDistinct());
      assertNull(t.concatCompatible());
      assertNull(t.autoUpdate());
   }

   /**
    * What the agent actually receives on the wire. A {@code null} field tells an LLM nothing that an
    * absent field does not, and there are three of them on every plain table; an <em>empty list</em>
    * is a real answer ("built on nothing", "no predicates") and has to survive, which is why the
    * model asks for {@code NON_NULL} and not {@code NON_EMPTY}.
    */
   @Test
   void serializedModelOmitsNullFieldsButKeepsEmptyLists() throws Exception {
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, "T", "col"));

      String json = new com.fasterxml.jackson.databind.ObjectMapper()
         .writeValueAsString(read(ws));

      assertFalse(json.contains("concatType"), json);
      assertFalse(json.contains("concatDistinct"), json);
      assertFalse(json.contains("concatCompatible"), json);
      assertFalse(json.contains("autoUpdate"), json);
      assertFalse(json.contains("aggregates"), json);
      assertTrue(json.contains("\"sources\":[]"), json);
      assertTrue(json.contains("\"joins\":[]"), json);
   }

   /**
    * A rotate has exactly one source but is <em>not</em> a {@code CompositeTableAssembly} — it
    * extends {@code ComposedTableAssembly} directly, as does an unpivot. A source lookup written
    * against composites and mirrors alone reports both as having no sources at all, which is the
    * ambiguity this field exists to remove, on table types {@code add_rotate} / {@code add_unpivot}
    * let an agent create.
    */
   @Test
   void rotatedTableReportsItsSource() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly base = TestWorksheets.tableWithColumns(ws, "BASE", "col");
      ws.addAssembly(base);
      ws.addAssembly(new RotatedTableAssembly(ws, "R", base));

      WorksheetModel.TableModel r = tableNamed(read(ws), "R");

      assertEquals("ROTATED", r.type());
      assertEquals(List.of("BASE"), r.sources());
      assertNull(r.autoUpdate());
   }

   @Test
   void unpivotTableReportsItsSource() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly base = TestWorksheets.tableWithColumns(ws, "BASE", "a", "b");
      ws.addAssembly(base);
      ws.addAssembly(new UnpivotTableAssembly(ws, "P", base));

      WorksheetModel.TableModel p = tableNamed(read(ws), "P");

      assertEquals("UNPIVOT", p.type());
      assertEquals(List.of("BASE"), p.sources());
      assertNull(p.autoUpdate());
   }

   /**
    * A concatenation holds one operator per adjacent pair and Composer sets the operation per
    * connection, so {@code A UNION B MINUS C} is a legal worksheet. Reporting the first pair's
    * operation as though it described the whole assembly hands the caller a confidently wrong
    * answer about row semantics — worse than reporting nothing, since the caller cannot tell it is
    * wrong.
    */
   @Test
   void concatenationWithDifferentOperationPerPairReportsMixed() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);
      ws.addAssembly(concat(ws, "X",
         new int[]{ TableAssemblyOperator.UNION, TableAssemblyOperator.MINUS }, a, b, c));

      WorksheetModel.TableModel x = tableNamed(read(ws), "X");

      assertEquals(List.of("A", "B", "C"), x.sources());
      assertEquals("MIXED", x.concatType());
   }

   /**
    * Mirrors {@link #concatenationReportsItsSubtablesInOrder} for the {@code concatDistinct} field:
    * one value per adjacent pair, reported when every pair agrees.
    */
   @Test
   void concatenationReportsConcatDistinctWhenPairsAgree() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);
      ws.addAssembly(concatWithDistinct(ws, "U", new boolean[]{ true, true }, a, b, c));

      assertEquals(Boolean.TRUE, tableNamed(read(ws), "U").concatDistinct());
   }

   /**
    * Unlike {@code concatType}, there is no {@code "MIXED"} sentinel for a boolean field --
    * disagreement reads the same as "not present": {@code null}.
    */
   @Test
   void concatenationReportsNullConcatDistinctWhenPairsDisagree() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);
      ws.addAssembly(concatWithDistinct(ws, "X", new boolean[]{ true, false }, a, b, c));

      assertNull(tableNamed(read(ws), "X").concatDistinct());
   }

   /** One distinct flag per adjacent pair, so a mixed concatenation can be built. */
   private static ConcatenatedTableAssembly concatWithDistinct(Worksheet ws, String name,
                                                               boolean[] distinctFlags,
                                                               TableAssembly... sources)
   {
      TableAssemblyOperator[] operators = new TableAssemblyOperator[sources.length - 1];

      for(int i = 0; i < operators.length; i++) {
         TableAssemblyOperator top = new TableAssemblyOperator();
         TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
         op.setOperation(TableAssemblyOperator.UNION);
         op.setDistinct(distinctFlags[i]);
         top.addOperator(op);
         operators[i] = top;
      }

      return new ConcatenatedTableAssembly(ws, name, sources, operators);
   }

   /**
    * Sources are combined by position, so a pair that lines up numerically but not by type produces
    * a column carrying two unrelated kinds of value. Composer computes exactly this predicate into
    * a non-blocking warning ({@code ConcatenatedTableAssemblyModel.concatenationWarning}); without
    * it on the read model, an agent cannot see the problem in a concatenation it did not create,
    * since {@code add_concatenation} now refuses to build one.
    */
   @Test
   void concatenationReportsWhetherItsSourcesLineUpByType() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ((ColumnRef) c.getColumnSelection(false).getAttribute("col"))
         .setDataType(inetsoft.uql.schema.XSchema.INTEGER);
      // The public selection holds clones taken when the private one was installed, and it is the
      // public selection the compatibility check reads — so it has to be regenerated for the new
      // type to reach it.
      c.setColumnSelection(c.getColumnSelection(false), false);
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);
      ws.addAssembly(concat(ws, "OK", TableAssemblyOperator.UNION, a, b));
      ws.addAssembly(concat(ws, "BAD", TableAssemblyOperator.UNION, a, c));

      WorksheetModel m = read(ws);

      assertEquals(Boolean.TRUE, tableNamed(m, "OK").concatCompatible());
      assertEquals(Boolean.FALSE, tableNamed(m, "BAD").concatCompatible());
   }

   /**
    * {@code date} and {@code timeInstant} used to be folded into one "date bucket" by
    * {@code AssetUtil.isMergeable}, so a concatenation pairing them read back as compatible even
    * though a later source's time-of-day is silently lost through the concatenation's declared
    * column type (there is no date-widening step the way {@code XSchema.mergeNumericType} widens
    * numeric pairs). {@code concatCompatible} must report {@code FALSE} for such a pairing, while
    * still reporting {@code TRUE} for a same-type pairing.
    */
   @Test
   void concatenationReportsDateAndTimeInstantAsIncompatible() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "col");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "col");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "col");
      ((ColumnRef) a.getColumnSelection(false).getAttribute("col"))
         .setDataType(inetsoft.uql.schema.XSchema.TIME_INSTANT);
      a.setColumnSelection(a.getColumnSelection(false), false);
      ((ColumnRef) b.getColumnSelection(false).getAttribute("col"))
         .setDataType(inetsoft.uql.schema.XSchema.TIME_INSTANT);
      b.setColumnSelection(b.getColumnSelection(false), false);
      ((ColumnRef) c.getColumnSelection(false).getAttribute("col"))
         .setDataType(inetsoft.uql.schema.XSchema.DATE);
      c.setColumnSelection(c.getColumnSelection(false), false);
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);
      ws.addAssembly(concat(ws, "SAME_TYPE", TableAssemblyOperator.UNION, a, b));
      ws.addAssembly(concat(ws, "MIXED_TYPE", TableAssemblyOperator.UNION, a, c));

      WorksheetModel m = read(ws);

      assertEquals(Boolean.TRUE, tableNamed(m, "SAME_TYPE").concatCompatible());
      assertEquals(Boolean.FALSE, tableNamed(m, "MIXED_TYPE").concatCompatible());
   }

   @Test
   void tableTypeDistinguishesSnapshotFromEditableEmbedded() {
      // SnapshotEmbeddedTableAssembly extends EmbeddedTableAssembly, so the snapshot branch has
      // to run first. Reported as plain "EMBEDDED", an agent had no way to tell before a write
      // that edit_cell/insert_row/delete_row would be refused on this table.
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, "E", "col"));
      ws.addAssembly(TestWorksheets.snapshotTableWithColumns(ws, "S", "col"));
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      WorksheetModel m = new WorksheetReadService().read(rws);

      assertEquals("EMBEDDED",
         typeOf(m, "E"), "a plain embedded table must keep its existing type name");
      assertEquals("EMBEDDED_SNAPSHOT",
         typeOf(m, "S"), "a snapshot must not be collapsed into EMBEDDED");
   }

   private static String typeOf(WorksheetModel m, String name) {
      return m.tables().stream()
         .filter(t -> name.equals(t.name()))
         .findFirst()
         .orElseThrow()
         .type();
   }

   // -------------------------------------------------------------------------
   // Worksheet properties
   // -------------------------------------------------------------------------

   @Test
   void readPropertiesReturnsTheWorksheetInfoValues() {
      Worksheet ws = new Worksheet();
      WorksheetInfo winfo = ws.getWorksheetInfo();
      winfo.setAlias("Quarterly revenue");
      winfo.setDescription("Set by the agent");

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "Folder/ws1", null);
      entry.setAlias("entry alias");
      entry.setProperty("description", "entry description");
      entry.setReportDataSource(true);

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(rws.getEntry()).thenReturn(entry);

      WorksheetPropertiesModel p = new WorksheetReadService().readProperties(rws);

      assertEquals("ws1", p.name());
      assertEquals("Quarterly revenue", p.alias(),
         "WorksheetInfo wins over the AssetEntry -- that is the side the properties POST writes, "
            + "and the side the Composer dialog reads first");
      assertEquals("Set by the agent", p.description());
      assertTrue(p.dataSource());
   }

   @Test
   void readPropertiesFallsBackToTheAssetEntryWhenWorksheetInfoIsUnset() {
      Worksheet ws = new Worksheet();
      assertNull(ws.getWorksheetInfo().getAlias(), "precondition: nothing set on WorksheetInfo");

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "Folder/ws2", null);
      entry.setAlias("entry alias");
      entry.setProperty("description", "entry description");
      // Set explicitly to the non-default value: isReportDataSource() reads true whenever the
      // property is absent, so only an explicit false proves the flag is read rather than assumed.
      entry.setReportDataSource(false);

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(rws.getEntry()).thenReturn(entry);

      WorksheetPropertiesModel p = new WorksheetReadService().readProperties(rws);

      assertEquals("ws2", p.name());
      assertEquals("entry alias", p.alias());
      assertEquals("entry description", p.description());
      assertFalse(p.dataSource());
   }

   // The write tools set description, maxRows, distinct, mode and position, and none of them came
   // back in the model -- so a caller could not tell a working write from a dropped one. That is
   // what left L1 case 1.19 unable to round-trip and 1.16 unable to verify a position at all.

   @Test
   void reportsTheTablePropertiesTheWriteToolsSet() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "col");
      t.setDescription("what this table is for");
      t.setMaxRows(25);
      t.setDistinct(true);
      t.setSQLMergeable(false);
      ws.addAssembly(t);

      WorksheetModel.TableModel m = tableNamed(read(ws), "T");

      assertEquals("what this table is for", m.description());
      assertEquals(Integer.valueOf(25), m.maxRows());
      assertTrue(m.distinct());
      assertFalse(m.mergeable());
   }

   /**
    * -1 is how the assembly stores "unlimited", and reporting it verbatim would read back as a
    * real limit of -1. 0 is the same unlimited, not a limit of zero rows -- the engine applies a
    * limit only when it is positive -- so everything {@code <= 0} reports null.
    *
    * <p>What this asserts holds only with no global cap configured, which is this suite's state:
    * getMaxRows() runs the stored value through Util.getQueryLocalRuntimeMaxrow, so with
    * query.runtime.maxrow or an organization row limit set, a table stored as unlimited reports
    * that cap instead of null. The read is deliberately the effective limit -- the Composer's own
    * dialog shows the same number -- so this is the documented behaviour, not a gap. Asserting the
    * capped case would mean mutating global state from a unit test; it is verifiable on a
    * configured server.
    */
   @Test
   void anUnlimitedRowLimitIsReportedAsNullRatherThanMinusOne() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "col");
      t.setMaxRows(-1);
      ws.addAssembly(t);

      assertNull(tableNamed(read(ws), "T").maxRows());
   }

   @Test
   void reportsThePixelOffsetSoAPositionWriteCanBeVerified() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "col");
      t.setPixelOffset(new Point(120, 340));
      ws.addAssembly(t);

      WorksheetModel.TableModel m = tableNamed(read(ws), "T");

      assertEquals(Integer.valueOf(120), m.x());
      assertEquals(Integer.valueOf(340), m.y());
   }

   /**
    * Mode has no field of its own -- set_table_mode writes liveData, runtime and editMode per mode,
    * so the read derives it from the same three. It reports the state the table is in, which is not
    * always the word that was written: see tableMode's own note.
    */
   @Test
   void derivesTheDisplayModeFromTheFlagsSetTableModeWrites() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "col");
      ws.addAssembly(t);

      t.setEditMode(true);
      assertEquals("edit", tableNamed(read(ws), "T").mode());

      t.setEditMode(false);
      t.setLiveData(true);
      t.setRuntime(true);
      assertEquals("live", tableNamed(read(ws), "T").mode());

      t.setRuntime(false);
      assertEquals("detail", tableNamed(read(ws), "T").mode());

      t.setLiveData(false);
      assertEquals("full", tableNamed(read(ws), "T").mode());
   }

   /** Both directions, since a one-sided assertion would pass against a hardcoded {@code false}. */
   @Test
   void reportsWhetherTheTableIsExposedToViewsheets() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "col");
      ws.addAssembly(t);

      t.setVisibleTable(true);
      assertTrue(tableNamed(read(ws), "T").visibleInViewsheet());

      t.setVisibleTable(false);
      assertFalse(tableNamed(read(ws), "T").visibleInViewsheet());
   }

   // ---------------------------------------------------------------------------
   // Named groups (Bug #76097 review follow-up)
   // ---------------------------------------------------------------------------

   private static DefaultNamedGroupAssembly namedGroup(
      Worksheet ws, String name, SourceInfo attachedSource, DataRef attachedAttribute,
      String groupName, WorksheetMutationSupport.GroupMapping mapping) throws Exception
   {
      NamedGroupInfo ngi = new NamedGroupInfo();
      ngi.setOthers(XConstants.LEAVE_OTHERS);
      DataRef conditionRef = attachedAttribute != null ? attachedAttribute
         : new BaseField("this");
      ngi.setGroupCondition(groupName,
         WorksheetMutationSupport.buildGroupConditionList(XSchema.STRING, conditionRef, mapping, ws));

      DefaultNamedGroupAssembly assembly = new DefaultNamedGroupAssembly(ws, name);
      assembly.setNamedGroupInfo(ngi);

      if(attachedAttribute != null) {
         assembly.setAttachedType(AttachedAssembly.COLUMN_ATTACHED);
         assembly.setAttachedSource(attachedSource);
         assembly.setAttachedAttribute(attachedAttribute);
      }
      else {
         assembly.setAttachedType(AttachedAssembly.DATA_TYPE_ATTACHED);
         assembly.setAttachedDataType(XSchema.STRING);
      }

      ws.addAssembly(assembly);
      return assembly;
   }

   private static WorksheetModel.NamedGroupModel namedGroupNamed(WorksheetModel m, String name) {
      return m.namedGroups().stream().filter(g -> name.equals(g.name())).findFirst().orElseThrow();
   }

   @Test
   void readsWorksheetTableAttachedGroupAsTableColumnNotDatasourceScoped() throws Exception {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "State"));
      col.setDataType(XSchema.STRING);
      SourceInfo attachedSource = new SourceInfo(SourceInfo.ASSET, null, "Customer1");
      namedGroup(ws, "StateNGroup", attachedSource, col, "N",
         new WorksheetMutationSupport.GroupMapping("N", List.of("N"), "STARTING_WITH"));

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "StateNGroup");
      assertEquals("Customer1", ng.table());
      assertEquals("State", ng.column());
      assertNull(ng.datasource());
      assertNull(ng.logicalModel());
      assertNull(ng.sourceTable());
      assertNull(ng.attribute());
      assertEquals("STARTING_WITH", ng.groupMappings().get(0).operation());
   }

   @Test
   void readsLogicalModelScopedGroupAsDatasourceNotTableColumn() throws Exception {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef("Customer", "State"));
      col.setDataType(XSchema.STRING);
      SourceInfo attachedSource = new SourceInfo(SourceInfo.MODEL, "Examples/Orders", "Order Model");
      namedGroup(ws, "State N Group", attachedSource, col, "N",
         new WorksheetMutationSupport.GroupMapping("N", List.of("NJ", "NY", "NV")));

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "State N Group");
      assertNull(ng.table());
      assertNull(ng.column());
      assertEquals("Examples/Orders", ng.datasource());
      assertEquals("Order Model", ng.logicalModel());
      assertEquals("Customer", ng.sourceTable());
      assertEquals("State", ng.attribute());
      // No operation given at creation -- must round-trip as explicit equality, not be silently
      // omitted (which would look identical to "couldn't be determined").
      assertEquals("EQUAL_TO", ng.groupMappings().get(0).operation());
   }

   @Test
   void readsPhysicalTableScopedGroupAsDatasourceWithNoLogicalModel() throws Exception {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "STATE"));
      col.setDataType(XSchema.STRING);
      SourceInfo attachedSource = new SourceInfo(SourceInfo.PHYSICAL_TABLE, "MyDatasource", "SA.CUSTOMERS");
      namedGroup(ws, "PhysGroup", attachedSource, col, "N",
         new WorksheetMutationSupport.GroupMapping("N", List.of("N"), "STARTING_WITH"));

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "PhysGroup");
      assertNull(ng.table());
      assertNull(ng.column());
      assertEquals("MyDatasource", ng.datasource());
      assertNull(ng.logicalModel());
      assertEquals("SA.CUSTOMERS", ng.sourceTable());
      assertEquals("STATE", ng.attribute());
   }

   @Test
   void readsTypeAttachedGroupWithTypeAndNoStaleSource() throws Exception {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "CITY"));
      col.setDataType(XSchema.STRING);
      SourceInfo src = new SourceInfo(SourceInfo.PHYSICAL_TABLE, "Examples/Orders", "SA.CUSTOMERS");
      DefaultNamedGroupAssembly g = namedGroup(ws, "G", src, col, "Low",
         new WorksheetMutationSupport.GroupMapping("Low", List.of("1")));
      // saved-worksheet shape: type mode written over a column attachment without clearing it
      g.setAttachedType(AttachedAssembly.DATA_TYPE_ATTACHED);
      g.setAttachedDataType(XSchema.INTEGER);

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "G");
      assertEquals(XSchema.INTEGER, ng.type());
      assertNull(ng.datasource());
      assertNull(ng.sourceTable());
      assertNull(ng.attribute());
      assertNull(ng.table());
      assertNull(ng.column());
   }

   @Test
   void readsColumnAttachedGroupWithoutStaleType() throws Exception {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "CITY"));
      col.setDataType(XSchema.STRING);
      SourceInfo src = new SourceInfo(SourceInfo.PHYSICAL_TABLE, "Examples/Orders", "SA.CUSTOMERS");
      DefaultNamedGroupAssembly g = namedGroup(ws, "G", src, col, "N",
         new WorksheetMutationSupport.GroupMapping("N", List.of("N")));
      g.setAttachedDataType(XSchema.INTEGER);

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "G");
      assertNull(ng.type());
      assertEquals("SA.CUSTOMERS", ng.sourceTable());
      assertEquals("CITY", ng.attribute());
   }

   @Test
   void readsNegatedEqualityOperationOnStandaloneGroup() throws Exception {
      Worksheet ws = new Worksheet();
      namedGroup(ws, "NotNYNJ", null, null, "NotNYNJ",
         new WorksheetMutationSupport.GroupMapping("NotNYNJ", List.of("NY", "NJ"), "!="));

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "NotNYNJ");
      assertNull(ng.table());
      assertNull(ng.datasource());
      assertEquals("NOT_ONE_OF", ng.groupMappings().get(0).operation());
   }

   /**
    * PR #4765 review follow-up: {@code add_named_group}'s own vocabulary can never create a
    * negated {@code STARTING_WITH}/{@code CONTAINS}/{@code LIKE}/{@code BETWEEN}/comparison (there
    * is no {@code NOT_STARTING_WITH} etc.), but a human can, via the Composer's general condition
    * editor ({@code Condition.isNegatedChangeable()} is unconditionally {@code true}) -- and
    * {@code readNamedGroup} runs over every {@code DefaultNamedGroupAssembly} in the worksheet,
    * not just wizard-created ones. Reporting the positive string for such a condition would
    * silently flip its meaning if read back and fed into add_named_group/edit_named_group, so
    * {@code operation} must come back {@code null} ("can't be expressed") rather than
    * {@code "STARTING_WITH"}.
    */
   @Test
   void readsNullOperationForNegatedStartingWithBeyondThisVocabulary() {
      Worksheet ws = new Worksheet();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "State"));
      col.setDataType(XSchema.STRING);

      Condition c = new Condition(XSchema.STRING);
      c.setOperation(XCondition.STARTING_WITH);
      c.setNegated(true);
      c.addValue("N");
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(col, c, 0));

      NamedGroupInfo ngi = new NamedGroupInfo();
      ngi.setOthers(XConstants.LEAVE_OTHERS);
      ngi.setGroupCondition("NotN", conds);

      DefaultNamedGroupAssembly assembly = new DefaultNamedGroupAssembly(ws, "HumanMadeGroup");
      assembly.setNamedGroupInfo(ngi);
      assembly.setAttachedType(AttachedAssembly.COLUMN_ATTACHED);
      assembly.setAttachedSource(new SourceInfo(SourceInfo.ASSET, null, "Customer1"));
      assembly.setAttachedAttribute(col);
      ws.addAssembly(assembly);

      WorksheetModel.NamedGroupModel ng = namedGroupNamed(read(ws), "HumanMadeGroup");
      assertNull(ng.groupMappings().get(0).operation(),
         "a negated STARTING_WITH has no round-trippable operation string and must not be " +
            "reported as the plain positive one");
   }

   // Bug #76730 WBS-050: readJoins() skips any operator whose leftTable/rightTable is null,
   // which is exactly what addCrossJoin()/addMergeJoin() left unset before that fix, so both
   // join subtypes reported an empty joins list with no way to tell them apart. No change was
   // needed in this class — op.getName() already distinguishes "CROSS_JOIN"/"MERGE_JOIN" — so
   // these tests build the join assembly directly with the table names populated on the
   // operator, matching what the fixed WorksheetEditService now produces.

   @Test
   void readJoinsReportsCrossJoinEdgeWithSubtype() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "id");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "id");
      ws.addAssembly(a);
      ws.addAssembly(b);

      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setLeftTable("A");
      op.setRightTable("B");
      op.setOperation(TableAssemblyOperator.CROSS_JOIN);
      TableAssemblyOperator top = new TableAssemblyOperator();
      top.addOperator(op);

      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "CJ", new TableAssembly[]{ a, b }, new TableAssemblyOperator[]{ top });
      ws.addAssembly(join);

      WorksheetModel.TableModel tm = read(ws).tables().stream()
         .filter(t -> "CJ".equals(t.name())).findFirst().orElseThrow();
      assertEquals(1, tm.joins().size());
      WorksheetModel.JoinModel jm = tm.joins().get(0);
      assertEquals("A", jm.leftTable());
      assertEquals("B", jm.rightTable());
      assertNull(jm.leftKey());
      assertNull(jm.rightKey());
      assertEquals("CROSS_JOIN", jm.op());
   }

   @Test
   void readJoinsReportsMergeJoinEdgeWithSubtype() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "id");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "id");
      ws.addAssembly(a);
      ws.addAssembly(b);

      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setLeftTable("A");
      op.setRightTable("B");
      op.setOperation(TableAssemblyOperator.MERGE_JOIN);
      TableAssemblyOperator top = new TableAssemblyOperator();
      top.addOperator(op);

      MergeJoinTableAssembly join = new MergeJoinTableAssembly(
         ws, "MJ", new TableAssembly[]{ a, b }, new TableAssemblyOperator[]{ top });
      ws.addAssembly(join);

      WorksheetModel.TableModel tm = read(ws).tables().stream()
         .filter(t -> "MJ".equals(t.name())).findFirst().orElseThrow();
      assertEquals(1, tm.joins().size());
      WorksheetModel.JoinModel jm = tm.joins().get(0);
      assertEquals("A", jm.leftTable());
      assertEquals("B", jm.rightTable());
      assertNull(jm.leftKey());
      assertNull(jm.rightKey());
      assertEquals("MERGE_JOIN", jm.op());
   }

   // Bug #76788 WBS-067: unlike WBS-050's addCrossJoin()/addMergeJoin() (the plugin's own
   // join-creation paths, which do call setLeftTable/setRightTable), the native Composer UI's
   // MergeJoinService/CrossJoinService never populate an Operator's own leftTable/rightTable
   // fields -- they rely entirely on the assembly's operator map key, which the Operator object
   // itself never sees. readJoins() silently dropped every such join. The fix falls back to the
   // assembly's own getTableNames() only when both fields are null AND there are exactly 2
   // source tables -- the only case where that positional guess cannot mismatch a non-adjacent
   // edge (see bug-76788-WBS-067's diagnosis/refutation).

   @Test
   void readJoinsFallsBackToTableNamesForNativeUiMergeJoinWithNullOperatorFields() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "id");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "id");
      ws.addAssembly(a);
      ws.addAssembly(b);

      // Matches what MergeJoinService.concatenateTable actually builds: setOperation() only,
      // leftTable/rightTable left null.
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(TableAssemblyOperator.MERGE_JOIN);
      TableAssemblyOperator top = new TableAssemblyOperator();
      top.addOperator(op);

      MergeJoinTableAssembly join = new MergeJoinTableAssembly(
         ws, "MJ", new TableAssembly[]{ a, b }, new TableAssemblyOperator[]{ top });
      ws.addAssembly(join);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "MJ");
      assertEquals(1, tm.joins().size());
      WorksheetModel.JoinModel jm = tm.joins().get(0);
      assertEquals("A", jm.leftTable());
      assertEquals("B", jm.rightTable());
      assertEquals("MERGE_JOIN", jm.op());
   }

   @Test
   void readJoinsReportsBothEdgesForThreeTableJoinWithNonAdjacentPairing() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "id");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "id");
      EmbeddedTableAssembly c = TestWorksheets.tableWithColumns(ws, "C", "id");
      ws.addAssembly(a);
      ws.addAssembly(b);
      ws.addAssembly(c);

      // InnerJoinService always populates leftTable/rightTable on every Operator it builds, so
      // both pairs here are fully populated -- this must pass identically before and after the
      // fix, since canFallbackByPosition is false for a 3-source assembly.
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[]{ a, b, c },
         new TableAssemblyOperator[]{
            innerJoinOperator("A", "B"), innerJoinOperator("B", "C") });
      // Table C is actually joined to A, not to B: re-key the second pair to (A, C), matching
      // how InnerJoinService.concatenateTable can attach a new table to any existing table, not
      // just the most-recently-added one.
      join.removeOperator("B", "C");
      join.setOperator("A", "C", innerJoinOperator("A", "C"));
      ws.addAssembly(join);

      WorksheetModel.TableModel tm = tableNamed(read(ws), "J");
      assertEquals(2, tm.joins().size());
      assertTrue(tm.joins().stream()
         .anyMatch(j -> "A".equals(j.leftTable()) && "B".equals(j.rightTable())));
      assertTrue(tm.joins().stream()
         .anyMatch(j -> "A".equals(j.leftTable()) && "C".equals(j.rightTable())));
   }

   @Test
   void joinKeysAreReportedByTheirVisibleColumnName() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "ID", "QUANTITY");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "ID", "QUANTITY");
      ws.addAssembly(a);
      ws.addAssembly(b);

      TableAssemblyOperator top = innerJoinOperator("A", "B");
      TableAssemblyOperator.Operator op = top.getOperators()[0];
      op.setLeftAttribute(aliased("QUANTITY", "PRODUCT_QTY"));
      op.setRightAttribute(aliased("QUANTITY", "B_QTY"));
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[]{ a, b }, new TableAssemblyOperator[]{ top });
      // the constructor re-validates attributes; re-apply the post-validation (aliased) refs
      TableAssemblyOperator.Operator stored = join.getOperator("A", "B").getOperators()[0];
      stored.setLeftAttribute(aliased("QUANTITY", "PRODUCT_QTY"));
      stored.setRightAttribute(aliased("QUANTITY", "B_QTY"));
      ws.addAssembly(join);

      WorksheetModel.JoinModel jm = tableNamed(read(ws), "J").joins().get(0);
      assertEquals("PRODUCT_QTY", jm.leftKey());
      assertEquals("B_QTY", jm.rightKey());
   }

   @Test
   void joinKeysFallBackToTheAttributeWhenThereIsNoAlias() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly a = TestWorksheets.tableWithColumns(ws, "A", "ID", "QUANTITY");
      EmbeddedTableAssembly b = TestWorksheets.tableWithColumns(ws, "B", "ID", "QUANTITY");
      ws.addAssembly(a);
      ws.addAssembly(b);

      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[]{ a, b },
         new TableAssemblyOperator[]{ innerJoinOperator("A", "B") });
      TableAssemblyOperator.Operator stored = join.getOperator("A", "B").getOperators()[0];
      stored.setLeftAttribute(new AttributeRef(null, "ID"));
      stored.setRightAttribute(new ColumnRef(new AttributeRef(null, "QUANTITY")));
      ws.addAssembly(join);

      WorksheetModel.JoinModel jm = tableNamed(read(ws), "J").joins().get(0);
      assertEquals("ID", jm.leftKey());
      assertEquals("QUANTITY", jm.rightKey());
   }

   @Test
   void sortsAreReportedByTheirVisibleColumnName() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "QUANTITY", "ID");
      SortInfo si = new SortInfo();
      SortRef renamed = new SortRef(aliased("QUANTITY", "PRODUCT_QTY"));
      renamed.setOrder(XConstants.SORT_DESC);
      si.addSort(renamed);
      SortRef plain = new SortRef(new ColumnRef(new AttributeRef(null, "ID")));
      plain.setOrder(XConstants.SORT_ASC);
      si.addSort(plain);
      t.setSortInfo(si);
      ws.addAssembly(t);

      List<WorksheetModel.SortModel> sorts = tableNamed(read(ws), "T").sorts();
      assertEquals("PRODUCT_QTY", sorts.get(0).field());
      assertEquals("DESC", sorts.get(0).order());
      assertEquals("ID", sorts.get(1).field());
   }

   @Test
   void preConditionFieldIsReportedByTheVisibleColumnName() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "QUANTITY");
      ConditionList cl = new ConditionList();
      Condition c = new Condition(XSchema.INTEGER);
      c.setOperation(XCondition.EQUAL_TO);
      c.addValue(1);
      cl.append(new ConditionItem(aliased("QUANTITY", "PRODUCT_QTY"), c, 0));
      t.setPreConditionList(cl);
      ws.addAssembly(t);

      assertEquals("PRODUCT_QTY", tableNamed(read(ws), "T").preConditions().get(0).field());
   }

   @Test
   void postConditionFieldKeepsTheAggregateSourceColumn() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "QUANTITY");
      AggregateRef agg = new AggregateRef(aliased("QUANTITY", "TOTAL"), AggregateFormula.SUM);
      AggregateInfo ai = new AggregateInfo();
      ai.addAggregate(agg);
      t.setAggregateInfo(ai);
      ConditionList cl = new ConditionList();
      Condition c = new Condition(XSchema.INTEGER);
      c.setOperation(XCondition.GREATER_THAN);
      c.addValue(1);
      cl.append(new ConditionItem(agg, c, 0));
      t.setPostConditionList(cl);
      ws.addAssembly(t);

      assertEquals("QUANTITY", tableNamed(read(ws), "T").postConditions().get(0).field());
   }

   // Bug #79734: the grouped table's output column types must not depend on whether the public
   // selection was last rebuilt from AggregateInfo (Sum double) or from an executed result
   // (Sum over an integer column integer).
   @Test
   void aggregateColumnTypesAreStableAcrossExecutedSelection() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, "T", "company", "stock", "id");

      for(String col : List.of("stock", "id")) {
         ((ColumnRef) t.getColumnSelection(false).getAttribute(col)).setDataType(XSchema.INTEGER);
      }

      ((ColumnRef) t.getColumnSelection(false).getAttribute("company"))
         .setDataType(XSchema.STRING);
      ws.addAssembly(t);
      WorksheetMutationSupport.applyAggregateInfo(t,
         List.of(new WorksheetMutationSupport.GroupSpec("company")),
         List.of(new WorksheetMutationSupport.AggregateSpec("stock", "SUM", null),
                 new WorksheetMutationSupport.AggregateSpec("id", "COUNT", null)));

      Map<String, String> before = columnTypes(read(ws));
      assertEquals(XSchema.STRING, before.get("company"));
      assertEquals(XSchema.DOUBLE, before.get("stock"));
      assertEquals(AggregateFormula.getFormula("COUNT").getDataType(), before.get("id"));

      // simulate the executed result: every output column comes back as an integer
      ColumnSelection pub = t.getColumnSelection(true);

      for(int i = 0; i < pub.getAttributeCount(); i++) {
         ColumnRef c = (ColumnRef) pub.getAttribute(i);

         if(!"company".equals(c.getAttribute())) {
            c.setDataType(XSchema.INTEGER);
         }
      }

      assertEquals(before, columnTypes(read(ws)));
   }

   private static Map<String, String> columnTypes(WorksheetModel m) {
      Map<String, String> types = new HashMap<>();
      tableNamed(m, "T").columns().forEach(c -> types.put(c.name(), c.type()));
      return types;
   }

   private static ColumnRef aliased(String attribute, String alias) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, attribute));
      ref.setAlias(alias);
      return ref;
   }

   private static TableAssemblyOperator innerJoinOperator(String left, String right) {
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setLeftTable(left);
      op.setRightTable(right);
      op.setOperation(TableAssemblyOperator.INNER_JOIN);
      TableAssemblyOperator top = new TableAssemblyOperator();
      top.addOperator(op);
      return top;
   }

   // Bug #83351: a table can be built with more columns than the organization's column limit and
   // nothing in the table says so, so the model carries the limit for the reader to compare.
   @Test
   void carriesTheOrganizationColumnLimit() {
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, "T", "a", "b"));
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      try(MockedStatic<Util> util = mockStatic(Util.class)) {
         util.when(Util::getOrganizationMaxColumn).thenReturn(200);

         WorksheetModel m = new WorksheetReadService().read(rws);

         assertEquals(200, m.maxColumns());
      }
   }

   @Test
   void omitsTheColumnLimitWhenTheSettingIsNotANumber() {
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, "T", "a", "b"));
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      try(MockedStatic<Util> util = mockStatic(Util.class)) {
         util.when(Util::getOrganizationMaxColumn).thenThrow(new NumberFormatException("abc"));

         WorksheetModel m = new WorksheetReadService().read(rws);

         assertNull(m.maxColumns());
         assertEquals(1, m.tables().size());
      }
   }
}
