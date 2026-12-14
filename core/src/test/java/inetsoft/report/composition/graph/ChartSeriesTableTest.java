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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.IntervalElement;
import inetsoft.report.composition.graph.calc.ChangeCalc;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.Calculator;
import inetsoft.uql.viewsheet.graph.ChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.SeriesKey;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The series table takes each colour-legend series and its colour from a built graph.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartSeriesTableTest {
   @Test
   void aCategoricalFrameGivesEachValueItsColour() {
      CategoricalColorFrame frame = regionFrame();
      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertEquals(frame.getColor("West"), table.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(frame.getColor("East"), table.colorOf(SeriesKey.value(REGION, "East")));
      assertNotNull(table.colorOf(SeriesKey.value(REGION, "West")));
      assertNull(table.colorOf(SeriesKey.value(REGION, "North")));
      assertNull(table.colorOf(SeriesKey.value("Other", "West")));
      assertNull(table.colorOf(null));
      // the legend's order
      assertEquals(Arrays.stream(frame.getValues()).map(SeriesKey::text).toList(),
                   table.getEntries().stream().map(e -> e.key().getValue()).toList());
      assertEquals("West", entry(table, SeriesKey.value(REGION, "West")).label());
   }

   @Test
   void aMultiMeasureFrameGivesEachMeasureItsColour() {
      MultiMeasureColorFrame frame = new MultiMeasureColorFrame(
         false, new String[] { SALES, PROFIT }, new Color[] { Color.RED, Color.BLUE });
      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertEquals(frame.getColor(SALES), table.colorOf(SeriesKey.measure(SALES)));
      assertEquals(frame.getColor(PROFIT), table.colorOf(SeriesKey.measure(PROFIT)));
      assertNotNull(table.colorOf(SeriesKey.measure(SALES)));
      assertNull(table.colorOf(SeriesKey.measure("Sum(Cost)")));
      assertEquals(List.of(SALES, PROFIT),
                   table.getEntries().stream().map(e -> e.key().getAggregate()).toList());

      for(ChartSeriesTable.Entry entry : table.getEntries()) {
         assertTrue(entry.key().isMeasure());
         assertTrue(entry.fixed(), entry.key() + " is a fixed measure colour");
         assertEquals(entry.key().getAggregate(), entry.label());
      }
   }

   @Test
   void aHiddenColourLegendStillGivesColours() {
      CategoricalColorFrame frame = regionFrame();
      Color west = frame.getColor("West");
      Color east = frame.getColor("East");
      frame.getLegendSpec().setVisible(false);
      assertFalse(frame.isVisible(), "premise: the legend frame is hidden");

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertEquals(west, table.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(east, table.colorOf(SeriesKey.value(REGION, "East")));
   }

   @Test
   void brushingDoesNotDimTheTable() {
      CategoricalColorFrame frame = regionFrame();
      HLColorFrame highlight = new HLColorFrame(null, null, null);
      highlight.setDefaultColor(Color.LIGHT_GRAY);
      CompositeColorFrame source = new CompositeColorFrame();
      source.addFrame(highlight);
      source.addFrame(frame);

      ChartSeriesTable table = ChartSeriesTable.of(graph(source), null);

      assertEquals(frame.getColor("West"), table.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(frame.getColor("East"), table.colorOf(SeriesKey.value(REGION, "East")));
      assertEquals(2, table.getEntries().size());

      CompositeColorFrame companion = new CompositeColorFrame();
      companion.addFrame(new CompanionBrushColorFrame(highlight, false, frame, false));
      companion.addFrame(frame);
      ChartSeriesTable table2 = ChartSeriesTable.of(graph(companion), null);

      assertEquals(frame.getColor("West"), table2.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(2, table2.getEntries().size());
   }

   @Test
   void aGradientGivesNoEntries() {
      GradientColorFrame frame = new GradientColorFrame(SALES_COL);
      frame.init(data());

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertTrue(table.getEntries().isEmpty());
      assertNull(table.colorOf(SeriesKey.value(SALES_COL, "100")));
   }

   @Test
   void anExplicitMappingIsFixed() {
      CategoricalColorFrame frame = regionFrame();
      frame.setColor("West", Color.RED);

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertEquals(Color.RED, table.colorOf(SeriesKey.value(REGION, "West")));
      assertTrue(entry(table, SeriesKey.value(REGION, "West")).fixed());
      assertFalse(entry(table, SeriesKey.value(REGION, "East")).fixed());
   }

   @Test
   void aPaletteDerivedColourIsNotFixed() {
      CategoricalColorFrame frame = regionFrame();
      // as a render's colour sync leaves it
      frame.setDerivedColor("East", frame.getColor("East"));
      assertTrue(frame.isStatic("East"), "premise: a derived colour reads as static");

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertFalse(entry(table, SeriesKey.value(REGION, "East")).fixed());
   }

   @Test
   void aLegendAliasIsTheLabel() {
      CategoricalColorFrame frame = regionFrame();
      DefaultTextFrame aliases = new DefaultTextFrame();
      aliases.setText("West", "Western");
      frame.getLegendSpec().setTextFrame(aliases);

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertEquals("Western", entry(table, SeriesKey.value(REGION, "West")).label());
      assertEquals("East", entry(table, SeriesKey.value(REGION, "East")).label());
   }

   @Test
   void multiStyleValuesCarryTheirAggregate() {
      CategoricalColorFrame salesFrame = new CategoricalColorFrame(REGION);
      salesFrame.init(new Object[] { "West", "East" }, new Color[] { Color.RED, Color.ORANGE });
      CategoricalColorFrame profitFrame = new CategoricalColorFrame(REGION);
      profitFrame.init(new Object[] { "West", "East" }, new Color[] { Color.BLUE, Color.CYAN });
      EGraph graph = new EGraph();
      // a brushed chart's all-data element carries a prefixed var
      graph.addElement(element(BrushDataSet.ALL_HEADER_PREFIX + SALES, salesFrame));
      graph.addElement(element(PROFIT, profitFrame));
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);

      ChartSeriesTable table = ChartSeriesTable.of(graph, info);

      assertEquals(salesFrame.getColor("West"),
                   table.colorOf(SeriesKey.value(SALES, REGION, "West")));
      assertEquals(profitFrame.getColor("West"),
                   table.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      assertNotEquals(table.colorOf(SeriesKey.value(SALES, REGION, "West")),
                      table.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      // no stored aggregate: the first West in legend order, the Sum(Sales) element's red
      assertEquals(salesFrame.getColor("West"), table.colorOf(SeriesKey.value(REGION, "West")));
      assertNull(table.colorOf(SeriesKey.value(REGION, "North")));
      assertEquals(4, table.getEntries().size());
   }

   @Test
   void aMultiStyleSwitchStillFindsTheValue() {
      CategoricalColorFrame salesFrame = new CategoricalColorFrame(REGION);
      salesFrame.init(new Object[] { "West", "East" }, new Color[] { Color.RED, Color.ORANGE });
      CategoricalColorFrame profitFrame = new CategoricalColorFrame(REGION);
      profitFrame.init(new Object[] { "West", "East" }, new Color[] { Color.BLUE, Color.CYAN });
      EGraph multi = new EGraph();
      multi.addElement(element(SALES, salesFrame));
      multi.addElement(element(PROFIT, profitFrame));
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);

      // the key was written before the chart went multi-style
      ChartSeriesTable table = ChartSeriesTable.of(multi, info);
      assertEquals(salesFrame.getColor("West"), table.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(salesFrame.getColor("East"), table.colorOf(SeriesKey.value(REGION, "East")));
      assertEquals(profitFrame.getColor("West"),
                   table.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      assertNull(table.colorOf(SeriesKey.value(REGION, "North")));
      assertNull(table.colorOf(SeriesKey.value("Other", "West")));

      // and the other way round
      ChartSeriesTable single = ChartSeriesTable.of(graph(salesFrame), null);
      assertEquals(salesFrame.getColor("West"),
                   single.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      assertNull(single.colorOf(SeriesKey.value(PROFIT, REGION, "North")));
   }

   @Test
   void aDateComparisonMeasureFindsItsColour() {
      VSChartAggregateRef ref = aggregate(SALES_COL, "Sum", dateComparison());
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { ref });
      String runtime = ref.getFullName();
      assertNotEquals(SALES, runtime, "premise");
      MultiMeasureColorFrame frame = new MultiMeasureColorFrame(
         false, new String[] { runtime, PROFIT }, new Color[] { Color.RED, Color.BLUE });

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), info);

      assertEquals(Color.RED, table.colorOf(SeriesKey.measure(runtime)));
      assertEquals(Color.RED, table.colorOf(SeriesKey.measure(SALES)));
      assertEquals(Color.BLUE, table.colorOf(SeriesKey.measure(PROFIT)));
      assertNull(table.colorOf(SeriesKey.measure("Sum(Cost)")));

      // without the calculator the design name is not recorded
      assertNull(ChartSeriesTable.of(graph(frame), null).colorOf(SeriesKey.measure(SALES)));
   }

   @Test
   void aKeyIsStoredUnderItsDesignName() {
      VSChartAggregateRef sales = aggregate(SALES_COL, "Sum", dateComparison());
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { sales });
      String runtime = sales.getFullName();
      assertNotEquals(SALES, runtime, "premise");
      CategoricalColorFrame frame = new CategoricalColorFrame(REGION);
      frame.init(new Object[] { "West" }, new Color[] { Color.RED });
      EGraph graph = new EGraph();
      graph.addElement(element(runtime, frame));
      graph.addElement(element(PROFIT, new MultiMeasureColorFrame(
         false, new String[] { runtime, PROFIT }, new Color[] { Color.BLUE, Color.GREEN })));

      ChartSeriesTable table = ChartSeriesTable.of(graph, info);

      assertEquals(SeriesKey.measure(SALES), table.storedKey(SeriesKey.measure(runtime)));
      assertEquals(SeriesKey.value(SALES, REGION, "West"),
                   table.storedKey(SeriesKey.value(runtime, REGION, "West")));
      assertEquals(SeriesKey.measure(PROFIT), table.storedKey(SeriesKey.measure(PROFIT)));
      assertEquals(SeriesKey.value(REGION, "East"),
                   table.storedKey(SeriesKey.value(REGION, "East")));
   }

   @Test
   void aMeasureKeyNeverTakesAValueEntry() {
      VSChartAggregateRef sales = aggregate(SALES_COL, "Sum", dateComparison());
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { sales });
      CategoricalColorFrame frame = new CategoricalColorFrame(REGION);
      frame.init(new Object[] { "West", "East" }, new Color[] { Color.RED, Color.ORANGE });
      EGraph graph = new EGraph();
      graph.addElement(element(sales.getFullName(), frame));

      ChartSeriesTable table = ChartSeriesTable.of(graph, info);

      assertNull(table.colorOf(SeriesKey.measure(SALES)));
      assertEquals(Color.RED, table.colorOf(SeriesKey.value(SALES, REGION, "West")));
   }

   @Test
   void aValueKeyKeepsItsMeasureUnderDateComparison() {
      VSChartAggregateRef sales = aggregate(SALES_COL, "Sum", dateComparison());
      VSChartAggregateRef profit = aggregate("Profit", "Sum", dateComparison());
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { sales, profit });
      CategoricalColorFrame salesFrame = new CategoricalColorFrame(REGION);
      salesFrame.init(new Object[] { "West" }, new Color[] { Color.RED });
      CategoricalColorFrame profitFrame = new CategoricalColorFrame(REGION);
      profitFrame.init(new Object[] { "West" }, new Color[] { Color.BLUE });
      EGraph graph = new EGraph();
      graph.addElement(element(sales.getFullName(), salesFrame));
      graph.addElement(element(profit.getFullName(), profitFrame));

      ChartSeriesTable table = ChartSeriesTable.of(graph, info);

      assertEquals(Color.BLUE, table.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      assertEquals(Color.RED, table.colorOf(SeriesKey.value(SALES, REGION, "West")));
      // no stored measure: the first West
      assertEquals(Color.RED, table.colorOf(SeriesKey.value(REGION, "West")));

      // the measure was dropped: its word goes absent, not onto the other measure's colour
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { profit });
      EGraph rest = new EGraph();
      rest.addElement(element(profit.getFullName(), profitFrame));
      ChartSeriesTable after = ChartSeriesTable.of(rest, info);

      assertNull(after.colorOf(SeriesKey.value(SALES, REGION, "West")));
      assertEquals(Color.BLUE, after.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
   }

   @Test
   void aDiscreteMeasureUnderDateComparisonKeepsItsPrefix() {
      VSChartAggregateRef ref = aggregate(SALES_COL, "Sum", dateComparison());
      ref.setDiscrete(true);
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { ref });
      String stored = ChartAggregateRef.DISCRETE_PREFIX + SALES;
      assertTrue(ref.getFullName().startsWith(ChartAggregateRef.DISCRETE_PREFIX), "premise");
      MultiMeasureColorFrame frame = new MultiMeasureColorFrame(
         false, new String[] { ref.getFullName() }, new Color[] { Color.RED });

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), info);

      assertEquals(Color.RED, table.colorOf(SeriesKey.measure(stored)));
   }

   @Test
   void onlyDateComparisonRenamesAMeasureForItsKey() {
      Calculator running = mock(Calculator.class);
      when(running.getPrefix()).thenReturn("Running Total of ");
      VSChartAggregateRef ref = aggregate(SALES_COL, "Sum", running);
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.getAggregateRefs()).thenReturn(new VSDataRef[] { ref });
      MultiMeasureColorFrame frame = new MultiMeasureColorFrame(
         false, new String[] { ref.getFullName() }, new Color[] { Color.RED });

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), info);

      assertEquals(Color.RED, table.colorOf(SeriesKey.measure(ref.getFullName())));
      assertNull(table.colorOf(SeriesKey.measure(SALES)));
   }

   private static Calculator dateComparison() {
      ChangeCalc calc = new ChangeCalc();
      calc.setComparisonDateDims(new ArrayList<>());
      return calc;
   }

   private static VSChartAggregateRef aggregate(String column, String formula, Calculator calc) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(column));
      ref.setColumnValue(column);
      ref.setFormula(AggregateFormula.getFormula(formula));
      ref.setCalculator(calc);
      return ref;
   }

   @Test
   void aStackedMeasuresFrameGivesEachMeasureItsColour() {
      // as GraphGenerator.getColorFrame builds it for stacked measures with no colour field
      MultiMeasureColorFrame measures = new MultiMeasureColorFrame(
         false, new String[] { SALES, PROFIT }, new Color[] { Color.RED, Color.BLUE });
      StackedMeasuresColorFrame stacked = new StackedMeasuresColorFrame(measures);
      EGraph graph = new EGraph();
      graph.addElement(stackedElement(stacked));
      DataSet data = measureData();

      ChartSeriesTable table = ChartSeriesTable.of(graph, null);

      // the colour the plot draws each measure's segment with
      assertEquals(stacked.getColor(data, SALES, 0), table.colorOf(SeriesKey.measure(SALES)));
      assertEquals(stacked.getColor(data, PROFIT, 0), table.colorOf(SeriesKey.measure(PROFIT)));
      assertNotNull(table.colorOf(SeriesKey.measure(SALES)));
      assertNotEquals(table.colorOf(SeriesKey.measure(SALES)),
                      table.colorOf(SeriesKey.measure(PROFIT)));
      assertEquals(List.of(SALES, PROFIT),
                   table.getEntries().stream().map(e -> e.key().getAggregate()).toList());
      assertTrue(table.getEntries().stream().allMatch(ChartSeriesTable.Entry::fixed));
   }

   @Test
   void aStackedFrameListsTheValuesOfItsMeasureFrames() {
      // as GraphGenerator.setupStackedMeasureFrame fills it from each measure's colour field
      CategoricalColorFrame salesFrame = new CategoricalColorFrame(REGION);
      salesFrame.init(new Object[] { "West", "East" }, new Color[] { Color.RED, Color.ORANGE });
      CategoricalColorFrame profitFrame = new CategoricalColorFrame(REGION);
      profitFrame.init(new Object[] { "West", "East" }, new Color[] { Color.BLUE, Color.CYAN });
      MultiMeasureColorFrame others = new MultiMeasureColorFrame(
         false, new String[] { SALES, PROFIT }, new Color[] { Color.GREEN, Color.PINK });
      StackedMeasuresColorFrame stacked = new StackedMeasuresColorFrame(others);
      stacked.setFrame(SALES, salesFrame);
      stacked.setFrame(PROFIT, profitFrame);
      stacked.setLegendSpec(salesFrame.getLegendSpec());
      EGraph graph = new EGraph();
      graph.addElement(stackedElement(stacked));
      DataSet data = measureData();

      ChartSeriesTable plain = ChartSeriesTable.of(graph, null);

      assertEquals(stacked.getColor(data, SALES, 0),
                   plain.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(salesFrame.getColor("East"), plain.colorOf(SeriesKey.value(REGION, "East")));
      // the legend shows the measures' frames, not the default
      assertNull(plain.colorOf(SeriesKey.measure(SALES)));

      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);
      ChartSeriesTable multi = ChartSeriesTable.of(graph, info);

      assertEquals(stacked.getColor(data, SALES, 0),
                   multi.colorOf(SeriesKey.value(SALES, REGION, "West")));
      assertEquals(stacked.getColor(data, PROFIT, 0),
                   multi.colorOf(SeriesKey.value(PROFIT, REGION, "West")));
      assertEquals(profitFrame.getColor("East"),
                   multi.colorOf(SeriesKey.value(PROFIT, REGION, "East")));
      assertEquals(4, multi.getEntries().size());
   }

   @Test
   void aStackedFrameSkipsAFrameNoVarReaches() {
      CategoricalColorFrame salesFrame = new CategoricalColorFrame(REGION);
      salesFrame.init(new Object[] { "West" }, new Color[] { Color.RED });
      CategoricalColorFrame stray = new CategoricalColorFrame(REGION);
      stray.init(new Object[] { "North" }, new Color[] { Color.BLUE });
      StackedMeasuresColorFrame stacked = new StackedMeasuresColorFrame(null);
      stacked.setFrame(SALES, salesFrame);
      stacked.setFrame("Sum(Cost)", stray);
      EGraph graph = new EGraph();
      graph.addElement(stackedElement(stacked));
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.isMultiStyles()).thenReturn(true);

      ChartSeriesTable table = ChartSeriesTable.of(graph, info);

      assertEquals(salesFrame.getColor("West"),
                   table.colorOf(SeriesKey.value(SALES, REGION, "West")));
      // its measure is unknown, so it is not listed under another one
      assertNull(table.colorOf(SeriesKey.value(SALES, REGION, "North")));
      assertEquals(1, table.getEntries().size());
   }

   @Test
   void theFirstKeyWins() {
      CategoricalColorFrame first = new CategoricalColorFrame(REGION);
      first.init(new Object[] { "West" }, new Color[] { Color.RED });
      CategoricalColorFrame second = new CategoricalColorFrame(REGION);
      second.init(new Object[] { "West", "East" }, new Color[] { Color.BLUE, Color.CYAN });
      EGraph graph = new EGraph();
      graph.addElement(element(SALES, first));
      graph.addElement(element(SALES, second));

      ChartSeriesTable table = ChartSeriesTable.of(graph, null);

      assertEquals(first.getColor("West"), table.colorOf(SeriesKey.value(REGION, "West")));
      assertEquals(second.getColor("East"), table.colorOf(SeriesKey.value(REGION, "East")));
      assertEquals(List.of("West", "East"),
                   table.getEntries().stream().map(e -> e.key().getValue()).toList());
   }

   @Test
   void anItemTheLegendHidesIsMarkedAndKeepsItsColour() {
      MultiMeasureColorFrame measures = new MultiMeasureColorFrame(
         false, new String[] { SALES, PROFIT }, new Color[] { Color.RED, Color.BLUE });
      // as date comparison hides a measure's item
      measures.getLegendSpec().setVisible(PROFIT, false);

      ChartSeriesTable table = ChartSeriesTable.of(graph(measures), null);

      assertTrue(table.isLegendItemHidden(SeriesKey.measure(PROFIT)));
      assertFalse(table.isLegendItemHidden(SeriesKey.measure(SALES)));
      assertEquals(measures.getColor(PROFIT), table.colorOf(SeriesKey.measure(PROFIT)));
      assertEquals(2, table.getEntries().size());
      assertFalse(table.isLegendItemHidden(null));
      assertFalse(table.isLegendItemHidden(SeriesKey.measure("Sum(Cost)")));

      CategoricalColorFrame region = regionFrame();
      region.getLegendSpec().setVisible("East", false);
      ChartSeriesTable values = ChartSeriesTable.of(graph(region), null);

      assertTrue(values.isLegendItemHidden(SeriesKey.value(REGION, "East")));
      assertFalse(values.isLegendItemHidden(SeriesKey.value(REGION, "West")));
      assertEquals(region.getColor("East"), values.colorOf(SeriesKey.value(REGION, "East")));
   }

   @Test
   void aHiddenItemIsFoundByItsLegendLabel() {
      CategoricalColorFrame frame = regionFrame();
      DefaultTextFrame aliases = new DefaultTextFrame();
      aliases.setText("West", "Western");
      frame.getLegendSpec().setTextFrame(aliases);
      // the legend tests the label it shows
      frame.getLegendSpec().setVisible("Western", false);

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertTrue(table.isLegendItemHidden(SeriesKey.value(REGION, "West")));
      assertFalse(table.isLegendItemHidden(SeriesKey.value(REGION, "East")));
   }

   @Test
   void aHiddenLegendHidesNoSingleItem() {
      CategoricalColorFrame frame = regionFrame();
      frame.getLegendSpec().setVisible(false);

      ChartSeriesTable table = ChartSeriesTable.of(graph(frame), null);

      assertFalse(table.isLegendItemHidden(SeriesKey.value(REGION, "West")));
      assertFalse(table.isLegendItemHidden(SeriesKey.value(REGION, "East")));
   }

   @Test
   void aWalkThatFailsLeavesTheInheritedColours() {
      IntervalElement broken = new IntervalElement(REGION, SALES_COL) {
         @Override
         public ColorFrame getColorFrame() {
            throw new IllegalStateException("a broken frame");
         }
      };
      EGraph graph = new EGraph();
      graph.addElement(broken);
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(graph);
      RichTitle title = mock(RichTitle.class);
      when(title.hasSeries()).thenReturn(true);
      ChartVSAssemblyInfo info = mock(ChartVSAssemblyInfo.class);
      when(info.getRichTitle()).thenReturn(title);
      when(info.isRichTitleActive()).thenReturn(true);
      when(info.getSeriesColors()).thenReturn(ChartSeriesTable.of(graph(regionFrame()), null));

      assertDoesNotThrow(() -> ChartSeriesTable.record(pair, info));

      verify(info).setSeriesColors(null);
   }

   private static ChartSeriesTable.Entry entry(ChartSeriesTable table, SeriesKey key) {
      return table.getEntries().stream()
         .filter(e -> e.key().equals(key))
         .findFirst()
         .orElseThrow(() -> new AssertionError("no entry for " + key));
   }

   private static CategoricalColorFrame regionFrame() {
      CategoricalColorFrame frame = new CategoricalColorFrame(REGION);
      frame.init(data());
      return frame;
   }

   private static EGraph graph(ColorFrame frame) {
      EGraph graph = new EGraph();
      graph.addElement(element(SALES_COL, frame));
      return graph;
   }

   private static GraphElement element(String var, ColorFrame frame) {
      IntervalElement elem = new IntervalElement(REGION, var);
      elem.setColorFrame(frame);
      return elem;
   }

   // one bar stacking both measures
   private static GraphElement stackedElement(StackedMeasuresColorFrame frame) {
      IntervalElement elem = new IntervalElement(REGION, SALES);
      elem.addVar(PROFIT);
      elem.setColorFrame(frame);
      return elem;
   }

   private static DataSet measureData() {
      return new DefaultDataSet(new Object[][] {
         { REGION, SALES, PROFIT },
         { "West", 100, 10 },
         { "East", 200, 20 }
      });
   }

   private static DataSet data() {
      return new DefaultDataSet(new Object[][] {
         { REGION, SALES_COL },
         { "West", 100 },
         { "East", 200 }
      });
   }

   private static final String REGION = "Region";
   private static final String SALES_COL = "Sales";
   private static final String SALES = "Sum(Sales)";
   private static final String PROFIT = "Sum(Profit)";
}
