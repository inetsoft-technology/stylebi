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

import inetsoft.report.composition.graph.calc.PercentCalc;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.VSAggregateRef;
import inetsoft.uql.viewsheet.VSDimensionRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85238: a crosstab ranking by a percent measure names it by its full name, which carries the
 * percentage-by direction. A change of that name must not move the ranking to the first measure.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CrosstabRankingMeasureRenameTest {
   private static final String FIRST = "Sum(Quantity)";
   private static final String BASE = "Sum(Total)";

   @Test
   void rankingFollowsAChangedPercentageByDirection() {
      String byColumn = percent(XConstants.PERCENTAGE_BY_COL).getPrefix() + BASE;
      PercentCalc byRow = percent(XConstants.PERCENTAGE_BY_ROW);
      VSDimensionRef dim = rank(byColumn, measure("Quantity", null), measure("Total", byRow));

      assertEquals(byRow.getPrefix() + BASE, dim.getRankingColValue());
      assertEquals(byRow.getPrefix() + BASE, dim.getRankingCol());
   }

   @Test
   void rankingByThePlainNameFollowsAnAddedPercentCalculator() {
      PercentCalc calc = percent(XConstants.PERCENTAGE_BY_COL);
      VSDimensionRef dim = rank(BASE, measure("Quantity", null), measure("Total", calc));

      assertEquals(calc.getPrefix() + BASE, dim.getRankingColValue());
   }

   @Test
   void rankingByThePrefixedNameFollowsARemovedPercentCalculator() {
      String prefixed = percent(XConstants.PERCENTAGE_BY_COL).getPrefix() + BASE;
      VSDimensionRef dim = rank(prefixed, measure("Quantity", null), measure("Total", null));

      assertEquals(BASE, dim.getRankingColValue());
   }

   @Test
   void nameDifferingOnlyByCaseIsStoredAsTheAggregateSpellsIt() {
      VSDimensionRef dim = rank("Sum(total)", measure("Quantity", null), measure("Total", null));

      assertEquals(BASE, dim.getRankingColValue());
   }

   @Test
   void unknownMeasureStillFallsBackToTheFirstAggregateAtRuntimeOnly() {
      VSDimensionRef dim = rank("Sum(Gone)", measure("Quantity", null), measure("Total", null));

      assertEquals("Sum(Gone)", dim.getRankingColValue());
      assertEquals(FIRST, dim.getRankingCol());
   }

   @Test
   void rankingWithAVariableNFollowsARemovedPercentCalculator() {
      String prefixed = percent(XConstants.PERCENTAGE_BY_COL).getPrefix() + BASE;
      VSDimensionRef dim =
         rankTopN("$(n)", prefixed, measure("Quantity", null), measure("Total", null));

      assertEquals(BASE, dim.getRankingColValue());
      assertEquals("$(n)", dim.getRankingNValue());
   }

   @Test
   void sortByValueFollowsARemovedPercentCalculator() {
      VSDimensionRef dim = new VSDimensionRef();
      dim.setGroupColumnValue("State");
      dim.setSortByColValue(percent(XConstants.PERCENTAGE_BY_COL).getPrefix() + BASE);
      VSAssemblyInfoHandler.validateTopN(
         new DataRef[] { dim },
         new DataRef[] { measure("Quantity", null), measure("Total", null) });

      assertEquals(BASE, dim.getSortByColValue());
   }

   private static VSDimensionRef rank(String rankingCol, DataRef... aggregates) {
      return rankTopN("2", rankingCol, aggregates);
   }

   private static VSDimensionRef rankTopN(String n, String rankingCol, DataRef... aggregates) {
      VSDimensionRef dim = new VSDimensionRef();
      dim.setGroupColumnValue("State");
      dim.setRankingOptionValue(XCondition.TOP_N + "");
      dim.setRankingNValue(n);
      dim.setRankingColValue(rankingCol);
      VSAssemblyInfoHandler.validateTopN(new DataRef[] { dim }, aggregates);
      return dim;
   }

   private static PercentCalc percent(int percentageBy) {
      PercentCalc calc = new PercentCalc();
      calc.setLevel(PercentCalc.GRAND_TOTAL);
      calc.setPercentageByValue(percentageBy + "");
      return calc;
   }

   private static VSAggregateRef measure(String column, PercentCalc calc) {
      VSAggregateRef ref = new VSAggregateRef();
      ref.setColumnValue(column);
      ref.setFormulaValue("Sum");
      ref.setRefType(DataRef.MEASURE);
      ref.setCalculator(calc);
      return ref;
   }
}
