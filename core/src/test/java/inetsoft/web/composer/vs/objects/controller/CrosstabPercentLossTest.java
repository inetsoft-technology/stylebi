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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.report.composition.graph.calc.PercentCalc;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSCrosstabInfo;
import inetsoft.uql.viewsheet.VSDimensionRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@code CrosstabPercentLoss}, which finds the crosstab percentages that Convert to
 * Freehand Table cannot keep (Bug #82462). The crosstab divides a percentage by the total of
 * all data when a Top/Bottom N ranking hides groups and the total is not displayed; Freehand
 * divides by the groups the ranking keeps.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CrosstabPercentLossTest {
   private static final String AGG = "Sum(wind)";

   @Test
   void bottomNWithHiddenTotalsIsReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), false, false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.BOTTOM_N, false);

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));
   }

   @Test
   void topNWithHiddenTotalsIsReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), false, false);
      ranking(info.getRuntimeRowHeaders()[1], XCondition.TOP_N, false);

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));
   }

   @Test
   void shownTotalsAreNotReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), true, true);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.BOTTOM_N, false);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void hidingOnlyTheColumnTotalIsNotReportedByRows() {
      // by rows the denominator is the row grand total pair, also without column headers
      // (the crosstab then has a dummy column header); the column total is irrelevant.
      // Verified live: the crosstab already showed the grand-total based values.
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     grandTotal(), true, false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, false);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void byColumnsOnlyTheColumnTotalMatters() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[0], new VSDimensionRef[] { dim("year") },
                                     grandTotal(), true, false);
      info.setPercentageByValue(XConstants.PERCENTAGE_BY_COL + "");
      ranking(info.getRuntimeColHeaders()[0], XCondition.TOP_N, false);

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));

      info.setRowTotalVisibleValue("false");
      info.setColTotalVisibleValue("true");
      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void aggregateOverAPreAggregatedColumnIsNamedLikeTheHeader() {
      PercentCalc calc = new PercentCalc();
      calc.setPercentageByValue(XConstants.PERCENTAGE_BY_ROW + "");
      VSAggregateRef agg = aggregate(XConstants.PERCENTAGE_OF_GRANDTOTAL, calc);
      agg.setColumnValue("Sum(wind)");
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     agg, false, false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, false);

      assertEquals(List.of(calc.getPrefix() + "Sum(wind)"),
                   CrosstabPercentLoss.findLostPercentColumns(info));
   }

   @Test
   void hidingOnlyTheRowTotalIsReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     grandTotal(), false, true);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, false);

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));
   }

   @Test
   void columnTotalIsNotNeededWhenThereAreColumnHeaders() {
      // by rows with column headers the denominator is the row grand total of the cell's column
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") },
                                     new VSDimensionRef[] { dim("type") }, grandTotal(), true,
                                     false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, false);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void innermostRankingWithOthersIsNotReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), false, false);
      ranking(info.getRuntimeRowHeaders()[1], XCondition.TOP_N, true);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void nonInnermostRankingWithOthersIsReported() {
      // the converter turns Others off for a non-innermost dimension
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), false, false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, true);

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));
   }

   @Test
   void noRankingIsNotReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year"), dim("type") },
                                     new VSDimensionRef[0], grandTotal(), false, false);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void aggregateWithoutPercentageIsNotReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     aggregate(XConstants.PERCENTAGE_NONE, null), false, false);
      ranking(info.getRuntimeRowHeaders()[0], XCondition.TOP_N, false);

      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void percentOfGroupNeedsTheSubtotalOfTheOuterDimension() {
      VSDimensionRef[] rows = { dim("year"), dim("type") };
      VSCrosstabInfo info = crosstab(rows, new VSDimensionRef[0],
                                     aggregate(XConstants.PERCENTAGE_OF_GROUP, null), true, true);
      ranking(info.getRuntimeRowHeaders()[1], XCondition.TOP_N, false);
      rows[0].setSubTotalVisibleValue("false");

      assertEquals(List.of(AGG), CrosstabPercentLoss.findLostPercentColumns(info));

      rows[0].setSubTotalVisibleValue("true");
      assertTrue(CrosstabPercentLoss.findLostPercentColumns(info).isEmpty());
   }

   @Test
   void percentOfDimensionIsReportedWithoutRanking() {
      PercentCalc calc = new PercentCalc();
      calc.setColumnName("year");
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     aggregate(XConstants.PERCENTAGE_OF_GRANDTOTAL, calc), true,
                                     true);

      assertEquals(1, CrosstabPercentLoss.findLostPercentColumns(info).size());
   }

   @Test
   void calculatorWithoutPercentageOptionIsReported() {
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     aggregate(XConstants.PERCENTAGE_NONE, new PercentCalc()),
                                     true, true);

      assertEquals(1, CrosstabPercentLoss.findLostPercentColumns(info).size());
   }

   @Test
   void differentDirectionOfTheCalculatorIsReported() {
      PercentCalc calc = new PercentCalc();
      calc.setPercentageByValue(XConstants.PERCENTAGE_BY_COL + "");
      VSCrosstabInfo info = crosstab(new VSDimensionRef[] { dim("year") }, new VSDimensionRef[0],
                                     aggregate(XConstants.PERCENTAGE_OF_GRANDTOTAL, calc), true,
                                     true);
      info.setPercentageByValue(XConstants.PERCENTAGE_BY_ROW + "");

      assertEquals(1, CrosstabPercentLoss.findLostPercentColumns(info).size());
   }

   private static VSAggregateRef grandTotal() {
      return aggregate(XConstants.PERCENTAGE_OF_GRANDTOTAL, null);
   }

   private static VSAggregateRef aggregate(int percentage, PercentCalc calc) {
      VSAggregateRef agg = new VSAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      agg.setPercentageOptionValue(percentage + "");
      agg.setCalculator(calc);
      return agg;
   }

   private static VSDimensionRef dim(String name) {
      VSDimensionRef dim = new VSDimensionRef(new ColumnRef(new AttributeRef(null, name)));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static void ranking(DataRef ref, int option, boolean others) {
      VSDimensionRef dim = (VSDimensionRef) ref;
      dim.setRankingOptionValue(option + "");
      dim.setRankingNValue("3");
      dim.setRankingColValue(AGG);
      dim.setGroupOthersValue(others + "");
   }

   /**
    * Create the runtime state of a crosstab, by rows unless changed by the caller.
    */
   private static VSCrosstabInfo crosstab(VSDimensionRef[] rows, VSDimensionRef[] cols,
                                          VSAggregateRef agg, boolean rowTotal, boolean colTotal)
   {
      VSCrosstabInfo info = new VSCrosstabInfo();
      info.setRuntimeRowHeaders(rows);
      info.setRuntimeColHeaders(cols);
      info.setRuntimeAggregates(new DataRef[] { agg });
      info.setRowTotalVisibleValue(rowTotal + "");
      info.setColTotalVisibleValue(colTotal + "");
      info.setPercentageByValue(XConstants.PERCENTAGE_BY_ROW + "");

      for(VSDimensionRef dim : rows) {
         dim.setSubTotalVisibleValue("true");
      }

      return info;
   }
}
