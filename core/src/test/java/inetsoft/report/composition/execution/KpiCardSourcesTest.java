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

import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * KPI cards on other sources than a query of a database.
 */
@Tag("core")
class KpiCardSourcesTest extends KpiCardFixture {
   private static XEmbeddedTable rows() {
      Object[][] data = new Object[ORDERS.length + 1][];
      data[0] = COLS;

      for(int i = 0; i < ORDERS.length; i++) {
         data[i + 1] = ORDERS[i].clone();
         data[i + 1][0] = data[i + 1][0] == null ? null : Timestamp.valueOf((String) data[i + 1][0]);
      }

      return new XEmbeddedTable(TYPES, data);
   }

   private void embed(EmbeddedTableAssembly table) {
      table.setEmbeddedData(rows());
      ColumnSelection columns = new ColumnSelection();

      for(String name : COLS) {
         columns.addAttribute(col(name));
      }

      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
   }

   @Test
   void tablesOfTheWorksheet() throws Exception {
      createTable("segments", new Object[][] { { null, "S1", "C1", 1 }, { null, "S2", "C2", 1 },
                                               { null, "S3", "C3", 1 } });

      for(String what : new String[] { "embedded", "snapshot", "join" }) {
         sheet();

         switch(what) {
         case "embedded" -> embed(new EmbeddedTableAssembly(ws, "T"));
         case "snapshot" -> embed(new SnapshotEmbeddedTableAssembly(ws, "T"));
         default -> ws.addAssembly(new RelationalJoinTableAssembly(
            ws, "T", new TableAssembly[] {
               (TableAssembly) ws.getAssembly("orders"), sql(ws, "segments") },
            new TableAssemblyOperator[] { new TableAssemblyOperator(
               "orders", col("Customer"), "segments", col("Customer"),
               TableAssemblyOperator.INNER_JOIN) }));
         }

         TextVSAssembly card = card("Card", "T", withTrend(months()));
         CalendarVSAssembly calendar = calendar("Cal", "T", col("Odate"));
         SelectionListVSAssembly region = list("Regions", col("Region"), "T");
         open();
         KpiCardData data = read(card);
         assertNull(data.error(), what);
         assertValues(126976, 4032, data);
         assertEquals(Arrays.asList(null, null, null, null, 262144, null, 2, 4, 8, 48, 4032, 126976),
                      points(data), what);
         click(region, v -> v.equals("East") || v.equals("North"));
         pickDates(calendar, "m2024-5");
         assertValues(53248, 1856, read(card));
         box.dispose();
      }
   }

