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
package inetsoft.web.binding.handler;

import inetsoft.report.composition.graph.calc.ChangeCalc;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.graph.Calculator;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Colour-bound words follow their series through binding edits.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleSeriesSyncTest {
   @Test
   void aFormulaChangeMovesTheKey() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      ChartVSAssemblyInfo newInfo = info(
         title(SeriesKey.measure("Sum(Sales)"), SeriesKey.value("Sum(Sales)", "Region", "West")),
         agg("Sales", "Average", null));

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure("Average(Sales)"), series(newInfo, 0));
      assertEquals(SeriesKey.value("Average(Sales)", "Region", "West"), series(newInfo, 1));
   }

   @Test
   void aCalculationChangeMovesTheKey() {
      Calculator calc = mock(Calculator.class);
      when(calc.getPrefix()).thenReturn("Change of ");
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      ChartVSAssemblyInfo newInfo = info(title(SeriesKey.measure("Sum(Sales)")),
                                         agg("Sales", "Sum", calc));

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure("Change of Sum(Sales)"), series(newInfo, 0));
   }

   @Test
   void onlyOneToOnePairsMove() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null),
                                         agg("Sales", "Max", null));
      ChartVSAssemblyInfo newInfo = info(
         title(SeriesKey.measure("Sum(Sales)"), SeriesKey.measure("Max(Sales)")),
         agg("Sales", "Average", null), agg("Sales", "Min", null));

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure("Sum(Sales)"), series(newInfo, 0));
      assertEquals(SeriesKey.measure("Max(Sales)"), series(newInfo, 1));
   }

   @Test
   void aNullColumnNeverPairs() {
      ChartVSAssemblyInfo oldInfo = info(null, noColumn("Sum"));
      String name = oldInfo.getVSChartInfo().getAggregateRefs()[0].getFullName();
      ChartVSAssemblyInfo newInfo = info(title(SeriesKey.measure(name)), noColumn("Average"));
      assertNull(((VSChartAggregateRef) newInfo.getVSChartInfo().getYField(0)).getColumnValue(),
                 "premise: no column");

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure(name), series(newInfo, 0));
   }

   @Test
   void aPlainOrSeriesFreeTitleIsUntouched() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      ChartVSAssemblyInfo plain = info(null, agg("Sales", "Average", null));
      String before = plain.getVSChartInfo().getAggregateRefs()[0].getFullName();

      RichTitleSeriesSync.sync(oldInfo, plain);

      assertNull(plain.getRichTitle());
      assertEquals(before, plain.getVSChartInfo().getAggregateRefs()[0].getFullName());

      ChartVSAssemblyInfo free = info(title((SeriesKey) null), agg("Sales", "Average", null));
      RichTitle expected = free.getRichTitle().clone();

      RichTitleSeriesSync.sync(oldInfo, free);

      assertEquals(expected, free.getRichTitle());
      assertDoesNotThrow(() -> RichTitleSeriesSync.sync(null, null));
   }

   @Test
   void aFormulaChangeUnderDateComparisonMovesTheKey() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      String runtime = withDateComparison(oldInfo);
      ChartVSAssemblyInfo newInfo = info(title(SeriesKey.measure("Sum(Sales)")),
                                         agg("Sales", "Average", null));
      assertNotEquals("Sum(Sales)", runtime, "premise: the runtime name differs");

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure("Average(Sales)"), series(newInfo, 0));
   }

   @Test
   void anUnrelatedEditUnderDateComparisonMovesNothing() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      String runtime = withDateComparison(oldInfo);
      ChartVSAssemblyInfo newInfo = info(
         title(SeriesKey.measure("Sum(Sales)"), SeriesKey.measure(runtime)),
         agg("Sales", "Sum", null), agg("Profit", "Min", null));

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(SeriesKey.measure("Sum(Sales)"), series(newInfo, 0));
      assertEquals(SeriesKey.measure(runtime), series(newInfo, 1));
   }

   // the runtime y fields of the info as date comparison leaves them; the calculated name
   private static String withDateComparison(ChartVSAssemblyInfo info) {
      VSChartAggregateRef runtime = (VSChartAggregateRef) info.getVSChartInfo().getYField(0).clone();
      ChangeCalc calc = new ChangeCalc();
      calc.setComparisonDateDims(new ArrayList<>());
      runtime.setCalculator(calc);
      info.getVSChartInfo().setRTYFields(new ChartRef[] { runtime });
      return runtime.getFullName();
   }

   @Test
   void aFormulaChangeMovesTheComparedMeasure() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null), agg("Cost", "Sum", null));
      ChartVSAssemblyInfo newInfo = info(calls("Sum(Sales)", "Sum(Cost)"),
                                         agg("Sales", "Average", null), agg("Cost", "Sum", null));
      newInfo.setName("Chart1");
      TextRun named = new TextRun("n", "=Chart1.dateComparison.change('Sum(Sales)')");
      TextRun other = new TextRun("o", "=Chart2.dateComparison.change('Sum(Sales)')");
      newInfo.getRichTitle().getCells().get(0).getRuns().addAll(java.util.List.of(named, other));
      assertFalse(newInfo.getRichTitle().hasSeries(), "premise");

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(DateComparisonExpressions.changeValue("Average(Sales)"), value(newInfo, 0));
      assertEquals(DateComparisonExpressions.percentChangeValue("Average(Sales)"),
                   value(newInfo, 1));
      assertEquals(DateComparisonExpressions.changeValue("Sum(Cost)"), value(newInfo, 2));
      assertEquals("=Chart1.dateComparison.change('Average(Sales)')", value(newInfo, 4));
      assertEquals("=Chart2.dateComparison.change('Sum(Sales)')", value(newInfo, 5));
   }

   @Test
   void aFormulaChangeMovesAMeasureBoundToAnInput() {
      VSChartAggregateRef average = agg("$(Pick)", "Average", null);
      average.setDataRef(new BaseField("Sales"));
      VSChartAggregateRef sum = agg("$(Pick)", "Sum", null);
      sum.setDataRef(new BaseField("Sales"));
      ChartVSAssemblyInfo newInfo = info(calls("Average($(Pick))", "Average(Sales)"), sum);

      RichTitleSeriesSync.sync(info(null, average), newInfo);

      assertEquals(DateComparisonExpressions.changeValue("Sum($(Pick))"), value(newInfo, 0));
      assertEquals(DateComparisonExpressions.changeValue("Sum(Sales)"), value(newInfo, 2));
   }

   // the chart was opened from its file, and the author ended the expression with a line
   @Test
   void aFormulaChangePairsTheSavedAndTheEditedText() {
      ChartVSAssemblyInfo newInfo = info(calls("Average(=a\nb)"),
                                         agg("=a\r\nb\r\n", "Sum", null));

      RichTitleSeriesSync.sync(info(null, agg("=a\nb", "Average", null)), newInfo);

      assertEquals(DateComparisonExpressions.changeValue("Sum(=a\nb)"), value(newInfo, 0));
   }

   @Test
   void renameBindingColKeepsAnInputAsTheAggregate() {
      ChartVSAssembly assembly = new ChartVSAssembly();
      ChartVSAssemblyInfo info = assembly.getChartInfo();
      info.setVSChartInfo(new DefaultVSChartInfo());
      VSChartAggregateRef ref = agg("Calc1", "Sum", null);
      ref.setFormulaValue("$(Agg)");
      info.getVSChartInfo().addYField(ref);
      info.setRichTitle(calls("$(Agg)(Calc1)"));

      assembly.renameBindingCol("Calc1", "Calc2");

      String name = inetsoft.report.composition.graph.SeriesNames.dynamicName(
         (VSChartAggregateRef) info.getVSChartInfo().getYField(0));
      assertEquals("$(Agg)(Calc2)", name);
      assertEquals(DateComparisonExpressions.changeValue(name), value(info, 0));
   }

   @Test
   void aRemovedMeasureKeepsItsName() {
      ChartVSAssemblyInfo oldInfo = info(null, agg("Sales", "Sum", null));
      ChartVSAssemblyInfo newInfo = info(calls("Sum(Sales)"), agg("Cost", "Sum", null));

      RichTitleSeriesSync.sync(oldInfo, newInfo);

      assertEquals(DateComparisonExpressions.changeValue("Sum(Sales)"), value(newInfo, 0));
   }

   @Test
   void renameBindingColRenamesTheComparedMeasure() {
      ChartVSAssembly assembly = new ChartVSAssembly();
      ChartVSAssemblyInfo info = assembly.getChartInfo();
      info.setVSChartInfo(new DefaultVSChartInfo());
      info.getVSChartInfo().addYField(agg("Calc1", "Sum", null));
      info.setRichTitle(calls("Sum(Calc1)", "Sum(Calc10)"));

      assembly.renameBindingCol("Calc1", "It's 2");

      assertEquals(DateComparisonExpressions.changeValue("Sum(It's 2)"), value(info, 0));
      assertEquals(DateComparisonExpressions.percentChangeValue("Sum(It's 2)"), value(info, 1));
      assertEquals(DateComparisonExpressions.changeValue("Sum(Calc10)"), value(info, 2));
   }

   // a change and a percent change of each measure
   private static RichTitle calls(String... measures) {
      RichTitle title = title();

      for(String measure : measures) {
         title.getCells().get(0).getRuns().addAll(java.util.List.of(
            new TextRun("c" + measure, DateComparisonExpressions.changeValue(measure)),
            new BadgeRun("p" + measure, DateComparisonExpressions.percentChangeValue(measure))));
      }

      return title;
   }

   private static String value(ChartVSAssemblyInfo info, int index) {
      return ((TextRun) info.getRichTitle().getRuns().get(index)).getValue().getDValue();
   }

   @Test
   void renameBindingColRewritesKeys() {
      ChartVSAssembly assembly = new ChartVSAssembly();
      ChartVSAssemblyInfo info = assembly.getChartInfo();
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.addYField(agg("Calc1", "Sum", null));
      info.setVSChartInfo(cinfo);
      info.setRichTitle(title(SeriesKey.measure("Sum(Calc1)"),
                              SeriesKey.value("Sum(Calc1)", "Calc1", "x"),
                              SeriesKey.value("Region", "Calc1")));

      assembly.renameBindingCol("Calc1", "Calc2");

      assertEquals(SeriesKey.measure("Sum(Calc2)"), series(info, 0));
      assertEquals(SeriesKey.value("Sum(Calc2)", "Calc2", "x"), series(info, 1));
      assertEquals(SeriesKey.value("Region", "Calc1"), series(info, 2));
   }

   private static SeriesKey series(ChartVSAssemblyInfo info, int index) {
      return info.getRichTitle().getRuns().get(index).getSeries();
   }

   private static ChartVSAssemblyInfo info(RichTitle title, VSChartAggregateRef... aggs) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      VSChartInfo cinfo = new DefaultVSChartInfo();

      for(VSChartAggregateRef agg : aggs) {
         cinfo.addYField(agg);
      }

      info.setVSChartInfo(cinfo);

      if(title != null) {
         info.setRichTitle(title);
      }

      return info;
   }

   private static VSChartAggregateRef noColumn(String formula) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setFormula(AggregateFormula.getFormula(formula));
      return ref;
   }

   private static VSChartAggregateRef agg(String column, String formula, Calculator calc) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(column));
      ref.setColumnValue(column);
      ref.setFormula(AggregateFormula.getFormula(formula));
      ref.setCalculator(calc);
      return ref;
   }

   // one run per key; a null key leaves its run without a series
   private static RichTitle title(SeriesKey... keys) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(int i = 0; i < keys.length; i++) {
         TextRun run = new TextRun("r" + i, "Text " + i);

         if(keys[i] != null) {
            run.setForeground(RunColor.series(keys[i]));
         }

         cell.getRuns().add(run);
      }

      title.getCells().add(cell);
      return title;
   }
}
