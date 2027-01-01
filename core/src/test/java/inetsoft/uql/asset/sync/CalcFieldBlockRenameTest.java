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
package inetsoft.uql.asset.sync;

import inetsoft.report.TableLens;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.composer.ws.RenameColumnController;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #86282: a dashboard stores the calculated fields and the custom aggregates of each table in
 * an element of their own, sorted by table name. A rename must change the element of the renamed
 * column's table, wherever it sorts, and no other one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  LibManagerTestConfiguration.class, RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CalcFieldBlockRenameTest extends RenameTestSupport {
   // the amounts of a table add up to 18, so a gauge on amount * 2 shows 36
   @ParameterizedTest
   @ValueSource(strings = { "Other", "Sales" })
   void calculatedFieldsOfTheRenamedTableOnly(String renamed) throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      AssetEntry vs = dashboard(ws, "Sales", "Other");
      assertGauges(vs, 36, "Sales", "Other");

      renameColumn(ws, renamed, "amount", "money");

      assertFields(vs, Map.of("Sales", column("Sales", renamed), "Other", column("Other", renamed)));
      assertGauges(vs, 36, "Sales", "Other");
   }

   @ParameterizedTest
   @ValueSource(strings = { "Other", "Sales" })
   void customAggregatesFollowAColumn(String renamed) throws Exception {
      AssetEntry ws = worksheet("ws", "Sales", "Other");
      Viewsheet sheet = new Viewsheet(ws);
      aggregate(sheet, "Sales", "amount");
      aggregate(sheet, "Other", "amount");
      addChart(sheet, "ChartS", table("Sales"), "qty");
      addChart(sheet, "ChartO", table("Other"), "qty");
      AssetEntry vs = viewsheet("vs", sheet);

      renameColumn(ws, renamed, "amount", "money");

      for(String table : new String[] { "Sales", "Other" }) {
         AggregateRef[] aggregates = load(vs).getAggrFields(table);
         assertNotNull(aggregates, table);
         assertEquals(column(table, renamed), aggregates[0].getAttribute(), table);
      }
   }

   // the renamed table does not sort first, so its custom aggregates are in the second element
   @Test
   void customAggregatesFollowATable() throws Exception {
      AssetEntry ws = worksheet("ws", "Other", "Sales");
      Viewsheet sheet = new Viewsheet(ws);
      aggregate(sheet, "Other", "qty");
      aggregate(sheet, "Sales", "amount");
      ExpressionRef expression = new ExpressionRef(null, "CF");
      expression.setExpression("field['Sum([amount])']*2");
      expression.setDataType(XSchema.DOUBLE);
      CalculateRef calc = new CalculateRef(false);
      calc.setDataRef(expression);
      calc.setName("CF");
      sheet.addCalcField("Sales", calc);
      addCrosstab(sheet, "Crosstab", table("Sales"), "CF");
      VSAggregateRef aggregate = (VSAggregateRef) ((CrosstabVSAssembly)
         sheet.getAssembly("Crosstab")).getVSCrosstabInfo().getDesignAggregates()[0];
      aggregate.setFormulaValue("None");
      AssetEntry vs = viewsheet("vs", sheet);
      List<String> before = cells(vs, "Crosstab");
      assertTrue(before.contains("E,16.0"), before.toString());

      renameInWorksheet(ws, "Sales", "Sales2");

      assertNotNull(load(vs).getAggrFields("Sales2"));
      assertNull(load(vs).getAggrFields("Sales"));
      assertNotNull(load(vs).getAggrFields("Other"));
      assertEquals(before, cells(vs, "Crosstab"));
   }

   // the mirror sorts before the table it mirrors
   @Test
   void mirrorFollowsItsBase() throws Exception {
      AssetEntry ws = worksheet("ws", "Z");
      Worksheet sheet = (Worksheet) loadSheet(ws);
      sheet.addAssembly(new MirrorTableAssembly(sheet, "A", null, false, tableOf(sheet, "Z")));
      save(ws, sheet);
      AssetEntry vs = dashboard(ws, "Z", "A");
      assertGauges(vs, 36, "Z", "A");

      renameColumn(ws, "Z", "amount", "money");

      assertFields(vs, Map.of("Z", "money", "A", "money"));
      assertGauges(vs, 36, "Z", "A");
   }

   // the join exposes the amount of Other as amount_1, which a rename of it keeps
   @Test
   void joinKeepsItsFieldsWhenTheSecondTableIsRenamed() throws Exception {
      AssetEntry ws = joinWorksheet();
      AssetEntry vs = joinDashboard(ws);
      assertGauges(vs, 36, "A");
      assertGauges(vs, 3600, "Other");
      assertGauges(vs, 52, "J");

      renameColumn(ws, "Other", "amount", "money");

      assertFields(vs, Map.of("A", "amount", "J", "amount", "Other", "money"));
      assertGauges(vs, 36, "A");
      assertGauges(vs, 3600, "Other");
      assertGauges(vs, 52, "J");
      assertEquals("J Sum(amount)", describe(load(vs)).get("ChartJ"));
   }

   @Test
   void joinFollowsItsFirstTable() throws Exception {
      AssetEntry ws = joinWorksheet();
      AssetEntry vs = joinDashboard(ws);

      renameColumn(ws, "A", "amount", "money");

      assertFields(vs, Map.of("A", "money", "J", "money", "Other", "amount"));
      assertGauges(vs, 36, "A");
      assertGauges(vs, 3600, "Other");
      assertGauges(vs, 52, "J");
      assertEquals("J Sum(money)", describe(load(vs)).get("ChartJ"));
   }

   // a concatenation has the column names of its first table
   @ParameterizedTest
   @ValueSource(strings = { "A", "Other" })
   void concatenationFollowsItsFirstTableOnly(String renamed) throws Exception {
      AssetEntry ws = worksheet("ws", "A", "Other");
      Worksheet sheet = (Worksheet) loadSheet(ws);
      TableAssemblyOperator.Operator union = new TableAssemblyOperator.Operator();
      union.setOperation(TableAssemblyOperator.UNION);
      TableAssemblyOperator operator = new TableAssemblyOperator();
      operator.addOperator(union);
      sheet.addAssembly(new ConcatenatedTableAssembly(
         sheet, "U", new TableAssembly[] { tableOf(sheet, "A"), tableOf(sheet, "Other") },
         new TableAssemblyOperator[] { operator }));
      save(ws, sheet);
      AssetEntry vs = dashboard(ws, "A", "U", "Other");

      renameColumn(ws, renamed, "amount", "money");

      boolean first = "A".equals(renamed);
      assertFields(vs, Map.of("A", first ? "money" : "amount", "U", first ? "money" : "amount",
                              "Other", first ? "amount" : "money"));
      assertGauges(vs, 36, "A", "Other");
   }

   @Test
   void modelAttributeRename() throws Exception {
      Viewsheet sheet = new Viewsheet(model("ds" + id, "Model"));
      aggregate(sheet, "Model", "Cust:amount");
      addCalcField(sheet, "Model", "CF", "field['Cust:amount']*2");
      addChart(sheet, "Chart", table("Model"), "Cust:qty");
      AssetEntry vs = viewsheet("vs", sheet);
      RenameInfo info = new RenameInfo("Cust.amount", "Cust.money",
         RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN, "Model", "Cust");
      info.setPrefix("ds" + id);

      transform(vs, info);

      assertEquals("Model field['Cust:money']*2", describe(load(vs)).get("CF"));
      assertEquals("Cust:money", load(vs).getAggrFields("Model")[0].getAttribute());
   }

   private static String column(String table, String renamed) {
      return table.equals(renamed) ? "money" : "amount";
   }

   private static TableAssembly tableOf(Worksheet ws, String name) {
      return (TableAssembly) ws.getAssembly(name);
   }

   /**
    * Join A with a table that has other amounts, on region.
    */
   private AssetEntry joinWorksheet() throws Exception {
      AssetEntry entry = worksheet("ws", "A");
      Worksheet ws = (Worksheet) loadSheet(entry);
      EmbeddedTableAssembly other = new EmbeddedTableAssembly(ws, "Other");
      other.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.STRING, XSchema.INTEGER, XSchema.INTEGER },
         new Object[][] { { "region", "amount", "qty" },
                          { "E", 100, 2 }, { "E", 700, 3 }, { "W", 1000, 9 } }));
      ws.addAssembly(other);
      TableAssemblyOperator.Operator inner = new TableAssemblyOperator.Operator();
      inner.setOperation(TableAssemblyOperator.INNER_JOIN);
      inner.setLeftTable("A");
      inner.setLeftAttribute(
         (ColumnRef) tableOf(ws, "A").getColumnSelection().getAttribute("region"));
      inner.setRightTable("Other");
      inner.setRightAttribute((ColumnRef) other.getColumnSelection().getAttribute("region"));
      TableAssemblyOperator operator = new TableAssemblyOperator();
      operator.addOperator(inner);
      ws.addAssembly(new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[] { tableOf(ws, "A"), other },
         new TableAssemblyOperator[] { operator }));
      save(entry, ws);
      return entry;
   }

   // fill in the columns of the composed tables and store the worksheet
   private void save(AssetEntry entry, Worksheet ws) throws Exception {
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      box.setActive(true);

      for(Assembly assembly : ws.getAssemblies()) {
         box.refreshColumnSelection(assembly.getName(), true);
      }

      repository.setSheet(entry, ws, null, true);
   }

   private AssetEntry joinDashboard(AssetEntry ws) throws Exception {
      Viewsheet vs = new Viewsheet(ws);

      for(String table : new String[] { "A", "J", "Other" }) {
         addGauge(vs, table);
      }

      addChart(vs, "ChartJ", table("J"), "amount");
      return viewsheet("vs", vs);
   }

   private AssetEntry dashboard(AssetEntry ws, String... tables) throws Exception {
      Viewsheet vs = new Viewsheet(ws);

      for(String table : tables) {
         addGauge(vs, table);
      }

      return viewsheet("vs", vs);
   }

   // a calculated field on the amount of a table, and a gauge that sums it
   private static void addGauge(Viewsheet vs, String table) {
      addCalcField(vs, table, "CF" + table, "field['amount']*2");
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "G" + table);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(table);
      binding.setColumn(new ColumnRef(new AttributeRef(null, "CF" + table)));
      binding.setColumnValue("CF" + table);
      binding.setColumnType(XSchema.DOUBLE);
      binding.setAggregateValue("Sum");
      gauge.setScalarBindingInfo(binding);
      vs.addAssembly(gauge);
   }

   private static void aggregate(Viewsheet vs, String table, String column) {
      vs.addAggrField(table, new AggregateRef(new ColumnRef(new AttributeRef(null, column)),
                                              AggregateFormula.SUM));
   }

   /**
    * Rename a column as the composer does, which carries the name into the composed tables, then
    * collect the renames as a save does and run the transform.
    */
   private void renameColumn(AssetEntry entry, String table, String oname, String nname)
      throws Exception
   {
      Worksheet ws = (Worksheet) loadSheet(entry);

      for(Assembly assembly : ws.getAssemblies()) {
         ((AbstractWSAssembly) assembly).setOldName(assembly.getName());
         DependencyTransformer.initTableColumnOldNames((AbstractTableAssembly) assembly, true);
      }

      ColumnRef column = (ColumnRef) tableOf(ws, table).getColumnSelection().getAttribute(oname);
      assertFalse(RenameColumnController.renameColumn(ws, null, tableOf(ws, table), column, nname));
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      box.setActive(true);
      box.refreshColumnSelection(table, true);
      RenameDependencyInfo dinfo =
         DependencyTransformer.createRenameInfo(ws, entry, entry.toIdentifier());
      repository.setSheet(entry, ws, null, true);
      assertTrue(DependencyTransformer.renameDep(dinfo, false));
   }

   // the calculated field of each table refers to the given column
   private void assertFields(AssetEntry vs, Map<String, String> columns) throws Exception {
      Map<String, String> states = describe(load(vs));

      columns.forEach((table, column) -> assertEquals(
         table + " field['" + column + "']*2", states.get("CF" + table), table));
   }

   private void assertGauges(AssetEntry vs, double value, String... tables) throws Exception {
      for(String table : tables) {
         Object data = data(vs, "G" + table);
         assertInstanceOf(Number.class, data, "G" + table);
         assertEquals(value, ((Number) data).doubleValue(), "G" + table);
      }
   }

   private List<String> cells(AssetEntry vs, String name) throws Exception {
      TableLens lens = (TableLens) data(vs, name);
      List<String> rows = new ArrayList<>();

      for(int r = 0; lens.moreRows(r); r++) {
         StringJoiner row = new StringJoiner(",");

         for(int c = 0; c < lens.getColCount(); c++) {
            row.add(String.valueOf(lens.getObject(r, c)));
         }

         rows.add(row.toString());
      }

      return rows;
   }

   private Object data(AssetEntry vs, String name) throws Exception {
      XPrincipal user = new XPrincipal(ALICE);
      user.setProperty("curr_org_id", ORG);
      return new ViewsheetSandbox(load(vs), Viewsheet.SHEET_RUNTIME_MODE, user, vs).getData(name);
   }
}