   /** The members of a cube are no dates: the value as a text's, and nothing to compare. */
   @Test
   void aCubeHasNoComparison() throws Exception {
      sheet();
      ws.addAssembly(new CubeTableAssembly(ws, "Cube1"));
      TextVSAssembly card = card("Card", "Cube1", withTrend(months()));
      vs.setEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                 "test/kpicard", null));
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, ThreadContext.getPrincipal(),
                                 false, vs.getEntry());
      KpiCardVSAQuery query = new KpiCardVSAQuery(box, card);
      KpiCardData data = (KpiCardData) query.getData();
      assertEquals(1, org.springframework.test.util.ReflectionTestUtils.getField(query, "reads"), data.toString());
      assertNull(data.previous());
      assertNull(data.compareLabel());
      assertNull(data.period());
      assertTrue(data.trend().isEmpty());
   }

   /** A dashboard on a logical model reads the columns that its objects bind only. */
   @Test
   void aLogicalModelKeepsTheColumnsOfTheCard() throws Exception {
      for(boolean card : new boolean[] { false, true }) {
         sheet();
         vs.setBaseEntry(new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                                        "orders", null));
         assertTrue(vs.isLMSource(), "premise");
         TextVSAssembly text = text("Card", "orders");

         if(card) {
            turn(text, withTrend(months()));
         }

         WorksheetWrapper wrapper = new WorksheetWrapper(ws);
         VSUtil.shrinkTable(vs, wrapper);
         List<String> columns = new ArrayList<>();
         ((TableAssembly) wrapper.getAssembly("orders")).getColumnSelection(true).stream()
            .forEach(ref -> columns.add(ref.getAttribute()));
         assertEquals(card ? Set.of("Amount", "Odate") : Set.of("Amount"), new HashSet<>(columns));

         open();
         assertEquals(card ? 126976 : 524287, num(card ? read(text).value() : box.getData("Card")));

         if(card) {
            assertValues(126976, 4032, data(text));
         }

         box.dispose();
      }
   }

   /** Dates in the query itself can't be seen: the earlier period has no rows. */
   @Test
   void aDateParameterOfTheWorksheet() throws Exception {
      sheet();
      ConditionList list = new ConditionList();

      for(String name : new String[] { "from", "to" }) {
         UserVariable variable = new UserVariable(name);
         variable.setTypeNode(XSchema.createPrimitiveType(XSchema.TIME_INSTANT));
         Condition condition = new Condition(XSchema.TIME_INSTANT);
         condition.setOperation(name.equals("from") ? XCondition.GREATER_THAN : XCondition.LESS_THAN);
         condition.setEqual(name.equals("from"));
         condition.addValue(variable);

         if(!list.isEmpty()) {
            list.append(new JunctionOperator(JunctionOperator.AND, 0));
         }

         list.append(new ConditionItem(col("Odate"), condition, 0));
      }

      ((TableAssembly) ws.getAssembly("orders")).setPreConditionList(list);
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      open();
      box.getVariableTable().put("from", Timestamp.valueOf("2024-06-01 00:00:00"));
      box.getVariableTable().put("to", Timestamp.valueOf("2024-07-01 00:00:00"));
      reset();
      KpiCardData data = read(card);
      assertValues(126976, null, data);
      assertNull(data.compareLabel());
      assertNull(data.error());
      assertEquals(1, data.trend().stream().filter(Objects::nonNull).count());
   }

   /** A measure that is a calculated aggregate, for the periods together and for the trend. */
   @Test
   void aCalculatedAggregate() throws Exception {
      for(boolean filter : new boolean[] { false, true }) {
         sheet();
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.SUM));
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.COUNT_ALL));
         calc("orders", "Ratio", false, XSchema.DOUBLE,
              "field['Sum([Amount])'] / field['Count([Amount])']");
         TextVSAssembly card = turn(text("Card", "orders", "Ratio", "None"), withTrend(months()));
         text("Twin", "orders", "Ratio", "None");

         if(filter) {
            calendar("Cal", "orders", col("Odate"), "m2024-5");
         }

         open();
         KpiCardData data = read(card);
         assertNull(data.error());

         if(filter) {
            assertEquals(((Number) box.getData("Twin")).doubleValue(), num(data.value()), 1,
                         "premise: a text's");
         }

         assertEquals(plain("avg(double(amount))", "orders", JUNE).intValue(), num(data.value()));
         assertEquals(672, num(data.previous()));
         assertEquals(Arrays.asList(8, 24, 672), points(data).subList(8, 11));
         assertTrue(reads <= 4, reads + "");
         box.dispose();
      }
   }

   /** The filters of its own dashboard count for a card of an embedded one. */
   @Test
   void anEmbeddedDashboard() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      TextVSAssembly twin = text("Twin", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      list("Regions", col("Region"), "orders");
      Viewsheet child = vs;
      child.setEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                    "test/child", null));
      child.createVSAssembly("Child");
      Viewsheet parent = new Viewsheet();
      org.springframework.test.util.ReflectionTestUtils.setField(parent, "ws", new Worksheet());
      parent.addAssembly(child);
      vs = parent;
      open();
      assertEquals("Child.Card", card.getAbsoluteName());

      for(boolean primary : new boolean[] { false, true }) {
         ((VSAssembly) child.getAssembly("Cal")).setPrimary(primary);
         boolean seen = ((VSAssembly) child.getAssembly("Cal")).isVisible();
         box.getSandbox("Child").resetDataMap("Card");
         box.executeOutput(card.getAssemblyEntry());
         box.executeView("Child.Card", true);
         KpiCardData data = data(card);
         assertNull(data.error());
         assertEquals(num(box.getData("Child.Twin")), num(data.value()), "as the text");
         assertEquals(126976, num(data.value()));
         // the viewer can't change a filter that isn't shown, so it stays as an author's
         assertEquals(seen ? 4032 : null, num(data.previous()), "primary " + primary);
         assertTrue(info(card).getText().contains("126976"), info(card).getText());
      }
   }
}
