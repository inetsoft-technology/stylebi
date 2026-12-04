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
package inetsoft.report.internal.graph;

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.asset.SNamedGroupInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The seven creation-time rules, each gated on the chart's mark. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartCreationDefaultsTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void newDateLevelIsMonthOnAMarkedAxis() {
      for(String type : new String[] { XSchema.DATE, XSchema.TIME_INSTANT }) {
         assertEquals(DateRangeRef.MONTH_INTERVAL,
                      ChartCreationDefaults.newDateLevel(type, true, modern()));
         assertEquals(DateRangeRef.YEAR_INTERVAL,
                      ChartCreationDefaults.newDateLevel(type, false, modern()));
         assertEquals(DateRangeRef.YEAR_INTERVAL,
                      ChartCreationDefaults.newDateLevel(type, true, VizContext.LEGACY));
      }

      assertEquals(DateRangeRef.HOUR_INTERVAL,
                   ChartCreationDefaults.newDateLevel(XSchema.TIME, true, modern()));
   }

   @Test
   void pickingAreaGivesTheStackedType() {
      assertEquals(GraphTypes.CHART_AREA_STACK, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_BAR, GraphTypes.CHART_AREA, modern()));
      assertEquals(GraphTypes.CHART_STEP_AREA_STACK, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_LINE, GraphTypes.CHART_STEP_AREA, modern()));
      assertEquals(GraphTypes.CHART_AREA_STACK, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_AUTO, GraphTypes.CHART_AREA, modern()));
      assertEquals(GraphTypes.CHART_AREA, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_AREA_STACK, GraphTypes.CHART_AREA, modern()));
      assertEquals(GraphTypes.CHART_AREA, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_STEP_AREA, GraphTypes.CHART_AREA, modern()));
      assertEquals(GraphTypes.CHART_AREA, ChartCreationDefaults.stackedAreaType(
         GraphTypes.CHART_BAR, GraphTypes.CHART_AREA, VizContext.LEGACY));
      assertEquals(GraphTypes.CHART_BAR, ChartCreationDefaults.stackedCounterpart(
         GraphTypes.CHART_BAR));
   }

   @Test
   void aMarkedCandleRefusesAColourDimension() {
      ChartInfo candle = new CandleVSChartInfo();
      candle.setChartType(GraphTypes.CHART_CANDLE);
      ChartInfo stock = new StockVSChartInfo();
      stock.setChartType(GraphTypes.CHART_STOCK);
      int color = ChartConstants.DROP_REGION_COLOR;

      assertTrue(ChartCreationDefaults.refusesColorDimension(candle, color, dim("a"), modern()));
      assertFalse(ChartCreationDefaults.refusesColorDimension(candle, color, sum("m"), modern()));
      assertFalse(ChartCreationDefaults.refusesColorDimension(
         candle, ChartConstants.DROP_REGION_SHAPE, dim("a"), modern()));
      assertFalse(ChartCreationDefaults.refusesColorDimension(stock, color, dim("a"), modern()));
      assertFalse(ChartCreationDefaults.refusesColorDimension(
         candle, color, dim("a"), VizContext.LEGACY));
   }

   @Test
   void aPieSortsItsSliceLargestFirst() {
      VSChartDimensionRef segment = dim("Segment");
      VSChartInfo info = pie(segment, true);

      ChartCreationDefaults.applyPieOrder(info, modern());

      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
      assertEquals("Sum(Sales)", segment.getSortByColValue());
   }

   @Test
   void aPieSliceOnShapeSortsWhenColorIsEmpty() {
      VSChartDimensionRef segment = dim("Segment");
      VSChartInfo info = pie(segment, false);

      ChartCreationDefaults.applyPieOrder(info, modern());

      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
      assertEquals("Sum(Sales)", segment.getSortByColValue());
   }

   @Test
   void aPieKeepsAnAuthorSortADateAndNoMeasure() {
      VSChartDimensionRef desc = dim("Segment");
      desc.setOrder(XConstants.SORT_DESC);
      ChartCreationDefaults.applyPieOrder(pie(desc, true), modern());
      assertEquals(XConstants.SORT_DESC, desc.getOrder());

      VSChartDimensionRef specific = dim("Segment");
      specific.setOrder(XConstants.SORT_SPECIFIC);
      specific.setManualOrderList(new ArrayList<>(Arrays.asList("a", "b")));
      ChartCreationDefaults.applyPieOrder(pie(specific, true), modern());
      assertEquals(XConstants.SORT_SPECIFIC, specific.getOrder());

      VSChartDimensionRef date = dim("When");
      date.setDataType(XSchema.DATE);
      ChartCreationDefaults.applyPieOrder(pie(date, true), modern());
      assertEquals(XConstants.SORT_ASC, date.getOrder());

      VSChartDimensionRef noMeasure = dim("Segment");
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_PIE);
      info.setColorField(aesthetic(noMeasure));
      ChartCreationDefaults.applyPieOrder(info, modern());
      assertEquals(XConstants.SORT_ASC, noMeasure.getOrder());

      VSChartDimensionRef legacy = dim("Segment");
      ChartCreationDefaults.applyPieOrder(pie(legacy, true), VizContext.LEGACY);
      assertEquals(XConstants.SORT_ASC, legacy.getOrder());
   }

   @Test
   void aMultiStylePieSortsEachSliceByItsOwnMeasure() {
      VSChartAggregateRef sales = sum("Sales");
      VSChartAggregateRef cost = sum("Cost");
      sales.setChartType(GraphTypes.CHART_PIE);
      cost.setChartType(GraphTypes.CHART_PIE);
      VSChartDimensionRef segment = dim("Segment");
      VSChartDimensionRef region = dim("Region");
      sales.setColorField(aesthetic(segment));
      cost.setColorField(aesthetic(region));

      VSChartInfo info = new DefaultVSChartInfo();
      info.setMultiStyles(true);
      info.addYField(sales);
      info.addYField(cost);

      ChartCreationDefaults.applyPieOrder(info, modern());

      assertEquals("Sum(Sales)", segment.getSortByColValue());
      assertEquals("Sum(Cost)", region.getSortByColValue());
      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
      assertEquals(XConstants.SORT_VALUE_DESC, region.getOrder());
   }

   @Test
   void aWaterfallSavesTheSourceOrder() {
      VSChartDimensionRef item = dim("Item");
      VSChartInfo info = waterfall(item, false);

      ChartCreationDefaults.applyWaterfallOrder(info, modern(), reader(
         "Revenue", "Returns", "Cost of goods"));

      assertEquals(XConstants.SORT_SPECIFIC, item.getOrder());
      assertEquals(Arrays.asList("Revenue", "Returns", "Cost of goods"),
                   item.getManualOrderList());
   }

   @Test
   void anInvertedWaterfallOrdersItsYCategory() {
      VSChartDimensionRef item = dim("Item");
      VSChartInfo info = waterfall(item, true);
      assertTrue(info.isInvertedGraph(), "premise: Y holds the category");

      ChartCreationDefaults.applyWaterfallOrder(info, modern(), reader("a", "b"));

      assertEquals(XConstants.SORT_SPECIFIC, item.getOrder());
      assertEquals(Arrays.asList("a", "b"), item.getManualOrderList());
   }

   @Test
   void anUnreadableSourceKeepsTheOrder() {
      VSChartDimensionRef item = dim("Item");
      ChartCreationDefaults.applyWaterfallOrder(waterfall(item, false), modern(), d -> null);
      assertEquals(XConstants.SORT_ASC, item.getOrder());
      assertTrue(item.getManualOrderList() == null || item.getManualOrderList().isEmpty());

      VSChartDimensionRef date = dim("When");
      date.setDataType(XSchema.DATE);
      ChartCreationDefaults.applyWaterfallOrder(waterfall(date, false), modern(), reader("a"));
      assertEquals(XConstants.SORT_ASC, date.getOrder());

      VSChartDimensionRef desc = dim("Item");
      desc.setOrder(XConstants.SORT_DESC);
      ChartCreationDefaults.applyWaterfallOrder(waterfall(desc, false), modern(), reader("a"));
      assertEquals(XConstants.SORT_DESC, desc.getOrder());

      VSChartDimensionRef group = dim("Item");
      SNamedGroupInfo named = new SNamedGroupInfo();
      named.setGroupValue("g", new ArrayList<>(Arrays.asList("a", "b")));
      group.setNamedGroupInfo(named);
      ChartCreationDefaults.applyWaterfallOrder(waterfall(group, false), modern(), reader("a"));
      assertEquals(XConstants.SORT_ASC, group.getOrder());

      VSChartDimensionRef none = dim("Item");
      ChartCreationDefaults.applyWaterfallOrder(
         waterfall(none, false), modern(), ChartCreationDefaults.SourceOrder.NONE);
      assertEquals(XConstants.SORT_ASC, none.getOrder());
   }

   @Test
   void aTooLongSourceKeepsTheOrder() {
      VSChartDimensionRef item = dim("Item");
      String[] values = new String[ChartCreationDefaults.MAX_ORDERED_VALUES + 1];

      for(int i = 0; i < values.length; i++) {
         values[i] = "v" + i;
      }

      ChartCreationDefaults.applyWaterfallOrder(waterfall(item, false), modern(), reader(values));

      assertEquals(XConstants.SORT_ASC, item.getOrder());
   }

   @Test
   void aGanttListsItsTasksInSourceOrder() {
      VSChartDimensionRef project = dim("Project");
      VSChartDimensionRef task = dim("Task");

      ChartCreationDefaults.applyGanttOrder(gantt(project, task), modern());

      assertEquals(XConstants.SORT_NONE, task.getOrder());
      assertEquals(XConstants.SORT_ASC, project.getOrder(), "an outer field keeps its sort");
   }

   @Test
   void aGanttKeepsAnAuthorSortADateAndANamedGroup() {
      VSChartDimensionRef desc = dim("Task");
      desc.setOrder(XConstants.SORT_DESC);
      ChartCreationDefaults.applyGanttOrder(gantt(desc), modern());
      assertEquals(XConstants.SORT_DESC, desc.getOrder());

      VSChartDimensionRef specific = dim("Task");
      specific.setOrder(XConstants.SORT_SPECIFIC);
      specific.setManualOrderList(new ArrayList<>(Arrays.asList("b", "a")));
      ChartCreationDefaults.applyGanttOrder(gantt(specific), modern());
      assertEquals(XConstants.SORT_SPECIFIC, specific.getOrder());
      assertEquals(Arrays.asList("b", "a"), specific.getManualOrderList());

      VSChartDimensionRef byValue = dim("Task");
      byValue.setOrder(XConstants.SORT_VALUE_ASC);
      byValue.setSortByColValue("Start");
      ChartCreationDefaults.applyGanttOrder(gantt(byValue), modern());
      assertEquals(XConstants.SORT_VALUE_ASC, byValue.getOrder());
      assertEquals("Start", byValue.getSortByColValue());

      VSChartDimensionRef date = dim("Week");
      date.setDataType(XSchema.DATE);
      ChartCreationDefaults.applyGanttOrder(gantt(date), modern());
      assertEquals(XConstants.SORT_ASC, date.getOrder());

      VSChartDimensionRef group = dim("Task");
      SNamedGroupInfo named = new SNamedGroupInfo();
      named.setGroupValue("g", new ArrayList<>(Arrays.asList("a", "b")));
      group.setNamedGroupInfo(named);
      ChartCreationDefaults.applyGanttOrder(gantt(group), modern());
      assertEquals(XConstants.SORT_ASC, group.getOrder());
   }

   @Test
   void aClassicGanttAndAnotherTypeKeepTheTaskSort() {
      VSChartDimensionRef legacy = dim("Task");
      ChartCreationDefaults.applyGanttOrder(gantt(legacy), VizContext.LEGACY);
      assertEquals(XConstants.SORT_ASC, legacy.getOrder());

      VSChartDimensionRef category = dim("Task");
      VSChartInfo bar = new DefaultVSChartInfo();
      bar.setChartType(GraphTypes.CHART_BAR);
      bar.addYField(category);
      bar.addXField(sum("Sales"));
      ChartCreationDefaults.applyGanttOrder(bar, modern());
      assertEquals(XConstants.SORT_ASC, category.getOrder());
   }

   @Test
   void aTreemapColoursByItsTopLevel() {
      for(int type : new int[] { GraphTypes.CHART_TREEMAP, GraphTypes.CHART_SUNBURST,
                                 GraphTypes.CHART_ICICLE, GraphTypes.CHART_CIRCLE_PACKING })
      {
         VSChartDimensionRef division = dim("Division");
         VSChartInfo info = new DefaultVSChartInfo();
         info.setChartType(type);
         info.addGroupField(division);
         info.addGroupField(dim("Department"));

         ChartCreationDefaults.applyTopLevelColor(info, modern());

         assertNotNull(info.getColorField());
         assertEquals("Division", info.getColorField().getDataRef().getName());
         assertNotSame(division, info.getColorField().getDataRef());
         assertInstanceOf(CategoricalColorFrame.class, info.getColorField().getVisualFrame());
      }
   }

   @Test
   void aTreemapKeepsAColourItAlreadyHas() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_TREEMAP);
      info.addGroupField(dim("Division"));
      VSChartAggregateRef margin = sum("Margin");
      AestheticRef color = aesthetic(margin);
      info.setColorField(color);

      ChartCreationDefaults.applyTopLevelColor(info, modern());

      assertSame(color, info.getColorField());

      VSChartInfo legacy = new DefaultVSChartInfo();
      legacy.setChartType(GraphTypes.CHART_TREEMAP);
      legacy.addGroupField(dim("Division"));
      ChartCreationDefaults.applyTopLevelColor(legacy, VizContext.LEGACY);
      assertNull(legacy.getColorField());
   }

   @Test
   void aMarimekkoColoursByItsBreakBy() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_MEKKO);
      info.addXField(dim("Region"));
      info.addGroupField(dim("Product"));

      ChartCreationDefaults.applyBreakByColor(info, modern());

      assertEquals("Product", info.getColorField().getDataRef().getName());

      VSChartInfo none = new DefaultVSChartInfo();
      none.setChartType(GraphTypes.CHART_MEKKO);
      none.addXField(dim("Region"));
      ChartCreationDefaults.applyBreakByColor(none, modern());
      assertNull(none.getColorField());
   }

   @Test
   void aCandleColourDimensionBecomesAPanel() {
      ChartInfo info = new CandleVSChartInfo();
      info.setChartType(GraphTypes.CHART_CANDLE);
      info.addYField(dim("Market"));
      info.setColorField(aesthetic(dim("Ticker")));

      ChartCreationDefaults.moveColorDimensionToPanels(info, modern());

      assertEquals(2, info.getYFieldCount());
      assertEquals("Market", info.getYField(0).getName());
      assertEquals("Ticker", info.getYField(1).getName());
      assertNull(info.getColorField());

      ChartInfo measure = new CandleVSChartInfo();
      measure.setChartType(GraphTypes.CHART_CANDLE);
      AestheticRef color = aesthetic(sum("m"));
      measure.setColorField(color);
      ChartCreationDefaults.moveColorDimensionToPanels(measure, modern());
      assertSame(color, measure.getColorField());

      ChartInfo legacy = new CandleVSChartInfo();
      legacy.setChartType(GraphTypes.CHART_CANDLE);
      legacy.setColorField(aesthetic(dim("Ticker")));
      ChartCreationDefaults.moveColorDimensionToPanels(legacy, VizContext.LEGACY);
      assertNotNull(legacy.getColorField());
      assertEquals(0, legacy.getYFieldCount());
   }

   @Test
   void aCandleColourAlreadyOnYOnlyLeavesColour() {
      ChartInfo info = new CandleVSChartInfo();
      info.setChartType(GraphTypes.CHART_CANDLE);
      info.addYField(dim("Ticker"));
      info.setColorField(aesthetic(dim("Ticker")));

      ChartCreationDefaults.moveColorDimensionToPanels(info, modern());

      assertEquals(1, info.getYFieldCount(), () -> Arrays.toString(info.getYFields()));
      assertEquals("Ticker", info.getYField(0).getName());
      assertNull(info.getColorField());
   }

   @Test
   void enteringAPieSortsButPieToDonutDoesNot() {
      VSChartDimensionRef segment = dim("Segment");
      VSChartInfo info = pie(segment, true);

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_PIE, GraphTypes.CHART_DONUT,
                                            modern(), SO_NONE);
      assertEquals(XConstants.SORT_ASC, segment.getOrder());

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_BAR, GraphTypes.CHART_PIE,
                                            modern(), SO_NONE);
      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
   }

   @Test
   void enteringATreemapColoursButTreemapToSunburstDoesNot() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_SUNBURST);
      info.addGroupField(dim("Division"));

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_TREEMAP,
                                            GraphTypes.CHART_SUNBURST, modern(), SO_NONE);
      assertNull(info.getColorField());

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_BAR,
                                            GraphTypes.CHART_SUNBURST, modern(), SO_NONE);
      assertEquals("Division", info.getColorField().getDataRef().getName());
   }

   @Test
   void enteringAMarimekkoColoursItsBreakBy() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_MEKKO);
      info.addXField(dim("Region"));
      info.addGroupField(dim("Product"));

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_BAR, GraphTypes.CHART_MEKKO,
                                            modern(), SO_NONE);
      assertEquals("Product", info.getColorField().getDataRef().getName());
   }

   @Test
   void enteringACandleMakesPanels() {
      ChartInfo info = new CandleVSChartInfo();
      info.setChartType(GraphTypes.CHART_CANDLE);
      info.setColorField(aesthetic(dim("Ticker")));

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_BAR, GraphTypes.CHART_CANDLE,
                                            modern(), SO_NONE);

      assertNull(info.getColorField());
      assertEquals("Ticker", info.getYField(0).getName());
   }

   @Test
   void enteringAWaterfallSavesTheOrder() {
      VSChartDimensionRef item = dim("Item");
      VSChartInfo info = waterfall(item, false);

      ChartCreationDefaults.afterTypeChange(info, GraphTypes.CHART_BAR,
                                            GraphTypes.CHART_WATERFALL, modern(),
                                            reader("a", "b"));
      assertEquals(Arrays.asList("a", "b"), item.getManualOrderList());

      VSChartDimensionRef again = dim("Item");
      ChartCreationDefaults.afterTypeChange(waterfall(again, false), GraphTypes.CHART_WATERFALL,
                                            GraphTypes.CHART_WATERFALL, modern(), reader("a"));
      assertEquals(XConstants.SORT_ASC, again.getOrder());
   }

   @Test
   void enteringAGanttListsTheTasksInSourceOrder() {
      VSChartDimensionRef project = dim("Project");
      VSChartDimensionRef task = dim("Task");
      ChartCreationDefaults.afterTypeChange(gantt(project, task), GraphTypes.CHART_BAR,
                                            GraphTypes.CHART_GANTT, modern(), SO_NONE);
      assertEquals(XConstants.SORT_NONE, task.getOrder());
      assertEquals(XConstants.SORT_ASC, project.getOrder());

      VSChartDimensionRef again = dim("Task");
      ChartCreationDefaults.afterTypeChange(gantt(again), GraphTypes.CHART_GANTT,
                                            GraphTypes.CHART_GANTT, modern(), SO_NONE);
      assertEquals(XConstants.SORT_ASC, again.getOrder());
   }

   @Test
   void aTaskDropOnAGanttListsTheTasksInSourceOrder() {
      for(int region : new int[] { ChartConstants.DROP_REGION_Y, ChartConstants.DROP_REGION_Y2 }) {
         VSChartDimensionRef project = dim("Project");
         VSChartDimensionRef task = dim("Task");

         ChartCreationDefaults.afterDrop(gantt(project, task), region, Arrays.asList(task),
                                         modern(), SO_NONE);

         assertEquals(XConstants.SORT_NONE, task.getOrder(), "region " + region);
         assertEquals(XConstants.SORT_ASC, project.getOrder(), "region " + region);
      }
   }

   // the task is left as it was when the dropped field lands before it
   @Test
   void anOuterDropOnAGanttLeavesEveryYSort() {
      VSChartDimensionRef project = dim("Project");
      VSChartDimensionRef task = dim("Task");

      ChartCreationDefaults.afterDrop(gantt(project, task), ChartConstants.DROP_REGION_Y,
                                      Arrays.asList(project), modern(), SO_NONE);

      assertEquals(XConstants.SORT_ASC, project.getOrder());
      assertEquals(XConstants.SORT_ASC, task.getOrder());
   }

   @Test
   void aGanttDropOffTheTaskShelfLeavesTheTask() {
      VSChartDimensionRef task = dim("Task");
      GanttVSChartInfo info = gantt(task);

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_COLOR,
                                      Arrays.asList(dim("Task")), modern(), SO_NONE);
      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_START,
                                      Arrays.asList(info.getStartField()), modern(), SO_NONE);

      assertEquals(XConstants.SORT_ASC, task.getOrder());
   }

   @Test
   void aSliceDroppedOnColorSortsButOneDroppedOnTextDoesNot() {
      VSChartDimensionRef onColor = dim("Segment");
      ChartCreationDefaults.afterDrop(pie(onColor, true), ChartConstants.DROP_REGION_COLOR,
                                      Arrays.asList(onColor), modern(), SO_NONE);
      assertEquals(XConstants.SORT_VALUE_DESC, onColor.getOrder());

      VSChartDimensionRef onText = dim("Segment");
      ChartCreationDefaults.afterDrop(pie(onText, true), ChartConstants.DROP_REGION_TEXT,
                                      Arrays.asList(onText), modern(), SO_NONE);
      assertEquals(XConstants.SORT_ASC, onText.getOrder());
   }

   @Test
   void aMeasureDroppedOnAPieSortsItsSlice() {
      VSChartDimensionRef segment = dim("Segment");
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_PIE);
      info.setColorField(aesthetic(segment));

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_COLOR,
                                      Arrays.asList(segment), modern(), SO_NONE);
      assertEquals(XConstants.SORT_ASC, segment.getOrder());

      VSChartAggregateRef sales = sum("Sales");
      info.addYField(sales);
      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_Y,
                                      Arrays.asList(sales), modern(), SO_NONE);
      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
      assertEquals("Sum(Sales)", segment.getSortByColValue());
   }

   @Test
   void aMeasureOffTheAxesLeavesAPieSlice() {
      for(int region : new int[] { ChartConstants.DROP_REGION_TEXT,
                                   ChartConstants.DROP_REGION_SIZE })
      {
         VSChartDimensionRef segment = dim("Segment");
         VSChartInfo info = pie(segment, true);
         VSChartAggregateRef margin = sum("Margin");

         ChartCreationDefaults.afterDrop(info, region, Arrays.asList(margin), modern(), SO_NONE);

         assertEquals(XConstants.SORT_ASC, segment.getOrder(), "region " + region);
      }
   }

   @Test
   void aMultiStylePieAggregateTriggersThePieOrder() {
      VSChartAggregateRef sales = sum("Sales");
      sales.setChartType(GraphTypes.CHART_PIE);
      VSChartDimensionRef segment = dim("Segment");
      sales.setColorField(aesthetic(segment));
      VSChartInfo info = new DefaultVSChartInfo();
      info.setMultiStyles(true);
      info.addYField(sales);

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_Y,
                                      Arrays.asList(sales), modern(), SO_NONE);

      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());
   }

   @Test
   void anAuthorSortSurvivesALaterDrop() {
      VSChartDimensionRef segment = dim("Segment");
      segment.setOrder(XConstants.SORT_DESC);
      VSChartInfo info = pie(segment, true);
      VSChartAggregateRef cost = sum("Cost");
      info.addYField(cost);
      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_Y,
                                      Arrays.asList(cost), modern(), SO_NONE);
      assertEquals(XConstants.SORT_DESC, segment.getOrder());

      VSChartDimensionRef item = dim("Item");
      item.setOrder(XConstants.SORT_DESC);
      VSChartInfo wf = waterfall(item, false);
      VSChartDimensionRef other = dim("Other");
      wf.addXField(other);
      ChartCreationDefaults.afterDrop(wf, ChartConstants.DROP_REGION_X,
                                      Arrays.asList(other), modern(), reader("a", "b"));
      assertEquals(XConstants.SORT_DESC, item.getOrder());
   }

   @Test
   void aClearedColourStaysClearedOnASecondLevel() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_TREEMAP);
      VSChartDimensionRef division = dim("Division");
      info.addGroupField(division);
      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_GROUP,
                                      Arrays.asList(division), modern(), SO_NONE);
      assertNotNull(info.getColorField());

      info.setColorField(null);
      VSChartDimensionRef department = dim("Department");
      info.addGroupField(department);
      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_GROUP,
                                      Arrays.asList(department), modern(), SO_NONE);
      assertNull(info.getColorField());
   }

   @Test
   void aBreakByDropColoursAMarimekko() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_MEKKO);
      info.addXField(dim("Region"));
      VSChartDimensionRef product = dim("Product");
      info.addGroupField(product);

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_GROUP,
                                      Arrays.asList(product), modern(), SO_NONE);

      assertEquals("Product", info.getColorField().getDataRef().getName());
   }

   @Test
   void aWaterfallCategoryDropSavesTheOrder() {
      VSChartDimensionRef item = dim("Item");
      VSChartInfo info = waterfall(item, false);

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_X,
                                      Arrays.asList(item), modern(), reader("a", "b"));

      assertEquals(XConstants.SORT_SPECIFIC, item.getOrder());
      assertEquals(Arrays.asList("a", "b"), item.getManualOrderList());
   }

   @Test
   void aMeasureDropOnAWaterfallReadsNothing() {
      VSChartDimensionRef item = dim("Item");
      VSChartInfo info = waterfall(item, false);
      VSChartAggregateRef cost = sum("Cost");
      info.addYField(cost);

      ChartCreationDefaults.afterDrop(info, ChartConstants.DROP_REGION_Y,
                                      Arrays.asList(cost), modern(),
                                      d -> { throw new AssertionError("read"); });

      assertEquals(XConstants.SORT_ASC, item.getOrder());
   }

   @Test
   void anUnnamedDropRegionAppliesNothing() {
      VSChartDimensionRef item = dim("Item");
      ChartCreationDefaults.afterDrop(waterfall(item, false), ChartConstants.DROP_REGION_TEXT,
                                      Arrays.asList(item), modern(), reader("a"));
      assertEquals(XConstants.SORT_ASC, item.getOrder());
   }

   @Test
   void theWizardAppliesThePieAndWaterfallOrders() {
      VSChartDimensionRef segment = dim("Segment");
      ChartCreationDefaults.afterWizard(pie(segment, true), modern(), SO_NONE);
      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());

      VSChartDimensionRef item = dim("Item");
      ChartCreationDefaults.afterWizard(waterfall(item, false), modern(), reader("a", "b"));
      assertEquals(Arrays.asList("a", "b"), item.getManualOrderList());

      VSChartDimensionRef task = dim("Task");
      ChartCreationDefaults.afterWizard(gantt(task), modern(), SO_NONE);
      assertEquals(XConstants.SORT_NONE, task.getOrder());
   }

   @Test
   void theResetCopyListsAGanttsTasksInSourceOrder() {
      VSChartDimensionRef project = dim("Project");
      VSChartDimensionRef task = dim("Task");
      VSChartInfo info = gantt(project, task);

      ChartCreationDefaults.forResetCopy(info, modern(), SO_NONE);

      assertEquals(GraphTypes.CHART_GANTT, info.getChartType());
      assertEquals(XConstants.SORT_NONE, task.getOrder());
      assertEquals(XConstants.SORT_ASC, project.getOrder());
   }

   @Test
   void theResetCopyRulesSkipTheDateLevel() {
      VSChartDimensionRef date = dim("Date");
      date.setDataType(XSchema.DATE);
      date.setDateLevel(DateRangeRef.YEAR_INTERVAL);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_AREA);
      info.addXField(date);
      info.addYField(sum("Sales"));

      ChartCreationDefaults.forResetCopy(info, modern(), SO_NONE);

      assertEquals(GraphTypes.CHART_AREA_STACK, info.getChartType());
      assertEquals(DateRangeRef.YEAR_INTERVAL, date.getDateLevel());
   }

   @Test
   void theResetCopyStacksMultiStyleAreasAndAppliesTheRules() {
      VSChartAggregateRef sales = sum("Sales");
      sales.setChartType(GraphTypes.CHART_STEP_AREA);
      VSChartAggregateRef cost = sum("Cost");
      cost.setChartType(GraphTypes.CHART_PIE);
      VSChartDimensionRef segment = dim("Segment");
      cost.setColorField(aesthetic(segment));
      VSChartInfo info = new DefaultVSChartInfo();
      info.setMultiStyles(true);
      info.addYField(sales);
      info.addYField(cost);

      ChartCreationDefaults.forResetCopy(info, modern(), SO_NONE);

      assertEquals(GraphTypes.CHART_STEP_AREA_STACK, sales.getChartType());
      assertEquals(GraphTypes.CHART_PIE, cost.getChartType());
      assertEquals(XConstants.SORT_VALUE_DESC, segment.getOrder());

      VSChartInfo treemap = new DefaultVSChartInfo();
      treemap.setChartType(GraphTypes.CHART_TREEMAP);
      treemap.addGroupField(dim("Division"));
      ChartCreationDefaults.forResetCopy(treemap, modern(), SO_NONE);
      assertNotNull(treemap.getColorField());

      ChartInfo candle = new CandleVSChartInfo();
      candle.setChartType(GraphTypes.CHART_CANDLE);
      candle.setColorField(aesthetic(dim("Ticker")));
      ChartCreationDefaults.forResetCopy(candle, modern(), SO_NONE);
      assertNull(candle.getColorField());
   }

   @Test
   void everyEntryIsANoOpOnAClassicChart() {
      VSChartDimensionRef segment = dim("Segment");
      VSChartInfo pie = pie(segment, true);

      VSChartDimensionRef item = dim("Item");
      VSChartInfo wf = waterfall(item, false);

      VSChartInfo tree = new DefaultVSChartInfo();
      tree.setChartType(GraphTypes.CHART_TREEMAP);
      VSChartDimensionRef division = dim("Division");
      tree.addGroupField(division);

      VSChartInfo mekko = new DefaultVSChartInfo();
      mekko.setChartType(GraphTypes.CHART_MEKKO);
      mekko.addXField(dim("Region"));
      VSChartDimensionRef product = dim("Product");
      mekko.addGroupField(product);

      ChartInfo candle = new CandleVSChartInfo();
      candle.setChartType(GraphTypes.CHART_CANDLE);
      candle.setColorField(aesthetic(dim("Ticker")));

      VSChartInfo area = new DefaultVSChartInfo();
      area.setChartType(GraphTypes.CHART_AREA);
      area.addXField(dim("Region"));
      area.addYField(sum("Sales"));

      VSChartDimensionRef task = dim("Task");
      VSChartInfo gantt = gantt(dim("Project"), task);

      ChartInfo[] charts = { pie, wf, tree, mekko, candle, area, gantt };
      DataRef[] landed = { segment, item, division, product, null, null, task };
      int[] types = { GraphTypes.CHART_PIE, GraphTypes.CHART_WATERFALL,
                      GraphTypes.CHART_TREEMAP, GraphTypes.CHART_MEKKO,
                      GraphTypes.CHART_CANDLE, GraphTypes.CHART_AREA, GraphTypes.CHART_GANTT };
      int[] regions = { ChartConstants.DROP_REGION_COLOR, ChartConstants.DROP_REGION_X,
                        ChartConstants.DROP_REGION_GROUP, ChartConstants.DROP_REGION_GROUP,
                        ChartConstants.DROP_REGION_COLOR, ChartConstants.DROP_REGION_X,
                        ChartConstants.DROP_REGION_Y };

      for(int i = 0; i < charts.length; i++) {
         String before = xml(charts[i]);
         ChartCreationDefaults.afterTypeChange(
            charts[i], GraphTypes.CHART_BAR, types[i], VizContext.LEGACY, reader("a", "b"));
         ChartCreationDefaults.afterDrop(
            charts[i], regions[i],
            landed[i] == null ? new ArrayList<DataRef>() : Arrays.asList(landed[i]),
            VizContext.LEGACY, reader("a", "b"));
         ChartCreationDefaults.afterWizard(charts[i], VizContext.LEGACY, reader("a", "b"));
         ChartCreationDefaults.forResetCopy(charts[i], VizContext.LEGACY, reader("a", "b"));
         assertEquals(before, xml(charts[i]), "chart " + i);
      }
   }

   // style first: drops onto an empty chart of the type; fields first: the bundle's fields
   // where the processor leaves them on leaving a bar, then the type change from the bar
   @Test
   void bothBuildOrdersGiveTheSameBinding() {
      ChartCreationDefaults.SourceOrder order = reader("Revenue", "Returns", "Taxes");
      Object[][] bundles = {
         { GraphTypes.CHART_PIE, new Object[] {
            ChartConstants.DROP_REGION_COLOR, "Segment", ChartConstants.DROP_REGION_Y, "Sales" } },
         { GraphTypes.CHART_TREEMAP, new Object[] {
            ChartConstants.DROP_REGION_GROUP, "Division", ChartConstants.DROP_REGION_GROUP,
            "Department", ChartConstants.DROP_REGION_SIZE, "Sales" } },
         { GraphTypes.CHART_MEKKO, new Object[] {
            ChartConstants.DROP_REGION_X, "Region", ChartConstants.DROP_REGION_Y, "Sales",
            ChartConstants.DROP_REGION_GROUP, "Product" } },
         { GraphTypes.CHART_WATERFALL, new Object[] {
            ChartConstants.DROP_REGION_X, "Item", ChartConstants.DROP_REGION_Y, "Amount" } }
      };

      for(Object[] bundle : bundles) {
         int type = (Integer) bundle[0];
         Object[] drops = (Object[]) bundle[1];
         VSChartInfo styleFirst = new DefaultVSChartInfo();
         styleFirst.setChartType(type);
         VSChartInfo fieldsFirst = new DefaultVSChartInfo();
         fieldsFirst.setChartType(type);

         // the binding editor fixes the frames after each change, as the type change does
         for(int i = 0; i < drops.length; i += 2) {
            int region = (Integer) drops[i];
            String name = (String) drops[i + 1];
            ChartRef ref = place(styleFirst, region, name);
            GraphUtil.fixVisualFrames(styleFirst, modern());
            ChartCreationDefaults.afterDrop(styleFirst, region, Arrays.asList(ref), modern(),
                                            order);
            place(fieldsFirst, region, name);
         }

         GraphUtil.fixVisualFrames(fieldsFirst, modern());
         ChartCreationDefaults.afterTypeChange(fieldsFirst, GraphTypes.CHART_BAR, type, modern(),
                                               order);

         assertTrue(applied(fieldsFirst, type), "premise: the defaults apply to type " + type);
         assertEquals(xml(fieldsFirst), xml(styleFirst), "type " + type);
      }
   }

   // the slice sorted, the category ordered, or the colour bound
   private static boolean applied(VSChartInfo info, int type) {
      if(GraphTypes.isPie(type)) {
         return ((VSChartDimensionRef) info.getColorField().getDataRef()).getOrder() ==
            XConstants.SORT_VALUE_DESC;
      }

      if(GraphTypes.isWaterfall(type)) {
         return ((VSChartDimensionRef) info.getXField(0)).getOrder() == XConstants.SORT_SPECIFIC;
      }

      return info.getColorField() != null;
   }

   // a measure when the name is Sales or Amount, else a dimension
   private static ChartRef place(VSChartInfo info, int region, String name) {
      ChartRef ref = "Sales".equals(name) || "Amount".equals(name) ? sum(name) : dim(name);

      switch(region) {
      case ChartConstants.DROP_REGION_X:
         info.addXField(ref);
         break;
      case ChartConstants.DROP_REGION_Y:
         info.addYField(ref);
         break;
      case ChartConstants.DROP_REGION_COLOR:
         info.setColorField(aesthetic(ref));
         break;
      case ChartConstants.DROP_REGION_SIZE:
         info.setSizeField(aesthetic(ref));
         break;
      default:
         info.addGroupField(ref);
      }

      return ref;
   }

   private static String xml(ChartInfo info) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      ((VSChartInfo) info).writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static final ChartCreationDefaults.SourceOrder SO_NONE =
      ChartCreationDefaults.SourceOrder.NONE;

   private static VizContext modern() {
      return VizContext.of(VizMark.MODERN_LIGHT);
   }

   private static ChartCreationDefaults.SourceOrder reader(String... values) {
      return d -> new ArrayList<Object>(Arrays.asList(values));
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef ref = new VSChartDimensionRef(new AttributeRef(null, name));
      ref.setDataType(XSchema.STRING);
      ref.setGroupColumnValue(name);
      return ref;
   }

   private static VSChartAggregateRef sum(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new AttributeRef(null, name));
      ref.setColumnValue(name);
      ref.setFormula(AggregateFormula.SUM);
      return ref;
   }

   private static AestheticRef aesthetic(inetsoft.uql.erm.DataRef ref) {
      AestheticRef aes = new VSAestheticRef();
      aes.setDataRef(ref);
      return aes;
   }

   private static VSChartInfo pie(VSChartDimensionRef slice, boolean onColor) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_PIE);
      info.addYField(sum("Sales"));

      if(onColor) {
         info.setColorField(aesthetic(slice));
      }
      else {
         info.setShapeField(aesthetic(slice));
      }

      return info;
   }

   // the dimensions on Y, the last one the task, and Start and End with no aggregate
   private static GanttVSChartInfo gantt(VSChartDimensionRef... ys) {
      GanttVSChartInfo info = new GanttVSChartInfo();
      info.setChartType(GraphTypes.CHART_GANTT);

      for(VSChartDimensionRef y : ys) {
         info.addYField(y);
      }

      info.setStartField(detail("Start"));
      info.setEndField(detail("End"));
      return info;
   }

   private static VSChartAggregateRef detail(String name) {
      VSChartAggregateRef ref = sum(name);
      ref.setFormula(AggregateFormula.NONE);
      return ref;
   }

   private static VSChartInfo waterfall(VSChartDimensionRef item, boolean inverted) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_WATERFALL);

      if(inverted) {
         info.addYField(item);
         info.addXField(sum("Amount"));
      }
      else {
         info.addXField(item);
         info.addYField(sum("Amount"));
      }

      return info;
   }
}
