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
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.*;
import inetsoft.uql.viewsheet.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The assemblies that {@link RenameTestSupport#addAll} doesn't have store their table in other
 * elements. None of them may change with a worksheet that is not the base.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WorksheetRenameAssembliesTest extends RenameTestSupport {
   @Test
   void onlyTheBaseChangesTheBindings() throws Exception {
      AssetEntry base = worksheet("base", "Sales"), other = worksheet("other", "Sales");
      Viewsheet vs = new Viewsheet(base);
      vs.getViewsheetInfo().setOnLoad("runQuery('ws:global:" + other.getPath() + ":Sales')");
      addAssemblies(vs);
      AssetEntry entry = viewsheet("vs", vs);
      List<String> expected = List.of("Sales amount", "Sales region,qty", "Sales qty",
                                      "Sales region,amount", "Sales amount,qty");
      assertEquals(expected, getBindings(load(entry)));

      renameInWorksheet(other, "Sales", "Revenue", "Revenue.amount", "money", "Revenue.qty", "count");
      assertEquals(expected, getBindings(load(entry)));

      renameInWorksheet(base, "Sales", "Orders", "Orders.amount", "total", "Orders.qty", "number");
      assertEquals(List.of("Orders total", "Orders region,number", "Orders number",
                           "Orders region,total", "Orders total,number"),
                   getBindings(load(entry)));
   }

   private static void addAssemblies(Viewsheet vs) {
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge");
      ScalarBindingInfo scalar = new ScalarBindingInfo();
      scalar.setTableName("Sales");
      scalar.setColumnValue("amount");
      scalar.setAggregateValue("Sum");
      gauge.setScalarBindingInfo(scalar);
      vs.addAssembly(gauge);

      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "Tree");
      tree.setTableName("Sales");
      tree.setDataRefs(new DataRef[] { column("region"), column("qty") });
      vs.addAssembly(tree);

      TimeSliderVSAssembly slider = new TimeSliderVSAssembly(vs, "Slider");
      slider.setTableName("Sales");
      SingleTimeInfo range = new SingleTimeInfo();
      range.setDataRef(column("qty"));
      slider.setTimeInfo(range);
      vs.addAssembly(slider);

      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, "Combo");
      ListBindingInfo list = new ListBindingInfo();
      list.setTableName("Sales");
      list.setLabelColumn(column("region"));
      list.setValueColumn(column("amount"));
      combo.setListBindingInfo(list);
      combo.setSourceType(ListInputVSAssembly.BOUND_SOURCE);
      vs.addAssembly(combo);

      TableVSAssembly table = new TableVSAssembly(vs, "Table");
      table.setSourceInfo(table("Sales"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(column("amount"));
      columns.addAttribute(column("qty"));
      table.setColumnSelection(columns);
      vs.addAssembly(table);
   }

   private static ColumnRef column(String name) {
      return new ColumnRef(new AttributeRef(null, name));
   }

   private static List<String> getBindings(Viewsheet vs) {
      ScalarBindingInfo scalar = ((GaugeVSAssembly) vs.getAssembly("Gauge")).getScalarBindingInfo();
      SelectionTreeVSAssembly tree = (SelectionTreeVSAssembly) vs.getAssembly("Tree");
      TimeSliderVSAssembly slider = (TimeSliderVSAssembly) vs.getAssembly("Slider");
      ListBindingInfo list = ((ComboBoxVSAssembly) vs.getAssembly("Combo")).getListBindingInfo();
      TableVSAssembly table = (TableVSAssembly) vs.getAssembly("Table");
      return List.of(
         scalar.getTableName() + " " + scalar.getColumnValue(),
         tree.getTableName() + " " + tree.getDataRefs()[0].getAttribute() + "," +
            tree.getDataRefs()[1].getAttribute(),
         slider.getTableName() + " " + slider.getDataRefs()[0].getAttribute(),
         list.getTableName() + " " + list.getLabelColumn().getAttribute() + "," +
            list.getValueColumn().getAttribute(),
         table.getSourceInfo().getSource() + " " +
            table.getColumnSelection().getAttribute(0).getAttribute() + "," +
            table.getColumnSelection().getAttribute(1).getAttribute());
   }
}
