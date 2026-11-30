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

package inetsoft.mv;

import inetsoft.mv.MVDef.MVContainer;
import inetsoft.mv.data.*;
import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.fs.internal.CacheBlockFile;
import inetsoft.report.*;
import inetsoft.report.composition.execution.AssetTableLens;
import inetsoft.report.composition.execution.PostProcessor;
import inetsoft.report.filter.*;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.lens.DefaultTableDataDescriptor;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Time;
import java.text.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The format of an aggregate column read from an MV (MergedTableBlock), bug #82591:
 * a value-preserving aggregate (max/min) of a date/time column keeps the column's date
 * format, as the same query without MV does; other aggregates (sum) still drop it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, PluginsTestConfiguration.class,
                                  SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVAggregateDateFormatTest {
   @BeforeEach
   void buildMV() throws Exception {
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(column("PAID", "string"), true));
      cols.add(new MVColumn(column("QP", "double"), false));
      cols.add(new MVColumn(column("OT", "time"), false));
      MVDef def = new MVDef();
      def.container = new MVContainer(cols, null);

      Object[][] rows = {
         { "PAID", "QP", "OT" },
         { "Y", 1000.0, Time.valueOf("01:01:01") },
         { "N", 3650.0, Time.valueOf("12:59:01") },
         { "Y", 2000.0, Time.valueOf("05:00:00") },
      };
      Map<String, XMetaInfo> metas = new HashMap<>();
      metas.put("QP", meta(TableFormat.DECIMAL_FORMAT, "#,##0"));
      metas.put("OT", meta(TableFormat.DATE_FORMAT, "h:mm a"));
      DefaultTableLens src = new DefaultTableLens(rows) {
         @Override
         public TableDataDescriptor getDescriptor() {
            return new DefaultTableDataDescriptor(this) {
               @Override
               public XMetaInfo getXMetaInfo(TableDataPath path) {
                  return path.getPath().length == 1 ? metas.get(path.getPath()[0]) : null;
               }

               @Override
               public boolean containsFormat() {
                  return true;
               }
            };
         }
      };

      MVBuilder builder = new MVBuilder(src, def, false, null);
      Iterator<SubMV> it = builder.getSubMVs();

      while(it.hasNext()) {
         SubMV sub = it.next();
         BlockFile file = new CacheBlockFile("MVAggregateDateFormatTest-" + UUID.randomUUID() + ".dat");
         files.add(file);
         sub.write(file);
         subs.add(SubMV.get(file));
      }

      mv = builder.getMV();
   }

   @AfterEach
   void removeFiles() {
      for(BlockFile file : files) {
         SubMV.removeMap(file);
         file.delete();
      }
   }

   // the time slider MIN/MAX query (TimeSliderVSAQuery) on a time column without a DateMVColumn
   @Test
   void maxMinOfTimeColumnKeepsTimeFormat() throws Exception {
      TableLens data = exec(new GroupRef[0],
         aliasAggr("OT", "time", AggregateFormula.MAX),
         aliasAggr("OT", "time", AggregateFormula.MIN));
      int last = data.getRowCount() - 1;

      assertEquals("h:mm a", pattern(data.getDefaultFormat(last, 0)));
      assertEquals("h:mm a", pattern(data.getDefaultFormat(last, 1)));
   }

   @Test
   void groupedMaxOfTimeColumnKeepsTimeFormat() throws Exception {
      TableLens data = exec(new GroupRef[] { new GroupRef(column("PAID", "string")) },
         new AggregateRef(column("OT", "time"), AggregateFormula.MAX));

      assertEquals("h:mm a", pattern(data.getDefaultFormat(data.getRowCount() - 1, 1)));
   }

   @Test
   void sumOfDateFormattedColumnDropsDateFormat() throws Exception {
      TableLens data = exec(new GroupRef[] { new GroupRef(column("PAID", "string")) },
         new AggregateRef(column("OT", "time"), AggregateFormula.SUM));

      assertNull(data.getDefaultFormat(data.getRowCount() - 1, 1));
   }

   @Test
   void sumAndMaxOfNumberColumnKeepNumberFormat() throws Exception {
      TableLens data = exec(new GroupRef[] { new GroupRef(column("PAID", "string")) },
         new AggregateRef(column("QP", "double"), AggregateFormula.SUM),
         aliasAggr("QP", "double", AggregateFormula.MAX));
      int last = data.getRowCount() - 1;

      assertEquals("#,##0", pattern(data.getDefaultFormat(last, 1)));
      assertEquals("#,##0", pattern(data.getDefaultFormat(last, 2)));
   }

   // the number range slider over a crosstab aggregate Sum(QP) whose binding table runs on
   // the MV: the slider mirror adds alias columns Sum(QP)__MAX/__MIN of Sum(QP) and does
   // MAX/MIN in memory (PostProcessor.formula + tableSummary + mapColumn, as AssetQuery
   // does) over the MV result, which has no detail column QP
   @Test
   void sliderMaxMinOverMVSumKeepsNumberFormat() throws Exception {
      AliasDataRef sumRef = new AliasDataRef("Sum(QP)", column("QP", "double"));
      ColumnRef sumCol = new ColumnRef(sumRef);
      sumCol.setDataType("double");
      TableLens mvSum = exec(new GroupRef[] { new GroupRef(column("PAID", "string")) },
         new AggregateRef(sumCol, AggregateFormula.SUM));
      TableLens base = new SortFilter(new AssetTableLens(mvSum), new int[] { 0 }, true);

      TableLens alias = PostProcessor.formula(base,
         new String[] { "Sum(QP)__MAX", "Sum(QP)__MIN" },
         new String[] { "field['Sum(QP)']", "field['Sum(QP)']" }, null, null, null, "M",
         new ArrayList<>(), List.<Class<?>>of(Double.class, Double.class), new boolean[2]);
      assertInstanceOf(ColumnMapFilter.class, alias);
      int n = alias.getColCount();
      TableLens slider = PostProcessor.mapColumn(
         PostProcessor.tableSummary(alias, new int[] { n - 2, n - 1 },
            new Formula[] { new MaxFormula(), new MinFormula() }), new int[] { n - 2, n - 1 });
      slider.moreRows(XTable.EOT);
      int last = slider.getRowCount() - 1;

      assertEquals(3650.0, ((Number) slider.getObject(last, 0)).doubleValue());
      assertEquals(3000.0, ((Number) slider.getObject(last, 1)).doubleValue());
      assertEquals("#,##0", pattern(slider.getDefaultFormat(last, 0)));
      assertEquals("#,##0", pattern(slider.getDefaultFormat(last, 1)));
   }

   private TableLens exec(GroupRef[] groups, AggregateRef... aggrs) throws Exception {
      boolean[] order = new boolean[groups.length];
      Arrays.fill(order, true);
      MVQuery query = new MVQuery(mv, groups, order, aggrs, aggrs, null);

      for(int i = 0; i < subs.size(); i++) {
         SubMVQuery sq = new SubMVQuery(groups, order, aggrs, null);
         sq.setBlockIndex(i);
         query.add("b" + i, sq.execute(subs.get(i)));
      }

      query.complete(true);
      TableLens data = (TableLens) query.getData();
      data.moreRows(Integer.MAX_VALUE);
      assertTrue(data.getRowCount() > 1);
      return data;
   }

   private static String pattern(Format fmt) {
      return fmt instanceof SimpleDateFormat ? ((SimpleDateFormat) fmt).toPattern() :
         fmt instanceof DecimalFormat ? ((DecimalFormat) fmt).toPattern() :
         fmt == null ? null : fmt.toString();
   }

   // an aggregate on an alias of the column, as TimeSliderVSAQuery.getTableAssembly builds it
   private static AggregateRef aliasAggr(String name, String type, AggregateFormula formula) {
      AliasDataRef alias = new AliasDataRef(name + "__" + formula.getFormulaName(),
                                            column(name, type));
      alias.setDataType(type);
      ColumnRef col = new ColumnRef(alias);
      col.setDataType(type);
      return new AggregateRef(col, null, formula);
   }

   private static XMetaInfo meta(String fmt, String spec) {
      XMetaInfo m = new XMetaInfo();
      m.setXFormatInfo(new XFormatInfo(fmt, spec));
      return m;
   }

   private static ColumnRef column(String name, String type) {
      AttributeRef attr = new AttributeRef(null, name);
      attr.setDataType(type);
      ColumnRef ref = new ColumnRef(attr);
      ref.setDataType(type);
      return ref;
   }

   private MV mv;
   private final List<SubMV> subs = new ArrayList<>();
   private final List<BlockFile> files = new ArrayList<>();
}
