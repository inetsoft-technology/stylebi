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

import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.OutputVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Texts, gauges and images that are no card read what they read before cards existed: the same SQL
 * in the same number, the same value, format and drill, and the same shared tables afterwards. The
 * recording was made with the classes of the commit before.
 */
@SreeHome
@Tag("core")
class OutputQueryUnchangedTest extends KpiCardFixture {
   @Test
   void readsAsRecorded() throws Exception {
      StringBuilder all = new StringBuilder();

      for(String kind : new String[] { "text", "gauge", "image" }) {
         for(String what : CASES) {
            all.append("## ").append(kind).append(' ').append(what).append('\n');
            all.append(record(kind, what));
            box.dispose();
         }
      }

      String record = System.getProperty("kpi.record");

      if(record != null) {
         Files.writeString(Path.of(record), all);
         return;
      }

      String expected;

      try(var in = getClass().getResourceAsStream("OutputQueryUnchangedTest.txt")) {
         expected = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
      }

      String[] want = expected.split("(?=## )");
      String[] got = all.toString().split("(?=## )");
      assertEquals(3 * CASES.length, got.length);

      for(int i = 0; i < got.length; i++) {
         assertEquals(want[i], got[i]);
      }
   }

   private String record(String kind, String what) throws Exception {
      sheet();

      if(what.equals("format")) {
         XMetaInfo meta = new XMetaInfo();
         meta.setXFormatInfo(new XFormatInfo("DecimalFormat", "$#,##0"));
         XDrillInfo drill = new XDrillInfo();
         drill.addDrillPath(new DrillPath("details"));
         meta.setXDrillInfo(drill);
         JDBCQuery query = ((SQLBoundTableAssemblyInfo)
            ((SQLBoundTableAssembly) ws.getAssembly("orders")).getTableInfo()).getQuery();
         ((UniformSQL) query.getSQLDefinition()).getSelection().setXMetaInfo(3, meta);
      }

      OutputVSAssembly output = switch(kind) {
         case "gauge" -> new GaugeVSAssembly(vs, "Out1");
         case "image" -> new ImageVSAssembly(vs, "Out1");
         default -> new TextVSAssembly(vs, "Out1");
      };
      ScalarBindingInfo binding = switch(what) {
         case "average" -> binding("orders", "Amount", "Average");
         case "distinct" -> binding("orders", "Customer", "DistinctCount");
         case "newest" -> binding("orders", "Odate", "Max");
         case "none", "format" -> binding("orders", "Amount", "None");
         case "two columns" -> binding("orders", "Amount", "First");
         case "aggregate field" -> binding("orders", "Ratio", "None");
         default -> binding("orders", "Amount", "Sum");
      };

      if(what.equals("two columns")) {
         binding.setColumn2Value("Odate");
      }

      if(what.equals("aggregate field")) {
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.SUM));
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.COUNT_ALL));
         calc("orders", "Ratio", false, XSchema.DOUBLE,
              "field['Sum([Amount])'] / field['Count([Amount])']");
      }

      if(what.equals("scale")) {
         binding.setScale(1000);
      }

      output.setScalarBindingInfo(binding);

      if(what.equals("condition")) {
         output.setPreConditionList(is(col("Region"), "East", "West"));
      }

      vs.addAssembly(output);
      SelectionListVSAssembly region = null;

      if(what.startsWith("calendar")) {
         calendar("Cal", "orders", col("Odate"), "m2024-5");
         region = list("Regions", col("Region"), "orders");
      }

      ChartVSAssembly chart = null;

      if(what.equals("brush")) {
         chart = new ChartVSAssembly(vs, "Chart1");
         chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "orders"));
         VSChartDimensionRef dim = new VSChartDimensionRef(col("Region"));
         dim.setGroupColumnValue("Region");
         chart.getVSChartInfo().addXField(dim);
         vs.addAssembly(chart);
      }

      if(what.equals("tip")) {
         output.setTipConditionList(between(col("Odate"), "2024-05-10", null));
      }

      StringBuilder text = new StringBuilder();
      Set<AssemblyRef> set = new HashSet<>();
      output.getDependeds(set);
      text.append("dependeds ").append(set.stream().map(r -> r.getEntry().getName() + ":" +
         r.getType()).sorted().toList()).append('\n');
      text.append("binding refs ").append(names(output.getBindingRefs())).append(' ')
         .append(names(output.getAllBindingRefs())).append('\n');
      text.append("view values ").append(output.getViewDynamicValues(true).size()).append('\n');
      open();

      if(region != null && what.endsWith("region")) {
         click(region, "East"::equals);
      }

      if(chart != null) {
         VSPoint point = new VSPoint();
         point.addValue(new VSFieldValue("Region", "East"));
         VSSelection brush = new VSSelection();
         brush.addPoint(point);
         chart.setBrushSelection(brush);
      }

      box.resetDataMap("Out1");
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      Object value = box.getData("Out1");
      List<String> sql = new ArrayList<>(SQL.subList(from, SQL.size()));
      OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) output.getInfo();
      text.append("value ").append(value == null ? null : value.getClass().getName() + " " + value)
         .append('\n');
      text.append("format ").append(info.getDefaultFormat() == null ? null :
         info.getDefaultFormat().getClass().getName()).append(" drill ").append(
            info.getXDrillInfo() == null ? 0 : info.getXDrillInfo().getDrillPathCount())
         .append('\n');
      text.append("reads ").append(sql.size()).append('\n');
      sql.forEach(s -> text.append(s).append('\n'));
      tables(false).forEach((name, table) -> text.append(name).append(": ").append(
         // the type settles when another thread has run the formula
         name.endsWith("_mirror") ? table.replace("(long)", "(double)") : table).append('\n'));

      // one more refresh, as a click runs it
      from = SQL.size();
      box.executeOutput(output.getAssemblyEntry());
      text.append("again ").append(SQL.size() - from).append('\n');
      return text.toString();
   }

   private static List<String> names(DataRef[] refs) {
      return Arrays.stream(refs).map(DataRef::getName).toList();
   }

   private static final String[] CASES = {
      "sum", "average", "distinct", "newest", "none", "two columns", "aggregate field", "scale", "format",
      "condition", "calendar", "calendar and region", "brush", "tip" };
}
