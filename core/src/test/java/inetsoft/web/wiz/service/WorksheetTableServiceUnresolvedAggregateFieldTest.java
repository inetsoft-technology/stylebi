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

package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.PhysicalBoundTableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.wiz.model.WorksheetTable;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An {@code aggregateInfo} group, aggregate or two-column secondary field that does not resolve in
 * the table's columns used to be skipped, so the table was built without its GROUP BY or measure
 * and the build reported success. It must now be refused by name, and a refused request must leave
 * the table untouched.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetTableServiceUnresolvedAggregateFieldTest {
   private static final ObjectMapper MAPPER = new ObjectMapper();

   private static WorksheetTableService service() {
      return new WorksheetTableService(null, null, null, null, null, null, null, null, null);
   }

   private static WorksheetTable.AggregateInfo aggInfo(String json) throws Exception {
      return MAPPER.readValue(json, WorksheetTable.AggregateInfo.class);
   }

   private static ColumnRef column(String entity, String name, String type) {
      AttributeRef ref = new AttributeRef(entity, name);
      ref.setDataType(type);
      return new ColumnRef(ref);
   }

   /** A tabular-style table: the column names are JSON paths and carry no entity. */
   private static PhysicalBoundTableAssembly tabularTable() {
      Worksheet ws = new Worksheet();
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, "api");
      ColumnSelection cs = new ColumnSelection();
      cs.addAttribute(column(null, "data.region", XSchema.STRING));
      cs.addAttribute(column(null, "data.amount", XSchema.DOUBLE));
      cs.addAttribute(column(null, "data.cost", XSchema.DOUBLE));
      cs.addAttribute(column(null, "data.day", XSchema.DATE));
      table.setColumnSelection(cs, false);
      return table;
   }

   /** A relational-style table: entity-qualified columns. */
   private static PhysicalBoundTableAssembly ordersTable() {
      Worksheet ws = new Worksheet();
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, "orders");
      ColumnSelection cs = new ColumnSelection();
      cs.addAttribute(column("orders", "REGION", XSchema.STRING));
      cs.addAttribute(column("orders", "AMOUNT", XSchema.DOUBLE));
      table.setColumnSelection(cs, false);
      return table;
   }

   private static IllegalArgumentException refused(PhysicalBoundTableAssembly table, String json)
      throws Exception
   {
      return assertThrows(IllegalArgumentException.class,
                          () -> service().applyAggregateInfo(table, aggInfo(json)));
   }

   @Test
   void refusesAGroupFieldThatIsNotAColumn() throws Exception {
      PhysicalBoundTableAssembly table = tabularTable();

      IllegalArgumentException ex = refused(table, """
         { "groups": [ { "fieldName": "region" } ],
           "aggregates": [ { "fieldName": "data.amount", "formula": "Sum" } ] }
         """);

      assertTrue(ex.getMessage().contains("aggregateInfo.groups[0].fieldName 'region'"), ex.getMessage());
      assertTrue(ex.getMessage().contains("data.region"), "must list the real JSON-path names");
      assertFalse(ex.getMessage().contains("\n"), "must be a single line");
      assertTrue(table.getAggregateInfo() == null || table.getAggregateInfo().isEmpty());
   }

   @Test
   void refusesAnAggregateFieldThatIsNotAColumn() throws Exception {
      IllegalArgumentException ex = refused(tabularTable(), """
         { "groups": [ { "fieldName": "data.region" } ],
           "aggregates": [ { "fieldName": "amount", "formula": "Sum" } ] }
         """);

      assertTrue(ex.getMessage().contains("aggregateInfo.aggregates[0].fieldName 'amount'"),
                 ex.getMessage());
   }

   @Test
   void refusesATwoColumnFormulaWhoseSecondaryFieldIsNotAColumn() throws Exception {
      IllegalArgumentException ex = refused(tabularTable(), """
         { "groups": [ { "fieldName": "data.region" } ],
           "aggregates": [ { "fieldName": "data.amount", "formula": "Correlation",
                             "secondaryField": "cost" } ] }
         """);

      assertTrue(ex.getMessage().contains("aggregateInfo.aggregates[0].secondaryField 'cost'"),
                 ex.getMessage());
   }

   @Test
   void refusesAnAggregateWithAnEmptyFieldName() throws Exception {
      IllegalArgumentException ex = refused(tabularTable(), """
         { "groups": [], "aggregates": [ { "fieldName": "", "formula": "Count" } ] }
         """);

      assertTrue(ex.getMessage().contains("aggregateInfo.aggregates[0].fieldName (empty)"),
                 ex.getMessage());
   }

   @Test
   void aRefusedRequestLeavesTheTableUntouched() throws Exception {
      PhysicalBoundTableAssembly table = tabularTable();
      int before = table.getColumnSelection(false).getAttributeCount();

      // The first group resolves and carries an alias; the second aggregate does not resolve. The
      // alias must not have been written onto the first group's column before the refusal.
      refused(table, """
         { "groups": [ { "fieldName": "data.region", "alias": "r", "dateGroupLevel": null } ],
           "aggregates": [ { "fieldName": "data.amount", "formula": "Sum" },
                           { "fieldName": "missing", "formula": "Sum" } ] }
         """);

      ColumnSelection after = table.getColumnSelection(false);
      assertEquals(before, after.getAttributeCount());
      assertNull(((ColumnRef) after.getAttribute("data.region")).getAlias());
      assertTrue(table.getAggregateInfo() == null || table.getAggregateInfo().isEmpty());
      assertFalse(table.isAggregate());
   }

   @Test
   void capsTheListedColumnsAndKeepsTheMessageOnOneLine() throws Exception {
      Worksheet ws = new Worksheet();
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(ws, "wide");
      ColumnSelection cs = new ColumnSelection();

      for(int i = 0; i < 45; i++) {
         cs.addAttribute(column(null, "c" + i, XSchema.STRING));
      }

      table.setColumnSelection(cs, false);

      IllegalArgumentException ex = refused(table, """
         { "groups": [ { "fieldName": "nope" } ], "aggregates": [] }
         """);

      assertTrue(ex.getMessage().contains("(15 more)"), ex.getMessage());
      assertFalse(ex.getMessage().contains("c44"));
      assertFalse(ex.getMessage().matches("(?s).*[\r\n].*"));
   }

   @Test
   void stillResolvesExactNamesAliasesAndDateLevelsOnATabularTable() throws Exception {
      PhysicalBoundTableAssembly table = tabularTable();

      service().applyAggregateInfo(table, aggInfo("""
         { "groups": [ { "fieldName": "data.region", "alias": "region" },
                       { "fieldName": "data.day", "dateGroupLevel": "month" } ],
           "aggregates": [ { "fieldName": "data.amount", "formula": "Sum", "alias": "total" },
                           { "fieldName": "data.amount", "formula": "Max", "alias": "peak" },
                           { "fieldName": "data.amount", "formula": "Correlation",
                             "secondaryField": "data.cost", "alias": "corr" } ] }
         """));

      assertTrue(table.isAggregate());
      assertEquals(2, table.getAggregateInfo().getGroupCount());
      assertEquals(3, table.getAggregateInfo().getAggregateCount());
   }

   @Test
   void stillResolvesEntityQualifiedNamesOnARelationalTable() throws Exception {
      PhysicalBoundTableAssembly table = ordersTable();

      service().applyAggregateInfo(table, aggInfo("""
         { "groups": [ { "fieldName": "orders.REGION" } ],
           "aggregates": [ { "fieldName": "AMOUNT", "formula": "Sum" } ] }
         """));

      assertTrue(table.isAggregate());
      assertEquals(1, table.getAggregateInfo().getGroupCount());
      assertEquals(1, table.getAggregateInfo().getAggregateCount());
   }

   @Test
   void ignoresASecondaryFieldOnAFormulaThatTakesOneColumn() throws Exception {
      PhysicalBoundTableAssembly table = tabularTable();

      service().applyAggregateInfo(table, aggInfo("""
         { "groups": [ { "fieldName": "data.region" } ],
           "aggregates": [ { "fieldName": "data.amount", "formula": "Sum",
                             "secondaryField": "does-not-matter" } ] }
         """));

      assertEquals(1, table.getAggregateInfo().getAggregateCount());
   }
}
