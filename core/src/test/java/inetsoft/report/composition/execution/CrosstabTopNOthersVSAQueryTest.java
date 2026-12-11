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

import inetsoft.report.TableLens;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static inetsoft.report.composition.execution.CrosstabVSAQuerySupport.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82921: a crosstab with Top N and "group all others" must compute the Others cell of a
 * formula without an exact parent formula (median, distinct count, variance, ...) over the
 * detail rows of the merged groups, not as the sum of the per-group values. The expected
 * crosstab is the same data with the non-top regions relabeled "Others" and no Top N.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("slow")
class CrosstabTopNOthersVSAQueryTest {
   private static final String[] NAMES = { "Grp", "Region", "Qty", "Price" };
   private static final String[] TYPES = { XSchema.STRING, XSchema.STRING, XSchema.INTEGER,
                                           XSchema.DOUBLE };
   private static final AggregateFormula[] FORMULAS = {
      AggregateFormula.MEDIAN, AggregateFormula.COUNT_DISTINCT,
      AggregateFormula.STANDARD_DEVIATION, AggregateFormula.VARIANCE,
      AggregateFormula.SUM, AggregateFormula.AVG };

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   // A and B have large Qty (the top 2), C, D and E are merged into Others.
   private static List<Object[]> rows() {
      List<Object[]> rows = new ArrayList<>();

      for(String grp : new String[] { "X", "Y" }) {
         rows.add(new Object[] { grp, "A", 100, 10.0 });
         rows.add(new Object[] { grp, "A", 100, 11.0 });
         rows.add(new Object[] { grp, "B", 90, 20.0 });
         rows.add(new Object[] { grp, "B", 90, 21.0 });
         rows.add(new Object[] { grp, "C", 1, 1.0 });
         rows.add(new Object[] { grp, "C", 1, 3.0 });
         rows.add(new Object[] { grp, "C", 1, 3.0 });
         rows.add(new Object[] { grp, "D", 1, 2.0 });
         rows.add(new Object[] { grp, "D", 1, 3.0 });

         if("X".equals(grp)) {
            rows.add(new Object[] { grp, "E", 1, 4.0 });
            rows.add(new Object[] { grp, "E", 1, 2.0 });
         }
      }

      return rows;
   }

   private static List<Object[]> relabeled() {
      List<Object[]> out = new ArrayList<>();

      for(Object[] row : rows()) {
         Object[] copy = row.clone();

         if(!"A".equals(copy[1]) && !"B".equals(copy[1])) {
            copy[1] = "Others";
         }

         out.add(copy);
      }

      return out;
   }

   private enum Layout { ROW_ONLY, INNER_ROW, COL_ONLY }

   /**
    * Builds one crosstab per formula (Sum(Qty) plus the formula on Price, totals hidden) and
    * returns their full grids.
    */
   private List<List<List<Object>>> grids(List<Object[]> data, boolean topN, Layout layout)
      throws Exception
   {
      DcInMemoryViewsheetFixture.RuntimeSheet sheet = fixture.openRuntime(NAMES, TYPES, data);
      List<List<List<Object>>> grids = new ArrayList<>();

      for(int i = 0; i < FORMULAS.length; i++) {
         VSDimensionRef region = dim("Region");

         if(topN) {
            region.setRankingOptionValue(XCondition.TOP_N + "");
            region.setRankingNValue("2");
            region.setRankingColValue("Qty");
            region.setGroupOthersValue("true");
         }

         VSDimensionRef[] rowDims = switch(layout) {
            case ROW_ONLY -> new VSDimensionRef[] { region };
            case INNER_ROW -> new VSDimensionRef[] { dim("Grp"), region };
            case COL_ONLY -> new VSDimensionRef[0];
         };
         VSDimensionRef[] colDims = layout == Layout.COL_ONLY ?
            new VSDimensionRef[] { region } : new VSDimensionRef[0];
         String name = "C" + i;
         CrosstabVSAssembly crosstab = add(sheet, name, rowDims, colDims,
                                           agg("Qty", AggregateFormula.SUM),
                                           agg("Price", FORMULAS[i]));
         crosstab.getVSCrosstabInfo().setRowTotalVisibleValue("false");
         crosstab.getVSCrosstabInfo().setColTotalVisibleValue("false");
         grids.add(grid(data(sheet, name)));
      }

      return grids;
   }

   private static List<List<Object>> grid(TableLens lens) {
      List<List<Object>> rows = new ArrayList<>();

      for(int r = 0; r < lens.getRowCount(); r++) {
         List<Object> row = new ArrayList<>();

         for(int c = 0; c < lens.getColCount(); c++) {
            row.add(lens.getObject(r, c));
         }

         rows.add(row);
      }

      return rows;
   }

   private static boolean same(Object expected, Object actual) {
      if(expected == null || actual == null) {
         return expected == actual;
      }

      if(expected instanceof Number && actual instanceof Number) {
         double e = ((Number) expected).doubleValue();
         return Math.abs(e - ((Number) actual).doubleValue()) < 1e-9 * Math.max(1, Math.abs(e));
      }

      return expected.toString().equals(actual.toString());
   }

   private List<List<List<Object>>> assertOthersMatchRelabeled(Layout layout) throws Exception {
      List<List<List<Object>>> actual = grids(rows(), true, layout);
      List<List<List<Object>>> expected = grids(relabeled(), false, layout);
      List<String> diffs = new ArrayList<>();

      for(int i = 0; i < FORMULAS.length; i++) {
         List<List<Object>> act = actual.get(i);
         List<List<Object>> exp = expected.get(i);
         assertTrue(act.toString().contains("Others"), layout + " " + FORMULAS[i] + ": " + act);
         assertEquals(exp.size(), act.size(), layout + " " + FORMULAS[i] + " rows: " + act);

         for(int r = 0; r < exp.size(); r++) {
            assertEquals(exp.get(r).size(), act.get(r).size(),
                         layout + " " + FORMULAS[i] + " cols: " + act);

            for(int c = 0; c < exp.get(r).size(); c++) {
               if(!same(exp.get(r).get(c), act.get(r).get(c))) {
                  diffs.add(FORMULAS[i].getName() + " [" + r + "," + c + "] expected=" +
                               exp.get(r).get(c) + " actual=" + act.get(r).get(c) +
                               " row=" + act.get(r));
               }
            }
         }
      }

      assertTrue(diffs.isEmpty(), layout + ": " + String.join("; ", diffs));
      return actual;
   }

   // The reporter's case: Top N on the only row dimension.
   @Test
   void topNOnOnlyRowDimension() throws Exception {
      List<List<List<Object>>> grids = assertOthersMatchRelabeled(Layout.ROW_ONLY);

      // Others Price values: 1,3,3 x2 (C), 2,3 x2 (D), 4,2 (E) -> median 3, not 3+2.5+3.
      // The aggregates are laid out as rows: [region, aggregate name, value].
      List<List<Object>> median = grids.get(0);
      List<Object> others = median.stream()
         .filter(r -> "Others".equals(r.get(0)) && "Median(Price)".equals(r.get(1)))
         .findFirst().orElseThrow(() -> new AssertionError("no Others median: " + median));
      assertNumber(3.0, others.get(2), "Others median: " + median);
   }

   @Test
   void topNOnInnerRowDimension() throws Exception {
      assertOthersMatchRelabeled(Layout.INNER_ROW);
   }

   @Test
   void topNOnOnlyColumnDimension() throws Exception {
      assertOthersMatchRelabeled(Layout.COL_ONLY);
   }
}
