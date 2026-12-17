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
package inetsoft.report.composition.execution;

import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.composition.graph.calc.ChangeCalc;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Whether a series is in a chart's data, and which titles ask.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitlePresenceTest {
   @Test
   void aValueIsPresentWhenItsColumnHoldsIt() {
      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "Region", "Sales" },
         { "West", 10 },
         { "East", 20 },
      });

      assertEquals(Boolean.TRUE,
                   RichTitlePresence.present(SeriesKey.value("Region", "West"), null, data));
      assertEquals(Boolean.FALSE,
                   RichTitlePresence.present(SeriesKey.value("Region", "North"), null, data));
      assertEquals(Boolean.FALSE,
                   RichTitlePresence.present(SeriesKey.value("Area", "West"), null, data),
                   "no such column");
      assertNull(RichTitlePresence.present(SeriesKey.value("Region", "West"), null, null),
                 "no data is unknown");
   }

   @Test
   void anEmptyDataSetLacksEveryValue() {
      DefaultDataSet empty = new DefaultDataSet(new Object[][] { { "Region", "Sales" } });

      assertEquals(Boolean.FALSE,
                   RichTitlePresence.present(SeriesKey.value("Region", "West"), null, empty));
   }

   @Test
   void aValueIsComparedAsText() {
      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "Year", "Sales" },
         { 2025, 10 },
      });

      assertEquals(Boolean.TRUE, RichTitlePresence.present(
         SeriesKey.value("Year", SeriesKey.text(2025)), null, data));
   }

   @Test
   void aMeasureIsPresentWhenBound() {
      VSChartInfo info = new DefaultVSChartInfo();
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setDataRef(new AttributeRef("Sales"));
      sales.setFormulaValue("Sum");
      info.addYField(sales);
      assertEquals("Sum(Sales)", sales.getFullName(), "premise");

      assertEquals(Boolean.TRUE,
                   RichTitlePresence.present(SeriesKey.measure("Sum(Sales)"), info, null));
      assertEquals(Boolean.FALSE,
                   RichTitlePresence.present(SeriesKey.measure("Sum(Profit)"), info, null));
   }

   @Test
   void aMeasureIsPresentUnderDateComparison() {
      VSChartInfo info = new DefaultVSChartInfo();
      VSChartAggregateRef sales = new VSChartAggregateRef();
      sales.setDataRef(new AttributeRef("Sales"));
      sales.setFormulaValue("Sum");
      info.addYField(sales);
      VSChartAggregateRef runtime = (VSChartAggregateRef) sales.clone();
      ChangeCalc calc = new ChangeCalc();
      calc.setComparisonDateDims(new ArrayList<>());
      runtime.setCalculator(calc);
      info.setRTYFields(new ChartRef[] { runtime });
      assertNotEquals("Sum(Sales)", runtime.getFullName(), "premise: the runtime name differs");

      assertEquals(Boolean.TRUE,
                   RichTitlePresence.present(SeriesKey.measure("Sum(Sales)"), info, null));
      assertEquals(Boolean.TRUE,
                   RichTitlePresence.present(SeriesKey.measure(runtime.getFullName()), info, null));
      assertEquals(Boolean.FALSE,
                   RichTitlePresence.present(SeriesKey.measure("Sum(Profit)"), info, null));
   }

   @Test
   void needsPresenceOnlyForSeriesRunsThatHide() {
      TextRun plain = new TextRun("r1", "Sales");
      plain.setHideWhenEmpty(true);
      TextRun series = new TextRun("r2", "West");
      series.setForeground(RunColor.series(SeriesKey.value("Region", "West")));

      assertFalse(RichTitlePresence.needsPresence((RichTitle) null));
      assertFalse(RichTitlePresence.needsPresence(title(plain, series)),
                  "a run that hides has no series, the series run does not hide");

      series.setHideWhenEmpty(true);
      assertTrue(RichTitlePresence.needsPresence(title(plain, series)));
   }

   @Test
   void anInfoSymbolNeedsNoPresence() {
      SymbolRun info = new SymbolRun("r1", SymbolShape.INFO);
      info.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      info.setHideWhenEmpty(true);

      assertFalse(RichTitlePresence.needsPresence(title(info)),
                  "an info symbol hides on its tooltip only");
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(TitleRun run : runs) {
         cell.getRuns().add(run);
      }

      title.getCells().add(cell);
      return title;
   }
}
