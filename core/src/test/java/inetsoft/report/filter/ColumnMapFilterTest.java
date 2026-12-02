/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.filter;

import inetsoft.report.*;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.lens.DefaultTableDataDescriptor;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.lens.DistinctTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.text.DecimalFormat;
import java.text.Format;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class ColumnMapFilterTest {
   @Test
   public void testSerialize() throws Exception {
      TableLens defTable = XTableUtil.getDefaultTableLens();

      int[] map = new int[defTable.getColCount()];

      for(int i = 0; i < map.length; i++) {
         map[i] = map.length - 1 - i;
      }

      ColumnMapFilter originalTable = new ColumnMapFilter(XTableUtil.getDefaultTableLens(),
                                                          map);
      XTable deserializedTable = TestSerializeUtils.serializeAndDeserialize(originalTable);

      Assertions.assertEquals(ColumnMapFilter.class, deserializedTable.getClass());
   }

   /**
    * A hidden sort column in the middle ends the sorted prefix: the rows are not ordered on
    * the following sort columns, which must not be reported with a stale base index
    * (bug #80695).
    */
   @Test
   public void sortColsStopAtHiddenMiddleColumn() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 1, 2), new int[] { 0, 2 });
      Assertions.assertArrayEquals(new int[] { 0 }, filter.getSortCols());
   }

   @Test
   public void sortColsEmptyWhenFirstSortColumnHidden() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 1, 2), new int[] { 1, 2 });
      Assertions.assertArrayEquals(new int[0], filter.getSortCols());
   }

   @Test
   public void sortColsUnchangedWhenNoSortColumnHidden() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 1, 2), new int[] { 0, 1, 2 });
      Assertions.assertArrayEquals(new int[] { 0, 1, 2 }, filter.getSortCols());
   }

   @Test
   public void sortColsMappedThroughReorderedMap() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 2), new int[] { 2, 0 });
      Assertions.assertArrayEquals(new int[] { 1, 0 }, filter.getSortCols());

      // the hidden column 1 ends the prefix after the mapped column 2
      filter = new ColumnMapFilter(sortedOn(2, 1, 0), new int[] { 2, 0 });
      Assertions.assertArrayEquals(new int[] { 0 }, filter.getSortCols());
   }

   @Test
   public void sortColsUseFirstMatchOfDuplicatedMapping() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 2), new int[] { 0, 0, 2 });
      Assertions.assertArrayEquals(new int[] { 0, 2 }, filter.getSortCols());
   }

   /**
    * Distinct on the visible columns of a table sorted on (a,b,c) with b hidden returns each
    * (a,c) value once (bug #80695).
    */
   @Test
   public void distinctOverHiddenSortColumnRemovesDuplicates() {
      ColumnMapFilter filter = new ColumnMapFilter(sortedOn(0, 1, 2), new int[] { 0, 2 });
      DistinctTableLens distinct = new DistinctTableLens(filter, new int[] { 0, 1 }, false);

      Assertions.assertEquals(List.of("p,x", "p,y", "q,x", "q,y"), rows(distinct));
   }

   /**
    * A summary over an alias copy of a column (e.g. the slider's Sum(QP)__MAX) gets the
    * format of the copied column, also when the base table has no column with the text
    * between the parentheses, as on an MV result (bug #82591).
    */
   @Test
   public void aliasColumnSummaryUsesMappedBaseColumnFormat() {
      TableLens base = formatLens(new Object[][] {
         { "PAID", "Sum(QP)" }, { "N", 3650.0 }, { "X", 1033.0 }, { "Y", 3000.0 } },
         Map.of("Sum(QP)", "#,##0"));
      ColumnMapFilter alias = new ColumnMapFilter(base, new int[] { 0, 1, 1, 1 });
      alias.setObject(0, 2, "Sum(QP)__MAX");
      alias.setObject(0, 3, "Sum(QP)__MIN");
      TableSummaryFilter summary = new TableSummaryFilter(alias, "", new int[] { 2, 3 },
         new Formula[] { new MaxFormula(), new MinFormula() });
      summary.moreRows(XTable.EOT);
      int last = summary.getRowCount() - 1;

      Assertions.assertEquals(3650.0, ((Number) summary.getObject(last, 2)).doubleValue());
      Assertions.assertEquals("#,##0", pattern(summary.getDefaultFormat(last, 2)));
      Assertions.assertEquals("#,##0", pattern(summary.getDefaultFormat(last, 3)));
   }

   /**
    * A renamed header that equals the header of another base column still resolves to the
    * base column of that header for paths in the base header space (bug #82591).
    */
   @Test
   public void renamedHeaderCollidingWithBaseHeaderKeepsBaseLookup() {
      TableLens base = formatLens(new Object[][] { { "A", "B" }, { 1.0, 2.0 } },
         Map.of("A", "#,##0", "B", "#,##0.00"));
      ColumnMapFilter filter = new ColumnMapFilter(base, new int[] { 0, 1 });
      filter.setObject(0, 0, "B");
      filter.setObject(0, 1, "C");

      Assertions.assertEquals("#,##0", pattern(filter.getDefaultFormat(1, 0)));
      Assertions.assertEquals("#,##0.00", pattern(filter.getDefaultFormat(1, 1)));
   }

   /**
    * A date part header (Hour(col)) of a column the base table lacks must not inherit the
    * format of the mapped base column (bug #82904).
    */
   @Test
   public void datePartHeaderDoesNotInheritBaseColumnFormat() {
      TableLens base = formatLens(new Object[][] { { "ntime", "x" }, { 1.0, 2.0 } },
         Map.of("ntime", "#,##0.00", "Hour(ntime)", "#,##0"));
      ColumnMapFilter filter = new ColumnMapFilter(base, new int[] { 0, 1 });
      filter.setObject(0, 0, "Hour(ntime)");

      XMetaInfo meta = filter.getDescriptor().getXMetaInfo(
         new TableDataPath(-1, TableDataPath.DETAIL, "Double", new String[] { "Hour(ntime)" }));
      Assertions.assertEquals("#,##0", meta.getXFormatInfo().getFormatSpec());
   }

   /**
    * A date part header mapped to a base column with a different header must not inherit
    * the format of that base column, even when the base has no meta for the header (bug
    * #82904).
    */
   @Test
   public void datePartHeaderMappedToDifferentBaseHeaderGetsNoBaseFormat() {
      TableLens base = formatLens(new Object[][] { { "t", "x" }, { 1.0, 2.0 } },
         Map.of("t", "yyyy-MM-dd HH"));
      ColumnMapFilter filter = new ColumnMapFilter(base, new int[] { 0, 1 });
      filter.setObject(0, 0, "Hour(ntime_calc)");

      XMetaInfo meta = filter.getDescriptor().getXMetaInfo(new TableDataPath(
         -1, TableDataPath.DETAIL, "Double", new String[] { "Hour(ntime_calc)" }));
      Assertions.assertNull(meta);
   }

   private static TableLens formatLens(Object[][] rows, Map<String, String> formats) {
      return new DefaultTableLens(rows) {
         @Override
         public TableDataDescriptor getDescriptor() {
            return new DefaultTableDataDescriptor(this) {
               @Override
               public XMetaInfo getXMetaInfo(TableDataPath path) {
                  String spec = path.getPath().length == 1 ? formats.get(path.getPath()[0]) : null;

                  if(spec == null) {
                     return null;
                  }

                  XMetaInfo meta = new XMetaInfo();
                  meta.setXFormatInfo(new XFormatInfo(TableFormat.DECIMAL_FORMAT, spec));
                  return meta;
               }

               @Override
               public boolean containsFormat() {
                  return true;
               }
            };
         }
      };
   }

   private static String pattern(Format fmt) {
      return fmt instanceof DecimalFormat ? ((DecimalFormat) fmt).toPattern() :
         fmt == null ? null : fmt.toString();
   }

   private static SortFilter sortedOn(int... cols) {
      return new SortFilter(new DefaultTableLens(DATA), cols);
   }

   private static List<String> rows(TableLens lens) {
      List<String> rows = new ArrayList<>();
      lens.moreRows(XTable.EOT);

      for(int r = lens.getHeaderRowCount(); lens.moreRows(r); r++) {
         rows.add(lens.getObject(r, 0) + "," + lens.getObject(r, 1));
      }

      return rows;
   }

   private static final Object[][] DATA = {
      { "a", "b", "c" },
      { "q", 2, "x" },
      { "p", 3, "x" },
      { "q", 1, "y" },
      { "p", 1, "x" },
      { "q", 3, "y" },
      { "p", 2, "y" }
   };
}
