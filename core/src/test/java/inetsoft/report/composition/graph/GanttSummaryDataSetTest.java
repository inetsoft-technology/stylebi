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

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure computation over a DefaultDataSet, no Spring context needed.
 */
@Tag("core")
class GanttSummaryDataSetTest {
   private static Date d(long v) {
      return new Date(v);
   }

   private static DefaultDataSet base() {
      return new DefaultDataSet(new Object[][] {
         { "Group", "Sub", "Start", "End", "Progress", "BStart", "BEnd", "Name" },
         { "A", "x", d(1), d(4), 0.5, d(0), d(5), "t1" },
         { "A", "y", d(6), d(12), 0.25, d(5), d(13), "t2" }
      });
   }

   private static GanttSummaryRollup.Summary summary() {
      return new GanttSummaryRollup.Summary(List.of("A"), d(1), d(12), d(0), d(13), 0.375, 3, 0);
   }

   private static GanttSummaryDataSet set(DataSet base) {
      return new GanttSummaryDataSet(base, List.of(summary()), List.of("Group", "Sub"), "Start",
                                     "End", "Progress", "BStart", "BEnd");
   }

   @Test
   void rowCountIsBasePlusSummaries() {
      assertEquals(3, set(base()).getRowCount());
   }

   @Test
   void baseRowsAreUnchangedAndNotSummary() {
      DataSet base = base();
      GanttSummaryDataSet ds = set(base);

      for(int row = 0; row < 2; row++) {
         for(int col = 0; col < base.getColCount(); col++) {
            assertEquals(base.getData(col, row), ds.getData(col, row));
         }

         assertFalse(GanttSummaryDataSet.isSummary(ds, row));
         assertNull(ds.getData(GanttSummaryDataSet.COUNT_COLUMN, row));
         assertNull(ds.getData(GanttSummaryDataSet.LABEL_COLUMN, row));
      }
   }

   @Test
   void summaryRowCarriesTheRolledUpValues() {
      GanttSummaryDataSet ds = set(base());
      assertTrue(GanttSummaryDataSet.isSummary(ds, 2));
      assertEquals(d(1), ds.getData("Start", 2));
      assertEquals(d(12), ds.getData("End", 2));
      assertEquals(d(0), ds.getData("BStart", 2));
      assertEquals(d(13), ds.getData("BEnd", 2));
      assertEquals(0.375, (Double) ds.getData("Progress", 2), 1e-9);
      assertEquals(3, ds.getData(GanttSummaryDataSet.COUNT_COLUMN, 2));
      assertEquals("3 tasks", ds.getData(GanttSummaryDataSet.LABEL_COLUMN, 2));
      assertEquals("A", ds.getData("Group", 2));
      assertNull(ds.getData("Sub", 2));
      assertNull(ds.getData("Name", 2));
   }

   @Test
   void aBaseColumnWithNoHeaderReadsNullOnASummaryRow() {
      DefaultDataSet noHeader = new DefaultDataSet(new Object[][] {
         { "Group", null, "Start", "End" },
         { "A", "x", d(1), d(4) }
      });
      GanttSummaryDataSet ds = new GanttSummaryDataSet(
         noHeader, List.of(summary()), List.of("Group"), "Start", "End", "Progress", "BStart",
         "BEnd");

      assertNull(ds.getData(1, 1));
      assertEquals(d(1), ds.getData("Start", 1));
   }

   @Test
   void isSummaryReadsThroughAWrappingDataSet() {
      // AliasedColumnDataSet is a real DataSetFilter wrapper that delegates by column name
      AliasedColumnDataSet wrapped = new AliasedColumnDataSet(set(base()));
      assertTrue(GanttSummaryDataSet.isSummary(wrapped, 2));
      assertFalse(GanttSummaryDataSet.isSummary(wrapped, 0));
   }

   @Test
   void isSummaryIsFalseWhenThereIsNoRoleColumn() {
      assertFalse(GanttSummaryDataSet.isSummary(base(), 0));
   }

   @Test
   void eachSummaryRowHasItsOwnNegativeBaseRow() {
      GanttSummaryDataSet ds = new GanttSummaryDataSet(
         base(), List.of(summary(), summary()), List.of("Group", "Sub"), "Start", "End",
         "Progress", "BStart", "BEnd");
      assertEquals(1, ds.getBaseRow(1));
      // never -1, so no summary row shares a row with another
      assertEquals(-2, ds.getBaseRow(2));
      assertEquals(-3, ds.getBaseRow(3));
      assertEquals(-3, ds.getRootRow(3));
   }

   @Test
   void theNewColumnsAreInTheHeaders() {
      DataSet base = base();
      GanttSummaryDataSet ds = set(base);
      int n = base.getColCount();
      assertEquals(n + 3, ds.getColCount());
      assertEquals(n, ds.indexOfHeader(GanttSummaryDataSet.ROLE_COLUMN));
      assertEquals(n + 1, ds.indexOfHeader(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals(n + 2, ds.indexOfHeader(GanttSummaryDataSet.LABEL_COLUMN));
      assertEquals(GanttSummaryDataSet.COUNT_COLUMN, ds.getHeader(n + 1));
      assertEquals(String.class, ds.getType(GanttSummaryDataSet.ROLE_COLUMN));
      assertEquals(Integer.class, ds.getType(GanttSummaryDataSet.COUNT_COLUMN));
      assertEquals(String.class, ds.getType(GanttSummaryDataSet.LABEL_COLUMN));
      assertEquals(base.getType("Start"), ds.getType("Start"));
   }
}
