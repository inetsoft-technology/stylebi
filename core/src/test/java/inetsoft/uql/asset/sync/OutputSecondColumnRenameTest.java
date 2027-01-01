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

import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An output assembly can bind two columns, e.g. for a correlation. A column rename must change
 * each of them only if it is the renamed column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OutputSecondColumnRenameTest extends RenameTestSupport {
   // the worksheet has the columns region, amount, qty and No. of Units
   @ParameterizedTest(name = "{0} -> {1}: ({2}, {3}) becomes ({4}, {5})")
   @CsvSource(delimiter = '|', nullValues = "null", value = {
      // the first column is renamed
      "amount       | money      | amount       | qty          | money      | qty",
      "amount       | money      | amount       | null         | money      | null",
      // the second column is renamed
      "qty          | count      | amount       | qty          | amount     | count",
      "amount       | money      | amount       | amount       | money      | money",
      // a dot is part of a worksheet column name
      "No. of Units | Units      | No. of Units | qty          | Units      | qty",
      "No. of Units | Units      | qty          | No. of Units | qty        | Units",
      "amount       | Ext. Price | amount       | qty          | Ext. Price | qty",
      "qty          | Ext. Price | amount       | qty          | amount     | Ext. Price",
      // a formula or variable is not a column name
      "amount       | money      | amount       | =\"qty\"     | money      | =\"qty\"",
      "amount       | money      | amount       | $(Combo)     | money      | $(Combo)",
      "amount       | money      | $(Combo)     | amount       | $(Combo)   | money"
   })
   void worksheetColumnRename(String oname, String nname, String column, String column2,
                              String expected, String expected2) throws Exception
   {
      AssetEntry ws = units();
      AssetEntry entry = gauge(new Viewsheet(ws), table("Sales"), column, column2);

      // a second column that is not set is saved as a text, which must stay as it is
      String stored2 = scalar(entry).getColumn2Value();

      renameInWorksheet(ws, "Sales." + oname, nname);

      assertColumns(entry, expected, expected2 == null ? stored2 : expected2);
   }

   @Test
   void swappedWorksheetColumns() throws Exception {
      AssetEntry ws = units();
      AssetEntry entry = gauge(new Viewsheet(ws), table("Sales"), "amount", "qty");

      renameInWorksheet(ws, "Sales.amount", "qty", "Sales.qty", "amount");

      assertColumns(entry, "qty", "amount");
   }

   // a model column is bound as entity:attribute
   @ParameterizedTest(name = "{0} -> {1}: ({2}, {3}) becomes ({4}, {5})")
   @CsvSource(delimiter = '|', value = {
      "Amount       | Money      | Order:Amount       | Order:Qty    | Order:Money      | Order:Qty",
      "Qty          | Count      | Order:Amount       | Order:Qty    | Order:Amount     | Order:Count",
      "Amount       | Ext. Price | Order:Amount       | Order:Qty    | Order:Ext. Price | Order:Qty",
      "No. of Units | Units      | Order:No. of Units | Order:Qty    | Order:Units      | Order:Qty"
   })
   void modelColumnRename(String oname, String nname, String column, String column2,
                          String expected, String expected2) throws Exception
   {
      SourceInfo source = new SourceInfo(SourceInfo.MODEL, "F/ds", "Model");
      AssetEntry entry = gauge(new Viewsheet(model("F/ds", "Model")), source, column, column2);

      // as LogicalModelService creates it
      RenameInfo info = new RenameInfo("Order." + oname, "Order." + nname,
         RenameInfo.LOGIC_MODEL | RenameInfo.COLUMN, "Model", "Order");
      info.setPrefix("F/ds");
      info.setOldEntity("Order");
      transform(entry, info);

      assertColumns(entry, expected, expected2);
   }

   private AssetEntry units() throws Exception {
      return worksheet("ws", new Object[][] { { "region", "amount", "qty", "No. of Units" },
                                              { "E", 1, 2, 3 }, { "W", 10, 9, 8 } }, "Sales");
   }

   private AssetEntry gauge(Viewsheet vs, SourceInfo source, String column, String column2)
      throws Exception
   {
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge");
      ScalarBindingInfo scalar = new ScalarBindingInfo();
      scalar.setTableName(source.getSource());
      scalar.setColumnValue(column);
      scalar.setColumn2Value(column2);
      scalar.setAggregateValue("Correlation");
      gauge.setScalarBindingInfo(scalar);
      vs.addAssembly(gauge);
      return viewsheet("vs", vs);
   }

   private ScalarBindingInfo scalar(AssetEntry entry) throws Exception {
      return ((GaugeVSAssembly) load(entry).getAssembly("Gauge")).getScalarBindingInfo();
   }

   private void assertColumns(AssetEntry entry, String column, String column2) throws Exception {
      ScalarBindingInfo scalar = scalar(entry);
      assertEquals(column, scalar.getColumnValue(), "column");
      assertEquals(column2, scalar.getColumn2Value(), "second column");
   }
}
