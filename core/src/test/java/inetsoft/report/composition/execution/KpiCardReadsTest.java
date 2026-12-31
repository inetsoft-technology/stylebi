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

import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.util.swap.XSwapper;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * No combination of settings, filters and formulas reads more than four tables, and the value is a
 * text's wherever the card covers all the filtered rows. Every seventh of the combinations is read:
 * seven divides none of the numbers of choices, so that they still meet each other.
 */
@Tag("slow")
class KpiCardReadsTest extends KpiCardFixture {
   // a heap that other classes have filled must not slow the reads
   @BeforeEach
   void neverWaitForMemory() {
      ratios = ((double[]) ReflectionTestUtils.getField(XSwapper.class, "RATIOS")).clone();
      ReflectionTestUtils.invokeMethod(XSwapper.class, "applyRatio", 0.0);
   }

   @AfterEach
   void restore() {
      ReflectionTestUtils.invokeMethod(XSwapper.class, "applyRatio", ratios[XSwapper.BAD_MEM]);
      KpiCardVSAQuery.clock = LocalDateTime::now;
   }

   @Test
   void neverMoreThanFour() throws Exception {
      int combinations = 0;
      Set<List<Object>> wanted = new HashSet<>();
      Set<List<Object>> covered = new HashSet<>();
      int most = 0;
      KpiCardVSAQuery.clock = () -> LocalDateTime.parse("2024-06-10T09:00");

      for(String filter : new String[] { "none", "june", "gaps", "region", "long", "both" }) {
         for(Object[] formula : new Object[][] {
            { "Amount", "Sum" }, { "Amount", "Average" }, { "Customer", "DistinctCount" } })
         {
            sheet();
            TextVSAssembly card =
               turn(text("Card", "orders", (String) formula[0], (String) formula[1]), months());
            text("Twin", "orders", (String) formula[0], (String) formula[1]);

            switch(filter) {
            case "june", "both" -> calendar("Cal", "orders", col("Odate"), "m2024-5");
            case "gaps" -> calendar("Cal", "orders", col("Odate"), "m2024-0", "m2024-2");
            case "long" -> calendar("Cal", "orders", col("Odate"), "y2023", "y2024");
            default -> {
            }
            }

            SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
            open();

            if(filter.equals("region") || filter.equals("both")) {
               click(region, "East"::equals);
            }

            Integer twin = num(box.getData("Twin"));

            for(Comparison comparison : Comparison.values()) {
               for(Period unit : Period.values()) {
                  for(ThisPeriod period : ThisPeriod.values()) {
                     for(int flags = 0; flags < 4; flags++) {
                        List<List<Object>> pairs = pairs(filter, formula[1], comparison, unit,
                                                         period, (flags & 1) == 0,
                                                         (flags & 2) == 0);
                        wanted.addAll(pairs);

                        if(combinations++ % STEP != 0) {
                           continue;
                        }

                        covered.addAll(pairs);
                        KpiCard settings = months();
                        settings.setComparison(comparison);
                        settings.setComparisonUnit(unit);
                        settings.setCount(3);
                        settings.setThisPeriod(period);
                        settings.setDateValue("2024-05-15");
                        settings.setLikeWithLike((flags & 1) == 0);
                        settings.setTrend((flags & 2) == 0 ? Trend.NONE : Trend.LINE);
                        turn(card, settings);
                        KpiCardData data = read(card);
                        String name = Arrays.asList(filter, formula[1], comparison, unit, period,
                                                    flags) + " " + data;
                        assertTrue(reads >= 1 && reads <= KpiCardVSAQuery.MAX_READS,
                                   reads + " " + name);
                        assertNull(data.error(), name);
                        most = Math.max(most, reads);

                        if(comparison == Comparison.NONE || period == ThisPeriod.FOLLOW &&
                           !filter.equals("none") && !filter.equals("region"))
                        {
                           assertEquals(twin, num(data.value()), name);
                        }
                     }
                  }
               }
            }

            box.dispose();
         }
      }

      assertEquals(4, most);
      assertEquals(wanted, covered, "each two choices were read together");
   }

   private static List<List<Object>> pairs(Object... choices) {
      List<List<Object>> pairs = new ArrayList<>();

      for(int i = 0; i < choices.length; i++) {
         for(int j = i + 1; j < choices.length; j++) {
            pairs.add(List.of(i, choices[i], j, choices[j]));
         }
      }

      return pairs;
   }

   private double[] ratios;
   private static final int STEP = 7;
}
