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

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Mode;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import org.junit.jupiter.api.*;

import java.sql.Connection;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A KPI card that shows a row of a table, with a trend from a table of its own.
 */
@Tag("core")
class KpiCardRowTest extends KpiCardFixture {
   private static final String[] NAMES =
      { "Kpi Name", "Value Now", "Prev Value", "Goal \"2024\"", "It's ok", "\u58f2\u4e0a", "a.b" };

   /** An embedded table of the worksheet. */
   private void kpis(Object[]... rows) {
      Object[][] data = new Object[rows.length + 1][];
      data[0] = NAMES;
      System.arraycopy(rows, 0, data, 1, rows.length);
      XEmbeddedTable table = new XEmbeddedTable(new String[] {
         XSchema.STRING, XSchema.INTEGER, XSchema.INTEGER, XSchema.INTEGER, XSchema.STRING,
         XSchema.INTEGER, XSchema.INTEGER }, data);
      EmbeddedTableAssembly assembly = new EmbeddedTableAssembly(ws, "kpis");
      assembly.setEmbeddedData(table);
      ColumnSelection columns = new ColumnSelection();

      for(int i = 0; i < NAMES.length; i++) {
         columns.addAttribute(column(NAMES[i], table.getDataType(i)));
      }

      assembly.setColumnSelection(columns, false);
      assembly.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(assembly);
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private static final Object[] MRR = { "MRR", 41200, 38800, 50000, "yes", 7, 1 };
   private static final Object[] CHURN = { "Churn", 0, 5, null, "no", 8, 2 };

   private static KpiCard row() {
      KpiCard card = new KpiCard();
      card.setMode(Mode.ROW);
      card.setPreviousColumn("Prev Value");
      card.setTargetColumn("Goal \"2024\"");
      return card;
   }

   private TextVSAssembly rowCard(String value, KpiCard settings) {
      return turn(text("Card", "kpis", value, "None"), settings);
   }

   @Test
   void theFirstRow() throws Exception {
      sheet();
      kpis(MRR, CHURN);
      TextVSAssembly card = rowCard("Value Now", row());
      open();
      KpiCardData data = read(card);
      assertValues(41200, 38800, data);
      assertEquals(2400.0, data.change());
      assertEquals(0.061856, data.percentChange().doubleValue(), 1e-6);
      assertEquals(50000, num(data.target()));
      assertEquals(-8800.0, data.targetChange());
      assertEquals(0.824, data.targetPercent());
      assertEquals("82% of target 50000", data.targetLabel());
      // the author's words name the earlier value
      assertNull(data.compareLabel());
      assertNull(data.period());
      assertNull(data.error());
      assertTrue(data.moreRows());
      assertFalse(data.limited());
      assertEquals(Arrays.asList(NAMES), new ArrayList<>(data.fields().keySet()));
      assertEquals("MRR", data.fields().get("Kpi Name"));

      box.executeView("Card", true);
      Object read = box.getScope().execute(
         "[field['Kpi Name'], field['Goal \"2024\"'], field['It\\'s ok'], field['\u58f2\u4e0a'], " +
            "field['a.b'], field['Nowhere']].join('|')", "Card");
      assertEquals("MRR|50000|yes|7|1|", read);
   }

   @Test
   void theRowsThatTheFiltersLeave() throws Exception {
      sheet();
      kpis(MRR, CHURN);
      TextVSAssembly card = rowCard("Value Now", row());
      card.setPreConditionList(is(column("Kpi Name", XSchema.STRING), "Churn"));
      open();
      KpiCardData data = read(card);
      assertValues(0, 5, data);
      assertEquals(-5.0, data.change());
      assertEquals(-1.0, data.percentChange());
      assertNull(data.target());
      assertNull(data.targetLabel());
      assertFalse(data.moreRows());

      card.setPreConditionList(is(column("Kpi Name", XSchema.STRING), "Nothing"));
      data = read(card);
      assertEquals(KpiCardData.EMPTY, data);

      card.setPreConditionList(null);
      assertTrue(read(card).moreRows());
   }

   @Test
   void aSelectionChoosesTheRow() throws Exception {
      sheet();
      kpis(MRR, CHURN);
      TextVSAssembly card = rowCard("Value Now", row());
      SelectionListVSAssembly list = list("Kpis", column("Kpi Name", XSchema.STRING), "kpis");
      open();
      click(list, "Churn"::equals);
      assertEquals("Churn", read(card).fields().get("Kpi Name"));
   }

   @Test
   void columnsThatAreNotThere() throws Exception {
      sheet();
      kpis(MRR);
      KpiCard settings = row();
      settings.setPreviousColumn("Gone");
      TextVSAssembly card = rowCard("Value Now", settings);
      open();
      KpiCardData data = read(card);
      assertValues(41200, null, data);
      assertNull(data.change());
      assertEquals(50000, num(data.target()));
      assertEquals("The card cannot use the column Gone.", data.error());

      // only the value is mapped
      settings.setPreviousColumn(null);
      settings.setTargetColumn(null);
      data = read(card);
      assertValues(41200, null, data);
      assertNull(data.target());
      assertNull(data.error());
      assertEquals(7, data.fields().size());

      // a text next to it
      settings.setPreviousColumn("Kpi Name");
      data = read(card);
      assertNull(data.previous());
      assertNull(data.error());
   }

   @Test
   void aTextAsTheValue() throws Exception {
      sheet();
      kpis(MRR);
      TextVSAssembly card = rowCard("Kpi Name", row());
      open();
      KpiCardData data = read(card);
      assertEquals("MRR", data.value());
      assertEquals(38800, num(data.previous()));
      assertNull(data.change());
      assertNull(data.targetPercent());
   }

   @Test
   void noNumberIsMissing() throws Exception {
      for(double value : new double[] { Double.NaN, Double.POSITIVE_INFINITY }) {
         sheet();
         kpis(new Object[] { "MRR", value, value, value, "yes", 7, 1 });
         TextVSAssembly card = rowCard("Value Now", row());
         open();
         KpiCardData data = read(card);
         assertEquals("MRR", data.fields().get("Kpi Name"), "premise");
         assertValues(null, null, data);
         assertNull(data.target());
         box.dispose();
      }
   }

   /** The card's own conditions choose its row, not the points of a trend on the same table. */
   @Test
   void aTrendFromTheTableOfTheRow() throws Exception {
      sheet();
      KpiCard settings = withTrend(new KpiCard());
      settings.setMode(Mode.ROW);
      settings.setTrendTable("orders");
      settings.setTrendDateField("Odate");
      settings.setTrendMeasure("Amount");
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "None"), settings);
      card.setPreConditionList(is(col("Region"), "North"));
      open();
      KpiCardData data = read(card);
      assertEquals(256, num(data.value()));
      assertEquals(126976, points(data).get(11));
   }

   /** The settings of the other source are kept and have no effect. */
   @Test
   void aTypedTargetWithoutAMappedOne() throws Exception {
      sheet();
      kpis(MRR);
      KpiCard settings = row();
      settings.setTargetValue("82400");
      settings.setDateValue("=nosuch.thing");
      settings.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      settings.setThisPeriod(KpiCard.ThisPeriod.DATE);
      settings.setDateField("Nowhere");
      TextVSAssembly card = rowCard("Value Now", settings);
      open();
      assertEquals(50000, num(read(card).target()));
      assertNull(data(card).error());

      settings.setTargetColumn(null);
      KpiCardData data = read(card);
      assertEquals(82400, num(data.target()));
      assertEquals(0.5, data.targetPercent());
      assertNull(data.error());
   }

   @Test
   void aTrendFromItsOwnTable() throws Exception {
      sheet();
      kpis(MRR, CHURN);
      KpiCard settings = withTrend(row());
      settings.setTrendTable("orders");
      settings.setTrendDateField("Odate");
      settings.setTrendMeasure("Amount");
      // of the source that isn't used
      settings.setComparisonUnit(KpiCard.Period.YEAR);
      TextVSAssembly card = rowCard("Value Now", settings);
      card.setPreConditionList(is(column("Kpi Name", XSchema.STRING), "MRR"));
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      KpiCardData data = read(card);
      assertEquals(2, reads, "the row is embedded");
      assertValues(41200, 38800, data);
      assertEquals(Arrays.asList(null, null, null, null, 262144, null, 2, 4, 8, 48, 4032, 126976),
                   points(data));

      click(region, "East"::equals);
      pickDates(calendar, "m2024-5");
      data = read(card);
      assertEquals(1, reads);
      assertEquals(Arrays.asList(null, null, null, null, null, null, 2, null, 8, 16, 576, 53248),
                   points(data));

      settings.setTrendAggregate("Average");
      settings.setTrendUnit(KpiCard.Period.QUARTER);
      assertEquals(8973, points(read(card)).get(11));
   }

   /** The trend fails alone. */
   @Test
   void aTrendThatCannotBeRead() throws Exception {
      for(String what : new String[] { "table", "date", "measure", "query" }) {
         createTable("history", ORDERS);
         sheet("history");
         kpis(MRR);
         KpiCard settings = withTrend(row());
         settings.setTrendTable(what.equals("table") ? "nowhere" : "history");
         settings.setTrendDateField(what.equals("date") ? "Region" : "Odate");
         settings.setTrendMeasure(what.equals("measure") ? "Gone" : "Amount");
         TextVSAssembly card = rowCard("Value Now", settings);
         open();

         if(what.equals("query")) {
            try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
               s.executeUpdate("drop table history");
            }
         }

         KpiCardData data = read(card);
         assertValues(41200, 38800, data);
         assertEquals(0.824, data.targetPercent());
         assertTrue(data.trend().isEmpty());
         assertEquals(what.equals("table"), data.error() == null, what);
         box.dispose();
      }
   }

   /** The limit of two rows must not come before a condition that the database can't test. */
   @Test
   void aConditionInMemory() throws Exception {
      sheet();
      calc("orders", "Big", true, XSchema.STRING, "field['Amount'] == 8192 ? 'yes' : 'no'");
      KpiCard settings = new KpiCard();
      settings.setMode(Mode.ROW);
      settings.setPreviousColumn("Amount");
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "None"), settings);
      card.setPreConditionList(is(column("Big", XSchema.STRING), "yes"));
      open();
      KpiCardData data = read(card);
      assertEquals(8192, num(data.value()));
      assertFalse(data.moreRows());
      assertEquals(1, reads);
   }

   @Test
   void onlyTwoRowsAreRead() throws Exception {
      sheet();
      KpiCard settings = new KpiCard();
      settings.setMode(Mode.ROW);
      TextVSAssembly card = turn(text("Card", "orders", "Amount", "None"), settings);
      open();
      KpiCardData data = read(card);
      assertEquals(1, num(data.value()));
      assertEquals("East", data.fields().get("Region"));
      assertTrue(data.moreRows());
      assertEquals(1, reads);
   }
}
