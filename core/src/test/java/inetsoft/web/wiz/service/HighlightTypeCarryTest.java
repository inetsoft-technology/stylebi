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

import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.ColumnHighlight;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.web.vswizard.handler.SyncChartHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * A highlight must survive a changeType switch between a chart, a table and a crosstab. A chart keys a
 * highlight to its binding refs, a table or crosstab to a cell path, so the rule is carried by the
 * fields it was on ({@link HighlightTypeCarry}). Before this, only chart to chart was carried and the
 * other switches dropped the highlight silently.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class HighlightTypeCarryTest {
   private WizVsService vsService;

   @BeforeEach
   void setUp() {
      vsService = mock(WizVsService.class);
      when(vsService.rebindConditionFieldsToViewColumns(any(), any())).thenCallRealMethod();
   }

   // ── fixtures ──────────────────────────────────────────────────────────────

   /** A highlight colouring cells where {@code field > 100}. */
   private static Highlight bigOn(String field) {
      Condition cond = new Condition();
      cond.addValue(100);
      cond.setOperation(XCondition.GREATER_THAN);
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(new ColumnRef(new AttributeRef(null, field)), cond, 0));
      ColumnHighlight highlight = new ColumnHighlight();
      highlight.setConditionGroup(conditions);
      highlight.setForeground(java.awt.Color.RED);
      return highlight;
   }

   private static HighlightGroup group(String name, Highlight highlight) {
      HighlightGroup group = new HighlightGroup();
      group.addHighlight(name, highlight);
      return group;
   }

   private static String conditionField(Highlight highlight) {
      return highlight.getConditionGroup().getConditionItem(0).getAttribute().getName();
   }

   private static VSChartAggregateRef measure(String column) {
      AttributeRef attribute = new AttributeRef(null, column);
      attribute.setDataType(XSchema.DOUBLE);
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new ColumnRef(attribute));
      ref.setFormulaValue("Sum");
      return ref;
   }

   private static VSChartDimensionRef dimension(String column) {
      AttributeRef attribute = new AttributeRef(null, column);
      attribute.setDataType(XSchema.STRING);
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setDataRef(new ColumnRef(attribute));
      ref.setDateLevelValue(String.valueOf(XConstants.NONE_DATE_GROUP));
      return ref;
   }

   private static VSChartInfo chart(VSChartDimensionRef dim, VSChartAggregateRef agg) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.addXField(dim);
      info.addYField(agg);
      return info;
   }

   private static ChartVSAssembly chartAssembly(VSChartInfo info) {
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      when(chart.getVSChartInfo()).thenReturn(info);
      return chart;
   }

   private static TableDataVSAssemblyInfo tableInfo(TableHighlightAttr attr) {
      TableDataVSAssemblyInfo info = mock(TableDataVSAssemblyInfo.class);
      when(info.getHighlightAttr()).thenReturn(attr);
      return info;
   }

   private static CrosstabVSAssembly crosstab(TableHighlightAttr attr) {
      TableDataVSAssemblyInfo info = tableInfo(attr);
      CrosstabVSAssembly crosstab = mock(CrosstabVSAssembly.class);
      when(crosstab.getVSAssemblyInfo()).thenReturn(info);
      return crosstab;
   }

   private static TableVSAssembly table(TableHighlightAttr attr) {
      TableDataVSAssemblyInfo info = tableInfo(attr);
      TableVSAssembly table = mock(TableVSAssembly.class);
      when(table.getVSAssemblyInfo()).thenReturn(info);
      return table;
   }

   private static TableDataPath summary(String... path) {
      return new TableDataPath(-1, TableDataPath.SUMMARY, XSchema.DOUBLE, path);
   }

   private static TableDataPath detail(String column) {
      return new TableDataPath(-1, TableDataPath.DETAIL, XSchema.DOUBLE, new String[] { column });
   }

   /** One header row, then data row 1 whose cells carry {@code paths} (column 0 first). */
   private static VSTableLens lens(int headerCols, TableDataPath... paths) {
      VSTableLens lens = mock(VSTableLens.class);
      when(lens.getHeaderRowCount()).thenReturn(1);
      when(lens.getHeaderColCount()).thenReturn(headerCols);
      when(lens.moreRows(anyInt())).thenAnswer(inv -> (int) inv.getArgument(0) <= 1);
      when(lens.getColCount()).thenReturn(paths.length);

      for(int c = 0; c < paths.length; c++) {
         when(lens.getTableDataPath(1, c)).thenReturn(paths[c]);
      }

      return lens;
   }

   private static ColumnSelection columns(String... names) {
      ColumnSelection cols = new ColumnSelection();

      for(String name : names) {
         ColumnRef col = new ColumnRef(new AttributeRef(null, name));
         col.setDataType(name.startsWith("State") ? XSchema.STRING : XSchema.DOUBLE);
         cols.addAttribute(col);
      }

      return cols;
   }

   // ── extract ───────────────────────────────────────────────────────────────

   @Test
   void extractsAChartRuleOnceWithEveryFieldItWasOn() {
      VSChartDimensionRef state = dimension("State");
      VSChartAggregateRef sales = measure("Sales");
      state.setHighlightGroup(group("Big", bigOn("Sum(Sales)")));
      sales.setHighlightGroup(group("Big", bigOn("Sum(Sales)")));

      List<HighlightTypeCarry.CarriedHighlight> carried =
         HighlightTypeCarry.extract(chartAssembly(chart(state, sales)));

      assertEquals(1, carried.size());
      assertEquals("Big", carried.get(0).name());
      assertEquals(Set.of("State", sales.getFullName()), carried.get(0).fields());
      assertFalse(carried.get(0).text());
   }

   @Test
   void extractsAChartDataLabelRuleAsText() {
      VSChartAggregateRef sales = measure("Sales");
      sales.setTextHighlightGroup(group("BigLabel", bigOn("Sum(Sales)")));

      List<HighlightTypeCarry.CarriedHighlight> carried =
         HighlightTypeCarry.extract(chartAssembly(chart(dimension("State"), sales)));

      assertEquals(1, carried.size());
      assertTrue(carried.get(0).text());
   }

   @Test
   void extractsACrosstabRuleByItsMeasure() {
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(summary("State", "Sum(Sales)"), group("Big", bigOn("Sum(Sales)")));

      List<HighlightTypeCarry.CarriedHighlight> carried = HighlightTypeCarry.extract(crosstab(attr));

      assertEquals(1, carried.size());
      assertEquals(Set.of("Sum(Sales)"), carried.get(0).fields());
   }

   @Test
   void extractsATableRuleByItsColumnAndARowRuleWithNoField() {
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(detail("Sales"), group("Big", bigOn("Sales")));
      attr.setHighlight(new TableDataPath(-1, TableDataPath.DETAIL), group("Row", bigOn("Sales")));

      List<HighlightTypeCarry.CarriedHighlight> carried = HighlightTypeCarry.extract(table(attr));

      assertEquals(2, carried.size());
      assertEquals(Set.of("Sales"), carried.get(0).fields());
      assertEquals(Set.of(), carried.get(1).fields());
   }

   @Test
   void hasHighlightSeesATableOrCrosstabRuleAndIgnoresAnEmptyAttr() {
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(detail("Sales"), group("Big", bigOn("Sales")));

      assertTrue(HighlightTypeCarry.hasHighlight(table(attr)));
      assertTrue(HighlightTypeCarry.hasHighlight(crosstab(attr)));
      assertFalse(HighlightTypeCarry.hasHighlight(table(new TableHighlightAttr())));
      assertFalse(HighlightTypeCarry.hasHighlight(crosstab(null)));
   }

   // ── table / crosstab → chart ──────────────────────────────────────────────

   @Test
   void crosstabRuleLandsOnTheChartMeasureOfTheSameField() {
      VSChartDimensionRef state = dimension("State");
      VSChartAggregateRef sales = measure("Sales");
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(summary("State", "Sum(Sales)"), group("Big", bigOn("Sum(Sales)")));

      int applied = HighlightTypeCarry.applyToChart(
         HighlightTypeCarry.extract(crosstab(attr)), chart(state, sales), vsService);

      assertEquals(1, applied);
      assertNotNull(sales.getHighlightGroup());
      assertEquals("Sum(Sales)", conditionField(sales.getHighlightGroup().getHighlight("Big")));
      assertNull(state.getHighlightGroup(), "a measure's rule stays off the dimension");
   }

   @Test
   void tableRuleOnABaseColumnIsRekeyedToTheChartAggregate() {
      VSChartAggregateRef sales = measure("Sales");
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(detail("Sales"), group("Big", bigOn("Sales")));

      int applied = HighlightTypeCarry.applyToChart(
         HighlightTypeCarry.extract(table(attr)), chart(dimension("State"), sales), vsService);

      assertEquals(1, applied);
      // The chart evaluates against "Sum(Sales)"; a condition left on "Sales" would never match.
      assertEquals(sales.getFullName(), conditionField(sales.getHighlightGroup().getHighlight("Big")));
   }

   @Test
   void ruleWhoseConditionNamesAFieldTheChartLacksIsNotCarried() {
      VSChartAggregateRef sales = measure("Sales");
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(summary("State", "Sum(Sales)"), group("Big", bigOn("Sum(Discount)")));

      int applied = HighlightTypeCarry.applyToChart(
         HighlightTypeCarry.extract(crosstab(attr)), chart(dimension("State"), sales), vsService);

      assertEquals(0, applied);
      assertNull(sales.getHighlightGroup());
   }

   // ── chart → crosstab ──────────────────────────────────────────────────────

   @Test
   void chartRuleLandsOnTheCrosstabSummaryCellsOfItsMeasure() {
      VSChartAggregateRef sales = measure("Sales");
      sales.setHighlightGroup(group("Big", bigOn(sales.getFullName())));
      TableDataPath salesCell = summary("State", "Sum(Sales)");
      TableDataPath profitCell = summary("State", "Sum(Profit)");
      VSTableLens lens = lens(1, new TableDataPath(-1, TableDataPath.GROUP_HEADER, XSchema.STRING,
                                                    new String[] { "State" }), salesCell, profitCell);
      TableDataVSAssemblyInfo target = tableInfo(null);

      int applied = HighlightTypeCarry.applyToTable(
         HighlightTypeCarry.extract(chartAssembly(chart(dimension("State"), sales))), target, lens, true,
         path -> columns("State", "Sum(Sales)", "Sum(Profit)"), vsService);

      assertEquals(1, applied);
      verify(target).setHighlightAttr(argThat(attr ->
         attr.getHighlight(salesCell) != null && attr.getHighlight(profitCell) == null));
   }

   @Test
   void chartRuleOnADimensionOnlyLandsOnEveryCrosstabMeasure() {
      VSChartDimensionRef state = dimension("State");
      state.setHighlightGroup(group("West", bigOn("State")));
      TableDataPath salesCell = summary("State", "Sum(Sales)");
      TableDataPath profitCell = summary("State", "Sum(Profit)");
      VSTableLens lens = lens(1, new TableDataPath(-1, TableDataPath.GROUP_HEADER, XSchema.STRING,
                                                    new String[] { "State" }), salesCell, profitCell);
      TableDataVSAssemblyInfo target = tableInfo(null);

      int applied = HighlightTypeCarry.applyToTable(
         HighlightTypeCarry.extract(chartAssembly(chart(state, measure("Sales")))), target, lens, true,
         path -> columns("State", "Sum(Sales)", "Sum(Profit)"), vsService);

      assertEquals(1, applied);
      verify(target).setHighlightAttr(argThat(attr ->
         attr.getHighlight(salesCell) != null && attr.getHighlight(profitCell) != null));
   }

   // ── chart / crosstab → table ──────────────────────────────────────────────

   @Test
   void chartAggregateRuleLandsOnTheTableBaseColumnWithItsConditionRebound() {
      VSChartAggregateRef sales = measure("Sales");
      sales.setHighlightGroup(group("Big", bigOn("Sum(Sales)")));
      TableDataPath stateCell = detail("State");
      TableDataPath salesCell = detail("Sales");
      VSTableLens lens = lens(0, stateCell, salesCell);
      TableDataVSAssemblyInfo target = tableInfo(null);

      int applied = HighlightTypeCarry.applyToTable(
         HighlightTypeCarry.extract(chartAssembly(chart(dimension("State"), sales))), target, lens, false,
         path -> columns("State", "Sales"), vsService);

      assertEquals(1, applied);
      verify(target).setHighlightAttr(argThat(attr -> {
         HighlightGroup group = attr.getHighlight(salesCell);
         // A plain table evaluates against its base column, so "Sum(Sales)" must become "Sales".
         return group != null && "Sales".equals(conditionField(group.getHighlight("Big"))) &&
            attr.getHighlight(stateCell) == null;
      }));
   }

   @Test
   void ruleNamingNoTableColumnStylesTheWholeRow() {
      HighlightGroup chartLevel = group("Big", bigOn("Sales"));
      VSChartInfo info = chart(dimension("Region"), measure("Amount"));
      info.setHighlightGroup(chartLevel);
      TableDataPath stateCell = detail("State");
      VSTableLens lens = lens(0, stateCell, detail("Sales"));
      TableDataVSAssemblyInfo target = tableInfo(null);

      int applied = HighlightTypeCarry.applyToTable(
         HighlightTypeCarry.extract(chartAssembly(info)), target, lens, false,
         path -> columns("State", "Sales"), vsService);

      assertEquals(1, applied);
      verify(target).setHighlightAttr(argThat(attr ->
         attr.getHighlight(new TableDataPath(stateCell.getLevel(), stateCell.getType())) != null));
   }

   @Test
   void noDataRowsAttachesNothing() {
      VSChartAggregateRef sales = measure("Sales");
      sales.setHighlightGroup(group("Big", bigOn("Sum(Sales)")));
      VSTableLens lens = mock(VSTableLens.class);
      when(lens.getHeaderRowCount()).thenReturn(1);
      when(lens.moreRows(anyInt())).thenReturn(false);
      TableDataVSAssemblyInfo target = tableInfo(null);

      assertEquals(0, HighlightTypeCarry.applyToTable(
         HighlightTypeCarry.extract(chartAssembly(chart(dimension("State"), sales))), target, lens, false,
         path -> columns("Sales"), vsService));
      verify(target, never()).setHighlightAttr(any());
   }

   // ── service wiring ────────────────────────────────────────────────────────

   @Test
   void serviceCarriesATableSourceOntoAChartTarget() {
      VSChartAggregateRef sales = measure("Sales");
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(detail("Sales"), group("Big", bigOn("Sales")));
      SyncChartHandler syncChartHandler = mock(SyncChartHandler.class);
      WizAutoBindingService service =
         new WizAutoBindingService(null, null, null, null, null, vsService, null, syncChartHandler);

      service.syncHighlightOnTypeChange(table(attr), chartAssembly(chart(dimension("State"), sales)));

      assertNotNull(sales.getHighlightGroup());
      verify(syncChartHandler, never()).syncHighlight(any(), any());
   }

   @Test
   void serviceCarriesAChartSourceOntoACrosstabTargetAndResetsItsData() throws Exception {
      VSChartAggregateRef sales = measure("Sales");
      sales.setHighlightGroup(group("Big", bigOn(sales.getFullName())));
      TableDataPath salesCell = summary("State", "Sum(Sales)");
      VSTableLens lens = lens(1, new TableDataPath(-1, TableDataPath.GROUP_HEADER, XSchema.STRING,
                                                    new String[] { "State" }), salesCell);
      when(lens.getDescriptor()).thenReturn(mock(TableDataDescriptor.class));
      TableDataVSAssemblyInfo info = tableInfo(null);
      CrosstabVSAssembly target = mock(CrosstabVSAssembly.class);
      when(target.getVSAssemblyInfo()).thenReturn(info);
      when(target.getAbsoluteName()).thenReturn("Crosstab1");
      when(target.getName()).thenReturn("Crosstab1");
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVSTableLens("Crosstab1", false)).thenReturn(lens);
      WizAutoBindingService service = new WizAutoBindingService(
         null, null, null, null, null, vsService, null, mock(SyncChartHandler.class));

      // A real lens supplies the cell's available fields; this mock has none, so stub the rebind.
      doReturn(Set.of()).when(vsService).rebindConditionFieldsToViewColumns(any(), any());

      assertTrue(service.carryHighlightToTable(
         chartAssembly(chart(dimension("State"), sales)), target, box));
      verify(info).setHighlightAttr(argThat(attr -> attr.getHighlight(salesCell) != null));
      verify(box).resetDataMap("Crosstab1");
   }
}
